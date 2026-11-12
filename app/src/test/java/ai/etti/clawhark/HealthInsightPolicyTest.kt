package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthInsightPolicyTest {
    @Test
    fun heartRateInsightIncludesRecentRiseWithoutMatureBaseline() {
        val insight = HealthInsightPolicy.heartRateInsight(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 104.0,
                    heartRateAtMs = 99_000L,
                    heartRateAvg5mBpm = 78.0,
                    heartRateSamples5m = 5
                )
            ),
            nowMs = 100_000L
        ) ?: error("Expected HR insight")

        assertEquals("HR up", insight.title)
        assertEquals("HR 104 (+26 vs 5m)", insight.evidence.first())
        assertTrue(insight.detailText.contains("HR 104 (+26 vs 5m)"))
    }

    @Test
    fun heartRateInsightSurfacesStrongRecentRiseBeforeAbsoluteAttention() {
        val insight = HealthInsightPolicy.heartRateInsight(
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
        ) ?: error("Expected HR recent-rise insight")

        assertEquals("heart_rate_rising", insight.mode)
        assertEquals(HeartRateInsightLevel.RecentRise, insight.level)
        assertEquals("HR rising", insight.title)
        assertEquals("HR 96 (+28 vs 5m)", insight.evidence.first())
        assertTrue(insight.evidence.contains("5m 68"))
        assertTrue(insight.warning)
    }

    @Test
    fun bikingActivityStateUsesBikingHeartRateModeWithoutExerciseType() {
        val insight = HealthInsightPolicy.heartRateInsight(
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
                )
            ),
            nowMs = 100_000L
        ) ?: error("Expected biking HR insight")

        assertEquals("biking_hr", insight.mode)
        assertEquals("Below Z2", insight.title)
        assertEquals("Z1 118", insight.shortText)
        assertEquals(
            listOf("Biking", "HR 118", "Zone 1", "Target Z2 120-140", "Move up to Z2"),
            insight.evidence
        )
    }

    @Test
    fun summaryOnlyMovementDoesNotCreateMovementHeartRateInsight() {
        val insight = HealthInsightPolicy.heartRateInsight(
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
                    movementAtMs = 98_000L
                )
            ),
            nowMs = 100_000L
        ) ?: error("Expected HR attention insight")

        assertEquals("heart_rate_attention", insight.mode)
        assertEquals("HR up", insight.title)
        assertTrue(insight.evidence.none { it == "Moving" || it == "Active" })
    }

    @Test
    fun walkingMovementHeartRateInsightUsesWalkingLabel() {
        val insight = HealthInsightPolicy.heartRateInsight(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 104.0,
                    heartRateAtMs = 99_000L
                ),
                movementFields = StatusMovementFields(
                    stepsPerMin = 42.0,
                    stepsPerMinAtMs = 99_000L
                )
            ),
            nowMs = 100_000L
        ) ?: error("Expected movement HR insight")

        assertEquals("movement_hr", insight.mode)
        assertEquals("Walking HR", insight.title)
        assertTrue(insight.evidence.contains("Walking"))
        assertTrue(insight.evidence.none { it == "Moving" })
    }

    @Test
    fun heartRateRecentRiseInsightRequiresStrongerRiseThanAuditSignal() {
        val insight = HealthInsightPolicy.heartRateInsight(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 94.0,
                    heartRateAtMs = 99_000L,
                    heartRateAvg5mBpm = 72.0,
                    heartRateSamples5m = 5
                )
            ),
            nowMs = 100_000L
        )

        assertNull(insight)
    }

    @Test
    fun hrvInsightIncludesRecentDropWithoutMatureBaseline() {
        val insight = HealthInsightPolicy.hrvInsight(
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
        ) ?: error("Expected HRV insight")

        assertEquals(HrvSuppressionReason.AbsoluteLow, insight.reason)
        assertEquals("HRV 16 (-64% vs 5m)", insight.evidence.first())
        assertTrue(insight.detailText.startsWith("HRV 16 (-64% vs 5m)"))
    }

    @Test
    fun hrvInsightSurfacesStrongRecentDropBeforeMatureBaseline() {
        val insight = HealthInsightPolicy.hrvInsight(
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
        ) ?: error("Expected HRV recent-drop insight")

        assertEquals(HrvSuppressionReason.RecentDrop, insight.reason)
        assertEquals("hrv_recent_drop", insight.mode)
        assertEquals("HRV dropped", insight.title)
        assertEquals("HRV 45 (-55% vs 5m)", insight.evidence.first())
        assertTrue(insight.rangeValue >= 70f)
    }

    @Test
    fun hrvRecentDropInsightRequiresStrongerDropThanAuditSignal() {
        val insight = HealthInsightPolicy.hrvInsight(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 72.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.90,
                    hrvAvg5mMs = 100.0,
                    hrvSamples5m = 5
                )
            ),
            nowMs = 100_000L
        )

        assertNull(insight)
    }
}
