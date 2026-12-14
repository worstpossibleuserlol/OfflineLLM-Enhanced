package com.jegly.offlineLLM.utils

import java.util.Locale
import kotlin.math.sqrt
import kotlin.math.roundToInt

/**
 * Deterministic, offline feature-hash vectors. This is intentionally not described
 * as a pretrained language-model embedding: it captures word/subword overlap and
 * spelling variants without a second model download or network dependency.
 */
object LocalFeatureEmbedding {
    const val DIMENSIONS = 96
    private val tokenPattern = Regex("[\\p{L}\\p{N}_]{2,}")
    private val stopWords = setOf(
        "the", "and", "for", "with", "that", "this", "from", "are", "was",
        "were", "have", "has", "had", "you", "your", "into", "about", "not",
        "but", "can", "could", "should", "would", "will", "what", "when",
        "where", "which", "who", "how", "why", "then", "than", "there"
    )

    fun embed(text: String): List<Int> {
        val vector = FloatArray(DIMENSIONS)
        val tokens = tokenPattern.findAll(text.lowercase(Locale.ROOT).take(16_384))
            .map { it.value }
            .filter { it !in stopWords }
            .distinct()
            .take(512)
            .toList()

        for (token in tokens) {
            addFeature("w:" + token, vector, 1.8f)
            val bounded = "^" + token + "$"
            for (size in 3..5) {
                if (bounded.length < size) continue
                for (start in 0..(bounded.length - size)) {
                    addFeature("c:" + bounded.substring(start, start + size), vector, 0.45f)
                }
            }
        }

        val norm = sqrt(vector.sumOf { (it * it).toDouble() }).toFloat()
        if (norm <= 0f || !norm.isFinite()) return List(DIMENSIONS) { 0 }
        return vector.map { value ->
            ((value / norm) * 127f).roundToInt().coerceIn(-127, 127)
        }
    }

    fun cosine(left: List<Int>, right: List<Int>): Float {
        if (left.size != DIMENSIONS || right.size != DIMENSIONS) return 0f
        var dot = 0.0
        var leftNorm = 0.0
        var rightNorm = 0.0
        for (index in 0 until DIMENSIONS) {
            val a = left[index].toDouble()
            val b = right[index].toDouble()
            dot += a * b
            leftNorm += a * a
            rightNorm += b * b
        }
        if (leftNorm <= 0.0 || rightNorm <= 0.0) return 0f
        return (dot / (sqrt(leftNorm) * sqrt(rightNorm))).toFloat().coerceIn(-1f, 1f)
    }

    private fun addFeature(feature: String, vector: FloatArray, weight: Float) {
        var hash = 0x811c9dc5.toInt()
        for (character in feature) {
            hash = (hash xor character.code) * 0x01000193
        }
        val slot = ((hash.toLong() and 0xffffffffL) % DIMENSIONS).toInt()
        val sign = if ((hash and Int.MIN_VALUE) == 0) 1f else -1f
        vector[slot] += sign * weight
    }
}

/** Reciprocal-rank fusion of local lexical ranking and hashed-vector cosine ranking. */
object LocalHybridRetriever {
    private const val RRF_K = 60.0
    private const val LEXICAL_WEIGHT = 0.35
    private const val SEMANTIC_WEIGHT = 0.50
    private const val HASHED_WEIGHT = 0.15
    private const val FALLBACK_LEXICAL_WEIGHT = 0.45
    private const val FALLBACK_HASHED_WEIGHT = 0.55

    /**
     * Combines semantic ONNX embedding rank (when supplied), deterministic hashed
     * feature vectors, and lexical BM25-style rank using reciprocal-rank fusion.
     */
    fun search(
        query: String,
        chunks: List<KnowledgeChunk>,
        limit: Int = 5,
        semanticQueryVector: List<Int>? = null
    ): List<KnowledgeChunk> {
        if (query.isBlank() || chunks.isEmpty()) return emptyList()
        val safeLimit = limit.coerceIn(1, 10)
        val candidateLimit = (safeLimit * 4).coerceIn(10, 40)
        val lexical = LocalLexicalRanker.search(query, chunks, candidateLimit)
        val lexicalRank = lexical.mapIndexed { index, chunk -> key(chunk) to (index + 1) }.toMap()

        val semanticEnabled = semanticQueryVector != null &&
            semanticQueryVector.isNotEmpty() &&
            chunks.any { it.semanticEmbedding.size == semanticQueryVector.size }

        val semanticRank = if (semanticEnabled) {
            chunks.mapNotNull { chunk ->
                val vector = chunk.semanticEmbedding
                if (vector.size != semanticQueryVector!!.size) return@mapNotNull null
                val similarity = cosineQuantized(semanticQueryVector, vector)
                if (similarity <= SEMANTIC_MIN_SIMILARITY) null else chunk to similarity
            }.sortedWith(
                compareByDescending<Pair<KnowledgeChunk, Float>> { it.second }
                    .thenBy { it.first.sourceName.lowercase(Locale.ROOT) }
                    .thenBy { it.first.ordinal }
            ).take(candidateLimit)
                .mapIndexed { index, pair -> key(pair.first) to (index + 1) }
                .toMap()
        } else {
            emptyMap()
        }

        val hashedQuery = LocalFeatureEmbedding.embed(query)
        val hashedRank = if (hashedQuery.any { it != 0 }) {
            chunks.mapNotNull { chunk ->
                val vector = if (chunk.embedding.size == LocalFeatureEmbedding.DIMENSIONS) {
                    chunk.embedding
                } else {
                    LocalFeatureEmbedding.embed(chunk.text)
                }
                val similarity = LocalFeatureEmbedding.cosine(hashedQuery, vector)
                if (similarity <= HASHED_MIN_SIMILARITY) null else chunk to similarity
            }.sortedWith(
                compareByDescending<Pair<KnowledgeChunk, Float>> { it.second }
                    .thenBy { it.first.sourceName.lowercase(Locale.ROOT) }
                    .thenBy { it.first.ordinal }
            ).take(candidateLimit)
                .mapIndexed { index, pair -> key(pair.first) to (index + 1) }
                .toMap()
        } else {
            emptyMap()
        }

        return chunks.mapNotNull { chunk ->
            val id = key(chunk)
            val lexicalPosition = lexicalRank[id]
            val semanticPosition = semanticRank[id]
            val hashedPosition = hashedRank[id]
            if (lexicalPosition == null && semanticPosition == null && hashedPosition == null) {
                return@mapNotNull null
            }

            val score = if (semanticEnabled) {
                (semanticPosition?.let { SEMANTIC_WEIGHT / (RRF_K + it) } ?: 0.0) +
                    (lexicalPosition?.let { LEXICAL_WEIGHT / (RRF_K + it) } ?: 0.0) +
                    (hashedPosition?.let { HASHED_WEIGHT / (RRF_K + it) } ?: 0.0)
            } else {
                (lexicalPosition?.let { FALLBACK_LEXICAL_WEIGHT / (RRF_K + it) } ?: 0.0) +
                    (hashedPosition?.let { FALLBACK_HASHED_WEIGHT / (RRF_K + it) } ?: 0.0)
            }
            chunk to score
        }.sortedWith(
            compareByDescending<Pair<KnowledgeChunk, Double>> { it.second }
                .thenBy { it.first.sourceName.lowercase(Locale.ROOT) }
                .thenBy { it.first.ordinal }
        ).take(safeLimit).map { it.first }
    }

    private fun cosineQuantized(left: List<Int>, right: List<Int>): Float {
        if (left.isEmpty() || left.size != right.size) return 0f
        var dot = 0.0
        var leftNorm = 0.0
        var rightNorm = 0.0
        for (index in left.indices) {
            val a = left[index].toDouble()
            val b = right[index].toDouble()
            dot += a * b
            leftNorm += a * a
            rightNorm += b * b
        }
        if (leftNorm <= 0.0 || rightNorm <= 0.0) return 0f
        return (dot / (kotlin.math.sqrt(leftNorm) * kotlin.math.sqrt(rightNorm)))
            .toFloat().coerceIn(-1f, 1f)
    }

    private fun key(chunk: KnowledgeChunk): String = chunk.sourceId + ":" + chunk.ordinal

    private const val SEMANTIC_MIN_SIMILARITY = 0.05f
    private const val HASHED_MIN_SIMILARITY = 0.015f
}
