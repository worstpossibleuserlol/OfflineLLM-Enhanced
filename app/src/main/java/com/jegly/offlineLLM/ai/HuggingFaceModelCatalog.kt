package com.jegly.offlineLLM.ai

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

data class HubModel(
    val id: String,
    val downloads: Long,
    val likes: Long,
    val gated: Boolean,
    val revision: String
)

@Serializable
data class HubModelFile(
    val repositoryId: String,
    val revision: String,
    val filename: String,
    val sizeBytes: Long?,
    val sha256: String?
)

/** Read-only public Hugging Face Hub API client. It never executes downloaded model content. */
class HuggingFaceModelCatalog {
    fun search(query: String, limit: Int = 30): List<HubModel> {
        val safeLimit = limit.coerceIn(1, 30)
        val encodedQuery = URLEncoder.encode(query.trim().take(120), StandardCharsets.UTF_8.name())
        val suffix = if (encodedQuery.isBlank()) "" else "&search=" + encodedQuery
        val payload = getText(
            "https://huggingface.co/api/models?filter=gguf&sort=downloads&direction=-1&limit=" +
                safeLimit + suffix,
            4 * 1024 * 1024
        )
        return parseModels(payload).take(safeLimit)
    }

    fun listGgufFiles(model: HubModel): List<HubModelFile> {
        require(isSafeRepositoryId(model.id)) { "Invalid model repository identifier." }
        val repo = model.id.split('/').joinToString("/") { encodeSegment(it) }
        val payload = getText("https://huggingface.co/api/models/" + repo + "?blobs=true", 8 * 1024 * 1024)
        return parseFiles(payload, model.id, model.revision.ifBlank { "main" })
            .sortedByDescending { it.sizeBytes ?: 0L }
            .take(100)
    }

    private fun getText(address: String, maxBytes: Int): String {
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.requestMethod = "GET"
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("User-Agent", "OfflineLLM-Enhanced/1.0")
            val code = connection.responseCode
            if (code !in 200..299) throw IOException("Hugging Face returned HTTP " + code + ".")
            connection.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > maxBytes) throw IOException("Hugging Face response exceeded the safe size limit.")
                    output.write(buffer, 0, count)
                }
                return output.toString("UTF-8")
            }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        internal fun parseModels(payload: String): List<HubModel> {
            val root = Json.parseToJsonElement(payload).jsonArray
            return root.mapNotNull { element ->
                val item = element as? JsonObject ?: return@mapNotNull null
                val id = item.string("id") ?: return@mapNotNull null
                if (!isSafeRepositoryId(id)) return@mapNotNull null
                val gatedRaw = item["gated"]?.jsonPrimitive?.contentOrNull
                val revision = (item.string("sha") ?: "main")
                    .takeIf { it.matches(Regex("[A-Za-z0-9._-]{1,128}")) } ?: "main"
                HubModel(
                    id = id,
                    downloads = item.number("downloads") ?: 0L,
                    likes = item.number("likes") ?: 0L,
                    gated = gatedRaw != null && gatedRaw !in setOf("false", "0", ""),
                    revision = revision
                )
            }
        }

        internal fun parseFiles(payload: String, repositoryId: String, revision: String): List<HubModelFile> {
            val root = Json.parseToJsonElement(payload).jsonObject
            val siblings = root["siblings"] as? JsonArray ?: return emptyList()
            return siblings.mapNotNull { element ->
                val item = element as? JsonObject ?: return@mapNotNull null
                val name = item.string("rfilename") ?: return@mapNotNull null
                if (name.startsWith("/") || name.split('/').any { it == ".." } ||
                    name.length > 240 || !name.endsWith(".gguf", ignoreCase = true)
                ) return@mapNotNull null
                val lfs = item["lfs"] as? JsonObject
                val sha = lfs?.string("oid")?.removePrefix("sha256:")
                    ?.takeIf { it.matches(Regex("[a-fA-F0-9]{64}")) }
                HubModelFile(
                    repositoryId = repositoryId,
                    revision = revision,
                    filename = name,
                    sizeBytes = lfs?.number("size") ?: item.number("size"),
                    sha256 = sha
                )
            }
        }

        internal fun isSafeRepositoryId(value: String): Boolean {
            if (value.length !in 3..160) return false
            val segments = value.split('/')
            return segments.size == 2 && segments.all { segment ->
                segment.isNotBlank() &&
                    segment != "." &&
                    segment != ".." &&
                    segment.length <= 96 &&
                    segment.matches(Regex("^[A-Za-z0-9_.-]+$"))
            }
        }

        private fun encodeSegment(value: String): String =
            URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")

        private fun JsonObject.string(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull
        private fun JsonObject.number(key: String): Long? = this[key]?.jsonPrimitive?.longOrNull
    }
}

/**
 * Resumable, integrity-checked GGUF downloader. Partial bytes and the ETag stay
 * in app-private storage; only a complete GGUF is promoted to the model library.
 */
class ResumableHuggingFaceDownloader(
    private val modelsDirectory: File,
    private val openConnection: (String) -> HttpURLConnection = { address ->
        URL(address).openConnection() as HttpURLConnection
    }
) {
    suspend fun download(file: HubModelFile, onProgress: (Float) -> Unit = {}): File {
        require(HuggingFaceModelCatalog.isSafeRepositoryId(file.repositoryId)) {
            "Invalid Hugging Face repository identifier."
        }
        require(file.filename.isNotBlank() && !file.filename.startsWith("/") &&
            file.filename.split('/').none { it == ".." } && file.filename.endsWith(".gguf", true)
        ) { "Only safe GGUF filenames can be downloaded." }
        require(file.revision.matches(Regex("[A-Za-z0-9._-]{1,128}"))) { "Invalid model revision." }

        modelsDirectory.mkdirs()
        val identity = file.repositoryId + "\n" + file.revision + "\n" + file.filename
        val key = sha256(identity.toByteArray()).take(20)
        val part = File(modelsDirectory, ".hf-" + key + ".part")
        val etagFile = File(modelsDirectory, ".hf-" + key + ".etag")
        val safeName = file.filename.substringAfterLast('/')
            .replace(Regex("[^A-Za-z0-9._-]"), "_").take(120)
        val destination = File(modelsDirectory, "hf-" + key + "-" + safeName)
        if (destination.isFile && (file.sizeBytes == null || destination.length() == file.sizeBytes)) {
            val existingIsValid = runCatching {
                verifyGguf(destination)
                file.sha256?.let { expected ->
                    if (!sha256(destination).equals(expected, ignoreCase = true)) {
                        throw IOException("Existing model file failed SHA-256 verification.")
                    }
                }
            }.isSuccess
            if (existingIsValid) return destination
        }

        val repo = file.repositoryId.split('/').joinToString("/") { encodeSegment(it) }
        val encodedFilename = file.filename.split('/').joinToString("/") { encodeSegment(it) }
        val address = "https://huggingface.co/" + repo + "/resolve/" +
            encodeSegment(file.revision) + "/" + encodedFilename
        val coroutineContext = currentCoroutineContext()
        var attempts = 0

        while (attempts++ < 4) {
            coroutineContext.ensureActive()
            val oldLength = if (part.isFile) part.length() else 0L
            val start = if (file.sizeBytes != null && oldLength > file.sizeBytes) {
                part.delete()
                0L
            } else oldLength
            val connection = openConnection(address)
            try {
                connection.connectTimeout = 20_000
                connection.readTimeout = 60_000
                connection.instanceFollowRedirects = true
                connection.requestMethod = "GET"
                connection.setRequestProperty("User-Agent", "OfflineLLM-Enhanced/1.0")
                if (start > 0L) {
                    connection.setRequestProperty("Range", "bytes=" + start + "-")
                    if (etagFile.isFile) {
                        etagFile.readText().takeIf { it.isNotBlank() }?.let {
                            connection.setRequestProperty("If-Range", it)
                        }
                    }
                }

                val code = connection.responseCode
                val append: Boolean
                when {
                    code == HttpURLConnection.HTTP_PARTIAL && start > 0L -> {
                        val range = connection.getHeaderField("Content-Range") ?: ""
                        if (!range.startsWith("bytes " + start + "-")) {
                            throw IOException("Server returned an invalid Content-Range; partial file was kept.")
                        }
                        append = true
                    }
                    code == HttpURLConnection.HTTP_OK -> append = false
                    else -> throw IOException("Model download failed with HTTP " + code + ".")
                }

                if (!append && part.exists()) part.delete()
                val etag = connection.getHeaderField("ETag").orEmpty()
                if (etag.isNotBlank()) etagFile.writeText(etag)
                val contentRangeTotal = connection.getHeaderField("Content-Range")
                    ?.substringAfterLast('/')?.toLongOrNull()?.takeIf { it >= 0L }
                val responseLength = connection.contentLengthLong.takeIf { it >= 0L }
                val knownTotal = file.sizeBytes ?: contentRangeTotal
                    ?: responseLength?.let { it + if (append) start else 0L }

                if (knownTotal != null) {
                    val required = (knownTotal - if (append) start else 0L).coerceAtLeast(0L)
                    if (modelsDirectory.usableSpace < required + 32L * 1024L * 1024L) {
                        throw IOException("Not enough free storage for this model and a 32 MiB safety reserve.")
                    }
                }

                connection.inputStream.use { input ->
                    FileOutputStream(part, append).use { output ->
                        val buffer = ByteArray(128 * 1024)
                        var copied = if (append) start else 0L
                        while (true) {
                            coroutineContext.ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            copied += count
                            if (knownTotal != null && copied > knownTotal) {
                                throw IOException("Server sent more bytes than the advertised model size.")
                            }
                            output.write(buffer, 0, count)
                            if (knownTotal != null && knownTotal > 0L) {
                                onProgress((copied.toDouble() / knownTotal.toDouble()).toFloat().coerceIn(0f, 1f))
                            }
                        }
                        output.flush()
                        output.fd.sync()
                    }
                }

                if (knownTotal != null && part.length() != knownTotal) {
                    throw IOException("Download incomplete: " + part.length() + " of " + knownTotal +
                        " bytes. Tap resume to continue.")
                }
                verifyGguf(part)
                val expectedHash = file.sha256
                if (expectedHash != null && !sha256(part).equals(expectedHash, ignoreCase = true)) {
                    part.delete()
                    etagFile.delete()
                    throw IOException("SHA-256 verification failed; the partial download was discarded.")
                }
                if (destination.exists() && !destination.delete()) {
                    throw IOException("Could not replace the existing model file.")
                }
                if (!part.renameTo(destination)) throw IOException("Could not finalize the downloaded model.")
                etagFile.delete()
                onProgress(1f)
                return destination
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                // Keep .part and ETag so an explicit resume continues from the saved offset.
                throw cancelled
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("Download could not be resumed after repeated connection failures.")
    }

    private fun verifyGguf(file: File) {
        if (!file.isFile || file.length() < 4L) throw IOException("Downloaded file is empty or incomplete.")
        val magic = ByteArray(4)
        file.inputStream().use { input ->
            if (input.read(magic) != 4 || !magic.contentEquals(
                    byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte())
                )
            ) throw IOException("The selected Hub file is not a valid GGUF file.")
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun encodeSegment(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")
}
