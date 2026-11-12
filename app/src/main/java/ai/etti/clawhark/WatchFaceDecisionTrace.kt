package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject

object WatchFaceDecisionTraceFields {
    const val SCHEMA_VERSION = 1

    fun putInto(
        json: JSONObject,
        surface: String,
        presentation: ClawHarkPresentation?,
        status: ClawHarkStatus,
        payload: AgentFacePayload,
        nowMs: Long,
        candidateDynamicState: DynamicFaceState?,
        selectedDynamicState: DynamicFaceState?,
        competingDynamicState: DynamicFaceState?,
        localDynamic: DynamicFaceState? = firstBySource(
            "local",
            candidateDynamicState,
            selectedDynamicState,
            competingDynamicState
        ),
        agentDynamic: DynamicFaceState? = firstBySource(
            "agent",
            candidateDynamicState,
            selectedDynamicState,
            competingDynamicState
        ),
        executionDecision: AgentExecutionDecision? = null
    ) {
        val decision = executionDecision ?: AgentExecutionPolicy.decide(
            status = status,
            payload = payload,
            nowMs = nowMs,
            localDynamic = localDynamic,
            agentDynamic = agentDynamic
        )
        val agentPayloadCandidatePresent = agentDynamic != null ||
            AgentFaceVisibleLines.lastKnownDriveLines(payload).isNotEmpty()
        val visibleLines = presentation?.let(WatchFaceCenterText::lines)
            ?: selectedDynamicState?.watchFaceLines?.takeIf { it.isNotEmpty() }
            ?: AgentFaceVisibleLines.lastKnownDriveLines(payload)

        json.put("watchface_decision_trace_schema_version", SCHEMA_VERSION)
        json.put("watchface_decision_trace_surface", surface)
        json.putNullableString("watchface_decision_trace_presentation_mode", presentation?.mode)
        json.put("watchface_decision_trace_owner", decision.owner.name)
        json.put("watchface_decision_trace_outcome", decision.outcome.name)
        json.put("watchface_decision_trace_reason", decision.reason)
        json.put("watchface_decision_trace_why", why(decision))
        json.put("watchface_decision_trace_decision_authority", decision.decisionAuthority.name)
        json.put(
            "watchface_decision_trace_agent_is_authority",
            decision.decisionAuthority == AgentDecisionAuthority.Agent
        )
        json.put("watchface_decision_trace_executor_role", decision.executorRole.name)
        json.putNullableString("watchface_decision_trace_requested_mode", decision.requestedMode)
        json.put("watchface_decision_trace_executed_mode", decision.executedMode)
        json.putNullableString("watchface_decision_trace_feedback_key", decision.feedbackKey)
        json.put("watchface_decision_trace_evidence", JSONArray(decision.evidence))
        json.put("watchface_decision_trace_evidence_count", decision.evidence.size)
        json.put("watchface_decision_trace_evidence_present", decision.evidence.isNotEmpty())
        json.put("watchface_decision_trace_visible_lines", JSONArray(visibleLines))
        json.put("watchface_decision_trace_visible_line_count", visibleLines.size)
        json.put("watchface_decision_trace_payload_drive_backed", payload.driveBacked)
        json.put("watchface_decision_trace_payload_expired", payload.isExpired(nowMs))
        json.putNullableString(
            "watchface_decision_trace_payload_decision_id",
            payload.decisionId
        )
        payload.updatedAtMs?.let { json.put("watchface_decision_trace_payload_updated_at_ms", it) }
            ?: json.remove("watchface_decision_trace_payload_updated_at_ms")
        payload.expiresAtMs?.let { json.put("watchface_decision_trace_payload_expires_at_ms", it) }
            ?: json.remove("watchface_decision_trace_payload_expires_at_ms")
        json.put("watchface_decision_trace_agent_present", agentPayloadCandidatePresent)
        json.put("watchface_decision_trace_local_dynamic_present", localDynamic != null)
        json.put(
            "watchface_decision_trace_local_overlay_present",
            decision.outcome == AgentExecutionOutcome.ApplyLocalOverlay
        )
        json.put(
            "watchface_decision_trace_agent_can_learn",
            decision.feedbackKey != null || decision.evidence.isNotEmpty()
        )
        putDynamicState(json, "watchface_decision_trace_candidate_dynamic", candidateDynamicState)
        putDynamicState(json, "watchface_decision_trace_selected_dynamic", selectedDynamicState)
        putDynamicState(json, "watchface_decision_trace_competing_dynamic", competingDynamicState)
        putDynamicState(json, "watchface_decision_trace_local_dynamic", localDynamic)
        putDynamicState(json, "watchface_decision_trace_agent_dynamic", agentDynamic)
    }

    private fun why(decision: AgentExecutionDecision): String =
        when (decision.outcome) {
            AgentExecutionOutcome.ExecuteAgent -> "agent_primary_decision"
            AgentExecutionOutcome.ApplyLocalOverlay -> "watch_just_in_time_overlay:${decision.reason}"
            AgentExecutionOutcome.SafetyPreempt -> "watch_safety_preempt:${decision.reason}"
            AgentExecutionOutcome.FallbackNoAgent -> "fallback_no_valid_agent"
            AgentExecutionOutcome.RejectStaleAgent -> "reject_stale_agent"
        }

    private fun firstBySource(source: String, vararg states: DynamicFaceState?): DynamicFaceState? =
        states.firstOrNull { state ->
            state != null && if (source == "agent") {
                state.prioritySource == "agent"
            } else {
                state.prioritySource != "agent"
            }
        }

    private fun putDynamicState(json: JSONObject, prefix: String, state: DynamicFaceState?) {
        if (state == null) {
            json.put("${prefix}_present", false)
            json.remove("${prefix}_mode")
            json.remove("${prefix}_priority")
            json.remove("${prefix}_priority_base")
            json.remove("${prefix}_priority_source")
            json.remove("${prefix}_priority_reason")
            json.remove("${prefix}_feedback_key")
            return
        }
        json.put("${prefix}_present", true)
        json.put("${prefix}_mode", state.mode)
        json.put("${prefix}_priority", state.priority)
        json.put("${prefix}_priority_base", state.priorityBase)
        json.put("${prefix}_priority_source", state.prioritySource)
        state.priorityReason?.takeIf(String::isNotBlank)
            ?.let { json.put("${prefix}_priority_reason", it) }
            ?: json.remove("${prefix}_priority_reason")
        state.feedbackKey?.takeIf(String::isNotBlank)
            ?.let { json.put("${prefix}_feedback_key", it) }
            ?: json.remove("${prefix}_feedback_key")
    }

    private fun JSONObject.putNullableString(name: String, value: String?) {
        if (value == null) {
            put(name, JSONObject.NULL)
        } else {
            put(name, value)
        }
    }
}
