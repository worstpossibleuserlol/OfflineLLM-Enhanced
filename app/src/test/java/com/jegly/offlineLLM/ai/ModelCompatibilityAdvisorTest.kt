package com.jegly.offlineLLM.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelCompatibilityAdvisorTest {
    @Test
    fun warnsWhenModelIsLargeComparedWithAvailableMemory() {
        val report = ModelCompatibilityAdvisor.assess(
            ModelFitInput(
                modelSizeBytes = 7L * 1024L * 1024L * 1024L,
                modelContextSize = 8192,
                availableRamBytes = 4L * 1024L * 1024L * 1024L,
                totalRamBytes = 8L * 1024L * 1024L * 1024L,
                supportedAbis = listOf("arm64-v8a"),
                vulkanSupported = true,
                gpuEnabled = true,
                gpuBackend = "Mali Vulkan",
                thermalStatus = "none"
            )
        )

        assertEquals(ModelFitLevel.HIGH_PRESSURE, report.level)
        assertTrue(report.recommendedContextSize <= 8192)
        assertTrue(report.recommendations.any { it.contains("smaller quantization") })
    }

    @Test
    fun keepsRecommendedContextWithinModelMetadataLimit() {
        val report = ModelCompatibilityAdvisor.assess(
            ModelFitInput(
                modelSizeBytes = 512L * 1024L * 1024L,
                modelContextSize = 2048,
                availableRamBytes = 12L * 1024L * 1024L * 1024L,
                totalRamBytes = 16L * 1024L * 1024L * 1024L,
                supportedAbis = listOf("arm64-v8a"),
                vulkanSupported = true,
                gpuEnabled = false,
                gpuBackend = "",
                thermalStatus = "none"
            )
        )

        assertEquals(ModelFitLevel.GOOD, report.level)
        assertEquals(2048, report.recommendedContextSize)
    }

    @Test
    fun warnsAboutUnavailableVulkanAndThermalPressure() {
        val report = ModelCompatibilityAdvisor.assess(
            ModelFitInput(
                modelSizeBytes = 1024L * 1024L * 1024L,
                modelContextSize = 4096,
                availableRamBytes = 3L * 1024L * 1024L * 1024L,
                totalRamBytes = 8L * 1024L * 1024L * 1024L,
                supportedAbis = listOf("armeabi-v7a"),
                vulkanSupported = false,
                gpuEnabled = true,
                gpuBackend = "",
                thermalStatus = "severe"
            )
        )

        assertTrue(report.recommendations.any { it.contains("Vulkan was not detected") })
        assertTrue(report.recommendations.any { it.contains("thermal pressure") })
        assertTrue(report.recommendations.any { it.contains("64-bit ABI") })
    }
}
