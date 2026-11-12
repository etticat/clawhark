package ai.etti.clawhark

import java.util.Locale

enum class MovementMode {
    Still,
    Walking,
    Cycling,
    Exercise,
    Transit,
    Sleep,
    ActiveUnknown,
    Unknown
}

data class MovementModeDecision(
    val mode: MovementMode,
    val confidence: Double,
    val source: String,
    val suppressesMentalStress: Boolean,
    val evidence: List<String>
)

object MovementModePolicy {
    fun displayLabel(decision: MovementModeDecision): String {
        return when (decision.mode) {
            MovementMode.Walking -> "Walking"
            MovementMode.Cycling -> "Cycling"
            MovementMode.Exercise -> "Exercise"
            MovementMode.ActiveUnknown -> "Active"
            MovementMode.Still -> "Still"
            MovementMode.Transit -> "Transit"
            MovementMode.Sleep -> "Sleep"
            MovementMode.Unknown -> "Movement"
        }
    }

    fun visibleStatusLabelOrNull(decision: MovementModeDecision): String? {
        return when (decision.mode) {
            MovementMode.Walking,
            MovementMode.Cycling,
            MovementMode.Exercise -> displayLabel(decision)
            MovementMode.ActiveUnknown -> null
            MovementMode.Still,
            MovementMode.Transit,
            MovementMode.Sleep,
            MovementMode.Unknown -> null
        }
    }

    fun classify(status: ClawHarkStatus, nowMs: Long): MovementModeDecision {
        val activity = status.activityState.orEmpty().uppercase(Locale.US)
        val exercise = status.exerciseType.orEmpty().uppercase(Locale.US)

        if (HealthSignalFreshness.isMovementContextFresh(status.activityAtMs, nowMs)) {
            if (activity.contains("ASLEEP") || exercise.contains("SLEEP")) {
                return decision(MovementMode.Sleep, 0.9, "activity", false, status)
            }
            if (activity.contains("VEHICLE") || activity.contains("DRIV") || activity.contains("TRAIN") ||
                activity.contains("BUS") || activity.contains("TRANSIT")
            ) {
                return decision(MovementMode.Transit, 0.8, "activity", false, status)
            }
            if (ExercisePresentation.isBikingType(exercise) || activity.contains("BIK") || activity.contains("CYCL")) {
                return decision(MovementMode.Cycling, 0.95, "activity", true, status)
            }
            if (activity.contains("WALK") || stepsPerMin(status, nowMs)?.let { it in 35.0..130.0 } == true) {
                return decision(MovementMode.Walking, 0.8, "activity", true, status)
            }
            if (activity.contains("STILL")) {
                return decision(MovementMode.Still, 0.75, "activity", false, status)
            }
            if (exercise.isNotBlank()) {
                return decision(MovementMode.Exercise, 0.8, "exercise", true, status)
            }
            if (activity.contains("ACTIVE")) {
                if (CyclingHeartRateZonePolicy.isInferredCyclingContext(status, nowMs)) {
                    return decision(MovementMode.Cycling, 0.72, "inferred_cycling", true, status)
                }
                return decision(MovementMode.ActiveUnknown, 0.45, "activity", false, status)
            }
        }

        if (CyclingHeartRateZonePolicy.isInferredCyclingContext(status, nowMs)) {
            return decision(MovementMode.Cycling, 0.70, "inferred_cycling", true, status)
        }
        stepsPerMin(status, nowMs)?.let {
            if (it >= 35.0) return decision(MovementMode.Walking, 0.62, "step_rate", true, status)
            if (it < 5.0) return decision(MovementMode.Still, 0.45, "step_rate", false, status)
        }
        reliableMovementContext(status, nowMs)?.let {
            val strongEnoughForOverlay = movementOverlayEvidenceStrongEnough(status, nowMs, it.source)
            return decision(
                MovementMode.ActiveUnknown,
                if (strongEnoughForOverlay) 0.58 else 0.46,
                it.source,
                strongEnoughForOverlay,
                status
            )
        }
        if (HealthSignalFreshness.hasFreshMovementContext(status, nowMs)) {
            return decision(MovementMode.ActiveUnknown, 0.40, "movement_summary", false, status)
        }
        return decision(MovementMode.Unknown, 0.0, "none", false, status)
    }

    private fun stepsPerMin(status: ClawHarkStatus, nowMs: Long): Double? =
        status.stepsPerMin
            ?.takeIf { it.isFinite() && it in 0.0..HealthMetricsMath.MAX_DAILY_STEPS_PER_MIN }
            ?.takeIf { HealthSignalFreshness.isMovementRateContextFresh(status.stepsPerMinAtMs, nowMs) }

    private fun reliableMovementContext(status: ClawHarkStatus, nowMs: Long): MovementContextEvidence? =
        HealthSignalFreshness.freshUnderlyingMovementContext(
            stepsPerMin = status.stepsPerMin,
            stepsPerMinAtMs = status.stepsPerMinAtMs,
            distanceMPerMin = status.distanceMPerMin,
            distanceMPerMinAtMs = status.distanceMPerMinAtMs,
            caloriesPerMin = status.caloriesPerMin,
            caloriesPerMinAtMs = status.caloriesPerMinAtMs,
            activityState = status.activityState,
            activityAtMs = status.activityAtMs,
            nowMs = nowMs
        )

    private fun movementOverlayEvidenceStrongEnough(
        status: ClawHarkStatus,
        nowMs: Long,
        source: String
    ): Boolean {
        if (source == "steps_per_min") return true
        val freshRateSources = listOfNotNull(
            "steps_per_min".takeIf {
                HealthSignalFreshness.isFreshPlausibleStepsRate(status.stepsPerMin, status.stepsPerMinAtMs, nowMs)
            },
            "distance_m_per_min".takeIf {
                HealthSignalFreshness.isFreshPlausibleDistanceRate(
                    status.distanceMPerMin,
                    status.distanceMPerMinAtMs,
                    nowMs
                )
            },
            "calories_per_min".takeIf {
                HealthSignalFreshness.isFreshPlausibleCaloriesRate(
                    status.caloriesPerMin,
                    status.caloriesPerMinAtMs,
                    nowMs
                )
            }
        )
        return freshRateSources.size >= 2
    }

    private fun decision(
        mode: MovementMode,
        confidence: Double,
        source: String,
        suppressesMentalStress: Boolean,
        status: ClawHarkStatus
    ): MovementModeDecision = MovementModeDecision(
        mode = mode,
        confidence = confidence,
        source = source,
        suppressesMentalStress = suppressesMentalStress,
        evidence = buildList {
            status.activityState?.let { add("activity=$it") }
            status.exerciseType?.let { add("exercise=$it") }
            status.stepsPerMin?.let { add("steps_per_min=${it.toInt()}") }
            status.distanceMPerMin?.let { add("distance_m_per_min=${it.toInt()}") }
        }
    )
}
