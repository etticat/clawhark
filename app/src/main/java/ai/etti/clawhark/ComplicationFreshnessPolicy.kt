package ai.etti.clawhark

import androidx.wear.watchface.complications.data.TimeRange
import java.time.Instant

object ComplicationFreshnessPolicy {
    const val HEART_RATE_VALID_MS = 2 * 60 * 1000L
    const val STRESS_VALID_MS = 2 * 60 * 1000L
    const val CENTER_STATUS_VALID_MS = 15 * 60 * 1000L

    fun validFor(nowMs: Long, durationMs: Long): TimeRange {
        return TimeRange.before(Instant.ofEpochMilli(validUntilMs(nowMs, durationMs)))
    }

    fun validUntilMs(nowMs: Long, durationMs: Long): Long {
        val safeNowMs = nowMs.coerceAtLeast(0L)
        val safeDurationMs = durationMs.coerceAtLeast(1L)
        return safeNowMs + safeDurationMs
    }
}
