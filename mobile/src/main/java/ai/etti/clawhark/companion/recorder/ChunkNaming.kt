package ai.etti.clawhark.companion.recorder

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * File names for phone recordings.
 *
 * The agent-side scripts are the contract: `scripts/pull.sh` and `watch_pull.sh` download
 * anything in the Drive folder root ending in `.m4a|.wav|.aac`; `scripts/transcribe.py` globs
 * `chunk_*.aac` and reads the start time with `chunk_(\d{4}-\d{2}-\d{2}_\d{2}-\d{2}-\d{2})`.
 * A phone chunk is `chunk_yyyy-MM-dd_HH-mm-ss_SSS_phone.aac`: the watch's own stamp (local
 * time, like the watch) plus a `_phone` source marker after it, where the watch already puts
 * suffixes for its WAV fallback files. Nothing on the agent side needs to change.
 */
object ChunkNaming {
    const val PREFIX = "chunk_"
    const val SOURCE_MARKER = "_phone"
    const val EXTENSION = ".aac"

    /** A chunk still being written. Never uploaded, never swept while the recorder owns it. */
    const val PARTIAL_SUFFIX = ".part"
    const val META_SUFFIX = ".json"
    const val DRIVE_FOLDER = "ClawHark"
    const val MIME_TYPE = "audio/aac"

    private const val STAMP_PATTERN = "yyyy-MM-dd_HH-mm-ss_SSS"
    private val FINAL_NAME = Regex("""chunk_(\d{4}-\d{2}-\d{2}_\d{2}-\d{2}-\d{2}_\d{3})_phone\.aac""")

    fun stamp(epochMs: Long, zone: TimeZone = TimeZone.getDefault()): String =
        SimpleDateFormat(STAMP_PATTERN, Locale.US).apply { timeZone = zone }.format(Date(epochMs))

    fun fileName(epochMs: Long, zone: TimeZone = TimeZone.getDefault()): String =
        PREFIX + stamp(epochMs, zone) + SOURCE_MARKER + EXTENSION

    /**
     * A name no other local chunk has. Wall clocks jump (manual change, DST, NTP), so two
     * chunks can ask for the same millisecond; step forward until the name is free.
     */
    fun uniqueFileName(
        epochMs: Long,
        zone: TimeZone = TimeZone.getDefault(),
        isTaken: (String) -> Boolean
    ): String {
        var at = epochMs
        repeat(MAX_BUMPS) {
            val name = fileName(at, zone)
            if (!isTaken(name)) return name
            at += 1
        }
        return fileName(at, zone)
    }

    fun isFinalChunk(name: String): Boolean = FINAL_NAME.matches(name)

    fun isPartialChunk(name: String): Boolean =
        name.endsWith(PARTIAL_SUFFIX) && isFinalChunk(name.removeSuffix(PARTIAL_SUFFIX))

    fun partialName(finalName: String): String = finalName + PARTIAL_SUFFIX

    fun finalNameOf(partialName: String): String = partialName.removeSuffix(PARTIAL_SUFFIX)

    fun metaName(finalName: String): String = finalName + META_SUFFIX

    /** The path the watch hashes into `clawhark_remote_path_sha256`. */
    fun remotePath(finalName: String): String = "$DRIVE_FOLDER/$finalName"

    /** Start time encoded in a chunk name, or null if the name is not one of ours. */
    fun startMs(name: String, zone: TimeZone = TimeZone.getDefault()): Long? {
        val match = FINAL_NAME.matchEntire(name.removeSuffix(PARTIAL_SUFFIX)) ?: return null
        return runCatching {
            SimpleDateFormat(STAMP_PATTERN, Locale.US).apply {
                timeZone = zone
                isLenient = false
            }.parse(match.groupValues[1])?.time
        }.getOrNull()
    }

    private const val MAX_BUMPS = 2_000
}
