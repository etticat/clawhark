package ai.etti.clawhark

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentUpdateBundleEventTest {
    @Test
    fun bundleTargetsAgentWithExecutorAndHealthEvidence() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 2,
            micFields = StatusMicFields(
                recorderServiceRecording = true,
                audioRecordRecordingState = 3,
                audioRecordActive = true,
                micHardwareActive = true,
                micSessionPresent = true,
                micSessionActive = true
            ),
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 91.0,
                heartRateAtMs = 99_000L,
                heartRateSampleQuality = "accepted"
            ),
            hrvFields = StatusHrvFields(
                hrvAvailable = true,
                hrvRmssdMs = 42.0,
                hrvAtMs = 99_000L,
                hrvSource = "sensor_type_heart_beat",
                hrvQuality = 0.9
            )
        )
        val payload = AgentFacePayload(
            headline = "Focus",
            message = "Do the next task",
            mode = "focus",
            watchFaceLines = listOf("Focus", "Do task", "Then stop"),
            standingDirectives = listOf(
                AgentStandingDirective(
                    name = "always_on_microphone",
                    objective = "Keep audio capture live.",
                    priority = 100,
                    cadenceMinutes = 15,
                    requiredSignals = listOf("mic_contract", "unsilenced_audio_session"),
                    feedbackKey = "directive-always-on-microphone"
                ),
                AgentStandingDirective(
                    name = "battery_16h",
                    objective = "Protect all-day battery without touching mic.",
                    priority = 95,
                    cadenceMinutes = 60,
                    requiredSignals = listOf(
                        "observed_drain_percent_per_hour",
                        "mic_governor_preserved",
                        "mic_runtime_proven",
                        "mic_preserved"
                    ),
                    feedbackKey = "directive-battery-16h"
                )
            ),
            items = listOf(
                AgentFaceItem(text = "Review cycling zone evidence", kind = "task")
            ),
            dynamicContext = AgentFaceDynamicContext(
                mode = "weather",
                headline = "Rain",
                message = "Take a jacket",
                evidence = listOf("Rain 07:35"),
                watchFaceLines = listOf("Rain", "Jacket", "Train")
            ),
            driveBacked = true,
            updatedAtMs = 98_000L
        )
        val decision = AgentExecutionPolicy.decide(
            status = status,
            payload = payload,
            nowMs = 100_000L
        )

        val json = AgentUpdateBundleEvent.toJson(
            decision = decision,
            status = status,
            payload = payload,
            nowMs = 100_000L,
            triggerEvent = "health-latest-updated",
            presentationMode = "focus",
            latestHealth = null,
            localDynamic = null,
            agentDynamic = null,
            selectedDynamic = null,
            competingDynamic = null
        )

        assertEquals("agent_update_bundle", json.getString("type"))
        assertEquals(1, json.getInt("agent_update_bundle_schema_version"))
        assertEquals("watch_executor_feedback", json.getString("agent_update_bundle_role"))
        assertEquals("agent", json.getString("agent_update_bundle_target"))
        assertEquals("Agent", json.getString("agent_decision_authority"))
        assertTrue(json.getBoolean("agent_is_decision_authority"))
        assertEquals("DirectAgentExecutor", json.getString("watch_executor_role"))
        assertEquals("ExecuteAgent", json.getString("agent_execution_outcome"))
        assertFalse(json.getBoolean("agent_update_bundle_contains_overlay"))
        assertEquals(2, json.getInt("agent_update_bundle_standing_directive_count"))
        assertTrue(
            json.getJSONArray("agent_update_bundle_standing_directive_names")
                .toStringList()
                .contains("always_on_microphone")
        )
        assertTrue(
            json.getJSONArray("agent_update_bundle_standing_directive_required_signals")
                .toStringList()
                .contains("observed_drain_percent_per_hour")
        )
        assertTrue(
            json.getJSONArray("agent_update_bundle_standing_directive_required_signals")
                .toStringList()
                .contains("mic_runtime_proven")
        )
        assertTrue(
            json.getJSONArray("agent_update_bundle_standing_directive_feedback_keys")
                .toStringList()
                .contains("directive-battery-16h")
        )
        assertEquals(91.0, json.getDouble("heart_rate_bpm"), 0.001)
        assertEquals(42.0, json.getDouble("hrv_rmssd_ms"), 0.001)
        assertTrue(json.getBoolean("mic_contract_capturing"))
        assertTrue(json.getBoolean("agent_update_bundle_compacted"))
        assertEquals(1, json.getInt("agent_update_bundle_compaction_version"))
        val omittedSources = json.getJSONArray("agent_update_bundle_omitted_sources").toStringList()
        assertTrue(omittedSources.contains("agent_face_standing_directives"))
        assertTrue(omittedSources.contains("agent_face_items"))
        assertTrue(omittedSources.contains("agent_face_dynamic_context_evidence"))
        assertTrue(omittedSources.contains("agent_face_dynamic_context_watchface_lines"))
        assertTrue(omittedSources.contains("watchface_decision_trace_evidence"))
        assertFalse(json.has("agent_face_standing_directives"))
        assertFalse(json.has("agent_face_items"))
        assertFalse(json.has("agent_face_dynamic_context_evidence"))
        assertFalse(json.has("agent_face_dynamic_context_watchface_lines"))
        assertFalse(json.has("watchface_decision_trace_evidence"))
        assertEquals(2, json.getInt("agent_face_standing_directive_count"))
        assertEquals(1, json.getInt("agent_face_item_count"))
        assertEquals(1, json.getInt("agent_face_dynamic_context_evidence_count"))
        assertEquals(3, json.getInt("agent_face_dynamic_context_watchface_line_count"))
        assertEquals(1, json.getInt("watchface_decision_trace_schema_version"))
        assertEquals("agent_update_bundle", json.getString("watchface_decision_trace_surface"))
        assertEquals("Agent", json.getString("watchface_decision_trace_owner"))
        assertEquals("ExecuteAgent", json.getString("watchface_decision_trace_outcome"))
        assertTrue(json.getBoolean("watchface_decision_trace_agent_is_authority"))
        assertTrue(json.getBoolean("watchface_decision_trace_agent_present"))
        assertTrue(json.getBoolean("watchface_decision_trace_payload_drive_backed"))
        assertFalse(json.getBoolean("watchface_decision_trace_payload_expired"))
        assertTrue(json.getInt("watchface_decision_trace_visible_line_count") >= AgentFaceVisibleLines.MIN_LINES)
        assertTrue(json.getInt("watchface_decision_trace_evidence_count") >= AgentFaceVisibleLines.MIN_LINES)
    }

    @Test
    fun bundlePreservesActualCandidateForPriorityLearning() {
        val status = ClawHarkStatus(recording = true, pendingChunks = 0)
        val payload = AgentFacePayload(
            headline = "Focus block",
            message = "Choose the next concrete action.",
            priority = "80",
            feedbackKey = "root-focus-feedback",
            updatedAtMs = 99_000L,
            watchFaceLines = listOf("Focus block", "Choose next action", "Send one reply")
        )
        val localCandidate = DynamicFaceState(
            mode = "heart_rate_attention",
            priority = 64,
            largeText = "HR 101",
            headline = "Heart rate up",
            message = "Notice context.",
            accentColor = 0xFFFFC04D.toInt(),
            backgroundColor = 0xFF111006.toInt(),
            metricScale = 1.08f,
            evidence = listOf("HR 101")
        )
        val decision = AgentExecutionDecision(
            owner = AgentExecutionOwner.Agent,
            outcome = AgentExecutionOutcome.ExecuteAgent,
            requestedMode = "focus",
            executedMode = "agent_drive",
            feedbackKey = "root-focus-feedback",
            reason = "agent_primary_decision",
            evidence = emptyList(),
            decisionAuthority = AgentDecisionAuthority.Agent,
            executorRole = WatchExecutorRole.DirectAgentExecutor
        )

        val json = AgentUpdateBundleEvent.toJson(
            decision = decision,
            status = status,
            payload = payload,
            nowMs = 100_000L,
            triggerEvent = "complication-refresh",
            presentationMode = "agent_drive",
            latestHealth = null,
            localDynamic = localCandidate,
            agentDynamic = null,
            candidateDynamic = localCandidate,
            selectedDynamic = null,
            competingDynamic = null
        )

        assertEquals("selected_drive", json.getString("agent_face_priority_selection_outcome"))
        assertEquals(
            "heart_rate_attention",
            json.getString("agent_face_priority_selection_competing_mode")
        )
        assertEquals(64, json.getInt("agent_face_priority_selection_competing_priority"))
        assertEquals("local", json.getString("agent_face_priority_selection_competing_priority_source"))
        val rootFeedback = json.getJSONArray("agent_face_priority_feedback_events").getJSONObject(0)
        assertEquals("root-focus-feedback", rootFeedback.getString("feedback_key"))
        assertEquals("selected_drive", rootFeedback.getString("outcome"))
    }

    @Test
    fun cadenceAllowsChangesImmediatelyAndOtherwiseUsesThirtyMinutes() {
        val signature = "ExecuteAgent|focus"

        assertTrue(
            AgentUpdateBundleEvent.shouldEmit(
                nowMs = 100_000L,
                lastAtMs = 0L,
                currentSignature = signature,
                lastSignature = null
            )
        )
        assertFalse(
            AgentUpdateBundleEvent.shouldEmit(
                nowMs = 110_000L,
                lastAtMs = 100_000L,
                currentSignature = signature,
                lastSignature = signature
            )
        )
        assertTrue(
            AgentUpdateBundleEvent.shouldEmit(
                nowMs = 100_000L + RecorderBatteryLifePolicy.AGENT_UPDATE_BUNDLE_EMIT_INTERVAL_MS,
                lastAtMs = 100_000L,
                currentSignature = signature,
                lastSignature = signature
            )
        )
    }

    @Test
    fun signatureChangesGateOnTransitionMinInterval() {
        val signature = "ExecuteAgent|focus"
        val other = "ExecuteAgent|other"

        // Signature change within transition min interval is suppressed.
        assertFalse(
            AgentUpdateBundleEvent.shouldEmit(
                nowMs = 100_000L + 10_000L,
                lastAtMs = 100_000L,
                currentSignature = other,
                lastSignature = signature
            )
        )
        // Signature change after transition min interval is allowed.
        assertTrue(
            AgentUpdateBundleEvent.shouldEmit(
                nowMs = 100_000L + AgentUpdateBundleEvent.TRANSITION_EMIT_MIN_INTERVAL_MS,
                lastAtMs = 100_000L,
                currentSignature = other,
                lastSignature = signature
            )
        )
    }

    @Test
    fun safetyPreemptBypassesTransitionThrottleButNotSignatureReemit() {
        val safetySignature = "SafetyPreempt|mic_silenced_by_system"
        // Safety transition within the transition min interval still emits...
        assertTrue(
            AgentUpdateBundleEvent.shouldEmit(
                nowMs = 110_000L,
                lastAtMs = 100_000L,
                currentSignature = safetySignature,
                lastSignature = "ExecuteAgent|focus",
                decisionOutcome = AgentExecutionOutcome.SafetyPreempt,
                lastEmitAtMsForSignature = null
            )
        )
        // ...but if the same safety signature just emitted, it is throttled.
        assertFalse(
            AgentUpdateBundleEvent.shouldEmit(
                nowMs = 120_000L,
                lastAtMs = 110_000L,
                currentSignature = safetySignature,
                lastSignature = "ExecuteAgent|focus",
                decisionOutcome = AgentExecutionOutcome.SafetyPreempt,
                lastEmitAtMsForSignature = 100_000L
            )
        )
        // After SAFETY_SIGNATURE_REEMIT_MIN_INTERVAL_MS, the same safety
        // signature may bypass again.
        assertTrue(
            AgentUpdateBundleEvent.shouldEmit(
                nowMs = 100_000L + AgentUpdateBundleEvent.SAFETY_SIGNATURE_REEMIT_MIN_INTERVAL_MS,
                lastAtMs = 100_000L + AgentUpdateBundleEvent.SAFETY_SIGNATURE_REEMIT_MIN_INTERVAL_MS - 10_000L,
                currentSignature = safetySignature,
                lastSignature = "ExecuteAgent|focus",
                decisionOutcome = AgentExecutionOutcome.SafetyPreempt,
                lastEmitAtMsForSignature = 100_000L
            )
        )
    }

    @Test
    fun signatureChangesWhenStandingDirectiveLearningKeyChanges() {
        val decision = AgentExecutionDecision(
            owner = AgentExecutionOwner.Agent,
            outcome = AgentExecutionOutcome.ExecuteAgent,
            requestedMode = "focus",
            executedMode = "focus",
            feedbackKey = "focus",
            reason = "agent_primary_decision",
            evidence = emptyList(),
            decisionAuthority = AgentDecisionAuthority.Agent,
            executorRole = WatchExecutorRole.DirectAgentExecutor
        )
        val first = AgentUpdateBundleEvent.signature(
            decision = decision,
            presentationMode = "focus",
            localDynamic = null,
            agentDynamic = null,
            payload = directivePayload("directive-one")
        )
        val second = AgentUpdateBundleEvent.signature(
            decision = decision,
            presentationMode = "focus",
            localDynamic = null,
            agentDynamic = null,
            payload = directivePayload("directive-two")
        )

        assertTrue(first != second)
    }

    @Test
    fun signatureChangesWhenStandingDirectiveRequiredSignalsChange() {
        val decision = AgentExecutionDecision(
            owner = AgentExecutionOwner.Agent,
            outcome = AgentExecutionOutcome.ExecuteAgent,
            requestedMode = "focus",
            executedMode = "focus",
            feedbackKey = "focus",
            reason = "agent_primary_decision",
            evidence = emptyList(),
            decisionAuthority = AgentDecisionAuthority.Agent,
            executorRole = WatchExecutorRole.DirectAgentExecutor
        )
        val first = AgentUpdateBundleEvent.signature(
            decision = decision,
            presentationMode = "focus",
            localDynamic = null,
            agentDynamic = null,
            payload = directivePayload(
                feedbackKey = "directive-drive-control-plane-integrity",
                requiredSignals = listOf("payload_fingerprint_verified")
            )
        )
        val second = AgentUpdateBundleEvent.signature(
            decision = decision,
            presentationMode = "focus",
            localDynamic = null,
            agentDynamic = null,
            payload = directivePayload(
                feedbackKey = "directive-drive-control-plane-integrity",
                requiredSignals = listOf("payload_fingerprint_verified", "marker_payload_sha256")
            )
        )

        assertTrue(first != second)
    }

    @Test
    fun signatureIgnoresVolatileLocalDynamicAndPayloadTimestamps() {
        val decision = AgentExecutionDecision(
            owner = AgentExecutionOwner.Agent,
            outcome = AgentExecutionOutcome.ExecuteAgent,
            requestedMode = "focus",
            executedMode = "focus",
            feedbackKey = "focus",
            reason = "agent_primary_decision",
            evidence = emptyList(),
            decisionAuthority = AgentDecisionAuthority.Agent,
            executorRole = WatchExecutorRole.DirectAgentExecutor
        )

        fun local(mode: String, priority: Int) = DynamicFaceState(
            mode = mode,
            priority = priority,
            largeText = "HR",
            headline = "Heart rate",
            message = "rising",
            accentColor = 0,
            backgroundColor = 0,
            metricScale = 1f,
            evidence = listOf("hr=128")
        )

        val first = AgentUpdateBundleEvent.signature(
            decision = decision,
            presentationMode = "focus",
            localDynamic = local("hr_recent_rise", 60),
            agentDynamic = null,
            payload = directivePayload("directive-one").copy(
                updatedAtMs = 98_000L,
                expiresAtMs = 99_000L
            )
        )
        val second = AgentUpdateBundleEvent.signature(
            decision = decision,
            presentationMode = "focus",
            localDynamic = local("hr_elevated", 64),
            agentDynamic = null,
            payload = directivePayload("directive-one").copy(
                updatedAtMs = 103_000L,
                expiresAtMs = 104_000L
            )
        )

        assertEquals(first, second)
    }

    private fun directivePayload(
        feedbackKey: String,
        requiredSignals: List<String> = listOf("payload_fingerprint_verified")
    ) = AgentFacePayload(
        headline = "Focus",
        message = "Do the next task",
        mode = "focus",
        watchFaceLines = listOf("Focus", "Do task", "Then stop"),
        standingDirectives = listOf(
            AgentStandingDirective(
                name = "drive_control_plane_integrity",
                objective = "Keep Drive decisions learnable.",
                requiredSignals = requiredSignals,
                feedbackKey = feedbackKey
            )
        )
    )

    private fun JSONArray.toStringList(): List<String> =
        List(length()) { index -> getString(index) }
}
