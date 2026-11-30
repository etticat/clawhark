package ai.etti.clawhark

/**
 * Last-gasp hand-off: when the battery is about to run out, close the current chunk early
 * and send it to the phone so at most a few minutes of audio can be stranded on a dead watch.
 *
 * Field evidence (2026-11-21): the watch drained at about 3%/h, went from 2% to off in three
 * minutes, and died 50 s into sending a 30-minute chunk it had only started at 2%. Firing at
 * 6% leaves room to encode and send a full chunk; firing again at 3% sends what was recorded
 * since. Each threshold fires once per discharge; plugging in, or climbing clear of the top
 * threshold, re-arms them. Pure so it can be unit tested.
 */
internal object LastGaspRelayPolicy {
    /** Highest first. */
    val THRESHOLDS_PERCENT = listOf(6, 3)

    /** Only poll the battery on every 15 s tick once it is this low; otherwise the 5-minute sample is enough. */
    const val FAST_POLL_BELOW_PERCENT = 10

    /** Climbing back above this (or charging) re-arms the thresholds. */
    const val REARM_ABOVE_PERCENT = 8

    /** Don't bother rotating a chunk shorter than this; just send what is already finished. */
    const val MIN_CHUNK_AGE_TO_ROTATE_MS = 30_000L

    /** Sentinel for "no threshold handled in this discharge". */
    const val NONE_HANDLED = Int.MAX_VALUE

    data class Decision(
        /** The threshold that just fired, or null. */
        val firedThreshold: Int?,
        /** Lowest threshold handled so far; persist and pass back next time. */
        val handledThreshold: Int
    ) {
        val fire: Boolean get() = firedThreshold != null
    }

    fun evaluate(levelPercent: Int, charging: Boolean, handledThreshold: Int): Decision {
        if (levelPercent !in 0..100) return Decision(null, handledThreshold)
        if (charging || levelPercent > REARM_ABOVE_PERCENT) return Decision(null, NONE_HANDLED)
        // Lowest threshold at or above the current level that has not been handled yet. If the
        // level jumped past several at once, fire once for the lowest and mark all as handled.
        val crossed = THRESHOLDS_PERCENT.filter { levelPercent <= it && it < handledThreshold }
        val fired = crossed.minOrNull() ?: return Decision(null, handledThreshold)
        return Decision(fired, fired)
    }

    fun shouldFastPoll(lastKnownLevelPercent: Int, charging: Boolean): Boolean =
        !charging && lastKnownLevelPercent in 0..FAST_POLL_BELOW_PERCENT

    fun shouldRotate(chunkAgeMs: Long): Boolean = chunkAgeMs >= MIN_CHUNK_AGE_TO_ROTATE_MS
}

/**
 * Whether compressing a raw capture before it crosses Bluetooth gets it to the phone sooner
 * than sending it raw. Raw 16 kHz mono PCM is 32 KB per second of audio; 32 kbps AAC is about
 * 4 KB. The watch's lean encoder took 72 s for a 30-minute chunk at 2% battery (about 0.04 s
 * per second of audio) and Bluetooth carried 66-100 KB/s, so encoding wins by roughly 5x at
 * any chunk length. The estimate stays explicit so a much slower encoder flips the answer.
 */
internal object RelayTransferEstimate {
    const val PCM_BYTES_PER_AUDIO_SECOND = 16_000L * 2
    const val AAC_BYTES_PER_AUDIO_SECOND = 32_000L / 8
    const val ENCODE_SECONDS_PER_AUDIO_SECOND = 0.04
    const val LINK_BYTES_PER_SECOND = 66L * 1024

    fun rawSendSeconds(pcmBytes: Long, linkBytesPerSecond: Long = LINK_BYTES_PER_SECOND): Double =
        pcmBytes.coerceAtLeast(0L).toDouble() / linkBytesPerSecond.coerceAtLeast(1L)

    fun encodeThenSendSeconds(
        pcmBytes: Long,
        encodeSecondsPerAudioSecond: Double = ENCODE_SECONDS_PER_AUDIO_SECOND,
        linkBytesPerSecond: Long = LINK_BYTES_PER_SECOND
    ): Double {
        val audioSeconds = pcmBytes.coerceAtLeast(0L).toDouble() / PCM_BYTES_PER_AUDIO_SECOND
        return audioSeconds * encodeSecondsPerAudioSecond +
            audioSeconds * AAC_BYTES_PER_AUDIO_SECOND / linkBytesPerSecond.coerceAtLeast(1L)
    }

    fun encodeFirst(
        pcmBytes: Long,
        encodeSecondsPerAudioSecond: Double = ENCODE_SECONDS_PER_AUDIO_SECOND,
        linkBytesPerSecond: Long = LINK_BYTES_PER_SECOND
    ): Boolean = encodeThenSendSeconds(pcmBytes, encodeSecondsPerAudioSecond, linkBytesPerSecond) <
        rawSendSeconds(pcmBytes, linkBytesPerSecond)
}
