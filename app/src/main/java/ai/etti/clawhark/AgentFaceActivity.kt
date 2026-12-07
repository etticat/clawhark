package ai.etti.clawhark

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import android.content.ComponentName
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AgentFaceActivity : Activity() {
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private lateinit var store: AgentFaceStore
    private lateinit var driveUploader: DriveUploader

    private lateinit var rootView: View
    private lateinit var backgroundImage: ImageView
    private lateinit var timeText: TextView
    private lateinit var modeText: TextView
    private lateinit var headlineText: TextView
    private lateinit var messageText: TextView
    private lateinit var itemsText: TextView
    private lateinit var statusText: TextView
    private lateinit var syncText: TextView
    private lateinit var syncButton: Button
    private lateinit var recorderToggleButton: Button
    private var driveSyncRunning = false
    private var lastAutomaticDriveSyncAtMs = 0L
    private var foregroundMicRearmRequested = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setContentView(R.layout.activity_agent_face)
        RoundScreenInsets.apply(findViewById(R.id.agentFaceScroll))
        AppLog.init(this)
        AuthManager.init(this)

        store = AgentFaceStore(this)
        driveUploader = DriveUploader(this)

        rootView = findViewById(R.id.agentFaceRoot)
        backgroundImage = findViewById(R.id.faceBackgroundImage)
        timeText = findViewById(R.id.faceTimeText)
        modeText = findViewById(R.id.faceModeText)
        headlineText = findViewById(R.id.faceHeadlineText)
        messageText = findViewById(R.id.faceMessageText)
        itemsText = findViewById(R.id.faceItemsText)
        statusText = findViewById(R.id.faceStatusText)
        syncText = findViewById(R.id.faceSyncText)
        syncButton = findViewById(R.id.faceSyncButton)
        recorderToggleButton = findViewById(R.id.faceRecorderToggleButton)

        syncButton.setOnClickListener { syncFromDrive(force = true) }
        recorderToggleButton.setOnClickListener {
            AppLog.i(TAG, "Opening Settings for recorder control; Agent Face cannot disable capture")
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        render(store.read())

        scope.launch {
            while (isActive) {
                render(store.read())
                delay(RecorderBatteryLifePolicy.AGENT_FACE_RENDER_INTERVAL_MS)
            }
        }

        syncFromDrive(force = false)
    }

    override fun onResume() {
        super.onResume()
        foregroundMicRearmRequested = false
        val forceMicRearm = isMicRearmIntent(intent)
        ensureRecordingStarted(reason = visibleLaunchReason())
        if (forceMicRearm) consumeMicRearmIntent()
        syncFromDrive(force = false)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        foregroundMicRearmRequested = false
        ensureRecordingStarted(reason = visibleLaunchReason())
        if (isMicRearmIntent(intent)) consumeMicRearmIntent()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun syncFromDrive(force: Boolean = true) {
        if (driveSyncRunning) {
            if (force) syncText.text = "Drive sync already running"
            return
        }
        val now = System.currentTimeMillis()
        if (!force && now - lastAutomaticDriveSyncAtMs < AUTOMATIC_DRIVE_SYNC_MIN_INTERVAL_MS) return
        lastAutomaticDriveSyncAtMs = now
        driveSyncRunning = true
        syncText.text = "Syncing Drive..."
        scope.launch {
            try {
                val raw = withContext(Dispatchers.IO) { driveUploader.downloadAgentFaceJson() }
                if (raw == null) {
                    syncText.text = "Drive sync unavailable"
                    render(store.read())
                } else {
                    try {
                        val payload = withContext(Dispatchers.IO) { store.save(raw) }
                        syncBackgroundImage(payload)
                        requestComplicationRefresh()
                        syncText.text = "Drive synced"
                        render(payload)
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        AppLog.e(TAG, "Downloaded invalid agent face payload", e)
                        syncText.text = drivePayloadRejectionText(e)
                        requestComplicationRefresh()
                        render(store.read())
                    }
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                AppLog.e(TAG, "Agent Face Drive sync failed", e)
                syncText.text = "Drive sync failed"
                requestComplicationRefresh()
                render(store.read())
            } finally {
                driveSyncRunning = false
            }
        }
    }

    private fun drivePayloadRejectionText(error: Throwable): String {
        val detail = error.message
            ?.lineSequence()
            ?.map { it.trim() }
            ?.firstOrNull { it.isNotEmpty() }
            ?.take(MAX_SYNC_ERROR_DETAIL_CHARS)
        return if (detail.isNullOrBlank()) {
            "Drive payload rejected"
        } else {
            "Drive payload rejected: $detail"
        }
    }

    private fun ensureRecordingStarted(reason: String) {
        if (!RecorderSettings.isRecorderEnabled(this)) return
        val status = readStatus()
        val shouldRearm = (agentFaceMicRearmNeeded(status) || isMicRearmIntent(intent)) &&
            !foregroundMicRearmRequested
        if (!shouldRearm) foregroundMicRearmRequested = false
        if (shouldRearm) {
            if (launchForegroundMicRearm(reason)) {
                foregroundMicRearmRequested = true
                return
            }
        }
        ContextCompat.startForegroundService(
            this,
            Intent(this, RecordingService::class.java).apply {
                action = if (shouldRearm) RecordingService.ACTION_REARM_MIC else RecordingService.ACTION_ENSURE_RECORDING
                putExtra(RecordingService.EXTRA_REASON, reason)
            }
        )
    }

    private fun visibleLaunchReason(): String =
        intent?.getStringExtra(RecordingService.EXTRA_REASON)
            ?.takeIf { it.isNotBlank() }
            ?: "agent-face-visible"

    private fun isMicRearmIntent(intent: Intent?): Boolean =
        intent?.action == RecordingService.ACTION_REARM_MIC

    private fun consumeMicRearmIntent() {
        if (!isMicRearmIntent(intent)) return
        setIntent(Intent(intent).apply {
            action = null
            removeExtra(RecordingService.EXTRA_REASON)
        })
    }

    private fun launchForegroundMicRearm(reason: String): Boolean {
        requestForegroundServiceMicRearm(reason)
        AppLog.i(TAG, "Scheduling visible microphone rearm from Agent Face: $reason")
        scope.launch {
            delay(VISIBLE_MIC_REARM_LAUNCH_DELAY_MS)
            if (isFinishing || isDestroyed) {
                foregroundMicRearmRequested = false
                return@launch
            }
            try {
                AppLog.i(TAG, "Launching visible microphone rearm from Agent Face: $reason")
                startActivity(Intent(this@AgentFaceActivity, MicRearmActivity::class.java).apply {
                    putExtra(RecordingService.EXTRA_REASON, reason)
                })
            } catch (e: Exception) {
                foregroundMicRearmRequested = false
                AppLog.e(TAG, "Could not launch visible microphone rearm from Agent Face", e)
            }
        }
        return true
    }

    private fun requestForegroundServiceMicRearm(reason: String) {
        AppLog.i(TAG, "Requesting foreground-service microphone rearm from visible Agent Face: $reason")
        try {
            ContextCompat.startForegroundService(
                this,
                Intent(this, RecordingService::class.java).apply {
                    action = RecordingService.ACTION_REARM_MIC
                    putExtra(RecordingService.EXTRA_REASON, reason)
                    putExtra(RecordingService.EXTRA_REFRESH_AGENT_FACE, true)
                }
            )
        } catch (e: Exception) {
            AppLog.e(TAG, "Could not request Agent Face foreground-service microphone rearm", e)
        }
    }

    private fun agentFaceMicRearmNeeded(status: ClawHarkStatus): Boolean {
        return status.micSilencedBySystem ||
            status.micRearmInFlight ||
            status.audioReadRestartInFlight ||
            (status.recorderServiceRecording && (!status.audioRecordActive || !status.micHardwareActive))
    }

    private suspend fun syncBackgroundImage(payload: AgentFacePayload) {
        withContext(Dispatchers.IO) {
            AgentFaceBackgroundImage.syncFromDrive(
                filesDir = filesDir,
                payload = payload,
                driveUploader = driveUploader,
                logTag = TAG,
                sourceLabel = "Agent Face detail"
            )
        }
    }

    private fun requestComplicationRefresh() {
        try {
            listOf(
                RecordingComplicationService::class.java,
                HeartRateComplicationService::class.java,
                StressComplicationService::class.java
            ).forEach { provider ->
                ComplicationDataSourceUpdateRequester
                    .create(this, ComponentName(this, provider))
                    .requestUpdateAll()
            }
        } catch (e: Exception) {
            AppLog.e(TAG, "Could not request complication refresh after Agent Face sync", e)
        }
    }

    private fun render(payload: AgentFacePayload) {
        val now = System.currentTimeMillis()
        val status = readStatus()
        val screen = AgentFaceScreenSelector.select(status, payload, now)

        timeText.text = java.text.SimpleDateFormat("HH:mm", java.util.Locale.UK)
            .format(java.util.Date(now))

        when (screen) {
            is AgentFaceScreenContent.Dynamic -> renderDynamicState(screen.state, screen.presentation, payload, status, now)
            is AgentFaceScreenContent.Drive -> renderDrivePayload(screen.payload, screen.presentation, status, now)
            is AgentFaceScreenContent.Presentation -> renderPresentation(screen.presentation, payload, status, now)
        }
    }

    private fun renderDrivePayload(
        payload: AgentFacePayload,
        presentation: ClawHarkPresentation,
        status: ClawHarkStatus,
        now: Long
    ) {
        val expired = payload.isExpired(now)
        val screenText = AgentFaceScreenText.drive(payload, presentation, status, now)

        syncButton.visibility = View.VISIBLE
        recorderToggleButton.visibility = View.VISIBLE
        recorderToggleButton.text = RecorderTogglePolicy.buttonLabel(RecorderSettings.isRecorderEnabled(this))
        syncText.visibility = View.VISIBLE
        modeText.visibility = if (screenText.modeText.isBlank()) View.GONE else View.VISIBLE
        headlineText.visibility = View.VISIBLE
        messageText.visibility = View.VISIBLE
        itemsText.visibility = View.VISIBLE
        headlineText.textSize = 16f
        headlineText.maxLines = 2
        messageText.textSize = 12f
        messageText.maxLines = 6
        itemsText.textSize = 10f
        itemsText.maxLines = 3
        itemsText.visibility = if (screenText.itemsText.isBlank()) View.GONE else View.VISIBLE
        statusText.visibility = if (screenText.statusText.isBlank()) View.GONE else View.VISIBLE
        statusText.textSize = 10f

        modeText.text = screenText.modeText
        headlineText.text = screenText.headlineText
        messageText.text = screenText.messageText
        itemsText.text = screenText.itemsText
        statusText.text = screenText.statusText

        val accent = when {
            expired -> 0xFF777777.toInt()
            else -> payload.accentColor.parseColorOrNull()
                ?: when {
                    payload.priority.equals("high", ignoreCase = true) -> 0xFFFF7043.toInt()
                    payload.mode.equals("reminder", ignoreCase = true) -> 0xFFFFD54F.toInt()
                    payload.theme.equals("blueprint", ignoreCase = true) -> 0xFF9FD6FF.toInt()
                    payload.theme.equals("forest", ignoreCase = true) -> 0xFF9AE6B4.toInt()
                    payload.theme.equals("ember", ignoreCase = true) -> 0xFFFFB86B.toInt()
                    else -> 0xFFEAF6FF.toInt()
                }
        }
        val background = payload.backgroundColor.parseColorOrNull()
            ?: when (payload.theme.lowercase(java.util.Locale.UK)) {
                "blueprint" -> 0xFF020A12.toInt()
                "forest" -> 0xFF04100B.toInt()
                "ember" -> 0xFF130806.toInt()
                "focus" -> 0xFF030406.toInt()
                else -> 0xFF000000.toInt()
        }
        rootView.setBackgroundColor(background)
        applyBackgroundImage()
        headlineText.setTextColor(accent)
        modeText.setTextColor(accent)
        timeText.setTextColor(0xFFF8FBFF.toInt())
        messageText.setTextColor(0xFFE9EEF4.toInt())
        itemsText.setTextColor(0xFFE1E7EC.toInt())
        statusText.setTextColor(0xFFD2D9DF.toInt())
    }

    private fun renderPresentation(
        presentation: ClawHarkPresentation,
        payload: AgentFacePayload,
        status: ClawHarkStatus,
        now: Long
    ) {
        backgroundImage.setImageDrawable(null)
        backgroundImage.visibility = View.GONE
        rootView.setBackgroundColor(if (presentation.warning) 0xFF160805.toInt() else 0xFF030406.toInt())
        syncButton.visibility = View.VISIBLE
        recorderToggleButton.visibility = View.VISIBLE
        recorderToggleButton.text = RecorderTogglePolicy.buttonLabel(RecorderSettings.isRecorderEnabled(this))
        syncText.visibility = View.VISIBLE
        modeText.visibility = View.VISIBLE
        headlineText.visibility = View.VISIBLE
        messageText.visibility = View.VISIBLE
        itemsText.visibility = View.GONE
        val presentationStatusText = AgentFaceScreenText.presentationStatusText(presentation, payload, status, now)
        statusText.visibility = if (presentationStatusText.isBlank()) View.GONE else View.VISIBLE

        val accent = if (presentation.warning) 0xFFFF8A3D.toInt() else 0xFF9FD6FF.toInt()
        modeText.text = presentation.mode.replace('_', ' ')
        modeText.setTextColor(accent)
        timeText.setTextColor(0xFFF8FBFF.toInt())
        headlineText.text = presentation.title
        headlineText.textSize = if (presentation.warning) 22f else 18f
        headlineText.maxLines = 2
        headlineText.setTextColor(accent)
        messageText.text = presentation.detailText.ifBlank { presentation.shortText }
        messageText.textSize = 13f
        messageText.maxLines = 5
        messageText.setTextColor(0xFFE9EEF4.toInt())
        statusText.text = presentationStatusText
        statusText.textSize = 10f
        statusText.setTextColor(0xFFD2D9DF.toInt())
    }

    private fun renderDynamicState(
        state: DynamicFaceState,
        presentation: ClawHarkPresentation,
        payload: AgentFacePayload,
        status: ClawHarkStatus,
        now: Long
    ) {
        val screenText = AgentFaceScreenText.dynamic(state, presentation, payload, status, now)
        backgroundImage.setImageDrawable(null)
        backgroundImage.visibility = View.GONE
        rootView.setBackgroundColor(state.backgroundColor)
        modeText.visibility = if (state.minimal) View.GONE else View.VISIBLE
        modeText.text = screenText.modeText
        modeText.setTextColor(state.accentColor)
        timeText.setTextColor(0xFFF8FBFF.toInt())
        headlineText.visibility = View.VISIBLE
        headlineText.text = screenText.headlineText
        headlineText.textSize = if (state.minimal) 48f * state.metricScale else 34f * state.metricScale
        headlineText.maxLines = 1
        headlineText.setTextColor(state.accentColor)
        messageText.visibility = if (screenText.messageText.isBlank()) View.GONE else View.VISIBLE
        messageText.text = screenText.messageText
        messageText.textSize = if (state.minimal) 14f else 13f
        messageText.maxLines = if (state.minimal) 3 else 5
        messageText.setTextColor(0xFFE9EEF4.toInt())
        itemsText.visibility = View.GONE
        statusText.visibility = if (screenText.statusText.isBlank()) View.GONE else View.VISIBLE
        statusText.text = screenText.statusText
        statusText.textSize = 10f
        statusText.setTextColor(0xFFD2D9DF.toInt())
        syncButton.visibility = View.VISIBLE
        recorderToggleButton.visibility = View.VISIBLE
        recorderToggleButton.text = RecorderTogglePolicy.buttonLabel(RecorderSettings.isRecorderEnabled(this))
        syncText.visibility = View.VISIBLE
    }

    private fun applyBackgroundImage() {
        val bitmap = AgentFaceBackgroundImage.decodeForDisplay(filesDir, rootView.width, rootView.height)
        if (bitmap == null) {
            backgroundImage.setImageDrawable(null)
            backgroundImage.visibility = View.GONE
            return
        }
        backgroundImage.setImageBitmap(bitmap)
        backgroundImage.alpha = 0.62f
        backgroundImage.visibility = View.VISIBLE
    }

    private fun String?.parseColorOrNull(): Int? {
        val value = this?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return try {
            Color.parseColor(value)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun readStatus(): ClawHarkStatus {
        val fallbackChunks = ClawHarkStatusReader.countPendingChunks(filesDir)
        return try {
            ClawHarkStatusReader.read(filesDir, fallbackChunks)
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed to read status detail", e)
            ClawHarkStatus(
                recording = false,
                pendingChunks = fallbackChunks,
                uploadFields = StatusUploadFields(
                    lastUnexpected = "Status read failed"
                )
            )
        }
    }

    companion object {
        private const val TAG = "AgentFace"
        private const val MAX_SYNC_ERROR_DETAIL_CHARS = 96
        private const val AUTOMATIC_DRIVE_SYNC_MIN_INTERVAL_MS =
            RecorderBatteryLifePolicy.AGENT_FACE_SYNC_INTERVAL_MS
        private const val VISIBLE_MIC_REARM_LAUNCH_DELAY_MS = 1_500L
    }
}
