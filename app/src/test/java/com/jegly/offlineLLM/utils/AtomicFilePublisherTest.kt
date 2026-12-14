package com.jegly.offlineLLM.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AtomicFilePublisherTest {
    @Test
    fun replacesExistingOutputOnlyAfterACompleteStagedFileExists() {
        val directory = Files.createTempDirectory("atomic-publish-").toFile()
        val destination = File(directory, "speech.wav")
        val staged = File(directory, ".speech.wav.pending")
        try {
            destination.writeText("previous-good-audio")
            assertThrows(IllegalArgumentException::class.java) {
                AtomicFilePublisher.publish(staged, destination)
            }
            assertEquals("previous-good-audio", destination.readText())

            staged.writeText("new-complete-audio")
            val published = AtomicFilePublisher.publish(staged, destination)

            assertEquals(destination.canonicalFile, published.canonicalFile)
            assertEquals("new-complete-audio", destination.readText())
            assertFalse(staged.exists())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun rejectsStagingFilesFromAnotherDirectory() {
        val root = Files.createTempDirectory("atomic-publish-root-").toFile()
        val other = Files.createTempDirectory("atomic-publish-other-").toFile()
        val destination = File(root, "speech.wav")
        val staged = File(other, "pending.wav")
        try {
            destination.writeText("previous-good-audio")
            staged.writeText("replacement-audio")

            assertThrows(IllegalArgumentException::class.java) {
                AtomicFilePublisher.publish(staged, destination)
            }

            assertEquals("previous-good-audio", destination.readText())
            assertTrue(staged.isFile)
        } finally {
            root.deleteRecursively()
            other.deleteRecursively()
        }
    }
}
