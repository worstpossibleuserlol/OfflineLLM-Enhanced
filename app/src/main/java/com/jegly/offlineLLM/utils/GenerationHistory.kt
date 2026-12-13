package com.jegly.offlineLLM.utils

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class GenerationSample(
    val modelId: String, val backend: String, val tokensPerSecond: Float,
    val durationSeconds: Int, val contextUsed: Int, val timestamp: Long = System.currentTimeMillis()
)

class GenerationHistory(context: Context) {
    private val historyFile = File(context.filesDir, "diagnostics/generation-history.json").apply { parentFile?.mkdirs() }
    private val json = Json { ignoreUnknownKeys = true }

    @Synchronized fun record(modelId: String, backend: String, tokensPerSecond: Float, durationSeconds: Int, contextUsed: Int) {
        if (!tokensPerSecond.isFinite() || tokensPerSecond < 0f) return
        val samples = read().takeLast(199) + GenerationSample(modelId, backend.take(400), tokensPerSecond, durationSeconds.coerceAtLeast(0), contextUsed.coerceAtLeast(0))
        val tmp = File(historyFile.parentFile, "generation-history.json.tmp")
        tmp.writeText(json.encodeToString(samples))
        if (!tmp.renameTo(historyFile)) { historyFile.writeText(tmp.readText()); tmp.delete() }
    }
    @Synchronized fun getRecent(limit: Int = 50): List<GenerationSample> = read().takeLast(limit.coerceIn(1,200))
    @Synchronized fun clear() { historyFile.delete() }
    private fun read(): List<GenerationSample> =
        if (!historyFile.exists()) emptyList()
        else runCatching { json.decodeFromString<List<GenerationSample>>(historyFile.readText()) }.getOrDefault(emptyList())
}
