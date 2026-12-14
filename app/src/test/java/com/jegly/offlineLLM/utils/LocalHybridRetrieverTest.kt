package com.jegly.offlineLLM.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalHybridRetrieverTest {
    @Test
    fun embeddingIsDeterministicAndBounded() {
        val text = "Searching document contents on a mobile device"
        val first = LocalFeatureEmbedding.embed(text)
        val second = LocalFeatureEmbedding.embed(text)

        assertEquals(LocalFeatureEmbedding.DIMENSIONS, first.size)
        assertEquals(first, second)
        assertTrue(first.all { it in -127..127 })
        assertTrue(LocalFeatureEmbedding.cosine(first, first) > 0.99f)
    }

    @Test
    fun hybridSearchKeepsLexicalMatchesAndRanksSubwordOverlap() {
        val chunks = listOf(
            KnowledgeChunk("1", "manual.txt", 0, "The application stores documents in local storage."),
            KnowledgeChunk("2", "science.txt", 0, "Photosynthesis converts light into chemical energy."),
            KnowledgeChunk("3", "notes.txt", 0, "Document storage is handled by the mobile application.")
        ).map { it.copy(embedding = LocalFeatureEmbedding.embed(it.text)) }

        val results = LocalHybridRetriever.search("document storage application", chunks, 2)

        assertEquals(2, results.size)
        assertTrue(results.first().sourceName == "manual.txt" || results.first().sourceName == "notes.txt")
    }

    @Test
    fun oldChunksWithoutStoredVectorsAreEmbeddedOnDemand() {
        val legacy = KnowledgeChunk("old", "legacy.txt", 0, "A document can be searched locally.")
        val results = LocalHybridRetriever.search("document searched locally", listOf(legacy), 3)

        assertEquals(1, results.size)
        assertEquals("legacy.txt", results.first().sourceName)
    }
}
