package ai.etti.clawhark

data class WatchFaceMetricRow(
    val heartRate: String,
    val stress: String,
    val battery: String
)

object WatchFaceMetricLabels {
    fun from(status: ClawHarkStatus, nowMs: Long): WatchFaceMetricRow {
        return WatchFaceMetricRow(
            heartRate = heartRate(status, nowMs),
            stress = stress(status, nowMs),
            battery = battery(status)
        )
    }

    fun heartRate(status: ClawHarkStatus, nowMs: Long): String {
        return HeartRatePresentation.select(status, nowMs).visibleText
    }

    fun stress(status: ClawHarkStatus): String {
        return stress(status, System.currentTimeMillis())
    }

    fun stress(status: ClawHarkStatus, nowMs: Long): String {
        MovementStressPolicy.metricText(status, nowMs)?.let { return it }
        val decision = StressDisplayPolicy.displayDecision(status, nowMs)
        val score = decision.score
            ?: StressDisplayPolicy.latestStressScoreOrNull(status)
        return if (decision.displayable && score != null) {
            StressDisplayPolicy.stressShortText(score, status.stressConfidence)
        } else if (score != null) {
            StressDisplayPolicy.stressScoreText(score)
        } else {
            StressDisplayPolicy.retainedShortTextOrNull(status.stressShortText) ?: "STR --"
        }
    }

    fun battery(status: ClawHarkStatus): String {
        val level = status.batteryLevel ?: return "BAT --"
        val suffix = if (status.batteryCharging) " CHG" else ""
        return "BAT $level%$suffix"
    }
}
