package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Test

class MicSessionRecoveryPolicyTest {
    @Test
    fun inactiveAudioRecordRestartsRecorder() {
        assertEquals(
            MicSessionRecoveryPolicy.Action.RestartAudioRecord,
            MicSessionRecoveryPolicy.action(
                isRecording = true,
                audioRecordStarted = false,
                audioReadRestartInFlight = false,
                micSessionState = MicRecordingMonitor.MicSessionState(present = false, silenced = false)
            )
        )
    }

    @Test
    fun silencedMicSessionRequestsForegroundRearm() {
        assertEquals(
            MicSessionRecoveryPolicy.Action.RequestForegroundRearm,
            MicSessionRecoveryPolicy.action(
                isRecording = true,
                audioRecordStarted = true,
                audioReadRestartInFlight = false,
                micSessionState = MicRecordingMonitor.MicSessionState(present = true, silenced = true)
            )
        )
    }

    @Test
    fun missingObservableMicSessionRequestsForegroundRearm() {
        assertEquals(
            MicSessionRecoveryPolicy.Action.RequestForegroundRearm,
            MicSessionRecoveryPolicy.action(
                isRecording = true,
                audioRecordStarted = true,
                audioReadRestartInFlight = false,
                micSessionState = MicRecordingMonitor.MicSessionState(present = false, silenced = false)
            )
        )
    }

    @Test
    fun unobservableMicSessionKeepsCurrentRecorder() {
        assertEquals(
            MicSessionRecoveryPolicy.Action.None,
            MicSessionRecoveryPolicy.action(
                isRecording = true,
                audioRecordStarted = true,
                audioReadRestartInFlight = false,
                micSessionState = MicRecordingMonitor.MicSessionState(
                    present = false,
                    silenced = false,
                    observable = false
                )
            )
        )
    }

    @Test
    fun recoveryIsSuppressedWhenRestartAlreadyInFlight() {
        assertEquals(
            MicSessionRecoveryPolicy.Action.None,
            MicSessionRecoveryPolicy.action(
                isRecording = true,
                audioRecordStarted = false,
                audioReadRestartInFlight = true,
                micSessionState = MicRecordingMonitor.MicSessionState(present = false, silenced = false)
            )
        )
    }
}
