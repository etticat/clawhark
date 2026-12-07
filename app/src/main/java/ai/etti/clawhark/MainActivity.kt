package ai.etti.clawhark

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.SystemClock
import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.view.WindowManager
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import kotlinx.coroutines.*
import java.io.File

class MainActivity : Activity() {

    private var service: RecordingService? = null
    private var bound = false
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private lateinit var agentFaceStore: AgentFaceStore
    private lateinit var driveUploader: DriveUploader

    private lateinit var toggleBtn: Button
    private lateinit var forceUploadBtn: Button
    private lateinit var reconnectDriveBtn: Button
    private lateinit var linkDriveBtn: Button
    private lateinit var agentFaceBtn: Button
    private lateinit var settingsBtn: Button
    private lateinit var rootScroll: ScrollView
    private lateinit var statusText: TextView
    private lateinit var watchFaceDetailText: TextView
    private lateinit var infoText: TextView
    private lateinit var driveAuthText: TextView
    private lateinit var uploadText: TextView
    private lateinit var healthText: TextView
    private var authPollingJob: Job? = null
    private var authDotCount = 0
    private var optionalHealthPermissionsRequested = false
    private var foregroundHealthPermissionsRequested = false
    private var pendingHealthPermissionRefresh = false
    private var foregroundMicRearmRequested = false
    private var disclosureDialogShowing = false
    private var disclosureDialog: AlertDialog? = null

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            service = (binder as RecordingService.LocalBinder).getService()
            bound = true
            if (pendingHealthPermissionRefresh) {
                pendingHealthPermissionRefresh = false
                service?.refreshHealthTrackingPermissions()
            }
            if (RecorderSettings.isRecorderEnabled(this@MainActivity)) {
                ensureRecordingStarted(rearmExisting = true, reason = "main-bound")
            }
            updateUI()
        }

        override fun onServiceDisconnected(name: ComponentName) {
            service = null
            bound = false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        AppLog.init(this)
        AuthManager.init(this)

        agentFaceStore = AgentFaceStore(this)
        driveUploader = DriveUploader(this)

        rootScroll = findViewById(R.id.rootScroll)
        RoundScreenInsets.apply(rootScroll)
        toggleBtn = findViewById(R.id.toggleBtn)
        forceUploadBtn = findViewById(R.id.forceUploadBtn)
        reconnectDriveBtn = findViewById(R.id.reconnectDriveBtn)
        linkDriveBtn = findViewById(R.id.linkDriveBtn)
        agentFaceBtn = findViewById(R.id.agentFaceBtn)
        settingsBtn = findViewById(R.id.settingsBtn)
        statusText = findViewById(R.id.statusText)
        watchFaceDetailText = findViewById(R.id.watchFaceDetailText)
        infoText = findViewById(R.id.infoText)
        driveAuthText = findViewById(R.id.driveAuthText)
        uploadText = findViewById(R.id.uploadText)
        healthText = findViewById(R.id.healthText)

        toggleBtn.setOnClickListener {
            AppLog.i(TAG, "Opening Settings for recorder control; main screen cannot disable capture")
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        forceUploadBtn.setOnClickListener {
            requestForceUpload("main-force-upload")
            service?.refreshAgentFaceFromDriveNow() ?: refreshAgentFaceFromDrive()
            updateUI()
        }

        reconnectDriveBtn.setOnClickListener {
            service?.testDriveConnection()
            updateUI()
        }

        linkDriveBtn.setOnClickListener {
            startDriveLinkFlow(resetExisting = AuthManager.isAuthenticated())
        }

        agentFaceBtn.setOnClickListener {
            startActivity(Intent(this, AgentFaceActivity::class.java))
        }

        settingsBtn.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        checkPermissions()
        handleExternalControlIntent(intent)

        // Update UI periodically
        scope.launch {
            while (isActive) {
                updateUI()
                delay(RecorderBatteryLifePolicy.MAIN_ACTIVITY_REFRESH_MS)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        foregroundMicRearmRequested = false
        rootScroll.post { rootScroll.scrollTo(0, 0) }
        if (RecorderSettings.isRecorderEnabled(this)) {
            val forceMicRearm = isMicRearmIntent(intent)
            ensureRecordingStarted(
                rearmExisting = true,
                forceRearm = forceMicRearm,
                reason = visibleLaunchReason("main-visible")
            )
            if (forceMicRearm) consumeMicRearmIntent()
        }
        val intent = Intent(this, RecordingService::class.java)
        bindService(intent, connection, Context.BIND_AUTO_CREATE)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleExternalControlIntent(intent)
        if (isMicRearmIntent(intent)) {
            foregroundMicRearmRequested = false
            ensureRecordingStarted(
                rearmExisting = true,
                forceRearm = true,
                reason = visibleLaunchReason("main-explicit-mic-rearm")
            )
            consumeMicRearmIntent()
        }
    }

    override fun onStop() {
        super.onStop()
        if (bound) {
            unbindService(connection)
            bound = false
        }
    }

    override fun onDestroy() {
        authPollingJob?.cancel()
        disclosureDialog?.dismiss()
        disclosureDialog = null
        scope.cancel()
        super.onDestroy()
    }

    private fun startDriveLinkFlow(resetExisting: Boolean = false) {
        if (authPollingJob?.isActive == true) return
        if (resetExisting) {
            AuthManager.clearAuth()
            driveUploader.clearConnectionCache()
        }

        linkDriveBtn.isEnabled = false
        linkDriveBtn.text = "Requesting..."
        driveAuthText.text = "Requesting Drive code..."

        authPollingJob = scope.launch {
            try {
                val response = AuthManager.requestDeviceCode()
                if (response == null) {
                    val reason = AuthManager.lastDeviceCodeFailure ?: DriveLinkFailure.NETWORK
                    driveAuthText.text = "Drive link failed.\n$reason"
                    linkDriveBtn.text = "Retry Drive link"
                    linkDriveBtn.isEnabled = true
                    return@launch
                }

                authDotCount = 0
                val displayUrl = response.verificationUrl
                    .removePrefix("https://")
                    .removePrefix("http://")
                    .removeSuffix("/")
                driveAuthText.text = "Enter ${response.userCode}\nat $displayUrl"
                linkDriveBtn.text = "Waiting"
                var intervalMs = maxOf(response.interval, 5) * 1000L
                val deadlineMs = SystemClock.elapsedRealtime() + response.expiresIn * 1000L

                while (isActive) {
                    delay(intervalMs)
                    if (SystemClock.elapsedRealtime() >= deadlineMs) {
                        driveAuthText.text = "Drive code expired"
                        linkDriveBtn.text = "Retry Drive link"
                        linkDriveBtn.isEnabled = true
                        return@launch
                    }
                    authDotCount = (authDotCount + 1) % 4
                    linkDriveBtn.text = "Waiting" + ".".repeat(authDotCount)

                    when (val result = AuthManager.pollForAuthorization(response.deviceCode)) {
                        is AuthManager.PollResult.Success -> {
                            driveAuthText.text = "Drive linked"
                            linkDriveBtn.text = "Relink Drive"
                            linkDriveBtn.isEnabled = true
                            service?.testDriveConnection()
                            updateUI()
                            return@launch
                        }
                        AuthManager.PollResult.Pending -> Unit
                        AuthManager.PollResult.SlowDown -> intervalMs += 5_000L
                        AuthManager.PollResult.Expired -> {
                            driveAuthText.text = "Drive code expired"
                            linkDriveBtn.text = "Retry Drive link"
                            linkDriveBtn.isEnabled = true
                            return@launch
                        }
                        is AuthManager.PollResult.Error -> {
                            driveAuthText.text = "Drive link error\n${result.message}"
                            linkDriveBtn.text = "Retry Drive link"
                            linkDriveBtn.isEnabled = true
                            return@launch
                        }
                    }
                }
            } finally {
                authPollingJob = null
                updateDriveAuthUi()
            }
        }
    }

    private fun updateDriveAuthUi() {
        if (authPollingJob?.isActive == true) return
        linkDriveBtn.isEnabled = true
        if (AuthManager.isAuthenticated()) {
            val email = service?.getLinkedDriveAccountEmail()
            driveAuthText.text = if (!email.isNullOrBlank()) {
                "Drive linked as\n$email"
            } else {
                "Drive linked\nUploads use this watch's encrypted OAuth token."
            }
            linkDriveBtn.text = "Relink Drive"
        } else {
            driveAuthText.text = "Drive not linked\nRecordings stay local until Drive is linked."
            linkDriveBtn.text = "Link Drive"
        }
    }

    private fun ensureRecordingStarted(
        rearmExisting: Boolean = false,
        forceRearm: Boolean = false,
        reason: String = "main-ensure"
    ) {
        if (!RecorderSettings.isRecorderEnabled(this)) return
        if (!checkPermissions()) return
        val status = readStatus()
        val shouldRearm = (forceRearm || (rearmExisting && mainMicRearmNeeded(status))) &&
            !foregroundMicRearmRequested
        if (!shouldRearm) foregroundMicRearmRequested = false
        if (service?.isCurrentlyRecording() == true && !shouldRearm) return

        if (shouldRearm) {
            if (launchForegroundMicRearm(reason)) {
                foregroundMicRearmRequested = true
                return
            }
        }
        val intent = Intent(this, RecordingService::class.java).apply {
            action = if (shouldRearm) RecordingService.ACTION_REARM_MIC else RecordingService.ACTION_ENSURE_RECORDING
            putExtra(RecordingService.EXTRA_REASON, reason)
        }
        ContextCompat.startForegroundService(this, intent)
    }

    private fun visibleLaunchReason(fallback: String): String =
        intent?.getStringExtra(RecordingService.EXTRA_REASON)
            ?.takeIf { it.isNotBlank() }
            ?: fallback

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
        prepareVisibleMicRearmHostWindow()
        requestForegroundServiceMicRearm(reason)
        AppLog.i(TAG, "Scheduling visible microphone rearm from MainActivity: $reason")
        scope.launch {
            delay(VISIBLE_MIC_REARM_LAUNCH_DELAY_MS)
            if (isFinishing || isDestroyed) {
                foregroundMicRearmRequested = false
                return@launch
            }
            try {
                AppLog.i(TAG, "Launching visible microphone rearm from MainActivity: $reason")
                startActivity(Intent(this@MainActivity, MicRearmActivity::class.java).apply {
                    putExtra(RecordingService.EXTRA_REASON, reason)
                })
            } catch (e: Exception) {
                foregroundMicRearmRequested = false
                AppLog.e(TAG, "Could not launch visible microphone rearm from MainActivity", e)
            }
        }
        return true
    }

    private fun requestForegroundServiceMicRearm(reason: String) {
        AppLog.i(TAG, "Requesting foreground-service microphone rearm from visible MainActivity: $reason")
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
            AppLog.e(TAG, "Could not request visible foreground-service microphone rearm", e)
        }
    }

    private fun prepareVisibleMicRearmHostWindow() {
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        getSystemService(KeyguardManager::class.java)?.requestDismissKeyguard(this, null)
    }

    private fun mainMicRearmNeeded(status: ClawHarkStatus): Boolean {
        return status.micSilencedBySystem ||
            status.micRearmInFlight ||
            status.audioReadRestartInFlight ||
            (status.recorderServiceRecording && (!status.audioRecordActive || !status.micHardwareActive))
    }

    private fun updateUI() {
        updateDriveAuthUi()
        val svc = service
        val recorderEnabled = RecorderSettings.isRecorderEnabled(this)
        toggleBtn.text = RecorderTogglePolicy.buttonLabel(recorderEnabled)
        watchFaceDetailText.text = buildWatchFaceDetail(svc)
        if (!recorderEnabled) {
            statusText.text = "○ RECORDER DISABLED"
            statusText.setTextColor(0xFF888888.toInt())
            infoText.text = "Recorder stays off until you enable it here."
            uploadText.text = svc?.getUploadSummary() ?: "Uploads: --"
            healthText.text = svc?.getHealthSummary() ?: "Health: recorder disabled"
        } else if (svc != null && svc.isCurrentlyRecording()) {
            statusText.text = "● RECORDING"
            statusText.setTextColor(0xFFFF4444.toInt())

            val elapsed = System.currentTimeMillis() - svc.recordingStartTime
            val mins = (elapsed / 60000).toInt()
            val hrs = mins / 60
            val m = mins % 60
            val chunks = svc.getRecordings().size
            val mb = String.format("%.1f", svc.getStorageUsed() / 1024.0 / 1024.0)

            infoText.text = "${hrs}h ${m}m active\n${chunks} local chunks · ${mb} MB"
            uploadText.text = svc.getUploadSummary()
            healthText.text = svc.getHealthSummary()
        } else {
            statusText.text = "○ STARTING"
            statusText.setTextColor(0xFF888888.toInt())
            infoText.text = "Recorder enabled; starting service..."
            uploadText.text = svc?.getUploadSummary() ?: "Uploads: --"
            healthText.text = svc?.getHealthSummary() ?: "Health: service not bound"
        }
    }

    private fun handleExternalControlIntent(intent: Intent?) {
        val shouldPublish = intent?.action == RecordingService.ACTION_PUBLISH_STAGED_AGENT_FACE ||
            intent?.getBooleanExtra(RecordingService.EXTRA_PUBLISH_STAGED_AGENT_FACE, false) == true
        if (shouldPublish) {
            AppLog.i(TAG, "MainActivity staged Agent Face publish requested")
            publishStagedAgentFaceToDrive()
            return
        }

        val shouldForceUpload = intent?.action == RecordingService.ACTION_FORCE_UPLOAD
        if (shouldForceUpload) {
            AppLog.i(TAG, "MainActivity external force upload requested")
            val svc = service
            if (svc != null) {
                svc.requestForceUploadNow()
                svc.refreshAgentFaceFromDriveNow()
            } else {
                startForceUploadService("external-force-upload")
                refreshAgentFaceFromDrive()
            }
            return
        }

        val shouldRefresh = intent?.action == RecordingService.ACTION_REFRESH_AGENT_FACE ||
            intent?.getBooleanExtra(RecordingService.EXTRA_REFRESH_AGENT_FACE, false) == true
        if (!shouldRefresh) return
        AppLog.i(TAG, "MainActivity external Agent Face refresh requested")
        refreshAgentFaceFromDrive()
    }

    private fun requestForceUpload(reason: String) {
        val svc = service
        if (svc != null) {
            svc.requestForceUploadNow()
            return
        }
        startForceUploadService(reason)
    }

    private fun startForceUploadService(reason: String) {
        AppLog.i(TAG, "Queueing durable recording upload: $reason")
        ManualRecordingUploadWorker.enqueue(this)
        uploadText.text = "Upload now: queued · waiting for network / upload slot"
    }

    private fun publishStagedAgentFaceToDrive() {
        scope.launch {
            try {
                val controlDir = File(filesDir, "field_control")
                val payloadFile = File(controlDir, "agent_face.json")
                val payload = withContext(Dispatchers.IO) {
                    val raw = payloadFile.readText()
                    val normalized = AgentFacePayload.normalizedJsonObjectText(raw)
                    if (raw != normalized) {
                        payloadFile.writeTextAtomically(normalized)
                    }
                    AgentFacePayload.fromJson(normalized)
                }
                val backgroundName = AgentFaceBackgroundImage.normalizedDriveFileName(payload.backgroundImage)
                if (backgroundName != null) {
                    val backgroundFile = stagedBackgroundFile(controlDir, backgroundName)
                        ?: throw IllegalStateException("Missing staged background $backgroundName")
                    val backgroundOk = withContext(Dispatchers.IO) {
                        driveUploader.publishAgentFaceControlFile(
                            file = backgroundFile,
                            driveFileName = backgroundName,
                            kind = DriveManifestKind.AgentFaceBackground
                        )
                    }
                    if (!backgroundOk) throw IllegalStateException("Drive background publish was not verified")
                }

                val payloadOk = withContext(Dispatchers.IO) {
                    driveUploader.publishAgentFaceControlFile(
                        file = payloadFile,
                        driveFileName = "agent_face.json",
                        kind = DriveManifestKind.AgentFaceJson
                    )
                }
                if (!payloadOk) throw IllegalStateException("Drive agent_face.json publish was not verified")

                val raw = withContext(Dispatchers.IO) { driveUploader.downloadAgentFaceJson() }
                    ?: throw IllegalStateException("Published agent_face.json could not be downloaded")
                val syncedPayload = withContext(Dispatchers.IO) { agentFaceStore.save(raw) }
                syncAgentFaceBackground(syncedPayload, sourceLabel = "staged publish")
                requestComplicationRefresh()
                AppLog.i(TAG, "Published staged Agent Face through Drive: ${syncedPayload.decisionId}")
            } catch (e: Exception) {
                AppLog.e(TAG, "Staged Agent Face publish failed", e)
                requestComplicationRefresh()
            }
            updateUI()
        }
    }

    private fun stagedBackgroundFile(controlDir: File, backgroundName: String): File? {
        return listOf(
            File(controlDir, backgroundName),
            File(controlDir, "agent_face_background.png")
        ).distinctBy { it.absolutePath }.firstOrNull { it.exists() && it.isFile && it.length() > 0L }
    }

    private fun refreshAgentFaceFromDrive() {
        scope.launch {
            val raw = withContext(Dispatchers.IO) { driveUploader.downloadAgentFaceJson() }
            if (raw == null) {
                AppLog.w(TAG, "Upload button Agent Face refresh unavailable")
                updateUI()
                return@launch
            }

            try {
                val payload = withContext(Dispatchers.IO) { agentFaceStore.save(raw) }
                syncAgentFaceBackground(payload, sourceLabel = "upload button")
                requestComplicationRefresh()
                AppLog.i(TAG, "Upload button refreshed Agent Face from Drive: ${payload.headline}")
            } catch (e: Exception) {
                AppLog.e(TAG, "Upload button Agent Face refresh failed", e)
                requestComplicationRefresh()
            }
            updateUI()
        }
    }

    private suspend fun syncAgentFaceBackground(payload: AgentFacePayload, sourceLabel: String) {
        withContext(Dispatchers.IO) {
            AgentFaceBackgroundImage.syncFromDrive(
                filesDir = filesDir,
                payload = payload,
                driveUploader = driveUploader,
                logTag = TAG,
                sourceLabel = sourceLabel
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

    private fun buildWatchFaceDetail(svc: RecordingService?): String {
        val payload = agentFaceStore.read()
        val items = payload.displayItems(limit = 4)
        val status = svc?.let {
            if (it.isCurrentlyRecording()) {
                val elapsed = System.currentTimeMillis() - it.recordingStartTime
                val mins = (elapsed / 60000).toInt()
                val hrs = mins / 60
                val m = mins % 60
                "${hrs}h ${m}m · ${it.getRecordings().size} local · ${it.getUploadSummary()}"
            } else {
                "recording off · ${it.getUploadSummary()}"
            }
        } ?: "service binding..."

        return buildString {
            append("Face: ").append(payload.headline).append('\n')
            append("Why: ").append(payload.message.ifBlank { "No current rationale." }).append('\n')
            if (items.isNotEmpty()) append("Pointers: ").append(items.joinToString(" · ")).append('\n')
            append("Status: ").append(status)
        }
    }

    private fun checkPermissions(): Boolean {
        val missingRequired = missingRequiredPermissions()
        // Play policy: show a prominent in-app disclosure of microphone + health data use
        // and capture affirmative consent BEFORE the first runtime permission request.
        if (missingRequired.isNotEmpty() && !RecorderSettings.isDisclosureAccepted(this)) {
            showRecordingDisclosure()
            return false
        }
        val missingOptional = if (missingRequired.isEmpty() && !optionalHealthPermissionsRequested) {
            missingOptionalHealthPermissions()
        } else {
            emptyList()
        }
        val needed = (missingRequired + missingOptional).distinct()
        if (needed.isNotEmpty()) {
            if (missingOptional.isNotEmpty()) {
                val background = RuntimePermissionPolicy.backgroundHealthPermissions(
                    sdkInt = Build.VERSION.SDK_INT,
                    targetSdkInt = applicationInfo.targetSdkVersion
                )
                // Each stage is asked once per launch; a decline is respected.
                foregroundHealthPermissionsRequested = true
                if (missingOptional.any { it in background }) optionalHealthPermissionsRequested = true
            }
            if (missingRequired.isEmpty()) {
                // Optional-only requests often come from inside a permission result (via
                // ensureRecordingStarted); Android ignores a request made there, so post it.
                window.decorView.postDelayed({
                    if (!isFinishing && !isDestroyed) ActivityCompat.requestPermissions(this, needed.toTypedArray(), 1)
                }, 300)
            } else {
                ActivityCompat.requestPermissions(this, needed.toTypedArray(), 1)
            }
        }
        return missingRequired.isEmpty()
    }

    private fun showRecordingDisclosure() {
        if (disclosureDialogShowing || isFinishing || isDestroyed) return
        disclosureDialogShowing = true
        disclosureDialog = AlertDialog.Builder(this)
            .setTitle("ClawHark records you")
            .setMessage(
                "ClawHark continuously records microphone audio and, if you allow it, reads " +
                    "heart rate, HRV, stress, and movement from this watch.\n\n" +
                    "Recordings and health data are stored on the watch and uploaded only to YOUR " +
                    "own Google Drive, directly or through your own phone running ClawHark. " +
                    "Nothing is sent to anyone else.\n\n" +
                    "It records everyone in earshot. In many places recording a conversation " +
                    "needs everyone's consent; following the law where you are is your " +
                    "responsibility.\n\n" +
                    "Grant microphone and health permissions to continue?"
            )
            .setCancelable(false)
            .setPositiveButton("I agree") { _, _ ->
                disclosureDialogShowing = false
                RecorderSettings.setDisclosureAccepted(this, true)
                checkPermissions()
            }
            .setNegativeButton("Not now") { dialog, _ ->
                disclosureDialogShowing = false
                dialog.dismiss()
            }
            .show()
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        if (missingRequiredPermissions().isEmpty()) {
            pendingHealthPermissionRefresh = true
            if (RecorderSettings.isRecorderEnabled(this)) {
                foregroundMicRearmRequested = false
                ensureRecordingStarted(rearmExisting = true, reason = "permissions-granted")
            }
            service?.let {
                it.refreshHealthTrackingPermissions()
                pendingHealthPermissionRefresh = false
            }
            // Recording is running; now offer the optional health permissions (one stage each).
            // Posted: Android ignores a new request made from inside the previous request's result.
            if (!optionalHealthPermissionsRequested && missingOptionalHealthPermissions().isNotEmpty()) {
                window.decorView.postDelayed({ if (!isFinishing && !isDestroyed) checkPermissions() }, 300)
            }
        }
    }

    private fun missingRequiredPermissions(): List<String> {
        return requiredRuntimePermissions().filter {
            ActivityCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
    }

    private fun missingOptionalHealthPermissions(): List<String> {
        val basePermissions = RuntimePermissionPolicy.optionalHealthPermissions(
            sdkInt = Build.VERSION.SDK_INT,
            targetSdkInt = applicationInfo.targetSdkVersion
        )
        val samsungPermissions = if (SamsungHealthSensorPolicy.isLikelySamsungDevice()) {
            SamsungHealthSensorPolicy.optionalRuntimePermissions(
                sdkInt = Build.VERSION.SDK_INT,
                targetSdkInt = applicationInfo.targetSdkVersion
            )
        } else {
            emptyList()
        }
        val missing = (basePermissions + samsungPermissions).distinct().filter {
            ActivityCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        // Android drops a background sensor permission asked for in the same prompt as its
        // foreground one, so heart rate and activity come first and background reading after.
        val background = RuntimePermissionPolicy.backgroundHealthPermissions(
            sdkInt = Build.VERSION.SDK_INT,
            targetSdkInt = applicationInfo.targetSdkVersion
        )
        val foregroundMissing = missing.filterNot { it in background }
        if (foregroundMissing.isNotEmpty() && !foregroundHealthPermissionsRequested) return foregroundMissing
        val vitalGranted = HealthPermissionPolicy.vitalPermissions(
            sdkInt = Build.VERSION.SDK_INT,
            targetSdkInt = applicationInfo.targetSdkVersion
        ).all { ActivityCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }
        return if (vitalGranted) missing.filter { it in background } else emptyList()
    }

    private fun requiredRuntimePermissions(): List<String> {
        return RuntimePermissionPolicy.requiredRuntimePermissions(
            sdkInt = Build.VERSION.SDK_INT,
            targetSdkInt = applicationInfo.targetSdkVersion
        )
    }

    private fun readStatus(): ClawHarkStatus {
        val fallbackChunks = ClawHarkStatusReader.countPendingChunks(filesDir)
        return try {
            ClawHarkStatusReader.read(filesDir, fallbackChunks)
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed to read recorder status", e)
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
        private const val TAG = "MainActivity"
        private const val VISIBLE_MIC_REARM_LAUNCH_DELAY_MS = 1_500L
    }
}
