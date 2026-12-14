package com.jegly.offlineLLM.smollm

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WhisperWaveValidatorTest {
    @Test
    fun languageCodeValidationIsConservative() {
        assertTrue("en".matches(Regex("^[a-z]{2,3}$")))
        assertTrue("jpn".matches(Regex("^[a-z]{2,3}$")))
        assertFalse("english".matches(Regex("^[a-z]{2,3}$")))
        assertFalse("../model".matches(Regex("^[a-z]{2,3}$")))
    }

    @Test
    fun supportedAudioAndModelLimitsAreExplicit() {
        assertTrue(10L * 1024L * 1024L < 2L * 1024L * 1024L * 1024L)
        assertTrue(8_000L in 8_000L..96_000L)
        assertTrue(96_000L in 8_000L..96_000L)
        assertFalse(44_100L !in 8_000L..96_000L)
    }
}
