package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DynamicFaceRulesTest {
    @Test
    fun bikingModeShowsZoneTwoCoachingSurface() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 118.0,
                    heartRateAtMs = 99_000L
                ),
                movementFields = StatusMovementFields(
                    exerciseType = "BIKING",
                    activityAtMs = 98_000L
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("biking_hr", state!!.mode)
        assertEquals("Z1 118", state.largeText)
        assertEquals("Move up to Z2", state.headline)
        assertEquals("Target Z2 120-140", state.message)
        assertEquals(
            listOf("Biking", "HR 118", "Zone 1", "Target Z2 120-140", "Move up to Z2"),
            state.evidence
        )
        assertTrue(state.minimal)
    }

    @Test
    fun bikingAliasesUseZoneTwoCoachingSurface() {
        val aliases = listOf(
            "EXERCISE_TYPE_BIKING",
            "stationary bike",
            "WORKOUT_TYPE_INDOOR_CYCLING"
        )

        aliases.forEach { exerciseType ->
            val state = DynamicFaceRules.select(
                ClawHarkStatus(
                    recording = true,
                    pendingChunks = 0,
                    heartRateFields = StatusHeartRateFields(
                        heartRateAvailable = true,
                        heartRateBpm = 118.0,
                        heartRateAtMs = 99_000L
                    ),
                    movementFields = StatusMovementFields(
                        exerciseType = exerciseType,
                        activityAtMs = 98_000L
                    ),
                    stressFields = StatusStressFields(
                        stressScore = 88,
                        stressLevel = "high",
                        stressConfidence = 0.9,
                        stressDisplayable = true,
                        stressShortText = "STR 88!"
                    )
                ),
                nowMs = 100_000L
            )

            assertEquals("Expected biking mode for $exerciseType", "biking_hr", state!!.mode)
            assertEquals("Z1 118", state.largeText)
            assertEquals("Move up to Z2", state.headline)
            assertTrue(state.minimal)
        }
    }

    @Test
    fun bikingModeUsesFreshAcceptedHeartRateDespiteWaitingAvailabilityDiagnostic() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = false,
                    heartRateBpm = 118.0,
                    heartRateAtMs = 99_000L,
                    heartRateSource = "health_services_measure",
                    heartRateAvailabilitySource = "sensor_type_heart_rate",
                    heartRateAvailabilityReason = "waiting for heart-rate samples"
                ),
                movementFields = StatusMovementFields(
                    exerciseType = "BIKING",
                    activityAtMs = 98_000L
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("biking_hr", state!!.mode)
        assertEquals("Z1 118", state.largeText)
        assertEquals(
            listOf("Biking", "HR 118", "Zone 1", "Target Z2 120-140", "Move up to Z2"),
            state.evidence
        )
        assertTrue(state.minimal)
    }

    @Test
    fun bikingActivityStateUsesZoneTwoCoachingWithoutExerciseType() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 118.0,
                    heartRateAtMs = 99_000L
                ),
                movementFields = StatusMovementFields(
                    activityState = "USER_ACTIVITY_BIKING",
                    activityAtMs = 98_000L
                ),
                stressFields = StatusStressFields(
                    stressScore = 88,
                    stressLevel = "high",
                    stressConfidence = 0.9,
                    stressDisplayable = true,
                    stressAtMs = 99_000L
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("biking_hr", state!!.mode)
        assertEquals("Z1 118", state.largeText)
        assertEquals("Move up to Z2", state.headline)
        assertEquals(
            listOf("Biking", "HR 118", "Zone 1", "Target Z2 120-140", "Move up to Z2"),
            state.evidence
        )
        assertTrue(state.minimal)
    }

    @Test
    fun inferredCyclingMovementUsesZoneTwoSurfaceAndSuppressesStress() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 128.0,
                    heartRateAtMs = 99_000L,
                    heartRateSource = "health_services_passive"
                ),
                movementFields = StatusMovementFields(
                    movementActive = true,
                    movementAtMs = 98_000L,
                    distanceMPerMin = 190.0,
                    distanceMPerMinAtMs = 98_000L,
                    stepsPerMin = 14.0,
                    stepsPerMinAtMs = 98_000L,
                    caloriesMovementRate = CaloriesMovementRate(perMin = 6.0, perMinAtMs = 98_000L),
                    activityState = "USER_ACTIVITY_ACTIVE",
                    activityAtMs = 98_000L
                ),
                stressFields = StatusStressFields(
                    stressScore = 88,
                    stressLevel = "high",
                    stressConfidence = 0.9,
                    stressDisplayable = true,
                    stressShortText = "STR 88!"
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("biking_hr", state!!.mode)
        assertEquals("Z2 128", state.largeText)
        assertEquals("Hold Z2", state.headline)
        assertTrue(state.evidence.contains("Cycling inferred"))
        assertTrue(state.minimal)
    }

    @Test
    fun rateFreshInferredCyclingStillUsesZoneTwoSurfaceAcrossBatteryCadence() {
        val nowMs = 1_000_000L
        val movementSampleAtMs = nowMs - HealthSignalFreshness.MOVEMENT_CONTEXT_MS - 60_000L
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 128.0,
                    heartRateAtMs = nowMs - 1_000L,
                    heartRateSource = "health_services_passive"
                ),
                movementFields = StatusMovementFields(
                    movementActive = true,
                    movementAtMs = movementSampleAtMs,
                    distanceMPerMin = 190.0,
                    distanceMPerMinAtMs = movementSampleAtMs,
                    stepsPerMin = 14.0,
                    stepsPerMinAtMs = movementSampleAtMs,
                    caloriesMovementRate = CaloriesMovementRate(perMin = 6.0, perMinAtMs = movementSampleAtMs)
                ),
                stressFields = StatusStressFields(
                    stressScore = 88,
                    stressLevel = "high",
                    stressConfidence = 0.9,
                    stressDisplayable = true,
                    stressShortText = "STR 88!"
                )
            ),
            nowMs = nowMs
        )

        assertEquals("biking_hr", state!!.mode)
        assertEquals("Z2 128", state.largeText)
        assertEquals("Hold Z2", state.headline)
        assertTrue(state.evidence.contains("Cycling inferred"))
        assertTrue(state.minimal)
    }

    @Test
    fun bikingSuppressesStressTakeover() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 112.0,
                    heartRateAtMs = 99_000L
                ),
                movementFields = StatusMovementFields(
                    exerciseType = "MOUNTAIN_BIKING",
                    activityAtMs = 98_000L
                ),
                stressFields = StatusStressFields(
                    stressScore = 88,
                    stressLevel = "high",
                    stressConfidence = 0.9,
                    stressDisplayable = true,
                    stressShortText = "STR 88!"
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("biking_hr", state!!.mode)
    }

    @Test
    fun nonBikingExerciseUsesHrOnlySurfaceAndSuppressesStressTakeover() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 126.0,
                    heartRateAtMs = 99_000L
                ),
                movementFields = StatusMovementFields(
                    exerciseType = "RUNNING",
                    activityAtMs = 98_000L
                ),
                stressFields = StatusStressFields(
                    stressScore = 88,
                    stressLevel = "high",
                    stressConfidence = 0.9,
                    stressDisplayable = true,
                    stressShortText = "STR 88!"
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("exercise_hr", state!!.mode)
        assertEquals("HR 126", state.largeText)
        assertEquals("Running", state.headline)
        assertTrue(state.minimal)
    }

    @Test
    fun heartRateAttentionEvidenceShowsRecentRiseWithoutMatureBaseline() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 104.0,
                    heartRateAtMs = 99_000L,
                    heartRateSource = "health_services_measure",
                    heartRateAvg5mBpm = 78.0,
                    heartRateSamples5m = 5
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("heart_rate_attention", state!!.mode)
        assertTrue(state.evidence.contains("HR 104 (+26 vs 5m)"))
    }

    @Test
    fun hrvSuppressedEvidenceShowsRecentDropWithoutMatureBaseline() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 16.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.90,
                    hrvAvg5mMs = 45.0,
                    hrvSamples5m = 5
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("hrv_suppressed", state!!.mode)
        assertTrue(state.evidence.contains("HRV 16 (-64% vs 5m)"))
    }

    @Test
    fun bikingWithoutFreshHeartRateStillSuppressesStressHrvAndAgent() {
        val state = DynamicFaceRules.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 12.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.9,
                    hrvBaselineRmssdMs = 50.0,
                    hrvBaselineSamples = 8
                ),
                movementFields = StatusMovementFields(
                    exerciseType = "BIKING",
                    activityAtMs = 98_000L
                ),
                stressFields = StatusStressFields(
                    stressScore = 88,
                    stressLevel = "high",
                    stressConfidence = 0.9,
                    stressDisplayable = true,
                    stressAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload(
                headline = "Bring umbrella",
                message = "Rain starts near the commute.",
                dynamicContext = AgentFaceDynamicContext(mode = "weather", largeText = "RAIN")
            ),
            nowMs = 100_000L
        )

        assertEquals("biking_hr", state!!.mode)
        assertEquals("Z2 --", state.largeText)
        assertEquals("Target Z2 120-140", state.headline)
        assertEquals("HR waiting", state.message)
        assertTrue(state.minimal)
        assertEquals(listOf("Biking", "HR waiting", "Target Z2 120-140"), state.evidence)
    }

    @Test
    fun bikingWithoutFreshHeartRateShowsRawSensorWaitingDiagnostic() {
        val state = DynamicFaceRules.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailabilitySource = "sensor_type_heart_rate",
                    heartRateAvailabilityReason = "waiting for heart-rate samples",
                    heartRateAvailabilityAtMs = 99_000L
                ),
                movementFields = StatusMovementFields(
                    exerciseType = "BIKING",
                    activityAtMs = 98_000L
                ),
                stressFields = StatusStressFields(
                    stressScore = 88,
                    stressLevel = "high",
                    stressConfidence = 0.9,
                    stressDisplayable = true,
                    stressAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload(
                headline = "Bring umbrella",
                message = "Rain starts near the commute.",
                dynamicContext = AgentFaceDynamicContext(mode = "weather", largeText = "RAIN")
            ),
            nowMs = 100_000L
        )

        assertEquals("biking_hr", state!!.mode)
        assertEquals("Z2 --", state.largeText)
        assertEquals(listOf("Biking", "Sensor HR waiting", "Target Z2 120-140"), state.evidence)
    }

    @Test
    fun bikingWithoutFreshHeartRateShowsFreshRejectedHrDiagnostic() {
        val state = DynamicFaceRules.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateRejectedReason = "low_accuracy",
                    heartRateRejectedAtMs = 99_000L
                ),
                movementFields = StatusMovementFields(
                    exerciseType = "BIKING",
                    activityAtMs = 98_000L
                ),
                stressFields = StatusStressFields(
                    stressScore = 88,
                    stressLevel = "high",
                    stressConfidence = 0.9,
                    stressDisplayable = true,
                    stressAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload(
                headline = "Bring umbrella",
                message = "Rain starts near the commute.",
                dynamicContext = AgentFaceDynamicContext(mode = "weather", largeText = "RAIN")
            ),
            nowMs = 100_000L
        )

        assertEquals("biking_hr", state!!.mode)
        assertEquals("Z2 --", state.largeText)
        assertEquals(listOf("Biking", "HR low accuracy", "Target Z2 120-140"), state.evidence)
    }

    @Test
    fun bikingWithoutFreshHeartRateShowsFutureTimestampBeforeRejectedHrDiagnostic() {
        val state = DynamicFaceRules.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 104.0,
                    heartRateAtMs = 105_000L,
                    heartRateSource = "health_services_measure",
                    heartRateRejectedReason = "low_accuracy",
                    heartRateRejectedAtMs = 99_500L
                ),
                movementFields = StatusMovementFields(
                    exerciseType = "BIKING",
                    activityAtMs = 98_000L
                ),
                stressFields = StatusStressFields(
                    stressScore = 88,
                    stressLevel = "high",
                    stressConfidence = 0.9,
                    stressDisplayable = true,
                    stressAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload(
                headline = "Bring umbrella",
                message = "Rain starts near the commute.",
                dynamicContext = AgentFaceDynamicContext(mode = "weather", largeText = "RAIN")
            ),
            nowMs = 100_000L
        )

        assertEquals("biking_hr", state!!.mode)
        assertEquals("Z2 --", state.largeText)
        assertEquals(listOf("Biking", "HR timestamp", "Target Z2 120-140"), state.evidence)
    }

    @Test
    fun bikingWithoutFreshHeartRateShowsReasonlessRejectedHrDiagnostic() {
        val state = DynamicFaceRules.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateRejectedBpm = 158.0,
                    heartRateRejectedAtMs = 99_000L
                ),
                movementFields = StatusMovementFields(
                    exerciseType = "BIKING",
                    activityAtMs = 98_000L
                ),
                stressFields = StatusStressFields(
                    stressScore = 88,
                    stressLevel = "high",
                    stressConfidence = 0.9,
                    stressDisplayable = true,
                    stressAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload(
                headline = "Bring umbrella",
                message = "Rain starts near the commute.",
                dynamicContext = AgentFaceDynamicContext(mode = "weather", largeText = "RAIN")
            ),
            nowMs = 100_000L
        )

        assertEquals("biking_hr", state!!.mode)
        assertEquals("Z2 --", state.largeText)
        assertEquals(listOf("Biking", "HR rejected", "Target Z2 120-140"), state.evidence)
    }

    @Test
    fun bikingWithoutFreshHeartRateShowsAvailabilityDiagnostic() {
        val state = DynamicFaceRules.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = false,
                    heartRateAvailabilitySource = "health_services",
                    heartRateAvailabilityReason = "UNAVAILABLE_DEVICE_OFF_BODY",
                    heartRateAvailabilityAtMs = 99_000L
                ),
                movementFields = StatusMovementFields(
                    exerciseType = "BIKING",
                    activityAtMs = 98_000L
                ),
                stressFields = StatusStressFields(
                    stressScore = 88,
                    stressLevel = "high",
                    stressConfidence = 0.9,
                    stressDisplayable = true,
                    stressAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload(
                headline = "Bring umbrella",
                message = "Rain starts near the commute.",
                dynamicContext = AgentFaceDynamicContext(mode = "weather", largeText = "RAIN")
            ),
            nowMs = 100_000L
        )

        assertEquals("biking_hr", state!!.mode)
        assertEquals("Z2 --", state.largeText)
        assertEquals(listOf("Biking", "HR off wrist", "Target Z2 120-140"), state.evidence)
    }

    @Test
    fun bikingWithoutFreshHeartRateUsesPassiveAvailabilityDiagnostic() {
        val state = DynamicFaceRules.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = false,
                    passiveHeartRateAvailable = false,
                    heartRateAvailabilitySource = "health_services_measure",
                    heartRateAvailabilityReason = "sample accepted",
                    heartRateAvailabilityAtMs = 99_000L
                ),
                movementFields = StatusMovementFields(
                    exerciseType = "BIKING",
                    activityAtMs = 98_000L
                ),
                stressFields = StatusStressFields(
                    stressScore = 88,
                    stressLevel = "high",
                    stressConfidence = 0.9,
                    stressDisplayable = true,
                    stressAtMs = 99_000L
                ),
                healthCapabilityFields = StatusHealthCapabilityFields(
                    passiveHeartRateAvailabilitySource = "health_services_passive",
                    passiveHeartRateAvailabilityReason = "UNAVAILABLE_DEVICE_OFF_BODY",
                    passiveHeartRateAvailabilityAtMs = 99_500L
                )
            ),
            payload = AgentFacePayload(
                headline = "Bring umbrella",
                message = "Rain starts near the commute.",
                dynamicContext = AgentFaceDynamicContext(mode = "weather", largeText = "RAIN")
            ),
            nowMs = 100_000L
        )

        assertEquals("biking_hr", state!!.mode)
        assertEquals("Z2 --", state.largeText)
        assertEquals(listOf("Biking", "HR off wrist", "Target Z2 120-140"), state.evidence)
    }

    @Test
    fun exerciseActivityWithoutFreshHeartRateStillSuppressesStressTakeover() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                movementFields = StatusMovementFields(
                    activityState = "USER_ACTIVITY_EXERCISE",
                    activityAtMs = 98_000L
                ),
                stressFields = StatusStressFields(
                    stressScore = 88,
                    stressLevel = "high",
                    stressConfidence = 0.9,
                    stressDisplayable = true,
                    stressAtMs = 99_000L
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("exercise_hr", state!!.mode)
        assertEquals("HR --", state.largeText)
        assertEquals("Exercise", state.headline)
        assertTrue(state.minimal)
    }

    @Test
    fun staleExerciseContextDoesNotSuppressHeartRateWarning() {
        val nowMs = 100_000L + (7 * 60 * 60 * 1000L)
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 118.0,
                    heartRateAtMs = nowMs - 1_000L
                ),
                movementFields = StatusMovementFields(
                    exerciseType = "BIKING",
                    activityAtMs = 1_000L
                )
            ),
            nowMs = nowMs
        )

        assertEquals("heart_rate_high", state!!.mode)
    }

    @Test
    fun explicitBikingExerciseKeepsLongRideZoneTwoWindow() {
        val nowMs = 2_000_000L
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 118.0,
                    heartRateAtMs = nowMs - 1_000L
                ),
                movementFields = StatusMovementFields(
                    exerciseType = "BIKING",
                    activityState = "USER_ACTIVITY_EXERCISE",
                    activityAtMs = nowMs - HealthSignalFreshness.EXERCISE_CONTEXT_MS - 1_000L
                )
            ),
            nowMs = nowMs
        )

        assertEquals("biking_hr", state!!.mode)
        assertEquals("Z1 118", state.largeText)
        assertTrue(state.evidence.any { it.contains("Biking", ignoreCase = true) })
    }

    @Test
    fun highHeartRateTakesOverWhenNotBiking() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 121.0,
                    heartRateAtMs = 99_000L
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("heart_rate_critical", state!!.mode)
        assertEquals("HR 121", state.largeText)
        assertEquals(1.34f, state.metricScale, 0.001f)
    }

    @Test
    fun highHeartRateAuditKeepsSourceMissingWithoutChangingVisibleEvidence() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 116.0,
                    heartRateAtMs = 99_000L
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("heart_rate_high", state!!.mode)
        assertFalse(state.evidence.contains("HR source missing"))
        assertTrue(state.auditEvidence.contains("HR source missing"))
    }

    @Test
    fun roundedHeartRateDisplayDrivesHighAndCriticalThresholds() {
        val high = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 109.6,
                    heartRateAtMs = 99_000L
                )
            ),
            nowMs = 100_000L
        )
        val critical = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 119.6,
                    heartRateAtMs = 99_000L
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("heart_rate_high", high!!.mode)
        assertEquals("HR 110", high.largeText)
        assertEquals(1.22f, high.metricScale, 0.001f)
        assertEquals("heart_rate_critical", critical!!.mode)
        assertEquals("HR 120", critical.largeText)
        assertEquals(1.34f, critical.metricScale, 0.001f)
    }

    @Test
    fun movementHeartRateModeSuppressesNonExerciseHighHrWarning() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 126.0,
                    heartRateAtMs = 99_000L
                ),
                movementFields = StatusMovementFields(
                    movementActive = true,
                    movementAtMs = 98_000L,
                    stepsPerMin = 48.0,
                    stepsPerMinAtMs = 98_000L
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("movement_hr", state!!.mode)
        assertEquals("HR 126", state.largeText)
        assertEquals("Walking", state.headline)
        assertEquals(94, state.priority)
        assertTrue(state.minimal)
        assertEquals(1.34f, state.metricScale, 0.001f)
        assertTrue(state.evidence.contains("Walking"))
        assertTrue(state.evidence.contains("Steps 48/min"))
    }

    @Test
    fun movementHeartRateModeStartsAtAttentionHeartRate() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 104.0,
                    heartRateAtMs = 99_000L
                ),
                movementFields = StatusMovementFields(
                    movementActive = true,
                    movementAtMs = 98_000L,
                    stepsPerMin = 38.0,
                    stepsPerMinAtMs = 98_000L
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("movement_hr", state!!.mode)
        assertEquals("HR 104", state.largeText)
        assertEquals(64, state.priority)
        assertTrue(state.minimal)
        assertEquals(1.08f, state.metricScale, 0.001f)
    }

    @Test
    fun genericActiveUnknownDoesNotCreateMovementHeartRateFace() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 104.0,
                    heartRateAtMs = 99_000L
                ),
                movementFields = StatusMovementFields(
                    movementActive = true,
                    movementAtMs = 98_000L,
                    distanceMPerMin = 20.0,
                    distanceMPerMinAtMs = 98_000L,
                    caloriesMovementRate = CaloriesMovementRate(perMin = 5.0, perMinAtMs = 98_000L)
                )
            ),
            nowMs = 100_000L
        )

        assertEquals(null, state)
    }

    @Test
    fun freshMovementSuppressesStoredHighStressDynamicTakeover() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                movementFields = StatusMovementFields(
                    movementActive = true,
                    movementAtMs = 100_000L,
                    stepsPerMin = 36.0,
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
            ),
            nowMs = 100_000L
        )

        assertEquals(null, state)
    }

    @Test
    fun priorityEightyAgentBeatsMildMovementHeartRateButLosesAtHighHr() {
        val payload = AgentFacePayload(
            headline = "Bring umbrella",
            message = "Rain starts near the commute.",
            dynamicContext = AgentFaceDynamicContext(
                mode = "weather",
                largeText = "RAIN",
                headline = "Rain by commute",
                message = "Take umbrella before leaving.",
                priority = 80,
                watchFaceLines = listOf("RAIN", "Rain by commute", "Take umbrella")
            )
        )
        fun movingStatus(bpm: Double) = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = bpm,
                heartRateAtMs = 99_000L
            ),
            movementFields = StatusMovementFields(
                movementActive = true,
                movementAtMs = 98_000L,
                stepsPerMin = 38.0,
                stepsPerMinAtMs = 98_000L
            )
        )

        val mildDecision = DynamicFaceRules.arbitrate(movingStatus(104.0), payload, nowMs = 100_000L)
        val highDecision = DynamicFaceRules.arbitrate(movingStatus(110.0), payload, nowMs = 100_000L)

        assertEquals("movement_hr", mildDecision.localState!!.mode)
        assertEquals(64, mildDecision.localState!!.priority)
        assertEquals("agent_weather", mildDecision.selectedState!!.mode)
        assertEquals("movement_hr", highDecision.localState!!.mode)
        assertEquals(90, highDecision.localState!!.priority)
        assertEquals("movement_hr", highDecision.selectedState!!.mode)
    }

    @Test
    fun movementHeartRateModeDoesNotUseCalorieOnlyMovement() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 118.0,
                    heartRateAtMs = 99_000L
                ),
                movementFields = StatusMovementFields(
                    movementActive = true,
                    movementAtMs = 98_000L,
                    caloriesMovementRate = CaloriesMovementRate(
                                        perMin = 6.0,
                                        perMinAtMs = 98_000L
                                    )
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("heart_rate_high", state!!.mode)
        assertEquals("HR 118", state.largeText)
        assertEquals("Heart rate high", state.headline)
        assertFalse(state.minimal)
        assertFalse(state.evidence.contains("Cal 6/min"))
    }

    @Test
    fun movementHeartRateModeIgnoresSummaryOnlyMovementWhenDetailFieldsAreAbsent() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 118.0,
                    heartRateAtMs = 99_000L
                ),
                movementFields = StatusMovementFields(
                    movementActive = true,
                    movementAtMs = 98_000L
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("heart_rate_high", state!!.mode)
        assertEquals("HR 118", state.largeText)
        assertFalse(state.minimal)
    }

    @Test
    fun movementSummaryDoesNotOverrideStaleMovementDetails() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 118.0,
                    heartRateAtMs = 99_000L
                ),
                movementFields = StatusMovementFields(
                    movementActive = true,
                    movementAtMs = 98_000L,
                    stepsPerMin = 48.0,
                    stepsPerMinAtMs = 100_000L - HealthSignalFreshness.MOVEMENT_CONTEXT_MS - 1_000L
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("heart_rate_high", state!!.mode)
        assertTrue(!state.minimal)
    }

    @Test
    fun implausibleMovementRateDoesNotSuppressHighHeartRateWarning() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 118.0,
                    heartRateAtMs = 99_000L
                ),
                movementFields = StatusMovementFields(
                    movementActive = true,
                    movementAtMs = 98_000L,
                    stepsPerMin = HealthMetricsMath.MAX_DAILY_STEPS_PER_MIN + 1.0,
                    stepsPerMinAtMs = 99_000L
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("heart_rate_high", state!!.mode)
        assertTrue(!state.minimal)
    }

    @Test
    fun freshActiveActivityStateWithoutMovementRatesUsesHighHeartRateMode() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 118.0,
                    heartRateAtMs = 99_000L
                ),
                movementFields = StatusMovementFields(
                    activityState = "USER_ACTIVITY_ACTIVE",
                    activityAtMs = 98_000L
                ),
                stressFields = StatusStressFields(
                    stressScore = 84,
                    stressLevel = "high",
                    stressConfidence = 0.86,
                    stressDisplayable = true,
                    stressAtMs = 99_000L
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("heart_rate_high", state!!.mode)
        assertEquals("HR 118", state.largeText)
        assertFalse(state.minimal)
        assertTrue(state.evidence.contains("HR 118"))
    }

    @Test
    fun staleActiveActivityStateDoesNotSuppressHighHeartRateWarning() {
        val nowMs = 500_000L
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 118.0,
                    heartRateAtMs = nowMs - 1_000L
                ),
                movementFields = StatusMovementFields(
                    activityState = "USER_ACTIVITY_ACTIVE",
                    activityAtMs = nowMs - HealthSignalFreshness.MOVEMENT_CONTEXT_MS - 1_000L
                )
            ),
            nowMs = nowMs
        )

        assertEquals("heart_rate_high", state!!.mode)
    }

    @Test
    fun staleStressSingleSignalDriverDoesNotLeakIntoHeartRateWarningEvidence() {
        val nowMs = 500_000L
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 118.0,
                    heartRateAtMs = nowMs - 1_000L
                ),
                stressFields = StatusStressFields(
                    stressScore = 78,
                    stressLevel = "high",
                    stressConfidence = 0.86,
                    stressDisplayable = true,
                    stressAtMs = nowMs - HealthSignalFreshness.STRESS_MS - 1_000L,
                    stressHrOnlyFallback = true,
                    stressDrivers = listOf("hr_only_mature_sustained_signal")
                )
            ),
            nowMs = nowMs
        )

        assertEquals("heart_rate_high", state!!.mode)
        assertFalse(state.evidence.contains("HR-only sustained"))
    }

    @Test
    fun criticalHeartRateStillWarnsDuringMovement() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 150.0,
                    heartRateAtMs = 99_000L
                ),
                movementFields = StatusMovementFields(
                    movementActive = true,
                    movementAtMs = 98_000L,
                    stepsPerMin = 48.0,
                    stepsPerMinAtMs = 98_000L
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("heart_rate_critical", state!!.mode)
    }

    @Test
    fun movementSuppressesHrvSuppressedTakeoverWhenHeartRateIsNotHigh() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 92.0,
                    heartRateAtMs = 99_000L
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 12.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.9,
                    hrvBaselineRmssdMs = 50.0
                ),
                movementFields = StatusMovementFields(
                    movementActive = true,
                    movementAtMs = 98_000L,
                    stepsPerMin = 48.0,
                    stepsPerMinAtMs = 98_000L
                )
            ),
            nowMs = 100_000L
        )

        assertNull(state)
    }

    @Test
    fun displayableHighStressDoesNotInterruptOrdinaryMovementWhenBatteryIsNotLow() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 92.0,
                    heartRateAtMs = 99_000L
                ),
                movementFields = StatusMovementFields(
                    movementActive = true,
                    movementAtMs = 98_000L,
                    stepsPerMin = 42.0,
                    stepsPerMinAtMs = 98_000L
                ),
                stressFields = StatusStressFields(
                    stressScore = 84,
                    stressLevel = "high",
                    stressConfidence = 0.86,
                    stressDisplayable = true,
                    stressAtMs = 99_000L
                )
            ),
            nowMs = 100_000L
        )

        assertNull(state)
    }

    @Test
    fun ordinaryMovementKeepsBatteryDrainAuditOnlyAndSuppressesStress() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 56,
                    batteryCharging = false,
                    batteryDrainPercentPerHour = 17.4
                ),
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 92.0,
                    heartRateAtMs = 99_000L
                ),
                movementFields = StatusMovementFields(
                    movementActive = true,
                    movementAtMs = 98_000L,
                    stepsPerMin = 42.0,
                    stepsPerMinAtMs = 98_000L
                ),
                stressFields = StatusStressFields(
                    stressScore = 84,
                    stressLevel = "high",
                    stressConfidence = 0.86,
                    stressDisplayable = true,
                    stressAtMs = 99_000L
                )
            ),
            nowMs = 100_000L
        )

        assertNull(state)
    }

    @Test
    fun lowBatteryDoesNotCreateLocalWatchfaceTakeover() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 12,
                    batteryCharging = false,
                    batteryDrainPercentPerHour = 9.25
                )
            ),
            nowMs = 100_000L
        )

        assertNull(state)
    }

    @Test
    fun movementSuppressesStressWithoutShowingLowBatteryWarning() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 9,
                    batteryCharging = false,
                    batteryDrainPercentPerHour = 7.5
                ),
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 92.0,
                    heartRateAtMs = 99_000L
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 14.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.9,
                    hrvBaselineRmssdMs = 50.0
                ),
                movementFields = StatusMovementFields(
                    movementActive = true,
                    movementAtMs = 98_000L,
                    stepsPerMin = 38.0,
                    stepsPerMinAtMs = 98_000L
                ),
                stressFields = StatusStressFields(
                    stressScore = 84,
                    stressLevel = "high",
                    stressConfidence = 0.86,
                    stressDisplayable = true,
                    stressAtMs = 99_000L
                )
            ),
            nowMs = 100_000L
        )

        assertNull(state)
    }

    @Test
    fun highBatteryDrainStaysAuditOnlyDuringOrdinaryMovementWhenHeartRateIsCalm() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 54,
                    batteryCharging = false,
                    batteryDrainPercentPerHour = 15.6
                ),
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 92.0,
                    heartRateAtMs = 99_000L
                ),
                movementFields = StatusMovementFields(
                    movementActive = true,
                    movementAtMs = 98_000L,
                    stepsPerMin = 38.0,
                    stepsPerMinAtMs = 98_000L
                )
            ),
            nowMs = 100_000L
        )

        assertNull(state)
    }

    @Test
    fun highBatteryDrainDoesNotCompeteWithAgentContext() {
        val state = DynamicFaceRules.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 56,
                    batteryCharging = false,
                    batteryDrainPercentPerHour = 16.2
                )
            ),
            payload = AgentFacePayload(
                headline = "Rain soon",
                message = "Take umbrella before the commute.",
                mode = "weather",
                priority = "high",
                watchFaceLines = listOf(
                    "Rain soon",
                    "Take umbrella",
                    "Leave in ten"
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("agent_weather", state!!.mode)
        assertEquals("RAIN", state.largeText)
        assertEquals("Rain soon", state.headline)
        assertEquals(70, state.priority)
    }

    @Test
    fun batteryAlertDoesNotOverrideBikingButBeatsMildHeartRateAttentionByPriority() {
        val biking = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 8,
                    batteryDrainPercentPerHour = 18.0
                ),
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 118.0,
                    heartRateAtMs = 99_000L
                ),
                movementFields = StatusMovementFields(
                    exerciseType = "BIKING",
                    activityAtMs = 98_000L
                )
            ),
            nowMs = 100_000L
        )
        val hrAttention = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 8,
                    batteryDrainPercentPerHour = 18.0
                ),
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 104.0,
                    heartRateAtMs = 99_000L
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("biking_hr", biking!!.mode)
        assertEquals("heart_rate_attention", hrAttention!!.mode)
        assertEquals(64, hrAttention.priority)
    }

    @Test
    fun suppressedHrvBeatsLowBatteryBecauseBatteryDoesNotTakeOverCenter() {
        val lowBattery = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 8,
                    batteryDrainPercentPerHour = 18.0
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 16.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.82,
                    hrvBaselineRmssdMs = 50.0
                )
            ),
            nowMs = 100_000L
        )
        val highDrain = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 56,
                    batteryDrainPercentPerHour = 18.0
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 16.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.82,
                    hrvBaselineRmssdMs = 50.0
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("hrv_suppressed", lowBattery!!.mode)
        assertEquals("hrv_suppressed", highDrain!!.mode)
    }

    @Test
    fun batteryLevelNeverCreatesDynamicCenterAlert() {
        assertNull(
            DynamicFaceRules.select(
                ClawHarkStatus(
                    recording = true,
                    pendingChunks = 0,
                    batteryFields = StatusBatteryFields(
                        batteryLevel = 8,
                        batteryCharging = true,
                        batteryDrainPercentPerHour = 18.0
                    )
                ),
                nowMs = 100_000L
            )
        )
        assertNull(
            DynamicFaceRules.select(
                ClawHarkStatus(
                    recording = true,
                    pendingChunks = 0,
                    batteryFields = StatusBatteryFields(
                        batteryLevel = 56,
                        batteryCharging = false,
                        batteryDrainPercentPerHour = Double.NaN
                    )
                ),
                nowMs = 100_000L
            )
        )
    }

    @Test
    fun freshHighStressTakesOverWhenRecent() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                stressFields = StatusStressFields(
                    stressScore = 84,
                    stressLevel = "high",
                    stressConfidence = 0.86,
                    stressDisplayable = true,
                    stressAtMs = 99_000L
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("stress_high", state!!.mode)
        assertEquals("STR 84", state.largeText)
        assertTrue(state.evidence.any { it.startsWith("Stress 84") })
    }

    @Test
    fun freshElevatedStressTakesOverBelowAbsoluteHeartRateAttention() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 94.0,
                    heartRateAtMs = 99_000L,
                    heartRateBaselineBpm = 72.0
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 42.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.90,
                    hrvBaselineRmssdMs = 54.0,
                    hrvBaselineSamples = 8
                ),
                stressFields = StatusStressFields(
                    stressScore = 64,
                    stressLevel = "elevated",
                    stressConfidence = 0.72,
                    stressDisplayable = true,
                    stressAtMs = 99_000L,
                    stressHeartRateScore = 60.0,
                    stressHrvScore = 68.0,
                    stressHeartRateWeight = 0.34,
                    stressHrvWeight = 0.54,
                    stressDrivers = listOf(
                                        "hr_above_baseline_22bpm",
                                        "hrv_below_baseline_22pct"
                                    )
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("stress_elevated", state!!.mode)
        assertEquals("STR 64", state.largeText)
        assertEquals(67, state.priority)
        assertEquals("HRV stress rising", state.headline)
        assertEquals("Stress 64 elevated", state.evidence[0])
        assertEquals("Conf 72%", state.evidence[1])
        assertTrue(state.evidence.contains("HRV 42 (-22%)"))
        assertTrue(state.evidence.contains("HR 94 (+22 vs base)"))
    }

    @Test
    fun suppressedHrvBeatsElevatedStressByPriority() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 16.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.90,
                    hrvBaselineRmssdMs = 54.0,
                    hrvBaselineSamples = 8
                ),
                stressFields = StatusStressFields(
                    stressScore = 64,
                    stressLevel = "elevated",
                    stressConfidence = 0.72,
                    stressDisplayable = true,
                    stressAtMs = 99_000L,
                    stressHrvScore = 68.0,
                    stressHrvWeight = 0.54,
                    stressDrivers = listOf("hrv_below_baseline_70pct")
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("hrv_suppressed", state!!.mode)
        assertEquals(68, state.priority)
    }

    @Test
    fun stressTakeoverEvidenceStartsWithStressBeforeVitals() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 104.0,
                    heartRateAtMs = 99_000L,
                    heartRateBaselineBpm = 72.0,
                    heartRateAvg1mBpm = 106.0,
                    heartRateSamples5m = 5,
                    heartRateTrendBpmPerMin = 4.6
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 22.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.86,
                    hrvBaselineRmssdMs = 55.0,
                    hrvAvg5mMs = 28.0,
                    hrvSamples5m = 5,
                    hrvTrendMsPerMin = -4.2
                ),
                stressFields = StatusStressFields(
                    stressScore = 84,
                    stressLevel = "high",
                    stressConfidence = 0.86,
                    stressDisplayable = true,
                    stressAtMs = 99_000L,
                    stressHeartRateScore = 82.0,
                    stressHrvScore = 96.0,
                    stressHeartRateWeight = 0.34,
                    stressHrvWeight = 0.54,
                    stressSignalAlignment = "aligned_high",
                    stressSignalConfidenceAdjustment = 0.04,
                    stressDrivers = listOf(
                                        "hr_above_baseline_32bpm",
                                        "hr_1m_avg_106bpm",
                                        "hrv_below_baseline_60pct",
                                        "hrv_trend_down_4ms_per_min"
                                    )
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("stress_high", state!!.mode)
        assertEquals("HRV stress likely", state.headline)
        assertTrue(state.message.contains("Recovery signal"))
        assertEquals("Stress 84 high", state.evidence[0])
        assertEquals("Conf 86% agree", state.evidence[1])
        assertEquals("HRV 22 (-60%, -4/min)", state.evidence[2])
        assertEquals("HR 104 (+32 vs base, +5/min)", state.evidence[3])
        assertEquals(4, state.evidence.size)
    }

    @Test
    fun stressTakeoverEvidenceCallsOutMixedHrHrvSignals() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 78.0,
                    heartRateAtMs = 99_000L,
                    heartRateBaselineBpm = 70.0
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 18.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.9,
                    hrvBaselineRmssdMs = 54.0,
                    hrvBaselineSamples = 8
                ),
                stressFields = StatusStressFields(
                    stressScore = 76,
                    stressLevel = "high",
                    stressConfidence = 0.64,
                    stressDisplayable = true,
                    stressAtMs = 99_000L,
                    stressHrvScore = 92.0,
                    stressHeartRateScore = 36.0,
                    stressSignalAlignment = "mixed_hrv_high",
                    stressSignalConfidenceAdjustment = -0.08,
                    stressDrivers = listOf(
                                        "hrv_below_baseline_67pct",
                                        "stress_signals_mixed_hrv_high"
                                    )
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("stress_mixed_hrv_high", state!!.mode)
        assertEquals("HRV MIX", state.largeText)
        assertEquals(83, state.priority)
        assertEquals("high stress with mixed HR/HRV evidence", state.priorityReason)
        assertEquals("HRV strain, HR calm", state.headline)
        assertTrue(state.message.contains("heart rate does not agree"))
        assertEquals("Stress 76 high", state.evidence[0])
        assertEquals("Conf 64% HRV mix", state.evidence[1])
        assertTrue(state.evidence.any { it.startsWith("HRV 18") })
    }

    @Test
    fun elevatedMixedStressStaysCautionPriority() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 78.0,
                    heartRateAtMs = 99_000L,
                    heartRateBaselineBpm = 70.0
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 24.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.9,
                    hrvBaselineRmssdMs = 54.0,
                    hrvBaselineSamples = 8
                ),
                stressFields = StatusStressFields(
                    stressScore = 64,
                    stressLevel = "elevated",
                    stressConfidence = 0.64,
                    stressDisplayable = true,
                    stressAtMs = 99_000L,
                    stressHrvScore = 78.0,
                    stressHeartRateScore = 36.0,
                    stressSignalAlignment = "mixed_hrv_high",
                    stressSignalConfidenceAdjustment = -0.08,
                    stressDrivers = listOf(
                                        "hrv_below_baseline_56pct",
                                        "stress_signals_mixed_hrv_high"
                                    )
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("stress_mixed_hrv_high", state!!.mode)
        assertEquals("HRV MIX", state.largeText)
        assertEquals(72, state.priority)
        assertNull(state.priorityReason)
        assertEquals("HRV strain rising", state.headline)
    }

    @Test
    fun explicitTimeSkewedStressBlockerDoesNotTriggerStressTakeover() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 100.0,
                    heartRateAtMs = 99_000L,
                    heartRateBaselineBpm = 70.0
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 18.0,
                    hrvAtMs = 8_000L,
                    hrvQuality = 0.9,
                    hrvBaselineRmssdMs = 54.0,
                    hrvBaselineSamples = 8
                ),
                stressFields = StatusStressFields(
                    stressScore = 78,
                    stressLevel = "high",
                    stressConfidence = 0.73,
                    stressDisplayable = true,
                    stressAtMs = 99_000L,
                    stressHrvScore = 92.0,
                    stressHeartRateScore = 84.0,
                    stressSignalAlignment = "time_skewed",
                    stressSignalConfidenceAdjustment = -0.04,
                    stressDisplayBlockers = listOf("stress_signals_time_skewed"),
                    stressDrivers = listOf(
                                        "hr_above_baseline_30bpm",
                                        "hrv_below_baseline_67pct",
                                        "stress_signals_time_skewed"
                                    )
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("heart_rate_attention", state!!.mode)
        assertEquals("HR 100", state.largeText)
        assertEquals("Heart rate up", state.headline)
        assertTrue(state.evidence.any { it.startsWith("HR 100") })
    }

    @Test
    fun stressTakeoverHeadlineCallsOutMixedHrHighSignal() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 108.0,
                    heartRateAtMs = 99_000L,
                    heartRateBaselineBpm = 70.0
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 58.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.9,
                    hrvBaselineRmssdMs = 54.0,
                    hrvBaselineSamples = 8
                ),
                stressFields = StatusStressFields(
                    stressScore = 76,
                    stressLevel = "high",
                    stressConfidence = 0.64,
                    stressDisplayable = true,
                    stressAtMs = 99_000L,
                    stressHeartRateScore = 92.0,
                    stressHrvScore = 32.0,
                    stressSignalAlignment = "mixed_hr_high",
                    stressSignalConfidenceAdjustment = -0.08,
                    stressDrivers = listOf(
                                        "hr_above_baseline_38bpm",
                                        "stress_signals_mixed_hr_high"
                                    )
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("stress_mixed_hr_high", state!!.mode)
        assertEquals("HR MIX", state.largeText)
        assertEquals(83, state.priority)
        assertEquals("high stress with mixed HR/HRV evidence", state.priorityReason)
        assertEquals("HR up, HRV calm", state.headline)
        assertTrue(state.message.contains("HRV does not agree"))
        assertEquals("Conf 64% HR mix", state.evidence[1])
    }

    @Test
    fun hrOnlyStressTakeoverNamesHeartRateDriver() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 104.0,
                    heartRateAtMs = 99_000L,
                    heartRateBaselineBpm = 70.0,
                    heartRateAvg1mBpm = 102.0,
                    heartRateSamples5m = 5
                ),
                stressFields = StatusStressFields(
                    stressScore = 78,
                    stressLevel = "high",
                    stressConfidence = 0.58,
                    stressDisplayable = true,
                    stressAtMs = 99_000L,
                    stressHeartRateScore = 86.0,
                    stressHeartRateWeight = 0.4,
                    stressHrvWeight = 0.0,
                    stressHrOnlyFallback = true,
                    stressDrivers = listOf(
                                        "hr_above_baseline_34bpm",
                                        "hr_1m_avg_102bpm",
                                        "hrv_unavailable"
                                    )
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("stress_high", state!!.mode)
        assertEquals("HR stress likely", state.headline)
        assertTrue(state.message.contains("without movement context"))
        assertTrue(state.evidence.contains("HR-only sustained"))
    }

    @Test
    fun stressTakeoverUsesValidatedScoreLevelInsteadOfMalformedBridgeLevel() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 104.0,
                    heartRateAtMs = 99_000L,
                    heartRateBaselineBpm = 70.0,
                    heartRateAvg1mBpm = 102.0,
                    heartRateSamples5m = 5
                ),
                stressFields = StatusStressFields(
                    stressScore = 78,
                    stressLevel = "low",
                    stressConfidence = 0.58,
                    stressDisplayable = true,
                    stressAtMs = 99_000L,
                    stressHeartRateScore = 86.0,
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

        assertEquals("stress_high", state!!.mode)
        assertEquals("HR stress likely", state.headline)
        assertEquals("Stress 78 high", state.evidence[0])
        assertFalse(state.evidence.contains("Stress 78 low"))
    }

    @Test
    fun hrOnlyStressTakeoverKeepsSourceLabelEvenWithFreshHrvEvidence() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 104.0,
                    heartRateAtMs = 99_000L,
                    heartRateBaselineBpm = 70.0,
                    heartRateAvg1mBpm = 102.0,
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

        val evidence = state!!.evidence
        assertEquals("stress_high", state.mode)
        assertEquals("HR stress likely", state.headline)
        assertTrue(evidence.any { it.startsWith("HR 104") })
        assertTrue(evidence.any { it.startsWith("HRV 58") })
        assertTrue(evidence.contains("HR-only sustained"))
        assertTrue(evidence.indexOf("HR-only sustained") > evidence.indexOfFirst { it.startsWith("HR 104") })
        assertTrue(evidence.indexOf("HR-only sustained") > evidence.indexOfFirst { it.startsWith("HRV 58") })
    }

    @Test
    fun hrvOnlyStressTakeoverNamesRecoveryDriverAndEvidence() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 18.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.92,
                    hrvBaselineRmssdMs = 54.0,
                    hrvBaselineSamples = 8,
                    hrvAvg5mMs = 24.0,
                    hrvTrendMsPerMin = -4.2
                ),
                stressFields = StatusStressFields(
                    stressScore = 86,
                    stressLevel = "high",
                    stressConfidence = 0.58,
                    stressDisplayable = true,
                    stressAtMs = 99_000L,
                    stressHrvScore = 96.0,
                    stressHeartRateWeight = 0.0,
                    stressHrvWeight = 0.55,
                    stressHrvOnlyFallback = true,
                    stressDrivers = listOf(
                                        "hrv_below_baseline_67pct",
                                        "hrv_5m_avg_24ms",
                                        "hrv_only_mature_sustained_signal",
                                        "hr_unavailable"
                                    )
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("stress_high", state!!.mode)
        assertEquals("HRV stress likely", state.headline)
        assertTrue(state.message.contains("Recovery signal"))
        assertEquals("Stress 86 high", state.evidence[0])
        assertEquals("Conf 58%", state.evidence[1])
        assertTrue(state.evidence.contains("HRV-only sustained"))
        assertTrue(state.evidence.any { it.startsWith("HRV 18") })
    }

    @Test
    fun hrvOnlyStressTakeoverKeepsSourceLabelEvenWithFreshHeartRateEvidence() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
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
                    hrvBaselineRmssdMs = 54.0,
                    hrvBaselineSamples = 8,
                    hrvAvg5mMs = 24.0,
                    hrvTrendMsPerMin = -4.2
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
            ),
            nowMs = 100_000L
        )

        val evidence = state!!.evidence
        assertEquals("stress_high", state.mode)
        assertEquals("HRV stress likely", state.headline)
        assertTrue(evidence.any { it.startsWith("HRV 18") })
        assertTrue(evidence.any { it.startsWith("HR 78") })
        assertTrue(evidence.contains("HRV-only sustained"))
        assertTrue(evidence.indexOf("HRV-only sustained") > evidence.indexOfFirst { it.startsWith("HRV 18") })
        assertTrue(evidence.indexOf("HRV-only sustained") > evidence.indexOfFirst { it.startsWith("HR 78") })
    }

    @Test
    fun hrvOnlyStressTakeoverUsesFallbackFlagWhenDriverListIsPartial() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 18.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.92,
                    hrvBaselineRmssdMs = 54.0,
                    hrvBaselineSamples = 8,
                    hrvAvg5mMs = 24.0,
                    hrvTrendMsPerMin = -4.2
                ),
                stressFields = StatusStressFields(
                    stressScore = 86,
                    stressLevel = "high",
                    stressConfidence = 0.58,
                    stressDisplayable = true,
                    stressAtMs = 99_000L,
                    stressHrvScore = 96.0,
                    stressHeartRateWeight = 0.0,
                    stressHrvWeight = 0.55,
                    stressHrvOnlyFallback = true,
                    stressDrivers = listOf(
                                        "hrv_below_baseline_67pct",
                                        "hrv_5m_avg_24ms",
                                        "hr_unavailable"
                                    )
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("stress_high", state!!.mode)
        assertEquals("HRV stress likely", state.headline)
        assertTrue(state.evidence.contains("HRV-only sustained"))
    }

    @Test
    fun unsustainedSingleSignalStressDoesNotTriggerDynamicStressTakeover() {
        val hrOnlyState = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 96.0,
                    heartRateAtMs = 99_000L,
                    heartRateBaselineBpm = 70.0,
                    heartRateSamples5m = 1
                ),
                stressFields = StatusStressFields(
                    stressScore = 82,
                    stressLevel = "high",
                    stressConfidence = 0.86,
                    stressDisplayable = true,
                    stressAtMs = 99_000L,
                    stressHrOnlyFallback = true,
                    stressDrivers = listOf(
                                        "hr_above_baseline_26bpm",
                                        "hr_only_not_sustained",
                                        "hrv_unavailable"
                                    )
                )
            ),
            nowMs = 100_000L
        )
        val hrvOnlyState = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 42.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.92,
                    hrvBaselineRmssdMs = 54.0,
                    hrvBaselineSamples = 8,
                    hrvSamples5m = 1
                ),
                stressFields = StatusStressFields(
                    stressScore = 84,
                    stressLevel = "high",
                    stressConfidence = 0.86,
                    stressDisplayable = true,
                    stressAtMs = 99_000L,
                    stressHrvOnlyFallback = true,
                    stressDrivers = listOf(
                                        "hrv_below_baseline_22pct",
                                        "hrv_only_not_sustained",
                                        "hr_unavailable"
                                    )
                )
            ),
            nowMs = 100_000L
        )

        assertNull(hrOnlyState)
        assertNull(hrvOnlyState)
    }

    @Test
    fun explicitStressDisplayableFalseDoesNotTriggerDynamicMode() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                stressFields = StatusStressFields(
                    stressScore = 84,
                    stressLevel = "high",
                    stressConfidence = 0.86,
                    stressDisplayable = false,
                    stressAtMs = 99_000L
                )
            ),
            nowMs = 100_000L
        )

        assertNull(state)
    }

    @Test
    fun staleStressDoesNotTriggerDynamicMode() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                stressFields = StatusStressFields(
                    stressScore = 92,
                    stressLevel = "high",
                    stressConfidence = 0.9,
                    stressAtMs = 1_000L
                )
            ),
            nowMs = 500_000L
        )

        assertNull(state)
    }

    @Test
    fun futureStressTimestampDoesNotTriggerDynamicMode() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                stressFields = StatusStressFields(
                    stressScore = 92,
                    stressLevel = "high",
                    stressConfidence = 0.9,
                    stressAtMs = 600_000L
                )
            ),
            nowMs = 500_000L
        )

        assertNull(state)
    }

    @Test
    fun heartRateWarningDoesNotShowStaleStressEvidence() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 121.0,
                    heartRateAtMs = 499_000L
                ),
                stressFields = StatusStressFields(
                    stressScore = 92,
                    stressLevel = "high",
                    stressConfidence = 0.9,
                    stressAtMs = 1_000L
                )
            ),
            nowMs = 500_000L
        )

        assertEquals("heart_rate_critical", state!!.mode)
        assertFalse(state.evidence.any { it.startsWith("Stress") })
    }

    @Test
    fun staleHeartRateDoesNotTriggerDynamicMode() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 121.0,
                    heartRateAtMs = 1_000L
                )
            ),
            nowMs = 500_000L
        )

        assertNull(state)
    }

    @Test
    fun unavailableHeartRateDoesNotTriggerDynamicModeEvenWhenTimestampIsFresh() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = false,
                    heartRateBpm = 150.0,
                    heartRateAtMs = 499_000L
                )
            ),
            nowMs = 500_000L
        )

        assertNull(state)
    }

    @Test
    fun impossibleHeartRateDoesNotTriggerDynamicModeEvenWhenTimestampIsFresh() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 500.0,
                    heartRateAtMs = 499_000L
                )
            ),
            nowMs = 500_000L
        )

        assertNull(state)
    }

    @Test
    fun missingHeartRateAvailabilityDoesNotTriggerDynamicModeEvenWhenTimestampIsFresh() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateBpm = 150.0,
                    heartRateAtMs = 499_000L
                )
            ),
            nowMs = 500_000L
        )

        assertNull(state)
    }

    @Test
    fun missingHeartRateTimestampDoesNotTriggerDynamicMode() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 130.0
                )
            ),
            nowMs = 500_000L
        )

        assertNull(state)
    }

    @Test
    fun futureHeartRateTimestampDoesNotTriggerDynamicMode() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 130.0,
                    heartRateAtMs = 600_000L
                )
            ),
            nowMs = 500_000L
        )

        assertNull(state)
    }

    @Test
    fun highQualitySuppressedHrvCanTakeOver() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 16.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.82,
                    hrvBaselineRmssdMs = 50.0
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("hrv_suppressed", state!!.mode)
        assertEquals("HRV 16", state.largeText)
        assertEquals("HRV very low", state.headline)
    }

    @Test
    fun hrvSuppressedEvidenceStartsWithHrvBeforeMildHeartRate() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 104.0,
                    heartRateAtMs = 99_000L,
                    heartRateBaselineBpm = 72.0,
                    heartRateAvg1mBpm = 106.0,
                    heartRateTrendBpmPerMin = 4.6,
                    heartRateSamples1m = 3,
                    heartRateSamples5m = 8
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 16.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.82,
                    hrvBaselineRmssdMs = 50.0,
                    hrvAvg5mMs = 21.0,
                    hrvTrendMsPerMin = -3.7,
                    hrvSamples5m = 6
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("hrv_suppressed", state!!.mode)
        assertEquals("HRV 16 (-68%)", state.evidence[0])
        assertTrue(state.evidence.contains("HRV 5m 21"))
        assertTrue(state.evidence.contains("HRV -3/min"))
        assertTrue(state.evidence.contains("HRV q 82%"))
        assertFalse(state.evidence.any { it.startsWith("HR 104") })
        assertEquals(4, state.evidence.size)
    }

    @Test
    fun matureHrvBaselineDropCanTakeOverWhenNotAbsoluteLow() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 28.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.82,
                    hrvBaselineRmssdMs = 60.0,
                    hrvBaselineSamples = 8,
                    hrvAvg1mMs = 34.0,
                    hrvSamples1m = 2
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("hrv_suppressed", state!!.mode)
        assertEquals("Recovery signal low", state.headline)
    }

    @Test
    fun matureHrvBaselineDropNeedsRollingConfirmationWhenNotAbsoluteLow() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 28.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.82,
                    hrvBaselineRmssdMs = 60.0,
                    hrvBaselineSamples = 8
                )
            ),
            nowMs = 100_000L
        )

        assertNull(state)
    }

    @Test
    fun immatureHrvBaselineDropDoesNotTakeOverWhenNotAbsoluteLow() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 28.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.82,
                    hrvBaselineRmssdMs = 60.0,
                    hrvBaselineSamples = 1
                )
            ),
            nowMs = 100_000L
        )

        assertNull(state)
    }

    @Test
    fun strongRecentHrvDropCanTakeOverBeforeMatureBaseline() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 45.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.90,
                    hrvAvg5mMs = 100.0,
                    hrvSamples5m = 5
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("hrv_recent_drop", state!!.mode)
        assertEquals("HRV 45", state.largeText)
        assertEquals("HRV dropped", state.headline)
        assertEquals("HRV 45 (-55% vs 5m)", state.evidence.first())
    }

    @Test
    fun combinedRecentHeartRateRiseAndHrvDropTakeOverAsStrainSignal() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 96.0,
                    heartRateAtMs = 99_000L,
                    heartRateAvg1mBpm = 94.0,
                    heartRateAvg5mBpm = 68.0,
                    heartRateSamples1m = 3,
                    heartRateSamples5m = 5
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 42.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.90,
                    hrvAvg5mMs = 84.0,
                    hrvSamples5m = 5
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("hr_hrv_strain", state!!.mode)
        assertEquals(72, state.priority)
        assertEquals("STRAIN", state.largeText)
        assertEquals("HR up + HRV down", state.headline)
        assertEquals(
            listOf(
                "HR 96 (+28 vs 5m)",
                "HRV 42 (-50% vs 5m)",
                "HR 5m 68",
                "HRV 5m 84"
            ),
            state.evidence
        )
        assertTrue(state.auditEvidence.contains("HRV q 90%"))
        assertTrue(state.auditEvidence.contains("HR 1m 94"))
        assertTrue(state.auditEvidence.contains("HR/HRV sync 0s"))
    }

    @Test
    fun combinedRecentStrainRequiresFreshHrAndHrvSamples() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 96.0,
                heartRateAtMs = 99_000L,
                heartRateAvg1mBpm = 94.0,
                heartRateAvg5mBpm = 68.0,
                heartRateSamples1m = 3,
                heartRateSamples5m = 5
            ),
            hrvFields = StatusHrvFields(
                hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
                hrvRmssdMs = 42.0,
                hrvAtMs = 99_000L,
                hrvQuality = 0.90,
                hrvAvg5mMs = 84.0,
                hrvSamples5m = 5
            )
        )

        assertEquals(28.0, status.heartRateRecentRiseBpm!!, 0.001)
        assertEquals(50.0, status.hrvRecentDropPct!!, 0.001)

        assertNull(DynamicFaceRules.select(status, nowMs = 500_000L))
    }

    @Test
    fun combinedRecentStrainDoesNotInterruptMovementContext() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 96.0,
                    heartRateAtMs = 99_000L,
                    heartRateAvg1mBpm = 94.0,
                    heartRateAvg5mBpm = 68.0,
                    heartRateSamples1m = 3,
                    heartRateSamples5m = 5
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 42.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.90,
                    hrvAvg5mMs = 84.0,
                    hrvSamples5m = 5
                ),
                movementFields = StatusMovementFields(
                    stepsPerMin = 48.0,
                    stepsPerMinAtMs = 99_000L
                )
            ),
            nowMs = 100_000L
        )

        assertNull(state)
    }

    @Test
    fun combinedRecentStrainRequiresHrAndHrvSamplesToBeTimeAligned() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 96.0,
                    heartRateAtMs = 99_000L,
                    heartRateAvg1mBpm = 94.0,
                    heartRateAvg5mBpm = 68.0,
                    heartRateSamples1m = 3,
                    heartRateSamples5m = 5
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 42.0,
                    hrvAtMs = 53_000L,
                    hrvQuality = 0.90,
                    hrvAvg5mMs = 84.0,
                    hrvSamples5m = 5
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("hrv_recent_drop", state!!.mode)
        assertEquals("HRV 42", state.largeText)
        assertFalse(state.evidence.any { it.contains("HR 96 (+28") })
    }

    @Test
    fun combinedRecentStrainYieldsToBaselineModelWhenBothBaselinesAreMature() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 96.0,
                    heartRateAtMs = 99_000L,
                    heartRateBaselineBpm = 90.0,
                    heartRateBaselineSamples = 12,
                    heartRateAvg1mBpm = 94.0,
                    heartRateAvg5mBpm = 68.0,
                    heartRateSamples1m = 3,
                    heartRateSamples5m = 5
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 42.0,
                    hrvAtMs = 99_000L,
                    hrvBaselineRmssdMs = 60.0,
                    hrvBaselineSamples = 12,
                    hrvQuality = 0.90,
                    hrvAvg5mMs = 84.0,
                    hrvSamples5m = 5
                )
            ),
            nowMs = 100_000L
        )

        assertNull(state)
    }

    @Test
    fun recentHrvDropDoesNotInterruptMovementContext() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 45.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.90,
                    hrvAvg5mMs = 100.0,
                    hrvSamples5m = 5
                ),
                movementFields = StatusMovementFields(
                    stepsPerMin = 80.0,
                    stepsPerMinAtMs = 99_000L
                )
            ),
            nowMs = 100_000L
        )

        assertNull(state)
    }

    @Test
    fun attentionHeartRateTakesOverWhenNoStrongerHealthModeExists() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 104.0,
                    heartRateAtMs = 99_000L,
                    heartRateBaselineBpm = 72.0
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("heart_rate_attention", state!!.mode)
        assertEquals("HR 104", state.largeText)
        assertEquals("Heart rate up", state.headline)
        assertEquals(1.08f, state.metricScale, 0.001f)
    }

    @Test
    fun strongRecentHeartRateRiseCanTakeOverBeforeAbsoluteAttention() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 96.0,
                    heartRateAtMs = 99_000L,
                    heartRateAvg1mBpm = 94.0,
                    heartRateAvg5mBpm = 68.0,
                    heartRateSamples1m = 3,
                    heartRateSamples5m = 5
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("heart_rate_rising", state!!.mode)
        assertEquals("HR 96", state.largeText)
        assertEquals("HR rising fast", state.headline)
        assertEquals("HR 96 (+28 vs 5m)", state.evidence.first())
        assertTrue(state.evidence.contains("5m 68"))
    }

    @Test
    fun recentHeartRateRiseDoesNotInterruptMovementContext() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 96.0,
                    heartRateAtMs = 99_000L,
                    heartRateAvg5mBpm = 68.0,
                    heartRateSamples5m = 5
                ),
                movementFields = StatusMovementFields(
                    stepsPerMin = 48.0,
                    stepsPerMinAtMs = 99_000L
                )
            ),
            nowMs = 100_000L
        )

        assertNull(state)
    }

    @Test
    fun suppressedHrvBeatsMildHeartRateAttention() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 104.0,
                    heartRateAtMs = 99_000L
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 16.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.82,
                    hrvBaselineRmssdMs = 50.0
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("hrv_suppressed", state!!.mode)
    }

    @Test
    fun lowQualityHrvDoesNotTakeOverByItself() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 12.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.20,
                    hrvBaselineRmssdMs = 50.0
                )
            ),
            nowMs = 100_000L
        )

        assertNull(state)
    }

    @Test
    fun missingQualityHrvDoesNotTakeOverByItself() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 12.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = null,
                    hrvBaselineRmssdMs = 50.0,
                    hrvBaselineSamples = 8
                )
            ),
            nowMs = 100_000L
        )

        assertNull(state)
    }

    @Test
    fun invalidHrvQualityDoesNotTakeOverByItself() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 12.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 1.2,
                    hrvBaselineRmssdMs = 50.0,
                    hrvBaselineSamples = 8
                )
            ),
            nowMs = 100_000L
        )

        assertNull(state)
    }

    @Test
    fun missingHrvAvailabilityDoesNotTriggerDynamicModeEvenWhenTimestampIsFresh() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                hrvFields = StatusHrvFields(
                    hrvRmssdMs = 12.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.95,
                    hrvBaselineRmssdMs = 50.0,
                    hrvBaselineSamples = 8
                )
            ),
            nowMs = 100_000L
        )

        assertNull(state)
    }

    @Test
    fun hrvUnavailableDoesNotTakeOverEvenWithFreshSuppressedRmssd() {
        val state = DynamicFaceRules.select(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                hrvFields = StatusHrvFields(
                    hrvRmssdMs = 12.0,
                    hrvAtMs = 99_000L,
                    hrvAvailable = false,
                    hrvQuality = 0.95,
                    hrvBaselineRmssdMs = 50.0,
                    hrvBaselineSamples = 8
                )
            ),
            nowMs = 100_000L
        )

        assertNull(state)
    }

    @Test
    fun highPriorityRainPayloadCanTakeOverWhenHealthIsNormal() {
        val state = DynamicFaceRules.select(
            status = ClawHarkStatus(recording = true, pendingChunks = 0),
            payload = AgentFacePayload(
                headline = "Bring umbrella",
                message = "Rain is likely when leaving for work.",
                mode = "weather",
                priority = "normal",
                items = listOf(AgentFaceItem("Rain starts near commute", "weather"))
            ),
            nowMs = 100_000L
        )

        assertEquals("agent_weather", state!!.mode)
        assertEquals("RAIN", state.largeText)
        assertEquals("Bring umbrella", state.headline)
        assertEquals("Rain is likely when leaving for work.", state.message)
        assertEquals(listOf("weather: Rain starts near commute"), state.evidence)
    }

    @Test
    fun legacyRootWeatherPayloadCanUseDriveWatchfaceLinesForEvidence() {
        val state = DynamicFaceRules.select(
            status = ClawHarkStatus(recording = true, pendingChunks = 0),
            payload = AgentFacePayload(
                headline = "Bring umbrella",
                message = "Rain expected.",
                mode = "weather",
                priority = "80",
                watchFaceLines = listOf(
                    "Rain starts at 08:10",
                    "Take umbrella",
                    "Train 07:52"
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("agent_weather", state!!.mode)
        assertEquals("RAIN", state.largeText)
        assertEquals(80, state.priority)
        assertEquals(
            listOf("Rain starts at 08:10", "Take umbrella", "Train 07:52"),
            state.evidence
        )
    }

    @Test
    fun legacyRootUrgentCommutePayloadUsesPriorityScale() {
        val state = DynamicFaceRules.select(
            status = ClawHarkStatus(recording = true, pendingChunks = 0),
            payload = AgentFacePayload(
                headline = "Leave now",
                message = "Commute window starts soon.",
                mode = "commute",
                priority = "urgent",
                items = listOf(
                    AgentFaceItem("Platform 2", "train"),
                    AgentFaceItem("North entrance", "train")
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("agent_commute", state!!.mode)
        assertEquals("LEAVE NOW", state.largeText)
        assertEquals(90, state.priority)
        assertEquals("agent", state.prioritySource)
    }

    @Test
    fun legacyRootNormalCommutePayloadDoesNotInterrupt() {
        val state = DynamicFaceRules.select(
            status = ClawHarkStatus(recording = true, pendingChunks = 0),
            payload = AgentFacePayload(
                headline = "Leave later",
                message = "Commute window is still normal.",
                mode = "commute",
                priority = "normal",
                items = listOf(
                    AgentFaceItem("Platform 2", "train"),
                    AgentFaceItem("North entrance", "train")
                )
            ),
            nowMs = 100_000L
        )

        assertNull(state)
    }

    @Test
    fun legacyRootBackgroundWeatherPayloadStaysNormalDriveInsteadOfTakeover() {
        val decision = WatchFaceDecisionSelector.select(
            status = ClawHarkStatus(recording = true, pendingChunks = 0),
            payload = AgentFacePayload(
                headline = "Weather note",
                message = "Rain is possible later.",
                mode = "weather",
                priority = "background",
                watchFaceLines = listOf(
                    "Weather note",
                    "Rain possible later",
                    "No action yet"
                )
            ),
            nowMs = 100_000L
        )

        assertNull(decision.dynamicCandidate)
        assertNull(decision.selectedDynamicFace)
        assertEquals("agent_drive", decision.presentation.mode)
        assertEquals(
            listOf("Weather note", "Rain possible later", "No action yet"),
            WatchFaceCenterText.lines(decision.presentation)
        )
    }

    @Test
    fun legacyRootNumericWeatherPriorityCanBeatMildHeartRateAttention() {
        val state = DynamicFaceRules.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 101.0,
                    heartRateAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload(
                headline = "Bring umbrella",
                message = "Rain starts near commute.",
                mode = "weather",
                priority = "80",
                items = listOf(AgentFaceItem("Leave by 07:40", "commute"))
            ),
            nowMs = 100_000L
        )

        assertEquals("agent_weather", state!!.mode)
        assertEquals(80, state.priority)
    }

    @Test
    fun legacyRootWeatherPriorityDecaysSoFreshMildHeartRateCanWin() {
        val state = DynamicFaceRules.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 101.0,
                    heartRateAtMs = 8_399_000L
                )
            ),
            payload = AgentFacePayload(
                headline = "Bring umbrella",
                message = "Rain starts near commute.",
                mode = "weather",
                priority = "80",
                updatedAtMs = 0L,
                items = listOf(AgentFaceItem("Leave by 07:40", "commute"))
            ),
            nowMs = 8_400_000L
        )

        assertEquals("heart_rate_attention", state!!.mode)
        assertEquals("HR 101", state.largeText)
        assertEquals(64, state.priority)
    }

    @Test
    fun legacyRootWeatherFreshnessOverrideKeepsHourlyContextCompetitive() {
        val state = DynamicFaceRules.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 101.0,
                    heartRateAtMs = 8_399_000L
                )
            ),
            payload = AgentFacePayload(
                headline = "Bring umbrella",
                message = "Rain starts near commute.",
                mode = "weather",
                priority = "80",
                priorityFreshForMs = 2 * 60 * 60 * 1000L,
                priorityDecayPerHour = 6.0,
                priorityReason = "Hourly weather model still valid",
                feedbackKey = "hourly-weather-root",
                updatedAtMs = 0L,
                items = listOf(AgentFaceItem("Leave by 07:40", "commute"))
            ),
            nowMs = 8_400_000L
        )

        assertEquals("agent_weather", state!!.mode)
        assertEquals(78, state.priority)
        assertEquals(80, state.priorityBase)
        assertEquals(8_400_000L, state.priorityAgeMs)
        assertEquals("Hourly weather model still valid", state.priorityReason)
        assertEquals("hourly-weather-root", state.feedbackKey)
    }

    @Test
    fun legacyRootFreshPriorityTieLosesToLocalHeartRateHigh() {
        val state = DynamicFaceRules.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 110.0,
                    heartRateAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload(
                headline = "Bring umbrella",
                message = "Rain starts near commute.",
                mode = "weather",
                priority = "urgent",
                updatedAtMs = 99_000L,
                items = listOf(AgentFaceItem("Leave by 07:40", "commute"))
            ),
            nowMs = 100_000L
        )

        assertEquals("heart_rate_high", state!!.mode)
        assertEquals("HR 110", state.largeText)
        assertEquals(90, state.priority)
    }

    @Test
    fun legacyRootFreshPriorityCarriesDecayAuditFieldsWhenSelected() {
        val state = DynamicFaceRules.select(
            status = ClawHarkStatus(recording = true, pendingChunks = 0),
            payload = AgentFacePayload(
                headline = "Bring umbrella",
                message = "Rain starts near commute.",
                mode = "weather",
                priority = "urgent",
                updatedAtMs = 95_000L,
                items = listOf(AgentFaceItem("Leave by 07:40", "commute"))
            ),
            nowMs = 100_000L
        )

        assertEquals("agent_weather", state!!.mode)
        assertEquals(90, state.priority)
        assertEquals(90, state.priorityBase)
        assertEquals("agent", state.prioritySource)
        assertEquals(5_000L, state.priorityAgeMs)
        assertNull(state.priorityFutureSkewMs)
        assertFalse(state.priorityTimestampFault)
    }

    @Test
    fun keywordAgentContextWithoutDriveHeadlineDoesNotInventTakeoverCopy() {
        val modeOnlyState = DynamicFaceRules.select(
            status = ClawHarkStatus(recording = true, pendingChunks = 0),
            payload = AgentFacePayload.fromJson("""{"mode":"weather"}"""),
            nowMs = 100_000L
        )
        val messageOnlyState = DynamicFaceRules.select(
            status = ClawHarkStatus(recording = true, pendingChunks = 0),
            payload = AgentFacePayload(headline = "", message = "Rain near commute.", mode = "weather"),
            nowMs = 100_000L
        )

        assertNull(modeOnlyState)
        assertNull(messageOnlyState)
    }

    @Test
    fun explicitAgentDynamicContextCanTakeOverWhenHealthIsNormal() {
        val state = DynamicFaceRules.select(
            status = ClawHarkStatus(recording = true, pendingChunks = 0),
            payload = AgentFacePayload(
                headline = "Leave in 10",
                message = "Rain starts near the commute.",
                mode = "mindful",
                priority = "normal",
                dynamicContext = AgentFaceDynamicContext(
                    mode = "weather",
                    largeText = "RAIN",
                    headline = "Rain by commute",
                    message = "Take the umbrella before leaving.",
                    priority = 62,
                    accentColor = "#7EC8FF",
                    backgroundColor = "#03111C",
                    metricScale = 1.1f,
                    startsAtMs = 90_000L,
                    expiresAtMs = 130_000L,
                    evidence = listOf("Rain 08:20", "Commute 08:35")
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("agent_weather", state!!.mode)
        assertEquals("RAIN", state.largeText)
        assertEquals("Rain by commute", state.headline)
        assertEquals("Take the umbrella before leaving.", state.message)
        assertEquals(62, state.priority)
        assertEquals(0xFF7EC8FF.toInt(), state.accentColor)
        assertEquals(0xFF03111C.toInt(), state.backgroundColor)
        assertEquals(1.1f, state.metricScale, 0.001f)
        assertEquals(listOf("Rain 08:20", "Commute 08:35"), state.evidence)
    }

    @Test
    fun explicitLowPriorityAgentDynamicContextStaysNormalDriveAndAuditsThreshold() {
        val payload = AgentFacePayload(
            headline = "Rain later",
            message = "Rain is possible after lunch.",
            watchFaceLines = listOf(
                "Rain later",
                "Possible after lunch",
                "No action yet"
            ),
            dynamicContext = AgentFaceDynamicContext(
                mode = "weather",
                largeText = "RAIN",
                headline = "Rain later",
                message = "Possible after lunch.",
                priority = DynamicFacePriority.NICE_TO_KNOW_PRIORITY,
                priorityReason = "FYI forecast only",
                feedbackKey = "weather-fyi",
                watchFaceLines = listOf(
                    "RAIN",
                    "Possible after lunch",
                    "No action yet"
                )
            )
        )
        val decision = WatchFaceDecisionSelector.select(
            status = ClawHarkStatus(recording = true, pendingChunks = 0),
            payload = payload,
            nowMs = 100_000L
        )
        val event = DynamicFaceEvent.toJson(
            state = decision.dynamicCandidate,
            status = ClawHarkStatus(recording = true, pendingChunks = 0),
            payload = payload,
            nowMs = 100_000L,
            triggerEvent = "agent-face-sync",
            presentation = decision.presentation,
            competingDynamicState = decision.competingDynamicCandidate
        )

        assertNull(decision.dynamicCandidate)
        assertNull(decision.selectedDynamicFace)
        assertEquals("agent_drive", decision.presentation.mode)
        assertEquals("weather", event.getString("agent_face_dynamic_context_mode"))
        assertEquals(10, event.getInt("agent_face_dynamic_context_effective_priority"))
        assertEquals(25, event.getInt("agent_face_dynamic_context_min_takeover_priority"))
        assertTrue(event.getBoolean("agent_face_dynamic_context_active"))
        assertTrue(event.getBoolean("agent_face_dynamic_context_eligible"))
        assertFalse(event.getBoolean("agent_face_dynamic_context_candidate"))
        assertFalse(event.getBoolean("agent_face_dynamic_context_selected"))
        assertEquals(
            "priority_below_takeover_threshold",
            event.getString("agent_face_dynamic_context_selection_reason")
        )
        assertEquals("not_candidate", event.getString("agent_face_dynamic_context_selection_outcome"))
    }

    @Test
    fun explicitAgentDynamicContextUsesDriveWatchfaceLinesAsEvidence() {
        val state = DynamicFaceRules.select(
            status = ClawHarkStatus(recording = true, pendingChunks = 0),
            payload = AgentFacePayload(
                headline = "Rain by commute",
                message = "",
                watchFaceLines = listOf(
                    "Take umbrella",
                    "Leave by 07:40",
                    "Train 07:52"
                ),
                dynamicContext = AgentFaceDynamicContext(
                    mode = "weather",
                    largeText = "RAIN",
                    headline = "Rain by commute",
                    message = ""
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("agent_weather", state!!.mode)
        assertEquals("RAIN", state.largeText)
        assertEquals("Rain by commute", state.headline)
        assertEquals(listOf("Take umbrella", "Leave by 07:40", "Train 07:52"), state.evidence)
    }

    @Test
    fun explicitAgentDynamicContextWithoutThreeVisibleLinesDoesNotTakeOver() {
        val state = DynamicFaceRules.select(
            status = ClawHarkStatus(recording = true, pendingChunks = 0),
            payload = AgentFacePayload(
                headline = "Rain by commute",
                message = "",
                dynamicContext = AgentFaceDynamicContext(
                    mode = "weather",
                    largeText = "RAIN",
                    headline = "Rain by commute",
                    message = ""
                )
            ),
            nowMs = 100_000L
        )

        assertNull(state)
    }

    @Test
    fun explicitAgentDynamicContextDoesNotCountDuplicatedHeadlineAsVisibleLine() {
        val state = DynamicFaceRules.select(
            status = ClawHarkStatus(recording = true, pendingChunks = 0),
            payload = AgentFacePayload(
                headline = "Call Alex",
                message = "Before the commute.",
                dynamicContext = AgentFaceDynamicContext(
                    mode = "attention"
                )
            ),
            nowMs = 100_000L
        )

        assertNull(state)
    }

    @Test
    fun explicitAgentDynamicContextDoesNotOverrideHealthTakeover() {
        val state = DynamicFaceRules.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 121.0,
                    heartRateAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload(
                headline = "Bring umbrella",
                message = "Rain starts near the commute.",
                dynamicContext = AgentFaceDynamicContext(mode = "weather", largeText = "RAIN")
            ),
            nowMs = 100_000L
        )

        assertEquals("heart_rate_critical", state!!.mode)
        assertEquals("HR 121", state.largeText)
    }

    @Test
    fun normalDefaultAgentDynamicContextDoesNotOverrideMildHeartRateAttention() {
        val state = DynamicFaceRules.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 101.0,
                    heartRateAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload.fromJson(
                """
                {
                  "headline": "Bring umbrella",
                  "message": "Rain starts near the commute.",
                  "dynamic_face": {
                    "mode": "weather",
                    "large_text": "RAIN",
                    "headline": "Rain by commute",
                    "message": "Take the umbrella.",
                    "priority": "normal",
                    "evidence": ["Leave by 07:40"]
                  }
                }
                """.trimIndent()
            ),
            nowMs = 100_000L
        )

        assertEquals("heart_rate_attention", state!!.mode)
        assertEquals("HR 101", state.largeText)
        assertEquals(64, state.priority)
    }

    @Test
    fun higherPriorityAgentDynamicContextCanOverrideMildHeartRateAttention() {
        val state = DynamicFaceRules.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 101.0,
                    heartRateAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload(
                headline = "Bring umbrella",
                message = "Rain starts near the commute.",
                dynamicContext = AgentFaceDynamicContext(
                    mode = "weather",
                    largeText = "RAIN",
                    headline = "Rain by commute",
                    message = "Take the umbrella.",
                    priority = 80,
                    evidence = listOf("Leave by 07:40")
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("agent_weather", state!!.mode)
        assertEquals("RAIN", state.largeText)
        assertEquals(80, state.priority)
    }

    @Test
    fun explicitAgentDynamicContextOverridesStressHigh() {
        val state = DynamicFaceRules.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 18.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.9
                ),
                stressFields = StatusStressFields(
                    stressScore = 84,
                    stressAvailable = true,
                    stressLevel = "high",
                    stressConfidence = 0.86,
                    stressDisplayable = true,
                    stressShortText = "STR 84!",
                    stressAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload(
                headline = "Bring umbrella",
                message = "Rain starts near the commute.",
                dynamicContext = AgentFaceDynamicContext(
                    mode = "weather",
                    largeText = "RAIN",
                    headline = "Rain by commute",
                    message = "Take the umbrella.",
                    priority = AgentFaceDynamicContext.MAX_PRIORITY,
                    evidence = listOf("Leave by 07:40")
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("agent_weather", state!!.mode)
        assertEquals("RAIN", state.largeText)
        assertEquals(100, state.priority)
    }

    @Test
    fun priorityHundredAgentDynamicContextOverridesHighMixedStress() {
        val state = DynamicFaceRules.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 78.0,
                    heartRateAtMs = 99_000L,
                    heartRateBaselineBpm = 70.0
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 18.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.9,
                    hrvBaselineRmssdMs = 54.0,
                    hrvBaselineSamples = 8
                ),
                stressFields = StatusStressFields(
                    stressScore = 76,
                    stressLevel = "high",
                    stressConfidence = 0.64,
                    stressDisplayable = true,
                    stressAtMs = 99_000L,
                    stressHrvScore = 92.0,
                    stressHeartRateScore = 36.0,
                    stressSignalAlignment = "mixed_hrv_high",
                    stressSignalConfidenceAdjustment = -0.08,
                    stressDrivers = listOf(
                                        "hrv_below_baseline_67pct",
                                        "stress_signals_mixed_hrv_high"
                                    )
                )
            ),
            payload = AgentFacePayload(
                headline = "Leave now",
                message = "High priority commute context.",
                updatedAtMs = 99_000L,
                dynamicContext = AgentFaceDynamicContext(
                    mode = "commute",
                    largeText = "LEAVE",
                    headline = "Leave now",
                    message = "Use the train entrance.",
                    priority = AgentFaceDynamicContext.MAX_PRIORITY,
                    evidence = listOf("Train 07:42")
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("agent_commute", state!!.mode)
        assertEquals("LEAVE", state.largeText)
        assertEquals(100, state.priority)
    }

    @Test
    fun normalPriorityAgentDynamicContextDoesNotOverrideMildHeartRateAttention() {
        val state = DynamicFaceRules.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 101.0,
                    heartRateAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload(
                headline = "Bring umbrella",
                message = "Rain starts near the commute.",
                dynamicContext = AgentFaceDynamicContext(
                    mode = "weather",
                    largeText = "RAIN",
                    headline = "Rain by commute",
                    message = "Take the umbrella.",
                    evidence = listOf("Leave by 07:40")
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("heart_rate_attention", state!!.mode)
        assertEquals("HR 101", state.largeText)
    }

    @Test
    fun urgentAgentDynamicContextCanOverrideHrvSuppression() {
        val state = DynamicFaceRules.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 12.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.9,
                    hrvBaselineRmssdMs = 50.0,
                    hrvBaselineSamples = 8
                )
            ),
            payload = AgentFacePayload(
                headline = "Bring umbrella",
                message = "Rain starts near the commute.",
                dynamicContext = AgentFaceDynamicContext(
                    mode = "weather",
                    largeText = "RAIN",
                    headline = "Rain by commute",
                    message = "Take the umbrella.",
                    priority = 99,
                    evidence = listOf("Leave by 07:40")
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("agent_weather", state!!.mode)
        assertEquals("RAIN", state.largeText)
        assertEquals(99, state.priority)
    }

    @Test
    fun heartRateHighOutranksPriorityEightyAgentContext() {
        val state = DynamicFaceRules.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 110.0,
                    heartRateAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload(
                headline = "Bring umbrella",
                message = "Rain starts near the commute.",
                dynamicContext = AgentFaceDynamicContext(
                    mode = "weather",
                    largeText = "RAIN",
                    headline = "Rain by commute",
                    message = "Take the umbrella.",
                    priority = 80,
                    evidence = listOf("Leave by 07:40")
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("heart_rate_high", state!!.mode)
        assertEquals("HR 110", state.largeText)
        assertEquals(90, state.priority)
    }

    @Test
    fun explicitAgentPriorityTieLosesToLocalHeartRateHighWithFeedbackAudit() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 110.0,
                heartRateAtMs = 99_000L
            )
        )
        val payload = AgentFacePayload(
            headline = "Bring umbrella",
            message = "Rain starts near the commute.",
            updatedAtMs = 99_000L,
            dynamicContext = AgentFaceDynamicContext(
                mode = "weather",
                largeText = "RAIN",
                headline = "Rain by commute",
                message = "Take the umbrella.",
                priority = 90,
                priorityReason = "Urgent commute weather",
                feedbackKey = "weather-commute-tie",
                evidence = listOf("Leave by 07:40")
            )
        )

        val decision = WatchFaceDecisionSelector.select(status, payload, nowMs = 100_000L)
        val event = DynamicFaceEvent.toJson(
            state = decision.dynamicCandidate,
            status = status,
            payload = payload,
            nowMs = 100_000L,
            triggerEvent = "agent-face-sync",
            presentation = decision.presentation,
            competingDynamicState = decision.competingDynamicCandidate
        )

        assertEquals("heart_rate_high", decision.localDynamicCandidate!!.mode)
        assertEquals("agent_weather", decision.agentDynamicCandidate!!.mode)
        assertEquals("agent_weather", decision.dynamicCandidate!!.mode)
        assertEquals("heart_rate_high", decision.competingDynamicCandidate!!.mode)
        assertEquals("agent_weather", event.getString("dynamic_face_mode"))
        assertEquals(90, event.getInt("dynamic_face_priority"))
        assertEquals("agent", event.getString("dynamic_face_priority_source"))
        assertEquals(90, event.getInt("agent_face_dynamic_context_priority"))
        assertEquals(90, event.getInt("agent_face_dynamic_context_effective_priority"))
        assertEquals("Urgent commute weather", event.getString("agent_face_dynamic_context_priority_reason"))
        assertEquals("weather-commute-tie", event.getString("agent_face_dynamic_context_feedback_key"))
        assertTrue(event.getBoolean("agent_face_dynamic_context_eligible"))
        assertTrue(event.getBoolean("agent_face_dynamic_context_candidate"))
        assertTrue(event.getBoolean("agent_face_dynamic_context_selected"))
        assertEquals("selected", event.getString("agent_face_dynamic_context_selection_reason"))
        assertEquals("selected", event.getString("agent_face_dynamic_context_selection_outcome"))
        assertEquals(0, event.getInt("agent_face_dynamic_context_priority_margin"))
        assertEquals("heart_rate_high", event.getString("agent_face_dynamic_context_competing_mode"))
        assertEquals(90, event.getInt("agent_face_dynamic_context_competing_priority"))
        assertEquals("local", event.getString("agent_face_dynamic_context_competing_priority_source"))
    }

    @Test
    fun oldAgentPriorityDecaysSoFreshMildHeartRateCanWin() {
        val state = DynamicFaceRules.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 101.0,
                    heartRateAtMs = 8_399_000L
                )
            ),
            payload = AgentFacePayload(
                headline = "Bring umbrella",
                message = "Rain starts near the commute.",
                updatedAtMs = 0L,
                dynamicContext = AgentFaceDynamicContext(
                    mode = "weather",
                    largeText = "RAIN",
                    headline = "Rain by commute",
                    message = "Take the umbrella.",
                    priority = 80,
                    evidence = listOf("Leave by 07:40")
                )
            ),
            nowMs = 8_400_000L
        )

        assertEquals("heart_rate_attention", state!!.mode)
        assertEquals("HR 101", state.largeText)
        assertEquals(64, state.priority)
    }

    @Test
    fun farFutureAgentUpdatedAtDecaysSoClockFaultDoesNotHideLiveHeartRate() {
        val nowMs = 100_000L
        val state = DynamicFaceRules.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 101.0,
                    heartRateAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload(
                headline = "Bring umbrella",
                message = "Rain starts near the commute.",
                updatedAtMs = nowMs + DynamicFacePriority.MAX_AGENT_FUTURE_SKEW_MS + 3 * 60 * 60 * 1000L,
                dynamicContext = AgentFaceDynamicContext(
                    mode = "weather",
                    largeText = "RAIN",
                    headline = "Rain by commute",
                    message = "Take the umbrella.",
                    priority = 90,
                    priorityFreshForMs = 24 * 60 * 60 * 1000L,
                    evidence = listOf("Leave by 07:40")
                )
            ),
            nowMs = nowMs
        )

        assertEquals("heart_rate_attention", state!!.mode)
        assertEquals("HR 101", state.largeText)
        assertEquals(64, state.priority)
    }

    @Test
    fun extendedAgentFreshWindowKeepsPriorityEffective() {
        val state = DynamicFaceRules.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 101.0,
                    heartRateAtMs = 179_000L
                )
            ),
            payload = AgentFacePayload(
                headline = "Bring umbrella",
                message = "Rain starts near the commute.",
                updatedAtMs = 0L,
                dynamicContext = AgentFaceDynamicContext(
                    mode = "weather",
                    largeText = "RAIN",
                    headline = "Rain by commute",
                    message = "Take the umbrella.",
                    priority = 80,
                    priorityFreshForMs = 240_000L,
                    evidence = listOf("Leave by 07:40")
                )
            ),
            nowMs = 180_000L
        )

        assertEquals("agent_weather", state!!.mode)
        assertEquals(80, state.priority)
    }

    @Test
    fun inactiveAgentDynamicContextFallsBackToNormalAgentFace() {
        val state = DynamicFaceRules.select(
            status = ClawHarkStatus(recording = true, pendingChunks = 0),
            payload = AgentFacePayload(
                headline = "Bring umbrella",
                message = "Rain starts near the commute.",
                mode = "mindful",
                priority = "normal",
                dynamicContext = AgentFaceDynamicContext(
                    mode = "weather",
                    largeText = "RAIN",
                    startsAtMs = 200_000L,
                    expiresAtMs = 300_000L
                )
            ),
            nowMs = 100_000L
        )

        assertNull(state)
    }

    @Test
    fun nonFiniteAgentMetricScaleFallsBackToModeDefault() {
        val state = DynamicFaceRules.select(
            status = ClawHarkStatus(recording = true, pendingChunks = 0),
            payload = AgentFacePayload(
                headline = "Bring umbrella",
                message = "Rain starts near the commute.",
                dynamicContext = AgentFaceDynamicContext(
                    mode = "weather",
                    largeText = "RAIN",
                    metricScale = Float.NaN
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("agent_weather", state!!.mode)
        assertEquals(1.02f, state.metricScale, 0.001f)
    }
}
