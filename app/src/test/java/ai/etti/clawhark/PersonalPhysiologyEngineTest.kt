package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalPhysiologyEngineTest {
    @Test
    fun highHrAndLowHrvProduceHighStrain() {
        val assessment = PersonalPhysiologyEngine.assess(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 112.0,
                    heartRateAtMs = 99_000L,
                    heartRateBaselineBpm = 72.0,
                    heartRateBaselineSamples = 20,
                    heartRateSampleQuality = "accepted"
                ),
                hrvFields = StatusHrvFields(
                    hrvRmssdMs = 24.0,
                    hrvAtMs = 99_000L,
                    hrvAvailable = true,
                    hrvSource = "samsung_health_sensor_ibi",
                    hrvQuality = 0.9,
                    hrvBaselineRmssdMs = 60.0,
                    hrvBaselineSamples = 20
                ),
                stressFields = StatusStressFields(stressScore = 82)
            ),
            nowMs = 100_000L
        )

        assertEquals(PhysiologyState.HighStrain, assessment.state)
        assertTrue(assessment.mentalStressEligible)
        assertTrue(assessment.confidence > 0.8)
        assertEquals("hr", assessment.primaryDriver)
        assertEquals(1.0, assessment.heartRateBaselineMaturity, 0.001)
        assertEquals(1.0, assessment.hrvBaselineMaturity, 0.001)
        assertEquals(2, assessment.freshSignalCount)
    }

    @Test
    fun movementLoadSuppressesMentalStressEligibility() {
        val assessment = PersonalPhysiologyEngine.assess(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 126.0,
                    heartRateAtMs = 99_000L,
                    heartRateBaselineBpm = 72.0,
                    heartRateBaselineSamples = 20,
                    heartRateSampleQuality = "accepted"
                ),
                movementFields = StatusMovementFields(
                    activityState = "USER_ACTIVITY_BIKING",
                    activityAtMs = 99_000L
                )
            ),
            nowMs = 100_000L
        )

        assertEquals(PhysiologyState.MovementLoad, assessment.state)
        assertFalse(assessment.mentalStressEligible)
    }

    @Test
    fun noLiveDataHasZeroConfidence() {
        val assessment = PersonalPhysiologyEngine.assess(
            ClawHarkStatus(recording = true, pendingChunks = 0),
            nowMs = 100_000L
        )

        assertEquals(PhysiologyState.NoLiveData, assessment.state)
        assertEquals(0.0, assessment.confidence, 0.001)
    }

    @Test
    fun partialBaselineStillScoresWithLowerConfidence() {
        val assessment = PersonalPhysiologyEngine.assess(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 110.0,
                    heartRateAtMs = 99_000L,
                    heartRateBaselineBpm = 72.0,
                    heartRateBaselineSamples = 2,
                    heartRateSampleQuality = "accepted"
                )
            ),
            nowMs = 100_000L
        )

        assertEquals(PhysiologyState.HighStrain, assessment.state)
        assertTrue(assessment.mentalStressEligible)
        assertTrue(assessment.confidence >= 0.20)
        assertTrue(assessment.confidence < StressDisplayPolicy.MIN_DISPLAY_CONFIDENCE)
        assertEquals(0.25, assessment.heartRateBaselineMaturity, 0.001)
        assertEquals("hr", assessment.primaryDriver)
        assertTrue(assessment.evidence.contains("hr_base_maturity=25pct"))
    }

    @Test
    fun staleStressModelDoesNotCreateLivePhysiology() {
        val assessment = PersonalPhysiologyEngine.assess(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                stressFields = StatusStressFields(
                    stressScore = 82,
                    stressAvailable = true,
                    stressConfidence = 0.90,
                    stressAtMs = 99_000L
                )
            ),
            nowMs = 500_000L
        )

        assertEquals(PhysiologyState.NoLiveData, assessment.state)
        assertEquals(0, assessment.freshSignalCount)
        assertFalse(assessment.mentalStressEligible)
    }

    @Test
    fun retainedStressPriorCanNudgeFreshPhysiologyWithoutCountingAsFreshSignal() {
        val hrOnlyStatus = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 89.0,
                heartRateAtMs = 99_000L,
                heartRateBaselineBpm = 72.0,
                heartRateBaselineSamples = 20,
                heartRateSampleQuality = "accepted"
            )
        )
        val hrOnly = PersonalPhysiologyEngine.assess(hrOnlyStatus, nowMs = 100_000L)
        val withRetainedStress = PersonalPhysiologyEngine.assess(
            hrOnlyStatus.copy(
                stressFields = StatusStressFields(
                    stressScore = 88,
                    stressAvailable = true,
                    stressConfidence = 0.82,
                    stressRetainedLastKnown = true,
                    stressShortText = "STR 88!",
                    stressAtMs = 70_000L
                )
            ),
            nowMs = 100_000L
        )

        assertEquals(1, withRetainedStress.freshSignalCount)
        assertTrue(withRetainedStress.score > hrOnly.score)
        assertTrue(withRetainedStress.confidence > hrOnly.confidence)
        assertEquals(88, withRetainedStress.stressModelScore)
        assertTrue(withRetainedStress.evidence.contains("stress_prior=88"))
        assertTrue(withRetainedStress.evidence.contains("stress_prior_age=0m"))
        assertFalse(withRetainedStress.evidence.contains("stress=88"))
    }

    @Test
    fun retainedStressPriorAloneDoesNotCreateLivePhysiology() {
        val assessment = PersonalPhysiologyEngine.assess(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                stressFields = StatusStressFields(
                    stressScore = 82,
                    stressAvailable = true,
                    stressConfidence = 0.90,
                    stressRetainedLastKnown = true,
                    stressShortText = "STR 82!",
                    stressAtMs = 99_000L
                )
            ),
            nowMs = 100_000L
        )

        assertEquals(PhysiologyState.NoLiveData, assessment.state)
        assertEquals(0, assessment.freshSignalCount)
        assertFalse(assessment.mentalStressEligible)
    }

    @Test
    fun freshStressModelCanContributeWithoutHrOrHrvAtLowerConfidence() {
        val assessment = PersonalPhysiologyEngine.assess(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                stressFields = StatusStressFields(
                    stressScore = 82,
                    stressAvailable = true,
                    stressConfidence = 0.90,
                    stressAtMs = 99_000L
                )
            ),
            nowMs = 100_000L
        )

        assertEquals(PhysiologyState.HighStrain, assessment.state)
        assertEquals(1, assessment.freshSignalCount)
        assertEquals("stress_model", assessment.primaryDriver)
        assertTrue(assessment.confidence < StressDisplayPolicy.MIN_DISPLAY_CONFIDENCE)
        assertTrue(assessment.evidence.contains("stress=82"))
    }
}
