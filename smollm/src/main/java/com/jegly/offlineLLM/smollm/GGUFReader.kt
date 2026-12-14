package com.jegly.offlineLLM.smollm

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.Closeable

/**
 * Lightweight GGUF metadata reader.
 *
 * The native gguf_context is owned by this wrapper and is always released by
 * close()/use. Do not keep a reader alive for the duration of model inference.
 */
class GGUFReader : Closeable {
    companion object {
        init {
            System.loadLibrary("ggufreader")
        }
    }

    private var nativeHandle: Long = 0L

    suspend fun load(modelPath: String) = withContext(Dispatchers.IO) {
        close()
        val handle = getGGUFContextNativeHandle(modelPath)
        check(handle != 0L) { "Could not read GGUF metadata from the selected file." }
        nativeHandle = handle
    }

    fun getContextSize(): Long? {
        val handle = requireHandle()
        val contextSize = getContextSize(handle)
        return if (contextSize == -1L) null else contextSize
    }

    fun getChatTemplate(): String? {
        val handle = requireHandle()
        val chatTemplate = getChatTemplate(handle)
        return chatTemplate.ifEmpty { null }
    }

    fun getArchitecture(): String? {
        val value = getArchitecture(requireHandle())
        return value.ifEmpty { null }
    }

    fun getTensorCount(): Long = getTensorCount(requireHandle()).coerceAtLeast(0L)

    override fun close() {
        val handle = nativeHandle
        nativeHandle = 0L
        if (handle != 0L) {
            freeGGUFContextNative(handle)
        }
    }

    private fun requireHandle(): Long {
        check(nativeHandle != 0L) { "Use GGUFReader.load() to initialize the reader" }
        return nativeHandle
    }

    private external fun getGGUFContextNativeHandle(modelPath: String): Long
    private external fun getContextSize(nativeHandle: Long): Long
    private external fun getChatTemplate(nativeHandle: Long): String
    private external fun getArchitecture(nativeHandle: Long): String
    private external fun getTensorCount(nativeHandle: Long): Long
    private external fun freeGGUFContextNative(nativeHandle: Long)
}
