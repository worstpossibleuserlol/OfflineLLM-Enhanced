package com.jegly.offlineLLM.smollm

import java.io.File
import java.io.RandomAccessFile

/**
 * Optional bundled Whisper.cpp entry point. Model weights are imported separately
 * because even the smaller Whisper checkpoints are too large to ship in the APK.
 */
class WhisperRuntime {
    fun transcribe(
        modelFile: File,
        wavFile: File,
        language: String = "auto",
        threads: Int = 2
    ): String {
        require(modelFile.isFile && modelFile.length() in MIN_MODEL_BYTES..MAX_MODEL_BYTES) {
            "Choose a local Whisper .bin model between 10 MiB and 2 GiB."
        }
        require(wavFile.isFile) { "Audio WAV file was not found." }
        require(wavFile.length() <= MAX_AUDIO_BYTES) { "Audio WAV exceeds 128 MiB." }
        validatePcm16Wav(wavFile)
        require(language == "auto" || language.matches(Regex("^[a-z]{2,3}$"))) {
            "Language must be auto or a short language code such as en."
        }
        require(threads in 1..4) { "Whisper thread count must be between 1 and 4." }
        return transcribeNative(modelFile.absolutePath, wavFile.absolutePath, language, threads)
    }

    private external fun transcribeNative(
        modelPath: String,
        wavPath: String,
        language: String,
        threads: Int
    ): String

    private fun validatePcm16Wav(file: File) {
        WhisperWaveFileValidator.inspect(file)
    }

    companion object {
        private const val MIN_MODEL_BYTES = 10L * 1024L * 1024L
        private const val MAX_MODEL_BYTES = 2L * 1024L * 1024L * 1024L
        private const val MAX_AUDIO_BYTES = 128L * 1024L * 1024L

        init {
            System.loadLibrary("smollm")
        }
    }
}
