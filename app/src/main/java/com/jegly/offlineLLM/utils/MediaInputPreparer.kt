package com.jegly.offlineLLM.utils

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import com.jegly.offlineLLM.smollm.SmolLM
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID

data class PreparedMedia(val inputs: List<SmolLM.MediaInput>, val warnings: List<String>)

/** Converts attached media into formats accepted by llama.cpp mtmd. */
class MediaInputPreparer(private val cacheDirectory: File) {
    companion object {
        private const val MAX_EDGE = 1280
        private const val MAX_VIDEO_FRAMES = 6
        private const val MAX_INPUTS = 16
        private val AUDIO_EXTENSIONS = setOf("wav", "mp3", "flac")
    }

    fun prepare(attachments: List<StoredAttachment>, store: LocalAttachmentStore): PreparedMedia {
        val inputs = mutableListOf<SmolLM.MediaInput>()
        val warnings = mutableListOf<String>()
        cacheDirectory.mkdirs()
        for (attachment in attachments) {
            val source = store.fileFor(attachment)
            if (!source.isFile) {
                warnings += "Missing local file: ${attachment.displayName}"
                continue
            }
            when (attachment.kind) {
                "image" -> {
                    if (inputs.size >= MAX_INPUTS) break
                    runCatching { prepareImage(source, attachment.displayName) }
                        .onSuccess { inputs += it }
                        .onFailure { warnings += "Image ${attachment.displayName} could not be decoded: ${it.message}" }
                }
                "video" -> {
                    val remaining = (MAX_INPUTS - inputs.size).coerceAtLeast(0)
                    if (remaining == 0) break
                    val frames = runCatching {
                        prepareVideo(source, attachment.displayName, minOf(remaining, MAX_VIDEO_FRAMES))
                    }.getOrElse {
                        warnings += "Video ${attachment.displayName} could not be sampled: ${it.message}"
                        emptyList()
                    }
                    inputs += frames
                    if (frames.isEmpty()) warnings += "No keyframes were extracted from ${attachment.displayName}."
                }
                "audio" -> {
                    if (inputs.size >= MAX_INPUTS) break
                    if (source.extension.lowercase(Locale.ROOT) in AUDIO_EXTENSIONS) {
                        inputs += SmolLM.MediaInput(source.absolutePath, "Audio attachment: ${attachment.displayName}")
                    } else {
                        warnings += "${attachment.displayName}: mtmd accepts WAV, MP3 and FLAC audio files."
                    }
                }
            }
        }
        return PreparedMedia(inputs, warnings)
    }

    private fun prepareImage(source: File, name: String): SmolLM.MediaInput {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.absolutePath, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Invalid image dimensions." }
        var sample = 1
        while (maxOf(bounds.outWidth / sample, bounds.outHeight / sample) > MAX_EDGE * 2) sample *= 2
        val decoded = BitmapFactory.decodeFile(
            source.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }
        ) ?: error("Image decoder returned no bitmap.")
        val resized = try {
            resize(decoded)
        } catch (e: Exception) {
            decoded.recycle()
            throw e
        }
        if (resized !== decoded) decoded.recycle()
        return writeJpeg(resized, "Image attachment: $name")
    }

    private fun prepareVideo(source: File, name: String, maxFrames: Int): List<SmolLM.MediaInput> {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(source.absolutePath)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: error("Video duration is unavailable.")
            require(durationMs > 0) { "Video has no duration." }
            val count = minOf(maxFrames, MAX_VIDEO_FRAMES)
            val output = mutableListOf<SmolLM.MediaInput>()
            try {
                for (index in 0 until count) {
                    val atUs = (durationMs * 1000.0 * (index + 1).toDouble() / (count + 1).toDouble()).toLong()
                    val frame = retriever.getFrameAtTime(atUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: continue
                    val resized = try {
                        resize(frame)
                    } catch (e: Exception) {
                        frame.recycle()
                        throw e
                    }
                    if (resized !== frame) frame.recycle()
                    val seconds = atUs / 1_000_000.0
                    output += writeJpeg(
                        resized,
                        "Video keyframe ${index + 1}/$count at ${"%.1f".format(Locale.ROOT, seconds)}s from $name"
                    )
                }
                return output
            } catch (e: Exception) {
                output.forEach { media -> File(media.path).delete() }
                throw e
            }
        } finally {
            retriever.release()
        }
    }

    private fun resize(bitmap: Bitmap): Bitmap {
        val edge = maxOf(bitmap.width, bitmap.height)
        if (edge <= MAX_EDGE) return bitmap
        val scale = MAX_EDGE.toFloat() / edge
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).toInt().coerceAtLeast(1),
            (bitmap.height * scale).toInt().coerceAtLeast(1),
            true
        )
    }

    private fun writeJpeg(bitmap: Bitmap, label: String): SmolLM.MediaInput {
        val output = File(cacheDirectory, "mtmd-${UUID.randomUUID()}.jpg")
        try {
            FileOutputStream(output).use { stream ->
                check(bitmap.compress(Bitmap.CompressFormat.JPEG, 86, stream)) { "JPEG encoding failed." }
                stream.flush()
            }
        } catch (e: Exception) {
            output.delete()
            throw e
        } finally {
            bitmap.recycle()
        }
        return SmolLM.MediaInput(output.absolutePath, label, deleteAfterUse = true)
    }
}
