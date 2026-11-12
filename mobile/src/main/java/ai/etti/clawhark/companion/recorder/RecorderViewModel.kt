package ai.etti.clawhark.companion.recorder

import ai.etti.clawhark.companion.data.DriveAuth
import ai.etti.clawhark.companion.recorder.upload.RecorderUploads
import ai.etti.clawhark.companion.recorder.upload.UploadDrain
import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** State and actions for [ai.etti.clawhark.companion.ui.screens.RecorderScreen]. Owns nothing the service needs. */
class RecorderViewModel(app: Application) : AndroidViewModel(app) {
    private val store = RecorderStore(app)
    private val auth by lazy { DriveAuth(app) }

    /** Facts read from the device rather than from the recorder. */
    private data class Device(
        val battery: BatteryReading = BatteryReading(null, false),
        val freeBytes: Long = Long.MAX_VALUE,
        val consentAccepted: Boolean = false,
        val mic: MicPermission = MicPermission.NotAsked,
        val notificationsAllowed: Boolean = true,
        val notificationsAskable: Boolean = false,
        val driveLinked: Boolean = false,
        val interruptionAcknowledged: Boolean = true,
        val nowMs: Long = System.currentTimeMillis(),
        val nowElapsedMs: Long = SystemClock.elapsedRealtime()
    )

    private val device = MutableStateFlow(Device(consentAccepted = store.consentAccepted))
    private var micDeniedForever = false
    private var ticks = 0

    val ui: StateFlow<RecorderUi> = combine(RecorderRuntime.state, RecorderRuntime.uploads, device) { snapshot, uploads, d ->
        RecorderPresenter.present(
            RecorderInputs(
                snapshot = snapshot,
                uploads = uploads,
                battery = d.battery,
                freeBytes = d.freeBytes,
                consentAccepted = d.consentAccepted,
                mic = d.mic,
                notificationsAllowed = d.notificationsAllowed,
                notificationsAskable = d.notificationsAskable,
                driveLinked = d.driveLinked,
                interruptionAcknowledged = d.interruptionAcknowledged,
                nowMs = d.nowMs,
                nowElapsedMs = d.nowElapsedMs
            )
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, RecorderPresenter.present(RecorderInputs()))

    val level: StateFlow<Float> = RecorderRuntime.level
    val recording: StateFlow<RecorderSnapshot> = RecorderRuntime.state

    /** One-shot message for the screen (a start Android refused, for example). */
    val message = MutableStateFlow<String?>(null)

    val consentAccepted: Boolean get() = store.consentAccepted
    val micGranted: Boolean
        get() = ContextCompat.checkSelfPermission(getApplication(), Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    /** True when the system notification prompt has not been shown yet and is worth showing once. */
    val shouldAskNotifications: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !store.notificationPermissionAsked &&
            ContextCompat.checkSelfPermission(getApplication(), Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED

    init {
        // A session that died with the process is found, rescued and explained here.
        SessionRecovery.run(app)
        viewModelScope.launch(Dispatchers.IO) { UploadDrain.refreshStatus(app) }
        refresh(null)
    }

    /** Called every second while the screen is visible, and on resume with the hosting activity. */
    fun refresh(activity: Activity?) {
        val app = getApplication<Application>()
        val granted = micGranted
        if (granted) micDeniedForever = false
        val mic = when {
            granted -> MicPermission.Granted
            !store.micPermissionAsked -> MicPermission.NotAsked
            micDeniedForever -> MicPermission.DeniedForever
            else -> MicPermission.Denied
        }
        val notificationsAllowed = NotificationManagerCompat.from(app).areNotificationsEnabled()
        device.update {
            it.copy(
                battery = RecorderService.readBattery(app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))),
                freeBytes = store.files.freeBytes(),
                consentAccepted = store.consentAccepted,
                mic = mic,
                notificationsAllowed = notificationsAllowed,
                notificationsAskable = !notificationsAllowed && shouldAskNotifications,
                interruptionAcknowledged = store.interruptionAcknowledged,
                nowMs = System.currentTimeMillis(),
                nowElapsedMs = SystemClock.elapsedRealtime()
            )
        }
        // The Drive token lives in encrypted preferences: read it off the main thread, and not every second.
        if (activity != null || ticks++ % DRIVE_CHECK_EVERY_TICKS == 0) {
            viewModelScope.launch {
                val linked = withContext(Dispatchers.IO) { runCatching { auth.config != null && auth.isLinked }.getOrDefault(false) }
                val wasLinked = device.value.driveLinked
                device.update { it.copy(driveLinked = linked) }
                val waiting = RecorderRuntime.uploads.value
                val idle = !RecorderRuntime.state.value.machine.active
                // Drive just got connected, or the screen was opened with a backlog: send it.
                if (linked && idle && waiting.pendingCount > 0 && waiting.uploadingName == null && (!wasLinked || activity != null)) {
                    RecorderUploads.kick(app)
                }
            }
        }
    }

    fun acceptConsent() {
        store.consentAccepted = true
        device.update { it.copy(consentAccepted = true) }
    }

    fun onMicPermissionResult(granted: Boolean, activity: Activity?) {
        store.micPermissionAsked = true
        // Denied with no rationale offered means Android will not show the prompt again.
        micDeniedForever = !granted && activity != null &&
            !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.RECORD_AUDIO)
        refresh(activity)
    }

    fun onNotificationPermissionAsked() {
        store.notificationPermissionAsked = true
        refresh(null)
    }

    /** Only call while the screen is visible. */
    fun start(batteryOverride: Boolean) {
        when (RecorderService.start(getApplication(), batteryOverride)) {
            StartResult.Started -> acknowledgeLast()
            StartResult.NotAllowed ->
                message.value = "Android didn't allow recording to start. Keep ClawHark open and try again."
            StartResult.NeedsConsent, StartResult.NeedsMicPermission -> refresh(null)
        }
    }

    fun stop() = RecorderService.stop(getApplication())

    fun retryUploads() {
        RecorderUploads.kick(getApplication())
    }

    /** The user has read why the last session ended. */
    fun acknowledgeLast() {
        store.interruptionAcknowledged = true
        store.lastSession = null
        RecorderRuntime.state.update { it.copy(last = null) }
        RecorderNotifications(getApplication()).clearAlert()
        device.update { it.copy(interruptionAcknowledged = true) }
    }

    fun consumeMessage() {
        message.value = null
    }

    private companion object {
        const val DRIVE_CHECK_EVERY_TICKS = 5
    }
}
