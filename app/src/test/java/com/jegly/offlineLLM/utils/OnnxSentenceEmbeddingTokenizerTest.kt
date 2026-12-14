package com.jegly.offlineLLM.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class OnnxSentenceEmbeddingTokenizerTest {
    @Test
    fun wordPieceTokenizerAddsSpecialTokensAndPadsDeterministically() {
        val vocab = createTempFile(prefix = "wordpiece-", suffix = ".txt")
        vocab.writeText(
            listOf(
                "[PAD]", "[UNK]", "[CLS]", "[SEP]", "hello", "world", "play", "##ing", "!", "café"
            ).joinToString("\n")
        )
        try {
            val tokenizer = WordPieceTokenizer(vocab, maxSequenceLength = 8)
            val first = tokenizer.encode("Hello world!")
            val second = tokenizer.encode("Hello world!")

            assertEquals(listOf(2L, 4L, 5L, 8L, 3L, 0L, 0L, 0L), first.tokenIds.toList())
            assertEquals(listOf(1L, 1L, 1L, 1L, 1L, 0L, 0L, 0L), first.attentionMask.toList())
            assertEquals(first.tokenIds.toList(), second.tokenIds.toList())
        } finally {
            vocab.delete()
        }
    }

    @Test
    fun unknownAndLongTokensFailToUnknownInsteadOfGrowingInput() {
        val vocab = createTempFile(prefix = "wordpiece-", suffix = ".txt")
        vocab.writeText(listOf("[PAD]", "[UNK]", "[CLS]", "[SEP]", "known").joinToString("\n"))
        try {
            val tokenizer = WordPieceTokenizer(vocab, maxSequenceLength = 8)
            val result = tokenizer.encode("unknown " + "x".repeat(150))
            assertEquals(1L, result.tokenIds[1])
            assertEquals(1L, result.tokenIds[2])
            assertEquals(3L, result.tokenIds[3])
            assertEquals(8, result.tokenIds.size)
        } finally {
            vocab.delete()
        }
    }

    @Test
    fun invalidOnnxOutputDimensionsAreRejectedBeforeAllocation() {
        assertEquals(
            128,
            OnnxSentenceEmbeddingEngine.checkedDimension(128L, "hidden size", 4096)
        )
        listOf(0L, -1L, 4097L, Long.MAX_VALUE).forEach { invalid ->
            assertTrue(
                "Expected dimension $invalid to be rejected",
                runCatching {
                    OnnxSentenceEmbeddingEngine.checkedDimension(invalid, "hidden size", 4096)
                }.isFailure
            )
        }
    }

    @Test
    fun quantizedVectorsAreNormalizedAndBounded() {
        val vector = OnnxSentenceEmbeddingEngine.quantizeNormalized(floatArrayOf(3f, 4f, 0f))
        assertEquals(3, vector.size)
        assertTrue(vector.all { it in -127..127 })
        assertTrue(vector[0] in 75..77)
        assertTrue(vector[1] in 100..102)
    }
}
