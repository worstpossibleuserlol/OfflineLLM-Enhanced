package com.jegly.offlineLLM.utils

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticReportFormatterTest {
    @Test
    fun reportIncludesHardwareAndModelCompatibilityDetails() {
        val report = DiagnosticReportFormatter.format(
            DiagnosticReportInput(
                appVersionName = "5.1.3",
                androidRelease = "16",
                apiLevel = 36,
                manufacturer = "Infinix",
                device = "X6887",
                soc = "Dimensity",
                supportedAbis = listOf("arm64-v8a"),
                cpuCores = 8,
                totalRamBytes = 8_000_000_000,
                availableRamBytes = 3_000_000_000,
                freeStorageBytes = 20_000_000_000,
                vulkanSupported = true,
                vulkanVersion = "1.1",
                gpuBackend = "Mali",
                gpuDriverInfo = "Mali-G610 | vendor=0x13b5 device=0x7093 driverVersionRaw=0x00000001",
                thermalStatus = "none",
                useGpu = false,
                gpuLayers = 0,
                threads = 4,
                contextSize = 4096,
                modelName = "local-model",
                modelArchitecture = "qwen",
                modelSizeBytes = 2_000_000_000,
                modelContextSize = 8192,
                modelTensorCount = 2000,
                modelSha256 = "a".repeat(64),
                recentRuns = listOf("local-model · 12.0 tokens/s · CPU")
            )
        )

        assertTrue(report.contains("Vulkan: detected"))
        assertTrue(report.contains("driverVersionRaw=0x00000001"))
        assertTrue(report.contains("Model architecture: qwen"))
        assertTrue(report.contains("12.0 tokens/s"))
        assertTrue(report.contains("excludes chat text"))
    }

    @Test
    fun reportDoesNotIncludeChatContentsOrPaths() {
        val report = DiagnosticReportFormatter.format(
            DiagnosticReportInput(
                appVersionName = "test",
                androidRelease = "test",
                apiLevel = 1,
                manufacturer = "test",
                device = "test",
                soc = "test",
                supportedAbis = emptyList(),
                cpuCores = 1,
                totalRamBytes = 1,
                availableRamBytes = 1,
                freeStorageBytes = 1,
                vulkanSupported = false,
                vulkanVersion = "",
                gpuBackend = "",
                thermalStatus = "",
                useGpu = false,
                gpuLayers = 0,
                threads = 1,
                contextSize = 2048,
                modelName = "test",
                modelArchitecture = "",
                modelSizeBytes = 1,
                modelContextSize = 1,
                modelTensorCount = 1,
                modelSha256 = "",
                recentRuns = emptyList()
            )
        )

        assertFalse(report.contains("/data/user/"))
        assertFalse(report.contains("private conversation"))
    }
}
