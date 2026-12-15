package com.jegly.offlineLLM.utils

import java.util.ArrayDeque
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class FramePacingSnapshot(
    val sampleCount: Int = 0,
    val estimatedFps: Int? = null,
    val frameBudgetCompliancePercent: Int? = null,
    val averageFrameIntervalMs: Double? = null,
    val p95FrameIntervalMs: Double? = null,
    val meets60FpsTarget: Boolean? = null,
)

/** Pure calculation policy so the 60 FPS verdict can be unit-tested without a device. */
internal object FramePacingStatsPolicy {
    const val TARGET_FRAME_INTERVAL_NANOS = 16_666_667L
    const val MIN_SAMPLE_COUNT = 30

    fun summarize(intervalsNanos: List<Long>): FramePacingSnapshot {
        val validIntervals = intervalsNanos.filter { it > 0L }
        if (validIntervals.isEmpty()) return FramePacingSnapshot()

        val averageNanos = validIntervals.average()
        val compliance = validIntervals.count { it <= TARGET_FRAME_INTERVAL_NANOS } * 100 /
            validIntervals.size
        val sorted = validIntervals.sorted()
        val p95Index = ((sorted.size * 95 + 99) / 100 - 1).coerceIn(0, sorted.lastIndex)
        val fps = (1_000_000_000.0 / averageNanos).roundToInt()

        val verdict = if (validIntervals.size < MIN_SAMPLE_COUNT) {
            null
        } else {
            averageNanos <= TARGET_FRAME_INTERVAL_NANOS && compliance >= 95
        }

        return FramePacingSnapshot(
            sampleCount = validIntervals.size,
            estimatedFps = fps,
            frameBudgetCompliancePercent = compliance,
            averageFrameIntervalMs = averageNanos / 1_000_000.0,
            p95FrameIntervalMs = sorted[p95Index] / 1_000_000.0,
            meets60FpsTarget = verdict,
        )
    }
}

/**
 * Observes intervals between active Android frame timestamps. Long idle gaps reset the
 * rolling sample instead of being misreported as dropped frames.
 */
internal object UiFramePacingMonitor {
    private const val MAX_SAMPLES = 120
    private const val MIN_VALID_INTERVAL_NANOS = 1_000_000L
    private const val MAX_ACTIVE_GAP_NANOS = 250_000_000L
    private const val PUBLISH_EVERY_SAMPLES = 10

    private val intervals = ArrayDeque<Long>()
    private val mutableSnapshot = MutableStateFlow(FramePacingSnapshot())
    val snapshot: StateFlow<FramePacingSnapshot> = mutableSnapshot.asStateFlow()

    private var previousIntendedVsyncNanos = 0L
    private var acceptedIntervalCount = 0

    @Synchronized
    fun resetSession() {
        intervals.clear()
        previousIntendedVsyncNanos = 0L
        acceptedIntervalCount = 0
        mutableSnapshot.value = FramePacingSnapshot()
    }

    @Synchronized
    fun recordFrame(intendedVsyncNanos: Long) {
        if (intendedVsyncNanos <= 0L) return

        val previous = previousIntendedVsyncNanos
        previousIntendedVsyncNanos = intendedVsyncNanos
        if (previous <= 0L) return

        val interval = intendedVsyncNanos - previous
        if (interval <= 0L) return

        if (interval > MAX_ACTIVE_GAP_NANOS) {
            intervals.clear()
            acceptedIntervalCount = 0
            mutableSnapshot.value = FramePacingSnapshot()
            return
        }
        if (interval < MIN_VALID_INTERVAL_NANOS) return

        intervals.addLast(interval)
        if (intervals.size > MAX_SAMPLES) intervals.removeFirst()
        acceptedIntervalCount += 1

        if (acceptedIntervalCount % PUBLISH_EVERY_SAMPLES == 0 ||
            acceptedIntervalCount == FramePacingStatsPolicy.MIN_SAMPLE_COUNT
        ) {
            mutableSnapshot.value = FramePacingStatsPolicy.summarize(intervals.toList())
        }
    }
}
