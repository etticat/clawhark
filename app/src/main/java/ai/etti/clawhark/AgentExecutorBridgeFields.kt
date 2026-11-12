package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject

object AgentExecutorBridgeFields {
    const val SCHEMA_VERSION = 1
    val WATCH_EXECUTOR_ALLOWED_AUTONOMY = listOf(
        "mic_recorder_safety",
        "no_contact_or_stale_sensor_truth",
        "cycling_zone_2",
        "acute_physiology",
        "battery_survival",
        "delivery_integrity"
    )
    val WATCH_EXECUTOR_NEVER_ALLOWED = listOf(
        "watch_invents_non_safety_plan",
        "watch_optimizes_by_stopping_microphone",
        "watch_shows_operational_chatter_as_primary_content"
    )

    fun putInto(
        json: JSONObject,
        status: ClawHarkStatus,
        payload: AgentFacePayload,
        nowMs: Long,
        localDynamic: DynamicFaceState? = DynamicFaceRules.arbitrate(status, payload, nowMs).localState,
        agentDynamic: DynamicFaceState? = DynamicFaceRules.arbitrate(status, payload, nowMs).agentState
    ) {
        val micDecision = MicExecutionContract.evaluate(status)
        val movement = MovementModePolicy.classify(status, nowMs)
        val physiology = PersonalPhysiologyEngine.assess(status, nowMs)
        val battery = AdaptiveBatteryGovernor.plan(
            status = status,
            agentEffectivePriority = payload.rootEffectivePriority(nowMs),
            micDecision = micDecision
        )
        val capability = WatchCapabilityLayer.profile(status)
        val execution = AgentExecutionPolicy.decide(
            status = status,
            payload = payload,
            nowMs = nowMs,
            localDynamic = localDynamic,
            agentDynamic = agentDynamic,
            micDecision = micDecision,
            physiology = physiology,
            movement = movement
        )

        AgentExecutorEvidenceEnvelopeFields.putInto(
            json = json,
            decisionAuthority = execution.decisionAuthority,
            executorRole = execution.executorRole,
            owner = execution.owner,
            outcome = execution.outcome,
            requestedMode = execution.requestedMode,
            executedMode = execution.executedMode,
            feedbackKey = execution.feedbackKey,
            reason = execution.reason,
            evidence = execution.evidence
        )
        json.put("agent_standing_directive_count", payload.standingDirectives.size)
        json.putStringArray(
            "agent_standing_directive_names",
            payload.standingDirectives.map { it.name }.filter { it.isNotBlank() }
        )
        json.putStringArray(
            "agent_standing_directive_required_signals",
            payload.standingDirectives
                .flatMap { it.requiredSignals }
                .filter { it.isNotBlank() }
                .distinct()
        )
        json.putStringArray(
            "agent_standing_directive_feedback_keys",
            payload.standingDirectives
                .mapNotNull { it.feedbackKey?.takeIf(String::isNotBlank) }
                .distinct()
        )

        MicContractEvidenceFields.putInto(json, micDecision)

        AdaptiveBatteryEvidenceFields.putInto(json, battery)

        CapabilityEvidenceFields.putInto(json, capability)

        PhysiologyEvidenceFields.putInto(json, physiology)

        MovementModeEvidenceFields.putInto(json, movement)
    }

    private fun JSONObject.putStringArray(name: String, values: List<String>) {
        put(name, JSONArray(values))
    }
}
