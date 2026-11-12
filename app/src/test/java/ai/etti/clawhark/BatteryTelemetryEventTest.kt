package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryTelemetryEventTest {
    @Test
    fun batteryRuntimeEventCarriesDrainRecorderAndSensorAuditFields() {
        val now = 60 * 60 * 1000L
        val sampleAtMs = now - 1_000L
        val snapshot = BatteryDrainTracker.observe(
            nowMs = now,
            level = 82,
            charging = false,
            previous = BatteryDrainState(
                windowStartMs = 0L,
                windowStartLevel = 90,
                lastSampleMs = 30 * 60 * 1000L,
                lastSampleLevel = 84,
                observedDischargeMs = 30 * 60 * 1000L,
                observedDrainPercent = 4
            )
        )!!
        val event = BatteryTelemetryEvent.toJson(
            reason = "periodic-status",
            timestampMs = now,
            snapshot = snapshot,
            runtime = BatteryTelemetryRuntime(
                recorderEnabled = true,
                recording = true,
                recorderServiceRecording = true,
                audioSessionId = 42,
                audioRecordActive = true,
                micHardwareActive = true,
                micSilencedBySystem = false,
                wakeLockHeld = true,
                micRearmAttempts = 0,
                micRearmInFlight = false,
                audioReadRestartInFlight = false,
                totalChunks = 3,
                chunksWithVoice = 2,
                chunksWithoutVoice = 1,
                totalPcmBytes = 9_600_000L,
                readErrors = 0,
                pendingLocalChunks = 1,
                pendingLocalBytes = 123_456L,
                pendingUploadRunning = true,
                forceRotateRequested = false,
                chunkEncodeUploadInFlight = true,
                durablePcmSnapshotsInFlight = 1,
                uploadsSucceeded = 7,
                uploadsFailed = 1,
                uploadsAttempted = 8,
                recordingUploadStrategy = RecordingUploadBudgetPolicy.STRATEGY,
                recordingUploadBatchLimit = 1,
                recordingUploadPendingAtDecision = 1,
                recordingUploadExpectedRemainingAfterBatch = 0,
                recordingUploadBudgetReason = "trickle_budgeted+normal+mic_never_disabled",
                driveTransferAttribution = DriveTransferAttributionSnapshot(
                    sessionId = "recording_upload:1000",
                    sessionOperation = "recording_upload",
                    sessionReason = "trickle_budgeted+normal+mic_never_disabled",
                    sessionActive = false,
                    sessionStartedAtMs = 1_000L,
                    sessionUpdatedAtMs = 61_000L,
                    sessionFinishedAtMs = 61_000L,
                    sessionDurationMs = 60_000L,
                    sessionFileCount = 2,
                    sessionSuccessCount = 2,
                    sessionFailureCount = 0,
                    sessionVerifiedCount = 2,
                    sessionBytes = 600_000L,
                    sessionUploadedBytes = 600_000L,
                    sessionSucceededBytes = 600_000L,
                    sessionBatteryStartLevel = 83,
                    sessionBatteryEndLevel = 82,
                    sessionBatteryDeltaPercent = 1,
                    sessionBatteryDrainPercentPerHour = 60.0,
                    lastOperation = "recording_upload",
                    lastDirection = "upload",
                    lastKind = "AudioChunk",
                    lastSuccess = true,
                    lastVerified = true,
                    lastBytes = 300_000L,
                    lastAtMs = 61_000L
                ),
                driveStatus = "FAILED",
                driveDiagnostic = DriveDiagnosticSnapshot(
                    operation = "health_upload",
                    stage = "token",
                    success = false,
                    errorKind = "no_access_token",
                    atMs = sampleAtMs,
                    consecutiveFailures = 3,
                    tokenRefreshCount = 2,
                    folderKnown = false,
                    accountEmail = "watch-uploader@example.com",
                    accountDisplayName = "Watch Uploader",
                    accountPermissionId = "perm123",
                    accountIdentityAtMs = sampleAtMs - 500L
                ),
                healthUploadStatus = "OK 1 batch",
                healthUploadRunning = false,
                healthPending = HealthPendingSummary(
                    batches = 2,
                    bytes = 2048L,
                    oldestBatch = "health_old.jsonl",
                    newestBatch = "health_new.jsonl"
                ),
                sampleRateHz = 16_000,
                audioReadBufferMs = RecorderBatteryLifePolicy.AUDIO_READ_BUFFER_MS,
                chunkDurationMs = RecorderBatteryLifePolicy.AUDIO_CHUNK_DURATION_MS,
                aacBitRateBps = 32_000
            ),
            powerSample = BatteryPowerSample(
                status = 2,
                health = 2,
                plugged = 1,
                voltageMv = 3888,
                temperatureTenthsC = 312,
                currentNowUa = -22_500,
                currentAverageUa = -18_000,
                chargeCounterUah = 320_000,
                energyCounterNwh = 1_240_000L
            ),
            latestHealth = HealthMetricsLatest(
                heartRateAvailable = true,
                heartRateMeasureAvailable = true,
                passiveHeartRateAvailable = true,
                heartRateBpm = 84.0,
                heartRateAtMs = sampleAtMs,
                heartRateSource = "health_services_measure",
                heartRateAvg1mBpm = 84.5,
                heartRateAvg5mBpm = 79.5,
                heartRateSamples1m = 2,
                heartRateSamples5m = 4,
                hrvAvailable = true,
                hrvRmssdMs = 42.0,
                hrvAtMs = sampleAtMs,
                hrvSource = SAMSUNG_HEALTH_SENSOR_HRV_SOURCE,
                hrvSampleQuality = "accepted",
                hrvQuality = 0.92,
                hrvSdnnMs = 31.0,
                hrvPnn50Pct = 37.0,
                hrvAvailabilityReason = "sensor unavailable",
                hrvAvailabilityAtMs = sampleAtMs,
                hrvAvailabilitySource = SAMSUNG_HEALTH_SENSOR_HRV_SOURCE,
                dailyMetricsAvailable = true,
                stepsDaily = 1234.0,
                stepsDailyAtMs = sampleAtMs,
                caloriesDaily = 234.5,
                caloriesDailyAtMs = sampleAtMs,
                distanceDailyM = 987.0,
                distanceDailyMAtMs = sampleAtMs,
                movementActive = true,
                movementAtMs = sampleAtMs,
                stepsPerMin = 22.0,
                stepsPerMinAtMs = sampleAtMs,
                stepsDelta = 11.0,
                stepsDeltaWindowMs = 30_000L,
                passiveActivityAvailable = true,
                activityState = "USER_ACTIVITY_PASSIVE",
                activityAtMs = sampleAtMs,
                stressAvailable = true,
                stressScore = 71,
                stressConfidence = 0.78,
                stressDisplayable = true,
                stressAtMs = sampleAtMs,
                stressModelVersion = HealthMetricsMath.STRESS_MODEL_VERSION,
                stressHeartRateScore = 55.0,
                stressHrvScore = 72.0,
                stressHeartRateWeight = 0.32,
                stressHrvWeight = 0.62,
                stressSignalAlignment = "aligned_high",
                stressSignalConfidenceAdjustment = 0.04,
                stressSignalSkewMs = 0L,
                healthCapabilitiesAtMs = sampleAtMs,
                androidSensorCapabilitiesAtMs = sampleAtMs,
                healthServicesMeasureDataTypes = listOf("HeartRate"),
                healthServicesPassiveDataTypes = listOf("Daily Steps", "Daily Calories"),
                heartRateMeasureSupported = true,
                heartRatePassiveSupported = true,
                dailyStepsSupported = true,
                dailyCaloriesSupported = true,
                rawHeartBeatSensorAvailable = false,
                rawHeartRateSensorAvailable = true,
                rawHeartRateSensorName = "HeartRate",
                samsungHealthSensorSdkAvailable = true,
                samsungHealthPlatformConnected = true,
                samsungHeartRateIbiSupported = true,
                samsungHeartRateTrackerStarted = true,
                samsungHealthSensorTrackerTypes = listOf("HEART_RATE_CONTINUOUS"),
                samsungHealthSensorStartedTrackerTypes = listOf("HEART_RATE_CONTINUOUS")
            )
        )

        assertEquals("battery_runtime", event.getString("type"))
        assertEquals("periodic-status", event.getString("reason"))
        assertEquals(82, event.getInt("battery_level"))
        assertFalse(event.getBoolean("battery_charging"))
        assertEquals(8, event.getInt("battery_drain_percent"))
        assertEquals(8.0, event.getDouble("battery_drain_percent_per_hour"), 0.01)
        assertEquals(6, event.getInt("battery_observed_drain_percent"))
        assertEquals(6.0, event.getDouble("battery_average_drain_percent_per_hour"), 0.01)
        assertEquals(16 * 60 * 60 * 1000L, event.getLong("battery_target_runtime_ms"))
        assertEquals(5.625, event.getDouble("battery_target_max_drain_percent_per_hour"), 0.001)
        assertEquals("16h_mic_always_on", event.getString("battery_profile_name"))
        assertEquals(RecorderBatteryLifePolicy.RECORDING_UPLOAD_INTERVAL_MS, event.getLong("recording_upload_interval_ms"))
        assertEquals(RecordingUploadBudgetPolicy.POLICY, event.getString("recording_upload_policy"))
        assertEquals(RecordingUploadBudgetPolicy.STRATEGY, event.getString("recording_upload_strategy"))
        assertEquals(1, event.getInt("recording_upload_batch_limit"))
        assertEquals(1, event.getInt("recording_upload_last_batch_limit"))
        assertEquals(1, event.getInt("recording_upload_last_batch_pending_at_start"))
        assertEquals(0, event.getInt("recording_upload_last_batch_attempted"))
        assertEquals(0, event.getInt("recording_upload_last_batch_succeeded"))
        assertEquals(0, event.getInt("recording_upload_last_batch_failed"))
        assertEquals(1, event.getInt("recording_upload_last_batch_remaining"))
        assertEquals(
            RecordingUploadBatchEvidence.NO_BATCH_ATTEMPTED_REASON,
            event.getString("recording_upload_last_batch_reason")
        )
        assertEquals(
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_TRICKLE_INTERVAL_MS,
            event.getLong("recording_upload_trickle_interval_ms")
        )
        assertEquals(
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_BACKLOG_DRAIN_RETRY_MS,
            event.getLong("recording_upload_backlog_drain_retry_ms")
        )
        assertEquals(
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_NORMAL_MAX_FILES_PER_WINDOW,
            event.getInt("recording_upload_normal_max_files_per_window")
        )
        assertEquals(
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_CHARGING_MAX_FILES_PER_WINDOW,
            event.getInt("recording_upload_charging_max_files_per_window")
        )
        assertEquals(
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_PRESSURE_MAX_FILES_PER_WINDOW,
            event.getInt("recording_upload_pressure_max_files_per_window")
        )
        assertEquals(
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_CRITICAL_MAX_FILES_PER_WINDOW,
            event.getInt("recording_upload_critical_max_files_per_window")
        )
        assertEquals(
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_FORCE_MAX_FILES_PER_WINDOW,
            event.getInt("recording_upload_force_max_files_per_window")
        )
        assertEquals(
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_FORCE_CRITICAL_MAX_FILES_PER_WINDOW,
            event.getInt("recording_upload_force_critical_max_files_per_window")
        )
        assertEquals(RecorderBatteryLifePolicy.HEALTH_UPLOAD_INTERVAL_MS, event.getLong("health_upload_interval_ms"))
        assertEquals(RecorderBatteryLifePolicy.INVESTIGATION_UPLOAD_INTERVAL_MS, event.getLong("investigation_upload_interval_ms"))
        assertEquals(RecorderBatteryLifePolicy.AGENT_FACE_SYNC_INTERVAL_MS, event.getLong("agent_face_sync_interval_ms"))
        assertEquals(RecorderBatteryLifePolicy.AGENT_FACE_RENDER_INTERVAL_MS, event.getLong("agent_face_render_interval_ms"))
        assertEquals(RecorderBatteryLifePolicy.MAIN_ACTIVITY_REFRESH_MS, event.getLong("main_activity_refresh_ms"))
        assertTrue(event.getBoolean("startup_recording_upload_enabled"))
        assertTrue(event.getBoolean("startup_health_upload_enabled"))
        assertTrue(event.getBoolean("startup_agent_face_sync_enabled"))
        assertTrue(event.getBoolean("startup_battery_telemetry_enabled"))
        assertEquals(RecorderBatteryLifePolicy.BATTERY_TELEMETRY_INTERVAL_MS, event.getLong("battery_telemetry_interval_ms"))
        assertEquals(RecorderBatteryLifePolicy.MIC_HEALTH_CHECK_INTERVAL_MS, event.getLong("mic_health_check_interval_ms"))
        assertEquals(RecorderBatteryLifePolicy.MIC_HEARTBEAT_INTERVAL_MS, event.getLong("mic_heartbeat_interval_ms"))
        assertEquals(
            RecorderBatteryLifePolicy.ROUTINE_MAINTENANCE_INTERVAL_MS,
            event.getLong("routine_maintenance_interval_ms")
        )
        assertEquals(RecorderBatteryLifePolicy.STATUS_SNAPSHOT_INTERVAL_MS, event.getLong("status_snapshot_interval_ms"))
        assertEquals(RecorderBatteryLifePolicy.AUDIO_PROGRESS_LOG_INTERVAL_MS, event.getLong("audio_progress_log_interval_ms"))
        assertEquals(
            RecorderBatteryLifePolicy.WATCHDOG_HEALTHY_RESTART_INTERVAL_MS,
            event.getLong("watchdog_healthy_restart_interval_ms")
        )
        assertEquals(
            RecorderBatteryLifePolicy.WATCHDOG_IMMEDIATE_RESTART_DELAY_MS,
            event.getLong("watchdog_immediate_restart_delay_ms")
        )
        assertEquals(RecorderBatteryLifePolicy.DYNAMIC_FACE_EVENT_EMIT_INTERVAL_MS, event.getLong("dynamic_face_event_emit_interval_ms"))
        assertEquals(RecorderBatteryLifePolicy.COMPLICATION_EVENT_EMIT_INTERVAL_MS, event.getLong("complication_event_emit_interval_ms"))
        assertEquals(RecorderBatteryLifePolicy.STRESS_EVENT_EMIT_INTERVAL_MS, event.getLong("stress_event_emit_interval_ms"))
        assertEquals(
            RecorderBatteryLifePolicy.STRESS_EVENT_KEEPALIVE_INTERVAL_MS,
            event.getLong("stress_event_keepalive_interval_ms")
        )
        assertFalse(event.getBoolean("continuous_health_services_measure_enabled"))
        assertFalse(event.getBoolean("raw_heart_rate_sensor_fallback_enabled"))
        assertFalse(event.getBoolean("raw_heartbeat_hrv_enabled"))
        assertTrue(event.getBoolean("samsung_heart_rate_continuous_hrv_enabled"))
        assertFalse(event.getBoolean("samsung_eda_continuous_tracking_enabled"))
        assertTrue(event.getBoolean("continuous_samsung_health_sensor_tracking_enabled"))
        assertEquals(
            RecorderBatteryLifePolicy.SAMSUNG_HEART_RATE_CONTINUOUS_HRV_EMIT_INTERVAL_MS,
            event.getLong("samsung_heart_rate_continuous_hrv_emit_interval_ms")
        )
        assertEquals(
            RecorderBatteryLifePolicy.SAMSUNG_HEART_RATE_CONTINUOUS_DIAGNOSTIC_INTERVAL_MS,
            event.getLong("samsung_heart_rate_continuous_diagnostic_interval_ms")
        )
        assertTrue(event.getBoolean("passive_heart_rate_enabled"))
        assertTrue(event.getBoolean("passive_user_activity_enabled"))
        assertEquals(
            RecorderBatteryLifePolicy.PASSIVE_ACTIVITY_MIN_UPDATE_INTERVAL_MS,
            event.getLong("passive_activity_min_update_interval_ms")
        )
        assertEquals(
            RecorderBatteryLifePolicy.REJECTED_ACTIVITY_DIAGNOSTIC_MIN_INTERVAL_MS,
            event.getLong("rejected_activity_diagnostic_min_interval_ms")
        )
        assertTrue(event.getBoolean("passive_daily_metrics_enabled"))
        assertTrue(event.getBoolean("accelerometer_movement_summary_enabled"))
        assertEquals(
            RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_SUMMARY_INTERVAL_MS,
            event.getLong("accelerometer_movement_summary_interval_ms")
        )
        assertEquals(
            RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_MIN_SAMPLES,
            event.getInt("accelerometer_movement_min_samples")
        )
        assertEquals(
            RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_ACTIVE_STD_G,
            event.getDouble("accelerometer_movement_active_std_g"),
            0.001
        )
        assertEquals(
            RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_ACTIVE_MAX_DELTA_G,
            event.getDouble("accelerometer_movement_active_max_delta_g"),
            0.001
        )
        assertEquals(6.0, event.getDouble("battery_projection_drain_percent_per_hour"), 0.01)
        assertEquals(49_200_000L, event.getLong("battery_projected_remaining_runtime_ms"))
        assertFalse(event.getBoolean("battery_projected_runtime_meets_target"))
        assertEquals(0.375, event.getDouble("battery_drain_over_target_percent_per_hour"), 0.001)
        assertEquals(1, event.getInt("battery_attribution_schema_version"))
        assertEquals("heuristic", event.getString("battery_attribution_confidence"))
        assertEquals(6.0, event.getDouble("battery_attribution_total_drain_percent_per_hour"), 0.01)
        assertTrue(event.getBoolean("battery_attribution_audio_active"))
        assertTrue(event.getBoolean("battery_attribution_upload_active"))
        assertTrue(event.getBoolean("battery_attribution_health_sensors_active"))
        assertFalse(event.getBoolean("battery_attribution_render_active"))
        assertTrue(event.getDouble("battery_attribution_audio_percent_per_hour") > 0.0)
        assertTrue(event.getDouble("battery_attribution_upload_percent_per_hour") > 0.0)
        assertTrue(event.getDouble("battery_attribution_health_sensors_percent_per_hour") > 0.0)
        assertTrue(event.getDouble("battery_attribution_idle_percent_per_hour") > 0.0)
        assertTrue(event.getJSONArray("battery_attribution_evidence").toString().contains("audio=mic_always_on"))
        assertEquals(2, event.getInt("battery_status"))
        assertEquals(1, event.getInt("battery_plugged"))
        assertEquals(3888, event.getInt("battery_voltage_mv"))
        assertEquals(31.2, event.getDouble("battery_temperature_c"), 0.001)
        assertEquals(-22_500, event.getInt("battery_current_now_ua"))
        assertEquals(-18_000, event.getInt("battery_current_average_ua"))
        assertEquals(320_000, event.getInt("battery_charge_counter_uah"))
        assertEquals(1_240_000L, event.getLong("battery_energy_counter_nwh"))
        assertTrue(event.getBoolean("recording"))
        assertTrue(event.getBoolean("wake_lock_held"))
        assertEquals(9_600_000L, event.getLong("total_pcm_bytes"))
        assertTrue(event.getBoolean("pending_upload_running"))
        assertTrue(event.getBoolean("chunk_encode_upload_in_flight"))
        assertEquals(1, event.getInt("durable_pcm_snapshots_in_flight"))
        assertEquals("FAILED", event.getString("last_drive_status"))
        assertEquals("health_upload", event.getString("drive_last_operation"))
        assertEquals("token", event.getString("drive_last_stage"))
        assertFalse(event.getBoolean("drive_last_success"))
        assertEquals("no_access_token", event.getString("drive_last_error_kind"))
        assertEquals(sampleAtMs, event.getLong("drive_last_diagnostic_at_ms"))
        assertEquals(3, event.getInt("drive_consecutive_failures"))
        assertEquals(2, event.getInt("drive_token_refresh_count"))
        assertFalse(event.getBoolean("drive_folder_known"))
        assertEquals("watch-uploader@example.com", event.getString("drive_account_email"))
        assertEquals("Watch Uploader", event.getString("drive_account_display_name"))
        assertEquals("perm123", event.getString("drive_account_permission_id"))
        assertEquals(sampleAtMs - 500L, event.getLong("drive_account_identity_at_ms"))
        assertEquals(1, event.getInt("drive_transfer_attribution_schema_version"))
        assertEquals("recording_upload:1000", event.getString("drive_transfer_session_id"))
        assertEquals("recording_upload", event.getString("drive_transfer_session_operation"))
        assertEquals(2, event.getInt("drive_transfer_session_file_count"))
        assertEquals(600_000L, event.getLong("drive_transfer_session_bytes"))
        assertEquals(600_000L, event.getLong("drive_transfer_session_uploaded_bytes"))
        assertEquals(1, event.getInt("drive_transfer_session_battery_delta_percent"))
        assertEquals(60.0, event.getDouble("drive_transfer_session_battery_drain_percent_per_hour"), 0.001)
        assertEquals("AudioChunk", event.getString("drive_transfer_last_kind"))
        assertEquals(16_000, event.getInt("sample_rate_hz"))
        assertEquals(RecorderBatteryLifePolicy.AUDIO_READ_BUFFER_MS, event.getLong("audio_read_buffer_ms"))
        assertEquals(RecorderBatteryLifePolicy.AUDIO_CHUNK_DURATION_MS, event.getLong("chunk_duration_ms"))
        assertEquals(32_000, event.getInt("aac_bit_rate_bps"))
        assertEquals(2, event.getInt("health_pending_batches"))
        assertEquals("HeartRate", event.getJSONArray("health_services_measure_data_types").getString(0))
        assertEquals("Daily Steps", event.getJSONArray("health_services_passive_data_types").getString(0))
        assertFalse(event.getBoolean("raw_heart_beat_sensor_available"))
        assertTrue(event.getBoolean("raw_heart_rate_sensor_available"))
        assertEquals("HeartRate", event.getString("raw_heart_rate_sensor_name"))
        assertEquals(84.0, event.getDouble("heart_rate_bpm"), 0.001)
        assertEquals("sensor unavailable", event.getString("hrv_availability_reason"))
        assertEquals(42.0, event.getDouble("hrv_rmssd_ms"), 0.001)
        assertEquals(SAMSUNG_HEALTH_SENSOR_HRV_SOURCE, event.getString("hrv_source"))
        assertEquals(31.0, event.getDouble("hrv_sdnn_ms"), 0.001)
        assertEquals(37.0, event.getDouble("hrv_pnn50_pct"), 0.001)
        assertEquals("steps_per_min", event.getString("movement_source"))
        assertEquals(22.0, event.getDouble("steps_per_min"), 0.001)
        assertEquals(1234.0, event.getDouble("steps_daily"), 0.001)
        assertEquals(71, event.getInt("stress_score"))
        assertEquals(0.78, event.getDouble("stress_confidence"), 0.001)
        assertEquals("aligned_high", event.getString("stress_signal_alignment"))
        val stressSignal = event.getJSONArray("stress_signal").toString()
        assertTrue(stressSignal.contains("\"hr=84\""))
        assertTrue(stressSignal.contains("\"rmssd=42\""))
        assertTrue(stressSignal.contains("\"movement=active\""))
        assertTrue(stressSignal.contains("\"steps_per_min=22.0\""))
    }

    @Test
    fun batteryRuntimeEventFlagsDrainAboveSixteenHourTarget() {
        val snapshot = BatteryDrainTracker.observe(
            nowMs = 60 * 60 * 1000L,
            level = 50,
            charging = false,
            previous = BatteryDrainState(
                windowStartMs = 0L,
                windowStartLevel = 70,
                lastSampleMs = 30 * 60 * 1000L,
                lastSampleLevel = 60,
                observedDischargeMs = 30 * 60 * 1000L,
                observedDrainPercent = 10
            )
        )!!

        val event = BatteryTelemetryEvent.toJson(
            reason = "watch5-battery-lab",
            timestampMs = 60 * 60 * 1000L,
            snapshot = snapshot,
            runtime = BatteryTelemetryRuntime(
                recorderEnabled = true,
                recording = true,
                recorderServiceRecording = true,
                audioSessionId = 99,
                audioRecordActive = true,
                micHardwareActive = true,
                micSilencedBySystem = false,
                wakeLockHeld = true,
                micRearmAttempts = 0,
                micRearmInFlight = false,
                audioReadRestartInFlight = false,
                totalChunks = 6,
                chunksWithVoice = 3,
                chunksWithoutVoice = 3,
                totalPcmBytes = 19_200_000L,
                readErrors = 0,
                pendingLocalChunks = 6,
                pendingLocalBytes = 600_000L,
                pendingUploadRunning = false,
                forceRotateRequested = false,
                chunkEncodeUploadInFlight = false,
                durablePcmSnapshotsInFlight = 0,
                uploadsSucceeded = 0,
                uploadsFailed = 0,
                uploadsAttempted = 0,
                healthUploadStatus = "OK 0 batch",
                healthUploadRunning = false,
                healthPending = HealthPendingSummary(
                    batches = 0,
                    bytes = 0L
                ),
                sampleRateHz = 16_000,
                audioReadBufferMs = RecorderBatteryLifePolicy.AUDIO_READ_BUFFER_MS,
                chunkDurationMs = RecorderBatteryLifePolicy.AUDIO_CHUNK_DURATION_MS,
                aacBitRateBps = 32_000
            ),
            latestHealth = HealthMetricsLatest()
        )

        assertEquals(20.0, event.getDouble("battery_projection_drain_percent_per_hour"), 0.001)
        assertEquals(9_000_000L, event.getLong("battery_projected_remaining_runtime_ms"))
        assertFalse(event.getBoolean("battery_projected_runtime_meets_target"))
        assertEquals(14.375, event.getDouble("battery_drain_over_target_percent_per_hour"), 0.001)
        assertTrue(event.getBoolean("recording"))
        assertTrue(event.getBoolean("mic_hardware_active"))
    }

    @Test
    fun batteryRuntimeEventCarriesAgentExecutorAndAdaptiveBatteryEvidence() {
        val now = 2 * 60 * 60 * 1000L
        val snapshot = BatteryDrainTracker.observe(
            nowMs = now,
            level = 76,
            charging = false,
            previous = BatteryDrainState(
                windowStartMs = 0L,
                windowStartLevel = 84,
                lastSampleMs = 60 * 60 * 1000L,
                lastSampleLevel = 80,
                observedDischargeMs = 60 * 60 * 1000L,
                observedDrainPercent = 4
            )
        )!!
        val event = BatteryTelemetryEvent.toJson(
            reason = "hourly-proof",
            timestampMs = now,
            snapshot = snapshot,
            runtime = BatteryTelemetryRuntime(
                recorderEnabled = true,
                recording = true,
                recorderServiceRecording = true,
                audioSessionId = 7,
                audioRecordActive = true,
                micHardwareActive = true,
                micSilencedBySystem = false,
                wakeLockHeld = true,
                micRearmAttempts = 0,
                micRearmInFlight = false,
                audioReadRestartInFlight = false,
                totalChunks = 4,
                chunksWithVoice = 4,
                chunksWithoutVoice = 0,
                totalPcmBytes = 12_800_000L,
                readErrors = 0,
                pendingLocalChunks = 1,
                pendingLocalBytes = 320_000L,
                pendingUploadRunning = false,
                forceRotateRequested = false,
                chunkEncodeUploadInFlight = false,
                durablePcmSnapshotsInFlight = 0,
                uploadsSucceeded = 2,
                uploadsFailed = 0,
                uploadsAttempted = 2,
                driveStatus = "OK",
                healthUploadStatus = "OK 0 batch",
                healthUploadRunning = false,
                healthPending = HealthPendingSummary(batches = 0, bytes = 0L),
                sampleRateHz = 16_000,
                audioReadBufferMs = RecorderBatteryLifePolicy.AUDIO_READ_BUFFER_MS,
                chunkDurationMs = RecorderBatteryLifePolicy.AUDIO_CHUNK_DURATION_MS,
                aacBitRateBps = 32_000
            ),
            latestHealth = HealthMetricsLatest(
                heartRateAvailable = true,
                heartRateBpm = 78.0,
                heartRateAtMs = now - 1_000L,
                heartRateSource = "health_services_passive",
                hrvAvailable = true,
                hrvRmssdMs = 38.0,
                hrvAtMs = now - 1_000L,
                hrvSource = SAMSUNG_HEALTH_SENSOR_HRV_SOURCE,
                hrvSampleQuality = "accepted"
            ),
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 1,
                uploadFields = StatusUploadFields(driveLastSuccess = true),
                micFields = StatusMicFields(
                    recorderServiceRecording = true,
                    audioRecordActive = true,
                    micHardwareActive = true,
                    micSessionPresent = true,
                    micSessionActive = true,
                    micSessionObservable = true
                ),
                batteryFields = StatusBatteryFields(
                    batteryLevel = 76,
                    batteryCharging = false,
                    batteryDrainPercentPerHour = 4.0
                ),
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 78.0,
                    heartRateAtMs = now - 1_000L,
                    heartRateSource = "health_services_passive",
                    heartRateSampleQuality = "accepted"
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvRmssdMs = 38.0,
                    hrvAtMs = now - 1_000L,
                    hrvSource = SAMSUNG_HEALTH_SENSOR_HRV_SOURCE,
                    hrvSampleQuality = "accepted"
                ),
                movementFields = StatusMovementFields(
                    activityState = "STILL",
                    activityAtMs = now - 1_000L
                ),
                watchIdentity = StatusWatchIdentity(
                    watchManufacturer = "samsung",
                    watchModel = "SM-R920"
                )
            ),
            payload = AgentFacePayload(
                headline = "Focus",
                message = "Do the next thing Agent chose.",
                mode = "focus",
                priority = "normal",
                feedbackKey = "battery-proof",
                updatedAtMs = now - 1_000L,
                watchFaceLines = listOf("Focus", "Next", "Now")
            )
        )

        assertEquals(1, event.getInt("agent_executor_schema_version"))
        assertEquals("Agent", event.getString("agent_decision_authority"))
        assertEquals("DirectAgentExecutor", event.getString("watch_executor_role"))
        assertEquals("ExecuteAgent", event.getString("agent_execution_outcome"))
        assertEquals("Focus", event.getString("agent_face_headline"))
        assertEquals(3, event.getInt("agent_face_visible_watchface_line_count"))
        assertEquals(1, event.getInt("watchface_decision_trace_schema_version"))
        assertEquals("battery_runtime", event.getString("watchface_decision_trace_surface"))
        assertEquals("Agent", event.getString("watchface_decision_trace_owner"))
        assertEquals("ExecuteAgent", event.getString("watchface_decision_trace_outcome"))
        assertEquals("Agent", event.getString("watchface_decision_trace_decision_authority"))
        assertEquals("DirectAgentExecutor", event.getString("watchface_decision_trace_executor_role"))
        assertEquals("focus", event.getString("watchface_decision_trace_executed_mode"))
        assertEquals("battery-proof", event.getString("watchface_decision_trace_feedback_key"))
        assertTrue(event.getBoolean("watchface_decision_trace_agent_is_authority"))
        assertTrue(event.getBoolean("watchface_decision_trace_agent_present"))
        assertTrue(event.getBoolean("watchface_decision_trace_payload_drive_backed"))
        assertFalse(event.getBoolean("watchface_decision_trace_payload_expired"))
        assertTrue(event.getBoolean("watchface_decision_trace_evidence_present"))
        assertTrue(event.getInt("watchface_decision_trace_visible_line_count") >= AgentFaceVisibleLines.MIN_LINES)
        assertEquals("Capturing", event.getString("mic_contract_state"))
        assertTrue(event.getBoolean("mic_contract_capturing"))
        assertEquals("Normal", event.getString("adaptive_battery_pressure"))
        assertTrue(event.getBoolean("adaptive_battery_mic_always_on"))
        assertEquals(
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_TRICKLE_INTERVAL_MS,
            event.getLong("adaptive_battery_recording_upload_interval_ms")
        )
        assertEquals(
            RecordingUploadBudgetPolicy.STRATEGY,
            event.getString("adaptive_battery_recording_upload_strategy")
        )
        assertEquals(
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_NORMAL_MAX_FILES_PER_WINDOW,
            event.getInt("adaptive_battery_recording_upload_max_files_per_window")
        )
        assertEquals(
            RecorderBatteryLifePolicy.HEALTH_UPLOAD_INTERVAL_MS,
            event.getLong("adaptive_battery_health_upload_interval_ms")
        )
        assertEquals(
            RecorderBatteryLifePolicy.INVESTIGATION_UPLOAD_INTERVAL_MS,
            event.getLong("adaptive_battery_investigation_upload_interval_ms")
        )
        assertEquals(
            RecorderBatteryLifePolicy.AGENT_FACE_SYNC_INTERVAL_MS,
            event.getLong("adaptive_battery_agent_face_sync_interval_ms")
        )
        assertEquals(
            RecorderBatteryLifePolicy.HEALTH_PRESENTATION_REFRESH_MIN_MS,
            event.getLong("adaptive_battery_health_presentation_refresh_min_ms")
        )
        assertEquals("Samsung", event.getString("watch_family"))
        assertEquals("Proven", event.getString("capability_microphone"))
        assertEquals("Still", event.getString("movement_mode"))
    }
}
