package ai.etti.clawhark.companion.recorder.upload

import ai.etti.clawhark.companion.recorder.ChunkNaming
import org.json.JSONArray
import org.json.JSONObject

/** Why a recording is still on the phone. */
enum class UploadBlock {
    /** No network, DNS failure, timeout. */
    Offline,
    /** Drive was never connected on this phone, or access was revoked. Recordings wait locally. */
    NotLinked,
    /** Drive rejected the access token. It is refreshed on expiry, so this heals by retrying. */
    AuthRejected,
    /** The Google account is out of storage. */
    QuotaExceeded,
    RateLimited,
    ServerError,
    /** Drive answered with something unexpected, or stored bytes that do not match. */
    Rejected
}

enum class NextStep {
    /** Try again with backoff. */
    Retry,
    /** Nothing to do until the user connects Drive. */
    WaitForLink,
    /** Retrying quickly cannot help; try rarely and tell the user. */
    RetrySlowly
}

/** What Drive says it stores for a file. */
data class RemoteFile(val id: String, val sizeBytes: Long, val md5: String?)

/** Local facts about a finished chunk. Hashes are lowercase hex, as the watch writes them. */
data class LocalChunk(
    val name: String,
    val sizeBytes: Long,
    val sha256: String,
    val md5: String
)

/** What the recorder knows about a chunk beyond its bytes. Stored in Drive file metadata. */
data class ChunkMeta(
    val sessionId: String = "",
    val startedAtMs: Long = 0L,
    val tzOffsetMinutes: Int = 0,
    val durationMs: Long = 0L,
    /** `session_start`, `rotation`, `resumed_after_call`, `resumed_after_silence`, `resumed_after_mic_restart`. */
    val startCause: String = "",
    /** `rotation`, `stopped`, `silenced_by_call`, `silenced_by_system`, `low_battery`, `interrupted`, ... */
    val endCause: String = "",
    /** Length of the gap immediately before this chunk, when it resumed after one. */
    val gapBeforeMs: Long = 0L
) {
    fun toJson(): JSONObject = JSONObject()
        .put("session", sessionId)
        .put("started_at_ms", startedAtMs)
        .put("tz_offset_min", tzOffsetMinutes)
        .put("duration_ms", durationMs)
        .put("start_cause", startCause)
        .put("end_cause", endCause)
        .put("gap_before_ms", gapBeforeMs)

    companion object {
        fun parse(text: String): ChunkMeta? = runCatching {
            val json = JSONObject(text)
            ChunkMeta(
                sessionId = json.optString("session"),
                startedAtMs = json.optLong("started_at_ms"),
                tzOffsetMinutes = json.optInt("tz_offset_min"),
                durationMs = json.optLong("duration_ms"),
                startCause = json.optString("start_cause"),
                endCause = json.optString("end_cause"),
                gapBeforeMs = json.optLong("gap_before_ms")
            )
        }.getOrNull()
    }
}

/**
 * Rules for getting a chunk into Drive exactly once. The local file is deleted only after
 * Drive reports the same size and MD5 for it, whether we just uploaded it or found it
 * already there from an attempt whose reply was lost.
 */
object UploadPolicy {
    const val KIND_AUDIO_CHUNK = "AudioChunk"
    const val FOLDER_MIME = "application/vnd.google-apps.folder"

    /** Drive rejects appProperties whose key plus value exceed 124 UTF-8 bytes. */
    const val APP_PROPERTY_LIMIT_BYTES = 124

    fun classify(httpCode: Int, body: String = ""): UploadBlock = when {
        httpCode == 401 -> UploadBlock.AuthRejected
        httpCode == 403 && QUOTA_REASONS.any { body.contains(it) } -> UploadBlock.QuotaExceeded
        httpCode == 403 && RATE_REASONS.any { body.contains(it) } -> UploadBlock.RateLimited
        httpCode == 429 -> UploadBlock.RateLimited
        httpCode in 500..599 -> UploadBlock.ServerError
        else -> UploadBlock.Rejected
    }

    fun nextStep(block: UploadBlock): NextStep = when (block) {
        UploadBlock.NotLinked -> NextStep.WaitForLink
        UploadBlock.QuotaExceeded, UploadBlock.Rejected -> NextStep.RetrySlowly
        else -> NextStep.Retry
    }

    /**
     * Delay before attempt [failures] + 1 while the recorder is running. Once it has stopped
     * WorkManager owns the retries with its own exponential backoff.
     */
    fun backoffMs(block: UploadBlock, failures: Int): Long = when (nextStep(block)) {
        NextStep.WaitForLink -> WAIT_FOR_LINK_MS
        NextStep.RetrySlowly -> SLOW_RETRY_MS
        NextStep.Retry -> {
            val shift = (failures - 1).coerceIn(0, 10)
            (BASE_RETRY_MS shl shift).coerceAtMost(MAX_RETRY_MS)
        }
    }

    /** True only when Drive holds exactly the bytes we have. */
    fun verified(local: LocalChunk, remote: RemoteFile?): Boolean =
        remote != null && remote.id.isNotBlank() &&
            remote.sizeBytes == local.sizeBytes &&
            remote.md5 != null && remote.md5.equals(local.md5, ignoreCase = true)

    /** Newest `ClawHark` folder, the same choice the watch makes. */
    fun folderQuery(): String =
        "name='${ChunkNaming.DRIVE_FOLDER}' and mimeType='$FOLDER_MIME' and trashed=false"

    /** Same keys the watch de-duplicates on: content hash plus hash of the remote path. */
    fun dedupeQuery(folderId: String, local: LocalChunk, remotePathSha256: String): String =
        "'${literal(folderId)}' in parents and trashed=false and " +
            "appProperties has { key='clawhark_sha256' and value='${literal(local.sha256)}' } and " +
            "appProperties has { key='clawhark_remote_path_sha256' and value='${literal(remotePathSha256)}' }"

    /** Phone captures are raw ADTS; recordings relayed from the watch are MP4 audio. */
    fun mimeTypeFor(fileName: String): String =
        if (fileName.endsWith(".m4a", ignoreCase = true)) "audio/mp4" else ChunkNaming.MIME_TYPE

    fun fileMetadata(
        folderId: String,
        local: LocalChunk,
        remotePathSha256: String,
        meta: ChunkMeta,
        source: String = "phone"
    ): JSONObject {
        val properties = JSONObject()
        fun put(key: String, value: String) {
            if (value.isNotEmpty() && (key + value).toByteArray(Charsets.UTF_8).size <= APP_PROPERTY_LIMIT_BYTES) {
                properties.put(key, value)
            }
        }
        put("clawhark_kind", KIND_AUDIO_CHUNK)
        put("clawhark_remote_path_sha256", remotePathSha256)
        put("clawhark_sha256", local.sha256)
        // "phone": recorded here. "watch": recorded on the watch, relayed and uploaded by the phone.
        put("clawhark_source", source)
        put("clawhark_session", meta.sessionId)
        if (meta.startedAtMs > 0) put("clawhark_started_ms", meta.startedAtMs.toString())
        if (meta.startedAtMs > 0) put("clawhark_tz_offset_min", meta.tzOffsetMinutes.toString())
        if (meta.durationMs > 0) put("clawhark_duration_ms", meta.durationMs.toString())
        put("clawhark_start_cause", meta.startCause)
        put("clawhark_end_cause", meta.endCause)
        if (meta.gapBeforeMs > 0) put("clawhark_gap_before_ms", meta.gapBeforeMs.toString())
        return JSONObject()
            .put("name", local.name)
            .put("parents", JSONArray().put(folderId))
            .put("description", if (source == "watch") WATCH_RELAY_DESCRIPTION else description(meta))
            .put("appProperties", properties)
    }

    const val WATCH_RELAY_DESCRIPTION =
        "ClawHark watch recording, handed to the phone over Bluetooth and uploaded from there."

    /** Plain-language note shown in Drive's file details. */
    fun description(meta: ChunkMeta): String = buildString {
        append("ClawHark phone recorder (stand-in for the watch).")
        when (meta.startCause) {
            "resumed_after_call" ->
                append(" Starts after a phone call silenced the microphone${gapText(meta.gapBeforeMs)}; the call itself was not recorded.")
            "resumed_after_silence" ->
                append(" Starts after Android silenced the microphone${gapText(meta.gapBeforeMs)}.")
            "resumed_after_mic_restart" ->
                append(" Starts after the microphone was reopened${gapText(meta.gapBeforeMs)}.")
        }
        when (meta.endCause) {
            "silenced_by_call" -> append(" Ends where a phone call silenced the microphone.")
            "silenced_by_system" -> append(" Ends where Android silenced the microphone.")
            "low_battery" -> append(" Ends where the recorder stopped to save the phone's battery.")
            "storage_full" -> append(" Ends where the phone ran out of storage.")
            "interrupted" -> append(" Ends abruptly: the recorder was killed or the phone lost power.")
            "mic_lost" -> append(" Ends where the microphone stream failed.")
        }
    }

    private fun gapText(gapMs: Long): String = if (gapMs <= 0) "" else " for ${gapMs / 1000} s"

    private fun literal(value: String): String = value.replace("\\", "\\\\").replace("'", "\\'")

    private val QUOTA_REASONS = listOf("storageQuotaExceeded", "teamDriveFileLimitExceeded", "quotaExceeded")
    private val RATE_REASONS = listOf("userRateLimitExceeded", "rateLimitExceeded", "dailyLimitExceeded")

    const val BASE_RETRY_MS = 30_000L
    const val MAX_RETRY_MS = 15 * 60_000L
    const val SLOW_RETRY_MS = 30 * 60_000L
    const val WAIT_FOR_LINK_MS = 5 * 60_000L
}
