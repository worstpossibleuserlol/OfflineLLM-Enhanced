package com.jegly.offlineLLM.smollm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File

class WhisperWaveFileValidatorTest {
    @Test
    fun acceptsPcm16MonoAndStereoFiles() {
        val mono = makeWav(channels = 1, sampleRate = 16_000, bits = 16)
        val stereo = makeWav(channels = 2, sampleRate = 44_100, bits = 16)
        try {
            val a = WhisperWaveFileValidator.inspect(mono)
            val b = WhisperWaveFileValidator.inspect(stereo)
            assertEquals(1, a.channels)
            assertEquals(16_000L, a.sampleRate)
            assertEquals(2, b.channels)
            assertEquals(44_100L, b.sampleRate)
        } finally {
            mono.delete()
            stereo.delete()
        }
    }

    @Test
    fun rejectsCompressedAndUnsupportedFormats() {
        val compressed = makeWav(format = 3, channels = 1, sampleRate = 16_000, bits = 32)
        val wide = makeWav(format = 1, channels = 1, sampleRate = 16_000, bits = 24)
        val manyChannels = makeWav(format = 1, channels = 3, sampleRate = 16_000, bits = 16)
        try {
            assertThrows(IllegalArgumentException::class.java) { WhisperWaveFileValidator.inspect(compressed) }
            assertThrows(IllegalArgumentException::class.java) { WhisperWaveFileValidator.inspect(wide) }
            assertThrows(IllegalArgumentException::class.java) { WhisperWaveFileValidator.inspect(manyChannels) }
        } finally {
            compressed.delete()
            wide.delete()
            manyChannels.delete()
        }
    }

    @Test
    fun rejectsMissingDataAndTruncatedChunks() {
        val missing = makeWav(includeData = false)
        val valid = makeWav()
        val truncated = File.createTempFile("whisper-wav-truncated-", ".wav")
        truncated.writeBytes(valid.readBytes().dropLast(2).toByteArray())
        try {
            assertThrows(IllegalArgumentException::class.java) { WhisperWaveFileValidator.inspect(missing) }
            assertThrows(IllegalArgumentException::class.java) { WhisperWaveFileValidator.inspect(truncated) }
        } finally {
            missing.delete()
            valid.delete()
            truncated.delete()
        }
    }

    private fun makeWav(
        format: Int = 1,
        channels: Int = 1,
        sampleRate: Int = 16_000,
        bits: Int = 16,
        includeData: Boolean = true
    ): File {
        val dataBytes = 320
        val bytes = ArrayList<Byte>()
        fun ascii(value: String) { value.forEach { bytes.add(it.code.toByte()) } }
        fun u16(value: Int) {
            bytes.add((value and 0xff).toByte())
            bytes.add(((value ushr 8) and 0xff).toByte())
        }
        fun u32(value: Int) {
            repeat(4) { index -> bytes.add(((value ushr (index * 8)) and 0xff).toByte()) }
        }
        ascii("RIFF")
        u32(36 + if (includeData) dataBytes else 0)
        ascii("WAVE")
        ascii("fmt ")
        u32(16)
        u16(format)
        u16(channels)
        u32(sampleRate)
        u32(sampleRate * channels * bits / 8)
        u16(channels * bits / 8)
        u16(bits)
        if (includeData) {
            ascii("data")
            u32(dataBytes)
            repeat(dataBytes) { bytes.add(0) }
        }
        return File.createTempFile("whisper-wave-", ".wav").apply {
            writeBytes(bytes.toByteArray())
        }
    }
}
