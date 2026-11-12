package ai.etti.clawhark

import kotlin.math.abs

internal object RecentStrainSignalPolicy {
    const val MAX_SIGNAL_SKEW_MS: Long = 45_000L

    fun sampleSkewMs(status: ClawHarkStatus): Long? {
        if (status.heartRateAtMs <= 0L || status.hrvAtMs <= 0L) return null
        return abs(status.heartRateAtMs - status.hrvAtMs)
    }

    fun samplesAligned(status: ClawHarkStatus): Boolean {
        val skewMs = sampleSkewMs(status) ?: return false
        return skewMs <= MAX_SIGNAL_SKEW_MS
    }

    fun baselineWarmup(status: ClawHarkStatus): Boolean {
        return !heartRateBaselineMature(status) || !hrvBaselineMature(status)
    }

    fun heartRateBaselineMature(status: ClawHarkStatus): Boolean {
        return status.heartRateBaselineSamples >= HealthInsightPolicy.MIN_HEART_RATE_BASELINE_SAMPLES &&
            acceptedHeartRateBpmOrNull(status.heartRateBaselineBpm) != null
    }

    fun hrvBaselineMature(status: ClawHarkStatus): Boolean {
        return status.hrvBaselineSamples >= HealthInsightPolicy.MIN_HRV_BASELINE_SAMPLES &&
            acceptedHrvRmssdMsOrNull(status.hrvBaselineRmssdMs) != null
    }
}
