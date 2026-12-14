package com.jegly.offlineLLM.utils

import android.content.Context
import android.util.AtomicFile
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

@Serializable
data class DeviceBenchmarkRecord(
    val id: String = UUID.randomUUID().toString(),
    val timestampMillis: Long,
    val manufacturer: String,
    val deviceModel: String,
    val soc: String,
    val androidRelease: String = "",
    val apiLevel: Int = 0,
    val vulkanVersion: String = "",
    val gpuDriverInfo: String = "",
    val modelSha256: String = "",
    val modelSizeBytes: Long = 0L,
    val contextSize: Int = 0,
    val thermalStatus: String = "unknown",
    val totalRamBytes: Long = 0L,
    val availableRamBytes: Long = 0L,
    val modelName: String,
    val gpu: String,
    val backend: String,
    val promptTokens: Int,
    val generationTokens: Int,
    val repetitions: Int,
    val nativeResult: String
)

/** Keeps a bounded local history; benchmark data never leaves app-private storage. */
object BenchmarkHistoryPolicy {
    fun append(
        existing: List<DeviceBenchmarkRecord>,
        record: DeviceBenchmarkRecord,
        maxRecords: Int = 40
    ): List<DeviceBenchmarkRecord> {
        require(maxRecords in 1..200) { "Benchmark history cap must be 1–200 records." }
        return (existing + record).takeLast(maxRecords)
    }
}

class DeviceBenchmarkHistoryStore(context: Context) {
    private val file = AtomicFile(File(context.filesDir, "device_benchmark_history.json"))
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Synchronized
    fun load(): List<DeviceBenchmarkRecord> {
        if (!file.baseFile.exists()) return emptyList()
        return runCatching {
            file.openRead().bufferedReader().use {
                json.decodeFromString(
                    ListSerializer(DeviceBenchmarkRecord.serializer()),
                    it.readText()
                )
            }.takeLast(MAX_RECORDS)
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun append(record: DeviceBenchmarkRecord): List<DeviceBenchmarkRecord> {
        val updated = BenchmarkHistoryPolicy.append(load(), record, MAX_RECORDS)
        val stream = file.startWrite()
        try {
            stream.write(
                json.encodeToString(
                    ListSerializer(DeviceBenchmarkRecord.serializer()),
                    updated
                ).toByteArray(Charsets.UTF_8)
            )
            file.finishWrite(stream)
        } catch (error: Exception) {
            file.failWrite(stream)
            throw error
        }
        return updated
    }

    companion object {
        private const val MAX_RECORDS = 40
    }
}
