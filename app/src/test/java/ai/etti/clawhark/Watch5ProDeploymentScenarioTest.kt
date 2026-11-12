package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Watch5ProDeploymentScenarioTest {
    @Test
    fun watch5ProDriveCenterIgnoresHighDrainButAuditKeepsSamsungAndDrainFields() {
        val status = watch5ProStatus(
            latestHealth = HealthMetricsLatest(
                heartRateAvailable = true,
                heartRateSource = SAMSUNG_HEALTH_SENSOR_HEART_RATE_SOURCE,
                heartRateBpm = 78.0,
                heartRateAtMs = 99_000L,
                heartRateSampleQuality = "accepted",
                hrvAvailable = true,
                hrvSource = SAMSUNG_HEALTH_SENSOR_HRV_SOURCE,
                hrvRmssdMs = 42.0,
                hrvAtMs = 99_000L,
                hrvQuality = 0.91,
                hrvSampleQuality = "accepted",
                healthCapabilitiesAtMs = 98_000L,
                samsungHealthSensorTrackerTypes = listOf("HEART_RATE_CONTINUOUS"),
                samsungHealthSensorStartedTrackerTypes = listOf("HEART_RATE_CONTINUOUS"),
                samsungHealthSensorSdkAvailable = true,
                samsungHealthPlatformConnected = true,
                samsungHeartRateIbiSupported = true,
                samsungHeartRateTrackerStarted = true,
                samsungPpgContinuousSupported = false,
                samsungEdaContinuousSupported = false,
                samsungEdaTrackerStarted = false,
                samsungMfBiaOnDemandSupported = false,
                status = "tracking"
            ),
            runtime = watchRuntime(
                batteryLevel = 56,
                batteryDrainPercentPerHour = 16.0
            )
        )
        val payload = AgentFacePayload(
            headline = "Start focus",
            message = "Clear one small admin item.",
            updatedAtMs = 90_000L,
            watchFaceLines = listOf(
                "Start focus",
                "Clear admin item",
                "Send one reply",
                "Then stand up"
            )
        )

        val decision = WatchFaceDecisionSelector.select(status, payload, nowMs = 100_000L)
        val audit = JSONObject().apply {
            HealthEvidenceEventFields.putInto(this, status, nowMs = 100_000L)
        }

        assertNull(decision.dynamicCandidate)
        assertNull(decision.selectedDynamicFace)
        assertEquals("agent_drive", decision.presentation.mode)
        assertEquals(
            listOf("Start focus", "Clear admin item", "Send one reply", "Then stand up"),
            WatchFaceCenterText.lines(decision.presentation)
        )
        assertTrue(audit.getBoolean("samsung_health_sensor_sdk_available"))
        assertTrue(audit.getBoolean("samsung_health_platform_connected"))
        assertEquals(
            listOf("HEART_RATE_CONTINUOUS"),
            audit.getJSONArray("samsung_health_sensor_tracker_types").toStringList()
        )
        assertTrue(audit.getBoolean("samsung_heart_rate_ibi_supported"))
        assertTrue(audit.getBoolean("samsung_heart_rate_tracker_started"))
        assertEquals(16.0, audit.getDouble("battery_drain_percent_per_hour"), 0.001)
    }

    @Test
    fun watch5ProHourlyRootPriorityWithoutDynamicContextStaysLearnableWhileHighDrainIsAuditOnly() {
        val status = watch5ProStatus(
            latestHealth = HealthMetricsLatest(
                heartRateAvailable = true,
                heartRateSource = SAMSUNG_HEALTH_SENSOR_HEART_RATE_SOURCE,
                heartRateBpm = 76.0,
                heartRateAtMs = 8_399_000L,
                heartRateSampleQuality = "accepted",
                hrvAvailable = true,
                hrvSource = SAMSUNG_HEALTH_SENSOR_HRV_SOURCE,
                hrvRmssdMs = 48.0,
                hrvAtMs = 8_399_000L,
                hrvQuality = 0.93,
                hrvSampleQuality = "accepted",
                healthCapabilitiesAtMs = 8_398_000L,
                samsungHealthSensorTrackerTypes = listOf("HEART_RATE_CONTINUOUS"),
                samsungHealthSensorStartedTrackerTypes = listOf("HEART_RATE_CONTINUOUS"),
                samsungHealthSensorSdkAvailable = true,
                samsungHealthPlatformConnected = true,
                samsungHeartRateIbiSupported = true,
                samsungHeartRateTrackerStarted = true,
                status = "tracking"
            ),
            runtime = watchRuntime(
                batteryLevel = 56,
                batteryDrainPercentPerHour = 16.0
            )
        )
        val payload = AgentFacePayload(
            headline = "Focus block",
            message = "Choose the next concrete action.",
            priority = "80",
            priorityFreshForMs = 2 * 60 * 60 * 1000L,
            priorityDecayPerHour = 6.0,
            priorityReason = "Hourly planning item still relevant",
            feedbackKey = "hourly-focus-root",
            updatedAtMs = 0L,
            watchFaceLines = listOf(
                "Focus block",
                "Choose next action",
                "Send one reply",
                "Then stand up"
            )
        )

        val decision = WatchFaceDecisionSelector.select(status, payload, nowMs = 8_400_000L)
        val event = DynamicFaceEvent.toJson(
            state = decision.dynamicCandidate,
            status = status,
            payload = payload,
            nowMs = 8_400_000L,
            triggerEvent = "watch5-predeploy",
            presentation = decision.presentation,
            competingDynamicState = decision.competingDynamicCandidate
        )
        val complication = ComplicationInsightEvent.toJson(
            presentation = decision.presentation,
            status = status,
            payload = payload,
            nowMs = 8_400_000L,
            triggerEvent = "watch5-predeploy",
            candidateDynamicState = decision.dynamicCandidate,
            selectedDynamicState = decision.selectedDynamicFace,
            competingDynamicState = decision.competingDynamicCandidate
        )

        assertNull(decision.dynamicCandidate)
        assertNull(decision.selectedDynamicFace)
        assertEquals("agent_drive", decision.presentation.mode)
        assertEquals(78f, decision.presentation.rangeValue, 0.001f)
        assertTrue(decision.presentation.warning)
        assertEquals(
            listOf("Focus block", "Choose next action", "Send one reply", "Then stand up"),
            WatchFaceCenterText.lines(decision.presentation)
        )
        assertEquals("normal", event.getString("dynamic_face_mode"))
        assertEquals(80, event.getInt("agent_face_priority_base"))
        assertEquals(78, event.getInt("agent_face_effective_priority"))
        assertEquals(8_400_000L, event.getLong("agent_face_priority_age_ms"))
        assertEquals(2 * 60 * 60 * 1000L, event.getLong("agent_face_priority_fresh_for_ms"))
        assertEquals(6.0, event.getDouble("agent_face_priority_decay_per_hour"), 0.001)
        assertEquals("Hourly planning item still relevant", event.getString("agent_face_priority_reason"))
        assertEquals("hourly-focus-root", event.getString("agent_face_feedback_key"))
        assertFalse(event.getBoolean("agent_face_priority_selection_candidate"))
        assertTrue(event.getBoolean("agent_face_priority_selection_selected"))
        assertEquals("selected_drive", event.getString("agent_face_priority_selection_reason"))
        assertEquals("selected_drive", event.getString("agent_face_priority_selection_outcome"))
        assertEquals("agent_drive", event.getString("agent_face_priority_selection_mode"))
        assertEquals(4, event.getInt("agent_face_priority_selection_visible_line_count"))
        assertEquals(3, event.getInt("agent_face_priority_selection_min_visible_lines"))
        assertFalse(event.has("agent_face_priority_selection_margin"))
        assertEquals(78f, complication.getDouble("complication_range_value").toFloat(), 0.001f)
        assertEquals("Hourly planning item still relevant", complication.getString("agent_face_priority_reason"))
        assertEquals("hourly-focus-root", complication.getString("agent_face_feedback_key"))
        assertEquals("selected_drive", complication.getString("agent_face_priority_selection_outcome"))
        assertTrue(event.getBoolean("samsung_heart_rate_ibi_supported"))
        assertTrue(event.getBoolean("samsung_heart_rate_tracker_started"))
    }

    @Test
    fun watch5ProNormalRootPriorityBeatsMildLocalHrAndStaysLearnable() {
        val status = watch5ProStatus(
            latestHealth = HealthMetricsLatest(
                heartRateAvailable = true,
                heartRateSource = SAMSUNG_HEALTH_SENSOR_HEART_RATE_SOURCE,
                heartRateBpm = 101.0,
                heartRateAtMs = 99_000L,
                heartRateSampleQuality = "accepted",
                hrvAvailable = true,
                hrvSource = SAMSUNG_HEALTH_SENSOR_HRV_SOURCE,
                hrvRmssdMs = 48.0,
                hrvAtMs = 99_000L,
                hrvQuality = 0.93,
                hrvSampleQuality = "accepted",
                healthCapabilitiesAtMs = 98_000L,
                samsungHealthSensorTrackerTypes = listOf("HEART_RATE_CONTINUOUS"),
                samsungHealthSensorStartedTrackerTypes = listOf("HEART_RATE_CONTINUOUS"),
                samsungHealthSensorSdkAvailable = true,
                samsungHealthPlatformConnected = true,
                samsungHeartRateIbiSupported = true,
                samsungHeartRateTrackerStarted = true,
                status = "tracking"
            ),
            runtime = watchRuntime()
        )
        val payload = AgentFacePayload(
            headline = "Focus block",
            message = "Choose the next concrete action.",
            priority = "80",
            priorityReason = "Hourly planning item still relevant",
            feedbackKey = "hourly-focus-root",
            updatedAtMs = 99_000L,
            watchFaceLines = listOf(
                "Focus block",
                "Choose next action",
                "Send one reply",
                "Then stand up"
            )
        )

        val decision = WatchFaceDecisionSelector.select(status, payload, nowMs = 100_000L)
        val event = DynamicFaceEvent.toJson(
            state = decision.dynamicCandidate,
            status = status,
            payload = payload,
            nowMs = 100_000L,
            triggerEvent = "watch5-predeploy",
            presentation = decision.presentation,
            competingDynamicState = decision.competingDynamicCandidate
        )
        val complication = ComplicationInsightEvent.toJson(
            presentation = decision.presentation,
            status = status,
            payload = payload,
            nowMs = 100_000L,
            triggerEvent = "watch5-predeploy",
            candidateDynamicState = decision.dynamicCandidate,
            selectedDynamicState = decision.selectedDynamicFace,
            competingDynamicState = decision.competingDynamicCandidate
        )

        assertEquals("heart_rate_attention", decision.dynamicCandidate!!.mode)
        assertNull(decision.selectedDynamicFace)
        assertEquals("agent_drive", decision.presentation.mode)
        assertEquals("Focus block", decision.presentation.title)
        assertFalse(decision.presentation.detailText.contains("HR 101"))
        assertEquals("normal", event.getString("dynamic_face_mode"))
        assertEquals(80, event.getInt("agent_face_priority_base"))
        assertEquals(80, event.getInt("agent_face_effective_priority"))
        assertEquals(1_000L, event.getLong("agent_face_priority_age_ms"))
        assertEquals("Hourly planning item still relevant", event.getString("agent_face_priority_reason"))
        assertEquals("hourly-focus-root", event.getString("agent_face_feedback_key"))
        assertFalse(event.getBoolean("agent_face_priority_selection_candidate"))
        assertTrue(event.getBoolean("agent_face_priority_selection_selected"))
        assertEquals("selected_drive", event.getString("agent_face_priority_selection_reason"))
        assertEquals("selected_drive", event.getString("agent_face_priority_selection_outcome"))
        assertEquals("agent_drive", event.getString("agent_face_priority_selection_mode"))
        assertEquals(4, event.getInt("agent_face_priority_selection_visible_line_count"))
        assertEquals(3, event.getInt("agent_face_priority_selection_min_visible_lines"))
        assertEquals("heart_rate_attention", event.getString("agent_face_priority_selection_competing_mode"))
        assertEquals(64, event.getInt("agent_face_priority_selection_competing_priority"))
        assertEquals("local", event.getString("agent_face_priority_selection_competing_priority_source"))
        assertFalse(event.getBoolean("agent_face_priority_selection_competing_protected"))
        assertEquals(-16, event.getInt("agent_face_priority_selection_margin"))
        assertEquals("selected_drive", complication.getString("agent_face_priority_selection_reason"))
        assertEquals("selected_drive", complication.getString("agent_face_priority_selection_outcome"))
        assertEquals("heart_rate_attention", complication.getString("agent_face_priority_selection_competing_mode"))
    }

    @Test
    fun watch5ProPriorityMatrixKeepsCompanionAndLocalSignalsAuditable() {
        val lowPriorityPayload = companionDynamicPayload(
            priority = 10,
            priorityReason = "Nice-to-know reminder",
            feedbackKey = "matrix-low"
        )
        val lowPriorityDecision = WatchFaceDecisionSelector.select(
            status = watch5ProStatus(
                latestHealth = samsungLatest(),
                runtime = watchRuntime(batteryDrainPercentPerHour = 18.0)
            ),
            payload = lowPriorityPayload,
            nowMs = 100_000L
        )
        val lowPriorityEvent = DynamicFaceEvent.toJson(
            state = lowPriorityDecision.dynamicCandidate,
            status = watch5ProStatus(samsungLatest(), watchRuntime(batteryDrainPercentPerHour = 18.0)),
            payload = lowPriorityPayload,
            nowMs = 100_000L,
            triggerEvent = "watch5-priority-matrix",
            presentation = lowPriorityDecision.presentation,
            competingDynamicState = lowPriorityDecision.competingDynamicCandidate
        )

        assertNull(lowPriorityDecision.dynamicCandidate)
        assertEquals("agent_drive", lowPriorityDecision.presentation.mode)
        assertEquals("priority_below_takeover_threshold", lowPriorityEvent.getString("agent_face_dynamic_context_selection_reason"))
        assertEquals("not_candidate", lowPriorityEvent.getString("agent_face_dynamic_context_selection_outcome"))
        assertEquals(10, lowPriorityEvent.getInt("agent_face_dynamic_context_effective_priority"))
        assertEquals(25, lowPriorityEvent.getInt("agent_face_dynamic_context_min_takeover_priority"))

        val mildHrStatus = watch5ProStatus(
            latestHealth = samsungLatest(heartRateBpm = 101.0),
            runtime = watchRuntime()
        )
        val priority80Payload = companionDynamicPayload(
            priority = 80,
            priorityReason = "Weather overlaps commute",
            feedbackKey = "matrix-weather-80"
        )
        val priority80Decision = WatchFaceDecisionSelector.select(
            status = mildHrStatus,
            payload = priority80Payload,
            nowMs = 100_000L
        )
        val priority80Event = DynamicFaceEvent.toJson(
            state = priority80Decision.selectedDynamicFace,
            status = mildHrStatus,
            payload = priority80Payload,
            nowMs = 100_000L,
            triggerEvent = "watch5-priority-matrix",
            presentation = priority80Decision.presentation,
            competingDynamicState = priority80Decision.competingDynamicCandidate
        )

        assertEquals("agent_weather", priority80Decision.selectedDynamicFace!!.mode)
        assertEquals("heart_rate_attention", priority80Decision.competingDynamicCandidate!!.mode)
        assertEquals("selected", priority80Event.getString("agent_face_dynamic_context_selection_outcome"))
        assertEquals(-16, priority80Event.getInt("agent_face_dynamic_context_priority_margin"))
        assertEquals("heart_rate_attention", priority80Event.getString("agent_face_dynamic_context_competing_mode"))

        val mildMovementStatus = watch5ProStatus(
            latestHealth = samsungLatest(
                heartRateBpm = 104.0,
                movementActive = true,
                movementAtMs = 99_000L,
                stepsPerMin = 36.0,
                stepsPerMinAtMs = 99_000L
            ),
            runtime = watchRuntime()
        )
        val mildMovementDecision = WatchFaceDecisionSelector.select(
            status = mildMovementStatus,
            payload = priority80Payload,
            nowMs = 100_000L
        )
        val mildMovementEvent = DynamicFaceEvent.toJson(
            state = mildMovementDecision.selectedDynamicFace,
            status = mildMovementStatus,
            payload = priority80Payload,
            nowMs = 100_000L,
            triggerEvent = "watch5-priority-matrix",
            presentation = mildMovementDecision.presentation,
            competingDynamicState = mildMovementDecision.competingDynamicCandidate
        )

        assertEquals("agent_weather", mildMovementDecision.selectedDynamicFace!!.mode)
        assertEquals("movement_hr", mildMovementDecision.competingDynamicCandidate!!.mode)
        assertEquals(64, mildMovementDecision.competingDynamicCandidate!!.priority)
        assertEquals("selected", mildMovementEvent.getString("agent_face_dynamic_context_selection_outcome"))
        assertEquals("movement_hr", mildMovementEvent.getString("agent_face_dynamic_context_competing_mode"))
        assertEquals(-16, mildMovementEvent.getInt("agent_face_dynamic_context_priority_margin"))

        val highHrStatus = watch5ProStatus(
            latestHealth = samsungLatest(heartRateBpm = 110.0),
            runtime = watchRuntime()
        )
        val highHrDecision = WatchFaceDecisionSelector.select(
            status = highHrStatus,
            payload = priority80Payload,
            nowMs = 100_000L
        )
        val highHrEvent = DynamicFaceEvent.toJson(
            state = highHrDecision.dynamicCandidate,
            status = highHrStatus,
            payload = priority80Payload,
            nowMs = 100_000L,
            triggerEvent = "watch5-priority-matrix",
            presentation = highHrDecision.presentation,
            competingDynamicState = highHrDecision.competingDynamicCandidate
        )

        assertEquals("agent_weather", highHrDecision.selectedDynamicFace!!.mode)
        assertEquals("heart_rate_high", highHrDecision.competingDynamicCandidate!!.mode)
        assertEquals("selected", highHrEvent.getString("agent_face_dynamic_context_selection_reason"))
        assertEquals("selected", highHrEvent.getString("agent_face_dynamic_context_selection_outcome"))
        assertEquals(10, highHrEvent.getInt("agent_face_dynamic_context_priority_margin"))
        assertEquals("heart_rate_high", highHrEvent.getString("agent_face_dynamic_context_competing_mode"))

        val protectedStressStatus = watch5ProStatus(
            latestHealth = samsungLatest(
                heartRateBpm = 78.0,
                heartRateBaselineBpm = 70.0,
                hrvRmssdMs = 18.0,
                hrvBaselineRmssdMs = 54.0,
                hrvBaselineSamples = 8,
                stressScore = 76,
                stressConfidence = 0.64,
                stressHrvScore = 92.0,
                stressHeartRateScore = 36.0,
                stressSignalAlignment = "mixed_hrv_high",
                stressSignalConfidenceAdjustment = -0.08,
                stressDrivers = listOf("hrv_below_baseline_67pct", "stress_signals_mixed_hrv_high")
            ),
            runtime = watchRuntime()
        )
        val priority100Payload = companionDynamicPayload(
            priority = 100,
            priorityReason = "Critical commute interruption",
            feedbackKey = "matrix-commute-100",
            mode = "commute"
        )
        val stressAuditDecision = WatchFaceDecisionSelector.select(
            status = protectedStressStatus,
            payload = priority100Payload,
            nowMs = 100_000L
        )
        val stressAuditEvent = DynamicFaceEvent.toJson(
            state = stressAuditDecision.dynamicCandidate,
            status = protectedStressStatus,
            payload = priority100Payload,
            nowMs = 100_000L,
            triggerEvent = "watch5-priority-matrix",
            presentation = stressAuditDecision.presentation,
            competingDynamicState = stressAuditDecision.competingDynamicCandidate
        )

        assertEquals("agent_commute", stressAuditDecision.selectedDynamicFace!!.mode)
        assertEquals("stress_mixed_hrv_high", stressAuditDecision.competingDynamicCandidate!!.mode)
        assertEquals("selected", stressAuditEvent.getString("agent_face_dynamic_context_selection_reason"))
        assertEquals("selected", stressAuditEvent.getString("agent_face_dynamic_context_selection_outcome"))
        assertEquals(-17, stressAuditEvent.getInt("agent_face_dynamic_context_priority_margin"))
        assertEquals("stress_mixed_hrv_high", stressAuditEvent.getString("agent_face_dynamic_context_competing_mode"))
        assertEquals(83, stressAuditEvent.getInt("agent_face_dynamic_context_competing_priority"))
        assertFalse(stressAuditEvent.getBoolean("agent_face_dynamic_context_competing_protected"))

        val lowBatteryMovingStressStatus = watch5ProStatus(
            latestHealth = samsungLatest(
                heartRateBpm = 78.0,
                heartRateBaselineBpm = 70.0,
                hrvRmssdMs = 18.0,
                hrvBaselineRmssdMs = 54.0,
                hrvBaselineSamples = 8,
                stressScore = 76,
                stressConfidence = 0.64,
                stressHrvScore = 92.0,
                stressHeartRateScore = 36.0,
                stressSignalAlignment = "mixed_hrv_high",
                stressSignalConfidenceAdjustment = -0.08,
                stressDrivers = listOf("hrv_below_baseline_67pct", "stress_signals_mixed_hrv_high"),
                movementActive = true,
                movementAtMs = 98_000L,
                stepsPerMin = 38.0,
                stepsPerMinAtMs = 98_000L
            ),
            runtime = watchRuntime(
                batteryLevel = 9,
                batteryDrainPercentPerHour = 18.0
            )
        )
        val lowBatteryMovingStressDecision = WatchFaceDecisionSelector.select(
            status = lowBatteryMovingStressStatus,
            payload = priority100Payload,
            nowMs = 100_000L
        )

        assertEquals("agent_commute", lowBatteryMovingStressDecision.selectedDynamicFace!!.mode)
        assertEquals("agent_commute", lowBatteryMovingStressDecision.presentation.mode)
    }

    @Test
    fun watch5ProRealDayPriorityArbitrationStaysLearnableAcrossLocalCompanionAndSafetySignals() {
        val selectedAtMs = 60 * 60 * 1000L
        val selectedPayload = companionDynamicPayload(
            priority = 80,
            priorityReason = "Hourly weather model still valid",
            feedbackKey = "real-day-weather-selected",
            updatedAtMs = 0L,
            priorityFreshForMs = 2 * 60 * 60 * 1000L,
            priorityDecayPerHour = 6.0
        )
        val selected = watch5DecisionEvent(
            status = watch5ProStatus(
                latestHealth = samsungLatest(heartRateBpm = 101.0, sampleAtMs = selectedAtMs - 1_000L),
                runtime = watchRuntime(batteryDrainPercentPerHour = 18.0)
            ),
            payload = selectedPayload,
            nowMs = selectedAtMs
        )
        val selectedFeedback = priorityFeedbackEvent(
            selected.second,
            target = "dynamic_context",
            feedbackKey = "real-day-weather-selected"
        )

        assertEquals("agent_weather", selected.first.selectedDynamicFace!!.mode)
        assertEquals("heart_rate_attention", selected.first.competingDynamicCandidate!!.mode)
        assertEquals("selected", selected.second.getString("agent_face_dynamic_context_selection_outcome"))
        assertEquals(-16, selected.second.getInt("agent_face_dynamic_context_priority_margin"))
        assertEquals(18.0, selected.second.getDouble("battery_drain_percent_per_hour"), 0.001)
        assertEquals("selected", selectedFeedback.getString("outcome"))
        assertEquals(6.0, selectedFeedback.getDouble("priority_decay_per_hour"), 0.001)
        assertPriorityFeedbackSelfContained(selected.second, selectedFeedback)

        val highHrAtMs = selectedAtMs + 60_000L
        val highHr = watch5DecisionEvent(
            status = watch5ProStatus(
                latestHealth = samsungLatest(heartRateBpm = 110.0, sampleAtMs = highHrAtMs - 1_000L),
                runtime = watchRuntime(batteryDrainPercentPerHour = 18.0)
            ),
            payload = selectedPayload,
            nowMs = highHrAtMs
        )
        val highHrFeedback = priorityFeedbackEvent(
            highHr.second,
            target = "dynamic_context",
            feedbackKey = "real-day-weather-selected"
        )

        assertEquals("agent_weather", highHr.first.selectedDynamicFace!!.mode)
        assertEquals("heart_rate_high", highHr.first.competingDynamicCandidate!!.mode)
        assertEquals("selected", highHr.second.getString("agent_face_dynamic_context_selection_outcome"))
        assertEquals(10, highHr.second.getInt("agent_face_dynamic_context_priority_margin"))
        assertEquals("heart_rate_high", highHrFeedback.getString("competing_mode"))
        assertFalse(highHrFeedback.getBoolean("competing_protected"))
        assertPriorityFeedbackSelfContained(highHr.second, highHrFeedback)

        val agedAtMs = 8_400_000L
        val agedPayload = companionDynamicPayload(
            priority = 80,
            priorityReason = "Morning forecast aged out",
            feedbackKey = "real-day-weather-aged",
            updatedAtMs = 0L
        )
        val aged = watch5DecisionEvent(
            status = watch5ProStatus(
                latestHealth = samsungLatest(heartRateBpm = 101.0, sampleAtMs = agedAtMs - 1_000L),
                runtime = watchRuntime()
            ),
            payload = agedPayload,
            nowMs = agedAtMs
        )
        val agedFeedback = priorityFeedbackEvent(
            aged.second,
            target = "dynamic_context",
            feedbackKey = "real-day-weather-aged"
        )

        assertEquals("agent_weather", aged.first.selectedDynamicFace!!.mode)
        assertEquals(54, aged.second.getInt("agent_face_dynamic_context_effective_priority"))
        assertEquals("selected", aged.second.getString("agent_face_dynamic_context_selection_outcome"))
        assertEquals(10, aged.second.getInt("agent_face_dynamic_context_priority_margin"))
        assertEquals(12.0, agedFeedback.getDouble("priority_decay_per_hour"), 0.001)
        assertPriorityFeedbackSelfContained(aged.second, agedFeedback)

        val bikingAtMs = 9_000_000L
        val bikingPayload = companionDynamicPayload(
            priority = 100,
            priorityReason = "Critical commute context",
            feedbackKey = "real-day-biking-protected",
            mode = "commute",
            updatedAtMs = bikingAtMs - 1_000L
        )
        val biking = watch5DecisionEvent(
            status = watch5ProStatus(
                latestHealth = HealthMetricsLatest(
                    heartRateAvailable = true,
                    heartRateSource = "health_services_passive",
                    heartRateBpm = 118.0,
                    heartRateAtMs = bikingAtMs - 1_000L,
                    heartRateSampleQuality = "accepted",
                    passiveHeartRateAvailable = true,
                    passiveHeartRateAvailabilityAtMs = bikingAtMs - 2_000L,
                    passiveHeartRateAvailabilitySource = "health_services_passive",
                    passiveHeartRateAvailabilityReason = "passive listener active",
                    passiveActivityAvailable = true,
                    passiveActivityAvailabilityAtMs = bikingAtMs - 2_000L,
                    passiveActivityAvailabilitySource = "health_services_passive",
                    passiveActivityAvailabilityReason = "passive listener active",
                    activityState = "USER_ACTIVITY_EXERCISE",
                    exerciseType = "BIKING",
                    activityAtMs = bikingAtMs - 1_000L,
                    healthCapabilitiesAtMs = bikingAtMs - 2_000L,
                    healthServicesPassiveDataTypes = listOf("HeartRate"),
                    status = "tracking"
                ),
                runtime = watchRuntime(batteryDrainPercentPerHour = 18.0)
            ),
            payload = bikingPayload,
            nowMs = bikingAtMs
        )
        val bikingFeedback = priorityFeedbackEvent(
            biking.second,
            target = "dynamic_context",
            feedbackKey = "real-day-biking-protected"
        )

        assertEquals("biking_hr", biking.first.selectedDynamicFace!!.mode)
        assertEquals("lost_to_local", biking.second.getString("agent_face_dynamic_context_selection_outcome"))
        assertTrue(biking.second.getBoolean("agent_face_dynamic_context_competing_protected"))
        assertTrue(biking.second.getBoolean("exercise_fresh"))
        assertEquals("BIKING", biking.second.getString("exercise_type"))
        assertEquals("biking_hr", bikingFeedback.getString("competing_mode"))
        assertTrue(bikingFeedback.getBoolean("competing_protected"))
        assertPriorityFeedbackSelfContained(biking.second, bikingFeedback)

        val stressAtMs = 10_000_000L
        val stressPayload = companionDynamicPayload(
            priority = 100,
            priorityReason = "Critical commute context",
            feedbackKey = "real-day-stress-audit",
            mode = "commute",
            updatedAtMs = stressAtMs - 1_000L
        )
        val stress = watch5DecisionEvent(
            status = watch5ProStatus(
                latestHealth = samsungLatest(
                    heartRateBpm = 78.0,
                    heartRateBaselineBpm = 70.0,
                    hrvRmssdMs = 18.0,
                    hrvBaselineRmssdMs = 54.0,
                    hrvBaselineSamples = 8,
                    stressScore = 76,
                    stressConfidence = 0.64,
                    stressHrvScore = 92.0,
                    stressHeartRateScore = 36.0,
                    stressSignalAlignment = "mixed_hrv_high",
                    stressSignalConfidenceAdjustment = -0.08,
                    stressDrivers = listOf("hrv_below_baseline_67pct", "stress_signals_mixed_hrv_high"),
                    sampleAtMs = stressAtMs - 1_000L
                ),
                runtime = watchRuntime()
            ),
            payload = stressPayload,
            nowMs = stressAtMs
        )
        val stressFeedback = priorityFeedbackEvent(
            stress.second,
            target = "dynamic_context",
            feedbackKey = "real-day-stress-audit"
        )

        assertEquals("agent_commute", stress.first.selectedDynamicFace!!.mode)
        assertEquals("selected", stress.second.getString("agent_face_dynamic_context_selection_outcome"))
        assertEquals(-17, stress.second.getInt("agent_face_dynamic_context_priority_margin"))
        assertFalse(stress.second.getBoolean("agent_face_dynamic_context_competing_protected"))
        assertEquals("stress_mixed_hrv_high", stressFeedback.getString("competing_mode"))
        assertFalse(stressFeedback.getBoolean("competing_protected"))
        assertPriorityFeedbackSelfContained(stress.second, stressFeedback)

        val micAtMs = 11_000_000L
        val micPayload = companionDynamicPayload(
            priority = 100,
            priorityReason = "Critical departure window",
            feedbackKey = "real-day-mic-safety",
            mode = "commute",
            updatedAtMs = micAtMs - 1_000L
        )
        val mic = watch5DecisionEvent(
            status = watch5ProStatus(
                latestHealth = samsungLatest(heartRateBpm = 76.0, sampleAtMs = micAtMs - 1_000L),
                runtime = watchRuntime().copy(
                    micHardwareActive = false,
                    micSessionPresent = true,
                    micSessionActive = false,
                    micSessionObservable = true,
                    micSilencedBySystem = true,
                    lastUnexpected = "Mic stream silent; foreground re-arm needed"
                )
            ),
            payload = micPayload,
            nowMs = micAtMs
        )
        val micFeedback = priorityFeedbackEvent(
            mic.second,
            target = "dynamic_context",
            feedbackKey = "real-day-mic-safety"
        )

        assertEquals("agent_commute", mic.first.dynamicCandidate!!.mode)
        assertNull(mic.first.selectedDynamicFace)
        assertEquals("mic_rearm_required", mic.first.presentation.mode)
        assertEquals("preempted", mic.second.getString("agent_face_dynamic_context_selection_outcome"))
        assertEquals("mic_rearm_required", mic.second.getString("agent_face_dynamic_context_competing_mode"))
        assertEquals("safety", mic.second.getString("agent_face_dynamic_context_competing_priority_source"))
        assertEquals("preempted", micFeedback.getString("outcome"))
        assertEquals("mic_rearm_required", micFeedback.getString("competing_mode"))
        assertEquals("safety", micFeedback.getString("competing_priority_source"))
        assertTrue(micFeedback.getBoolean("competing_protected"))
        assertPriorityFeedbackSelfContained(mic.second, micFeedback)

        val feedbackEvents = listOf(
            selectedFeedback,
            highHrFeedback,
            agedFeedback,
            bikingFeedback,
            stressFeedback,
            micFeedback
        )
        assertTrue(feedbackEvents.any { it.getString("outcome") == "selected" })
        assertTrue(feedbackEvents.any { it.getString("outcome") == "lost_to_local" })
        assertTrue(feedbackEvents.any { it.getString("outcome") == "preempted" })
        assertTrue(feedbackEvents.any { it.optString("competing_priority_source") == "local" })
        assertTrue(feedbackEvents.any { it.optString("competing_priority_source") == "safety" })
        assertTrue(feedbackEvents.any { it.optBoolean("competing_protected", false) })
        assertTrue(feedbackEvents.any { it.has("competing_protected") && !it.getBoolean("competing_protected") })
        assertTrue(feedbackEvents.all { it.has("priority_fresh_for_ms") })
        assertTrue(feedbackEvents.all { it.has("priority_decay_per_hour") })
    }

    @Test
    fun watch5ProUrgentDynamicContextTieLosesToFreshLocalHighHr() {
        val status = watch5ProStatus(
            latestHealth = samsungLatest(heartRateBpm = 110.0),
            runtime = watchRuntime()
        )
        val payload = companionDynamicPayload(
            priority = 90,
            priorityReason = "Urgent weather context ties local high HR",
            feedbackKey = "urgent-weather-tie"
        )

        val decision = WatchFaceDecisionSelector.select(status, payload, nowMs = 100_000L)
        val event = DynamicFaceEvent.toJson(
            state = decision.dynamicCandidate,
            status = status,
            payload = payload,
            nowMs = 100_000L,
            triggerEvent = "watch5-priority-tie",
            presentation = decision.presentation,
            competingDynamicState = decision.competingDynamicCandidate
        )

        assertEquals("agent_weather", decision.dynamicCandidate!!.mode)
        assertEquals("agent_weather", decision.selectedDynamicFace!!.mode)
        assertEquals("agent_weather", decision.agentDynamicCandidate!!.mode)
        assertEquals("heart_rate_high", decision.competingDynamicCandidate!!.mode)
        assertEquals("agent_weather", decision.presentation.mode)
        assertEquals("RAIN", decision.presentation.title)
        assertEquals(90, event.getInt("dynamic_face_priority"))
        assertEquals("heart_rate_high", event.getString("dynamic_face_competing_mode"))
        assertEquals(90, event.getInt("dynamic_face_competing_priority"))
        assertEquals(0, event.getInt("dynamic_face_competing_priority_margin"))
        assertEquals("weather", event.getString("agent_face_dynamic_context_mode"))
        assertEquals(90, event.getInt("agent_face_dynamic_context_effective_priority"))
        assertTrue(event.getBoolean("agent_face_dynamic_context_selected"))
        assertEquals("selected", event.getString("agent_face_dynamic_context_selection_reason"))
        assertEquals("selected", event.getString("agent_face_dynamic_context_selection_outcome"))
        assertEquals(0, event.getInt("agent_face_dynamic_context_priority_margin"))
        assertEquals("heart_rate_high", event.getString("agent_face_dynamic_context_competing_mode"))
        assertEquals(90, event.getInt("agent_face_dynamic_context_competing_priority"))
        assertFalse(event.getBoolean("agent_face_dynamic_context_competing_protected"))
        val feedback = event.getJSONArray("agent_face_priority_feedback_events").getJSONObject(0)
        assertEquals("dynamic_context", feedback.getString("target"))
        assertEquals("urgent-weather-tie", feedback.getString("feedback_key"))
        assertEquals("selected", feedback.getString("outcome"))
        assertEquals(0, feedback.getInt("priority_margin"))
        assertEquals("heart_rate_high", feedback.getString("competing_mode"))
    }

    @Test
    fun watch5ProUrgentRootDriveTieDoesNotPreemptFreshLocalHighHr() {
        val status = watch5ProStatus(
            latestHealth = samsungLatest(heartRateBpm = 110.0),
            runtime = watchRuntime()
        )
        val payload = AgentFacePayload(
            headline = "Leave now",
            message = "This urgent root context ties local high HR.",
            priority = "urgent",
            priorityReason = "Urgent root context ties local high HR",
            feedbackKey = "urgent-root-tie",
            updatedAtMs = 99_000L,
            watchFaceLines = listOf(
                "Leave now",
                "Use train entrance",
                "Platform 2"
            )
        )

        val decision = WatchFaceDecisionSelector.select(status, payload, nowMs = 100_000L)
        val event = DynamicFaceEvent.toJson(
            state = decision.dynamicCandidate,
            status = status,
            payload = payload,
            nowMs = 100_000L,
            triggerEvent = "watch5-root-priority-tie",
            presentation = decision.presentation,
            competingDynamicState = decision.competingDynamicCandidate
        )

        assertEquals("heart_rate_high", decision.dynamicCandidate!!.mode)
        assertNull(decision.selectedDynamicFace)
        assertNull(decision.agentDynamicCandidate)
        assertEquals("agent_drive", decision.presentation.mode)
        assertEquals("Leave now", decision.presentation.title)
        assertTrue(decision.presentation.detailText.contains("Use train entrance"))
        assertEquals(90, event.getInt("agent_face_effective_priority"))
        assertFalse(event.getBoolean("agent_face_priority_selection_candidate"))
        assertTrue(event.getBoolean("agent_face_priority_selection_selected"))
        assertEquals("selected_drive", event.getString("agent_face_priority_selection_reason"))
        assertEquals("selected_drive", event.getString("agent_face_priority_selection_outcome"))
        assertEquals("agent_drive", event.getString("agent_face_priority_selection_mode"))
        assertEquals(0, event.getInt("agent_face_priority_selection_margin"))
        assertEquals("heart_rate_high", event.getString("agent_face_priority_selection_competing_mode"))
        assertEquals(90, event.getInt("agent_face_priority_selection_competing_priority"))
        assertFalse(event.getBoolean("agent_face_priority_selection_competing_protected"))
        val feedback = event.getJSONArray("agent_face_priority_feedback_events").getJSONObject(0)
        assertEquals("root", feedback.getString("target"))
        assertEquals("urgent-root-tie", feedback.getString("feedback_key"))
        assertEquals("selected_drive", feedback.getString("outcome"))
        assertEquals(0, feedback.getInt("priority_margin"))
        assertEquals("heart_rate_high", feedback.getString("competing_mode"))
    }

    @Test
    fun watch5ProBikingHrIsProtectedAgainstPriorityHundredAgentAndBatteryDrain() {
        val status = watch5ProStatus(
            latestHealth = HealthMetricsLatest(
                heartRateAvailable = true,
                heartRateSource = SAMSUNG_HEALTH_SENSOR_HEART_RATE_SOURCE,
                heartRateBpm = 118.0,
                heartRateAtMs = 99_000L,
                heartRateSampleQuality = "accepted",
                exerciseType = "BIKING",
                activityAtMs = 98_500L,
                healthCapabilitiesAtMs = 98_000L,
                samsungHealthSensorTrackerTypes = listOf("HEART_RATE_CONTINUOUS"),
                samsungHealthSensorStartedTrackerTypes = listOf("HEART_RATE_CONTINUOUS"),
                samsungHealthSensorSdkAvailable = true,
                samsungHealthPlatformConnected = true,
                samsungHeartRateIbiSupported = true,
                samsungHeartRateTrackerStarted = true,
                status = "tracking"
            ),
            runtime = watchRuntime(
                batteryLevel = 64,
                batteryDrainPercentPerHour = 18.0
            )
        )
        val payload = AgentFacePayload(
            headline = "Leave now",
            message = "This is a high-priority commute interruption.",
            updatedAtMs = 99_000L,
            dynamicContext = AgentFaceDynamicContext(
                mode = "commute",
                largeText = "LEAVE",
                headline = "Leave now",
                message = "Take the train entrance.",
                priority = 100,
                priorityReason = "calendar departure",
                feedbackKey = "commute_departure_0742",
                watchFaceLines = listOf(
                    "Leave now",
                    "Take train entrance",
                    "Platform 2",
                    "Umbrella too"
                )
            )
        )

        val decision = WatchFaceDecisionSelector.select(status, payload, nowMs = 100_000L)

        assertEquals("biking_hr", decision.dynamicCandidate!!.mode)
        assertEquals("biking_hr", decision.selectedDynamicFace!!.mode)
        assertEquals("biking_hr", decision.presentation.mode)
        assertEquals("Z1 118", decision.presentation.title)
        assertEquals(
            listOf("Z1 118", "Move up to Z2", "Target Z2 120-140"),
            WatchFaceCenterText.lines(decision.presentation)
        )
        assertFalse(decision.presentation.detailText.contains("Leave"))
    }

    @Test
    fun watch5ProSamsungIbiMixedHighStressStaysAuditOnlyAgainstPriorityHundredAgent() {
        val status = watch5ProStatus(
            latestHealth = HealthMetricsLatest(
                heartRateAvailable = true,
                heartRateSource = SAMSUNG_HEALTH_SENSOR_HEART_RATE_SOURCE,
                heartRateBpm = 78.0,
                heartRateAtMs = 99_000L,
                heartRateSampleQuality = "accepted",
                heartRateBaselineBpm = 70.0,
                hrvAvailable = true,
                hrvSource = SAMSUNG_HEALTH_SENSOR_HRV_SOURCE,
                hrvRmssdMs = 18.0,
                hrvAtMs = 99_000L,
                hrvQuality = 0.9,
                hrvSampleQuality = "accepted",
                hrvBaselineRmssdMs = 54.0,
                hrvBaselineSamples = 8,
                stressScore = 76,
                stressAvailable = true,
                stressDisplayable = true,
                stressLevel = "high",
                stressConfidence = 0.64,
                stressAtMs = 99_000L,
                stressHrvScore = 92.0,
                stressHeartRateScore = 36.0,
                stressSignalAlignment = "mixed_hrv_high",
                stressSignalConfidenceAdjustment = -0.08,
                stressDrivers = listOf(
                    "hrv_below_baseline_67pct",
                    "stress_signals_mixed_hrv_high"
                ),
                healthCapabilitiesAtMs = 98_000L,
                samsungHealthSensorTrackerTypes = listOf("HEART_RATE_CONTINUOUS"),
                samsungHealthSensorStartedTrackerTypes = listOf("HEART_RATE_CONTINUOUS"),
                samsungHealthSensorSdkAvailable = true,
                samsungHealthPlatformConnected = true,
                samsungHeartRateIbiSupported = true,
                samsungHeartRateTrackerStarted = true,
                status = "tracking"
            ),
            runtime = watchRuntime()
        )
        val payload = AgentFacePayload(
            headline = "Leave now",
            message = "This is a high-priority commute interruption.",
            updatedAtMs = 99_000L,
            dynamicContext = AgentFaceDynamicContext(
                mode = "commute",
                largeText = "LEAVE",
                headline = "Leave now",
                message = "Use the train entrance.",
                priority = 100,
                priorityReason = "calendar departure",
                feedbackKey = "commute_departure_0742",
                watchFaceLines = listOf(
                    "Leave now",
                    "Use train entrance",
                    "Platform 2",
                    "Umbrella too"
                )
            )
        )

        val decision = WatchFaceDecisionSelector.select(status, payload, nowMs = 100_000L)
        val event = DynamicFaceEvent.toJson(
            state = decision.selectedDynamicFace,
            status = status,
            payload = payload,
            nowMs = 100_000L,
            triggerEvent = "watch5-predeploy",
            presentation = decision.presentation,
            competingDynamicState = decision.competingDynamicCandidate
        )

        assertEquals("agent_commute", decision.dynamicCandidate!!.mode)
        assertEquals("agent_commute", decision.selectedDynamicFace!!.mode)
        assertEquals("stress_mixed_hrv_high", decision.competingDynamicCandidate!!.mode)
        assertEquals("agent_commute", decision.presentation.mode)
        assertEquals("LEAVE", decision.presentation.title)
        assertTrue(decision.presentation.detailText.contains("Leave now"))
        assertEquals(100, event.getInt("dynamic_face_priority"))
        assertEquals("stress_mixed_hrv_high", event.getString("dynamic_face_competing_mode"))
        assertEquals(83, event.getInt("dynamic_face_competing_priority"))
        assertEquals("local", event.getString("dynamic_face_competing_priority_source"))
        assertEquals(-17, event.getInt("dynamic_face_competing_priority_margin"))
        assertEquals("calendar departure", event.getString("dynamic_face_priority_reason"))
        assertEquals("commute", event.getString("agent_face_dynamic_context_mode"))
        assertEquals(100, event.getInt("agent_face_dynamic_context_priority"))
        assertTrue(event.getBoolean("agent_face_dynamic_context_active"))
        assertTrue(event.getBoolean("agent_face_dynamic_context_candidate"))
        assertTrue(event.getBoolean("agent_face_dynamic_context_selected"))
        assertEquals("selected", event.getString("agent_face_dynamic_context_selection_reason"))
        assertEquals("selected", event.getString("agent_face_dynamic_context_selection_outcome"))
        assertEquals(-17, event.getInt("agent_face_dynamic_context_priority_margin"))
        assertEquals("stress_mixed_hrv_high", event.getString("agent_face_dynamic_context_competing_mode"))
        assertEquals(83, event.getInt("agent_face_dynamic_context_competing_priority"))
        assertEquals("local", event.getString("agent_face_dynamic_context_competing_priority_source"))
        assertFalse(event.getBoolean("agent_face_dynamic_context_competing_protected"))
        assertTrue(event.getBoolean("samsung_heart_rate_ibi_supported"))
        assertTrue(event.getBoolean("samsung_heart_rate_tracker_started"))
    }

    @Test
    fun watch5ProHourlyRootPriorityCanBeatMildHrAndStayFeedbackAuditable() {
        val status = watch5ProStatus(
            latestHealth = HealthMetricsLatest(
                heartRateAvailable = true,
                heartRateSource = SAMSUNG_HEALTH_SENSOR_HEART_RATE_SOURCE,
                heartRateBpm = 101.0,
                heartRateAtMs = 8_399_000L,
                heartRateSampleQuality = "accepted",
                heartRateBaselineBpm = 72.0,
                heartRateBaselineSamples = 8,
                hrvAvailable = true,
                hrvSource = SAMSUNG_HEALTH_SENSOR_HRV_SOURCE,
                hrvRmssdMs = 44.0,
                hrvAtMs = 8_399_000L,
                hrvQuality = 0.91,
                hrvSampleQuality = "accepted",
                healthCapabilitiesAtMs = 8_398_000L,
                samsungHealthSensorTrackerTypes = listOf("HEART_RATE_CONTINUOUS"),
                samsungHealthSensorStartedTrackerTypes = listOf("HEART_RATE_CONTINUOUS"),
                samsungHealthSensorSdkAvailable = true,
                samsungHealthPlatformConnected = true,
                samsungHeartRateIbiSupported = true,
                samsungHeartRateTrackerStarted = true,
                status = "tracking"
            ),
            runtime = watchRuntime()
        )
        val payload = AgentFacePayload(
            headline = "Bring umbrella",
            message = "Rain starts near commute.",
            mode = "weather",
            priority = "80",
            priorityFreshForMs = 2 * 60 * 60 * 1000L,
            priorityDecayPerHour = 6.0,
            priorityReason = "Hourly weather model still valid",
            feedbackKey = "hourly-weather-root",
            updatedAtMs = 0L,
            watchFaceLines = listOf(
                "Bring umbrella",
                "Rain starts soon",
                "Leave by 07:40",
                "Train entrance"
            )
        )

        val decision = WatchFaceDecisionSelector.select(status, payload, nowMs = 8_400_000L)
        val event = DynamicFaceEvent.toJson(
            state = decision.selectedDynamicFace,
            status = status,
            payload = payload,
            nowMs = 8_400_000L,
            triggerEvent = "watch5-predeploy",
            presentation = decision.presentation,
            competingDynamicState = decision.competingDynamicCandidate
        )
        val complication = ComplicationInsightEvent.toJson(
            presentation = decision.presentation,
            status = status,
            payload = payload,
            nowMs = 8_400_000L,
            triggerEvent = "watch5-predeploy",
            candidateDynamicState = decision.dynamicCandidate,
            selectedDynamicState = decision.selectedDynamicFace,
            competingDynamicState = decision.competingDynamicCandidate
        )

        assertEquals("agent_weather", decision.dynamicCandidate!!.mode)
        assertEquals("agent_weather", decision.selectedDynamicFace!!.mode)
        assertEquals("heart_rate_attention", decision.localDynamicCandidate!!.mode)
        assertEquals("heart_rate_attention", decision.competingDynamicCandidate!!.mode)
        assertEquals("agent_weather", decision.presentation.mode)
        assertEquals(78, decision.selectedDynamicFace!!.priority)
        assertEquals(80, decision.selectedDynamicFace!!.priorityBase)
        assertEquals(8_400_000L, decision.selectedDynamicFace!!.priorityAgeMs)
        assertEquals("Hourly weather model still valid", decision.selectedDynamicFace!!.priorityReason)
        assertEquals("hourly-weather-root", decision.selectedDynamicFace!!.feedbackKey)
        assertFalse(decision.presentation.detailText.contains("HR 101"))
        assertEquals(78, event.getInt("dynamic_face_priority"))
        assertEquals("Hourly weather model still valid", event.getString("dynamic_face_priority_reason"))
        assertEquals("hourly-weather-root", event.getString("dynamic_face_feedback_key"))
        assertEquals("heart_rate_attention", event.getString("dynamic_face_competing_mode"))
        assertEquals(64, event.getInt("dynamic_face_competing_priority"))
        assertEquals("local", event.getString("dynamic_face_competing_priority_source"))
        assertEquals(-14, event.getInt("dynamic_face_competing_priority_margin"))
        assertEquals(80, event.getInt("agent_face_priority_base"))
        assertEquals(78, event.getInt("agent_face_effective_priority"))
        assertEquals(8_400_000L, event.getLong("agent_face_priority_age_ms"))
        assertEquals(2 * 60 * 60 * 1000L, event.getLong("agent_face_priority_fresh_for_ms"))
        assertEquals(6.0, event.getDouble("agent_face_priority_decay_per_hour"), 0.001)
        assertEquals("Hourly weather model still valid", event.getString("agent_face_priority_reason"))
        assertEquals("hourly-weather-root", event.getString("agent_face_feedback_key"))
        assertTrue(event.getBoolean("agent_face_priority_selection_candidate"))
        assertTrue(event.getBoolean("agent_face_priority_selection_selected"))
        assertEquals("selected_takeover", event.getString("agent_face_priority_selection_reason"))
        assertEquals("selected_takeover", event.getString("agent_face_priority_selection_outcome"))
        assertEquals("agent_weather", event.getString("agent_face_priority_selection_mode"))
        assertEquals("heart_rate_attention", event.getString("agent_face_priority_selection_competing_mode"))
        assertEquals(64, event.getInt("agent_face_priority_selection_competing_priority"))
        assertEquals("local", event.getString("agent_face_priority_selection_competing_priority_source"))
        assertEquals(-14, event.getInt("agent_face_priority_selection_margin"))
        assertTrue(event.getBoolean("samsung_heart_rate_ibi_supported"))
        assertTrue(event.getBoolean("samsung_heart_rate_tracker_started"))
        assertEquals(78f, complication.getDouble("complication_range_value").toFloat(), 0.001f)
        assertEquals("hourly-weather-root", complication.getString("agent_face_feedback_key"))
        assertEquals("selected_takeover", complication.getString("agent_face_priority_selection_outcome"))
        assertEquals("agent_weather", complication.getString("complication_dynamic_candidate_mode"))
        assertEquals(78, complication.getInt("complication_dynamic_candidate_priority"))
        assertEquals("agent", complication.getString("complication_dynamic_candidate_priority_source"))
        assertEquals("agent_weather", complication.getString("complication_dynamic_selected_mode"))
        assertEquals(78, complication.getInt("complication_dynamic_selected_priority"))
        assertEquals("agent", complication.getString("complication_dynamic_selected_priority_source"))
        assertEquals("heart_rate_attention", complication.getString("complication_dynamic_competing_mode"))
        assertEquals(64, complication.getInt("complication_dynamic_competing_priority"))
        assertEquals("local", complication.getString("complication_dynamic_competing_priority_source"))
        assertEquals(-14, complication.getInt("complication_dynamic_competing_priority_margin"))
    }

    @Test
    fun watch5ProAgedExplicitAgentPriorityYieldsToFreshMildHrWithFeedbackMargin() {
        val status = watch5ProStatus(
            latestHealth = HealthMetricsLatest(
                heartRateAvailable = true,
                heartRateSource = SAMSUNG_HEALTH_SENSOR_HEART_RATE_SOURCE,
                heartRateBpm = 101.0,
                heartRateAtMs = 8_399_000L,
                heartRateSampleQuality = "accepted",
                hrvAvailable = true,
                hrvSource = SAMSUNG_HEALTH_SENSOR_HRV_SOURCE,
                hrvRmssdMs = 44.0,
                hrvAtMs = 8_399_000L,
                hrvQuality = 0.91,
                hrvSampleQuality = "accepted",
                healthCapabilitiesAtMs = 8_398_000L,
                samsungHealthSensorTrackerTypes = listOf("HEART_RATE_CONTINUOUS"),
                samsungHealthSensorStartedTrackerTypes = listOf("HEART_RATE_CONTINUOUS"),
                samsungHealthSensorSdkAvailable = true,
                samsungHealthPlatformConnected = true,
                samsungHeartRateIbiSupported = true,
                samsungHeartRateTrackerStarted = true,
                status = "tracking"
            ),
            runtime = watchRuntime()
        )
        val payload = AgentFacePayload(
            headline = "Bring umbrella",
            message = "Rain starts near commute.",
            updatedAtMs = 0L,
            dynamicContext = AgentFaceDynamicContext(
                mode = "weather",
                largeText = "RAIN",
                headline = "Rain by commute",
                message = "Take umbrella",
                priority = 80,
                priorityReason = "Morning forecast aged out",
                feedbackKey = "weather-commute-aged",
                watchFaceLines = listOf(
                    "RAIN",
                    "Rain by commute",
                    "Take umbrella",
                    "Leave by 07:40"
                )
            )
        )

        val decision = WatchFaceDecisionSelector.select(status, payload, nowMs = 8_400_000L)
        val event = DynamicFaceEvent.toJson(
            state = decision.selectedDynamicFace,
            status = status,
            payload = payload,
            nowMs = 8_400_000L,
            triggerEvent = "watch5-predeploy",
            presentation = decision.presentation,
            competingDynamicState = decision.competingDynamicCandidate
        )

        assertEquals("agent_weather", decision.dynamicCandidate!!.mode)
        assertEquals("agent_weather", decision.selectedDynamicFace!!.mode)
        assertEquals("agent_weather", decision.agentDynamicCandidate!!.mode)
        assertEquals("heart_rate_attention", decision.competingDynamicCandidate!!.mode)
        assertEquals("RAIN", decision.presentation.title)
        assertEquals(54, event.getInt("dynamic_face_priority"))
        assertEquals("heart_rate_attention", event.getString("dynamic_face_competing_mode"))
        assertEquals(64, event.getInt("dynamic_face_competing_priority"))
        assertEquals("local", event.getString("dynamic_face_competing_priority_source"))
        assertEquals(10, event.getInt("dynamic_face_competing_priority_margin"))
        assertEquals("weather", event.getString("agent_face_dynamic_context_mode"))
        assertEquals(80, event.getInt("agent_face_dynamic_context_priority"))
        assertEquals(54, event.getInt("agent_face_dynamic_context_effective_priority"))
        assertEquals(8_400_000L, event.getLong("agent_face_dynamic_context_priority_age_ms"))
        assertTrue(event.getBoolean("agent_face_dynamic_context_active"))
        assertTrue(event.getBoolean("agent_face_dynamic_context_eligible"))
        assertTrue(event.getBoolean("agent_face_dynamic_context_candidate"))
        assertTrue(event.getBoolean("agent_face_dynamic_context_selected"))
        assertEquals("selected", event.getString("agent_face_dynamic_context_selection_reason"))
        assertEquals("selected", event.getString("agent_face_dynamic_context_selection_outcome"))
        assertEquals(10, event.getInt("agent_face_dynamic_context_priority_margin"))
        assertEquals("heart_rate_attention", event.getString("agent_face_dynamic_context_competing_mode"))
        assertEquals(64, event.getInt("agent_face_dynamic_context_competing_priority"))
        assertEquals("local", event.getString("agent_face_dynamic_context_competing_priority_source"))
        assertEquals("Morning forecast aged out", event.getString("agent_face_dynamic_context_priority_reason"))
        assertEquals("weather-commute-aged", event.getString("agent_face_dynamic_context_feedback_key"))
        assertTrue(event.getBoolean("samsung_heart_rate_ibi_supported"))
        assertTrue(event.getBoolean("samsung_heart_rate_tracker_started"))
    }

    @Test
    fun watch5ProHealthUploadWarningPreemptsPriorityHundredAgentButKeepsAudit() {
        val status = watch5ProStatus(
            latestHealth = HealthMetricsLatest(
                heartRateAvailable = true,
                heartRateSource = SAMSUNG_HEALTH_SENSOR_HEART_RATE_SOURCE,
                heartRateBpm = 78.0,
                heartRateAtMs = 99_000L,
                heartRateSampleQuality = "accepted",
                hrvAvailable = true,
                hrvSource = SAMSUNG_HEALTH_SENSOR_HRV_SOURCE,
                hrvRmssdMs = 42.0,
                hrvAtMs = 99_000L,
                hrvQuality = 0.91,
                hrvSampleQuality = "accepted",
                healthCapabilitiesAtMs = 98_000L,
                samsungHealthSensorTrackerTypes = listOf("HEART_RATE_CONTINUOUS"),
                samsungHealthSensorStartedTrackerTypes = listOf("HEART_RATE_CONTINUOUS"),
                samsungHealthSensorSdkAvailable = true,
                samsungHealthPlatformConnected = true,
                samsungHeartRateIbiSupported = true,
                samsungHeartRateTrackerStarted = true,
                status = "tracking"
            ),
            runtime = watchRuntime(
                healthUploadStatus = "PARTIAL 1 ok, failed health_2026-05-22_08-05-00.jsonl",
                healthLastFailedPath = "ClawHark/2026-05-22/health/health_2026-05-22_08-05-00.jsonl",
                healthPendingBatches = 3,
                healthPendingBytes = 4_096L
            )
        )
        val payload = AgentFacePayload(
            headline = "Leave now",
            message = "This is a high-priority commute interruption.",
            updatedAtMs = 99_000L,
            dynamicContext = AgentFaceDynamicContext(
                mode = "commute",
                largeText = "LEAVE",
                headline = "Leave now",
                message = "Use the train entrance.",
                priority = 100,
                priorityReason = "calendar departure",
                feedbackKey = "commute_departure_0742",
                watchFaceLines = listOf(
                    "Leave now",
                    "Use train entrance",
                    "Platform 2",
                    "Umbrella too"
                )
            )
        )

        val decision = WatchFaceDecisionSelector.select(status, payload, nowMs = 100_000L)
        val event = DynamicFaceEvent.toJson(
            state = decision.dynamicCandidate,
            status = status,
            payload = payload,
            nowMs = 100_000L,
            triggerEvent = "watch5-predeploy",
            presentation = decision.presentation,
            competingDynamicState = decision.competingDynamicCandidate
        )

        assertEquals("agent_commute", decision.dynamicCandidate!!.mode)
        assertEquals("agent_commute", decision.selectedDynamicFace!!.mode)
        assertEquals("agent_commute", decision.presentation.mode)
        assertEquals("LEAVE", decision.presentation.title)
        assertFalse(decision.presentation.title.contains("backlog", ignoreCase = true))
        assertEquals("agent_commute", event.getString("dynamic_face_mode"))
        assertTrue(event.getBoolean("health_upload_warning"))
        assertEquals(3, event.getInt("health_pending_batches"))
        assertEquals(4_096L, event.getLong("health_pending_bytes"))
        assertEquals("commute", event.getString("agent_face_dynamic_context_mode"))
        assertEquals(100, event.getInt("agent_face_dynamic_context_priority"))
        assertTrue(event.getBoolean("agent_face_dynamic_context_candidate"))
        assertTrue(event.getBoolean("agent_face_dynamic_context_selected"))
        assertEquals(
            "selected",
            event.getString("agent_face_dynamic_context_selection_reason")
        )
        assertEquals("selected", event.getString("agent_face_dynamic_context_selection_outcome"))
        assertEquals(0, event.getInt("agent_face_dynamic_context_priority_margin"))
        assertFalse(event.has("agent_face_dynamic_context_competing_mode"))
        val feedback = event.getJSONArray("agent_face_priority_feedback_events").getJSONObject(0)
        assertEquals("dynamic_context", feedback.getString("target"))
        assertEquals("commute_departure_0742", feedback.getString("feedback_key"))
        assertEquals("selected", feedback.getString("outcome"))
        assertEquals("selected", feedback.getString("reason"))
        assertEquals(0, feedback.getInt("priority_margin"))
        assertFalse(feedback.has("competing_mode"))
        assertTrue(event.getBoolean("samsung_heart_rate_ibi_supported"))
        assertTrue(event.getBoolean("samsung_heart_rate_tracker_started"))
    }

    @Test
    fun watch5ProDefaultBatteryProfileStartsSamsungHeartRateAndKeepsPassiveHrPriority() {
        val status = watch5ProStatus(
            latestHealth = HealthMetricsLatest(
                heartRateAvailable = true,
                heartRateSource = "health_services_passive",
                heartRateBpm = 101.0,
                heartRateAtMs = 99_000L,
                heartRateSampleQuality = "accepted",
                passiveHeartRateAvailable = true,
                passiveHeartRateAvailabilityAtMs = 98_000L,
                passiveHeartRateAvailabilitySource = "health_services_passive",
                passiveHeartRateAvailabilityReason = "passive listener active",
                healthCapabilitiesAtMs = 98_000L,
                healthServicesPassiveDataTypes = listOf("HeartRate", "DailySteps", "DailyCalories", "DailyDistance"),
                samsungHealthSensorTrackerTypes = listOf("HEART_RATE_CONTINUOUS"),
                samsungHealthSensorStartedTrackerTypes = listOf("HEART_RATE_CONTINUOUS"),
                samsungHealthSensorTrackerStartErrors = emptyList(),
                samsungHealthSensorSdkAvailable = true,
                samsungHealthPlatformConnected = true,
                samsungHeartRateIbiSupported = true,
                samsungHeartRateTrackerStarted = true,
                samsungPpgContinuousSupported = false,
                samsungEdaContinuousSupported = false,
                samsungEdaTrackerStarted = false,
                samsungMfBiaOnDemandSupported = false,
                hrvAvailable = false,
                hrvAvailabilityAtMs = 98_000L,
                hrvAvailabilitySource = "samsung_health_sensor_ibi",
                hrvAvailabilityReason = "waiting for Samsung IBI samples",
                status = "tracking"
            ),
            runtime = watchRuntime()
        )
        val payload = companionDynamicPayload(
            priority = 80,
            priorityReason = "Weather overlaps commute",
            feedbackKey = "battery-profile-weather-80"
        )

        val decision = WatchFaceDecisionSelector.select(status, payload, nowMs = 100_000L)
        val event = DynamicFaceEvent.toJson(
            state = decision.selectedDynamicFace,
            status = status,
            payload = payload,
            nowMs = 100_000L,
            triggerEvent = "watch5-default-battery-profile",
            presentation = decision.presentation,
            competingDynamicState = decision.competingDynamicCandidate
        )
        val audit = JSONObject().apply {
            HealthEvidenceEventFields.putInto(this, status, nowMs = 100_000L)
        }

        assertEquals("agent_weather", decision.selectedDynamicFace!!.mode)
        assertEquals(80, decision.selectedDynamicFace!!.priority)
        assertEquals("heart_rate_attention", decision.localDynamicCandidate!!.mode)
        assertEquals("heart_rate_attention", decision.competingDynamicCandidate!!.mode)
        assertEquals("health_services_passive", event.getString("heart_rate_source"))
        assertTrue(event.getBoolean("passive_heart_rate_available"))
        assertTrue(event.getBoolean("samsung_health_sensor_sdk_available"))
        assertTrue(event.getBoolean("samsung_health_platform_connected"))
        assertTrue(event.getBoolean("samsung_heart_rate_ibi_supported"))
        assertTrue(event.getBoolean("samsung_heart_rate_tracker_started"))
        assertTrue(event.getBoolean("health_evidence_compacted"))
        assertFalse(event.has("samsung_health_sensor_started_tracker_types"))
        assertFalse(event.has("samsung_health_sensor_tracker_start_errors"))
        assertTrue(
            event.getJSONArray("health_evidence_omitted_sources")
                .toStringList()
                .contains("samsung_health_sensor_capability_arrays")
        )
        assertFalse(event.getBoolean("hrv_available"))
        assertEquals("samsung_health_sensor_ibi", event.getString("hrv_availability_source"))
        assertEquals(
            "waiting for Samsung IBI samples",
            event.getString("hrv_availability_reason")
        )
        assertEquals("heart_rate_attention", event.getString("dynamic_face_competing_mode"))
        assertEquals(64, event.getInt("dynamic_face_competing_priority"))
        assertEquals("weather", event.getString("agent_face_dynamic_context_mode"))
        assertEquals("selected", event.getString("agent_face_dynamic_context_selection_outcome"))
        assertEquals(-16, event.getInt("agent_face_dynamic_context_priority_margin"))
        assertEquals("battery-profile-weather-80", event.getString("agent_face_dynamic_context_feedback_key"))
        assertTrue(event.getBoolean("recording"))
        assertTrue(event.getBoolean("audio_record_active"))
        assertTrue(event.getBoolean("mic_hardware_active"))
        assertTrue(event.getBoolean("mic_session_present"))
        assertTrue(event.getBoolean("mic_session_active"))
        assertTrue(event.getBoolean("mic_session_observable"))
        assertTrue(audit.getBoolean("samsung_heart_rate_tracker_started"))
        assertTrue(audit.getBoolean("audio_record_active"))
        assertTrue(audit.getBoolean("mic_hardware_active"))
        assertTrue(audit.getBoolean("mic_session_present"))
        assertTrue(audit.getBoolean("mic_session_active"))
        assertTrue(audit.getBoolean("mic_session_observable"))
        assertEquals(
            listOf("HEART_RATE_CONTINUOUS"),
            audit.getJSONArray("samsung_health_sensor_started_tracker_types").toStringList()
        )
        assertEquals(emptyList<String>(), audit.getJSONArray("samsung_health_sensor_tracker_start_errors").toStringList())
    }

    @Test
    fun watch5ProDefaultBatteryProfilePassiveHrHighBeatsPriority80CompanionContext() {
        val status = watch5ProStatus(
            latestHealth = HealthMetricsLatest(
                heartRateAvailable = true,
                heartRateSource = "health_services_passive",
                heartRateBpm = 110.0,
                heartRateAtMs = 99_000L,
                heartRateSampleQuality = "accepted",
                passiveHeartRateAvailable = true,
                passiveHeartRateAvailabilityAtMs = 98_000L,
                passiveHeartRateAvailabilitySource = "health_services_passive",
                passiveHeartRateAvailabilityReason = "passive listener active",
                healthCapabilitiesAtMs = 98_000L,
                healthServicesPassiveDataTypes = listOf("HeartRate"),
                samsungHealthSensorTrackerTypes = listOf("HEART_RATE_CONTINUOUS"),
                samsungHealthSensorStartedTrackerTypes = listOf("HEART_RATE_CONTINUOUS"),
                samsungHealthSensorTrackerStartErrors = emptyList(),
                samsungHealthSensorSdkAvailable = true,
                samsungHealthPlatformConnected = true,
                samsungHeartRateIbiSupported = true,
                samsungHeartRateTrackerStarted = true,
                status = "tracking"
            ),
            runtime = watchRuntime()
        )
        val payload = companionDynamicPayload(
            priority = 80,
            priorityReason = "Weather overlaps commute",
            feedbackKey = "battery-profile-weather-80-high-hr"
        )

        val decision = WatchFaceDecisionSelector.select(status, payload, nowMs = 100_000L)
        val event = DynamicFaceEvent.toJson(
            state = decision.dynamicCandidate,
            status = status,
            payload = payload,
            nowMs = 100_000L,
            triggerEvent = "watch5-default-battery-profile-passive-hr",
            presentation = decision.presentation,
            competingDynamicState = decision.competingDynamicCandidate
        )
        val feedback = event.getJSONArray("agent_face_priority_feedback_events").getJSONObject(0)

        assertEquals("agent_weather", decision.dynamicCandidate!!.mode)
        assertEquals("agent_weather", decision.selectedDynamicFace!!.mode)
        assertEquals("heart_rate_high", decision.competingDynamicCandidate!!.mode)
        assertEquals("agent_weather", decision.presentation.mode)
        assertEquals("RAIN", decision.presentation.title)
        assertEquals("health_services_passive", event.getString("heart_rate_source"))
        assertTrue(event.getBoolean("passive_heart_rate_available"))
        assertTrue(event.getBoolean("samsung_heart_rate_tracker_started"))
        assertEquals("weather", event.getString("agent_face_dynamic_context_mode"))
        assertEquals(80, event.getInt("agent_face_dynamic_context_effective_priority"))
        assertTrue(event.getBoolean("agent_face_dynamic_context_selected"))
        assertEquals("selected", event.getString("agent_face_dynamic_context_selection_reason"))
        assertEquals("selected", event.getString("agent_face_dynamic_context_selection_outcome"))
        assertEquals(10, event.getInt("agent_face_dynamic_context_priority_margin"))
        assertEquals("heart_rate_high", event.getString("agent_face_dynamic_context_competing_mode"))
        assertEquals(90, event.getInt("agent_face_dynamic_context_competing_priority"))
        assertEquals("local", event.getString("agent_face_dynamic_context_competing_priority_source"))
        assertFalse(event.getBoolean("agent_face_dynamic_context_competing_protected"))
        assertEquals("dynamic_context", feedback.getString("target"))
        assertEquals("battery-profile-weather-80-high-hr", feedback.getString("feedback_key"))
        assertEquals("selected", feedback.getString("outcome"))
        assertEquals("selected", feedback.getString("reason"))
        assertEquals(10, feedback.getInt("priority_margin"))
        assertEquals("heart_rate_high", feedback.getString("competing_mode"))
        assertEquals(90, feedback.getInt("competing_priority"))
        assertEquals("local", feedback.getString("competing_priority_source"))
        assertFalse(feedback.getBoolean("competing_protected"))
    }

    @Test
    fun watch5ProDefaultBatteryProfilePassiveActivityProtectsExerciseContext() {
        val status = watch5ProStatus(
            latestHealth = HealthMetricsLatest(
                heartRateAvailable = true,
                heartRateSource = "health_services_passive",
                heartRateBpm = 118.0,
                heartRateAtMs = 99_000L,
                heartRateSampleQuality = "accepted",
                passiveHeartRateAvailable = true,
                passiveHeartRateAvailabilityAtMs = 98_000L,
                passiveHeartRateAvailabilitySource = "health_services_passive",
                passiveHeartRateAvailabilityReason = "passive listener active",
                passiveActivityAvailable = true,
                passiveActivityAvailabilityAtMs = 98_000L,
                passiveActivityAvailabilitySource = "health_services_passive",
                passiveActivityAvailabilityReason = "passive listener active",
                activityState = "USER_ACTIVITY_EXERCISE",
                exerciseType = "BIKING",
                activityAtMs = 99_000L,
                healthCapabilitiesAtMs = 98_000L,
                healthServicesPassiveDataTypes = listOf("HeartRate"),
                status = "tracking"
            ),
            runtime = watchRuntime()
        )
        val payload = companionDynamicPayload(
            priority = 100,
            priorityReason = "Critical commute context",
            feedbackKey = "watch5-exercise-context-protected"
        )

        val decision = WatchFaceDecisionSelector.select(status, payload, nowMs = 100_000L)
        val event = DynamicFaceEvent.toJson(
            state = decision.selectedDynamicFace,
            status = status,
            payload = payload,
            nowMs = 100_000L,
            triggerEvent = "watch5-default-passive-activity",
            presentation = decision.presentation,
            competingDynamicState = decision.competingDynamicCandidate
        )

        assertTrue(RecorderBatteryLifePolicy.PASSIVE_USER_ACTIVITY_ENABLED)
        assertTrue(RecorderBatteryLifePolicy.PASSIVE_DAILY_METRICS_ENABLED)
        assertEquals("biking_hr", decision.selectedDynamicFace!!.mode)
        assertEquals(96, decision.selectedDynamicFace!!.priority)
        assertEquals("weather", event.getString("agent_face_dynamic_context_mode"))
        assertEquals("lost_to_local", event.getString("agent_face_dynamic_context_selection_outcome"))
        assertEquals(-4, event.getInt("agent_face_dynamic_context_priority_margin"))
        assertEquals("biking_hr", event.getString("agent_face_dynamic_context_competing_mode"))
        assertEquals(96, event.getInt("agent_face_dynamic_context_competing_priority"))
        assertEquals("local", event.getString("agent_face_dynamic_context_competing_priority_source"))
        assertTrue(event.getBoolean("agent_face_dynamic_context_competing_protected"))
        assertTrue(event.getBoolean("passive_activity_available"))
        assertEquals("USER_ACTIVITY_EXERCISE", event.getString("activity_state"))
        assertEquals("BIKING", event.getString("exercise_type"))
        assertTrue(event.getBoolean("exercise_fresh"))
    }

    @Test
    fun watch5ProBatteryProfileRoutineUploadBacklogStaysAuditOnly() {
        val status = watch5ProStatus(
            latestHealth = samsungLatest(heartRateBpm = 76.0),
            runtime = watchRuntime(
                pendingChunks = RecorderBatteryLifePolicy.RECORDING_UPLOAD_WARNING_PENDING_CHUNKS,
                healthPendingBatches = RecorderBatteryLifePolicy.HEALTH_UPLOAD_WARNING_PENDING_BATCHES,
                healthPendingBytes = 32_768L
            )
        )
        val payload = AgentFacePayload(
            headline = "Focus block",
            message = "Choose the next concrete action.",
            updatedAtMs = 99_000L,
            watchFaceLines = listOf(
                "Focus block",
                "Choose next action",
                "Send one reply",
                "Then stand up"
            )
        )

        val decision = WatchFaceDecisionSelector.select(status, payload, nowMs = 100_000L)
        val event = DynamicFaceEvent.toJson(
            state = decision.dynamicCandidate,
            status = status,
            payload = payload,
            nowMs = 100_000L,
            triggerEvent = "watch5-battery-profile-backlog",
            presentation = decision.presentation,
            competingDynamicState = decision.competingDynamicCandidate
        )

        assertNull(decision.dynamicCandidate)
        assertNull(decision.selectedDynamicFace)
        assertEquals("agent_drive", decision.presentation.mode)
        assertTrue(decision.presentation.evidence.none { it.startsWith("local_chunks=") })
        assertEquals(
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_WARNING_PENDING_CHUNKS,
            event.getInt("pending_local_chunks")
        )
        assertFalse(event.getBoolean("recording_upload_warning"))
        assertEquals(
            RecorderBatteryLifePolicy.HEALTH_UPLOAD_WARNING_PENDING_BATCHES,
            event.getInt("health_pending_batches")
        )
        assertFalse(event.getBoolean("health_upload_warning"))
        assertEquals("selected_drive", event.getString("agent_face_priority_selection_outcome"))
    }

    @Test
    fun watch5ProSevereUploadBacklogStillPreemptsCriticalAgentContext() {
        val status = watch5ProStatus(
            latestHealth = samsungLatest(heartRateBpm = 76.0),
            runtime = watchRuntime(
                pendingChunks = RecorderBatteryLifePolicy.RECORDING_UPLOAD_VISIBLE_WARNING_PENDING_CHUNKS
            )
        )
        val payload = companionDynamicPayload(
            priority = AgentFaceDynamicContext.MAX_PRIORITY,
            priorityReason = "Critical commute context",
            feedbackKey = "critical-commute-backlog",
            mode = "commute"
        )

        val decision = WatchFaceDecisionSelector.select(status, payload, nowMs = 100_000L)
        val event = DynamicFaceEvent.toJson(
            state = decision.dynamicCandidate,
            status = status,
            payload = payload,
            nowMs = 100_000L,
            triggerEvent = "watch5-severe-backlog",
            presentation = decision.presentation,
            competingDynamicState = decision.competingDynamicCandidate
        )

        assertEquals("agent_commute", decision.dynamicCandidate!!.mode)
        assertEquals("agent_commute", decision.selectedDynamicFace!!.mode)
        assertEquals("agent_commute", decision.presentation.mode)
        assertEquals(
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_VISIBLE_WARNING_PENDING_CHUNKS,
            event.getInt("pending_local_chunks")
        )
        assertTrue(event.getBoolean("recording_upload_warning"))
        assertEquals("commute", event.getString("agent_face_dynamic_context_mode"))
        assertTrue(event.getBoolean("agent_face_dynamic_context_candidate"))
        assertTrue(event.getBoolean("agent_face_dynamic_context_selected"))
        assertEquals(
            "selected",
            event.getString("agent_face_dynamic_context_selection_reason")
        )
        assertEquals("selected", event.getString("agent_face_dynamic_context_selection_outcome"))
        assertEquals(0, event.getInt("agent_face_dynamic_context_priority_margin"))
        assertFalse(event.has("agent_face_dynamic_context_competing_mode"))
        assertEquals("critical-commute-backlog", event.getString("agent_face_dynamic_context_feedback_key"))
        val feedback = event.getJSONArray("agent_face_priority_feedback_events").getJSONObject(0)
        assertEquals("dynamic_context", feedback.getString("target"))
        assertEquals("critical-commute-backlog", feedback.getString("feedback_key"))
        assertEquals("selected", feedback.getString("outcome"))
        assertEquals("selected", feedback.getString("reason"))
        assertEquals(0, feedback.getInt("priority_margin"))
        assertFalse(feedback.has("competing_mode"))
    }

    @Test
    fun watch5ProSamsungPlatformFailureDoesNotLookLikeL4Readiness() {
        val status = watch5ProStatus(
            latestHealth = HealthMetricsLatest(
                healthCapabilitiesAtMs = 98_000L,
                samsungHealthSensorSdkAvailable = true,
                samsungHealthPlatformConnected = false,
                samsungHealthConnectionErrorCode = 1,
                samsungHealthConnectionErrorName = "health_platform_old_version",
                samsungHealthConnectionResolutionAvailable = true,
                samsungHealthSensorTrackerTypes = emptyList(),
                samsungHealthSensorStartedTrackerTypes = emptyList(),
                samsungHeartRateIbiSupported = false,
                samsungHeartRateTrackerStarted = false,
                status = "tracking"
            ),
            runtime = watchRuntime()
        )
        val audit = JSONObject().apply {
            HealthEvidenceEventFields.putInto(this, status, nowMs = 100_000L)
        }

        assertTrue(audit.getBoolean("samsung_health_sensor_sdk_available"))
        assertFalse(audit.getBoolean("samsung_health_platform_connected"))
        assertEquals(1, audit.getInt("samsung_health_connection_error_code"))
        assertEquals("health_platform_old_version", audit.getString("samsung_health_connection_error_name"))
        assertTrue(audit.getBoolean("samsung_health_connection_resolution_available"))
        assertFalse(audit.getBoolean("samsung_heart_rate_ibi_supported"))
        assertFalse(audit.getBoolean("samsung_heart_rate_tracker_started"))
    }

    @Test
    fun watch5ProMicRecoveryPreemptsPriorityHundredCompanionAndStaysLearnable() {
        val status = watch5ProStatus(
            latestHealth = samsungLatest(heartRateBpm = 76.0),
            runtime = watchRuntime().copy(
                micHardwareActive = false,
                micSessionPresent = true,
                micSessionActive = false,
                micSessionObservable = true,
                micSilencedBySystem = true,
                lastUnexpected = "Mic stream silent; foreground re-arm needed"
            )
        )
        val payload = companionDynamicPayload(
            priority = 100,
            priorityReason = "Critical departure window",
            feedbackKey = "watch5-mic-preempt-priority-100",
            mode = "commute"
        )

        val decision = WatchFaceDecisionSelector.select(status, payload, nowMs = 100_000L)
        val event = DynamicFaceEvent.toJson(
            state = decision.dynamicCandidate,
            status = status,
            payload = payload,
            nowMs = 100_000L,
            triggerEvent = "watch5-predeploy",
            presentation = decision.presentation,
            competingDynamicState = decision.competingDynamicCandidate
        )
        val feedback = event.getJSONArray("agent_face_priority_feedback_events").getJSONObject(0)

        assertEquals("agent_commute", decision.dynamicCandidate!!.mode)
        assertNull(decision.selectedDynamicFace)
        assertEquals("mic_rearm_required", decision.presentation.mode)
        assertEquals("normal", event.getString("dynamic_face_mode"))
        assertEquals(
            "preempted_by_mic_rearm_required",
            event.getString("agent_face_dynamic_context_selection_reason")
        )
        assertEquals("preempted", event.getString("agent_face_dynamic_context_selection_outcome"))
        assertEquals("dynamic_context", feedback.getString("target"))
        assertEquals("watch5-mic-preempt-priority-100", feedback.getString("feedback_key"))
        assertEquals("preempted", feedback.getString("outcome"))
        assertEquals("preempted_by_mic_rearm_required", feedback.getString("reason"))
        assertEquals(100, feedback.getInt("effective_priority"))
        assertTrue(feedback.getBoolean("candidate"))
        assertFalse(feedback.getBoolean("selected"))
        assertEquals(0, event.getInt("agent_face_dynamic_context_priority_margin"))
        assertEquals("mic_rearm_required", event.getString("agent_face_dynamic_context_competing_mode"))
        assertEquals(100, event.getInt("agent_face_dynamic_context_competing_priority"))
        assertEquals("safety", event.getString("agent_face_dynamic_context_competing_priority_source"))
        assertTrue(event.getBoolean("agent_face_dynamic_context_competing_protected"))
        assertEquals(0, feedback.getInt("priority_margin"))
        assertEquals("mic_rearm_required", feedback.getString("competing_mode"))
        assertEquals(100, feedback.getInt("competing_priority"))
        assertEquals("safety", feedback.getString("competing_priority_source"))
        assertTrue(feedback.getBoolean("competing_protected"))
    }

    @Test
    fun watch5ProMicRecoveryPreemptsPriorityHundredRootDriveCopyAndStaysLearnable() {
        val status = watch5ProStatus(
            latestHealth = samsungLatest(heartRateBpm = 76.0),
            runtime = watchRuntime().copy(
                micHardwareActive = false,
                micSessionPresent = true,
                micSessionActive = false,
                micSessionObservable = true,
                micSilencedBySystem = true,
                lastUnexpected = "Mic stream silent; foreground re-arm needed"
            )
        )
        val payload = AgentFacePayload(
            headline = "Root mic safety smoke",
            message = "Priority 100 root copy must stay hidden when mic recovery owns the face.",
            mode = "priority_root_mic_safety_smoke",
            priority = "100",
            priorityReason = "Field smoke: mic safety holds root Drive copy.",
            feedbackKey = "watch5-root-mic-preempt-priority-100",
            updatedAtMs = 99_000L,
            watchFaceLines = listOf("Root mic safety", "Priority 100", "Mic recovery wins", "Margin 0")
        )

        val decision = WatchFaceDecisionSelector.select(status, payload, nowMs = 100_000L)
        val event = DynamicFaceEvent.toJson(
            state = decision.dynamicCandidate,
            status = status,
            payload = payload,
            nowMs = 100_000L,
            triggerEvent = "watch5-predeploy-root-mic",
            presentation = decision.presentation,
            competingDynamicState = decision.competingDynamicCandidate
        )
        val feedback = event.getJSONArray("agent_face_priority_feedback_events").getJSONObject(0)

        assertNull(decision.dynamicCandidate)
        assertNull(decision.selectedDynamicFace)
        assertEquals("mic_rearm_required", decision.presentation.mode)
        assertEquals("normal", event.getString("dynamic_face_mode"))
        assertTrue(event.getBoolean("agent_face_priority_selection_candidate"))
        assertFalse(event.getBoolean("agent_face_priority_selection_selected"))
        assertEquals(
            "preempted_by_mic_rearm_required",
            event.getString("agent_face_priority_selection_reason")
        )
        assertEquals("preempted", event.getString("agent_face_priority_selection_outcome"))
        assertEquals("agent_drive", event.getString("agent_face_priority_selection_mode"))
        assertEquals(0, event.getInt("agent_face_priority_selection_margin"))
        assertEquals("mic_rearm_required", event.getString("agent_face_priority_selection_competing_mode"))
        assertEquals(100, event.getInt("agent_face_priority_selection_competing_priority"))
        assertEquals("safety", event.getString("agent_face_priority_selection_competing_priority_source"))
        assertTrue(event.getBoolean("agent_face_priority_selection_competing_protected"))
        assertEquals("root", feedback.getString("target"))
        assertEquals("watch5-root-mic-preempt-priority-100", feedback.getString("feedback_key"))
        assertEquals("preempted", feedback.getString("outcome"))
        assertEquals("preempted_by_mic_rearm_required", feedback.getString("reason"))
        assertEquals(100, feedback.getInt("effective_priority"))
        assertTrue(feedback.getBoolean("candidate"))
        assertFalse(feedback.getBoolean("selected"))
        assertEquals(0, feedback.getInt("priority_margin"))
        assertEquals("mic_rearm_required", feedback.getString("competing_mode"))
        assertEquals(100, feedback.getInt("competing_priority"))
        assertEquals("safety", feedback.getString("competing_priority_source"))
        assertTrue(feedback.getBoolean("competing_protected"))
    }

    private fun watch5ProStatus(
        latestHealth: HealthMetricsLatest,
        runtime: HealthPresentationRuntime
    ): ClawHarkStatus = healthPresentationStatus(latestHealth = latestHealth, runtime = runtime)

    private fun watch5DecisionEvent(
        status: ClawHarkStatus,
        payload: AgentFacePayload,
        nowMs: Long
    ): Pair<WatchFaceDecision, JSONObject> {
        val decision = WatchFaceDecisionSelector.select(status, payload, nowMs)
        val event = DynamicFaceEvent.toJson(
            state = decision.dynamicCandidate,
            status = status,
            payload = payload,
            nowMs = nowMs,
            triggerEvent = "watch5-real-day-scenario",
            presentation = decision.presentation,
            competingDynamicState = decision.competingDynamicCandidate
        )
        return decision to event
    }

    private fun priorityFeedbackEvent(
        event: JSONObject,
        target: String,
        feedbackKey: String
    ): JSONObject {
        val events = event.getJSONArray("agent_face_priority_feedback_events")
        for (index in 0 until events.length()) {
            val candidate = events.getJSONObject(index)
            if (
                candidate.getString("target") == target &&
                candidate.getString("feedback_key") == feedbackKey
            ) {
                return candidate
            }
        }
        throw AssertionError("missing priority feedback event target=$target feedback_key=$feedbackKey")
    }

    private fun assertPriorityFeedbackSelfContained(event: JSONObject, feedback: JSONObject) {
        assertEquals(1, event.getInt("agent_face_priority_feedback_schema_version"))
        assertEquals(event.getString("agent_face_decision_signature"), feedback.getString("decision_signature"))
        assertEquals(1, feedback.getInt("decision_signature_version"))
        assertTrue(feedback.has("effective_priority"))
        assertTrue(feedback.has("base_priority"))
        assertTrue(feedback.has("mode"))
        assertTrue(feedback.has("selected"))
        assertTrue(feedback.has("candidate"))
        assertTrue(feedback.has("visible_line_count"))
        assertTrue(feedback.has("min_visible_lines"))
        assertTrue(feedback.has("min_takeover_priority"))
    }

    private fun companionDynamicPayload(
        priority: Int,
        priorityReason: String,
        feedbackKey: String,
        mode: String = "weather",
        updatedAtMs: Long = 99_000L,
        priorityFreshForMs: Long? = null,
        priorityDecayPerHour: Double? = null
    ): AgentFacePayload {
        val weather = mode == "weather"
        return AgentFacePayload(
            headline = if (weather) "Bring umbrella" else "Leave now",
            message = if (weather) "Rain starts near commute." else "Use the train entrance.",
            updatedAtMs = updatedAtMs,
            watchFaceLines = if (weather) {
                listOf("Bring umbrella", "Rain starts soon", "Leave by 07:40")
            } else {
                listOf("Leave now", "Use train entrance", "Platform 2")
            },
            dynamicContext = AgentFaceDynamicContext(
                mode = mode,
                largeText = if (weather) "RAIN" else "LEAVE",
                headline = if (weather) "Bring umbrella" else "Leave now",
                message = if (weather) "Rain starts near commute." else "Use the train entrance.",
                priority = priority,
                priorityReason = priorityReason,
                feedbackKey = feedbackKey,
                priorityFreshForMs = priorityFreshForMs,
                priorityDecayPerHour = priorityDecayPerHour,
                watchFaceLines = if (weather) {
                    listOf("Bring umbrella", "Rain starts soon", "Leave by 07:40")
                } else {
                    listOf("Leave now", "Use train entrance", "Platform 2")
                }
            )
        )
    }

    private fun samsungLatest(
        heartRateBpm: Double? = null,
        heartRateBaselineBpm: Double? = null,
        hrvRmssdMs: Double? = null,
        hrvBaselineRmssdMs: Double? = null,
        hrvBaselineSamples: Int = 0,
        stressScore: Int? = null,
        stressConfidence: Double = 0.0,
        stressHrvScore: Double? = null,
        stressHeartRateScore: Double? = null,
        stressSignalAlignment: String? = null,
        stressSignalConfidenceAdjustment: Double? = null,
        stressDrivers: List<String> = emptyList(),
        movementActive: Boolean = false,
        movementAtMs: Long = 0L,
        stepsPerMin: Double? = null,
        stepsPerMinAtMs: Long = 0L,
        sampleAtMs: Long = 99_000L
    ): HealthMetricsLatest = HealthMetricsLatest(
        heartRateAvailable = heartRateBpm != null,
        heartRateSource = heartRateBpm?.let { SAMSUNG_HEALTH_SENSOR_HEART_RATE_SOURCE },
        heartRateBpm = heartRateBpm,
        heartRateAtMs = heartRateBpm?.let { sampleAtMs } ?: 0L,
        heartRateSampleQuality = heartRateBpm?.let { "accepted" },
        heartRateBaselineBpm = heartRateBaselineBpm,
        hrvAvailable = hrvRmssdMs != null,
        hrvSource = hrvRmssdMs?.let { SAMSUNG_HEALTH_SENSOR_HRV_SOURCE },
        hrvRmssdMs = hrvRmssdMs,
        hrvAtMs = hrvRmssdMs?.let { sampleAtMs } ?: 0L,
        hrvQuality = hrvRmssdMs?.let { 0.9 },
        hrvSampleQuality = hrvRmssdMs?.let { "accepted" },
        hrvBaselineRmssdMs = hrvBaselineRmssdMs,
        hrvBaselineSamples = hrvBaselineSamples,
        stressScore = stressScore,
        stressAvailable = stressScore != null,
        stressDisplayable = stressScore != null,
        stressLevel = stressScore?.let { "high" } ?: "unknown",
        stressConfidence = stressConfidence,
        stressAtMs = stressScore?.let { sampleAtMs } ?: 0L,
        stressHrvScore = stressHrvScore,
        stressHeartRateScore = stressHeartRateScore,
        stressSignalAlignment = stressSignalAlignment,
        stressSignalConfidenceAdjustment = stressSignalConfidenceAdjustment,
        stressDrivers = stressDrivers,
        movementActive = movementActive,
        movementAtMs = movementAtMs,
        stepsPerMin = stepsPerMin,
        stepsPerMinAtMs = stepsPerMinAtMs,
        healthCapabilitiesAtMs = (sampleAtMs - 1_000L).coerceAtLeast(0L),
        samsungHealthSensorTrackerTypes = listOf("HEART_RATE_CONTINUOUS"),
        samsungHealthSensorStartedTrackerTypes = listOf("HEART_RATE_CONTINUOUS"),
        samsungHealthSensorSdkAvailable = true,
        samsungHealthPlatformConnected = true,
        samsungHeartRateIbiSupported = true,
        samsungHeartRateTrackerStarted = true,
        status = "tracking"
    )

    private fun watchRuntime(
        batteryLevel: Int = 84,
        batteryDrainPercentPerHour: Double? = 4.0,
        pendingChunks: Int = 0,
        uploadsSucceeded: Int = 12,
        uploadsFailed: Int = 0,
        uploadsAttempted: Int = 12,
        driveStatus: String = "OK",
        healthUploadStatus: String = "OK 1 batch",
        healthLastFailedPath: String? = null,
        healthPendingBatches: Int = 0,
        healthPendingBytes: Long = 0L
    ): HealthPresentationRuntime {
        return HealthPresentationRuntime(
            recording = true,
            pendingChunks = pendingChunks,
            audioSessionId = 42,
            recorderServiceRecording = true,
            audioRecordRecordingState = 3,
            audioRecordActive = true,
            micHardwareActive = true,
            micSessionPresent = true,
            micSessionActive = true,
            micSessionObservable = true,
            uploadsSucceeded = uploadsSucceeded,
            uploadsFailed = uploadsFailed,
            uploadsAttempted = uploadsAttempted,
            driveStatus = driveStatus,
            lastUnexpected = "None",
            batteryLevel = batteryLevel,
            batteryCharging = false,
            batteryDrainPercentPerHour = batteryDrainPercentPerHour,
            healthUploadStatus = healthUploadStatus,
            healthUploadRunning = false,
            healthLastUploadedPath = "ClawHark/2026-05-22/health/health_2026-05-22_08-00-00.jsonl",
            healthLastFailedPath = healthLastFailedPath,
            healthLastUploadCompletedMs = 100_000L,
            healthPending = HealthPendingSummary(batches = healthPendingBatches, bytes = healthPendingBytes),
            wordsToday = null,
            watchfacePackageInstalled = true,
            watchfaceVersionName = "1.2.18",
            watchfaceVersionCode = 21,
            watchfaceVersionAligned = true
        )
    }

    private fun JSONArray.toStringList(): List<String> {
        return (0 until length()).map { index -> getString(index) }
    }
}
