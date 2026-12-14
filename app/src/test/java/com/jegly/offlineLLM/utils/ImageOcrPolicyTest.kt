package com.jegly.offlineLLM.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageOcrPolicyTest {
    @Test
    fun acceptsImagesOnlyWithinByteAndPixelBudgets() {
        assertTrue(ImageOcrPolicy.shouldProcess(20L * 1024L * 1024L, 10_000, 10_000))
        assertFalse(ImageOcrPolicy.shouldProcess(20L * 1024L * 1024L + 1L, 100, 100))
        assertFalse(ImageOcrPolicy.shouldProcess(1024L, 10_001, 10_000))
        assertFalse(ImageOcrPolicy.shouldProcess(1024L, 0, 100))
        assertFalse(ImageOcrPolicy.shouldProcess(0L, 100, 100))
    }

    @Test
    fun samplesLargeImagesToTheConfiguredMaximumEdge() {
        assertEquals(1, ImageOcrPolicy.sampleSize(1440, 900))
        assertEquals(2, ImageOcrPolicy.sampleSize(2880, 1440))
        assertEquals(4, ImageOcrPolicy.sampleSize(4000, 3000))

        val sample = ImageOcrPolicy.sampleSize(8192, 4096)
        assertTrue(8192 / sample <= ImageOcrPolicy.MAX_EDGE)
        assertTrue(4096 / sample <= ImageOcrPolicy.MAX_EDGE)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidImageDimensions() {
        ImageOcrPolicy.sampleSize(0, 100)
    }
}
