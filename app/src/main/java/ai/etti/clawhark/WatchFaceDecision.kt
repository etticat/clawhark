package ai.etti.clawhark

data class WatchFaceDecision(
    val dynamicCandidate: DynamicFaceState?,
    val selectedDynamicFace: DynamicFaceState?,
    val presentation: ClawHarkPresentation,
    val localDynamicCandidate: DynamicFaceState? = null,
    val agentDynamicCandidate: DynamicFaceState? = null,
    val competingDynamicCandidate: DynamicFaceState? = null,
    val agentExecutionDecision: AgentExecutionDecision? = null
)

object WatchFaceDecisionSelector {
    fun select(
        status: ClawHarkStatus,
        payload: AgentFacePayload,
        nowMs: Long
    ): WatchFaceDecision {
        val arbitration = DynamicFaceRules.arbitrate(status, payload, nowMs)
        val executionDecision = AgentExecutionPolicy.decide(
            status = status,
            payload = payload,
            nowMs = nowMs,
            localDynamic = arbitration.localState,
            agentDynamic = arbitration.agentState
        )
        val dynamicCandidate = when (executionDecision.outcome) {
            AgentExecutionOutcome.ExecuteAgent -> arbitration.agentState ?: arbitration.localState
            AgentExecutionOutcome.ApplyLocalOverlay -> arbitration.localState
            AgentExecutionOutcome.SafetyPreempt ->
                arbitration.localState
                    ?.takeIf(DynamicFaceRules::isProtectedLocalDynamicState)
                    ?: arbitration.agentState
                    ?: arbitration.localState
            AgentExecutionOutcome.FallbackNoAgent,
            AgentExecutionOutcome.RejectStaleAgent -> arbitration.localState
        }
        val presentation = WatchFaceStatusPresentation.selectForExecutorCandidate(
            status = status,
            payload = payload,
            nowMs = nowMs,
            dynamicCandidate = dynamicCandidate
        )
        val competingDynamicCandidate = when (dynamicCandidate) {
            null -> arbitration.localState ?: arbitration.agentState
            arbitration.localState -> arbitration.agentState
            arbitration.agentState -> arbitration.localState
            else -> arbitration.selectedState
        }
        return WatchFaceDecision(
            dynamicCandidate = dynamicCandidate,
            selectedDynamicFace = dynamicCandidate?.takeIf { presentation.mode == it.mode },
            presentation = presentation,
            localDynamicCandidate = arbitration.localState,
            agentDynamicCandidate = arbitration.agentState,
            competingDynamicCandidate = competingDynamicCandidate,
            agentExecutionDecision = executionDecision
        )
    }
}
