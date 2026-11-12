package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

class AgentExportPipelineScriptTest {
    @Test
    fun pipelineWritesSummariesFeedbackMatrixAndHandoff() {
        val root = Files.createTempDirectory("agent-export-pipeline").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val fieldProtocol = writeFieldProtocol(root)
        val outputDir = File(root, "out")
        try {
            val run = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--field-protocol", fieldProtocol.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(run.output, 0, run.exitCode)
            val manifest = JSONObject(run.output)
            assertEquals("agent_export_pipeline_manifest", manifest.getString("role"))
            assertTrue(manifest.getBoolean("overall_ready"))
            assertTrue(manifest.getBoolean("matrix_overall_ready"))
            assertTrue(manifest.getBoolean("agent_intelligence_dashboard_ready"))
            assertTrue(manifest.getBoolean("agent_battery_simulation_ready"))
            assertEquals("pass", manifest.getString("agent_battery_simulation_status"))
            assertEquals("warn", manifest.getString("agent_intelligence_dashboard_status"))
            assertTrue(!manifest.getBoolean("completion_overall_complete"))
            assertEquals("watch5", manifest.getString("primary_watch"))

            val matrix = JSONObject(File(outputDir, "multi_watch_readiness.json").readText())
            assertTrue(matrix.getBoolean("overall_ready"))
            assertEquals(2, matrix.getJSONArray("watches").length())

            val handoff = JSONObject(File(outputDir, "agent_handoff.json").readText())
            assertEquals("agent_face_planning_handoff", handoff.getString("role"))
            assertEquals("ClawHark/agent_face.json", handoff.getJSONObject("output_contract").getString("drive_path"))
            assertTrue(
                handoff.getJSONObject("output_contract")
                    .getJSONArray("must_include")
                    .join("\n")
                    .contains("payload_fingerprint")
            )
            val decisionBrief = handoff.getJSONObject("agent_decision_brief")
            assertEquals("agent_decision_brief", decisionBrief.getString("role"))
            assertTrue(
                handoff.getJSONObject("agent_regular_planning_cycle")
                    .getJSONArray("agent_uses_inputs")
                    .join("\n")
                    .contains("watchface_decision_trace_summary")
            )
            assertTrue(
                handoff.getJSONObject("agent_skill_pack")
                    .getJSONArray("skill_ids_required")
                    .join("\n")
                    .contains("drive_payload_composer")
            )
            assertTrue(decisionBrief.getJSONObject("planning_inputs").getBoolean("intelligence_dashboard_present"))
            assertEquals("warn", decisionBrief.getJSONObject("planning_inputs").getString("dashboard_status"))
            assertTrue(
                decisionBrief.getJSONObject("regular_planning_cycle")
                    .getJSONArray("watch_must_not_between_cycles")
                    .join("\n")
                    .contains("stop_or_duty_cycle_microphone")
            )
            assertTrue(
                decisionBrief.getJSONObject("decision_boundary")
                    .getJSONArray("agent_decides")
                    .join("\n")
                    .contains("primary_watchface_copy")
            )
            assertTrue(decisionBrief.getJSONArray("watch_situation").join("\n").contains("accepted_hrv_rows"))
            val briefGuidance = decisionBrief.getJSONObject("drive_payload_guidance")
            assertEquals("Drive", briefGuidance.getString("control_plane"))
            assertEquals(
                "execute_agent_with_jit_overlay_and_safety_feedback",
                briefGuidance.getString("executor_boundary")
            )
            assertTrue(briefGuidance.getJSONArray("required_payload_fields").join("\n").contains("priority_reason"))
            assertTrue(
                briefGuidance.getJSONObject("standing_directives")
                    .getJSONArray("required_feedback_keys")
                    .join("\n")
                    .contains("directive-sensor-quality-and-stress")
            )
            assertTrue(
                briefGuidance.getJSONObject("standing_directives")
                    .getJSONObject("required_signals_by_name")
                    .getJSONArray("sensor_quality_and_stress")
                    .join("\n")
                    .contains("stress_component_weights")
            )
            val nextRuntimeForWorkOrder = JSONObject(File(outputDir, "agent_next_runtime_evidence.json").readText())
            val handoffWorkOrder = handoff.getJSONObject("agent_work_order")
            val nextRuntimeWorkOrder = nextRuntimeForWorkOrder.getJSONObject("agent_work_order")
            val handoffSkillExecutionPlan = handoff.getJSONObject("agent_skill_execution_plan")
            val nextRuntimeSkillExecutionPlanForHandoff = nextRuntimeForWorkOrder
                .getJSONObject("agent_skill_execution_plan")
            assertEquals("agent_regular_cycle_work_order", handoffWorkOrder.getString("role"))
            assertEquals("Agent", handoffWorkOrder.getString("decision_authority"))
            assertEquals("executor_only", handoffWorkOrder.getString("watch_role"))
            assertEquals("Drive", handoffWorkOrder.getString("control_plane"))
            assertEquals(
                nextRuntimeWorkOrder.getInt("action_task_count"),
                handoffWorkOrder.getInt("action_task_count")
            )
            assertEquals(
                nextRuntimeWorkOrder.getJSONArray("action_tasks").length(),
                handoffWorkOrder.getJSONArray("action_tasks").length()
            )
            assertEquals(
                nextRuntimeWorkOrder.getInt("selected_item_skill_queue_count"),
                handoffWorkOrder.getInt("selected_item_skill_queue_count")
            )
            assertTrue(
                handoffWorkOrder.getJSONObject("selected_item_skill_queues")
                    .getInt("queue_count") > 0
            )
            assertEquals(
                "Drive",
                handoffWorkOrder.getJSONObject("regular_cycle_contract").getString("output_control_plane")
            )
            assertTrue(
                handoffWorkOrder.getJSONObject("regular_cycle_contract")
                    .getJSONArray("skill_ids")
                    .join("\n")
                    .contains("evidence_triage")
            )
            assertTrue(
                handoffWorkOrder.getJSONObject("regular_cycle_contract")
                    .getJSONArray("directive_feedback_keys")
                    .join("\n")
                    .contains("directive-drive-control-plane-integrity")
            )
            val firstTaskRoute = handoffWorkOrder.getJSONArray("action_tasks")
                .getJSONObject(0)
                .getJSONObject("agent_skill_route")
            assertEquals("Agent", firstTaskRoute.getString("decision_authority"))
            assertEquals("executor_only", firstTaskRoute.getString("watch_role"))
            assertTrue(firstTaskRoute.getJSONArray("skill_ids").length() > 0)
            assertTrue(firstTaskRoute.getJSONArray("scope_items").length() > 0)
            assertTrue(firstTaskRoute.getJSONArray("directive_feedback_keys").join("\n").contains("directive-"))
            assertEquals(
                handoffWorkOrder.getJSONObject("regular_cycle_contract").getJSONArray("skill_ids").length(),
                handoffWorkOrder.getInt("skill_route_count")
            )
            assertEquals(
                handoffWorkOrder.getInt("skill_route_count"),
                handoffWorkOrder.getJSONArray("agent_skill_routes").length()
            )
            assertEquals(
                nextRuntimeSkillExecutionPlanForHandoff.getString("role"),
                handoffSkillExecutionPlan.getString("role")
            )
            assertEquals(
                nextRuntimeSkillExecutionPlanForHandoff.getJSONArray("skill_ids").toStringList().sorted(),
                handoffSkillExecutionPlan.getJSONArray("skill_ids").toStringList().sorted()
            )
            assertEquals(
                nextRuntimeSkillExecutionPlanForHandoff.getInt("covered_action_count"),
                handoffSkillExecutionPlan.getInt("covered_action_count")
            )
            assertEquals(
                handoffWorkOrder.getInt("skill_route_count"),
                handoffSkillExecutionPlan.getInt("skill_invocation_count")
            )
            val handoffSkillRoutes = handoffWorkOrder.getJSONArray("agent_skill_routes").toObjectList()
            assertTrue(
                handoffSkillRoutes.all {
                    it.getJSONArray("action_ids").length() == it.getInt("action_task_count")
                }
            )
            assertTrue(
                handoffSkillRoutes.any {
                    it.getString("skill_id") == "battery_survival_planner" &&
                        it.getJSONArray("action_ids").join("\n").contains("action__")
                }
            )

            val feedback = JSONObject(File(outputDir, "feedback/watch5.feedback.json").readText())
            assertEquals("agent_watch_executor_feedback_packet", feedback.getString("role"))
            assertTrue(
                feedback.getJSONObject("agent_skill_inputs")
                    .getJSONArray("skill_inputs")
                    .join("\n")
                    .contains("movement_cycling_zone2_coach")
            )
            val dashboard = JSONObject(File(outputDir, "agent_intelligence_dashboard.json").readText())
            assertEquals("agent_intelligence_dashboard", dashboard.getString("role"))
            assertEquals("watch5", dashboard.getString("primary_watch"))
            assertTrue(
                dashboard.getJSONObject("agent_skill_pack")
                    .getJSONArray("skill_ids_required")
                    .join("\n")
                    .contains("physiology_and_stress_interpreter")
            )
            assertTrue(dashboard.getJSONObject("battery_simulation").getBoolean("ready_for_field_test"))
            val batterySimulation = JSONObject(File(outputDir, "agent_battery_simulation.json").readText())
            assertEquals("agent_battery_governor_simulation", batterySimulation.getString("role"))
            assertEquals("Agent", batterySimulation.getString("decision_authority"))
            assertTrue(batterySimulation.getJSONObject("mic_policy").getBoolean("mic_never_disabled"))
            assertTrue(File(outputDir, "feedback/watch5.feedback.md").isFile)
            assertTrue(File(outputDir, "summaries/pixel.summary.json").isFile)
            assertTrue(File(outputDir, "manifest.json").isFile)
            assertTrue(File(outputDir, "completion_audit.json").isFile)
            assertTrue(File(outputDir, "completion_audit.md").isFile)
            assertTrue(File(outputDir, "agent_intelligence_dashboard.md").isFile)
            assertTrue(File(outputDir, "agent_next_runtime_evidence.json").isFile)
            assertTrue(File(outputDir, "agent_next_runtime_evidence.md").isFile)
            val nextRuntimeMarkdown = File(outputDir, "agent_next_runtime_evidence.md").readText()
            assertTrue(nextRuntimeMarkdown.contains("agent_skill_ids:"))
            assertTrue(nextRuntimeMarkdown.contains("directive_feedback_keys:"))
            assertTrue(nextRuntimeMarkdown.contains("### Agent Skill Routes"))
            assertTrue(nextRuntimeMarkdown.contains("battery_survival_planner"))
            assertTrue(nextRuntimeMarkdown.contains("## Agent Skill Execution Plan"))
            assertTrue(nextRuntimeMarkdown.contains("## Agent Drive Dispatch"))
            assertTrue(nextRuntimeMarkdown.contains("active_command_manifest_required: yes"))
            assertTrue(nextRuntimeMarkdown.contains("## Goal Status"))
            assertEquals(
                File(outputDir, "agent_next_runtime_evidence.json").absolutePath,
                manifest.getJSONObject("artifacts").getString("agent_next_runtime_evidence_json")
            )
            assertEquals("needs_runtime_evidence", manifest.getString("next_runtime_evidence_status"))
            val nextRuntime = JSONObject(File(outputDir, "agent_next_runtime_evidence.json").readText())
            assertEquals("agent_next_runtime_evidence_plan", nextRuntime.getString("role"))
            assertEquals("Agent", nextRuntime.getString("decision_authority"))
            assertEquals("executor_only", nextRuntime.getString("watch_role"))
            assertEquals("needs_runtime_evidence", nextRuntime.getString("status"))
            assertEquals("needs_runtime_evidence", nextRuntime.getString("overall_status"))
            val goalStatus = nextRuntime.getJSONObject("goal_status_table")
            assertEquals("agent_goal_status_table", goalStatus.getString("role"))
            assertEquals("Agent", goalStatus.getString("decision_authority"))
            assertEquals("executor_only", goalStatus.getString("watch_role"))
            assertEquals(7, goalStatus.getInt("item_count"))
            val goalItems = goalStatus.getJSONArray("items").toObjectList()
            val micGoal = goalItems.first { it.getString("requirement_id") == "item_2_mic_contract" }
            assertEquals(2, micGoal.getInt("item_number"))
            assertEquals("unverified", micGoal.getString("status"))
            assertEquals("needs_runtime_evidence", micGoal.getString("evidence_state"))
            assertTrue(
                micGoal.getJSONArray("required_action_ids")
                    .toStringList()
                    .contains("action__completion_audit__item_2_mic_contract__unverified")
            )
            assertTrue(micGoal.getJSONArray("required_fields").join("\n").contains("mic_session_active"))
            val physiologyGoal = goalItems.first {
                it.getString("requirement_id") == "item_6_personal_physiology"
            }
            assertEquals("pass", physiologyGoal.getString("status"))
            assertEquals("ready", physiologyGoal.getString("evidence_state"))
            val selectedDeepDive = nextRuntime.getJSONObject("selected_deep_dive_scope_status")
            assertEquals("agent_selected_deep_dive_scope_status", selectedDeepDive.getString("role"))
            assertEquals("Agent", selectedDeepDive.getString("decision_authority"))
            assertEquals("executor_only", selectedDeepDive.getString("watch_role"))
            assertTrue(selectedDeepDive.getBoolean("not_just_in_time"))
            assertEquals(7, selectedDeepDive.getInt("selected_item_count"))
            val selectedItems = selectedDeepDive.getJSONArray("items").toObjectList()
            val batteryDeepDive = selectedItems.first { it.getInt("selected_item_number") == 2 }
            assertTrue(
                batteryDeepDive.getJSONArray("scope_items")
                    .toStringList()
                    .contains("item_3_adaptive_battery_governor")
            )
            assertTrue(
                batteryDeepDive.getJSONArray("completion_requirement_ids")
                    .toStringList()
                    .contains("item_3_adaptive_battery")
            )
            assertTrue(
                batteryDeepDive.getJSONArray("required_fields")
                    .join("\n")
                    .contains("mic_session_active")
            )
            assertEquals(
                batteryDeepDive.getInt("required_action_count"),
                batteryDeepDive.getJSONArray("required_actions").length()
            )
            val batteryActions = batteryDeepDive.getJSONArray("required_actions")
            assertEquals("direct", batteryActions.getJSONObject(0).getString("relationship"))
            assertTrue(
                batteryActions.join("\n").contains("battery")
            )
            assertTrue(
                batteryDeepDive.getJSONObject("required_action_status_summary").length() > 0
            )
            assertTrue(batteryDeepDive.getInt("direct_required_action_count") > 0)
            assertTrue(batteryDeepDive.getInt("shared_prerequisite_action_count") >= 0)
            val batteryRelationshipSummary =
                batteryDeepDive.getJSONObject("required_action_relationship_summary")
            assertTrue(
                batteryRelationshipSummary.getInt("direct") > 0
            )
            assertTrue(batteryRelationshipSummary.optInt("shared_prerequisite", 0) >= 0)
            val directBatteryActions = batteryDeepDive.getJSONArray("direct_required_actions")
            assertTrue(
                directBatteryActions.join("\n").contains("item_2_mic_contract")
                    || directBatteryActions.join("\n").contains("battery_16h_profile")
            )
            assertTrue(
                directBatteryActions.join("\n")
                    .contains("completion_requirement:item_2_mic_contract")
            )
            val sharedBatteryActions = batteryDeepDive.getJSONArray("shared_prerequisite_actions")
            if (sharedBatteryActions.length() > 0) {
                assertTrue(
                    sharedBatteryActions.getJSONObject(0).getString("relationship") ==
                        "shared_prerequisite"
                )
            }
            val hrvDeepDive = selectedItems.first { it.getInt("selected_item_number") == 7 }
            assertTrue(
                hrvDeepDive.getJSONArray("skill_ids")
                    .toStringList()
                    .contains("physiology_and_stress_interpreter")
            )
            assertTrue(
                hrvDeepDive.getJSONArray("directive_feedback_keys")
                    .toStringList()
                    .contains("directive-sensor-quality-and-stress")
            )
            val workOrderSelectedDeepDive = nextRuntime.getJSONObject("agent_work_order")
                .getJSONObject("selected_deep_dive_scope_status")
            assertEquals(
                selectedDeepDive.getInt("selected_item_count"),
                workOrderSelectedDeepDive.getInt("selected_item_count")
            )
            assertEquals(
                selectedDeepDive.getJSONArray("items").length(),
                workOrderSelectedDeepDive.getJSONArray("items").length()
            )
            val selectedSkillQueues = nextRuntime.getJSONObject("agent_selected_item_skill_queues")
            assertEquals("agent_selected_item_skill_queues", selectedSkillQueues.getString("role"))
            assertEquals("Agent", selectedSkillQueues.getString("decision_authority"))
            assertEquals("executor_only", selectedSkillQueues.getString("watch_role"))
            assertEquals(7, selectedSkillQueues.getInt("selected_item_count"))
            assertTrue(selectedSkillQueues.getInt("queue_count") > 0)
            assertEquals(
                selectedSkillQueues.getInt("queue_count"),
                nextRuntime.getJSONObject("agent_work_order")
                    .getInt("selected_item_skill_queue_count")
            )
            assertEquals(
                selectedSkillQueues.getInt("queue_count"),
                nextRuntime.getJSONObject("agent_skill_execution_plan")
                    .getInt("selected_item_skill_queue_count")
            )
            val batterySkillQueues = selectedSkillQueues.getJSONArray("items")
                .toObjectList()
                .first { it.getInt("selected_item_number") == 2 }
            val batteryDirectQueues = batterySkillQueues.getJSONArray("direct_skill_queues")
            assertTrue(
                batteryDirectQueues.join("\n").contains("battery_survival_planner")
            )
            assertTrue(
                batteryDirectQueues.join("\n")
                    .contains("stop_or_duty_cycle_microphone")
            )
            assertTrue(
                batteryDirectQueues.join("\n")
                    .contains("action__completion_audit__item_2_mic_contract")
            )
            assertTrue(nextRuntimeMarkdown.contains("## Selected Deep-Dive Items"))
            assertTrue(nextRuntimeMarkdown.contains("## Selected Item Skill Queues"))
            val dispatchPlan = nextRuntime.getJSONObject("agent_drive_dispatch_plan")
            assertEquals("agent_drive_dispatch_plan", dispatchPlan.getString("role"))
            assertTrue(dispatchPlan.getBoolean("valid"))
            assertEquals(10, dispatchPlan.getInt("payload_entry_count"))
            assertEquals(1, dispatchPlan.getInt("background_entry_count"))
            assertTrue(dispatchPlan.getJSONArray("payload_keys").toStringList().contains("cycling_zone_2"))
            assertTrue(dispatchPlan.getJSONArray("drive_paths").toStringList().contains("ClawHark/agent_face.json"))
            assertTrue(dispatchPlan.getBoolean("active_command_manifest_required"))
            assertTrue(
                dispatchPlan.getJSONArray("verification_fields")
                    .toStringList()
                    .contains("active_command_manifest.status")
            )
            assertTrue(
                dispatchPlan.getJSONArray("active_command_manifest_success_criteria")
                    .join("\n")
                    .contains("active_command_manifest.status is ready")
            )
            assertTrue(
                dispatchPlan.getJSONObject("background").getString("drive_path")
                    .contains("agent_face_background.png")
            )
            assertTrue(
                nextRuntime.getJSONObject("artifact_readiness")
                    .getJSONObject("required_artifacts")
                    .getString("field_protocol_drive_dispatch_manifest")
                    .endsWith("agent_drive_dispatch_manifest.json")
            )
            assertTrue(
                nextRuntime.getJSONObject("agent_work_order")
                    .getJSONObject("regular_cycle_contract")
                    .getJSONArray("inputs")
                    .toStringList()
                    .contains("agent_drive_dispatch_manifest")
            )
            assertEquals(
                nextRuntime.getJSONArray("required_actions").length(),
                nextRuntime.getInt("required_action_count")
            )
            val requiredActions = nextRuntime.getJSONArray("required_actions").toObjectList()
            val actionIds = requiredActions.map { it.getString("action_id") }
            assertEquals(actionIds.size, actionIds.toSet().size)
            assertTrue(actionIds.all { it.startsWith("action__") })
            assertTrue(actionIds.contains("action__completion_audit__final_install_validation__unverified"))
            assertTrue(nextRuntimeMarkdown.contains("action__completion_audit__final_install_validation__unverified"))
            val scheduleActionIds = nextRuntime.getJSONObject("agent_runtime_schedule")
                .getJSONArray("batches")
                .toObjectList()
                .flatMap { batch ->
                    batch.getJSONArray("actions").toObjectList().map { it.getString("action_id") }
                }
            assertEquals(actionIds.sorted(), scheduleActionIds.sorted())
            val workOrderActionIds = nextRuntime.getJSONObject("agent_work_order")
                .getJSONArray("action_tasks")
                .toObjectList()
                .map { it.getString("action_id") }
            assertEquals(actionIds.sorted(), workOrderActionIds.sorted())
            val actionGraph = nextRuntime.getJSONObject("agent_action_graph")
            assertEquals("agent_action_dependency_graph", actionGraph.getString("role"))
            assertEquals(actionIds.size, actionGraph.getInt("current_action_count"))
            assertEquals(0, actionGraph.getInt("deferred_action_count"))
            assertEquals(0, actionGraph.getInt("edge_count"))
            assertTrue(nextRuntimeMarkdown.contains("## Agent Action Graph"))
            val nextRuntimeSkillRouteIds = nextRuntime.getJSONObject("agent_work_order")
                .getJSONArray("agent_skill_routes")
                .toObjectList()
                .flatMap { route ->
                    route.getJSONArray("action_ids").toStringList()
                }
                .toSet()
            assertTrue(nextRuntimeSkillRouteIds.containsAll(actionIds))
            val skillExecutionPlan = nextRuntime.getJSONObject("agent_skill_execution_plan")
            assertEquals("agent_skill_execution_plan", skillExecutionPlan.getString("role"))
            assertEquals("Agent", skillExecutionPlan.getString("decision_authority"))
            assertEquals("executor_only", skillExecutionPlan.getString("watch_role"))
            assertEquals("Drive", skillExecutionPlan.getString("control_plane"))
            assertTrue(skillExecutionPlan.getBoolean("not_just_in_time"))
            assertEquals(
                nextRuntime.getJSONObject("agent_work_order").getInt("skill_route_count"),
                skillExecutionPlan.getInt("skill_invocation_count")
            )
            assertEquals(actionIds.sorted(), skillExecutionPlan.getJSONArray("covered_action_ids").toStringList().sorted())
            assertEquals(actionIds.size, skillExecutionPlan.getInt("covered_action_count"))
            assertEquals(0, skillExecutionPlan.getInt("deferred_action_count"))
            val skillInvocations = skillExecutionPlan.getJSONArray("skill_invocations").toObjectList()
            assertEquals(
                skillInvocations.sumOf { it.getJSONArray("action_ids").length() },
                skillExecutionPlan.getInt("action_ref_count")
            )
            assertTrue(
                skillInvocations.all {
                    it.getString("decision_authority") == "Agent" &&
                        it.getString("watch_role") == "executor_only" &&
                        it.getString("control_plane") == "Drive" &&
                        it.getBoolean("not_just_in_time") &&
                        it.getJSONArray("action_ids").length() == it.getInt("action_count") &&
                        it.getJSONArray("action_tasks").length() == it.getInt("action_count")
                }
            )
            assertTrue(
                skillInvocations.any {
                    it.getString("skill_id") == "battery_survival_planner" &&
                        it.getJSONObject("output_contract")
                            .getJSONArray("must_not")
                            .join("\n")
                            .contains("stop_or_duty_cycle_microphone")
                }
            )
            assertTrue(
                skillInvocations.any {
                    it.getJSONObject("output_contract")
                        .getJSONArray("must_not")
                        .join("\n")
                        .contains("hard_code_background_image")
                }
            )
            assertTrue(!nextRuntime.getBoolean("ready_for_completion_claim"))
            assertTrue(nextRuntime.getJSONArray("blockers").join("\n").contains("final_install_evidence_missing"))
            assertTrue(
                nextRuntime.getJSONArray("completion_unverified_requirements")
                    .join("\n")
                    .contains("final_install_validation")
            )
            val completionPlan = nextRuntime.getJSONArray("completion_requirement_plans")
                .toObjectList()
                .first { it.getString("id") == "final_install_validation" }
            assertEquals(
                "action__completion_audit__final_install_validation__unverified",
                completionPlan.getJSONArray("required_actions").getJSONObject(0).getString("action_id")
            )
            assertTrue(
                completionPlan.getJSONObject("evidence_contract")
                    .getJSONArray("event_types")
                    .join("\n")
                    .contains("final_install_evidence")
            )
            assertTrue(
                completionPlan.getJSONArray("required_actions")
                    .getJSONObject(0)
                    .getJSONObject("evidence_contract")
                    .getJSONArray("required_fields")
                    .join("\n")
                    .contains("adb_reachable")
            )
            assertTrue(
                nextRuntime.getJSONArray("required_actions")
                    .join("\n")
                    .contains("Run final install evidence with ADB probes")
            )
            assertTrue(
                nextRuntime.getJSONArray("final_runtime_phases")
                    .join("\n")
                    .contains("Run final install evidence")
            )
            val archivedFieldProtocol = File(outputDir, "field_protocol")
            assertTrue(archivedFieldProtocol.resolve("field_protocol.json").isFile)
            assertTrue(archivedFieldProtocol.resolve("agent_decision_authority_pack.json").isFile)
            assertTrue(archivedFieldProtocol.resolve("agent_skill_pack.json").isFile)
            assertTrue(archivedFieldProtocol.resolve("agent_drive_dispatch_manifest.json").isFile)
            assertTrue(archivedFieldProtocol.resolve("agent_face_background.png").isFile)
            assertTrue(archivedFieldProtocol.resolve("root_selected_drive.json").isFile)
            assertTrue(archivedFieldProtocol.resolve("cycling_zone_2.json").isFile)
            val driveDispatch = JSONObject(
                archivedFieldProtocol.resolve("agent_drive_dispatch_manifest.json").readText()
            )
            assertEquals("agent_drive_dispatch_manifest", driveDispatch.getString("role"))
            assertEquals("Agent", driveDispatch.getString("decision_authority"))
            assertEquals("Drive", driveDispatch.getString("control_plane"))
            assertEquals("ClawHark/agent_face.json", driveDispatch.getJSONArray("entries").toObjectList()
                .first { it.getString("kind") == "agent_face_payload" }
                .getString("drive_path"))
            assertTrue(
                driveDispatch.getJSONArray("entries").toObjectList()
                    .any {
                        it.getString("kind") == "agent_face_background" &&
                            it.getString("drive_path") == "ClawHark/agent_face_background.png" &&
                            it.getString("source_file").endsWith("agent_face_background.png")
                    }
            )
            assertTrue(driveDispatch.getJSONArray("must_not").join("\n").contains("hard_code_background_image"))
            assertTrue(driveDispatch.getBoolean("active_command_manifest_required"))
            assertTrue(
                driveDispatch.getJSONArray("verification_fields")
                    .join("\n")
                    .contains("active_command_manifest.ready")
            )
            assertEquals(
                archivedFieldProtocol.absolutePath,
                manifest.getJSONObject("artifacts").getString("field_protocol_dir")
            )
            assertEquals(
                archivedFieldProtocol.resolve("agent_decision_authority_pack.json").absolutePath,
                manifest.getJSONObject("artifacts").getString("field_protocol_authority_pack_json")
            )
            assertEquals(
                archivedFieldProtocol.resolve("agent_skill_pack.json").absolutePath,
                manifest.getJSONObject("artifacts").getString("field_protocol_skill_pack_json")
            )
            assertEquals(
                archivedFieldProtocol.resolve("agent_drive_dispatch_manifest.json").absolutePath,
                manifest.getJSONObject("artifacts").getString("field_protocol_drive_dispatch_manifest_json")
            )
            assertEquals(
                archivedFieldProtocol.resolve("agent_face_background.png").absolutePath,
                manifest.getJSONObject("artifacts").getString("field_protocol_background_image_png")
            )
            val audit = JSONObject(File(outputDir, "completion_audit.json").readText())
            assertEquals("pass", requirementStatus(audit, "field_protocol"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun strictPipelineFailsWhenRequiredFamilyIsMissing() {
        val root = Files.createTempDirectory("agent-export-pipeline-missing").toFile()
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        try {
            val run = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--watch", "watch5=${watch5.absolutePath}",
                "--output-dir", File(root, "out").absolutePath
            )

            assertEquals(run.output, 1, run.exitCode)
            val manifest = JSONObject(run.output)
            assertTrue(!manifest.getBoolean("overall_ready"))
            assertTrue(manifest.getJSONArray("missing_required_families").join("\n").contains("pixel_watch"))
            val nextRuntime = JSONObject(File(root, "out/agent_next_runtime_evidence.json").readText())
            assertTrue(
                nextRuntime.getJSONArray("completion_failed_requirements")
                    .join("\n")
                    .contains("required_watch_families")
            )
            val actionText = nextRuntime.getJSONArray("required_actions").join("\n")
            assertTrue(actionText.contains("Collect missing required family proof for pixel_watch"))
            assertFalse(actionText.contains("Run fresh post-install exports for both Pixel Watch and Galaxy Watch5 Pro"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun strictPipelineDefaultsToPixelAndWatch5RequiredFamilies() {
        val root = Files.createTempDirectory("agent-export-pipeline-default-families").toFile()
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        try {
            val run = runPipeline(
                "--summary-json",
                "--strict",
                "--watch", "watch5=${watch5.absolutePath}",
                "--output-dir", File(root, "out").absolutePath
            )

            assertEquals(run.output, 1, run.exitCode)
            val manifest = JSONObject(run.output)
            assertEquals(
                listOf("pixel_watch", "samsung_watch5_pro").joinToString("\n"),
                manifest.getJSONArray("required_families").toStringList().joinToString("\n")
            )
            assertTrue(manifest.getJSONArray("missing_required_families").join("\n").contains("pixel_watch"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun strictPipelineFailsWhenDashboardHasFailingItemReports() {
        val root = Files.createTempDirectory("agent-export-pipeline-dashboard-fail").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(
            root,
            "watch5",
            summary(model = "SM-R920", samsung = true).apply {
                getJSONObject("agent_executor")
                    .put("physiology_evidence_rows", 0)
                    .put("physiology_confidence_positive_rows", 0)
            }
        )
        try {
            val run = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}",
                "--output-dir", File(root, "out").absolutePath
            )

            assertEquals(run.output, 1, run.exitCode)
            val manifest = JSONObject(run.output)
            assertTrue(manifest.getBoolean("matrix_overall_ready"))
            assertEquals("fail", manifest.getString("agent_intelligence_dashboard_status"))
            assertTrue(!manifest.getBoolean("overall_ready"))
            val nextRuntime = JSONObject(File(root, "out/agent_next_runtime_evidence.json").readText())
            assertEquals("needs_runtime_evidence", nextRuntime.getString("overall_status"))
            assertTrue(
                nextRuntime.getJSONArray("blockers")
                    .join("\n")
                    .contains("agent_dashboard_not_ready")
            )
            assertTrue(
                nextRuntime.getJSONArray("completion_failed_requirements")
                    .join("\n")
                    .contains("agent_intelligence_dashboard")
            )
            val actionsText = nextRuntime.getJSONArray("required_actions").join("\n")
            assertTrue(!actionsText.contains("Collect fresh evidence for dashboard item"))
            assertTrue(
                actionsText.contains("Collect watchface_decision_trace") ||
                    actionsText.contains("Recover weak sensor streams") ||
                    actionsText.contains("Collect family-required missing signals")
            )
            val dashboardPlans = nextRuntime.getJSONArray("dashboard_item_plans").toObjectList()
            assertTrue(dashboardPlans.isNotEmpty())
            val contract = dashboardPlans
                .map { it.getJSONObject("evidence_contract") }
                .first { it.getJSONArray("event_types").length() > 0 }
            assertEquals("Agent", contract.getString("decision_authority"))
            assertEquals("executor_only", contract.getString("watch_role"))
            assertTrue(contract.getJSONArray("affected_watches").join("\n").contains("watch5"))
            assertTrue(contract.getJSONArray("required_fields").length() > 0)
            val dashboardBatch = nextRuntime.getJSONObject("agent_runtime_schedule")
                .getJSONArray("batches")
                .toObjectList()
                .first { it.getString("id") == "agent_dashboard_collection" }
            val dashboardBatchText = dashboardBatch.getJSONArray("actions").join("\n")
            assertTrue(dashboardBatchText.contains("evidence_contract"))
            assertTrue(
                dashboardBatchText.contains("health_snapshot") ||
                    dashboardBatchText.contains("watchface_decision_trace") ||
                    dashboardBatchText.contains("drive_manifest")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun nextRuntimeEvidenceIncludesDashboardWarningsForCyclingFieldProof() {
        val root = Files.createTempDirectory("agent-export-pipeline-cycling-warn").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(
            root,
            "watch5",
            summary(model = "SM-R920", samsung = true).apply {
                getJSONObject("movement")
                    .put("explicit_biking_rows", 0)
                    .put("biking_face_rows", 0)
                    .put("observed_rate_rows", 10)
                    .put("zone2_exact_heart_rate_rows", 0)
                    .put("zone2_target_band_rows", 0)
                    .put("zone2_guidance_rows", 0)
                    .put("zone2_payload_target_rows", 0)
                    .put("zone2_runtime_rows", 0)
                getJSONObject("agent_executor")
                    .put("movement_modes", JSONObject().put("ActiveUnknown", 64))
            }
        )
        val fieldProtocol = writeFieldProtocol(root)
        val outputDir = File(root, "out")
        try {
            val run = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--field-protocol", fieldProtocol.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(run.output, 0, run.exitCode)
            val nextRuntime = JSONObject(File(outputDir, "agent_next_runtime_evidence.json").readText())
            val cyclingPlan = nextRuntime.getJSONArray("dashboard_item_plans")
                .toObjectList()
                .first { it.getString("id") == "item_6_stronger_cycling_detection" }
            assertEquals("warn", cyclingPlan.getString("status"))
            val cyclingContract = cyclingPlan.getJSONObject("evidence_contract")
            assertTrue(
                cyclingContract.getJSONArray("required_fields")
                    .join("\n")
                    .contains("zone2_exact_heart_rate_rows")
            )
            assertTrue(
                cyclingContract.getJSONArray("required_fields")
                    .join("\n")
                    .contains("executor_generic_active_rows")
            )
            assertTrue(
                cyclingContract.getJSONObject("missing_by_watch")
                    .getJSONArray("watch5")
                    .join("\n")
                    .contains("active_unknown_without_trusted_cycling")
            )
            assertTrue(cyclingContract.getJSONArray("success_criteria").join("\n").contains("Zone 2 coaching"))
            assertTrue(
                nextRuntime.getJSONArray("required_actions")
                    .join("\n")
                    .contains("Run the field-protocol cycling Zone 2 phase")
            )
            assertTrue(
                nextRuntime.getJSONArray("required_actions")
                    .join("\n")
                    .contains("executor_generic_active_rows=64")
            )
            val selectedCycling = nextRuntime.getJSONObject("selected_deep_dive_scope_status")
                .getJSONArray("items")
                .toObjectList()
                .first { it.getInt("selected_item_number") == 5 }
            assertEquals("warn", selectedCycling.getString("status"))
            assertTrue(
                selectedCycling.getJSONArray("dashboard_item_ids")
                    .toStringList()
                    .contains("item_6_stronger_cycling_detection")
            )
            assertTrue(
                selectedCycling.getJSONArray("required_action_ids")
                    .toStringList()
                    .contains("action__dashboard__item_6_stronger_cycling_detection__warn")
            )
            val cyclingActions = selectedCycling.getJSONArray("required_actions")
            assertTrue(cyclingActions.length() > 0)
            assertEquals("direct", cyclingActions.getJSONObject(0).getString("relationship"))
            assertTrue(
                cyclingActions.join("\n")
                    .contains("Run the field-protocol cycling Zone 2 phase")
            )
            val directCyclingActions = selectedCycling.getJSONArray("direct_required_actions")
            assertTrue(
                directCyclingActions.join("\n")
                    .contains("Run the field-protocol cycling Zone 2 phase")
            )
            assertTrue(
                directCyclingActions.join("\n")
                    .contains("dashboard_item:item_6_stronger_cycling_detection")
            )
            val selectedSkillQueues = nextRuntime.getJSONObject("agent_selected_item_skill_queues")
            val cyclingSkillQueues = selectedSkillQueues.getJSONArray("items")
                .toObjectList()
                .first { it.getInt("selected_item_number") == 5 }
            val directSkillQueues = cyclingSkillQueues.getJSONArray("direct_skill_queues")
            assertTrue(
                directSkillQueues.join("\n")
                    .contains("movement_cycling_zone2_coach")
            )
            assertTrue(
                directSkillQueues.join("\n")
                    .contains("zone2_exact_heart_rate_rows")
            )
            assertTrue(
                directSkillQueues.join("\n")
                    .contains("cycling_zone2_payload_target")
            )
            assertTrue(cyclingActions.getJSONObject(0).getInt("priority_rank") > 0)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun nextRuntimeEvidenceNamesHrvQualityAndResetDiagnostics() {
        val root = Files.createTempDirectory("agent-export-pipeline-hrv-quality").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(
            root,
            "watch5",
            summary(model = "SM-R920", samsung = true).apply {
                put(
                    "hrv",
                    JSONObject()
                        .put("accepted_rows", 8)
                        .put("rejected_rows", 32)
                        .put("quality", JSONObject().put("count", 8).put("average", 0.31).put("min", 0.22).put("max", 0.49))
                        .put("rejected_quality", JSONObject().put("count", 32).put("average", 0.21))
                        .put("clean_rr_count", JSONObject().put("count", 40).put("average", 2.4))
                        .put("raw_rr_count", JSONObject().put("count", 40).put("average", 10.0))
                        .put("low_confidence_rr_count", JSONObject().put("count", 40).put("average", 7.6))
                        .put("rejection_reasons", JSONObject().put("sensor_gap_reset", 28).put("insufficient_clean_rr", 4))
                        .put("clears_accepted_rows", 4)
                        .put("clears_accepted_with_previous_rows", 1)
                        .put("clears_accepted_without_previous_rows", 3)
                        .put("preserved_accepted_rows", 12)
                )
                getJSONObject("stress")
                    .put("hrv_quality_weight", JSONObject().put("count", 32).put("average", 0.24))
                    .put("hrv_weight", JSONObject().put("count", 32).put("average", 0.15))
            }
        )
        try {
            val outputDir = File(root, "out")
            val run = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}",
                "--output-dir", outputDir.absolutePath
            )

            assertEquals(run.output, 1, run.exitCode)
            val nextRuntime = JSONObject(File(outputDir, "agent_next_runtime_evidence.json").readText())
            val item4Plan = nextRuntime.getJSONArray("dashboard_item_plans")
                .toObjectList()
                .first { it.getString("id") == "item_4_sensor_quality_scoring" }
            val contract = item4Plan.getJSONObject("evidence_contract")
            val fields = contract.getJSONArray("required_fields").join("\n")
            assertTrue(fields.contains("hrv_quality"))
            assertTrue(fields.contains("hrv_rmssd_rejected_reason"))
            assertTrue(fields.contains("clears_accepted_hrv"))
            assertTrue(fields.contains("stress_hrv_quality_weight"))
            assertTrue(item4Plan.getJSONArray("required_actions").join("\n").contains("HRV quality/reset diagnostics"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionCapabilityActionNamesOnlyAffectedWatch() {
        val root = Files.createTempDirectory("agent-export-pipeline-capability-action").toFile()
        val pixelSummary = withCapabilityMaps(summary(model = "Google Pixel Watch 3", samsung = false), "pixel_watch")
            .apply {
                getJSONObject("agent_executor").remove("capability_movement")
            }
        val pixel = writeSummary(root, "pixel", pixelSummary)
        val watch5 = writeSummary(
            root,
            "watch5",
            withCapabilityMaps(summary(model = "SM-R920", samsung = true), "samsung_watch5_pro").apply {
                getJSONObject("agent_executor")
                    .remove("capability_background_images")
                getJSONObject("agent_executor")
                    .put("capability_drive_background_images", JSONObject().put("Proven", 64))
            }
        )
        try {
            val outputDir = File(root, "out")
            val run = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}",
                "--output-dir", outputDir.absolutePath
            )

            assertEquals(run.output, 0, run.exitCode)
            val nextRuntime = JSONObject(File(outputDir, "agent_next_runtime_evidence.json").readText())
            val capabilityAction = nextRuntime.getJSONArray("required_actions")
                .toObjectList()
                .first {
                    it.getString("action_id") ==
                        "action__completion_audit__item_4_capability_layer__unverified"
                }
            assertEquals(
                listOf("pixel"),
                capabilityAction.getJSONArray("affected_watches").toStringList()
            )
            assertTrue(capabilityAction.getString("action").contains("pixel only"))
            assertTrue(capabilityAction.getString("action").contains("capability_movement"))
            assertFalse(capabilityAction.getString("action").contains("watch5"))

            val completionPlan = nextRuntime.getJSONArray("completion_requirement_plans")
                .toObjectList()
                .first { it.getString("id") == "item_4_capability_layer" }
            assertEquals(
                listOf("pixel"),
                completionPlan.getJSONArray("affected_watches").toStringList()
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun requiredFamiliesActionNamesReadinessGapsWhenFamiliesPresent() {
        val root = Files.createTempDirectory("agent-export-pipeline-family-action").toFile()
        val pixel = writeSummary(
            root,
            "pixel",
            summary(model = "Google Pixel Watch 3", samsung = false).apply {
                getJSONObject("mic")
                    .put("healthy", false)
                    .put("continuous", false)
            }
        )
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        try {
            val outputDir = File(root, "out")
            val run = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}",
                "--output-dir", outputDir.absolutePath
            )

            assertEquals(run.output, 1, run.exitCode)
            val nextRuntime = JSONObject(File(outputDir, "agent_next_runtime_evidence.json").readText())
            val familyAction = nextRuntime.getJSONArray("required_actions")
                .toObjectList()
                .first {
                    it.getString("action_id") ==
                        "action__completion_audit__required_watch_families__failed"
                }
            assertEquals(listOf("pixel"), familyAction.getJSONArray("affected_watches").toStringList())
            assertTrue(familyAction.getString("action").contains("already present"))
            assertTrue(familyAction.getString("action").contains("pixel only"))
            assertFalse(familyAction.getString("action").contains("both Pixel Watch and Galaxy Watch5 Pro"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun driveManifestActionNamesOnlyAffectedWatch() {
        val root = Files.createTempDirectory("agent-export-pipeline-drive-action").toFile()
        val pixel = writeSummary(
            root,
            "pixel",
            summary(model = "Google Pixel Watch 3", samsung = false).apply {
                put(
                    "drive",
                    JSONObject()
                        .put("account_emails", JSONObject())
                        .put("error_kinds", JSONObject().put("missing_account", 1))
                        .put("manifest_rows", 0)
                        .put("manifest_verified_true", 0)
                        .put("manifest_success_false", 0)
                        .put("manifest_verified_false", 0)
                        .put("manifest_operations", JSONObject())
                        .put("manifest_kinds", JSONObject())
                        .put("operations", JSONObject())
                )
                put("agent_face_control_plane", JSONObject())
            }
        )
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        try {
            val outputDir = File(root, "out")
            val run = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}",
                "--output-dir", outputDir.absolutePath
            )

            assertEquals(run.output, 1, run.exitCode)
            val nextRuntime = JSONObject(File(outputDir, "agent_next_runtime_evidence.json").readText())
            val driveAction = nextRuntime.getJSONArray("required_actions")
                .toObjectList()
                .first {
                    it.getString("action_id") ==
                        "action__completion_audit__item_5_drive_manifest__failed"
                }
            assertEquals(listOf("pixel"), driveAction.getJSONArray("affected_watches").toStringList())
            assertTrue(driveAction.getString("action").contains("pixel only"))
            assertTrue(driveAction.getString("action").contains("drive_account"))
            assertTrue(driveAction.getString("action").contains("drive_manifest_integrity"))
            assertTrue(driveAction.getString("action").contains("drive_background_image"))
            assertFalse(driveAction.getString("action").contains("watch5"))

            val completionPlan = nextRuntime.getJSONArray("completion_requirement_plans")
                .toObjectList()
                .first { it.getString("id") == "item_5_drive_manifest" }
            assertEquals(listOf("pixel"), completionPlan.getJSONArray("affected_watches").toStringList())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fieldProofActionNamesAffectedWatchAndRequirementGaps() {
        val root = Files.createTempDirectory("agent-export-pipeline-field-proof-action").toFile()
        val pixel = writeSummary(
            root,
            "pixel",
            summary(model = "Google Pixel Watch 3", samsung = false).apply {
                remove("field_proof")
            }
        )
        try {
            val outputDir = File(root, "out")
            val run = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--primary", "pixel",
                "--watch", "pixel=${pixel.absolutePath}",
                "--output-dir", outputDir.absolutePath
            )

            assertEquals(run.output, 1, run.exitCode)
            val nextRuntime = JSONObject(File(outputDir, "agent_next_runtime_evidence.json").readText())
            val fieldProofAction = nextRuntime.getJSONArray("required_actions")
                .toObjectList()
                .first {
                    it.getString("action_id") ==
                        "action__completion_audit__field_proof_validation__failed"
                }
            assertEquals(listOf("pixel"), fieldProofAction.getJSONArray("affected_watches").toStringList())
            assertTrue(fieldProofAction.getString("action").contains("pixel only"))
            assertTrue(fieldProofAction.getString("action").contains("field_proof_summary_missing"))
            assertTrue(fieldProofAction.getString("action").contains("missing_battery_attribution_every_runtime_row"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun batteryCompletionActionNamesAffectedWatchAndBatteryGaps() {
        val root = Files.createTempDirectory("agent-export-pipeline-battery-action").toFile()
        val pixel = writeSummary(
            root,
            "pixel",
            summary(model = "Google Pixel Watch 3", samsung = false).apply {
                getJSONObject("battery")
                    .put("meets_16h_target", false)
                    .put("observed_drain_percent_per_hour", 9.5)
                    .put("projected_runtime_hours", 10.5)
                getJSONObject("agent_executor")
                    .put("adaptive_battery_interval_rows", 0)
            }
        )
        try {
            val outputDir = File(root, "out")
            val run = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--primary", "pixel",
                "--watch", "pixel=${pixel.absolutePath}",
                "--output-dir", outputDir.absolutePath
            )

            assertEquals(run.output, 1, run.exitCode)
            val nextRuntime = JSONObject(File(outputDir, "agent_next_runtime_evidence.json").readText())
            val batteryAction = nextRuntime.getJSONArray("required_actions")
                .toObjectList()
                .first {
                    it.getString("action_id") ==
                        "action__completion_audit__item_3_adaptive_battery__failed"
                }
            assertEquals(listOf("pixel"), batteryAction.getJSONArray("affected_watches").toStringList())
            assertTrue(batteryAction.getString("action").contains("pixel only"))
            assertTrue(batteryAction.getString("action").contains("not_meeting_16h_target"))
            assertTrue(batteryAction.getString("action").contains("adaptive_interval_rows_missing"))
            assertTrue(batteryAction.getString("action").contains("always-on microphone"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun cyclingCompletionActionNamesTrustedZone2BlockersByWatch() {
        val root = Files.createTempDirectory("agent-export-pipeline-cycling-action").toFile()
        val watch5 = writeSummary(
            root,
            "watch5",
            summary(model = "SM-R920", samsung = true).apply {
                put(
                    "movement",
                    getJSONObject("movement")
                        .put("explicit_biking_rows", 0)
                        .put("biking_face_rows", 0)
                        .put("zone2_exact_heart_rate_rows", 0)
                        .put("zone2_target_band_rows", 0)
                        .put("zone2_guidance_rows", 0)
                        .put("zone2_payload_target_rows", 0)
                        .put("zone2_runtime_rows", 0)
                )
                getJSONObject("agent_executor")
                    .put("movement_modes", JSONObject().put("Still", 64))
            }
        )
        try {
            val outputDir = File(root, "out")
            val run = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--watch", "watch5=${watch5.absolutePath}",
                "--output-dir", outputDir.absolutePath
            )

            assertTrue(run.output, File(outputDir, "agent_next_runtime_evidence.json").exists())
            val nextRuntime = JSONObject(File(outputDir, "agent_next_runtime_evidence.json").readText())
            val cyclingAction = nextRuntime.getJSONArray("required_actions")
                .toObjectList()
                .first {
                    it.getString("action_id") ==
                        "action__completion_audit__item_7_movement_cycling__unverified"
                }
            assertEquals(listOf("watch5"), cyclingAction.getJSONArray("affected_watches").toStringList())
            assertTrue(cyclingAction.getString("action").contains("watch5 only"))
            assertTrue(cyclingAction.getString("action").contains("trusted_cycling_context_missing"))
            assertTrue(cyclingAction.getString("action").contains("zone2_runtime_rows_missing"))
            assertTrue(cyclingAction.getString("action").contains("generic wrist movement"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun feedbackLoopActionNamesAffectedWatchAndAgentFeedbackGaps() {
        val root = Files.createTempDirectory("agent-export-pipeline-feedback-action").toFile()
        val watch5 = writeSummary(
            root,
            "watch5",
            summary(model = "SM-R920", samsung = true).apply {
                put("agent_update_bundle", JSONObject().put("rows", 0))
                put("watchface_decision_trace", JSONObject().put("rows", 0))
                put("priority_feedback", JSONObject().put("events", 0).put("keys", 0))
            }
        )
        try {
            val outputDir = File(root, "out")
            val run = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--watch", "watch5=${watch5.absolutePath}",
                "--output-dir", outputDir.absolutePath
            )

            assertEquals(run.output, 1, run.exitCode)
            val nextRuntime = JSONObject(File(outputDir, "agent_next_runtime_evidence.json").readText())
            val feedbackAction = nextRuntime.getJSONArray("required_actions")
                .toObjectList()
                .first {
                    it.getString("action_id") ==
                        "action__completion_audit__item_8_agent_feedback_loop__failed"
                }
            assertEquals(listOf("watch5"), feedbackAction.getJSONArray("affected_watches").toStringList())
            assertTrue(feedbackAction.getString("action").contains("watch5 only"))
            assertTrue(feedbackAction.getString("action").contains("feedback_loop.update_bundle_rows"))
            assertTrue(feedbackAction.getString("action").contains("feedback_loop.watchface_decision_trace_rows_missing"))
            assertTrue(feedbackAction.getString("action").contains("Agent remains the decision maker"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun nextRuntimeEvidenceNamesJsonlBudgetForBatteryTuning() {
        val root = Files.createTempDirectory("agent-export-pipeline-jsonl-budget").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(
            root,
            "watch5",
            summary(model = "SM-R920", samsung = true).apply {
                put("bytes_per_hour_exact", 2_400_000.0)
                put("event_rate_per_hour_exact", 520.0)
                put("health_evidence_compaction", JSONObject().put("compacted_rows", 0))
                getJSONObject("event_rates_per_hour")
                    .put("samsung_heart_rate_continuous", 175.0)
                    .put("stress", 60.0)
            }
        )
        try {
            val outputDir = File(root, "out")
            val run = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}",
                "--output-dir", outputDir.absolutePath
            )

            assertEquals(run.output, 1, run.exitCode)
            val nextRuntime = JSONObject(File(outputDir, "agent_next_runtime_evidence.json").readText())
            val item5Plan = nextRuntime.getJSONArray("dashboard_item_plans")
                .toObjectList()
                .first { it.getString("id") == "item_5_per_watch_battery_energy_model" }
            val fields = item5Plan.getJSONObject("evidence_contract")
                .getJSONArray("required_fields")
                .join("\n")
            assertTrue(fields.contains("health_jsonl_bytes_per_hour"))
            assertTrue(fields.contains("health_jsonl_events_per_hour"))
            assertTrue(fields.contains("health_jsonl_top_event_bytes"))
            assertTrue(fields.contains("health_jsonl_event_bytes_by_type"))
            assertTrue(fields.contains("agent_face_render_interval_ms"))
            assertTrue(fields.contains("main_activity_refresh_ms"))
            assertTrue(fields.contains("display_cadence_status"))
            assertTrue(fields.contains("upload_trickle_status"))
            assertTrue(fields.contains("recording_upload_budget_rows"))
            assertTrue(fields.contains("drive_transfer_recording_upload_rows"))
            assertTrue(fields.contains("legacy_recording_upload_manifest_rows"))
            assertTrue(fields.contains("runtime_gap_diagnostic_rows"))
            assertTrue(fields.contains("runtime_gap_mic_max_gap_ms"))
            assertTrue(fields.contains("charging_sensor_suppression_status"))
            assertTrue(fields.contains("battery_simulation_charging_sensor_suppression_proven"))
            assertTrue(fields.contains("battery_simulation_charging_sensor_suppression_blockers"))
            assertTrue(fields.contains("adaptive_battery_charging_sensor_suppressed_true"))
            assertTrue(fields.contains("health_evidence_compaction_omitted_sources"))
            val actions = item5Plan.getJSONArray("required_actions").join("\n")
            assertTrue(actions.contains("60s app/face refresh cadence"))
            assertTrue(actions.contains("recording upload trickle-budget rows"))
            assertTrue(actions.contains("JSONL byte/event budget"))
            assertTrue(actions.contains("mic runtime proof"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun nextRuntimeEvidenceCarriesReplayableFieldProofChecklist() {
        val root = Files.createTempDirectory("agent-export-pipeline-field-proof").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        try {
            val outputDir = File(root, "out")
            val run = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}",
                "--output-dir", outputDir.absolutePath
            )

            assertEquals(run.output, 0, run.exitCode)
            val nextRuntime = JSONObject(File(outputDir, "agent_next_runtime_evidence.json").readText())
            val fieldProof = nextRuntime.getJSONObject("field_proof_requirements")
            assertEquals("agent_field_proof_requirements", fieldProof.getString("role"))
            assertEquals("Agent", fieldProof.getString("decision_authority"))
            assertEquals("executor_only", fieldProof.getString("watch_role"))
            val ids = fieldProof.getJSONArray("requirement_ids").toStringList()
            assertEquals(fieldProof.getInt("requirement_count"), ids.size)
            assertTrue(ids.contains("battery_attribution_every_runtime_row"))
            assertTrue(ids.contains("display_cadence_60s"))
            assertTrue(ids.contains("recording_upload_trickle_attributed"))
            assertTrue(ids.contains("health_jsonl_budget_compaction"))
            assertTrue(ids.contains("event_byte_family_attribution"))
            assertTrue(ids.contains("hrv_reset_churn_control"))
            assertTrue(ids.contains("hrv_quality_weighted_stress"))
            assertTrue(ids.contains("charging_mic_only_sensor_suppression"))
            assertTrue(ids.contains("generic_active_hidden_from_face"))
            assertTrue(ids.contains("generic_active_false_positive_audit"))
            assertTrue(ids.contains("zone2_trusted_cycling_only"))
            assertTrue(ids.contains("zone2_face_exact_target"))
            assertTrue(ids.contains("drive_payload_reject_legacy_unsigned"))
            assertTrue(ids.contains("drive_root_cleanup_clean"))
            assertTrue(ids.contains("raw_probe_cooldown_soak"))
            assertTrue(ids.contains("stress_prior_blending"))
            assertTrue(ids.contains("runtime_gap_diagnostic"))
            assertTrue(ids.contains("package_versions_current_export_and_adb"))
            val allFields = fieldProof.getJSONArray("required_fields").join("\n")
            assertTrue(allFields.contains("battery_attribution_audio_percent_per_hour"))
            assertTrue(allFields.contains("agent_face_render_interval_ms"))
            assertTrue(allFields.contains("recording_upload_budget_rows"))
            assertTrue(allFields.contains("health_jsonl_event_bytes_by_type"))
            assertTrue(allFields.contains("sensor_gap_reset_rejections"))
            assertTrue(allFields.contains("stress_hrv_quality_weight"))
            assertTrue(allFields.contains("adaptive_battery_charging_sensor_suppressed_true"))
            assertTrue(allFields.contains("executor_generic_active_rows"))
            assertTrue(allFields.contains("biking_hr"))
            assertTrue(allFields.contains("zone2_payload_target_rows"))
            assertTrue(allFields.contains("agent_face_contract_valid"))
            assertTrue(allFields.contains("drive_root_cleanup_plan.status"))
            assertTrue(allFields.contains("active_command_manifest.ready"))
            assertTrue(allFields.contains("active_command_manifest.agent_face_json.local_sha256"))
            assertTrue(allFields.contains("samsung_raw_sensor_probe_ref_at_ms"))
            assertTrue(allFields.contains("stress_score_blended_with_prior"))
            assertTrue(allFields.contains("runtime_gap_diagnostic_rows"))
            assertTrue(allFields.contains("package_versions.current"))
            val workOrder = nextRuntime.getJSONObject("agent_work_order")
            val regularCycle = workOrder.getJSONObject("regular_cycle_contract")
            assertEquals(fieldProof.getInt("requirement_count"), workOrder.getInt("field_proof_requirement_count"))
            assertEquals(
                fieldProof.getJSONArray("required_fields").length(),
                workOrder.getInt("field_proof_required_field_count")
            )
            assertEquals(
                fieldProof.getJSONArray("event_types").length(),
                regularCycle.getJSONArray("field_proof_event_types").length()
            )
            assertTrue(regularCycle.getJSONArray("field_proof_requirement_ids").join("\n").contains("stress_prior_blending"))
            assertTrue(regularCycle.getJSONArray("field_proof_required_fields").join("\n").contains("package_versions_current"))
            val inputs = regularCycle.getJSONArray("inputs").join("\n")
            assertTrue(inputs.contains("battery_runtime"))
            assertTrue(inputs.contains("runtime_gap_diagnostic"))
            assertTrue(inputs.contains("samsung_raw_sensor_probe"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun nextRuntimeEvidenceNamesDriveRootCleanupWhenDashboardSeesDuplicateCommands() {
        val root = Files.createTempDirectory("agent-export-pipeline-drive-root").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(
            root,
            "watch5",
            summary(model = "SM-R920", samsung = true).apply {
                put("drive_root", duplicateDriveRoot())
            }
        )
        val outputDir = File(root, "out")
        try {
            val run = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(run.output, 1, run.exitCode)
            val nextRuntime = JSONObject(File(outputDir, "agent_next_runtime_evidence.json").readText())
            assertTrue(
                nextRuntime.getJSONArray("required_actions")
                    .join("\n")
                    .contains("Clean Drive-root command blockers")
            )
            assertTrue(
                nextRuntime.getJSONArray("required_actions")
                    .join("\n")
                    .contains("agent_payload_contract.py --drive-root")
            )
            assertTrue(
                nextRuntime.getJSONArray("required_actions")
                    .join("\n")
                    .contains("keep agent_face.json drive-newest")
            )
            assertTrue(
                nextRuntime.getJSONArray("required_actions")
                    .join("\n")
                    .contains("archive 4 stale")
            )
            val drivePlan = nextRuntime.getJSONArray("dashboard_item_plans")
                .toObjectList()
                .first { it.getString("id") == "item_8_drive_control_plane_integrity" }
            val contract = drivePlan.getJSONObject("evidence_contract")
            assertTrue(contract.getJSONArray("required_fields").join("\n").contains("drive_root_blockers"))
            assertTrue(contract.getJSONArray("required_fields").join("\n").contains("drive_root_cleanup_plan"))
            assertTrue(contract.getJSONArray("required_fields").join("\n").contains("active_command_manifest.ready"))
            assertTrue(
                contract.getJSONArray("required_fields")
                    .join("\n")
                    .contains("referenced_background_size_matches_latest_drive_search")
            )
            assertTrue(
                contract.getJSONObject("missing_by_watch")
                    .getJSONArray("watch5")
                    .join("\n")
                    .contains("duplicate_agent_face_json")
            )
            assertTrue(
                drivePlan.getJSONArray("required_actions")
                    .getJSONObject(0)
                    .getString("action")
                    .contains("publish exactly one signed Agent")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun nextRuntimeEvidenceCarriesFinalInstallAdbBlocker() {
        val root = Files.createTempDirectory("agent-export-pipeline-install-failure").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val outputDir = File(root, "out")
        val acceptedManifest = writeAcceptedPipelineManifest(File(root, "accepted"))
        val installEvidence = writeAdbUnreachableInstallEvidence(root, acceptedManifest)
        try {
            val run = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(run.output, 0, run.exitCode)
            val nextRuntime = JSONObject(File(outputDir, "agent_next_runtime_evidence.json").readText())
            assertTrue(nextRuntime.getJSONArray("blockers").join("\n").contains("final_install_evidence_failed"))
            val failedChecks = nextRuntime
                .getJSONObject("final_install_failed_device_checks")
                .getJSONArray("samsung_watch5_pro")
            assertTrue(failedChecks.join("\n").contains("adb_unreachable"))
            assertTrue(failedChecks.join("\n").contains("adb_connect_failed"))
            val actionsText = nextRuntime.getJSONArray("required_actions").join("\n")
            assertTrue(
                actionsText.contains("Fix wireless ADB pairing/port reachability first")
            )
            assertTrue(
                !actionsText.contains("Reconnect or re-enable wireless debugging")
            )
            assertTrue(
                !actionsText.contains("Install the ClawHark app APK")
            )
            assertTrue(
                actionsText.contains("Do not reuse final-install evidence after rebuilding or mutating the accepted pipeline")
            )
            val deferred = nextRuntime
                .getJSONObject("final_install_deferred_device_checks")
                .getJSONObject("samsung_watch5_pro")
            assertEquals("adb_connect_failed", deferred.getString("blocked_by"))
            assertTrue(
                deferred.getJSONArray("checks")
                    .join("\n")
                    .contains("installed")
            )
            val schedule = nextRuntime.getJSONObject("agent_runtime_schedule")
            assertEquals("agent_runtime_schedule", schedule.getString("role"))
            assertTrue(schedule.getBoolean("not_just_in_time"))
            val firstBatch = schedule.getJSONArray("batches").getJSONObject(0)
            assertEquals("adb_preflight_recovery", firstBatch.getString("id"))
            assertEquals(10, firstBatch.getInt("priority"))
            assertTrue(
                firstBatch.getJSONArray("actions")
                    .join("\n")
                    .contains("adb_connect_failed")
            )
            val adbBlockers = nextRuntime
                .getJSONObject("final_install_failed_device_check_blockers")
                .getJSONObject("samsung_watch5_pro")
                .getJSONArray("adb_connect_failed")
            assertTrue(adbBlockers.join("\n").contains("adb_connect_failure_kind:connection_refused"))
            assertTrue(
                adbBlockers.join("\n")
                    .contains("adb_connect_recovery_action:re_enable_wireless_debugging_or_use_current_connect_port")
            )
            val adbAction = nextRuntime.getJSONArray("required_actions")
                .toObjectList()
                .first {
                    it.getString("scope") == "final_install:samsung_watch5_pro" &&
                        it.getString("key") == "adb_connect_failed"
                }
            assertTrue(adbAction.getJSONArray("proof_blockers").join("\n").contains("adb_connect_host:192.0.2.20"))
            assertTrue(
                adbAction.getJSONObject("evidence_contract")
                    .getJSONArray("proof_blockers")
                    .join("\n")
                    .contains("adb_connect_port_open:false")
            )
            assertTrue(
                firstBatch.getJSONArray("deferred_device_checks")
                    .join("\n")
                    .contains("samsung_watch5_pro")
            )
            val finalInstallPlan = nextRuntime.getJSONArray("completion_requirement_plans")
                .toObjectList()
                .first { it.getString("id") == "final_install_validation" }
            assertTrue(
                finalInstallPlan.getJSONObject("failed_device_checks")
                    .getJSONArray("samsung_watch5_pro")
                    .join("\n")
                    .contains("adb_unreachable")
            )
            assertTrue(
                finalInstallPlan.getJSONObject("failed_device_checks")
                    .getJSONArray("samsung_watch5_pro")
                    .join("\n")
                    .contains("adb_connect_failed")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun nextRuntimeEvidenceCarriesWatchCheckEvidenceContracts() {
        val root = Files.createTempDirectory("agent-export-pipeline-watch-contract").toFile()
        val pixel = writeSummary(
            root,
            "pixel",
            summary(model = "Google Pixel Watch 3", samsung = false).apply {
                getJSONObject("mic")
                    .put("healthy", false)
                    .put("continuous", false)
            }
        )
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val outputDir = File(root, "out")
        try {
            val run = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(run.output, 1, run.exitCode)
            val nextRuntime = JSONObject(File(outputDir, "agent_next_runtime_evidence.json").readText())
            val pixelPlan = nextRuntime.getJSONArray("watch_plans")
                .toObjectList()
                .first { it.getString("label") == "pixel" }
            val micAction = pixelPlan.getJSONArray("required_actions")
                .toObjectList()
                .first { it.getString("key") == "mic_always_on" }
            val contract = micAction.getJSONObject("evidence_contract")
            assertEquals("Agent", contract.getString("decision_authority"))
            assertEquals("executor_only", contract.getString("watch_role"))
            assertEquals("pixel", contract.getString("watch_label"))
            assertTrue(contract.getJSONArray("event_types").join("\n").contains("mic_heartbeat"))
            assertTrue(contract.getJSONArray("event_types").join("\n").contains("health_snapshot"))
            assertTrue(contract.getJSONArray("required_fields").join("\n").contains("mic_session_active"))
            assertTrue(contract.getJSONArray("required_fields").join("\n").contains("mic_silenced_by_system"))
            val watchBatch = nextRuntime.getJSONObject("agent_runtime_schedule")
                .getJSONArray("batches")
                .toObjectList()
                .first { it.getString("id") == "watch_field_collection" }
            val watchBatchText = watchBatch.getJSONArray("actions").join("\n")
            assertTrue(watchBatchText.contains("mic_session_active"))
            assertTrue(watchBatchText.contains("mic_heartbeat"))
            assertTrue(watchBatchText.contains("health_snapshot"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun nextRuntimeEvidenceExplainsWatch5HrvFinalInstallBlocker() {
        val root = Files.createTempDirectory("agent-export-pipeline-hrv-failure").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val outputDir = File(root, "out")
        val acceptedManifest = writeAcceptedPipelineManifest(File(root, "accepted"))
        val installEvidence = writeHrvFailedInstallEvidence(root, acceptedManifest)
        try {
            val run = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(run.output, 0, run.exitCode)
            val nextRuntime = JSONObject(File(outputDir, "agent_next_runtime_evidence.json").readText())
            assertTrue(
                nextRuntime.getJSONArray("required_actions")
                    .join("\n")
                    .contains("prove accepted RMSSD from live ADB status")
            )
            assertTrue(
                nextRuntime.getJSONArray("required_actions")
                    .join("\n")
                    .contains("tracker-start and IBI sample diagnostics")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun nextRuntimeEvidenceCarriesFinalInstallProofBlockers() {
        val root = Files.createTempDirectory("agent-export-pipeline-proof-blockers").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val outputDir = File(root, "out")
        val acceptedManifest = writeAcceptedPipelineManifest(File(root, "accepted"))
        val installEvidence = writeHrvFailedInstallEvidence(root, acceptedManifest)
        val evidence = JSONObject(installEvidence.readText())
        val devices = evidence.getJSONArray("devices")
        for (index in 0 until devices.length()) {
            val device = devices.getJSONObject(index)
            if (device.getString("label") == "pixel") {
                device.put("agent_drive_payload_verified", false)
                device.getJSONObject("adb_probe")
                    .put("agent_drive_payload_verified", false)
                    .put(
                        "agent_drive_payload_blockers",
                        JSONArray()
                            .put("fingerprint_matches_computed")
                            .put("drive_marker_sha256_valid")
                    )
            }
        }
        installEvidence.writeText(evidence.toString())
        try {
            val run = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(run.output, 0, run.exitCode)
            val nextRuntime = JSONObject(File(outputDir, "agent_next_runtime_evidence.json").readText())
            val blockers = nextRuntime
                .getJSONObject("final_install_failed_device_check_blockers")
                .getJSONObject("pixel_watch")
                .getJSONArray("agent_drive_payload_verified")
            assertTrue(blockers.join("\n").contains("fingerprint_matches_computed"))
            val payloadAction = nextRuntime.getJSONArray("required_actions")
                .toObjectList()
                .first {
                    it.getString("scope") == "final_install:pixel_watch" &&
                        it.getString("key") == "agent_drive_payload_verified"
                }
            assertTrue(payloadAction.getJSONArray("proof_blockers").join("\n").contains("drive_marker_sha256_valid"))
            assertTrue(
                payloadAction.getJSONObject("evidence_contract")
                    .getJSONArray("required_fields")
                    .join("\n")
                    .contains("adb_probe.agent_drive_payload_blockers")
            )
            assertTrue(
                payloadAction.getJSONObject("evidence_contract")
                    .getJSONArray("proof_blockers")
                    .join("\n")
                    .contains("fingerprint_matches_computed")
            )
            val nextRuntimeMarkdown = File(outputDir, "agent_next_runtime_evidence.md").readText()
            assertTrue(nextRuntimeMarkdown.contains("proof_blockers: fingerprint_matches_computed"))
            val finalInstallPlan = nextRuntime.getJSONArray("completion_requirement_plans")
                .toObjectList()
                .first { it.getString("id") == "final_install_validation" }
            assertTrue(
                finalInstallPlan.getJSONObject("failed_device_check_blockers")
                    .getJSONObject("pixel_watch")
                    .getJSONArray("agent_drive_payload_verified")
                    .join("\n")
                    .contains("drive_marker_sha256_valid")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun pipelineRejectsInstallEvidencePinnedToItsOutputManifest() {
        val root = Files.createTempDirectory("agent-export-pipeline-install-pin").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val outputDir = File(root, "out")
        val installEvidence = writeAdbUnreachableInstallEvidence(root, File(outputDir, "manifest.json"))
        try {
            val run = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(run.output, 1, run.exitCode)
            assertTrue(run.output.contains("--install-evidence already points at this pipeline output manifest"))
            assertTrue(!File(outputDir, "manifest.json").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    private fun runPipeline(vararg args: String): RunResult {
        val script = File("../skills/clawhark-watch/scripts/agent_export_pipeline.py").absoluteFile
        return runProcess(
            description = "Agent export pipeline",
            timeoutSeconds = 10,
            command = listOf("python3", script.path) + args.toList()
        )
    }

    private fun writeSummary(root: File, name: String, summary: JSONObject): File {
        val file = File(root, "$name.summary.json")
        file.writeText(summary.toString())
        return file
    }

    private fun withCapabilityMaps(summary: JSONObject, family: String): JSONObject {
        summary.getJSONObject("agent_executor")
            .put("capability_watch_families", JSONObject().put(family, 64))
            .put("capability_microphones", JSONObject().put("Proven", 64))
            .put("capability_drive_sync", JSONObject().put("Proven", 64))
            .put("capability_live_heart_rate", JSONObject().put("Proven", 64))
            .put("capability_live_hrv", JSONObject().put(if (family == "samsung_watch5_pro") "Proven" else "NotRequired", 64))
            .put("capability_movement", JSONObject().put("Proven", 64))
            .put("capability_background_images", JSONObject().put("Drive", 64))
            .put("capability_blocker_rows", 0)
        return summary
    }

    private fun passingBatteryProfile(): JSONObject {
        return JSONObject()
            .put(
                "latest",
                JSONObject()
                    .put("battery_profile_name", "16h_mic_always_on")
                    .put("agent_face_render_interval_ms", 60_000)
                    .put("main_activity_refresh_ms", 60_000)
                    .put("recording_upload_trickle_interval_ms", 1_800_000)
                    .put("health_upload_interval_ms", 1_800_000)
                    .put("investigation_upload_interval_ms", 1_800_000)
                    .put("agent_face_sync_interval_ms", 1_800_000)
            )
            .put(
                "counts",
                JSONObject()
                    .put("battery_profile_name", JSONObject().put("16h_mic_always_on", 16))
                    .put("agent_face_render_interval_ms", JSONObject().put("60000", 16))
                    .put("main_activity_refresh_ms", JSONObject().put("60000", 16))
                    .put("recording_upload_trickle_interval_ms", JSONObject().put("1800000", 16))
                    .put("health_upload_interval_ms", JSONObject().put("1800000", 16))
                    .put("investigation_upload_interval_ms", JSONObject().put("1800000", 16))
                    .put("agent_face_sync_interval_ms", JSONObject().put("1800000", 16))
            )
    }

    private fun writeFieldProtocol(root: File): File {
        val outputDir = File(root, "field-protocol")
        val script = File("../skills/clawhark-watch/scripts/agent_field_protocol.py").absoluteFile
        val run = runProcess(
            description = "Agent field protocol",
            timeoutSeconds = 10,
            command = listOf(
                "python3",
                script.path,
                "--output-dir",
                outputDir.absolutePath,
                "--updated-at-ms",
                "123456"
            )
        )
        assertEquals(run.output, 0, run.exitCode)
        return outputDir
    }

    private fun requirementStatus(audit: JSONObject, id: String): String? {
        val requirements = audit.getJSONArray("requirements")
        for (index in 0 until requirements.length()) {
            val item = requirements.getJSONObject(index)
            if (item.getString("id") == id) return item.getString("status")
        }
        return null
    }

    private fun writeAdbUnreachableInstallEvidence(root: File, manifest: File): File {
        val file = File(root, "install-evidence.json")
        file.writeText(
            JSONObject()
                .put("schema_version", 1)
                .put("role", "clawhark_final_install_evidence")
                .put("app_package", "ai.etti.clawhark")
                .put("watchface_package", "ai.etti.clawhark.face")
                .put("pipeline_manifest", manifest.absolutePath)
                .put("pipeline_overall_ready", true)
                .put(
                    "devices",
                    JSONArray()
                        .put(installDevice("pixel_watch", "pixel", manifest, adbReachable = true, hrv = false))
                        .put(installDevice("samsung_watch5_pro", "watch5", manifest, adbReachable = false, hrv = true))
                )
                .toString()
        )
        return file
    }

    private fun writeHrvFailedInstallEvidence(root: File, manifest: File): File {
        val file = File(root, "install-evidence-hrv.json")
        file.writeText(
            JSONObject()
                .put("schema_version", 1)
                .put("role", "clawhark_final_install_evidence")
                .put("app_package", "ai.etti.clawhark")
                .put("watchface_package", "ai.etti.clawhark.face")
                .put("pipeline_manifest", manifest.absolutePath)
                .put("pipeline_overall_ready", true)
                .put(
                    "devices",
                    JSONArray()
                        .put(installDevice("pixel_watch", "pixel", manifest, adbReachable = true, hrv = false))
                        .put(installDevice("samsung_watch5_pro", "watch5", manifest, adbReachable = true, hrv = false))
                )
                .toString()
        )
        return file
    }

    private fun writeAcceptedPipelineManifest(dir: File): File {
        dir.mkdirs()
        val manifest = File(dir, "manifest.json")
        manifest.writeText(
            JSONObject()
                .put("schema_version", 1)
                .put("role", "agent_export_pipeline_manifest")
                .put("overall_ready", true)
                .toString()
        )
        return manifest
    }

    private fun installDevice(
        family: String,
        label: String,
        manifest: File,
        adbReachable: Boolean,
        hrv: Boolean,
        probeError: String = "adb_connect_failed"
    ): JSONObject {
        return JSONObject()
            .put("family", family)
            .put("label", label)
            .put("installed", adbReachable)
            .put("installed_source", "adb_probe")
            .put("watchface_package_installed", adbReachable)
            .put("watchface_package_installed_source", "adb_probe")
            .put("package_versions_current", adbReachable)
            .put("package_versions_current_source", "adb_probe")
            .put("watchface_selected", adbReachable)
            .put("watchface_selected_source", "adb_probe")
            .put("tested", true)
            .put("tested_source", "post_install_pipeline_matrix")
            .put("mic_unsilenced", adbReachable)
            .put("mic_unsilenced_source", "adb_probe")
            .put("drive_upload_verified", true)
            .put("drive_upload_verified_source", "post_install_pipeline_matrix")
            .put("watchface_opens_clawhark", adbReachable)
            .put("watchface_opens_clawhark_source", "adb_probe")
            .put("agent_executor_contract_verified", adbReachable)
            .put("agent_executor_contract_verified_source", "adb_probe")
            .put("watchface_decision_trace_verified", adbReachable)
            .put("watchface_decision_trace_verified_source", "adb_probe")
            .put("agent_drive_payload_verified", adbReachable)
            .put("agent_drive_payload_verified_source", "adb_probe")
            .put("agent_watchface_plan_verified", adbReachable)
            .put("agent_watchface_plan_verified_source", "adb_probe")
            .put("agent_drive_background_verified", adbReachable)
            .put("agent_drive_background_verified_source", "adb_probe")
            .put("rotation_locked", adbReachable)
            .put("rotation_locked_source", "adb_probe")
            .put("post_install_pipeline_manifest", manifest.absolutePath)
            .put("post_install_pipeline_overall_ready", true)
            .put("hrv_verified", hrv)
            .put("hrv_verified_source", "post_install_pipeline_matrix")
            .put(
                "adb_probe",
                JSONObject()
                    .put("adb_reachable", adbReachable)
                    .put("installed", adbReachable)
                    .put("app_package_installed", adbReachable)
                    .put("app_package_path_readable", adbReachable)
                    .put("app_package_path_exact_package", adbReachable)
                    .put("watchface_package_installed", adbReachable)
                    .put("watchface_package_path_readable", adbReachable)
                    .put("watchface_package_path_exact_package", adbReachable)
                    .put("package_versions_current", adbReachable)
                    .put("app_package_version_readable", adbReachable)
                    .put("watchface_package_version_readable", adbReachable)
                    .put("app_version_current", adbReachable)
                    .put("watchface_version_current", adbReachable)
                    .put("app_watchface_version_aligned", adbReachable)
                    .put("app_version_code", 26)
                    .put("app_version_name", "1.3.0")
                    .put("watchface_version_code", 26)
                    .put("watchface_version_name", "1.3.0")
                    .put("expected_app_version_code", 26)
                    .put("expected_app_version_name", "1.3.0")
                    .put("expected_watchface_version_code", 26)
                    .put("expected_watchface_version_name", "1.3.0")
                    .put("watchface_selected", adbReachable)
                    .put("mic_unsilenced", adbReachable)
                    .put("watchface_opens_clawhark", adbReachable)
                    .put("agent_executor_contract_verified", adbReachable)
                    .put("watchface_decision_trace_verified", adbReachable)
                    .put("agent_drive_payload_verified", adbReachable)
                    .put("agent_watchface_plan_verified", adbReachable)
                    .put("agent_drive_background_verified", adbReachable)
                    .put("rotation_locked", adbReachable)
                    .put("rotation_settings_readable", adbReachable)
                    .put("rotation_accelerometer_disabled", adbReachable)
                    .put("rotation_user_rotation_zero", adbReachable)
                    .put("rotation_user_rotation_locked", adbReachable)
                    .apply {
                        if (adbReachable) {
                            put("watchface_selection_readable", true)
                            put("watchface_selection_kind", "clawhark_package")
                            put("watchface_selected_package", "ai.etti.clawhark.face")
                            put("watchface_tap_activity_readable", true)
                            put("watchface_tap_activity_exact_package", true)
                            put("watchface_tap_activity_resumed_marker", true)
                            put("watchface_tap_activity_line_count", 1)
                        }
                        if (!adbReachable) {
                            put("probe_error", probeError)
                            if (probeError == "adb_connect_failed") {
                                put("adb_connect_failure_kind", "connection_refused")
                                put(
                                    "adb_connect_recovery_action",
                                    "re_enable_wireless_debugging_or_use_current_connect_port"
                                )
                                put("adb_connect_host", "192.0.2.20")
                                put("adb_connect_port", 33265)
                                put("adb_connect_port_open", false)
                            }
                        }
                    }
            )
    }

    private fun duplicateDriveRoot(): JSONObject {
        return JSONObject()
            .put("present", true)
            .put("drive_root_search_present", true)
            .put("agent_face_json_present", true)
            .put("agent_face_json_bytes", 476)
            .put("agent_face_json_drive_search_count", 5)
            .put("agent_face_json_size_matches_latest_drive_search", false)
            .put("latest_agent_face_json_drive_file_id", "drive-newest")
            .put("latest_agent_face_json_drive_modified_time", "2026-05-29T20:35:39.783Z")
            .put("latest_agent_face_json_drive_size_bytes", 530)
            .put("agent_face_contract_valid", false)
            .put("agent_face_contract_failures", JSONArray().put("decision_authority must be Agent"))
            .put("agent_face_payload_expired_at_export_end", true)
            .put("oversize_background_files", JSONArray().put("agent_face_background.png"))
            .put("referenced_background_file", "pineapple.png")
            .put("referenced_background_present", true)
            .put("referenced_background_usable_by_size", true)
            .put("referenced_background_drive_search_count", 2)
            .put("latest_referenced_background_drive_file_id", "pineapple-new")
            .put("latest_referenced_background_drive_size_bytes", 37382)
            .put("referenced_background_size_matches_latest_drive_search", false)
            .put("unreferenced_usable_background_files", JSONArray().put("pineapple.png"))
            .put("drive_root_duplicate_name_count", 2)
            .put(
                "drive_root_duplicate_names",
                JSONArray()
                    .put(JSONObject().put("name", "agent_face.json").put("count", 5))
                    .put(JSONObject().put("name", "pineapple.png").put("count", 2))
            )
            .put("drive_root_cleanup_plan", duplicateDriveRootCleanupPlan())
    }

    private fun duplicateDriveRootCleanupPlan(): JSONObject {
        return JSONObject()
            .put("status", "cleanup_required")
            .put(
                "required_actions",
                JSONArray()
                    .put("archive_duplicate_drive_root_files_except_keep_candidates")
                    .put("replace_agent_face_json_with_signed_agent_control_payload")
                    .put("refresh_local_agent_face_json_from_newest_drive_candidate")
                    .put("refresh_local_referenced_background_from_newest_drive_candidate")
            )
            .put(
                "canonical_agent_face_json",
                JSONObject()
                    .put("name", "agent_face.json")
                    .put("id", "drive-newest")
                    .put("size_bytes", 530)
                    .put("local_size_matches", false)
            )
            .put(
                "duplicate_name_actions",
                JSONArray()
                    .put(
                        JSONObject()
                            .put("name", "agent_face.json")
                            .put("reason", "duplicate_active_drive_root_name")
                            .put("keep", JSONObject().put("id", "drive-newest"))
                            .put("archive_count", 4)
                            .put("archive", JSONArray().put(JSONObject().put("id", "drive-oldest")))
                    )
            )
            .put("oversize_background_files", JSONArray().put("agent_face_background.png"))
            .put(
                "prepublish_command",
                "python3 skills/clawhark-watch/scripts/agent_payload_contract.py --drive-root <drive-root> --drive-root-search <drive-root-search.json> --strict"
            )
    }

    private fun summary(model: String, samsung: Boolean): JSONObject {
        return JSONObject()
            .put("duration_hours", 16.0)
            .put("watch_models", JSONObject().put(model, 24))
            .put("readiness", JSONObject().put("all_day_ready", true).put("watch5_hrv_ready", samsung))
            .put("field_proof", passingFieldProof())
            .put("package_versions", passingPackageVersions())
            .put("bytes_per_hour_exact", 420_000.0)
            .put("event_rate_per_hour_exact", 180.0)
            .put(
                "mic",
                JSONObject()
                    .put("rows", 64)
                    .put("healthy", true)
                    .put("continuous", true)
                    .put("max_evidence_gap_ms", 600_000)
            )
            .put(
                "runtime_gaps",
                JSONObject()
                    .put("diagnostic_rows", 0)
                    .put("diagnostic_channels", JSONObject())
                    .put("diagnostic_reasons", JSONObject())
                    .put("diagnostic_gap_ms", JSONObject().put("count", 0))
                    .put("diagnostic_exceeds_mic_limit_true", 0)
                    .put("global", JSONObject().put("max_gap_ms", 600_000))
                    .put("mic", JSONObject().put("max_gap_ms", 600_000))
                    .put("movement", JSONObject().put("max_gap_ms", 600_000))
                    .put("event_types", JSONArray())
            )
            .put(
                "battery",
                JSONObject()
                    .put("meets_16h_target", true)
                    .put("observed_drain_percent_per_hour", 4.0)
                    .put("projected_runtime_hours", 25.0)
                    .put("target_runtime_hours", 16.0)
            )
            .put(
                "battery_profile",
                passingBatteryProfile()
            )
            .put(
                "drive",
                JSONObject()
                    .put("account_emails", JSONObject().put("watch-owner@example.com", 8))
                    .put("error_kinds", JSONObject())
                    .put("manifest_rows", 4)
                    .put("manifest_verified_true", 4)
                    .put("manifest_success_false", 0)
                    .put("manifest_verified_false", 0)
                    .put("manifest_operations", JSONObject().put("health_upload", 1).put("recording_upload", 4))
                    .put("manifest_kinds", JSONObject().put("agent_face_background", 1))
                    .put("manifest_local_bytes_by_operation", JSONObject().put("recording_upload", 32_000_000))
                    .put("recording_upload_budget_rows", 16)
                    .put("recording_upload_strategies", JSONObject().put("trickle_budgeted", 16))
                    .put(
                        "recording_upload_budget_reasons",
                        JSONObject().put("trickle_budgeted+normal+mic_never_disabled", 16)
                    )
                    .put("recording_upload_batch_limit", JSONObject().put("count", 16).put("max", 2))
                    .put("recording_upload_last_batch_attempted", JSONObject().put("count", 4).put("max", 2))
                    .put("recording_upload_last_batch_succeeded", JSONObject().put("count", 4).put("max", 2))
                    .put("recording_upload_last_batch_failed", JSONObject().put("count", 4).put("max", 0))
                    .put("recording_upload_last_batch_remaining", JSONObject().put("count", 4).put("max", 12))
                    .put("drive_transfer_attribution_rows", 4)
                    .put("drive_transfer_recording_upload_rows", 4)
                    .put("operations", JSONObject().put("agent_face_download", 1))
            )
            .put("agent_face_control_plane", controlPlane())
            .put("event_rates_per_hour", JSONObject().put("heart_rate", 60.0))
            .put("dynamic", JSONObject().put("health_snapshot_rows", 64))
            .put(
                "health_evidence_compaction",
                JSONObject()
                    .put("compacted_rows", 16)
                    .put("compaction_versions", JSONObject().put("2", 16))
                    .put("event_types", JSONObject().put("stress", 8).put("dynamic_face", 4))
                    .put("omitted_sources", JSONObject().put("raw_samsung_probe", 16))
                    .put("raw_probe_reference_rows", 16)
            )
            .put(
                "hrv",
                JSONObject()
                    .put("accepted_rows", if (samsung) 4 else 0)
                    .put("rejected_rows", 0)
                    .put("quality", JSONObject().put("count", if (samsung) 4 else 0).put("average", if (samsung) 0.91 else JSONObject.NULL))
                    .put("clean_rr_count", JSONObject().put("count", if (samsung) 4 else 0).put("average", if (samsung) 18.0 else JSONObject.NULL))
                    .put("raw_rr_count", JSONObject().put("count", if (samsung) 4 else 0).put("average", if (samsung) 20.0 else JSONObject.NULL))
                    .put("low_confidence_rr_count", JSONObject().put("count", if (samsung) 4 else 0).put("average", 0.0))
                    .put("rejection_reasons", JSONObject())
                    .put("clears_accepted_rows", 0)
                    .put("clears_accepted_with_previous_rows", 0)
                    .put("clears_accepted_without_previous_rows", 0)
                    .put("preserved_accepted_rows", 0)
            )
            .put("samsung", JSONObject().put("heart_rate_continuous_ibi_packet_rows", if (samsung) 40 else 0))
            .put(
                "movement",
                JSONObject()
                    .put("observed_rate_rows", 10)
                    .put("motion_summary_rows", 10)
                    .put("explicit_biking_rows", if (samsung) 2 else 0)
                    .put("biking_face_rows", if (samsung) 2 else 0)
                    .put("zone2_exact_heart_rate_rows", if (samsung) 2 else 0)
                    .put("zone2_target_band_rows", if (samsung) 2 else 0)
                    .put("zone2_guidance_rows", if (samsung) 2 else 0)
                    .put("zone2_payload_target_rows", if (samsung) 2 else 0)
                    .put("zone2_runtime_rows", if (samsung) 2 else 0)
            )
            .put(
                "stress",
                JSONObject()
                    .put("rows", 32)
                    .put("heart_rate_component_rows", 32)
                    .put("hrv_component_rows", if (samsung) 32 else 0)
                    .put("hrv_scored_component_rows", if (samsung) 32 else 0)
                    .put("hrv_score", JSONObject().put("count", if (samsung) 32 else 0).put("average", if (samsung) 54.0 else JSONObject.NULL))
                    .put("hrv_quality_weight", JSONObject().put("count", if (samsung) 32 else 0).put("average", if (samsung) 0.88 else JSONObject.NULL))
                    .put("hrv_diagnostic_adjustment", JSONObject().put("count", if (samsung) 32 else 0).put("average", if (samsung) -0.03 else JSONObject.NULL))
                    .put("hrv_weight", JSONObject().put("count", if (samsung) 32 else 0).put("average", if (samsung) 0.42 else JSONObject.NULL))
            )
            .put(
                "agent_executor",
                JSONObject()
                    .put("rows", 64)
                    .put("authority_true", 64)
                    .put("boss_true", 64)
                    .put("employee_true", 64)
                    .put("relationships", JSONObject().put("boss_employee", 64))
                    .put("adaptive_battery_mic_always_on_true", 64)
                    .put("adaptive_battery_mic_always_on_false", 0)
                    .put("adaptive_battery_non_mic_sensor_tracking_true", 60)
                    .put("adaptive_battery_non_mic_sensor_tracking_false", 4)
                    .put("adaptive_battery_charging_sensor_suppression_enabled_true", 64)
                    .put("adaptive_battery_charging_sensor_suppression_enabled_false", 0)
                    .put("adaptive_battery_charging_sensor_suppressed_true", 4)
                    .put("adaptive_battery_charging_sensor_suppressed_false", 60)
                    .put(
                        "adaptive_battery_charging_sensor_suppression_reasons",
                        JSONObject().put("charging_mic_only", 64)
                    )
                    .put("adaptive_battery_charging_policy_rows", 4)
                    .put("adaptive_battery_charging_mic_always_on_true", 4)
                    .put("adaptive_battery_charging_mic_always_on_false", 0)
                    .put("adaptive_battery_charging_non_mic_sensor_tracking_true", 0)
                    .put("adaptive_battery_charging_non_mic_sensor_tracking_false", 4)
                    .put("adaptive_battery_charging_sensor_policy_enabled_true", 4)
                    .put("adaptive_battery_charging_sensor_policy_enabled_false", 0)
                    .put("adaptive_battery_charging_sensor_suppressed_true_rows", 4)
                    .put("adaptive_battery_charging_sensor_suppressed_false_rows", 0)
                    .put(
                        "adaptive_battery_charging_policy_suppression_reasons",
                        JSONObject().put("charging_mic_only", 4)
                    )
                    .put("adaptive_battery_pressures", JSONObject().put("Normal", 60).put("Charging", 4))
                    .put("adaptive_battery_interval_rows", 64)
                    .put("allowed_autonomy_complete_rows", 64)
                    .put("never_allowed_complete_rows", 64)
                    .put("must_report_overlay_true", 64)
                    .put("physiology_states", JSONObject().put("steady", 64))
                    .put("physiology_confidence_positive_rows", 64)
                    .put("physiology_evidence_rows", 64)
                    .put("physiology_fresh_signal_rows", 64)
                    .put("physiology_component_score_rows", 64)
                    .put("physiology_heart_rate_score_rows", 64)
                    .put("physiology_hrv_score_rows", if (samsung) 64 else 0)
                    .put("physiology_stress_model_score_rows", 64)
                    .put("physiology_fresh_signal_count", JSONObject().put("count", 64).put("average", if (samsung) 3.0 else 2.0))
                    .put("physiology_heart_rate_baseline_maturity", JSONObject().put("count", 64).put("average", 1.0))
                    .put("physiology_hrv_baseline_maturity", JSONObject().put("count", 64).put("average", if (samsung) 1.0 else 0.0))
                    .put("movement_modes", JSONObject().put(if (samsung) "cycling" else "still", 64))
            )
            .put(
                "agent_update_bundle",
                updateBundle()
            )
            .put("agent_overlay_audit", JSONObject().put("rows", 4))
            .put("watchface_decision_trace", watchfaceDecisionTrace())
            .put("priority_feedback", JSONObject().put("events", 8).put("keys", 4))
    }

    private fun passingPackageVersions(): JSONObject {
        return JSONObject()
            .put("status", "pass")
            .put("rows", 12)
            .put("current", true)
            .put("package_versions_current", true)
            .put("app_current", true)
            .put("watchface_current", true)
            .put("app_watchface_version_aligned", true)
            .put("blockers", JSONArray())
            .put(
                "latest",
                JSONObject()
                    .put("app_version_name", "1.3.0")
                    .put("app_version_code", 26)
                    .put("watchface_version_name", "1.3.0")
                    .put("watchface_version_code", 26)
                    .put("watchface_version_aligned", true)
            )
            .put(
                "expected",
                JSONObject()
                    .put("app", JSONObject().put("version_name", "1.3.0").put("version_code", 26))
                    .put("watchface", JSONObject().put("version_name", "1.3.0").put("version_code", 26))
            )
    }

    private fun passingFieldProof(): JSONObject {
        return AgentFieldProofTestFixture.passingFieldProof()
    }

    private fun watchfaceDecisionTrace(): JSONObject {
        return JSONObject()
            .put("rows", 12)
            .put("authority_true", 12)
            .put("authority_false", 0)
            .put("feedback_rows", 12)
            .put("evidence_rows", 12)
            .put("visible_line_rows", 12)
            .put("agent_present_rows", 8)
            .put("local_dynamic_present_rows", 0)
            .put("local_overlay_present_rows", 4)
            .put("payload_drive_backed_rows", 8)
            .put("payload_expired_rows", 0)
            .put("dynamic_face_rows", 4)
            .put("complication_insight_rows", 4)
            .put("overlay_audit_rows", 4)
            .put("surfaces", JSONObject().put("dynamic_face", 4).put("complication", 4).put("agent_overlay_audit", 4))
            .put("outcomes", JSONObject().put("ExecuteAgent", 8).put("ApplyLocalOverlay", 4))
            .put("why", JSONObject().put("agent_primary_decision", 8).put("watch_just_in_time_overlay:live_cycling_zone_overlay", 4))
    }

    private fun controlPlane(): JSONObject {
        return JSONObject()
            .put("rows", 8)
            .put("control_plane_verified_true", 8)
            .put("control_plane_verified_false", 0)
            .put("payload_fingerprint_declared_true", 8)
            .put("payload_fingerprint_declared_false", 0)
            .put("payload_fingerprint_verified_true", 8)
            .put("payload_fingerprint_verified_false", 0)
            .put("marker_payload_sha256_rows", 8)
            .put("marker_payload_bytes_rows", 8)
            .put("payload_schema_versions", JSONObject().put("1", 8))
            .put("decision_authorities", JSONObject().put("Agent", 8))
            .put("watch_roles", JSONObject().put("executor_only", 8))
            .put("control_planes", JSONObject().put("Drive", 8))
            .put(
                "executor_boundaries",
                JSONObject().put("execute_agent_with_jit_overlay_and_safety_feedback", 8)
            )
            .put("decision_ids", JSONObject().put("watchface-plan", 8))
            .put("unique_decision_ids", 1)
            .put("standing_directive_rows", 8)
            .put("standing_directive_names", standingDirectiveNames())
            .put("standing_directive_required_signals", standingDirectiveSignals())
            .put("standing_directive_feedback_keys", standingDirectiveFeedbackKeys())
    }

    private fun standingDirectiveNames(): JSONObject {
        return JSONObject()
            .put("always_on_microphone", 8)
            .put("sensor_quality_and_stress", 8)
            .put("cycling_zone_2", 8)
            .put("multi_watch_data_completeness", 8)
            .put("battery_16h", 8)
            .put("drive_control_plane_integrity", 8)
    }

    private fun standingDirectiveSignals(): JSONObject {
        return JSONObject()
            .put("mic_contract", 8)
            .put("accepted_hrv_or_capability_gap", 8)
            .put("trusted_cycling_context", 8)
            .put("observed_drain_percent_per_hour", 8)
            .put("drive_manifest_integrity", 8)
    }

    private fun standingDirectiveFeedbackKeys(): JSONObject {
        return JSONObject()
            .put("directive-always-on-microphone", 8)
            .put("directive-sensor-quality-and-stress", 8)
            .put("directive-cycling-zone-2", 8)
            .put("directive-multi-watch-data-completeness", 8)
            .put("directive-battery-16h", 8)
            .put("directive-drive-control-plane-integrity", 8)
    }

    private fun updateBundle(): JSONObject {
        return JSONObject()
            .put("rows", 32)
            .put("authority_true", 32)
            .put("roles", JSONObject().put("watch_executor_feedback", 32))
            .put("targets", JSONObject().put("agent", 32))
            .put("standing_directive_rows", 32)
            .put("standing_directive_names", standingDirectiveNames())
            .put("standing_directive_required_signals", standingDirectiveSignals())
            .put("standing_directive_feedback_keys", standingDirectiveFeedbackKeys())
    }

    private fun JSONArray.toObjectList(): List<JSONObject> {
        return (0 until length()).map { getJSONObject(it) }
    }

    private fun JSONArray.toStringList(): List<String> {
        return (0 until length()).map { getString(it) }
    }

    private fun runProcess(
        description: String,
        timeoutSeconds: Long,
        command: List<String>
    ): RunResult {
        val outputFile = Files.createTempFile("agent-export-pipeline", ".log").toFile()
        try {
            val process = ProcessBuilder(command)
                .directory(File(".."))
                .redirectErrorStream(true)
                .redirectOutput(outputFile)
                .start()
            if (!awaitProcessExit(process, timeoutSeconds)) {
                process.destroyForcibly()
                awaitProcessExit(process, 5)
                assertTrue(
                    "$description did not finish\n" + outputFile.readText(),
                    false
                )
            }
            return RunResult(
                exitCode = process.exitValue(),
                output = outputFile.readText()
            )
        } finally {
            outputFile.delete()
        }
    }

    private fun awaitProcessExit(process: Process, timeoutSeconds: Long): Boolean {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds)
        while (process.isAlive) {
            if (System.nanoTime() >= deadline) return false
            Thread.sleep(25)
        }
        return true
    }

    private data class RunResult(
        val exitCode: Int,
        val output: String
    )
}
