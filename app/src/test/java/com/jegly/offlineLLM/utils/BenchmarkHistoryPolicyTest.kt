package com.jegly.offlineLLM.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BenchmarkHistoryPolicyTest {
    private fun record(id: String) = DeviceBenchmarkRecord(
        id = id,
        timestampMillis = id.toLong(),
        manufacturer = "Test",
        deviceModel = "Device",
        soc = "SoC",
        modelName = "Model",
        gpu = "Mali",
        backend = "Vulkan",
        promptTokens = 128,
        generationTokens = 32,
        repetitions = 2,
        nativeResult = "PP 128: 10 t/s\nTG 32: 5 t/s"
    )

    @Test
    fun appendsWithoutChangingExistingRecords() {
        val original = listOf(record("1"), record("2"))
        val updated = BenchmarkHistoryPolicy.append(original, record("3"), 5)

        assertEquals(listOf("1", "2"), original.map { it.id })
        assertEquals(listOf("1", "2", "3"), updated.map { it.id })
    }

    @Test
    fun capsHistoryAtConfiguredLimitAndKeepsNewestRecords() {
        val original = (1L..10L).map { record(it.toString()) }
        val updated = BenchmarkHistoryPolicy.append(original, record("11"), 4)

        assertEquals(listOf("8", "9", "10", "11"), updated.map { it.id })
    }

    @Test
    fun invalidRetentionLimitIsRejected() {
        assertTrue(runCatching {
            BenchmarkHistoryPolicy.append(emptyList(), record("1"), 0)
        }.isFailure)
    }
}
