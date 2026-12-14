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
        RandomAccessFile(file, "r").use { input ->
            require(input.length() >= 44L) { "WAV file is too small." }
            val riff = ByteArray(4)
            val wave = ByteArray(4)
            input.readFully(riff)
            input.seek(8L)
            input.readFully(wave)
            require(String(riff, Charsets.US_ASCII) == "RIFF" &&
                String(wave, Charsets.US_ASCII) == "WAVE") {
                "Whisper currently supports RIFF/WAVE PCM 16-bit audio only."
            }

            var formatCode = -1
            var channels = 0
            var sampleRate = 0L
            var bitsPerSample = 0
            var foundData = false
            var offset = 12L
            while (offset + 8L <= input.length()) {
                input.seek(offset)
                val id = ByteArray(4)
                input.readFully(id)
                val size = readUInt32(input)
                val chunkStart = offset + 8L
                require(size <= input.length() - chunkStart) { "WAV chunk extends past the end of the file." }
                when (String(id, Charsets.US_ASCII)) {
                    "fmt " -> {
                        require(size >= 16L) { "WAV format chunk is incomplete." }
                        formatCode = readUInt16(input)
                        channels = readUInt16(input)
                        sampleRate = readUInt32(input)
                        input.seek(chunkStart + 14L)
                        bitsPerSample = readUInt16(input)
                    }
                    "data" -> if (size > 0L) foundData = true
                }
                offset = chunkStart + size + (size and 1L)
            }
            require(formatCode == 1 && bitsPerSample == 16) { "WAV audio must be uncompressed PCM 16-bit." }
            require(channels in 1..2) { "WAV audio must be mono or stereo." }
            require(sampleRate in 8_000L..96_000L) { "WAV sample rate must be between 8 kHz and 96 kHz." }
            require(foundData) { "WAV contains no audio data." }
        }
    }

    private fun readUInt16(input: RandomAccessFile): Int {
        val a = input.readUnsignedByte()
        val b = input.readUnsignedByte()
        return a or (b shl 8)
    }

    private fun readUInt32(input: RandomAccessFile): Long {
        val a = input.readUnsignedByte().toLong()
        val b = input.readUnsignedByte().toLong()
        val c = input.readUnsignedByte().toLong()
        val d = input.readUnsignedByte().toLong()
        return a or (b shl 8) or (c shl 16) or (d shl 24)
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
