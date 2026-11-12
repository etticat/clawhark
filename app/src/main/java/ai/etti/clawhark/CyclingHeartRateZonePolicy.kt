package ai.etti.clawhark

import java.util.Locale

internal data class CyclingZoneWatchPresentation(
    val largeText: String,
    val shortText: String,
    val title: String,
    val detailText: String,
    val rangeValue: Float,
    val warning: Boolean,
    val accentColor: Int,
    val backgroundColor: Int,
    val metricScale: Float,
    val evidence: List<String>,
    val watchFaceLines: List<String>,
    val contentDescription: String
)

internal object CyclingHeartRateZonePolicy {
    const val MODE = "biking_hr"
    private const val INFERRED_CYCLING_MIN_DISTANCE_M_PER_MIN = 120.0
    private const val INFERRED_CYCLING_MAX_DISTANCE_M_PER_MIN = 650.0
    private const val INFERRED_CYCLING_MAX_STEPS_PER_MIN = 65.0
    private const val INFERRED_CYCLING_MIN_HEART_RATE_BPM = 90
    private const val INFERRED_CYCLING_MIN_CALORIES_PER_MIN_WITHOUT_DISTANCE = 5.5
    private const val TRUSTED_CYCLING_CONFIDENCE = 0.80

    fun isFreshBikingContext(status: ClawHarkStatus, nowMs: Long): Boolean {
        return trustedCyclingContext(status, nowMs) != null
    }

    fun isInferredCyclingContext(status: ClawHarkStatus, nowMs: Long): Boolean {
        return inferredCyclingContext(status, nowMs)
            ?.takeIf { it.confidence >= TRUSTED_CYCLING_CONFIDENCE } != null
    }

    private fun isExplicitFreshBikingContext(status: ClawHarkStatus, nowMs: Long): Boolean {
        return HealthSignalFreshness.isBikingContextFresh(
            activityState = status.activityState,
            exerciseType = status.exerciseType,
            activityAtMs = status.activityAtMs,
            nowMs = nowMs
        )
    }

    fun presentation(
        status: ClawHarkStatus,
        nowMs: Long,
        target: CyclingZoneTarget = CyclingZoneTarget.DEFAULT
    ): CyclingZoneWatchPresentation? {
        val context = trustedCyclingContext(status, nowMs) ?: return null
        val freshHr = freshHeartRate(status, nowMs)
        if (freshHr == null) {
            if (context.inferred) return null
            return waitingPresentation(heartRateWaitingLine(status, nowMs), context.label, target)
        }
        return freshPresentation(heartRateDisplayBpm(freshHr), context, target)
    }

    fun waitingPresentation(
        waitingLine: String,
        label: String = "Biking",
        target: CyclingZoneTarget = CyclingZoneTarget.DEFAULT
    ): CyclingZoneWatchPresentation {
        val targetLine = ExercisePresentation.cyclingZoneTargetLine(target)
        val watchFaceLines = listOf("Z2 --", targetLine, waitingLine)
        val evidence = listOf(label, waitingLine, targetLine)
        return CyclingZoneWatchPresentation(
            largeText = "Z2 --",
            shortText = "Z2 --",
            title = "Zone 2 target",
            detailText = evidence.joinToString(" · "),
            rangeValue = 0f,
            warning = false,
            accentColor = 0xFF7A8994.toInt(),
            backgroundColor = 0xFF020507.toInt(),
            metricScale = 0.96f,
            evidence = evidence,
            watchFaceLines = watchFaceLines,
            contentDescription = "Cycling zone 2 target ${target.lowBpm} to ${target.highBpm} bpm, $waitingLine"
        )
    }

    fun dynamicState(
        status: ClawHarkStatus,
        nowMs: Long,
        target: CyclingZoneTarget = CyclingZoneTarget.DEFAULT
    ): DynamicFaceState? {
        val presentation = presentation(status, nowMs, target) ?: return null
        val hasFreshHeartRate = presentation.largeText != "Z2 --"
        return DynamicFaceState(
            mode = MODE,
            priority = if (hasFreshHeartRate) 96 else 95,
            largeText = presentation.largeText,
            headline = presentation.watchFaceLines.drop(1).firstOrNull().orEmpty(),
            message = presentation.watchFaceLines.drop(2).joinToString("\n"),
            accentColor = presentation.accentColor,
            backgroundColor = presentation.backgroundColor,
            metricScale = presentation.metricScale,
            evidence = presentation.evidence,
            auditEvidence = presentation.evidence.withHealthSourceAuditLines(status, nowMs),
            minimal = true,
            watchFaceLines = presentation.watchFaceLines
        )
    }

    fun metricText(
        status: ClawHarkStatus,
        nowMs: Long,
        target: CyclingZoneTarget = CyclingZoneTarget.DEFAULT
    ): String? {
        return presentation(status, nowMs, target)?.shortText
    }

    fun contentDescription(
        status: ClawHarkStatus,
        nowMs: Long,
        target: CyclingZoneTarget = CyclingZoneTarget.DEFAULT
    ): String? {
        return presentation(status, nowMs, target)?.contentDescription
    }

    fun rangeValue(
        status: ClawHarkStatus,
        nowMs: Long,
        target: CyclingZoneTarget = CyclingZoneTarget.DEFAULT
    ): Float? {
        return presentation(status, nowMs, target)?.rangeValue
    }

    private fun freshPresentation(
        displayBpm: Int,
        context: CyclingContext,
        target: CyclingZoneTarget
    ): CyclingZoneWatchPresentation {
        val zone = ExercisePresentation.cyclingHeartRateZone(displayBpm, target)
        val evidence = listOf(
            context.label,
            "HR $displayBpm",
            "Zone ${zone.zone}",
            zone.targetLine,
            zone.guidanceLine
        ) + context.auditEvidence
        return CyclingZoneWatchPresentation(
            largeText = zone.line,
            shortText = zone.line,
            title = zone.label,
            detailText = evidence.joinToString(" · "),
            rangeValue = effortRangeValue(displayBpm, target),
            warning = false,
            accentColor = accentColor(zone.zone),
            backgroundColor = backgroundColor(zone.zone),
            metricScale = metricScale(zone.zone),
            evidence = evidence,
            watchFaceLines = listOf(zone.line, zone.guidanceLine, zone.targetLine),
            contentDescription = "Cycling heart rate $displayBpm bpm, zone ${zone.zone}, target zone 2 " +
                "${target.lowBpm} to ${target.highBpm} bpm"
        )
    }

    private fun trustedCyclingContext(status: ClawHarkStatus, nowMs: Long): CyclingContext? {
        if (isExplicitFreshBikingContext(status, nowMs)) {
            return CyclingContext(
                label = "Biking",
                inferred = false,
                confidence = 0.98,
                source = "explicit_activity"
            )
        }
        return inferredCyclingContext(status, nowMs)
            ?.takeIf { it.confidence >= TRUSTED_CYCLING_CONFIDENCE }
    }

    private fun inferredCyclingContext(status: ClawHarkStatus, nowMs: Long): CyclingContext? {
        if (freshActivityContradictsCycling(status, nowMs)) return null
        val displayBpm = freshHeartRate(status, nowMs)
            ?.let(::heartRateDisplayBpm)
            ?.takeIf { it >= INFERRED_CYCLING_MIN_HEART_RATE_BPM }
            ?: return null
        val distanceMPerMin = HealthSignalFreshness.freshPlausibleDistanceRateOrNull(
            status.distanceMPerMin,
            status.distanceMPerMinAtMs,
            nowMs
        )?.takeIf { it in INFERRED_CYCLING_MIN_DISTANCE_M_PER_MIN..INFERRED_CYCLING_MAX_DISTANCE_M_PER_MIN }
        val stepsPerMin = freshCyclingStepRateOrNull(status, nowMs)
        if (stepsPerMin != null && stepsPerMin > INFERRED_CYCLING_MAX_STEPS_PER_MIN) return null
        val caloriesPerMin = HealthSignalFreshness.freshPlausibleCaloriesRateOrNull(
            status.caloriesPerMin,
            status.caloriesPerMinAtMs,
            nowMs
        )
        val inferredFromEnergy = distanceMPerMin == null &&
            caloriesPerMin != null &&
            caloriesPerMin >= INFERRED_CYCLING_MIN_CALORIES_PER_MIN_WITHOUT_DISTANCE &&
            stepsPerMin != null
        if (distanceMPerMin == null && !inferredFromEnergy) return null
        val source = when {
            distanceMPerMin != null && stepsPerMin != null && caloriesPerMin != null -> "distance_low_steps_energy"
            distanceMPerMin != null && stepsPerMin != null -> "distance_low_steps"
            inferredFromEnergy -> "stationary_energy_low_steps"
            distanceMPerMin != null -> "distance_only"
            else -> "unknown"
        }
        val confidence = when (source) {
            "distance_low_steps_energy" -> 0.88
            "distance_low_steps" -> 0.82
            "stationary_energy_low_steps" -> 0.82
            "distance_only" -> 0.68
            else -> 0.0
        }
        val evidence = buildList {
            if (distanceMPerMin != null) {
                add("distance ${distanceMPerMin.toInt()}/min")
            } else {
                add("ride-like energy")
            }
            stepsPerMin?.let { add("steps ${it.toInt()}/min") }
                ?: add("steps unavailable")
            caloriesPerMin?.let { add("cal ${it.toInt()}/min") }
            add("inferred HR $displayBpm")
            add("cycling confidence ${(confidence * 100.0).toInt()}%")
            add("cycling source $source")
        }
        return CyclingContext(
            label = "Cycling inferred",
            inferred = true,
            confidence = confidence,
            source = source,
            auditEvidence = evidence
        )
    }

    private fun activityContradictsCycling(activityState: String?): Boolean {
        val state = activityState.orEmpty().uppercase(Locale.US)
        if (state.isBlank()) return false
        return state.contains("WALK") ||
            state.contains("RUN") ||
            state.contains("FOOT") ||
            state.contains("STAIR") ||
            state.contains("VEHICLE") ||
            state.contains("DRIV") ||
            state.contains("CAR") ||
            state.contains("BUS") ||
            state.contains("TRAIN") ||
            state.contains("TRANSIT") ||
            state.contains("STILL") ||
            state.contains("ASLEEP")
    }

    private fun freshActivityContradictsCycling(status: ClawHarkStatus, nowMs: Long): Boolean {
        return HealthSignalFreshness.isMovementContextFresh(status.activityAtMs, nowMs) &&
            activityContradictsCycling(status.activityState)
    }

    private fun freshCyclingStepRateOrNull(status: ClawHarkStatus, nowMs: Long): Double? {
        return status.stepsPerMin
            ?.takeIf { it.isFinite() && it in 0.0..HealthMetricsMath.MAX_DAILY_STEPS_PER_MIN }
            ?.takeIf { HealthSignalFreshness.isMovementRateContextFresh(status.stepsPerMinAtMs, nowMs) }
    }

    private fun effortRangeValue(displayBpm: Int, target: CyclingZoneTarget): Float {
        val min = (target.lowBpm - 30).coerceAtLeast(60).toDouble()
        val max = (target.highBpm + 40).coerceAtMost(CyclingZoneTarget.MAX_BPM).toDouble()
        return (((displayBpm - min) / (max - min)) * 100.0)
            .coerceIn(0.0, 100.0)
            .toFloat()
    }

    private fun accentColor(zone: Int): Int {
        return when (zone) {
            1 -> 0xFF64B5F6.toInt()
            2 -> 0xFF5BD6AC.toInt()
            3 -> 0xFFFFC04D.toInt()
            else -> 0xFFFF6B35.toInt()
        }
    }

    private fun backgroundColor(zone: Int): Int {
        return when (zone) {
            1 -> 0xFF03101C.toInt()
            2 -> 0xFF03100D.toInt()
            3 -> 0xFF131006.toInt()
            else -> 0xFF180805.toInt()
        }
    }

    private fun metricScale(zone: Int): Float {
        return when (zone) {
            1 -> 0.96f
            2 -> 1.0f
            3 -> 1.04f
            else -> 1.08f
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

    private data class CyclingContext(
        val label: String,
        val inferred: Boolean,
        val confidence: Double,
        val source: String,
        val auditEvidence: List<String> = emptyList()
    )

    fun heartRateWaitingLine(status: ClawHarkStatus, nowMs: Long): String {
        return HeartRateRejectionCopy.futureTimestampWatchFaceLine(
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
    }
}
