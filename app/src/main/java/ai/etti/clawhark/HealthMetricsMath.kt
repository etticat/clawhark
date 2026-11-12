package ai.etti.clawhark

import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

object HealthMetricsMath {
    const val STRESS_MODEL_VERSION = "clawhark-stress-v15"
    const val MAX_DAILY_STEPS_PER_MIN = 260.0
    const val MAX_DAILY_DISTANCE_M_PER_MIN = 800.0
    const val MAX_DAILY_CALORIES_PER_MIN = 40.0

    fun rmssd(intervalsMs: List<Double>): Double? {
        val cleaned = cleanedRrIntervals(intervalsMs)
        return rmssdFromCleanedIntervals(cleaned)
    }

    fun sdnn(intervalsMs: List<Double>): Double? {
        val cleaned = cleanedRrIntervals(intervalsMs)
        return sdnnFromCleanedIntervals(cleaned)
    }

    fun pnn50Pct(intervalsMs: List<Double>): Double? {
        val cleaned = cleanedRrIntervals(intervalsMs)
        return pnn50PctFromCleanedIntervals(cleaned)
    }

    private fun rmssdFromCleanedIntervals(cleaned: List<Double>): Double? {
        if (cleaned.size < 2) return null

        val squaredDiffs = cleaned.zipWithNext { previous, current ->
            (current - previous).pow(2)
        }
        return sqrt(squaredDiffs.sum() / squaredDiffs.size)
    }

    private fun sdnnFromCleanedIntervals(cleaned: List<Double>): Double? {
        if (cleaned.size < 2) return null
        val mean = cleaned.average()
        val variance = cleaned.sumOf { (it - mean).pow(2) } / (cleaned.size - 1).toDouble()
        return sqrt(variance)
    }

    private fun pnn50PctFromCleanedIntervals(cleaned: List<Double>): Double? {
        if (cleaned.size < 2) return null
        val pairs = cleaned.zipWithNext()
        val nn50 = pairs.count { (previous, current) -> abs(current - previous) > 50.0 }
        return (nn50.toDouble() / pairs.size.toDouble()) * 100.0
    }

    fun hrvRmssdEstimate(intervalsMs: List<Double>): HrvRmssdEstimate? {
        return hrvRmssdEstimateFromSamples(intervalsMs.map { RrIntervalSample(intervalMs = it) })
    }

    fun hrvRmssdEstimateFromSamples(samples: List<RrIntervalSample>): HrvRmssdEstimate? {
        val window = recentRrWindow(samples)
        val windowQuality = hrvWindowQuality(window)
        if (windowQuality.rejectionReason != null) return null
        val cleaned = cleanedRrIntervalSamples(window).map { it.intervalMs }
        val rmssdMs = rmssdFromCleanedIntervals(cleaned) ?: return null
        val sdnnMs = sdnnFromCleanedIntervals(cleaned) ?: return null
        val pnn50Pct = pnn50PctFromCleanedIntervals(cleaned) ?: return null

        return HrvRmssdEstimate(
            rmssdMs = rmssdMs,
            sdnnMs = sdnnMs,
            pnn50Pct = pnn50Pct,
            cleanRrCount = windowQuality.cleanRrCount,
            rawRrCount = windowQuality.rawRrCount,
            rejectedRrCount = windowQuality.rejectedRrCount,
            lowConfidenceRrCount = windowQuality.lowConfidenceRrCount,
            windowMs = windowQuality.windowMs,
            windowStartMs = windowQuality.windowStartMs,
            windowEndMs = windowQuality.windowEndMs,
            meanHeartRateBpm = windowQuality.meanHeartRateBpm ?: return null,
            quality = windowQuality.quality
        )
    }

    fun hrvRmssdEstimateFromCleanSamples(samples: List<RrIntervalSample>): HrvRmssdEstimate? {
        return hrvRmssdEstimateFromSamples(cleanedRrIntervalSamples(samples))
    }

    fun samsungIbiPacketHrvEstimateFromSamples(samples: List<RrIntervalSample>): HrvRmssdEstimate? {
        val cleanRun = bestRecentSamsungIbiCleanRun(samples) ?: return null
        val cleaned = cleanRun.map { it.intervalMs }
        val windowMs = cleaned.sum()
        if (cleanRun.size < SAMSUNG_IBI_PACKET_MIN_CLEAN_RR_INTERVALS) return null
        if (windowMs < SAMSUNG_IBI_PACKET_MIN_WINDOW_MS) return null
        val rmssdMs = rmssdFromCleanedIntervals(cleaned) ?: return null
        val sdnnMs = sdnnFromCleanedIntervals(cleaned) ?: return null
        val pnn50Pct = pnn50PctFromCleanedIntervals(cleaned) ?: return null
        val rawWindowStartMs = cleanRun.firstOrNull()?.startAtMs?.takeIf { it > 0L }
        val rawWindowEndMs = cleanRun.lastOrNull()?.endAtMs?.takeIf { it > 0L }
        val windowStartMs = rawWindowStartMs
            ?.takeIf { rawWindowEndMs == null || it <= rawWindowEndMs }
            ?: 0L
        val windowEndMs = rawWindowEndMs?.takeIf { windowStartMs == 0L || it >= windowStartMs } ?: 0L

        return HrvRmssdEstimate(
            rmssdMs = rmssdMs,
            sdnnMs = sdnnMs,
            pnn50Pct = pnn50Pct,
            cleanRrCount = cleanRun.size,
            rawRrCount = cleanRun.size,
            rejectedRrCount = 0,
            lowConfidenceRrCount = 0,
            windowMs = windowMs,
            windowStartMs = windowStartMs,
            windowEndMs = windowEndMs,
            meanHeartRateBpm = 60_000.0 / cleaned.average(),
            quality = samsungIbiPacketHrvQuality(cleanRun.size, windowMs)
        )
    }

    fun hrvWindowQuality(samples: List<RrIntervalSample>): HrvWindowQuality {
        val window = recentRrWindow(samples)
        val cleanedSamples = cleanedRrIntervalSamples(window)
        val cleaned = cleanedSamples.map { it.intervalMs }
        val windowMs = cleaned.sum()
        val rejected = window.size - cleaned.size
        val lowConfidence = window.count { !isHeartbeatConfidenceUsable(it.confidence) }
        val artifactRejected = (rejected - lowConfidence).coerceAtLeast(0)
        val artifactRate = if (window.isEmpty()) 1.0 else artifactRejected.toDouble() / window.size.toDouble()
        val lowConfidenceRate = if (window.isEmpty()) 1.0 else lowConfidence.toDouble() / window.size.toDouble()
        val currentSample = window.lastOrNull()
        val currentLowConfidence = currentSample?.let { !isHeartbeatConfidenceUsable(it.confidence) } == true
        val coverageScore = (windowMs / TARGET_HRV_WINDOW_MS).coerceIn(0.0, 1.0)
        val countScore = (cleaned.size.toDouble() / TARGET_HRV_CLEAN_RR_INTERVALS).coerceIn(0.0, 1.0)
        val artifactScore = (1.0 - artifactRate).coerceIn(0.0, 1.0)
        val confidenceScore = (1.0 - lowConfidenceRate).coerceIn(0.0, 1.0)
        val rawWindowStartMs = window.firstOrNull()?.startAtMs?.takeIf { it > 0L }
        val rawWindowEndMs = window.lastOrNull()?.endAtMs?.takeIf { it > 0L }
        val windowStartMs = rawWindowStartMs
            ?.takeIf { rawWindowEndMs == null || it <= rawWindowEndMs }
            ?: 0L
        val windowEndMs = rawWindowEndMs?.takeIf { windowStartMs == 0L || it >= windowStartMs } ?: 0L
        val currentSurvivedCleaning = currentSample != null && cleanedSamples.any { it === currentSample }
        val quality = (
            0.35 * coverageScore +
                0.30 * countScore +
                0.20 * artifactScore +
                0.15 * confidenceScore
            ).coerceIn(0.0, 1.0)
        val rejectionReason = when {
            cleaned.size < MIN_HRV_CLEAN_RR_INTERVALS -> "insufficient_clean_rr"
            windowMs < MIN_HRV_WINDOW_MS -> "insufficient_window"
            currentSample != null && !currentLowConfidence && !currentSurvivedCleaning -> "current_rr_artifact"
            artifactRate > MAX_HRV_ARTIFACT_RATE -> "excessive_rr_artifacts"
            else -> null
        }

        return HrvWindowQuality(
            cleanRrCount = cleaned.size,
            rawRrCount = window.size,
            rejectedRrCount = rejected,
            lowConfidenceRrCount = lowConfidence,
            windowMs = windowMs,
            windowStartMs = windowStartMs,
            windowEndMs = windowEndMs,
            meanHeartRateBpm = cleaned.takeIf { it.isNotEmpty() }?.let { 60_000.0 / it.average() },
            quality = quality,
            rejectionReason = rejectionReason
        )
    }

    fun recentRrWindow(samples: List<RrIntervalSample>): List<RrIntervalSample> {
        if (samples.isEmpty()) return emptyList()
        val window = ArrayDeque<RrIntervalSample>()
        var durationMs = 0.0
        for (sample in samples.asReversed()) {
            val contribution = sample.intervalMs
                .takeIf { it.isFinite() && it > 0.0 }
                ?.coerceIn(MIN_RR_MS, MAX_RR_MS)
                ?: continue
            window.addFirst(sample)
            durationMs += contribution
            if (
                durationMs >= TARGET_HRV_WINDOW_MS &&
                window.size >= MIN_HRV_CLEAN_RR_INTERVALS
            ) {
                break
            }
            if (durationMs >= MAX_HRV_ANALYSIS_WINDOW_MS) break
        }
        return window.toList()
    }

    fun cleanedRrIntervals(intervalsMs: List<Double>): List<Double> {
        return cleanedRrIntervalSamples(intervalsMs.map { RrIntervalSample(intervalMs = it) })
            .map { it.intervalMs }
    }

    fun cleanedRrIntervalSamples(samples: List<RrIntervalSample>): List<RrIntervalSample> {
        val physiological = samples.filter {
            isHeartbeatConfidenceUsable(it.confidence) && isPhysiologicalRrIntervalMs(it.intervalMs)
        }
        if (physiological.size < 3) return physiological

        val cleaned = mutableListOf<RrIntervalSample>()
        physiological.forEach { sample ->
            val rr = sample.intervalMs
            val previous = cleaned.lastOrNull()?.intervalMs
            val artifact = previous != null && isRrStepArtifact(rr, previous)
            if (!artifact) cleaned += sample
        }
        return cleaned
    }

    fun isHeartbeatConfidenceUsable(confidence: Double): Boolean {
        return confidence.isFinite() && confidence in MIN_HEARTBEAT_CONFIDENCE..MAX_HEARTBEAT_CONFIDENCE
    }

    private fun isPhysiologicalRrIntervalMs(intervalMs: Double): Boolean {
        return intervalMs.isFinite() && intervalMs in MIN_RR_MS..MAX_RR_MS
    }

    private fun isRrStepArtifact(rrMs: Double, previousRrMs: Double): Boolean {
        return previousRrMs > 0.0 &&
            abs(rrMs - previousRrMs) > MAX_RR_STEP_MS &&
            abs(rrMs - previousRrMs) / previousRrMs > MAX_RR_STEP_RATIO
    }

    private fun bestRecentSamsungIbiCleanRun(samples: List<RrIntervalSample>): List<RrIntervalSample>? {
        if (samples.isEmpty()) return null
        var best = emptyList<RrIntervalSample>()
        var current = mutableListOf<RrIntervalSample>()

        fun qualifies(run: List<RrIntervalSample>): Boolean {
            return run.size >= SAMSUNG_IBI_PACKET_MIN_CLEAN_RR_INTERVALS &&
                run.sumOf { it.intervalMs } >= SAMSUNG_IBI_PACKET_MIN_WINDOW_MS
        }

        fun finishRun() {
            if (qualifies(current)) best = current.toList()
            current = mutableListOf()
        }

        for (sample in samples) {
            val usable = isHeartbeatConfidenceUsable(sample.confidence) &&
                isPhysiologicalRrIntervalMs(sample.intervalMs)
            if (!usable) {
                finishRun()
                continue
            }
            val previous = current.lastOrNull()?.intervalMs
            if (previous != null && isRrStepArtifact(sample.intervalMs, previous)) {
                finishRun()
            }
            current += sample
        }
        finishRun()
        return best.takeIf { it.isNotEmpty() }
    }

    private fun samsungIbiPacketHrvQuality(cleanCount: Int, windowMs: Double): Double {
        val coverageScore = (windowMs / SAMSUNG_IBI_PACKET_TARGET_WINDOW_MS).coerceIn(0.0, 1.0)
        val countScore = (cleanCount.toDouble() / SAMSUNG_IBI_PACKET_TARGET_CLEAN_RR_INTERVALS).coerceIn(0.0, 1.0)
        return (0.50 * coverageScore + 0.35 * countScore + 0.15)
            .coerceIn(MIN_HRV_USABLE_QUALITY, SAMSUNG_IBI_PACKET_MAX_QUALITY)
    }

    fun isHrvSampleQualityUsable(quality: Double?): Boolean {
        return hrvSampleQualityRejectionReason(quality) == null
    }

    fun isHrvSampleQualityDisplayable(quality: Double?): Boolean {
        return hrvSampleDisplayQualityRejectionReason(quality) == null
    }

    fun hrvSampleQualityRejectionReason(quality: Double?): String? {
        if (quality == null) return "missing_quality"
        if (!quality.isFinite() || quality !in 0.0..1.0) return "invalid_quality"
        if (quality < MIN_HRV_USABLE_QUALITY) return "unusable_quality"
        return null
    }

    fun hrvSampleDisplayQualityRejectionReason(quality: Double?): String? {
        if (quality == null) return "missing_quality"
        if (!quality.isFinite() || quality !in 0.0..1.0) return "invalid_quality"
        if (quality < LOW_HRV_QUALITY) return "low_quality"
        return null
    }

    fun sampleTimestampRejectionReason(atMs: Long, nowMs: Long? = null): String? {
        if (atMs <= 0L) return "missing_timestamp"
        if (nowMs != null && atMs - nowMs > MAX_FUTURE_SAMPLE_SKEW_MS) return "future_timestamp"
        return null
    }

    fun updatedEwma(current: Double?, sample: Double, alpha: Double): Double {
        val boundedAlpha = alpha.coerceIn(0.0, 1.0)
        return current?.let { it + boundedAlpha * (sample - it) } ?: sample
    }

    fun isHeartRateBaselineSampleSuitable(
        bpm: Double,
        currentBaselineBpm: Double?,
        exerciseContext: Boolean,
        movementContext: Boolean = false
    ): Boolean {
        return heartRateBaselineSampleDecision(
            bpm = bpm,
            currentBaselineBpm = currentBaselineBpm,
            exerciseContext = exerciseContext,
            movementContext = movementContext
        ).accepted
    }

    fun heartRateBaselineSampleDecision(
        bpm: Double,
        currentBaselineBpm: Double?,
        exerciseContext: Boolean,
        movementContext: Boolean = false
    ): BaselineSampleDecision {
        if (exerciseContext) return BaselineSampleDecision(false, "exercise_context")
        if (movementContext) return BaselineSampleDecision(false, "movement_context")
        if (bpm !in MIN_BASELINE_HR_BPM..MAX_BASELINE_HR_BPM) {
            return BaselineSampleDecision(false, "outside_resting_range")
        }
        if (currentBaselineBpm == null && bpm > MAX_BOOTSTRAP_BASELINE_HR_BPM) {
            return BaselineSampleDecision(false, "bootstrap_above_resting_range")
        }
        if (currentBaselineBpm != null && bpm > currentBaselineBpm + MAX_HR_BASELINE_STEP_BPM) {
            return BaselineSampleDecision(false, "above_current_baseline")
        }
        return BaselineSampleDecision(true, "accepted")
    }

    fun isHrvBaselineSampleSuitable(
        rmssdMs: Double,
        currentBaselineRmssdMs: Double?,
        quality: Double?,
        exerciseContext: Boolean,
        movementContext: Boolean = false
    ): Boolean {
        return hrvBaselineSampleDecision(
            rmssdMs = rmssdMs,
            currentBaselineRmssdMs = currentBaselineRmssdMs,
            quality = quality,
            exerciseContext = exerciseContext,
            movementContext = movementContext
        ).accepted
    }

    fun hrvBaselineSampleDecision(
        rmssdMs: Double,
        currentBaselineRmssdMs: Double?,
        quality: Double?,
        exerciseContext: Boolean,
        movementContext: Boolean = false
    ): BaselineSampleDecision {
        if (exerciseContext) return BaselineSampleDecision(false, "exercise_context")
        if (movementContext) return BaselineSampleDecision(false, "movement_context")
        hrvSampleQualityRejectionReason(quality)?.let { return BaselineSampleDecision(false, it) }
        if (quality != null && quality < LOW_HRV_QUALITY) return BaselineSampleDecision(false, "low_baseline_quality")
        if (rmssdMs !in MIN_BASELINE_RMSSD_MS..MAX_BASELINE_RMSSD_MS) {
            return BaselineSampleDecision(false, "outside_resting_range")
        }
        if (currentBaselineRmssdMs == null && rmssdMs < MIN_BOOTSTRAP_BASELINE_RMSSD_MS) {
            return BaselineSampleDecision(false, "bootstrap_below_resting_range")
        }
        if (currentBaselineRmssdMs != null && rmssdMs < currentBaselineRmssdMs * MIN_HRV_BASELINE_RATIO) {
            return BaselineSampleDecision(false, "below_current_baseline")
        }
        return BaselineSampleDecision(true, "accepted")
    }

    fun isDuplicateHeartRateSample(
        bpm: Double,
        atMs: Long,
        previousBpm: Double?,
        previousAtMs: Long
    ): Boolean {
        if (previousBpm == null || atMs <= 0L || previousAtMs <= 0L) return false
        val elapsedMs = atMs - previousAtMs
        return elapsedMs in 0L..DUPLICATE_HR_WINDOW_MS &&
            abs(bpm - previousBpm) <= DUPLICATE_HR_DELTA_BPM
    }

    fun heartRateSampleQuality(
        bpm: Double,
        atMs: Long,
        previousBpm: Double?,
        previousAtMs: Long,
        exerciseContext: Boolean,
        movementContext: Boolean = false,
        accuracy: String? = null,
        nowMs: Long? = null,
        previousRejectedBpm: Double? = null,
        previousRejectedAtMs: Long = 0L,
        previousRejectedReason: String? = null
    ): HeartRateSampleQuality {
        val timestampRejectionReason = sampleTimestampRejectionReason(atMs, nowMs)
        if (timestampRejectionReason != null) {
            return HeartRateSampleQuality.rejected(
                reason = timestampRejectionReason,
                previousBpm = previousBpm,
                previousAtMs = previousAtMs,
                elapsedMs = nowMs?.let { atMs - it }?.takeIf { timestampRejectionReason == "future_timestamp" }
            )
        }
        val accuracyRejectionReason = heartRateAccuracyRejectionReason(accuracy)
        if (accuracyRejectionReason != null) {
            return HeartRateSampleQuality.rejected(
                reason = accuracyRejectionReason,
                previousBpm = previousBpm,
                previousAtMs = previousAtMs
            )
        }
        if (!bpm.isFinite()) {
            return HeartRateSampleQuality.rejected(
                reason = "non_finite_value",
                previousBpm = previousBpm,
                previousAtMs = previousAtMs
            )
        }
        if (!isPlausibleHeartRateBpm(bpm)) {
            return HeartRateSampleQuality.rejected(
                reason = "outside_plausible_range",
                previousBpm = previousBpm,
                previousAtMs = previousAtMs
            )
        }

        val elapsedMs = if (previousAtMs > 0L) atMs - previousAtMs else null
        val previousValid = previousBpm != null && previousAtMs > 0L && isPlausibleHeartRateBpm(previousBpm)
        if (previousValid && elapsedMs != null && elapsedMs < 0L) {
            return HeartRateSampleQuality.rejected(
                reason = "out_of_order_timestamp",
                previousBpm = previousBpm,
                previousAtMs = previousAtMs,
                elapsedMs = elapsedMs
            )
        }
        if (!exerciseContext && previousValid && elapsedMs != null && elapsedMs in 1L..ABRUPT_HR_STEP_WINDOW_MS) {
            val elapsedSec = elapsedMs / 1000.0
            val attentionRange = bpm >= ABRUPT_ATTENTION_HR_BPM || previousBpm!! >= ABRUPT_ATTENTION_HR_BPM
            val baseAllowance = when {
                movementContext -> ABRUPT_MOVEMENT_BASE_DELTA_BPM
                attentionRange -> ABRUPT_ATTENTION_BASE_DELTA_BPM
                else -> ABRUPT_BASE_DELTA_BPM
            }
            val allowedDelta = baseAllowance + (elapsedSec * ABRUPT_DELTA_BPM_PER_SECOND)
            val delta = abs(bpm - previousBpm)
            if (delta > allowedDelta) {
                val rejectionReason = if (movementContext) "abrupt_movement_step" else "abrupt_non_exercise_step"
                if (
                    isCorroboratedAbruptHeartRateStep(
                        bpm = bpm,
                        atMs = atMs,
                        previousAcceptedAtMs = previousAtMs,
                        previousRejectedBpm = previousRejectedBpm,
                        previousRejectedAtMs = previousRejectedAtMs,
                        previousRejectedReason = previousRejectedReason,
                        currentRejectionReason = rejectionReason
                    )
                ) {
                    return HeartRateSampleQuality(
                        accepted = true,
                        reason = "accepted_corroborated_abrupt_step",
                        previousBpm = previousBpm,
                        previousAtMs = previousAtMs,
                        elapsedMs = elapsedMs
                    )
                }
                return HeartRateSampleQuality.rejected(
                    reason = rejectionReason,
                    previousBpm = previousBpm,
                    previousAtMs = previousAtMs,
                    elapsedMs = elapsedMs
                )
            }
        }

        return HeartRateSampleQuality(
            accepted = true,
            reason = "accepted",
            previousBpm = previousBpm,
            previousAtMs = previousAtMs,
            elapsedMs = elapsedMs
        )
    }

    fun isPlausibleHeartRateBpm(bpm: Double): Boolean {
        return bpm.isFinite() && bpm in MIN_PLAUSIBLE_HR_BPM..MAX_PLAUSIBLE_HR_BPM
    }

    fun heartRateAccuracyRejectionReason(accuracy: String?): String? {
        val normalized = accuracy?.uppercase(Locale.US) ?: return null
        return when {
            "NO_CONTACT" in normalized -> "no_sensor_contact"
            "UNRELIABLE" in normalized -> "unreliable_accuracy"
            "ACCURACY_LOW" in normalized -> "low_accuracy"
            else -> null
        }
    }

    private fun isCorroboratedAbruptHeartRateStep(
        bpm: Double,
        atMs: Long,
        previousAcceptedAtMs: Long,
        previousRejectedBpm: Double?,
        previousRejectedAtMs: Long,
        previousRejectedReason: String?,
        currentRejectionReason: String
    ): Boolean {
        val rejectedBpm = previousRejectedBpm
            ?.takeIf { isPlausibleHeartRateBpm(it) }
            ?: return false
        if (previousRejectedReason !in ABRUPT_HR_REJECTION_REASONS) return false
        if (currentRejectionReason !in ABRUPT_HR_REJECTION_REASONS) return false
        if (previousRejectedAtMs <= previousAcceptedAtMs || atMs <= previousRejectedAtMs) return false
        val elapsedSinceRejectedMs = atMs - previousRejectedAtMs
        if (elapsedSinceRejectedMs !in 1L..ABRUPT_HR_CORROBORATION_WINDOW_MS) return false
        return abs(bpm - rejectedBpm) <= ABRUPT_HR_CORROBORATION_DELTA_BPM
    }

    fun dailyMetricRatePerMinute(
        currentValue: Double,
        atMs: Long,
        previousValue: Double?,
        previousAtMs: Long,
        maxPerMinute: Double = Double.POSITIVE_INFINITY
    ): MetricRate? {
        if (!currentValue.isFinite() || previousValue == null || !previousValue.isFinite()) return null
        if (atMs <= 0L || previousAtMs <= 0L || atMs <= previousAtMs) return null
        val elapsedMs = atMs - previousAtMs
        if (elapsedMs !in MIN_DAILY_METRIC_RATE_WINDOW_MS..MAX_DAILY_METRIC_RATE_WINDOW_MS) return null
        val delta = currentValue - previousValue
        if (delta < 0.0 || !delta.isFinite()) return null
        val perMinute = delta / (elapsedMs / 60_000.0)
        if (!perMinute.isFinite()) return null
        if (maxPerMinute.isFinite() && perMinute > maxPerMinute) return null
        return MetricRate(
            delta = delta,
            windowMs = elapsedMs,
            perMinute = perMinute
        )
    }

    fun isDailyMetricRateAboveMax(
        currentValue: Double,
        atMs: Long,
        previousValue: Double?,
        previousAtMs: Long,
        maxPerMinute: Double
    ): Boolean {
        if (!maxPerMinute.isFinite()) return false
        val uncapped = dailyMetricRatePerMinute(
            currentValue = currentValue,
            atMs = atMs,
            previousValue = previousValue,
            previousAtMs = previousAtMs,
            maxPerMinute = Double.POSITIVE_INFINITY
        ) ?: return false
        return uncapped.perMinute > maxPerMinute
    }

    fun isMovementActive(
        stepsPerMin: Double?,
        distanceMPerMin: Double?,
        caloriesPerMin: Double? = null,
        activityState: String?
    ): Boolean {
        if (stepsPerMin != null &&
            stepsPerMin.isFinite() &&
            stepsPerMin in MOVEMENT_STEPS_PER_MIN..MAX_DAILY_STEPS_PER_MIN
        ) return true
        if (distanceMPerMin != null &&
            distanceMPerMin.isFinite() &&
            distanceMPerMin in MOVEMENT_DISTANCE_M_PER_MIN..MAX_DAILY_DISTANCE_M_PER_MIN
        ) return true
        if (caloriesPerMin != null &&
            caloriesPerMin.isFinite() &&
            caloriesPerMin in MOVEMENT_CALORIES_PER_MIN..MAX_DAILY_CALORIES_PER_MIN
        ) return true
        val state = activityState.orEmpty().uppercase(Locale.US)
        if (state.isBlank()) return false
        if (
            state.contains("PASSIVE") ||
            state.contains("ASLEEP") ||
            state.contains("STILL") ||
            state.contains("UNKNOWN")
        ) return false
        return state.contains("WALK") ||
            state.contains("RUN") ||
            state.contains("BIK") ||
            state.contains("CYCL") ||
            state.contains("EXERCISE")
    }

    fun heartRateSummary(samples: List<HeartRateSample>, nowMs: Long): HeartRateSummary {
        val recent = samples
            .filter { it.atMs > 0L && isPlausibleHeartRateBpm(it.bpm) && nowMs - it.atMs in 0L..HEART_RATE_SUMMARY_WINDOW_MS }
            .associateBy { it.atMs }
            .values
            .sortedBy { it.atMs }
        val oneMinute = recent.filter { nowMs - it.atMs <= HEART_RATE_FAST_WINDOW_MS }
        val fiveMinute = recent
        return HeartRateSummary(
            avg1mBpm = oneMinute.averageBpm(),
            avg5mBpm = fiveMinute.averageBpm(),
            trendBpmPerMin = fiveMinute.trendBpmPerMin(),
            samples1m = oneMinute.size,
            samples5m = fiveMinute.size
        )
    }

    fun hrvRmssdSummary(samples: List<HrvRmssdSample>, nowMs: Long): HrvRmssdSummary {
        val recent = samples
            .filter { it.atMs > 0L && isPlausibleHrvRmssdMs(it.rmssdMs) && nowMs - it.atMs in 0L..HRV_SUMMARY_WINDOW_MS }
            .associateBy { it.atMs }
            .values
            .sortedBy { it.atMs }
        val oneMinute = recent.filter { nowMs - it.atMs <= HRV_FAST_WINDOW_MS }
        val fiveMinute = recent
        return HrvRmssdSummary(
            avg1mMs = oneMinute.averageRmssdMs(),
            avg5mMs = fiveMinute.averageRmssdMs(),
            trendMsPerMin = fiveMinute.trendRmssdMsPerMin(),
            samples1m = oneMinute.size,
            samples5m = fiveMinute.size
        )
    }

    fun acceptedRollingHeartRateAvg1mBpmOrNull(avgBpm: Double?, samples1m: Int): Double? {
        return acceptedHeartRateBpmOrNull(avgBpm).takeIf { samples1m > 0 }
    }

    fun acceptedRollingHeartRateAvg5mBpmOrNull(avgBpm: Double?, samples5m: Int): Double? {
        return acceptedHeartRateBpmOrNull(avgBpm).takeIf { samples5m > 0 }
    }

    fun acceptedRollingHeartRateTrendBpmPerMinOrNull(trend: Double?, samples5m: Int): Double? {
        if (samples5m < MIN_TREND_SAMPLES) return null
        return trend?.takeIf {
            it.isFinite() &&
                it in -MAX_HEART_RATE_TREND_BPM_PER_MIN..MAX_HEART_RATE_TREND_BPM_PER_MIN
        }
    }

    fun acceptedRollingHrvAvg1mMsOrNull(avgMs: Double?, samples1m: Int): Double? {
        return acceptedHrvRmssdMsOrNull(avgMs).takeIf { samples1m > 0 }
    }

    fun acceptedRollingHrvAvg5mMsOrNull(avgMs: Double?, samples5m: Int): Double? {
        return acceptedHrvRmssdMsOrNull(avgMs).takeIf { samples5m > 0 }
    }

    fun acceptedRollingHrvTrendMsPerMinOrNull(trend: Double?, samples5m: Int): Double? {
        if (samples5m < MIN_TREND_SAMPLES) return null
        return trend?.takeIf {
            it.isFinite() &&
                it in -MAX_HRV_TREND_MS_PER_MIN..MAX_HRV_TREND_MS_PER_MIN
        }
    }

    fun hrvRecentDropPctOrNull(rmssdMs: Double?, avg5mMs: Double?, samples5m: Int): Double? {
        if (samples5m < MIN_HRV_RECENT_DROP_SAMPLES) return null
        val current = acceptedHrvRmssdMsOrNull(rmssdMs) ?: return null
        val recentReference = acceptedRollingHrvAvg5mMsOrNull(avg5mMs, samples5m)
            ?.takeIf { it >= MIN_HRV_RECENT_DROP_REFERENCE_MS }
            ?: return null
        val dropPct = ((recentReference - current) / recentReference) * 100.0
        return dropPct.takeIf { it.isFinite() && it >= MIN_HRV_RECENT_DROP_PCT }
    }

    fun heartRateRecentRiseBpmOrNull(bpm: Double?, avg5mBpm: Double?, samples5m: Int): Double? {
        if (samples5m < MIN_HR_RECENT_RISE_SAMPLES) return null
        val current = acceptedHeartRateBpmOrNull(bpm) ?: return null
        val recentReference = acceptedRollingHeartRateAvg5mBpmOrNull(avg5mBpm, samples5m) ?: return null
        val riseBpm = current - recentReference
        return riseBpm.takeIf { it.isFinite() && it >= MIN_HR_RECENT_RISE_BPM }
    }

    fun isPlausibleHrvRmssdMs(rmssdMs: Double): Boolean {
        return rmssdMs.isFinite() && rmssdMs in MIN_PLAUSIBLE_RMSSD_MS..MAX_PLAUSIBLE_RMSSD_MS
    }

    fun acceptedEdaSkinConductanceUsOrNull(skinConductanceUs: Double?): Double? {
        return skinConductanceUs
            ?.takeIf { it.isFinite() && it in MIN_PLAUSIBLE_EDA_SKIN_CONDUCTANCE_US..MAX_PLAUSIBLE_EDA_SKIN_CONDUCTANCE_US }
    }

    fun stressEstimate(input: StressInput): StressEstimate {
        val heartRateSampleQualityAllowsAccepted = sampleQualityAllowsAcceptedCurrentSample(
            input.heartRateSampleQuality
        )
        val hrvSampleQualityAllowsAccepted = sampleQualityAllowsAcceptedCurrentSample(input.hrvSampleQuality)
        val edaSampleQualityAllowsAccepted = sampleQualityAllowsAcceptedCurrentSample(input.edaSampleQuality)
        val heartRateBpm = acceptedHeartRateBpmOrNull(input.heartRateBpm)
            ?.takeIf { heartRateSampleQualityAllowsAccepted }
        val heartRateBaselineBpm = acceptedHeartRateBpmOrNull(input.heartRateBaselineBpm)
        val heartRateAvg1mBpm = acceptedRollingHeartRateAvg1mBpmOrNull(
            input.heartRateAvg1mBpm,
            input.heartRateSamples1m
        ).takeIf { heartRateSampleQualityAllowsAccepted }
        val heartRateAvg5mBpm = acceptedRollingHeartRateAvg5mBpmOrNull(
            input.heartRateAvg5mBpm,
            input.heartRateSamples5m
        ).takeIf { heartRateSampleQualityAllowsAccepted }
        val heartRateTrendBpmPerMin = acceptedRollingHeartRateTrendBpmPerMinOrNull(
            input.heartRateTrendBpmPerMin,
            input.heartRateSamples5m
        ).takeIf { heartRateSampleQualityAllowsAccepted }
        val heartRateRecentRiseBpm = heartRateRecentRiseBpmOrNull(
            bpm = heartRateBpm,
            avg5mBpm = heartRateAvg5mBpm,
            samples5m = input.heartRateSamples5m
        )
        val hrvHasEvidenceProvenance = hasHrvEvidenceProvenance(
            hrvAvailable = input.hrvAvailable,
            hrvSource = input.hrvSource
        )
        val hrvRmssdMs = acceptedHrvRmssdMsOrNull(input.hrvRmssdMs)
            ?.takeIf { hrvHasEvidenceProvenance && hrvSampleQualityAllowsAccepted }
        val hrvBaselineRmssdMs = acceptedHrvRmssdMsOrNull(input.hrvBaselineRmssdMs)
        val hrvAvg1mMs = acceptedRollingHrvAvg1mMsOrNull(input.hrvAvg1mMs, input.hrvSamples1m)
            .takeIf { hrvSampleQualityAllowsAccepted }
        val hrvAvg5mMs = acceptedRollingHrvAvg5mMsOrNull(input.hrvAvg5mMs, input.hrvSamples5m)
            .takeIf { hrvSampleQualityAllowsAccepted }
        val hrvTrendMsPerMin = acceptedRollingHrvTrendMsPerMinOrNull(
            input.hrvTrendMsPerMin,
            input.hrvSamples5m
        ).takeIf { hrvSampleQualityAllowsAccepted }
        val hrvRecentDropPct = hrvRecentDropPctOrNull(
            rmssdMs = hrvRmssdMs,
            avg5mMs = hrvAvg5mMs,
            samples5m = input.hrvSamples5m
        )
        val hrTimestampFresh = hasHeartRateEvidenceProvenance(
            heartRateAvailable = input.heartRateAvailable,
            heartRateSource = input.heartRateSource
        ) &&
            input.heartRateBpm != null &&
            HealthSignalFreshness.isHeartRateFresh(input.heartRateAtMs, input.nowMs)
        val hrSampleQualityRejected = hrTimestampFresh &&
            !heartRateSampleQualityAllowsAccepted &&
            input.heartRateSampleQuality != null
        val hrFresh = hrTimestampFresh && heartRateBpm != null
        val hrSourceMissingFresh = hrFresh && input.heartRateSource.isNullOrBlank()
        val hrValueRejected = hrTimestampFresh && heartRateSampleQualityAllowsAccepted && heartRateBpm == null
        val hrvTimestampFresh = hrvHasEvidenceProvenance &&
            input.hrvRmssdMs != null &&
            HealthSignalFreshness.isHrvFresh(input.hrvAtMs, input.nowMs)
        val hrvSourceMissingFresh = !hrvHasEvidenceProvenance &&
            input.hrvAvailable &&
            input.hrvSource.isNullOrBlank() &&
            input.hrvRmssdMs != null &&
            HealthSignalFreshness.isHrvFresh(input.hrvAtMs, input.nowMs)
        val hrvSampleQualityRejected = hrvTimestampFresh &&
            !hrvSampleQualityAllowsAccepted &&
            input.hrvSampleQuality != null
        val hrvValueRejected = hrvTimestampFresh && hrvSampleQualityAllowsAccepted && hrvRmssdMs == null
        val hrvQualityUsableForStress = isHrvSampleQualityUsableForStress(input.hrvQuality)
        val hrvFresh = hrvTimestampFresh && hrvRmssdMs != null && hrvQualityUsableForStress
        val hrvLookbackWeight = hrvStressLookbackWeight(
            atMs = input.hrvAtMs,
            nowMs = input.nowMs,
            qualityUsable = hrvQualityUsableForStress,
            hrvRmssdMs = hrvRmssdMs
        )
        val hrvLookbackEvidence = !hrvFresh && hrvLookbackWeight > 0.0
        val hrvEvidenceForStress = hrvFresh || hrvLookbackEvidence
        val hrvQualityRejected = hrvTimestampFresh &&
            hrvSampleQualityAllowsAccepted &&
            hrvRmssdMs != null &&
            !hrvQualityUsableForStress
        val edaHasEvidenceProvenance = hasEdaEvidenceProvenance(
            edaAvailable = input.edaAvailable,
            edaSource = input.edaSource
        )
        val edaSkinConductanceUs = acceptedEdaSkinConductanceUsOrNull(input.edaSkinConductanceUs)
            ?.takeIf { edaHasEvidenceProvenance && edaSampleQualityAllowsAccepted }
        val edaTimestampFresh = edaHasEvidenceProvenance &&
            input.edaSkinConductanceUs != null &&
            HealthSignalFreshness.isEdaFresh(input.edaAtMs, input.nowMs)
        val edaFresh = edaTimestampFresh && edaSkinConductanceUs != null
        val edaSampleQualityRejected = edaTimestampFresh &&
            !edaSampleQualityAllowsAccepted &&
            input.edaSampleQuality != null
        val edaValueRejected = edaTimestampFresh &&
            edaSampleQualityAllowsAccepted &&
            edaSkinConductanceUs == null
        val currentEvidenceAtMs = stressCurrentEvidenceAtMs(
            input = input,
            hrTimestampFresh = hrTimestampFresh,
            hrFresh = hrFresh,
            hrvFresh = hrvFresh,
            hrvTimestampFresh = hrvTimestampFresh,
            edaFresh = edaFresh,
            edaTimestampFresh = edaTimestampFresh
        )
        val hrvQualityWeight = hrvQualityWeight(input.hrvQuality)
        val exerciseContext = input.hasFreshExerciseContext()
        val movementContext = input.hasFreshMovementContext()
        val hrvStressQualityWeight = hrvQualityWeight * hrvLookbackWeight

        val hrScore = if (hrFresh) {
            heartRateStress(
                bpm = heartRateBpm!!,
                avg1mBpm = heartRateAvg1mBpm,
                avg5mBpm = heartRateAvg5mBpm,
                trendBpmPerMin = heartRateTrendBpmPerMin,
                baseline = heartRateBaselineBpm,
                samples5m = input.heartRateSamples5m
            )
        } else null
        val hrvStressResult = if (hrvEvidenceForStress) {
            hrvStress(
                rmssdMs = hrvRmssdMs!!,
                avg1mMs = hrvAvg1mMs,
                avg5mMs = hrvAvg5mMs,
                trendMsPerMin = hrvTrendMsPerMin,
                sdnnMs = input.hrvSdnnMs,
                pnn50Pct = input.hrvPnn50Pct,
                baseline = hrvBaselineRmssdMs,
                samples5m = input.hrvSamples5m
            )
        } else null
        val hrvScore = hrvStressResult?.score
        val edaScore = if (edaFresh) edaStress(edaSkinConductanceUs!!) else null
        val signalAlignment = if (hrvLookbackEvidence) {
            null
        } else {
            stressSignalAlignment(
                hrScore = hrScore,
                hrvScore = hrvScore,
                heartRateAtMs = input.heartRateAtMs,
                hrvAtMs = input.hrvAtMs
            )
        }
        val hrBaselineMaturity = baselineMaturity(input.heartRateBaselineSamples, heartRateBaselineBpm != null)
        val hrvBaselineMaturity = baselineMaturity(input.hrvBaselineSamples, hrvBaselineRmssdMs != null)
        val hasRollingHr = heartRateAvg5mBpm != null
        val hasRollingHrv = hrvAvg5mMs != null
        val hasSustainedHrFallbackWindow = input.heartRateSamples1m >= MIN_HR_ONLY_FALLBACK_1M_SAMPLES &&
            input.heartRateSamples5m >= MIN_TREND_SAMPLES
        val hasSustainedHrvFallbackWindow = input.hrvSamples1m >= MIN_HRV_ONLY_FALLBACK_1M_SAMPLES &&
            input.hrvSamples5m >= MIN_TREND_SAMPLES
        val hrWeight = 0.28 + (0.08 * hrBaselineMaturity)
        val hrvWeight = (0.54 + (0.12 * hrvBaselineMaturity)) * hrvStressQualityWeight
        val edaWeight = if (edaScore != null) EDA_CORROBORATION_WEIGHT else 0.0
        val hrOnlyFallback = !exerciseContext &&
            !movementContext &&
            hrOnlyFallbackEligible(
                hrFresh = hrFresh,
                hrvFresh = hrvFresh,
                hasSustainedWindow = hasSustainedHrFallbackWindow,
                hrScore = hrScore,
                hrBaselineMaturity = hrBaselineMaturity,
                heartRateAvg1mBpm = heartRateAvg1mBpm,
                heartRateAvg5mBpm = heartRateAvg5mBpm,
                heartRateBaselineBpm = heartRateBaselineBpm
            )
        val hrvOnlyFallback = !exerciseContext &&
            !movementContext &&
            hrvOnlyFallbackEligible(
                hrFresh = hrFresh,
                hrvFresh = hrvFresh,
                hasSustainedWindow = hasSustainedHrvFallbackWindow,
                hrvScore = hrvScore,
                hrvAvg1mMs = hrvAvg1mMs,
                hrvAvg5mMs = hrvAvg5mMs,
                hrvBaselineRmssdMs = hrvBaselineRmssdMs,
                hrvBaselineMaturity = hrvBaselineMaturity,
                hrvQualityWeight = hrvQualityWeight
            )

        val drivers = stressDrivers(
            input = input,
            hrFresh = hrFresh,
            hrvFresh = hrvFresh,
            hrvLookbackEvidence = hrvLookbackEvidence,
            hrScore = hrScore,
            hrvScore = hrvScore,
            exerciseContext = exerciseContext,
            movementContext = movementContext,
            hrValueRejected = hrValueRejected,
            hrSampleQualityRejected = hrSampleQualityRejected,
            hrvValueRejected = hrvValueRejected,
            hrvSampleQualityRejected = hrvSampleQualityRejected,
            hrvQualityRejected = hrvQualityRejected,
            edaFresh = edaFresh,
            edaScore = edaScore,
            edaValueRejected = edaValueRejected,
            edaSampleQualityRejected = edaSampleQualityRejected,
            hrSourceMissingFresh = hrSourceMissingFresh,
            hrvSourceMissingFresh = hrvSourceMissingFresh,
            hrOnlyFallback = hrOnlyFallback,
            hrvOnlyFallback = hrvOnlyFallback,
            signalAlignment = signalAlignment?.label
        )
        val primaryDriver = StressInsightSummary.fromComponents(
            drivers = drivers,
            heartRateScore = hrScore,
            hrvScore = hrvScore,
            edaScore = edaScore,
            heartRateWeight = hrWeight,
            hrvWeight = hrvWeight,
            edaWeight = edaWeight,
            hrOnlyFallback = hrOnlyFallback,
            hrvOnlyFallback = hrvOnlyFallback
        ).primaryDriver
        val confidence = confidence(
            hrFresh = hrFresh,
            hrvFresh = hrvFresh,
            hrvQualityWeight = hrvStressQualityWeight,
            hrBaselineMaturity = hrBaselineMaturity,
            hrvBaselineMaturity = hrvBaselineMaturity,
            hasRollingHr = hasRollingHr,
            hasRollingHrv = hasRollingHrv,
            hrvAvailable = input.hrvAvailable,
            edaFresh = edaFresh,
            hrOnlyFallback = hrOnlyFallback,
            hrvOnlyFallback = hrvOnlyFallback,
            hrvLookbackEvidence = hrvLookbackEvidence,
            hasRecentHeartRateRise = heartRateRecentRiseBpm != null,
            hasRecentHrvDrop = hrvRecentDropPct != null,
            signalAlignmentAdjustment = signalAlignment?.confidenceAdjustment ?: 0.0,
            signalAlignment = signalAlignment?.label
        )
        val weighted = weightedAverage(
            WeightedScore(hrvScore, hrvWeight),
            WeightedScore(hrScore, hrWeight),
            WeightedScore(edaScore, edaWeight)
        )
        val score = weighted?.roundToInt()?.coerceIn(0, 100)
        val scoreEvidenceAtMs = stressScoreEvidenceAtMs(
            input = input,
            hrScore = hrScore,
            hrvScore = hrvScore,
            edaScore = edaScore
        )
        val level = stressLevel(score, confidence)
        if (exerciseContext) {
            return StressEstimate(
                score = score,
                level = level,
                confidence = if (score != null) confidence else 0.0,
                shortText = stressShortText(score, level, confidence),
                label = score?.let { stressLabel(it, level, confidence) } ?: "Stress unavailable during exercise",
                drivers = drivers,
                evidenceAtMs = if (score != null) scoreEvidenceAtMs else currentEvidenceAtMs,
                heartRateScore = hrScore,
                hrvScore = hrvScore,
                edaScore = edaScore,
                heartRateWeight = hrWeight,
                hrvWeight = hrvWeight,
                edaWeight = edaWeight,
                heartRateBaselineMaturity = hrBaselineMaturity,
                hrvBaselineMaturity = hrvBaselineMaturity,
                hrvQualityWeight = hrvQualityWeight,
                hrvDiagnosticAdjustment = hrvStressResult?.diagnosticAdjustment,
                hrOnlyFallback = hrOnlyFallback,
                hrvOnlyFallback = hrvOnlyFallback,
                primaryDriver = primaryDriver,
                signalAlignment = signalAlignment?.label,
                signalConfidenceAdjustment = signalAlignment?.confidenceAdjustment,
                signalSkewMs = signalAlignment?.skewMs
            )
        }
        if (movementContext) {
            return StressEstimate(
                score = score,
                level = level,
                confidence = if (score != null) confidence else 0.0,
                shortText = stressShortText(score, level, confidence),
                label = score?.let { stressLabel(it, level, confidence) } ?: "Stress unavailable during movement",
                drivers = drivers,
                evidenceAtMs = if (score != null) scoreEvidenceAtMs else currentEvidenceAtMs,
                heartRateScore = hrScore,
                hrvScore = hrvScore,
                edaScore = edaScore,
                heartRateWeight = hrWeight,
                hrvWeight = hrvWeight,
                edaWeight = edaWeight,
                heartRateBaselineMaturity = hrBaselineMaturity,
                hrvBaselineMaturity = hrvBaselineMaturity,
                hrvQualityWeight = hrvQualityWeight,
                hrvDiagnosticAdjustment = hrvStressResult?.diagnosticAdjustment,
                hrOnlyFallback = hrOnlyFallback,
                hrvOnlyFallback = hrvOnlyFallback,
                primaryDriver = primaryDriver,
                signalAlignment = signalAlignment?.label,
                signalConfidenceAdjustment = signalAlignment?.confidenceAdjustment,
                signalSkewMs = signalAlignment?.skewMs
            )
        }

        return StressEstimate(
            score = score,
            level = level,
            confidence = confidence,
            shortText = stressShortText(score, level, confidence),
            label = stressLabel(score, level, confidence),
            drivers = drivers,
            evidenceAtMs = if (score != null) scoreEvidenceAtMs else currentEvidenceAtMs,
            heartRateScore = hrScore,
            hrvScore = hrvScore,
            edaScore = edaScore,
            heartRateWeight = hrWeight,
            hrvWeight = hrvWeight,
            edaWeight = edaWeight,
            heartRateBaselineMaturity = hrBaselineMaturity,
            hrvBaselineMaturity = hrvBaselineMaturity,
            hrvQualityWeight = hrvQualityWeight,
            hrvDiagnosticAdjustment = hrvStressResult?.diagnosticAdjustment,
            hrOnlyFallback = hrOnlyFallback,
            hrvOnlyFallback = hrvOnlyFallback,
            primaryDriver = primaryDriver,
            signalAlignment = signalAlignment?.label,
            signalConfidenceAdjustment = signalAlignment?.confidenceAdjustment,
            signalSkewMs = signalAlignment?.skewMs
        )
    }

    private fun stressScoreEvidenceAtMs(
        input: StressInput,
        hrScore: Double?,
        hrvScore: Double?,
        edaScore: Double?
    ): Long {
        return maxOf(
            if (hrScore != null) input.heartRateAtMs else 0L,
            if (hrvScore != null) input.hrvAtMs else 0L,
            if (edaScore != null) input.edaAtMs else 0L
        )
    }

    private fun stressCurrentEvidenceAtMs(
        input: StressInput,
        hrTimestampFresh: Boolean,
        hrFresh: Boolean,
        hrvFresh: Boolean,
        hrvTimestampFresh: Boolean,
        edaFresh: Boolean,
        edaTimestampFresh: Boolean
    ): Long {
        val movementRateAtMs = HealthSignalFreshness.movementRateContextAtMs(
            stepsPerMin = input.stepsPerMin,
            stepsPerMinAtMs = input.stepsPerMinAtMs,
            distanceMPerMin = input.distanceMPerMin,
            distanceMPerMinAtMs = input.distanceMPerMinAtMs,
            caloriesPerMin = input.caloriesPerMin,
            caloriesPerMinAtMs = input.caloriesPerMinAtMs,
            nowMs = input.nowMs
        )
        val movementActivityAtMs = input.activityAtMs.takeIf {
            input.activityState.orEmpty().uppercase(Locale.US).let { state ->
                !state.contains("EXERCISE") &&
                    HealthSignalFreshness.isMovementContextFresh(input.activityAtMs, input.nowMs) &&
                    isMovementActive(
                        stepsPerMin = null,
                        distanceMPerMin = null,
                        caloriesPerMin = null,
                        activityState = state
                    )
            }
        } ?: 0L
        val summaryMovementAtMs = input.summaryMovementContextAtMs()
        val exerciseAtMs = input.activityAtMs.takeIf {
            HealthSignalFreshness.isExerciseContextFresh(input.activityAtMs, input.nowMs) &&
                (
                    !input.exerciseType.isNullOrBlank() ||
                        input.activityState.orEmpty().uppercase(Locale.US).contains("EXERCISE") ||
                        ExercisePresentation.isBikingActivityState(input.activityState)
                    )
        } ?: 0L
        return maxOf(
            if (hrFresh || hrTimestampFresh) input.heartRateAtMs else 0L,
            input.freshHeartRateAvailabilityDiagnosticAtMs(),
            if (hrvFresh || hrvTimestampFresh) input.hrvAtMs else 0L,
            input.freshRejectedHrvAtMs(),
            input.freshHrvAvailabilityDiagnosticAtMs(),
            if (edaFresh || edaTimestampFresh) input.edaAtMs else 0L,
            input.freshEdaAvailabilityDiagnosticAtMs(),
            movementRateAtMs,
            movementActivityAtMs,
            summaryMovementAtMs,
            exerciseAtMs
        )
    }

    private fun heartRateStress(
        bpm: Double,
        avg1mBpm: Double?,
        avg5mBpm: Double?,
        trendBpmPerMin: Double?,
        baseline: Double?,
        samples5m: Int
    ): Double {
        val reference = baseline ?: DEFAULT_RESTING_HR_BPM
        val latestStress = heartRateDeltaStress(bpm, reference)
        val fastStress = avg1mBpm?.let { heartRateDeltaStress(it, reference) }
        val sustainedStress = avg5mBpm?.let { heartRateDeltaStress(it, reference) }
        val recentRiseStress = heartRateRecentRiseStress(
            bpm = bpm,
            avg1mBpm = avg1mBpm,
            avg5mBpm = avg5mBpm,
            samples5m = samples5m
        )
        val primary = maxOf(
            latestStress,
            fastStress ?: 0.0,
            sustainedStress?.let { it * 0.96 } ?: 0.0,
            recentRiseStress
        )
        val trendBoost = when {
            trendBpmPerMin == null -> 0.0
            trendBpmPerMin >= 8.0 -> 12.0
            trendBpmPerMin >= 4.0 -> 7.0
            trendBpmPerMin <= -6.0 -> -7.0
            trendBpmPerMin <= -3.0 -> -4.0
            else -> 0.0
        }
        return (primary + trendBoost).coerceIn(0.0, 100.0)
    }

    private fun heartRateDeltaStress(bpm: Double, reference: Double): Double {
        val delta = bpm - reference
        return ((delta + 8.0) / 44.0 * 100.0).coerceIn(0.0, 100.0)
    }

    private fun heartRateRecentRiseStress(
        bpm: Double,
        avg1mBpm: Double?,
        avg5mBpm: Double?,
        samples5m: Int
    ): Double {
        val currentRiseBpm = heartRateRecentRiseBpmOrNull(
            bpm = bpm,
            avg5mBpm = avg5mBpm,
            samples5m = samples5m
        ) ?: 0.0
        val oneMinuteRiseBpm = heartRateRecentRiseBpmOrNull(
            bpm = avg1mBpm,
            avg5mBpm = avg5mBpm,
            samples5m = samples5m
        ) ?: 0.0
        val riseBpm = maxOf(currentRiseBpm, oneMinuteRiseBpm)
        if (riseBpm <= 0.0) return 0.0
        val normalized = ((riseBpm - MIN_HR_RECENT_RISE_BPM) / HR_RECENT_RISE_STRESS_SPAN_BPM)
            .coerceIn(0.0, 1.0)
        return HR_RECENT_RISE_MIN_STRESS + (normalized * (HR_RECENT_RISE_MAX_STRESS - HR_RECENT_RISE_MIN_STRESS))
    }

    private fun hrvStress(
        rmssdMs: Double,
        avg1mMs: Double?,
        avg5mMs: Double?,
        trendMsPerMin: Double?,
        sdnnMs: Double?,
        pnn50Pct: Double?,
        baseline: Double?,
        samples5m: Int
    ): HrvStressResult {
        val latestStress = hrvRmssdStress(rmssdMs, baseline)
        val fastStress = avg1mMs?.let { hrvRmssdStress(it, baseline) }
        val sustainedStress = avg5mMs?.let { hrvRmssdStress(it, baseline) }
        val recentDropStress = hrvRecentDropStress(
            rmssdMs = rmssdMs,
            avg1mMs = avg1mMs,
            avg5mMs = avg5mMs,
            samples5m = samples5m
        )
        val primary = maxOf(
            latestStress,
            fastStress ?: 0.0,
            sustainedStress?.let { it * 0.96 } ?: 0.0,
            recentDropStress
        )
        val trendBoost = when {
            trendMsPerMin == null -> 0.0
            trendMsPerMin <= -6.0 -> 10.0
            trendMsPerMin <= -3.0 -> 6.0
            trendMsPerMin >= 6.0 -> -7.0
            trendMsPerMin >= 3.0 -> -4.0
            else -> 0.0
        }
        val diagnosticAdjustment = hrvDiagnosticStressAdjustment(sdnnMs, pnn50Pct)
        return HrvStressResult(
            score = (primary + trendBoost + diagnosticAdjustment).coerceIn(0.0, 100.0),
            diagnosticAdjustment = diagnosticAdjustment
        )
    }

    private fun hrvDiagnosticStressAdjustment(sdnnMs: Double?, pnn50Pct: Double?): Double {
        val sdnnAdjustment = sdnnMs
            ?.takeIf { it.isFinite() && it >= 0.0 }
            ?.let {
                when {
                    it < 20.0 -> 6.0
                    it < 30.0 -> 3.0
                    it >= 80.0 -> -5.0
                    else -> 0.0
                }
            }
            ?: 0.0
        val pnn50Adjustment = pnn50Pct
            ?.takeIf { it.isFinite() && it in 0.0..100.0 }
            ?.let {
                when {
                    it <= 3.0 -> 8.0
                    it <= 8.0 -> 5.0
                    it >= 40.0 -> -6.0
                    it >= 25.0 -> -3.0
                    else -> 0.0
                }
            }
            ?: 0.0
        return (sdnnAdjustment + pnn50Adjustment).coerceIn(-10.0, 10.0)
    }

    private fun hrvRecentDropStress(
        rmssdMs: Double,
        avg1mMs: Double?,
        avg5mMs: Double?,
        samples5m: Int
    ): Double {
        val currentDropPct = hrvRecentDropPctOrNull(
            rmssdMs = rmssdMs,
            avg5mMs = avg5mMs,
            samples5m = samples5m
        ) ?: 0.0
        val oneMinuteDropPct = hrvRecentDropPctOrNull(
            rmssdMs = avg1mMs,
            avg5mMs = avg5mMs,
            samples5m = samples5m
        ) ?: 0.0
        val dropPct = maxOf(currentDropPct, oneMinuteDropPct)
        if (dropPct <= 0.0) return 0.0
        return ((dropPct - MIN_HRV_RECENT_DROP_PCT) / HRV_RECENT_DROP_STRESS_SPAN_PCT * HRV_RECENT_DROP_MAX_STRESS)
            .coerceIn(0.0, HRV_RECENT_DROP_MAX_STRESS)
    }

    private fun hrvRmssdStress(rmssdMs: Double, baseline: Double?): Double {
        val bounded = rmssdMs.coerceAtLeast(1.0)
        if (baseline == null) {
            return when {
                bounded < 15.0 -> 88.0
                bounded < 25.0 -> 68.0
                bounded < 40.0 -> 45.0
                bounded < 70.0 -> 24.0
                else -> 12.0
            }
        }

        val baselineBounded = baseline.coerceAtLeast(1.0)
        val lnDrop = ln(baselineBounded) - ln(bounded)
        return ((lnDrop + 0.12) / 0.72 * 100.0).coerceIn(0.0, 100.0)
    }

    private fun edaStress(skinConductanceUs: Double): Double {
        return when {
            skinConductanceUs < 0.15 -> 8.0
            skinConductanceUs < 0.50 -> 18.0
            skinConductanceUs < 1.50 -> 32.0
            skinConductanceUs < 3.50 -> 48.0
            skinConductanceUs < 7.50 -> 62.0
            skinConductanceUs < 15.0 -> 74.0
            else -> 84.0
        }
    }

    private fun weightedAverage(vararg scores: WeightedScore): Double? {
        val present = scores.filter { it.score != null && it.weight > 0.0 }
        if (present.isEmpty()) return null
        val totalWeight = present.sumOf { it.weight }
        return present.sumOf { it.score!! * it.weight } / totalWeight
    }

    private fun confidence(
        hrFresh: Boolean,
        hrvFresh: Boolean,
        hrvQualityWeight: Double,
        hrBaselineMaturity: Double,
        hrvBaselineMaturity: Double,
        hasRollingHr: Boolean,
        hasRollingHrv: Boolean,
        hrvAvailable: Boolean,
        edaFresh: Boolean,
        hrOnlyFallback: Boolean,
        hrvOnlyFallback: Boolean,
        hrvLookbackEvidence: Boolean,
        hasRecentHeartRateRise: Boolean,
        hasRecentHrvDrop: Boolean,
        signalAlignmentAdjustment: Double,
        signalAlignment: String?
    ): Double {
        var confidence = 0.0
        if (hrFresh) confidence += 0.20 + (0.12 * hrBaselineMaturity)
        if (hrFresh && hasRollingHr) confidence += 0.08
        if (hrFresh && hasRecentHeartRateRise) confidence += 0.03
        if (hrvFresh) confidence += (0.34 + (0.16 * hrvBaselineMaturity)) * hrvQualityWeight
        if (hrvFresh && hasRollingHrv) confidence += 0.04 * hrvQualityWeight
        if (hrvFresh && hasRecentHrvDrop) confidence += 0.04 * hrvQualityWeight
        if (hrvLookbackEvidence) confidence += (0.08 + (0.06 * hrvBaselineMaturity)) * hrvQualityWeight
        if (edaFresh) confidence += 0.04
        if (hrOnlyFallback) confidence += HR_ONLY_FALLBACK_CONFIDENCE_BONUS
        if (hrvOnlyFallback) confidence += HRV_ONLY_FALLBACK_CONFIDENCE_BONUS
        confidence += signalAlignmentAdjustment
        if (!hrvAvailable && hrFresh && !hrOnlyFallback) confidence = confidence.coerceAtMost(0.45)
        if (signalAlignment == STRESS_SIGNAL_TIME_SKEWED_LABEL) {
            confidence = confidence.coerceAtMost(STRESS_SIGNAL_TIME_SKEW_CONFIDENCE_CAP)
        }
        return confidence.coerceIn(0.0, 0.92)
    }

    private fun stressSignalAlignment(
        hrScore: Double?,
        hrvScore: Double?,
        heartRateAtMs: Long,
        hrvAtMs: Long
    ): StressSignalAlignment? {
        if (hrScore == null || hrvScore == null) return null
        val skewMs = stressSignalSkewMs(heartRateAtMs, hrvAtMs)
        if (
            heartRateAtMs <= 0L ||
            hrvAtMs <= 0L ||
            skewMs == null ||
            skewMs > STRESS_SIGNAL_ALIGNMENT_MAX_SKEW_MS
        ) {
            return StressSignalAlignment(
                STRESS_SIGNAL_TIME_SKEWED_LABEL,
                STRESS_SIGNAL_TIME_SKEW_CONFIDENCE_PENALTY,
                skewMs
            )
        }
        val offset = skewMs > STRESS_SIGNAL_ALIGNMENT_IDEAL_SKEW_MS
        if (offset) {
            return StressSignalAlignment(
                STRESS_SIGNAL_TIME_OFFSET_LABEL,
                STRESS_SIGNAL_TIME_OFFSET_CONFIDENCE_PENALTY,
                skewMs
            )
        }

        val delta = abs(hrScore - hrvScore)
        if (delta <= STRESS_SIGNAL_ALIGNED_DELTA) {
            val label = when {
                hrScore >= STRESS_SIGNAL_HIGH_SCORE && hrvScore >= STRESS_SIGNAL_HIGH_SCORE -> "aligned_high"
                hrScore <= STRESS_SIGNAL_LOW_SCORE && hrvScore <= STRESS_SIGNAL_LOW_SCORE -> "aligned_low"
                else -> "aligned_moderate"
            }
            val adjustment = when (label) {
                "aligned_high" -> STRESS_SIGNAL_ALIGNED_HIGH_CONFIDENCE_BONUS
                "aligned_low" -> STRESS_SIGNAL_ALIGNED_LOW_CONFIDENCE_BONUS
                else -> STRESS_SIGNAL_ALIGNED_MODERATE_CONFIDENCE_BONUS
            }
            return StressSignalAlignment(label, adjustment, skewMs)
        }
        if (delta >= STRESS_SIGNAL_MIXED_DELTA) {
            val label = if (hrScore > hrvScore) "mixed_hr_high" else "mixed_hrv_high"
            return StressSignalAlignment(label, STRESS_SIGNAL_MIXED_CONFIDENCE_PENALTY, skewMs)
        }
        return null
    }

    private fun stressSignalSkewMs(heartRateAtMs: Long, hrvAtMs: Long): Long? {
        if (heartRateAtMs <= 0L || hrvAtMs <= 0L) return null
        return abs(heartRateAtMs - hrvAtMs)
    }

    private fun hrOnlyFallbackEligible(
        hrFresh: Boolean,
        hrvFresh: Boolean,
        hasSustainedWindow: Boolean,
        hrScore: Double?,
        hrBaselineMaturity: Double,
        heartRateAvg1mBpm: Double?,
        heartRateAvg5mBpm: Double?,
        heartRateBaselineBpm: Double?
    ): Boolean {
        return hrFresh &&
            !hrvFresh &&
            hasSustainedWindow &&
            hrBaselineMaturity >= 1.0 &&
            (hrScore ?: 0.0) >= HR_ONLY_FALLBACK_MIN_SCORE &&
            hrOnlySustainedRollingSignal(
                heartRateAvg1mBpm = heartRateAvg1mBpm,
                heartRateAvg5mBpm = heartRateAvg5mBpm,
                heartRateBaselineBpm = heartRateBaselineBpm
            )
    }

    private fun hrOnlySustainedRollingSignal(
        heartRateAvg1mBpm: Double?,
        heartRateAvg5mBpm: Double?,
        heartRateBaselineBpm: Double?
    ): Boolean {
        val reference = heartRateBaselineBpm ?: return false
        val oneMinuteStress = heartRateAvg1mBpm?.let { heartRateDeltaStress(it, reference) } ?: return false
        val fiveMinuteStress = heartRateAvg5mBpm?.let { heartRateDeltaStress(it, reference) } ?: return false
        return oneMinuteStress >= HR_ONLY_FALLBACK_MIN_ROLLING_SCORE &&
            fiveMinuteStress >= HR_ONLY_FALLBACK_MIN_ROLLING_SCORE
    }

    private fun hrvOnlyFallbackEligible(
        hrFresh: Boolean,
        hrvFresh: Boolean,
        hasSustainedWindow: Boolean,
        hrvScore: Double?,
        hrvAvg1mMs: Double?,
        hrvAvg5mMs: Double?,
        hrvBaselineRmssdMs: Double?,
        hrvBaselineMaturity: Double,
        hrvQualityWeight: Double
    ): Boolean {
        return !hrFresh &&
            hrvFresh &&
            hasSustainedWindow &&
            hrvBaselineMaturity >= 1.0 &&
            hrvQualityWeight >= HRV_ONLY_FALLBACK_MIN_QUALITY &&
            (hrvScore ?: 0.0) >= HRV_ONLY_FALLBACK_MIN_SCORE &&
            hrvOnlySustainedRollingSignal(
                hrvAvg1mMs = hrvAvg1mMs,
                hrvAvg5mMs = hrvAvg5mMs,
                hrvBaselineRmssdMs = hrvBaselineRmssdMs
            )
    }

    private fun hrvOnlySustainedRollingSignal(
        hrvAvg1mMs: Double?,
        hrvAvg5mMs: Double?,
        hrvBaselineRmssdMs: Double?
    ): Boolean {
        val oneMinuteStress = hrvAvg1mMs?.let { hrvRmssdStress(it, hrvBaselineRmssdMs) } ?: return false
        val fiveMinuteStress = hrvAvg5mMs?.let { hrvRmssdStress(it, hrvBaselineRmssdMs) } ?: return false
        return oneMinuteStress >= HRV_ONLY_FALLBACK_MIN_ROLLING_SCORE &&
            fiveMinuteStress >= HRV_ONLY_FALLBACK_MIN_ROLLING_SCORE
    }

    private fun stressLevel(score: Int?, confidence: Double): String {
        return StressDisplayPolicy.stressLevel(score, confidence)
    }

    private fun stressShortText(score: Int?, level: String, confidence: Double): String {
        return StressDisplayPolicy.stressShortText(score, confidence)
    }

    private fun stressLabel(score: Int?, level: String, confidence: Double): String {
        return StressDisplayPolicy.stressLabel(score, confidence)
    }

    private fun stressDrivers(
        input: StressInput,
        hrFresh: Boolean,
        hrvFresh: Boolean,
        hrvLookbackEvidence: Boolean,
        hrScore: Double?,
        hrvScore: Double?,
        exerciseContext: Boolean,
        movementContext: Boolean,
        hrValueRejected: Boolean,
        hrSampleQualityRejected: Boolean,
        hrvValueRejected: Boolean,
        hrvSampleQualityRejected: Boolean,
        hrvQualityRejected: Boolean,
        edaFresh: Boolean,
        edaScore: Double?,
        edaValueRejected: Boolean,
        edaSampleQualityRejected: Boolean,
        hrSourceMissingFresh: Boolean,
        hrvSourceMissingFresh: Boolean,
        hrOnlyFallback: Boolean,
        hrvOnlyFallback: Boolean,
        signalAlignment: String?
    ): List<String> {
        val drivers = mutableListOf<String>()
        val heartRateSampleQualityAllowsAccepted = sampleQualityAllowsAcceptedCurrentSample(
            input.heartRateSampleQuality
        )
        val hrvSampleQualityAllowsAccepted = sampleQualityAllowsAcceptedCurrentSample(input.hrvSampleQuality)
        val heartRateBpm = acceptedHeartRateBpmOrNull(input.heartRateBpm)
            ?.takeIf { heartRateSampleQualityAllowsAccepted }
        val heartRateBaselineBpm = acceptedHeartRateBpmOrNull(input.heartRateBaselineBpm)
        val heartRateAvg1mBpm = acceptedRollingHeartRateAvg1mBpmOrNull(
            input.heartRateAvg1mBpm,
            input.heartRateSamples1m
        ).takeIf { heartRateSampleQualityAllowsAccepted }
        val heartRateAvg5mBpm = acceptedRollingHeartRateAvg5mBpmOrNull(
            input.heartRateAvg5mBpm,
            input.heartRateSamples5m
        ).takeIf { heartRateSampleQualityAllowsAccepted }
        val heartRateTrendBpmPerMin = acceptedRollingHeartRateTrendBpmPerMinOrNull(
            input.heartRateTrendBpmPerMin,
            input.heartRateSamples5m
        ).takeIf { heartRateSampleQualityAllowsAccepted }
        val heartRateRecentRiseBpm = heartRateRecentRiseBpmOrNull(
            bpm = heartRateBpm,
            avg5mBpm = heartRateAvg5mBpm,
            samples5m = input.heartRateSamples5m
        )
        val hrvHasEvidenceProvenance = hasHrvEvidenceProvenance(
            hrvAvailable = input.hrvAvailable,
            hrvSource = input.hrvSource
        )
        val hrvRmssdMs = acceptedHrvRmssdMsOrNull(input.hrvRmssdMs)
            ?.takeIf { hrvHasEvidenceProvenance && hrvSampleQualityAllowsAccepted }
        val hrvBaselineRmssdMs = acceptedHrvRmssdMsOrNull(input.hrvBaselineRmssdMs)
        val hrvAvg1mMs = acceptedRollingHrvAvg1mMsOrNull(input.hrvAvg1mMs, input.hrvSamples1m)
            .takeIf { hrvSampleQualityAllowsAccepted }
        val hrvAvg5mMs = acceptedRollingHrvAvg5mMsOrNull(input.hrvAvg5mMs, input.hrvSamples5m)
            .takeIf { hrvSampleQualityAllowsAccepted }
        val hrvTrendMsPerMin = acceptedRollingHrvTrendMsPerMinOrNull(
            input.hrvTrendMsPerMin,
            input.hrvSamples5m
        ).takeIf { hrvSampleQualityAllowsAccepted }
        val hrvRecentDropPct = hrvRecentDropPctOrNull(
            rmssdMs = hrvRmssdMs,
            avg5mMs = hrvAvg5mMs,
            samples5m = input.hrvSamples5m
        )
        val edaSkinConductanceUs = acceptedEdaSkinConductanceUsOrNull(input.edaSkinConductanceUs)
            ?.takeIf { sampleQualityAllowsAcceptedCurrentSample(input.edaSampleQuality) }
        if (exerciseContext) {
            drivers += input.exerciseType
                ?.takeIf { it.isNotBlank() }
                ?.let { "exercise_context_${it.toDriverToken()}" }
                ?: input.activityState
                    ?.takeIf(ExercisePresentation::isBikingActivityState)
                    ?.let { "exercise_context_biking" }
                ?: "exercise_context"
        }
        if (movementContext) {
            drivers += "movement_context"
            if (input.summaryMovementContextAtMs() > 0L) {
                drivers += "movement_summary_active"
            }
            input.stepsPerMin
                ?.takeIf {
                    HealthSignalFreshness.movementRateContextAtMs(
                        stepsPerMin = it,
                        stepsPerMinAtMs = input.stepsPerMinAtMs,
                        distanceMPerMin = null,
                        distanceMPerMinAtMs = 0L,
                        caloriesPerMin = null,
                        caloriesPerMinAtMs = 0L,
                        nowMs = input.nowMs
                    ) > 0L
                }
                ?.let { drivers += "steps_per_min_${it.roundToInt()}" }
            input.distanceMPerMin
                ?.takeIf {
                    HealthSignalFreshness.movementRateContextAtMs(
                        stepsPerMin = null,
                        stepsPerMinAtMs = 0L,
                        distanceMPerMin = it,
                        distanceMPerMinAtMs = input.distanceMPerMinAtMs,
                        caloriesPerMin = null,
                        caloriesPerMinAtMs = 0L,
                        nowMs = input.nowMs
                    ) > 0L
                }
                ?.let { drivers += "distance_m_per_min_${it.roundToInt()}" }
            input.caloriesPerMin
                ?.takeIf {
                    HealthSignalFreshness.movementRateContextAtMs(
                        stepsPerMin = null,
                        stepsPerMinAtMs = 0L,
                        distanceMPerMin = null,
                        distanceMPerMinAtMs = 0L,
                        caloriesPerMin = it,
                        caloriesPerMinAtMs = input.caloriesPerMinAtMs,
                        nowMs = input.nowMs
                    ) > 0L
                }
                ?.let { drivers += "calories_per_min_${it.roundToInt()}" }
        }
        if (hrFresh && heartRateBpm != null) {
            val phrase = if (heartRateBaselineBpm != null) {
                val delta = heartRateBpm - heartRateBaselineBpm
                "hr_${if (delta >= 0) "above" else "below"}_baseline_${abs(delta).roundToInt()}bpm"
            } else {
                "hr_recent_${heartRateBpm.roundToInt()}bpm"
            }
            drivers += phrase
            if (heartRateBaselineBpm != null && input.heartRateBaselineSamples in 1 until BASELINE_CONFIDENCE_FULL_SAMPLES) {
                drivers += "hr_baseline_warming_${input.heartRateBaselineSamples}_of_$BASELINE_CONFIDENCE_FULL_SAMPLES"
            }
        }
        if (hrFresh) {
            heartRateAvg1mBpm?.let { drivers += "hr_1m_avg_${it.roundToInt()}bpm" }
            heartRateAvg5mBpm?.let { drivers += "hr_5m_avg_${it.roundToInt()}bpm" }
            heartRateRecentRiseBpm?.let { drivers += "hr_above_recent_${it.roundToInt()}bpm" }
            heartRateTrendBpmPerMin?.let { trend ->
                if (abs(trend) >= 2.0) drivers += "hr_trend_${if (trend >= 0) "up" else "down"}_${abs(trend).roundToInt()}bpm_per_min"
            }
            val hrOnlyCandidate = !hrvFresh &&
                !exerciseContext &&
                !movementContext &&
                baselineMaturity(input.heartRateBaselineSamples, heartRateBaselineBpm != null) >= 1.0 &&
                input.heartRateSamples1m >= MIN_HR_ONLY_FALLBACK_1M_SAMPLES &&
                input.heartRateSamples5m >= MIN_TREND_SAMPLES &&
                (hrScore ?: 0.0) >= HR_ONLY_FALLBACK_MIN_SCORE
            if (
                hrOnlyCandidate &&
                !hrOnlyFallback &&
                !hrOnlySustainedRollingSignal(heartRateAvg1mBpm, heartRateAvg5mBpm, heartRateBaselineBpm)
            ) {
                drivers += "hr_only_not_sustained"
            }
            val hrOnlySparseShortWindow = !hrvFresh &&
                !exerciseContext &&
                !movementContext &&
                baselineMaturity(input.heartRateBaselineSamples, heartRateBaselineBpm != null) >= 1.0 &&
                input.heartRateSamples1m in 1 until MIN_HR_ONLY_FALLBACK_1M_SAMPLES &&
                input.heartRateSamples5m >= MIN_TREND_SAMPLES &&
                (hrScore ?: 0.0) >= HR_ONLY_FALLBACK_MIN_SCORE &&
                hrOnlySustainedRollingSignal(heartRateAvg1mBpm, heartRateAvg5mBpm, heartRateBaselineBpm)
            if (hrOnlySparseShortWindow) {
                drivers += "hr_only_sparse_short_window"
            }
        }
        if (hrValueRejected) {
            drivers += "hr_invalid_value"
        }
        if (hrSampleQualityRejected) {
            drivers += "hr_sample_quality_rejected"
        }
        if (hrSourceMissingFresh) {
            drivers += "hr_source_missing"
        }
        if ((hrvFresh || hrvLookbackEvidence) && hrvRmssdMs != null) {
            val phrase = if (hrvLookbackEvidence) {
                "hrv_lookback_${hrvRmssdMs.roundToInt()}ms"
            } else if (hrvBaselineRmssdMs != null) {
                val pct = ((hrvRmssdMs - hrvBaselineRmssdMs) / hrvBaselineRmssdMs * 100.0).roundToInt()
                "hrv_${if (pct >= 0) "above" else "below"}_baseline_${abs(pct)}pct"
            } else {
                "hrv_recent_${hrvRmssdMs.roundToInt()}ms"
            }
            drivers += phrase
            if (hrvLookbackEvidence) {
                stressLookbackAgeMinutes(input.hrvAtMs, input.nowMs)
                    ?.let { drivers += "hrv_lookback_age_${it}m" }
            }
            if (hrvBaselineRmssdMs != null && input.hrvBaselineSamples in 1 until BASELINE_CONFIDENCE_FULL_SAMPLES) {
                drivers += "hrv_baseline_warming_${input.hrvBaselineSamples}_of_$BASELINE_CONFIDENCE_FULL_SAMPLES"
            }
            drivers += hrvQualityDriver(input.hrvQuality)
            hrvAvg1mMs?.let { drivers += "hrv_1m_avg_${it.roundToInt()}ms" }
            hrvAvg5mMs?.let { drivers += "hrv_5m_avg_${it.roundToInt()}ms" }
            hrvRecentDropPct?.let { drivers += "hrv_below_recent_${it.roundToInt()}pct" }
            hrvTrendMsPerMin?.let { trend ->
                if (abs(trend) >= 1.0) {
                    drivers += "hrv_trend_${if (trend >= 0) "up" else "down"}_${abs(trend).roundToInt()}ms_per_min"
                }
            }
            val hrvOnlyCandidate = !hrFresh &&
                !exerciseContext &&
                !movementContext &&
                baselineMaturity(input.hrvBaselineSamples, hrvBaselineRmssdMs != null) >= 1.0 &&
                input.hrvSamples1m >= MIN_HRV_ONLY_FALLBACK_1M_SAMPLES &&
                input.hrvSamples5m >= MIN_TREND_SAMPLES &&
                hrvQualityWeight(input.hrvQuality) >= HRV_ONLY_FALLBACK_MIN_QUALITY &&
                (hrvScore ?: 0.0) >= HRV_ONLY_FALLBACK_MIN_SCORE
            if (
                hrvOnlyCandidate &&
                !hrvOnlyFallback &&
                !hrvOnlySustainedRollingSignal(hrvAvg1mMs, hrvAvg5mMs, hrvBaselineRmssdMs)
            ) {
                drivers += "hrv_only_not_sustained"
            }
            val hrvOnlySparseShortWindow = !hrFresh &&
                !exerciseContext &&
                !movementContext &&
                baselineMaturity(input.hrvBaselineSamples, hrvBaselineRmssdMs != null) >= 1.0 &&
                input.hrvSamples1m in 1 until MIN_HRV_ONLY_FALLBACK_1M_SAMPLES &&
                input.hrvSamples5m >= MIN_TREND_SAMPLES &&
                hrvQualityWeight(input.hrvQuality) >= HRV_ONLY_FALLBACK_MIN_QUALITY &&
                (hrvScore ?: 0.0) >= HRV_ONLY_FALLBACK_MIN_SCORE &&
                hrvOnlySustainedRollingSignal(hrvAvg1mMs, hrvAvg5mMs, hrvBaselineRmssdMs)
            if (hrvOnlySparseShortWindow) {
                drivers += "hrv_only_sparse_short_window"
            }
            input.hrvSdnnMs?.takeIf { it.isFinite() && it >= 0.0 }?.let { sdnn ->
                when {
                    sdnn < 30.0 -> drivers += "hrv_sdnn_low_${sdnn.roundToInt()}ms"
                    sdnn >= 80.0 -> drivers += "hrv_sdnn_high_${sdnn.roundToInt()}ms"
                }
            }
            input.hrvPnn50Pct?.takeIf { it.isFinite() && it in 0.0..100.0 }?.let { pnn50 ->
                when {
                    pnn50 <= 8.0 -> drivers += "hrv_pnn50_low_${pnn50.roundToInt()}pct"
                    pnn50 >= 25.0 -> drivers += "hrv_pnn50_high_${pnn50.roundToInt()}pct"
                }
            }
        }
        if (hrvValueRejected) {
            drivers += "hrv_invalid_value"
        }
        if (hrvSourceMissingFresh) {
            drivers += "hrv_source_missing"
        }
        if (hrvSampleQualityRejected) {
            drivers += "hrv_sample_quality_rejected"
        }
        if (hrvQualityRejected) {
            drivers += hrvQualityDriver(input.hrvQuality)
            drivers += "hrv_quality_rejected"
        }
        if (!hrvFresh && input.hasFreshRejectedHrvEvidence()) {
            input.hrvRmssdRejectedReason
                ?.toDriverToken()
                ?.takeIf { it.isNotEmpty() }
                ?.let { drivers += "hrv_rejected_$it" }
            input.hrvRmssdRejectedSource
                ?.toDriverToken()
                ?.takeIf { it.isNotEmpty() }
                ?.let { drivers += "hrv_rejected_source_$it" }
            val cleanRrCount = input.hrvRmssdRejectedCleanRrCount.takeIf { it >= 0 }
            val rawRrCount = input.hrvRmssdRejectedRawRrCount.takeIf { it >= 0 }
            if (
                cleanRrCount != null &&
                rawRrCount != null &&
                (cleanRrCount > 0 || rawRrCount > 0)
            ) {
                drivers += "hrv_rejected_rr_${cleanRrCount}_$rawRrCount"
            }
        }
        if (edaFresh && edaSkinConductanceUs != null) {
            drivers += "eda_skin_conductance_${String.format(Locale.US, "%.2f", edaSkinConductanceUs).toDriverToken()}us"
            edaScore
                ?.takeIf { it >= EDA_STRESS_DRIVER_MIN_SCORE }
                ?.let { drivers += "eda_elevated_${it.roundToInt()}" }
            input.edaSource
                ?.toDriverToken()
                ?.takeIf { it.isNotEmpty() }
                ?.let { drivers += "eda_source_$it" }
        }
        if (edaValueRejected) {
            drivers += "eda_invalid_value"
        }
        if (edaSampleQualityRejected) {
            drivers += "eda_sample_quality_rejected"
        }
        if (!edaFresh) {
            val availabilityDiagnostic = input.freshEdaAvailabilityDiagnostic()
            if (availabilityDiagnostic != null) {
                drivers += if (input.edaAvailable) {
                    "eda_waiting_reason_${availabilityDiagnostic.reasonToken}"
                } else {
                    "eda_unavailable_reason_${availabilityDiagnostic.reasonToken}"
                }
                availabilityDiagnostic.sourceToken?.let { drivers += "eda_availability_source_$it" }
            } else if (input.edaAvailable) {
                drivers += "eda_waiting_or_stale"
            }
        }
        signalAlignment
            ?.takeIf { it.isNotBlank() }
            ?.let { drivers += "stress_signals_$it" }
        if (hrScore == null) {
            drivers += if (input.heartRateAvailable || input.passiveHeartRateAvailable) {
                "hr_stale_or_missing"
            } else {
                "hr_unavailable"
            }
            val availabilityDiagnostic = input.freshHeartRateAvailabilityDiagnostic()
            val availabilityReason = availabilityDiagnostic?.reason?.let(::heartRateUnavailableReasonDriverToken)
            if (availabilityReason != null) {
                drivers += "hr_unavailable_reason_$availabilityReason"
                availabilityDiagnostic.source
                    ?.toDriverToken()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { drivers += "hr_availability_source_$it" }
            }
        }
        if (hrvScore == null) {
            drivers += when {
                !input.hrvAvailable -> "hrv_unavailable"
                hrvQualityRejected -> "hrv_quality_unusable"
                else -> "hrv_waiting_or_stale"
            }
            val availabilityDiagnostic = input.freshHrvAvailabilityDiagnostic()
            if (availabilityDiagnostic != null) {
                drivers += if (input.hrvAvailable) {
                    "hrv_waiting_reason_${availabilityDiagnostic.reasonToken}"
                } else {
                    "hrv_unavailable_reason_${availabilityDiagnostic.reasonToken}"
                }
                availabilityDiagnostic.sourceToken?.let { drivers += "hrv_availability_source_$it" }
            }
        }
        if (hrOnlyFallback) drivers += "hr_only_mature_sustained_signal"
        if (hrvOnlyFallback) drivers += "hrv_only_mature_sustained_signal"
        return drivers
    }

    private fun StressInput.freshHeartRateAvailabilityDiagnosticAtMs(): Long {
        return freshHeartRateAvailabilityDiagnostic()?.atMs ?: 0L
    }

    private fun StressInput.freshHeartRateAvailabilityDiagnostic(): HeartRateAvailabilityDiagnostic? {
        return HeartRateAvailabilityCopy.freshDiagnostic(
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
    }

    private fun heartRateUnavailableReasonDriverToken(reason: String?): String? {
        return reason?.toDriverToken()?.takeIf { it.isNotEmpty() }
    }

    private fun StressInput.freshHrvAvailabilityDiagnosticAtMs(): Long {
        return freshHrvAvailabilityDiagnostic()?.atMs ?: 0L
    }

    private fun StressInput.freshHrvAvailabilityDiagnostic(): HrvAvailabilityDiagnostic? {
        hrvUnavailableReasonDriverToken(hrvAvailable, hrvAvailabilityReason)
            ?.takeIf {
                HealthSignalFreshness.isHrvAvailabilityFresh(
                    reason = hrvAvailabilityReason,
                    atMs = hrvAvailabilityAtMs,
                    nowMs = nowMs
                )
            }
            ?.let { reason ->
                val source = hrvAvailabilitySource?.toDriverToken()?.takeIf { it.isNotEmpty() }
                if (shouldDeferSensorUnavailableToRejectedHrv(reason, source)) return null
                return HrvAvailabilityDiagnostic(
                    reasonToken = reason,
                    sourceToken = source,
                    atMs = hrvAvailabilityAtMs
                )
            }
        if (
            !hrvAvailable &&
            rawHeartBeatSensorAvailable == true &&
            HealthSignalFreshness.isHrvSensorCapabilityFresh(androidSensorCapabilitiesAtMs, nowMs)
        ) {
            return HrvAvailabilityDiagnostic(
                reasonToken = "waiting_for_beat_events",
                sourceToken = "android_sensor_manager",
                atMs = androidSensorCapabilitiesAtMs
            )
        }
        if (
            !hrvAvailable &&
            rawHeartBeatSensorAvailable == false &&
            HealthSignalFreshness.isHrvSensorCapabilityFresh(androidSensorCapabilitiesAtMs, nowMs)
        ) {
            if (shouldDeferSensorUnavailableToRejectedHrv("sensor_unavailable", "android_sensor_manager")) {
                return null
            }
            return HrvAvailabilityDiagnostic(
                reasonToken = "sensor_unavailable",
                sourceToken = "android_sensor_manager",
                atMs = androidSensorCapabilitiesAtMs
            )
        }
        return null
    }

    private fun StressInput.shouldDeferSensorUnavailableToRejectedHrv(
        reasonToken: String,
        sourceToken: String?
    ): Boolean {
        return reasonToken == "sensor_unavailable" &&
            sourceToken == "android_sensor_manager" &&
            hasFreshRejectedSamsungHrvEvidence()
    }

    private fun StressInput.hasFreshRejectedSamsungHrvEvidence(): Boolean {
        return hrvRmssdRejectedSource == SAMSUNG_HEALTH_SENSOR_HRV_SOURCE &&
            hasFreshRejectedHrvEvidence()
    }

    private fun StressInput.hasFreshRejectedHrvEvidence(): Boolean {
        return HealthSignalFreshness.isHrvFresh(hrvRmssdRejectedAtMs, nowMs)
    }

    private fun StressInput.freshRejectedHrvAtMs(): Long {
        return hrvRmssdRejectedAtMs.takeIf { hasFreshRejectedHrvEvidence() } ?: 0L
    }

    private fun StressInput.freshEdaAvailabilityDiagnosticAtMs(): Long {
        return freshEdaAvailabilityDiagnostic()?.atMs ?: 0L
    }

    private fun StressInput.freshEdaAvailabilityDiagnostic(): EdaAvailabilityDiagnostic? {
        val token = edaAvailabilityReason
            ?.toDriverToken()
            ?.takeIf { it.isNotEmpty() && it != "sample_accepted" }
            ?: return null
        if (!HealthSignalFreshness.isEdaFresh(edaAvailabilityAtMs, nowMs)) return null
        return EdaAvailabilityDiagnostic(
            reasonToken = token,
            sourceToken = edaAvailabilitySource?.toDriverToken()?.takeIf { it.isNotEmpty() },
            atMs = edaAvailabilityAtMs
        )
    }

    private fun hrvUnavailableReasonDriverToken(hrvAvailable: Boolean, reason: String?): String? {
        val token = reason?.toDriverToken()?.takeIf { it.isNotEmpty() } ?: return null
        if (token == "sample_accepted") return null
        if (hrvAvailable && token == "beat_events_observed") return null
        return token
    }

    private fun StressInput.hasFreshExerciseContext(): Boolean {
        return HealthSignalFreshness.hasFreshExerciseContext(
            activityState = activityState,
            exerciseType = exerciseType,
            activityAtMs = activityAtMs,
            nowMs = nowMs
        )
    }

    private fun StressInput.hasFreshMovementContext(): Boolean {
        if (
            HealthSignalFreshness.movementRateContextAtMs(
                stepsPerMin = stepsPerMin,
                stepsPerMinAtMs = stepsPerMinAtMs,
                distanceMPerMin = distanceMPerMin,
                distanceMPerMinAtMs = distanceMPerMinAtMs,
                caloriesPerMin = caloriesPerMin,
                caloriesPerMinAtMs = caloriesPerMinAtMs,
                nowMs = nowMs
            ) > 0L
        ) return true
        if (!HealthSignalFreshness.isMovementContextFresh(activityAtMs, nowMs)) return false
        if (
            activityState.orEmpty().uppercase(Locale.US).contains("EXERCISE") ||
            ExercisePresentation.isBikingActivityState(activityState)
        ) return false
        return isMovementActive(
            stepsPerMin = null,
            distanceMPerMin = null,
            caloriesPerMin = null,
            activityState = activityState
        )
    }

    private fun StressInput.summaryMovementContextAtMs(): Long {
        if (!movementActive || hasUnderlyingMovementDetail()) return 0L
        return movementAtMs.takeIf { HealthSignalFreshness.isMovementContextFresh(it, nowMs) } ?: 0L
    }

    private fun StressInput.hasUnderlyingMovementDetail(): Boolean {
        return stepsPerMin != null ||
            stepsPerMinAtMs > 0L ||
            distanceMPerMin != null ||
            distanceMPerMinAtMs > 0L ||
            caloriesPerMin != null ||
            caloriesPerMinAtMs > 0L ||
            !activityState.isNullOrBlank() ||
            activityAtMs > 0L
    }

    private fun hrvQualityWeight(quality: Double?): Double {
        val safeQuality = quality?.takeIf { it.isFinite() && it in 0.0..1.0 }
            ?: return if (quality == null) MISSING_HRV_STRESS_QUALITY_WEIGHT else 0.0
        return safeQuality.takeIf { it >= MIN_HRV_USABLE_QUALITY } ?: 0.0
    }

    private fun isHrvSampleQualityUsableForStress(quality: Double?): Boolean {
        return quality == null || isHrvSampleQualityUsable(quality)
    }

    private fun hrvStressLookbackWeight(
        atMs: Long,
        nowMs: Long,
        qualityUsable: Boolean,
        hrvRmssdMs: Double?
    ): Double {
        if (!qualityUsable || hrvRmssdMs == null || atMs <= 0L) return 0.0
        val ageMs = nowMs - atMs
        if (ageMs !in 0L..HRV_STRESS_LOOKBACK_MS) return 0.0
        if (ageMs <= HealthSignalFreshness.HRV_MS) return 1.0
        val decayWindowMs = (HRV_STRESS_LOOKBACK_MS - HealthSignalFreshness.HRV_MS).coerceAtLeast(1L)
        val staleFraction = ((ageMs - HealthSignalFreshness.HRV_MS).toDouble() / decayWindowMs.toDouble())
            .coerceIn(0.0, 1.0)
        return (1.0 - staleFraction * (1.0 - HRV_STRESS_LOOKBACK_MIN_WEIGHT))
            .coerceIn(HRV_STRESS_LOOKBACK_MIN_WEIGHT, 1.0)
    }

    private fun stressLookbackAgeMinutes(atMs: Long, nowMs: Long): Int? {
        if (atMs <= 0L || nowMs < atMs) return null
        return ((nowMs - atMs) / 60_000L).coerceAtLeast(0L).toInt()
    }

    private fun hrvQualityDriver(quality: Double?): String {
        val safeQuality = quality?.takeIf { it.isFinite() && it in 0.0..1.0 }
            ?: return if (quality == null) "hrv_missing_quality" else "hrv_invalid_quality"
        val pct = (safeQuality * 100.0).roundToInt()
        return if (safeQuality < LOW_HRV_QUALITY) {
            "hrv_low_quality_${pct}pct"
        } else {
            "hrv_quality_${pct}pct"
        }
    }

    private fun baselineMaturity(samples: Int, baselinePresent: Boolean): Double {
        if (!baselinePresent) return 0.0
        val effectiveSamples = samples.coerceAtLeast(1)
        return (effectiveSamples.toDouble() / BASELINE_CONFIDENCE_FULL_SAMPLES).coerceIn(0.0, 1.0)
    }

    private fun String.toDriverToken(): String {
        return trim()
            .lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
    }

    private fun List<HeartRateSample>.averageBpm(): Double? {
        return if (isEmpty()) null else sumOf { it.bpm } / size
    }

    private fun List<HeartRateSample>.trendBpmPerMin(): Double? {
        if (size < MIN_TREND_SAMPLES) return null
        val firstAt = first().atMs
        val xs = map { (it.atMs - firstAt) / 60_000.0 }
        val ys = map { it.bpm }
        val xMean = xs.average()
        val yMean = ys.average()
        val denominator = xs.sumOf { (it - xMean).pow(2) }
        if (denominator <= 0.0) return null
        val numerator = xs.indices.sumOf { i -> (xs[i] - xMean) * (ys[i] - yMean) }
        return (numerator / denominator).coerceIn(
            -MAX_HEART_RATE_TREND_BPM_PER_MIN,
            MAX_HEART_RATE_TREND_BPM_PER_MIN
        )
    }

    private fun List<HrvRmssdSample>.averageRmssdMs(): Double? {
        return if (isEmpty()) null else sumOf { it.rmssdMs } / size
    }

    private fun List<HrvRmssdSample>.trendRmssdMsPerMin(): Double? {
        if (size < MIN_TREND_SAMPLES) return null
        val firstAt = first().atMs
        val xs = map { (it.atMs - firstAt) / 60_000.0 }
        val ys = map { it.rmssdMs }
        val xMean = xs.average()
        val yMean = ys.average()
        val denominator = xs.sumOf { (it - xMean).pow(2) }
        if (denominator <= 0.0) return null
        val numerator = xs.indices.sumOf { i -> (xs[i] - xMean) * (ys[i] - yMean) }
        return (numerator / denominator).coerceIn(
            -MAX_HRV_TREND_MS_PER_MIN,
            MAX_HRV_TREND_MS_PER_MIN
        )
    }

    private data class HrvStressResult(val score: Double, val diagnosticAdjustment: Double)

    private data class StressSignalAlignment(
        val label: String,
        val confidenceAdjustment: Double,
        val skewMs: Long?
    )

    private data class HrvAvailabilityDiagnostic(
        val reasonToken: String,
        val sourceToken: String?,
        val atMs: Long
    )

    private data class EdaAvailabilityDiagnostic(
        val reasonToken: String,
        val sourceToken: String?,
        val atMs: Long
    )

    private data class WeightedScore(val score: Double?, val weight: Double)

    private const val DEFAULT_RESTING_HR_BPM = 72.0
    private const val MIN_PLAUSIBLE_RMSSD_MS = 0.0
    private const val MAX_PLAUSIBLE_RMSSD_MS = 300.0
    private const val MIN_PLAUSIBLE_EDA_SKIN_CONDUCTANCE_US = 0.0
    private const val MAX_PLAUSIBLE_EDA_SKIN_CONDUCTANCE_US = 100.0
    private const val MIN_RR_MS = 300.0
    private const val MAX_RR_MS = 2_000.0
    private const val MAX_RR_STEP_MS = 350.0
    private const val MAX_RR_STEP_RATIO = 0.30
    private const val MIN_HRV_CLEAN_RR_INTERVALS = 24
    private const val TARGET_HRV_CLEAN_RR_INTERVALS = 40.0
    private const val MIN_HRV_WINDOW_MS = 20_000.0
    private const val TARGET_HRV_WINDOW_MS = 45_000.0
    private const val MAX_HRV_ANALYSIS_WINDOW_MS = 60_000.0
    private const val MAX_HRV_ARTIFACT_RATE = 0.25
    private const val MIN_HRV_USABLE_QUALITY = 0.10
    private const val MISSING_HRV_STRESS_QUALITY_WEIGHT = 0.20
    private const val LOW_HRV_QUALITY = 0.55
    private const val SAMSUNG_IBI_PACKET_MIN_CLEAN_RR_INTERVALS = 4
    private const val SAMSUNG_IBI_PACKET_TARGET_CLEAN_RR_INTERVALS = 30.0
    private const val SAMSUNG_IBI_PACKET_MIN_WINDOW_MS = 2_500.0
    private const val SAMSUNG_IBI_PACKET_TARGET_WINDOW_MS = 30_000.0
    private const val SAMSUNG_IBI_PACKET_MAX_QUALITY = 0.82
    private const val MIN_HEARTBEAT_CONFIDENCE = 0.50
    private const val MAX_HEARTBEAT_CONFIDENCE = 1.0
    private const val MIN_BASELINE_HR_BPM = 45.0
    private const val MAX_BASELINE_HR_BPM = 105.0
    private const val MAX_BOOTSTRAP_BASELINE_HR_BPM = 95.0
    private const val MAX_HR_BASELINE_STEP_BPM = 10.0
    private const val MIN_BASELINE_RMSSD_MS = 8.0
    private const val MAX_BASELINE_RMSSD_MS = 220.0
    private const val MIN_BOOTSTRAP_BASELINE_RMSSD_MS = 20.0
    private const val MIN_HRV_BASELINE_RATIO = 0.75
    private const val MIN_PLAUSIBLE_HR_BPM = 35.0
    private const val MAX_PLAUSIBLE_HR_BPM = 220.0
    private const val ABRUPT_HR_STEP_WINDOW_MS = 20_000L
    private const val ABRUPT_BASE_DELTA_BPM = 55.0
    private const val ABRUPT_ATTENTION_HR_BPM = 110.0
    private const val ABRUPT_ATTENTION_BASE_DELTA_BPM = 45.0
    private const val ABRUPT_MOVEMENT_BASE_DELTA_BPM = 55.0
    private const val ABRUPT_DELTA_BPM_PER_SECOND = 1.0
    private const val ABRUPT_HR_CORROBORATION_WINDOW_MS = 15_000L
    private const val ABRUPT_HR_CORROBORATION_DELTA_BPM = 12.0
    private val ABRUPT_HR_REJECTION_REASONS = setOf("abrupt_non_exercise_step", "abrupt_movement_step")
    private const val MAX_FUTURE_SAMPLE_SKEW_MS = 5_000L
    private const val MIN_DAILY_METRIC_RATE_WINDOW_MS = 10_000L
    private const val MAX_DAILY_METRIC_RATE_WINDOW_MS = 15 * 60 * 1000L
    private const val MOVEMENT_STEPS_PER_MIN = 15.0
    private const val MOVEMENT_DISTANCE_M_PER_MIN = 12.0
    private const val MOVEMENT_CALORIES_PER_MIN = 4.0
    private const val HEART_RATE_FAST_WINDOW_MS = 60 * 1000L
    private const val HEART_RATE_SUMMARY_WINDOW_MS = 5 * 60 * 1000L
    private const val HRV_FAST_WINDOW_MS = 60 * 1000L
    private const val HRV_SUMMARY_WINDOW_MS = 5 * 60 * 1000L
    private const val HRV_STRESS_LOOKBACK_MS = 60 * 60 * 1000L
    private const val HRV_STRESS_LOOKBACK_MIN_WEIGHT = 0.12
    private const val MAX_HEART_RATE_TREND_BPM_PER_MIN = 40.0
    private const val MAX_HRV_TREND_MS_PER_MIN = 120.0
    private const val MIN_TREND_SAMPLES = 3
    private const val MIN_HR_RECENT_RISE_SAMPLES = 3
    private const val MIN_HR_RECENT_RISE_BPM = 12.0
    private const val HR_RECENT_RISE_STRESS_SPAN_BPM = 28.0
    private const val HR_RECENT_RISE_MIN_STRESS = 35.0
    private const val HR_RECENT_RISE_MAX_STRESS = 85.0
    private const val MIN_HRV_RECENT_DROP_SAMPLES = 3
    private const val MIN_HRV_RECENT_DROP_REFERENCE_MS = 30.0
    private const val MIN_HRV_RECENT_DROP_PCT = 20.0
    private const val HRV_RECENT_DROP_STRESS_SPAN_PCT = 50.0
    private const val HRV_RECENT_DROP_MAX_STRESS = 82.0
    private const val BASELINE_CONFIDENCE_FULL_SAMPLES = 8
    private const val MIN_HR_ONLY_FALLBACK_1M_SAMPLES = 3
    private const val HR_ONLY_FALLBACK_MIN_SCORE = 55.0
    private const val HR_ONLY_FALLBACK_MIN_ROLLING_SCORE = 50.0
    private const val HR_ONLY_FALLBACK_CONFIDENCE_BONUS = 0.16
    private const val MIN_HRV_ONLY_FALLBACK_1M_SAMPLES = 2
    private const val HRV_ONLY_FALLBACK_MIN_SCORE = 65.0
    private const val HRV_ONLY_FALLBACK_MIN_ROLLING_SCORE = 55.0
    private const val HRV_ONLY_FALLBACK_MIN_QUALITY = 0.85
    private const val HRV_ONLY_FALLBACK_CONFIDENCE_BONUS = 0.10
    private const val STRESS_SIGNAL_ALIGNED_DELTA = 20.0
    private const val STRESS_SIGNAL_MIXED_DELTA = 40.0
    private const val STRESS_SIGNAL_HIGH_SCORE = 55.0
    private const val STRESS_SIGNAL_LOW_SCORE = 35.0
    private const val STRESS_SIGNAL_ALIGNED_HIGH_CONFIDENCE_BONUS = 0.04
    private const val STRESS_SIGNAL_ALIGNED_LOW_CONFIDENCE_BONUS = 0.03
    private const val STRESS_SIGNAL_ALIGNED_MODERATE_CONFIDENCE_BONUS = 0.02
    private const val STRESS_SIGNAL_MIXED_CONFIDENCE_PENALTY = -0.08
    private const val STRESS_SIGNAL_TIME_OFFSET_LABEL = "time_offset"
    private const val STRESS_SIGNAL_TIME_OFFSET_CONFIDENCE_PENALTY = -0.02
    private const val STRESS_SIGNAL_TIME_SKEWED_LABEL = "time_skewed"
    private const val STRESS_SIGNAL_TIME_SKEW_CONFIDENCE_PENALTY = -0.04
    private const val STRESS_SIGNAL_TIME_SKEW_CONFIDENCE_CAP = 0.62
    private const val STRESS_SIGNAL_ALIGNMENT_IDEAL_SKEW_MS = 45_000L
    private const val STRESS_SIGNAL_ALIGNMENT_MAX_SKEW_MS = 90_000L
    private const val EDA_CORROBORATION_WEIGHT = 0.10
    private const val EDA_STRESS_DRIVER_MIN_SCORE = 45.0
    private const val DUPLICATE_HR_WINDOW_MS = 250L
    private const val DUPLICATE_HR_DELTA_BPM = 0.1
}

data class HeartRateSample(
    val bpm: Double,
    val atMs: Long
)

data class HeartRateSummary(
    val avg1mBpm: Double?,
    val avg5mBpm: Double?,
    val trendBpmPerMin: Double?,
    val samples1m: Int,
    val samples5m: Int
)

data class HrvRmssdSample(
    val rmssdMs: Double,
    val atMs: Long
)

data class HrvRmssdSummary(
    val avg1mMs: Double?,
    val avg5mMs: Double?,
    val trendMsPerMin: Double?,
    val samples1m: Int,
    val samples5m: Int
)

data class MetricRate(
    val delta: Double,
    val windowMs: Long,
    val perMinute: Double
)

data class BaselineSampleDecision(
    val accepted: Boolean,
    val reason: String
)

data class RrIntervalSample(
    val intervalMs: Double,
    val confidence: Double = 1.0,
    val startAtMs: Long = 0L,
    val endAtMs: Long = 0L
)

data class HeartRateSampleQuality(
    val accepted: Boolean,
    val reason: String,
    val previousBpm: Double?,
    val previousAtMs: Long,
    val elapsedMs: Long? = null
) {
    companion object {
        fun rejected(
            reason: String,
            previousBpm: Double?,
            previousAtMs: Long,
            elapsedMs: Long? = null
        ): HeartRateSampleQuality {
            return HeartRateSampleQuality(
                accepted = false,
                reason = reason,
                previousBpm = previousBpm,
                previousAtMs = previousAtMs,
                elapsedMs = elapsedMs
            )
        }
    }
}

data class HrvRmssdEstimate(
    val rmssdMs: Double,
    val sdnnMs: Double,
    val pnn50Pct: Double,
    val cleanRrCount: Int,
    val rawRrCount: Int,
    val rejectedRrCount: Int,
    val lowConfidenceRrCount: Int,
    val windowMs: Double,
    val windowStartMs: Long = 0L,
    val windowEndMs: Long = 0L,
    val meanHeartRateBpm: Double,
    val quality: Double
)

data class HrvWindowQuality(
    val cleanRrCount: Int,
    val rawRrCount: Int,
    val rejectedRrCount: Int,
    val lowConfidenceRrCount: Int,
    val windowMs: Double,
    val windowStartMs: Long = 0L,
    val windowEndMs: Long = 0L,
    val meanHeartRateBpm: Double?,
    val quality: Double,
    val rejectionReason: String?
)

data class StressInput(
    val nowMs: Long,
    val heartRateBpm: Double?,
    val heartRateAtMs: Long,
    val heartRateAvailable: Boolean = false,
    val heartRateSource: String? = null,
    val passiveHeartRateAvailable: Boolean = false,
    val heartRateBaselineBpm: Double?,
    val heartRateBaselineSamples: Int = 0,
    val heartRateAvg1mBpm: Double? = null,
    val heartRateAvg5mBpm: Double? = null,
    val heartRateTrendBpmPerMin: Double? = null,
    val heartRateSamples1m: Int = 0,
    val heartRateSamples5m: Int = 0,
    val heartRateAvailabilityAtMs: Long = 0L,
    val heartRateAvailabilitySource: String? = null,
    val heartRateAvailabilityReason: String? = null,
    val passiveHeartRateAvailabilityAtMs: Long = 0L,
    val passiveHeartRateAvailabilitySource: String? = null,
    val passiveHeartRateAvailabilityReason: String? = null,
    val hrvRmssdMs: Double?,
    val hrvAtMs: Long,
    val hrvBaselineRmssdMs: Double?,
    val hrvBaselineSamples: Int = 0,
    val hrvSource: String? = null,
    val hrvQuality: Double? = null,
    val hrvSdnnMs: Double? = null,
    val hrvPnn50Pct: Double? = null,
    val hrvAvg1mMs: Double? = null,
    val hrvAvg5mMs: Double? = null,
    val hrvTrendMsPerMin: Double? = null,
    val hrvSamples1m: Int = 0,
    val hrvSamples5m: Int = 0,
    val hrvAvailable: Boolean,
    val hrvAvailabilityAtMs: Long = 0L,
    val hrvAvailabilitySource: String? = null,
    val hrvAvailabilityReason: String? = null,
    val rawHeartBeatSensorAvailable: Boolean? = null,
    val androidSensorCapabilitiesAtMs: Long = 0L,
    val hrvRmssdRejectedAtMs: Long = 0L,
    val hrvRmssdRejectedSource: String? = null,
    val hrvRmssdRejectedReason: String? = null,
    val hrvRmssdRejectedCleanRrCount: Int = 0,
    val hrvRmssdRejectedRawRrCount: Int = 0,
    val activityState: String? = null,
    val exerciseType: String? = null,
    val activityAtMs: Long = 0L,
    val movementActive: Boolean = false,
    val movementAtMs: Long = 0L,
    val stepsPerMin: Double? = null,
    val stepsPerMinAtMs: Long = 0L,
    val distanceMPerMin: Double? = null,
    val distanceMPerMinAtMs: Long = 0L,
    val caloriesPerMin: Double? = null,
    val caloriesPerMinAtMs: Long = 0L,
    val edaAvailable: Boolean = false,
    val edaAtMs: Long = 0L,
    val edaSkinConductanceUs: Double? = null,
    val edaSource: String? = null,
    val edaAvailabilityAtMs: Long = 0L,
    val edaAvailabilitySource: String? = null,
    val edaAvailabilityReason: String? = null,
    val edaSampleQuality: String? = null,
    val heartRateSampleQuality: String? = null,
    val hrvSampleQuality: String? = null
)

data class StressEstimate(
    val score: Int?,
    val level: String,
    val confidence: Double,
    val shortText: String,
    val label: String,
    val drivers: List<String>,
    val evidenceAtMs: Long = 0L,
    val modelVersion: String = HealthMetricsMath.STRESS_MODEL_VERSION,
    val heartRateScore: Double? = null,
    val hrvScore: Double? = null,
    val edaScore: Double? = null,
    val heartRateWeight: Double = 0.0,
    val hrvWeight: Double = 0.0,
    val edaWeight: Double = 0.0,
    val heartRateBaselineMaturity: Double = 0.0,
    val hrvBaselineMaturity: Double = 0.0,
    val hrvQualityWeight: Double = 1.0,
    val hrvDiagnosticAdjustment: Double? = null,
    val hrOnlyFallback: Boolean = false,
    val hrvOnlyFallback: Boolean = false,
    val primaryDriver: String = StressInsightSummary.DRIVER_UNKNOWN,
    val signalAlignment: String? = null,
    val signalConfidenceAdjustment: Double? = null,
    val signalSkewMs: Long? = null
)
