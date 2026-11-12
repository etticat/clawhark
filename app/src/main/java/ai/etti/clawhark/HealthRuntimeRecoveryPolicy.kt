package ai.etti.clawhark

data class HealthRuntimeRecoveryDecision(
    val shouldRefresh: Boolean,
    val reason: String? = null,
    val staleMs: Long? = null
)

object HealthRuntimeRecoveryPolicy {
    const val MIN_REFRESH_INTERVAL_MS = 90 * 1000L
    const val SAMSUNG_CONTINUOUS_STARTUP_GRACE_MS = 6 * 60 * 1000L
    const val SAMSUNG_CONTINUOUS_STREAM_STALE_MS = 90 * 1000L
    const val SAMSUNG_HEART_RATE_STALE_MS = 90 * 1000L
    const val SAMSUNG_HRV_STALE_MS = 6 * 60 * 1000L
    const val SAMSUNG_ACCEPTED_HRV_MISSING_MS = 10 * 60 * 1000L

    fun decision(
        latest: HealthMetricsLatest,
        nowMs: Long,
        lastRefreshAtMs: Long,
        samsungHeartRateContinuousEnabled: Boolean = true,
    ): HealthRuntimeRecoveryDecision {
        if (!samsungHeartRateContinuousEnabled) return NO_REFRESH
        if (lastRefreshAtMs > 0L && nowMs - lastRefreshAtMs in 0L until MIN_REFRESH_INTERVAL_MS) {
            return NO_REFRESH
        }
        if (!expectsSamsungHeartRateContinuous(latest)) return NO_REFRESH

        trackerStartReason(latest, nowMs)?.let {
            return HealthRuntimeRecoveryDecision(shouldRefresh = true, reason = it)
        }
        samsungContinuousStreamMissingReason(latest, nowMs)?.let {
            return HealthRuntimeRecoveryDecision(shouldRefresh = true, reason = it)
        }
        samsungContinuousStreamStaleMs(latest, nowMs)?.let {
            return HealthRuntimeRecoveryDecision(
                shouldRefresh = true,
                reason = "samsung_heart_rate_continuous_stream_stale",
                staleMs = it
            )
        }
        samsungHeartRateStaleMs(latest, nowMs)?.let {
            return HealthRuntimeRecoveryDecision(
                shouldRefresh = true,
                reason = "samsung_heart_rate_continuous_stale",
                staleMs = it
            )
        }
        samsungHrvStaleMs(latest, nowMs)?.let {
            return HealthRuntimeRecoveryDecision(
                shouldRefresh = true,
                reason = "samsung_heart_rate_continuous_hrv_stale",
                staleMs = it
            )
        }
        samsungAcceptedHrvMissingMs(latest, nowMs)?.let {
            return HealthRuntimeRecoveryDecision(
                shouldRefresh = true,
                reason = "samsung_heart_rate_continuous_accepted_hrv_missing",
                staleMs = it
            )
        }
        if (missingSamsungHrvEvidence(latest, nowMs)) {
            return HealthRuntimeRecoveryDecision(
                shouldRefresh = true,
                reason = "samsung_heart_rate_continuous_hrv_missing"
            )
        }

        return NO_REFRESH
    }

    fun shouldEnablePortableHeartRateFallback(decision: HealthRuntimeRecoveryDecision): Boolean {
        return when (decision.reason) {
            "samsung_heart_rate_continuous_stream_stale",
            "samsung_heart_rate_continuous_stale",
            "samsung_heart_rate_continuous_stream_missing" -> true
            else -> false
        }
    }

    private fun expectsSamsungHeartRateContinuous(latest: HealthMetricsLatest): Boolean {
        if (!RecorderBatteryLifePolicy.SAMSUNG_HEART_RATE_CONTINUOUS_HRV_ENABLED) return false
        return latest.samsungHeartRateIbiSupported == true ||
            latest.samsungHealthSensorTrackerTypes.any { it == SAMSUNG_TRACKER_HEART_RATE_CONTINUOUS } ||
            latest.samsungHealthSensorStartedTrackerTypes.any { it == SAMSUNG_TRACKER_HEART_RATE_CONTINUOUS }
    }

    private fun trackerStartReason(latest: HealthMetricsLatest, nowMs: Long): String? {
        if (latest.samsungHeartRateTrackerStarted == true) return null
        if (!capabilityGraceElapsed(latest, nowMs)) return null
        return "samsung_heart_rate_continuous_not_started"
    }

    private fun samsungContinuousStreamMissingReason(latest: HealthMetricsLatest, nowMs: Long): String? {
        if (latest.samsungHeartRateTrackerStarted != true) return null
        if (!capabilityGraceElapsed(latest, nowMs)) return null
        return if (!latest.samsungHeartRateContinuousRuntime.hasEvidence) {
            "samsung_heart_rate_continuous_stream_missing"
        } else {
            null
        }
    }

    private fun samsungContinuousStreamStaleMs(latest: HealthMetricsLatest, nowMs: Long): Long? {
        if (latest.samsungHeartRateTrackerStarted != true) return null
        if (!capabilityGraceElapsed(latest, nowMs)) return null
        val ageMs = sampleAgeMs(latest.samsungHeartRateContinuousRuntime.atMs, nowMs) ?: return null
        return ageMs.takeIf { it > SAMSUNG_CONTINUOUS_STREAM_STALE_MS }
    }

    private fun samsungHeartRateStaleMs(latest: HealthMetricsLatest, nowMs: Long): Long? {
        if (latest.samsungHeartRateTrackerStarted != true) return null
        if (latest.heartRateSource != SAMSUNG_HEALTH_SENSOR_HEART_RATE_SOURCE) return null
        val ageMs = sampleAgeMs(latest.heartRateAtMs, nowMs) ?: return null
        return ageMs.takeIf { it > SAMSUNG_HEART_RATE_STALE_MS }
    }

    private fun samsungHrvStaleMs(latest: HealthMetricsLatest, nowMs: Long): Long? {
        if (latest.samsungHeartRateTrackerStarted != true) return null
        if (hasFreshSamsungRejectedHrvWindow(latest, nowMs)) return null
        val acceptedAgeMs = samsungAcceptedHrvAgeMs(latest, nowMs)
        if (acceptedAgeMs != null) return acceptedAgeMs.takeIf { it > SAMSUNG_HRV_STALE_MS }
        return samsungHrvAvailabilityAgeMs(latest, nowMs)?.takeIf { it > SAMSUNG_HRV_STALE_MS }
    }

    private fun samsungAcceptedHrvMissingMs(latest: HealthMetricsLatest, nowMs: Long): Long? {
        if (latest.samsungHeartRateTrackerStarted != true) return null
        if (!capabilityGraceElapsed(latest, nowMs)) return null
        if (samsungAcceptedHrvAgeMs(latest, nowMs) != null) return null
        if (hasFreshSamsungRejectedHrvWindow(latest, nowMs)) return null
        val evidenceAgeMs = samsungHrvAvailabilityAgeMs(latest, nowMs) ?: return null
        if (evidenceAgeMs > SAMSUNG_HRV_STALE_MS) return null
        val missingMs = latest.healthCapabilitiesAtMs
            .takeIf { it > 0L }
            ?.let { sampleAgeMs(it, nowMs) }
            ?: SAMSUNG_ACCEPTED_HRV_MISSING_MS
        return missingMs.takeIf { it >= SAMSUNG_ACCEPTED_HRV_MISSING_MS }
    }

    private fun missingSamsungHrvEvidence(latest: HealthMetricsLatest, nowMs: Long): Boolean {
        if (latest.samsungHeartRateTrackerStarted != true) return false
        if (!capabilityGraceElapsed(latest, nowMs)) return false
        val hasAcceptedHrv = samsungAcceptedHrvAgeMs(latest, nowMs) != null
        val hasHrvAvailability = samsungHrvAvailabilityAgeMs(latest, nowMs) != null
        return !hasAcceptedHrv &&
            !hasHrvAvailability &&
            !hasFreshSamsungRejectedHrvWindow(latest, nowMs)
    }

    private fun samsungAcceptedHrvAgeMs(latest: HealthMetricsLatest, nowMs: Long): Long? {
        if (latest.hrvSource != SAMSUNG_HEALTH_SENSOR_HRV_SOURCE) return null
        return sampleAgeMs(latest.hrvAtMs, nowMs)
    }

    private fun samsungHrvAvailabilityAgeMs(latest: HealthMetricsLatest, nowMs: Long): Long? {
        if (latest.hrvAvailabilitySource != SAMSUNG_HEALTH_SENSOR_HRV_SOURCE) return null
        return sampleAgeMs(latest.hrvAvailabilityAtMs, nowMs)
    }

    private fun hasFreshSamsungRejectedHrvWindow(latest: HealthMetricsLatest, nowMs: Long): Boolean {
        return latest.hrvRmssdRejectedSource == SAMSUNG_HEALTH_SENSOR_HRV_SOURCE &&
            isRejectedHrvFresh(latest, nowMs)
    }

    private fun capabilityGraceElapsed(latest: HealthMetricsLatest, nowMs: Long): Boolean {
        val atMs = latest.healthCapabilitiesAtMs.takeIf { it > 0L } ?: return true
        val ageMs = sampleAgeMs(atMs, nowMs) ?: return true
        return ageMs >= SAMSUNG_CONTINUOUS_STARTUP_GRACE_MS
    }

    private fun sampleAgeMs(atMs: Long, nowMs: Long): Long? {
        if (atMs <= 0L) return null
        val ageMs = nowMs - atMs
        return ageMs.takeIf { it >= 0L }
    }

    private const val SAMSUNG_TRACKER_HEART_RATE_CONTINUOUS = "HEART_RATE_CONTINUOUS"
    private val NO_REFRESH = HealthRuntimeRecoveryDecision(shouldRefresh = false)
}
