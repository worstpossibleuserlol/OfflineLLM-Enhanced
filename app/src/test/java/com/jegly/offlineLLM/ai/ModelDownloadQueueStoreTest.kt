package com.jegly.offlineLLM.ai

import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelDownloadQueueStoreTest {
    private fun entry(name: String) = HubModelFile(
        repositoryId = "owner/model",
        revision = "main",
        filename = name,
        sizeBytes = 1024L,
        sha256 = null
    )

    @Test
    fun queueIdentityIgnoresOptionalMetadataRefresh() {
        val original = entry("model.gguf")
        val refreshed = original.copy(
            sizeBytes = 2048L,
            sha256 = "a".repeat(64)
        )
        assertTrue(ModelDownloadIdentityPolicy.matches(original, refreshed))
        assertFalse(ModelDownloadIdentityPolicy.matches(original, refreshed.copy(revision = "other-revision")))
    }

    @Test
    fun queueRejectsSameModelIdentityEvenWhenMetadataDiffers() {
        val directory = Files.createTempDirectory("download-queue-metadata-duplicate").toFile()
        val queueFile = directory.resolve("queue.json")
        try {
            val original = entry("same.gguf")
            val refreshed = original.copy(sizeBytes = 2048L, sha256 = "b".repeat(64))
            assertThrows(IllegalArgumentException::class.java) {
                ModelDownloadQueueStore(queueFile).save(listOf(original, refreshed))
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun queueSurvivesStoreRecreationInOrder() {
        val directory = Files.createTempDirectory("download-queue").toFile()
        val queueFile = directory.resolve("queue.json")
        try {
            val entries = listOf(entry("first.gguf"), entry("nested/second.gguf"))
            ModelDownloadQueueStore(queueFile).save(entries)
            assertEquals(entries, ModelDownloadQueueStore(queueFile).load())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun duplicateAndUnsafeEntriesAreNotPersisted() {
        val directory = Files.createTempDirectory("download-queue-invalid").toFile()
        val queueFile = directory.resolve("queue.json")
        try {
            val store = ModelDownloadQueueStore(queueFile)
            assertThrows(IllegalArgumentException::class.java) {
                store.save(listOf(entry("same.gguf"), entry("same.gguf")))
            }
            assertEquals(emptyList<HubModelFile>(), store.load())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun queueAcceptsMoreThanTwentyDistinctModels() {
        val directory = Files.createTempDirectory("download-queue-unbounded").toFile()
        val queueFile = directory.resolve("queue.json")
        try {
            val entries = (0 until 21).map { entry("model-$it.gguf") }
            val store = ModelDownloadQueueStore(queueFile)
            store.save(entries)
            assertEquals(entries, store.load())
        } finally {
            directory.deleteRecursively()
        }
    }
}
