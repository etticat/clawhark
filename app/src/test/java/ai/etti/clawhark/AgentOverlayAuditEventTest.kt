package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentOverlayAuditEventTest {
    @Test
    fun emitsBossEmployeeBoundaryWhenWatchAppliesLiveOverlay() {
        val local = DynamicFaceState(
            mode = CyclingHeartRateZonePolicy.MODE,
            priority = 96,
            largeText = "Z2",
            headline = "Zone 2",
            message = "Ease into target",
            accentColor = 0,
            backgroundColor = 0,
            metricScale = 1f,
            evidence = listOf("cycling", "hr=128")
        )
        val agent = DynamicFaceState(
            mode = "agent_focus",
            priority = 80,
            largeText = "FOCUS",
            headline = "Focus",
            message = "Do the next task",
            accentColor = 0,
            backgroundColor = 0,
            metricScale = 1f,
            evidence = listOf("calendar"),
            prioritySource = "agent"
        )
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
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
                heartRateBpm = 128.0,
                heartRateAtMs = 99_000L,
                heartRateSampleQuality = "accepted"
            ),
            movementFields = StatusMovementFields(
                activityState = "USER_ACTIVITY_BIKING",
                activityAtMs = 99_000L
            )
        )
        val payload = AgentFacePayload(
            headline = "Focus",
            message = "Do the next task",
            mode = "focus",
            watchFaceLines = listOf("Focus", "Do task", "Then stop"),
            driveBacked = true,
            updatedAtMs = 98_000L
        )
        val decision = AgentExecutionPolicy.decide(
            status = status,
            payload = payload,
            nowMs = 100_000L,
            localDynamic = local,
            agentDynamic = agent
        )

        val json = AgentOverlayAuditEvent.toJson(
            decision = decision,
            status = status,
            payload = payload,
            nowMs = 100_000L,
            triggerEvent = "health-latest-updated",
            presentationMode = CyclingHeartRateZonePolicy.MODE,
            localDynamic = local,
            agentDynamic = agent,
            selectedDynamic = local,
            competingDynamic = agent
        )

        assertTrue(AgentOverlayAuditEvent.shouldEmit(decision))
        assertEquals("agent_overlay_audit", json.getString("type"))
        assertEquals(1, json.getInt("agent_overlay_audit_schema_version"))
        assertTrue(json.getBoolean("agent_overlay_required"))
        assertTrue(json.getBoolean("agent_overlay_jit_overlay"))
        assertFalse(json.getBoolean("agent_overlay_safety_preempt"))
        assertEquals("Agent", json.getString("agent_overlay_decision_authority"))
        assertTrue(json.getBoolean("agent_overlay_agent_is_authority"))
        assertEquals("WatchOverlay", json.getString("agent_overlay_owner"))
        assertEquals("ApplyLocalOverlay", json.getString("agent_overlay_outcome"))
        assertEquals("JustInTimeOverlay", json.getString("agent_overlay_executor_role"))
        assertEquals("live_cycling_zone_overlay", json.getString("agent_overlay_reason"))
        assertEquals(CyclingHeartRateZonePolicy.MODE, json.getString("agent_overlay_local_mode"))
        assertEquals("agent_focus", json.getString("agent_overlay_agent_mode"))
        assertEquals(CyclingHeartRateZonePolicy.MODE, json.getString("agent_overlay_selected_mode"))
        assertEquals("ApplyLocalOverlay", json.getString("agent_execution_outcome"))
        assertEquals("JustInTimeOverlay", json.getString("watch_executor_role"))
        assertEquals("Cycling", json.getString("movement_mode"))
        assertTrue(json.getBoolean("movement_suppresses_mental_stress"))
        assertEquals(0, json.getInt("agent_overlay_suppressed_transitions"))
        assertEquals(0, json.getInt("agent_overlay_suppressed_signatures"))
        assertFalse(json.has("agent_overlay_suppressed_since_ms"))

        val jsonWithSuppressed = AgentOverlayAuditEvent.toJson(
            decision = decision,
            status = status,
            payload = payload,
            nowMs = 100_000L,
            triggerEvent = "health-latest-updated",
            presentationMode = CyclingHeartRateZonePolicy.MODE,
            localDynamic = local,
            agentDynamic = agent,
            selectedDynamic = local,
            competingDynamic = agent,
            suppressedTransitions = 7,
            suppressedSignatures = 2,
            suppressedSinceMs = 96_000L
        )
        assertEquals(7, jsonWithSuppressed.getInt("agent_overlay_suppressed_transitions"))
        assertEquals(2, jsonWithSuppressed.getInt("agent_overlay_suppressed_signatures"))
        assertEquals(96_000L, jsonWithSuppressed.getLong("agent_overlay_suppressed_since_ms"))
    }

    @Test
    fun directAgentExecutionEmitsNoOverlayAuditRowForAgentFeedback() {
        val decision = AgentExecutionDecision(
            owner = AgentExecutionOwner.Agent,
            outcome = AgentExecutionOutcome.ExecuteAgent,
            requestedMode = "focus",
            executedMode = "focus",
            feedbackKey = "focus-key",
            reason = "agent_primary_decision",
            evidence = listOf("Focus"),
            decisionAuthority = AgentDecisionAuthority.Agent,
            executorRole = WatchExecutorRole.DirectAgentExecutor
        )
        val payload = AgentFacePayload(
            headline = "Focus",
            message = "Do the next task",
            watchFaceLines = listOf("Focus", "Do task", "Then report"),
            driveBacked = true,
            updatedAtMs = 98_000L
        )

        val json = AgentOverlayAuditEvent.toJson(
            decision = decision,
            status = ClawHarkStatus(recording = true, pendingChunks = 0),
            payload = payload,
            nowMs = 100_000L,
            triggerEvent = "health-latest-updated",
            presentationMode = "focus",
            localDynamic = null,
            agentDynamic = DynamicFaceState(
                mode = "agent_focus",
                priority = 80,
                largeText = "FOCUS",
                headline = "Focus",
                message = "Do the next task",
                accentColor = 0,
                backgroundColor = 0,
                metricScale = 1f,
                evidence = listOf("Focus"),
                prioritySource = "agent"
            ),
            selectedDynamic = null,
            competingDynamic = null
        )

        assertTrue(AgentOverlayAuditEvent.shouldEmit(decision))
        assertFalse(json.getBoolean("agent_overlay_required"))
        assertFalse(json.getBoolean("agent_overlay_jit_overlay"))
        assertEquals("ExecuteAgent", json.getString("agent_overlay_outcome"))
        assertEquals("DirectAgentExecutor", json.getString("agent_overlay_executor_role"))
        assertEquals("Agent", json.getString("agent_overlay_decision_authority"))
        assertTrue(json.getBoolean("agent_overlay_agent_is_authority"))
        assertEquals("agent_overlay_audit", json.getString("watchface_decision_trace_surface"))
        assertEquals("ExecuteAgent", json.getString("watchface_decision_trace_outcome"))
        assertTrue(json.getBoolean("watchface_decision_trace_agent_is_authority"))
    }

    @Test
    fun cadenceEmitsFirstChangedAndKeepaliveOverlayAuditRowsForAgentBoundary() {
        val decision = AgentExecutionDecision(
            owner = AgentExecutionOwner.WatchOverlay,
            outcome = AgentExecutionOutcome.ApplyLocalOverlay,
            requestedMode = "focus",
            executedMode = CyclingHeartRateZonePolicy.MODE,
            feedbackKey = "focus-key",
            reason = "live_cycling_zone_overlay",
            evidence = listOf("cycling", "hr=128"),
            decisionAuthority = AgentDecisionAuthority.Agent,
            executorRole = WatchExecutorRole.JustInTimeOverlay
        )
        val signature = AgentOverlayAuditEvent.signature(
            decision = decision,
            presentationMode = CyclingHeartRateZonePolicy.MODE,
            localDynamic = DynamicFaceState(
                mode = CyclingHeartRateZonePolicy.MODE,
                priority = 96,
                largeText = "Z2",
                headline = "Zone 2",
                message = "Ease into target",
                accentColor = 0,
                backgroundColor = 0,
                metricScale = 1f,
                evidence = listOf("cycling")
            ),
            agentDynamic = null,
            selectedDynamic = null,
            competingDynamic = null,
            payload = AgentFacePayload(headline = "Focus", message = "Do the next task")
        )

        assertTrue(
            AgentOverlayAuditEvent.shouldEmit(
                decision = decision,
                nowMs = 100_000L,
                lastAtMs = 0L,
                currentSignature = signature,
                lastSignature = null
            )
        )
        assertFalse(
            AgentOverlayAuditEvent.shouldEmit(
                decision = decision,
                nowMs = 110_000L,
                lastAtMs = 100_000L,
                currentSignature = signature,
                lastSignature = signature
            )
        )
        // Non-safety transition flaps within the spacing window are suppressed.
        assertFalse(
            AgentOverlayAuditEvent.shouldEmit(
                decision = decision,
                nowMs = 110_000L,
                lastAtMs = 100_000L,
                currentSignature = "$signature|changed",
                lastSignature = signature
            )
        )
        assertTrue(
            AgentOverlayAuditEvent.shouldEmit(
                decision = decision,
                nowMs = 100_000L + AgentOverlayAuditEvent.TRANSITION_EMIT_MIN_INTERVAL_MS,
                lastAtMs = 100_000L,
                currentSignature = "$signature|changed",
                lastSignature = signature
            )
        )
        assertTrue(
            AgentOverlayAuditEvent.shouldEmit(
                decision = decision,
                nowMs = 100_000L + RecorderBatteryLifePolicy.AGENT_UPDATE_BUNDLE_EMIT_INTERVAL_MS,
                lastAtMs = 100_000L,
                currentSignature = signature,
                lastSignature = signature
            )
        )
    }

    @Test
    fun safetyPreemptTransitionBypassesSpacingOncePerSignature() {
        val safetyDecision = AgentExecutionDecision(
            owner = AgentExecutionOwner.WatchSafety,
            outcome = AgentExecutionOutcome.SafetyPreempt,
            requestedMode = "focus",
            executedMode = "SilencedBySystem",
            feedbackKey = "safety-key",
            reason = "mic_silenced_by_system",
            evidence = listOf("mic_silenced"),
            decisionAuthority = AgentDecisionAuthority.Agent,
            executorRole = WatchExecutorRole.SafetyRecovery
        )
        // Fresh safety signature bypasses the transition spacing.
        assertTrue(
            AgentOverlayAuditEvent.shouldEmit(
                decision = safetyDecision,
                nowMs = 110_000L,
                lastAtMs = 100_000L,
                currentSignature = "safety-signature",
                lastSignature = "other-signature",
                lastEmitAtMsForSignature = null
            )
        )
        // Same safety signature seen recently is throttled.
        assertFalse(
            AgentOverlayAuditEvent.shouldEmit(
                decision = safetyDecision,
                nowMs = 110_000L,
                lastAtMs = 100_000L,
                currentSignature = "safety-signature",
                lastSignature = "other-signature",
                lastEmitAtMsForSignature = 90_000L
            )
        )
        // Same safety signature re-emits after the per-signature interval.
        assertTrue(
            AgentOverlayAuditEvent.shouldEmit(
                decision = safetyDecision,
                nowMs = 90_000L + AgentOverlayAuditEvent.SAFETY_SIGNATURE_REEMIT_MIN_INTERVAL_MS,
                lastAtMs = 90_000L + AgentOverlayAuditEvent.SAFETY_SIGNATURE_REEMIT_MIN_INTERVAL_MS - 10_000L,
                currentSignature = "safety-signature",
                lastSignature = "other-signature",
                lastEmitAtMsForSignature = 90_000L
            )
        )
        // Non-safety overlay flaps may not bypass spacing even with no signature history.
        val overlayDecision = safetyDecision.copy(
            owner = AgentExecutionOwner.WatchOverlay,
            outcome = AgentExecutionOutcome.ApplyLocalOverlay,
            executedMode = "heart_rate_critical",
            reason = "protected_live_local_overlay",
            executorRole = WatchExecutorRole.JustInTimeOverlay
        )
        assertFalse(
            AgentOverlayAuditEvent.shouldEmit(
                decision = overlayDecision,
                nowMs = 110_000L,
                lastAtMs = 100_000L,
                currentSignature = "overlay-signature",
                lastSignature = "other-signature",
                lastEmitAtMsForSignature = null
            )
        )
    }

    @Test
    fun signatureIgnoresVolatileEvidenceLocalDynamicAndPayloadTimestamps() {
        fun decision(evidence: List<String>) = AgentExecutionDecision(
            owner = AgentExecutionOwner.Fallback,
            outcome = AgentExecutionOutcome.RejectStaleAgent,
            requestedMode = "focus",
            executedMode = "health_fallback",
            feedbackKey = "focus-key",
            reason = "agent_payload_expired",
            evidence = evidence,
            decisionAuthority = AgentDecisionAuthority.AgentUnavailable,
            executorRole = WatchExecutorRole.FallbackRenderer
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

        val first = AgentOverlayAuditEvent.signature(
            decision = decision(listOf("drive_backed=true", "now_ms=100000")),
            presentationMode = "health_fallback",
            localDynamic = local("hr_recent_rise", 60),
            agentDynamic = null,
            selectedDynamic = local("hr_recent_rise", 60),
            competingDynamic = null,
            payload = AgentFacePayload(
                headline = "Focus",
                message = "Do the next task",
                driveBacked = true,
                updatedAtMs = 98_000L,
                expiresAtMs = 99_000L
            )
        )
        val second = AgentOverlayAuditEvent.signature(
            decision = decision(listOf("drive_backed=true", "now_ms=105000")),
            presentationMode = "health_fallback",
            localDynamic = local("hr_elevated", 64),
            agentDynamic = null,
            selectedDynamic = local("hr_elevated", 64),
            competingDynamic = null,
            payload = AgentFacePayload(
                headline = "Focus",
                message = "Do the next task",
                driveBacked = true,
                updatedAtMs = 103_000L,
                expiresAtMs = 104_000L
            )
        )

        assertEquals(first, second)
    }

    @Test
    fun signatureChangesWhenDecisionOutcomeOrExecutedModeChanges() {
        fun decision(outcome: AgentExecutionOutcome, executedMode: String) = AgentExecutionDecision(
            owner = AgentExecutionOwner.Fallback,
            outcome = outcome,
            requestedMode = "focus",
            executedMode = executedMode,
            feedbackKey = "focus-key",
            reason = "agent_payload_expired",
            evidence = emptyList(),
            decisionAuthority = AgentDecisionAuthority.AgentUnavailable,
            executorRole = WatchExecutorRole.FallbackRenderer
        )

        fun signatureOf(outcome: AgentExecutionOutcome, executedMode: String) =
            AgentOverlayAuditEvent.signature(
                decision = decision(outcome, executedMode),
                presentationMode = "health_fallback",
                localDynamic = null,
                agentDynamic = null,
                selectedDynamic = null,
                competingDynamic = null,
                payload = AgentFacePayload(headline = "Focus", message = "Do the next task")
            )

        val base = signatureOf(AgentExecutionOutcome.RejectStaleAgent, "health_fallback")
        assertTrue(base != signatureOf(AgentExecutionOutcome.FallbackNoAgent, "health_fallback"))
        assertTrue(base != signatureOf(AgentExecutionOutcome.RejectStaleAgent, "stress_elevated"))
    }
}
