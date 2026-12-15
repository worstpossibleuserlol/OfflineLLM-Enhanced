package com.jegly.offlineLLM.utils

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class TtsHelper(private val context: Context) {

    private var tts: TextToSpeech? = null
    private var isReady = false
    private val handler = Handler(Looper.getMainLooper())
    private val completionCallbacks = ConcurrentHashMap<String, () -> Unit>()
    private val timeoutCallbacks = ConcurrentHashMap<String, Runnable>()

    init {
        tts = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val result = tts?.setLanguage(Locale.getDefault())
                isReady = result != TextToSpeech.LANG_MISSING_DATA
                        && result != TextToSpeech.LANG_NOT_SUPPORTED
                if (!isReady) {
                    val enResult = tts?.setLanguage(Locale.ENGLISH)
                    isReady = enResult != TextToSpeech.LANG_MISSING_DATA
                            && enResult != TextToSpeech.LANG_NOT_SUPPORTED
                }
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}

                    override fun onDone(utteranceId: String?) {
                        finishUtterance(utteranceId)
                    }

                    @Deprecated("Deprecated")
                    override fun onError(utteranceId: String?) {
                        finishUtterance(utteranceId)
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        finishUtterance(utteranceId)
                    }

                    override fun onStop(utteranceId: String?, interrupted: Boolean) {
                        finishUtterance(utteranceId)
                    }
                })
            }
        }
    }

    fun setSpeechRate(rate: Float) {
        tts?.setSpeechRate(rate.coerceIn(0.5f, 2.0f))
    }

    fun setPitch(pitch: Float) {
        tts?.setPitch(pitch.coerceIn(0.5f, 2.0f))
    }

    fun speak(text: String, onDone: () -> Unit = {}) {
        if (!isReady || tts == null) {
            handler.post {
                Toast.makeText(
                    context,
                    "TTS unavailable. Go to Settings > Accessibility > Text-to-speech to configure.",
                    Toast.LENGTH_LONG
                ).show()
                onDone()
            }
            return
        }
        if (text.isBlank()) {
            handler.post { onDone() }
            return
        }

        val utteranceId = UUID.randomUUID().toString()
        completionCallbacks[utteranceId] = onDone

        // Register the timeout before starting speech so even a very short
        // utterance cannot race timeout registration against its completion event.
        scheduleTimeout(utteranceId)

        val result = tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
            ?: TextToSpeech.ERROR

        if (result != TextToSpeech.SUCCESS) {
            handler.post {
                Toast.makeText(context, "TTS failed to start.", Toast.LENGTH_SHORT).show()
            }
            finishUtterance(utteranceId)
        }
    }

    private fun scheduleTimeout(utteranceId: String) {
        if (!completionCallbacks.containsKey(utteranceId)) return
        val timeout = Runnable {
            if (tts?.isSpeaking == true) {
                // Long answers can take more than a minute. Keep watching instead
                // of prematurely clearing the speaking state.
                scheduleTimeout(utteranceId)
            } else {
                finishUtterance(utteranceId)
            }
        }
        timeoutCallbacks[utteranceId] = timeout
        handler.postDelayed(timeout, 60_000L)
    }

    /** Complete only the callback associated with this exact utterance ID. */
    private fun finishUtterance(utteranceId: String?) {
        if (utteranceId.isNullOrBlank()) return
        val callback = completionCallbacks.remove(utteranceId) ?: return
        timeoutCallbacks.remove(utteranceId)?.let { handler.removeCallbacks(it) }
        handler.post { callback() }
    }

    fun stop() {
        val activeIds = completionCallbacks.keys.toList()
        tts?.stop()
        // Some TTS engines omit onStop. Drain callbacks explicitly; duplicate
        // listener events are harmless because finishUtterance removes by ID.
        activeIds.forEach { finishUtterance(it) }
    }

    fun isSpeaking(): Boolean = tts?.isSpeaking == true

    fun shutdown() {
        tts?.stop()
        completionCallbacks.clear()
        timeoutCallbacks.values.forEach { handler.removeCallbacks(it) }
        timeoutCallbacks.clear()
        handler.removeCallbacksAndMessages(null)
        tts?.shutdown()
        tts = null
        isReady = false
    }
}
