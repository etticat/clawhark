package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentExecutorBridgeFieldsTest {
    @Test
    fun bridgeExportsAgentAuthorityAndExecutorEvidence() {
        val json = JSONObject()
        AgentExecutorBridgeFields.putInto(
            json = json,
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                uploadFields = StatusUploadFields(
                    driveLastSuccess = true,
                    driveAccountEmail = "user@example.com"
                ),
                micFields = capturingMic(),
                batteryFields = StatusBatteryFields(
                    batteryLevel = 78,
                    batteryCharging = false,
                    batteryDrainPercentPerHour = 4.0
                ),
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 86.0,
                    heartRateAtMs = 99_000L,
                    heartRateSource = "health_services_passive",
                    heartRateBaselineBpm = 72.0,
                    heartRateBaselineSamples = 12,
                    heartRateSampleQuality = "accepted"
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvRmssdMs = 32.0,
                    hrvAtMs = 99_000L,
                    hrvSource = "samsung_health_sensor_ibi",
                    hrvQuality = 0.9,
                    hrvBaselineRmssdMs = 44.0,
                    hrvBaselineSamples = 12,
                    hrvSampleQuality = "accepted"
                ),
                movementFields = StatusMovementFields(
                    activityState = "STILL",
                    activityAtMs = 99_000L
                ),
                appFields = StatusAppFields(
                    watchfacePackageInstalled = true,
                    watchfaceVersionAligned = true
                ),
                watchIdentity = StatusWatchIdentity(
                    watchManufacturer = "samsung",
                    watchModel = "SM-R920"
                )
            ),
            payload = validPayload(),
            nowMs = 100_000L,
            localDynamic = DynamicFaceState(
                mode = "heart_rate_attention",
                priority = 64,
                largeText = "HR 86",
                headline = "HR up",
                message = "Watch only reports evidence",
                accentColor = 0,
                backgroundColor = 0,
                metricScale = 1f,
                evidence = listOf("HR 86")
            ),
            agentDynamic = null
        )

        assertEquals(1, json.getInt("agent_executor_schema_version"))
        assertEquals("Agent", json.getString("agent_decision_authority"))
        assertTrue(json.getBoolean("agent_is_decision_authority"))
        assertEquals("DirectAgentExecutor", json.getString("watch_executor_role"))
        assertEquals("boss_employee", json.getString("agent_watch_relationship"))
        assertTrue(json.getBoolean("agent_is_boss"))
        assertTrue(json.getBoolean("watch_is_employee"))
        assertTrue(json.getBoolean("watch_executor_must_report_overlay"))
        assertTrue(
            json.getJSONArray("watch_executor_allowed_autonomy")
                .toStringList()
                .contains("mic_recorder_safety")
        )
        assertTrue(
            json.getJSONArray("watch_executor_never_allowed")
                .toStringList()
                .contains("watch_optimizes_by_stopping_microphone")
        )
        assertEquals(2, json.getInt("agent_standing_directive_count"))
        assertTrue(
            json.getJSONArray("agent_standing_directive_names")
                .toStringList()
                .contains("always_on_microphone")
        )
        assertTrue(
            json.getJSONArray("agent_standing_directive_required_signals")
                .toStringList()
                .contains("accepted_hrv")
        )
        assertTrue(
            json.getJSONArray("agent_standing_directive_feedback_keys")
                .toStringList()
                .contains("directive-stress")
        )
        assertEquals("ExecuteAgent", json.getString("agent_execution_outcome"))
        assertEquals("focus", json.getString("agent_executed_mode"))
        assertEquals("Capturing", json.getString("mic_contract_state"))
        assertTrue(json.getBoolean("adaptive_battery_mic_always_on"))
        assertEquals("Samsung", json.getString("watch_family"))
        assertEquals("Proven", json.getString("capability_microphone"))
        assertEquals("Still", json.getString("movement_mode"))
        assertFalse(json.getBoolean("movement_suppresses_mental_stress"))
        assertEquals(2, json.getInt("physiology_fresh_signal_count"))
        assertEquals(1.0, json.getDouble("physiology_heart_rate_baseline_maturity"), 0.001)
        assertEquals(1.0, json.getDouble("physiology_hrv_baseline_maturity"), 0.001)
        assertTrue(json.has("physiology_heart_rate_score"))
        assertTrue(json.has("physiology_hrv_score"))
        assertTrue(json.getJSONArray("physiology_evidence").toStringList().contains("rmssd=32"))
    }

    @Test
    fun bridgeMarksMicRecoveryAsSafetyExecutorRole() {
        val json = JSONObject()
        AgentExecutorBridgeFields.putInto(
            json = json,
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                micFields = StatusMicFields(
                    recorderServiceRecording = true,
                    audioRecordActive = true,
                    micSilencedBySystem = true
                )
            ),
            payload = validPayload(),
            nowMs = 100_000L
        )

        assertEquals("Agent", json.getString("agent_decision_authority"))
        assertEquals("SafetyRecovery", json.getString("watch_executor_role"))
        assertEquals("SafetyPreempt", json.getString("agent_execution_outcome"))
        assertEquals("SilencedBySystem", json.getString("mic_contract_state"))
        assertTrue(json.getBoolean("mic_contract_blocks_agent"))
    }

    @Test
    fun bridgeReportsExpiredDrivePayloadAsStaleAgentCommand() {
        val json = JSONObject()
        AgentExecutorBridgeFields.putInto(
            json = json,
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                micFields = capturingMic()
            ),
            payload = validPayload().copy(expiresAtMs = 50_000L),
            nowMs = 100_000L
        )

        assertEquals("AgentUnavailable", json.getString("agent_decision_authority"))
        assertFalse(json.getBoolean("agent_is_decision_authority"))
        assertEquals("FallbackRenderer", json.getString("watch_executor_role"))
        assertEquals("RejectStaleAgent", json.getString("agent_execution_outcome"))
        assertEquals("agent_payload_expired", json.getString("agent_execution_reason"))
        assertTrue(
            json.getJSONArray("agent_execution_evidence")
                .toStringList()
                .contains("expires_at_ms=50000")
        )
    }

    @Test
    fun selectorExecutesAgentUnlessLocalStateIsProtectedOverlay() {
        val payload = AgentFacePayload(
            headline = "Focus",
            message = "Stay on the task Agent chose.",
            mode = "focus",
            priority = "normal",
            watchFaceLines = listOf("Focus", "Task", "Now"),
            updatedAtMs = 99_000L
        )
        val nonProtected = WatchFaceDecisionSelector.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                micFields = capturingMic(),
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 110.0,
                    heartRateAtMs = 99_000L,
                    heartRateSampleQuality = "accepted"
                )
            ),
            payload = payload,
            nowMs = 100_000L
        )
        val cycling = WatchFaceDecisionSelector.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                micFields = capturingMic(),
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 128.0,
                    heartRateAtMs = 99_000L,
                    heartRateSampleQuality = "accepted"
                ),
                movementFields = StatusMovementFields(
                    activityState = "USER_ACTIVITY_BIKING",
                    activityAtMs = 99_000L
                )
            ),
            payload = payload,
            nowMs = 100_000L
        )

        assertEquals("agent_drive", nonProtected.presentation.mode)
        assertEquals("ExecuteAgent", nonProtected.agentExecutionDecision!!.outcome.name)
        assertEquals(CyclingHeartRateZonePolicy.MODE, cycling.dynamicCandidate!!.mode)
        assertEquals("ApplyLocalOverlay", cycling.agentExecutionDecision!!.outcome.name)
    }

    @Test
    fun presentationConvenienceApiUsesAgentExecutionPolicy() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                micFields = capturingMic(),
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 110.0,
                    heartRateAtMs = 99_000L,
                    heartRateSampleQuality = "accepted"
                )
            ),
            payload = validPayload(),
            nowMs = 100_000L
        )

        assertEquals("agent_drive", presentation.mode)
        assertEquals("Focus", presentation.title)
    }

    @Test
    fun selectorKeepsProtectedCriticalHeartRateOverlayAboveAgent() {
        val decision = WatchFaceDecisionSelector.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                micFields = capturingMic(),
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 124.0,
                    heartRateAtMs = 99_000L,
                    heartRateSampleQuality = "accepted"
                )
            ),
            payload = AgentFacePayload(
                headline = "Bring umbrella",
                message = "Rain starts near the commute.",
                mode = "weather",
                priority = "high",
                watchFaceLines = listOf("Bring umbrella", "Rain starts", "Commute"),
                dynamicContext = AgentFaceDynamicContext(
                    mode = "weather",
                    largeText = "RAIN",
                    headline = "Rain",
                    message = "Bring umbrella",
                    priority = 100,
                    watchFaceLines = listOf("RAIN", "Rain", "Bring umbrella")
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("heart_rate_critical", decision.localDynamicCandidate!!.mode)
        assertEquals("ApplyLocalOverlay", decision.agentExecutionDecision!!.outcome.name)
        assertEquals("heart_rate_critical", decision.dynamicCandidate!!.mode)
    }

    @Test
    fun dynamicFaceEventCarriesExecutorDecisionForJsonlAudit() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            micFields = capturingMic(),
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 110.0,
                heartRateAtMs = 99_000L,
                heartRateSampleQuality = "accepted"
            )
        )
        val payload = validPayload()
        val decision = WatchFaceDecisionSelector.select(status, payload, nowMs = 100_000L)
        val event = DynamicFaceEvent.toJson(
            state = decision.dynamicCandidate,
            status = status,
            payload = payload,
            nowMs = 100_000L,
            triggerEvent = "executor-jsonl-test",
            presentation = decision.presentation,
            competingDynamicState = decision.competingDynamicCandidate
        )

        assertEquals(1, event.getInt("agent_executor_schema_version"))
        assertEquals("Agent", event.getString("agent_decision_authority"))
        assertEquals("DirectAgentExecutor", event.getString("watch_executor_role"))
        assertEquals("ExecuteAgent", event.getString("agent_execution_outcome"))
        assertEquals("Capturing", event.getString("mic_contract_state"))
        assertEquals("Unknown", event.getString("movement_mode"))
        assertEquals(1, event.getInt("watchface_decision_trace_schema_version"))
        assertEquals("dynamic_face", event.getString("watchface_decision_trace_surface"))
        assertEquals("Agent", event.getString("watchface_decision_trace_owner"))
        assertEquals("ExecuteAgent", event.getString("watchface_decision_trace_outcome"))
        assertEquals("agent_primary_decision", event.getString("watchface_decision_trace_why"))
        assertEquals("DirectAgentExecutor", event.getString("watchface_decision_trace_executor_role"))
        assertTrue(event.getBoolean("watchface_decision_trace_agent_is_authority"))
        assertTrue(event.getBoolean("watchface_decision_trace_evidence_present"))
        assertTrue(event.has("watchface_decision_trace_visible_line_count"))
    }

    @Test
    fun complicationInsightEventCarriesExecutorDecisionForJsonlAudit() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            micFields = capturingMic(),
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 128.0,
                heartRateAtMs = 99_000L,
                heartRateSampleQuality = "accepted"
            ),
            movementFields = StatusMovementFields(
                activityState = "USER_ACTIVITY_BIKING",
                activityAtMs = 99_000L
            )
        )
        val payload = validPayload()
        val decision = WatchFaceDecisionSelector.select(status, payload, nowMs = 100_000L)
        val event = ComplicationInsightEvent.toJson(
            presentation = decision.presentation,
            status = status,
            payload = payload,
            nowMs = 100_000L,
            triggerEvent = "executor-complication-jsonl-test",
            candidateDynamicState = decision.dynamicCandidate,
            selectedDynamicState = decision.selectedDynamicFace,
            competingDynamicState = decision.competingDynamicCandidate
        )

        assertEquals(1, event.getInt("agent_executor_schema_version"))
        assertEquals("Agent", event.getString("agent_decision_authority"))
        assertEquals("JustInTimeOverlay", event.getString("watch_executor_role"))
        assertEquals("ApplyLocalOverlay", event.getString("agent_execution_outcome"))
        assertEquals("Cycling", event.getString("movement_mode"))
        assertTrue(event.getBoolean("movement_suppresses_mental_stress"))
        assertEquals(1, event.getInt("watchface_decision_trace_schema_version"))
        assertEquals("complication", event.getString("watchface_decision_trace_surface"))
        assertEquals("WatchOverlay", event.getString("watchface_decision_trace_owner"))
        assertEquals("ApplyLocalOverlay", event.getString("watchface_decision_trace_outcome"))
        assertEquals(
            "watch_just_in_time_overlay:live_cycling_zone_overlay",
            event.getString("watchface_decision_trace_why")
        )
        assertEquals(
            "JustInTimeOverlay",
            event.getString("watchface_decision_trace_executor_role")
        )
        assertTrue(event.getBoolean("watchface_decision_trace_local_overlay_present"))
        assertTrue(event.getInt("watchface_decision_trace_visible_line_count") > 0)
    }

    private fun validPayload() = AgentFacePayload(
        headline = "Focus",
        message = "Do the next useful thing.",
        mode = "focus",
        priority = "normal",
        feedbackKey = "focus-test",
        watchFaceLines = listOf("Focus", "Next useful thing", "Keep it concrete"),
        standingDirectives = listOf(
            AgentStandingDirective(
                name = "always_on_microphone",
                objective = "Keep the microphone capture path live.",
                priority = 100,
                cadenceMinutes = 15,
                requiredSignals = listOf("mic_contract", "unsilenced_audio_session"),
                feedbackKey = "directive-mic"
            ),
            AgentStandingDirective(
                name = "sensor_quality_and_stress",
                objective = "Collect HRV-backed stress confidence.",
                priority = 80,
                cadenceMinutes = 60,
                requiredSignals = listOf("accepted_hrv", "stress_components"),
                feedbackKey = "directive-stress"
            )
        ),
        updatedAtMs = 99_000L
    )

    private fun capturingMic() = StatusMicFields(
        recorderServiceRecording = true,
        audioRecordRecordingState = 3,
        audioRecordActive = true,
        micHardwareActive = true,
        micSessionPresent = true,
        micSessionActive = true
    )

    private fun JSONArray.toStringList(): List<String> =
        List(length()) { index -> getString(index) }
}
