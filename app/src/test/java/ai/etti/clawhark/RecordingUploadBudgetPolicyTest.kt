package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingUploadBudgetPolicyTest {
    @Test
    fun normalBatteryUploadsUpToTheTrickleBudgetThroughDrive() {
        val budget = RecordingUploadBudgetPolicy.budget(
            plan = plan(BatteryPressure.Normal),
            pendingCount = 73
        )

        assertEquals(RecordingUploadBudgetPolicy.STRATEGY, budget.strategy)
        assertEquals(RecorderBatteryLifePolicy.RECORDING_UPLOAD_NORMAL_MAX_FILES_PER_WINDOW, budget.maxFiles)
        assertEquals(
            73 - RecorderBatteryLifePolicy.RECORDING_UPLOAD_NORMAL_MAX_FILES_PER_WINDOW,
            budget.expectedRemainingAfterBatch
        )
        assertTrue(budget.reason.contains(RecordingUploadBudgetPolicy.STRATEGY))
        assertTrue(budget.reason.contains("mic_never_disabled"))
    }

    @Test
    fun elevatedDrainDefersRoutineUploadsWhileLowBatteryUsesPressureBudget() {
        assertEquals(
            0,
            RecordingUploadBudgetPolicy.budget(plan(BatteryPressure.ElevatedDrain), pendingCount = 12).maxFiles
        )
        assertEquals(
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_PRESSURE_MAX_FILES_PER_WINDOW,
            RecordingUploadBudgetPolicy.budget(plan(BatteryPressure.LowBattery), pendingCount = 12).maxFiles
        )
    }

    @Test
    fun criticalBatteryDefersRoutineUploadsWithoutChangingMicPolicy() {
        val budget = RecordingUploadBudgetPolicy.budget(
            plan = plan(BatteryPressure.CriticalBattery),
            pendingCount = 12
        )

        assertEquals(RecorderBatteryLifePolicy.RECORDING_UPLOAD_CRITICAL_MAX_FILES_PER_WINDOW, budget.maxFiles)
        assertEquals(
            12 - RecorderBatteryLifePolicy.RECORDING_UPLOAD_CRITICAL_MAX_FILES_PER_WINDOW,
            budget.expectedRemainingAfterBatch
        )
        assertTrue(budget.reason.contains("mic_never_disabled"))
    }

    @Test
    fun forceUploadUsesTheLargerForceBudget() {
        val budget = RecordingUploadBudgetPolicy.budget(
            plan = plan(BatteryPressure.Normal),
            pendingCount = 200,
            force = true
        )

        assertEquals(RecorderBatteryLifePolicy.RECORDING_UPLOAD_FORCE_MAX_FILES_PER_WINDOW, budget.maxFiles)
        assertEquals(
            200 - RecorderBatteryLifePolicy.RECORDING_UPLOAD_FORCE_MAX_FILES_PER_WINDOW,
            budget.expectedRemainingAfterBatch
        )
        assertTrue(budget.reason.contains("force_capped"))
    }

    private fun plan(pressure: BatteryPressure) = AdaptiveBatteryPlan(
        pressure = pressure,
        micAlwaysOn = true,
        nonMicSensorTrackingEnabled = pressure != BatteryPressure.Charging,
        recordingUploadIntervalMs = RecorderBatteryLifePolicy.RECORDING_UPLOAD_TRICKLE_INTERVAL_MS,
        healthUploadIntervalMs = RecorderBatteryLifePolicy.HEALTH_UPLOAD_INTERVAL_MS,
        investigationUploadIntervalMs = RecorderBatteryLifePolicy.INVESTIGATION_UPLOAD_INTERVAL_MS,
        agentFaceSyncIntervalMs = RecorderBatteryLifePolicy.AGENT_FACE_SYNC_INTERVAL_MS,
        healthPresentationRefreshMinMs = RecorderBatteryLifePolicy.HEALTH_PRESENTATION_REFRESH_MIN_MS,
        keepSamsungHrvEnabled = true,
        keepPassiveMovementEnabled = true,
        reason = "test"
    )
}
