package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveBatteryGovernorTest {
    @Test
    fun normalPlanKeepsMicAlwaysOnAndBaseCadences() {
        val plan = AdaptiveBatteryGovernor.plan(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 80,
                    batteryDrainPercentPerHour = 4.0
                ),
                micFields = capturingMic()
            )
        )

        assertEquals(BatteryPressure.Normal, plan.pressure)
        assertTrue(plan.micAlwaysOn)
        assertEquals(RecorderBatteryLifePolicy.RECORDING_UPLOAD_TRICKLE_INTERVAL_MS, plan.recordingUploadIntervalMs)
        assertEquals(RecorderBatteryLifePolicy.HEALTH_UPLOAD_INTERVAL_MS, plan.healthUploadIntervalMs)
        assertEquals(RecorderBatteryLifePolicy.AGENT_FACE_SYNC_INTERVAL_MS, plan.agentFaceSyncIntervalMs)
    }

    @Test
    fun elevatedDrainStretchesNonMicWorkButKeepsDriveCadenceWithinThirtyMinutes() {
        val plan = AdaptiveBatteryGovernor.plan(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 50,
                    batteryDrainPercentPerHour = 8.0
                ),
                micFields = capturingMic()
            )
        )

        assertEquals(BatteryPressure.ElevatedDrain, plan.pressure)
        assertTrue(plan.micAlwaysOn)
        assertEquals(RecorderBatteryLifePolicy.MAX_DRIVE_UPLOAD_INTERVAL_MS, plan.recordingUploadIntervalMs)
        assertEquals(RecorderBatteryLifePolicy.MAX_DRIVE_UPLOAD_INTERVAL_MS, plan.healthUploadIntervalMs)
        assertFalse(plan.keepSamsungHrvEnabled)
        assertFalse(plan.keepPassiveMovementEnabled)
        assertEquals(RecorderBatteryLifePolicy.AGENT_FACE_SYNC_INTERVAL_MS, plan.agentFaceSyncIntervalMs)
        assertTrue(plan.reason.contains("passive_movement_deferred_for_16h"))
        assertTrue(plan.reason.contains("agent_face_sync_30m_ceiling"))
        assertTrue(plan.reason.contains("drive_upload_30m_ceiling"))
        assertEquals(
            RecorderBatteryLifePolicy.HEALTH_PRESENTATION_REFRESH_MIN_MS * 2,
            plan.healthPresentationRefreshMinMs
        )
    }

    @Test
    fun trustedCyclingKeepsMovementDuringElevatedDrain() {
        val nowMs = 100_000L
        val plan = AdaptiveBatteryGovernor.plan(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 50,
                    batteryDrainPercentPerHour = 8.0
                ),
                micFields = capturingMic(),
                movementFields = StatusMovementFields(
                    activityState = "BIKING",
                    exerciseType = "BIKING",
                    activityAtMs = nowMs - 1_000L
                )
            ),
            nowMs = nowMs
        )

        assertEquals(BatteryPressure.ElevatedDrain, plan.pressure)
        assertTrue(plan.micAlwaysOn)
        assertTrue(plan.keepSamsungHrvEnabled)
        assertTrue(plan.keepPassiveMovementEnabled)
        assertTrue(plan.reason.contains("trusted_cycling_keeps_movement"))
    }

    @Test
    fun urgentAgentKeepsFaceSyncEvenUnderBatteryPressure() {
        val plan = AdaptiveBatteryGovernor.plan(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 12,
                    batteryDrainPercentPerHour = 7.0
                ),
                micFields = capturingMic()
            ),
            agentEffectivePriority = 90
        )

        assertEquals(BatteryPressure.LowBattery, plan.pressure)
        assertEquals(RecorderBatteryLifePolicy.AGENT_FACE_SYNC_INTERVAL_MS, plan.agentFaceSyncIntervalMs)
        assertFalse(plan.keepSamsungHrvEnabled)
        assertFalse(plan.keepPassiveMovementEnabled)
        assertTrue(plan.reason.contains("agent_priority_keeps_face_sync"))
    }

    @Test
    fun criticalBatteryCanDisableSamsungHrvRecommendationButNeverMic() {
        val plan = AdaptiveBatteryGovernor.plan(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 5,
                    batteryDrainPercentPerHour = 4.0
                ),
                micFields = capturingMic()
            )
        )

        assertEquals(BatteryPressure.CriticalBattery, plan.pressure)
        assertTrue(plan.micAlwaysOn)
        assertFalse(plan.keepSamsungHrvEnabled)
        assertFalse(plan.keepPassiveMovementEnabled)
        assertEquals(RecorderBatteryLifePolicy.AGENT_FACE_SYNC_INTERVAL_MS, plan.agentFaceSyncIntervalMs)
        assertTrue(plan.reason.contains("agent_face_sync_30m_ceiling"))
        assertTrue(plan.reason.contains("passive_movement_deferred_for_16h"))
        assertEquals(
            RecorderBatteryLifePolicy.HEALTH_PRESENTATION_REFRESH_MIN_MS * 4,
            plan.healthPresentationRefreshMinMs
        )
    }

    @Test
    fun chargingSuppressesAllNonMicSensorsButNeverMic() {
        val plan = AdaptiveBatteryGovernor.plan(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 82,
                    batteryCharging = true,
                    batteryDrainPercentPerHour = 0.0
                ),
                micFields = capturingMic()
            ),
            agentEffectivePriority = 100
        )

        assertEquals(BatteryPressure.Charging, plan.pressure)
        assertTrue(plan.micAlwaysOn)
        assertFalse(plan.nonMicSensorTrackingEnabled)
        assertTrue(plan.chargingSensorSuppressed)
        assertFalse(plan.keepSamsungHrvEnabled)
        assertFalse(plan.keepPassiveMovementEnabled)
        assertTrue(plan.reason.contains(RecorderBatteryLifePolicy.CHARGING_NON_MIC_SENSOR_SUPPRESSION_REASON))
    }

    @Test
    fun userCanTurnOffHealthMonitoringWhileMicStaysOn() {
        val plan = AdaptiveBatteryGovernor.plan(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 82,
                    batteryCharging = false,
                    batteryDrainPercentPerHour = 0.0
                ),
                micFields = capturingMic()
            ),
            healthMonitoringEnabled = false
        )

        assertEquals(BatteryPressure.Normal, plan.pressure)
        assertTrue(plan.micAlwaysOn)
        assertTrue(plan.userHealthMonitoringDisabled)
        assertFalse(plan.nonMicSensorTrackingEnabled)
        assertFalse(plan.keepSamsungHrvEnabled)
        assertFalse(plan.keepPassiveMovementEnabled)
        assertFalse(plan.chargingSensorSuppressed)
        assertEquals(RecorderBatteryLifePolicy.USER_HEALTH_MONITORING_OFF_REASON, plan.sensorSuppressionReason)
        assertTrue(plan.reason.contains(RecorderBatteryLifePolicy.USER_HEALTH_MONITORING_OFF_REASON))
        assertTrue(plan.reason.contains("mic_never_disabled"))
    }

    @Test
    fun userHealthOffReasonWinsWhileCharging() {
        val plan = AdaptiveBatteryGovernor.plan(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(batteryLevel = 50, batteryCharging = true),
                micFields = capturingMic()
            ),
            healthMonitoringEnabled = false
        )

        assertFalse(plan.nonMicSensorTrackingEnabled)
        assertEquals(RecorderBatteryLifePolicy.USER_HEALTH_MONITORING_OFF_REASON, plan.sensorSuppressionReason)
    }

    @Test
    fun healthMonitoringIsOnByDefault() {
        val plan = AdaptiveBatteryGovernor.plan(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(batteryLevel = 82, batteryDrainPercentPerHour = 0.0),
                micFields = capturingMic()
            )
        )

        assertFalse(plan.userHealthMonitoringDisabled)
        assertTrue(plan.nonMicSensorTrackingEnabled)
        assertFalse(plan.reason.contains(RecorderBatteryLifePolicy.USER_HEALTH_MONITORING_OFF_REASON))
    }

    @Test
    fun urgentAgentDoesNotKeepExpensiveSensorsDuringCriticalBattery() {
        val plan = AdaptiveBatteryGovernor.plan(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 7,
                    batteryDrainPercentPerHour = 4.0
                ),
                micFields = capturingMic()
            ),
            agentEffectivePriority = 90
        )

        assertEquals(BatteryPressure.CriticalBattery, plan.pressure)
        assertTrue(plan.micAlwaysOn)
        assertFalse(plan.keepSamsungHrvEnabled)
        assertFalse(plan.keepPassiveMovementEnabled)
        assertTrue(plan.reason.contains("agent_priority_keeps_face_sync"))
        assertTrue(plan.reason.contains("passive_movement_deferred_for_16h"))
    }

    @Test
    fun recoveryEncodingWaitsForStableMicAndSafeBatteryPressure() {
        assertFalse(
            RecoveryEncodingPolicy.canEncode(
                pressure = BatteryPressure.Normal,
                micCapturing = false
            )
        )
        assertFalse(
            RecoveryEncodingPolicy.canEncode(
                pressure = BatteryPressure.ElevatedDrain,
                micCapturing = true
            )
        )
        assertFalse(
            RecoveryEncodingPolicy.canEncode(
                pressure = BatteryPressure.CriticalBattery,
                micCapturing = true
            )
        )
        assertFalse(
            RecoveryEncodingPolicy.canEncode(
                pressure = BatteryPressure.Normal,
                micCapturing = true
            )
        )
        assertTrue(
            RecoveryEncodingPolicy.canEncode(
                pressure = BatteryPressure.Charging,
                micCapturing = true
            )
        )
        assertTrue(
            RecoveryEncodingPolicy.canEncode(
                pressure = BatteryPressure.CriticalBattery,
                micCapturing = false,
                force = true
            )
        )
        assertFalse(
            RecoveryEncodingPolicy.canEncode(
                pressure = BatteryPressure.Normal,
                micCapturing = true,
                batteryPercent = RecoveryEncodingPolicy.BATTERY_TRICKLE_MIN_PERCENT - 1,
                backlogAgeMs = RecoveryEncodingPolicy.BATTERY_TRICKLE_MIN_BACKLOG_AGE_MS,
                timeSinceLastBatteryAttemptMs = RecoveryEncodingPolicy.BATTERY_TRICKLE_COOLDOWN_MS
            )
        )
        assertFalse(
            RecoveryEncodingPolicy.canEncode(
                pressure = BatteryPressure.Normal,
                micCapturing = true,
                batteryPercent = RecoveryEncodingPolicy.BATTERY_TRICKLE_MIN_PERCENT,
                backlogAgeMs = RecoveryEncodingPolicy.BATTERY_TRICKLE_MIN_BACKLOG_AGE_MS - 1,
                timeSinceLastBatteryAttemptMs = RecoveryEncodingPolicy.BATTERY_TRICKLE_COOLDOWN_MS
            )
        )
        assertFalse(
            RecoveryEncodingPolicy.canEncode(
                pressure = BatteryPressure.Normal,
                micCapturing = true,
                batteryPercent = RecoveryEncodingPolicy.BATTERY_TRICKLE_MIN_PERCENT,
                backlogAgeMs = RecoveryEncodingPolicy.BATTERY_TRICKLE_MIN_BACKLOG_AGE_MS,
                timeSinceLastBatteryAttemptMs = RecoveryEncodingPolicy.BATTERY_TRICKLE_COOLDOWN_MS - 1
            )
        )
        assertTrue(
            RecoveryEncodingPolicy.canEncode(
                pressure = BatteryPressure.Normal,
                micCapturing = true,
                batteryPercent = RecoveryEncodingPolicy.BATTERY_TRICKLE_MIN_PERCENT,
                backlogAgeMs = RecoveryEncodingPolicy.BATTERY_TRICKLE_MIN_BACKLOG_AGE_MS,
                timeSinceLastBatteryAttemptMs = RecoveryEncodingPolicy.BATTERY_TRICKLE_COOLDOWN_MS
            )
        )
        assertFalse(RecoveryEncodingPolicy.canContinue(charging = false))
        assertTrue(RecoveryEncodingPolicy.canContinue(charging = true))
        assertTrue(RecoveryEncodingPolicy.canContinue(charging = false, force = true))
        assertTrue(
            RecoveryEncodingPolicy.canContinue(
                charging = false,
                batteryTrickle = true,
                pressure = BatteryPressure.Normal,
                batteryPercent = RecoveryEncodingPolicy.BATTERY_TRICKLE_MIN_PERCENT
            )
        )
        assertFalse(
            RecoveryEncodingPolicy.canContinue(
                charging = false,
                batteryTrickle = true,
                pressure = BatteryPressure.ElevatedDrain,
                batteryPercent = 100
            )
        )
        assertFalse(
            RecoveryEncodingPolicy.canContinue(
                charging = false,
                batteryTrickle = true,
                pressure = BatteryPressure.Normal,
                batteryPercent = RecoveryEncodingPolicy.BATTERY_TRICKLE_MIN_PERCENT - 1
            )
        )
        assertEquals(1_000L, RecoveryEncodingPolicy.CHARGING_POLL_INTERVAL_MS)
    }

    private fun capturingMic() = StatusMicFields(
        recorderServiceRecording = true,
        audioRecordRecordingState = 3,
        audioRecordActive = true,
        micHardwareActive = true,
        micSessionPresent = true,
        micSessionActive = true
    )
}
