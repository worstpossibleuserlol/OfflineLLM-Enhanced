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
    fun atomicallyReplacesOnlyFromAStagedFileInTheSameDirectory() {
        val directory = temporaryFolder.newFolder("atomic-models")
        val staged = File(directory, ".model-stage.part").apply { writeText("new verified model") }
        val destination = File(directory, "bundled.gguf").apply { writeText("old partial model") }

        ModelImportPolicy.atomicReplaceStagedFile(staged, destination)

        assertEquals("new verified model", destination.readText())
        assertFalse(staged.exists())
    }

    @Test
    fun rejectsEmptyOrOutOfDirectoryStagedFilesWithoutChangingDestination() {
        val directory = temporaryFolder.newFolder("atomic-models")
        val outside = temporaryFolder.newFolder("outside")
        val destination = File(directory, "bundled.gguf").apply { writeText("keep this") }
        val escapedStage = File(outside, "staged.part").apply { writeText("new data") }

        try {
            ModelImportPolicy.atomicReplaceStagedFile(escapedStage, destination)
            throw AssertionError("Expected an out-of-directory staged file to be rejected.")
        } catch (_: IllegalArgumentException) {
            // Expected: file publication must stay within the private model directory.
        }
        assertEquals("keep this", destination.readText())
        assertTrue(escapedStage.exists())

        val emptyStage = File(directory, "empty.part").apply { createNewFile() }
        try {
            ModelImportPolicy.atomicReplaceStagedFile(emptyStage, destination)
            throw AssertionError("Expected an empty staged file to be rejected.")
        } catch (_: IllegalArgumentException) {
            // Expected: empty model files must never replace an existing asset.
        }
        assertEquals("keep this", destination.readText())
    }

    @Test
    fun stagingCleanupRecognizesOnlyOwnedImportPartFiles() {
        val directory = temporaryFolder.newFolder("models-cleanup")
        val importPart = File(directory, ".model-import-abandoned.part").apply { writeText("partial") }
        val bundledPart = File(directory, ".bundled-model-abandoned.part").apply { writeText("partial") }
        val hfPart = File(directory, "qwen.gguf.part").apply { writeText("resumable") }
        val regular = File(directory, "qwen.gguf").apply { writeText("model") }
        val outside = File(temporaryFolder.newFolder("outside"), ".model-import-abandoned.part")
            .apply { writeText("do not touch") }

        assertTrue(ModelImportPolicy.isAbandonedImportStagingFile(importPart, directory))
        assertTrue(ModelImportPolicy.isAbandonedImportStagingFile(bundledPart, directory))
        assertFalse(ModelImportPolicy.isAbandonedImportStagingFile(hfPart, directory))
        assertFalse(ModelImportPolicy.isAbandonedImportStagingFile(regular, directory))
        assertFalse(ModelImportPolicy.isAbandonedImportStagingFile(outside, directory))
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
