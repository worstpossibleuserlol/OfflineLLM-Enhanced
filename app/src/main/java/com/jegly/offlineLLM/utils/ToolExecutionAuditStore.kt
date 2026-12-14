package com.jegly.offlineLLM.utils

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

@Serializable
enum class ToolExecutionAuditOutcome {
    DENIED,
    SUCCEEDED,
    FAILED
}

/**
 * Bounded, app-private audit of local tool approvals and outcomes.
 *
 * Deliberately stores no arguments, results, prompt text, document excerpts,
 * paths, or other user content.
 */
@Serializable
data class ToolExecutionAuditEntry(
    val timestampMillis: Long,
    val toolName: String,
    val outcome: ToolExecutionAuditOutcome
)

class ToolExecutionAuditStore(private val file: File) {
    companion object {
        const val MAX_ENTRIES = 100
        private const val MAX_FILE_BYTES = 64 * 1024L
        private val sharedLock = Any()
    }

    private val lock = sharedLock
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun load(): List<ToolExecutionAuditEntry> = synchronized(lock) {
        readEntries()
    }

    fun append(
        toolName: String,
        outcome: ToolExecutionAuditOutcome,
        timestampMillis: Long = System.currentTimeMillis()
    ) = synchronized(lock) {
        require(toolName.matches(Regex("^[a-z][a-z0-9_]{0,63}$"))) {
            "Invalid local tool identifier."
        }
        require(timestampMillis >= 0L) { "Invalid audit timestamp." }
        val updated = (readEntries() + ToolExecutionAuditEntry(timestampMillis, toolName, outcome))
            .takeLast(MAX_ENTRIES)
        writeEntries(updated)
    }

    fun clear() = synchronized(lock) {
        if (file.exists() && !file.delete()) {
            throw IllegalStateException("Could not clear the local tool audit.")
        }
        File(file.parentFile, file.name + ".tmp").delete()
    }

    private fun readEntries(): List<ToolExecutionAuditEntry> {
        if (!file.isFile || file.length() !in 1L..MAX_FILE_BYTES) return emptyList()
        return runCatching {
            json.decodeFromString<List<ToolExecutionAuditEntry>>(file.readText(Charsets.UTF_8))
                .takeLast(MAX_ENTRIES)
                .filter { entry ->
                    entry.timestampMillis >= 0L &&
                        entry.toolName.matches(Regex("^[a-z][a-z0-9_]{0,63}$"))
                }
        }.getOrDefault(emptyList())
    }

    private fun writeEntries(entries: List<ToolExecutionAuditEntry>) {
        require(entries.size <= MAX_ENTRIES)
        val parent = file.parentFile ?: throw IllegalStateException("Audit storage has no parent directory.")
        if (!parent.exists() && !parent.mkdirs()) {
            throw IllegalStateException("Could not create local tool audit storage.")
        }
        val payload = json.encodeToString(entries)
        require(payload.toByteArray(Charsets.UTF_8).size <= MAX_FILE_BYTES) {
            "Local tool audit exceeded its storage limit."
        }

        val temporary = File(parent, file.name + ".tmp")
        try {
            FileOutputStream(temporary).use { output ->
                output.write(payload.toByteArray(Charsets.UTF_8))
                output.flush()
                output.fd.sync()
            }
            try {
                Files.move(
                    temporary.toPath(),
                    file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            temporary.delete()
        }
    }
}
