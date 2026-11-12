package ai.etti.clawhark.companion.recorder

/** Audio format. Matches the watch: 16 kHz mono AAC-LC at 32 kbps. */
object RecorderFormat {
    const val SAMPLE_RATE = 16_000
    const val CHANNELS = 1
    const val BIT_RATE = 32_000

    /** Audio plus ADTS headers, for storage estimates. */
    const val BYTES_PER_SECOND = BIT_RATE / 8 + Adts.HEADER_BYTES * SAMPLE_RATE / Adts.SAMPLES_PER_FRAME + 1

    /**
     * 15 minutes is about 3.7 MB: inside Drive's documented 5 MB limit for a single-request
     * multipart upload, and half the watch's 30 minutes so audio leaves the phone sooner.
     */
    const val CHUNK_MS = 15 * 60_000L

    /** When the battery is nearly gone, hand audio to Drive in smaller pieces. */
    const val SAVER_CHUNK_MS = 5 * 60_000L

    /** Longest stretch of audio a kill, crash or dead battery can cost. */
    const val SYNC_INTERVAL_MS = 2_000L
}

data class BatteryReading(val percent: Int?, val charging: Boolean)

enum class BatteryTier {
    Normal,
    /** Tell the user; keep recording unchanged. */
    Low,
    /** Hand off what is recorded now and switch to short chunks. */
    Saver,
    /** Finalize, upload and stop so the phone itself stays usable. */
    Critical
}

/**
 * The phone is the fallback when the watch has died, so it must not die recording.
 * Thresholds are for a phone on battery; a charging phone is never limited.
 */
object BatteryPolicy {
    const val LOW_PERCENT = 20
    const val SAVER_PERCENT = 10
    const val CRITICAL_PERCENT = 5

    /** A tier is only left once the level is this far above its threshold (no flapping at 20%/21%). */
    const val HYSTERESIS_PERCENT = 2

    fun tier(reading: BatteryReading, previous: BatteryTier = BatteryTier.Normal): BatteryTier {
        val percent = reading.percent ?: return BatteryTier.Normal
        if (reading.charging) return BatteryTier.Normal
        val raw = rawTier(percent)
        if (raw.ordinal >= previous.ordinal) return raw
        // Level rose without a charger (reporting jitter): hold the stricter tier inside the band.
        val held = rawTier(percent - HYSTERESIS_PERCENT)
        return if (held.ordinal < previous.ordinal) held else previous
    }

    private fun rawTier(percent: Int): BatteryTier = when {
        percent <= CRITICAL_PERCENT -> BatteryTier.Critical
        percent <= SAVER_PERCENT -> BatteryTier.Saver
        percent <= LOW_PERCENT -> BatteryTier.Low
        else -> BatteryTier.Normal
    }

    /** The user may insist on recording to the last percent; the 2 s sync keeps that safe. */
    fun mustStop(tier: BatteryTier, userOverride: Boolean): Boolean =
        tier == BatteryTier.Critical && !userOverride

    fun chunkMs(tier: BatteryTier): Long =
        if (tier >= BatteryTier.Saver) RecorderFormat.SAVER_CHUNK_MS else RecorderFormat.CHUNK_MS
}

enum class StorageTier { Ok, Low, Full }

/** Un-uploaded audio is never deleted to make room; the recorder stops instead. */
object StoragePolicy {
    const val MB = 1024L * 1024L

    /** Refuse to start below this: about three hours of audio. */
    const val START_MIN_BYTES = 50 * MB
    const val LOW_BYTES = 200 * MB

    /** Stop while there is still room to close the file cleanly. */
    const val STOP_BYTES = 25 * MB

    fun tier(freeBytes: Long): StorageTier = when {
        freeBytes < STOP_BYTES -> StorageTier.Full
        freeBytes < LOW_BYTES -> StorageTier.Low
        else -> StorageTier.Ok
    }

    fun canStart(freeBytes: Long): Boolean = freeBytes >= START_MIN_BYTES

    /** Hours of recording that fit before the recorder would stop itself. */
    fun hoursLeft(freeBytes: Long): Double =
        (freeBytes - STOP_BYTES).coerceAtLeast(0L) / (RecorderFormat.BYTES_PER_SECOND * 3600.0)
}
