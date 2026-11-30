package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LastGaspRelayPolicyTest {
    private val none = LastGaspRelayPolicy.NONE_HANDLED

    @Test
    fun firesOnceAtSixAndOnceAtThreeDuringOneDischarge() {
        var handled = none
        val fired = mutableListOf<Int>()
        for (level in listOf(12, 9, 7, 6, 6, 5, 4, 3, 3, 2, 1, 0)) {
            val d = LastGaspRelayPolicy.evaluate(level, charging = false, handledThreshold = handled)
            d.firedThreshold?.let(fired::add)
            handled = d.handledThreshold
        }
        assertEquals(listOf(6, 3), fired)
    }

    @Test
    fun aJumpPastBothThresholdsFiresOnlyOnce() {
        val d = LastGaspRelayPolicy.evaluate(2, charging = false, handledThreshold = none)
        assertEquals(3, d.firedThreshold)
        assertNull(LastGaspRelayPolicy.evaluate(1, charging = false, handledThreshold = d.handledThreshold).firedThreshold)
    }

    @Test
    fun neverFiresWhileChargingAndChargingRearms() {
        assertFalse(LastGaspRelayPolicy.evaluate(4, charging = true, handledThreshold = none).fire)
        val afterSix = LastGaspRelayPolicy.evaluate(6, charging = false, handledThreshold = none)
        assertTrue(afterSix.fire)
        val plugged = LastGaspRelayPolicy.evaluate(6, charging = true, handledThreshold = afterSix.handledThreshold)
        assertEquals(none, plugged.handledThreshold)
        assertEquals(6, LastGaspRelayPolicy.evaluate(6, charging = false, handledThreshold = plugged.handledThreshold).firedThreshold)
    }

    @Test
    fun smallUpwardWobbleDoesNotRefireButClimbingClearRearms() {
        val six = LastGaspRelayPolicy.evaluate(6, false, none)
        val wobble = LastGaspRelayPolicy.evaluate(7, false, six.handledThreshold)
        assertFalse(wobble.fire)
        assertFalse(LastGaspRelayPolicy.evaluate(6, false, wobble.handledThreshold).fire)
        val clear = LastGaspRelayPolicy.evaluate(LastGaspRelayPolicy.REARM_ABOVE_PERCENT + 1, false, six.handledThreshold)
        assertEquals(none, clear.handledThreshold)
    }

    @Test
    fun unknownLevelIsIgnored() {
        assertFalse(LastGaspRelayPolicy.evaluate(-1, false, none).fire)
        assertFalse(LastGaspRelayPolicy.evaluate(101, false, none).fire)
    }

    @Test
    fun batteryIsOnlyPolledFastWhenAlreadyLowAndDischarging() {
        assertFalse(LastGaspRelayPolicy.shouldFastPoll(50, charging = false))
        assertFalse(LastGaspRelayPolicy.shouldFastPoll(-1, charging = false))
        assertFalse(LastGaspRelayPolicy.shouldFastPoll(5, charging = true))
        assertTrue(LastGaspRelayPolicy.shouldFastPoll(10, charging = false))
        assertTrue(LastGaspRelayPolicy.shouldFastPoll(2, charging = false))
    }

    @Test
    fun aChunkThatJustStartedIsNotRotatedAgain() {
        assertFalse(LastGaspRelayPolicy.shouldRotate(5_000L))
        assertTrue(LastGaspRelayPolicy.shouldRotate(10 * 60_000L))
    }

    @Test
    fun encodingBeforeBluetoothWinsForShortAndFullChunks() {
        val perMinute = RelayTransferEstimate.PCM_BYTES_PER_AUDIO_SECOND * 60
        assertTrue(RelayTransferEstimate.encodeFirst(3 * perMinute))
        assertTrue(RelayTransferEstimate.encodeFirst(30 * perMinute))
        // The 2026-11-21 field numbers: 72 s to encode 30 minutes; raw would need ~14 minutes of Bluetooth.
        val full = 30 * perMinute
        assertTrue(RelayTransferEstimate.encodeThenSendSeconds(full) < 3 * 60)
        assertTrue(RelayTransferEstimate.rawSendSeconds(full) > 10 * 60)
    }

    @Test
    fun aPathologicallySlowEncoderFlipsTheChoiceToRaw() {
        val tenMinutes = RelayTransferEstimate.PCM_BYTES_PER_AUDIO_SECOND * 600
        assertFalse(RelayTransferEstimate.encodeFirst(tenMinutes, encodeSecondsPerAudioSecond = 1.0))
    }
}
