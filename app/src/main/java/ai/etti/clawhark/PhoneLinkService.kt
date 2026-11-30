package ai.etti.clawhark

import ai.etti.clawhark.link.WatchLink
import ai.etti.clawhark.link.WatchReply
import ai.etti.clawhark.link.WatchRequest
import ai.etti.clawhark.link.WatchSnapshot
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.WearableListenerService

/**
 * Answers the optional phone companion over the Wear Data Layer.
 *
 * Request-driven only: nothing is pushed or polled from the watch, so the 16-hour
 * battery profile is unaffected when the companion is closed or not installed.
 * The Data Layer only delivers requests from the same package signed with the same key.
 */
class PhoneLinkService : WearableListenerService() {

    override fun onRequest(nodeId: String, path: String, request: ByteArray): Task<ByteArray>? {
        if (path != WatchLink.RPC_PATH) return null
        // This service can be the first code to run in a fresh process; without init the
        // lines below would reach logcat only and be gone by the time anyone investigates.
        AppLog.init(this)
        AuthManager.init(this)
        // Operation name only: a link_drive request carries a token and is never printed.
        AppLog.i(TAG, "Phone request from node $nodeId: ${WatchRequest.decode(request)?.let { it::class.simpleName } ?: "undecodable"} (${request.size} bytes)")
        val reply = try {
            PhoneLinkHandler(AndroidEffects(applicationContext)).handle(request)
        } catch (e: Exception) {
            AppLog.e(TAG, "Phone link request failed", e)
            ai.etti.clawhark.link.WatchReply(ok = false, note = "watch_error").encode()
        }
        return Tasks.forResult(reply)
    }

    private class AndroidEffects(private val context: Context) : PhoneLinkHandler.Effects {

        override fun snapshot(): WatchSnapshot {
            val status = runCatching { ClawHarkStatusReader.read(context.filesDir) }.getOrNull()
            val recorderEnabled = RecorderSettings.isRecorderEnabled(context)
            return WatchSnapshot(
                appVersionName = runCatching {
                    context.packageManager.getPackageInfo(context.packageName, 0).versionName
                }.getOrNull().orEmpty(),
                recorderEnabled = recorderEnabled,
                // The status file can outlive a disabled recorder; never claim capture then.
                recording = recorderEnabled && status?.recording == true,
                recordingStartedMs = status?.micFields?.recordingStartedMs ?: 0L,
                pendingChunks = ClawHarkStatusReader.countPendingChunks(context.filesDir),
                lastUploadCompletedMs = status?.uploadFields?.micLastUploadCompletedMs ?: 0L,
                driveLinked = AuthManager.isAuthenticated(),
                driveAccountEmail = status?.uploadFields?.driveAccountEmail
                    ?.takeIf { AuthManager.isAuthenticated() },
                healthMonitoringEnabled = RecorderSettings.isHealthMonitoringEnabled(context),
                uploadWifiOnly = RecorderSettings.isUploadWifiOnly(context),
                diagnosticsUploadEnabled = RecorderSettings.isDiagnosticsUploadEnabled(context),
                phoneRelayEnabled = RecorderSettings.isPhoneRelayEnabled(context),
                disclosureAccepted = isSetUp(),
                batteryLevel = status?.batteryFields?.batteryLevel,
                batteryCharging = status?.batteryFields?.batteryCharging ?: false,
                watchfaceInstalled = runCatching {
                    context.packageManager.getPackageInfo(WATCHFACE_PACKAGE, 0)
                }.isSuccess,
                statusTimestampMs = status?.timestampMs ?: 0L,
                pauseWhenNotWorn = RecorderSettings.pausesWhenNotWorn(context),
                capturePauseReason = status?.capturePauseReason
            )
        }

        /**
         * "The user has finished setup on the watch." The disclosure dialog only appears when
         * a permission is missing, so a watch whose microphone permission was already granted
         * (earlier build, adb) never records an acceptance. A granted mic permission is the
         * ground truth; the flag alone would report a working watch as needing attention.
         */
        private fun isSetUp(): Boolean =
            RecorderSettings.isDisclosureAccepted(context) ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED

        override fun isRecorderEnabled() = RecorderSettings.isRecorderEnabled(context)

        override fun enableRecorder(): Boolean {
            // Mirrors SettingsActivity. The mic disclosure is only ever accepted on the watch.
            if (!isSetUp()) return false
            AppLog.w(TAG, "Phone companion enabled always-on recorder")
            RecorderSettings.setRecorderEnabled(context, true)
            RecorderRecoveryState.clear(context, "phone-enabled")
            return runCatching {
                ContextCompat.startForegroundService(
                    context,
                    serviceIntent(RecordingService.ACTION_ENSURE_RECORDING)
                        .putExtra(RecordingService.EXTRA_REASON, "phone-enable")
                )
            }.onFailure { AppLog.w(TAG, "Mic start from phone request refused: ${it.message}") }.isSuccess
        }

        override fun disableRecorder() {
            AppLog.w(TAG, "Phone companion disabled recorder")
            RecorderSettings.setRecorderEnabled(context, false)
            runCatching { context.startService(serviceIntent(RecordingService.ACTION_DISABLE_FROM_SETTINGS)) }
                .onFailure { AppLog.w(TAG, "Recorder disable intent refused: ${it.message}") }
        }

        override fun setHealthMonitoring(enabled: Boolean) {
            if (RecorderSettings.isHealthMonitoringEnabled(context) == enabled) return
            AppLog.w(TAG, "Phone companion turned health monitoring ${if (enabled) "on" else "off"}")
            RecorderSettings.setHealthMonitoringEnabled(context, enabled)
            // A disabled recorder runs no sensors; it reads the setting when it next starts.
            if (RecorderSettings.isRecorderEnabled(context)) {
                runCatching { context.startService(serviceIntent(RecordingService.ACTION_APPLY_HEALTH_SETTING)) }
                    .onFailure { AppLog.w(TAG, "Health setting intent refused: ${it.message}") }
            }
        }

        override fun setUploadWifiOnly(wifiOnly: Boolean) {
            RecorderSettings.setUploadWifiOnly(context, wifiOnly)
        }

        override fun setDiagnosticsUpload(enabled: Boolean) {
            AppLog.w(TAG, "Phone companion turned health/diagnostics upload ${if (enabled) "on" else "off"}")
            RecorderSettings.setDiagnosticsUploadEnabled(context, enabled)
        }

        override fun setPhoneRelay(enabled: Boolean) {
            AppLog.w(TAG, "Phone companion turned the recording relay ${if (enabled) "on" else "off"}")
            RecorderSettings.setPhoneRelayEnabled(context, enabled)
        }

        override fun setPauseWhenNotWorn(enabled: Boolean) {
            RecorderSettings.setPauseWhenNotWorn(context, enabled)
        }

        override fun adoptDriveToken(refreshToken: String, clientId: String?, clientSecret: String?) {
            AuthManager.adoptRefreshToken(refreshToken, clientId, clientSecret)
            // Best effort: flush any backlog through the new link right away.
            uploadNow()
        }

        override fun unlinkDrive() {
            AppLog.i(TAG, "Phone companion disconnected Drive")
            AuthManager.clearAuth()
        }

        override fun uploadNow(): Boolean = runCatching {
            if (!RecorderSettings.isRecorderEnabled(context)) {
                // Never wake the mic service for a disabled recorder; drain what is on disk.
                ManualRecordingUploadWorker.enqueue(context)
                return@runCatching
            }
            context.startService(
                serviceIntent(RecordingService.ACTION_FORCE_UPLOAD)
                    .putExtra(RecordingService.EXTRA_REASON, "phone-upload-now")
                    .putExtra(RecordingService.EXTRA_REFRESH_AGENT_FACE, true)
            )
        }.isSuccess

        override fun refreshAgentFace(): Boolean = runCatching {
            context.startService(serviceIntent(RecordingService.ACTION_REFRESH_AGENT_FACE))
        }.isSuccess

        override fun driveCredentials(): WatchReply.DriveCredentials? {
            val (token, clientId, clientSecret) = AuthManager.exportForPhone() ?: return null
            AppLog.i(TAG, "Shared the watch's Drive link with the phone companion")
            return WatchReply.DriveCredentials(token, clientId, clientSecret)
        }

        private fun serviceIntent(action: String) =
            Intent(context, RecordingService::class.java).setAction(action)
    }

    private companion object {
        const val TAG = "PhoneLink"
        const val WATCHFACE_PACKAGE = "ai.etti.clawhark.face"
    }
}
