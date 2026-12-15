package com.jegly.offlineLLM.ai

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Durable queue identity does not depend on optional size/hash metadata. */
internal data class ModelDownloadIdentity(
    val repositoryId: String,
    val revision: String,
    val filename: String,
)

internal object ModelDownloadIdentityPolicy {
    fun identity(file: HubModelFile) = ModelDownloadIdentity(
        repositoryId = file.repositoryId,
        revision = file.revision,
        filename = file.filename
    )

    fun matches(first: HubModelFile, second: HubModelFile): Boolean =
        identity(first) == identity(second)
}

/**
 * Small, app-private queue for explicit Hugging Face downloads.
 *
 * Only repository metadata is persisted. Partial model bytes and ETags remain
 * managed by [ResumableHuggingFaceDownloader] in the model directory.
 */
class ModelDownloadQueueStore(private val file: File) {
    companion object {
        private const val MAX_QUEUE_FILE_BYTES = 1024 * 1024L
    }

    @Serializable
    private data class Snapshot(
        val version: Int = 1,
        val items: List<HubModelFile>
    )

    private val lock = Any()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun load(): List<HubModelFile> = synchronized(lock) {
        if (!file.isFile || file.length() !in 1L..MAX_QUEUE_FILE_BYTES) return@synchronized emptyList()
        runCatching {
            val snapshot = json.decodeFromString<Snapshot>(file.readText(Charsets.UTF_8))
            require(snapshot.version == 1)
            sanitize(snapshot.items)
        }.getOrDefault(emptyList())
    }

    fun save(items: List<HubModelFile>) = synchronized(lock) {
        val clean = sanitize(items)
        require(clean.size == items.size) { "Queue contains duplicate or invalid model entries." }
        val parent = file.parentFile ?: throw IllegalStateException("Queue storage has no parent directory.")
        if (!parent.exists() && !parent.mkdirs()) {
            throw IllegalStateException("Could not create the download queue directory.")
        }
        val payload = json.encodeToString(Snapshot(items = clean))
        require(payload.toByteArray(Charsets.UTF_8).size <= MAX_QUEUE_FILE_BYTES) {
            "Download queue metadata exceeded its storage limit."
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

    private fun sanitize(items: List<HubModelFile>): List<HubModelFile> {
        val seen = HashSet<ModelDownloadIdentity>()
        val valid = ArrayList<HubModelFile>(items.size)
        for (item in items) {
            if (!HuggingFaceModelCatalog.isSafeRepositoryId(item.repositoryId)) continue
            if (!item.revision.matches(Regex("[A-Za-z0-9._-]{1,128}"))) continue
            if (item.filename.isBlank() || item.filename.length > 240 ||
                item.filename.startsWith("/") || item.filename.split('/').any { it == ".." } ||
                !item.filename.endsWith(".gguf", ignoreCase = true)
            ) continue
            if (item.sizeBytes != null && item.sizeBytes < 0L) continue
            if (item.sha256 != null && !item.sha256.matches(Regex("[a-fA-F0-9]{64}"))) continue
            if (!seen.add(ModelDownloadIdentityPolicy.identity(item))) continue
            valid += item
        }
        return valid
    }
}
