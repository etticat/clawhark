package ai.etti.clawhark

import org.json.JSONObject

object AdaptiveBatteryEvidenceFields {
    fun putInto(
        json: JSONObject,
        status: ClawHarkStatus,
        micDecision: MicContractDecision = MicExecutionContract.evaluate(status),
        agentEffectivePriority: Int = DynamicFacePriority.DEFAULT_AGENT_PRIORITY
    ) {
        putInto(
            json = json,
            plan = AdaptiveBatteryGovernor.plan(
                status = status,
                agentEffectivePriority = agentEffectivePriority,
                micDecision = micDecision
            )
        )
    }

    fun putInto(json: JSONObject, plan: AdaptiveBatteryPlan) {
        json.put("adaptive_battery_pressure", plan.pressure.name)
        json.put("adaptive_battery_mic_always_on", plan.micAlwaysOn)
        json.put("adaptive_battery_recording_upload_interval_ms", plan.recordingUploadIntervalMs)
        json.put("adaptive_battery_recording_upload_strategy", RecordingUploadBudgetPolicy.STRATEGY)
        json.put(
            "adaptive_battery_recording_upload_max_files_per_window",
            RecordingUploadBudgetPolicy.maxFilesPerWindow(plan.pressure)
        )
        json.put("adaptive_battery_health_upload_interval_ms", plan.healthUploadIntervalMs)
        json.put("adaptive_battery_investigation_upload_interval_ms", plan.investigationUploadIntervalMs)
        json.put("adaptive_battery_agent_face_sync_interval_ms", plan.agentFaceSyncIntervalMs)
        json.put("adaptive_battery_health_presentation_refresh_min_ms", plan.healthPresentationRefreshMinMs)
        json.put("adaptive_battery_non_mic_sensor_tracking_enabled", plan.nonMicSensorTrackingEnabled)
        json.put(
            "adaptive_battery_charging_sensor_suppression_enabled",
            RecorderBatteryLifePolicy.CHARGING_NON_MIC_SENSOR_SUPPRESSION_ENABLED
        )
        json.put("adaptive_battery_charging_sensor_suppressed", plan.chargingSensorSuppressed)
        json.put(
            "adaptive_battery_charging_sensor_suppression_reason",
            RecorderBatteryLifePolicy.CHARGING_NON_MIC_SENSOR_SUPPRESSION_REASON
        )
        json.put("adaptive_battery_user_health_monitoring_disabled", plan.userHealthMonitoringDisabled)
        json.put("adaptive_battery_keep_samsung_hrv_enabled", plan.keepSamsungHrvEnabled)
        json.put("adaptive_battery_keep_passive_movement_enabled", plan.keepPassiveMovementEnabled)
        json.put("adaptive_battery_reason", plan.reason)
    }
}
