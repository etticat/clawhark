package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthEvidenceEventFieldsTest {
    @Test
    fun latestFromStatusPreservesStressDisplayAuditState() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            uploadFields = StatusUploadFields(
                uploadsSucceeded = 20
            ),
            healthUploadFields = StatusHealthUploadFields(
                healthStatus = "tracking"
            ),
            stressFields = StatusStressFields(
                stressScore = 84,
                stressAvailable = true,
                stressConfidence = 0.86,
                stressConfidenceTier = "strong",
                stressDisplayable = false,
                stressDisplayState = "blocked",
                stressStaleAfterMs = 219_500L,
                stressShortText = "STR 84!",
                stressAtMs = 99_500L,
                stressDisplayBlockers = listOf("stress_signals_time_skewed")
            )
        )

        val latest = HealthEvidenceEventFields.latestFrom(status)

        assertEquals("tracking", latest.status)
        assertEquals("blocked", latest.stressDisplayState)
        assertEquals(219_500L, latest.stressStaleAfterMs)
        assertEquals("strong", latest.stressConfidenceTier)
        assertFalse(latest.stressDisplayable)
        assertEquals(listOf("stress_signals_time_skewed"), latest.stressDisplayBlockers)
    }

    @Test
    fun runtimeStatusFieldsAreWrittenForDriveAudit() {
        val status = ClawHarkStatus(
            recording = false,
            pendingChunks = 4,
            recorderEnabled = false,
            uploadFields = StatusUploadFields(
                uploadsSucceeded = 7,
                uploadsFailed = 1,
                uploadsAttempted = 8,
                driveStatus = "FAILED",
                driveLastOperation = "health_upload",
                driveLastStage = "upload",
                driveLastSuccess = false,
                driveLastHttpCode = 401,
                driveLastErrorKind = "http_401",
                driveLastDiagnosticAtMs = 99_000L,
                driveConsecutiveFailures = 3,
                driveTokenRefreshCount = 2,
                driveFolderKnown = true,
                driveAccountEmail = "watch-uploader@example.com",
                driveAccountDisplayName = "Watch Uploader",
                driveAccountPermissionId = "perm123",
                driveAccountIdentityAtMs = 98_500L,
                lastUnexpected = "Mic silenced by system"
            ),
            micFields = StatusMicFields(
                micSilencedBySystem = true,
                recorderServiceRecording = true,
                audioRecordRecordingState = 3,
                audioRecordActive = true,
                micHardwareActive = false,
                micSessionPresent = true,
                micSessionActive = false,
                micSessionObservable = true,
                audioSessionId = 42,
                recordingStartedMs = 95_000L,
                totalChunks = 12,
                chunksWithVoice = 7,
                chunksWithoutVoice = 5,
                readErrors = 3,
                micRearmAttempts = 2,
                micRearmInFlight = true,
                audioReadRestartInFlight = true
            ),
            batteryFields = StatusBatteryFields(
                batteryLevel = 17,
                batteryCharging = true,
                batteryDrainPercentPerHour = 6.5
            ),
            healthUploadFields = StatusHealthUploadFields(
                healthStatus = "tracking",
                healthUploadStatus = "OK 1 batch",
                healthUploadRunning = false
            ),
            appFields = StatusAppFields(
                appVersionName = "1.2.11",
                appVersionCode = 15,
                watchfacePackageInstalled = true,
                watchfaceVersionName = "1.2.11",
                watchfaceVersionCode = 15,
                watchfaceVersionAligned = true
            )
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, status, nowMs = 100_000L)

        assertFalse(json.getBoolean("recorder_enabled"))
        assertFalse(json.getBoolean("recording"))
        assertEquals(4, json.getInt("pending_local_chunks"))
        assertEquals(7, json.getInt("uploads_succeeded"))
        assertEquals(1, json.getInt("uploads_failed"))
        assertEquals(8, json.getInt("uploads_attempted"))
        assertTrue(json.getBoolean("recording_upload_warning"))
        assertEquals("FAILED", json.getString("last_drive_status"))
        assertEquals("health_upload", json.getString("drive_last_operation"))
        assertEquals("upload", json.getString("drive_last_stage"))
        assertFalse(json.getBoolean("drive_last_success"))
        assertEquals(401, json.getInt("drive_last_http_code"))
        assertEquals("http_401", json.getString("drive_last_error_kind"))
        assertEquals(99_000L, json.getLong("drive_last_diagnostic_at_ms"))
        assertEquals(3, json.getInt("drive_consecutive_failures"))
        assertEquals(2, json.getInt("drive_token_refresh_count"))
        assertTrue(json.getBoolean("drive_folder_known"))
        assertEquals("watch-uploader@example.com", json.getString("drive_account_email"))
        assertEquals("Watch Uploader", json.getString("drive_account_display_name"))
        assertEquals("perm123", json.getString("drive_account_permission_id"))
        assertEquals(98_500L, json.getLong("drive_account_identity_at_ms"))
        assertEquals("Mic silenced by system", json.getString("last_unexpected_status"))
        assertTrue(json.getBoolean("mic_silenced_by_system"))
        assertTrue(json.getBoolean("recorder_service_recording"))
        assertEquals(3, json.getInt("audio_record_recording_state"))
        assertTrue(json.getBoolean("audio_record_active"))
        assertFalse(json.getBoolean("mic_hardware_active"))
        assertTrue(json.getBoolean("mic_session_present"))
        assertFalse(json.getBoolean("mic_session_active"))
        assertTrue(json.getBoolean("mic_session_observable"))
        assertEquals(42, json.getInt("audio_session_id"))
        assertEquals(95_000L, json.getLong("recording_started_ms"))
        assertEquals(12, json.getInt("total_chunks"))
        assertEquals(7, json.getInt("chunks_with_voice"))
        assertEquals(5, json.getInt("chunks_without_voice"))
        assertEquals(3, json.getInt("read_errors"))
        assertEquals(2, json.getInt("mic_rearm_attempts"))
        assertTrue(json.getBoolean("mic_rearm_in_flight"))
        assertTrue(json.getBoolean("audio_read_restart_in_flight"))
        assertEquals(17, json.getInt("battery_level"))
        assertTrue(json.getBoolean("battery_charging"))
        assertEquals(6.5, json.getDouble("battery_drain_percent_per_hour"), 0.001)
        assertEquals("tracking", json.getString("health_status"))
        assertEquals("OK 1 batch", json.getString("health_upload_status"))
        assertFalse(json.getBoolean("health_upload_running"))
        assertEquals("1.2.11", json.getString("app_version_name"))
        assertEquals(15L, json.getLong("app_version_code"))
        assertTrue(json.getBoolean("watchface_package_installed"))
        assertEquals("1.2.11", json.getString("watchface_version_name"))
        assertEquals(15L, json.getLong("watchface_version_code"))
        assertTrue(json.getBoolean("watchface_version_aligned"))
    }

    @Test
    fun capabilitySupportFlagsAreWrittenForDriveAudit() {
        val latest = HealthMetricsLatest(
            healthCapabilitiesAtMs = 200_000L,
            androidSensorCapabilitiesAtMs = 199_000L,
            appTargetSdkInt = 33,
            healthServicesMeasureDataTypes = listOf("HeartRate"),
            healthServicesPassiveDataTypes = listOf("Daily Steps", "Daily Distance"),
            samsungHealthSensorTrackerTypes = listOf("HEART_RATE_CONTINUOUS", "EDA_CONTINUOUS"),
            samsungHealthSensorStartedTrackerTypes = listOf("HEART_RATE_CONTINUOUS"),
            samsungHealthSensorTrackerStartErrors = listOf("EDA_CONTINUOUS: permission missing"),
            samsungHealthSensorCorePermissions = listOf(HealthPermissionPolicy.PERMISSION_BODY_SENSORS),
            samsungHealthSensorAdvancedPermissions = listOf(HealthPermissionPolicy.PERMISSION_BODY_SENSORS),
            samsungHealthSensorMissingCorePermissions = emptyList(),
            samsungHealthSensorMissingAdvancedPermissions = listOf(HealthPermissionPolicy.PERMISSION_BODY_SENSORS),
            samsungHealthSensorSdkAvailable = true,
            samsungHealthPlatformConnected = true,
            samsungHealthConnectionErrorCode = 1,
            samsungHealthConnectionErrorName = "health_platform_old_version",
            samsungHealthConnectionResolutionAvailable = true,
            samsungHeartRateIbiSupported = true,
            samsungHeartRateTrackerStarted = true,
            samsungPpgContinuousSupported = false,
            samsungEdaContinuousSupported = true,
            samsungEdaTrackerStarted = false,
            samsungMfBiaOnDemandSupported = false,
            heartRateMeasureSupported = true,
            heartRatePassiveSupported = false,
            dailyStepsSupported = true,
            dailyCaloriesSupported = true,
            dailyDistanceSupported = false,
            rawHeartBeatSensorAvailable = false,
            rawHeartBeatSensorName = "Stale raw beat",
            rawHeartRateSensorAvailable = true,
            rawHeartRateSensorName = "Pixel optical HR",
            edaAvailable = true,
            edaAtMs = 199_500L,
            edaSkinConductanceUs = 3.25,
            edaStatus = 0,
            edaSource = "samsung_health_sensor_eda",
            edaRawTimestamp = 199_000_000L,
            edaTimestampMode = "elapsed_realtime_us",
            edaSampleQuality = "accepted",
            status = "tracking"
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertEquals("tracking", json.getString("health_status"))
        assertEquals(33, json.getInt("app_target_sdk_int"))
        assertEquals(200_000L, json.getLong("health_capabilities_at_ms"))
        assertEquals(199_000L, json.getLong("android_sensor_capabilities_at_ms"))
        assertEquals(listOf("HeartRate"), json.getJSONArray("health_services_measure_data_types").toStringList())
        assertEquals(
            listOf("Daily Steps", "Daily Distance"),
            json.getJSONArray("health_services_passive_data_types").toStringList()
        )
        assertEquals(
            listOf("HEART_RATE_CONTINUOUS", "EDA_CONTINUOUS"),
            json.getJSONArray("samsung_health_sensor_tracker_types").toStringList()
        )
        assertEquals(
            listOf("HEART_RATE_CONTINUOUS"),
            json.getJSONArray("samsung_health_sensor_started_tracker_types").toStringList()
        )
        assertEquals(
            listOf("EDA_CONTINUOUS: permission missing"),
            json.getJSONArray("samsung_health_sensor_tracker_start_errors").toStringList()
        )
        assertEquals(
            listOf(HealthPermissionPolicy.PERMISSION_BODY_SENSORS),
            json.getJSONArray("samsung_health_sensor_core_permissions").toStringList()
        )
        assertEquals(
            listOf(HealthPermissionPolicy.PERMISSION_BODY_SENSORS),
            json.getJSONArray("samsung_health_sensor_advanced_permissions").toStringList()
        )
        assertEquals(
            emptyList<String>(),
            json.getJSONArray("samsung_health_sensor_missing_core_permissions").toStringList()
        )
        assertEquals(
            listOf(HealthPermissionPolicy.PERMISSION_BODY_SENSORS),
            json.getJSONArray("samsung_health_sensor_missing_advanced_permissions").toStringList()
        )
        assertTrue(json.getBoolean("samsung_health_sensor_sdk_available"))
        assertTrue(json.getBoolean("samsung_health_platform_connected"))
        assertEquals(1, json.getInt("samsung_health_connection_error_code"))
        assertEquals("health_platform_old_version", json.getString("samsung_health_connection_error_name"))
        assertTrue(json.getBoolean("samsung_health_connection_resolution_available"))
        assertTrue(json.getBoolean("samsung_heart_rate_ibi_supported"))
        assertTrue(json.getBoolean("samsung_heart_rate_tracker_started"))
        assertFalse(json.getBoolean("samsung_ppg_continuous_supported"))
        assertTrue(json.getBoolean("samsung_eda_continuous_supported"))
        assertFalse(json.getBoolean("samsung_eda_tracker_started"))
        assertFalse(json.getBoolean("samsung_mf_bia_on_demand_supported"))
        assertTrue(json.getBoolean("heart_rate_measure_supported"))
        assertFalse(json.getBoolean("heart_rate_passive_supported"))
        assertTrue(json.getBoolean("daily_steps_supported"))
        assertTrue(json.getBoolean("daily_calories_supported"))
        assertFalse(json.getBoolean("daily_distance_supported"))
        assertFalse(json.getBoolean("raw_heart_beat_sensor_available"))
        assertFalse(json.has("raw_heart_beat_sensor_name"))
        assertTrue(json.getBoolean("raw_heart_rate_sensor_available"))
        assertEquals("Pixel optical HR", json.getString("raw_heart_rate_sensor_name"))
        assertTrue(json.getBoolean("eda_available"))
        assertEquals(199_500L, json.getLong("eda_at_ms"))
        assertEquals(3.25, json.getDouble("eda_skin_conductance_us"), 0.001)
        assertEquals("samsung_health_sensor_eda", json.getString("eda_source"))
        assertEquals(199_000_000L, json.getLong("eda_raw_timestamp"))
        assertEquals("elapsed_realtime_us", json.getString("eda_timestamp_mode"))
        assertEquals("accepted", json.getString("eda_sample_quality"))

        val statusJson = JSONObject()
        HealthEvidenceEventFields.putInto(
            statusJson,
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                healthCapabilityTimestamps = StatusHealthCapabilityTimestamps(
                                    healthCapabilitiesAtMs = 200_000L,
                                    androidSensorCapabilitiesAtMs = 199_000L
                                ),
                extendedHealthFields = StatusExtendedHealthFields(
                                    samsungHealthSensorTrackerTypes = listOf("HEART_RATE_CONTINUOUS"),
                                    samsungHealthSensorSdkAvailable = true,
                                    samsungHealthPlatformConnected = false,
                                    samsungHealthConnectionErrorCode = 0,
                                    samsungHealthConnectionErrorName = "health_platform_package_not_installed",
                                    samsungHealthConnectionResolutionAvailable = true,
                                    samsungHeartRateIbiSupported = true,
                                    samsungHeartRateContinuousRuntime = SamsungHeartRateContinuousRuntime(
                                        atMs = 199_600L,
                                        rawTimestamp = 199_600_000L,
                                        timestampMode = "elapsed_realtime_us",
                                        captureReason = "diagnostic_ibi_packet",
                                        samplesSeen = 42L,
                                        ibiSamplesSeen = 17L,
                                        heartRateBpm = 74.0,
                                        heartRateStatus = 1,
                                        heartRateStatusLabel = "SAMSUNG_STATUS_SUCCESS",
                                        ibiMs = listOf(800, 812, 0),
                                        ibiStatus = listOf(0, 0, -2),
                                        ibiCount = 3,
                                        ibiStatusCount = 3,
                                        cleanIbiCount = 2,
                                        lowConfidenceIbiCount = 0,
                                        nonPositiveIbiCount = 1,
                                        ibiStatusMismatch = false
                                    ),
                                    edaAvailable = true,
                                    edaAtMs = 199_500L,
                                    edaSkinConductanceUs = 3.25,
                                    edaSource = "samsung_health_sensor_eda",
                                    edaRawTimestamp = 199_000_000L,
                                    edaTimestampMode = "elapsed_realtime_us",
                                    edaSampleQuality = "accepted"
                                ),
                healthCapabilityFields = StatusHealthCapabilityFields(
                    rawHeartBeatSensorAvailable = true,
                    rawHeartBeatSensorName = "Pixel raw beat",
                    rawHeartRateSensorAvailable = true,
                    rawHeartRateSensorName = "Pixel optical HR"
                )
            ),
            nowMs = 100_000L
        )

        assertEquals(200_000L, statusJson.getLong("health_capabilities_at_ms"))
        assertEquals(199_000L, statusJson.getLong("android_sensor_capabilities_at_ms"))
        assertEquals("Pixel raw beat", statusJson.getString("raw_heart_beat_sensor_name"))
        assertEquals("Pixel optical HR", statusJson.getString("raw_heart_rate_sensor_name"))
        assertEquals(listOf("HEART_RATE_CONTINUOUS"), statusJson.getJSONArray("samsung_health_sensor_tracker_types").toStringList())
        assertTrue(statusJson.getBoolean("samsung_health_sensor_sdk_available"))
        assertFalse(statusJson.getBoolean("samsung_health_platform_connected"))
        assertEquals(0, statusJson.getInt("samsung_health_connection_error_code"))
        assertEquals(
            "health_platform_package_not_installed",
            statusJson.getString("samsung_health_connection_error_name")
        )
        assertTrue(statusJson.getBoolean("samsung_health_connection_resolution_available"))
        assertTrue(statusJson.getBoolean("samsung_heart_rate_ibi_supported"))
        assertEquals(199_600L, statusJson.getLong("samsung_heart_rate_continuous_at_ms"))
        assertEquals(199_600_000L, statusJson.getLong("samsung_heart_rate_continuous_raw_timestamp"))
        assertEquals("elapsed_realtime_us", statusJson.getString("samsung_heart_rate_continuous_timestamp_mode"))
        assertEquals("diagnostic_ibi_packet", statusJson.getString("samsung_heart_rate_continuous_capture_reason"))
        assertEquals(42L, statusJson.getLong("samsung_heart_rate_continuous_samples_seen"))
        assertEquals(17L, statusJson.getLong("samsung_heart_rate_continuous_ibi_samples_seen"))
        assertEquals(74.0, statusJson.getDouble("samsung_heart_rate_continuous_heart_rate_bpm"), 0.001)
        assertEquals(1, statusJson.getInt("samsung_heart_rate_continuous_heart_rate_status"))
        assertEquals(
            "SAMSUNG_STATUS_SUCCESS",
            statusJson.getString("samsung_heart_rate_continuous_heart_rate_status_label")
        )
        val ibiMs = statusJson.getJSONArray("samsung_heart_rate_continuous_ibi_ms")
        assertEquals(800, ibiMs.getInt(0))
        assertEquals(812, ibiMs.getInt(1))
        assertEquals(0, ibiMs.getInt(2))
        val ibiStatus = statusJson.getJSONArray("samsung_heart_rate_continuous_ibi_status")
        assertEquals(0, ibiStatus.getInt(0))
        assertEquals(0, ibiStatus.getInt(1))
        assertEquals(-2, ibiStatus.getInt(2))
        assertEquals(3, statusJson.getInt("samsung_heart_rate_continuous_ibi_count"))
        assertEquals(3, statusJson.getInt("samsung_heart_rate_continuous_ibi_status_count"))
        assertEquals(2, statusJson.getInt("samsung_heart_rate_continuous_clean_ibi_count"))
        assertEquals(0, statusJson.getInt("samsung_heart_rate_continuous_low_confidence_ibi_count"))
        assertEquals(1, statusJson.getInt("samsung_heart_rate_continuous_non_positive_ibi_count"))
        assertFalse(statusJson.getBoolean("samsung_heart_rate_continuous_ibi_status_mismatch"))
        assertEquals(3.25, statusJson.getDouble("eda_skin_conductance_us"), 0.001)
        assertEquals(199_000_000L, statusJson.getLong("eda_raw_timestamp"))
        assertEquals("elapsed_realtime_us", statusJson.getString("eda_timestamp_mode"))
        assertEquals("accepted", statusJson.getString("eda_sample_quality"))
    }

    @Test
    fun sharedEvidenceWriterClearsStaleOptionalEvidenceFieldsBeforeWriting() {
        val staleFields = listOf(
            "heart_rate_availability_at_ms",
            "heart_rate_availability_source",
            "heart_rate_availability_reason",
            "heart_rate_baseline_bpm",
            "heart_rate_bpm",
            "heart_rate_source",
            "heart_rate_rejected_reason",
            "hrv_availability_at_ms",
            "hrv_availability_source",
            "hrv_availability_reason",
            "hrv_baseline_rmssd_ms",
            "hrv_rmssd_ms",
            "hrv_source",
            "hrv_rmssd_rejected_reason",
            "eda_raw_timestamp",
            "eda_timestamp_mode",
            "eda_sample_quality",
            "movement_at_ms",
            "movement_source",
            "steps_per_min",
            "steps_per_min_observed",
            "steps_per_min_observed_reason",
            "steps_delta",
            "steps_delta_observed",
            "steps_daily",
            "daily_metric_rejected_reason",
            "user_activity_rejected_state",
            "stress_score",
            "stress_invalid_score",
            "stress_invalid_at_ms",
            "stress_level",
            "stress_confidence",
            "stress_short_text",
            "stress_label",
            "stress_at_ms",
            "stress_model_version",
            "stress_heart_rate_score",
            "stress_hrv_score",
            "stress_signal_alignment",
            "stress_hr_only_fallback",
            "heart_rate_recent_rise_bpm",
            "heart_rate_recent_rise_reference_bpm",
            "hrv_recent_drop_pct",
            "hrv_recent_drop_reference_ms",
            "health_capabilities_at_ms",
            "android_sensor_capabilities_at_ms",
            "app_target_sdk_int",
            "samsung_health_connection_error_code",
            "samsung_health_connection_error_name",
            "samsung_health_connection_resolution_available",
            "samsung_heart_rate_continuous_at_ms",
            "samsung_heart_rate_continuous_ibi_ms",
            "activity_state",
            "exercise_type"
        )
        val json = JSONObject().apply {
            put("type", "dynamic_face")
            put("timestamp_ms", 123_000L)
            staleFields.forEachIndexed { index, key -> put(key, index + 1) }
        }

        HealthEvidenceEventFields.putInto(
            json,
            HealthMetricsLatest(status = "tracking"),
            nowMs = 500_000L
        )

        assertEquals("dynamic_face", json.getString("type"))
        assertEquals(123_000L, json.getLong("timestamp_ms"))
        staleFields.forEach { key ->
            assertFalse("$key should be cleared before writing current evidence", json.has(key))
        }
        assertEquals("tracking", json.getString("health_status"))
        assertFalse(json.getBoolean("heart_rate_fresh"))
        assertFalse(json.getBoolean("hrv_fresh"))
        assertFalse(json.getBoolean("movement_fresh"))
        assertFalse(json.getBoolean("movement_active"))
    }

    @Test
    fun statusCapabilityTypeNamesAreWrittenForDriveAudit() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            watchIdentity = StatusWatchIdentity(appTargetSdkInt = 33),
            healthCapabilityTimestamps = StatusHealthCapabilityTimestamps(
                            healthCapabilitiesAtMs = 200_000L
                        ),
            healthServicesMeasureDataTypes = listOf("HeartRate"),
            healthServicesPassiveDataTypes = listOf("Daily Steps", "Daily Calories", "Daily Distance"),
            extendedHealthFields = StatusExtendedHealthFields(
                samsungHealthSensorCorePermissions = listOf(HealthPermissionPolicy.PERMISSION_BODY_SENSORS),
                samsungHealthSensorAdvancedPermissions = listOf(HealthPermissionPolicy.PERMISSION_BODY_SENSORS),
                samsungHealthSensorMissingAdvancedPermissions = listOf(HealthPermissionPolicy.PERMISSION_BODY_SENSORS)
            ),
            healthCapabilityFields = StatusHealthCapabilityFields(
                heartRateMeasureSupported = true,
                heartRatePassiveSupported = true,
                dailyStepsSupported = true,
                dailyCaloriesSupported = true,
                dailyDistanceSupported = true,
                rawHeartBeatSensorAvailable = true,
                rawHeartBeatSensorName = "Pixel raw beat",
                rawHeartRateSensorAvailable = true,
                rawHeartRateSensorName = "Pixel optical HR"
            )
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, status, nowMs = 100_000L)

        assertEquals(200_000L, json.getLong("health_capabilities_at_ms"))
        assertEquals(33, json.getInt("app_target_sdk_int"))
        assertEquals(
            listOf(HealthPermissionPolicy.PERMISSION_BODY_SENSORS),
            json.getJSONArray("samsung_health_sensor_core_permissions").toStringList()
        )
        assertEquals(
            listOf(HealthPermissionPolicy.PERMISSION_BODY_SENSORS),
            json.getJSONArray("samsung_health_sensor_advanced_permissions").toStringList()
        )
        assertEquals(
            listOf(HealthPermissionPolicy.PERMISSION_BODY_SENSORS),
            json.getJSONArray("samsung_health_sensor_missing_advanced_permissions").toStringList()
        )
        assertEquals(listOf("HeartRate"), json.getJSONArray("health_services_measure_data_types").toStringList())
        assertEquals(
            listOf("Daily Steps", "Daily Calories", "Daily Distance"),
            json.getJSONArray("health_services_passive_data_types").toStringList()
        )
        assertTrue(json.getBoolean("heart_rate_measure_supported"))
        assertTrue(json.getBoolean("heart_rate_passive_supported"))
        assertTrue(json.getBoolean("daily_steps_supported"))
        assertTrue(json.getBoolean("daily_calories_supported"))
        assertTrue(json.getBoolean("daily_distance_supported"))
        assertTrue(json.getBoolean("raw_heart_beat_sensor_available"))
        assertEquals("Pixel raw beat", json.getString("raw_heart_beat_sensor_name"))
        assertTrue(json.getBoolean("raw_heart_rate_sensor_available"))
        assertEquals("Pixel optical HR", json.getString("raw_heart_rate_sensor_name"))
    }

    @Test
    fun rollingVitalFieldsRequireSampleCountsForDriveEvidence() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = true,
            heartRateBpm = 82.0,
            heartRateAtMs = 99_000L,
            heartRateSource = "health_services_measure",
            heartRateAvg1mBpm = 140.0,
            heartRateAvg5mBpm = 140.0,
            heartRateTrendBpmPerMin = 40.0,
            heartRateSamples1m = 0,
            heartRateSamples5m = 0,
            hrvAvailable = true,
            hrvSource = "sensor_type_heart_beat",
            hrvRmssdMs = 44.0,
            hrvAtMs = 98_000L,
            hrvQuality = 0.78,
            hrvAvg1mMs = 10.0,
            hrvAvg5mMs = 10.0,
            hrvTrendMsPerMin = -120.0,
            hrvSamples1m = 0,
            hrvSamples5m = 0
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertFalse(json.has("heart_rate_1m_avg_bpm"))
        assertFalse(json.has("heart_rate_5m_avg_bpm"))
        assertFalse(json.has("heart_rate_trend_bpm_per_min"))
        assertFalse(json.has("hrv_1m_avg_ms"))
        assertFalse(json.has("hrv_5m_avg_ms"))
        assertFalse(json.has("hrv_trend_ms_per_min"))
        assertEquals(
            listOf(
                "hr=82",
                "hr_source=health_services_measure",
                "rmssd=44",
                "hrv_source=sensor_type_heart_beat",
                "hrv_q=0.78"
            ),
            json.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun recentStressEvidenceWritesStructuredDriveFields() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = true,
            heartRateBpm = 104.0,
            heartRateAtMs = 99_000L,
            heartRateSource = "health_services_measure",
            heartRateAvg5mBpm = 78.0,
            heartRateSamples5m = 5,
            hrvAvailable = true,
            hrvSource = "sensor_type_heart_beat",
            hrvRmssdMs = 45.0,
            hrvAtMs = 99_000L,
            hrvQuality = 0.90,
            hrvAvg5mMs = 100.0,
            hrvSamples5m = 5
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertEquals(26.0, json.getDouble("heart_rate_recent_rise_bpm"), 0.001)
        assertEquals(78.0, json.getDouble("heart_rate_recent_rise_reference_bpm"), 0.001)
        assertEquals(55.0, json.getDouble("hrv_recent_drop_pct"), 0.001)
        assertEquals(100.0, json.getDouble("hrv_recent_drop_reference_ms"), 0.001)
        assertTrue(json.getJSONArray("stress_signal").toStringList().contains("hr_recent_rise=26bpm"))
        assertTrue(json.getJSONArray("stress_signal").toStringList().contains("rmssd_recent_drop=55pct"))
    }

    @Test
    fun currentVitalsWithoutValidTimestampsAreOmittedFromDriveAudit() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = true,
            heartRateBpm = 82.0,
            heartRateAtMs = 0L,
            hrvAvailable = true,
            hrvSource = "sensor_type_heart_beat",
            hrvRmssdMs = 44.0,
            hrvAtMs = -1L,
            hrvQuality = 0.90
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertFalse(json.getBoolean("heart_rate_fresh"))
        assertFalse(json.getBoolean("hrv_fresh"))
        assertFalse(json.has("heart_rate_bpm"))
        assertFalse(json.has("heart_rate_at_ms"))
        assertFalse(json.has("hrv_rmssd_ms"))
        assertFalse(json.has("hrv_at_ms"))
        assertEquals(emptyList<String>(), json.getJSONArray("stress_signal").toStringList())
    }

    @Test
    fun freshHeartRatePresentationFieldsAreWrittenForDriveAudit() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = true,
            heartRateMeasureAvailable = true,
            passiveHeartRateAvailable = false,
            heartRateBpm = 78.4,
            heartRateAtMs = 99_500L,
            heartRateSource = "health_services_measure",
            heartRateAccuracy = "SensorAccuracy(3)",
            heartRateSampleQuality = "accepted"
        )

        val json = JSONObject().apply {
            put("heart_rate_presentation_reason", "stale_sample")
        }
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertTrue(json.getBoolean("heart_rate_fresh"))
        assertTrue(json.getBoolean("heart_rate_measure_available"))
        assertFalse(json.getBoolean("passive_heart_rate_available"))
        assertEquals("HR 78", json.getString("heart_rate_presentation_label"))
        assertEquals("HR 78", json.getString("heart_rate_presentation_visible_text"))
        assertEquals("Measure HR", json.getString("heart_rate_presentation_title"))
        assertEquals("HR 78 Measure HR", json.getString("heart_rate_presentation_content_description"))
        assertEquals("accepted", json.getString("heart_rate_presentation_state"))
        assertFalse(json.has("heart_rate_presentation_reason"))
        assertEquals(2 * 60 * 1000L, json.getLong("heart_rate_presentation_valid_for_ms"))
        assertEquals(220_000L, json.getLong("heart_rate_presentation_valid_until_ms"))
        assertEquals(78.4, json.getDouble("heart_rate_presentation_fresh_bpm"), 0.001)
        assertEquals("SensorAccuracy(3)", json.getString("heart_rate_accuracy"))
        assertEquals("accepted", json.getString("heart_rate_sample_quality"))
        assertEquals(
            listOf("hr=78", "hr_source=health_services_measure", "hr_accuracy=sensoraccuracy_3"),
            json.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun compactStressSignalUsesSameRoundedHeartRateAsPresentation() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = true,
            heartRateMeasureAvailable = true,
            heartRateBpm = 109.6,
            heartRateAtMs = 99_500L,
            heartRateSource = "health_services_measure",
            heartRateAvg1mBpm = 106.6,
            heartRateAvg5mBpm = 101.6,
            heartRateSamples1m = 2,
            heartRateSamples5m = 3,
            heartRateSampleQuality = "accepted"
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertEquals("HR 110", json.getString("heart_rate_presentation_label"))
        assertTrue(json.getJSONArray("stress_signal").toStringList().contains("hr=110"))
        assertTrue(json.getJSONArray("stress_signal").toStringList().contains("hr_1m=107"))
        assertTrue(json.getJSONArray("stress_signal").toStringList().contains("hr_5m=102"))
    }

    @Test
    fun freshHeartRateFieldsSurviveWaitingAvailabilityDiagnostic() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = false,
            heartRateBpm = 101.2,
            heartRateAtMs = 99_500L,
            heartRateSource = "health_services_measure",
            heartRateAvailabilitySource = "sensor_type_heart_rate",
            heartRateAvailabilityReason = "waiting for heart-rate samples",
            heartRateSampleQuality = "accepted"
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertFalse(json.getBoolean("heart_rate_available"))
        assertTrue(json.getBoolean("heart_rate_fresh"))
        assertEquals(101.2, json.getDouble("heart_rate_bpm"), 0.001)
        assertEquals("HR 101", json.getString("heart_rate_presentation_label"))
        assertEquals("Measure HR", json.getString("heart_rate_presentation_title"))
        assertEquals("accepted", json.getString("heart_rate_presentation_state"))
        assertFalse(json.has("heart_rate_presentation_reason"))
        assertEquals(101.2, json.getDouble("heart_rate_presentation_fresh_bpm"), 0.001)
        assertEquals(
            listOf("hr=101", "hr_source=health_services_measure"),
            json.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun statusHeartRateSampleQualityIsWrittenForDriveAudit() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 104.0,
                heartRateAtMs = 99_500L,
                heartRateSampleQuality = "accepted_movement_context"
            )
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, status, nowMs = 100_000L)

        assertTrue(json.getBoolean("heart_rate_fresh"))
        assertEquals("accepted_movement_context", json.getString("heart_rate_sample_quality"))
    }

    @Test
    fun rejectedHeartRateSampleQualityDoesNotRideAcceptedDriveEvidence() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = true,
            heartRateBpm = 96.2,
            heartRateAtMs = 99_500L,
            heartRateSource = " health_services_measure ",
            heartRateAccuracy = " SensorAccuracy(3) ",
            heartRateSampleQuality = "rejected",
            heartRateRejectedBpm = 142.0,
            heartRateRejectedAtMs = 99_800L,
            heartRateRejectedSampleAtMs = 99_800L,
            heartRateRejectedSource = "health_services_passive",
            heartRateRejectedAccuracy = "SensorAccuracy(1)",
            heartRateRejectedReason = "abrupt_non_exercise_step"
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertFalse(json.getBoolean("heart_rate_fresh"))
        assertFalse(json.has("heart_rate_bpm"))
        assertFalse(json.has("heart_rate_source"))
        assertFalse(json.has("heart_rate_accuracy"))
        assertFalse(json.has("heart_rate_sample_quality"))
        assertEquals("HR --", json.getString("heart_rate_presentation_label"))
        assertEquals("HR artifact", json.getString("heart_rate_presentation_visible_text"))
        assertEquals("rejected", json.getString("heart_rate_presentation_state"))
        assertEquals("abrupt_non_exercise_step", json.getString("heart_rate_presentation_reason"))
        assertFalse(json.has("heart_rate_presentation_fresh_bpm"))
        assertTrue(json.getBoolean("heart_rate_rejected_fresh"))
        assertEquals(142.0, json.getDouble("heart_rate_rejected_bpm"), 0.001)
        assertEquals("abrupt_non_exercise_step", json.getString("heart_rate_rejected_reason"))
        assertEquals("health_services_passive", json.getString("heart_rate_rejected_source"))
        assertEquals(
            listOf(
                "hr_sample_rejected=rejected",
                "hr_rejected=abrupt_non_exercise_step",
                "hr_rejected_bpm=142",
                "hr_rejected_source=health_services_passive",
                "hr_rejected_accuracy=sensoraccuracy_1"
            ),
            json.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun freshHrvSourceFieldsAreWrittenForDriveAudit() {
        val latest = HealthMetricsLatest(
            hrvAvailable = true,
            hrvRmssdMs = 42.0,
            hrvAtMs = 99_500L,
            hrvSource = "sensor_type_heart_beat",
            hrvSampleQuality = "accepted",
            hrvQuality = 0.88
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertTrue(json.getBoolean("hrv_fresh"))
        assertEquals(42.0, json.getDouble("hrv_rmssd_ms"), 0.001)
        assertEquals(99_500L, json.getLong("hrv_at_ms"))
        assertEquals("sensor_type_heart_beat", json.getString("hrv_source"))
        assertEquals("accepted", json.getString("hrv_sample_quality"))
        assertEquals(
            listOf("rmssd=42", "hrv_source=sensor_type_heart_beat", "hrv_q=0.88"),
            json.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun rejectedHrvSampleQualityDoesNotRideAcceptedDriveEvidence() {
        val latest = HealthMetricsLatest(
            hrvAvailable = true,
            hrvRmssdMs = 42.0,
            hrvAtMs = 99_500L,
            hrvSource = " sensor_type_heart_beat ",
            hrvSampleQuality = "low_quality",
            hrvQuality = 0.88,
            hrvWindowMs = 24_000.0,
            hrvWindowStartMs = 75_500L,
            hrvWindowEndMs = 99_500L,
            hrvMeanHeartRateBpm = 74.0,
            hrvSdnnMs = 28.0,
            hrvPnn50Pct = 35.0,
            hrvSamples1m = 1,
            hrvSamples5m = 3,
            hrvCleanRrCount = 25,
            hrvRawRrCount = 42,
            hrvRmssdRejectedAtMs = 99_800L,
            hrvRmssdRejectedSource = "sensor_type_heart_beat",
            hrvRmssdRejectedReason = "low_quality"
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertFalse(json.getBoolean("hrv_fresh"))
        assertFalse(json.has("hrv_rmssd_ms"))
        assertFalse(json.has("hrv_source"))
        assertFalse(json.has("hrv_sample_quality"))
        assertFalse(json.has("hrv_quality"))
        assertFalse(json.has("hrv_window_ms"))
        assertFalse(json.has("hrv_clean_rr_count"))
        assertFalse(json.has("hrv_raw_rr_count"))
        assertEquals("HRV low quality q88%", json.getString("hrv_presentation_line"))
        assertEquals("rejected", json.getString("hrv_presentation_state"))
        assertEquals("low_quality", json.getString("hrv_presentation_reason"))
        assertFalse(json.has("hrv_presentation_fresh_rmssd_ms"))
        assertTrue(json.getBoolean("hrv_rejected_fresh"))
        assertEquals("low_quality", json.getString("hrv_rmssd_rejected_reason"))
        assertEquals(
            listOf(
                "hrv_sample_rejected=low_quality",
                "hrv_rejected=low_quality",
                "hrv_rejected_source=sensor_type_heart_beat"
            ),
            json.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun rejectedHrvSourceFieldsAreWrittenForDriveAudit() {
        val latest = HealthMetricsLatest(
            hrvAvailable = true,
            hrvSource = "sensor_type_heart_beat",
            hrvRmssdRejectedAtMs = 99_500L,
            hrvRmssdRejectedSource = "sensor_type_heart_beat",
            hrvRmssdRejectedReason = "low_quality",
            hrvRmssdRejectedQuality = 0.42,
            hrvRmssdRejectedReferenceHeartRateBpm = 118.0,
            hrvRmssdRejectedReferenceHeartRateAtMs = 99_000L,
            hrvRmssdRejectedReferenceHeartRateSource = "health_services_measure",
            hrvRmssdRejectedCleanRrCount = 25,
            hrvRmssdRejectedRawRrCount = 42
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertFalse(json.getBoolean("hrv_fresh"))
        assertTrue(json.getBoolean("hrv_rejected_fresh"))
        assertEquals(99_500L, json.getLong("hrv_rmssd_rejected_at_ms"))
        assertEquals("sensor_type_heart_beat", json.getString("hrv_rmssd_rejected_source"))
        assertEquals("low_quality", json.getString("hrv_rmssd_rejected_reason"))
        assertEquals(118.0, json.getDouble("hrv_rmssd_rejected_reference_heart_rate_bpm"), 0.001)
        assertEquals(99_000L, json.getLong("hrv_rmssd_rejected_reference_heart_rate_at_ms"))
        assertEquals(
            "health_services_measure",
            json.getString("hrv_rmssd_rejected_reference_heart_rate_source")
        )
        assertEquals(
            listOf(
                "hrv_rejected=low_quality",
                "hrv_rejected_source=sensor_type_heart_beat",
                "hrv_rejected_ref_hr=118",
                "hrv_rejected_ref_source=health_services_measure",
                "hrv_rejected_q=0.42",
                "hrv_rejected_rr=25/42"
            ),
            json.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun statusHrvSourceFieldsAreWrittenForDriveAudit() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            hrvFields = StatusHrvFields(
                hrvAvailable = true,
                hrvRmssdMs = 42.0,
                hrvAtMs = 99_500L,
                hrvSource = "sensor_type_heart_beat",
                hrvSampleQuality = "accepted",
                hrvQuality = 0.88,
                hrvRmssdRejectedAtMs = 99_000L,
                hrvRmssdRejectedSource = "sensor_type_heart_beat",
                hrvRmssdRejectedReason = "low_quality"
            )
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, status, nowMs = 100_000L)

        assertEquals("sensor_type_heart_beat", json.getString("hrv_source"))
        assertEquals("sensor_type_heart_beat", json.getString("hrv_rmssd_rejected_source"))
    }

    @Test
    fun heartRateAvailabilityDiagnosticsAreWrittenForDriveStressAudit() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = false,
            heartRateAvailabilityAtMs = 99_000L,
            heartRateAvailabilitySource = "permission",
            heartRateAvailabilityReason = "READ_HEART_RATE missing"
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertFalse(json.getBoolean("heart_rate_available"))
        assertFalse(json.getBoolean("heart_rate_fresh"))
        assertEquals(99_000L, json.getLong("heart_rate_availability_at_ms"))
        assertEquals("permission", json.getString("heart_rate_availability_source"))
        assertEquals("READ_HEART_RATE missing", json.getString("heart_rate_availability_reason"))
        assertEquals(
            listOf(
                "hr_unavailable_reason=read_heart_rate_missing",
                "hr_availability_source=permission"
            ),
            json.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun hrvAvailabilityDiagnosticsAreWrittenForDriveAudit() {
        val latest = HealthMetricsLatest(
            hrvAvailable = false,
            hrvAvailabilityAtMs = 98_000L,
            hrvAvailabilitySource = "sensor_type_heart_beat",
            hrvAvailabilityReason = "waiting for beat events"
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertFalse(json.getBoolean("hrv_available"))
        assertFalse(json.getBoolean("hrv_fresh"))
        assertEquals(98_000L, json.getLong("hrv_availability_at_ms"))
        assertEquals("sensor_type_heart_beat", json.getString("hrv_availability_source"))
        assertEquals("waiting for beat events", json.getString("hrv_availability_reason"))
        assertEquals("HRV waiting beats", json.getString("hrv_presentation_line"))
        assertEquals("waiting", json.getString("hrv_presentation_state"))
        assertEquals("waiting_for_beat_events", json.getString("hrv_presentation_reason"))
        assertFalse(json.has("hrv_presentation_fresh_rmssd_ms"))
        assertEquals(
            listOf(
                "hrv_unavailable_reason=waiting_for_beat_events",
                "hrv_availability_source=sensor_type_heart_beat"
            ),
            json.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun passiveHeartRateAvailabilityDiagnosticsAreWrittenForDriveStressAudit() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = false,
            passiveHeartRateAvailable = false,
            heartRateAvailabilityAtMs = 99_000L,
            heartRateAvailabilitySource = "health_services_measure",
            heartRateAvailabilityReason = "sample accepted",
            passiveHeartRateAvailabilityAtMs = 99_500L,
            passiveHeartRateAvailabilitySource = "health_services_passive",
            passiveHeartRateAvailabilityReason = "UNAVAILABLE_DEVICE_OFF_BODY"
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertFalse(json.getBoolean("heart_rate_available"))
        assertFalse(json.getBoolean("passive_heart_rate_available"))
        assertEquals(99_500L, json.getLong("passive_heart_rate_availability_at_ms"))
        assertEquals("health_services_passive", json.getString("passive_heart_rate_availability_source"))
        assertEquals("UNAVAILABLE_DEVICE_OFF_BODY", json.getString("passive_heart_rate_availability_reason"))
        assertEquals(
            listOf(
                "hr_unavailable_reason=unavailable_device_off_body",
                "hr_availability_source=health_services_passive"
            ),
            json.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun staleHrvAvailabilityDiagnosticsStayAuditOnly() {
        val latest = HealthMetricsLatest(
            hrvAvailable = false,
            hrvAvailabilityAtMs = 98_000L,
            hrvAvailabilitySource = "sensor_type_heart_beat",
            hrvAvailabilityReason = "waiting for beat events"
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(
            json,
            latest,
            nowMs = 98_000L + HealthSignalFreshness.HRV_AVAILABILITY_MS + 1L
        )

        assertEquals(98_000L, json.getLong("hrv_availability_at_ms"))
        assertEquals("sensor_type_heart_beat", json.getString("hrv_availability_source"))
        assertEquals("waiting for beat events", json.getString("hrv_availability_reason"))
        assertEquals(emptyList<String>(), json.getJSONArray("stress_signal").toStringList())
    }

    @Test
    fun sparsePixelWatchHrvAvailabilityDiagnosticsStayCurrentBeyondRmssdWindow() {
        val latest = HealthMetricsLatest(
            hrvAvailable = false,
            hrvAvailabilityAtMs = 98_000L,
            hrvAvailabilitySource = "sensor_type_heart_beat",
            hrvAvailabilityReason = "sensor unavailable"
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(
            json,
            latest,
            nowMs = 98_000L + HealthSignalFreshness.HRV_MS + 1L
        )

        assertEquals("HRV no raw beats", json.getString("hrv_presentation_line"))
        assertEquals("unavailable", json.getString("hrv_presentation_state"))
        assertEquals("sensor_unavailable", json.getString("hrv_presentation_reason"))
        assertEquals(
            listOf(
                "hrv_unavailable_reason=sensor_unavailable",
                "hrv_availability_source=sensor_type_heart_beat"
            ),
            json.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun acceptedHrvAvailabilityMarkerStaysAuditOnlyWhenRmssdIsMissing() {
        val latest = HealthMetricsLatest(
            hrvAvailable = true,
            hrvSource = "sensor_type_heart_beat",
            hrvAvailabilityAtMs = 98_000L,
            hrvAvailabilitySource = "sensor_type_heart_beat",
            hrvAvailabilityReason = "sample accepted"
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertEquals(98_000L, json.getLong("hrv_availability_at_ms"))
        assertEquals("sensor_type_heart_beat", json.getString("hrv_availability_source"))
        assertEquals("sample accepted", json.getString("hrv_availability_reason"))
        assertEquals(emptyList<String>(), json.getJSONArray("stress_signal").toStringList())
    }

    @Test
    fun freshHrvPresentationFieldsAreWrittenForDriveAudit() {
        val latest = HealthMetricsLatest(
            hrvAvailable = true,
            hrvSource = "sensor_type_heart_beat",
            hrvRmssdMs = 44.4,
            hrvAtMs = 99_500L,
            hrvQuality = 0.80,
            hrvBaselineRmssdMs = 40.0
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertTrue(json.getBoolean("hrv_fresh"))
        assertEquals("HRV 44 +11% q80%", json.getString("hrv_presentation_line"))
        assertEquals("accepted", json.getString("hrv_presentation_state"))
        assertFalse(json.has("hrv_presentation_reason"))
        assertEquals(44.4, json.getDouble("hrv_presentation_fresh_rmssd_ms"), 0.001)
    }

    @Test
    fun passiveAvailabilityDiagnosticsAreWrittenForDriveAudit() {
        val latest = HealthMetricsLatest(
            passiveHeartRateAvailable = false,
            passiveHeartRateAvailabilityAtMs = 97_000L,
            passiveHeartRateAvailabilitySource = "health_services_passive",
            passiveHeartRateAvailabilityReason = "background permission missing",
            dailyMetricsAvailable = false,
            dailyMetricsAvailabilityAtMs = 96_000L,
            dailyMetricsAvailabilitySource = "health_services_passive",
            dailyMetricsAvailabilityReason = "ACTIVITY_RECOGNITION missing",
            passiveActivityAvailable = false,
            passiveActivityAvailabilityAtMs = 95_000L,
            passiveActivityAvailabilitySource = "health_services_passive",
            passiveActivityAvailabilityReason = "registration failed"
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertFalse(json.getBoolean("passive_heart_rate_available"))
        assertEquals(97_000L, json.getLong("passive_heart_rate_availability_at_ms"))
        assertEquals("health_services_passive", json.getString("passive_heart_rate_availability_source"))
        assertEquals("background permission missing", json.getString("passive_heart_rate_availability_reason"))
        assertFalse(json.getBoolean("daily_metrics_available"))
        assertEquals(96_000L, json.getLong("daily_metrics_availability_at_ms"))
        assertEquals("health_services_passive", json.getString("daily_metrics_availability_source"))
        assertEquals("ACTIVITY_RECOGNITION missing", json.getString("daily_metrics_availability_reason"))
        assertFalse(json.getBoolean("passive_activity_available"))
        assertEquals(95_000L, json.getLong("passive_activity_availability_at_ms"))
        assertEquals("health_services_passive", json.getString("passive_activity_availability_source"))
        assertEquals("registration failed", json.getString("passive_activity_availability_reason"))
    }

    @Test
    fun malformedParsedAvailabilityTimestampsStayAuditOnlyForDrive() {
        val latest = HealthMetricsLatest.fromJson(
            JSONObject().apply {
                put("heart_rate_available", false)
                put("heart_rate_availability_at_ms", 99_000.5)
                put("heart_rate_availability_source", "permission")
                put("heart_rate_availability_reason", "READ_HEART_RATE missing")
                put("passive_heart_rate_available", false)
                put("passive_heart_rate_availability_at_ms", -1L)
                put("passive_heart_rate_availability_source", "health_services_passive")
                put("passive_heart_rate_availability_reason", "UNAVAILABLE_DEVICE_OFF_BODY")
                put("hrv_available", false)
                put("hrv_availability_at_ms", 98_000.5)
                put("hrv_availability_source", "sensor_type_heart_beat")
                put("hrv_availability_reason", "waiting for beat events")
                put("daily_metrics_available", false)
                put("daily_metrics_availability_at_ms", 97_000.5)
                put("daily_metrics_availability_source", "health_services_passive")
                put("daily_metrics_availability_reason", "ACTIVITY_RECOGNITION missing")
                put("passive_activity_available", false)
                put("passive_activity_availability_at_ms", -1L)
                put("passive_activity_availability_source", "health_services_passive")
                put("passive_activity_availability_reason", "registration failed")
            }
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertFalse(json.has("heart_rate_availability_at_ms"))
        assertEquals("permission", json.getString("heart_rate_availability_source"))
        assertFalse(json.has("passive_heart_rate_availability_at_ms"))
        assertEquals("health_services_passive", json.getString("passive_heart_rate_availability_source"))
        assertFalse(json.has("hrv_availability_at_ms"))
        assertEquals("sensor_type_heart_beat", json.getString("hrv_availability_source"))
        assertFalse(json.has("daily_metrics_availability_at_ms"))
        assertEquals("health_services_passive", json.getString("daily_metrics_availability_source"))
        assertFalse(json.has("passive_activity_availability_at_ms"))
        assertEquals("health_services_passive", json.getString("passive_activity_availability_source"))
        assertEquals(emptyList<String>(), json.getJSONArray("stress_signal").toStringList())
    }

    @Test
    fun rawHeartbeatFallbackHeartRatePresentationIsWrittenForDriveAudit() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = true,
            heartRateMeasureAvailable = false,
            passiveHeartRateAvailable = false,
            heartRateBpm = 87.9,
            heartRateAtMs = 99_500L,
            heartRateSource = "sensor_type_heart_beat"
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertTrue(json.getBoolean("heart_rate_fresh"))
        assertFalse(json.getBoolean("heart_rate_measure_available"))
        assertFalse(json.getBoolean("passive_heart_rate_available"))
        assertEquals("sensor_type_heart_beat", json.getString("heart_rate_source"))
        assertEquals("HR 88", json.getString("heart_rate_presentation_label"))
        assertEquals("Beat HR", json.getString("heart_rate_presentation_title"))
        assertEquals("HR 88 Beat HR", json.getString("heart_rate_presentation_content_description"))
        assertEquals("accepted", json.getString("heart_rate_presentation_state"))
        assertFalse(json.has("heart_rate_presentation_reason"))
        assertEquals(87.9, json.getDouble("heart_rate_presentation_fresh_bpm"), 0.001)
    }

    @Test
    fun rawHeartRateSensorFallbackHeartRatePresentationIsWrittenForDriveAudit() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = true,
            heartRateMeasureAvailable = false,
            passiveHeartRateAvailable = false,
            heartRateBpm = 87.9,
            heartRateAtMs = 99_500L,
            heartRateSource = "sensor_type_heart_rate"
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertTrue(json.getBoolean("heart_rate_fresh"))
        assertFalse(json.getBoolean("heart_rate_measure_available"))
        assertFalse(json.getBoolean("passive_heart_rate_available"))
        assertEquals("sensor_type_heart_rate", json.getString("heart_rate_source"))
        assertEquals("HR 88", json.getString("heart_rate_presentation_label"))
        assertEquals("Sensor HR", json.getString("heart_rate_presentation_title"))
        assertEquals("HR 88 Sensor HR", json.getString("heart_rate_presentation_content_description"))
        assertEquals("accepted", json.getString("heart_rate_presentation_state"))
        assertFalse(json.has("heart_rate_presentation_reason"))
        assertEquals(87.9, json.getDouble("heart_rate_presentation_fresh_bpm"), 0.001)
    }

    @Test
    fun staleHeartRatePresentationFieldsExplainWhyTopLeftHrIsBlank() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = true,
            heartRateBpm = 104.0,
            heartRateAtMs = 100_000L,
            heartRateSource = "health_services_measure"
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 400_000L)

        assertFalse(json.getBoolean("heart_rate_fresh"))
        assertEquals(300_000L, json.getLong("heart_rate_age_ms"))
        assertEquals(HealthSignalFreshness.HEART_RATE_MS, json.getLong("heart_rate_stale_after_ms"))
        assertTrue(json.getBoolean("heart_rate_stale"))
        assertEquals("HR --", json.getString("heart_rate_presentation_label"))
        assertEquals("HR stale", json.getString("heart_rate_presentation_title"))
        assertEquals("stale", json.getString("heart_rate_presentation_state"))
        assertEquals("stale_sample", json.getString("heart_rate_presentation_reason"))
        assertFalse(json.has("heart_rate_presentation_fresh_bpm"))
        assertFalse(json.has("heart_rate_bpm"))
        assertFalse(json.has("heart_rate_sample_quality"))
    }

    @Test
    fun heartRatePresentationWriterClearsStaleFreshBpm() {
        val json = JSONObject().apply {
            put("heart_rate_presentation_fresh_bpm", 84.0)
            put("heart_rate_presentation_reason", "low_accuracy")
        }

        HealthEvidenceEventFields.putInto(
            json,
            HealthMetricsLatest(
                heartRateAvailable = true,
                heartRateBpm = 104.0,
                heartRateAtMs = 100_000L,
                heartRateSource = "health_services_measure"
            ),
            nowMs = 400_000L
        )

        assertEquals("HR --", json.getString("heart_rate_presentation_label"))
        assertEquals("HR stale", json.getString("heart_rate_presentation_title"))
        assertEquals("stale", json.getString("heart_rate_presentation_state"))
        assertEquals("stale_sample", json.getString("heart_rate_presentation_reason"))
        assertFalse(json.has("heart_rate_presentation_fresh_bpm"))
    }

    @Test
    fun sourceLessUnavailableHeartRateDoesNotEmitSampleAgeMarkers() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = false,
            heartRateBpm = 104.0,
            heartRateAtMs = 100_000L
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 101_000L)

        assertFalse(json.getBoolean("heart_rate_fresh"))
        assertFalse(json.has("heart_rate_age_ms"))
        assertFalse(json.has("heart_rate_stale_after_ms"))
        assertFalse(json.has("heart_rate_stale"))
        assertFalse(json.has("heart_rate_bpm"))
        assertEquals("HR --", json.getString("heart_rate_presentation_label"))
        assertEquals("unavailable", json.getString("heart_rate_presentation_state"))
        assertEquals("no_hr_path", json.getString("heart_rate_presentation_reason"))
    }

    @Test
    fun sourceLessFutureAvailableHeartRateCarriesSourceAndTimestampFaultsInStressSignal() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = true,
            heartRateBpm = 104.0,
            heartRateAtMs = 106_000L
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertFalse(json.getBoolean("heart_rate_fresh"))
        assertFalse(json.has("heart_rate_age_ms"))
        assertFalse(json.has("heart_rate_stale_after_ms"))
        assertFalse(json.has("heart_rate_stale"))
        assertFalse(json.has("heart_rate_bpm"))
        assertEquals("HR --", json.getString("heart_rate_presentation_label"))
        assertEquals("HR timestamp", json.getString("heart_rate_presentation_title"))
        assertEquals("timestamp", json.getString("heart_rate_presentation_state"))
        assertEquals("future_timestamp", json.getString("heart_rate_presentation_reason"))
        assertEquals(
            listOf("hr_source_missing", "hr_timestamp=future"),
            json.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun sourceProvenanceHeartRateCanEmitSampleAgeWhenAvailabilityIsWaiting() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = false,
            heartRateBpm = 104.0,
            heartRateAtMs = 100_000L,
            heartRateSource = "sensor_type_heart_rate",
            heartRateAvailabilitySource = "sensor_type_heart_rate",
            heartRateAvailabilityReason = "waiting for heart-rate samples",
            heartRateAvailabilityAtMs = 99_000L
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 101_000L)

        assertTrue(json.getBoolean("heart_rate_fresh"))
        assertEquals(1_000L, json.getLong("heart_rate_age_ms"))
        assertEquals(HealthSignalFreshness.HEART_RATE_MS, json.getLong("heart_rate_stale_after_ms"))
        assertFalse(json.getBoolean("heart_rate_stale"))
        assertEquals(104.0, json.getDouble("heart_rate_bpm"), 0.001)
        assertEquals("sensor_type_heart_rate", json.getString("heart_rate_source"))
    }

    @Test
    fun hrvSampleFreshnessFieldsDistinguishLowQualityFromStale() {
        val latest = HealthMetricsLatest(
            hrvAvailable = true,
            hrvSource = "sensor_type_heart_beat",
            hrvRmssdMs = 32.0,
            hrvAtMs = 99_000L,
            hrvQuality = 0.30
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertTrue(json.getBoolean("hrv_fresh"))
        assertEquals(1_000L, json.getLong("hrv_age_ms"))
        assertEquals(HealthSignalFreshness.HRV_MS, json.getLong("hrv_stale_after_ms"))
        assertFalse(json.getBoolean("hrv_stale"))
        assertEquals("HRV low quality q30%", json.getString("hrv_presentation_line"))
        assertEquals("rejected", json.getString("hrv_presentation_state"))
        assertEquals("low_quality", json.getString("hrv_presentation_reason"))
        assertFalse(json.has("hrv_presentation_fresh_rmssd_ms"))
        assertEquals(32.0, json.getDouble("hrv_rmssd_ms"), 0.001)
        assertEquals(
            listOf("rmssd=32", "hrv_source=sensor_type_heart_beat", "hrv_q=0.30"),
            json.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun hrvPresentationNamesInvalidCurrentQuality() {
        val latest = HealthMetricsLatest(
            hrvAvailable = true,
            hrvSource = "sensor_type_heart_beat",
            hrvRmssdMs = 32.0,
            hrvAtMs = 99_000L,
            hrvQuality = 1.01
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertFalse(json.getBoolean("hrv_fresh"))
        assertEquals(1_000L, json.getLong("hrv_age_ms"))
        assertEquals("HRV q invalid", json.getString("hrv_presentation_line"))
        assertEquals("rejected", json.getString("hrv_presentation_state"))
        assertEquals("invalid_quality", json.getString("hrv_presentation_reason"))
        assertFalse(json.has("hrv_presentation_fresh_rmssd_ms"))
        assertFalse(json.has("hrv_rmssd_ms"))
        assertEquals(listOf("hrv_q_rejected=invalid"), json.getJSONArray("stress_signal").toStringList())
    }

    @Test
    fun hrvPresentationNamesInvalidRejectedQuality() {
        val latest = HealthMetricsLatest(
            hrvAvailable = true,
            hrvSource = "sensor_type_heart_beat",
            hrvRmssdRejectedReason = "invalid_quality",
            hrvRmssdRejectedAtMs = 99_000L
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertTrue(json.getBoolean("hrv_rejected_fresh"))
        assertEquals("HRV q invalid", json.getString("hrv_presentation_line"))
        assertEquals("rejected", json.getString("hrv_presentation_state"))
        assertEquals("invalid_quality", json.getString("hrv_presentation_reason"))
        assertEquals(
            listOf("hrv_rejected=invalid_quality"),
            json.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun hrvPresentationLineNamesMismatchReferenceHeartRate() {
        val latest = HealthMetricsLatest(
            hrvAvailable = true,
            hrvSource = "sensor_type_heart_beat",
            hrvRmssdRejectedReason = "hrv_heart_rate_mismatch",
            hrvRmssdRejectedAtMs = 99_000L,
            hrvRmssdRejectedReferenceHeartRateBpm = 118.0,
            hrvRmssdRejectedReferenceHeartRateAtMs = 99_000L,
            hrvRmssdRejectedReferenceHeartRateSource = "sensor_type_heart_rate"
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertTrue(json.getBoolean("hrv_rejected_fresh"))
        assertEquals("HRV vs Sensor HR 118", json.getString("hrv_presentation_line"))
        assertEquals("rejected", json.getString("hrv_presentation_state"))
        assertEquals("hrv_heart_rate_mismatch", json.getString("hrv_presentation_reason"))
        assertFalse(json.has("hrv_presentation_fresh_rmssd_ms"))
    }

    @Test
    fun staleHrvSampleFreshnessFieldsExplainMissingRmssdEvidence() {
        val latest = HealthMetricsLatest(
            hrvAvailable = true,
            hrvSource = "sensor_type_heart_beat",
            hrvRmssdMs = 44.0,
            hrvAtMs = 100_000L,
            hrvQuality = 0.80
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 500_000L)

        assertFalse(json.getBoolean("hrv_fresh"))
        assertEquals(400_000L, json.getLong("hrv_age_ms"))
        assertEquals(HealthSignalFreshness.HRV_MS, json.getLong("hrv_stale_after_ms"))
        assertTrue(json.getBoolean("hrv_stale"))
        assertEquals("HRV stale", json.getString("hrv_presentation_line"))
        assertEquals("stale", json.getString("hrv_presentation_state"))
        assertEquals("stale_sample", json.getString("hrv_presentation_reason"))
        assertFalse(json.has("hrv_presentation_fresh_rmssd_ms"))
        assertFalse(json.has("hrv_rmssd_ms"))
        assertEquals(emptyList<String>(), json.getJSONArray("stress_signal").toStringList())
    }

    @Test
    fun futureHrvSampleUsesTimestampPresentationDiagnostic() {
        val latest = HealthMetricsLatest(
            hrvAvailable = true,
            hrvSource = "sensor_type_heart_beat",
            hrvRmssdMs = 44.0,
            hrvAtMs = 106_000L,
            hrvQuality = 0.80
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertFalse(json.getBoolean("hrv_fresh"))
        assertFalse(json.has("hrv_age_ms"))
        assertFalse(json.has("hrv_stale_after_ms"))
        assertFalse(json.has("hrv_stale"))
        assertEquals("HRV timestamp", json.getString("hrv_presentation_line"))
        assertEquals("timestamp", json.getString("hrv_presentation_state"))
        assertEquals("future_timestamp", json.getString("hrv_presentation_reason"))
        assertFalse(json.has("hrv_presentation_fresh_rmssd_ms"))
        assertFalse(json.has("hrv_rmssd_ms"))
        assertEquals(listOf("hrv_timestamp=future"), json.getJSONArray("stress_signal").toStringList())
    }

    @Test
    fun unavailableHrvDoesNotEmitSampleAgeMarkersEvenIfBridgeHasOldRmssd() {
        val latest = HealthMetricsLatest(
            hrvAvailable = false,
            hrvRmssdMs = 44.0,
            hrvAtMs = 100_000L,
            hrvQuality = 0.80
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 101_000L)

        assertFalse(json.getBoolean("hrv_fresh"))
        assertFalse(json.has("hrv_age_ms"))
        assertFalse(json.has("hrv_stale_after_ms"))
        assertFalse(json.has("hrv_stale"))
        assertFalse(json.has("hrv_rmssd_ms"))
        assertEquals("HRV unavailable", json.getString("hrv_presentation_line"))
        assertEquals("unavailable", json.getString("hrv_presentation_state"))
        assertEquals("no_hrv_path", json.getString("hrv_presentation_reason"))
    }

    @Test
    fun hrvPresentationUsesRawBeatCapabilityWhenAvailabilityReasonIsMissing() {
        val latest = HealthMetricsLatest(
            hrvAvailable = false,
            rawHeartBeatSensorAvailable = true
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 101_000L)

        assertEquals("HRV waiting beats", json.getString("hrv_presentation_line"))
        assertEquals("waiting", json.getString("hrv_presentation_state"))
        assertEquals("waiting_for_beat_events", json.getString("hrv_presentation_reason"))
        assertFalse(json.has("hrv_presentation_fresh_rmssd_ms"))
    }

    @Test
    fun staleHrvAvailabilityReasonDoesNotOverrideRawBeatCapabilityPresentation() {
        val latest = HealthMetricsLatest(
            hrvAvailable = false,
            hrvAvailabilityAtMs = 1_000L,
            hrvAvailabilitySource = "sensor_type_heart_beat",
            hrvAvailabilityReason = "registration failed",
            rawHeartBeatSensorAvailable = true
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 500_000L)

        assertEquals("HRV waiting beats", json.getString("hrv_presentation_line"))
        assertEquals("waiting", json.getString("hrv_presentation_state"))
        assertEquals("waiting_for_beat_events", json.getString("hrv_presentation_reason"))
        assertFalse(json.has("hrv_presentation_fresh_rmssd_ms"))
        assertFalse(json.getJSONArray("stress_signal").toStringList().any { it.contains("registration_failed") })
    }

    @Test
    fun missingRawBeatCapabilityWritesExplicitUnavailableHrvPresentationAndStressSignal() {
        val latest = HealthMetricsLatest(
            hrvAvailable = false,
            rawHeartBeatSensorAvailable = false,
            androidSensorCapabilitiesAtMs = 99_000L
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertFalse(json.getBoolean("hrv_available"))
        assertEquals("HRV no raw beats", json.getString("hrv_presentation_line"))
        assertEquals("unavailable", json.getString("hrv_presentation_state"))
        assertEquals("sensor_unavailable", json.getString("hrv_presentation_reason"))
        assertEquals(
            listOf(
                "hrv_unavailable_reason=sensor_unavailable",
                "hrv_availability_source=android_sensor_manager"
            ),
            json.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun hrvPresentationWriterClearsStaleFreshRmssd() {
        val json = JSONObject().apply {
            put("hrv_presentation_fresh_rmssd_ms", 44.4)
            put("hrv_presentation_reason", "low_quality")
        }

        HealthEvidenceEventFields.putInto(
            json,
            HealthMetricsLatest(
                hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
                hrvRmssdMs = 44.0,
                hrvAtMs = 100_000L,
                hrvQuality = 0.80
            ),
            nowMs = 500_000L
        )

        assertEquals("HRV stale", json.getString("hrv_presentation_line"))
        assertEquals("stale", json.getString("hrv_presentation_state"))
        assertEquals("stale_sample", json.getString("hrv_presentation_reason"))
        assertFalse(json.has("hrv_presentation_fresh_rmssd_ms"))
    }

    @Test
    fun acceptedHrvPresentationClearsStaleReason() {
        val json = JSONObject().apply {
            put("hrv_presentation_reason", "low_quality")
        }

        HealthEvidenceEventFields.putInto(
            json,
            HealthMetricsLatest(
                hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
                hrvRmssdMs = 44.0,
                hrvAtMs = 100_000L,
                hrvQuality = 0.80
            ),
            nowMs = 101_000L
        )

        assertEquals("HRV 44 q80%", json.getString("hrv_presentation_line"))
        assertEquals("accepted", json.getString("hrv_presentation_state"))
        assertFalse(json.has("hrv_presentation_reason"))
        assertEquals(44.0, json.getDouble("hrv_presentation_fresh_rmssd_ms"), 0.001)
    }

    @Test
    fun baselineAuditFieldsAreWrittenWithoutFreshCurrentVitals() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = true,
            heartRateBpm = 104.0,
            heartRateAtMs = 100_000L,
            heartRateBaselineBpm = 72.0,
            heartRateBaselineSamples = 9,
            heartRateBaselineUpdated = false,
            heartRateBaselineStatus = "above_current_baseline",
            hrvAvailable = true,
            hrvSource = "sensor_type_heart_beat",
            hrvRmssdMs = 44.0,
            hrvAtMs = 100_000L,
            hrvQuality = 0.80,
            hrvBaselineRmssdMs = 54.0,
            hrvBaselineSamples = 10,
            hrvBaselineUpdated = false,
            hrvBaselineStatus = "below_current_baseline"
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 500_001L)

        assertFalse(json.getBoolean("heart_rate_fresh"))
        assertFalse(json.has("heart_rate_bpm"))
        assertEquals(72.0, json.getDouble("heart_rate_baseline_bpm"), 0.001)
        assertEquals(9, json.getInt("heart_rate_baseline_samples"))
        assertFalse(json.getBoolean("heart_rate_baseline_updated"))
        assertEquals("above_current_baseline", json.getString("heart_rate_baseline_status"))

        assertFalse(json.getBoolean("hrv_fresh"))
        assertFalse(json.has("hrv_rmssd_ms"))
        assertEquals(54.0, json.getDouble("hrv_baseline_rmssd_ms"), 0.001)
        assertEquals(10, json.getInt("hrv_baseline_samples"))
        assertFalse(json.getBoolean("hrv_baseline_updated"))
        assertEquals("below_current_baseline", json.getString("hrv_baseline_status"))
    }

    @Test
    fun baselineAuditStatusTokensAreSanitizedBeforeExport() {
        val latest = HealthMetricsLatest(
            heartRateBaselineStatus = "bad <script>",
            hrvBaselineStatus = "also bad!"
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertFalse(json.has("heart_rate_baseline_status"))
        assertFalse(json.has("heart_rate_baseline_samples"))
        assertFalse(json.has("heart_rate_baseline_updated"))
        assertFalse(json.has("hrv_baseline_status"))
        assertFalse(json.has("hrv_baseline_samples"))
        assertFalse(json.has("hrv_baseline_updated"))
    }

    @Test
    fun summaryMovementSourceIsWrittenForDriveAudit() {
        val latest = HealthMetricsLatest(
            movementActive = true,
            movementAtMs = 99_500L
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertTrue(json.getBoolean("movement_fresh"))
        assertTrue(json.getBoolean("movement_active"))
        assertEquals(99_500L, json.getLong("movement_at_ms"))
        assertEquals("summary", json.getString("movement_source"))
        assertFalse(json.has("steps_per_min"))
        assertEquals(listOf("movement=active"), json.getJSONArray("stress_signal").toStringList())
    }

    @Test
    fun inactiveMovementIsWrittenExplicitlyForDriveAudit() {
        val latest = HealthMetricsLatest(
            dailyMetricsAvailable = true,
            passiveActivityAvailable = true,
            stepsDaily = 860.0,
            stepsDailyAtMs = 99_000L,
            activityState = "USER_ACTIVITY_PASSIVE",
            activityAtMs = 99_500L
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertFalse(json.getBoolean("movement_fresh"))
        assertFalse(json.getBoolean("movement_active"))
        assertFalse(json.has("movement_at_ms"))
        assertFalse(json.has("movement_source"))
        assertEquals(860.0, json.getDouble("steps_daily"), 0.001)
        assertEquals(99_000L, json.getLong("steps_daily_at_ms"))
        assertTrue(json.getBoolean("activity_fresh"))
        assertEquals("USER_ACTIVITY_PASSIVE", json.getString("activity_state"))
        assertEquals(99_500L, json.getLong("activity_at_ms"))
    }

    @Test
    fun rateMovementSourceIsWrittenForDriveAudit() {
        val latest = HealthMetricsLatest(
            movementActive = true,
            movementAtMs = 99_500L,
            stepsPerMin = 42.0,
            stepsPerMinAtMs = 98_000L,
            distanceMPerMin = 84.0,
            distanceMPerMinAtMs = 99_000L,
            distanceDeltaM = 42.0,
            distanceDeltaWindowMs = 30_000L
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertTrue(json.getBoolean("movement_fresh"))
        assertEquals(99_000L, json.getLong("movement_at_ms"))
        assertEquals("distance_m_per_min", json.getString("movement_source"))
        assertEquals(84.0, json.getDouble("distance_m_per_min"), 0.001)
        assertEquals(99_000L, json.getLong("distance_m_per_min_at_ms"))
        assertEquals(42.0, json.getDouble("steps_per_min"), 0.001)
    }

    @Test
    fun implausibleMovementRatesAreOmittedFromDriveAudit() {
        val latest = HealthMetricsLatest(
            stepsPerMin = 999.0,
            stepsPerMinAtMs = 99_000L,
            stepsDelta = 999.0,
            stepsDeltaWindowMs = 60_000L,
            distanceMPerMin = 9_999.0,
            distanceMPerMinAtMs = 99_000L,
            distanceDeltaM = 9_999.0,
            distanceDeltaWindowMs = 60_000L,
            activityState = "USER_ACTIVITY_ACTIVE",
            activityAtMs = 99_500L
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertFalse(json.getBoolean("movement_fresh"))
        assertFalse(json.getBoolean("movement_active"))
        assertFalse(json.has("movement_at_ms"))
        assertFalse(json.has("movement_source"))
        assertFalse(json.has("steps_per_min"))
        assertFalse(json.has("steps_per_min_at_ms"))
        assertFalse(json.has("steps_delta"))
        assertFalse(json.has("steps_delta_window_ms"))
        assertFalse(json.has("distance_m_per_min"))
        assertFalse(json.has("distance_m_per_min_at_ms"))
        assertFalse(json.has("distance_delta_m"))
        assertFalse(json.has("distance_delta_window_ms"))
        assertEquals(999.0, json.getDouble("steps_per_min_observed"), 0.001)
        assertEquals(99_000L, json.getLong("steps_per_min_observed_at_ms"))
        assertEquals("implausible", json.getString("steps_per_min_observed_reason"))
        assertEquals(9_999.0, json.getDouble("distance_m_per_min_observed"), 0.001)
        assertEquals(99_000L, json.getLong("distance_m_per_min_observed_at_ms"))
        assertEquals("implausible", json.getString("distance_m_per_min_observed_reason"))
        assertEquals(
            listOf("activity=USER_ACTIVITY_ACTIVE"),
            json.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun suppressedMovementRatesKeepObservedDiagnosticsForDriveInvestigation() {
        val nowMs = 1_000_000L
        val latest = HealthMetricsLatest(
            stepsPerMin = 10.0,
            stepsPerMinAtMs = nowMs - 1_000L,
            stepsDelta = 5.0,
            stepsDeltaWindowMs = 30_000L,
            distanceMPerMin = 190.0,
            distanceMPerMinAtMs = nowMs - HealthSignalFreshness.MOVEMENT_RATE_CONTEXT_MS - 1_000L,
            distanceDeltaM = 950.0,
            distanceDeltaWindowMs = 5 * 60_000L,
            caloriesPerMin = 6.0,
            caloriesPerMinAtMs = 0L,
            caloriesDelta = 18.0,
            caloriesDeltaWindowMs = 3 * 60_000L
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs)

        assertFalse(json.getBoolean("movement_fresh"))
        assertFalse(json.has("steps_per_min"))
        assertFalse(json.has("distance_m_per_min"))
        assertFalse(json.has("calories_per_min"))
        assertEquals(10.0, json.getDouble("steps_per_min_observed"), 0.001)
        assertEquals("below_movement_threshold", json.getString("steps_per_min_observed_reason"))
        assertFalse(json.getBoolean("steps_per_min_observed_stale"))
        assertEquals(5.0, json.getDouble("steps_delta_observed"), 0.001)
        assertEquals(30_000L, json.getLong("steps_delta_window_ms_observed"))
        assertEquals(190.0, json.getDouble("distance_m_per_min_observed"), 0.001)
        assertEquals("stale", json.getString("distance_m_per_min_observed_reason"))
        assertTrue(json.getBoolean("distance_m_per_min_observed_stale"))
        assertEquals(950.0, json.getDouble("distance_delta_m_observed"), 0.001)
        assertEquals(5 * 60_000L, json.getLong("distance_delta_m_window_ms_observed"))
        assertEquals(6.0, json.getDouble("calories_per_min_observed"), 0.001)
        assertEquals("timestamp_missing", json.getString("calories_per_min_observed_reason"))
        assertFalse(json.has("calories_per_min_observed_at_ms"))
        assertEquals(18.0, json.getDouble("calories_delta_observed"), 0.001)
        assertEquals(3 * 60_000L, json.getLong("calories_delta_window_ms_observed"))
    }

    @Test
    fun validMovementRateIsWrittenWhenOtherRateIsImplausible() {
        val latest = HealthMetricsLatest(
            stepsPerMin = 42.0,
            stepsPerMinAtMs = 99_000L,
            stepsDelta = 21.0,
            stepsDeltaWindowMs = 30_000L,
            distanceMPerMin = 9_999.0,
            distanceMPerMinAtMs = 99_500L,
            distanceDeltaM = 9_999.0,
            distanceDeltaWindowMs = 60_000L
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertTrue(json.getBoolean("movement_fresh"))
        assertEquals(99_000L, json.getLong("movement_at_ms"))
        assertEquals("steps_per_min", json.getString("movement_source"))
        assertEquals(42.0, json.getDouble("steps_per_min"), 0.001)
        assertEquals(99_000L, json.getLong("steps_per_min_at_ms"))
        assertEquals(21.0, json.getDouble("steps_delta"), 0.001)
        assertEquals(30_000L, json.getLong("steps_delta_window_ms"))
        assertFalse(json.has("distance_m_per_min"))
        assertFalse(json.has("distance_m_per_min_at_ms"))
        assertFalse(json.has("distance_delta_m"))
        assertFalse(json.has("distance_delta_window_ms"))
        assertEquals(
            listOf("movement=active", "steps_per_min=42.0"),
            json.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun validCalorieMovementRateIsWrittenToDriveAudit() {
        val latest = HealthMetricsLatest(
            caloriesPerMin = 6.0,
            caloriesPerMinAtMs = 99_000L,
            caloriesDelta = 6.0,
            caloriesDeltaWindowMs = 60_000L
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertTrue(json.getBoolean("movement_fresh"))
        assertEquals(99_000L, json.getLong("movement_at_ms"))
        assertEquals("calories_per_min", json.getString("movement_source"))
        assertEquals(6.0, json.getDouble("calories_per_min"), 0.001)
        assertEquals(99_000L, json.getLong("calories_per_min_at_ms"))
        assertEquals(6.0, json.getDouble("calories_delta"), 0.001)
        assertEquals(60_000L, json.getLong("calories_delta_window_ms"))
        assertEquals(
            listOf("movement=active", "calories_per_min=6.0"),
            json.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun malformedDailyMovementFieldsAreOmittedFromDriveAudit() {
        val latest = HealthMetricsLatest(
            stepsDaily = Double.NaN,
            stepsDailyAtMs = 99_000L,
            caloriesDaily = Double.POSITIVE_INFINITY,
            caloriesDailyAtMs = 99_000L,
            distanceDailyM = -1.0,
            distanceDailyMAtMs = 99_000L,
            stepsPerMin = 42.0,
            stepsPerMinAtMs = 99_000L,
            stepsDelta = -2.0,
            stepsDeltaWindowMs = -60_000L,
            distanceMPerMin = 84.0,
            distanceMPerMinAtMs = 98_000L,
            distanceDeltaM = Double.NaN,
            distanceDeltaWindowMs = 60_000L,
            caloriesPerMin = HealthMetricsMath.MAX_DAILY_CALORIES_PER_MIN + 1.0,
            caloriesPerMinAtMs = 99_500L,
            caloriesDelta = 6.0,
            caloriesDeltaWindowMs = 60_000L
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertFalse(json.has("steps_daily"))
        assertFalse(json.has("steps_daily_at_ms"))
        assertFalse(json.has("calories_daily"))
        assertFalse(json.has("calories_daily_at_ms"))
        assertFalse(json.has("distance_daily_m"))
        assertFalse(json.has("distance_daily_m_at_ms"))
        assertTrue(json.getBoolean("movement_fresh"))
        assertEquals("steps_per_min", json.getString("movement_source"))
        assertEquals(42.0, json.getDouble("steps_per_min"), 0.001)
        assertEquals(99_000L, json.getLong("steps_per_min_at_ms"))
        assertFalse(json.has("steps_delta"))
        assertFalse(json.has("steps_delta_window_ms"))
        assertEquals(84.0, json.getDouble("distance_m_per_min"), 0.001)
        assertEquals(98_000L, json.getLong("distance_m_per_min_at_ms"))
        assertFalse(json.has("distance_delta_m"))
        assertFalse(json.has("distance_delta_window_ms"))
        assertFalse(json.has("calories_per_min"))
        assertFalse(json.has("calories_per_min_at_ms"))
        assertFalse(json.has("calories_delta"))
        assertFalse(json.has("calories_delta_window_ms"))
    }

    @Test
    fun malformedParsedMovementAndActivityTimestampsDoNotEmitFreshDriveEvidence() {
        val latest = HealthMetricsLatest.fromJson(
            JSONObject().apply {
                put("movement_active", true)
                put("movement_at_ms", 99_000.5)
                put("activity_state", "USER_ACTIVITY_EXERCISE")
                put("exercise_type", "BIKING")
                put("activity_at_ms", 99_000.5)
                put("daily_metric_rejected_metric", "steps")
                put("daily_metric_rejected_reason", "bad_timestamp")
                put("daily_metric_rejected_at_ms", 99_000.5)
                put("daily_metric_rejected_sample_at_ms", -1L)
                put("user_activity_rejected_state", "USER_ACTIVITY_EXERCISE")
                put("user_activity_rejected_reason", "bad_timestamp")
                put("user_activity_rejected_at_ms", -1L)
                put("user_activity_rejected_sample_at_ms", 99_000.5)
            }
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertFalse(json.getBoolean("movement_fresh"))
        assertFalse(json.getBoolean("activity_fresh"))
        assertFalse(json.getBoolean("exercise_fresh"))
        assertFalse(json.getBoolean("daily_metric_rejected_fresh"))
        assertFalse(json.getBoolean("user_activity_rejected_fresh"))
        assertFalse(json.has("movement_at_ms"))
        assertFalse(json.has("movement_source"))
        assertFalse(json.has("activity_state"))
        assertFalse(json.has("exercise_type"))
        assertFalse(json.has("activity_at_ms"))
        assertFalse(json.has("daily_metric_rejected_at_ms"))
        assertFalse(json.has("daily_metric_rejected_sample_at_ms"))
        assertFalse(json.has("user_activity_rejected_at_ms"))
        assertFalse(json.has("user_activity_rejected_sample_at_ms"))
        val stressSignal = json.getJSONArray("stress_signal").toStringList()
        assertFalse(stressSignal.any { it.contains("movement") })
        assertFalse(stressSignal.any { it.contains("activity") })
        assertFalse(stressSignal.any { it.contains("exercise") })
    }

    @Test
    fun malformedParsedRejectedTimestampsDoNotEmitFreshDriveEvidence() {
        val latest = HealthMetricsLatest.fromJson(
            JSONObject().apply {
                put("heart_rate_rejected_reason", "non_finite_value")
                put("heart_rate_rejected_bpm", 158.0)
                put("heart_rate_rejected_at_ms", 99_000.5)
                put("heart_rate_rejected_sample_at_ms", -1L)
                put("heart_rate_rejected_previous_at_ms", 98_000.5)
                put("heart_rate_rejected_elapsed_ms", 500.5)
                put("hrv_rmssd_rejected_reason", "low_quality")
                put("hrv_rmssd_rejected_ms", 33.0)
                put("hrv_rmssd_rejected_at_ms", 99_000.5)
                put("hrv_rmssd_rejected_sample_at_ms", -1L)
                put("hrv_rmssd_rejected_window_start_ms", 90_000.5)
                put("hrv_rmssd_rejected_window_end_ms", 99_000.5)
                put("hrv_rmssd_rejected_reference_heart_rate_at_ms", 98_000.5)
                put("hrv_rmssd_rejected_previous_at_ms", 97_000.5)
            }
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertFalse(json.getBoolean("heart_rate_rejected_fresh"))
        assertFalse(json.getBoolean("hrv_rejected_fresh"))
        assertFalse(json.has("heart_rate_rejected_bpm"))
        assertFalse(json.has("heart_rate_rejected_at_ms"))
        assertFalse(json.has("heart_rate_rejected_sample_at_ms"))
        assertFalse(json.has("heart_rate_rejected_reason"))
        assertFalse(json.has("heart_rate_rejected_previous_at_ms"))
        assertFalse(json.has("heart_rate_rejected_elapsed_ms"))
        assertFalse(json.has("hrv_rmssd_rejected_ms"))
        assertFalse(json.has("hrv_rmssd_rejected_at_ms"))
        assertFalse(json.has("hrv_rmssd_rejected_sample_at_ms"))
        assertFalse(json.has("hrv_rmssd_rejected_reason"))
        assertFalse(json.has("hrv_rmssd_rejected_window_start_ms"))
        assertFalse(json.has("hrv_rmssd_rejected_window_end_ms"))
        assertFalse(json.has("hrv_rmssd_rejected_reference_heart_rate_at_ms"))
        assertFalse(json.has("hrv_rmssd_rejected_previous_at_ms"))
        assertEquals(emptyList<String>(), json.getJSONArray("stress_signal").toStringList())
    }

    @Test
    fun dailyMovementFieldsWithoutValidTimestampsAreOmittedFromDriveAudit() {
        val latest = HealthMetricsLatest(
            stepsDaily = 1_200.0,
            stepsDailyAtMs = 0L,
            caloriesDaily = 220.0,
            caloriesDailyAtMs = -1L,
            distanceDailyM = 820.0,
            distanceDailyMAtMs = 0L,
            stepsPerMin = 42.0,
            stepsPerMinAtMs = 0L,
            stepsDelta = 21.0,
            stepsDeltaWindowMs = 30_000L,
            distanceMPerMin = 84.0,
            distanceMPerMinAtMs = -1L,
            distanceDeltaM = 42.0,
            distanceDeltaWindowMs = 30_000L,
            caloriesPerMin = 6.0,
            caloriesPerMinAtMs = 0L,
            caloriesDelta = 3.0,
            caloriesDeltaWindowMs = 30_000L
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertFalse(json.getBoolean("movement_fresh"))
        assertFalse(json.has("steps_daily"))
        assertFalse(json.has("steps_daily_at_ms"))
        assertFalse(json.has("calories_daily"))
        assertFalse(json.has("calories_daily_at_ms"))
        assertFalse(json.has("distance_daily_m"))
        assertFalse(json.has("distance_daily_m_at_ms"))
        assertFalse(json.has("steps_per_min"))
        assertFalse(json.has("steps_per_min_at_ms"))
        assertFalse(json.has("steps_delta"))
        assertFalse(json.has("steps_delta_window_ms"))
        assertFalse(json.has("distance_m_per_min"))
        assertFalse(json.has("distance_m_per_min_at_ms"))
        assertFalse(json.has("distance_delta_m"))
        assertFalse(json.has("distance_delta_window_ms"))
        assertFalse(json.has("calories_per_min"))
        assertFalse(json.has("calories_per_min_at_ms"))
        assertFalse(json.has("calories_delta"))
        assertFalse(json.has("calories_delta_window_ms"))
    }

    @Test
    fun rejectedHeartRateFreshDoesNotRequireRejectedBpmValue() {
        val latest = HealthMetricsLatest(
            heartRateRejectedBpm = null,
            heartRateRejectedAtMs = 99_500L,
            heartRateRejectedSampleAtMs = 99_250L,
            heartRateRejectedSource = "health_services_measure",
            heartRateRejectedAccuracy = "ACCURACY_HIGH",
            heartRateRejectedReason = "non_finite_value",
            heartRateRejectedPreviousBpm = 72.0,
            heartRateRejectedPreviousAtMs = 98_000L
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertTrue(isRejectedHeartRateFresh(latest, nowMs = 100_000L))
        assertTrue(json.getBoolean("heart_rate_rejected_fresh"))
        assertFalse(json.has("heart_rate_rejected_bpm"))
        assertEquals("non_finite_value", json.getString("heart_rate_rejected_reason"))
        assertEquals("health_services_measure", json.getString("heart_rate_rejected_source"))
        assertEquals("ACCURACY_HIGH", json.getString("heart_rate_rejected_accuracy"))
        assertEquals(99_500L, json.getLong("heart_rate_rejected_at_ms"))
        assertEquals(99_250L, json.getLong("heart_rate_rejected_sample_at_ms"))
        assertEquals(72.0, json.getDouble("heart_rate_rejected_previous_bpm"), 0.001)
        assertEquals(98_000L, json.getLong("heart_rate_rejected_previous_at_ms"))
        assertEquals(
            listOf(
                "hr_rejected=non_finite_value",
                "hr_rejected_source=health_services_measure",
                "hr_rejected_accuracy=accuracy_high"
            ),
            json.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun noContactRejectedHeartRateIsReasonOnlyEvidence() {
        val latest = HealthMetricsLatest(
            heartRateRejectedBpm = 0.0,
            heartRateRejectedAtMs = 99_500L,
            heartRateRejectedSampleAtMs = 99_250L,
            heartRateRejectedSource = "health_services_measure",
            heartRateRejectedAccuracy = "NO_CONTACT",
            heartRateRejectedReason = "no_sensor_contact"
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertTrue(isRejectedHeartRateFresh(latest, nowMs = 100_000L))
        assertTrue(json.getBoolean("heart_rate_rejected_fresh"))
        assertFalse(json.has("heart_rate_rejected_bpm"))
        assertEquals("no_sensor_contact", json.getString("heart_rate_rejected_reason"))
        assertEquals("health_services_measure", json.getString("heart_rate_rejected_source"))
        assertEquals("NO_CONTACT", json.getString("heart_rate_rejected_accuracy"))
        assertEquals(99_500L, json.getLong("heart_rate_rejected_at_ms"))
        assertEquals(99_250L, json.getLong("heart_rate_rejected_sample_at_ms"))
        assertEquals(
            listOf(
                "hr_rejected=no_sensor_contact",
                "hr_rejected_source=health_services_measure",
                "hr_rejected_accuracy=no_contact"
            ),
            json.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun rejectedHeartRateFreshRequiresFreshRejectedTimestamp() {
        val latest = HealthMetricsLatest(
            heartRateRejectedAtMs = 1_000L,
            heartRateRejectedReason = "non_finite_value"
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 500_000L)

        assertFalse(isRejectedHeartRateFresh(latest, nowMs = 500_000L))
        assertFalse(json.getBoolean("heart_rate_rejected_fresh"))
        assertFalse(json.has("heart_rate_rejected_reason"))
        assertFalse(json.has("heart_rate_rejected_at_ms"))
    }

    @Test
    fun rejectedHeartRateFreshRequiresReasonOrFiniteRejectedBpm() {
        val latest = HealthMetricsLatest(
            heartRateRejectedBpm = Double.NaN,
            heartRateRejectedAtMs = 99_500L
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertFalse(isRejectedHeartRateFresh(latest, nowMs = 100_000L))
        assertFalse(json.getBoolean("heart_rate_rejected_fresh"))
        assertFalse(json.has("heart_rate_rejected_bpm"))
        assertFalse(json.has("heart_rate_rejected_at_ms"))
        assertEquals(emptyList<String>(), json.getJSONArray("stress_signal").toStringList())
    }

    @Test
    fun impossibleCurrentVitalsAreNotWrittenAsFreshEvidence() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = true,
            heartRateBpm = 500.0,
            heartRateAtMs = 99_500L,
            heartRateBaselineBpm = 500.0,
            heartRateAvg1mBpm = 500.0,
            hrvAvailable = true,
            hrvSource = "sensor_type_heart_beat",
            hrvRmssdMs = 400.0,
            hrvAtMs = 99_500L,
            hrvQuality = 1.2,
            hrvBaselineRmssdMs = 400.0,
            hrvAvg5mMs = 400.0
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertFalse(json.getBoolean("heart_rate_fresh"))
        assertTrue(json.getBoolean("heart_rate_invalid_value_fresh"))
        assertEquals("HR invalid", json.getString("heart_rate_presentation_visible_text"))
        assertEquals("HR invalid", json.getString("heart_rate_presentation_title"))
        assertEquals("invalid", json.getString("heart_rate_presentation_state"))
        assertEquals("invalid_value", json.getString("heart_rate_presentation_reason"))
        assertFalse(json.has("heart_rate_presentation_fresh_bpm"))
        assertFalse(json.has("heart_rate_bpm"))
        assertFalse(json.has("heart_rate_baseline_bpm"))
        assertFalse(json.has("heart_rate_1m_avg_bpm"))
        assertEquals(500.0, json.getDouble("heart_rate_invalid_bpm"), 0.001)
        assertEquals(99_500L, json.getLong("heart_rate_invalid_at_ms"))
        assertFalse(json.getBoolean("hrv_fresh"))
        assertTrue(json.getBoolean("hrv_invalid_value_fresh"))
        assertFalse(json.has("hrv_rmssd_ms"))
        assertFalse(json.has("hrv_quality"))
        assertFalse(json.has("hrv_baseline_rmssd_ms"))
        assertFalse(json.has("hrv_5m_avg_ms"))
        assertEquals(400.0, json.getDouble("hrv_invalid_rmssd_ms"), 0.001)
        assertEquals(99_500L, json.getLong("hrv_invalid_at_ms"))
        assertEquals(
            listOf("hr_invalid_value", "hrv_invalid_value"),
            json.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun sourceLessImpossibleHrvIsSourceDiagnosticNotInvalidValueEvidence() {
        val latest = HealthMetricsLatest(
            hrvAvailable = true,
            hrvRmssdMs = 400.0,
            hrvAtMs = 99_500L,
            hrvQuality = 1.0
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertFalse(json.getBoolean("hrv_fresh"))
        assertFalse(json.getBoolean("hrv_invalid_value_fresh"))
        assertFalse(json.has("hrv_rmssd_ms"))
        assertFalse(json.has("hrv_invalid_rmssd_ms"))
        assertFalse(json.has("hrv_invalid_at_ms"))
        assertEquals(
            listOf("hrv_source_missing"),
            json.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun sourceLessHrvParsedFromLatestJsonRemainsDrivePresentationDiagnosticOnly() {
        val latest = HealthMetricsLatest.fromJson(
            JSONObject().apply {
                put("hrv_available", true)
                put("hrv_rmssd_ms", 42.0)
                put("hrv_at_ms", 99_000L)
                put("hrv_sample_quality", "accepted")
                put("hrv_quality", 0.86)
                put("hrv_1m_avg_ms", 40.0)
                put("hrv_1m_samples", 3)
            }
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertEquals(42.0, latest.hrvRmssdMs!!, 0.001)
        assertEquals(99_000L, latest.hrvAtMs)
        assertFalse(json.getBoolean("hrv_fresh"))
        assertFalse(json.getBoolean("hrv_invalid_value_fresh"))
        assertFalse(json.has("hrv_rmssd_ms"))
        assertFalse(json.has("hrv_quality"))
        assertFalse(json.has("hrv_1m_avg_ms"))
        assertEquals("HRV source missing", json.getString("hrv_presentation_line"))
        assertEquals("invalid", json.getString("hrv_presentation_state"))
        assertEquals("missing_source", json.getString("hrv_presentation_reason"))
        assertEquals(
            listOf("hrv_source_missing"),
            json.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun sourceLessStaleHrvPresentationIsProvenanceFaultNotStaleEvidence() {
        val latest = HealthMetricsLatest(
            hrvAvailable = true,
            hrvRmssdMs = 44.0,
            hrvAtMs = 100_000L,
            hrvQuality = 0.80
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 500_000L)

        assertFalse(json.getBoolean("hrv_fresh"))
        assertFalse(json.getBoolean("hrv_invalid_value_fresh"))
        assertFalse(json.has("hrv_age_ms"))
        assertFalse(json.has("hrv_stale_after_ms"))
        assertFalse(json.has("hrv_stale"))
        assertFalse(json.has("hrv_rmssd_ms"))
        assertEquals("HRV source missing", json.getString("hrv_presentation_line"))
        assertEquals("invalid", json.getString("hrv_presentation_state"))
        assertEquals("missing_source", json.getString("hrv_presentation_reason"))
        assertEquals(emptyList<String>(), json.getJSONArray("stress_signal").toStringList())
    }

    @Test
    fun sourceLessFutureHrvCarriesSourceAndTimestampFaultsInStressSignal() {
        val latest = HealthMetricsLatest(
            hrvAvailable = true,
            hrvRmssdMs = 44.0,
            hrvAtMs = 106_000L,
            hrvQuality = 0.80
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertFalse(json.getBoolean("hrv_fresh"))
        assertFalse(json.getBoolean("hrv_invalid_value_fresh"))
        assertFalse(json.has("hrv_age_ms"))
        assertFalse(json.has("hrv_stale_after_ms"))
        assertFalse(json.has("hrv_stale"))
        assertFalse(json.has("hrv_rmssd_ms"))
        assertEquals("HRV source missing", json.getString("hrv_presentation_line"))
        assertEquals("invalid", json.getString("hrv_presentation_state"))
        assertEquals("missing_source", json.getString("hrv_presentation_reason"))
        assertEquals(
            listOf("hrv_source_missing", "hrv_timestamp=future"),
            json.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun impossibleCurrentStressScoreIsDiagnosticNotAcceptedCopy() {
        val latest = HealthMetricsLatest(
            stressScore = 160,
            stressAvailable = true,
            stressDisplayable = true,
            stressConfidence = 0.90,
            stressLevel = "high",
            stressShortText = "STR 160!",
            stressLabel = "High stress 160",
            stressAtMs = 99_500L
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertFalse(json.getBoolean("stress_available"))
        assertFalse(json.getBoolean("stress_fresh"))
        assertTrue(json.getBoolean("stress_invalid_score_fresh"))
        assertEquals("invalid", json.getString("stress_display_state"))
        assertEquals(listOf("score_invalid"), json.getJSONArray("stress_display_blockers").toStringList())
        assertEquals(160, json.getInt("stress_invalid_score"))
        assertEquals(99_500L, json.getLong("stress_invalid_at_ms"))
        assertFalse(json.has("stress_score"))
        assertFalse(json.has("stress_short_text"))
        assertFalse(json.has("stress_label"))
        assertFalse(json.has("stress_at_ms"))
        assertEquals(
            listOf("stress_invalid_score=160"),
            json.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun negativeHrvCountDiagnosticsAreOmittedFromDriveEvidence() {
        val latest = HealthMetricsLatest(
            hrvAvailable = true,
            hrvSource = "sensor_type_heart_beat",
            hrvRmssdMs = 32.0,
            hrvAtMs = 99_000L,
            hrvQuality = 0.80,
            hrvCleanRrCount = -1,
            hrvRawRrCount = 36,
            hrvRejectedRrCount = -2,
            hrvLowConfidenceRrCount = -3,
            hrvRmssdRejectedReason = "low_quality",
            hrvRmssdRejectedAtMs = 99_500L,
            hrvRmssdRejectedCleanRrCount = -1,
            hrvRmssdRejectedRawRrCount = 30,
            hrvRmssdRejectedRrCount = -2,
            hrvRmssdRejectedLowConfidenceRrCount = -3
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertTrue(json.getBoolean("hrv_fresh"))
        assertEquals(36, json.getInt("hrv_raw_rr_count"))
        assertFalse(json.has("hrv_clean_rr_count"))
        assertFalse(json.has("hrv_rejected_rr_count"))
        assertFalse(json.has("hrv_low_confidence_rr_count"))
        assertEquals("low_quality", json.getString("hrv_rmssd_rejected_reason"))
        assertEquals(30, json.getInt("hrv_rmssd_rejected_raw_rr_count"))
        assertFalse(json.has("hrv_rmssd_rejected_clean_rr_count"))
        assertFalse(json.has("hrv_rmssd_rejected_rr_count"))
        assertFalse(json.has("hrv_rmssd_rejected_low_confidence_rr_count"))
    }

    @Test
    fun stressDisplayBlockersAreWrittenForDriveAudit() {
        val loggedButHidden = HealthMetricsLatest(
            stressScore = 68,
            stressAvailable = true,
            stressDisplayable = false,
            stressConfidence = 0.44,
            stressAtMs = 99_500L
        )
        val stale = HealthMetricsLatest(
            stressScore = 84,
            stressAvailable = true,
            stressDisplayable = true,
            stressConfidence = 0.86,
            stressAtMs = 100_000L
        )
        val displayable = HealthMetricsLatest(
            stressScore = 84,
            stressAvailable = true,
            stressDisplayable = true,
            stressConfidence = 0.86,
            stressAtMs = 499_500L
        )
        val explicitBlocker = HealthMetricsLatest(
            stressScore = 78,
            stressAvailable = true,
            stressDisplayable = true,
            stressConfidence = 0.86,
            stressAtMs = 499_500L,
            stressDrivers = listOf("stress_signals_time_skewed"),
            stressDisplayBlockers = listOf("stress_signals_time_skewed")
        )

        val loggedJson = JSONObject()
        HealthEvidenceEventFields.putInto(loggedJson, loggedButHidden, nowMs = 100_000L)
        assertFalse(loggedJson.getBoolean("stress_displayable"))
        assertEquals(
            listOf("confidence_below_0_55"),
            loggedJson.getJSONArray("stress_display_blockers").toStringList()
        )

        val staleJson = JSONObject()
        HealthEvidenceEventFields.putInto(staleJson, stale, nowMs = 500_000L)
        assertFalse(staleJson.getBoolean("stress_displayable"))
        assertEquals(listOf("stale"), staleJson.getJSONArray("stress_display_blockers").toStringList())

        val displayableJson = JSONObject()
        HealthEvidenceEventFields.putInto(displayableJson, displayable, nowMs = 500_000L)
        assertTrue(displayableJson.getBoolean("stress_displayable"))
        assertEquals(emptyList<String>(), displayableJson.getJSONArray("stress_display_blockers").toStringList())

        val explicitBlockerJson = JSONObject()
        HealthEvidenceEventFields.putInto(explicitBlockerJson, explicitBlocker, nowMs = 500_000L)
        assertFalse(explicitBlockerJson.getBoolean("stress_displayable"))
        assertEquals("blocked", explicitBlockerJson.getString("stress_display_state"))
        assertEquals("strong", explicitBlockerJson.getString("stress_confidence_tier"))
        assertEquals(
            listOf("stress_signals_time_skewed"),
            explicitBlockerJson.getJSONArray("stress_display_blockers").toStringList()
        )
    }

    @Test
    fun stressDisplayBlockersIncludeFreshModelSuppressionContext() {
        val latest = HealthMetricsLatest(
            stressScore = null,
            stressAvailable = false,
            stressDisplayable = false,
            stressConfidence = 0.0,
            stressAtMs = 99_500L,
            stressDrivers = listOf(
                "exercise_context_biking",
                "movement_context",
                "hr_above_baseline_44bpm"
            ),
            stressModelVersion = HealthMetricsMath.STRESS_MODEL_VERSION,
            stressHeartRateScore = 82.0,
            stressHeartRateWeight = 0.4,
            stressHrvWeight = 0.54,
            stressHeartRateBaselineMaturity = 1.0,
            stressHrvBaselineMaturity = 0.5,
            stressHrvQualityWeight = 0.9
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertFalse(json.getBoolean("stress_available"))
        assertFalse(json.getBoolean("stress_displayable"))
        assertEquals(
            listOf("score_missing", "exercise_context", "movement_context"),
            json.getJSONArray("stress_display_blockers").toStringList()
        )
        assertEquals(HealthMetricsMath.STRESS_MODEL_VERSION, json.getString("stress_model_version"))
        assertEquals(82.0, json.getDouble("stress_heart_rate_score"), 0.001)
        assertEquals(0.4, json.getDouble("stress_heart_rate_weight"), 0.001)
        assertFalse(json.has("stress_score"))
        assertFalse(json.getBoolean("stress_hr_only_fallback"))
        assertFalse(json.getBoolean("stress_hrv_only_fallback"))
    }

    @Test
    fun stressDisplayBlockersIncludeUnsustainedSingleSignalDrivers() {
        val latest = HealthMetricsLatest(
            stressScore = 84,
            stressAvailable = true,
            stressDisplayable = true,
            stressConfidence = 0.86,
            stressAtMs = 99_500L,
            stressModelVersion = HealthMetricsMath.STRESS_MODEL_VERSION,
            stressHrvOnlyFallback = true,
            stressDrivers = listOf(
                "hrv_below_baseline_22pct",
                "hrv_only_not_sustained",
                "hr_unavailable"
            )
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertFalse(json.getBoolean("stress_displayable"))
        assertEquals("blocked", json.getString("stress_display_state"))
        assertEquals("strong", json.getString("stress_confidence_tier"))
        assertEquals(
            listOf("hrv_only_not_sustained"),
            json.getJSONArray("stress_display_blockers").toStringList()
        )
        assertEquals(
            listOf("hrv_below_baseline_22pct", "hrv_only_not_sustained", "hr_unavailable"),
            json.getJSONArray("stress_drivers").toStringList()
        )
        assertEquals(true, json.getBoolean("stress_hrv_only_fallback"))
    }

    @Test
    fun stressDisplayBlockersIncludeSparseSingleSignalDrivers() {
        val latest = HealthMetricsLatest(
            stressScore = 72,
            stressAvailable = true,
            stressDisplayable = true,
            stressConfidence = 0.48,
            stressAtMs = 99_500L,
            stressModelVersion = HealthMetricsMath.STRESS_MODEL_VERSION,
            stressHrOnlyFallback = false,
            stressDrivers = listOf(
                "hr_above_baseline_34bpm",
                "hr_only_sparse_short_window",
                "hrv_unavailable"
            )
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertFalse(json.getBoolean("stress_displayable"))
        assertEquals("blocked", json.getString("stress_display_state"))
        assertEquals("logged", json.getString("stress_confidence_tier"))
        assertEquals(
            listOf("confidence_below_0_55", "hr_only_sparse_short_window"),
            json.getJSONArray("stress_display_blockers").toStringList()
        )
        assertEquals(
            listOf("hr_above_baseline_34bpm", "hr_only_sparse_short_window", "hrv_unavailable"),
            json.getJSONArray("stress_drivers").toStringList()
        )
        assertFalse(json.getBoolean("stress_hr_only_fallback"))
    }

    @Test
    fun explicitUnavailableStressDoesNotBecomeAvailableFromDiagnosticScore() {
        val latest = HealthMetricsLatest(
            stressScore = 84,
            stressAvailable = false,
            stressDisplayable = true,
            stressConfidence = 0.86,
            stressLevel = "high",
            stressShortText = "STR 84!",
            stressLabel = "Suppressed stress score",
            stressAtMs = 499_500L,
            stressModelVersion = HealthMetricsMath.STRESS_MODEL_VERSION,
            stressHeartRateScore = 72.5,
            stressHrvScore = 91.25,
            stressHeartRateWeight = 0.4,
            stressHrvWeight = 0.54,
            stressHeartRateBaselineMaturity = 1.0,
            stressHrvBaselineMaturity = 1.0,
            stressHrvQualityWeight = 0.9,
            stressHrvDiagnosticAdjustment = 10.0,
            stressHrOnlyFallback = false,
            stressHrvOnlyFallback = false
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 500_000L)

        assertFalse(json.getBoolean("stress_available"))
        assertFalse(json.getBoolean("stress_fresh"))
        assertFalse(json.getBoolean("stress_displayable"))
        assertEquals("unavailable", json.getString("stress_confidence_tier"))
        assertEquals("unavailable", json.getString("stress_display_state"))
        assertEquals(listOf("score_missing"), json.getJSONArray("stress_display_blockers").toStringList())
        assertEquals("Suppressed stress score", json.getString("stress_label"))
        assertEquals(499_500L, json.getLong("stress_at_ms"))
        assertFalse(json.has("stress_score"))
        assertEquals(HealthMetricsMath.STRESS_MODEL_VERSION, json.getString("stress_model_version"))
        assertEquals(72.5, json.getDouble("stress_heart_rate_score"), 0.001)
        assertEquals(91.25, json.getDouble("stress_hrv_score"), 0.001)
        assertFalse(json.getBoolean("stress_hr_only_fallback"))
        assertFalse(json.getBoolean("stress_hrv_only_fallback"))
    }

    @Test
    fun freshStressWritesModelAuditFieldsForDrive() {
        val latest = HealthMetricsLatest.fromJson(
            JSONObject().apply {
                put("stress_score", 84)
                put("stress_level", "high")
                put("stress_confidence", 0.86)
                put("stress_displayable", true)
                put("stress_short_text", "STR 84!")
                put("stress_label", "High stress 84")
                put("stress_at_ms", 499_500L)
                put("stress_model_version", HealthMetricsMath.STRESS_MODEL_VERSION)
                put("stress_heart_rate_score", 72.5)
                put("stress_hrv_score", 91.25)
                put("stress_heart_rate_weight", 0.4)
                put("stress_hrv_weight", 0.54)
                put("stress_heart_rate_baseline_maturity", 1.0)
                put("stress_hrv_baseline_maturity", 1.0)
                put("stress_hrv_quality_weight", 0.9)
                put("stress_hrv_diagnostic_adjustment", 10.0)
                put("stress_signal_alignment", "aligned_high")
                put("stress_signal_confidence_adjustment", 0.04)
                put("stress_signal_skew_ms", 1000L)
                put("stress_hr_only_fallback", false)
                put("stress_hrv_only_fallback", false)
            }
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 500_000L)

        assertEquals(HealthMetricsMath.STRESS_MODEL_VERSION, json.getString("stress_model_version"))
        assertEquals(72.5, json.getDouble("stress_heart_rate_score"), 0.001)
        assertEquals(91.25, json.getDouble("stress_hrv_score"), 0.001)
        assertEquals(0.4, json.getDouble("stress_heart_rate_weight"), 0.001)
        assertEquals(0.54, json.getDouble("stress_hrv_weight"), 0.001)
        assertEquals(1.0, json.getDouble("stress_heart_rate_baseline_maturity"), 0.001)
        assertEquals(1.0, json.getDouble("stress_hrv_baseline_maturity"), 0.001)
        assertEquals(0.9, json.getDouble("stress_hrv_quality_weight"), 0.001)
        assertEquals(10.0, json.getDouble("stress_hrv_diagnostic_adjustment"), 0.001)
        assertEquals("aligned_high", json.getString("stress_signal_alignment"))
        assertEquals("agree", json.getString("stress_signal_badge"))
        assertEquals("Conf 86% agree", json.getString("stress_confidence_line"))
        assertEquals(0.04, json.getDouble("stress_signal_confidence_adjustment"), 0.001)
        assertEquals(1_000L, json.getLong("stress_signal_skew_ms"))
        assertEquals(StressInsightSummary.DRIVER_HRV, json.getString("stress_primary_driver"))
        assertEquals("HRV stress", json.getString("stress_insight_title"))
        assertEquals("HRV stress likely", json.getString("stress_insight_headline"))
        assertEquals(
            "Recovery signal is low. Reduce load, breathe slowly, and keep the next action simple.",
            json.getString("stress_insight_message")
        )
        assertFalse(json.getBoolean("stress_hr_only_fallback"))
        assertFalse(json.getBoolean("stress_hrv_only_fallback"))
    }

    @Test
    fun freshStressInsightHeadlineUsesValidatedScoreLevelForDrive() {
        val json = JSONObject()
        HealthEvidenceEventFields.putInto(
            json,
            HealthMetricsLatest(
                stressScore = 78,
                stressAvailable = true,
                stressLevel = "low",
                stressConfidence = 0.58,
                stressDisplayable = true,
                stressAtMs = 499_500L,
                stressHeartRateScore = 86.0,
                stressHeartRateWeight = 0.4,
                stressHrvWeight = 0.0,
                stressHrOnlyFallback = true,
                stressDrivers = listOf(
                    "hr_above_baseline_34bpm",
                    "hr_1m_avg_102bpm",
                    "hr_only_mature_sustained_signal"
                )
            ),
            nowMs = 500_000L
        )

        assertEquals("high", json.getString("stress_level"))
        assertEquals("STR 78!", json.getString("stress_short_text"))
        assertEquals(StressInsightSummary.DRIVER_HR_ONLY, json.getString("stress_primary_driver"))
        assertEquals("HR stress likely", json.getString("stress_insight_headline"))
    }

    @Test
    fun invalidStressSignalAlignmentAuditFieldsAreOmittedForDrive() {
        val json = JSONObject()
        HealthEvidenceEventFields.putInto(
            json,
            HealthMetricsLatest(
                stressAvailable = true,
                stressScore = 66,
                stressLevel = "elevated",
                stressConfidence = 0.82,
                stressAtMs = 99_000L,
                stressSignalAlignment = "mixed<script>",
                stressSignalConfidenceAdjustment = 0.04,
                stressSignalSkewMs = 1_000L
            ),
            nowMs = 100_000L
        )

        assertFalse(json.has("stress_signal_alignment"))
        assertFalse(json.has("stress_signal_badge"))
        assertEquals("Conf 82%", json.getString("stress_confidence_line"))
        assertFalse(json.has("stress_signal_confidence_adjustment"))
        assertFalse(json.has("stress_signal_skew_ms"))
    }

    @Test
    fun invalidStressSignalSkewIsOmittedButAlignmentStaysAuditable() {
        val json = JSONObject()
        HealthEvidenceEventFields.putInto(
            json,
            HealthMetricsLatest(
                stressAvailable = true,
                stressScore = 66,
                stressLevel = "elevated",
                stressConfidence = 0.82,
                stressAtMs = 99_000L,
                stressSignalAlignment = "time_skewed",
                stressSignalConfidenceAdjustment = -0.04,
                stressSignalSkewMs = 30 * 60 * 1000L
            ),
            nowMs = 100_000L
        )

        assertEquals("time_skewed", json.getString("stress_signal_alignment"))
        assertEquals("time gap", json.getString("stress_signal_badge"))
        assertEquals("Conf 82% time gap", json.getString("stress_confidence_line"))
        assertEquals(-0.04, json.getDouble("stress_signal_confidence_adjustment"), 0.001)
        assertFalse(json.has("stress_signal_skew_ms"))
        assertFalse(json.getJSONArray("stress_signal").toStringList().any { it.startsWith("stress_skew_ms=") })
    }

    @Test
    fun staleStressOmitsModelAuditFields() {
        val latest = HealthMetricsLatest(
            stressScore = 84,
            stressAvailable = true,
            stressDisplayable = true,
            stressConfidence = 0.86,
            stressAtMs = 100_000L,
            stressModelVersion = HealthMetricsMath.STRESS_MODEL_VERSION,
            stressHeartRateScore = 72.5,
            stressHrvScore = 91.25,
            stressHeartRateWeight = 0.4,
            stressHrvWeight = 0.54,
            stressHeartRateBaselineMaturity = 1.0,
            stressHrvBaselineMaturity = 1.0,
            stressHrvQualityWeight = 0.9,
            stressHrvDiagnosticAdjustment = 10.0,
            stressPrimaryDriver = StressInsightSummary.DRIVER_HRV
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 500_000L)

        assertFalse(json.getBoolean("stress_fresh"))
        assertFalse(json.has("stress_model_version"))
        assertFalse(json.has("stress_heart_rate_score"))
        assertFalse(json.has("stress_hrv_score"))
        assertFalse(json.has("stress_hrv_diagnostic_adjustment"))
        assertFalse(json.has("stress_primary_driver"))
        assertFalse(json.has("stress_insight_title"))
        assertFalse(json.has("stress_insight_headline"))
        assertFalse(json.has("stress_insight_message"))
        assertFalse(json.has("stress_hr_only_fallback"))
        assertFalse(json.has("stress_hrv_only_fallback"))
    }

    @Test
    fun freshPrimaryDriverUsesFreshEvidenceOverContradictoryStoredValue() {
        val latest = HealthMetricsLatest.fromJson(
            JSONObject().apply {
                put("stress_score", 78)
                put("stress_level", "high")
                put("stress_confidence", 0.58)
                put("stress_displayable", true)
                put("stress_short_text", "STR 78!")
                put("stress_at_ms", 499_500L)
                put("stress_primary_driver", StressInsightSummary.DRIVER_HRV)
                put("stress_heart_rate_score", 88.0)
                put("stress_heart_rate_weight", 0.4)
                put("stress_hrv_weight", 0.0)
                put("stress_hr_only_fallback", true)
                put(
                    "stress_drivers",
                    JSONArray(
                        listOf(
                            "hr_above_baseline_34bpm",
                            "hr_1m_avg_102bpm",
                            "hr_only_mature_sustained_signal",
                            "hrv_unavailable"
                        )
                    )
                )
            }
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 500_000L)

        assertEquals(StressInsightSummary.DRIVER_HR_ONLY, json.getString("stress_primary_driver"))
        assertEquals("HR stress", json.getString("stress_insight_title"))
        assertEquals("HR stress likely", json.getString("stress_insight_headline"))
    }

    @Test
    fun freshHrvOnlyStressWritesFallbackAuditFieldsForDrive() {
        val latest = HealthMetricsLatest.fromJson(
            JSONObject().apply {
                put("stress_score", 86)
                put("stress_level", "high")
                put("stress_confidence", 0.58)
                put("stress_displayable", true)
                put("stress_short_text", "STR 86!")
                put("stress_label", "High stress 86")
                put("stress_at_ms", 499_500L)
                put("stress_model_version", HealthMetricsMath.STRESS_MODEL_VERSION)
                put("stress_hrv_score", 96.0)
                put("stress_heart_rate_weight", 0.0)
                put("stress_hrv_weight", 0.55)
                put("stress_heart_rate_baseline_maturity", 0.0)
                put("stress_hrv_baseline_maturity", 1.0)
                put("stress_hrv_quality_weight", 0.92)
                put("stress_hr_only_fallback", false)
                put("stress_hrv_only_fallback", true)
                put("stress_primary_driver", StressInsightSummary.DRIVER_UNKNOWN)
                put(
                    "stress_drivers",
                    JSONArray(
                        listOf(
                            "hrv_below_baseline_67pct",
                            "hrv_1m_avg_20ms",
                            "hrv_only_mature_sustained_signal",
                            "hr_unavailable"
                        )
                    )
                )
            }
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 500_000L)

        assertEquals(StressInsightSummary.DRIVER_HRV, json.getString("stress_primary_driver"))
        assertEquals("HRV stress", json.getString("stress_insight_title"))
        assertEquals("HRV stress likely", json.getString("stress_insight_headline"))
        assertFalse(json.getBoolean("stress_hr_only_fallback"))
        assertTrue(json.getBoolean("stress_hrv_only_fallback"))
        assertTrue(json.getJSONArray("stress_drivers").toStringList().contains("hrv_only_mature_sustained_signal"))
    }

    @Test
    fun stressFreshnessUsesEvidenceTimestampNotCalculationTimestamp() {
        val latest = HealthMetricsLatest(
            stressScore = 84,
            stressAvailable = true,
            stressDisplayable = true,
            stressConfidence = 0.86,
            stressAtMs = 100_000L,
            stressCalculatedAtMs = 299_000L
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 300_000L)

        assertFalse(json.getBoolean("stress_fresh"))
        assertFalse(json.getBoolean("stress_displayable"))
        assertEquals("stale", json.getString("stress_display_state"))
        assertEquals(listOf("stale"), json.getJSONArray("stress_display_blockers").toStringList())
        assertEquals(299_000L, json.getLong("stress_calculated_at_ms"))
        assertFalse(json.has("stress_score"))
    }

    @Test
    fun retainedLastKnownStressScoreIsWrittenAsAuditOnlyDriveEvidence() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = true,
            heartRateBpm = 82.0,
            heartRateAtMs = 260_000L,
            heartRateSource = "health_services_measure",
            heartRateSampleQuality = "accepted",
            stressScore = 64,
            stressAvailable = true,
            stressDisplayable = false,
            stressConfidence = 0.64,
            stressDisplayState = "stale",
            stressRetainedLastKnown = true,
            stressAtMs = 99_000L,
            stressCalculatedAtMs = 260_001L
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 260_001L)

        assertFalse(json.getBoolean("stress_fresh"))
        assertFalse(json.getBoolean("stress_displayable"))
        assertTrue(json.getBoolean("stress_retained_last_known"))
        assertEquals("stale", json.getString("stress_display_state"))
        assertEquals(64, json.getInt("stress_score"))
        assertEquals("STR 64", json.getString("stress_short_text"))
        assertEquals(99_000L, json.getLong("stress_at_ms"))
        assertEquals(260_001L, json.getLong("stress_calculated_at_ms"))
        assertEquals(64, json.getInt("stress_prior_score"))
        assertEquals(161_001L, json.getLong("stress_prior_age_ms"))
        assertEquals(2, json.getInt("stress_prior_age_min"))
        assertEquals("retained_last_known", json.getString("stress_prior_source"))
        assertEquals(0.64, json.getDouble("stress_prior_original_confidence"), 0.001)
        assertTrue(json.getBoolean("stress_prior_requires_fresh_physiology"))
        assertTrue(json.getBoolean("stress_prior_contributes_to_physiology"))
        assertTrue(json.getDouble("stress_prior_weight") in 0.40..0.43)
    }

    @Test
    fun blendedStressPriorIsWrittenToDriveEvidence() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = true,
            heartRateBpm = 104.0,
            heartRateAtMs = 99_000L,
            heartRateSource = "health_services_measure",
            heartRateSampleQuality = "accepted",
            stressScore = 55,
            stressAvailable = true,
            stressDisplayable = false,
            stressConfidence = 0.42,
            stressAtMs = 99_000L,
            stressCalculatedAtMs = 100_000L,
            stressDrivers = listOf("hr_only_sparse_short_window", "stress_prior_last_known_stress")
        ).also {
            it.stressPriorAudit = StressPriorAuditFields(
                scoreBlendedWithPrior = true,
                score = 90,
                weight = 0.24,
                ageMs = 30_000L,
                ageMin = 0,
                source = "last_known_stress",
                originalConfidence = 0.80,
                requiresFreshPhysiology = true,
                contributesToPhysiology = true
            )
        }

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertTrue(json.getBoolean("stress_score_blended_with_prior"))
        assertEquals(90, json.getInt("stress_prior_score"))
        assertEquals(0.24, json.getDouble("stress_prior_weight"), 0.001)
        assertEquals(30_000L, json.getLong("stress_prior_age_ms"))
        assertEquals(0, json.getInt("stress_prior_age_min"))
        assertEquals("last_known_stress", json.getString("stress_prior_source"))
        assertEquals(0.80, json.getDouble("stress_prior_original_confidence"), 0.001)
        assertTrue(json.getBoolean("stress_prior_requires_fresh_physiology"))
        assertTrue(json.getBoolean("stress_prior_contributes_to_physiology"))
    }

    @Test
    fun healthEvidenceWritesPersonalPhysiologySummaryForFreshSignals() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = true,
            heartRateBpm = 96.0,
            heartRateAtMs = 99_000L,
            heartRateSource = "health_services_measure",
            heartRateSampleQuality = "accepted",
            heartRateBaselineBpm = 72.0,
            heartRateBaselineSamples = 12,
            hrvAvailable = true,
            hrvRmssdMs = 32.0,
            hrvAtMs = 99_000L,
            hrvSource = "sensor_type_heart_beat",
            hrvSampleQuality = "accepted",
            hrvQuality = 0.92,
            hrvBaselineRmssdMs = 48.0,
            hrvBaselineSamples = 12,
            stressScore = 66,
            stressAvailable = true,
            stressDisplayable = true,
            stressConfidence = 0.72,
            stressAtMs = 99_000L
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertFalse(json.getString("physiology_state") == PhysiologyState.NoLiveData.name)
        assertTrue(json.getInt("physiology_score") in 0..100)
        assertTrue(json.getDouble("physiology_confidence") > 0.0)
        assertEquals(3, json.getInt("physiology_fresh_signal_count"))
        assertEquals(1.0, json.getDouble("physiology_heart_rate_baseline_maturity"), 0.001)
        assertEquals(1.0, json.getDouble("physiology_hrv_baseline_maturity"), 0.001)
        assertTrue(json.has("physiology_heart_rate_score"))
        assertTrue(json.has("physiology_hrv_score"))
        assertEquals(66, json.getInt("physiology_stress_model_score"))
        assertTrue(json.getJSONArray("physiology_evidence").toStringList().contains("hr=96"))
        assertTrue(json.getJSONArray("physiology_evidence").toStringList().contains("rmssd=32"))
        assertTrue(json.getJSONArray("physiology_evidence").toStringList().contains("stress=66"))
    }

    @Test
    fun healthEvidenceClearsStalePhysiologyComponentsWhenSignalsAreUnavailable() {
        val json = JSONObject().apply {
            put("physiology_heart_rate_score", 55.0)
            put("physiology_hrv_score", 44.0)
            put("physiology_stress_model_score", 66)
            put("physiology_evidence", JSONArray().put("old"))
        }

        HealthEvidenceEventFields.putInto(json, HealthMetricsLatest(), nowMs = 100_000L)

        assertEquals(PhysiologyState.NoLiveData.name, json.getString("physiology_state"))
        assertEquals(0, json.getInt("physiology_fresh_signal_count"))
        assertFalse(json.has("physiology_heart_rate_score"))
        assertFalse(json.has("physiology_hrv_score"))
        assertFalse(json.has("physiology_stress_model_score"))
        assertEquals(
            listOf("hr_unavailable", "hrv_unavailable", "stress_unavailable"),
            json.getJSONArray("physiology_evidence").toStringList()
        )
    }

    @Test
    fun healthEvidenceWritesMovementModeSummaryForFreshStillContext() {
        val latest = HealthMetricsLatest(
            activityState = "USER_ACTIVITY_STILL",
            activityAtMs = 99_000L,
            stepsPerMin = 0.0,
            stepsPerMinAtMs = 99_000L
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertEquals("Still", json.getString("movement_mode"))
        assertEquals("activity", json.getString("movement_mode_source"))
        assertFalse(json.getBoolean("movement_suppresses_mental_stress"))
        assertTrue(json.getDouble("movement_mode_confidence") > 0.0)
        assertTrue(
            json.getJSONArray("movement_mode_evidence")
                .toStringList()
                .contains("activity=USER_ACTIVITY_STILL")
        )
    }

    @Test
    fun healthEvidenceWritesCyclingMovementModeForFreshBikingContext() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = true,
            heartRateBpm = 126.0,
            heartRateAtMs = 99_000L,
            heartRateSource = "health_services_measure",
            heartRateSampleQuality = "accepted",
            activityState = "USER_ACTIVITY_BIKING",
            exerciseType = "BIKING",
            activityAtMs = 99_000L,
            distanceMPerMin = 260.0,
            distanceMPerMinAtMs = 99_000L
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertEquals("Cycling", json.getString("movement_mode"))
        assertEquals("activity", json.getString("movement_mode_source"))
        assertTrue(json.getBoolean("movement_suppresses_mental_stress"))
        assertTrue(
            json.getJSONArray("movement_mode_evidence")
                .toStringList()
                .contains("exercise=BIKING")
        )
    }

    @Test
    fun healthEvidenceClearsStaleMovementModeEvidenceWhenContextIsUnavailable() {
        val json = JSONObject().apply {
            put("movement_mode", "Cycling")
            put("movement_mode_confidence", 0.95)
            put("movement_mode_source", "activity")
            put("movement_suppresses_mental_stress", true)
            put("movement_mode_evidence", JSONArray().put("old"))
        }

        HealthEvidenceEventFields.putInto(json, HealthMetricsLatest(), nowMs = 100_000L)

        assertEquals("Unknown", json.getString("movement_mode"))
        assertEquals("none", json.getString("movement_mode_source"))
        assertFalse(json.getBoolean("movement_suppresses_mental_stress"))
        assertEquals(0.0, json.getDouble("movement_mode_confidence"), 0.001)
        assertEquals(emptyList<String>(), json.getJSONArray("movement_mode_evidence").toStringList())
    }

    @Test
    fun healthEvidenceWritesExecutorEnvelopeAndCapabilityMapWithoutMicClaims() {
        val latest = HealthMetricsLatest(
            watchManufacturer = "samsung",
            watchModel = "SM-R920",
            heartRateAvailable = true,
            heartRateBpm = 88.0,
            heartRateAtMs = 99_000L,
            hrvAvailable = true,
            hrvRmssdMs = 42.0,
            hrvAtMs = 99_000L,
            hrvSource = "samsung_health_sensor_ibi",
            movementActive = true,
            movementAtMs = 99_000L
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertEquals(AgentExecutorBridgeFields.SCHEMA_VERSION, json.getInt("agent_executor_schema_version"))
        assertEquals("Agent", json.getString("agent_decision_authority"))
        assertTrue(json.getBoolean("agent_is_decision_authority"))
        assertEquals("boss_employee", json.getString("agent_watch_relationship"))
        assertTrue(json.getBoolean("agent_is_boss"))
        assertTrue(json.getBoolean("watch_is_employee"))
        assertTrue(json.getBoolean("watch_executor_must_report_overlay"))
        assertTrue(
            json.getJSONArray("watch_executor_allowed_autonomy")
                .toStringList()
                .containsAll(AgentExecutorBridgeFields.WATCH_EXECUTOR_ALLOWED_AUTONOMY)
        )
        assertTrue(
            json.getJSONArray("watch_executor_never_allowed")
                .toStringList()
                .containsAll(AgentExecutorBridgeFields.WATCH_EXECUTOR_NEVER_ALLOWED)
        )
        assertEquals("health_snapshot_local_truth", json.getString("agent_executed_mode"))
        assertEquals("Samsung", json.getString("watch_family"))
        assertEquals("Unknown", json.getString("capability_microphone"))
        assertEquals("Unknown", json.getString("capability_drive_sync"))
        assertEquals("Proven", json.getString("capability_live_heart_rate"))
        assertEquals("Proven", json.getString("capability_live_hrv"))
        assertEquals("Proven", json.getString("capability_movement"))
        assertEquals("Unavailable", json.getString("capability_drive_background_images"))
        assertEquals(emptyList<String>(), json.getJSONArray("capability_blockers").toStringList())
        assertFalse(json.has("mic_contract_capturing"))
        assertFalse(json.has("adaptive_battery_mic_always_on"))
    }

    @Test
    fun healthEvidenceCapabilityMapKeepsRealHealthPlatformBlockers() {
        val latest = HealthMetricsLatest(
            watchManufacturer = "samsung",
            watchModel = "SM-R920",
            samsungHealthConnectionErrorName = "health_platform_old_version"
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 100_000L)

        assertEquals("Samsung", json.getString("watch_family"))
        assertEquals("Blocked", json.getString("capability_live_hrv"))
        assertTrue(
            json.getJSONArray("capability_blockers")
                .toStringList()
                .contains("samsung_health_platform_old_version")
        )
    }

    @Test
    fun statusBackedHealthEvidenceWritesMicContractAndAdaptiveBatteryWithoutPayload() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = true,
            heartRateBpm = 82.0,
            heartRateAtMs = 99_000L,
            heartRateSource = "health_services_passive",
            heartRateSampleQuality = "accepted"
        )
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 1,
            recorderEnabled = true,
            uploadFields = StatusUploadFields(
                recordingUploadStrategy = RecordingUploadBudgetPolicy.STRATEGY,
                recordingUploadBatchLimit = 1,
                recordingUploadPendingAtDecision = 1,
                recordingUploadExpectedRemainingAfterBatch = 0,
                recordingUploadBudgetReason = "trickle_budgeted+normal+mic_never_disabled"
            ),
            micFields = StatusMicFields(
                recorderServiceRecording = true,
                audioRecordRecordingState = 3,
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
                heartRateBpm = 82.0,
                heartRateAtMs = 99_000L,
                heartRateSource = "health_services_passive",
                heartRateSampleQuality = "accepted"
            )
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, status, latest, nowMs = 100_000L)

        assertEquals("Capturing", json.getString("mic_contract_state"))
        assertEquals("None", json.getString("mic_contract_action"))
        assertTrue(json.getBoolean("mic_contract_capturing"))
        assertFalse(json.getBoolean("mic_contract_blocks_agent"))
        assertTrue(
            json.getJSONArray("mic_contract_evidence")
                .toStringList()
                .contains("mic_session_active=true")
        )
        assertEquals("Normal", json.getString("adaptive_battery_pressure"))
        assertTrue(json.getBoolean("adaptive_battery_mic_always_on"))
        assertEquals(
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_TRICKLE_INTERVAL_MS,
            json.getLong("adaptive_battery_recording_upload_interval_ms")
        )
        assertEquals(
            RecordingUploadBudgetPolicy.STRATEGY,
            json.getString("adaptive_battery_recording_upload_strategy")
        )
        assertEquals(1, json.getInt("recording_upload_batch_limit"))
        assertEquals(1, json.getInt("recording_upload_last_batch_limit"))
        assertEquals(1, json.getInt("recording_upload_last_batch_pending_at_start"))
        assertEquals(0, json.getInt("recording_upload_last_batch_attempted"))
        assertEquals(0, json.getInt("recording_upload_last_batch_succeeded"))
        assertEquals(0, json.getInt("recording_upload_last_batch_failed"))
        assertEquals(1, json.getInt("recording_upload_last_batch_remaining"))
        assertEquals(
            RecordingUploadBatchEvidence.NO_BATCH_ATTEMPTED_REASON,
            json.getString("recording_upload_last_batch_reason")
        )
        assertEquals(
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_NORMAL_MAX_FILES_PER_WINDOW,
            json.getInt("adaptive_battery_recording_upload_max_files_per_window")
        )
        assertEquals(
            RecorderBatteryLifePolicy.HEALTH_UPLOAD_INTERVAL_MS,
            json.getLong("adaptive_battery_health_upload_interval_ms")
        )
        assertTrue(json.getBoolean("adaptive_battery_non_mic_sensor_tracking_enabled"))
        assertTrue(json.getBoolean("adaptive_battery_charging_sensor_suppression_enabled"))
        assertFalse(json.getBoolean("adaptive_battery_charging_sensor_suppressed"))
        assertEquals("Proven", json.getString("capability_microphone"))
    }

    @Test
    fun latestOnlyHealthEvidenceClearsStatusOnlyMicAndBatteryFields() {
        val json = JSONObject().apply {
            put("mic_contract_state", "Capturing")
            put("mic_contract_action", "None")
            put("mic_contract_blocks_agent", false)
            put("mic_contract_capturing", true)
            put("mic_contract_reason", "old")
            put("mic_contract_evidence", JSONArray().put("old"))
            put("adaptive_battery_pressure", "Normal")
            put("adaptive_battery_mic_always_on", true)
            put("adaptive_battery_recording_upload_interval_ms", 1L)
            put("adaptive_battery_recording_upload_strategy", "old")
            put("adaptive_battery_recording_upload_max_files_per_window", 1)
            put("adaptive_battery_health_upload_interval_ms", 1L)
            put("adaptive_battery_investigation_upload_interval_ms", 1L)
            put("adaptive_battery_agent_face_sync_interval_ms", 1L)
            put("adaptive_battery_health_presentation_refresh_min_ms", 1L)
            put("adaptive_battery_non_mic_sensor_tracking_enabled", true)
            put("adaptive_battery_charging_sensor_suppression_enabled", true)
            put("adaptive_battery_charging_sensor_suppressed", false)
            put("adaptive_battery_charging_sensor_suppression_reason", "old")
            put("adaptive_battery_keep_samsung_hrv_enabled", true)
            put("adaptive_battery_keep_passive_movement_enabled", true)
            put("adaptive_battery_reason", "old")
        }

        HealthEvidenceEventFields.putInto(json, HealthMetricsLatest(), nowMs = 100_000L)

        assertFalse(json.has("mic_contract_state"))
        assertFalse(json.has("mic_contract_capturing"))
        assertFalse(json.has("adaptive_battery_pressure"))
        assertFalse(json.has("adaptive_battery_mic_always_on"))
        assertFalse(json.has("adaptive_battery_recording_upload_strategy"))
        assertFalse(json.has("adaptive_battery_recording_upload_max_files_per_window"))
        assertFalse(json.has("adaptive_battery_non_mic_sensor_tracking_enabled"))
        assertFalse(json.has("adaptive_battery_charging_sensor_suppressed"))
    }

    @Test
    fun malformedParsedStressTimestampIsNotWrittenAsFreshDriveEvidence() {
        val latest = HealthMetricsLatest.fromJson(
            JSONObject().apply {
                put("stress_score", 84)
                put("stress_available", true)
                put("stress_level", "high")
                put("stress_confidence", 0.86)
                put("stress_displayable", true)
                put("stress_short_text", "STR 84!")
                put("stress_label", "High stress 84")
                put("stress_at_ms", 499_500.5)
                put("stress_calculated_at_ms", 500_000.5)
            }
        )

        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, latest, nowMs = 500_000L)

        assertFalse(json.getBoolean("stress_fresh"))
        assertFalse(json.getBoolean("stress_displayable"))
        assertEquals("missing_timestamp", json.getString("stress_display_state"))
        assertEquals(listOf("timestamp_missing"), json.getJSONArray("stress_display_blockers").toStringList())
        assertFalse(json.has("stress_at_ms"))
        assertFalse(json.has("stress_calculated_at_ms"))
        assertFalse(json.has("stress_score"))
    }

    private fun JSONArray.toStringList(): List<String> {
        return (0 until length()).map { getString(it) }
    }
}
