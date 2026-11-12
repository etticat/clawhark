package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

object ComplicationInsightEvent {
    fun signature(presentation: ClawHarkPresentation): String {
        return listOf(
            presentation.mode,
            presentation.title,
            presentation.shortText,
            presentation.detailText,
            String.format(Locale.US, "%.1f", presentation.rangeValue),
            presentation.warning.toString(),
            presentation.auditEvidence.joinToString(";")
        ).joinToString("|")
    }

    fun emissionSignature(presentation: ClawHarkPresentation): String {
        if (presentation.mode.startsWith("agent")) return signature(presentation)
        return listOf(
            presentation.mode,
            presentation.warning.toString()
        ).joinToString("|")
    }

    fun decisionSignature(
        presentation: ClawHarkPresentation,
        candidateDynamicState: DynamicFaceState? = null,
        selectedDynamicState: DynamicFaceState? = candidateDynamicState?.takeIf { presentation.mode == it.mode },
        competingDynamicState: DynamicFaceState? = null,
        agentFaceSignature: String? = null
    ): String = listOf(
        "presentation=${signature(presentation)}",
        "candidate=${DynamicFaceEvent.signature(candidateDynamicState)}",
        "selected=${DynamicFaceEvent.signature(selectedDynamicState)}",
        "competing=${DynamicFaceEvent.signature(competingDynamicState)}",
        "agent_face=${agentFaceSignature.orEmpty()}"
    ).joinToString("|")

    fun decisionEmissionSignature(
        presentation: ClawHarkPresentation,
        candidateDynamicState: DynamicFaceState? = null,
        selectedDynamicState: DynamicFaceState? = candidateDynamicState?.takeIf { presentation.mode == it.mode },
        competingDynamicState: DynamicFaceState? = null,
        agentFaceSignature: String? = null
    ): String = listOf(
        "presentation=${emissionSignature(presentation)}",
        "candidate=${DynamicFaceEvent.emissionSignature(candidateDynamicState)}",
        "selected=${DynamicFaceEvent.emissionSignature(selectedDynamicState)}",
        "competing=${DynamicFaceEvent.emissionSignature(competingDynamicState)}",
        "agent_face=${agentFaceSignature.orEmpty()}"
    ).joinToString("|")

    fun shouldEmit(
        nowMs: Long,
        lastAtMs: Long,
        currentSignature: String,
        lastSignature: String?,
        force: Boolean,
        intervalMs: Long
    ): Boolean {
        if (force) return true
        if (lastAtMs <= 0L) return true
        if (nowMs < lastAtMs) return true
        return nowMs - lastAtMs >= intervalMs
    }

    fun toJson(
        presentation: ClawHarkPresentation,
        status: ClawHarkStatus,
        payload: AgentFacePayload = AgentFacePayload.EMPTY,
        nowMs: Long,
        triggerEvent: String,
        latestHealth: HealthMetricsLatest? = null,
        candidateDynamicState: DynamicFaceState? = null,
        selectedDynamicState: DynamicFaceState? = candidateDynamicState?.takeIf { presentation.mode == it.mode },
        competingDynamicState: DynamicFaceState? = null
    ): JSONObject {
        val localDynamic = localCandidate(candidateDynamicState, selectedDynamicState, competingDynamicState)
        val agentDynamic = agentCandidate(candidateDynamicState, selectedDynamicState, competingDynamicState)
        return JSONObject().apply {
            put("type", "complication_insight")
            put("timestamp_ms", nowMs)
            put("trigger_event", triggerEvent)
            ComplicationInsightBridgeFields.putInto(
                json = this,
                presentation = presentation,
                atMs = nowMs,
                status = status,
                candidateDynamicState = candidateDynamicState,
                selectedDynamicState = selectedDynamicState,
                competingDynamicState = competingDynamicState
            )
            HealthEvidenceEventFields.putInto(this, status, latestHealth, nowMs)
            HealthEvidenceCompaction.compactDerivedHealthPayload(this)
            AgentFaceAuditFields.putInto(
                json = this,
                payload = payload,
                nowMs = nowMs,
                candidateDynamicState = candidateDynamicState,
                selectedDynamicState = selectedDynamicState,
                competingDynamicState = competingDynamicState,
                presentationMode = presentation.mode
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
                surface = "complication",
                presentation = presentation,
                status = status,
                payload = payload,
                nowMs = nowMs,
                candidateDynamicState = candidateDynamicState,
                selectedDynamicState = selectedDynamicState,
                competingDynamicState = competingDynamicState,
                localDynamic = localDynamic,
                agentDynamic = agentDynamic
            )
            AgentFaceRowPayloadCompaction.compact(this, markerPrefix = "complication_payload")
        }
    }

    private fun localCandidate(vararg states: DynamicFaceState?): DynamicFaceState? =
        states.firstOrNull { candidate -> candidate != null && candidate.prioritySource != "agent" }

    private fun agentCandidate(vararg states: DynamicFaceState?): DynamicFaceState? =
        states.firstOrNull { candidate -> candidate != null && candidate.prioritySource == "agent" }
}

object ComplicationInsightBridgeFields {
    fun putInto(
        json: JSONObject,
        presentation: ClawHarkPresentation,
        atMs: Long,
        status: ClawHarkStatus? = null,
        candidateDynamicState: DynamicFaceState? = null,
        selectedDynamicState: DynamicFaceState? = null,
        competingDynamicState: DynamicFaceState? = null
    ) {
        val visibleLines = presentation.visibleLines()
        json.put("complication_at_ms", atMs)
        json.put("complication_valid_for_ms", ComplicationFreshnessPolicy.CENTER_STATUS_VALID_MS)
        json.put(
            "complication_valid_until_ms",
            ComplicationFreshnessPolicy.validUntilMs(atMs, ComplicationFreshnessPolicy.CENTER_STATUS_VALID_MS)
        )
        json.put("complication_mode", presentation.mode)
        json.put("complication_signature", ComplicationInsightEvent.signature(presentation))
        json.put("complication_title", presentation.title)
        json.put("complication_short_text", presentation.shortText)
        json.put("complication_detail_text", presentation.detailText)
        json.put("complication_visible_lines", JSONArray(visibleLines))
        json.put("complication_visible_line_count", visibleLines.size)
        json.put("complication_range_value", presentation.rangeValue)
        json.put("complication_warning", presentation.warning)
        json.put("complication_evidence", JSONArray(presentation.auditEvidence))
        HealthSignalPairingAuditFields.putStrainFields(
            json = json,
            prefix = "complication",
            mode = presentation.mode,
            status = status
        )
        putDynamicArbitrationFields(
            json = json,
            candidateDynamicState = candidateDynamicState,
            selectedDynamicState = selectedDynamicState,
            competingDynamicState = competingDynamicState
        )
    }

    private fun ClawHarkPresentation.visibleLines(): List<String> {
        return WatchFaceCenterText.lines(this)
    }

    private fun putDynamicArbitrationFields(
        json: JSONObject,
        candidateDynamicState: DynamicFaceState?,
        selectedDynamicState: DynamicFaceState?,
        competingDynamicState: DynamicFaceState?
    ) {
        DYNAMIC_ARBITRATION_FIELDS.forEach(json::remove)
        putDynamicState(json, "complication_dynamic_candidate", candidateDynamicState)
        putDynamicState(json, "complication_dynamic_selected", selectedDynamicState)
        val referenceState = selectedDynamicState ?: candidateDynamicState
        val competitor = competingDynamicState
            ?.takeIf { referenceState != null && it.mode != referenceState.mode }
        if (referenceState != null && competitor != null) {
            putDynamicState(json, "complication_dynamic_competing", competitor)
            json.put("complication_dynamic_competing_priority_margin", competitor.priority - referenceState.priority)
        }
    }

    private fun putDynamicState(json: JSONObject, prefix: String, state: DynamicFaceState?) {
        if (state == null) return
        json.put("${prefix}_mode", state.mode)
        json.put("${prefix}_priority", state.priority)
        json.put("${prefix}_priority_source", state.prioritySource)
    }

    private val DYNAMIC_ARBITRATION_FIELDS = listOf(
        "complication_dynamic_candidate_mode",
        "complication_dynamic_candidate_priority",
        "complication_dynamic_candidate_priority_source",
        "complication_dynamic_selected_mode",
        "complication_dynamic_selected_priority",
        "complication_dynamic_selected_priority_source",
        "complication_dynamic_competing_mode",
        "complication_dynamic_competing_priority",
        "complication_dynamic_competing_priority_source",
        "complication_dynamic_competing_priority_margin"
    )
}
