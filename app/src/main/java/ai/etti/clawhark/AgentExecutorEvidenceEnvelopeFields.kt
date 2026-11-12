package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject

object AgentExecutorEvidenceEnvelopeFields {
    fun putHealthSnapshotEnvelope(json: JSONObject) {
        putInto(
            json = json,
            decisionAuthority = AgentDecisionAuthority.Agent,
            executorRole = WatchExecutorRole.DirectAgentExecutor,
            owner = AgentExecutionOwner.Agent,
            outcome = AgentExecutionOutcome.ExecuteAgent,
            requestedMode = null,
            executedMode = "health_snapshot_local_truth",
            feedbackKey = null,
            reason = "health_snapshot_reports_local_truth",
            evidence = listOf("executor_reports_health_snapshot", "agent_regular_cycle_input")
        )
    }

    fun putInto(
        json: JSONObject,
        decisionAuthority: AgentDecisionAuthority,
        executorRole: WatchExecutorRole,
        owner: AgentExecutionOwner,
        outcome: AgentExecutionOutcome,
        requestedMode: String?,
        executedMode: String,
        feedbackKey: String?,
        reason: String,
        evidence: List<String>
    ) {
        json.put("agent_executor_schema_version", AgentExecutorBridgeFields.SCHEMA_VERSION)
        json.put("agent_decision_authority", decisionAuthority.name)
        json.put("agent_is_decision_authority", decisionAuthority == AgentDecisionAuthority.Agent)
        json.put("watch_executor_role", executorRole.name)
        json.put("watch_executor_boundary", "execute_agent_with_jit_overlay_and_safety_feedback")
        json.put("agent_watch_relationship", "boss_employee")
        json.put("agent_is_boss", true)
        json.put("watch_is_employee", true)
        json.put("watch_executor_allowed_autonomy", JSONArray(AgentExecutorBridgeFields.WATCH_EXECUTOR_ALLOWED_AUTONOMY))
        json.put("watch_executor_never_allowed", JSONArray(AgentExecutorBridgeFields.WATCH_EXECUTOR_NEVER_ALLOWED))
        json.put("watch_executor_must_report_overlay", true)
        json.put("agent_execution_owner", owner.name)
        json.put("agent_execution_outcome", outcome.name)
        json.putNullableString("agent_requested_mode", requestedMode)
        json.put("agent_executed_mode", executedMode)
        json.putNullableString("agent_execution_feedback_key", feedbackKey)
        json.put("agent_execution_reason", reason)
        json.put("agent_execution_evidence", JSONArray(evidence))
    }

    private fun JSONObject.putNullableString(name: String, value: String?) {
        if (value == null) {
            put(name, JSONObject.NULL)
        } else {
            put(name, value)
        }
    }
}
