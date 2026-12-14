package com.jegly.offlineLLM.utils

import java.util.Locale
import kotlin.math.ln

/**
 * Bounded, allocation-conscious lexical retrieval for the on-device document index.
 * This is intentionally lexical search, not semantic/embedding retrieval.
 */
object LocalLexicalRanker {
    private val tokenPattern = Regex("[\\p{L}\\p{N}_]{2,}")

    fun search(query: String, chunks: List<KnowledgeChunk>, limit: Int = 5): List<KnowledgeChunk> {
        val normalizedQuery = normalize(query).take(4096)
        val queryTerms = tokenize(normalizedQuery).distinct()
        if (queryTerms.isEmpty() || chunks.isEmpty()) return emptyList()

        // Tokenize each chunk exactly once per search request. The prior approach
        // re-tokenized every chunk once per query term, amplifying CPU work on phones.
        val prepared = chunks.map { chunk ->
            val frequencies = tokenize(chunk.text).groupingBy { it }.eachCount()
            val sourceTerms = tokenize(chunk.sourceName).toSet()
            PreparedChunk(chunk, frequencies, sourceTerms, frequencies.values.sum())
        }

        val documentFrequency = queryTerms.associateWith { term ->
            prepared.count { term in it.termFrequencies }.coerceAtLeast(1)
        }
        val safeLimit = limit.coerceIn(1, 10)

        return prepared.mapNotNull { item ->
            if (item.totalTerms == 0) return@mapNotNull null
            var score = queryTerms.sumOf { term ->
                val count = item.termFrequencies[term] ?: 0
                if (count == 0) 0.0 else {
                    val idf = ln(1.0 + prepared.size.toDouble() / documentFrequency.getValue(term).toDouble())
                    idf * (count * 2.2) / (count + 1.2 * (0.25 + 0.75 * item.totalTerms / 180.0))
                }
            }

            // Small, bounded boosts help exact phrases and filenames without
            // allowing metadata alone to overwhelm actual document text matches.
            if (normalizedQuery.length >= 3 && normalize(item.chunk.text).contains(normalizedQuery)) {
                score += 0.35
            }
            score += queryTerms.count { it in item.sourceTerms } * 0.12

            if (score <= 0.0) null else ScoredChunk(item.chunk, score)
        }
            .sortedWith(
                compareByDescending<ScoredChunk> { it.score }
                    .thenBy { it.chunk.sourceName.lowercase(Locale.ROOT) }
                    .thenBy { it.chunk.ordinal }
            )
            .take(safeLimit)
            .map { it.chunk }
    }

    private fun normalize(value: String): String =
        value.lowercase(Locale.ROOT).replace(Regex("\\s+"), " ").trim()

    private fun tokenize(value: String): List<String> =
        tokenPattern.findAll(value).map { it.value }.toList()

    private data class PreparedChunk(
        val chunk: KnowledgeChunk,
        val termFrequencies: Map<String, Int>,
        val sourceTerms: Set<String>,
        val totalTerms: Int
    )

    private data class ScoredChunk(val chunk: KnowledgeChunk, val score: Double)
}
