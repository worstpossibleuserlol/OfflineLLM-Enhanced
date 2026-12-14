package com.jegly.offlineLLM.utils

import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class DeviceBenchmarkHistoryExportTest {
    private fun sample(result: String = "PP 128: 42.5 t/s\nTG 32: 8.1 t/s") = DeviceBenchmarkRecord(
        timestampMillis = 1_797_000_000_000L,
        manufacturer = "Example",
        deviceModel = "Phone, Pro",
        soc = "SoC \"A\"",
        androidRelease = "16",
        apiLevel = 36,
        vulkanVersion = "1.3.0",
        gpuDriverInfo = "Mali-G610 | vendor=0x13b5 device=0x7093 driverVersionRaw=0x00000001",
        modelSha256 = "a".repeat(64),
        modelSizeBytes = 1_234_567L,
        contextSize = 4096,
        thermalStatus = "light",
        totalRamBytes = 8L * 1024L * 1024L * 1024L,
        availableRamBytes = 3L * 1024L * 1024L * 1024L,
        modelName = "model.gguf",
        gpu = "Mali-G610",
        backend = "CPU feature report\nVulkan available",
        promptTokens = 128,
        generationTokens = 32,
        repetitions = 2,
        nativeResult = result
    )

    @Test
    fun csvExportsCompleteMetadataAndEscapesQuotesCommasAndNewlines() {
        val csv = DeviceBenchmarkHistoryExport.toCsv(listOf(sample()))

        assertTrue(csv.startsWith("\"timestamp_utc\",\"manufacturer\""))
        assertTrue(csv.contains("\"Phone, Pro\""))
        assertTrue(csv.contains("\"SoC \"\"A\"\"\""))
        assertTrue(csv.contains("\"CPU feature report\nVulkan available\""))
        assertTrue(csv.contains("\"aaaaaaaa"))
        assertTrue(csv.contains("\"4096\""))
        assertTrue(csv.contains("\"light\""))
        assertTrue(csv.contains("Mali-G610 | vendor=0x13b5 device=0x7093 driverVersionRaw=0x00000001"))
        assertTrue(csv.contains("\"8589934592\""))
        assertTrue(csv.contains("\"3221225472\""))
        assertTrue(csv.contains("\"PP 128: 42.5 t/s\nTG 32: 8.1 t/s\""))
        assertTrue(csv.endsWith("\r\n"))
    }

    @Test
    fun csvNeutralizesSpreadsheetFormulaCells() {
        val csv = DeviceBenchmarkHistoryExport.toCsv(listOf(sample(result = "=IMPORTDATA(\"example\")")))

        assertTrue(csv.contains("\"'=IMPORTDATA(\"\"example\"\")\""))
        assertFalse(csv.contains(",=IMPORTDATA"))
    }

    @Test
    fun jsonExportRemainsValidAndIncludesExtendedMetadata() {
        val exported = DeviceBenchmarkHistoryExport.toJson(listOf(sample()))

        assertTrue(exported.contains("\"modelSha256\""))
        assertTrue(exported.contains("\"contextSize\": 4096"))
        assertTrue(exported.contains("\"modelSizeBytes\": 1234567"))
        assertTrue(exported.contains("\"thermalStatus\": \"light\""))
        assertTrue(exported.contains("\"gpuDriverInfo\": \"Mali-G610"))
        assertTrue(exported.contains("\"totalRamBytes\": 8589934592"))
    }
}
