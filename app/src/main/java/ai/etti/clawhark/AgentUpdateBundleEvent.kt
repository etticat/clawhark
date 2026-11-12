package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject

object AgentUpdateBundleEvent {
    const val TYPE = "agent_update_bundle"
    const val SCHEMA_VERSION = 1

    // Decision-identity signature changes alone do not bound emit volume:
    // observed 2026-06-30 soak wrote 696 update bundles in ~28.8 hours
    // (~24/h vs the 2/h 30-min interval target, 25 MB of JSONL / day) even
    // though every field the signature reads was identical across most
    // consecutive rows. Transition emits therefore also need minimum spacing;
    // SafetyPreempt bypasses the transition guard so a fresh mic-safety
    // transition is never delayed, but each distinct safety signature may
    // bypass at most once per SAFETY_SIGNATURE_REEMIT_MIN_INTERVAL_MS so a
    // mic recovery storm cannot recreate the same JSONL churn.
    const val TRANSITION_EMIT_MIN_INTERVAL_MS = 15 * 60 * 1000L
    const val SAFETY_SIGNATURE_REEMIT_MIN_INTERVAL_MS = 15 * 60 * 1000L

    // Dedup identity only: local/agent dynamic modes flap per heart-rate
    // sample and payload updated/expires timestamps change on every Drive
    // refresh; payloadFingerprint already covers payload content changes.
    fun signature(
        decision: AgentExecutionDecision,
        presentationMode: String?,
        localDynamic: DynamicFaceState?,
        agentDynamic: DynamicFaceState?,
        payload: AgentFacePayload
    ): String = listOf(
        decision.owner.name,
        decision.outcome.name,
        decision.requestedMode.orEmpty(),
        decision.executedMode,
        decision.reason,
        decision.feedbackKey.orEmpty(),
        presentationMode.orEmpty(),
        payload.driveBacked.toString(),
        payload.decisionId.orEmpty(),
        payload.controlPlane.orEmpty(),
        payload.payloadFingerprint.orEmpty(),
        payload.mode,
        payload.standingDirectives.joinToString(",") { it.name },
        payload.standingDirectives
            .flatMap { it.requiredSignals }
            .distinct()
            .joinToString(","),
        payload.standingDirectives
            .mapNotNull { it.feedbackKey?.takeIf(String::isNotBlank) }
            .joinToString(",")
    ).joinToString("|")

    fun shouldEmit(
        nowMs: Long,
        lastAtMs: Long,
        currentSignature: String,
        lastSignature: String?,
        intervalMs: Long = RecorderBatteryLifePolicy.AGENT_UPDATE_BUNDLE_EMIT_INTERVAL_MS,
        transitionMinIntervalMs: Long = TRANSITION_EMIT_MIN_INTERVAL_MS,
        decisionOutcome: AgentExecutionOutcome? = null,
        lastEmitAtMsForSignature: Long? = null,
        safetySignatureReemitMinIntervalMs: Long = SAFETY_SIGNATURE_REEMIT_MIN_INTERVAL_MS
    ): Boolean {
        if (lastAtMs <= 0L) return true
        if (nowMs < lastAtMs) return true
        if (currentSignature == lastSignature) return nowMs - lastAtMs >= intervalMs
        if (nowMs - lastAtMs >= transitionMinIntervalMs) return true
        if (decisionOutcome == AgentExecutionOutcome.SafetyPreempt) {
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
        latestHealth: HealthMetricsLatest?,
        localDynamic: DynamicFaceState?,
        agentDynamic: DynamicFaceState?,
        candidateDynamic: DynamicFaceState? = null,
        selectedDynamic: DynamicFaceState?,
        competingDynamic: DynamicFaceState?
    ): JSONObject =
        JSONObject().apply {
            put("type", TYPE)
            put("timestamp_ms", nowMs)
            put("trigger_event", triggerEvent)
            put("agent_update_bundle_schema_version", SCHEMA_VERSION)
            put("agent_update_bundle_role", "watch_executor_feedback")
            put("agent_update_bundle_target", "agent")
            put("agent_update_bundle_contains_overlay", decision.outcome == AgentExecutionOutcome.ApplyLocalOverlay)
            put("agent_update_bundle_contains_safety_preempt", decision.outcome == AgentExecutionOutcome.SafetyPreempt)
            put("agent_update_bundle_contains_fallback", decision.outcome == AgentExecutionOutcome.FallbackNoAgent)
            put("agent_update_bundle_contains_stale_reject", decision.outcome == AgentExecutionOutcome.RejectStaleAgent)
            put("agent_update_bundle_reason", decision.reason)
            putNullableString("agent_update_bundle_feedback_key", decision.feedbackKey)
            put("agent_update_bundle_evidence", JSONArray(decision.evidence))
            putNullableString("agent_update_bundle_presentation_mode", presentationMode)
            put("agent_update_bundle_payload_drive_backed", payload.driveBacked)
            put("agent_update_bundle_payload_expired", payload.isExpired(nowMs))
            put("agent_update_bundle_standing_directive_count", payload.standingDirectives.size)
            put(
                "agent_update_bundle_standing_directive_names",
                JSONArray(payload.standingDirectives.map { it.name }.filter { it.isNotBlank() })
            )
            put(
                "agent_update_bundle_standing_directive_required_signals",
                JSONArray(
                    payload.standingDirectives
                        .flatMap { it.requiredSignals }
                        .filter { it.isNotBlank() }
                        .distinct()
                )
            )
            put(
                "agent_update_bundle_standing_directive_feedback_keys",
                JSONArray(
                    payload.standingDirectives
                        .mapNotNull { it.feedbackKey?.takeIf(String::isNotBlank) }
                        .distinct()
                )
            )
            putNullableString("agent_update_bundle_requested_mode", decision.requestedMode)
            put("agent_update_bundle_executed_mode", decision.executedMode)
            putDynamic("agent_update_bundle_local", localDynamic)
            putDynamic("agent_update_bundle_agent", agentDynamic)
            putDynamic("agent_update_bundle_selected", selectedDynamic)
            putDynamic("agent_update_bundle_competing", competingDynamic)
            AgentFaceAuditFields.putInto(
                json = this,
                payload = payload,
                nowMs = nowMs,
                candidateDynamicState = candidateDynamic ?: selectedDynamic,
                selectedDynamicState = selectedDynamic,
                competingDynamicState = competingDynamic,
                presentationMode = presentationMode
            )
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
                candidateDynamicState = candidateDynamic ?: selectedDynamic,
                selectedDynamicState = selectedDynamic,
                competingDynamicState = competingDynamic,
                localDynamic = localDynamic,
                agentDynamic = agentDynamic,
                executionDecision = decision
            )
            HealthEvidenceEventFields.putInto(this, status, latestHealth, nowMs)
            HealthEvidenceCompaction.compactDerivedHealthPayload(this)
            AgentFaceRowPayloadCompaction.compact(this, markerPrefix = "agent_update_bundle")
        }

    private fun JSONObject.putDynamic(prefix: String, state: DynamicFaceState?) {
        if (state == null) {
            put("${prefix}_present", false)
            return
        }
        put("${prefix}_present", true)
        put("${prefix}_mode", state.mode)
        put("${prefix}_priority", state.priority)
        put("${prefix}_priority_source", state.prioritySource)
        state.feedbackKey
            ?.takeIf { it.isNotBlank() }
            ?.let { put("${prefix}_feedback_key", it) }
    }

    private fun JSONObject.putNullableString(name: String, value: String?) {
        if (value == null) {
            put(name, JSONObject.NULL)
        } else {
            put(name, value)
        }
    }
}
