package ai.etti.clawhark.companion.recorder

import android.annotation.SuppressLint
import ai.etti.clawhark.companion.recorder.upload.RecorderUploads
import ai.etti.clawhark.companion.recorder.upload.UploadDrain
import ai.etti.clawhark.companion.recorder.upload.UploadPolicy
import android.Manifest
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import ai.etti.clawhark.companion.PhoneLog
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

/**
 * Finds a session that ended without saying goodbye (process killed, crash, force stop, dead
 * battery, reboot), rescues its audio and records what happened. Main thread only.
 */
internal object SessionRecovery {
    /** Returns true if an interrupted session was found by this call. */
    fun run(context: Context): Boolean {
        val store = RecorderStore(context)
        if (RecorderRuntime.state.value.machine.active) return false
        val startedAt = store.activeSessionStartedAtMs
        if (startedAt == 0L) {
            if (RecorderRuntime.state.value.last == null) {
                RecorderRuntime.state.update { it.copy(last = store.lastSession) }
            }
            return false
        }
        // No session is running in this process, so no writer can still own a file.
        store.files.release()
        val lastWrite = store.files.lastOrphanWriteMs()
        val rescued = store.files.recoverOrphans()
        val last = LastSession(
            reason = StopReason.Interrupted,
            startedAtMs = startedAt,
            endedAtMs = if (lastWrite > 0) lastWrite else startedAt,
            capturedMs = 0L,
            chunks = rescued
        )
        store.lastSession = last
        store.interruptionAcknowledged = false
        store.activeSessionStartedAtMs = 0L
        RecorderRuntime.state.update { RecorderSnapshot(last = last) }
        UploadDrain.refreshStatus(context)
        RecorderUploads.kick(context)
        return true
    }
}

enum class StartResult { Started, NeedsConsent, NeedsMicPermission, NotAllowed }

/**
 * The phone recorder's foreground service (type `microphone`).
 *
 * Android only allows a microphone service to start while the app is visible, and will not
 * let one restart itself from the background. So: [start] is only ever called from a visible
 * activity, and if the process dies the service does not pretend it can carry on. It rescues
 * the audio, tells the user, and waits for them to tap.
 */
private const val LOG_TAG = "Recorder"

class RecorderService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var store: RecorderStore
    private lateinit var notifications: RecorderNotifications

    private var machine = MachineState()
    private var engine: CaptureEngine? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var sessionId = ""
    private var chunkMs = RecorderFormat.CHUNK_MS
    private var capturedBeforeMs = 0L
    private var micLostElapsedMs = 0L
    private var hadCapture = false
    private var battery = BatteryReading(null, false)
    private var uploadFailures = 0
    private var draining = false
    private var receiversRegistered = false
    private var finishing = false

    private val retryCapture = Runnable { dispatch(RecorderEvent.RetryCapture) }
    private val retryUpload = Runnable { drainNow() }
    private val tick = object : Runnable {
        override fun run() {
            onTick()
            main.postDelayed(this, TICK_MS)
        }
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_BATTERY_CHANGED -> {
                    battery = readBattery(intent)
                    dispatch(RecorderEvent.Battery(battery))
                }
                // Close the file while there is still time.
                Intent.ACTION_SHUTDOWN -> dispatch(RecorderEvent.Stop(StopReason.DeviceShutdown))
            }
        }
    }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            main.post {
                uploadFailures = 0
                drainNow()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        store = RecorderStore(this)
        notifications = RecorderNotifications(this)
        notifications.ensureChannels()
        PhoneLog.i(LOG_TAG, "service created")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> handleStart(intent.getBooleanExtra(EXTRA_BATTERY_OVERRIDE, false))
            ACTION_STOP -> when {
                machine.active -> dispatch(RecorderEvent.Stop(StopReason.User))
                !finishing -> stopSelf()
            }
            // Recreated by Android after the process died mid-session.
            else -> handleRestartAfterDeath()
        }
        return START_STICKY
    }

    /** Swiping the app away must not end a recording; the foreground service keeps going. */
    override fun onTaskRemoved(rootIntent: Intent?) = Unit

    override fun onDestroy() {
        // Normally everything is already torn down. If Android destroys us mid-session, save what we can.
        PhoneLog.i(LOG_TAG, "service destroyed (active=${machine.active} phase=${machine.phase})")
        // A "paused" notice must never outlive the recorder that posted it.
        notifications.clearPaused()
        main.removeCallbacksAndMessages(null)
        engine?.stopAndJoin("interrupted")
        engine = null
        unregisterReceivers()
        releaseWakeLock()
        if (machine.active) {
            // Destroyed without a stop: the session marker is still set, so this records it as interrupted.
            machine = MachineState()
            RecorderRuntime.state.value = RecorderSnapshot()
            if (SessionRecovery.run(this)) notifications.alert(StopReason.Interrupted)
        }
        super.onDestroy()
    }

    // --- Starting ---------------------------------------------------------------------------

    private fun handleStart(batteryOverride: Boolean) {
        if (machine.active) {
            // Double start: already recording. Nothing changes.
            return
        }
        SessionRecovery.run(this)
        val consent = store.consentAccepted
        val permission = hasMicPermission()
        machine = MachineState()
        // startForegroundService() obliges us to go foreground first, whatever happens next.
        if (!enterForeground()) {
            finishRefused(StopReason.StartNotAllowed)
            return
        }
        battery = readBattery(registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)))
        dispatch(
            RecorderEvent.Start(
                consentAccepted = consent,
                micPermission = permission,
                battery = battery,
                freeBytes = store.files.freeBytes(),
                batteryOverride = batteryOverride
            )
        )
    }

    private fun handleRestartAfterDeath() {
        if (machine.active || finishing) return
        val interrupted = SessionRecovery.run(this)
        // Up to Android 10 a service restarted in the background may still use the microphone,
        // so the session simply continues. From Android 11 it may not; ask the user instead.
        val mayResumeSilently = Build.VERSION.SDK_INT < Build.VERSION_CODES.R
        if (interrupted && mayResumeSilently && store.consentAccepted && hasMicPermission()) {
            store.interruptionAcknowledged = true
            handleStart(batteryOverride = false)
            return
        }
        if (interrupted) notifications.alert(StopReason.Interrupted)
        stopSelf()
    }

    // The manifest declares foregroundServiceType="microphone"; lint misreads the merged release manifest.
    @SuppressLint("ForegroundServiceType")
    private fun enterForeground(): Boolean = try {
        val notification = notifications.ongoing(RecorderRuntime.state.value.copy(machine = MachineState(Phase.Starting)), battery)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
        ServiceCompat.startForeground(this, RecorderNotifications.ID_ONGOING, notification, type)
        true
    } catch (_: Exception) {
        // ForegroundServiceStartNotAllowedException (not visible) or SecurityException (no mic permission).
        false
    }

    private fun finishRefused(reason: StopReason) {
        val last = LastSession(reason, 0L, System.currentTimeMillis(), 0L, 0)
        store.lastSession = last
        RecorderRuntime.state.value = RecorderSnapshot(machine = MachineState(stopReason = reason), last = last)
        stopSelf()
    }

    // --- State machine plumbing -------------------------------------------------------------

    private fun dispatch(event: RecorderEvent) {
        val before = machine
        val transition = RecorderMachine.reduce(machine, event)
        machine = transition.state
        // State changes only: level and tick events arrive many times a second.
        if (before.phase != machine.phase || before.batteryTier != machine.batteryTier ||
            before.storageTier != machine.storageTier || before.stopReason != machine.stopReason
        ) {
            PhoneLog.i(
                LOG_TAG,
                "${event::class.simpleName}: ${before.phase} -> ${machine.phase} battery=${machine.batteryTier} " +
                    "storage=${machine.storageTier} stop=${machine.stopReason} effects=${transition.effects.map { it::class.simpleName }}"
            )
        }
        if (!before.active && machine.active) beginSession()
        logTransition(before, machine, event)
        publish()
        transition.effects.forEach(::perform)
    }

    private fun perform(effect: RecorderEffect) {
        when (effect) {
            is RecorderEffect.SetChunkLength -> {
                chunkMs = effect.chunkMs
                engine?.chunkMs = effect.chunkMs
            }
            RecorderEffect.StartCapture -> startEngine()
            RecorderEffect.StopCapture -> {
                val running = engine
                if (running == null) dispatch(RecorderEvent.CaptureStopped) else running.requestStop(endCause(machine.stopReason))
            }
            is RecorderEffect.ScheduleRetry -> {
                main.removeCallbacks(retryCapture)
                main.postDelayed(retryCapture, effect.delayMs)
            }
            RecorderEffect.RotateChunk -> engine?.requestRotate("low_battery_handoff")
            RecorderEffect.UploadNow -> {
                uploadFailures = 0
                drainNow()
                // Also queued with WorkManager, in case this process does not live to finish it.
                RecorderUploads.kick(this)
            }
            is RecorderEffect.Release -> release(effect.reason)
            RecorderEffect.RefreshNotification ->
                if (machine.active) {
                    notifications.updateOngoing(RecorderRuntime.state.value, battery)
                } else {
                    notifications.clearPaused()
                }
        }
    }

    private fun beginSession() {
        sessionId = UUID.randomUUID().toString().substring(0, 8)
        capturedBeforeMs = 0L
        hadCapture = false
        micLostElapsedMs = 0L
        val now = System.currentTimeMillis()
        store.activeSessionStartedAtMs = now
        store.interruptionAcknowledged = true
        notifications.clearAlert()
        RecorderRuntime.state.value = RecorderSnapshot(
            machine = machine,
            sessionId = sessionId,
            startedAtMs = now,
            startedAtElapsedMs = SystemClock.elapsedRealtime(),
            last = null
        )
        acquireWakeLock()
        registerReceivers()
        main.removeCallbacks(tick)
        main.postDelayed(tick, TICK_MS)
    }

    private fun startEngine() {
        engine?.stopAndJoin("mic_lost")
        val resumed = hadCapture
        val gapMs = if (resumed && micLostElapsedMs > 0) SystemClock.elapsedRealtime() - micLostElapsedMs else 0L
        val callbacks = Callbacks()
        engine = CaptureEngine(
            context = this,
            files = store.files,
            sessionId = sessionId,
            firstChunkCause = if (resumed) "resumed_after_mic_restart" else "session_start",
            firstChunkGapMs = gapMs,
            chunkMs = chunkMs,
            listener = callbacks
        ).also {
            callbacks.owner = it
            it.start()
        }
    }

    private fun release(reason: StopReason) {
        main.removeCallbacks(retryCapture)
        main.removeCallbacks(retryUpload)
        main.removeCallbacks(tick)
        // Defensive: every path here has already stopped the engine, except a stop while reconnecting.
        engine?.let {
            capturedBeforeMs += it.capturedSamples.get() * 1000L / RecorderFormat.SAMPLE_RATE
            it.stopAndJoin(endCause(reason))
        }
        engine = null
        // If a stuck microphone thread was left behind, its file is now an orphan to rescue.
        store.files.release()
        val snapshot = RecorderRuntime.state.value
        val last = LastSession(
            reason = reason,
            startedAtMs = snapshot.startedAtMs,
            endedAtMs = System.currentTimeMillis(),
            capturedMs = capturedBeforeMs,
            chunks = snapshot.chunksSaved
        )
        store.lastSession = last
        store.activeSessionStartedAtMs = 0L
        RecorderRuntime.state.value = RecorderSnapshot(machine = machine, last = last)
        RecorderRuntime.level.value = 0f
        unregisterReceivers()
        UploadDrain.refreshStatus(this)
        // WorkManager owns whatever is left once this service is gone.
        RecorderUploads.kick(this)
        val recorded = snapshot.startedAtMs > 0
        if (recorded && RecorderRuntime.uploads.value.pendingCount > 0) {
            finishWithUpload(reason)
        } else {
            leaveForeground(reason, alert = recorded)
        }
    }

    /**
     * The microphone is closed, but stay in the foreground (bounded) while the last chunks go
     * to Drive. A foreground service is not deferred by Doze or Battery Saver, which is what
     * makes "upload before the phone dies" real at 5% battery.
     */
    private fun finishWithUpload(reason: StopReason) {
        finishing = true
        notifications.updateFinishing(RecorderRuntime.uploads.value.pendingCount)
        uploadScope.launch {
            withTimeoutOrNull(FINISH_UPLOAD_MS) { runCatching { UploadDrain.run(applicationContext) } }
            finishing = false
            // The user may have started a new session while the old one was uploading.
            if (!machine.active) leaveForeground(reason, alert = true)
        }
    }

    private fun leaveForeground(reason: StopReason, alert: Boolean) {
        releaseWakeLock()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        if (alert) notifications.alert(reason)
        stopSelf()
    }

    private fun publish() {
        RecorderRuntime.state.update { it.copy(machine = machine) }
    }

    private fun logTransition(before: MachineState, after: MachineState, event: RecorderEvent) {
        val now = System.currentTimeMillis()
        val added = mutableListOf<SessionEvent>()
        if (event is RecorderEvent.CaptureReady && before.phase == Phase.Starting) {
            hadCapture = true
            added += SessionEvent(now, SessionEvent.Kind.Started)
        }
        if (event is RecorderEvent.CaptureReady && before.phase == Phase.Recovering) {
            val lostFor = if (micLostElapsedMs > 0) SystemClock.elapsedRealtime() - micLostElapsedMs else 0L
            if (hadCapture) added += SessionEvent(now, SessionEvent.Kind.MicRestored, lostFor)
            else added += SessionEvent(now, SessionEvent.Kind.Started)
            hadCapture = true
        }
        if (after.phase == Phase.Recovering && before.phase != Phase.Recovering) {
            micLostElapsedMs = SystemClock.elapsedRealtime()
            added += SessionEvent(now, SessionEvent.Kind.MicLost)
        }
        if (after.active && after.batteryTier != before.batteryTier && after.batteryTier > before.batteryTier) {
            when (after.batteryTier) {
                BatteryTier.Low -> added += SessionEvent(now, SessionEvent.Kind.BatteryLow)
                BatteryTier.Saver -> added += SessionEvent(now, SessionEvent.Kind.BatterySaver)
                else -> Unit
            }
        }
        if (after.active && before.storageTier == StorageTier.Ok && after.storageTier == StorageTier.Low) {
            added += SessionEvent(now, SessionEvent.Kind.StorageLow)
        }
        if (added.isNotEmpty()) appendLog(added)
    }

    private fun appendLog(events: List<SessionEvent>) {
        RecorderRuntime.state.update { it.copy(log = (it.log + events).takeLast(MAX_LOG) ) }
    }

    private fun endCause(reason: StopReason?): String = when (reason) {
        StopReason.BatteryCritical -> "low_battery"
        StopReason.StorageFull -> "storage_full"
        StopReason.DeviceShutdown -> "device_shutdown"
        StopReason.PermissionMissing -> "permission_removed"
        else -> "stopped"
    }

    // --- Capture thread callbacks (hop to main) ---------------------------------------------

    /**
     * One per engine. Everything hops to the main thread, and anything from an engine that has
     * since been replaced (a stalled microphone thread waking up late) is ignored.
     */
    private inner class Callbacks : CaptureEngine.Listener {
        @Volatile var owner: CaptureEngine? = null

        private fun post(block: () -> Unit) {
            main.post { if (owner != null && engine === owner) block() }
        }

        override fun onCaptureReady() = post { dispatch(RecorderEvent.CaptureReady) }

        override fun onSilenced(cause: SilenceCause, sinceElapsedMs: Long, sinceWallMs: Long, callActive: Boolean) = post {
            RecorderRuntime.state.update {
                it.copy(
                    gapSinceElapsedMs = sinceElapsedMs,
                    gapSinceMs = sinceWallMs,
                    callActive = callActive,
                    log = (it.log + SessionEvent(
                        sinceWallMs,
                        if (cause == SilenceCause.PhoneCall) SessionEvent.Kind.SilencedByCall else SessionEvent.Kind.SilencedBySystem
                    )).takeLast(MAX_LOG)
                )
            }
            dispatch(RecorderEvent.Silenced(cause))
        }

        override fun onSilenceUpdate(cause: SilenceCause, callActive: Boolean) = post {
            RecorderRuntime.state.update { snapshot ->
                // The call showed up after the silence did: correct the log line rather than add one.
                val log = if (cause == SilenceCause.PhoneCall && snapshot.log.lastOrNull()?.kind == SessionEvent.Kind.SilencedBySystem) {
                    snapshot.log.dropLast(1) + snapshot.log.last().copy(kind = SessionEvent.Kind.SilencedByCall)
                } else {
                    snapshot.log
                }
                snapshot.copy(callActive = callActive, log = log)
            }
            dispatch(RecorderEvent.Silenced(cause))
        }

        override fun onResumed(cause: SilenceCause, gapMs: Long) = post {
            RecorderRuntime.state.update {
                it.copy(
                    gapSinceElapsedMs = 0L,
                    gapSinceMs = 0L,
                    callActive = false,
                    log = (it.log + SessionEvent(System.currentTimeMillis(), SessionEvent.Kind.Resumed, gapMs)).takeLast(MAX_LOG)
                )
            }
            dispatch(RecorderEvent.AudioResumed)
        }

        // A saved chunk counts whichever engine wrote it.
        override fun onChunkSaved(file: File, durationMs: Long) {
            PhoneLog.i(LOG_TAG, "chunk saved ${file.name} durationMs=$durationMs bytes=${file.length()}")
            main.post {
                if (machine.active) RecorderRuntime.state.update { it.copy(chunksSaved = it.chunksSaved + 1) }
                UploadDrain.refreshStatus(this@RecorderService)
                if (machine.active) perform(RecorderEffect.UploadNow)
            }
        }

        override fun onFailed(permissionLost: Boolean) = post {
            PhoneLog.w(LOG_TAG, "capture failed permissionLost=$permissionLost micPermission=${hasMicPermission()}")
            retireEngine()
            dispatch(RecorderEvent.CaptureFailed(permissionLost || !hasMicPermission()))
        }

        override fun onStopped() = post {
            retireEngine()
            dispatch(RecorderEvent.CaptureStopped)
        }
    }

    private fun retireEngine() {
        engine?.let { capturedBeforeMs += it.capturedSamples.get() * 1000L / RecorderFormat.SAMPLE_RATE }
        engine = null
    }

    // --- Housekeeping -----------------------------------------------------------------------

    private fun onTick() {
        if (!machine.active) return
        val running = engine
        val now = SystemClock.elapsedRealtime()
        // A read that has not returned for this long is stuck (route change, HAL hiccup).
        if (running != null && machine.phase != Phase.Stopping && now - running.lastReadElapsedMs > STALL_MS) {
            if (!running.isAbandoned) {
                running.abandon()
            } else {
                // It did not come loose. Leave that thread behind and open the microphone afresh;
                // the file it held is rescued as an orphan by the next upload pass.
                store.files.release()
                retireEngine()
                dispatch(RecorderEvent.CaptureFailed())
            }
        }
        val captured = capturedBeforeMs + (running?.capturedSamples?.get() ?: 0L) * 1000L / RecorderFormat.SAMPLE_RATE
        RecorderRuntime.state.update { it.copy(capturedMs = captured) }
        dispatch(RecorderEvent.Storage(store.files.freeBytes()))
    }

    private fun drainNow() {
        main.removeCallbacks(retryUpload)
        if (draining) return
        draining = true
        uploadScope.launch {
            val outcome = runCatching { UploadDrain.run(applicationContext) }
                .onFailure { PhoneLog.w(LOG_TAG, "upload drain threw", it) }
                .getOrNull()
            draining = false
            val block = outcome?.block
            if (outcome == null || (outcome.remaining > 0 && block != null)) {
                uploadFailures += 1
                val delay = if (block != null) UploadPolicy.backoffMs(block, uploadFailures) else UploadPolicy.BASE_RETRY_MS
                if (machine.active) main.postDelayed(retryUpload, delay)
            } else {
                uploadFailures = 0
                // A chunk may have closed while this drain was running.
                if (outcome.remaining > 0 && machine.active) main.post(retryUpload)
            }
        }
    }

    private fun registerReceivers() {
        if (receiversRegistered) return
        receiversRegistered = true
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_SHUTDOWN)
        }
        ContextCompat.registerReceiver(this, batteryReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        runCatching {
            getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(networkCallback)
        }
    }

    private fun unregisterReceivers() {
        if (!receiversRegistered) return
        receiversRegistered = false
        runCatching { unregisterReceiver(batteryReceiver) }
        runCatching { getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(networkCallback) }
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val power = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "clawhark:phone-recorder").apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun releaseWakeLock() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    companion object {
        const val ACTION_START = "ai.etti.clawhark.companion.recorder.START"
        const val ACTION_STOP = "ai.etti.clawhark.companion.recorder.STOP"
        private const val EXTRA_BATTERY_OVERRIDE = "battery_override"
        private const val TICK_MS = 5_000L
        private const val STALL_MS = 8_000L
        private const val MAX_LOG = 40
        private const val FINISH_UPLOAD_MS = 45_000L

        /** Outlives the service so an upload in flight is not cut off when recording stops. */
        private val uploadScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

        /**
         * The only way to start recording. Call it from a visible activity: Android refuses
         * to start a microphone service from the background.
         */
        fun start(context: Context, batteryOverride: Boolean = false): StartResult {
            val store = RecorderStore(context)
            if (!store.consentAccepted) return StartResult.NeedsConsent
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            if (!granted) return StartResult.NeedsMicPermission
            val intent = Intent(context, RecorderService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_BATTERY_OVERRIDE, batteryOverride)
            return try {
                ContextCompat.startForegroundService(context, intent)
                StartResult.Started
            } catch (_: Exception) {
                StartResult.NotAllowed
            }
        }

        fun stop(context: Context) {
            // A plain startService: the service is already in the foreground when this matters.
            runCatching { context.startService(Intent(context, RecorderService::class.java).setAction(ACTION_STOP)) }
        }

        fun readBattery(intent: Intent?): BatteryReading {
            if (intent == null) return BatteryReading(null, false)
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            val percent = if (level >= 0 && scale > 0) level * 100 / scale else null
            return BatteryReading(percent, intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0)
        }
    }
}
