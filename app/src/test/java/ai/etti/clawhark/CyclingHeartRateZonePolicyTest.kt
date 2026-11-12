package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CyclingHeartRateZonePolicyTest {
    @Test
    fun zoneTwoCyclingPresentationShowsTargetAndHoldGuidance() {
        val presentation = CyclingHeartRateZonePolicy.presentation(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 132.0,
                    heartRateAtMs = 99_000L
                ),
                movementFields = StatusMovementFields(
                    exerciseType = "BIKING",
                    activityAtMs = 98_000L
                )
            ),
            nowMs = 100_000L
        ) ?: error("Expected cycling zone presentation")

        assertEquals("Z2 132", presentation.largeText)
        assertEquals(listOf("Z2 132", "Hold Z2", "Target Z2 120-140"), presentation.watchFaceLines)
        assertEquals(
            listOf("Biking", "HR 132", "Zone 2", "Target Z2 120-140", "Hold Z2"),
            presentation.evidence
        )
    }

    @Test
    fun aboveZoneTwoCyclingPresentationGuidesDown() {
        val presentation = CyclingHeartRateZonePolicy.presentation(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 148.0,
                    heartRateAtMs = 99_000L
                ),
                movementFields = StatusMovementFields(
                    activityState = "USER_ACTIVITY_BIKING",
                    activityAtMs = 98_000L
                )
            ),
            nowMs = 100_000L
        ) ?: error("Expected cycling zone presentation")

        assertEquals("Z3 148", presentation.largeText)
        assertEquals(listOf("Z3 148", "Ease down to Z2", "Target Z2 120-140"), presentation.watchFaceLines)
    }

    @Test
    fun customZoneTwoTargetKeepsPersonalizedCyclingHrInZoneTwo() {
        val presentation = CyclingHeartRateZonePolicy.presentation(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 142.0,
                    heartRateAtMs = 99_000L
                ),
                movementFields = StatusMovementFields(
                    exerciseType = "BIKING",
                    activityAtMs = 98_000L
                )
            ),
            nowMs = 100_000L,
            target = CyclingZoneTarget(lowBpm = 125, highBpm = 145)
        ) ?: error("Expected cycling zone presentation")

        assertEquals("Z2 142", presentation.largeText)
        assertEquals(listOf("Z2 142", "Hold Z2", "Target Z2 125-145"), presentation.watchFaceLines)
        assertEquals(
            listOf("Biking", "HR 142", "Zone 2", "Target Z2 125-145", "Hold Z2"),
            presentation.evidence
        )
    }

    @Test
    fun drivePayloadZoneTwoTargetPersonalizesDynamicBikingFace() {
        val payload = AgentFacePayload.fromJson(
            """
            {
              "cycling_zone_2_low_bpm": 125,
              "cycling_zone_2_high_bpm": 145,
              "watchface_lines": ["Focus", "Default drive copy", "Yield to cycling"]
            }
            """.trimIndent()
        )

        val state = DynamicFaceRules.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 142.0,
                    heartRateAtMs = 99_000L
                ),
                movementFields = StatusMovementFields(
                    exerciseType = "BIKING",
                    activityAtMs = 98_000L
                )
            ),
            payload = payload,
            nowMs = 100_000L
        ) ?: error("Expected cycling dynamic state")

        assertEquals("biking_hr", state.mode)
        assertEquals("Z2 142", state.largeText)
        assertEquals(listOf("Z2 142", "Hold Z2", "Target Z2 125-145"), state.watchFaceLines)
        assertEquals(
            listOf("Biking", "HR 142", "Zone 2", "Target Z2 125-145", "Hold Z2"),
            state.evidence
        )
    }

    @Test
    fun missingHeartRateKeepsZoneTwoTargetAndDiagnostic() {
        val presentation = CyclingHeartRateZonePolicy.presentation(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailabilitySource = "sensor_type_heart_rate",
                    heartRateAvailabilityReason = "waiting for heart-rate samples",
                    heartRateAvailabilityAtMs = 99_000L
                ),
                movementFields = StatusMovementFields(
                    exerciseType = "MOUNTAIN_BIKING",
                    activityAtMs = 98_000L
                )
            ),
            nowMs = 100_000L
        ) ?: error("Expected cycling zone presentation")

        assertEquals("Z2 --", presentation.largeText)
        assertEquals(listOf("Z2 --", "Target Z2 120-140", "Sensor HR waiting"), presentation.watchFaceLines)
    }

    @Test
    fun longBikingStateKeepsZoneTwoPresentationBeyondGenericExerciseWindow() {
        val presentation = CyclingHeartRateZonePolicy.presentation(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 126.0,
                    heartRateAtMs = 5_999_000L
                ),
                movementFields = StatusMovementFields(
                    activityState = "USER_ACTIVITY_BIKING",
                    activityAtMs = 100_000L
                )
            ),
            nowMs = 6_000_000L
        ) ?: error("Expected long-lived cycling zone presentation")

        assertEquals("Z2 126", presentation.largeText)
        assertEquals(listOf("Z2 126", "Hold Z2", "Target Z2 120-140"), presentation.watchFaceLines)
    }

    @Test
    fun fastDistanceLowStepsAndElevatedHrInfersCyclingZoneTwoSurface() {
        val status = ClawHarkStatus(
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
            )
        )

        val presentation = CyclingHeartRateZonePolicy.presentation(status, nowMs = 100_000L)
            ?: error("Expected inferred cycling zone presentation")

        assertEquals("Z2 128", presentation.largeText)
        assertEquals(listOf("Z2 128", "Hold Z2", "Target Z2 120-140"), presentation.watchFaceLines)
        assertEquals(
            listOf(
                "Cycling inferred",
                "HR 128",
                "Zone 2",
                "Target Z2 120-140",
                "Hold Z2",
                "distance 190/min",
                "steps 14/min",
                "cal 6/min",
                "inferred HR 128",
                "cycling confidence 88%",
                "cycling source distance_low_steps_energy"
            ),
            presentation.evidence
        )
    }

    @Test
    fun dailyMovementRateWindowKeepsDistanceCyclingInferenceAcrossBatteryCadence() {
        val nowMs = 1_000_000L
        val sampleAtMs = nowMs - HealthSignalFreshness.MOVEMENT_CONTEXT_MS - 60_000L
        val status = ClawHarkStatus(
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
                movementAtMs = sampleAtMs,
                distanceMPerMin = 190.0,
                distanceMPerMinAtMs = sampleAtMs,
                stepsPerMin = 14.0,
                stepsPerMinAtMs = sampleAtMs,
                caloriesMovementRate = CaloriesMovementRate(perMin = 6.0, perMinAtMs = sampleAtMs)
            )
        )

        val presentation = CyclingHeartRateZonePolicy.presentation(status, nowMs)
            ?: error("Expected inferred cycling zone presentation")

        assertEquals("Z2 128", presentation.largeText)
        assertEquals(listOf("Z2 128", "Hold Z2", "Target Z2 120-140"), presentation.watchFaceLines)
        assertEquals(
            listOf(
                "Cycling inferred",
                "HR 128",
                "Zone 2",
                "Target Z2 120-140",
                "Hold Z2",
                "distance 190/min",
                "steps 14/min",
                "cal 6/min",
                "inferred HR 128",
                "cycling confidence 88%",
                "cycling source distance_low_steps_energy"
            ),
            presentation.evidence
        )
    }

    @Test
    fun stationaryCyclingEnergyUsesRateFreshStepsAcrossBatteryCadence() {
        val nowMs = 1_000_000L
        val sampleAtMs = nowMs - HealthSignalFreshness.MOVEMENT_CONTEXT_MS - 60_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 128.0,
                heartRateAtMs = nowMs - 1_000L,
                heartRateSource = "health_services_passive"
            ),
            movementFields = StatusMovementFields(
                stepsPerMin = 14.0,
                stepsPerMinAtMs = sampleAtMs,
                caloriesMovementRate = CaloriesMovementRate(
                    delta = 48.0,
                    deltaWindowMs = 8 * 60_000L,
                    perMin = 6.0,
                    perMinAtMs = sampleAtMs
                )
            )
        )

        val presentation = CyclingHeartRateZonePolicy.presentation(status, nowMs)
            ?: error("Expected inferred stationary-cycling zone presentation")

        assertEquals("Z2 128", presentation.largeText)
        assertEquals(
            listOf(
                "Cycling inferred",
                "HR 128",
                "Zone 2",
                "Target Z2 120-140",
                "Hold Z2",
                "ride-like energy",
                "steps 14/min",
                "cal 6/min",
                "inferred HR 128",
                "cycling confidence 82%",
                "cycling source stationary_energy_low_steps"
            ),
            presentation.evidence
        )
    }

    @Test
    fun staleWalkingActivityDoesNotBlockFreshCyclingRates() {
        val nowMs = 1_000_000L
        val presentation = CyclingHeartRateZonePolicy.presentation(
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
                    distanceMPerMin = 190.0,
                    distanceMPerMinAtMs = nowMs - 1_000L,
                    stepsPerMin = 14.0,
                    stepsPerMinAtMs = nowMs - 1_000L,
                    caloriesMovementRate = CaloriesMovementRate(perMin = 6.0, perMinAtMs = nowMs - 1_000L),
                    activityState = "USER_ACTIVITY_WALKING",
                    activityAtMs = nowMs - HealthSignalFreshness.MOVEMENT_CONTEXT_MS - 1_000L
                )
            ),
            nowMs = nowMs
        ) ?: error("Expected stale walking label not to block fresh cycling rates")

        assertEquals("Z2 128", presentation.largeText)
        assertEquals(listOf("Z2 128", "Hold Z2", "Target Z2 120-140"), presentation.watchFaceLines)
    }

    @Test
    fun walkingCadenceDoesNotInferCyclingFromDistanceRate() {
        val presentation = CyclingHeartRateZonePolicy.presentation(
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
                    distanceMPerMin = 130.0,
                    distanceMPerMinAtMs = 98_000L,
                    stepsPerMin = 122.0,
                    stepsPerMinAtMs = 98_000L,
                    caloriesMovementRate = CaloriesMovementRate(perMin = 8.0, perMinAtMs = 98_000L),
                    activityState = "USER_ACTIVITY_WALKING",
                    activityAtMs = 98_000L
                )
            ),
            nowMs = 100_000L
        )

        assertNull(presentation)
    }

    @Test
    fun fastDistanceWithElevatedHrDoesNotShowZoneTwoWhenStepAndEnergyAreMissing() {
        val presentation = CyclingHeartRateZonePolicy.presentation(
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
                    activityState = "USER_ACTIVITY_ACTIVE",
                    activityAtMs = 98_000L
                )
            ),
            nowMs = 100_000L
        )

        assertNull(presentation)
    }

    @Test
    fun vehicleLikeActivityBlocksDistanceOnlyCyclingInference() {
        val presentation = CyclingHeartRateZonePolicy.presentation(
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
                    activityState = "USER_ACTIVITY_IN_VEHICLE",
                    activityAtMs = 98_000L
                )
            ),
            nowMs = 100_000L
        )

        assertNull(presentation)
    }

    @Test
    fun elevatedHrAndRideLikeEnergyWithoutLowStepEvidenceDoesNotShowZoneTwoSurface() {
        val status = ClawHarkStatus(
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
                caloriesMovementRate = CaloriesMovementRate(
                    delta = 36.0,
                    deltaWindowMs = 6 * 60_000L,
                    perMin = 6.0,
                    perMinAtMs = 98_000L
                ),
                activityState = "USER_ACTIVITY_ACTIVE",
                activityAtMs = 98_000L
            )
        )

        val presentation = CyclingHeartRateZonePolicy.presentation(status, nowMs = 100_000L)

        assertNull(presentation)
    }

    @Test
    fun rideLikeEnergyDynamicFaceTakesZoneTwoOverStress() {
        val state = DynamicFaceRules.select(
            status = ClawHarkStatus(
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
                    caloriesMovementRate = CaloriesMovementRate(
                        delta = 36.0,
                        deltaWindowMs = 6 * 60_000L,
                        perMin = 6.0,
                        perMinAtMs = 98_000L
                    ),
                    stepsPerMin = 14.0,
                    stepsPerMinAtMs = 98_000L,
                    activityState = "USER_ACTIVITY_ACTIVE",
                    activityAtMs = 98_000L
                ),
                stressFields = StatusStressFields(
                    stressScore = 88,
                    stressLevel = "high",
                    stressConfidence = 0.9,
                    stressDisplayable = true,
                    stressAtMs = 99_000L,
                    stressShortText = "STR 88!"
                )
            ),
            nowMs = 100_000L
        ) ?: error("Expected cycling dynamic state")

        assertEquals("biking_hr", state.mode)
        assertEquals("Z2 128", state.largeText)
        assertEquals(listOf("Z2 128", "Hold Z2", "Target Z2 120-140"), state.watchFaceLines)
    }

    @Test
    fun highStepCadenceBlocksRideLikeEnergyCyclingInference() {
        val presentation = CyclingHeartRateZonePolicy.presentation(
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
                    stepsPerMin = 88.0,
                    stepsPerMinAtMs = 98_000L,
                    caloriesMovementRate = CaloriesMovementRate(perMin = 8.0, perMinAtMs = 98_000L),
                    activityState = "USER_ACTIVITY_ACTIVE",
                    activityAtMs = 98_000L
                )
            ),
            nowMs = 100_000L
        )

        assertNull(presentation)
    }

    @Test
    fun mildEnergyWithoutDistanceDoesNotInferCycling() {
        val presentation = CyclingHeartRateZonePolicy.presentation(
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
                    caloriesMovementRate = CaloriesMovementRate(perMin = 4.5, perMinAtMs = 98_000L),
                    activityState = "USER_ACTIVITY_ACTIVE",
                    activityAtMs = 98_000L
                )
            ),
            nowMs = 100_000L
        )

        assertNull(presentation)
    }
}
