package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

object DynamicFaceEvent {
    fun signature(state: DynamicFaceState?): String {
        if (state == null) return "normal"
        return listOf(
            state.mode,
            state.priority.toString(),
            state.largeText,
            state.headline,
            state.message,
            String.format(Locale.US, "%.3f", state.metricScale),
            state.accentColor.toColorHex(),
            state.backgroundColor.toColorHex(),
            state.takeover.toString(),
            state.minimal.toString(),
            state.auditEvidence.joinToString(";"),
            state.watchFaceLines.joinToString(";"),
            state.priorityBase.toString(),
            state.prioritySource,
            state.priorityTimestampFault.toString(),
            state.priorityReason.orEmpty(),
            state.feedbackKey.orEmpty()
        ).joinToString("|")
    }

    fun emissionSignature(state: DynamicFaceState?): String {
        if (state == null) return "normal"
        if (state.prioritySource == "agent") return signature(state)
        return listOf(
            state.mode,
            state.priority.toString(),
            state.priorityBase.toString(),
            state.prioritySource,
            state.priorityTimestampFault.toString(),
            state.takeover.toString(),
            state.minimal.toString(),
            state.priorityReason.orEmpty(),
            state.feedbackKey.orEmpty()
        ).joinToString("|")
    }

    fun decisionSignature(
        visibleState: DynamicFaceState?,
        candidateState: DynamicFaceState?,
        competingState: DynamicFaceState? = null,
        presentationMode: String?,
        presentationSignature: String? = null,
        agentFaceSignature: String? = null
    ): String = listOf(
        "visible=${signature(visibleState)}",
        "candidate=${signature(candidateState)}",
        "competing=${signature(competingState)}",
        "presentation=${presentationMode.orEmpty()}",
        "presentation_signature=${presentationSignature.orEmpty()}",
        "agent_face=${agentFaceSignature.orEmpty()}"
    ).joinToString("|")

    fun decisionEmissionSignature(
        visibleState: DynamicFaceState?,
        candidateState: DynamicFaceState?,
        competingState: DynamicFaceState? = null,
        presentationMode: String?,
        presentationSignature: String? = null,
        agentFaceSignature: String? = null
    ): String = listOf(
        "visible=${emissionSignature(visibleState)}",
        "candidate=${emissionSignature(candidateState)}",
        "competing=${emissionSignature(competingState)}",
        "presentation=${presentationMode.orEmpty()}",
        "presentation_signature=${presentationSignature.orEmpty()}",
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
        state: DynamicFaceState?,
        status: ClawHarkStatus,
        payload: AgentFacePayload,
        nowMs: Long,
        triggerEvent: String,
        presentation: ClawHarkPresentation? = null,
        latestHealth: HealthMetricsLatest? = null,
        competingDynamicState: DynamicFaceState? = null
    ): JSONObject {
        val dynamicPresentation = DynamicFaceBridgeFields.visiblePresentation(
            state = state,
            status = status,
            payload = payload,
            atMs = nowMs,
            presentation = presentation
        )
        val visibleState = DynamicFaceBridgeFields.visibleState(state, dynamicPresentation)
        val localDynamic = localCandidate(state, competingDynamicState)
        val agentDynamic = agentCandidate(state, competingDynamicState)
        return JSONObject().apply {
            put("type", "dynamic_face")
            put("timestamp_ms", nowMs)
            put("trigger_event", triggerEvent)
            DynamicFaceBridgeFields.putInto(
                json = this,
                state = visibleState,
                atMs = nowMs,
                presentation = dynamicPresentation,
                status = status,
                competingState = competingDynamicState
            )
            HealthEvidenceEventFields.putInto(this, status, latestHealth, nowMs)
            HealthEvidenceCompaction.compactDerivedHealthPayload(this)
            AgentFaceAuditFields.putInto(
                json = this,
                payload = payload,
                nowMs = nowMs,
                candidateDynamicState = state,
                selectedDynamicState = visibleState,
                competingDynamicState = competingDynamicState,
                presentationMode = presentation?.mode ?: dynamicPresentation?.mode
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
                surface = "dynamic_face",
                presentation = dynamicPresentation,
                status = status,
                payload = payload,
                nowMs = nowMs,
                candidateDynamicState = state,
                selectedDynamicState = visibleState,
                competingDynamicState = competingDynamicState,
                localDynamic = localDynamic,
                agentDynamic = agentDynamic
            )
            AgentFaceRowPayloadCompaction.compact(this, markerPrefix = "dynamic_face_payload")
        }
    }

    private fun localCandidate(
        state: DynamicFaceState?,
        competingState: DynamicFaceState?
    ): DynamicFaceState? =
        listOf(state, competingState).firstOrNull { candidate ->
            candidate != null && candidate.prioritySource != "agent"
        }

    private fun agentCandidate(
        state: DynamicFaceState?,
        competingState: DynamicFaceState?
    ): DynamicFaceState? =
        listOf(state, competingState).firstOrNull { candidate ->
            candidate != null && candidate.prioritySource == "agent"
        }
}

object DynamicFaceBridgeFields {
    fun visiblePresentation(
        state: DynamicFaceState?,
        status: ClawHarkStatus,
        payload: AgentFacePayload,
        atMs: Long,
        presentation: ClawHarkPresentation? = null
    ): ClawHarkPresentation? {
        return presentation
            ?.takeIf { selected -> state != null && selected.mode == state.mode }
            ?: state?.let { selectedState ->
                WatchFaceDecisionSelector
                    .select(status, payload, atMs)
                    .presentation
                    .takeIf { selected -> selected.mode == selectedState.mode }
            }
    }

    fun visibleState(
        state: DynamicFaceState?,
        presentation: ClawHarkPresentation?
    ): DynamicFaceState? {
        return state?.takeIf { selected -> presentation?.mode == selected.mode }
    }

    fun putInto(
        json: JSONObject,
        state: DynamicFaceState?,
        atMs: Long,
        presentation: ClawHarkPresentation? = null,
        status: ClawHarkStatus? = null,
        competingState: DynamicFaceState? = null
    ) {
        val visibleState = visibleState(state, presentation)
        val visibleLines = presentation
            ?.takeIf { selected -> visibleState != null && selected.mode == visibleState.mode }
            ?.let(WatchFaceCenterText::lines)
            ?: emptyList()
        json.put("dynamic_face_at_ms", atMs)
        json.put("dynamic_face_mode", DynamicFaceRules.modeName(visibleState))
        json.put("dynamic_face_signature", DynamicFaceEvent.signature(visibleState))
        json.put("dynamic_face_takeover", visibleState?.takeover ?: false)
        json.put("dynamic_face_minimal", visibleState?.minimal ?: false)
        json.put("dynamic_face_visible_lines", JSONArray(visibleLines))
        json.put("dynamic_face_visible_line_count", visibleLines.size)
        if (visibleState != null) {
            json.put("dynamic_face_priority", visibleState.priority)
            json.put("dynamic_face_priority_base", visibleState.priorityBase)
            json.put("dynamic_face_priority_source", visibleState.prioritySource)
            visibleState.priorityAgeMs?.let { json.put("dynamic_face_priority_age_ms", it) }
                ?: json.remove("dynamic_face_priority_age_ms")
            visibleState.priorityFutureSkewMs?.let { json.put("dynamic_face_priority_future_skew_ms", it) }
                ?: json.remove("dynamic_face_priority_future_skew_ms")
            if (visibleState.priorityTimestampFault) {
                json.put("dynamic_face_priority_timestamp_fault", true)
            } else {
                json.remove("dynamic_face_priority_timestamp_fault")
            }
            visibleState.priorityReason?.takeIf { it.isNotBlank() }
                ?.let { json.put("dynamic_face_priority_reason", it) }
                ?: json.remove("dynamic_face_priority_reason")
            visibleState.feedbackKey?.takeIf { it.isNotBlank() }
                ?.let { json.put("dynamic_face_feedback_key", it) }
                ?: json.remove("dynamic_face_feedback_key")
            json.put("dynamic_face_large_text", visibleState.largeText)
            json.put("dynamic_face_headline", visibleState.headline)
            json.put("dynamic_face_message", visibleState.message)
            json.put("dynamic_face_metric_scale", visibleState.metricScale)
            json.put("dynamic_face_accent_color", visibleState.accentColor.toColorHex())
            json.put("dynamic_face_background_color", visibleState.backgroundColor.toColorHex())
            json.put("dynamic_face_evidence", JSONArray(visibleState.auditEvidence))
            if (visibleState.watchFaceLines.isNotEmpty()) {
                json.put("dynamic_face_watchface_lines", JSONArray(visibleState.watchFaceLines))
                json.put("dynamic_face_watchface_line_count", visibleState.watchFaceLines.size)
            } else {
                json.remove("dynamic_face_watchface_lines")
                json.remove("dynamic_face_watchface_line_count")
            }
            HealthSignalPairingAuditFields.putStrainFields(
                json = json,
                prefix = "dynamic_face",
                mode = visibleState.mode,
                status = status
            )
        } else {
            json.remove("dynamic_face_priority")
            json.remove("dynamic_face_priority_base")
            json.remove("dynamic_face_priority_source")
            json.remove("dynamic_face_priority_age_ms")
            json.remove("dynamic_face_priority_future_skew_ms")
            json.remove("dynamic_face_priority_timestamp_fault")
            json.remove("dynamic_face_priority_reason")
            json.remove("dynamic_face_feedback_key")
            json.remove("dynamic_face_large_text")
            json.remove("dynamic_face_headline")
            json.remove("dynamic_face_message")
            json.remove("dynamic_face_metric_scale")
            json.remove("dynamic_face_accent_color")
            json.remove("dynamic_face_background_color")
            json.remove("dynamic_face_watchface_lines")
            json.remove("dynamic_face_watchface_line_count")
            json.put("dynamic_face_evidence", JSONArray())
            HealthSignalPairingAuditFields.removeStrainFields(json, "dynamic_face")
        }
        putCompetingFields(json, visibleState, competingState)
    }

    fun putCompetingFields(
        json: JSONObject,
        visibleState: DynamicFaceState?,
        competingState: DynamicFaceState?
    ) {
        val competitor = competingState
            ?.takeIf { visibleState != null && it.mode != visibleState.mode }
        if (visibleState != null && competitor != null) {
            json.put("dynamic_face_competing_mode", competitor.mode)
            json.put("dynamic_face_competing_priority", competitor.priority)
            json.put("dynamic_face_competing_priority_source", competitor.prioritySource)
            json.put("dynamic_face_competing_priority_margin", competitor.priority - visibleState.priority)
        } else {
            json.remove("dynamic_face_competing_mode")
            json.remove("dynamic_face_competing_priority")
            json.remove("dynamic_face_competing_priority_source")
            json.remove("dynamic_face_competing_priority_margin")
        }
    }
}

object HealthSignalPairingAuditFields {
    private const val STRAIN_MODE = "hr_hrv_strain"

    fun putStrainFields(json: JSONObject, prefix: String, mode: String, status: ClawHarkStatus?) {
        if (mode != STRAIN_MODE || status == null) {
            removeStrainFields(json, prefix)
            return
        }
        val skewMs = RecentStrainSignalPolicy.sampleSkewMs(status)
        if (skewMs == null) {
            removeStrainFields(json, prefix)
            return
        }
        json.put("${prefix}_hr_hrv_signal_skew_ms", skewMs)
        json.put("${prefix}_hr_hrv_signal_aligned", skewMs <= RecentStrainSignalPolicy.MAX_SIGNAL_SKEW_MS)
        json.put("${prefix}_hr_hrv_signal_max_skew_ms", RecentStrainSignalPolicy.MAX_SIGNAL_SKEW_MS)
        json.put("${prefix}_hr_hrv_baseline_warmup", RecentStrainSignalPolicy.baselineWarmup(status))
        json.put("${prefix}_heart_rate_baseline_mature", RecentStrainSignalPolicy.heartRateBaselineMature(status))
        json.put("${prefix}_heart_rate_baseline_samples", status.heartRateBaselineSamples.coerceAtLeast(0))
        json.put("${prefix}_hrv_baseline_mature", RecentStrainSignalPolicy.hrvBaselineMature(status))
        json.put("${prefix}_hrv_baseline_samples", status.hrvBaselineSamples.coerceAtLeast(0))
    }

    fun removeStrainFields(json: JSONObject, prefix: String) {
        json.remove("${prefix}_hr_hrv_signal_skew_ms")
        json.remove("${prefix}_hr_hrv_signal_aligned")
        json.remove("${prefix}_hr_hrv_signal_max_skew_ms")
        json.remove("${prefix}_hr_hrv_baseline_warmup")
        json.remove("${prefix}_heart_rate_baseline_mature")
        json.remove("${prefix}_heart_rate_baseline_samples")
        json.remove("${prefix}_hrv_baseline_mature")
        json.remove("${prefix}_hrv_baseline_samples")
    }
}

private fun Int.toColorHex(): String {
    return String.format(Locale.US, "#%08X", toLong() and 0xFFFFFFFFL)
}
