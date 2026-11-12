package ai.etti.clawhark.companion.recorder

import ai.etti.clawhark.companion.R
import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * The recorder's two notifications: the ongoing one that belongs to the foreground service
 * (state plus a Stop button) and one-off alerts for stops the user did not ask for.
 * If the user has denied notifications the service still runs; Android keeps showing its
 * own microphone indicator, and the screen says the Stop button is missing.
 */
internal class RecorderNotifications(private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)

    fun ensureChannels() {
        val system = context.getSystemService(NotificationManager::class.java) ?: return
        system.createNotificationChannel(
            NotificationChannel(CHANNEL_STATUS, "Phone recorder", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while this phone is recording"
                setShowBadge(false)
            }
        )
        system.createNotificationChannel(
            NotificationChannel(CHANNEL_PAUSED, "Recording paused", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Shown the whole time recording is paused, for example during a phone call"
                setShowBadge(true)
            }
        )
        system.createNotificationChannel(
            NotificationChannel(CHANNEL_ALERTS, "Recorder alerts", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "When a recording stops or is interrupted"
            }
        )
    }

    fun ongoing(snapshot: RecorderSnapshot, battery: BatteryReading): Notification {
        val copy = RecorderPresenter.notification(snapshot, battery)
        val stop = PendingIntent.getService(
            context, 1,
            Intent(context, RecorderService::class.java).setAction(RecorderService.ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val paused = snapshot.phase == Phase.Silenced
        return NotificationCompat.Builder(context, CHANNEL_STATUS)
            .setSmallIcon(if (paused) R.drawable.ic_recorder_paused else R.drawable.ic_recorder_mic)
            .setContentTitle(copy.title)
            .setContentText(copy.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(copy.text))
            .setColor(BRAND_RED)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openRecorder(resume = false, requestCode = 2))
            .setShowWhen(copy.chronometer)
            .setUsesChronometer(copy.chronometer)
            .setWhen(if (snapshot.startedAtMs > 0) snapshot.startedAtMs else System.currentTimeMillis())
            .addAction(0, "Stop and upload", stop)
            .build()
    }

    @SuppressLint("MissingPermission") // canPost() checks POST_NOTIFICATIONS
    fun updateOngoing(snapshot: RecorderSnapshot, battery: BatteryReading) {
        if (!canPost()) return
        runCatching { manager.notify(ID_ONGOING, ongoing(snapshot, battery)) }
        updatePaused(snapshot)
    }

    /**
     * A second, high-priority notification for exactly as long as capture is paused. It
     * cannot be swiped away, pops up once when the pause begins (also over the call screen),
     * and disappears the moment recording is really running again.
     */
    @SuppressLint("MissingPermission") // only reached from updateOngoing after canPost()
    private fun updatePaused(snapshot: RecorderSnapshot) {
        val copy = RecorderPresenter.pausedNotice(snapshot)
        if (copy == null) {
            clearPaused()
            return
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_PAUSED)
            .setSmallIcon(R.drawable.ic_recorder_paused)
            .setContentTitle(copy.title)
            .setContentText(copy.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(copy.text))
            .setColor(PAUSED_AMBER)
            .setColorized(true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setShowWhen(true)
            .setUsesChronometer(true)
            // Counts up from the moment the gap began: "paused for 3:12".
            .setWhen(if (snapshot.gapSinceMs > 0) snapshot.gapSinceMs else System.currentTimeMillis())
            .setContentIntent(openRecorder(resume = false, requestCode = 4))
            .build()
        runCatching { manager.notify(ID_PAUSED, notification) }
    }

    fun clearPaused() {
        runCatching { manager.cancel(ID_PAUSED) }
    }

    /** Recording has ended; the service lingers briefly to get the last chunks to Drive. */
    @SuppressLint("MissingPermission") // canPost() checks POST_NOTIFICATIONS
    fun updateFinishing(waiting: Int) {
        if (!canPost()) return
        val text = if (waiting == 1) "Sending the last recording to Drive." else "Sending $waiting recordings to Drive."
        val notification = NotificationCompat.Builder(context, CHANNEL_STATUS)
            .setSmallIcon(R.drawable.ic_recorder_mic)
            .setContentTitle("Recording stopped")
            .setContentText(text)
            .setColor(BRAND_RED)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(0, 0, true)
            .setContentIntent(openRecorder(resume = false, requestCode = 2))
            .build()
        runCatching { manager.notify(ID_ONGOING, notification) }
    }

    /** Tell the user about a stop they did not ask for. Tapping opens the recorder, visibly. */
    @SuppressLint("MissingPermission") // canPost() checks POST_NOTIFICATIONS
    fun alert(reason: StopReason) {
        val copy = RecorderPresenter.stopAlert(reason) ?: return
        if (!canPost()) return
        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_recorder_mic)
            .setContentTitle(copy.title)
            .setContentText(copy.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(copy.text))
            .setColor(BRAND_RED)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setContentIntent(openRecorder(resume = reason == StopReason.Interrupted, requestCode = 3))
            .build()
        runCatching { manager.notify(ID_ALERT, notification) }
    }

    fun clearAlert() {
        runCatching { manager.cancel(ID_ALERT) }
    }

    private fun canPost(): Boolean =
        manager.areNotificationsEnabled() && (
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
            )

    private fun openRecorder(resume: Boolean, requestCode: Int): PendingIntent = PendingIntent.getActivity(
        context, requestCode,
        Intent(context, RecorderActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(RecorderActivity.EXTRA_RESUME, resume),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    companion object {
        const val ID_ONGOING = 4201
        const val ID_ALERT = 4202
        const val ID_PAUSED = 4203
        private const val CHANNEL_STATUS = "phone_recorder_status"
        private const val CHANNEL_ALERTS = "phone_recorder_alerts"
        private const val CHANNEL_PAUSED = "phone_recorder_paused"
        private const val BRAND_RED = 0xFFCC3333.toInt()
        private const val PAUSED_AMBER = 0xFFB26A00.toInt()
    }
}
