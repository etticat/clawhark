package ai.etti.clawhark.link

import org.json.JSONObject

/**
 * Wire contract between the ClawHark watch app and the phone companion.
 *
 * Transport is the Wear OS Data Layer request/response RPC (MessageClient.sendRequest),
 * which is end-to-end encrypted between paired devices and never touches a server.
 * Every exchange is one JSON request answered by one JSON [WatchReply].
 */
object WatchLink {
    const val PROTOCOL_VERSION = 1

    /** Single RPC path; the operation lives in the JSON body. */
    const val RPC_PATH = "/clawhark/rpc"

    /** Capability the watch app advertises (res/values/wear.xml). */
    const val CAPABILITY_WATCH = "clawhark_watch"

    /** Capability the phone companion advertises. */
    const val CAPABILITY_PHONE = "clawhark_phone"

    /** Largest request the watch will parse. Requests are tiny; this only bounds abuse. */
    const val MAX_REQUEST_BYTES = 16 * 1024
}

/** Operations the phone may ask of the watch. */
sealed class WatchRequest {
    /** Read-only status snapshot. */
    data object GetStatus : WatchRequest()

    /** Change any subset of the user-facing settings; null leaves a setting untouched. */
    data class UpdateSettings(
        val recorderEnabled: Boolean? = null,
        val healthMonitoringEnabled: Boolean? = null,
        val uploadWifiOnly: Boolean? = null,
        /** Health/status data and diagnostic logs to Drive. Off = only recordings leave the watch. */
        val diagnosticsUploadEnabled: Boolean? = null,
        /** Hand recordings to the phone for uploading when it is nearby. */
        val phoneRelayEnabled: Boolean? = null,
        val pauseWhenNotWorn: Boolean? = null
    ) : WatchRequest()

    /**
     * Hand the watch a Drive refresh token the user approved on the phone. [clientId] and
     * [clientSecret] name the OAuth client that issued it when that is not the watch's own
     * (a refresh token only works with its issuing client); null means "the watch's client".
     */
    data class LinkDrive(
        val refreshToken: String,
        val clientId: String? = null,
        val clientSecret: String? = null
    ) : WatchRequest()

    /** Forget (and revoke) the watch's Drive authorization. */
    data object UnlinkDrive : WatchRequest()

    /** Rotate the current chunk and upload pending recordings now. */
    data object UploadNow : WatchRequest()

    /** Re-download ClawHark/agent_face.json from Drive now. */
    data object RefreshAgentFace : WatchRequest()

    /**
     * Ask the watch for its Drive credentials so the phone can upload on its behalf. Both
     * ends are the same app, signed with the same key, on the user's own paired devices.
     */
    data object ShareDrive : WatchRequest()

    fun encode(): ByteArray {
        val json = JSONObject().put(KEY_VERSION, WatchLink.PROTOCOL_VERSION)
        when (this) {
            GetStatus -> json.put(KEY_OP, OP_STATUS)
            is UpdateSettings -> {
                json.put(KEY_OP, OP_SETTINGS)
                recorderEnabled?.let { json.put(KEY_RECORDER_ENABLED, it) }
                healthMonitoringEnabled?.let { json.put(KEY_HEALTH_ENABLED, it) }
                uploadWifiOnly?.let { json.put(KEY_WIFI_ONLY, it) }
                diagnosticsUploadEnabled?.let { json.put(KEY_DIAGNOSTICS_UPLOAD, it) }
                phoneRelayEnabled?.let { json.put(KEY_PHONE_RELAY, it) }
                pauseWhenNotWorn?.let { json.put("pause_when_not_worn", it) }
            }
            is LinkDrive -> {
                json.put(KEY_OP, OP_LINK_DRIVE).put(KEY_REFRESH_TOKEN, refreshToken)
                clientId?.let { json.put(KEY_CLIENT_ID, it) }
                clientSecret?.let { json.put(KEY_CLIENT_SECRET, it) }
            }
            UnlinkDrive -> json.put(KEY_OP, OP_UNLINK_DRIVE)
            UploadNow -> json.put(KEY_OP, OP_UPLOAD_NOW)
            RefreshAgentFace -> json.put(KEY_OP, OP_REFRESH_FACE)
            ShareDrive -> json.put(KEY_OP, OP_SHARE_DRIVE)
        }
        return json.toString().toByteArray(Charsets.UTF_8)
    }

    companion object {
        private const val KEY_VERSION = "v"
        private const val KEY_OP = "op"
        private const val KEY_RECORDER_ENABLED = "recorder_enabled"
        private const val KEY_HEALTH_ENABLED = "health_monitoring_enabled"
        private const val KEY_WIFI_ONLY = "upload_wifi_only"
        private const val KEY_DIAGNOSTICS_UPLOAD = "diagnostics_upload_enabled"
        private const val KEY_PHONE_RELAY = "phone_relay_enabled"
        private const val KEY_REFRESH_TOKEN = "refresh_token"
        private const val KEY_CLIENT_ID = "client_id"
        private const val KEY_CLIENT_SECRET = "client_secret"

        private const val OP_STATUS = "status"
        private const val OP_SETTINGS = "settings"
        private const val OP_LINK_DRIVE = "link_drive"
        private const val OP_UNLINK_DRIVE = "unlink_drive"
        private const val OP_UPLOAD_NOW = "upload_now"
        private const val OP_REFRESH_FACE = "refresh_agent_face"
        private const val OP_SHARE_DRIVE = "share_drive"

        /** Returns null for anything malformed, oversized, or from a newer incompatible protocol. */
        fun decode(bytes: ByteArray?): WatchRequest? {
            if (bytes == null || bytes.isEmpty() || bytes.size > WatchLink.MAX_REQUEST_BYTES) return null
            val json = try {
                JSONObject(String(bytes, Charsets.UTF_8))
            } catch (_: Exception) {
                return null
            }
            if (json.optInt(KEY_VERSION, -1) != WatchLink.PROTOCOL_VERSION) return null
            return when (json.optString(KEY_OP)) {
                OP_STATUS -> GetStatus
                OP_SETTINGS -> {
                    val request = UpdateSettings(
                        recorderEnabled = json.optBooleanOrNull(KEY_RECORDER_ENABLED),
                        healthMonitoringEnabled = json.optBooleanOrNull(KEY_HEALTH_ENABLED),
                        uploadWifiOnly = json.optBooleanOrNull(KEY_WIFI_ONLY),
                        diagnosticsUploadEnabled = json.optBooleanOrNull(KEY_DIAGNOSTICS_UPLOAD),
                        phoneRelayEnabled = json.optBooleanOrNull(KEY_PHONE_RELAY),
                        pauseWhenNotWorn = json.optBooleanOrNull("pause_when_not_worn")
                    )
                    // A settings request that changes nothing is a caller bug, not a no-op.
                    request.takeIf {
                        it.recorderEnabled != null || it.healthMonitoringEnabled != null || it.uploadWifiOnly != null ||
                            it.diagnosticsUploadEnabled != null || it.phoneRelayEnabled != null || it.pauseWhenNotWorn != null
                    }
                }
                OP_LINK_DRIVE -> {
                    fun credential(key: String) = json.optStringOrNull(key)
                        ?.takeIf { it.length <= 512 && it.none(Char::isWhitespace) }
                    val clientId = credential(KEY_CLIENT_ID)
                    // A client id that is present but unusable must not silently fall back to
                    // the watch's client: the token would then fail to refresh and unlink Drive.
                    if (json.has(KEY_CLIENT_ID) && clientId == null) return null
                    json.optString(KEY_REFRESH_TOKEN)
                        .takeIf { it.isNotBlank() && it.length <= 2048 && it.none(Char::isWhitespace) }
                        ?.let { LinkDrive(it, clientId, credential(KEY_CLIENT_SECRET).takeIf { clientId != null }) }
                }
                OP_UNLINK_DRIVE -> UnlinkDrive
                OP_UPLOAD_NOW -> UploadNow
                OP_REFRESH_FACE -> RefreshAgentFace
                OP_SHARE_DRIVE -> ShareDrive
                else -> null
            }
        }
    }
}

/** What the phone shows about the watch. Deliberately small: no audio, no health samples. */
data class WatchSnapshot(
    val appVersionName: String = "",
    val recorderEnabled: Boolean = false,
    val recording: Boolean = false,
    val recordingStartedMs: Long = 0L,
    val pendingChunks: Int = 0,
    val lastUploadCompletedMs: Long = 0L,
    val driveLinked: Boolean = false,
    val driveAccountEmail: String? = null,
    val healthMonitoringEnabled: Boolean = true,
    val uploadWifiOnly: Boolean = false,
    val diagnosticsUploadEnabled: Boolean = true,
    val phoneRelayEnabled: Boolean = true,
    val disclosureAccepted: Boolean = false,
    val batteryLevel: Int? = null,
    val batteryCharging: Boolean = false,
    val watchfaceInstalled: Boolean = false,
    val statusTimestampMs: Long = 0L,
    val pauseWhenNotWorn: Boolean? = null,
    val capturePauseReason: String? = null
) {
    fun toJson(): JSONObject = JSONObject()
        .put("app_version_name", appVersionName)
        .put("recorder_enabled", recorderEnabled)
        .put("recording", recording)
        .put("recording_started_ms", recordingStartedMs)
        .put("pending_chunks", pendingChunks)
        .put("last_upload_completed_ms", lastUploadCompletedMs)
        .put("drive_linked", driveLinked)
        .put("drive_account_email", driveAccountEmail ?: JSONObject.NULL)
        .put("health_monitoring_enabled", healthMonitoringEnabled)
        .put("upload_wifi_only", uploadWifiOnly)
        .put("diagnostics_upload_enabled", diagnosticsUploadEnabled)
        .put("phone_relay_enabled", phoneRelayEnabled)
        .put("disclosure_accepted", disclosureAccepted)
        .put("battery_level", batteryLevel ?: JSONObject.NULL)
        .put("battery_charging", batteryCharging)
        .put("watchface_installed", watchfaceInstalled)
        .put("status_timestamp_ms", statusTimestampMs)
        .put("pause_when_not_worn", pauseWhenNotWorn)
        .put("capture_pause_reason", capturePauseReason)

    companion object {
        fun fromJson(json: JSONObject): WatchSnapshot = WatchSnapshot(
            appVersionName = json.optString("app_version_name"),
            recorderEnabled = json.optBoolean("recorder_enabled"),
            recording = json.optBoolean("recording"),
            recordingStartedMs = json.optLong("recording_started_ms"),
            pendingChunks = json.optInt("pending_chunks"),
            lastUploadCompletedMs = json.optLong("last_upload_completed_ms"),
            driveLinked = json.optBoolean("drive_linked"),
            driveAccountEmail = json.optStringOrNull("drive_account_email"),
            healthMonitoringEnabled = json.optBoolean("health_monitoring_enabled", true),
            uploadWifiOnly = json.optBoolean("upload_wifi_only"),
            diagnosticsUploadEnabled = json.optBoolean("diagnostics_upload_enabled", true),
            phoneRelayEnabled = json.optBoolean("phone_relay_enabled", true),
            disclosureAccepted = json.optBoolean("disclosure_accepted"),
            batteryLevel = if (json.isNull("battery_level")) null else json.optInt("battery_level"),
            batteryCharging = json.optBoolean("battery_charging"),
            watchfaceInstalled = json.optBoolean("watchface_installed"),
            statusTimestampMs = json.optLong("status_timestamp_ms"),
            pauseWhenNotWorn = json.optBooleanOrNull("pause_when_not_worn"),
            capturePauseReason = json.optStringOrNull("capture_pause_reason")
        )
    }
}

/** The watch's answer to every request: outcome, an optional human note, and fresh status. */
data class WatchReply(
    val ok: Boolean,
    val note: String? = null,
    val snapshot: WatchSnapshot? = null,
    /** Only ever present in the reply to [WatchRequest.ShareDrive]. Never log it. */
    val drive: DriveCredentials? = null
) {
    data class DriveCredentials(val refreshToken: String, val clientId: String?, val clientSecret: String?) {
        override fun toString(): String = "DriveCredentials(redacted)"
    }

    fun encode(): ByteArray = JSONObject()
        .put("v", WatchLink.PROTOCOL_VERSION)
        .put("ok", ok)
        .put("note", note ?: JSONObject.NULL)
        .put("status", snapshot?.toJson() ?: JSONObject.NULL)
        .apply {
            drive?.let {
                put(
                    "drive",
                    JSONObject()
                        .put("refresh_token", it.refreshToken)
                        .put("client_id", it.clientId ?: JSONObject.NULL)
                        .put("client_secret", it.clientSecret ?: JSONObject.NULL)
                )
            }
        }
        .toString()
        .toByteArray(Charsets.UTF_8)

    companion object {
        const val NOTE_BAD_REQUEST = "bad_request"

        /** The mic can only be started while ClawHark is open on the watch. */
        const val NOTE_OPEN_WATCH_APP = "open_watch_app"

        fun decode(bytes: ByteArray?): WatchReply? {
            if (bytes == null || bytes.isEmpty()) return null
            return try {
                val json = JSONObject(String(bytes, Charsets.UTF_8))
                WatchReply(
                    ok = json.getBoolean("ok"),
                    note = json.optStringOrNull("note"),
                    snapshot = json.optJSONObject("status")?.let(WatchSnapshot::fromJson),
                    drive = json.optJSONObject("drive")?.let { d ->
                        d.optString("refresh_token").takeIf { it.isNotBlank() }?.let { token ->
                            DriveCredentials(token, d.optStringOrNull("client_id"), d.optStringOrNull("client_secret"))
                        }
                    }
                )
            } catch (_: Exception) {
                null
            }
        }
    }
}

private fun JSONObject.optBooleanOrNull(key: String): Boolean? =
    if (has(key) && !isNull(key)) (opt(key) as? Boolean) else null

private fun JSONObject.optStringOrNull(key: String): String? =
    if (has(key) && !isNull(key)) optString(key).takeIf { it.isNotBlank() } else null
