package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AgentIntelligenceDashboardScriptTest {
    @Test
    fun dashboardBuildsAgentItemReportsFromWatchSummaries() {
        val root = Files.createTempDirectory("agent-dashboard").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        try {
            val run = runDashboard(
                "--summary-json",
                "--primary", "watch5",
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(run.output, 0, run.exitCode)
            val dashboard = JSONObject(run.output)
            assertEquals("agent_intelligence_dashboard", dashboard.getString("role"))
            assertEquals("Agent", dashboard.getString("decision_authority"))
            assertEquals("executor_only", dashboard.getString("watch_role"))
            assertEquals("watch5", dashboard.getString("primary_watch"))
            assertEquals(2, dashboard.getJSONArray("watches").length())
            assertEquals("pass", itemStatus(dashboard, "item_3_personalized_physiology_baselines"))
            assertEquals("pass", itemStatus(dashboard, "item_4_sensor_quality_scoring"))
            assertEquals("pass", itemStatus(dashboard, "item_5_per_watch_battery_energy_model"))
            assertEquals("pass", itemStatus(dashboard, "item_7_data_completeness_audit"))
            assertTrue(
                dashboard.getJSONArray("recommended_agent_actions")
                    .join("\n")
                    .contains("use_watch5_priority_feedback_keys_to_tune_next_agent_face_payload")
            )
            assertEquals(
                "ClawHark/agent_face.json",
                dashboard.getJSONObject("drive_payload_guidance").getString("drive_path")
            )
            val payloadGuidance = dashboard.getJSONObject("drive_payload_guidance")
            assertEquals("Agent", payloadGuidance.getString("decision_authority"))
            assertEquals("executor_only", payloadGuidance.getString("watch_role"))
            assertEquals("Drive", payloadGuidance.getString("control_plane"))
            assertEquals(
                "execute_agent_with_jit_overlay_and_safety_feedback",
                payloadGuidance.getString("executor_boundary")
            )
            assertTrue(payloadGuidance.getJSONArray("required_payload_fields").join("\n").contains("watchface_lines"))
            assertTrue(payloadGuidance.getJSONArray("required_payload_fields").join("\n").contains("standing_directives"))
            assertEquals(4, payloadGuidance.getJSONObject("watchface_lines").getInt("preferred_lines"))
            assertTrue(payloadGuidance.getJSONObject("background_images").getBoolean("never_bundle_in_app"))
            assertTrue(
                payloadGuidance.getJSONObject("standing_directives")
                    .getJSONArray("required_names")
                    .join("\n")
                    .contains("sensor_quality_and_stress")
            )
            val cycle = dashboard.getJSONObject("agent_regular_planning_cycle")
            assertEquals("agent_regular_planning_cycle", cycle.getString("role"))
            assertTrue(cycle.getBoolean("agent_is_not_just_in_time"))
            assertEquals(
                "regular_drive_payload_updates",
                cycle.getJSONObject("cadence").getString("planning_mode")
            )
            assertTrue(
                cycle.getJSONArray("agent_uses_inputs")
                    .join("\n")
                    .contains("data_completeness_matrix")
            )
            assertTrue(
                cycle.getJSONArray("watch_may_act_between_cycles")
                    .join("\n")
                    .contains("cycling_zone_2")
            )
            val skillPack = dashboard.getJSONObject("agent_skill_pack")
            assertEquals("agent_skill_pack", skillPack.getString("role"))
            assertEquals("Agent", skillPack.getString("decision_authority"))
            assertEquals("executor_only", skillPack.getString("watch_role"))
            assertEquals("boss_employee", skillPack.getString("relationship"))
            assertEquals("executor_of_agent_decisions", skillPack.getString("app_role"))
            assertEquals(6, skillPack.getJSONArray("skills").length())
            assertTrue(
                skillPack.getJSONArray("scope_items_required")
                    .join("\n")
                    .contains("item_4_device_capability_layer")
            )
            assertTrue(
                skillPack.getJSONObject("scope_contract")
                    .getJSONArray("required_items")
                    .join("\n")
                    .contains("item_8_agent_feedback_loop")
            )
            val skillText = skillPack.getJSONArray("skills").join("\n")
            assertTrue(skillText.contains("evidence_triage"))
            assertTrue(skillText.contains("physiology_and_stress_interpreter"))
            assertTrue(skillText.contains("battery_survival_planner"))
            assertTrue(skillText.contains("movement_cycling_zone2_coach"))
            assertTrue(skillText.contains("drive_payload_composer"))
            assertTrue(skillText.contains("multi_watch_capability_router"))
            assertTrue(skillText.contains("item_3_adaptive_battery_governor"))
            assertTrue(skillText.contains("item_6_personal_physiology_engine"))
            val watch5Card = watchByLabel(dashboard, "watch5")
            assertTrue(dashboard.getJSONObject("battery_simulation").getBoolean("ready_for_field_test"))
            val battery = watch5Card.getJSONObject("battery_energy")
            val displayCadence = battery.getJSONObject("display_cadence")
            assertEquals("pass", displayCadence.getString("status"))
            assertTrue(displayCadence.getBoolean("proven_60s_app_face_refresh"))
            assertEquals("pass", battery.getJSONObject("runtime_gaps").getString("status"))
            assertEquals(
                600_000.0,
                battery.getJSONObject("runtime_gaps").getDouble("mic_max_gap_ms"),
                0.001
            )
            val uploadTrickle = battery.getJSONObject("upload_trickle")
            assertEquals("pass", uploadTrickle.getString("status"))
            assertTrue(uploadTrickle.getBoolean("proven_trickle_budgeted"))
            assertEquals("pass", uploadTrickle.getJSONObject("upload_ceiling").getString("status"))
            assertTrue(uploadTrickle.getJSONObject("upload_ceiling").getBoolean("proven_30m_upload_ceiling"))
            assertEquals(4, uploadTrickle.getInt("drive_transfer_recording_upload_rows"))
            val chargingSuppression = battery.getJSONObject("charging_sensor_suppression")
            assertEquals("pass", chargingSuppression.getString("status"))
            assertEquals(4, chargingSuppression.getInt("suppressed_rows"))
            assertEquals(4, chargingSuppression.getInt("non_mic_sensor_tracking_false_rows"))
            val jsonlBudget = battery.getJSONObject("jsonl_budget")
            assertEquals("pass", jsonlBudget.getString("status"))
            assertEquals(420_000.0, jsonlBudget.getDouble("bytes_per_hour"), 0.001)
            assertEquals(180.0, jsonlBudget.getDouble("events_per_hour"), 0.001)
            assertEquals(16, jsonlBudget.getInt("compacted_rows"))
            assertTrue(jsonlBudget.getBoolean("agent_face_payload_compaction_expected"))
            assertEquals(12, jsonlBudget.getInt("agent_face_payload_compacted_rows"))
            assertEquals(
                4,
                jsonlBudget.getJSONObject("agent_face_payload_compaction_markers")
                    .getInt("dynamic_face_payload")
            )
            assertTrue(jsonlBudget.getJSONArray("top_event_bytes").join("\n").contains("stress"))
            assertEquals("pass", battery.getString("simulation_status"))
            assertTrue(battery.getBoolean("simulation_ready_for_field_test"))
            assertTrue(battery.getBoolean("simulation_charging_sensor_suppression_proven"))
            assertEquals(
                0,
                battery.getJSONArray("simulation_charging_sensor_suppression_blockers").length()
            )
            assertTrue(
                battery.getJSONArray("simulation_scenarios")
                    .join("\n")
                    .contains("critical_battery_survival")
            )
            val chargingScenario = simulationScenarioByName(
                battery,
                "charging_mic_only_sensor_suppression"
            )
            assertTrue(chargingScenario.getBoolean("mic_always_on"))
            assertFalse(chargingScenario.getBoolean("non_mic_sensor_tracking_enabled"))
            assertTrue(chargingScenario.getBoolean("charging_sensor_suppressed"))
            val physiology = watch5Card.getJSONObject("physiology")
            assertEquals("mature", physiology.getString("baseline_maturity"))
            assertEquals("ready_for_agent_planning", physiology.getString("calibration_state"))
            assertTrue(physiology.getJSONObject("calibration_signals").getBoolean("watch5_hrv_baseline"))
            assertEquals(8, physiology.getInt("physiology_stress_prior_rows"))
            assertEquals(5, physiology.getInt("stress_prior_rows"))
            assertEquals(
                "retained_last_known",
                physiology.getJSONObject("stress_prior_sources").keys().next()
            )
            assertEquals("recovery_observed", physiology.getJSONObject("sleep_recovery_context").getString("status"))
            assertEquals("observed", physiology.getJSONObject("eda_context").getString("status"))
            assertTrue(
                watch5Card.getJSONObject("data_completeness")
                    .getJSONObject("observed_signals")
                    .getBoolean("physiology_baseline")
            )
            assertTrue(
                watch5Card.getJSONObject("drive_control_plane")
                    .getJSONObject("standing_directive_feedback_keys")
                    .has("directive-battery-16h")
            )
            assertTrue(
                watch5Card.getJSONObject("feedback")
                    .getJSONObject("update_bundle_standing_directive_feedback_keys")
                    .has("directive-drive-control-plane-integrity")
            )
            assertTrue(
                watch5Card.getJSONObject("feedback")
                    .getJSONObject("update_bundle_standing_directive_required_signals")
                    .has("accepted_hrv_or_capability_gap")
            )
            val fieldProof = watch5Card.getJSONObject("field_proof")
            assertEquals("pass", fieldProof.getString("status"))
            assertEquals(18, fieldProof.getInt("requirement_count"))
            assertEquals(18, fieldProof.getInt("expected_requirement_count"))
            val sensorQuality = watch5Card.getJSONObject("sensor_quality")
            assertEquals("pass", sensorQuality.getJSONObject("runtime_gaps").getString("status"))
            val hrvQuality = sensorQuality.getJSONObject("hrv_quality")
            assertEquals("usable", hrvQuality.getString("state"))
            assertTrue(hrvQuality.getBoolean("quality_audit_ready"))
            assertEquals(4, hrvQuality.getInt("accepted_rows"))
            assertEquals(0.91, hrvQuality.getDouble("quality_average"), 0.001)
            assertEquals(
                6,
                sensorQuality.getJSONObject("raw_probe_evidence").getInt("reference_rows")
            )
            assertEquals(
                4,
                sensorQuality.getJSONObject("raw_probe_evidence")
                    .getJSONObject("reference_event_types")
                    .getInt("stress")
            )
            val cycling = watch5Card.getJSONObject("cycling")
            assertTrue(cycling.getBoolean("zone2_runtime_proven"))
            assertEquals("low", cycling.getString("false_positive_risk"))
            assertTrue(cycling.getJSONObject("evidence_channels").getInt("exercise") > 0)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun dashboardRejectsMixedChargingMicOnlyRuntimeProof() {
        val root = Files.createTempDirectory("agent-dashboard-mixed-charging").toFile()
        val watch5 = writeSummary(
            root,
            "watch5",
            withMixedChargingSensorSuppressionProof(summary(model = "SM-R920", samsung = true))
        )
        try {
            val run = runDashboard(
                "--summary-json",
                "--primary", "watch5",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(run.output, 0, run.exitCode)
            val dashboard = JSONObject(run.output)
            assertEquals("fail", itemStatus(dashboard, "item_5_per_watch_battery_energy_model"))
            val charging = watchByLabel(dashboard, "watch5")
                .getJSONObject("battery_energy")
                .getJSONObject("charging_sensor_suppression")
            assertEquals("fail", charging.getString("status"))
            val blockers = charging.getJSONArray("blockers").join("\n")
            assertTrue(blockers, blockers.contains("charging_sensor_suppression_policy_disabled"))
            assertTrue(blockers, blockers.contains("charging_sensor_unsuppressed_rows"))
            assertTrue(blockers, blockers.contains("charging_non_mic_sensor_enabled_rows"))
            assertTrue(blockers, blockers.contains("charging_mic_always_on_false_rows"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun strictDashboardFailsWhenWatch5SignalsAreMissing() {
        val root = Files.createTempDirectory("agent-dashboard-fail").toFile()
        val watch5 = writeSummary(
            root,
            "watch5",
            summary(model = "SM-R920", samsung = true).apply {
                put("hrv", JSONObject().put("accepted_rows", 0).put("rejected_rows", 4))
                put("samsung", JSONObject().put("heart_rate_continuous_ibi_packet_rows", 0))
                put(
                    "stress",
                    JSONObject()
                        .put("rows", 8)
                        .put("heart_rate_component_rows", 8)
                        .put("hrv_component_rows", 0)
                        .put("hrv_scored_component_rows", 0)
                )
                getJSONObject("drive")
                    .put("manifest_success_false", 1)
                    .put("manifest_verified_false", 1)
            }
        )
        try {
            val run = runDashboard(
                "--summary-json",
                "--strict",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(run.output, 1, run.exitCode)
            val dashboard = JSONObject(run.output)
            assertEquals("fail", dashboard.getString("overall_status"))
            assertEquals("fail", itemStatus(dashboard, "item_4_sensor_quality_scoring"))
            assertEquals("fail", itemStatus(dashboard, "item_7_data_completeness_audit"))
            assertEquals("fail", itemStatus(dashboard, "item_8_drive_control_plane_integrity"))
            assertFalse(dashboard.getBoolean("overall_ready_for_agent_planning"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun strictDashboardFailsWhenFieldProofFails() {
        val root = Files.createTempDirectory("agent-dashboard-field-proof").toFile()
        val watch5 = writeSummary(
            root,
            "watch5",
            summary(model = "SM-R920", samsung = true).apply {
                put("field_proof", failingFieldProof())
            }
        )
        try {
            val run = runDashboard(
                "--summary-json",
                "--strict",
                "--primary", "watch5",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(run.output, 1, run.exitCode)
            val dashboard = JSONObject(run.output)
            assertEquals("fail", dashboard.getString("overall_status"))
            assertEquals("fail", itemStatus(dashboard, "item_7_data_completeness_audit"))
            val watch5Card = watchByLabel(dashboard, "watch5")
            assertEquals("fail", watch5Card.getJSONObject("field_proof").getString("status"))
            val item7 = itemReport(dashboard, "item_7_data_completeness_audit")
            assertTrue(
                item7.getJSONObject("evidence")
                    .getJSONArray("field_proof_failing_watches")
                    .join("\n")
                    .contains("watch5")
            )
            assertTrue(
                dashboard.getJSONArray("recommended_agent_actions")
                    .join("\n")
                    .contains("collect_post_install_field_proof_requirements")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun strictDashboardFailsWhenFieldProofPassShapeIsMalformed() {
        val root = Files.createTempDirectory("agent-dashboard-field-proof-shape").toFile()
        val watch5 = writeSummary(
            root,
            "watch5",
            summary(model = "SM-R920", samsung = true).apply {
                put(
                    "field_proof",
                    JSONObject()
                        .put("schema_version", 1)
                        .put("role", "agent_export_field_proof_status")
                        .put(
                            "source_tracker",
                            "docs/AGENT_ITEMS_2_8_GOAL_TRACKER.md#field-proof-still-needed"
                        )
                        .put("status", "pass")
                        .put("requirement_count", 18)
                        .put("expected_requirement_count", 18)
                        .put("status_counts", JSONObject().put("pass", 18))
                        .put("failing_requirement_ids", JSONArray())
                        .put("warning_requirement_ids", JSONArray())
                )
            }
        )
        try {
            val run = runDashboard(
                "--summary-json",
                "--strict",
                "--primary", "watch5",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(run.output, 1, run.exitCode)
            val dashboard = JSONObject(run.output)
            val fieldProof = watchByLabel(dashboard, "watch5").getJSONObject("field_proof")
            assertEquals("fail", fieldProof.getString("status"))
            assertTrue(fieldProof.getJSONArray("shape_issues").join("\n").contains("requirement_ids_mismatch"))
            assertTrue(fieldProof.getJSONArray("shape_issues").join("\n").contains("requirements_by_id_mismatch"))
            assertEquals("fail", itemStatus(dashboard, "item_7_data_completeness_audit"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun strictDashboardRejectsPassingFieldProofWithTamperedEventFieldContract() {
        val root = Files.createTempDirectory("agent-dashboard-field-proof-contract").toFile()
        val fieldProof = passingFieldProof()
        val requirementId = "battery_attribution_every_runtime_row"
        val tampered = fieldProof.getJSONObject("requirements_by_id")
            .getJSONObject(requirementId)
            .put("event_types", JSONArray().put("wrong_event"))
            .put("required_fields", JSONArray().put("wrong_field"))
        val requirements = fieldProof.getJSONArray("requirements")
        for (index in 0 until requirements.length()) {
            if (requirements.getJSONObject(index).getString("id") == requirementId) {
                requirements.put(index, tampered)
            }
        }
        val watch5 = writeSummary(
            root,
            "watch5",
            summary(model = "SM-R920", samsung = true).put("field_proof", fieldProof)
        )
        try {
            val run = runDashboard(
                "--summary-json",
                "--strict",
                "--primary", "watch5",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(run.output, 1, run.exitCode)
            val dashboard = JSONObject(run.output)
            val report = watchByLabel(dashboard, "watch5").getJSONObject("field_proof")
            val shapeIssues = report.getJSONArray("shape_issues").join("\n")
            assertTrue(shapeIssues.contains("requirements_by_id_${requirementId}_event_types_mismatch"))
            assertTrue(shapeIssues.contains("requirements_by_id_${requirementId}_required_fields_mismatch"))
            assertEquals("fail", itemStatus(dashboard, "item_7_data_completeness_audit"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun strictDashboardFailsWhenPackageVersionProofIsStale() {
        val root = Files.createTempDirectory("agent-dashboard-stale-package").toFile()
        val watch5 = writeSummary(
            root,
            "watch5",
            summary(model = "SM-R920", samsung = true).apply {
                put("package_versions", stalePackageVersions())
            }
        )
        try {
            val run = runDashboard(
                "--summary-json",
                "--strict",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(run.output, 1, run.exitCode)
            val dashboard = JSONObject(run.output)
            assertEquals("fail", dashboard.getString("overall_status"))
            assertEquals("fail", itemStatus(dashboard, "item_7_data_completeness_audit"))
            val dataCompleteness = watchByLabel(dashboard, "watch5").getJSONObject("data_completeness")
            assertFalse(dataCompleteness.getJSONObject("observed_signals").getBoolean("package_versions_current"))
            assertTrue(
                dataCompleteness.getJSONArray("missing_required_signals")
                    .join("\n")
                    .contains("package_versions_current")
            )
            assertTrue(
                dataCompleteness.getJSONObject("package_versions")
                    .getJSONArray("blockers")
                    .join("\n")
                    .contains("app_version_name_stale")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun strictDashboardFailsWhenDriveControlPlaneIsMissing() {
        val root = Files.createTempDirectory("agent-dashboard-no-control").toFile()
        val watch5 = writeSummary(
            root,
            "watch5",
            summary(model = "SM-R920", samsung = true).apply {
                remove("agent_face_control_plane")
            }
        )
        try {
            val run = runDashboard(
                "--summary-json",
                "--strict",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(run.output, 1, run.exitCode)
            val dashboard = JSONObject(run.output)
            assertEquals("fail", dashboard.getString("overall_status"))
            assertEquals("fail", itemStatus(dashboard, "item_4_sensor_quality_scoring"))
            assertEquals("fail", itemStatus(dashboard, "item_7_data_completeness_audit"))
            assertEquals("fail", itemStatus(dashboard, "item_8_drive_control_plane_integrity"))
            assertTrue(dashboard.toString().contains("drive_control_plane"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun strictDashboardFailsWhenDriveRootHasDuplicateCommandCandidates() {
        val root = Files.createTempDirectory("agent-dashboard-drive-root-duplicates").toFile()
        val watch5 = writeSummary(
            root,
            "watch5",
            summary(model = "SM-R920", samsung = true).apply {
                put("drive_root", duplicateDriveRoot())
            }
        )
        try {
            val run = runDashboard(
                "--summary-json",
                "--strict",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(run.output, 1, run.exitCode)
            val dashboard = JSONObject(run.output)
            assertEquals("fail", dashboard.getString("overall_status"))
            assertEquals("fail", itemStatus(dashboard, "item_8_drive_control_plane_integrity"))
            val drive = watchByLabel(dashboard, "watch5").getJSONObject("drive_control_plane")
            assertEquals("fail", drive.getString("status"))
            val blockers = drive.getJSONArray("drive_root_blockers").join("\n")
            assertTrue(blockers.contains("duplicate_agent_face_json"))
            assertTrue(blockers.contains("stale_local_agent_face_json"))
            assertTrue(blockers.contains("drive_root_payload_invalid"))
            assertTrue(blockers.contains("oversize_drive_background"))
            assertTrue(blockers.contains("duplicate_referenced_drive_background"))
            assertTrue(blockers.contains("stale_local_drive_background"))
            assertTrue(blockers.contains("active_command_manifest_status_not_ready"))
            assertTrue(blockers.contains("active_command_manifest_ready_false"))
            assertFalse(drive.getBoolean("agent_face_contract_valid"))
            assertEquals(5, drive.getInt("agent_face_json_drive_search_count"))
            assertFalse(drive.getBoolean("agent_face_json_size_matches_latest_drive_search"))
            assertEquals(2, drive.getInt("referenced_background_drive_search_count"))
            assertFalse(drive.getBoolean("referenced_background_size_matches_latest_drive_search"))
            assertEquals(
                "cleanup_required",
                drive.getJSONObject("active_command_manifest").getString("status")
            )
            val cleanup = drive.getJSONObject("drive_root_cleanup_plan")
            assertEquals("cleanup_required", cleanup.getString("status"))
            assertTrue(
                cleanup.getJSONArray("required_actions")
                    .join("\n")
                    .contains("archive_duplicate_drive_root_files_except_keep_candidates")
            )
            assertEquals(
                "drive-newest",
                cleanup.getJSONObject("canonical_agent_face_json").getString("id")
            )
            assertEquals(
                4,
                cleanup.getJSONArray("duplicate_name_actions")
                    .getJSONObject(0)
                    .getInt("archive_count")
            )
            assertTrue(
                dashboard.getJSONArray("recommended_agent_actions")
                    .join("\n")
                    .contains("execute_drive_root_cleanup_plan")
            )
            assertTrue(
                dashboard.getJSONArray("item_reports")
                    .join("\n")
                    .contains("drive_root_blockers_by_watch")
            )
            assertTrue(
                dashboard.getJSONArray("item_reports")
                    .join("\n")
                    .contains("drive_root_cleanup_plan_by_watch")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun strictDashboardFailsWhenWatchRejectedAgentFaceDrivePayload() {
        val root = Files.createTempDirectory("agent-dashboard-agent-face-rejection").toFile()
        val watch5 = writeSummary(
            root,
            "watch5",
            summary(model = "SM-R920", samsung = true).apply {
                put("agent_face_rejection", agentFaceRejectionSummary())
            }
        )
        try {
            val run = runDashboard(
                "--summary-json",
                "--strict",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(run.output, 1, run.exitCode)
            val dashboard = JSONObject(run.output)
            assertEquals("fail", itemStatus(dashboard, "item_8_drive_control_plane_integrity"))
            val drive = watchByLabel(dashboard, "watch5").getJSONObject("drive_control_plane")
            assertTrue(drive.getBoolean("agent_face_rejection_present"))
            assertTrue(
                drive.getJSONArray("drive_root_blockers")
                    .join("\n")
                    .contains("agent_face_payload_rejected_on_watch")
            )
            assertEquals(
                "publish_valid_agent_drive_payload",
                drive.getJSONObject("agent_face_rejection_latest").getString("action_required")
            )
            assertTrue(
                dashboard.getJSONArray("recommended_agent_actions")
                    .join("\n")
                    .contains("publish_valid_agent_drive_payload")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun dashboardAcceptsRuntimeVerifiedDriveBackgroundStatusAsObservedSignal() {
        val root = Files.createTempDirectory("agent-dashboard-background-status").toFile()
        val watch5 = writeSummary(
            root,
            "watch5",
            summary(model = "SM-R920", samsung = true).apply {
                getJSONObject("drive")
                    .put("manifest_kinds", JSONObject())
                    .put("operations", JSONObject())
                    .put("manifest_operations", JSONObject().put("recording_upload", 4))
                    .put(
                        "background_status",
                        JSONObject()
                            .put("verified", true)
                            .put("status_rows", 3)
                            .put("requested_name", "agent_face_background.png")
                            .put("metadata_name", "agent_face_background.png")
                            .put("metadata_size_bytes", 4722)
                            .put("background_file_bytes", 4722)
                            .put("valid_drive_name", true)
                            .put("source_drive", true)
                            .put("background_file_matches_drive_size", true)
                    )
            }
        )
        try {
            val run = runDashboard(
                "--summary-json",
                "--strict",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(run.output, 0, run.exitCode)
            val dashboard = JSONObject(run.output)
            assertEquals("pass", itemStatus(dashboard, "item_7_data_completeness_audit"))
            val watch = watchByLabel(dashboard, "watch5")
            assertTrue(
                watch.getJSONObject("data_completeness")
                    .getJSONObject("observed_signals")
                    .getBoolean("drive_background_or_agent_face")
            )
            val drive = watch.getJSONObject("drive_control_plane")
            assertTrue(drive.getBoolean("background_or_agent_face_evidence"))
            assertEquals(1, drive.getInt("background_verified_status_rows"))
            assertEquals(3, drive.getInt("background_status_rows"))
            assertTrue(drive.getJSONObject("background_status").getBoolean("verified"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun strictDashboardFailsWhenRuntimeGapExceedsMicContinuityLimit() {
        val root = Files.createTempDirectory("agent-dashboard-runtime-gap").toFile()
        val watch5 = writeSummary(
            root,
            "watch5",
            summary(model = "SM-R920", samsung = true).apply {
                getJSONObject("mic").put("max_evidence_gap_ms", 1_200_000)
                put(
                    "runtime_gaps",
                    JSONObject()
                        .put("diagnostic_rows", 1)
                        .put("diagnostic_channels", JSONObject().put("mic_heartbeat", 1))
                        .put("diagnostic_reasons", JSONObject().put("mic_heartbeat_resume_after_gap", 1))
                        .put("diagnostic_gap_ms", JSONObject().put("count", 1).put("max", 1_200_000))
                        .put("diagnostic_exceeds_mic_limit_true", 1)
                        .put("global", JSONObject().put("max_gap_ms", 1_200_000))
                        .put("mic", JSONObject().put("max_gap_ms", 1_200_000))
                        .put("movement", JSONObject().put("max_gap_ms", 1_200_000))
                        .put(
                            "event_types",
                            JSONArray().put(
                                JSONObject()
                                    .put("type", "stress")
                                    .put("max_gap_ms", 1_200_000)
                                    .put("points", 2)
                            )
                        )
                )
            }
        )
        try {
            val run = runDashboard(
                "--summary-json",
                "--strict",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(run.output, 1, run.exitCode)
            val dashboard = JSONObject(run.output)
            assertEquals("fail", itemStatus(dashboard, "item_5_per_watch_battery_energy_model"))
            val runtimeGaps = watchByLabel(dashboard, "watch5")
                .getJSONObject("battery_energy")
                .getJSONObject("runtime_gaps")
            assertEquals("fail", runtimeGaps.getString("status"))
            assertTrue(
                runtimeGaps.getJSONArray("blockers")
                    .join("\n")
                    .contains("runtime_gap_diagnostic_exceeds_mic_limit")
            )
            assertEquals(
                1_200_000.0,
                runtimeGaps.getJSONArray("top_event_type_gaps")
                    .getJSONObject(0)
                    .getDouble("max_gap_ms"),
                0.001
            )
            assertEquals(
                2,
                runtimeGaps.getJSONArray("top_event_type_gaps")
                    .getJSONObject(0)
                    .getInt("gap_count")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun strictDashboardFailsWhenWatchfaceTraceIsNotDriveBacked() {
        val root = Files.createTempDirectory("agent-dashboard-no-drive-trace").toFile()
        val watch5 = writeSummary(
            root,
            "watch5",
            summary(model = "SM-R920", samsung = true).apply {
                getJSONObject("watchface_decision_trace")
                    .put("payload_drive_backed_rows", 0)
                    .put("payload_expired_rows", 0)
            }
        )
        try {
            val run = runDashboard(
                "--summary-json",
                "--strict",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(run.output, 1, run.exitCode)
            val dashboard = JSONObject(run.output)
            assertEquals("fail", dashboard.getString("overall_status"))
            assertEquals("fail", itemStatus(dashboard, "item_2_feedback_dashboard"))
            assertEquals("fail", itemStatus(dashboard, "item_7_data_completeness_audit"))
            assertTrue(dashboard.toString().contains("missing_drive_backed_payload"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun dashboardWarnsWhenPhysiologyBaselineIsTooThinForAgent() {
        val root = Files.createTempDirectory("agent-dashboard-thin-baseline").toFile()
        val watch5 = writeSummary(
            root,
            "watch5",
            summary(model = "SM-R920", samsung = true).apply {
                put("duration_hours", 0.5)
                getJSONObject("agent_executor")
                    .put("physiology_evidence_rows", 0)
                    .put("physiology_confidence_positive_rows", 0)
            }
        )
        try {
            val run = runDashboard(
                "--summary-json",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(run.output, 0, run.exitCode)
            val dashboard = JSONObject(run.output)
            assertEquals("warn", itemStatus(dashboard, "item_3_personalized_physiology_baselines"))
            assertEquals("fail", itemStatus(dashboard, "item_7_data_completeness_audit"))
            val physiology = watchByLabel(dashboard, "watch5").getJSONObject("physiology")
            assertEquals("developing", physiology.getString("baseline_maturity"))
            assertTrue(physiology.getJSONArray("missing").join("\n").contains("baseline_duration"))
            assertTrue(physiology.getJSONArray("missing").join("\n").contains("physiology_confidence"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun dashboardDoesNotAcceptCyclingFaceWithoutExactZone2Proof() {
        val root = Files.createTempDirectory("agent-dashboard-zone2-proof").toFile()
        val watch5 = writeSummary(
            root,
            "watch5",
            summary(model = "SM-R920", samsung = true).apply {
                getJSONObject("movement")
                    .put("zone2_exact_heart_rate_rows", 0)
                    .put("zone2_target_band_rows", 0)
                    .put("zone2_payload_target_rows", 0)
                    .put("zone2_runtime_rows", 0)
            }
        )
        try {
            val run = runDashboard(
                "--summary-json",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(run.output, 0, run.exitCode)
            val dashboard = JSONObject(run.output)
            assertEquals("warn", itemStatus(dashboard, "item_6_stronger_cycling_detection"))
            val cycling = watchByLabel(dashboard, "watch5").getJSONObject("cycling")
            assertFalse(cycling.getBoolean("zone2_runtime_proven"))
            assertEquals(0, cycling.getInt("zone2_runtime_rows"))
            assertEquals(0, cycling.getJSONObject("evidence_channels").getInt("zone2_exact_hr"))
            val blockers = cycling.getJSONArray("zone2_proof_blockers").join("\n")
            assertTrue(blockers.contains("zone2_exact_heart_rate_rows_missing"))
            assertTrue(blockers.contains("zone2_target_band_rows_missing"))
            assertTrue(blockers.contains("zone2_payload_target_rows_missing"))
            assertTrue(blockers.contains("zone2_runtime_rows_missing"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun dashboardRejectsSelfProvingZone2FaceWithoutTrustedCyclingContext() {
        val root = Files.createTempDirectory("agent-dashboard-zone2-trusted-context").toFile()
        val watch5 = writeSummary(
            root,
            "watch5",
            summary(model = "SM-R920", samsung = true).apply {
                getJSONObject("movement")
                    .put("explicit_biking_rows", 0)
                    .put("inferred_cycling_candidate_rows", 3)
                    .put("cycling_inferred_evidence_rows", 0)
                    .put("activity_states", JSONObject())
                    .put("exercise_types", JSONObject())
                    .put("biking_face_rows", 2)
                    .put("zone2_exact_heart_rate_rows", 2)
                    .put("zone2_target_band_rows", 2)
                    .put("zone2_guidance_rows", 2)
                    .put("zone2_payload_target_rows", 2)
                    .put("zone2_runtime_rows", 2)
                getJSONObject("agent_executor")
                    .put("movement_modes", JSONObject().put("Still", 64))
                    .put("movement_sources", JSONObject().put("face_only", 64))
            }
        )
        try {
            val run = runDashboard(
                "--summary-json",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(run.output, 0, run.exitCode)
            val dashboard = JSONObject(run.output)
            assertEquals("warn", itemStatus(dashboard, "item_6_stronger_cycling_detection"))
            val cycling = watchByLabel(dashboard, "watch5").getJSONObject("cycling")
            assertFalse(cycling.getBoolean("zone2_runtime_proven"))
            assertEquals(0, cycling.getInt("trusted_cycling_rows"))
            assertEquals(2, cycling.getInt("biking_face_rows"))
            assertTrue(
                cycling.getJSONArray("zone2_proof_blockers")
                    .join("\n")
                    .contains("trusted_cycling_context_missing")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun dashboardTreatsActiveUnknownAsMovementFalsePositiveRisk() {
        val root = Files.createTempDirectory("agent-dashboard-active-unknown").toFile()
        val watch5 = writeSummary(
            root,
            "watch5",
            summary(model = "SM-R920", samsung = true).apply {
                getJSONObject("movement")
                    .put("observed_rate_rows", 0)
                    .put("explicit_biking_rows", 0)
                    .put("cycling_inferred_evidence_rows", 0)
                    .put("biking_face_rows", 0)
                    .put("zone2_exact_heart_rate_rows", 0)
                    .put("zone2_target_band_rows", 0)
                    .put("zone2_payload_target_rows", 0)
                    .put("zone2_runtime_rows", 0)
                    .put("active_true", 0)
                    .put("exercise_types", JSONObject())
                getJSONObject("agent_executor")
                    .put("movement_modes", JSONObject().put("ActiveUnknown", 12))
            }
        )
        try {
            val run = runDashboard(
                "--summary-json",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(run.output, 0, run.exitCode)
            val dashboard = JSONObject(run.output)
            assertEquals("warn", itemStatus(dashboard, "item_6_stronger_cycling_detection"))
            val cycling = watchByLabel(dashboard, "watch5").getJSONObject("cycling")
            assertFalse(cycling.getBoolean("zone2_runtime_proven"))
            assertEquals("high", cycling.getString("false_positive_risk"))
            assertEquals(12, cycling.getInt("executor_generic_active_rows"))
            assertEquals(12, cycling.getInt("generic_active_rows"))
            assertTrue(
                cycling.getJSONArray("false_positive_risk_reasons")
                    .join("\n")
                    .contains("active_unknown_without_trusted_cycling")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun dashboardSurfacesLowConfidenceHrvWithoutDroppingAcceptedRmssd() {
        val root = Files.createTempDirectory("agent-dashboard-low-hrv-quality").toFile()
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
                    .put("hrv_score", JSONObject().put("count", 32).put("average", 54.0))
                    .put("hrv_quality_weight", JSONObject().put("count", 32).put("average", 0.24))
                    .put("hrv_diagnostic_adjustment", JSONObject().put("count", 32).put("average", -0.18))
                    .put("hrv_weight", JSONObject().put("count", 32).put("average", 0.15))
            }
        )
        try {
            val run = runDashboard(
                "--summary-json",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(run.output, 0, run.exitCode)
            val dashboard = JSONObject(run.output)
            assertEquals("fail", itemStatus(dashboard, "item_4_sensor_quality_scoring"))
            assertEquals("pass", itemStatus(dashboard, "item_7_data_completeness_audit"))
            val watch5Card = watchByLabel(dashboard, "watch5")
            val sensorQuality = watch5Card.getJSONObject("sensor_quality")
            assertTrue(sensorQuality.getJSONObject("scores").getInt("hrv") < 60)
            val hrvQuality = sensorQuality.getJSONObject("hrv_quality")
            assertEquals("low_confidence_retained", hrvQuality.getString("state"))
            assertTrue(hrvQuality.getBoolean("quality_audit_ready"))
            assertTrue(hrvQuality.getBoolean("retained_low_confidence"))
            assertEquals(8, hrvQuality.getInt("accepted_rows"))
            assertTrue(hrvQuality.getJSONArray("flags").join("\n").contains("sensor_gap_reset_churn_high"))
            assertTrue(
                watch5Card.getJSONObject("data_completeness")
                    .getJSONObject("observed_signals")
                    .getBoolean("hrv_quality_audit")
            )
            assertTrue(sensorQuality.getJSONArray("reasons").join("\n").contains("hrv_quality_average_0.31"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun dashboardFailsDataCompletenessWhenAcceptedHrvLacksQualityAuditFields() {
        val root = Files.createTempDirectory("agent-dashboard-hrv-quality-missing").toFile()
        val watch5 = writeSummary(
            root,
            "watch5",
            summary(model = "SM-R920", samsung = true).apply {
                getJSONObject("hrv").remove("low_confidence_rr_count")
                getJSONObject("stress").remove("hrv_diagnostic_adjustment")
            }
        )
        try {
            val run = runDashboard(
                "--summary-json",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(run.output, 0, run.exitCode)
            val dashboard = JSONObject(run.output)
            assertEquals("fail", itemStatus(dashboard, "item_7_data_completeness_audit"))
            val hrvQuality = watchByLabel(dashboard, "watch5")
                .getJSONObject("sensor_quality")
                .getJSONObject("hrv_quality")
            assertFalse(hrvQuality.getBoolean("quality_audit_ready"))
            val missing = hrvQuality.getJSONArray("quality_audit_missing_fields").join("\n")
            assertTrue(missing.contains("hrv_low_confidence_rr_count"))
            assertTrue(missing.contains("stress_hrv_diagnostic_adjustment"))
            assertTrue(hrvQuality.getJSONArray("flags").join("\n").contains("hrv_quality_audit_missing"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun dashboardFailsBatteryModelWhenJsonlBudgetIsOverTarget() {
        val root = Files.createTempDirectory("agent-dashboard-jsonl-budget").toFile()
        val watch5 = writeSummary(
            root,
            "watch5",
            summary(model = "SM-R920", samsung = true).apply {
                put("bytes_per_hour_exact", 2_400_000.0)
                put("event_rate_per_hour_exact", 520.0)
                put("health_evidence_compaction", JSONObject().put("compacted_rows", 0))
                put("agent_face_payload_compaction", JSONObject().put("compacted_rows", 0))
                getJSONObject("event_rates_per_hour")
                    .put("samsung_heart_rate_continuous", 175.0)
                    .put("stress", 60.0)
                    .put("agent_update_bundle", 18.0)
                put(
                    "top_event_type_bytes",
                    JSONArray()
                        .put(
                            JSONObject()
                                .put("type", "stress")
                                .put("bytes", 18_157_402)
                                .put("bytes_per_hour_exact", 856_000.0)
                                .put("count", 1_255)
                                .put("average_bytes", 14_468.0)
                        )
                        .put(
                            JSONObject()
                                .put("type", "agent_update_bundle")
                                .put("bytes", 11_455_587)
                                .put("bytes_per_hour_exact", 540_800.0)
                                .put("count", 357)
                                .put("average_bytes", 32_088.0)
                        )
                )
            }
        )
        try {
            val run = runDashboard(
                "--summary-json",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(run.output, 0, run.exitCode)
            val dashboard = JSONObject(run.output)
            assertEquals("fail", itemStatus(dashboard, "item_5_per_watch_battery_energy_model"))
            val budget = watchByLabel(dashboard, "watch5")
                .getJSONObject("battery_energy")
                .getJSONObject("jsonl_budget")
            assertEquals("fail", budget.getString("status"))
            assertTrue(budget.getJSONArray("blockers").join("\n").contains("health_jsonl_bytes_over_budget"))
            assertTrue(budget.getJSONArray("blockers").join("\n").contains("derived_health_compaction_missing"))
            assertTrue(budget.getBoolean("agent_face_payload_compaction_expected"))
            assertTrue(
                budget.getJSONArray("warnings").join("\n")
                    .contains("agent_face_payload_compaction_missing")
            )
            assertTrue(budget.getJSONArray("top_event_rates").join("\n").contains("samsung_heart_rate_continuous"))
            val topBytes = budget.getJSONArray("top_event_bytes").join("\n")
            assertTrue(topBytes.contains("stress"))
            assertTrue(topBytes.contains("18157402"))
            assertTrue(topBytes.contains("agent_update_bundle"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun dashboardFailsBatteryModelWhenDisplayCadenceIsStillThirtySeconds() {
        val root = Files.createTempDirectory("agent-dashboard-display-cadence").toFile()
        val watch5 = writeSummary(
            root,
            "watch5",
            summary(model = "SM-R920", samsung = true).apply {
                put(
                    "battery_profile",
                    JSONObject()
                        .put(
                            "latest",
                            JSONObject()
                                .put("battery_profile_name", "16h_mic_always_on")
                                .put("agent_face_render_interval_ms", 30_000)
                                .put("main_activity_refresh_ms", 30_000)
                        )
                        .put(
                            "counts",
                            JSONObject()
                                .put("battery_profile_name", JSONObject().put("16h_mic_always_on", 16))
                                .put("agent_face_render_interval_ms", JSONObject().put("30000", 16))
                                .put("main_activity_refresh_ms", JSONObject().put("30000", 16))
                        )
                )
            }
        )
        try {
            val run = runDashboard(
                "--summary-json",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(run.output, 0, run.exitCode)
            val dashboard = JSONObject(run.output)
            assertEquals("fail", itemStatus(dashboard, "item_5_per_watch_battery_energy_model"))
            val cadence = watchByLabel(dashboard, "watch5")
                .getJSONObject("battery_energy")
                .getJSONObject("display_cadence")
            assertEquals("fail", cadence.getString("status"))
            assertFalse(cadence.getBoolean("proven_60s_app_face_refresh"))
            assertTrue(
                cadence.getJSONArray("blockers").join("\n")
                    .contains("agent_face_render_interval_ms_latest_30000_expected_60000")
            )
            assertTrue(
                cadence.getJSONArray("blockers").join("\n")
                    .contains("main_activity_refresh_ms_latest_30000_expected_60000")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun dashboardFailsBatteryModelWhenRecordingUploadBurstIsUnbudgeted() {
        val root = Files.createTempDirectory("agent-dashboard-upload-trickle").toFile()
        val watch5 = writeSummary(
            root,
            "watch5",
            summary(model = "SM-R920", samsung = true).apply {
                val drive = getJSONObject("drive")
                drive.put("recording_upload_budget_rows", 0)
                drive.put("recording_upload_strategies", JSONObject())
                drive.put("drive_transfer_attribution_rows", 0)
                drive.put("drive_transfer_recording_upload_rows", 0)
                drive.put("manifest_operations", JSONObject().put("recording_upload", 73))
                drive.put(
                    "manifest_local_bytes_by_operation",
                    JSONObject().put("recording_upload", 694_989_520)
                )
            }
        )
        try {
            val run = runDashboard(
                "--summary-json",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(run.output, 0, run.exitCode)
            val dashboard = JSONObject(run.output)
            assertEquals("fail", itemStatus(dashboard, "item_5_per_watch_battery_energy_model"))
            val uploadTrickle = watchByLabel(dashboard, "watch5")
                .getJSONObject("battery_energy")
                .getJSONObject("upload_trickle")
            assertEquals("fail", uploadTrickle.getString("status"))
            assertEquals(73, uploadTrickle.getInt("legacy_recording_upload_manifest_rows"))
            assertEquals(694_989_520, uploadTrickle.getInt("legacy_recording_upload_manifest_bytes"))
            val blockers = uploadTrickle.getJSONArray("blockers").join("\n")
            assertTrue(blockers.contains("recording_upload_budget_rows_missing"))
            assertTrue(blockers.contains("recording_upload_transfer_attribution_missing_for_uploads"))
            assertTrue(blockers.contains("legacy_recording_upload_burst_unbudgeted"))
            assertTrue(blockers.contains("legacy_recording_upload_bytes_unattributed"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun dashboardFailsBatteryModelWhenAnyDriveUploadLaneExceedsThirtyMinutes() {
        val root = Files.createTempDirectory("agent-dashboard-upload-ceiling").toFile()
        val watch5 = writeSummary(
            root,
            "watch5",
            summary(model = "SM-R920", samsung = true).apply {
                getJSONObject("battery_profile")
                    .getJSONObject("latest")
                    .put("health_upload_interval_ms", 3_600_000)
                getJSONObject("battery_profile")
                    .getJSONObject("counts")
                    .put("health_upload_interval_ms", JSONObject().put("1800000", 8).put("3600000", 1))
            }
        )
        try {
            val run = runDashboard(
                "--summary-json",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(run.output, 0, run.exitCode)
            val dashboard = JSONObject(run.output)
            assertEquals("fail", itemStatus(dashboard, "item_5_per_watch_battery_energy_model"))
            val uploadTrickle = watchByLabel(dashboard, "watch5")
                .getJSONObject("battery_energy")
                .getJSONObject("upload_trickle")
            assertEquals("fail", uploadTrickle.getString("status"))
            val uploadCeiling = uploadTrickle.getJSONObject("upload_ceiling")
            assertEquals("fail", uploadCeiling.getString("status"))
            assertFalse(uploadCeiling.getBoolean("proven_30m_upload_ceiling"))
            val blockers = uploadCeiling.getJSONArray("blockers").join("\n")
            assertTrue(blockers.contains("health_upload_interval_ms_latest_3600000_exceeds_1800000"))
            assertTrue(blockers.contains("health_upload_interval_ms_observed_3600000_exceeds_1800000"))
        } finally {
            root.deleteRecursively()
        }
    }

    private fun runDashboard(vararg args: String): RunResult {
        val script = File("../skills/clawhark-watch/scripts/agent_intelligence_dashboard.py").absoluteFile
        val outputFile = Files.createTempFile("agent-dashboard-output", ".txt").toFile()
        try {
            val run = ScriptProcessRunner.run(
                description = "Agent intelligence dashboard",
                timeoutSeconds = 20,
                command = listOf("python3", script.path) + args.toList(),
                outputFile = outputFile,
                deleteOutput = false
            )
            return RunResult(
                exitCode = run.exitCode,
                output = run.output
            )
        } finally {
            outputFile.delete()
        }
    }

    private fun itemStatus(dashboard: JSONObject, id: String): String {
        return itemReport(dashboard, id).getString("status")
    }

    private fun itemReport(dashboard: JSONObject, id: String): JSONObject {
        val reports = dashboard.getJSONArray("item_reports")
        for (index in 0 until reports.length()) {
            val report = reports.getJSONObject(index)
            if (report.getString("id") == id) return report
        }
        throw AssertionError("missing report $id in $dashboard")
    }

    private fun watchByLabel(dashboard: JSONObject, label: String): JSONObject {
        val watches = dashboard.getJSONArray("watches")
        for (index in 0 until watches.length()) {
            val watch = watches.getJSONObject(index)
            if (watch.getString("label") == label) return watch
        }
        throw AssertionError("missing watch $label in $dashboard")
    }

    private fun simulationScenarioByName(battery: JSONObject, name: String): JSONObject {
        val scenarios = battery.getJSONArray("simulation_scenarios")
        for (index in 0 until scenarios.length()) {
            val scenario = scenarios.getJSONObject(index)
            if (scenario.getString("name") == name) return scenario
        }
        throw AssertionError("missing battery simulation scenario $name in $battery")
    }

    private fun writeSummary(root: File, name: String, summary: JSONObject): File {
        val file = File(root, "$name.summary.json")
        file.writeText(summary.toString())
        return file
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
                "top_event_type_bytes",
                JSONArray()
                    .put(
                        JSONObject()
                            .put("type", "stress")
                            .put("bytes", 140_000)
                            .put("bytes_per_hour_exact", 8_750.0)
                            .put("count", 60)
                            .put("average_bytes", 2_333.3)
                    )
            )
            .put(
                "mic",
                JSONObject()
                    .put("rows", 64)
                    .put("healthy", true)
                    .put("continuous", true)
                    .put("max_evidence_gap_ms", 600_000)
                    .put("mic_silenced_true", 0)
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
                    .put("rows", 16)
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
                    .put("account_rows", 8)
                    .put("account_emails", JSONObject().put("watch-owner@example.com", 8))
                    .put("manifest_rows", 4)
                    .put("manifest_verified_true", 4)
                    .put("manifest_success_false", 0)
                    .put("manifest_verified_false", 0)
                    .put("manifest_operations", JSONObject().put("recording_upload", 4))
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
            .put(
                "agent_face_control_plane",
                JSONObject()
                    .put("rows", 8)
                    .put("control_plane_verified_true", 8)
                    .put("control_plane_verified_false", 0)
                    .put("payload_fingerprint_declared_true", 8)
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
                    .put("unique_decision_ids", 2)
                    .put("standing_directive_rows", 8)
                    .put(
                        "standing_directive_names",
                        JSONObject()
                            .put("always_on_microphone", 8)
                            .put("sensor_quality_and_stress", 8)
                            .put("cycling_zone_2", 8)
                            .put("multi_watch_data_completeness", 8)
                            .put("battery_16h", 8)
                            .put("drive_control_plane_integrity", 8)
                    )
                    .put(
                        "standing_directive_required_signals",
                        JSONObject()
                            .put("mic_contract", 8)
                            .put("accepted_hrv_or_capability_gap", 8)
                            .put("trusted_cycling_context", 8)
                            .put("payload_fingerprint_verified", 8)
                    )
                    .put(
                        "standing_directive_feedback_keys",
                        JSONObject()
                            .put("directive-always-on-microphone", 8)
                            .put("directive-sensor-quality-and-stress", 8)
                            .put("directive-cycling-zone-2", 8)
                            .put("directive-battery-16h", 8)
                    )
            )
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
                "agent_face_payload_compaction",
                JSONObject()
                    .put("compacted_rows", 12)
                    .put("compaction_versions", JSONObject().put("1", 12))
                    .put(
                        "event_types",
                        JSONObject()
                            .put("agent_update_bundle", 4)
                            .put("dynamic_face", 4)
                            .put("complication_insight", 4)
                    )
                    .put(
                        "markers",
                        JSONObject()
                            .put("agent_update_bundle", 4)
                            .put("dynamic_face_payload", 4)
                            .put("complication_payload", 4)
                    )
                    .put(
                        "omitted_sources",
                        JSONObject()
                            .put("watchface_decision_trace_evidence", 12)
                            .put("agent_face_items", 12)
                    )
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
            .put(
                "samsung",
                JSONObject()
                    .put("heart_rate_continuous_ibi_packet_rows", if (samsung) 40 else 0)
                    .put("heart_rate_tracker_started_rows", if (samsung) 1 else 0)
                    .put("raw_sensor_probe_rows", if (samsung) 12 else 0)
                    .put("raw_sensor_probe_value_rows", if (samsung) 8 else 0)
                    .put("raw_sensor_probe_reference_rows", if (samsung) 6 else 0)
                    .put(
                        "raw_sensor_probe_reference_event_types",
                        if (samsung) {
                            JSONObject().put("stress", 4).put("dynamic_face", 2)
                        } else {
                            JSONObject()
                        }
                    )
                    .put(
                        "raw_sensor_probe_reference_value_sensors",
                        if (samsung) {
                            JSONObject().put("Samsung HR Raw Sensor", 6)
                        } else {
                            JSONObject()
                        }
                    )
            )
            .put(
                "movement",
                JSONObject()
                    .put("rows", 16)
                    .put("observed_rate_rows", 10)
                    .put("explicit_biking_rows", if (samsung) 2 else 0)
                    .put("cycling_inferred_evidence_rows", if (samsung) 1 else 0)
                    .put("biking_face_rows", if (samsung) 2 else 0)
                    .put("zone2_exact_heart_rate_rows", if (samsung) 2 else 0)
                    .put("zone2_target_band_rows", if (samsung) 2 else 0)
                    .put("zone2_guidance_rows", if (samsung) 2 else 0)
                    .put("zone2_payload_target_rows", if (samsung) 2 else 0)
                    .put("zone2_runtime_rows", if (samsung) 2 else 0)
                    .put("active_true", if (samsung) 2 else 0)
                    .put("exercise_types", if (samsung) JSONObject().put("BIKING", 2) else JSONObject())
                    .put("steps_per_min_observed", JSONObject().put("count", if (samsung) 2 else 1))
                    .put("distance_m_per_min_observed", JSONObject().put("count", if (samsung) 2 else 0))
                    .put("calories_per_min_observed", JSONObject().put("count", if (samsung) 2 else 0))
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
                    .put("eda_component_rows", if (samsung) 4 else 0)
                    .put("prior_rows", 5)
                    .put("prior_weight", JSONObject().put("count", 5).put("average", 0.32))
                    .put("prior_age_ms", JSONObject().put("count", 5).put("average", 240_000.0))
                    .put("prior_sources", JSONObject().put("retained_last_known", 5))
            )
            .put(
                "runtime_recovery",
                JSONObject()
                    .put("rows", 4)
                    .put("reasons", JSONObject().put("fresh_health_snapshot", 4))
            )
            .put(
                "agent_executor",
                JSONObject()
                    .put("rows", 64)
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
                    .put("physiology_states", JSONObject().put("Recovered", 64))
                    .put("physiology_primary_drivers", JSONObject().put("hrv", 64))
                    .put("physiology_confidence_positive_rows", 64)
                    .put("physiology_evidence_rows", 64)
                    .put("physiology_fresh_signal_rows", 64)
                    .put("physiology_component_score_rows", 64)
                    .put("physiology_heart_rate_score_rows", 64)
                    .put("physiology_hrv_score_rows", if (samsung) 64 else 0)
                    .put("physiology_stress_model_score_rows", 64)
                    .put("physiology_stress_prior_rows", 8)
                    .put("physiology_stress_prior_weight_pct", JSONObject().put("count", 8).put("average", 32.0))
                    .put("physiology_stress_prior_age_min", JSONObject().put("count", 8).put("average", 4.0))
                    .put("physiology_fresh_signal_count", JSONObject().put("count", 64).put("average", if (samsung) 3.0 else 2.0))
                    .put("physiology_heart_rate_baseline_maturity", JSONObject().put("count", 64).put("average", 1.0))
                    .put("physiology_hrv_baseline_maturity", JSONObject().put("count", 64).put("average", if (samsung) 1.0 else 0.0))
                    .put("movement_modes", JSONObject().put(if (samsung) "Cycling" else "Still", 64))
            )
            .put("agent_update_bundle", updateBundle())
            .put("agent_overlay_audit", JSONObject().put("rows", 4))
            .put("watchface_decision_trace", watchfaceDecisionTrace())
            .put("priority_feedback", JSONObject().put("events", 8).put("keys", 4))
    }

    private fun duplicateDriveRoot(): JSONObject {
        return JSONObject()
            .put("present", true)
            .put("drive_root_search_present", true)
            .put("agent_face_json_present", true)
            .put("agent_face_json_bytes", 476)
            .put("agent_face_json_sha256", "abc123")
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
            .put("latest_referenced_background_drive_modified_time", "2026-05-27T06:12:34.195Z")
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
            .put(
                "active_command_manifest",
                JSONObject()
                    .put("status", "cleanup_required")
                    .put("ready", false)
                    .put("agent_face_json", JSONObject().put("local_sha256", "abc123"))
            )
            .put("drive_root_cleanup_plan", duplicateDriveRootCleanupPlan())
    }

    private fun agentFaceRejectionSummary(): JSONObject {
        return JSONObject()
            .put("present", true)
            .put("rows", 1)
            .put("marker_present", true)
            .put(
                "latest",
                JSONObject()
                    .put("rejected_at_ms", 123_456L)
                    .put("reason", "agent_face.json is not publishable to the watch: control plane fields")
                    .put("action_required", "publish_valid_agent_drive_payload")
                    .put("payload_sha256", "b".repeat(64))
                    .put("payload_bytes", 222)
                    .put("json_object_valid", true)
                    .put("top_level_keys", JSONArray().put("watchface_lines"))
            )
            .put(
                "marker",
                JSONObject()
                    .put("present", true)
                    .put("path", "status/agent_face.rejection.json")
                    .put("reason", "control plane fields")
                    .put("action_required", "publish_valid_agent_drive_payload")
            )
            .put("reasons", JSONObject().put("control plane fields", 1))
            .put("actions_required", JSONObject().put("publish_valid_agent_drive_payload", 1))
            .put("top_level_keys", JSONObject().put("watchface_lines", 1))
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
                "referenced_background",
                JSONObject()
                    .put("name", "pineapple.png")
                    .put("id", "pineapple-new")
                    .put("size_bytes", 37382)
                    .put("local_size_matches", false)
                    .put("candidate_count", 2)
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
                    .put(
                        JSONObject()
                            .put("name", "pineapple.png")
                            .put("reason", "duplicate_active_drive_root_name")
                            .put("keep", JSONObject().put("id", "pineapple-new"))
                            .put("archive_count", 1)
                            .put("archive", JSONArray().put(JSONObject().put("id", "pineapple-old")))
                    )
            )
            .put("oversize_background_files", JSONArray().put("agent_face_background.png"))
            .put("unreferenced_usable_background_files", JSONArray().put("pineapple.png"))
            .put(
                "prepublish_command",
                "python3 skills/clawhark-watch/scripts/agent_payload_contract.py --drive-root <drive-root> --drive-root-search <drive-root-search.json> --strict"
            )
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
                    .put("app_version_name", "1.4.0")
                    .put("app_version_code", 27)
                    .put("watchface_version_name", "1.4.0")
                    .put("watchface_version_code", 27)
                    .put("watchface_version_aligned", true)
            )
            .put(
                "expected",
                JSONObject()
                    .put("app", JSONObject().put("version_name", "1.4.0").put("version_code", 27))
                    .put("watchface", JSONObject().put("version_name", "1.4.0").put("version_code", 27))
            )
    }

    private fun passingFieldProof(): JSONObject {
        return AgentFieldProofTestFixture.passingFieldProof()
    }

    private fun failingFieldProof(): JSONObject {
        val fieldProof = passingFieldProof()
        val failed = fieldProof.getJSONObject("requirements_by_id")
            .getJSONObject("package_versions_current_export_and_adb")
            .put("status", "fail")
            .put(
                "blockers",
                JSONArray()
                    .put("package_versions_not_current")
                    .put("app_version_not_current")
            )
        val warning = fieldProof.getJSONObject("requirements_by_id")
            .getJSONObject("recording_upload_trickle_attributed")
            .put("status", "warn")
            .put("warnings", JSONArray().put("recording_upload_transfer_not_observed"))
        val requirements = fieldProof.getJSONArray("requirements")
        for (index in 0 until requirements.length()) {
            val requirement = requirements.getJSONObject(index)
            if (requirement.getString("id") == failed.getString("id")) {
                requirements.put(index, failed)
            }
            if (requirement.getString("id") == warning.getString("id")) {
                requirements.put(index, warning)
            }
        }
        return fieldProof
            .put("status", "fail")
            .put("status_counts", JSONObject().put("pass", 16).put("fail", 1).put("warn", 1))
            .put(
                "failing_requirement_ids",
                JSONArray().put("package_versions_current_export_and_adb")
            )
            .put("warning_requirement_ids", JSONArray().put("recording_upload_trickle_attributed"))
    }

    private fun stalePackageVersions(): JSONObject {
        return passingPackageVersions()
            .put("status", "fail")
            .put("current", false)
            .put("package_versions_current", false)
            .put("app_current", false)
            .put("watchface_current", false)
            .put(
                "latest",
                JSONObject()
                    .put("app_version_name", "1.2.18")
                    .put("app_version_code", 22)
                    .put("watchface_version_name", "1.2.18")
                    .put("watchface_version_code", 22)
                    .put("watchface_version_aligned", true)
            )
            .put(
                "blockers",
                JSONArray()
                    .put("app_version_name_stale:1.2.18!=1.4.0")
                    .put("app_version_code_stale:22!=25")
                    .put("watchface_version_name_stale:1.2.18!=1.4.0")
                    .put("watchface_version_code_stale:22!=25")
            )
    }

    private fun withMixedChargingSensorSuppressionProof(summary: JSONObject): JSONObject {
        val executor = summary.getJSONObject("agent_executor")
        executor.put("adaptive_battery_charging_policy_rows", 4)
        executor.put("adaptive_battery_charging_mic_always_on_true", 3)
        executor.put("adaptive_battery_charging_mic_always_on_false", 1)
        executor.put("adaptive_battery_charging_non_mic_sensor_tracking_true", 1)
        executor.put("adaptive_battery_charging_non_mic_sensor_tracking_false", 3)
        executor.put("adaptive_battery_charging_sensor_policy_enabled_true", 3)
        executor.put("adaptive_battery_charging_sensor_policy_enabled_false", 1)
        executor.put("adaptive_battery_charging_sensor_suppressed_true_rows", 3)
        executor.put("adaptive_battery_charging_sensor_suppressed_false_rows", 1)
        executor.put(
            "adaptive_battery_charging_policy_suppression_reasons",
            JSONObject().put("charging_mic_only", 4)
        )
        return summary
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

    private fun updateBundle(): JSONObject {
        return JSONObject()
            .put("rows", 32)
            .put("authority_true", 32)
            .put("roles", JSONObject().put("watch_executor_feedback", 32))
            .put("targets", JSONObject().put("agent", 32))
            .put("standing_directive_rows", 32)
            .put(
                "standing_directive_names",
                JSONObject()
                    .put("always_on_microphone", 32)
                    .put("sensor_quality_and_stress", 32)
                    .put("cycling_zone_2", 32)
                    .put("multi_watch_data_completeness", 32)
                    .put("battery_16h", 32)
                    .put("drive_control_plane_integrity", 32)
            )
            .put(
                "standing_directive_required_signals",
                JSONObject()
                    .put("mic_contract", 32)
                    .put("accepted_hrv_or_capability_gap", 32)
                    .put("trusted_cycling_context", 32)
                    .put("observed_drain_percent_per_hour", 32)
                    .put("drive_manifest_integrity", 32)
            )
            .put(
                "standing_directive_feedback_keys",
                JSONObject()
                    .put("directive-always-on-microphone", 32)
                    .put("directive-sensor-quality-and-stress", 32)
                    .put("directive-cycling-zone-2", 32)
                    .put("directive-multi-watch-data-completeness", 32)
                    .put("directive-battery-16h", 32)
                    .put("directive-drive-control-plane-integrity", 32)
            )
    }

    private data class RunResult(
        val exitCode: Int,
        val output: String
    )
}
