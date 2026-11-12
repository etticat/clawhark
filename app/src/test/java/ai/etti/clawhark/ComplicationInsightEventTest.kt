package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ComplicationInsightEventTest {
    @Test
    fun eventIncludesRuntimeRecorderMicAndBatteryFields() {
        val presentation = ClawHarkPresentation(
            mode = "mic_rearm_required",
            title = "Mic muted",
            shortText = "MIC",
            detailText = "Foreground re-arm needed\nAndroid blocked background mic\nRecorder stays enabled",
            rangeValue = 95f,
            warning = true,
            evidence = listOf("Foreground re-arm needed", "Android blocked background mic")
        )
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 5,
            uploadFields = StatusUploadFields(
                uploadsSucceeded = 9,
                uploadsFailed = 2,
                uploadsAttempted = 11,
                driveStatus = "FAILED",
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
                audioReadRestartInFlight = true
            ),
            batteryFields = StatusBatteryFields(
                batteryLevel = 22,
                batteryCharging = false,
                batteryDrainPercentPerHour = 7.25
            )
        )

        val event = ComplicationInsightEvent.toJson(
            presentation = presentation,
            status = status,
            nowMs = 100_000L,
            triggerEvent = "mic-silenced-by-system"
        )

        assertEquals("complication_insight", event.getString("type"))
        assertTrue(event.getBoolean("recording"))
        assertEquals(5, event.getInt("pending_local_chunks"))
        assertEquals(9, event.getInt("uploads_succeeded"))
        assertEquals(2, event.getInt("uploads_failed"))
        assertEquals(11, event.getInt("uploads_attempted"))
        assertTrue(event.getBoolean("recording_upload_warning"))
        assertEquals("FAILED", event.getString("last_drive_status"))
        assertEquals("Mic silenced by system", event.getString("last_unexpected_status"))
        assertTrue(event.getBoolean("mic_silenced_by_system"))
        assertTrue(event.getBoolean("recorder_service_recording"))
        assertEquals(3, event.getInt("audio_record_recording_state"))
        assertTrue(event.getBoolean("audio_record_active"))
        assertFalse(event.getBoolean("mic_hardware_active"))
        assertTrue(event.getBoolean("mic_session_present"))
        assertFalse(event.getBoolean("mic_session_active"))
        assertTrue(event.getBoolean("mic_session_observable"))
        assertTrue(event.getBoolean("audio_read_restart_in_flight"))
        assertEquals(22, event.getInt("battery_level"))
        assertFalse(event.getBoolean("battery_charging"))
        assertEquals(7.25, event.getDouble("battery_drain_percent_per_hour"), 0.001)
    }

    @Test
    fun eventUsesLatestHealthForAndroidSensorCapabilityEvidence() {
        val presentation = ClawHarkPresentation(
            mode = "hrv_waiting",
            title = "HRV waiting",
            shortText = "HRV",
            detailText = "Waiting for beat events",
            rangeValue = 20f,
            warning = false,
            evidence = listOf("Pixel raw beat")
        )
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

        val event = ComplicationInsightEvent.toJson(
            presentation = presentation,
            status = status,
            nowMs = 100_000L,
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
    fun eventAuditsAgentDynamicContextSelectionOutcomeForFeedback() {
        val nowMs = 100_000L
        val status = ClawHarkStatus(recording = true, pendingChunks = 0)
        val payload = AgentFacePayload(
            headline = "Leave soon",
            message = "Rain starts near departure.",
            updatedAtMs = 95_000L,
            dynamicContext = AgentFaceDynamicContext(
                mode = "weather",
                largeText = "RAIN",
                priority = 90,
                priorityReason = "Rain overlaps commute",
                feedbackKey = "weather-commute-2026-05-22",
                watchFaceLines = listOf(
                    "RAIN",
                    "Rain near departure",
                    "Take umbrella",
                    "Leave 07:40"
                )
            )
        )
        val decision = WatchFaceDecisionSelector.select(status, payload, nowMs)

        val event = ComplicationInsightEvent.toJson(
            presentation = decision.presentation,
            status = status,
            payload = payload,
            nowMs = nowMs,
            triggerEvent = "agent-face-sync",
            candidateDynamicState = decision.dynamicCandidate,
            selectedDynamicState = decision.selectedDynamicFace
        )

        assertEquals("agent_weather", event.getString("complication_mode"))
        assertEquals("weather", event.getString("agent_face_dynamic_context_mode"))
        assertTrue(event.getBoolean("agent_face_dynamic_context_active"))
        assertTrue(event.getBoolean("agent_face_dynamic_context_candidate"))
        assertTrue(event.getBoolean("agent_face_dynamic_context_selected"))
        assertEquals("selected", event.getString("agent_face_dynamic_context_selection_reason"))
        assertEquals("Rain overlaps commute", event.getString("agent_face_dynamic_context_priority_reason"))
        assertEquals("weather-commute-2026-05-22", event.getString("agent_face_dynamic_context_feedback_key"))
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
        assertEquals("agent_weather", event.getString("complication_dynamic_candidate_mode"))
        assertEquals(90, event.getInt("complication_dynamic_candidate_priority"))
        assertEquals("agent", event.getString("complication_dynamic_candidate_priority_source"))
        assertEquals("agent_weather", event.getString("complication_dynamic_selected_mode"))
        assertEquals(90, event.getInt("complication_dynamic_selected_priority"))
        assertEquals("agent", event.getString("complication_dynamic_selected_priority_source"))
        assertFalse(event.has("complication_dynamic_competing_mode"))
    }

    @Test
    fun eventIncludesPresentationDecisionAndFreshEvidence() {
        val nowMs = 100_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            uploadFields = StatusUploadFields(
                uploadsSucceeded = 20
            ),
            healthUploadFields = StatusHealthUploadFields(
                healthUploadStatus = "OK 2 batch",
                healthUploadRunning = false,
                healthLastUploadedPath = "ClawHark/2026-05-19/health/health_2026-05-19_08-00-00.jsonl",
                healthLastUploadCompletedMs = 99_500L,
                healthPendingBatches = 1,
                healthPendingBytes = 512L,
                healthOldestPendingBatch = "health_2026-05-19_08-15-00_active.jsonl",
                healthNewestPendingBatch = "health_2026-05-19_08-15-00_active.jsonl"
            ),
            appFields = StatusAppFields(
                wordsToday = 8421
            ),
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 116.0,
                heartRateAtMs = 99_000L,
                heartRateSource = "health_services_measure",
                heartRateAccuracy = "SensorAccuracy(3)",
                heartRateBaselineBpm = 72.0,
                heartRateBaselineSamples = 8,
                heartRateAvg1mBpm = 112.0,
                heartRateAvg5mBpm = 100.0,
                heartRateTrendBpmPerMin = 4.4,
                heartRateSamples1m = 4,
                heartRateSamples5m = 8,
                heartRateRejectedBpm = 180.0,
                heartRateRejectedAtMs = 99_700L,
                heartRateRejectedSampleAtMs = 106_000L,
                heartRateRejectedSource = "health_services_passive",
                heartRateRejectedAccuracy = "SensorAccuracy(1)",
                heartRateRejectedReason = "abrupt_non_exercise_step",
                heartRateRejectedPreviousBpm = 116.0,
                heartRateRejectedPreviousAtMs = 99_000L,
                heartRateRejectedElapsedMs = 700L
            ),
            hrvFields = StatusHrvFields(
                hrvAvailable = true,
                hrvRmssdMs = 34.0,
                hrvAtMs = 99_000L,
                hrvSource = "sensor_type_heart_beat",
                hrvQuality = 0.90,
                hrvWindowMs = 45_000.0,
                hrvMeanHeartRateBpm = 76.0,
                hrvSdnnMs = 24.0,
                hrvPnn50Pct = 11.0,
                hrvCleanRrCount = 34,
                hrvRawRrCount = 36,
                hrvBaselineRmssdMs = 50.0,
                hrvBaselineSamples = 8,
                hrvBaselineUpdated = false,
                hrvBaselineStatus = "below_current_baseline",
                hrvRmssdRejectedMs = 12.0,
                hrvRmssdRejectedAtMs = 99_800L,
                hrvRmssdRejectedSampleAtMs = 106_000L,
                hrvRmssdRejectedSource = "sensor_type_heart_beat",
                hrvRmssdRejectedReason = "low_quality",
                hrvRmssdRejectedQuality = 0.30,
                hrvRmssdRejectedWindowMs = 18_000.0,
                hrvRmssdRejectedMeanHeartRateBpm = 80.0,
                hrvRmssdRejectedReferenceHeartRateBpm = 116.0,
                hrvRmssdRejectedReferenceHeartRateAtMs = 99_000L,
                hrvRmssdRejectedReferenceHeartRateSource = "health_services_measure",
                hrvRmssdRejectedPreviousMs = 34.0,
                hrvRmssdRejectedPreviousAtMs = 99_000L,
                hrvRmssdRejectedCleanRrCount = 12,
                hrvRmssdRejectedRawRrCount = 24,
                hrvRmssdRejectedRrCount = 12,
                hrvRmssdRejectedLowConfidenceRrCount = 6
            ),
            movementFields = StatusMovementFields(
                dailyMetricRejectedMetric = "distance_daily_m",
                dailyMetricRejectedValue = 99_999.0,
                dailyMetricRejectedAtMs = 99_600L,
                dailyMetricRejectedSampleAtMs = 106_000L,
                dailyMetricRejectedSource = "health_services_passive",
                dailyMetricRejectedReason = "future_timestamp",
                userActivityRejectedState = "USER_ACTIVITY_ACTIVE",
                userActivityRejectedAtMs = 99_650L,
                userActivityRejectedSampleAtMs = 106_100L,
                userActivityRejectedSource = "health_services",
                userActivityRejectedReason = "future_timestamp"
            ),
            stressFields = StatusStressFields(
                stressScore = 61,
                stressLevel = "elevated",
                stressConfidence = 0.42,
                stressShortText = "STR 61",
                stressAtMs = 99_000L,
                stressDrivers = listOf("hr_above_baseline_44bpm")
            )
        )
        val presentation = status.toPresentation(nowMs)

        val event = ComplicationInsightEvent.toJson(
            presentation = presentation,
            status = status,
            nowMs = nowMs,
            triggerEvent = "periodic-status"
        )

        assertEquals("complication_insight", event.getString("type"))
        assertEquals("periodic-status", event.getString("trigger_event"))
        assertEquals(nowMs, event.getLong("complication_at_ms"))
        assertEquals(15 * 60 * 1000L, event.getLong("complication_valid_for_ms"))
        assertEquals(nowMs + 15 * 60 * 1000L, event.getLong("complication_valid_until_ms"))
        assertEquals("OK 2 batch", event.getString("health_upload_status"))
        assertFalse(event.getBoolean("health_upload_running"))
        assertFalse(event.getBoolean("health_upload_warning"))
        assertEquals(
            "ClawHark/2026-05-19/health/health_2026-05-19_08-00-00.jsonl",
            event.getString("health_last_uploaded_path")
        )
        assertEquals(99_500L, event.getLong("health_last_upload_completed_ms"))
        assertEquals(1, event.getInt("health_pending_batches"))
        assertEquals(512L, event.getLong("health_pending_bytes"))
        assertEquals("health_2026-05-19_08-15-00_active.jsonl", event.getString("health_oldest_pending_batch"))
        assertEquals("health_2026-05-19_08-15-00_active.jsonl", event.getString("health_newest_pending_batch"))
        assertEquals("heart_rate_high", event.getString("complication_mode"))
        assertEquals(ComplicationInsightEvent.signature(presentation), event.getString("complication_signature"))
        assertEquals("HR high", event.getString("complication_title"))
        assertEquals("HR 116!", event.getString("complication_short_text"))
        assertEquals("HR 116 · +44 base · 1m 112 · +4/min · 8.4k words", event.getString("complication_detail_text"))
        assertEquals(89.0, event.getDouble("complication_range_value"), 0.001)
        assertTrue(event.getBoolean("complication_warning"))
        assertEquals(listOf("HR 116", "+44 base", "1m 112", "+4/min"), event.getJSONArray("complication_evidence").toStringList())
        assertTrue(event.getBoolean("heart_rate_fresh"))
        assertEquals(116.0, event.getDouble("heart_rate_bpm"), 0.001)
        assertEquals("health_services_measure", event.getString("heart_rate_source"))
        assertEquals(4, event.getInt("heart_rate_1m_samples"))
        assertEquals(8, event.getInt("heart_rate_5m_samples"))
        assertTrue(event.getBoolean("heart_rate_rejected_fresh"))
        assertEquals("abrupt_non_exercise_step", event.getString("heart_rate_rejected_reason"))
        assertEquals(106_000L, event.getLong("heart_rate_rejected_sample_at_ms"))
        assertEquals(116.0, event.getDouble("heart_rate_rejected_previous_bpm"), 0.001)
        assertEquals(99_000L, event.getLong("heart_rate_rejected_previous_at_ms"))
        assertEquals(700L, event.getLong("heart_rate_rejected_elapsed_ms"))
        assertFalse(event.getBoolean("heart_rate_baseline_updated"))
        assertTrue(event.getBoolean("hrv_fresh"))
        assertEquals("sensor_type_heart_beat", event.getString("hrv_source"))
        assertEquals(45_000.0, event.getDouble("hrv_window_ms"), 0.001)
        assertEquals(24.0, event.getDouble("hrv_sdnn_ms"), 0.001)
        assertEquals(11.0, event.getDouble("hrv_pnn50_pct"), 0.001)
        assertFalse(event.getBoolean("hrv_baseline_updated"))
        assertEquals("below_current_baseline", event.getString("hrv_baseline_status"))
        assertTrue(event.getBoolean("hrv_rejected_fresh"))
        assertEquals("sensor_type_heart_beat", event.getString("hrv_rmssd_rejected_source"))
        assertEquals("low_quality", event.getString("hrv_rmssd_rejected_reason"))
        assertEquals(106_000L, event.getLong("hrv_rmssd_rejected_sample_at_ms"))
        assertEquals(18_000.0, event.getDouble("hrv_rmssd_rejected_window_ms"), 0.001)
        assertEquals(80.0, event.getDouble("hrv_rmssd_rejected_mean_heart_rate_bpm"), 0.001)
        assertEquals(116.0, event.getDouble("hrv_rmssd_rejected_reference_heart_rate_bpm"), 0.001)
        assertEquals(99_000L, event.getLong("hrv_rmssd_rejected_reference_heart_rate_at_ms"))
        assertEquals(
            "health_services_measure",
            event.getString("hrv_rmssd_rejected_reference_heart_rate_source")
        )
        assertEquals(34.0, event.getDouble("hrv_rmssd_rejected_previous_ms"), 0.001)
        assertEquals(99_000L, event.getLong("hrv_rmssd_rejected_previous_at_ms"))
        assertEquals(12, event.getInt("hrv_rmssd_rejected_clean_rr_count"))
        assertEquals(24, event.getInt("hrv_rmssd_rejected_raw_rr_count"))
        assertEquals(12, event.getInt("hrv_rmssd_rejected_rr_count"))
        assertEquals(6, event.getInt("hrv_rmssd_rejected_low_confidence_rr_count"))
        assertTrue(event.getBoolean("daily_metric_rejected_fresh"))
        assertEquals("distance_daily_m", event.getString("daily_metric_rejected_metric"))
        assertEquals(99_999.0, event.getDouble("daily_metric_rejected_value"), 0.001)
        assertEquals(99_600L, event.getLong("daily_metric_rejected_at_ms"))
        assertEquals(106_000L, event.getLong("daily_metric_rejected_sample_at_ms"))
        assertEquals("health_services_passive", event.getString("daily_metric_rejected_source"))
        assertEquals("future_timestamp", event.getString("daily_metric_rejected_reason"))
        assertTrue(event.getBoolean("user_activity_rejected_fresh"))
        assertEquals("USER_ACTIVITY_ACTIVE", event.getString("user_activity_rejected_state"))
        assertEquals(99_650L, event.getLong("user_activity_rejected_at_ms"))
        assertEquals(106_100L, event.getLong("user_activity_rejected_sample_at_ms"))
        assertEquals("health_services", event.getString("user_activity_rejected_source"))
        assertEquals("future_timestamp", event.getString("user_activity_rejected_reason"))
        assertTrue(event.getBoolean("stress_fresh"))
        assertFalse(event.getBoolean("stress_displayable"))
        assertEquals("logged", event.getString("stress_display_state"))
        assertEquals(listOf("hr_above_baseline_44bpm"), event.getJSONArray("stress_drivers").toStringList())
        val stressSignal = event.getJSONArray("stress_signal").toStringList()
        assertTrue(stressSignal.contains("hr=116"))
        assertTrue(stressSignal.contains("rmssd=34"))
        assertTrue(stressSignal.contains("hrv_source=sensor_type_heart_beat"))
        assertTrue(stressSignal.contains("hrv_rejected_source=sensor_type_heart_beat"))
        assertTrue(stressSignal.contains("hrv_rejected_ref_hr=116"))
        assertTrue(stressSignal.contains("hrv_rejected_ref_source=health_services_measure"))
        assertTrue(stressSignal.contains("sdnn=24"))
        assertTrue(stressSignal.contains("pnn50=11pct"))
    }

    @Test
    fun bridgeFieldsExposeComplicationDecision() {
        val presentation = ClawHarkPresentation(
            mode = "hrv_suppressed",
            title = "HRV very low",
            shortText = "HRV 16!",
            detailText = "HRV 16",
            rangeValue = 84f,
            warning = true,
            evidence = listOf("HRV 16", "-68% base")
        )
        val json = JSONObject().apply {
            put("complication_hr_hrv_signal_skew_ms", 0L)
            put("complication_hr_hrv_signal_aligned", true)
            put("complication_hr_hrv_signal_max_skew_ms", 45_000L)
            put("complication_hr_hrv_baseline_warmup", true)
            put("complication_heart_rate_baseline_mature", false)
            put("complication_heart_rate_baseline_samples", 0)
            put("complication_hrv_baseline_mature", false)
            put("complication_hrv_baseline_samples", 0)
            put("complication_dynamic_candidate_mode", "stale")
            put("complication_dynamic_candidate_priority", 1)
            put("complication_dynamic_candidate_priority_source", "stale")
            put("complication_dynamic_selected_mode", "stale")
            put("complication_dynamic_selected_priority", 1)
            put("complication_dynamic_selected_priority_source", "stale")
            put("complication_dynamic_competing_mode", "stale")
            put("complication_dynamic_competing_priority", 1)
            put("complication_dynamic_competing_priority_source", "stale")
            put("complication_dynamic_competing_priority_margin", 1)
        }

        ComplicationInsightBridgeFields.putInto(json, presentation, atMs = 123_000L)

        assertEquals(123_000L, json.getLong("complication_at_ms"))
        assertEquals("hrv_suppressed", json.getString("complication_mode"))
        assertEquals(ComplicationInsightEvent.signature(presentation), json.getString("complication_signature"))
        assertEquals("HRV very low", json.getString("complication_title"))
        assertEquals("HRV 16!", json.getString("complication_short_text"))
        assertEquals("HRV 16", json.getString("complication_detail_text"))
        assertEquals(
            listOf("HRV very low", "HRV 16"),
            json.getJSONArray("complication_visible_lines").toStringList()
        )
        assertEquals(2, json.getInt("complication_visible_line_count"))
        assertEquals(84.0, json.getDouble("complication_range_value"), 0.001)
        assertTrue(json.getBoolean("complication_warning"))
        assertEquals(listOf("HRV 16", "-68% base"), json.getJSONArray("complication_evidence").toStringList())
        assertFalse(json.has("complication_hr_hrv_signal_skew_ms"))
        assertFalse(json.has("complication_hr_hrv_signal_aligned"))
        assertFalse(json.has("complication_hr_hrv_signal_max_skew_ms"))
        assertFalse(json.has("complication_hr_hrv_baseline_warmup"))
        assertFalse(json.has("complication_heart_rate_baseline_mature"))
        assertFalse(json.has("complication_heart_rate_baseline_samples"))
        assertFalse(json.has("complication_hrv_baseline_mature"))
        assertFalse(json.has("complication_hrv_baseline_samples"))
        assertFalse(json.has("complication_dynamic_candidate_mode"))
        assertFalse(json.has("complication_dynamic_selected_mode"))
        assertFalse(json.has("complication_dynamic_competing_mode"))
    }

    @Test
    fun bridgeFieldsExposeAndClearDynamicArbitrationForCompanionFeedback() {
        val presentation = ClawHarkPresentation(
            mode = "heart_rate_attention",
            title = "HR 101",
            shortText = "HR 101",
            detailText = "Heart rate up\nNotice the context.",
            rangeValue = 64f,
            warning = false,
            evidence = listOf("HR 101")
        )
        val selected = DynamicFaceState(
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
        val competitor = DynamicFaceState(
            mode = "agent_weather",
            priority = 78,
            largeText = "RAIN",
            headline = "Rain soon",
            message = "Take umbrella.",
            accentColor = 0xFF7EC8FF.toInt(),
            backgroundColor = 0xFF03111C.toInt(),
            metricScale = 1.02f,
            evidence = listOf("Agent weather"),
            prioritySource = "agent"
        )
        val json = JSONObject()

        ComplicationInsightBridgeFields.putInto(
            json = json,
            presentation = presentation,
            atMs = 123_000L,
            candidateDynamicState = selected,
            selectedDynamicState = selected,
            competingDynamicState = competitor
        )

        assertEquals("heart_rate_attention", json.getString("complication_dynamic_candidate_mode"))
        assertEquals(64, json.getInt("complication_dynamic_candidate_priority"))
        assertEquals("local", json.getString("complication_dynamic_candidate_priority_source"))
        assertEquals("heart_rate_attention", json.getString("complication_dynamic_selected_mode"))
        assertEquals(64, json.getInt("complication_dynamic_selected_priority"))
        assertEquals("local", json.getString("complication_dynamic_selected_priority_source"))
        assertEquals("agent_weather", json.getString("complication_dynamic_competing_mode"))
        assertEquals(78, json.getInt("complication_dynamic_competing_priority"))
        assertEquals("agent", json.getString("complication_dynamic_competing_priority_source"))
        assertEquals(14, json.getInt("complication_dynamic_competing_priority_margin"))

        ComplicationInsightBridgeFields.putInto(json, presentation, atMs = 124_000L)

        assertFalse(json.has("complication_dynamic_candidate_mode"))
        assertFalse(json.has("complication_dynamic_candidate_priority"))
        assertFalse(json.has("complication_dynamic_selected_mode"))
        assertFalse(json.has("complication_dynamic_selected_priority"))
        assertFalse(json.has("complication_dynamic_competing_mode"))
        assertFalse(json.has("complication_dynamic_competing_priority"))
        assertFalse(json.has("complication_dynamic_competing_priority_margin"))
    }

    @Test
    fun eventAuditsRecentHrvDropComplicationForDrive() {
        val nowMs = 100_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            uploadFields = StatusUploadFields(
                uploadsSucceeded = 4
            ),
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
        val presentation = WatchFaceStatusPresentation.select(
            status = status,
            payload = AgentFacePayload.EMPTY,
            nowMs = nowMs
        )
        val event = ComplicationInsightEvent.toJson(
            presentation = presentation,
            status = status,
            nowMs = nowMs,
            triggerEvent = "health-latest-updated"
        )

        assertEquals("hrv_recent_drop", event.getString("complication_mode"))
        assertEquals("HRV 45", event.getString("complication_title"))
        assertEquals("HRV 45", event.getString("complication_short_text"))
        assertTrue(event.getBoolean("complication_warning"))
        assertEquals(
            listOf("HRV 45", "HRV dropped", "HRV 45 (-55% vs 5m)", "HRV 5m 100"),
            event.getJSONArray("complication_visible_lines").toStringList()
        )
        assertEquals(4, event.getInt("complication_visible_line_count"))
        assertEquals(
            listOf("HRV 45 (-55% vs 5m)", "HRV 5m 100", "HRV q 90%"),
            event.getJSONArray("complication_evidence").toStringList()
        )
        assertEquals(76.857, event.getDouble("complication_range_value"), 0.001)
        assertTrue(event.getBoolean("hrv_fresh"))
        assertEquals(45.0, event.getDouble("hrv_rmssd_ms"), 0.001)
        assertEquals("sensor_type_heart_beat", event.getString("hrv_source"))
        assertEquals(55.0, event.getDouble("hrv_recent_drop_pct"), 0.001)
        assertEquals(100.0, event.getDouble("hrv_recent_drop_reference_ms"), 0.001)
        assertTrue(event.getJSONArray("stress_signal").toStringList().contains("rmssd_recent_drop=55pct"))
    }

    @Test
    fun bridgeFieldsExposeStressWatchfaceVisibleLinesForDriveAudit() {
        val nowMs = 100_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 104.0,
                heartRateAtMs = 99_000L,
                heartRateBaselineBpm = 72.0,
                heartRateAvg1mBpm = 101.0,
                heartRateSamples1m = 3
            ),
            hrvFields = StatusHrvFields(
                hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
                hrvRmssdMs = 22.0,
                hrvAtMs = 99_000L,
                hrvQuality = 0.86,
                hrvSdnnMs = 24.0,
                hrvPnn50Pct = 4.0,
                hrvBaselineRmssdMs = 55.0,
                hrvAvg5mMs = 26.0,
                hrvSamples5m = 8
            ),
            stressFields = StatusStressFields(
                stressScore = 84,
                stressLevel = "high",
                stressConfidence = 0.86,
                stressDisplayable = true,
                stressAtMs = 99_000L,
                stressHeartRateScore = 82.0,
                stressHrvScore = 96.0,
                stressHeartRateWeight = 0.34,
                stressHrvWeight = 0.54,
                stressDrivers = listOf(
                                "hr_above_baseline_32bpm",
                                "hrv_below_baseline_60pct"
                            )
            )
        )
        val presentation = WatchFaceStatusPresentation.select(
            status = status,
            payload = AgentFacePayload.EMPTY,
            nowMs = nowMs
        )

        val event = ComplicationInsightEvent.toJson(
            presentation = presentation,
            status = status,
            nowMs = nowMs,
            triggerEvent = "health-latest-updated"
        )

        assertEquals("stress_high", event.getString("complication_mode"))
        assertEquals(
            listOf(
                "STR 84",
                "HRV stress likely 86%",
                "HRV 22 -60% | HR 104 +32",
                "Reduce load, breathe slowly"
            ),
            event.getJSONArray("complication_visible_lines").toStringList()
        )
        assertEquals(4, event.getInt("complication_visible_line_count"))
        val evidence = event.getJSONArray("complication_evidence").toStringList()
        assertTrue(evidence.contains("HR 104 (+32 vs base)"))
        assertTrue(evidence.contains("HR 1m 101"))
        assertTrue(evidence.contains("HRV 22 (-60%)"))
        assertTrue(evidence.contains("HRV q 86%"))
        assertTrue(evidence.contains("HRV SDNN 24"))
        assertTrue(evidence.contains("HRV pNN50 4%"))
        assertTrue(evidence.contains("HRV 5m 26"))
        assertTrue(evidence.size > event.getInt("complication_visible_line_count"))
    }

    @Test
    fun bridgeFieldsExposeElevatedStressVisibleLinesForDriveAudit() {
        val nowMs = 100_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 94.0,
                heartRateAtMs = 99_000L,
                heartRateBaselineBpm = 72.0
            ),
            hrvFields = StatusHrvFields(
                hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
                hrvRmssdMs = 42.0,
                hrvAtMs = 99_000L,
                hrvQuality = 0.90,
                hrvBaselineRmssdMs = 54.0,
                hrvBaselineSamples = 8
            ),
            stressFields = StatusStressFields(
                stressScore = 64,
                stressLevel = "elevated",
                stressConfidence = 0.72,
                stressDisplayable = true,
                stressAtMs = 99_000L,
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
        val presentation = WatchFaceStatusPresentation.select(
            status = status,
            payload = AgentFacePayload.EMPTY,
            nowMs = nowMs
        )

        val event = ComplicationInsightEvent.toJson(
            presentation = presentation,
            status = status,
            nowMs = nowMs,
            triggerEvent = "health-latest-updated"
        )

        assertEquals("stress_elevated", event.getString("complication_mode"))
        assertEquals(64.0, event.getDouble("complication_range_value"), 0.001)
        assertFalse(event.getBoolean("complication_warning"))
        assertEquals(
            listOf(
                "STR 64",
                "HRV stress rising 72%",
                "HRV 42 -22% | HR 94 +22",
                "Reduce load, breathe slowly"
            ),
            event.getJSONArray("complication_visible_lines").toStringList()
        )
        assertEquals(4, event.getInt("complication_visible_line_count"))
        val evidence = event.getJSONArray("complication_evidence").toStringList()
        assertTrue(evidence.contains("Stress 64 elevated"))
        assertTrue(evidence.contains("Conf 72%"))
        assertTrue(evidence.contains("HRV 42 (-22%)"))
        assertTrue(evidence.contains("HR 94 (+22 vs base)"))
        assertEquals(64, event.getInt("stress_score"))
        assertTrue(event.getBoolean("stress_displayable"))
    }

    @Test
    fun bridgeFieldsExposeHighScoreMixedStressVisibleLinesForDriveAudit() {
        val nowMs = 100_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 108.0,
                heartRateAtMs = 99_000L,
                heartRateBaselineBpm = 70.0
            ),
            hrvFields = StatusHrvFields(
                hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
                hrvRmssdMs = 58.0,
                hrvAtMs = 99_000L,
                hrvQuality = 0.9,
                hrvBaselineRmssdMs = 54.0,
                hrvBaselineSamples = 8
            ),
            stressFields = StatusStressFields(
                stressScore = 76,
                stressLevel = "high",
                stressConfidence = 0.64,
                stressDisplayable = true,
                stressAtMs = 99_000L,
                stressHeartRateScore = 92.0,
                stressHrvScore = 32.0,
                stressSignalAlignment = "mixed_hr_high",
                stressSignalConfidenceAdjustment = -0.08,
                stressDrivers = listOf(
                                "hr_above_baseline_38bpm",
                                "stress_signals_mixed_hr_high"
                            )
            )
        )
        val presentation = WatchFaceStatusPresentation.select(
            status = status,
            payload = AgentFacePayload.EMPTY,
            nowMs = nowMs
        )

        val event = ComplicationInsightEvent.toJson(
            presentation = presentation,
            status = status,
            nowMs = nowMs,
            triggerEvent = "health-latest-updated"
        )

        assertEquals("stress_mixed_hr_high", event.getString("complication_mode"))
        assertTrue(event.getBoolean("complication_warning"))
        assertEquals(
            listOf(
                "HR MIX",
                "HR up, HRV calm 64% HR mix",
                "HR 108 +38 | HRV 58 +7%",
                "Check context before stress"
            ),
            event.getJSONArray("complication_visible_lines").toStringList()
        )
        assertEquals(4, event.getInt("complication_visible_line_count"))
        assertTrue(event.getJSONArray("complication_evidence").toStringList().contains("HR 108 (+38 vs base)"))
        assertTrue(event.getJSONArray("complication_evidence").toStringList().contains("HRV 58 (+7%)"))
    }

    @Test
    fun eventAuditsDirectStatusStressEvidenceInDriverOrder() {
        val nowMs = 100_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            uploadFields = StatusUploadFields(
                uploadsSucceeded = 20
            ),
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 104.0,
                heartRateAtMs = 99_000L,
                heartRateSource = "health_services_measure",
                heartRateBaselineBpm = 72.0
            ),
            hrvFields = StatusHrvFields(
                hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
                hrvRmssdMs = 22.0,
                hrvAtMs = 99_000L,
                hrvQuality = 0.86,
                hrvBaselineRmssdMs = 55.0,
                hrvAvg5mMs = 26.0,
                hrvTrendMsPerMin = -3.0,
                hrvSamples5m = 8
            ),
            stressFields = StatusStressFields(
                stressScore = 84,
                stressLevel = "high",
                stressConfidence = 0.86,
                stressDisplayable = true,
                stressShortText = "STR 84!",
                stressAtMs = 99_000L,
                stressHeartRateScore = 82.0,
                stressHrvScore = 96.0,
                stressHeartRateWeight = 0.34,
                stressHrvWeight = 0.54,
                stressDrivers = listOf(
                                "hr_above_baseline_32bpm",
                                "hrv_below_baseline_60pct"
                            )
            )
        )

        val event = ComplicationInsightEvent.toJson(
            presentation = status.toPresentation(nowMs),
            status = status,
            nowMs = nowMs,
            triggerEvent = "periodic-status"
        )

        assertEquals("stress", event.getString("complication_mode"))
        assertEquals(
            listOf(
                "STR 84!",
                "conf 86%",
                "HRV 22 (-60%)",
                "HRV q 86%",
                "HRV 5m 26",
                "HRV -3/min",
                "HR 104 (+32 vs base)"
            ),
            event.getJSONArray("complication_evidence").toStringList()
        )
        assertTrue(
            event.getString("complication_detail_text")
                .indexOf("HRV 22 (-60%)") <
                event.getString("complication_detail_text").indexOf("HR 104 (+32 vs base)")
        )
    }

    @Test
    fun eventAuditsRecentHeartRateRiseComplicationForDrive() {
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
        val presentation = status.toPresentation(nowMs)

        val event = ComplicationInsightEvent.toJson(
            presentation = presentation,
            status = status,
            nowMs = nowMs,
            triggerEvent = "periodic-status"
        )

        assertEquals("heart_rate_rising", event.getString("complication_mode"))
        assertEquals("HR rising", event.getString("complication_title"))
        assertEquals("HR 96", event.getString("complication_short_text"))
        assertEquals(
            "HR 96 (+28 vs 5m) · 1m 94 · 5m 68",
            event.getString("complication_detail_text")
        )
        assertTrue(event.getBoolean("complication_warning"))
        assertEquals(
            listOf("HR 96 (+28 vs 5m)", "1m 94", "5m 68"),
            event.getJSONArray("complication_evidence").toStringList()
        )
        assertTrue(event.getBoolean("heart_rate_fresh"))
        assertEquals(96.0, event.getDouble("heart_rate_bpm"), 0.001)
        assertEquals(28.0, event.getDouble("heart_rate_recent_rise_bpm"), 0.001)
        assertEquals(68.0, event.getDouble("heart_rate_recent_rise_reference_bpm"), 0.001)
        assertTrue(event.getJSONArray("stress_signal").toStringList().contains("hr_recent_rise=28bpm"))
    }

    @Test
    fun eventAuditsCombinedRecentStrainComplicationForDrive() {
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
        val presentation = WatchFaceStatusPresentation.select(
            status = status,
            payload = AgentFacePayload.EMPTY,
            nowMs = nowMs
        )

        val event = ComplicationInsightEvent.toJson(
            presentation = presentation,
            status = status,
            nowMs = nowMs,
            triggerEvent = "health-refresh"
        )

        assertEquals("hr_hrv_strain", event.getString("complication_mode"))
        assertEquals("STRAIN", event.getString("complication_title"))
        assertEquals("STRAIN", event.getString("complication_short_text"))
        assertEquals(
            "HR up + HRV down\nHR 96 (+28 vs 5m)\nHRV 42 (-50% vs 5m)\nHR 5m 68",
            event.getString("complication_detail_text")
        )
        assertEquals(
            listOf(
                "STRAIN",
                "HR up + HRV down",
                "HR 96 (+28 vs 5m)",
                "HRV 42 (-50% vs 5m)"
            ),
            event.getJSONArray("complication_visible_lines").toStringList()
        )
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
            event.getJSONArray("complication_evidence").toStringList()
        )
        assertFalse(event.getBoolean("complication_warning"))
        assertTrue(event.getDouble("complication_range_value") > 70.0)
        assertEquals(0L, event.getLong("complication_hr_hrv_signal_skew_ms"))
        assertTrue(event.getBoolean("complication_hr_hrv_signal_aligned"))
        assertEquals(45_000L, event.getLong("complication_hr_hrv_signal_max_skew_ms"))
        assertTrue(event.getBoolean("complication_hr_hrv_baseline_warmup"))
        assertFalse(event.getBoolean("complication_heart_rate_baseline_mature"))
        assertEquals(0, event.getInt("complication_heart_rate_baseline_samples"))
        assertFalse(event.getBoolean("complication_hrv_baseline_mature"))
        assertEquals(0, event.getInt("complication_hrv_baseline_samples"))
        assertEquals(28.0, event.getDouble("heart_rate_recent_rise_bpm"), 0.001)
        assertEquals(68.0, event.getDouble("heart_rate_recent_rise_reference_bpm"), 0.001)
        assertEquals(50.0, event.getDouble("hrv_recent_drop_pct"), 0.001)
        assertEquals(84.0, event.getDouble("hrv_recent_drop_reference_ms"), 0.001)
        val stressSignal = event.getJSONArray("stress_signal").toStringList()
        assertTrue(stressSignal.contains("hr_recent_rise=28bpm"))
        assertTrue(stressSignal.contains("rmssd_recent_drop=50pct"))
    }

    @Test
    fun eventIncludesAgentFacePayloadForDriveAudit() {
        val nowMs = 100_000L
        val payload = AgentFacePayload(
            headline = "Leave in ten",
            message = "Rain starts near departure.",
            mode = "weather",
            priority = "high",
            updatedAtMs = 90_000L,
            expiresAtMs = 130_000L,
            watchFaceLines = listOf(
                "Leave in ten",
                "Rain near departure",
                "Take umbrella",
                "Train 07:42"
            ),
            items = listOf(AgentFaceItem("Take umbrella", "weather")),
            dynamicContext = AgentFaceDynamicContext(
                mode = "weather",
                headline = "Rain near departure",
                takeover = false,
                evidence = listOf("Rain 07:35")
            )
        )
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(recording = true, pendingChunks = 0),
            payload = payload,
            nowMs = nowMs
        )

        val event = ComplicationInsightEvent.toJson(
            presentation = presentation,
            status = ClawHarkStatus(recording = true, pendingChunks = 0),
            payload = payload,
            nowMs = nowMs,
            triggerEvent = "periodic-status"
        )

        assertEquals("agent_drive", event.getString("complication_mode"))
        assertEquals("Leave in ten", event.getString("complication_title"))
        assertTrue(event.getBoolean("agent_face_drive_backed"))
        assertFalse(event.getBoolean("agent_face_expired"))
        assertEquals("weather", event.getString("agent_face_mode"))
        assertEquals("high", event.getString("agent_face_priority"))
        assertEquals("Leave in ten", event.getString("agent_face_headline"))
        assertEquals("Rain starts near departure.", event.getString("agent_face_message"))
        assertEquals(90_000L, event.getLong("agent_face_updated_at_ms"))
        assertEquals(10_000L, event.getLong("agent_face_age_ms"))
        assertEquals(130_000L, event.getLong("agent_face_expires_at_ms"))
        assertEquals(
            listOf("Leave in ten", "Rain near departure", "Take umbrella", "Train 07:42"),
            event.getJSONArray("agent_face_watchface_lines").toStringList()
        )
        assertFalse(event.has("agent_face_items"))
        assertEquals(1, event.getInt("agent_face_item_count"))
        assertEquals("weather", event.getString("agent_face_dynamic_context_mode"))
        assertFalse(event.getBoolean("agent_face_dynamic_context_takeover"))
        assertFalse(event.has("agent_face_dynamic_context_evidence"))
        assertEquals(1, event.getInt("agent_face_dynamic_context_evidence_count"))
        assertTrue(event.getBoolean("complication_payload_compacted"))
        assertEquals(AgentFaceRowPayloadCompaction.VERSION, event.getInt("complication_payload_compaction_version"))
        val omittedSources = event.getJSONArray("complication_payload_omitted_sources").toStringList()
        assertTrue(omittedSources.contains("agent_face_items"))
        assertTrue(omittedSources.contains("agent_face_dynamic_context_evidence"))
        assertTrue(omittedSources.contains("watchface_decision_trace_evidence"))
    }

    @Test
    fun eventIncludesFreshMovementDeltasFromStatusBridge() {
        val nowMs = 100_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            uploadFields = StatusUploadFields(
                uploadsSucceeded = 2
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
                stepsDelta = 21.0,
                stepsDeltaWindowMs = 30_000L,
                movementActive = true,
                movementAtMs = 99_000L,
                stepsPerMin = 42.0,
                stepsPerMinAtMs = 99_000L,
                distanceDeltaM = 45.0,
                distanceDeltaWindowMs = 30_000L,
                distanceMPerMin = 90.0,
                distanceMPerMinAtMs = 99_000L,
                activityState = "USER_ACTIVITY_ACTIVE",
                activityAtMs = 99_000L
            )
        )

        val event = ComplicationInsightEvent.toJson(
            presentation = status.toPresentation(nowMs),
            status = status,
            nowMs = nowMs,
            triggerEvent = "periodic-status"
        )

        assertTrue(event.getBoolean("movement_fresh"))
        assertTrue(event.getBoolean("movement_active"))
        assertEquals(99_000L, event.getLong("movement_at_ms"))
        assertTrue(event.getBoolean("daily_metrics_available"))
        assertTrue(event.getBoolean("passive_activity_available"))
        assertEquals(8_421.0, event.getDouble("steps_daily"), 0.001)
        assertEquals(98_000L, event.getLong("steps_daily_at_ms"))
        assertEquals(1_240.0, event.getDouble("calories_daily"), 0.001)
        assertEquals(98_100L, event.getLong("calories_daily_at_ms"))
        assertEquals(6_200.0, event.getDouble("distance_daily_m"), 0.001)
        assertEquals(98_200L, event.getLong("distance_daily_m_at_ms"))
        assertEquals(42.0, event.getDouble("steps_per_min"), 0.001)
        assertEquals(99_000L, event.getLong("steps_per_min_at_ms"))
        assertEquals(21.0, event.getDouble("steps_delta"), 0.001)
        assertEquals(30_000L, event.getLong("steps_delta_window_ms"))
        assertEquals(90.0, event.getDouble("distance_m_per_min"), 0.001)
        assertEquals(99_000L, event.getLong("distance_m_per_min_at_ms"))
        assertEquals(45.0, event.getDouble("distance_delta_m"), 0.001)
        assertEquals(30_000L, event.getLong("distance_delta_window_ms"))
        assertEquals(
            listOf(
                "movement=active",
                "steps_per_min=42.0",
                "distance_m_per_min=90.0",
                "activity=USER_ACTIVITY_ACTIVE"
            ),
            event.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun eventOmitsIndividuallyStaleMovementRateEvidence() {
        val nowMs = 1_000_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            uploadFields = StatusUploadFields(
                uploadsSucceeded = 2
            ),
            movementFields = StatusMovementFields(
                movementActive = true,
                movementAtMs = nowMs - 1_000L,
                stepsPerMin = 42.0,
                stepsPerMinAtMs = 1_000L,
                stepsDelta = 21.0,
                stepsDeltaWindowMs = 30_000L,
                distanceMPerMin = 90.0,
                distanceMPerMinAtMs = nowMs - 1_000L,
                distanceDeltaM = 45.0,
                distanceDeltaWindowMs = 30_000L
            )
        )

        val event = ComplicationInsightEvent.toJson(
            presentation = status.toPresentation(nowMs),
            status = status,
            nowMs = nowMs,
            triggerEvent = "periodic-status"
        )

        assertTrue(event.getBoolean("movement_fresh"))
        assertFalse(event.has("steps_per_min"))
        assertFalse(event.has("steps_delta"))
        assertEquals(90.0, event.getDouble("distance_m_per_min"), 0.001)
        assertEquals(nowMs - 1_000L, event.getLong("distance_m_per_min_at_ms"))
        assertEquals(45.0, event.getDouble("distance_delta_m"), 0.001)
        assertEquals(
            listOf("movement=active", "distance_m_per_min=90.0"),
            event.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun eventOmitsStaleVitalsAndStressEvidence() {
        val nowMs = 500_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            uploadFields = StatusUploadFields(
                uploadsSucceeded = 2
            ),
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 130.0,
                heartRateAtMs = 1_000L,
                heartRateRejectedBpm = 180.0,
                heartRateRejectedAtMs = 1_000L,
                heartRateRejectedReason = "abrupt_non_exercise_step"
            ),
            hrvFields = StatusHrvFields(
                hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
                hrvRmssdMs = 12.0,
                hrvAtMs = 1_000L,
                hrvRmssdRejectedReason = "low_quality",
                hrvRmssdRejectedAtMs = 1_000L
            ),
            stressFields = StatusStressFields(
                stressScore = 90,
                stressLevel = "high",
                stressConfidence = 0.90,
                stressShortText = "STR 90!",
                stressAtMs = 1_000L,
                stressDrivers = listOf("hr_above_baseline_50bpm")
            )
        )

        val event = ComplicationInsightEvent.toJson(
            presentation = status.toPresentation(nowMs),
            status = status,
            nowMs = nowMs,
            triggerEvent = "periodic-status"
        )

        assertFalse(event.getBoolean("heart_rate_fresh"))
        assertFalse(event.getBoolean("heart_rate_rejected_fresh"))
        assertFalse(event.getBoolean("hrv_fresh"))
        assertFalse(event.getBoolean("hrv_rejected_fresh"))
        assertFalse(event.getBoolean("stress_fresh"))
        assertFalse(event.getBoolean("stress_displayable"))
        assertFalse(event.has("heart_rate_bpm"))
        assertFalse(event.has("heart_rate_rejected_bpm"))
        assertFalse(event.has("hrv_rmssd_ms"))
        assertFalse(event.has("hrv_rmssd_rejected_reason"))
        assertFalse(event.has("stress_score"))
        assertEquals(emptyList<String>(), event.getJSONArray("stress_drivers").toStringList())
        assertEquals(emptyList<String>(), event.getJSONArray("stress_signal").toStringList())
    }

    @Test
    fun eventRespectsExplicitUnavailableStressWithScoreFromStatus() {
        val nowMs = 500_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            uploadFields = StatusUploadFields(
                uploadsSucceeded = 2
            ),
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

        val event = ComplicationInsightEvent.toJson(
            presentation = status.toPresentation(nowMs),
            status = status,
            nowMs = nowMs,
            triggerEvent = "periodic-status"
        )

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
    fun missingQualityHrvDoesNotDriveComplicationButStaysAuditable() {
        val nowMs = 100_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            uploadFields = StatusUploadFields(
                uploadsSucceeded = 2
            ),
            appFields = StatusAppFields(
                wordsToday = 8421
            ),
            hrvFields = StatusHrvFields(
                hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
                hrvRmssdMs = 12.0,
                hrvAtMs = 99_000L,
                hrvQuality = null,
                hrvBaselineRmssdMs = 50.0,
                hrvBaselineSamples = 8
            )
        )
        val presentation = status.toPresentation(nowMs)

        val event = ComplicationInsightEvent.toJson(
            presentation = presentation,
            status = status,
            nowMs = nowMs,
            triggerEvent = "periodic-status"
        )

        assertEquals("words_today", event.getString("complication_mode"))
        assertEquals("Words today", event.getString("complication_title"))
        assertFalse(event.getBoolean("hrv_fresh"))
        assertTrue(event.getBoolean("hrv_available"))
        assertFalse(event.has("hrv_rmssd_ms"))
        assertFalse(event.has("hrv_quality"))
        assertEquals(
            listOf("hrv_q_rejected=missing"),
            event.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun shouldEmitOnFirstThenHoldsBatteryCadenceForSignatureChanges() {
        assertTrue(
            ComplicationInsightEvent.shouldEmit(
                nowMs = 1_000L,
                lastAtMs = 0L,
                currentSignature = "a",
                lastSignature = null,
                force = false,
                intervalMs = 60_000L
            )
        )
        assertFalse(
            ComplicationInsightEvent.shouldEmit(
                nowMs = 2_000L,
                lastAtMs = 1_000L,
                currentSignature = "b",
                lastSignature = "a",
                force = false,
                intervalMs = 60_000L
            )
        )
        assertFalse(
            ComplicationInsightEvent.shouldEmit(
                nowMs = 30_000L,
                lastAtMs = 1_000L,
                currentSignature = "a",
                lastSignature = "a",
                force = false,
                intervalMs = 60_000L
            )
        )
        assertTrue(
            ComplicationInsightEvent.shouldEmit(
                nowMs = 62_000L,
                lastAtMs = 1_000L,
                currentSignature = "a",
                lastSignature = "a",
                force = false,
                intervalMs = 60_000L
            )
        )
        assertTrue(
            ComplicationInsightEvent.shouldEmit(
                nowMs = 62_000L,
                lastAtMs = 1_000L,
                currentSignature = "b",
                lastSignature = "a",
                force = false,
                intervalMs = 60_000L
            )
        )
        assertTrue(
            ComplicationInsightEvent.shouldEmit(
                nowMs = 500L,
                lastAtMs = 62_000L,
                currentSignature = "a",
                lastSignature = "a",
                force = false,
                intervalMs = 60_000L
            )
        )
    }

    @Test
    fun decisionSignatureChangesWhenOnlyRejectedAgentFaceAuditChanges() {
        val presentation = ClawHarkPresentation(
            mode = "agent_drive",
            title = "Bring umbrella",
            shortText = "Bring umbrella",
            detailText = "Rain starts soon\nLeave by 07:40",
            rangeValue = 50f,
            warning = false,
            evidence = listOf("Bring umbrella", "Rain starts soon", "Leave by 07:40")
        )
        val lowSignature = ComplicationInsightEvent.decisionSignature(
            presentation = presentation,
            agentFaceSignature = "agent_face_dynamic_context_effective_priority=10"
        )
        val higherSignature = ComplicationInsightEvent.decisionSignature(
            presentation = presentation,
            agentFaceSignature = "agent_face_dynamic_context_effective_priority=20"
        )

        assertTrue(lowSignature != higherSignature)
        assertFalse(
            ComplicationInsightEvent.shouldEmit(
                nowMs = 2_000L,
                lastAtMs = 1_000L,
                currentSignature = higherSignature,
                lastSignature = lowSignature,
                force = false,
                intervalMs = 60_000L
            )
        )
        assertTrue(
            ComplicationInsightEvent.shouldEmit(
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
    fun decisionSignatureChangesWhenOnlyAgentFeedbackKeyChanges() {
        val presentation = ClawHarkPresentation(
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
            presentationMode = presentation.mode
        )
        val secondAgentFace = AgentFaceAuditFields.decisionSignature(
            payload = payload.copy(feedbackKey = "root-weather-second"),
            nowMs = 100_000L,
            presentationMode = presentation.mode
        )

        val firstSignature = ComplicationInsightEvent.decisionSignature(
            presentation = presentation,
            agentFaceSignature = firstAgentFace
        )
        val secondSignature = ComplicationInsightEvent.decisionSignature(
            presentation = presentation,
            agentFaceSignature = secondAgentFace
        )

        assertTrue(firstAgentFace.contains("agent_face_feedback_key=root-weather-first"))
        assertTrue(secondAgentFace.contains("agent_face_feedback_key=root-weather-second"))
        assertTrue(firstSignature != secondSignature)
        assertFalse(
            ComplicationInsightEvent.shouldEmit(
                nowMs = 2_000L,
                lastAtMs = 1_000L,
                currentSignature = secondSignature,
                lastSignature = firstSignature,
                force = false,
                intervalMs = 60_000L
            )
        )
        assertTrue(
            ComplicationInsightEvent.shouldEmit(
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
    fun decisionSignatureChangesWhenHiddenDynamicCandidateChangesBehindSamePresentation() {
        val presentation = ClawHarkPresentation(
            mode = "health_upload_warning",
            title = "ClawHark health",
            shortText = "HLTH",
            detailText = "Health upload stuck\n3 pending batches",
            rangeValue = 80f,
            warning = true,
            evidence = listOf("Health upload stuck")
        )
        val weather = DynamicFaceState(
            mode = "agent_weather",
            priority = 78,
            largeText = "RAIN",
            headline = "Rain soon",
            message = "Take umbrella.",
            accentColor = 0xFF7EC8FF.toInt(),
            backgroundColor = 0xFF03111C.toInt(),
            metricScale = 1.02f,
            evidence = listOf("Rain starts soon"),
            prioritySource = "agent"
        )
        val commute = weather.copy(
            mode = "agent_commute",
            priority = 90,
            largeText = "LEAVE",
            headline = "Leave now",
            message = "Use platform 2."
        )
        val weatherSignature = ComplicationInsightEvent.decisionSignature(
            presentation = presentation,
            candidateDynamicState = weather,
            selectedDynamicState = null
        )
        val commuteSignature = ComplicationInsightEvent.decisionSignature(
            presentation = presentation,
            candidateDynamicState = commute,
            selectedDynamicState = null
        )
        val visibleOnlySignature = ComplicationInsightEvent.signature(presentation)

        assertTrue(weatherSignature != visibleOnlySignature)
        assertTrue(weatherSignature != commuteSignature)
        assertFalse(
            ComplicationInsightEvent.shouldEmit(
                nowMs = 2_000L,
                lastAtMs = 1_000L,
                currentSignature = commuteSignature,
                lastSignature = weatherSignature,
                force = false,
                intervalMs = 60_000L
            )
        )
        assertTrue(
            ComplicationInsightEvent.shouldEmit(
                nowMs = 62_000L,
                lastAtMs = 1_000L,
                currentSignature = commuteSignature,
                lastSignature = weatherSignature,
                force = false,
                intervalMs = 60_000L
            )
        )
    }

    private fun JSONArray.toStringList(): List<String> {
        return buildList {
            for (i in 0 until length()) add(getString(i))
        }
    }
}
