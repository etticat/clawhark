package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StressEvidenceFormatterTest {
    @Test
    fun heartRateOnlyStressKeepsHeartRateEvidenceBeforeSecondaryHrv() {
        val evidence = StressEvidenceFormatter.watchFaceEvidence(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 104.0,
                    heartRateAtMs = 99_000L,
                    heartRateBaselineBpm = 70.0,
                    heartRateSamples5m = 5
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 58.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.92,
                    hrvBaselineRmssdMs = 54.0,
                    hrvSamples5m = 5
                ),
                stressFields = StatusStressFields(
                    stressScore = 78,
                    stressLevel = "high",
                    stressConfidence = 0.58,
                    stressDisplayable = true,
                    stressAtMs = 99_000L,
                    stressPrimaryDriver = StressInsightSummary.DRIVER_HR_ONLY,
                    stressHeartRateScore = 86.0,
                    stressHrvScore = 8.0,
                    stressHeartRateWeight = 0.4,
                    stressHrvWeight = 0.0,
                    stressHrOnlyFallback = true,
                    stressDrivers = listOf(
                                        "hr_above_baseline_34bpm",
                                        "hr_1m_avg_102bpm",
                                        "hr_only_mature_sustained_signal"
                                    )
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("Stress 78 high", evidence[0])
        assertEquals("Conf 58%", evidence[1])
        assertTrue(evidence.indexOfFirst { it.startsWith("HR 104") } in 0 until evidence.indexOfFirst { it.startsWith("HRV 58") })
        assertTrue(evidence.indexOf("HR-only sustained") > evidence.indexOfFirst { it.startsWith("HR 104") })
        assertTrue(evidence.indexOf("HR-only sustained") > evidence.indexOfFirst { it.startsWith("HRV 58") })
    }

    @Test
    fun hrvOnlyStressKeepsHrvEvidenceFirstAndAuditDiagnostics() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 78.0,
                heartRateAtMs = 99_000L,
                heartRateBaselineBpm = 70.0,
                heartRateSamples5m = 5
            ),
            hrvFields = StatusHrvFields(
                hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
                hrvRmssdMs = 18.0,
                hrvAtMs = 99_000L,
                hrvQuality = 0.92,
                hrvSdnnMs = 24.0,
                hrvPnn50Pct = 4.0,
                hrvBaselineRmssdMs = 54.0,
                hrvBaselineSamples = 8,
                hrvAvg5mMs = 24.0,
                hrvTrendMsPerMin = -4.2,
                hrvSamples5m = 6
            ),
            stressFields = StatusStressFields(
                stressScore = 86,
                stressLevel = "high",
                stressConfidence = 0.58,
                stressDisplayable = true,
                stressAtMs = 99_000L,
                stressPrimaryDriver = StressInsightSummary.DRIVER_HRV,
                stressHrvScore = 96.0,
                stressHeartRateScore = 12.0,
                stressHeartRateWeight = 0.0,
                stressHrvWeight = 0.55,
                stressHrvOnlyFallback = true,
                stressDrivers = listOf(
                                "hrv_below_baseline_67pct",
                                "hrv_5m_avg_24ms",
                                "hrv_only_mature_sustained_signal"
                            )
            )
        )

        val watchFaceEvidence = StressEvidenceFormatter.watchFaceEvidence(status, nowMs = 100_000L)
        val auditEvidence = StressEvidenceFormatter.auditEvidence(status, nowMs = 100_000L)

        assertEquals("Stress 86 high", watchFaceEvidence[0])
        assertEquals("Conf 58%", watchFaceEvidence[1])
        assertTrue(watchFaceEvidence.indexOfFirst { it.startsWith("HRV 18") } in 0 until watchFaceEvidence.indexOfFirst { it.startsWith("HR 78") })
        assertTrue(watchFaceEvidence.indexOf("HRV-only sustained") > watchFaceEvidence.indexOfFirst { it.startsWith("HRV 18") })
        assertTrue(auditEvidence.contains("HRV q 92%"))
        assertTrue(auditEvidence.contains("HRV SDNN 24"))
        assertTrue(auditEvidence.contains("HRV pNN50 4%"))
        assertTrue(auditEvidence.indexOf("HRV-only") > auditEvidence.indexOfFirst { it.startsWith("HRV 18") })
    }

    @Test
    fun recentHrvDropUsesFiveMinuteQualifierWhenBaselineIsNotMature() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 100.0,
                heartRateAtMs = 99_000L
            ),
            hrvFields = StatusHrvFields(
                hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
                hrvRmssdMs = 45.0,
                hrvAtMs = 99_000L,
                hrvQuality = 0.90,
                hrvAvg5mMs = 100.0,
                hrvSamples5m = 5
            ),
            stressFields = StatusStressFields(
                stressScore = 68,
                stressLevel = "elevated",
                stressConfidence = 0.58,
                stressDisplayable = true,
                stressAtMs = 99_000L,
                stressPrimaryDriver = StressInsightSummary.DRIVER_MIXED,
                stressHrvScore = 57.0,
                stressHeartRateScore = 82.0,
                stressHeartRateWeight = 0.30,
                stressHrvWeight = 0.45,
                stressDrivers = listOf(
                                "hr_recent_100bpm",
                                "hrv_below_recent_55pct",
                                "hrv_5m_avg_100ms"
                            )
            )
        )

        val watchFaceEvidence = StressEvidenceFormatter.watchFaceEvidence(status, nowMs = 100_000L)
        val auditEvidence = StressEvidenceFormatter.auditEvidence(status, nowMs = 100_000L)

        assertTrue(watchFaceEvidence.contains("HRV 45 (-55% vs 5m)"))
        assertTrue(auditEvidence.contains("HRV 5m 100"))
        assertTrue(watchFaceEvidence.indexOfFirst { it.startsWith("HRV 45") } in 0 until watchFaceEvidence.indexOfFirst { it.startsWith("HR 100") })
    }

    @Test
    fun recentHeartRateRiseUsesFiveMinuteQualifierWhenBaselineIsNotMature() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 104.0,
                heartRateAtMs = 99_000L,
                heartRateAvg5mBpm = 78.0,
                heartRateSamples5m = 5
            ),
            stressFields = StatusStressFields(
                stressScore = 68,
                stressLevel = "elevated",
                stressConfidence = 0.58,
                stressDisplayable = true,
                stressAtMs = 99_000L,
                stressPrimaryDriver = StressInsightSummary.DRIVER_HEART_RATE,
                stressHeartRateScore = 82.0,
                stressHeartRateWeight = 0.30,
                stressDrivers = listOf(
                                "hr_recent_104bpm",
                                "hr_5m_avg_78bpm",
                                "hr_above_recent_26bpm"
                            )
            )
        )

        val watchFaceEvidence = StressEvidenceFormatter.watchFaceEvidence(status, nowMs = 100_000L)
        val auditEvidence = StressEvidenceFormatter.auditEvidence(status, nowMs = 100_000L)

        assertTrue(watchFaceEvidence.contains("HR 104 (+26 vs 5m)"))
        assertTrue(auditEvidence.contains("HR 5m 78"))
    }

    @Test
    fun auditEvidenceKeepsHeartRateSourceMissingAfterVisibleBpm() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 104.0,
                heartRateAtMs = 99_000L,
                heartRateAvg5mBpm = 78.0,
                heartRateSamples5m = 5
            ),
            stressFields = StatusStressFields(
                stressScore = 68,
                stressLevel = "elevated",
                stressConfidence = 0.58,
                stressDisplayable = true,
                stressAtMs = 99_000L,
                stressPrimaryDriver = StressInsightSummary.DRIVER_HEART_RATE,
                stressHeartRateScore = 82.0,
                stressHeartRateWeight = 0.30,
                stressDrivers = listOf(
                                "hr_recent_104bpm",
                                "hr_source_missing",
                                "hr_above_recent_26bpm"
                            )
            )
        )

        val watchFaceEvidence = StressEvidenceFormatter.watchFaceEvidence(status, nowMs = 100_000L)
        val auditEvidence = StressEvidenceFormatter.auditEvidence(status, nowMs = 100_000L)

        assertFalse(watchFaceEvidence.contains("HR source missing"))
        assertTrue(auditEvidence.contains("HR source missing"))
        assertTrue(auditEvidence.indexOf("HR source missing") > auditEvidence.indexOfFirst { it.startsWith("HR 104") })
    }

    @Test
    fun auditEvidenceKeepsHrvSourceMissingWithoutAcceptedRmssdEvidence() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 88.0,
                heartRateAtMs = 99_000L,
                heartRateSource = "health_services_measure"
            ),
            hrvFields = StatusHrvFields(
                hrvAvailable = true,
                hrvRmssdMs = 42.0,
                hrvAtMs = 99_000L,
                hrvQuality = 0.90
            ),
            stressFields = StatusStressFields(
                stressScore = 62,
                stressLevel = "elevated",
                stressConfidence = 0.58,
                stressDisplayable = true,
                stressAtMs = 99_000L,
                stressPrimaryDriver = StressInsightSummary.DRIVER_HEART_RATE,
                stressDrivers = listOf("hr_recent_88bpm", "hrv_source_missing")
            )
        )

        val auditEvidence = StressEvidenceFormatter.auditEvidence(status, nowMs = 100_000L)

        assertTrue(auditEvidence.contains("HRV source missing"))
        assertFalse(auditEvidence.any { it.startsWith("HRV 42") })
    }

    @Test
    fun auditEvidenceKeepsStaleHrvSourceMissingWithoutAcceptedRmssdEvidence() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            hrvFields = StatusHrvFields(
                hrvAvailable = true,
                hrvRmssdMs = 42.0,
                hrvAtMs = 1_000L,
                hrvQuality = 0.90
            )
        )

        val auditEvidence = StressEvidenceFormatter.auditEvidence(status, nowMs = 500_000L)

        assertTrue(auditEvidence.contains("HRV source missing"))
        assertFalse(auditEvidence.any { it.startsWith("HRV 42") })
    }

    @Test
    fun statusEvidenceUsesValidatedStressScoreCopy() {
        val evidence = StressEvidenceFormatter.statusEvidence(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 88.0,
                    heartRateAtMs = 99_000L
                ),
                stressFields = StatusStressFields(
                    stressScore = 42,
                    stressLevel = "high",
                    stressConfidence = 0.68,
                    stressDisplayable = true,
                    stressShortText = "STR 160!",
                    stressAtMs = 99_000L
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("OK 42", evidence[0])
        assertFalse(evidence.any { it.contains("160") })
    }

    @Test
    fun watchFaceEvidenceUsesValidatedStressScoreLevel() {
        val evidence = StressEvidenceFormatter.watchFaceEvidence(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 88.0,
                    heartRateAtMs = 99_000L
                ),
                stressFields = StatusStressFields(
                    stressScore = 42,
                    stressLevel = "high",
                    stressConfidence = 0.68,
                    stressDisplayable = true,
                    stressAtMs = 99_000L
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("Stress 42 steady", evidence[0])
        assertFalse(evidence.any { it == "Stress 42 high" })
    }

    @Test
    fun auditEvidenceDoesNotCarryStaleStressScoreOrConfidenceCopy() {
        val evidence = StressEvidenceFormatter.auditEvidence(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 88.0,
                    heartRateAtMs = 499_000L,
                    heartRateSource = "health_services_measure"
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 42.0,
                    hrvAtMs = 498_000L,
                    hrvQuality = 0.92
                ),
                stressFields = StatusStressFields(
                    stressScore = 84,
                    stressLevel = "high",
                    stressConfidence = 0.86,
                    stressDisplayable = true,
                    stressShortText = "STR 84!",
                    stressAtMs = 1_000L
                )
            ),
            nowMs = 500_000L
        )

        assertTrue(evidence.any { it.startsWith("HR 88") })
        assertTrue(evidence.any { it.startsWith("HRV 42") })
        assertFalse(evidence.any { it.contains("84") })
        assertFalse(evidence.any { it.contains("86%") })
        assertFalse(evidence.any { it.startsWith("STR ") || it.startsWith("Stress ") })
    }
}
