package ai.etti.clawhark.companion.recorder

enum class Phase {
    Idle,
    /** Service is up, microphone is being opened. */
    Starting,
    Recording,
    /** Microphone is open but the OS is feeding silence (call, another app, mic switched off). */
    Silenced,
    /** The microphone stream failed; reopening it with backoff. */
    Recovering,
    /** Closing the current file. No new audio is taken. */
    Stopping
}

enum class StopReason {
    User,
    BatteryCritical,
    StorageFull,
    PermissionMissing,
    ConsentMissing,
    /** Android refused to start a microphone service (app was not visible). */
    StartNotAllowed,
    /** The phone is shutting down or restarting. */
    DeviceShutdown,
    /** The process died mid-session (kill, crash, force stop, dead battery). Found on next launch. */
    Interrupted
}

data class MachineState(
    val phase: Phase = Phase.Idle,
    val silenceCause: SilenceCause? = null,
    /** Consecutive failed attempts to open the microphone. */
    val recoverAttempt: Int = 0,
    val batteryTier: BatteryTier = BatteryTier.Normal,
    val storageTier: StorageTier = StorageTier.Ok,
    /** The user chose to keep recording below the critical battery level. */
    val batteryOverride: Boolean = false,
    /** Why the current stop is happening, then why the last session ended. */
    val stopReason: StopReason? = null
) {
    val active: Boolean get() = phase != Phase.Idle
}

sealed interface RecorderEvent {
    data class Start(
        val consentAccepted: Boolean,
        val micPermission: Boolean,
        val battery: BatteryReading,
        val freeBytes: Long,
        val batteryOverride: Boolean
    ) : RecorderEvent

    /** The microphone is open and delivering buffers. */
    data object CaptureReady : RecorderEvent

    /** The microphone could not be opened, or the stream died. */
    data class CaptureFailed(val permissionLost: Boolean = false) : RecorderEvent
    data object RetryCapture : RecorderEvent
    data class Silenced(val cause: SilenceCause) : RecorderEvent
    data object AudioResumed : RecorderEvent
    data class Battery(val reading: BatteryReading) : RecorderEvent
    data class Storage(val freeBytes: Long) : RecorderEvent
    data class Stop(val reason: StopReason) : RecorderEvent

    /** The capture thread has closed its file and exited. */
    data object CaptureStopped : RecorderEvent
}

sealed interface RecorderEffect {
    data object StartCapture : RecorderEffect

    /** Close the file, release the microphone, then report [RecorderEvent.CaptureStopped]. */
    data object StopCapture : RecorderEffect
    data class ScheduleRetry(val delayMs: Long) : RecorderEffect

    /** Close the current chunk now so it can be uploaded; keep recording into a new one. */
    data object RotateChunk : RecorderEffect
    data class SetChunkLength(val chunkMs: Long) : RecorderEffect
    data object UploadNow : RecorderEffect

    /** Leave the foreground and stop the service. */
    data class Release(val reason: StopReason) : RecorderEffect
    data object RefreshNotification : RecorderEffect
}

data class Transition(val state: MachineState, val effects: List<RecorderEffect> = emptyList())

/**
 * The recorder's whole lifecycle as a pure function. The service feeds it events from the
 * microphone thread, the battery and the user, and carries out the effects it returns.
 * Everything that decides behaviour lives here so it can be tested without a phone.
 */
object RecorderMachine {

    fun reduce(state: MachineState, event: RecorderEvent): Transition = when (event) {
        is RecorderEvent.Start -> start(state, event)
        RecorderEvent.CaptureReady -> when (state.phase) {
            Phase.Starting, Phase.Recovering -> Transition(
                state.copy(phase = Phase.Recording, recoverAttempt = 0, silenceCause = null),
                listOf(RecorderEffect.RefreshNotification)
            )
            else -> Transition(state)
        }
        is RecorderEvent.CaptureFailed -> captureFailed(state, event)
        RecorderEvent.RetryCapture ->
            if (state.phase == Phase.Recovering) Transition(state, listOf(RecorderEffect.StartCapture)) else Transition(state)
        is RecorderEvent.Silenced -> when (state.phase) {
            // The engine closed the chunk at the start of the gap; get it to Drive.
            Phase.Recording -> Transition(
                state.copy(phase = Phase.Silenced, silenceCause = event.cause),
                listOf(RecorderEffect.UploadNow, RecorderEffect.RefreshNotification)
            )
            Phase.Silenced -> if (event.cause == state.silenceCause) Transition(state) else Transition(
                state.copy(silenceCause = event.cause), listOf(RecorderEffect.RefreshNotification)
            )
            else -> Transition(state)
        }
        RecorderEvent.AudioResumed ->
            if (state.phase == Phase.Silenced) {
                Transition(
                    state.copy(phase = Phase.Recording, silenceCause = null),
                    listOf(RecorderEffect.RefreshNotification)
                )
            } else {
                Transition(state)
            }
        is RecorderEvent.Battery -> battery(state, event.reading)
        is RecorderEvent.Storage -> storage(state, event.freeBytes)
        is RecorderEvent.Stop -> stop(state, event.reason)
        RecorderEvent.CaptureStopped -> when (state.phase) {
            Phase.Stopping -> {
                val reason = state.stopReason ?: StopReason.User
                Transition(
                    MachineState(stopReason = reason),
                    listOf(RecorderEffect.UploadNow, RecorderEffect.Release(reason))
                )
            }
            // The thread ended without being asked to: treat it as a stream failure.
            Phase.Starting, Phase.Recording, Phase.Silenced -> captureFailed(state, RecorderEvent.CaptureFailed())
            else -> Transition(state)
        }
    }

    private fun start(state: MachineState, event: RecorderEvent.Start): Transition {
        // A second start (double tap, notification plus screen) changes nothing.
        if (state.active) return Transition(state)
        val refusal = when {
            !event.consentAccepted -> StopReason.ConsentMissing
            !event.micPermission -> StopReason.PermissionMissing
            !StoragePolicy.canStart(event.freeBytes) -> StopReason.StorageFull
            BatteryPolicy.mustStop(BatteryPolicy.tier(event.battery), event.batteryOverride) ->
                StopReason.BatteryCritical
            else -> null
        }
        if (refusal != null) {
            return Transition(MachineState(stopReason = refusal), listOf(RecorderEffect.Release(refusal)))
        }
        val tier = BatteryPolicy.tier(event.battery)
        return Transition(
            MachineState(
                phase = Phase.Starting,
                batteryTier = tier,
                storageTier = StoragePolicy.tier(event.freeBytes),
                batteryOverride = event.batteryOverride
            ),
            listOf(
                RecorderEffect.SetChunkLength(BatteryPolicy.chunkMs(tier)),
                RecorderEffect.StartCapture,
                RecorderEffect.RefreshNotification
            )
        )
    }

    private fun captureFailed(state: MachineState, event: RecorderEvent.CaptureFailed): Transition {
        if (state.phase == Phase.Idle || state.phase == Phase.Stopping) return Transition(state)
        if (event.permissionLost) {
            // Nothing is capturing any more, so there is nothing to wait for.
            return Transition(
                MachineState(stopReason = StopReason.PermissionMissing),
                listOf(RecorderEffect.UploadNow, RecorderEffect.Release(StopReason.PermissionMissing))
            )
        }
        // Never give up on its own: a long call on an old Android version can hold the mic
        // for an hour, and the user is relying on this to come back. They can always stop it.
        val attempt = state.recoverAttempt + 1
        return Transition(
            state.copy(phase = Phase.Recovering, recoverAttempt = attempt, silenceCause = null),
            listOf(
                RecorderEffect.UploadNow,
                RecorderEffect.ScheduleRetry(retryDelayMs(attempt)),
                RecorderEffect.RefreshNotification
            )
        )
    }

    private fun battery(state: MachineState, reading: BatteryReading): Transition {
        val tier = BatteryPolicy.tier(reading, state.batteryTier)
        if (!state.active || state.phase == Phase.Stopping || tier == state.batteryTier) {
            return Transition(if (state.active) state.copy(batteryTier = tier) else state)
        }
        val next = state.copy(batteryTier = tier)
        if (BatteryPolicy.mustStop(tier, state.batteryOverride)) return stop(next, StopReason.BatteryCritical)
        val effects = buildList {
            add(RecorderEffect.SetChunkLength(BatteryPolicy.chunkMs(tier)))
            // Crossing into the saver band: what is recorded so far goes to Drive right away.
            val enteredSaver = tier >= BatteryTier.Saver && state.batteryTier < BatteryTier.Saver
            if (enteredSaver && state.phase == Phase.Recording) add(RecorderEffect.RotateChunk)
            add(RecorderEffect.RefreshNotification)
        }
        return Transition(next, effects)
    }

    private fun storage(state: MachineState, freeBytes: Long): Transition {
        val tier = StoragePolicy.tier(freeBytes)
        if (!state.active || state.phase == Phase.Stopping || tier == state.storageTier) return Transition(state)
        val next = state.copy(storageTier = tier)
        if (tier == StorageTier.Full) return stop(next, StopReason.StorageFull)
        return Transition(next, listOf(RecorderEffect.RefreshNotification))
    }

    private fun stop(state: MachineState, reason: StopReason): Transition = when (state.phase) {
        Phase.Idle, Phase.Stopping -> Transition(state)
        // No capture thread is running while waiting to retry; finish at once.
        Phase.Recovering -> Transition(
            MachineState(stopReason = reason),
            listOf(RecorderEffect.UploadNow, RecorderEffect.Release(reason))
        )
        else -> Transition(
            state.copy(phase = Phase.Stopping, stopReason = reason, silenceCause = null),
            listOf(RecorderEffect.StopCapture, RecorderEffect.RefreshNotification)
        )
    }

    /** 1 s, 2 s, 4 s ... capped at 30 s. */
    fun retryDelayMs(attempt: Int): Long {
        val shift = (attempt - 1).coerceIn(0, 10)
        return (1_000L shl shift).coerceAtMost(MAX_RETRY_DELAY_MS)
    }

    const val MAX_RETRY_DELAY_MS = 30_000L
}
