package ai.etti.clawhark.companion.recorder

import ai.etti.clawhark.companion.recorder.upload.RecorderUploads
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * After a restart: if the phone went down mid-recording, rescue the audio, queue the upload
 * and tell the user. Android does not allow a microphone service to start from boot, so the
 * recording is not resumed here; the notification brings the user back to do it with one tap.
 */
class RecorderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val app = context.applicationContext
        val interrupted = runCatching { SessionRecovery.run(app) }.getOrDefault(false)
        if (interrupted) {
            RecorderNotifications(app).apply {
                ensureChannels()
                alert(StopReason.Interrupted)
            }
        } else if (RecorderStore(app).files.pending().isNotEmpty()) {
            RecorderUploads.kick(app)
        }
    }
}
