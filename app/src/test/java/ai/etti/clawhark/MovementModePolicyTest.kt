package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MovementModePolicyTest {
    @Test
    fun explicitBikingClassifiesAsCycling() {
        val decision = MovementModePolicy.classify(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                movementFields = StatusMovementFields(
                    activityState = "USER_ACTIVITY_BIKING",
                    activityAtMs = 99_000L
                )
            ),
            nowMs = 100_000L
        )

        assertEquals(MovementMode.Cycling, decision.mode)
        assertTrue(decision.suppressesMentalStress)
        assertEquals("activity", decision.source)
    }

    @Test
    fun walkingRateClassifiesAsWalking() {
        val decision = MovementModePolicy.classify(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                movementFields = StatusMovementFields(
                    stepsPerMin = 72.0,
                    stepsPerMinAtMs = 99_000L
                )
            ),
            nowMs = 100_000L
        )

        assertEquals(MovementMode.Walking, decision.mode)
        assertTrue(decision.suppressesMentalStress)
        assertEquals("step_rate", decision.source)
    }

    @Test
    fun genericActiveDoesNotSuppressMentalStress() {
        val decision = MovementModePolicy.classify(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                movementFields = StatusMovementFields(
                    activityState = "USER_ACTIVITY_ACTIVE",
                    activityAtMs = 99_000L
                )
            ),
            nowMs = 100_000L
        )

        assertEquals(MovementMode.ActiveUnknown, decision.mode)
        assertFalse(decision.suppressesMentalStress)
        assertEquals("activity", decision.source)
    }

    @Test
    fun summaryOnlyMovementDoesNotSuppressMentalStress() {
        val decision = MovementModePolicy.classify(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                movementFields = StatusMovementFields(
                    movementActive = true,
                    movementAtMs = 99_000L
                )
            ),
            nowMs = 100_000L
        )

        assertEquals(MovementMode.ActiveUnknown, decision.mode)
        assertFalse(decision.suppressesMentalStress)
        assertEquals("movement_summary", decision.source)
    }

    @Test
    fun calorieOnlyMovementRateDoesNotSuppressMentalStress() {
        val decision = MovementModePolicy.classify(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                movementFields = StatusMovementFields(
                    caloriesMovementRate = CaloriesMovementRate(
                        perMin = 6.0,
                        perMinAtMs = 99_000L
                    )
                )
            ),
            nowMs = 100_000L
        )

        assertEquals(MovementMode.ActiveUnknown, decision.mode)
        assertFalse(decision.suppressesMentalStress)
        assertEquals("calories_per_min", decision.source)
    }

    @Test
    fun genericActiveUnknownNeverGetsVisibleStatusLabel() {
        val decision = MovementModePolicy.classify(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                movementFields = StatusMovementFields(
                    distanceMPerMin = 20.0,
                    distanceMPerMinAtMs = 99_000L,
                    caloriesMovementRate = CaloriesMovementRate(perMin = 5.0, perMinAtMs = 99_000L)
                )
            ),
            nowMs = 100_000L
        )

        assertEquals(MovementMode.ActiveUnknown, decision.mode)
        assertTrue(decision.suppressesMentalStress)
        assertEquals(null, MovementModePolicy.visibleStatusLabelOrNull(decision))
    }

    @Test
    fun transitDoesNotSuppressMentalStressAsExercise() {
        val decision = MovementModePolicy.classify(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                movementFields = StatusMovementFields(
                    activityState = "IN_VEHICLE",
                    activityAtMs = 99_000L
                )
            ),
            nowMs = 100_000L
        )

        assertEquals(MovementMode.Transit, decision.mode)
        assertFalse(decision.suppressesMentalStress)
    }
}
