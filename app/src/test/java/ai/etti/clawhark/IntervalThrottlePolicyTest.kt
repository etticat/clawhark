package ai.etti.clawhark

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IntervalThrottlePolicyTest {
    @Test
    fun firstRunIsAllowed() {
        assertTrue(
            IntervalThrottlePolicy.shouldRun(
                force = false,
                nowMs = 1_000L,
                lastAtMs = 0L,
                intervalMs = 60_000L
            )
        )
    }

    @Test
    fun forcedRunIsAllowedBeforeInterval() {
        assertTrue(
            IntervalThrottlePolicy.shouldRun(
                force = true,
                nowMs = 2_000L,
                lastAtMs = 1_000L,
                intervalMs = 60_000L
            )
        )
    }

    @Test
    fun normalRunWaitsForInterval() {
        assertFalse(
            IntervalThrottlePolicy.shouldRun(
                force = false,
                nowMs = 59_999L,
                lastAtMs = 1_000L,
                intervalMs = 60_000L
            )
        )
    }

    @Test
    fun normalRunIsAllowedAtInterval() {
        assertTrue(
            IntervalThrottlePolicy.shouldRun(
                force = false,
                nowMs = 61_000L,
                lastAtMs = 1_000L,
                intervalMs = 60_000L
            )
        )
    }

    @Test
    fun clockRollbackRunsInsteadOfFreezingWatchfaceWork() {
        assertTrue(
            IntervalThrottlePolicy.shouldRun(
                force = false,
                nowMs = 500L,
                lastAtMs = 60_000L,
                intervalMs = 60_000L
            )
        )
    }
}
