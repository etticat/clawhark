package ai.etti.clawhark.companion.face

import ai.etti.clawhark.companion.data.CompanionPrefs
import ai.etti.clawhark.companion.data.DriveAuth
import android.content.Context
import android.content.Intent
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * Safety net under [FaceWatchService]: a check every 15 minutes (the shortest Android
 * allows for background work) that still runs if the service was stopped or refused.
 */
class FaceWatchWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        if (!DriveAuth(applicationContext).isLinked) return Result.success()
        FaceChecker(applicationContext).checkOnce()
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "clawhark-face-watch"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<FaceWatchWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}

/** Restart the watcher after the phone reboots. */
class FaceWatchBootReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED && CompanionPrefs(context).fastFaceUpdates) {
            FaceWatchService.sync(context)
        }
    }
}
