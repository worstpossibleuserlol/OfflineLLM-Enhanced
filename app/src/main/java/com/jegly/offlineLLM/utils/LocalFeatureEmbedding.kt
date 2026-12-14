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
    private const val DENSE_WEIGHT = 0.55
    private const val LEXICAL_WEIGHT = 0.45

    fun search(query: String, chunks: List<KnowledgeChunk>, limit: Int = 5): List<KnowledgeChunk> {
        if (query.isBlank() || chunks.isEmpty()) return emptyList()
        val safeLimit = limit.coerceIn(1, 10)
        val queryVector = LocalFeatureEmbedding.embed(query)
        if (queryVector.all { it == 0 }) return LocalLexicalRanker.search(query, chunks, safeLimit)

        val candidateLimit = (safeLimit * 4).coerceIn(10, 40)
        val lexical = LocalLexicalRanker.search(query, chunks, candidateLimit)
        val lexicalRank = lexical.mapIndexed { index, chunk -> key(chunk) to (index + 1) }.toMap()

        val denseRank = chunks.mapNotNull { chunk ->
            val vector = if (chunk.embedding.size == LocalFeatureEmbedding.DIMENSIONS) {
                chunk.embedding
            } else {
                LocalFeatureEmbedding.embed(chunk.text)
            }
            val similarity = LocalFeatureEmbedding.cosine(queryVector, vector)
            if (similarity <= 0.015f) null else chunk to similarity
        }.sortedWith(
            compareByDescending<Pair<KnowledgeChunk, Float>> { it.second }
                .thenBy { it.first.sourceName.lowercase(Locale.ROOT) }
                .thenBy { it.first.ordinal }
        ).take(candidateLimit)
            .mapIndexed { index, item -> key(item.first) to (index + 1) }
            .toMap()

        return chunks.mapNotNull { chunk ->
            val lexicalPosition = lexicalRank[key(chunk)]
            val densePosition = denseRank[key(chunk)]
            if (lexicalPosition == null && densePosition == null) return@mapNotNull null
            val score = (densePosition?.let { DENSE_WEIGHT / (RRF_K + it) } ?: 0.0) +
                (lexicalPosition?.let { LEXICAL_WEIGHT / (RRF_K + it) } ?: 0.0)
            chunk to score
        }.sortedWith(
            compareByDescending<Pair<KnowledgeChunk, Double>> { it.second }
                .thenBy { it.first.sourceName.lowercase(Locale.ROOT) }
                .thenBy { it.first.ordinal }
        ).take(safeLimit).map { it.first }
    }

    private fun key(chunk: KnowledgeChunk): String = chunk.sourceId + ":" + chunk.ordinal
}
