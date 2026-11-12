package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentFaceAuditFieldsTest {
    @Test
    fun writerClearsStaleOptionalFieldsForLatestJson() {
        val json = JSONObject().apply {
            put("agent_face_message", "stale")
            put("agent_face_priority_base", 90)
            put("agent_face_effective_priority", 78)
            put("agent_face_priority_age_ms", 10L)
            put("agent_face_priority_future_skew_ms", 1_000L)
            put("agent_face_priority_timestamp_fault", true)
            put("agent_face_priority_fresh_for_ms", 20L)
            put("agent_face_priority_requested_fresh_for_ms", 40L)
            put("agent_face_priority_decay_per_hour", 8.0)
            put("agent_face_priority_reason", "stale root reason")
            put("agent_face_feedback_key", "stale-root-key")
            put("agent_face_priority_selection_candidate", true)
            put("agent_face_priority_selection_selected", true)
            put("agent_face_priority_selection_reason", "stale")
            put("agent_face_priority_selection_outcome", "stale")
            put("agent_face_priority_selection_mode", "stale")
            put("agent_face_priority_selection_visible_line_count", 4)
            put("agent_face_priority_selection_min_visible_lines", 3)
            put("agent_face_priority_min_takeover_priority", 25)
            put("agent_face_priority_selection_margin", -10)
            put("agent_face_priority_selection_competing_mode", "heart_rate_attention")
            put("agent_face_priority_selection_competing_priority", 64)
            put("agent_face_priority_selection_competing_priority_source", "local")
            put("agent_face_priority_selection_competing_protected", true)
            put("agent_face_priority_feedback_schema_version", 99)
            put(
                "agent_face_priority_feedback_events",
                JSONArray(listOf(JSONObject(mapOf("target" to "stale", "feedback_key" to "stale"))))
            )
            put("agent_face_updated_at_ms", 1L)
            put("agent_face_updated_at_source", "stale")
            put("agent_face_age_ms", 2L)
            put("agent_face_expires_at_ms", 3L)
            put("agent_face_watchface_lines", JSONArray(listOf("stale")))
            put("agent_face_background_image", "stale.png")
            put("agent_face_background_image_valid_drive_name", true)
            put("agent_face_background_drive_file_name", "stale.png")
            put("agent_face_background_source", "Drive")
            put("agent_face_visible_watchface_lines", JSONArray(listOf("stale visible")))
            put("agent_face_visible_watchface_line_count", 1)
            put("agent_face_items", JSONArray(listOf("stale item")))
            put("agent_face_dynamic_context_mode", "weather")
            put("agent_face_dynamic_context_priority", 62)
            put("agent_face_dynamic_context_effective_priority", 62)
            put("agent_face_dynamic_context_min_takeover_priority", 25)
            put("agent_face_dynamic_context_active", true)
            put("agent_face_dynamic_context_eligible", true)
            put("agent_face_dynamic_context_eligibility_reason", "eligible")
            put("agent_face_dynamic_context_visible_line_count", 4)
            put("agent_face_dynamic_context_min_visible_lines", 3)
            put("agent_face_dynamic_context_candidate", true)
            put("agent_face_dynamic_context_selected", true)
            put("agent_face_dynamic_context_selection_reason", "selected")
            put("agent_face_dynamic_context_selection_outcome", "selected")
            put("agent_face_dynamic_context_priority_margin", 0)
            put("agent_face_dynamic_context_competing_mode", "heart_rate_high")
            put("agent_face_dynamic_context_competing_priority", 90)
            put("agent_face_dynamic_context_competing_priority_source", "local")
            put("agent_face_dynamic_context_competing_protected", true)
            put("agent_face_dynamic_context_priority_age_ms", 10L)
            put("agent_face_dynamic_context_priority_future_skew_ms", 1_000L)
            put("agent_face_dynamic_context_priority_timestamp_fault", true)
            put("agent_face_dynamic_context_priority_fresh_for_ms", 20L)
            put("agent_face_dynamic_context_priority_requested_fresh_for_ms", 40L)
            put("agent_face_dynamic_context_priority_decay_per_hour", 8.0)
            put("agent_face_dynamic_context_priority_reason", "stale reason")
            put("agent_face_dynamic_context_feedback_key", "stale-key")
            put("agent_face_dynamic_context_takeover", true)
            put("agent_face_dynamic_context_minimal", true)
            put("agent_face_dynamic_context_large_text", "RAIN")
            put("agent_face_dynamic_context_headline", "Rain")
            put("agent_face_dynamic_context_message", "Take umbrella")
            put("agent_face_dynamic_context_metric_scale", 1.1)
            put("agent_face_dynamic_context_accent_color", "#7EC8FF")
            put("agent_face_dynamic_context_background_color", "#03111C")
            put("agent_face_dynamic_context_starts_at_ms", 4L)
            put("agent_face_dynamic_context_expires_at_ms", 5L)
            put("agent_face_dynamic_context_evidence", JSONArray(listOf("stale evidence")))
            put("agent_face_dynamic_context_watchface_lines", JSONArray(listOf("stale dynamic line")))
            put("agent_face_dynamic_context_watchface_line_count", 1)
            put("agent_face_control_plane_verified", true)
            put("agent_face_decision_authority", "stale")
            put("agent_face_watch_role", "stale")
            put("agent_face_control_plane", "stale")
            put("agent_face_executor_boundary", "stale")
            put("agent_face_payload_schema_version", 99)
            put("agent_face_decision_id", "stale")
            put("agent_face_decision_epoch_ms", 6L)
            put("agent_face_payload_fingerprint_declared", true)
            put("agent_face_payload_fingerprint_verified", true)
            put("agent_face_payload_fingerprint", "stale")
            put("agent_face_computed_payload_fingerprint", "stale")
            put("agent_face_drive_synced_at_ms", 7L)
            put("agent_face_drive_marker_payload_sha256", "stale")
            put("agent_face_drive_marker_payload_bytes", 8L)
            put("agent_face_standing_directive_count", 99)
            put("agent_face_standing_directive_names", JSONArray(listOf("stale")))
            put("agent_face_standing_directive_required_signals", JSONArray(listOf("stale")))
            put("agent_face_standing_directive_feedback_keys", JSONArray(listOf("stale")))
            put("agent_face_standing_directives", JSONArray(listOf(JSONObject().put("name", "stale"))))
            put("agent_face_decision_signature_version", 99)
            put("agent_face_decision_signature", "stale-signature")
        }

        val payload = AgentFacePayload(
            headline = "",
            message = "",
            mode = "idle",
            priority = "normal",
            driveBacked = false
        )
        val expectedSignature = AgentFaceAuditFields.decisionSignature(
            payload = payload,
            nowMs = 100_000L
        )
        AgentFaceAuditFields.putInto(
            json = json,
            payload = payload,
            nowMs = 100_000L
        )

        assertFalse(json.getBoolean("agent_face_drive_backed"))
        assertFalse(json.getBoolean("agent_face_expired"))
        assertEquals("idle", json.getString("agent_face_mode"))
        assertEquals("normal", json.getString("agent_face_priority"))
        assertEquals("", json.getString("agent_face_headline"))
        assertEquals(1, json.getInt("agent_face_decision_signature_version"))
        assertEquals(expectedSignature, json.getString("agent_face_decision_signature"))
        assertFalse(json.getString("agent_face_decision_signature").contains("stale-signature"))
        assertFalse(json.has("agent_face_message"))
        assertFalse(json.has("agent_face_priority_base"))
        assertFalse(json.has("agent_face_effective_priority"))
        assertFalse(json.has("agent_face_priority_age_ms"))
        assertFalse(json.has("agent_face_priority_future_skew_ms"))
        assertFalse(json.has("agent_face_priority_timestamp_fault"))
        assertFalse(json.has("agent_face_priority_fresh_for_ms"))
        assertFalse(json.has("agent_face_priority_requested_fresh_for_ms"))
        assertFalse(json.has("agent_face_priority_decay_per_hour"))
        assertFalse(json.has("agent_face_priority_reason"))
        assertFalse(json.has("agent_face_feedback_key"))
        assertFalse(json.has("agent_face_priority_selection_candidate"))
        assertFalse(json.has("agent_face_priority_selection_selected"))
        assertFalse(json.has("agent_face_priority_selection_reason"))
        assertFalse(json.has("agent_face_priority_selection_outcome"))
        assertFalse(json.has("agent_face_priority_selection_mode"))
        assertFalse(json.has("agent_face_priority_selection_visible_line_count"))
        assertFalse(json.has("agent_face_priority_selection_min_visible_lines"))
        assertFalse(json.has("agent_face_priority_min_takeover_priority"))
        assertFalse(json.has("agent_face_priority_selection_margin"))
        assertFalse(json.has("agent_face_priority_selection_competing_mode"))
        assertFalse(json.has("agent_face_priority_selection_competing_priority"))
        assertFalse(json.has("agent_face_priority_selection_competing_priority_source"))
        assertFalse(json.has("agent_face_priority_selection_competing_protected"))
        assertFalse(json.has("agent_face_priority_feedback_schema_version"))
        assertFalse(json.has("agent_face_priority_feedback_events"))
        assertFalse(json.has("agent_face_updated_at_ms"))
        assertFalse(json.has("agent_face_updated_at_source"))
        assertFalse(json.has("agent_face_age_ms"))
        assertFalse(json.has("agent_face_expires_at_ms"))
        assertFalse(json.has("agent_face_watchface_lines"))
        assertFalse(json.has("agent_face_background_image"))
        assertFalse(json.has("agent_face_background_image_valid_drive_name"))
        assertFalse(json.has("agent_face_background_drive_file_name"))
        assertFalse(json.has("agent_face_background_source"))
        assertFalse(json.has("agent_face_visible_watchface_lines"))
        assertFalse(json.has("agent_face_visible_watchface_line_count"))
        assertFalse(json.has("agent_face_items"))
        assertFalse(json.has("agent_face_dynamic_context_mode"))
        assertFalse(json.has("agent_face_dynamic_context_effective_priority"))
        assertFalse(json.has("agent_face_dynamic_context_min_takeover_priority"))
        assertFalse(json.has("agent_face_dynamic_context_active"))
        assertFalse(json.has("agent_face_dynamic_context_eligible"))
        assertFalse(json.has("agent_face_dynamic_context_eligibility_reason"))
        assertFalse(json.has("agent_face_dynamic_context_visible_line_count"))
        assertFalse(json.has("agent_face_dynamic_context_min_visible_lines"))
        assertFalse(json.has("agent_face_dynamic_context_candidate"))
        assertFalse(json.has("agent_face_dynamic_context_selected"))
        assertFalse(json.has("agent_face_dynamic_context_selection_reason"))
        assertFalse(json.has("agent_face_dynamic_context_selection_outcome"))
        assertFalse(json.has("agent_face_dynamic_context_priority_margin"))
        assertFalse(json.has("agent_face_dynamic_context_competing_mode"))
        assertFalse(json.has("agent_face_dynamic_context_competing_priority"))
        assertFalse(json.has("agent_face_dynamic_context_competing_priority_source"))
        assertFalse(json.has("agent_face_dynamic_context_competing_protected"))
        assertFalse(json.has("agent_face_dynamic_context_priority_age_ms"))
        assertFalse(json.has("agent_face_dynamic_context_priority_future_skew_ms"))
        assertFalse(json.has("agent_face_dynamic_context_priority_timestamp_fault"))
        assertFalse(json.has("agent_face_dynamic_context_priority_fresh_for_ms"))
        assertFalse(json.has("agent_face_dynamic_context_priority_requested_fresh_for_ms"))
        assertFalse(json.has("agent_face_dynamic_context_priority_decay_per_hour"))
        assertFalse(json.has("agent_face_dynamic_context_priority_reason"))
        assertFalse(json.has("agent_face_dynamic_context_feedback_key"))
        assertFalse(json.has("agent_face_dynamic_context_evidence"))
        assertFalse(json.has("agent_face_dynamic_context_watchface_lines"))
        assertFalse(json.has("agent_face_dynamic_context_watchface_line_count"))
        assertFalse(json.has("agent_face_control_plane_verified"))
        assertFalse(json.has("agent_face_decision_authority"))
        assertFalse(json.has("agent_face_watch_role"))
        assertFalse(json.has("agent_face_control_plane"))
        assertFalse(json.has("agent_face_executor_boundary"))
        assertFalse(json.has("agent_face_payload_schema_version"))
        assertFalse(json.has("agent_face_decision_id"))
        assertFalse(json.has("agent_face_decision_epoch_ms"))
        assertFalse(json.has("agent_face_payload_fingerprint_declared"))
        assertFalse(json.has("agent_face_payload_fingerprint_verified"))
        assertFalse(json.has("agent_face_payload_fingerprint"))
        assertFalse(json.has("agent_face_computed_payload_fingerprint"))
        assertFalse(json.has("agent_face_drive_synced_at_ms"))
        assertFalse(json.has("agent_face_drive_marker_payload_sha256"))
        assertFalse(json.has("agent_face_drive_marker_payload_bytes"))
        assertFalse(json.has("agent_face_standing_directive_count"))
        assertFalse(json.has("agent_face_standing_directive_names"))
        assertFalse(json.has("agent_face_standing_directive_required_signals"))
        assertFalse(json.has("agent_face_standing_directive_feedback_keys"))
        assertFalse(json.has("agent_face_standing_directives"))
    }

    @Test
    fun writerExportsAgentControlPlaneIntegrityForDrivePayloads() {
        val base = JSONObject()
            .put("decision_authority", "Agent")
            .put("watch_role", "executor_only")
            .put("control_plane", "Drive")
            .put("executor_boundary", "execute_agent_with_jit_overlay_and_safety_feedback")
            .put("payload_schema_version", 1)
            .put("decision_id", "agent-90000-focus")
            .put("decision_epoch_ms", 90_000L)
            .put("updated_at_ms", 90_000L)
            .put("expires_at_ms", 120_000L)
            .put("headline", "Focus")
            .put("background_image", "pineapple.png")
            .put("watchface_lines", JSONArray(listOf("Focus", "Next action", "Start now")))
        val fingerprint = AgentFacePayload.payloadFingerprintForJson(base.toString())
        val payload = AgentFacePayload.fromJson(
            base.put("payload_fingerprint", fingerprint).toString()
        ).copy(
            driveSyncedAtMs = 91_000L,
            drivePayloadSha256 = "sha256",
            drivePayloadBytes = 321L
        )
        val json = JSONObject()

        AgentFaceAuditFields.putInto(json, payload, nowMs = 100_000L)

        assertTrue(json.getBoolean("agent_face_control_plane_verified"))
        assertEquals("Agent", json.getString("agent_face_decision_authority"))
        assertEquals("executor_only", json.getString("agent_face_watch_role"))
        assertEquals("Drive", json.getString("agent_face_control_plane"))
        assertEquals(1, json.getInt("agent_face_payload_schema_version"))
        assertEquals("agent-90000-focus", json.getString("agent_face_decision_id"))
        assertEquals(90_000L, json.getLong("agent_face_decision_epoch_ms"))
        assertTrue(json.getBoolean("agent_face_payload_fingerprint_declared"))
        assertTrue(json.getBoolean("agent_face_payload_fingerprint_verified"))
        assertEquals(fingerprint, json.getString("agent_face_payload_fingerprint"))
        assertEquals(fingerprint, json.getString("agent_face_computed_payload_fingerprint"))
        assertEquals(91_000L, json.getLong("agent_face_drive_synced_at_ms"))
        assertEquals("sha256", json.getString("agent_face_drive_marker_payload_sha256"))
        assertEquals(321L, json.getLong("agent_face_drive_marker_payload_bytes"))
        assertEquals("pineapple.png", json.getString("agent_face_background_image"))
        assertTrue(json.getBoolean("agent_face_background_image_valid_drive_name"))
        assertEquals("pineapple.png", json.getString("agent_face_background_drive_file_name"))
        assertEquals("Drive", json.getString("agent_face_background_source"))
        assertTrue(json.getString("agent_face_decision_signature").contains("agent_face_decision_id=agent-90000-focus"))
        assertTrue(json.getString("agent_face_decision_signature").contains("agent_face_background_drive_file_name=pineapple.png"))
    }

    @Test
    fun writerExportsAgentStandingDirectivesForPlanningAudit() {
        val payload = AgentFacePayload(
            headline = "Focus",
            message = "Agent chooses this.",
            priority = "normal",
            watchFaceLines = listOf("Focus", "Agent chose", "Watch executes"),
            standingDirectives = listOf(
                AgentStandingDirective(
                    name = "always_on_microphone",
                    objective = "Preserve continuous audio capture.",
                    priority = 100,
                    cadenceMinutes = 15,
                    requiredSignals = listOf("mic_contract", "unsilenced_audio_session"),
                    feedbackKey = "directive-mic"
                ),
                AgentStandingDirective(
                    name = "sensor_quality_and_stress",
                    objective = "Collect HRV-backed stress quality.",
                    priority = 80,
                    requiredSignals = listOf("accepted_hrv", "stress_components"),
                    feedbackKey = "directive-stress"
                )
            )
        )
        val json = JSONObject()

        AgentFaceAuditFields.putInto(json, payload, nowMs = 100_000L)

        assertEquals(2, json.getInt("agent_face_standing_directive_count"))
        assertEquals(100, json.getInt("agent_face_standing_directive_max_priority"))
        assertTrue(
            json.getJSONArray("agent_face_standing_directive_names")
                .join("\n")
                .contains("always_on_microphone")
        )
        assertTrue(
            json.getJSONArray("agent_face_standing_directive_required_signals")
                .join("\n")
                .contains("accepted_hrv")
        )
        assertEquals(2, json.getJSONArray("agent_face_standing_directives").length())
    }

    @Test
    fun writerExportsRootPrioritySelectionWhenNormalDriveCopyIsVisible() {
        val json = JSONObject()

        AgentFaceAuditFields.putInto(
            json = json,
            payload = AgentFacePayload(
                headline = "Focus block",
                message = "Choose the next concrete action.",
                priority = "80",
                updatedAtMs = 95_000L,
                watchFaceLines = listOf("Focus block", "Choose next action", "Send one reply")
            ),
            nowMs = 100_000L,
            presentationMode = "agent_drive"
        )

        assertFalse(json.getBoolean("agent_face_priority_selection_candidate"))
        assertTrue(json.getBoolean("agent_face_priority_selection_selected"))
        assertEquals("selected_drive", json.getString("agent_face_priority_selection_reason"))
        assertEquals("selected_drive", json.getString("agent_face_priority_selection_outcome"))
        assertEquals("agent_drive", json.getString("agent_face_priority_selection_mode"))
        assertEquals(3, json.getInt("agent_face_priority_selection_visible_line_count"))
        assertEquals(3, json.getInt("agent_face_priority_selection_min_visible_lines"))
        assertEquals(25, json.getInt("agent_face_priority_min_takeover_priority"))
        assertFalse(json.has("agent_face_priority_selection_margin"))
    }

    @Test
    fun writerExportsRootPrioritySelectionWhenNormalDriveCopyBeatsLocalCandidate() {
        val localState = DynamicFaceState(
            mode = "heart_rate_attention",
            priority = 64,
            largeText = "HR 101",
            headline = "Heart rate up",
            message = "Notice context.",
            accentColor = 0xFFFFC04D.toInt(),
            backgroundColor = 0xFF111006.toInt(),
            metricScale = 1.08f,
            evidence = listOf("HR 101")
        )
        val json = JSONObject()

        AgentFaceAuditFields.putInto(
            json = json,
            payload = AgentFacePayload(
                headline = "Focus block",
                message = "Choose the next concrete action.",
                priority = "80",
                updatedAtMs = 99_000L,
                watchFaceLines = listOf("Focus block", "Choose next action", "Send one reply")
            ),
            nowMs = 100_000L,
            candidateDynamicState = localState,
            selectedDynamicState = null,
            presentationMode = "agent_drive"
        )

        assertFalse(json.getBoolean("agent_face_priority_selection_candidate"))
        assertTrue(json.getBoolean("agent_face_priority_selection_selected"))
        assertEquals("selected_drive", json.getString("agent_face_priority_selection_reason"))
        assertEquals("selected_drive", json.getString("agent_face_priority_selection_outcome"))
        assertEquals("agent_drive", json.getString("agent_face_priority_selection_mode"))
        assertEquals("heart_rate_attention", json.getString("agent_face_priority_selection_competing_mode"))
        assertEquals(64, json.getInt("agent_face_priority_selection_competing_priority"))
        assertEquals("local", json.getString("agent_face_priority_selection_competing_priority_source"))
        assertFalse(json.getBoolean("agent_face_priority_selection_competing_protected"))
        assertEquals(-16, json.getInt("agent_face_priority_selection_margin"))
    }

    @Test
    fun writerExportsStableDecisionSignatureForCompanionFeedbackCorrelation() {
        val localState = DynamicFaceState(
            mode = "heart_rate_attention",
            priority = 64,
            largeText = "HR 101",
            headline = "Heart rate up",
            message = "Notice context.",
            accentColor = 0xFFFFC04D.toInt(),
            backgroundColor = 0xFF111006.toInt(),
            metricScale = 1.08f,
            evidence = listOf("HR 101")
        )
        val payload = AgentFacePayload(
            headline = "Focus block",
            message = "Choose the next concrete action.",
            priority = "80",
            priorityReason = "Hourly planning item still relevant",
            feedbackKey = "hourly-focus-root",
            updatedAtMs = 99_000L,
            watchFaceLines = listOf("Focus block", "Choose next action", "Send one reply")
        )
        val json = JSONObject()

        AgentFaceAuditFields.putInto(
            json = json,
            payload = payload,
            nowMs = 100_000L,
            candidateDynamicState = localState,
            selectedDynamicState = null,
            presentationMode = "agent_drive"
        )

        val signature = json.getString("agent_face_decision_signature")
        assertEquals(1, json.getInt("agent_face_decision_signature_version"))
        assertEquals(
            AgentFaceAuditFields.decisionSignature(
                payload = payload,
                nowMs = 100_000L,
                candidateDynamicState = localState,
                selectedDynamicState = null,
                presentationMode = "agent_drive"
            ),
            signature
        )
        assertTrue(signature.contains("agent_face_feedback_key=hourly-focus-root"))
        assertTrue(signature.contains("agent_face_priority_selection_outcome=selected_drive"))
        assertTrue(signature.contains("agent_face_priority_selection_competing_mode=heart_rate_attention"))
        assertEquals(12.0, json.getDouble("agent_face_priority_decay_per_hour"), 0.001)
        assertFalse(json.has("agent_face_priority_requested_decay_per_hour"))

        assertEquals(1, json.getInt("agent_face_priority_feedback_schema_version"))
        val feedbackEvents = json.getJSONArray("agent_face_priority_feedback_events")
        assertEquals(1, feedbackEvents.length())
        val rootEvent = feedbackEvents.getJSONObject(0)
        assertEquals("root", rootEvent.getString("target"))
        assertEquals("hourly-focus-root", rootEvent.getString("feedback_key"))
        assertEquals("selected_drive", rootEvent.getString("outcome"))
        assertEquals("selected_drive", rootEvent.getString("reason"))
        assertEquals(signature, rootEvent.getString("decision_signature"))
        assertEquals(1, rootEvent.getInt("decision_signature_version"))
        assertEquals(80, rootEvent.getInt("effective_priority"))
        assertEquals(80, rootEvent.getInt("base_priority"))
        assertEquals("agent_drive", rootEvent.getString("mode"))
        assertEquals(1_000L, rootEvent.getLong("priority_age_ms"))
        assertEquals(12.0, rootEvent.getDouble("priority_decay_per_hour"), 0.001)
        assertFalse(rootEvent.has("priority_requested_decay_per_hour"))
        assertEquals("Hourly planning item still relevant", rootEvent.getString("priority_reason"))
        assertTrue(rootEvent.getBoolean("selected"))
        assertFalse(rootEvent.getBoolean("candidate"))
        assertEquals(-16, rootEvent.getInt("priority_margin"))
        assertEquals(3, rootEvent.getInt("visible_line_count"))
        assertEquals(3, rootEvent.getInt("min_visible_lines"))
        assertEquals(25, rootEvent.getInt("min_takeover_priority"))
        assertEquals("heart_rate_attention", rootEvent.getString("competing_mode"))
        assertEquals(64, rootEvent.getInt("competing_priority"))
        assertEquals("local", rootEvent.getString("competing_priority_source"))
        assertFalse(rootEvent.getBoolean("competing_protected"))
    }

    @Test
    fun writerEmitsAutoFeedbackKeysWhenCompanionOmitsFeedbackKeys() {
        val rootJson = JSONObject()
        AgentFaceAuditFields.putInto(
            json = rootJson,
            payload = AgentFacePayload(
                headline = "Focus block",
                message = "Choose the next concrete action.",
                priority = "important",
                updatedAtMs = 99_000L,
                watchFaceLines = listOf("Focus block", "Choose next action", "Send one reply")
            ),
            nowMs = 100_000L,
            presentationMode = "agent_drive"
        )

        assertFalse(rootJson.has("agent_face_feedback_key"))
        assertEquals(1, rootJson.getInt("agent_face_priority_feedback_schema_version"))
        val rootFeedbackEvents = rootJson.getJSONArray("agent_face_priority_feedback_events")
        assertEquals(1, rootFeedbackEvents.length())
        val rootEvent = feedbackEvent(rootFeedbackEvents, "root")
        assertTrue(rootEvent.getString("feedback_key").startsWith("auto-root-"))
        assertEquals("auto_decision_signature", rootEvent.getString("feedback_key_source"))
        assertTrue(rootEvent.getBoolean("feedback_key_generated"))
        assertEquals("selected_drive", rootEvent.getString("outcome"))
        assertEquals(rootJson.getString("agent_face_decision_signature"), rootEvent.getString("decision_signature"))
        assertEquals(12.0, rootJson.getDouble("agent_face_priority_decay_per_hour"), 0.001)
        assertFalse(rootJson.has("agent_face_priority_requested_decay_per_hour"))
        assertEquals(12.0, rootEvent.getDouble("priority_decay_per_hour"), 0.001)
        assertFalse(rootEvent.has("priority_requested_decay_per_hour"))

        val dynamicPayload = AgentFacePayload(
            headline = "Leave soon",
            message = "Rain starts near the commute window.",
            priority = "important",
            updatedAtMs = 99_000L,
            watchFaceLines = listOf("Leave soon", "Rain starts near commute", "Pack umbrella"),
            dynamicContext = AgentFaceDynamicContext(
                mode = "weather",
                largeText = "RAIN",
                headline = "Leave soon",
                message = "Rain starts near the commute window.",
                priority = 80,
                priorityReason = "Companion commute weather",
                watchFaceLines = listOf("Leave soon", "Rain starts near commute", "Pack umbrella")
            )
        )
        val agentState = DynamicFaceState(
            mode = "agent_weather",
            priority = 80,
            largeText = "RAIN",
            headline = "Leave soon",
            message = "Rain starts near the commute window.",
            accentColor = 0xFF7EC8FF.toInt(),
            backgroundColor = 0xFF03111C.toInt(),
            metricScale = 1.1f,
            evidence = listOf("Rain starts near commute", "Pack umbrella"),
            watchFaceLines = listOf("Leave soon", "Rain starts near commute", "Pack umbrella"),
            prioritySource = "agent",
            priorityBase = 80,
            priorityReason = "Companion commute weather"
        )
        val dynamicJson = JSONObject()

        AgentFaceAuditFields.putInto(
            json = dynamicJson,
            payload = dynamicPayload,
            nowMs = 100_000L,
            candidateDynamicState = agentState,
            selectedDynamicState = agentState,
            presentationMode = "agent_weather"
        )

        assertFalse(dynamicJson.has("agent_face_dynamic_context_feedback_key"))
        assertEquals(1, dynamicJson.getInt("agent_face_priority_feedback_schema_version"))
        val dynamicFeedbackEvents = dynamicJson.getJSONArray("agent_face_priority_feedback_events")
        assertEquals(1, dynamicFeedbackEvents.length())
        val dynamicEvent = feedbackEvent(dynamicFeedbackEvents, "dynamic_context")
        assertTrue(dynamicEvent.getString("feedback_key").startsWith("auto-dynamic_context-"))
        assertEquals("auto_decision_signature", dynamicEvent.getString("feedback_key_source"))
        assertTrue(dynamicEvent.getBoolean("feedback_key_generated"))
        assertEquals("selected", dynamicEvent.getString("outcome"))
        assertEquals(dynamicJson.getString("agent_face_decision_signature"), dynamicEvent.getString("decision_signature"))
        assertEquals(12.0, dynamicJson.getDouble("agent_face_dynamic_context_priority_decay_per_hour"), 0.001)
        assertFalse(dynamicJson.has("agent_face_dynamic_context_priority_requested_decay_per_hour"))
        assertEquals(12.0, dynamicEvent.getDouble("priority_decay_per_hour"), 0.001)
        assertFalse(dynamicEvent.has("priority_requested_decay_per_hour"))
    }

    @Test
    fun writerExplainsNormalDrivePriorityHiddenByLocalDynamicCandidate() {
        val localState = DynamicFaceState(
            mode = "heart_rate_attention",
            priority = 64,
            largeText = "HR 101",
            headline = "Heart rate up",
            message = "Notice context.",
            accentColor = 0xFFFFC04D.toInt(),
            backgroundColor = 0xFF111006.toInt(),
            metricScale = 1.08f,
            evidence = listOf("HR 101")
        )
        val json = JSONObject()

        AgentFaceAuditFields.putInto(
            json = json,
            payload = AgentFacePayload(
                headline = "Focus block",
                message = "Choose the next concrete action.",
                priority = "80",
                updatedAtMs = 99_000L,
                watchFaceLines = listOf("Focus block", "Choose next action", "Send one reply")
            ),
            nowMs = 100_000L,
            candidateDynamicState = localState,
            selectedDynamicState = localState,
            presentationMode = "heart_rate_attention"
        )

        assertFalse(json.getBoolean("agent_face_priority_selection_candidate"))
        assertFalse(json.getBoolean("agent_face_priority_selection_selected"))
        assertEquals(
            "preempted_by_local_heart_rate_attention",
            json.getString("agent_face_priority_selection_reason")
        )
        assertEquals("preempted_by_local", json.getString("agent_face_priority_selection_outcome"))
        assertEquals("agent_drive", json.getString("agent_face_priority_selection_mode"))
        assertEquals(3, json.getInt("agent_face_priority_selection_visible_line_count"))
        assertEquals(3, json.getInt("agent_face_priority_selection_min_visible_lines"))
        assertEquals("heart_rate_attention", json.getString("agent_face_priority_selection_competing_mode"))
        assertEquals(64, json.getInt("agent_face_priority_selection_competing_priority"))
        assertEquals("local", json.getString("agent_face_priority_selection_competing_priority_source"))
        assertFalse(json.getBoolean("agent_face_priority_selection_competing_protected"))
        assertEquals(-16, json.getInt("agent_face_priority_selection_margin"))
    }

    @Test
    fun writerExportsRootPrioritySelectionWhenLegacyRootTakeoverBeatsLocalCandidate() {
        val rootState = DynamicFaceState(
            mode = "agent_weather",
            priority = 78,
            largeText = "RAIN",
            headline = "Bring umbrella",
            message = "Rain starts soon.",
            accentColor = 0xFF7EC8FF.toInt(),
            backgroundColor = 0xFF03111C.toInt(),
            metricScale = 1.02f,
            evidence = listOf("Leave 07:40"),
            priorityBase = 80,
            prioritySource = "agent",
            priorityAgeMs = 8_400_000L,
            feedbackKey = "hourly-weather-root"
        )
        val localState = DynamicFaceState(
            mode = "heart_rate_attention",
            priority = 64,
            largeText = "HR 101",
            headline = "Heart rate up",
            message = "Notice context.",
            accentColor = 0xFFFFC04D.toInt(),
            backgroundColor = 0xFF111006.toInt(),
            metricScale = 1.08f,
            evidence = listOf("HR 101")
        )
        val json = JSONObject()

        AgentFaceAuditFields.putInto(
            json = json,
            payload = AgentFacePayload(
                headline = "Bring umbrella",
                message = "Rain starts near commute.",
                mode = "weather",
                priority = "80",
                priorityFreshForMs = 2 * 60 * 60 * 1000L,
                priorityDecayPerHour = 6.0,
                updatedAtMs = 0L,
                watchFaceLines = listOf("Bring umbrella", "Rain starts soon", "Leave by 07:40")
            ),
            nowMs = 8_400_000L,
            candidateDynamicState = rootState,
            selectedDynamicState = rootState,
            competingDynamicState = localState,
            presentationMode = "agent_weather"
        )

        assertTrue(json.getBoolean("agent_face_priority_selection_candidate"))
        assertTrue(json.getBoolean("agent_face_priority_selection_selected"))
        assertEquals("selected_takeover", json.getString("agent_face_priority_selection_reason"))
        assertEquals("selected_takeover", json.getString("agent_face_priority_selection_outcome"))
        assertEquals("agent_weather", json.getString("agent_face_priority_selection_mode"))
        assertEquals("heart_rate_attention", json.getString("agent_face_priority_selection_competing_mode"))
        assertEquals(64, json.getInt("agent_face_priority_selection_competing_priority"))
        assertEquals("local", json.getString("agent_face_priority_selection_competing_priority_source"))
        assertFalse(json.getBoolean("agent_face_priority_selection_competing_protected"))
        assertEquals(-14, json.getInt("agent_face_priority_selection_margin"))
    }

    @Test
    fun writerExportsSafetyCompetitorWhenSafetyUiHidesLegacyRootTakeover() {
        val rootState = DynamicFaceState(
            mode = "agent_commute",
            priority = 100,
            largeText = "GO",
            headline = "Leave now",
            message = "Use the train entrance.",
            accentColor = 0xFFB5F06A.toInt(),
            backgroundColor = 0xFF071207.toInt(),
            metricScale = 0.96f,
            evidence = listOf("Train 07:44"),
            priorityBase = 100,
            prioritySource = "agent",
            feedbackKey = "critical-commute-root"
        )
        val json = JSONObject()

        AgentFaceAuditFields.putInto(
            json = json,
            payload = AgentFacePayload(
                headline = "Leave now",
                message = "Use the train entrance.",
                mode = "commute",
                priority = "100",
                priorityReason = "Hard departure window",
                feedbackKey = "critical-commute-root",
                updatedAtMs = 99_000L,
                watchFaceLines = listOf("Leave now", "Use train entrance", "Platform 2")
            ),
            nowMs = 100_000L,
            candidateDynamicState = rootState,
            selectedDynamicState = rootState,
            presentationMode = "mic_rearm_required"
        )

        assertTrue(json.getBoolean("agent_face_priority_selection_candidate"))
        assertFalse(json.getBoolean("agent_face_priority_selection_selected"))
        assertEquals("preempted_by_mic_rearm_required", json.getString("agent_face_priority_selection_reason"))
        assertEquals("preempted", json.getString("agent_face_priority_selection_outcome"))
        assertEquals("agent_commute", json.getString("agent_face_priority_selection_mode"))
        assertEquals(0, json.getInt("agent_face_priority_selection_margin"))
        assertEquals("mic_rearm_required", json.getString("agent_face_priority_selection_competing_mode"))
        assertEquals(100, json.getInt("agent_face_priority_selection_competing_priority"))
        assertEquals("safety", json.getString("agent_face_priority_selection_competing_priority_source"))
        assertTrue(json.getBoolean("agent_face_priority_selection_competing_protected"))

        val rootEvent = json.getJSONArray("agent_face_priority_feedback_events").getJSONObject(0)
        assertEquals("root", rootEvent.getString("target"))
        assertEquals("critical-commute-root", rootEvent.getString("feedback_key"))
        assertEquals("preempted", rootEvent.getString("outcome"))
        assertEquals("preempted_by_mic_rearm_required", rootEvent.getString("reason"))
        assertEquals(0, rootEvent.getInt("priority_margin"))
        assertEquals("mic_rearm_required", rootEvent.getString("competing_mode"))
        assertEquals(100, rootEvent.getInt("competing_priority"))
        assertEquals("safety", rootEvent.getString("competing_priority_source"))
        assertTrue(rootEvent.getBoolean("competing_protected"))
    }

    @Test
    fun writerExportsSafetyCompetitorWhenSafetyUiHidesRootDrivePayload() {
        val payload = AgentFacePayload(
            headline = "Root mic safety smoke",
            message = "Priority 100 root copy must stay hidden when mic recovery owns the face.",
            mode = "priority_root_mic_safety_smoke",
            priority = "100",
            priorityReason = "Field smoke: mic safety holds root Drive copy.",
            feedbackKey = "watch5-root-mic-preempt-priority-100",
            updatedAtMs = 99_000L,
            watchFaceLines = listOf("Root mic safety", "Priority 100", "Mic recovery wins", "Margin 0")
        )
        val json = JSONObject()

        AgentFaceAuditFields.putInto(
            json = json,
            payload = payload,
            nowMs = 100_000L,
            presentationMode = "mic_rearm_required"
        )

        assertTrue(json.getBoolean("agent_face_priority_selection_candidate"))
        assertFalse(json.getBoolean("agent_face_priority_selection_selected"))
        assertEquals("preempted_by_mic_rearm_required", json.getString("agent_face_priority_selection_reason"))
        assertEquals("preempted", json.getString("agent_face_priority_selection_outcome"))
        assertEquals("agent_drive", json.getString("agent_face_priority_selection_mode"))
        assertEquals(0, json.getInt("agent_face_priority_selection_margin"))
        assertEquals("mic_rearm_required", json.getString("agent_face_priority_selection_competing_mode"))
        assertEquals(100, json.getInt("agent_face_priority_selection_competing_priority"))
        assertEquals("safety", json.getString("agent_face_priority_selection_competing_priority_source"))
        assertTrue(json.getBoolean("agent_face_priority_selection_competing_protected"))

        val rootEvent = json.getJSONArray("agent_face_priority_feedback_events").getJSONObject(0)
        assertEquals("root", rootEvent.getString("target"))
        assertEquals("watch5-root-mic-preempt-priority-100", rootEvent.getString("feedback_key"))
        assertEquals("preempted", rootEvent.getString("outcome"))
        assertEquals("preempted_by_mic_rearm_required", rootEvent.getString("reason"))
        assertEquals("agent_drive", rootEvent.getString("mode"))
        assertFalse(rootEvent.getBoolean("selected"))
        assertTrue(rootEvent.getBoolean("candidate"))
        assertEquals(0, rootEvent.getInt("priority_margin"))
        assertEquals("mic_rearm_required", rootEvent.getString("competing_mode"))
        assertEquals(100, rootEvent.getInt("competing_priority"))
        assertEquals("safety", rootEvent.getString("competing_priority_source"))
        assertTrue(rootEvent.getBoolean("competing_protected"))
    }

    @Test
    fun writerExportsRootPrioritySelectionWhenLocalCandidateWinsOverLegacyRootTakeover() {
        val localState = DynamicFaceState(
            mode = "heart_rate_high",
            priority = 90,
            largeText = "HR 110",
            headline = "Heart rate high",
            message = "Slow down.",
            accentColor = 0xFFFF6B35.toInt(),
            backgroundColor = 0xFF180805.toInt(),
            metricScale = 1.22f,
            evidence = listOf("HR 110")
        )
        val rootState = DynamicFaceState(
            mode = "agent_weather",
            priority = 80,
            largeText = "RAIN",
            headline = "Bring umbrella",
            message = "Rain starts soon.",
            accentColor = 0xFF7EC8FF.toInt(),
            backgroundColor = 0xFF03111C.toInt(),
            metricScale = 1.02f,
            evidence = listOf("Leave 07:40"),
            priorityBase = 80,
            prioritySource = "agent"
        )
        val json = JSONObject()

        AgentFaceAuditFields.putInto(
            json = json,
            payload = AgentFacePayload(
                headline = "Bring umbrella",
                message = "Rain starts near commute.",
                mode = "weather",
                priority = "80",
                updatedAtMs = 99_000L,
                watchFaceLines = listOf("Bring umbrella", "Rain starts soon", "Leave by 07:40")
            ),
            nowMs = 100_000L,
            candidateDynamicState = localState,
            selectedDynamicState = localState,
            competingDynamicState = rootState,
            presentationMode = "heart_rate_high"
        )

        assertTrue(json.getBoolean("agent_face_priority_selection_candidate"))
        assertFalse(json.getBoolean("agent_face_priority_selection_selected"))
        assertEquals(
            "lost_to_local_heart_rate_high",
            json.getString("agent_face_priority_selection_reason")
        )
        assertEquals("lost_to_local", json.getString("agent_face_priority_selection_outcome"))
        assertEquals("agent_weather", json.getString("agent_face_priority_selection_mode"))
        assertEquals("heart_rate_high", json.getString("agent_face_priority_selection_competing_mode"))
        assertEquals(90, json.getInt("agent_face_priority_selection_competing_priority"))
        assertFalse(json.getBoolean("agent_face_priority_selection_competing_protected"))
        assertEquals(10, json.getInt("agent_face_priority_selection_margin"))
    }

    @Test
    fun writerExportsDrivePayloadContext() {
        val json = JSONObject()

        AgentFaceAuditFields.putInto(
            json = json,
            payload = AgentFacePayload(
                headline = "Leave in ten",
                message = "Rain starts near departure.",
                mode = "weather",
                priority = "high",
                priorityReason = "Root rain prompt",
                feedbackKey = "root-weather-commute",
                priorityFreshForMs = 20_000L,
                priorityDecayPerHour = 18.0,
                updatedAtMs = 90_000L,
                updatedAtSource = AgentFacePayload.UPDATED_AT_SOURCE_PAYLOAD,
                expiresAtMs = 140_000L,
                watchFaceLines = listOf("Leave in ten", "Rain near departure", "Take umbrella"),
                items = listOf(AgentFaceItem("Take umbrella", "weather")),
                dynamicContext = AgentFaceDynamicContext(
                    mode = "weather",
                    largeText = "RAIN",
                    priority = 80,
                    priorityFreshForMs = 20_000L,
                    priorityDecayPerHour = 18.0,
                    priorityReason = "Rain overlaps commute",
                    feedbackKey = "weather-commute",
                    evidence = listOf("Rain 07:35"),
                    watchFaceLines = listOf("RAIN", "Rain by commute", "Take umbrella", "Leave 07:40")
                )
            ),
            nowMs = 100_000L
        )

        assertTrue(json.getBoolean("agent_face_drive_backed"))
        assertFalse(json.getBoolean("agent_face_expired"))
        assertEquals("weather", json.getString("agent_face_mode"))
        assertEquals("high", json.getString("agent_face_priority"))
        assertEquals(70, json.getInt("agent_face_priority_base"))
        assertEquals(70, json.getInt("agent_face_effective_priority"))
        assertEquals(10_000L, json.getLong("agent_face_priority_age_ms"))
        assertFalse(json.has("agent_face_priority_future_skew_ms"))
        assertFalse(json.has("agent_face_priority_timestamp_fault"))
        assertEquals(20_000L, json.getLong("agent_face_priority_fresh_for_ms"))
        assertEquals(18.0, json.getDouble("agent_face_priority_decay_per_hour"), 0.001)
        assertEquals("Root rain prompt", json.getString("agent_face_priority_reason"))
        assertEquals("root-weather-commute", json.getString("agent_face_feedback_key"))
        assertEquals("Leave in ten", json.getString("agent_face_headline"))
        assertEquals("Rain starts near departure.", json.getString("agent_face_message"))
        assertEquals(AgentFacePayload.UPDATED_AT_SOURCE_PAYLOAD, json.getString("agent_face_updated_at_source"))
        assertEquals(10_000L, json.getLong("agent_face_age_ms"))
        assertEquals(
            listOf("Leave in ten", "Rain near departure", "Take umbrella"),
            json.getJSONArray("agent_face_watchface_lines").toStringList()
        )
        assertEquals(
            listOf("Leave in ten", "Rain near departure", "Take umbrella"),
            json.getJSONArray("agent_face_visible_watchface_lines").toStringList()
        )
        assertEquals(3, json.getInt("agent_face_visible_watchface_line_count"))
        assertEquals(listOf("weather: Take umbrella"), json.getJSONArray("agent_face_items").toStringList())
        assertEquals("weather", json.getString("agent_face_dynamic_context_mode"))
        assertEquals(80, json.getInt("agent_face_dynamic_context_priority"))
        assertEquals(80, json.getInt("agent_face_dynamic_context_effective_priority"))
        assertFalse(json.has("agent_face_dynamic_context_priority_future_skew_ms"))
        assertFalse(json.has("agent_face_dynamic_context_priority_timestamp_fault"))
        assertTrue(json.getBoolean("agent_face_dynamic_context_active"))
        assertTrue(json.getBoolean("agent_face_dynamic_context_eligible"))
        assertEquals("eligible", json.getString("agent_face_dynamic_context_eligibility_reason"))
        assertEquals(5, json.getInt("agent_face_dynamic_context_visible_line_count"))
        assertEquals(3, json.getInt("agent_face_dynamic_context_min_visible_lines"))
        assertFalse(json.getBoolean("agent_face_dynamic_context_candidate"))
        assertFalse(json.getBoolean("agent_face_dynamic_context_selected"))
        assertEquals("not_candidate", json.getString("agent_face_dynamic_context_selection_reason"))
        assertEquals("not_candidate", json.getString("agent_face_dynamic_context_selection_outcome"))
        assertFalse(json.has("agent_face_dynamic_context_priority_margin"))
        assertEquals(10_000L, json.getLong("agent_face_dynamic_context_priority_age_ms"))
        assertEquals(20_000L, json.getLong("agent_face_dynamic_context_priority_fresh_for_ms"))
        assertEquals(18.0, json.getDouble("agent_face_dynamic_context_priority_decay_per_hour"), 0.001)
        assertEquals("Rain overlaps commute", json.getString("agent_face_dynamic_context_priority_reason"))
        assertEquals("weather-commute", json.getString("agent_face_dynamic_context_feedback_key"))
        assertEquals("RAIN", json.getString("agent_face_dynamic_context_large_text"))
        assertEquals(listOf("Rain 07:35"), json.getJSONArray("agent_face_dynamic_context_evidence").toStringList())
        assertEquals(
            listOf("RAIN", "Rain by commute", "Take umbrella", "Leave 07:40"),
            json.getJSONArray("agent_face_dynamic_context_watchface_lines").toStringList()
        )
        assertEquals(4, json.getInt("agent_face_dynamic_context_watchface_line_count"))

        val feedbackEvents = json.getJSONArray("agent_face_priority_feedback_events")
        assertEquals(2, feedbackEvents.length())
        val rootEvent = feedbackEvent(feedbackEvents, "root")
        assertEquals("root-weather-commute", rootEvent.getString("feedback_key"))
        assertEquals("not_evaluated", rootEvent.getString("outcome"))
        assertEquals("selection_not_evaluated", rootEvent.getString("reason"))
        assertEquals("root", rootEvent.getString("mode"))
        assertEquals(70, rootEvent.getInt("effective_priority"))
        assertEquals(70, rootEvent.getInt("base_priority"))
        assertEquals(10_000L, rootEvent.getLong("priority_age_ms"))
        assertEquals(20_000L, rootEvent.getLong("priority_fresh_for_ms"))
        assertEquals(18.0, rootEvent.getDouble("priority_decay_per_hour"), 0.001)
        assertEquals("Root rain prompt", rootEvent.getString("priority_reason"))
        assertFalse(rootEvent.getBoolean("selected"))
        assertFalse(rootEvent.getBoolean("candidate"))
        assertEquals(3, rootEvent.getInt("visible_line_count"))
        assertEquals(3, rootEvent.getInt("min_visible_lines"))
        assertEquals(25, rootEvent.getInt("min_takeover_priority"))

        val dynamicEvent = feedbackEvent(feedbackEvents, "dynamic_context")
        assertEquals("weather-commute", dynamicEvent.getString("feedback_key"))
        assertEquals("not_candidate", dynamicEvent.getString("outcome"))
        assertEquals("not_candidate", dynamicEvent.getString("reason"))
        assertEquals("weather", dynamicEvent.getString("mode"))
        assertEquals(80, dynamicEvent.getInt("effective_priority"))
        assertEquals(80, dynamicEvent.getInt("base_priority"))
        assertEquals(10_000L, dynamicEvent.getLong("priority_age_ms"))
        assertEquals(20_000L, dynamicEvent.getLong("priority_fresh_for_ms"))
        assertEquals(18.0, dynamicEvent.getDouble("priority_decay_per_hour"), 0.001)
        assertEquals("Rain overlaps commute", dynamicEvent.getString("priority_reason"))
        assertFalse(dynamicEvent.getBoolean("selected"))
        assertFalse(dynamicEvent.getBoolean("candidate"))
        assertEquals(5, dynamicEvent.getInt("visible_line_count"))
        assertEquals(3, dynamicEvent.getInt("min_visible_lines"))
        assertEquals(25, dynamicEvent.getInt("min_takeover_priority"))
    }

    @Test
    fun writerExportsRootPriorityFreshnessOverridesForCompanionFeedback() {
        val nowMs = 100_000L
        val json = JSONObject()

        AgentFaceAuditFields.putInto(
            json = json,
            payload = AgentFacePayload(
                headline = "Hourly planning",
                message = "Keep this visible through the planning block.",
                priority = "high",
                priorityFreshForMs = 60 * 60 * 1000L,
                priorityDecayPerHour = 30.0,
                updatedAtMs = nowMs - 70 * 60 * 1000L,
                watchFaceLines = listOf("Hourly planning", "Keep visible", "Review the plan")
            ),
            nowMs = nowMs
        )

        assertEquals(70, json.getInt("agent_face_priority_base"))
        assertEquals(65, json.getInt("agent_face_effective_priority"))
        assertEquals(70 * 60 * 1000L, json.getLong("agent_face_priority_age_ms"))
        assertEquals(60 * 60 * 1000L, json.getLong("agent_face_priority_fresh_for_ms"))
        assertEquals(30.0, json.getDouble("agent_face_priority_decay_per_hour"), 0.001)
    }

    @Test
    fun writerReportsEffectiveFreshnessCapAndRawRequestForCompanionFeedback() {
        val nowMs = 10 * 60 * 60 * 1000L
        val requestedFreshForMs = 24 * 60 * 60 * 1000L
        val json = JSONObject()

        AgentFaceAuditFields.putInto(
            json = json,
            payload = AgentFacePayload(
                headline = "Rain soon",
                message = "Take umbrella before leaving.",
                priority = "urgent",
                priorityFreshForMs = requestedFreshForMs,
                priorityReason = "Long-lived weather request",
                feedbackKey = "root-overlong-fresh",
                updatedAtMs = 0L,
                watchFaceLines = listOf("Rain soon", "Take umbrella", "Leave early"),
                dynamicContext = AgentFaceDynamicContext(
                    mode = "weather",
                    largeText = "RAIN",
                    headline = "Rain by commute",
                    message = "Take umbrella.",
                    priority = 90,
                    priorityFreshForMs = requestedFreshForMs,
                    priorityReason = "Long-lived dynamic weather request",
                    feedbackKey = "dynamic-overlong-fresh",
                    watchFaceLines = listOf("RAIN", "Rain by commute", "Take umbrella")
                )
            ),
            nowMs = nowMs
        )

        assertEquals(18, json.getInt("agent_face_effective_priority"))
        assertEquals(
            DynamicFacePriority.MAX_AGENT_FRESH_FOR_MS,
            json.getLong("agent_face_priority_fresh_for_ms")
        )
        assertEquals(requestedFreshForMs, json.getLong("agent_face_priority_requested_fresh_for_ms"))
        assertEquals(18, json.getInt("agent_face_dynamic_context_effective_priority"))
        assertEquals(
            DynamicFacePriority.MAX_AGENT_FRESH_FOR_MS,
            json.getLong("agent_face_dynamic_context_priority_fresh_for_ms")
        )
        assertEquals(
            requestedFreshForMs,
            json.getLong("agent_face_dynamic_context_priority_requested_fresh_for_ms")
        )

        val feedbackEvents = json.getJSONArray("agent_face_priority_feedback_events")
        val rootEvent = feedbackEvent(feedbackEvents, "root")
        assertEquals(
            DynamicFacePriority.MAX_AGENT_FRESH_FOR_MS,
            rootEvent.getLong("priority_fresh_for_ms")
        )
        assertEquals(requestedFreshForMs, rootEvent.getLong("priority_requested_fresh_for_ms"))
        val dynamicEvent = feedbackEvent(feedbackEvents, "dynamic_context")
        assertEquals(
            DynamicFacePriority.MAX_AGENT_FRESH_FOR_MS,
            dynamicEvent.getLong("priority_fresh_for_ms")
        )
        assertEquals(requestedFreshForMs, dynamicEvent.getLong("priority_requested_fresh_for_ms"))
    }

    @Test
    fun decisionSignatureAndAutoFeedbackKeysTrackRequestedFreshnessCaps() {
        val nowMs = 100_000L
        val shortOverCapFreshForMs = DynamicFacePriority.MAX_AGENT_FRESH_FOR_MS + 60_000L
        val longOverCapFreshForMs = DynamicFacePriority.MAX_AGENT_FRESH_FOR_MS + 120_000L
        val rootShort = JSONObject()
        val rootLong = JSONObject()

        AgentFaceAuditFields.putInto(
            json = rootShort,
            payload = AgentFacePayload(
                headline = "Rain soon",
                message = "Take umbrella before leaving.",
                priority = "urgent",
                priorityFreshForMs = shortOverCapFreshForMs,
                updatedAtMs = nowMs - 1_000L,
                watchFaceLines = listOf("Rain soon", "Take umbrella", "Leave early")
            ),
            nowMs = nowMs,
            presentationMode = "agent_drive"
        )
        AgentFaceAuditFields.putInto(
            json = rootLong,
            payload = AgentFacePayload(
                headline = "Rain soon",
                message = "Take umbrella before leaving.",
                priority = "urgent",
                priorityFreshForMs = longOverCapFreshForMs,
                updatedAtMs = nowMs - 1_000L,
                watchFaceLines = listOf("Rain soon", "Take umbrella", "Leave early")
            ),
            nowMs = nowMs,
            presentationMode = "agent_drive"
        )

        assertEquals(
            DynamicFacePriority.MAX_AGENT_FRESH_FOR_MS,
            rootShort.getLong("agent_face_priority_fresh_for_ms")
        )
        assertEquals(
            DynamicFacePriority.MAX_AGENT_FRESH_FOR_MS,
            rootLong.getLong("agent_face_priority_fresh_for_ms")
        )
        val rootShortSignature = rootShort.getString("agent_face_decision_signature")
        val rootLongSignature = rootLong.getString("agent_face_decision_signature")
        assertTrue(
            rootShortSignature.contains(
                "agent_face_priority_requested_fresh_for_ms=$shortOverCapFreshForMs"
            )
        )
        assertTrue(
            rootLongSignature.contains(
                "agent_face_priority_requested_fresh_for_ms=$longOverCapFreshForMs"
            )
        )
        assertTrue(rootShortSignature != rootLongSignature)
        assertTrue(
            feedbackEvent(rootShort.getJSONArray("agent_face_priority_feedback_events"), "root")
                .getString("feedback_key") !=
                feedbackEvent(rootLong.getJSONArray("agent_face_priority_feedback_events"), "root")
                    .getString("feedback_key")
        )

        val dynamicShort = JSONObject()
        val dynamicLong = JSONObject()
        AgentFaceAuditFields.putInto(
            json = dynamicShort,
            payload = freshnessCapDynamicPayload(shortOverCapFreshForMs),
            nowMs = nowMs,
            presentationMode = "agent_drive"
        )
        AgentFaceAuditFields.putInto(
            json = dynamicLong,
            payload = freshnessCapDynamicPayload(longOverCapFreshForMs),
            nowMs = nowMs,
            presentationMode = "agent_drive"
        )

        assertEquals(
            DynamicFacePriority.MAX_AGENT_FRESH_FOR_MS,
            dynamicShort.getLong("agent_face_dynamic_context_priority_fresh_for_ms")
        )
        assertEquals(
            DynamicFacePriority.MAX_AGENT_FRESH_FOR_MS,
            dynamicLong.getLong("agent_face_dynamic_context_priority_fresh_for_ms")
        )
        val dynamicShortSignature = dynamicShort.getString("agent_face_decision_signature")
        val dynamicLongSignature = dynamicLong.getString("agent_face_decision_signature")
        assertTrue(
            dynamicShortSignature.contains(
                "agent_face_dynamic_context_priority_requested_fresh_for_ms=$shortOverCapFreshForMs"
            )
        )
        assertTrue(
            dynamicLongSignature.contains(
                "agent_face_dynamic_context_priority_requested_fresh_for_ms=$longOverCapFreshForMs"
            )
        )
        assertTrue(dynamicShortSignature != dynamicLongSignature)
        assertTrue(
            feedbackEvent(dynamicShort.getJSONArray("agent_face_priority_feedback_events"), "dynamic_context")
                .getString("feedback_key") !=
                feedbackEvent(dynamicLong.getJSONArray("agent_face_priority_feedback_events"), "dynamic_context")
                    .getString("feedback_key")
        )
    }

    @Test
    fun writerReportsEffectiveDecayFloorAndRawRequestForCompanionFeedback() {
        val nowMs = 6 * 60 * 60 * 1000L
        val json = JSONObject()

        AgentFaceAuditFields.putInto(
            json = json,
            payload = AgentFacePayload(
                headline = "Rain soon",
                message = "Take umbrella before leaving.",
                priority = "important",
                priorityFreshForMs = DynamicFacePriority.MAX_AGENT_FRESH_FOR_MS,
                priorityDecayPerHour = 0.0,
                feedbackKey = "root-zero-decay",
                updatedAtMs = 0L,
                watchFaceLines = listOf("Rain soon", "Take umbrella", "Leave early"),
                dynamicContext = AgentFaceDynamicContext(
                    mode = "weather",
                    largeText = "RAIN",
                    headline = "Rain by commute",
                    message = "Take umbrella.",
                    priority = 80,
                    priorityFreshForMs = DynamicFacePriority.MAX_AGENT_FRESH_FOR_MS,
                    priorityDecayPerHour = 0.0,
                    feedbackKey = "dynamic-zero-decay",
                    watchFaceLines = listOf("RAIN", "Rain by commute", "Take umbrella")
                )
            ),
            nowMs = nowMs
        )

        assertEquals(78, json.getInt("agent_face_effective_priority"))
        assertEquals(1.0, json.getDouble("agent_face_priority_decay_per_hour"), 0.001)
        assertEquals(0.0, json.getDouble("agent_face_priority_requested_decay_per_hour"), 0.001)
        assertEquals(78, json.getInt("agent_face_dynamic_context_effective_priority"))
        assertEquals(1.0, json.getDouble("agent_face_dynamic_context_priority_decay_per_hour"), 0.001)
        assertEquals(
            0.0,
            json.getDouble("agent_face_dynamic_context_priority_requested_decay_per_hour"),
            0.001
        )

        val feedbackEvents = json.getJSONArray("agent_face_priority_feedback_events")
        val rootEvent = feedbackEvent(feedbackEvents, "root")
        assertEquals(1.0, rootEvent.getDouble("priority_decay_per_hour"), 0.001)
        assertEquals(0.0, rootEvent.getDouble("priority_requested_decay_per_hour"), 0.001)
        val dynamicEvent = feedbackEvent(feedbackEvents, "dynamic_context")
        assertEquals(1.0, dynamicEvent.getDouble("priority_decay_per_hour"), 0.001)
        assertEquals(0.0, dynamicEvent.getDouble("priority_requested_decay_per_hour"), 0.001)
    }

    @Test
    fun writerExportsRootPriorityDecayAndFutureTimestampFaultForCompanionFeedback() {
        val nowMs = 100_000L
        val futureSkewMs = DynamicFacePriority.MAX_AGENT_FUTURE_SKEW_MS + 3 * 60 * 60 * 1000L
        val json = JSONObject()

        AgentFaceAuditFields.putInto(
            json = json,
            payload = AgentFacePayload(
                headline = "Review plan",
                message = "Companion clock is wrong.",
                priority = "urgent",
                updatedAtMs = nowMs + futureSkewMs,
                watchFaceLines = listOf("Review plan", "Clock looks wrong", "Confirm manually")
            ),
            nowMs = nowMs
        )

        assertEquals("urgent", json.getString("agent_face_priority"))
        assertEquals(90, json.getInt("agent_face_priority_base"))
        assertEquals(54, json.getInt("agent_face_effective_priority"))
        assertEquals(
            DynamicFacePriority.DEFAULT_AGENT_FRESH_FOR_MS + 3 * 60 * 60 * 1000L,
            json.getLong("agent_face_priority_age_ms")
        )
        assertEquals(futureSkewMs, json.getLong("agent_face_priority_future_skew_ms"))
        assertTrue(json.getBoolean("agent_face_priority_timestamp_fault"))
    }

    @Test
    fun writerExportsPriorityFutureSkewFaultForCompanionFeedback() {
        val nowMs = 100_000L
        val freshForMs = 24 * 60 * 60 * 1000L
        val futureSkewMs = DynamicFacePriority.MAX_AGENT_FUTURE_SKEW_MS + 3 * 60 * 60 * 1000L
        val json = JSONObject()

        AgentFaceAuditFields.putInto(
            json = json,
            payload = AgentFacePayload(
                headline = "Rain soon",
                message = "Take umbrella before leaving.",
                updatedAtMs = nowMs + futureSkewMs,
                dynamicContext = AgentFaceDynamicContext(
                    mode = "weather",
                    largeText = "RAIN",
                    headline = "Rain by commute",
                    message = "Take umbrella.",
                    priority = 90,
                    priorityFreshForMs = freshForMs,
                    watchFaceLines = listOf("RAIN", "Rain by commute", "Take umbrella")
                )
            ),
            nowMs = nowMs
        )

        assertEquals(54, json.getInt("agent_face_dynamic_context_effective_priority"))
        assertEquals(
            DynamicFacePriority.MAX_AGENT_FRESH_FOR_MS + 3 * 60 * 60 * 1000L,
            json.getLong("agent_face_dynamic_context_priority_age_ms")
        )
        assertEquals(
            DynamicFacePriority.MAX_AGENT_FRESH_FOR_MS,
            json.getLong("agent_face_dynamic_context_priority_fresh_for_ms")
        )
        assertEquals(freshForMs, json.getLong("agent_face_dynamic_context_priority_requested_fresh_for_ms"))
        assertEquals(futureSkewMs, json.getLong("agent_face_dynamic_context_priority_future_skew_ms"))
        assertTrue(json.getBoolean("agent_face_dynamic_context_priority_timestamp_fault"))
    }

    @Test
    fun writerUsesSameVisibleLineContractAsSelectedDynamicContext() {
        val payload = AgentFacePayload(
            headline = "Bring umbrella",
            message = "Take umbrella",
            updatedAtMs = 90_000L,
            dynamicContext = AgentFaceDynamicContext(
                mode = "weather",
                largeText = "RAIN",
                headline = "Rain soon",
                message = "Take umbrella",
                priority = 80,
                evidence = listOf("Rain soon", "Leave 07:40"),
                watchFaceLines = listOf("RAIN", "Rain soon", "Leave 07:40")
            )
        )
        val state = DynamicFaceRules.select(
            status = ClawHarkStatus(recording = true, pendingChunks = 0),
            payload = payload,
            nowMs = 100_000L
        )
        val json = JSONObject()

        AgentFaceAuditFields.putInto(
            json = json,
            payload = payload,
            nowMs = 100_000L,
            candidateDynamicState = state,
            selectedDynamicState = state,
            presentationMode = state!!.mode
        )

        assertEquals("agent_weather", state.mode)
        assertTrue(json.getBoolean("agent_face_dynamic_context_eligible"))
        assertTrue(json.getBoolean("agent_face_dynamic_context_candidate"))
        assertTrue(json.getBoolean("agent_face_dynamic_context_selected"))
        assertEquals("selected", json.getString("agent_face_dynamic_context_selection_reason"))
        assertEquals("selected", json.getString("agent_face_dynamic_context_selection_outcome"))
        assertEquals(0, json.getInt("agent_face_dynamic_context_priority_margin"))
        assertEquals(
            AgentDynamicContextContract.visibleLineCount(
                largeText = state.largeText,
                headline = state.headline,
                message = state.message,
                evidence = state.evidence
            ),
            json.getInt("agent_face_dynamic_context_visible_line_count")
        )
    }

    @Test
    fun writerExportsLocalCompetitorWhenAgentDynamicContextWinsPriorityArbitration() {
        val payload = AgentFacePayload(
            headline = "Bring umbrella",
            message = "Rain starts near the commute.",
            updatedAtMs = 90_000L,
            dynamicContext = AgentFaceDynamicContext(
                mode = "weather",
                largeText = "RAIN",
                headline = "Rain soon",
                message = "Take umbrella",
                priority = 80,
                watchFaceLines = listOf("RAIN", "Rain soon", "Take umbrella", "Leave 07:40")
            )
        )
        val agentState = DynamicFaceRules.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 101.0,
                    heartRateAtMs = 99_000L,
                    heartRateSampleQuality = "accepted"
                )
            ),
            payload = payload,
            nowMs = 100_000L
        )
        val localState = DynamicFaceRules.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 101.0,
                    heartRateAtMs = 99_000L,
                    heartRateSampleQuality = "accepted"
                )
            ),
            nowMs = 100_000L
        )
        val json = JSONObject()

        AgentFaceAuditFields.putInto(
            json = json,
            payload = payload,
            nowMs = 100_000L,
            candidateDynamicState = agentState,
            selectedDynamicState = agentState,
            competingDynamicState = localState,
            presentationMode = agentState!!.mode
        )

        assertEquals("agent_weather", agentState.mode)
        assertEquals("heart_rate_attention", localState!!.mode)
        assertTrue(json.getBoolean("agent_face_dynamic_context_selected"))
        assertEquals("selected", json.getString("agent_face_dynamic_context_selection_reason"))
        assertEquals("selected", json.getString("agent_face_dynamic_context_selection_outcome"))
        assertEquals(-16, json.getInt("agent_face_dynamic_context_priority_margin"))
        assertEquals("heart_rate_attention", json.getString("agent_face_dynamic_context_competing_mode"))
        assertEquals(64, json.getInt("agent_face_dynamic_context_competing_priority"))
        assertEquals("local", json.getString("agent_face_dynamic_context_competing_priority_source"))
        assertFalse(json.getBoolean("agent_face_dynamic_context_competing_protected"))
    }

    @Test
    fun writerDoesNotExportLocalPayloadCopyAsDriveContent() {
        val json = JSONObject()

        AgentFaceAuditFields.putInto(
            json = json,
            payload = AgentFacePayload(
                headline = "Local debug",
                message = "This was pushed by ADB, not synced from Drive.",
                mode = "weather",
                priority = "high",
                updatedAtMs = 90_000L,
                expiresAtMs = 140_000L,
                watchFaceLines = listOf(
                    "Local line one",
                    "Local line two",
                    "Local line three",
                    "Local line four"
                ),
                items = listOf(AgentFaceItem("Local item", "debug")),
                dynamicContext = AgentFaceDynamicContext(
                    mode = "weather",
                    largeText = "RAIN",
                    evidence = listOf("Local evidence")
                ),
                driveBacked = false
            ),
            nowMs = 100_000L
        )

        assertFalse(json.getBoolean("agent_face_drive_backed"))
        assertEquals("", json.getString("agent_face_headline"))
        assertEquals("weather", json.getString("agent_face_mode"))
        assertEquals("high", json.getString("agent_face_priority"))
        assertFalse(json.has("agent_face_priority_base"))
        assertFalse(json.has("agent_face_effective_priority"))
        assertFalse(json.has("agent_face_priority_age_ms"))
        assertFalse(json.has("agent_face_priority_future_skew_ms"))
        assertFalse(json.has("agent_face_priority_timestamp_fault"))
        assertFalse(json.has("agent_face_message"))
        assertFalse(json.has("agent_face_updated_at_ms"))
        assertFalse(json.has("agent_face_age_ms"))
        assertFalse(json.has("agent_face_expires_at_ms"))
        assertFalse(json.has("agent_face_watchface_lines"))
        assertFalse(json.has("agent_face_visible_watchface_lines"))
        assertFalse(json.has("agent_face_visible_watchface_line_count"))
        assertFalse(json.has("agent_face_items"))
        assertFalse(json.has("agent_face_dynamic_context_mode"))
        assertFalse(json.has("agent_face_dynamic_context_evidence"))
    }

    @Test
    fun writerExplainsActiveDynamicContextThatFailsVisibleLineEligibility() {
        val json = JSONObject()

        AgentFaceAuditFields.putInto(
            json = json,
            payload = AgentFacePayload(
                headline = "",
                message = "",
                dynamicContext = AgentFaceDynamicContext(
                    mode = "attention",
                    largeText = "NOW",
                    headline = "Focus",
                    priority = 80,
                    feedbackKey = "short-focus"
                )
            ),
            nowMs = 100_000L
        )

        assertTrue(json.getBoolean("agent_face_dynamic_context_active"))
        assertFalse(json.getBoolean("agent_face_dynamic_context_eligible"))
        assertEquals("insufficient_visible_lines", json.getString("agent_face_dynamic_context_eligibility_reason"))
        assertEquals(2, json.getInt("agent_face_dynamic_context_visible_line_count"))
        assertEquals(3, json.getInt("agent_face_dynamic_context_min_visible_lines"))
        assertFalse(json.getBoolean("agent_face_dynamic_context_candidate"))
        assertFalse(json.getBoolean("agent_face_dynamic_context_selected"))
        assertEquals(
            "ineligible_insufficient_visible_lines",
            json.getString("agent_face_dynamic_context_selection_reason")
        )
        assertEquals("ineligible", json.getString("agent_face_dynamic_context_selection_outcome"))
        assertFalse(json.has("agent_face_dynamic_context_priority_margin"))
        assertEquals("short-focus", json.getString("agent_face_dynamic_context_feedback_key"))
    }

    @Test
    fun writerKeepsIneligibleDynamicContextReasonWhenLocalCandidateExists() {
        val json = JSONObject()

        AgentFaceAuditFields.putInto(
            json = json,
            payload = AgentFacePayload(
                headline = "",
                message = "",
                dynamicContext = AgentFaceDynamicContext(
                    mode = "attention",
                    largeText = "NOW",
                    headline = "Focus",
                    priority = 80,
                    feedbackKey = "short-focus"
                )
            ),
            nowMs = 100_000L,
            candidateDynamicState = DynamicFaceState(
                mode = "heart_rate_attention",
                priority = 64,
                largeText = "HR 101",
                headline = "Heart rate up",
                message = "Slow the next few minutes.",
                accentColor = 0xFFFFC04D.toInt(),
                backgroundColor = 0xFF111006.toInt(),
                metricScale = 1.08f,
                evidence = listOf("HR 101")
            ),
            selectedDynamicState = null
        )

        assertFalse(json.getBoolean("agent_face_dynamic_context_eligible"))
        assertEquals("insufficient_visible_lines", json.getString("agent_face_dynamic_context_eligibility_reason"))
        assertFalse(json.getBoolean("agent_face_dynamic_context_candidate"))
        assertFalse(json.getBoolean("agent_face_dynamic_context_selected"))
        assertEquals(
            "ineligible_insufficient_visible_lines",
            json.getString("agent_face_dynamic_context_selection_reason")
        )
        assertEquals("ineligible", json.getString("agent_face_dynamic_context_selection_outcome"))
        assertFalse(json.has("agent_face_dynamic_context_priority_margin"))
        assertFalse(json.has("agent_face_dynamic_context_competing_mode"))
    }

    @Test
    fun writerNamesInactiveDynamicContextEligibilityReasons() {
        val baseContext = AgentFaceDynamicContext(
            mode = "attention",
            largeText = "NOW",
            headline = "Focus",
            message = "Open the draft.",
            priority = 80,
            watchFaceLines = listOf("NOW", "Focus", "Open the draft")
        )
        val cases = listOf(
            "payload_expired" to AgentFacePayload(
                headline = "Focus",
                message = "Open the draft.",
                updatedAtMs = 90_000L,
                expiresAtMs = 99_000L,
                dynamicContext = baseContext
            ),
            "takeover_false" to AgentFacePayload(
                headline = "Focus",
                message = "Open the draft.",
                dynamicContext = baseContext.copy(takeover = false)
            ),
            "starts_in_future" to AgentFacePayload(
                headline = "Focus",
                message = "Open the draft.",
                dynamicContext = baseContext.copy(startsAtMs = 101_000L)
            ),
            "context_expired" to AgentFacePayload(
                headline = "Focus",
                message = "Open the draft.",
                dynamicContext = baseContext.copy(expiresAtMs = 99_000L)
            )
        )

        cases.forEach { (expectedReason, payload) ->
            val json = JSONObject()

            AgentFaceAuditFields.putInto(
                json = json,
                payload = payload,
                nowMs = 100_000L
            )

            assertFalse("active for $expectedReason", json.getBoolean("agent_face_dynamic_context_active"))
            assertFalse("eligible for $expectedReason", json.getBoolean("agent_face_dynamic_context_eligible"))
            assertEquals(expectedReason, json.getString("agent_face_dynamic_context_eligibility_reason"))
            assertEquals(expectedReason, json.getString("agent_face_dynamic_context_selection_reason"))
            assertEquals("inactive", json.getString("agent_face_dynamic_context_selection_outcome"))
            assertFalse(json.has("agent_face_dynamic_context_priority_margin"))
        }
    }

    @Test
    fun writerExportsPriorityLearningOutcomeAndMarginWhenLocalCandidateWins() {
        val json = JSONObject()

        AgentFaceAuditFields.putInto(
            json = json,
            payload = AgentFacePayload(
                headline = "Rain by commute",
                message = "Take umbrella before leaving.",
                updatedAtMs = 99_000L,
                dynamicContext = AgentFaceDynamicContext(
                    mode = "weather",
                    largeText = "RAIN",
                    headline = "Rain by commute",
                    message = "Take umbrella before leaving.",
                    priority = 80,
                    priorityReason = "Weather commute",
                    feedbackKey = "dynamic-rain-commute",
                    evidence = listOf("Leave by 07:40")
                )
            ),
            nowMs = 100_000L,
            candidateDynamicState = DynamicFaceState(
                mode = "heart_rate_high",
                priority = 90,
                largeText = "HR 110",
                headline = "Heart rate high",
                message = "Slow down.",
                accentColor = 0xFFFF6B35.toInt(),
                backgroundColor = 0xFF180805.toInt(),
                metricScale = 1.22f,
                evidence = listOf("HR 110")
            ),
            selectedDynamicState = DynamicFaceState(
                mode = "heart_rate_high",
                priority = 90,
                largeText = "HR 110",
                headline = "Heart rate high",
                message = "Slow down.",
                accentColor = 0xFFFF6B35.toInt(),
                backgroundColor = 0xFF180805.toInt(),
                metricScale = 1.22f,
                evidence = listOf("HR 110")
            ),
            presentationMode = "heart_rate_high"
        )

        assertTrue(json.getBoolean("agent_face_dynamic_context_eligible"))
        assertFalse(json.getBoolean("agent_face_dynamic_context_candidate"))
        assertFalse(json.getBoolean("agent_face_dynamic_context_selected"))
        assertEquals(
            "lost_to_local_heart_rate_high",
            json.getString("agent_face_dynamic_context_selection_reason")
        )
        assertEquals("lost_to_local", json.getString("agent_face_dynamic_context_selection_outcome"))
        assertEquals(10, json.getInt("agent_face_dynamic_context_priority_margin"))
        assertEquals("heart_rate_high", json.getString("agent_face_dynamic_context_competing_mode"))
        assertEquals(90, json.getInt("agent_face_dynamic_context_competing_priority"))
        assertFalse(json.getBoolean("agent_face_dynamic_context_competing_protected"))

        assertEquals(1, json.getInt("agent_face_priority_feedback_schema_version"))
        val feedbackEvents = json.getJSONArray("agent_face_priority_feedback_events")
        assertEquals(1, feedbackEvents.length())
        val dynamicEvent = feedbackEvents.getJSONObject(0)
        assertEquals("dynamic_context", dynamicEvent.getString("target"))
        assertEquals("dynamic-rain-commute", dynamicEvent.getString("feedback_key"))
        assertEquals("lost_to_local", dynamicEvent.getString("outcome"))
        assertEquals("lost_to_local_heart_rate_high", dynamicEvent.getString("reason"))
        assertEquals(json.getString("agent_face_decision_signature"), dynamicEvent.getString("decision_signature"))
        assertEquals(1, dynamicEvent.getInt("decision_signature_version"))
        assertEquals(80, dynamicEvent.getInt("effective_priority"))
        assertEquals(80, dynamicEvent.getInt("base_priority"))
        assertEquals("weather", dynamicEvent.getString("mode"))
        assertEquals(1_000L, dynamicEvent.getLong("priority_age_ms"))
        assertEquals("Weather commute", dynamicEvent.getString("priority_reason"))
        assertFalse(dynamicEvent.getBoolean("selected"))
        assertFalse(dynamicEvent.getBoolean("candidate"))
        assertEquals(10, dynamicEvent.getInt("priority_margin"))
        assertEquals(json.getInt("agent_face_dynamic_context_visible_line_count"), dynamicEvent.getInt("visible_line_count"))
        assertEquals(3, dynamicEvent.getInt("min_visible_lines"))
        assertEquals(25, dynamicEvent.getInt("min_takeover_priority"))
        assertEquals("heart_rate_high", dynamicEvent.getString("competing_mode"))
        assertEquals(90, dynamicEvent.getInt("competing_priority"))
        assertEquals("local", dynamicEvent.getString("competing_priority_source"))
        assertFalse(dynamicEvent.getBoolean("competing_protected"))
    }

    @Test
    fun writerMarksAgentDynamicContextWinsOverStressForPriorityLearning() {
        val stressAuditState = DynamicFaceState(
            mode = "stress_mixed_hrv_high",
            priority = 83,
            largeText = "HRV MIX",
            headline = "Stress signals mixed",
            message = "HRV is far below baseline.",
            accentColor = 0xFFFF8A4D.toInt(),
            backgroundColor = 0xFF1A0804.toInt(),
            metricScale = 1.15f,
            evidence = listOf("Stress 76", "HRV below baseline")
        )
        val agentCandidate = DynamicFaceState(
            mode = "agent_commute",
            priority = 100,
            largeText = "GO",
            headline = "Leave soon",
            message = "Commute window opens now.",
            accentColor = 0xFF7EC8FF.toInt(),
            backgroundColor = 0xFF03111C.toInt(),
            metricScale = 1.0f,
            evidence = listOf("Train 07:44"),
            priorityBase = 100,
            prioritySource = "agent",
            priorityReason = "Hard departure window",
            feedbackKey = "dynamic-commute-critical"
        )
        val json = JSONObject()

        AgentFaceAuditFields.putInto(
            json = json,
            payload = AgentFacePayload(
                headline = "Leave soon",
                message = "Commute window opens now.",
                updatedAtMs = 99_000L,
                dynamicContext = AgentFaceDynamicContext(
                    mode = "commute",
                    largeText = "GO",
                    headline = "Leave soon",
                    message = "Commute window opens now.",
                    priority = 100,
                    priorityReason = "Hard departure window",
                    feedbackKey = "dynamic-commute-critical",
                    evidence = listOf("Train 07:44")
                )
            ),
            nowMs = 100_000L,
            candidateDynamicState = agentCandidate,
            selectedDynamicState = agentCandidate,
            competingDynamicState = stressAuditState,
            presentationMode = "agent_commute"
        )

        assertEquals("selected", json.getString("agent_face_dynamic_context_selection_outcome"))
        assertEquals("selected", json.getString("agent_face_dynamic_context_selection_reason"))
        assertEquals(-17, json.getInt("agent_face_dynamic_context_priority_margin"))
        assertEquals("stress_mixed_hrv_high", json.getString("agent_face_dynamic_context_competing_mode"))
        assertEquals(83, json.getInt("agent_face_dynamic_context_competing_priority"))
        assertEquals("local", json.getString("agent_face_dynamic_context_competing_priority_source"))
        assertFalse(json.getBoolean("agent_face_dynamic_context_competing_protected"))

        val dynamicEvent = json.getJSONArray("agent_face_priority_feedback_events").getJSONObject(0)
        assertEquals("dynamic_context", dynamicEvent.getString("target"))
        assertEquals("selected", dynamicEvent.getString("outcome"))
        assertEquals(-17, dynamicEvent.getInt("priority_margin"))
        assertEquals("stress_mixed_hrv_high", dynamicEvent.getString("competing_mode"))
        assertEquals(83, dynamicEvent.getInt("competing_priority"))
        assertFalse(dynamicEvent.getBoolean("competing_protected"))
    }

    @Test
    fun writerExportsPreemptedOutcomeWhenVisibleMicSafetyUiHidesAgentCandidate() {
        val agentCandidate = DynamicFaceState(
            mode = "agent_weather",
            priority = 80,
            largeText = "RAIN",
            headline = "Rain by commute",
            message = "Take umbrella.",
            accentColor = 0xFF7EC8FF.toInt(),
            backgroundColor = 0xFF03111C.toInt(),
            metricScale = 1.02f,
            evidence = listOf("Leave by 07:40"),
            priorityBase = 80,
            prioritySource = "agent"
        )
        val json = JSONObject()

        AgentFaceAuditFields.putInto(
            json = json,
            payload = AgentFacePayload(
                headline = "Rain by commute",
                message = "Take umbrella.",
                updatedAtMs = 99_000L,
                dynamicContext = AgentFaceDynamicContext(
                    mode = "weather",
                    largeText = "RAIN",
                    headline = "Rain by commute",
                    message = "Take umbrella.",
                    priority = 80,
                    feedbackKey = "dynamic-weather-mic-preempt",
                    evidence = listOf("Leave by 07:40")
                )
            ),
            nowMs = 100_000L,
            candidateDynamicState = agentCandidate,
            selectedDynamicState = agentCandidate,
            presentationMode = "mic_rearm_required"
        )

        assertTrue(json.getBoolean("agent_face_dynamic_context_candidate"))
        assertFalse(json.getBoolean("agent_face_dynamic_context_selected"))
        assertEquals(
            "preempted_by_mic_rearm_required",
            json.getString("agent_face_dynamic_context_selection_reason")
        )
        assertEquals("preempted", json.getString("agent_face_dynamic_context_selection_outcome"))
        assertEquals(20, json.getInt("agent_face_dynamic_context_priority_margin"))
        assertEquals("mic_rearm_required", json.getString("agent_face_dynamic_context_competing_mode"))
        assertEquals(100, json.getInt("agent_face_dynamic_context_competing_priority"))
        assertEquals("safety", json.getString("agent_face_dynamic_context_competing_priority_source"))
        assertTrue(json.getBoolean("agent_face_dynamic_context_competing_protected"))

        val dynamicEvent = json.getJSONArray("agent_face_priority_feedback_events").getJSONObject(0)
        assertEquals("dynamic_context", dynamicEvent.getString("target"))
        assertEquals("dynamic-weather-mic-preempt", dynamicEvent.getString("feedback_key"))
        assertEquals("preempted", dynamicEvent.getString("outcome"))
        assertEquals("preempted_by_mic_rearm_required", dynamicEvent.getString("reason"))
        assertEquals(20, dynamicEvent.getInt("priority_margin"))
        assertEquals("mic_rearm_required", dynamicEvent.getString("competing_mode"))
        assertEquals(100, dynamicEvent.getInt("competing_priority"))
        assertEquals("safety", dynamicEvent.getString("competing_priority_source"))
        assertTrue(dynamicEvent.getBoolean("competing_protected"))
    }

    @Test
    fun writerKeepsAgentSelectedWhenLegacyUploadBacklogModeIsPresent() {
        val agentCandidate = DynamicFaceState(
            mode = "agent_weather",
            priority = 80,
            largeText = "RAIN",
            headline = "Rain by commute",
            message = "Take umbrella.",
            accentColor = 0xFF7EC8FF.toInt(),
            backgroundColor = 0xFF03111C.toInt(),
            metricScale = 1.02f,
            evidence = listOf("Leave by 07:40"),
            priorityBase = 80,
            prioritySource = "agent"
        )
        val json = JSONObject()

        AgentFaceAuditFields.putInto(
            json = json,
            payload = AgentFacePayload(
                headline = "Rain by commute",
                message = "Take umbrella.",
                updatedAtMs = 99_000L,
                dynamicContext = AgentFaceDynamicContext(
                    mode = "weather",
                    largeText = "RAIN",
                    headline = "Rain by commute",
                    message = "Take umbrella.",
                    priority = 80,
                    feedbackKey = "dynamic-weather-upload-audit-only",
                    evidence = listOf("Leave by 07:40")
                )
            ),
            nowMs = 100_000L,
            candidateDynamicState = agentCandidate,
            selectedDynamicState = agentCandidate,
            presentationMode = "upload_backlog"
        )

        assertTrue(json.getBoolean("agent_face_dynamic_context_candidate"))
        assertTrue(json.getBoolean("agent_face_dynamic_context_selected"))
        assertEquals("selected", json.getString("agent_face_dynamic_context_selection_reason"))
        assertEquals("selected", json.getString("agent_face_dynamic_context_selection_outcome"))
        assertEquals(0, json.getInt("agent_face_dynamic_context_priority_margin"))
        assertFalse(json.has("agent_face_dynamic_context_competing_mode"))
        assertFalse(json.has("agent_face_dynamic_context_competing_priority"))
        assertFalse(json.has("agent_face_dynamic_context_competing_priority_source"))
        assertFalse(json.has("agent_face_dynamic_context_competing_protected"))

        val dynamicEvent = json.getJSONArray("agent_face_priority_feedback_events").getJSONObject(0)
        assertEquals("dynamic_context", dynamicEvent.getString("target"))
        assertEquals("dynamic-weather-upload-audit-only", dynamicEvent.getString("feedback_key"))
        assertEquals("selected", dynamicEvent.getString("outcome"))
        assertEquals("selected", dynamicEvent.getString("reason"))
        assertEquals(0, dynamicEvent.getInt("priority_margin"))
        assertFalse(dynamicEvent.has("competing_mode"))
        assertFalse(dynamicEvent.has("competing_priority"))
        assertFalse(dynamicEvent.has("competing_priority_source"))
        assertFalse(dynamicEvent.has("competing_protected"))
    }

    @Test
    fun writerExportsDerivedVisibleDriveLinesWhenExplicitLinesAreShort() {
        val json = JSONObject()

        AgentFaceAuditFields.putInto(
            json = json,
            payload = AgentFacePayload(
                headline = "Work stack",
                message = "Open the draft first.",
                watchFaceLines = listOf("Leave in ten", "Take umbrella"),
                items = listOf(AgentFaceItem("Next review 07:42", "calendar"))
            ),
            nowMs = 100_000L
        )

        assertEquals(
            listOf("Leave in ten", "Take umbrella"),
            json.getJSONArray("agent_face_watchface_lines").toStringList()
        )
        assertEquals(
            listOf("Leave in ten", "Take umbrella", "Work stack", "Open the draft first."),
            json.getJSONArray("agent_face_visible_watchface_lines").toStringList()
        )
        assertEquals(4, json.getInt("agent_face_visible_watchface_line_count"))
    }

    @Test
    fun writerExportsWrappedVisibleDriveLinesFromSingleLongWatchfaceString() {
        val json = JSONObject()

        AgentFaceAuditFields.putInto(
            json = json,
            payload = AgentFacePayload(
                headline = "",
                message = "",
                watchFaceLines = listOf(
                    "Leave in ten because rain starts near departure and the train boards at zero seven forty two take umbrella before stepping outside"
                )
            ),
            nowMs = 100_000L
        )

        assertEquals(
            listOf(
                "Leave in ten because rain starts near departure and the train boards at zero seven forty two take umbrella before stepping outside"
            ),
            json.getJSONArray("agent_face_watchface_lines").toStringList()
        )
        assertEquals(
            listOf(
                "Leave in ten because rain starts",
                "near departure and the train",
                "boards at zero seven forty two",
                "take umbrella before stepping"
            ),
            json.getJSONArray("agent_face_visible_watchface_lines").toStringList()
        )
        assertEquals(4, json.getInt("agent_face_visible_watchface_line_count"))
    }

    @Test
    fun writerDoesNotCountCaseOnlyDuplicatesAsVisibleDriveLines() {
        val json = JSONObject()

        AgentFaceAuditFields.putInto(
            json = json,
            payload = AgentFacePayload(
                headline = "",
                message = "",
                watchFaceLines = listOf("Rain near commute", "rain near commute", "Take umbrella")
            ),
            nowMs = 100_000L
        )

        assertEquals(
            listOf("Rain near commute", "rain near commute", "Take umbrella"),
            json.getJSONArray("agent_face_watchface_lines").toStringList()
        )
        assertFalse(json.has("agent_face_visible_watchface_lines"))
        assertFalse(json.has("agent_face_visible_watchface_line_count"))
    }

    @Test
    fun writerDoesNotInventVisibleLinesWhenDriveContentIsTooShort() {
        val json = JSONObject()

        AgentFaceAuditFields.putInto(
            json = json,
            payload = AgentFacePayload(
                headline = "Focus",
                message = "One thing."
            ),
            nowMs = 100_000L
        )

        assertFalse(json.has("agent_face_visible_watchface_lines"))
        assertFalse(json.has("agent_face_visible_watchface_line_count"))
    }

    @Test
    fun decisionSignatureTracksRejectedDynamicContextPriorityWithoutClockChurn() {
        val lowPriorityPayload = prioritySignaturePayload(priority = 10, feedbackKey = "low")
        val higherPriorityPayload = prioritySignaturePayload(priority = 20, feedbackKey = "higher")

        val lowSignature = AgentFaceAuditFields.decisionSignature(
            payload = lowPriorityPayload,
            nowMs = 100_000L,
            presentationMode = "agent_drive"
        )
        val lowSignatureOneSecondLater = AgentFaceAuditFields.decisionSignature(
            payload = lowPriorityPayload,
            nowMs = 101_000L,
            presentationMode = "agent_drive"
        )
        val higherSignature = AgentFaceAuditFields.decisionSignature(
            payload = higherPriorityPayload,
            nowMs = 100_000L,
            presentationMode = "agent_drive"
        )

        assertEquals(lowSignature, lowSignatureOneSecondLater)
        assertTrue(lowSignature.contains("agent_face_dynamic_context_selection_reason=priority_below_takeover_threshold"))
        assertTrue(lowSignature.contains("agent_face_dynamic_context_effective_priority=10"))
        assertTrue(higherSignature.contains("agent_face_dynamic_context_effective_priority=20"))
        assertTrue(lowSignature != higherSignature)
    }

    @Test
    fun decisionSignatureTracksRootFeedbackKeyWithoutVisibleCopyChange() {
        val payload = AgentFacePayload(
            headline = "Bring umbrella",
            message = "Rain starts near commute.",
            priority = "80",
            priorityReason = "Rain overlaps commute",
            feedbackKey = "root-weather-first",
            updatedAtMs = 99_000L,
            watchFaceLines = listOf("Bring umbrella", "Rain starts soon", "Leave by 07:40")
        )

        val firstSignature = AgentFaceAuditFields.decisionSignature(
            payload = payload,
            nowMs = 100_000L,
            presentationMode = "agent_drive"
        )
        val secondSignature = AgentFaceAuditFields.decisionSignature(
            payload = payload.copy(feedbackKey = "root-weather-second"),
            nowMs = 100_000L,
            presentationMode = "agent_drive"
        )

        assertTrue(firstSignature.contains("agent_face_feedback_key=root-weather-first"))
        assertTrue(secondSignature.contains("agent_face_feedback_key=root-weather-second"))
        assertTrue(firstSignature != secondSignature)
    }

    @Test
    fun decisionSignatureTracksDynamicFeedbackKeyWithoutVisibleCopyChange() {
        val context = AgentFaceDynamicContext(
            mode = "weather",
            largeText = "RAIN",
            headline = "Bring umbrella",
            message = "Rain starts near commute.",
            priority = 80,
            priorityReason = "Rain overlaps commute",
            feedbackKey = "dynamic-weather-first",
            watchFaceLines = listOf("RAIN", "Rain starts soon", "Take umbrella", "Leave 07:40")
        )
        val payload = AgentFacePayload(
            headline = "Bring umbrella",
            message = "Rain starts near commute.",
            updatedAtMs = 99_000L,
            dynamicContext = context
        )

        val firstSignature = AgentFaceAuditFields.decisionSignature(
            payload = payload,
            nowMs = 100_000L,
            presentationMode = "agent_drive"
        )
        val secondSignature = AgentFaceAuditFields.decisionSignature(
            payload = payload.copy(dynamicContext = context.copy(feedbackKey = "dynamic-weather-second")),
            nowMs = 100_000L,
            presentationMode = "agent_drive"
        )

        assertTrue(firstSignature.contains("agent_face_dynamic_context_feedback_key=dynamic-weather-first"))
        assertTrue(secondSignature.contains("agent_face_dynamic_context_feedback_key=dynamic-weather-second"))
        assertTrue(firstSignature != secondSignature)
    }

    @Test
    fun decisionSignatureTracksDriveCyclingZoneTwoTarget() {
        val payload = AgentFacePayload(
            headline = "Focus",
            message = "Ride later.",
            priority = "80",
            updatedAtMs = 99_000L,
            watchFaceLines = listOf("Focus", "Ride later", "Keep it steady"),
            cyclingZoneTarget = CyclingZoneTarget(lowBpm = 125, highBpm = 145)
        )

        val json = JSONObject()
        AgentFaceAuditFields.putInto(
            json = json,
            payload = payload,
            nowMs = 100_000L,
            presentationMode = "agent_drive"
        )
        val customSignature = json.getString("agent_face_decision_signature")
        val defaultSignature = AgentFaceAuditFields.decisionSignature(
            payload = payload.copy(cyclingZoneTarget = null),
            nowMs = 100_000L,
            presentationMode = "agent_drive"
        )

        assertEquals(125, json.getInt("agent_face_cycling_zone_2_low_bpm"))
        assertEquals(145, json.getInt("agent_face_cycling_zone_2_high_bpm"))
        assertTrue(customSignature.contains("agent_face_cycling_zone_2_low_bpm=125"))
        assertTrue(customSignature.contains("agent_face_cycling_zone_2_high_bpm=145"))
        assertTrue(customSignature != defaultSignature)
    }

    private fun prioritySignaturePayload(priority: Int, feedbackKey: String): AgentFacePayload {
        return AgentFacePayload(
            headline = "Bring umbrella",
            message = "Rain starts near commute.",
            updatedAtMs = 99_000L,
            watchFaceLines = listOf("Bring umbrella", "Rain starts soon", "Leave by 07:40"),
            dynamicContext = AgentFaceDynamicContext(
                mode = "weather",
                largeText = "RAIN",
                headline = "Bring umbrella",
                message = "Rain starts near commute.",
                priority = priority,
                priorityReason = "Matrix priority $priority",
                feedbackKey = feedbackKey,
                watchFaceLines = listOf("Bring umbrella", "Rain starts soon", "Leave by 07:40")
            )
        )
    }

    private fun freshnessCapDynamicPayload(priorityFreshForMs: Long): AgentFacePayload {
        return AgentFacePayload(
            headline = "Rain soon",
            message = "Take umbrella before leaving.",
            priority = "normal",
            updatedAtMs = 99_000L,
            watchFaceLines = listOf("Rain soon", "Take umbrella", "Leave early"),
            dynamicContext = AgentFaceDynamicContext(
                mode = "weather",
                largeText = "RAIN",
                headline = "Rain soon",
                message = "Take umbrella before leaving.",
                priority = 90,
                priorityFreshForMs = priorityFreshForMs,
                watchFaceLines = listOf("RAIN", "Take umbrella", "Leave early")
            )
        )
    }

    private fun feedbackEvent(events: JSONArray, target: String): JSONObject {
        for (index in 0 until events.length()) {
            val event = events.getJSONObject(index)
            if (event.optString("target") == target) return event
        }
        throw AssertionError("Missing feedback event for $target: $events")
    }

    private fun JSONArray.toStringList(): List<String> =
        (0 until length()).map { index -> getString(index) }
}
