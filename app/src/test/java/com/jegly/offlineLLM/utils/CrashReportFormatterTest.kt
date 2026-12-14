package com.jegly.offlineLLM.utils

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashReportFormatterTest {
    @Test
    fun reportIncludesEnvironmentAndExceptionMetadata() {
        val report = CrashReportFormatter.format(
            CrashReportInput(
                timestampMillis = 1234L,
                threadName = "main",
                androidRelease = "16",
                apiLevel = 36,
                manufacturer = "Example",
                device = "device",
                supportedAbis = listOf("arm64-v8a"),
                exceptionChain = listOf("java.lang.IllegalStateException" to "invalid state"),
                stackFrames = listOf("com.example.App.run(App.kt:42)")
            )
        )

        assertTrue(report.contains("Android: 16 (API 36)"))
        assertTrue(report.contains("App: unknown (0)"))
        assertTrue(report.contains("java.lang.IllegalStateException"))
        assertTrue(report.contains("App.kt:42"))
        assertTrue(report.contains("never uploaded automatically"))
    }

    @Test
    fun reportRedactsCommonPrivateStoragePaths() {
        val cleaned = CrashReportFormatter.sanitize(
            "Failed at /data/user/0/com.example/files/model.gguf and /storage/emulated/0/Download/model.gguf"
        )

        assertFalse(cleaned.contains("/data/user/0/"))
        assertFalse(cleaned.contains("/storage/emulated/0/"))
        assertTrue(cleaned.contains("<app-private-path>"))
        assertTrue(cleaned.contains("<shared-storage-path>"))
    }

    @Test
    fun reportIsBoundedAndFlattensControlCharacters() {
        val cleaned = CrashReportFormatter.sanitize("first\nsecond\tthird")
        assertTrue(cleaned.contains("first second third"))

        val report = CrashReportFormatter.format(
            CrashReportInput(
                timestampMillis = 1L,
                threadName = "main",
                androidRelease = "test",
                apiLevel = 1,
                manufacturer = "test",
                device = "test",
                supportedAbis = emptyList(),
                exceptionChain = listOf("failure" to "x".repeat(5000)),
                stackFrames = listOf("frame".repeat(10000))
            )
        )
        assertTrue(report.length <= CrashReportFormatter.MAX_REPORT_CHARS)
    }
}
