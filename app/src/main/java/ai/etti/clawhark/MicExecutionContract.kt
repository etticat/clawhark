package ai.etti.clawhark

enum class MicContractState {
    Capturing,
    CapturingUnobservable,
    RecorderDisabled,
    RecorderStopped,
    AudioRestarting,
    Rearming,
    SilencedBySystem,
    InactiveAudioRecord,
    MissingHardwareSession
}

enum class MicRecoveryAction {
    None,
    EnableRecorder,
    StartForegroundService,
    WaitForRestart,
    WaitForRearm,
    RequestVisibleUserRearm,
    RestartAudioRecord
}

data class MicContractDecision(
    val state: MicContractState,
    val action: MicRecoveryAction,
    val blocksAgent: Boolean,
    val capturing: Boolean,
    val reason: String,
    val evidence: List<String>
)

object MicExecutionContract {
    fun evaluate(status: ClawHarkStatus): MicContractDecision {
        if (!status.recorderEnabled) {
            return decision(
                state = MicContractState.RecorderDisabled,
                action = MicRecoveryAction.EnableRecorder,
                blocksAgent = true,
                capturing = false,
                reason = "recorder_disabled",
                evidence = listOf("recorder_enabled=false")
            )
        }

        if (status.micSilencedBySystem) {
            return decision(
                state = MicContractState.SilencedBySystem,
                action = MicRecoveryAction.RequestVisibleUserRearm,
                blocksAgent = true,
                capturing = false,
                reason = "mic_silenced_by_system",
                evidence = micEvidence(status)
            )
        }

        if (status.audioReadRestartInFlight) {
            return decision(
                state = MicContractState.AudioRestarting,
                action = MicRecoveryAction.WaitForRestart,
                blocksAgent = true,
                capturing = false,
                reason = "audio_read_restart_in_flight",
                evidence = micEvidence(status)
            )
        }

        if (status.micRearmInFlight) {
            return decision(
                state = MicContractState.Rearming,
                action = MicRecoveryAction.WaitForRearm,
                blocksAgent = true,
                capturing = false,
                reason = "mic_rearm_in_flight",
                evidence = micEvidence(status)
            )
        }

        if (!status.recorderServiceRecording) {
            return decision(
                state = MicContractState.RecorderStopped,
                action = MicRecoveryAction.StartForegroundService,
                blocksAgent = true,
                capturing = false,
                reason = "recorder_service_not_recording",
                evidence = micEvidence(status)
            )
        }

        if (!status.audioRecordActive) {
            return decision(
                state = MicContractState.InactiveAudioRecord,
                action = MicRecoveryAction.RestartAudioRecord,
                blocksAgent = true,
                capturing = false,
                reason = "audio_record_inactive",
                evidence = micEvidence(status)
            )
        }

        val observableSession = status.micHardwareActive ||
            status.micSessionActive ||
            status.micSessionPresent
        if (!observableSession && status.micSessionObservable) {
            return decision(
                state = MicContractState.MissingHardwareSession,
                action = MicRecoveryAction.RequestVisibleUserRearm,
                blocksAgent = true,
                capturing = false,
                reason = "mic_session_missing",
                evidence = micEvidence(status)
            )
        }

        if (!observableSession) {
            return decision(
                state = MicContractState.CapturingUnobservable,
                action = MicRecoveryAction.None,
                blocksAgent = false,
                capturing = true,
                reason = "audio_record_active_but_session_unobservable",
                evidence = micEvidence(status)
            )
        }

        return decision(
            state = MicContractState.Capturing,
            action = MicRecoveryAction.None,
            blocksAgent = false,
            capturing = true,
            reason = "unsilenced_mic_capture_confirmed",
            evidence = micEvidence(status)
        )
    }

    private fun decision(
        state: MicContractState,
        action: MicRecoveryAction,
        blocksAgent: Boolean,
        capturing: Boolean,
        reason: String,
        evidence: List<String>
    ): MicContractDecision =
        MicContractDecision(
            state = state,
            action = action,
            blocksAgent = blocksAgent,
            capturing = capturing,
            reason = reason,
            evidence = evidence
        )

    private fun micEvidence(status: ClawHarkStatus): List<String> = buildList {
        add("recorder_service_recording=${status.recorderServiceRecording}")
        add("audio_record_active=${status.audioRecordActive}")
        add("audio_record_state=${status.audioRecordRecordingState}")
        add("mic_hardware_active=${status.micHardwareActive}")
        add("mic_session_present=${status.micSessionPresent}")
        add("mic_session_active=${status.micSessionActive}")
        add("mic_silenced=${status.micSilencedBySystem}")
    }
}

