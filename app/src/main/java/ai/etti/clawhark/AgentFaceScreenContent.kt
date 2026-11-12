package ai.etti.clawhark

import org.json.JSONObject

sealed class AgentFaceScreenContent {
    data class Dynamic(
        val state: DynamicFaceState,
        val presentation: ClawHarkPresentation
    ) : AgentFaceScreenContent()

    data class Drive(val payload: AgentFacePayload, val presentation: ClawHarkPresentation) : AgentFaceScreenContent()
    data class Presentation(val presentation: ClawHarkPresentation) : AgentFaceScreenContent()
}

data class AgentFaceDynamicScreenText(
    val modeText: String,
    val headlineText: String,
    val messageText: String,
    val statusText: String = ""
)

data class AgentFaceDriveScreenText(
    val modeText: String,
    val headlineText: String,
    val messageText: String,
    val itemsText: String,
    val statusText: String
)

private data class PriorityFeedbackAuditToken(
    val key: String,
    val generated: Boolean,
    val outcome: String,
    val reason: String,
    val competingMode: String?,
    val competingPrioritySource: String?,
    val competingProtected: Boolean?,
    val priorityMargin: Int?
)

object AgentFaceScreenText {
    fun dynamic(
        state: DynamicFaceState,
        presentation: ClawHarkPresentation,
        payload: AgentFacePayload? = null,
        status: ClawHarkStatus? = null,
        nowMs: Long? = null
    ): AgentFaceDynamicScreenText {
        val headline = WatchFaceCenterText.title(presentation)
            .takeIf { it.isNotBlank() }
            ?: state.largeText
        val message = WatchFaceCenterText.body(presentation)
            .ifBlank {
                if (state.message.isBlank()) {
                    state.headline
                } else {
                    listOf(state.headline, state.message)
                        .filter { it.isNotBlank() }
                        .joinToString("\n")
                }
            }
        return AgentFaceDynamicScreenText(
            modeText = presentation.mode.replace('_', ' '),
            headlineText = headline,
            messageText = message,
            statusText = ""
        )
    }

    fun drive(
        payload: AgentFacePayload,
        presentation: ClawHarkPresentation,
        status: ClawHarkStatus,
        nowMs: Long
    ): AgentFaceDriveScreenText {
        val selectedLines = WatchFaceCenterText.lines(presentation)
        val headline = selectedLines.firstOrNull()
            ?: presentation.title.takeIf { it.isNotBlank() }
            ?: payload.headline
        val message = selectedLines
            .drop(1)
            .joinToString("\n")
            .ifBlank {
                presentation.detailText.ifBlank {
                    payload.message.ifBlank { "No active Agent update." }
                }
            }
        return AgentFaceDriveScreenText(
            modeText = "",
            headlineText = headline,
            messageText = message,
            itemsText = "",
            statusText = ""
        )
    }

    fun detailText(
        payload: AgentFacePayload,
        status: ClawHarkStatus,
        nowMs: Long,
        selectedPresentation: ClawHarkPresentation? = null
    ): String {
        val presentation = selectedPresentation
            ?: WatchFaceDecisionSelector.select(status, payload, nowMs).presentation
        val agentFaceAge = payload.ageLabel(nowMs)
        val priorityAudit = priorityAuditText(payload, status, nowMs, presentation)
        return buildString {
            append("Agent: ").append(payload.headline).append(" · ").append(agentFaceAge).append('\n')
            append("Why: ").append(payload.message.ifBlank { "No current rationale." }).append('\n')
            presentation.detailText
                .takeIf { it.isNotBlank() }
                ?.let { append("Watch: ").append(it).append('\n') }
            priorityAudit
                .takeIf { it.isNotBlank() }
                ?.let { append(it).append('\n') }
        }.trimEnd()
    }

    fun presentationStatusText(
        presentation: ClawHarkPresentation,
        payload: AgentFacePayload,
        status: ClawHarkStatus,
        nowMs: Long
    ): String {
        val localAudit = presentation.auditEvidence
            .takeIf { it.isNotEmpty() }
            ?.joinToString("\n")
        return localAudit
            ?.takeIf { it.isNotBlank() }
            ?: detailText(payload, status, nowMs, presentation)
    }

    private fun priorityAuditText(
        payload: AgentFacePayload,
        status: ClawHarkStatus,
        nowMs: Long,
        presentation: ClawHarkPresentation
    ): String {
        val decision = WatchFaceDecisionSelector.select(status, payload, nowMs)
        val feedbackByTarget = feedbackAuditByTarget(
            payload = payload,
            nowMs = nowMs,
            decision = decision
        )
        return buildList {
            rootPriorityAuditLine(
                payload = payload,
                nowMs = nowMs,
                presentation = presentation,
                feedbackAudit = feedbackByTarget["root"]
            )?.let(::add)
            dynamicPriorityAuditLine(
                payload = payload,
                decision = decision,
                nowMs = nowMs,
                feedbackAudit = feedbackByTarget["dynamic_context"]
            )?.let(::add)
        }.joinToString("\n")
    }

    private fun feedbackAuditByTarget(
        payload: AgentFacePayload,
        nowMs: Long,
        decision: WatchFaceDecision
    ): Map<String, PriorityFeedbackAuditToken> {
        val audit = JSONObject()
        AgentFaceAuditFields.putInto(
            json = audit,
            payload = payload,
            nowMs = nowMs,
            candidateDynamicState = decision.dynamicCandidate,
            selectedDynamicState = decision.selectedDynamicFace,
            competingDynamicState = decision.competingDynamicCandidate,
            presentationMode = decision.presentation.mode
        )
        val events = audit.optJSONArray("agent_face_priority_feedback_events") ?: return emptyMap()
        return buildMap {
            for (index in 0 until events.length()) {
                val event = events.optJSONObject(index) ?: continue
                val target = event.optString("target").takeIf { it.isNotBlank() } ?: continue
                val key = event.optString("feedback_key").takeIf { it.isNotBlank() } ?: continue
                put(
                    target,
                    PriorityFeedbackAuditToken(
                        key = key,
                        generated = event.optBoolean("feedback_key_generated", false),
                        outcome = event.optString("outcome").takeIf { it.isNotBlank() } ?: "not_evaluated",
                        reason = event.optString("reason").takeIf { it.isNotBlank() } ?: "selection_not_evaluated",
                        competingMode = event.optString("competing_mode").takeIf { it.isNotBlank() },
                        competingPrioritySource = event.optString("competing_priority_source").takeIf { it.isNotBlank() },
                        competingProtected = event.optionalBoolean("competing_protected"),
                        priorityMargin = event.optionalInt("priority_margin")
                    )
                )
            }
        }
    }

    private fun rootPriorityAuditLine(
        payload: AgentFacePayload,
        nowMs: Long,
        presentation: ClawHarkPresentation,
        feedbackAudit: PriorityFeedbackAuditToken?
    ): String? {
        val shouldShow = payload.priority != "normal" ||
            payload.priorityReason?.isNotBlank() == true ||
            payload.feedbackKey?.isNotBlank() == true ||
            feedbackAudit != null ||
            payload.priorityFreshForMs != null ||
            payload.priorityDecayPerHour != null
        if (!shouldShow) return null

        return buildAuditLine(
            prefix = "Priority",
            scope = "root",
            effectivePriority = payload.rootEffectivePriority(nowMs),
            basePriority = payload.rootPriorityBase(),
            outcome = rootPriorityOutcome(presentation, feedbackAudit),
            feedbackKey = payload.feedbackKey,
            feedbackAudit = feedbackAudit,
            reason = payload.priorityReason,
            timestampFault = payload.hasRootPriorityTimestampFault(nowMs)
        )
    }

    private fun dynamicPriorityAuditLine(
        payload: AgentFacePayload,
        decision: WatchFaceDecision,
        nowMs: Long,
        feedbackAudit: PriorityFeedbackAuditToken?
    ): String? {
        val context = payload.dynamicContext ?: return null
        return buildAuditLine(
            prefix = "Dynamic",
            scope = dynamicAuditScope(context.mode),
            effectivePriority = context.effectivePriority(payload.updatedAtMs, nowMs),
            basePriority = context.priority,
            outcome = dynamicContextOutcome(decision, feedbackAudit),
            feedbackKey = context.feedbackKey,
            feedbackAudit = feedbackAudit,
            reason = context.priorityReason,
            timestampFault = context.hasPriorityTimestampFault(payload.updatedAtMs, nowMs)
        )
    }

    private fun buildAuditLine(
        prefix: String,
        scope: String,
        effectivePriority: Int,
        basePriority: Int,
        outcome: String,
        feedbackKey: String?,
        feedbackAudit: PriorityFeedbackAuditToken?,
        reason: String?,
        timestampFault: Boolean
    ): String {
        val parts = mutableListOf(
            "$scope $effectivePriority/$basePriority",
            outcome
        )
        feedbackAudit?.let { token ->
            val label = if (token.generated) "auto feedback" else "feedback"
            token.key.compactAuditToken(48)?.let { parts += "$label $it" }
            token.priorityMargin?.let { margin -> parts += "margin ${margin.signedAuditValue()}" }
            token.protectedCompetitorLabel()?.let { parts += it }
        } ?: feedbackKey?.compactAuditToken(48)?.let { parts += "feedback $it" }
        reason?.compactAuditToken(64)?.let { parts += it }
        if (timestampFault) parts += "future timestamp"
        return "$prefix: ${parts.joinToString(" · ")}"
    }

    private fun rootPriorityOutcome(
        presentation: ClawHarkPresentation,
        feedbackAudit: PriorityFeedbackAuditToken?
    ): String {
        val outcome = feedbackAudit?.outcome ?: return presentation.mode
        val competitor = feedbackAudit.competitorLabel()
        return when (outcome) {
            "selected_drive" -> presentation.mode
            "selected_takeover" -> "selected takeover"
            "preempted_by_local" -> "preempted by ${competitor ?: "local"}"
            "lost_to_local" -> "lost to ${competitor ?: "local"}"
            "preempted" -> "preempted by ${competitor ?: presentation.mode}"
            "inactive" -> "inactive"
            "ineligible" -> "ineligible"
            "not_candidate" -> "not candidate"
            "not_selected" -> "not selected"
            else -> outcome.replace('_', ' ')
        }
    }

    private fun dynamicContextOutcome(
        decision: WatchFaceDecision,
        feedbackAudit: PriorityFeedbackAuditToken?
    ): String {
        feedbackAudit?.let { return dynamicFeedbackOutcome(it) }
        val agent = decision.agentDynamicCandidate ?: return "not candidate"
        return when {
            decision.selectedDynamicFace?.prioritySource == "agent" -> "selected"
            decision.dynamicCandidate?.prioritySource == "agent" &&
                decision.presentation.mode != agent.mode -> "preempted by ${decision.presentation.mode}"
            decision.dynamicCandidate?.prioritySource != "agent" ->
                "lost to ${decision.dynamicCandidate?.mode ?: decision.presentation.mode}"
            else -> "not selected"
        }
    }

    private fun dynamicFeedbackOutcome(feedbackAudit: PriorityFeedbackAuditToken): String {
        val competitor = feedbackAudit.competitorLabel()
        return when (feedbackAudit.outcome) {
            "selected" -> "selected"
            "lost_to_local" -> "lost to ${competitor ?: "local"}"
            "preempted" -> "preempted by ${competitor ?: "safety"}"
            "not_candidate",
            "ineligible",
            "inactive" -> feedbackAudit.reasonLabel()
            "not_selected" -> "not selected"
            else -> feedbackAudit.outcome.replace('_', ' ')
        }
    }

    private fun PriorityFeedbackAuditToken.reasonLabel(): String =
        when (reason) {
            "priority_below_takeover_threshold" -> "below takeover threshold"
            "ineligible_insufficient_visible_lines" -> "insufficient visible lines"
            "payload_expired" -> "payload expired"
            "context_expired" -> "context expired"
            "starts_in_future" -> "starts in future"
            "takeover_false" -> "takeover false"
            "not_candidate" -> "not candidate"
            else -> reason
                .removePrefix("ineligible_")
                .replace('_', ' ')
                .takeIf { it.isNotBlank() }
                ?: outcome.replace('_', ' ')
        }

    private fun PriorityFeedbackAuditToken.competitorLabel(): String? =
        competingMode ?: reason
            .removePrefix("preempted_by_local_")
            .removePrefix("preempted_by_")
            .removePrefix("lost_to_local_")
            .removePrefix("lost_to_")
            .takeIf { it != reason && it.isNotBlank() }

    private fun PriorityFeedbackAuditToken.protectedCompetitorLabel(): String? {
        if (competingProtected != true) return null
        val source = competingPrioritySource
            ?.replace('_', ' ')
            ?.takeIf { it.isNotBlank() }
            ?: "competitor"
        return "protected $source"
    }

    private fun dynamicAuditScope(mode: String): String {
        return AgentDynamicContextContract.normalizeMode(mode)
            .removePrefix("agent_")
    }

    private fun String.compactAuditToken(limit: Int): String? {
        val compact = trim()
            .replace(Regex("\\s+"), " ")
            .takeIf { it.isNotBlank() }
            ?: return null
        return if (compact.length <= limit) compact else compact.take(limit - 3) + "..."
    }

    private fun Int.signedAuditValue(): String = if (this > 0) "+$this" else toString()

    private fun JSONObject.optionalBoolean(name: String): Boolean? =
        if (has(name) && !isNull(name)) optBoolean(name) else null

    private fun JSONObject.optionalInt(name: String): Int? =
        if (has(name) && !isNull(name)) optInt(name) else null
}

object AgentFaceScreenSelector {
    fun select(
        status: ClawHarkStatus,
        payload: AgentFacePayload,
        nowMs: Long
    ): AgentFaceScreenContent {
        val decision = WatchFaceDecisionSelector.select(status, payload, nowMs)
        decision.selectedDynamicFace?.let {
            return AgentFaceScreenContent.Dynamic(
                state = it,
                presentation = decision.presentation
            )
        }
        return if (decision.presentation.mode == "agent_drive") {
            AgentFaceScreenContent.Drive(
                payload = payload,
                presentation = decision.presentation
            )
        } else {
            AgentFaceScreenContent.Presentation(decision.presentation)
        }
    }
}
