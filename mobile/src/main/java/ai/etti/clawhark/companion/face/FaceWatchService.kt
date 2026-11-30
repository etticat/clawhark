package ai.etti.clawhark.companion.face

import android.annotation.SuppressLint
import ai.etti.clawhark.companion.BuildConfig
import ai.etti.clawhark.companion.MainActivity
import ai.etti.clawhark.companion.PhoneLog
import ai.etti.clawhark.companion.R
import ai.etti.clawhark.companion.data.CompanionPrefs
import ai.etti.clawhark.companion.data.DriveAuth
import ai.etti.clawhark.companion.data.Http
import ai.etti.clawhark.companion.data.WatchClient
import ai.etti.clawhark.companion.data.WatchPresence
import ai.etti.clawhark.companion.recorder.upload.DriveChunkUploader
import ai.etti.clawhark.link.WatchRequest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/**
 * Keeps the watch face current without the watch polling: checks Drive for a new
 * `agent_face.json` every minute and tells the watch to fetch it when one appears.
 * Runs as a connected-device foreground service because it exists to keep a paired
 * wearable in sync; the notification is silent and can be hidden by the user.
 */
class FaceWatchService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var started = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!BuildConfig.FACE_WATCH_SERVICE || !CompanionPrefs(this).fastFaceUpdates) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!enterForeground()) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!started) {
            started = true
            PhoneLog.i(TAG, "watching Drive for watch face updates every ${FaceWatch.CHECK_INTERVAL_MS / 1000}s")
            scope.launch { loop() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun loop() {
        val prefs = CompanionPrefs(applicationContext)
        val checker = FaceChecker(applicationContext)
        var failures = 0
        while (scope.isActive && prefs.fastFaceUpdates) {
            failures = when (checker.checkOnce()) {
                FaceChecker.Result.Failed -> failures + 1
                else -> 0
            }
            delay(FaceWatch.nextDelayMs(failures))
        }
        stopSelf()
    }

    // Declared connectedDevice in the debug manifest; release builds remove the service and never start it (BuildConfig.FACE_WATCH_SERVICE).
    @SuppressLint("ForegroundServiceType")
    private fun enterForeground(): Boolean = try {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Watch face updates", NotificationManager.IMPORTANCE_MIN).apply {
                description = "Shown while ClawHark keeps your watch face up to date"
                setShowBadge(false)
            }
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_recorder_mic)
            .setContentTitle("Keeping your watch face up to date")
            .setContentText("Checks your Drive every minute so the watch doesn't have to.")
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setContentIntent(open)
            .build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
        true
    } catch (e: Exception) {
        // Android refused a background start. The 15-minute worker still covers us.
        PhoneLog.w(TAG, "could not start in the foreground: ${e.javaClass.simpleName}")
        false
    }

    companion object {
        private const val TAG = "FaceWatch"
        private const val CHANNEL = "watch_face_updates"
        private const val NOTIFICATION_ID = 4301

        /** Start (or stop) according to the setting. Safe to call from anywhere, any time. */
        fun sync(context: Context) {
            val app = context.applicationContext
            val intent = Intent(app, FaceWatchService::class.java)
            if (BuildConfig.FACE_WATCH_SERVICE && CompanionPrefs(app).fastFaceUpdates && DriveAuth(app).isLinked) {
                runCatching { ContextCompat.startForegroundService(app, intent) }
                    .onFailure { PhoneLog.w(TAG, "start refused: ${it.javaClass.simpleName}") }
            } else {
                app.stopService(intent)
            }
            FaceWatchWorker.schedule(app)
        }
    }
}

/** One check: ask Drive about the face file and nudge the watch if it is new. */
class FaceChecker(private val context: Context) {
    enum class Result { Unchanged, Nudged, WatchUnreachable, Failed }

    private companion object {
        val checkMutex = kotlinx.coroutines.sync.Mutex()
    }

    private val auth = DriveAuth(context)
    private val prefs = CompanionPrefs(context)
    private val watch = WatchClient(context)
    private var folderId: String? = null

    /** The minute-by-minute service and the 15-minute worker must never nudge for the same change twice. */
    suspend fun checkOnce(): Result = checkMutex.withLock { checkLocked() }

    private suspend fun checkLocked(): Result {
        val token = auth.accessToken() ?: return Result.Failed
        val folder = folderId ?: when (val result = DriveChunkUploader(auth).resolveFolder(token)) {
            is DriveChunkUploader.Result.Ok -> result.value.also { folderId = it }
            is DriveChunkUploader.Result.Blocked -> return Result.Failed
        }
        val query = "'$folder' in parents and name = '${FaceWatch.FILE_NAME}' and trashed = false"
        val response = Http.get(
            "https://www.googleapis.com/drive/v3/files?q=${Http.encode(query)}" +
                "&orderBy=modifiedTime%20desc&pageSize=1&fields=files(id,md5Checksum,modifiedTime)",
            token
        )
        if (response == null || !response.ok) {
            if (response?.code == 404) folderId = null
            return Result.Failed
        }
        val file = runCatching { JSONObject(response.body).optJSONArray("files")?.optJSONObject(0) }.getOrNull()
        val current = FaceWatch.signature(
            file?.optString("id"), file?.optString("md5Checksum"), file?.optString("modifiedTime")
        )
        if (current == null) return Result.Unchanged
        val installed = watch.watches().filterIsInstance<WatchPresence.Installed>()
        if (installed.isEmpty()) return Result.WatchUnreachable
        val pending = installed.filter {
            FaceWatch.decide(current, prefs.deliveredFaceSignature(it.nodeId)) != FaceWatch.Action.Nothing
        }
        if (pending.isEmpty()) return Result.Unchanged
        val delivered = coroutineScope {
            pending.map { presence ->
                async {
                    val ok = watch.request(presence.nodeId, WatchRequest.RefreshAgentFace)?.ok == true
                    if (ok) prefs.markFaceDelivered(presence.nodeId, current)
                    ok
                }
            }.awaitAll().count { it }
        }
        if (delivered == 0) return Result.WatchUnreachable
        prefs.lastFaceNudgeAtMs = System.currentTimeMillis()
        PhoneLog.i("FaceWatch", "new face published; notified $delivered watch(es)")
        return Result.Nudged
    }
}
