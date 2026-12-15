package com.jegly.offlineLLM.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UiFramePacingMonitorTest {
    @Test
    fun stableSixtyHertzIntervalsMeetTarget() {
        val result = FramePacingStatsPolicy.summarize(
            List(60) { FramePacingStatsPolicy.TARGET_FRAME_INTERVAL_NANOS }
        )

        assertEquals(60, result.estimatedFps ?: -1)
        assertEquals(100, result.frameBudgetCompliancePercent ?: -1)
        assertEquals(true, result.meets60FpsTarget)
    }

    @Test
    fun fasterOneHundredTwentyHertzIntervalsAlsoMeetSixtyFpsTarget() {
        val result = FramePacingStatsPolicy.summarize(List(60) { 8_333_333L })

        assertEquals(120, result.estimatedFps ?: -1)
        assertEquals(100, result.frameBudgetCompliancePercent)
        assertTrue(result.meets60FpsTarget == true)
    }

    @Test
    fun thirtyFpsIntervalsFailSixtyFpsTarget() {
        val result = FramePacingStatsPolicy.summarize(List(60) { 33_333_333L })

        assertEquals(30, result.estimatedFps ?: -1)
        assertEquals(0, result.frameBudgetCompliancePercent ?: -1)
        assertFalse(result.meets60FpsTarget == true)
    }

    @Test
    fun verdictWaitsForThirtyIntervals() {
        val result = FramePacingStatsPolicy.summarize(
            List(29) { FramePacingStatsPolicy.TARGET_FRAME_INTERVAL_NANOS }
        )

        assertEquals(29, result.sampleCount)
        assertNull(result.meets60FpsTarget)
    }

    @Test
    fun emptyOrInvalidIntervalsDoNotProduceAnFpsEstimate() {
        val result = FramePacingStatsPolicy.summarize(listOf(0L, -1L))

        assertEquals(0, result.sampleCount)
        assertNull(result.estimatedFps)
        assertNull(result.meets60FpsTarget)
    }
}
