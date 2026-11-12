package ai.etti.clawhark

import android.app.AlarmManager
import android.app.ActivityManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import org.json.JSONObject
import java.io.File

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        AppLog.init(context)
        val action = intent?.action ?: "unknown"
        if (!RecorderSettings.isRecorderEnabled(context)) {
            RecorderRecoveryState.clear(context, "recorder-disabled")
            AppLog.i(TAG, "Received $action; recorder disabled, not starting service")
            writeReceiverBridgeStatus(context, "recorder-disabled", action)
            requestComplicationRefresh(context)
            return
        }
        if (action == ACTION_WATCHDOG_RESTART) {
            scheduleNextWatchdog(context)
            val serviceRunning = isRecordingServiceRunning(context)
            if (serviceRunning && RecorderRecoveryState.isBridgeHealthy(context)) {
                RecorderRecoveryState.clear(context, "watchdog-healthy")
                AppLog.d(TAG, "Watchdog found a fresh healthy microphone heartbeat; no restart needed")
                return
            }
            if (!serviceRunning) {
                AppLog.w(TAG, "Watchdog found no live RecordingService; ignoring stale bridge heartbeat")
            }
            val recovery = RecorderRecoveryState.snapshot(context)
            if (recovery.pending) {
                AppLog.w(TAG, "Watchdog retrying recorder while visible microphone rearm remains pending")
            }
        } else if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            RecorderRecoveryState.repostPendingNotificationAfterBoot(context)
        }
        AppLog.i(TAG, "Received $action; starting RecordingService")

        val serviceIntent = Intent(context, RecordingService::class.java).apply {
            this.action = RecordingService.ACTION_ENSURE_RECORDING
            putExtra(RecordingService.EXTRA_REASON, "boot-receiver:$action")
            putExtra(RecordingService.EXTRA_REFRESH_AGENT_FACE, action != ACTION_WATCHDOG_RESTART)
        }
        try {
            ContextCompat.startForegroundService(context, serviceIntent)
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed to start RecordingService from $action", e)
            RecorderRecoveryState.markPending(context, "receiver-start-denied:$action", e)
            scheduleNextWatchdog(context)
            writeReceiverBridgeStatus(context, "receiver-start-failed", action, e)
            requestComplicationRefresh(context)
        }
    }

    @Suppress("DEPRECATION")
    private fun isRecordingServiceRunning(context: Context): Boolean {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val expected = ComponentName(context, RecordingService::class.java)
        return activityManager.getRunningServices(Int.MAX_VALUE).any { running ->
            running.service == expected && running.foreground
        }
    }

    private fun scheduleNextWatchdog(context: Context) {
        runCatching {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                1001,
                Intent(context, BootReceiver::class.java).apply { action = ACTION_WATCHDOG_RESTART },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                System.currentTimeMillis() + RecorderBatteryLifePolicy.WATCHDOG_HEALTHY_RESTART_INTERVAL_MS,
                pendingIntent
            )
        }.onFailure { AppLog.e(TAG, "Failed to schedule next watchdog check", it) }
    }

    private fun writeReceiverBridgeStatus(
        context: Context,
        event: String,
        action: String,
        throwable: Throwable? = null
    ) {
        try {
            val statusDir = File(context.filesDir, "status").apply { mkdirs() }
            val now = System.currentTimeMillis()
            val recorderEnabled = RecorderSettings.isRecorderEnabled(context)
            val status = JSONObject().apply {
                put("event", event)
                put("timestamp_ms", now)
                put("recorder_enabled", recorderEnabled)
                put("recording", false)
                put("recorder_service_recording", false)
                put("audio_record_active", false)
                put("mic_hardware_active", false)
                put("mic_session_present", false)
                put("mic_session_active", false)
                put("mic_session_observable", false)
                put("mic_silenced_by_system", false)
                put("boot_receiver_action", action)
                put(
                    "last_unexpected_status",
                    throwable?.message ?: throwable?.javaClass?.simpleName ?: "Recorder disabled by user setting"
                )
                throwable?.let { put("boot_receiver_error", it.javaClass.simpleName) }
                put("skill_hint", "Pull with: adb shell 'run-as ai.etti.clawhark cat files/status/clawhark_status.json'")
            }
            File(statusDir, "clawhark_status.json").writeTextAtomically(status.toString(2))
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed to write receiver bridge status", e)
        }
    }

    private fun requestComplicationRefresh(context: Context) {
        try {
            listOf(
                RecordingComplicationService::class.java,
                HeartRateComplicationService::class.java,
                StressComplicationService::class.java
            ).forEach { provider ->
                ComplicationDataSourceUpdateRequester
                    .create(context, ComponentName(context, provider))
                    .requestUpdateAll()
            }
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed to request complication refresh from receiver", e)
        }
    }

    companion object {
        const val ACTION_WATCHDOG_RESTART = "ai.etti.clawhark.WATCHDOG_RESTART"
        private const val TAG = "Boot"
    }
}
