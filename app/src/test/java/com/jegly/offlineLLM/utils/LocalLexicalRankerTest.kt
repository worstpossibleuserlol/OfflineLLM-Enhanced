package com.jegly.offlineLLM.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalLexicalRankerTest {
    @Test
    fun ranksChunksByRelevantTermsAndExactPhrase() {
        val exact = KnowledgeChunk("a", "manual.txt", 0, "Vulkan backend fallback behavior on Android devices")
        val partial = KnowledgeChunk("b", "notes.txt", 0, "Android has a graphics backend")
        val unrelated = KnowledgeChunk("c", "recipes.txt", 0, "A recipe with tomatoes and basil")

        val result = LocalLexicalRanker.search("Vulkan backend fallback", listOf(partial, unrelated, exact))

        assertEquals("a", result.first().sourceId)
        assertTrue(result.none { it.sourceId == "c" })
    }

    @Test
    fun handlesBlankQueriesAndClampsResultLimit() {
        val chunks = (0..15).map {
            KnowledgeChunk("doc-$it", "notes-$it.txt", it, "local model memory and context management")
        }

        assertTrue(LocalLexicalRanker.search("   ", chunks).isEmpty())
        assertEquals(10, LocalLexicalRanker.search("model context", chunks, limit = 100).size)
        assertEquals(1, LocalLexicalRanker.search("model context", chunks, limit = 0).size)
    }

    @Test
    fun matchingSourceNameProvidesOnlyAModestTieBreakingBoost() {
        val bodyMatch = KnowledgeChunk("a", "general.txt", 0, "Mali GPU backend information")
        val sourceMatch = KnowledgeChunk("b", "mali-notes.txt", 0, "GPU backend information")

        val result = LocalLexicalRanker.search("Mali GPU backend", listOf(bodyMatch, sourceMatch))

        assertTrue(result.isNotEmpty())
        assertEquals("a", result.first().sourceId)
    }
}
