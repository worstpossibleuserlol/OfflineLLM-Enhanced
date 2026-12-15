package com.jegly.offlineLLM.ai

import com.jegly.offlineLLM.data.local.entities.ModelInfo
import com.jegly.offlineLLM.utils.DeviceRuntimeReport

enum class ModelPowerMode(
    val label: String,
    val description: String,
) {
    EFFICIENCY("Efficiency", "Lower CPU load, shorter context, and compact KV cache."),
    BALANCED("Balanced", "Recommended context and conservative device-aware acceleration."),
    PERFORMANCE("Performance", "More CPU work and selective GPU offload when memory and drivers allow."),
    MAXIMUM("Maximum", "Highest safe workload for the current model and device conditions.");

    companion object {
        fun fromStorage(value: String): ModelPowerMode? =
            values().firstOrNull { it.name == value }
    }
}

data class ModelRuntimeTuning(
    val contextSize: Int,
    val numThreads: Int,
    val useGpu: Boolean,
    val gpuLayers: Int,
    val useMmap: Boolean,
    val useMlock: Boolean,
    val kvCacheQ8: Boolean,
) {
    val effectiveGpuLayers: Int get() = if (useGpu) gpuLayers else 0
}

/**
 * Derives runtime-only tuning from model size and current device headroom.
 * It never rewrites, requantizes, or changes the imported GGUF weights.
 */
object ModelOptimizationPolicy {
    private val severeThermalStates = setOf("severe", "critical", "emergency", "shutdown")

    fun modelKey(model: ModelInfo): String =
        model.sha256.takeIf { it.isNotBlank() }?.lowercase() ?: "model-${model.id}"

    fun assess(model: ModelInfo, report: DeviceRuntimeReport): ModelFitAssessment =
        ModelCompatibilityAdvisor.assess(
            ModelFitInput(
                modelSizeBytes = model.sizeBytes,
                modelContextSize = model.contextSize,
                availableRamBytes = report.availableRamBytes,
                totalRamBytes = report.totalRamBytes,
                supportedAbis = report.supportedAbis,
                cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1),
                vulkanSupported = report.vulkanSupported,
                gpuEnabled = report.vulkanSupported && report.gpuBackend.isNotBlank(),
                gpuBackend = report.gpuBackend,
                thermalStatus = report.thermalStatus,
            )
        )

    fun resolve(
        model: ModelInfo,
        report: DeviceRuntimeReport,
        mode: ModelPowerMode,
        cpuCores: Int = Runtime.getRuntime().availableProcessors(),
    ): ModelRuntimeTuning {
        val fit = assess(model, report)
        val cores = cpuCores.coerceIn(1, 8)
        val thermal = report.thermalStatus.lowercase()
        val thermalSafe = thermal !in severeThermalStates
        val gpuDetected = report.vulkanSupported && report.gpuBackend.isNotBlank()
        val maliDevice = report.gpuBackend.contains("mali", ignoreCase = true)
        val memoryHeadroomGood = fit.level == ModelFitLevel.GOOD
        val gpuSafe = gpuDetected && thermalSafe && memoryHeadroomGood
        val modelContextCap = model.contextSize.takeIf { it >= 512 } ?: 2048
        val baseContext = minOf(fit.recommendedContextSize, modelContextCap).coerceAtLeast(512)

        val threads = when (mode) {
            ModelPowerMode.EFFICIENCY -> minOf(cores, 2)
            ModelPowerMode.BALANCED -> fit.recommendedCpuThreads.coerceIn(1, cores)
            ModelPowerMode.PERFORMANCE -> {
                if (!thermalSafe || fit.level == ModelFitLevel.HIGH_PRESSURE) {
                    fit.recommendedCpuThreads.coerceIn(1, cores)
                } else {
                    maxOf(fit.recommendedCpuThreads, ((cores * 3) + 3) / 4).coerceAtMost(6).coerceAtLeast(1)
                }
            }
            ModelPowerMode.MAXIMUM -> {
                if (!thermalSafe || fit.level == ModelFitLevel.HIGH_PRESSURE) {
                    fit.recommendedCpuThreads.coerceIn(1, cores)
                } else cores
            }
        }

        val useGpu = when (mode) {
            ModelPowerMode.EFFICIENCY -> false
            ModelPowerMode.BALANCED -> gpuSafe && !maliDevice
            ModelPowerMode.PERFORMANCE, ModelPowerMode.MAXIMUM -> gpuSafe
        }
        val gpuLayers = if (!useGpu) 0 else when (mode) {
            ModelPowerMode.EFFICIENCY -> 0
            ModelPowerMode.BALANCED -> 8
            ModelPowerMode.PERFORMANCE -> if (maliDevice) 8 else 24
            ModelPowerMode.MAXIMUM -> if (maliDevice) 16 else 99
        }

        val contextSize = if (mode == ModelPowerMode.EFFICIENCY) {
            minOf(baseContext, 2048)
        } else baseContext
        val memoryConstrained = fit.level != ModelFitLevel.GOOD
        return ModelRuntimeTuning(
            contextSize = contextSize,
            numThreads = threads,
            useGpu = useGpu,
            gpuLayers = gpuLayers,
            useMmap = mode == ModelPowerMode.EFFICIENCY || memoryConstrained,
            // Pinning mapped weights can starve Android; leave it off for every preset.
            useMlock = false,
            kvCacheQ8 = mode == ModelPowerMode.EFFICIENCY || memoryConstrained,
        )
    }
}
