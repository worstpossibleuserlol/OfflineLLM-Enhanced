package com.jegly.offlineLLM.ai

import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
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
    fun queueHasExplicitTwentyItemLimit() {
        val directory = Files.createTempDirectory("download-queue-limit").toFile()
        val queueFile = directory.resolve("queue.json")
        try {
            val entries = (0 until 21).map { entry("model-$it.gguf") }
            assertThrows(IllegalArgumentException::class.java) {
                ModelDownloadQueueStore(queueFile).save(entries)
            }
        } finally {
            directory.deleteRecursively()
        }
    }
}
