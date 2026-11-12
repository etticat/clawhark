package ai.etti.clawhark

import org.json.JSONObject
import kotlin.math.max
import kotlin.math.roundToLong

data class DriveTransferBatterySample(
    val level: Int? = null,
    val charging: Boolean? = null,
    val drainPercentPerHour: Double? = null
)

data class DriveTransferAttributionSnapshot(
    val sessionId: String? = null,
    val sessionOperation: String? = null,
    val sessionReason: String? = null,
    val sessionActive: Boolean = false,
    val sessionStartedAtMs: Long = 0L,
    val sessionUpdatedAtMs: Long = 0L,
    val sessionFinishedAtMs: Long = 0L,
    val sessionDurationMs: Long = 0L,
    val sessionFileCount: Int = 0,
    val sessionSuccessCount: Int = 0,
    val sessionFailureCount: Int = 0,
    val sessionVerifiedCount: Int = 0,
    val sessionBytes: Long = 0L,
    val sessionUploadedBytes: Long = 0L,
    val sessionDownloadedBytes: Long = 0L,
    val sessionSucceededBytes: Long = 0L,
    val sessionFailedBytes: Long = 0L,
    val sessionAverageBytesPerSecond: Double? = null,
    val sessionBatteryStartLevel: Int? = null,
    val sessionBatteryEndLevel: Int? = null,
    val sessionBatteryDeltaPercent: Int? = null,
    val sessionBatteryDrainPercentPerHour: Double? = null,
    val sessionBatteryStartCharging: Boolean? = null,
    val sessionBatteryEndCharging: Boolean? = null,
    val sessionBatteryStartDrainPercentPerHour: Double? = null,
    val sessionBatteryLatestDrainPercentPerHour: Double? = null,
    val lastOperation: String? = null,
    val lastDirection: String? = null,
    val lastKind: String? = null,
    val lastSuccess: Boolean? = null,
    val lastVerified: Boolean? = null,
    val lastBytes: Long? = null,
    val lastAtMs: Long = 0L
) {
    val hasSession: Boolean
        get() = sessionId != null
}

object DriveTransferAttributionFields {
    const val SCHEMA_VERSION = 1

    fun putInto(json: JSONObject, snapshot: DriveTransferAttributionSnapshot) {
        if (!snapshot.hasSession) return
        json.put("drive_transfer_attribution_schema_version", SCHEMA_VERSION)
        snapshot.sessionId?.let { json.put("drive_transfer_session_id", it) }
        snapshot.sessionOperation?.let { json.put("drive_transfer_session_operation", it) }
        snapshot.sessionReason?.let { json.put("drive_transfer_session_reason", it) }
        json.put("drive_transfer_session_active", snapshot.sessionActive)
        if (snapshot.sessionStartedAtMs > 0L) {
            json.put("drive_transfer_session_started_at_ms", snapshot.sessionStartedAtMs)
        }
        if (snapshot.sessionUpdatedAtMs > 0L) {
            json.put("drive_transfer_session_updated_at_ms", snapshot.sessionUpdatedAtMs)
        }
        if (snapshot.sessionFinishedAtMs > 0L) {
            json.put("drive_transfer_session_finished_at_ms", snapshot.sessionFinishedAtMs)
        }
        if (snapshot.sessionDurationMs > 0L) {
            json.put("drive_transfer_session_duration_ms", snapshot.sessionDurationMs)
        }
        json.put("drive_transfer_session_file_count", snapshot.sessionFileCount)
        json.put("drive_transfer_session_success_count", snapshot.sessionSuccessCount)
        json.put("drive_transfer_session_failure_count", snapshot.sessionFailureCount)
        json.put("drive_transfer_session_verified_count", snapshot.sessionVerifiedCount)
        json.put("drive_transfer_session_bytes", snapshot.sessionBytes)
        json.put("drive_transfer_session_uploaded_bytes", snapshot.sessionUploadedBytes)
        json.put("drive_transfer_session_downloaded_bytes", snapshot.sessionDownloadedBytes)
        json.put("drive_transfer_session_succeeded_bytes", snapshot.sessionSucceededBytes)
        json.put("drive_transfer_session_failed_bytes", snapshot.sessionFailedBytes)
        snapshot.sessionAverageBytesPerSecond
            ?.takeIf { it.isFinite() && it >= 0.0 }
            ?.let { json.put("drive_transfer_session_average_bytes_per_second", it) }
        snapshot.sessionBatteryStartLevel?.let { json.put("drive_transfer_session_battery_start_level", it) }
        snapshot.sessionBatteryEndLevel?.let { json.put("drive_transfer_session_battery_end_level", it) }
        snapshot.sessionBatteryDeltaPercent?.let { json.put("drive_transfer_session_battery_delta_percent", it) }
        snapshot.sessionBatteryDrainPercentPerHour
            ?.takeIf { it.isFinite() && it >= 0.0 }
            ?.let { json.put("drive_transfer_session_battery_drain_percent_per_hour", it) }
        snapshot.sessionBatteryStartCharging?.let { json.put("drive_transfer_session_battery_start_charging", it) }
        snapshot.sessionBatteryEndCharging?.let { json.put("drive_transfer_session_battery_end_charging", it) }
        snapshot.sessionBatteryStartDrainPercentPerHour
            ?.takeIf { it.isFinite() && it >= 0.0 }
            ?.let { json.put("drive_transfer_session_battery_start_drain_percent_per_hour", it) }
        snapshot.sessionBatteryLatestDrainPercentPerHour
            ?.takeIf { it.isFinite() && it >= 0.0 }
            ?.let { json.put("drive_transfer_session_battery_latest_drain_percent_per_hour", it) }
        snapshot.lastOperation?.let { json.put("drive_transfer_last_operation", it) }
        snapshot.lastDirection?.let { json.put("drive_transfer_last_direction", it) }
        snapshot.lastKind?.let { json.put("drive_transfer_last_kind", it) }
        snapshot.lastSuccess?.let { json.put("drive_transfer_last_success", it) }
        snapshot.lastVerified?.let { json.put("drive_transfer_last_verified", it) }
        snapshot.lastBytes?.let { json.put("drive_transfer_last_bytes", it) }
        if (snapshot.lastAtMs > 0L) json.put("drive_transfer_last_at_ms", snapshot.lastAtMs)
    }

    fun fromJson(json: JSONObject): DriveTransferAttributionSnapshot {
        val sessionId = json.optCleanString("drive_transfer_session_id") ?: return DriveTransferAttributionSnapshot()
        return DriveTransferAttributionSnapshot(
            sessionId = sessionId,
            sessionOperation = json.optCleanString("drive_transfer_session_operation"),
            sessionReason = json.optCleanString("drive_transfer_session_reason"),
            sessionActive = json.optBoolean("drive_transfer_session_active", false),
            sessionStartedAtMs = json.optNonNegativeLongOrNull("drive_transfer_session_started_at_ms") ?: 0L,
            sessionUpdatedAtMs = json.optNonNegativeLongOrNull("drive_transfer_session_updated_at_ms") ?: 0L,
            sessionFinishedAtMs = json.optNonNegativeLongOrNull("drive_transfer_session_finished_at_ms") ?: 0L,
            sessionDurationMs = json.optNonNegativeLongOrNull("drive_transfer_session_duration_ms") ?: 0L,
            sessionFileCount = json.optNonNegativeInt("drive_transfer_session_file_count"),
            sessionSuccessCount = json.optNonNegativeInt("drive_transfer_session_success_count"),
            sessionFailureCount = json.optNonNegativeInt("drive_transfer_session_failure_count"),
            sessionVerifiedCount = json.optNonNegativeInt("drive_transfer_session_verified_count"),
            sessionBytes = json.optNonNegativeLongOrNull("drive_transfer_session_bytes") ?: 0L,
            sessionUploadedBytes = json.optNonNegativeLongOrNull("drive_transfer_session_uploaded_bytes") ?: 0L,
            sessionDownloadedBytes = json.optNonNegativeLongOrNull("drive_transfer_session_downloaded_bytes") ?: 0L,
            sessionSucceededBytes = json.optNonNegativeLongOrNull("drive_transfer_session_succeeded_bytes") ?: 0L,
            sessionFailedBytes = json.optNonNegativeLongOrNull("drive_transfer_session_failed_bytes") ?: 0L,
            sessionAverageBytesPerSecond = json.optNonNegativeDoubleOrNull(
                "drive_transfer_session_average_bytes_per_second"
            ),
            sessionBatteryStartLevel = json.optIntOrNull("drive_transfer_session_battery_start_level")
                ?.takeIf { it in 0..100 },
            sessionBatteryEndLevel = json.optIntOrNull("drive_transfer_session_battery_end_level")
                ?.takeIf { it in 0..100 },
            sessionBatteryDeltaPercent = json.optIntOrNull("drive_transfer_session_battery_delta_percent")
                ?.takeIf { it >= 0 },
            sessionBatteryDrainPercentPerHour = json.optNonNegativeDoubleOrNull(
                "drive_transfer_session_battery_drain_percent_per_hour"
            ),
            sessionBatteryStartCharging = json.optNullableBoolean("drive_transfer_session_battery_start_charging"),
            sessionBatteryEndCharging = json.optNullableBoolean("drive_transfer_session_battery_end_charging"),
            sessionBatteryStartDrainPercentPerHour = json.optNonNegativeDoubleOrNull(
                "drive_transfer_session_battery_start_drain_percent_per_hour"
            ),
            sessionBatteryLatestDrainPercentPerHour = json.optNonNegativeDoubleOrNull(
                "drive_transfer_session_battery_latest_drain_percent_per_hour"
            ),
            lastOperation = json.optCleanString("drive_transfer_last_operation"),
            lastDirection = json.optCleanString("drive_transfer_last_direction"),
            lastKind = json.optCleanString("drive_transfer_last_kind"),
            lastSuccess = json.optNullableBoolean("drive_transfer_last_success"),
            lastVerified = json.optNullableBoolean("drive_transfer_last_verified"),
            lastBytes = json.optNonNegativeLongOrNull("drive_transfer_last_bytes"),
            lastAtMs = json.optNonNegativeLongOrNull("drive_transfer_last_at_ms") ?: 0L
        )
    }
}

object DriveTransferAttributionEvent {
    fun toJson(
        snapshot: DriveTransferAttributionSnapshot,
        reason: String,
        atMs: Long = snapshot.sessionUpdatedAtMs.takeIf { it > 0L } ?: System.currentTimeMillis()
    ): JSONObject =
        JSONObject().apply {
            put("type", "drive_transfer_attribution")
            put("timestamp_ms", atMs)
            put("drive_transfer_attribution_reason", reason.ifBlank { "drive_operation" })
            DriveTransferAttributionFields.putInto(this, snapshot)
        }
}

class DriveTransferAttributionTracker {
    private var activeSession: MutableDriveTransferSession? = null
    private var latestSnapshot = DriveTransferAttributionSnapshot()

    @Synchronized
    fun beginSession(
        operation: String,
        reason: String?,
        nowMs: Long,
        batterySample: DriveTransferBatterySample
    ): DriveTransferAttributionSnapshot {
        val cleanOperation = operation.ifBlank { "drive_operation" }
        activeSession = MutableDriveTransferSession(
            sessionId = "${cleanOperation}:${nowMs}",
            operation = cleanOperation,
            reason = reason?.takeIf { it.isNotBlank() },
            startedAtMs = nowMs,
            updatedAtMs = nowMs,
            startBattery = batterySample,
            latestBattery = batterySample
        )
        latestSnapshot = activeSession!!.toSnapshot(active = true, finishedAtMs = 0L)
        return latestSnapshot
    }

    @Synchronized
    fun recordEvidence(
        evidence: DriveManifestEvidenceRecord,
        nowMs: Long,
        batterySample: DriveTransferBatterySample,
        reason: String? = null
    ): DriveTransferAttributionSnapshot? {
        val observation = DriveTransferObservation.from(evidence) ?: return null
        val session = activeSession
            ?.takeIf { it.operation == observation.operation }
            ?: MutableDriveTransferSession(
                sessionId = "${observation.operation}:${nowMs}",
                operation = observation.operation,
                reason = reason?.takeIf { it.isNotBlank() },
                startedAtMs = minOf(observation.atMs.takeIf { it > 0L } ?: nowMs, nowMs),
                updatedAtMs = nowMs,
                startBattery = batterySample,
                latestBattery = batterySample
            ).also { activeSession = it }

        session.record(observation, nowMs, batterySample)
        latestSnapshot = session.toSnapshot(active = true, finishedAtMs = 0L)
        return latestSnapshot
    }

    @Synchronized
    fun finishSession(
        nowMs: Long,
        batterySample: DriveTransferBatterySample
    ): DriveTransferAttributionSnapshot {
        val session = activeSession
        if (session == null) return latestSnapshot
        session.latestBattery = batterySample
        session.updatedAtMs = max(session.updatedAtMs, nowMs)
        activeSession = null
        latestSnapshot = session.toSnapshot(active = false, finishedAtMs = nowMs)
        return latestSnapshot
    }

    @Synchronized
    fun snapshot(): DriveTransferAttributionSnapshot = latestSnapshot
}

private data class MutableDriveTransferSession(
    val sessionId: String,
    val operation: String,
    val reason: String?,
    val startedAtMs: Long,
    var updatedAtMs: Long,
    val startBattery: DriveTransferBatterySample,
    var latestBattery: DriveTransferBatterySample,
    var fileCount: Int = 0,
    var successCount: Int = 0,
    var failureCount: Int = 0,
    var verifiedCount: Int = 0,
    var bytes: Long = 0L,
    var uploadedBytes: Long = 0L,
    var downloadedBytes: Long = 0L,
    var succeededBytes: Long = 0L,
    var failedBytes: Long = 0L,
    var lastObservation: DriveTransferObservation? = null
) {
    fun record(
        observation: DriveTransferObservation,
        nowMs: Long,
        batterySample: DriveTransferBatterySample
    ) {
        fileCount += 1
        if (observation.success) successCount += 1 else failureCount += 1
        if (observation.verified) verifiedCount += 1
        bytes += observation.bytes
        if (observation.direction == "upload") {
            uploadedBytes += observation.bytes
        } else if (observation.direction == "download") {
            downloadedBytes += observation.bytes
        }
        if (observation.success) {
            succeededBytes += observation.bytes
        } else {
            failedBytes += observation.bytes
        }
        lastObservation = observation
        latestBattery = batterySample
        updatedAtMs = maxOf(updatedAtMs, observation.atMs.takeIf { it > 0L } ?: nowMs, nowMs)
    }

    fun toSnapshot(active: Boolean, finishedAtMs: Long): DriveTransferAttributionSnapshot {
        val endMs = if (finishedAtMs > 0L) finishedAtMs else updatedAtMs
        val durationMs = max(0L, endMs - startedAtMs)
        val averageBytesPerSecond = if (durationMs > 0L) {
            bytes * 1000.0 / durationMs
        } else {
            null
        }
        val startLevel = startBattery.level?.takeIf { it in 0..100 }
        val endLevel = latestBattery.level?.takeIf { it in 0..100 }
        val batteryDelta = if (
            startLevel != null &&
            endLevel != null &&
            startBattery.charging != true &&
            latestBattery.charging != true
        ) {
            max(0, startLevel - endLevel)
        } else {
            null
        }
        val transferDrainRate = if (batteryDelta != null && durationMs > 0L) {
            (batteryDelta * 3_600_000.0 / durationMs).roundTo(3)
        } else {
            null
        }
        val last = lastObservation
        return DriveTransferAttributionSnapshot(
            sessionId = sessionId,
            sessionOperation = operation,
            sessionReason = reason,
            sessionActive = active,
            sessionStartedAtMs = startedAtMs,
            sessionUpdatedAtMs = updatedAtMs,
            sessionFinishedAtMs = finishedAtMs,
            sessionDurationMs = durationMs,
            sessionFileCount = fileCount,
            sessionSuccessCount = successCount,
            sessionFailureCount = failureCount,
            sessionVerifiedCount = verifiedCount,
            sessionBytes = bytes,
            sessionUploadedBytes = uploadedBytes,
            sessionDownloadedBytes = downloadedBytes,
            sessionSucceededBytes = succeededBytes,
            sessionFailedBytes = failedBytes,
            sessionAverageBytesPerSecond = averageBytesPerSecond?.roundTo(3),
            sessionBatteryStartLevel = startLevel,
            sessionBatteryEndLevel = endLevel,
            sessionBatteryDeltaPercent = batteryDelta,
            sessionBatteryDrainPercentPerHour = transferDrainRate,
            sessionBatteryStartCharging = startBattery.charging,
            sessionBatteryEndCharging = latestBattery.charging,
            sessionBatteryStartDrainPercentPerHour = startBattery.drainPercentPerHour?.takeIf { it.isFinite() },
            sessionBatteryLatestDrainPercentPerHour = latestBattery.drainPercentPerHour?.takeIf { it.isFinite() },
            lastOperation = last?.operation,
            lastDirection = last?.direction,
            lastKind = last?.kind,
            lastSuccess = last?.success,
            lastVerified = last?.verified,
            lastBytes = last?.bytes,
            lastAtMs = last?.atMs ?: 0L
        )
    }
}

private data class DriveTransferObservation(
    val operation: String,
    val direction: String,
    val kind: String,
    val success: Boolean,
    val verified: Boolean,
    val bytes: Long,
    val atMs: Long
) {
    companion object {
        fun from(evidence: DriveManifestEvidenceRecord): DriveTransferObservation? =
            when (evidence) {
                is DriveManifestUploadEvidence -> DriveTransferObservation(
                    operation = evidence.operation.ifBlank { "drive_upload" },
                    direction = "upload",
                    kind = evidence.local.kind.name,
                    success = evidence.success,
                    verified = evidence.verified,
                    bytes = evidence.local.sizeBytes.coerceAtLeast(0L),
                    atMs = evidence.atMs
                )
                is DriveManifestDownloadEvidence -> DriveTransferObservation(
                    operation = evidence.operation.ifBlank { "drive_download" },
                    direction = "download",
                    kind = evidence.kind.name,
                    success = evidence.success,
                    verified = evidence.verified,
                    bytes = (evidence.localSizeBytes ?: evidence.remoteSizeBytes ?: 0L).coerceAtLeast(0L),
                    atMs = evidence.atMs
                )
                else -> null
            }
    }
}

private fun Double.roundTo(decimals: Int): Double {
    if (!isFinite()) return this
    val factor = Math.pow(10.0, decimals.toDouble())
    return (this * factor).roundToLong() / factor
}

private fun JSONObject.optCleanString(key: String): String? =
    if (has(key) && !isNull(key)) optString(key).trim().takeIf { it.isNotEmpty() } else null

private fun JSONObject.optIntOrNull(key: String): Int? =
    if (has(key) && !isNull(key)) optInt(key) else null

private fun JSONObject.optNullableBoolean(key: String): Boolean? =
    if (has(key) && !isNull(key)) optBoolean(key) else null
