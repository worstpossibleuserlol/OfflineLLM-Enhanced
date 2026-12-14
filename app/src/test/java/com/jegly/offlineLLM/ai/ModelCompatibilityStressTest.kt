package com.jegly.offlineLLM.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelCompatibilityStressTest {
    private fun input(
        gpu: String,
        gpuEnabled: Boolean = true,
        ramGiB: Long = 8L
    ) = ModelFitInput(
        modelSizeBytes = 2L * 1024 * 1024 * 1024,
        modelContextSize = 8192,
        availableRamBytes = ramGiB * 1024L * 1024L * 1024L,
        totalRamBytes = ramGiB * 1024L * 1024L * 1024L,
        supportedAbis = listOf("arm64-v8a"),
        cpuCores = 8,
        vulkanSupported = true,
        gpuEnabled = gpuEnabled,
        gpuBackend = gpu,
        thermalStatus = "nominal"
    )

    @Test
    fun maliAssessmentNamesDeviceSpecificBackendCaution() {
        val result = ModelCompatibilityAdvisor.assess(input("Mali-G610 MC2"))
        assertTrue(result.recommendations.any { it.contains("Mali", ignoreCase = true) })
        assertTrue(result.recommendedCpuThreads in 1..8)
        assertTrue(result.recommendedContextSize in 512..8192)
    }

    @Test
    fun adrenoAssessmentNamesDeviceSpecificBackendCaution() {
        val result = ModelCompatibilityAdvisor.assess(input("Adreno (TM) 740"))
        assertTrue(result.recommendations.any { it.contains("Adreno", ignoreCase = true) })
        assertTrue(result.recommendedCpuThreads in 1..8)
        assertTrue(result.recommendedContextSize in 512..8192)
    }

    @Test
    fun cpuOnlyModeDoesNotInventGpuTuningAdvice() {
        val result = ModelCompatibilityAdvisor.assess(input("Mali-G610 MC2", gpuEnabled = false))
        assertTrue(result.recommendations.none { it.contains("GPU detected", ignoreCase = true) })
        assertTrue(result.recommendations.none { it.contains("Adreno", ignoreCase = true) })
    }

    @Test
    fun zeroAvailableRamFailsClosedAndNeverSuggestsUnboundedThreads() {
        val result = ModelCompatibilityAdvisor.assess(input("Adreno", ramGiB = 0L))
        assertEquals(ModelFitLevel.HIGH_PRESSURE, result.level)
        assertTrue(result.recommendedCpuThreads in 1..2)
        assertTrue(result.recommendedContextSize in 512..8192)
    }

    @Test
    fun repeatedCompatibilityChecksRemainDeterministicAcrossMemoryBands() {
        for (ramGiB in 1L..16L) {
            val source = input(if (ramGiB % 2L == 0L) "Mali" else "Adreno", ramGiB = ramGiB)
            val first = ModelCompatibilityAdvisor.assess(source)
            repeat(64) {
                val repeated = ModelCompatibilityAdvisor.assess(source)
                assertEquals(first.level, repeated.level)
                assertEquals(first.estimatedWorkingSetBytes, repeated.estimatedWorkingSetBytes)
                assertEquals(first.recommendedContextSize, repeated.recommendedContextSize)
                assertEquals(first.recommendedCpuThreads, repeated.recommendedCpuThreads)
                assertEquals(first.recommendations, repeated.recommendations)
            }
        }
    }
}
