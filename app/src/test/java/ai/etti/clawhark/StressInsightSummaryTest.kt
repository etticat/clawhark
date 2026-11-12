package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Test

class StressInsightSummaryTest {
    @Test
    fun hrvContributionWinsWhenRecoverySignalCarriesStress() {
        val summary = StressInsightSummary.fromComponents(
            drivers = listOf("hr_above_baseline_18bpm", "hrv_below_baseline_62pct", "hrv_trend_down_4ms_per_min"),
            heartRateScore = 62.0,
            hrvScore = 94.0,
            heartRateWeight = 0.4,
            hrvWeight = 0.54,
            hrOnlyFallback = false
        )

        assertEquals(StressInsightSummary.DRIVER_HRV, summary.primaryDriver)
        assertEquals("HRV stress", summary.watchTitle)
        assertEquals("HRV stress likely", summary.headlineForLevel("high"))
    }

    @Test
    fun closeHeartRateAndHrvContributionsAreMixed() {
        val summary = StressInsightSummary.fromComponents(
            drivers = listOf("hr_above_baseline_32bpm", "hrv_below_baseline_40pct"),
            heartRateScore = 82.0,
            hrvScore = 73.0,
            heartRateWeight = 0.4,
            hrvWeight = 0.45,
            hrOnlyFallback = false
        )

        assertEquals(StressInsightSummary.DRIVER_MIXED, summary.primaryDriver)
        assertEquals("HR + HRV stress", summary.watchTitle)
    }

    @Test
    fun explicitHrOnlyFallbackOverridesMissingHrv() {
        val summary = StressInsightSummary.fromComponents(
            drivers = listOf("hr_above_baseline_34bpm", "hr_only_mature_sustained_signal", "hrv_unavailable"),
            heartRateScore = 90.0,
            hrvScore = null,
            heartRateWeight = 0.4,
            hrvWeight = 0.0,
            hrOnlyFallback = true
        )

        assertEquals(StressInsightSummary.DRIVER_HR_ONLY, summary.primaryDriver)
        assertEquals("HR stress", summary.watchTitle)
        assertEquals("HR stress rising", summary.headlineForLevel("elevated"))
    }

    @Test
    fun explicitHrvOnlyFallbackNamesRecoverySignal() {
        val summary = StressInsightSummary.fromComponents(
            drivers = listOf("hrv_below_baseline_67pct", "hrv_only_mature_sustained_signal", "hr_unavailable"),
            heartRateScore = null,
            hrvScore = 96.0,
            heartRateWeight = 0.0,
            hrvWeight = 0.55,
            hrOnlyFallback = false,
            hrvOnlyFallback = true
        )

        assertEquals(StressInsightSummary.DRIVER_HRV, summary.primaryDriver)
        assertEquals("HRV stress", summary.watchTitle)
        assertEquals("HRV stress likely", summary.headlineForLevel("high"))
    }

    @Test
    fun mixedHrvHighAlignmentSoftensRecoveryHeadline() {
        val summary = StressInsightSummary.fromComponents(
            drivers = listOf("hrv_below_baseline_67pct", "stress_signals_mixed_hrv_high"),
            heartRateScore = 36.0,
            hrvScore = 92.0,
            heartRateWeight = 0.4,
            hrvWeight = 0.54,
            hrOnlyFallback = false
        )

        assertEquals(StressInsightSummary.DRIVER_HRV, summary.primaryDriver)
        assertEquals("HRV mixed", summary.watchTitle)
        assertEquals("HRV strain, HR calm", summary.headlineForLevel("high"))
    }

    @Test
    fun mixedHrHighAlignmentSoftensHeartRateHeadline() {
        val summary = StressInsightSummary.fromComponents(
            drivers = listOf("hr_above_baseline_34bpm", "stress_signals_mixed_hr_high"),
            heartRateScore = 90.0,
            hrvScore = 32.0,
            heartRateWeight = 0.4,
            hrvWeight = 0.54,
            hrOnlyFallback = false
        )

        assertEquals(StressInsightSummary.DRIVER_HEART_RATE, summary.primaryDriver)
        assertEquals("HR mixed", summary.watchTitle)
        assertEquals("HR up, HRV calm", summary.headlineForLevel("high"))
    }

    @Test
    fun mixedHrvHighAlignmentSoftensHeadlineWhenWeightedPrimaryIsMixed() {
        val summary = StressInsightSummary.fromComponents(
            drivers = listOf(
                "hr_above_baseline_14bpm",
                "hrv_below_baseline_70pct",
                "stress_signals_mixed_hrv_high"
            ),
            heartRateScore = 56.0,
            hrvScore = 96.0,
            heartRateWeight = 0.70,
            hrvWeight = 0.40,
            hrOnlyFallback = false
        )

        assertEquals(StressInsightSummary.DRIVER_MIXED, summary.primaryDriver)
        assertEquals("HRV mixed", summary.watchTitle)
        assertEquals("HRV strain, HR calm", summary.headlineForLevel("high"))
    }

    @Test
    fun mixedHrHighAlignmentSoftensHeadlineWhenWeightedPrimaryIsMixed() {
        val summary = StressInsightSummary.fromComponents(
            drivers = listOf(
                "hr_above_baseline_34bpm",
                "hrv_below_baseline_10pct",
                "stress_signals_mixed_hr_high"
            ),
            heartRateScore = 96.0,
            hrvScore = 56.0,
            heartRateWeight = 0.40,
            hrvWeight = 0.70,
            hrOnlyFallback = false
        )

        assertEquals(StressInsightSummary.DRIVER_MIXED, summary.primaryDriver)
        assertEquals("HR mixed", summary.watchTitle)
        assertEquals("HR up, HRV calm", summary.headlineForLevel("high"))
    }

    @Test
    fun timeSkewedAlignmentUsesTimingGapHeadline() {
        val summary = StressInsightSummary.fromComponents(
            drivers = listOf("hr_above_baseline_30bpm", "hrv_below_baseline_67pct", "stress_signals_time_skewed"),
            heartRateScore = 84.0,
            hrvScore = 92.0,
            heartRateWeight = 0.4,
            hrvWeight = 0.54,
            hrOnlyFallback = false
        )

        assertEquals(StressInsightSummary.DRIVER_HRV, summary.primaryDriver)
        assertEquals("Stress timing gap", summary.watchTitle)
        assertEquals("Stress timing gap", summary.headlineForLevel("elevated"))
    }

    @Test
    fun timeOffsetAlignmentUsesCautionHeadline() {
        val summary = StressInsightSummary.fromComponents(
            drivers = listOf("hr_above_baseline_30bpm", "hrv_below_baseline_67pct", "stress_signals_time_offset"),
            heartRateScore = 84.0,
            hrvScore = 92.0,
            heartRateWeight = 0.4,
            hrvWeight = 0.54,
            hrOnlyFallback = false
        )

        assertEquals(StressInsightSummary.DRIVER_HRV, summary.primaryDriver)
        assertEquals("Stress timing offset", summary.watchTitle)
        assertEquals("Stress timing offset", summary.headlineForLevel("elevated"))
    }

    @Test
    fun statusPresentationSummaryUsesFreshStressDrivers() {
        val staleStatus = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            stressFields = StatusStressFields(
                stressAtMs = 99_000L,
                stressDrivers = listOf("stress_signals_time_skewed"),
                stressHeartRateScore = 84.0,
                stressHrvScore = 92.0,
                stressHeartRateWeight = 0.4,
                stressHrvWeight = 0.54
            )
        )
        val freshStatus = staleStatus.copy(stressFields = staleStatus.stressFields.copy(stressAtMs = 499_000L))

        assertEquals(
            "HRV stress",
            StressInsightSummary.forStatusPresentation(staleStatus, nowMs = 500_000L).watchTitle
        )
        assertEquals(
            "Stress timing gap",
            StressInsightSummary.forStatusPresentation(freshStatus, nowMs = 500_000L).watchTitle
        )
    }
}
