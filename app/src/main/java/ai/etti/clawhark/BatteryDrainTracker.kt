package ai.etti.clawhark

data class BatteryDrainState(
    val windowStartMs: Long,
    val windowStartLevel: Int,
    val lastLoggedMs: Long = 0L,
    val lastSampleMs: Long = 0L,
    val lastSampleLevel: Int = -1,
    val observedDischargeMs: Long = 0L,
    val observedDrainPercent: Int = 0,
)

data class BatteryDrainSnapshot(
    val level: Int,
    val charging: Boolean,
    val windowStartMs: Long,
    val windowStartLevel: Int,
    val elapsedMs: Long,
    val drainPercent: Int,
    val drainPercentPerHour: Double,
    val sampleDeltaMs: Long,
    val sampleDrainPercent: Int,
    val observedDischargeMs: Long,
    val observedDrainPercent: Int,
    val averageDrainPercentPerHour: Double,
    val shouldLogHourly: Boolean,
    val nextState: BatteryDrainState,
)

object BatteryDrainTracker {
    const val DEFAULT_LOG_INTERVAL_MS = 60 * 60 * 1000L

    fun observe(
        nowMs: Long,
        level: Int,
        charging: Boolean,
        previous: BatteryDrainState?,
        logIntervalMs: Long = DEFAULT_LOG_INTERVAL_MS,
    ): BatteryDrainSnapshot? {
        if (level !in 0..100) return null

        val startState = when {
            previous == null -> BatteryDrainState(nowMs, level, lastSampleMs = nowMs, lastSampleLevel = level)
            charging -> BatteryDrainState(nowMs, level, previous.lastLoggedMs, nowMs, level)
            previous.windowStartLevel < level -> BatteryDrainState(nowMs, level, previous.lastLoggedMs, nowMs, level)
            previous.windowStartMs < 0L -> BatteryDrainState(nowMs, level, previous.lastLoggedMs, nowMs, level)
            else -> previous
        }

        val elapsedMs = (nowMs - startState.windowStartMs).coerceAtLeast(0L)
        val drainPercent = if (charging) 0 else (startState.windowStartLevel - level).coerceAtLeast(0)
        val drainPercentPerHour = if (elapsedMs > 0) {
            drainPercent * 3_600_000.0 / elapsedMs
        } else {
            0.0
        }
        val shouldLogHourly = !charging &&
            elapsedMs >= logIntervalMs &&
            nowMs - startState.lastLoggedMs >= logIntervalMs

        val sampleDeltaMs = if (
            !charging &&
            startState.lastSampleMs > 0L &&
            nowMs >= startState.lastSampleMs &&
            startState.lastSampleLevel in 0..100 &&
            level <= startState.lastSampleLevel
        ) {
            nowMs - startState.lastSampleMs
        } else {
            0L
        }
        val sampleDrainPercent = if (sampleDeltaMs > 0L) {
            (startState.lastSampleLevel - level).coerceAtLeast(0)
        } else {
            0
        }
        val observedDischargeMs = (startState.observedDischargeMs + sampleDeltaMs).coerceAtLeast(0L)
        val observedDrainPercent = (startState.observedDrainPercent + sampleDrainPercent).coerceAtLeast(0)
        val averageDrainPercentPerHour = if (observedDischargeMs > 0L) {
            observedDrainPercent * 3_600_000.0 / observedDischargeMs
        } else {
            0.0
        }

        val nextState = startState.copy(
            lastLoggedMs = if (shouldLogHourly) nowMs else startState.lastLoggedMs,
            lastSampleMs = nowMs,
            lastSampleLevel = level,
            observedDischargeMs = observedDischargeMs,
            observedDrainPercent = observedDrainPercent,
        )
        return BatteryDrainSnapshot(
            level = level,
            charging = charging,
            windowStartMs = nextState.windowStartMs,
            windowStartLevel = nextState.windowStartLevel,
            elapsedMs = elapsedMs,
            drainPercent = drainPercent,
            drainPercentPerHour = drainPercentPerHour,
            sampleDeltaMs = sampleDeltaMs,
            sampleDrainPercent = sampleDrainPercent,
            observedDischargeMs = observedDischargeMs,
            observedDrainPercent = observedDrainPercent,
            averageDrainPercentPerHour = averageDrainPercentPerHour,
            shouldLogHourly = shouldLogHourly,
            nextState = nextState,
        )
    }
}

object BatteryDrainConfidencePolicy {
    const val MIN_ACTIONABLE_OBSERVATION_MS = 30 * 60 * 1000L
    const val MIN_ACTIONABLE_DRAIN_PERCENT = 3

    fun actionableDrainPercentPerHour(
        drainPercentPerHour: Double,
        observedDischargeMs: Long,
        observedDrainPercent: Int,
    ): Double? {
        if (!drainPercentPerHour.isFinite() || drainPercentPerHour < 0.0) return null
        val enoughEvidence = observedDischargeMs >= MIN_ACTIONABLE_OBSERVATION_MS ||
            observedDrainPercent >= MIN_ACTIONABLE_DRAIN_PERCENT
        return drainPercentPerHour.takeIf { enoughEvidence }
    }
}
