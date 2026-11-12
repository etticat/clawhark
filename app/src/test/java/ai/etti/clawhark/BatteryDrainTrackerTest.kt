package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryDrainTrackerTest {
    @Test
    fun ignoresInvalidBatteryLevels() {
        assertNull(BatteryDrainTracker.observe(nowMs = 0L, level = -1, charging = false, previous = null))
        assertNull(BatteryDrainTracker.observe(nowMs = 0L, level = 101, charging = false, previous = null))
    }

    @Test
    fun startsWindowFromFirstSample() {
        val snapshot = BatteryDrainTracker.observe(
            nowMs = 1_000L,
            level = 82,
            charging = false,
            previous = null,
        )!!

        assertEquals(82, snapshot.windowStartLevel)
        assertEquals(0, snapshot.drainPercent)
        assertFalse(snapshot.shouldLogHourly)
    }

    @Test
    fun computesHourlyDrainAfterOneHour() {
        val state = BatteryDrainState(windowStartMs = 0L, windowStartLevel = 90)
        val snapshot = BatteryDrainTracker.observe(
            nowMs = 60 * 60 * 1000L,
            level = 84,
            charging = false,
            previous = state,
        )!!

        assertEquals(6, snapshot.drainPercent)
        assertEquals(6.0, snapshot.drainPercentPerHour, 0.01)
        assertTrue(snapshot.shouldLogHourly)
        assertEquals(60 * 60 * 1000L, snapshot.nextState.lastLoggedMs)
    }

    @Test
    fun doesNotLogAgainBeforeInterval() {
        val state = BatteryDrainState(
            windowStartMs = 0L,
            windowStartLevel = 90,
            lastLoggedMs = 60 * 60 * 1000L,
        )
        val snapshot = BatteryDrainTracker.observe(
            nowMs = 90 * 60 * 1000L,
            level = 82,
            charging = false,
            previous = state,
        )!!

        assertEquals(8, snapshot.drainPercent)
        assertFalse(snapshot.shouldLogHourly)
    }

    @Test
    fun chargingResetsWindowAndDrain() {
        val state = BatteryDrainState(windowStartMs = 0L, windowStartLevel = 90)
        val snapshot = BatteryDrainTracker.observe(
            nowMs = 60 * 60 * 1000L,
            level = 70,
            charging = true,
            previous = state,
        )!!

        assertEquals(70, snapshot.windowStartLevel)
        assertEquals(0, snapshot.drainPercent)
        assertFalse(snapshot.shouldLogHourly)
    }

    @Test
    fun risingBatteryLevelResetsWindow() {
        val state = BatteryDrainState(windowStartMs = 0L, windowStartLevel = 80)
        val snapshot = BatteryDrainTracker.observe(
            nowMs = 30 * 60 * 1000L,
            level = 85,
            charging = false,
            previous = state,
        )!!

        assertEquals(85, snapshot.windowStartLevel)
        assertEquals(0, snapshot.drainPercent)
    }

    @Test
    fun computesObservedAverageDrainAcrossBatterySamples() {
        val first = BatteryDrainTracker.observe(
            nowMs = 1_000L,
            level = 90,
            charging = false,
            previous = null,
        )!!
        val second = BatteryDrainTracker.observe(
            nowMs = 30 * 60 * 1000L + 1_000L,
            level = 89,
            charging = false,
            previous = first.nextState,
        )!!
        val third = BatteryDrainTracker.observe(
            nowMs = 60 * 60 * 1000L + 1_000L,
            level = 89,
            charging = false,
            previous = second.nextState,
        )!!

        assertEquals(1, second.sampleDrainPercent)
        assertEquals(30 * 60 * 1000L, second.sampleDeltaMs)
        assertEquals(2.0, second.averageDrainPercentPerHour, 0.01)
        assertEquals(0, third.sampleDrainPercent)
        assertEquals(60 * 60 * 1000L, third.observedDischargeMs)
        assertEquals(1, third.observedDrainPercent)
        assertEquals(1.0, third.averageDrainPercentPerHour, 0.01)
    }

    @Test
    fun adaptivePressureIgnoresOnePercentQuantizationUntilEvidenceIsMeaningful() {
        assertNull(
            BatteryDrainConfidencePolicy.actionableDrainPercentPerHour(
                drainPercentPerHour = 12.0,
                observedDischargeMs = 5 * 60 * 1000L,
                observedDrainPercent = 1
            )
        )
        assertEquals(
            6.0,
            BatteryDrainConfidencePolicy.actionableDrainPercentPerHour(
                drainPercentPerHour = 6.0,
                observedDischargeMs = 30 * 60 * 1000L,
                observedDrainPercent = 2
            )!!,
            0.001
        )
        assertEquals(
            12.0,
            BatteryDrainConfidencePolicy.actionableDrainPercentPerHour(
                drainPercentPerHour = 12.0,
                observedDischargeMs = 15 * 60 * 1000L,
                observedDrainPercent = 3
            )!!,
            0.001
        )
    }
}
