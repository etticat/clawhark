package ai.etti.clawhark

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MicRearmVisibleRecoveryPolicyTest {
    @Test
    fun healthyCapturingMicDoesNotNeedVisibleRearm() {
        assertFalse(
            MicRearmVisibleRecoveryPolicy.needsVisibleRearm(
                status(
                    recording = true,
                    audioRecordActive = true,
                    micHardwareActive = true,
                    micSessionActive = true,
                    micSilencedBySystem = false,
                    micRearmInFlight = false,
                    audioReadRestartInFlight = false
                )
            )
        )
    }

    @Test
    fun silencedOrInactiveMicStillNeedsVisibleRearm() {
        assertTrue(MicRearmVisibleRecoveryPolicy.needsVisibleRearm(status(micSilencedBySystem = true)))
        assertTrue(MicRearmVisibleRecoveryPolicy.needsVisibleRearm(status(micRearmInFlight = true)))
        assertTrue(MicRearmVisibleRecoveryPolicy.needsVisibleRearm(status(audioReadRestartInFlight = true)))
        assertTrue(MicRearmVisibleRecoveryPolicy.needsVisibleRearm(status(recording = false)))
        assertTrue(MicRearmVisibleRecoveryPolicy.needsVisibleRearm(status(audioRecordActive = false)))
        assertTrue(MicRearmVisibleRecoveryPolicy.needsVisibleRearm(status(micHardwareActive = false)))
        assertTrue(MicRearmVisibleRecoveryPolicy.needsVisibleRearm(status(micSessionActive = false)))
    }

    private fun status(
        recording: Boolean = true,
        audioRecordActive: Boolean = true,
        micHardwareActive: Boolean = true,
        micSessionActive: Boolean = true,
        micSilencedBySystem: Boolean = false,
        micRearmInFlight: Boolean = false,
        audioReadRestartInFlight: Boolean = false
    ): ClawHarkStatus {
        return ClawHarkStatus(
            recording = recording,
            pendingChunks = 0,
            micFields = StatusMicFields(
                micSilencedBySystem = micSilencedBySystem,
                audioRecordActive = audioRecordActive,
                micHardwareActive = micHardwareActive,
                micSessionActive = micSessionActive,
                micRearmInFlight = micRearmInFlight,
                audioReadRestartInFlight = audioReadRestartInFlight
            )
        )
    }
}
