package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthRuntimeRecoveryPolicyTest {
    @Test
    fun doesNotRefreshSamsungTrackerWhenAdaptiveBatteryPolicyDisabledIt() {
        val decision = HealthRuntimeRecoveryPolicy.decision(
            latest = samsungLatest(
                trackerStarted = false,
                healthCapabilitiesAtMs = 100_000L
            ),
            nowMs = 1_000_000L,
            lastRefreshAtMs = 0L,
            samsungHeartRateContinuousEnabled = false
        )

        assertFalse(decision.shouldRefresh)
    }

    @Test
    fun doesNotRefreshPortableOrHealthySamsungRuntime() {
        assertFalse(
            HealthRuntimeRecoveryPolicy.decision(
                latest = HealthMetricsLatest(
                    heartRateSource = "health_services_passive",
                    heartRateAtMs = 1_000_000L
                ),
                nowMs = 1_000_000L,
                lastRefreshAtMs = 0L
            ).shouldRefresh
        )

        assertFalse(
            HealthRuntimeRecoveryPolicy.decision(
                latest = samsungLatest(
                    heartRateAtMs = 970_000L,
                    hrvAtMs = 900_000L,
                    hrvAvailabilityAtMs = 940_000L
                ),
                nowMs = 1_000_000L,
                lastRefreshAtMs = 0L
            ).shouldRefresh
        )
    }

    @Test
    fun refreshesWhenSamsungIbiIsSupportedButContinuousTrackerDidNotStart() {
        val decision = HealthRuntimeRecoveryPolicy.decision(
            latest = samsungLatest(
                trackerStarted = false,
                healthCapabilitiesAtMs = 100_000L
            ),
            nowMs = 1_000_000L,
            lastRefreshAtMs = 0L
        )

        assertTrue(decision.shouldRefresh)
        assertEquals("samsung_heart_rate_continuous_not_started", decision.reason)
        assertNull(decision.staleMs)
    }

    @Test
    fun givesSamsungContinuousTrackerAStartupGraceWindow() {
        val decision = HealthRuntimeRecoveryPolicy.decision(
            latest = samsungLatest(
                trackerStarted = false,
                healthCapabilitiesAtMs = 900_000L
            ),
            nowMs = 1_000_000L,
            lastRefreshAtMs = 0L
        )

        assertFalse(decision.shouldRefresh)
    }

    @Test
    fun refreshesStaleSamsungHeartRateAndHrvSignals() {
        val staleHr = HealthRuntimeRecoveryPolicy.decision(
            latest = samsungLatest(
                heartRateAtMs = 100_000L,
                streamAtMs = 990_000L,
                hrvAtMs = 970_000L
            ),
            nowMs = 1_000_000L,
            lastRefreshAtMs = 0L
        )

        assertTrue(staleHr.shouldRefresh)
        assertEquals("samsung_heart_rate_continuous_stale", staleHr.reason)
        assertEquals(900_000L, staleHr.staleMs)

        val staleHrv = HealthRuntimeRecoveryPolicy.decision(
            latest = samsungLatest(
                streamAtMs = 990_000L,
                heartRateAtMs = 970_000L,
                hrvAtMs = 100_000L,
                hrvAvailabilityAtMs = 100_000L
            ),
            nowMs = 1_000_000L,
            lastRefreshAtMs = 0L
        )

        assertTrue(staleHrv.shouldRefresh)
        assertEquals("samsung_heart_rate_continuous_hrv_stale", staleHrv.reason)
        assertEquals(900_000L, staleHrv.staleMs)
    }

    @Test
    fun refreshesWhenSamsungContinuousStreamStallsEvenIfPassiveHeartRateIsFresh() {
        val decision = HealthRuntimeRecoveryPolicy.decision(
            latest = samsungLatest(
                heartRateAtMs = 990_000L,
                heartRateSource = "health_services_passive",
                hrvAtMs = 0L,
                hrvSource = null,
                hrvAvailabilityAtMs = 990_000L,
                streamAtMs = 100_000L
            ),
            nowMs = 1_000_000L,
            lastRefreshAtMs = 0L
        )

        assertTrue(decision.shouldRefresh)
        assertEquals("samsung_heart_rate_continuous_stream_stale", decision.reason)
        assertEquals(900_000L, decision.staleMs)
    }

    @Test
    fun enablesPortableHeartRateFallbackOnlyForLiveHeartRateStreamFailures() {
        val staleStream = HealthRuntimeRecoveryDecision(
            shouldRefresh = true,
            reason = "samsung_heart_rate_continuous_stream_stale",
            staleMs = 91_000L
        )
        val staleSamsungHeartRate = HealthRuntimeRecoveryDecision(
            shouldRefresh = true,
            reason = "samsung_heart_rate_continuous_stale",
            staleMs = 91_000L
        )
        val missingStream = HealthRuntimeRecoveryDecision(
            shouldRefresh = true,
            reason = "samsung_heart_rate_continuous_stream_missing"
        )
        val hrvOnly = HealthRuntimeRecoveryDecision(
            shouldRefresh = true,
            reason = "samsung_heart_rate_continuous_hrv_stale",
            staleMs = 361_000L
        )

        assertTrue(HealthRuntimeRecoveryPolicy.shouldEnablePortableHeartRateFallback(staleStream))
        assertTrue(HealthRuntimeRecoveryPolicy.shouldEnablePortableHeartRateFallback(staleSamsungHeartRate))
        assertTrue(HealthRuntimeRecoveryPolicy.shouldEnablePortableHeartRateFallback(missingStream))
        assertFalse(HealthRuntimeRecoveryPolicy.shouldEnablePortableHeartRateFallback(hrvOnly))
        assertFalse(HealthRuntimeRecoveryPolicy.shouldEnablePortableHeartRateFallback(HealthRuntimeRecoveryDecision(false)))
    }

    @Test
    fun refreshesWhenStartedSamsungTrackerHasNoContinuousStreamEvidenceAfterGrace() {
        val decision = HealthRuntimeRecoveryPolicy.decision(
            latest = samsungLatest(
                streamAtMs = 0L,
                healthCapabilitiesAtMs = 100_000L
            ),
            nowMs = 1_000_000L,
            lastRefreshAtMs = 0L
        )

        assertTrue(decision.shouldRefresh)
        assertEquals("samsung_heart_rate_continuous_stream_missing", decision.reason)
    }

    @Test
    fun refreshesWhenFreshAvailabilityMasksStaleAcceptedSamsungHrv() {
        val decision = HealthRuntimeRecoveryPolicy.decision(
            latest = samsungLatest(
                heartRateAtMs = 970_000L,
                hrvAtMs = 100_000L,
                hrvAvailabilityAtMs = 990_000L
            ),
            nowMs = 1_000_000L,
            lastRefreshAtMs = 0L
        )

        assertTrue(decision.shouldRefresh)
        assertEquals("samsung_heart_rate_continuous_hrv_stale", decision.reason)
        assertEquals(900_000L, decision.staleMs)
    }

    @Test
    fun refreshesWhenStartedSamsungTrackerHasNoHrvEvidenceAfterGrace() {
        val decision = HealthRuntimeRecoveryPolicy.decision(
            latest = samsungLatest(
                hrvSource = null,
                hrvAtMs = 0L,
                hrvAvailabilitySource = null,
                hrvAvailabilityAtMs = 0L,
                healthCapabilitiesAtMs = 100_000L
            ),
            nowMs = 1_000_000L,
            lastRefreshAtMs = 0L
        )

        assertTrue(decision.shouldRefresh)
        assertEquals("samsung_heart_rate_continuous_hrv_missing", decision.reason)
    }

    @Test
    fun refreshesWhenAvailabilityOnlySamsungTrackerNeverProducesAcceptedHrv() {
        val decision = HealthRuntimeRecoveryPolicy.decision(
            latest = samsungLatest(
                hrvSource = null,
                hrvAtMs = 0L,
                hrvAvailabilityAtMs = 990_000L,
                healthCapabilitiesAtMs = 300_000L
            ),
            nowMs = 1_000_000L,
            lastRefreshAtMs = 0L
        )

        assertTrue(decision.shouldRefresh)
        assertEquals("samsung_heart_rate_continuous_accepted_hrv_missing", decision.reason)
        assertEquals(700_000L, decision.staleMs)
    }

    @Test
    fun refreshesAvailabilityOnlySamsungHrvWhenCapabilityTimestampIsMissing() {
        val decision = HealthRuntimeRecoveryPolicy.decision(
            latest = samsungLatest(
                hrvSource = null,
                hrvAtMs = 0L,
                hrvAvailabilityAtMs = 990_000L,
                healthCapabilitiesAtMs = 0L
            ),
            nowMs = 1_000_000L,
            lastRefreshAtMs = 0L
        )

        assertTrue(decision.shouldRefresh)
        assertEquals("samsung_heart_rate_continuous_accepted_hrv_missing", decision.reason)
        assertEquals(HealthRuntimeRecoveryPolicy.SAMSUNG_ACCEPTED_HRV_MISSING_MS, decision.staleMs)
    }

    @Test
    fun waitsBeforeRecoveringAvailabilityOnlySamsungHrv() {
        val decision = HealthRuntimeRecoveryPolicy.decision(
            latest = samsungLatest(
                hrvSource = null,
                hrvAtMs = 0L,
                hrvAvailabilityAtMs = 990_000L,
                healthCapabilitiesAtMs = 500_000L
            ),
            nowMs = 1_000_000L,
            lastRefreshAtMs = 0L
        )

        assertFalse(decision.shouldRefresh)
    }

    @Test
    fun doesNotRefreshWhenFreshRejectedSamsungHrvShowsIbiPipelineIsRunning() {
        val decision = HealthRuntimeRecoveryPolicy.decision(
            latest = samsungLatest(
                hrvSource = null,
                hrvAtMs = 0L,
                hrvAvailabilityAtMs = 990_000L,
                hrvRejectedAtMs = 990_000L,
                healthCapabilitiesAtMs = 100_000L
            ),
            nowMs = 1_000_000L,
            lastRefreshAtMs = 0L
        )

        assertFalse(decision.shouldRefresh)
    }

    @Test
    fun obeysRecoveryCooldown() {
        val decision = HealthRuntimeRecoveryPolicy.decision(
            latest = samsungLatest(
                heartRateAtMs = 100_000L,
                hrvAtMs = 100_000L
            ),
            nowMs = 1_000_000L,
            lastRefreshAtMs = 950_000L
        )

        assertFalse(decision.shouldRefresh)
    }

    private fun samsungLatest(
        trackerStarted: Boolean? = true,
        heartRateAtMs: Long = 990_000L,
        heartRateSource: String? = SAMSUNG_HEALTH_SENSOR_HEART_RATE_SOURCE,
        hrvAtMs: Long = 990_000L,
        hrvSource: String? = SAMSUNG_HEALTH_SENSOR_HRV_SOURCE,
        hrvAvailabilitySource: String? = SAMSUNG_HEALTH_SENSOR_HRV_SOURCE,
        hrvAvailabilityAtMs: Long = 990_000L,
        hrvRejectedAtMs: Long = 0L,
        healthCapabilitiesAtMs: Long = 500_000L,
        streamAtMs: Long = 990_000L
    ): HealthMetricsLatest {
        return HealthMetricsLatest(
            heartRateAvailable = true,
            heartRateBpm = 88.0,
            heartRateAtMs = heartRateAtMs,
            heartRateSource = heartRateSource,
            hrvAvailable = hrvAtMs > 0L,
            hrvRmssdMs = 44.0.takeIf { hrvAtMs > 0L },
            hrvAtMs = hrvAtMs,
            hrvSource = hrvSource,
            hrvAvailabilityAtMs = hrvAvailabilityAtMs,
            hrvAvailabilitySource = hrvAvailabilitySource,
            hrvAvailabilityReason = "waiting for IBI packets",
            hrvRmssdRejectedAtMs = hrvRejectedAtMs,
            hrvRmssdRejectedSampleAtMs = hrvRejectedAtMs,
            hrvRmssdRejectedSource = SAMSUNG_HEALTH_SENSOR_HRV_SOURCE.takeIf { hrvRejectedAtMs > 0L },
            hrvRmssdRejectedReason = "insufficient_clean_rr".takeIf { hrvRejectedAtMs > 0L },
            hrvRmssdRejectedCleanRrCount = if (hrvRejectedAtMs > 0L) 2 else 0,
            hrvRmssdRejectedRawRrCount = if (hrvRejectedAtMs > 0L) 8 else 0,
            hrvRmssdRejectedRrCount = if (hrvRejectedAtMs > 0L) 8 else 0,
            samsungHealthSensorTrackerTypes = listOf("HEART_RATE_CONTINUOUS"),
            samsungHealthSensorStartedTrackerTypes = if (trackerStarted == true) {
                listOf("HEART_RATE_CONTINUOUS")
            } else {
                emptyList()
            },
            samsungHeartRateIbiSupported = true,
            samsungHeartRateTrackerStarted = trackerStarted,
            samsungHeartRateContinuousRuntime = SamsungHeartRateContinuousRuntime(
                atMs = streamAtMs,
                samplesSeen = 42L,
                ibiSamplesSeen = 7L
            ).takeIf { streamAtMs > 0L } ?: SamsungHeartRateContinuousRuntime(),
            healthCapabilitiesAtMs = healthCapabilitiesAtMs
        )
    }
}
