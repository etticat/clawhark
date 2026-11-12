package ai.etti.clawhark

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import org.json.JSONObject
import java.io.File

internal object RecorderRecoveryState {
    private const val PREFS = "recorder_recovery_state"
    private const val KEY_PENDING = "foreground_rearm_pending"
    private const val KEY_REASON = "foreground_rearm_reason"
    private const val KEY_SINCE_MS = "foreground_rearm_since_ms"
    private const val KEY_NOTIFICATION_POSTED = "foreground_rearm_notification_posted"
    private const val CHANNEL_ID = "clawhark_recovery"
    private const val NOTIFICATION_ID = 2
    private const val HEALTHY_STATUS_MAX_AGE_MS = 10 * 60 * 1000L

    data class Snapshot(
        val pending: Boolean,
        val reason: String?,
        val sinceMs: Long,
        val notificationPosted: Boolean
    )

    fun snapshot(context: Context): Snapshot {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return Snapshot(
            pending = prefs.getBoolean(KEY_PENDING, false),
            reason = prefs.getString(KEY_REASON, null),
            sinceMs = prefs.getLong(KEY_SINCE_MS, 0L),
            notificationPosted = prefs.getBoolean(KEY_NOTIFICATION_POSTED, false)
        )
    }

    fun isBridgeHealthy(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        val statusFile = File(File(context.filesDir, "status"), "clawhark_status.json")
        return runCatching {
            val json = JSONObject(statusFile.readText())
            val timestampMs = json.optLong("timestamp_ms", 0L)
            json.optBoolean("recorder_enabled", true) &&
                json.optBoolean("recording", false) &&
                json.optBoolean("recorder_service_recording", false) &&
                json.optBoolean("audio_record_active", false) &&
                json.optBoolean("mic_hardware_active", false) &&
                !json.optBoolean("mic_silenced_by_system", false) &&
                timestampMs > 0L &&
                nowMs >= timestampMs &&
                nowMs - timestampMs <= HEALTHY_STATUS_MAX_AGE_MS
        }.getOrDefault(false)
    }

    fun markPending(context: Context, reason: String, throwable: Throwable? = null) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val alreadyPending = prefs.getBoolean(KEY_PENDING, false)
        if (alreadyPending) {
            postNotificationOnce(context, prefs.getString(KEY_REASON, null) ?: reason)
            return
        }
        val now = System.currentTimeMillis()
        prefs.edit()
            .putBoolean(KEY_PENDING, true)
            .putString(KEY_REASON, reason)
            .putLong(KEY_SINCE_MS, now)
            .apply()
        AppLog.recordEvidence(
            "foreground_rearm_latched",
            JSONObject()
                .put("reason", reason)
                .put("error", throwable?.javaClass?.simpleName ?: JSONObject.NULL)
                .put("message", throwable?.message ?: JSONObject.NULL)
        )
        postNotificationOnce(context, reason)
    }

    fun clear(context: Context, reason: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val wasPending = prefs.getBoolean(KEY_PENDING, false)
        prefs.edit().clear().apply()
        context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
        if (wasPending) {
            AppLog.recordEvidence("foreground_rearm_cleared", JSONObject().put("reason", reason))
        }
    }

    fun repostPendingNotificationAfterBoot(context: Context) {
        val current = snapshot(context)
        if (!current.pending) return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_NOTIFICATION_POSTED, false)
            .apply()
        postNotificationOnce(context, current.reason ?: "boot-recovery-pending")
    }

    private fun postNotificationOnce(context: Context, reason: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_NOTIFICATION_POSTED, false)) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        runCatching {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Recorder recovery", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Alerts when Android requires a visible action to restore microphone recording"
                    setShowBadge(false)
                }
            )
            val intent = Intent(context, MicRearmActivity::class.java).apply {
                putExtra(RecordingService.EXTRA_REASON, reason)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                NOTIFICATION_ID,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = Notification.Builder(context, CHANNEL_ID)
                .setContentTitle("ClawHark recording paused")
                .setContentText("Tap to restore microphone recording")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .build()
            manager.notify(NOTIFICATION_ID, notification)
            prefs.edit().putBoolean(KEY_NOTIFICATION_POSTED, true).apply()
        }.onFailure { AppLog.e("Recovery", "Failed to post recorder rearm notification", it) }
    }
}
