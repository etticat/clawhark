package ai.etti.clawhark

import java.util.Locale

internal object HeartRateRejectionCopy {
    fun complicationTitle(reason: String?): String {
        return when (reason) {
            "no_sensor_contact" -> "No contact"
            "low_accuracy", "unreliable_accuracy" -> "HR low accuracy"
            "abrupt_non_exercise_step", "abrupt_movement_step", "out_of_order_timestamp" -> "HR artifact"
            "future_timestamp", "missing_timestamp" -> "HR timestamp"
            "non_finite_value", "outside_plausible_range" -> "HR invalid"
            else -> "HR rejected"
        }
    }

    fun watchFaceLine(reason: String?): String {
        return when (reason) {
            "no_sensor_contact" -> "HR no contact"
            "low_accuracy", "unreliable_accuracy" -> "HR low accuracy"
            "abrupt_non_exercise_step", "abrupt_movement_step" -> "HR jump rejected"
            "out_of_order_timestamp" -> "HR old sample"
            "future_timestamp", "missing_timestamp" -> "HR timestamp"
            "non_finite_value", "outside_plausible_range" -> "HR invalid"
            else -> "HR rejected"
        }
    }

    fun freshWatchFaceLine(reason: String?, atMs: Long, nowMs: Long): String? {
        return reason
            ?.takeIf { HealthSignalFreshness.isHeartRateFresh(atMs, nowMs) }
            ?.let(::watchFaceLine)
    }

    fun freshWatchFaceLine(reason: String?, rejectedBpm: Double?, atMs: Long, nowMs: Long): String? {
        val hasRejectedDiagnostic = reason != null || rejectedBpm?.isFinite() == true
        if (!hasRejectedDiagnostic || !HealthSignalFreshness.isHeartRateFresh(atMs, nowMs)) return null
        return watchFaceLine(reason)
    }

    fun futureTimestampWatchFaceLine(
        heartRateAvailable: Boolean,
        heartRateBpm: Double?,
        heartRateAtMs: Long,
        heartRateSource: String?,
        nowMs: Long
    ): String? {
        if (!hasHeartRateEvidenceProvenance(heartRateAvailable, heartRateSource)) return null
        return heartRateBpm
            ?.takeIf { heartRateAtMs > nowMs }
            ?.let { watchFaceLine("future_timestamp") }
    }

    fun staleOrInvalidWatchFaceLine(
        heartRateAvailable: Boolean,
        heartRateBpm: Double?,
        heartRateAtMs: Long,
        heartRateSource: String?,
        nowMs: Long
    ): String? {
        if (!hasHeartRateEvidenceProvenance(heartRateAvailable, heartRateSource)) return null
        val rawHeartRate = heartRateBpm ?: return null
        val timestampFresh = HealthSignalFreshness.isHeartRateFresh(heartRateAtMs, nowMs)
        return when {
            heartRateAtMs in 1L..nowMs && !timestampFresh -> "HR stale"
            acceptedHeartRateBpmOrNull(rawHeartRate) == null && timestampFresh -> watchFaceLine("outside_plausible_range")
            else -> null
        }
    }
}

internal object HeartRateAvailabilityCopy {
    fun freshDiagnostic(
        heartRateAvailable: Boolean,
        passiveHeartRateAvailable: Boolean,
        source: String?,
        reason: String?,
        atMs: Long,
        passiveSource: String?,
        passiveReason: String?,
        passiveAtMs: Long,
        nowMs: Long
    ): HeartRateAvailabilityDiagnostic? {
        return bestDiagnostic(
            heartRateAvailable = heartRateAvailable,
            passiveHeartRateAvailable = passiveHeartRateAvailable,
            source = source,
            reason = reason,
            atMs = atMs,
            passiveSource = passiveSource,
            passiveReason = passiveReason,
            passiveAtMs = passiveAtMs
        ) { diagnostic -> diagnostic.isFresh(nowMs) }
    }

    fun complicationTitle(
        heartRateAvailable: Boolean,
        passiveHeartRateAvailable: Boolean,
        source: String?,
        reason: String?
    ): String? {
        return complicationTitle(
            heartRateAvailable = heartRateAvailable,
            passiveHeartRateAvailable = passiveHeartRateAvailable,
            source = source,
            reason = reason,
            passiveSource = null,
            passiveReason = null
        )
    }

    fun complicationTitle(
        heartRateAvailable: Boolean,
        passiveHeartRateAvailable: Boolean,
        source: String?,
        reason: String?,
        passiveSource: String?,
        passiveReason: String?
    ): String? {
        return complicationTitle(bestDiagnostic(
            heartRateAvailable = heartRateAvailable,
            passiveHeartRateAvailable = passiveHeartRateAvailable,
            source = source,
            reason = reason,
            passiveSource = passiveSource,
            passiveReason = passiveReason
        ))
    }

    fun complicationTitle(
        heartRateAvailable: Boolean,
        passiveHeartRateAvailable: Boolean,
        source: String?,
        reason: String?,
        atMs: Long,
        passiveSource: String?,
        passiveReason: String?,
        passiveAtMs: Long,
        nowMs: Long
    ): String? {
        return complicationTitle(bestDiagnostic(
            heartRateAvailable = heartRateAvailable,
            passiveHeartRateAvailable = passiveHeartRateAvailable,
            source = source,
            reason = reason,
            atMs = atMs,
            passiveSource = passiveSource,
            passiveReason = passiveReason,
            passiveAtMs = passiveAtMs
        ) { diagnostic -> diagnostic.isFresh(nowMs) })
    }

    fun watchFaceLine(
        heartRateAvailable: Boolean,
        passiveHeartRateAvailable: Boolean,
        source: String?,
        reason: String?
    ): String? {
        return watchFaceLine(
            heartRateAvailable = heartRateAvailable,
            passiveHeartRateAvailable = passiveHeartRateAvailable,
            source = source,
            reason = reason,
            passiveSource = null,
            passiveReason = null
        )
    }

    fun watchFaceLine(
        heartRateAvailable: Boolean,
        passiveHeartRateAvailable: Boolean,
        source: String?,
        reason: String?,
        passiveSource: String?,
        passiveReason: String?
    ): String? {
        return watchFaceLine(bestDiagnostic(
            heartRateAvailable = heartRateAvailable,
            passiveHeartRateAvailable = passiveHeartRateAvailable,
            source = source,
            reason = reason,
            passiveSource = passiveSource,
            passiveReason = passiveReason
        ))
    }

    fun watchFaceLine(
        heartRateAvailable: Boolean,
        passiveHeartRateAvailable: Boolean,
        source: String?,
        reason: String?,
        atMs: Long,
        passiveSource: String?,
        passiveReason: String?,
        passiveAtMs: Long,
        nowMs: Long
    ): String? {
        return watchFaceLine(bestDiagnostic(
            heartRateAvailable = heartRateAvailable,
            passiveHeartRateAvailable = passiveHeartRateAvailable,
            source = source,
            reason = reason,
            atMs = atMs,
            passiveSource = passiveSource,
            passiveReason = passiveReason,
            passiveAtMs = passiveAtMs
        ) { diagnostic -> diagnostic.isFresh(nowMs) })
    }

    private fun bestDiagnostic(
        heartRateAvailable: Boolean,
        passiveHeartRateAvailable: Boolean,
        source: String?,
        reason: String?,
        atMs: Long = 0L,
        passiveSource: String?,
        passiveReason: String?,
        passiveAtMs: Long = 0L,
        isFresh: ((HeartRateAvailabilityDiagnostic) -> Boolean)? = null
    ): HeartRateAvailabilityDiagnostic? {
        val diagnostics = listOfNotNull(
            availabilityDiagnostic(source, reason, atMs, isFresh),
            availabilityDiagnostic(passiveSource, passiveReason, passiveAtMs, isFresh)
        )
        val visibleDiagnostics = if (heartRateAvailable || passiveHeartRateAvailable) {
            diagnostics.filter { it.kind.visibleWhileAnotherSourceIsAvailable }
        } else {
            diagnostics
        }
        return visibleDiagnostics.maxWithOrNull(
            compareBy<HeartRateAvailabilityDiagnostic> { it.kind.priority }
                .thenBy { it.atMs }
        )
    }

    fun complicationTitle(diagnostic: HeartRateAvailabilityDiagnostic?): String? {
        return when (diagnostic?.kind) {
            HeartRateAvailabilityKind.TurnedOff -> "HR off"
            HeartRateAvailabilityKind.Permission -> "HR permission"
            HeartRateAvailabilityKind.OffWrist -> "Off wrist"
            HeartRateAvailabilityKind.RawSensorWaiting -> "Sensor HR wait"
            HeartRateAvailabilityKind.RawSensorUnavailable -> "Sensor HR off"
            HeartRateAvailabilityKind.RawSensorFailed -> "Sensor HR fail"
            HeartRateAvailabilityKind.Unavailable -> "HR unavailable"
            null -> null
        }
    }

    private fun watchFaceLine(diagnostic: HeartRateAvailabilityDiagnostic?): String? {
        return when (diagnostic?.kind) {
            HeartRateAvailabilityKind.TurnedOff -> "HR off in Settings"
            HeartRateAvailabilityKind.Permission -> "HR permission off"
            HeartRateAvailabilityKind.OffWrist -> "HR off wrist"
            HeartRateAvailabilityKind.RawSensorWaiting -> "Sensor HR waiting"
            HeartRateAvailabilityKind.RawSensorUnavailable -> "Sensor HR unavailable"
            HeartRateAvailabilityKind.RawSensorFailed -> "Sensor HR failed"
            HeartRateAvailabilityKind.Unavailable -> "HR unavailable"
            null -> null
        }
    }

    private fun availabilityDiagnostic(
        source: String?,
        reason: String?,
        atMs: Long,
        isFresh: ((HeartRateAvailabilityDiagnostic) -> Boolean)?
    ): HeartRateAvailabilityDiagnostic? {
        return availabilityKind(source, reason)?.let { kind ->
            HeartRateAvailabilityDiagnostic(
                source = source,
                reason = reason,
                atMs = atMs,
                kind = kind
            ).takeIf { isFresh == null || isFresh(it) }
        }
    }

    private fun HeartRateAvailabilityDiagnostic.isFresh(nowMs: Long): Boolean {
        return when (kind) {
            // A Settings choice does not go stale; it holds until the user turns HR back on.
            HeartRateAvailabilityKind.TurnedOff -> true
            HeartRateAvailabilityKind.RawSensorWaiting ->
                HealthSignalFreshness.isHeartRateFresh(atMs, nowMs)
            HeartRateAvailabilityKind.Permission,
            HeartRateAvailabilityKind.OffWrist,
            HeartRateAvailabilityKind.RawSensorUnavailable,
            HeartRateAvailabilityKind.RawSensorFailed,
            HeartRateAvailabilityKind.Unavailable ->
                HealthSignalFreshness.isHeartRateAvailabilityFresh(atMs, nowMs)
        }
    }

    private fun availabilityKind(source: String?, reason: String?): HeartRateAvailabilityKind? {
        val normalizedSource = source.orEmpty().lowercase(Locale.US)
        val normalizedReason = reason.orEmpty()
            .lowercase(Locale.US)
            .replace(Regex("[_-]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return when {
            normalizedReason == RecorderBatteryLifePolicy.USER_HEALTH_MONITORING_OFF_REASON.replace('_', ' ') ->
                HeartRateAvailabilityKind.TurnedOff
            normalizedSource == "permission" ||
                "permission" in normalizedReason ||
                "body_sensors" in normalizedReason ||
                "body sensors" in normalizedReason ||
                "read_heart_rate" in normalizedReason ||
                "read heart rate" in normalizedReason -> HeartRateAvailabilityKind.Permission
            "off_body" in normalizedReason ||
                "off body" in normalizedReason ||
                "unavailable_device_off_body" in normalizedReason -> HeartRateAvailabilityKind.OffWrist
            normalizedReason == "sample accepted" -> null
            normalizedSource == "sensor_type_heart_rate" &&
                ("waiting for heart-rate samples" in normalizedReason ||
                    "waiting for heart rate samples" in normalizedReason) -> HeartRateAvailabilityKind.RawSensorWaiting
            normalizedSource == "sensor_type_heart_rate" &&
                "sensor unavailable" in normalizedReason -> HeartRateAvailabilityKind.RawSensorUnavailable
            normalizedSource == "sensor_type_heart_rate" &&
                "registration failed" in normalizedReason -> HeartRateAvailabilityKind.RawSensorFailed
            normalizedReason.isNotBlank() -> HeartRateAvailabilityKind.Unavailable
            else -> null
        }
    }
}

internal data class HeartRateAvailabilityDiagnostic(
    val source: String?,
    val reason: String?,
    val atMs: Long,
    val kind: HeartRateAvailabilityKind
)

internal enum class HeartRateAvailabilityKind {
    TurnedOff,
    Permission,
    OffWrist,
    RawSensorWaiting,
    RawSensorUnavailable,
    RawSensorFailed,
    Unavailable;

    val priority: Int
        get() = when (this) {
            TurnedOff -> 70
            Permission -> 60
            OffWrist -> 50
            RawSensorFailed -> 40
            RawSensorWaiting,
            RawSensorUnavailable -> 30
            Unavailable -> 10
        }

    val visibleWhileAnotherSourceIsAvailable: Boolean
        get() = when (this) {
            Permission,
            OffWrist -> true
            TurnedOff,
            RawSensorWaiting,
            RawSensorUnavailable,
            RawSensorFailed,
            Unavailable -> false
        }
}
