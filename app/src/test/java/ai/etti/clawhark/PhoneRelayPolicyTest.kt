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
}
