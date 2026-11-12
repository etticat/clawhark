package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HeartbeatHrvAccumulatorTest {
    @Test
    fun acceptedWindowUsesRecentHeartbeatIntervals() {
        val accumulator = HeartbeatHrvAccumulator()
        var timestampNs = 1_000_000_000L
        var atMs = 1_000L

        assertNull(accumulator.onHeartbeat(timestampNs, confidence = 1.0, atMs = atMs))
        var accepted: HeartbeatHrvResult.Accepted? = null
        repeat(45) { index ->
            timestampNs += if (index % 2 == 0) 800_000_000L else 820_000_000L
            atMs += if (index % 2 == 0) 800L else 820L
            val result = accumulator.onHeartbeat(timestampNs, confidence = 1.0, atMs = atMs)
            if (result is HeartbeatHrvResult.Accepted) accepted = result
        }

        assertNotNull(accepted)
        assertTrue(accepted!!.estimate.rmssdMs > 0.0)
        assertTrue(accepted!!.estimate.sdnnMs > 0.0)
        assertTrue(accepted!!.estimate.pnn50Pct in 0.0..100.0)
        assertTrue(accepted!!.estimate.windowMs >= 20_000.0)
        assertTrue(accepted!!.estimate.windowStartMs > 0L)
        assertEquals(accepted!!.atMs, accepted!!.estimate.windowEndMs)
        assertTrue(accepted!!.estimate.windowStartMs < accepted!!.estimate.windowEndMs)
        assertEquals(accepted!!.estimate.rawRrCount, accepted!!.estimate.cleanRrCount)
    }

    @Test
    fun firstValidWindowEmitsBeforeThirtySecondSensorUptime() {
        val accumulator = HeartbeatHrvAccumulator(hrvEmitIntervalMs = 30_000L)
        var timestampNs = 1_000_000_000L
        var atMs = 1_000L

        assertNull(accumulator.onHeartbeat(timestampNs, confidence = 1.0, atMs = atMs))
        var accepted: HeartbeatHrvResult.Accepted? = null
        repeat(24) { index ->
            val rrMs = if (index % 2 == 0) 800L else 880L
            timestampNs += rrMs * 1_000_000L
            atMs += rrMs
            val result = accumulator.onHeartbeat(timestampNs, confidence = 1.0, atMs = atMs)
            if (result is HeartbeatHrvResult.Accepted) accepted = result
        }

        assertNotNull(accepted)
        assertTrue(timestampNs / 1_000_000L < 30_000L)
        assertTrue(accepted!!.estimate.windowMs >= 20_000.0)
        assertTrue(accepted!!.estimate.quality >= 0.55)
    }

    @Test
    fun futureWallClockAcceptedWindowDoesNotThrottleLaterGoodWindows() {
        val accumulator = HeartbeatHrvAccumulator(hrvEmitIntervalMs = 30_000L)
        var timestampNs = 1_000_000_000L
        var atMs = 1_000_000_000L

        assertNull(accumulator.onHeartbeat(timestampNs, confidence = 1.0, atMs = atMs))
        var futureWallClockAccepted: HeartbeatHrvResult.Accepted? = null
        repeat(45) { index ->
            val rrMs = if (index % 2 == 0) 800L else 820L
            timestampNs += rrMs * 1_000_000L
            atMs += rrMs
            val result = accumulator.onHeartbeat(timestampNs, confidence = 1.0, atMs = atMs)
            if (result is HeartbeatHrvResult.Accepted) futureWallClockAccepted = result
        }
        assertNotNull(futureWallClockAccepted)
        assertTrue(futureWallClockAccepted!!.atMs > 1_000_000_000L)

        atMs = 50_000L
        var wallClockReset: HeartbeatHrvResult.Rejected? = null
        var recoveredWallClockAccepted: HeartbeatHrvResult.Accepted? = null
        repeat(70) { index ->
            val rrMs = if (index % 2 == 0) 800L else 820L
            timestampNs += rrMs * 1_000_000L
            atMs += rrMs
            val result = accumulator.onHeartbeat(timestampNs, confidence = 1.0, atMs = atMs)
            if (result is HeartbeatHrvResult.Rejected && result.reason == "non_monotonic_wall_time") {
                wallClockReset = result
            }
            if (result is HeartbeatHrvResult.Accepted) recoveredWallClockAccepted = result
        }

        assertNotNull(wallClockReset)
        assertNotNull(recoveredWallClockAccepted)
        assertTrue(recoveredWallClockAccepted!!.atMs in 50_000L..120_000L)
        assertTrue(recoveredWallClockAccepted!!.estimate.windowStartMs > 0L)
        assertTrue(recoveredWallClockAccepted!!.estimate.windowStartMs < recoveredWallClockAccepted!!.estimate.windowEndMs)
        assertTrue(recoveredWallClockAccepted!!.estimate.quality >= 0.55)
    }

    @Test
    fun rejectedWindowDoesNotDelayNextAcceptedWindow() {
        val accumulator = HeartbeatHrvAccumulator()
        var timestampNs = 31_000_000_000L
        var atMs = 31_000L

        assertNull(accumulator.onHeartbeat(timestampNs, confidence = 1.0, atMs = atMs))
        var rejected: HeartbeatHrvResult.Rejected? = null
        repeat(24) {
            timestampNs += 500_000_000L
            atMs += 500L
            val result = accumulator.onHeartbeat(timestampNs, confidence = 1.0, atMs = atMs)
            if (result is HeartbeatHrvResult.Rejected) rejected = result
        }
        assertNotNull(rejected)
        assertEquals("insufficient_window", rejected!!.reason)
        assertTrue(rejected!!.windowQuality.windowStartMs > 0L)
        assertEquals(rejected!!.atMs, rejected!!.windowQuality.windowEndMs)

        var accepted: HeartbeatHrvResult.Accepted? = null
        repeat(18) { index ->
            val rrMs = if (index % 2 == 0) 800L else 820L
            timestampNs += rrMs * 1_000_000L
            atMs += rrMs
            val result = accumulator.onHeartbeat(timestampNs, confidence = 1.0, atMs = atMs)
            if (result is HeartbeatHrvResult.Accepted) accepted = result
        }

        assertNotNull(accepted)
        assertTrue(accepted!!.atMs - rejected!!.atMs < 30_000L)
        assertTrue(accepted!!.estimate.quality >= 0.55)
    }

    @Test
    fun rejectedWindowsAreThrottledSeparatelyFromAcceptedWindows() {
        val accumulator = HeartbeatHrvAccumulator(
            hrvEmitIntervalMs = 0L,
            rejectedWindowEmitIntervalMs = 2_000L
        )
        var timestampNs = 1_000_000_000L
        var atMs = 31_000L

        assertNull(accumulator.onHeartbeat(timestampNs, confidence = 1.0, atMs = atMs))
        var rejected: HeartbeatHrvResult.Rejected? = null
        repeat(24) {
            timestampNs += 500_000_000L
            atMs += 500L
            val result = accumulator.onHeartbeat(timestampNs, confidence = 1.0, atMs = atMs)
            if (result is HeartbeatHrvResult.Rejected) rejected = result
        }
        assertNotNull(rejected)

        timestampNs += 500_000_000L
        atMs += 500L
        assertNull(accumulator.onHeartbeat(timestampNs, confidence = 1.0, atMs = atMs))

        timestampNs += 2_000_000_000L
        atMs += 2_000L
        val secondRejected = accumulator.onHeartbeat(timestampNs, confidence = 1.0, atMs = atMs)

        assertTrue(secondRejected is HeartbeatHrvResult.Rejected)
        secondRejected as HeartbeatHrvResult.Rejected
        assertEquals("insufficient_window", secondRejected.reason)
    }

    @Test
    fun sensorGapImmediatelyRejectsAndClearsCurrentWindowAfterAcceptedRmssd() {
        val accumulator = HeartbeatHrvAccumulator()
        var timestampNs = 1_000_000_000L
        var atMs = 1_000L

        assertNull(accumulator.onHeartbeat(timestampNs, confidence = 1.0, atMs = atMs))
        var accepted: HeartbeatHrvResult.Accepted? = null
        repeat(45) { index ->
            timestampNs += if (index % 2 == 0) 800_000_000L else 820_000_000L
            atMs += if (index % 2 == 0) 800L else 820L
            val result = accumulator.onHeartbeat(timestampNs, confidence = 1.0, atMs = atMs)
            if (result is HeartbeatHrvResult.Accepted) accepted = result
        }
        assertNotNull(accepted)

        timestampNs += 2_500_000_000L
        atMs += 2_500L
        val rejected = accumulator.onHeartbeat(timestampNs, confidence = 1.0, atMs = atMs)

        assertTrue(rejected is HeartbeatHrvResult.Rejected)
        rejected as HeartbeatHrvResult.Rejected
        assertEquals("sensor_gap_reset", rejected.reason)
        assertEquals("sensor_gap_reset", rejected.windowQuality.rejectionReason)
        assertTrue(rejected.windowQuality.rawRrCount > 0)
    }

    @Test
    fun sensorGapResetClearsAcceptedThrottleForNextValidWindow() {
        val accumulator = HeartbeatHrvAccumulator(
            hrvEmitIntervalMs = 30_000L,
            resetRejectionEmitIntervalMs = 0L
        )
        var timestampNs = 1_000_000_000L
        var atMs = 1_000L

        assertNull(accumulator.onHeartbeat(timestampNs, confidence = 1.0, atMs = atMs))
        var acceptedBeforeGap: HeartbeatHrvResult.Accepted? = null
        while (acceptedBeforeGap == null) {
            timestampNs += 820_000_000L
            atMs += 820L
            val result = accumulator.onHeartbeat(timestampNs, confidence = 1.0, atMs = atMs)
            if (result is HeartbeatHrvResult.Accepted) acceptedBeforeGap = result
        }
        val acceptedBeforeGapSensorMs = timestampNs / 1_000_000L

        timestampNs += 2_500_000_000L
        atMs += 2_500L
        val gap = accumulator.onHeartbeat(timestampNs, confidence = 1.0, atMs = atMs)
        assertTrue(gap is HeartbeatHrvResult.Rejected)
        assertEquals("sensor_gap_reset", (gap as HeartbeatHrvResult.Rejected).reason)

        var rebuiltAccepted: HeartbeatHrvResult.Accepted? = null
        repeat(28) { index ->
            val rrMs = if (index % 2 == 0) 800L else 820L
            timestampNs += rrMs * 1_000_000L
            atMs += rrMs
            val result = accumulator.onHeartbeat(timestampNs, confidence = 1.0, atMs = atMs)
            if (result is HeartbeatHrvResult.Accepted && rebuiltAccepted == null) {
                rebuiltAccepted = result
            }
        }

        assertNotNull(rebuiltAccepted)
        assertTrue(timestampNs / 1_000_000L - acceptedBeforeGapSensorMs < 30_000L)
        assertTrue(rebuiltAccepted!!.estimate.quality >= 0.55)
    }

    @Test
    fun repeatedSensorGapsAreThrottledButStillResetWindow() {
        val accumulator = HeartbeatHrvAccumulator()
        var timestampNs = 1_000_000_000L
        var atMs = 31_000L

        assertNull(accumulator.onHeartbeat(timestampNs, confidence = 1.0, atMs = atMs))
        timestampNs += 2_500_000_000L
        atMs += 2_500L
        assertEquals(
            "sensor_gap_reset",
            (accumulator.onHeartbeat(timestampNs, confidence = 1.0, atMs = atMs) as HeartbeatHrvResult.Rejected).reason
        )

        timestampNs += 2_500_000_000L
        atMs += 2_500L
        assertNull(accumulator.onHeartbeat(timestampNs, confidence = 1.0, atMs = atMs))
    }

    @Test
    fun firstEarlySensorGapIsLoggedImmediately() {
        val accumulator = HeartbeatHrvAccumulator()

        assertNull(accumulator.onHeartbeat(timestampNs = 1_000_000_000L, confidence = 1.0, atMs = 1_000L))

        val rejected = accumulator.onHeartbeat(
            timestampNs = 3_500_000_000L,
            confidence = 1.0,
            atMs = 3_500L
        )

        assertTrue(rejected is HeartbeatHrvResult.Rejected)
        rejected as HeartbeatHrvResult.Rejected
        assertEquals("sensor_gap_reset", rejected.reason)
        assertEquals("sensor_gap_reset", rejected.windowQuality.rejectionReason)
    }

    @Test
    fun nonMonotonicHeartbeatTimestampRejectsCurrentWindow() {
        val accumulator = HeartbeatHrvAccumulator()

        assertNull(accumulator.onHeartbeat(timestampNs = 2_000_000_000L, confidence = 1.0, atMs = 2_000L))
        assertNull(accumulator.onHeartbeat(timestampNs = 2_800_000_000L, confidence = 1.0, atMs = 2_800L))

        val rejected = accumulator.onHeartbeat(timestampNs = 2_700_000_000L, confidence = 1.0, atMs = 32_700L)

        assertTrue(rejected is HeartbeatHrvResult.Rejected)
        rejected as HeartbeatHrvResult.Rejected
        assertEquals("non_monotonic_timestamp", rejected.reason)
        assertEquals("non_monotonic_timestamp", rejected.windowQuality.rejectionReason)
        assertEquals(1, rejected.windowQuality.rawRrCount)
    }

    @Test
    fun firstEarlyNonMonotonicHeartbeatTimestampIsLoggedImmediately() {
        val accumulator = HeartbeatHrvAccumulator()

        assertNull(accumulator.onHeartbeat(timestampNs = 2_000_000_000L, confidence = 1.0, atMs = 2_000L))
        assertNull(accumulator.onHeartbeat(timestampNs = 2_800_000_000L, confidence = 1.0, atMs = 2_800L))

        val rejected = accumulator.onHeartbeat(timestampNs = 2_700_000_000L, confidence = 1.0, atMs = 3_000L)

        assertTrue(rejected is HeartbeatHrvResult.Rejected)
        rejected as HeartbeatHrvResult.Rejected
        assertEquals("non_monotonic_timestamp", rejected.reason)
        assertEquals("non_monotonic_timestamp", rejected.windowQuality.rejectionReason)
        assertEquals(1, rejected.windowQuality.rawRrCount)
    }

    @Test
    fun nonMonotonicHeartbeatTimestampDropsAnchorUntilFreshBeat() {
        val accumulator = HeartbeatHrvAccumulator(
            minRrIntervalsForHrv = 2,
            hrvEmitIntervalMs = 0L,
            resetRejectionEmitIntervalMs = 0L
        )

        assertNull(accumulator.onHeartbeat(timestampNs = 10_000_000_000L, confidence = 1.0, atMs = 10_000L))
        assertNull(accumulator.onHeartbeat(timestampNs = 10_800_000_000L, confidence = 1.0, atMs = 10_800L))

        val rejected = accumulator.onHeartbeat(timestampNs = 10_700_000_000L, confidence = 1.0, atMs = 40_000L)

        assertTrue(rejected is HeartbeatHrvResult.Rejected)
        assertEquals("non_monotonic_timestamp", (rejected as HeartbeatHrvResult.Rejected).reason)

        assertNull(accumulator.onHeartbeat(timestampNs = 11_500_000_000L, confidence = 1.0, atMs = 40_800L))
        assertNull(accumulator.onHeartbeat(timestampNs = 12_300_000_000L, confidence = 1.0, atMs = 41_600L))
    }

    @Test
    fun nonMonotonicWallTimeRejectsCurrentWindowAndKeepsCurrentBeatAsFreshAnchor() {
        val accumulator = HeartbeatHrvAccumulator(
            minRrIntervalsForHrv = 2,
            hrvEmitIntervalMs = 0L,
            resetRejectionEmitIntervalMs = 0L
        )

        assertNull(accumulator.onHeartbeat(timestampNs = 10_000_000_000L, confidence = 1.0, atMs = 10_000L))
        assertNull(accumulator.onHeartbeat(timestampNs = 10_800_000_000L, confidence = 1.0, atMs = 10_800L))

        val rejected = accumulator.onHeartbeat(timestampNs = 11_600_000_000L, confidence = 1.0, atMs = 9_000L)

        assertTrue(rejected is HeartbeatHrvResult.Rejected)
        rejected as HeartbeatHrvResult.Rejected
        assertEquals("non_monotonic_wall_time", rejected.reason)
        assertEquals("non_monotonic_wall_time", rejected.windowQuality.rejectionReason)
        assertEquals(1, rejected.windowQuality.rawRrCount)

        assertNull(accumulator.onHeartbeat(timestampNs = 12_400_000_000L, confidence = 1.0, atMs = 9_800L))
        val afterWallClockResetWindow = accumulator.onHeartbeat(
            timestampNs = 13_200_000_000L,
            confidence = 1.0,
            atMs = 10_600L
        )

        assertTrue(afterWallClockResetWindow is HeartbeatHrvResult.Rejected)
        afterWallClockResetWindow as HeartbeatHrvResult.Rejected
        assertEquals("insufficient_clean_rr", afterWallClockResetWindow.reason)
        assertEquals(2, afterWallClockResetWindow.windowQuality.rawRrCount)
        assertTrue(afterWallClockResetWindow.windowQuality.windowStartMs > 0L)
        assertTrue(afterWallClockResetWindow.windowQuality.windowStartMs < afterWallClockResetWindow.windowQuality.windowEndMs)
    }

    @Test
    fun sensorGapResetKeepsCurrentBeatAsFreshAnchor() {
        val accumulator = HeartbeatHrvAccumulator(
            minRrIntervalsForHrv = 2,
            hrvEmitIntervalMs = 0L,
            resetRejectionEmitIntervalMs = 0L
        )

        assertNull(accumulator.onHeartbeat(timestampNs = 1_000_000_000L, confidence = 1.0, atMs = 1_000L))
        assertNull(accumulator.onHeartbeat(timestampNs = 1_800_000_000L, confidence = 1.0, atMs = 1_800L))

        val gap = accumulator.onHeartbeat(timestampNs = 4_300_000_000L, confidence = 1.0, atMs = 4_300L)

        assertTrue(gap is HeartbeatHrvResult.Rejected)
        assertEquals("sensor_gap_reset", (gap as HeartbeatHrvResult.Rejected).reason)
        assertNull(accumulator.onHeartbeat(timestampNs = 5_100_000_000L, confidence = 1.0, atMs = 5_100L))
        val afterGapWindow = accumulator.onHeartbeat(timestampNs = 5_900_000_000L, confidence = 1.0, atMs = 5_900L)
        assertTrue(afterGapWindow is HeartbeatHrvResult.Rejected)
        afterGapWindow as HeartbeatHrvResult.Rejected
        assertEquals("insufficient_clean_rr", afterGapWindow.reason)
        assertEquals(2, afterGapWindow.windowQuality.rawRrCount)
    }

    @Test
    fun noisyLowConfidenceWindowsEmitRmssdWithQualityDiagnostics() {
        val accumulator = HeartbeatHrvAccumulator(
            hrvEmitIntervalMs = 0L,
            rejectedWindowEmitIntervalMs = 0L
        )
        var timestampNs = 1_000_000_000L
        var atMs = 31_000L

        assertNull(accumulator.onHeartbeat(timestampNs, confidence = 1.0, atMs = atMs))
        var accepted: HeartbeatHrvResult.Accepted? = null
        repeat(60) { index ->
            timestampNs += 800_000_000L
            atMs += 800L
            val confidence = if (index % 7 == 0) 0.20 else 1.0
            val result = accumulator.onHeartbeat(timestampNs, confidence = confidence, atMs = atMs)
            if (result is HeartbeatHrvResult.Accepted) accepted = result
        }

        assertNotNull(accepted)
        assertTrue(accepted!!.estimate.cleanRrCount >= 24)
        assertTrue(accepted!!.estimate.lowConfidenceRrCount > 0)
        assertTrue(accepted!!.estimate.quality in 0.0..1.0)
    }

    @Test
    fun currentLowConfidenceHeartbeatUsesPreviousCleanWindow() {
        val accumulator = HeartbeatHrvAccumulator(
            hrvEmitIntervalMs = 0L,
            rejectedWindowEmitIntervalMs = 0L
        )
        var timestampNs = 1_000_000_000L
        var atMs = 31_000L

        assertNull(accumulator.onHeartbeat(timestampNs, confidence = 1.0, atMs = atMs))
        repeat(56) {
            timestampNs += 800_000_000L
            atMs += 800L
            accumulator.onHeartbeat(timestampNs, confidence = 1.0, atMs = atMs)
        }

        timestampNs += 800_000_000L
        atMs += 800L
        val accepted = accumulator.onHeartbeat(timestampNs, confidence = 0.20, atMs = atMs)

        assertTrue(accepted is HeartbeatHrvResult.Accepted)
        accepted as HeartbeatHrvResult.Accepted
        assertTrue(accepted.estimate.cleanRrCount >= 24)
        assertEquals(1, accepted.estimate.lowConfidenceRrCount)
    }

    @Test
    fun currentRrArtifactRejectsOtherwiseCleanWindow() {
        val accumulator = HeartbeatHrvAccumulator(
            hrvEmitIntervalMs = 0L,
            rejectedWindowEmitIntervalMs = 0L
        )
        var timestampNs = 1_000_000_000L
        var atMs = 31_000L

        assertNull(accumulator.onHeartbeat(timestampNs, confidence = 1.0, atMs = atMs))
        repeat(56) {
            timestampNs += 800_000_000L
            atMs += 800L
            accumulator.onHeartbeat(timestampNs, confidence = 1.0, atMs = atMs)
        }

        timestampNs += 250_000_000L
        atMs += 250L
        val rejected = accumulator.onHeartbeat(timestampNs, confidence = 1.0, atMs = atMs)

        assertTrue(rejected is HeartbeatHrvResult.Rejected)
        rejected as HeartbeatHrvResult.Rejected
        assertEquals("current_rr_artifact", rejected.reason)
        assertTrue(rejected.windowQuality.cleanRrCount >= 24)
        assertEquals(1, rejected.windowQuality.rejectedRrCount)
    }
}
