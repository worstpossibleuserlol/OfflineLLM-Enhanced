package com.jegly.offlineLLM.utils

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

class OfflineSpeechInput(context: Context, private val onResult: (String) -> Unit, private val onError: (String) -> Unit) {
    private val appContext = context.applicationContext
    private var recognizer: SpeechRecognizer? = null

    fun start(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            onError("On-device speech recognition requires Android 13 or newer."); return false
        }
        if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)) {
            onError("This device does not expose an offline speech-recognition service. No network fallback was used."); return false
        }
        return try {
            if (recognizer == null) recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext).also { service ->
                service.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onError(error: Int) { onError("Offline speech recognition failed (code $error).") }
                    override fun onResults(results: Bundle?) {
                        val recognized = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                        if (recognized.isNullOrBlank()) onError("No speech was recognized.") else onResult(recognized)
                    }
                    override fun onPartialResults(partialResults: Bundle?) {}
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            recognizer?.startListening(intent)
            true
        } catch (e: Exception) {
            onError("Could not start offline speech recognition: ${e.message ?: "unknown error"}"); false
        }
    }
    fun stop() { runCatching { recognizer?.stopListening() }; runCatching { recognizer?.cancel() } }
    fun destroy() { runCatching { recognizer?.destroy() }; recognizer = null }
}
