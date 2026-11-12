package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.roundToLong

data class BatteryTelemetryRuntime(
    val recorderEnabled: Boolean,
    val recording: Boolean,
    val recorderServiceRecording: Boolean,
    val audioSessionId: Int,
    val audioRecordActive: Boolean,
    val micHardwareActive: Boolean,
    val micSilencedBySystem: Boolean,
    val wakeLockHeld: Boolean,
    val micRearmAttempts: Int,
    val micRearmInFlight: Boolean,
    val audioReadRestartInFlight: Boolean,
    val totalChunks: Int,
    val chunksWithVoice: Int,
    val chunksWithoutVoice: Int,
    val totalPcmBytes: Long,
    val readErrors: Int,
    val pendingLocalChunks: Int,
    val pendingLocalBytes: Long,
    val pendingUploadRunning: Boolean,
    val forceRotateRequested: Boolean,
    val chunkEncodeUploadInFlight: Boolean,
    val durablePcmSnapshotsInFlight: Int,
    val uploadsSucceeded: Int,
    val uploadsFailed: Int,
    val uploadsAttempted: Int,
    val recordingUploadStrategy: String? = null,
    val recordingUploadTrickleIntervalMs: Long = 0L,
    val recordingUploadBatchLimit: Int? = null,
    val recordingUploadPendingAtDecision: Int? = null,
    val recordingUploadExpectedRemainingAfterBatch: Int? = null,
    val recordingUploadBudgetReason: String? = null,
    val recordingUploadLastBatchLimit: Int? = null,
    val recordingUploadLastBatchPendingAtStart: Int? = null,
    val recordingUploadLastBatchAttempted: Int? = null,
    val recordingUploadLastBatchSucceeded: Int? = null,
    val recordingUploadLastBatchFailed: Int? = null,
    val recordingUploadLastBatchRemaining: Int? = null,
    val recordingUploadLastBatchReason: String? = null,
    val driveTransferAttribution: DriveTransferAttributionSnapshot = DriveTransferAttributionSnapshot(),
    val driveStatus: String? = null,
    val driveDiagnostic: DriveDiagnosticSnapshot = DriveDiagnosticSnapshot(),
    val healthUploadStatus: String,
    val healthUploadRunning: Boolean,
    val healthPending: HealthPendingSummary,
    val sampleRateHz: Int,
    val audioReadBufferMs: Long,
    val chunkDurationMs: Long,
    val aacBitRateBps: Int
)

data class BatteryPowerSample(
    val status: Int?,
    val health: Int?,
    val plugged: Int?,
    val voltageMv: Int?,
    val temperatureTenthsC: Int?,
    val currentNowUa: Int?,
    val currentAverageUa: Int?,
    val chargeCounterUah: Int?,
    val energyCounterNwh: Long?
)

object BatteryTelemetryEvent {
    fun toJson(
        reason: String,
        timestampMs: Long,
        snapshot: BatteryDrainSnapshot,
        runtime: BatteryTelemetryRuntime,
        latestHealth: HealthMetricsLatest,
        powerSample: BatteryPowerSample? = null,
        status: ClawHarkStatus? = null,
        payload: AgentFacePayload? = null
    ): JSONObject {
        return JSONObject().apply {
            put("type", "battery_runtime")
            put("timestamp_ms", timestampMs)
            put("reason", reason)
            putBattery(snapshot)
            putBatteryProfile()
            powerSample?.let { putPowerSample(it) }
            putRuntime(runtime)
            HealthEvidenceEventFields.putInto(this, latestHealth, timestampMs)
            putBatteryAttribution(snapshot, runtime, latestHealth, status, payload)
            if (status != null && payload != null) {
                val decision = WatchFaceDecisionSelector.select(status, payload, timestampMs)
                AgentFaceAuditFields.putInto(
                    json = this,
                    payload = payload,
                    nowMs = timestampMs,
                    candidateDynamicState = decision.dynamicCandidate,
                    selectedDynamicState = decision.selectedDynamicFace,
                    competingDynamicState = decision.competingDynamicCandidate,
                    presentationMode = decision.presentation.mode
                )
                AgentExecutorBridgeFields.putInto(
                    json = this,
                    status = status,
                    payload = payload,
                    nowMs = timestampMs,
                    localDynamic = decision.localDynamicCandidate,
                    agentDynamic = decision.agentDynamicCandidate
                )
                WatchFaceDecisionTraceFields.putInto(
                    json = this,
                    surface = "battery_runtime",
                    presentation = decision.presentation,
                    status = status,
                    payload = payload,
                    nowMs = timestampMs,
                    candidateDynamicState = decision.dynamicCandidate,
                    selectedDynamicState = decision.selectedDynamicFace,
                    competingDynamicState = decision.competingDynamicCandidate,
                    localDynamic = decision.localDynamicCandidate,
                    agentDynamic = decision.agentDynamicCandidate,
                    executionDecision = decision.agentExecutionDecision
                )
            }
        }
    }

    private fun JSONObject.putBattery(snapshot: BatteryDrainSnapshot) {
        put("battery_level", snapshot.level)
        put("battery_charging", snapshot.charging)
        put("battery_window_start_ms", snapshot.windowStartMs)
        put("battery_window_start_level", snapshot.windowStartLevel)
        put("battery_window_elapsed_ms", snapshot.elapsedMs)
        put("battery_drain_percent", snapshot.drainPercent)
        put("battery_drain_percent_per_hour", snapshot.drainPercentPerHour)
        put("battery_sample_delta_ms", snapshot.sampleDeltaMs)
        put("battery_sample_drain_percent", snapshot.sampleDrainPercent)
        put("battery_observed_discharge_ms", snapshot.observedDischargeMs)
        put("battery_observed_drain_percent", snapshot.observedDrainPercent)
        put("battery_average_drain_percent_per_hour", snapshot.averageDrainPercentPerHour)
        put("battery_target_runtime_ms", RecorderBatteryLifePolicy.TARGET_RUNTIME_MS)
        put("battery_target_max_drain_percent_per_hour", RecorderBatteryLifePolicy.TARGET_MAX_DRAIN_PERCENT_PER_HOUR)
        val projectionRate = projectionDrainPercentPerHour(snapshot)
        projectionRate?.let { rate ->
            put("battery_projection_drain_percent_per_hour", rate)
            put("battery_projected_remaining_runtime_ms", projectedRemainingRuntimeMs(snapshot.level, rate))
            put(
                "battery_projected_runtime_meets_target",
                rate <= RecorderBatteryLifePolicy.TARGET_MAX_DRAIN_PERCENT_PER_HOUR
            )
            put(
                "battery_drain_over_target_percent_per_hour",
                max(0.0, rate - RecorderBatteryLifePolicy.TARGET_MAX_DRAIN_PERCENT_PER_HOUR)
            )
        }
    }

    private fun projectionDrainPercentPerHour(snapshot: BatteryDrainSnapshot): Double? {
        if (snapshot.charging) return null
        return listOf(snapshot.averageDrainPercentPerHour, snapshot.drainPercentPerHour)
            .firstOrNull { it.isFinite() && it > 0.0 }
    }

    private fun projectedRemainingRuntimeMs(level: Int, drainPercentPerHour: Double): Long {
        if (level <= 0 || !drainPercentPerHour.isFinite() || drainPercentPerHour <= 0.0) return 0L
        return (level * 3_600_000.0 / drainPercentPerHour).roundToLong()
    }

    private fun JSONObject.putBatteryProfile() {
        put("battery_profile_name", "16h_mic_always_on")
        put("recording_upload_interval_ms", RecorderBatteryLifePolicy.RECORDING_UPLOAD_INTERVAL_MS)
        put("recording_upload_policy", RecordingUploadBudgetPolicy.POLICY)
        put("recording_upload_strategy", RecordingUploadBudgetPolicy.STRATEGY)
        put("recording_upload_trickle_interval_ms", RecorderBatteryLifePolicy.RECORDING_UPLOAD_TRICKLE_INTERVAL_MS)
        put(
            "recording_upload_backlog_drain_retry_ms",
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_BACKLOG_DRAIN_RETRY_MS
        )
        put(
            "recording_upload_normal_max_files_per_window",
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_NORMAL_MAX_FILES_PER_WINDOW
        )
        put(
            "recording_upload_charging_max_files_per_window",
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_CHARGING_MAX_FILES_PER_WINDOW
        )
        put(
            "recording_upload_pressure_max_files_per_window",
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_PRESSURE_MAX_FILES_PER_WINDOW
        )
        put(
            "recording_upload_critical_max_files_per_window",
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_CRITICAL_MAX_FILES_PER_WINDOW
        )
        put(
            "recording_upload_force_max_files_per_window",
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_FORCE_MAX_FILES_PER_WINDOW
        )
        put(
            "recording_upload_force_critical_max_files_per_window",
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_FORCE_CRITICAL_MAX_FILES_PER_WINDOW
        )
        put("health_upload_interval_ms", RecorderBatteryLifePolicy.HEALTH_UPLOAD_INTERVAL_MS)
        put("investigation_upload_interval_ms", RecorderBatteryLifePolicy.INVESTIGATION_UPLOAD_INTERVAL_MS)
        put("agent_face_sync_interval_ms", RecorderBatteryLifePolicy.AGENT_FACE_SYNC_INTERVAL_MS)
        put("agent_face_render_interval_ms", RecorderBatteryLifePolicy.AGENT_FACE_RENDER_INTERVAL_MS)
        put("main_activity_refresh_ms", RecorderBatteryLifePolicy.MAIN_ACTIVITY_REFRESH_MS)
        put("startup_recording_upload_enabled", RecorderBatteryLifePolicy.STARTUP_RECORDING_UPLOAD_ENABLED)
        put("startup_health_upload_enabled", RecorderBatteryLifePolicy.STARTUP_HEALTH_UPLOAD_ENABLED)
        put("startup_agent_face_sync_enabled", RecorderBatteryLifePolicy.STARTUP_AGENT_FACE_SYNC_ENABLED)
        put("startup_battery_telemetry_enabled", RecorderBatteryLifePolicy.STARTUP_BATTERY_TELEMETRY_ENABLED)
        put("battery_telemetry_interval_ms", RecorderBatteryLifePolicy.BATTERY_TELEMETRY_INTERVAL_MS)
        put("mic_health_check_interval_ms", RecorderBatteryLifePolicy.MIC_HEALTH_CHECK_INTERVAL_MS)
        put("mic_heartbeat_interval_ms", RecorderBatteryLifePolicy.MIC_HEARTBEAT_INTERVAL_MS)
        put("routine_maintenance_interval_ms", RecorderBatteryLifePolicy.ROUTINE_MAINTENANCE_INTERVAL_MS)
        put("status_snapshot_interval_ms", RecorderBatteryLifePolicy.STATUS_SNAPSHOT_INTERVAL_MS)
        put("audio_progress_log_interval_ms", RecorderBatteryLifePolicy.AUDIO_PROGRESS_LOG_INTERVAL_MS)
        put(
            "watchdog_healthy_restart_interval_ms",
            RecorderBatteryLifePolicy.WATCHDOG_HEALTHY_RESTART_INTERVAL_MS
        )
        put("watchdog_immediate_restart_delay_ms", RecorderBatteryLifePolicy.WATCHDOG_IMMEDIATE_RESTART_DELAY_MS)
        put("health_presentation_refresh_min_ms", RecorderBatteryLifePolicy.HEALTH_PRESENTATION_REFRESH_MIN_MS)
        put("health_presentation_refresh_keepalive_ms", RecorderBatteryLifePolicy.HEALTH_PRESENTATION_REFRESH_KEEPALIVE_MS)
        put("heart_rate_complication_refresh_min_ms", RecorderBatteryLifePolicy.HEART_RATE_COMPLICATION_REFRESH_MIN_MS)
        put(
            "heart_rate_complication_refresh_keepalive_ms",
            RecorderBatteryLifePolicy.HEART_RATE_COMPLICATION_REFRESH_KEEPALIVE_MS
        )
        put("dynamic_face_event_emit_interval_ms", RecorderBatteryLifePolicy.DYNAMIC_FACE_EVENT_EMIT_INTERVAL_MS)
        put("complication_event_emit_interval_ms", RecorderBatteryLifePolicy.COMPLICATION_EVENT_EMIT_INTERVAL_MS)
        put("stress_event_emit_interval_ms", RecorderBatteryLifePolicy.STRESS_EVENT_EMIT_INTERVAL_MS)
        put("stress_event_keepalive_interval_ms", RecorderBatteryLifePolicy.STRESS_EVENT_KEEPALIVE_INTERVAL_MS)
        put("continuous_health_services_measure_enabled", RecorderBatteryLifePolicy.CONTINUOUS_HEALTH_SERVICES_MEASURE_ENABLED)
        put("raw_heart_rate_sensor_fallback_enabled", RecorderBatteryLifePolicy.RAW_HEART_RATE_SENSOR_FALLBACK_ENABLED)
        put("raw_heartbeat_hrv_enabled", RecorderBatteryLifePolicy.RAW_HEARTBEAT_HRV_ENABLED)
        put(
            "samsung_heart_rate_continuous_hrv_enabled",
            RecorderBatteryLifePolicy.SAMSUNG_HEART_RATE_CONTINUOUS_HRV_ENABLED
        )
        put(
            "samsung_eda_continuous_tracking_enabled",
            RecorderBatteryLifePolicy.SAMSUNG_EDA_CONTINUOUS_TRACKING_ENABLED
        )
        put(
            "continuous_samsung_health_sensor_tracking_enabled",
            RecorderBatteryLifePolicy.CONTINUOUS_SAMSUNG_HEALTH_SENSOR_TRACKING_ENABLED
        )
        put(
            "samsung_heart_rate_continuous_hrv_emit_interval_ms",
            RecorderBatteryLifePolicy.SAMSUNG_HEART_RATE_CONTINUOUS_HRV_EMIT_INTERVAL_MS
        )
        put(
            "samsung_heart_rate_continuous_diagnostic_interval_ms",
            RecorderBatteryLifePolicy.SAMSUNG_HEART_RATE_CONTINUOUS_DIAGNOSTIC_INTERVAL_MS
        )
        put("passive_heart_rate_enabled", RecorderBatteryLifePolicy.PASSIVE_HEART_RATE_ENABLED)
        put("passive_user_activity_enabled", RecorderBatteryLifePolicy.PASSIVE_USER_ACTIVITY_ENABLED)
        put("passive_activity_min_update_interval_ms", RecorderBatteryLifePolicy.PASSIVE_ACTIVITY_MIN_UPDATE_INTERVAL_MS)
        put(
            "rejected_activity_diagnostic_min_interval_ms",
            RecorderBatteryLifePolicy.REJECTED_ACTIVITY_DIAGNOSTIC_MIN_INTERVAL_MS
        )
        put("passive_daily_metrics_enabled", RecorderBatteryLifePolicy.PASSIVE_DAILY_METRICS_ENABLED)
        put(
            "accelerometer_movement_summary_enabled",
            RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_SUMMARY_ENABLED
        )
        put(
            "accelerometer_movement_summary_interval_ms",
            RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_SUMMARY_INTERVAL_MS
        )
        put(
            "accelerometer_movement_min_samples",
            RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_MIN_SAMPLES
        )
        put(
            "accelerometer_movement_active_std_g",
            RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_ACTIVE_STD_G
        )
        put(
            "accelerometer_movement_active_max_delta_g",
            RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_ACTIVE_MAX_DELTA_G
        )
    }

    private fun JSONObject.putPowerSample(sample: BatteryPowerSample) {
        sample.status?.let { put("battery_status", it) }
        sample.health?.let { put("battery_health", it) }
        sample.plugged?.let { put("battery_plugged", it) }
        sample.voltageMv?.let { put("battery_voltage_mv", it) }
        sample.temperatureTenthsC?.let {
            put("battery_temperature_tenths_c", it)
            put("battery_temperature_c", it / 10.0)
        }
        sample.currentNowUa?.let { put("battery_current_now_ua", it) }
        sample.currentAverageUa?.let { put("battery_current_average_ua", it) }
        sample.chargeCounterUah?.let { put("battery_charge_counter_uah", it) }
        sample.energyCounterNwh?.let { put("battery_energy_counter_nwh", it) }
    }

    private fun JSONObject.putBatteryAttribution(
        snapshot: BatteryDrainSnapshot,
        runtime: BatteryTelemetryRuntime,
        latestHealth: HealthMetricsLatest,
        status: ClawHarkStatus?,
        payload: AgentFacePayload?
    ) {
        val totalRate = projectionDrainPercentPerHour(snapshot)
            ?: snapshot.averageDrainPercentPerHour.takeIf { it.isFinite() && it > 0.0 }
            ?: snapshot.drainPercentPerHour.takeIf { it.isFinite() && it > 0.0 }
            ?: 0.0
        val audioActive = runtime.recorderEnabled &&
            (runtime.recording || runtime.recorderServiceRecording || runtime.audioRecordActive || runtime.micHardwareActive)
        val uploadActive = runtime.pendingUploadRunning ||
            runtime.chunkEncodeUploadInFlight ||
            runtime.healthUploadRunning ||
            runtime.driveTransferAttribution.sessionActive
        val healthSensorsActive = RecorderBatteryLifePolicy.CONTINUOUS_SAMSUNG_HEALTH_SENSOR_TRACKING_ENABLED ||
            RecorderBatteryLifePolicy.PASSIVE_HEART_RATE_ENABLED ||
            RecorderBatteryLifePolicy.PASSIVE_DAILY_METRICS_ENABLED ||
            latestHealth.samsungHeartRateTrackerStarted == true ||
            latestHealth.heartRateMeasureAvailable ||
            latestHealth.passiveHeartRateAvailable ||
            latestHealth.hrvAvailable ||
            latestHealth.movementActive
        val renderActive = status != null || payload != null
        val buckets = listOf(
            BatteryAttributionBucket("audio", if (audioActive) 1.00 else 0.0),
            BatteryAttributionBucket("upload", if (uploadActive) 1.20 else 0.0),
            BatteryAttributionBucket("health_sensors", if (healthSensorsActive) 0.85 else 0.0),
            BatteryAttributionBucket("render", if (renderActive) 0.35 else 0.10),
            BatteryAttributionBucket("idle", 0.60)
        )
        val totalWeight = buckets.sumOf { it.weight }.takeIf { it > 0.0 } ?: 1.0
        put("battery_attribution_schema_version", 1)
        put("battery_attribution_confidence", "heuristic")
        put("battery_attribution_total_drain_percent_per_hour", totalRate)
        put("battery_attribution_audio_active", audioActive)
        put("battery_attribution_upload_active", uploadActive)
        put("battery_attribution_health_sensors_active", healthSensorsActive)
        put("battery_attribution_render_active", renderActive)
        buckets.forEach { bucket ->
            put("battery_attribution_${bucket.name}_weight", bucket.weight)
            put("battery_attribution_${bucket.name}_percent_per_hour", totalRate * bucket.weight / totalWeight)
        }
        put(
            "battery_attribution_evidence",
            JSONArray(
                buildList {
                    if (audioActive) add("audio=mic_always_on")
                    if (uploadActive) add("upload=active")
                    if (runtime.driveTransferAttribution.hasSession) add("drive_transfer=session_seen")
                    if (healthSensorsActive) add("health_sensors=enabled_or_fresh")
                    if (renderActive) add("render=watchface_decision_available")
                    add("idle=baseline")
                }
            )
        )
    }

    private fun JSONObject.putRuntime(runtime: BatteryTelemetryRuntime) {
        put("recorder_enabled", runtime.recorderEnabled)
        put("recording", runtime.recording)
        put("recorder_service_recording", runtime.recorderServiceRecording)
        put("audio_session_id", runtime.audioSessionId)
        put("audio_record_active", runtime.audioRecordActive)
        put("mic_hardware_active", runtime.micHardwareActive)
        put("mic_silenced_by_system", runtime.micSilencedBySystem)
        put("wake_lock_held", runtime.wakeLockHeld)
        put("mic_rearm_attempts", runtime.micRearmAttempts)
        put("mic_rearm_in_flight", runtime.micRearmInFlight)
        put("audio_read_restart_in_flight", runtime.audioReadRestartInFlight)
        put("total_chunks", runtime.totalChunks)
        put("chunks_with_voice", runtime.chunksWithVoice)
        put("chunks_without_voice", runtime.chunksWithoutVoice)
        put("total_pcm_bytes", runtime.totalPcmBytes)
        put("read_errors", runtime.readErrors)
        put("pending_local_chunks", runtime.pendingLocalChunks)
        put("pending_local_bytes", runtime.pendingLocalBytes)
        put("pending_upload_running", runtime.pendingUploadRunning)
        put("force_rotate_requested", runtime.forceRotateRequested)
        put("chunk_encode_upload_in_flight", runtime.chunkEncodeUploadInFlight)
        put("durable_pcm_snapshots_in_flight", runtime.durablePcmSnapshotsInFlight)
        put("uploads_succeeded", runtime.uploadsSucceeded)
        put("uploads_failed", runtime.uploadsFailed)
        put("uploads_attempted", runtime.uploadsAttempted)
        runtime.recordingUploadStrategy?.takeIf { it.isNotBlank() }?.let {
            put("recording_upload_strategy", it)
        }
        if (runtime.recordingUploadTrickleIntervalMs > 0L) {
            put("recording_upload_trickle_interval_ms", runtime.recordingUploadTrickleIntervalMs)
        }
        runtime.recordingUploadBatchLimit?.let { put("recording_upload_batch_limit", it) }
        runtime.recordingUploadPendingAtDecision?.let { put("recording_upload_pending_at_decision", it) }
        runtime.recordingUploadExpectedRemainingAfterBatch
            ?.let { put("recording_upload_expected_remaining_after_batch", it) }
        runtime.recordingUploadBudgetReason?.takeIf { it.isNotBlank() }
            ?.let { put("recording_upload_budget_reason", it) }
        RecordingUploadBatchEvidence.putInto(
            json = this,
            strategy = runtime.recordingUploadStrategy,
            batchLimit = runtime.recordingUploadBatchLimit,
            pendingAtDecision = runtime.recordingUploadPendingAtDecision,
            expectedRemainingAfterBatch = runtime.recordingUploadExpectedRemainingAfterBatch,
            lastBatchLimit = runtime.recordingUploadLastBatchLimit,
            lastBatchPendingAtStart = runtime.recordingUploadLastBatchPendingAtStart,
            lastBatchAttempted = runtime.recordingUploadLastBatchAttempted,
            lastBatchSucceeded = runtime.recordingUploadLastBatchSucceeded,
            lastBatchFailed = runtime.recordingUploadLastBatchFailed,
            lastBatchRemaining = runtime.recordingUploadLastBatchRemaining,
            lastBatchReason = runtime.recordingUploadLastBatchReason
        )
        runtime.driveStatus?.takeIf { it.isNotBlank() }?.let { put("last_drive_status", it) }
        putDriveDiagnostic(runtime.driveDiagnostic)
        DriveTransferAttributionFields.putInto(this, runtime.driveTransferAttribution)
        put("health_upload_status", runtime.healthUploadStatus)
        put("health_upload_running", runtime.healthUploadRunning)
        put("health_pending_batches", runtime.healthPending.batches)
        put("health_pending_bytes", runtime.healthPending.bytes)
        runtime.healthPending.oldestBatch?.let { put("health_oldest_pending_batch", it) }
        runtime.healthPending.newestBatch?.let { put("health_newest_pending_batch", it) }
        put("sample_rate_hz", runtime.sampleRateHz)
        put("audio_read_buffer_ms", runtime.audioReadBufferMs)
        put("chunk_duration_ms", runtime.chunkDurationMs)
        put("aac_bit_rate_bps", runtime.aacBitRateBps)
    }

    private fun JSONObject.putDriveDiagnostic(diagnostic: DriveDiagnosticSnapshot) {
        put("drive_last_operation", diagnostic.operation)
        put("drive_last_stage", diagnostic.stage)
        diagnostic.success?.let { put("drive_last_success", it) }
        diagnostic.httpCode?.let { put("drive_last_http_code", it) }
        diagnostic.errorKind?.takeIf { it.isNotBlank() }?.let { put("drive_last_error_kind", it) }
        if (diagnostic.atMs > 0L) put("drive_last_diagnostic_at_ms", diagnostic.atMs)
        put("drive_consecutive_failures", diagnostic.consecutiveFailures)
        put("drive_token_refresh_count", diagnostic.tokenRefreshCount)
        put("drive_folder_known", diagnostic.folderKnown)
        diagnostic.accountEmail?.takeIf { it.isNotBlank() }?.let { put("drive_account_email", it) }
        diagnostic.accountDisplayName?.takeIf { it.isNotBlank() }?.let { put("drive_account_display_name", it) }
        diagnostic.accountPermissionId?.takeIf { it.isNotBlank() }?.let { put("drive_account_permission_id", it) }
        if (diagnostic.accountIdentityAtMs > 0L) put("drive_account_identity_at_ms", diagnostic.accountIdentityAtMs)
        diagnostic.accountIdentityErrorKind
            ?.takeIf { it.isNotBlank() }
            ?.let { put("drive_account_identity_error_kind", it) }
    }

    private data class BatteryAttributionBucket(
        val name: String,
        val weight: Double
    )
}
