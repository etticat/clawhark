package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Locale

object AgentFaceAuditFields {
    fun decisionSignature(
        payload: AgentFacePayload,
        nowMs: Long,
        candidateDynamicState: DynamicFaceState? = null,
        selectedDynamicState: DynamicFaceState? = candidateDynamicState,
        competingDynamicState: DynamicFaceState? = null,
        presentationMode: String? = null
    ): String {
        val json = JSONObject()
        putInto(
            json = json,
            payload = payload,
            nowMs = nowMs,
            candidateDynamicState = candidateDynamicState,
            selectedDynamicState = selectedDynamicState,
            competingDynamicState = competingDynamicState,
            presentationMode = presentationMode
        )
        return signatureFrom(json)
    }

    fun putInto(
        json: JSONObject,
        payload: AgentFacePayload,
        nowMs: Long,
        candidateDynamicState: DynamicFaceState? = null,
        selectedDynamicState: DynamicFaceState? = candidateDynamicState,
        competingDynamicState: DynamicFaceState? = null,
        presentationMode: String? = null
    ) {
        OPTIONAL_FIELDS.forEach(json::remove)
        json.put("agent_face_drive_backed", payload.driveBacked)
        json.put("agent_face_expired", payload.isExpired(nowMs))
        json.put("agent_face_mode", payload.mode)
        json.put("agent_face_priority", payload.priority)
        if (payload.driveBacked) {
            putControlPlaneFields(json, payload)
            putRootPriorityFields(json, payload, nowMs)
            putRootPrioritySelectionFields(
                json = json,
                payload = payload,
                nowMs = nowMs,
                candidateDynamicState = candidateDynamicState,
                selectedDynamicState = selectedDynamicState,
                competingDynamicState = competingDynamicState,
                presentationMode = presentationMode
            )
            payload.priorityReason?.takeIf { it.isNotBlank() }
                ?.let { json.put("agent_face_priority_reason", it) }
            payload.feedbackKey?.takeIf { it.isNotBlank() }
                ?.let { json.put("agent_face_feedback_key", it) }
            payload.cyclingZoneTarget?.let { target ->
                json.put("agent_face_cycling_zone_2_low_bpm", target.lowBpm)
                json.put("agent_face_cycling_zone_2_high_bpm", target.highBpm)
            }
            putStandingDirectiveFields(json, payload)
        }
        json.put("agent_face_headline", payload.headline.takeIf { payload.driveBacked } ?: "")
        if (payload.driveBacked && payload.message.isNotBlank()) {
            json.put("agent_face_message", payload.message)
        }
        payload.updatedAtMs?.takeIf { payload.driveBacked }?.let {
            json.put("agent_face_updated_at_ms", it)
            json.put("agent_face_age_ms", (nowMs - it).coerceAtLeast(0L))
            payload.updatedAtSource
                ?.takeIf(String::isNotBlank)
                ?.let { source -> json.put("agent_face_updated_at_source", source) }
        }
        payload.expiresAtMs?.takeIf { payload.driveBacked }?.let { json.put("agent_face_expires_at_ms", it) }
        if (payload.driveBacked && payload.watchFaceLines.isNotEmpty()) {
            json.put("agent_face_watchface_lines", JSONArray(payload.watchFaceLines))
        }
        if (payload.driveBacked && !payload.backgroundImage.isNullOrBlank()) {
            json.put("agent_face_background_image", payload.backgroundImage)
            val driveFileName = AgentFaceBackgroundImage.normalizedDriveFileName(payload.backgroundImage)
            json.put("agent_face_background_image_valid_drive_name", driveFileName != null)
            driveFileName?.let {
                json.put("agent_face_background_drive_file_name", it)
                json.put("agent_face_background_source", "Drive")
            }
        }
        val visibleLines = AgentFaceVisibleLines.normalDriveLines(payload, nowMs)
        if (visibleLines.isNotEmpty()) {
            json.put("agent_face_visible_watchface_lines", JSONArray(visibleLines))
            json.put("agent_face_visible_watchface_line_count", visibleLines.size)
        }
        val items = payload.displayItems(limit = 3)
        if (payload.driveBacked && items.isNotEmpty()) {
            json.put("agent_face_items", JSONArray(items))
        }
        payload.dynamicContext?.takeIf { payload.driveBacked }?.let { context ->
            val eligibility = context.auditEligibility(payload, nowMs)
            val effectivePriority = context.effectivePriority(payload.updatedAtMs, nowMs)
            val contextCandidate = candidateDynamicState?.prioritySource == "agent"
            val safetyCompetitor = safetyPresentationCompetitorOrNull(
                presentationMode,
                candidateDynamicState
            )
            val preemptedByPresentation = contextCandidate && safetyCompetitor != null
            val contextSelected = selectedDynamicState?.prioritySource == "agent" &&
                !preemptedByPresentation
            val competingLocalState = if (preemptedByPresentation) {
                null
            } else {
                competingDynamicState
                    ?.takeIf { it.prioritySource != "agent" }
                    ?: candidateDynamicState
                        ?.takeIf { !contextSelected && it.prioritySource != "agent" }
            }
            val selectionReason = context.selectionReason(
                payload = payload,
                nowMs = nowMs,
                eligibility = eligibility,
                candidateDynamicState = candidateDynamicState,
                selectedDynamicState = selectedDynamicState,
                presentationMode = presentationMode
            )
            json.put("agent_face_dynamic_context_mode", context.mode)
            json.put("agent_face_dynamic_context_priority", context.priority)
            json.put("agent_face_dynamic_context_effective_priority", effectivePriority)
            json.put(
                "agent_face_dynamic_context_min_takeover_priority",
                DynamicFacePriority.MIN_AGENT_TAKEOVER_PRIORITY
            )
            json.put("agent_face_dynamic_context_active", eligibility.active)
            json.put("agent_face_dynamic_context_eligible", eligibility.eligible)
            json.put("agent_face_dynamic_context_eligibility_reason", eligibility.reason)
            json.put("agent_face_dynamic_context_visible_line_count", eligibility.visibleLineCount)
            json.put(
                "agent_face_dynamic_context_min_visible_lines",
                AgentDynamicContextContract.MIN_VISIBLE_LINES
            )
            json.put("agent_face_dynamic_context_candidate", contextCandidate)
            json.put("agent_face_dynamic_context_selected", contextSelected)
            json.put("agent_face_dynamic_context_selection_reason", selectionReason)
            json.put(
                "agent_face_dynamic_context_selection_outcome",
                context.selectionOutcome(
                    payload = payload,
                    nowMs = nowMs,
                    eligibility = eligibility,
                    candidateDynamicState = candidateDynamicState,
                    selectedDynamicState = selectedDynamicState,
                    presentationMode = presentationMode
                )
            )
            priorityMarginVsCandidate(
                eligibility,
                effectivePriority,
                candidateDynamicState,
                competingLocalState,
                safetyCompetitor
            )
                ?.let { json.put("agent_face_dynamic_context_priority_margin", it) }
            if (eligibility.eligible && competingLocalState != null) {
                json.put("agent_face_dynamic_context_competing_mode", competingLocalState.mode)
                json.put("agent_face_dynamic_context_competing_priority", competingLocalState.priority)
                json.put("agent_face_dynamic_context_competing_priority_source", competingLocalState.prioritySource)
                json.put(
                    "agent_face_dynamic_context_competing_protected",
                    DynamicFaceRules.isProtectedLocalDynamicState(competingLocalState)
                )
            } else if (eligibility.eligible && safetyCompetitor != null) {
                json.put("agent_face_dynamic_context_competing_mode", safetyCompetitor.mode)
                json.put("agent_face_dynamic_context_competing_priority", safetyCompetitor.priority)
                json.put("agent_face_dynamic_context_competing_priority_source", safetyCompetitor.prioritySource)
                json.put("agent_face_dynamic_context_competing_protected", safetyCompetitor.isProtected)
            }
            context.priorityAgeMs(payload.updatedAtMs, nowMs)
                ?.let { json.put("agent_face_dynamic_context_priority_age_ms", it) }
            context.priorityFutureSkewMs(payload.updatedAtMs, nowMs)
                ?.let { json.put("agent_face_dynamic_context_priority_future_skew_ms", it) }
            if (context.hasPriorityTimestampFault(payload.updatedAtMs, nowMs)) {
                json.put("agent_face_dynamic_context_priority_timestamp_fault", true)
            }
            putPriorityFreshnessFields(
                json = json,
                freshForMs = context.priorityFreshForMs,
                effectiveKey = "agent_face_dynamic_context_priority_fresh_for_ms",
                requestedKey = "agent_face_dynamic_context_priority_requested_fresh_for_ms"
            )
            putPriorityDecayFields(
                json = json,
                decayPerHour = context.priorityDecayPerHour,
                effectiveKey = "agent_face_dynamic_context_priority_decay_per_hour",
                requestedKey = "agent_face_dynamic_context_priority_requested_decay_per_hour"
            )
            context.priorityReason?.takeIf { it.isNotBlank() }
                ?.let { json.put("agent_face_dynamic_context_priority_reason", it) }
            context.feedbackKey?.takeIf { it.isNotBlank() }
                ?.let { json.put("agent_face_dynamic_context_feedback_key", it) }
            json.put("agent_face_dynamic_context_takeover", context.takeover)
            json.put("agent_face_dynamic_context_minimal", context.minimal)
            context.largeText?.takeIf { it.isNotBlank() }?.let { json.put("agent_face_dynamic_context_large_text", it) }
            context.headline?.takeIf { it.isNotBlank() }?.let { json.put("agent_face_dynamic_context_headline", it) }
            context.message?.takeIf { it.isNotBlank() }?.let { json.put("agent_face_dynamic_context_message", it) }
            context.metricScale?.let { json.put("agent_face_dynamic_context_metric_scale", it) }
            context.accentColor?.takeIf { it.isNotBlank() }?.let { json.put("agent_face_dynamic_context_accent_color", it) }
            context.backgroundColor?.takeIf { it.isNotBlank() }?.let { json.put("agent_face_dynamic_context_background_color", it) }
            context.startsAtMs?.let { json.put("agent_face_dynamic_context_starts_at_ms", it) }
            context.expiresAtMs?.let { json.put("agent_face_dynamic_context_expires_at_ms", it) }
            if (context.evidence.isNotEmpty()) {
                json.put("agent_face_dynamic_context_evidence", JSONArray(context.evidence))
            }
            if (context.watchFaceLines.isNotEmpty()) {
                json.put("agent_face_dynamic_context_watchface_lines", JSONArray(context.watchFaceLines))
                json.put("agent_face_dynamic_context_watchface_line_count", context.watchFaceLines.size)
            }
        }
        val decisionSignature = signatureFrom(json)
        json.put("agent_face_decision_signature_version", DECISION_SIGNATURE_VERSION)
        json.put("agent_face_decision_signature", decisionSignature)
        putPriorityFeedbackEvents(json, decisionSignature)
    }

    private fun putStandingDirectiveFields(json: JSONObject, payload: AgentFacePayload) {
        val directives = payload.standingDirectives
        if (directives.isEmpty()) return
        val names = directives.map { it.name }.filter { it.isNotBlank() }
        val signals = directives
            .flatMap { it.requiredSignals }
            .filter { it.isNotBlank() }
            .distinct()
        val feedbackKeys = directives
            .mapNotNull { it.feedbackKey?.takeIf(String::isNotBlank) }
            .distinct()
        json.put("agent_face_standing_directive_count", directives.size)
        if (names.isNotEmpty()) {
            json.put("agent_face_standing_directive_names", JSONArray(names))
        }
        json.put("agent_face_standing_directive_max_priority", directives.maxOf { it.priority })
        if (signals.isNotEmpty()) {
            json.put("agent_face_standing_directive_required_signals", JSONArray(signals))
        }
        if (feedbackKeys.isNotEmpty()) {
            json.put("agent_face_standing_directive_feedback_keys", JSONArray(feedbackKeys))
        }
        json.put(
            "agent_face_standing_directives",
            JSONArray(
                directives.map { directive ->
                    JSONObject()
                        .put("name", directive.name)
                        .put("objective", directive.objective)
                        .put("priority", directive.priority)
                        .apply {
                            directive.cadenceMinutes?.let { put("cadence_minutes", it) }
                            directive.expiresAtMs?.let { put("expires_at_ms", it) }
                            if (directive.requiredSignals.isNotEmpty()) {
                                put("required_signals", JSONArray(directive.requiredSignals))
                            }
                            directive.feedbackKey?.takeIf(String::isNotBlank)
                                ?.let { put("feedback_key", it) }
                        }
                }
            )
        )
    }

    private fun putControlPlaneFields(json: JSONObject, payload: AgentFacePayload) {
        json.put("agent_face_control_plane_verified", payload.controlPlaneVerified())
        payload.decisionAuthority
            ?.takeIf { it.isNotBlank() }
            ?.let { json.put("agent_face_decision_authority", it) }
        payload.watchRole
            ?.takeIf { it.isNotBlank() }
            ?.let { json.put("agent_face_watch_role", it) }
        payload.controlPlane
            ?.takeIf { it.isNotBlank() }
            ?.let { json.put("agent_face_control_plane", it) }
        payload.executorBoundary
            ?.takeIf { it.isNotBlank() }
            ?.let { json.put("agent_face_executor_boundary", it) }
        payload.payloadSchemaVersion?.let { json.put("agent_face_payload_schema_version", it) }
        payload.decisionId
            ?.takeIf { it.isNotBlank() }
            ?.let { json.put("agent_face_decision_id", it) }
        payload.decisionEpochMs?.let { json.put("agent_face_decision_epoch_ms", it) }
        json.put("agent_face_payload_fingerprint_declared", !payload.payloadFingerprint.isNullOrBlank())
        json.put("agent_face_payload_fingerprint_verified", payload.payloadFingerprintVerified)
        payload.payloadFingerprint
            ?.takeIf { it.isNotBlank() }
            ?.let { json.put("agent_face_payload_fingerprint", it) }
        payload.computedPayloadFingerprint
            ?.takeIf { it.isNotBlank() }
            ?.let { json.put("agent_face_computed_payload_fingerprint", it) }
        payload.driveSyncedAtMs?.let { json.put("agent_face_drive_synced_at_ms", it) }
        payload.drivePayloadSha256
            ?.takeIf { it.isNotBlank() }
            ?.let { json.put("agent_face_drive_marker_payload_sha256", it) }
        payload.drivePayloadBytes?.let { json.put("agent_face_drive_marker_payload_bytes", it) }
    }

    private fun putPriorityFeedbackEvents(json: JSONObject, decisionSignature: String) {
        val events = JSONArray()
        val rootExplicitFeedbackKey = json.optNonBlankString("agent_face_feedback_key")
        val rootFeedbackKey = rootExplicitFeedbackKey
            ?: autoFeedbackKeyOrNull(json, "root", decisionSignature, "agent_face_priority_selection_outcome")
        rootFeedbackKey?.let { feedbackKey ->
            events.put(
                priorityFeedbackEvent(
                    target = "root",
                    feedbackKey = feedbackKey,
                    feedbackKeySource = if (rootExplicitFeedbackKey == null) {
                        "auto_decision_signature"
                    } else {
                        "companion"
                    },
                    decisionSignature = decisionSignature,
                    outcome = json.optNonBlankString("agent_face_priority_selection_outcome")
                        ?: "not_evaluated",
                    reason = json.optNonBlankString("agent_face_priority_selection_reason")
                        ?: "selection_not_evaluated",
                    effectivePriorityKey = "agent_face_effective_priority",
                    basePriorityKey = "agent_face_priority_base",
                    modeKey = "agent_face_priority_selection_mode",
                    priorityAgeMsKey = "agent_face_priority_age_ms",
                    priorityFutureSkewMsKey = "agent_face_priority_future_skew_ms",
                    priorityTimestampFaultKey = "agent_face_priority_timestamp_fault",
                    priorityFreshForMsKey = "agent_face_priority_fresh_for_ms",
                    priorityRequestedFreshForMsKey = "agent_face_priority_requested_fresh_for_ms",
                    priorityDecayPerHourKey = "agent_face_priority_decay_per_hour",
                    priorityRequestedDecayPerHourKey = "agent_face_priority_requested_decay_per_hour",
                    priorityReasonKey = "agent_face_priority_reason",
                    selectedKey = "agent_face_priority_selection_selected",
                    candidateKey = "agent_face_priority_selection_candidate",
                    marginKey = "agent_face_priority_selection_margin",
                    visibleLineCountKey = "agent_face_priority_selection_visible_line_count",
                    minVisibleLinesKey = "agent_face_priority_selection_min_visible_lines",
                    minTakeoverPriorityKey = "agent_face_priority_min_takeover_priority",
                    competingModeKey = "agent_face_priority_selection_competing_mode",
                    competingPriorityKey = "agent_face_priority_selection_competing_priority",
                    competingPrioritySourceKey = "agent_face_priority_selection_competing_priority_source",
                    competingProtectedKey = "agent_face_priority_selection_competing_protected",
                    source = json
                )
            )
        }
        val dynamicExplicitFeedbackKey = json.optNonBlankString("agent_face_dynamic_context_feedback_key")
        val dynamicFeedbackKey = dynamicExplicitFeedbackKey
            ?: autoFeedbackKeyOrNull(json, "dynamic_context", decisionSignature, "agent_face_dynamic_context_mode")
        dynamicFeedbackKey?.let { feedbackKey ->
            events.put(
                priorityFeedbackEvent(
                    target = "dynamic_context",
                    feedbackKey = feedbackKey,
                    feedbackKeySource = if (dynamicExplicitFeedbackKey == null) {
                        "auto_decision_signature"
                    } else {
                        "companion"
                    },
                    decisionSignature = decisionSignature,
                    outcome = json.optNonBlankString("agent_face_dynamic_context_selection_outcome")
                        ?: "not_evaluated",
                    reason = json.optNonBlankString("agent_face_dynamic_context_selection_reason")
                        ?: "selection_not_evaluated",
                    effectivePriorityKey = "agent_face_dynamic_context_effective_priority",
                    basePriorityKey = "agent_face_dynamic_context_priority",
                    modeKey = "agent_face_dynamic_context_mode",
                    priorityAgeMsKey = "agent_face_dynamic_context_priority_age_ms",
                    priorityFutureSkewMsKey = "agent_face_dynamic_context_priority_future_skew_ms",
                    priorityTimestampFaultKey = "agent_face_dynamic_context_priority_timestamp_fault",
                    priorityFreshForMsKey = "agent_face_dynamic_context_priority_fresh_for_ms",
                    priorityRequestedFreshForMsKey = "agent_face_dynamic_context_priority_requested_fresh_for_ms",
                    priorityDecayPerHourKey = "agent_face_dynamic_context_priority_decay_per_hour",
                    priorityRequestedDecayPerHourKey = "agent_face_dynamic_context_priority_requested_decay_per_hour",
                    priorityReasonKey = "agent_face_dynamic_context_priority_reason",
                    selectedKey = "agent_face_dynamic_context_selected",
                    candidateKey = "agent_face_dynamic_context_candidate",
                    marginKey = "agent_face_dynamic_context_priority_margin",
                    visibleLineCountKey = "agent_face_dynamic_context_visible_line_count",
                    minVisibleLinesKey = "agent_face_dynamic_context_min_visible_lines",
                    minTakeoverPriorityKey = "agent_face_dynamic_context_min_takeover_priority",
                    competingModeKey = "agent_face_dynamic_context_competing_mode",
                    competingPriorityKey = "agent_face_dynamic_context_competing_priority",
                    competingPrioritySourceKey = "agent_face_dynamic_context_competing_priority_source",
                    competingProtectedKey = "agent_face_dynamic_context_competing_protected",
                    source = json
                )
            )
        }
        if (events.length() > 0) {
            json.put("agent_face_priority_feedback_schema_version", PRIORITY_FEEDBACK_SCHEMA_VERSION)
            json.put("agent_face_priority_feedback_events", events)
        }
    }

    private fun autoFeedbackKeyOrNull(
        json: JSONObject,
        target: String,
        decisionSignature: String,
        requiredField: String
    ): String? {
        if (!json.optBoolean("agent_face_drive_backed", false)) return null
        if (!json.has(requiredField)) return null
        return "auto-$target-${decisionSignatureDigest(decisionSignature)}"
    }

    private fun decisionSignatureDigest(decisionSignature: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(decisionSignature.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { byte ->
            (byte.toInt() and 0xff).toString(16).padStart(2, '0')
        }
    }

    private fun priorityFeedbackEvent(
        target: String,
        feedbackKey: String,
        feedbackKeySource: String,
        decisionSignature: String,
        outcome: String,
        reason: String,
        effectivePriorityKey: String,
        basePriorityKey: String,
        modeKey: String,
        priorityAgeMsKey: String,
        priorityFutureSkewMsKey: String,
        priorityTimestampFaultKey: String,
        priorityFreshForMsKey: String,
        priorityRequestedFreshForMsKey: String,
        priorityDecayPerHourKey: String,
        priorityRequestedDecayPerHourKey: String,
        priorityReasonKey: String,
        selectedKey: String,
        candidateKey: String,
        marginKey: String,
        visibleLineCountKey: String,
        minVisibleLinesKey: String,
        minTakeoverPriorityKey: String,
        competingModeKey: String,
        competingPriorityKey: String,
        competingPrioritySourceKey: String,
        competingProtectedKey: String,
        source: JSONObject
    ): JSONObject {
        return JSONObject().apply {
            put("target", target)
            put("feedback_key", feedbackKey)
            put("feedback_key_source", feedbackKeySource)
            put("feedback_key_generated", feedbackKeySource != "companion")
            put("outcome", outcome)
            put("reason", reason)
            put("decision_signature", decisionSignature)
            put("decision_signature_version", DECISION_SIGNATURE_VERSION)
            source.copyIntTo(this, effectivePriorityKey, "effective_priority")
            source.copyIntTo(this, basePriorityKey, "base_priority")
            source.copyStringTo(this, modeKey, "mode")
            if (!has("mode")) put("mode", target)
            source.copyLongTo(this, priorityAgeMsKey, "priority_age_ms")
            source.copyLongTo(this, priorityFutureSkewMsKey, "priority_future_skew_ms")
            source.copyBooleanTo(this, priorityTimestampFaultKey, "priority_timestamp_fault")
            source.copyLongTo(this, priorityFreshForMsKey, "priority_fresh_for_ms")
            source.copyLongTo(this, priorityRequestedFreshForMsKey, "priority_requested_fresh_for_ms")
            source.copyDoubleTo(this, priorityDecayPerHourKey, "priority_decay_per_hour")
            source.copyDoubleTo(this, priorityRequestedDecayPerHourKey, "priority_requested_decay_per_hour")
            source.copyStringTo(this, priorityReasonKey, "priority_reason")
            put("selected", false)
            put("candidate", false)
            source.copyBooleanTo(this, selectedKey, "selected")
            source.copyBooleanTo(this, candidateKey, "candidate")
            source.copyIntTo(this, marginKey, "priority_margin")
            source.copyIntTo(this, visibleLineCountKey, "visible_line_count")
            if (!has("visible_line_count") && target == "root") {
                source.copyIntTo(this, "agent_face_visible_watchface_line_count", "visible_line_count")
            }
            if (!has("visible_line_count")) put("visible_line_count", 0)
            source.copyIntTo(this, minVisibleLinesKey, "min_visible_lines")
            if (!has("min_visible_lines")) put("min_visible_lines", AgentFaceVisibleLines.MIN_LINES)
            source.copyIntTo(this, minTakeoverPriorityKey, "min_takeover_priority")
            if (!has("min_takeover_priority")) {
                put("min_takeover_priority", DynamicFacePriority.MIN_AGENT_TAKEOVER_PRIORITY)
            }
            source.copyStringTo(this, competingModeKey, "competing_mode")
            source.copyIntTo(this, competingPriorityKey, "competing_priority")
            source.copyStringTo(this, competingPrioritySourceKey, "competing_priority_source")
            source.copyBooleanTo(this, competingProtectedKey, "competing_protected")
        }
    }

    private fun putRootPriorityFields(json: JSONObject, payload: AgentFacePayload, nowMs: Long) {
        json.put("agent_face_priority_base", payload.rootPriorityBase())
        json.put(
            "agent_face_effective_priority",
            payload.rootEffectivePriority(nowMs)
        )
        payload.rootPriorityAgeMs(nowMs)
            ?.let { json.put("agent_face_priority_age_ms", it) }
        payload.rootPriorityFutureSkewMs(nowMs)
            ?.let { json.put("agent_face_priority_future_skew_ms", it) }
        putPriorityFreshnessFields(
            json = json,
            freshForMs = payload.priorityFreshForMs,
            effectiveKey = "agent_face_priority_fresh_for_ms",
            requestedKey = "agent_face_priority_requested_fresh_for_ms"
        )
        putPriorityDecayFields(
            json = json,
            decayPerHour = payload.priorityDecayPerHour,
            effectiveKey = "agent_face_priority_decay_per_hour",
            requestedKey = "agent_face_priority_requested_decay_per_hour"
        )
        if (payload.hasRootPriorityTimestampFault(nowMs)) {
            json.put("agent_face_priority_timestamp_fault", true)
        }
    }

    private fun putPriorityFreshnessFields(
        json: JSONObject,
        freshForMs: Long?,
        effectiveKey: String,
        requestedKey: String
    ) {
        val effective = DynamicFacePriority.effectiveFreshForMs(freshForMs)
        json.put(effectiveKey, effective)
        val requested = freshForMs
        if (requested != null && requested >= 0L && requested != effective) {
            json.put(requestedKey, requested)
        }
    }

    private fun putPriorityDecayFields(
        json: JSONObject,
        decayPerHour: Double?,
        effectiveKey: String,
        requestedKey: String
    ) {
        val requested = decayPerHour?.takeIf { it.isFinite() && it >= 0.0 }
        val effective = DynamicFacePriority.effectiveDecayPerHour(requested)
        json.put(effectiveKey, effective)
        if (requested != null && requested != effective) {
            json.put(requestedKey, requested)
        }
    }

    private fun putRootPrioritySelectionFields(
        json: JSONObject,
        payload: AgentFacePayload,
        nowMs: Long,
        candidateDynamicState: DynamicFaceState?,
        selectedDynamicState: DynamicFaceState?,
        competingDynamicState: DynamicFaceState?,
        presentationMode: String?
    ) {
        if (payload.dynamicContext != null) return

        val effectivePriority = payload.rootEffectivePriority(nowMs)
        val rootCandidateState = selectedDynamicState.takeIfAgent()
            ?: candidateDynamicState.takeIfAgent()
            ?: competingDynamicState.takeIfAgent()
        val driveSelected = presentationMode == "agent_drive"
        val visibleLines = AgentFaceVisibleLines.normalDriveLines(payload, nowMs)
        val competingLocalState = competingDynamicState.takeIfLocal()
            ?: candidateDynamicState.takeIfLocal()
            ?: selectedDynamicState.takeIfLocal()
        val normalDrivePriorityCandidate = rootCandidateState == null &&
            !driveSelected &&
            visibleLines.isNotEmpty() &&
            effectivePriority >= DynamicFacePriority.MIN_AGENT_TAKEOVER_PRIORITY
        val driveSafetyCompetitor = safetyPresentationCompetitorForModeOrNull(presentationMode)
            ?.takeIf { normalDrivePriorityCandidate }
        val drivePreemptedBySafety = driveSafetyCompetitor != null
        val rootCandidate = rootCandidateState != null || drivePreemptedBySafety
        val rootWonArbitration = candidateDynamicState?.prioritySource == "agent" || drivePreemptedBySafety
        val legacyRootSafetyCompetitor = safetyPresentationCompetitorOrNull(
            presentationMode,
            rootCandidateState
        )
        val preemptedByPresentation = rootWonArbitration && legacyRootSafetyCompetitor != null
        val rootSelected = selectedDynamicState?.prioritySource == "agent" &&
            !preemptedByPresentation
        val safetyCompetitor = when {
            drivePreemptedBySafety -> driveSafetyCompetitor
            preemptedByPresentation -> legacyRootSafetyCompetitor
            else -> null
        }
        val drivePreemptedByLocal = normalDrivePreemptedByLocal(
            visibleLines = visibleLines,
            rootCandidateState = rootCandidateState,
            driveSelected = driveSelected,
            competingLocalState = competingLocalState,
            presentationMode = presentationMode
        )
        val selectionReason = rootPrioritySelectionReason(
            payload = payload,
            nowMs = nowMs,
            visibleLines = visibleLines,
            rootCandidateState = rootCandidateState,
            rootWonArbitration = rootWonArbitration,
            rootSelected = rootSelected,
            driveSelected = driveSelected,
            drivePreemptedByLocal = drivePreemptedByLocal,
            competingLocalState = competingLocalState,
            presentationMode = presentationMode
        )

        json.put("agent_face_priority_selection_candidate", rootCandidate)
        json.put("agent_face_priority_selection_selected", rootSelected || driveSelected)
        json.put("agent_face_priority_selection_reason", selectionReason)
        json.put(
            "agent_face_priority_selection_outcome",
            rootPrioritySelectionOutcome(
                payload = payload,
                nowMs = nowMs,
                visibleLines = visibleLines,
                rootCandidateState = rootCandidateState,
                rootWonArbitration = rootWonArbitration,
                rootSelected = rootSelected,
                driveSelected = driveSelected,
                drivePreemptedByLocal = drivePreemptedByLocal,
                competingLocalState = competingLocalState,
                presentationMode = presentationMode
            )
        )
        json.put("agent_face_priority_selection_visible_line_count", visibleLines.size)
        json.put("agent_face_priority_selection_min_visible_lines", AgentFaceVisibleLines.MIN_LINES)
        json.put("agent_face_priority_min_takeover_priority", DynamicFacePriority.MIN_AGENT_TAKEOVER_PRIORITY)
        (rootCandidateState?.mode ?: "agent_drive".takeIf {
            driveSelected || drivePreemptedByLocal || drivePreemptedBySafety
        })
            ?.let { json.put("agent_face_priority_selection_mode", it) }

        val auditLocalState = competingLocalState.takeUnless { preemptedByPresentation }
        if (auditLocalState != null) {
            json.put("agent_face_priority_selection_competing_mode", auditLocalState.mode)
            json.put("agent_face_priority_selection_competing_priority", auditLocalState.priority)
            json.put("agent_face_priority_selection_competing_priority_source", auditLocalState.prioritySource)
            json.put(
                "agent_face_priority_selection_competing_protected",
                DynamicFaceRules.isProtectedLocalDynamicState(auditLocalState)
            )
        } else if (safetyCompetitor != null) {
            json.put("agent_face_priority_selection_competing_mode", safetyCompetitor.mode)
            json.put("agent_face_priority_selection_competing_priority", safetyCompetitor.priority)
            json.put("agent_face_priority_selection_competing_priority_source", safetyCompetitor.prioritySource)
            json.put("agent_face_priority_selection_competing_protected", safetyCompetitor.isProtected)
        }
        rootPrioritySelectionMargin(effectivePriority, rootCandidateState, auditLocalState, safetyCompetitor)
            ?.let { json.put("agent_face_priority_selection_margin", it) }
    }

    private fun AgentFaceDynamicContext.selectionOutcome(
        payload: AgentFacePayload,
        nowMs: Long,
        eligibility: DynamicContextEligibility,
        candidateDynamicState: DynamicFaceState?,
        selectedDynamicState: DynamicFaceState?,
        presentationMode: String?
    ): String {
        return when {
            payload.isExpired(nowMs) -> "inactive"
            !takeover -> "inactive"
            startsAtMs?.let { nowMs < it } == true -> "inactive"
            expiresAtMs?.let { nowMs > it } == true -> "inactive"
            !eligibility.eligible -> "ineligible"
            effectivePriority(payload.updatedAtMs, nowMs) <
                DynamicFacePriority.MIN_AGENT_TAKEOVER_PRIORITY -> "not_candidate"
            safetyPresentationCompetitorOrNull(presentationMode, candidateDynamicState) != null -> "preempted"
            selectedDynamicState?.prioritySource == "agent" -> "selected"
            candidateDynamicState != null &&
                candidateDynamicState.prioritySource != "agent" ->
                    "lost_to_${candidateDynamicState.prioritySource.toAuditToken()}"
            candidateDynamicState == null -> "not_candidate"
            else -> "not_selected"
        }
    }

    private fun rootPrioritySelectionOutcome(
        payload: AgentFacePayload,
        nowMs: Long,
        visibleLines: List<String>,
        rootCandidateState: DynamicFaceState?,
        rootWonArbitration: Boolean,
        rootSelected: Boolean,
        driveSelected: Boolean,
        drivePreemptedByLocal: Boolean,
        competingLocalState: DynamicFaceState?,
        presentationMode: String?
    ): String {
        return when {
            payload.isExpired(nowMs) -> "inactive"
            driveSelected -> "selected_drive"
            rootSelected -> "selected_takeover"
            rootWonArbitration &&
                safetyPresentationCompetitorForModeOrNull(presentationMode) != null -> "preempted"
            rootCandidateState != null && competingLocalState != null -> "lost_to_${competingLocalState.prioritySource.toAuditToken()}"
            drivePreemptedByLocal -> "preempted_by_local"
            visibleLines.isEmpty() -> "ineligible"
            rootCandidateState == null -> "not_candidate"
            else -> "not_selected"
        }
    }

    private fun rootPrioritySelectionReason(
        payload: AgentFacePayload,
        nowMs: Long,
        visibleLines: List<String>,
        rootCandidateState: DynamicFaceState?,
        rootWonArbitration: Boolean,
        rootSelected: Boolean,
        driveSelected: Boolean,
        drivePreemptedByLocal: Boolean,
        competingLocalState: DynamicFaceState?,
        presentationMode: String?
    ): String {
        val safetyToken = safetyPresentationCompetitorForModeOrNull(presentationMode)
            ?.mode
            ?.toAuditToken()
        return when {
            payload.isExpired(nowMs) -> "payload_expired"
            driveSelected -> "selected_drive"
            rootSelected -> "selected_takeover"
            rootWonArbitration && safetyToken != null -> "preempted_by_$safetyToken"
            rootCandidateState != null && competingLocalState != null ->
                "lost_to_${competingLocalState.prioritySource.toAuditToken()}_${competingLocalState.mode.toAuditToken()}"
            drivePreemptedByLocal && competingLocalState != null ->
                "preempted_by_local_${competingLocalState.mode.toAuditToken()}"
            visibleLines.isEmpty() -> "ineligible_insufficient_visible_lines"
            rootCandidateState == null -> "not_dynamic_candidate"
            else -> "not_selected"
        }
    }

    private fun normalDrivePreemptedByLocal(
        visibleLines: List<String>,
        rootCandidateState: DynamicFaceState?,
        driveSelected: Boolean,
        competingLocalState: DynamicFaceState?,
        presentationMode: String?
    ): Boolean {
        return rootCandidateState == null &&
            !driveSelected &&
            visibleLines.isNotEmpty() &&
            competingLocalState != null &&
            presentationMode == competingLocalState.mode
    }

    private fun DynamicFaceState?.takeIfAgent(): DynamicFaceState? =
        this?.takeIf { it.prioritySource == "agent" }

    private fun DynamicFaceState?.takeIfLocal(): DynamicFaceState? =
        this?.takeIf { it.prioritySource != "agent" }

    private fun rootPrioritySelectionMargin(
        effectivePriority: Int,
        rootCandidateState: DynamicFaceState?,
        competingLocalState: DynamicFaceState?,
        safetyCompetitor: SafetyPresentationCompetitor?
    ): Int? {
        safetyCompetitor?.let { return it.priority - effectivePriority }
        competingLocalState?.let { return it.priority - effectivePriority }
        rootCandidateState?.let { return it.priority - effectivePriority }
        return null
    }

    private fun priorityMarginVsCandidate(
        eligibility: DynamicContextEligibility,
        effectivePriority: Int,
        candidateDynamicState: DynamicFaceState?,
        competingDynamicState: DynamicFaceState?,
        safetyCompetitor: SafetyPresentationCompetitor?
    ): Int? {
        if (!eligibility.eligible) return null
        safetyCompetitor?.let { return it.priority - effectivePriority }
        competingDynamicState?.let { return it.priority - effectivePriority }
        val candidatePriority = candidateDynamicState?.priority ?: return null
        return candidatePriority - effectivePriority
    }

    private fun safetyPresentationCompetitorOrNull(
        presentationMode: String?,
        candidateState: DynamicFaceState?
    ): SafetyPresentationCompetitor? {
        val mode = presentationMode?.takeIf { it.isNotBlank() } ?: return null
        if (candidateState?.prioritySource != "agent") return null
        if (mode == candidateState.mode) return null
        return safetyPresentationCompetitorForModeOrNull(mode)
    }

    private fun safetyPresentationCompetitorForModeOrNull(
        presentationMode: String?
    ): SafetyPresentationCompetitor? {
        val mode = presentationMode?.takeIf { it.isNotBlank() } ?: return null
        val priority = when (mode) {
            "mic_rearm_required",
            "mic_permission_missing",
            "mic_inactive",
            "mic_restarting",
            "recorder_disabled",
            "recorder_stopped",
            "watchface_reinstall_required" -> 100
            else -> return null
        }
        return SafetyPresentationCompetitor(mode = mode, priority = priority)
    }

    private fun AgentFaceDynamicContext.selectionReason(
        payload: AgentFacePayload,
        nowMs: Long,
        eligibility: DynamicContextEligibility,
        candidateDynamicState: DynamicFaceState?,
        selectedDynamicState: DynamicFaceState?,
        presentationMode: String?
    ): String {
        val safetyToken = safetyPresentationCompetitorOrNull(presentationMode, candidateDynamicState)
            ?.mode
            ?.toAuditToken()
        return when {
            payload.isExpired(nowMs) -> "payload_expired"
            !takeover -> "takeover_false"
            startsAtMs?.let { nowMs < it } == true -> "starts_in_future"
            expiresAtMs?.let { nowMs > it } == true -> "context_expired"
            !eligibility.eligible -> "ineligible_${eligibility.reason}"
            effectivePriority(payload.updatedAtMs, nowMs) <
                DynamicFacePriority.MIN_AGENT_TAKEOVER_PRIORITY -> "priority_below_takeover_threshold"
            safetyToken != null -> "preempted_by_$safetyToken"
            selectedDynamicState?.prioritySource == "agent" -> "selected"
            candidateDynamicState != null &&
                candidateDynamicState.prioritySource != "agent" ->
                    "lost_to_${candidateDynamicState.prioritySource.toAuditToken()}_${candidateDynamicState.mode.toAuditToken()}"
            candidateDynamicState == null -> "not_candidate"
            else -> "not_selected"
        }
    }

    private fun AgentFaceDynamicContext.auditEligibility(
        payload: AgentFacePayload,
        nowMs: Long
    ): DynamicContextEligibility {
        val inactiveReason = inactiveEligibilityReason(payload, nowMs)
        val active = inactiveReason == null
        val explicitWatchFaceLines = watchFaceLines
            .map(AgentDynamicContextContract::normalizeVisibleLine)
            .filter { it.isNotEmpty() }
        val faceHeadline = headline
            ?.takeIf { it.isNotBlank() }
            ?: payload.headline.takeIf { it.isNotBlank() }
            ?: explicitWatchFaceLines.firstOrNull()
        if (faceHeadline == null) {
            return DynamicContextEligibility(
                active = active,
                eligible = false,
                reason = if (active) "missing_headline_or_watchface_line" else inactiveReason ?: "inactive",
                visibleLineCount = 0
            )
        }

        val normalizedMode = AgentDynamicContextContract.normalizeMode(mode)
        val modeLargeText = AgentDynamicContextContract.defaultLargeText(normalizedMode, faceHeadline)
        val faceLargeText = (largeText?.takeIf { it.isNotBlank() } ?: modeLargeText)
            .take(AgentDynamicContextContract.MAX_LARGE_TEXT_CHARS)
        val messageText = (message?.takeIf { it.isNotBlank() } ?: payload.message)
            .take(AgentDynamicContextContract.MAX_MESSAGE_CHARS)
        val evidenceLines = AgentDynamicContextContract.evidenceLines(
            explicit = explicitWatchFaceLines + evidence,
            payload = payload,
            exclude = listOf(faceHeadline, messageText)
        )
        val visibleLineCount = AgentDynamicContextContract.visibleLineCount(
            largeText = faceLargeText,
            headline = faceHeadline,
            message = messageText,
            evidence = evidenceLines
        )
        val enoughLines = visibleLineCount >= AgentDynamicContextContract.MIN_VISIBLE_LINES
        return DynamicContextEligibility(
            active = active,
            eligible = active && enoughLines,
            reason = when {
                inactiveReason != null -> inactiveReason
                enoughLines -> "eligible"
                else -> "insufficient_visible_lines"
            },
            visibleLineCount = visibleLineCount
        )
    }

    private fun AgentFaceDynamicContext.inactiveEligibilityReason(
        payload: AgentFacePayload,
        nowMs: Long
    ): String? {
        return when {
            payload.isExpired(nowMs) -> "payload_expired"
            !takeover -> "takeover_false"
            startsAtMs?.let { nowMs < it } == true -> "starts_in_future"
            expiresAtMs?.let { nowMs > it } == true -> "context_expired"
            else -> null
        }
    }

    private fun String.toAuditToken(): String =
        trim()
            .lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .ifEmpty { "unknown" }

    private data class DynamicContextEligibility(
        val active: Boolean,
        val eligible: Boolean,
        val reason: String,
        val visibleLineCount: Int
    )

    private data class SafetyPresentationCompetitor(
        val mode: String,
        val priority: Int,
        val prioritySource: String = "safety",
        val isProtected: Boolean = true
    )

    private fun JSONObject.signatureValue(key: String): String {
        if (!has(key)) return ""
        val value = opt(key) ?: return ""
        return when (value) {
            JSONObject.NULL -> ""
            is JSONArray -> value.toString()
            else -> value.toString()
        }
    }

    private fun JSONObject.optNonBlankString(key: String): String? =
        optString(key, "").takeIf { has(key) }?.trim()?.takeIf { it.isNotEmpty() }

    private fun JSONObject.copyStringTo(target: JSONObject, sourceKey: String, targetKey: String) {
        optNonBlankString(sourceKey)?.let { target.put(targetKey, it) }
    }

    private fun JSONObject.copyIntTo(target: JSONObject, sourceKey: String, targetKey: String) {
        if (has(sourceKey)) target.put(targetKey, optInt(sourceKey))
    }

    private fun JSONObject.copyLongTo(target: JSONObject, sourceKey: String, targetKey: String) {
        if (has(sourceKey)) target.put(targetKey, optLong(sourceKey))
    }

    private fun JSONObject.copyDoubleTo(target: JSONObject, sourceKey: String, targetKey: String) {
        if (has(sourceKey)) target.put(targetKey, optDouble(sourceKey))
    }

    private fun JSONObject.copyBooleanTo(target: JSONObject, sourceKey: String, targetKey: String) {
        if (has(sourceKey)) target.put(targetKey, optBoolean(sourceKey))
    }

    private fun signatureFrom(json: JSONObject): String =
        SIGNATURE_FIELDS.joinToString("|") { key ->
            "$key=${json.signatureValue(key)}"
        }

    private const val DECISION_SIGNATURE_VERSION = 1
    private const val PRIORITY_FEEDBACK_SCHEMA_VERSION = 1

    private val SIGNATURE_FIELDS = listOf(
        "agent_face_drive_backed",
        "agent_face_expired",
        "agent_face_control_plane_verified",
        "agent_face_decision_authority",
        "agent_face_watch_role",
        "agent_face_control_plane",
        "agent_face_executor_boundary",
        "agent_face_payload_schema_version",
        "agent_face_decision_id",
        "agent_face_decision_epoch_ms",
        "agent_face_payload_fingerprint_declared",
        "agent_face_payload_fingerprint_verified",
        "agent_face_payload_fingerprint",
        "agent_face_mode",
        "agent_face_priority",
        "agent_face_priority_base",
        "agent_face_effective_priority",
        "agent_face_priority_timestamp_fault",
        "agent_face_priority_fresh_for_ms",
        "agent_face_priority_requested_fresh_for_ms",
        "agent_face_priority_requested_decay_per_hour",
        "agent_face_priority_decay_per_hour",
        "agent_face_priority_reason",
        "agent_face_feedback_key",
        "agent_face_cycling_zone_2_low_bpm",
        "agent_face_cycling_zone_2_high_bpm",
        "agent_face_standing_directive_count",
        "agent_face_standing_directive_names",
        "agent_face_standing_directive_max_priority",
        "agent_face_standing_directive_required_signals",
        "agent_face_standing_directive_feedback_keys",
        "agent_face_priority_selection_candidate",
        "agent_face_priority_selection_selected",
        "agent_face_priority_selection_reason",
        "agent_face_priority_selection_outcome",
        "agent_face_priority_selection_mode",
        "agent_face_priority_selection_visible_line_count",
        "agent_face_priority_selection_min_visible_lines",
        "agent_face_priority_min_takeover_priority",
        "agent_face_priority_selection_margin",
        "agent_face_priority_selection_competing_mode",
        "agent_face_priority_selection_competing_priority",
        "agent_face_priority_selection_competing_priority_source",
        "agent_face_priority_selection_competing_protected",
        "agent_face_headline",
        "agent_face_message",
        "agent_face_computed_payload_fingerprint",
        "agent_face_background_image",
        "agent_face_background_image_valid_drive_name",
        "agent_face_background_drive_file_name",
        "agent_face_background_source",
        "agent_face_visible_watchface_lines",
        "agent_face_visible_watchface_line_count",
        "agent_face_items",
        "agent_face_dynamic_context_mode",
        "agent_face_dynamic_context_priority",
        "agent_face_dynamic_context_effective_priority",
        "agent_face_dynamic_context_min_takeover_priority",
        "agent_face_dynamic_context_active",
        "agent_face_dynamic_context_eligible",
        "agent_face_dynamic_context_eligibility_reason",
        "agent_face_dynamic_context_visible_line_count",
        "agent_face_dynamic_context_min_visible_lines",
        "agent_face_dynamic_context_candidate",
        "agent_face_dynamic_context_selected",
        "agent_face_dynamic_context_selection_reason",
        "agent_face_dynamic_context_selection_outcome",
        "agent_face_dynamic_context_priority_margin",
        "agent_face_dynamic_context_competing_mode",
        "agent_face_dynamic_context_competing_priority",
        "agent_face_dynamic_context_competing_priority_source",
        "agent_face_dynamic_context_competing_protected",
        "agent_face_dynamic_context_priority_timestamp_fault",
        "agent_face_dynamic_context_priority_fresh_for_ms",
        "agent_face_dynamic_context_priority_requested_fresh_for_ms",
        "agent_face_dynamic_context_priority_requested_decay_per_hour",
        "agent_face_dynamic_context_priority_decay_per_hour",
        "agent_face_dynamic_context_priority_reason",
        "agent_face_dynamic_context_feedback_key",
        "agent_face_dynamic_context_takeover",
        "agent_face_dynamic_context_minimal",
        "agent_face_dynamic_context_large_text",
        "agent_face_dynamic_context_headline",
        "agent_face_dynamic_context_message",
        "agent_face_dynamic_context_metric_scale",
        "agent_face_dynamic_context_accent_color",
        "agent_face_dynamic_context_background_color",
        "agent_face_dynamic_context_evidence",
        "agent_face_dynamic_context_watchface_lines",
        "agent_face_dynamic_context_watchface_line_count"
    )

    private val OPTIONAL_FIELDS = listOf(
        "agent_face_message",
        "agent_face_control_plane_verified",
        "agent_face_decision_authority",
        "agent_face_watch_role",
        "agent_face_control_plane",
        "agent_face_executor_boundary",
        "agent_face_payload_schema_version",
        "agent_face_decision_id",
        "agent_face_decision_epoch_ms",
        "agent_face_payload_fingerprint_declared",
        "agent_face_payload_fingerprint_verified",
        "agent_face_payload_fingerprint",
        "agent_face_computed_payload_fingerprint",
        "agent_face_drive_synced_at_ms",
        "agent_face_drive_marker_payload_sha256",
        "agent_face_drive_marker_payload_bytes",
        "agent_face_priority_base",
        "agent_face_effective_priority",
        "agent_face_priority_age_ms",
        "agent_face_priority_future_skew_ms",
        "agent_face_priority_timestamp_fault",
        "agent_face_priority_fresh_for_ms",
        "agent_face_priority_requested_fresh_for_ms",
        "agent_face_priority_decay_per_hour",
        "agent_face_priority_requested_decay_per_hour",
        "agent_face_priority_reason",
        "agent_face_feedback_key",
        "agent_face_cycling_zone_2_low_bpm",
        "agent_face_cycling_zone_2_high_bpm",
        "agent_face_standing_directive_count",
        "agent_face_standing_directive_names",
        "agent_face_standing_directive_max_priority",
        "agent_face_standing_directive_required_signals",
        "agent_face_standing_directive_feedback_keys",
        "agent_face_standing_directives",
        "agent_face_priority_selection_candidate",
        "agent_face_priority_selection_selected",
        "agent_face_priority_selection_reason",
        "agent_face_priority_selection_outcome",
        "agent_face_priority_selection_mode",
        "agent_face_priority_selection_visible_line_count",
        "agent_face_priority_selection_min_visible_lines",
        "agent_face_priority_min_takeover_priority",
        "agent_face_priority_selection_margin",
        "agent_face_priority_selection_competing_mode",
        "agent_face_priority_selection_competing_priority",
        "agent_face_priority_selection_competing_priority_source",
        "agent_face_priority_selection_competing_protected",
        "agent_face_priority_feedback_schema_version",
        "agent_face_priority_feedback_events",
        "agent_face_updated_at_ms",
        "agent_face_updated_at_source",
        "agent_face_age_ms",
        "agent_face_expires_at_ms",
        "agent_face_watchface_lines",
        "agent_face_background_image",
        "agent_face_background_image_valid_drive_name",
        "agent_face_background_drive_file_name",
        "agent_face_background_source",
        "agent_face_visible_watchface_lines",
        "agent_face_visible_watchface_line_count",
        "agent_face_items",
        "agent_face_dynamic_context_mode",
        "agent_face_dynamic_context_priority",
        "agent_face_dynamic_context_effective_priority",
        "agent_face_dynamic_context_min_takeover_priority",
        "agent_face_dynamic_context_active",
        "agent_face_dynamic_context_eligible",
        "agent_face_dynamic_context_eligibility_reason",
        "agent_face_dynamic_context_visible_line_count",
        "agent_face_dynamic_context_min_visible_lines",
        "agent_face_dynamic_context_candidate",
        "agent_face_dynamic_context_selected",
        "agent_face_dynamic_context_selection_reason",
        "agent_face_dynamic_context_selection_outcome",
        "agent_face_dynamic_context_priority_margin",
        "agent_face_dynamic_context_competing_mode",
        "agent_face_dynamic_context_competing_priority",
        "agent_face_dynamic_context_competing_priority_source",
        "agent_face_dynamic_context_competing_protected",
        "agent_face_dynamic_context_priority_age_ms",
        "agent_face_dynamic_context_priority_future_skew_ms",
        "agent_face_dynamic_context_priority_timestamp_fault",
        "agent_face_dynamic_context_priority_fresh_for_ms",
        "agent_face_dynamic_context_priority_requested_fresh_for_ms",
        "agent_face_dynamic_context_priority_decay_per_hour",
        "agent_face_dynamic_context_priority_requested_decay_per_hour",
        "agent_face_dynamic_context_priority_reason",
        "agent_face_dynamic_context_feedback_key",
        "agent_face_dynamic_context_takeover",
        "agent_face_dynamic_context_minimal",
        "agent_face_dynamic_context_large_text",
        "agent_face_dynamic_context_headline",
        "agent_face_dynamic_context_message",
        "agent_face_dynamic_context_metric_scale",
        "agent_face_dynamic_context_accent_color",
        "agent_face_dynamic_context_background_color",
        "agent_face_dynamic_context_starts_at_ms",
        "agent_face_dynamic_context_expires_at_ms",
        "agent_face_dynamic_context_evidence",
        "agent_face_dynamic_context_watchface_lines",
        "agent_face_dynamic_context_watchface_line_count"
    )
}
