package com.jegly.offlineLLM.utils

import java.io.File
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AttachmentCleanupTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun removesOldUnreferencedAttachmentDirectory() {
        val root = temporaryFolder.newFolder("attachments")
        val id = UUID.randomUUID().toString()
        val directory = File(root, id).apply { mkdirs() }
        File(directory, "report.pdf").writeText("local")
        directory.setLastModified(1_000L)

        val removed = LocalAttachmentStore.cleanupUnreferencedDirectories(
            root = root,
            referencedIds = emptySet(),
            cutoffTimeMillis = 2_000L
        )

        assertEquals(1, removed)
        assertTrue(!directory.exists())
    }

    @Test
    fun keepsReferencedAttachmentEvenWhenItIsOld() {
        val root = temporaryFolder.newFolder("attachments")
        val id = UUID.randomUUID().toString()
        val directory = File(root, id).apply { mkdirs() }
        File(directory, "report.pdf").writeText("local")
        directory.setLastModified(1_000L)

        val removed = LocalAttachmentStore.cleanupUnreferencedDirectories(
            root = root,
            referencedIds = setOf(id),
            cutoffTimeMillis = 2_000L
        )

        assertEquals(0, removed)
        assertTrue(directory.exists())
    }

    @Test
    fun leavesRecentUnreferencedAttachmentForGracePeriod() {
        val root = temporaryFolder.newFolder("attachments")
        val id = UUID.randomUUID().toString()
        val directory = File(root, id).apply { mkdirs() }
        File(directory, "draft.pdf").writeText("draft")
        directory.setLastModified(9_000L)

        val removed = LocalAttachmentStore.cleanupUnreferencedDirectories(
            root = root,
            referencedIds = emptySet(),
            cutoffTimeMillis = 8_000L
        )

        assertEquals(0, removed)
        assertTrue(directory.exists())
    }

    @Test
    fun ignoresNonUuidDirectories() {
        val root = temporaryFolder.newFolder("attachments")
        val directory = File(root, "legacy-directory").apply { mkdirs() }
        File(directory, "keep.txt").writeText("do not touch")

        val removed = LocalAttachmentStore.cleanupUnreferencedDirectories(
            root = root,
            referencedIds = emptySet(),
            cutoffTimeMillis = Long.MAX_VALUE
        )

        assertEquals(0, removed)
        assertTrue(directory.exists())
    }
}
