package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentExecutionPolicyTest {
    @Test
    fun validAgentContentIsPrimaryWhenLocalSignalIsNotProtected() {
        val decision = AgentExecutionPolicy.decide(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                micFields = capturingMic(),
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 101.0,
                    heartRateAtMs = 99_000L,
                    heartRateSampleQuality = "accepted"
                )
            ),
            payload = validPayload(priority = "normal"),
            nowMs = 100_000L,
            localDynamic = DynamicFaceState(
                mode = "heart_rate_attention",
                priority = 64,
                largeText = "HR 101",
                headline = "HR up",
                message = "Check context",
                accentColor = 0,
                backgroundColor = 0,
                metricScale = 1f,
                evidence = listOf("HR 101")
            )
        )

        assertEquals(AgentExecutionOwner.Agent, decision.owner)
        assertEquals(AgentExecutionOutcome.ExecuteAgent, decision.outcome)
        assertEquals("focus", decision.executedMode)
    }

    @Test
    fun validAgentContentWithoutFeedbackKeyGetsStableGeneratedKey() {
        val decision = AgentExecutionPolicy.decide(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                micFields = capturingMic()
            ),
            payload = validPayload(priority = "normal").copy(feedbackKey = null),
            nowMs = 100_000L
        )

        assertEquals(AgentExecutionOutcome.ExecuteAgent, decision.outcome)
        assertEquals("auto-agent-focus", decision.feedbackKey)
    }

    @Test
    fun micSafetyPreemptsEvenHighPriorityAgent() {
        val decision = AgentExecutionPolicy.decide(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                micFields = StatusMicFields(
                    recorderServiceRecording = true,
                    audioRecordActive = true,
                    micSilencedBySystem = true
                )
            ),
            payload = validPayload(priority = "critical"),
            nowMs = 100_000L
        )

        assertEquals(AgentExecutionOwner.WatchSafety, decision.owner)
        assertEquals(AgentExecutionOutcome.SafetyPreempt, decision.outcome)
        assertEquals("mic_silenced_by_system", decision.reason)
        assertEquals("focus-test", decision.feedbackKey)
    }

    @Test
    fun cyclingBecomesJustInTimeOverlayOverAgent() {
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
        val decision = AgentExecutionPolicy.decide(
            status = status,
            payload = validPayload(priority = "normal"),
            nowMs = 100_000L
        )

        assertEquals(AgentExecutionOwner.WatchOverlay, decision.owner)
        assertEquals(AgentExecutionOutcome.ApplyLocalOverlay, decision.outcome)
        assertEquals(CyclingHeartRateZonePolicy.MODE, decision.executedMode)
        assertEquals("live_cycling_zone_overlay", decision.reason)
    }

    @Test
    fun protectedCriticalHeartRateRemainsJustInTimeOverlay() {
        val local = DynamicFaceState(
            mode = "heart_rate_critical",
            priority = 96,
            largeText = "HR 124",
            headline = "High HR",
            message = "Immediate local safety evidence",
            accentColor = 0,
            backgroundColor = 0,
            metricScale = 1f,
            evidence = listOf("HR 124")
        )
        val decision = AgentExecutionPolicy.decide(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                micFields = capturingMic()
            ),
            payload = validPayload(priority = "critical"),
            nowMs = 100_000L,
            localDynamic = local,
            agentDynamic = DynamicFaceState(
                mode = "agent_weather",
                priority = 100,
                largeText = "RAIN",
                headline = "Rain",
                message = "Bring umbrella",
                accentColor = 0,
                backgroundColor = 0,
                metricScale = 1f,
                evidence = listOf("Rain"),
                prioritySource = "agent"
            )
        )

        assertEquals(AgentExecutionOwner.WatchOverlay, decision.owner)
        assertEquals(AgentExecutionOutcome.ApplyLocalOverlay, decision.outcome)
        assertEquals("heart_rate_critical", decision.executedMode)
    }

    @Test
    fun invalidAgentFallsBackInsteadOfPretendingItIsInControl() {
        val decision = AgentExecutionPolicy.decide(
            status = ClawHarkStatus(recording = true, pendingChunks = 0, micFields = capturingMic()),
            payload = AgentFacePayload(
                headline = "",
                message = "",
                mode = "empty",
                driveBacked = true
            ),
            nowMs = 100_000L
        )

        assertEquals(AgentExecutionOwner.Fallback, decision.owner)
        assertEquals(AgentExecutionOutcome.FallbackNoAgent, decision.outcome)
        assertEquals("auto-fallback-empty-health-fallback", decision.feedbackKey)
        assertTrue(decision.evidence.contains("visible_lines=0"))
    }

    @Test
    fun expiredDrivePayloadIsRejectedAsStaleAgentBeforeMissingLineFallback() {
        val decision = AgentExecutionPolicy.decide(
            status = ClawHarkStatus(recording = true, pendingChunks = 0, micFields = capturingMic()),
            payload = validPayload(priority = "critical").copy(expiresAtMs = 50_000L),
            nowMs = 100_000L
        )

        assertEquals(AgentExecutionOwner.Fallback, decision.owner)
        assertEquals(AgentExecutionOutcome.RejectStaleAgent, decision.outcome)
        assertEquals(AgentDecisionAuthority.AgentUnavailable, decision.decisionAuthority)
        assertEquals(WatchExecutorRole.FallbackRenderer, decision.executorRole)
        assertEquals("agent_payload_expired", decision.reason)
        assertTrue(decision.evidence.contains("expires_at_ms=50000"))
        assertTrue(decision.evidence.contains("content_lines=3"))
    }

    private fun validPayload(priority: String) = AgentFacePayload(
        headline = "Focus",
        message = "Do the next useful thing.",
        mode = "focus",
        priority = priority,
        feedbackKey = "focus-test",
        watchFaceLines = listOf("Focus", "Next useful thing", "Keep it concrete"),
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
}
