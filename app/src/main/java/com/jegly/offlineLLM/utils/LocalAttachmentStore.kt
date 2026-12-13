package com.jegly.offlineLLM.utils

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID

@Serializable
data class StoredAttachment(
    val id: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val sha256: String,
    val relativePath: String,
    val kind: String,
    val details: String,
    val isTextIndexed: Boolean = false
)

class LocalAttachmentStore(private val context: Context) {
    companion object { private const val MAX_ATTACHMENT_BYTES = 200L * 1024L * 1024L }

    suspend fun import(uri: Uri): StoredAttachment = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val name = queryDisplayName(uri) ?: "attachment-${UUID.randomUUID()}"
        val safeName = name.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._-]"), "_").take(120)
        val mime = resolver.getType(uri) ?: "application/octet-stream"
        val kind = classify(mime, safeName)
        val directory = File(context.filesDir, "attachments").apply { mkdirs() }
        val destination = File(directory, "${UUID.randomUUID()}_${safeName.ifBlank { "file" }}")
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        try {
            val input = resolver.openInputStream(uri) ?: throw IOException("The selected file could not be opened.")
            input.use { source ->
                destination.outputStream().buffered().use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_ATTACHMENT_BYTES) throw IOException("Attachment exceeds the 200 MB import limit.")
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                    }
                }
            }
        } catch (e: Exception) {
            destination.delete()
            throw e
        }
        val textIndexed = kind == "document" && DocumentTextExtractor.extract(destination) != null
        val details = when {
            kind == "image" -> "Stored locally. The current inference bridge is text-only and cannot inspect image pixels yet."
            kind == "video" -> "Stored locally. The current inference bridge cannot inspect video frames or audio yet."
            kind == "audio" -> "Stored locally. Audio-file transcription is not connected; microphone speech recognition is on-device."
            kind == "document" && textIndexed -> "Stored locally and supported by the local text index."
            kind == "document" -> "Stored locally; no text extractor is registered for this document format."
            else -> "Stored locally; no content parser is registered for this file type."
        }
        StoredAttachment(
            id = UUID.randomUUID().toString(),
            displayName = safeName,
            mimeType = mime,
            sizeBytes = total,
            sha256 = digest.digest().joinToString("") { "%02x".format(it) },
            relativePath = destination.relativeTo(context.filesDir).invariantSeparatorsPath,
            kind = kind,
            details = details,
            isTextIndexed = textIndexed
        )
    }

    fun fileFor(attachment: StoredAttachment) = File(context.filesDir, attachment.relativePath)
    fun delete(attachment: StoredAttachment) { fileFor(attachment).delete() }

    private fun queryDisplayName(uri: Uri): String? =
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (column >= 0 && cursor.moveToFirst()) cursor.getString(column) else null
        }

    private fun classify(mime: String, name: String): String {
        val lower = name.lowercase()
        return when {
            mime.startsWith("image/") || lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".webp") || lower.endsWith(".gif") -> "image"
            mime.startsWith("video/") || lower.endsWith(".mp4") || lower.endsWith(".mkv") || lower.endsWith(".webm") || lower.endsWith(".mov") -> "video"
            mime.startsWith("audio/") || lower.endsWith(".mp3") || lower.endsWith(".wav") || lower.endsWith(".m4a") || lower.endsWith(".ogg") -> "audio"
            mime.startsWith("text/") || DocumentTextExtractor.supports(name) ||
                lower.endsWith(".json") || lower.endsWith(".xml") || lower.endsWith(".pdf") ||
                lower.endsWith(".docx") || lower.endsWith(".doc") || lower.endsWith(".xlsx") ||
                lower.endsWith(".xls") || lower.endsWith(".pptx") || lower.endsWith(".ppt") -> "document"
            else -> "file"
        }
    }
}

object DocumentTextExtractor {
    private const val MAX_TEXT_BYTES = 2L * 1024L * 1024L
    private val supportedExtensions = setOf("txt","md","markdown","csv","tsv","json","xml","html","htm","kt","kts","java","py","js","ts","jsx","tsx","c","h","cpp","hpp","rs","go","yaml","yml","toml","ini","properties","gradle","sql","sh","bat","log")
    fun supports(name: String) = name.substringAfterLast('.', "").lowercase() in supportedExtensions
    fun extract(file: File): String? {
        if (!file.isFile || file.length() > MAX_TEXT_BYTES || !supports(file.name)) return null
        val raw = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return null
        return if (file.extension.lowercase() in setOf("html","htm")) {
            raw.replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), " ")
                .replace(Regex("(?s)<[^>]+>"), " ")
                .replace("&nbsp;", " ")
                .replace(Regex("\\s+"), " ")
                .trim()
        } else raw
    }
}
