package ai.etti.clawhark

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.withTimeoutOrNull

/** Upload lifetime is independent of microphone lifetime, including when recording is disabled. */
class ManualRecordingUploadWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {
    companion object {
        private val captureClock = RecordingCaptureClock()

        fun nextCaptureStartMs(nowMs: Long): Long = captureClock.startCapture(nowMs)

        private const val WORK_NAME = "manual-recording-upload"
        private const val THROUGH = "through"
        private const val REQUEST_ID = "request_id"
        private const val PREFS = "manual_recording_upload"
        private const val CHANNEL = "manual_recording_upload"
        private const val NOTIFICATION_ID = 4

        fun enqueue(context: Context, atMs: Long = System.currentTimeMillis()) {
            val requestedAtMs = captureClock.request(atMs)
            val through = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss_SSS", Locale.US).format(Date(requestedAtMs))
            val request = OneTimeWorkRequestBuilder<ManualRecordingUploadWorker>()
                .setInputData(workDataOf(THROUGH to through, REQUEST_ID to requestedAtMs))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putLong(REQUEST_ID, requestedAtMs)
                .putString("status", "Queued · waiting for network / upload slot")
                .apply()
            // A fresh tap must neither cancel a transfer nor wait behind an older retry backoff.
            // The recorder serializes all workers; verified files disappear from later requests.
            WorkManager.getInstance(context).enqueueUniqueWork(
                "$WORK_NAME-$requestedAtMs", ExistingWorkPolicy.KEEP, request
            )
        }

        fun summary(context: Context): String? =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("status", null)
    }

    private var lastStatus: String? = null

    private fun status(message: String) {
        if (message == lastStatus) return
        lastStatus = message
        val prefs = applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getLong(REQUEST_ID, 0L) == inputData.getLong(REQUEST_ID, -1L)) {
            prefs.edit().putString("status", message).apply()
        }
        AppLog.i("ManualUpload", message)
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Recording uploads", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(applicationContext, NOTIFICATION_ID,
            Intent(applicationContext, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(applicationContext, CHANNEL)
            .setContentTitle("ClawHark · Upload now")
            .setContentText("Saving recordings to Drive")
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        return ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    override suspend fun doWork(): Result {
        val through = inputData.getString(THROUGH) ?: return Result.failure()
        AppLog.init(applicationContext)
        val ready = CompletableDeferred<RecordingService>()
        val job = currentCoroutineContext().job
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                val service = (binder as? RecordingService.LocalBinder)?.getService()
                if (service == null) ready.completeExceptionally(IllegalStateException("Recorder binding failed"))
                else ready.complete(service)
            }
            override fun onServiceDisconnected(name: ComponentName?) {
                job.cancel(CancellationException("Recorder service disconnected; recordings retained"))
            }
            override fun onNullBinding(name: ComponentName?) {
                ready.completeExceptionally(IllegalStateException("Recorder returned no binding"))
            }
        }
        var bound = false
        try {
            setForeground(getForegroundInfo())
            status("Uploading · preparing recordings")
            bound = applicationContext.bindService(Intent(applicationContext, RecordingService::class.java),
                connection, Context.BIND_AUTO_CREATE)
            check(bound) { "Could not bind recording storage" }
            val service = withTimeoutOrNull(30_000) { ready.await() }
                ?: throw IllegalStateException("Recorder binding timed out")
            val complete = service.uploadManualRecordings(through) { status(it) }
            status(if (complete) "Complete · recordings verified in Drive" else "Retrying · audio kept on watch")
            return if (complete) Result.success() else Result.retry()
        } catch (e: CancellationException) {
            status("Queued for retry · audio kept on watch")
            throw e
        } catch (e: Exception) {
            AppLog.e("ManualUpload", "Upload deferred; durable work will retry", e)
            status("Retrying · ${e.javaClass.simpleName} · audio kept on watch")
            return Result.retry()
        } finally {
            if (bound) applicationContext.unbindService(connection)
        }
    }
}
