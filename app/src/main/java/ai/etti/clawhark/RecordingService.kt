package ai.etti.clawhark

import android.annotation.SuppressLint
import android.app.Notification
import androidx.core.app.NotificationCompat
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.AlarmManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.os.BatteryManager
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.telephony.TelephonyManager
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.text.SimpleDateFormat
import java.util.*

class RecordingService : Service() {

    companion object {
        private val recordingUploadMutex = Mutex()
        private val chunkEncodeUploadMutex = Mutex()
        private val inFlightDurableChunkSnapshots = Collections.synchronizedSet(mutableSetOf<String>())
        const val TAG = "Service"
        const val CHANNEL_ID = "wear_recorder_channel"
        const val NOTIFICATION_ID = 1
        const val ACTION_REFRESH_AGENT_FACE = "ai.etti.clawhark.REFRESH_AGENT_FACE"
        const val ACTION_PUBLISH_STAGED_AGENT_FACE = "ai.etti.clawhark.PUBLISH_STAGED_AGENT_FACE"
        const val ACTION_STOP = "ai.etti.clawhark.STOP_RECORDING"
        const val ACTION_DISABLE_FROM_SETTINGS = "ai.etti.clawhark.DISABLE_FROM_SETTINGS"
        const val ACTION_APPLY_HEALTH_SETTING = "ai.etti.clawhark.APPLY_HEALTH_SETTING"
        const val ACTION_REARM_MIC = "ai.etti.clawhark.REARM_MIC"
        const val ACTION_ENSURE_RECORDING = "ai.etti.clawhark.ENSURE_RECORDING"
        const val ACTION_FORCE_UPLOAD = "ai.etti.clawhark.FORCE_UPLOAD"
        const val WATCHFACE_PACKAGE_NAME = "ai.etti.clawhark.face"
        const val EXTRA_REASON = "reason"
        const val EXTRA_REFRESH_AGENT_FACE = "refresh_agent_face"
        const val EXTRA_PUBLISH_STAGED_AGENT_FACE = "publish_staged_agent_face"
        const val SAMPLE_RATE = 16000
        const val CHUNK_DURATION_MS = RecorderBatteryLifePolicy.AUDIO_CHUNK_DURATION_MS
        const val VAD_THRESHOLD = 500
        const val AAC_BIT_RATE = 32000 // 32kbps — good for voice
        private const val BATTERY_PREFS = "battery_drain"
        private const val RUNTIME_CONTINUITY_PREFS = "runtime_continuity"
        private const val UPLOAD_CONTINUITY_PREFS = "upload_continuity"
        private const val KEY_LAST_MIC_HEARTBEAT_MS = "last_mic_heartbeat_ms"
        private const val KEY_LAST_MIC_UPLOAD_COMPLETED_MS = "last_mic_upload_completed_ms"
        private const val DIAGNOSTICS_LOCAL_RETENTION_MS = 3L * 24 * 60 * 60 * 1000
        private const val DIAGNOSTICS_PRUNE_INTERVAL_MS = 60L * 60 * 1000
        private const val KEY_LAST_BATTERY_RECOVERY_ENCODE_ATTEMPT_MS =
            "last_battery_recovery_encode_attempt_ms"
        private const val PERIODIC_STATUS_INTERVAL_MS = RecorderBatteryLifePolicy.MIC_HEALTH_CHECK_INTERVAL_MS
        private const val LAST_GASP_ROTATION_WAIT_MS = 30_000L
        private const val ROUTINE_MAINTENANCE_INTERVAL_MS =
            RecorderBatteryLifePolicy.ROUTINE_MAINTENANCE_INTERVAL_MS
        private const val STATUS_SNAPSHOT_INTERVAL_MS = RecorderBatteryLifePolicy.STATUS_SNAPSHOT_INTERVAL_MS
        private const val RECORDING_UPLOAD_INTERVAL_MS = RecorderBatteryLifePolicy.RECORDING_UPLOAD_INTERVAL_MS
        private const val AGENT_FACE_SYNC_INTERVAL_MS = RecorderBatteryLifePolicy.AGENT_FACE_SYNC_INTERVAL_MS
        private const val HEALTH_UPLOAD_INTERVAL_MS = RecorderBatteryLifePolicy.HEALTH_UPLOAD_INTERVAL_MS
        private const val INVESTIGATION_UPLOAD_INTERVAL_MS = RecorderBatteryLifePolicy.INVESTIGATION_UPLOAD_INTERVAL_MS
        private const val BATTERY_TELEMETRY_INTERVAL_MS = RecorderBatteryLifePolicy.BATTERY_TELEMETRY_INTERVAL_MS
        private const val AUDIO_PROGRESS_LOG_INTERVAL_MS = RecorderBatteryLifePolicy.AUDIO_PROGRESS_LOG_INTERVAL_MS
        private const val MIC_HEARTBEAT_INTERVAL_MS = RecorderBatteryLifePolicy.MIC_HEARTBEAT_INTERVAL_MS
        private const val HEALTH_PRESENTATION_REFRESH_MIN_MS = RecorderBatteryLifePolicy.HEALTH_PRESENTATION_REFRESH_MIN_MS
        private const val HEALTH_PRESENTATION_REFRESH_KEEPALIVE_MS =
            RecorderBatteryLifePolicy.HEALTH_PRESENTATION_REFRESH_KEEPALIVE_MS
        private const val HEART_RATE_COMPLICATION_REFRESH_MIN_MS =
            RecorderBatteryLifePolicy.HEART_RATE_COMPLICATION_REFRESH_MIN_MS
        private const val HEART_RATE_COMPLICATION_REFRESH_KEEPALIVE_MS =
            RecorderBatteryLifePolicy.HEART_RATE_COMPLICATION_REFRESH_KEEPALIVE_MS
        private const val ZERO_AUDIO_REARM_READS = RecorderBatteryLifePolicy.ZERO_AUDIO_REARM_READS
        private const val MIC_REARM_VERIFY_DELAY_MS = 1_500L
        private const val WATCHDOG_HEALTHY_RESTART_INTERVAL_MS =
            RecorderBatteryLifePolicy.WATCHDOG_HEALTHY_RESTART_INTERVAL_MS
        private const val WATCHDOG_IMMEDIATE_RESTART_DELAY_MS =
            RecorderBatteryLifePolicy.WATCHDOG_IMMEDIATE_RESTART_DELAY_MS
        private const val AUDIO_READ_BUFFER_MS = RecorderBatteryLifePolicy.AUDIO_READ_BUFFER_MS
        private const val PCM_WAV_HEADER_BYTES = 44
    }

    private val binder = LocalBinder()
    private var audioRecord: AudioRecord? = null
    private var isRecording = false
    @Volatile private var recordingSessionGeneration = 0L
    @Volatile private var micAutoRecoveryFailures = 0
    @Volatile private var lastMicAutoRecoveryAttemptAtMs = 0L
    @Volatile private var lastMicAutoRecoveryReason: String? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    @Volatile private var manualUploadRunning = false
    private var recordingLoopJob: Job? = null
    private val driveOperationMutex = Mutex()
    private lateinit var driveUploader: DriveUploader
    private lateinit var agentFaceStore: AgentFaceStore
    private lateinit var healthMetricsStore: HealthMetricsStore
    private lateinit var healthMetricsTracker: HealthMetricsTracker
    private val runtimeContinuityPrefs by lazy {
        getSharedPreferences(RUNTIME_CONTINUITY_PREFS, Context.MODE_PRIVATE)
    }
    private val uploadContinuityPrefs by lazy {
        getSharedPreferences(UPLOAD_CONTINUITY_PREFS, Context.MODE_PRIVATE)
    }
    private val driveRetryBackoff by lazy { DriveRetryBackoff(this) }
    private val driveTransferAttributionTracker = DriveTransferAttributionTracker()
    private val notificationPhraseRotator by lazy {
        val prefs = getSharedPreferences(NotificationTextPolicy.PREFS, Context.MODE_PRIVATE)
        ListeningNotificationPhraseRotator(
            initialPhrase = prefs.getString(NotificationTextPolicy.KEY_LISTENING_PHRASE, null),
            initialSelectedAtMs = prefs.getLong(NotificationTextPolicy.KEY_LISTENING_PHRASE_SELECTED_AT_MS, 0L),
            onPhraseSelected = { phrase, selectedAtMs ->
                prefs.edit()
                    .putString(NotificationTextPolicy.KEY_LISTENING_PHRASE, phrase)
                    .putLong(NotificationTextPolicy.KEY_LISTENING_PHRASE_SELECTED_AT_MS, selectedAtMs)
                    .apply()
            }
        )
    }

    // Stats
    private var totalBytesWritten = 0L
    private var totalReadErrors = 0
    private var totalUploadsAttempted = 0
    private var totalUploadsSucceeded = 0
    private var totalUploadsFailed = 0
    private var chunksWithVoice = 0
    private var chunksWithoutVoice = 0
    private var lastInvestigationUploadMs = 0L
    private var explicitStopRequested = false
    private var pendingUploadRunning = false
    @Volatile private var forceRotateRequested = false
    @Volatile private var driveCheckRunning = false
    @Volatile private var lastUploadStatus = "Not checked yet"
    @Volatile private var lastMicUploadCompletedMs = 0L
    @Volatile private var lastDriveStatus = "Not checked yet"
    @Volatile private var lastDrivePolicyReason = "not_evaluated"
    @Volatile private var lastDrivePolicyWork = "none"
    @Volatile private var lastDriveBackoffUntilMs = 0L
    @Volatile private var lastUnexpectedStatus = "None"
    @Volatile private var lastBatteryLevel: Int = -1
    @Volatile private var lastBatteryCharging: Boolean = false
    @Volatile private var lastBatteryDrainPercent: Int = 0
    @Volatile private var lastBatteryDrainPerHour: Double = 0.0
    @Volatile private var lastBatteryAverageDrainPerHour: Double = 0.0
    @Volatile private var lastBatteryObservedDischargeMs: Long = 0L
    @Volatile private var lastBatteryObservedDrainPercent: Int = 0
    @Volatile private var lastBatteryWindowStartMs: Long = 0L
    @Volatile private var lastBatteryTelemetryAtMs: Long = 0L
    @Volatile private var lastBatteryStatus: Int? = null
    @Volatile private var lastBatteryHealth: Int? = null
    @Volatile private var lastBatteryPlugged: Int? = null
    @Volatile private var lastBatteryVoltageMv: Int? = null
    @Volatile private var lastBatteryTemperatureTenthsC: Int? = null
    @Volatile private var lastBatteryCurrentNowUa: Int? = null
    @Volatile private var lastBatteryCurrentAverageUa: Int? = null
    @Volatile private var lastBatteryChargeCounterUah: Int? = null
    @Volatile private var lastBatteryEnergyCounterNwh: Long? = null
    @Volatile private var lastRecordingUploadMs = 0L
    @Volatile private var lastPeriodicStatusSnapshotMs = 0L
    @Volatile private var lastMicHeartbeatMs = 0L
    @Volatile private var lastRoutineMaintenanceMs = 0L
    @Volatile private var agentFaceSyncRunning = false
    @Volatile private var lastAgentFaceSyncMs = 0L
    @Volatile private var healthUploadRunning = false
    @Volatile private var lastHealthUploadMs = 0L
    @Volatile private var lastHealthUploadStatus = "Not checked yet"
    @Volatile private var lastHealthUploadedPath: String? = null
    @Volatile private var lastHealthFailedPath: String? = null
    @Volatile private var lastHealthUploadCompletedMs = 0L
    @Volatile private var lastRecordingUploadBatchLimit: Int? = null
    @Volatile private var lastRecordingUploadBatchPendingAtStart: Int? = null
    @Volatile private var lastRecordingUploadBatchAttempted: Int? = null
    @Volatile private var lastRecordingUploadBatchSucceeded: Int? = null
    @Volatile private var lastRecordingUploadBatchFailed: Int? = null
    @Volatile private var lastRecordingUploadBatchRemaining: Int? = null
    @Volatile private var lastRecordingUploadBatchReason: String? = null
    @Volatile private var startupRecordingUploadDispatched = false
    @Volatile private var startupHealthUploadDispatched = false
    @Volatile private var startupAgentFaceSyncDispatched = false
    @Volatile private var lastHealthTrackerRuntimeRefreshMs = 0L
    @Volatile private var lastRequestedComplicationSignature: String? = null
    @Volatile private var lastRequestedComplicationAtMs: Long = 0L
    @Volatile private var lastRequestedHeartRateComplicationSignature: String? = null
    @Volatile private var lastRequestedHeartRateComplicationAtMs: Long = 0L
    @Volatile private var lastRequestedStressComplicationSignature: String? = null
    @Volatile private var lastRequestedStressComplicationAtMs: Long = 0L
    @Volatile private var micRearmAttempts = 0
    @Volatile private var micRearmInFlight = false
    @Volatile private var audioReadRestartInFlight = false
    @Volatile private var foregroundSessionStarted = false
    @Volatile private var aacEncodeInFlight = false
    @Volatile private var aacEncodeStartedAtMs = 0L
    @Volatile private var lastAacEncodeCompletedAtMs = 0L
    @Volatile private var lastAacEncodeDurationMs = 0L
    @Volatile private var lastAacEncodeStatus = "not_started"
    @Volatile private var lastAacEncodeDeferredForPower = false
    @Volatile private var aacEncodeUnplugCancellations = 0
    @Volatile private var recoveryEncodingScheduleInFlight = false
    @Volatile private var activeAudioSessionId: Int = 0
    @Volatile private var lastNotificationContentText: String? = null
    @Volatile private var lastNotificationRearmAction: Boolean = false

    var recordingStartTime: Long = 0L
        private set
    var totalChunks: Int = 0
        private set

    private data class PackageVersionInfo(
        val installed: Boolean,
        val versionName: String?,
        val versionCode: Long?
    )

    private data class InterruptedAudioRecovery(
        val pcmFile: File,
        val pcmBytes: Long,
        val chunkStartTime: Long,
        val chunkNumber: Int,
        val finalChunk: Boolean
    )

    private data class PackageVersionState(
        val app: PackageVersionInfo,
        val watchface: PackageVersionInfo
    ) {
        val watchfaceAligned: Boolean =
            app.installed &&
                watchface.installed &&
                app.versionName != null &&
                app.versionName == watchface.versionName &&
                app.versionCode != null &&
                app.versionCode == watchface.versionCode
    }

    private data class AudioReadBufferConfig(
        val minBufferBytes: Int,
        val readBufferSamples: Int,
        val recordBufferBytes: Int
    )

    private class AacEncodingPowerDeferredException(message: String) : Exception(message)

    inner class LocalBinder : Binder() {
        fun getService(): RecordingService = this@RecordingService
    }

    override fun onBind(intent: Intent): IBinder {
        AppLog.d(TAG, "onBind() called")
        return binder
    }

    override fun onUnbind(intent: Intent?): Boolean {
        AppLog.d(TAG, "onUnbind() called")
        return super.onUnbind(intent)
    }

    @Volatile private var capturePauseReason: String? = null
    private lateinit var captureMonitor: WatchCaptureMonitor

    private fun onCapturePauseChanged(reason: String?) {
        val previous = capturePauseReason
        capturePauseReason = reason
        if (previous == reason || !foregroundSessionStarted || !RecorderSettings.isRecorderEnabled(this)) return
        if (reason != null) {
            val finishing = recordingLoopJob
            stopRecording()
            showCapturePause()
            if (finishing != null) {
                finishing.invokeOnCompletion { ManualRecordingUploadWorker.enqueue(this) }
            } else {
                ManualRecordingUploadWorker.enqueue(this)
            }
        } else {
            // Let the old loop finish sealing its last chunk before opening a new microphone.
            val finishing = recordingLoopJob
            if (finishing?.isCompleted == false) {
                finishing.invokeOnCompletion {
                    Handler(Looper.getMainLooper()).post { resumeAfterCapturePause() }
                }
            } else {
                resumeAfterCapturePause()
            }
        }
    }

    private fun resumeAfterCapturePause() {
        if (!foregroundSessionStarted || !RecorderSettings.isRecorderEnabled(this) || capturePauseReason != null) return
        updateNotification(listeningNotificationText())
        startRecording()
    }

    private fun showCapturePause() {
        updateNotification(capturePauseNotification())
        writeBridgeStatus("capture-paused")
        requestComplicationRefresh()
    }

    private fun capturePauseNotification(): String = when (capturePauseReason) {
        "charging" -> "Recording paused while charging"
        "off_wrist" -> "Recording paused off wrist"
        "asleep" -> "Recording paused while asleep"
        else -> "Recording paused while checking wrist"
    }

    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        AuthManager.init(this)
        AppLog.i(TAG, "═══ SERVICE CREATED ═══")
        AppLog.i(TAG, "Device: ${android.os.Build.MODEL} (${android.os.Build.DEVICE})")
        AppLog.i(TAG, "Android: ${android.os.Build.VERSION.RELEASE} (SDK ${android.os.Build.VERSION.SDK_INT})")
        AppLog.i(TAG, "App version: ${packageManager.getPackageInfo(packageName, 0).versionName}")
        AppLog.i(TAG, "Codec: AAC ${AAC_BIT_RATE/1000}kbps")
        driveUploader = DriveUploader(this)
        agentFaceStore = AgentFaceStore(this)
        healthMetricsStore = HealthMetricsStore(this) { latestHealth, atMs, triggerEvent ->
            recordHealthPresentationDecisions(latestHealth, triggerEvent, atMs)
        }
        val captureHandler = Handler(Looper.getMainLooper())
        healthMetricsTracker = HealthMetricsTracker(this, healthMetricsStore) { asleep, atMs ->
            captureHandler.post {
                if (foregroundSessionStarted) captureMonitor.onSleepStateChanged(asleep, atMs)
            }
        }
        lastMicUploadCompletedMs = uploadContinuityPrefs.getLong(KEY_LAST_MIC_UPLOAD_COMPLETED_MS, 0L)
        createNotificationChannel()
        recoverInterruptedAudioArtifacts()
        logBatteryStatus()
        captureMonitor = WatchCaptureMonitor(
            this,
            ::onCapturePauseChanged,
            healthMetricsTracker::refreshSleepPauseSubscription
        ).also { it.start() }
        AppLog.d(TAG, "Service core initialized; deferring full bridge status until mic is recording")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_ENSURE_RECORDING
        AppLog.i(TAG, "onStartCommand() action=$action flags=$flags startId=$startId")

        when (action) {
            ACTION_APPLY_HEALTH_SETTING -> {
                // Only the non-mic sensors change; the recorder keeps running untouched.
                val enabled = RecorderSettings.isHealthMonitoringEnabled(this)
                AppLog.w(TAG, "Settings health monitoring ${if (enabled) "enabled" else "disabled"}; mic unchanged")
                AppLog.recordEvidence(
                    "health_monitoring_setting_changed",
                    JSONObject().put("enabled", enabled).put("source", "settings")
                )
                healthMetricsTracker.refreshAdaptiveBatteryPlan(currentAdaptiveBatteryPlan())
                refreshForegroundServiceType()
                writeBridgeStatus(if (enabled) "health-monitoring-enabled" else "health-monitoring-disabled")
                requestComplicationRefresh()
            }
            ACTION_DISABLE_FROM_SETTINGS -> {
                RecorderSettings.setRecorderEnabled(this, false)
                RecorderRecoveryState.clear(this, "recorder-disabled")
                explicitStopRequested = true
                AppLog.w(TAG, "Manual Settings disable confirmed — shutting down recorder")
                AppLog.recordEvidence(
                    "recorder_manually_disabled",
                    JSONObject().put("source", "settings")
                )
                logStats()
                ManualRecordingUploadWorker.enqueue(this)
                stopRecording()
                cancelWatchdog()
                writeBridgeStatus("settings-disabled")
                requestComplicationRefresh()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            ACTION_STOP, "STOP" -> {
                if (RecorderSettings.isRecorderEnabled(this)) {
                    AppLog.w(TAG, "Ignored STOP request while always-on recording is enabled; use Settings")
                    AppLog.recordEvidence(
                        "recorder_stop_rejected",
                        JSONObject().put("reason", "always_on_requires_settings_disable")
                    )
                    if (!ensureForegroundSession()) return START_NOT_STICKY
                    if (!isRecording || !isAudioRecordStarted()) {
                        restartRecordingForMicRearm()
                    }
                    scheduleWatchdog()
                    writeBridgeStatus("stop-rejected-always-on")
                    requestComplicationRefresh()
                } else {
                    explicitStopRequested = true
                    AppLog.i(TAG, "Legacy STOP accepted because recorder is already disabled")
                    ManualRecordingUploadWorker.enqueue(this)
                    stopRecording()
                    cancelWatchdog()
                    writeBridgeStatus("recorder-disabled")
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
            ACTION_REFRESH_AGENT_FACE -> {
                AppLog.i(TAG, "Agent Face refresh requested")
                syncAgentFaceFromDrive(force = true)
                writeBridgeStatus("agent-face-refresh-requested")
            }
            ACTION_FORCE_UPLOAD -> {
                AppLog.i(TAG, "Force upload requested")
                if (!ensureForegroundSession()) return START_NOT_STICKY
                if (intent?.getBooleanExtra(EXTRA_REFRESH_AGENT_FACE, false) == true) {
                    syncAgentFaceFromDrive(force = true)
                }
                requestForceUploadNow()
            }
            ACTION_REARM_MIC -> {
                if (!RecorderSettings.isRecorderEnabled(this)) {
                    AppLog.i(TAG, "Mic rearm ignored; recorder disabled")
                    return START_STICKY
                }
                AppLog.i(TAG, "Mic rearm requested: ${intent?.getStringExtra(EXTRA_REASON) ?: "unknown"}")
                if (!ensureForegroundSession()) return START_NOT_STICKY
                restartRecordingForMicRearm()
            }
            else -> {
                if (!RecorderSettings.isRecorderEnabled(this)) {
                    RecorderRecoveryState.clear(this, "recorder-disabled")
                    AppLog.i(TAG, "Recorder disabled; start request ignored")
                    writeBridgeStatus("recorder-disabled")
                    stopSelf()
                    return START_STICKY
                }
                AppLog.i(TAG, "START requested — beginning foreground service")
                if (!ensureForegroundSession()) return START_NOT_STICKY
                val micRecoveryStarted = maybeRestartInactiveAudioRecord("ensure-recording")
                val startRequestBridgeEvent = when {
                    micRecoveryStarted -> {
                        AppLog.w(TAG, "START requested while mic session needs recovery")
                        "start-requested-mic-recovery"
                    }
                    isRecording && isOwnMicSilencedBySystem() -> {
                        AppLog.w(TAG, "START requested while mic session is silenced; rearming recorder")
                        requestAudioRecordRestart("start-requested-silenced")
                        null
                    }
                    else -> {
                        startRecording()
                        val startRequestedStarted = isRecording && isAudioRecordStarted()
                        if (!startRequestedStarted) {
                            AppLog.w(TAG, "Start request did not start AudioRecord; preserving failed start bridge state")
                            requestComplicationRefresh()
                            null
                        } else {
                            verifyMicRearmResult("start-requested")
                            "start-requested"
                        }
                    }
                }
                if (intent?.getBooleanExtra(EXTRA_REFRESH_AGENT_FACE, false) == true) {
                    syncAgentFaceFromDrive()
                }
                startRequestBridgeEvent?.let(::writeBridgeStatus)
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        AppLog.i(TAG, "═══ SERVICE DESTROYED ═══")
        logStats()
        if (!explicitStopRequested && RecorderSettings.isRecorderEnabled(this)) {
            AppLog.w(TAG, "Unexpected service destroy while recorder enabled — scheduling restart watchdog")
            scheduleWatchdog(immediate = true)
        }
        foregroundSessionStarted = false
        captureMonitor.close()
        healthMetricsTracker.stop()
        stopRecording()
        AppLog.checkpointAndGetPendingSegments("recording-service-destroyed")
        scope.cancel()
        super.onDestroy()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        AppLog.w(TAG, "onTaskRemoved() — app swiped from recents. Service should persist as foreground.")
        if (RecorderSettings.isRecorderEnabled(this)) scheduleWatchdog(immediate = true)
        super.onTaskRemoved(rootIntent)
    }

    override fun onTrimMemory(level: Int) {
        val levelName = when (level) {
            TRIM_MEMORY_RUNNING_LOW -> "RUNNING_LOW"
            TRIM_MEMORY_RUNNING_CRITICAL -> "RUNNING_CRITICAL"
            TRIM_MEMORY_COMPLETE -> "COMPLETE"
            else -> "level=$level"
        }
        AppLog.w(TAG, "onTrimMemory($levelName)")
        super.onTrimMemory(level)
    }

    override fun onLowMemory() {
        AppLog.e(TAG, "onLowMemory() — system critically low!")
        super.onLowMemory()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "Recording", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Always-on audio recording"
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        AppLog.d(TAG, "Notification channel created")
    }

    private fun listeningNotificationText(): String {
        return notificationPhraseRotator.phrase(System.currentTimeMillis())
    }

    private fun createNotification(
        contentText: String = listeningNotificationText(),
        rearmAction: Boolean = false
    ): Notification {
        val intent = if (rearmAction) {
            Intent(this, MicRearmActivity::class.java).apply {
                putExtra(EXTRA_REASON, "notification-mic-silenced")
            }
        } else {
            Intent(this, MainActivity::class.java)
        }
        val pending = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("ClawHark")
            .setContentText(contentText)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(pending)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOngoing(true)
        // Wear OS quality (WO-V4): a long-running recording surfaces as an Ongoing Activity,
        // so the watch face and recents show it and tapping returns to the app.
        runCatching {
            OngoingActivity.Builder(applicationContext, NOTIFICATION_ID, builder)
                .setStaticIcon(android.R.drawable.ic_btn_speak_now)
                .setTouchIntent(pending)
                .setStatus(Status.Builder().addTemplate(contentText).build())
                .build()
                .apply(applicationContext)
        }.onFailure { AppLog.w(TAG, "Ongoing activity unavailable: ${it.message}") }
        return builder.build()
    }

    private fun ensureForegroundSession(): Boolean {
        val contentText = if (capturePauseReason != null) capturePauseNotification() else listeningNotificationText()
        scheduleWatchdog()
        if (!foregroundSessionStarted) {
            try {
                startForeground(
                    NOTIFICATION_ID,
                    createNotification(contentText),
                    recorderForegroundServiceType()
                )
            } catch (e: Exception) {
                lastUnexpectedStatus = "Foreground microphone session denied; visible rearm required"
                RecorderRecoveryState.markPending(this, "service-start-foreground-denied", e)
                AppLog.e(TAG, "startForeground denied; stopping without opening AudioRecord", e)
                stopSelf()
                return false
            }
            lastNotificationContentText = contentText
            lastNotificationRearmAction = false
            foregroundSessionStarted = true
        } else {
            updateNotification(contentText)
        }
        return true
    }

    private fun recorderForegroundServiceType(): Int {
        // ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE, plus ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH
        // only when a health permission is granted: otherwise startForeground fails outright.
        val granted = RecorderForegroundServiceTypePolicy.HEALTH_TYPE_PREREQUISITES
            .filter { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
            .toSet()
        return RecorderForegroundServiceTypePolicy.serviceType(
            sdkInt = Build.VERSION.SDK_INT,
            healthMonitoringEnabled = RecorderSettings.isHealthMonitoringEnabled(this),
            granted = granted,
        )
    }

    /** Re-declare the foreground types when health permissions or the health switch change. */
    private fun refreshForegroundServiceType() {
        if (!foregroundSessionStarted) return
        runCatching {
            startForeground(
                NOTIFICATION_ID,
                createNotification(lastNotificationContentText ?: listeningNotificationText()),
                recorderForegroundServiceType()
            )
        }.onFailure { AppLog.w(TAG, "Could not refresh foreground service type: ${it.message}") }
    }

    private fun deferOrRunStartupRecordingUpload() {
        if (startupRecordingUploadDispatched) {
            AppLog.d(TAG, "Startup recording upload already dispatched")
            return
        }
        startupRecordingUploadDispatched = true
        if (RecorderBatteryLifePolicy.STARTUP_RECORDING_UPLOAD_ENABLED) {
            uploadPendingRecordings(reason = "foreground-start")
            return
        }
        lastRecordingUploadMs = System.currentTimeMillis()
        AppLog.i(
            TAG,
            "Recording upload deferred at foreground start for 16h battery profile; " +
                "next trickle window=${RecorderBatteryLifePolicy.RECORDING_UPLOAD_TRICKLE_INTERVAL_MS / 60000}m"
        )
    }

    private fun deferOrRunStartupHealthUpload() {
        if (startupHealthUploadDispatched) {
            AppLog.d(TAG, "Startup health upload already dispatched")
            return
        }
        startupHealthUploadDispatched = true
        if (RecorderBatteryLifePolicy.STARTUP_HEALTH_UPLOAD_ENABLED) {
            uploadHealthMetrics(force = false)
            return
        }
        lastHealthUploadMs = System.currentTimeMillis()
        AppLog.i(
            TAG,
            "Health upload deferred at foreground start; " +
                "next routine window=${HEALTH_UPLOAD_INTERVAL_MS / 60000}m"
        )
    }

    private fun deferOrRunStartupAgentFaceSync() {
        if (startupAgentFaceSyncDispatched) {
            AppLog.d(TAG, "Startup Agent Face sync already dispatched")
            return
        }
        startupAgentFaceSyncDispatched = true
        if (RecorderBatteryLifePolicy.STARTUP_AGENT_FACE_SYNC_ENABLED) {
            syncAgentFaceFromDrive()
            return
        }
        lastAgentFaceSyncMs = System.currentTimeMillis()
        AppLog.i(
            TAG,
            "Agent Face sync deferred at foreground start for 16h battery profile; " +
                "next routine window=${AGENT_FACE_SYNC_INTERVAL_MS / 60000}m"
        )
    }

    private fun updateNotification(contentText: String, rearmAction: Boolean = false) {
        if (contentText == lastNotificationContentText && rearmAction == lastNotificationRearmAction) return
        try {
            getSystemService(NotificationManager::class.java)
                .notify(NOTIFICATION_ID, createNotification(contentText, rearmAction))
            lastNotificationContentText = contentText
            lastNotificationRearmAction = rearmAction
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed to update notification", e)
        }
    }

    @SuppressLint("WakelockTimeout")
    fun startRecording() {
        if (capturePauseReason != null) {
            showCapturePause()
            return
        }
        if (isRecording) {
            if (isAudioRecordStarted()) {
                AppLog.w(TAG, "startRecording() called but already recording — ignoring")
                return
            }
            AppLog.e(TAG, "Recording flag was set but AudioRecord is not active — rebuilding mic session")
            lastUnexpectedStatus = "Mic hardware inactive; restarting recorder"
            isRecording = false
            releaseAudioResources("stale-recording-flag")
            writeBridgeStatus("audio-record-stale-recording-state")
        }

        val minBufferBytes = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBufferBytes <= 0) {
            AppLog.e(TAG, "FATAL: AudioRecord min buffer invalid: $minBufferBytes")
            lastUnexpectedStatus = "AudioRecord min buffer invalid"
            handleAudioStartFailure("audio-record-min-buffer-invalid")
            return
        }
        val bufferConfig = audioReadBufferConfig(minBufferBytes)
        AppLog.i(
            TAG,
            "AudioRecord minBufferBytes=${bufferConfig.minBufferBytes} " +
                "readBufferSamples=${bufferConfig.readBufferSamples} " +
                "recordBufferBytes=${bufferConfig.recordBufferBytes}"
        )

        logAudioState()

        try {
            audioRecord = AudioRecord(
                MediaRecorder.AudioSource.MIC, SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                bufferConfig.recordBufferBytes
            )
            activeAudioSessionId = audioRecord?.audioSessionId ?: 0
            AppLog.i(TAG, "AudioRecord created — state=${audioRecord?.state} (${if (audioRecord?.state == AudioRecord.STATE_INITIALIZED) "INITIALIZED" else "ERROR"})")
        } catch (e: SecurityException) {
            AppLog.e(TAG, "FATAL: No mic permission!", e)
            lastUnexpectedStatus = "Mic permission missing"
            handleAudioStartFailure("audio-record-mic-permission-missing", retry = false)
            return
        } catch (e: Exception) {
            AppLog.e(TAG, "FATAL: Failed to create AudioRecord", e)
            lastUnexpectedStatus = "AudioRecord create failed"
            handleAudioStartFailure("audio-record-create-failed")
            return
        }

        if (audioRecord?.state != AudioRecord.STATE_INITIALIZED) {
            AppLog.e(TAG, "FATAL: AudioRecord not initialized — mic may be in use")
            lastUnexpectedStatus = "AudioRecord not initialized"
            releaseAudioResources("audio-record-not-initialized")
            handleAudioStartFailure("audio-record-not-initialized")
            return
        }

        isRecording = true
        micRearmInFlight = false
        recordingStartTime = System.currentTimeMillis()

        val pm = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ClawHark::Recording")
        // Intentional for 24/7 foreground recording; released in stopRecording/onDestroy.
        wakeLock?.acquire()
        AppLog.i(TAG, "Wake lock acquired")

        try {
            audioRecord?.startRecording()
            if (!isAudioRecordStarted()) {
                AppLog.e(TAG, "FATAL: AudioRecord.startRecording() returned without entering RECORDSTATE_RECORDING")
                isRecording = false
                lastUnexpectedStatus = "AudioRecord did not enter recording state"
                releaseAudioResources("audio-record-not-recording")
                handleAudioStartFailure("audio-record-not-recording")
                return
            }
            AppLog.i(
                TAG,
                "═══ RECORDING STARTED ═══ sampleRate=$SAMPLE_RATE " +
                    "chunkDuration=${CHUNK_DURATION_MS / 1000}s voiceThreshold=$VAD_THRESHOLD " +
                    "vadStride=${RecorderBatteryLifePolicy.AUDIO_VAD_SAMPLE_STRIDE_FRAMES} " +
                    "codec=AAC@${AAC_BIT_RATE / 1000}kbps losslessMic=true"
            )
        } catch (e: Exception) {
            AppLog.e(TAG, "FATAL: AudioRecord.startRecording() failed", e)
            isRecording = false
            lastUnexpectedStatus = "AudioRecord start failed"
            releaseAudioResources("audio-record-start-failed")
            handleAudioStartFailure("audio-record-start-failed")
            return
        }

        val sessionGeneration = ++recordingSessionGeneration

        scope.launch {
            while (isRecording && sessionGeneration == recordingSessionGeneration) {
                delay(PERIODIC_STATUS_INTERVAL_MS)
                if (isRecording && sessionGeneration == recordingSessionGeneration) {
                    logPeriodicStatus()
                }
            }
        }

        recordingLoopJob = scope.launch {
            try {
                recordLoop(bufferConfig.readBufferSamples, sessionGeneration)
            } catch (e: CancellationException) {
                AppLog.i(TAG, "recordLoop cancelled after final chunk cleanup")
                throw e
            } catch (e: Exception) {
                AppLog.e(TAG, "FATAL: recordLoop crashed!", e)
            }
        }

        scope.launch {
            startPostMicTelemetryAndUploads()
        }
    }

    private fun startPostMicTelemetryAndUploads() {
        if (!isRecording || !isAudioRecordStarted()) return
        RecorderRecoveryState.clear(this, "recording-active")
        healthMetricsTracker.start(currentAdaptiveBatteryPlan())
        writeBridgeStatus("recording-started")
        requestComplicationRefresh(listOf(RecordingComplicationService::class.java))
        maybeAppendMicHeartbeat("recording-started", force = true)
        appendRuntimeHealthSnapshot("recording-started")
        if (RecorderBatteryLifePolicy.STARTUP_BATTERY_TELEMETRY_ENABLED) {
            logBatteryStatus("recording-started", forceTelemetry = true)
        }
        scheduleInterruptedAudioRecovery("recording-started")
        deferOrRunStartupRecordingUpload()
        deferOrRunStartupAgentFaceSync()
        deferOrRunStartupHealthUpload()
    }

    private fun audioReadBufferConfig(minBufferBytes: Int): AudioReadBufferConfig {
        val minBufferSamples = (minBufferBytes / 2).coerceAtLeast(1)
        val targetReadSamples = ((SAMPLE_RATE * AUDIO_READ_BUFFER_MS) / 1000L)
            .coerceAtMost(Int.MAX_VALUE.toLong())
            .toInt()
            .coerceAtLeast(1)
        val readBufferSamples = maxOf(minBufferSamples, targetReadSamples)
        val recordBufferBytes = maxOf(minBufferBytes * 2, readBufferSamples * 2)
        return AudioReadBufferConfig(
            minBufferBytes = minBufferBytes,
            readBufferSamples = readBufferSamples,
            recordBufferBytes = recordBufferBytes
        )
    }

    private fun handleAudioStartFailure(bridgeEvent: String, retry: Boolean = true) {
        writeBridgeStatus(bridgeEvent)
        requestComplicationRefresh()
        if (retry && RecorderSettings.isRecorderEnabled(this)) {
            if (foregroundSessionStarted && !audioReadRestartInFlight) {
                requestAudioRecordRestart("start-failure:$bridgeEvent")
            } else {
                scheduleWatchdog(immediate = true)
            }
        }
    }

    fun stopRecording() {
        if (!isRecording) {
            AppLog.d(TAG, "stopRecording() called but not recording")
            return
        }
        AppLog.i(TAG, "═══ STOPPING RECORDING ═══")
        isRecording = false

        releaseAudioResources("stop-recording")
    }

    private fun releaseAudioResources(reason: String) {
        val record = audioRecord
        try {
            record?.stop()
        } catch (e: Exception) {
            AppLog.e(TAG, "Error stopping AudioRecord ($reason)", e)
        }
        try {
            record?.release()
            if (record != null) AppLog.d(TAG, "AudioRecord released ($reason)")
        } catch (e: Exception) {
            AppLog.e(TAG, "Error releasing AudioRecord ($reason)", e)
        }
        audioRecord = null
        activeAudioSessionId = 0

        wakeLock?.let { if (it.isHeld) { it.release(); AppLog.d(TAG, "Wake lock released ($reason)") } }
        wakeLock = null
    }

    private fun audioRecordRecordingState(): Int {
        return audioRecord?.recordingState ?: AudioRecord.RECORDSTATE_STOPPED
    }

    private fun isAudioRecordStarted(): Boolean {
        return audioRecordRecordingState() == AudioRecord.RECORDSTATE_RECORDING
    }

    private fun isMicHardwareActive(micSessionState: MicRecordingMonitor.MicSessionState? = null): Boolean {
        if (!isRecording || !isAudioRecordStarted()) return false
        val observedMicSession = micSessionState ?: MicRecordingMonitor.micSessionState(this, activeAudioSessionId, TAG)
        return !observedMicSession.observable || observedMicSession.active
    }

    fun isCurrentlyRecording() = isMicHardwareActive()

    fun rearmMicFromVisibleActivity(reason: String) {
        if (!RecorderSettings.isRecorderEnabled(this)) {
            AppLog.i(TAG, "Visible mic rearm ignored; recorder disabled")
            return
        }
        AppLog.i(TAG, "Visible activity rearming microphone directly: $reason")
        if (!ensureForegroundSession()) return
        restartRecordingForMicRearm()
    }

    private fun restartRecordingForMicRearm() {
        val wasRecording = isRecording
        if (wasRecording) stopRecording()
        micRearmInFlight = false
        startRecording()
        val micRearmStarted = isRecording && isAudioRecordStarted()
        if (!micRearmStarted) {
            AppLog.w(TAG, "Mic rearm did not restart AudioRecord; preserving failed start bridge state")
            requestComplicationRefresh()
            return
        }
        writeBridgeStatus("mic-rearmed")
        verifyMicRearmResult("mic-rearmed")
    }

    fun requestForceUploadNow() {
        AppLog.i(TAG, "Manual force upload requested from UI")
        ManualRecordingUploadWorker.enqueue(this)
        lastUploadStatus = "QUEUED manual upload"
        if (isRecording) forceRotateRequested = true
        writeBridgeStatus("manual-force-upload")
    }

    /** Called in the durable worker's scope, never the microphone service's cancellable scope. */
    suspend fun uploadManualRecordings(through: String, progress: (String) -> Unit): Boolean =
        withContext(Dispatchers.IO) {
            recordingUploadMutex.withLock {
                manualUploadRunning = true
                var uploaded = 0
                try {
                    val requestedCaptureActive = synchronized(inFlightDurableChunkSnapshots) {
                        inFlightDurableChunkSnapshots.any { ManualRecordingDrain.includes(File(it), through) }
                    }
                    if (isRecording && requestedCaptureActive) forceRotateRequested = true
                    // With the phone companion nearby, hand recordings to it as they are and
                    // let the phone compress and upload: no encoding and no Wi-Fi on the watch.
                    val relay = PhoneRelay(this@RecordingService)
                        .takeIf { RecorderSettings.isPhoneRelayEnabled(this@RecordingService) }
                    val relayNode = relay?.readyPhone()
                    if (relayNode != null) AppLog.i(TAG, "Manual upload goes through the phone companion")
                    deleteStaleRelayEncodes()
                    val complete = ManualRecordingDrain.run(
                        through = through,
                        pending = { getRecordings(includeRawRecovery = true) },
                        finalizing = {
                            (!isRecording && recordingLoopJob?.isCompleted == false) ||
                                synchronized(inFlightDurableChunkSnapshots) {
                                    inFlightDurableChunkSnapshots.any {
                                        ManualRecordingDrain.includes(File(it), through)
                                    }
                                }
                        },
                        prepare = { source ->
                            progress("Preparing ${source.name} · $uploaded uploaded")
                            if (relayNode != null) prepareRecordingForRelay(source) else prepareManualRecording(source)
                        },
                        uploadVerified = { file ->
                            progress("Uploading ${file.name} · $uploaded uploaded")
                            totalUploadsAttempted++
                            val started = System.currentTimeMillis()
                            val ok = if (relay != null && relayNode != null) {
                                relay.relayVerified(relayNode, file) { progress("$it · $uploaded uploaded") }
                            } else {
                                withSerializedDriveOperation("manual-recording-upload") {
                                    driveUploader.uploadFile(file)
                                }.also {
                                    appendLatestDriveManifestEvidence(started, emitTransferAttribution = false,
                                        operationFilter = "recording_upload")
                                    recordDriveOutcome("recording_upload", it, if (it) file.length() else 0L)
                                }
                            }
                            if (ok) {
                                uploaded++
                                totalUploadsSucceeded++
                                lastMicUploadCompletedMs = System.currentTimeMillis()
                                uploadContinuityPrefs.edit()
                                    .putLong(KEY_LAST_MIC_UPLOAD_COMPLETED_MS, lastMicUploadCompletedMs).apply()
                                lastUploadStatus = "OK ${file.name}"
                            } else {
                                totalUploadsFailed++
                                lastUploadStatus = "RETRY ${file.name}"
                            }
                            writeBridgeStatus("manual-upload-file-finished")
                            ok
                        },
                        waitForCapture = {
                            progress("Preparing final recording · $uploaded uploaded")
                            delay(1_000)
                        }
                    )
                    lastUploadStatus = if (complete) "OK manual upload complete ($uploaded files)"
                        else "RETRY manual upload · recordings retained"
                    complete
                } finally {
                    manualUploadRunning = false
                    writeBridgeStatus("manual-upload-pass-finished")
                }
            }
        }

    /**
     * A recording exactly as it should travel to the phone: compressed files as they are,
     * raw captures with a correct WAV header. Unlike [prepareManualRecording] this never
     * encodes; compressing is the phone's job on this path.
     */
    private fun prepareRecordingForRelay(source: File): File? {
        if (!source.exists()) return null
        if (source.extension.equals("m4a", true)) return source.takeIf(::isValidAacContainer)
        val existingAac = File(getChunkDir(), "chunk_${ManualRecordingDrain.timestampOf(source)}.m4a")
        if (existingAac.exists() && isValidAacContainer(existingAac)) {
            deleteDurablePcmSnapshot(source, "matching-aac-phone-relay")
            return existingAac
        }
        val recovery = interruptedAudioRecoveryCandidates().find { it.pcmFile == source } ?: return null
        if (!finalizeDurablePcmSnapshot(source, recovery.pcmBytes)) return null
        // Compress before sending: about one minute of Bluetooth instead of eight. If that
        // fails for any reason the raw capture goes over as it is and the phone compresses.
        if (!RelayTransferEstimate.encodeFirst(recovery.pcmBytes)) return source
        inFlightDurableChunkSnapshots += source.absolutePath
        try {
            val temp = File(getChunkDir(), existingAac.name + ".relaytmp")
            val startedAt = android.os.SystemClock.elapsedRealtime()
            return when (val outcome = RelayAacEncoder.encode(source, temp)) {
                is RelayAacEncoder.Outcome.Encoded -> {
                    val tookMs = android.os.SystemClock.elapsedRealtime() - startedAt
                    if (temp.renameTo(existingAac) && isValidAacContainer(existingAac)) {
                        AppLog.i(
                            TAG,
                            "Relay encode: ${source.name} ${source.length() / 1024}KB → ${existingAac.length() / 1024}KB " +
                                "(${outcome.durationMs / 1000}s of audio) in ${tookMs}ms"
                        )
                        deleteDurablePcmSnapshot(source, "aac-encoded-for-phone-relay")
                        existingAac
                    } else {
                        temp.delete()
                        existingAac.delete()
                        source
                    }
                }
                is RelayAacEncoder.Outcome.Failed -> {
                    AppLog.w(TAG, "Relay encode failed for ${source.name} (${outcome.reason}); sending it raw")
                    temp.delete()
                    source
                }
            }
        } finally {
            inFlightDurableChunkSnapshots.remove(source.absolutePath)
        }
    }

    /** Half-written relay encodes left by a killed process. Call only while holding the upload mutex. */
    private fun deleteStaleRelayEncodes() {
        getChunkDir().listFiles { file -> file.isFile && file.name.endsWith(".relaytmp") }
            ?.forEach { if (it.delete()) AppLog.d(TAG, "Removed interrupted relay encode ${it.name}") }
    }

    private var lastDiagnosticsPruneMs = 0L

    @Volatile private var phoneRelayRunning = false
    @Volatile private var phoneRelayJob: Job? = null
    @Volatile private var phoneRelayPassMode: RelayPassMode = RelayPassMode.Routine
    private var lastPhoneRelayPassMs = 0L
    private val phoneRelayRetryNotBefore = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** Files older than this were left behind by an earlier process (crash, flat battery, reboot). */
    private val processStartedAtMs = System.currentTimeMillis()

    /** Cleared once a pass after start-up has actually reached a ready phone. */
    @Volatile private var startupRelayCatchUpPending = true

    @Volatile private var lastGaspHandledThreshold = LastGaspRelayPolicy.NONE_HANDLED
    @Volatile private var lastGaspRelayPending = false
    @Volatile private var lastGaspRelayReason = "last-gasp"
    @Volatile private var activeChunkStartedAtMs = 0L

    /**
     * Routine hand-off to the phone. Called from the periodic upload tick; does nothing
     * unless the companion is within Bluetooth range. On battery it moves one file per
     * pass so a large backlog cannot keep the radio busy; on the charger it clears it.
     * After a restart it first catches up on recordings left from before ([RelayPassMode.StartupCatchUp]);
     * with the battery about to die it sends what is at risk at once ([RelayPassMode.LastGasp]).
     */
    private fun maybeRelayToPhone(reason: String, requestedMode: RelayPassMode? = null) {
        if (!RecorderSettings.isPhoneRelayEnabled(this)) return
        val mode = requestedMode
            ?: if (startupRelayCatchUpPending) RelayPassMode.StartupCatchUp else RelayPassMode.Routine
        if (manualUploadRunning) return
        if (phoneRelayRunning) {
            // A routine pass can sit for minutes waiting for the phone's Drive upload. The
            // last gasp cannot wait: stop it (sends resume from the phone's offset) and retry.
            if (mode == RelayPassMode.LastGasp && phoneRelayPassMode != RelayPassMode.LastGasp) {
                AppLog.i(TAG, "Last gasp: interrupting the ${phoneRelayPassMode.name} relay pass")
                phoneRelayJob?.cancel()
            }
            return
        }
        val now = System.currentTimeMillis()
        val charging = lastBatteryCharging
        if (!PhoneRelayPolicy.passDue(now, lastPhoneRelayPassMs, charging, mode)) return
        if (mode != RelayPassMode.LastGasp && getRecordings(includeRawRecovery = true).isEmpty()) return
        lastPhoneRelayPassMs = now
        phoneRelayRunning = true
        phoneRelayPassMode = mode
        if (mode == RelayPassMode.LastGasp) lastGaspRelayPending = false
        phoneRelayJob = scope.launch(Dispatchers.IO) {
            try {
                if (mode == RelayPassMode.LastGasp) awaitLastGaspRotation()
                relayFinishedRecordingsToPhone(reason, PhoneRelayPolicy.filesAllowed(charging, mode), charging, mode)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.e(TAG, "Phone relay pass failed; recordings stay on the watch", e)
            } finally {
                phoneRelayRunning = false
            }
        }
    }

    /** The record loop rotates on its next read (at most one 10 s buffer away). */
    private suspend fun awaitLastGaspRotation() {
        val deadline = android.os.SystemClock.elapsedRealtime() + LAST_GASP_ROTATION_WAIT_MS
        while (forceRotateRequested && isRecording && android.os.SystemClock.elapsedRealtime() < deadline) {
            delay(250)
        }
        delay(500) // let the closed chunk's WAV header be finalized and leave the in-flight set
    }

    /**
     * Battery about to run out: close the chunk early and hand it to the phone, once per
     * threshold crossing. Checked on the 15 s mic-health tick; the battery is only read on
     * that tick once it is already low, so this costs nothing the rest of the day.
     */
    private fun maybeLastGaspHandOff(nowMs: Long) {
        if (!RecorderSettings.isPhoneRelayEnabled(this)) return
        var level = lastBatteryLevel
        var charging = lastBatteryCharging
        if (LastGaspRelayPolicy.shouldFastPoll(level, charging)) {
            runCatching {
                val bm = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
                level = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                charging = bm.isCharging
            }
        }
        val decision = LastGaspRelayPolicy.evaluate(level, charging, lastGaspHandledThreshold)
        lastGaspHandledThreshold = decision.handledThreshold
        val threshold = decision.firedThreshold
        if (threshold != null) {
            val chunkAgeMs = nowMs - activeChunkStartedAtMs
            val rotate = isRecording && activeChunkStartedAtMs > 0L && LastGaspRelayPolicy.shouldRotate(chunkAgeMs)
            AppLog.w(
                TAG,
                "🪫 Last gasp at $level% (threshold $threshold%): " +
                    (if (rotate) "closing the ${chunkAgeMs / 1000}s chunk early and " else "") +
                    "handing pending audio to the phone"
            )
            AppLog.recordEvidence(
                "last_gasp_relay",
                JSONObject()
                    .put("battery_percent", level)
                    .put("threshold_percent", threshold)
                    .put("chunk_age_ms", chunkAgeMs)
                    .put("rotate", rotate)
                    .put("pending_files", getRecordings(includeRawRecovery = true).size)
            )
            if (rotate) forceRotateRequested = true
            lastGaspRelayPending = true
            lastGaspRelayReason = "last-gasp-$threshold%"
        }
        if (lastGaspRelayPending) maybeRelayToPhone(lastGaspRelayReason, RelayPassMode.LastGasp)
    }

    private suspend fun relayFinishedRecordingsToPhone(
        reason: String,
        maxFiles: Int,
        charging: Boolean,
        mode: RelayPassMode = RelayPassMode.Routine
    ) {
        val relay = PhoneRelay(this)
        val node = relay.readyPhone() ?: run {
            if (mode == RelayPassMode.LastGasp) AppLog.w(TAG, "Last gasp ($reason): no ready phone in range; recordings stay on the watch")
            return
        }
        if (mode == RelayPassMode.StartupCatchUp) startupRelayCatchUpPending = false
        recordingUploadMutex.withLock {
            deleteStaleRelayEncodes()
            var relayed = 0
            var heldByPhone = 0
            var attempted = 0
            // Newest first: what just happened is what the user is most likely to want.
            val ordered = PhoneRelayPolicy.relayOrder(
                getRecordings(includeRawRecovery = true), { it.name }, { it.lastModified() }, mode, processStartedAtMs
            )
            for (source in ordered) {
                if (attempted >= maxFiles) break
                val now = System.currentTimeMillis()
                if (!PhoneRelayPolicy.eligible(
                        now, source.lastModified(), charging, phoneRelayRetryNotBefore[source.name] ?: 0L,
                        mode, processStartedAtMs
                    )
                ) continue
                val ready = prepareRecordingForRelay(source) ?: continue
                attempted++
                totalUploadsAttempted++
                val outcome = relay.handOff(node, ready, awaitDriveConfirmation = mode != RelayPassMode.LastGasp)
                if (outcome == PhoneRelay.HandOff.HeldByPhone && mode == RelayPassMode.LastGasp) {
                    // Safe on the phone, which uploads it by itself; a later pass deletes this copy.
                    heldByPhone++
                    lastUploadStatus = "PHONE HOLDS ${ready.name}"
                    continue
                }
                if (outcome != PhoneRelay.HandOff.Verified) {
                    // One stuck file must not block the ones behind it on later passes.
                    phoneRelayRetryNotBefore[source.name] = now + PhoneRelayPolicy.RETRY_AFTER_FAILURE_MS
                    lastUploadStatus = "PHONE RELAY pending ${ready.name}"
                    continue
                }
                phoneRelayRetryNotBefore.remove(source.name)
                // The phone has confirmed this exact file verified in Drive.
                if (ready.exists() && !ready.delete()) break
                relayed++
                totalUploadsSucceeded++
                lastMicUploadCompletedMs = System.currentTimeMillis()
                uploadContinuityPrefs.edit()
                    .putLong(KEY_LAST_MIC_UPLOAD_COMPLETED_MS, lastMicUploadCompletedMs).apply()
                lastUploadStatus = "OK ${ready.name} via phone"
                writeBridgeStatus("phone-relay-file-finished")
            }
            if (relayed > 0) AppLog.i(TAG, "Phone relay ($reason): $relayed recording(s) verified in Drive via the phone")
            if (heldByPhone > 0) AppLog.i(TAG, "Phone relay ($reason): $heldByPhone recording(s) now held by the phone")
        }
    }

    private suspend fun prepareManualRecording(source: File): File? {
        if (!source.exists()) return null
        if (source.extension.equals("m4a", true)) return source.takeIf(::isValidAacContainer)
        val existingAac = File(getChunkDir(), "chunk_${ManualRecordingDrain.timestampOf(source)}.m4a")
        if (existingAac.exists() && isValidAacContainer(existingAac)) {
            deleteDurablePcmSnapshot(source, "matching-aac-manual-upload")
            return existingAac
        }
        val recovery = interruptedAudioRecoveryCandidates().find { it.pcmFile == source } ?: return null
        // Interrupted capture can have a zero/stale WAV header. Repair from delivered bytes first.
        if (!finalizeDurablePcmSnapshot(source, recovery.pcmBytes)) return null
        inFlightDurableChunkSnapshots += source.absolutePath
        try {
            uploadEncodedPcmChunk(source, recovery.pcmBytes, recovery.chunkStartTime,
                recovery.chunkNumber, false, recovery.finalChunk, forceUpload = true)
            val encoded = File(getChunkDir(), "chunk_${ManualRecordingDrain.timestampOf(source)}.m4a")
            return encoded.takeIf { it.exists() && isValidAacContainer(it) }
                ?: source.takeIf { it.exists() }
        } finally {
            inFlightDurableChunkSnapshots.remove(source.absolutePath)
        }
    }

    fun testDriveConnection() {
        if (driveCheckRunning) {
            AppLog.d(TAG, "Drive test already running")
            return
        }
        driveCheckRunning = true
        lastDriveStatus = "Testing..."
        writeBridgeStatus("drive-test-started")
        scope.launch {
            val ok = withSerializedDriveOperation("drive-test") {
                driveUploader.testConnection()
            }
            lastDriveStatus = if (ok) "OK" else "FAILED"
            if (!ok) lastUnexpectedStatus = "Drive connection test failed"
            writeBridgeStatus(if (ok) "drive-test-ok" else "drive-test-failed")
            driveCheckRunning = false
        }
    }

    fun refreshAgentFaceFromDriveNow() {
        syncAgentFaceFromDrive(force = true)
    }

    fun refreshHealthTrackingPermissions() {
        AppLog.i(TAG, "Refreshing health trackers after permission change")
        refreshForegroundServiceType()
        healthMetricsTracker.refreshPermissions(currentAdaptiveBatteryPlan(), resetSamsungBackoff = true)
        uploadHealthMetrics()
        writeBridgeStatus("health-permissions-refreshed")
    }

    fun getUploadSummary(): String {
        val pending = getRecordings().size
        val recovery = interruptedAudioRecoveryCandidates().size
        val mb = String.format("%.1f", getStorageUsed() / 1024.0 / 1024.0)
        val running = if (pendingUploadRunning) " · uploading" else ""
        return "Uploads: $totalUploadsSucceeded ok / $totalUploadsFailed failed / $totalUploadsAttempted tried\n" +
            "Mic uploaded: ${formatElapsedSince(lastMicUploadCompletedMs)}\n" +
            "Local: $pending ready · $recovery recovery · $mb MB$running\nLast: $lastUploadStatus" +
            (ManualRecordingUploadWorker.summary(this)?.let { "\nUpload now: $it" } ?: "")
    }

    private fun formatElapsedSince(atMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        if (atMs <= 0L) return "never"
        val elapsedMs = nowMs - atMs
        if (elapsedMs < 0L) return "just now"
        val minutes = elapsedMs / 60_000L
        if (minutes < 1L) return "just now"
        if (minutes < 60L) return "${minutes}m ago"
        val hours = minutes / 60L
        val remainingMinutes = minutes % 60L
        if (hours < 24L) {
            return if (remainingMinutes == 0L) {
                "${hours}h ago"
            } else {
                "${hours}h ${remainingMinutes}m ago"
            }
        }
        val days = hours / 24L
        val remainingHours = hours % 24L
        return if (remainingHours == 0L) {
            "${days}d ago"
        } else {
            "${days}d ${remainingHours}h ago"
        }
    }

    fun getHealthSummary(): String {
        val uptimeMin = if (recordingStartTime > 0) (System.currentTimeMillis() - recordingStartTime) / 60000 else 0
        val health = healthMetricsStore.latest().toSummary()
        val pending = healthMetricsStore.pendingSummary()
        val healthBacklog = "${pending.batches} batch · ${pending.bytes / 1024} KB"
        return "Drive: $lastDriveStatus\nChunks: $totalChunks total, $chunksWithVoice voice, $chunksWithoutVoice no voice\nHealth: $health\nHealth upload: $lastHealthUploadStatus · $healthBacklog\nRead errors: $totalReadErrors · up ${uptimeMin}m\nBridge: files/status/clawhark_status.json"
    }

    /**
     * Encodes a durable PCM WAV snapshot to AAC and writes an M4A file using MediaCodec + MediaMuxer.
     */
    private suspend fun encodePcmWavToAac(
        pcmFile: File,
        pcmBytes: Long,
        outputFile: File,
        force: Boolean,
        batteryTrickle: Boolean
    ): File? {
        AppLog.d(TAG, "AAC encode: ${pcmBytes / 1024}KB PCM from ${pcmFile.name} → ${outputFile.name}")
        val encodeStart = System.currentTimeMillis()
        outputFile.parentFile?.mkdirs()
        outputFile.delete()
        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var encodeCompleted = false
        var failure: Exception? = null
        aacEncodeInFlight = true
        aacEncodeStartedAtMs = encodeStart
        lastAacEncodeStatus = "encoding:${pcmFile.name}"
        lastAacEncodeDeferredForPower = false

        try {
            if (!canContinueAacEncoding(force, batteryTrickle)) {
                throw AacEncodingPowerDeferredException("AAC power policy does not permit encoding")
            }
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, AAC_BIT_RATE)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
            }

            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            AppLog.d(TAG, "MediaCodec encoder started")

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var trackIndex = -1

            val bufferInfo = MediaCodec.BufferInfo()
            var remainingPcmBytes = pcmBytes
            var inputDone = false
            var outputDone = false
            val timeoutUs = 10_000L
            var presentationTimeUs = 0L
            var nextChargingCheckAtMs = 0L
            val scratch = ByteArray(16 * 1024)

            pcmFile.inputStream().use { input ->
                val skipped = input.skip(PCM_WAV_HEADER_BYTES.toLong())
                if (skipped != PCM_WAV_HEADER_BYTES.toLong()) {
                    throw IllegalStateException("PCM WAV header missing from ${pcmFile.name}")
                }

                while (!outputDone) {
                    currentCoroutineContext().ensureActive()
                    val nowElapsedMs = android.os.SystemClock.elapsedRealtime()
                    if (nowElapsedMs >= nextChargingCheckAtMs) {
                        if (!canContinueAacEncoding(force, batteryTrickle)) {
                            throw AacEncodingPowerDeferredException("AAC power conditions changed during encode")
                        }
                        nextChargingCheckAtMs =
                            nowElapsedMs + RecoveryEncodingPolicy.CHARGING_POLL_INTERVAL_MS
                    }
                    // Feed input
                    if (!inputDone) {
                        val inputIndex = codec.dequeueInputBuffer(timeoutUs)
                        if (inputIndex >= 0) {
                            val inputBuffer = codec.getInputBuffer(inputIndex)!!
                            if (remainingPcmBytes <= 0) {
                                codec.queueInputBuffer(inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                inputBuffer.clear()
                                val maxSize = minOf(
                                    inputBuffer.capacity(),
                                    remainingPcmBytes.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                                )
                                var bytesRead = 0
                                while (bytesRead < maxSize) {
                                    val read = input.read(scratch, 0, minOf(scratch.size, maxSize - bytesRead))
                                    if (read <= 0) break
                                    inputBuffer.put(scratch, 0, read)
                                    bytesRead += read
                                }

                                if (bytesRead <= 0) {
                                    codec.queueInputBuffer(inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    inputDone = true
                                } else {
                                    val pts = presentationTimeUs
                                    // 16-bit mono: each sample = 2 bytes, 16000 samples/sec
                                    presentationTimeUs += (bytesRead.toLong() * 1_000_000L) / (SAMPLE_RATE * 2)
                                    codec.queueInputBuffer(inputIndex, 0, bytesRead, pts, 0)
                                    remainingPcmBytes -= bytesRead
                                }
                            }
                        }
                    }

                    // Drain output
                    val outputIndex = codec.dequeueOutputBuffer(bufferInfo, timeoutUs)
                    when {
                        outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val newFormat = codec.outputFormat
                            trackIndex = muxer.addTrack(newFormat)
                            muxer.start()
                            muxerStarted = true
                            AppLog.d(TAG, "Muxer started, track=$trackIndex format=$newFormat")
                        }
                        outputIndex >= 0 -> {
                            val outputBuffer = codec.getOutputBuffer(outputIndex)!!
                            if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                                bufferInfo.size = 0
                            }
                            if (bufferInfo.size > 0 && muxerStarted) {
                                outputBuffer.position(bufferInfo.offset)
                                outputBuffer.limit(bufferInfo.offset + bufferInfo.size)
                                muxer.writeSampleData(trackIndex, outputBuffer, bufferInfo)
                            }
                            codec.releaseOutputBuffer(outputIndex, false)
                            if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                                outputDone = true
                            }
                        }
                    }
                }
            }

            encodeCompleted = muxerStarted && trackIndex >= 0 && outputDone
        } catch (e: Exception) {
            failure = e
        } finally {
            try {
                codec?.stop()
            } catch (_: Exception) {
            }
            try {
                codec?.release()
            } catch (_: Exception) {
            }
            try {
                if (muxerStarted) muxer?.stop()
            } catch (_: Exception) {
            }
            try {
                muxer?.release()
            } catch (_: Exception) {
            }
        }

        val elapsed = System.currentTimeMillis() - encodeStart
        lastAacEncodeDurationMs = elapsed
        lastAacEncodeCompletedAtMs = System.currentTimeMillis()
        aacEncodeInFlight = false
        if (failure is CancellationException) {
            outputFile.delete()
            throw failure
        }
        if (failure is AacEncodingPowerDeferredException) {
            lastAacEncodeDeferredForPower = true
            aacEncodeUnplugCancellations++
            lastAacEncodeStatus = "deferred-power-policy:${pcmFile.name}"
            outputFile.delete()
            AppLog.i(
                TAG,
                "AAC encode stopped after power conditions became unsafe; preserved ${pcmFile.name}"
            )
            AppLog.recordEvidence(
                "aac_encode_deferred_unplugged",
                JSONObject()
                    .put("source", pcmFile.name)
                    .put("duration_ms", elapsed)
                    .put("temporary_deleted", !outputFile.exists())
                    .put("source_preserved", pcmFile.exists())
                    .put("battery_trickle", batteryTrickle)
                    .put("cancellation_count", aacEncodeUnplugCancellations)
            )
            return null
        }
        if (failure != null || !encodeCompleted || !isValidAacContainer(outputFile)) {
            lastAacEncodeStatus = "failed:${failure?.javaClass?.simpleName ?: "invalid_container"}"
            AppLog.e(TAG, "AAC encode FAILED or produced an invalid container", failure)
            outputFile.delete()
            AppLog.recordEvidence(
                "aac_encode_failed",
                JSONObject()
                    .put("source", pcmFile.name)
                    .put("duration_ms", elapsed)
                    .put("error", failure?.javaClass?.simpleName ?: "invalid_container")
            )
            return null
        }

        val ratio = if (pcmBytes > 0 && outputFile.length() > 0L) {
            String.format(Locale.US, "%.1fx", pcmBytes.toFloat() / outputFile.length())
        } else {
            "?"
        }
        lastAacEncodeStatus = "completed:${outputFile.name}"
        AppLog.i(
            TAG,
            "AAC encode done: ${pcmBytes / 1024}KB → ${outputFile.length() / 1024}KB " +
                "($ratio compression) in ${elapsed}ms"
        )
        return outputFile
    }

    private fun isValidAacContainer(file: File): Boolean {
        if (!file.isFile || file.length() < 1024L) return false
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            var audioTrack = -1
            for (index in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)
                if (mime?.startsWith("audio/") == true) {
                    audioTrack = index
                    break
                }
            }
            if (audioTrack < 0) return false
            extractor.selectTrack(audioTrack)
            extractor.sampleTime >= 0L
        } catch (e: Exception) {
            AppLog.w(TAG, "AAC container validation failed for ${file.name}: ${e.message}")
            false
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun isBatteryChargingNow(): Boolean = runCatching {
        getSystemService(BatteryManager::class.java).isCharging
    }.getOrDefault(lastBatteryCharging)

    private fun canContinueAacEncoding(force: Boolean, batteryTrickle: Boolean): Boolean {
        return RecoveryEncodingPolicy.canContinue(
            charging = isBatteryChargingNow(),
            force = force,
            batteryTrickle = batteryTrickle,
            pressure = currentAdaptiveBatteryPlan().pressure,
            batteryPercent = lastBatteryLevel
        )
    }

    private suspend fun recordLoop(readBufferSamples: Int, sessionGeneration: Long) {
        val byteBuffer = ByteArray(readBufferSamples * 2)
        var chunkStartTime = System.currentTimeMillis()
        var hasVoiceInChunk = false
        var chunkNumber = 0
        var chunkPcmBytes = 0L
        var chunkFile: File? = null
        var chunkOutput: FileOutputStream? = null
        var readsSinceLastLog = 0
        var voiceReadsSinceLastLog = 0
        var silenceReadsSinceLastLog = 0
        var maxAmplSinceLastLog = 0
        var zeroAudioReadsSinceLastNonZero = 0

        // Spool every delivered PCM buffer into a durable WAV snapshot. Voice detection is telemetry only.
        fun closeActiveChunkOutput(reason: String) {
            try {
                chunkOutput?.flush()
                chunkOutput?.close()
            } catch (e: Exception) {
                AppLog.e(TAG, "Failed closing durable PCM snapshot ($reason)", e)
            } finally {
                chunkOutput = null
            }
        }

        fun startNewChunk() {
            chunkStartTime = ManualRecordingUploadWorker.nextCaptureStartMs(System.currentTimeMillis())
            activeChunkStartedAtMs = chunkStartTime
            hasVoiceInChunk = false
            chunkNumber++
            totalChunks++
            chunkPcmBytes = 0L
            val file = createDurablePcmSnapshot(chunkStartTime, chunkNumber, finalChunk = false)
            chunkFile = file
            chunkOutput = file?.let { snapshot ->
                try {
                    FileOutputStream(snapshot, false).also { output ->
                        output.write(pcmWavHeader(0))
                    }
                } catch (e: Exception) {
                    AppLog.e(TAG, "Failed opening durable PCM snapshot: ${snapshot.name}", e)
                    inFlightDurableChunkSnapshots.remove(snapshot.absolutePath)
                    snapshot.delete()
                    null
                }
            }
            if (chunkOutput == null) {
                lastUnexpectedStatus = "Durable PCM snapshot open failed: chunk #$chunkNumber"
                writeBridgeStatus("chunk-snapshot-open-failed")
            }
            AppLog.i(TAG, "▶ New lossless chunk #$chunkNumber")
        }

        fun queueBufferedChunk(finalChunk: Boolean, forceUpload: Boolean = false) {
            val activeFile = chunkFile
            closeActiveChunkOutput(if (finalChunk) "final-chunk" else "chunk-rotation")
            if (chunkPcmBytes > 0 && activeFile != null && activeFile.exists()) {
                if (hasVoiceInChunk) chunksWithVoice++ else chunksWithoutVoice++
                if (!finalizeDurablePcmSnapshot(activeFile, chunkPcmBytes)) {
                    lastUnexpectedStatus = "Durable PCM snapshot finalize failed: chunk #$chunkNumber"
                    writeBridgeStatus(if (finalChunk) "final-chunk-snapshot-failed" else "chunk-snapshot-failed")
                    inFlightDurableChunkSnapshots.remove(activeFile.absolutePath)
                    return
                }
                queueDurablePcmChunkForEncoding(
                    pcmFile = activeFile,
                    pcmBytes = chunkPcmBytes,
                    chunkStartTime = chunkStartTime,
                    chunkNumber = chunkNumber,
                    hasVoice = hasVoiceInChunk,
                    finalChunk = finalChunk,
                    forceUpload = forceUpload
                )
            } else {
                AppLog.d(TAG, if (finalChunk) "Final chunk empty — no PCM delivered" else "Chunk #$chunkNumber empty — no PCM delivered")
                activeFile?.let {
                    inFlightDurableChunkSnapshots.remove(it.absolutePath)
                    it.delete()
                }
            }
            chunkFile = null
            chunkPcmBytes = 0L
        }

        startNewChunk()

        try {
            while (isRecording && sessionGeneration == recordingSessionGeneration) {
                val readBytes = audioRecord?.read(
                    byteBuffer,
                    0,
                    byteBuffer.size,
                    AudioRecord.READ_BLOCKING
                ) ?: -1

                if (readBytes < 0) {
                    if (!isRecording || sessionGeneration != recordingSessionGeneration) break
                    totalReadErrors++
                    val errorName = AudioReadErrorPolicy.errorName(readBytes)
                    AppLog.e(TAG, "AudioRecord.read() returned $errorName — totalReadErrors=$totalReadErrors")
                    if (AudioReadErrorPolicy.shouldRestartRecorder(readBytes)) {
                        AppLog.e(TAG, "$errorName — restarting the AudioRecord instead of spinning on a dead mic")
                        logAudioState()
                        requestAudioRecordRestartFromRecordLoop("read-$errorName chunk=$chunkNumber")
                        break
                    }
                    delay(100)
                    continue
                }

                if (AudioReadErrorPolicy.shouldCountAsSilentMicRead(readBytes)) {
                    zeroAudioReadsSinceLastNonZero++
                    maybeLaunchMicRearm(zeroAudioReadsSinceLastNonZero, chunkNumber)
                    delay(10)
                    continue
                }

                readsSinceLastLog++

                val byteCount = AudioPcmReadPolicy.alignedByteCount(readBytes)
                if (byteCount <= 0) {
                    zeroAudioReadsSinceLastNonZero++
                    maybeLaunchMicRearm(zeroAudioReadsSinceLastNonZero, chunkNumber)
                    delay(10)
                    continue
                }
                if (AudioPcmReadPolicy.hasPartialFrame(readBytes)) {
                    AppLog.w(TAG, "AudioRecord returned odd PCM byte count=$readBytes; preserving aligned $byteCount bytes")
                }
                val maxAmplitude = AudioPcmReadPolicy.diagnosticMaxAmplitude(byteBuffer, byteCount)
                if (maxAmplitude > maxAmplSinceLastLog) maxAmplSinceLastLog = maxAmplitude
                val now = System.currentTimeMillis()

                // Voice activity is logged for status only. It must never drop delivered mic audio.
                if (maxAmplitude > VAD_THRESHOLD) {
                    zeroAudioReadsSinceLastNonZero = 0
                    micRearmAttempts = 0
                    hasVoiceInChunk = true
                    voiceReadsSinceLastLog++
                } else {
                    if (maxAmplitude == 0) {
                        zeroAudioReadsSinceLastNonZero++
                        maybeLaunchMicRearm(zeroAudioReadsSinceLastNonZero, chunkNumber)
                    } else {
                        zeroAudioReadsSinceLastNonZero = 0
                        micRearmAttempts = 0
                    }
                    silenceReadsSinceLastLog++
                }

                val output = chunkOutput
                if (output == null) {
                    AppLog.e(TAG, "No durable PCM snapshot is open for chunk #$chunkNumber")
                    lastUnexpectedStatus = "Durable PCM snapshot missing: chunk #$chunkNumber"
                    writeBridgeStatus("chunk-snapshot-missing")
                    requestAudioRecordRestartFromRecordLoop("chunk-snapshot-missing chunk=$chunkNumber")
                    break
                }
                try {
                    output.write(byteBuffer, 0, byteCount)
                    chunkPcmBytes += byteCount
                } catch (e: Exception) {
                    AppLog.e(TAG, "Durable PCM snapshot write failed for chunk #$chunkNumber", e)
                    lastUnexpectedStatus = "Durable PCM snapshot write failed: chunk #$chunkNumber"
                    writeBridgeStatus("chunk-snapshot-write-failed")
                    requestAudioRecordRestartFromRecordLoop("chunk-snapshot-write-failed chunk=$chunkNumber")
                    break
                }
                totalBytesWritten += byteCount
                maybeAppendMicHeartbeat("audio-read", now)

                val readsPerInterval = ((AUDIO_PROGRESS_LOG_INTERVAL_MS * SAMPLE_RATE) / (1000L * readBufferSamples))
                    .coerceAtLeast(1L)
                    .coerceAtMost(Int.MAX_VALUE.toLong())
                    .toInt()
                if (readsSinceLastLog >= readsPerInterval) {
                    AppLog.d(TAG, "📊 chunk#$chunkNumber: ${chunkPcmBytes/1024}KB PCM spooled, reads=$readsSinceLastLog voice=$voiceReadsSinceLastLog silence=$silenceReadsSinceLastLog maxAmpl=$maxAmplSinceLastLog")
                    readsSinceLastLog = 0; voiceReadsSinceLastLog = 0; silenceReadsSinceLastLog = 0; maxAmplSinceLastLog = 0
                }

                // Chunk rotation
                val forcedRotation = forceRotateRequested
                if (now - chunkStartTime >= CHUNK_DURATION_MS || forcedRotation) {
                    if (forcedRotation) {
                        forceRotateRequested = false
                        AppLog.i(TAG, "⏫ Forced chunk upload requested")
                    }
                    AppLog.i(TAG, "⏰ Chunk #$chunkNumber done (${(now - chunkStartTime)/1000}s). hasVoice=$hasVoiceInChunk pcmSize=${chunkPcmBytes/1024}KB forced=$forcedRotation")

                    queueBufferedChunk(finalChunk = false)

                    writeBridgeStatus(if (forcedRotation) "forced-chunk-rotated" else "chunk-rotated")
                    startNewChunk()
                }
            }
        } finally {
            AppLog.i(TAG, "Record loop ending — finalizing last chunk")
            // Explicit stop already queued durable work; service teardown must only seal PCM.
            queueBufferedChunk(finalChunk = true)
        }
    }

    private fun queueDurablePcmChunkForEncoding(
        pcmFile: File,
        pcmBytes: Long,
        chunkStartTime: Long,
        chunkNumber: Int,
        hasVoice: Boolean,
        finalChunk: Boolean,
        forceUpload: Boolean = false
    ) {
        val pressure = currentAdaptiveBatteryPlan().pressure
        val micCapturing = isRecording && isAudioRecordStarted()
        if (manualUploadRunning || !RecoveryEncodingPolicy.canEncode(pressure, micCapturing, forceUpload)) {
            inFlightDurableChunkSnapshots.remove(pcmFile.absolutePath)
            lastAacEncodeStatus = "deferred:${pressure.name}:${pcmFile.name}"
            AppLog.i(
                TAG,
                "AAC encode deferred to protect microphone/runtime: ${pcmFile.name} " +
                    "pressure=${pressure.name} micCapturing=$micCapturing"
            )
            AppLog.recordEvidence(
                "aac_encode_deferred",
                JSONObject()
                    .put("file", pcmFile.name)
                    .put("bytes", pcmFile.length())
                    .put("battery_pressure", pressure.name)
                    .put("mic_capturing", micCapturing)
                    .put("forced", forceUpload)
            )
            return
        }
        scope.launch {
            uploadEncodedPcmChunk(
                pcmFile = pcmFile,
                pcmBytes = pcmBytes,
                chunkStartTime = chunkStartTime,
                chunkNumber = chunkNumber,
                hasVoice = hasVoice,
                finalChunk = finalChunk,
                forceUpload = forceUpload
            )
        }.invokeOnCompletion {
            inFlightDurableChunkSnapshots.remove(pcmFile.absolutePath)
        }
    }

    private suspend fun uploadEncodedPcmChunk(
        pcmFile: File,
        pcmBytes: Long,
        chunkStartTime: Long,
        chunkNumber: Int,
        hasVoice: Boolean,
        finalChunk: Boolean,
        forceUpload: Boolean,
        batteryTrickle: Boolean = false
    ) {
        chunkEncodeUploadMutex.withLock {
            driveOperationMutex.withLock {
                uploadEncodedPcmChunkLocked(
                    pcmFile = pcmFile,
                    pcmBytes = pcmBytes,
                    chunkStartTime = chunkStartTime,
                    chunkNumber = chunkNumber,
                    hasVoice = hasVoice,
                    finalChunk = finalChunk,
                    forceUpload = forceUpload,
                    batteryTrickle = batteryTrickle
                )
            }
        }
    }

    private suspend fun uploadEncodedPcmChunkLocked(
        pcmFile: File,
        pcmBytes: Long,
        chunkStartTime: Long,
        chunkNumber: Int,
        hasVoice: Boolean,
        finalChunk: Boolean,
        forceUpload: Boolean,
        batteryTrickle: Boolean
    ) {
        val timestamp = ManualRecordingDrain.timestampOf(pcmFile) ?: chunkTimestamp(chunkStartTime)
        val finalizedAac = File(getChunkDir(), "chunk_${timestamp}.m4a")
        val encodingFile = File(getEncodingDir(), finalizedAac.name + ".encoding")
        if (finalizedAac.exists() && isValidAacContainer(finalizedAac)) {
            AppLog.w(TAG, "Recovered finalized AAC already exists; reusing ${finalizedAac.name}")
            deleteDurablePcmSnapshot(pcmFile, "matching-aac-already-finalized")
            queueRecordingFileForUpload(finalizedAac, finalChunk, rawFallback = false, forceUpload = forceUpload)
            return
        }
        finalizedAac.delete()
        val encoded = encodePcmWavToAac(
            pcmFile,
            pcmBytes,
            encodingFile,
            forceUpload,
            batteryTrickle
        )
        if (encoded == null && lastAacEncodeDeferredForPower) {
            AppLog.i(TAG, "Raw WAV retained after charging ended; recovery will resume on the next charge")
            writeBridgeStatus("aac-encode-deferred-unplugged")
            return
        }
        if (encoded == null || !promoteEncodedFile(encoded, finalizedAac)) {
            AppLog.e(TAG, "AAC encoding failed for chunk #$chunkNumber — keeping durable raw WAV fallback")
            val rawFallback = pcmFile.takeIf { it.exists() }
            if (rawFallback == null) {
                lastUnexpectedStatus = "AAC encode failed and raw WAV missing: chunk #$chunkNumber"
                writeBridgeStatus(if (finalChunk) "final-chunk-encode-failed" else "chunk-encode-failed")
                return
            }
            lastUnexpectedStatus = "AAC encode failed; raw WAV preserved: ${rawFallback.name}"
            writeBridgeStatus(if (finalChunk) "final-chunk-raw-wav-preserved" else "chunk-raw-wav-preserved")
            inFlightDurableChunkSnapshots.remove(rawFallback.absolutePath)
            if (forceUpload) {
                queueRecordingFileForUpload(rawFallback, finalChunk, rawFallback = true, forceUpload = true)
            } else {
                AppLog.i(TAG, "Raw WAV retained locally for a later encode recovery; routine upload suppressed")
            }
            return
        }

        deleteDurablePcmSnapshot(pcmFile, "aac-encoded")
        AppLog.i(
            TAG,
            "✅ Chunk finalized: ${finalizedAac.name} (${finalizedAac.length() / 1024}KB, " +
                "hasVoice=$hasVoice final=$finalChunk)"
        )
        queueRecordingFileForUpload(
            recordingFile = finalizedAac,
            finalChunk = finalChunk,
            rawFallback = false,
            forceUpload = forceUpload
        )
    }

    private fun promoteEncodedFile(encoded: File, finalized: File): Boolean {
        if (!isValidAacContainer(encoded)) return false
        return try {
            finalized.parentFile?.mkdirs()
            Files.move(
                encoded.toPath(),
                finalized.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING
            )
            if (!isValidAacContainer(finalized)) {
                finalized.delete()
                false
            } else {
                AppLog.recordEvidence(
                    "aac_promoted",
                    JSONObject().put("file", finalized.name).put("bytes", finalized.length())
                )
                true
            }
        } catch (e: Exception) {
            AppLog.e(TAG, "Could not atomically promote ${encoded.name} to ${finalized.name}", e)
            false
        }
    }

    private fun getEncodingDir(): File = File(getChunkDir(), "inflight").apply { mkdirs() }

    private fun recoverInterruptedAudioArtifacts() {
        // A destroyed service can still be releasing its encoder on an IO thread.
        if (chunkEncodeUploadMutex.isLocked) return
        val encodingDir = getEncodingDir()
        encodingDir.listFiles { file -> file.isFile && file.name.endsWith(".m4a.encoding") }
            ?.forEach { encoding ->
                val finalized = File(getChunkDir(), encoding.name.removeSuffix(".encoding"))
                if (isValidAacContainer(encoding) && promoteEncodedFile(encoding, finalized)) {
                    AppLog.w(TAG, "Recovered completed AAC after interrupted finalization: ${finalized.name}")
                } else {
                    encoding.delete()
                    AppLog.w(TAG, "Discarded incomplete AAC temporary file: ${encoding.name}")
                }
            }

        var pendingRecoveryCount = 0
        getChunkDir().listFiles { file -> file.isFile && file.extension.equals("wav", ignoreCase = true) &&
                file.absolutePath !in inFlightDurableChunkSnapshots }
            ?.sortedBy { it.name }
            ?.forEach { wav ->
                val timestamp = ManualRecordingDrain.timestampOf(wav)
                    ?: return@forEach
                val finalized = File(getChunkDir(), "chunk_${timestamp}.m4a")
                if (finalized.exists() && isValidAacContainer(finalized)) {
                    deleteDurablePcmSnapshot(wav, "recovered-finalized-aac")
                    return@forEach
                }
                val pcmBytes = (wav.length() - PCM_WAV_HEADER_BYTES).coerceAtLeast(0L)
                if (pcmBytes <= 0L) {
                    AppLog.w(TAG, "Preserving invalid/empty WAV for manual inspection: ${wav.name}")
                    return@forEach
                }
                pendingRecoveryCount++
                AppLog.w(
                    TAG,
                    "Preserving interrupted raw WAV until foreground mic is stable: ${wav.name}"
                )
            }
        if (pendingRecoveryCount > 0) {
            lastAacEncodeStatus = "recovery-deferred-until-mic-stable:$pendingRecoveryCount"
            AppLog.recordEvidence(
                "aac_recovery_deferred_until_mic_stable",
                JSONObject()
                    .put("pending_files", pendingRecoveryCount)
                    .put("startup_delay_ms", RecoveryEncodingPolicy.STARTUP_DELAY_MS)
            )
        }
    }

    private fun interruptedAudioRecoveryCandidates(): List<InterruptedAudioRecovery> =
        getChunkDir().listFiles { file ->
            file.isFile &&
                file.extension.equals("wav", ignoreCase = true) &&
                file.absolutePath !in inFlightDurableChunkSnapshots
        }
            ?.sortedBy { it.name }
            ?.mapNotNull { wav ->
                val timestamp = ManualRecordingDrain.timestampOf(wav)
                    ?: return@mapNotNull null
                val finalized = File(getChunkDir(), "chunk_${timestamp}.m4a")
                if (finalized.exists() && isValidAacContainer(finalized)) return@mapNotNull null
                val pcmBytes = (wav.length() - PCM_WAV_HEADER_BYTES).coerceAtLeast(0L)
                if (pcmBytes <= 0L) return@mapNotNull null
                InterruptedAudioRecovery(
                    pcmFile = wav,
                    pcmBytes = pcmBytes,
                    chunkStartTime = runCatching {
                        SimpleDateFormat(if (timestamp.length > 19) "yyyy-MM-dd_HH-mm-ss_SSS"
                            else "yyyy-MM-dd_HH-mm-ss", Locale.US).parse(timestamp)?.time
                    }.getOrNull() ?: wav.lastModified(),
                    chunkNumber = Regex("_(\\d+)\\.wav$")
                        .find(wav.name)
                        ?.groupValues
                        ?.getOrNull(1)
                        ?.toIntOrNull()
                        ?: 0,
                    finalChunk = wav.name.contains("_final_")
                )
            }
            .orEmpty()

    private fun scheduleInterruptedAudioRecovery(reason: String) {
        if (manualUploadRunning || recoveryEncodingScheduleInFlight) return
        val recovery = interruptedAudioRecoveryCandidates().firstOrNull() ?: return
        val now = System.currentTimeMillis()
        val plan = currentAdaptiveBatteryPlan()
        val micCapturing = isRecording && isAudioRecordStarted()
        val backlogAgeMs = (now - recovery.chunkStartTime).coerceAtLeast(0L)
        val lastBatteryAttemptMs = runtimeContinuityPrefs.getLong(
            KEY_LAST_BATTERY_RECOVERY_ENCODE_ATTEMPT_MS,
            0L
        )
        val timeSinceLastBatteryAttemptMs = if (lastBatteryAttemptMs <= 0L) {
            Long.MAX_VALUE
        } else {
            (now - lastBatteryAttemptMs).coerceAtLeast(0L)
        }
        if (!RecoveryEncodingPolicy.canEncode(
                pressure = plan.pressure,
                micCapturing = micCapturing,
                batteryPercent = lastBatteryLevel,
                backlogAgeMs = backlogAgeMs,
                timeSinceLastBatteryAttemptMs = timeSinceLastBatteryAttemptMs
            )
        ) {
            lastAacEncodeStatus = "recovery-deferred:${plan.pressure.name}:${recovery.pcmFile.name}"
            AppLog.i(
                TAG,
                "AAC recovery deferred for '$reason': ${recovery.pcmFile.name} " +
                    "pressure=${plan.pressure.name} micCapturing=$micCapturing " +
                    "battery=$lastBatteryLevel ageMs=$backlogAgeMs " +
                    "batteryCooldownMs=$timeSinceLastBatteryAttemptMs"
            )
            return
        }

        recoveryEncodingScheduleInFlight = true
        inFlightDurableChunkSnapshots += recovery.pcmFile.absolutePath
        lastAacEncodeStatus = "recovery-waiting:${recovery.pcmFile.name}"
        AppLog.recordEvidence(
            "aac_recovery_scheduled",
            JSONObject()
                .put("file", recovery.pcmFile.name)
                .put("bytes", recovery.pcmFile.length())
                .put("reason", reason)
                .put("delay_ms", RecoveryEncodingPolicy.STARTUP_DELAY_MS)
        )
        scope.launch {
            delay(RecoveryEncodingPolicy.STARTUP_DELAY_MS)
            val delayedPlan = currentAdaptiveBatteryPlan()
            val delayedMicCapturing = isRecording && isAudioRecordStarted()
            val delayedNow = System.currentTimeMillis()
            val delayedBacklogAgeMs =
                (delayedNow - recovery.chunkStartTime).coerceAtLeast(0L)
            val delayedLastBatteryAttemptMs = runtimeContinuityPrefs.getLong(
                KEY_LAST_BATTERY_RECOVERY_ENCODE_ATTEMPT_MS,
                0L
            )
            val delayedTimeSinceBatteryAttemptMs = if (delayedLastBatteryAttemptMs <= 0L) {
                Long.MAX_VALUE
            } else {
                (delayedNow - delayedLastBatteryAttemptMs).coerceAtLeast(0L)
            }
            if (!RecoveryEncodingPolicy.canEncode(
                    pressure = delayedPlan.pressure,
                    micCapturing = delayedMicCapturing,
                    batteryPercent = lastBatteryLevel,
                    backlogAgeMs = delayedBacklogAgeMs,
                    timeSinceLastBatteryAttemptMs = delayedTimeSinceBatteryAttemptMs
                )
            ) {
                lastAacEncodeStatus =
                    "recovery-deferred:${delayedPlan.pressure.name}:${recovery.pcmFile.name}"
                AppLog.i(
                    TAG,
                    "AAC recovery remained deferred after startup delay: ${recovery.pcmFile.name} " +
                        "pressure=${delayedPlan.pressure.name} micCapturing=$delayedMicCapturing"
                )
                return@launch
            }
            val batteryTrickle = delayedPlan.pressure != BatteryPressure.Charging
            if (batteryTrickle) {
                runtimeContinuityPrefs.edit()
                    .putLong(KEY_LAST_BATTERY_RECOVERY_ENCODE_ATTEMPT_MS, delayedNow)
                    .apply()
                AppLog.recordEvidence(
                    "aac_recovery_battery_trickle_started",
                    JSONObject()
                        .put("file", recovery.pcmFile.name)
                        .put("bytes", recovery.pcmFile.length())
                        .put("battery_percent", lastBatteryLevel)
                        .put("backlog_age_ms", delayedBacklogAgeMs)
                        .put("cooldown_ms", RecoveryEncodingPolicy.BATTERY_TRICKLE_COOLDOWN_MS)
                )
            }
            uploadEncodedPcmChunk(
                pcmFile = recovery.pcmFile,
                pcmBytes = recovery.pcmBytes,
                chunkStartTime = recovery.chunkStartTime,
                chunkNumber = recovery.chunkNumber,
                hasVoice = false,
                finalChunk = recovery.finalChunk,
                forceUpload = false,
                batteryTrickle = batteryTrickle
            )
        }.invokeOnCompletion {
            inFlightDurableChunkSnapshots.remove(recovery.pcmFile.absolutePath)
            recoveryEncodingScheduleInFlight = false
            if (isRecording && isAudioRecordStarted()) {
                scheduleInterruptedAudioRecovery("previous-recovery-finished")
            }
        }
    }

    private fun queueRecordingFileForUpload(
        recordingFile: File,
        finalChunk: Boolean,
        rawFallback: Boolean,
        forceUpload: Boolean
    ) {
        if (manualUploadRunning) return
        val now = System.currentTimeMillis()
        val adaptivePlan = currentAdaptiveBatteryPlan(now)
        val recordingUploadIntervalMs = AdaptiveBatteryCadencePolicy.intervalMs(
            adaptivePlan,
            AdaptiveBatteryWork.RecordingUpload
        )
        val shouldUploadNow = IntervalThrottlePolicy.shouldRun(
            force = forceUpload,
            nowMs = now,
            lastAtMs = lastRecordingUploadMs,
            intervalMs = recordingUploadIntervalMs
        )
        if (shouldUploadNow) {
            uploadPendingRecordings(
                force = forceUpload,
                reason = when {
                    rawFallback && finalChunk -> "final-raw-recording-upload"
                    rawFallback -> "raw-recording-upload-window"
                    finalChunk -> "final-recording-upload"
                    else -> "recording-upload-window"
                }
            )
            return
        }

        lastUploadStatus = "DEFERRED ${recordingFile.name}"
        AppLog.i(
            TAG,
            "☁️ Upload deferred for battery life: ${recordingFile.name} " +
                "(${recordingFile.length() / 1024}KB); " +
                "adaptive interval=${recordingUploadIntervalMs / 60000}m " +
                "pressure=${adaptivePlan.pressure}"
        )
        writeBridgeStatus(if (rawFallback) "raw-recording-upload-deferred" else "recording-upload-deferred")
    }

    private fun chunkTimestamp(chunkStartTime: Long): String {
        return SimpleDateFormat("yyyy-MM-dd_HH-mm-ss_SSS", Locale.US).format(Date(chunkStartTime))
    }

    private fun createDurablePcmSnapshot(
        chunkStartTime: Long,
        chunkNumber: Int,
        finalChunk: Boolean
    ): File? {
        val timestamp = chunkTimestamp(chunkStartTime)
        val suffix = if (finalChunk) "final" else "capture"
        val file = File(getChunkDir(), "chunk_${timestamp}_${suffix}_${chunkNumber}.wav")
        inFlightDurableChunkSnapshots += file.absolutePath
        return file
    }

    private fun finalizeDurablePcmSnapshot(snapshot: File, pcmBytes: Long): Boolean {
        return try {
            if (pcmBytes > Int.MAX_VALUE - 36L) {
                throw IllegalStateException("PCM chunk too large for WAV header: $pcmBytes")
            }
            RandomAccessFile(snapshot, "rw").use { file ->
                file.seek(0)
                file.write(pcmWavHeader(pcmBytes.toInt()))
            }
            AppLog.i(TAG, "Durable PCM snapshot queued: ${snapshot.name} (${snapshot.length() / 1024}KB)")
            true
        } catch (e: Exception) {
            AppLog.e(TAG, "Durable PCM snapshot finalize failed: ${snapshot.name}", e)
            // The delivered PCM is still recoverable even if rewriting its header failed.
            false
        }
    }

    private fun deleteDurablePcmSnapshot(snapshot: File?, reason: String) {
        if (snapshot == null) return
        inFlightDurableChunkSnapshots.remove(snapshot.absolutePath)
        if (snapshot.exists() && snapshot.delete()) {
            AppLog.d(TAG, "Durable PCM snapshot deleted after $reason: ${snapshot.name}")
        }
    }

    private fun writePcmWavFallback(pcmData: ByteArray, outputFile: File): File? {
        return try {
            outputFile.outputStream().use { out ->
                out.write(pcmWavHeader(pcmData.size))
                out.write(pcmData)
            }
            AppLog.i(TAG, "Raw WAV fallback preserved: ${outputFile.name} (${outputFile.length()/1024}KB)")
            outputFile
        } catch (e: Exception) {
            AppLog.e(TAG, "Raw WAV fallback write failed", e)
            outputFile.delete()
            null
        }
    }

    private fun pcmWavHeader(pcmBytes: Int): ByteArray {
        val header = ByteArray(PCM_WAV_HEADER_BYTES)
        fun putAscii(offset: Int, value: String) {
            value.toByteArray(Charsets.US_ASCII).copyInto(header, destinationOffset = offset)
        }
        fun putLeInt(offset: Int, value: Int) {
            header[offset] = (value and 0xFF).toByte()
            header[offset + 1] = (value shr 8 and 0xFF).toByte()
            header[offset + 2] = (value shr 16 and 0xFF).toByte()
            header[offset + 3] = (value shr 24 and 0xFF).toByte()
        }
        fun putLeShort(offset: Int, value: Int) {
            header[offset] = (value and 0xFF).toByte()
            header[offset + 1] = (value shr 8 and 0xFF).toByte()
        }

        val channels = 1
        val bitsPerSample = 16
        val blockAlign = channels * bitsPerSample / 8
        val byteRate = SAMPLE_RATE * blockAlign
        putAscii(0, "RIFF")
        putLeInt(4, pcmBytes + 36)
        putAscii(8, "WAVE")
        putAscii(12, "fmt ")
        putLeInt(16, 16)
        putLeShort(20, 1)
        putLeShort(22, channels)
        putLeInt(24, SAMPLE_RATE)
        putLeInt(28, byteRate)
        putLeShort(32, blockAlign)
        putLeShort(34, bitsPerSample)
        putAscii(36, "data")
        putLeInt(40, pcmBytes)
        return header
    }

    private fun logPeriodicStatus() {
        val now = System.currentTimeMillis()
        if (maybeRestartInactiveAudioRecord("periodic-status")) {
            maybeAppendMicHeartbeat("periodic-status", now)
            return
        }
        maybeAppendMicHeartbeat("periodic-status", now)
        maybeLastGaspHandOff(now)

        if (!IntervalThrottlePolicy.shouldRun(
                force = false,
                nowMs = now,
                lastAtMs = lastRoutineMaintenanceMs,
                intervalMs = ROUTINE_MAINTENANCE_INTERVAL_MS
            )
        ) return
        lastRoutineMaintenanceMs = now

        logBatteryStatus("periodic-status")
        val latestHealth = healthMetricsStore.refreshLatestFreshness(now)
        healthMetricsTracker.refreshAdaptiveBatteryPlan(currentAdaptiveBatteryPlan(now))
        maybeRefreshHealthTrackersForRuntime(latestHealth, now)
        scheduleInterruptedAudioRecovery("runtime-maintenance")
        uploadHealthMetrics()
        uploadPendingRecordings(reason = "periodic-status")
        syncAgentFaceFromDrive()
        val fullSnapshotDue = IntervalThrottlePolicy.shouldRun(
                force = false,
                nowMs = now,
                lastAtMs = lastPeriodicStatusSnapshotMs,
                intervalMs = STATUS_SNAPSHOT_INTERVAL_MS
            )
        if (!fullSnapshotDue) {
            // Keep watchdog truth fresher than its stale threshold without emitting the full
            // 15-minute diagnostic snapshot or touching Drive every mic-health tick.
            writeBridgeStatus("runtime-maintenance")
            return
        }
        lastPeriodicStatusSnapshotMs = now

        val uptimeMin = (now - recordingStartTime) / 60000
        val localFiles = getRecordings().size
        val localMB = String.format("%.1f", getStorageUsed() / 1024.0 / 1024.0)
        AppLog.i(TAG, "═══ STATUS (${uptimeMin}m uptime) ═══")
        AppLog.i(TAG, "  Recording: $isRecording | AudioRecord state: ${audioRecord?.state} recordingState=${audioRecordRecordingState()}")
        AppLog.i(TAG, "  Chunks: $totalChunks total ($chunksWithVoice voice, $chunksWithoutVoice no voice)")
        AppLog.i(TAG, "  PCM captured losslessly: ${totalBytesWritten/1024/1024}MB")
        AppLog.i(TAG, "  Uploads: $totalUploadsSucceeded ok, $totalUploadsFailed failed (of $totalUploadsAttempted)")
        AppLog.i(TAG, "  Local files: $localFiles ($localMB MB)")
        AppLog.i(TAG, "  Read errors: $totalReadErrors")
        AppLog.i(TAG, "  WakeLock held: ${wakeLock?.isHeld}")
        appendRuntimeHealthSnapshot("periodic-status", now, latestHealth)
        AppLog.i(TAG, "  Health: ${latestHealth.toSummary()}; upload=$lastHealthUploadStatus")
        updateNotification(listeningNotificationText())
        writeBridgeStatus("periodic-status")
        logAudioState()
        maybeUploadInvestigationLogs("periodic-status")
    }

    private fun maybeAppendMicHeartbeat(
        reason: String,
        now: Long = System.currentTimeMillis(),
        force: Boolean = false
    ) {
        if (!IntervalThrottlePolicy.shouldRun(
                force = force,
                nowMs = now,
                lastAtMs = lastMicHeartbeatMs,
                intervalMs = MIC_HEARTBEAT_INTERVAL_MS
            )
        ) return
        val micSessionState = MicRecordingMonitor.micSessionState(this, activeAudioSessionId, TAG)
        val micFields = currentMicStatusFields(micSessionState)
        val previousHeartbeatMs = lastMicHeartbeatMs.takeIf { it > 0L }
            ?: runtimeContinuityPrefs.getLong(KEY_LAST_MIC_HEARTBEAT_MS, 0L)
        if (
            previousHeartbeatMs > 0L &&
            now - previousHeartbeatMs > RecorderBatteryLifePolicy.MIC_HEARTBEAT_GAP_DIAGNOSTIC_MS
        ) {
            healthMetricsStore.appendRuntimeGapDiagnostic(
                channel = "mic_heartbeat",
                reason = "mic_heartbeat_resume_after_gap",
                previousAtMs = previousHeartbeatMs,
                atMs = now,
                expectedIntervalMs = MIC_HEARTBEAT_INTERVAL_MS,
                micFields = micFields
            )
        }
        healthMetricsStore.appendMicHeartbeat(
            reason = reason,
            micFields = micFields,
            atMs = now,
            recorderEnabled = RecorderSettings.isRecorderEnabled(this),
            sampleRateHz = SAMPLE_RATE,
            audioReadBufferMs = AUDIO_READ_BUFFER_MS,
            chunkDurationMs = CHUNK_DURATION_MS,
            aacBitRateBps = AAC_BIT_RATE,
            heartbeatIntervalMs = MIC_HEARTBEAT_INTERVAL_MS
        )
        lastMicHeartbeatMs = now
        runtimeContinuityPrefs.edit().putLong(KEY_LAST_MIC_HEARTBEAT_MS, now).apply()
    }

    private fun appendRuntimeHealthSnapshot(
        reason: String,
        now: Long = System.currentTimeMillis(),
        latestHealth: HealthMetricsLatest = healthMetricsStore.refreshLatestFreshness(now)
    ) {
        val micSessionState = MicRecordingMonitor.micSessionState(this, activeAudioSessionId, TAG)
        val snapshotStatus = healthPresentationStatus(
            latestHealth = latestHealth,
            runtime = healthPresentationRuntime(
                healthPending = healthMetricsStore.pendingSummary(),
                wordsToday = currentWordsToday(),
                micSessionState = micSessionState
            )
        )
        val snapshotPayload = runCatching {
            if (::agentFaceStore.isInitialized) agentFaceStore.read() else null
        }.getOrNull()
        healthMetricsStore.appendHealthSnapshot(reason, latestHealth, now, snapshotStatus, snapshotPayload)
        if (reason == "recording-started" && snapshotPayload != null) {
            recordHealthPresentationDecisions(
                latestHealth = latestHealth,
                triggerEvent = reason,
                atMs = now,
                statusOverride = snapshotStatus,
                payloadOverride = snapshotPayload
            )
        }
    }

    private fun maybeRefreshHealthTrackersForRuntime(latestHealth: HealthMetricsLatest, nowMs: Long) {
        val adaptivePlan = currentAdaptiveBatteryPlan(nowMs)
        val decision = HealthRuntimeRecoveryPolicy.decision(
            latest = latestHealth,
            nowMs = nowMs,
            lastRefreshAtMs = lastHealthTrackerRuntimeRefreshMs,
            samsungHeartRateContinuousEnabled = adaptivePlan.keepSamsungHrvEnabled
        )
        if (!decision.shouldRefresh) {
            if (
                !adaptivePlan.keepSamsungHrvEnabled &&
                lastUnexpectedStatus.startsWith("Health tracker runtime refresh: samsung_")
            ) {
                lastUnexpectedStatus = "None"
            }
            return
        }

        lastHealthTrackerRuntimeRefreshMs = nowMs
        val enablePortableHeartRateFallback =
            HealthRuntimeRecoveryPolicy.shouldEnablePortableHeartRateFallback(decision)
        val detail = buildString {
            append(decision.reason ?: "unknown")
            decision.staleMs?.let { append(" stale=${it}ms") }
            if (enablePortableHeartRateFallback) append(" portable_hr_fallback=true")
        }
        lastUnexpectedStatus = "Health tracker runtime refresh: $detail"
        AppLog.w(TAG, "Health tracker runtime refresh requested: $detail")
        healthMetricsStore.appendHealthRuntimeRecovery(
            decision = decision,
            latestHealth = latestHealth,
            atMs = nowMs
        )
        healthMetricsTracker.refreshRuntime(
            enablePortableHeartRateFallback = enablePortableHeartRateFallback,
            adaptivePlan = adaptivePlan
        )
        requestComplicationRefresh()
        writeBridgeStatus("health-runtime-recovery")
    }

    private fun requestAudioRecordRestartFromRecordLoop(reason: String) {
        requestAudioRecordRestart(reason)
    }

    private fun maybeRestartInactiveAudioRecord(reason: String): Boolean {
        val micSessionState = MicRecordingMonitor.micSessionState(this, activeAudioSessionId, TAG)
        return when (MicSessionRecoveryPolicy.action(
            isRecording = isRecording,
            audioRecordStarted = isAudioRecordStarted(),
            audioReadRestartInFlight = audioReadRestartInFlight,
            micSessionState = micSessionState
        )) {
            MicSessionRecoveryPolicy.Action.None -> false
            MicSessionRecoveryPolicy.Action.RestartAudioRecord -> {
                AppLog.e(TAG, "AudioRecord is not actively recording during $reason — restarting mic session")
                lastUnexpectedStatus = "Mic hardware inactive; restarting recorder"
                requestAudioRecordRestart("inactive-audio-record:$reason")
                true
            }
            MicSessionRecoveryPolicy.Action.RequestForegroundRearm -> {
                val recoveryReason = if (micSessionState.silenced) {
                    AppLog.e(
                        TAG,
                        "AudioRecord is recording but Android reports ClawHark's MIC session is silenced during $reason"
                    )
                    "silenced-mic-session:$reason"
                } else {
                    AppLog.e(
                        TAG,
                        "AudioRecord is recording but Android reports no active MIC session during $reason"
                    )
                    "missing-mic-session:$reason"
                }
                // The service is already a microphone FGS, so recycle AudioRecord locally first.
                // A visible rearm is reserved for a denied foreground-service start.
                requestAudioRecordRestart(recoveryReason)
                true
            }
        }
    }

    private fun requestAudioRecordRestart(reason: String) {
        if (capturePauseReason != null) return
        if (audioReadRestartInFlight) {
            AppLog.d(TAG, "AudioRecord restart already in flight; ignoring $reason")
            return
        }

        val delayMs = MicAutoRecoveryPolicy.delayMs(micAutoRecoveryFailures)
        audioReadRestartInFlight = true
        lastMicAutoRecoveryAttemptAtMs = System.currentTimeMillis()
        lastMicAutoRecoveryReason = reason
        lastUnexpectedStatus = "Mic read failed; restarting recorder"
        updateNotification("Mic restart · restoring recorder")
        isRecording = false
        recordingSessionGeneration++
        releaseAudioResources("audio-read-restart:$reason")
        writeBridgeStatus("audio-read-restart")
        AppLog.recordEvidence(
            "mic_auto_recovery_scheduled",
            JSONObject()
                .put("reason", reason)
                .put("consecutive_failures", micAutoRecoveryFailures)
                .put("delay_ms", delayMs)
        )

        Handler(Looper.getMainLooper()).postDelayed({
            if (!foregroundSessionStarted || capturePauseReason != null || !RecorderSettings.isRecorderEnabled(this)) {
                AppLog.i(TAG, "AudioRecord restart canceled while capture is inactive")
                audioReadRestartInFlight = false
                return@postDelayed
            }
            if (isRecording) {
                AppLog.i(TAG, "AudioRecord restart skipped because recording is already active")
                audioReadRestartInFlight = false
                return@postDelayed
            }

            AppLog.w(TAG, "Restarting AudioRecord after fatal read failure: $reason")
            if (!ensureForegroundSession()) {
                audioReadRestartInFlight = false
                writeBridgeStatus("audio-read-restart-foreground-denied")
                return@postDelayed
            }
            startRecording()
            audioReadRestartInFlight = false
            if (isRecording) {
                val recoveredAfterFailures = micAutoRecoveryFailures
                micAutoRecoveryFailures = 0
                RecorderRecoveryState.clear(this, "automatic-mic-recovery")
                AppLog.recordEvidence(
                    "mic_auto_recovery_succeeded",
                    JSONObject()
                        .put("reason", reason)
                        .put("previous_failures", recoveredAfterFailures)
                        .put("recording_session_generation", recordingSessionGeneration)
                )
                writeBridgeStatus("audio-read-restarted")
                verifyMicRearmResult("audio-read-restarted")
            } else {
                micAutoRecoveryFailures++
                AppLog.recordEvidence(
                    "mic_auto_recovery_failed",
                    JSONObject()
                        .put("reason", reason)
                        .put("consecutive_failures", micAutoRecoveryFailures)
                )
                writeBridgeStatus("audio-read-restart-failed")
                scheduleWatchdog(immediate = true)
                requestAudioRecordRestart("automatic-retry:$reason")
            }
        }, delayMs)
    }

    private fun maybeLaunchMicRearm(zeroAudioReads: Int, chunkNumber: Int) {
        if (zeroAudioReads < ZERO_AUDIO_REARM_READS) return
        if (micRearmInFlight || audioReadRestartInFlight) return
        if (!RecorderSettings.isRecorderEnabled(this)) return
        if (!isOwnMicSilencedBySystem()) {
            if (zeroAudioReads == ZERO_AUDIO_REARM_READS) {
                AppLog.d(TAG, "Zero PCM reads observed, but AudioManager reports mic is not silenced; keeping recorder active")
            }
            return
        }

        val reason = "zero-audio chunk=$chunkNumber reads=$zeroAudioReads"
        AppLog.w(TAG, "Detected all-zero mic stream; recycling AudioRecord locally: $reason")
        requestAudioRecordRestart(reason)
    }

    private fun verifyMicRearmResult(reason: String) {
        Handler(Looper.getMainLooper()).postDelayed({
            if (!isRecording) return@postDelayed
            if (maybeRestartInactiveAudioRecord("$reason verify")) {
                requestComplicationRefresh()
                return@postDelayed
            }
            if (isOwnMicSilencedBySystem()) {
                requestAudioRecordRestart("$reason still-silenced")
                requestComplicationRefresh()
            } else {
                if (
                    lastUnexpectedStatus.contains("Mic stream silent", ignoreCase = true) ||
                    lastUnexpectedStatus.contains("Mic hardware inactive", ignoreCase = true) ||
                    lastUnexpectedStatus.contains("Mic session missing", ignoreCase = true)
                ) {
                    lastUnexpectedStatus = "None"
                }
                writeBridgeStatus("mic-active")
                requestComplicationRefresh(listOf(RecordingComplicationService::class.java))
                AppLog.recordEvidence(
                    "mic_active_complication_refreshed",
                    JSONObject().put("reason", reason)
                )
            }
        }, MIC_REARM_VERIFY_DELAY_MS)
    }

    private fun isOwnMicSilencedBySystem(): Boolean {
        return MicRecordingMonitor.isMicSessionSilenced(this, activeAudioSessionId, TAG)
    }

    private fun currentAdaptiveBatteryPlan(nowMs: Long = System.currentTimeMillis()): AdaptiveBatteryPlan {
        val batteryLevel = lastBatteryLevel.takeIf { it in 0..100 }
        val actionableDrain = BatteryDrainConfidencePolicy.actionableDrainPercentPerHour(
            drainPercentPerHour = lastBatteryDrainPerHour,
            observedDischargeMs = lastBatteryObservedDischargeMs,
            observedDrainPercent = lastBatteryObservedDrainPercent
        )
        val status = ClawHarkStatus(
            recording = isRecording,
            pendingChunks = getRecordings().size,
            recorderEnabled = RecorderSettings.isRecorderEnabled(this),
            micFields = currentMicStatusFields(),
            batteryFields = StatusBatteryFields(
                batteryLevel = batteryLevel,
                batteryCharging = lastBatteryCharging,
                batteryDrainPercentPerHour = actionableDrain.takeIf { batteryLevel != null }
            )
        )
        val agentPriority = runCatching {
            if (::agentFaceStore.isInitialized) {
                agentFaceStore.read().rootEffectivePriority(nowMs)
            } else {
                DynamicFacePriority.DEFAULT_AGENT_PRIORITY
            }
        }.getOrDefault(DynamicFacePriority.DEFAULT_AGENT_PRIORITY)

        return AdaptiveBatteryGovernor.plan(
            status = status,
            agentEffectivePriority = agentPriority,
            healthMonitoringEnabled = RecorderSettings.isHealthMonitoringEnabled(this)
        )
    }

    private fun currentMicStatusFields(
        micSessionState: MicRecordingMonitor.MicSessionState? = null
    ): StatusMicFields {
        val observedMicSession = micSessionState ?: MicRecordingMonitor.micSessionState(this, activeAudioSessionId, TAG)
        val audioRecordRecordingState = audioRecordRecordingState()
        val audioRecordActive = isRecording && audioRecordRecordingState == AudioRecord.RECORDSTATE_RECORDING
        return StatusMicFields(
            micSilencedBySystem = observedMicSession.silenced,
            audioSessionId = activeAudioSessionId,
            recordingStartedMs = recordingStartTime,
            totalChunks = totalChunks,
            chunksWithVoice = chunksWithVoice,
            chunksWithoutVoice = chunksWithoutVoice,
            readErrors = totalReadErrors,
            recorderServiceRecording = isRecording,
            audioRecordRecordingState = audioRecordRecordingState,
            audioRecordActive = audioRecordActive,
            micHardwareActive = isMicHardwareActive(observedMicSession),
            micSessionPresent = observedMicSession.present,
            micSessionActive = observedMicSession.active,
            micSessionObservable = observedMicSession.observable,
            micRearmAttempts = micRearmAttempts,
            micRearmInFlight = micRearmInFlight,
            audioReadRestartInFlight = audioReadRestartInFlight
        )
    }

    /**
     * "Recordings only": with diagnostics upload off nothing but audio goes to Drive. The
     * batches stay on the watch for local inspection, bounded so they cannot grow forever.
     */
    private fun pruneUnsentDiagnostics(nowMs: Long) {
        if (nowMs - lastDiagnosticsPruneMs < DIAGNOSTICS_PRUNE_INTERVAL_MS) return
        lastDiagnosticsPruneMs = nowMs
        val expired = healthMetricsStore.pendingFiles()
            .filter { nowMs - it.lastModified() > DIAGNOSTICS_LOCAL_RETENTION_MS }
        expired.forEach { it.delete() }
        if (expired.isNotEmpty()) {
            AppLog.i(TAG, "Diagnostics upload is off; removed ${expired.size} health batch(es) older than the local retention")
        }
    }

    private fun uploadHealthMetrics(force: Boolean = false) {
        if (!RecorderSettings.isDiagnosticsUploadEnabled(this)) {
            lastHealthUploadStatus = "OFF by setting"
            pruneUnsentDiagnostics(System.currentTimeMillis())
            return
        }
        val now = System.currentTimeMillis()
        val adaptivePlan = currentAdaptiveBatteryPlan(now)
        if (!AdaptiveBatteryCadencePolicy.shouldRun(
                force = force,
                nowMs = now,
                lastAtMs = lastHealthUploadMs,
                plan = adaptivePlan,
                work = AdaptiveBatteryWork.HealthUpload
            )
        ) return
        if (healthUploadRunning) {
            AppLog.d(TAG, "Health upload already running")
            return
        }
        val networkDecision = routineDriveDecision(
            operation = "health_upload",
            work = RoutineDriveWork.Health,
            force = force,
            nowMs = now
        )
        if (!networkDecision.allowed) {
            lastHealthUploadStatus = "DEFERRED ${networkDecision.reason}"
            AppLog.i(TAG, "Health upload deferred by adaptive Drive policy: ${networkDecision.reason}")
            return
        }

        healthUploadRunning = true
        lastHealthUploadMs = now
        writeBridgeStatus("health-upload-started")
        scope.launch {
            var bridgeEvent = "health-upload-finished"
            try {
                val files = healthMetricsStore.rotatePendingForUpload()
                if (files.isEmpty()) {
                    lastHealthUploadStatus = "No health samples"
                    bridgeEvent = "health-upload-idle"
                    return@launch
                }

                var uploaded = 0
                var failedFileName: String? = null
                var failedPath: String? = null
                var uploadedBytes = 0L
                for (file in files) {
                    if (networkDecision.maxMeteredBytes in 1 until Long.MAX_VALUE &&
                        uploadedBytes + file.length() > networkDecision.maxMeteredBytes
                    ) {
                        AppLog.i(TAG, "Health upload paused at persisted metered byte cap")
                        break
                    }
                    val uploadStartedAtMs = System.currentTimeMillis()
                    val sampleTimeMs = healthBatchSampleTimeMs(file.name, uploadStartedAtMs)
                    val targetPath = healthDriveRelativePath(file.name, sampleTimeMs)
                    AppLog.i(TAG, "Health metrics upload target: $targetPath")
                    val ok = withSerializedDriveOperation("health-upload") {
                        driveUploader.uploadHealthFile(file, sampleTimeMs = sampleTimeMs)
                    }
                    appendLatestDriveManifestEvidence(uploadStartedAtMs, operationFilter = "health_upload")
                    recordDriveOutcome("health_upload", ok, if (ok) file.length() else 0L)
                    if (ok) {
                        uploaded++
                        uploadedBytes += file.length()
                        lastHealthUploadedPath = targetPath
                        lastHealthUploadCompletedMs = System.currentTimeMillis()
                        lastHealthFailedPath = null
                        file.delete()
                    } else {
                        failedFileName = file.name
                        failedPath = targetPath
                        lastHealthFailedPath = targetPath
                        break
                    }
                }
                val outcome = healthUploadOutcome(uploaded, failedFileName, failedPath)
                lastHealthUploadStatus = outcome.status
                outcome.unexpectedStatus?.let { lastUnexpectedStatus = it }
                bridgeEvent = outcome.bridgeEvent
                if (failedFileName == null) {
                    AppLog.i(TAG, "Health metrics uploaded: $uploaded batch file(s)")
                } else {
                    scheduleHealthUploadRetrySoon()
                    AppLog.e(TAG, "Health metrics upload incomplete: ${outcome.status}")
                }
            } catch (e: Exception) {
                recordDriveOutcome("health_upload", false)
                lastHealthUploadStatus = "FAILED ${e.message ?: "unknown"}"
                lastUnexpectedStatus = "Health upload failed: ${e.message ?: "unknown"}"
                bridgeEvent = "health-upload-failed"
                scheduleHealthUploadRetrySoon()
                AppLog.e(TAG, "Health upload failed", e)
            } finally {
                healthUploadRunning = false
                writeBridgeStatus(bridgeEvent)
            }
        }
    }

    private fun scheduleHealthUploadRetrySoon(now: Long = System.currentTimeMillis()) {
        val intervalMs = AdaptiveBatteryCadencePolicy.intervalMs(
            currentAdaptiveBatteryPlan(now),
            AdaptiveBatteryWork.HealthUpload
        )
        lastHealthUploadMs = throttleTimestampForRetryDelay(
            nowMs = now,
            intervalMs = intervalMs,
            retryDelayMs = RecorderBatteryLifePolicy.HEALTH_UPLOAD_FAILURE_RETRY_MS
        )
        AppLog.i(
            TAG,
            "Health upload retry eligible in " +
                "${RecorderBatteryLifePolicy.HEALTH_UPLOAD_FAILURE_RETRY_MS / 60000}m"
        )
    }

    private fun scheduleRecordingUploadRetrySoon(now: Long = System.currentTimeMillis()) {
        val intervalMs = AdaptiveBatteryCadencePolicy.intervalMs(
            currentAdaptiveBatteryPlan(now),
            AdaptiveBatteryWork.RecordingUpload
        )
        lastRecordingUploadMs = throttleTimestampForRetryDelay(
            nowMs = now,
            intervalMs = intervalMs,
            retryDelayMs = RecorderBatteryLifePolicy.RECORDING_UPLOAD_FAILURE_RETRY_MS
        )
        AppLog.i(
            TAG,
            "Recording upload retry eligible in " +
                "${RecorderBatteryLifePolicy.RECORDING_UPLOAD_FAILURE_RETRY_MS / 60000}m"
        )
    }

    private fun scheduleRecordingBacklogDrainSoon(now: Long = System.currentTimeMillis()) {
        val intervalMs = AdaptiveBatteryCadencePolicy.intervalMs(
            currentAdaptiveBatteryPlan(now),
            AdaptiveBatteryWork.RecordingUpload
        )
        lastRecordingUploadMs = throttleTimestampForRetryDelay(
            nowMs = now,
            intervalMs = intervalMs,
            retryDelayMs = RecorderBatteryLifePolicy.RECORDING_UPLOAD_BACKLOG_DRAIN_RETRY_MS
        )
        AppLog.i(
            TAG,
            "Recording upload backlog drain eligible in " +
                "${RecorderBatteryLifePolicy.RECORDING_UPLOAD_BACKLOG_DRAIN_RETRY_MS / 1000}s"
        )
    }

    private fun throttleTimestampForRetryDelay(nowMs: Long, intervalMs: Long, retryDelayMs: Long): Long {
        val backdateMs = (intervalMs - retryDelayMs).coerceAtLeast(0L)
        return (nowMs - backdateMs).coerceAtLeast(0L)
    }

    private fun syncAgentFaceFromDrive(force: Boolean = false) {
        val now = System.currentTimeMillis()
        val adaptivePlan = currentAdaptiveBatteryPlan(now)
        if (!AdaptiveBatteryCadencePolicy.shouldRun(
                force = force,
                nowMs = now,
                lastAtMs = lastAgentFaceSyncMs,
                plan = adaptivePlan,
                work = AdaptiveBatteryWork.AgentFaceSync
            )
        ) return
        if (agentFaceSyncRunning) {
            AppLog.d(TAG, "Agent Face sync already running")
            return
        }
        val networkDecision = routineDriveDecision(
            operation = "agent_face_download",
            work = RoutineDriveWork.AgentFace,
            force = force,
            nowMs = now
        )
        if (!networkDecision.allowed) {
            if (!force) lastAgentFaceSyncMs = now
            AppLog.i(TAG, "Agent Face sync deferred by adaptive Drive policy: ${networkDecision.reason}")
            return
        }

        agentFaceSyncRunning = true
        lastAgentFaceSyncMs = now
        scope.launch {
            try {
                val jsonDownloadStartedAtMs = System.currentTimeMillis()
                val raw = try {
                    withSerializedDriveOperation("agent-face-sync") {
                        driveUploader.downloadAgentFaceJson(
                            maxBytes = networkDecision.maxMeteredBytes.takeIf { it > 0L }
                                ?: Long.MAX_VALUE
                        )
                    }
                } finally {
                    appendLatestDriveManifestEvidence(
                        jsonDownloadStartedAtMs,
                        operationFilter = "agent_face_json_download"
                    )
                }
                if (raw == null) {
                    val deferredWithoutFailure = driveUploader.diagnosticSnapshot().errorKind in setOf(
                        "agent_face_payload_quarantined_unchanged",
                        "metered_byte_budget_deferred"
                    )
                    recordDriveOutcome("agent_face_download", deferredWithoutFailure)
                    if (deferredWithoutFailure) {
                        AppLog.d(
                            TAG,
                            "Agent Face sync skipped without failure: " +
                                driveUploader.diagnosticSnapshot().errorKind
                        )
                    } else {
                        AppLog.w(TAG, "Agent Face auto-sync unavailable")
                    }
                    return@launch
                }

                val payload = agentFaceStore.save(raw)
                val rawBytes = raw.toByteArray(Charsets.UTF_8).size.toLong()
                val remainingMeteredBytes = if (networkDecision.maxMeteredBytes in 1 until Long.MAX_VALUE) {
                    (networkDecision.maxMeteredBytes - rawBytes).coerceAtLeast(0L)
                } else {
                    Long.MAX_VALUE
                }
                syncAgentFaceBackground(payload, remainingMeteredBytes)
                requestComplicationRefresh()
                recordDriveOutcome("agent_face_download", true, rawBytes)
                AppLog.i(TAG, "Agent Face auto-synced from Drive: " + payload.headline)
                writeBridgeStatus("agent-face-synced")
            } catch (e: Exception) {
                recordDriveOutcome("agent_face_download", false)
                AppLog.e(TAG, "Agent Face auto-sync failed", e)
                requestComplicationRefresh()
                writeBridgeStatus("agent-face-sync-failed")
            } finally {
                agentFaceSyncRunning = false
            }
        }
    }

    private suspend fun syncAgentFaceBackground(payload: AgentFacePayload, maxBytes: Long) {
        val backgroundDownloadStartedAtMs = System.currentTimeMillis()
        try {
            withSerializedDriveOperation("agent-face-background") {
                AgentFaceBackgroundImage.syncFromDrive(
                    filesDir = filesDir,
                    payload = payload,
                    driveUploader = driveUploader,
                    logTag = TAG,
                    sourceLabel = "auto-sync",
                    maxDownloadBytes = maxBytes
                )
            }
        } finally {
            appendLatestDriveManifestEvidence(
                backgroundDownloadStartedAtMs,
                operationFilter = "agent_face_background_download"
            )
        }
    }

    private fun requestComplicationRefresh(
        providers: List<Class<*>> = listOf(
            RecordingComplicationService::class.java,
            HeartRateComplicationService::class.java,
            StressComplicationService::class.java
        )
    ) {
        try {
            providers.distinct().forEach { provider ->
                ComplicationDataSourceUpdateRequester
                    .create(this, ComponentName(this, provider))
                    .requestUpdateAll()
            }
        } catch (e: Exception) {
            AppLog.e(TAG, "Could not request complication refresh after Agent Face auto-sync", e)
        }
    }

    private fun logStats() {
        val uptimeSec = if (recordingStartTime > 0) (System.currentTimeMillis() - recordingStartTime) / 1000 else 0
        AppLog.i(TAG, "═══ FINAL STATS (${uptimeSec}s uptime) ═══")
        AppLog.i(TAG, "  Chunks: $totalChunks ($chunksWithVoice voice, $chunksWithoutVoice no voice)")
        AppLog.i(TAG, "  PCM captured losslessly: ${totalBytesWritten/1024/1024}MB")
        AppLog.i(TAG, "  Uploads: $totalUploadsSucceeded/$totalUploadsAttempted ok, $totalUploadsFailed failed")
        AppLog.i(TAG, "  Read errors: $totalReadErrors")
    }

    private fun logBatteryStatus(
        reason: String = "battery-status",
        forceTelemetry: Boolean = false
    ): BatteryDrainSnapshot? {
        try {
            val bm = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val level = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            val powerSample = readBatteryPowerSample(bm)
            val charging = BatteryChargingState.isCharging(
                managerCharging = bm.isCharging,
                sample = powerSample
            )
            val nowMs = System.currentTimeMillis()
            val snapshot = updateBatteryDrain(nowMs, level, charging)
            if (snapshot == null) {
                AppLog.d(TAG, "🔋 Battery: unable to read valid level=$level charging=$charging")
                return null
            }
            updateLastBatteryPowerSample(powerSample)

            AppLog.d(
                TAG,
                "🔋 Battery: ${snapshot.level}% charging=${snapshot.charging} " +
                    "window=${snapshot.drainPercent}%/${snapshot.elapsedMs / 60000}m " +
                    "rate=${String.format(Locale.US, "%.1f", snapshot.drainPercentPerHour)}%/h " +
                    "avg=${String.format(Locale.US, "%.1f", snapshot.averageDrainPercentPerHour)}%/h",
            )
            maybeRecordBatteryTelemetry(
                reason,
                nowMs,
                snapshot,
                powerSample,
                force = forceTelemetry || snapshot.shouldLogHourly
            )

            if (snapshot.shouldLogHourly) {
                AppLog.i(
                    TAG,
                    "🔋 BATTERY_HOURLY_DRAIN level=${snapshot.level}% " +
                        "drain=${snapshot.drainPercent}% over ${snapshot.elapsedMs / 60000}m " +
                        "rate=${String.format(Locale.US, "%.1f", snapshot.drainPercentPerHour)}%/h " +
                        "avg=${String.format(Locale.US, "%.1f", snapshot.averageDrainPercentPerHour)}%/h " +
                        "charging=${snapshot.charging} wakeLock=${wakeLock?.isHeld} " +
                        "recording=$isRecording pendingLocal=${getRecordings().size} " +
                        "uploads=$totalUploadsSucceeded/$totalUploadsAttempted failed=$totalUploadsFailed",
                )
                writeBridgeStatus("battery-hourly-drain")
            }
            return snapshot
        } catch (e: Exception) {
            AppLog.d(TAG, "🔋 Battery: unable to read (${e.message})")
            return null
        }
    }

    private fun readBatteryPowerSample(bm: BatteryManager): BatteryPowerSample {
        val batteryIntent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        fun intentExtra(name: String): Int? =
            batteryIntent?.getIntExtra(name, Int.MIN_VALUE)?.takeUnless { it == Int.MIN_VALUE }

        return BatteryPowerSample(
            status = optionalIntBatteryProperty(bm, BatteryManager.BATTERY_PROPERTY_STATUS)
                ?: intentExtra(BatteryManager.EXTRA_STATUS),
            health = intentExtra(BatteryManager.EXTRA_HEALTH),
            plugged = intentExtra(BatteryManager.EXTRA_PLUGGED),
            voltageMv = intentExtra(BatteryManager.EXTRA_VOLTAGE),
            temperatureTenthsC = intentExtra(BatteryManager.EXTRA_TEMPERATURE),
            currentNowUa = optionalIntBatteryProperty(bm, BatteryManager.BATTERY_PROPERTY_CURRENT_NOW),
            currentAverageUa = optionalIntBatteryProperty(bm, BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE),
            chargeCounterUah = optionalIntBatteryProperty(bm, BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER),
            energyCounterNwh = optionalLongBatteryProperty(bm, BatteryManager.BATTERY_PROPERTY_ENERGY_COUNTER)
        )
    }

    private fun optionalIntBatteryProperty(bm: BatteryManager, property: Int): Int? {
        return try {
            bm.getIntProperty(property).takeUnless { it == Int.MIN_VALUE }
        } catch (e: Exception) {
            null
        }
    }

    private fun optionalLongBatteryProperty(bm: BatteryManager, property: Int): Long? {
        return try {
            bm.getLongProperty(property).takeUnless { it == Long.MIN_VALUE }
        } catch (e: Exception) {
            null
        }
    }

    private fun updateLastBatteryPowerSample(sample: BatteryPowerSample) {
        lastBatteryStatus = sample.status
        lastBatteryHealth = sample.health
        lastBatteryPlugged = sample.plugged
        lastBatteryVoltageMv = sample.voltageMv
        lastBatteryTemperatureTenthsC = sample.temperatureTenthsC
        lastBatteryCurrentNowUa = sample.currentNowUa
        lastBatteryCurrentAverageUa = sample.currentAverageUa
        lastBatteryChargeCounterUah = sample.chargeCounterUah
        lastBatteryEnergyCounterNwh = sample.energyCounterNwh
    }

    private fun updateBatteryDrain(nowMs: Long, level: Int, charging: Boolean): BatteryDrainSnapshot? {
        val prefs = getSharedPreferences(BATTERY_PREFS, Context.MODE_PRIVATE)
        val previous = if (prefs.contains("window_start_ms")) {
            BatteryDrainState(
                windowStartMs = prefs.getLong("window_start_ms", 0L),
                windowStartLevel = prefs.getInt("window_start_level", level),
                lastLoggedMs = prefs.getLong("last_logged_ms", 0L),
                lastSampleMs = prefs.getLong("last_sample_ms", 0L),
                lastSampleLevel = prefs.getInt("last_sample_level", -1),
                observedDischargeMs = prefs.getLong("observed_discharge_ms", 0L),
                observedDrainPercent = prefs.getInt("observed_drain_percent", 0),
            )
        } else {
            null
        }

        val previousCharging = lastBatteryCharging
        val snapshot = BatteryDrainTracker.observe(nowMs, level, charging, previous) ?: return null
        prefs.edit()
            .putLong("window_start_ms", snapshot.nextState.windowStartMs)
            .putInt("window_start_level", snapshot.nextState.windowStartLevel)
            .putLong("last_logged_ms", snapshot.nextState.lastLoggedMs)
            .putLong("last_sample_ms", snapshot.nextState.lastSampleMs)
            .putInt("last_sample_level", snapshot.nextState.lastSampleLevel)
            .putLong("observed_discharge_ms", snapshot.nextState.observedDischargeMs)
            .putInt("observed_drain_percent", snapshot.nextState.observedDrainPercent)
            .putInt("last_level", snapshot.level)
            .putBoolean("last_charging", snapshot.charging)
            .putInt("last_drain_percent", snapshot.drainPercent)
            .putLong("last_elapsed_ms", snapshot.elapsedMs)
            .putFloat("last_drain_per_hour", snapshot.drainPercentPerHour.toFloat())
            .putFloat("last_average_drain_per_hour", snapshot.averageDrainPercentPerHour.toFloat())
            .apply()

        lastBatteryLevel = snapshot.level
        lastBatteryCharging = snapshot.charging
        lastBatteryDrainPercent = snapshot.drainPercent
        lastBatteryDrainPerHour = snapshot.drainPercentPerHour
        lastBatteryAverageDrainPerHour = snapshot.averageDrainPercentPerHour
        lastBatteryObservedDischargeMs = snapshot.observedDischargeMs
        lastBatteryObservedDrainPercent = snapshot.observedDrainPercent
        lastBatteryWindowStartMs = snapshot.windowStartMs
        if (::healthMetricsTracker.isInitialized && previousCharging != snapshot.charging) {
            AppLog.i(
                TAG,
                "Battery charging changed to ${snapshot.charging}; refreshing non-mic sensor policy"
            )
            healthMetricsTracker.refreshAdaptiveBatteryPlan(currentAdaptiveBatteryPlan(nowMs))
        }
        return snapshot
    }

    private fun maybeRecordBatteryTelemetry(
        reason: String,
        nowMs: Long,
        snapshot: BatteryDrainSnapshot,
        powerSample: BatteryPowerSample,
        force: Boolean = false
    ) {
        if (!::healthMetricsStore.isInitialized) return
        if (!IntervalThrottlePolicy.shouldRun(force, nowMs, lastBatteryTelemetryAtMs, BATTERY_TELEMETRY_INTERVAL_MS)) {
            return
        }

        lastBatteryTelemetryAtMs = nowMs
        val micSessionState = MicRecordingMonitor.micSessionState(this, activeAudioSessionId, TAG)
        val audioRecordActive = isRecording && isAudioRecordStarted()
        val micHardwareActive = isMicHardwareActive(micSessionState)
        val pending = healthMetricsStore.pendingSummary()
        val pendingLocalChunks = getRecordings().size
        val uploadBudget = RecordingUploadBudgetPolicy.budget(
            plan = currentAdaptiveBatteryPlan(nowMs),
            pendingCount = pendingLocalChunks
        )
        val runtime = BatteryTelemetryRuntime(
            recorderEnabled = RecorderSettings.isRecorderEnabled(this),
            recording = micHardwareActive,
            recorderServiceRecording = isRecording,
            audioSessionId = activeAudioSessionId,
            audioRecordActive = audioRecordActive,
            micHardwareActive = micHardwareActive,
            micSilencedBySystem = micSessionState.silenced,
            wakeLockHeld = wakeLock?.isHeld == true,
            micRearmAttempts = micRearmAttempts,
            micRearmInFlight = micRearmInFlight,
            audioReadRestartInFlight = audioReadRestartInFlight,
            totalChunks = totalChunks,
            chunksWithVoice = chunksWithVoice,
            chunksWithoutVoice = chunksWithoutVoice,
            totalPcmBytes = totalBytesWritten,
            readErrors = totalReadErrors,
            pendingLocalChunks = pendingLocalChunks,
            pendingLocalBytes = getStorageUsed(),
            pendingUploadRunning = pendingUploadRunning,
            forceRotateRequested = forceRotateRequested,
            chunkEncodeUploadInFlight = chunkEncodeUploadMutex.isLocked,
            durablePcmSnapshotsInFlight = inFlightDurableChunkSnapshots.size,
            uploadsSucceeded = totalUploadsSucceeded,
            uploadsFailed = totalUploadsFailed,
            uploadsAttempted = totalUploadsAttempted,
            recordingUploadStrategy = uploadBudget.strategy,
            recordingUploadTrickleIntervalMs = RecorderBatteryLifePolicy.RECORDING_UPLOAD_TRICKLE_INTERVAL_MS,
            recordingUploadBatchLimit = uploadBudget.maxFiles,
            recordingUploadPendingAtDecision = uploadBudget.pendingAtDecision,
            recordingUploadExpectedRemainingAfterBatch = uploadBudget.expectedRemainingAfterBatch,
            recordingUploadBudgetReason = uploadBudget.reason,
            recordingUploadLastBatchLimit = lastRecordingUploadBatchLimit,
            recordingUploadLastBatchPendingAtStart = lastRecordingUploadBatchPendingAtStart,
            recordingUploadLastBatchAttempted = lastRecordingUploadBatchAttempted,
            recordingUploadLastBatchSucceeded = lastRecordingUploadBatchSucceeded,
            recordingUploadLastBatchFailed = lastRecordingUploadBatchFailed,
            recordingUploadLastBatchRemaining = lastRecordingUploadBatchRemaining,
            recordingUploadLastBatchReason = lastRecordingUploadBatchReason,
            driveTransferAttribution = currentDriveTransferAttribution(),
            driveStatus = lastDriveStatus,
            driveDiagnostic = driveUploader.diagnosticSnapshot(),
            healthUploadStatus = lastHealthUploadStatus,
            healthUploadRunning = healthUploadRunning,
            healthPending = pending,
            sampleRateHz = SAMPLE_RATE,
            audioReadBufferMs = AUDIO_READ_BUFFER_MS,
            chunkDurationMs = CHUNK_DURATION_MS,
            aacBitRateBps = AAC_BIT_RATE
        )
        val latestHealth = healthMetricsStore.latest()
        val status = healthPresentationStatus(
            latestHealth = latestHealth,
            runtime = healthPresentationRuntime(
                healthPending = pending,
                wordsToday = currentWordsToday(),
                micSessionState = micSessionState
            )
        )
        val payload = runCatching {
            if (::agentFaceStore.isInitialized) agentFaceStore.read() else AgentFacePayload.EMPTY
        }.getOrElse { AgentFacePayload.EMPTY }
        healthMetricsStore.appendBatteryTelemetry(
            BatteryTelemetryEvent.toJson(
                reason = reason,
                timestampMs = nowMs,
                snapshot = snapshot,
                runtime = runtime,
                latestHealth = latestHealth,
                powerSample = powerSample,
                status = status,
                payload = payload
            )
        )
    }

    private fun logAudioState() {
        try {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val mode = when (am.mode) {
                AudioManager.MODE_NORMAL -> "NORMAL"; AudioManager.MODE_RINGTONE -> "RINGTONE"
                AudioManager.MODE_IN_CALL -> "IN_CALL"; AudioManager.MODE_IN_COMMUNICATION -> "IN_COMMUNICATION"
                AudioManager.MODE_CALL_SCREENING -> "CALL_SCREENING"; else -> "mode=${am.mode}"
            }
            AppLog.d(TAG, "🎤 Audio: mode=$mode micMuted=${am.isMicrophoneMute} musicActive=${am.isMusicActive}")
            try {
                val tm = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
                val cs = when (tm.callState) {
                    TelephonyManager.CALL_STATE_IDLE -> "IDLE"; TelephonyManager.CALL_STATE_RINGING -> "RINGING"
                    TelephonyManager.CALL_STATE_OFFHOOK -> "OFFHOOK"; else -> "unknown"
                }
                AppLog.d(TAG, "📞 Phone: callState=$cs")
            } catch (_: Exception) { AppLog.d(TAG, "📞 Phone: unable to read") }
        } catch (_: Exception) { AppLog.d(TAG, "🎤 Audio: unable to read") }
    }

    private fun maybeUploadInvestigationLogs(reason: String, recordingFile: File? = null, force: Boolean = false) {
        // Logs stay on the watch (AppLog bounds its own spool) when diagnostics upload is off.
        if (!RecorderSettings.isDiagnosticsUploadEnabled(this)) return
        val now = System.currentTimeMillis()
        val adaptivePlan = currentAdaptiveBatteryPlan(now)
        if (!AdaptiveBatteryCadencePolicy.shouldRun(
                force = force,
                nowMs = now,
                lastAtMs = lastInvestigationUploadMs,
                plan = adaptivePlan,
                work = AdaptiveBatteryWork.InvestigationUpload
            )
        ) {
            AppLog.d(
                TAG,
                "Skipping investigation log upload for '$reason' " +
                    "(adaptive cooldown ${adaptivePlan.investigationUploadIntervalMs / 60000}m, " +
                    "pressure=${adaptivePlan.pressure})"
            )
            return
        }
        val networkDecision = routineDriveDecision(
            operation = "investigation_upload",
            work = RoutineDriveWork.Investigation,
            force = force,
            nowMs = now
        )
        if (!networkDecision.allowed) {
            AppLog.i(TAG, "Investigation upload deferred by adaptive Drive policy: ${networkDecision.reason}")
            return
        }

        lastInvestigationUploadMs = now
        scope.launch {
            AppLog.i(TAG, "🕵️ Uploading investigation logs to Drive ($reason)")
            val ok = withSerializedDriveOperation("investigation-upload") {
                driveUploader.uploadInvestigationLogs(
                    reason = reason,
                    recordingFile = recordingFile,
                    sessionStartedAtMs = recordingStartTime.takeIf { it > 0 } ?: now,
                    maxBytes = networkDecision.maxMeteredBytes.takeIf { it > 0L } ?: Long.MAX_VALUE
                )
            }
            appendLatestDriveManifestEvidence(now, operationFilter = "investigation_upload")
            val verifiedBytes = driveUploader.manifestEvidenceBatchSnapshot()
                .filterIsInstance<DriveManifestUploadEvidence>()
                .filter { it.operation == "investigation_upload" && it.verified }
                .sumOf { it.local.sizeBytes }
            recordDriveOutcome("investigation_upload", ok, verifiedBytes)
            if (ok) AppLog.i(TAG, "🕵️ Investigation logs uploaded ($reason)")
            else AppLog.e(TAG, "🕵️ Investigation log upload failed ($reason)")
        }
    }

    private suspend fun <T> withSerializedDriveOperation(
        operation: String,
        block: suspend () -> T
    ): T {
        if (driveOperationMutex.isLocked) {
            AppLog.d(TAG, "Drive operation waiting for active Drive work: $operation")
        }
        return driveOperationMutex.withLock {
            block()
        }
    }

    private fun appendLatestDriveManifestEvidence(
        sinceMs: Long,
        emitTransferAttribution: Boolean = true,
        operationFilter: String? = null
    ) {
        var updatedAttribution = false
        driveUploader.manifestEvidenceBatchSnapshot()
            .filter { evidence -> evidence.atMs >= sinceMs }
            .filter { evidence -> operationFilter == null || evidence.operation == operationFilter }
            .forEach { evidence ->
                healthMetricsStore.appendDriveManifestEvidence(evidence)
                if (recordDriveTransferEvidence(evidence)) {
                    updatedAttribution = true
                }
            }
        if (emitTransferAttribution && updatedAttribution) {
            appendDriveTransferAttribution("drive-operation-finished", finishSession = true)
        }
    }

    private fun recordDriveTransferEvidence(evidence: DriveManifestEvidenceRecord): Boolean {
        return driveTransferAttributionTracker.recordEvidence(
            evidence = evidence,
            nowMs = System.currentTimeMillis(),
            batterySample = currentDriveTransferBatterySample()
        ) != null
    }

    private fun beginDriveTransferSession(operation: String, reason: String?, atMs: Long) {
        driveTransferAttributionTracker.beginSession(
            operation = operation,
            reason = reason,
            nowMs = atMs,
            batterySample = currentDriveTransferBatterySample()
        )
    }

    private fun appendDriveTransferAttribution(
        reason: String,
        finishSession: Boolean,
        atMs: Long = System.currentTimeMillis()
    ) {
        if (!::healthMetricsStore.isInitialized) return
        val snapshot = if (finishSession) {
            driveTransferAttributionTracker.finishSession(atMs, currentDriveTransferBatterySample())
        } else {
            driveTransferAttributionTracker.snapshot()
        }
        healthMetricsStore.appendDriveTransferAttribution(snapshot, reason, atMs)
    }

    private fun currentDriveTransferAttribution(): DriveTransferAttributionSnapshot =
        driveTransferAttributionTracker.snapshot()

    private fun currentDriveTransferBatterySample(): DriveTransferBatterySample =
        DriveTransferBatterySample(
            level = lastBatteryLevel.takeIf { it in 0..100 },
            charging = lastBatteryCharging,
            drainPercentPerHour = lastBatteryDrainPerHour.takeIf { it.isFinite() && it >= 0.0 }
        )

    private fun recordHealthPresentationDecisions(
        latestHealth: HealthMetricsLatest,
        triggerEvent: String,
        atMs: Long,
        statusOverride: ClawHarkStatus? = null,
        payloadOverride: AgentFacePayload? = null
    ) {
        if (!::agentFaceStore.isInitialized || !::healthMetricsStore.isInitialized) return
        try {
            val status = statusOverride ?: healthPresentationStatus(
                latestHealth = latestHealth,
                runtime = healthPresentationRuntime(
                    healthPending = healthMetricsStore.pendingSummary(),
                    wordsToday = currentWordsToday()
                )
            )
            val agentFacePayload = payloadOverride ?: agentFaceStore.read()
            val watchFaceDecision = WatchFaceDecisionSelector.select(status, agentFacePayload, atMs)
            healthMetricsStore.recordDynamicFaceDecision(
                state = watchFaceDecision.dynamicCandidate,
                status = status,
                payload = agentFacePayload,
                triggerEvent = triggerEvent,
                atMs = atMs,
                presentation = watchFaceDecision.presentation,
                latestHealth = latestHealth,
                competingDynamicState = watchFaceDecision.competingDynamicCandidate,
                agentExecutionDecision = watchFaceDecision.agentExecutionDecision
            )
            healthMetricsStore.recordComplicationInsight(
                presentation = watchFaceDecision.presentation,
                status = status,
                payload = agentFacePayload,
                triggerEvent = triggerEvent,
                atMs = atMs,
                latestHealth = latestHealth,
                candidateDynamicState = watchFaceDecision.dynamicCandidate,
                selectedDynamicState = watchFaceDecision.selectedDynamicFace,
                competingDynamicState = watchFaceDecision.competingDynamicCandidate
            )
            val heartRatePresentation = HeartRatePresentation.select(status, atMs)
            maybeRequestHealthPresentationComplicationRefresh(
                presentation = watchFaceDecision.presentation,
                heartRatePresentation = heartRatePresentation,
                status = status,
                atMs = atMs
            )
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed to record health presentation decision for $triggerEvent", e)
        }
    }

    private fun healthPresentationRuntime(
        healthPending: HealthPendingSummary,
        wordsToday: Int?,
        micSessionState: MicRecordingMonitor.MicSessionState? = null
    ): HealthPresentationRuntime {
        val observedMicSession = micSessionState ?: MicRecordingMonitor.micSessionState(this, activeAudioSessionId, TAG)
        val audioRecordRecordingState = audioRecordRecordingState()
        val audioRecordActive = isRecording && audioRecordRecordingState == AudioRecord.RECORDSTATE_RECORDING
        val micHardwareActive = isMicHardwareActive(observedMicSession)
        val batteryLevel = lastBatteryLevel.takeIf { it in 0..100 }
        val packageVersions = currentPackageVersions()
        val pendingLocalChunks = getRecordings().size
        val uploadBudget = RecordingUploadBudgetPolicy.budget(
            plan = currentAdaptiveBatteryPlan(),
            pendingCount = pendingLocalChunks
        )
        return HealthPresentationRuntime(
            recording = micHardwareActive,
            pendingChunks = pendingLocalChunks,
            recorderEnabled = RecorderSettings.isRecorderEnabled(this),
            audioSessionId = activeAudioSessionId,
            recordingStartedMs = recordingStartTime,
            totalChunks = totalChunks,
            chunksWithVoice = chunksWithVoice,
            chunksWithoutVoice = chunksWithoutVoice,
            readErrors = totalReadErrors,
            recorderServiceRecording = isRecording,
            audioRecordRecordingState = audioRecordRecordingState,
            audioRecordActive = audioRecordActive,
            micHardwareActive = micHardwareActive,
            micSessionPresent = observedMicSession.present,
            micSessionActive = observedMicSession.active,
            micSessionObservable = observedMicSession.observable,
            micRearmAttempts = micRearmAttempts,
            micRearmInFlight = micRearmInFlight,
            uploadsSucceeded = totalUploadsSucceeded,
            uploadsFailed = totalUploadsFailed,
            uploadsAttempted = totalUploadsAttempted,
            recordingUploadStrategy = uploadBudget.strategy,
            recordingUploadTrickleIntervalMs = RecorderBatteryLifePolicy.RECORDING_UPLOAD_TRICKLE_INTERVAL_MS,
            recordingUploadBatchLimit = uploadBudget.maxFiles,
            recordingUploadPendingAtDecision = uploadBudget.pendingAtDecision,
            recordingUploadExpectedRemainingAfterBatch = uploadBudget.expectedRemainingAfterBatch,
            recordingUploadBudgetReason = uploadBudget.reason,
            recordingUploadLastBatchLimit = lastRecordingUploadBatchLimit,
            recordingUploadLastBatchPendingAtStart = lastRecordingUploadBatchPendingAtStart,
            recordingUploadLastBatchAttempted = lastRecordingUploadBatchAttempted,
            recordingUploadLastBatchSucceeded = lastRecordingUploadBatchSucceeded,
            recordingUploadLastBatchFailed = lastRecordingUploadBatchFailed,
            recordingUploadLastBatchRemaining = lastRecordingUploadBatchRemaining,
            recordingUploadLastBatchReason = lastRecordingUploadBatchReason,
            driveTransferAttribution = currentDriveTransferAttribution(),
            driveStatus = lastDriveStatus,
            lastUnexpected = lastUnexpectedStatus,
            driveDiagnostic = driveUploader.diagnosticSnapshot(),
            audioReadRestartInFlight = audioReadRestartInFlight,
            micSilencedBySystem = observedMicSession.silenced,
            batteryLevel = batteryLevel,
            batteryCharging = lastBatteryCharging,
            batteryDrainPercentPerHour = lastBatteryDrainPerHour.takeIf { batteryLevel != null },
            healthUploadStatus = lastHealthUploadStatus,
            healthUploadRunning = healthUploadRunning,
            healthLastUploadedPath = lastHealthUploadedPath,
            healthLastFailedPath = lastHealthFailedPath,
            healthLastUploadCompletedMs = lastHealthUploadCompletedMs,
            healthPending = healthPending,
            wordsToday = wordsToday,
            appVersionName = packageVersions.app.versionName,
            appVersionCode = packageVersions.app.versionCode,
            watchfacePackageInstalled = packageVersions.watchface.installed,
            watchfaceVersionName = packageVersions.watchface.versionName,
            watchfaceVersionCode = packageVersions.watchface.versionCode,
            watchfaceVersionAligned = packageVersions.watchfaceAligned
        )
    }

    private fun currentWordsToday(): Int? {
        return readAgentMetrics()?.optInt("words_today", 0)?.takeIf { it > 0 }
    }

    private fun maybeRequestHealthPresentationComplicationRefresh(
        presentation: ClawHarkPresentation,
        heartRatePresentation: HeartRatePresentationState,
        status: ClawHarkStatus,
        atMs: Long
    ) {
        val providers = mutableListOf<Class<*>>()
        val healthPresentationRefreshMinMs = AdaptiveBatteryCadencePolicy.intervalMs(
            currentAdaptiveBatteryPlan(atMs),
            AdaptiveBatteryWork.HealthPresentationRefresh
        )
        val centerSignature = ComplicationInsightEvent.signature(presentation)
        if (ComplicationRefreshPolicy.shouldRequestUpdate(
                signature = centerSignature,
                lastSignature = lastRequestedComplicationSignature,
                atMs = atMs,
                lastAtMs = lastRequestedComplicationAtMs,
                minIntervalMs = healthPresentationRefreshMinMs,
                keepAliveMs = HEALTH_PRESENTATION_REFRESH_KEEPALIVE_MS,
                urgentSignatureChange = ComplicationRefreshPolicy.isUrgentCenterPresentation(presentation)
            )
        ) {
            lastRequestedComplicationSignature = centerSignature
            lastRequestedComplicationAtMs = atMs
            providers += RecordingComplicationService::class.java
        }

        val heartRateSignature = ComplicationRefreshPolicy.heartRateSignature(
            heartRatePresentation,
            sampleAtMs = status.heartRateAtMs
        )
        if (ComplicationRefreshPolicy.shouldRequestUpdate(
                signature = heartRateSignature,
                lastSignature = lastRequestedHeartRateComplicationSignature,
                atMs = atMs,
                lastAtMs = lastRequestedHeartRateComplicationAtMs,
                minIntervalMs = HEART_RATE_COMPLICATION_REFRESH_MIN_MS,
                keepAliveMs = HEART_RATE_COMPLICATION_REFRESH_KEEPALIVE_MS,
                urgentSignatureChange = ComplicationRefreshPolicy.isImmediateHeartRateSignatureChange(
                    presentation = heartRatePresentation,
                    lastSignature = lastRequestedHeartRateComplicationSignature
                )
            )
        ) {
            lastRequestedHeartRateComplicationSignature = heartRateSignature
            lastRequestedHeartRateComplicationAtMs = atMs
            providers += HeartRateComplicationService::class.java
        }

        val stressSignature = ComplicationRefreshPolicy.stressSignature(status, atMs)
        if (ComplicationRefreshPolicy.shouldRequestUpdate(
                signature = stressSignature,
                lastSignature = lastRequestedStressComplicationSignature,
                atMs = atMs,
                lastAtMs = lastRequestedStressComplicationAtMs,
                minIntervalMs = healthPresentationRefreshMinMs,
                keepAliveMs = HEALTH_PRESENTATION_REFRESH_KEEPALIVE_MS,
                urgentSignatureChange = ComplicationRefreshPolicy.isImmediateStressSignatureChange(
                    status = status,
                    lastSignature = lastRequestedStressComplicationSignature,
                    nowMs = atMs
                )
            )
        ) {
            lastRequestedStressComplicationSignature = stressSignature
            lastRequestedStressComplicationAtMs = atMs
            providers += StressComplicationService::class.java
        }

        if (providers.isNotEmpty()) requestComplicationRefresh(providers)
    }

    private fun writeBridgeStatus(event: String) {
        try {
            val dir = File(filesDir, "status")
            if (!dir.exists()) dir.mkdirs()
            val previousBridgeStatus = readBridgeStatusJsonOrNull(File(dir, "clawhark_status.json"))
            val now = System.currentTimeMillis()
            val audioRecordRecordingState = audioRecordRecordingState()
            val micSessionState = MicRecordingMonitor.micSessionState(this, activeAudioSessionId, TAG)
            val audioRecordActive = isRecording && isAudioRecordStarted()
            val micHardwareActive = isMicHardwareActive(micSessionState)
            val micSilencedBySystem = micSessionState.silenced
            val packageVersions = currentPackageVersions()
            val adaptivePlan = currentAdaptiveBatteryPlan(now)
            val diagnosticLog = AppLog.snapshot()
            val recoveryState = RecorderRecoveryState.snapshot(this)
            val samsungRecovery = healthMetricsTracker.samsungHealthRecoverySnapshot()
            val pendingLocalChunks = getRecordings().size
            val recoveryCandidates = interruptedAudioRecoveryCandidates()
            val oldestRecoveryAgeMs = recoveryCandidates.firstOrNull()?.let {
                (now - it.chunkStartTime).coerceAtLeast(0L)
            } ?: 0L
            val lastBatteryRecoveryAttemptMs = runtimeContinuityPrefs.getLong(
                KEY_LAST_BATTERY_RECOVERY_ENCODE_ATTEMPT_MS,
                0L
            )
            val recordingUploadBudget = RecordingUploadBudgetPolicy.budget(
                plan = adaptivePlan,
                pendingCount = pendingLocalChunks
            )
            val status = JSONObject().apply {
                put("event", event)
                put("timestamp_ms", now)
                putPackageVersions(packageVersions)
                put("recorder_enabled", RecorderSettings.isRecorderEnabled(this@RecordingService))
                put("recording", micHardwareActive)
                put("capture_pause_reason", capturePauseReason)
                put("recorder_service_recording", isRecording)
                put("audio_session_id", activeAudioSessionId)
                put("audio_record_recording_state", audioRecordRecordingState)
                put("audio_record_active", audioRecordActive)
                put("mic_hardware_active", micHardwareActive)
                put("mic_session_present", micSessionState.present)
                put("mic_session_active", micSessionState.active)
                put("mic_session_observable", micSessionState.observable)
                put("mic_rearm_attempts", micRearmAttempts)
                put("mic_rearm_in_flight", micRearmInFlight)
                put("audio_read_restart_in_flight", audioReadRestartInFlight)
                put("mic_auto_recovery_failures", micAutoRecoveryFailures)
                put("recording_session_generation", recordingSessionGeneration)
                if (lastMicAutoRecoveryAttemptAtMs > 0L) {
                    put("mic_auto_recovery_last_attempt_at_ms", lastMicAutoRecoveryAttemptAtMs)
                }
                lastMicAutoRecoveryReason?.let { put("mic_auto_recovery_last_reason", it) }
                put("mic_silenced_by_system", micSilencedBySystem)
                put("foreground_session_started", foregroundSessionStarted)
                put("foreground_rearm_pending", recoveryState.pending)
                recoveryState.reason?.let { put("foreground_rearm_reason", it) }
                if (recoveryState.sinceMs > 0L) put("foreground_rearm_since_ms", recoveryState.sinceMs)
                put("foreground_rearm_notification_posted", recoveryState.notificationPosted)
                put("samsung_health_recovery_failure_count", samsungRecovery.failureCount)
                if (samsungRecovery.nextRetryAtMs > 0L) {
                    put("samsung_health_recovery_next_retry_at_ms", samsungRecovery.nextRetryAtMs)
                }
                samsungRecovery.lastFailureRootError?.let {
                    put("samsung_health_recovery_last_root_error", it)
                }
                samsungRecovery.lastFailureMessage?.let {
                    put("samsung_health_recovery_last_message", it)
                }
                samsungRecovery.lastFailurePermanent?.let {
                    put("samsung_health_recovery_last_permanent", it)
                }
                samsungRecovery.permanentFailureReason?.let {
                    put("samsung_health_recovery_permanent_failure", true)
                    put("samsung_health_recovery_permanent_reason", it)
                } ?: put("samsung_health_recovery_permanent_failure", false)
                put("recording_started_ms", recordingStartTime)
                put("total_chunks", totalChunks)
                put("chunks_with_voice", chunksWithVoice)
                put("chunks_without_voice", chunksWithoutVoice)
                put("sample_rate_hz", SAMPLE_RATE)
                put("audio_read_buffer_ms", AUDIO_READ_BUFFER_MS)
                put(
                    "audio_vad_sample_stride_frames",
                    RecorderBatteryLifePolicy.AUDIO_VAD_SAMPLE_STRIDE_FRAMES
                )
                put("chunk_duration_ms", CHUNK_DURATION_MS)
                put("aac_bit_rate_bps", AAC_BIT_RATE)
                put("aac_encode_in_flight", aacEncodeInFlight)
                if (aacEncodeStartedAtMs > 0L) put("aac_encode_started_at_ms", aacEncodeStartedAtMs)
                if (lastAacEncodeCompletedAtMs > 0L) put("aac_encode_completed_at_ms", lastAacEncodeCompletedAtMs)
                put("aac_encode_last_duration_ms", lastAacEncodeDurationMs)
                put("aac_encode_status", lastAacEncodeStatus)
                put("aac_encode_requires_charging", false)
                put("aac_encode_power_policy", "charging_or_bounded_overdue_recovery")
                put("aac_encode_charging_poll_interval_ms", RecoveryEncodingPolicy.CHARGING_POLL_INTERVAL_MS)
                put("aac_encode_unplug_cancellations", aacEncodeUnplugCancellations)
                put("aac_recovery_pending_files", recoveryCandidates.size)
                put("aac_recovery_oldest_age_ms", oldestRecoveryAgeMs)
                put("aac_recovery_schedule_in_flight", recoveryEncodingScheduleInFlight)
                put("aac_recovery_startup_delay_ms", RecoveryEncodingPolicy.STARTUP_DELAY_MS)
                put(
                    "aac_recovery_battery_trickle_min_percent",
                    RecoveryEncodingPolicy.BATTERY_TRICKLE_MIN_PERCENT
                )
                put(
                    "aac_recovery_battery_trickle_min_backlog_age_ms",
                    RecoveryEncodingPolicy.BATTERY_TRICKLE_MIN_BACKLOG_AGE_MS
                )
                put(
                    "aac_recovery_battery_trickle_cooldown_ms",
                    RecoveryEncodingPolicy.BATTERY_TRICKLE_COOLDOWN_MS
                )
                if (lastBatteryRecoveryAttemptMs > 0L) {
                    put(
                        "aac_recovery_battery_trickle_last_attempt_at_ms",
                        lastBatteryRecoveryAttemptMs
                    )
                    put(
                        "aac_recovery_battery_trickle_next_attempt_at_ms",
                        lastBatteryRecoveryAttemptMs + RecoveryEncodingPolicy.BATTERY_TRICKLE_COOLDOWN_MS
                    )
                }
                put("diagnostic_log_schema_version", diagnosticLog.schemaVersion)
                diagnosticLog.sessionId?.let { put("diagnostic_log_session_id", it) }
                put("diagnostic_log_segment_sequence", diagnosticLog.sequence)
                put("diagnostic_log_active_bytes", diagnosticLog.activeBytes)
                put("diagnostic_log_pending_segments", diagnosticLog.pendingSegments)
                put("diagnostic_log_pending_bytes", diagnosticLog.pendingBytes)
                put("diagnostic_log_ledger_bytes", diagnosticLog.ledgerBytes)
                put("diagnostic_log_dropped_writes", diagnosticLog.droppedWrites)
                diagnosticLog.lastSegmentSha256?.let { put("diagnostic_log_last_segment_sha256", it) }
                put("battery_profile_name", "16h_mic_always_on")
                put("battery_target_runtime_ms", RecorderBatteryLifePolicy.TARGET_RUNTIME_MS)
                put(
                    "battery_target_max_drain_percent_per_hour",
                    RecorderBatteryLifePolicy.TARGET_MAX_DRAIN_PERCENT_PER_HOUR
                )
                put("recording_upload_interval_ms", RECORDING_UPLOAD_INTERVAL_MS)
                put("recording_upload_policy", RecordingUploadBudgetPolicy.POLICY)
                put("recording_upload_strategy", RecordingUploadBudgetPolicy.STRATEGY)
                put("recording_upload_trickle_interval_ms", RecorderBatteryLifePolicy.RECORDING_UPLOAD_TRICKLE_INTERVAL_MS)
                put(
                    "recording_upload_backlog_drain_retry_ms",
                    RecorderBatteryLifePolicy.RECORDING_UPLOAD_BACKLOG_DRAIN_RETRY_MS
                )
                put(
                    "recording_upload_normal_max_files_per_window",
                    RecorderBatteryLifePolicy.RECORDING_UPLOAD_NORMAL_MAX_FILES_PER_WINDOW
                )
                put(
                    "recording_upload_charging_max_files_per_window",
                    RecorderBatteryLifePolicy.RECORDING_UPLOAD_CHARGING_MAX_FILES_PER_WINDOW
                )
                put(
                    "recording_upload_pressure_max_files_per_window",
                    RecorderBatteryLifePolicy.RECORDING_UPLOAD_PRESSURE_MAX_FILES_PER_WINDOW
                )
                put(
                    "recording_upload_critical_max_files_per_window",
                    RecorderBatteryLifePolicy.RECORDING_UPLOAD_CRITICAL_MAX_FILES_PER_WINDOW
                )
                put(
                    "recording_upload_force_max_files_per_window",
                    RecorderBatteryLifePolicy.RECORDING_UPLOAD_FORCE_MAX_FILES_PER_WINDOW
                )
                put(
                    "recording_upload_force_critical_max_files_per_window",
                    RecorderBatteryLifePolicy.RECORDING_UPLOAD_FORCE_CRITICAL_MAX_FILES_PER_WINDOW
                )
                put("health_upload_interval_ms", HEALTH_UPLOAD_INTERVAL_MS)
                put("investigation_upload_interval_ms", INVESTIGATION_UPLOAD_INTERVAL_MS)
                put("agent_face_sync_interval_ms", AGENT_FACE_SYNC_INTERVAL_MS)
                put("agent_face_render_interval_ms", RecorderBatteryLifePolicy.AGENT_FACE_RENDER_INTERVAL_MS)
                put("main_activity_refresh_ms", RecorderBatteryLifePolicy.MAIN_ACTIVITY_REFRESH_MS)
                put("startup_recording_upload_enabled", RecorderBatteryLifePolicy.STARTUP_RECORDING_UPLOAD_ENABLED)
                put("startup_health_upload_enabled", RecorderBatteryLifePolicy.STARTUP_HEALTH_UPLOAD_ENABLED)
                put("startup_agent_face_sync_enabled", RecorderBatteryLifePolicy.STARTUP_AGENT_FACE_SYNC_ENABLED)
                put("startup_battery_telemetry_enabled", RecorderBatteryLifePolicy.STARTUP_BATTERY_TELEMETRY_ENABLED)
                put("battery_telemetry_interval_ms", BATTERY_TELEMETRY_INTERVAL_MS)
                put("mic_health_check_interval_ms", PERIODIC_STATUS_INTERVAL_MS)
                put("mic_heartbeat_interval_ms", MIC_HEARTBEAT_INTERVAL_MS)
                put("routine_maintenance_interval_ms", ROUTINE_MAINTENANCE_INTERVAL_MS)
                put("status_snapshot_interval_ms", STATUS_SNAPSHOT_INTERVAL_MS)
                put("audio_progress_log_interval_ms", AUDIO_PROGRESS_LOG_INTERVAL_MS)
                put("watchdog_healthy_restart_interval_ms", WATCHDOG_HEALTHY_RESTART_INTERVAL_MS)
                put("watchdog_immediate_restart_delay_ms", WATCHDOG_IMMEDIATE_RESTART_DELAY_MS)
                put("health_presentation_refresh_min_ms", HEALTH_PRESENTATION_REFRESH_MIN_MS)
                put("health_presentation_refresh_keepalive_ms", HEALTH_PRESENTATION_REFRESH_KEEPALIVE_MS)
                put("heart_rate_complication_refresh_min_ms", HEART_RATE_COMPLICATION_REFRESH_MIN_MS)
                put("heart_rate_complication_refresh_keepalive_ms", HEART_RATE_COMPLICATION_REFRESH_KEEPALIVE_MS)
                put("dynamic_face_event_emit_interval_ms", RecorderBatteryLifePolicy.DYNAMIC_FACE_EVENT_EMIT_INTERVAL_MS)
                put("complication_event_emit_interval_ms", RecorderBatteryLifePolicy.COMPLICATION_EVENT_EMIT_INTERVAL_MS)
                put("stress_event_emit_interval_ms", RecorderBatteryLifePolicy.STRESS_EVENT_EMIT_INTERVAL_MS)
                put(
                    "stress_event_keepalive_interval_ms",
                    RecorderBatteryLifePolicy.STRESS_EVENT_KEEPALIVE_INTERVAL_MS
                )
                put(
                    "continuous_health_services_measure_enabled",
                    RecorderBatteryLifePolicy.CONTINUOUS_HEALTH_SERVICES_MEASURE_ENABLED
                )
                put(
                    "raw_heart_rate_sensor_fallback_enabled",
                    RecorderBatteryLifePolicy.RAW_HEART_RATE_SENSOR_FALLBACK_ENABLED
                )
                put("raw_heartbeat_hrv_enabled", RecorderBatteryLifePolicy.RAW_HEARTBEAT_HRV_ENABLED)
                put(
                    "samsung_heart_rate_continuous_hrv_enabled",
                    RecorderBatteryLifePolicy.SAMSUNG_HEART_RATE_CONTINUOUS_HRV_ENABLED
                )
                put(
                    "samsung_eda_continuous_tracking_enabled",
                    RecorderBatteryLifePolicy.SAMSUNG_EDA_CONTINUOUS_TRACKING_ENABLED
                )
                put(
                    "continuous_samsung_health_sensor_tracking_enabled",
                    RecorderBatteryLifePolicy.CONTINUOUS_SAMSUNG_HEALTH_SENSOR_TRACKING_ENABLED
                )
                put(
                    "samsung_heart_rate_continuous_hrv_emit_interval_ms",
                    RecorderBatteryLifePolicy.SAMSUNG_HEART_RATE_CONTINUOUS_HRV_EMIT_INTERVAL_MS
                )
                put(
                    "samsung_heart_rate_continuous_diagnostic_interval_ms",
                    RecorderBatteryLifePolicy.SAMSUNG_HEART_RATE_CONTINUOUS_DIAGNOSTIC_INTERVAL_MS
                )
                put("passive_heart_rate_enabled", RecorderBatteryLifePolicy.PASSIVE_HEART_RATE_ENABLED)
                put("passive_user_activity_enabled", RecorderBatteryLifePolicy.PASSIVE_USER_ACTIVITY_ENABLED)
                put("passive_activity_min_update_interval_ms", RecorderBatteryLifePolicy.PASSIVE_ACTIVITY_MIN_UPDATE_INTERVAL_MS)
                put("rejected_activity_diagnostic_min_interval_ms", RecorderBatteryLifePolicy.REJECTED_ACTIVITY_DIAGNOSTIC_MIN_INTERVAL_MS)
                put("passive_daily_metrics_enabled", RecorderBatteryLifePolicy.PASSIVE_DAILY_METRICS_ENABLED)
                put(
                    "accelerometer_movement_summary_enabled",
                    RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_SUMMARY_ENABLED
                )
                put(
                    "accelerometer_movement_summary_interval_ms",
                    RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_SUMMARY_INTERVAL_MS
                )
                put(
                    "accelerometer_movement_min_samples",
                    RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_MIN_SAMPLES
                )
                put(
                    "accelerometer_movement_active_std_g",
                    RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_ACTIVE_STD_G
                )
                put(
                    "accelerometer_movement_active_max_delta_g",
                    RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_ACTIVE_MAX_DELTA_G
                )
                put("uploads_attempted", totalUploadsAttempted)
                put("uploads_succeeded", totalUploadsSucceeded)
                put("uploads_failed", totalUploadsFailed)
                put("pending_local_chunks", pendingLocalChunks)
                put("recording_upload_batch_limit", recordingUploadBudget.maxFiles)
                put("recording_upload_pending_at_decision", recordingUploadBudget.pendingAtDecision)
                put(
                    "recording_upload_expected_remaining_after_batch",
                    recordingUploadBudget.expectedRemainingAfterBatch
                )
                put("recording_upload_budget_reason", recordingUploadBudget.reason)
                RecordingUploadBatchEvidence.putInto(
                    json = this,
                    strategy = RecordingUploadBudgetPolicy.STRATEGY,
                    batchLimit = recordingUploadBudget.maxFiles,
                    pendingAtDecision = recordingUploadBudget.pendingAtDecision,
                    expectedRemainingAfterBatch = recordingUploadBudget.expectedRemainingAfterBatch,
                    lastBatchLimit = lastRecordingUploadBatchLimit,
                    lastBatchPendingAtStart = lastRecordingUploadBatchPendingAtStart,
                    lastBatchAttempted = lastRecordingUploadBatchAttempted,
                    lastBatchSucceeded = lastRecordingUploadBatchSucceeded,
                    lastBatchFailed = lastRecordingUploadBatchFailed,
                    lastBatchRemaining = lastRecordingUploadBatchRemaining,
                    lastBatchReason = lastRecordingUploadBatchReason
                )
                put(
                    "recording_upload_warning",
                    isRecordingUploadWarning(
                        uploadsFailed = totalUploadsFailed,
                        pendingChunks = pendingLocalChunks,
                        driveStatus = lastDriveStatus
                    )
                )
                put("pending_local_bytes", getStorageUsed())
                put("pending_upload_running", pendingUploadRunning)
                put("force_rotate_requested", forceRotateRequested)
                put("last_upload_status", lastUploadStatus)
                if (lastMicUploadCompletedMs > 0L) {
                    put("mic_last_upload_completed_ms", lastMicUploadCompletedMs)
                }
                put("last_drive_status", lastDriveStatus)
                put("drive_policy_work", lastDrivePolicyWork)
                put("drive_policy_reason", lastDrivePolicyReason)
                if (lastDriveBackoffUntilMs > 0L) put("drive_backoff_until_ms", lastDriveBackoffUntilMs)
                val globalDriveBackoff = driveRetryBackoff.snapshot("drive_all", now)
                put("drive_backoff_failure_count", globalDriveBackoff.failureCount)
                globalDriveBackoff.lastFailureKind?.let { put("drive_backoff_last_failure_kind", it) }
                put("drive_metered_window_bytes", globalDriveBackoff.meteredBytesUsed)
                if (globalDriveBackoff.meteredWindowStartedAtMs > 0L) {
                    put("drive_metered_window_started_at_ms", globalDriveBackoff.meteredWindowStartedAtMs)
                }
                putDriveDiagnostic(driveUploader.diagnosticSnapshot())
                DriveTransferAttributionFields.putInto(this, currentDriveTransferAttribution())
                put("last_unexpected_status", lastUnexpectedStatus)
                put("read_errors", totalReadErrors)
                val latestHealth = healthMetricsStore.refreshLatestFreshness(now)
                put("health_status", latestHealth.status)
                put("health_upload_status", lastHealthUploadStatus)
                put("health_upload_running", healthUploadRunning)
                lastHealthUploadedPath?.let { put("health_last_uploaded_path", it) }
                lastHealthFailedPath?.let { put("health_last_failed_path", it) }
                if (lastHealthUploadCompletedMs > 0) put("health_last_upload_completed_ms", lastHealthUploadCompletedMs)
                val healthPending = healthMetricsStore.pendingSummary()
                val agentMetrics = readAgentMetrics()
                val wordsToday = agentMetrics?.optInt("words_today", 0)?.takeIf { it > 0 }
                put("health_pending_batches", healthPending.batches)
                put("health_pending_bytes", healthPending.bytes)
                put("health_upload_warning", isHealthUploadWarning(lastHealthUploadStatus, healthPending.batches))
                healthPending.oldestBatch?.let { put("health_oldest_pending_batch", it) }
                healthPending.newestBatch?.let { put("health_newest_pending_batch", it) }
                if (latestHealth.healthCapabilitiesAtMs > 0) put("health_capabilities_at_ms", latestHealth.healthCapabilitiesAtMs)
                if (latestHealth.androidSensorCapabilitiesAtMs > 0) {
                    put("android_sensor_capabilities_at_ms", latestHealth.androidSensorCapabilitiesAtMs)
                }
                put("health_services_measure_data_types", JSONArray(latestHealth.healthServicesMeasureDataTypes))
                put("health_services_passive_data_types", JSONArray(latestHealth.healthServicesPassiveDataTypes))
                put("samsung_health_sensor_tracker_types", JSONArray(latestHealth.samsungHealthSensorTrackerTypes))
                put(
                    "samsung_health_sensor_started_tracker_types",
                    JSONArray(latestHealth.samsungHealthSensorStartedTrackerTypes)
                )
                put(
                    "samsung_health_sensor_tracker_start_errors",
                    JSONArray(latestHealth.samsungHealthSensorTrackerStartErrors)
                )
                latestHealth.samsungHealthSensorSdkAvailable?.let { put("samsung_health_sensor_sdk_available", it) }
                latestHealth.samsungHealthPlatformConnected?.let { put("samsung_health_platform_connected", it) }
                latestHealth.samsungHealthConnectionErrorCode?.let {
                    put("samsung_health_connection_error_code", it)
                }
                latestHealth.samsungHealthConnectionErrorName?.takeIf { it.isNotBlank() }
                    ?.let { put("samsung_health_connection_error_name", it) }
                latestHealth.samsungHealthConnectionResolutionAvailable
                    ?.let { put("samsung_health_connection_resolution_available", it) }
                latestHealth.samsungHeartRateIbiSupported?.let { put("samsung_heart_rate_ibi_supported", it) }
                latestHealth.samsungHeartRateTrackerStarted?.let { put("samsung_heart_rate_tracker_started", it) }
                latestHealth.samsungPpgContinuousSupported?.let { put("samsung_ppg_continuous_supported", it) }
                latestHealth.samsungEdaContinuousSupported?.let { put("samsung_eda_continuous_supported", it) }
                latestHealth.samsungEdaTrackerStarted?.let { put("samsung_eda_tracker_started", it) }
                latestHealth.samsungMfBiaOnDemandSupported?.let { put("samsung_mf_bia_on_demand_supported", it) }
                latestHealth.heartRateMeasureSupported?.let { put("heart_rate_measure_supported", it) }
                latestHealth.heartRatePassiveSupported?.let { put("heart_rate_passive_supported", it) }
                latestHealth.dailyStepsSupported?.let { put("daily_steps_supported", it) }
                latestHealth.dailyCaloriesSupported?.let { put("daily_calories_supported", it) }
                latestHealth.dailyDistanceSupported?.let { put("daily_distance_supported", it) }
                latestHealth.rawHeartBeatSensorAvailable?.let { put("raw_heart_beat_sensor_available", it) }
                latestHealth.rawHeartBeatSensorName
                    ?.takeIf { latestHealth.rawHeartBeatSensorAvailable == true }
                    ?.let { put("raw_heart_beat_sensor_name", it) }
                latestHealth.rawHeartRateSensorAvailable?.let { put("raw_heart_rate_sensor_available", it) }
                latestHealth.rawHeartRateSensorName
                    ?.takeIf { latestHealth.rawHeartRateSensorAvailable == true }
                    ?.let { put("raw_heart_rate_sensor_name", it) }
                HealthEvidenceEventFields.putInto(this, latestHealth, now)
                AdaptiveBatteryEvidenceFields.putInto(this, adaptivePlan)
                copyLastKnownStressFieldsFrom(latestHealth)
                copyNewestLastKnownStressFieldsFrom(
                    previousBridgeStatus,
                    readLastKnownStressSnapshot(dir)
                )
                val dynamicFaceStatus = healthPresentationStatus(
                    latestHealth = latestHealth,
                    runtime = healthPresentationRuntime(
                        healthPending = healthPending,
                        wordsToday = wordsToday,
                        micSessionState = micSessionState
                    )
                )
                val agentFacePayload = agentFaceStore.read()
                val agentFaceRejection = agentFaceStore.readLastRejection()
                val watchFaceDecision = WatchFaceDecisionSelector.select(dynamicFaceStatus, agentFacePayload, now)
                val agentPolicyStatus = dynamicFaceStatus.copy(
                    batteryFields = StatusBatteryFields(
                        batteryLevel = lastBatteryLevel.takeIf { it in 0..100 },
                        batteryCharging = lastBatteryCharging,
                        batteryDrainPercentPerHour = lastBatteryDrainPerHour.takeIf {
                            lastBatteryLevel in 0..100 && it.isFinite()
                        }
                    )
                )
                DynamicFaceBridgeFields.putInto(
                    json = this,
                    state = watchFaceDecision.selectedDynamicFace,
                    atMs = now,
                    presentation = watchFaceDecision.presentation,
                    status = dynamicFaceStatus,
                    competingState = watchFaceDecision.competingDynamicCandidate
                )
                healthMetricsStore.recordDynamicFaceDecision(
                    state = watchFaceDecision.dynamicCandidate,
                    status = dynamicFaceStatus,
                    payload = agentFacePayload,
                    triggerEvent = event,
                    atMs = now,
                    presentation = watchFaceDecision.presentation,
                    latestHealth = latestHealth,
                    competingDynamicState = watchFaceDecision.competingDynamicCandidate,
                    agentExecutionDecision = watchFaceDecision.agentExecutionDecision
                )
                ComplicationInsightBridgeFields.putInto(
                    this,
                    watchFaceDecision.presentation,
                    now,
                    dynamicFaceStatus,
                    candidateDynamicState = watchFaceDecision.dynamicCandidate,
                    selectedDynamicState = watchFaceDecision.selectedDynamicFace,
                    competingDynamicState = watchFaceDecision.competingDynamicCandidate
                )
                healthMetricsStore.recordComplicationInsight(
                    presentation = watchFaceDecision.presentation,
                    status = dynamicFaceStatus,
                    payload = agentFacePayload,
                    triggerEvent = event,
                    atMs = now,
                    latestHealth = latestHealth,
                    candidateDynamicState = watchFaceDecision.dynamicCandidate,
                    selectedDynamicState = watchFaceDecision.selectedDynamicFace,
                    competingDynamicState = watchFaceDecision.competingDynamicCandidate
                )
                AgentFaceAuditFields.putInto(
                    json = this,
                    payload = agentFacePayload,
                    nowMs = now,
                    candidateDynamicState = watchFaceDecision.dynamicCandidate,
                    selectedDynamicState = watchFaceDecision.selectedDynamicFace,
                    competingDynamicState = watchFaceDecision.competingDynamicCandidate,
                    presentationMode = watchFaceDecision.presentation.mode
                )
                AgentFaceDrivePayloadRejectionFields.putInto(
                    json = this,
                    rejection = agentFaceRejection,
                    nowMs = now
                )
                AgentExecutorBridgeFields.putInto(
                    json = this,
                    status = agentPolicyStatus,
                    payload = agentFacePayload,
                    nowMs = now,
                    localDynamic = watchFaceDecision.localDynamicCandidate,
                    agentDynamic = watchFaceDecision.agentDynamicCandidate
                )
                WatchFaceDecisionTraceFields.putInto(
                    json = this,
                    surface = "status_bridge",
                    presentation = watchFaceDecision.presentation,
                    status = agentPolicyStatus,
                    payload = agentFacePayload,
                    nowMs = now,
                    candidateDynamicState = watchFaceDecision.dynamicCandidate,
                    selectedDynamicState = watchFaceDecision.selectedDynamicFace,
                    competingDynamicState = watchFaceDecision.competingDynamicCandidate,
                    localDynamic = watchFaceDecision.localDynamicCandidate,
                    agentDynamic = watchFaceDecision.agentDynamicCandidate,
                    executionDecision = watchFaceDecision.agentExecutionDecision
                )
                if (lastBatteryLevel in 0..100) {
                    put("battery_level", lastBatteryLevel)
                    put("battery_charging", lastBatteryCharging)
                    put("battery_window_start_ms", lastBatteryWindowStartMs)
                    put("battery_drain_percent", lastBatteryDrainPercent)
                    put("battery_drain_percent_per_hour", lastBatteryDrainPerHour)
                    put("battery_average_drain_percent_per_hour", lastBatteryAverageDrainPerHour)
                    put("battery_observed_discharge_ms", lastBatteryObservedDischargeMs)
                    put("battery_observed_drain_percent", lastBatteryObservedDrainPercent)
                    val actionableDrain = BatteryDrainConfidencePolicy.actionableDrainPercentPerHour(
                        drainPercentPerHour = lastBatteryDrainPerHour,
                        observedDischargeMs = lastBatteryObservedDischargeMs,
                        observedDrainPercent = lastBatteryObservedDrainPercent
                    )
                    put("battery_adaptive_drain_actionable", actionableDrain != null)
                    actionableDrain?.let { put("battery_adaptive_drain_percent_per_hour", it) }
                    lastBatteryStatus?.let { put("battery_status", it) }
                    lastBatteryHealth?.let { put("battery_health", it) }
                    lastBatteryPlugged?.let { put("battery_plugged", it) }
                    lastBatteryVoltageMv?.let { put("battery_voltage_mv", it) }
                    lastBatteryTemperatureTenthsC?.let {
                        put("battery_temperature_tenths_c", it)
                        put("battery_temperature_c", it / 10.0)
                    }
                    lastBatteryCurrentNowUa?.let { put("battery_current_now_ua", it) }
                    lastBatteryCurrentAverageUa?.let { put("battery_current_average_ua", it) }
                    lastBatteryChargeCounterUah?.let { put("battery_charge_counter_uah", it) }
                    lastBatteryEnergyCounterNwh?.let { put("battery_energy_counter_nwh", it) }
                }
                agentMetrics?.let { metrics ->
                    metrics.optInt("words_today", 0).takeIf { it > 0 }?.let { put("words_today", it) }
                    metrics.optString("summary", "").takeIf { it.isNotBlank() }?.let { put("agent_summary", it) }
                }
                put("skill_hint", "Pull with: adb shell 'run-as ai.etti.clawhark cat files/status/clawhark_status.json'")
            }
            File(dir, "clawhark_status.json").writeTextAtomically(status.toString(2))
            AppLog.d(TAG, "Bridge status written: $event")
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed to write bridge status", e)
        }
    }

    private fun readBridgeStatusJsonOrNull(file: File): JSONObject? {
        if (!file.exists()) return null
        return try {
            JSONObject(file.readText())
        } catch (_: Exception) {
            null
        }
    }

    private fun JSONObject.putPackageVersions(versions: PackageVersionState) {
        versions.app.versionName?.let { put("app_version_name", it) }
        versions.app.versionCode?.let { put("app_version_code", it) }
        put("watchface_package_installed", versions.watchface.installed)
        versions.watchface.versionName?.let { put("watchface_version_name", it) }
        versions.watchface.versionCode?.let { put("watchface_version_code", it) }
        put("watchface_version_aligned", versions.watchfaceAligned)
    }

    private fun currentPackageVersions(): PackageVersionState {
        return PackageVersionState(
            app = packageVersion(packageName),
            watchface = packageVersion(WATCHFACE_PACKAGE_NAME)
        )
    }

    private fun packageVersion(targetPackage: String): PackageVersionInfo {
        return try {
            val info = packageManager.getPackageInfo(targetPackage, 0)
            PackageVersionInfo(
                installed = true,
                versionName = info.versionName,
                versionCode = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                    info.longVersionCode
                } else {
                    @Suppress("DEPRECATION")
                    info.versionCode.toLong()
                }
            )
        } catch (_: PackageManager.NameNotFoundException) {
            PackageVersionInfo(installed = false, versionName = null, versionCode = null)
        }
    }

    private fun readAgentMetrics(): JSONObject? {
        return try {
            val file = File(File(filesDir, "status"), "agent_metrics.json")
            if (file.exists()) JSONObject(file.readText()) else null
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed to read agent metrics", e)
            null
        }
    }

    private fun JSONObject.putDriveDiagnostic(diagnostic: DriveDiagnosticSnapshot) {
        put("drive_last_operation", diagnostic.operation)
        put("drive_last_stage", diagnostic.stage)
        diagnostic.success?.let { put("drive_last_success", it) }
        diagnostic.httpCode?.let { put("drive_last_http_code", it) }
        diagnostic.errorKind?.takeIf { it.isNotBlank() }?.let { put("drive_last_error_kind", it) }
        if (diagnostic.atMs > 0L) put("drive_last_diagnostic_at_ms", diagnostic.atMs)
        put("drive_consecutive_failures", diagnostic.consecutiveFailures)
        put("drive_token_refresh_count", diagnostic.tokenRefreshCount)
        put("drive_folder_known", diagnostic.folderKnown)
        diagnostic.accountEmail?.takeIf { it.isNotBlank() }?.let { put("drive_account_email", it) }
        diagnostic.accountDisplayName?.takeIf { it.isNotBlank() }?.let { put("drive_account_display_name", it) }
        diagnostic.accountPermissionId?.takeIf { it.isNotBlank() }?.let { put("drive_account_permission_id", it) }
        if (diagnostic.accountIdentityAtMs > 0L) put("drive_account_identity_at_ms", diagnostic.accountIdentityAtMs)
        diagnostic.accountIdentityErrorKind
            ?.takeIf { it.isNotBlank() }
            ?.let { put("drive_account_identity_error_kind", it) }
    }

    private fun uploadPendingRecordings(force: Boolean = false, reason: String = "pending-upload") {
        if (!force) maybeRelayToPhone(reason)
        if (manualUploadRunning) return
        val now = System.currentTimeMillis()
        val adaptivePlan = currentAdaptiveBatteryPlan(now)
        val recordingUploadIntervalMs = AdaptiveBatteryCadencePolicy.intervalMs(
            adaptivePlan,
            AdaptiveBatteryWork.RecordingUpload
        )
        if (!AdaptiveBatteryCadencePolicy.shouldRun(
                force = force,
                nowMs = now,
                lastAtMs = lastRecordingUploadMs,
                plan = adaptivePlan,
                work = AdaptiveBatteryWork.RecordingUpload
            )
        ) {
            AppLog.d(
                TAG,
                "Skipping recording upload for '$reason' " +
                    "(adaptive interval active: ${recordingUploadIntervalMs / 60000}m, " +
                    "pressure=${adaptivePlan.pressure})"
            )
            return
        }
        if (pendingUploadRunning) {
            AppLog.d(TAG, "Pending upload retry already running")
            return
        }

        val pending = getRecordings(includeRawRecovery = force)
        if (pending.isEmpty()) {
            AppLog.d(TAG, "No pending local recordings to upload")
            return
        }
        val networkDecision = routineDriveDecision(
            operation = "recording_upload",
            work = RoutineDriveWork.Recording,
            force = force,
            nowMs = now
        )
        if (!networkDecision.allowed) {
            lastUploadStatus = "DEFERRED ${networkDecision.reason}"
            AppLog.i(
                TAG,
                "☁️ Recording upload deferred for '$reason': ${pending.size} pending, " +
                    "policy=${networkDecision.reason}"
            )
            return
        }
        val budget = RecordingUploadBudgetPolicy.budget(
            plan = adaptivePlan,
            pendingCount = pending.size,
            force = force
        )
        val policyLimit = networkDecision.maxAudioFiles.takeIf { it > 0 } ?: budget.maxFiles
        val effectiveLimit = minOf(budget.maxFiles, policyLimit)
        lastRecordingUploadBatchLimit = effectiveLimit
        lastRecordingUploadBatchPendingAtStart = pending.size
        lastRecordingUploadBatchAttempted = 0
        lastRecordingUploadBatchSucceeded = 0
        lastRecordingUploadBatchFailed = 0
        lastRecordingUploadBatchRemaining = pending.size
        lastRecordingUploadBatchReason = budget.reason
        if (effectiveLimit <= 0) {
            lastRecordingUploadMs = now
            lastUploadStatus = "DEFERRED ${budget.reason}"
            AppLog.i(
                TAG,
                "☁️ Recording upload deferred by budget for '$reason': " +
                    "pending=${pending.size}, pressure=${adaptivePlan.pressure}, budget=${budget.maxFiles}"
            )
            writeBridgeStatus("pending-upload-budget-deferred")
            return
        }
        val selectedByCount = pending.take(effectiveLimit)
        val selected = if (networkDecision.maxMeteredBytes in 1 until Long.MAX_VALUE) {
            val bounded = mutableListOf<File>()
            var bytes = 0L
            selectedByCount.forEach { file ->
                if (bytes + file.length() <= networkDecision.maxMeteredBytes) {
                    bounded += file
                    bytes += file.length()
                }
            }
            bounded
        } else {
            selectedByCount
        }
        if (selected.isEmpty()) {
            lastUploadStatus = "DEFERRED metered byte budget"
            AppLog.i(TAG, "☁️ Recording upload deferred because no finalized file fits the metered byte budget")
            return
        }

        pendingUploadRunning = true
        lastRecordingUploadMs = now
        beginDriveTransferSession("recording_upload", budget.reason, now)
        writeBridgeStatus("pending-upload-started")
        scope.launch {
            recordingUploadMutex.withLock {
                AppLog.i(
                    TAG,
                    "☁️ Uploading ${selected.size}/${pending.size} pending local recording(s): " +
                        "$reason (${budget.reason})"
                )
                try {
                    for (file in selected) {
                        if (!file.exists()) continue
                        AppLog.i(TAG, "☁️ Pending upload starting: ${file.name} (${file.length() / 1024}KB)")
                        totalUploadsAttempted++
                        lastRecordingUploadBatchAttempted = (lastRecordingUploadBatchAttempted ?: 0) + 1
                        val startMs = System.currentTimeMillis()
                        val ok = withSerializedDriveOperation("recording-upload") {
                            driveUploader.uploadFile(file)
                        }
                        appendLatestDriveManifestEvidence(
                            startMs,
                            emitTransferAttribution = false,
                            operationFilter = "recording_upload"
                        )
                        val elapsed = System.currentTimeMillis() - startMs
                        recordDriveOutcome("recording_upload", ok, if (ok) file.length() else 0L)
                        if (ok) {
                            totalUploadsSucceeded++
                            lastRecordingUploadBatchSucceeded = (lastRecordingUploadBatchSucceeded ?: 0) + 1
                            lastMicUploadCompletedMs = System.currentTimeMillis()
                            uploadContinuityPrefs.edit()
                                .putLong(KEY_LAST_MIC_UPLOAD_COMPLETED_MS, lastMicUploadCompletedMs)
                                .apply()
                            file.delete()
                            lastUploadStatus = "OK ${file.name}"
                            updateNotification(listeningNotificationText())
                            AppLog.i(
                                TAG,
                                "☁️ Pending upload SUCCESS: ${file.name} in ${elapsed}ms " +
                                    "(${totalUploadsSucceeded}/${totalUploadsAttempted})"
                            )
                        } else {
                            totalUploadsFailed++
                            lastRecordingUploadBatchFailed = (lastRecordingUploadBatchFailed ?: 0) + 1
                            lastUploadStatus = "FAILED ${file.name}"
                            lastUnexpectedStatus = "Pending upload failed: ${file.name}"
                            updateNotification("Recording · upload failed")
                            AppLog.e(
                                TAG,
                                "☁️ Pending upload FAILED: ${file.name} after ${elapsed}ms; leaving remaining files on device"
                            )
                            scheduleRecordingUploadRetrySoon()
                            logBatteryStatus()
                            logAudioState()
                            maybeUploadInvestigationLogs("pending-upload-failed", recordingFile = file)
                            break
                        }
                    }
                    val remaining = getRecordings(includeRawRecovery = force).size
                    lastRecordingUploadBatchRemaining = remaining
                    if ((lastRecordingUploadBatchFailed ?: 0) == 0 && remaining > 0) {
                        lastUploadStatus =
                            "OK ${lastRecordingUploadBatchSucceeded ?: 0}/${pending.size} budgeted; $remaining remain"
                        scheduleRecordingBacklogDrainSoon()
                    }
                } finally {
                    pendingUploadRunning = false
                    appendDriveTransferAttribution("recording-upload-batch-finished", finishSession = true)
                    writeBridgeStatus("pending-upload-finished")
                }
            }
        }
    }

    private fun scheduleWatchdog(immediate: Boolean = false) {
        try {
            val alarmManager = getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(this, BootReceiver::class.java).apply {
                action = BootReceiver.ACTION_WATCHDOG_RESTART
            }
            val pending = PendingIntent.getBroadcast(
                this,
                1001,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val delayMs = if (immediate) {
                WATCHDOG_IMMEDIATE_RESTART_DELAY_MS
            } else {
                WATCHDOG_HEALTHY_RESTART_INTERVAL_MS
            }
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                System.currentTimeMillis() + delayMs,
                pending
            )
            AppLog.d(TAG, "Watchdog scheduled in ${delayMs / 1000}s")
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed to schedule watchdog", e)
        }
    }

    private fun cancelWatchdog() {
        try {
            val alarmManager = getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(this, BootReceiver::class.java).apply {
                action = BootReceiver.ACTION_WATCHDOG_RESTART
            }
            val pending = PendingIntent.getBroadcast(
                this,
                1001,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            alarmManager.cancel(pending)
            AppLog.d(TAG, "Watchdog cancelled")
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed to cancel watchdog", e)
        }
    }

    fun getChunkDir(): File {
        val dir = File(filesDir, "recordings")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private data class ActiveNetworkState(val connected: Boolean, val unmetered: Boolean)

    private fun activeNetworkState(): ActiveNetworkState {
        return try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return ActiveNetworkState(connected = false, unmetered = false)
            val network = cm.activeNetwork ?: return ActiveNetworkState(false, false)
            val caps = cm.getNetworkCapabilities(network) ?: return ActiveNetworkState(false, false)
            ActiveNetworkState(
                connected = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
                unmetered = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            )
        } catch (e: Exception) {
            AppLog.w(TAG, "Could not read active network state: ${e.message}")
            ActiveNetworkState(connected = false, unmetered = false)
        }
    }

    private fun routineDriveDecision(
        operation: String,
        work: RoutineDriveWork,
        force: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): NetworkUploadDecision {
        val network = activeNetworkState()
        if (force) {
            driveRetryBackoff.reset(operation)
            driveRetryBackoff.reset("drive_all")
        } else if (driveRetryBackoff.resetForMeaningfulNetworkChange(
                connected = network.connected,
                unmetered = network.unmetered
            )
        ) {
            AppLog.recordEvidence(
                "drive_backoff_reset_network_change",
                JSONObject()
                    .put("operation", operation)
                    .put("connected", network.connected)
                    .put("unmetered", network.unmetered)
            )
        }
        val backoff = driveRetryBackoff.snapshot(operation, nowMs)
        val globalBackoff = driveRetryBackoff.snapshot("drive_all", nowMs)
        if (!driveRetryBackoff.canAttempt("drive_all", nowMs, force) ||
            !driveRetryBackoff.canAttempt(operation, nowMs, force)
        ) {
            lastDrivePolicyWork = work.name
            lastDrivePolicyReason = "retry_backoff"
            lastDriveBackoffUntilMs = maxOf(backoff.nextAttemptAtMs, globalBackoff.nextAttemptAtMs)
            return NetworkUploadDecision(false, "retry_backoff")
        }
        val oldestAtMs = oldestRoutineArtifactAtMs(work)
        val backlogAgeMs = if (oldestAtMs > 0L && nowMs >= oldestAtMs) nowMs - oldestAtMs else 0L
        val total = filesDir.totalSpace
        val storagePressurePercent = if (total > 0L) {
            (((total - filesDir.usableSpace).coerceAtLeast(0L) * 100L) / total).toInt().coerceIn(0, 100)
        } else {
            0
        }
        val decision = NetworkUploadPolicy.decide(
            connected = network.connected,
            unmetered = network.unmetered,
            charging = lastBatteryCharging,
            batteryPercent = lastBatteryLevel,
            backlogAgeMs = backlogAgeMs,
            storagePressurePercent = storagePressurePercent,
            meteredBytesUsedInWindow = globalBackoff.meteredBytesUsed,
            force = force,
            wifiOnlyEnabled = RecorderSettings.isUploadWifiOnly(this),
            batteryPressure = currentAdaptiveBatteryPlan(nowMs).pressure
        )
        lastDrivePolicyWork = work.name
        lastDrivePolicyReason = decision.reason
        lastDriveBackoffUntilMs = backoff.nextAttemptAtMs
        return decision
    }

    private fun oldestRoutineArtifactAtMs(work: RoutineDriveWork): Long {
        val candidates = when (work) {
            RoutineDriveWork.Recording -> storedAudioArtifacts()
            RoutineDriveWork.Health -> File(filesDir, "health").walkTopDown()
                .filter { it.isFile && it.extension.equals("jsonl", true) }
                .toList()
            RoutineDriveWork.Investigation -> File(filesDir, "logs").listFiles()
                ?.filter { it.isFile && it.name.endsWith(".log.gz") }
                .orEmpty()
            RoutineDriveWork.AgentFace -> emptyList()
        }
        return candidates.minOfOrNull { it.lastModified() } ?: 0L
    }

    private fun recordDriveOutcome(operation: String, ok: Boolean, bytes: Long = 0L) {
        val now = System.currentTimeMillis()
        if (ok) {
            driveRetryBackoff.recordSuccess(operation)
            driveRetryBackoff.recordSuccess("drive_all")
            val network = activeNetworkState()
            if (network.connected && !network.unmetered && bytes > 0L) {
                driveRetryBackoff.recordMeteredBytes("drive_all", bytes, now)
            }
            lastDriveBackoffUntilMs = 0L
        } else {
            val kind = driveUploader.diagnosticSnapshot().errorKind ?: "unverified_or_failed"
            val snapshot = driveRetryBackoff.recordFailure(operation, kind, now)
            val global = driveRetryBackoff.recordFailure("drive_all", kind, now)
            lastDriveBackoffUntilMs = maxOf(snapshot.nextAttemptAtMs, global.nextAttemptAtMs)
        }
    }

    /** Google account the linked Drive resolves to, for display in settings. Null until known. */
    fun getLinkedDriveAccountEmail(): String? =
        driveUploader.diagnosticSnapshot().accountEmail?.takeIf { it.isNotBlank() }

    fun getRecordings(includeRawRecovery: Boolean = false): List<File> {
        return getChunkDir().listFiles()
            ?.filter {
                (it.extension.equals("m4a", ignoreCase = true) ||
                    (includeRawRecovery && it.extension.equals("wav", ignoreCase = true))) &&
                    it.absolutePath !in inFlightDurableChunkSnapshots
            }
            ?.sortedBy { it.name }
            ?: emptyList()
    }

    fun getStorageUsed(): Long = storedAudioArtifacts().sumOf { it.length() }

    fun clearRecordings() {
        val recordings = storedAudioArtifacts()
        recordings.forEach { it.delete() }
        totalChunks = 0
        AppLog.i(TAG, "Cleared ${recordings.size} recordings")
    }

    private fun storedAudioArtifacts(): List<File> {
        val root = getChunkDir()
        val topLevel = root.listFiles()?.filter {
            it.isFile && (it.extension.equals("m4a", true) || it.extension.equals("wav", true))
        }.orEmpty()
        val inflight = getEncodingDir().listFiles()?.filter { it.isFile }.orEmpty()
        return topLevel + inflight
    }
}
