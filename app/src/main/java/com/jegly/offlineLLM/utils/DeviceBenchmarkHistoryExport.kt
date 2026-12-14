package com.jegly.offlineLLM.utils

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant

/**
 * Portable benchmark-history export. Includes hardware/model/test metadata and
 * native measurements, but never prompt text, chat content, attachment data or
 * filesystem paths. Dangerous spreadsheet-leading characters are neutralized.
 */
object DeviceBenchmarkHistoryExport {
    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
    }

    fun toJson(records: List<DeviceBenchmarkRecord>): String =
        json.encodeToString(ListSerializer(DeviceBenchmarkRecord.serializer()), records)

    fun toCsv(records: List<DeviceBenchmarkRecord>): String {
        val headers = listOf(
            "timestamp_utc",
            "manufacturer",
            "device_model",
            "soc",
            "android_release",
            "api_level",
            "vulkan_version",
            "gpu_driver_info",
            "gpu",
            "backend_report",
            "model_name",
            "model_sha256",
            "model_size_bytes",
            "context_size",
            "thermal_status",
            "total_ram_bytes",
            "available_ram_bytes",
            "prompt_tokens",
            "generation_tokens",
            "repetitions",
            "native_result"
        )
        val rows = records.map { record ->
            listOf(
                Instant.ofEpochMilli(record.timestampMillis).toString(),
                record.manufacturer,
                record.deviceModel,
                record.soc,
                record.androidRelease,
                record.apiLevel.toString(),
                record.vulkanVersion,
                record.gpuDriverInfo,
                record.gpu,
                record.backend,
                record.modelName,
                record.modelSha256,
                record.modelSizeBytes.toString(),
                record.contextSize.toString(),
                record.thermalStatus,
                record.totalRamBytes.toString(),
                record.availableRamBytes.toString(),
                record.promptTokens.toString(),
                record.generationTokens.toString(),
                record.repetitions.toString(),
                record.nativeResult
            )
        }
        return (listOf(headers) + rows)
            .joinToString(separator = "\r\n") { row -> row.joinToString(",") { csvCell(it) } } + "\r\n"
    }

    private fun csvCell(value: String): String {
        val firstVisible = value.firstOrNull { !it.isWhitespace() }
        val safe = if (firstVisible == '=' || firstVisible == '+' || firstVisible == '-' ||
            firstVisible == '@' || firstVisible == '\t' || firstVisible == '\r'
        ) "'$value" else value
        return "\"" + safe.replace("\"", "\"\"") + "\""
    }
}
