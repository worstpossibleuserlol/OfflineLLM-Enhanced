package com.jegly.offlineLLM.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceBenchmarkHistoryPolicyTest {
    private fun record(index: Int) = DeviceBenchmarkRecord(
        id = "benchmark-$index",
        timestampMillis = index.toLong(),
        manufacturer = "Test",
        deviceModel = "Device-$index",
        soc = "SoC-$index",
        modelName = "model.gguf",
        gpu = if (index % 2 == 0) "Mali" else "Adreno",
        backend = if (index % 2 == 0) "Vulkan" else "CPU",
        promptTokens = 128,
        generationTokens = 32,
        repetitions = 2,
        nativeResult = "PP 128: 100 t/s\nTG 32: 20 t/s"
    )

    @Test
    fun historyIsAppendOnlyWithinLimitAndKeepsNewestRecords() {
        val entries = (0 until 400).fold(emptyList<DeviceBenchmarkRecord>()) { current, index ->
            BenchmarkHistoryPolicy.append(current, record(index), maxRecords = 40)
        }

        assertEquals(40, entries.size)
        assertEquals("benchmark-360", entries.first().id)
        assertEquals("benchmark-399", entries.last().id)
    }

    @Test
    fun repeatedAppendKeepsStableOrderAndDoesNotMutateInputList() {
        val original = listOf(record(1), record(2))
        val appended = BenchmarkHistoryPolicy.append(original, record(3), maxRecords = 10)

        assertEquals(listOf("benchmark-1", "benchmark-2"), original.map { it.id })
        assertEquals(listOf("benchmark-1", "benchmark-2", "benchmark-3"), appended.map { it.id })
    }

    @Test
    fun invalidHistoryLimitsFailClosed() {
        assertThrows(IllegalArgumentException::class.java) {
            BenchmarkHistoryPolicy.append(emptyList(), record(0), maxRecords = 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            BenchmarkHistoryPolicy.append(emptyList(), record(0), maxRecords = 201)
        }
        assertTrue(BenchmarkHistoryPolicy.append(emptyList(), record(0), maxRecords = 1).size == 1)
    }
}
