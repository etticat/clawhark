package ai.etti.clawhark

import java.util.Locale

enum class AgentExecutionOwner {
    Agent,
    WatchOverlay,
    WatchSafety,
    Fallback
}

enum class AgentDecisionAuthority {
    Agent,
    AgentUnavailable
}

enum class WatchExecutorRole {
    DirectAgentExecutor,
    JustInTimeOverlay,
    SafetyRecovery,
    FallbackRenderer
}

enum class AgentExecutionOutcome {
    ExecuteAgent,
    ApplyLocalOverlay,
    SafetyPreempt,
    FallbackNoAgent,
    RejectStaleAgent
}

data class AgentExecutionDecision(
    val owner: AgentExecutionOwner,
    val outcome: AgentExecutionOutcome,
    val requestedMode: String?,
    val executedMode: String,
    val feedbackKey: String?,
    val reason: String,
    val evidence: List<String>,
    val decisionAuthority: AgentDecisionAuthority,
    val executorRole: WatchExecutorRole
)

object AgentExecutionPolicy {
    fun decide(
        status: ClawHarkStatus,
        payload: AgentFacePayload,
        nowMs: Long,
        localDynamic: DynamicFaceState? = DynamicFaceRules.arbitrate(status, payload, nowMs).localState,
        agentDynamic: DynamicFaceState? = DynamicFaceRules.arbitrate(status, payload, nowMs).agentState,
        micDecision: MicContractDecision = MicExecutionContract.evaluate(status),
        physiology: PersonalPhysiologyAssessment = PersonalPhysiologyEngine.assess(status, nowMs),
        movement: MovementModeDecision = MovementModePolicy.classify(status, nowMs)
    ): AgentExecutionDecision {
        val requestedMode = payload.dynamicContext?.mode?.let { "agent_$it" } ?: payload.mode
        val requestedFeedbackKey = payload.dynamicContext?.feedbackKey ?: payload.feedbackKey
        val agentLines = AgentFaceVisibleLines.normalDriveLines(payload, nowMs)
        val agentEvidence = agentLines.ifEmpty { agentDynamic?.auditEvidence.orEmpty() }
        val hasValidAgent = payload.driveBacked && agentEvidence.isNotEmpty()

        if (micDecision.blocksAgent) {
            return AgentExecutionDecision(
                owner = AgentExecutionOwner.WatchSafety,
                outcome = AgentExecutionOutcome.SafetyPreempt,
                requestedMode = requestedMode,
                executedMode = micDecision.state.name,
                feedbackKey = requestedFeedbackKey
                    ?: generatedFeedbackKey("safety", micDecision.reason, micDecision.state.name),
                reason = micDecision.reason,
                evidence = micDecision.evidence,
                decisionAuthority = AgentDecisionAuthority.Agent,
                executorRole = WatchExecutorRole.SafetyRecovery
            )
        }

        if (payload.driveBacked && payload.isExpired(nowMs)) {
            return AgentExecutionDecision(
                owner = AgentExecutionOwner.Fallback,
                outcome = AgentExecutionOutcome.RejectStaleAgent,
                requestedMode = requestedMode,
                executedMode = localDynamic?.mode ?: "health_fallback",
                feedbackKey = requestedFeedbackKey
                    ?: generatedFeedbackKey("stale", requestedMode, localDynamic?.mode ?: "health_fallback"),
                reason = "agent_payload_expired",
                evidence = listOf(
                    "drive_backed=true",
                    "expires_at_ms=${payload.expiresAtMs}",
                    "now_ms=$nowMs",
                    "content_lines=${AgentFaceVisibleLines.driveContentLines(payload).size}",
                    "agent_dynamic=${agentDynamic != null}"
                ),
                decisionAuthority = AgentDecisionAuthority.AgentUnavailable,
                executorRole = WatchExecutorRole.FallbackRenderer
            )
        }

        if (!hasValidAgent) {
            return AgentExecutionDecision(
                owner = AgentExecutionOwner.Fallback,
                outcome = AgentExecutionOutcome.FallbackNoAgent,
                requestedMode = requestedMode,
                executedMode = localDynamic?.mode ?: "health_fallback",
                feedbackKey = requestedFeedbackKey
                    ?: generatedFeedbackKey("fallback", requestedMode, localDynamic?.mode ?: "health_fallback"),
                reason = "no_valid_agent_lines",
                evidence = listOf(
                    "drive_backed=${payload.driveBacked}",
                    "visible_lines=${agentLines.size}",
                    "agent_dynamic=${agentDynamic != null}"
                ),
                decisionAuthority = AgentDecisionAuthority.AgentUnavailable,
                executorRole = WatchExecutorRole.FallbackRenderer
            )
        }

        val overlay = localDynamic?.takeIf { shouldOverlayLocal(it, movement, physiology) }
        if (overlay != null) {
            val reason = localOverlayReason(overlay, movement, physiology)
            return AgentExecutionDecision(
                owner = AgentExecutionOwner.WatchOverlay,
                outcome = AgentExecutionOutcome.ApplyLocalOverlay,
                requestedMode = requestedMode,
                executedMode = overlay.mode,
                feedbackKey = requestedFeedbackKey
                    ?: overlay.feedbackKey
                    ?: generatedFeedbackKey("overlay", overlay.mode, reason),
                reason = reason,
                evidence = overlay.auditEvidence.ifEmpty { overlay.evidence },
                decisionAuthority = AgentDecisionAuthority.Agent,
                executorRole = WatchExecutorRole.JustInTimeOverlay
            )
        }

        return AgentExecutionDecision(
            owner = AgentExecutionOwner.Agent,
            outcome = AgentExecutionOutcome.ExecuteAgent,
            requestedMode = requestedMode,
            executedMode = requestedMode ?: "agent_drive",
            feedbackKey = requestedFeedbackKey
                ?: generatedFeedbackKey("agent", requestedMode ?: "agent_drive"),
            reason = "agent_primary_decision",
            evidence = agentEvidence,
            decisionAuthority = AgentDecisionAuthority.Agent,
            executorRole = WatchExecutorRole.DirectAgentExecutor
        )
    }

    private fun shouldOverlayLocal(
        local: DynamicFaceState,
        movement: MovementModeDecision,
        physiology: PersonalPhysiologyAssessment
    ): Boolean {
        if (local.mode == CyclingHeartRateZonePolicy.MODE) return true
        if (DynamicFaceRules.isProtectedLocalDynamicState(local)) return true
        if (movement.mode == MovementMode.Cycling && local.mode == "movement_hr") return true
        return false
    }

    private fun localOverlayReason(
        local: DynamicFaceState,
        movement: MovementModeDecision,
        physiology: PersonalPhysiologyAssessment
    ): String = when {
        local.mode == CyclingHeartRateZonePolicy.MODE -> "live_cycling_zone_overlay"
        DynamicFaceRules.isProtectedLocalDynamicState(local) -> "protected_live_local_overlay"
        movement.mode == MovementMode.Cycling -> "cycling_movement_overlay"
        physiology.state == PhysiologyState.HighStrain -> "high_physiology_overlay"
        else -> "live_local_overlay"
    }

    private fun generatedFeedbackKey(vararg parts: String?): String {
        val body = parts
            .mapNotNull { it?.takeIf(String::isNotBlank) }
            .joinToString("-")
            .lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .take(MAX_GENERATED_FEEDBACK_KEY_BODY_CHARS)
            .ifBlank { "decision" }
        return "auto-$body"
    }

    private const val MAX_GENERATED_FEEDBACK_KEY_BODY_CHARS = 72
}
