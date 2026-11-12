package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExercisePresentationTest {
    @Test
    fun bikingAliasesMatchHealthServicesAndCommonCyclingLabels() {
        listOf(
            "BIKING",
            "MOUNTAIN_BIKING",
            "BIKING_STATIONARY",
            "EXERCISE_TYPE_BIKING",
            "WORKOUT_TYPE_INDOOR_CYCLING",
            "stationary bike",
            "cycling",
            "bike ride"
        ).forEach { value ->
            assertTrue("Expected biking alias for $value", ExercisePresentation.isBikingType(value))
        }
    }

    @Test
    fun nonBikingExercisesDoNotMatchBikingSurface() {
        listOf("RUNNING", "WALKING", "ROWING", "EXERCISE_TYPE_ELLIPTICAL").forEach { value ->
            assertFalse("Did not expect biking alias for $value", ExercisePresentation.isBikingType(value))
        }
    }

    @Test
    fun bikingActivityStatesMatchBikingSurface() {
        listOf(
            "USER_ACTIVITY_BIKING",
            "USER_ACTIVITY_CYCLING",
            "Detected stationary bike"
        ).forEach { value ->
            assertTrue("Expected biking activity state for $value", ExercisePresentation.isBikingActivityState(value))
        }

        assertFalse(ExercisePresentation.isBikingActivityState("USER_ACTIVITY_ACTIVE"))
    }

    @Test
    fun labelsRemoveCommonMachinePrefixes() {
        assertEquals("Biking", ExercisePresentation.label("EXERCISE_TYPE_BIKING"))
        assertEquals("Indoor Cycling", ExercisePresentation.label("WORKOUT_TYPE_INDOOR_CYCLING"))
        assertEquals("Mountain Biking", ExercisePresentation.label("MOUNTAIN_BIKING"))
    }

    @Test
    fun cyclingHeartRateZonesUseCompactWatchLabels() {
        assertEquals("Z1 98", ExercisePresentation.cyclingHeartRateZone(98).line)
        assertEquals("Z1 118", ExercisePresentation.cyclingHeartRateZone(118).line)
        assertEquals("Z2 132", ExercisePresentation.cyclingHeartRateZone(132).line)
        assertEquals("Z3 148", ExercisePresentation.cyclingHeartRateZone(148).line)
        assertEquals("Z4 158", ExercisePresentation.cyclingHeartRateZone(158).line)
        assertEquals("Z5 176", ExercisePresentation.cyclingHeartRateZone(176).line)
        assertEquals("Hold Z2", ExercisePresentation.cyclingHeartRateZone(132).guidanceLine)
        assertEquals("Target Z2 120-140", ExercisePresentation.cyclingHeartRateZone(132).targetLine)
    }

    @Test
    fun cyclingHeartRateZonesUseCustomZoneTwoTarget() {
        val target = CyclingZoneTarget(lowBpm = 125, highBpm = 145)

        assertEquals("Z1 122", ExercisePresentation.cyclingHeartRateZone(122, target).line)
        assertEquals("Z2 142", ExercisePresentation.cyclingHeartRateZone(142, target).line)
        assertEquals("Z3 154", ExercisePresentation.cyclingHeartRateZone(154, target).line)
        assertEquals("Z4 168", ExercisePresentation.cyclingHeartRateZone(168, target).line)
        assertEquals("Z5 180", ExercisePresentation.cyclingHeartRateZone(180, target).line)
        assertEquals("Hold Z2", ExercisePresentation.cyclingHeartRateZone(142, target).guidanceLine)
        assertEquals("Target Z2 125-145", ExercisePresentation.cyclingHeartRateZone(142, target).targetLine)
    }
}
