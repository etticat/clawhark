package ai.etti.clawhark

import ai.etti.clawhark.link.WatchReply
import ai.etti.clawhark.link.WatchRequest
import ai.etti.clawhark.link.WatchSnapshot

/**
 * Pure decision logic for phone companion requests. Everything that touches Android
 * goes through [Effects] so the request -> effect mapping is unit-testable.
 */
class PhoneLinkHandler(private val effects: Effects) {

    interface Effects {
        fun snapshot(): WatchSnapshot
        fun isRecorderEnabled(): Boolean
        /** Returns false when the OS refused to start the mic service from the background. */
        fun enableRecorder(): Boolean
        fun disableRecorder()
        fun setHealthMonitoring(enabled: Boolean)
        fun setUploadWifiOnly(wifiOnly: Boolean)
        fun setDiagnosticsUpload(enabled: Boolean)
        fun setPhoneRelay(enabled: Boolean)
        fun setPauseWhenNotWorn(enabled: Boolean)
        fun adoptDriveToken(refreshToken: String, clientId: String?, clientSecret: String?)
        fun unlinkDrive()
        fun uploadNow(): Boolean
        fun refreshAgentFace(): Boolean
        /** The watch's Drive link for the phone to upload with, or null when not linked. */
        fun driveCredentials(): WatchReply.DriveCredentials?
    }

    fun handle(requestBytes: ByteArray?): ByteArray {
        val request = WatchRequest.decode(requestBytes)
            ?: return WatchReply(ok = false, note = WatchReply.NOTE_BAD_REQUEST).encode()
        var ok = true
        var note: String? = null
        var drive: WatchReply.DriveCredentials? = null
        when (request) {
            WatchRequest.GetStatus -> Unit
            is WatchRequest.UpdateSettings -> {
                request.uploadWifiOnly?.let(effects::setUploadWifiOnly)
                request.diagnosticsUploadEnabled?.let(effects::setDiagnosticsUpload)
                request.phoneRelayEnabled?.let(effects::setPhoneRelay)
                request.pauseWhenNotWorn?.let(effects::setPauseWhenNotWorn)
                request.healthMonitoringEnabled?.let(effects::setHealthMonitoring)
                when (request.recorderEnabled) {
                    true -> if (!effects.isRecorderEnabled() && !effects.enableRecorder()) {
                        // The setting is on, but Android only lets a visible app start the mic.
                        note = WatchReply.NOTE_OPEN_WATCH_APP
                    }
                    false -> if (effects.isRecorderEnabled()) effects.disableRecorder()
                    null -> Unit
                }
            }
            is WatchRequest.LinkDrive ->
                effects.adoptDriveToken(request.refreshToken, request.clientId, request.clientSecret)
            WatchRequest.UnlinkDrive -> effects.unlinkDrive()
            WatchRequest.UploadNow -> if (!effects.uploadNow()) {
                ok = false
                note = WatchReply.NOTE_OPEN_WATCH_APP
            }
            WatchRequest.RefreshAgentFace -> if (!effects.refreshAgentFace()) {
                ok = false
                note = WatchReply.NOTE_OPEN_WATCH_APP
            }
            WatchRequest.ShareDrive -> {
                drive = effects.driveCredentials()
                ok = drive != null
            }
        }
        return WatchReply(ok = ok, note = note, snapshot = effects.snapshot(), drive = drive).encode()
    }
}
