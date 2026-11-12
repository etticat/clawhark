package ai.etti.clawhark.companion.recorder

/** Why the operating system is handing the recorder silence. Named only from evidence. */
enum class SilenceCause {
    /** The audio mode showed a phone or VoIP call while the microphone was silenced. */
    PhoneCall,
    /** Silenced with no call in sight: another app holds the mic, or mic access is switched off. */
    System
}

/**
 * Decides, buffer by buffer, whether the phone is really hearing anything.
 *
 * Android does not let an ordinary app record a phone call. While a call (or a more
 * privileged recorder) holds the microphone, our `AudioRecord` keeps "working" but is fed
 * exact digital zeros. A real microphone never produces seconds of exact zeros, so a run of
 * them is the evidence, on every Android version. On Android 10+ the OS also says so
 * directly ([onOsSilenced]); that only speeds up the verdict, it never overrides the samples.
 * If a device keeps delivering real audio during a call, no gap is claimed.
 *
 * Zeros are withheld rather than written: if sound returns before the verdict they are put
 * back, and if the gap is confirmed the chunk ends exactly where the silence began. The next
 * chunk starts when real samples return, so the gap is visible in the file names themselves.
 *
 * Counts samples, not wall time, so it is deterministic and unit-testable.
 */
class SilenceTracker(
    private val sampleRate: Int = RecorderFormat.SAMPLE_RATE,
    confirmMs: Long = CONFIRM_MS,
    fastConfirmMs: Long = FAST_CONFIRM_MS,
    restartAfterMs: Long = RESTART_AFTER_MS,
    restartEveryMs: Long = RESTART_EVERY_MS
) {
    sealed interface Decision {
        /** Real audio: encode it, after [leadingZeroSamples] of withheld silence. */
        data class Write(val leadingZeroSamples: Long = 0) : Decision

        /** Zeros, not yet a confirmed gap: keep the chunk open and write nothing. */
        data object Hold : Decision

        /** Gap confirmed. It began [samplesAgo] before the end of this buffer; close the chunk. */
        data class GapStarted(val samplesAgo: Long, val cause: SilenceCause) : Decision

        /** Still silenced; discard. */
        data object Drop : Decision

        /** Real audio is back: open a new chunk and encode this buffer. */
        data class GapEnded(val cause: SilenceCause) : Decision
    }

    private val confirmSamples = confirmMs * sampleRate / 1000
    private val fastConfirmSamples = fastConfirmMs * sampleRate / 1000
    private val restartAfterSamples = restartAfterMs * sampleRate / 1000
    private val restartEverySamples = restartEveryMs * sampleRate / 1000

    @Volatile
    private var osSilenced: Boolean? = null
    private var zeroRun = 0L
    private var callSeen = false
    private var samplesSinceRestartCheck = 0L
    private var restartedOnce = false

    var silenced = false
        private set

    /** Cause of the current gap, or of the suspected one while zeros are being withheld. */
    val cause: SilenceCause get() = if (callSeen) SilenceCause.PhoneCall else SilenceCause.System

    /** Android 10+: the OS reports whether this recording client is silenced. Null when unknown. */
    fun onOsSilenced(value: Boolean?) {
        osSilenced = value
    }

    fun onBuffer(samples: Int, allZero: Boolean, callActive: Boolean): Decision {
        if (samples <= 0) return if (silenced) Decision.Drop else Decision.Hold
        if (!allZero) {
            val leading = zeroRun
            zeroRun = 0
            if (silenced) {
                silenced = false
                val was = cause
                callSeen = false
                return Decision.GapEnded(was)
            }
            callSeen = false
            return Decision.Write(leading)
        }

        zeroRun += samples
        if (callActive) callSeen = true
        if (silenced) {
            samplesSinceRestartCheck += samples
            return Decision.Drop
        }
        val needed = if (osSilenced == true || callActive) fastConfirmSamples else confirmSamples
        if (zeroRun >= needed) {
            silenced = true
            samplesSinceRestartCheck = 0
            restartedOnce = false
            return Decision.GapStarted(zeroRun, cause)
        }
        return Decision.Hold
    }

    /**
     * After a call some devices leave the recording stream dead. Once nothing explains the
     * silence any more (no call, and the OS does not say we are silenced), reopening the
     * microphone is the only way to find out. Returns true when it is time to try.
     */
    fun restartDue(callActive: Boolean): Boolean {
        if (!silenced || callActive || osSilenced == true) {
            samplesSinceRestartCheck = 0
            return false
        }
        val threshold = if (restartedOnce) restartEverySamples else restartAfterSamples
        if (samplesSinceRestartCheck < threshold) return false
        samplesSinceRestartCheck = 0
        restartedOnce = true
        return true
    }

    companion object {
        /**
         * Whether a buffer must be treated as "nothing we may record". Exact zeros always are.
         * Where the OS does not itself silence recorders during a call (before Android 10), a
         * call in progress is treated the same way, so a call is never captured on any version.
         */
        fun inputIsSilent(allZero: Boolean, callActive: Boolean, osSilencesCalls: Boolean): Boolean =
            allZero || (callActive && !osSilencesCalls)

        /** Zeros with no other evidence must last this long before they count as a gap. */
        const val CONFIRM_MS = 3_000L

        /** With the OS reporting "silenced", or a call visibly in progress, half a second is enough. */
        const val FAST_CONFIRM_MS = 500L
        const val RESTART_AFTER_MS = 10_000L
        const val RESTART_EVERY_MS = 30_000L
    }
}
