package ai.etti.clawhark.companion.recorder

import ai.etti.clawhark.companion.recorder.upload.UploadBlock
import kotlinx.coroutines.flow.MutableStateFlow

/** One line of the session log shown on screen. Times are wall clock. */
data class SessionEvent(val atMs: Long, val kind: Kind, val durationMs: Long = 0L) {
    enum class Kind {
        Started,
        SilencedByCall,
        SilencedBySystem,
        /** Real audio is flowing again; [durationMs] is how long nothing was recorded. */
        Resumed,
        MicLost,
        MicRestored,
        BatteryLow,
        BatterySaver,
        StorageLow
    }
}

data class RecorderSnapshot(
    val machine: MachineState = MachineState(),
    val sessionId: String? = null,
    val startedAtMs: Long = 0L,
    /** `SystemClock.elapsedRealtime()` at start: immune to clock and timezone changes. */
    val startedAtElapsedMs: Long = 0L,
    /** `elapsedRealtime` when the current gap began, or 0. */
    val gapSinceElapsedMs: Long = 0L,
    val gapSinceMs: Long = 0L,
    /** A call is in progress right now, as far as the audio mode shows. */
    val callActive: Boolean = false,
    /** Audio actually written, excluding gaps. */
    val capturedMs: Long = 0L,
    val chunksSaved: Int = 0,
    val log: List<SessionEvent> = emptyList(),
    val last: LastSession? = null
) {
    val phase: Phase get() = machine.phase
}

data class UploadStatus(
    val pendingCount: Int = 0,
    val pendingBytes: Long = 0L,
    val uploadingName: String? = null,
    val block: UploadBlock? = null,
    val lastUploadedAtMs: Long = 0L,
    val uploadedTotal: Int = 0
)

/**
 * In-process meeting point between the service, the upload drain and the screen.
 * Nothing here is persisted; after a process death the truth is rebuilt from disk.
 */
object RecorderRuntime {
    val state = MutableStateFlow(RecorderSnapshot())
    val uploads = MutableStateFlow(UploadStatus())

    /** 0..1 input level, about ten times a second while the microphone is open. */
    val level = MutableStateFlow(0f)
}
