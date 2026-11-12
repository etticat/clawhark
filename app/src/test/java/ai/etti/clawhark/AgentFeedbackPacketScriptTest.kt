package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AgentFeedbackPacketScriptTest {
    @Test
    fun jsonPacketNamesAgentAsAuthorityAndTurnsEvidenceIntoActions() {
        val run = runPacket("--format", "json", "--max-feedback-keys", "2")

        assertEquals(run.output, 0, run.exitCode)
        val packet = JSONObject(run.output)
        assertEquals(1, packet.getInt("schema_version"))
        assertEquals("agent_watch_executor_feedback_packet", packet.getString("role"))
        assertEquals("agent", packet.getString("target"))
        assertEquals("Agent", packet.getString("decision_authority"))
        assertEquals(
            "execute_agent_with_jit_overlay_and_safety_feedback",
            packet.getString("watch_executor_role")
        )
        val contract = packet.getJSONObject("executor_contract")
        assertTrue(contract.getBoolean("agent_is_boss"))
        assertTrue(contract.getBoolean("watch_is_employee"))
        assertEquals(4, contract.getJSONObject("runtime_contract_evidence").getInt("boss_rows"))
        assertEquals(4, contract.getJSONObject("runtime_contract_evidence").getInt("employee_rows"))

        val skillInputs = packet.getJSONObject("agent_skill_inputs")
        assertEquals("agent_skill_input_packet", skillInputs.getString("role"))
        assertEquals("Agent", skillInputs.getString("decision_authority"))
        assertEquals("executor_only", skillInputs.getString("watch_role"))
        assertTrue(skillInputs.getBoolean("source_skill_pack_valid"))
        assertTrue(skillInputs.getJSONArray("scope_items_required").join("\n").contains("item_2"))
        assertTrue(skillInputs.getJSONArray("scope_items_required").join("\n").contains("item_8"))
        val perSkillInputs = skillInputs.getJSONArray("skill_inputs")
        assertEquals(6, perSkillInputs.length())
        val perSkillText = perSkillInputs.join("\n")
        assertTrue(perSkillText.contains("evidence_triage"))
        assertTrue(perSkillText.contains("physiology_and_stress_interpreter"))
        assertTrue(perSkillText.contains("battery_survival_planner"))
        assertTrue(perSkillText.contains("item_7_movement_cycling_modes"))
        assertTrue(perSkillInputs.getJSONObject(0).getJSONArray("evidence_keys").length() > 0)

        val capabilities = packet.getJSONObject("capabilities")
        assertEquals("degraded", capabilities.getJSONObject("microphone").getString("status"))
        assertFalse(capabilities.getJSONObject("microphone").getBoolean("continuous"))
        assertEquals("fail", capabilities.getJSONObject("runtime_gaps").getString("status"))
        assertTrue(
            capabilities.getJSONObject("runtime_gaps")
                .getJSONArray("blockers")
                .join("\n")
                .contains("runtime_gap_diagnostic_exceeds_mic_limit")
        )
        assertEquals(
            2,
            capabilities.getJSONObject("runtime_gaps")
                .getJSONArray("top_event_type_gaps")
                .getJSONObject(0)
                .getInt("gap_count")
        )
        assertEquals("proven", capabilities.getJSONObject("hrv").getString("status"))
        assertTrue(capabilities.getJSONObject("hrv").getBoolean("retained_low_confidence"))
        assertTrue(
            capabilities.getJSONObject("hrv")
                .getJSONArray("confidence_flags")
                .join("\n")
                .contains("sensor_gap_reset_churn_high")
        )
        assertEquals("invalid_payload", capabilities.getJSONObject("drive_root").getString("status"))
        assertTrue(
            capabilities.getJSONObject("drive_root")
                .getJSONArray("active_command_manifest_blockers")
                .join("\n")
                .contains("active_command_manifest_missing")
        )
        assertFalse(
            capabilities.getJSONObject("drive_root")
                .getBoolean("agent_face_json_size_matches_latest_drive_search")
        )
        assertFalse(
            capabilities.getJSONObject("drive_root")
                .getBoolean("referenced_background_size_matches_latest_drive_search")
        )
        val driveCleanup = capabilities.getJSONObject("drive_root")
            .getJSONObject("drive_root_cleanup_plan")
        assertEquals("cleanup_required", driveCleanup.getString("status"))
        assertTrue(
            driveCleanup.getJSONArray("required_actions")
                .join("\n")
                .contains("archive_duplicate_drive_root_files_except_keep_candidates")
        )
        assertEquals(
            "drive-newest",
            driveCleanup.getJSONObject("canonical_agent_face_json").getString("id")
        )
        assertEquals("generic_active_audit_only", capabilities.getJSONObject("movement").getString("status"))
        assertEquals(5, capabilities.getJSONObject("movement").getInt("generic_active_rows"))
        assertEquals(5, capabilities.getJSONObject("movement").getInt("activity_generic_active_rows"))
        assertEquals("connected", capabilities.getJSONObject("drive").getString("status"))
        assertEquals("download_seen", capabilities.getJSONObject("background_images").getString("status"))
        assertEquals(2, capabilities.getJSONObject("background_images").getInt("background_download_rows"))
        assertEquals("fail", capabilities.getJSONObject("package_versions").getString("status"))
        assertTrue(
            capabilities.getJSONObject("package_versions")
                .getJSONArray("blockers")
                .join("\n")
                .contains("app_version_name_stale")
        )
        val fieldProof = capabilities.getJSONObject("field_proof")
        assertEquals("fail", fieldProof.getString("status"))
        assertEquals(18, fieldProof.getInt("requirement_count"))
        assertTrue(
            fieldProof.getJSONArray("failing_requirement_ids")
                .join("\n")
                .contains("package_versions_current_export_and_adb")
        )
        assertTrue(
            fieldProof.getJSONObject("failure_blockers")
                .getJSONArray("package_versions_current_export_and_adb")
                .join("\n")
                .contains("package_versions_not_current")
        )
        val battery = packet.getJSONObject("battery")
        assertTrue(battery.getBoolean("mic_governor_preserved"))
        assertFalse(battery.getBoolean("mic_runtime_proven"))
        assertFalse(battery.getBoolean("mic_preserved"))
        assertTrue(battery.getJSONArray("mic_runtime_blockers").join("\n").contains("mic_silenced_by_system"))
        assertEquals("pass", battery.getJSONObject("display_cadence").getString("status"))
        assertTrue(battery.getJSONObject("display_cadence").getBoolean("proven_60s_app_face_refresh"))
        assertEquals("pass", battery.getJSONObject("upload_trickle").getString("status"))
        assertTrue(battery.getJSONObject("upload_trickle").getBoolean("proven_trickle_budgeted"))
        assertEquals("pass", battery.getJSONObject("upload_trickle").getJSONObject("upload_ceiling").getString("status"))
        assertTrue(
            battery.getJSONObject("upload_trickle")
                .getJSONObject("upload_ceiling")
                .getBoolean("proven_30m_upload_ceiling")
        )
        assertEquals("pass", battery.getJSONObject("charging_sensor_suppression").getString("status"))
        assertEquals(1, battery.getJSONObject("charging_sensor_suppression").getInt("suppressed_rows"))
        assertEquals(
            1,
            battery.getJSONObject("charging_sensor_suppression")
                .getInt("non_mic_sensor_tracking_false_rows")
        )
        assertEquals("fail", battery.getJSONObject("runtime_gaps").getString("status"))
        val batterySkill = perSkillInputs
            .let { inputs ->
                (0 until inputs.length())
                    .map { inputs.getJSONObject(it) }
                    .first { it.getString("skill_id") == "battery_survival_planner" }
            }
        assertTrue(
            batterySkill.getJSONObject("evidence")
                .getJSONObject("mic_proof")
                .getJSONArray("mic_runtime_blockers")
                .join("\n")
                .contains("mic_not_healthy")
        )
        assertEquals(
            2_400_000.0,
            batterySkill.getJSONObject("evidence")
                .getJSONObject("health_jsonl_budget")
                .getDouble("bytes_per_hour"),
            0.001
        )
        assertTrue(
            batterySkill.getJSONObject("evidence")
                .getJSONObject("health_jsonl_budget")
                .getJSONObject("top_event_rates")
                .has("stress")
        )
        assertTrue(
            batterySkill.getJSONObject("evidence")
                .getJSONObject("health_jsonl_budget")
                .getJSONArray("top_event_bytes")
                .join("\n")
                .contains("agent_update_bundle")
        )
        assertEquals(
            12,
            batterySkill.getJSONObject("evidence")
                .getJSONObject("health_jsonl_budget")
                .getInt("agent_face_payload_compacted_rows")
        )
        assertTrue(
            batterySkill.getJSONObject("evidence")
                .getJSONObject("health_jsonl_budget")
                .getBoolean("agent_face_payload_compaction_expected")
        )
        assertEquals(
            4,
            batterySkill.getJSONObject("evidence")
                .getJSONObject("health_jsonl_budget")
                .getJSONObject("agent_face_payload_compaction_markers")
                .getInt("agent_update_bundle")
        )
        assertEquals(
            "pass",
            batterySkill.getJSONObject("evidence")
                .getJSONObject("display_cadence")
                .getString("status")
        )
        assertEquals(
            "pass",
            batterySkill.getJSONObject("evidence")
                .getJSONObject("upload_trickle")
                .getString("status")
        )
        assertEquals(
            "fail",
            batterySkill.getJSONObject("evidence")
                .getJSONObject("runtime_gaps")
                .getString("status")
        )

        val recommended = packet.getJSONArray("recommended_actions").join("\n")
        assertTrue(recommended.contains("treat_mic_continuity_as_safety_blocker"))
        assertTrue(recommended.contains("package_version_proof_blocker"))
        assertTrue(recommended.contains("runtime_gap_safety_blocker"))
        assertTrue(recommended.contains("watch5_hrv_proven"))
        assertTrue(recommended.contains("update_bundle_missing"))
        assertTrue(recommended.contains("movement_rate_missing"))
        assertTrue(recommended.contains("active_command_manifest_blocker"))
        assertTrue(recommended.contains("active_command_manifest_missing"))
        assertTrue(recommended.contains("drive_root_payload_invalid"))
        assertTrue(recommended.contains("drive_root_payload_expired"))
        assertTrue(recommended.contains("drive_root_payload_stale"))
        assertTrue(recommended.contains("drive_root_duplicate_names"))
        assertTrue(recommended.contains("keep agent_face.json drive-newest"))
        assertTrue(recommended.contains("archive 4 stale candidate"))
        assertFalse(recommended.contains("{'count'"))
        assertTrue(recommended.contains("drive_background_oversize"))
        assertTrue(recommended.contains("drive_background_duplicate_names"))
        assertTrue(recommended.contains("drive_background_stale"))
        assertTrue(recommended.contains("wake-up-call: unprotected local evidence beat Agent"))

        val feedbackActions = packet.getJSONObject("feedback_loop").getJSONArray("feedback_key_actions")
        assertEquals("wake-up-call", feedbackActions.getJSONObject(0).getString("feedback_key"))
        assertTrue(feedbackActions.getJSONObject(0).getString("action").contains("Latest margin=16"))
    }

    @Test
    fun feedbackPacketRejectsMixedChargingMicOnlyRuntimeProof() {
        val summary = withMixedChargingSensorSuppressionProof(syntheticSummary())
        val run = runPacketWithSummary(summary, "--format", "json", "--max-feedback-keys", "2")

        assertEquals(run.output, 0, run.exitCode)
        val packet = JSONObject(run.output)
        val charging = packet.getJSONObject("battery")
            .getJSONObject("charging_sensor_suppression")
        assertEquals("fail", charging.getString("status"))
        val blockers = charging.getJSONArray("blockers").join("\n")
        assertTrue(blockers, blockers.contains("charging_sensor_suppression_policy_disabled"))
        assertTrue(blockers, blockers.contains("charging_sensor_unsuppressed_rows"))
        assertTrue(blockers, blockers.contains("charging_non_mic_sensor_enabled_rows"))
        assertTrue(blockers, blockers.contains("charging_mic_always_on_false_rows"))
        val batterySkill = packet.getJSONObject("agent_skill_inputs")
            .getJSONArray("skill_inputs")
            .let { inputs ->
                (0 until inputs.length())
                    .map { inputs.getJSONObject(it) }
                    .first { it.getString("skill_id") == "battery_survival_planner" }
            }
        assertTrue(
            batterySkill.getJSONObject("evidence")
                .getJSONObject("charging_sensor_suppression")
                .getJSONArray("blockers")
                .join("\n")
                .contains("charging_non_mic_sensor_enabled_rows")
        )
    }

    @Test
    fun feedbackPacketFailsUploadTrickleWhenAgentFaceSyncExceedsThirtyMinutes() {
        val summary = syntheticSummary()
        summary.getJSONObject("battery_profile")
            .getJSONObject("latest")
            .put("agent_face_sync_interval_ms", 3_600_000)
        summary.getJSONObject("battery_profile")
            .getJSONObject("counts")
            .put("agent_face_sync_interval_ms", JSONObject().put("1800000", 3).put("3600000", 1))

        val run = runPacketWithSummary(summary, "--format", "json", "--max-feedback-keys", "2")

        assertEquals(run.output, 0, run.exitCode)
        val uploadTrickle = JSONObject(run.output)
            .getJSONObject("battery")
            .getJSONObject("upload_trickle")
        assertEquals("fail", uploadTrickle.getString("status"))
        val uploadCeiling = uploadTrickle.getJSONObject("upload_ceiling")
        assertEquals("fail", uploadCeiling.getString("status"))
        assertFalse(uploadCeiling.getBoolean("proven_30m_upload_ceiling"))
        val blockers = uploadCeiling.getJSONArray("blockers").join("\n")
        assertTrue(blockers.contains("agent_face_sync_interval_ms_latest_3600000_exceeds_1800000"))
        assertTrue(blockers.contains("agent_face_sync_interval_ms_observed_3600000_exceeds_1800000"))
    }

    @Test
    fun feedbackPacketMarksAcceptedHrvAsMissingQualityAuditWhenCountsAreIncomplete() {
        val summary = syntheticSummary()
        summary.getJSONObject("hrv").remove("raw_rr_count")
        summary.getJSONObject("stress").remove("hrv_diagnostic_adjustment")

        val run = runPacketWithSummary(summary, "--format", "json", "--max-feedback-keys", "2")

        assertEquals(run.output, 0, run.exitCode)
        val hrv = JSONObject(run.output)
            .getJSONObject("capabilities")
            .getJSONObject("hrv")
        assertEquals("proven_missing_quality_audit", hrv.getString("status"))
        assertFalse(hrv.getBoolean("quality_audit_ready"))
        val missing = hrv.getJSONArray("quality_audit_missing_fields").join("\n")
        assertTrue(missing.contains("hrv_raw_rr_count"))
        assertTrue(missing.contains("stress_hrv_diagnostic_adjustment"))
        assertTrue(hrv.getJSONArray("confidence_flags").join("\n").contains("hrv_quality_audit_missing"))
    }

    @Test
    fun markdownPacketIsReadableForAgentReview() {
        val run = runPacket("--format", "markdown", "--max-feedback-keys", "1")

        assertEquals(run.output, 0, run.exitCode)
        assertTrue(run.output.contains("Agent is the decision authority"))
        assertTrue(run.output.contains("The watch is the executor"))
        assertTrue(run.output.contains("Microphone: degraded"))
        assertTrue(run.output.contains("HRV: proven"))
        assertTrue(run.output.contains("Drive root payload: invalid_payload"))
        assertTrue(run.output.contains("Package versions: fail"))
        assertTrue(run.output.contains("Agent Skill Inputs"))
        assertTrue(run.output.contains("evidence_triage"))
        assertTrue(run.output.contains("wake-up-call"))
    }

    @Test
    fun driveRootCapabilityFailsWhenActiveCommandManifestIsNotReady() {
        val summary = syntheticSummary()
        summary.getJSONObject("drive_root")
            .put("agent_face_contract_valid", true)
            .put("agent_face_contract_failures", JSONArray())
            .put("agent_face_payload_expired_at_export_end", false)
            .put("drive_root_duplicate_name_count", 0)
            .put("drive_root_duplicate_names", JSONArray())
            .put("agent_face_json_sha256", "sha-ready")
            .put("agent_face_json_size_matches_latest_drive_search", true)
            .put("oversize_background_files", JSONArray())
            .put("referenced_background_drive_search_count", 1)
            .put("referenced_background_size_matches_latest_drive_search", true)
            .put(
                "active_command_manifest",
                JSONObject()
                    .put("status", "cleanup_required")
                    .put("ready", false)
                    .put("agent_face_json", JSONObject().put("local_sha256", "sha-ready"))
            )

        val run = runPacketWithSummary(summary, "--format", "json", "--max-feedback-keys", "2")

        assertEquals(run.output, 0, run.exitCode)
        val packet = JSONObject(run.output)
        val driveRoot = packet.getJSONObject("capabilities").getJSONObject("drive_root")
        assertEquals("active_command_not_ready", driveRoot.getString("status"))
        val blockers = driveRoot.getJSONArray("active_command_manifest_blockers").join("\n")
        assertTrue(blockers.contains("active_command_manifest_status_not_ready"))
        assertTrue(blockers.contains("active_command_manifest_ready_false"))
        assertFalse(blockers.contains("active_command_manifest_payload_sha_mismatch"))
        assertTrue(packet.getJSONArray("recommended_actions").join("\n").contains("active_command_manifest_blocker"))
    }

    @Test
    fun feedbackPacketSurfacesAgentFacePayloadRejectionForAgentRepair() {
        val summary = syntheticSummary()
            .put("agent_face_rejection", agentFaceRejectionSummary())

        val run = runPacketWithSummary(summary, "--format", "json", "--max-feedback-keys", "2")

        assertEquals(run.output, 0, run.exitCode)
        val packet = JSONObject(run.output)
        val rejection = packet.getJSONObject("capabilities")
            .getJSONObject("agent_face_rejection")
        assertEquals("rejected", rejection.getString("status"))
        assertEquals(
            "publish_valid_agent_drive_payload",
            rejection.getString("repair_action")
        )
        assertTrue(
            packet.getJSONArray("recommended_actions")
                .join("\n")
                .contains("agent_face_payload_rejected_on_watch")
        )
        assertTrue(
            packet.getJSONArray("recommended_actions")
                .join("\n")
                .contains("publish_valid_agent_drive_payload")
        )
    }

    @Test
    fun feedbackPacketAcceptsRuntimeVerifiedDriveBackgroundStatus() {
        val summary = syntheticSummary()
        summary.getJSONObject("drive")
            .put("operations", JSONObject())
            .put("manifest_operations", JSONObject().put("recording_upload", 4))
            .put("manifest_kinds", JSONObject())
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

        val run = runPacketWithSummary(summary, "--format", "json", "--max-feedback-keys", "2")

        assertEquals(run.output, 0, run.exitCode)
        val packet = JSONObject(run.output)
        val background = packet.getJSONObject("capabilities").getJSONObject("background_images")
        assertEquals("runtime_verified", background.getString("status"))
        assertEquals(0, background.getInt("background_download_rows"))
        assertEquals(0, background.getInt("manifest_background_rows"))
        assertEquals(1, background.getInt("verified_status_rows"))
        assertEquals(3, background.getInt("background_status_rows"))
        assertTrue(background.getJSONObject("background_status").getBoolean("verified"))

        val driveSkill = packet.getJSONObject("agent_skill_inputs")
            .getJSONArray("skill_inputs")
            .let { inputs ->
                (0 until inputs.length())
                    .map { inputs.getJSONObject(it) }
                    .first { it.getString("skill_id") == "drive_payload_composer" }
            }
        assertEquals(
            "runtime_verified",
            driveSkill.getJSONObject("evidence")
                .getJSONObject("drive_background_image_reference")
                .getString("status")
        )
    }

    @Test
    fun ordinaryMovementRatesDoNotCountAsCyclingProof() {
        val summary = syntheticSummary()
        summary.getJSONObject("movement")
            .put("observed_rate_rows", 12)
            .put("motion_summary_rows", 12)

        val run = runPacketWithSummary(summary, "--format", "json", "--max-feedback-keys", "2")

        assertEquals(run.output, 0, run.exitCode)
        val packet = JSONObject(run.output)
        val movement = packet.getJSONObject("capabilities").getJSONObject("movement")
        assertEquals("movement_rates_only", movement.getString("status"))
        assertEquals(12, movement.getInt("observed_rate_rows"))
        assertEquals(0, movement.getInt("trusted_cycling_rows"))

        val recommended = packet.getJSONArray("recommended_actions").join("\n")
        assertTrue(recommended.contains("cycling_not_proven"))
        assertFalse(recommended.contains("movement_rate_missing"))
    }

    @Test
    fun feedbackPacketRejectsSelfProvingZone2FaceWithoutTrustedCyclingContext() {
        val summary = syntheticSummary()
        summary.getJSONObject("movement")
            .put("explicit_biking_rows", 0)
            .put("inferred_cycling_candidate_rows", 3)
            .put("cycling_inferred_evidence_rows", 0)
            .put("activity_states", JSONObject().put("USER_ACTIVITY_ACTIVE", 5))
            .put("exercise_types", JSONObject())
            .put("biking_face_rows", 2)
            .put("zone2_exact_heart_rate_rows", 2)
            .put("zone2_target_band_rows", 2)
            .put("zone2_guidance_rows", 2)
            .put("zone2_payload_target_rows", 2)
            .put("zone2_runtime_rows", 2)
        summary.getJSONObject("agent_executor")
            .put("movement_modes", JSONObject().put("Still", 4))
            .put("movement_sources", JSONObject().put("face_only", 4))

        val run = runPacketWithSummary(summary, "--format", "json", "--max-feedback-keys", "2")

        assertEquals(run.output, 0, run.exitCode)
        val packet = JSONObject(run.output)
        val movement = packet.getJSONObject("capabilities").getJSONObject("movement")
        assertFalse(movement.getBoolean("zone2_runtime_proven"))
        assertEquals(0, movement.getInt("trusted_cycling_rows"))
        assertEquals(2, movement.getInt("biking_face_rows"))
        assertTrue(
            movement.getJSONArray("zone2_proof_blockers")
                .join("\n")
                .contains("trusted_cycling_context_missing")
        )
        assertTrue(packet.getJSONArray("recommended_actions").join("\n").contains("cycling_not_proven"))
    }

    @Test
    fun feedbackPacketRejectsPassingFieldProofWithTamperedEventFieldContract() {
        val fieldProof = AgentFieldProofTestFixture.passingFieldProof()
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
        val summary = syntheticSummary().put("field_proof", fieldProof)

        val run = runPacketWithSummary(summary, "--format", "json", "--max-feedback-keys", "2")

        assertEquals(run.output, 0, run.exitCode)
        val packet = JSONObject(run.output)
        val report = packet.getJSONObject("capabilities").getJSONObject("field_proof")
        assertEquals("fail", report.getString("status"))
        assertEquals("pass", report.getString("reported_status"))
        val shapeIssues = report.getJSONArray("shape_issues").join("\n")
        assertTrue(shapeIssues.contains("requirements_by_id_${requirementId}_event_types_mismatch"))
        assertTrue(shapeIssues.contains("requirements_by_id_${requirementId}_required_fields_mismatch"))
    }

    @Test
    fun feedbackPacketCarriesFieldProofCompletionRefsForFailingRequirements() {
        val fieldProof = AgentFieldProofTestFixture.passingFieldProof()
        val requirementId = "package_versions_current_export_and_adb"
        val failed = fieldProof.getJSONObject("requirements_by_id")
            .getJSONObject(requirementId)
            .put("status", "fail")
            .put("blockers", JSONArray().put("package_versions_not_current"))
        val requirements = fieldProof.getJSONArray("requirements")
        for (index in 0 until requirements.length()) {
            if (requirements.getJSONObject(index).getString("id") == requirementId) {
                requirements.put(index, failed)
            }
        }
        fieldProof
            .put("status", "fail")
            .put("status_counts", JSONObject().put("pass", 17).put("fail", 1).put("warn", 0))
            .put("failing_requirement_ids", JSONArray().put(requirementId))
        val summary = syntheticSummary().put("field_proof", fieldProof)

        val run = runPacketWithSummary(summary, "--format", "json", "--max-feedback-keys", "2")

        assertEquals(run.output, 0, run.exitCode)
        val report = JSONObject(run.output).getJSONObject("capabilities").getJSONObject("field_proof")
        assertEquals("fail", report.getString("status"))
        val refs = report.getJSONObject("failure_contract_refs").getJSONObject(requirementId)
        assertTrue(refs.getJSONArray("completion_requirement_ids").join("\n").contains("final_install_validation"))
        assertTrue(refs.getJSONArray("final_install_checks").join("\n").contains("package_versions_current"))
        assertTrue(
            report.getJSONObject("failure_success_criteria")
                .getJSONArray(requirementId)
                .join("\n")
                .contains("ADB final-install proof")
        )
    }

    private fun runPacket(vararg args: String): RunResult {
        return runPacketWithSummary(syntheticSummary(), *args)
    }

    private fun runPacketWithSummary(summary: JSONObject, vararg args: String): RunResult {
        val script = File("../skills/clawhark-watch/scripts/agent_feedback_packet.py").absoluteFile
        val summaryFile = Files.createTempFile("agent-feedback-summary", ".json").toFile()
        val outputFile = Files.createTempFile("agent-feedback-output", ".txt").toFile()
        try {
            summaryFile.writeText(summary.toString())
            val run = ScriptProcessRunner.run(
                description = "packet script",
                timeoutSeconds = 20,
                command = listOf("python3", script.path, summaryFile.absolutePath, "--summary-json") + args.toList(),
                outputFile = outputFile,
                deleteOutput = false
            )
            return RunResult(
                exitCode = run.exitCode,
                output = run.output
            )
        } finally {
            summaryFile.delete()
            outputFile.delete()
        }
    }

    private fun syntheticSummary(): JSONObject {
        return JSONObject()
            .put("duration_hours", 4.25)
            .put("jsonl_files", 3)
            .put("events", 120)
            .put("bytes_per_hour_exact", 2_400_000.0)
            .put("event_rate_per_hour_exact", 520.0)
            .put("field_proof", failingFieldProof())
            .put(
                "event_rates_per_hour",
                JSONObject()
                    .put("stress", 60.0)
                    .put("samsung_heart_rate_continuous", 175.0)
            )
            .put(
                "top_event_type_bytes",
                JSONArray()
                    .put(
                        JSONObject()
                            .put("type", "agent_update_bundle")
                            .put("bytes", 11_455_587)
                            .put("bytes_per_hour_exact", 2_695_432.0)
                            .put("count", 357)
                            .put("average_bytes", 32_088.0)
                    )
                    .put(
                        JSONObject()
                            .put("type", "stress")
                            .put("bytes", 8_800_000)
                            .put("bytes_per_hour_exact", 2_070_588.0)
                            .put("count", 255)
                            .put("average_bytes", 34_509.8)
                    )
            )
            .put(
                "health_evidence_compaction",
                JSONObject()
                    .put("compacted_rows", 0)
                    .put("omitted_sources", JSONObject())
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
                "readiness",
                JSONObject()
                    .put("all_day_ready", false)
                    .put("watch5_hrv_ready", true)
                    .put("blockers", JSONArray().put("mic_not_continuously_healthy"))
                    .put(
                        "warnings",
                        JSONArray()
                            .put("movement_rate_evidence_missing")
                            .put("agent_executor_evidence_missing")
                    )
            )
            .put(
                "package_versions",
                JSONObject()
                    .put("status", "fail")
                    .put("rows", 4)
                    .put("current", false)
                    .put("package_versions_current", false)
                    .put("app_current", false)
                    .put("watchface_current", false)
                    .put("app_watchface_version_aligned", true)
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
                        "expected",
                        JSONObject()
                            .put("app", JSONObject().put("version_name", "1.3.0").put("version_code", 26))
                            .put("watchface", JSONObject().put("version_name", "1.3.0").put("version_code", 26))
                    )
                    .put(
                        "blockers",
                        JSONArray()
                            .put("app_version_name_stale:1.2.18!=1.3.0")
                            .put("app_version_code_stale:22!=25")
                    )
            )
            .put(
                "mic",
                JSONObject()
                    .put("rows", 12)
                    .put("healthy", false)
                    .put("max_evidence_gap_ms", 1_200_000)
                    .put("recording_false", 1)
                    .put("audio_record_false", 1)
                    .put("mic_hardware_false", 1)
                    .put("mic_silenced_true", 1)
            )
            .put(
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
            .put(
                "hrv",
                JSONObject()
                    .put("accepted_rows", 3)
                    .put("rejected_rows", 32)
                    .put("sources", JSONObject().put("samsung_health_sensor_ibi", 11))
                    .put("rmssd_ms", JSONObject().put("count", 3).put("average", 42.0))
                    .put("quality", JSONObject().put("count", 3).put("average", 0.33))
                    .put("rejected_quality", JSONObject().put("count", 32).put("average", 0.21))
                    .put("clean_rr_count", JSONObject().put("count", 35).put("average", 2.7))
                    .put("raw_rr_count", JSONObject().put("count", 35).put("average", 10.0))
                    .put("low_confidence_rr_count", JSONObject().put("count", 35).put("average", 7.3))
                    .put("rejection_reasons", JSONObject().put("sensor_gap_reset", 28))
                    .put("clears_accepted_rows", 2)
                    .put("clears_accepted_with_previous_rows", 1)
                    .put("clears_accepted_without_previous_rows", 1)
                    .put("preserved_accepted_rows", 4)
            )
            .put(
                "stress",
                JSONObject()
                    .put("rows", 32)
                    .put("hrv_component_rows", 32)
                    .put("hrv_scored_component_rows", 32)
                    .put("hrv_score", JSONObject().put("count", 32).put("average", 53.0))
                    .put("hrv_quality_weight", JSONObject().put("count", 32).put("average", 0.44))
                    .put("hrv_diagnostic_adjustment", JSONObject().put("count", 32).put("average", -0.12))
                    .put("hrv_weight", JSONObject().put("count", 32).put("average", 0.25))
            )
            .put(
                "samsung",
                JSONObject()
                    .put("ibi_ready", true)
                    .put("heart_rate_continuous_ibi_packet_rows", 22)
            )
            .put(
                "drive",
                JSONObject()
                    .put("account_emails", JSONObject().put("watch-owner@example.com", 4))
                    .put("operations", JSONObject().put("agent_face_background_download", 2))
                    .put("error_kinds", JSONObject())
                    .put("manifest_rows", 4)
                    .put("manifest_verified_true", 4)
                    .put("manifest_operations", JSONObject().put("recording_upload", 4))
                    .put("manifest_local_bytes_by_operation", JSONObject().put("recording_upload", 32_000_000))
                    .put("recording_upload_budget_rows", 16)
                    .put("recording_upload_strategies", JSONObject().put("trickle_budgeted", 16))
                    .put(
                        "recording_upload_budget_reasons",
                        JSONObject().put("trickle_budgeted+normal+mic_never_disabled", 16)
                    )
                    .put("recording_upload_batch_limit", JSONObject().put("count", 16).put("max", 2))
                    .put("recording_upload_last_batch_attempted", JSONObject().put("count", 4).put("max", 2))
                    .put("drive_transfer_attribution_rows", 4)
                    .put("drive_transfer_recording_upload_rows", 4)
            )
            .put(
                "drive_root",
                JSONObject()
                    .put("present", true)
                    .put("agent_face_json_present", true)
                    .put("agent_face_contract_valid", false)
                    .put(
                        "agent_face_contract_failures",
                        JSONArray()
                            .put("decision_authority must be Agent")
                            .put("watchface_lines must contain at least 3 distinct visible lines")
                    )
                    .put("agent_face_payload_expired_at_export_end", true)
                    .put("agent_face_age_ms_at_export_end", 86_400_000L)
                    .put("agent_face_root_visible_line_count", 0)
                    .put("drive_root_search_present", true)
                    .put("drive_root_duplicate_name_count", 2)
                    .put(
                        "drive_root_duplicate_names",
                        JSONArray()
                            .put(JSONObject().put("name", "agent_face.json").put("count", 5))
                            .put(JSONObject().put("name", "pineapple.png").put("count", 2))
                    )
                    .put("agent_face_json_drive_search_count", 5)
                    .put("agent_face_json_size_matches_latest_drive_search", false)
                    .put("background_max_bytes", 1_048_576)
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
                    .put("drive_root_cleanup_plan", driveRootCleanupPlan())
            )
            .put(
                "movement",
                JSONObject()
                    .put("observed_rate_rows", 0)
                    .put("motion_summary_rows", 9)
                    .put("explicit_biking_rows", 0)
                    .put("inferred_cycling_candidate_rows", 0)
                    .put("cycling_inferred_evidence_rows", 0)
                    .put("biking_face_rows", 0)
                    .put("activity_states", JSONObject().put("USER_ACTIVITY_ACTIVE", 5))
                    .put("motion_summary_active_reasons", JSONObject().put("max_delta_g", 4))
            )
            .put(
                "battery",
                JSONObject()
                    .put("meets_16h_target", true)
                    .put("observed_drain_percent_per_hour", 4.1)
                    .put("projected_runtime_hours", 24.4)
                    .put("target_runtime_hours", 16.0)
            )
            .put(
                "battery_profile",
                JSONObject()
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
                            .put("battery_profile_name", JSONObject().put("16h_mic_always_on", 4))
                            .put("agent_face_render_interval_ms", JSONObject().put("60000", 4))
                            .put("main_activity_refresh_ms", JSONObject().put("60000", 4))
                            .put("recording_upload_trickle_interval_ms", JSONObject().put("1800000", 4))
                            .put("health_upload_interval_ms", JSONObject().put("1800000", 4))
                            .put("investigation_upload_interval_ms", JSONObject().put("1800000", 4))
                            .put("agent_face_sync_interval_ms", JSONObject().put("1800000", 4))
                    )
            )
            .put(
                "agent_executor",
                JSONObject()
                    .put("rows", 4)
                    .put("boss_true", 4)
                    .put("employee_true", 4)
                    .put("relationships", JSONObject().put("boss_employee", 4))
                    .put("allowed_autonomy_complete_rows", 4)
                    .put("never_allowed_complete_rows", 4)
                    .put("must_report_overlay_true", 4)
                    .put("adaptive_battery_mic_always_on_false", 0)
                    .put("adaptive_battery_non_mic_sensor_tracking_false", 1)
                    .put("adaptive_battery_charging_sensor_suppression_enabled_true", 4)
                    .put("adaptive_battery_charging_sensor_suppressed_true", 1)
                    .put(
                        "adaptive_battery_charging_sensor_suppression_reasons",
                        JSONObject().put("charging_mic_only", 4)
                    )
                    .put("adaptive_battery_charging_policy_rows", 1)
                    .put("adaptive_battery_charging_mic_always_on_true", 1)
                    .put("adaptive_battery_charging_mic_always_on_false", 0)
                    .put("adaptive_battery_charging_non_mic_sensor_tracking_true", 0)
                    .put("adaptive_battery_charging_non_mic_sensor_tracking_false", 1)
                    .put("adaptive_battery_charging_sensor_policy_enabled_true", 1)
                    .put("adaptive_battery_charging_sensor_policy_enabled_false", 0)
                    .put("adaptive_battery_charging_sensor_suppressed_true_rows", 1)
                    .put("adaptive_battery_charging_sensor_suppressed_false_rows", 0)
                    .put(
                        "adaptive_battery_charging_policy_suppression_reasons",
                        JSONObject().put("charging_mic_only", 1)
                    )
                    .put("adaptive_battery_pressures", JSONObject().put("Normal", 3).put("Charging", 1))
            )
            .put("agent_update_bundle", JSONObject().put("rows", 0))
            .put("agent_overlay_audit", JSONObject().put("rows", 0))
            .put(
                "priority_feedback",
                JSONObject()
                    .put("events", 6)
                    .put("keys", 2)
                    .put("outcomes", JSONObject().put("preempted_by_local", 4).put("selected_drive", 2))
                    .put("target_outcomes", JSONObject().put("root:preempted_by_local", 4))
                    .put("competing_modes", JSONObject().put("heart_rate_attention", 4))
                    .put("competing_priority_sources", JSONObject().put("local", 4))
                    .put("competing_protected_events", 0)
                    .put("competing_unprotected_events", 4)
                    .put(
                        "feedback_key_summaries",
                        JSONArray().put(
                            JSONObject()
                                .put("feedback_key", "wake-up-call")
                                .put("events", 4)
                                .put("outcomes", JSONObject().put("preempted_by_local", 4))
                                .put("competing_modes", JSONObject().put("heart_rate_attention", 4))
                                .put("competing_protected_events", 0)
                                .put("competing_unprotected_events", 4)
                                .put(
                                    "latest_event",
                                    JSONObject()
                                        .put("outcome", "preempted_by_local")
                                        .put("reason", "preempted_by_local_heart_rate_attention")
                                        .put("priority_margin", 16)
                                )
                        )
                    )
            )
    }

    private fun withMixedChargingSensorSuppressionProof(summary: JSONObject): JSONObject {
        val executor = summary.getJSONObject("agent_executor")
        executor.put("adaptive_battery_charging_policy_rows", 1)
        executor.put("adaptive_battery_charging_mic_always_on_true", 0)
        executor.put("adaptive_battery_charging_mic_always_on_false", 1)
        executor.put("adaptive_battery_charging_non_mic_sensor_tracking_true", 1)
        executor.put("adaptive_battery_charging_non_mic_sensor_tracking_false", 0)
        executor.put("adaptive_battery_charging_sensor_policy_enabled_true", 0)
        executor.put("adaptive_battery_charging_sensor_policy_enabled_false", 1)
        executor.put("adaptive_battery_charging_sensor_suppressed_true_rows", 0)
        executor.put("adaptive_battery_charging_sensor_suppressed_false_rows", 1)
        executor.put("adaptive_battery_charging_policy_suppression_reasons", JSONObject())
        return summary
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

    private fun failingFieldProof(): JSONObject {
        return JSONObject()
            .put("schema_version", 1)
            .put("role", "agent_export_field_proof_status")
            .put("source_tracker", "docs/AGENT_ITEMS_2_8_GOAL_TRACKER.md#field-proof-still-needed")
            .put("status", "fail")
            .put("requirement_count", 18)
            .put("expected_requirement_count", 18)
            .put("status_counts", JSONObject().put("pass", 10).put("fail", 2).put("warn", 1))
            .put(
                "failing_requirement_ids",
                JSONArray()
                    .put("package_versions_current_export_and_adb")
                    .put("health_jsonl_budget_compaction")
            )
            .put("warning_requirement_ids", JSONArray().put("recording_upload_trickle_attributed"))
            .put(
                "requirements_by_id",
                JSONObject()
                    .put(
                        "package_versions_current_export_and_adb",
                        JSONObject()
                            .put("status", "fail")
                            .put(
                                "blockers",
                                JSONArray()
                                    .put("package_versions_not_current")
                                    .put("app_version_not_current")
                            )
                            .put("warnings", JSONArray())
                    )
                    .put(
                        "health_jsonl_budget_compaction",
                        JSONObject()
                            .put("status", "fail")
                            .put("blockers", JSONArray().put("health_jsonl_bytes_per_hour_over_budget"))
                            .put("warnings", JSONArray())
                    )
                    .put(
                        "recording_upload_trickle_attributed",
                        JSONObject()
                            .put("status", "warn")
                            .put("blockers", JSONArray())
                            .put("warnings", JSONArray().put("recording_upload_transfer_not_observed"))
                    )
            )
    }

    private fun driveRootCleanupPlan(): JSONObject {
        return JSONObject()
            .put("status", "cleanup_required")
            .put(
                "required_actions",
                JSONArray()
                    .put("archive_duplicate_drive_root_files_except_keep_candidates")
                    .put("replace_agent_face_json_with_signed_agent_control_payload")
                    .put("refresh_local_agent_face_json_from_newest_drive_candidate")
                    .put("refresh_local_referenced_background_from_newest_drive_candidate")
                    .put("resize_or_archive_oversize_background_files")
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

    private data class RunResult(
        val exitCode: Int,
        val output: String
    )
}
