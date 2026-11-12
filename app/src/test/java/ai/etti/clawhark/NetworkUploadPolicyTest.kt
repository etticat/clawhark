package ai.etti.clawhark

import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkUploadPolicyTest {
    @Test
    fun observedDrainPressureStopsRoutineNetworkButNotManualOrChargingWork() {
        val critical = NetworkUploadPolicy.decide(
            connected = true,
            unmetered = true,
            charging = false,
            batteryPercent = 90,
            backlogAgeMs = NetworkUploadPolicy.METERED_FALLBACK_AGE_MS,
            storagePressurePercent = 90,
            meteredBytesUsedInWindow = 0L,
            force = false,
            wifiOnlyEnabled = false,
            batteryPressure = BatteryPressure.CriticalBattery
        )
        assertFalse(critical.allowed)
        assertEquals("observed_drain_pressure", critical.reason)

        val manual = NetworkUploadPolicy.decide(
            connected = true,
            unmetered = false,
            charging = false,
            batteryPercent = 10,
            backlogAgeMs = 0L,
            storagePressurePercent = 0,
            meteredBytesUsedInWindow = 0L,
            force = true,
            wifiOnlyEnabled = true,
            batteryPressure = BatteryPressure.CriticalBattery
        )
        assertTrue(manual.allowed)

        val charging = NetworkUploadPolicy.decide(
            connected = true,
            unmetered = false,
            charging = true,
            batteryPercent = 10,
            backlogAgeMs = 0L,
            storagePressurePercent = 0,
            meteredBytesUsedInWindow = 0L,
            force = false,
            wifiOnlyEnabled = true,
            batteryPressure = BatteryPressure.CriticalBattery
        )
        assertTrue(charging.allowed)
    }

    @Test
    fun offlineAndLowBatteryRoutineWorkWaitsButChargingConnectedDrainsBacklog() {
        val offline = NetworkUploadPolicy.decide(
            connected = false,
            unmetered = false,
            charging = false,
            batteryPercent = 100,
            backlogAgeMs = NetworkUploadPolicy.METERED_FALLBACK_AGE_MS,
            storagePressurePercent = 90,
            meteredBytesUsedInWindow = 0L,
            force = false,
            wifiOnlyEnabled = false
        )
        assertFalse(offline.allowed)
        assertEquals("no_active_network", offline.reason)

        val lowBattery = NetworkUploadPolicy.decide(
            connected = true,
            unmetered = true,
            charging = false,
            batteryPercent = 29,
            backlogAgeMs = NetworkUploadPolicy.METERED_FALLBACK_AGE_MS,
            storagePressurePercent = 90,
            meteredBytesUsedInWindow = 0L,
            force = false,
            wifiOnlyEnabled = false
        )
        assertFalse(lowBattery.allowed)
        assertEquals("battery_below_30", lowBattery.reason)

        val charging = NetworkUploadPolicy.decide(
            connected = true,
            unmetered = false,
            charging = true,
            batteryPercent = 10,
            backlogAgeMs = 0L,
            storagePressurePercent = 0,
            meteredBytesUsedInWindow = NetworkUploadPolicy.METERED_WINDOW_MAX_BYTES,
            force = false,
            wifiOnlyEnabled = true
        )
        assertTrue(charging.allowed)
        assertEquals(Int.MAX_VALUE, charging.maxAudioFiles)
        assertEquals(Long.MAX_VALUE, charging.maxMeteredBytes)
    }

    @Test
    fun routineUnmeteredSyncTricklesOneAudioOnlyAtFiftyPercent() {
        val allowed = NetworkUploadPolicy.decide(
            connected = true,
            unmetered = true,
            charging = false,
            batteryPercent = 50,
            backlogAgeMs = 0L,
            storagePressurePercent = 20,
            meteredBytesUsedInWindow = 0L,
            force = false,
            wifiOnlyEnabled = false
        )
        assertTrue(allowed.allowed)
        assertEquals(1, allowed.maxAudioFiles)

        val deferred = NetworkUploadPolicy.decide(
            connected = true,
            unmetered = true,
            charging = false,
            batteryPercent = 49,
            backlogAgeMs = 0L,
            storagePressurePercent = 20,
            meteredBytesUsedInWindow = 0L,
            force = false,
            wifiOnlyEnabled = false
        )
        assertFalse(deferred.allowed)
    }

    @Test
    fun staleBacklogAllowsUnmeteredThirtyPercentButMeteredStillNeedsFifty() {
        val staleAge = NetworkUploadPolicy.METERED_FALLBACK_AGE_MS
        val unmetered = NetworkUploadPolicy.decide(
            connected = true,
            unmetered = true,
            charging = false,
            batteryPercent = 30,
            backlogAgeMs = staleAge,
            storagePressurePercent = 20,
            meteredBytesUsedInWindow = 0L,
            force = false,
            wifiOnlyEnabled = false
        )
        assertTrue(unmetered.allowed)
        assertEquals(1, unmetered.maxAudioFiles)

        val metered = NetworkUploadPolicy.decide(
            connected = true,
            unmetered = false,
            charging = false,
            batteryPercent = 49,
            backlogAgeMs = staleAge,
            storagePressurePercent = 20,
            meteredBytesUsedInWindow = 0L,
            force = false,
            wifiOnlyEnabled = false
        )
        assertFalse(metered.allowed)
    }

    @Test
    fun meteredFallbackEnforcesEightMegabytesPerSixHours() {
        val decision = NetworkUploadPolicy.decide(
            connected = true,
            unmetered = false,
            charging = false,
            batteryPercent = 50,
            backlogAgeMs = NetworkUploadPolicy.METERED_FALLBACK_AGE_MS,
            storagePressurePercent = 20,
            meteredBytesUsedInWindow = NetworkUploadPolicy.METERED_WINDOW_MAX_BYTES - 10L,
            force = false,
            wifiOnlyEnabled = false
        )
        assertTrue(decision.allowed)
        assertEquals(10L, decision.maxMeteredBytes)

        val exhausted = NetworkUploadPolicy.decide(
            connected = true,
            unmetered = false,
            charging = false,
            batteryPercent = 50,
            backlogAgeMs = NetworkUploadPolicy.METERED_FALLBACK_AGE_MS,
            storagePressurePercent = 20,
            meteredBytesUsedInWindow = NetworkUploadPolicy.METERED_WINDOW_MAX_BYTES,
            force = false,
            wifiOnlyEnabled = false
        )
        assertFalse(exhausted.allowed)
    }

    @Test
    fun retryDelayStartsAtFiveMinutesAndCapsAtSixHoursWithJitter() {
        val first = DriveRetryBackoff.retryDelayMs("recording", 1)
        val later = DriveRetryBackoff.retryDelayMs("recording", 4)
        val capped = DriveRetryBackoff.retryDelayMs("recording", 30)
        assertTrue(first >= DriveRetryBackoff.BASE_DELAY_MS)
        assertTrue(first < DriveRetryBackoff.BASE_DELAY_MS * 2)
        assertTrue(later > first)
        assertEquals(DriveRetryBackoff.MAX_DELAY_MS, capped)
    }

    @Test
    fun wifiOnlyDisabledNeverDefers() {
        assertFalse(
            NetworkUploadPolicy.shouldDeferForMeteredNetwork(
                wifiOnlyEnabled = false,
                networkUnmetered = false,
                force = false
            )
        )
    }

    @Test
    fun wifiOnlyDefersOnMeteredNetwork() {
        assertTrue(
            NetworkUploadPolicy.shouldDeferForMeteredNetwork(
                wifiOnlyEnabled = true,
                networkUnmetered = false,
                force = false
            )
        )
    }

    @Test
    fun wifiOnlyUploadsOnUnmeteredNetwork() {
        assertFalse(
            NetworkUploadPolicy.shouldDeferForMeteredNetwork(
                wifiOnlyEnabled = true,
                networkUnmetered = true,
                force = false
            )
        )
    }

    @Test
    fun forcedUploadBypassesWifiOnlyGateEvenOnMetered() {
        assertFalse(
            NetworkUploadPolicy.shouldDeferForMeteredNetwork(
                wifiOnlyEnabled = true,
                networkUnmetered = false,
                force = true
            )
        )
    }
}
