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

@Serializable
data class KnowledgeChunk(val sourceId: String, val sourceName: String, val ordinal: Int, val text: String, val embedding: List<Int> = emptyList(), val semanticEmbedding: List<Int> = emptyList())

class LocalKnowledgeBase(private val context: Context) {
    companion object {
        private const val MAX_INDEX_BYTES = 32L * 1024L * 1024L
        private const val MAX_INDEX_CHUNKS = 20_000
        private const val MAX_CHUNKS_PER_DOCUMENT = 1_000
        // Chat and Settings each own an instance over the same app-private index.
        // Serialize mutations process-wide to prevent lost updates.
        private val processIndexMutex = Mutex()
    }

    private val indexFile = File(context.filesDir, "knowledge/index-v1.json").apply { parentFile?.mkdirs() }
    private val mutex = processIndexMutex
    private val semanticEngineLock = Any()
    private val json = Json { ignoreUnknownKeys = true }
    @Volatile private var cachedSemanticEngine: OnnxSentenceEmbeddingEngine? = null
    @Volatile private var cachedSemanticSignature: String = ""

    suspend fun index(attachment: StoredAttachment) = withContext(Dispatchers.IO) {
        val file = LocalAttachmentStore.fileFor(context, attachment)
        val content = DocumentTextExtractor.extract(file) ?: return@withContext
        val parts = chunkText(content).take(MAX_CHUNKS_PER_DOCUMENT)
        val hashed = parts.map(LocalFeatureEmbedding::embed)
        // Embedding calls and session disposal share one monitor. Without this
        // lease, ViewModel teardown could close OrtSession while native inference
        // is still using it, producing intermittent native crashes.
        val semantic = runCatching {
            synchronized(semanticEngineLock) {
                semanticEngineOrNull()?.let { engine -> embedAll(engine, parts) }
            }
        }.getOrNull()
        val newChunks = parts.mapIndexed { index, part ->
            KnowledgeChunk(
                attachment.id,
                attachment.displayName,
                index,
                part,
                embedding = hashed[index],
                semanticEmbedding = semantic?.getOrNull(index).orEmpty()
            )
        }
        mutex.withLock {
            writeIndex(readIndex().filterNot { it.sourceId == attachment.id } + newChunks)
        }
    }

    /**
     * Returns bounded indexed text for one explicitly attached local source.
     * Used to provide image OCR even when the user's question does not contain
     * any of the recognized words.
     */
    suspend fun sourceExcerpt(sourceId: String, maxChars: Int = 8_000): String? =
        withContext(Dispatchers.IO) {
            require(sourceId.length in 1..128) { "Invalid knowledge source ID." }
            require(maxChars in 1..16_000) { "Source excerpt limit must be 1–16,000 characters." }
            mutex.withLock {
                val text = readIndex()
                    .asSequence()
                    .filter { it.sourceId == sourceId }
                    .sortedBy { it.ordinal }
                    .joinToString("\\n\\n") { chunk ->
                        "Segment ${chunk.ordinal + 1}:\\n${chunk.text}"
                    }
                    .take(maxChars)
                    .trim()
                text.takeIf { it.isNotBlank() }
            }
        }

    suspend fun search(query: String, limit: Int = 5): List<KnowledgeChunk> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        val semanticQuery = runCatching {
            synchronized(semanticEngineLock) {
                semanticEngineOrNull()?.embed(query.take(4096))
            }
        }.getOrNull()
        mutex.withLock {
            LocalHybridRetriever.search(
                query.take(4096),
                readIndex(),
                limit,
                semanticQueryVector = semanticQuery
            )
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

    /** Re-embeds all existing document chunks using the imported local ONNX model. */
    suspend fun rebuildSemanticEmbeddings(batchSize: Int = 8): Int = withContext(Dispatchers.IO) {
        require(batchSize in 1..8) { "Semantic embedding batch size must be 1–8." }
        if (synchronized(semanticEngineLock) { semanticEngineOrNull() == null }) {
            throw IllegalStateException("Import a compatible ONNX sentence-embedding folder first.")
        }
        mutex.withLock {
            val original = readIndex()
            if (original.isEmpty()) return@withLock 0
            val rebuilt = ArrayList<KnowledgeChunk>(original.size)
            for (batch in original.chunked(batchSize)) {
                val vectors = synchronized(semanticEngineLock) {
                    val engine = semanticEngineOrNull()
                        ?: throw IllegalStateException("The ONNX embedding model is no longer available.")
                    engine.embedBatch(batch.map { it.text })
                }
                require(vectors.size == batch.size) { "ONNX engine returned an incomplete embedding batch." }
                batch.forEachIndexed { index, chunk ->
                    rebuilt += chunk.copy(semanticEmbedding = vectors[index])
                }
            }
            writeIndex(rebuilt)
            rebuilt.size
        }
    }

    fun hasSemanticEmbeddingModel(): Boolean = runCatching {
        semanticEngineOrNull() != null
    }.getOrDefault(false)

    fun close() {
        synchronized(semanticEngineLock) {
            cachedSemanticEngine?.close()
            cachedSemanticEngine = null
            cachedSemanticSignature = ""
        }
    }

    private fun semanticEngineOrNull(): OnnxSentenceEmbeddingEngine? =
        synchronized(semanticEngineLock) {
            val model = File(context.filesDir, "knowledge/semantic-embedding/model.onnx")
            val vocab = File(context.filesDir, "knowledge/semantic-embedding/vocab.txt")
            if (!model.isFile || !vocab.isFile) {
                cachedSemanticEngine?.close()
                cachedSemanticEngine = null
                cachedSemanticSignature = ""
                return@synchronized null
            }
            val signature = listOf(model.length(), model.lastModified(), vocab.length(), vocab.lastModified()).joinToString(":")
            if (cachedSemanticSignature == signature && cachedSemanticEngine != null) {
                return@synchronized cachedSemanticEngine
            }
            cachedSemanticEngine?.close()
            val directory = model.parentFile ?: return@synchronized null
            val newEngine = OnnxSentenceEmbeddingEngine(directory)
            cachedSemanticEngine = newEngine
            cachedSemanticSignature = signature
            newEngine
        }

    private fun embedAll(engine: OnnxSentenceEmbeddingEngine, texts: List<String>): List<List<Int>> =
        texts.chunked(8).flatMap { batch -> engine.embedBatch(batch) }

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

        val directory = indexFile.parentFile
            ?: throw IllegalStateException("Knowledge index has no parent directory.")
        val temporary = File.createTempFile("index-v1-", ".tmp", directory)
        try {
            temporary.writeText(serialized, Charsets.UTF_8)
            // Keep the previous valid index intact until the staged snapshot is complete.
            AtomicFilePublisher.publish(temporary, indexFile)
        } finally {
            temporary.delete()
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

}
