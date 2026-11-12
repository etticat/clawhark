package ai.etti.clawhark

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

private val HEALTH_BATCH_TIMESTAMP_PATTERN = Regex(
    """^health_(\d{4}-\d{2}-\d{2}_\d{2}-\d{2}-\d{2})(?:_active|_\d+)?\.jsonl$"""
)
private const val MAX_STRESS_SIGNAL_SKEW_AUDIT_MS = 10 * 60 * 1000L
private const val MAX_STRESS_EVIDENCE_TOKEN_CHARS = 96
private const val RETAINED_STRESS_MAX_AGE_MS = 20 * 60 * 1000L
private const val STRESS_PRIOR_LOOKBACK_MS = 60 * 60 * 1000L
private const val STRESS_PRIOR_MAX_WEIGHT = 0.42
private const val STRESS_PRIOR_MIN_WEIGHT = 0.08
private const val STRESS_PRIOR_MIN_EFFECTIVE_WEIGHT = 0.04
private val STRESS_EVIDENCE_TOKEN_PATTERN = Regex("[a-z0-9]+(?:_[a-z0-9]+)*")

internal fun acceptedSampleQualityOrNull(value: String?): String? {
    val cleaned = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val normalized = cleaned.lowercase(Locale.US)
    return cleaned.takeIf { normalized == "accepted" || normalized.startsWith("accepted_") }
}

internal fun nonAcceptedSampleQualityOrNull(value: String?): String? {
    val cleaned = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return cleaned.takeIf { acceptedSampleQualityOrNull(it) == null }
}

internal fun sampleQualityAllowsAcceptedCurrentSample(value: String?): Boolean {
    return value == null || acceptedSampleQualityOrNull(value) != null
}

internal fun rotatedHealthBatchName(activeName: String, fallbackTimestamp: String): String {
    return if (activeName.startsWith("health_") && activeName.endsWith("_active.jsonl")) {
        activeName.removeSuffix("_active.jsonl") + ".jsonl"
    } else {
        "health_${fallbackTimestamp}.jsonl"
    }
}

internal fun healthBatchSampleTimeMs(fileName: String, fallbackTimestampMs: Long): Long {
    val timestamp = HEALTH_BATCH_TIMESTAMP_PATTERN.matchEntire(fileName)
        ?.groupValues
        ?.getOrNull(1)
        ?: return fallbackTimestampMs
    return try {
        SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).parse(timestamp)?.time ?: fallbackTimestampMs
    } catch (_: Exception) {
        fallbackTimestampMs
    }
}

internal fun healthDriveRelativePath(fileName: String, sampleTimeMs: Long): String {
    val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(sampleTimeMs))
    return "${DriveUploader.FOLDER_NAME}/$day/health/$fileName"
}

data class HealthPendingSummary(
    val batches: Int,
    val bytes: Long,
    val oldestBatch: String? = null,
    val newestBatch: String? = null
)

internal fun healthPendingFiles(files: List<File>): List<File> {
    return files
        .filter { it.isFile && it.name.startsWith("health_") && it.extension == "jsonl" && it.length() > 0L }
        .sortedBy { it.name }
}

internal fun healthUploadFiles(files: List<File>): List<File> {
    return healthPendingFiles(files)
        .filterNot { it.name.endsWith("_active.jsonl") }
}

internal fun healthActiveBatchFiles(files: List<File>): List<File> {
    return healthPendingFiles(files)
        .filter { it.name.endsWith("_active.jsonl") }
}

internal fun summarizeHealthPendingFiles(files: List<File>): HealthPendingSummary {
    val pending = healthPendingFiles(files)
    return HealthPendingSummary(
        batches = pending.size,
        bytes = pending.sumOf { it.length() },
        oldestBatch = pending.firstOrNull()?.name,
        newestBatch = pending.lastOrNull()?.name
    )
}

internal fun healthSignalDecisionTimestamp(sampleAtMs: Long, receivedAtMs: Long, rejectionReason: String?): Long {
    return when (rejectionReason) {
        "missing_timestamp",
        "future_timestamp",
        "out_of_order_timestamp" -> receivedAtMs
        else -> sampleAtMs
    }
}

internal fun dailyMetricRejectionReason(
    metricName: String,
    value: Double,
    atMs: Long,
    nowMs: Long,
    latestAcceptedAtMs: Long = 0L
): String? {
    if (metricName !in DAILY_METRIC_NAMES) return "unknown_metric"
    if (!value.isFinite()) return "non_finite_value"
    if (value < 0.0) return "negative_value"
    val timestampRejectionReason = HealthMetricsMath.sampleTimestampRejectionReason(atMs, nowMs)
    if (timestampRejectionReason != null) return timestampRejectionReason
    if (latestAcceptedAtMs > 0L && atMs < latestAcceptedAtMs) return "out_of_order_timestamp"
    return null
}

internal fun passiveActivityRejectionReason(
    state: String,
    atMs: Long,
    nowMs: Long,
    latestAcceptedAtMs: Long = 0L
): String? {
    if (state.isBlank()) return "missing_activity_state"
    val timestampRejectionReason = HealthMetricsMath.sampleTimestampRejectionReason(atMs, nowMs)
    if (timestampRejectionReason != null) return timestampRejectionReason
    if (latestAcceptedAtMs > 0L && atMs < latestAcceptedAtMs) return "out_of_order_timestamp"
    return null
}

private val DAILY_METRIC_NAMES = setOf("steps_daily", "calories_daily", "distance_daily_m")
private const val HEART_RATE_SOURCE_HEALTH_SERVICES_MEASURE = "health_services_measure"
private const val HEART_RATE_SOURCE_HEALTH_SERVICES_PASSIVE = "health_services_passive"
private const val HEART_RATE_SOURCE_HEALTH_SERVICES_LEGACY = "health_services"
private const val HEART_RATE_SOURCE_PERMISSION = "permission"
private const val HEART_RATE_SOURCE_RAW_HEART_RATE = "sensor_type_heart_rate"
private const val HEART_RATE_SOURCE_RAW_HEART_BEAT = "sensor_type_heart_beat"
private const val HEART_RATE_SOURCE_BATTERY_POLICY = "battery_policy"
private const val METRIC_EDA = "eda"
private const val BATTERY_PROFILE_DISABLED_REASON = "disabled by 16h battery policy"
private const val HRV_HEART_RATE_MISMATCH_REASON = "hrv_heart_rate_mismatch"
private const val HRV_HEART_RATE_MISMATCH_MIN_DELTA_BPM = 35.0
private const val HRV_HEART_RATE_MISMATCH_MIN_RATIO = 0.30
private val HRV_TIMESTAMP_REJECTIONS_KEEP_ACCEPTED = setOf(
    "missing_timestamp",
    "future_timestamp",
    "out_of_order_timestamp"
)
private val HRV_SOFT_REJECTIONS_KEEP_ACCEPTED = HRV_TIMESTAMP_REJECTIONS_KEEP_ACCEPTED + setOf(
    "current_low_confidence_rr",
    "current_rr_artifact",
    "excessive_low_confidence_rr",
    "excessive_rr_artifacts",
    "insufficient_clean_rr",
    "insufficient_window",
    HRV_HEART_RATE_MISMATCH_REASON,
    "low_quality",
    "missing_quality",
    "non_monotonic_timestamp",
    "sensor_gap_reset",
    "unusable_quality",
    "unusable_window"
)
private val CLEARABLE_ACCEPTED_HRV_LATEST_FIELDS = setOf(
    "hrv_rmssd_ms",
    "hrv_at_ms",
    "hrv_source",
    "hrv_quality",
    "hrv_window_ms",
    "hrv_window_start_ms",
    "hrv_window_end_ms",
    "hrv_mean_heart_rate_bpm",
    "hrv_sdnn_ms",
    "hrv_pnn50_pct",
    "hrv_1m_avg_ms",
    "hrv_5m_avg_ms",
    "hrv_trend_ms_per_min"
)
private val STRESS_SIGNAL_ALIGNMENT_VALUES = setOf(
    "aligned_high",
    "aligned_low",
    "aligned_moderate",
    "mixed_hr_high",
    "mixed_hrv_high",
    "time_offset",
    "time_skewed"
)

private data class PreviousHeartRateSample(
    val bpm: Double,
    val atMs: Long,
    val source: String
)

internal fun hrvQualityDiagnosticOrNull(quality: Double?): Double? {
    return quality?.takeIf { it.isFinite() && it in 0.0..1.0 }
}

internal fun hrvWindowMsDiagnosticOrNull(windowMs: Double?): Double? {
    return windowMs?.takeIf { it.isFinite() && it >= 0.0 }
}

internal fun hrvWindowEndMsDiagnosticOrNull(endMs: Long?): Long? {
    return endMs?.takeIf { it > 0L }
}

internal fun hrvWindowStartMsDiagnosticOrNull(startMs: Long?, endMs: Long?): Long? {
    val safeStartMs = startMs?.takeIf { it > 0L } ?: return null
    val safeEndMs = hrvWindowEndMsDiagnosticOrNull(endMs)
    return safeStartMs.takeIf { safeEndMs == null || it <= safeEndMs }
}

internal fun hrvWindowStartMsFromEndAndDuration(endMs: Long, windowMs: Double?): Long? {
    val safeEndMs = hrvWindowEndMsDiagnosticOrNull(endMs) ?: return null
    val safeWindowMs = hrvWindowMsDiagnosticOrNull(windowMs) ?: return null
    return hrvWindowStartMsDiagnosticOrNull(safeEndMs - safeWindowMs.roundToLong(), safeEndMs)
}

internal fun hrvMeanHeartRateDiagnosticOrNull(meanHeartRateBpm: Double?): Double? {
    return meanHeartRateBpm?.takeIf { HealthMetricsMath.isPlausibleHeartRateBpm(it) }
}

internal fun hrvSdnnMsDiagnosticOrNull(sdnnMs: Double?): Double? {
    return sdnnMs?.takeIf { it.isFinite() && it >= 0.0 }
}

internal fun hrvPnn50PctDiagnosticOrNull(pnn50Pct: Double?): Double? {
    return pnn50Pct?.takeIf { it.isFinite() && it in 0.0..100.0 }
}

internal fun acceptedHeartRateBpmOrNull(bpm: Double?): Double? {
    return bpm?.takeIf { HealthMetricsMath.isPlausibleHeartRateBpm(it) }
}

internal fun acceptedHrvRmssdMsOrNull(rmssdMs: Double?): Double? {
    return rmssdMs?.takeIf { hrvRmssdValueRejectionReason(it) == null }
}

internal fun stressSignalAlignmentOrNull(alignment: String?): String? {
    return alignment
        ?.trim()
        ?.takeIf { it in STRESS_SIGNAL_ALIGNMENT_VALUES }
}

internal fun stressSignalConfidenceAdjustmentOrNull(adjustment: Double?): Double? {
    return adjustment?.takeIf { it.isFinite() && it in -0.25..0.25 }
}

internal fun stressSignalSkewMsOrNull(skewMs: Long?): Long? {
    return skewMs?.takeIf { it in 0L..MAX_STRESS_SIGNAL_SKEW_AUDIT_MS }
}

internal fun stressEvidenceTokenOrNull(token: String?): String? {
    val normalized = token
        ?.trim()
        ?.lowercase(Locale.US)
        ?: return null
    if (normalized.isEmpty() || normalized.length > MAX_STRESS_EVIDENCE_TOKEN_CHARS) return null
    if (!normalized.any { it in 'a'..'z' }) return null
    return normalized.takeIf { STRESS_EVIDENCE_TOKEN_PATTERN.matches(it) }
}

private fun finiteDoubleOrNull(value: Double?): Double? {
    return value?.takeIf { it.isFinite() }
}

internal fun JSONObject.optFiniteDoubleOrNull(key: String): Double? {
    if (!has(key) || isNull(key)) return null
    return optDouble(key, Double.NaN).takeIf { it.isFinite() }
}

internal fun JSONObject.optNonNegativeDoubleOrNull(key: String): Double? {
    return optFiniteDoubleOrNull(key)?.takeIf { it >= 0.0 }
}

internal fun JSONObject.optAcceptedDailyStepsPerMinOrNull(key: String): Double? {
    return optNonNegativeDoubleOrNull(key)
        ?.takeIf { it <= HealthMetricsMath.MAX_DAILY_STEPS_PER_MIN }
}

internal fun JSONObject.optAcceptedDailyDistanceMPerMinOrNull(key: String): Double? {
    return optNonNegativeDoubleOrNull(key)
        ?.takeIf { it <= HealthMetricsMath.MAX_DAILY_DISTANCE_M_PER_MIN }
}

internal fun JSONObject.optAcceptedDailyCaloriesPerMinOrNull(key: String): Double? {
    return optNonNegativeDoubleOrNull(key)
        ?.takeIf { it <= HealthMetricsMath.MAX_DAILY_CALORIES_PER_MIN }
}

internal fun JSONObject.optNonNegativeLongOrNull(key: String): Long? {
    if (!has(key) || isNull(key)) return null
    val value = optDouble(key, Double.NaN)
        .takeIf { it.isFinite() && it >= 0.0 && it <= Long.MAX_VALUE.toDouble() }
        ?: return null
    val longValue = value.toLong()
    return longValue.takeIf { value == it.toDouble() }
}

internal fun JSONObject.optAcceptedHeartRateBpmOrNull(key: String): Double? {
    return acceptedHeartRateBpmOrNull(optFiniteDoubleOrNull(key))
}

internal fun JSONObject.optAcceptedHrvRmssdMsOrNull(key: String): Double? {
    return acceptedHrvRmssdMsOrNull(optFiniteDoubleOrNull(key))
}

internal fun putLatestVitalFreshnessFields(latest: JSONObject, nowMs: Long) {
    val current = HealthMetricsLatest.fromJson(latest, preserveInvalidCurrentVitals = true)
    val heartRateSampleTracked = hasHeartRateEvidenceProvenance(
        heartRateAvailable = current.heartRateAvailable,
        heartRateSource = current.heartRateSource
    ) && acceptedHeartRateBpmOrNull(current.heartRateBpm) != null
    val heartRateTimestampFresh = hasHeartRateEvidenceProvenance(
        heartRateAvailable = current.heartRateAvailable,
        heartRateSource = current.heartRateSource
    ) &&
        current.heartRateBpm != null &&
        HealthSignalFreshness.isHeartRateFresh(current.heartRateAtMs, nowMs)
    val heartRateFresh = heartRateTimestampFresh && acceptedHeartRateBpmOrNull(current.heartRateBpm) != null
    val invalidHeartRateFresh = heartRateTimestampFresh && acceptedHeartRateBpmOrNull(current.heartRateBpm) == null
    val hrvHasEvidenceProvenance = hasHrvEvidenceProvenance(
        hrvAvailable = current.hrvAvailable,
        hrvSource = current.hrvSource
    )
    val hrvSampleTracked = hrvHasEvidenceProvenance && acceptedHrvRmssdMsOrNull(current.hrvRmssdMs) != null
    val hrvTimestampFresh = hrvHasEvidenceProvenance &&
        current.hrvRmssdMs != null &&
        HealthSignalFreshness.isHrvFresh(current.hrvAtMs, nowMs)
    val hrvFresh = hrvTimestampFresh &&
        acceptedHrvRmssdMsOrNull(current.hrvRmssdMs) != null &&
        HealthMetricsMath.isHrvSampleQualityUsable(current.hrvQuality)
    val invalidHrvFresh = hrvTimestampFresh && acceptedHrvRmssdMsOrNull(current.hrvRmssdMs) == null
    val edaHasEvidenceProvenance = hasEdaEvidenceProvenance(
        edaAvailable = current.edaAvailable,
        edaSource = current.edaSource
    )
    val edaSampleQualityAllowsAccepted = sampleQualityAllowsAcceptedCurrentSample(current.edaSampleQuality)
    val edaSampleTracked = edaHasEvidenceProvenance &&
        HealthMetricsMath.acceptedEdaSkinConductanceUsOrNull(current.edaSkinConductanceUs) != null &&
        edaSampleQualityAllowsAccepted
    val edaTimestampFresh = edaHasEvidenceProvenance &&
        current.edaSkinConductanceUs != null &&
        HealthSignalFreshness.isEdaFresh(current.edaAtMs, nowMs)
    val edaFresh = edaTimestampFresh &&
        HealthMetricsMath.acceptedEdaSkinConductanceUsOrNull(current.edaSkinConductanceUs) != null &&
        edaSampleQualityAllowsAccepted
    val invalidEdaFresh = edaTimestampFresh &&
        edaSampleQualityAllowsAccepted &&
        HealthMetricsMath.acceptedEdaSkinConductanceUsOrNull(current.edaSkinConductanceUs) == null

    latest.put("heart_rate_fresh", heartRateFresh)
    latest.put("heart_rate_invalid_value_fresh", invalidHeartRateFresh)
    latest.put("heart_rate_rejected_fresh", isRejectedHeartRateFresh(current, nowMs))
    latest.put("hrv_fresh", hrvFresh)
    latest.put("hrv_invalid_value_fresh", invalidHrvFresh)
    latest.put("hrv_rejected_fresh", isRejectedHrvFresh(current, nowMs))
    latest.put("eda_fresh", edaFresh)
    latest.put("eda_invalid_value_fresh", invalidEdaFresh)
    putLatestSampleFreshnessFields(
        latest = latest,
        prefix = "heart_rate",
        hasCurrentSample = heartRateSampleTracked,
        atMs = current.heartRateAtMs,
        nowMs = nowMs,
        staleAfterMs = HealthSignalFreshness.HEART_RATE_MS
    )
    putLatestSampleFreshnessFields(
        latest = latest,
        prefix = "hrv",
        hasCurrentSample = hrvSampleTracked,
        atMs = current.hrvAtMs,
        nowMs = nowMs,
        staleAfterMs = HealthSignalFreshness.HRV_MS
    )
    putLatestSampleFreshnessFields(
        latest = latest,
        prefix = "eda",
        hasCurrentSample = edaSampleTracked,
        atMs = current.edaAtMs,
        nowMs = nowMs,
        staleAfterMs = HealthSignalFreshness.EDA_MS
    )
}

internal fun putLatestFreshnessAndStressFields(latest: JSONObject, nowMs: Long) {
    putLatestVitalFreshnessFields(latest, nowMs)
    putLatestContextFreshnessFields(latest, nowMs)
    putLatestStressFields(latest, nowMs)
    putLatestPresentationFields(latest, nowMs)
}

internal fun putLatestContextFreshnessFields(latest: JSONObject, nowMs: Long) {
    putMovementLatestFields(latest, nowMs)
    val status = HealthMetricsLatest.fromJson(latest)
    latest.put("movement_fresh", HealthSignalFreshness.movementContext(status, nowMs) != null)
    latest.put("activity_fresh", HealthSignalFreshness.isActivityFresh(status.activityAtMs, nowMs))
    latest.put("exercise_fresh", HealthSignalFreshness.hasFreshExerciseContext(status, nowMs))
}

private data class LastKnownStressValue(
    val score: Int,
    val confidence: Double,
    val atMs: Long
) {
    companion object {
        fun from(json: JSONObject): LastKnownStressValue? {
            val score = json.optLastKnownStressScoreOrNull("stress_score")
                ?: json.retainedStressTextScoreOnlyWhenScoreMissing()
                ?: return null
            val atMs = json.optNonNegativeLongOrNull("stress_at_ms")
                ?.takeIf { it > 0L }
                ?: return null
            val confidence = json.optLastKnownStressConfidenceOrNull("stress_confidence") ?: 0.0
            return LastKnownStressValue(
                score = score,
                confidence = confidence,
                atMs = atMs
            )
        }
    }
}

private data class StressScorePrior(
    val score: Int,
    val confidence: Double,
    val atMs: Long,
    val ageMs: Long,
    val weight: Double,
    val source: String = "last_known_stress"
) {
    val ageMinutes: Int = (ageMs / 60_000L).coerceAtLeast(0L).toInt()
}

private fun JSONObject.optStressDisplayString(key: String): String? {
    return optString(key, "").trim().ifEmpty { null }
}

private fun JSONObject.retainedStressTextScoreOnlyWhenScoreMissing(): Int? {
    if (has("stress_score") && !isNull("stress_score")) return null
    return StressDisplayPolicy.stressScoreFromDisplayTextOrNull(optStressDisplayString("stress_short_text"))
        ?: StressDisplayPolicy.stressScoreFromDisplayTextOrNull(optStressDisplayString("stress_label"))
}

private fun JSONObject.optLastKnownStressScoreOrNull(key: String): Int? {
    if (!has(key) || isNull(key)) return null
    val value = optDouble(key, Double.NaN).takeIf { it.isFinite() } ?: return null
    val intValue = value.toInt()
    return intValue
        .takeIf { value == it.toDouble() }
        ?.let(StressDisplayPolicy::validStressScoreOrNull)
}

private fun JSONObject.optLastKnownStressConfidenceOrNull(key: String): Double? {
    if (!has(key) || isNull(key)) return null
    return optDouble(key, Double.NaN)
        .takeIf { it.isFinite() && it in 0.0..1.0 }
}

private fun LastKnownStressValue.retentionSuppressionReason(status: HealthMetricsLatest, nowMs: Long): String? {
    val ageMs = nowMs - atMs
    return when {
        ageMs < 0L -> "stress_timestamp_future"
        ageMs > RETAINED_STRESS_MAX_AGE_MS -> "stress_last_known_too_old"
        status.hasFreshOffWristNoContact(nowMs) -> "fresh_off_wrist_no_contact"
        else -> null
    }
}

private fun LastKnownStressValue.lookbackPriorOrNull(
    status: HealthMetricsLatest,
    nowMs: Long,
    currentEvidenceAtMs: Long,
    currentConfidence: Double,
    hasFreshPhysiologyScore: Boolean
): StressScorePrior? {
    if (!hasFreshPhysiologyScore) return null
    if (atMs <= 0L || currentEvidenceAtMs <= atMs) return null
    if (status.hasFreshOffWristNoContact(nowMs)) return null
    val ageMs = nowMs - atMs
    if (ageMs !in 0L..STRESS_PRIOR_LOOKBACK_MS) return null
    val ageWeight = stressPriorAgeWeight(ageMs)
    val confidenceFactor = (1.0 - currentConfidence).coerceIn(0.15, 1.0)
    val effectiveWeight = (ageWeight * confidenceFactor).coerceIn(0.0, STRESS_PRIOR_MAX_WEIGHT)
    if (effectiveWeight < STRESS_PRIOR_MIN_EFFECTIVE_WEIGHT) return null
    return StressScorePrior(
        score = score,
        confidence = confidence,
        atMs = atMs,
        ageMs = ageMs,
        weight = effectiveWeight
    )
}

private fun stressPriorAgeWeight(ageMs: Long): Double {
    if (ageMs <= HealthSignalFreshness.STRESS_MS) return STRESS_PRIOR_MAX_WEIGHT
    val decayWindowMs = (STRESS_PRIOR_LOOKBACK_MS - HealthSignalFreshness.STRESS_MS).coerceAtLeast(1L)
    val staleFraction = ((ageMs - HealthSignalFreshness.STRESS_MS).toDouble() / decayWindowMs.toDouble())
        .coerceIn(0.0, 1.0)
    return (STRESS_PRIOR_MAX_WEIGHT - staleFraction * (STRESS_PRIOR_MAX_WEIGHT - STRESS_PRIOR_MIN_WEIGHT))
        .coerceIn(STRESS_PRIOR_MIN_WEIGHT, STRESS_PRIOR_MAX_WEIGHT)
}

private fun blendStressScoreWithPrior(currentScore: Int, prior: StressScorePrior): Int {
    return ((currentScore.toDouble() + prior.score.toDouble() * prior.weight) / (1.0 + prior.weight))
        .roundToLong()
        .toInt()
        .coerceIn(0, 100)
}

private fun blendStressConfidenceWithPrior(currentConfidence: Double, prior: StressScorePrior): Double {
    val blended = (currentConfidence + prior.confidence * prior.weight) / (1.0 + prior.weight)
    return blended.coerceAtMost(currentConfidence).coerceIn(0.0, 1.0)
}

private fun HealthMetricsLatest.hasFreshOffWristNoContact(nowMs: Long): Boolean {
    val freshRejectedNoContact = HealthSignalFreshness.isHeartRateFresh(heartRateRejectedAtMs, nowMs) &&
        listOf(heartRateRejectedReason, heartRateRejectedAccuracy)
            .any { it.indicatesOffWristNoContact() }
    val freshMeasureUnavailableOffBody = HealthSignalFreshness.isHeartRateFresh(heartRateAvailabilityAtMs, nowMs) &&
        heartRateAvailabilityReason.indicatesOffWristNoContact()
    val freshPassiveUnavailableOffBody =
        HealthSignalFreshness.isHeartRateFresh(passiveHeartRateAvailabilityAtMs, nowMs) &&
            passiveHeartRateAvailabilityReason.indicatesOffWristNoContact()
    return freshRejectedNoContact || freshMeasureUnavailableOffBody || freshPassiveUnavailableOffBody
}

private fun String?.indicatesOffWristNoContact(): Boolean {
    val normalized = this?.trim()?.uppercase(Locale.US).orEmpty()
    return normalized == "NO_SENSOR_CONTACT" ||
        "NO_CONTACT" in normalized ||
        "DETACHED" in normalized ||
        "OFF_BODY" in normalized ||
        "DEVICE_OFF_BODY" in normalized
}

internal fun putLatestStressFields(latest: JSONObject, nowMs: Long) {
    val previousStress = LastKnownStressValue.from(latest)
    val status = HealthMetricsLatest.fromJson(latest)
    val freshStepsPerMin = HealthSignalFreshness.freshPlausibleStepsRateOrNull(
        status.stepsPerMin,
        status.stepsPerMinAtMs,
        nowMs
    )
    val freshDistanceMPerMin = HealthSignalFreshness.freshPlausibleDistanceRateOrNull(
        status.distanceMPerMin,
        status.distanceMPerMinAtMs,
        nowMs
    )
    val freshCaloriesPerMin = HealthSignalFreshness.freshPlausibleCaloriesRateOrNull(
        status.caloriesPerMin,
        status.caloriesPerMinAtMs,
        nowMs
    )
    val estimate = HealthMetricsMath.stressEstimate(
        StressInput(
            nowMs = nowMs,
            heartRateBpm = status.heartRateBpm,
            heartRateAtMs = status.heartRateAtMs,
            heartRateAvailable = status.heartRateAvailable,
            heartRateSource = status.heartRateSource,
            passiveHeartRateAvailable = status.passiveHeartRateAvailable,
            heartRateSampleQuality = status.heartRateSampleQuality,
            heartRateBaselineBpm = status.heartRateBaselineBpm,
            heartRateBaselineSamples = status.heartRateBaselineSamples,
            heartRateAvg1mBpm = status.heartRateAvg1mBpm,
            heartRateAvg5mBpm = status.heartRateAvg5mBpm,
            heartRateTrendBpmPerMin = status.heartRateTrendBpmPerMin,
            heartRateSamples1m = status.heartRateSamples1m,
            heartRateSamples5m = status.heartRateSamples5m,
            heartRateAvailabilityAtMs = status.heartRateAvailabilityAtMs,
            heartRateAvailabilitySource = status.heartRateAvailabilitySource,
            heartRateAvailabilityReason = status.heartRateAvailabilityReason,
            passiveHeartRateAvailabilityAtMs = status.passiveHeartRateAvailabilityAtMs,
            passiveHeartRateAvailabilitySource = status.passiveHeartRateAvailabilitySource,
            passiveHeartRateAvailabilityReason = status.passiveHeartRateAvailabilityReason,
            hrvRmssdMs = status.hrvRmssdMs,
            hrvAtMs = status.hrvAtMs,
            hrvBaselineRmssdMs = status.hrvBaselineRmssdMs,
            hrvBaselineSamples = status.hrvBaselineSamples,
            hrvSource = status.hrvSource,
            hrvSampleQuality = status.hrvSampleQuality,
            hrvQuality = status.hrvQuality,
            hrvSdnnMs = status.hrvSdnnMs,
            hrvPnn50Pct = status.hrvPnn50Pct,
            hrvAvg1mMs = status.hrvAvg1mMs,
            hrvAvg5mMs = status.hrvAvg5mMs,
            hrvTrendMsPerMin = status.hrvTrendMsPerMin,
            hrvSamples1m = status.hrvSamples1m,
            hrvSamples5m = status.hrvSamples5m,
            hrvAvailable = status.hrvAvailable,
            hrvAvailabilityAtMs = status.hrvAvailabilityAtMs,
            hrvAvailabilitySource = status.hrvAvailabilitySource,
            hrvAvailabilityReason = status.hrvAvailabilityReason,
            rawHeartBeatSensorAvailable = status.rawHeartBeatSensorAvailable,
            androidSensorCapabilitiesAtMs = status.androidSensorCapabilitiesAtMs,
            hrvRmssdRejectedAtMs = status.hrvRmssdRejectedAtMs,
            hrvRmssdRejectedSource = status.hrvRmssdRejectedSource,
            hrvRmssdRejectedReason = status.hrvRmssdRejectedReason,
            hrvRmssdRejectedCleanRrCount = status.hrvRmssdRejectedCleanRrCount,
            hrvRmssdRejectedRawRrCount = status.hrvRmssdRejectedRawRrCount,
            activityState = status.activityState,
            exerciseType = status.exerciseType,
            activityAtMs = status.activityAtMs,
            movementActive = status.movementActive,
            movementAtMs = status.movementAtMs,
            stepsPerMin = freshStepsPerMin,
            stepsPerMinAtMs = status.stepsPerMinAtMs,
            distanceMPerMin = freshDistanceMPerMin,
            distanceMPerMinAtMs = status.distanceMPerMinAtMs,
            caloriesPerMin = freshCaloriesPerMin,
            caloriesPerMinAtMs = status.caloriesPerMinAtMs,
            edaAvailable = status.edaAvailable,
            edaAtMs = status.edaAtMs,
            edaSkinConductanceUs = status.edaSkinConductanceUs,
            edaSource = status.edaSource,
            edaAvailabilityAtMs = status.edaAvailabilityAtMs,
            edaAvailabilitySource = status.edaAvailabilitySource,
            edaAvailabilityReason = status.edaAvailabilityReason,
            edaSampleQuality = status.edaSampleQuality
        )
    )

    val stressAtMs = estimate.evidenceAtMs
    val retentionSuppressionReason = previousStress?.retentionSuppressionReason(status, nowMs)
    val retainedStress = previousStress?.takeIf { retentionSuppressionReason == null }
    val stressScorePrior = previousStress?.lookbackPriorOrNull(
        status = status,
        nowMs = nowMs,
        currentEvidenceAtMs = stressAtMs,
        currentConfidence = estimate.confidence,
        hasFreshPhysiologyScore = estimate.heartRateScore != null ||
            estimate.hrvScore != null ||
            estimate.edaScore != null
    ).takeIf { estimate.score != null }
    val retainedLastKnownStress = estimate.score == null && retainedStress != null
    val outputStressScore = estimate.score
        ?.let { currentScore ->
            stressScorePrior?.let { blendStressScoreWithPrior(currentScore, it) } ?: currentScore
        }
        ?: retainedStress?.score
    val outputStressAtMs = if (estimate.score != null) stressAtMs else retainedStress?.atMs ?: stressAtMs
    val outputStressConfidence = if (estimate.score != null) {
        stressScorePrior?.let { blendStressConfidenceWithPrior(estimate.confidence, it) }
            ?: estimate.confidence
    } else {
        retainedStress?.confidence ?: 0.0
    }
    val stressDrivers = if (stressScorePrior != null) {
        estimate.drivers +
            "stress_prior_${stressScorePrior.source}" +
            "stress_prior_age_${stressScorePrior.ageMinutes}m"
    } else {
        estimate.drivers
    }
    val scoreFreshAndConfident = StressDisplayPolicy.isDisplayable(
        score = outputStressScore,
        confidence = outputStressConfidence,
        atMs = outputStressAtMs,
        nowMs = nowMs
    )
    val stressDisplayBlockers = StressDisplayPolicy.displayBlockers(
        score = outputStressScore,
        confidence = outputStressConfidence,
        atMs = outputStressAtMs,
        nowMs = nowMs,
        producerDisplayable = estimate.score != null && scoreFreshAndConfident,
        modelBlockers = StressDisplayPolicy.modelDisplayBlockers(stressDrivers)
    )
    val stressDisplayable = outputStressScore != null &&
        estimate.score != null &&
        scoreFreshAndConfident &&
        stressDisplayBlockers.isEmpty()
    latest.put("stress_available", outputStressScore != null)
    latest.put("stress_displayable", stressDisplayable)
    latest.put("stress_confidence_tier", StressDisplayPolicy.confidenceTier(outputStressScore, outputStressConfidence))
    latest.put(
        "stress_display_state",
        StressDisplayPolicy.displayState(
            score = outputStressScore,
            confidence = outputStressConfidence,
            atMs = outputStressAtMs,
            nowMs = nowMs,
            displayBlockers = stressDisplayBlockers
        )
    )
    StressDisplayPolicy.staleAfterMs(outputStressAtMs)?.let { latest.put("stress_stale_after_ms", it) }
        ?: latest.remove("stress_stale_after_ms")
    outputStressScore?.let { latest.put("stress_score", it) } ?: latest.remove("stress_score")
    latest.put("stress_level", outputStressScore?.let { StressDisplayPolicy.stressLevel(it, outputStressConfidence) } ?: estimate.level)
    latest.put("stress_confidence", outputStressConfidence)
    latest.put(
        "stress_short_text",
        outputStressScore?.let { StressDisplayPolicy.latestStressShortText(it, outputStressConfidence) }
            ?: estimate.shortText
    )
    latest.put(
        "stress_label",
        outputStressScore?.let { StressDisplayPolicy.stressLabel(it, outputStressConfidence) } ?: estimate.label
    )
    latest.put("stress_at_ms", outputStressAtMs)
    latest.put("stress_calculated_at_ms", nowMs)
    if (retainedLastKnownStress) {
        latest.put("stress_retained_last_known", true)
    } else {
        latest.remove("stress_retained_last_known")
    }
    if (estimate.score == null && previousStress != null && retentionSuppressionReason != null) {
        latest.put("stress_retention_suppressed_reason", retentionSuppressionReason)
    } else {
        latest.remove("stress_retention_suppressed_reason")
    }
    latest.put("stress_primary_driver", estimate.primaryDriver)
    val stressInsightSummary = StressInsightSummary.fromEstimate(estimate)
    if (stressInsightSummary.primaryDriver != StressInsightSummary.DRIVER_UNKNOWN) {
        latest.put("stress_insight_title", stressInsightSummary.watchTitle)
        latest.put("stress_insight_headline", stressInsightSummary.headlineForLevel(estimate.level))
        latest.put("stress_insight_message", stressInsightSummary.message)
    } else {
        latest.remove("stress_insight_title")
        latest.remove("stress_insight_headline")
        latest.remove("stress_insight_message")
    }
    latest.put("stress_drivers", JSONArray(stressDrivers))
    latest.put("stress_model_version", estimate.modelVersion)
    estimate.heartRateScore?.let { latest.put("stress_heart_rate_score", it) }
        ?: latest.remove("stress_heart_rate_score")
    estimate.hrvScore?.let { latest.put("stress_hrv_score", it) }
        ?: latest.remove("stress_hrv_score")
    estimate.edaScore?.let { latest.put("stress_eda_score", it) }
        ?: latest.remove("stress_eda_score")
    latest.put("stress_heart_rate_weight", estimate.heartRateWeight)
    latest.put("stress_hrv_weight", estimate.hrvWeight)
    latest.put("stress_eda_weight", estimate.edaWeight)
    latest.put("stress_heart_rate_baseline_maturity", estimate.heartRateBaselineMaturity)
    latest.put("stress_hrv_baseline_maturity", estimate.hrvBaselineMaturity)
    latest.put("stress_hrv_quality_weight", estimate.hrvQualityWeight)
    estimate.hrvDiagnosticAdjustment?.let { latest.put("stress_hrv_diagnostic_adjustment", it) }
        ?: latest.remove("stress_hrv_diagnostic_adjustment")
    val stressSignalAlignment = stressSignalAlignmentOrNull(estimate.signalAlignment)
    val stressSignalConfidenceAdjustment = stressSignalConfidenceAdjustmentOrNull(
        estimate.signalConfidenceAdjustment
    ).takeIf { stressSignalAlignment != null }
    val stressSignalSkewMs = stressSignalSkewMsOrNull(estimate.signalSkewMs)
        .takeIf { stressSignalAlignment != null }
    stressSignalAlignment?.let { latest.put("stress_signal_alignment", it) }
        ?: latest.remove("stress_signal_alignment")
    stressSignalConfidenceAdjustment?.let { latest.put("stress_signal_confidence_adjustment", it) }
        ?: latest.remove("stress_signal_confidence_adjustment")
    stressSignalSkewMs?.let { latest.put("stress_signal_skew_ms", it) }
        ?: latest.remove("stress_signal_skew_ms")
    if (estimate.score != null && HealthSignalFreshness.isStressFresh(stressAtMs, nowMs)) {
        latest.put("stress_confidence_line", StressSignalCopy.confidenceLine(estimate.confidence, stressSignalAlignment))
        StressSignalCopy.alignmentBadge(stressSignalAlignment)
            ?.let { latest.put("stress_signal_badge", it) }
            ?: latest.remove("stress_signal_badge")
    } else {
        latest.remove("stress_confidence_line")
        latest.remove("stress_signal_badge")
    }
    latest.put("stress_hr_only_fallback", estimate.hrOnlyFallback)
    latest.put("stress_hrv_only_fallback", estimate.hrvOnlyFallback)
    if (stressScorePrior != null) {
        latest.put("stress_score_blended_with_prior", true)
        latest.put("stress_prior_score", stressScorePrior.score)
        latest.put("stress_prior_weight", stressScorePrior.weight)
        latest.put("stress_prior_age_ms", stressScorePrior.ageMs)
        latest.put("stress_prior_age_min", stressScorePrior.ageMinutes)
        latest.put("stress_prior_source", stressScorePrior.source)
        latest.put("stress_prior_original_confidence", stressScorePrior.confidence)
        latest.put("stress_prior_requires_fresh_physiology", true)
        latest.put("stress_prior_contributes_to_physiology", true)
    } else {
        clearStressPriorFields(latest)
    }
    latest.put(
        "stress_display_blockers",
        JSONArray(stressDisplayBlockers)
    )
    RecentStressEvidenceFields.putInto(
        json = latest,
        latest = HealthMetricsLatest.fromJson(latest, preserveInvalidCurrentVitals = true),
        nowMs = nowMs
    )
    latest.put(
        "stress_signal",
        JSONArray(
            HealthSignalFreshness.stressSignal(
                HealthMetricsLatest.fromJson(latest, preserveInvalidCurrentVitals = true),
                nowMs
            )
        )
    )
}

private fun clearStressPriorFields(latest: JSONObject) {
    listOf(
        "stress_score_blended_with_prior",
        "stress_prior_score",
        "stress_prior_weight",
        "stress_prior_age_ms",
        "stress_prior_age_min",
        "stress_prior_source",
        "stress_prior_original_confidence",
        "stress_prior_requires_fresh_physiology",
        "stress_prior_contributes_to_physiology"
    ).forEach(latest::remove)
}

internal fun putLatestPresentationFields(latest: JSONObject, nowMs: Long) {
    val current = HealthMetricsLatest.fromJson(latest, preserveInvalidCurrentVitals = true)
    val heartRatePresentation = HeartRatePresentation.select(current, nowMs)
    latest.put("heart_rate_presentation_label", heartRatePresentation.label)
    latest.put("heart_rate_presentation_visible_text", heartRatePresentation.visibleText)
    latest.put("heart_rate_presentation_title", heartRatePresentation.title)
    latest.put("heart_rate_presentation_content_description", heartRatePresentation.contentDescription)
    latest.put("heart_rate_presentation_state", heartRatePresentation.state)
    heartRatePresentation.reason?.let {
        latest.put("heart_rate_presentation_reason", it)
    } ?: latest.remove("heart_rate_presentation_reason")
    latest.put("heart_rate_presentation_valid_for_ms", ComplicationFreshnessPolicy.HEART_RATE_VALID_MS)
    latest.put(
        "heart_rate_presentation_valid_until_ms",
        ComplicationFreshnessPolicy.validUntilMs(nowMs, ComplicationFreshnessPolicy.HEART_RATE_VALID_MS)
    )
    heartRatePresentation.freshBpm?.let {
        latest.put("heart_rate_presentation_fresh_bpm", it)
    } ?: latest.remove("heart_rate_presentation_fresh_bpm")

    val hrvPresentation = HrvPresentationCopy.select(current, nowMs)
    latest.put("hrv_presentation_line", hrvPresentation.line)
    latest.put("hrv_presentation_state", hrvPresentation.state)
    hrvPresentation.reason?.let {
        latest.put("hrv_presentation_reason", it)
    } ?: latest.remove("hrv_presentation_reason")
    hrvPresentation.freshRmssdMs?.let {
        latest.put("hrv_presentation_fresh_rmssd_ms", it)
    } ?: latest.remove("hrv_presentation_fresh_rmssd_ms")
}

private fun putLatestSampleFreshnessFields(
    latest: JSONObject,
    prefix: String,
    hasCurrentSample: Boolean,
    atMs: Long,
    nowMs: Long,
    staleAfterMs: Long
) {
    latest.remove("${prefix}_age_ms")
    latest.remove("${prefix}_stale_after_ms")
    latest.remove("${prefix}_stale")

    if (!hasCurrentSample || atMs <= 0L) return
    val ageMs = nowMs - atMs
    if (ageMs < 0L) return
    latest.put("${prefix}_age_ms", ageMs)
    latest.put("${prefix}_stale_after_ms", staleAfterMs)
    latest.put("${prefix}_stale", ageMs > staleAfterMs)
}

internal fun JSONObject.optAcceptedHeartRateBaselineSamples(
    key: String = "heart_rate_baseline_samples",
    baselineKey: String = "heart_rate_baseline_bpm"
): Int {
    if (has(key) && !isNull(key)) return optNonNegativeInt(key)
    return if (optAcceptedHeartRateBpmOrNull(baselineKey) != null) 1 else 0
}

internal fun JSONObject.optAcceptedHrvBaselineSamples(
    key: String = "hrv_baseline_samples",
    baselineKey: String = "hrv_baseline_rmssd_ms"
): Int {
    if (has(key) && !isNull(key)) return optNonNegativeInt(key)
    return if (optAcceptedHrvRmssdMsOrNull(baselineKey) != null) 1 else 0
}

internal fun JSONObject.optNonNegativeInt(key: String, default: Int = 0): Int {
    if (!has(key) || isNull(key)) return default
    val value = optDouble(key, Double.NaN).takeIf { it.isFinite() } ?: return default
    val intValue = value.toInt()
    return intValue.takeIf { value == it.toDouble() && it >= 0 } ?: default
}

internal fun JSONObject.putNonNegativeIntOrRemove(key: String, value: Int) {
    if (value >= 0) {
        put(key, value)
    } else {
        remove(key)
    }
}

internal fun Collection<String>.containsHealthServicesDataType(expectedName: String): Boolean {
    val expectedAliases = expectedName.normalizedHealthServicesDataTypeName()
        .healthServicesDataTypeAliases()
    return any { it.normalizedHealthServicesDataTypeName() in expectedAliases }
}

private fun String.normalizedHealthServicesDataTypeName(): String {
    return filter { it.isLetterOrDigit() }.lowercase(Locale.US)
}

private fun String.healthServicesDataTypeAliases(): Set<String> {
    return when (this) {
        "heartrate",
        "heartratebpm" -> setOf("heartrate", "heartratebpm")
        "dailysteps",
        "stepsdaily" -> setOf("dailysteps", "stepsdaily")
        "dailycalories",
        "caloriesdaily" -> setOf("dailycalories", "caloriesdaily")
        "dailydistance",
        "distancedaily" -> setOf("dailydistance", "distancedaily")
        else -> setOf(this)
    }
}

internal data class HrvHeartRateMismatch(
    val reason: String,
    val referenceHeartRateBpm: Double,
    val referenceHeartRateAtMs: Long,
    val referenceHeartRateSource: String?,
    val deltaBpm: Double
)

internal fun putRejectedHrvLatestFields(
    latest: JSONObject,
    rmssdMs: Double?,
    atMs: Long,
    sampleAtMs: Long = atMs,
    source: String? = null,
    reason: String,
    quality: Double?,
    windowMs: Double?,
    windowStartMs: Long? = null,
    windowEndMs: Long? = null,
    meanHeartRateBpm: Double?,
    cleanRrCount: Int,
    rawRrCount: Int,
    rejectedRrCount: Int,
    lowConfidenceRrCount: Int,
    referenceHeartRateBpm: Double? = null,
    referenceHeartRateAtMs: Long = 0L,
    referenceHeartRateSource: String? = null,
    previousRmssdMs: Double? = null,
    previousAtMs: Long = 0L,
    clearAccepted: Boolean = true
) {
    val safeRmssdMs = finiteDoubleOrNull(rmssdMs)
    val safeQuality = hrvQualityDiagnosticOrNull(quality)
    val safeWindowMs = hrvWindowMsDiagnosticOrNull(windowMs)
    val safeWindowEndMs = hrvWindowEndMsDiagnosticOrNull(windowEndMs)
        ?: hrvWindowEndMsDiagnosticOrNull(sampleAtMs)
    val safeWindowStartMs = hrvWindowStartMsDiagnosticOrNull(
        windowStartMs ?: safeWindowEndMs?.let { hrvWindowStartMsFromEndAndDuration(it, safeWindowMs) },
        safeWindowEndMs
    )
    val safeMeanHeartRateBpm = hrvMeanHeartRateDiagnosticOrNull(meanHeartRateBpm)
    val safeReferenceHeartRateBpm = hrvMeanHeartRateDiagnosticOrNull(referenceHeartRateBpm)
    val safeReferenceHeartRateSource = referenceHeartRateSource?.trim()?.takeIf { it.isNotEmpty() }
    val safePreviousRmssdMs = finiteDoubleOrNull(previousRmssdMs)
    if (clearAccepted) {
        latest.put("hrv_sample_quality", reason)
        latest.remove("hrv_rmssd_ms")
        latest.remove("hrv_at_ms")
        latest.remove("hrv_source")
        latest.remove("hrv_quality")
        latest.remove("hrv_window_ms")
        latest.remove("hrv_window_start_ms")
        latest.remove("hrv_window_end_ms")
        latest.remove("hrv_mean_heart_rate_bpm")
        latest.remove("hrv_sdnn_ms")
        latest.remove("hrv_pnn50_pct")
        latest.remove("hrv_1m_avg_ms")
        latest.remove("hrv_5m_avg_ms")
        latest.remove("hrv_trend_ms_per_min")
        latest.put("hrv_1m_samples", 0)
        latest.put("hrv_5m_samples", 0)
        latest.put("hrv_clean_rr_count", 0)
        latest.put("hrv_raw_rr_count", 0)
        latest.put("hrv_rejected_rr_count", 0)
        latest.put("hrv_low_confidence_rr_count", 0)
    }
    safeRmssdMs?.let { latest.put("hrv_rmssd_rejected_ms", it) } ?: latest.remove("hrv_rmssd_rejected_ms")
    latest.put("hrv_rmssd_rejected_at_ms", atMs)
    if (sampleAtMs > 0L) {
        latest.put("hrv_rmssd_rejected_sample_at_ms", sampleAtMs)
    } else {
        latest.remove("hrv_rmssd_rejected_sample_at_ms")
    }
    source?.trim()?.takeIf { it.isNotEmpty() }
        ?.let { latest.put("hrv_rmssd_rejected_source", it) }
        ?: latest.remove("hrv_rmssd_rejected_source")
    latest.put("hrv_rmssd_rejected_reason", reason)
    safeQuality?.let { latest.put("hrv_rmssd_rejected_quality", it) } ?: latest.remove("hrv_rmssd_rejected_quality")
    safeWindowMs?.let { latest.put("hrv_rmssd_rejected_window_ms", it) } ?: latest.remove("hrv_rmssd_rejected_window_ms")
    safeWindowStartMs?.let { latest.put("hrv_rmssd_rejected_window_start_ms", it) }
        ?: latest.remove("hrv_rmssd_rejected_window_start_ms")
    safeWindowEndMs?.let { latest.put("hrv_rmssd_rejected_window_end_ms", it) }
        ?: latest.remove("hrv_rmssd_rejected_window_end_ms")
    safeMeanHeartRateBpm?.let { latest.put("hrv_rmssd_rejected_mean_heart_rate_bpm", it) }
        ?: latest.remove("hrv_rmssd_rejected_mean_heart_rate_bpm")
    latest.putNonNegativeIntOrRemove("hrv_rmssd_rejected_clean_rr_count", cleanRrCount)
    latest.putNonNegativeIntOrRemove("hrv_rmssd_rejected_raw_rr_count", rawRrCount)
    latest.putNonNegativeIntOrRemove("hrv_rmssd_rejected_rr_count", rejectedRrCount)
    latest.putNonNegativeIntOrRemove("hrv_rmssd_rejected_low_confidence_rr_count", lowConfidenceRrCount)
    safeReferenceHeartRateBpm?.let { latest.put("hrv_rmssd_rejected_reference_heart_rate_bpm", it) }
        ?: latest.remove("hrv_rmssd_rejected_reference_heart_rate_bpm")
    if (safeReferenceHeartRateBpm != null && referenceHeartRateAtMs > 0L) {
        latest.put("hrv_rmssd_rejected_reference_heart_rate_at_ms", referenceHeartRateAtMs)
    } else {
        latest.remove("hrv_rmssd_rejected_reference_heart_rate_at_ms")
    }
    if (safeReferenceHeartRateBpm != null && safeReferenceHeartRateSource != null) {
        latest.put("hrv_rmssd_rejected_reference_heart_rate_source", safeReferenceHeartRateSource)
    } else {
        latest.remove("hrv_rmssd_rejected_reference_heart_rate_source")
    }
    safePreviousRmssdMs?.let { latest.put("hrv_rmssd_rejected_previous_ms", it) }
        ?: latest.remove("hrv_rmssd_rejected_previous_ms")
    if (safePreviousRmssdMs != null && previousAtMs > 0L) {
        latest.put("hrv_rmssd_rejected_previous_at_ms", previousAtMs)
    } else {
        latest.remove("hrv_rmssd_rejected_previous_at_ms")
    }
}

internal fun putAcceptedHrvLatestCountFields(
    latest: JSONObject,
    cleanRrCount: Int,
    rawRrCount: Int,
    rejectedRrCount: Int,
    lowConfidenceRrCount: Int
) {
    latest.putNonNegativeIntOrRemove("hrv_clean_rr_count", cleanRrCount)
    latest.putNonNegativeIntOrRemove("hrv_raw_rr_count", rawRrCount)
    latest.putNonNegativeIntOrRemove("hrv_rejected_rr_count", rejectedRrCount)
    latest.putNonNegativeIntOrRemove("hrv_low_confidence_rr_count", lowConfidenceRrCount)
}

internal fun hrvHeartRateMismatch(
    latest: JSONObject,
    hrvAtMs: Long,
    meanHeartRateBpm: Double?
): HrvHeartRateMismatch? {
    val hrvMean = meanHeartRateBpm?.takeIf { it.isFinite() && HealthMetricsMath.isPlausibleHeartRateBpm(it) }
        ?: return null
    if (!hasHeartRateEvidenceProvenance(
            heartRateAvailable = latest.optBoolean("heart_rate_available", false),
            heartRateSource = latest.optLatestCleanString("heart_rate_source")
        )
    ) return null
    val referenceSource = latest.optLatestCleanString("heart_rate_source")
    if (!heartRateReferenceCanRejectHrv(referenceSource)) {
        return null
    }
    val sampleQuality = latest.optLatestCleanString("heart_rate_sample_quality")
    if (sampleQuality != null && acceptedSampleQualityOrNull(sampleQuality) == null) return null
    val referenceHr = latest.optLatestDoubleOrNull("heart_rate_bpm")
        ?.takeIf { HealthMetricsMath.isPlausibleHeartRateBpm(it) }
        ?: return null
    val referenceAtMs = latest.optNonNegativeLongOrNull("heart_rate_at_ms")?.takeIf { it > 0L }
        ?: return null
    return hrvHeartRateMismatchAgainstReference(
        hrvAtMs = hrvAtMs,
        meanHeartRateBpm = hrvMean,
        referenceHeartRateBpm = referenceHr,
        referenceHeartRateAtMs = referenceAtMs,
        referenceHeartRateSource = referenceSource
    )
}

internal fun acceptedHrvHeartRateMismatch(
    latest: JSONObject,
    referenceHeartRateBpm: Double,
    referenceHeartRateAtMs: Long,
    referenceHeartRateSource: String? = null
): HrvHeartRateMismatch? {
    if (!heartRateReferenceCanRejectHrv(referenceHeartRateSource)) return null
    val hrvSource = latest.optLatestCleanString("hrv_source")
    if (!hasHrvEvidenceProvenance(latest.optBoolean("hrv_available", false), hrvSource)) return null
    val sampleQuality = latest.optLatestCleanString("hrv_sample_quality")
    if (sampleQuality != null && acceptedSampleQualityOrNull(sampleQuality) == null) return null
    latest.optAcceptedHrvRmssdMsOrNull("hrv_rmssd_ms") ?: return null
    val hrvAtMs = latest.optNonNegativeLongOrNull("hrv_at_ms")?.takeIf { it > 0L }
        ?: return null
    val hrvMean = hrvMeanHeartRateDiagnosticOrNull(latest.optLatestDoubleOrNull("hrv_mean_heart_rate_bpm"))
        ?: return null
    return hrvHeartRateMismatchAgainstReference(
        hrvAtMs = hrvAtMs,
        meanHeartRateBpm = hrvMean,
        referenceHeartRateBpm = referenceHeartRateBpm,
        referenceHeartRateAtMs = referenceHeartRateAtMs,
        referenceHeartRateSource = referenceHeartRateSource
    )
}

internal fun heartRateReferenceCanRejectHrv(heartRateSource: String?): Boolean {
    return when (heartRateSource?.trim()) {
        HEART_RATE_SOURCE_RAW_HEART_BEAT -> false
        HEART_RATE_SOURCE_HEALTH_SERVICES_MEASURE,
        HEART_RATE_SOURCE_HEALTH_SERVICES_LEGACY,
        HEART_RATE_SOURCE_HEALTH_SERVICES_PASSIVE,
        SAMSUNG_HEALTH_SENSOR_HEART_RATE_SOURCE,
        HEART_RATE_SOURCE_RAW_HEART_RATE -> true
        else -> false
    }
}

private fun hrvHeartRateMismatchAgainstReference(
    hrvAtMs: Long,
    meanHeartRateBpm: Double,
    referenceHeartRateBpm: Double,
    referenceHeartRateAtMs: Long,
    referenceHeartRateSource: String?
): HrvHeartRateMismatch? {
    val hrvMean = hrvMeanHeartRateDiagnosticOrNull(meanHeartRateBpm) ?: return null
    val referenceHr = acceptedHeartRateBpmOrNull(referenceHeartRateBpm) ?: return null
    if (!isHeartRateFreshNearHrv(referenceHeartRateAtMs, hrvAtMs)) return null

    val delta = abs(hrvMean - referenceHr)
    val relativeDelta = delta / minOf(hrvMean, referenceHr).coerceAtLeast(40.0)
    return if (
        delta >= HRV_HEART_RATE_MISMATCH_MIN_DELTA_BPM &&
        relativeDelta >= HRV_HEART_RATE_MISMATCH_MIN_RATIO
    ) {
        HrvHeartRateMismatch(
            reason = HRV_HEART_RATE_MISMATCH_REASON,
            referenceHeartRateBpm = referenceHr,
            referenceHeartRateAtMs = referenceHeartRateAtMs,
            referenceHeartRateSource = referenceHeartRateSource?.trim()?.takeIf { it.isNotEmpty() },
            deltaBpm = delta
        )
    } else {
        null
    }
}

internal fun isHeartRateFreshNearHrv(referenceAtMs: Long, hrvAtMs: Long): Boolean {
    if (referenceAtMs <= 0L || hrvAtMs <= 0L) return false
    return abs(referenceAtMs - hrvAtMs) <= HealthSignalFreshness.HEART_RATE_MS
}

internal fun hrvRmssdRejectionReason(
    atMs: Long,
    nowMs: Long,
    latestAcceptedAtMs: Long = 0L
): String? {
    val timestampRejectionReason = HealthMetricsMath.sampleTimestampRejectionReason(atMs, nowMs)
    if (timestampRejectionReason != null) return timestampRejectionReason
    if (latestAcceptedAtMs > 0L && atMs < latestAcceptedAtMs) return "out_of_order_timestamp"
    return null
}

private fun JSONObject.latestAcceptedHrvAtMsOrNull(): Long? {
    if (!hasHrvEvidenceProvenance(optBoolean("hrv_available", false), optLatestCleanString("hrv_source"))) {
        return null
    }
    if (!sampleQualityAllowsAcceptedCurrentSample(optLatestCleanString("hrv_sample_quality"))) {
        return null
    }
    optAcceptedHrvRmssdMsOrNull("hrv_rmssd_ms") ?: return null
    return optNonNegativeLongOrNull("hrv_at_ms")?.takeIf { it > 0L }
}

internal fun JSONObject.hasClearableAcceptedHrvLatestFields(): Boolean {
    if (CLEARABLE_ACCEPTED_HRV_LATEST_FIELDS.any { has(it) && !isNull(it) }) return true
    return optNonNegativeInt("hrv_1m_samples") > 0 ||
        optNonNegativeInt("hrv_5m_samples") > 0 ||
        optNonNegativeInt("hrv_clean_rr_count") > 0 ||
        optNonNegativeInt("hrv_raw_rr_count") > 0 ||
        optNonNegativeInt("hrv_rejected_rr_count") > 0 ||
        optNonNegativeInt("hrv_low_confidence_rr_count") > 0
}

internal data class HrvRejectedWindowTimingDecision(
    val reason: String,
    val decisionAtMs: Long,
    val clearAccepted: Boolean,
    val previousRmssdMs: Double?,
    val previousAtMs: Long
)

internal fun hrvRejectedWindowTimingDecision(
    atMs: Long,
    receivedAtMs: Long,
    reason: String,
    latestBefore: JSONObject
): HrvRejectedWindowTimingDecision {
    val latestAcceptedAtMs = latestBefore.latestAcceptedHrvAtMsOrNull() ?: 0L
    val finalReason = hrvRmssdRejectionReason(
        atMs = atMs,
        nowMs = receivedAtMs,
        latestAcceptedAtMs = latestAcceptedAtMs
    ) ?: reason
    val previousAcceptedRmssdMs = latestBefore.optAcceptedHrvRmssdMsOrNull("hrv_rmssd_ms")
    val keepAccepted = hrvRejectionKeepsAccepted(finalReason) &&
        latestAcceptedAtMs > 0L &&
        previousAcceptedRmssdMs != null
    val clearAccepted = latestBefore.hasClearableAcceptedHrvLatestFields() && !keepAccepted
    val previousAtMs = if (keepAccepted) {
        latestAcceptedAtMs
    } else {
        0L
    }
    return HrvRejectedWindowTimingDecision(
        reason = finalReason,
        decisionAtMs = healthSignalDecisionTimestamp(atMs, receivedAtMs, finalReason),
        clearAccepted = clearAccepted,
        previousRmssdMs = previousAcceptedRmssdMs.takeIf { keepAccepted },
        previousAtMs = previousAtMs
    )
}

internal fun hrvRejectionKeepsAccepted(reason: String): Boolean {
    return reason in HRV_SOFT_REJECTIONS_KEEP_ACCEPTED
}

internal fun hrvRejectionClearsAccepted(reason: String, latestBefore: JSONObject): Boolean {
    if (!latestBefore.hasClearableAcceptedHrvLatestFields()) return false
    val previousAtMs = latestBefore.latestAcceptedHrvAtMsOrNull() ?: 0L
    val previousRmssdMs = latestBefore.optAcceptedHrvRmssdMsOrNull("hrv_rmssd_ms")
    return !(hrvRejectionKeepsAccepted(reason) && previousAtMs > 0L && previousRmssdMs != null)
}

internal fun hrvRmssdValueRejectionReason(rmssdMs: Double): String? {
    if (!rmssdMs.isFinite()) return "non_finite_value"
    if (!HealthMetricsMath.isPlausibleHrvRmssdMs(rmssdMs)) return "outside_plausible_range"
    return null
}

internal fun rejectedHrvRmssdMarksHrvAvailable(reason: String, latestBefore: JSONObject): Boolean {
    return when (reason) {
        "missing_timestamp",
        "future_timestamp" -> latestBefore.optBoolean("hrv_available", false)
        else -> true
    }
}

internal fun putCapabilitySnapshotLatestFields(latest: JSONObject, snapshot: HealthCapabilitySnapshot) {
    latest.put("health_capabilities_at_ms", snapshot.atMs)
    snapshot.watchManufacturer?.takeIf { it.isNotBlank() }?.let { latest.put("watch_manufacturer", it) }
    snapshot.watchBrand?.takeIf { it.isNotBlank() }?.let { latest.put("watch_brand", it) }
    snapshot.watchModel?.takeIf { it.isNotBlank() }?.let { latest.put("watch_model", it) }
    snapshot.watchDevice?.takeIf { it.isNotBlank() }?.let { latest.put("watch_device", it) }
    snapshot.androidSdkInt?.takeIf { it > 0 }?.let { latest.put("android_sdk_int", it) }
    snapshot.appTargetSdkInt?.takeIf { it > 0 }?.let { latest.put("app_target_sdk_int", it) }
    if (snapshot.source == SAMSUNG_HEALTH_SENSOR_CAPABILITY_SOURCE) {
        val sortedTypes = snapshot.samsungTrackerTypes.sorted()
        val sortedStartedTypes = snapshot.samsungStartedTrackerTypes.sorted()
        val sortedSdkTrackerTypes = snapshot.samsungSdkTrackerTypes.sorted()
        val sortedSdkValueKeys = snapshot.samsungSdkValueKeys.sorted()
        val sortedHeartRateContinuousValueKeys = snapshot.samsungHeartRateContinuousValueKeys.sorted()
        val sortedEdaContinuousValueKeys = snapshot.samsungEdaContinuousValueKeys.sorted()
        latest.put("samsung_health_sensor_core_permissions", JSONArray(snapshot.samsungCorePermissions.sorted()))
        latest.put(
            "samsung_health_sensor_advanced_permissions",
            JSONArray(snapshot.samsungAdvancedPermissions.sorted())
        )
        latest.put(
            "samsung_health_sensor_missing_core_permissions",
            JSONArray(snapshot.samsungMissingCorePermissions.sorted())
        )
        latest.put(
            "samsung_health_sensor_missing_advanced_permissions",
            JSONArray(snapshot.samsungMissingAdvancedPermissions.sorted())
        )
        snapshot.samsungSdkAvailable?.let { latest.put("samsung_health_sensor_sdk_available", it) }
            ?: latest.remove("samsung_health_sensor_sdk_available")
        snapshot.samsungPlatformConnected?.let { latest.put("samsung_health_platform_connected", it) }
            ?: latest.remove("samsung_health_platform_connected")
        snapshot.samsungConnectionErrorCode?.let { latest.put("samsung_health_connection_error_code", it) }
            ?: latest.remove("samsung_health_connection_error_code")
        snapshot.samsungConnectionErrorName?.takeIf { it.isNotBlank() }
            ?.let { latest.put("samsung_health_connection_error_name", it) }
            ?: latest.remove("samsung_health_connection_error_name")
        snapshot.samsungConnectionResolutionAvailable
            ?.let { latest.put("samsung_health_connection_resolution_available", it) }
            ?: latest.remove("samsung_health_connection_resolution_available")
        latest.put("samsung_health_sensor_tracker_types", JSONArray(sortedTypes))
        latest.put("samsung_health_sensor_started_tracker_types", JSONArray(sortedStartedTypes))
        latest.put("samsung_health_sensor_tracker_start_errors", JSONArray(snapshot.samsungTrackerStartErrors.sorted()))
        latest.put("samsung_health_sensor_sdk_tracker_types", JSONArray(sortedSdkTrackerTypes))
        latest.put("samsung_health_sensor_sdk_value_keys", JSONArray(sortedSdkValueKeys))
        latest.put("samsung_heart_rate_continuous_value_keys", JSONArray(sortedHeartRateContinuousValueKeys))
        latest.put("samsung_eda_continuous_value_keys", JSONArray(sortedEdaContinuousValueKeys))
        latest.put("samsung_heart_rate_ibi_supported", sortedTypes.contains("HEART_RATE_CONTINUOUS"))
        latest.put("samsung_heart_rate_tracker_started", sortedStartedTypes.contains("HEART_RATE_CONTINUOUS"))
        latest.put("samsung_ppg_continuous_supported", sortedTypes.contains("PPG_CONTINUOUS"))
        latest.put("samsung_eda_continuous_supported", sortedTypes.contains("EDA_CONTINUOUS"))
        latest.put("samsung_eda_tracker_started", sortedStartedTypes.contains("EDA_CONTINUOUS"))
        latest.put("samsung_mf_bia_on_demand_supported", sortedTypes.contains("MF_BIA_ON_DEMAND"))
    }
    if (snapshot.error.isNullOrBlank()) {
        when (snapshot.source) {
            "health_services_measure" -> {
                latest.put("health_services_measure_data_types", JSONArray(snapshot.measureDataTypes.sorted()))
                latest.put(
                    "heart_rate_measure_supported",
                    snapshot.measureDataTypes.containsHealthServicesDataType("HeartRate")
                )
            }
            "health_services_passive" -> {
                latest.put("health_services_passive_data_types", JSONArray(snapshot.passiveDataTypes.sorted()))
                latest.put(
                    "heart_rate_passive_supported",
                    snapshot.passiveDataTypes.containsHealthServicesDataType("HeartRate")
                )
                latest.put(
                    "daily_steps_supported",
                    snapshot.passiveDataTypes.containsHealthServicesDataType("DailySteps")
                )
                latest.put(
                    "daily_calories_supported",
                    snapshot.passiveDataTypes.containsHealthServicesDataType("DailyCalories")
                )
                latest.put(
                    "daily_distance_supported",
                    snapshot.passiveDataTypes.containsHealthServicesDataType("DailyDistance")
                )
            }
            SAMSUNG_HEALTH_SENSOR_CAPABILITY_SOURCE -> {
                Unit
            }
        }
    }
    if (snapshot.error.isNullOrBlank() && snapshot.source == "android_sensor_manager") {
        latest.put("android_sensor_capabilities_at_ms", snapshot.atMs)
        snapshot.sensors.forEach { sensor ->
            when (sensor.key) {
                "heart_beat" -> {
                    latest.put("raw_heart_beat_sensor_available", true)
                    latest.put("raw_heart_beat_sensor_name", sensor.name)
                }
                "heart_rate" -> {
                    latest.put("raw_heart_rate_sensor_available", true)
                    latest.put("raw_heart_rate_sensor_name", sensor.name)
                }
            }
        }
        if (snapshot.sensors.none { it.key == "heart_beat" }) {
            latest.put("raw_heart_beat_sensor_available", false)
            latest.remove("raw_heart_beat_sensor_name")
            if (androidRawHeartbeatCapabilityOwnsPrimaryHrv(latest)) {
                latest.put("hrv_available", false)
                putAvailabilityDiagnosticLatestFields(
                    latest = latest,
                    metric = "hrv_rmssd",
                    atMs = snapshot.atMs,
                    source = "android_sensor_manager",
                    reason = "sensor unavailable"
                )
                clearAcceptedHrvLatestFields(latest)
            }
        }
        if (snapshot.sensors.none { it.key == "heart_rate" }) {
            latest.put("raw_heart_rate_sensor_available", false)
            latest.remove("raw_heart_rate_sensor_name")
        }
    }
    snapshot.error
        ?.takeIf { it.isNotBlank() }
        ?.let { latest.put("health_capabilities_error", it) }
        ?: latest.remove("health_capabilities_error")
}

private fun androidRawHeartbeatCapabilityOwnsPrimaryHrv(latest: JSONObject): Boolean {
    val currentSource = latest.optLatestCleanString("hrv_source")
    return currentSource == null || currentSource == HEART_RATE_SOURCE_RAW_HEART_BEAT
}

internal fun clearAcceptedHeartRateLatestFields(latest: JSONObject) {
    latest.remove("heart_rate_bpm")
    latest.remove("heart_rate_at_ms")
    latest.remove("heart_rate_source")
    latest.remove("heart_rate_accuracy")
    latest.put("heart_rate_sample_quality", "unavailable")
    latest.remove("heart_rate_1m_avg_bpm")
    latest.remove("heart_rate_5m_avg_bpm")
    latest.remove("heart_rate_trend_bpm_per_min")
    latest.put("heart_rate_1m_samples", 0)
    latest.put("heart_rate_5m_samples", 0)
}

internal fun clearAcceptedPassiveHeartRateLatestFields(latest: JSONObject): Boolean {
    if (latest.optLatestCleanString("heart_rate_source") != HEART_RATE_SOURCE_HEALTH_SERVICES_PASSIVE) {
        return false
    }
    latest.put("heart_rate_available", false)
    clearAcceptedHeartRateLatestFields(latest)
    return true
}

internal fun clearAcceptedMeasureHeartRateLatestFields(latest: JSONObject): Boolean {
    val currentSource = latest.optLatestCleanString("heart_rate_source")
    if (currentSource != null && currentSource != HEART_RATE_SOURCE_HEALTH_SERVICES_MEASURE) {
        return false
    }
    latest.put("heart_rate_available", false)
    clearAcceptedHeartRateLatestFields(latest)
    return true
}

internal fun clearAcceptedHeartRateForAvailabilitySourceLatestFields(
    latest: JSONObject,
    source: String
): Boolean {
    val normalized = source.trim()
    return when (normalized) {
        "",
        HEART_RATE_SOURCE_HEALTH_SERVICES_MEASURE,
        HEART_RATE_SOURCE_HEALTH_SERVICES_LEGACY -> clearAcceptedMeasureHeartRateLatestFields(latest)
        HEART_RATE_SOURCE_RAW_HEART_RATE,
        HEART_RATE_SOURCE_RAW_HEART_BEAT,
        SAMSUNG_HEALTH_SENSOR_HEART_RATE_SOURCE -> clearAcceptedMatchingHeartRateSourceLatestFields(latest, normalized)
        else -> false
    }
}

private fun clearAcceptedMatchingHeartRateSourceLatestFields(latest: JSONObject, source: String): Boolean {
    if (latest.optLatestCleanString("heart_rate_source") != source) return false
    latest.put("heart_rate_available", false)
    clearAcceptedHeartRateLatestFields(latest)
    return true
}

private fun JSONArray.containsString(value: String): Boolean {
    for (index in 0 until length()) {
        if (optString(index) == value) return true
    }
    return false
}

private fun samsungRawSensorRegistrationBlocker(registered: Boolean, requiredPermission: String?): String? {
    if (registered) return null
    val permission = requiredPermission?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return when (permission) {
        "com.samsung.permission.SSENSOR" -> "requires_samsung_signature_ssensor_permission"
        else -> "requires_${permission.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "_").trim('_')}"
    }
}

internal fun putAcceptedHeartRateAvailabilityFields(latest: JSONObject, source: String, atMs: Long? = null) {
    latest.put("heart_rate_available", true)
    when (source) {
        HEART_RATE_SOURCE_HEALTH_SERVICES_MEASURE -> {
            latest.put("heart_rate_measure_available", true)
            putAcceptedAvailabilityDiagnosticLatestFields(latest, "heart_rate", atMs, source)
        }
        HEART_RATE_SOURCE_HEALTH_SERVICES_PASSIVE -> {
            latest.put("passive_heart_rate_available", true)
            putAcceptedAvailabilityDiagnosticLatestFields(latest, "passive_heart_rate", atMs, source)
        }
        else -> putAcceptedAvailabilityDiagnosticLatestFields(latest, "heart_rate", atMs, source)
    }
}

internal fun putAcceptedAvailabilityDiagnosticLatestFields(
    latest: JSONObject,
    metric: String,
    atMs: Long?,
    source: String
) {
    val sampleAtMs = atMs?.takeIf { it > 0L } ?: return
    putAvailabilityDiagnosticLatestFields(
        latest = latest,
        metric = metric,
        atMs = sampleAtMs,
        source = source,
        reason = "sample accepted"
    )
}

internal fun putAvailabilityDiagnosticLatestFields(
    latest: JSONObject,
    metric: String,
    atMs: Long,
    source: String,
    reason: String?
) {
    val prefix = when (metric) {
        "heart_rate" -> "heart_rate"
        "hrv_rmssd" -> "hrv"
        METRIC_EDA -> METRIC_EDA
        "passive_heart_rate" -> "passive_heart_rate"
        "passive_activity" -> "passive_activity"
        "daily_metrics" -> "daily_metrics"
        else -> return
    }
    latest.put("${prefix}_availability_at_ms", atMs)
    source.trim().takeIf { it.isNotEmpty() }
        ?.let { latest.put("${prefix}_availability_source", it) }
        ?: latest.remove("${prefix}_availability_source")
    reason?.trim()?.takeIf { it.isNotEmpty() }
        ?.let { latest.put("${prefix}_availability_reason", it) }
        ?: latest.remove("${prefix}_availability_reason")
}

internal fun rejectedHeartRateClearsContactDependentVitals(reason: String): Boolean {
    return reason == "no_sensor_contact"
}

internal fun rejectedHeartRateClearsAcceptedHeartRate(reason: String): Boolean {
    return reason == "no_sensor_contact" ||
        reason == "low_accuracy" ||
        reason == "unreliable_accuracy"
}

internal fun rejectedHeartRateClearsContactDependentVitalsForSample(
    reason: String,
    duplicateDecision: HeartRateDuplicateDecision
): Boolean {
    return duplicateDecision == HeartRateDuplicateDecision.Accept &&
        rejectedHeartRateClearsContactDependentVitals(reason)
}

internal fun rejectedHeartRateClearsAcceptedHeartRateForSample(
    reason: String,
    duplicateDecision: HeartRateDuplicateDecision
): Boolean {
    return duplicateDecision == HeartRateDuplicateDecision.Accept &&
        rejectedHeartRateClearsAcceptedHeartRate(reason)
}

internal fun rejectedHeartRateMarksCurrentSampleRejected(
    duplicateDecision: HeartRateDuplicateDecision
): Boolean {
    return duplicateDecision == HeartRateDuplicateDecision.Accept
}

internal fun rejectedHeartRateBpmDiagnosticOrNull(bpm: Double?, reason: String?): Double? {
    if (reason?.trim()?.equals("no_sensor_contact", ignoreCase = true) == true) return null
    return bpm?.takeIf { it.isFinite() }
}

internal enum class HeartRateDuplicateDecision {
    Accept,
    Drop,
    UpgradeSource
}

internal fun heartRateSourcePriority(source: String?): Int {
    return when (source?.trim()) {
        HEART_RATE_SOURCE_HEALTH_SERVICES_MEASURE -> 5
        HEART_RATE_SOURCE_HEALTH_SERVICES_LEGACY -> 4
        SAMSUNG_HEALTH_SENSOR_HEART_RATE_SOURCE -> 4
        HEART_RATE_SOURCE_HEALTH_SERVICES_PASSIVE -> 3
        HEART_RATE_SOURCE_RAW_HEART_RATE -> 2
        HEART_RATE_SOURCE_RAW_HEART_BEAT -> 1
        else -> 0
    }
}

internal fun heartRateDuplicateDecision(
    bpm: Double,
    atMs: Long,
    source: String?,
    previousBpm: Double?,
    previousAtMs: Long,
    previousSource: String?
): HeartRateDuplicateDecision {
    if (!HealthMetricsMath.isDuplicateHeartRateSample(bpm, atMs, previousBpm, previousAtMs)) {
        return HeartRateDuplicateDecision.Accept
    }
    return if (heartRateSourcePriority(source) > heartRateSourcePriority(previousSource)) {
        HeartRateDuplicateDecision.UpgradeSource
    } else {
        HeartRateDuplicateDecision.Drop
    }
}

internal fun heartRateDuplicateShouldDropWithoutDiagnostics(
    duplicateDecision: HeartRateDuplicateDecision,
    quality: HeartRateSampleQuality
): Boolean {
    return duplicateDecision == HeartRateDuplicateDecision.Drop && quality.accepted
}

internal fun lowerPriorityFreshHeartRateSourceReason(
    quality: HeartRateSampleQuality,
    atMs: Long,
    source: String?,
    previousBpm: Double?,
    previousAtMs: Long,
    previousSource: String?,
    nowMs: Long
): String? {
    if (!quality.accepted) return null
    return lowerPriorityFreshAcceptedHeartRateSourceReason(
        atMs = atMs,
        source = source,
        previousBpm = previousBpm,
        previousAtMs = previousAtMs,
        previousSource = previousSource,
        nowMs = nowMs
    )
}

internal fun lowerPriorityFreshAcceptedHeartRateSourceReason(
    atMs: Long,
    source: String?,
    previousBpm: Double?,
    previousAtMs: Long,
    previousSource: String?,
    nowMs: Long
): String? {
    if (acceptedHeartRateBpmOrNull(previousBpm) == null) return null
    if (HealthMetricsMath.sampleTimestampRejectionReason(atMs, nowMs) != null) return null
    if (previousAtMs <= 0L || atMs < previousAtMs) return null
    if (!HealthSignalFreshness.isHeartRateFresh(previousAtMs, nowMs)) return null
    if (heartRateSourcePriority(source) >= heartRateSourcePriority(previousSource)) return null
    return "lower_priority_fresh_source"
}

internal fun clearAcceptedContactDependentVitalsLatestFields(latest: JSONObject) {
    latest.put("heart_rate_measure_available", false)
    latest.put("passive_heart_rate_available", false)
    latest.put("heart_rate_available", false)
    clearAcceptedHeartRateLatestFields(latest)
    latest.put("hrv_available", false)
    clearAcceptedHrvLatestFields(latest)
}

internal fun heartRateAvailabilityClearsAllAcceptedSamples(source: String, reason: String?): Boolean {
    val normalizedReason = reason.orEmpty().uppercase(Locale.US)
    return source == HEART_RATE_SOURCE_PERMISSION ||
        normalizedReason == "PERMISSION LOST" ||
        "UNAVAILABLE_DEVICE_OFF_BODY" in normalizedReason ||
        "DEVICE_OFF_BODY" in normalizedReason
}

internal data class HeartRateAvailabilitySideEffects(
    val clearAcceptedHeartRateMemory: Boolean,
    val clearAcceptedHrvMemory: Boolean
)

internal fun heartRateAvailabilityAffectsMeasureSource(source: String): Boolean {
    val normalized = source.trim()
    return normalized.isEmpty() ||
        normalized == HEART_RATE_SOURCE_HEALTH_SERVICES_MEASURE ||
        normalized == HEART_RATE_SOURCE_HEALTH_SERVICES_LEGACY ||
        normalized == HEART_RATE_SOURCE_PERMISSION
}

internal fun putHeartRateAvailabilityLatestFields(
    latest: JSONObject,
    available: Boolean,
    source: String,
    reason: String?
): HeartRateAvailabilitySideEffects {
    val affectsMeasure = heartRateAvailabilityAffectsMeasureSource(source)
    if (affectsMeasure) {
        latest.put("heart_rate_measure_available", available)
    }
    if (!available) {
        if (heartRateAvailabilityClearsAllAcceptedSamples(source, reason)) {
            clearAcceptedContactDependentVitalsLatestFields(latest)
            return HeartRateAvailabilitySideEffects(
                clearAcceptedHeartRateMemory = true,
                clearAcceptedHrvMemory = true
            )
        }
        if (clearAcceptedHeartRateForAvailabilitySourceLatestFields(latest, source)) {
            return HeartRateAvailabilitySideEffects(
                clearAcceptedHeartRateMemory = true,
                clearAcceptedHrvMemory = false
            )
        }
    } else if (affectsMeasure) {
        latest.put("heart_rate_available", true)
    }
    return HeartRateAvailabilitySideEffects(
        clearAcceptedHeartRateMemory = false,
        clearAcceptedHrvMemory = false
    )
}

internal fun putPassiveHeartRateAvailabilityLatestFields(
    latest: JSONObject,
    available: Boolean,
    source: String,
    reason: String?
): HeartRateAvailabilitySideEffects {
    latest.put("passive_heart_rate_available", available)
    if (!available) {
        if (heartRateAvailabilityClearsAllAcceptedSamples(source, reason)) {
            clearAcceptedContactDependentVitalsLatestFields(latest)
            return HeartRateAvailabilitySideEffects(
                clearAcceptedHeartRateMemory = true,
                clearAcceptedHrvMemory = true
            )
        }
        if (clearAcceptedPassiveHeartRateLatestFields(latest)) {
            return HeartRateAvailabilitySideEffects(
                clearAcceptedHeartRateMemory = true,
                clearAcceptedHrvMemory = false
            )
        }
    }
    return HeartRateAvailabilitySideEffects(
        clearAcceptedHeartRateMemory = false,
        clearAcceptedHrvMemory = false
    )
}

internal fun putRejectedHeartRateLatestFields(
    latest: JSONObject,
    bpm: Double,
    atMs: Long,
    sampleAtMs: Long = atMs,
    source: String,
    accuracy: String?,
    quality: HeartRateSampleQuality,
    markCurrentSampleRejected: Boolean = true
) {
    if (markCurrentSampleRejected) {
        latest.put("heart_rate_sample_quality", "rejected")
    }
    val rejectedBpm = rejectedHeartRateBpmDiagnosticOrNull(bpm, quality.reason)
    if (rejectedBpm != null) {
        latest.put("heart_rate_rejected_bpm", rejectedBpm)
    } else {
        latest.remove("heart_rate_rejected_bpm")
    }
    latest.put("heart_rate_rejected_at_ms", atMs)
    if (sampleAtMs > 0L) {
        latest.put("heart_rate_rejected_sample_at_ms", sampleAtMs)
    } else {
        latest.remove("heart_rate_rejected_sample_at_ms")
    }
    if (source.isNotBlank()) {
        latest.put("heart_rate_rejected_source", source)
    } else {
        latest.remove("heart_rate_rejected_source")
    }
    if (!accuracy.isNullOrBlank()) {
        latest.put("heart_rate_rejected_accuracy", accuracy)
    } else {
        latest.remove("heart_rate_rejected_accuracy")
    }
    latest.put("heart_rate_rejected_reason", quality.reason)
    quality.previousBpm?.let { latest.put("heart_rate_rejected_previous_bpm", it) }
        ?: latest.remove("heart_rate_rejected_previous_bpm")
    if (quality.previousAtMs > 0L) {
        latest.put("heart_rate_rejected_previous_at_ms", quality.previousAtMs)
    } else {
        latest.remove("heart_rate_rejected_previous_at_ms")
    }
    quality.elapsedMs?.let { latest.put("heart_rate_rejected_elapsed_ms", it) }
        ?: latest.remove("heart_rate_rejected_elapsed_ms")
}

internal fun clearAcceptedHrvLatestFields(latest: JSONObject) {
    latest.remove("hrv_rmssd_ms")
    latest.remove("hrv_at_ms")
    latest.remove("hrv_source")
    latest.remove("hrv_quality")
    latest.remove("hrv_window_ms")
    latest.remove("hrv_window_start_ms")
    latest.remove("hrv_window_end_ms")
    latest.remove("hrv_mean_heart_rate_bpm")
    latest.remove("hrv_sdnn_ms")
    latest.remove("hrv_pnn50_pct")
    latest.remove("hrv_1m_avg_ms")
    latest.remove("hrv_5m_avg_ms")
    latest.remove("hrv_trend_ms_per_min")
    latest.put("hrv_1m_samples", 0)
    latest.put("hrv_5m_samples", 0)
    latest.put("hrv_sample_quality", "unavailable")
    latest.put("hrv_clean_rr_count", 0)
    latest.put("hrv_raw_rr_count", 0)
    latest.put("hrv_rejected_rr_count", 0)
    latest.put("hrv_low_confidence_rr_count", 0)
}

internal fun putDailyMetricRateLatestFields(
    latest: JSONObject,
    atMs: Long,
    rate: MetricRate?,
    deltaKey: String,
    windowKey: String,
    perMinuteKey: String,
    currentValue: Double,
    previousValue: Double?,
    previousAtMs: Long,
    maxPerMinute: Double = Double.POSITIVE_INFINITY
) {
    if (rate != null) {
        latest.put(deltaKey, rate.delta)
        latest.put(windowKey, rate.windowMs)
        latest.put(perMinuteKey, rate.perMinute)
        latest.put("${perMinuteKey}_at_ms", atMs)
        return
    }

    if (
        shouldClearDailyMetricRateLatestFields(
            latest = latest,
            atMs = atMs,
            perMinuteKey = perMinuteKey,
            currentValue = currentValue,
            previousValue = previousValue,
            previousAtMs = previousAtMs,
            maxPerMinute = maxPerMinute
        )
    ) {
        clearDailyMetricRateLatestFields(latest, deltaKey, windowKey, perMinuteKey)
    }
}

internal fun shouldClearDailyMetricRateLatestFields(
    latest: JSONObject,
    atMs: Long,
    perMinuteKey: String,
    currentValue: Double,
    previousValue: Double?,
    previousAtMs: Long,
    maxPerMinute: Double = Double.POSITIVE_INFINITY
): Boolean {
    val existingRateAtMs = latest.optNonNegativeLongOrNull("${perMinuteKey}_at_ms")?.takeIf { it > 0L } ?: 0L
    if (existingRateAtMs <= 0L || atMs <= 0L || atMs < existingRateAtMs) return false

    val counterReset = previousValue != null &&
        previousValue.isFinite() &&
        currentValue.isFinite() &&
        currentValue < previousValue
    if (counterReset) return true

    if (
        HealthMetricsMath.isDailyMetricRateAboveMax(
            currentValue = currentValue,
            atMs = atMs,
            previousValue = previousValue,
            previousAtMs = previousAtMs,
            maxPerMinute = maxPerMinute
        )
    ) return true

    return previousAtMs > 0L &&
        atMs > previousAtMs &&
        !HealthSignalFreshness.isMovementContextFresh(existingRateAtMs, atMs)
}

internal fun clearDailyMetricRateLatestFields(
    latest: JSONObject,
    deltaKey: String,
    windowKey: String,
    perMinuteKey: String
) {
    latest.remove(deltaKey)
    latest.remove(windowKey)
    latest.remove(perMinuteKey)
    latest.remove("${perMinuteKey}_at_ms")
}

internal fun clearDailyMetricMovementLatestFields(latest: JSONObject) {
    clearDailyMetricRateLatestFields(
        latest = latest,
        deltaKey = "steps_delta",
        windowKey = "steps_delta_window_ms",
        perMinuteKey = "steps_per_min"
    )
    clearDailyMetricRateLatestFields(
        latest = latest,
        deltaKey = "distance_delta_m",
        windowKey = "distance_delta_window_ms",
        perMinuteKey = "distance_m_per_min"
    )
    clearDailyMetricRateLatestFields(
        latest = latest,
        deltaKey = "calories_delta",
        windowKey = "calories_delta_window_ms",
        perMinuteKey = "calories_per_min"
    )
}

internal fun clearPassiveActivityLatestFields(latest: JSONObject) {
    latest.remove("activity_state")
    latest.remove("exercise_type")
    latest.remove("activity_at_ms")
    latest.remove("activity_source")
}

internal fun putMovementLatestFields(latest: JSONObject, atMs: Long) {
    val movementContext = HealthSignalFreshness.freshUnderlyingMovementContext(
        stepsPerMin = latest.optLatestDoubleOrNull("steps_per_min"),
        stepsPerMinAtMs = latest.optNonNegativeLongOrNull("steps_per_min_at_ms")?.takeIf { it > 0L } ?: 0L,
        distanceMPerMin = latest.optLatestDoubleOrNull("distance_m_per_min"),
        distanceMPerMinAtMs = latest.optNonNegativeLongOrNull("distance_m_per_min_at_ms")?.takeIf { it > 0L } ?: 0L,
        caloriesPerMin = latest.optLatestDoubleOrNull("calories_per_min"),
        caloriesPerMinAtMs = latest.optNonNegativeLongOrNull("calories_per_min_at_ms")?.takeIf { it > 0L } ?: 0L,
        activityState = latest.optLatestCleanString("activity_state"),
        activityAtMs = latest.optNonNegativeLongOrNull("activity_at_ms")?.takeIf { it > 0L } ?: 0L,
        nowMs = atMs
    )
    val active = movementContext != null
    latest.put("movement_active", active)
    movementContext?.let {
        latest.put("movement_at_ms", it.atMs)
        latest.put("movement_source", it.source)
    } ?: run {
        latest.remove("movement_at_ms")
        latest.remove("movement_source")
    }
}

private fun JSONObject.optLatestDoubleOrNull(key: String): Double? {
    if (!has(key) || isNull(key)) return null
    return optDouble(key, Double.NaN).takeIf { it.isFinite() }
}

private fun JSONObject.optLatestCleanString(key: String): String? {
    return optString(key, "").trim().ifEmpty { null }
}

data class HealthMotionSummaryFields(
    val active: Boolean? = null,
    val atMs: Long = 0L,
    val source: String? = null,
    val sampleCount: Int = 0,
    val windowDurationMs: Long = 0L,
    val sampleRateHz: Double? = null,
    val meanMagnitudeG: Double? = null,
    val stdMagnitudeG: Double? = null,
    val minMagnitudeG: Double? = null,
    val maxMagnitudeG: Double? = null,
    val maxDeltaG: Double? = null,
    val meanXG: Double? = null,
    val meanYG: Double? = null,
    val meanZG: Double? = null,
    val stdXG: Double? = null,
    val stdYG: Double? = null,
    val stdZG: Double? = null,
    val activeReason: String? = null,
    val activeCount: Int = 0,
    val activeStreakDurationMs: Long = 0L,
    val activeStreakStartMs: Long = 0L
)

data class SamsungRawSensorProbeFields(
    val atMs: Long = 0L,
    val last: JSONObject? = null,
    val samples: JSONArray? = null,
    val valueSensors: List<String> = emptyList()
)

data class StressPriorAuditFields(
    val scoreBlendedWithPrior: Boolean = false,
    val score: Int? = null,
    val weight: Double? = null,
    val ageMs: Long = 0L,
    val ageMin: Int? = null,
    val source: String? = null,
    val originalConfidence: Double? = null,
    val requiresFreshPhysiology: Boolean = false,
    val contributesToPhysiology: Boolean = false
) {
    companion object {
        fun fromJson(json: JSONObject): StressPriorAuditFields {
            return StressPriorAuditFields(
                scoreBlendedWithPrior = json.optBoolean("stress_score_blended_with_prior", false),
                score = optIntOrNull(json, "stress_prior_score")
                    ?.let(StressDisplayPolicy::validStressScoreOrNull),
                weight = optDoubleOrNull(json, "stress_prior_weight")
                    ?.takeIf { it in 0.0..1.0 },
                ageMs = optNonNegativeLongOrNull(json, "stress_prior_age_ms") ?: 0L,
                ageMin = optIntOrNull(json, "stress_prior_age_min")
                    ?.takeIf { it >= 0 },
                source = optCleanString(json, "stress_prior_source"),
                originalConfidence = optDoubleOrNull(json, "stress_prior_original_confidence")
                    ?.takeIf { it in 0.0..1.0 },
                requiresFreshPhysiology = json.optBoolean(
                    "stress_prior_requires_fresh_physiology",
                    false
                ),
                contributesToPhysiology = json.optBoolean(
                    "stress_prior_contributes_to_physiology",
                    false
                )
            )
        }

        private fun optDoubleOrNull(json: JSONObject, key: String): Double? {
            if (!json.has(key) || json.isNull(key)) return null
            return json.optDouble(key, Double.NaN).takeIf { it.isFinite() }
        }

        private fun optIntOrNull(json: JSONObject, key: String): Int? {
            if (!json.has(key) || json.isNull(key)) return null
            val value = json.optDouble(key, Double.NaN).takeIf { it.isFinite() } ?: return null
            val intValue = value.toInt()
            return intValue.takeIf { value == it.toDouble() }
        }

        private fun optNonNegativeLongOrNull(json: JSONObject, key: String): Long? {
            if (!json.has(key) || json.isNull(key)) return null
            val value = json.optDouble(key, Double.NaN).takeIf { it.isFinite() } ?: return null
            val longValue = value.toLong()
            return longValue.takeIf { value == it.toDouble() && it >= 0L }
        }

        private fun optCleanString(json: JSONObject, key: String): String? {
            return json.optString(key, "").trim().takeIf { it.isNotEmpty() }
        }
    }
}

data class HealthMetricsLatest(
    val watchManufacturer: String? = null,
    val watchBrand: String? = null,
    val watchModel: String? = null,
    val watchDevice: String? = null,
    val androidSdkInt: Int? = null,
    val appTargetSdkInt: Int? = null,
    val heartRateBpm: Double? = null,
    val heartRateAtMs: Long = 0L,
    val heartRateSource: String? = null,
    val heartRateAccuracy: String? = null,
    val hrvRmssdMs: Double? = null,
    val hrvAtMs: Long = 0L,
    val hrvSource: String? = null,
    val hrvQuality: Double? = null,
    val hrvWindowMs: Double? = null,
    val hrvWindowStartMs: Long = 0L,
    val hrvWindowEndMs: Long = 0L,
    val hrvMeanHeartRateBpm: Double? = null,
    val hrvSdnnMs: Double? = null,
    val hrvPnn50Pct: Double? = null,
    val hrvAvg1mMs: Double? = null,
    val hrvAvg5mMs: Double? = null,
    val hrvTrendMsPerMin: Double? = null,
    val hrvSamples1m: Int = 0,
    val hrvSamples5m: Int = 0,
    val hrvCleanRrCount: Int = 0,
    val hrvRawRrCount: Int = 0,
    val hrvRejectedRrCount: Int = 0,
    val hrvLowConfidenceRrCount: Int = 0,
    val hrvSampleQuality: String? = null,
    val hrvRmssdRejectedMs: Double? = null,
    val hrvRmssdRejectedAtMs: Long = 0L,
    val hrvRmssdRejectedSampleAtMs: Long = 0L,
    val hrvRmssdRejectedSource: String? = null,
    val hrvRmssdRejectedReason: String? = null,
    val hrvRmssdRejectedQuality: Double? = null,
    val hrvRmssdRejectedWindowMs: Double? = null,
    val hrvRmssdRejectedWindowStartMs: Long = 0L,
    val hrvRmssdRejectedWindowEndMs: Long = 0L,
    val hrvRmssdRejectedMeanHeartRateBpm: Double? = null,
    val hrvRmssdRejectedReferenceHeartRateBpm: Double? = null,
    val hrvRmssdRejectedReferenceHeartRateAtMs: Long = 0L,
    val hrvRmssdRejectedReferenceHeartRateSource: String? = null,
    val hrvRmssdRejectedPreviousMs: Double? = null,
    val hrvRmssdRejectedPreviousAtMs: Long = 0L,
    val hrvRmssdRejectedCleanRrCount: Int = 0,
    val hrvRmssdRejectedRawRrCount: Int = 0,
    val hrvRmssdRejectedRrCount: Int = 0,
    val hrvRmssdRejectedLowConfidenceRrCount: Int = 0,
    val heartRateBaselineBpm: Double? = null,
    val heartRateBaselineSamples: Int = 0,
    val heartRateBaselineUpdated: Boolean = false,
    val heartRateBaselineStatus: String? = null,
    val heartRateAvg1mBpm: Double? = null,
    val heartRateAvg5mBpm: Double? = null,
    val heartRateTrendBpmPerMin: Double? = null,
    val heartRateSamples1m: Int = 0,
    val heartRateSamples5m: Int = 0,
    val heartRateSampleQuality: String? = null,
    val heartRateRejectedBpm: Double? = null,
    val heartRateRejectedAtMs: Long = 0L,
    val heartRateRejectedSampleAtMs: Long = 0L,
    val heartRateRejectedSource: String? = null,
    val heartRateRejectedAccuracy: String? = null,
    val heartRateRejectedReason: String? = null,
    val heartRateRejectedPreviousBpm: Double? = null,
    val heartRateRejectedPreviousAtMs: Long = 0L,
    val heartRateRejectedElapsedMs: Long? = null,
    val hrvBaselineRmssdMs: Double? = null,
    val hrvBaselineSamples: Int = 0,
    val hrvBaselineUpdated: Boolean = false,
    val hrvBaselineStatus: String? = null,
    val heartRateAvailable: Boolean = false,
    val heartRateMeasureAvailable: Boolean = false,
    val heartRateAvailabilityAtMs: Long = 0L,
    val heartRateAvailabilitySource: String? = null,
    val heartRateAvailabilityReason: String? = null,
    val hrvAvailable: Boolean = false,
    val hrvAvailabilityAtMs: Long = 0L,
    val hrvAvailabilitySource: String? = null,
    val hrvAvailabilityReason: String? = null,
    val stepsDaily: Double? = null,
    val stepsDailyAtMs: Long = 0L,
    val caloriesDaily: Double? = null,
    val caloriesDailyAtMs: Long = 0L,
    val distanceDailyM: Double? = null,
    val distanceDailyMAtMs: Long = 0L,
    val stepsDelta: Double? = null,
    val stepsDeltaWindowMs: Long? = null,
    val stepsPerMin: Double? = null,
    val stepsPerMinAtMs: Long = 0L,
    val caloriesDelta: Double? = null,
    val caloriesDeltaWindowMs: Long? = null,
    val caloriesPerMin: Double? = null,
    val caloriesPerMinAtMs: Long = 0L,
    val distanceDeltaM: Double? = null,
    val distanceDeltaWindowMs: Long? = null,
    val distanceMPerMin: Double? = null,
    val distanceMPerMinAtMs: Long = 0L,
    val movementActive: Boolean = false,
    val movementAtMs: Long = 0L,
    val movementSource: String? = null,
    val activityState: String? = null,
    val exerciseType: String? = null,
    val activityAtMs: Long = 0L,
    val dailyMetricRejectedMetric: String? = null,
    val dailyMetricRejectedValue: Double? = null,
    val dailyMetricRejectedAtMs: Long = 0L,
    val dailyMetricRejectedSampleAtMs: Long = 0L,
    val dailyMetricRejectedSource: String? = null,
    val dailyMetricRejectedReason: String? = null,
    val userActivityRejectedState: String? = null,
    val userActivityRejectedExerciseType: String? = null,
    val userActivityRejectedAtMs: Long = 0L,
    val userActivityRejectedSampleAtMs: Long = 0L,
    val userActivityRejectedSource: String? = null,
    val userActivityRejectedReason: String? = null,
    val stressScore: Int? = null,
    val stressAvailable: Boolean = stressScore != null,
    val stressDisplayable: Boolean = false,
    val stressConfidenceTier: String = "unavailable",
    val stressDisplayState: String = "unavailable",
    val stressStaleAfterMs: Long = 0L,
    val stressRetainedLastKnown: Boolean = false,
    val stressLevel: String = "unknown",
    val stressConfidence: Double = 0.0,
    val stressShortText: String = "STR --",
    val stressLabel: String = "Stress unknown",
    val stressAtMs: Long = 0L,
    val stressCalculatedAtMs: Long = 0L,
    val stressPrimaryDriver: String = StressInsightSummary.DRIVER_UNKNOWN,
    val stressInsightTitle: String? = null,
    val stressInsightHeadline: String? = null,
    val stressInsightMessage: String? = null,
    val stressDrivers: List<String> = emptyList(),
    val stressDisplayBlockers: List<String> = emptyList(),
    val stressModelVersion: String? = null,
    val stressHeartRateScore: Double? = null,
    val stressHrvScore: Double? = null,
    val stressEdaScore: Double? = null,
    val stressHeartRateWeight: Double? = null,
    val stressHrvWeight: Double? = null,
    val stressEdaWeight: Double? = null,
    val stressHeartRateBaselineMaturity: Double? = null,
    val stressHrvBaselineMaturity: Double? = null,
    val stressHrvQualityWeight: Double? = null,
    val stressHrvDiagnosticAdjustment: Double? = null,
    val stressSignalAlignment: String? = null,
    val stressSignalConfidenceAdjustment: Double? = null,
    val stressSignalSkewMs: Long? = null,
    val stressHrOnlyFallback: Boolean = false,
    val stressHrvOnlyFallback: Boolean = false,
    val healthServicesMeasureDataTypes: List<String> = emptyList(),
    val healthServicesPassiveDataTypes: List<String> = emptyList(),
    val samsungHealthSensorTrackerTypes: List<String> = emptyList(),
    val samsungHealthSensorStartedTrackerTypes: List<String> = emptyList(),
    val samsungHealthSensorTrackerStartErrors: List<String> = emptyList(),
    val samsungHealthSensorCorePermissions: List<String> = emptyList(),
    val samsungHealthSensorAdvancedPermissions: List<String> = emptyList(),
    val samsungHealthSensorMissingCorePermissions: List<String> = emptyList(),
    val samsungHealthSensorMissingAdvancedPermissions: List<String> = emptyList(),
    val samsungHealthSensorSdkAvailable: Boolean? = null,
    val samsungHealthPlatformConnected: Boolean? = null,
    val samsungHealthConnectionErrorCode: Int? = null,
    val samsungHealthConnectionErrorName: String? = null,
    val samsungHealthConnectionResolutionAvailable: Boolean? = null,
    val samsungHeartRateIbiSupported: Boolean? = null,
    val samsungHeartRateTrackerStarted: Boolean? = null,
    val samsungHeartRateContinuousRuntime: SamsungHeartRateContinuousRuntime = SamsungHeartRateContinuousRuntime(),
    val samsungPpgContinuousSupported: Boolean? = null,
    val samsungEdaContinuousSupported: Boolean? = null,
    val samsungEdaTrackerStarted: Boolean? = null,
    val samsungMfBiaOnDemandSupported: Boolean? = null,
    val heartRateMeasureSupported: Boolean? = null,
    val heartRatePassiveSupported: Boolean? = null,
    val dailyStepsSupported: Boolean? = null,
    val dailyCaloriesSupported: Boolean? = null,
    val dailyDistanceSupported: Boolean? = null,
    val rawHeartBeatSensorAvailable: Boolean? = null,
    val rawHeartBeatSensorName: String? = null,
    val rawHeartRateSensorAvailable: Boolean? = null,
    val rawHeartRateSensorName: String? = null,
    val passiveHeartRateAvailable: Boolean = false,
    val passiveHeartRateAvailabilityAtMs: Long = 0L,
    val passiveHeartRateAvailabilitySource: String? = null,
    val passiveHeartRateAvailabilityReason: String? = null,
    val edaAvailable: Boolean = false,
    val edaAtMs: Long = 0L,
    val edaSkinConductanceUs: Double? = null,
    val edaStatus: Int? = null,
    val edaSource: String? = null,
    val edaRawTimestamp: Long? = null,
    val edaTimestampMode: String? = null,
    val edaAvailabilityAtMs: Long = 0L,
    val edaAvailabilitySource: String? = null,
    val edaAvailabilityReason: String? = null,
    val edaSampleQuality: String? = null,
    val passiveActivityAvailable: Boolean = false,
    val passiveActivityAvailabilityAtMs: Long = 0L,
    val passiveActivityAvailabilitySource: String? = null,
    val passiveActivityAvailabilityReason: String? = null,
    val dailyMetricsAvailable: Boolean = false,
    val dailyMetricsAvailabilityAtMs: Long = 0L,
    val dailyMetricsAvailabilitySource: String? = null,
    val dailyMetricsAvailabilityReason: String? = null,
    val healthCapabilitiesAtMs: Long = 0L,
    val androidSensorCapabilitiesAtMs: Long = 0L,
    val status: String = "not-started"
) {
    var motionSummaryFields: HealthMotionSummaryFields = HealthMotionSummaryFields()
    var samsungRawSensorProbeFields: SamsungRawSensorProbeFields = SamsungRawSensorProbeFields()
    var stressPriorAudit: StressPriorAuditFields = StressPriorAuditFields()

    val motionSummaryActive: Boolean?
        get() = motionSummaryFields.active
    val motionSummaryAtMs: Long
        get() = motionSummaryFields.atMs
    val motionSummarySource: String?
        get() = motionSummaryFields.source
    val motionSummarySampleCount: Int
        get() = motionSummaryFields.sampleCount
    val motionSummaryWindowDurationMs: Long
        get() = motionSummaryFields.windowDurationMs
    val motionSummarySampleRateHz: Double?
        get() = motionSummaryFields.sampleRateHz
    val motionSummaryMeanMagnitudeG: Double?
        get() = motionSummaryFields.meanMagnitudeG
    val motionSummaryStdMagnitudeG: Double?
        get() = motionSummaryFields.stdMagnitudeG
    val motionSummaryMinMagnitudeG: Double?
        get() = motionSummaryFields.minMagnitudeG
    val motionSummaryMaxMagnitudeG: Double?
        get() = motionSummaryFields.maxMagnitudeG
    val motionSummaryMaxDeltaG: Double?
        get() = motionSummaryFields.maxDeltaG
    val motionSummaryMeanXG: Double?
        get() = motionSummaryFields.meanXG
    val motionSummaryMeanYG: Double?
        get() = motionSummaryFields.meanYG
    val motionSummaryMeanZG: Double?
        get() = motionSummaryFields.meanZG
    val motionSummaryStdXG: Double?
        get() = motionSummaryFields.stdXG
    val motionSummaryStdYG: Double?
        get() = motionSummaryFields.stdYG
    val motionSummaryStdZG: Double?
        get() = motionSummaryFields.stdZG
    val motionSummaryActiveReason: String?
        get() = motionSummaryFields.activeReason
    val motionSummaryActiveCount: Int
        get() = motionSummaryFields.activeCount
    val motionSummaryActiveStreakDurationMs: Long
        get() = motionSummaryFields.activeStreakDurationMs
    val motionSummaryActiveStreakStartMs: Long
        get() = motionSummaryFields.activeStreakStartMs
    val samsungRawSensorProbeAtMs: Long
        get() = samsungRawSensorProbeFields.atMs
    val samsungRawSensorProbeLast: JSONObject?
        get() = samsungRawSensorProbeFields.last
    val samsungRawSensorProbeSamples: JSONArray?
        get() = samsungRawSensorProbeFields.samples
    val samsungRawSensorProbeValueSensors: List<String>
        get() = samsungRawSensorProbeFields.valueSensors
    val stressScoreBlendedWithPrior: Boolean
        get() = stressPriorAudit.scoreBlendedWithPrior
    val stressPriorScore: Int?
        get() = stressPriorAudit.score
    val stressPriorWeight: Double?
        get() = stressPriorAudit.weight
    val stressPriorAgeMs: Long
        get() = stressPriorAudit.ageMs
    val stressPriorAgeMin: Int?
        get() = stressPriorAudit.ageMin
    val stressPriorSource: String?
        get() = stressPriorAudit.source
    val stressPriorOriginalConfidence: Double?
        get() = stressPriorAudit.originalConfidence
    val stressPriorRequiresFreshPhysiology: Boolean
        get() = stressPriorAudit.requiresFreshPhysiology
    val stressPriorContributesToPhysiology: Boolean
        get() = stressPriorAudit.contributesToPhysiology

    fun toSummary(nowMs: Long = System.currentTimeMillis()): String {
        val heartRateSampleQualityAllowsAccepted = sampleQualityAllowsAcceptedCurrentSample(
            heartRateSampleQuality
        )
        val hrvSampleQualityAllowsAccepted = sampleQualityAllowsAcceptedCurrentSample(hrvSampleQuality)
        val hrvHasEvidenceProvenance = hasHrvEvidenceProvenance(
            hrvAvailable = hrvAvailable,
            hrvSource = hrvSource
        )
        val acceptedHeartRate = acceptedHeartRateBpmOrNull(heartRateBpm)
            ?.takeIf { heartRateSampleQualityAllowsAccepted }
        val acceptedHrv = acceptedHrvRmssdMsOrNull(hrvRmssdMs)
            ?.takeIf { hrvHasEvidenceProvenance && hrvSampleQualityAllowsAccepted }
        val heartRateTimestampFresh = hasHeartRateEvidenceProvenance(
            heartRateAvailable = heartRateAvailable,
            heartRateSource = heartRateSource
        ) &&
            heartRateBpm != null &&
            HealthSignalFreshness.isHeartRateFresh(heartRateAtMs, nowMs)
        val heartRateSampleQualityRejected = heartRateTimestampFresh &&
            !heartRateSampleQualityAllowsAccepted &&
            heartRateSampleQuality != null
        val heartRateFresh = heartRateTimestampFresh && acceptedHeartRate != null
        val hrvTimestampFresh = hrvHasEvidenceProvenance &&
            hrvRmssdMs != null &&
            HealthSignalFreshness.isHrvFresh(hrvAtMs, nowMs)
        val hrvSourceMissingSample = hrvAvailable &&
            hrvSource.isNullOrBlank() &&
            hrvRmssdMs != null &&
            hrvAtMs > 0L
        val hrvSampleQualityRejected = hrvTimestampFresh &&
            !hrvSampleQualityAllowsAccepted &&
            hrvSampleQuality != null
        val hrvValueRejected = hrvTimestampFresh && hrvSampleQualityAllowsAccepted && acceptedHrv == null
        val hrvFresh = hrvTimestampFresh &&
            acceptedHrv != null &&
            HealthMetricsMath.isHrvSampleQualityDisplayable(hrvQuality)
        val heartRateAvailabilityLine = HeartRateAvailabilityCopy.watchFaceLine(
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
        val hrvPresentation = HrvPresentationCopy.select(this, nowMs)
        val hrvDiagnosticLine = HrvPresentationCopy.currentQualityLine(
            hrvAvailable = hrvAvailable,
            hrvRmssdMs = hrvRmssdMs,
            hrvAtMs = hrvAtMs,
            hrvSource = hrvSource,
            hrvQuality = hrvQuality,
            nowMs = nowMs
        ) ?: HrvPresentationCopy.rejectedLine(this, nowMs)
            ?: HrvPresentationCopy.freshAvailabilityLine(
                hrvAvailable = hrvAvailable,
                reason = hrvAvailabilityReason,
                atMs = hrvAvailabilityAtMs,
                nowMs = nowMs
            )
        val hr = when {
            heartRateFresh -> "${heartRateDisplayBpm(acceptedHeartRate!!)} bpm"
            heartRateBpm != null &&
                heartRateAtMs > nowMs &&
                hasHeartRateEvidenceProvenance(heartRateAvailable, heartRateSource) -> "HR timestamp"
            heartRateSampleQualityRejected -> HeartRateRejectionCopy.watchFaceLine(heartRateSampleQuality)
            heartRateTimestampFresh -> "HR invalid"
            heartRateBpm != null && hasHeartRateEvidenceProvenance(heartRateAvailable, heartRateSource) ->
                "HR stale ${ageLabel(heartRateAtMs, nowMs)}"
            heartRateAvailabilityLine != null -> heartRateAvailabilityLine
            heartRateAvailable || passiveHeartRateAvailable -> "HR waiting"
            heartRateBpm != null -> "HR unavailable"
            else -> "HR --"
        }
        val hrv = when {
            hrvAvailable && hrvRmssdMs != null && hrvFresh -> "HRV ${String.format(Locale.US, "%.0f", acceptedHrv)} ms"
            hrvHasEvidenceProvenance && hrvRmssdMs != null && hrvAtMs > nowMs -> "HRV timestamp"
            hrvSampleQualityRejected -> hrvPresentation.line
            hrvSourceMissingSample -> hrvPresentation.line
            hrvAvailable && hrvRmssdMs != null && hrvValueRejected -> "HRV invalid"
            hrvDiagnosticLine != null -> hrvDiagnosticLine
            hrvAvailable && hrvRmssdMs != null && hrvTimestampFresh -> "HRV low quality"
            hrvAvailable && hrvRmssdMs != null -> "HRV stale ${ageLabel(hrvAtMs, nowMs)}"
            hrvAvailable -> "HRV waiting"
            else -> "HRV unavailable"
        }
        val stress = stressSummaryText(nowMs)
        val heartRateAgeTracked = heartRateBpm != null &&
            heartRateAtMs > 0L &&
            hasHeartRateEvidenceProvenance(
                heartRateAvailable = heartRateAvailable,
                heartRateSource = heartRateSource
            )
        val hrvAgeTracked = hrvRmssdMs != null &&
            hrvAtMs > 0L &&
            hrvHasEvidenceProvenance
        val latestVitalAtMs = maxOf(
            heartRateAtMs.takeIf { heartRateAgeTracked } ?: 0L,
            hrvAtMs.takeIf { hrvAgeTracked } ?: 0L
        )
        val age = latestVitalAtMs.takeIf { it > 0L }
            ?.let { "${ageLabel(it, nowMs)} ago" }
            ?: "no sample"
        return "$stress · $hr · $hrv · $age"
    }

    private fun stressSummaryText(nowMs: Long): String {
        if (stressAvailable && stressScore != null && stressScore !in 0..100) return "STR invalid"

        val decision = StressDisplayPolicy.displayDecision(this, nowMs)
        val score = decision.score ?: StressDisplayPolicy.latestStressScoreOrNull(this) ?: return "STR --"
        val scoreText = StressDisplayPolicy.stressScoreText(score)
        return when {
            decision.displayable ->
                "${StressDisplayPolicy.stressShortText(score, stressConfidence)} (${String.format(Locale.US, "%.0f", stressConfidence * 100)}%)"
            decision.displayState == "future" -> "$scoreText timestamp"
            decision.displayState == "stale" -> "$scoreText stale"
            decision.displayState == "missing_timestamp" -> "$scoreText missing time"
            decision.displayState == "blocked" -> blockedStressSummaryText(scoreText, decision.displayBlockers)
            decision.displayState == "logged" -> "$scoreText logged"
            decision.displayState == "low" -> "$scoreText low conf"
            else -> scoreText
        }
    }

    private fun blockedStressSummaryText(scoreText: String, blockers: List<String>): String {
        return when {
            blockers.any { it == "exercise_context" || it == "movement_context" } -> "$scoreText suppressed"
            blockers.any { it == "stress_signals_time_skewed" } -> "$scoreText time gap"
            blockers.any { it.startsWith("hr_only_") || it.startsWith("hrv_only_") } -> "$scoreText needs trend"
            blockers.any { it == "producer_displayable_false" } -> "$scoreText logged"
            blockers.any { it == "confidence_below_0_55" } -> "$scoreText logged"
            else -> "$scoreText blocked"
        }
    }

    companion object {
        fun fromJson(
            json: JSONObject,
            preserveInvalidCurrentVitals: Boolean = false
        ): HealthMetricsLatest {
            val heartRateAtMs = json.optNonNegativeLongOrNull("heart_rate_at_ms")?.takeIf { it > 0L } ?: 0L
            val hrvAtMs = json.optNonNegativeLongOrNull("hrv_at_ms")?.takeIf { it > 0L } ?: 0L
            val stressAtMs = json.optNonNegativeLongOrNull("stress_at_ms")?.takeIf { it > 0L } ?: 0L
            val hrvAvailable = json.optBoolean("hrv_available", false)
            val heartRateSampleQuality = json.optCleanString("heart_rate_sample_quality")
            val hrvSampleQuality = json.optCleanString("hrv_sample_quality")
            val hrvSource = json.optCleanString("hrv_source")
            val rawHeartRateBpm = json.optFiniteDoubleOrNull("heart_rate_bpm")?.takeIf { heartRateAtMs > 0L }
            val rawHrvRmssdMs = json.optFiniteDoubleOrNull("hrv_rmssd_ms")
                ?.takeIf { hrvAvailable && hrvAtMs > 0L }
            val acceptedHeartRateBpm = acceptedHeartRateBpmOrNull(rawHeartRateBpm)
                ?.takeIf { sampleQualityAllowsAcceptedCurrentSample(heartRateSampleQuality) }
            val acceptedHrvRmssdMs = acceptedHrvRmssdMsOrNull(rawHrvRmssdMs)
                ?.takeIf { hasHrvEvidenceProvenance(hrvAvailable, hrvSource) }
                ?.takeIf { sampleQualityAllowsAcceptedCurrentSample(hrvSampleQuality) }
            val hrvSourceMissingSample = hasSourceMissingHrvSample(
                hrvAvailable = hrvAvailable,
                hrvSource = hrvSource,
                hrvRmssdMs = rawHrvRmssdMs,
                hrvAtMs = hrvAtMs
            )
            val stressSignalAlignment = stressSignalAlignmentOrNull(json.optCleanString("stress_signal_alignment"))
            val heartRateBpm = acceptedHeartRateBpm ?: if (preserveInvalidCurrentVitals) {
                rawHeartRateBpm?.takeIf { acceptedHeartRateBpmOrNull(it) == null }
            } else {
                null
            }
            val hrvRmssdMs = acceptedHrvRmssdMs ?: if (hrvSourceMissingSample || preserveInvalidCurrentVitals) {
                rawHrvRmssdMs?.takeIf {
                    hrvSourceMissingSample || acceptedHrvRmssdMsOrNull(it) == null
                }
            } else {
                null
            }
            val hasAcceptedHeartRate = acceptedHeartRateBpm != null
            val hasAcceptedHrv = acceptedHrvRmssdMs != null
            val hrvWindowEndMs = hrvWindowEndMsDiagnosticOrNull(json.optNonNegativeLongOrNull("hrv_window_end_ms"))
            val hrvRejectedWindowEndMs = hrvWindowEndMsDiagnosticOrNull(
                json.optNonNegativeLongOrNull("hrv_rmssd_rejected_window_end_ms")
            )
            val heartRateRejectedReason = json.optCleanString("heart_rate_rejected_reason")
            val heartRateRejectedBpm = rejectedHeartRateBpmDiagnosticOrNull(
                json.optDoubleOrNull("heart_rate_rejected_bpm"),
                heartRateRejectedReason
            )
            val heartRateRejectedAtMs = json.optNonNegativeLongOrNull("heart_rate_rejected_at_ms")
                ?.takeIf { it > 0L }
                ?: 0L
            val heartRateRejectedSampleAtMs = json.optNonNegativeLongOrNull("heart_rate_rejected_sample_at_ms")
                ?.takeIf { it > 0L }
                ?: 0L
            val heartRateRejectedPreviousAtMs = json.optNonNegativeLongOrNull("heart_rate_rejected_previous_at_ms")
                ?.takeIf { it > 0L }
                ?: 0L
            val heartRateRejectedElapsedMs = json.optNonNegativeLongOrNull("heart_rate_rejected_elapsed_ms")
            val stepsDailyAtMs = json.optNonNegativeLongOrNull("steps_daily_at_ms")?.takeIf { it > 0L } ?: 0L
            val caloriesDailyAtMs = json.optNonNegativeLongOrNull("calories_daily_at_ms")?.takeIf { it > 0L } ?: 0L
            val distanceDailyMAtMs = json.optNonNegativeLongOrNull("distance_daily_m_at_ms")?.takeIf { it > 0L } ?: 0L
            val stepsDaily = json.optNonNegativeDoubleOrNull("steps_daily")?.takeIf { stepsDailyAtMs > 0L }
            val caloriesDaily = json.optNonNegativeDoubleOrNull("calories_daily")?.takeIf { caloriesDailyAtMs > 0L }
            val distanceDailyM = json.optNonNegativeDoubleOrNull("distance_daily_m")?.takeIf { distanceDailyMAtMs > 0L }
            val stepsPerMinAtMs = json.optNonNegativeLongOrNull("steps_per_min_at_ms")?.takeIf { it > 0L } ?: 0L
            val stepsPerMin = json.optAcceptedDailyStepsPerMinOrNull("steps_per_min")?.takeIf { stepsPerMinAtMs > 0L }
            val stepsDelta = stepsPerMin?.let { json.optNonNegativeDoubleOrNull("steps_delta") }
            val stepsDeltaWindowMs = stepsDelta?.let {
                json.optNonNegativeLongOrNull("steps_delta_window_ms")?.takeIf { it > 0L }
            }
            val caloriesPerMinAtMs = json.optNonNegativeLongOrNull("calories_per_min_at_ms")
                ?.takeIf { it > 0L }
                ?: 0L
            val caloriesPerMin = json.optAcceptedDailyCaloriesPerMinOrNull("calories_per_min")
                ?.takeIf { caloriesPerMinAtMs > 0L }
            val caloriesDelta = caloriesPerMin?.let { json.optNonNegativeDoubleOrNull("calories_delta") }
            val caloriesDeltaWindowMs = caloriesDelta?.let {
                json.optNonNegativeLongOrNull("calories_delta_window_ms")?.takeIf { it > 0L }
            }
            val distanceMPerMinAtMs = json.optNonNegativeLongOrNull("distance_m_per_min_at_ms")
                ?.takeIf { it > 0L }
                ?: 0L
            val distanceMPerMin = json.optAcceptedDailyDistanceMPerMinOrNull("distance_m_per_min")
                ?.takeIf { distanceMPerMinAtMs > 0L }
            val distanceDeltaM = distanceMPerMin?.let { json.optNonNegativeDoubleOrNull("distance_delta_m") }
            val distanceDeltaWindowMs = distanceDeltaM?.let {
                json.optNonNegativeLongOrNull("distance_delta_window_ms")?.takeIf { it > 0L }
            }
            val movementAtMs = json.optNonNegativeLongOrNull("movement_at_ms")?.takeIf { it > 0L } ?: 0L
            val movementActive = json.optBoolean("movement_active", false) && movementAtMs > 0L
            val motionSummaryAtMs = json.optNonNegativeLongOrNull("motion_summary_at_ms")
                ?.takeIf { it > 0L }
                ?: 0L
            val motionSummaryActive = json.optNullableBoolean("motion_summary_active")
                ?.takeIf { motionSummaryAtMs > 0L }
            val activityAtMs = json.optNonNegativeLongOrNull("activity_at_ms")?.takeIf { it > 0L } ?: 0L
            val activityState = json.optCleanString("activity_state")?.takeIf { activityAtMs > 0L }
            val exerciseType = json.optCleanString("exercise_type")?.takeIf { activityAtMs > 0L }
            val dailyMetricRejectedAtMs = json.optNonNegativeLongOrNull("daily_metric_rejected_at_ms")
                ?.takeIf { it > 0L }
                ?: 0L
            val dailyMetricRejectedSampleAtMs = json.optNonNegativeLongOrNull("daily_metric_rejected_sample_at_ms")
                ?.takeIf { it > 0L }
                ?: 0L
            val userActivityRejectedAtMs = json.optNonNegativeLongOrNull("user_activity_rejected_at_ms")
                ?.takeIf { it > 0L }
                ?: 0L
            val userActivityRejectedSampleAtMs = json.optNonNegativeLongOrNull("user_activity_rejected_sample_at_ms")
                ?.takeIf { it > 0L }
                ?: 0L
            val heartRateAvailabilityAtMs = json.optNonNegativeLongOrNull("heart_rate_availability_at_ms")
                ?.takeIf { it > 0L }
                ?: 0L
            val hrvAvailabilityAtMs = json.optNonNegativeLongOrNull("hrv_availability_at_ms")
                ?.takeIf { it > 0L }
                ?: 0L
            val passiveHeartRateAvailabilityAtMs = json.optNonNegativeLongOrNull(
                "passive_heart_rate_availability_at_ms"
            )?.takeIf { it > 0L } ?: 0L
            val passiveActivityAvailabilityAtMs = json.optNonNegativeLongOrNull(
                "passive_activity_availability_at_ms"
            )?.takeIf { it > 0L } ?: 0L
            val dailyMetricsAvailabilityAtMs = json.optNonNegativeLongOrNull("daily_metrics_availability_at_ms")
                ?.takeIf { it > 0L }
                ?: 0L
            val hrvRmssdRejectedAtMs = json.optNonNegativeLongOrNull("hrv_rmssd_rejected_at_ms")
                ?.takeIf { it > 0L }
                ?: 0L
            val hrvRmssdRejectedSampleAtMs = json.optNonNegativeLongOrNull("hrv_rmssd_rejected_sample_at_ms")
                ?.takeIf { it > 0L }
                ?: 0L
            val hrvRmssdRejectedWindowStartMs = hrvWindowStartMsDiagnosticOrNull(
                json.optNonNegativeLongOrNull("hrv_rmssd_rejected_window_start_ms"),
                hrvRejectedWindowEndMs ?: hrvRmssdRejectedSampleAtMs
            ) ?: 0L
            val hrvRmssdRejectedWindowEndMs = hrvRejectedWindowEndMs
                ?: hrvRmssdRejectedSampleAtMs
            val hrvRmssdRejectedReferenceHeartRateAtMs = json.optNonNegativeLongOrNull(
                "hrv_rmssd_rejected_reference_heart_rate_at_ms"
            )?.takeIf { it > 0L } ?: 0L
            val hrvRmssdRejectedPreviousAtMs = json.optNonNegativeLongOrNull("hrv_rmssd_rejected_previous_at_ms")
                ?.takeIf { it > 0L }
                ?: 0L
            val heartRateSamples1m = if (hasAcceptedHeartRate) json.optNonNegativeInt("heart_rate_1m_samples") else 0
            val heartRateSamples5m = if (hasAcceptedHeartRate) json.optNonNegativeInt("heart_rate_5m_samples") else 0
            val heartRateAvg1mBpm = HealthMetricsMath.acceptedRollingHeartRateAvg1mBpmOrNull(
                json.optAcceptedHeartRateBpmOrNull("heart_rate_1m_avg_bpm"),
                heartRateSamples1m
            )
            val heartRateAvg5mBpm = HealthMetricsMath.acceptedRollingHeartRateAvg5mBpmOrNull(
                json.optAcceptedHeartRateBpmOrNull("heart_rate_5m_avg_bpm"),
                heartRateSamples5m
            )
            val heartRateTrendBpmPerMin = HealthMetricsMath.acceptedRollingHeartRateTrendBpmPerMinOrNull(
                json.optDoubleOrNull("heart_rate_trend_bpm_per_min"),
                heartRateSamples5m
            )
            val hrvSamples1m = if (hasAcceptedHrv) json.optNonNegativeInt("hrv_1m_samples") else 0
            val hrvSamples5m = if (hasAcceptedHrv) json.optNonNegativeInt("hrv_5m_samples") else 0
            val hrvAvg1mMs = HealthMetricsMath.acceptedRollingHrvAvg1mMsOrNull(
                json.optAcceptedHrvRmssdMsOrNull("hrv_1m_avg_ms"),
                hrvSamples1m
            )
            val hrvAvg5mMs = HealthMetricsMath.acceptedRollingHrvAvg5mMsOrNull(
                json.optAcceptedHrvRmssdMsOrNull("hrv_5m_avg_ms"),
                hrvSamples5m
            )
            val hrvTrendMsPerMin = HealthMetricsMath.acceptedRollingHrvTrendMsPerMinOrNull(
                json.optDoubleOrNull("hrv_trend_ms_per_min"),
                hrvSamples5m
            )
            val hasExplicitStressScore = json.has("stress_score") && !json.isNull("stress_score")
            val acceptedStressScore = json.optIntOrNull("stress_score")?.takeIf { it in 0..100 }
                ?: if (!hasExplicitStressScore) {
                    StressDisplayPolicy.stressScoreFromDisplayTextOrNull(json.optCleanString("stress_short_text"))
                        ?: StressDisplayPolicy.stressScoreFromDisplayTextOrNull(json.optCleanString("stress_label"))
                } else {
                    null
                }
            val stressScore = acceptedStressScore ?: if (preserveInvalidCurrentVitals) {
                json.optIntOrNull("stress_score")?.takeIf { stressAtMs > 0L }
            } else {
                null
            }
            val stressAvailable = json.optBoolean("stress_available", stressScore != null) && stressScore != null
            val stressConfidence = json.optDoubleOrNull("stress_confidence")
                ?.takeIf { it in 0.0..1.0 }
                ?: 0.0
            val latestStressScore = StressDisplayPolicy.validStressScoreOrNull(stressScore)
            val stressLevel = latestStressScore
                ?.let { StressDisplayPolicy.stressLevel(it, stressConfidence) }
                ?: json.optString("stress_level", "unknown")
            val stressShortText = latestStressScore
                ?.let { StressDisplayPolicy.latestStressShortText(it, stressConfidence) }
                ?: if (hasExplicitStressScore && acceptedStressScore == null) {
                    "STR --"
                } else {
                    json.optString("stress_short_text", "STR --")
                }
            val stressLabel = latestStressScore
                ?.let { StressDisplayPolicy.stressLabel(it, stressConfidence) }
                ?: if (hasExplicitStressScore && acceptedStressScore == null) {
                    "Stress unknown"
                } else {
                    json.optString("stress_label", "Stress unknown")
                }
            val samsungRawSensorProbeAtMs = json.optNonNegativeLongOrNull("samsung_raw_sensor_probe_at_ms")
                ?.takeIf { it > 0L }
                ?: 0L
            val parsedMotionSummaryFields = HealthMotionSummaryFields(
                active = motionSummaryActive,
                atMs = motionSummaryAtMs,
                source = json.optCleanString("motion_summary_source").takeIf { motionSummaryAtMs > 0L },
                sampleCount = if (motionSummaryAtMs > 0L) {
                    json.optNonNegativeInt("motion_summary_sample_count")
                } else {
                    0
                },
                windowDurationMs = json.optNonNegativeLongOrNull("motion_summary_window_duration_ms")
                    ?.takeIf { motionSummaryAtMs > 0L && it > 0L }
                    ?: 0L,
                sampleRateHz = json.optNonNegativeDoubleOrNull("motion_summary_sample_rate_hz")
                    ?.takeIf { motionSummaryAtMs > 0L },
                meanMagnitudeG = json.optNonNegativeDoubleOrNull("motion_summary_mean_magnitude_g")
                    ?.takeIf { motionSummaryAtMs > 0L },
                stdMagnitudeG = json.optNonNegativeDoubleOrNull("motion_summary_std_magnitude_g")
                    ?.takeIf { motionSummaryAtMs > 0L },
                minMagnitudeG = json.optNonNegativeDoubleOrNull("motion_summary_min_magnitude_g")
                    ?.takeIf { motionSummaryAtMs > 0L },
                maxMagnitudeG = json.optNonNegativeDoubleOrNull("motion_summary_max_magnitude_g")
                    ?.takeIf { motionSummaryAtMs > 0L },
                maxDeltaG = json.optNonNegativeDoubleOrNull("motion_summary_max_delta_g")
                    ?.takeIf { motionSummaryAtMs > 0L },
                meanXG = json.optDoubleOrNull("motion_summary_mean_x_g")?.takeIf { motionSummaryAtMs > 0L },
                meanYG = json.optDoubleOrNull("motion_summary_mean_y_g")?.takeIf { motionSummaryAtMs > 0L },
                meanZG = json.optDoubleOrNull("motion_summary_mean_z_g")?.takeIf { motionSummaryAtMs > 0L },
                stdXG = json.optNonNegativeDoubleOrNull("motion_summary_std_x_g")
                    ?.takeIf { motionSummaryAtMs > 0L },
                stdYG = json.optNonNegativeDoubleOrNull("motion_summary_std_y_g")
                    ?.takeIf { motionSummaryAtMs > 0L },
                stdZG = json.optNonNegativeDoubleOrNull("motion_summary_std_z_g")
                    ?.takeIf { motionSummaryAtMs > 0L },
                activeReason = json.optCleanString("motion_summary_active_reason")
                    .takeIf { motionSummaryAtMs > 0L },
                activeCount = if (motionSummaryAtMs > 0L) {
                    json.optNonNegativeInt("motion_summary_active_count")
                } else {
                    0
                },
                activeStreakDurationMs =
                    json.optNonNegativeLongOrNull("motion_summary_active_streak_duration_ms")
                        ?.takeIf { motionSummaryAtMs > 0L && it > 0L }
                        ?: 0L,
                activeStreakStartMs =
                    json.optNonNegativeLongOrNull("motion_summary_active_streak_start_ms")
                        ?.takeIf { motionSummaryAtMs > 0L && it > 0L }
                        ?: 0L
            )
            val parsedSamsungRawSensorProbeFields = SamsungRawSensorProbeFields(
                atMs = samsungRawSensorProbeAtMs,
                last = json.optJSONObject("samsung_raw_sensor_probe_last")
                    ?.takeIf { samsungRawSensorProbeAtMs > 0L },
                samples = json.optJSONArray("samsung_raw_sensor_probe_samples")
                    ?.takeIf { samsungRawSensorProbeAtMs > 0L },
                valueSensors = if (samsungRawSensorProbeAtMs > 0L) {
                    json.optStringList("samsung_raw_sensor_probe_value_sensors")
                } else {
                    emptyList()
                }
            )
            return HealthMetricsLatest(
                watchManufacturer = json.optCleanString("watch_manufacturer"),
                watchBrand = json.optCleanString("watch_brand"),
                watchModel = json.optCleanString("watch_model"),
                watchDevice = json.optCleanString("watch_device"),
                androidSdkInt = json.optIntOrNull("android_sdk_int")?.takeIf { it > 0 },
                appTargetSdkInt = json.optIntOrNull("app_target_sdk_int")?.takeIf { it > 0 },
                heartRateBpm = heartRateBpm,
                heartRateAtMs = if (heartRateBpm != null) heartRateAtMs else 0L,
                heartRateSource = json.optCleanString("heart_rate_source").takeIf { heartRateBpm != null },
                heartRateAccuracy = json.optCleanString("heart_rate_accuracy").takeIf { heartRateBpm != null },
                hrvRmssdMs = hrvRmssdMs,
                hrvAtMs = if (hrvRmssdMs != null) hrvAtMs else 0L,
                hrvSource = hrvSource.takeIf { hrvRmssdMs != null },
                heartRateBaselineBpm = json.optAcceptedHeartRateBpmOrNull("heart_rate_baseline_bpm"),
                heartRateBaselineSamples = json.optAcceptedHeartRateBaselineSamples(),
                heartRateBaselineUpdated = json.optBoolean("heart_rate_baseline_updated", false),
                heartRateBaselineStatus = json.optCleanString("heart_rate_baseline_status"),
                heartRateAvg1mBpm = heartRateAvg1mBpm,
                heartRateAvg5mBpm = heartRateAvg5mBpm,
                heartRateTrendBpmPerMin = heartRateTrendBpmPerMin,
                heartRateSamples1m = heartRateSamples1m,
                heartRateSamples5m = heartRateSamples5m,
                heartRateSampleQuality = if (hasAcceptedHeartRate) {
                    acceptedSampleQualityOrNull(heartRateSampleQuality)
                } else {
                    nonAcceptedSampleQualityOrNull(heartRateSampleQuality)
                },
                heartRateRejectedBpm = heartRateRejectedBpm,
                heartRateRejectedAtMs = heartRateRejectedAtMs,
                heartRateRejectedSampleAtMs = heartRateRejectedSampleAtMs,
                heartRateRejectedSource = json.optCleanString("heart_rate_rejected_source"),
                heartRateRejectedAccuracy = json.optCleanString("heart_rate_rejected_accuracy"),
                heartRateRejectedReason = heartRateRejectedReason,
                heartRateRejectedPreviousBpm = json.optAcceptedHeartRateBpmOrNull("heart_rate_rejected_previous_bpm"),
                heartRateRejectedPreviousAtMs = heartRateRejectedPreviousAtMs,
                heartRateRejectedElapsedMs = heartRateRejectedElapsedMs,
                hrvQuality = if (hasAcceptedHrv) hrvQualityDiagnosticOrNull(json.optDoubleOrNull("hrv_quality")) else null,
                hrvWindowMs = if (hasAcceptedHrv) {
                    hrvWindowMsDiagnosticOrNull(json.optDoubleOrNull("hrv_window_ms"))
                } else {
                    null
                },
                hrvWindowStartMs = if (hasAcceptedHrv) {
                    hrvWindowStartMsDiagnosticOrNull(
                        json.optNonNegativeLongOrNull("hrv_window_start_ms"),
                        hrvWindowEndMs ?: hrvAtMs
                    ) ?: 0L
                } else {
                    0L
                },
                hrvWindowEndMs = if (hasAcceptedHrv) {
                    hrvWindowEndMs ?: hrvAtMs.takeIf { it > 0L } ?: 0L
                } else {
                    0L
                },
                hrvMeanHeartRateBpm = if (hasAcceptedHrv) {
                    hrvMeanHeartRateDiagnosticOrNull(json.optDoubleOrNull("hrv_mean_heart_rate_bpm"))
                } else {
                    null
                },
                hrvSdnnMs = if (hasAcceptedHrv) hrvSdnnMsDiagnosticOrNull(json.optDoubleOrNull("hrv_sdnn_ms")) else null,
                hrvPnn50Pct = if (hasAcceptedHrv) hrvPnn50PctDiagnosticOrNull(json.optDoubleOrNull("hrv_pnn50_pct")) else null,
                hrvAvg1mMs = hrvAvg1mMs,
                hrvAvg5mMs = hrvAvg5mMs,
                hrvTrendMsPerMin = hrvTrendMsPerMin,
                hrvSamples1m = hrvSamples1m,
                hrvSamples5m = hrvSamples5m,
                hrvCleanRrCount = if (hasAcceptedHrv) json.optNonNegativeInt("hrv_clean_rr_count") else 0,
                hrvRawRrCount = if (hasAcceptedHrv) json.optNonNegativeInt("hrv_raw_rr_count") else 0,
                hrvRejectedRrCount = if (hasAcceptedHrv) json.optNonNegativeInt("hrv_rejected_rr_count") else 0,
                hrvLowConfidenceRrCount = if (hasAcceptedHrv) json.optNonNegativeInt("hrv_low_confidence_rr_count") else 0,
                hrvSampleQuality = if (hasAcceptedHrv) {
                    acceptedSampleQualityOrNull(hrvSampleQuality)
                } else {
                    nonAcceptedSampleQualityOrNull(hrvSampleQuality)
                },
                hrvRmssdRejectedMs = json.optDoubleOrNull("hrv_rmssd_rejected_ms"),
                hrvRmssdRejectedAtMs = hrvRmssdRejectedAtMs,
                hrvRmssdRejectedSampleAtMs = hrvRmssdRejectedSampleAtMs,
                hrvRmssdRejectedSource = json.optCleanString("hrv_rmssd_rejected_source"),
                hrvRmssdRejectedReason = json.optCleanString("hrv_rmssd_rejected_reason"),
                hrvRmssdRejectedQuality = hrvQualityDiagnosticOrNull(json.optDoubleOrNull("hrv_rmssd_rejected_quality")),
                hrvRmssdRejectedWindowMs = hrvWindowMsDiagnosticOrNull(json.optDoubleOrNull("hrv_rmssd_rejected_window_ms")),
                hrvRmssdRejectedWindowStartMs = hrvRmssdRejectedWindowStartMs,
                hrvRmssdRejectedWindowEndMs = hrvRmssdRejectedWindowEndMs,
                hrvRmssdRejectedMeanHeartRateBpm = hrvMeanHeartRateDiagnosticOrNull(
                    json.optDoubleOrNull("hrv_rmssd_rejected_mean_heart_rate_bpm")
                ),
                hrvRmssdRejectedReferenceHeartRateBpm = hrvMeanHeartRateDiagnosticOrNull(
                    json.optDoubleOrNull("hrv_rmssd_rejected_reference_heart_rate_bpm")
                ),
                hrvRmssdRejectedReferenceHeartRateAtMs = hrvRmssdRejectedReferenceHeartRateAtMs,
                hrvRmssdRejectedReferenceHeartRateSource = json.optCleanString(
                    "hrv_rmssd_rejected_reference_heart_rate_source"
                ),
                hrvRmssdRejectedPreviousMs = json.optAcceptedHrvRmssdMsOrNull("hrv_rmssd_rejected_previous_ms"),
                hrvRmssdRejectedPreviousAtMs = hrvRmssdRejectedPreviousAtMs,
                hrvRmssdRejectedCleanRrCount = json.optNonNegativeInt("hrv_rmssd_rejected_clean_rr_count"),
                hrvRmssdRejectedRawRrCount = json.optNonNegativeInt("hrv_rmssd_rejected_raw_rr_count"),
                hrvRmssdRejectedRrCount = json.optNonNegativeInt("hrv_rmssd_rejected_rr_count"),
                hrvRmssdRejectedLowConfidenceRrCount = json.optNonNegativeInt(
                    "hrv_rmssd_rejected_low_confidence_rr_count"
                ),
                hrvBaselineRmssdMs = json.optAcceptedHrvRmssdMsOrNull("hrv_baseline_rmssd_ms"),
                hrvBaselineSamples = json.optAcceptedHrvBaselineSamples(),
                hrvBaselineUpdated = json.optBoolean("hrv_baseline_updated", false),
                hrvBaselineStatus = json.optCleanString("hrv_baseline_status"),
                heartRateAvailable = json.optBoolean("heart_rate_available", false),
                heartRateMeasureAvailable = json.optBoolean("heart_rate_measure_available", false),
                heartRateAvailabilityAtMs = heartRateAvailabilityAtMs,
                heartRateAvailabilitySource = json.optCleanString("heart_rate_availability_source"),
                heartRateAvailabilityReason = json.optCleanString("heart_rate_availability_reason"),
                hrvAvailable = hrvAvailable,
                hrvAvailabilityAtMs = hrvAvailabilityAtMs,
                hrvAvailabilitySource = json.optCleanString("hrv_availability_source"),
                hrvAvailabilityReason = json.optCleanString("hrv_availability_reason"),
                stepsDaily = stepsDaily,
                stepsDailyAtMs = if (stepsDaily != null) stepsDailyAtMs else 0L,
                caloriesDaily = caloriesDaily,
                caloriesDailyAtMs = if (caloriesDaily != null) caloriesDailyAtMs else 0L,
                distanceDailyM = distanceDailyM,
                distanceDailyMAtMs = if (distanceDailyM != null) distanceDailyMAtMs else 0L,
                stepsDelta = stepsDelta,
                stepsDeltaWindowMs = stepsDeltaWindowMs,
                stepsPerMin = stepsPerMin,
                stepsPerMinAtMs = if (stepsPerMin != null) stepsPerMinAtMs else 0L,
                caloriesDelta = caloriesDelta,
                caloriesDeltaWindowMs = caloriesDeltaWindowMs,
                caloriesPerMin = caloriesPerMin,
                caloriesPerMinAtMs = if (caloriesPerMin != null) caloriesPerMinAtMs else 0L,
                distanceDeltaM = distanceDeltaM,
                distanceDeltaWindowMs = distanceDeltaWindowMs,
                distanceMPerMin = distanceMPerMin,
                distanceMPerMinAtMs = if (distanceMPerMin != null) distanceMPerMinAtMs else 0L,
                movementActive = movementActive,
                movementAtMs = if (movementActive) movementAtMs else 0L,
                movementSource = json.optCleanString("movement_source"),
                activityState = activityState,
                exerciseType = exerciseType,
                activityAtMs = if (activityState != null || exerciseType != null) activityAtMs else 0L,
                dailyMetricRejectedMetric = json.optCleanString("daily_metric_rejected_metric"),
                dailyMetricRejectedValue = json.optDoubleOrNull("daily_metric_rejected_value"),
                dailyMetricRejectedAtMs = dailyMetricRejectedAtMs,
                dailyMetricRejectedSampleAtMs = dailyMetricRejectedSampleAtMs,
                dailyMetricRejectedSource = json.optCleanString("daily_metric_rejected_source"),
                dailyMetricRejectedReason = json.optCleanString("daily_metric_rejected_reason"),
                userActivityRejectedState = json.optCleanString("user_activity_rejected_state"),
                userActivityRejectedExerciseType = json.optCleanString("user_activity_rejected_exercise_type"),
                userActivityRejectedAtMs = userActivityRejectedAtMs,
                userActivityRejectedSampleAtMs = userActivityRejectedSampleAtMs,
                userActivityRejectedSource = json.optCleanString("user_activity_rejected_source"),
                userActivityRejectedReason = json.optCleanString("user_activity_rejected_reason"),
                stressScore = stressScore,
                stressAvailable = stressAvailable,
                stressDisplayable = stressAvailable && json.optBoolean("stress_displayable", false),
                stressConfidenceTier = json.optString("stress_confidence_tier", "unavailable"),
                stressDisplayState = json.optString("stress_display_state", "unavailable"),
                stressStaleAfterMs = json.optNonNegativeLongOrNull("stress_stale_after_ms") ?: 0L,
                stressRetainedLastKnown = json.optBoolean("stress_retained_last_known", false),
                stressLevel = stressLevel,
                stressConfidence = stressConfidence,
                stressShortText = stressShortText,
                stressLabel = stressLabel,
                stressAtMs = stressAtMs,
                stressCalculatedAtMs = json.optNonNegativeLongOrNull("stress_calculated_at_ms")
                    ?.takeIf { it > 0L }
                    ?: 0L,
                stressPrimaryDriver = json.optCleanString("stress_primary_driver")
                    ?: StressInsightSummary.DRIVER_UNKNOWN,
                stressInsightTitle = json.optCleanString("stress_insight_title"),
                stressInsightHeadline = json.optCleanString("stress_insight_headline"),
                stressInsightMessage = json.optCleanString("stress_insight_message"),
                stressDrivers = json.optStressEvidenceTokenList("stress_drivers"),
                stressDisplayBlockers = json.optStressEvidenceTokenList("stress_display_blockers"),
                stressModelVersion = json.optCleanString("stress_model_version"),
                stressHeartRateScore = json.optDoubleOrNull("stress_heart_rate_score")
                    ?.takeIf { it in 0.0..100.0 },
                stressHrvScore = json.optDoubleOrNull("stress_hrv_score")
                    ?.takeIf { it in 0.0..100.0 },
                stressEdaScore = json.optDoubleOrNull("stress_eda_score")
                    ?.takeIf { it in 0.0..100.0 },
                stressHeartRateWeight = json.optDoubleOrNull("stress_heart_rate_weight")
                    ?.takeIf { it in 0.0..1.0 },
                stressHrvWeight = json.optDoubleOrNull("stress_hrv_weight")
                    ?.takeIf { it in 0.0..1.0 },
                stressEdaWeight = json.optDoubleOrNull("stress_eda_weight")
                    ?.takeIf { it in 0.0..1.0 },
                stressHeartRateBaselineMaturity = json.optDoubleOrNull("stress_heart_rate_baseline_maturity")
                    ?.takeIf { it in 0.0..1.0 },
                stressHrvBaselineMaturity = json.optDoubleOrNull("stress_hrv_baseline_maturity")
                    ?.takeIf { it in 0.0..1.0 },
                stressHrvQualityWeight = json.optDoubleOrNull("stress_hrv_quality_weight")
                    ?.takeIf { it in 0.0..1.0 },
                stressHrvDiagnosticAdjustment = json.optDoubleOrNull("stress_hrv_diagnostic_adjustment")
                    ?.takeIf { it in -10.0..10.0 },
                stressSignalAlignment = stressSignalAlignment,
                stressSignalConfidenceAdjustment = stressSignalConfidenceAdjustmentOrNull(
                    json.optDoubleOrNull("stress_signal_confidence_adjustment")
                ).takeIf { stressSignalAlignment != null },
                stressSignalSkewMs = stressSignalSkewMsOrNull(
                    json.optNonNegativeLongOrNull("stress_signal_skew_ms")
                ).takeIf { stressSignalAlignment != null },
                stressHrOnlyFallback = json.optBoolean("stress_hr_only_fallback", false),
                stressHrvOnlyFallback = json.optBoolean("stress_hrv_only_fallback", false),
                healthServicesMeasureDataTypes = json.optStringList("health_services_measure_data_types"),
                healthServicesPassiveDataTypes = json.optStringList("health_services_passive_data_types"),
                samsungHealthSensorTrackerTypes = json.optStringList("samsung_health_sensor_tracker_types"),
                samsungHealthSensorStartedTrackerTypes =
                    json.optStringList("samsung_health_sensor_started_tracker_types"),
                samsungHealthSensorTrackerStartErrors =
                    json.optStringList("samsung_health_sensor_tracker_start_errors"),
                samsungHealthSensorCorePermissions =
                    json.optStringList("samsung_health_sensor_core_permissions"),
                samsungHealthSensorAdvancedPermissions =
                    json.optStringList("samsung_health_sensor_advanced_permissions"),
                samsungHealthSensorMissingCorePermissions =
                    json.optStringList("samsung_health_sensor_missing_core_permissions"),
                samsungHealthSensorMissingAdvancedPermissions =
                    json.optStringList("samsung_health_sensor_missing_advanced_permissions"),
                samsungHealthSensorSdkAvailable = json.optNullableBoolean("samsung_health_sensor_sdk_available"),
                samsungHealthPlatformConnected = json.optNullableBoolean("samsung_health_platform_connected"),
                samsungHealthConnectionErrorCode = json.optIntOrNull("samsung_health_connection_error_code"),
                samsungHealthConnectionErrorName = json.optCleanString("samsung_health_connection_error_name"),
                samsungHealthConnectionResolutionAvailable =
                    json.optNullableBoolean("samsung_health_connection_resolution_available"),
                samsungHeartRateIbiSupported = json.optNullableBoolean("samsung_heart_rate_ibi_supported"),
                samsungHeartRateTrackerStarted = json.optNullableBoolean("samsung_heart_rate_tracker_started"),
                samsungHeartRateContinuousRuntime = SamsungHeartRateContinuousRuntime.fromJson(json),
                samsungPpgContinuousSupported = json.optNullableBoolean("samsung_ppg_continuous_supported"),
                samsungEdaContinuousSupported = json.optNullableBoolean("samsung_eda_continuous_supported"),
                samsungEdaTrackerStarted = json.optNullableBoolean("samsung_eda_tracker_started"),
                samsungMfBiaOnDemandSupported = json.optNullableBoolean("samsung_mf_bia_on_demand_supported"),
                heartRateMeasureSupported = json.optNullableBoolean("heart_rate_measure_supported"),
                heartRatePassiveSupported = json.optNullableBoolean("heart_rate_passive_supported"),
                dailyStepsSupported = json.optNullableBoolean("daily_steps_supported"),
                dailyCaloriesSupported = json.optNullableBoolean("daily_calories_supported"),
                dailyDistanceSupported = json.optNullableBoolean("daily_distance_supported"),
                rawHeartBeatSensorAvailable = json.optNullableBoolean("raw_heart_beat_sensor_available"),
                rawHeartBeatSensorName = json.optCleanString("raw_heart_beat_sensor_name")
                    .takeIf { json.optNullableBoolean("raw_heart_beat_sensor_available") == true },
                rawHeartRateSensorAvailable = json.optNullableBoolean("raw_heart_rate_sensor_available"),
                rawHeartRateSensorName = json.optCleanString("raw_heart_rate_sensor_name")
                    .takeIf { json.optNullableBoolean("raw_heart_rate_sensor_available") == true },
                passiveHeartRateAvailable = json.optBoolean("passive_heart_rate_available", false),
                passiveHeartRateAvailabilityAtMs = passiveHeartRateAvailabilityAtMs,
                passiveHeartRateAvailabilitySource = json.optCleanString("passive_heart_rate_availability_source"),
                passiveHeartRateAvailabilityReason = json.optCleanString("passive_heart_rate_availability_reason"),
                edaAvailable = json.optBoolean("eda_available", false),
                edaAtMs = json.optNonNegativeLongOrNull("eda_at_ms")?.takeIf { it > 0L } ?: 0L,
                edaSkinConductanceUs = json.optNonNegativeDoubleOrNull("eda_skin_conductance_us")
                    ?.takeIf { (json.optNonNegativeLongOrNull("eda_at_ms") ?: 0L) > 0L },
                edaStatus = json.optIntOrNull("eda_status"),
                edaSource = json.optCleanString("eda_source"),
                edaRawTimestamp = json.optNonNegativeLongOrNull("eda_raw_timestamp"),
                edaTimestampMode = json.optCleanString("eda_timestamp_mode"),
                edaAvailabilityAtMs = json.optNonNegativeLongOrNull("eda_availability_at_ms")
                    ?.takeIf { it > 0L }
                    ?: 0L,
                edaAvailabilitySource = json.optCleanString("eda_availability_source"),
                edaAvailabilityReason = json.optCleanString("eda_availability_reason"),
                edaSampleQuality = json.optCleanString("eda_sample_quality"),
                passiveActivityAvailable = json.optBoolean("passive_activity_available", false),
                passiveActivityAvailabilityAtMs = passiveActivityAvailabilityAtMs,
                passiveActivityAvailabilitySource = json.optCleanString("passive_activity_availability_source"),
                passiveActivityAvailabilityReason = json.optCleanString("passive_activity_availability_reason"),
                dailyMetricsAvailable = json.optBoolean("daily_metrics_available", false),
                dailyMetricsAvailabilityAtMs = dailyMetricsAvailabilityAtMs,
                dailyMetricsAvailabilitySource = json.optCleanString("daily_metrics_availability_source"),
                dailyMetricsAvailabilityReason = json.optCleanString("daily_metrics_availability_reason"),
                healthCapabilitiesAtMs = json.optNonNegativeLongOrNull("health_capabilities_at_ms")
                    ?.takeIf { it > 0L }
                    ?: 0L,
                androidSensorCapabilitiesAtMs = json.optNonNegativeLongOrNull("android_sensor_capabilities_at_ms")
                    ?.takeIf { it > 0L }
                    ?: 0L,
                status = json.optString("status", json.optString("health_status", "unknown"))
            ).also { latest ->
                latest.motionSummaryFields = parsedMotionSummaryFields
                latest.samsungRawSensorProbeFields = parsedSamsungRawSensorProbeFields
                latest.stressPriorAudit = StressPriorAuditFields.fromJson(json)
            }
        }

        private fun JSONObject.optDoubleOrNull(key: String): Double? {
            if (!has(key) || isNull(key)) return null
            return optDouble(key, Double.NaN).takeIf { it.isFinite() }
        }

        private fun JSONObject.optIntOrNull(key: String): Int? {
            if (!has(key) || isNull(key)) return null
            val value = optDouble(key, Double.NaN).takeIf { it.isFinite() } ?: return null
            val intValue = value.toInt()
            return intValue.takeIf { value == it.toDouble() }
        }

        private fun JSONObject.optBaselineSamples(key: String, baselineKey: String): Int {
            if (has(key) && !isNull(key)) return optInt(key, 0)
            return if (optDoubleOrNull(baselineKey) != null) 1 else 0
        }

        private fun JSONObject.optCleanString(key: String): String? {
            return optString(key, "").trim().ifEmpty { null }
        }

        private fun JSONObject.optStringList(key: String): List<String> {
            val array = optJSONArray(key) ?: return emptyList()
            return buildList {
                for (i in 0 until array.length()) {
                    val item = array.optString(i, "").trim()
                    if (item.isNotEmpty()) add(item)
                }
            }
        }

        private fun JSONObject.optStressEvidenceTokenList(key: String): List<String> {
            val array = optJSONArray(key) ?: return emptyList()
            return buildList {
                for (i in 0 until array.length()) {
                    stressEvidenceTokenOrNull(array.optString(i, ""))?.let(::add)
                }
            }.distinct()
        }

        private fun JSONObject.optNullableBoolean(key: String): Boolean? {
            return if (has(key) && !isNull(key)) optBoolean(key) else null
        }

        private fun ageLabel(atMs: Long, nowMs: Long): String {
            if (atMs <= 0L) return "no sample"
            val ageSec = ((nowMs - atMs) / 1000L).coerceAtLeast(0L)
            return when {
                ageSec < 90L -> "${ageSec}s"
                ageSec < 90L * 60L -> "${ageSec / 60L}m"
                else -> "${ageSec / 3600L}h"
            }
        }
    }
}

private data class BaselineUpdate(
    val previous: Double?,
    val next: Double?,
    val samples: Int,
    val updated: Boolean,
    val status: String
)

private data class AcceptedHrvMismatchRejection(
    val mismatch: HrvHeartRateMismatch,
    val decisionAtMs: Long,
    val rmssdMs: Double,
    val atMs: Long,
    val source: String?,
    val quality: Double?,
    val windowMs: Double?,
    val windowStartMs: Long?,
    val windowEndMs: Long?,
    val meanHeartRateBpm: Double?,
    val cleanRrCount: Int,
    val rawRrCount: Int,
    val rejectedRrCount: Int,
    val lowConfidenceRrCount: Int,
    val exerciseContext: Boolean,
    val movementContext: Boolean
)

typealias HealthPresentationUpdateListener = (HealthMetricsLatest, Long, String) -> Unit

class HealthMetricsStore(
    private val context: Context,
    private val presentationUpdateListener: HealthPresentationUpdateListener? = null
) {
    private val prefs = context.getSharedPreferences("health_metrics", Context.MODE_PRIVATE)
    private val dayFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val batchFormat = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US)

    @Synchronized
    fun appendHeartRate(bpm: Double, source: String, accuracy: String? = null, atMs: Long = System.currentTimeMillis()) {
        val receivedAtMs = System.currentTimeMillis()
        val latestBefore = readLatestJson()
        val previousSample = previousAcceptedHeartRateSampleOrNull(latestBefore)
        val previousBpm = previousSample?.bpm
        val previousAtMs = previousSample?.atMs ?: 0L
        val previousSource = previousSample?.source
        val incompleteHeartRateMemory = prefs.hasIncompleteAcceptedHeartRateSampleMemory()
        val duplicateDecision = heartRateDuplicateDecision(
            bpm = bpm,
            atMs = atMs,
            source = source,
            previousBpm = previousBpm,
            previousAtMs = previousAtMs,
            previousSource = previousSource
        )

        val exerciseContext = hasFreshExerciseContext(latestBefore, atMs)
        val movementContext = hasFreshMovementContext(latestBefore, atMs)
        val quality = HealthMetricsMath.heartRateSampleQuality(
            bpm = bpm,
            atMs = atMs,
            previousBpm = previousBpm,
            previousAtMs = previousAtMs,
            exerciseContext = exerciseContext,
            movementContext = movementContext,
            accuracy = accuracy,
            nowMs = receivedAtMs,
            previousRejectedBpm = latestBefore.optAcceptedHeartRateBpmOrNull("heart_rate_rejected_bpm"),
            previousRejectedAtMs = latestBefore.optNonNegativeLongOrNull("heart_rate_rejected_sample_at_ms")
                ?: latestBefore.optNonNegativeLongOrNull("heart_rate_rejected_at_ms")
                ?: 0L,
            previousRejectedReason = latestBefore.optCleanString("heart_rate_rejected_reason")
        )
        if (!quality.accepted) {
            val decisionAtMs = healthSignalDecisionTimestamp(atMs, receivedAtMs, quality.reason)
            if (shouldSkipBatteryProfileRejectedHeartRateDiagnostic(source, quality.reason, decisionAtMs)) {
                return
            }
            appendRejectedHeartRate(bpm, source, accuracy, atMs, decisionAtMs, quality, exerciseContext, movementContext)
            val lowerPriorityFreshSourceReason = lowerPriorityFreshAcceptedHeartRateSourceReason(
                atMs = atMs,
                source = source,
                previousBpm = previousBpm,
                previousAtMs = previousAtMs,
                previousSource = previousSource,
                nowMs = receivedAtMs
            )
            val latest = updateLatest(triggerEvent = "heart-rate-rejected") { latest ->
                val markCurrentSampleRejected = lowerPriorityFreshSourceReason == null &&
                    rejectedHeartRateMarksCurrentSampleRejected(duplicateDecision)
                if (
                    lowerPriorityFreshSourceReason == null &&
                    rejectedHeartRateClearsContactDependentVitalsForSample(quality.reason, duplicateDecision)
                ) {
                    clearAcceptedContactDependentVitalsLatestFields(latest)
                    clearAcceptedHeartRateSampleMemory()
                    clearAcceptedHrvSampleMemory()
                } else if (
                    lowerPriorityFreshSourceReason == null &&
                    rejectedHeartRateClearsAcceptedHeartRateForSample(quality.reason, duplicateDecision)
                ) {
                    clearAcceptedHeartRateLatestFields(latest)
                    clearAcceptedHeartRateSampleMemory()
                }
                putRejectedHeartRateLatestFields(
                    latest = latest,
                    bpm = bpm,
                    atMs = decisionAtMs,
                    sampleAtMs = atMs,
                    source = source,
                    accuracy = accuracy,
                    quality = quality,
                    markCurrentSampleRejected = markCurrentSampleRejected
                )
                if (markCurrentSampleRejected) {
                    latest.put("heart_rate_baseline_updated", false)
                    latest.put("heart_rate_baseline_status", "heart_rate_rejected")
                    latest.put("heart_rate_baseline_at_ms", decisionAtMs)
                }
                latest.put("status", "tracking")
                putStressFields(latest, decisionAtMs)
            }
            maybeAppendStress(latest)
            AppLog.d(TAG, "Rejected HR sample ${String.format(Locale.US, "%.0f", bpm)} bpm reason=${quality.reason}")
            return
        }
        val lowerPriorityReason = lowerPriorityFreshHeartRateSourceReason(
            quality = quality,
            atMs = atMs,
            source = source,
            previousBpm = previousBpm,
            previousAtMs = previousAtMs,
            previousSource = previousSource,
            nowMs = receivedAtMs
        )
        if (lowerPriorityReason != null) {
            val shouldEmitDeferredDiagnostic = !shouldSkipBatteryProfileDeferredHeartRateDiagnostic(
                bpm = bpm,
                source = source,
                previousSource = previousSource,
                previousBpm = previousBpm,
                reason = lowerPriorityReason,
                atMs = atMs
            )
            if (shouldEmitDeferredDiagnostic) {
                appendDeferredHeartRate(
                    bpm = bpm,
                    source = source,
                    previousSource = previousSource,
                    previousBpm = previousBpm,
                    previousAtMs = previousAtMs,
                    accuracy = accuracy,
                    atMs = atMs,
                    reason = lowerPriorityReason
                )
                AppLog.d(
                    TAG,
                    "Deferred lower-priority HR sample ${String.format(Locale.US, "%.0f", bpm)} bpm from $source " +
                        "while ${previousSource ?: "unknown"} is fresh"
                )
            }
            return
        }
        if (heartRateDuplicateShouldDropWithoutDiagnostics(duplicateDecision, quality)) {
            return
        }
        val acceptedHrvMismatchRejection = acceptedHrvMismatchRejectionFrom(
            latest = latestBefore,
            referenceHeartRateBpm = bpm,
            referenceHeartRateAtMs = atMs,
            referenceHeartRateSource = source
        )
        val acceptedHrvMismatchBaselineUpdate = acceptedHrvMismatchRejection
            ?.let { hrvBaselineRejection(it.mismatch.reason) }
        if (duplicateDecision == HeartRateDuplicateDecision.UpgradeSource) {
            if (acceptedHrvMismatchRejection != null && acceptedHrvMismatchBaselineUpdate != null) {
                appendAcceptedHrvMismatchRejection(
                    rejection = acceptedHrvMismatchRejection,
                    baselineUpdate = acceptedHrvMismatchBaselineUpdate
                )
            }
            val latest = updateLatest(triggerEvent = "heart-rate-source-upgrade") { latest ->
                latest.put("heart_rate_bpm", bpm)
                latest.put("heart_rate_at_ms", atMs)
                if (source.isNotBlank()) {
                    latest.put("heart_rate_source", source)
                } else {
                    latest.remove("heart_rate_source")
                }
                if (!accuracy.isNullOrBlank()) {
                    latest.put("heart_rate_accuracy", accuracy)
                } else {
                    latest.remove("heart_rate_accuracy")
                }
                latest.put("heart_rate_sample_quality", quality.reason)
                putAcceptedHeartRateAvailabilityFields(latest, source, atMs)
                if (acceptedHrvMismatchRejection != null && acceptedHrvMismatchBaselineUpdate != null) {
                    putAcceptedHrvMismatchRejectionFields(
                        latest = latest,
                        rejection = acceptedHrvMismatchRejection,
                        baselineUpdate = acceptedHrvMismatchBaselineUpdate
                    )
                }
                latest.put("status", "tracking")
                putStressFields(latest, atMs)
            }
            prefs.edit()
                .putDouble(KEY_LAST_HR_SAMPLE_BPM, bpm)
                .putLong(KEY_LAST_HR_SAMPLE_AT_MS, atMs)
                .putString(KEY_LAST_HR_SAMPLE_SOURCE, source)
                .apply()
            maybeAppendStress(latest)
            AppLog.d(
                TAG,
                "Upgraded duplicate HR sample source ${previousSource ?: "unknown"} -> $source " +
                    "at ${String.format(Locale.US, "%.0f", bpm)} bpm"
            )
            return
        }
        if (
            !incompleteHeartRateMemory &&
            shouldSkipBatteryProfileHeartRateUpdate(bpm, source, atMs, previousBpm, previousAtMs, previousSource, receivedAtMs)
        ) {
            return
        }

        val baselineUpdate = updateHeartRateBaseline(bpm, exerciseContext, movementContext)
        append(
            JSONObject().apply {
                put("type", "heart_rate")
                put("timestamp_ms", atMs)
                put("heart_rate_bpm", bpm)
                put("source", source)
                put("heart_rate_sample_quality", quality.reason)
                put("heart_rate_baseline_updated", baselineUpdate.updated)
                put("heart_rate_baseline_status", baselineUpdate.status)
                baselineUpdate.previous?.let { put("heart_rate_baseline_previous_bpm", it) }
                baselineUpdate.next?.let { put("heart_rate_baseline_bpm", it) }
                put("heart_rate_baseline_samples", baselineUpdate.samples)
                if (!accuracy.isNullOrBlank()) put("accuracy", accuracy)
            }
        )
        if (acceptedHrvMismatchRejection != null && acceptedHrvMismatchBaselineUpdate != null) {
            appendAcceptedHrvMismatchRejection(
                rejection = acceptedHrvMismatchRejection,
                baselineUpdate = acceptedHrvMismatchBaselineUpdate
            )
        }
        val latest = updateLatest(triggerEvent = "heart-rate-sample") { latest ->
            val summary = rememberHeartRateSample(bpm, atMs, source)
            latest.put("heart_rate_bpm", bpm)
            latest.put("heart_rate_at_ms", atMs)
            if (source.isNotBlank()) {
                latest.put("heart_rate_source", source)
            } else {
                latest.remove("heart_rate_source")
            }
            if (!accuracy.isNullOrBlank()) {
                latest.put("heart_rate_accuracy", accuracy)
            } else {
                latest.remove("heart_rate_accuracy")
            }
            latest.put("heart_rate_sample_quality", quality.reason)
            putBaselineStatusFields(
                latest = latest,
                prefix = "heart_rate",
                update = baselineUpdate,
                atMs = atMs
            )
            putHeartRateSummaryFields(latest, summary)
            putAcceptedHeartRateAvailabilityFields(latest, source, atMs)
            if (acceptedHrvMismatchRejection != null && acceptedHrvMismatchBaselineUpdate != null) {
                putAcceptedHrvMismatchRejectionFields(
                    latest = latest,
                    rejection = acceptedHrvMismatchRejection,
                    baselineUpdate = acceptedHrvMismatchBaselineUpdate
                )
            }
            latest.put("status", "tracking")
            putStressFields(latest, atMs)
        }
        maybeAppendStress(latest)
    }

    private fun previousAcceptedHeartRateSampleOrNull(latest: JSONObject): PreviousHeartRateSample? {
        return prefs.previousAcceptedHeartRateSampleOrNull() ?: latest.acceptedHeartRateSampleOrNull()
    }

    private fun android.content.SharedPreferences.previousAcceptedHeartRateSampleOrNull(): PreviousHeartRateSample? {
        val bpm = acceptedHeartRateBpmOrNull(getNullableDouble(KEY_LAST_HR_SAMPLE_BPM)) ?: return null
        val atMs = getLong(KEY_LAST_HR_SAMPLE_AT_MS, 0L).takeIf { it > 0L } ?: return null
        val source = getString(KEY_LAST_HR_SAMPLE_SOURCE, null)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return PreviousHeartRateSample(
            bpm = bpm,
            atMs = atMs,
            source = source
        )
    }

    private fun android.content.SharedPreferences.hasIncompleteAcceptedHeartRateSampleMemory(): Boolean {
        val hasBpm = contains(KEY_LAST_HR_SAMPLE_BPM)
        val hasAtMs = contains(KEY_LAST_HR_SAMPLE_AT_MS)
        val hasSource = contains(KEY_LAST_HR_SAMPLE_SOURCE)
        return (hasBpm || hasAtMs || hasSource) && !(hasBpm && hasAtMs && hasSource)
    }

    private fun JSONObject.acceptedHeartRateSampleOrNull(): PreviousHeartRateSample? {
        val sampleQuality = optCleanString("heart_rate_sample_quality")
        if (sampleQuality != null && acceptedSampleQualityOrNull(sampleQuality) == null) return null
        val bpm = optAcceptedHeartRateBpmOrNull("heart_rate_bpm") ?: return null
        val atMs = optNonNegativeLongOrNull("heart_rate_at_ms")?.takeIf { it > 0L } ?: return null
        val source = optCleanString("heart_rate_source") ?: return null
        return PreviousHeartRateSample(
            bpm = bpm,
            atMs = atMs,
            source = source
        )
    }

    private fun acceptedHrvMismatchRejectionFrom(
        latest: JSONObject,
        referenceHeartRateBpm: Double,
        referenceHeartRateAtMs: Long,
        referenceHeartRateSource: String?
    ): AcceptedHrvMismatchRejection? {
        val mismatch = acceptedHrvHeartRateMismatch(
            latest = latest,
            referenceHeartRateBpm = referenceHeartRateBpm,
            referenceHeartRateAtMs = referenceHeartRateAtMs,
            referenceHeartRateSource = referenceHeartRateSource
        ) ?: return null
        val rmssdMs = latest.optAcceptedHrvRmssdMsOrNull("hrv_rmssd_ms") ?: return null
        val hrvAtMs = latest.optNonNegativeLongOrNull("hrv_at_ms")?.takeIf { it > 0L } ?: return null
        val windowEndMs = hrvWindowEndMsDiagnosticOrNull(latest.optNonNegativeLongOrNull("hrv_window_end_ms"))
            ?: hrvAtMs
        val windowMs = hrvWindowMsDiagnosticOrNull(latest.optLatestDoubleOrNull("hrv_window_ms"))
        val windowStartMs = hrvWindowStartMsDiagnosticOrNull(
            latest.optNonNegativeLongOrNull("hrv_window_start_ms"),
            windowEndMs
        )
        return AcceptedHrvMismatchRejection(
            mismatch = mismatch,
            decisionAtMs = maxOf(hrvAtMs, mismatch.referenceHeartRateAtMs),
            rmssdMs = rmssdMs,
            atMs = hrvAtMs,
            source = latest.optLatestCleanString("hrv_source"),
            quality = hrvQualityDiagnosticOrNull(latest.optLatestDoubleOrNull("hrv_quality")),
            windowMs = windowMs,
            windowStartMs = windowStartMs,
            windowEndMs = windowEndMs,
            meanHeartRateBpm = hrvMeanHeartRateDiagnosticOrNull(
                latest.optLatestDoubleOrNull("hrv_mean_heart_rate_bpm")
            ),
            cleanRrCount = latest.optNonNegativeInt("hrv_clean_rr_count"),
            rawRrCount = latest.optNonNegativeInt("hrv_raw_rr_count"),
            rejectedRrCount = latest.optNonNegativeInt("hrv_rejected_rr_count"),
            lowConfidenceRrCount = latest.optNonNegativeInt("hrv_low_confidence_rr_count"),
            exerciseContext = hasFreshExerciseContext(latest, hrvAtMs),
            movementContext = hasFreshMovementContext(latest, hrvAtMs)
        )
    }

    private fun appendAcceptedHrvMismatchRejection(
        rejection: AcceptedHrvMismatchRejection,
        baselineUpdate: BaselineUpdate
    ) {
        appendRejectedHrvRmssd(
            rmssdMs = rejection.rmssdMs,
            rrCount = rejection.cleanRrCount,
            source = rejection.source ?: "unknown",
            atMs = rejection.atMs,
            decisionAtMs = rejection.decisionAtMs,
            sampleAtMs = rejection.atMs,
            rawRrCount = rejection.rawRrCount,
            rejectedRrCount = rejection.rejectedRrCount,
            lowConfidenceRrCount = rejection.lowConfidenceRrCount,
            windowMs = rejection.windowMs,
            windowStartMs = rejection.windowStartMs,
            windowEndMs = rejection.windowEndMs,
            meanHeartRateBpm = rejection.meanHeartRateBpm,
            quality = rejection.quality,
            reason = rejection.mismatch.reason,
            exerciseContext = rejection.exerciseContext,
            movementContext = rejection.movementContext,
            baselineUpdate = baselineUpdate,
            referenceHeartRateBpm = rejection.mismatch.referenceHeartRateBpm,
            referenceHeartRateAtMs = rejection.mismatch.referenceHeartRateAtMs,
            referenceHeartRateSource = rejection.mismatch.referenceHeartRateSource,
            previousRmssdMs = rejection.rmssdMs,
            previousAtMs = rejection.atMs,
            clearAccepted = true
        )
    }

    private fun putAcceptedHrvMismatchRejectionFields(
        latest: JSONObject,
        rejection: AcceptedHrvMismatchRejection,
        baselineUpdate: BaselineUpdate
    ) {
        latest.put("hrv_available", true)
        clearAcceptedHrvSampleMemory()
        putRejectedHrvFields(
            latest = latest,
            rmssdMs = rejection.rmssdMs,
            atMs = rejection.decisionAtMs,
            sampleAtMs = rejection.atMs,
            source = rejection.source,
            reason = rejection.mismatch.reason,
            quality = rejection.quality,
            windowMs = rejection.windowMs,
            windowStartMs = rejection.windowStartMs,
            windowEndMs = rejection.windowEndMs,
            meanHeartRateBpm = rejection.meanHeartRateBpm,
            cleanRrCount = rejection.cleanRrCount,
            rawRrCount = rejection.rawRrCount,
            rejectedRrCount = rejection.rejectedRrCount,
            lowConfidenceRrCount = rejection.lowConfidenceRrCount,
            referenceHeartRateBpm = rejection.mismatch.referenceHeartRateBpm,
            referenceHeartRateAtMs = rejection.mismatch.referenceHeartRateAtMs,
            referenceHeartRateSource = rejection.mismatch.referenceHeartRateSource,
            previousRmssdMs = rejection.rmssdMs,
            previousAtMs = rejection.atMs
        )
        putBaselineStatusFields(
            latest = latest,
            prefix = "hrv",
            update = baselineUpdate,
            atMs = rejection.decisionAtMs
        )
    }

    private fun appendDeferredHeartRate(
        bpm: Double,
        source: String,
        previousSource: String?,
        previousBpm: Double?,
        previousAtMs: Long,
        accuracy: String?,
        atMs: Long,
        reason: String
    ) {
        append(
            JSONObject().apply {
                put("type", "heart_rate_deferred")
                put("timestamp_ms", atMs)
                if (bpm.isFinite()) put("heart_rate_bpm", bpm)
                put("source", source)
                previousSource?.takeIf { it.isNotBlank() }?.let { put("previous_source", it) }
                acceptedHeartRateBpmOrNull(previousBpm)
                    ?.let { put("previous_heart_rate_bpm", it) }
                if (previousAtMs > 0L) put("previous_heart_rate_at_ms", previousAtMs)
                put("reason", reason)
                put("updates_latest", false)
                put("updates_baseline", false)
                put("updates_rolling_window", false)
                if (!accuracy.isNullOrBlank()) put("accuracy", accuracy)
            }
        )
    }

    private fun appendRejectedHeartRate(
        bpm: Double,
        source: String,
        accuracy: String?,
        atMs: Long,
        decisionAtMs: Long,
        quality: HeartRateSampleQuality,
        exerciseContext: Boolean,
        movementContext: Boolean
    ) {
        append(
            JSONObject().apply {
                put("type", "heart_rate_rejected")
                put("timestamp_ms", decisionAtMs)
                if (atMs > 0L) put("sample_at_ms", atMs)
                rejectedHeartRateBpmDiagnosticOrNull(bpm, quality.reason)
                    ?.let { put("heart_rate_bpm", it) }
                put("source", source)
                put("reason", quality.reason)
                put("exercise_context", exerciseContext)
                put("movement_context", movementContext)
                put("heart_rate_baseline_updated", false)
                put("heart_rate_baseline_status", "heart_rate_rejected")
                quality.previousBpm?.let { put("previous_heart_rate_bpm", it) }
                if (quality.previousAtMs > 0L) put("previous_heart_rate_at_ms", quality.previousAtMs)
                quality.elapsedMs?.let { put("elapsed_ms", it) }
                if (!accuracy.isNullOrBlank()) put("accuracy", accuracy)
            }
        )
    }

    @Synchronized
    fun appendDailyMetric(name: String, value: Number, source: String, atMs: Long = System.currentTimeMillis()) {
        val receivedAtMs = System.currentTimeMillis()
        val metricValue = value.toDouble()
        val latestBefore = readLatestJson()
        val latestAcceptedAtMs = latestBefore.optNonNegativeLongOrNull("${name}_at_ms")?.takeIf { it > 0L } ?: 0L
        val rejectionReason = dailyMetricRejectionReason(
            metricName = name,
            value = metricValue,
            atMs = atMs,
            nowMs = receivedAtMs,
            latestAcceptedAtMs = latestAcceptedAtMs
        )
        if (rejectionReason != null) {
            val decisionAtMs = healthSignalDecisionTimestamp(atMs, receivedAtMs, rejectionReason)
            if (shouldSkipBatteryProfileRejectedDailyMetricDiagnostic(name, source, rejectionReason, decisionAtMs)) {
                return
            }
            appendRejectedDailyMetric(
                name = name,
                value = metricValue,
                source = source,
                atMs = atMs,
                decisionAtMs = decisionAtMs,
                reason = rejectionReason
            )
            val latest = updateLatest(triggerEvent = "daily-metric-rejected") { latest ->
                latest.put("daily_metric_rejected_metric", name)
                if (metricValue.isFinite()) {
                    latest.put("daily_metric_rejected_value", metricValue)
                } else {
                    latest.remove("daily_metric_rejected_value")
                }
                latest.put("daily_metric_rejected_at_ms", decisionAtMs)
                if (atMs > 0L) {
                    latest.put("daily_metric_rejected_sample_at_ms", atMs)
                } else {
                    latest.remove("daily_metric_rejected_sample_at_ms")
                }
                if (source.isNotBlank()) {
                    latest.put("daily_metric_rejected_source", source)
                } else {
                    latest.remove("daily_metric_rejected_source")
                }
                latest.put("daily_metric_rejected_reason", rejectionReason)
                latest.put("status", "tracking")
                putStressFields(latest, decisionAtMs)
            }
            maybeAppendStress(latest)
            AppLog.d(TAG, "Rejected daily metric $name reason=$rejectionReason")
            return
        }
        val previousValue = latestBefore.optDoubleOrNull(name)
        if (shouldSkipBatteryProfileDailyMetricUpdate(name, metricValue, previousValue, atMs, latestAcceptedAtMs)) {
            return
        }

        append(
            JSONObject().apply {
                put("type", "daily_metric")
                put("timestamp_ms", atMs)
                put("metric", name)
                put("value", metricValue)
                put("source", source)
            }
        )
        val latest = updateLatest(triggerEvent = "daily-metric") { latest ->
            val previousAtMs = latest.optNonNegativeLongOrNull("${name}_at_ms")?.takeIf { it > 0L } ?: 0L
            when (name) {
                "steps_daily" -> {
                    latest.put("steps_daily", metricValue)
                    putDailyMetricRate(
                        latest = latest,
                        atMs = atMs,
                        rate = HealthMetricsMath.dailyMetricRatePerMinute(
                            currentValue = metricValue,
                            atMs = atMs,
                            previousValue = previousValue,
                            previousAtMs = previousAtMs,
                            maxPerMinute = HealthMetricsMath.MAX_DAILY_STEPS_PER_MIN
                        ),
                        deltaKey = "steps_delta",
                        windowKey = "steps_delta_window_ms",
                        perMinuteKey = "steps_per_min",
                        currentValue = metricValue,
                        previousValue = previousValue,
                        previousAtMs = previousAtMs,
                        maxPerMinute = HealthMetricsMath.MAX_DAILY_STEPS_PER_MIN
                    )
                }
                "calories_daily" -> {
                    latest.put("calories_daily", metricValue)
                    putDailyMetricRate(
                        latest = latest,
                        atMs = atMs,
                        rate = HealthMetricsMath.dailyMetricRatePerMinute(
                            currentValue = metricValue,
                            atMs = atMs,
                            previousValue = previousValue,
                            previousAtMs = previousAtMs,
                            maxPerMinute = HealthMetricsMath.MAX_DAILY_CALORIES_PER_MIN
                        ),
                        deltaKey = "calories_delta",
                        windowKey = "calories_delta_window_ms",
                        perMinuteKey = "calories_per_min",
                        currentValue = metricValue,
                        previousValue = previousValue,
                        previousAtMs = previousAtMs,
                        maxPerMinute = HealthMetricsMath.MAX_DAILY_CALORIES_PER_MIN
                    )
                }
                "distance_daily_m" -> {
                    latest.put("distance_daily_m", metricValue)
                    putDailyMetricRate(
                        latest = latest,
                        atMs = atMs,
                        rate = HealthMetricsMath.dailyMetricRatePerMinute(
                            currentValue = metricValue,
                            atMs = atMs,
                            previousValue = previousValue,
                            previousAtMs = previousAtMs,
                            maxPerMinute = HealthMetricsMath.MAX_DAILY_DISTANCE_M_PER_MIN
                        ),
                        deltaKey = "distance_delta_m",
                        windowKey = "distance_delta_window_ms",
                        perMinuteKey = "distance_m_per_min",
                        currentValue = metricValue,
                        previousValue = previousValue,
                        previousAtMs = previousAtMs,
                        maxPerMinute = HealthMetricsMath.MAX_DAILY_DISTANCE_M_PER_MIN
                    )
                }
            }
            latest.put("${name}_at_ms", atMs)
            putMovementFields(latest, atMs)
            latest.put("daily_metrics_available", true)
            putAcceptedAvailabilityDiagnosticLatestFields(latest, "daily_metrics", atMs, source)
            latest.put("status", "tracking")
            putStressFields(latest, atMs)
        }
        maybeAppendStress(latest)
    }

    private fun shouldSkipBatteryProfileDailyMetricUpdate(
        name: String,
        currentValue: Double,
        previousValue: Double?,
        atMs: Long,
        previousAtMs: Long
    ): Boolean {
        if (previousAtMs <= 0L || atMs <= 0L) return false
        val elapsedMs = atMs - previousAtMs
        if (elapsedMs < 0L) return false
        val previous = previousValue?.takeIf { it.isFinite() } ?: return false
        val delta = abs(currentValue - previous)
        val threshold = when (name) {
            "steps_daily" -> RecorderBatteryLifePolicy.DAILY_STEPS_MIN_DELTA
            "calories_daily" -> RecorderBatteryLifePolicy.DAILY_CALORIES_MIN_DELTA
            "distance_daily_m" -> RecorderBatteryLifePolicy.DAILY_DISTANCE_MIN_DELTA_M
            else -> 0.0
        }
        val significantMovementDelta = delta >= threshold
        return elapsedMs < RecorderBatteryLifePolicy.DAILY_METRIC_MIN_UPDATE_INTERVAL_MS &&
            !significantMovementDelta
    }

    private fun shouldSkipBatteryProfileRejectedDailyMetricDiagnostic(
        name: String,
        source: String,
        reason: String,
        decisionAtMs: Long
    ): Boolean {
        val signature = listOf(
            name.ifBlank { "unknown" },
            source.ifBlank { "unknown" },
            reason.ifBlank { "unknown" }
        ).joinToString("|")
        return shouldSkipRepeatedBatteryDiagnostic(
            signature = signature,
            atMs = decisionAtMs,
            lastAtKey = KEY_LAST_DAILY_METRIC_REJECTION_DIAGNOSTIC_MS,
            lastSignatureKey = KEY_LAST_DAILY_METRIC_REJECTION_DIAGNOSTIC_SIGNATURE,
            minIntervalMs = RecorderBatteryLifePolicy.REJECTED_DAILY_METRIC_DIAGNOSTIC_MIN_INTERVAL_MS
        )
    }

    private fun shouldSkipBatteryProfileHeartRateUpdate(
        bpm: Double,
        source: String?,
        atMs: Long,
        previousBpm: Double?,
        previousAtMs: Long,
        previousSource: String?,
        nowMs: Long
    ): Boolean {
        if (previousAtMs <= 0L || atMs <= 0L) return false
        val elapsedMs = atMs - previousAtMs
        if (elapsedMs < 0L) return false
        if (!HealthSignalFreshness.isHeartRateFresh(previousAtMs, nowMs) && source != previousSource) return false
        val current = acceptedHeartRateBpmOrNull(bpm) ?: return false
        val previous = acceptedHeartRateBpmOrNull(previousBpm) ?: return false
        val attention = current >= RecorderBatteryLifePolicy.HEART_RATE_ATTENTION_BPM ||
            previous >= RecorderBatteryLifePolicy.HEART_RATE_ATTENTION_BPM
        if (heartRateBatteryProfilePresentationBand(current) != heartRateBatteryProfilePresentationBand(previous)) {
            return false
        }
        val minIntervalMs = if (attention) {
            RecorderBatteryLifePolicy.HEART_RATE_ATTENTION_MIN_UPDATE_INTERVAL_MS
        } else {
            RecorderBatteryLifePolicy.HEART_RATE_MIN_UPDATE_INTERVAL_MS
        }
        if (elapsedMs >= minIntervalMs) return false
        val minDelta = if (attention) {
            RecorderBatteryLifePolicy.HEART_RATE_ATTENTION_MIN_DELTA_BPM
        } else {
            RecorderBatteryLifePolicy.HEART_RATE_MIN_DELTA_BPM
        }
        return abs(current - previous) < minDelta
    }

    private fun heartRateBatteryProfilePresentationBand(bpm: Double): Int {
        val displayBpm = heartRateDisplayBpm(bpm).toDouble()
        return when {
            displayBpm >= HealthInsightPolicy.HR_MOVEMENT_CRITICAL_BPM -> 4
            displayBpm >= HealthInsightPolicy.HR_CRITICAL_BPM -> 3
            displayBpm >= HealthInsightPolicy.HR_HIGH_BPM -> 2
            displayBpm >= HealthInsightPolicy.HR_ATTENTION_BPM -> 1
            else -> 0
        }
    }

    private fun shouldSkipBatteryProfileRejectedHeartRateDiagnostic(
        source: String,
        reason: String,
        decisionAtMs: Long
    ): Boolean {
        val signature = listOf(
            source.ifBlank { "unknown" },
            reason.ifBlank { "unknown" }
        ).joinToString("|")
        return shouldSkipRepeatedBatteryDiagnostic(
            signature = signature,
            atMs = decisionAtMs,
            lastAtKey = KEY_LAST_HR_REJECTION_DIAGNOSTIC_MS,
            lastSignatureKey = KEY_LAST_HR_REJECTION_DIAGNOSTIC_SIGNATURE,
            minIntervalMs = RecorderBatteryLifePolicy.REJECTED_HEART_RATE_DIAGNOSTIC_MIN_INTERVAL_MS
        )
    }

    private fun shouldSkipBatteryProfileDeferredHeartRateDiagnostic(
        bpm: Double,
        source: String,
        previousSource: String?,
        previousBpm: Double?,
        reason: String,
        atMs: Long
    ): Boolean {
        val currentBand = acceptedHeartRateBpmOrNull(bpm)
            ?.let { heartRateBatteryProfilePresentationBand(it).toString() }
            ?: "invalid"
        val previousBand = acceptedHeartRateBpmOrNull(previousBpm)
            ?.let { heartRateBatteryProfilePresentationBand(it).toString() }
            ?: "missing"
        val signature = listOf(
            source.ifBlank { "unknown" },
            previousSource?.takeIf { it.isNotBlank() } ?: "unknown",
            reason.ifBlank { "unknown" },
            "current_band=$currentBand",
            "previous_band=$previousBand"
        ).joinToString("|")
        return shouldSkipRepeatedBatteryDiagnostic(
            signature = signature,
            atMs = atMs,
            lastAtKey = KEY_LAST_HR_DEFERRED_DIAGNOSTIC_MS,
            lastSignatureKey = KEY_LAST_HR_DEFERRED_DIAGNOSTIC_SIGNATURE,
            minIntervalMs = RecorderBatteryLifePolicy.REJECTED_HEART_RATE_DIAGNOSTIC_MIN_INTERVAL_MS
        )
    }

    private fun shouldSkipBatteryProfileAvailabilityDiagnostic(
        metric: String,
        available: Boolean,
        source: String,
        reason: String?,
        atMs: Long
    ): Boolean {
        val signature = listOf(
            metric.ifBlank { "unknown" },
            available.toString(),
            source.ifBlank { "unknown" },
            reason?.takeIf { it.isNotBlank() } ?: "none"
        ).joinToString("|")
        return shouldSkipRepeatedBatteryDiagnostic(
            signature = signature,
            atMs = atMs,
            lastAtKey = KEY_LAST_AVAILABILITY_DIAGNOSTIC_MS,
            lastSignatureKey = KEY_LAST_AVAILABILITY_DIAGNOSTIC_SIGNATURE,
            minIntervalMs = RecorderBatteryLifePolicy.AVAILABILITY_DIAGNOSTIC_MIN_INTERVAL_MS
        )
    }

    private fun shouldSkipRepeatedBatteryDiagnostic(
        signature: String,
        atMs: Long,
        lastAtKey: String,
        lastSignatureKey: String,
        minIntervalMs: Long
    ): Boolean {
        val diagnosticAtMs = atMs.takeIf { it > 0L } ?: System.currentTimeMillis()
        val signatureAtKey = "$lastAtKey:${Integer.toHexString(signature.hashCode())}"
        val lastAtMs = prefs.getLong(signatureAtKey, 0L)
        if (
            lastAtMs > 0L &&
            diagnosticAtMs >= lastAtMs &&
            diagnosticAtMs - lastAtMs < minIntervalMs
        ) {
            return true
        }
        prefs.edit()
            .putString(lastSignatureKey, signature)
            .putLong(lastAtKey, diagnosticAtMs)
            .putLong(signatureAtKey, diagnosticAtMs)
            .apply()
        return false
    }

    private fun appendRejectedDailyMetric(
        name: String,
        value: Double,
        source: String,
        atMs: Long,
        decisionAtMs: Long,
        reason: String
    ) {
        append(
            JSONObject().apply {
                put("type", "daily_metric_rejected")
                put("timestamp_ms", decisionAtMs)
                if (atMs > 0L) put("sample_at_ms", atMs)
                put("metric", name)
                if (value.isFinite()) put("value", value)
                put("source", source)
                put("reason", reason)
            }
        )
    }

    @Synchronized
    fun appendActivity(state: String, exerciseType: String?, source: String, atMs: Long = System.currentTimeMillis()) {
        val receivedAtMs = System.currentTimeMillis()
        val latestBefore = readLatestJson()
        val previousAtMs = latestBefore.optNonNegativeLongOrNull("activity_at_ms")?.takeIf { it > 0L } ?: 0L
        val rejectionReason = passiveActivityRejectionReason(
            state = state,
            atMs = atMs,
            nowMs = receivedAtMs,
            latestAcceptedAtMs = previousAtMs
        )
        if (rejectionReason != null) {
            val decisionAtMs = healthSignalDecisionTimestamp(atMs, receivedAtMs, rejectionReason)
            if (shouldSkipBatteryProfileRejectedActivityDiagnostic(state, exerciseType, source, rejectionReason, decisionAtMs)) {
                return
            }
            appendRejectedActivity(
                state = state,
                exerciseType = exerciseType,
                source = source,
                atMs = atMs,
                decisionAtMs = decisionAtMs,
                reason = rejectionReason
            )
            val latest = updateLatest(triggerEvent = "activity-rejected") { latest ->
                if (state.isNotBlank()) {
                    latest.put("user_activity_rejected_state", state)
                } else {
                    latest.remove("user_activity_rejected_state")
                }
                if (!exerciseType.isNullOrBlank()) {
                    latest.put("user_activity_rejected_exercise_type", exerciseType)
                } else {
                    latest.remove("user_activity_rejected_exercise_type")
                }
                latest.put("user_activity_rejected_at_ms", decisionAtMs)
                if (atMs > 0L) {
                    latest.put("user_activity_rejected_sample_at_ms", atMs)
                } else {
                    latest.remove("user_activity_rejected_sample_at_ms")
                }
                if (source.isNotBlank()) {
                    latest.put("user_activity_rejected_source", source)
                } else {
                    latest.remove("user_activity_rejected_source")
                }
                latest.put("user_activity_rejected_reason", rejectionReason)
                latest.put("status", "tracking")
                putStressFields(latest, decisionAtMs)
            }
            maybeAppendStress(latest)
            AppLog.d(TAG, "Rejected activity state reason=$rejectionReason")
            return
        }

        if (
            shouldSkipBatteryProfileActivityUpdate(
                state = state,
                exerciseType = exerciseType,
                atMs = atMs,
                previousState = latestBefore.optCleanString("activity_state"),
                previousExerciseType = latestBefore.optCleanString("exercise_type"),
                previousAtMs = previousAtMs
            )
        ) {
            return
        }

        append(
            JSONObject().apply {
                put("type", "user_activity")
                put("timestamp_ms", atMs)
                put("activity_state", state)
                if (!exerciseType.isNullOrBlank()) put("exercise_type", exerciseType)
                put("source", source)
            }
        )
        val latest = updateLatest(triggerEvent = "activity") { latest ->
            latest.put("activity_state", state)
            if (exerciseType.isNullOrBlank()) latest.remove("exercise_type") else latest.put("exercise_type", exerciseType)
            latest.put("activity_at_ms", atMs)
            if (source.isBlank()) latest.remove("activity_source") else latest.put("activity_source", source)
            putMovementFields(latest, atMs)
            latest.put("passive_activity_available", true)
            putAcceptedAvailabilityDiagnosticLatestFields(latest, "passive_activity", atMs, source)
            latest.put("status", "tracking")
            putStressFields(latest, atMs)
        }
        maybeAppendStress(latest)
    }

    @Synchronized
    fun appendMotionSummary(
        source: String,
        atMs: Long,
        windowStartMs: Long,
        windowDurationMs: Long,
        sampleCount: Int,
        meanMagnitudeG: Double,
        stdMagnitudeG: Double,
        maxDeltaG: Double,
        active: Boolean,
        sampleRateHz: Double? = null,
        minMagnitudeG: Double? = null,
        maxMagnitudeG: Double? = null,
        meanXG: Double? = null,
        meanYG: Double? = null,
        meanZG: Double? = null,
        stdXG: Double? = null,
        stdYG: Double? = null,
        stdZG: Double? = null,
        activeReason: String? = null
    ) {
        val previousStreakStartMs = prefs.getLong(KEY_MOTION_ACTIVE_STREAK_START_MS, 0L)
        val previousActiveCount = prefs.getInt(KEY_MOTION_ACTIVE_SUMMARY_COUNT, 0)
        val previousMotionAtMs = prefs.getLong(KEY_LAST_MOTION_SUMMARY_AT_MS, 0L)
        val continuesActiveStreak = active &&
            previousStreakStartMs > 0L &&
            previousActiveCount > 0 &&
            previousMotionAtMs > 0L &&
            atMs >= previousMotionAtMs &&
            atMs - previousMotionAtMs <= 2 * RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_SUMMARY_INTERVAL_MS
        val streakStartMs = if (active) {
            previousStreakStartMs
                .takeIf { continuesActiveStreak }
                ?: windowStartMs.takeIf { it > 0L }
                ?: atMs
        } else {
            0L
        }
        val activeCount = if (active) {
            if (continuesActiveStreak) (previousActiveCount + 1).coerceAtMost(Int.MAX_VALUE) else 1
        } else {
            0
        }
        val activeDurationMs = if (active && streakStartMs > 0L && atMs >= streakStartMs) {
            atMs - streakStartMs
        } else {
            0L
        }
        append(
            JSONObject().apply {
                put("type", "motion_summary")
                put("timestamp_ms", atMs)
                put("source", source)
                if (windowStartMs > 0L) put("window_start_ms", windowStartMs)
                if (windowDurationMs > 0L) put("window_duration_ms", windowDurationMs)
                put("sample_count", sampleCount.coerceAtLeast(0))
                sampleRateHz?.takeIf { it.isFinite() }?.let { put("sample_rate_hz", it) }
                if (meanMagnitudeG.isFinite()) put("mean_magnitude_g", meanMagnitudeG)
                if (stdMagnitudeG.isFinite()) put("std_magnitude_g", stdMagnitudeG)
                minMagnitudeG?.takeIf { it.isFinite() }?.let { put("min_magnitude_g", it) }
                maxMagnitudeG?.takeIf { it.isFinite() }?.let { put("max_magnitude_g", it) }
                if (maxDeltaG.isFinite()) put("max_delta_g", maxDeltaG)
                meanXG?.takeIf { it.isFinite() }?.let { put("mean_x_g", it) }
                meanYG?.takeIf { it.isFinite() }?.let { put("mean_y_g", it) }
                meanZG?.takeIf { it.isFinite() }?.let { put("mean_z_g", it) }
                stdXG?.takeIf { it.isFinite() }?.let { put("std_x_g", it) }
                stdYG?.takeIf { it.isFinite() }?.let { put("std_y_g", it) }
                stdZG?.takeIf { it.isFinite() }?.let { put("std_z_g", it) }
                activeReason?.takeIf { it.isNotBlank() }?.let { put("active_reason", it) }
                put("movement_active", active)
                put("motion_summary_active_count", activeCount)
                put("motion_summary_active_streak_duration_ms", activeDurationMs)
                if (streakStartMs > 0L) put("motion_summary_active_streak_start_ms", streakStartMs)
            }
        )
        val latest = updateLatest(triggerEvent = "motion-summary") { latest ->
            latest.put("motion_summary_active", active)
            latest.put("motion_summary_at_ms", atMs)
            latest.put("motion_summary_source", source)
            latest.put("motion_summary_sample_count", sampleCount.coerceAtLeast(0))
            if (windowDurationMs > 0L) latest.put("motion_summary_window_duration_ms", windowDurationMs)
            sampleRateHz?.takeIf { it.isFinite() }?.let { latest.put("motion_summary_sample_rate_hz", it) }
            if (meanMagnitudeG.isFinite()) latest.put("motion_summary_mean_magnitude_g", meanMagnitudeG)
            if (stdMagnitudeG.isFinite()) latest.put("motion_summary_std_magnitude_g", stdMagnitudeG)
            minMagnitudeG?.takeIf { it.isFinite() }?.let { latest.put("motion_summary_min_magnitude_g", it) }
            maxMagnitudeG?.takeIf { it.isFinite() }?.let { latest.put("motion_summary_max_magnitude_g", it) }
            if (maxDeltaG.isFinite()) latest.put("motion_summary_max_delta_g", maxDeltaG)
            meanXG?.takeIf { it.isFinite() }?.let { latest.put("motion_summary_mean_x_g", it) }
            meanYG?.takeIf { it.isFinite() }?.let { latest.put("motion_summary_mean_y_g", it) }
            meanZG?.takeIf { it.isFinite() }?.let { latest.put("motion_summary_mean_z_g", it) }
            stdXG?.takeIf { it.isFinite() }?.let { latest.put("motion_summary_std_x_g", it) }
            stdYG?.takeIf { it.isFinite() }?.let { latest.put("motion_summary_std_y_g", it) }
            stdZG?.takeIf { it.isFinite() }?.let { latest.put("motion_summary_std_z_g", it) }
            activeReason?.takeIf { it.isNotBlank() }?.let { latest.put("motion_summary_active_reason", it) }
            latest.put("motion_summary_active_count", activeCount)
            latest.put("motion_summary_active_streak_duration_ms", activeDurationMs)
            if (streakStartMs > 0L) {
                latest.put("motion_summary_active_streak_start_ms", streakStartMs)
            } else {
                latest.remove("motion_summary_active_streak_start_ms")
            }
            if (active) {
                latest.put("activity_state", "USER_ACTIVITY_ACTIVE")
                latest.remove("exercise_type")
                latest.put("activity_at_ms", atMs)
                latest.put("activity_source", source)
            } else if (latest.optCleanString("activity_source") == source) {
                latest.put("activity_state", "USER_ACTIVITY_STILL")
                latest.remove("exercise_type")
                latest.put("activity_at_ms", atMs)
                latest.put("activity_source", source)
            }
            putMovementFields(latest, atMs)
            latest.put("status", "tracking")
            putStressFields(latest, atMs)
        }
        maybeAppendStress(latest)
        prefs.edit()
            .putLong(KEY_MOTION_ACTIVE_STREAK_START_MS, streakStartMs)
            .putInt(KEY_MOTION_ACTIVE_SUMMARY_COUNT, activeCount)
            .putLong(KEY_LAST_MOTION_SUMMARY_AT_MS, atMs)
            .apply()
    }

    private fun shouldSkipBatteryProfileActivityUpdate(
        state: String,
        exerciseType: String?,
        atMs: Long,
        previousState: String?,
        previousExerciseType: String?,
        previousAtMs: Long
    ): Boolean {
        if (previousAtMs <= 0L || atMs <= 0L) return false
        val elapsedMs = atMs - previousAtMs
        if (elapsedMs < 0L) return false
        if (activityStateSignature(state, exerciseType) != activityStateSignature(previousState.orEmpty(), previousExerciseType)) {
            return false
        }
        return elapsedMs < RecorderBatteryLifePolicy.PASSIVE_ACTIVITY_MIN_UPDATE_INTERVAL_MS
    }

    private fun shouldSkipBatteryProfileRejectedActivityDiagnostic(
        state: String,
        exerciseType: String?,
        source: String,
        reason: String,
        decisionAtMs: Long
    ): Boolean {
        val signature = listOf(
            state.ifBlank { "blank" },
            exerciseType?.takeIf { it.isNotBlank() } ?: "none",
            source.ifBlank { "unknown" },
            reason.ifBlank { "unknown" }
        ).joinToString("|")
        return shouldSkipRepeatedBatteryDiagnostic(
            signature = signature,
            atMs = decisionAtMs,
            lastAtKey = KEY_LAST_ACTIVITY_REJECTION_DIAGNOSTIC_MS,
            lastSignatureKey = KEY_LAST_ACTIVITY_REJECTION_DIAGNOSTIC_SIGNATURE,
            minIntervalMs = RecorderBatteryLifePolicy.REJECTED_ACTIVITY_DIAGNOSTIC_MIN_INTERVAL_MS
        )
    }

    private fun activityStateSignature(state: String, exerciseType: String?): String {
        return listOf(
            state.trim().uppercase(Locale.US),
            exerciseType?.trim()?.uppercase(Locale.US).orEmpty()
        ).joinToString("|")
    }

    private fun appendRejectedActivity(
        state: String,
        exerciseType: String?,
        source: String,
        atMs: Long,
        decisionAtMs: Long,
        reason: String
    ) {
        append(
            JSONObject().apply {
                put("type", "user_activity_rejected")
                put("timestamp_ms", decisionAtMs)
                if (atMs > 0L) put("sample_at_ms", atMs)
                if (state.isNotBlank()) put("activity_state", state)
                if (!exerciseType.isNullOrBlank()) put("exercise_type", exerciseType)
                put("source", source)
                put("reason", reason)
            }
        )
    }

    @Synchronized
    fun appendHrvRmssd(
        rmssdMs: Double,
        rrCount: Int,
        source: String,
        atMs: Long = System.currentTimeMillis(),
        rawRrCount: Int = rrCount,
        rejectedRrCount: Int = 0,
        lowConfidenceRrCount: Int = 0,
        windowMs: Double? = null,
        windowStartMs: Long? = null,
        windowEndMs: Long? = null,
        meanHeartRateBpm: Double? = null,
        sdnnMs: Double? = null,
        pnn50Pct: Double? = null,
        quality: Double? = null
    ) {
        val receivedAtMs = System.currentTimeMillis()
        val latestBefore = readLatestJson()
        val safeQuality = hrvQualityDiagnosticOrNull(quality)
        val safeWindowMs = hrvWindowMsDiagnosticOrNull(windowMs)
        val safeWindowEndMs = hrvWindowEndMsDiagnosticOrNull(windowEndMs)
            ?: hrvWindowEndMsDiagnosticOrNull(atMs)
        val safeWindowStartMs = hrvWindowStartMsDiagnosticOrNull(
            windowStartMs ?: safeWindowEndMs?.let { hrvWindowStartMsFromEndAndDuration(it, safeWindowMs) },
            safeWindowEndMs
        )
        val safeMeanHeartRateBpm = hrvMeanHeartRateDiagnosticOrNull(meanHeartRateBpm)
        val safeSdnnMs = hrvSdnnMsDiagnosticOrNull(sdnnMs)
        val safePnn50Pct = hrvPnn50PctDiagnosticOrNull(pnn50Pct)
        val exerciseContext = hasFreshExerciseContext(latestBefore, atMs)
        val movementContext = hasFreshMovementContext(latestBefore, atMs)
        val timestampRejectionReason = hrvRmssdRejectionReason(
            atMs = atMs,
            nowMs = receivedAtMs,
            latestAcceptedAtMs = latestBefore.latestAcceptedHrvAtMsOrNull() ?: 0L
        )
        val valueRejectionReason = hrvRmssdValueRejectionReason(rmssdMs)
        if (timestampRejectionReason != null || valueRejectionReason != null) {
            val finalReason = timestampRejectionReason ?: valueRejectionReason!!
            val rejectedRmssdMs = rmssdMs.takeIf { it.isFinite() }
            val decisionAtMs = healthSignalDecisionTimestamp(atMs, receivedAtMs, finalReason)
            val baselineUpdate = hrvBaselineRejection(finalReason)
            val clearAccepted = hrvRejectionClearsAccepted(finalReason, latestBefore)
            val previousRmssdMs = if (finalReason == "out_of_order_timestamp") {
                latestBefore.optAcceptedHrvRmssdMsOrNull("hrv_rmssd_ms")
            } else {
                null
            }
            val previousAtMs = if (finalReason == "out_of_order_timestamp") {
                latestBefore.latestAcceptedHrvAtMsOrNull() ?: 0L
            } else {
                0L
            }
            appendRejectedHrvRmssd(
                rmssdMs = rejectedRmssdMs,
                rrCount = rrCount,
                source = source,
                atMs = atMs,
                decisionAtMs = decisionAtMs,
                sampleAtMs = atMs,
                rawRrCount = rawRrCount,
                rejectedRrCount = rejectedRrCount,
                lowConfidenceRrCount = lowConfidenceRrCount,
                windowMs = safeWindowMs,
                windowStartMs = safeWindowStartMs,
                windowEndMs = safeWindowEndMs,
                meanHeartRateBpm = safeMeanHeartRateBpm,
                quality = safeQuality,
                reason = finalReason,
                exerciseContext = exerciseContext,
                movementContext = movementContext,
                baselineUpdate = baselineUpdate,
                previousRmssdMs = previousRmssdMs,
                previousAtMs = previousAtMs,
                clearAccepted = clearAccepted
            )
            val latest = updateLatest(triggerEvent = "hrv-rmssd-rejected") { latest ->
                if (rejectedHrvRmssdMarksHrvAvailable(finalReason, latestBefore)) {
                    latest.put("hrv_available", true)
                }
                if (clearAccepted) clearAcceptedHrvSampleMemory()
                putRejectedHrvFields(
                    latest = latest,
                    rmssdMs = rejectedRmssdMs,
                    atMs = decisionAtMs,
                    sampleAtMs = atMs,
                    source = source,
                    reason = finalReason,
                    quality = safeQuality,
                    windowMs = safeWindowMs,
                    windowStartMs = safeWindowStartMs,
                    windowEndMs = safeWindowEndMs,
                    meanHeartRateBpm = safeMeanHeartRateBpm,
                    cleanRrCount = rrCount,
                    rawRrCount = rawRrCount,
                    rejectedRrCount = rejectedRrCount,
                    lowConfidenceRrCount = lowConfidenceRrCount,
                    previousRmssdMs = previousRmssdMs,
                    previousAtMs = previousAtMs,
                    clearAccepted = clearAccepted
                )
                putBaselineStatusFields(
                    latest = latest,
                    prefix = "hrv",
                    update = baselineUpdate,
                    atMs = decisionAtMs
                )
                latest.put("status", "tracking")
                putStressFields(latest, decisionAtMs)
            }
            maybeAppendStress(latest)
            AppLog.d(
                TAG,
                "Rejected HRV RMSSD ${String.format(Locale.US, "%.0f", rmssdMs)} ms reason=$finalReason"
            )
            return
        }

        val qualityRejectionReason = HealthMetricsMath.hrvSampleQualityRejectionReason(quality)
        if (qualityRejectionReason != null) {
            val baselineUpdate = hrvBaselineRejection(qualityRejectionReason)
            val previousRmssdMs = latestBefore.optAcceptedHrvRmssdMsOrNull("hrv_rmssd_ms")
            val previousAtMs = latestBefore.latestAcceptedHrvAtMsOrNull() ?: 0L
            val clearAccepted = hrvRejectionClearsAccepted(qualityRejectionReason, latestBefore)
            appendRejectedHrvRmssd(
                rmssdMs = rmssdMs,
                rrCount = rrCount,
                source = source,
                atMs = atMs,
                rawRrCount = rawRrCount,
                rejectedRrCount = rejectedRrCount,
                lowConfidenceRrCount = lowConfidenceRrCount,
                windowMs = safeWindowMs,
                windowStartMs = safeWindowStartMs,
                windowEndMs = safeWindowEndMs,
                meanHeartRateBpm = safeMeanHeartRateBpm,
                quality = safeQuality,
                reason = qualityRejectionReason,
                exerciseContext = exerciseContext,
                movementContext = movementContext,
                baselineUpdate = baselineUpdate,
                previousRmssdMs = previousRmssdMs,
                previousAtMs = previousAtMs,
                clearAccepted = clearAccepted
            )
            val latest = updateLatest(triggerEvent = "hrv-rmssd-rejected") { latest ->
                latest.put("hrv_available", true)
                if (clearAccepted) clearAcceptedHrvSampleMemory()
                putRejectedHrvFields(
                    latest = latest,
                    rmssdMs = rmssdMs,
                    atMs = atMs,
                    source = source,
                    reason = qualityRejectionReason,
                    quality = safeQuality,
                    windowMs = safeWindowMs,
                    windowStartMs = safeWindowStartMs,
                    windowEndMs = safeWindowEndMs,
                    meanHeartRateBpm = safeMeanHeartRateBpm,
                    cleanRrCount = rrCount,
                    rawRrCount = rawRrCount,
                    rejectedRrCount = rejectedRrCount,
                    lowConfidenceRrCount = lowConfidenceRrCount,
                    previousRmssdMs = previousRmssdMs,
                    previousAtMs = previousAtMs,
                    clearAccepted = clearAccepted
                )
                putBaselineStatusFields(
                    latest = latest,
                    prefix = "hrv",
                    update = baselineUpdate,
                    atMs = atMs
                )
                latest.put("status", "tracking")
                putStressFields(latest, atMs)
            }
            maybeAppendStress(latest)
            AppLog.d(
                TAG,
                "Rejected HRV RMSSD ${String.format(Locale.US, "%.0f", rmssdMs)} ms reason=$qualityRejectionReason"
            )
            return
        }

        val heartRateMismatch = hrvHeartRateMismatch(latestBefore, atMs, safeMeanHeartRateBpm)
        if (heartRateMismatch != null) {
            val baselineUpdate = hrvBaselineRejection(heartRateMismatch.reason)
            val previousRmssdMs = latestBefore.optAcceptedHrvRmssdMsOrNull("hrv_rmssd_ms")
            val previousAtMs = latestBefore.latestAcceptedHrvAtMsOrNull() ?: 0L
            val clearAccepted = hrvRejectionClearsAccepted(heartRateMismatch.reason, latestBefore)
            appendRejectedHrvRmssd(
                rmssdMs = rmssdMs,
                rrCount = rrCount,
                source = source,
                atMs = atMs,
                rawRrCount = rawRrCount,
                rejectedRrCount = rejectedRrCount,
                lowConfidenceRrCount = lowConfidenceRrCount,
                windowMs = safeWindowMs,
                windowStartMs = safeWindowStartMs,
                windowEndMs = safeWindowEndMs,
                meanHeartRateBpm = safeMeanHeartRateBpm,
                quality = safeQuality,
                reason = heartRateMismatch.reason,
                exerciseContext = exerciseContext,
                movementContext = movementContext,
                baselineUpdate = baselineUpdate,
                referenceHeartRateBpm = heartRateMismatch.referenceHeartRateBpm,
                referenceHeartRateAtMs = heartRateMismatch.referenceHeartRateAtMs,
                referenceHeartRateSource = heartRateMismatch.referenceHeartRateSource,
                previousRmssdMs = previousRmssdMs,
                previousAtMs = previousAtMs,
                clearAccepted = clearAccepted
            )
            val latest = updateLatest(triggerEvent = "hrv-rmssd-rejected") { latest ->
                latest.put("hrv_available", true)
                if (clearAccepted) clearAcceptedHrvSampleMemory()
                putRejectedHrvFields(
                    latest = latest,
                    rmssdMs = rmssdMs,
                    atMs = atMs,
                    source = source,
                    reason = heartRateMismatch.reason,
                    quality = safeQuality,
                    windowMs = safeWindowMs,
                    windowStartMs = safeWindowStartMs,
                    windowEndMs = safeWindowEndMs,
                    meanHeartRateBpm = safeMeanHeartRateBpm,
                    cleanRrCount = rrCount,
                    rawRrCount = rawRrCount,
                    rejectedRrCount = rejectedRrCount,
                    lowConfidenceRrCount = lowConfidenceRrCount,
                    referenceHeartRateBpm = heartRateMismatch.referenceHeartRateBpm,
                    referenceHeartRateAtMs = heartRateMismatch.referenceHeartRateAtMs,
                    referenceHeartRateSource = heartRateMismatch.referenceHeartRateSource,
                    previousRmssdMs = previousRmssdMs,
                    previousAtMs = previousAtMs,
                    clearAccepted = clearAccepted
                )
                putBaselineStatusFields(
                    latest = latest,
                    prefix = "hrv",
                    update = baselineUpdate,
                    atMs = atMs
                )
                latest.put("status", "tracking")
                putStressFields(latest, atMs)
            }
            maybeAppendStress(latest)
            AppLog.d(
                TAG,
                "Rejected HRV RMSSD ${String.format(Locale.US, "%.0f", rmssdMs)} ms " +
                    "reason=${heartRateMismatch.reason} " +
                    "reference_hr=${String.format(Locale.US, "%.0f", heartRateMismatch.referenceHeartRateBpm)} " +
                    "delta=${String.format(Locale.US, "%.0f", heartRateMismatch.deltaBpm)}"
            )
            return
        }

        val baselineUpdate = updateHrvBaseline(rmssdMs, safeQuality, exerciseContext, movementContext)
        val summary = rememberHrvRmssdSample(rmssdMs, atMs)
        append(
            JSONObject().apply {
                put("type", "hrv_rmssd")
                put("timestamp_ms", atMs)
                put("hrv_rmssd_ms", rmssdMs)
                put("hrv_sample_quality", "accepted")
                putNonNegativeIntOrRemove("rr_interval_count", rrCount)
                putNonNegativeIntOrRemove("raw_rr_interval_count", rawRrCount)
                putNonNegativeIntOrRemove("rejected_rr_interval_count", rejectedRrCount)
                putNonNegativeIntOrRemove("low_confidence_rr_interval_count", lowConfidenceRrCount)
                safeWindowMs?.let { put("hrv_window_ms", it) }
                safeWindowStartMs?.let { put("hrv_window_start_ms", it) }
                safeWindowEndMs?.let { put("hrv_window_end_ms", it) }
                safeMeanHeartRateBpm?.let { put("hrv_mean_heart_rate_bpm", it) }
                safeSdnnMs?.let { put("hrv_sdnn_ms", it) }
                safePnn50Pct?.let { put("hrv_pnn50_pct", it) }
                safeQuality?.let { put("hrv_quality", it) }
                summary.avg1mMs?.let { put("hrv_1m_avg_ms", it) }
                summary.avg5mMs?.let { put("hrv_5m_avg_ms", it) }
                summary.trendMsPerMin?.let { put("hrv_trend_ms_per_min", it) }
                put("hrv_1m_samples", summary.samples1m)
                put("hrv_5m_samples", summary.samples5m)
                put("hrv_baseline_updated", baselineUpdate.updated)
                put("hrv_baseline_status", baselineUpdate.status)
                baselineUpdate.previous?.let { put("hrv_baseline_previous_rmssd_ms", it) }
                baselineUpdate.next?.let { put("hrv_baseline_rmssd_ms", it) }
                put("hrv_baseline_samples", baselineUpdate.samples)
                put("source", source)
            }
        )
        val latest = updateLatest(triggerEvent = "hrv-rmssd") { latest ->
            latest.put("hrv_rmssd_ms", rmssdMs)
            latest.put("hrv_at_ms", atMs)
            latest.put("hrv_source", source)
            latest.put("hrv_sample_quality", "accepted")
            safeQuality?.let { latest.put("hrv_quality", it) } ?: latest.remove("hrv_quality")
            safeWindowMs?.let { latest.put("hrv_window_ms", it) } ?: latest.remove("hrv_window_ms")
            safeWindowStartMs?.let { latest.put("hrv_window_start_ms", it) } ?: latest.remove("hrv_window_start_ms")
            safeWindowEndMs?.let { latest.put("hrv_window_end_ms", it) } ?: latest.remove("hrv_window_end_ms")
            safeMeanHeartRateBpm?.let { latest.put("hrv_mean_heart_rate_bpm", it) }
                ?: latest.remove("hrv_mean_heart_rate_bpm")
            safeSdnnMs?.let { latest.put("hrv_sdnn_ms", it) } ?: latest.remove("hrv_sdnn_ms")
            safePnn50Pct?.let { latest.put("hrv_pnn50_pct", it) } ?: latest.remove("hrv_pnn50_pct")
            putAcceptedHrvLatestCountFields(
                latest = latest,
                cleanRrCount = rrCount,
                rawRrCount = rawRrCount,
                rejectedRrCount = rejectedRrCount,
                lowConfidenceRrCount = lowConfidenceRrCount
            )
            putHrvRmssdSummaryFields(latest, summary)
            putBaselineStatusFields(
                latest = latest,
                prefix = "hrv",
                update = baselineUpdate,
                atMs = atMs
            )
            latest.put("hrv_available", true)
            putAcceptedAvailabilityDiagnosticLatestFields(latest, "hrv_rmssd", atMs, source)
            latest.put("status", "tracking")
            putStressFields(latest, atMs)
        }
        maybeAppendStress(latest)
    }

    @Synchronized
    fun appendRejectedHrvWindow(
        source: String,
        atMs: Long = System.currentTimeMillis(),
        cleanRrCount: Int,
        rawRrCount: Int,
        rejectedRrCount: Int,
        lowConfidenceRrCount: Int,
        windowMs: Double?,
        windowStartMs: Long? = null,
        windowEndMs: Long? = null,
        meanHeartRateBpm: Double?,
        quality: Double?,
        reason: String,
        markHrvAvailable: Boolean = true
    ) {
        val receivedAtMs = System.currentTimeMillis()
        val latestBefore = readLatestJson()
        val timingDecision = hrvRejectedWindowTimingDecision(
            atMs = atMs,
            receivedAtMs = receivedAtMs,
            reason = reason,
            latestBefore = latestBefore
        )
        val safeQuality = hrvQualityDiagnosticOrNull(quality)
        val safeWindowMs = hrvWindowMsDiagnosticOrNull(windowMs)
        val safeWindowEndMs = hrvWindowEndMsDiagnosticOrNull(windowEndMs)
            ?: hrvWindowEndMsDiagnosticOrNull(atMs)
        val safeWindowStartMs = hrvWindowStartMsDiagnosticOrNull(
            windowStartMs ?: safeWindowEndMs?.let { hrvWindowStartMsFromEndAndDuration(it, safeWindowMs) },
            safeWindowEndMs
        )
        val safeMeanHeartRateBpm = hrvMeanHeartRateDiagnosticOrNull(meanHeartRateBpm)
        val exerciseContext = hasFreshExerciseContext(latestBefore, atMs)
        val movementContext = hasFreshMovementContext(latestBefore, atMs)
        val clearAccepted = timingDecision.clearAccepted && markHrvAvailable
        val baselineUpdate = hrvBaselineRejection(timingDecision.reason)
        appendRejectedHrvRmssd(
            rmssdMs = null,
            rrCount = cleanRrCount,
            source = source,
            atMs = atMs,
            decisionAtMs = timingDecision.decisionAtMs,
            sampleAtMs = atMs,
            rawRrCount = rawRrCount,
            rejectedRrCount = rejectedRrCount,
            lowConfidenceRrCount = lowConfidenceRrCount,
            windowMs = safeWindowMs,
            windowStartMs = safeWindowStartMs,
            windowEndMs = safeWindowEndMs,
            meanHeartRateBpm = safeMeanHeartRateBpm,
            quality = safeQuality,
            reason = timingDecision.reason,
            exerciseContext = exerciseContext,
            movementContext = movementContext,
            baselineUpdate = baselineUpdate,
            previousRmssdMs = timingDecision.previousRmssdMs,
            previousAtMs = timingDecision.previousAtMs,
            clearAccepted = clearAccepted
        )
        val latest = updateLatest(triggerEvent = "hrv-window-rejected") { latest ->
            if (markHrvAvailable) {
                latest.put("hrv_available", true)
            }
            if (clearAccepted) clearAcceptedHrvSampleMemory()
            putRejectedHrvFields(
                latest = latest,
                rmssdMs = null,
                atMs = timingDecision.decisionAtMs,
                sampleAtMs = atMs,
                source = source,
                reason = timingDecision.reason,
                quality = safeQuality,
                windowMs = safeWindowMs,
                windowStartMs = safeWindowStartMs,
                windowEndMs = safeWindowEndMs,
                meanHeartRateBpm = safeMeanHeartRateBpm,
                cleanRrCount = cleanRrCount,
                rawRrCount = rawRrCount,
                rejectedRrCount = rejectedRrCount,
                lowConfidenceRrCount = lowConfidenceRrCount,
                previousRmssdMs = timingDecision.previousRmssdMs,
                previousAtMs = timingDecision.previousAtMs,
                clearAccepted = clearAccepted
            )
            putBaselineStatusFields(
                latest = latest,
                prefix = "hrv",
                update = baselineUpdate,
                atMs = timingDecision.decisionAtMs
            )
            latest.put("status", "tracking")
            putStressFields(latest, timingDecision.decisionAtMs)
        }
        maybeAppendStress(latest)
    }

    private fun appendRejectedHrvRmssd(
        rmssdMs: Double?,
        rrCount: Int,
        source: String,
        atMs: Long,
        decisionAtMs: Long = atMs,
        sampleAtMs: Long = atMs,
        rawRrCount: Int,
        rejectedRrCount: Int,
        lowConfidenceRrCount: Int,
        windowMs: Double?,
        windowStartMs: Long? = null,
        windowEndMs: Long? = null,
        meanHeartRateBpm: Double?,
        quality: Double?,
        reason: String,
        exerciseContext: Boolean,
        movementContext: Boolean,
        baselineUpdate: BaselineUpdate,
        referenceHeartRateBpm: Double? = null,
        referenceHeartRateAtMs: Long = 0L,
        referenceHeartRateSource: String? = null,
        previousRmssdMs: Double? = null,
        previousAtMs: Long = 0L,
        clearAccepted: Boolean = true
    ) {
        val safeRmssdMs = finiteDoubleOrNull(rmssdMs)
        val safeWindowMs = hrvWindowMsDiagnosticOrNull(windowMs)
        val safeWindowEndMs = hrvWindowEndMsDiagnosticOrNull(windowEndMs)
            ?: hrvWindowEndMsDiagnosticOrNull(sampleAtMs)
        val safeWindowStartMs = hrvWindowStartMsDiagnosticOrNull(
            windowStartMs ?: safeWindowEndMs?.let { hrvWindowStartMsFromEndAndDuration(it, safeWindowMs) },
            safeWindowEndMs
        )
        val safeMeanHeartRateBpm = hrvMeanHeartRateDiagnosticOrNull(meanHeartRateBpm)
        val safeQuality = hrvQualityDiagnosticOrNull(quality)
        val safeReferenceHeartRateBpm = hrvMeanHeartRateDiagnosticOrNull(referenceHeartRateBpm)
        val safeReferenceHeartRateSource = referenceHeartRateSource?.trim()?.takeIf { it.isNotEmpty() }
        val safePreviousRmssdMs = finiteDoubleOrNull(previousRmssdMs)
        append(
            JSONObject().apply {
                put("type", "hrv_rmssd_rejected")
                put("timestamp_ms", decisionAtMs)
                if (sampleAtMs > 0L) put("sample_at_ms", sampleAtMs)
                safeRmssdMs?.let { put("hrv_rmssd_ms", it) }
                put("hrv_sample_quality", reason)
                put("reason", reason)
                putNonNegativeIntOrRemove("rr_interval_count", rrCount)
                putNonNegativeIntOrRemove("raw_rr_interval_count", rawRrCount)
                putNonNegativeIntOrRemove("rejected_rr_interval_count", rejectedRrCount)
                putNonNegativeIntOrRemove("low_confidence_rr_interval_count", lowConfidenceRrCount)
                safeWindowMs?.let { put("hrv_window_ms", it) }
                safeWindowStartMs?.let { put("hrv_window_start_ms", it) }
                safeWindowEndMs?.let { put("hrv_window_end_ms", it) }
                safeMeanHeartRateBpm?.let { put("hrv_mean_heart_rate_bpm", it) }
                safeQuality?.let { put("hrv_quality", it) }
                safeReferenceHeartRateBpm?.let { put("hrv_rmssd_rejected_reference_heart_rate_bpm", it) }
                if (safeReferenceHeartRateBpm != null && referenceHeartRateAtMs > 0L) {
                    put("hrv_rmssd_rejected_reference_heart_rate_at_ms", referenceHeartRateAtMs)
                }
                if (safeReferenceHeartRateBpm != null && safeReferenceHeartRateSource != null) {
                    put("hrv_rmssd_rejected_reference_heart_rate_source", safeReferenceHeartRateSource)
                }
                safePreviousRmssdMs?.let { put("previous_hrv_rmssd_ms", it) }
                if (safePreviousRmssdMs != null && previousAtMs > 0L) put("previous_hrv_at_ms", previousAtMs)
                put("clears_accepted_hrv", clearAccepted)
                put("exercise_context", exerciseContext)
                put("movement_context", movementContext)
                put("hrv_baseline_updated", false)
                put("hrv_baseline_status", baselineUpdate.status)
                baselineUpdate.previous?.let { put("hrv_baseline_rmssd_ms", it) }
                put("hrv_baseline_samples", baselineUpdate.samples)
                put("source", source)
            }
        )
    }

    @Synchronized
    fun appendAvailability(
        metric: String,
        available: Boolean,
        source: String,
        reason: String? = null,
        atMs: Long = System.currentTimeMillis()
    ) {
        val now = atMs.takeIf { it > 0L } ?: System.currentTimeMillis()
        if (shouldSkipBatteryProfileAvailabilityDiagnostic(metric, available, source, reason, now)) {
            return
        }
        append(
            JSONObject().apply {
                put("type", "availability")
                put("timestamp_ms", now)
                put("metric", metric)
                put("available", available)
                put("source", source)
                if (!reason.isNullOrBlank()) put("reason", reason)
            }
        )
        val batteryPolicySourceOnly = isBatteryProfileSourceOnlyAvailability(metric, available, source, reason)
        val latest = updateLatest(triggerEvent = "health-availability") { latest ->
            if (batteryPolicySourceOnly) {
                putBatteryProfileSourceOnlyAvailabilityLatestFields(latest, metric, source, reason, now)
                latest.put("status", "tracking")
            } else {
                putAvailabilityDiagnosticLatestFields(
                    latest = latest,
                    metric = metric,
                    atMs = now,
                    source = source,
                    reason = reason
                )
                when (metric) {
                    "heart_rate" -> {
                        val sideEffects = putHeartRateAvailabilityLatestFields(
                            latest = latest,
                            available = available,
                            source = source,
                            reason = reason
                        )
                        if (sideEffects.clearAcceptedHeartRateMemory) {
                            clearAcceptedHeartRateSampleMemory()
                        }
                        if (sideEffects.clearAcceptedHrvMemory) {
                            clearAcceptedHrvSampleMemory()
                        }
                    }
                    "hrv_rmssd" -> {
                        latest.put("hrv_available", available)
                        if (!available) {
                            clearAcceptedHrvLatestFields(latest)
                            clearAcceptedHrvSampleMemory()
                        }
                    }
                    "passive_heart_rate" -> {
                        val sideEffects = putPassiveHeartRateAvailabilityLatestFields(
                            latest = latest,
                            available = available,
                            source = source,
                            reason = reason
                        )
                        if (sideEffects.clearAcceptedHeartRateMemory) {
                            clearAcceptedHeartRateSampleMemory()
                        }
                        if (sideEffects.clearAcceptedHrvMemory) {
                            clearAcceptedHrvSampleMemory()
                        }
                    }
                    "passive_activity" -> {
                        latest.put("passive_activity_available", available)
                        if (!available) {
                            clearPassiveActivityLatestFields(latest)
                            putMovementFields(latest, now)
                        }
                    }
                    "daily_metrics" -> {
                        latest.put("daily_metrics_available", available)
                        if (!available) {
                            clearDailyMetricMovementLatestFields(latest)
                            putMovementFields(latest, now)
                        }
                    }
                    METRIC_EDA -> {
                        latest.put("eda_available", available)
                        if (!available) {
                            latest.remove("eda_skin_conductance_us")
                            latest.remove("eda_at_ms")
                            latest.remove("eda_status")
                            latest.remove("eda_source")
                            latest.remove("eda_raw_timestamp")
                            latest.remove("eda_timestamp_mode")
                            latest.remove("eda_sample_quality")
                        }
                    }
                }
                latest.put("status", if (available) "tracking" else "partial")
            }
            putStressFields(latest, now)
        }
        maybeAppendStress(latest, force = !available && !batteryPolicySourceOnly)
    }

    private fun isBatteryProfileSourceOnlyAvailability(
        metric: String,
        available: Boolean,
        source: String,
        reason: String?
    ): Boolean {
        if (available) return false
        val normalizedReason = reason?.trim()
        if (
            normalizedReason != BATTERY_PROFILE_DISABLED_REASON &&
            normalizedReason != RecorderBatteryLifePolicy.CHARGING_NON_MIC_SENSOR_SUPPRESSION_REASON
        ) {
            return false
        }
        val normalizedSource = source.trim()
        return when (metric) {
            "heart_rate" -> normalizedSource == HEART_RATE_SOURCE_HEALTH_SERVICES_MEASURE ||
                normalizedSource == HEART_RATE_SOURCE_RAW_HEART_RATE ||
                normalizedSource == HEART_RATE_SOURCE_RAW_HEART_BEAT ||
                normalizedSource == HEART_RATE_SOURCE_BATTERY_POLICY
            "hrv_rmssd" -> normalizedSource == HEART_RATE_SOURCE_RAW_HEART_BEAT ||
                normalizedSource == HEART_RATE_SOURCE_BATTERY_POLICY
            else -> false
        }
    }

    private fun putBatteryProfileSourceOnlyAvailabilityLatestFields(
        latest: JSONObject,
        metric: String,
        source: String,
        reason: String?,
        atMs: Long
    ) {
        val prefix = when {
            metric == "heart_rate" && source.trim() == HEART_RATE_SOURCE_HEALTH_SERVICES_MEASURE ->
                "heart_rate_measure"
            metric == "heart_rate" && source.trim() == HEART_RATE_SOURCE_RAW_HEART_RATE ->
                "raw_heart_rate_fallback"
            metric == "heart_rate" && source.trim() == HEART_RATE_SOURCE_RAW_HEART_BEAT ->
                "raw_heartbeat_heart_rate_fallback"
            metric == "hrv_rmssd" && source.trim() == HEART_RATE_SOURCE_RAW_HEART_BEAT ->
                "raw_heartbeat_hrv"
            else -> return
        }
        latest.put("${prefix}_available", false)
        putAvailabilityFieldsWithPrefix(
            latest = latest,
            prefix = prefix,
            atMs = atMs,
            source = source,
            reason = reason
        )
    }

    private fun putAvailabilityFieldsWithPrefix(
        latest: JSONObject,
        prefix: String,
        atMs: Long,
        source: String,
        reason: String?
    ) {
        latest.put("${prefix}_availability_at_ms", atMs)
        source.trim().takeIf { it.isNotEmpty() }
            ?.let { latest.put("${prefix}_availability_source", it) }
            ?: latest.remove("${prefix}_availability_source")
        reason?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { latest.put("${prefix}_availability_reason", it) }
            ?: latest.remove("${prefix}_availability_reason")
    }

    private fun clearAcceptedHeartRateSampleMemory() {
        prefs.edit()
            .remove(KEY_LAST_HR_SAMPLE_BPM)
            .remove(KEY_LAST_HR_SAMPLE_AT_MS)
            .remove(KEY_LAST_HR_SAMPLE_SOURCE)
            .remove(KEY_RECENT_HR_SAMPLES)
            .apply()
    }

    private fun clearAcceptedHrvSampleMemory() {
        prefs.edit()
            .remove(KEY_RECENT_HRV_RMSSD_SAMPLES)
            .apply()
    }

    @Synchronized
    fun appendCapabilitySnapshot(snapshot: HealthCapabilitySnapshot) {
        append(snapshot.toJson())
        val clearsHrvMemory = snapshot.error.isNullOrBlank() &&
            snapshot.source == "android_sensor_manager" &&
            snapshot.sensors.none { it.key == "heart_beat" }
        val latest = updateLatest(triggerEvent = "health-capability") { latest ->
            putCapabilitySnapshotLatestFields(latest, snapshot)
            putStressFields(latest, snapshot.atMs)
        }
        if (clearsHrvMemory) {
            clearAcceptedHrvSampleMemory()
        }
        maybeAppendStress(latest, force = clearsHrvMemory)
    }

    @Synchronized
    fun appendSamsungHeartRateContinuousSample(
        heartRateBpm: Double?,
        heartRateStatus: Int?,
        heartRateStatusLabel: String?,
        ibiMs: List<Int>,
        ibiStatus: List<Int>,
        samplesSeen: Long,
        ibiSamplesSeen: Long,
        atMs: Long = System.currentTimeMillis(),
        captureReason: String? = null,
        rawTimestamp: Long? = null,
        timestampMode: String? = null
    ) {
        val eventAtMs = atMs.takeIf { it > 0L } ?: System.currentTimeMillis()
        val safeBpm = finiteDoubleOrNull(heartRateBpm)
        val ibiArray = JSONArray(ibiMs)
        val ibiStatusArray = JSONArray(ibiStatus)
        val ibiCount = ibiMs.size
        val cleanIbiCount = ibiMs.withIndex().count { (index, value) ->
            value > 0 && (ibiStatus.getOrNull(index) ?: 0) == 0
        }
        val nonPositiveIbiCount = ibiMs.count { it <= 0 }
        val lowConfidenceIbiCount = ibiMs.withIndex().count { (index, value) ->
            value > 0 && (ibiStatus.getOrNull(index) ?: 0) != 0
        }
        val statusMismatch = ibiStatus.size != ibiMs.size
        val safeCaptureReason = captureReason
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: "unspecified"
        val safeTimestampMode = timestampMode
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

        val sample = JSONObject().apply {
            put("source", SAMSUNG_HEALTH_SENSOR_CAPABILITY_SOURCE)
            put("tracker_type", "HEART_RATE_CONTINUOUS")
            put("samsung_heart_rate_continuous_at_ms", eventAtMs)
            rawTimestamp?.let { put("samsung_heart_rate_continuous_raw_timestamp", it) }
            safeTimestampMode?.let { put("samsung_heart_rate_continuous_timestamp_mode", it) }
            put("samsung_heart_rate_continuous_capture_reason", safeCaptureReason)
            if (samplesSeen >= 0L) put("samsung_heart_rate_continuous_samples_seen", samplesSeen)
            if (ibiSamplesSeen >= 0L) put("samsung_heart_rate_continuous_ibi_samples_seen", ibiSamplesSeen)
            safeBpm?.let { put("samsung_heart_rate_continuous_heart_rate_bpm", it) }
            heartRateStatus?.let { put("samsung_heart_rate_continuous_heart_rate_status", it) }
            heartRateStatusLabel
                ?.takeIf { it.isNotBlank() }
                ?.let { put("samsung_heart_rate_continuous_heart_rate_status_label", it) }
            put("samsung_heart_rate_continuous_ibi_ms", ibiArray)
            put("samsung_heart_rate_continuous_ibi_status", ibiStatusArray)
            put("samsung_heart_rate_continuous_ibi_count", ibiCount)
            put("samsung_heart_rate_continuous_ibi_status_count", ibiStatus.size)
            put("samsung_heart_rate_continuous_clean_ibi_count", cleanIbiCount)
            put("samsung_heart_rate_continuous_low_confidence_ibi_count", lowConfidenceIbiCount)
            put("samsung_heart_rate_continuous_non_positive_ibi_count", nonPositiveIbiCount)
            put("samsung_heart_rate_continuous_ibi_status_mismatch", statusMismatch)
        }

        append(
            JSONObject(sample.toString()).apply {
                put("type", "samsung_heart_rate_continuous")
                put("timestamp_ms", eventAtMs)
            }
        )
        updateLatest(triggerEvent = "samsung-heart-rate-continuous", notifyPresentation = false) { latest ->
            sample.keys().forEach { key ->
                latest.put(key, sample.get(key))
            }
        }
    }

    @Synchronized
    fun appendSamsungRawSensorProbe(
        sensor: HealthSensorCapability,
        registered: Boolean,
        values: FloatArray? = null,
        accuracy: String? = null,
        error: String? = null,
        atMs: Long = System.currentTimeMillis()
    ) {
        val sample = JSONObject().apply {
            put("sensor_key", sensor.key)
            put("sensor_type", sensor.sensorType)
            put("sensor_name", sensor.name)
            sensor.stringType?.takeIf { it.isNotBlank() }?.let { put("sensor_string_type", it) }
            sensor.requiredPermission?.takeIf { it.isNotBlank() }?.let { put("sensor_required_permission", it) }
            put("registered", registered)
            accuracy?.takeIf { it.isNotBlank() }?.let { put("accuracy", it) }
            values?.let { rawValues ->
                val boundedValues = rawValues.take(SAMSUNG_RAW_SENSOR_PROBE_MAX_VALUES)
                val decoded = SamsungRawSensorValueDecoder.decode(
                    values = boundedValues.toFloatArray(),
                    sensorStringType = sensor.stringType
                )
                put("value_count", rawValues.size)
                put("values", JSONArray(boundedValues.map { it.toDouble() }))
                put("value_raw_ints", JSONArray(decoded.rawSignedIntBits))
                put("value_raw_u32", JSONArray(decoded.rawUnsignedIntBits))
                put(
                    "value_raw_hex",
                    JSONArray(decoded.rawSignedIntBits.map {
                        String.format(Locale.US, "0x%08x", it)
                    })
                )
                decoded.decodedKind?.let { put("value_decoded_kind", it) }
                if (decoded.packed24BitCounts.isNotEmpty()) {
                    put("value_packed_24bit_counts", JSONArray(decoded.packed24BitCounts))
                    put("value_packed_24bit_nonzero_count", decoded.packed24BitCounts.count { it != 0 })
                    put("value_packed_24bit_min", decoded.packed24BitCounts.minOrNull() ?: 0)
                    put("value_packed_24bit_max", decoded.packed24BitCounts.maxOrNull() ?: 0)
                }
            }
            error?.takeIf { it.isNotBlank() }?.let { put("error", it) }
            samsungRawSensorRegistrationBlocker(registered, sensor.requiredPermission)
                ?.let { put("registration_blocker", it) }
        }
        append(
            JSONObject().apply {
                put("type", "samsung_raw_sensor_probe")
                put("timestamp_ms", atMs)
                put("sample", sample)
            }
        )
        updateLatest(triggerEvent = "samsung-raw-sensor-probe", notifyPresentation = false) { latest ->
            latest.put("samsung_raw_sensor_probe_at_ms", atMs)
            latest.put("samsung_raw_sensor_probe_last", sample)
            val samples = latest.optJSONArray("samsung_raw_sensor_probe_samples") ?: JSONArray()
            samples.put(sample)
            while (samples.length() > SAMSUNG_RAW_SENSOR_PROBE_MAX_SAMPLES) {
                samples.remove(0)
            }
            latest.put("samsung_raw_sensor_probe_samples", samples)
            val valueSensors = latest.optJSONArray("samsung_raw_sensor_probe_value_sensors") ?: JSONArray()
            if (values != null && !valueSensors.containsString(sensor.name)) {
                valueSensors.put(sensor.name)
            }
            latest.put("samsung_raw_sensor_probe_value_sensors", valueSensors)
        }
    }

    @Synchronized
    fun appendEda(
        skinConductanceUs: Double?,
        status: Int?,
        source: String,
        atMs: Long = System.currentTimeMillis(),
        rawTimestamp: Long? = null,
        timestampMode: String? = null
    ) {
        val receivedAtMs = System.currentTimeMillis()
        val timestampRejectionReason = HealthMetricsMath.sampleTimestampRejectionReason(atMs, receivedAtMs)
        val safeConductance = skinConductanceUs?.takeIf { it.isFinite() && it >= 0.0 }
        val safeTimestampMode = timestampMode
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        val statusReason = when (status) {
            null, 0 -> null
            -5 -> "watch_detached"
            -10 -> "low_signal_quality"
            else -> "status_$status"
        }
        val rejectionReason = timestampRejectionReason
            ?: statusReason
            ?: if (safeConductance == null) "missing_or_invalid_conductance" else null
        val decisionAtMs = healthSignalDecisionTimestamp(atMs, receivedAtMs, rejectionReason)

        append(
            JSONObject().apply {
                put("type", if (rejectionReason == null) "eda" else "eda_rejected")
                put("timestamp_ms", decisionAtMs)
                if (atMs > 0L) put("sample_at_ms", atMs)
                rawTimestamp?.let { put("eda_raw_timestamp", it) }
                safeTimestampMode?.let { put("eda_timestamp_mode", it) }
                safeConductance?.let { put("eda_skin_conductance_us", it) }
                status?.let { put("eda_status", it) }
                put("source", source)
                rejectionReason?.let { put("reason", it) }
                put("eda_sample_quality", rejectionReason ?: "accepted")
            }
        )
        val latest = updateLatest(triggerEvent = if (rejectionReason == null) "eda" else "eda-rejected") { latest ->
            latest.put("eda_available", true)
            putAvailabilityDiagnosticLatestFields(
                latest = latest,
                metric = METRIC_EDA,
                atMs = decisionAtMs,
                source = source,
                reason = rejectionReason ?: "sample accepted"
            )
            if (rejectionReason == null && safeConductance != null) {
                latest.put("eda_skin_conductance_us", safeConductance)
                latest.put("eda_at_ms", atMs)
                rawTimestamp?.let { latest.put("eda_raw_timestamp", it) } ?: latest.remove("eda_raw_timestamp")
                safeTimestampMode?.let { latest.put("eda_timestamp_mode", it) } ?: latest.remove("eda_timestamp_mode")
                status?.let { latest.put("eda_status", it) } ?: latest.remove("eda_status")
                latest.put("eda_source", source)
                latest.put("eda_sample_quality", "accepted")
            } else {
                latest.put("eda_sample_quality", rejectionReason ?: "rejected")
                latest.put("eda_rejected_at_ms", decisionAtMs)
                if (atMs > 0L) latest.put("eda_rejected_sample_at_ms", atMs)
                rawTimestamp?.let { latest.put("eda_rejected_raw_timestamp", it) }
                    ?: latest.remove("eda_rejected_raw_timestamp")
                safeTimestampMode?.let { latest.put("eda_rejected_timestamp_mode", it) }
                    ?: latest.remove("eda_rejected_timestamp_mode")
                safeConductance?.let { latest.put("eda_rejected_skin_conductance_us", it) }
                    ?: latest.remove("eda_rejected_skin_conductance_us")
                status?.let { latest.put("eda_rejected_status", it) } ?: latest.remove("eda_rejected_status")
                latest.put("eda_rejected_source", source)
                latest.put("eda_rejected_reason", rejectionReason ?: "rejected")
            }
            latest.put("status", "tracking")
            putStressFields(latest, decisionAtMs)
        }
        maybeAppendStress(latest, force = rejectionReason != null)
    }

    @Synchronized
    fun recordDynamicFaceDecision(
        state: DynamicFaceState?,
        status: ClawHarkStatus,
        payload: AgentFacePayload,
        triggerEvent: String,
        atMs: Long = System.currentTimeMillis(),
        force: Boolean = false,
        presentation: ClawHarkPresentation? = null,
        latestHealth: HealthMetricsLatest? = null,
        competingDynamicState: DynamicFaceState? = null,
        agentExecutionDecision: AgentExecutionDecision? = null
    ) {
        val dynamicPresentation = DynamicFaceBridgeFields.visiblePresentation(
            state = state,
            status = status,
            payload = payload,
            atMs = atMs,
            presentation = presentation
        )
        val visibleState = DynamicFaceBridgeFields.visibleState(state, dynamicPresentation)
        val presentationMode = presentation?.mode ?: dynamicPresentation?.mode
        val agentFaceSignature = AgentFaceAuditFields.decisionSignature(
            payload = payload,
            nowMs = atMs,
            candidateDynamicState = state,
            selectedDynamicState = visibleState,
            competingDynamicState = competingDynamicState,
            presentationMode = presentationMode
        )
        val emissionSignature = DynamicFaceEvent.decisionEmissionSignature(
            visibleState = visibleState,
            candidateState = state,
            competingState = competingDynamicState,
            presentationMode = presentationMode,
            presentationSignature = (presentation ?: dynamicPresentation)
                ?.let(ComplicationInsightEvent::emissionSignature),
            agentFaceSignature = agentFaceSignature
        )
        val localDynamicState = listOf(state, visibleState, competingDynamicState)
            .firstOrNull { candidate -> candidate != null && candidate.prioritySource != "agent" }
        val agentDynamicState = listOf(state, visibleState, competingDynamicState)
            .firstOrNull { candidate -> candidate != null && candidate.prioritySource == "agent" }
        val executionDecision = agentExecutionDecision ?: AgentExecutionPolicy.decide(
            status = status,
            payload = payload,
            nowMs = atMs,
            localDynamic = localDynamicState,
            agentDynamic = agentDynamicState
        )
        val shouldEmit = DynamicFaceEvent.shouldEmit(
            nowMs = atMs,
            lastAtMs = prefs.getLong(KEY_LAST_DYNAMIC_FACE_EMIT_MS, 0L),
            currentSignature = emissionSignature,
            lastSignature = prefs.getString(KEY_LAST_DYNAMIC_FACE_SIGNATURE, null),
            force = force,
            intervalMs = DYNAMIC_FACE_EMIT_INTERVAL_MS
        )

        updateLatest(notifyPresentation = false) { latest ->
            DynamicFaceBridgeFields.putInto(
                json = latest,
                state = visibleState,
                atMs = atMs,
                presentation = dynamicPresentation,
                status = status,
                competingState = competingDynamicState
            )
            AgentFaceAuditFields.putInto(
                json = latest,
                payload = payload,
                nowMs = atMs,
                candidateDynamicState = state,
                selectedDynamicState = visibleState,
                competingDynamicState = competingDynamicState,
                presentationMode = presentationMode
            )
            AgentExecutorBridgeFields.putInto(
                json = latest,
                status = status,
                payload = payload,
                nowMs = atMs,
                localDynamic = localDynamicState,
                agentDynamic = agentDynamicState
            )
            WatchFaceDecisionTraceFields.putInto(
                json = latest,
                surface = "dynamic_face_latest",
                presentation = dynamicPresentation,
                status = status,
                payload = payload,
                nowMs = atMs,
                candidateDynamicState = state,
                selectedDynamicState = visibleState,
                competingDynamicState = competingDynamicState,
                localDynamic = localDynamicState,
                agentDynamic = agentDynamicState,
                executionDecision = executionDecision
            )
        }
        maybeAppendAgentUpdateBundle(
            executionDecision = executionDecision,
            status = status,
            payload = payload,
            triggerEvent = triggerEvent,
            atMs = atMs,
            presentationMode = presentationMode,
            latestHealth = latestHealth,
            localDynamicState = localDynamicState,
            agentDynamicState = agentDynamicState,
            candidateDynamicState = state,
            selectedDynamicState = visibleState,
            competingDynamicState = competingDynamicState
        )
        maybeAppendAgentOverlayAudit(
            executionDecision = executionDecision,
            status = status,
            payload = payload,
            triggerEvent = triggerEvent,
            atMs = atMs,
            presentationMode = presentationMode,
            localDynamicState = localDynamicState,
            agentDynamicState = agentDynamicState,
            selectedDynamicState = visibleState,
            competingDynamicState = competingDynamicState
        )

        if (!shouldEmit) return
        append(
            DynamicFaceEvent.toJson(
                state = state,
                status = status,
                payload = payload,
                nowMs = atMs,
                triggerEvent = triggerEvent,
                presentation = presentation ?: dynamicPresentation,
                latestHealth = latestHealth,
                competingDynamicState = competingDynamicState
            )
        )
        prefs.edit()
            .putLong(KEY_LAST_DYNAMIC_FACE_EMIT_MS, atMs)
            .putString(KEY_LAST_DYNAMIC_FACE_SIGNATURE, emissionSignature)
            .apply()
    }

    private fun maybeAppendAgentUpdateBundle(
        executionDecision: AgentExecutionDecision,
        status: ClawHarkStatus,
        payload: AgentFacePayload,
        triggerEvent: String,
        atMs: Long,
        presentationMode: String?,
        latestHealth: HealthMetricsLatest?,
        localDynamicState: DynamicFaceState?,
        agentDynamicState: DynamicFaceState?,
        candidateDynamicState: DynamicFaceState?,
        selectedDynamicState: DynamicFaceState?,
        competingDynamicState: DynamicFaceState?
    ) {
        synchronized(AGENT_EVENT_EMIT_LOCK) {
            val signature = AgentUpdateBundleEvent.signature(
            decision = executionDecision,
            presentationMode = presentationMode,
            localDynamic = localDynamicState,
            agentDynamic = agentDynamicState,
            payload = payload
        )
        val signatureKey = signature.hashCode().toString()
        val signatureEmits = readAgentUpdateBundleSignatureEmits()
        if (!AgentUpdateBundleEvent.shouldEmit(
                nowMs = atMs,
                lastAtMs = prefs.getLong(KEY_LAST_AGENT_UPDATE_BUNDLE_EMIT_MS, 0L),
                currentSignature = signature,
                lastSignature = prefs.getString(KEY_LAST_AGENT_UPDATE_BUNDLE_SIGNATURE, null),
                decisionOutcome = executionDecision.outcome,
                lastEmitAtMsForSignature = signatureEmits[signatureKey]
            )
        ) {
            return
        }
        append(
            AgentUpdateBundleEvent.toJson(
                decision = executionDecision,
                status = status,
                payload = payload,
                nowMs = atMs,
                triggerEvent = triggerEvent,
                presentationMode = presentationMode,
                latestHealth = latestHealth,
                localDynamic = localDynamicState,
                agentDynamic = agentDynamicState,
                candidateDynamic = candidateDynamicState,
                selectedDynamic = selectedDynamicState,
                competingDynamic = competingDynamicState
            )
        )
        signatureEmits[signatureKey] = atMs
        prefs.edit()
            .putLong(KEY_LAST_AGENT_UPDATE_BUNDLE_EMIT_MS, atMs)
            .putString(KEY_LAST_AGENT_UPDATE_BUNDLE_SIGNATURE, signature)
            .putString(
                KEY_AGENT_UPDATE_BUNDLE_SIGNATURE_EMITS,
                agentUpdateBundleSignatureEmitsJson(signatureEmits, atMs)
            )
            .commit()
        }
    }

    private fun readAgentUpdateBundleSignatureEmits(): MutableMap<String, Long> {
        val raw = prefs.getString(KEY_AGENT_UPDATE_BUNDLE_SIGNATURE_EMITS, null) ?: return mutableMapOf()
        return try {
            val json = JSONObject(raw)
            val map = mutableMapOf<String, Long>()
            json.keys().forEach { key -> map[key] = json.optLong(key, 0L) }
            map
        } catch (_: Exception) {
            mutableMapOf()
        }
    }

    private fun agentUpdateBundleSignatureEmitsJson(emits: Map<String, Long>, nowMs: Long): String {
        val retainAfterMs = nowMs - 2 * RecorderBatteryLifePolicy.AGENT_UPDATE_BUNDLE_EMIT_INTERVAL_MS
        val retained = emits.entries
            .filter { it.value in (retainAfterMs + 1)..nowMs || it.value > nowMs }
            .sortedByDescending { it.value }
            .take(AGENT_UPDATE_BUNDLE_SIGNATURE_EMITS_MAX)
        return JSONObject().apply { retained.forEach { put(it.key, it.value) } }.toString()
    }

    private fun maybeAppendAgentOverlayAudit(
        executionDecision: AgentExecutionDecision,
        status: ClawHarkStatus,
        payload: AgentFacePayload,
        triggerEvent: String,
        atMs: Long,
        presentationMode: String?,
        localDynamicState: DynamicFaceState?,
        agentDynamicState: DynamicFaceState?,
        selectedDynamicState: DynamicFaceState?,
        competingDynamicState: DynamicFaceState?
    ) {
        synchronized(AGENT_EVENT_EMIT_LOCK) {
            val signature = AgentOverlayAuditEvent.signature(
            decision = executionDecision,
            presentationMode = presentationMode,
            localDynamic = localDynamicState,
            agentDynamic = agentDynamicState,
            selectedDynamic = selectedDynamicState,
            competingDynamic = competingDynamicState,
            payload = payload
        )
        val lastEmitAtMs = prefs.getLong(KEY_LAST_AGENT_OVERLAY_AUDIT_EMIT_MS, 0L)
        val lastSignature = prefs.getString(KEY_LAST_AGENT_OVERLAY_AUDIT_SIGNATURE, null)
        val signatureKey = signature.hashCode().toString()
        val signatureEmits = readOverlayAuditSignatureEmits()
        if (!AgentOverlayAuditEvent.shouldEmit(
                decision = executionDecision,
                nowMs = atMs,
                lastAtMs = lastEmitAtMs,
                currentSignature = signature,
                lastSignature = lastSignature,
                lastEmitAtMsForSignature = signatureEmits[signatureKey]
            )
        ) {
            if (AgentOverlayAuditEvent.shouldEmit(executionDecision) && signature != lastSignature) {
                recordOverlayAuditSuppressedTransition(signatureKey, atMs)
            }
            return
        }
        val suppressedSignatures = readOverlayAuditSuppressedSignatures()
        append(
            AgentOverlayAuditEvent.toJson(
                decision = executionDecision,
                status = status,
                payload = payload,
                nowMs = atMs,
                triggerEvent = triggerEvent,
                presentationMode = presentationMode,
                localDynamic = localDynamicState,
                agentDynamic = agentDynamicState,
                selectedDynamic = selectedDynamicState,
                competingDynamic = competingDynamicState,
                suppressedTransitions = prefs.getInt(KEY_AGENT_OVERLAY_AUDIT_SUPPRESSED_COUNT, 0),
                suppressedSignatures = suppressedSignatures.size,
                suppressedSinceMs = prefs.getLong(KEY_AGENT_OVERLAY_AUDIT_SUPPRESSED_SINCE_MS, 0L)
            )
        )
        signatureEmits[signatureKey] = atMs
        prefs.edit()
            .putLong(KEY_LAST_AGENT_OVERLAY_AUDIT_EMIT_MS, atMs)
            .putString(KEY_LAST_AGENT_OVERLAY_AUDIT_SIGNATURE, signature)
            .putString(
                KEY_AGENT_OVERLAY_AUDIT_SIGNATURE_EMITS,
                overlayAuditSignatureEmitsJson(signatureEmits, atMs)
            )
            .putInt(KEY_AGENT_OVERLAY_AUDIT_SUPPRESSED_COUNT, 0)
            .remove(KEY_AGENT_OVERLAY_AUDIT_SUPPRESSED_SIGNATURES)
            .putLong(KEY_AGENT_OVERLAY_AUDIT_SUPPRESSED_SINCE_MS, 0L)
            .commit()
        }
    }

    private fun readOverlayAuditSignatureEmits(): MutableMap<String, Long> {
        val raw = prefs.getString(KEY_AGENT_OVERLAY_AUDIT_SIGNATURE_EMITS, null) ?: return mutableMapOf()
        return try {
            val json = JSONObject(raw)
            val map = mutableMapOf<String, Long>()
            json.keys().forEach { key -> map[key] = json.optLong(key, 0L) }
            map
        } catch (_: Exception) {
            mutableMapOf()
        }
    }

    private fun overlayAuditSignatureEmitsJson(emits: Map<String, Long>, nowMs: Long): String {
        val retainAfterMs = nowMs - 2 * RecorderBatteryLifePolicy.AGENT_UPDATE_BUNDLE_EMIT_INTERVAL_MS
        val retained = emits.entries
            .filter { it.value in (retainAfterMs + 1)..nowMs || it.value > nowMs }
            .sortedByDescending { it.value }
            .take(AGENT_OVERLAY_AUDIT_SIGNATURE_EMITS_MAX)
        return JSONObject().apply { retained.forEach { put(it.key, it.value) } }.toString()
    }

    private fun readOverlayAuditSuppressedSignatures(): Set<String> {
        val raw = prefs.getString(KEY_AGENT_OVERLAY_AUDIT_SUPPRESSED_SIGNATURES, null) ?: return emptySet()
        return try {
            val json = JSONArray(raw)
            (0 until json.length()).mapNotNull { json.optString(it).takeIf { s -> s.isNotBlank() } }.toSet()
        } catch (_: Exception) {
            emptySet()
        }
    }

    private fun recordOverlayAuditSuppressedTransition(signatureKey: String, atMs: Long) {
        val signatures = readOverlayAuditSuppressedSignatures().toMutableSet()
        if (signatures.size < AGENT_OVERLAY_AUDIT_SUPPRESSED_SIGNATURES_MAX) {
            signatures.add(signatureKey)
        }
        val sinceMs = prefs.getLong(KEY_AGENT_OVERLAY_AUDIT_SUPPRESSED_SINCE_MS, 0L)
        prefs.edit()
            .putInt(
                KEY_AGENT_OVERLAY_AUDIT_SUPPRESSED_COUNT,
                prefs.getInt(KEY_AGENT_OVERLAY_AUDIT_SUPPRESSED_COUNT, 0) + 1
            )
            .putString(
                KEY_AGENT_OVERLAY_AUDIT_SUPPRESSED_SIGNATURES,
                JSONArray(signatures.toList()).toString()
            )
            .putLong(
                KEY_AGENT_OVERLAY_AUDIT_SUPPRESSED_SINCE_MS,
                if (sinceMs > 0L) sinceMs else atMs
            )
            .apply()
    }

    @Synchronized
    fun recordComplicationInsight(
        presentation: ClawHarkPresentation,
        status: ClawHarkStatus,
        payload: AgentFacePayload,
        triggerEvent: String,
        atMs: Long = System.currentTimeMillis(),
        force: Boolean = false,
        latestHealth: HealthMetricsLatest? = null,
        candidateDynamicState: DynamicFaceState? = null,
        selectedDynamicState: DynamicFaceState? = candidateDynamicState?.takeIf { presentation.mode == it.mode },
        competingDynamicState: DynamicFaceState? = null
    ) {
        val agentFaceSignature = AgentFaceAuditFields.decisionSignature(
            payload = payload,
            nowMs = atMs,
            candidateDynamicState = candidateDynamicState,
            selectedDynamicState = selectedDynamicState,
            competingDynamicState = competingDynamicState,
            presentationMode = presentation.mode
        )
        val emissionSignature = ComplicationInsightEvent.decisionEmissionSignature(
            presentation = presentation,
            candidateDynamicState = candidateDynamicState,
            selectedDynamicState = selectedDynamicState,
            competingDynamicState = competingDynamicState,
            agentFaceSignature = agentFaceSignature
        )
        val shouldEmit = ComplicationInsightEvent.shouldEmit(
            nowMs = atMs,
            lastAtMs = prefs.getLong(KEY_LAST_COMPLICATION_EMIT_MS, 0L),
            currentSignature = emissionSignature,
            lastSignature = prefs.getString(KEY_LAST_COMPLICATION_SIGNATURE, null),
            force = force,
            intervalMs = COMPLICATION_EMIT_INTERVAL_MS
        )
        val localDynamicState = listOf(candidateDynamicState, selectedDynamicState, competingDynamicState)
            .firstOrNull { state -> state != null && state.prioritySource != "agent" }
        val agentDynamicState = listOf(candidateDynamicState, selectedDynamicState, competingDynamicState)
            .firstOrNull { state -> state != null && state.prioritySource == "agent" }
        val executionDecision = AgentExecutionPolicy.decide(
            status = status,
            payload = payload,
            nowMs = atMs,
            localDynamic = localDynamicState,
            agentDynamic = agentDynamicState
        )

        updateLatest(notifyPresentation = false) { latest ->
            ComplicationInsightBridgeFields.putInto(
                json = latest,
                presentation = presentation,
                atMs = atMs,
                status = status,
                candidateDynamicState = candidateDynamicState,
                selectedDynamicState = selectedDynamicState,
                competingDynamicState = competingDynamicState
            )
            AgentFaceAuditFields.putInto(
                json = latest,
                payload = payload,
                nowMs = atMs,
                candidateDynamicState = candidateDynamicState,
                selectedDynamicState = selectedDynamicState,
                competingDynamicState = competingDynamicState,
                presentationMode = presentation.mode
            )
            AgentExecutorBridgeFields.putInto(
                json = latest,
                status = status,
                payload = payload,
                nowMs = atMs,
                localDynamic = localDynamicState,
                agentDynamic = agentDynamicState
            )
            WatchFaceDecisionTraceFields.putInto(
                json = latest,
                surface = "complication_latest",
                presentation = presentation,
                status = status,
                payload = payload,
                nowMs = atMs,
                candidateDynamicState = candidateDynamicState,
                selectedDynamicState = selectedDynamicState,
                competingDynamicState = competingDynamicState,
                localDynamic = localDynamicState,
                agentDynamic = agentDynamicState,
                executionDecision = executionDecision
            )
        }
        maybeAppendAgentUpdateBundle(
            executionDecision = executionDecision,
            status = status,
            payload = payload,
            triggerEvent = triggerEvent,
            atMs = atMs,
            presentationMode = presentation.mode,
            latestHealth = latestHealth,
            localDynamicState = localDynamicState,
            agentDynamicState = agentDynamicState,
            candidateDynamicState = candidateDynamicState,
            selectedDynamicState = selectedDynamicState,
            competingDynamicState = competingDynamicState
        )
        maybeAppendAgentOverlayAudit(
            executionDecision = executionDecision,
            status = status,
            payload = payload,
            triggerEvent = triggerEvent,
            atMs = atMs,
            presentationMode = presentation.mode,
            localDynamicState = localDynamicState,
            agentDynamicState = agentDynamicState,
            selectedDynamicState = selectedDynamicState,
            competingDynamicState = competingDynamicState
        )

        if (!shouldEmit) return
        append(
            ComplicationInsightEvent.toJson(
                presentation = presentation,
                status = status,
                payload = payload,
                nowMs = atMs,
                triggerEvent = triggerEvent,
                latestHealth = latestHealth,
                candidateDynamicState = candidateDynamicState,
                selectedDynamicState = selectedDynamicState,
                competingDynamicState = competingDynamicState
            )
        )
        prefs.edit()
            .putLong(KEY_LAST_COMPLICATION_EMIT_MS, atMs)
            .putString(KEY_LAST_COMPLICATION_SIGNATURE, emissionSignature)
            .apply()
    }

    @Synchronized
    fun appendBatteryTelemetry(event: JSONObject) {
        append(event)
    }

    @Synchronized
    fun appendDriveManifestEvidence(evidence: DriveManifestEvidenceRecord) {
        append(DriveManifestEvidenceEvent.toJson(evidence))
    }

    @Synchronized
    fun appendDriveTransferAttribution(
        snapshot: DriveTransferAttributionSnapshot,
        reason: String,
        atMs: Long = System.currentTimeMillis()
    ) {
        if (!snapshot.hasSession) return
        append(DriveTransferAttributionEvent.toJson(snapshot, reason, atMs))
    }

    @Synchronized
    fun appendHealthSnapshot(
        reason: String,
        latestHealth: HealthMetricsLatest,
        atMs: Long = System.currentTimeMillis(),
        status: ClawHarkStatus? = null,
        payload: AgentFacePayload? = null
    ) {
        val event = JSONObject().apply {
            put("type", "health_snapshot")
            put("timestamp_ms", atMs)
            put("health_snapshot_reason", reason.ifBlank { "unspecified" })
            put("health_snapshot_interval_ms", RecorderBatteryLifePolicy.STATUS_SNAPSHOT_INTERVAL_MS)
            if (status != null) {
                HealthEvidenceEventFields.putInto(this, status, latestHealth, atMs)
            } else {
                HealthEvidenceEventFields.putInto(this, latestHealth, atMs)
            }
            if (status != null && payload != null) {
                val decision = WatchFaceDecisionSelector.select(status, payload, atMs)
                AgentFaceAuditFields.putInto(
                    json = this,
                    payload = payload,
                    nowMs = atMs,
                    candidateDynamicState = decision.dynamicCandidate,
                    selectedDynamicState = decision.selectedDynamicFace,
                    competingDynamicState = decision.competingDynamicCandidate,
                    presentationMode = decision.presentation.mode
                )
                AgentExecutorBridgeFields.putInto(
                    json = this,
                    status = status,
                    payload = payload,
                    nowMs = atMs,
                    localDynamic = decision.localDynamicCandidate,
                    agentDynamic = decision.agentDynamicCandidate
                )
                WatchFaceDecisionTraceFields.putInto(
                    json = this,
                    surface = "health_snapshot",
                    presentation = decision.presentation,
                    status = status,
                    payload = payload,
                    nowMs = atMs,
                    candidateDynamicState = decision.dynamicCandidate,
                    selectedDynamicState = decision.selectedDynamicFace,
                    competingDynamicState = decision.competingDynamicCandidate,
                    localDynamic = decision.localDynamicCandidate,
                    agentDynamic = decision.agentDynamicCandidate,
                    executionDecision = decision.agentExecutionDecision
                )
            }
        }
        append(event)
    }

    @Synchronized
    fun appendMicHeartbeat(
        reason: String,
        micFields: StatusMicFields,
        atMs: Long = System.currentTimeMillis(),
        recorderEnabled: Boolean,
        sampleRateHz: Int,
        audioReadBufferMs: Long,
        chunkDurationMs: Long,
        aacBitRateBps: Int,
        heartbeatIntervalMs: Long
    ) {
        val event = JSONObject().apply {
            put("type", "mic_heartbeat")
            put("timestamp_ms", atMs)
            put("mic_heartbeat_reason", reason.ifBlank { "unspecified" })
            put("mic_heartbeat_interval_ms", heartbeatIntervalMs)
            put("mic_heartbeat_version", 1)
            put("mic_capture_contract", "always_on")
            put("recorder_enabled", recorderEnabled)
            put("recording", micFields.micHardwareActive)
            put("recorder_service_recording", micFields.recorderServiceRecording)
            put("audio_session_id", micFields.audioSessionId)
            put("recording_started_ms", micFields.recordingStartedMs)
            put("total_chunks", micFields.totalChunks)
            put("chunks_with_voice", micFields.chunksWithVoice)
            put("chunks_without_voice", micFields.chunksWithoutVoice)
            put("read_errors", micFields.readErrors)
            put("audio_record_recording_state", micFields.audioRecordRecordingState)
            put("audio_record_active", micFields.audioRecordActive)
            put("mic_hardware_active", micFields.micHardwareActive)
            put("mic_session_present", micFields.micSessionPresent)
            put("mic_session_active", micFields.micSessionActive)
            put("mic_session_observable", micFields.micSessionObservable)
            put("mic_silenced_by_system", micFields.micSilencedBySystem)
            put("mic_rearm_attempts", micFields.micRearmAttempts)
            put("mic_rearm_in_flight", micFields.micRearmInFlight)
            put("audio_read_restart_in_flight", micFields.audioReadRestartInFlight)
            put("sample_rate_hz", sampleRateHz)
            put("audio_read_buffer_ms", audioReadBufferMs)
            put("chunk_duration_ms", chunkDurationMs)
            put("aac_bit_rate_bps", aacBitRateBps)
        }
        append(event)
    }

    @Synchronized
    fun appendRuntimeGapDiagnostic(
        channel: String,
        reason: String,
        previousAtMs: Long,
        atMs: Long = System.currentTimeMillis(),
        expectedIntervalMs: Long,
        micFields: StatusMicFields? = null
    ) {
        if (previousAtMs <= 0L || atMs <= previousAtMs) return
        val gapMs = atMs - previousAtMs
        val event = JSONObject().apply {
            put("type", "runtime_gap_diagnostic")
            put("timestamp_ms", atMs)
            put("runtime_gap_diagnostic_version", 1)
            put("runtime_gap_channel", channel.ifBlank { "unknown" })
            put("runtime_gap_reason", reason.ifBlank { "unspecified" })
            put("runtime_gap_previous_at_ms", previousAtMs)
            put("runtime_gap_current_at_ms", atMs)
            put("runtime_gap_ms", gapMs)
            put("runtime_gap_expected_interval_ms", expectedIntervalMs)
            put(
                "runtime_gap_expected_intervals_missed",
                if (expectedIntervalMs > 0L) gapMs / expectedIntervalMs else 0L
            )
            put(
                "runtime_gap_exceeds_mic_continuity_limit",
                gapMs > RecorderBatteryLifePolicy.MIC_HEARTBEAT_GAP_DIAGNOSTIC_MS
            )
            micFields?.let { fields ->
                put("recording", fields.micHardwareActive)
                put("recorder_service_recording", fields.recorderServiceRecording)
                put("audio_record_active", fields.audioRecordActive)
                put("mic_hardware_active", fields.micHardwareActive)
                put("mic_session_present", fields.micSessionPresent)
                put("mic_session_active", fields.micSessionActive)
                put("mic_session_observable", fields.micSessionObservable)
                put("mic_silenced_by_system", fields.micSilencedBySystem)
                put("audio_read_restart_in_flight", fields.audioReadRestartInFlight)
                put("mic_rearm_in_flight", fields.micRearmInFlight)
                put("mic_rearm_attempts", fields.micRearmAttempts)
            }
        }
        append(event)
        updateLatest(triggerEvent = "runtime-gap-diagnostic", notifyPresentation = false) { latest ->
            latest.put("runtime_gap_diagnostic_at_ms", atMs)
            latest.put("runtime_gap_channel", channel.ifBlank { "unknown" })
            latest.put("runtime_gap_reason", reason.ifBlank { "unspecified" })
            latest.put("runtime_gap_ms", gapMs)
            latest.put("runtime_gap_previous_at_ms", previousAtMs)
            latest.put("runtime_gap_expected_interval_ms", expectedIntervalMs)
            latest.put(
                "runtime_gap_expected_intervals_missed",
                if (expectedIntervalMs > 0L) gapMs / expectedIntervalMs else 0L
            )
            latest.put(
                "runtime_gap_exceeds_mic_continuity_limit",
                gapMs > RecorderBatteryLifePolicy.MIC_HEARTBEAT_GAP_DIAGNOSTIC_MS
            )
        }
    }

    @Synchronized
    fun appendHealthRuntimeRecovery(
        decision: HealthRuntimeRecoveryDecision,
        latestHealth: HealthMetricsLatest,
        atMs: Long = System.currentTimeMillis()
    ) {
        if (!decision.shouldRefresh) return
        val reason = decision.reason?.takeIf { it.isNotBlank() } ?: "unspecified"
        val event = JSONObject().apply {
            put("type", "health_runtime_recovery")
            put("timestamp_ms", atMs)
            put("health_runtime_recovery_reason", reason)
            decision.staleMs?.let { put("health_runtime_recovery_stale_ms", it) }
            HealthEvidenceEventFields.putInto(this, latestHealth, atMs)
        }
        append(event)
        updateLatest(triggerEvent = "health-runtime-recovery", notifyPresentation = false) { latest ->
            latest.put("health_runtime_recovery_at_ms", atMs)
            latest.put("health_runtime_recovery_reason", reason)
            decision.staleMs?.let { latest.put("health_runtime_recovery_stale_ms", it) }
                ?: latest.remove("health_runtime_recovery_stale_ms")
        }
    }

    @Synchronized
    fun rotatePendingForUpload(): List<File> {
        val currentActive = activeFile(createIfMissing = false)
        val activeFiles = healthActiveBatchFiles(pendingDir().listFiles()?.toList() ?: emptyList())

        activeFiles.forEach { active ->
            val rotated = uniquePendingFile(rotatedHealthBatchName(active.name, batchFormat.format(Date())))
            if (active.renameTo(rotated)) {
                if (currentActive?.absolutePath == active.absolutePath) {
                    prefs.edit().remove(KEY_ACTIVE_FILE).apply()
                }
            } else {
                AppLog.e(TAG, "Failed to rotate active health batch for upload: ${active.name}")
            }
        }
        return healthUploadFiles(pendingDir().listFiles()?.toList() ?: emptyList())
    }

    @Synchronized
    fun pendingFiles(): List<File> {
        return healthPendingFiles(pendingDir().listFiles()?.toList() ?: emptyList())
    }

    @Synchronized
    fun pendingSummary(): HealthPendingSummary {
        return summarizeHealthPendingFiles(pendingDir().listFiles()?.toList() ?: emptyList())
    }

    @Synchronized
    fun latest(): HealthMetricsLatest {
        val file = latestFile()
        if (!file.exists()) return HealthMetricsLatest()
        return try {
            val json = JSONObject(file.readText())
            HealthMetricsLatest.fromJson(json)
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed to read health latest", e)
            HealthMetricsLatest(status = "read-failed")
        }
    }

    @Synchronized
    fun refreshLatestFreshness(nowMs: Long = System.currentTimeMillis()): HealthMetricsLatest {
        val file = latestFile()
        if (!file.exists()) return HealthMetricsLatest()
        return try {
            val json = JSONObject(file.readText())
            val previousStress = lastKnownStressValueFromPrefs()
            putLatestFreshnessAndStressFields(json, nowMs)
            preserveLatestStressForDisplay(json, nowMs, previousStress)
            maybeAppendStress(json)
            file.writeTextAtomically(json.toString(2))
            val latestHealth = HealthMetricsLatest.fromJson(json, preserveInvalidCurrentVitals = true)
            try {
                presentationUpdateListener?.invoke(latestHealth, nowMs, "health-latest-freshness")
            } catch (e: Exception) {
                AppLog.e(TAG, "Failed to notify health freshness update", e)
            }
            latestHealth
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed to refresh health latest freshness", e)
            HealthMetricsLatest(status = "read-failed")
        }
    }

    private fun append(json: JSONObject) {
        val file = activeFile(createIfMissing = true) ?: return
        file.parentFile?.mkdirs()
        file.appendText(json.toString() + "\n")
    }

    private fun activeFile(createIfMissing: Boolean): File? {
        val stored = prefs.getString(KEY_ACTIVE_FILE, null)
        if (stored != null) return File(stored)
        if (!createIfMissing) return null
        val file = File(pendingDir(), "health_${batchFormat.format(Date())}_active.jsonl")
        prefs.edit().putString(KEY_ACTIVE_FILE, file.absolutePath).apply()
        return file
    }

    private fun updateLatest(
        triggerEvent: String = "health-latest-updated",
        notifyPresentation: Boolean = true,
        block: (JSONObject) -> Unit
    ): JSONObject {
        val file = latestFile()
        val json = readLatestJson(file)
        val updatedAtMs = System.currentTimeMillis()
        json.put("updated_at_ms", updatedAtMs)
        json.put("date", dayFormat.format(Date()))
        block(json)
        file.writeTextAtomically(json.toString(2))
        if (notifyPresentation) {
            try {
                presentationUpdateListener?.invoke(
                    HealthMetricsLatest.fromJson(json, preserveInvalidCurrentVitals = true),
                    updatedAtMs,
                    triggerEvent
                )
            } catch (e: Exception) {
                AppLog.e(TAG, "Failed to notify health presentation update", e)
            }
        }
        return json
    }

    private fun readLatestJson(file: File = latestFile()): JSONObject {
        return if (file.exists()) {
            try {
                JSONObject(file.readText())
            } catch (_: Exception) {
                JSONObject()
            }
        } else {
            JSONObject()
        }
    }

    private fun putStressFields(latest: JSONObject, nowMs: Long) {
        val previousStress = lastKnownStressValueFromPrefs()
        putLatestFreshnessAndStressFields(latest, nowMs)
        preserveLatestStressForDisplay(latest, nowMs, previousStress)
    }

    private fun preserveLatestStressForDisplay(
        latest: JSONObject,
        nowMs: Long,
        previousStress: LastKnownStressValue?
    ) {
        val status = HealthMetricsLatest.fromJson(latest, preserveInvalidCurrentVitals = true)
        val currentStress = LastKnownStressValue.from(latest)
        if (currentStress != null) {
            if (currentStress.retentionSuppressionReason(status, nowMs) == null) {
                rememberLastKnownStressValue(currentStress)
            }
            writeLastKnownStressSnapshot(latest)
        } else if (
            previousStress != null &&
            previousStress.retentionSuppressionReason(status, nowMs) == null
        ) {
            latest.copyLastKnownStressFieldsFrom(previousStress, nowMs)
            writeLastKnownStressSnapshot(latest)
        } else if (previousStress != null) {
            latest.put(
                "stress_retention_suppressed_reason",
                previousStress.retentionSuppressionReason(status, nowMs) ?: "stress_retention_suppressed"
            )
        }
    }

    private fun rememberLastKnownStressValue(value: LastKnownStressValue) {
        prefs.edit()
            .putInt(KEY_LAST_KNOWN_STRESS_SCORE, value.score)
            .putDouble(KEY_LAST_KNOWN_STRESS_CONFIDENCE, value.confidence)
            .putLong(KEY_LAST_KNOWN_STRESS_AT_MS, value.atMs)
            .apply()
    }

    private fun writeLastKnownStressSnapshot(source: JSONObject) {
        if (source.lastKnownStressScoreForMergeOrNull() == null) return
        val snapshot = JSONObject()
        val keys = source.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (key.startsWith("stress_")) {
                snapshot.put(key, source.get(key))
            }
        }
        source.optNonNegativeLongOrNull("timestamp_ms")
            ?.takeIf { it > 0L }
            ?.let { snapshot.put("timestamp_ms", it) }
        source.optNonNegativeLongOrNull("updated_at_ms")
            ?.takeIf { it > 0L }
            ?.let { snapshot.put("updated_at_ms", it) }
        stressLatestFile().writeTextAtomically(snapshot.toString(2))
    }

    private fun lastKnownStressValueFromPrefs(): LastKnownStressValue? {
        if (!prefs.contains(KEY_LAST_KNOWN_STRESS_SCORE) || !prefs.contains(KEY_LAST_KNOWN_STRESS_AT_MS)) {
            return null
        }
        val score = StressDisplayPolicy.validStressScoreOrNull(
            prefs.getInt(KEY_LAST_KNOWN_STRESS_SCORE, -1)
        ) ?: return null
        val atMs = prefs.getLong(KEY_LAST_KNOWN_STRESS_AT_MS, 0L).takeIf { it > 0L } ?: return null
        val confidence = prefs.getNullableDouble(KEY_LAST_KNOWN_STRESS_CONFIDENCE)
            ?.takeIf { it.isFinite() && it in 0.0..1.0 }
            ?: 0.0
        return LastKnownStressValue(score = score, confidence = confidence, atMs = atMs)
    }

    private fun JSONObject.copyLastKnownStressFieldsFrom(value: LastKnownStressValue, nowMs: Long) {
        if (validStressScoreForMergeOrNull("stress_score") != null) return
        val displayBlockers = StressDisplayPolicy.displayBlockers(
            score = value.score,
            confidence = value.confidence,
            atMs = value.atMs,
            nowMs = nowMs,
            producerDisplayable = false
        )
        put("stress_available", true)
        put("stress_score", value.score)
        put("stress_confidence", value.confidence)
        put("stress_confidence_tier", StressDisplayPolicy.confidenceTier(value.score, value.confidence))
        put("stress_displayable", false)
        put(
            "stress_display_state",
            StressDisplayPolicy.displayState(
                score = value.score,
                confidence = value.confidence,
                atMs = value.atMs,
                nowMs = nowMs,
                displayBlockers = displayBlockers
            )
        )
        StressDisplayPolicy.staleAfterMs(value.atMs)?.let { put("stress_stale_after_ms", it) }
            ?: remove("stress_stale_after_ms")
        put("stress_level", StressDisplayPolicy.stressLevel(value.score, value.confidence))
        put("stress_short_text", StressDisplayPolicy.latestStressShortText(value.score, value.confidence))
        put("stress_label", StressDisplayPolicy.stressLabel(value.score, value.confidence))
        put("stress_at_ms", value.atMs)
        put("stress_display_blockers", JSONArray(displayBlockers))
        put("stress_retained_last_known", true)
    }

    private fun maybeAppendStress(latest: JSONObject, force: Boolean = false) {
        val latestHealth = HealthMetricsLatest.fromJson(latest, preserveInvalidCurrentVitals = true)
        val score = latestHealth.stressScore.takeIf { latestHealth.stressAvailable }
        val nowMs = latest.optNonNegativeLongOrNull("stress_calculated_at_ms")
            ?.takeIf { it > 0L }
            ?: System.currentTimeMillis()
        val signature = HealthStressEvent.signature(latestHealth, nowMs)
        val lastAtMs = prefs.getLong(KEY_LAST_STRESS_EMIT_MS, 0L)
        val lastScoreKey = prefs.getInt(KEY_LAST_STRESS_EMIT_SCORE, HealthStressEvent.NO_SCORE_KEY)
        if (!HealthStressEvent.shouldEmit(
                nowMs = nowMs,
                lastAtMs = lastAtMs,
                currentScore = score,
                lastScoreKey = lastScoreKey,
                currentSignature = signature,
                lastSignature = prefs.getString(KEY_LAST_STRESS_EMIT_SIGNATURE, null),
                force = force,
                intervalMs = STRESS_EMIT_INTERVAL_MS,
                scoreDelta = STRESS_EMIT_SCORE_DELTA,
                keepaliveIntervalMs = STRESS_EMIT_KEEPALIVE_INTERVAL_MS
            )
        ) return

        append(
            HealthStressEvent.toJson(latest, nowMs)
        )
        prefs.edit()
            .putLong(KEY_LAST_STRESS_EMIT_MS, nowMs)
            .putInt(KEY_LAST_STRESS_EMIT_SCORE, HealthStressEvent.scoreKey(score))
            .putString(KEY_LAST_STRESS_EMIT_SIGNATURE, signature)
            .apply()
    }

    private fun updateHeartRateBaseline(bpm: Double, exerciseContext: Boolean, movementContext: Boolean): BaselineUpdate {
        val current = prefs.getNullableDouble(KEY_HR_BASELINE_BPM)
        val decision = HealthMetricsMath.heartRateBaselineSampleDecision(
            bpm = bpm,
            currentBaselineBpm = current,
            exerciseContext = exerciseContext,
            movementContext = movementContext
        )
        val currentSamples = prefs.getInt(KEY_HR_BASELINE_COUNT, 0)
        if (!decision.accepted) {
            return BaselineUpdate(previous = current, next = current, samples = currentSamples, updated = false, status = decision.reason)
        }

        val next = updateBaseline(
            current = current,
            sample = bpm,
            countKey = KEY_HR_BASELINE_COUNT,
            alpha = BASELINE_EWMA_ALPHA
        )
        prefs.edit().putDouble(KEY_HR_BASELINE_BPM, next).apply()
        return BaselineUpdate(
            previous = current,
            next = next,
            samples = (currentSamples + 1).coerceAtMost(Int.MAX_VALUE),
            updated = true,
            status = decision.reason
        )
    }

    private fun rememberHeartRateSample(bpm: Double, atMs: Long, source: String): HeartRateSummary {
        val recent = recentHeartRateSamples(atMs).toMutableList()
        recent += HeartRateSample(bpm = bpm, atMs = atMs)
        val filtered = recent
            .filter { atMs - it.atMs in 0L..HEART_RATE_SUMMARY_WINDOW_MS }
            .sortedBy { it.atMs }
            .takeLast(MAX_RECENT_HR_SAMPLES)
        val summary = HealthMetricsMath.heartRateSummary(filtered, atMs)
        prefs.edit()
            .putDouble(KEY_LAST_HR_SAMPLE_BPM, bpm)
            .putLong(KEY_LAST_HR_SAMPLE_AT_MS, atMs)
            .putString(KEY_LAST_HR_SAMPLE_SOURCE, source)
            .putString(KEY_RECENT_HR_SAMPLES, JSONArray().apply {
                filtered.forEach { sample ->
                    put(JSONObject().apply {
                        put("bpm", sample.bpm)
                        put("at_ms", sample.atMs)
                    })
                }
            }.toString())
            .apply()
        return summary
    }

    private fun recentHeartRateSamples(nowMs: Long): List<HeartRateSample> {
        val raw = prefs.getString(KEY_RECENT_HR_SAMPLES, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val bpm = item.optDouble("bpm", Double.NaN)
                    val atMs = item.optNonNegativeLongOrNull("at_ms")?.takeIf { it > 0L } ?: 0L
                    if (HealthMetricsMath.isPlausibleHeartRateBpm(bpm) && nowMs - atMs in 0L..HEART_RATE_SUMMARY_WINDOW_MS) {
                        add(HeartRateSample(bpm = bpm, atMs = atMs))
                    }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun putHeartRateSummaryFields(latest: JSONObject, summary: HeartRateSummary) {
        summary.avg1mBpm?.let { latest.put("heart_rate_1m_avg_bpm", it) } ?: latest.remove("heart_rate_1m_avg_bpm")
        summary.avg5mBpm?.let { latest.put("heart_rate_5m_avg_bpm", it) } ?: latest.remove("heart_rate_5m_avg_bpm")
        summary.trendBpmPerMin?.let { latest.put("heart_rate_trend_bpm_per_min", it) } ?: latest.remove("heart_rate_trend_bpm_per_min")
        latest.put("heart_rate_1m_samples", summary.samples1m)
        latest.put("heart_rate_5m_samples", summary.samples5m)
    }

    private fun rememberHrvRmssdSample(rmssdMs: Double, atMs: Long): HrvRmssdSummary {
        val recent = recentHrvRmssdSamples(atMs).toMutableList()
        recent += HrvRmssdSample(rmssdMs = rmssdMs, atMs = atMs)
        val filtered = recent
            .filter { atMs - it.atMs in 0L..HEART_RATE_SUMMARY_WINDOW_MS }
            .sortedBy { it.atMs }
            .takeLast(MAX_RECENT_HRV_SAMPLES)
        val summary = HealthMetricsMath.hrvRmssdSummary(filtered, atMs)
        prefs.edit()
            .putString(KEY_RECENT_HRV_RMSSD_SAMPLES, JSONArray().apply {
                filtered.forEach { sample ->
                    put(JSONObject().apply {
                        put("rmssd_ms", sample.rmssdMs)
                        put("at_ms", sample.atMs)
                    })
                }
            }.toString())
            .apply()
        return summary
    }

    private fun recentHrvRmssdSamples(nowMs: Long): List<HrvRmssdSample> {
        val raw = prefs.getString(KEY_RECENT_HRV_RMSSD_SAMPLES, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val rmssdMs = item.optDouble("rmssd_ms", Double.NaN)
                    val atMs = item.optNonNegativeLongOrNull("at_ms")?.takeIf { it > 0L } ?: 0L
                    if (HealthMetricsMath.isPlausibleHrvRmssdMs(rmssdMs) && nowMs - atMs in 0L..HEART_RATE_SUMMARY_WINDOW_MS) {
                        add(HrvRmssdSample(rmssdMs = rmssdMs, atMs = atMs))
                    }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun putHrvRmssdSummaryFields(latest: JSONObject, summary: HrvRmssdSummary) {
        summary.avg1mMs?.let { latest.put("hrv_1m_avg_ms", it) } ?: latest.remove("hrv_1m_avg_ms")
        summary.avg5mMs?.let { latest.put("hrv_5m_avg_ms", it) } ?: latest.remove("hrv_5m_avg_ms")
        summary.trendMsPerMin?.let { latest.put("hrv_trend_ms_per_min", it) } ?: latest.remove("hrv_trend_ms_per_min")
        latest.put("hrv_1m_samples", summary.samples1m)
        latest.put("hrv_5m_samples", summary.samples5m)
    }

    private fun putDailyMetricRate(
        latest: JSONObject,
        atMs: Long,
        rate: MetricRate?,
        deltaKey: String,
        windowKey: String,
        perMinuteKey: String,
        currentValue: Double,
        previousValue: Double?,
        previousAtMs: Long,
        maxPerMinute: Double = Double.POSITIVE_INFINITY
    ) {
        putDailyMetricRateLatestFields(
            latest = latest,
            atMs = atMs,
            rate = rate,
            deltaKey = deltaKey,
            windowKey = windowKey,
            perMinuteKey = perMinuteKey,
            currentValue = currentValue,
            previousValue = previousValue,
            previousAtMs = previousAtMs,
            maxPerMinute = maxPerMinute
        )
    }

    private fun putMovementFields(latest: JSONObject, atMs: Long) {
        putMovementLatestFields(latest, atMs)
    }

    private fun putBaselineStatusFields(
        latest: JSONObject,
        prefix: String,
        update: BaselineUpdate,
        atMs: Long
    ) {
        val baselineKey = when (prefix) {
            "heart_rate" -> "heart_rate_baseline_bpm"
            "hrv" -> "hrv_baseline_rmssd_ms"
            else -> "${prefix}_baseline"
        }
        latest.put("${prefix}_baseline_updated", update.updated)
        latest.put("${prefix}_baseline_status", update.status)
        latest.put("${prefix}_baseline_samples", update.samples)
        latest.put("${prefix}_baseline_at_ms", atMs)
        update.next?.let { latest.put(baselineKey, it) } ?: latest.remove(baselineKey)
    }

    private fun putRejectedHrvFields(
        latest: JSONObject,
        rmssdMs: Double?,
        atMs: Long,
        sampleAtMs: Long = atMs,
        source: String? = null,
        reason: String,
        quality: Double?,
        windowMs: Double?,
        windowStartMs: Long? = null,
        windowEndMs: Long? = null,
        meanHeartRateBpm: Double?,
        cleanRrCount: Int,
        rawRrCount: Int,
        rejectedRrCount: Int,
        lowConfidenceRrCount: Int,
        referenceHeartRateBpm: Double? = null,
        referenceHeartRateAtMs: Long = 0L,
        referenceHeartRateSource: String? = null,
        previousRmssdMs: Double? = null,
        previousAtMs: Long = 0L,
        clearAccepted: Boolean = true
    ) {
        putRejectedHrvLatestFields(
            latest = latest,
            rmssdMs = rmssdMs,
            atMs = atMs,
            sampleAtMs = sampleAtMs,
            source = source,
            reason = reason,
            quality = quality,
            windowMs = windowMs,
            windowStartMs = windowStartMs,
            windowEndMs = windowEndMs ?: sampleAtMs,
            meanHeartRateBpm = meanHeartRateBpm,
            cleanRrCount = cleanRrCount,
            rawRrCount = rawRrCount,
            rejectedRrCount = rejectedRrCount,
            lowConfidenceRrCount = lowConfidenceRrCount,
            referenceHeartRateBpm = referenceHeartRateBpm,
            referenceHeartRateAtMs = referenceHeartRateAtMs,
            referenceHeartRateSource = referenceHeartRateSource,
            previousRmssdMs = previousRmssdMs,
            previousAtMs = previousAtMs,
            clearAccepted = clearAccepted
        )
    }

    private fun updateHrvBaseline(rmssdMs: Double, quality: Double?, exerciseContext: Boolean, movementContext: Boolean): BaselineUpdate {
        val current = prefs.getNullableDouble(KEY_HRV_BASELINE_RMSSD_MS)
        val decision = HealthMetricsMath.hrvBaselineSampleDecision(
            rmssdMs = rmssdMs,
            currentBaselineRmssdMs = current,
            quality = quality,
            exerciseContext = exerciseContext,
            movementContext = movementContext
        )
        val currentSamples = prefs.getInt(KEY_HRV_BASELINE_COUNT, 0)
        if (!decision.accepted) {
            return BaselineUpdate(previous = current, next = current, samples = currentSamples, updated = false, status = decision.reason)
        }

        val next = updateBaseline(
            current = current,
            sample = rmssdMs,
            countKey = KEY_HRV_BASELINE_COUNT,
            alpha = BASELINE_EWMA_ALPHA
        )
        prefs.edit().putDouble(KEY_HRV_BASELINE_RMSSD_MS, next).apply()
        return BaselineUpdate(
            previous = current,
            next = next,
            samples = (currentSamples + 1).coerceAtMost(Int.MAX_VALUE),
            updated = true,
            status = decision.reason
        )
    }

    private fun hrvBaselineRejection(reason: String): BaselineUpdate {
        return BaselineUpdate(
            previous = prefs.getNullableDouble(KEY_HRV_BASELINE_RMSSD_MS),
            next = prefs.getNullableDouble(KEY_HRV_BASELINE_RMSSD_MS),
            samples = prefs.getInt(KEY_HRV_BASELINE_COUNT, 0),
            updated = false,
            status = reason
        )
    }

    private fun hasFreshExerciseContext(latest: JSONObject, nowMs: Long): Boolean {
        return HealthSignalFreshness.hasFreshExerciseContext(
            activityState = latest.optCleanString("activity_state"),
            exerciseType = latest.optCleanString("exercise_type"),
            activityAtMs = latest.optNonNegativeLongOrNull("activity_at_ms")?.takeIf { it > 0L } ?: 0L,
            nowMs = nowMs
        )
    }

    private fun hasFreshMovementContext(latest: JSONObject, nowMs: Long): Boolean {
        val rateAtMs = HealthSignalFreshness.movementRateContextAtMs(
            stepsPerMin = latest.optDoubleOrNull("steps_per_min"),
            stepsPerMinAtMs = latest.optNonNegativeLongOrNull("steps_per_min_at_ms")?.takeIf { it > 0L } ?: 0L,
            distanceMPerMin = latest.optDoubleOrNull("distance_m_per_min"),
            distanceMPerMinAtMs = latest.optNonNegativeLongOrNull("distance_m_per_min_at_ms")
                ?.takeIf { it > 0L }
                ?: 0L,
            caloriesPerMin = latest.optDoubleOrNull("calories_per_min"),
            caloriesPerMinAtMs = latest.optNonNegativeLongOrNull("calories_per_min_at_ms")
                ?.takeIf { it > 0L }
                ?: 0L,
            nowMs = nowMs
        )
        if (rateAtMs > 0L) return true
        val activityAtMs = latest.optNonNegativeLongOrNull("activity_at_ms")?.takeIf { it > 0L } ?: 0L
        if (!HealthSignalFreshness.isMovementContextFresh(activityAtMs, nowMs)) return false
        return HealthSignalFreshness.isNonExerciseMovementActivityState(latest.optCleanString("activity_state"))
    }

    private fun updateBaseline(current: Double?, sample: Double, countKey: String, alpha: Double): Double {
        val count = prefs.getInt(countKey, 0)
        val next = if (current != null && count in 1 until BASELINE_WARMUP_SAMPLES) {
            ((current * count) + sample) / (count + 1)
        } else {
            HealthMetricsMath.updatedEwma(current, sample, alpha)
        }
        prefs.edit().putInt(countKey, (count + 1).coerceAtMost(Int.MAX_VALUE)).apply()
        return next
    }

    private fun pendingDir(): File = File(healthDir(), "pending").apply { mkdirs() }

    private fun uniquePendingFile(fileName: String): File {
        val dir = pendingDir()
        val stem = fileName.removeSuffix(".jsonl")
        var candidate = File(dir, fileName)
        var index = 1
        while (candidate.exists()) {
            candidate = File(dir, "${stem}_$index.jsonl")
            index++
        }
        return candidate
    }

    private fun latestFile(): File = File(statusDir(), "health_latest.json").apply { parentFile?.mkdirs() }

    private fun healthDir(): File = File(context.filesDir, "health").apply { mkdirs() }

    private fun statusDir(): File = File(context.filesDir, "status").apply { mkdirs() }

    private fun stressLatestFile(): File = File(statusDir(), STRESS_LATEST_FILE_NAME).apply { parentFile?.mkdirs() }

    private fun JSONObject.optDoubleOrNull(key: String): Double? {
        if (!has(key) || isNull(key)) return null
        return optDouble(key, Double.NaN).takeIf { it.isFinite() }
    }

    private fun JSONObject.optIntOrNull(key: String): Int? {
        if (!has(key) || isNull(key)) return null
        val value = optDouble(key, Double.NaN).takeIf { it.isFinite() } ?: return null
        val intValue = value.toInt()
        return intValue.takeIf { value == it.toDouble() }
    }

    private fun JSONObject.optBaselineSamples(key: String, baselineKey: String): Int {
        if (has(key) && !isNull(key)) return optInt(key, 0)
        return if (optDoubleOrNull(baselineKey) != null) 1 else 0
    }

    private fun JSONObject.optCleanString(key: String): String? {
        return optString(key, "").trim().ifEmpty { null }
    }

    private fun JSONObject.optStringList(key: String): List<String> {
        val array = optJSONArray(key) ?: return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val item = array.optString(i, "").trim()
                if (item.isNotEmpty()) add(item)
            }
        }
    }

    private fun JSONObject.optNullableBoolean(key: String): Boolean? {
        return if (has(key) && !isNull(key)) optBoolean(key) else null
    }

    private fun android.content.SharedPreferences.getNullableDouble(key: String): Double? {
        return if (contains(key)) java.lang.Double.longBitsToDouble(getLong(key, 0L)) else null
    }

    private fun android.content.SharedPreferences.Editor.putDouble(key: String, value: Double): android.content.SharedPreferences.Editor {
        return putLong(key, java.lang.Double.doubleToRawLongBits(value))
    }

    companion object {
        private const val TAG = "HealthStore"
        private const val SAMSUNG_RAW_SENSOR_PROBE_MAX_VALUES = 16
        private const val SAMSUNG_RAW_SENSOR_PROBE_MAX_SAMPLES = 12
        private const val KEY_ACTIVE_FILE = "active_file"
        private const val KEY_HR_BASELINE_BPM = "hr_baseline_bpm"
        private const val KEY_HR_BASELINE_COUNT = "hr_baseline_count"
        private const val KEY_HRV_BASELINE_RMSSD_MS = "hrv_baseline_rmssd_ms"
        private const val KEY_HRV_BASELINE_COUNT = "hrv_baseline_count"
        private const val KEY_LAST_STRESS_EMIT_MS = "last_stress_emit_ms"
        private const val KEY_LAST_STRESS_EMIT_SCORE = "last_stress_emit_score"
        private const val KEY_LAST_STRESS_EMIT_SIGNATURE = "last_stress_emit_signature"
        private const val KEY_LAST_KNOWN_STRESS_SCORE = "last_known_stress_score"
        private const val KEY_LAST_KNOWN_STRESS_CONFIDENCE = "last_known_stress_confidence"
        private const val KEY_LAST_KNOWN_STRESS_AT_MS = "last_known_stress_at_ms"
        private const val KEY_LAST_HR_SAMPLE_BPM = "last_hr_sample_bpm"
        private const val KEY_LAST_HR_SAMPLE_AT_MS = "last_hr_sample_at_ms"
        private const val KEY_LAST_HR_SAMPLE_SOURCE = "last_hr_sample_source"
        private const val KEY_LAST_HR_REJECTION_DIAGNOSTIC_MS = "last_hr_rejection_diagnostic_ms"
        private const val KEY_LAST_HR_REJECTION_DIAGNOSTIC_SIGNATURE = "last_hr_rejection_diagnostic_signature"
        private const val KEY_LAST_HR_DEFERRED_DIAGNOSTIC_MS = "last_hr_deferred_diagnostic_ms"
        private const val KEY_LAST_HR_DEFERRED_DIAGNOSTIC_SIGNATURE = "last_hr_deferred_diagnostic_signature"
        private const val KEY_LAST_DAILY_METRIC_REJECTION_DIAGNOSTIC_MS =
            "last_daily_metric_rejection_diagnostic_ms"
        private const val KEY_LAST_DAILY_METRIC_REJECTION_DIAGNOSTIC_SIGNATURE =
            "last_daily_metric_rejection_diagnostic_signature"
        private const val KEY_LAST_ACTIVITY_REJECTION_DIAGNOSTIC_MS =
            "last_activity_rejection_diagnostic_ms"
        private const val KEY_LAST_ACTIVITY_REJECTION_DIAGNOSTIC_SIGNATURE =
            "last_activity_rejection_diagnostic_signature"
        private const val KEY_LAST_AVAILABILITY_DIAGNOSTIC_MS = "last_availability_diagnostic_ms"
        private const val KEY_LAST_AVAILABILITY_DIAGNOSTIC_SIGNATURE =
            "last_availability_diagnostic_signature"
        private const val KEY_RECENT_HR_SAMPLES = "recent_hr_samples"
        private const val KEY_RECENT_HRV_RMSSD_SAMPLES = "recent_hrv_rmssd_samples"
        private val AGENT_EVENT_EMIT_LOCK = Any()
        private const val KEY_LAST_DYNAMIC_FACE_EMIT_MS = "last_dynamic_face_emit_ms"
        private const val KEY_LAST_DYNAMIC_FACE_SIGNATURE = "last_dynamic_face_signature"
        private const val KEY_LAST_AGENT_UPDATE_BUNDLE_EMIT_MS = "last_agent_update_bundle_emit_ms"
        private const val KEY_LAST_AGENT_UPDATE_BUNDLE_SIGNATURE = "last_agent_update_bundle_signature"
        private const val KEY_AGENT_UPDATE_BUNDLE_SIGNATURE_EMITS =
            "agent_update_bundle_signature_emits"
        private const val AGENT_UPDATE_BUNDLE_SIGNATURE_EMITS_MAX = 16
        private const val KEY_LAST_AGENT_OVERLAY_AUDIT_EMIT_MS = "last_agent_overlay_audit_emit_ms"
        private const val KEY_LAST_AGENT_OVERLAY_AUDIT_SIGNATURE = "last_agent_overlay_audit_signature"
        private const val KEY_AGENT_OVERLAY_AUDIT_SIGNATURE_EMITS = "agent_overlay_audit_signature_emits"
        private const val KEY_AGENT_OVERLAY_AUDIT_SUPPRESSED_COUNT = "agent_overlay_audit_suppressed_count"
        private const val KEY_AGENT_OVERLAY_AUDIT_SUPPRESSED_SIGNATURES =
            "agent_overlay_audit_suppressed_signatures"
        private const val KEY_AGENT_OVERLAY_AUDIT_SUPPRESSED_SINCE_MS =
            "agent_overlay_audit_suppressed_since_ms"
        private const val AGENT_OVERLAY_AUDIT_SIGNATURE_EMITS_MAX = 16
        private const val AGENT_OVERLAY_AUDIT_SUPPRESSED_SIGNATURES_MAX = 32
        private const val KEY_LAST_COMPLICATION_EMIT_MS = "last_complication_emit_ms"
        private const val KEY_LAST_COMPLICATION_SIGNATURE = "last_complication_signature"
        private const val KEY_LAST_MOTION_SUMMARY_AT_MS = "last_motion_summary_at_ms"
        private const val KEY_MOTION_ACTIVE_STREAK_START_MS = "motion_active_streak_start_ms"
        private const val KEY_MOTION_ACTIVE_SUMMARY_COUNT = "motion_active_summary_count"
        private const val BASELINE_WARMUP_SAMPLES = 8
        private const val BASELINE_EWMA_ALPHA = 0.03
        private const val STRESS_EMIT_INTERVAL_MS = RecorderBatteryLifePolicy.STRESS_EVENT_EMIT_INTERVAL_MS
        private const val STRESS_EMIT_KEEPALIVE_INTERVAL_MS =
            RecorderBatteryLifePolicy.STRESS_EVENT_KEEPALIVE_INTERVAL_MS
        private const val STRESS_EMIT_SCORE_DELTA = 10
        private const val DYNAMIC_FACE_EMIT_INTERVAL_MS = RecorderBatteryLifePolicy.DYNAMIC_FACE_EVENT_EMIT_INTERVAL_MS
        private const val COMPLICATION_EMIT_INTERVAL_MS = RecorderBatteryLifePolicy.COMPLICATION_EVENT_EMIT_INTERVAL_MS
        private const val HEART_RATE_SUMMARY_WINDOW_MS = 5 * 60 * 1000L
        private const val MAX_RECENT_HR_SAMPLES = 80
        private const val MAX_RECENT_HRV_SAMPLES = 32
    }
}
