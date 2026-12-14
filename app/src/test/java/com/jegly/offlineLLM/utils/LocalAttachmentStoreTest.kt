package com.jegly.offlineLLM.utils

import java.io.File
import java.util.UUID
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalAttachmentStoreTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private fun attachment(id: String, relativePath: String) = StoredAttachment(
        id = id,
        displayName = "safe.pdf",
        mimeType = "application/pdf",
        sizeBytes = 128,
        sha256 = "0".repeat(64),
        relativePath = relativePath,
        kind = "document",
        details = "test fixture",
        isTextIndexed = false
    )

    @Test
    fun resolvesAValidAttachmentInsideItsOwnDirectory() {
        val filesDir = temporaryFolder.newFolder("files")
        val id = UUID.randomUUID().toString()
        val attachment = attachment(id, "attachments/$id/safe.pdf")
        File(filesDir, "attachments/$id").mkdirs()

        val resolved = LocalAttachmentStore.resolveAttachmentFile(filesDir, attachment)

        assertEquals(File(filesDir, "attachments/$id/safe.pdf").canonicalFile, resolved)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsPathTraversalOutsideAttachmentDirectory() {
        val filesDir = temporaryFolder.newFolder("files")
        val id = UUID.randomUUID().toString()
        LocalAttachmentStore.resolveAttachmentFile(
            filesDir,
            attachment(id, "attachments/$id/../other/safe.pdf")
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsPathThatBelongsToAnotherAttachmentId() {
        val filesDir = temporaryFolder.newFolder("files")
        val id = UUID.randomUUID().toString()
        val differentId = UUID.randomUUID().toString()
        LocalAttachmentStore.resolveAttachmentFile(
            filesDir,
            attachment(id, "attachments/$differentId/safe.pdf")
        )
    }

    @Test
    fun restoredAttachmentMetadataCannotReferToAnExistingLocalFile() {
        val id = UUID.randomUUID().toString()
        val original = attachment(id, "attachments/$id/safe.pdf").copy(isTextIndexed = true)
        val raw = kotlinx.serialization.json.Json.encodeToString(listOf(original))

        val restored = LocalAttachmentStore.decodeAttachments(
            LocalAttachmentStore.unavailableAttachmentsForRestore(raw)
        ).single()

        assertEquals("", restored.relativePath)
        assertTrue(!restored.isTextIndexed)
        assertNotEquals(id, restored.id)
        assertTrue(restored.details.contains("original file was not included"))
    }
}
