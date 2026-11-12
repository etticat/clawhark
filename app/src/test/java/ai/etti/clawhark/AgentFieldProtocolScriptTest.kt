package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AgentFieldProtocolScriptTest {
    @Test
    fun fieldProtocolWritesPayloadsAndFinalAcceptanceCommands() {
        val root = Files.createTempDirectory("agent-field-protocol").toFile()
        val outputDir = File(root, "protocol")
        try {
            val run = runProtocol(
                "--output-dir", outputDir.absolutePath,
                "--updated-at-ms", "123456",
                "--cycling-zone-low-bpm", "118",
                "--cycling-zone-high-bpm", "136"
            )

            assertEquals(run.output, 0, run.exitCode)
            val result = JSONObject(run.output)
            val protocol = result.getJSONObject("protocol")
            val validation = result.getJSONObject("validation")
            assertTrue(validation.getBoolean("valid"))
            assertEquals(10, validation.getInt("payload_count"))
            assertEquals(12, validation.getInt("phase_count"))
            assertEquals(3, validation.getInt("install_command_count"))
            assertTrue(validation.getBoolean("regular_planning_cycle_ok"))
            assertTrue(validation.getBoolean("agent_decision_authority_pack_ok"))
            assertTrue(validation.getBoolean("agent_skill_pack_ok"))
            assertEquals(12, validation.getInt("phase_expected_feedback_key_count"))
            assertEquals("agent_field_acceptance_protocol", protocol.getString("role"))
            assertEquals("Agent", protocol.getString("decision_authority"))
            val cycle = protocol.getJSONObject("agent_regular_planning_cycle")
            assertEquals("agent_regular_planning_cycle", cycle.getString("role"))
            assertTrue(cycle.getBoolean("agent_is_not_just_in_time"))
            assertTrue(
                cycle.getJSONArray("watch_reports_for_next_cycle")
                    .join("\n")
                    .contains("priority_feedback_outcomes")
            )
            assertEquals(118, protocol.getJSONObject("cycling_zone_2_target").getInt("low_bpm"))
            assertEquals(136, protocol.getJSONObject("cycling_zone_2_target").getInt("high_bpm"))
            assertTrue(outputDir.resolve("field_protocol.json").isFile)
            assertTrue(outputDir.resolve("agent_decision_authority_pack.json").isFile)
            assertTrue(outputDir.resolve("agent_skill_pack.json").isFile)
            assertTrue(outputDir.resolve("root_selected_drive.json").isFile)
            assertTrue(outputDir.resolve("mic_preempt_dynamic.json").isFile)
            assertTrue(outputDir.resolve("cycling_zone_2.json").isFile)
            val authorityPack = protocol.getJSONObject("agent_decision_authority_pack")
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
                    .contains("payload_fingerprint")
            )
            val authorityPackFile = JSONObject(outputDir.resolve("agent_decision_authority_pack.json").readText())
            assertEquals(authorityPack.getString("role"), authorityPackFile.getString("role"))
            assertEquals(
                authorityPack.getString("decision_authority"),
                authorityPackFile.getString("decision_authority")
            )
            assertEquals(authorityPack.getString("relationship"), authorityPackFile.getString("relationship"))
            val skillPack = protocol.getJSONObject("agent_skill_pack")
            assertEquals("agent_skill_pack", skillPack.getString("role"))
            assertEquals("Agent", skillPack.getString("decision_authority"))
            assertEquals("executor_only", skillPack.getString("watch_role"))
            assertEquals("boss_employee", skillPack.getString("relationship"))
            assertEquals("executor_of_agent_decisions", skillPack.getString("app_role"))
            assertEquals(6, skillPack.getJSONArray("skills").length())
            assertTrue(skillPack.getJSONArray("skill_ids_required").join("\n").contains("drive_payload_composer"))
            assertTrue(skillPack.getJSONArray("skill_ids_required").join("\n").contains("battery_survival_planner"))
            assertTrue(
                skillPack.getJSONArray("scope_items_required")
                    .join("\n")
                    .contains("item_2_always_on_microphone")
            )
            assertTrue(
                skillPack.getJSONObject("scope_contract")
                    .getJSONArray("required_items")
                    .join("\n")
                    .contains("item_8_agent_feedback_loop")
            )
            val skills = skillPack.getJSONArray("skills")
            val skillText = skills.join("\n")
            assertTrue(skillText.contains("physiology_and_stress_interpreter"))
            assertTrue(skillText.contains("movement_cycling_zone2_coach"))
            assertTrue(skillText.contains("item_6_personal_physiology_engine"))
            assertTrue(skillText.contains("item_7_movement_cycling_modes"))
            assertTrue(skillText.contains("stop_or_duty_cycle_microphone"))
            assertTrue(skillText.contains("show_operational_chatter_as_primary_content"))
            val firstSkill = skills.getJSONObject(0)
            assertEquals("agent_regular_decision_skill", firstSkill.getString("role"))
            assertEquals("regular_drive_payload_cycle", firstSkill.getJSONObject("cadence").getString("mode"))
            assertTrue(firstSkill.getBoolean("not_just_in_time"))
            assertTrue(firstSkill.getJSONArray("inputs").length() > 0)
            assertTrue(firstSkill.getJSONArray("outputs").length() > 0)
            assertTrue(firstSkill.getJSONArray("feedback_keys").length() > 0)
            assertTrue(firstSkill.getJSONArray("success_evidence").length() > 0)
            assertTrue(firstSkill.getJSONArray("covers_items").length() > 0)
            assertTrue(skillText.contains("active_command_manifest"))
            assertTrue(skillText.contains("active_command_manifest_status_ready"))
            val skillPackFile = JSONObject(outputDir.resolve("agent_skill_pack.json").readText())
            assertEquals(skillPack.getString("role"), skillPackFile.getString("role"))
            assertEquals(skillPack.getString("app_role"), skillPackFile.getString("app_role"))

            val cyclingPayload = JSONObject(outputDir.resolve("cycling_zone_2.json").readText())
            assertEquals("Agent", cyclingPayload.getString("decision_authority"))
            assertEquals("executor_only", cyclingPayload.getString("watch_role"))
            assertEquals("Drive", cyclingPayload.getString("control_plane"))
            assertEquals(1, cyclingPayload.getInt("payload_schema_version"))
            assertTrue(cyclingPayload.getString("decision_id").startsWith("agent-123456-"))
            assertEquals(123456L, cyclingPayload.getLong("decision_epoch_ms"))
            assertTrue(cyclingPayload.getLong("expires_at_ms") > cyclingPayload.getLong("updated_at_ms"))
            assertEquals(64, cyclingPayload.getString("payload_fingerprint").length)
            val parsedCyclingPayload = AgentFacePayload.fromJson(cyclingPayload.toString())
            assertTrue(parsedCyclingPayload.controlPlaneVerified())
            assertTrue(parsedCyclingPayload.payloadFingerprintVerified)
            assertEquals(118, cyclingPayload.getInt("cycling_zone_2_low_bpm"))
            assertEquals(136, cyclingPayload.getInt("cycling_zone_2_high_bpm"))
            assertEquals("field-cycling-zone-2", cyclingPayload.getString("feedback_key"))

            val micPayload = JSONObject(outputDir.resolve("mic_preempt_dynamic.json").readText())
            assertEquals("watch5-mic-preempt-priority-100", micPayload.getString("feedback_key"))
            assertEquals(
                "watch5-mic-preempt-priority-100",
                micPayload.getJSONObject("dynamic_face").getString("feedback_key")
            )

            val expectedFeedback = protocol.getJSONObject("expected_priority_feedback")
            assertEquals("watch5-priority-learning", expectedFeedback.getString("analyzer_preset"))
            assertEquals(12, expectedFeedback.getInt("min_feedback_keys"))
            val requiredKeys = expectedFeedback.getJSONArray("required_keys").join("\n")
            assertTrue(requiredKeys.contains("watch5-mic-preempt-priority-100"))
            assertTrue(requiredKeys.contains("watch5-root-mic-preempt-priority-100"))
            val requiredEvents = expectedFeedback.getJSONArray("required_events").join("\n")
            assertTrue(requiredEvents.contains("dynamic_context"))
            assertTrue(requiredEvents.contains("preempted_by_mic_rearm_required"))
            val driveDispatch = JSONObject(outputDir.resolve("agent_drive_dispatch_manifest.json").readText())
            assertEquals(1_048_576, driveDispatch.getInt("background_max_bytes"))
            assertTrue(driveDispatch.getBoolean("active_command_manifest_required"))
            val publisherGuard = driveDispatch.getJSONObject("live_safe_publisher_guard")
            assertEquals(
                "diagnostic_visible_watchface_copy_refused",
                publisherGuard.getString("default")
            )
            assertEquals(
                "--allow-diagnostic-watchface-copy",
                publisherGuard.getString("controlled_lab_flag")
            )
            assertTrue(
                publisherGuard.getJSONArray("live_safe_payload_keys")
                    .join("\n")
                    .contains("root_selected_drive")
            )
            assertTrue(
                publisherGuard.getJSONArray("controlled_lab_diagnostic_payload_keys")
                    .join("\n")
                    .contains("priority_selected")
            )
            assertTrue(
                driveDispatch.getJSONArray("verification_fields")
                    .join("\n")
                    .contains("active_command_manifest.status")
            )
            assertTrue(
                driveDispatch.getJSONArray("active_command_manifest_success_criteria")
                    .join("\n")
                    .contains("active_command_manifest.agent_face_json.local_sha256")
            )
            val dispatchEntries = driveDispatch.getJSONArray("entries")
            val payloadEntry = (0 until dispatchEntries.length())
                .map { dispatchEntries.getJSONObject(it) }
                .first { it.getString("kind") == "agent_face_payload" }
            assertTrue(
                payloadEntry.getJSONArray("expected_after_upload")
                    .join("\n")
                    .contains("active_command_manifest.status=ready")
            )
            val rootSelectedDispatch = (0 until dispatchEntries.length())
                .map { dispatchEntries.getJSONObject(it) }
                .first { it.optString("payload_key") == "root_selected_drive" }
            assertEquals("live_safe_agent_copy", rootSelectedDispatch.getString("visible_copy_class"))
            assertEquals(false, rootSelectedDispatch.getBoolean("requires_allow_diagnostic_watchface_copy"))
            assertTrue(
                rootSelectedDispatch.getString("watch_account_publish_command")
                    .contains("publish_staged_agent_face_to_watch_drive.sh")
            )
            assertTrue(
                rootSelectedDispatch.getString("watch_account_publish_command")
                    .contains("--no-background")
            )
            assertTrue(
                !rootSelectedDispatch.getString("watch_account_publish_command")
                    .contains("--allow-diagnostic-watchface-copy")
            )
            val prioritySelectedDispatch = (0 until dispatchEntries.length())
                .map { dispatchEntries.getJSONObject(it) }
                .first { it.optString("payload_key") == "priority_selected" }
            assertEquals("controlled_lab_diagnostic", prioritySelectedDispatch.getString("visible_copy_class"))
            assertEquals(true, prioritySelectedDispatch.getBoolean("requires_controlled_lab_phase"))
            assertEquals(true, prioritySelectedDispatch.getBoolean("requires_allow_diagnostic_watchface_copy"))
            assertTrue(
                prioritySelectedDispatch.getString("watch_account_publish_command")
                    .contains("--allow-diagnostic-watchface-copy")
            )
            assertTrue(
                prioritySelectedDispatch.getJSONArray("expected_after_upload")
                    .join("\n")
                    .contains("restore a live-safe Agent payload")
            )
            val backgroundEntry = (0 until dispatchEntries.length())
                .map { dispatchEntries.getJSONObject(it) }
                .first { it.getString("kind") == "agent_face_background" }
            assertEquals(1_048_576, backgroundEntry.getInt("max_byte_count"))
            assertTrue(backgroundEntry.getInt("byte_count") in 1..1_048_576)

            val phases = protocol.getJSONArray("phases").join("\n")
            assertTrue(phases.contains("cycling_zone_2_ride"))
            assertTrue(phases.contains("biking_hr rows with exact Zx HR visible text"))
            assertTrue(phases.contains("Target Z2 band visible text"))
            assertTrue(phases.contains("cycling_zone_2 low/high BPM Agent Face audit fields"))
            assertTrue(phases.contains("charging_mic_only_sensor_suppression"))
            assertTrue(phases.contains("adaptive_battery_charging_sensor_suppressed=true"))
            assertTrue(phases.contains("adaptive_battery_non_mic_sensor_tracking_enabled=false"))
            assertTrue(phases.contains("mic_heartbeat or audio-read mic proof continues during charging"))
            assertTrue(phases.contains("mic_safety_preempt"))
            assertTrue(phases.contains("mic_preempt_dynamic.json"))
            assertTrue(phases.contains("watch5-mic-preempt-priority-100"))
            assertTrue(phases.contains("post_install_export_and_acceptance"))
            val hardRules = protocol.getJSONArray("hard_rules").join("\n")
            assertTrue(hardRules.contains("During charging, stop non-mic sensor tracking"))
            val installCommands = protocol.getJSONArray("install_commands").join("\n")
            assertTrue(installCommands.contains("adb -s"))
            assertTrue(installCommands.contains("\$PIXEL_SERIAL"))
            assertTrue(installCommands.contains("app/build/outputs/apk/debug/app-debug.apk"))
            assertTrue(installCommands.contains("watchface/build/outputs/apk/debug/watchface-debug.apk"))
            assertTrue(installCommands.contains("watch5_pro_predeploy.sh"))
            assertTrue(installCommands.contains("\$WATCH5_SERIAL"))
            assertTrue(installCommands.contains("--install"))
            assertTrue(installCommands.contains("--require-hrv-runtime"))
            val installRunner = protocol.getString("install_runner_command")
            assertTrue(installRunner.contains("agent_field_protocol_install.py"))
            assertTrue(installRunner.contains("--field-protocol"))
            assertTrue(installRunner.contains("\$FIELD_PROTOCOL_DIR"))
            assertTrue(installRunner.contains("--pixel-serial"))
            assertTrue(installRunner.contains("\$PIXEL_SERIAL"))
            assertTrue(installRunner.contains("--watch5-serial"))
            assertTrue(installRunner.contains("\$WATCH5_SERIAL"))
            assertTrue(installRunner.contains("--execute"))
            assertTrue(installRunner.contains("--strict"))
            val finalCommands = protocol.getJSONArray("final_commands").join("\n")
            assertTrue(finalCommands.contains("agent_export_pipeline.py"))
            assertTrue(finalCommands.contains("--verification-json"))
            assertTrue(finalCommands.contains("\$COMMAND_EVIDENCE"))
            assertTrue(finalCommands.contains("--field-protocol"))
            assertTrue(finalCommands.contains("\$FIELD_PROTOCOL_DIR"))
            assertTrue(finalCommands.contains("agent_galaxy_live_test.py"))
            assertTrue(finalCommands.contains("--label pixel"))
            assertTrue(finalCommands.contains("--family pixel_watch"))
            assertTrue(finalCommands.contains("\$PIXEL_LIVE_DIR"))
            assertTrue(finalCommands.contains("--install-mode adb_apks"))
            assertTrue(finalCommands.contains("\$GALAXY_LIVE_DIR"))
            assertTrue(finalCommands.contains("--require-hrv-runtime"))
            assertTrue(finalCommands.contains("--require-field-proof"))
            assertTrue(finalCommands.contains("--force-upload-wait-seconds 20"))
            assertTrue(finalCommands.contains("--device pixel=pixel_watch"))
            assertTrue(finalCommands.contains("--device watch5=samsung_watch5_pro"))
            assertTrue(finalCommands.contains("--serial"))
            assertTrue(finalCommands.contains("pixel="))
            assertTrue(finalCommands.contains("\$PIXEL_SERIAL"))
            assertTrue(finalCommands.contains("watch5="))
            assertTrue(finalCommands.contains("\$WATCH5_SERIAL"))
            assertTrue(finalCommands.contains("--probe-adb"))
            assertTrue(finalCommands.contains("--tap-watchface"))
            assertTrue(finalCommands.contains("agent_acceptance_run.py"))
            assertTrue(finalCommands.contains("--pipeline-dir"))
            assertTrue(finalCommands.contains("\$PIPELINE_DIR"))
            assertTrue(finalCommands.contains("--command-evidence"))
            assertTrue(finalCommands.contains("--live-test-evidence"))
            assertTrue(finalCommands.contains("\$PIXEL_LIVE_DIR/galaxy_live_test.json"))
            assertTrue(finalCommands.contains("\$GALAXY_LIVE_DIR/galaxy_live_test.json"))
            assertTrue(finalCommands.contains("--require-live-test-evidence"))

            val validate = runProtocol("--validate", outputDir.absolutePath, "--strict")
            assertEquals(validate.output, 0, validate.exitCode)
            assertTrue(JSONObject(validate.output).getJSONObject("validation").getBoolean("valid"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fieldProtocolStrictValidationFailsWhenChargingPhaseOmitsMicProof() {
        val root = Files.createTempDirectory("agent-field-protocol-charging-phase").toFile()
        val outputDir = File(root, "protocol")
        try {
            val run = runProtocol("--output-dir", outputDir.absolutePath, "--updated-at-ms", "123456")
            assertEquals(run.output, 0, run.exitCode)
            val protocolFile = outputDir.resolve("field_protocol.json")
            val protocol = JSONObject(protocolFile.readText())
            val phases = protocol.getJSONArray("phases")
            for (index in 0 until phases.length()) {
                val phase = phases.getJSONObject(index)
                if (phase.getString("id") == "charging_mic_only_sensor_suppression") {
                    phase.put(
                        "required_evidence",
                        JSONArray().put("battery_runtime rows with Charging pressure")
                    )
                }
            }
            protocolFile.writeText(protocol.toString(2))

            val validate = runProtocol("--validate", outputDir.absolutePath, "--strict")
            assertEquals(validate.output, 1, validate.exitCode)
            assertTrue(
                validate.output.contains(
                    "charging_mic_only_sensor_suppression missing required evidence terms"
                )
            )
            assertTrue(validate.output.contains("mic_heartbeat"))
            assertTrue(validate.output.contains("adaptive_battery_mic_always_on=true"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fieldProtocolStrictValidationFailsForJsonWithoutPayloadFiles() {
        val root = Files.createTempDirectory("agent-field-protocol-json-only").toFile()
        val outputDir = File(root, "protocol")
        val jsonOnly = File(root, "field_protocol.json")
        try {
            val run = runProtocol("--output-dir", outputDir.absolutePath, "--updated-at-ms", "123456")
            assertEquals(run.output, 0, run.exitCode)
            jsonOnly.writeText(outputDir.resolve("field_protocol.json").readText())

            val validate = runProtocol("--validate", jsonOnly.absolutePath, "--strict")
            assertEquals(validate.output, 1, validate.exitCode)
            assertTrue(validate.output.contains("root_selected_drive.json missing"))
            assertTrue(validate.output.contains("cycling_zone_2.json missing"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fieldProtocolStrictValidationFailsWhenLabPayloadPublishCommandOmitsExplicitDiagnosticFlag() {
        val root = Files.createTempDirectory("agent-field-protocol-lab-publish-flag").toFile()
        val outputDir = File(root, "protocol")
        try {
            val run = runProtocol("--output-dir", outputDir.absolutePath, "--updated-at-ms", "123456")
            assertEquals(run.output, 0, run.exitCode)
            val protocolFile = outputDir.resolve("field_protocol.json")
            val protocol = JSONObject(protocolFile.readText())
            val dispatch = protocol.getJSONObject("agent_drive_dispatch_manifest")
            val entries = dispatch.getJSONArray("entries")
            for (index in 0 until entries.length()) {
                val entry = entries.getJSONObject(index)
                if (entry.optString("payload_key") == "priority_selected") {
                    entry.put(
                        "watch_account_publish_command",
                        entry.getString("watch_account_publish_command")
                            .replace(" --allow-diagnostic-watchface-copy", "")
                    )
                }
            }
            protocolFile.writeText(protocol.toString(2))
            outputDir.resolve("agent_drive_dispatch_manifest.json").writeText(dispatch.toString(2))

            val validate = runProtocol("--validate", outputDir.absolutePath, "--strict")
            assertEquals(validate.output, 1, validate.exitCode)
            assertTrue(
                validate.output.contains(
                    "priority_selected controlled lab payload missing --allow-diagnostic-watchface-copy"
                )
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fieldProtocolStrictValidationFailsWhenWatch5InstallOmitsHrvRequirement() {
        val root = Files.createTempDirectory("agent-field-protocol-watch5-install").toFile()
        val outputDir = File(root, "protocol")
        try {
            val run = runProtocol("--output-dir", outputDir.absolutePath, "--updated-at-ms", "123456")
            assertEquals(run.output, 0, run.exitCode)
            val protocolFile = outputDir.resolve("field_protocol.json")
            val protocol = JSONObject(protocolFile.readText())
            val installCommands = protocol.getJSONArray("install_commands")
            for (index in 0 until installCommands.length()) {
                val command = installCommands.getString(index)
                if (command.contains("watch5_pro_predeploy.sh")) {
                    installCommands.put(index, command.replace(" --require-hrv-runtime", ""))
                }
            }
            protocolFile.writeText(protocol.toString(2))

            val validate = runProtocol("--validate", outputDir.absolutePath, "--strict")
            assertEquals(validate.output, 1, validate.exitCode)
            assertTrue(validate.output.contains("install_commands watch5_predeploy_install missing required terms"))
            assertTrue(validate.output.contains("--require-hrv-runtime"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fieldProtocolStrictValidationFailsWhenInstallRunnerCannotExecute() {
        val root = Files.createTempDirectory("agent-field-protocol-install-runner-command").toFile()
        val outputDir = File(root, "protocol")
        try {
            val run = runProtocol("--output-dir", outputDir.absolutePath, "--updated-at-ms", "123456")
            assertEquals(run.output, 0, run.exitCode)
            val protocolFile = outputDir.resolve("field_protocol.json")
            val protocol = JSONObject(protocolFile.readText())
            protocol.put(
                "install_runner_command",
                protocol.getString("install_runner_command").replace(" --execute", "")
            )
            protocolFile.writeText(protocol.toString(2))

            val validate = runProtocol("--validate", outputDir.absolutePath, "--strict")
            assertEquals(validate.output, 1, validate.exitCode)
            assertTrue(validate.output.contains("install_runner_command install_runner missing required terms"))
            assertTrue(validate.output.contains("--execute"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fieldProtocolStrictValidationFailsWhenFinalInstallOmitsAdbProbe() {
        val root = Files.createTempDirectory("agent-field-protocol-install-probe").toFile()
        val outputDir = File(root, "protocol")
        try {
            val run = runProtocol("--output-dir", outputDir.absolutePath, "--updated-at-ms", "123456")
            assertEquals(run.output, 0, run.exitCode)
            val protocolFile = outputDir.resolve("field_protocol.json")
            val protocol = JSONObject(protocolFile.readText())
            val finalCommands = protocol.getJSONArray("final_commands")
            for (index in 0 until finalCommands.length()) {
                val command = finalCommands.getString(index)
                if (command.contains("agent_final_install_evidence.py")) {
                    finalCommands.put(index, command.replace(" --probe-adb --tap-watchface", ""))
                }
            }
            protocolFile.writeText(protocol.toString(2))

            val validate = runProtocol("--validate", outputDir.absolutePath, "--strict")
            assertEquals(validate.output, 1, validate.exitCode)
            assertTrue(validate.output.contains("final_commands final_install_evidence missing required terms"))
            assertTrue(validate.output.contains("--probe-adb"))
            assertTrue(validate.output.contains("--tap-watchface"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fieldProtocolStrictValidationFailsWithoutRegularPlanningCycle() {
        val root = Files.createTempDirectory("agent-field-protocol-no-cycle").toFile()
        val outputDir = File(root, "protocol")
        try {
            val run = runProtocol("--output-dir", outputDir.absolutePath, "--updated-at-ms", "123456")
            assertEquals(run.output, 0, run.exitCode)
            val protocolFile = outputDir.resolve("field_protocol.json")
            val protocol = JSONObject(protocolFile.readText())
            protocol.remove("agent_regular_planning_cycle")
            protocolFile.writeText(protocol.toString(2))

            val validate = runProtocol("--validate", outputDir.absolutePath, "--strict")
            assertEquals(validate.output, 1, validate.exitCode)
            assertTrue(validate.output.contains("agent_regular_planning_cycle invalid"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fieldProtocolStrictValidationFailsWithoutAuthorityPackFile() {
        val root = Files.createTempDirectory("agent-field-protocol-no-authority-pack").toFile()
        val outputDir = File(root, "protocol")
        try {
            val run = runProtocol("--output-dir", outputDir.absolutePath, "--updated-at-ms", "123456")
            assertEquals(run.output, 0, run.exitCode)
            outputDir.resolve("agent_decision_authority_pack.json").delete()

            val validate = runProtocol("--validate", outputDir.absolutePath, "--strict")
            assertEquals(validate.output, 1, validate.exitCode)
            assertTrue(validate.output.contains("agent_decision_authority_pack.json missing"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fieldProtocolStrictValidationFailsWithoutSkillPackFile() {
        val root = Files.createTempDirectory("agent-field-protocol-no-skill-pack").toFile()
        val outputDir = File(root, "protocol")
        try {
            val run = runProtocol("--output-dir", outputDir.absolutePath, "--updated-at-ms", "123456")
            assertEquals(run.output, 0, run.exitCode)
            outputDir.resolve("agent_skill_pack.json").delete()

            val validate = runProtocol("--validate", outputDir.absolutePath, "--strict")
            assertEquals(validate.output, 1, validate.exitCode)
            assertTrue(validate.output.contains("agent_skill_pack.json missing"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fieldProtocolStrictValidationFailsWhenAuthorityPackStopsNamingAgentBoss() {
        val root = Files.createTempDirectory("agent-field-protocol-bad-authority-pack").toFile()
        val outputDir = File(root, "protocol")
        try {
            val run = runProtocol("--output-dir", outputDir.absolutePath, "--updated-at-ms", "123456")
            assertEquals(run.output, 0, run.exitCode)
            val protocolFile = outputDir.resolve("field_protocol.json")
            val protocol = JSONObject(protocolFile.readText())
            protocol.getJSONObject("agent_decision_authority_pack")
                .put("decision_authority", "Watch")
                .put("relationship", "peer")
            protocolFile.writeText(protocol.toString(2))
            outputDir.resolve("agent_decision_authority_pack.json").writeText(
                protocol.getJSONObject("agent_decision_authority_pack").toString(2)
            )

            val validate = runProtocol("--validate", outputDir.absolutePath, "--strict")
            assertEquals(validate.output, 1, validate.exitCode)
            assertTrue(validate.output.contains("agent_decision_authority_pack invalid"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fieldProtocolStrictValidationFailsWhenSkillPackLetsWatchDecide() {
        val root = Files.createTempDirectory("agent-field-protocol-bad-skill-pack").toFile()
        val outputDir = File(root, "protocol")
        try {
            val run = runProtocol("--output-dir", outputDir.absolutePath, "--updated-at-ms", "123456")
            assertEquals(run.output, 0, run.exitCode)
            val protocolFile = outputDir.resolve("field_protocol.json")
            val protocol = JSONObject(protocolFile.readText())
            val skillPack = protocol.getJSONObject("agent_skill_pack")
            skillPack
                .put("decision_authority", "Watch")
                .put("app_role", "local_decider")
            skillPack.getJSONArray("skills").getJSONObject(0)
                .put("not_just_in_time", false)
                .put("decision_authority", "Watch")
            protocolFile.writeText(protocol.toString(2))
            outputDir.resolve("agent_skill_pack.json").writeText(skillPack.toString(2))

            val validate = runProtocol("--validate", outputDir.absolutePath, "--strict")
            assertEquals(validate.output, 1, validate.exitCode)
            assertTrue(validate.output.contains("agent_skill_pack invalid"))
            assertTrue(validate.output.contains("decision_authority"))
            assertTrue(validate.output.contains("not_just_in_time"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fieldProtocolStrictValidationFailsWhenSkillPackOmitsRequestedItemScope() {
        val root = Files.createTempDirectory("agent-field-protocol-skill-scope").toFile()
        val outputDir = File(root, "protocol")
        try {
            val run = runProtocol("--output-dir", outputDir.absolutePath, "--updated-at-ms", "123456")
            assertEquals(run.output, 0, run.exitCode)
            val protocolFile = outputDir.resolve("field_protocol.json")
            val protocol = JSONObject(protocolFile.readText())
            val skillPack = protocol.getJSONObject("agent_skill_pack")
            val reducedScope = JSONArray()
            for (index in 0 until skillPack.getJSONArray("scope_items_required").length()) {
                val item = skillPack.getJSONArray("scope_items_required").getString(index)
                if (item != "item_7_movement_cycling_modes") {
                    reducedScope.put(item)
                }
            }
            skillPack.put("scope_items_required", reducedScope)
            val skills = skillPack.getJSONArray("skills")
            for (skillIndex in 0 until skills.length()) {
                val skill = skills.getJSONObject(skillIndex)
                val reducedCovers = JSONArray()
                for (coverIndex in 0 until skill.getJSONArray("covers_items").length()) {
                    val item = skill.getJSONArray("covers_items").getString(coverIndex)
                    if (item != "item_7_movement_cycling_modes") {
                        reducedCovers.put(item)
                    }
                }
                skill.put("covers_items", reducedCovers)
            }
            protocolFile.writeText(protocol.toString(2))
            outputDir.resolve("agent_skill_pack.json").writeText(skillPack.toString(2))

            val validate = runProtocol("--validate", outputDir.absolutePath, "--strict")
            assertEquals(validate.output, 1, validate.exitCode)
            assertTrue(validate.output.contains("agent_skill_pack invalid"))
            assertTrue(validate.output.contains("item_7_movement_cycling_modes"))
            assertTrue(validate.output.contains("skills.coverage"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fieldProtocolStrictValidationFailsWhenGalaxyFieldProofCommandIsWeak() {
        val root = Files.createTempDirectory("agent-field-protocol-galaxy-proof").toFile()
        val outputDir = File(root, "protocol")
        try {
            val run = runProtocol("--output-dir", outputDir.absolutePath, "--updated-at-ms", "123456")
            assertEquals(run.output, 0, run.exitCode)
            val protocolFile = outputDir.resolve("field_protocol.json")
            val protocol = JSONObject(protocolFile.readText())
            val finalCommands = protocol.getJSONArray("final_commands")
            for (index in 0 until finalCommands.length()) {
                val command = finalCommands.getString(index)
                if (command.contains("agent_galaxy_live_test.py") &&
                    command.contains("\$GALAXY_LIVE_DIR")
                ) {
                    finalCommands.put(index, command.replace(" --require-field-proof", ""))
                }
            }
            protocolFile.writeText(protocol.toString(2))

            val validate = runProtocol("--validate", outputDir.absolutePath, "--strict")
            assertEquals(validate.output, 1, validate.exitCode)
            assertTrue(validate.output.contains("final_commands galaxy_live_field_proof missing required terms"))
            assertTrue(validate.output.contains("--require-field-proof"))
            assertTrue(validate.output.contains("\$GALAXY_LIVE_DIR"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fieldProtocolStrictValidationFailsWhenPixelFieldProofCommandIsWeak() {
        val root = Files.createTempDirectory("agent-field-protocol-pixel-proof").toFile()
        val outputDir = File(root, "protocol")
        try {
            val run = runProtocol("--output-dir", outputDir.absolutePath, "--updated-at-ms", "123456")
            assertEquals(run.output, 0, run.exitCode)
            val protocolFile = outputDir.resolve("field_protocol.json")
            val protocol = JSONObject(protocolFile.readText())
            val finalCommands = protocol.getJSONArray("final_commands")
            for (index in 0 until finalCommands.length()) {
                val command = finalCommands.getString(index)
                if (command.contains("agent_galaxy_live_test.py") &&
                    command.contains("\$PIXEL_LIVE_DIR")
                ) {
                    finalCommands.put(index, command.replace(" --install-mode adb_apks", ""))
                }
            }
            protocolFile.writeText(protocol.toString(2))

            val validate = runProtocol("--validate", outputDir.absolutePath, "--strict")
            assertEquals(validate.output, 1, validate.exitCode)
            assertTrue(validate.output.contains("final_commands pixel_live_field_proof missing required terms"))
            assertTrue(validate.output.contains("--install-mode"))
            assertTrue(validate.output.contains("adb_apks"))
            assertTrue(validate.output.contains("\$PIXEL_LIVE_DIR"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fieldProtocolStrictValidationFailsWhenAcceptanceOmitsCommandEvidence() {
        val root = Files.createTempDirectory("agent-field-protocol-acceptance-command").toFile()
        val outputDir = File(root, "protocol")
        try {
            val run = runProtocol("--output-dir", outputDir.absolutePath, "--updated-at-ms", "123456")
            assertEquals(run.output, 0, run.exitCode)
            val protocolFile = outputDir.resolve("field_protocol.json")
            val protocol = JSONObject(protocolFile.readText())
            val finalCommands = protocol.getJSONArray("final_commands")
            for (index in 0 until finalCommands.length()) {
                val command = finalCommands.getString(index)
                if (command.contains("agent_acceptance_run.py")) {
                    finalCommands.put(
                        index,
                        command.replace("--command-evidence \"\$COMMAND_EVIDENCE\" ", "")
                    )
                }
            }
            protocolFile.writeText(protocol.toString(2))

            val validate = runProtocol("--validate", outputDir.absolutePath, "--strict")
            assertEquals(validate.output, 1, validate.exitCode)
            assertTrue(validate.output.contains("final_commands acceptance_run missing required terms"))
            assertTrue(validate.output.contains("--command-evidence"))
            assertTrue(validate.output.contains("\$COMMAND_EVIDENCE"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fieldProtocolStrictValidationFailsWhenAcceptanceOmitsLiveTestEvidence() {
        val root = Files.createTempDirectory("agent-field-protocol-acceptance-live").toFile()
        val outputDir = File(root, "protocol")
        try {
            val run = runProtocol("--output-dir", outputDir.absolutePath, "--updated-at-ms", "123456")
            assertEquals(run.output, 0, run.exitCode)
            val protocolFile = outputDir.resolve("field_protocol.json")
            val protocol = JSONObject(protocolFile.readText())
            val finalCommands = protocol.getJSONArray("final_commands")
            for (index in 0 until finalCommands.length()) {
                val command = finalCommands.getString(index)
                if (command.contains("agent_acceptance_run.py")) {
                    finalCommands.put(
                        index,
                        command.replace(
                            "--live-test-evidence \"\$PIXEL_LIVE_DIR/galaxy_live_test.json\" " +
                                "--live-test-evidence \"\$GALAXY_LIVE_DIR/galaxy_live_test.json\" " +
                                "--require-live-test-evidence ",
                            ""
                        )
                    )
                }
            }
            protocolFile.writeText(protocol.toString(2))

            val validate = runProtocol("--validate", outputDir.absolutePath, "--strict")
            assertEquals(validate.output, 1, validate.exitCode)
            assertTrue(validate.output.contains("final_commands acceptance_run missing required terms"))
            assertTrue(validate.output.contains("--live-test-evidence"))
            assertTrue(validate.output.contains("\$PIXEL_LIVE_DIR/galaxy_live_test.json"))
            assertTrue(validate.output.contains("\$GALAXY_LIVE_DIR/galaxy_live_test.json"))
            assertTrue(validate.output.contains("--require-live-test-evidence"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fieldProtocolStrictValidationFailsWhenPipelineOmitsFieldProtocol() {
        val root = Files.createTempDirectory("agent-field-protocol-final-command").toFile()
        val outputDir = File(root, "protocol")
        try {
            val run = runProtocol("--output-dir", outputDir.absolutePath, "--updated-at-ms", "123456")
            assertEquals(run.output, 0, run.exitCode)
            val protocolFile = outputDir.resolve("field_protocol.json")
            val protocol = JSONObject(protocolFile.readText())
            val finalCommands = protocol.getJSONArray("final_commands")
            for (index in 0 until finalCommands.length()) {
                val command = finalCommands.getString(index)
                if (command.contains("agent_export_pipeline.py")) {
                    finalCommands.put(
                        index,
                        command.replace("--field-protocol \"\$FIELD_PROTOCOL_DIR\" ", "")
                    )
                }
            }
            protocolFile.writeText(protocol.toString(2))

            val validate = runProtocol("--validate", outputDir.absolutePath, "--strict")
            assertEquals(validate.output, 1, validate.exitCode)
            assertTrue(validate.output.contains("final_commands export_pipeline missing required terms"))
            assertTrue(validate.output.contains("--field-protocol"))
            assertTrue(validate.output.contains("\$FIELD_PROTOCOL_DIR"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fieldProtocolStrictValidationFailsWhenPipelineOmitsCommandEvidence() {
        val root = Files.createTempDirectory("agent-field-protocol-final-command-evidence").toFile()
        val outputDir = File(root, "protocol")
        try {
            val run = runProtocol("--output-dir", outputDir.absolutePath, "--updated-at-ms", "123456")
            assertEquals(run.output, 0, run.exitCode)
            val protocolFile = outputDir.resolve("field_protocol.json")
            val protocol = JSONObject(protocolFile.readText())
            val finalCommands = protocol.getJSONArray("final_commands")
            for (index in 0 until finalCommands.length()) {
                val command = finalCommands.getString(index)
                if (command.contains("agent_export_pipeline.py")) {
                    finalCommands.put(
                        index,
                        command.replace("--verification-json \"\$COMMAND_EVIDENCE\" ", "")
                    )
                }
            }
            protocolFile.writeText(protocol.toString(2))

            val validate = runProtocol("--validate", outputDir.absolutePath, "--strict")
            assertEquals(validate.output, 1, validate.exitCode)
            assertTrue(validate.output.contains("final_commands export_pipeline missing required terms"))
            assertTrue(validate.output.contains("--verification-json"))
            assertTrue(validate.output.contains("\$COMMAND_EVIDENCE"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fieldProtocolStrictValidationFailsWhenPriorityFeedbackContractKeyIsMissing() {
        val root = Files.createTempDirectory("agent-field-protocol-feedback-key").toFile()
        val outputDir = File(root, "protocol")
        try {
            val run = runProtocol("--output-dir", outputDir.absolutePath, "--updated-at-ms", "123456")
            assertEquals(run.output, 0, run.exitCode)
            val protocolFile = outputDir.resolve("field_protocol.json")
            val protocol = JSONObject(protocolFile.readText())
            protocol.getJSONObject("expected_priority_feedback")
                .put("required_keys", JSONArray().put("watch5-root-selected-drive"))
            protocolFile.writeText(protocol.toString(2))

            val validate = runProtocol("--validate", outputDir.absolutePath, "--strict")
            assertEquals(validate.output, 1, validate.exitCode)
            assertTrue(validate.output.contains("expected_priority_feedback missing required_keys"))
            assertTrue(validate.output.contains("watch5-mic-preempt-priority-100"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fieldProtocolStrictValidationFailsWhenExpectedFeedbackIsNotPayloadBacked() {
        val root = Files.createTempDirectory("agent-field-protocol-feedback-source").toFile()
        val outputDir = File(root, "protocol")
        try {
            val run = runProtocol("--output-dir", outputDir.absolutePath, "--updated-at-ms", "123456")
            assertEquals(run.output, 0, run.exitCode)
            val protocolFile = outputDir.resolve("field_protocol.json")
            val protocol = JSONObject(protocolFile.readText())
            protocol.getJSONObject("payloads")
                .getJSONObject("mic_preempt_dynamic")
                .getJSONObject("dynamic_face")
                .put("feedback_key", "wrong-dynamic-mic-key")
            protocolFile.writeText(protocol.toString(2))

            val validate = runProtocol("--validate", outputDir.absolutePath, "--strict")
            assertEquals(validate.output, 1, validate.exitCode)
            assertTrue(
                validate.output.contains(
                    "watch5-mic-preempt-priority-100 for dynamic_context is not backed"
                )
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fieldProtocolStrictValidationFailsWhenPayloadFileIsCorrupt() {
        val root = Files.createTempDirectory("agent-field-protocol-corrupt").toFile()
        val outputDir = File(root, "protocol")
        try {
            val run = runProtocol("--output-dir", outputDir.absolutePath, "--updated-at-ms", "123456")
            assertEquals(run.output, 0, run.exitCode)
            outputDir.resolve("cycling_zone_2.json").writeText("{")

            val validate = runProtocol("--validate", outputDir.absolutePath, "--strict")
            assertEquals(validate.output, 1, validate.exitCode)
            assertTrue(validate.output.contains("cycling_zone_2.json is not valid JSON"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fieldProtocolInstallRunnerDryRunsBothWatchInstalls() {
        val root = Files.createTempDirectory("agent-field-protocol-install-runner").toFile()
        val outputDir = File(root, "protocol")
        val fakeRepo = File(root, "repo")
        writeFakeInstallArtifacts(fakeRepo)
        try {
            val protocol = runProtocol("--output-dir", outputDir.absolutePath, "--updated-at-ms", "123456")
            assertEquals(protocol.output, 0, protocol.exitCode)

            val run = runInstallRunner(
                "--field-protocol", outputDir.absolutePath,
                "--repo-root", fakeRepo.absolutePath,
                "--pixel-serial", "PIXEL123",
                "--watch5-serial", "WATCH5123",
                "--strict"
            )

            assertEquals(run.output, 0, run.exitCode)
            val result = JSONObject(run.output)
            assertEquals("agent_field_protocol_install_runner", result.getString("role"))
            assertEquals("dry_run", result.getString("mode"))
            assertTrue(result.getBoolean("valid"))
            assertTrue(result.getBoolean("ready_to_execute"))
            assertTrue(!result.getBoolean("executed"))
            assertEquals(0, result.getJSONArray("missing_serials").length())
            val commands = result.getJSONArray("commands").join("\n")
            assertTrue(commands.contains("pixel_app_install"))
            assertTrue(commands.contains("PIXEL123"))
            assertTrue(commands.contains("pixel_disable_auto_rotation"))
            assertTrue(commands.contains("pixel_lock_user_rotation_0"))
            assertTrue(commands.contains("pixel_verify_user_rotation_locked"))
            assertTrue(commands.contains("pixel_grant_RECORD_AUDIO"))
            assertTrue(commands.contains("pixel_start_main_activity"))
            assertTrue(commands.contains("watch5_predeploy_install"))
            assertTrue(commands.contains("WATCH5123"))
            assertTrue(commands.contains("watch5_disable_auto_rotation"))
            assertTrue(commands.contains("watch5_lock_user_rotation_0"))
            assertTrue(commands.contains("watch5_verify_user_rotation_locked"))
            assertTrue(commands.contains("--require-hrv-runtime"))
            assertTrue(commands.contains("\"status\":\"planned\"") || commands.contains("\"status\": \"planned\""))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fieldProtocolInstallRunnerPlansBoundedWirelessAdbPreflight() {
        val root = Files.createTempDirectory("agent-field-protocol-install-runner-adb").toFile()
        val outputDir = File(root, "protocol")
        val fakeRepo = File(root, "repo")
        writeFakeInstallArtifacts(fakeRepo)
        try {
            val protocol = runProtocol("--output-dir", outputDir.absolutePath, "--updated-at-ms", "123456")
            assertEquals(protocol.output, 0, protocol.exitCode)

            val run = runInstallRunner(
                "--field-protocol", outputDir.absolutePath,
                "--repo-root", fakeRepo.absolutePath,
                "--pixel-serial", "192.0.2.10:5555",
                "--watch5-serial", "192.0.2.20:44763",
                "--strict"
            )

            assertEquals(run.output, 0, run.exitCode)
            val result = JSONObject(run.output)
            val commands = result.getJSONArray("commands")
            fun indexOfCommand(name: String): Int {
                for (index in 0 until commands.length()) {
                    if (commands.getJSONObject(index).getString("name") == name) {
                        return index
                    }
                }
                return -1
            }

            val pixelConnect = indexOfCommand("pixel_adb_connect")
            val pixelState = indexOfCommand("pixel_adb_get_state")
            val pixelRotationLock = indexOfCommand("pixel_lock_user_rotation_0")
            val pixelRotationVerify = indexOfCommand("pixel_verify_user_rotation_locked")
            val pixelInstall = indexOfCommand("pixel_app_install")
            val watch5Connect = indexOfCommand("watch5_adb_connect")
            val watch5State = indexOfCommand("watch5_adb_get_state")
            val watch5RotationLock = indexOfCommand("watch5_lock_user_rotation_0")
            val watch5RotationVerify = indexOfCommand("watch5_verify_user_rotation_locked")
            val watch5Install = indexOfCommand("watch5_predeploy_install")
            assertTrue(pixelConnect >= 0)
            assertTrue(pixelState > pixelConnect)
            assertTrue(pixelRotationLock > pixelState)
            assertTrue(pixelRotationVerify > pixelRotationLock)
            assertTrue(pixelInstall > pixelRotationVerify)
            assertTrue(watch5Connect >= 0)
            assertTrue(watch5State > watch5Connect)
            assertTrue(watch5RotationLock > watch5State)
            assertTrue(watch5RotationVerify > watch5RotationLock)
            assertTrue(watch5Install > watch5RotationVerify)
            assertEquals(35, commands.getJSONObject(pixelConnect).getInt("timeout_seconds"))
            assertEquals(12, commands.getJSONObject(pixelState).getInt("timeout_seconds"))
            assertEquals(8, commands.getJSONObject(pixelRotationVerify).getInt("timeout_seconds"))
            assertEquals("lock 0", commands.getJSONObject(pixelRotationVerify).getString("expected_stdout_contains"))
            assertEquals("adb", commands.getJSONObject(watch5Connect).getJSONArray("argv").getString(0))
            assertEquals("connect", commands.getJSONObject(watch5Connect).getJSONArray("argv").getString(1))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fieldProtocolInstallRunnerContinuesOtherWatchAfterDevicePreflightFails() {
        val root = Files.createTempDirectory("agent-field-protocol-install-runner-partial").toFile()
        val outputDir = File(root, "protocol")
        val fakeRepo = File(root, "repo")
        val adbLog = File(root, "adb.log")
        val predeployLog = File(root, "predeploy.log")
        writeFakeInstallArtifacts(fakeRepo)
        val fakeAdb = File(root, "fake-adb.sh")
        fakeAdb.writeText(
            """
            |#!/bin/sh
            |echo "${'$'}*" >> '${adbLog.absolutePath}'
            |if [ "${'$'}1" = "connect" ] && [ "${'$'}2" = "192.0.2.10:5555" ]; then
            |  echo "pixel unavailable" >&2
            |  exit 1
            |fi
            |if [ "${'$'}3" = "shell" ] && [ "${'$'}4" = "settings" ] && [ "${'$'}5" = "get" ]; then
            |  echo "0"
            |  exit 0
            |fi
            |if [ "${'$'}3" = "shell" ] && [ "${'$'}4" = "cmd" ] && [ "${'$'}5" = "window" ] && [ "${'$'}6" = "user-rotation" ]; then
            |  echo "lock 0"
            |  exit 0
            |fi
            |exit 0
            |
            """.trimMargin()
        )
        fakeAdb.setExecutable(true)
        val fakePredeploy = File(fakeRepo, "skills/clawhark-watch/scripts/watch5_pro_predeploy.sh")
        fakePredeploy.parentFile?.mkdirs()
        fakePredeploy.writeText(
            """
            |#!/bin/sh
            |echo "${'$'}*" >> '${predeployLog.absolutePath}'
            |exit 0
            |
            """.trimMargin()
        )
        fakePredeploy.setExecutable(true)
        try {
            val protocol = runProtocol("--output-dir", outputDir.absolutePath, "--updated-at-ms", "123456")
            assertEquals(protocol.output, 0, protocol.exitCode)

            val run = runInstallRunner(
                "--field-protocol", outputDir.absolutePath,
                "--repo-root", fakeRepo.absolutePath,
                "--adb", fakeAdb.absolutePath,
                "--pixel-serial", "192.0.2.10:5555",
                "--watch5-serial", "192.0.2.20:44763",
                "--execute",
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val result = JSONObject(run.output)
            assertTrue(!result.getBoolean("valid"))
            assertTrue(result.getBoolean("executed"))
            assertTrue(result.getJSONArray("failed_required_commands").join("\n").contains("pixel_adb_connect"))
            assertTrue(result.getJSONArray("failed_devices").join("\n").contains("pixel"))
            assertTrue(!result.getJSONArray("failed_devices").join("\n").contains("watch5"))
            val commands = result.getJSONArray("commands")
            fun statusOf(name: String): String {
                for (index in 0 until commands.length()) {
                    val command = commands.getJSONObject(index)
                    if (command.getString("name") == name) {
                        return command.getString("status")
                    }
                }
                return ""
            }

            assertEquals("fail", statusOf("pixel_adb_connect"))
            assertEquals("skipped", statusOf("pixel_adb_get_state"))
            assertEquals("skipped", statusOf("pixel_disable_auto_rotation"))
            assertEquals("skipped", statusOf("pixel_app_install"))
            assertEquals("pass", statusOf("watch5_adb_connect"))
            assertEquals("pass", statusOf("watch5_adb_get_state"))
            assertEquals("pass", statusOf("watch5_verify_user_rotation_locked"))
            assertEquals("pass", statusOf("watch5_predeploy_install"))
            val adbCalls = adbLog.readText()
            assertTrue(adbCalls.contains("connect 192.0.2.10:5555"))
            assertTrue(adbCalls.contains("connect 192.0.2.20:44763"))
            assertTrue(predeployLog.readText().contains("--require-hrv-runtime"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fieldProtocolInstallRunnerTreatsFailedAdbConnectOutputAsFailure() {
        val root = Files.createTempDirectory("agent-field-protocol-install-runner-connect-output").toFile()
        val outputDir = File(root, "protocol")
        val fakeRepo = File(root, "repo")
        writeFakeInstallArtifacts(fakeRepo)
        val fakeAdb = File(root, "fake-adb.sh")
        fakeAdb.writeText(
            """
            |#!/bin/sh
            |if [ "${'$'}1" = "connect" ]; then
            |  echo "failed to connect to '${'$'}2': Connection refused"
            |  exit 0
            |fi
            |exit 0
            |
            """.trimMargin()
        )
        fakeAdb.setExecutable(true)
        try {
            val protocol = runProtocol("--output-dir", outputDir.absolutePath, "--updated-at-ms", "123456")
            assertEquals(protocol.output, 0, protocol.exitCode)

            val run = runInstallRunner(
                "--field-protocol", outputDir.absolutePath,
                "--repo-root", fakeRepo.absolutePath,
                "--adb", fakeAdb.absolutePath,
                "--device", "watch5",
                "--watch5-serial", "192.0.2.20:44763",
                "--execute",
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val result = JSONObject(run.output)
            assertTrue(!result.getBoolean("valid"))
            assertTrue(result.getJSONArray("failed_devices").join("\n").contains("watch5"))
            val commands = result.getJSONArray("commands")
            fun statusOf(name: String): String {
                for (index in 0 until commands.length()) {
                    val command = commands.getJSONObject(index)
                    if (command.getString("name") == name) {
                        return command.getString("status")
                    }
                }
                return ""
            }

            assertEquals("fail", statusOf("watch5_adb_connect"))
            assertEquals("skipped", statusOf("watch5_adb_get_state"))
            assertEquals("skipped", statusOf("watch5_predeploy_install"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fieldProtocolInstallRunnerFailsStrictWhenSerialMissing() {
        val root = Files.createTempDirectory("agent-field-protocol-install-runner-missing").toFile()
        val outputDir = File(root, "protocol")
        val fakeRepo = File(root, "repo")
        writeFakeInstallArtifacts(fakeRepo)
        try {
            val protocol = runProtocol("--output-dir", outputDir.absolutePath, "--updated-at-ms", "123456")
            assertEquals(protocol.output, 0, protocol.exitCode)

            val run = runInstallRunner(
                "--field-protocol", outputDir.absolutePath,
                "--repo-root", fakeRepo.absolutePath,
                "--pixel-serial", "PIXEL123",
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val result = JSONObject(run.output)
            assertTrue(!result.getBoolean("valid"))
            assertTrue(result.getJSONArray("missing_serials").join("\n").contains("watch5"))
            assertTrue(result.getJSONArray("commands").join("\n").contains("\"status\":\"blocked\"") ||
                result.getJSONArray("commands").join("\n").contains("\"status\": \"blocked\""))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fieldProtocolMarkdownNamesTheRequiredFinalCommands() {
        val run = runProtocol("--format", "markdown", "--updated-at-ms", "123456")

        assertEquals(run.output, 0, run.exitCode)
        assertTrue(run.output.contains("Agent Field Acceptance Protocol"))
        assertTrue(run.output.contains("Install Commands"))
        assertTrue(run.output.contains("Agent Authority Pack"))
        assertTrue(run.output.contains("agent_decision_authority_pack.json"))
        assertTrue(run.output.contains("agent_skill_pack.json"))
        assertTrue(run.output.contains("watch5_pro_predeploy.sh"))
        assertTrue(run.output.contains("--require-hrv-runtime"))
        assertTrue(run.output.contains("agent_field_protocol_install.py"))
        assertTrue(run.output.contains("agent_command_evidence.py"))
        assertTrue(run.output.contains("agent_galaxy_live_test.py"))
        assertTrue(run.output.contains("--label pixel"))
        assertTrue(run.output.contains("--install-mode adb_apks"))
        assertTrue(run.output.contains("--require-field-proof"))
        assertTrue(run.output.contains("agent_final_install_evidence.py"))
        assertTrue(run.output.contains("agent_acceptance_run.py"))
    }

    private fun runProtocol(vararg args: String): RunResult {
        val script = File("../skills/clawhark-watch/scripts/agent_field_protocol.py").absoluteFile
        val run = ScriptProcessRunner.run(
            description = "Agent field protocol script",
            timeoutSeconds = 10,
            command = listOf("python3", script.path) + args.toList()
        )
        return RunResult(run.exitCode, run.output)
    }

    private fun runInstallRunner(vararg args: String): RunResult {
        val script = File("../skills/clawhark-watch/scripts/agent_field_protocol_install.py").absoluteFile
        val run = ScriptProcessRunner.run(
            description = "Agent field protocol install runner",
            timeoutSeconds = 10,
            command = listOf("python3", script.path) + args.toList()
        )
        return RunResult(run.exitCode, run.output)
    }

    private fun writeFakeInstallArtifacts(root: File) {
        listOf(
            "app/build/outputs/apk/debug/app-debug.apk",
            "watchface/build/outputs/apk/debug/watchface-debug.apk",
            "app/libs/samsung-health-sensor-api.aar"
        ).forEach { path ->
            val file = File(root, path)
            file.parentFile?.mkdirs()
            file.writeText("fake")
        }
    }

    private data class RunResult(
        val exitCode: Int,
        val output: String
    )
}
