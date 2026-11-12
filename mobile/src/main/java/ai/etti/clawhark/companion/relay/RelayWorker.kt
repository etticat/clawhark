package ai.etti.clawhark.companion.relay

import ai.etti.clawhark.companion.PhoneLog
import ai.etti.clawhark.companion.data.DriveAuth
import ai.etti.clawhark.companion.recorder.upload.ChunkMeta
import ai.etti.clawhark.companion.recorder.upload.DriveChunkUploader
import ai.etti.clawhark.companion.recorder.upload.UploadBlock
import ai.etti.clawhark.link.RelayLink
import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Does the work the watch no longer has to: compresses raw captures and uploads to Drive.
 * A file is only marked uploaded, which is what lets the watch delete its copy, after
 * Drive has reported the same size and checksum back.
 */
class RelayWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        mutex.withLock {
            val store = RelayStore(applicationContext)
            // Abandoned partial transfers (the watch gave up, or re-encoded under another name).
            store.inbox.listFiles { f -> f.name.endsWith(".part") && System.currentTimeMillis() - f.lastModified() > STALE_PART_MS }
                ?.forEach { it.delete() }
            val pending = store.stored()
            if (pending.isEmpty()) return@withLock Result.success()

            val uploader = DriveChunkUploader(DriveAuth(applicationContext))
            val token = when (val result = uploader.token()) {
                is DriveChunkUploader.Result.Ok -> result.value
                is DriveChunkUploader.Result.Blocked -> {
                    PhoneLog.w(TAG, "${pending.size} relayed file(s) waiting: ${result.block}")
                    // Not linked is not worth retrying on a timer; linking Drive kicks us.
                    return@withLock if (result.block == UploadBlock.NotLinked) Result.success() else Result.retry()
                }
            }
            val folder = when (val result = uploader.resolveFolder(token)) {
                is DriveChunkUploader.Result.Ok -> result.value
                is DriveChunkUploader.Result.Blocked -> return@withLock Result.retry()
            }

            var retry = false
            for (entry in pending) {
                val source = store.fileFor(entry.name)
                if (!source.isFile) continue // statusFor() will report Unknown and the watch resends

                val upload: File
                if (entry.name.endsWith(".wav", ignoreCase = true)) {
                    val compressedName = RelayLink.compressedNameFor(entry.name)
                    if (compressedName == null) {
                        store.put(entry.copy(state = RelayLink.State.Failed, detail = "unrecognised file name"))
                        continue
                    }
                    upload = File(store.inbox, compressedName)
                    val startedAt = System.currentTimeMillis()
                    when (val outcome = WavToM4a.encode(source, upload)) {
                        is WavToM4a.Outcome.Encoded -> PhoneLog.i(
                            TAG,
                            "compressed ${entry.name} ${source.length() / 1024}KB -> ${upload.length() / 1024}KB " +
                                "(${outcome.durationMs / 1000}s of audio) in ${System.currentTimeMillis() - startedAt}ms"
                        )
                        is WavToM4a.Outcome.Failed -> {
                            // The watch keeps the original and can still upload it by itself.
                            PhoneLog.w(TAG, "could not compress ${entry.name}: ${outcome.reason}")
                            store.put(entry.copy(state = RelayLink.State.Failed, detail = outcome.reason.take(120)))
                            source.delete()
                            continue
                        }
                    }
                } else {
                    upload = source
                }

                val meta = ChunkMeta(startCause = "watch_relay")
                when (val result = uploader.upload(token, folder, upload, meta, source = "watch")) {
                    is DriveChunkUploader.Result.Ok -> {
                        store.put(entry.copy(state = RelayLink.State.Uploaded, detail = result.value))
                        store.lastRelayedAtMs = System.currentTimeMillis()
                        store.relayedTotal += 1
                        if (upload != source) upload.delete()
                        source.delete()
                        PhoneLog.i(TAG, "uploaded and verified ${upload.name} for the watch")
                    }
                    is DriveChunkUploader.Result.Blocked -> {
                        PhoneLog.w(TAG, "upload of ${upload.name} blocked: ${result.block} http=${result.httpCode}")
                        if (upload != source) upload.delete()
                        retry = true
                        break
                    }
                }
            }
            if (retry) Result.retry() else Result.success()
        }
    }

    companion object {
        private const val TAG = "WatchRelay"
        private const val WORK_NAME = "clawhark-watch-relay"
        private const val STALE_PART_MS = 24 * 60 * 60_000L
        private val mutex = Mutex()

        /** Safe to call often: from a new arrival, a watch query, or when Drive gets linked. */
        fun kick(context: Context) {
            val request = OneTimeWorkRequestBuilder<RelayWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        }
    }
}
