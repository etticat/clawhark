package ai.etti.clawhark

object MicSessionRecoveryPolicy {
    enum class Action {
        None,
        RestartAudioRecord,
        RequestForegroundRearm
    }

    fun action(
        isRecording: Boolean,
        audioRecordStarted: Boolean,
        audioReadRestartInFlight: Boolean,
        micSessionState: MicRecordingMonitor.MicSessionState
    ): Action {
        if (!isRecording || audioReadRestartInFlight) return Action.None
        if (!audioRecordStarted) return Action.RestartAudioRecord
        if (!micSessionState.observable) return Action.None
        if (micSessionState.silenced || !micSessionState.present) return Action.RequestForegroundRearm
        return Action.None
    }
}
