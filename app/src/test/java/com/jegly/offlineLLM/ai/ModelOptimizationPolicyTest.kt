package com.jegly.offlineLLM.ai

import com.jegly.offlineLLM.data.local.entities.ModelInfo
import com.jegly.offlineLLM.utils.DeviceRuntimeReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelOptimizationPolicyTest {
    private fun model(
        sizeBytes: Long = 1024L * 1024L * 1024L,
        contextSize: Int = 32768,
    ) = ModelInfo(
        id = 7L,
        name = "test-model",
        path = "/models/test.gguf",
        sizeBytes = sizeBytes,
        contextSize = contextSize,
        sha256 = "a".repeat(64),
    )

    private fun report(
        availableRam: Long = 8L * 1024L * 1024L * 1024L,
        gpu: String = "Mali-G610",
        thermal: String = "none",
        vulkan: Boolean = true,
    ) = DeviceRuntimeReport(
        soc = "test-soc",
        supportedAbis = listOf("arm64-v8a"),
        totalRamBytes = 8L * 1024L * 1024L * 1024L,
        availableRamBytes = availableRam,
        vulkanSupported = vulkan,
        vulkanVersion = if (vulkan) "1.1" else null,
        gpuBackend = gpu,
        thermalStatus = thermal,
        recommendation = "test",
    )

    @Test
    fun efficiencyReducesContextAndThreadCount() {
        val efficient = ModelOptimizationPolicy.resolve(model(), report(), ModelPowerMode.EFFICIENCY, cpuCores = 8)
        val balanced = ModelOptimizationPolicy.resolve(model(), report(), ModelPowerMode.BALANCED, cpuCores = 8)

        assertTrue(efficient.contextSize <= 2048)
        assertTrue(efficient.numThreads <= 2)
        assertTrue(efficient.kvCacheQ8)
        assertTrue(efficient.numThreads <= balanced.numThreads)
    }

    @Test
    fun balancedDoesNotAutomaticallyOffloadToMali() {
        val balanced = ModelOptimizationPolicy.resolve(model(), report(gpu = "Mali-G610"), ModelPowerMode.BALANCED)

        assertFalse(balanced.useGpu)
        assertEquals(0, balanced.gpuLayers)
    }

    @Test
    fun performanceAndMaximumAllowConservativeMaliOffloadWhenHeadroomIsGood() {
        val performance = ModelOptimizationPolicy.resolve(model(), report(), ModelPowerMode.PERFORMANCE)
        val maximum = ModelOptimizationPolicy.resolve(model(), report(), ModelPowerMode.MAXIMUM)

        assertTrue(performance.useGpu)
        assertEquals(8, performance.gpuLayers)
        assertTrue(maximum.useGpu)
        assertEquals(16, maximum.gpuLayers)
    }

    @Test
    fun highThermalStateDisablesGpuAndLimitsMaximumCpuThreads() {
        val maximum = ModelOptimizationPolicy.resolve(
            model(),
            report(thermal = "severe"),
            ModelPowerMode.MAXIMUM,
            cpuCores = 8,
        )

        assertFalse(maximum.useGpu)
        assertTrue(maximum.numThreads <= 2)
    }

    @Test
    fun highMemoryPressurePreventsMaximumOffload() {
        val constrained = ModelOptimizationPolicy.resolve(
            model(sizeBytes = 6L * 1024L * 1024L * 1024L),
            report(availableRam = 2L * 1024L * 1024L * 1024L),
            ModelPowerMode.MAXIMUM,
        )

        assertFalse(constrained.useGpu)
        assertTrue(constrained.kvCacheQ8)
        assertTrue(constrained.useMmap)
    }

    @Test
    fun contextNeverExceedsModelMetadataOrAdvisorRecommendation() {
        val result = ModelOptimizationPolicy.resolve(
            model(contextSize = 4096),
            report(),
            ModelPowerMode.MAXIMUM,
        )

        assertTrue(result.contextSize <= 4096)
    }

    @Test
    fun profileKeyUsesFingerprintAndFallsBackToStableModelId() {
        assertEquals("a".repeat(64), ModelOptimizationPolicy.modelKey(model()))
        assertEquals("model-9", ModelOptimizationPolicy.modelKey(model().copy(id = 9, sha256 = "")))
    }
}
