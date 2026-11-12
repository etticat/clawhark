package ai.etti.clawhark

import org.json.JSONObject

object HealthStressEvent {
    const val NO_SCORE_KEY = Int.MIN_VALUE

    fun scoreKey(score: Int?): Int = score ?: NO_SCORE_KEY

    fun shouldEmit(
        nowMs: Long,
        lastAtMs: Long,
        currentScore: Int?,
        lastScoreKey: Int,
        currentSignature: String? = null,
        lastSignature: String? = null,
        force: Boolean,
        intervalMs: Long,
        scoreDelta: Int,
        keepaliveIntervalMs: Long = intervalMs
    ): Boolean {
        if (force) return true
        if (lastAtMs <= 0L) return true
        if (nowMs < lastAtMs) return false
        val elapsedMs = nowMs - lastAtMs
        if (elapsedMs < intervalMs) return false
        val currentScoreKey = scoreKey(currentScore)
        val scoreChanged = currentScoreKey != lastScoreKey
        if (scoreChanged) {
            if (currentScoreKey == NO_SCORE_KEY || lastScoreKey == NO_SCORE_KEY) return true
            if (kotlin.math.abs(currentScoreKey - lastScoreKey) >= scoreDelta) return true
        }
        if (currentSignature != null && currentSignature != lastSignature) return true
        return elapsedMs >= keepaliveIntervalMs
    }

    fun signature(latest: HealthMetricsLatest, nowMs: Long): String {
        val drivers = HealthSignalFreshness.stressDrivers(latest, nowMs)
        val displayDecision = StressDisplayPolicy.displayDecision(latest, nowMs)
        val blockerSignature = displayDecision.displayBlockers
            .take(MAX_SIGNATURE_BLOCKERS)
            .joinToString(",")
        val driverSignature = drivers.take(MAX_SIGNATURE_DRIVERS).joinToString(",")
        val signal = HealthSignalFreshness.stressSignal(latest, nowMs)
            .signatureTokens()
            .joinToString(",")
        return listOfNotNull(
            scoreSignature(displayDecision),
            displayDecision.displayState,
            displayDecision.confidenceTier,
            if (displayDecision.displayable) "displayable" else "hidden",
            blockerSignature,
            driverSignature,
            signal,
            stressInsightSignature(latest, nowMs)
        ).joinToString("|")
    }

    fun toJson(latest: JSONObject, nowMs: Long): JSONObject {
        val latestHealth = HealthMetricsLatest.fromJson(latest, preserveInvalidCurrentVitals = true)
        val displayDecision = StressDisplayPolicy.displayDecision(latestHealth, nowMs)
        val score = displayDecision.score
        val invalidStressScore = hasInvalidStressScore(latestHealth)
        val sourceStressShortText = latest.rawStressStringOrNull("stress_short_text")
        val sourceStressLabel = latest.rawStressStringOrNull("stress_label")

        return JSONObject().apply {
            put("type", "stress")
            put("timestamp_ms", nowMs)
            put("stress_signature", signature(latestHealth, nowMs))
            HealthEvidenceEventFields.putInto(this, latestHealth, nowMs)
            HealthEvidenceCompaction.compactDerivedHealthPayload(
                event = this,
                markerPrefix = HealthEvidenceCompaction.STRESS_MARKER_PREFIX
            )
            putSamsungHeartRateContinuousEvidence(latest, this)
            put("stress_available", displayDecision.available)
            score?.let { put("stress_score", it) }
            if (!invalidStressScore) {
                put(
                    "stress_level",
                    score?.let { StressDisplayPolicy.stressLevel(it, latestHealth.stressConfidence) }
                        ?: latestHealth.stressLevel
                )
                put("stress_confidence", latestHealth.stressConfidence)
                put(
                    "stress_short_text",
                    score?.let { StressDisplayPolicy.latestStressShortText(it, latestHealth.stressConfidence) }
                        ?: sourceStressShortText
                        ?: latestHealth.stressShortText
                )
                put(
                    "stress_label",
                    score?.let { StressDisplayPolicy.stressLabel(it, latestHealth.stressConfidence) }
                        ?: sourceStressLabel
                        ?: latestHealth.stressLabel
                )
                put("stress_at_ms", latestHealth.stressAtMs)
            }
        }
    }

    private const val MAX_SIGNATURE_DRIVERS = 6
    private const val MAX_SIGNATURE_BLOCKERS = 6
    private const val MAX_SIGNATURE_SIGNALS = 8
    private val SAMSUNG_HEART_RATE_CONTINUOUS_EVIDENCE_FIELDS = listOf(
        "samsung_heart_rate_continuous_at_ms",
        "samsung_heart_rate_continuous_raw_timestamp",
        "samsung_heart_rate_continuous_timestamp_mode",
        "samsung_heart_rate_continuous_samples_seen",
        "samsung_heart_rate_continuous_ibi_samples_seen",
        "samsung_heart_rate_continuous_heart_rate_bpm",
        "samsung_heart_rate_continuous_heart_rate_status",
        "samsung_heart_rate_continuous_heart_rate_status_label",
        "samsung_heart_rate_continuous_ibi_count",
        "samsung_heart_rate_continuous_ibi_status_count",
        "samsung_heart_rate_continuous_clean_ibi_count",
        "samsung_heart_rate_continuous_low_confidence_ibi_count",
        "samsung_heart_rate_continuous_non_positive_ibi_count",
        "samsung_heart_rate_continuous_ibi_status_mismatch"
    )

    private fun putSamsungHeartRateContinuousEvidence(source: JSONObject, target: JSONObject) {
        SAMSUNG_HEART_RATE_CONTINUOUS_EVIDENCE_FIELDS.forEach { key ->
            if (source.has(key) && !source.isNull(key)) {
                target.put(key, source.get(key))
            }
        }
    }

    private fun JSONObject.rawStressStringOrNull(key: String): String? {
        return optString(key, "").trim().takeIf { it.isNotEmpty() }
    }

    private fun scoreSignature(displayDecision: StressDisplayPolicy.DisplayDecision): String {
        val score = displayDecision.score?.takeIf { displayDecision.available } ?: return "no_score"
        return when {
            score >= 75 -> "score_high"
            score >= 55 -> "score_elevated"
            score >= 35 -> "score_steady"
            else -> "score_low"
        }
    }

    private fun List<String>.signatureTokens(): List<String> {
        val protected = filter(::isProtectedDiagnosticSignal).distinct()
        if (protected.size <= MAX_SIGNATURE_SIGNALS) return protected

        return protected.take(MAX_SIGNATURE_SIGNALS)
    }

    private fun isProtectedDiagnosticSignal(token: String): Boolean {
        return when (token.substringBefore('=')) {
            "hr_invalid_value",
            "hr_source_missing",
            "hr_sample_rejected",
            "hr_timestamp",
            "hr_rejected",
            "hr_rejected_bpm",
            "hr_rejected_source",
            "hr_rejected_accuracy",
            "hr_unavailable_reason",
            "hr_availability_source",
            "hrv_invalid_value",
            "hrv_source_missing",
            "hrv_sample_rejected",
            "hrv_timestamp",
            "hrv_q_rejected",
            "hrv_rejected",
            "hrv_rejected_source",
            "hrv_rejected_ref_hr",
            "hrv_rejected_ref_source",
            "rmssd_rejected",
            "hrv_rejected_q",
            "hrv_rejected_rr",
            "hrv_rejected_low_conf_rr",
            "hrv_waiting_reason",
            "hrv_unavailable_reason",
            "hrv_availability_source",
            "eda_status",
            "eda_source",
            "eda_invalid_value",
            "eda_sample_rejected",
            "eda_waiting_reason",
            "eda_unavailable_reason",
            "eda_availability_source",
            "stress_invalid_score" -> true
            else -> false
        }
    }

    private fun stressInsightSignature(latest: HealthMetricsLatest, nowMs: Long): String? {
        if (!HealthSignalFreshness.isStressFresh(latest.stressAtMs, nowMs)) return null
        val primaryDriver = latest.stressPrimaryDriver
            .takeUnless { it == StressInsightSummary.DRIVER_UNKNOWN }
            ?.let(::stressEvidenceTokenOrNull)
        val parts = listOfNotNull(
            primaryDriver,
            latest.stressInsightTitle.signatureTextOrNull(MAX_SIGNATURE_INSIGHT_TITLE_CHARS),
            latest.stressInsightHeadline.signatureTextOrNull(MAX_SIGNATURE_INSIGHT_TITLE_CHARS),
            latest.stressInsightMessage.signatureTextOrNull(MAX_SIGNATURE_INSIGHT_MESSAGE_CHARS)
        )
        return parts
            .takeIf { it.isNotEmpty() }
            ?.joinToString("~", prefix = "insight=")
    }

    private fun String?.signatureTextOrNull(maxChars: Int): String? {
        return this
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.take(maxChars)
            ?.replace('|', '/')
            ?.replace('~', '/')
    }

    private const val MAX_SIGNATURE_INSIGHT_TITLE_CHARS = 48
    private const val MAX_SIGNATURE_INSIGHT_MESSAGE_CHARS = 96
}
