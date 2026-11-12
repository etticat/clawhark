package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthMetricsMathTest {
    @Test
    fun rmssdRequiresAtLeastTwoIntervals() {
        assertNull(HealthMetricsMath.rmssd(emptyList()))
        assertNull(HealthMetricsMath.rmssd(listOf(800.0)))
    }

    @Test
    fun rmssdComputesRootMeanSquareOfSuccessiveDifferences() {
        val rmssd = HealthMetricsMath.rmssd(listOf(800.0, 820.0, 790.0, 810.0))

        assertEquals(23.804, rmssd!!, 0.001)
    }

    @Test
    fun sdnnAndPnn50UseCleanNnIntervals() {
        val intervals = listOf(800.0, 860.0, 790.0, 850.0)

        assertEquals(35.119, HealthMetricsMath.sdnn(intervals)!!, 0.001)
        assertEquals(100.0, HealthMetricsMath.pnn50Pct(intervals)!!, 0.001)
    }

    @Test
    fun rmssdRejectsObviousRrArtifacts() {
        val cleaned = HealthMetricsMath.cleanedRrIntervals(listOf(800.0, 810.0, 1_650.0, 805.0, 795.0))

        assertEquals(listOf(800.0, 810.0, 805.0, 795.0), cleaned)
        assertNotNull(HealthMetricsMath.rmssd(cleaned))
    }

    @Test
    fun hrvEstimateRequiresEnoughCleanCoverage() {
        assertNull(HealthMetricsMath.hrvRmssdEstimate(List(12) { 800.0 }))
        assertNull(HealthMetricsMath.hrvRmssdEstimate(List(24) { 500.0 }))
    }

    @Test
    fun hrvEstimateIncludesQualityAndRejectedArtifactCounts() {
        val intervals = List(12) { 800.0 } +
            listOf(1_650.0) +
            List(18) { if (it % 2 == 0) 810.0 else 790.0 }

        val estimate = HealthMetricsMath.hrvRmssdEstimate(intervals)

        assertNotNull(estimate)
        assertTrue(estimate!!.rmssdMs > 0.0)
        assertTrue(estimate.sdnnMs > 0.0)
        assertTrue(estimate.pnn50Pct in 0.0..100.0)
        assertEquals(30, estimate.cleanRrCount)
        assertEquals(31, estimate.rawRrCount)
        assertEquals(1, estimate.rejectedRrCount)
        assertEquals(0, estimate.lowConfidenceRrCount)
        assertTrue(estimate.windowMs >= 20_000.0)
        assertTrue(estimate.meanHeartRateBpm in 70.0..80.0)
        assertTrue(estimate.quality in 0.0..1.0)
    }

    @Test
    fun hrvEstimateUsesRecentRrWindowForInTheMomentRmssd() {
        val staleIntervals = List(120) { if (it % 2 == 0) 600.0 else 1_000.0 }
        val recentIntervals = List(70) { if (it % 2 == 0) 800.0 else 810.0 }

        val estimate = HealthMetricsMath.hrvRmssdEstimate(staleIntervals + recentIntervals)

        assertNotNull(estimate)
        assertTrue(estimate!!.rawRrCount in 55..57)
        assertEquals(estimate.rawRrCount, estimate.cleanRrCount)
        assertTrue(estimate.windowMs in 44_000.0..46_000.0)
        assertTrue(estimate.rmssdMs < 12.0)
    }

    @Test
    fun hrvWindowQualityCarriesRawWindowBoundaries() {
        val samples = List(30) { index ->
            val startMs = 10_000L + (index * 800L)
            RrIntervalSample(
                intervalMs = 800.0,
                confidence = 1.0,
                startAtMs = startMs,
                endAtMs = startMs + 800L
            )
        }

        val quality = HealthMetricsMath.hrvWindowQuality(samples)
        val estimate = HealthMetricsMath.hrvRmssdEstimateFromSamples(samples)

        assertEquals(10_000L, quality.windowStartMs)
        assertEquals(34_000L, quality.windowEndMs)
        assertNotNull(estimate)
        assertEquals(10_000L, estimate!!.windowStartMs)
        assertEquals(34_000L, estimate.windowEndMs)
    }

    @Test
    fun recentRrWindowDoesNotScavengeOldCleanBeatsWhenCurrentWindowIsLowConfidence() {
        val staleClean = List(80) { RrIntervalSample(intervalMs = if (it % 2 == 0) 800.0 else 810.0, confidence = 1.0) }
        val recentLowConfidence = List(70) { RrIntervalSample(intervalMs = 800.0, confidence = 0.2) }

        val quality = HealthMetricsMath.hrvWindowQuality(staleClean + recentLowConfidence)

        assertEquals("insufficient_clean_rr", quality.rejectionReason)
        assertTrue(quality.rawRrCount in 56..57)
        assertEquals(0, quality.cleanRrCount)
        assertEquals(quality.rawRrCount, quality.lowConfidenceRrCount)
        assertNull(HealthMetricsMath.hrvRmssdEstimateFromSamples(staleClean + recentLowConfidence))
    }

    @Test
    fun hrvEstimateRejectsLowConfidenceHeartbeatIntervals() {
        val samples = List(30) { index ->
            RrIntervalSample(intervalMs = if (index % 2 == 0) 800.0 else 810.0, confidence = 1.0)
        } + listOf(
            RrIntervalSample(intervalMs = 805.0, confidence = 0.20),
            RrIntervalSample(intervalMs = 795.0, confidence = Double.NaN)
        ) + List(4) { index ->
            RrIntervalSample(intervalMs = if (index % 2 == 0) 800.0 else 810.0, confidence = 1.0)
        }

        val estimate = HealthMetricsMath.hrvRmssdEstimateFromSamples(samples)

        assertNotNull(estimate)
        assertEquals(34, estimate!!.cleanRrCount)
        assertEquals(36, estimate.rawRrCount)
        assertEquals(2, estimate.rejectedRrCount)
        assertEquals(2, estimate.lowConfidenceRrCount)
        assertTrue(estimate.quality < 1.0)
    }

    @Test
    fun hrvEstimateRejectsOutOfRangeHeartbeatConfidence() {
        val samples = List(30) { index ->
            RrIntervalSample(intervalMs = if (index % 2 == 0) 800.0 else 810.0, confidence = 1.0)
        } + listOf(
            RrIntervalSample(intervalMs = 805.0, confidence = -0.1),
            RrIntervalSample(intervalMs = 795.0, confidence = 1.2)
        ) + List(4) { index ->
            RrIntervalSample(intervalMs = if (index % 2 == 0) 800.0 else 810.0, confidence = 1.0)
        }

        val estimate = HealthMetricsMath.hrvRmssdEstimateFromSamples(samples)

        assertNotNull(estimate)
        assertEquals(34, estimate!!.cleanRrCount)
        assertEquals(36, estimate.rawRrCount)
        assertEquals(2, estimate.rejectedRrCount)
        assertEquals(2, estimate.lowConfidenceRrCount)
    }

    @Test
    fun hrvEstimateUsesCleanHistoryWhenCurrentIntervalIsLowConfidence() {
        val samples = List(56) { index ->
            RrIntervalSample(intervalMs = if (index % 2 == 0) 800.0 else 810.0, confidence = 1.0)
        } + RrIntervalSample(intervalMs = 800.0, confidence = 0.20)

        val quality = HealthMetricsMath.hrvWindowQuality(samples)

        assertNotNull(HealthMetricsMath.hrvRmssdEstimateFromSamples(samples))
        assertNull(quality.rejectionReason)
        assertTrue(quality.cleanRrCount >= 24)
        assertEquals(1, quality.lowConfidenceRrCount)
    }

    @Test
    fun hrvEstimateRejectsCurrentRrArtifactEvenWithCleanHistory() {
        val samples = List(56) { index ->
            RrIntervalSample(intervalMs = if (index % 2 == 0) 800.0 else 810.0, confidence = 1.0)
        } + RrIntervalSample(intervalMs = 250.0, confidence = 1.0)

        val quality = HealthMetricsMath.hrvWindowQuality(samples)

        assertNull(HealthMetricsMath.hrvRmssdEstimateFromSamples(samples))
        assertEquals("current_rr_artifact", quality.rejectionReason)
        assertTrue(quality.cleanRrCount >= 24)
        assertEquals(1, quality.rejectedRrCount)
    }

    @Test
    fun hrvEstimateRejectsCurrentRrArtifactEvenWhenEarlierCleanSampleHasSameValue() {
        val samples = listOf(
            RrIntervalSample(intervalMs = 1_500.0, confidence = 1.0),
            RrIntervalSample(intervalMs = 1_200.0, confidence = 1.0),
            RrIntervalSample(intervalMs = 900.0, confidence = 1.0)
        ) + List(52) { index ->
            RrIntervalSample(intervalMs = if (index % 2 == 0) 800.0 else 810.0, confidence = 1.0)
        } + RrIntervalSample(intervalMs = 1_500.0, confidence = 1.0)

        val quality = HealthMetricsMath.hrvWindowQuality(samples)

        assertNull(HealthMetricsMath.hrvRmssdEstimateFromSamples(samples))
        assertEquals("current_rr_artifact", quality.rejectionReason)
        assertTrue(quality.cleanRrCount >= 24)
        assertEquals(1, quality.rejectedRrCount)
    }

    @Test
    fun samsungIbiPacketHrvEstimateAcceptsShortContiguousCleanRun() {
        val cleanRun = List(9) { index ->
            val firstStartMs = 100_000L + index * 1_720L
            listOf(
                RrIntervalSample(intervalMs = 840.0, confidence = 1.0, startAtMs = firstStartMs, endAtMs = firstStartMs + 840L),
                RrIntervalSample(intervalMs = 880.0, confidence = 1.0, startAtMs = firstStartMs + 840L, endAtMs = firstStartMs + 1_720L)
            )
        }.flatten()
        val noisyTail = List(40) { index ->
            RrIntervalSample(
                intervalMs = 760.0,
                confidence = 0.0,
                startAtMs = 200_000L + index * 760L,
                endAtMs = 200_760L + index * 760L
            )
        }

        assertNull(HealthMetricsMath.hrvRmssdEstimateFromSamples(cleanRun + noisyTail))

        val estimate = HealthMetricsMath.samsungIbiPacketHrvEstimateFromSamples(cleanRun + noisyTail)

        assertNotNull(estimate)
        assertEquals(18, estimate!!.cleanRrCount)
        assertEquals(18, estimate.rawRrCount)
        assertEquals(0, estimate.lowConfidenceRrCount)
        assertEquals(0, estimate.rejectedRrCount)
        assertTrue(estimate.windowMs >= 15_000.0)
        assertEquals(100_000L, estimate.windowStartMs)
        assertEquals(100_000L + 9 * 1_720L, estimate.windowEndMs)
        assertTrue(estimate.rmssdMs > 0.0)
        assertTrue(estimate.quality in 0.55..0.82)
    }

    @Test
    fun samsungIbiPacketHrvEstimateAcceptsLowerConfidenceCleanRun() {
        val shortRun = List(14) { index ->
            RrIntervalSample(
                intervalMs = if (index % 2 == 0) 840.0 else 880.0,
                confidence = 1.0
            )
        }

        val estimate = HealthMetricsMath.samsungIbiPacketHrvEstimateFromSamples(shortRun)

        assertNotNull(estimate)
        assertEquals(14, estimate!!.cleanRrCount)
        assertEquals(14, estimate.rawRrCount)
        assertTrue(estimate.quality in 0.30..0.55)
    }

    @Test
    fun samsungIbiPacketHrvEstimateAcceptsVeryShortCleanRunWithLowerConfidence() {
        val shortRun = List(7) { index ->
            RrIntervalSample(
                intervalMs = if (index % 2 == 0) 840.0 else 880.0,
                confidence = 1.0
            )
        }

        val estimate = HealthMetricsMath.samsungIbiPacketHrvEstimateFromSamples(shortRun)

        assertNotNull(estimate)
        assertEquals(7, estimate!!.cleanRrCount)
        assertEquals(7, estimate.rawRrCount)
        assertTrue(estimate.windowMs >= 2_500.0)
        assertTrue(estimate.quality in 0.20..0.40)
        assertTrue(HealthMetricsMath.isHrvSampleQualityUsable(estimate.quality))
        assertFalse(HealthMetricsMath.isHrvSampleQualityDisplayable(estimate.quality))
    }

    @Test
    fun samsungIbiPacketHrvEstimateRejectsBelowMathematicalFloor() {
        val tooShortRun = List(3) { index ->
            RrIntervalSample(
                intervalMs = if (index % 2 == 0) 840.0 else 880.0,
                confidence = 1.0
            )
        }

        assertNull(HealthMetricsMath.samsungIbiPacketHrvEstimateFromSamples(tooShortRun))
    }

    @Test
    fun hrvWindowQualityAcceptsExcessiveLowConfidenceIntervalsWithLowerQuality() {
        val samples = List(60) { index ->
            RrIntervalSample(
                intervalMs = 800.0,
                confidence = if (index % 3 == 0) 0.20 else 1.0
            )
        }

        val quality = HealthMetricsMath.hrvWindowQuality(samples)
        val estimate = HealthMetricsMath.hrvRmssdEstimateFromSamples(samples)

        assertNotNull(estimate)
        assertNull(quality.rejectionReason)
        assertTrue(quality.cleanRrCount >= 24)
        assertTrue(quality.windowMs >= 20_000.0)
        assertTrue(quality.lowConfidenceRrCount.toDouble() / quality.rawRrCount.toDouble() > 0.25)
        assertTrue(quality.quality < 0.90)
    }

    @Test
    fun hrvWindowQualityRejectsExcessiveRrArtifacts() {
        val samples = List(60) { index ->
            RrIntervalSample(
                intervalMs = if (index % 3 == 0) 250.0 else 800.0,
                confidence = 1.0
            )
        }

        val quality = HealthMetricsMath.hrvWindowQuality(samples)

        assertNull(HealthMetricsMath.hrvRmssdEstimateFromSamples(samples))
        assertEquals("excessive_rr_artifacts", quality.rejectionReason)
        assertTrue(quality.cleanRrCount >= 24)
        assertTrue(quality.windowMs >= 20_000.0)
        assertTrue(quality.rejectedRrCount.toDouble() / quality.rawRrCount.toDouble() > 0.25)
    }

    @Test
    fun hrvWindowQualityExplainsInsufficientCleanRr() {
        val samples = List(30) { RrIntervalSample(intervalMs = 800.0, confidence = 0.20) }

        val quality = HealthMetricsMath.hrvWindowQuality(samples)

        assertNull(HealthMetricsMath.hrvRmssdEstimateFromSamples(samples))
        assertEquals("insufficient_clean_rr", quality.rejectionReason)
        assertEquals(0, quality.cleanRrCount)
        assertEquals(30, quality.rawRrCount)
        assertEquals(30, quality.rejectedRrCount)
        assertEquals(30, quality.lowConfidenceRrCount)
        assertEquals(0.0, quality.windowMs, 0.001)
        assertNull(quality.meanHeartRateBpm)
        assertTrue(quality.quality < 0.30)
    }

    @Test
    fun hrvWindowQualityExplainsInsufficientCoverageWindow() {
        val samples = List(24) { RrIntervalSample(intervalMs = 500.0, confidence = 1.0) }

        val quality = HealthMetricsMath.hrvWindowQuality(samples)

        assertNull(HealthMetricsMath.hrvRmssdEstimateFromSamples(samples))
        assertEquals("insufficient_window", quality.rejectionReason)
        assertEquals(24, quality.cleanRrCount)
        assertEquals(24, quality.rawRrCount)
        assertEquals(0, quality.rejectedRrCount)
        assertEquals(0, quality.lowConfidenceRrCount)
        assertEquals(12_000.0, quality.windowMs, 0.001)
        assertEquals(120.0, quality.meanHeartRateBpm!!, 0.001)
        assertTrue(quality.quality in 0.0..1.0)
    }

    @Test
    fun hrvSampleQualityUsableRequiresMinimumQualityWhenPresent() {
        assertTrue(!HealthMetricsMath.isHrvSampleQualityUsable(null))
        assertTrue(HealthMetricsMath.isHrvSampleQualityUsable(0.10))
        assertTrue(HealthMetricsMath.isHrvSampleQualityUsable(0.29))
        assertTrue(HealthMetricsMath.isHrvSampleQualityUsable(0.30))
        assertTrue(HealthMetricsMath.isHrvSampleQualityUsable(0.54))
        assertTrue(HealthMetricsMath.isHrvSampleQualityUsable(0.55))
        assertTrue(HealthMetricsMath.isHrvSampleQualityUsable(0.82))
        assertTrue(HealthMetricsMath.isHrvSampleQualityUsable(1.0))
        assertTrue(!HealthMetricsMath.isHrvSampleQualityUsable(0.09))
        assertTrue(!HealthMetricsMath.isHrvSampleQualityUsable(-0.01))
        assertTrue(!HealthMetricsMath.isHrvSampleQualityUsable(1.01))
        assertTrue(!HealthMetricsMath.isHrvSampleQualityUsable(Double.NaN))
        assertTrue(!HealthMetricsMath.isHrvSampleQualityUsable(Double.POSITIVE_INFINITY))
        assertEquals("missing_quality", HealthMetricsMath.hrvSampleQualityRejectionReason(null))
        assertEquals("unusable_quality", HealthMetricsMath.hrvSampleQualityRejectionReason(0.09))
        assertEquals("invalid_quality", HealthMetricsMath.hrvSampleQualityRejectionReason(1.01))
        assertNull(HealthMetricsMath.hrvSampleQualityRejectionReason(0.29))
        assertNull(HealthMetricsMath.hrvSampleQualityRejectionReason(0.54))
        assertNull(HealthMetricsMath.hrvSampleQualityRejectionReason(0.82))
    }

    @Test
    fun heartRateSummaryComputesRecentAveragesAndTrend() {
        val summary = HealthMetricsMath.heartRateSummary(
            samples = listOf(
                HeartRateSample(72.0, 1_000L),
                HeartRateSample(74.0, 61_000L),
                HeartRateSample(80.0, 121_000L),
                HeartRateSample(86.0, 181_000L),
                HeartRateSample(92.0, 241_000L)
            ),
            nowMs = 241_000L
        )

        assertEquals(89.0, summary.avg1mBpm!!, 0.001)
        assertEquals(80.8, summary.avg5mBpm!!, 0.001)
        assertTrue(summary.trendBpmPerMin!! > 4.5)
        assertEquals(2, summary.samples1m)
        assertEquals(5, summary.samples5m)
    }

    @Test
    fun heartRateSummaryKeepsLatestAcceptedValueForDuplicateTimestamp() {
        val summary = HealthMetricsMath.heartRateSummary(
            samples = listOf(
                HeartRateSample(72.0, 1_000L),
                HeartRateSample(76.0, 61_000L),
                HeartRateSample(88.0, 121_000L),
                HeartRateSample(92.0, 121_000L)
            ),
            nowMs = 121_000L
        )

        assertEquals(80.0, summary.avg5mBpm!!, 0.001)
        assertEquals(84.0, summary.avg1mBpm!!, 0.001)
        assertEquals(3, summary.samples5m)
    }

    @Test
    fun hrvRmssdSummaryComputesRecentAveragesAndTrend() {
        val summary = HealthMetricsMath.hrvRmssdSummary(
            samples = listOf(
                HrvRmssdSample(64.0, 1_000L),
                HrvRmssdSample(58.0, 61_000L),
                HrvRmssdSample(50.0, 121_000L),
                HrvRmssdSample(42.0, 181_000L),
                HrvRmssdSample(36.0, 241_000L)
            ),
            nowMs = 241_000L
        )

        assertEquals(39.0, summary.avg1mMs!!, 0.001)
        assertEquals(50.0, summary.avg5mMs!!, 0.001)
        assertTrue(summary.trendMsPerMin!! < -6.0)
        assertEquals(2, summary.samples1m)
        assertEquals(5, summary.samples5m)
    }

    @Test
    fun hrvRmssdSummaryKeepsLatestAcceptedValueForDuplicateTimestamp() {
        val summary = HealthMetricsMath.hrvRmssdSummary(
            samples = listOf(
                HrvRmssdSample(64.0, 1_000L),
                HrvRmssdSample(54.0, 61_000L),
                HrvRmssdSample(48.0, 121_000L),
                HrvRmssdSample(42.0, 121_000L)
            ),
            nowMs = 121_000L
        )

        assertEquals(53.333, summary.avg5mMs!!, 0.001)
        assertEquals(48.0, summary.avg1mMs!!, 0.001)
        assertEquals(3, summary.samples5m)
    }

    @Test
    fun hrvRmssdSummaryIgnoresImplausibleAndStaleSamples() {
        val summary = HealthMetricsMath.hrvRmssdSummary(
            samples = listOf(
                HrvRmssdSample(42.0, 1_000L),
                HrvRmssdSample(Double.NaN, 398_000L),
                HrvRmssdSample(400.0, 399_000L),
                HrvRmssdSample(34.0, 399_500L)
            ),
            nowMs = 400_000L
        )

        assertEquals(34.0, summary.avg1mMs!!, 0.001)
        assertEquals(34.0, summary.avg5mMs!!, 0.001)
        assertEquals(1, summary.samples5m)
    }

    @Test
    fun stressEstimateIsHighWhenHrIsUpAndHrvIsSuppressed() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = 98.0,
                heartRateAtMs = 95_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 68.0,
                heartRateBaselineSamples = 8,
                hrvRmssdMs = 18.0,
                hrvAtMs = 94_000L,
                hrvBaselineRmssdMs = 54.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 8,
                hrvQuality = 0.9,
                hrvAvailable = true
            )
        )

        assertTrue(estimate.score!! >= 75)
        assertEquals("high", estimate.level)
        assertTrue(estimate.confidence >= 0.75)
        assertTrue(estimate.shortText.startsWith("STR "))
        assertTrue(estimate.drivers.any { it.startsWith("hr_above_baseline") })
        assertTrue(estimate.drivers.any { it.startsWith("hrv_below_baseline") })
        assertTrue(estimate.drivers.contains("hrv_quality_90pct"))
        assertEquals(StressInsightSummary.DRIVER_HRV, estimate.primaryDriver)
    }

    @Test
    fun stressEstimateScoresLowerQualitySamsungIbiHrvEvidence() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = 82.0,
                heartRateAtMs = 99_000L,
                heartRateAvailable = true,
                heartRateSource = "health_services_passive",
                heartRateBaselineBpm = 70.0,
                heartRateBaselineSamples = 8,
                hrvRmssdMs = 18.0,
                hrvAtMs = 98_000L,
                hrvBaselineRmssdMs = 54.0,
                hrvSource = "samsung_health_sensor_ibi",
                hrvBaselineSamples = 8,
                hrvQuality = 0.55,
                hrvSdnnMs = 23.0,
                hrvPnn50Pct = 6.0,
                hrvAvailable = true
            )
        )

        assertNotNull(estimate.score)
        assertNotNull(estimate.hrvScore)
        assertTrue(estimate.hrvWeight > estimate.heartRateWeight)
        assertTrue(estimate.drivers.any { it.startsWith("hrv_below_baseline") })
        assertTrue(estimate.drivers.contains("hrv_quality_55pct"))
        assertEquals(StressInsightSummary.DRIVER_HRV, estimate.primaryDriver)
    }

    @Test
    fun stressEstimateIgnoresFreshVitalsWithRejectedSampleQuality() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = 118.0,
                heartRateAtMs = 99_000L,
                heartRateAvailable = true,
                heartRateSampleQuality = "low_accuracy",
                heartRateBaselineBpm = 68.0,
                heartRateBaselineSamples = 8,
                heartRateAvg1mBpm = 116.0,
                heartRateAvg5mBpm = 108.0,
                heartRateTrendBpmPerMin = 6.0,
                heartRateSamples1m = 4,
                heartRateSamples5m = 8,
                hrvRmssdMs = 14.0,
                hrvAtMs = 98_000L,
                hrvSampleQuality = "low_quality",
                hrvBaselineRmssdMs = 54.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 8,
                hrvQuality = 0.9,
                hrvAvg1mMs = 16.0,
                hrvAvg5mMs = 22.0,
                hrvTrendMsPerMin = -5.0,
                hrvSamples1m = 3,
                hrvSamples5m = 8,
                hrvAvailable = true
            )
        )

        assertNull(estimate.score)
        assertNull(estimate.heartRateScore)
        assertNull(estimate.hrvScore)
        assertTrue(estimate.drivers.contains("hr_sample_quality_rejected"))
        assertTrue(estimate.drivers.contains("hrv_sample_quality_rejected"))
        assertFalse(estimate.drivers.any { it.startsWith("hr_above_baseline") })
        assertFalse(estimate.drivers.any { it.startsWith("hrv_below_baseline") })
        assertFalse(estimate.drivers.any { it.startsWith("hr_1m_avg") })
        assertFalse(estimate.drivers.any { it.startsWith("hrv_1m_avg") })
    }

    @Test
    fun stressEstimateUsesFreshEdaAsWeakCorroboratingEvidence() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = 98.0,
                heartRateAtMs = 95_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 68.0,
                heartRateBaselineSamples = 8,
                hrvRmssdMs = 18.0,
                hrvAtMs = 94_000L,
                hrvBaselineRmssdMs = 54.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 8,
                hrvQuality = 0.9,
                hrvAvailable = true,
                edaAvailable = true,
                edaSkinConductanceUs = 8.5,
                edaAtMs = 96_000L,
                edaSource = SAMSUNG_HEALTH_SENSOR_EDA_SOURCE,
                edaSampleQuality = "accepted"
            )
        )

        assertNotNull(estimate.edaScore)
        assertTrue(estimate.hrvWeight > estimate.heartRateWeight)
        assertTrue(estimate.edaWeight < estimate.hrvWeight)
        assertTrue(estimate.drivers.any { it.startsWith("eda_skin_conductance_") })
        assertTrue(estimate.drivers.any { it.startsWith("eda_elevated_") })
        assertEquals(StressInsightSummary.DRIVER_HRV, estimate.primaryDriver)
    }

    @Test
    fun stressEstimateDoesNotDisplayEdaOnlySignal() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = null,
                heartRateAtMs = 0L,
                heartRateAvailable = false,
                heartRateBaselineBpm = null,
                hrvRmssdMs = null,
                hrvAtMs = 0L,
                hrvBaselineRmssdMs = null,
                hrvAvailable = false,
                edaAvailable = true,
                edaSkinConductanceUs = 18.0,
                edaAtMs = 99_000L,
                edaSource = SAMSUNG_HEALTH_SENSOR_EDA_SOURCE,
                edaSampleQuality = "accepted"
            )
        )

        assertEquals(84.0, estimate.edaScore!!, 0.001)
        assertTrue(estimate.confidence < StressDisplayPolicy.MIN_DISPLAY_CONFIDENCE)
        assertFalse(
            StressDisplayPolicy.isDisplayable(
                estimate.score,
                estimate.confidence,
                estimate.evidenceAtMs,
                nowMs = 100_000L
            )
        )
        assertTrue(estimate.drivers.contains("hr_unavailable"))
        assertTrue(estimate.drivers.contains("hrv_unavailable"))
    }

    @Test
    fun stressEstimateRejectsEdaWhenCurrentSampleQualityIsRejected() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = null,
                heartRateAtMs = 0L,
                heartRateAvailable = false,
                heartRateBaselineBpm = null,
                hrvRmssdMs = null,
                hrvAtMs = 0L,
                hrvBaselineRmssdMs = null,
                hrvAvailable = false,
                edaAvailable = true,
                edaSkinConductanceUs = 18.0,
                edaAtMs = 99_000L,
                edaSource = SAMSUNG_HEALTH_SENSOR_EDA_SOURCE,
                edaSampleQuality = "low_signal_quality"
            )
        )

        assertNull(estimate.score)
        assertNull(estimate.edaScore)
        assertTrue(estimate.drivers.contains("eda_sample_quality_rejected"))
        assertFalse(estimate.drivers.any { it.startsWith("eda_skin_conductance_") })
    }

    @Test
    fun stressEstimateCarriesFreshEdaUnavailableReasonWhenTrackerIsBlocked() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = null,
                heartRateAtMs = 0L,
                heartRateAvailable = false,
                heartRateBaselineBpm = null,
                hrvRmssdMs = null,
                hrvAtMs = 0L,
                hrvBaselineRmssdMs = null,
                hrvAvailable = false,
                edaAvailable = false,
                edaAvailabilityAtMs = 99_000L,
                edaAvailabilitySource = SAMSUNG_HEALTH_SENSOR_EDA_SOURCE,
                edaAvailabilityReason = "SDK_POLICY_ERROR"
            )
        )

        assertNull(estimate.score)
        assertEquals(99_000L, estimate.evidenceAtMs)
        assertTrue(estimate.drivers.contains("eda_unavailable_reason_sdk_policy_error"))
        assertTrue(estimate.drivers.contains("eda_availability_source_samsung_health_sensor_eda"))
        assertFalse(estimate.drivers.contains("eda_waiting_or_stale"))
    }

    @Test
    fun stressEstimateExposesModelAuditFields() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = 98.0,
                heartRateAtMs = 95_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 68.0,
                heartRateBaselineSamples = 8,
                heartRateSamples5m = 3,
                hrvRmssdMs = 18.0,
                hrvAtMs = 94_000L,
                hrvBaselineRmssdMs = 54.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 8,
                hrvQuality = 0.9,
                hrvSdnnMs = 18.0,
                hrvPnn50Pct = 2.0,
                hrvAvailable = true
            )
        )

        assertEquals(HealthMetricsMath.STRESS_MODEL_VERSION, estimate.modelVersion)
        assertNotNull(estimate.heartRateScore)
        assertNotNull(estimate.hrvScore)
        assertEquals(0.36, estimate.heartRateWeight, 0.001)
        assertEquals(0.594, estimate.hrvWeight, 0.001)
        assertEquals(0.0, estimate.edaWeight, 0.001)
        assertEquals(1.0, estimate.heartRateBaselineMaturity, 0.001)
        assertEquals(1.0, estimate.hrvBaselineMaturity, 0.001)
        assertEquals(0.9, estimate.hrvQualityWeight, 0.001)
        assertEquals(10.0, estimate.hrvDiagnosticAdjustment!!, 0.001)
        assertTrue(!estimate.hrOnlyFallback)
        assertTrue(!estimate.hrvOnlyFallback)
        assertEquals(StressInsightSummary.DRIVER_HRV, estimate.primaryDriver)
    }

    @Test
    fun stressEstimateBoostsConfidenceWhenHeartRateAndHrvAgree() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = 100.0,
                heartRateAtMs = 99_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 70.0,
                heartRateBaselineSamples = 8,
                hrvRmssdMs = 18.0,
                hrvAtMs = 98_000L,
                hrvBaselineRmssdMs = 54.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 8,
                hrvQuality = 0.9,
                hrvAvailable = true
            )
        )

        assertEquals("aligned_high", estimate.signalAlignment)
        assertEquals(0.04, estimate.signalConfidenceAdjustment!!, 0.001)
        assertEquals(1_000L, estimate.signalSkewMs)
        assertTrue(estimate.confidence >= 0.80)
        assertTrue(estimate.drivers.contains("stress_signals_aligned_high"))
    }

    @Test
    fun stressEstimateRollingConfidenceRequiresUsableRollingSummaries() {
        val withoutRollingSummaries = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = 100.0,
                heartRateAtMs = 99_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 70.0,
                heartRateBaselineSamples = 8,
                heartRateSamples5m = 5,
                hrvRmssdMs = 18.0,
                hrvAtMs = 98_000L,
                hrvBaselineRmssdMs = 54.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 8,
                hrvQuality = 0.9,
                hrvSamples5m = 4,
                hrvAvailable = true
            )
        )
        val withRollingSummaries = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = 100.0,
                heartRateAtMs = 99_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 70.0,
                heartRateBaselineSamples = 8,
                heartRateAvg5mBpm = 98.0,
                heartRateSamples5m = 5,
                hrvRmssdMs = 18.0,
                hrvAtMs = 98_000L,
                hrvBaselineRmssdMs = 54.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 8,
                hrvQuality = 0.9,
                hrvAvg5mMs = 24.0,
                hrvSamples5m = 4,
                hrvAvailable = true
            )
        )

        assertEquals("aligned_high", withoutRollingSummaries.signalAlignment)
        assertEquals(0.81, withoutRollingSummaries.confidence, 0.001)
        assertTrue(withRollingSummaries.confidence > withoutRollingSummaries.confidence)
    }

    @Test
    fun stressEstimateDownWeightsConflictingHeartRateAndHrvEvidence() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = 78.0,
                heartRateAtMs = 99_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 70.0,
                heartRateBaselineSamples = 8,
                hrvRmssdMs = 18.0,
                hrvAtMs = 98_000L,
                hrvBaselineRmssdMs = 54.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 8,
                hrvQuality = 0.9,
                hrvAvailable = true
            )
        )

        assertEquals("mixed_hrv_high", estimate.signalAlignment)
        assertEquals(-0.08, estimate.signalConfidenceAdjustment!!, 0.001)
        assertEquals(1_000L, estimate.signalSkewMs)
        assertTrue(estimate.confidence < 0.75)
        assertTrue(estimate.drivers.contains("stress_signals_mixed_hrv_high"))
    }

    @Test
    fun stressEstimateDownWeightsTimeSkewedHeartRateAndHrvEvidence() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = 100.0,
                heartRateAtMs = 99_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 70.0,
                heartRateBaselineSamples = 8,
                hrvRmssdMs = 18.0,
                hrvAtMs = 8_000L,
                hrvBaselineRmssdMs = 54.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 8,
                hrvQuality = 0.9,
                hrvAvailable = true
            )
        )

        assertEquals("time_skewed", estimate.signalAlignment)
        assertEquals(-0.04, estimate.signalConfidenceAdjustment!!, 0.001)
        assertEquals(91_000L, estimate.signalSkewMs)
        assertEquals(0.62, estimate.confidence, 0.001)
        assertTrue(estimate.drivers.contains("stress_signals_time_skewed"))
        assertTrue(!estimate.drivers.contains("stress_signals_aligned_high"))
    }

    @Test
    fun stressEstimateMarksModeratelyOffsetHeartRateAndHrvEvidence() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = 100.0,
                heartRateAtMs = 99_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 70.0,
                heartRateBaselineSamples = 8,
                hrvRmssdMs = 18.0,
                hrvAtMs = 44_000L,
                hrvBaselineRmssdMs = 54.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 8,
                hrvQuality = 0.9,
                hrvAvailable = true
            )
        )

        assertEquals("time_offset", estimate.signalAlignment)
        assertEquals(-0.02, estimate.signalConfidenceAdjustment!!, 0.001)
        assertEquals(55_000L, estimate.signalSkewMs)
        assertTrue(estimate.confidence >= StressDisplayPolicy.MIN_DISPLAY_CONFIDENCE)
        assertTrue(estimate.drivers.contains("stress_signals_time_offset"))
        assertTrue(!estimate.drivers.contains("stress_signals_aligned_high"))
    }

    @Test
    fun stressEstimateUsesFallingRecentHrvTrendAsStressEvidence() {
        val flat = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 300_000L,
                heartRateBpm = 84.0,
                heartRateAtMs = 299_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 72.0,
                heartRateBaselineSamples = 8,
                hrvRmssdMs = 34.0,
                hrvAtMs = 298_000L,
                hrvBaselineRmssdMs = 60.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 8,
                hrvQuality = 0.9,
                hrvAvailable = true
            )
        )
        val falling = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 300_000L,
                heartRateBpm = 84.0,
                heartRateAtMs = 299_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 72.0,
                heartRateBaselineSamples = 8,
                hrvRmssdMs = 34.0,
                hrvAtMs = 298_000L,
                hrvBaselineRmssdMs = 60.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 8,
                hrvQuality = 0.9,
                hrvAvg1mMs = 36.0,
                hrvAvg5mMs = 48.0,
                hrvTrendMsPerMin = -6.5,
                hrvSamples1m = 3,
                hrvSamples5m = 5,
                hrvAvailable = true
            )
        )

        assertTrue(falling.score!! > flat.score!!)
        assertTrue(falling.confidence > flat.confidence)
        assertTrue(falling.drivers.contains("hrv_5m_avg_48ms"))
        assertTrue(falling.drivers.contains("hrv_trend_down_7ms_per_min"))
    }

    @Test
    fun stressEstimateUsesSdnnAndPnn50AsSecondaryHrvEvidence() {
        val neutral = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 300_000L,
                heartRateBpm = 84.0,
                heartRateAtMs = 299_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 72.0,
                heartRateBaselineSamples = 8,
                hrvRmssdMs = 40.0,
                hrvAtMs = 298_000L,
                hrvBaselineRmssdMs = 60.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 8,
                hrvQuality = 0.9,
                hrvAvailable = true
            )
        )
        val corroborated = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 300_000L,
                heartRateBpm = 84.0,
                heartRateAtMs = 299_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 72.0,
                heartRateBaselineSamples = 8,
                hrvRmssdMs = 40.0,
                hrvAtMs = 298_000L,
                hrvBaselineRmssdMs = 60.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 8,
                hrvQuality = 0.9,
                hrvSdnnMs = 18.0,
                hrvPnn50Pct = 2.0,
                hrvAvailable = true
            )
        )

        assertTrue(corroborated.score!! > neutral.score!!)
        assertTrue(corroborated.drivers.contains("hrv_sdnn_low_18ms"))
        assertTrue(corroborated.drivers.contains("hrv_pnn50_low_2pct"))
    }

    @Test
    fun stressEstimateUsesRecentHrvDropBeforeMatureBaselineAsCorroboratingSignal() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 300_000L,
                heartRateBpm = 100.0,
                heartRateAtMs = 299_000L,
                heartRateAvailable = true,
                heartRateSource = "health_services_measure",
                heartRateBaselineBpm = null,
                hrvRmssdMs = 45.0,
                hrvAtMs = 299_000L,
                hrvAvailable = true,
                hrvQuality = 0.90,
                hrvBaselineRmssdMs = null,
                hrvSource = "sensor_type_heart_beat",
                hrvAvg1mMs = 48.0,
                hrvAvg5mMs = 100.0,
                hrvSamples1m = 2,
                hrvSamples5m = 5
            )
        )

        assertNotNull(estimate.score)
        assertTrue(estimate.score!! >= 60)
        assertEquals("elevated", estimate.level)
        assertTrue(estimate.confidence >= StressDisplayPolicy.MIN_DISPLAY_CONFIDENCE)
        assertTrue(estimate.hrvScore!! >= 55.0)
        assertEquals(StressInsightSummary.DRIVER_MIXED, estimate.primaryDriver)
        assertTrue(estimate.drivers.contains("hrv_below_recent_55pct"))
        assertTrue(estimate.drivers.contains("hrv_5m_avg_100ms"))
        assertTrue(!estimate.drivers.any { it.startsWith("hrv_below_baseline") })
    }

    @Test
    fun recentHrvDropRequiresEnoughRollingHistoryAndMeaningfulDrop() {
        assertEquals(
            55.0,
            HealthMetricsMath.hrvRecentDropPctOrNull(
                rmssdMs = 45.0,
                avg5mMs = 100.0,
                samples5m = 5
            )!!,
            0.001
        )

        assertNull(HealthMetricsMath.hrvRecentDropPctOrNull(rmssdMs = 85.0, avg5mMs = 100.0, samples5m = 5))
        assertNull(HealthMetricsMath.hrvRecentDropPctOrNull(rmssdMs = 45.0, avg5mMs = 100.0, samples5m = 2))
        assertNull(HealthMetricsMath.hrvRecentDropPctOrNull(rmssdMs = 12.0, avg5mMs = 24.0, samples5m = 5))
    }

    @Test
    fun stressEstimateUsesRecentHeartRateRiseBeforeMatureBaselineAsCorroboratingSignal() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 300_000L,
                heartRateBpm = 96.0,
                heartRateAtMs = 299_000L,
                heartRateAvailable = true,
                heartRateSource = "health_services_measure",
                heartRateBaselineBpm = null,
                heartRateAvg1mBpm = 93.0,
                heartRateAvg5mBpm = 70.0,
                heartRateSamples1m = 3,
                heartRateSamples5m = 5,
                hrvRmssdMs = 36.0,
                hrvAtMs = 299_000L,
                hrvAvailable = true,
                hrvQuality = 0.90,
                hrvBaselineRmssdMs = null,
                hrvSource = "sensor_type_heart_beat",
                hrvAvg5mMs = 42.0,
                hrvSamples5m = 5
            )
        )

        assertNotNull(estimate.score)
        assertTrue(estimate.score!! >= 55)
        assertEquals("elevated", estimate.level)
        assertTrue(estimate.confidence >= StressDisplayPolicy.MIN_DISPLAY_CONFIDENCE)
        assertTrue(estimate.heartRateScore!! >= 70.0)
        assertEquals(StressInsightSummary.DRIVER_HEART_RATE, estimate.primaryDriver)
        assertTrue(estimate.drivers.contains("hr_above_recent_26bpm"))
        assertTrue(estimate.drivers.contains("hr_5m_avg_70bpm"))
        assertTrue(!estimate.drivers.any { it.startsWith("hr_above_baseline") })
    }

    @Test
    fun recentHeartRateRiseRequiresEnoughRollingHistoryAndMeaningfulRise() {
        assertEquals(
            26.0,
            HealthMetricsMath.heartRateRecentRiseBpmOrNull(
                bpm = 104.0,
                avg5mBpm = 78.0,
                samples5m = 5
            )!!,
            0.001
        )

        assertNull(HealthMetricsMath.heartRateRecentRiseBpmOrNull(bpm = 89.0, avg5mBpm = 78.0, samples5m = 5))
        assertNull(HealthMetricsMath.heartRateRecentRiseBpmOrNull(bpm = 104.0, avg5mBpm = 78.0, samples5m = 2))
        assertNull(HealthMetricsMath.heartRateRecentRiseBpmOrNull(bpm = 224.0, avg5mBpm = 78.0, samples5m = 5))
    }

    @Test
    fun stressEstimateLetsStrongSdnnAndPnn50DampenRmssdStress() {
        val neutral = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 300_000L,
                heartRateBpm = 84.0,
                heartRateAtMs = 299_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 72.0,
                heartRateBaselineSamples = 8,
                hrvRmssdMs = 34.0,
                hrvAtMs = 298_000L,
                hrvBaselineRmssdMs = 60.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 8,
                hrvQuality = 0.9,
                hrvAvailable = true
            )
        )
        val counterEvidence = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 300_000L,
                heartRateBpm = 84.0,
                heartRateAtMs = 299_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 72.0,
                heartRateBaselineSamples = 8,
                hrvRmssdMs = 34.0,
                hrvAtMs = 298_000L,
                hrvBaselineRmssdMs = 60.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 8,
                hrvQuality = 0.9,
                hrvSdnnMs = 84.0,
                hrvPnn50Pct = 42.0,
                hrvAvailable = true
            )
        )

        assertTrue(counterEvidence.score!! < neutral.score!!)
        assertTrue(counterEvidence.drivers.contains("hrv_sdnn_high_84ms"))
        assertTrue(counterEvidence.drivers.contains("hrv_pnn50_high_42pct"))
    }

    @Test
    fun stressEstimateRejectsLowQualityHrvForStressScoring() {
        val highQuality = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = 82.0,
                heartRateAtMs = 99_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 72.0,
                heartRateBaselineSamples = 8,
                hrvRmssdMs = 14.0,
                hrvAtMs = 98_000L,
                hrvBaselineRmssdMs = 60.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 8,
                hrvQuality = 0.95,
                hrvAvailable = true
            )
        )
        val lowQuality = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = 82.0,
                heartRateAtMs = 99_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 72.0,
                heartRateBaselineSamples = 8,
                hrvRmssdMs = 14.0,
                hrvAtMs = 98_000L,
                hrvBaselineRmssdMs = 60.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 8,
                hrvQuality = 0.20,
                hrvAvailable = true
            )
        )

        assertTrue(highQuality.score!! > lowQuality.score!!)
        assertTrue(highQuality.confidence > lowQuality.confidence)
        assertTrue(lowQuality.confidence < 0.55)
        assertTrue(lowQuality.drivers.contains("hrv_low_quality_20pct"))
        assertTrue(lowQuality.drivers.any { it.startsWith("hrv_below_baseline") })
        assertFalse(lowQuality.drivers.contains("hrv_quality_rejected"))
        assertFalse(lowQuality.drivers.contains("hrv_quality_unusable"))
    }

    @Test
    fun stressEstimateUsesLowConfidenceHrvWithReducedWeight() {
        val highQuality = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = 82.0,
                heartRateAtMs = 99_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 72.0,
                heartRateBaselineSamples = 8,
                hrvRmssdMs = 14.0,
                hrvAtMs = 98_000L,
                hrvBaselineRmssdMs = 60.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 8,
                hrvQuality = 0.95,
                hrvAvailable = true
            )
        )
        val lowConfidence = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = 82.0,
                heartRateAtMs = 99_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 72.0,
                heartRateBaselineSamples = 8,
                hrvRmssdMs = 14.0,
                hrvAtMs = 98_000L,
                hrvBaselineRmssdMs = 60.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 8,
                hrvQuality = 0.45,
                hrvAvailable = true
            )
        )

        assertNotNull(lowConfidence.hrvScore)
        assertTrue(lowConfidence.hrvWeight < highQuality.hrvWeight)
        assertTrue(lowConfidence.confidence < highQuality.confidence)
        assertEquals(0.45, lowConfidence.hrvQualityWeight, 0.001)
        assertTrue(lowConfidence.drivers.contains("hrv_low_quality_45pct"))
        assertFalse(lowConfidence.drivers.contains("hrv_quality_rejected"))
        assertFalse(lowConfidence.drivers.contains("hrv_quality_unusable"))
    }

    @Test
    fun stressEstimateUsesDecayedHrvLookbackWhenNewestWindowIsStale() {
        val fresh = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 900_000L,
                heartRateBpm = 92.0,
                heartRateAtMs = 899_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 72.0,
                heartRateBaselineSamples = 8,
                hrvRmssdMs = 16.0,
                hrvAtMs = 898_000L,
                hrvBaselineRmssdMs = 60.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 8,
                hrvQuality = 0.8,
                hrvAvg5mMs = 18.0,
                hrvSamples5m = 4,
                hrvAvailable = true
            )
        )
        val lookback = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 900_000L,
                heartRateBpm = 92.0,
                heartRateAtMs = 899_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 72.0,
                heartRateBaselineSamples = 8,
                hrvRmssdMs = 16.0,
                hrvAtMs = 300_000L,
                hrvBaselineRmssdMs = 60.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 8,
                hrvQuality = 0.8,
                hrvAvg5mMs = 18.0,
                hrvSamples5m = 4,
                hrvAvailable = true
            )
        )

        assertNotNull(lookback.hrvScore)
        assertTrue(lookback.hrvWeight < fresh.hrvWeight)
        assertTrue(lookback.confidence < fresh.confidence)
        assertTrue(lookback.drivers.contains("hrv_lookback_16ms"))
        assertTrue(lookback.drivers.contains("hrv_lookback_age_10m"))
        assertNull(lookback.signalAlignment)
        assertFalse(lookback.drivers.contains("stress_signals_time_skewed"))
    }

    @Test
    fun stressEstimateUsesHrvLookbackAtLowConfidenceWhenHeartRateIsMissing() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 900_000L,
                heartRateBpm = null,
                heartRateAtMs = 0L,
                heartRateAvailable = false,
                heartRateBaselineBpm = null,
                hrvRmssdMs = 16.0,
                hrvAtMs = 300_000L,
                hrvBaselineRmssdMs = 60.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 8,
                hrvQuality = 0.8,
                hrvAvg5mMs = 18.0,
                hrvSamples5m = 4,
                hrvAvailable = true
            )
        )

        assertNotNull(estimate.score)
        assertNotNull(estimate.hrvScore)
        assertEquals(StressInsightSummary.DRIVER_HRV, estimate.primaryDriver)
        assertTrue(estimate.hrvWeight > 0.0)
        assertTrue(estimate.confidence > 0.0)
        assertTrue(estimate.confidence < StressDisplayPolicy.MIN_DISPLAY_CONFIDENCE)
        assertTrue(estimate.drivers.contains("hrv_lookback_16ms"))
        assertTrue(estimate.drivers.contains("hrv_lookback_age_10m"))
        assertTrue(estimate.drivers.contains("hr_unavailable"))
        assertEquals(300_000L, estimate.evidenceAtMs)
    }

    @Test
    fun stressEstimateDropsHrvLookbackOutsideLookbackWindow() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 5_000_000L,
                heartRateBpm = null,
                heartRateAtMs = 0L,
                heartRateAvailable = false,
                heartRateBaselineBpm = null,
                hrvRmssdMs = 16.0,
                hrvAtMs = 300_000L,
                hrvBaselineRmssdMs = 60.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 8,
                hrvQuality = 0.8,
                hrvAvailable = true
            )
        )

        assertNull(estimate.score)
        assertNull(estimate.hrvScore)
        assertEquals(0.0, estimate.hrvWeight, 0.001)
        assertEquals(0.0, estimate.confidence, 0.001)
        assertFalse(estimate.drivers.any { it.startsWith("hrv_lookback") })
        assertTrue(estimate.drivers.contains("hrv_waiting_or_stale"))
    }

    @Test
    fun lowQualityHrvAloneProducesLowConfidenceStressScore() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = null,
                heartRateAtMs = 0L,
                heartRateBaselineBpm = null,
                hrvRmssdMs = 10.0,
                hrvAtMs = 99_000L,
                hrvBaselineRmssdMs = 60.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 8,
                hrvQuality = 0.20,
                hrvAvailable = true
            )
        )

        assertNotNull(estimate.score)
        assertEquals("unknown", estimate.level)
        assertEquals("STR --", estimate.shortText)
        assertTrue(estimate.confidence > 0.01)
        assertTrue(estimate.confidence < StressDisplayPolicy.MIN_DISPLAY_CONFIDENCE)
        assertTrue(estimate.hrvWeight > 0.0)
        assertTrue(estimate.drivers.contains("hrv_low_quality_20pct"))
        assertFalse(estimate.drivers.contains("hrv_quality_rejected"))
        assertFalse(estimate.drivers.contains("hrv_quality_unusable"))
        assertTrue(estimate.drivers.any { it.startsWith("hrv_below_baseline") })
    }

    @Test
    fun missingQualityHrvProducesLowConfidenceStressScore() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = null,
                heartRateAtMs = 0L,
                heartRateBaselineBpm = null,
                hrvRmssdMs = 10.0,
                hrvAtMs = 99_000L,
                hrvBaselineRmssdMs = 60.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 8,
                hrvQuality = null,
                hrvAvailable = true
            )
        )

        assertNotNull(estimate.score)
        assertNotNull(estimate.hrvScore)
        assertEquals("unknown", estimate.level)
        assertEquals("STR --", estimate.shortText)
        assertEquals(0.20, estimate.hrvQualityWeight, 0.001)
        assertTrue(estimate.hrvWeight > 0.0)
        assertTrue(estimate.confidence > 0.01)
        assertTrue(estimate.confidence < StressDisplayPolicy.MIN_DISPLAY_CONFIDENCE)
        assertTrue(estimate.drivers.contains("hrv_missing_quality"))
        assertFalse(estimate.drivers.contains("hrv_quality_rejected"))
        assertFalse(estimate.drivers.contains("hrv_quality_unusable"))
        assertTrue(estimate.drivers.any { it.startsWith("hrv_below_baseline") })
    }

    @Test
    fun stressEstimateIgnoresFreshHrvWhenAvailabilityIsFalse() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = null,
                heartRateAtMs = 0L,
                heartRateBaselineBpm = null,
                hrvRmssdMs = 10.0,
                hrvAtMs = 99_000L,
                hrvBaselineRmssdMs = 60.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 8,
                hrvQuality = 0.95,
                hrvAvailable = false
            )
        )

        assertEquals(null, estimate.score)
        assertEquals(0.0, estimate.confidence, 0.001)
        assertTrue(estimate.drivers.contains("hrv_unavailable"))
        assertTrue(!estimate.drivers.any { it.startsWith("hrv_below_baseline") })
    }

    @Test
    fun stressEstimateIgnoresFreshHrvWithoutSource() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = null,
                heartRateAtMs = 0L,
                heartRateBaselineBpm = null,
                hrvRmssdMs = 10.0,
                hrvAtMs = 99_000L,
                hrvBaselineRmssdMs = 60.0,
                hrvBaselineSamples = 8,
                hrvQuality = 0.95,
                hrvAvailable = true
            )
        )

        assertNull(estimate.score)
        assertNull(estimate.hrvScore)
        assertEquals(0.0, estimate.confidence, 0.001)
        assertTrue(estimate.drivers.contains("hrv_source_missing"))
        assertTrue(estimate.drivers.contains("hrv_waiting_or_stale"))
        assertTrue(!estimate.drivers.any { it.startsWith("hrv_below_baseline") })
    }

    @Test
    fun stressEstimateCarriesFreshHeartRateSourceMissingDiagnostic() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateAvailable = true,
                heartRateBpm = 98.0,
                heartRateAtMs = 99_000L,
                heartRateBaselineBpm = 72.0,
                heartRateBaselineSamples = 8,
                hrvRmssdMs = null,
                hrvAtMs = 0L,
                hrvBaselineRmssdMs = null,
                hrvAvailable = false
            )
        )

        assertNotNull(estimate.heartRateScore)
        assertTrue(estimate.drivers.contains("hr_source_missing"))
    }

    @Test
    fun stressEstimateCarriesHrvAvailabilityReasonWhenRmssdCannotScore() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = 88.0,
                heartRateAtMs = 99_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 70.0,
                heartRateBaselineSamples = 8,
                hrvRmssdMs = null,
                hrvAtMs = 0L,
                hrvBaselineRmssdMs = null,
                hrvSource = "sensor_type_heart_beat",
                hrvAvailable = false,
                hrvAvailabilityAtMs = 98_000L,
                hrvAvailabilitySource = "sensor_type_heart_beat",
                hrvAvailabilityReason = "waiting for beat events"
            )
        )

        assertTrue(estimate.drivers.contains("hrv_unavailable"))
        assertTrue(estimate.drivers.contains("hrv_unavailable_reason_waiting_for_beat_events"))
        assertTrue(estimate.drivers.contains("hrv_availability_source_sensor_type_heart_beat"))
    }

    @Test
    fun stressEstimateKeepsLongLivedHrvAvailabilityReasonBeyondRmssdWindow() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 98_000L + HealthSignalFreshness.HRV_MS + 1L,
                heartRateBpm = null,
                heartRateAtMs = 0L,
                heartRateAvailable = false,
                heartRateBaselineBpm = null,
                hrvRmssdMs = null,
                hrvAtMs = 0L,
                hrvBaselineRmssdMs = null,
                hrvSource = "sensor_type_heart_beat",
                hrvAvailable = false,
                hrvAvailabilityAtMs = 98_000L,
                hrvAvailabilitySource = "sensor_type_heart_beat",
                hrvAvailabilityReason = "sensor unavailable"
            )
        )

        assertNull(estimate.score)
        assertEquals(98_000L, estimate.evidenceAtMs)
        assertTrue(estimate.drivers.contains("hrv_unavailable"))
        assertTrue(estimate.drivers.contains("hrv_unavailable_reason_sensor_unavailable"))
        assertTrue(estimate.drivers.contains("hrv_availability_source_sensor_type_heart_beat"))
    }

    @Test
    fun stressEstimateUsesFreshRawBeatCapabilityAsWaitingHrvDiagnostic() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = null,
                heartRateAtMs = 0L,
                heartRateAvailable = false,
                heartRateBaselineBpm = null,
                hrvRmssdMs = null,
                hrvAtMs = 0L,
                hrvBaselineRmssdMs = null,
                hrvSource = "sensor_type_heart_beat",
                hrvAvailable = false,
                rawHeartBeatSensorAvailable = true,
                androidSensorCapabilitiesAtMs = 99_000L
            )
        )

        assertNull(estimate.score)
        assertEquals(99_000L, estimate.evidenceAtMs)
        assertTrue(estimate.drivers.contains("hrv_unavailable"))
        assertTrue(estimate.drivers.contains("hrv_unavailable_reason_waiting_for_beat_events"))
        assertTrue(estimate.drivers.contains("hrv_availability_source_android_sensor_manager"))
    }

    @Test
    fun stressEstimateUsesFreshMissingRawBeatCapabilityAsUnavailableHrvDiagnostic() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = null,
                heartRateAtMs = 0L,
                heartRateAvailable = false,
                heartRateBaselineBpm = null,
                hrvRmssdMs = null,
                hrvAtMs = 0L,
                hrvBaselineRmssdMs = null,
                hrvSource = "sensor_type_heart_beat",
                hrvAvailable = false,
                rawHeartBeatSensorAvailable = false,
                androidSensorCapabilitiesAtMs = 99_000L
            )
        )

        assertNull(estimate.score)
        assertEquals(99_000L, estimate.evidenceAtMs)
        assertTrue(estimate.drivers.contains("hrv_unavailable"))
        assertTrue(estimate.drivers.contains("hrv_unavailable_reason_sensor_unavailable"))
        assertTrue(estimate.drivers.contains("hrv_availability_source_android_sensor_manager"))
    }

    @Test
    fun stressEstimatePrefersFreshSamsungRejectedHrvOverAndroidUnavailableDiagnostic() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = null,
                heartRateAtMs = 0L,
                heartRateAvailable = false,
                heartRateBaselineBpm = null,
                hrvRmssdMs = null,
                hrvAtMs = 0L,
                hrvBaselineRmssdMs = null,
                hrvSource = null,
                hrvAvailable = false,
                rawHeartBeatSensorAvailable = false,
                androidSensorCapabilitiesAtMs = 99_000L,
                hrvRmssdRejectedAtMs = 99_500L,
                hrvRmssdRejectedSource = SAMSUNG_HEALTH_SENSOR_HRV_SOURCE,
                hrvRmssdRejectedReason = "insufficient_clean_rr",
                hrvRmssdRejectedCleanRrCount = 7,
                hrvRmssdRejectedRawRrCount = 24
            )
        )

        assertNull(estimate.score)
        assertEquals(99_500L, estimate.evidenceAtMs)
        assertTrue(estimate.drivers.contains("hrv_unavailable"))
        assertTrue(estimate.drivers.contains("hrv_rejected_insufficient_clean_rr"))
        assertTrue(estimate.drivers.contains("hrv_rejected_source_samsung_health_sensor_ibi"))
        assertTrue(estimate.drivers.contains("hrv_rejected_rr_7_24"))
        assertFalse(estimate.drivers.contains("hrv_unavailable_reason_sensor_unavailable"))
        assertFalse(estimate.drivers.contains("hrv_availability_source_android_sensor_manager"))
    }

    @Test
    fun stressEstimateDoesNotUseStaleRawBeatCapabilityAsCurrentWaitingHrvDiagnostic() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 99_000L + HealthSignalFreshness.HRV_AVAILABILITY_MS + 1L,
                heartRateBpm = null,
                heartRateAtMs = 0L,
                heartRateAvailable = false,
                heartRateBaselineBpm = null,
                hrvRmssdMs = null,
                hrvAtMs = 0L,
                hrvBaselineRmssdMs = null,
                hrvSource = "sensor_type_heart_beat",
                hrvAvailable = false,
                rawHeartBeatSensorAvailable = true,
                androidSensorCapabilitiesAtMs = 99_000L
            )
        )

        assertNull(estimate.score)
        assertEquals(0L, estimate.evidenceAtMs)
        assertTrue(estimate.drivers.contains("hrv_unavailable"))
        assertTrue(!estimate.drivers.contains("hrv_unavailable_reason_waiting_for_beat_events"))
        assertTrue(!estimate.drivers.contains("hrv_availability_source_android_sensor_manager"))
    }

    @Test
    fun stressEstimateUsesFreshHrvAvailabilityAsNoScoreEvidenceTimestamp() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = null,
                heartRateAtMs = 0L,
                heartRateAvailable = false,
                heartRateBaselineBpm = null,
                hrvRmssdMs = null,
                hrvAtMs = 0L,
                hrvBaselineRmssdMs = null,
                hrvSource = "sensor_type_heart_beat",
                hrvAvailable = false,
                hrvAvailabilityAtMs = 98_000L,
                hrvAvailabilitySource = "sensor_type_heart_beat",
                hrvAvailabilityReason = "waiting for beat events"
            )
        )

        assertNull(estimate.score)
        assertEquals(98_000L, estimate.evidenceAtMs)
        assertTrue(estimate.drivers.contains("hrv_unavailable_reason_waiting_for_beat_events"))
        assertTrue(estimate.drivers.contains("hrv_availability_source_sensor_type_heart_beat"))
    }

    @Test
    fun stressEstimateUsesFreshHeartRateAvailabilityAsNoScoreEvidenceTimestamp() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = null,
                heartRateAtMs = 0L,
                heartRateAvailable = false,
                heartRateBaselineBpm = null,
                heartRateAvailabilityAtMs = 99_000L,
                heartRateAvailabilitySource = "permission",
                heartRateAvailabilityReason = "READ_HEART_RATE missing",
                hrvRmssdMs = null,
                hrvAtMs = 0L,
                hrvBaselineRmssdMs = null,
                hrvSource = "sensor_type_heart_beat",
                hrvAvailable = false
            )
        )

        assertNull(estimate.score)
        assertEquals(99_000L, estimate.evidenceAtMs)
        assertTrue(estimate.drivers.contains("hr_unavailable_reason_read_heart_rate_missing"))
        assertTrue(estimate.drivers.contains("hr_availability_source_permission"))
    }

    @Test
    fun stressEstimateUsesSourceProvenancedHeartRateWhenAvailabilityIsWaiting() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = 132.0,
                heartRateAtMs = 99_000L,
                heartRateAvailable = false,
                heartRateSource = "health_services_measure",
                heartRateBaselineBpm = 70.0,
                heartRateBaselineSamples = 8,
                hrvRmssdMs = null,
                hrvAtMs = 0L,
                hrvBaselineRmssdMs = null,
                hrvSource = "sensor_type_heart_beat",
                hrvAvailable = false
            )
        )

        assertNotNull(estimate.score)
        assertEquals(99_000L, estimate.evidenceAtMs)
        assertTrue(estimate.drivers.contains("hr_above_baseline_62bpm"))
        assertTrue(estimate.drivers.contains("hrv_unavailable"))
        assertTrue(!estimate.drivers.contains("hr_unavailable"))
    }

    @Test
    fun stressEstimateUsesPassiveHeartRateAvailabilityWhenItIsMoreSpecific() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = null,
                heartRateAtMs = 0L,
                heartRateAvailable = false,
                passiveHeartRateAvailable = false,
                heartRateBaselineBpm = null,
                heartRateAvailabilityAtMs = 99_000L,
                heartRateAvailabilitySource = "health_services_measure",
                heartRateAvailabilityReason = "sample accepted",
                passiveHeartRateAvailabilityAtMs = 99_500L,
                passiveHeartRateAvailabilitySource = "health_services_passive",
                passiveHeartRateAvailabilityReason = "UNAVAILABLE_DEVICE_OFF_BODY",
                hrvRmssdMs = null,
                hrvAtMs = 0L,
                hrvBaselineRmssdMs = null,
                hrvSource = "sensor_type_heart_beat",
                hrvAvailable = false
            )
        )

        assertNull(estimate.score)
        assertEquals(99_500L, estimate.evidenceAtMs)
        assertTrue(estimate.drivers.contains("hr_unavailable_reason_unavailable_device_off_body"))
        assertTrue(estimate.drivers.contains("hr_availability_source_health_services_passive"))
        assertTrue(!estimate.drivers.contains("hr_unavailable_reason_sample_accepted"))
    }

    @Test
    fun stressEstimateDoesNotCarryExpiredHeartRateAvailabilityReason() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 800_000L,
                heartRateBpm = null,
                heartRateAtMs = 0L,
                heartRateAvailable = false,
                heartRateBaselineBpm = null,
                heartRateAvailabilityAtMs = 99_000L,
                heartRateAvailabilitySource = "permission",
                heartRateAvailabilityReason = "READ_HEART_RATE missing",
                hrvRmssdMs = null,
                hrvAtMs = 0L,
                hrvBaselineRmssdMs = null,
                hrvSource = "sensor_type_heart_beat",
                hrvAvailable = false
            )
        )

        assertNull(estimate.score)
        assertEquals(0L, estimate.evidenceAtMs)
        assertTrue(estimate.drivers.contains("hr_unavailable"))
        assertTrue(!estimate.drivers.contains("hr_unavailable_reason_read_heart_rate_missing"))
        assertTrue(!estimate.drivers.contains("hr_availability_source_permission"))
    }

    @Test
    fun stressEstimateDoesNotCarryStaleHrvAvailabilityReason() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 98_000L + HealthSignalFreshness.HRV_AVAILABILITY_MS + 1L,
                heartRateBpm = null,
                heartRateAtMs = 0L,
                heartRateAvailable = false,
                heartRateBaselineBpm = null,
                hrvRmssdMs = null,
                hrvAtMs = 0L,
                hrvBaselineRmssdMs = null,
                hrvSource = "sensor_type_heart_beat",
                hrvAvailable = false,
                hrvAvailabilityAtMs = 98_000L,
                hrvAvailabilitySource = "sensor_type_heart_beat",
                hrvAvailabilityReason = "waiting for beat events"
            )
        )

        assertNull(estimate.score)
        assertEquals(0L, estimate.evidenceAtMs)
        assertTrue(estimate.drivers.contains("hrv_unavailable"))
        assertTrue(!estimate.drivers.contains("hrv_unavailable_reason_waiting_for_beat_events"))
        assertTrue(!estimate.drivers.contains("hrv_availability_source_sensor_type_heart_beat"))
    }

    @Test
    fun stressEstimateDoesNotTreatObservedRawBeatsAsMissingHrvReason() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = 88.0,
                heartRateAtMs = 99_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 70.0,
                heartRateBaselineSamples = 8,
                hrvRmssdMs = null,
                hrvAtMs = 0L,
                hrvBaselineRmssdMs = null,
                hrvSource = "sensor_type_heart_beat",
                hrvAvailable = true,
                hrvAvailabilityAtMs = 98_000L,
                hrvAvailabilitySource = "sensor_type_heart_beat",
                hrvAvailabilityReason = "beat events observed"
            )
        )

        assertTrue(estimate.drivers.contains("hrv_waiting_or_stale"))
        assertTrue(!estimate.drivers.contains("hrv_waiting_reason_beat_events_observed"))
        assertTrue(!estimate.drivers.contains("hrv_availability_source_sensor_type_heart_beat"))
    }

    @Test
    fun stressEstimateDoesNotTreatAcceptedHrvSampleMarkerAsMissingHrvReason() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = null,
                heartRateAtMs = 0L,
                heartRateAvailable = false,
                heartRateBaselineBpm = null,
                hrvRmssdMs = null,
                hrvAtMs = 0L,
                hrvBaselineRmssdMs = null,
                hrvSource = "sensor_type_heart_beat",
                hrvAvailable = true,
                hrvAvailabilityAtMs = 99_000L,
                hrvAvailabilitySource = "sensor_type_heart_beat",
                hrvAvailabilityReason = "sample accepted"
            )
        )

        assertNull(estimate.score)
        assertEquals(0L, estimate.evidenceAtMs)
        assertTrue(estimate.drivers.contains("hrv_waiting_or_stale"))
        assertTrue(!estimate.drivers.contains("hrv_waiting_reason_sample_accepted"))
        assertTrue(!estimate.drivers.contains("hrv_availability_source_sensor_type_heart_beat"))
    }

    @Test
    fun stressEstimateWithOnlyFreshHrHasLimitedConfidence() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = 92.0,
                heartRateAtMs = 99_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 70.0,
                heartRateBaselineSamples = 8,
                hrvRmssdMs = null,
                hrvAtMs = 0L,
                hrvBaselineRmssdMs = null,
                hrvSource = "sensor_type_heart_beat",
                hrvAvailable = false
            )
        )

        assertNotNull(estimate.score)
        assertTrue(estimate.confidence <= 0.45)
        assertTrue(estimate.drivers.contains("hrv_unavailable"))
        assertTrue(!estimate.drivers.contains("hr_only_mature_sustained_signal"))
    }

    @Test
    fun stressEstimateIgnoresFreshHeartRateWhenAvailabilityIsFalse() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateAvailable = false,
                heartRateBpm = 132.0,
                heartRateAtMs = 99_000L,
                heartRateBaselineBpm = 70.0,
                heartRateBaselineSamples = 8,
                hrvRmssdMs = null,
                hrvAtMs = 0L,
                hrvBaselineRmssdMs = null,
                hrvSource = "sensor_type_heart_beat",
                hrvAvailable = false
            )
        )

        assertEquals(null, estimate.score)
        assertEquals(0.0, estimate.confidence, 0.001)
        assertTrue(estimate.drivers.contains("hr_unavailable"))
        assertTrue(!estimate.drivers.any { it.startsWith("hr_above_baseline") })
    }

    @Test
    fun stressEstimateRequiresExplicitHeartRateAvailability() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = 132.0,
                heartRateAtMs = 99_000L,
                heartRateBaselineBpm = 70.0,
                heartRateBaselineSamples = 8,
                hrvRmssdMs = null,
                hrvAtMs = 0L,
                hrvBaselineRmssdMs = null,
                hrvSource = "sensor_type_heart_beat",
                hrvAvailable = false
            )
        )

        assertEquals(null, estimate.score)
        assertEquals(0.0, estimate.confidence, 0.001)
        assertTrue(estimate.drivers.contains("hr_unavailable"))
        assertTrue(!estimate.drivers.any { it.startsWith("hr_above_baseline") })
    }

    @Test
    fun immatureBaselinesReduceStressConfidenceAndExplainWarmup() {
        val immature = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = 98.0,
                heartRateAtMs = 99_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 68.0,
                heartRateBaselineSamples = 1,
                hrvRmssdMs = 18.0,
                hrvAtMs = 98_000L,
                hrvBaselineRmssdMs = 54.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 1,
                hrvQuality = 0.9,
                hrvAvailable = true
            )
        )
        val mature = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = 98.0,
                heartRateAtMs = 99_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 68.0,
                heartRateBaselineSamples = 8,
                hrvRmssdMs = 18.0,
                hrvAtMs = 98_000L,
                hrvBaselineRmssdMs = 54.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 8,
                hrvQuality = 0.9,
                hrvAvailable = true
            )
        )

        assertTrue(immature.confidence < mature.confidence)
        assertTrue(immature.confidence < 0.75)
        assertTrue(mature.confidence >= 0.75)
        assertTrue(immature.drivers.contains("hr_baseline_warming_1_of_8"))
        assertTrue(immature.drivers.contains("hrv_baseline_warming_1_of_8"))
    }

    @Test
    fun stressEstimateUsesRollingHeartRateAndTrendDrivers() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 300_000L,
                heartRateBpm = 89.0,
                heartRateAtMs = 299_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 70.0,
                heartRateBaselineSamples = 8,
                heartRateAvg1mBpm = 94.0,
                heartRateAvg5mBpm = 88.0,
                heartRateTrendBpmPerMin = 5.2,
                heartRateSamples1m = 3,
                heartRateSamples5m = 5,
                hrvRmssdMs = null,
                hrvAtMs = 0L,
                hrvBaselineRmssdMs = null,
                hrvSource = "sensor_type_heart_beat",
                hrvAvailable = false
            )
        )

        assertTrue(estimate.score!! >= 70)
        assertTrue(estimate.confidence >= StressDisplayPolicy.MIN_DISPLAY_CONFIDENCE)
        assertEquals("high", estimate.level)
        assertTrue(estimate.drivers.contains("hr_1m_avg_94bpm"))
        assertTrue(estimate.drivers.contains("hr_5m_avg_88bpm"))
        assertTrue(estimate.drivers.contains("hr_trend_up_5bpm_per_min"))
        assertTrue(estimate.drivers.contains("hr_only_mature_sustained_signal"))
        assertTrue(estimate.drivers.contains("hrv_unavailable"))
    }

    @Test
    fun stressEstimateIgnoresRollingHeartRateFieldsWithoutSampleCounts() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 300_000L,
                heartRateBpm = 82.0,
                heartRateAtMs = 299_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 70.0,
                heartRateBaselineSamples = 8,
                heartRateAvg1mBpm = 140.0,
                heartRateAvg5mBpm = 140.0,
                heartRateTrendBpmPerMin = 40.0,
                heartRateSamples1m = 0,
                heartRateSamples5m = 0,
                hrvRmssdMs = null,
                hrvAtMs = 0L,
                hrvBaselineRmssdMs = null,
                hrvSource = "sensor_type_heart_beat",
                hrvAvailable = false
            )
        )

        assertNotNull(estimate.score)
        assertTrue(estimate.score!! < 55)
        assertTrue(!estimate.drivers.contains("hr_1m_avg_140bpm"))
        assertTrue(!estimate.drivers.contains("hr_5m_avg_140bpm"))
        assertTrue(!estimate.drivers.contains("hr_trend_up_40bpm_per_min"))
        assertTrue(!estimate.drivers.contains("hr_only_mature_sustained_signal"))
    }

    @Test
    fun stressEstimateHrOnlyFallbackRequiresMatureBaselineAndRollingSamples() {
        val immatureBaseline = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 300_000L,
                heartRateBpm = 104.0,
                heartRateAtMs = 299_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 70.0,
                heartRateBaselineSamples = 3,
                heartRateAvg1mBpm = 101.0,
                heartRateAvg5mBpm = 98.0,
                heartRateSamples1m = 3,
                heartRateSamples5m = 5,
                hrvRmssdMs = null,
                hrvAtMs = 0L,
                hrvBaselineRmssdMs = null,
                hrvSource = "sensor_type_heart_beat",
                hrvAvailable = false
            )
        )
        val noRollingHr = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 300_000L,
                heartRateBpm = 104.0,
                heartRateAtMs = 299_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 70.0,
                heartRateBaselineSamples = 8,
                heartRateAvg1mBpm = 101.0,
                heartRateAvg5mBpm = 98.0,
                heartRateSamples1m = 2,
                heartRateSamples5m = 2,
                hrvRmssdMs = null,
                hrvAtMs = 0L,
                hrvBaselineRmssdMs = null,
                hrvSource = "sensor_type_heart_beat",
                hrvAvailable = false
            )
        )
        val movementContext = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 300_000L,
                heartRateBpm = 104.0,
                heartRateAtMs = 299_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 70.0,
                heartRateBaselineSamples = 8,
                heartRateAvg1mBpm = 101.0,
                heartRateAvg5mBpm = 98.0,
                heartRateSamples1m = 3,
                heartRateSamples5m = 5,
                hrvRmssdMs = null,
                hrvAtMs = 0L,
                hrvBaselineRmssdMs = null,
                hrvSource = "sensor_type_heart_beat",
                hrvAvailable = false,
                movementActive = true,
                movementAtMs = 299_000L,
                stepsPerMin = 42.0,
                stepsPerMinAtMs = 299_000L
            )
        )

        assertTrue(immatureBaseline.confidence < StressDisplayPolicy.MIN_DISPLAY_CONFIDENCE)
        assertTrue(noRollingHr.confidence < StressDisplayPolicy.MIN_DISPLAY_CONFIDENCE)
        assertNotNull(movementContext.score)
        assertTrue(movementContext.confidence < StressDisplayPolicy.MIN_DISPLAY_CONFIDENCE)
        assertTrue(!immatureBaseline.drivers.contains("hr_only_mature_sustained_signal"))
        assertTrue(!noRollingHr.drivers.contains("hr_only_mature_sustained_signal"))
        assertTrue(!movementContext.drivers.contains("hr_only_mature_sustained_signal"))
    }

    @Test
    fun stressEstimateTreatsCalorieRateAsMovementContext() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 300_000L,
                heartRateBpm = 108.0,
                heartRateAtMs = 299_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 70.0,
                heartRateBaselineSamples = 8,
                heartRateAvg1mBpm = 104.0,
                heartRateAvg5mBpm = 101.0,
                heartRateSamples1m = 3,
                heartRateSamples5m = 5,
                hrvRmssdMs = null,
                hrvAtMs = 0L,
                hrvBaselineRmssdMs = null,
                hrvSource = "sensor_type_heart_beat",
                hrvAvailable = false,
                caloriesPerMin = 6.0,
                caloriesPerMinAtMs = 299_000L
            )
        )

        assertNotNull(estimate.score)
        assertTrue(estimate.confidence < StressDisplayPolicy.MIN_DISPLAY_CONFIDENCE)
        assertTrue(estimate.drivers.contains("movement_context"))
        assertTrue(estimate.drivers.contains("calories_per_min_6"))
        assertTrue(!estimate.drivers.contains("hr_only_mature_sustained_signal"))
    }

    @Test
    fun stressEstimateKeepsMovementRateSuppressionAcrossBatteryCadence() {
        val nowMs = 1_000_000L
        val movementSampleAtMs = nowMs - HealthSignalFreshness.MOVEMENT_CONTEXT_MS - 60_000L
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = nowMs,
                heartRateBpm = 108.0,
                heartRateAtMs = nowMs - 1_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 70.0,
                heartRateBaselineSamples = 8,
                heartRateAvg1mBpm = 104.0,
                heartRateAvg5mBpm = 101.0,
                heartRateSamples1m = 3,
                heartRateSamples5m = 5,
                hrvRmssdMs = 18.0,
                hrvAtMs = nowMs - 2_000L,
                hrvBaselineRmssdMs = 54.0,
                hrvSource = "sensor_type_heart_beat",
                hrvAvailable = true,
                hrvQuality = 0.9,
                caloriesPerMin = 6.0,
                caloriesPerMinAtMs = movementSampleAtMs
            )
        )

        assertNotNull(estimate.score)
        assertTrue(estimate.label.contains("stress", ignoreCase = true))
        assertTrue(estimate.drivers.contains("movement_context"))
        assertTrue(estimate.drivers.contains("calories_per_min_6"))
        assertTrue(estimate.drivers.any { it.startsWith("hr_above_baseline") })
        assertTrue(estimate.drivers.any { it.startsWith("hrv_below_baseline") })
    }

    @Test
    fun stressEstimateHrOnlyFallbackRejectsTransientHeartRateSpike() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 300_000L,
                heartRateBpm = 118.0,
                heartRateAtMs = 299_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 70.0,
                heartRateBaselineSamples = 8,
                heartRateAvg1mBpm = 76.0,
                heartRateAvg5mBpm = 72.0,
                heartRateSamples1m = 3,
                heartRateSamples5m = 5,
                hrvRmssdMs = null,
                hrvAtMs = 0L,
                hrvBaselineRmssdMs = null,
                hrvSource = "sensor_type_heart_beat",
                hrvAvailable = false
            )
        )

        assertNotNull(estimate.score)
        assertTrue(estimate.score!! >= 90)
        assertTrue(estimate.confidence < StressDisplayPolicy.MIN_DISPLAY_CONFIDENCE)
        assertTrue(!estimate.hrOnlyFallback)
        assertTrue(!estimate.drivers.contains("hr_only_mature_sustained_signal"))
        assertTrue(estimate.drivers.contains("hr_only_not_sustained"))
    }

    @Test
    fun stressEstimateHrOnlyFallbackRejectsSparseShortWindow() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 300_000L,
                heartRateBpm = 104.0,
                heartRateAtMs = 299_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 70.0,
                heartRateBaselineSamples = 8,
                heartRateAvg1mBpm = 101.0,
                heartRateAvg5mBpm = 98.0,
                heartRateSamples1m = 1,
                heartRateSamples5m = 5,
                hrvRmssdMs = null,
                hrvAtMs = 0L,
                hrvBaselineRmssdMs = null,
                hrvSource = "sensor_type_heart_beat",
                hrvAvailable = false
            )
        )

        assertNotNull(estimate.score)
        assertTrue(estimate.confidence < StressDisplayPolicy.MIN_DISPLAY_CONFIDENCE)
        assertTrue(!estimate.hrOnlyFallback)
        assertTrue(!estimate.drivers.contains("hr_only_mature_sustained_signal"))
        assertTrue(!estimate.drivers.contains("hr_only_not_sustained"))
        assertTrue(estimate.drivers.contains("hr_only_sparse_short_window"))
    }

    @Test
    fun stressEstimateHrOnlyFallbackWorksWhenHrvSensorIsStale() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 900_000L,
                heartRateBpm = 104.0,
                heartRateAtMs = 899_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 70.0,
                heartRateBaselineSamples = 8,
                heartRateAvg1mBpm = 101.0,
                heartRateAvg5mBpm = 98.0,
                heartRateSamples1m = 3,
                heartRateSamples5m = 5,
                hrvRmssdMs = 45.0,
                hrvAtMs = 100_000L,
                hrvBaselineRmssdMs = 55.0,
                hrvSource = "sensor_type_heart_beat",
                hrvAvailable = true
            )
        )

        assertTrue(estimate.confidence >= StressDisplayPolicy.MIN_DISPLAY_CONFIDENCE)
        assertTrue(estimate.drivers.contains("hr_only_mature_sustained_signal"))
        assertTrue(estimate.drivers.contains("hrv_lookback_45ms"))
        assertTrue(estimate.drivers.contains("hrv_missing_quality"))
    }

    @Test
    fun stressEstimateHrvOnlyFallbackWorksForMatureHighQualitySustainedDrop() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 300_000L,
                heartRateBpm = null,
                heartRateAtMs = 0L,
                heartRateAvailable = false,
                heartRateBaselineBpm = null,
                hrvRmssdMs = 18.0,
                hrvAtMs = 299_000L,
                hrvAvailable = true,
                hrvQuality = 0.92,
                hrvBaselineRmssdMs = 54.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 8,
                hrvAvg1mMs = 20.0,
                hrvAvg5mMs = 24.0,
                hrvTrendMsPerMin = -4.0,
                hrvSamples1m = 2,
                hrvSamples5m = 4,
                hrvSdnnMs = 24.0,
                hrvPnn50Pct = 4.0
            )
        )

        assertNotNull(estimate.score)
        assertTrue(estimate.score!! >= 75)
        assertTrue(estimate.confidence >= StressDisplayPolicy.MIN_DISPLAY_CONFIDENCE)
        assertEquals("high", estimate.level)
        assertTrue(estimate.hrvOnlyFallback)
        assertTrue(!estimate.hrOnlyFallback)
        assertEquals(StressInsightSummary.DRIVER_HRV, estimate.primaryDriver)
        assertEquals(299_000L, estimate.evidenceAtMs)
        assertTrue(estimate.drivers.contains("hrv_only_mature_sustained_signal"))
        assertTrue(estimate.drivers.contains("hrv_below_baseline_67pct"))
        assertTrue(estimate.drivers.contains("hrv_1m_avg_20ms"))
        assertTrue(estimate.drivers.contains("hrv_5m_avg_24ms"))
        assertTrue(estimate.drivers.contains("hrv_trend_down_4ms_per_min"))
        assertTrue(estimate.drivers.contains("hr_unavailable"))
    }

    @Test
    fun stressEstimateHrvOnlyFallbackDisplaysAtMinimumHighQualityBoundary() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 300_000L,
                heartRateBpm = null,
                heartRateAtMs = 0L,
                heartRateAvailable = false,
                heartRateBaselineBpm = null,
                hrvRmssdMs = 18.0,
                hrvAtMs = 299_000L,
                hrvAvailable = true,
                hrvQuality = 0.85,
                hrvBaselineRmssdMs = 54.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 8,
                hrvAvg1mMs = 20.0,
                hrvAvg5mMs = 24.0,
                hrvSamples1m = 2,
                hrvSamples5m = 4
            )
        )

        assertTrue(estimate.hrvOnlyFallback)
        assertTrue(estimate.confidence >= StressDisplayPolicy.MIN_DISPLAY_CONFIDENCE)
        assertTrue(estimate.drivers.contains("hrv_only_mature_sustained_signal"))
    }

    @Test
    fun stressEstimateHrvOnlyFallbackRejectsTransientRmssdDrop() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 300_000L,
                heartRateBpm = null,
                heartRateAtMs = 0L,
                heartRateAvailable = false,
                heartRateBaselineBpm = null,
                hrvRmssdMs = 18.0,
                hrvAtMs = 299_000L,
                hrvAvailable = true,
                hrvQuality = 0.92,
                hrvBaselineRmssdMs = 54.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 8,
                hrvAvg1mMs = 48.0,
                hrvAvg5mMs = 52.0,
                hrvTrendMsPerMin = -1.0,
                hrvSamples1m = 2,
                hrvSamples5m = 4,
                hrvSdnnMs = 24.0,
                hrvPnn50Pct = 4.0
            )
        )

        assertNotNull(estimate.score)
        assertTrue(estimate.score!! >= 75)
        assertTrue(estimate.confidence < StressDisplayPolicy.MIN_DISPLAY_CONFIDENCE)
        assertTrue(!estimate.hrvOnlyFallback)
        assertTrue(estimate.drivers.contains("hrv_only_not_sustained"))
        assertTrue(!estimate.drivers.contains("hrv_only_mature_sustained_signal"))
    }

    @Test
    fun stressEstimateHrvOnlyFallbackRejectsSparseShortWindow() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 300_000L,
                heartRateBpm = null,
                heartRateAtMs = 0L,
                heartRateAvailable = false,
                heartRateBaselineBpm = null,
                hrvRmssdMs = 18.0,
                hrvAtMs = 299_000L,
                hrvAvailable = true,
                hrvQuality = 0.92,
                hrvBaselineRmssdMs = 54.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 8,
                hrvAvg1mMs = 20.0,
                hrvAvg5mMs = 24.0,
                hrvSamples1m = 1,
                hrvSamples5m = 4
            )
        )

        assertNotNull(estimate.score)
        assertTrue(estimate.confidence < StressDisplayPolicy.MIN_DISPLAY_CONFIDENCE)
        assertTrue(!estimate.hrvOnlyFallback)
        assertTrue(!estimate.drivers.contains("hrv_only_mature_sustained_signal"))
        assertTrue(!estimate.drivers.contains("hrv_only_not_sustained"))
        assertTrue(estimate.drivers.contains("hrv_only_sparse_short_window"))
    }

    @Test
    fun stressEstimateHrvOnlyFallbackRequiresMatureBaselineRollingAndQuality() {
        val immatureBaseline = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 300_000L,
                heartRateBpm = null,
                heartRateAtMs = 0L,
                heartRateBaselineBpm = null,
                hrvRmssdMs = 18.0,
                hrvAtMs = 299_000L,
                hrvAvailable = true,
                hrvQuality = 0.92,
                hrvBaselineRmssdMs = 54.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 3,
                hrvAvg1mMs = 20.0,
                hrvAvg5mMs = 24.0,
                hrvSamples1m = 2,
                hrvSamples5m = 4
            )
        )
        val noRollingHrv = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 300_000L,
                heartRateBpm = null,
                heartRateAtMs = 0L,
                heartRateBaselineBpm = null,
                hrvRmssdMs = 18.0,
                hrvAtMs = 299_000L,
                hrvAvailable = true,
                hrvQuality = 0.92,
                hrvBaselineRmssdMs = 54.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 8,
                hrvAvg1mMs = 20.0,
                hrvAvg5mMs = 24.0,
                hrvSamples1m = 2,
                hrvSamples5m = 2
            )
        )
        val lowerQuality = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 300_000L,
                heartRateBpm = null,
                heartRateAtMs = 0L,
                heartRateBaselineBpm = null,
                hrvRmssdMs = 18.0,
                hrvAtMs = 299_000L,
                hrvAvailable = true,
                hrvQuality = 0.84,
                hrvBaselineRmssdMs = 54.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 8,
                hrvAvg1mMs = 20.0,
                hrvAvg5mMs = 24.0,
                hrvSamples1m = 2,
                hrvSamples5m = 4
            )
        )
        val movementContext = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 300_000L,
                heartRateBpm = null,
                heartRateAtMs = 0L,
                heartRateBaselineBpm = null,
                hrvRmssdMs = 18.0,
                hrvAtMs = 299_000L,
                hrvAvailable = true,
                hrvQuality = 0.92,
                hrvBaselineRmssdMs = 54.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 8,
                hrvAvg1mMs = 20.0,
                hrvAvg5mMs = 24.0,
                hrvSamples1m = 2,
                hrvSamples5m = 4,
                movementActive = true,
                movementAtMs = 299_000L,
                stepsPerMin = 42.0,
                stepsPerMinAtMs = 299_000L
            )
        )

        assertTrue(immatureBaseline.confidence < StressDisplayPolicy.MIN_DISPLAY_CONFIDENCE)
        assertTrue(noRollingHrv.confidence < StressDisplayPolicy.MIN_DISPLAY_CONFIDENCE)
        assertTrue(lowerQuality.confidence < StressDisplayPolicy.MIN_DISPLAY_CONFIDENCE)
        assertNotNull(movementContext.score)
        assertTrue(movementContext.confidence < StressDisplayPolicy.MIN_DISPLAY_CONFIDENCE)
        assertTrue(!immatureBaseline.drivers.contains("hrv_only_mature_sustained_signal"))
        assertTrue(!noRollingHrv.drivers.contains("hrv_only_mature_sustained_signal"))
        assertTrue(!lowerQuality.drivers.contains("hrv_only_mature_sustained_signal"))
        assertTrue(!movementContext.drivers.contains("hrv_only_mature_sustained_signal"))
    }

    @Test
    fun stressEstimateIgnoresRollingHrvFieldsWithoutSampleCounts() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 300_000L,
                heartRateBpm = null,
                heartRateAtMs = 0L,
                heartRateAvailable = false,
                heartRateBaselineBpm = null,
                hrvRmssdMs = 44.0,
                hrvAtMs = 299_000L,
                hrvAvailable = true,
                hrvQuality = 0.92,
                hrvBaselineRmssdMs = 54.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 8,
                hrvAvg1mMs = 10.0,
                hrvAvg5mMs = 10.0,
                hrvTrendMsPerMin = -120.0,
                hrvSamples1m = 0,
                hrvSamples5m = 0
            )
        )

        assertNotNull(estimate.score)
        assertTrue(estimate.score!! < 55)
        assertTrue(!estimate.hrvOnlyFallback)
        assertTrue(!estimate.drivers.contains("hrv_1m_avg_10ms"))
        assertTrue(!estimate.drivers.contains("hrv_5m_avg_10ms"))
        assertTrue(!estimate.drivers.contains("hrv_trend_down_120ms_per_min"))
        assertTrue(!estimate.drivers.contains("hrv_only_mature_sustained_signal"))
    }

    @Test
    fun stressEstimateTimestampsScoredSensorEvidenceNotCalculationTime() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 300_000L,
                heartRateBpm = 104.0,
                heartRateAtMs = 181_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 70.0,
                heartRateBaselineSamples = 8,
                heartRateAvg1mBpm = 101.0,
                heartRateAvg5mBpm = 98.0,
                heartRateSamples1m = 3,
                heartRateSamples5m = 5,
                hrvRmssdMs = null,
                hrvAtMs = 0L,
                hrvBaselineRmssdMs = null,
                hrvSource = "sensor_type_heart_beat",
                hrvAvailable = false
            )
        )

        assertNotNull(estimate.score)
        assertEquals(181_000L, estimate.evidenceAtMs)
    }

    @Test
    fun stressEstimateDoesNotRefreshScoreTimestampFromRejectedHrvEvidence() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 300_000L,
                heartRateBpm = 104.0,
                heartRateAtMs = 181_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 70.0,
                heartRateBaselineSamples = 8,
                heartRateAvg1mBpm = 101.0,
                heartRateAvg5mBpm = 98.0,
                heartRateSamples1m = 3,
                heartRateSamples5m = 5,
                hrvRmssdMs = 14.0,
                hrvAtMs = 299_000L,
                hrvBaselineRmssdMs = 60.0,
                hrvSource = "sensor_type_heart_beat",
                hrvBaselineSamples = 8,
                hrvQuality = 0.05,
                hrvAvailable = true
            )
        )

        assertNotNull(estimate.score)
        assertTrue(estimate.drivers.contains("hrv_quality_rejected"))
        assertEquals(181_000L, estimate.evidenceAtMs)
    }

    @Test
    fun stressEstimateKeepsLatestScoreDuringFreshExerciseContext() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = 136.0,
                heartRateAtMs = 99_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 70.0,
                hrvRmssdMs = null,
                hrvAtMs = 0L,
                hrvBaselineRmssdMs = null,
                hrvSource = "sensor_type_heart_beat",
                hrvAvailable = false,
                activityState = "USER_ACTIVITY_EXERCISE",
                exerciseType = "RUNNING",
                activityAtMs = 98_000L
            )
        )

        assertNotNull(estimate.score)
        assertTrue(estimate.confidence < StressDisplayPolicy.MIN_DISPLAY_CONFIDENCE)
        assertTrue(estimate.label.contains("stress", ignoreCase = true))
        assertTrue(estimate.drivers.contains("exercise_context_running"))
        assertTrue(estimate.drivers.any { it.startsWith("hr_above_baseline") })
    }

    @Test
    fun stressEstimateTreatsFreshBikingActivityStateAsExerciseContext() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = 136.0,
                heartRateAtMs = 99_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 70.0,
                hrvRmssdMs = null,
                hrvAtMs = 0L,
                hrvBaselineRmssdMs = null,
                hrvSource = "sensor_type_heart_beat",
                hrvAvailable = false,
                activityState = "USER_ACTIVITY_BIKING",
                activityAtMs = 98_000L
            )
        )

        assertNotNull(estimate.score)
        assertTrue(estimate.label.contains("stress", ignoreCase = true))
        assertTrue(estimate.drivers.contains("exercise_context_biking"))
        assertFalse(estimate.drivers.contains("movement_context"))
    }

    @Test
    fun stressEstimateKeepsBikingSuppressionThroughLongRideWindow() {
        val nowMs = 10_000_000L
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = nowMs,
                heartRateBpm = 132.0,
                heartRateAtMs = nowMs - 1_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 70.0,
                hrvRmssdMs = 18.0,
                hrvAtMs = nowMs - 1_000L,
                hrvBaselineRmssdMs = 55.0,
                hrvSource = SAMSUNG_HEALTH_SENSOR_HRV_SOURCE,
                hrvAvailable = true,
                hrvQuality = 0.94,
                activityState = "USER_ACTIVITY_BIKING",
                activityAtMs = nowMs - HealthSignalFreshness.EXERCISE_CONTEXT_MS - 60_000L
            )
        )

        assertNotNull(estimate.score)
        assertTrue(estimate.label.contains("stress", ignoreCase = true))
        assertTrue(estimate.drivers.contains("exercise_context_biking"))
    }

    @Test
    fun stressEstimateKeepsLatestScoreDuringFreshMovementContext() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = 118.0,
                heartRateAtMs = 99_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 70.0,
                hrvRmssdMs = null,
                hrvAtMs = 0L,
                hrvBaselineRmssdMs = null,
                hrvSource = "sensor_type_heart_beat",
                hrvAvailable = false,
                movementActive = true,
                movementAtMs = 98_000L,
                stepsPerMin = 42.0,
                stepsPerMinAtMs = 98_000L
            )
        )

        assertNotNull(estimate.score)
        assertTrue(estimate.confidence < StressDisplayPolicy.MIN_DISPLAY_CONFIDENCE)
        assertTrue(estimate.label.contains("stress", ignoreCase = true))
        assertTrue(estimate.drivers.contains("movement_context"))
        assertTrue(estimate.drivers.contains("steps_per_min_42"))
        assertTrue(estimate.drivers.any { it.startsWith("hr_above_baseline") })
    }

    @Test
    fun stressEstimateDoesNotTreatSummaryMovementAloneAsMentalStressBlocker() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = 118.0,
                heartRateAtMs = 99_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 70.0,
                hrvRmssdMs = 18.0,
                hrvAtMs = 98_500L,
                hrvBaselineRmssdMs = 54.0,
                hrvSource = "sensor_type_heart_beat",
                hrvQuality = 0.9,
                hrvAvailable = true,
                movementActive = true,
                movementAtMs = 98_000L
            )
        )

        assertTrue(estimate.score != null)
        assertEquals("high", estimate.level)
        assertEquals(99_000L, estimate.evidenceAtMs)
        assertTrue(!estimate.drivers.contains("movement_context"))
        assertTrue(!estimate.drivers.contains("movement_summary_active"))
    }

    @Test
    fun stressEstimateDoesNotTrustSummaryMovementOverStaleDetailFields() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 600_000L,
                heartRateBpm = 104.0,
                heartRateAtMs = 599_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 70.0,
                hrvRmssdMs = 18.0,
                hrvAtMs = 598_000L,
                hrvBaselineRmssdMs = 54.0,
                hrvSource = "sensor_type_heart_beat",
                hrvQuality = 0.9,
                hrvAvailable = true,
                movementActive = true,
                movementAtMs = 599_000L,
                stepsPerMin = 42.0,
                stepsPerMinAtMs = 600_000L - HealthSignalFreshness.MOVEMENT_RATE_CONTEXT_MS - 1_000L
            )
        )

        assertTrue(estimate.score != null)
        assertTrue(!estimate.drivers.contains("movement_context"))
        assertTrue(!estimate.drivers.contains("movement_summary_active"))
    }

    @Test
    fun staleMovementContextDoesNotSuppressStressEstimate() {
        val nowMs = 2_000_000L
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = nowMs,
                heartRateBpm = 104.0,
                heartRateAtMs = nowMs - 1_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 70.0,
                hrvRmssdMs = 18.0,
                hrvAtMs = nowMs - 2_000L,
                hrvBaselineRmssdMs = 54.0,
                hrvSource = "sensor_type_heart_beat",
                hrvQuality = 0.9,
                hrvAvailable = true,
                movementActive = true,
                movementAtMs = nowMs - HealthSignalFreshness.MOVEMENT_CONTEXT_MS - 1_000L,
                stepsPerMin = 42.0,
                stepsPerMinAtMs = nowMs - HealthSignalFreshness.MOVEMENT_RATE_CONTEXT_MS - 1_000L,
                activityState = "USER_ACTIVITY_ACTIVE",
                activityAtMs = nowMs - HealthSignalFreshness.MOVEMENT_CONTEXT_MS - 1_000L
            )
        )

        assertTrue(estimate.score != null)
        assertEquals("high", estimate.level)
        assertTrue(!estimate.drivers.contains("movement_context"))
    }

    @Test
    fun staleExerciseContextDoesNotSuppressStressEstimate() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 2_000_000L,
                heartRateBpm = 104.0,
                heartRateAtMs = 1_999_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 70.0,
                hrvRmssdMs = 18.0,
                hrvAtMs = 1_998_000L,
                hrvBaselineRmssdMs = 54.0,
                hrvSource = "sensor_type_heart_beat",
                hrvQuality = 0.9,
                hrvAvailable = true,
                activityState = "USER_ACTIVITY_EXERCISE",
                exerciseType = "RUNNING",
                activityAtMs = 2_000_000L - HealthSignalFreshness.EXERCISE_CONTEXT_MS - 1_000L
            )
        )

        assertTrue(estimate.score != null)
        assertEquals("high", estimate.level)
        assertTrue(!estimate.drivers.contains("exercise_context_running"))
    }

    @Test
    fun stressEstimateUnknownWhenSignalsAreStale() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 5_000_000L,
                heartRateBpm = 88.0,
                heartRateAtMs = 100_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 70.0,
                hrvRmssdMs = 20.0,
                hrvAtMs = 100_000L,
                hrvBaselineRmssdMs = 50.0,
                hrvSource = "sensor_type_heart_beat",
                hrvAvailable = true
            )
        )

        assertNull(estimate.score)
        assertEquals("unknown", estimate.level)
        assertEquals("STR --", estimate.shortText)
    }

    @Test
    fun stressEstimateUnknownWhenSignalsHaveNoTimestamp() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = 120.0,
                heartRateAtMs = 0L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 70.0,
                hrvRmssdMs = 12.0,
                hrvAtMs = 0L,
                hrvBaselineRmssdMs = 50.0,
                hrvSource = "sensor_type_heart_beat",
                hrvAvailable = true
            )
        )

        assertNull(estimate.score)
        assertEquals("unknown", estimate.level)
    }

    @Test
    fun stressEstimateUnknownWhenSignalsAreFromFuture() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = 120.0,
                heartRateAtMs = 120_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 70.0,
                hrvRmssdMs = 12.0,
                hrvAtMs = 120_000L,
                hrvBaselineRmssdMs = 50.0,
                hrvSource = "sensor_type_heart_beat",
                hrvAvailable = true
            )
        )

        assertNull(estimate.score)
        assertEquals("unknown", estimate.level)
    }

    @Test
    fun stressEstimateIgnoresFreshImplausibleHeartRateValue() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = 500.0,
                heartRateAtMs = 99_000L,
                heartRateAvailable = true,
                heartRateBaselineBpm = 70.0,
                heartRateAvg1mBpm = 500.0,
                heartRateAvg5mBpm = 500.0,
                heartRateSamples5m = 8,
                hrvRmssdMs = null,
                hrvAtMs = 0L,
                hrvBaselineRmssdMs = null,
                hrvSource = "sensor_type_heart_beat",
                hrvAvailable = false
            )
        )

        assertNull(estimate.score)
        assertEquals("unknown", estimate.level)
        assertEquals(99_000L, estimate.evidenceAtMs)
        assertTrue(estimate.drivers.contains("hr_invalid_value"))
        assertTrue(!estimate.drivers.any { it.startsWith("hr_recent_500") })
        assertTrue(!estimate.drivers.any { it.startsWith("hr_1m_avg_500") })
    }

    @Test
    fun stressEstimateIgnoresFreshImplausibleHrvValue() {
        val estimate = HealthMetricsMath.stressEstimate(
            StressInput(
                nowMs = 100_000L,
                heartRateBpm = null,
                heartRateAtMs = 0L,
                heartRateBaselineBpm = null,
                hrvRmssdMs = 400.0,
                hrvAtMs = 99_000L,
                hrvBaselineRmssdMs = 50.0,
                hrvSource = "sensor_type_heart_beat",
                hrvAvg1mMs = 400.0,
                hrvAvg5mMs = 400.0,
                hrvQuality = 0.90,
                hrvAvailable = true
            )
        )

        assertNull(estimate.score)
        assertEquals("unknown", estimate.level)
        assertEquals(99_000L, estimate.evidenceAtMs)
        assertTrue(estimate.drivers.contains("hrv_invalid_value"))
        assertTrue(!estimate.drivers.any { it.startsWith("hrv_recent_400") })
        assertTrue(!estimate.drivers.any { it.startsWith("hrv_1m_avg_400") })
    }

    @Test
    fun ewmaUsesSampleAsInitialValue() {
        assertEquals(70.0, HealthMetricsMath.updatedEwma(null, 70.0, 0.03), 0.001)
        assertEquals(70.3, HealthMetricsMath.updatedEwma(70.0, 80.0, 0.03), 0.001)
    }

    @Test
    fun dailyMetricRateComputesMovementIntensityAndRejectsBadWindows() {
        val rate = HealthMetricsMath.dailyMetricRatePerMinute(
            currentValue = 1_060.0,
            atMs = 160_000L,
            previousValue = 1_000.0,
            previousAtMs = 100_000L
        )

        assertEquals(60.0, rate!!.delta, 0.001)
        assertEquals(60_000L, rate.windowMs)
        assertEquals(60.0, rate.perMinute, 0.001)
        assertNull(HealthMetricsMath.dailyMetricRatePerMinute(900.0, 160_000L, 1_000.0, 100_000L))
        assertNull(HealthMetricsMath.dailyMetricRatePerMinute(1_060.0, 105_000L, 1_000.0, 100_000L))
        assertNull(HealthMetricsMath.dailyMetricRatePerMinute(1_060.0, 2_000_000L, 1_000.0, 100_000L))
    }

    @Test
    fun dailyMetricRateRejectsImplausibleMovementArtifacts() {
        val plausibleSteps = HealthMetricsMath.dailyMetricRatePerMinute(
            currentValue = 1_220.0,
            atMs = 160_000L,
            previousValue = 1_000.0,
            previousAtMs = 100_000L,
            maxPerMinute = HealthMetricsMath.MAX_DAILY_STEPS_PER_MIN
        )
        val implausibleSteps = HealthMetricsMath.dailyMetricRatePerMinute(
            currentValue = 1_400.0,
            atMs = 160_000L,
            previousValue = 1_000.0,
            previousAtMs = 100_000L,
            maxPerMinute = HealthMetricsMath.MAX_DAILY_STEPS_PER_MIN
        )

        assertEquals(220.0, plausibleSteps!!.perMinute, 0.001)
        assertNull(implausibleSteps)
        assertTrue(
            HealthMetricsMath.isDailyMetricRateAboveMax(
                currentValue = 1_400.0,
                atMs = 160_000L,
                previousValue = 1_000.0,
                previousAtMs = 100_000L,
                maxPerMinute = HealthMetricsMath.MAX_DAILY_STEPS_PER_MIN
            )
        )
        assertNull(
            HealthMetricsMath.dailyMetricRatePerMinute(
                currentValue = 2_000.0,
                atMs = 160_000L,
                previousValue = 1_000.0,
                previousAtMs = 100_000L,
                maxPerMinute = HealthMetricsMath.MAX_DAILY_DISTANCE_M_PER_MIN
            )
        )
    }

    @Test
    fun movementActiveUsesMovementRatesAndSpecificActivityState() {
        assertTrue(HealthMetricsMath.isMovementActive(stepsPerMin = 18.0, distanceMPerMin = null, activityState = null))
        assertTrue(HealthMetricsMath.isMovementActive(stepsPerMin = null, distanceMPerMin = 18.0, activityState = null))
        assertTrue(HealthMetricsMath.isMovementActive(stepsPerMin = null, distanceMPerMin = null, caloriesPerMin = 6.0, activityState = null))
        assertFalse(HealthMetricsMath.isMovementActive(stepsPerMin = null, distanceMPerMin = null, activityState = "USER_ACTIVITY_ACTIVE"))
        assertTrue(HealthMetricsMath.isMovementActive(stepsPerMin = null, distanceMPerMin = null, activityState = "USER_ACTIVITY_WALKING"))
        assertTrue(HealthMetricsMath.isMovementActive(stepsPerMin = null, distanceMPerMin = null, activityState = "USER_ACTIVITY_CYCLING"))
        assertTrue(!HealthMetricsMath.isMovementActive(stepsPerMin = 2.0, distanceMPerMin = 1.0, activityState = "USER_ACTIVITY_PASSIVE"))
        assertTrue(!HealthMetricsMath.isMovementActive(stepsPerMin = null, distanceMPerMin = null, caloriesPerMin = 2.0, activityState = null))
        assertTrue(
            !HealthMetricsMath.isMovementActive(
                stepsPerMin = HealthMetricsMath.MAX_DAILY_STEPS_PER_MIN + 1.0,
                distanceMPerMin = null,
                activityState = null
            )
        )
        assertTrue(
            !HealthMetricsMath.isMovementActive(
                stepsPerMin = null,
                distanceMPerMin = HealthMetricsMath.MAX_DAILY_DISTANCE_M_PER_MIN + 1.0,
                activityState = null
            )
        )
        assertTrue(
            !HealthMetricsMath.isMovementActive(
                stepsPerMin = null,
                distanceMPerMin = null,
                caloriesPerMin = HealthMetricsMath.MAX_DAILY_CALORIES_PER_MIN + 1.0,
                activityState = null
            )
        )
    }

    @Test
    fun heartRateBaselineRejectsExerciseAndOutlierSamples() {
        assertTrue(HealthMetricsMath.isHeartRateBaselineSampleSuitable(72.0, null, exerciseContext = false))
        assertTrue(!HealthMetricsMath.isHeartRateBaselineSampleSuitable(72.0, null, exerciseContext = true))
        assertTrue(!HealthMetricsMath.isHeartRateBaselineSampleSuitable(72.0, null, exerciseContext = false, movementContext = true))
        assertTrue(!HealthMetricsMath.isHeartRateBaselineSampleSuitable(98.0, null, exerciseContext = false))
        assertTrue(HealthMetricsMath.isHeartRateBaselineSampleSuitable(98.0, 88.0, exerciseContext = false))
        assertTrue(!HealthMetricsMath.isHeartRateBaselineSampleSuitable(112.0, 70.0, exerciseContext = false))
        assertTrue(!HealthMetricsMath.isHeartRateBaselineSampleSuitable(86.0, 70.0, exerciseContext = false))
        assertTrue(HealthMetricsMath.isHeartRateBaselineSampleSuitable(78.0, 70.0, exerciseContext = false))
        assertEquals(
            "bootstrap_above_resting_range",
            HealthMetricsMath.heartRateBaselineSampleDecision(
                bpm = 98.0,
                currentBaselineBpm = null,
                exerciseContext = false
            ).reason
        )
        assertEquals(
            "above_current_baseline",
            HealthMetricsMath.heartRateBaselineSampleDecision(
                bpm = 86.0,
                currentBaselineBpm = 70.0,
                exerciseContext = false
            ).reason
        )
    }

    @Test
    fun hrvBaselineRejectsExerciseLowQualityAndSuppressedOutliers() {
        assertTrue(HealthMetricsMath.isHrvBaselineSampleSuitable(52.0, null, quality = 0.80, exerciseContext = false))
        assertTrue(!HealthMetricsMath.isHrvBaselineSampleSuitable(18.0, null, quality = 0.80, exerciseContext = false))
        assertTrue(HealthMetricsMath.isHrvBaselineSampleSuitable(18.0, 22.0, quality = 0.80, exerciseContext = false))
        assertTrue(!HealthMetricsMath.isHrvBaselineSampleSuitable(52.0, null, quality = null, exerciseContext = false))
        assertTrue(!HealthMetricsMath.isHrvBaselineSampleSuitable(52.0, null, quality = 0.80, exerciseContext = true))
        assertTrue(!HealthMetricsMath.isHrvBaselineSampleSuitable(52.0, null, quality = 0.80, exerciseContext = false, movementContext = true))
        assertTrue(!HealthMetricsMath.isHrvBaselineSampleSuitable(52.0, null, quality = 0.20, exerciseContext = false))
        assertEquals(
            "missing_quality",
            HealthMetricsMath.hrvBaselineSampleDecision(
                rmssdMs = 52.0,
                currentBaselineRmssdMs = null,
                quality = null,
                exerciseContext = false
            ).reason
        )
        assertEquals(
            "bootstrap_below_resting_range",
            HealthMetricsMath.hrvBaselineSampleDecision(
                rmssdMs = 18.0,
                currentBaselineRmssdMs = null,
                quality = 0.80,
                exerciseContext = false
            ).reason
        )
        assertTrue(!HealthMetricsMath.isHrvBaselineSampleSuitable(24.0, 50.0, quality = 0.80, exerciseContext = false))
        assertTrue(!HealthMetricsMath.isHrvBaselineSampleSuitable(35.0, 50.0, quality = 0.80, exerciseContext = false))
        assertTrue(HealthMetricsMath.isHrvBaselineSampleSuitable(40.0, 50.0, quality = 0.80, exerciseContext = false))
        assertEquals(
            "below_current_baseline",
            HealthMetricsMath.hrvBaselineSampleDecision(
                rmssdMs = 35.0,
                currentBaselineRmssdMs = 50.0,
                quality = 0.80,
                exerciseContext = false
            ).reason
        )
    }

    @Test
    fun duplicateHeartRateRequiresSameValueAndNearlySameTimestamp() {
        assertTrue(HealthMetricsMath.isDuplicateHeartRateSample(72.0, 10_000L, 72.0, 10_000L))
        assertTrue(HealthMetricsMath.isDuplicateHeartRateSample(72.0, 10_050L, 72.0, 10_000L))
        assertTrue(!HealthMetricsMath.isDuplicateHeartRateSample(72.0, 10_000L, 72.0, 10_050L))
        assertTrue(!HealthMetricsMath.isDuplicateHeartRateSample(72.0, 11_000L, 72.0, 10_000L))
        assertTrue(!HealthMetricsMath.isDuplicateHeartRateSample(73.0, 10_050L, 72.0, 10_000L))
        assertTrue(!HealthMetricsMath.isDuplicateHeartRateSample(72.0, 10_000L, null, 0L))
    }

    @Test
    fun heartRateSampleQualityRejectsMissingTimestampAndImplausibleRange() {
        val missingTimestamp = HealthMetricsMath.heartRateSampleQuality(
            bpm = 72.0,
            atMs = 0L,
            previousBpm = null,
            previousAtMs = 0L,
            exerciseContext = false
        )
        val tooLow = HealthMetricsMath.heartRateSampleQuality(
            bpm = 30.0,
            atMs = 10_000L,
            previousBpm = null,
            previousAtMs = 0L,
            exerciseContext = false
        )
        val tooHigh = HealthMetricsMath.heartRateSampleQuality(
            bpm = 230.0,
            atMs = 10_000L,
            previousBpm = null,
            previousAtMs = 0L,
            exerciseContext = false
        )
        val impossibleHigh = HealthMetricsMath.heartRateSampleQuality(
            bpm = 301.0,
            atMs = 10_000L,
            previousBpm = null,
            previousAtMs = 0L,
            exerciseContext = false
        )
        val zero = HealthMetricsMath.heartRateSampleQuality(
            bpm = 0.0,
            atMs = 10_000L,
            previousBpm = null,
            previousAtMs = 0L,
            exerciseContext = false
        )

        assertTrue(!missingTimestamp.accepted)
        assertEquals("missing_timestamp", missingTimestamp.reason)
        assertTrue(!tooLow.accepted)
        assertEquals("outside_plausible_range", tooLow.reason)
        assertTrue(!tooHigh.accepted)
        assertEquals("outside_plausible_range", tooHigh.reason)
        assertTrue(!impossibleHigh.accepted)
        assertEquals("outside_plausible_range", impossibleHigh.reason)
        assertTrue(!zero.accepted)
        assertEquals("outside_plausible_range", zero.reason)
    }

    @Test
    fun heartRateSampleQualityRejectsNonFiniteHeartRateSeparatelyFromPlausibilityRange() {
        val quality = HealthMetricsMath.heartRateSampleQuality(
            bpm = Double.NaN,
            atMs = 10_000L,
            previousBpm = 72.0,
            previousAtMs = 9_000L,
            exerciseContext = false
        )

        assertTrue(!quality.accepted)
        assertEquals("non_finite_value", quality.reason)
        assertEquals(72.0, quality.previousBpm!!, 0.001)
        assertEquals(9_000L, quality.previousAtMs)
    }

    @Test
    fun heartRateSampleQualityRejectsFutureTimestampBeyondSkewBudget() {
        val quality = HealthMetricsMath.heartRateSampleQuality(
            bpm = 72.0,
            atMs = 106_000L,
            previousBpm = null,
            previousAtMs = 0L,
            exerciseContext = false,
            nowMs = 100_000L
        )

        assertTrue(!quality.accepted)
        assertEquals("future_timestamp", quality.reason)
        assertEquals(6_000L, quality.elapsedMs)
    }

    @Test
    fun heartRateSampleQualityRejectsOutOfOrderSamples() {
        val delayed = HealthMetricsMath.heartRateSampleQuality(
            bpm = 82.0,
            atMs = 99_000L,
            previousBpm = 118.0,
            previousAtMs = 100_000L,
            exerciseContext = false,
            nowMs = 101_000L
        )
        val delayedSameBpm = HealthMetricsMath.heartRateSampleQuality(
            bpm = 118.0,
            atMs = 99_950L,
            previousBpm = 118.0,
            previousAtMs = 100_000L,
            exerciseContext = false,
            nowMs = 101_000L
        )

        assertTrue(!delayed.accepted)
        assertEquals("out_of_order_timestamp", delayed.reason)
        assertEquals(118.0, delayed.previousBpm!!, 0.001)
        assertEquals(100_000L, delayed.previousAtMs)
        assertEquals(-1_000L, delayed.elapsedMs)
        assertTrue(!delayedSameBpm.accepted)
        assertEquals("out_of_order_timestamp", delayedSameBpm.reason)
        assertEquals(-50L, delayedSameBpm.elapsedMs)
    }

    @Test
    fun heartRateSampleQualityRejectsBadHealthServicesAccuracy() {
        assertEquals(null, HealthMetricsMath.heartRateAccuracyRejectionReason(null))
        assertEquals(null, HealthMetricsMath.heartRateAccuracyRejectionReason("UNKNOWN"))
        assertEquals(null, HealthMetricsMath.heartRateAccuracyRejectionReason("ACCURACY_MEDIUM"))
        assertEquals(null, HealthMetricsMath.heartRateAccuracyRejectionReason("ACCURACY_HIGH"))
        assertEquals("no_sensor_contact", HealthMetricsMath.heartRateAccuracyRejectionReason("NO_CONTACT"))
        assertEquals("unreliable_accuracy", HealthMetricsMath.heartRateAccuracyRejectionReason("UNRELIABLE"))
        assertEquals("low_accuracy", HealthMetricsMath.heartRateAccuracyRejectionReason("ACCURACY_LOW"))

        val lowAccuracy = HealthMetricsMath.heartRateSampleQuality(
            bpm = 92.0,
            atMs = 100_000L,
            previousBpm = 72.0,
            previousAtMs = 95_000L,
            exerciseContext = false,
            accuracy = "HrAccuracy(sensorStatus=ACCURACY_LOW)"
        )

        assertTrue(!lowAccuracy.accepted)
        assertEquals("low_accuracy", lowAccuracy.reason)
        assertEquals(72.0, lowAccuracy.previousBpm!!, 0.001)
    }

    @Test
    fun sampleTimestampRejectionReasonCoversMissingFutureAndValidSamples() {
        assertEquals(
            "missing_timestamp",
            HealthMetricsMath.sampleTimestampRejectionReason(atMs = 0L, nowMs = 100_000L)
        )
        assertEquals(
            "future_timestamp",
            HealthMetricsMath.sampleTimestampRejectionReason(atMs = 106_000L, nowMs = 100_000L)
        )
        assertNull(HealthMetricsMath.sampleTimestampRejectionReason(atMs = 105_000L, nowMs = 100_000L))
        assertNull(HealthMetricsMath.sampleTimestampRejectionReason(atMs = 100_000L, nowMs = null))
    }

    @Test
    fun heartRateSampleQualityRejectsAbruptNonExerciseStep() {
        val quality = HealthMetricsMath.heartRateSampleQuality(
            bpm = 130.0,
            atMs = 105_000L,
            previousBpm = 72.0,
            previousAtMs = 100_000L,
            exerciseContext = false
        )

        assertTrue(!quality.accepted)
        assertEquals("abrupt_non_exercise_step", quality.reason)
        assertEquals(72.0, quality.previousBpm!!, 0.001)
        assertEquals(5_000L, quality.elapsedMs)
    }

    @Test
    fun heartRateSampleQualityAcceptsCorroboratedAbruptStep() {
        val quality = HealthMetricsMath.heartRateSampleQuality(
            bpm = 132.0,
            atMs = 110_000L,
            previousBpm = 72.0,
            previousAtMs = 100_000L,
            exerciseContext = false,
            previousRejectedBpm = 130.0,
            previousRejectedAtMs = 105_000L,
            previousRejectedReason = "abrupt_non_exercise_step"
        )

        assertTrue(quality.accepted)
        assertEquals("accepted_corroborated_abrupt_step", quality.reason)
        assertEquals(72.0, quality.previousBpm!!, 0.001)
        assertEquals(10_000L, quality.elapsedMs)
    }

    @Test
    fun heartRateSampleQualityRejectsUncorroboratedAbruptStep() {
        val oldRejected = HealthMetricsMath.heartRateSampleQuality(
            bpm = 132.0,
            atMs = 110_000L,
            previousBpm = 72.0,
            previousAtMs = 100_000L,
            exerciseContext = false,
            previousRejectedBpm = 130.0,
            previousRejectedAtMs = 94_000L,
            previousRejectedReason = "abrupt_non_exercise_step"
        )
        val differentRejected = HealthMetricsMath.heartRateSampleQuality(
            bpm = 150.0,
            atMs = 110_000L,
            previousBpm = 72.0,
            previousAtMs = 100_000L,
            exerciseContext = false,
            previousRejectedBpm = 130.0,
            previousRejectedAtMs = 105_000L,
            previousRejectedReason = "abrupt_non_exercise_step"
        )

        assertTrue(!oldRejected.accepted)
        assertEquals("abrupt_non_exercise_step", oldRejected.reason)
        assertTrue(!differentRejected.accepted)
        assertEquals("abrupt_non_exercise_step", differentRejected.reason)
    }

    @Test
    fun heartRateSampleQualityAllowsModerateAbruptStepDuringMovement() {
        val quality = HealthMetricsMath.heartRateSampleQuality(
            bpm = 130.0,
            atMs = 105_000L,
            previousBpm = 72.0,
            previousAtMs = 100_000L,
            exerciseContext = false,
            movementContext = true
        )

        assertTrue(quality.accepted)
        assertEquals("accepted", quality.reason)
        assertEquals(5_000L, quality.elapsedMs)
    }

    @Test
    fun heartRateSampleQualityStillRejectsExtremeAbruptStepDuringMovement() {
        val quality = HealthMetricsMath.heartRateSampleQuality(
            bpm = 150.0,
            atMs = 105_000L,
            previousBpm = 72.0,
            previousAtMs = 100_000L,
            exerciseContext = false,
            movementContext = true
        )

        assertTrue(!quality.accepted)
        assertEquals("abrupt_movement_step", quality.reason)
        assertEquals(72.0, quality.previousBpm!!, 0.001)
        assertEquals(5_000L, quality.elapsedMs)
    }

    @Test
    fun heartRateSampleQualityAllowsExerciseAndStalePreviousSamples() {
        val exerciseJump = HealthMetricsMath.heartRateSampleQuality(
            bpm = 150.0,
            atMs = 105_000L,
            previousBpm = 72.0,
            previousAtMs = 100_000L,
            exerciseContext = true
        )
        val stalePrevious = HealthMetricsMath.heartRateSampleQuality(
            bpm = 150.0,
            atMs = 200_000L,
            previousBpm = 72.0,
            previousAtMs = 100_000L,
            exerciseContext = false
        )
        val initialHigh = HealthMetricsMath.heartRateSampleQuality(
            bpm = 150.0,
            atMs = 200_000L,
            previousBpm = null,
            previousAtMs = 0L,
            exerciseContext = false
        )

        assertTrue(exerciseJump.accepted)
        assertTrue(stalePrevious.accepted)
        assertTrue(initialHigh.accepted)
    }

    @Test
    fun heartRateSummaryIgnoresImplausibleSamples() {
        val summary = HealthMetricsMath.heartRateSummary(
            samples = listOf(
                HeartRateSample(72.0, 10_000L),
                HeartRateSample(230.0, 20_000L),
                HeartRateSample(82.0, 30_000L)
            ),
            nowMs = 30_000L
        )

        assertEquals(77.0, summary.avg1mBpm!!, 0.001)
        assertEquals(2, summary.samples1m)
    }
}
