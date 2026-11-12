package ai.etti.clawhark

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

enum class HrvSuppressionReason {
    AbsoluteLow,
    MatureBaselineDrop,
    RecentDrop
}

enum class HeartRateInsightLevel {
    Exercise,
    Movement,
    RecentRise,
    Attention,
    High,
    Critical
}

data class HrvInsight(
    val reason: HrvSuppressionReason,
    val shortText: String,
    val title: String,
    val detailText: String,
    val rangeValue: Float,
    val mode: String = "hrv_suppressed",
    val evidence: List<String> = emptyList()
)

data class HeartRateInsight(
    val mode: String,
    val level: HeartRateInsightLevel,
    val shortText: String,
    val title: String,
    val detailText: String,
    val rangeValue: Float,
    val warning: Boolean,
    val evidence: List<String>
) {
    val contextFirst: Boolean
        get() = level == HeartRateInsightLevel.Exercise || level == HeartRateInsightLevel.Movement

    val urgent: Boolean
        get() = level == HeartRateInsightLevel.High || level == HeartRateInsightLevel.Critical
}

object HealthInsightPolicy {
    const val HR_ATTENTION_BPM = 100.0
    const val HR_HIGH_BPM = 110.0
    const val HR_CRITICAL_BPM = 120.0
    const val HR_MOVEMENT_CRITICAL_BPM = 145.0
    const val HR_RECENT_RISE_ATTENTION_BPM = 24.0
    const val HR_RECENT_RISE_MIN_BPM = 92.0
    const val MIN_HEART_RATE_BASELINE_SAMPLES = 8
    const val ABSOLUTE_LOW_RMSSD_MS = 18.0
    const val HRV_SUPPRESSED_RATIO = 0.60
    const val HRV_SUPPRESSED_ROLLING_RATIO = 0.70
    const val MIN_HRV_QUALITY = 0.55
    const val MIN_HRV_BASELINE_SAMPLES = 8
    const val MIN_HRV_RECENT_DROP_INSIGHT_PCT = 35.0
    private const val MIN_HRV_SUPPRESSED_ROLLING_SAMPLES = 2

    fun heartRateInsight(status: ClawHarkStatus, nowMs: Long): HeartRateInsight? {
        val exerciseLabel = freshExerciseLabel(status, nowMs)
        val hr = freshAcceptedHeartRateBpmOrNull(
            heartRateAvailable = status.heartRateAvailable,
            heartRateBpm = status.heartRateBpm,
            heartRateAtMs = status.heartRateAtMs,
            nowMs = nowMs,
            heartRateSource = status.heartRateSource,
            heartRateSampleQuality = status.heartRateSampleQuality
        )
        if (hr == null && exerciseLabel != null) {
            return waitingExerciseHeartRateInsight(exerciseLabel, status, nowMs)
        }
        hr ?: return null
        val displayBpm = heartRateDisplayBpm(hr)

        if (exerciseLabel != null) {
            if (exerciseLabel.mode == CyclingHeartRateZonePolicy.MODE) {
                val cycling = CyclingHeartRateZonePolicy.presentation(status, nowMs)
                if (cycling != null) {
                    return HeartRateInsight(
                        mode = exerciseLabel.mode,
                        level = HeartRateInsightLevel.Exercise,
                        shortText = cycling.shortText,
                        title = cycling.title,
                        detailText = cycling.detailText,
                        rangeValue = cycling.rangeValue,
                        warning = cycling.warning,
                        evidence = cycling.evidence
                    )
                }
            }
            return heartRateInsight(
                status = status,
                nowMs = nowMs,
                hr = hr,
                mode = exerciseLabel.mode,
                level = HeartRateInsightLevel.Exercise,
                title = "${exerciseLabel.title} HR",
                shortText = "HR $displayBpm",
                contextLabel = exerciseLabel.evidence,
                warning = false
            )
        }

        val movementDecision = MovementModePolicy.classify(status, nowMs)
        val movementContext = movementDecision.suppressesMentalStress
        if (movementContext && displayBpm >= HR_ATTENTION_BPM && displayBpm < HR_MOVEMENT_CRITICAL_BPM) {
            val movementLabel = MovementModePolicy.displayLabel(movementDecision)
            return heartRateInsight(
                status = status,
                nowMs = nowMs,
                hr = hr,
                mode = "movement_hr",
                level = HeartRateInsightLevel.Movement,
                title = "$movementLabel HR",
                shortText = "HR $displayBpm",
                contextLabel = movementLabel,
                warning = false
            )
        }

        if (
            displayBpm < HR_ATTENTION_BPM &&
            displayBpm >= HR_RECENT_RISE_MIN_BPM &&
            status.hasRecentHeartRateRiseInsight(nowMs) &&
            !movementContext
        ) {
            return heartRateInsight(
                status = status,
                nowMs = nowMs,
                hr = hr,
                mode = "heart_rate_rising",
                level = HeartRateInsightLevel.RecentRise,
                title = "HR rising",
                shortText = "HR $displayBpm",
                contextLabel = null,
                warning = true
            )
        }

        val level = when {
            displayBpm >= HR_CRITICAL_BPM -> HeartRateInsightLevel.Critical
            displayBpm >= HR_HIGH_BPM -> HeartRateInsightLevel.High
            displayBpm >= HR_ATTENTION_BPM -> HeartRateInsightLevel.Attention
            else -> return null
        }

        return heartRateInsight(
            status = status,
            nowMs = nowMs,
            hr = hr,
            mode = when (level) {
                HeartRateInsightLevel.Critical -> "heart_rate_critical"
                HeartRateInsightLevel.High -> "heart_rate_high"
                HeartRateInsightLevel.Attention -> "heart_rate_attention"
                HeartRateInsightLevel.Exercise,
                HeartRateInsightLevel.Movement,
                HeartRateInsightLevel.RecentRise -> error("context levels are handled above")
            },
            level = level,
            title = when (level) {
                HeartRateInsightLevel.Critical -> "HR very high"
                HeartRateInsightLevel.High -> "HR high"
                HeartRateInsightLevel.Attention -> "HR up"
                HeartRateInsightLevel.Exercise,
                HeartRateInsightLevel.Movement,
                HeartRateInsightLevel.RecentRise -> error("context levels are handled above")
            },
            shortText = if (level.urgent) "HR $displayBpm!" else "HR $displayBpm",
            contextLabel = null,
            warning = true
        )
    }

    fun hrvSuppressionReason(
        rmssdMs: Double?,
        quality: Double?,
        baselineRmssdMs: Double?,
        baselineSamples: Int
    ): HrvSuppressionReason? {
        val hrv = acceptedHrvRmssdMsOrNull(rmssdMs) ?: return null
        if (!HealthMetricsMath.isHrvSampleQualityDisplayable(quality)) return null
        if (hrv < ABSOLUTE_LOW_RMSSD_MS) return HrvSuppressionReason.AbsoluteLow
        val baseline = acceptedHrvRmssdMsOrNull(baselineRmssdMs)
        return if (
            baseline != null &&
            baselineSamples >= MIN_HRV_BASELINE_SAMPLES &&
            hrv <= baseline * HRV_SUPPRESSED_RATIO
        ) {
            HrvSuppressionReason.MatureBaselineDrop
        } else {
            null
        }
    }

    fun hrvSuppressionReason(status: ClawHarkStatus, nowMs: Long): HrvSuppressionReason? {
        val rmssd = freshAcceptedHrvRmssd(status, nowMs) ?: return null
        return hrvSuppressionReasonForStatus(status, rmssd, nowMs)
    }

    fun hasFreshExerciseContext(status: ClawHarkStatus, nowMs: Long): Boolean {
        return freshExerciseLabel(status, nowMs) != null
    }

    fun hrvInsight(status: ClawHarkStatus, nowMs: Long): HrvInsight? {
        val rmssd = freshAcceptedHrvRmssd(status, nowMs) ?: return null
        val reason = hrvSuppressionReasonForStatus(status, rmssd, nowMs) ?: return null

        val baseline = acceptedHrvRmssdMsOrNull(status.hrvBaselineRmssdMs)
        val quality = hrvQualityDiagnosticOrNull(status.hrvQuality)
        val recentDropPct = status.freshHrvRecentDropPct(nowMs)
            ?.takeIf { reason == HrvSuppressionReason.RecentDrop || baseline == null }
        val hrvEvidence = recentDropPct
            ?.let { "HRV ${rmssd.toInt()} (-${it.roundToInt()}% vs 5m)" }
            ?: "HRV ${rmssd.toInt()}"
        val evidence = mutableListOf(hrvEvidence)
        val detail = buildString {
            append(hrvEvidence)
            baseline?.let { base ->
                val pct = ((rmssd - base) / base * 100.0).toInt()
                val baselineEvidence = "${if (pct >= 0) "+" else ""}$pct% base"
                evidence += baselineEvidence
                append(" · ").append(baselineEvidence)
            }
            quality?.let {
                val qualityEvidence = "q ${(it.coerceIn(0.0, 1.0) * 100.0).toInt()}%"
                evidence += qualityEvidence
                append(" · ").append(qualityEvidence)
            }
            hrvSdnnMsDiagnosticOrNull(status.hrvSdnnMs)?.let {
                val sdnnEvidence = "SDNN ${it.toInt()}"
                evidence += sdnnEvidence
                append(" · ").append(sdnnEvidence)
            }
            hrvPnn50PctDiagnosticOrNull(status.hrvPnn50Pct)?.let {
                val pnn50Evidence = "pNN50 ${String.format(Locale.US, "%.0f", it)}%"
                evidence += pnn50Evidence
                append(" · ").append(pnn50Evidence)
            }
            HealthMetricsMath.acceptedRollingHrvAvg5mMsOrNull(status.hrvAvg5mMs, status.hrvSamples5m)?.let {
                val avgEvidence = "5m ${it.toInt()}"
                evidence += avgEvidence
                append(" · ").append(avgEvidence)
            }
            HealthMetricsMath.acceptedRollingHrvTrendMsPerMinOrNull(status.hrvTrendMsPerMin, status.hrvSamples5m)
                ?.takeIf { abs(it) >= 1.0 }
                ?.let { trend ->
                val trendEvidence = "${if (trend >= 0) "+" else ""}${trend.toInt()}/min"
                evidence += trendEvidence
                append(" · ").append(trendEvidence)
            }
            hrvWindowMsDiagnosticOrNull(status.hrvWindowMs)?.let {
                val windowEvidence = "${(it / 1000.0).toInt()}s RR"
                evidence += windowEvidence
                append(" · ").append(windowEvidence)
            }
        }

        return HrvInsight(
            reason = reason,
            shortText = "HRV ${rmssd.toInt()}!",
            title = when (reason) {
                HrvSuppressionReason.AbsoluteLow -> "HRV very low"
                HrvSuppressionReason.MatureBaselineDrop -> "Recovery low"
                HrvSuppressionReason.RecentDrop -> "HRV dropped"
            },
            detailText = detail,
            rangeValue = hrvSeverity(rmssd, baseline, recentDropPct),
            mode = when (reason) {
                HrvSuppressionReason.RecentDrop -> "hrv_recent_drop"
                HrvSuppressionReason.AbsoluteLow,
                HrvSuppressionReason.MatureBaselineDrop -> "hrv_suppressed"
            },
            evidence = evidence
        )
    }

    private fun freshAcceptedHrvRmssd(status: ClawHarkStatus, nowMs: Long): Double? {
        return freshDisplayHrvRmssdOrNull(
            hrvAvailable = status.hrvAvailable,
            hrvRmssdMs = status.hrvRmssdMs,
            hrvAtMs = status.hrvAtMs,
            hrvQuality = status.hrvQuality,
            nowMs = nowMs,
            hrvSampleQuality = status.hrvSampleQuality,
            hrvSource = status.hrvSource
        )
    }

    private fun hrvSuppressionReasonForStatus(
        status: ClawHarkStatus,
        rmssdMs: Double,
        nowMs: Long
    ): HrvSuppressionReason? {
        val reason = hrvSuppressionReason(
            rmssdMs = rmssdMs,
            quality = status.hrvQuality,
            baselineRmssdMs = status.hrvBaselineRmssdMs,
            baselineSamples = status.hrvBaselineSamples
        )
        when (reason) {
            HrvSuppressionReason.AbsoluteLow -> return reason
            HrvSuppressionReason.MatureBaselineDrop ->
                if (status.hasSustainedMatureHrvBaselineDrop()) return reason
            HrvSuppressionReason.RecentDrop -> error("Recent HRV drop is derived from rolling status")
            null -> Unit
        }
        return HrvSuppressionReason.RecentDrop.takeIf { status.hasRecentHrvDropInsight(nowMs) }
    }

    private fun ClawHarkStatus.hasSustainedMatureHrvBaselineDrop(): Boolean {
        if (hrvBaselineSamples < MIN_HRV_BASELINE_SAMPLES) return false
        val baseline = acceptedHrvRmssdMsOrNull(hrvBaselineRmssdMs)?.takeIf { it > 0.0 } ?: return false
        val threshold = baseline * HRV_SUPPRESSED_ROLLING_RATIO
        val oneMinute = HealthMetricsMath.acceptedRollingHrvAvg1mMsOrNull(hrvAvg1mMs, hrvSamples1m)
        val fiveMinute = HealthMetricsMath.acceptedRollingHrvAvg5mMsOrNull(hrvAvg5mMs, hrvSamples5m)
        return (hrvSamples1m >= MIN_HRV_SUPPRESSED_ROLLING_SAMPLES && oneMinute != null && oneMinute <= threshold) ||
            (hrvSamples5m >= MIN_HRV_SUPPRESSED_ROLLING_SAMPLES && fiveMinute != null && fiveMinute <= threshold)
    }

    private fun ClawHarkStatus.hasRecentHrvDropInsight(nowMs: Long): Boolean {
        if (!HealthMetricsMath.isHrvSampleQualityDisplayable(hrvQuality)) return false
        if (HealthSignalFreshness.hasFreshExerciseContext(this, nowMs)) return false
        if (HealthSignalFreshness.hasFreshMovementContext(this, nowMs)) return false
        if (hrvBaselineSamples >= MIN_HRV_BASELINE_SAMPLES && acceptedHrvRmssdMsOrNull(hrvBaselineRmssdMs) != null) {
            return false
        }
        return freshHrvRecentDropPct(nowMs)
            ?.takeIf { it.isFinite() }
            ?.let { it >= MIN_HRV_RECENT_DROP_INSIGHT_PCT } == true
    }

    private fun hrvSeverity(rmssdMs: Double, baselineRmssdMs: Double?, recentDropPct: Double?): Float {
        val absoluteSeverity = 70.0 + ((ABSOLUTE_LOW_RMSSD_MS - rmssdMs) / ABSOLUTE_LOW_RMSSD_MS * 30.0)
        val baselineSeverity = baselineRmssdMs?.let { baseline ->
            val ratio = (rmssdMs / baseline.coerceAtLeast(1.0)).coerceIn(0.0, HRV_SUPPRESSED_RATIO)
            70.0 + ((HRV_SUPPRESSED_RATIO - ratio) / HRV_SUPPRESSED_RATIO * 30.0)
        }
        val recentDropSeverity = recentDropPct?.let { drop ->
            62.0 + ((drop - MIN_HRV_RECENT_DROP_INSIGHT_PCT) / 35.0 * 26.0)
        }
        return maxOf(absoluteSeverity, baselineSeverity ?: 0.0, recentDropSeverity ?: 0.0)
            .coerceIn(62.0, 100.0)
            .toFloat()
    }

    private fun heartRateInsight(
        status: ClawHarkStatus,
        nowMs: Long,
        hr: Double,
        mode: String,
        level: HeartRateInsightLevel,
        title: String,
        shortText: String,
        contextLabel: String?,
        warning: Boolean
    ): HeartRateInsight {
        val evidence = heartRateEvidence(status, hr, contextLabel, nowMs)
        return HeartRateInsight(
            mode = mode,
            level = level,
            shortText = shortText,
            title = title,
            detailText = evidence.joinToString(" · "),
            rangeValue = heartRateSeverity(hr),
            warning = warning,
            evidence = evidence
        )
    }

    private fun waitingExerciseHeartRateInsight(
        exerciseLabel: ExerciseLabel,
        status: ClawHarkStatus,
        nowMs: Long
    ): HeartRateInsight {
        val heartRateWaitingLine = HeartRateRejectionCopy.futureTimestampWatchFaceLine(
            heartRateAvailable = status.heartRateAvailable,
            heartRateBpm = status.heartRateBpm,
            heartRateAtMs = status.heartRateAtMs,
            heartRateSource = status.heartRateSource,
            nowMs = nowMs
        ) ?: HeartRateRejectionCopy.freshWatchFaceLine(
            reason = status.heartRateRejectedReason,
            rejectedBpm = status.heartRateRejectedBpm,
            atMs = status.heartRateRejectedAtMs,
            nowMs = nowMs
        ) ?: status.heartRateSampleQuality
            ?.takeUnless(::sampleQualityAllowsAcceptedCurrentSample)
            ?.takeIf { HealthSignalFreshness.isHeartRateFresh(status.heartRateAtMs, nowMs) }
            ?.let(HeartRateRejectionCopy::watchFaceLine)
            ?: HeartRateRejectionCopy.staleOrInvalidWatchFaceLine(
                heartRateAvailable = status.heartRateAvailable,
                heartRateBpm = status.heartRateBpm,
                heartRateAtMs = status.heartRateAtMs,
                heartRateSource = status.heartRateSource,
                nowMs = nowMs
            ) ?: HeartRateAvailabilityCopy.watchFaceLine(
            heartRateAvailable = status.heartRateAvailable,
            passiveHeartRateAvailable = status.passiveHeartRateAvailable,
            source = status.heartRateAvailabilitySource,
            reason = status.heartRateAvailabilityReason,
            atMs = status.heartRateAvailabilityAtMs,
            passiveSource = status.passiveHeartRateAvailabilitySource,
            passiveReason = status.passiveHeartRateAvailabilityReason,
            passiveAtMs = status.passiveHeartRateAvailabilityAtMs,
            nowMs = nowMs
        ) ?: "HR waiting"
        if (exerciseLabel.mode == CyclingHeartRateZonePolicy.MODE) {
            val cycling = CyclingHeartRateZonePolicy.waitingPresentation(heartRateWaitingLine)
            return HeartRateInsight(
                mode = exerciseLabel.mode,
                level = HeartRateInsightLevel.Exercise,
                shortText = cycling.shortText,
                title = cycling.title,
                detailText = cycling.detailText,
                rangeValue = cycling.rangeValue,
                warning = cycling.warning,
                evidence = cycling.evidence
            )
        }
        return HeartRateInsight(
            mode = exerciseLabel.mode,
            level = HeartRateInsightLevel.Exercise,
            shortText = "HR --",
            title = "${exerciseLabel.title} HR",
            detailText = "${exerciseLabel.evidence} · $heartRateWaitingLine",
            rangeValue = 0f,
            warning = false,
            evidence = listOf(exerciseLabel.evidence, heartRateWaitingLine)
        )
    }

    private fun heartRateEvidence(
        status: ClawHarkStatus,
        hr: Double,
        contextLabel: String?,
        nowMs: Long
    ): List<String> {
        return buildList {
            val baseline = acceptedHeartRateBpmOrNull(status.heartRateBaselineBpm)
            val recentRiseBpm = if (baseline == null) status.freshHeartRateRecentRiseBpm(nowMs) else null
            val heartRateLine = recentRiseBpm
                ?.let { "HR ${heartRateDisplayBpm(hr)} (+${heartRateDeltaDisplayBpm(it)} vs 5m)" }
                ?: "HR ${heartRateDisplayBpm(hr)}"
            add(heartRateLine)
            contextLabel?.let { add(it) }
            baseline?.let {
                val delta = hr - baseline
                add("${if (delta >= 0) "+" else "-"}${heartRateDeltaDisplayBpm(delta)} base")
            }
            HealthMetricsMath.acceptedRollingHeartRateAvg1mBpmOrNull(status.heartRateAvg1mBpm, status.heartRateSamples1m)
                ?.let { add("1m ${heartRateDisplayBpm(it)}") }
            if (recentRiseBpm != null) {
                HealthMetricsMath.acceptedRollingHeartRateAvg5mBpmOrNull(status.heartRateAvg5mBpm, status.heartRateSamples5m)
                    ?.let { add("5m ${heartRateDisplayBpm(it)}") }
            }
            HealthMetricsMath.acceptedRollingHeartRateTrendBpmPerMinOrNull(
                status.heartRateTrendBpmPerMin,
                status.heartRateSamples5m
            )
                ?.takeIf { abs(it) >= 2.0 }
                ?.let { trend ->
                    add("${if (trend >= 0) "+" else ""}${heartRateTrendDisplayBpmPerMin(trend)}/min")
                }
        }
    }

    private fun heartRateSeverity(hr: Double): Float {
        val severity = when {
            hr >= HR_CRITICAL_BPM -> 95.0 + ((hr - HR_CRITICAL_BPM) / 40.0 * 5.0)
            hr >= HR_HIGH_BPM -> 80.0 + ((hr - HR_HIGH_BPM) / (HR_CRITICAL_BPM - HR_HIGH_BPM) * 15.0)
            hr >= HR_ATTENTION_BPM -> 60.0 + ((hr - HR_ATTENTION_BPM) / (HR_HIGH_BPM - HR_ATTENTION_BPM) * 20.0)
            else -> hr / HR_ATTENTION_BPM * 60.0
        }
        return severity.coerceIn(0.0, 100.0).toFloat()
    }

    private fun freshExerciseLabel(status: ClawHarkStatus, nowMs: Long): ExerciseLabel? {
        val state = status.activityState
            ?.takeIf { HealthSignalFreshness.isExerciseContextFresh(status.activityAtMs, nowMs) }
        val type = status.exerciseType
            ?.takeIf { it.isNotBlank() && HealthSignalFreshness.isExerciseContextFresh(status.activityAtMs, nowMs) }
        if (type != null) {
            val label = ExercisePresentation.label(type)
            val biking = ExercisePresentation.isBikingType(type)
            return ExerciseLabel(
                mode = if (biking) "biking_hr" else "exercise_hr",
                title = if (biking) "Biking" else label,
                evidence = label
            )
        }

        if (ExercisePresentation.isBikingActivityState(state)) {
            return ExerciseLabel(mode = "biking_hr", title = "Biking", evidence = "Biking")
        }
        if (CyclingHeartRateZonePolicy.isInferredCyclingContext(status, nowMs)) {
            return ExerciseLabel(mode = "biking_hr", title = "Cycling", evidence = "Cycling inferred")
        }
        return state
            ?.takeIf { it.uppercase(Locale.US).contains("EXERCISE") }
            ?.let { ExerciseLabel(mode = "exercise_hr", title = "Exercise", evidence = "Exercise") }
    }

    private data class ExerciseLabel(val mode: String, val title: String, val evidence: String)

    private fun ClawHarkStatus.hasRecentHeartRateRiseInsight(nowMs: Long): Boolean {
        if (
            heartRateBaselineSamples >= MIN_HEART_RATE_BASELINE_SAMPLES &&
            acceptedHeartRateBpmOrNull(heartRateBaselineBpm) != null
        ) {
            return false
        }
        return freshHeartRateRecentRiseBpm(nowMs)
            ?.takeIf { it.isFinite() }
            ?.let { it >= HR_RECENT_RISE_ATTENTION_BPM } == true
    }

    private val HeartRateInsightLevel.urgent: Boolean
        get() = this == HeartRateInsightLevel.High || this == HeartRateInsightLevel.Critical

}
