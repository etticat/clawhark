package ai.etti.clawhark

import java.util.Locale
import kotlin.math.abs

data class MovementContextEvidence(
    val atMs: Long,
    val source: String
)

internal fun isRejectedHrvFresh(latest: HealthMetricsLatest, nowMs: Long): Boolean {
    val hasRejectedHrvDiagnostic = hasRejectedHrvDiagnostic(
        reason = latest.hrvRmssdRejectedReason,
        rmssdMs = latest.hrvRmssdRejectedMs,
        quality = latest.hrvRmssdRejectedQuality,
        windowMs = latest.hrvRmssdRejectedWindowMs,
        meanHeartRateBpm = latest.hrvRmssdRejectedMeanHeartRateBpm,
        referenceHeartRateBpm = latest.hrvRmssdRejectedReferenceHeartRateBpm,
        previousMs = latest.hrvRmssdRejectedPreviousMs,
        cleanRrCount = latest.hrvRmssdRejectedCleanRrCount,
        rawRrCount = latest.hrvRmssdRejectedRawRrCount,
        rrCount = latest.hrvRmssdRejectedRrCount,
        lowConfidenceRrCount = latest.hrvRmssdRejectedLowConfidenceRrCount
    )
    return hasRejectedHrvDiagnostic &&
        HealthSignalFreshness.isHrvFresh(latest.hrvRmssdRejectedAtMs, nowMs)
}

internal fun isRejectedHrvFresh(status: ClawHarkStatus, nowMs: Long): Boolean {
    val hasRejectedHrvDiagnostic = hasRejectedHrvDiagnostic(
        reason = status.hrvRmssdRejectedReason,
        rmssdMs = status.hrvRmssdRejectedMs,
        quality = status.hrvRmssdRejectedQuality,
        windowMs = status.hrvRmssdRejectedWindowMs,
        meanHeartRateBpm = status.hrvRmssdRejectedMeanHeartRateBpm,
        referenceHeartRateBpm = status.hrvRmssdRejectedReferenceHeartRateBpm,
        previousMs = status.hrvRmssdRejectedPreviousMs,
        cleanRrCount = status.hrvRmssdRejectedCleanRrCount,
        rawRrCount = status.hrvRmssdRejectedRawRrCount,
        rrCount = status.hrvRmssdRejectedRrCount,
        lowConfidenceRrCount = status.hrvRmssdRejectedLowConfidenceRrCount
    )
    return hasRejectedHrvDiagnostic &&
        HealthSignalFreshness.isHrvFresh(status.hrvRmssdRejectedAtMs, nowMs)
}

private fun hasRejectedHrvDiagnostic(
    reason: String?,
    rmssdMs: Double?,
    quality: Double?,
    windowMs: Double?,
    meanHeartRateBpm: Double?,
    referenceHeartRateBpm: Double?,
    previousMs: Double?,
    cleanRrCount: Int,
    rawRrCount: Int,
    rrCount: Int,
    lowConfidenceRrCount: Int
): Boolean {
    return reason != null ||
        rmssdMs?.isFinite() == true ||
        hrvQualityDiagnosticOrNull(quality) != null ||
        hrvWindowMsDiagnosticOrNull(windowMs) != null ||
        hrvMeanHeartRateDiagnosticOrNull(meanHeartRateBpm) != null ||
        hrvMeanHeartRateDiagnosticOrNull(referenceHeartRateBpm) != null ||
        acceptedHrvRmssdMsOrNull(previousMs) != null ||
        cleanRrCount > 0 ||
        rawRrCount > 0 ||
        rrCount > 0 ||
        lowConfidenceRrCount > 0
}

object HealthSignalFreshness {
    const val HEART_RATE_MS = 2 * 60 * 1000L
    const val HEART_RATE_AVAILABILITY_MS = 10 * 60 * 1000L
    const val HRV_MS = 5 * 60 * 1000L
    const val HRV_AVAILABILITY_MS = 6 * 60 * 60 * 1000L
    const val EDA_MS = 5 * 60 * 1000L
    const val STRESS_MS = 2 * 60 * 1000L
    const val MOVEMENT_CONTEXT_MS = 3 * 60 * 1000L
    const val MOVEMENT_RATE_CONTEXT_MS = 15 * 60 * 1000L
    const val EXERCISE_CONTEXT_MS = 20 * 60 * 1000L
    const val BIKING_CONTEXT_MS = 2 * 60 * 60 * 1000L
    const val ACTIVITY_MS = 6 * 60 * 60 * 1000L

    fun isFresh(atMs: Long, nowMs: Long, windowMs: Long): Boolean {
        val ageMs = nowMs - atMs
        return atMs > 0L && ageMs in 0L..windowMs
    }

    fun isHeartRateFresh(atMs: Long, nowMs: Long): Boolean = isFresh(atMs, nowMs, HEART_RATE_MS)

    fun isHeartRateAvailabilityFresh(atMs: Long, nowMs: Long): Boolean =
        isFresh(atMs, nowMs, HEART_RATE_AVAILABILITY_MS)

    fun isHrvFresh(atMs: Long, nowMs: Long): Boolean = isFresh(atMs, nowMs, HRV_MS)

    fun isEdaFresh(atMs: Long, nowMs: Long): Boolean = isFresh(atMs, nowMs, EDA_MS)

    fun isHrvAvailabilityFresh(reason: String?, atMs: Long, nowMs: Long): Boolean {
        val windowMs = if (isLongLivedHrvAvailabilityReason(reason)) {
            HRV_AVAILABILITY_MS
        } else {
            HRV_MS
        }
        return isFresh(atMs, nowMs, windowMs)
    }

    fun isHrvSensorCapabilityFresh(atMs: Long, nowMs: Long): Boolean =
        isFresh(atMs, nowMs, HRV_AVAILABILITY_MS)

    fun isStressFresh(atMs: Long, nowMs: Long): Boolean = isFresh(atMs, nowMs, STRESS_MS)

    fun isMovementContextFresh(atMs: Long, nowMs: Long): Boolean = isFresh(atMs, nowMs, MOVEMENT_CONTEXT_MS)

    fun isMovementRateContextFresh(atMs: Long, nowMs: Long): Boolean =
        isFresh(atMs, nowMs, MOVEMENT_RATE_CONTEXT_MS)

    fun isExerciseContextFresh(atMs: Long, nowMs: Long): Boolean = isFresh(atMs, nowMs, EXERCISE_CONTEXT_MS)

    fun isBikingContextFresh(
        activityState: String?,
        exerciseType: String?,
        activityAtMs: Long,
        nowMs: Long
    ): Boolean {
        if (!isFresh(activityAtMs, nowMs, BIKING_CONTEXT_MS)) return false
        return exerciseType
            ?.takeIf { it.isNotBlank() }
            ?.let(ExercisePresentation::isBikingType) == true ||
            ExercisePresentation.isBikingActivityState(activityState)
    }

    fun isActivityFresh(atMs: Long, nowMs: Long): Boolean = isFresh(atMs, nowMs, ACTIVITY_MS)

    fun isFreshPlausibleStepsRate(stepsPerMin: Double?, stepsPerMinAtMs: Long, nowMs: Long): Boolean {
        return stepsPerMin != null &&
            isMovementRateContextFresh(stepsPerMinAtMs, nowMs) &&
            HealthMetricsMath.isMovementActive(
                stepsPerMin = stepsPerMin,
                distanceMPerMin = null,
                activityState = null
            )
    }

    fun isFreshPlausibleDistanceRate(distanceMPerMin: Double?, distanceMPerMinAtMs: Long, nowMs: Long): Boolean {
        return distanceMPerMin != null &&
            isMovementRateContextFresh(distanceMPerMinAtMs, nowMs) &&
            HealthMetricsMath.isMovementActive(
                stepsPerMin = null,
                distanceMPerMin = distanceMPerMin,
                caloriesPerMin = null,
                activityState = null
            )
    }

    fun isFreshPlausibleCaloriesRate(caloriesPerMin: Double?, caloriesPerMinAtMs: Long, nowMs: Long): Boolean {
        return caloriesPerMin != null &&
            isMovementRateContextFresh(caloriesPerMinAtMs, nowMs) &&
            HealthMetricsMath.isMovementActive(
                stepsPerMin = null,
                distanceMPerMin = null,
                caloriesPerMin = caloriesPerMin,
                activityState = null
            )
    }

    fun freshPlausibleStepsRateOrNull(stepsPerMin: Double?, stepsPerMinAtMs: Long, nowMs: Long): Double? {
        return stepsPerMin?.takeIf { isFreshPlausibleStepsRate(it, stepsPerMinAtMs, nowMs) }
    }

    fun freshPlausibleDistanceRateOrNull(distanceMPerMin: Double?, distanceMPerMinAtMs: Long, nowMs: Long): Double? {
        return distanceMPerMin?.takeIf { isFreshPlausibleDistanceRate(it, distanceMPerMinAtMs, nowMs) }
    }

    fun freshPlausibleCaloriesRateOrNull(caloriesPerMin: Double?, caloriesPerMinAtMs: Long, nowMs: Long): Double? {
        return caloriesPerMin?.takeIf { isFreshPlausibleCaloriesRate(it, caloriesPerMinAtMs, nowMs) }
    }

    fun stressDrivers(latest: HealthMetricsLatest, nowMs: Long): List<String> {
        return if (isStressFresh(latest.stressAtMs, nowMs)) {
            latest.stressDrivers.mapNotNull(::stressEvidenceTokenOrNull).distinct()
        } else {
            emptyList()
        }
    }

    fun stressDrivers(status: ClawHarkStatus, nowMs: Long): List<String> {
        return if (isStressFresh(status.stressAtMs, nowMs)) {
            status.stressDrivers.mapNotNull(::stressEvidenceTokenOrNull).distinct()
        } else {
            emptyList()
        }
    }

    fun hasFreshMovementContext(latest: HealthMetricsLatest, nowMs: Long): Boolean {
        return movementContext(latest, nowMs) != null
    }

    fun hasFreshMovementContext(status: ClawHarkStatus, nowMs: Long): Boolean {
        return movementContext(status, nowMs) != null
    }

    fun movementContext(latest: HealthMetricsLatest, nowMs: Long): MovementContextEvidence? {
        return movementContext(
            stepsPerMin = latest.stepsPerMin,
            stepsPerMinAtMs = latest.stepsPerMinAtMs,
            distanceMPerMin = latest.distanceMPerMin,
            distanceMPerMinAtMs = latest.distanceMPerMinAtMs,
            caloriesPerMin = latest.caloriesPerMin,
            caloriesPerMinAtMs = latest.caloriesPerMinAtMs,
            activityState = latest.activityState,
            activityAtMs = latest.activityAtMs,
            movementActive = latest.movementActive,
            movementAtMs = latest.movementAtMs,
            hasUnderlyingMovementDetail = latest.hasUnderlyingMovementDetail(),
            nowMs = nowMs
        )
    }

    fun movementContext(status: ClawHarkStatus, nowMs: Long): MovementContextEvidence? {
        return movementContext(
            stepsPerMin = status.stepsPerMin,
            stepsPerMinAtMs = status.stepsPerMinAtMs,
            distanceMPerMin = status.distanceMPerMin,
            distanceMPerMinAtMs = status.distanceMPerMinAtMs,
            caloriesPerMin = status.caloriesPerMin,
            caloriesPerMinAtMs = status.caloriesPerMinAtMs,
            activityState = status.activityState,
            activityAtMs = status.activityAtMs,
            movementActive = status.movementActive,
            movementAtMs = status.movementAtMs,
            hasUnderlyingMovementDetail = status.hasUnderlyingMovementDetail(),
            nowMs = nowMs
        )
    }

    fun movementContextAtMs(latest: HealthMetricsLatest, nowMs: Long): Long {
        return movementContext(latest, nowMs)?.atMs ?: 0L
    }

    fun movementContextAtMs(status: ClawHarkStatus, nowMs: Long): Long {
        return movementContext(status, nowMs)?.atMs ?: 0L
    }

    fun hasFreshExerciseContext(latest: HealthMetricsLatest, nowMs: Long): Boolean {
        return hasFreshExerciseContext(
            activityState = latest.activityState,
            exerciseType = latest.exerciseType,
            activityAtMs = latest.activityAtMs,
            nowMs = nowMs
        )
    }

    fun hasFreshExerciseContext(status: ClawHarkStatus, nowMs: Long): Boolean {
        return hasFreshExerciseContext(
            activityState = status.activityState,
            exerciseType = status.exerciseType,
            activityAtMs = status.activityAtMs,
            nowMs = nowMs
        )
    }

    fun hasFreshExerciseContext(
        activityState: String?,
        exerciseType: String?,
        activityAtMs: Long,
        nowMs: Long
    ): Boolean {
        if (isBikingContextFresh(activityState, exerciseType, activityAtMs, nowMs)) return true
        if (!isExerciseContextFresh(activityAtMs, nowMs)) return false
        return !exerciseType.isNullOrBlank() ||
            activityState.orEmpty().uppercase(Locale.US).contains("EXERCISE") ||
            ExercisePresentation.isBikingActivityState(activityState)
    }

    fun freshUnderlyingMovementContext(
        stepsPerMin: Double?,
        stepsPerMinAtMs: Long,
        distanceMPerMin: Double?,
        distanceMPerMinAtMs: Long,
        caloriesPerMin: Double?,
        caloriesPerMinAtMs: Long,
        activityState: String?,
        activityAtMs: Long,
        nowMs: Long
    ): MovementContextEvidence? {
        return buildList {
            movementRateContext(
                stepsPerMin = stepsPerMin,
                stepsPerMinAtMs = stepsPerMinAtMs,
                distanceMPerMin = distanceMPerMin,
                distanceMPerMinAtMs = distanceMPerMinAtMs,
                caloriesPerMin = caloriesPerMin,
                caloriesPerMinAtMs = caloriesPerMinAtMs,
                nowMs = nowMs
            )?.let(::add)
            activityMovementContextAtMs(activityState, activityAtMs, nowMs)
                .takeIf { it > 0L }
                ?.let { add(MovementContextEvidence(it, MOVEMENT_SOURCE_ACTIVITY)) }
        }.maxWithOrNull(MOVEMENT_CONTEXT_COMPARATOR)
    }

    fun isNonExerciseMovementActivityState(activityState: String?): Boolean {
        val state = activityState.orEmpty()
        if (state.uppercase(Locale.US).contains("EXERCISE")) return false
        if (ExercisePresentation.isBikingActivityState(state)) return false
        return HealthMetricsMath.isMovementActive(
            stepsPerMin = null,
            distanceMPerMin = null,
            caloriesPerMin = null,
            activityState = state
        )
    }

    fun stressSignal(latest: HealthMetricsLatest, nowMs: Long): List<String> {
        val items = mutableListOf<String>()
        val heartRateSampleQualityAllowsAccepted = sampleQualityAllowsAcceptedCurrentSample(
            latest.heartRateSampleQuality
        )
        val hrvSampleQualityAllowsAccepted = sampleQualityAllowsAcceptedCurrentSample(latest.hrvSampleQuality)
        val edaSampleQualityAllowsAccepted = sampleQualityAllowsAcceptedCurrentSample(latest.edaSampleQuality)
        val heartRateBpm = acceptedHeartRateBpmOrNull(latest.heartRateBpm)
            ?.takeIf { heartRateSampleQualityAllowsAccepted }
        val heartRateAvg1mBpm = HealthMetricsMath.acceptedRollingHeartRateAvg1mBpmOrNull(
            latest.heartRateAvg1mBpm,
            latest.heartRateSamples1m
        )
        val heartRateAvg5mBpm = HealthMetricsMath.acceptedRollingHeartRateAvg5mBpmOrNull(
            latest.heartRateAvg5mBpm,
            latest.heartRateSamples5m
        )
        val heartRateTrendBpmPerMin = HealthMetricsMath.acceptedRollingHeartRateTrendBpmPerMinOrNull(
            latest.heartRateTrendBpmPerMin,
            latest.heartRateSamples5m
        )
        val heartRateBaselineBpm = acceptedHeartRateBpmOrNull(latest.heartRateBaselineBpm)
        val hrvHasEvidenceProvenance = hasHrvEvidenceProvenance(
            hrvAvailable = latest.hrvAvailable,
            hrvSource = latest.hrvSource
        )
        val hrvRmssdMs = acceptedHrvRmssdMsOrNull(latest.hrvRmssdMs)
            ?.takeIf { hrvHasEvidenceProvenance && hrvSampleQualityAllowsAccepted }
        val hrvAvg1mMs = HealthMetricsMath.acceptedRollingHrvAvg1mMsOrNull(
            latest.hrvAvg1mMs,
            latest.hrvSamples1m
        )
        val hrvAvg5mMs = HealthMetricsMath.acceptedRollingHrvAvg5mMsOrNull(
            latest.hrvAvg5mMs,
            latest.hrvSamples5m
        )
        val hrvTrendMsPerMin = HealthMetricsMath.acceptedRollingHrvTrendMsPerMinOrNull(
            latest.hrvTrendMsPerMin,
            latest.hrvSamples5m
        )
        val hrvBaselineRmssdMs = acceptedHrvRmssdMsOrNull(latest.hrvBaselineRmssdMs)
        val edaHasEvidenceProvenance = hasEdaEvidenceProvenance(
            edaAvailable = latest.edaAvailable,
            edaSource = latest.edaSource
        )
        val edaSkinConductanceUs = HealthMetricsMath.acceptedEdaSkinConductanceUsOrNull(latest.edaSkinConductanceUs)
            ?.takeIf { edaHasEvidenceProvenance && edaSampleQualityAllowsAccepted }
        val hrTimestampFresh = hasHeartRateEvidenceProvenance(
            heartRateAvailable = latest.heartRateAvailable,
            heartRateSource = latest.heartRateSource
        ) &&
            latest.heartRateBpm != null &&
            isHeartRateFresh(latest.heartRateAtMs, nowMs)
        val hrTimestampFuture = hasHeartRateEvidenceProvenance(
            heartRateAvailable = latest.heartRateAvailable,
            heartRateSource = latest.heartRateSource
        ) &&
            latest.heartRateBpm != null &&
            latest.heartRateAtMs > nowMs
        val hrFresh = hrTimestampFresh && heartRateBpm != null
        val hrSourceMissingCurrentFault = latest.heartRateAvailable &&
            latest.heartRateSource.isNullOrBlank() &&
            heartRateBpm != null &&
            latest.heartRateAtMs > 0L &&
            (isHeartRateFresh(latest.heartRateAtMs, nowMs) || latest.heartRateAtMs > nowMs)
        val hrSampleQualityRejected = hrTimestampFresh &&
            !heartRateSampleQualityAllowsAccepted &&
            latest.heartRateSampleQuality != null
        val hrValueRejected = hrTimestampFresh && heartRateSampleQualityAllowsAccepted && heartRateBpm == null
        val rejectedHrFresh = isRejectedHeartRateFresh(latest, nowMs)
        val hrvTimestampFresh = hrvHasEvidenceProvenance &&
            latest.hrvRmssdMs != null &&
            isHrvFresh(latest.hrvAtMs, nowMs)
        val hrvSourceMissingSample = hasSourceMissingHrvSample(
            hrvAvailable = latest.hrvAvailable,
            hrvSource = latest.hrvSource,
            hrvRmssdMs = latest.hrvRmssdMs,
            hrvAtMs = latest.hrvAtMs
        )
        val hrvTimestampFuture = (hrvHasEvidenceProvenance || hrvSourceMissingSample) &&
            latest.hrvRmssdMs != null &&
            latest.hrvAtMs > nowMs
        val hrvSourceMissingCurrentFault = hrvSourceMissingSample &&
            (isHrvFresh(latest.hrvAtMs, nowMs) || latest.hrvAtMs > nowMs)
        val hrvSampleQualityRejected = hrvTimestampFresh &&
            !hrvSampleQualityAllowsAccepted &&
            latest.hrvSampleQuality != null
        val hrvValueRejected = hrvTimestampFresh && hrvSampleQualityAllowsAccepted && hrvRmssdMs == null
        val hrvFresh = hrvTimestampFresh &&
            hrvRmssdMs != null &&
            HealthMetricsMath.isHrvSampleQualityUsable(latest.hrvQuality)
        val hrvQualityRejected = hrvTimestampFresh &&
            hrvSampleQualityAllowsAccepted &&
            hrvRmssdMs != null &&
            !HealthMetricsMath.isHrvSampleQualityUsable(latest.hrvQuality)
        val rejectedHrvFresh = isRejectedHrvFresh(latest, nowMs)
        val edaTimestampFresh = edaHasEvidenceProvenance &&
            latest.edaSkinConductanceUs != null &&
            isEdaFresh(latest.edaAtMs, nowMs)
        val edaFresh = edaTimestampFresh && edaSkinConductanceUs != null
        val edaValueRejected = edaTimestampFresh && edaSampleQualityAllowsAccepted && edaSkinConductanceUs == null
        val edaSampleQualityRejected = edaTimestampFresh &&
            !edaSampleQualityAllowsAccepted &&
            latest.edaSampleQuality != null
        val stepsRateFresh = isFreshPlausibleStepsRate(latest.stepsPerMin, latest.stepsPerMinAtMs, nowMs)
        val distanceRateFresh = isFreshPlausibleDistanceRate(
            latest.distanceMPerMin,
            latest.distanceMPerMinAtMs,
            nowMs
        )
        val caloriesRateFresh = isFreshPlausibleCaloriesRate(
            latest.caloriesPerMin,
            latest.caloriesPerMinAtMs,
            nowMs
        )
        val movementFresh = movementContext(latest, nowMs) != null
        val activityFresh = isActivityFresh(latest.activityAtMs, nowMs)
        val exerciseFresh = hasFreshExerciseContext(latest, nowMs)
        val exerciseState = latest.activityState.orEmpty().uppercase(Locale.US).contains("EXERCISE") ||
            ExercisePresentation.isBikingActivityState(latest.activityState)
        val stressFresh = isStressFresh(latest.stressAtMs, nowMs)
        val invalidStressScoreFresh = isInvalidStressScoreFresh(latest, nowMs)
        val stressAlignment = stressSignalAlignmentOrNull(latest.stressSignalAlignment)

        if (invalidStressScoreFresh) {
            latest.stressScore?.let { items += "stress_invalid_score=$it" }
        }
        if (stressFresh && stressAlignment != null) {
            items += "stress_alignment=$stressAlignment"
            stressSignalConfidenceAdjustmentOrNull(latest.stressSignalConfidenceAdjustment)
                ?.let { items += "stress_conf_adj=${String.format(Locale.US, "%.2f", it)}" }
            stressSignalSkewMsOrNull(latest.stressSignalSkewMs)
                ?.let { items += "stress_skew_ms=$it" }
        }
        if (hrFresh) {
            heartRateBpm?.let { items += "hr=${heartRateDisplayBpm(it)}" }
            if (hrSourceMissingCurrentFault) {
                items += "hr_source_missing"
            } else {
                latest.heartRateSource
                    ?.toSignalToken()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { items += "hr_source=$it" }
            }
            latest.heartRateAccuracy
                ?.toSignalToken()
                ?.takeIf { it.isNotEmpty() }
                ?.let { items += "hr_accuracy=$it" }
            heartRateAvg1mBpm?.let { items += "hr_1m=${heartRateDisplayBpm(it)}" }
            heartRateAvg5mBpm?.let { items += "hr_5m=${heartRateDisplayBpm(it)}" }
            HealthMetricsMath.heartRateRecentRiseBpmOrNull(
                bpm = heartRateBpm,
                avg5mBpm = heartRateAvg5mBpm,
                samples5m = latest.heartRateSamples5m
            )?.let { items += "hr_recent_rise=${String.format(Locale.US, "%.0f", it)}bpm" }
            heartRateTrendBpmPerMin?.let { trend ->
                if (abs(trend) >= 0.1) items += "hr_trend=${String.format(Locale.US, "%.1f", trend)}"
            }
            heartRateBaselineBpm?.let {
                items += "hr_base=${it.toInt()}"
                if (latest.heartRateBaselineSamples > 0) items += "hr_base_n=${latest.heartRateBaselineSamples}"
            }
        }
        if (hrValueRejected) {
            items += "hr_invalid_value"
        }
        if (hrSampleQualityRejected) {
            latest.heartRateSampleQuality
                ?.toSignalToken()
                ?.takeIf { it.isNotEmpty() }
                ?.let { items += "hr_sample_rejected=$it" }
        }
        if (!hrFresh && hrSourceMissingCurrentFault) {
            items += "hr_source_missing"
        }
        if (hrTimestampFuture) {
            items += "hr_timestamp=future"
        }

        if (rejectedHrFresh) {
            latest.heartRateRejectedReason
                ?.toSignalToken()
                ?.takeIf { it.isNotEmpty() }
                ?.let { items += "hr_rejected=$it" }
            rejectedHeartRateBpmDiagnosticOrNull(
                latest.heartRateRejectedBpm,
                latest.heartRateRejectedReason
            )
                ?.let { items += "hr_rejected_bpm=${it.toInt()}" }
            latest.heartRateRejectedSource
                ?.toSignalToken()
                ?.takeIf { it.isNotEmpty() }
                ?.let { items += "hr_rejected_source=$it" }
            latest.heartRateRejectedAccuracy
                ?.toSignalToken()
                ?.takeIf { it.isNotEmpty() }
                ?.let { items += "hr_rejected_accuracy=$it" }
        }
        if (!hrFresh) {
            val availabilityDiagnostic = HeartRateAvailabilityCopy.freshDiagnostic(
                heartRateAvailable = latest.heartRateAvailable,
                passiveHeartRateAvailable = latest.passiveHeartRateAvailable,
                source = latest.heartRateAvailabilitySource,
                reason = latest.heartRateAvailabilityReason,
                atMs = latest.heartRateAvailabilityAtMs,
                passiveSource = latest.passiveHeartRateAvailabilitySource,
                passiveReason = latest.passiveHeartRateAvailabilityReason,
                passiveAtMs = latest.passiveHeartRateAvailabilityAtMs,
                nowMs = nowMs
            )
            val availabilityReason = availabilityDiagnostic?.reason?.let {
                heartRateUnavailableReasonSignalToken(reason = it)
            }
            if (availabilityReason != null) {
                items += "hr_unavailable_reason=$availabilityReason"
                availabilityDiagnostic.source
                    ?.toSignalToken()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { items += "hr_availability_source=$it" }
            }
        }

        if (hrvFresh) {
            hrvRmssdMs?.let { items += "rmssd=${it.toInt()}" }
            latest.hrvSource
                ?.toSignalToken()
                ?.takeIf { it.isNotEmpty() }
                ?.let { items += "hrv_source=$it" }
            hrvAvg1mMs?.let { items += "rmssd_1m=${it.toInt()}" }
            hrvAvg5mMs?.let { items += "rmssd_5m=${it.toInt()}" }
            HealthMetricsMath.hrvRecentDropPctOrNull(
                rmssdMs = hrvRmssdMs,
                avg5mMs = hrvAvg5mMs,
                samples5m = latest.hrvSamples5m
            )?.let { items += "rmssd_recent_drop=${String.format(Locale.US, "%.0f", it)}pct" }
            hrvTrendMsPerMin?.let { trend ->
                if (abs(trend) >= 0.1) items += "rmssd_trend=${String.format(Locale.US, "%.1f", trend)}"
            }
            hrvSdnnMsDiagnosticOrNull(latest.hrvSdnnMs)?.let { items += "sdnn=${it.toInt()}" }
            hrvPnn50PctDiagnosticOrNull(latest.hrvPnn50Pct)
                ?.let { items += "pnn50=${String.format(Locale.US, "%.0f", it)}pct" }
            latest.hrvQuality?.let { items += "hrv_q=${String.format(Locale.US, "%.2f", it)}" }
            val cleanRrCount = latest.hrvCleanRrCount.takeIf { it >= 0 }
            val rawRrCount = latest.hrvRawRrCount.takeIf { it >= 0 }
            if (cleanRrCount != null && rawRrCount != null && (cleanRrCount > 0 || rawRrCount > 0)) {
                items += "hrv_rr=$cleanRrCount/$rawRrCount"
            }
            if (latest.hrvLowConfidenceRrCount > 0) {
                items += "hrv_low_conf_rr=${latest.hrvLowConfidenceRrCount}"
            }
            hrvBaselineRmssdMs?.let {
                items += "rmssd_base=${it.toInt()}"
                if (latest.hrvBaselineSamples > 0) items += "rmssd_base_n=${latest.hrvBaselineSamples}"
            }
        } else if (hrvSourceMissingCurrentFault) {
            items += "hrv_source_missing"
        } else if (hrvValueRejected) {
            items += "hrv_invalid_value"
        } else if (hrvSampleQualityRejected) {
            latest.hrvSampleQuality
                ?.toSignalToken()
                ?.takeIf { it.isNotEmpty() }
                ?.let { items += "hrv_sample_rejected=$it" }
        } else if (hrvQualityRejected) {
            val quality = latest.hrvQuality
            if (quality == null) {
                items += "hrv_q_rejected=missing"
            } else {
                items += if (quality.isFinite() && quality in 0.0..1.0) {
                    "hrv_q_rejected=${String.format(Locale.US, "%.2f", quality)}"
                } else {
                    "hrv_q_rejected=invalid"
                }
            }
        }
        if (hrvTimestampFuture) {
            items += "hrv_timestamp=future"
        }

        if (rejectedHrvFresh) {
            latest.hrvRmssdRejectedReason
                ?.toSignalToken()
                ?.takeIf { it.isNotEmpty() }
                ?.let { items += "hrv_rejected=$it" }
            latest.hrvRmssdRejectedSource
                ?.toSignalToken()
                ?.takeIf { it.isNotEmpty() }
                ?.let { items += "hrv_rejected_source=$it" }
            val rejectedReferenceHeartRateBpm =
                acceptedHeartRateBpmOrNull(latest.hrvRmssdRejectedReferenceHeartRateBpm)
            rejectedReferenceHeartRateBpm?.let { items += "hrv_rejected_ref_hr=${heartRateDisplayBpm(it)}" }
            if (rejectedReferenceHeartRateBpm != null) {
                latest.hrvRmssdRejectedReferenceHeartRateSource
                    ?.toSignalToken()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { items += "hrv_rejected_ref_source=$it" }
            }
            latest.hrvRmssdRejectedMs
                ?.takeIf { it.isFinite() }
                ?.let { items += "rmssd_rejected=${it.toInt()}" }
            hrvQualityDiagnosticOrNull(latest.hrvRmssdRejectedQuality)
                ?.let { items += "hrv_rejected_q=${String.format(Locale.US, "%.2f", it)}" }
            val rejectedCleanRrCount = latest.hrvRmssdRejectedCleanRrCount.takeIf { it >= 0 }
            val rejectedRawRrCount = latest.hrvRmssdRejectedRawRrCount.takeIf { it >= 0 }
            if (
                rejectedCleanRrCount != null &&
                rejectedRawRrCount != null &&
                (rejectedCleanRrCount > 0 || rejectedRawRrCount > 0)
            ) {
                items += "hrv_rejected_rr=$rejectedCleanRrCount/$rejectedRawRrCount"
            }
            if (latest.hrvRmssdRejectedLowConfidenceRrCount > 0) {
                items += "hrv_rejected_low_conf_rr=${latest.hrvRmssdRejectedLowConfidenceRrCount}"
            }
        }
        if (!hrvFresh) {
            var availabilityReason: String? = null
            var availabilitySource: String? = null
            if (isHrvAvailabilityFresh(latest.hrvAvailabilityReason, latest.hrvAvailabilityAtMs, nowMs)) {
                availabilityReason = hrvUnavailableReasonSignalToken(latest.hrvAvailable, latest.hrvAvailabilityReason)
                availabilitySource = latest.hrvAvailabilitySource
                    ?.toSignalToken()
                    ?.takeIf { it.isNotEmpty() }
                if (
                    availabilityReason == "sensor_unavailable" &&
                    availabilitySource == "android_sensor_manager" &&
                    rejectedHrvFresh &&
                    latest.hrvRmssdRejectedSource == SAMSUNG_HEALTH_SENSOR_HRV_SOURCE
                ) {
                    availabilityReason = null
                    availabilitySource = null
                }
            }
            if (
                availabilityReason == null &&
                !latest.hrvAvailable &&
                latest.rawHeartBeatSensorAvailable == true &&
                isHrvSensorCapabilityFresh(latest.androidSensorCapabilitiesAtMs, nowMs)
            ) {
                availabilityReason = "waiting_for_beat_events"
                availabilitySource = "android_sensor_manager"
            }
            if (
                availabilityReason == null &&
                !latest.hrvAvailable &&
                latest.rawHeartBeatSensorAvailable == false &&
                isHrvSensorCapabilityFresh(latest.androidSensorCapabilitiesAtMs, nowMs)
            ) {
                if (
                    !rejectedHrvFresh ||
                    latest.hrvRmssdRejectedSource != SAMSUNG_HEALTH_SENSOR_HRV_SOURCE
                ) {
                    availabilityReason = "sensor_unavailable"
                    availabilitySource = "android_sensor_manager"
                }
            }
            if (availabilityReason != null) {
                items += if (latest.hrvAvailable) {
                    "hrv_waiting_reason=$availabilityReason"
                } else {
                    "hrv_unavailable_reason=$availabilityReason"
                }
                availabilitySource?.let { items += "hrv_availability_source=$it" }
            }
        }

        if (edaFresh) {
            edaSkinConductanceUs?.let { items += "eda=${String.format(Locale.US, "%.2f", it)}" }
            latest.edaStatus?.let { items += "eda_status=$it" }
            latest.edaSource
                ?.toSignalToken()
                ?.takeIf { it.isNotEmpty() }
                ?.let { items += "eda_source=$it" }
        } else if (edaValueRejected) {
            items += "eda_invalid_value"
        } else if (edaSampleQualityRejected) {
            latest.edaSampleQuality
                ?.toSignalToken()
                ?.takeIf { it.isNotEmpty() }
                ?.let { items += "eda_sample_rejected=$it" }
        } else if (
            isEdaFresh(latest.edaAvailabilityAtMs, nowMs) &&
            !latest.edaAvailabilityReason.isNullOrBlank()
        ) {
            latest.edaAvailabilityReason
                ?.toSignalToken()
                ?.takeIf { it.isNotEmpty() && it != "sample_accepted" }
                ?.let {
                    items += if (latest.edaAvailable) {
                        "eda_waiting_reason=$it"
                    } else {
                        "eda_unavailable_reason=$it"
                    }
                }
            latest.edaAvailabilitySource
                ?.toSignalToken()
                ?.takeIf { it.isNotEmpty() }
                ?.let { items += "eda_availability_source=$it" }
        }

        if (movementFresh) {
            items += "movement=active"
            latest.stepsPerMin
                ?.takeIf { stepsRateFresh }
                ?.let { items += "steps_per_min=${String.format(Locale.US, "%.1f", it)}" }
            latest.distanceMPerMin
                ?.takeIf { distanceRateFresh }
                ?.let { items += "distance_m_per_min=${String.format(Locale.US, "%.1f", it)}" }
            latest.caloriesPerMin
                ?.takeIf { caloriesRateFresh }
                ?.let { items += "calories_per_min=${String.format(Locale.US, "%.1f", it)}" }
        }

        if (activityFresh) {
            latest.exerciseType
                ?.takeIf { exerciseFresh }
                ?.toSignalValueToken()
                ?.let { items += "exercise=$it" }
            if (
                exerciseFresh &&
                latest.exerciseType.isNullOrBlank() &&
                ExercisePresentation.isBikingActivityState(latest.activityState)
            ) {
                items += "exercise=BIKING"
            }
            latest.activityState
                ?.takeIf { !exerciseState || exerciseFresh }
                ?.toSignalValueToken()
                ?.let { items += "activity=$it" }
        }

        return items
    }

    private fun String.toSignalToken(): String {
        return trim()
            .lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
    }

    private fun String.toSignalValueToken(): String? {
        val token = trim()
            .replace(Regex("[^A-Za-z0-9_]+"), "_")
            .replace(Regex("_+"), "_")
            .trim('_')
        if (token.isEmpty() || token.length > MAX_SIGNAL_VALUE_TOKEN_CHARS) return null
        if (!token.any { it.isLetter() }) return null
        return token
    }

    private fun hrvUnavailableReasonSignalToken(hrvAvailable: Boolean, reason: String?): String? {
        val token = reason?.toSignalToken()?.takeIf { it.isNotEmpty() } ?: return null
        if (token == "sample_accepted") return null
        if (hrvAvailable && token == "beat_events_observed") return null
        return token
    }

    private fun isLongLivedHrvAvailabilityReason(reason: String?): Boolean {
        val token = reason?.toSignalToken()?.takeIf { it.isNotEmpty() } ?: return false
        if (token == "sample_accepted" || token == "beat_events_observed") return false
        return token == "waiting_for_beat_events" ||
            token == "sensor_unavailable" ||
            token.contains("permission") ||
            token.contains("body_sensors") ||
            token.contains("read_heart_rate") ||
            token.contains("off_body") ||
            token.contains("off_wrist") ||
            token == "unavailable_device_off_body"
    }

    private fun heartRateUnavailableReasonSignalToken(reason: String?): String? {
        return reason?.toSignalToken()?.takeIf { it.isNotEmpty() }
    }

    private fun activityMovementContextAtMs(activityState: String?, activityAtMs: Long, nowMs: Long): Long {
        if (!isMovementContextFresh(activityAtMs, nowMs)) return 0L
        return if (isNonExerciseMovementActivityState(activityState)) {
            activityAtMs
        } else {
            0L
        }
    }

    private fun summaryMovementContextAtMs(
        movementActive: Boolean,
        movementAtMs: Long,
        hasUnderlyingMovementDetail: Boolean,
        nowMs: Long
    ): Long {
        if (!movementActive || hasUnderlyingMovementDetail) return 0L
        return movementAtMs.takeIf { isMovementContextFresh(it, nowMs) } ?: 0L
    }

    private fun movementContext(
        stepsPerMin: Double?,
        stepsPerMinAtMs: Long,
        distanceMPerMin: Double?,
        distanceMPerMinAtMs: Long,
        caloriesPerMin: Double?,
        caloriesPerMinAtMs: Long,
        activityState: String?,
        activityAtMs: Long,
        movementActive: Boolean,
        movementAtMs: Long,
        hasUnderlyingMovementDetail: Boolean,
        nowMs: Long
    ): MovementContextEvidence? {
        return buildList {
            freshUnderlyingMovementContext(
                stepsPerMin = stepsPerMin,
                stepsPerMinAtMs = stepsPerMinAtMs,
                distanceMPerMin = distanceMPerMin,
                distanceMPerMinAtMs = distanceMPerMinAtMs,
                caloriesPerMin = caloriesPerMin,
                caloriesPerMinAtMs = caloriesPerMinAtMs,
                activityState = activityState,
                activityAtMs = activityAtMs,
                nowMs = nowMs
            )?.let(::add)
            summaryMovementContextAtMs(
                movementActive = movementActive,
                movementAtMs = movementAtMs,
                hasUnderlyingMovementDetail = hasUnderlyingMovementDetail,
                nowMs = nowMs
            )
                .takeIf { it > 0L }
                ?.let { add(MovementContextEvidence(it, MOVEMENT_SOURCE_SUMMARY)) }
        }.maxWithOrNull(MOVEMENT_CONTEXT_COMPARATOR)
    }

    private fun HealthMetricsLatest.hasUnderlyingMovementDetail(): Boolean {
        return stepsPerMin != null ||
            stepsPerMinAtMs > 0L ||
            distanceMPerMin != null ||
            distanceMPerMinAtMs > 0L ||
            caloriesPerMin != null ||
            caloriesPerMinAtMs > 0L ||
            !activityState.isNullOrBlank() ||
            activityAtMs > 0L
    }

    private fun ClawHarkStatus.hasUnderlyingMovementDetail(): Boolean {
        return stepsPerMin != null ||
            stepsPerMinAtMs > 0L ||
            distanceMPerMin != null ||
            distanceMPerMinAtMs > 0L ||
            caloriesPerMin != null ||
            caloriesPerMinAtMs > 0L ||
            !activityState.isNullOrBlank() ||
            activityAtMs > 0L
    }

    fun movementRateContextAtMs(
        stepsPerMin: Double?,
        stepsPerMinAtMs: Long,
        distanceMPerMin: Double?,
        distanceMPerMinAtMs: Long,
        caloriesPerMin: Double?,
        caloriesPerMinAtMs: Long,
        nowMs: Long
    ): Long {
        return movementRateContext(
            stepsPerMin = stepsPerMin,
            stepsPerMinAtMs = stepsPerMinAtMs,
            distanceMPerMin = distanceMPerMin,
            distanceMPerMinAtMs = distanceMPerMinAtMs,
            caloriesPerMin = caloriesPerMin,
            caloriesPerMinAtMs = caloriesPerMinAtMs,
            nowMs = nowMs
        )?.atMs ?: 0L
    }

    private fun movementRateContext(
        stepsPerMin: Double?,
        stepsPerMinAtMs: Long,
        distanceMPerMin: Double?,
        distanceMPerMinAtMs: Long,
        caloriesPerMin: Double?,
        caloriesPerMinAtMs: Long,
        nowMs: Long
    ): MovementContextEvidence? {
        val stepsAtMs = stepsPerMin
            ?.takeIf { isFreshPlausibleStepsRate(it, stepsPerMinAtMs, nowMs) }
            ?.let { stepsPerMinAtMs }
            ?: 0L
        val distanceAtMs = distanceMPerMin
            ?.takeIf { isFreshPlausibleDistanceRate(it, distanceMPerMinAtMs, nowMs) }
            ?.let { distanceMPerMinAtMs }
            ?: 0L
        val caloriesAtMs = caloriesPerMin
            ?.takeIf { isFreshPlausibleCaloriesRate(it, caloriesPerMinAtMs, nowMs) }
            ?.let { caloriesPerMinAtMs }
            ?: 0L
        return listOf(
            MovementContextEvidence(stepsAtMs, MOVEMENT_SOURCE_STEPS),
            MovementContextEvidence(distanceAtMs, MOVEMENT_SOURCE_DISTANCE),
            MovementContextEvidence(caloriesAtMs, MOVEMENT_SOURCE_CALORIES)
        )
            .filter { it.atMs > 0L }
            .maxWithOrNull(MOVEMENT_CONTEXT_COMPARATOR)
    }

    private fun movementSourcePriority(source: String): Int {
        return when (source) {
            MOVEMENT_SOURCE_STEPS -> 5
            MOVEMENT_SOURCE_DISTANCE -> 4
            MOVEMENT_SOURCE_CALORIES -> 3
            MOVEMENT_SOURCE_ACTIVITY -> 2
            MOVEMENT_SOURCE_SUMMARY -> 1
            else -> 0
        }
    }

    private val MOVEMENT_CONTEXT_COMPARATOR = compareBy<MovementContextEvidence> { it.atMs }
        .thenBy { movementSourcePriority(it.source) }

    private const val MOVEMENT_SOURCE_STEPS = "steps_per_min"
    private const val MOVEMENT_SOURCE_DISTANCE = "distance_m_per_min"
    private const val MOVEMENT_SOURCE_CALORIES = "calories_per_min"
    private const val MOVEMENT_SOURCE_ACTIVITY = "activity_state"
    private const val MOVEMENT_SOURCE_SUMMARY = "summary"
    private const val MAX_SIGNAL_VALUE_TOKEN_CHARS = 96
}

internal fun freshAcceptedHeartRateBpmOrNull(
    heartRateAvailable: Boolean,
    heartRateBpm: Double?,
    heartRateAtMs: Long,
    nowMs: Long,
    heartRateSource: String? = null,
    heartRateSampleQuality: String? = null
): Double? {
    if (!hasHeartRateEvidenceProvenance(heartRateAvailable, heartRateSource)) return null
    if (!sampleQualityAllowsAcceptedCurrentSample(heartRateSampleQuality)) return null
    return acceptedHeartRateBpmOrNull(heartRateBpm)
        ?.takeIf { HealthSignalFreshness.isHeartRateFresh(heartRateAtMs, nowMs) }
}

internal fun freshAcceptedHrvRmssdOrNull(
    hrvAvailable: Boolean,
    hrvRmssdMs: Double?,
    hrvAtMs: Long,
    hrvQuality: Double?,
    nowMs: Long,
    hrvSampleQuality: String? = null,
    hrvSource: String? = null
): Double? {
    if (!hasHrvEvidenceProvenance(hrvAvailable, hrvSource)) return null
    if (!sampleQualityAllowsAcceptedCurrentSample(hrvSampleQuality)) return null
    if (!HealthMetricsMath.isHrvSampleQualityUsable(hrvQuality)) return null
    return acceptedHrvRmssdMsOrNull(hrvRmssdMs)
        ?.takeIf { HealthSignalFreshness.isHrvFresh(hrvAtMs, nowMs) }
}

internal fun freshDisplayHrvRmssdOrNull(
    hrvAvailable: Boolean,
    hrvRmssdMs: Double?,
    hrvAtMs: Long,
    hrvQuality: Double?,
    nowMs: Long,
    hrvSampleQuality: String? = null,
    hrvSource: String? = null
): Double? {
    if (!hasHrvEvidenceProvenance(hrvAvailable, hrvSource)) return null
    if (!sampleQualityAllowsAcceptedCurrentSample(hrvSampleQuality)) return null
    if (!HealthMetricsMath.isHrvSampleQualityDisplayable(hrvQuality)) return null
    return acceptedHrvRmssdMsOrNull(hrvRmssdMs)
        ?.takeIf { HealthSignalFreshness.isHrvFresh(hrvAtMs, nowMs) }
}

internal fun hasHrvEvidenceProvenance(
    hrvAvailable: Boolean,
    hrvSource: String?
): Boolean {
    return hrvAvailable && !hrvSource.isNullOrBlank()
}

internal fun hasSourceMissingHrvSample(
    hrvAvailable: Boolean,
    hrvSource: String?,
    hrvRmssdMs: Double?,
    hrvAtMs: Long
): Boolean {
    return !hasHrvEvidenceProvenance(hrvAvailable, hrvSource) &&
        hrvAvailable &&
        hrvSource.isNullOrBlank() &&
        hrvRmssdMs != null &&
        hrvAtMs > 0L
}

internal fun hasHeartRateEvidenceProvenance(
    heartRateAvailable: Boolean,
    heartRateSource: String?
): Boolean {
    return heartRateAvailable || !heartRateSource.isNullOrBlank()
}

internal fun hasEdaEvidenceProvenance(
    edaAvailable: Boolean,
    edaSource: String?
): Boolean {
    return edaAvailable && !edaSource.isNullOrBlank()
}

internal fun heartRateSourceMissingAuditLineOrNull(status: ClawHarkStatus, nowMs: Long): String? {
    if (!status.heartRateSource.isNullOrBlank()) return null
    val freshHeartRate = freshAcceptedHeartRateBpmOrNull(
        heartRateAvailable = status.heartRateAvailable,
        heartRateBpm = status.heartRateBpm,
        heartRateAtMs = status.heartRateAtMs,
        nowMs = nowMs,
        heartRateSource = status.heartRateSource,
        heartRateSampleQuality = status.heartRateSampleQuality
    )
    return if (freshHeartRate != null) HR_SOURCE_MISSING_AUDIT_LINE else null
}

internal fun hrvSourceMissingAuditLineOrNull(status: ClawHarkStatus, nowMs: Long): String? {
    val sourceMissing = status.hrvAvailable &&
        status.hrvSource.isNullOrBlank() &&
        status.hrvRmssdMs != null &&
        status.hrvAtMs > 0L
    return if (sourceMissing) HRV_SOURCE_MISSING_AUDIT_LINE else null
}

internal fun List<String>.withHealthSourceAuditLines(status: ClawHarkStatus, nowMs: Long): List<String> {
    val diagnostics = listOfNotNull(
        heartRateSourceMissingAuditLineOrNull(status, nowMs),
        hrvSourceMissingAuditLineOrNull(status, nowMs)
    )
    if (diagnostics.isEmpty()) return this
    return (this + diagnostics)
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinctBy { it.lowercase(Locale.US) }
}

private const val HR_SOURCE_MISSING_AUDIT_LINE = "HR source missing"
private const val HRV_SOURCE_MISSING_AUDIT_LINE = "HRV source missing"
