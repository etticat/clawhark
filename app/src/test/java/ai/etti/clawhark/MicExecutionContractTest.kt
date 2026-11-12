package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MicExecutionContractTest {
    @Test
    fun capturingMicDoesNotBlockAgent() {
        val decision = MicExecutionContract.evaluate(
            ClawHarkStatus(
                recording = false,
                pendingChunks = 0,
                micFields = StatusMicFields(
                    recorderServiceRecording = true,
                    audioRecordRecordingState = 3,
                    audioRecordActive = true,
                    micHardwareActive = true,
                    micSessionPresent = true,
                    micSessionActive = true
                )
            )
        )

        assertEquals(MicContractState.Capturing, decision.state)
        assertEquals(MicRecoveryAction.None, decision.action)
        assertTrue(decision.capturing)
        assertFalse(decision.blocksAgent)
    }

    @Test
    fun silencedMicPreemptsAgentAndRequiresVisibleRearm() {
        val decision = MicExecutionContract.evaluate(
            ClawHarkStatus(
                recording = false,
                pendingChunks = 0,
                micFields = StatusMicFields(
                    recorderServiceRecording = true,
                    audioRecordActive = true,
                    micSilencedBySystem = true
                )
            )
        )

        assertEquals(MicContractState.SilencedBySystem, decision.state)
        assertEquals(MicRecoveryAction.RequestVisibleUserRearm, decision.action)
        assertTrue(decision.blocksAgent)
        assertFalse(decision.capturing)
    }

    @Test
    fun inactiveAudioRecordRequestsRestart() {
        val decision = MicExecutionContract.evaluate(
            ClawHarkStatus(
                recording = false,
                pendingChunks = 0,
                micFields = StatusMicFields(
                    recorderServiceRecording = true,
                    audioRecordActive = false
                )
            )
        )

        assertEquals(MicContractState.InactiveAudioRecord, decision.state)
        assertEquals(MicRecoveryAction.RestartAudioRecord, decision.action)
        assertTrue(decision.blocksAgent)
    }
}

