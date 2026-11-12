package ai.etti.clawhark.companion.recorder.upload

import ai.etti.clawhark.companion.PhoneLog
import ai.etti.clawhark.companion.data.DriveAuth
import ai.etti.clawhark.companion.recorder.RecorderRuntime
import ai.etti.clawhark.companion.recorder.RecorderStore
import ai.etti.clawhark.companion.recorder.UploadStatus
import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Empties the outbox into Drive. One drain at a time per process, whoever asks: the running
 * recorder service (which is never deferred by Doze or Battery Saver, so low-battery and
 * pocket uploads actually happen) or the WorkManager job that takes over once the service is
 * gone, the process died, or the phone restarted.
 */
object UploadDrain {
    data class Outcome(val uploaded: Int, val remaining: Int, val block: UploadBlock?)

    private val mutex = Mutex()

    suspend fun run(context: Context): Outcome = mutex.withLock {
        withContext(Dispatchers.IO) {
            val store = RecorderStore(context)
            store.files.recoverOrphans()
            var pending = store.files.pending()
            publish(store, uploading = null, block = RecorderRuntime.uploads.value.block)
            if (pending.isEmpty()) {
                publish(store, uploading = null, block = null)
                return@withContext Outcome(0, 0, null)
            }

            val uploader = DriveChunkUploader(DriveAuth(context))
            val token = when (val result = uploader.token()) {
                is DriveChunkUploader.Result.Ok -> result.value
                is DriveChunkUploader.Result.Blocked -> return@withContext blocked(store, 0, result.block)
            }
            var folder = when (val result = uploader.resolveFolder(token)) {
                is DriveChunkUploader.Result.Ok -> result.value
                is DriveChunkUploader.Result.Blocked -> return@withContext blocked(store, 0, result.block)
            }

            var uploaded = 0
            var lastBlock: UploadBlock? = null
            var folderRetried = false
            var index = 0
            while (index < pending.size) {
                ensureActive()
                val file = pending[index]
                if (!file.exists()) {
                    index += 1
                    continue
                }
                publish(store, uploading = file.name, block = null)
                when (val result = uploader.upload(token, folder, file, store.files.metaFor(file))) {
                    is DriveChunkUploader.Result.Ok -> {
                        PhoneLog.i("Upload", "uploaded and verified ${file.name}")
                        // Verified in Drive (size and MD5). Only now may the local copy go.
                        store.files.deleteUploaded(file)
                        store.recordUploaded()
                        uploaded += 1
                        index += 1
                    }
                    is DriveChunkUploader.Result.Blocked -> {
                        PhoneLog.w("Upload", "upload of ${file.name} blocked: ${result.block} http=${result.httpCode}")
                        when {
                        // The folder was deleted or trashed under us: find or make it again, once.
                        result.httpCode == 404 && !folderRetried -> {
                            folderRetried = true
                            when (val again = uploader.resolveFolder(token)) {
                                is DriveChunkUploader.Result.Ok -> folder = again.value
                                is DriveChunkUploader.Result.Blocked -> {
                                    lastBlock = again.block
                                    index = pending.size
                                }
                            }
                        }
                        // One file Drive will not take must not hold up the ones behind it.
                        result.block == UploadBlock.Rejected -> {
                            lastBlock = result.block
                            index += 1
                        }
                        else -> {
                            lastBlock = result.block
                            index = pending.size
                        }
                    }
                    }
                }
            }
            pending = store.files.pending()
            PhoneLog.i("Upload", "drain finished: uploaded=$uploaded remaining=${pending.size} block=$lastBlock")
            publish(store, uploading = null, block = if (pending.isEmpty()) null else lastBlock)
            Outcome(uploaded, pending.size, if (pending.isEmpty()) null else lastBlock)
        }
    }

    /** Refresh the on-screen backlog without touching the network. */
    fun refreshStatus(context: Context) {
        val store = RecorderStore(context)
        val current = RecorderRuntime.uploads.value
        publish(store, current.uploadingName, current.block)
    }

    private fun blocked(store: RecorderStore, uploaded: Int, block: UploadBlock): Outcome {
        PhoneLog.w("Upload", "drain blocked before uploading: $block (pending=${store.files.pending().size})")
        publish(store, uploading = null, block = block)
        return Outcome(uploaded, store.files.pending().size, block)
    }

    private fun publish(store: RecorderStore, uploading: String?, block: UploadBlock?) {
        val pending = store.files.pending()
        RecorderRuntime.uploads.value = UploadStatus(
            pendingCount = pending.size,
            pendingBytes = pending.sumOf { it.length() },
            uploadingName = uploading,
            block = if (pending.isEmpty()) null else block,
            lastUploadedAtMs = store.lastUploadedAtMs,
            uploadedTotal = store.uploadedTotal
        )
    }
}

/** Deferred half of the upload path. Persisted by WorkManager across process death and reboot. */
class UploadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val outcome = runCatching { UploadDrain.run(applicationContext) }.getOrElse { return Result.retry() }
        // Anything still waiting (offline, Drive not connected yet, quota) is retried with
        // WorkManager's exponential backoff, which tops out at five hours between tries.
        return if (outcome.remaining == 0) Result.success() else Result.retry()
    }
}

object RecorderUploads {
    private const val WORK_NAME = "clawhark-phone-recorder-upload"

    /**
     * Ask for the outbox to be uploaded when the network allows. Safe to call often and from
     * anywhere (after a chunk closes, when Drive gets linked, when the screen opens).
     * Deliberately no battery or charging constraint: an emergency recording should reach
     * Drive before the phone dies, not after it is plugged in.
     */
    fun kick(context: Context) {
        val request = OneTimeWorkRequestBuilder<UploadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        runCatching {
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request)
        }
    }
}
