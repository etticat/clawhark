package ai.etti.clawhark.companion.ui

import ai.etti.clawhark.companion.PhoneLog
import ai.etti.clawhark.companion.agent.AgentPrompt
import ai.etti.clawhark.companion.agent.AgentScope
import ai.etti.clawhark.companion.data.CompanionPrefs
import ai.etti.clawhark.companion.data.DriveAuth
import ai.etti.clawhark.companion.data.DriveClient
import ai.etti.clawhark.companion.data.DriveOverview
import ai.etti.clawhark.companion.data.WatchClient
import ai.etti.clawhark.companion.data.WatchPresence
import ai.etti.clawhark.companion.face.FaceWatchService
import ai.etti.clawhark.companion.recorder.upload.RecorderUploads
import ai.etti.clawhark.companion.relay.RelayWorker
import ai.etti.clawhark.link.WatchReply
import ai.etti.clawhark.link.WatchRequest
import ai.etti.clawhark.link.WatchSnapshot
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class WatchStage { Searching, NoWatch, AppMissing, Installed }

data class WatchUi(
    val stage: WatchStage = WatchStage.Searching,
    val name: String? = null,
    val nodeId: String? = null,
    /** Latest known status; may be a cached copy when [reachable] is false. */
    val snapshot: WatchSnapshot? = null,
    val reachable: Boolean = false,
    val snapshotAtMs: Long = 0L
) {
    val live: WatchSnapshot? get() = snapshot.takeIf { reachable }
}

data class DriveUi(
    val phoneLinked: Boolean = false,
    val overview: DriveOverview? = null,
    /** Approved on the phone; the watch has not confirmed receiving the token yet. */
    val handoffPending: Boolean = false
)

sealed interface LinkFlow {
    /** Android's Google sign-in is on screen (account picker, then Allow). */
    data class GoogleSignIn(val webClientId: String) : LinkFlow
    data object Requesting : LinkFlow
    data class Awaiting(val userCode: String, val url: String, val expiresAtMs: Long) : LinkFlow {
        /** Google's approval page with the code already filled in: nothing to type or paste. */
        val approvalUrl: String
            get() = url + (if ('?' in url) "&" else "?") + "user_code=" + java.net.URLEncoder.encode(userCode, "UTF-8")
    }
    data class Done(val sentToWatch: Boolean) : LinkFlow
    data class Failed(val message: String) : LinkFlow
}

data class UiState(
    val onboardingDone: Boolean = false,
    val oauthConfigured: Boolean = true,
    val watch: WatchUi = WatchUi(),
    val drive: DriveUi = DriveUi(),
    val linkFlow: LinkFlow? = null,
    val fastFaceUpdates: Boolean = true,
    /** The Play Store was just opened on the watch; the user should look at their wrist. */
    val installSentToWatch: Boolean = false,
    val agentScopes: Set<AgentScope> = AgentScope.Default,
    val agentHandoffDone: Boolean = false,
    val refreshing: Boolean = false,
    /** Name of the watch operation in flight, to disable its control. */
    val busy: String? = null,
    val message: String? = null
) {
    val driveConnected: Boolean
        get() = watch.snapshot?.driveLinked == true || drive.phoneLinked
    val driveEmail: String?
        get() = drive.overview?.accountEmail ?: watch.snapshot?.driveAccountEmail
    val watchReady: Boolean
        get() = watch.stage == WatchStage.Installed && watch.snapshot?.disclosureAccepted == true
}

private const val MIN_POLL_GAP_MS = 2_000L
private const val TAG = "Companion"

class CompanionViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = CompanionPrefs(app)
    private val auth = DriveAuth(app)
    private val drive = DriveClient(auth)
    private val watch = WatchClient(app)

    private val _state = MutableStateFlow(
        UiState(
            onboardingDone = prefs.onboardingDone,
            oauthConfigured = auth.config != null,
            watch = WatchUi(
                name = prefs.lastWatchName,
                snapshot = prefs.lastSnapshot,
                snapshotAtMs = prefs.lastSnapshotAtMs
            ),
            drive = DriveUi(phoneLinked = auth.isLinked, handoffPending = prefs.driveHandoffPending),
            agentScopes = if (prefs.hasAgentScopes) AgentScope.fromKeys(prefs.agentScopes) else AgentScope.Default,
            agentHandoffDone = prefs.agentHandoffDone,
            fastFaceUpdates = prefs.fastFaceUpdates
        )
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val refreshMutex = Mutex()
    private var linkJob: Job? = null
    @Volatile private var pollNow = false
    private var demo = false

    val agentPrompt: String?
        get() {
            val config = auth.config ?: return null
            val s = _state.value
            return AgentPrompt.build(config.clientId, config.clientSecret, s.driveEmail, s.agentScopes)
        }

    // region refresh

    fun refresh(userInitiated: Boolean = false) {
        if (demo) return
        viewModelScope.launch {
            if (userInitiated) _state.update { it.copy(refreshing = true) }
            refreshMutex.withLock {
                refreshWatch()
                refreshDrive()
            }
            _state.update { it.copy(refreshing = false) }
        }
    }

    private var lastPresenceLogged: String? = null
    private var lastSnapshotLogged: String? = null

    /** Log state changes, not every 30-second poll. */
    private fun logPresence(presence: WatchPresence) {
        val summary = when (presence) {
            WatchPresence.NoWatch -> "no watch connected"
            is WatchPresence.AppMissing -> "watch '${presence.watchName}' (${presence.nodeId}) connected, ClawHark not answering"
            is WatchPresence.Installed -> "ClawHark on '${presence.watchName}' (${presence.nodeId}) nearby=${presence.nearby}"
        }
        if (summary != lastPresenceLogged) {
            lastPresenceLogged = summary
            PhoneLog.i(TAG, "watch presence: $summary")
        }
    }

    private suspend fun refreshWatch() {
        val presence = watch.presence()
        logPresence(presence)
        when (presence) {
            WatchPresence.NoWatch -> _state.update {
                it.copy(watch = it.watch.copy(stage = WatchStage.NoWatch, nodeId = null, reachable = false))
            }
            is WatchPresence.AppMissing -> _state.update {
                it.copy(
                    watch = WatchUi(stage = WatchStage.AppMissing, name = presence.watchName, nodeId = presence.nodeId)
                )
            }
            is WatchPresence.Installed -> {
                prefs.lastWatchName = presence.watchName
                _state.update {
                    it.copy(
                        watch = it.watch.copy(
                            stage = WatchStage.Installed,
                            name = presence.watchName,
                            nodeId = presence.nodeId
                        )
                    )
                }
                val pendingToken = auth.refreshToken.takeIf { prefs.driveHandoffPending }
                val reply = if (pendingToken != null) {
                    watch.request(presence.nodeId, linkDriveRequest(pendingToken))?.also {
                        PhoneLog.i(TAG, "queued Drive hand-off to watch: ok=${it.ok} note=${it.note}")
                        if (it.ok) {
                            prefs.driveHandoffPending = false
                            _state.update { s ->
                                s.copy(
                                    drive = s.drive.copy(handoffPending = false),
                                    message = "Drive connection sent to your watch."
                                )
                            }
                        }
                    }
                } else {
                    watch.request(presence.nodeId, WatchRequest.GetStatus)
                }
                applyReply(reply)
                adoptWatchDriveLinkIfNeeded(presence.nodeId, reply)
            }
        }
    }

    private var lastDriveLogged: String? = null

    /**
     * The watch is linked to Drive but this phone is not: borrow the watch's link so the
     * phone can do the watch's uploading. Same app, same signing key, the user's own paired
     * devices, over the encrypted Data Layer. The credentials are never logged.
     */
    private suspend fun adoptWatchDriveLinkIfNeeded(nodeId: String, reply: WatchReply?) {
        if (auth.isLinked || reply?.snapshot?.driveLinked != true) return
        val shared = watch.request(nodeId, WatchRequest.ShareDrive)?.drive
        if (shared == null) {
            PhoneLog.w(TAG, "watch is linked to Drive but did not share its link")
            return
        }
        auth.adoptFromWatch(shared.refreshToken, shared.clientId, shared.clientSecret)
        PhoneLog.i(TAG, "adopted the watch's Drive link so this phone can upload for it")
        _state.update { it.copy(drive = it.drive.copy(phoneLinked = true)) }
        RecorderUploads.kick(getApplication())
        RelayWorker.kick(getApplication())
    }

    private suspend fun refreshDrive() {
        val overview = drive.overview()
        val summary = "phoneLinked=${auth.isLinked} overview=" + (overview?.let {
            "folderFound=${it.folderFound} latest=${it.latestRecordingName}"
        } ?: "unavailable")
        if (summary != lastDriveLogged) {
            lastDriveLogged = summary
            PhoneLog.i(TAG, "drive: $summary")
        }
        // accessToken() forgets a revoked grant, so re-read the link state afterwards.
        _state.update {
            it.copy(
                drive = it.drive.copy(
                    phoneLinked = auth.isLinked,
                    overview = if (auth.isLinked) overview ?: it.drive.overview else null
                )
            )
        }
    }

    private fun applyReply(reply: WatchReply?) {
        val snapshot = reply?.snapshot
        if (snapshot == null) {
            if (lastSnapshotLogged != "unreachable") {
                lastSnapshotLogged = "unreachable"
                PhoneLog.w(TAG, "watch did not answer (reply=${if (reply == null) "none/timeout" else "ok=${reply.ok} note=${reply.note}"})")
            }
            _state.update { it.copy(watch = it.watch.copy(reachable = false)) }
            return
        }
        val summary = "v=${snapshot.appVersionName} enabled=${snapshot.recorderEnabled} recording=${snapshot.recording} " +
            "diagnostics=${snapshot.diagnosticsUploadEnabled} relay=${snapshot.phoneRelayEnabled} " +
            "setUp=${snapshot.disclosureAccepted} driveLinked=${snapshot.driveLinked} health=${snapshot.healthMonitoringEnabled} " +
            "wifiOnly=${snapshot.uploadWifiOnly} face=${snapshot.watchfaceInstalled}"
        if (summary != lastSnapshotLogged) {
            lastSnapshotLogged = summary
            PhoneLog.i(TAG, "watch status: $summary pending=${snapshot.pendingChunks} battery=${snapshot.batteryLevel}")
        }
        val now = System.currentTimeMillis()
        prefs.lastSnapshot = snapshot
        prefs.lastSnapshotAtMs = now
        _state.update {
            it.copy(watch = it.watch.copy(snapshot = snapshot, reachable = true, snapshotAtMs = now))
        }
    }

    // endregion

    // region watch operations

    private fun watchOp(name: String, request: WatchRequest, onDone: (WatchReply) -> String?) {
        if (demo) {
            demoApply(request)
            return
        }
        val nodeId = _state.value.watch.nodeId
        if (nodeId == null) {
            say("Your watch isn't connected right now.")
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(busy = name) }
            val reply = watch.request(nodeId, request)
            // The request type only: a LinkDrive request carries a token and is never printed.
            PhoneLog.i(TAG, "watch op '$name' (${request::class.simpleName}): " +
                (reply?.let { "ok=${it.ok} note=${it.note}" } ?: "no reply"))
            if (reply == null) {
                _state.update {
                    it.copy(
                        busy = null,
                        watch = it.watch.copy(reachable = false),
                        message = "Your watch didn't answer. Keep it nearby and try again."
                    )
                }
                return@launch
            }
            applyReply(reply)
            _state.update { it.copy(busy = null, message = onDone(reply) ?: it.message) }
        }
    }

    fun setRecorderEnabled(enabled: Boolean) = watchOp(
        "recorder", WatchRequest.UpdateSettings(recorderEnabled = enabled)
    ) { reply ->
        when {
            !enabled -> "Recording is off. Nothing is captured until you turn it back on."
            reply.note == WatchReply.NOTE_OPEN_WATCH_APP ->
                "Open ClawHark on your watch to start the microphone."
            else -> "Always-on recording is on."
        }
    }

    fun setHealthMonitoring(enabled: Boolean) = watchOp(
        "health", WatchRequest.UpdateSettings(healthMonitoringEnabled = enabled)
    ) { null }

    fun setUploadWifiOnly(wifiOnly: Boolean) = watchOp(
        "wifi", WatchRequest.UpdateSettings(uploadWifiOnly = wifiOnly)
    ) { null }

    fun setDiagnosticsUpload(enabled: Boolean) = watchOp(
        "diagnostics", WatchRequest.UpdateSettings(diagnosticsUploadEnabled = enabled)
    ) { if (enabled) null else "Only recordings will go to your Drive from now on." }

    fun setPhoneRelay(enabled: Boolean) = watchOp(
        "relay", WatchRequest.UpdateSettings(phoneRelayEnabled = enabled)
    ) { null }

    /** One tap for "I only want the audio": no health sensors, nothing but recordings to Drive. */
    fun setRecordingOnly() = watchOp(
        "recording-only",
        WatchRequest.UpdateSettings(healthMonitoringEnabled = false, diagnosticsUploadEnabled = false)
    ) { "Recording only: health sensing is off and only recordings go to your Drive." }

    /**
     * Force the watch to close the current chunk and upload everything it is holding, now.
     * Routine uploads are batched to save the watch's battery, so the newest audio can sit
     * on the watch for hours; this is for when you need it in Drive immediately.
     */
    fun uploadNow() = watchOp("upload", WatchRequest.UploadNow) { reply ->
        val waiting = reply.snapshot?.pendingChunks ?: 0
        when {
            !reply.ok -> "Open ClawHark on your watch, then try again."
            reply.snapshot?.driveLinked == false -> "Your watch has no Drive connection, so it can't upload yet."
            waiting > 0 -> "Uploading now: $waiting ${if (waiting == 1) "file" else "files"} on the way to your Drive."
            else -> "Uploading now. Your Drive will have it in a moment."
        }
    }

    fun refreshAgentFace() = watchOp("face", WatchRequest.RefreshAgentFace) { reply ->
        if (reply.ok) "Your watch is fetching the latest face from Drive."
        else "Open ClawHark on your watch, then try again."
    }

    fun installOnWatch() {
        val nodeId = _state.value.watch.nodeId ?: return
        if (_state.value.busy != null) return
        viewModelScope.launch {
            _state.update { it.copy(busy = "install") }
            val opened = watch.openPlayStoreOnWatch(nodeId)
            PhoneLog.i(TAG, "open Play Store on watch $nodeId: delivered=$opened")
            _state.update {
                it.copy(
                    busy = null,
                    installSentToWatch = opened,
                    message = if (opened) null else "Couldn't reach the Play Store on your watch. Open it there and search for ClawHark."
                )
            }
            if (opened) pollForWatchApp()
        }
    }

    /** After sending the user to the watch's Play Store, notice the install without a manual refresh. */
    private suspend fun pollForWatchApp() {
        repeat(36) {
            delay(5_000)
            if (_state.value.watch.stage == WatchStage.Installed) return
            refreshMutex.withLock { refreshWatch() }
        }
    }

    // endregion

    // region drive

    /**
     * Normal Google sign-in when this build has the clients for it; otherwise the
     * device-code flow the watch uses (kept so forks without those clients still work).
     */
    fun startDriveLink() {
        if (linkJob?.isActive == true || _state.value.linkFlow is LinkFlow.GoogleSignIn) return
        val webClientId = auth.config?.webClientId
        PhoneLog.i(TAG, "drive link start: ${if (webClientId != null) "google sign-in" else "device code"}")
        if (webClientId != null) {
            _state.update { it.copy(linkFlow = LinkFlow.GoogleSignIn(webClientId)) }
        } else {
            startDeviceCodeLink()
        }
    }

    /** Google sign-in returned its one-time code. */
    fun onGoogleAuthCode(authCode: String) {
        linkJob = viewModelScope.launch {
            _state.update { it.copy(linkFlow = LinkFlow.Requesting) }
            when (val result = auth.exchangeAuthCode(authCode)) {
                DriveAuth.SignInResult.Linked -> finishDriveLink()
                is DriveAuth.SignInResult.Failed -> {
                    PhoneLog.w(TAG, "drive link: code exchange failed: ${result.message}")
                    _state.update { it.copy(linkFlow = LinkFlow.Failed(result.message)) }
                }
            }
        }
    }

    fun onGoogleSignInCancelled() {
        PhoneLog.i(TAG, "drive link: google sign-in cancelled by user")
        _state.update { it.copy(linkFlow = null) }
    }

    fun onGoogleSignInFailed(message: String) {
        PhoneLog.w(TAG, "drive link: google sign-in failed: $message")
        _state.update { it.copy(linkFlow = LinkFlow.Failed(message)) }
    }

    private fun startDeviceCodeLink() {
        if (linkJob?.isActive == true) return
        linkJob = viewModelScope.launch {
            _state.update { it.copy(linkFlow = LinkFlow.Requesting) }
            val code = when (val result = auth.requestDeviceCode()) {
                is DriveAuth.CodeResult.Failed -> {
                    PhoneLog.w(TAG, "drive link: device code request failed: ${result.message}")
                    _state.update { it.copy(linkFlow = LinkFlow.Failed(result.message)) }
                    return@launch
                }
                is DriveAuth.CodeResult.Ready -> result.code
            }
            val expiresAt = System.currentTimeMillis() + code.expiresInSec * 1000L
            _state.update { it.copy(linkFlow = LinkFlow.Awaiting(code.userCode, code.verificationUrl, expiresAt)) }
            var intervalMs = maxOf(code.intervalSec, 5) * 1000L
            while (System.currentTimeMillis() < expiresAt) {
                // Android may pause this app while Google is on top. Coming back to the app
                // cuts the wait short so approval is noticed at once, not an interval later.
                var waited = 0L
                while (waited < intervalMs && !pollNow) {
                    delay(250)
                    waited += 250
                }
                // Google rate-limits polling; never go faster than its minimum even when nudged.
                if (pollNow && waited < MIN_POLL_GAP_MS) delay(MIN_POLL_GAP_MS - waited)
                pollNow = false
                when (val poll = auth.poll(code.deviceCode)) {
                    DriveAuth.PollResult.Pending -> Unit
                    DriveAuth.PollResult.SlowDown -> intervalMs += 5_000
                    DriveAuth.PollResult.Approved -> {
                        finishDriveLink()
                        return@launch
                    }
                    DriveAuth.PollResult.Denied -> {
                        PhoneLog.w(TAG, "drive link: access declined in Google")
                        _state.update { it.copy(linkFlow = LinkFlow.Failed("Access was declined in Google.")) }
                        return@launch
                    }
                    DriveAuth.PollResult.Expired -> break
                    is DriveAuth.PollResult.Failed -> {
                        PhoneLog.w(TAG, "drive link: polling failed: ${poll.message}")
                        _state.update { it.copy(linkFlow = LinkFlow.Failed(poll.message)) }
                        return@launch
                    }
                }
            }
            PhoneLog.w(TAG, "drive link: device code expired unapproved")
            _state.update { it.copy(linkFlow = LinkFlow.Failed("The code expired. Start again for a fresh one.")) }
        }
    }

    private fun linkDriveRequest(token: String): WatchRequest.LinkDrive {
        val client = auth.issuingClient
        return WatchRequest.LinkDrive(token, client?.first, client?.second)
    }

    private suspend fun finishDriveLink() {
        val token = auth.refreshToken ?: return
        // Phone recordings made before Drive was linked can go up now, and so can anything
        // the watch has already handed over.
        RecorderUploads.kick(getApplication())
        RelayWorker.kick(getApplication())
        prefs.driveHandoffPending = true
        val nodeId = _state.value.watch.nodeId
        val reply = nodeId?.let { watch.request(it, linkDriveRequest(token)) }
        val sent = reply?.ok == true
        PhoneLog.i(TAG, "drive link: approved on phone (issuer=${if (auth.issuingClient != null) "web client" else "device client"}); " +
            "hand-off to watch: " + when {
                nodeId == null -> "queued, no watch"
                reply == null -> "queued, watch did not answer"
                else -> "ok=${reply.ok} note=${reply.note}"
            })
        if (sent) {
            prefs.driveHandoffPending = false
            applyReply(reply)
        }
        _state.update {
            it.copy(
                linkFlow = LinkFlow.Done(sentToWatch = sent),
                drive = it.drive.copy(phoneLinked = true, handoffPending = !sent)
            )
        }
        refreshDrive()
    }

    /** The app is back on screen: if a Drive approval is pending, check it right away. */
    fun onForeground() {
        if (_state.value.linkFlow is LinkFlow.Awaiting) pollNow = true
    }

    fun dismissDriveLink() {
        linkJob?.cancel()
        linkJob = null
        _state.update { it.copy(linkFlow = null) }
    }

    /**
     * Google revokes per grant, not per device: disconnecting ends access for the watch,
     * this phone, and any agent the user set up with the same approval.
     */
    fun disconnectDrive() {
        if (demo) {
            _state.update {
                it.copy(
                    drive = DriveUi(),
                    watch = it.watch.copy(
                        snapshot = it.watch.snapshot?.copy(driveLinked = false, driveAccountEmail = null)
                    )
                )
            }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(busy = "drive") }
            prefs.driveHandoffPending = false
            val nodeId = _state.value.watch.nodeId
            val reply = nodeId?.let { watch.request(it, WatchRequest.UnlinkDrive) }
            PhoneLog.i(TAG, "drive disconnect requested by user; watch unlink: " +
                (reply?.let { "ok=${it.ok}" } ?: if (nodeId == null) "no watch" else "no reply"))
            if (reply != null) applyReply(reply)
            auth.revokeAndForget()
            _state.update {
                it.copy(
                    busy = null,
                    drive = DriveUi(),
                    message = if (reply?.ok == true || nodeId == null) {
                        "Drive disconnected. Your files stay in your Drive."
                    } else {
                        "Drive access revoked. Your watch will notice on its next upload."
                    }
                )
            }
        }
    }

    // endregion

    // region agent + misc

    fun toggleScope(scope: AgentScope) {
        _state.update {
            val next = if (scope in it.agentScopes) it.agentScopes - scope else it.agentScopes + scope
            prefs.agentScopes = next.map(AgentScope::key).toSet()
            it.copy(agentScopes = next)
        }
    }

    fun setFastFaceUpdates(enabled: Boolean) {
        prefs.fastFaceUpdates = enabled
        _state.update { it.copy(fastFaceUpdates = enabled) }
        PhoneLog.i(TAG, "instant watch face updates ${if (enabled) "on" else "off"}")
        FaceWatchService.sync(getApplication())
    }

    fun markAgentHandoff() {
        if (!prefs.agentHandoffDone) PhoneLog.i(TAG, "agent prompt copied/shared for the first time")
        prefs.agentHandoffDone = true
        _state.update { it.copy(agentHandoffDone = true) }
    }

    fun completeOnboarding() {
        prefs.onboardingDone = true
        _state.update { it.copy(onboardingDone = true) }
    }

    fun say(message: String) = _state.update { it.copy(message = message) }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    // endregion

    // region debug preview states (debug builds only; see MainActivity)

    fun enterDemo(name: String) {
        demo = true
        val now = System.currentTimeMillis()
        val recording = WatchSnapshot(
            appVersionName = "1.3.0",
            recorderEnabled = true,
            recording = true,
            recordingStartedMs = now - (5 * 60 + 42) * 60_000L,
            pendingChunks = 2,
            lastUploadCompletedMs = now - 14 * 60_000L,
            driveLinked = true,
            driveAccountEmail = "you@gmail.com",
            disclosureAccepted = true,
            batteryLevel = 71,
            watchfaceInstalled = true,
            statusTimestampMs = now
        )
        val linked = WatchUi(WatchStage.Installed, "Galaxy Watch5 Pro", "demo", recording, true, now)
        val driveOk = DriveUi(
            phoneLinked = true,
            overview = DriveOverview("you@gmail.com", true, "chunk_demo.m4a", now - 14 * 60_000L)
        )
        _state.value = when (name) {
            "onboarding" -> UiState(onboardingDone = false)
            "nowatch" -> UiState(onboardingDone = true, watch = WatchUi(WatchStage.NoWatch))
            "appmissing" -> UiState(
                onboardingDone = true,
                watch = WatchUi(WatchStage.AppMissing, "Galaxy Watch5 Pro", "demo")
            )
            "fresh" -> UiState(
                onboardingDone = true,
                watch = linked.copy(
                    snapshot = recording.copy(
                        driveLinked = false, driveAccountEmail = null, lastUploadCompletedMs = 0, pendingChunks = 11
                    )
                )
            )
            "linking" -> UiState(
                onboardingDone = true,
                watch = linked.copy(snapshot = recording.copy(driveLinked = false, driveAccountEmail = null)),
                linkFlow = LinkFlow.Awaiting("HBQK-XWLD", "https://www.google.com/device", now + 1_800_000)
            )
            "away" -> UiState(
                onboardingDone = true,
                watch = linked.copy(reachable = false, snapshotAtMs = now - 3 * 3_600_000L),
                drive = driveOk,
                agentHandoffDone = true
            )
            else -> UiState(onboardingDone = true, watch = linked, drive = driveOk, agentHandoffDone = name == "done")
        }
    }

    private fun demoApply(request: WatchRequest) {
        if (request !is WatchRequest.UpdateSettings) {
            say("Demo mode: no watch attached.")
            return
        }
        _state.update {
            val s = it.watch.snapshot ?: return@update it
            it.copy(
                watch = it.watch.copy(
                    snapshot = s.copy(
                        recorderEnabled = request.recorderEnabled ?: s.recorderEnabled,
                        recording = request.recorderEnabled ?: s.recording,
                        healthMonitoringEnabled = request.healthMonitoringEnabled ?: s.healthMonitoringEnabled,
                        diagnosticsUploadEnabled = request.diagnosticsUploadEnabled ?: s.diagnosticsUploadEnabled,
                        phoneRelayEnabled = request.phoneRelayEnabled ?: s.phoneRelayEnabled,
                        uploadWifiOnly = request.uploadWifiOnly ?: s.uploadWifiOnly
                    )
                )
            )
        }
    }

    // endregion
}
