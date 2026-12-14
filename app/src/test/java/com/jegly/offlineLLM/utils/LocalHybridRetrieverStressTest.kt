package com.jegly.offlineLLM.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Callable
import java.util.concurrent.Executors

class LocalHybridRetrieverStressTest {
    @Test
    fun hybridRetrieverHandlesLargeBoundedIndexesAndRepeatedQueries() {
        val chunks = (0 until 800).map { index ->
            val content = when (index % 4) {
                0 -> "Android application local document storage index $index"
                1 -> "GPU Vulkan backend device compatibility report $index"
                2 -> "Audio speech recognition transcription notes $index"
                else -> "Database migration integrity and backup guide $index"
            }
            KnowledgeChunk(
                sourceId = "source-\${index / 20}",
                sourceName = "document-\${index / 20}.txt",
                ordinal = index % 20,
                text = content,
                embedding = LocalFeatureEmbedding.embed(content)
            )
        }

        repeat(100) {
            val result = LocalHybridRetriever.search("Android local document", chunks, 5)
            assertEquals(5, result.size)
            assertTrue(result.all { chunk -> chunk in chunks })
        }
    }

    @Test
    fun embeddingAndSearchAreSafeUnderConcurrentReadLoad() {
        val chunks = (0 until 160).map { index ->
            val content = "Mali Adreno local inference benchmark result model $index"
            KnowledgeChunk("s$index", "benchmark-$index.txt", 0, content, LocalFeatureEmbedding.embed(content))
        }
        val pool = Executors.newFixedThreadPool(8)
        try {
            val tasks = (0 until 128).map { index ->
                Callable {
                    val query = if (index % 2 == 0) "Mali inference benchmark" else "Adreno model result"
                    LocalHybridRetriever.search(query, chunks, 4)
                }
            }
            val results = pool.invokeAll(tasks).map { it.get() }
            assertTrue(results.all { it.size <= 4 })
            assertTrue(results.all { rows -> rows.all { it in chunks } })
        } finally {
            pool.shutdownNow()
        }
    }
}
