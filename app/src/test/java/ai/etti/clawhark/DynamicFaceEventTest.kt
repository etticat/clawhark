package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DynamicFaceEventTest {
    @Test
    fun faceEventIncludesRuntimeRecorderMicAndBatteryFields() {
        val nowMs = 100_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 4,
            uploadFields = StatusUploadFields(
                uploadsSucceeded = 12,
                uploadsFailed = 1,
                uploadsAttempted = 13,
                driveStatus = "FAILED",
                lastUnexpected = "AudioRead restart active"
            ),
            micFields = StatusMicFields(
                micSilencedBySystem = false,
                recorderServiceRecording = true,
                audioRecordRecordingState = 3,
                audioRecordActive = true,
                micHardwareActive = false,
                micSessionPresent = false,
                micSessionActive = false,
                micSessionObservable = true,
                audioReadRestartInFlight = true
            ),
            batteryFields = StatusBatteryFields(
                batteryLevel = 18,
                batteryCharging = false,
                batteryDrainPercentPerHour = 8.0
            )
        )

        val event = DynamicFaceEvent.toJson(
            state = null,
            status = status,
            payload = AgentFacePayload.EMPTY,
            nowMs = nowMs,
            triggerEvent = "audio-read-restart"
        )

        assertEquals("dynamic_face", event.getString("type"))
        assertTrue(event.getBoolean("recording"))
        assertEquals(4, event.getInt("pending_local_chunks"))
        assertEquals(12, event.getInt("uploads_succeeded"))
        assertEquals(1, event.getInt("uploads_failed"))
        assertEquals(13, event.getInt("uploads_attempted"))
        assertTrue(event.getBoolean("recording_upload_warning"))
        assertEquals("FAILED", event.getString("last_drive_status"))
        assertEquals("AudioRead restart active", event.getString("last_unexpected_status"))
        assertFalse(event.getBoolean("mic_silenced_by_system"))
        assertTrue(event.getBoolean("recorder_service_recording"))
        assertEquals(3, event.getInt("audio_record_recording_state"))
        assertTrue(event.getBoolean("audio_record_active"))
        assertFalse(event.getBoolean("mic_hardware_active"))
        assertFalse(event.getBoolean("mic_session_present"))
        assertFalse(event.getBoolean("mic_session_active"))
        assertTrue(event.getBoolean("mic_session_observable"))
        assertTrue(event.getBoolean("audio_read_restart_in_flight"))
        assertEquals(18, event.getInt("battery_level"))
        assertFalse(event.getBoolean("battery_charging"))
        assertEquals(8.0, event.getDouble("battery_drain_percent_per_hour"), 0.001)
    }

    @Test
    fun faceEventUsesLatestHealthForAndroidSensorCapabilityEvidence() {
        val nowMs = 100_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            hrvFields = StatusHrvFields(
                hrvAvailable = false
            ),
            healthCapabilityFields = StatusHealthCapabilityFields(
                rawHeartBeatSensorAvailable = true,
                rawHeartBeatSensorName = "Pixel raw beat"
            )
        )
        val latestHealth = HealthMetricsLatest(
            hrvAvailable = false,
            rawHeartBeatSensorAvailable = true,
            rawHeartBeatSensorName = "Pixel raw beat",
            androidSensorCapabilitiesAtMs = 99_000L,
            status = "tracking"
        )

        val event = DynamicFaceEvent.toJson(
            state = null,
            status = status,
            payload = AgentFacePayload.EMPTY,
            nowMs = nowMs,
            triggerEvent = "health-refresh",
            latestHealth = latestHealth
        )

        assertEquals(99_000L, event.getLong("android_sensor_capabilities_at_ms"))
        assertTrue(event.getBoolean("raw_heart_beat_sensor_available"))
        assertFalse(event.has("raw_heart_beat_sensor_name"))
        assertEquals("waiting_for_beat_events", event.getString("hrv_presentation_reason"))
        assertEquals(
            listOf(
                "hrv_unavailable_reason=waiting_for_beat_events",
                "hrv_availability_source=android_sensor_manager"
            ),
            event.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun faceEventCompactsDuplicatedRawAndCapabilityHealthEvidence() {
        val nowMs = 500_000L
        val latestHealth = HealthMetricsLatest(
            heartRateAvailable = true,
            heartRateBpm = 82.0,
            heartRateAtMs = 499_500L,
            heartRateSource = SAMSUNG_HEALTH_SENSOR_HEART_RATE_SOURCE,
            hrvAvailable = true,
            hrvRmssdMs = 44.0,
            hrvAtMs = 499_600L,
            hrvSource = SAMSUNG_HEALTH_SENSOR_HRV_SOURCE,
            hrvQuality = 0.82,
            healthServicesMeasureDataTypes = listOf("HeartRate"),
            healthServicesPassiveDataTypes = listOf("Daily Steps"),
            samsungHealthSensorTrackerTypes = listOf("HEART_RATE_CONTINUOUS"),
            samsungHealthSensorCorePermissions = listOf(HealthPermissionPolicy.PERMISSION_BODY_SENSORS),
            rawHeartRateSensorAvailable = true,
            rawHeartRateSensorName = "Samsung HR Raw Sensor",
            samsungHeartRateContinuousRuntime = SamsungHeartRateContinuousRuntime(
                atMs = 499_500L,
                ibiMs = listOf(800, 812, 798),
                ibiStatus = listOf(0, 0, 0),
                ibiCount = 3,
                cleanIbiCount = 3,
                lowConfidenceIbiCount = 0
            ),
            status = "tracking"
        ).apply {
            motionSummaryFields = HealthMotionSummaryFields(
                active = true,
                atMs = 499_000L,
                source = "android_accelerometer_motion",
                stdMagnitudeG = 0.25
            )
            samsungRawSensorProbeFields = SamsungRawSensorProbeFields(
                atMs = 499_000L,
                last = JSONObject()
                    .put("sensor_name", "Samsung HR Raw Sensor")
                    .put("registered", true)
                    .put("value_count", 4)
                    .put("value_decoded_kind", "packed_raw_24bit_counts"),
                samples = JSONArray(
                    listOf(
                        JSONObject()
                            .put("sensor_name", "Samsung HR Raw Sensor")
                            .put("registered", true)
                            .put("value_count", 4)
                            .put("value_decoded_kind", "packed_raw_24bit_counts")
                    )
                ),
                valueSensors = listOf("Samsung HR Raw Sensor")
            )
        }

        val event = DynamicFaceEvent.toJson(
            state = null,
            status = ClawHarkStatus(recording = true, pendingChunks = 0),
            payload = AgentFacePayload.EMPTY,
            nowMs = nowMs,
            triggerEvent = "health-refresh",
            latestHealth = latestHealth
        )

        assertTrue(event.getBoolean("health_evidence_compacted"))
        assertEquals(HealthEvidenceCompaction.VERSION, event.getInt("health_evidence_compaction_version"))
        assertEquals(82.0, event.getDouble("heart_rate_bpm"), 0.001)
        assertEquals(44.0, event.getDouble("hrv_rmssd_ms"), 0.001)
        assertEquals(3, event.getInt("samsung_heart_rate_continuous_ibi_count"))
        assertEquals(3, event.getInt("samsung_heart_rate_continuous_clean_ibi_count"))
        assertEquals("samsung_raw_sensor_probe:499000", event.getString("samsung_raw_sensor_probe_ref"))
        assertEquals(499_000L, event.getLong("samsung_raw_sensor_probe_ref_at_ms"))
        assertEquals(1, event.getInt("samsung_raw_sensor_probe_ref_sample_count"))
        assertEquals(
            "Samsung HR Raw Sensor",
            event.getJSONArray("samsung_raw_sensor_probe_ref_value_sensors").getString(0)
        )
        assertEquals(
            "Samsung HR Raw Sensor",
            event.getString("samsung_raw_sensor_probe_ref_last_sensor_name")
        )
        assertTrue(event.getBoolean("samsung_raw_sensor_probe_ref_last_registered"))
        assertEquals(4, event.getInt("samsung_raw_sensor_probe_ref_last_value_count"))
        assertEquals(
            "packed_raw_24bit_counts",
            event.getString("samsung_raw_sensor_probe_ref_last_decoded_kind")
        )
        assertFalse(event.has("health_services_measure_data_types"))
        assertFalse(event.has("health_services_passive_data_types"))
        assertFalse(event.has("samsung_health_sensor_tracker_types"))
        assertFalse(event.has("samsung_health_sensor_core_permissions"))
        assertFalse(event.has("raw_heart_rate_sensor_name"))
        assertFalse(event.has("samsung_raw_sensor_probe_last"))
        assertFalse(event.has("samsung_raw_sensor_probe_samples"))
        assertFalse(event.has("motion_summary_std_magnitude_g"))
        assertFalse(event.has("samsung_heart_rate_continuous_ibi_ms"))
        assertFalse(event.has("samsung_heart_rate_continuous_ibi_status"))
        val omittedSources = event.getJSONArray("health_evidence_omitted_sources").toStringList()
        assertTrue(omittedSources.contains("health_services_capability_arrays"))
        assertTrue(omittedSources.contains("samsung_health_sensor_capability_arrays"))
        assertTrue(omittedSources.contains("raw_sensor_capability_names"))
        assertTrue(omittedSources.contains("samsung_heart_rate_continuous_raw_ibi_arrays"))
        assertTrue(omittedSources.contains("samsung_raw_sensor_probe"))
        assertTrue(omittedSources.contains("motion_summary_detail"))
    }

    @Test
    fun faceEventIncludesDecisionAndFreshEvidence() {
        val nowMs = 100_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            healthUploadFields = StatusHealthUploadFields(
                healthUploadStatus = "PARTIAL 2 ok, failed health_2026-05-19_08-05-00.jsonl",
                healthUploadRunning = true,
                healthLastUploadedPath = "ClawHark/2026-05-19/health/health_2026-05-19_08-00-00.jsonl",
                healthLastFailedPath = "ClawHark/2026-05-19/health/health_2026-05-19_08-05-00.jsonl",
                healthLastUploadCompletedMs = 97_000L,
                healthPendingBatches = 3,
                healthPendingBytes = 2_048L,
                healthOldestPendingBatch = "health_2026-05-19_08-05-00.jsonl",
                healthNewestPendingBatch = "health_2026-05-19_08-15-00_active.jsonl"
            ),
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 124.0,
                heartRateAtMs = 99_000L,
                heartRateSource = "health_services_measure",
                heartRateAccuracy = "SensorAccuracy(3)",
                heartRateBaselineBpm = 72.0,
                heartRateBaselineSamples = 8,
                heartRateBaselineUpdated = false,
                heartRateBaselineStatus = "above_current_baseline",
                heartRateAvg1mBpm = 119.0,
                heartRateAvg5mBpm = 106.0,
                heartRateTrendBpmPerMin = 7.4,
                heartRateSamples1m = 3,
                heartRateSamples5m = 8,
                heartRateRejectedBpm = 158.0,
                heartRateRejectedAtMs = 99_700L,
                heartRateRejectedSampleAtMs = 106_000L,
                heartRateRejectedSource = "health_services_passive",
                heartRateRejectedAccuracy = "SensorAccuracy(1)",
                heartRateRejectedReason = "abrupt_non_exercise_step",
                heartRateRejectedPreviousBpm = 124.0,
                heartRateRejectedPreviousAtMs = 99_000L,
                heartRateRejectedElapsedMs = 700L
            ),
            hrvFields = StatusHrvFields(
                hrvAvailable = true,
                hrvRmssdMs = 16.0,
                hrvAtMs = 98_000L,
                hrvSource = "sensor_type_heart_beat",
                hrvQuality = 0.82,
                hrvWindowMs = 45_200.0,
                hrvMeanHeartRateBpm = 76.4,
                hrvSdnnMs = 21.0,
                hrvPnn50Pct = 9.0,
                hrvCleanRrCount = 34,
                hrvRawRrCount = 38,
                hrvRejectedRrCount = 4,
                hrvLowConfidenceRrCount = 1,
                hrvBaselineRmssdMs = 48.0,
                hrvBaselineSamples = 8,
                hrvBaselineUpdated = false,
                hrvBaselineStatus = "below_current_baseline"
            ),
            movementFields = StatusMovementFields(
                dailyMetricsAvailable = true,
                passiveActivityAvailable = true,
                stepsDaily = 8_421.0,
                stepsDailyAtMs = 98_000L,
                caloriesDaily = 1_240.0,
                caloriesDailyAtMs = 98_100L,
                distanceDailyM = 6_200.0,
                distanceDailyMAtMs = 98_200L,
                stepsDelta = 18.0,
                stepsDeltaWindowMs = 30_000L,
                movementActive = true,
                movementAtMs = 98_500L,
                stepsPerMin = 36.0,
                stepsPerMinAtMs = 98_500L,
                distanceDeltaM = 42.0,
                distanceDeltaWindowMs = 30_000L,
                distanceMPerMin = 84.0,
                distanceMPerMinAtMs = 98_500L,
                dailyMetricRejectedMetric = "steps_daily",
                dailyMetricRejectedValue = 99_999.0,
                dailyMetricRejectedAtMs = 99_300L,
                dailyMetricRejectedSampleAtMs = 106_000L,
                dailyMetricRejectedSource = "health_services_passive",
                dailyMetricRejectedReason = "future_timestamp",
                userActivityRejectedState = "USER_ACTIVITY_EXERCISE",
                userActivityRejectedExerciseType = "BIKING",
                userActivityRejectedAtMs = 99_400L,
                userActivityRejectedSampleAtMs = 106_100L,
                userActivityRejectedSource = "health_services",
                userActivityRejectedReason = "future_timestamp"
            ),
            stressFields = StatusStressFields(
                stressScore = 84,
                stressLevel = "high",
                stressConfidence = 0.86,
                stressDisplayable = true,
                stressShortText = "STR 84!",
                stressLabel = "High stress 84",
                stressAtMs = 99_500L,
                stressDrivers = listOf("hr_above_baseline_52bpm", "hrv_below_baseline_67pct")
            )
        )
        val state = DynamicFaceRules.select(status, nowMs)
        val payload = AgentFacePayload(
            decisionAuthority = AgentFacePayload.DECISION_AUTHORITY_AGENT,
            watchRole = AgentFacePayload.WATCH_ROLE_EXECUTOR_ONLY,
            controlPlane = AgentFacePayload.CONTROL_PLANE_DRIVE,
            executorBoundary = AgentFacePayload.EXECUTOR_BOUNDARY_AGENT_WITH_JIT_OVERLAY,
            headline = "Leave soon",
            message = "Rain starts at 8.",
            mode = "weather",
            priority = "high",
            updatedAtMs = 90_000L,
            expiresAtMs = 99_999L,
            items = listOf(AgentFaceItem("Take umbrella", "weather"))
        )

        val event = DynamicFaceEvent.toJson(state, status, payload, nowMs, "periodic-status")

        assertEquals("dynamic_face", event.getString("type"))
        assertEquals("periodic-status", event.getString("trigger_event"))
        assertEquals(nowMs, event.getLong("dynamic_face_at_ms"))
        assertEquals("movement_hr", event.getString("dynamic_face_mode"))
        assertEquals("PARTIAL 2 ok, failed health_2026-05-19_08-05-00.jsonl", event.getString("health_upload_status"))
        assertTrue(event.getBoolean("health_upload_running"))
        assertTrue(event.getBoolean("health_upload_warning"))
        assertEquals(
            "ClawHark/2026-05-19/health/health_2026-05-19_08-00-00.jsonl",
            event.getString("health_last_uploaded_path")
        )
        assertEquals(
            "ClawHark/2026-05-19/health/health_2026-05-19_08-05-00.jsonl",
            event.getString("health_last_failed_path")
        )
        assertEquals(97_000L, event.getLong("health_last_upload_completed_ms"))
        assertEquals(3, event.getInt("health_pending_batches"))
        assertEquals(2_048L, event.getLong("health_pending_bytes"))
        assertEquals("health_2026-05-19_08-05-00.jsonl", event.getString("health_oldest_pending_batch"))
        assertEquals("health_2026-05-19_08-15-00_active.jsonl", event.getString("health_newest_pending_batch"))
        assertTrue(event.getString("dynamic_face_signature").startsWith("movement_hr|94|HR 124"))
        assertEquals("HR 124", event.getString("dynamic_face_large_text"))
        assertEquals("Walking", event.getString("dynamic_face_headline"))
        assertEquals("", event.getString("dynamic_face_message"))
        assertEquals(1.34, event.getDouble("dynamic_face_metric_scale"), 0.001)
        assertEquals(94, event.getInt("dynamic_face_priority"))
        assertTrue(event.getBoolean("dynamic_face_takeover"))
        assertTrue(event.getBoolean("dynamic_face_minimal"))
        assertEquals("#FF5BD6AC", event.getString("dynamic_face_accent_color"))
        assertEquals("#FF03100D", event.getString("dynamic_face_background_color"))
        assertEquals(
            listOf("HR 124", "Walking", "Steps 36/min", "Pace 84 m/min"),
            event.getJSONArray("dynamic_face_visible_lines").toStringList()
        )
        assertEquals(4, event.getInt("dynamic_face_visible_line_count"))
        assertEquals(124.0, event.getDouble("heart_rate_bpm"), 0.001)
        assertEquals("health_services_measure", event.getString("heart_rate_source"))
        assertEquals("SensorAccuracy(3)", event.getString("heart_rate_accuracy"))
        assertEquals(8, event.getInt("heart_rate_baseline_samples"))
        assertEquals(3, event.getInt("heart_rate_1m_samples"))
        assertEquals(8, event.getInt("heart_rate_5m_samples"))
        assertTrue(event.getBoolean("heart_rate_rejected_fresh"))
        assertEquals(158.0, event.getDouble("heart_rate_rejected_bpm"), 0.001)
        assertEquals(106_000L, event.getLong("heart_rate_rejected_sample_at_ms"))
        assertEquals("health_services_passive", event.getString("heart_rate_rejected_source"))
        assertEquals("SensorAccuracy(1)", event.getString("heart_rate_rejected_accuracy"))
        assertEquals("abrupt_non_exercise_step", event.getString("heart_rate_rejected_reason"))
        assertEquals(700L, event.getLong("heart_rate_rejected_elapsed_ms"))
        assertFalse(event.getBoolean("heart_rate_baseline_updated"))
        assertEquals("above_current_baseline", event.getString("heart_rate_baseline_status"))
        assertTrue(event.getBoolean("hrv_available"))
        assertEquals(16.0, event.getDouble("hrv_rmssd_ms"), 0.001)
        assertEquals("sensor_type_heart_beat", event.getString("hrv_source"))
        assertEquals(45_200.0, event.getDouble("hrv_window_ms"), 0.001)
        assertEquals(76.4, event.getDouble("hrv_mean_heart_rate_bpm"), 0.001)
        assertEquals(21.0, event.getDouble("hrv_sdnn_ms"), 0.001)
        assertEquals(9.0, event.getDouble("hrv_pnn50_pct"), 0.001)
        assertEquals(34, event.getInt("hrv_clean_rr_count"))
        assertEquals(38, event.getInt("hrv_raw_rr_count"))
        assertEquals(4, event.getInt("hrv_rejected_rr_count"))
        assertEquals(1, event.getInt("hrv_low_confidence_rr_count"))
        assertEquals(8, event.getInt("hrv_baseline_samples"))
        assertFalse(event.getBoolean("hrv_baseline_updated"))
        assertEquals("below_current_baseline", event.getString("hrv_baseline_status"))
        assertTrue(event.getBoolean("daily_metrics_available"))
        assertTrue(event.getBoolean("passive_activity_available"))
        assertEquals(8_421.0, event.getDouble("steps_daily"), 0.001)
        assertEquals(98_000L, event.getLong("steps_daily_at_ms"))
        assertEquals(1_240.0, event.getDouble("calories_daily"), 0.001)
        assertEquals(98_100L, event.getLong("calories_daily_at_ms"))
        assertEquals(6_200.0, event.getDouble("distance_daily_m"), 0.001)
        assertEquals(98_200L, event.getLong("distance_daily_m_at_ms"))
        assertTrue(event.getBoolean("movement_fresh"))
        assertEquals(36.0, event.getDouble("steps_per_min"), 0.001)
        assertEquals(98_500L, event.getLong("steps_per_min_at_ms"))
        assertEquals(18.0, event.getDouble("steps_delta"), 0.001)
        assertEquals(30_000L, event.getLong("steps_delta_window_ms"))
        assertEquals(84.0, event.getDouble("distance_m_per_min"), 0.001)
        assertEquals(98_500L, event.getLong("distance_m_per_min_at_ms"))
        assertEquals(42.0, event.getDouble("distance_delta_m"), 0.001)
        assertEquals(30_000L, event.getLong("distance_delta_window_ms"))
        assertTrue(event.getBoolean("daily_metric_rejected_fresh"))
        assertEquals("steps_daily", event.getString("daily_metric_rejected_metric"))
        assertEquals(99_999.0, event.getDouble("daily_metric_rejected_value"), 0.001)
        assertEquals(99_300L, event.getLong("daily_metric_rejected_at_ms"))
        assertEquals(106_000L, event.getLong("daily_metric_rejected_sample_at_ms"))
        assertEquals("health_services_passive", event.getString("daily_metric_rejected_source"))
        assertEquals("future_timestamp", event.getString("daily_metric_rejected_reason"))
        assertTrue(event.getBoolean("user_activity_rejected_fresh"))
        assertEquals("USER_ACTIVITY_EXERCISE", event.getString("user_activity_rejected_state"))
        assertEquals("BIKING", event.getString("user_activity_rejected_exercise_type"))
        assertEquals(99_400L, event.getLong("user_activity_rejected_at_ms"))
        assertEquals(106_100L, event.getLong("user_activity_rejected_sample_at_ms"))
        assertEquals("health_services", event.getString("user_activity_rejected_source"))
        assertEquals("future_timestamp", event.getString("user_activity_rejected_reason"))
        assertEquals(84, event.getInt("stress_score"))
        assertFalse(event.getBoolean("stress_displayable"))
        assertEquals("strong", event.getString("stress_confidence_tier"))
        assertEquals("blocked", event.getString("stress_display_state"))
        assertEquals(listOf("movement_context"), event.getJSONArray("stress_display_blockers").toStringList())
        assertEquals(219_500L, event.getLong("stress_stale_after_ms"))
        assertEquals(
            listOf("hr_above_baseline_52bpm", "hrv_below_baseline_67pct"),
            event.getJSONArray("stress_drivers").toStringList()
        )
        assertTrue(event.getBoolean("heart_rate_fresh"))
        assertTrue(event.getBoolean("hrv_fresh"))
        assertTrue(event.getBoolean("stress_fresh"))
        assertEquals("weather", event.getString("agent_face_mode"))
        assertEquals("Leave soon", event.getString("agent_face_headline"))
        assertEquals(10_000L, event.getLong("agent_face_age_ms"))
        assertFalse(event.has("agent_face_items"))
        assertEquals(1, event.getInt("agent_face_item_count"))
        assertTrue(event.getBoolean("dynamic_face_payload_compacted"))
        assertEquals(AgentFaceRowPayloadCompaction.VERSION, event.getInt("dynamic_face_payload_compaction_version"))
        val omittedSources = event.getJSONArray("dynamic_face_payload_omitted_sources").toStringList()
        assertTrue(omittedSources.contains("agent_face_items"))
        assertTrue(omittedSources.contains("watchface_decision_trace_evidence"))
        assertTrue(event.getJSONArray("dynamic_face_evidence").toStringList().any { it.startsWith("HR 124") })
        assertTrue(event.getJSONArray("stress_signal").toStringList().contains("hr=124"))
        assertTrue(event.getJSONArray("stress_signal").toStringList().contains("hrv_source=sensor_type_heart_beat"))
    }

    @Test
    fun faceEventOmitsStaleEvidenceInNormalMode() {
        val nowMs = 500_000L
        val event = DynamicFaceEvent.toJson(
            state = null,
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateBpm = 150.0,
                    heartRateAtMs = 1_000L
                ),
                hrvFields = StatusHrvFields(
                    hrvRmssdMs = 10.0,
                    hrvAtMs = 1_000L
                ),
                stressFields = StatusStressFields(
                    stressScore = 90,
                    stressLevel = "high",
                    stressConfidence = 0.9,
                    stressShortText = "STR 90!",
                    stressAtMs = 1_000L,
                    stressDrivers = listOf("hr_only_mature_sustained_signal")
                )
            ),
            payload = AgentFacePayload.EMPTY,
            nowMs = nowMs,
            triggerEvent = "service-created"
        )

        assertEquals("normal", event.getString("dynamic_face_mode"))
        assertEquals("normal", event.getString("dynamic_face_signature"))
        assertFalse(event.getBoolean("dynamic_face_takeover"))
        assertFalse(event.getBoolean("dynamic_face_minimal"))
        assertEquals(emptyList<String>(), event.getJSONArray("dynamic_face_evidence").toStringList())
        assertFalse(event.has("dynamic_face_large_text"))
        assertFalse(event.getBoolean("heart_rate_fresh"))
        assertFalse(event.getBoolean("heart_rate_rejected_fresh"))
        assertFalse(event.getBoolean("hrv_available"))
        assertFalse(event.getBoolean("hrv_fresh"))
        assertFalse(event.getBoolean("hrv_rejected_fresh"))
        assertFalse(event.getBoolean("daily_metric_rejected_fresh"))
        assertFalse(event.getBoolean("user_activity_rejected_fresh"))
        assertFalse(event.getBoolean("stress_fresh"))
        assertFalse(event.getBoolean("stress_displayable"))
        assertEquals("stale", event.getString("stress_display_state"))
        assertEquals(121_000L, event.getLong("stress_stale_after_ms"))
        assertFalse(event.has("heart_rate_bpm"))
        assertFalse(event.has("hrv_rmssd_ms"))
        assertFalse(event.has("stress_score"))
        assertEquals(emptyList<String>(), event.getJSONArray("stress_drivers").toStringList())
        assertEquals(emptyList<String>(), event.getJSONArray("stress_signal").toStringList())
    }

    @Test
    fun faceEventLogsFreshInvalidVitalsWithoutUsingThemAsEvidence() {
        val nowMs = 500_000L
        val event = DynamicFaceEvent.toJson(
            state = null,
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 500.0,
                    heartRateAtMs = 499_500L,
                    heartRateAvg1mBpm = 500.0
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 400.0,
                    hrvAtMs = 499_500L,
                    hrvQuality = 0.90,
                    hrvAvg1mMs = 400.0
                )
            ),
            payload = AgentFacePayload.EMPTY,
            nowMs = nowMs,
            triggerEvent = "health-update"
        )

        assertFalse(event.getBoolean("heart_rate_fresh"))
        assertTrue(event.getBoolean("heart_rate_invalid_value_fresh"))
        assertFalse(event.has("heart_rate_bpm"))
        assertEquals(500.0, event.getDouble("heart_rate_invalid_bpm"), 0.001)
        assertFalse(event.getBoolean("hrv_fresh"))
        assertTrue(event.getBoolean("hrv_invalid_value_fresh"))
        assertFalse(event.has("hrv_rmssd_ms"))
        assertEquals(400.0, event.getDouble("hrv_invalid_rmssd_ms"), 0.001)
        assertEquals(
            listOf("hr_invalid_value", "hrv_invalid_value"),
            event.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun faceEventIncludesFreshHrOnlyStressDriversAndEvidence() {
        val nowMs = 500_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 104.0,
                heartRateAtMs = 499_000L,
                heartRateBaselineBpm = 70.0,
                heartRateBaselineSamples = 8,
                heartRateAvg1mBpm = 101.0,
                heartRateAvg5mBpm = 98.0,
                heartRateSamples1m = 3,
                heartRateSamples5m = 5
            ),
            stressFields = StatusStressFields(
                stressScore = 78,
                stressLevel = "high",
                stressConfidence = 0.58,
                stressDisplayable = true,
                stressShortText = "STR 78!",
                stressLabel = "High stress 78",
                stressAtMs = 499_000L,
                stressDrivers = listOf(
                                "hr_above_baseline_34bpm",
                                "hr_1m_avg_101bpm",
                                "hr_only_mature_sustained_signal",
                                "hrv_unavailable"
                            )
            )
        )
        val state = DynamicFaceRules.select(status, nowMs)

        val event = DynamicFaceEvent.toJson(
            state = state,
            status = status,
            payload = AgentFacePayload.EMPTY,
            nowMs = nowMs,
            triggerEvent = "periodic-status"
        )

        assertEquals("stress_high", event.getString("dynamic_face_mode"))
        assertEquals(StressInsightSummary.DRIVER_HR_ONLY, event.getString("stress_primary_driver"))
        assertTrue(event.getBoolean("stress_displayable"))
        assertTrue(event.getInt("dynamic_face_visible_line_count") <= 4)
        assertEquals(
            listOf(
                "hr_above_baseline_34bpm",
                "hr_1m_avg_101bpm",
                "hr_only_mature_sustained_signal",
                "hrv_unavailable"
            ),
            event.getJSONArray("stress_drivers").toStringList()
        )
        val evidence = event.getJSONArray("dynamic_face_evidence").toStringList()
        assertTrue(evidence.contains("HR-only sustained"))
        assertTrue(evidence.contains("HR 1m 101"))
        assertTrue(evidence.size > event.getInt("dynamic_face_visible_line_count"))
    }

    @Test
    fun faceEventIncludesFreshHrvOnlyStressDriversAndEvidence() {
        val nowMs = 500_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            hrvFields = StatusHrvFields(
                hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
                hrvRmssdMs = 18.0,
                hrvAtMs = 499_000L,
                hrvQuality = 0.92,
                hrvSdnnMs = 24.0,
                hrvPnn50Pct = 4.0,
                hrvBaselineRmssdMs = 54.0,
                hrvBaselineSamples = 8,
                hrvAvg5mMs = 24.0,
                hrvSamples5m = 4
            ),
            stressFields = StatusStressFields(
                stressScore = 86,
                stressLevel = "high",
                stressConfidence = 0.58,
                stressDisplayable = true,
                stressShortText = "STR 86!",
                stressLabel = "High stress 86",
                stressAtMs = 499_000L,
                stressHrvScore = 96.0,
                stressHeartRateWeight = 0.0,
                stressHrvWeight = 0.55,
                stressHrvOnlyFallback = true,
                stressDrivers = listOf(
                                "hrv_below_baseline_67pct",
                                "hrv_5m_avg_24ms",
                                "hrv_only_mature_sustained_signal",
                                "hr_unavailable"
                            )
            )
        )
        val state = DynamicFaceRules.select(status, nowMs)

        val event = DynamicFaceEvent.toJson(
            state = state,
            status = status,
            payload = AgentFacePayload.EMPTY,
            nowMs = nowMs,
            triggerEvent = "periodic-status"
        )

        assertEquals("stress_high", event.getString("dynamic_face_mode"))
        assertEquals(StressInsightSummary.DRIVER_HRV, event.getString("stress_primary_driver"))
        assertTrue(event.getBoolean("stress_displayable"))
        assertFalse(event.getBoolean("stress_hr_only_fallback"))
        assertTrue(event.getBoolean("stress_hrv_only_fallback"))
        assertEquals(
            listOf(
                "STR 86",
                "HRV stress likely 58%",
                "HRV 18 (-66%)",
                "Reduce load, breathe slowly"
            ),
            event.getJSONArray("dynamic_face_visible_lines").toStringList()
        )
        assertEquals(
            listOf(
                "hrv_below_baseline_67pct",
                "hrv_5m_avg_24ms",
                "hrv_only_mature_sustained_signal",
                "hr_unavailable"
            ),
            event.getJSONArray("stress_drivers").toStringList()
        )
        val evidence = event.getJSONArray("dynamic_face_evidence").toStringList()
        assertTrue(evidence.toString(), evidence.contains("HRV-only sustained"))
        assertTrue(evidence.toString(), evidence.contains("HRV q 92%"))
        assertTrue(evidence.toString(), evidence.contains("HRV SDNN 24"))
        assertTrue(evidence.toString(), evidence.contains("HRV pNN50 4%"))
        assertTrue(evidence.toString(), evidence.contains("HRV 5m 24"))
        assertTrue(evidence.size > event.getInt("dynamic_face_visible_line_count"))
    }

    @Test
    fun faceEventAuditsRecentHrvDropTakeoverForDrive() {
        val nowMs = 100_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            batteryFields = StatusBatteryFields(
                batteryLevel = 84
            ),
            healthUploadFields = StatusHealthUploadFields(
                healthUploadStatus = "OK 1 batch"
            ),
            hrvFields = StatusHrvFields(
                hrvAvailable = true,
                hrvRmssdMs = 45.0,
                hrvAtMs = 99_000L,
                hrvSource = "sensor_type_heart_beat",
                hrvQuality = 0.90,
                hrvAvg5mMs = 100.0,
                hrvSamples5m = 5
            )
        )
        val state = DynamicFaceRules.select(status, nowMs)
        val event = DynamicFaceEvent.toJson(
            state = state,
            status = status,
            payload = AgentFacePayload.EMPTY,
            nowMs = nowMs,
            triggerEvent = "health-latest-updated"
        )

        assertEquals("hrv_recent_drop", event.getString("dynamic_face_mode"))
        assertEquals("HRV 45", event.getString("dynamic_face_large_text"))
        assertEquals("HRV dropped", event.getString("dynamic_face_headline"))
        assertEquals(
            listOf("HRV 45", "HRV dropped", "HRV 45 (-55% vs 5m)", "HRV 5m 100"),
            event.getJSONArray("dynamic_face_visible_lines").toStringList()
        )
        assertEquals(4, event.getInt("dynamic_face_visible_line_count"))
        assertEquals(
            listOf("HRV 45 (-55% vs 5m)", "HRV 5m 100", "HRV q 90%"),
            event.getJSONArray("dynamic_face_evidence").toStringList()
        )
        assertTrue(event.getBoolean("dynamic_face_takeover"))
        assertFalse(event.getBoolean("dynamic_face_minimal"))
        assertTrue(event.getString("dynamic_face_signature").contains("hrv_recent_drop|68|HRV 45"))
        assertTrue(event.getBoolean("hrv_fresh"))
        assertEquals(45.0, event.getDouble("hrv_rmssd_ms"), 0.001)
        assertEquals("sensor_type_heart_beat", event.getString("hrv_source"))
        assertEquals(55.0, event.getDouble("hrv_recent_drop_pct"), 0.001)
        assertEquals(100.0, event.getDouble("hrv_recent_drop_reference_ms"), 0.001)
        assertTrue(event.getJSONArray("stress_signal").toStringList().contains("rmssd_recent_drop=55pct"))
    }

    @Test
    fun faceEventAuditsCombinedRecentStrainTakeoverForDrive() {
        val nowMs = 100_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            batteryFields = StatusBatteryFields(
                batteryLevel = 84
            ),
            healthUploadFields = StatusHealthUploadFields(
                healthUploadStatus = "OK 1 batch"
            ),
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 96.0,
                heartRateAtMs = 99_000L,
                heartRateSource = "health_services_measure",
                heartRateAvg1mBpm = 94.0,
                heartRateAvg5mBpm = 68.0,
                heartRateSamples1m = 3,
                heartRateSamples5m = 5
            ),
            hrvFields = StatusHrvFields(
                hrvAvailable = true,
                hrvRmssdMs = 42.0,
                hrvAtMs = 99_000L,
                hrvSource = "sensor_type_heart_beat",
                hrvQuality = 0.90,
                hrvAvg5mMs = 84.0,
                hrvSamples5m = 5
            )
        )
        val state = DynamicFaceRules.select(status, nowMs)
        val event = DynamicFaceEvent.toJson(
            state = state,
            status = status,
            payload = AgentFacePayload.EMPTY,
            nowMs = nowMs,
            triggerEvent = "health-latest-updated"
        )

        assertEquals("hr_hrv_strain", event.getString("dynamic_face_mode"))
        assertEquals("STRAIN", event.getString("dynamic_face_large_text"))
        assertEquals("HR up + HRV down", event.getString("dynamic_face_headline"))
        assertEquals(
            listOf(
                "STRAIN",
                "HR up + HRV down",
                "HR 96 (+28 vs 5m)",
                "HRV 42 (-50% vs 5m)"
            ),
            event.getJSONArray("dynamic_face_visible_lines").toStringList()
        )
        assertEquals(4, event.getInt("dynamic_face_visible_line_count"))
        assertEquals(
            listOf(
                "HR 96 (+28 vs 5m)",
                "HRV 42 (-50% vs 5m)",
                "HR 5m 68",
                "HRV 5m 84",
                "HR/HRV sync 0s",
                "HRV q 90%",
                "HR 1m 94"
            ),
            event.getJSONArray("dynamic_face_evidence").toStringList()
        )
        assertTrue(event.getBoolean("dynamic_face_takeover"))
        assertFalse(event.getBoolean("dynamic_face_minimal"))
        assertTrue(event.getString("dynamic_face_signature").contains("hr_hrv_strain|72|STRAIN"))
        assertEquals(0L, event.getLong("dynamic_face_hr_hrv_signal_skew_ms"))
        assertTrue(event.getBoolean("dynamic_face_hr_hrv_signal_aligned"))
        assertEquals(45_000L, event.getLong("dynamic_face_hr_hrv_signal_max_skew_ms"))
        assertTrue(event.getBoolean("dynamic_face_hr_hrv_baseline_warmup"))
        assertFalse(event.getBoolean("dynamic_face_heart_rate_baseline_mature"))
        assertEquals(0, event.getInt("dynamic_face_heart_rate_baseline_samples"))
        assertFalse(event.getBoolean("dynamic_face_hrv_baseline_mature"))
        assertEquals(0, event.getInt("dynamic_face_hrv_baseline_samples"))
        assertTrue(event.getBoolean("heart_rate_fresh"))
        assertEquals(96.0, event.getDouble("heart_rate_bpm"), 0.001)
        assertEquals(28.0, event.getDouble("heart_rate_recent_rise_bpm"), 0.001)
        assertEquals(68.0, event.getDouble("heart_rate_recent_rise_reference_bpm"), 0.001)
        assertTrue(event.getBoolean("hrv_fresh"))
        assertEquals(42.0, event.getDouble("hrv_rmssd_ms"), 0.001)
        assertEquals(50.0, event.getDouble("hrv_recent_drop_pct"), 0.001)
        assertEquals(84.0, event.getDouble("hrv_recent_drop_reference_ms"), 0.001)
        val stressSignal = event.getJSONArray("stress_signal").toStringList()
        assertTrue(stressSignal.contains("hr_recent_rise=28bpm"))
        assertTrue(stressSignal.contains("rmssd_recent_drop=50pct"))
    }

    @Test
    fun faceEventKeepsHrOnlyStressEvidenceWhenSecondaryHrvIsFresh() {
        val nowMs = 500_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 104.0,
                heartRateAtMs = 499_000L,
                heartRateBaselineBpm = 70.0,
                heartRateAvg1mBpm = 102.0,
                heartRateSamples5m = 5
            ),
            hrvFields = StatusHrvFields(
                hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
                hrvRmssdMs = 58.0,
                hrvAtMs = 499_000L,
                hrvQuality = 0.92,
                hrvBaselineRmssdMs = 54.0,
                hrvSamples5m = 5
            ),
            stressFields = StatusStressFields(
                stressScore = 78,
                stressLevel = "high",
                stressConfidence = 0.58,
                stressDisplayable = true,
                stressShortText = "STR 78!",
                stressLabel = "High stress 78",
                stressAtMs = 499_000L,
                stressPrimaryDriver = StressInsightSummary.DRIVER_HR_ONLY,
                stressHeartRateScore = 86.0,
                stressHrvScore = 8.0,
                stressHeartRateWeight = 0.4,
                stressHrvWeight = 0.0,
                stressHrOnlyFallback = true,
                stressDrivers = listOf(
                                "hr_above_baseline_34bpm",
                                "hr_1m_avg_102bpm",
                                "hr_only_mature_sustained_signal"
                            )
            )
        )
        val state = DynamicFaceRules.select(status, nowMs)

        val event = DynamicFaceEvent.toJson(
            state = state,
            status = status,
            payload = AgentFacePayload.EMPTY,
            nowMs = nowMs,
            triggerEvent = "health-latest-updated"
        )
        val evidence = event.getJSONArray("dynamic_face_evidence").toStringList()

        assertEquals("stress_high", event.getString("dynamic_face_mode"))
        assertEquals(StressInsightSummary.DRIVER_HR_ONLY, event.getString("stress_primary_driver"))
        assertTrue(evidence.any { it.startsWith("HR 104") })
        assertTrue(evidence.any { it.startsWith("HRV 58") })
        assertTrue(evidence.contains("HR-only sustained"))
    }

    @Test
    fun faceEventKeepsHrvOnlyStressEvidenceWhenSecondaryHeartRateIsFresh() {
        val nowMs = 500_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 78.0,
                heartRateAtMs = 499_000L,
                heartRateBaselineBpm = 70.0,
                heartRateSamples5m = 5
            ),
            hrvFields = StatusHrvFields(
                hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
                hrvRmssdMs = 18.0,
                hrvAtMs = 499_000L,
                hrvQuality = 0.92,
                hrvBaselineRmssdMs = 54.0,
                hrvBaselineSamples = 8,
                hrvAvg5mMs = 24.0,
                hrvTrendMsPerMin = -4.2
            ),
            stressFields = StatusStressFields(
                stressScore = 86,
                stressLevel = "high",
                stressConfidence = 0.58,
                stressDisplayable = true,
                stressShortText = "STR 86!",
                stressLabel = "High stress 86",
                stressAtMs = 499_000L,
                stressPrimaryDriver = StressInsightSummary.DRIVER_HRV,
                stressHrvScore = 96.0,
                stressHeartRateScore = 12.0,
                stressHeartRateWeight = 0.0,
                stressHrvWeight = 0.55,
                stressHrvOnlyFallback = true,
                stressDrivers = listOf(
                                "hrv_below_baseline_67pct",
                                "hrv_5m_avg_24ms",
                                "hrv_only_mature_sustained_signal"
                            )
            )
        )
        val state = DynamicFaceRules.select(status, nowMs)

        val event = DynamicFaceEvent.toJson(
            state = state,
            status = status,
            payload = AgentFacePayload.EMPTY,
            nowMs = nowMs,
            triggerEvent = "health-latest-updated"
        )
        val evidence = event.getJSONArray("dynamic_face_evidence").toStringList()

        assertEquals("stress_high", event.getString("dynamic_face_mode"))
        assertEquals(StressInsightSummary.DRIVER_HRV, event.getString("stress_primary_driver"))
        assertTrue(evidence.any { it.startsWith("HRV 18") })
        assertTrue(evidence.any { it.startsWith("HR 78") })
        assertTrue(evidence.contains("HRV-only sustained"))
    }

    @Test
    fun faceEventPrefersParsedStressInsightCopy() {
        val nowMs = 500_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            stressFields = StatusStressFields(
                stressScore = 86,
                stressLevel = "high",
                stressConfidence = 0.62,
                stressDisplayable = true,
                stressShortText = "STR 86!",
                stressAtMs = 499_000L,
                stressPrimaryDriver = StressInsightSummary.DRIVER_HRV,
                stressInsightTitle = "Body strain",
                stressInsightHeadline = "Reduce input now",
                stressInsightMessage = "Keep the next minute quiet."
            )
        )
        val state = DynamicFaceRules.select(status, nowMs)

        val event = DynamicFaceEvent.toJson(
            state = state,
            status = status,
            payload = AgentFacePayload.EMPTY,
            nowMs = nowMs,
            triggerEvent = "periodic-status"
        )

        assertEquals("stress_high", event.getString("dynamic_face_mode"))
        assertEquals("Reduce input now", event.getString("dynamic_face_headline"))
        assertEquals("Keep the next minute quiet.", event.getString("dynamic_face_message"))
        assertEquals("Body strain", event.getString("stress_insight_title"))
        assertEquals("Reduce input now", event.getString("stress_insight_headline"))
        assertEquals("Keep the next minute quiet.", event.getString("stress_insight_message"))
    }

    @Test
    fun faceEventAuditsMixedStressCautionVisibleLines() {
        val nowMs = 500_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 78.0,
                heartRateAtMs = 499_000L,
                heartRateBaselineBpm = 70.0
            ),
            hrvFields = StatusHrvFields(
                hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
                hrvRmssdMs = 18.0,
                hrvAtMs = 499_000L,
                hrvQuality = 0.9,
                hrvBaselineRmssdMs = 54.0,
                hrvBaselineSamples = 8
            ),
            stressFields = StatusStressFields(
                stressScore = 76,
                stressLevel = "high",
                stressConfidence = 0.64,
                stressDisplayable = true,
                stressShortText = "STR 76!",
                stressLabel = "High stress 76",
                stressAtMs = 499_000L,
                stressHrvScore = 92.0,
                stressHeartRateScore = 36.0,
                stressSignalAlignment = "mixed_hrv_high",
                stressSignalConfidenceAdjustment = -0.08,
                stressDrivers = listOf(
                                "hrv_below_baseline_67pct",
                                "stress_signals_mixed_hrv_high"
                            )
            )
        )
        val decision = WatchFaceDecisionSelector.select(status, AgentFacePayload.EMPTY, nowMs)

        val event = DynamicFaceEvent.toJson(
            state = decision.selectedDynamicFace,
            status = status,
            payload = AgentFacePayload.EMPTY,
            nowMs = nowMs,
            triggerEvent = "periodic-status",
            presentation = decision.presentation
        )

        assertEquals("stress_mixed_hrv_high", event.getString("dynamic_face_mode"))
        assertEquals("HRV MIX", event.getString("dynamic_face_large_text"))
        assertEquals(83, event.getInt("dynamic_face_priority"))
        assertEquals("high stress with mixed HR/HRV evidence", event.getString("dynamic_face_priority_reason"))
        assertEquals("HRV strain, HR calm", event.getString("dynamic_face_headline"))
        assertTrue(event.getString("dynamic_face_message").contains("not a full stress alert"))
        assertEquals(
            listOf("HRV MIX", "HRV strain, HR calm 64% HRV mix", "HRV 18 -66% | HR 78 +8", "Treat as body strain"),
            event.getJSONArray("dynamic_face_visible_lines").toStringList()
        )
        assertEquals(4, event.getInt("dynamic_face_visible_line_count"))
        assertEquals("mixed_hrv_high", event.getString("stress_signal_alignment"))
        assertEquals("HRV mix", event.getJSONArray("dynamic_face_evidence").toStringList()[1].substringAfter("64% "))
    }

    @Test
    fun faceEventAuditsElevatedStressTakeoverForDrive() {
        val nowMs = 500_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 94.0,
                heartRateAtMs = 499_000L,
                heartRateBaselineBpm = 72.0
            ),
            hrvFields = StatusHrvFields(
                hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
                hrvRmssdMs = 42.0,
                hrvAtMs = 499_000L,
                hrvQuality = 0.90,
                hrvBaselineRmssdMs = 54.0,
                hrvBaselineSamples = 8
            ),
            stressFields = StatusStressFields(
                stressScore = 64,
                stressLevel = "elevated",
                stressConfidence = 0.72,
                stressDisplayable = true,
                stressShortText = "STR 64",
                stressLabel = "Elevated stress 64",
                stressAtMs = 499_000L,
                stressHeartRateScore = 60.0,
                stressHrvScore = 68.0,
                stressHeartRateWeight = 0.34,
                stressHrvWeight = 0.54,
                stressDrivers = listOf(
                                "hr_above_baseline_22bpm",
                                "hrv_below_baseline_22pct"
                            )
            )
        )
        val decision = WatchFaceDecisionSelector.select(status, AgentFacePayload.EMPTY, nowMs)

        val event = DynamicFaceEvent.toJson(
            state = decision.selectedDynamicFace,
            status = status,
            payload = AgentFacePayload.EMPTY,
            nowMs = nowMs,
            triggerEvent = "health-refresh",
            presentation = decision.presentation
        )

        assertEquals("stress_elevated", event.getString("dynamic_face_mode"))
        assertEquals("STR 64", event.getString("dynamic_face_large_text"))
        assertEquals(67, event.getInt("dynamic_face_priority"))
        assertEquals("HRV stress rising", event.getString("dynamic_face_headline"))
        assertEquals(1.0, event.getDouble("dynamic_face_metric_scale"), 0.001)
        assertEquals(
            listOf("STR 64", "HRV stress rising 72%", "HRV 42 -22% | HR 94 +22", "Reduce load, breathe slowly"),
            event.getJSONArray("dynamic_face_visible_lines").toStringList()
        )
        assertEquals(4, event.getInt("dynamic_face_visible_line_count"))
        assertEquals("Stress 64 elevated", event.getJSONArray("dynamic_face_evidence").toStringList()[0])
        assertEquals(64, event.getInt("stress_score"))
        assertTrue(event.getBoolean("stress_displayable"))
        assertEquals("displayable", event.getString("stress_display_state"))
        assertTrue(event.getJSONArray("stress_signal").toStringList().contains("hr=94"))
        assertTrue(event.getJSONArray("stress_signal").toStringList().contains("rmssd=42"))
    }

    @Test
    fun bridgeFieldsDeriveVisiblePresentationWhenCallerOnlyPassesState() {
        val nowMs = 500_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 116.0,
                heartRateAtMs = 499_000L,
                heartRateBaselineBpm = 72.0
            )
        )
        val state = DynamicFaceRules.select(status, nowMs)

        val derived = DynamicFaceBridgeFields.visiblePresentation(
            state = state,
            status = status,
            payload = AgentFacePayload.EMPTY,
            atMs = nowMs
        )
        val json = org.json.JSONObject().apply {
            DynamicFaceBridgeFields.putInto(this, state, atMs = nowMs, presentation = derived)
        }

        assertEquals("heart_rate_high", state!!.mode)
        assertEquals("heart_rate_high", derived!!.mode)
        assertEquals(
            listOf("HR 116", "Heart rate high", "Take the next minute slower.", "HR 116 (+44 vs base)"),
            json.getJSONArray("dynamic_face_visible_lines").toStringList()
        )
    }

    @Test
    fun bridgeFieldsDoNotDeriveExpiredAgentStateWithoutExecutorDecision() {
        val nowMs = 100_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            micFields = capturingMic()
        )
        val payload = AgentFacePayload(
            headline = "Umbrella",
            message = "Rain starts soon.",
            mode = "weather",
            priority = "critical",
            feedbackKey = "expired-weather",
            watchFaceLines = listOf("Umbrella", "Rain soon", "Leave early"),
            updatedAtMs = 10_000L,
            expiresAtMs = 50_000L
        )
        val staleAgentState = DynamicFaceState(
            mode = "agent_weather",
            priority = 100,
            largeText = "RAIN",
            headline = "Rain",
            message = "Take umbrella.",
            accentColor = 0,
            backgroundColor = 0,
            metricScale = 1.0f,
            evidence = listOf("stale weather"),
            prioritySource = "agent",
            watchFaceLines = listOf("RAIN", "Rain", "Take umbrella")
        )

        val derived = DynamicFaceBridgeFields.visiblePresentation(
            state = staleAgentState,
            status = status,
            payload = payload,
            atMs = nowMs
        )
        val event = DynamicFaceEvent.toJson(
            state = staleAgentState,
            status = status,
            payload = payload,
            nowMs = nowMs,
            triggerEvent = "stale-agent-without-presentation"
        )

        assertNull(derived)
        assertEquals("normal", event.getString("dynamic_face_mode"))
        assertEquals("RejectStaleAgent", event.getString("agent_execution_outcome"))
        assertEquals("agent_payload_expired", event.getString("agent_execution_reason"))
    }

    @Test
    fun faceEventAuditsRecentHeartRateRiseTakeoverForDrive() {
        val nowMs = 100_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 96.0,
                heartRateAtMs = 99_000L,
                heartRateSource = "health_services_measure",
                heartRateAvg1mBpm = 94.0,
                heartRateAvg5mBpm = 68.0,
                heartRateSamples1m = 3,
                heartRateSamples5m = 5
            )
        )
        val state = DynamicFaceRules.select(status, nowMs)

        val event = DynamicFaceEvent.toJson(
            state = state,
            status = status,
            payload = AgentFacePayload.EMPTY,
            nowMs = nowMs,
            triggerEvent = "periodic-status"
        )

        assertEquals("heart_rate_rising", state!!.mode)
        assertEquals("heart_rate_rising", event.getString("dynamic_face_mode"))
        assertEquals("HR 96", event.getString("dynamic_face_large_text"))
        assertEquals(60, event.getInt("dynamic_face_priority"))
        assertEquals("HR rising fast", event.getString("dynamic_face_headline"))
        assertEquals("Check context; slow down.", event.getString("dynamic_face_message"))
        assertEquals(
            listOf(
                "HR 96",
                "HR rising fast",
                "Check context; slow down.",
                "HR 96 (+28 vs 5m)"
            ),
            event.getJSONArray("dynamic_face_visible_lines").toStringList()
        )
        assertEquals(
            listOf("HR 96 (+28 vs 5m)", "1m 94", "5m 68"),
            event.getJSONArray("dynamic_face_evidence").toStringList()
        )
        assertTrue(event.getBoolean("heart_rate_fresh"))
        assertEquals(96.0, event.getDouble("heart_rate_bpm"), 0.001)
        assertEquals(28.0, event.getDouble("heart_rate_recent_rise_bpm"), 0.001)
        assertEquals(68.0, event.getDouble("heart_rate_recent_rise_reference_bpm"), 0.001)
        assertTrue(event.getJSONArray("stress_signal").toStringList().contains("hr_recent_rise=28bpm"))
    }

    @Test
    fun bridgeFieldsRejectVisiblePresentationWhenSafetyWarningPreemptsState() {
        val nowMs = 500_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            micFields = StatusMicFields(
                micSilencedBySystem = true
            ),
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 124.0,
                heartRateAtMs = 499_000L
            )
        )
        val state = DynamicFaceRules.select(status, nowMs)

        val derived = DynamicFaceBridgeFields.visiblePresentation(
            state = state,
            status = status,
            payload = AgentFacePayload.EMPTY,
            atMs = nowMs
        )
        val json = org.json.JSONObject().apply {
            DynamicFaceBridgeFields.putInto(this, state, atMs = nowMs, presentation = derived)
        }

        assertEquals("heart_rate_critical", state!!.mode)
        assertNull(derived)
        assertEquals("normal", json.getString("dynamic_face_mode"))
        assertEquals("normal", json.getString("dynamic_face_signature"))
        assertFalse(json.getBoolean("dynamic_face_takeover"))
        assertFalse(json.getBoolean("dynamic_face_minimal"))
        assertEquals(emptyList<String>(), json.getJSONArray("dynamic_face_visible_lines").toStringList())
        assertEquals(0, json.getInt("dynamic_face_visible_line_count"))
        assertEquals(emptyList<String>(), json.getJSONArray("dynamic_face_evidence").toStringList())
        assertFalse(json.has("dynamic_face_large_text"))
        assertFalse(json.has("dynamic_face_priority"))

        val event = DynamicFaceEvent.toJson(
            state = state,
            status = status,
            payload = AgentFacePayload.EMPTY,
            nowMs = nowMs,
            triggerEvent = "periodic-status"
        )

        assertEquals("normal", event.getString("dynamic_face_mode"))
        assertEquals("normal", event.getString("dynamic_face_signature"))
        assertFalse(event.getBoolean("dynamic_face_takeover"))
        assertEquals(emptyList<String>(), event.getJSONArray("dynamic_face_visible_lines").toStringList())
        assertFalse(event.has("dynamic_face_large_text"))
    }

    @Test
    fun faceEventIncludesFreshStressSuppressionDriversWithoutScore() {
        val nowMs = 500_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 136.0,
                heartRateAtMs = 499_000L,
                heartRateSource = "health_services_measure"
            ),
            movementFields = StatusMovementFields(
                exerciseType = "BIKING",
                activityAtMs = 498_000L
            ),
            stressFields = StatusStressFields(
                stressScore = null,
                stressLevel = "unknown",
                stressConfidence = 0.0,
                stressShortText = "STR --",
                stressLabel = "Stress unavailable during exercise",
                stressAtMs = 499_000L,
                stressDrivers = listOf("exercise_context_biking", "hr_above_baseline_44bpm")
            )
        )
        val state = DynamicFaceRules.select(status, nowMs)

        val event = DynamicFaceEvent.toJson(
            state = state,
            status = status,
            payload = AgentFacePayload.EMPTY,
            nowMs = nowMs,
            triggerEvent = "periodic-status"
        )

        assertEquals("biking_hr", event.getString("dynamic_face_mode"))
        assertEquals(
            listOf("Z2 136", "Hold Z2", "Target Z2 120-140"),
            event.getJSONArray("dynamic_face_visible_lines").toStringList()
        )
        assertEquals(3, event.getInt("dynamic_face_visible_line_count"))
        assertEquals(
            listOf("Biking", "HR 136", "Zone 2", "Target Z2 120-140", "Hold Z2"),
            event.getJSONArray("dynamic_face_evidence").toStringList()
        )
        assertFalse(event.getBoolean("stress_available"))
        assertFalse(event.getBoolean("stress_fresh"))
        assertFalse(event.getBoolean("stress_displayable"))
        assertEquals("unavailable", event.getString("stress_display_state"))
        assertEquals(
            listOf("score_missing", "exercise_context"),
            event.getJSONArray("stress_display_blockers").toStringList()
        )
        assertEquals(
            listOf("exercise_context_biking", "hr_above_baseline_44bpm"),
            event.getJSONArray("stress_drivers").toStringList()
        )
        assertEquals("Stress unavailable during exercise", event.getString("stress_label"))
    }

    @Test
    fun faceEventRespectsExplicitUnavailableStressWithScoreFromStatus() {
        val nowMs = 500_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            stressFields = StatusStressFields(
                stressScore = 84,
                stressAvailable = false,
                stressLevel = "high",
                stressConfidence = 0.86,
                stressDisplayable = true,
                stressShortText = "STR 84!",
                stressLabel = "Suppressed stress score",
                stressAtMs = 499_500L,
                stressDrivers = listOf("hr_above_baseline_44bpm")
            )
        )

        val event = DynamicFaceEvent.toJson(
            state = DynamicFaceRules.select(status, nowMs),
            status = status,
            payload = AgentFacePayload.EMPTY,
            nowMs = nowMs,
            triggerEvent = "periodic-status"
        )

        assertEquals("normal", event.getString("dynamic_face_mode"))
        assertFalse(event.getBoolean("stress_available"))
        assertFalse(event.getBoolean("stress_fresh"))
        assertFalse(event.getBoolean("stress_displayable"))
        assertEquals("unavailable", event.getString("stress_confidence_tier"))
        assertEquals("unavailable", event.getString("stress_display_state"))
        assertEquals(listOf("score_missing"), event.getJSONArray("stress_display_blockers").toStringList())
        assertFalse(event.has("stress_score"))
        assertEquals("Suppressed stress score", event.getString("stress_label"))
        assertEquals(listOf("hr_above_baseline_44bpm"), event.getJSONArray("stress_drivers").toStringList())
    }

    @Test
    fun faceEventOmitsAcceptedHeartRateWhenAvailabilityIsFalse() {
        val nowMs = 500_000L
        val event = DynamicFaceEvent.toJson(
            state = null,
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = false,
                    heartRateBpm = 150.0,
                    heartRateAtMs = 499_500L
                )
            ),
            payload = AgentFacePayload.EMPTY,
            nowMs = nowMs,
            triggerEvent = "periodic-status"
        )

        assertFalse(event.getBoolean("heart_rate_available"))
        assertFalse(event.getBoolean("heart_rate_fresh"))
        assertFalse(event.has("heart_rate_bpm"))
        assertEquals(emptyList<String>(), event.getJSONArray("stress_signal").toStringList())
    }

    @Test
    fun faceEventOmitsAcceptedHrvWhenAvailabilityIsFalse() {
        val nowMs = 500_000L
        val event = DynamicFaceEvent.toJson(
            state = null,
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                hrvFields = StatusHrvFields(
                    hrvAvailable = false,
                    hrvRmssdMs = 16.0,
                    hrvAtMs = 499_500L
                )
            ),
            payload = AgentFacePayload.EMPTY,
            nowMs = nowMs,
            triggerEvent = "periodic-status"
        )

        assertFalse(event.getBoolean("hrv_available"))
        assertFalse(event.getBoolean("hrv_fresh"))
        assertFalse(event.has("hrv_rmssd_ms"))
        assertEquals(emptyList<String>(), event.getJSONArray("stress_signal").toStringList())
    }

    @Test
    fun faceEventKeepsActiveActivityStateAuditOnlyWithoutFreshMovementRate() {
        val nowMs = 500_000L
        val event = DynamicFaceEvent.toJson(
            state = null,
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                movementFields = StatusMovementFields(
                    activityState = "USER_ACTIVITY_ACTIVE",
                    activityAtMs = nowMs - 500L,
                    stepsPerMin = 42.0
                )
            ),
            payload = AgentFacePayload.EMPTY,
            nowMs = nowMs,
            triggerEvent = "periodic-status"
        )

        assertFalse(event.getBoolean("movement_fresh"))
        assertFalse(event.getBoolean("movement_active"))
        assertFalse(event.has("movement_at_ms"))
        assertFalse(event.has("steps_per_min"))
        assertEquals("USER_ACTIVITY_ACTIVE", event.getString("activity_state"))
        assertEquals(
            listOf("activity=USER_ACTIVITY_ACTIVE"),
            event.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun faceEventOmitsIndividuallyStaleMovementRateEvidence() {
        val nowMs = 1_000_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 118.0,
                heartRateAtMs = nowMs - 1_000L,
                heartRateSource = "health_services_measure"
            ),
            movementFields = StatusMovementFields(
                movementActive = true,
                movementAtMs = nowMs - 1_000L,
                stepsPerMin = 42.0,
                stepsPerMinAtMs = nowMs - 1_000L,
                stepsDelta = 21.0,
                stepsDeltaWindowMs = 30_000L,
                distanceMPerMin = 90.0,
                distanceMPerMinAtMs = 1_000L,
                distanceDeltaM = 45.0,
                distanceDeltaWindowMs = 30_000L
            )
        )
        val event = DynamicFaceEvent.toJson(
            state = DynamicFaceRules.select(status, nowMs),
            status = status,
            payload = AgentFacePayload.EMPTY,
            nowMs = nowMs,
            triggerEvent = "periodic-status"
        )

        assertEquals("movement_hr", event.getString("dynamic_face_mode"))
        assertTrue(event.getBoolean("movement_fresh"))
        assertEquals(42.0, event.getDouble("steps_per_min"), 0.001)
        assertEquals(nowMs - 1_000L, event.getLong("steps_per_min_at_ms"))
        assertFalse(event.has("distance_m_per_min"))
        assertFalse(event.has("distance_delta_m"))
        assertEquals(
            listOf("Walking", "HR 118", "Steps 42/min"),
            event.getJSONArray("dynamic_face_evidence").toStringList()
        )
        assertEquals(
            listOf("hr=118", "hr_source=health_services_measure", "movement=active", "steps_per_min=42.0"),
            event.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun faceEventOmitsImplausibleMovementRateLines() {
        val nowMs = 500_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 118.0,
                heartRateAtMs = 499_000L,
                heartRateSource = "health_services_measure"
            ),
            movementFields = StatusMovementFields(
                stepsPerMin = 999.0,
                stepsPerMinAtMs = 499_000L,
                stepsDelta = 999.0,
                stepsDeltaWindowMs = 60_000L,
                distanceMPerMin = 9_999.0,
                distanceMPerMinAtMs = 499_000L,
                distanceDeltaM = 9_999.0,
                distanceDeltaWindowMs = 60_000L,
                activityState = "USER_ACTIVITY_ACTIVE",
                activityAtMs = 499_500L
            )
        )

        val event = DynamicFaceEvent.toJson(
            state = DynamicFaceRules.select(status, nowMs),
            status = status,
            payload = AgentFacePayload.EMPTY,
            nowMs = nowMs,
            triggerEvent = "periodic-status"
        )

        assertEquals("heart_rate_high", event.getString("dynamic_face_mode"))
        assertFalse(event.getBoolean("movement_fresh"))
        assertFalse(event.has("movement_source"))
        assertFalse(event.has("steps_per_min"))
        assertFalse(event.has("steps_delta"))
        assertFalse(event.has("distance_m_per_min"))
        assertFalse(event.has("distance_delta_m"))
        assertEquals(
            listOf("HR 118"),
            event.getJSONArray("dynamic_face_evidence").toStringList()
        )
        assertEquals(
            listOf("HR 118", "Heart rate high", "Take the next minute slower."),
            event.getJSONArray("dynamic_face_visible_lines").toStringList()
        )
        assertEquals(
            listOf("hr=118", "hr_source=health_services_measure", "activity=USER_ACTIVITY_ACTIVE"),
            event.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun faceEventIncludesFreshRejectedHrvDiagnosticsWithoutUsingRejectedHrvEvidence() {
        val nowMs = 500_000L
        val event = DynamicFaceEvent.toJson(
            state = null,
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                hrvFields = StatusHrvFields(
                    hrvRmssdMs = 32.0,
                    hrvAtMs = 1_000L,
                    hrvRmssdRejectedMs = 12.0,
                    hrvRmssdRejectedAtMs = 499_500L,
                    hrvRmssdRejectedSampleAtMs = 506_000L,
                    hrvRmssdRejectedSource = "sensor_type_heart_beat",
                    hrvRmssdRejectedReason = "low_quality",
                    hrvRmssdRejectedQuality = 0.42,
                    hrvRmssdRejectedWindowMs = 24_000.0,
                    hrvRmssdRejectedMeanHeartRateBpm = 78.0,
                    hrvRmssdRejectedReferenceHeartRateBpm = 118.0,
                    hrvRmssdRejectedReferenceHeartRateAtMs = 499_000L,
                    hrvRmssdRejectedReferenceHeartRateSource = "health_services_measure",
                    hrvRmssdRejectedPreviousMs = 32.0,
                    hrvRmssdRejectedPreviousAtMs = 1_000L,
                    hrvRmssdRejectedCleanRrCount = 25,
                    hrvRmssdRejectedRawRrCount = 42,
                    hrvRmssdRejectedRrCount = 17,
                    hrvRmssdRejectedLowConfidenceRrCount = 9
                )
            ),
            payload = AgentFacePayload.EMPTY,
            nowMs = nowMs,
            triggerEvent = "periodic-status"
        )

        assertFalse(event.getBoolean("hrv_fresh"))
        assertTrue(event.getBoolean("hrv_rejected_fresh"))
        assertFalse(event.has("hrv_rmssd_ms"))
        assertEquals(12.0, event.getDouble("hrv_rmssd_rejected_ms"), 0.001)
        assertEquals("sensor_type_heart_beat", event.getString("hrv_rmssd_rejected_source"))
        assertEquals("low_quality", event.getString("hrv_rmssd_rejected_reason"))
        assertEquals(506_000L, event.getLong("hrv_rmssd_rejected_sample_at_ms"))
        assertEquals(0.42, event.getDouble("hrv_rmssd_rejected_quality"), 0.001)
        assertEquals(118.0, event.getDouble("hrv_rmssd_rejected_reference_heart_rate_bpm"), 0.001)
        assertEquals(499_000L, event.getLong("hrv_rmssd_rejected_reference_heart_rate_at_ms"))
        assertEquals(
            "health_services_measure",
            event.getString("hrv_rmssd_rejected_reference_heart_rate_source")
        )
        assertEquals(32.0, event.getDouble("hrv_rmssd_rejected_previous_ms"), 0.001)
        assertEquals(1_000L, event.getLong("hrv_rmssd_rejected_previous_at_ms"))
        assertEquals(42, event.getInt("hrv_rmssd_rejected_raw_rr_count"))
        assertEquals(17, event.getInt("hrv_rmssd_rejected_rr_count"))
        assertEquals(9, event.getInt("hrv_rmssd_rejected_low_confidence_rr_count"))
        assertEquals(
            listOf(
                "hrv_rejected=low_quality",
                "hrv_rejected_source=sensor_type_heart_beat",
                "hrv_rejected_ref_hr=118",
                "hrv_rejected_ref_source=health_services_measure",
                "rmssd_rejected=12",
                "hrv_rejected_q=0.42",
                "hrv_rejected_rr=25/42",
                "hrv_rejected_low_conf_rr=9"
            ),
            event.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun faceEventIncludesRejectedHrvWindowEvenWithoutRmssdValue() {
        val nowMs = 500_000L
        val event = DynamicFaceEvent.toJson(
            state = null,
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                hrvFields = StatusHrvFields(
                    hrvRmssdRejectedAtMs = 499_500L,
                    hrvRmssdRejectedReason = "insufficient_window",
                    hrvRmssdRejectedQuality = 0.47,
                    hrvRmssdRejectedWindowMs = 12_000.0,
                    hrvRmssdRejectedCleanRrCount = 24,
                    hrvRmssdRejectedRawRrCount = 24,
                    hrvRmssdRejectedRrCount = 0,
                    hrvRmssdRejectedLowConfidenceRrCount = 0
                )
            ),
            payload = AgentFacePayload.EMPTY,
            nowMs = nowMs,
            triggerEvent = "periodic-status"
        )

        assertFalse(event.getBoolean("hrv_fresh"))
        assertTrue(event.getBoolean("hrv_rejected_fresh"))
        assertFalse(event.has("hrv_rmssd_rejected_ms"))
        assertEquals("insufficient_window", event.getString("hrv_rmssd_rejected_reason"))
        assertEquals(24, event.getInt("hrv_rmssd_rejected_clean_rr_count"))
        assertEquals(24, event.getInt("hrv_rmssd_rejected_raw_rr_count"))
        assertEquals(0, event.getInt("hrv_rmssd_rejected_low_confidence_rr_count"))
    }

    @Test
    fun faceEventOmitsAcceptedVitalsWhenAvailabilityFlagsAreMissing() {
        val nowMs = 500_000L
        val event = DynamicFaceEvent.toJson(
            state = null,
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateBpm = 124.0,
                    heartRateAtMs = 499_000L
                ),
                hrvFields = StatusHrvFields(
                    hrvRmssdMs = 16.0,
                    hrvAtMs = 499_000L
                )
            ),
            payload = AgentFacePayload.EMPTY,
            nowMs = nowMs,
            triggerEvent = "periodic-status"
        )

        assertFalse(event.getBoolean("heart_rate_available"))
        assertFalse(event.getBoolean("heart_rate_fresh"))
        assertFalse(event.getBoolean("hrv_available"))
        assertFalse(event.getBoolean("hrv_fresh"))
        assertFalse(event.has("heart_rate_bpm"))
        assertFalse(event.has("hrv_rmssd_ms"))
        assertEquals(emptyList<String>(), event.getJSONArray("stress_signal").toStringList())
    }

    @Test
    fun faceEmissionDecisionLogsFirstThenHoldsBatteryCadenceForSignatureChanges() {
        assertTrue(
            DynamicFaceEvent.shouldEmit(
                nowMs = 1_000L,
                lastAtMs = 0L,
                currentSignature = "normal",
                lastSignature = null,
                force = false,
                intervalMs = 60_000L
            )
        )
        assertFalse(
            DynamicFaceEvent.shouldEmit(
                nowMs = 20_000L,
                lastAtMs = 1_000L,
                currentSignature = "normal",
                lastSignature = "normal",
                force = false,
                intervalMs = 60_000L
            )
        )
        assertFalse(
            DynamicFaceEvent.shouldEmit(
                nowMs = 20_000L,
                lastAtMs = 1_000L,
                currentSignature = "heart_rate_high|90|HR 112",
                lastSignature = "normal",
                force = false,
                intervalMs = 60_000L
            )
        )
        assertTrue(
            DynamicFaceEvent.shouldEmit(
                nowMs = 62_000L,
                lastAtMs = 1_000L,
                currentSignature = "normal",
                lastSignature = "normal",
                force = false,
                intervalMs = 60_000L
            )
        )
        assertTrue(
            DynamicFaceEvent.shouldEmit(
                nowMs = 62_000L,
                lastAtMs = 1_000L,
                currentSignature = "heart_rate_high|90|HR 112",
                lastSignature = "normal",
                force = false,
                intervalMs = 60_000L
            )
        )
        assertTrue(
            DynamicFaceEvent.shouldEmit(
                nowMs = 500L,
                lastAtMs = 62_000L,
                currentSignature = "normal",
                lastSignature = "normal",
                force = false,
                intervalMs = 60_000L
            )
        )
    }

    @Test
    fun faceSignatureChangesWhenPresentationStyleChanges() {
        val content = DynamicFaceState(
            mode = "agent_weather",
            priority = 62,
            largeText = "RAIN",
            headline = "Rain by commute",
            message = "Take umbrella.",
            accentColor = 0xFF7EC8FF.toInt(),
            backgroundColor = 0xFF03111C.toInt(),
            metricScale = 1.02f,
            evidence = listOf("Rain starts soon")
        )
        val restyled = content.copy(
            accentColor = 0xFFFFC04D.toInt(),
            metricScale = 1.15f,
            minimal = true
        )

        assertTrue(DynamicFaceEvent.signature(content) != DynamicFaceEvent.signature(restyled))
    }

    @Test
    fun faceSignatureChangesWhenExplicitWatchfaceLinesChange() {
        val base = DynamicFaceState(
            mode = "agent_weather",
            priority = 62,
            largeText = "RAIN",
            headline = "Rain by commute",
            message = "Take umbrella.",
            accentColor = 0xFF7EC8FF.toInt(),
            backgroundColor = 0xFF03111C.toInt(),
            metricScale = 1.02f,
            evidence = listOf("Rain starts soon"),
            watchFaceLines = listOf("RAIN", "Rain by commute", "Take umbrella", "Leave 07:40")
        )
        val changedCenterCopy = base.copy(
            watchFaceLines = listOf("RAIN", "Rain by commute", "Take jacket", "Leave 07:35")
        )

        assertTrue(DynamicFaceEvent.signature(base) != DynamicFaceEvent.signature(changedCenterCopy))
    }

    @Test
    fun faceSignatureIgnoresPriorityAgeAuditFieldsButTracksPriorityAndFaults() {
        val base = DynamicFaceState(
            mode = "agent_weather",
            priority = 80,
            largeText = "RAIN",
            headline = "Rain by commute",
            message = "Take umbrella.",
            accentColor = 0xFF7EC8FF.toInt(),
            backgroundColor = 0xFF03111C.toInt(),
            metricScale = 1.02f,
            evidence = listOf("Rain starts soon"),
            priorityBase = 90,
            prioritySource = "agent",
            priorityAgeMs = 10_000L,
            priorityFutureSkewMs = 1_000L
        )
        val sameDecisionOneSecondLater = base.copy(
            priorityAgeMs = 11_000L,
            priorityFutureSkewMs = 2_000L
        )
        val decayedPriority = base.copy(priority = 79)
        val timestampFault = base.copy(priorityTimestampFault = true)

        assertEquals(
            DynamicFaceEvent.signature(base),
            DynamicFaceEvent.signature(sameDecisionOneSecondLater)
        )
        assertTrue(DynamicFaceEvent.signature(base) != DynamicFaceEvent.signature(decayedPriority))
        assertTrue(DynamicFaceEvent.signature(base) != DynamicFaceEvent.signature(timestampFault))
    }

    @Test
    fun faceDecisionSignatureChangesWhenHiddenCandidateOrPresentationChanges() {
        val visible = null
        val weather = DynamicFaceState(
            mode = "agent_weather",
            priority = 90,
            largeText = "RAIN",
            headline = "Rain by commute",
            message = "Take umbrella.",
            accentColor = 0xFF7EC8FF.toInt(),
            backgroundColor = 0xFF03111C.toInt(),
            metricScale = 1.02f,
            evidence = listOf("Rain starts soon"),
            prioritySource = "agent"
        )
        val commute = weather.copy(
            mode = "agent_commute",
            largeText = "LEAVE",
            headline = "Leave now",
            message = "Use platform 2."
        )

        val hiddenWeather = DynamicFaceEvent.decisionSignature(
            visibleState = visible,
            candidateState = weather,
            presentationMode = "health_upload_warning"
        )
        val hiddenCommute = DynamicFaceEvent.decisionSignature(
            visibleState = visible,
            candidateState = commute,
            presentationMode = "health_upload_warning"
        )
        val hiddenWeatherBehindMic = DynamicFaceEvent.decisionSignature(
            visibleState = visible,
            candidateState = weather,
            presentationMode = "mic_rearm_required"
        )

        assertTrue(hiddenWeather != DynamicFaceEvent.signature(visible))
        assertTrue(hiddenWeather != hiddenCommute)
        assertTrue(hiddenWeather != hiddenWeatherBehindMic)
    }

    @Test
    fun faceDecisionSignatureChangesWhenCompetingCandidateChanges() {
        val visible = DynamicFaceState(
            mode = "heart_rate_attention",
            priority = 64,
            largeText = "HR 101",
            headline = "Heart rate up",
            message = "Notice the context.",
            accentColor = 0xFFFFC04D.toInt(),
            backgroundColor = 0xFF111006.toInt(),
            metricScale = 1.08f,
            evidence = listOf("HR 101")
        )
        val staleWeather = DynamicFaceState(
            mode = "agent_weather",
            priority = 54,
            largeText = "RAIN",
            headline = "Rain by commute",
            message = "Take umbrella.",
            accentColor = 0xFF7EC8FF.toInt(),
            backgroundColor = 0xFF03111C.toInt(),
            metricScale = 1.02f,
            evidence = listOf("Leave by 07:40"),
            priorityBase = 80,
            prioritySource = "agent",
            priorityAgeMs = 8_400_000L
        )
        val freshWeather = staleWeather.copy(priority = 78, priorityAgeMs = 600_000L)

        val staleSignature = DynamicFaceEvent.decisionSignature(
            visibleState = visible,
            candidateState = visible,
            competingState = staleWeather,
            presentationMode = "heart_rate_attention"
        )
        val freshSignature = DynamicFaceEvent.decisionSignature(
            visibleState = visible,
            candidateState = visible,
            competingState = freshWeather,
            presentationMode = "heart_rate_attention"
        )

        assertTrue(staleSignature != freshSignature)
    }

    @Test
    fun faceDecisionSignatureChangesWhenNormalDrivePresentationPriorityChanges() {
        val firstPresentation = ClawHarkPresentation(
            mode = "agent_drive",
            title = "Deep work",
            shortText = "Deep work",
            detailText = "Draft outline\nSend notes",
            rangeValue = 50f,
            warning = false,
            evidence = listOf("Deep work", "Draft outline", "Send notes")
        )
        val urgentPresentation = firstPresentation.copy(
            rangeValue = 90f,
            warning = true
        )

        val firstSignature = DynamicFaceEvent.decisionSignature(
            visibleState = null,
            candidateState = null,
            presentationMode = "agent_drive",
            presentationSignature = ComplicationInsightEvent.signature(firstPresentation)
        )
        val urgentSignature = DynamicFaceEvent.decisionSignature(
            visibleState = null,
            candidateState = null,
            presentationMode = "agent_drive",
            presentationSignature = ComplicationInsightEvent.signature(urgentPresentation)
        )

        assertTrue(firstSignature != urgentSignature)
    }

    @Test
    fun faceDecisionSignatureChangesWhenOnlyRejectedAgentFaceAuditChanges() {
        val visiblePresentation = ClawHarkPresentation(
            mode = "agent_drive",
            title = "Bring umbrella",
            shortText = "Bring umbrella",
            detailText = "Rain starts soon\nLeave by 07:40",
            rangeValue = 50f,
            warning = false,
            evidence = listOf("Bring umbrella", "Rain starts soon", "Leave by 07:40")
        )
        val lowAgentFace = "agent_face_dynamic_context_effective_priority=10"
        val higherAgentFace = "agent_face_dynamic_context_effective_priority=20"

        val lowSignature = DynamicFaceEvent.decisionSignature(
            visibleState = null,
            candidateState = null,
            presentationMode = "agent_drive",
            presentationSignature = ComplicationInsightEvent.signature(visiblePresentation),
            agentFaceSignature = lowAgentFace
        )
        val higherSignature = DynamicFaceEvent.decisionSignature(
            visibleState = null,
            candidateState = null,
            presentationMode = "agent_drive",
            presentationSignature = ComplicationInsightEvent.signature(visiblePresentation),
            agentFaceSignature = higherAgentFace
        )

        assertTrue(lowSignature != higherSignature)
        assertFalse(
            DynamicFaceEvent.shouldEmit(
                nowMs = 2_000L,
                lastAtMs = 1_000L,
                currentSignature = higherSignature,
                lastSignature = lowSignature,
                force = false,
                intervalMs = 60_000L
            )
        )
        assertTrue(
            DynamicFaceEvent.shouldEmit(
                nowMs = 62_000L,
                lastAtMs = 1_000L,
                currentSignature = higherSignature,
                lastSignature = lowSignature,
                force = false,
                intervalMs = 60_000L
            )
        )
    }

    @Test
    fun faceDecisionSignatureChangesWhenOnlyAgentFeedbackKeyChanges() {
        val visiblePresentation = ClawHarkPresentation(
            mode = "agent_drive",
            title = "Bring umbrella",
            shortText = "Bring umbrella",
            detailText = "Rain starts soon\nLeave by 07:40",
            rangeValue = 50f,
            warning = false,
            evidence = listOf("Bring umbrella", "Rain starts soon", "Leave by 07:40")
        )
        val payload = AgentFacePayload(
            headline = "Bring umbrella",
            message = "Rain starts near commute.",
            priority = "80",
            feedbackKey = "root-weather-first",
            updatedAtMs = 99_000L,
            watchFaceLines = listOf("Bring umbrella", "Rain starts soon", "Leave by 07:40")
        )
        val firstAgentFace = AgentFaceAuditFields.decisionSignature(
            payload = payload,
            nowMs = 100_000L,
            presentationMode = "agent_drive"
        )
        val secondAgentFace = AgentFaceAuditFields.decisionSignature(
            payload = payload.copy(feedbackKey = "root-weather-second"),
            nowMs = 100_000L,
            presentationMode = "agent_drive"
        )

        val firstSignature = DynamicFaceEvent.decisionSignature(
            visibleState = null,
            candidateState = null,
            presentationMode = "agent_drive",
            presentationSignature = ComplicationInsightEvent.signature(visiblePresentation),
            agentFaceSignature = firstAgentFace
        )
        val secondSignature = DynamicFaceEvent.decisionSignature(
            visibleState = null,
            candidateState = null,
            presentationMode = "agent_drive",
            presentationSignature = ComplicationInsightEvent.signature(visiblePresentation),
            agentFaceSignature = secondAgentFace
        )

        assertTrue(firstAgentFace.contains("agent_face_feedback_key=root-weather-first"))
        assertTrue(secondAgentFace.contains("agent_face_feedback_key=root-weather-second"))
        assertTrue(firstSignature != secondSignature)
        assertFalse(
            DynamicFaceEvent.shouldEmit(
                nowMs = 2_000L,
                lastAtMs = 1_000L,
                currentSignature = secondSignature,
                lastSignature = firstSignature,
                force = false,
                intervalMs = 60_000L
            )
        )
        assertTrue(
            DynamicFaceEvent.shouldEmit(
                nowMs = 62_000L,
                lastAtMs = 1_000L,
                currentSignature = secondSignature,
                lastSignature = firstSignature,
                force = false,
                intervalMs = 60_000L
            )
        )
    }

    @Test
    fun faceEventAuditsAgentDynamicContextSelectionOutcomeForFeedback() {
        val nowMs = 100_000L
        val status = ClawHarkStatus(recording = true, pendingChunks = 0)
        val payload = AgentFacePayload(
            headline = "Rain soon",
            message = "Take umbrella before leaving.",
            updatedAtMs = 95_000L,
            dynamicContext = AgentFaceDynamicContext(
                mode = "weather",
                largeText = "RAIN",
                priority = 90,
                priorityReason = "Rain overlaps commute",
                feedbackKey = "weather-commute-2026-05-22",
                watchFaceLines = listOf(
                    "RAIN",
                    "Rain soon",
                    "Take umbrella",
                    "Leave 07:40"
                )
            )
        )
        val decision = WatchFaceDecisionSelector.select(status, payload, nowMs)

        val event = DynamicFaceEvent.toJson(
            state = decision.dynamicCandidate,
            status = status,
            payload = payload,
            nowMs = nowMs,
            triggerEvent = "agent-face-sync",
            presentation = decision.presentation
        )

        assertEquals("agent_weather", event.getString("dynamic_face_mode"))
        assertEquals("agent", event.getString("dynamic_face_priority_source"))
        assertEquals("weather", event.getString("agent_face_dynamic_context_mode"))
        assertEquals(90, event.getInt("agent_face_dynamic_context_effective_priority"))
        assertTrue(event.getBoolean("agent_face_dynamic_context_active"))
        assertTrue(event.getBoolean("agent_face_dynamic_context_candidate"))
        assertTrue(event.getBoolean("agent_face_dynamic_context_selected"))
        assertEquals("selected", event.getString("agent_face_dynamic_context_selection_reason"))
        assertEquals("Rain overlaps commute", event.getString("dynamic_face_priority_reason"))
        assertEquals("weather-commute-2026-05-22", event.getString("dynamic_face_feedback_key"))
        assertEquals(1, event.getInt("agent_face_decision_signature_version"))
        val decisionSignature = event.getString("agent_face_decision_signature")
        assertEquals(
            AgentFaceAuditFields.decisionSignature(
                payload = payload,
                nowMs = nowMs,
                candidateDynamicState = decision.dynamicCandidate,
                selectedDynamicState = decision.selectedDynamicFace,
                presentationMode = decision.presentation.mode
            ),
            decisionSignature
        )
        assertTrue(decisionSignature.contains("agent_face_dynamic_context_feedback_key=weather-commute-2026-05-22"))
        assertTrue(decisionSignature.contains("agent_face_dynamic_context_selection_outcome=selected"))
        assertEquals(1, event.getInt("agent_face_priority_feedback_schema_version"))
        val feedbackEvents = event.getJSONArray("agent_face_priority_feedback_events")
        assertEquals(1, feedbackEvents.length())
        val feedbackEvent = feedbackEvents.getJSONObject(0)
        assertEquals("dynamic_context", feedbackEvent.getString("target"))
        assertEquals("weather-commute-2026-05-22", feedbackEvent.getString("feedback_key"))
        assertEquals("selected", feedbackEvent.getString("outcome"))
        assertEquals("selected", feedbackEvent.getString("reason"))
        assertEquals(decisionSignature, feedbackEvent.getString("decision_signature"))
        assertEquals(1, feedbackEvent.getInt("decision_signature_version"))
        assertEquals(90, feedbackEvent.getInt("effective_priority"))
        assertEquals(90, feedbackEvent.getInt("base_priority"))
        assertTrue(feedbackEvent.getBoolean("selected"))
        assertTrue(feedbackEvent.getBoolean("candidate"))
        assertFalse(event.has("agent_face_dynamic_context_competing_mode"))
    }

    @Test
    fun faceEventAuditsAgentPriorityFutureSkewFault() {
        val nowMs = 100_000L
        val futureSkewMs = DynamicFacePriority.MAX_AGENT_FUTURE_SKEW_MS + 3 * 60 * 60 * 1000L
        val freshForMs = 24 * 60 * 60 * 1000L
        val status = ClawHarkStatus(recording = true, pendingChunks = 0)
        val payload = AgentFacePayload(
            headline = "Rain soon",
            message = "Take umbrella before leaving.",
            updatedAtMs = nowMs + futureSkewMs,
            dynamicContext = AgentFaceDynamicContext(
                mode = "weather",
                largeText = "RAIN",
                priority = 90,
                priorityFreshForMs = freshForMs,
                watchFaceLines = listOf(
                    "RAIN",
                    "Rain soon",
                    "Take umbrella"
                )
            )
        )
        val decision = WatchFaceDecisionSelector.select(status, payload, nowMs)

        val event = DynamicFaceEvent.toJson(
            state = decision.dynamicCandidate,
            status = status,
            payload = payload,
            nowMs = nowMs,
            triggerEvent = "agent-face-sync",
            presentation = decision.presentation
        )

        assertEquals("agent_weather", event.getString("dynamic_face_mode"))
        assertEquals(54, event.getInt("dynamic_face_priority"))
        assertEquals(futureSkewMs, event.getLong("dynamic_face_priority_future_skew_ms"))
        assertTrue(event.getBoolean("dynamic_face_priority_timestamp_fault"))
        assertEquals(futureSkewMs, event.getLong("agent_face_dynamic_context_priority_future_skew_ms"))
        assertTrue(event.getBoolean("agent_face_dynamic_context_priority_timestamp_fault"))
    }

    @Test
    fun faceEventIncludesDriveWatchfaceLinesForAudit() {
        val event = DynamicFaceEvent.toJson(
            state = null,
            status = ClawHarkStatus(recording = true, pendingChunks = 0),
            payload = AgentFacePayload(
                headline = "Leave in ten",
                message = "Rain starts near departure.",
                watchFaceLines = listOf(
                    "Leave in ten",
                    "Rain near departure",
                    "Take umbrella",
                    "Train 07:42"
                )
            ),
            nowMs = 100_000L,
            triggerEvent = "periodic-status"
        )

        assertEquals(
            listOf("Leave in ten", "Rain near departure", "Take umbrella", "Train 07:42"),
            event.getJSONArray("agent_face_watchface_lines").toStringList()
        )
    }

    @Test
    fun bridgeFieldsIncludeFullFaceDecisionAndClearNormalState() {
        val state = DynamicFaceState(
            mode = "heart_rate_high",
            priority = 90,
            largeText = "HR 116",
            headline = "Heart rate high",
            message = "Take the next minute slower.",
            accentColor = 0xFFFF6B35.toInt(),
            backgroundColor = 0xFF180805.toInt(),
            metricScale = 1.14f,
            evidence = listOf("HR 116", "HR 1m 112"),
            watchFaceLines = listOf("HR 116", "Heart rate high", "Slow down now", "HR 1m 112")
        )
        val competingState = DynamicFaceState(
            mode = "agent_weather",
            priority = 83,
            largeText = "Rain",
            headline = "Rain soon",
            message = "Pack jacket.",
            accentColor = 0xFF55C7F7.toInt(),
            backgroundColor = 0xFF04151D.toInt(),
            metricScale = 1.0f,
            evidence = listOf("Agent weather"),
            prioritySource = "agent"
        )
        val json = org.json.JSONObject().apply {
            put("dynamic_face_hr_hrv_signal_skew_ms", 0L)
            put("dynamic_face_hr_hrv_signal_aligned", true)
            put("dynamic_face_hr_hrv_signal_max_skew_ms", 45_000L)
            put("dynamic_face_hr_hrv_baseline_warmup", true)
            put("dynamic_face_heart_rate_baseline_mature", false)
            put("dynamic_face_heart_rate_baseline_samples", 0)
            put("dynamic_face_hrv_baseline_mature", false)
            put("dynamic_face_hrv_baseline_samples", 0)
            put("dynamic_face_priority_future_skew_ms", 1_000L)
            put("dynamic_face_priority_timestamp_fault", true)
            put("dynamic_face_competing_mode", "stale")
            put("dynamic_face_competing_priority", 1)
            put("dynamic_face_competing_priority_source", "stale")
            put("dynamic_face_competing_priority_margin", 1)
        }

        val presentation = ClawHarkPresentation(
            mode = "heart_rate_high",
            title = "HR 116",
            shortText = "HR 116",
            detailText = "Heart rate high\nTake the next minute slower.\nHR 116\nHR 1m 112",
            rangeValue = 90f,
            warning = true,
            evidence = listOf("HR 116", "HR 1m 112")
        )

        DynamicFaceBridgeFields.putInto(
            json = json,
            state = state,
            atMs = 123_000L,
            presentation = presentation,
            competingState = competingState
        )

        assertEquals(123_000L, json.getLong("dynamic_face_at_ms"))
        assertEquals("heart_rate_high", json.getString("dynamic_face_mode"))
        assertEquals(DynamicFaceEvent.signature(state), json.getString("dynamic_face_signature"))
        assertTrue(json.getBoolean("dynamic_face_takeover"))
        assertFalse(json.getBoolean("dynamic_face_minimal"))
        assertEquals(90, json.getInt("dynamic_face_priority"))
        assertEquals("HR 116", json.getString("dynamic_face_large_text"))
        assertEquals("Heart rate high", json.getString("dynamic_face_headline"))
        assertEquals("Take the next minute slower.", json.getString("dynamic_face_message"))
        assertEquals(1.14, json.getDouble("dynamic_face_metric_scale"), 0.001)
        assertEquals("#FFFF6B35", json.getString("dynamic_face_accent_color"))
        assertEquals("#FF180805", json.getString("dynamic_face_background_color"))
        assertEquals(listOf("HR 116", "HR 1m 112"), json.getJSONArray("dynamic_face_evidence").toStringList())
        assertFalse(json.has("dynamic_face_hr_hrv_signal_skew_ms"))
        assertFalse(json.has("dynamic_face_hr_hrv_signal_aligned"))
        assertFalse(json.has("dynamic_face_hr_hrv_signal_max_skew_ms"))
        assertFalse(json.has("dynamic_face_hr_hrv_baseline_warmup"))
        assertFalse(json.has("dynamic_face_heart_rate_baseline_mature"))
        assertFalse(json.has("dynamic_face_heart_rate_baseline_samples"))
        assertFalse(json.has("dynamic_face_hrv_baseline_mature"))
        assertFalse(json.has("dynamic_face_hrv_baseline_samples"))
        assertEquals(
            listOf("HR 116", "Heart rate high", "Slow down now", "HR 1m 112"),
            json.getJSONArray("dynamic_face_watchface_lines").toStringList()
        )
        assertEquals(4, json.getInt("dynamic_face_watchface_line_count"))
        assertEquals(
            listOf("HR 116", "Heart rate high", "Take the next minute slower.", "HR 1m 112"),
            json.getJSONArray("dynamic_face_visible_lines").toStringList()
        )
        assertEquals(4, json.getInt("dynamic_face_visible_line_count"))
        assertEquals("agent_weather", json.getString("dynamic_face_competing_mode"))
        assertEquals(83, json.getInt("dynamic_face_competing_priority"))
        assertEquals("agent", json.getString("dynamic_face_competing_priority_source"))
        assertEquals(-7, json.getInt("dynamic_face_competing_priority_margin"))

        DynamicFaceBridgeFields.putInto(json, state = null, atMs = 124_000L)

        assertEquals(124_000L, json.getLong("dynamic_face_at_ms"))
        assertEquals("normal", json.getString("dynamic_face_mode"))
        assertEquals("normal", json.getString("dynamic_face_signature"))
        assertFalse(json.getBoolean("dynamic_face_takeover"))
        assertFalse(json.getBoolean("dynamic_face_minimal"))
        assertEquals(emptyList<String>(), json.getJSONArray("dynamic_face_evidence").toStringList())
        assertFalse(json.has("dynamic_face_watchface_lines"))
        assertFalse(json.has("dynamic_face_watchface_line_count"))
        assertEquals(emptyList<String>(), json.getJSONArray("dynamic_face_visible_lines").toStringList())
        assertEquals(0, json.getInt("dynamic_face_visible_line_count"))
        assertFalse(json.has("dynamic_face_priority"))
        assertFalse(json.has("dynamic_face_priority_future_skew_ms"))
        assertFalse(json.has("dynamic_face_priority_timestamp_fault"))
        assertFalse(json.has("dynamic_face_large_text"))
        assertFalse(json.has("dynamic_face_message"))
        assertFalse(json.has("dynamic_face_accent_color"))
        assertFalse(json.has("dynamic_face_competing_mode"))
        assertFalse(json.has("dynamic_face_competing_priority"))
        assertFalse(json.has("dynamic_face_competing_priority_source"))
        assertFalse(json.has("dynamic_face_competing_priority_margin"))
    }

    private fun JSONArray.toStringList(): List<String> {
        return buildList {
            for (i in 0 until length()) add(getString(i))
        }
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
