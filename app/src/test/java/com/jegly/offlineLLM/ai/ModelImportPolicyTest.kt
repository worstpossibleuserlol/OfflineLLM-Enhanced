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

    @Test
    fun repeatedImportsWithTheSameDisplayNameKeepEveryEarlierModel() {
        val directory = temporaryFolder.newFolder("model-library")
        val names = (1..24).map { index ->
            val destination = ModelImportPolicy.nextAvailableFile(directory, "same-model.gguf")
            destination.writeText("model-$index")
            destination.name
        }

        assertEquals("same-model.gguf", names.first())
        assertEquals("same-model_24.gguf", names.last())
        assertEquals(24, directory.listFiles()!!.count { it.extension == "gguf" })
        assertEquals("model-1", File(directory, "same-model.gguf").readText())
        assertEquals("model-24", File(directory, "same-model_24.gguf").readText())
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
        val staleCutoff = System.currentTimeMillis() - 25L * 60L * 60L * 1000L
        val importPart = File(directory, ".model-import-abandoned.part").apply {
            writeText("partial")
            setLastModified(staleCutoff)
        }
        val bundledPart = File(directory, ".bundled-model-abandoned.part").apply {
            writeText("partial")
            setLastModified(staleCutoff)
        }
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
    fun startupCleanupOnlyRecognizesOldOwnedStagingFiles() {
        val directory = temporaryFolder.newFolder("staging-cleanup")
        val now = 1_800_000_000_000L
        val stale = File(directory, ".model-import-stale.part").apply {
            writeText("partial")
            setLastModified(now - 25L * 60L * 60L * 1000L)
        }
        val recent = File(directory, ".bundled-model-active.part").apply {
            writeText("still copying")
            setLastModified(now - 5L * 60L * 1000L)
        }
        val resumable = File(directory, ".hf-resumable-download.part").apply {
            writeText("keep for resume")
            setLastModified(now - 30L * 24L * 60L * 60L * 1000L)
        }

        assertTrue(ModelImportPolicy.isAbandonedImportStagingFile(stale, directory, now))
        assertFalse(ModelImportPolicy.isAbandonedImportStagingFile(recent, directory, now))
        assertFalse(ModelImportPolicy.isAbandonedImportStagingFile(resumable, directory, now))
    }

    @Test
    fun cleanupDoesNotDeleteFilesWithFutureOrUnknownModificationTimes() {
        val directory = temporaryFolder.newFolder("staging-clock")
        val now = 1_800_000_000_000L
        val future = File(directory, ".model-import-future.part").apply {
            writeText("do not delete")
            setLastModified(now + 60_000L)
        }
        assertFalse(ModelImportPolicy.isAbandonedImportStagingFile(future, directory, now))
        assertFalse(
            ModelImportPolicy.isAbandonedImportStagingFile(
                future,
                directory,
                now,
                staleAfterMillis = 0L
            )
        )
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
