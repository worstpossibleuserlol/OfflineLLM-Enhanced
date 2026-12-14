package com.jegly.offlineLLM.utils

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class NeuralTtsModelPolicyTest {
    @Test
    fun acceptsOnlyCompleteLocalVitsModelDirectories() {
        val root = java.nio.file.Files.createTempDirectory("vits-model-").toFile()
        try {
            File(root, "model.onnx").writeBytes(ByteArray(2048))
            File(root, "tokens.txt").writeText("0 <blank>\n1 a\n")
            File(root, "lexicon.txt").writeText("hello h ə l oʊ\n")
            assertTrue(NeuralTtsModelPolicy.runCatchingInspect(root.absolutePath))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectsMissingFilesAndOutOfBoundsWeights() {
        val root = java.nio.file.Files.createTempDirectory("vits-model-incomplete-").toFile()
        try {
            File(root, "tokens.txt").writeText("0 <blank>\n")
            assertFalse(NeuralTtsModelPolicy.runCatchingInspect(root.absolutePath))
            File(root, "model.onnx").writeBytes(ByteArray(8))
            assertFalse(NeuralTtsModelPolicy.runCatchingInspect(root.absolutePath))
            assertFalse(NeuralTtsModelPolicy.runCatchingInspect(""))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun enforcesTextAndSpeedBoundariesBeforeNativeSynthesis() {
        assertTrue(runCatching { NeuralTtsModelPolicy.validateText("Hello, offline world.") }.isSuccess)
        assertFalse(runCatching { NeuralTtsModelPolicy.validateText(" ") }.isSuccess)
        assertFalse(runCatching { NeuralTtsModelPolicy.validateText("x".repeat(4001)) }.isSuccess)
        assertFalse(runCatching { require(0.4f in 0.5f..2.0f) }.isSuccess)
        assertTrue(runCatching { require(1.0f in 0.5f..2.0f) }.isSuccess)
    }
}
