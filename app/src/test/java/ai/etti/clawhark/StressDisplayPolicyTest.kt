package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StressDisplayPolicyTest {
    @Test
    fun displayableRequiresScoreConfidenceAndFreshTimestamp() {
        assertTrue(StressDisplayPolicy.isDisplayable(84, 0.86, atMs = 99_000L, nowMs = 100_000L))
        assertFalse(StressDisplayPolicy.isDisplayable(84, 0.45, atMs = 99_000L, nowMs = 100_000L))
        assertFalse(StressDisplayPolicy.isDisplayable(null, 0.86, atMs = 99_000L, nowMs = 100_000L))
        assertFalse(StressDisplayPolicy.isDisplayable(160, 0.86, atMs = 99_000L, nowMs = 100_000L))
        assertFalse(StressDisplayPolicy.isDisplayable(-1, 0.86, atMs = 99_000L, nowMs = 100_000L))
        assertFalse(StressDisplayPolicy.isDisplayable(84, 0.86, atMs = 1_000L, nowMs = 500_000L))
        assertFalse(StressDisplayPolicy.isDisplayable(84, 0.86, atMs = 120_000L, nowMs = 100_000L))
    }

    @Test
    fun confidenceTierNamesDisplayContract() {
        assertEquals("unavailable", StressDisplayPolicy.confidenceTier(null, 0.9))
        assertEquals("unavailable", StressDisplayPolicy.confidenceTier(160, 0.9))
        assertEquals("low", StressDisplayPolicy.confidenceTier(70, 0.1))
        assertEquals("logged", StressDisplayPolicy.confidenceTier(70, 0.45))
        assertEquals("displayable", StressDisplayPolicy.confidenceTier(70, 0.60))
        assertEquals("strong", StressDisplayPolicy.confidenceTier(70, 0.80))
    }

    @Test
    fun parsesSafeRetainedStressDisplayTextOnlyAsFallback() {
        assertEquals(64, StressDisplayPolicy.stressScoreFromDisplayTextOrNull("STR 64"))
        assertEquals(84, StressDisplayPolicy.stressScoreFromDisplayTextOrNull("STR 84!"))
        assertEquals(42, StressDisplayPolicy.stressScoreFromDisplayTextOrNull("OK 42"))
        assertEquals(72, StressDisplayPolicy.stressScoreFromDisplayTextOrNull("Elevated stress 72"))
        assertEquals(null, StressDisplayPolicy.stressScoreFromDisplayTextOrNull("STR --"))
        assertEquals(null, StressDisplayPolicy.stressScoreFromDisplayTextOrNull("STR 160!"))
        assertEquals(null, StressDisplayPolicy.stressScoreFromDisplayTextOrNull("stress <script>64"))
        assertEquals("STR 64", StressDisplayPolicy.retainedShortTextOrNull("STR 64"))
        assertEquals("CALM", StressDisplayPolicy.retainedShortTextOrNull("CALM"))
        assertEquals(null, StressDisplayPolicy.retainedShortTextOrNull("STR --"))
        assertEquals(null, StressDisplayPolicy.retainedShortTextOrNull("STR 160!"))
    }

    @Test
    fun latestStressShortTextKeepsNumericScoreWhenDisplayCopyWouldBeUnavailable() {
        assertEquals("STR 64", StressDisplayPolicy.latestStressShortText(64, 0.10))
        assertEquals("STR 84!", StressDisplayPolicy.latestStressShortText(84, 0.10))
        assertEquals("CALM", StressDisplayPolicy.latestStressShortText(20, 0.90))
        assertEquals("STR --", StressDisplayPolicy.latestStressShortText(null, 0.90))
        assertEquals("STR --", StressDisplayPolicy.latestStressShortText(160, 0.90))
    }

    @Test
    fun displayStateCombinesConfidenceWithFreshness() {
        assertEquals("unavailable", StressDisplayPolicy.displayState(null, 0.9, atMs = 99_000L, nowMs = 100_000L))
        assertEquals("invalid", StressDisplayPolicy.displayState(160, 0.9, atMs = 99_000L, nowMs = 100_000L))
        assertEquals("missing_timestamp", StressDisplayPolicy.displayState(70, 0.9, atMs = 0L, nowMs = 100_000L))
        assertEquals("future", StressDisplayPolicy.displayState(70, 0.9, atMs = 120_000L, nowMs = 100_000L))
        assertEquals("stale", StressDisplayPolicy.displayState(70, 0.9, atMs = 1_000L, nowMs = 500_000L))
        assertEquals("logged", StressDisplayPolicy.displayState(70, 0.45, atMs = 99_000L, nowMs = 100_000L))
        assertEquals("displayable", StressDisplayPolicy.displayState(70, 0.60, atMs = 99_000L, nowMs = 100_000L))
        assertEquals("strong", StressDisplayPolicy.displayState(70, 0.80, atMs = 99_000L, nowMs = 100_000L))
        assertEquals(
            "logged",
            StressDisplayPolicy.displayState(
                70,
                0.45,
                atMs = 99_000L,
                nowMs = 100_000L,
                displayBlockers = listOf("confidence_below_0_55")
            )
        )
        assertEquals(
            "blocked",
            StressDisplayPolicy.displayState(
                70,
                0.80,
                atMs = 99_000L,
                nowMs = 100_000L,
                displayBlockers = listOf("hrv_only_not_sustained")
            )
        )
        assertEquals(219_000L, StressDisplayPolicy.staleAfterMs(99_000L))
        assertEquals(null, StressDisplayPolicy.staleAfterMs(0L))
    }

    @Test
    fun displayBlockersExplainDisplayVetoes() {
        assertEquals(
            emptyList<String>(),
            StressDisplayPolicy.displayBlockers(70, 0.60, atMs = 99_000L, nowMs = 100_000L)
        )
        assertEquals(
            listOf("score_missing"),
            StressDisplayPolicy.displayBlockers(null, 0.9, atMs = 99_000L, nowMs = 100_000L)
        )
        assertEquals(
            listOf("score_invalid"),
            StressDisplayPolicy.displayBlockers(160, 0.9, atMs = 99_000L, nowMs = 100_000L)
        )
        assertEquals(
            listOf("score_missing", "exercise_context"),
            StressDisplayPolicy.displayBlockers(
                score = null,
                confidence = 0.9,
                atMs = 99_000L,
                nowMs = 100_000L,
                modelBlockers = listOf("exercise_context")
            )
        )
        assertEquals(
            listOf("timestamp_missing"),
            StressDisplayPolicy.displayBlockers(70, 0.9, atMs = 0L, nowMs = 100_000L)
        )
        assertEquals(
            listOf("timestamp_future"),
            StressDisplayPolicy.displayBlockers(70, 0.9, atMs = 120_000L, nowMs = 100_000L)
        )
        assertEquals(
            listOf("stale", "confidence_below_0_55"),
            StressDisplayPolicy.displayBlockers(70, 0.45, atMs = 1_000L, nowMs = 500_000L)
        )
        assertEquals(
            listOf("producer_displayable_false"),
            StressDisplayPolicy.displayBlockers(
                score = 70,
                confidence = 0.9,
                atMs = 99_000L,
                nowMs = 100_000L,
                producerDisplayable = false
            )
        )
    }

    @Test
    fun modelDisplayBlockersNormalizeContextDrivers() {
        assertEquals(
            listOf(
                "exercise_context",
                "movement_context",
                "hr_only_not_sustained",
                "hr_only_sparse_short_window",
                "hrv_only_not_sustained",
                "hrv_only_sparse_short_window"
            ),
            StressDisplayPolicy.modelDisplayBlockers(
                listOf(
                    "exercise_context_biking",
                    "hr_above_baseline_44bpm",
                    "movement_context",
                    "steps_per_min_44",
                    "stress_signals_time_skewed",
                    "hr_only_not_sustained",
                    "hr_only_sparse_short_window",
                    "hrv_only_not_sustained",
                    "hrv_only_sparse_short_window"
                )
            )
        )
    }

    @Test
    fun timeSkewedStressDriverIsConfidenceEvidenceNotHardDisplayBlocker() {
        val decision = StressDisplayPolicy.displayDecision(
            HealthMetricsLatest(
                stressScore = 78,
                stressAvailable = true,
                stressDisplayable = true,
                stressConfidence = 0.62,
                stressAtMs = 99_000L,
                stressDrivers = listOf("stress_signals_time_skewed")
            ),
            nowMs = 100_000L
        )

        assertTrue(decision.displayable)
        assertEquals(emptyList<String>(), decision.displayBlockers)
        assertEquals("displayable", decision.displayState)
    }

    @Test
    fun unsustainedSingleSignalDriversAreHardDisplayBlockers() {
        assertEquals(
            listOf(
                "hr_only_not_sustained",
                "hr_only_sparse_short_window",
                "hrv_only_not_sustained",
                "hrv_only_sparse_short_window"
            ),
            StressDisplayPolicy.modelDisplayBlockers(
                listOf(
                    "hr_only_not_sustained",
                    "hr_only_sparse_short_window",
                    "hrv_only_not_sustained",
                    "hrv_only_sparse_short_window",
                    "hr_above_baseline_34bpm",
                    "hrv_below_baseline_67pct"
                )
            )
        )
    }

    @Test
    fun sparseSingleSignalDriversAreHardDisplayBlockers() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            stressFields = StatusStressFields(
                stressScore = 72,
                stressAvailable = true,
                stressDisplayable = true,
                stressConfidence = 0.48,
                stressAtMs = 99_000L,
                stressDrivers = listOf("hr_only_sparse_short_window")
            )
        )

        val decision = StressDisplayPolicy.displayDecision(status, nowMs = 100_000L)

        assertFalse(decision.displayable)
        assertEquals("blocked", decision.displayState)
        assertEquals(
            listOf("confidence_below_0_55", "hr_only_sparse_short_window"),
            decision.displayBlockers
        )
    }

    @Test
    fun modelDisplayBlockersIgnoreMalformedDriverTokens() {
        assertEquals(
            listOf("exercise_context", "movement_context"),
            StressDisplayPolicy.modelDisplayBlockers(
                listOf(
                    "EXERCISE_CONTEXT_BIKING",
                    "movement_context",
                    "bad<script>",
                    "movement__context",
                    "123"
                )
            )
        )
    }

    @Test
    fun latestDisplayBlockersHonorExplicitUnavailableDiagnosticScore() {
        val latest = HealthMetricsLatest(
            stressScore = 84,
            stressAvailable = false,
            stressDisplayable = true,
            stressConfidence = 0.90,
            stressAtMs = 99_000L,
            stressDrivers = listOf("exercise_context_biking", "hr_above_baseline_44bpm")
        )

        assertEquals(
            listOf("score_missing", "exercise_context"),
            StressDisplayPolicy.displayBlockers(latest, nowMs = 100_000L)
        )
    }

    @Test
    fun invalidScoreStaysUnavailableEvenWhenProducerMarksAvailable() {
        val latest = HealthMetricsLatest(
            stressScore = 160,
            stressAvailable = true,
            stressDisplayable = true,
            stressConfidence = 0.90,
            stressAtMs = 99_000L
        )

        val decision = StressDisplayPolicy.displayDecision(latest, nowMs = 100_000L)

        assertEquals(null, decision.score)
        assertFalse(decision.available)
        assertFalse(decision.displayable)
        assertEquals("invalid", decision.displayState)
        assertEquals(listOf("score_invalid"), decision.displayBlockers)
    }

    @Test
    fun latestDisplayBlockersIncludeExplicitProducerBlockers() {
        val latest = HealthMetricsLatest(
            stressScore = 84,
            stressAvailable = true,
            stressDisplayable = true,
            stressConfidence = 0.90,
            stressAtMs = 99_000L,
            stressDisplayBlockers = listOf(
                "stress_signals_time_skewed",
                "bad<script>",
                "stress_signals_time_skewed"
            ),
            stressDrivers = listOf("exercise_context_biking", "hr_above_baseline_44bpm")
        )

        assertEquals(
            listOf("stress_signals_time_skewed", "exercise_context"),
            StressDisplayPolicy.displayBlockers(latest, nowMs = 100_000L)
        )
    }

    @Test
    fun currentMovementContextSuppressesFreshStoredStress() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            movementFields = StatusMovementFields(
                movementActive = true,
                movementAtMs = 100_000L,
                stepsPerMin = 44.0,
                stepsPerMinAtMs = 100_000L
            ),
            stressFields = StatusStressFields(
                stressScore = 88,
                stressAvailable = true,
                stressDisplayable = true,
                stressConfidence = 0.90,
                stressAtMs = 99_000L,
                stressDrivers = listOf("hrv_below_baseline_60pct")
            )
        )

        val decision = StressDisplayPolicy.displayDecision(status, nowMs = 100_000L)

        assertTrue(decision.available)
        assertFalse(decision.displayable)
        assertEquals("blocked", decision.displayState)
        assertEquals(listOf("movement_context"), decision.displayBlockers)
    }

    @Test
    fun currentExerciseContextSuppressesFreshStoredStressEvenWithoutStoredExerciseDriver() {
        val latest = HealthMetricsLatest(
            activityState = "USER_ACTIVITY_BIKING",
            activityAtMs = 100_000L,
            stressScore = 88,
            stressAvailable = true,
            stressDisplayable = true,
            stressConfidence = 0.90,
            stressAtMs = 99_000L,
            stressDrivers = listOf("hrv_below_baseline_60pct")
        )

        val decision = StressDisplayPolicy.displayDecision(latest, nowMs = 100_000L)

        assertTrue(decision.available)
        assertFalse(decision.displayable)
        assertEquals("blocked", decision.displayState)
        assertEquals(listOf("exercise_context"), decision.displayBlockers)
    }

    @Test
    fun statusDisplayDecisionUsesSameExplicitBlockerVeto() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            stressFields = StatusStressFields(
                stressScore = 84,
                stressAvailable = true,
                stressDisplayable = true,
                stressConfidence = 0.90,
                stressAtMs = 99_000L,
                stressDisplayBlockers = listOf("stress_signals_time_skewed")
            )
        )

        val decision = StressDisplayPolicy.displayDecision(status, nowMs = 100_000L)

        assertTrue(decision.available)
        assertFalse(decision.displayable)
        assertEquals("blocked", decision.displayState)
        assertEquals(listOf("stress_signals_time_skewed"), decision.displayBlockers)
    }

    @Test
    fun statusDisplayBlockersFreshnessGateModelDrivers() {
        val staleStatus = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            stressFields = StatusStressFields(
                stressScore = 84,
                stressAvailable = true,
                stressDisplayable = true,
                stressConfidence = 0.90,
                stressAtMs = 99_000L,
                stressDrivers = listOf("exercise_context_biking", "stress_signals_time_skewed")
            )
        )
        val freshStatus = staleStatus.copy(stressFields = staleStatus.stressFields.copy(stressAtMs = 499_000L))

        assertEquals(
            listOf("stale"),
            StressDisplayPolicy.displayBlockers(staleStatus, nowMs = 500_000L)
        )
        assertEquals(
            listOf("exercise_context"),
            StressDisplayPolicy.displayBlockers(freshStatus, nowMs = 500_000L)
        )
    }
}
