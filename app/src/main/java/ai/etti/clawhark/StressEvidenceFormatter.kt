package ai.etti.clawhark

import java.util.Locale
import kotlin.math.abs

object StressEvidenceFormatter {
    fun watchFaceEvidence(status: ClawHarkStatus, nowMs: Long): List<String> {
        val items = mutableListOf<String>()
        val stressDisplayDecision = StressDisplayPolicy.displayDecision(status, nowMs)
        val stressFresh = stressDisplayDecision.displayable
        val freshHr = freshHeartRate(status, nowMs)
        val freshHrv = freshHrvRmssd(status, nowMs)
        val hrFresh = freshHr != null
        val hrvFresh = freshHrv != null
        val freshStressDrivers = HealthSignalFreshness.stressDrivers(status, nowMs)
        val hrOnlySustainedStress = stressFresh &&
            (status.stressHrOnlyFallback || freshStressDrivers.contains(HR_ONLY_STRESS_DRIVER))
        val hrvOnlySustainedStress = stressFresh &&
            (status.stressHrvOnlyFallback || freshStressDrivers.contains(HRV_ONLY_STRESS_DRIVER))

        stressDisplayDecision.score?.takeIf { stressFresh }?.let { score ->
            val level = StressDisplayPolicy.stressLevel(score, status.stressConfidence)
            items += "Stress $score ${level.lowercase(Locale.US)}"
            items += stressConfidenceEvidence(status, includeAlignment = true)
        }
        val hrEvidence = buildHrEvidence(
            status = status,
            freshHr = freshHr,
            includeBaseline = true,
            includeRolling = false,
            inlineTrend = true,
            includeDiagnostics = false
        )
        val hrvEvidence = buildHrvEvidence(
            status = status,
            freshHrv = freshHrv,
            includeBaseline = true,
            includeRolling = false,
            inlineTrend = true,
            includeDiagnostics = false
        )

        when (StressInsightSummary.forStatusPresentation(status, nowMs).primaryDriver) {
            StressInsightSummary.DRIVER_HRV -> {
                items += hrvEvidence
                items += hrEvidence
            }
            StressInsightSummary.DRIVER_MIXED -> {
                items += hrvEvidence
                items += hrEvidence
            }
            else -> {
                items += hrEvidence
                items += hrvEvidence
            }
        }
        if (hrOnlySustainedStress) {
            items += "HR-only sustained"
        }
        if (hrvOnlySustainedStress) {
            items += "HRV-only sustained"
        }
        return items.take(MAX_WATCH_FACE_ITEMS)
    }

    fun auditEvidence(status: ClawHarkStatus, nowMs: Long): List<String> {
        return (watchFaceEvidence(status, nowMs) + statusEvidence(status, nowMs))
            .withHealthSourceAuditLines(status, nowMs)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.US) }
    }

    fun statusEvidence(status: ClawHarkStatus, nowMs: Long): List<String> {
        val stressFresh = status.hasFreshStressInsight(nowMs)
        val stressDisplayDecision = StressDisplayPolicy.displayDecision(status, nowMs)
        val currentStressScore = stressDisplayDecision.score
            ?.takeIf { HealthSignalFreshness.isStressFresh(status.stressAtMs, nowMs) }
        val freshHr = freshHeartRate(status, nowMs)
        val freshHrv = freshHrvRmssd(status, nowMs)
        val freshStressDrivers = HealthSignalFreshness.stressDrivers(status, nowMs)
        val hrOnlySustainedStress = stressFresh &&
            (status.stressHrOnlyFallback || freshStressDrivers.contains(HR_ONLY_STRESS_DRIVER))
        val hrvOnlySustainedStress = stressFresh &&
            (status.stressHrvOnlyFallback || freshStressDrivers.contains(HRV_ONLY_STRESS_DRIVER))

        val items = mutableListOf<String>()
        currentStressScore?.let { score ->
            items += StressDisplayPolicy.latestStressShortText(score, status.stressConfidence)
            items += stressConfidenceEvidence(status, includeAlignment = false)
                .replaceFirstChar { it.lowercase(Locale.US) }
        }
        val hrEvidence = buildHrEvidence(
            status = status,
            freshHr = freshHr,
            includeBaseline = true,
            includeRolling = true,
            inlineTrend = false,
            includeDiagnostics = false
        )
        val hrvEvidence = buildHrvEvidence(
            status = status,
            freshHrv = freshHrv,
            includeBaseline = true,
            includeRolling = true,
            inlineTrend = false,
            includeDiagnostics = true
        )

        when (StressInsightSummary.forStatusPresentation(status, nowMs).primaryDriver) {
            StressInsightSummary.DRIVER_HRV -> {
                items += hrvEvidence
                items += hrEvidence
            }
            StressInsightSummary.DRIVER_MIXED -> {
                combinedStressVitals(freshHr, freshHrv)?.let { items += it }
                items += hrvEvidence
                items += hrEvidence
            }
            else -> {
                items += hrEvidence
                items += hrvEvidence
            }
        }
        if (hrOnlySustainedStress) items += "HR-only"
        if (hrvOnlySustainedStress) items += "HRV-only"
        return items
    }

    private fun buildHrEvidence(
        status: ClawHarkStatus,
        freshHr: Double?,
        includeBaseline: Boolean,
        includeRolling: Boolean,
        inlineTrend: Boolean,
        includeDiagnostics: Boolean
    ): List<String> {
        return buildList {
            freshHr?.let { hr ->
                val baseline = acceptedHeartRateBpmOrNull(status.heartRateBaselineBpm)
                val recentRiseBpm = RecentStressEvidenceFields.heartRateRecentRiseOrNull(
                    explicitRiseBpm = status.heartRateRecentRiseBpm,
                    explicitReferenceBpm = status.heartRateRecentRiseReferenceBpm,
                    heartRateBpm = hr,
                    heartRateAvg5mBpm = status.heartRateAvg5mBpm,
                    heartRateSamples5m = status.heartRateSamples5m
                )?.riseBpm ?: HealthMetricsMath.heartRateRecentRiseBpmOrNull(
                    bpm = hr,
                    avg5mBpm = status.heartRateAvg5mBpm,
                    samples5m = status.heartRateSamples5m
                )
                val trend = HealthMetricsMath.acceptedRollingHeartRateTrendBpmPerMinOrNull(
                    status.heartRateTrendBpmPerMin,
                    status.heartRateSamples5m
                )?.takeIf { abs(it) >= 2.0 }
                val qualifiers = buildList {
                    if (includeBaseline && baseline != null) {
                        val delta = hr - baseline
                        add("${if (delta >= 0) "+" else "-"}${heartRateDeltaDisplayBpm(delta)} vs base")
                    }
                    if (includeBaseline && baseline == null && recentRiseBpm != null) {
                        add("+${heartRateDeltaDisplayBpm(recentRiseBpm)} vs 5m")
                    }
                    if (inlineTrend && trend != null) {
                        add("${if (trend >= 0) "+" else ""}${heartRateTrendDisplayBpmPerMin(trend)}/min")
                    }
                }
                add(
                    if (qualifiers.isNotEmpty()) {
                        "HR ${heartRateDisplayBpm(hr)} (${qualifiers.joinToString(", ")})"
                    } else {
                        "HR ${heartRateDisplayBpm(hr)}"
                    }
                )
                if (includeRolling) {
                    HealthMetricsMath.acceptedRollingHeartRateAvg1mBpmOrNull(
                        status.heartRateAvg1mBpm,
                        status.heartRateSamples1m
                    )?.let { add("HR 1m ${heartRateDisplayBpm(it)}") }
                    HealthMetricsMath.acceptedRollingHeartRateAvg5mBpmOrNull(
                        status.heartRateAvg5mBpm,
                        status.heartRateSamples5m
                    )?.takeIf { recentRiseBpm != null }
                        ?.let { add("HR 5m ${heartRateDisplayBpm(it)}") }
                    trend
                        ?.let { trend -> add("HR ${if (trend >= 0) "+" else ""}${heartRateTrendDisplayBpmPerMin(trend)}/min") }
                }
                if (includeDiagnostics && status.heartRateSource.isNullOrBlank()) {
                    add("HR source missing")
                }
            }
        }
    }

    private fun buildHrvEvidence(
        status: ClawHarkStatus,
        freshHrv: Double?,
        includeBaseline: Boolean,
        includeRolling: Boolean,
        inlineTrend: Boolean,
        includeDiagnostics: Boolean
    ): List<String> {
        return buildList {
            freshHrv?.let { hrv ->
                val baseline = acceptedHrvRmssdMsOrNull(status.hrvBaselineRmssdMs)?.takeIf { it > 0.0 }
                val recentDropPct = RecentStressEvidenceFields.hrvRecentDropOrNull(
                    explicitDropPct = status.hrvRecentDropPct,
                    explicitReferenceMs = status.hrvRecentDropReferenceMs,
                    hrvRmssdMs = hrv,
                    hrvQuality = status.hrvQuality,
                    hrvAvg5mMs = status.hrvAvg5mMs,
                    hrvSamples5m = status.hrvSamples5m,
                    hrvSource = status.hrvSource
                )?.dropPct ?: HealthMetricsMath.hrvRecentDropPctOrNull(
                    rmssdMs = hrv,
                    avg5mMs = status.hrvAvg5mMs,
                    samples5m = status.hrvSamples5m
                )
                val trend = HealthMetricsMath.acceptedRollingHrvTrendMsPerMinOrNull(
                    status.hrvTrendMsPerMin,
                    status.hrvSamples5m
                )?.takeIf { abs(it) >= 1.0 }
                val qualifiers = buildList {
                    if (includeBaseline && baseline != null) {
                        val pct = ((hrv - baseline) / baseline * 100.0).toInt()
                        add("${if (pct >= 0) "+" else ""}$pct%")
                    }
                    if (includeBaseline && baseline == null && recentDropPct != null) {
                        add("-${recentDropPct.toInt()}% vs 5m")
                    }
                    if (inlineTrend && trend != null) {
                        add("${if (trend >= 0) "+" else ""}${trend.toInt()}/min")
                    }
                }
                add(
                    if (qualifiers.isNotEmpty()) {
                        "HRV ${hrv.toInt()} (${qualifiers.joinToString(", ")})"
                    } else {
                        "HRV ${hrv.toInt()}"
                    }
                )
                if (includeDiagnostics) {
                    hrvQualityDiagnosticOrNull(status.hrvQuality)
                        ?.let { add("HRV q ${(it.coerceIn(0.0, 1.0) * 100.0).toInt()}%") }
                    hrvSdnnMsDiagnosticOrNull(status.hrvSdnnMs)
                        ?.let { add("HRV SDNN ${it.toInt()}") }
                    hrvPnn50PctDiagnosticOrNull(status.hrvPnn50Pct)
                        ?.let { add("HRV pNN50 ${String.format(Locale.US, "%.0f", it)}%") }
                }
                if (includeRolling) {
                    HealthMetricsMath.acceptedRollingHrvAvg5mMsOrNull(status.hrvAvg5mMs, status.hrvSamples5m)
                        ?.let { add("HRV 5m ${it.toInt()}") }
                    trend
                        ?.let { trend -> add("HRV ${if (trend >= 0) "+" else ""}${trend.toInt()}/min") }
                }
            }
        }
    }

    private fun freshHeartRate(status: ClawHarkStatus, nowMs: Long): Double? {
        return freshAcceptedHeartRateBpmOrNull(
            heartRateAvailable = status.heartRateAvailable,
            heartRateBpm = status.heartRateBpm,
            heartRateAtMs = status.heartRateAtMs,
            nowMs = nowMs,
            heartRateSource = status.heartRateSource,
            heartRateSampleQuality = status.heartRateSampleQuality
        )
    }

    private fun freshHrvRmssd(status: ClawHarkStatus, nowMs: Long): Double? {
        return freshAcceptedHrvRmssdOrNull(
            hrvAvailable = status.hrvAvailable,
            hrvRmssdMs = status.hrvRmssdMs,
            hrvAtMs = status.hrvAtMs,
            hrvQuality = status.hrvQuality,
            nowMs = nowMs,
            hrvSampleQuality = status.hrvSampleQuality,
            hrvSource = status.hrvSource
        )
    }

    private fun combinedStressVitals(freshHr: Double?, freshHrv: Double?): String? {
        val hr = freshHr?.let { "HR ${heartRateDisplayBpm(it)}" }
        val hrv = freshHrv?.let { "HRV ${it.toInt()}" }
        return listOfNotNull(hr, hrv)
            .takeIf { it.size >= 2 }
            ?.joinToString(", ")
    }

    private fun stressConfidenceEvidence(status: ClawHarkStatus, includeAlignment: Boolean): String {
        return StressSignalCopy.confidenceLine(
            confidence = status.stressConfidence,
            signalAlignment = status.stressSignalAlignment,
            includeAlignment = includeAlignment
        )
    }

    private const val HR_ONLY_STRESS_DRIVER = "hr_only_mature_sustained_signal"
    private const val HRV_ONLY_STRESS_DRIVER = "hrv_only_mature_sustained_signal"
    private const val MAX_WATCH_FACE_ITEMS = 6
}
