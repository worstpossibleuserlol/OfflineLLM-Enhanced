package com.jegly.offlineLLM.ai

import kotlin.math.max

enum class ModelFitLevel(val label: String) {
    GOOD("Good headroom"),
    CAUTION("Limited headroom"),
    HIGH_PRESSURE("High memory pressure")
}

data class ModelFitInput(
    val modelSizeBytes: Long,
    val modelContextSize: Int,
    val availableRamBytes: Long,
    val totalRamBytes: Long,
    val supportedAbis: List<String>,
    val cpuCores: Int = 4,
    val vulkanSupported: Boolean,
    val gpuEnabled: Boolean,
    val gpuBackend: String,
    val thermalStatus: String
)

data class ModelFitAssessment(
    val level: ModelFitLevel,
    val estimatedWorkingSetBytes: Long,
    val availableRamBytes: Long,
    val recommendedContextSize: Int,
    val recommendedCpuThreads: Int,
    val recommendations: List<String>
)

/**
 * Conservative, explainable preflight guidance for local GGUF models.
 *
 * This is not a model-load guarantee or a benchmark. The estimate uses model
 * file size as a conservative proxy for a fully resident weight set; mmap may
 * keep only part of that set resident, while context/KV cache and Vulkan
 * allocations add memory pressure that depends on model architecture.
 */
object ModelCompatibilityAdvisor {
    private const val MIB = 1024L * 1024L
    private const val GIB = 1024L * MIB

    fun assess(input: ModelFitInput): ModelFitAssessment {
        val modelBytes = input.modelSizeBytes.coerceAtLeast(0L)
        val available = input.availableRamBytes.coerceAtLeast(0L)
        val estimated = (modelBytes.toDouble() * 1.15)
            .coerceAtMost(Long.MAX_VALUE.toDouble())
            .toLong()
        val pressure = if (available == 0L) Double.POSITIVE_INFINITY
            else estimated.toDouble() / available.toDouble()

        val level = when {
            available == 0L || pressure >= 0.80 -> ModelFitLevel.HIGH_PRESSURE
            pressure >= 0.50 -> ModelFitLevel.CAUTION
            else -> ModelFitLevel.GOOD
        }

        // Reserve part of available RAM for Android, context/KV cache and
        // temporary native/GPU allocations. The result is a suggestion only.
        val runtimeBudget = (available - (estimated * 0.55).toLong()).coerceAtLeast(0L)
        val suggestedContext = when {
            runtimeBudget < 1536L * MIB -> 2048
            runtimeBudget < 3L * GIB -> 4096
            runtimeBudget < 5L * GIB -> 8192
            else -> 16384
        }
        val modelContextCap = input.modelContextSize.coerceIn(512, 131072)
        val recommendedContext = minOf(suggestedContext, modelContextCap)
        val coreCount = input.cpuCores.coerceAtLeast(1)
        val thermalPressure = input.thermalStatus.lowercase() in
            setOf("severe", "critical", "emergency", "shutdown")
        val recommendedThreads = if (thermalPressure || level == ModelFitLevel.HIGH_PRESSURE) {
            minOf(coreCount, 2)
        } else {
            (coreCount / 2).coerceIn(1, minOf(coreCount, 8))
        }

        val notes = mutableListOf<String>()
        when (level) {
            ModelFitLevel.GOOD -> notes += "The model file is modest relative to currently available RAM. Actual use still depends on context, architecture and backend."
            ModelFitLevel.CAUTION -> notes += "The model may compete with Android and the context cache for RAM. Start with the suggested context and monitor memory."
            ModelFitLevel.HIGH_PRESSURE -> notes += "The model may exceed comfortable memory headroom. A smaller quantization or model is the safest fallback."
        }

        if (input.supportedAbis.none { it.contains("64") }) {
            notes += "No 64-bit ABI was reported. Native runtime compatibility may be limited."
        }
        if (input.gpuEnabled && !input.vulkanSupported) {
            notes += "Vulkan was not detected. Keep GPU offload disabled and use the CPU backend."
        } else if (input.gpuEnabled && input.gpuBackend.isBlank()) {
            notes += "GPU offload is selected but no GPU backend name was reported. CPU fallback may be required."
        } else if (input.gpuEnabled && input.gpuBackend.contains("mali", ignoreCase = true)) {
            notes += "Mali GPU detected: start with conservative layer offload and compare CPU/Vulkan on this exact device and driver."
        } else if (input.gpuEnabled && input.gpuBackend.contains("adreno", ignoreCase = true)) {
            notes += "Adreno GPU detected: benchmark CPU against Vulkan before increasing layer offload; driver and model results vary."
        }
        if (input.thermalStatus.lowercase() in setOf("severe", "critical", "emergency", "shutdown")) {
            notes += "The device reports high thermal pressure. Let it cool before long generations."
        }
        if (input.totalRamBytes > 0L && available < input.totalRamBytes / 10L) {
            notes += "Less than 10% of total RAM is currently available; close other apps before loading a large model."
        }
        if (input.modelContextSize <= 0) {
            notes += "The model context metadata is unknown. The displayed context suggestion is conservative."
        }

        return ModelFitAssessment(
            level = level,
            estimatedWorkingSetBytes = max(estimated, 0L),
            availableRamBytes = available,
            recommendedContextSize = recommendedContext,
            recommendedCpuThreads = recommendedThreads,
            recommendations = notes.distinct()
        )
    }
}
