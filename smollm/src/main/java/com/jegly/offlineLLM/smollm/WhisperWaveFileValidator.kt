package com.jegly.offlineLLM.smollm

import java.io.File
import java.io.RandomAccessFile

/**
 * Pure JVM RIFF/WAVE validator shared by import policy and the Whisper JNI boundary.
 * Native code repeats these checks independently before allocating sample buffers.
 */
object WhisperWaveFileValidator {
    const val MAX_AUDIO_BYTES = 128L * 1024L * 1024L

    data class Info(
        val channels: Int,
        val sampleRate: Long,
        val bitsPerSample: Int,
        val audioBytes: Long
    )

    fun inspect(file: File): Info {
        require(file.isFile) { "WAV file was not found." }
        require(file.length() in 44L..MAX_AUDIO_BYTES) {
            "WAV must be between 44 bytes and 128 MiB."
        }
        RandomAccessFile(file, "r").use { input ->
            val riff = ByteArray(4)
            val wave = ByteArray(4)
            input.readFully(riff)
            input.seek(8L)
            input.readFully(wave)
            require(String(riff, Charsets.US_ASCII) == "RIFF" &&
                String(wave, Charsets.US_ASCII) == "WAVE") {
                "Audio must use RIFF/WAVE format."
            }

            var formatCode = -1
            var channels = 0
            var sampleRate = 0L
            var bitsPerSample = 0
            var dataSize = 0L
            var foundFormat = false
            var foundData = false
            var offset = 12L
            while (offset + 8L <= input.length()) {
                input.seek(offset)
                val id = ByteArray(4)
                input.readFully(id)
                val size = readUInt32(input)
                val payloadStart = offset + 8L
                require(size <= input.length() - payloadStart) {
                    "WAV chunk extends past the end of the file."
                }
                when (String(id, Charsets.US_ASCII)) {
                    "fmt " -> {
                        require(size >= 16L) { "WAV format chunk is incomplete." }
                        formatCode = readUInt16(input)
                        channels = readUInt16(input)
                        sampleRate = readUInt32(input)
                        input.seek(payloadStart + 14L)
                        bitsPerSample = readUInt16(input)
                        foundFormat = true
                    }
                    "data" -> if (!foundData) {
                        dataSize = size
                        foundData = true
                    }
                }
                val next = payloadStart + size + (size and 1L)
                require(next <= input.length()) { "WAV chunk padding is truncated." }
                offset = next
            }

            require(foundFormat && foundData) {
                "WAV is missing its format or data chunk."
            }
            require(formatCode == 1 && bitsPerSample == 16) {
                "Whisper currently accepts uncompressed PCM 16-bit audio only."
            }
            require(channels in 1..2) {
                "Whisper currently accepts mono or stereo audio only."
            }
            require(sampleRate in 8_000L..96_000L) {
                "WAV sample rate must be between 8 kHz and 96 kHz."
            }
            val frameBytes = channels.toLong() * 2L
            require(dataSize > 0L && dataSize % frameBytes == 0L) {
                "WAV data is empty or not aligned to complete audio frames."
            }
            require(dataSize / frameBytes <= sampleRate * 15L * 60L) {
                "Audio exceeds the 15-minute transcription limit."
            }
            return Info(channels, sampleRate, bitsPerSample, dataSize)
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
}
