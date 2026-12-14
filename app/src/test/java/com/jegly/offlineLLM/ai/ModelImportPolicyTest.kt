package com.jegly.offlineLLM.ai

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModelImportPolicyTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun sanitizesProviderPathAndUppercaseExtension() {
        assertEquals(
            "My_Model.gguf",
            ModelImportPolicy.sanitizeGgufFileName("../../My Model.GGUF")
        )
    }

    @Test
    fun rejectsNonGgufAndMissingNames() {
        assertNull(ModelImportPolicy.sanitizeGgufFileName(null))
        assertNull(ModelImportPolicy.sanitizeGgufFileName("model.bin"))
        assertNull(ModelImportPolicy.sanitizeGgufFileName("   "))
    }

    @Test
    fun allocatesAnotherNameInsteadOfOverwritingExistingModel() {
        val directory = temporaryFolder.newFolder("models")
        val first = File(directory, "qwen.gguf").apply { writeText("first") }

        val second = ModelImportPolicy.nextAvailableFile(directory, "qwen.gguf")

        assertNotEquals(first.canonicalFile, second.canonicalFile)
        assertEquals("qwen_2.gguf", second.name)
        assertEquals("first", first.readText())
    }

    @Test(expected = IllegalArgumentException::class)
    fun refusesUnsanitizedDestinationName() {
        ModelImportPolicy.nextAvailableFile(temporaryFolder.root, "../outside.gguf")
    }

    @Test
    fun comparesOnlyValidSha256Fingerprints() {
        val hash = "a".repeat(64)
        assertTrue(ModelImportPolicy.hasSameFingerprint(hash, hash.uppercase()))
        assertFalse(ModelImportPolicy.hasSameFingerprint("", hash))
        assertFalse(ModelImportPolicy.hasSameFingerprint("not-a-hash", hash))
        assertFalse(ModelImportPolicy.hasSameFingerprint(hash, "b".repeat(63)))
    }
}
