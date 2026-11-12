package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class ComplicationFreshnessPolicyTest {
    @Test
    fun validityWindowsMatchLiveWatchFaceCadence() {
        assertEquals(2 * 60 * 1000L, ComplicationFreshnessPolicy.HEART_RATE_VALID_MS)
        assertEquals(15 * 60 * 1000L, ComplicationFreshnessPolicy.CENTER_STATUS_VALID_MS)
    }

    @Test
    fun validForExpiresAfterRequestedDuration() {
        val range = ComplicationFreshnessPolicy.validFor(nowMs = 100_000L, durationMs = 30_000L)

        assertEquals(Instant.ofEpochMilli(130_000L), range.endDateTimeMillis)
        assertEquals(130_000L, ComplicationFreshnessPolicy.validUntilMs(100_000L, 30_000L))
    }

    @Test
    fun validForUsesMinimumPositiveDuration() {
        val range = ComplicationFreshnessPolicy.validFor(nowMs = -100L, durationMs = 0L)

        assertEquals(Instant.ofEpochMilli(1L), range.endDateTimeMillis)
        assertEquals(1L, ComplicationFreshnessPolicy.validUntilMs(-100L, 0L))
    }
}
