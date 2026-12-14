package com.jegly.offlineLLM.ai

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.Assert.assertTrue
import java.io.File
import java.nio.file.Files

class ModelDownloadRegistrationPolicyTest {
    @Test
    fun reusesTheAlreadyRegisteredFileAfterInterruptedQueueCompletion() {
        val directory = Files.createTempDirectory("download-registration-same-").toFile()
        val model = File(directory, "model.gguf").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        try {
            assertEquals(
                DownloadDuplicateResolution.REUSE_EXISTING,
                ModelDownloadRegistrationPolicy.resolve(model.absolutePath, model)
            )
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun discardsASecondDownloadedCopyWhenTheSameContentIsAlreadyRegistered() {
        val directory = Files.createTempDirectory("download-registration-duplicate-").toFile()
        val existing = File(directory, "existing.gguf").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        val downloaded = File(directory, "downloaded.gguf").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        try {
            assertEquals(
                DownloadDuplicateResolution.DISCARD_NEW_DOWNLOAD,
                ModelDownloadRegistrationPolicy.resolve(existing.absolutePath, downloaded)
            )
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun reportsStaleDatabaseEntriesInsteadOfDeletingTheNewDownload() {
        val directory = Files.createTempDirectory("download-registration-stale-").toFile()
        val downloaded = File(directory, "downloaded.gguf").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        try {
            assertEquals(
                DownloadDuplicateResolution.STALE_EXISTING_RECORD,
                ModelDownloadRegistrationPolicy.resolve(File(directory, "missing.gguf").absolutePath, downloaded)
            )
            assertTrue(downloaded.isFile)
        } finally {
            directory.deleteRecursively()
        }
    }
}
