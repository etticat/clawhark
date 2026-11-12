package ai.etti.clawhark

import kotlin.math.roundToInt

enum class PhysiologyState {
    NoLiveData,
    BaselineLearning,
    Recovered,
    MildStrain,
    HighStrain,
    MovementLoad
}

data class PersonalPhysiologyAssessment(
    val state: PhysiologyState,
    val score: Int,
    val confidence: Double,
    val mentalStressEligible: Boolean,
    val primaryDriver: String,
    val evidence: List<String>,
    val heartRateScore: Double?,
    val hrvScore: Double?,
    val stressModelScore: Int?,
    val heartRateBaselineMaturity: Double,
    val hrvBaselineMaturity: Double,
    val freshSignalCount: Int
)

object PersonalPhysiologyEngine {
    private const val MIN_BASELINE_SAMPLES = 8

    fun assess(latest: HealthMetricsLatest, nowMs: Long): PersonalPhysiologyAssessment {
        return assess(latestHealthExecutorStatus(latest), nowMs)
    }

    fun assess(status: ClawHarkStatus, nowMs: Long): PersonalPhysiologyAssessment {
        val freshHr = freshAcceptedHeartRateBpmOrNull(
            heartRateAvailable = status.heartRateAvailable,
            heartRateBpm = status.heartRateBpm,
            heartRateAtMs = status.heartRateAtMs,
            nowMs = nowMs,
            heartRateSource = status.heartRateSource,
            heartRateSampleQuality = status.heartRateSampleQuality
        )
        val freshHrv = freshAcceptedHrvRmssdOrNull(
            hrvAvailable = status.hrvAvailable,
            hrvRmssdMs = status.hrvRmssdMs,
            hrvAtMs = status.hrvAtMs,
            hrvQuality = status.hrvQuality,
            nowMs = nowMs,
            hrvSampleQuality = status.hrvSampleQuality,
            hrvSource = status.hrvSource
        )
        val movementMode = MovementModePolicy.classify(status, nowMs)
        val moving = movementMode.suppressesMentalStress
        val freshStressScore = freshStressScoreOrNull(status, nowMs)
        val retainedStressPrior = retainedStressPriorOrNull(
            status = status,
            nowMs = nowMs,
            hasFreshPhysiology = freshHr != null || freshHrv != null
        )
        val stressModelScore = freshStressScore ?: retainedStressPrior?.score
        val stressModelWeightMultiplier = retainedStressPrior?.weight ?: 1.0
        val freshSignalCount = listOfNotNull(freshHr, freshHrv, freshStressScore).size

        if (freshSignalCount == 0) {
            return PersonalPhysiologyAssessment(
                state = PhysiologyState.NoLiveData,
                score = 0,
                confidence = 0.0,
                mentalStressEligible = false,
                primaryDriver = "no_live_data",
                evidence = listOf("hr_unavailable", "hrv_unavailable", "stress_unavailable"),
                heartRateScore = null,
                hrvScore = null,
                stressModelScore = null,
                heartRateBaselineMaturity = 0.0,
                hrvBaselineMaturity = 0.0,
                freshSignalCount = 0
            )
        }

        val heartRateBaselineMaturity = baselineMaturity(
            samples = status.heartRateBaselineSamples,
            baselinePresent = status.heartRateBaselineBpm != null
        )
        val hrvBaselineMaturity = baselineMaturity(
            samples = status.hrvBaselineSamples,
            baselinePresent = status.hrvBaselineRmssdMs != null
        )
        val baselineMature = heartRateBaselineMaturity >= 1.0 || hrvBaselineMaturity >= 1.0
        val hrScore = hrStrainScore(freshHr, status.heartRateBaselineBpm)
        val hrvScore = hrvStrainScore(freshHrv, status.hrvBaselineRmssdMs)
        val score = weightedScore(
            WeightedPhysiologyScore(hrScore, heartRateScoreWeight(heartRateBaselineMaturity)),
            WeightedPhysiologyScore(hrvScore, hrvScoreWeight(hrvBaselineMaturity, status.hrvQuality)),
            WeightedPhysiologyScore(
                stressModelScore?.toDouble(),
                stressModelWeight(status.stressConfidence, stressModelWeightMultiplier)
            )
        )
            ?.roundToInt()
            ?.coerceIn(0, 100)
            ?: 0
        val confidence = confidence(
            hr = freshHr,
            hrv = freshHrv,
            stressScore = stressModelScore,
            stressConfidence = status.stressConfidence,
            stressWeightMultiplier = stressModelWeightMultiplier,
            heartRateBaselineMaturity = heartRateBaselineMaturity,
            hrvBaselineMaturity = hrvBaselineMaturity,
            hrvQuality = status.hrvQuality
        )
        val evidence = buildList {
            freshHr?.let { add("hr=${heartRateDisplayBpm(it)}") }
            freshHrv?.let { add("rmssd=${it.roundToInt()}") }
            freshStressScore?.let { add("stress=$it") }
            retainedStressPrior?.let { prior ->
                add("stress_prior=${prior.score}")
                add("stress_prior_weight=${maturityPercent(prior.weight)}pct")
                add("stress_prior_age=${prior.ageMinutes}m")
            }
            status.heartRateBaselineBpm?.let { add("hr_base=${it.roundToInt()}") }
            status.hrvBaselineRmssdMs?.let { add("rmssd_base=${it.roundToInt()}") }
            add("hr_base_maturity=${maturityPercent(heartRateBaselineMaturity)}pct")
            add("hrv_base_maturity=${maturityPercent(hrvBaselineMaturity)}pct")
            add("signals=$freshSignalCount")
            add("movement=${movementMode.mode.name.lowercase()}")
        }
        val state = when {
            moving && score >= 35 -> PhysiologyState.MovementLoad
            score >= 75 -> PhysiologyState.HighStrain
            score >= 45 -> PhysiologyState.MildStrain
            !baselineMature -> PhysiologyState.BaselineLearning
            else -> PhysiologyState.Recovered
        }

        return PersonalPhysiologyAssessment(
            state = state,
            score = score,
            confidence = confidence,
            mentalStressEligible = !moving && state != PhysiologyState.NoLiveData && confidence >= MIN_ELIGIBLE_CONFIDENCE,
            primaryDriver = primaryDriver(hrScore, hrvScore, stressModelScore),
            evidence = evidence,
            heartRateScore = hrScore,
            hrvScore = hrvScore,
            stressModelScore = stressModelScore,
            heartRateBaselineMaturity = heartRateBaselineMaturity,
            hrvBaselineMaturity = hrvBaselineMaturity,
            freshSignalCount = freshSignalCount
        )
    }

    private fun freshStressScoreOrNull(status: ClawHarkStatus, nowMs: Long): Int? {
        return StressDisplayPolicy.validStressScoreOrNull(status.stressScore)
            ?.takeIf { status.stressAvailable }
            ?.takeIf { !status.stressRetainedLastKnown }
            ?.takeIf { HealthSignalFreshness.isStressFresh(status.stressAtMs, nowMs) }
    }

    private fun retainedStressPriorOrNull(
        status: ClawHarkStatus,
        nowMs: Long,
        hasFreshPhysiology: Boolean
    ): RetainedStressPriorEvidence.Prior? {
        return RetainedStressPriorEvidence.from(
            score = StressDisplayPolicy.latestStressScoreOrNull(status),
            retainedLastKnown = status.stressRetainedLastKnown,
            atMs = status.stressAtMs,
            nowMs = nowMs,
            hasFreshPhysiology = hasFreshPhysiology
        )
    }

    private fun hrStrainScore(hr: Double?, baseline: Double?): Double? {
        hr ?: return null
        baseline ?: return null
        return (((hr - baseline) / 35.0) * 100.0).coerceIn(0.0, 100.0)
    }

    private fun hrvStrainScore(hrv: Double?, baseline: Double?): Double? {
        hrv ?: return null
        baseline ?: return null
        if (baseline <= 0.0) return null
        return (((baseline - hrv) / baseline) * 100.0).coerceIn(0.0, 100.0)
    }

    private fun baselineMaturity(samples: Int, baselinePresent: Boolean): Double {
        if (!baselinePresent) return 0.0
        return (samples.coerceAtLeast(1).toDouble() / MIN_BASELINE_SAMPLES.toDouble()).coerceIn(0.0, 1.0)
    }

    private fun heartRateScoreWeight(baselineMaturity: Double): Double {
        return 0.32 * (0.35 + 0.65 * baselineMaturity)
    }

    private fun hrvScoreWeight(baselineMaturity: Double, hrvQuality: Double?): Double {
        val quality = (hrvQuality ?: 0.7).coerceIn(0.0, 1.0)
        return 0.46 * (0.35 + 0.65 * baselineMaturity) * quality
    }

    private fun stressModelWeight(stressConfidence: Double, multiplier: Double = 1.0): Double {
        return 0.24 * (0.25 + 0.75 * stressConfidence.coerceIn(0.0, 1.0)) * multiplier.coerceIn(0.0, 1.0)
    }

    private fun weightedScore(vararg scores: WeightedPhysiologyScore): Double? {
        val present = scores.filter { it.score != null && it.weight > 0.0 }
        if (present.isEmpty()) return null
        val totalWeight = present.sumOf { it.weight }
        return present.sumOf { it.score!! * it.weight } / totalWeight
    }

    private fun confidence(
        hr: Double?,
        hrv: Double?,
        stressScore: Int?,
        stressConfidence: Double,
        stressWeightMultiplier: Double,
        heartRateBaselineMaturity: Double,
        hrvBaselineMaturity: Double,
        hrvQuality: Double?
    ): Double {
        var confidence = 0.0
        val maxBaselineMaturity = maxOf(heartRateBaselineMaturity, hrvBaselineMaturity)
        if (hr != null) confidence += 0.14 + (0.21 * heartRateBaselineMaturity)
        if (hrv != null) confidence += (0.18 + (0.22 * hrvBaselineMaturity)) *
            (hrvQuality ?: 0.7).coerceIn(0.0, 1.0)
        if (stressScore != null) {
            confidence += (0.10 + (0.16 * stressConfidence.coerceIn(0.0, 1.0))) *
                stressWeightMultiplier.coerceIn(0.0, 1.0)
        }
        if (maxBaselineMaturity > 0.0) confidence += 0.06 * maxBaselineMaturity
        if (hr != null && hrv != null) confidence += 0.10
        return confidence.coerceIn(0.0, 1.0)
    }

    private fun maturityPercent(maturity: Double): Int = (maturity.coerceIn(0.0, 1.0) * 100.0).roundToInt()

    private fun primaryDriver(hrScore: Double?, hrvScore: Double?, stressScore: Int?): String {
        val candidates = listOfNotNull(
            hrScore?.let { "hr" to it },
            hrvScore?.let { "hrv" to it },
            stressScore?.toDouble()?.let { "stress_model" to it }
        )
        return candidates.maxByOrNull { it.second }?.first ?: "unknown"
    }

    private data class WeightedPhysiologyScore(val score: Double?, val weight: Double)
    private const val MIN_ELIGIBLE_CONFIDENCE = 0.20
}
