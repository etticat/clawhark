package ai.etti.clawhark

import java.util.Locale

data class HeartRatePresentationState(
    val label: String,
    val title: String,
    val contentDescription: String,
    val freshBpm: Double?,
    val visibleText: String = label,
    val state: String = "unknown",
    val reason: String? = null
)

object HeartRatePresentation {
    fun select(status: ClawHarkStatus, nowMs: Long): HeartRatePresentationState {
        return select(
            heartRateAvailable = status.heartRateAvailable,
            passiveHeartRateAvailable = status.passiveHeartRateAvailable,
            heartRateBpm = status.heartRateBpm,
            heartRateAtMs = status.heartRateAtMs,
            heartRateSource = status.heartRateSource,
            heartRateSampleQuality = status.heartRateSampleQuality,
            heartRateAvailabilitySource = status.heartRateAvailabilitySource,
            heartRateAvailabilityReason = status.heartRateAvailabilityReason,
            heartRateAvailabilityAtMs = status.heartRateAvailabilityAtMs,
            passiveHeartRateAvailabilitySource = status.passiveHeartRateAvailabilitySource,
            passiveHeartRateAvailabilityReason = status.passiveHeartRateAvailabilityReason,
            passiveHeartRateAvailabilityAtMs = status.passiveHeartRateAvailabilityAtMs,
            heartRateRejectedBpm = status.heartRateRejectedBpm,
            heartRateRejectedReason = status.heartRateRejectedReason,
            heartRateRejectedAtMs = status.heartRateRejectedAtMs,
            nowMs = nowMs
        )
    }

    fun select(latest: HealthMetricsLatest, nowMs: Long): HeartRatePresentationState {
        return select(
            heartRateAvailable = latest.heartRateAvailable,
            passiveHeartRateAvailable = latest.passiveHeartRateAvailable,
            heartRateBpm = latest.heartRateBpm,
            heartRateAtMs = latest.heartRateAtMs,
            heartRateSource = latest.heartRateSource,
            heartRateSampleQuality = latest.heartRateSampleQuality,
            heartRateAvailabilitySource = latest.heartRateAvailabilitySource,
            heartRateAvailabilityReason = latest.heartRateAvailabilityReason,
            heartRateAvailabilityAtMs = latest.heartRateAvailabilityAtMs,
            passiveHeartRateAvailabilitySource = latest.passiveHeartRateAvailabilitySource,
            passiveHeartRateAvailabilityReason = latest.passiveHeartRateAvailabilityReason,
            passiveHeartRateAvailabilityAtMs = latest.passiveHeartRateAvailabilityAtMs,
            heartRateRejectedBpm = latest.heartRateRejectedBpm,
            heartRateRejectedReason = latest.heartRateRejectedReason,
            heartRateRejectedAtMs = latest.heartRateRejectedAtMs,
            nowMs = nowMs
        )
    }

    private fun select(
        heartRateAvailable: Boolean,
        passiveHeartRateAvailable: Boolean,
        heartRateBpm: Double?,
        heartRateAtMs: Long,
        heartRateSource: String?,
        heartRateSampleQuality: String?,
        heartRateAvailabilitySource: String?,
        heartRateAvailabilityReason: String?,
        heartRateAvailabilityAtMs: Long,
        passiveHeartRateAvailabilitySource: String?,
        passiveHeartRateAvailabilityReason: String?,
        passiveHeartRateAvailabilityAtMs: Long,
        heartRateRejectedBpm: Double?,
        heartRateRejectedReason: String?,
        heartRateRejectedAtMs: Long,
        nowMs: Long
    ): HeartRatePresentationState {
        val hasHeartRateProvenance = hasHeartRateEvidenceProvenance(heartRateAvailable, heartRateSource)
        val sampleQualityAllowsAccepted = sampleQualityAllowsAcceptedCurrentSample(heartRateSampleQuality)
        val rawHeartRate = heartRateBpm?.takeIf { hasHeartRateProvenance && sampleQualityAllowsAccepted }
        val acceptedHeartRate = acceptedHeartRateBpmOrNull(rawHeartRate)
        val timestampFresh = HealthSignalFreshness.isHeartRateFresh(heartRateAtMs, nowMs)
        val freshHeartRate = acceptedHeartRate?.takeIf { timestampFresh }
        val freshHeartRateSourceMissing = freshHeartRate != null && heartRateSource.isNullOrBlank()
        val sampleQualityRejected = heartRateBpm != null &&
            hasHeartRateProvenance &&
            !sampleQualityAllowsAccepted &&
            timestampFresh
        val sampleQualityRejectedReason = heartRateSampleQuality
            ?.takeIf { sampleQualityRejected }
        val label = freshHeartRate?.let { "HR ${heartRateDisplayBpm(it)}" } ?: WAITING_LABEL
        val availabilityDiagnostic = HeartRateAvailabilityCopy.freshDiagnostic(
            heartRateAvailable = heartRateAvailable,
            passiveHeartRateAvailable = passiveHeartRateAvailable,
            source = heartRateAvailabilitySource,
            reason = heartRateAvailabilityReason,
            atMs = heartRateAvailabilityAtMs,
            passiveSource = passiveHeartRateAvailabilitySource,
            passiveReason = passiveHeartRateAvailabilityReason,
            passiveAtMs = passiveHeartRateAvailabilityAtMs,
            nowMs = nowMs
        )
        val availabilityTitle = HeartRateAvailabilityCopy.complicationTitle(availabilityDiagnostic)
        val freshRejected = isFreshRejected(
            heartRateRejectedBpm,
            heartRateRejectedReason,
            heartRateRejectedAtMs,
            nowMs
        )
        val title = when {
            freshHeartRateSourceMissing -> "HR source missing"
            freshHeartRate != null -> sourceTitle(heartRateSource)
            heartRateBpm != null && hasHeartRateProvenance && heartRateAtMs > nowMs -> "HR timestamp"
            freshRejected -> HeartRateRejectionCopy.complicationTitle(heartRateRejectedReason)
            sampleQualityRejected -> HeartRateRejectionCopy.complicationTitle(sampleQualityRejectedReason)
            rawHeartRate != null && !timestampFresh && heartRateAtMs > 0L -> "HR stale"
            rawHeartRate != null && acceptedHeartRate == null && timestampFresh -> "HR invalid"
            availabilityTitle != null -> availabilityTitle
            heartRateAvailable -> "HR waiting"
            passiveHeartRateAvailable -> "Passive HR"
            else -> "HR unavailable"
        }
        val visibleText = freshHeartRate?.let { label } ?: visibleDiagnosticText(title)
        val classification = presentationClassification(
            freshHeartRate = freshHeartRate,
            freshRejected = freshRejected,
            rejectedReason = heartRateRejectedReason,
            rejectedBpm = heartRateRejectedBpm,
            sampleQualityRejected = sampleQualityRejected,
            sampleQualityRejectedReason = sampleQualityRejectedReason,
            rawHeartRate = rawHeartRate,
            rawHeartRatePresent = heartRateBpm != null && hasHeartRateProvenance,
            acceptedHeartRate = acceptedHeartRate,
            timestampFresh = timestampFresh,
            heartRateAtMs = heartRateAtMs,
            nowMs = nowMs,
            availabilityDiagnostic = availabilityDiagnostic,
            heartRateAvailable = heartRateAvailable,
            passiveHeartRateAvailable = passiveHeartRateAvailable
        )
        return HeartRatePresentationState(
            label = label,
            title = title,
            contentDescription = "$label $title".trim(),
            freshBpm = freshHeartRate,
            visibleText = visibleText,
            state = classification.state,
            reason = classification.reason
        )
    }

    private fun isFreshRejected(rejectedBpm: Double?, reason: String?, atMs: Long, nowMs: Long): Boolean {
        val hasRejectedDiagnostic = reason != null || rejectedBpm?.isFinite() == true
        return hasRejectedDiagnostic && HealthSignalFreshness.isHeartRateFresh(atMs, nowMs)
    }

    private fun sourceTitle(source: String?): String {
        return when (source) {
            "health_services_measure" -> "Measure HR"
            "health_services_passive" -> "Passive HR"
            "sensor_type_heart_beat" -> "Beat HR"
            "sensor_type_heart_rate" -> "Sensor HR"
            else -> source?.take(18) ?: "Health Services"
        }
    }

    private fun visibleDiagnosticText(title: String): String {
        return title.takeUnless { it in GENERIC_WAITING_TITLES } ?: WAITING_LABEL
    }

    private fun presentationClassification(
        freshHeartRate: Double?,
        freshRejected: Boolean,
        rejectedReason: String?,
        rejectedBpm: Double?,
        sampleQualityRejected: Boolean,
        sampleQualityRejectedReason: String?,
        rawHeartRate: Double?,
        rawHeartRatePresent: Boolean,
        acceptedHeartRate: Double?,
        timestampFresh: Boolean,
        heartRateAtMs: Long,
        nowMs: Long,
        availabilityDiagnostic: HeartRateAvailabilityDiagnostic?,
        heartRateAvailable: Boolean,
        passiveHeartRateAvailable: Boolean
    ): PresentationClassification {
        return when {
            freshHeartRate != null -> PresentationClassification("accepted")
            rawHeartRatePresent && heartRateAtMs > nowMs -> PresentationClassification("timestamp", "future_timestamp")
            freshRejected -> PresentationClassification(
                state = "rejected",
                reason = rejectedReason.presentationReasonToken() ?: rejectedBpm
                    ?.takeIf { it.isFinite() }
                    ?.let { "rejected_sample" }
                    ?: "rejected"
            )
            sampleQualityRejected -> PresentationClassification(
                state = "rejected",
                reason = sampleQualityRejectedReason.presentationReasonToken() ?: "rejected_sample_quality"
            )
            rawHeartRate != null && !timestampFresh && heartRateAtMs > 0L -> PresentationClassification("stale", "stale_sample")
            rawHeartRate != null && acceptedHeartRate == null && timestampFresh ->
                PresentationClassification("invalid", "invalid_value")
            availabilityDiagnostic != null -> PresentationClassification(
                state = availabilityDiagnostic.presentationState(),
                reason = availabilityDiagnostic.presentationReason()
            )
            heartRateAvailable -> PresentationClassification("waiting", "waiting_for_sample")
            passiveHeartRateAvailable -> PresentationClassification("waiting", "passive_heart_rate_available")
            else -> PresentationClassification("unavailable", "no_hr_path")
        }
    }

    private fun HeartRateAvailabilityDiagnostic.presentationState(): String {
        return when (kind) {
            HeartRateAvailabilityKind.RawSensorWaiting -> "waiting"
            HeartRateAvailabilityKind.TurnedOff,
            HeartRateAvailabilityKind.Permission,
            HeartRateAvailabilityKind.OffWrist,
            HeartRateAvailabilityKind.RawSensorUnavailable,
            HeartRateAvailabilityKind.RawSensorFailed,
            HeartRateAvailabilityKind.Unavailable -> "unavailable"
        }
    }

    private fun HeartRateAvailabilityDiagnostic.presentationReason(): String {
        return reason.presentationReasonToken() ?: when (kind) {
            HeartRateAvailabilityKind.TurnedOff -> RecorderBatteryLifePolicy.USER_HEALTH_MONITORING_OFF_REASON
            HeartRateAvailabilityKind.Permission -> "permission"
            HeartRateAvailabilityKind.OffWrist -> "off_wrist"
            HeartRateAvailabilityKind.RawSensorWaiting -> "waiting_for_heart_rate_samples"
            HeartRateAvailabilityKind.RawSensorUnavailable -> "sensor_unavailable"
            HeartRateAvailabilityKind.RawSensorFailed -> "registration_failed"
            HeartRateAvailabilityKind.Unavailable -> "unavailable"
        }
    }

    private fun String?.presentationReasonToken(): String? {
        val token = this
            ?.trim()
            ?.lowercase(Locale.US)
            ?.replace(Regex("[^a-z0-9]+"), "_")
            ?.trim('_')
            ?: return null
        return token.takeIf { it.isNotEmpty() && stressEvidenceTokenOrNull(it) != null }
    }

    private data class PresentationClassification(
        val state: String,
        val reason: String? = null
    )

    private const val WAITING_LABEL = "HR --"
    private val GENERIC_WAITING_TITLES = setOf("HR waiting", "Passive HR", "HR unavailable")
}
