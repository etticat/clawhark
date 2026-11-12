package ai.etti.clawhark

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

class AgentFaceStore(
    private val statusDir: File,
    private val nowMs: () -> Long = System::currentTimeMillis
) {
    constructor(context: Context) : this(File(context.filesDir, "status"))

    private val payloadFile = File(statusDir, FILE_NAME)
    private val markerFile = File(statusDir, MARKER_FILE_NAME)
    private val rejectionFile = File(statusDir, REJECTION_FILE_NAME)

    fun read(): AgentFacePayload {
        if (!payloadFile.exists()) return AgentFacePayload.EMPTY
        return try {
            val rawJson = payloadFile.readText()
            val marker = driveMarkerForSavedPayload(rawJson)
            val payload = AgentFacePayload.fromJson(rawJson)
            payload.copy(
                driveBacked = marker != null,
                driveSyncedAtMs = marker?.syncedAtMs,
                drivePayloadSha256 = marker?.payloadSha256,
                drivePayloadBytes = marker?.payloadBytes,
                updatedAtMs = payload.updatedAtMs ?: marker?.syncedAtMs,
                updatedAtSource = payload.updatedAtSource ?: marker
                    ?.syncedAtMs
                    ?.let { AgentFacePayload.UPDATED_AT_SOURCE_DRIVE_SYNC_MARKER }
            )
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed to parse agent face payload", e)
            AgentFacePayload.EMPTY.copy(
                headline = "Payload error",
                message = "agent_face.json could not be parsed.",
                driveBacked = false
            )
        }
    }

    fun save(rawJson: String): AgentFacePayload {
        val syncedAtMs = nowMs()
        statusDir.mkdirs()
        var normalizedJson = rawJson
        val payload = try {
            normalizedJson = AgentFacePayload.normalizedJsonObjectText(rawJson)
            AgentFacePayload.fromJson(normalizedJson)
                .also { AgentFacePayloadDriveContract.requirePublishable(it, syncedAtMs) }
        } catch (e: Exception) {
            recordRejection(rawJson, syncedAtMs, e)
            throw e
        }
        payloadFile.writeTextAtomically(normalizedJson)
        markerFile.writeTextAtomically(driveMarkerFor(normalizedJson, syncedAtMs, payload))
        rejectionFile.delete()
        return payload.copy(
            driveBacked = true,
            driveSyncedAtMs = syncedAtMs,
            drivePayloadSha256 = sha256(normalizedJson),
            drivePayloadBytes = normalizedJson.toByteArray(Charsets.UTF_8).size.toLong(),
            updatedAtMs = payload.updatedAtMs ?: syncedAtMs,
            updatedAtSource = payload.updatedAtSource ?: AgentFacePayload.UPDATED_AT_SOURCE_DRIVE_SYNC_MARKER
        )
    }

    fun readLastRejection(): AgentFaceDrivePayloadRejection? {
        if (!rejectionFile.exists()) return null
        return try {
            val json = JSONObject(rejectionFile.readText())
            AgentFaceDrivePayloadRejection(
                rejectedAtMs = json.optLong("rejected_at_ms", 0L).takeIf { it > 0L } ?: return null,
                payloadSha256 = json.optString("payload_sha256", "").trim().ifEmpty { return null },
                payloadBytes = json.optLong("payload_bytes", -1L).takeIf { it >= 0L } ?: return null,
                reason = json.optString("reason", "").trim().ifEmpty { "unknown" },
                jsonObjectValid = json.optBoolean("json_object_valid", false),
                topLevelKeys = json.optJSONArray("top_level_keys").toStringList(),
                actionRequired = json.optString("action_required", "").trim()
                    .ifEmpty { AgentFacePayloadDriveContract.ACTION_PUBLISH_VALID_AGENT_PAYLOAD }
            )
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed to parse agent face rejection marker", e)
            null
        }
    }

    private fun driveMarkerForSavedPayload(rawJson: String): DriveMarker? {
        if (!markerFile.exists()) return null
        return try {
            val marker = JSONObject(markerFile.readText())
            val valid = marker.optString("source") == "drive" &&
                marker.optString("payload_sha256") == sha256(rawJson) &&
                marker.optLong("payload_bytes", -1L) == rawJson.toByteArray(Charsets.UTF_8).size.toLong()
            if (!valid) return null
            DriveMarker(
                syncedAtMs = marker.optLong("synced_at_ms", 0L).takeIf { it > 0L },
                payloadSha256 = marker.optString("payload_sha256", "").trim().ifEmpty { null },
                payloadBytes = marker.optLong("payload_bytes", -1L).takeIf { it >= 0L }
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun driveMarkerFor(rawJson: String, syncedAtMs: Long, payload: AgentFacePayload): String {
        val bytes = rawJson.toByteArray(Charsets.UTF_8).size
        return JSONObject()
            .put("source", "drive")
            .put("synced_at_ms", syncedAtMs)
            .put("payload_sha256", sha256(rawJson))
            .put("payload_bytes", bytes)
            .apply {
                payload.payloadFingerprint
                    ?.takeIf { it.isNotBlank() }
                    ?.let { put("payload_fingerprint", it) }
                payload.computedPayloadFingerprint
                    ?.takeIf { it.isNotBlank() }
                    ?.let { put("computed_payload_fingerprint", it) }
                put("payload_fingerprint_verified", payload.payloadFingerprintVerified)
                put("control_plane_verified", payload.controlPlaneVerified())
                payload.payloadSchemaVersion?.let { put("payload_schema_version", it) }
                payload.decisionId?.takeIf { it.isNotBlank() }?.let { put("decision_id", it) }
                payload.decisionEpochMs?.let { put("decision_epoch_ms", it) }
                payload.updatedAtMs?.let { put("updated_at_ms", it) }
                payload.expiresAtMs?.let { put("expires_at_ms", it) }
            }
            .toString()
    }

    private fun recordRejection(rawJson: String, rejectedAtMs: Long, error: Throwable) {
        val rawBytes = rawJson.toByteArray(Charsets.UTF_8)
        val parsed = runCatching { JSONObject(AgentFacePayload.normalizedJsonObjectText(rawJson)) }.getOrNull()
        val reason = error.message
            ?.lineSequence()
            ?.map { it.trim() }
            ?.firstOrNull { it.isNotEmpty() }
            ?.take(MAX_REJECTION_REASON_CHARS)
            ?: error.javaClass.simpleName
        val marker = JSONObject()
            .put("source", "drive")
            .put("rejected_at_ms", rejectedAtMs)
            .put("payload_sha256", sha256(rawJson))
            .put("payload_bytes", rawBytes.size)
            .put("reason", reason)
            .put("json_object_valid", parsed != null)
            .put("top_level_keys", JSONArray(parsed?.keys()?.asSequence()?.toList().orEmpty().sorted()))
            .put("action_required", AgentFacePayloadDriveContract.ACTION_PUBLISH_VALID_AGENT_PAYLOAD)
            .toString()
        runCatching { rejectionFile.writeTextAtomically(marker) }
            .onFailure { AppLog.e(TAG, "Failed to persist agent face rejection marker", it) }
    }

    private fun sha256(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
    }

    companion object {
        const val FILE_NAME = "agent_face.json"
        const val MARKER_FILE_NAME = "agent_face.drive_marker.json"
        const val REJECTION_FILE_NAME = "agent_face.rejection.json"
        private const val TAG = "AgentFaceStore"
        private const val MAX_REJECTION_REASON_CHARS = 500
    }

    private data class DriveMarker(
        val syncedAtMs: Long?,
        val payloadSha256: String?,
        val payloadBytes: Long?
    )

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return buildList {
            for (index in 0 until length()) {
                optString(index, "").trim().takeIf { it.isNotEmpty() }?.let(::add)
            }
        }
    }
}

internal object AgentFacePayloadDriveContract {
    const val ACTION_PUBLISH_VALID_AGENT_PAYLOAD = "publish_valid_agent_drive_payload"

    fun normalizedPublishableJson(rawJson: String, nowMs: Long): String {
        val normalized = AgentFacePayload.normalizedJsonObjectText(rawJson)
        requirePublishable(AgentFacePayload.fromJson(normalized), nowMs)
        return normalized
    }

    fun requirePublishable(payload: AgentFacePayload, nowMs: Long) {
        val failures = buildList {
            if (!payload.controlPlaneVerified()) add("control plane fields must identify Agent Drive executor authority")
            if (payload.payloadSchemaVersion != 1) add("payload_schema_version must be 1")
            if (payload.decisionId.isNullOrBlank()) add("decision_id is required")
            if (payload.decisionEpochMs == null || payload.decisionEpochMs <= 0L) add("decision_epoch_ms must be positive")
            if (!payload.payloadFingerprintVerified || payload.payloadFingerprint.isNullOrBlank()) {
                add("payload_fingerprint must be present and verified")
            }
            if (payload.feedbackKey.isNullOrBlank()) add("feedback_key is required")
            if (payload.priorityReason.isNullOrBlank()) add("priority_reason is required")
            if (payload.standingDirectives.isEmpty()) add("standing_directives is required")
            if (!payload.hasRequiredStandingDirectives()) add("standing_directives missing required Agent directives")
            if (AgentFaceVisibleLines.normalDriveLines(payload, nowMs).size < 3) {
                add("watchface_lines must contain at least 3 visible Drive lines")
            }
            payload.backgroundImage?.let { requested ->
                if (AgentFaceBackgroundImage.normalizedDriveFileName(requested) == null) {
                    add("background_image must be a safe local Drive image filename")
                }
            }
        }
        require(failures.isEmpty()) {
            "agent_face.json is not publishable to the watch: ${failures.joinToString("; ")}"
        }
    }

    private fun AgentFacePayload.hasRequiredStandingDirectives(): Boolean {
        val names = standingDirectives.map { it.name }.toSet()
        return REQUIRED_STANDING_DIRECTIVES.all { it in names }
    }

    private val REQUIRED_STANDING_DIRECTIVES = setOf(
        "always_on_microphone",
        "sensor_quality_and_stress",
        "cycling_zone_2",
        "multi_watch_data_completeness",
        "battery_16h",
        "drive_control_plane_integrity"
    )
}

data class AgentFaceDrivePayloadRejection(
    val rejectedAtMs: Long,
    val payloadSha256: String,
    val payloadBytes: Long,
    val reason: String,
    val jsonObjectValid: Boolean,
    val topLevelKeys: List<String>,
    val actionRequired: String
)

object AgentFaceDrivePayloadRejectionFields {
    fun putInto(json: JSONObject, rejection: AgentFaceDrivePayloadRejection?, nowMs: Long) {
        json.put("agent_face_last_payload_rejected", rejection != null)
        if (rejection == null) return
        json.put("agent_face_last_rejection_at_ms", rejection.rejectedAtMs)
        json.put("agent_face_last_rejection_age_ms", (nowMs - rejection.rejectedAtMs).coerceAtLeast(0L))
        json.put("agent_face_last_rejection_payload_sha256", rejection.payloadSha256)
        json.put("agent_face_last_rejection_payload_bytes", rejection.payloadBytes)
        json.put("agent_face_last_rejection_reason", rejection.reason)
        json.put("agent_face_last_rejection_json_object_valid", rejection.jsonObjectValid)
        json.put("agent_face_last_rejection_top_level_keys", JSONArray(rejection.topLevelKeys))
        json.put("agent_face_last_rejection_action_required", rejection.actionRequired)
    }
}
