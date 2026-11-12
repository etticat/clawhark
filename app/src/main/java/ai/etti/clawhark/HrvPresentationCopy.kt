package ai.etti.clawhark

import java.util.Locale
import kotlin.math.roundToInt

internal data class HrvPresentationState(
    val line: String,
    val freshRmssdMs: Double?,
    val state: String,
    val reason: String? = null
)

internal object HrvPresentationCopy {
    fun select(status: ClawHarkStatus, nowMs: Long): HrvPresentationState {
        return select(
            hrvAvailable = status.hrvAvailable,
            hrvRmssdMs = status.hrvRmssdMs,
            hrvAtMs = status.hrvAtMs,
            hrvSampleQuality = status.hrvSampleQuality,
            hrvSource = status.hrvSource,
            hrvQuality = status.hrvQuality,
            hrvBaselineRmssdMs = status.hrvBaselineRmssdMs,
            hrvAvailabilityAtMs = status.hrvAvailabilityAtMs,
            hrvAvailabilityReason = status.hrvAvailabilityReason,
            rawHeartBeatSensorAvailable = status.rawHeartBeatSensorAvailable,
            rejectedLine = rejectedLine(status, nowMs),
            rejectedReason = status.hrvRmssdRejectedReason,
            nowMs = nowMs
        )
    }

    fun select(latest: HealthMetricsLatest, nowMs: Long): HrvPresentationState {
        return select(
            hrvAvailable = latest.hrvAvailable,
            hrvRmssdMs = latest.hrvRmssdMs,
            hrvAtMs = latest.hrvAtMs,
            hrvSampleQuality = latest.hrvSampleQuality,
            hrvSource = latest.hrvSource,
            hrvQuality = latest.hrvQuality,
            hrvBaselineRmssdMs = latest.hrvBaselineRmssdMs,
            hrvAvailabilityAtMs = latest.hrvAvailabilityAtMs,
            hrvAvailabilityReason = latest.hrvAvailabilityReason,
            rawHeartBeatSensorAvailable = latest.rawHeartBeatSensorAvailable,
            rejectedLine = rejectedLine(latest, nowMs),
            rejectedReason = latest.hrvRmssdRejectedReason,
            nowMs = nowMs
        )
    }

    fun currentQualityLine(
        hrvAvailable: Boolean,
        hrvRmssdMs: Double?,
        hrvAtMs: Long,
        hrvSource: String?,
        hrvQuality: Double?,
        nowMs: Long
    ): String? = currentQualityChoice(
        hrvAvailable = hrvAvailable,
        hrvRmssdMs = hrvRmssdMs,
        hrvAtMs = hrvAtMs,
        hrvSource = hrvSource,
        hrvQuality = hrvQuality,
        nowMs = nowMs
    )?.line

    private fun currentQualityChoice(
        hrvAvailable: Boolean,
        hrvRmssdMs: Double?,
        hrvAtMs: Long,
        hrvSource: String?,
        hrvQuality: Double?,
        nowMs: Long
    ): PresentationChoice? {
        hrvRmssdMs
            ?.takeIf { hasHrvEvidenceProvenance(hrvAvailable, hrvSource) }
            ?.let(::acceptedHrvRmssdMsOrNull)
            ?: return null
        if (!HealthSignalFreshness.isHrvFresh(hrvAtMs, nowMs)) return null
        if (HealthMetricsMath.isHrvSampleQualityDisplayable(hrvQuality)) return null
        return when (HealthMetricsMath.hrvSampleDisplayQualityRejectionReason(hrvQuality)) {
            "low_quality" -> {
                val quality = hrvQualityDiagnosticOrNull(hrvQuality)
                if (quality != null) {
                    PresentationChoice(
                        line = "HRV low quality q${(quality.coerceIn(0.0, 1.0) * 100.0).roundToInt()}%",
                        state = "rejected",
                        reason = "low_quality"
                    )
                } else {
                    PresentationChoice("HRV low quality", "rejected", "low_quality")
                }
            }
            "invalid_quality" -> PresentationChoice("HRV q invalid", "rejected", "invalid_quality")
            else -> PresentationChoice("HRV q missing", "rejected", "missing_quality")
        }
    }

    fun rejectedLine(status: ClawHarkStatus, nowMs: Long): String? {
        if (!isRejectedHrvFresh(status, nowMs)) return null
        return rejectedLine(
            reason = status.hrvRmssdRejectedReason,
            rejectedMs = status.hrvRmssdRejectedMs,
            rejectedQuality = status.hrvRmssdRejectedQuality,
            cleanRrCount = status.hrvRmssdRejectedCleanRrCount,
            rawRrCount = status.hrvRmssdRejectedRawRrCount,
            rrCount = status.hrvRmssdRejectedRrCount,
            lowConfidenceRrCount = status.hrvRmssdRejectedLowConfidenceRrCount,
            referenceHeartRateBpm = status.hrvRmssdRejectedReferenceHeartRateBpm,
            referenceHeartRateSource = status.hrvRmssdRejectedReferenceHeartRateSource
        )
    }

    fun rejectedLine(latest: HealthMetricsLatest, nowMs: Long): String? {
        if (!isRejectedHrvFresh(latest, nowMs)) return null
        return rejectedLine(
            reason = latest.hrvRmssdRejectedReason,
            rejectedMs = latest.hrvRmssdRejectedMs,
            rejectedQuality = latest.hrvRmssdRejectedQuality,
            cleanRrCount = latest.hrvRmssdRejectedCleanRrCount,
            rawRrCount = latest.hrvRmssdRejectedRawRrCount,
            rrCount = latest.hrvRmssdRejectedRrCount,
            lowConfidenceRrCount = latest.hrvRmssdRejectedLowConfidenceRrCount,
            referenceHeartRateBpm = latest.hrvRmssdRejectedReferenceHeartRateBpm,
            referenceHeartRateSource = latest.hrvRmssdRejectedReferenceHeartRateSource
        )
    }

    fun availabilityLine(hrvAvailable: Boolean, reason: String?): String? {
        return availabilityChoice(hrvAvailable, reason)?.line
    }

    fun freshAvailabilityLine(hrvAvailable: Boolean, reason: String?, atMs: Long, nowMs: Long): String? {
        if (!HealthSignalFreshness.isHrvAvailabilityFresh(reason, atMs, nowMs)) return null
        return availabilityLine(hrvAvailable, reason)
    }

    private fun availabilityChoice(hrvAvailable: Boolean, reason: String?): PresentationChoice? {
        val normalizedReason = reason
            ?.lowercase(Locale.US)
            ?.replace(Regex("[_-]+"), " ")
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            ?: return null
        val reasonToken = normalizedReason.presentationReasonToken()
        return when {
            normalizedReason == "waiting for beat events" ->
                PresentationChoice("HRV waiting beats", "waiting", "waiting_for_beat_events")
            normalizedReason == "sensor unavailable" ->
                PresentationChoice("HRV no raw beats", "unavailable", "sensor_unavailable")
            normalizedReason == "registration failed" ->
                PresentationChoice("HRV sensor failed", "unavailable", "registration_failed")
            "permission" in normalizedReason ||
                "body_sensors" in normalizedReason ||
                "body sensors" in normalizedReason ||
                "read_heart_rate" in normalizedReason ||
                "read heart rate" in normalizedReason ->
                PresentationChoice("HRV permission off", "unavailable", reasonToken ?: "permission")
            "off_body" in normalizedReason ||
                "off body" in normalizedReason ->
                PresentationChoice("HRV off wrist", "unavailable", reasonToken ?: "off_wrist")
            hrvAvailable && normalizedReason == "beat events observed" -> null
            !hrvAvailable -> PresentationChoice("HRV unavailable", "unavailable", reasonToken ?: "unavailable")
            else -> null
        }
    }

    private fun rejectedLine(
        reason: String?,
        rejectedMs: Double?,
        rejectedQuality: Double?,
        cleanRrCount: Int,
        rawRrCount: Int,
        rrCount: Int,
        lowConfidenceRrCount: Int,
        referenceHeartRateBpm: Double?,
        referenceHeartRateSource: String?
    ): String? {
        return when (reason?.lowercase(Locale.US)) {
            "missing_quality" -> "HRV q missing"
            "invalid_quality" -> "HRV q invalid"
            "low_quality" -> rejectedQualityLine(rejectedQuality) ?: "HRV low quality"
            "insufficient_clean_rr",
            "insufficient_window" -> rejectedBuildingLine(
                cleanRrCount = cleanRrCount,
                rawRrCount = rawRrCount,
                rrCount = rrCount,
                lowConfidenceRrCount = lowConfidenceRrCount
            ) ?: "HRV building"
            "excessive_low_confidence_rr",
            "excessive_rr_artifacts" -> rejectedNoisyLine(
                cleanRrCount = cleanRrCount,
                rawRrCount = rawRrCount
            ) ?: "HRV noisy"
            "current_low_confidence_rr" -> "HRV low confidence"
            "current_rr_artifact" -> "HRV artifact"
            "heartbeat_gap_reset",
            "sensor_gap_reset",
            "non_monotonic_timestamp",
            "non_monotonic_wall_time",
            "non_monotonic_heartbeat" -> "HRV reset"
            "hrv_heart_rate_mismatch" ->
                rejectedMismatchLine(referenceHeartRateBpm, referenceHeartRateSource) ?: "HRV mismatch"
            "missing_timestamp",
            "future_timestamp",
            "out_of_order_timestamp" -> "HRV timestamp"
            "non_finite_value",
            "outside_plausible_range" -> "HRV invalid"
            else -> rejectedDiagnosticFallback(
                rejectedMs = rejectedMs,
                rejectedQuality = rejectedQuality,
                cleanRrCount = cleanRrCount,
                rawRrCount = rawRrCount,
                rrCount = rrCount,
                lowConfidenceRrCount = lowConfidenceRrCount
            )
        }
    }

    private fun rejectedMismatchLine(referenceHeartRateBpm: Double?, referenceHeartRateSource: String?): String? {
        val referenceHr = acceptedHeartRateBpmOrNull(referenceHeartRateBpm) ?: return null
        val displayBpm = heartRateDisplayBpm(referenceHr)
        return when (referenceHeartRateSource?.trim()) {
            "sensor_type_heart_rate" -> "HRV vs Sensor HR $displayBpm"
            "sensor_type_heart_beat" -> "HRV vs Beat HR $displayBpm"
            else -> "HRV vs HR $displayBpm"
        }
    }

    private fun rejectedDiagnosticFallback(
        rejectedMs: Double?,
        rejectedQuality: Double?,
        cleanRrCount: Int,
        rawRrCount: Int,
        rrCount: Int,
        lowConfidenceRrCount: Int
    ): String? {
        rejectedQualityLine(rejectedQuality)
            ?.takeIf { !HealthMetricsMath.isHrvSampleQualityUsable(rejectedQuality) }
            ?.let { return it }
        rejectedBuildingLine(
            cleanRrCount = cleanRrCount,
            rawRrCount = rawRrCount,
            rrCount = rrCount,
            lowConfidenceRrCount = lowConfidenceRrCount
        )?.let { return it }
        rejectedQualityLine(rejectedQuality)?.let { return it }
        rejectedMs
            ?.takeIf { it.isFinite() }
            ?.let { return "HRV window rejected" }
        return null
    }

    private fun rejectedQualityLine(quality: Double?): String? {
        val normalizedQuality = hrvQualityDiagnosticOrNull(quality) ?: return null
        return "HRV low quality q${(normalizedQuality.coerceIn(0.0, 1.0) * 100.0).roundToInt()}%"
    }

    private fun rejectedBuildingLine(
        cleanRrCount: Int,
        rawRrCount: Int,
        rrCount: Int,
        lowConfidenceRrCount: Int
    ): String? {
        if (cleanRrCount > 0 || rawRrCount > 0) return "HRV building $cleanRrCount/$rawRrCount"
        if (rrCount > 0 || lowConfidenceRrCount > 0) return "HRV building"
        return null
    }

    private fun rejectedNoisyLine(cleanRrCount: Int, rawRrCount: Int): String? {
        if (cleanRrCount > 0 || rawRrCount > 0) return "HRV noisy $cleanRrCount/$rawRrCount"
        return null
    }

    private fun select(
        hrvAvailable: Boolean,
        hrvRmssdMs: Double?,
        hrvAtMs: Long,
        hrvSampleQuality: String?,
        hrvSource: String?,
        hrvQuality: Double?,
        hrvBaselineRmssdMs: Double?,
        hrvAvailabilityAtMs: Long,
        hrvAvailabilityReason: String?,
        rawHeartBeatSensorAvailable: Boolean?,
        rejectedLine: String?,
        rejectedReason: String?,
        nowMs: Long
    ): HrvPresentationState {
        val sampleQualityAllowsAccepted = sampleQualityAllowsAcceptedCurrentSample(hrvSampleQuality)
        val hrvHasEvidenceProvenance = hasHrvEvidenceProvenance(hrvAvailable, hrvSource)
        val sourceMissing = hasSourceMissingHrvSample(
            hrvAvailable = hrvAvailable,
            hrvSource = hrvSource,
            hrvRmssdMs = hrvRmssdMs,
            hrvAtMs = hrvAtMs
        )
        val acceptedHrv = hrvRmssdMs
            ?.takeIf { hrvHasEvidenceProvenance && sampleQualityAllowsAccepted }
            ?.let(::acceptedHrvRmssdMsOrNull)
        val timestampFresh = hrvHasEvidenceProvenance &&
            hrvRmssdMs != null &&
            HealthSignalFreshness.isHrvFresh(hrvAtMs, nowMs)
        val sampleQualityRejected = timestampFresh &&
            !sampleQualityAllowsAccepted &&
            hrvSampleQuality != null
        val freshHrv = acceptedHrv
            ?.takeIf { timestampFresh && HealthMetricsMath.isHrvSampleQualityDisplayable(hrvQuality) }
        val availabilityChoice = availabilityChoice(hrvAvailable = hrvAvailable, reason = hrvAvailabilityReason)
            ?.takeIf {
                HealthSignalFreshness.isHrvAvailabilityFresh(
                    reason = hrvAvailabilityReason,
                    atMs = hrvAvailabilityAtMs,
                    nowMs = nowMs
                )
            }
        val unavailableAvailabilityChoice = availabilityChoice?.takeIf { !hrvAvailable }
        val waitingAvailabilityChoice = unavailableAvailabilityChoice?.takeIf { it.state == "waiting" }
        val softSensorUnavailableChoice = unavailableAvailabilityChoice?.takeIf { it.reason == "sensor_unavailable" }
        val hardUnavailableAvailabilityChoice = unavailableAvailabilityChoice
            ?.takeIf { it.state != "waiting" && it.reason != "sensor_unavailable" }
        val choice = when {
            freshHrv != null -> PresentationChoice(
                line = acceptedLine(freshHrv, hrvBaselineRmssdMs, hrvQuality),
                state = "accepted",
                reason = null,
                freshRmssdMs = freshHrv
            )
            sampleQualityRejected -> PresentationChoice(
                line = rejectedLine(
                    reason = hrvSampleQuality,
                    rejectedMs = hrvRmssdMs,
                    rejectedQuality = hrvQuality,
                    cleanRrCount = 0,
                    rawRrCount = 0,
                    rrCount = 0,
                    lowConfidenceRrCount = 0,
                    referenceHeartRateBpm = null,
                    referenceHeartRateSource = null
                ) ?: "HRV rejected",
                state = "rejected",
                reason = presentationReasonOrFallback(hrvSampleQuality, "rejected_sample_quality")
            )
            acceptedHrv == null && timestampFresh -> PresentationChoice("HRV invalid", "invalid", "invalid_value")
            sourceMissing -> PresentationChoice("HRV source missing", "invalid", "missing_source")
            hrvHasEvidenceProvenance && hrvRmssdMs != null && hrvAtMs > nowMs ->
                PresentationChoice("HRV timestamp", "timestamp", "future_timestamp")
            else -> currentQualityChoice(
                hrvAvailable = hrvAvailable,
                hrvRmssdMs = hrvRmssdMs,
                hrvAtMs = hrvAtMs,
                hrvSource = hrvSource,
                hrvQuality = hrvQuality,
                nowMs = nowMs
            ) ?: waitingAvailabilityChoice ?: hardUnavailableAvailabilityChoice ?: rejectedLine?.let {
                PresentationChoice(
                    line = it,
                    state = "rejected",
                    reason = presentationReasonOrFallback(
                        rejectedReason ?: rejectedLineReason(rejectedLine, hrvAvailable),
                        "window_rejected"
                    )
                )
            } ?: softSensorUnavailableChoice ?: availabilityChoice
                ?: when {
                    hrvAvailable && hrvAtMs > 0L -> PresentationChoice("HRV stale", "stale", "stale_sample")
                    hrvAvailable -> PresentationChoice("HRV waiting", "waiting", "waiting_for_sample")
                    rawHeartBeatSensorAvailable == true ->
                        PresentationChoice("HRV waiting beats", "waiting", "waiting_for_beat_events")
                    rawHeartBeatSensorAvailable == false ->
                        PresentationChoice("HRV no raw beats", "unavailable", "sensor_unavailable")
                    else -> PresentationChoice("HRV unavailable", "unavailable", "no_hrv_path")
                }
        }
        return HrvPresentationState(
            line = choice.line,
            freshRmssdMs = choice.freshRmssdMs,
            state = choice.state,
            reason = choice.reason
        )
    }

    private fun rejectedLineReason(rejectedLine: String?, hrvAvailable: Boolean): String {
        return when {
            rejectedLine == null -> "window_rejected"
            rejectedLine.startsWith("HRV q missing") -> "missing_quality"
            rejectedLine.startsWith("HRV q invalid") -> "invalid_quality"
            rejectedLine.startsWith("HRV low quality") -> "low_quality"
            rejectedLine.startsWith("HRV building") -> "insufficient_window"
            rejectedLine.startsWith("HRV noisy") -> "excessive_rr_artifacts"
            rejectedLine == "HRV low confidence" -> "current_low_confidence_rr"
            rejectedLine == "HRV artifact" -> "current_rr_artifact"
            rejectedLine == "HRV reset" -> "sensor_gap_reset"
            rejectedLine.startsWith("HRV vs") -> "hrv_heart_rate_mismatch"
            rejectedLine == "HRV timestamp" -> "future_timestamp"
            rejectedLine == "HRV invalid" -> "invalid_value"
            rejectedLine == "HRV window rejected" -> "window_rejected"
            hrvAvailable -> "window_rejected"
            else -> "unavailable"
        }
    }

    private fun presentationReasonOrFallback(reason: String, fallback: String): String {
        return reason.presentationReasonToken() ?: fallback
    }

    private fun String.presentationReasonToken(): String? {
        val token = trim()
            .lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
        return token.takeIf { it.isNotEmpty() && stressEvidenceTokenOrNull(it) != null }
    }

    private fun acceptedLine(freshHrv: Double, baselineRmssdMs: Double?, quality: Double?): String {
        return buildString {
            append("HRV ").append(freshHrv.toInt())
            acceptedHrvRmssdMsOrNull(baselineRmssdMs)?.takeIf { it > 0.0 }?.let { baseline ->
                val pct = ((freshHrv - baseline) / baseline * 100.0).roundToInt()
                append(" ")
                append(if (pct >= 0) "+" else "")
                append(pct).append("%")
            }
            hrvQualityDiagnosticOrNull(quality)?.let { normalizedQuality ->
                append(" q").append((normalizedQuality.coerceIn(0.0, 1.0) * 100.0).roundToInt()).append("%")
            }
        }
    }

    private data class PresentationChoice(
        val line: String,
        val state: String,
        val reason: String?,
        val freshRmssdMs: Double? = null
    )
}
