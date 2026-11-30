package ai.etti.clawhark

import ai.etti.clawhark.link.RelayLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneRelayPolicyTest {
    @Test
    fun onlyAnExplicitUploadedStatusPermitsDeletion() {
        fun status(state: RelayLink.State) = RelayLink.Status(state, phoneCanUpload = true)
        assertTrue(PhoneRelayPolicy.mayDelete(status(RelayLink.State.Uploaded)))
        assertFalse(PhoneRelayPolicy.mayDelete(status(RelayLink.State.Stored)))
        assertFalse(PhoneRelayPolicy.mayDelete(status(RelayLink.State.Unknown)))
        assertFalse(PhoneRelayPolicy.mayDelete(status(RelayLink.State.Failed)))
        assertFalse(PhoneRelayPolicy.mayDelete(null))
    }

    @Test
    fun batteryPassesAreSmallAndSpacedChargingPassesAreNot() {
        assertEquals(1, PhoneRelayPolicy.filesAllowed(charging = false))
        assertEquals(Int.MAX_VALUE, PhoneRelayPolicy.filesAllowed(charging = true))
        val t = 100 * 60_000L
        assertFalse(PhoneRelayPolicy.passDue(t + 9 * 60_000L, t, charging = false))
        assertTrue(PhoneRelayPolicy.passDue(t + 10 * 60_000L, t, charging = false))
        assertTrue(PhoneRelayPolicy.passDue(t + 61_000L, t, charging = true))
        // A first pass (never attempted) is always due.
        assertTrue(PhoneRelayPolicy.passDue(t, 0L, charging = false))
    }

    @Test
    fun onBatteryOnlyFreshRecordingsAreEligibleAndFailuresBackOff() {
        val now = 1_000 * 60_000L
        val fresh = now - 20 * 60_000L
        val old = now - 5 * 60 * 60_000L
        assertTrue(PhoneRelayPolicy.eligible(now, fresh, charging = false, retryNotBeforeMs = 0))
        assertFalse(PhoneRelayPolicy.eligible(now, old, charging = false, retryNotBeforeMs = 0))
        assertTrue(PhoneRelayPolicy.eligible(now, old, charging = true, retryNotBeforeMs = 0))
        assertFalse(PhoneRelayPolicy.eligible(now, fresh, charging = true, retryNotBeforeMs = now + 1))
    }

    @Test
    fun confirmTimeoutGrowsWithSizeButIsBounded() {
        val small = PhoneRelayPolicy.confirmTimeoutMs(7L * 1024 * 1024)
        val raw = PhoneRelayPolicy.confirmTimeoutMs(58L * 1024 * 1024)
        assertTrue(raw > small)
        assertTrue(small >= 3 * 60_000L)
        assertEquals(15 * 60_000L, PhoneRelayPolicy.confirmTimeoutMs(10L * 1024 * 1024 * 1024))
    }

    @Test
    fun startupCatchUpSendsLeftoversRegardlessOfAgeButRoutineDoesNot() {
        val processStart = 1_000 * 60_000L
        val now = processStart + 60_000L
        val leftover = processStart - 3 * 60 * 60_000L // the 16:40 chunk seen again at 19:40
        assertFalse(PhoneRelayPolicy.eligible(now, leftover, charging = false, retryNotBeforeMs = 0))
        assertTrue(
            PhoneRelayPolicy.eligible(
                now, leftover, charging = false, retryNotBeforeMs = 0,
                mode = RelayPassMode.StartupCatchUp, processStartedAtMs = processStart
            )
        )
        assertEquals(
            PhoneRelayPolicy.MAX_FILES_PER_STARTUP_CATCH_UP_PASS,
            PhoneRelayPolicy.filesAllowed(charging = false, mode = RelayPassMode.StartupCatchUp)
        )
        // The first catch-up pass does not wait for the 10-minute routine spacing.
        assertTrue(PhoneRelayPolicy.passDue(now, 0L, charging = false, mode = RelayPassMode.StartupCatchUp))
        assertFalse(PhoneRelayPolicy.passDue(now, now - 60_000L, charging = false, mode = RelayPassMode.StartupCatchUp))
    }

    @Test
    fun startupCatchUpOffersLeftoversBeforeTinyPostRestartCaptures() {
        data class F(val name: String, val modified: Long)
        val start = 10_000L
        val files = listOf(
            F("chunk_2026-11-21_16-09-52_848.m4a", 1_000L),
            F("chunk_2026-11-21_16-40-02_848_capture_19.wav", 2_000L),
            F("chunk_2026-11-21_19-39-04_333_capture_1.wav", 11_000L),
            F("chunk_2026-11-21_19-39-41_624_capture_1.wav", 12_000L)
        )
        val catchUp = PhoneRelayPolicy.relayOrder(files, { it.name }, { it.modified }, RelayPassMode.StartupCatchUp, start)
        assertEquals(
            listOf(files[1], files[0], files[3], files[2]),
            catchUp
        )
        val routine = PhoneRelayPolicy.relayOrder(files, { it.name }, { it.modified }, RelayPassMode.Routine, start)
        assertEquals(files.reversed(), routine)
    }

    @Test
    fun lastGaspIgnoresAgeBackoffAndSpacingAndSendsSeveralFiles() {
        val now = 1_000 * 60_000L
        val old = now - 5 * 60 * 60_000L
        assertTrue(
            PhoneRelayPolicy.eligible(now, old, charging = false, retryNotBeforeMs = now + 60_000L, mode = RelayPassMode.LastGasp)
        )
        assertTrue(PhoneRelayPolicy.passDue(now, now - 1_000L, charging = false, mode = RelayPassMode.LastGasp))
        assertEquals(
            PhoneRelayPolicy.MAX_FILES_PER_LAST_GASP_PASS,
            PhoneRelayPolicy.filesAllowed(charging = false, mode = RelayPassMode.LastGasp)
        )
        assertTrue(PhoneRelayPolicy.MAX_FILES_PER_LAST_GASP_PASS > PhoneRelayPolicy.MAX_FILES_PER_PASS_ON_BATTERY)
    }
}
