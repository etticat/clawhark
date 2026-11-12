package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveBatteryCadencePolicyTest {
    @Test
    fun usesPlanIntervalForEachNonMicWorkType() {
        val plan = plan()

        assertEquals(10L, AdaptiveBatteryCadencePolicy.intervalMs(plan, AdaptiveBatteryWork.RecordingUpload))
        assertEquals(20L, AdaptiveBatteryCadencePolicy.intervalMs(plan, AdaptiveBatteryWork.HealthUpload))
        assertEquals(30L, AdaptiveBatteryCadencePolicy.intervalMs(plan, AdaptiveBatteryWork.InvestigationUpload))
        assertEquals(40L, AdaptiveBatteryCadencePolicy.intervalMs(plan, AdaptiveBatteryWork.AgentFaceSync))
        assertEquals(50L, AdaptiveBatteryCadencePolicy.intervalMs(plan, AdaptiveBatteryWork.HealthPresentationRefresh))
    }

    @Test
    fun shouldRunDelegatesToAdaptiveInterval() {
        val plan = plan(healthUploadIntervalMs = 20_000L)

        assertFalse(
            AdaptiveBatteryCadencePolicy.shouldRun(
                force = false,
                nowMs = 25_000L,
                lastAtMs = 10_000L,
                plan = plan,
                work = AdaptiveBatteryWork.HealthUpload
            )
        )
        assertTrue(
            AdaptiveBatteryCadencePolicy.shouldRun(
                force = false,
                nowMs = 30_000L,
                lastAtMs = 10_000L,
                plan = plan,
                work = AdaptiveBatteryWork.HealthUpload
            )
        )
    }

    @Test
    fun forceStillBypassesAdaptiveInterval() {
        assertTrue(
            AdaptiveBatteryCadencePolicy.shouldRun(
                force = true,
                nowMs = 1_000L,
                lastAtMs = 900L,
                plan = plan(recordingUploadIntervalMs = Long.MAX_VALUE),
                work = AdaptiveBatteryWork.RecordingUpload
            )
        )
    }

    private fun plan(
        recordingUploadIntervalMs: Long = 10L,
        healthUploadIntervalMs: Long = 20L,
        investigationUploadIntervalMs: Long = 30L,
        agentFaceSyncIntervalMs: Long = 40L,
        healthPresentationRefreshMinMs: Long = 50L
    ) = AdaptiveBatteryPlan(
        pressure = BatteryPressure.Normal,
        micAlwaysOn = true,
        nonMicSensorTrackingEnabled = true,
        recordingUploadIntervalMs = recordingUploadIntervalMs,
        healthUploadIntervalMs = healthUploadIntervalMs,
        investigationUploadIntervalMs = investigationUploadIntervalMs,
        agentFaceSyncIntervalMs = agentFaceSyncIntervalMs,
        healthPresentationRefreshMinMs = healthPresentationRefreshMinMs,
        keepSamsungHrvEnabled = true,
        keepPassiveMovementEnabled = true,
        reason = "test"
    )
}
