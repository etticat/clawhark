package ai.etti.clawhark

internal object RecorderKeepAlivePolicy {
    const val HEALTHY_BRIDGE_STALE_MS = RecorderBatteryLifePolicy.STATUS_SNAPSHOT_INTERVAL_MS + 2 * 60 * 1000L

    fun shouldEnsureRecorder(
        status: ClawHarkStatus,
        nowMs: Long,
        currentMicSilencedBySystem: Boolean = false
    ): Boolean {
        if (!status.recorderEnabled) return false
        if (
            currentMicSilencedBySystem ||
            status.micSilencedBySystem ||
            status.micRearmInFlight ||
            status.audioReadRestartInFlight
        ) return true
        if (!status.recording || !status.recorderServiceRecording) return true
        if (!status.audioRecordActive || !status.micHardwareActive) return true

        val ageMs = nowMs - status.timestampMs
        if (status.timestampMs <= 0L) return true
        return ageMs > HEALTHY_BRIDGE_STALE_MS
    }
}
