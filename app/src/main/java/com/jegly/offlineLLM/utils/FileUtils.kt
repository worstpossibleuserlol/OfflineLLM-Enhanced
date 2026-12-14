package com.jegly.offlineLLM.utils

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.IOException
import java.text.DecimalFormat

object FileUtils {

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB")
        val digitGroups = (Math.log10(bytes.toDouble()) / Math.log10(1024.0)).toInt()
        val df = DecimalFormat("#,##0.#")
        return "${df.format(bytes / Math.pow(1024.0, digitGroups.toDouble()))} ${units[digitGroups]}"
    }

    fun getModelsDirectory(context: Context): File {
        return File(context.filesDir, "models").apply { mkdirs() }
    }

    fun listGGUFModels(context: Context): List<File> {
        val modelsDir = getModelsDirectory(context)
        return modelsDir.listFiles()?.filter { it.extension == "gguf" }?.toList() ?: emptyList()
    }

    fun getFileNameFromUri(context: Context, uri: Uri): String? {
        return context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (nameIndex >= 0 && cursor.moveToFirst()) {
                cursor.getString(nameIndex)
            } else null
        }
    }

    fun readTextFromUri(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
        } catch (_: Exception) {
            null
        }
    }

    fun readTextFromUriBounded(context: Context, uri: Uri, maxBytes: Long): String? {
        require(maxBytes > 0) { "maxBytes must be positive." }
        val input = context.contentResolver.openInputStream(uri) ?: return null
        input.use { stream ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0L
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                total += count
                if (total > maxBytes) {
                    throw IOException("Selected file exceeds the ${maxBytes / (1024 * 1024)} MiB import limit.")
                }
                output.write(buffer, 0, count)
            }
            return output.toString(Charsets.UTF_8.name())
        }
    }

    fun writeTextToUri(context: Context, uri: Uri, text: String): Boolean {
        return try {
            context.contentResolver.openOutputStream(uri)?.use { output ->
                output.write(text.toByteArray())
            }
            true
        } catch (_: Exception) {
            false
        }
    }
}
