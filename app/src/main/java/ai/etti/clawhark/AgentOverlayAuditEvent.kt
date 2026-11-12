package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject

object AgentOverlayAuditEvent {
    const val TYPE = "agent_overlay_audit"
    const val SCHEMA_VERSION = 1

    // Decision-identity signature changes alone do not bound emit volume:
    // HR-band crossings flap ExecuteAgent <-> ApplyLocalOverlay many times
    // per hour during exercise (measured 2026-06-11: identity-only signatures
    // still produced ~16 audits/h against the 4.5/h soak cap), so transition
    // emits also need minimum spacing; suppressed transitions are counted and
    // reported on the next emitted row.
    const val TRANSITION_EMIT_MIN_INTERVAL_MS = 15 * 60 * 1000L

    // SafetyPreempt transitions (mic/recorder safety) bypass the transition
    // spacing so a fresh safety state is never delayed, but each distinct
    // safety signature may bypass at most once per this interval so a mic
    // recovery storm cannot recreate JSONL churn.
    const val SAFETY_SIGNATURE_REEMIT_MIN_INTERVAL_MS = 15 * 60 * 1000L

    fun shouldEmit(decision: AgentExecutionDecision): Boolean =
        decision.decisionAuthority == AgentDecisionAuthority.Agent ||
            decision.outcome != AgentExecutionOutcome.ExecuteAgent

    // Dedup identity only: evidence strings, local/selected/competing dynamic
    // mode+priority, and payload updated/expires timestamps are volatile per
    // heart-rate sample or per Drive refresh and must not bypass the emit
    // throttle; payloadFingerprint already covers payload content changes.
    fun signature(
        decision: AgentExecutionDecision,
        presentationMode: String?,
        localDynamic: DynamicFaceState?,
        agentDynamic: DynamicFaceState?,
        selectedDynamic: DynamicFaceState?,
        competingDynamic: DynamicFaceState?,
        payload: AgentFacePayload
    ): String = listOf(
        decision.owner.name,
        decision.outcome.name,
        decision.executorRole.name,
        decision.requestedMode.orEmpty(),
        decision.executedMode,
        decision.reason,
        decision.feedbackKey.orEmpty(),
        presentationMode.orEmpty(),
        payload.driveBacked.toString(),
        payload.decisionId.orEmpty(),
        payload.payloadFingerprint.orEmpty()
    ).joinToString("|")

    fun shouldEmit(
        decision: AgentExecutionDecision,
        nowMs: Long,
        lastAtMs: Long,
        currentSignature: String,
        lastSignature: String?,
        intervalMs: Long = RecorderBatteryLifePolicy.AGENT_UPDATE_BUNDLE_EMIT_INTERVAL_MS,
        transitionMinIntervalMs: Long = TRANSITION_EMIT_MIN_INTERVAL_MS,
        lastEmitAtMsForSignature: Long? = null,
        safetySignatureReemitMinIntervalMs: Long = SAFETY_SIGNATURE_REEMIT_MIN_INTERVAL_MS
    ): Boolean {
        if (!shouldEmit(decision)) return false
        if (lastAtMs <= 0L) return true
        if (nowMs < lastAtMs) return true
        if (currentSignature == lastSignature) return nowMs - lastAtMs >= intervalMs
        if (nowMs - lastAtMs >= transitionMinIntervalMs) return true
        if (decision.outcome == AgentExecutionOutcome.SafetyPreempt) {
            return lastEmitAtMsForSignature == null ||
                nowMs < lastEmitAtMsForSignature ||
                nowMs - lastEmitAtMsForSignature >= safetySignatureReemitMinIntervalMs
        }
        return false
    }

    fun toJson(
        decision: AgentExecutionDecision,
        status: ClawHarkStatus,
        payload: AgentFacePayload,
        nowMs: Long,
        triggerEvent: String,
        presentationMode: String?,
        localDynamic: DynamicFaceState?,
        agentDynamic: DynamicFaceState?,
        selectedDynamic: DynamicFaceState?,
        competingDynamic: DynamicFaceState?,
        suppressedTransitions: Int = 0,
        suppressedSignatures: Int = 0,
        suppressedSinceMs: Long = 0L
    ): JSONObject =
        JSONObject().apply {
            put("type", TYPE)
            put("timestamp_ms", nowMs)
            put("trigger_event", triggerEvent)
            put("agent_overlay_audit_schema_version", SCHEMA_VERSION)
            put("agent_overlay_suppressed_transitions", suppressedTransitions)
            put("agent_overlay_suppressed_signatures", suppressedSignatures)
            if (suppressedSinceMs > 0L) {
                put("agent_overlay_suppressed_since_ms", suppressedSinceMs)
            }
            put("agent_overlay_required", decision.outcome != AgentExecutionOutcome.ExecuteAgent)
            put("agent_overlay_jit_overlay", decision.outcome == AgentExecutionOutcome.ApplyLocalOverlay)
            put("agent_overlay_safety_preempt", decision.outcome == AgentExecutionOutcome.SafetyPreempt)
            put("agent_overlay_fallback", decision.outcome == AgentExecutionOutcome.FallbackNoAgent)
            put("agent_overlay_stale_reject", decision.outcome == AgentExecutionOutcome.RejectStaleAgent)
            put("agent_overlay_owner", decision.owner.name)
            put("agent_overlay_outcome", decision.outcome.name)
            put("agent_overlay_executor_role", decision.executorRole.name)
            put("agent_overlay_decision_authority", decision.decisionAuthority.name)
            put("agent_overlay_agent_is_authority", decision.decisionAuthority == AgentDecisionAuthority.Agent)
            putNullableString("agent_overlay_requested_mode", decision.requestedMode)
            put("agent_overlay_executed_mode", decision.executedMode)
            putNullableString("agent_overlay_feedback_key", decision.feedbackKey)
            put("agent_overlay_reason", decision.reason)
            put("agent_overlay_evidence", JSONArray(decision.evidence))
            putNullableString("agent_overlay_presentation_mode", presentationMode)
            put("agent_overlay_payload_drive_backed", payload.driveBacked)
            put("agent_overlay_payload_expired", payload.isExpired(nowMs))
            putDynamic("agent_overlay_local", localDynamic)
            putDynamic("agent_overlay_agent", agentDynamic)
            putDynamic("agent_overlay_selected", selectedDynamic)
            putDynamic("agent_overlay_competing", competingDynamic)
            AgentExecutorBridgeFields.putInto(
                json = this,
                status = status,
                payload = payload,
                nowMs = nowMs,
                localDynamic = localDynamic,
                agentDynamic = agentDynamic
            )
            WatchFaceDecisionTraceFields.putInto(
                json = this,
                surface = TYPE,
                presentation = null,
                status = status,
                payload = payload,
                nowMs = nowMs,
                candidateDynamicState = selectedDynamic,
                selectedDynamicState = selectedDynamic,
                competingDynamicState = competingDynamic,
                localDynamic = localDynamic,
                agentDynamic = agentDynamic,
                executionDecision = decision
            )
        }

    private fun JSONObject.putDynamic(prefix: String, state: DynamicFaceState?) {
        if (state == null) {
            put("${prefix}_present", false)
            remove("${prefix}_mode")
            remove("${prefix}_priority")
            remove("${prefix}_priority_source")
            remove("${prefix}_feedback_key")
            return
        }
        put("${prefix}_present", true)
        put("${prefix}_mode", state.mode)
        put("${prefix}_priority", state.priority)
        put("${prefix}_priority_source", state.prioritySource)
        state.feedbackKey
            ?.takeIf { it.isNotBlank() }
            ?.let { put("${prefix}_feedback_key", it) }
            ?: remove("${prefix}_feedback_key")
    }

    private fun JSONObject.putNullableString(name: String, value: String?) {
        if (value == null) {
            put(name, JSONObject.NULL)
        } else {
            put(name, value)
        }
    }
}
