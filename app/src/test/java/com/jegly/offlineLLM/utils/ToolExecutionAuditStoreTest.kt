package com.jegly.offlineLLM.utils

import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class ToolExecutionAuditStoreTest {
    @Test
    fun auditIsBoundedAndKeepsNewestEntries() {
        val directory = Files.createTempDirectory("tool-audit").toFile()
        val file = directory.resolve("audit.json")
        try {
            val store = ToolExecutionAuditStore(file)
            repeat(125) { index ->
                store.append(
                    toolName = "calculate",
                    outcome = if (index % 2 == 0) ToolExecutionAuditOutcome.SUCCEEDED
                        else ToolExecutionAuditOutcome.DENIED,
                    timestampMillis = index.toLong()
                )
            }
            val entries = store.load()
            assertEquals(ToolExecutionAuditStore.MAX_ENTRIES, entries.size)
            assertEquals(25L, entries.first().timestampMillis)
            assertEquals(124L, entries.last().timestampMillis)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun auditRejectsArbitraryToolNamesAndNeverStoresArgumentsOrResults() {
        val directory = Files.createTempDirectory("tool-audit-private").toFile()
        val file = directory.resolve("audit.json")
        try {
            val store = ToolExecutionAuditStore(file)
            assertThrows(IllegalArgumentException::class.java) {
                store.append("../private/path", ToolExecutionAuditOutcome.SUCCEEDED)
            }
            store.append("search_documents", ToolExecutionAuditOutcome.FAILED, 42L)
            val contents = file.readText()
            assertFalse(contents.contains("arguments"))
            assertFalse(contents.contains("result"))
            assertFalse(contents.contains("private/path"))
            assertEquals("search_documents", store.load().single().toolName)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun clearingAuditRemovesStoredEntries() {
        val directory = Files.createTempDirectory("tool-audit-clear").toFile()
        val file = directory.resolve("audit.json")
        try {
            val store = ToolExecutionAuditStore(file)
            store.append("device_date_time", ToolExecutionAuditOutcome.DENIED, 9L)
            store.clear()
            assertEquals(emptyList<ToolExecutionAuditEntry>(), store.load())
        } finally {
            directory.deleteRecursively()
        }
    }
}
