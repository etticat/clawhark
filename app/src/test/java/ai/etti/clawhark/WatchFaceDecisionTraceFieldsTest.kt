package ai.etti.clawhark

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchFaceDecisionTraceFieldsTest {
    @Test
    fun rootDrivePayloadCountsAsAgentCandidateWithoutDynamicContext() {
        val now = 100_000L
        val payload = AgentFacePayload(
            headline = "Focus",
            message = "Do the next task Agent chose.",
            mode = "focus",
            priority = "normal",
            feedbackKey = "root-focus-proof",
            updatedAtMs = now - 1_000L,
            expiresAtMs = now + 10 * 60 * 1000L,
            watchFaceLines = listOf("Focus", "Next task", "Now"),
            dynamicContext = null
        )
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            micFields = StatusMicFields(
                recorderServiceRecording = true,
                audioRecordActive = true,
                micHardwareActive = true,
                micSessionPresent = true,
                micSessionActive = true,
                micSessionObservable = true
            )
        )
        val decision = WatchFaceDecisionSelector.select(status, payload, now)
        val trace = JSONObject()

        WatchFaceDecisionTraceFields.putInto(
            json = trace,
            surface = "dynamic_face_latest",
            presentation = decision.presentation,
            status = status,
            payload = payload,
            nowMs = now,
            candidateDynamicState = decision.dynamicCandidate,
            selectedDynamicState = decision.selectedDynamicFace,
            competingDynamicState = decision.competingDynamicCandidate,
            localDynamic = decision.localDynamicCandidate,
            agentDynamic = decision.agentDynamicCandidate,
            executionDecision = decision.agentExecutionDecision
        )

        assertEquals("ExecuteAgent", trace.getString("watchface_decision_trace_outcome"))
        assertEquals("Agent", trace.getString("watchface_decision_trace_decision_authority"))
        assertTrue(trace.getBoolean("watchface_decision_trace_agent_is_authority"))
        assertTrue(trace.getBoolean("watchface_decision_trace_agent_present"))
        assertFalse(trace.getBoolean("watchface_decision_trace_agent_dynamic_present"))
        assertTrue(trace.getBoolean("watchface_decision_trace_payload_drive_backed"))
        assertFalse(trace.getBoolean("watchface_decision_trace_payload_expired"))
        assertEquals("root-focus-proof", trace.getString("watchface_decision_trace_feedback_key"))
        assertTrue(trace.getInt("watchface_decision_trace_visible_line_count") >= AgentFaceVisibleLines.MIN_LINES)
        assertTrue(trace.getInt("watchface_decision_trace_evidence_count") >= AgentFaceVisibleLines.MIN_LINES)
    }

    @Test
    fun traceKeepsGeneratedFeedbackKeyWhenPayloadOmitsOne() {
        val now = 100_000L
        val payload = AgentFacePayload(
            headline = "Focus",
            message = "Do the next task Agent chose.",
            mode = "focus",
            priority = "normal",
            updatedAtMs = now - 1_000L,
            watchFaceLines = listOf("Focus", "Next task", "Now")
        )
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            micFields = StatusMicFields(
                recorderServiceRecording = true,
                audioRecordActive = true,
                micHardwareActive = true,
                micSessionPresent = true,
                micSessionActive = true,
                micSessionObservable = true
            )
        )
        val decision = WatchFaceDecisionSelector.select(status, payload, now)
        val trace = JSONObject()

        WatchFaceDecisionTraceFields.putInto(
            json = trace,
            surface = "dynamic_face_latest",
            presentation = decision.presentation,
            status = status,
            payload = payload,
            nowMs = now,
            candidateDynamicState = decision.dynamicCandidate,
            selectedDynamicState = decision.selectedDynamicFace,
            competingDynamicState = decision.competingDynamicCandidate,
            localDynamic = decision.localDynamicCandidate,
            agentDynamic = decision.agentDynamicCandidate,
            executionDecision = decision.agentExecutionDecision
        )

        assertEquals("ExecuteAgent", trace.getString("watchface_decision_trace_outcome"))
        assertEquals("auto-agent-focus", trace.getString("watchface_decision_trace_feedback_key"))
        assertTrue(trace.getBoolean("watchface_decision_trace_agent_can_learn"))
    }
}
