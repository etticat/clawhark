package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets

internal const val STRESS_LATEST_FILE_NAME = "stress_latest.json"

object ClawHarkStatusReader {
    fun read(filesDir: File, fallbackChunks: Int = countPendingChunks(filesDir)): ClawHarkStatus {
        val statusDir = File(filesDir, "status")
        val bridge = readBridgeJsonOrDefault(statusDir, fallbackChunks)
        val latestHealth = readJsonOrNull(File(statusDir, "health_latest.json"))
        val lastKnownStressSnapshot = readLastKnownStressSnapshot(statusDir)
        val merged = mergeBridgeStatusWithLatestHealth(bridge, latestHealth)
        merged.copyNewestLastKnownStressFieldsFrom(bridge, latestHealth, lastKnownStressSnapshot)
        if (merged.lastKnownStressScoreForMergeOrNull() == null) {
            merged.copyNewestLastKnownStressFieldsFrom(readLastKnownStressFromPendingHealth(filesDir))
        }
        return ClawHarkStatus.fromJson(
            merged.toString(),
            fallbackChunks = fallbackChunks
        )
    }

    fun countPendingChunks(filesDir: File): Int {
        return File(filesDir, "recordings")
            .listFiles()
            ?.count { it.extension == "m4a" || it.extension == "wav" }
            ?: 0
    }

    private fun readJsonOrNull(file: File): JSONObject? {
        if (!file.exists()) return null
        return try {
            JSONObject(file.readText())
        } catch (_: Exception) {
            null
        }
    }

    private fun readBridgeJsonOrDefault(statusDir: File, fallbackChunks: Int): JSONObject {
        val bridgeFile = File(statusDir, "clawhark_status.json")
        val bridge = if (bridgeFile.exists()) {
            readJsonOrNull(bridgeFile)
        } else {
            null
        }
        return bridge ?: JSONObject().apply {
            put("recording", false)
            put("pending_local_chunks", fallbackChunks)
        }
    }
}

internal fun readLastKnownStressSnapshot(statusDir: File): JSONObject? {
    return readJsonOrNullForStress(File(statusDir, STRESS_LATEST_FILE_NAME))
}

private fun readJsonOrNullForStress(file: File): JSONObject? {
    val json = if (file.exists()) {
        try {
            JSONObject(file.readText())
        } catch (_: Exception) {
            null
        }
    } else {
        null
    } ?: return null
    return json.takeIf { it.lastKnownStressScoreForMergeOrNull() != null }
}

private fun readLastKnownStressFromPendingHealth(filesDir: File): JSONObject? {
    val pendingDir = File(filesDir, "health/pending")
    val files = healthPendingFiles(pendingDir.listFiles()?.toList() ?: emptyList())
        .asReversed()
        .take(MAX_STRESS_HISTORY_FILES)
    for (file in files) {
        readLastKnownStressFromHealthFile(file)?.let { return it }
    }
    return null
}

private fun readLastKnownStressFromHealthFile(file: File): JSONObject? {
    val lines = try {
        file.tailText(MAX_STRESS_HISTORY_BYTES).lineSequence().toList()
    } catch (_: Exception) {
        return null
    }
    for (line in lines.asReversed()) {
        val trimmed = line.trim()
        if (trimmed.isEmpty() || !trimmed.contains("stress_")) continue
        val json = try {
            JSONObject(trimmed)
        } catch (_: Exception) {
            continue
        }
        if (json.lastKnownStressScoreForMergeOrNull() != null) return json
    }
    return null
}

private fun File.tailText(maxBytes: Long): String {
    RandomAccessFile(this, "r").use { randomAccessFile ->
        val length = randomAccessFile.length()
        val start = (length - maxBytes).coerceAtLeast(0L)
        val bytes = ByteArray((length - start).toInt())
        randomAccessFile.seek(start)
        randomAccessFile.readFully(bytes)
        return String(bytes, StandardCharsets.UTF_8)
    }
}

internal fun mergeBridgeStatusWithLatestHealth(bridge: JSONObject, latestHealth: JSONObject?): JSONObject {
    val merged = JSONObject(bridge.toString())
    latestHealth ?: return merged
    val preserveBridgeStress = shouldPreserveBridgeLastStress(bridge, latestHealth)
    clearLatestHealthOwnedFields(merged)
    val keys = latestHealth.keys()
    while (keys.hasNext()) {
        val key = keys.next()
        merged.put(key, latestHealth.get(key))
    }
    if (preserveBridgeStress) merged.copyLastKnownStressFieldsFrom(bridge)
    return merged
}

private fun clearLatestHealthOwnedFields(merged: JSONObject) {
    val keys = merged.keys().asSequence().toList()
    for (key in keys) {
        if (isLatestHealthOwnedField(key)) {
            merged.remove(key)
        }
    }
}

private fun isLatestHealthOwnedField(key: String): Boolean {
    return key in LATEST_HEALTH_OWNED_EXACT_FIELDS ||
        LATEST_HEALTH_OWNED_PREFIXES.any { prefix -> key.startsWith(prefix) }
}

private fun shouldPreserveBridgeLastStress(bridge: JSONObject, latestHealth: JSONObject): Boolean {
    if (latestHealth.validStressScoreForMergeOrNull("stress_score") != null) {
        return false
    }
    return bridge.lastKnownStressScoreForMergeOrNull() != null
}

internal fun JSONObject.copyLastKnownStressFieldsFrom(source: JSONObject?) {
    copyLastKnownStressFieldsFrom(source, replaceExisting = false)
}

internal fun JSONObject.copyNewestLastKnownStressFieldsFrom(vararg sources: JSONObject?) {
    val current = lastKnownStressCandidateOrNull()
    val newest = newestStressJsonOrNull(*sources) ?: return
    val newestCandidate = newest.lastKnownStressCandidateOrNull() ?: return
    if (current != null && !newestCandidate.isNewerThan(current)) return
    copyLastKnownStressFieldsFrom(newest, replaceExisting = true)
}

private fun JSONObject.copyLastKnownStressFieldsFrom(source: JSONObject?, replaceExisting: Boolean) {
    source ?: return
    if (!replaceExisting && validStressScoreForMergeOrNull("stress_score") != null) return
    val snapshot = JSONObject(source.toString())
    val sourceScore = snapshot.lastKnownStressScoreForMergeOrNull() ?: return
    if (replaceExisting) removeStressFieldsForMerge()
    val keys = snapshot.keys()
    while (keys.hasNext()) {
        val key = keys.next()
        if (key.startsWith("stress_")) {
            put(key, snapshot.get(key))
        }
    }
    put("stress_available", true)
    put("stress_score", sourceScore)
    put("stress_retained_last_known", true)
    put("stress_displayable", false)
    val displayState = optCleanStringForStressMerge("stress_display_state")
    if (displayState.isNullOrBlank() || displayState == "unavailable" || displayState == "displayable") {
        put("stress_display_state", "retained_last_known")
    }
    val sourceAtMs = snapshot.stressTimestampForMergeOrNull()
    sourceAtMs?.let { put("stress_at_ms", it) }
}

internal fun JSONObject.copyLastKnownStressFieldsFrom(source: HealthMetricsLatest?) {
    source ?: return
    if (validStressScoreForMergeOrNull("stress_score") != null) return
    val score = StressDisplayPolicy.validStressScoreOrNull(source.stressScore) ?: return
    val atMs = source.stressAtMs.takeIf { it > 0L } ?: return
    val confidence = source.stressConfidence.takeIf { it.isFinite() && it in 0.0..1.0 } ?: 0.0

    put("stress_available", true)
    put("stress_score", score)
    put("stress_confidence", confidence)
    put("stress_confidence_tier", StressDisplayPolicy.confidenceTier(score, confidence))
    put("stress_displayable", false)
    put(
        "stress_display_state",
        source.stressDisplayState.takeIf { it.isNotBlank() && it != "unavailable" } ?: "retained_last_known"
    )
    StressDisplayPolicy.staleAfterMs(atMs)?.let { put("stress_stale_after_ms", it) }
        ?: remove("stress_stale_after_ms")
    put("stress_level", StressDisplayPolicy.stressLevel(score, confidence))
    put("stress_short_text", StressDisplayPolicy.latestStressShortText(score, confidence))
    put("stress_label", StressDisplayPolicy.stressLabel(score, confidence))
    put("stress_at_ms", atMs)
    if (source.stressCalculatedAtMs > 0L) put("stress_calculated_at_ms", source.stressCalculatedAtMs)
    source.stressPrimaryDriver.takeIf { it.isNotBlank() }?.let { put("stress_primary_driver", it) }
    source.stressInsightTitle?.takeIf { it.isNotBlank() }?.let { put("stress_insight_title", it) }
        ?: remove("stress_insight_title")
    source.stressInsightHeadline?.takeIf { it.isNotBlank() }?.let { put("stress_insight_headline", it) }
        ?: remove("stress_insight_headline")
    source.stressInsightMessage?.takeIf { it.isNotBlank() }?.let { put("stress_insight_message", it) }
        ?: remove("stress_insight_message")
    put("stress_drivers", JSONArray(source.stressDrivers))
    put("stress_display_blockers", JSONArray(source.stressDisplayBlockers))
    source.stressModelVersion?.takeIf { it.isNotBlank() }?.let { put("stress_model_version", it) }
        ?: remove("stress_model_version")
    putOptionalStressDouble("stress_heart_rate_score", source.stressHeartRateScore, 0.0..100.0)
    putOptionalStressDouble("stress_hrv_score", source.stressHrvScore, 0.0..100.0)
    putOptionalStressDouble("stress_eda_score", source.stressEdaScore, 0.0..100.0)
    putOptionalStressDouble("stress_heart_rate_weight", source.stressHeartRateWeight, 0.0..1.0)
    putOptionalStressDouble("stress_hrv_weight", source.stressHrvWeight, 0.0..1.0)
    putOptionalStressDouble("stress_eda_weight", source.stressEdaWeight, 0.0..1.0)
    putOptionalStressDouble("stress_heart_rate_baseline_maturity", source.stressHeartRateBaselineMaturity, 0.0..1.0)
    putOptionalStressDouble("stress_hrv_baseline_maturity", source.stressHrvBaselineMaturity, 0.0..1.0)
    putOptionalStressDouble("stress_hrv_quality_weight", source.stressHrvQualityWeight, 0.0..1.0)
    putOptionalStressDouble("stress_hrv_diagnostic_adjustment", source.stressHrvDiagnosticAdjustment, -10.0..10.0)
    source.stressSignalAlignment?.takeIf { stressSignalAlignmentOrNull(it) != null }
        ?.let { put("stress_signal_alignment", it) }
        ?: remove("stress_signal_alignment")
    source.stressSignalConfidenceAdjustment?.takeIf { it.isFinite() && it in -0.25..0.25 }
        ?.let { put("stress_signal_confidence_adjustment", it) }
        ?: remove("stress_signal_confidence_adjustment")
    source.stressSignalSkewMs?.takeIf { it in 0L..10 * 60 * 1000L }
        ?.let { put("stress_signal_skew_ms", it) }
        ?: remove("stress_signal_skew_ms")
    if (source.stressScoreBlendedWithPrior) {
        put("stress_score_blended_with_prior", true)
    } else {
        remove("stress_score_blended_with_prior")
    }
    source.stressPriorScore?.let { put("stress_prior_score", it) } ?: remove("stress_prior_score")
    putOptionalStressDouble("stress_prior_weight", source.stressPriorWeight, 0.0..1.0)
    source.stressPriorAgeMs.takeIf { it >= 0L }?.let { put("stress_prior_age_ms", it) }
        ?: remove("stress_prior_age_ms")
    source.stressPriorAgeMin?.takeIf { it >= 0 }?.let { put("stress_prior_age_min", it) }
        ?: remove("stress_prior_age_min")
    source.stressPriorSource?.takeIf { it.isNotBlank() }?.let { put("stress_prior_source", it) }
        ?: remove("stress_prior_source")
    putOptionalStressDouble(
        "stress_prior_original_confidence",
        source.stressPriorOriginalConfidence,
        0.0..1.0
    )
    put("stress_prior_requires_fresh_physiology", source.stressPriorRequiresFreshPhysiology)
    put("stress_prior_contributes_to_physiology", source.stressPriorContributesToPhysiology)
    put("stress_hr_only_fallback", source.stressHrOnlyFallback)
    put("stress_hrv_only_fallback", source.stressHrvOnlyFallback)
    put("stress_retained_last_known", true)
}

private fun JSONObject.putOptionalStressDouble(key: String, value: Double?, range: ClosedFloatingPointRange<Double>) {
    value?.takeIf { it.isFinite() && it in range }?.let { put(key, it) } ?: remove(key)
}

internal fun JSONObject.validStressScoreForMergeOrNull(key: String): Int? {
    if (!has(key) || isNull(key)) return null
    val value = optDouble(key, Double.NaN).takeIf { it.isFinite() } ?: return null
    val intValue = value.toInt()
    return intValue
        .takeIf { value == it.toDouble() }
        ?.let(StressDisplayPolicy::validStressScoreOrNull)
}

internal fun JSONObject.lastKnownStressScoreForMergeOrNull(): Int? {
    return validStressScoreForMergeOrNull("stress_score")
        ?: if (!has("stress_score") || isNull("stress_score")) {
            StressDisplayPolicy.stressScoreFromDisplayTextOrNull(optCleanStringForStressMerge("stress_short_text"))
                ?: StressDisplayPolicy.stressScoreFromDisplayTextOrNull(optCleanStringForStressMerge("stress_label"))
        } else {
            null
        }
}

private data class LastKnownStressCandidate(
    val source: JSONObject,
    val score: Int,
    val atMs: Long
) {
    fun isNewerThan(other: LastKnownStressCandidate): Boolean {
        if (atMs != other.atMs) return atMs > other.atMs
        return score != other.score && source.length() > other.source.length()
    }
}

private fun newestStressJsonOrNull(vararg sources: JSONObject?): JSONObject? {
    return sources
        .mapNotNull { it?.lastKnownStressCandidateOrNull() }
        .maxWithOrNull(compareBy<LastKnownStressCandidate> { it.atMs }.thenBy { it.source.length() })
        ?.source
}

private fun JSONObject.lastKnownStressCandidateOrNull(): LastKnownStressCandidate? {
    val score = lastKnownStressScoreForMergeOrNull() ?: return null
    return LastKnownStressCandidate(
        source = this,
        score = score,
        atMs = stressTimestampForMergeOrNull() ?: 0L
    )
}

private fun JSONObject.removeStressFieldsForMerge() {
    val keys = keys().asSequence().toList()
    for (key in keys) {
        if (key.startsWith("stress_")) remove(key)
    }
}

private const val MAX_STRESS_HISTORY_FILES = 4
private const val MAX_STRESS_HISTORY_BYTES = 128 * 1024L

private fun JSONObject.optCleanStringForStressMerge(key: String): String? {
    return optString(key, "").trim().ifEmpty { null }
}

private fun JSONObject.positiveLongForMergeOrNull(key: String): Long? {
    if (!has(key) || isNull(key)) return null
    val value = optDouble(key, Double.NaN).takeIf { it.isFinite() && it >= 0.0 } ?: return null
    val longValue = value.toLong()
    return longValue.takeIf { value == it.toDouble() && it > 0L }
}

private fun JSONObject.stressTimestampForMergeOrNull(): Long? {
    return positiveLongForMergeOrNull("stress_at_ms")
        ?: positiveLongForMergeOrNull("stress_calculated_at_ms")
        ?: positiveLongForMergeOrNull("timestamp_ms")
        ?: positiveLongForMergeOrNull("updated_at_ms")
}

private val LATEST_HEALTH_OWNED_PREFIXES = listOf(
    "heart_rate_",
    "passive_heart_rate_",
    "hrv_",
    "stress_",
    "steps_",
    "calories_",
    "distance_",
    "movement_",
    "activity_",
    "exercise_",
    "daily_metrics_",
    "daily_metric_rejected_",
    "passive_activity_",
    "user_activity_rejected_",
    "health_services_",
    "health_capabilities_",
    "android_sensor_",
    "raw_heart_",
    "eda_",
    "samsung_health_"
)

private val LATEST_HEALTH_OWNED_EXACT_FIELDS = setOf(
    "health_status",
    "status",
    "daily_steps_supported",
    "daily_calories_supported",
    "daily_distance_supported",
    "samsung_heart_rate_ibi_supported",
    "samsung_heart_rate_tracker_started",
    "samsung_heart_rate_continuous_at_ms",
    "samsung_heart_rate_continuous_raw_timestamp",
    "samsung_heart_rate_continuous_timestamp_mode",
    "samsung_heart_rate_continuous_samples_seen",
    "samsung_heart_rate_continuous_ibi_samples_seen",
    "samsung_heart_rate_continuous_heart_rate_bpm",
    "samsung_heart_rate_continuous_heart_rate_status",
    "samsung_heart_rate_continuous_heart_rate_status_label",
    "samsung_heart_rate_continuous_capture_reason",
    "samsung_heart_rate_continuous_ibi_ms",
    "samsung_heart_rate_continuous_ibi_status",
    "samsung_heart_rate_continuous_ibi_count",
    "samsung_heart_rate_continuous_ibi_status_count",
    "samsung_heart_rate_continuous_clean_ibi_count",
    "samsung_heart_rate_continuous_low_confidence_ibi_count",
    "samsung_heart_rate_continuous_non_positive_ibi_count",
    "samsung_heart_rate_continuous_ibi_status_mismatch",
    "samsung_ppg_continuous_supported",
    "samsung_eda_continuous_supported",
    "samsung_eda_tracker_started",
    "samsung_mf_bia_on_demand_supported"
)
