package ai.etti.clawhark

object MicRearmVisibleRecoveryPolicy {
    fun needsVisibleRearm(status: ClawHarkStatus): Boolean {
        return status.micSilencedBySystem ||
            status.micRearmInFlight ||
            status.audioReadRestartInFlight ||
            !status.recording ||
            !status.audioRecordActive ||
            !status.micHardwareActive ||
            !status.micSessionActive
    }
}
