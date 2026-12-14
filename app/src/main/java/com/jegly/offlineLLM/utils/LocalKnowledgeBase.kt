package com.jegly.offlineLLM.utils

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale

@Serializable
data class KnowledgeChunk(val sourceId: String, val sourceName: String, val ordinal: Int, val text: String)

class LocalKnowledgeBase(private val context: Context) {
    companion object {
        private const val MAX_INDEX_BYTES = 32L * 1024L * 1024L
        private const val MAX_INDEX_CHUNKS = 20_000
        private const val MAX_CHUNKS_PER_DOCUMENT = 1_000
    }

    private val indexFile = File(context.filesDir, "knowledge/index-v1.json").apply { parentFile?.mkdirs() }
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun index(attachment: StoredAttachment) = withContext(Dispatchers.IO) {
        val file = LocalAttachmentStore.fileFor(context, attachment)
        val content = DocumentTextExtractor.extract(file) ?: return@withContext
        val newChunks = chunkText(content).take(MAX_CHUNKS_PER_DOCUMENT)
            .mapIndexed { index, part -> KnowledgeChunk(attachment.id, attachment.displayName, index, part) }
        mutex.withLock { writeIndex(readIndex().filterNot { it.sourceId == attachment.id } + newChunks) }
    }

    suspend fun search(query: String, limit: Int = 5): List<KnowledgeChunk> = withContext(Dispatchers.IO) {
        val terms = tokenize(query).distinct()
        if (terms.isEmpty()) return@withContext emptyList()
        mutex.withLock {
            val chunks = readIndex()
            val documentFrequency = terms.associateWith { term -> chunks.count { tokenize(it.text).contains(term) }.coerceAtLeast(1) }
            chunks.mapNotNull { chunk ->
                val words = tokenize(chunk.text)
                if (words.isEmpty()) return@mapNotNull null
                val score = terms.sumOf { term ->
                    val count = words.count { it == term }
                    if (count == 0) 0.0 else {
                        val idf = kotlin.math.ln(1.0 + chunks.size.toDouble() / documentFrequency.getValue(term).toDouble())
                        idf * (count * 2.2) / (count + 1.2 * (0.25 + 0.75 * words.size / 180.0))
                    }
                }
                if (score <= 0.0) null else chunk to score
            }.sortedByDescending { it.second }.take(limit.coerceIn(1, 10)).map { it.first }
        }
    }

    suspend fun remove(sourceId: String) = withContext(Dispatchers.IO) {
        mutex.withLock { writeIndex(readIndex().filterNot { it.sourceId == sourceId }) }
    }
    suspend fun retainSources(sourceIds: Set<String>): Int = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = readIndex()
            val retained = current.filter { it.sourceId in sourceIds }
            val removed = current.size - retained.size
            if (removed > 0) writeIndex(retained)
            removed
        }
    }

    suspend fun clear() = withContext(Dispatchers.IO) { mutex.withLock { writeIndex(emptyList()) } }

    private fun readIndex(): List<KnowledgeChunk> =
        if (!indexFile.isFile || indexFile.length() > MAX_INDEX_BYTES) emptyList()
        else runCatching { json.decodeFromString<List<KnowledgeChunk>>(indexFile.readText()) }.getOrDefault(emptyList())

    private fun writeIndex(chunks: List<KnowledgeChunk>) {
        val bounded = chunks.takeLast(MAX_INDEX_CHUNKS)
        var retained = bounded
        var serialized = json.encodeToString(retained)
        while (serialized.toByteArray(Charsets.UTF_8).size > MAX_INDEX_BYTES && retained.isNotEmpty()) {
            retained = retained.drop((retained.size / 10).coerceAtLeast(1))
            serialized = json.encodeToString(retained)
        }

        val tmp = File(indexFile.parentFile, "index-v1.json.tmp")
        tmp.writeText(serialized)
        if (!tmp.renameTo(indexFile)) {
            indexFile.writeText(tmp.readText())
            tmp.delete()
        }
    }

    private fun chunkText(text: String): List<String> {
        val normalized = text.replace("\r\n", "\n").trim()
        if (normalized.isEmpty()) return emptyList()
        val size = 1200
        val overlap = 160
        val chunks = mutableListOf<String>()
        var start = 0
        while (start < normalized.length) {
            var end = minOf(start + size, normalized.length)
            if (end < normalized.length) {
                val boundary = normalized.lastIndexOf('\n', end)
                if (boundary > start + size / 2) end = boundary
            }
            chunks += normalized.substring(start, end).trim()
            if (end >= normalized.length) break
            start = (end - overlap).coerceAtLeast(start + 1)
        }
        return chunks.filter { it.isNotBlank() }
    }

    private fun tokenize(text: String): List<String> =
        Regex("[\\p{L}\\p{N}_]{2,}").findAll(text.lowercase(Locale.ROOT)).map { it.value }.toList()
}
