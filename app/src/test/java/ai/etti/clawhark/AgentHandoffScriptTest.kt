package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AgentHandoffScriptTest {
    @Test
    fun jsonHandoffGivesAgentOutputContractAndExecutorEvidence() {
        val feedback = writeJson("feedback", feedbackPacket())
        val matrix = writeJson("matrix", matrix())
        val dashboard = writeJson("dashboard", dashboard())
        try {
            val run = runHandoff(
                feedback,
                "--matrix-json", matrix.absolutePath,
                "--dashboard-json", dashboard.absolutePath,
                "--format", "json",
                "--max-actions", "2"
            )

            assertEquals(run.output, 0, run.exitCode)
            val handoff = JSONObject(run.output)
            assertEquals(1, handoff.getInt("schema_version"))
            assertEquals("agent_face_planning_handoff", handoff.getString("role"))
            assertEquals("agent", handoff.getString("target"))
            assertEquals("Agent", handoff.getString("decision_authority"))
            assertEquals("executor_only", handoff.getString("watch_role"))

            val output = handoff.getJSONObject("output_contract")
            assertEquals("ClawHark/agent_face.json", output.getString("drive_path"))
            assertTrue(output.getString("validate_with").contains("agent_payload_contract.py"))
            val mustInclude = output.getJSONArray("must_include").join("\n")
            assertTrue(mustInclude.contains("decision_authority=Agent"))
            assertTrue(mustInclude.contains("payload_schema_version=1"))
            assertTrue(mustInclude.contains("decision_id"))
            assertTrue(mustInclude.contains("decision_epoch_ms"))
            assertTrue(mustInclude.contains("expires_at_ms"))
            assertTrue(mustInclude.contains("payload_fingerprint"))
            assertTrue(mustInclude.contains("priority_reason"))
            assertTrue(mustInclude.contains("watchface_lines"))
            assertTrue(mustInclude.contains("standing_directives"))
            assertEquals(1, output.getJSONObject("integrity").getInt("payload_schema_version"))
            assertTrue(output.getJSONObject("integrity").getInt("preferred_ttl_ms") > 0)
            assertEquals(4, output.getJSONObject("watchface_lines").getInt("preferred_lines"))
            assertTrue(output.getJSONObject("background_images").getBoolean("never_bundle_in_app"))
            assertTrue(
                output.getJSONObject("standing_directives")
                    .getJSONArray("required_names")
                    .join("\n")
                    .contains("battery_16h")
            )
            assertTrue(
                output.getJSONObject("standing_directives")
                    .getJSONArray("required_feedback_keys")
                    .join("\n")
                    .contains("directive-battery-16h")
            )
            val batteryRequiredSignals = output.getJSONObject("standing_directives")
                .getJSONObject("required_signals_by_name")
                .getJSONArray("battery_16h")
                .join("\n")
            assertTrue(batteryRequiredSignals.contains("adaptive_battery_plan"))
            assertTrue(batteryRequiredSignals.contains("mic_governor_preserved"))
            assertTrue(batteryRequiredSignals.contains("mic_runtime_proven"))
            assertTrue(
                output.getJSONObject("standing_directives")
                    .getJSONArray("watch_reports")
                    .join("\n")
                    .contains("standing_directive_required_signals")
            )
            val cycle = handoff.getJSONObject("agent_regular_planning_cycle")
            assertEquals("agent_regular_planning_cycle", cycle.getString("role"))
            assertEquals("Agent", cycle.getString("decision_authority"))
            assertTrue(cycle.getBoolean("agent_is_not_just_in_time"))
            assertTrue(cycle.getBoolean("watch_jit_overlay_limited"))
            assertEquals(
                "regular_drive_payload_updates",
                cycle.getJSONObject("cadence").getString("planning_mode")
            )
            assertTrue(
                cycle.getJSONArray("agent_uses_inputs")
                    .join("\n")
                    .contains("watchface_decision_trace_summary")
            )
            assertTrue(
                cycle.getJSONArray("watch_reports_for_next_cycle")
                    .join("\n")
                    .contains("drive_control_plane_integrity")
            )
            assertTrue(
                cycle.getJSONArray("watch_must_not_between_cycles")
                    .join("\n")
                    .contains("stop_or_duty_cycle_microphone")
            )

            assertEquals(
                "clawhark_agent_face_priority_contract",
                handoff.getJSONObject("priority_contract").getString("schema")
            )
            val authorityPack = handoff.getJSONObject("agent_decision_authority_pack")
            assertEquals("agent_decision_authority_pack", authorityPack.getString("role"))
            assertEquals("agent", authorityPack.getString("target"))
            assertEquals("Agent", authorityPack.getString("decision_authority"))
            assertEquals("executor_only", authorityPack.getString("watch_role"))
            assertEquals("boss_employee", authorityPack.getString("relationship"))
            assertTrue(authorityPack.getJSONArray("agent_decides").join("\n").contains("primary_watchface_copy"))
            assertTrue(authorityPack.getJSONArray("watch_executes").join("\n").contains("drive_agent_face_payload"))
            assertTrue(authorityPack.getJSONArray("watch_may_overlay_only").join("\n").contains("cycling_zone_2"))
            assertTrue(authorityPack.getJSONArray("watch_must_not").join("\n").contains("stop_or_duty_cycle_microphone"))
            assertTrue(
                authorityPack.getJSONObject("output_payload_contract")
                    .getJSONArray("required_fields")
                    .join("\n")
                    .contains("standing_directives")
            )
            assertTrue(
                authorityPack.getJSONObject("feedback_contract")
                    .getJSONArray("learn_from")
                    .join("\n")
                    .contains("priority_margin")
            )
            val skillPack = handoff.getJSONObject("agent_skill_pack")
            assertEquals("agent_skill_pack", skillPack.getString("role"))
            assertEquals("Agent", skillPack.getString("decision_authority"))
            assertEquals("executor_only", skillPack.getString("watch_role"))
            assertEquals("boss_employee", skillPack.getString("relationship"))
            assertEquals("executor_of_agent_decisions", skillPack.getString("app_role"))
            assertEquals(6, skillPack.getJSONArray("skills").length())
            assertTrue(
                skillPack.getJSONArray("scope_items_required")
                    .join("\n")
                    .contains("item_2_always_on_microphone")
            )
            assertTrue(
                skillPack.getJSONArray("scope_items_required")
                    .join("\n")
                    .contains("item_8_agent_feedback_loop")
            )
            val skillText = skillPack.getJSONArray("skills").join("\n")
            assertTrue(skillText.contains("evidence_triage"))
            assertTrue(skillText.contains("physiology_and_stress_interpreter"))
            assertTrue(skillText.contains("battery_survival_planner"))
            assertTrue(skillText.contains("mic_governor_preserved"))
            assertTrue(skillText.contains("runtime_mic_capture_requirement"))
            assertTrue(skillText.contains("movement_cycling_zone2_coach"))
            assertTrue(skillText.contains("drive_payload_composer"))
            assertTrue(skillText.contains("multi_watch_capability_router"))
            assertTrue(skillText.contains("item_5_drive_sync_manifest"))
            assertTrue(skillText.contains("item_7_movement_cycling_modes"))
            assertTrue(skillText.contains("stop_or_duty_cycle_microphone"))
            assertFalseEmpty(handoff.getJSONArray("hard_rules"))
            assertEquals(2, handoff.getJSONArray("recommended_actions_for_agent").length())
            assertEquals(false, handoff.getJSONObject("multi_watch_matrix").getBoolean("overall_ready"))

            val brief = handoff.getJSONObject("agent_decision_brief")
            assertEquals("agent_decision_brief", brief.getString("role"))
            assertEquals("Agent", brief.getString("decision_authority"))
            assertEquals("executor_only", brief.getString("watch_role"))
            assertTrue(brief.getString("relationship").contains("boss"))
            val planning = brief.getJSONObject("planning_inputs")
            assertTrue(planning.getBoolean("intelligence_dashboard_present"))
            assertTrue(planning.getBoolean("dashboard_ready_for_planning"))
            assertEquals("warn", planning.getString("dashboard_status"))
            assertTrue(
                brief.getJSONObject("regular_planning_cycle")
                    .getJSONArray("watch_executes_each_cycle")
                    .join("\n")
                    .contains("emit_watchface_decision_trace")
            )
            val boundary = brief.getJSONObject("decision_boundary")
            assertTrue(boundary.getJSONArray("agent_decides").join("\n").contains("primary_watchface_copy"))
            assertTrue(boundary.getJSONArray("watch_executes").join("\n").contains("drive_agent_face_payload"))
            assertTrue(boundary.getJSONArray("watch_may_overlay_only").join("\n").contains("cycling_zone_2"))
            assertTrue(boundary.getJSONArray("watch_must_not").join("\n").contains("stop_or_duty_cycle_microphone"))
            assertTrue(
                brief.getJSONArray("next_payload_focus")
                    .join("\n")
                    .contains("run_field_protocol_cycling_zone2_phase_and_collect_false_positive_evidence")
            )
            val situation = brief.getJSONArray("watch_situation").getJSONObject(0)
            assertEquals("watch5", situation.getString("label"))
            assertEquals("mature", situation.getJSONObject("physiology").getString("baseline_maturity"))
            assertEquals(4, situation.getJSONObject("physiology").getInt("accepted_hrv_rows"))
            assertTrue(situation.getJSONObject("cycling").getBoolean("zone2_runtime_proven"))
            assertTrue(situation.getJSONObject("battery").getBoolean("mic_governor_preserved"))
            assertTrue(situation.getJSONObject("battery").getBoolean("mic_runtime_proven"))
            assertTrue(
                situation.getJSONObject("drive_control_plane")
                    .getJSONObject("standing_directive_feedback_keys")
                    .has("directive-drive-control-plane-integrity")
            )
            assertTrue(
                situation.getJSONObject("drive_control_plane")
                    .getJSONObject("standing_directive_required_signals")
                    .has("accepted_hrv_or_capability_gap")
            )
            val briefGuidance = brief.getJSONObject("drive_payload_guidance")
            assertEquals("Drive", briefGuidance.getString("control_plane"))
            assertEquals(
                "execute_agent_with_jit_overlay_and_safety_feedback",
                briefGuidance.getString("executor_boundary")
            )
            assertTrue(briefGuidance.getJSONArray("required_payload_fields").join("\n").contains("feedback_key"))
            assertTrue(briefGuidance.getJSONArray("required_payload_fields").join("\n").contains("standing_directives"))
            assertEquals(4, briefGuidance.getJSONObject("watchface_lines").getInt("preferred_lines"))
            assertTrue(briefGuidance.getJSONObject("background_images").getBoolean("never_bundle_in_app"))
            assertTrue(
                briefGuidance.getJSONObject("standing_directives")
                    .getJSONArray("required_names")
                    .join("\n")
                    .contains("drive_control_plane_integrity")
            )
            assertTrue(
                briefGuidance.getJSONObject("standing_directives")
                    .getJSONArray("required_feedback_keys")
                    .join("\n")
                    .contains("directive-drive-control-plane-integrity")
            )
            assertTrue(
                briefGuidance.getJSONObject("standing_directives")
                    .getJSONObject("required_signals_by_name")
                    .getJSONArray("drive_control_plane_integrity")
                    .join("\n")
                    .contains("payload_fingerprint_verified")
            )
        } finally {
            feedback.delete()
            matrix.delete()
            dashboard.delete()
        }
    }

    @Test
    fun markdownHandoffIsReadableForAgent() {
        val feedback = writeJson("feedback", feedbackPacket())
        try {
            val run = runHandoff(feedback, "--format", "markdown")

            assertEquals(run.output, 0, run.exitCode)
            assertTrue(run.output.contains("Agent decides what to show"))
            assertTrue(run.output.contains("ClawHark/agent_face.json"))
            assertTrue(run.output.contains("payload_fingerprint"))
            assertTrue(run.output.contains("watchface_lines"))
            assertTrue(run.output.contains("standing_directives"))
            assertTrue(run.output.contains("Microphone: proven"))
        } finally {
            feedback.delete()
        }
    }

    private fun runHandoff(feedback: File, vararg args: String): RunResult {
        val script = File("../skills/clawhark-watch/scripts/agent_handoff.py").absoluteFile
        val run = ScriptProcessRunner.run(
            description = "Agent handoff script",
            timeoutSeconds = 10,
            command = listOf("python3", script.path, feedback.absolutePath) + args.toList()
        )
        return RunResult(run.exitCode, run.output)
    }

    private fun writeJson(label: String, json: JSONObject): File {
        val file = Files.createTempFile("agent-handoff-$label", ".json").toFile()
        file.writeText(json.toString())
        return file
    }

    private fun feedbackPacket(): JSONObject {
        return JSONObject()
            .put("readiness", JSONObject().put("status", "ready").put("all_day_ready", true))
            .put(
                "capabilities",
                JSONObject()
                    .put("microphone", JSONObject().put("status", "proven"))
                    .put("hrv", JSONObject().put("status", "proven"))
                    .put("drive", JSONObject().put("status", "connected"))
            )
            .put("battery", JSONObject().put("meets_16h_target", true))
            .put("feedback_loop", JSONObject().put("priority_feedback_events", 8))
            .put(
                "recommended_actions",
                JSONArray()
                    .put("watch5_hrv_proven: use RMSSD/IBI stress evidence.")
                    .put("selection_worked: keep this priority.")
                    .put("extra_action: lower priority later.")
            )
    }

    private fun matrix(): JSONObject {
        return JSONObject()
            .put("overall_ready", false)
            .put("families_present", JSONArray().put("samsung_watch5_pro"))
            .put("missing_required_families", JSONArray().put("pixel_watch"))
            .put("failed_watches", JSONArray().put("watch5"))
            .put(
                "watches",
                JSONArray().put(
                    JSONObject()
                        .put("label", "watch5")
                        .put("family", "samsung_watch5_pro")
                        .put("ready", false)
                        .put(
                            "checks",
                            JSONArray()
                                .put(JSONObject().put("name", "mic_always_on").put("status", "pass"))
                                .put(JSONObject().put("name", "drive_manifest_integrity").put("status", "fail"))
                                .put(JSONObject().put("name", "movement_to_ability").put("status", "warn"))
                        )
                )
            )
    }

    private fun dashboard(): JSONObject {
        return JSONObject()
            .put("role", "agent_intelligence_dashboard")
            .put("overall_status", "warn")
            .put("overall_ready_for_agent_planning", true)
            .put("primary_watch", "watch5")
            .put(
                "item_reports",
                JSONArray().put(
                    JSONObject()
                        .put("id", "item_6_stronger_cycling_detection")
                        .put("title", "Stronger cycling and Zone 2 detection")
                        .put("status", "warn")
                        .put("detail", "Cycling detection needs more field proof.")
                )
            )
            .put(
                "recommended_agent_actions",
                JSONArray().put(
                    JSONObject()
                        .put("source_item", "item_6_stronger_cycling_detection")
                        .put("priority", "medium")
                        .put("target", "agent")
                        .put(
                            "action",
                            "run_field_protocol_cycling_zone2_phase_and_collect_false_positive_evidence"
                        )
                )
            )
            .put(
                "drive_payload_guidance",
                JSONObject()
                    .put("drive_path", "ClawHark/agent_face.json")
                    .put("decision_authority", "Agent")
                    .put("watch_role", "executor_only")
                    .put("recommended_payload_focus", JSONArray().put("zone2"))
            )
            .put(
                "watches",
                JSONArray().put(
                    JSONObject()
                        .put("label", "watch5")
                        .put("family", "samsung_watch5_pro")
                        .put("ready", true)
                        .put("sensor_quality", JSONObject().put("scores", JSONObject().put("hrv", 100)))
                        .put("data_completeness", JSONObject().put("missing_required_signals", JSONArray()))
                        .put(
                            "physiology",
                            JSONObject()
                                .put("status", "pass")
                                .put("baseline_maturity", "mature")
                                .put("baseline_maturity_score", 100)
                                .put("calibration_state", "ready_for_agent_planning")
                                .put("accepted_hrv_rows", 4)
                                .put("hrv_scored_component_rows", 32)
                                .put("eda_context", JSONObject().put("status", "observed"))
                                .put("sleep_recovery_context", JSONObject().put("status", "recovery_observed"))
                                .put("movement_context", JSONObject().put("rows", 16))
                        )
                        .put(
                            "cycling",
                            JSONObject()
                                .put("zone2_runtime_proven", true)
                                .put("false_positive_risk", "low")
                                .put("trusted_cycling_rows", 4)
                                .put("evidence_channels", JSONObject().put("exercise", 2))
                                .put("stress_exercise_blocked_rows", 2)
                        )
                        .put(
                            "battery_energy",
                            JSONObject()
                        .put("status", "pass")
                        .put("target_runtime_hours", 16.0)
                        .put("projected_runtime_hours", 24.0)
                        .put("pressure", "normal")
                        .put("mic_governor_preserved", true)
                        .put("mic_runtime_proven", true)
                        .put("mic_runtime_blockers", JSONArray())
                        .put("mic_preserved", true)
                )
                        .put(
                            "drive_control_plane",
                            JSONObject()
                                .put("status", "pass")
                                .put("agent_face_control_plane_verified_true", 8)
                                .put("payload_fingerprint_verified_true", 8)
                                .put(
                                    "standing_directive_feedback_keys",
                                    JSONObject()
                                        .put("directive-drive-control-plane-integrity", 8)
                                        .put("directive-battery-16h", 8)
                                )
                                .put(
                                    "standing_directive_required_signals",
                                    JSONObject()
                                        .put("accepted_hrv_or_capability_gap", 8)
                                        .put("payload_fingerprint_verified", 8)
                                )
                                .put("background_or_agent_face_evidence", true)
                        )
                )
            )
    }

    private fun assertFalseEmpty(array: JSONArray) {
        assertTrue(array.length() > 0)
    }

    private data class RunResult(
        val exitCode: Int,
        val output: String
    )
}
