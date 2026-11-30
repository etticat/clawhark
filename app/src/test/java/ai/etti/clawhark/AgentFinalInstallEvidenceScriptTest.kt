package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

class AgentFinalInstallEvidenceScriptTest {
    @Test
    fun finalInstallEvidenceTemplateStaysInvalidUntilRuntimeFactsAreConfirmed() {
        val root = Files.createTempDirectory("agent-final-install-template").toFile()
        val pipelineDir = writePipeline(root)
        try {
            val run = runEvidence(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--device", "pixel=pixel_watch",
                "--device", "watch5=samsung_watch5_pro"
            )

            assertEquals(run.output, 0, run.exitCode)
            val result = JSONObject(run.output)
            assertFalse(result.getJSONObject("validation").getBoolean("valid"))
            val failed = result.getJSONObject("validation").getJSONObject("failed_device_checks")
            assertTrue(failed.getJSONArray("pixel").join("\n").contains("installed"))
            assertTrue(failed.getJSONArray("pixel").join("\n").contains("mic_unsilenced"))
            assertTrue(failed.getJSONArray("watch5").join("\n").contains("watchface_opens_clawhark"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun finalInstallEvidenceValidatesWhenAllRequiredPostInstallFactsArePresent() {
        val root = Files.createTempDirectory("agent-final-install-valid").toFile()
        val pipelineDir = writePipeline(root)
        val output = File(root, "final-install-evidence.json")
        val fakeAdb = writeFakeAdb(
            root,
            JSONObject()
                .put("hrv_available", true)
                .put("hrv_rmssd_ms", 42.5)
                .put("samsung_heart_rate_tracker_started", true)
                .put("samsung_heart_rate_continuous_ibi_samples_seen", 12)
        )
        try {
            val run = runEvidence(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--device", "pixel=pixel_watch",
                "--device", "watch5=samsung_watch5_pro",
                "--serial", "pixel=pixel-serial",
                "--serial", "watch5=watch5-serial",
                "--adb", fakeAdb.absolutePath,
                "--probe-adb",
                "--tap-watchface",
                "--output", output.absolutePath,
                "--strict"
            )

            assertEquals(run.output, 0, run.exitCode)
            val result = JSONObject(run.output)
            assertTrue(result.getJSONObject("validation").getBoolean("valid"))
            assertTrue(output.isFile)

            val validate = runEvidence("--validate", output.absolutePath, "--strict")
            assertEquals(validate.output, 0, validate.exitCode)
            val saved = JSONObject(output.readText())
            val manifestFile = File(pipelineDir, "manifest.json")
            val manifestSha = sha256(manifestFile)
            assertEquals("clawhark_final_install_evidence", saved.getString("role"))
            assertEquals(manifestSha, saved.getString("pipeline_manifest_sha256"))
            assertEquals(2, saved.getJSONArray("devices").length())
            val pixelDevice = saved.getJSONArray("devices").getJSONObject(0)
            assertEquals(manifestSha, pixelDevice.getString("post_install_pipeline_manifest_sha256"))
            assertTrue(pixelDevice.getBoolean("watchface_selected"))
            assertEquals("adb_probe", pixelDevice.getString("watchface_selected_source"))
            assertTrue(pixelDevice.getBoolean("package_versions_current"))
            assertEquals("adb_probe", pixelDevice.getString("package_versions_current_source"))
            assertTrue(pixelDevice.getBoolean("installed"))
            assertEquals("adb_probe", pixelDevice.getString("installed_source"))
            assertTrue(
                pixelDevice.getJSONObject("adb_probe")
                    .getBoolean("app_package_path_exact_package")
            )
            assertTrue(
                pixelDevice.getJSONObject("adb_probe")
                    .getBoolean("watchface_package_path_exact_package")
            )
            assertEquals(
                "1.4.0",
                pixelDevice.getJSONObject("adb_probe").getString("app_version_name")
            )
            assertEquals(28, pixelDevice.getJSONObject("adb_probe").getInt("app_version_code"))
            assertEquals(
                "1.4.0",
                pixelDevice.getJSONObject("adb_probe").getString("watchface_version_name")
            )
            assertEquals(28, pixelDevice.getJSONObject("adb_probe").getInt("watchface_version_code"))
            assertTrue(pixelDevice.getBoolean("rotation_locked"))
            assertEquals("adb_probe", pixelDevice.getString("rotation_locked_source"))
            assertTrue(
                pixelDevice.getJSONObject("adb_probe")
                    .getBoolean("rotation_accelerometer_disabled")
            )
            assertTrue(
                pixelDevice.getJSONObject("adb_probe")
                    .getBoolean("rotation_user_rotation_zero")
            )
            assertTrue(
                pixelDevice.getJSONObject("adb_probe")
                    .getBoolean("rotation_user_rotation_locked")
            )
            assertTrue(
                pixelDevice.getJSONObject("adb_probe")
                    .getBoolean("watchface_selection_readable")
            )
            assertEquals(
                "clawhark_package",
                pixelDevice.getJSONObject("adb_probe")
                    .getString("watchface_selection_kind")
            )
            assertEquals(
                "ai.etti.clawhark.face",
                pixelDevice.getJSONObject("adb_probe")
                    .getString("watchface_selected_package")
            )
            assertTrue(pixelDevice.getBoolean("agent_executor_contract_verified"))
            assertEquals("adb_probe", pixelDevice.getString("agent_executor_contract_verified_source"))
            assertTrue(
                pixelDevice.getJSONObject("adb_probe")
                    .getBoolean("agent_executor_contract_verified")
            )
            assertTrue(pixelDevice.getBoolean("watchface_decision_trace_verified"))
            assertEquals("adb_probe", pixelDevice.getString("watchface_decision_trace_verified_source"))
            assertTrue(
                pixelDevice.getJSONObject("adb_probe")
                    .getBoolean("watchface_decision_trace_verified")
            )
            assertEquals(
                "status_bridge",
                pixelDevice.getJSONObject("adb_probe")
                    .getString("watchface_decision_trace_surface")
            )
            assertEquals(
                "Agent",
                pixelDevice.getJSONObject("adb_probe")
                    .getString("watchface_decision_trace_decision_authority")
            )
            assertTrue(
                pixelDevice.getJSONObject("adb_probe")
                    .getBoolean("watchface_decision_trace_agent_is_authority")
            )
            assertEquals(
                "ExecuteAgent",
                pixelDevice.getJSONObject("adb_probe")
                    .getString("agent_execution_outcome")
            )
            assertEquals(
                "Agent",
                pixelDevice.getJSONObject("adb_probe")
                    .getString("agent_execution_owner")
            )
            assertTrue(
                pixelDevice.getJSONObject("adb_probe")
                    .getBoolean("agent_execution_evidence_present")
            )
            assertTrue(pixelDevice.getBoolean("agent_drive_payload_verified"))
            assertEquals("adb_probe", pixelDevice.getString("agent_drive_payload_verified_source"))
            assertTrue(
                pixelDevice.getJSONObject("adb_probe")
                    .getBoolean("agent_drive_payload_verified")
            )
            assertTrue(
                pixelDevice.getJSONObject("adb_probe")
                    .getBoolean("agent_face_file_readable")
            )
            val drivePayloadDiagnostics = pixelDevice.getJSONObject("adb_probe")
                .getJSONObject("agent_drive_payload_diagnostics")
            assertTrue(drivePayloadDiagnostics.getBoolean("drive_marker_sha_matches_agent_face_file"))
            assertTrue(drivePayloadDiagnostics.getBoolean("drive_marker_bytes_match_agent_face_file"))
            assertTrue(
                drivePayloadDiagnostics.getJSONArray("agent_face_file_standing_directive_names")
                    .join("\n")
                    .contains("battery_16h")
            )
            assertEquals(
                0,
                drivePayloadDiagnostics
                    .getJSONArray("agent_face_file_standing_directive_missing_names")
                    .length()
            )
            assertTrue(pixelDevice.getBoolean("agent_watchface_plan_verified"))
            assertEquals("adb_probe", pixelDevice.getString("agent_watchface_plan_verified_source"))
            assertTrue(
                pixelDevice.getJSONObject("adb_probe")
                    .getBoolean("agent_watchface_plan_verified")
            )
            assertTrue(pixelDevice.getBoolean("agent_drive_background_verified"))
            assertEquals("adb_probe", pixelDevice.getString("agent_drive_background_verified_source"))
            assertTrue(
                pixelDevice.getJSONObject("adb_probe")
                    .getBoolean("agent_drive_background_verified")
            )
            assertEquals(
                "pineapple.png",
                pixelDevice.getJSONObject("adb_probe")
                    .getString("agent_face_background_drive_file_name")
            )
            assertEquals(
                64,
                pixelDevice.getJSONObject("adb_probe")
                    .getInt("background_file_bytes")
            )
            assertTrue(
                pixelDevice.getJSONObject("adb_probe")
                    .getBoolean("mic_audio_dumpsys_verified")
            )
            assertTrue(pixelDevice.getBoolean("watchface_opens_clawhark"))
            assertEquals("adb_probe", pixelDevice.getString("watchface_opens_clawhark_source"))
            assertTrue(
                pixelDevice.getJSONObject("adb_probe")
                    .getBoolean("watchface_tap_activity_readable")
            )
            assertTrue(
                pixelDevice.getJSONObject("adb_probe")
                    .getBoolean("watchface_tap_activity_exact_package")
            )
            assertTrue(
                pixelDevice.getJSONObject("adb_probe")
                    .getBoolean("watchface_tap_activity_resumed_marker")
            )
            val watch5Probe = saved.getJSONArray("devices")
                .getJSONObject(1)
                .getJSONObject("adb_probe")
            assertTrue(watch5Probe.getBoolean("hrv_verified"))
            assertTrue(watch5Probe.getBoolean("hrv_accepted_rmssd_present"))
            assertTrue(watch5Probe.getBoolean("hrv_tracker_started"))
            assertTrue(watch5Probe.getBoolean("hrv_ibi_seen"))
            assertEquals(42.5, watch5Probe.getDouble("hrv_accepted_rmssd_ms"), 0.001)
            assertEquals(12, watch5Probe.getInt("hrv_samsung_ibi_samples_seen"))

            val missingTapDetails = File(root, "final-install-missing-tap-details.json")
            val tamperedTap = JSONObject(saved.toString())
            tamperedTap.getJSONArray("devices")
                .getJSONObject(0)
                .getJSONObject("adb_probe")
                .remove("watchface_tap_activity_exact_package")
            missingTapDetails.writeText(tamperedTap.toString(2))
            val missingTapValidation = runEvidence("--validate", missingTapDetails.absolutePath, "--strict")
            assertEquals(missingTapValidation.output, 1, missingTapValidation.exitCode)
            assertTrue(missingTapValidation.output.contains("watchface_opens_clawhark"))

            val missingPackagePathDetails = File(root, "final-install-missing-package-path-details.json")
            val tamperedPackagePath = JSONObject(saved.toString())
            tamperedPackagePath.getJSONArray("devices")
                .getJSONObject(0)
                .getJSONObject("adb_probe")
                .remove("app_package_path_exact_package")
            missingPackagePathDetails.writeText(tamperedPackagePath.toString(2))
            val missingPackagePathValidation = runEvidence(
                "--validate",
                missingPackagePathDetails.absolutePath,
                "--strict"
            )
            assertEquals(missingPackagePathValidation.output, 1, missingPackagePathValidation.exitCode)
            assertTrue(missingPackagePathValidation.output.contains("installed"))

            val missingSelectionKindDetails = File(root, "final-install-missing-selection-kind.json")
            val tamperedSelectionKind = JSONObject(saved.toString())
            tamperedSelectionKind.getJSONArray("devices")
                .getJSONObject(0)
                .getJSONObject("adb_probe")
                .remove("watchface_selection_kind")
            missingSelectionKindDetails.writeText(tamperedSelectionKind.toString(2))
            val missingSelectionKindValidation = runEvidence(
                "--validate",
                missingSelectionKindDetails.absolutePath,
                "--strict"
            )
            assertEquals(missingSelectionKindValidation.output, 1, missingSelectionKindValidation.exitCode)
            assertTrue(missingSelectionKindValidation.output.contains("watchface_selected"))

            manifestFile.writeText(
                JSONObject()
                    .put("schema_version", 1)
                    .put("role", "agent_export_pipeline_manifest")
                    .put("overall_ready", true)
                    .put("mutated_after_install_evidence", true)
                    .toString()
            )
            val mutated = runEvidence("--validate", output.absolutePath, "--strict")
            assertEquals(mutated.output, 1, mutated.exitCode)
            assertTrue(mutated.output.contains("sha256_mismatch"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun finalInstallEvidenceRejectsStaleInstalledPackageVersions() {
        val root = Files.createTempDirectory("agent-final-install-stale-version").toFile()
        val pipelineDir = writePipeline(root)
        val fakeAdb = writeFakeAdb(
            root,
            JSONObject()
                .put("hrv_available", true)
                .put("hrv_rmssd_ms", 42.5)
                .put("samsung_heart_rate_tracker_started", true)
                .put("samsung_heart_rate_continuous_ibi_samples_seen", 12),
            packageVersionCode = 22,
            packageVersionName = "1.2.18"
        )
        try {
            val run = runEvidence(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--device", "pixel=pixel_watch",
                "--device", "watch5=samsung_watch5_pro",
                "--serial", "pixel=pixel-serial",
                "--serial", "watch5=watch5-serial",
                "--adb", fakeAdb.absolutePath,
                "--probe-adb",
                "--tap-watchface",
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val result = JSONObject(run.output)
            val failed = result.getJSONObject("validation").getJSONObject("failed_device_checks")
            assertTrue(failed.getJSONArray("pixel").join("\n").contains("package_versions_current"))
            val probe = result.getJSONObject("evidence")
                .getJSONArray("devices")
                .getJSONObject(0)
                .getJSONObject("adb_probe")
            assertFalse(probe.getBoolean("package_versions_current"))
            assertTrue(
                probe.getJSONArray("package_version_blockers")
                    .join("\n")
                    .contains("app_version_code_stale:22!=28")
            )
            assertTrue(
                probe.getJSONArray("package_version_blockers")
                    .join("\n")
                    .contains("watchface_version_name_stale:1.2.18!=1.4.0")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun finalInstallEvidenceRejectsExternalConfirmationsAsFinalProof() {
        val root = Files.createTempDirectory("agent-final-install-missing-source").toFile()
        val pipelineDir = writePipeline(root)
        try {
            val run = runEvidence(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--device", "pixel=pixel_watch",
                "--device", "watch5=samsung_watch5_pro",
                "--confirm-installed", "pixel",
                "--confirm-installed", "watch5",
                "--confirm-mic-unsilenced", "pixel",
                "--confirm-mic-unsilenced", "watch5",
                "--confirm-watchface-opens", "pixel",
                "--confirm-watchface-opens", "watch5",
                "--confirm-drive-upload", "pixel",
                "--confirm-drive-upload", "watch5",
                "--confirm-hrv", "watch5",
                "--confirm-source", "pixel=manual final install evidence",
                "--confirm-source", "watch5=manual final install evidence",
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val result = JSONObject(run.output)
            assertFalse(result.getJSONObject("validation").getBoolean("valid"))
            assertTrue(run.output.contains("installed_source_not_machine:external_confirmation"))
            assertTrue(run.output.contains("watchface_opens_clawhark_source_not_machine:external_confirmation"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun finalInstallAdbProbeSurfacesUnreachableSerialBeforeRuntimeFacts() {
        val root = Files.createTempDirectory("agent-final-install-adb-unreachable").toFile()
        val pipelineDir = writePipeline(root)
        val fakeAdb = writeUnreachableFakeAdb(root)
        try {
            val run = runEvidence(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--device", "watch5=samsung_watch5_pro",
                "--serial", "watch5=watch5-serial",
                "--adb", fakeAdb.absolutePath,
                "--probe-adb",
                "--tap-watchface",
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val result = JSONObject(run.output)
            assertFalse(result.getJSONObject("validation").getBoolean("valid"))
            val failed = result.getJSONObject("validation").getJSONObject("failed_device_checks")
            assertTrue(failed.getJSONArray("watch5").join("\n").contains("adb_unreachable"))
            val probe = result.getJSONObject("evidence")
                .getJSONArray("devices")
                .getJSONObject(0)
                .getJSONObject("adb_probe")
            assertFalse(probe.getBoolean("adb_reachable"))
            assertEquals("adb_unreachable", probe.getString("probe_error"))
            assertEquals("offline", probe.getString("adb_state"))
            assertTrue(probe.getString("adb_get_state_error").contains("not connected"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun finalInstallAdbProbeTreatsFailedWirelessConnectOutputAsUnreachable() {
        val root = Files.createTempDirectory("agent-final-install-adb-connect-failed").toFile()
        val pipelineDir = writePipeline(root)
        val fakeAdb = writeFailedConnectFakeAdb(root)
        try {
            val run = runEvidence(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--device", "watch5=samsung_watch5_pro",
                "--serial", "watch5=192.0.2.20:44763",
                "--adb", fakeAdb.absolutePath,
                "--probe-adb",
                "--tap-watchface",
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val result = JSONObject(run.output)
            assertFalse(result.getJSONObject("validation").getBoolean("valid"))
            val failed = result.getJSONObject("validation").getJSONObject("failed_device_checks")
            assertTrue(failed.getJSONArray("watch5").join("\n").contains("adb_unreachable"))
            assertTrue(failed.getJSONArray("watch5").join("\n").contains("adb_connect_failed"))
            val probe = result.getJSONObject("evidence")
                .getJSONArray("devices")
                .getJSONObject(0)
                .getJSONObject("adb_probe")
            assertFalse(probe.getBoolean("adb_reachable"))
            assertEquals("adb_connect_failed", probe.getString("probe_error"))
            assertEquals(0, probe.getInt("adb_connect_exit_code"))
            assertEquals("192.0.2.20", probe.getString("adb_connect_host"))
            assertEquals(44763, probe.getInt("adb_connect_port"))
            assertEquals("connection_refused", probe.getString("adb_connect_failure_kind"))
            assertEquals(
                "re_enable_wireless_debugging_or_use_current_connect_port",
                probe.getString("adb_connect_recovery_action")
            )
            assertFalse(probe.getBoolean("adb_connect_port_open"))
            assertTrue(probe.getString("adb_connect_stdout").contains("failed to connect"))
            assertFalse(probe.has("adb_get_state_exit_code"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun finalInstallEvidenceRejectsMachineSourceWithoutBackingProbeFacts() {
        val root = Files.createTempDirectory("agent-final-install-unbacked-probe").toFile()
        val pipelineDir = writePipeline(root)
        val evidence = File(root, "final-install-evidence.json")
        val manifest = File(pipelineDir, "manifest.json")
        val manifestSha = sha256(manifest)
        try {
            evidence.writeText(
                JSONObject()
                    .put("schema_version", 1)
                    .put("role", "clawhark_final_install_evidence")
                    .put("app_package", "ai.etti.clawhark")
                    .put("watchface_package", "ai.etti.clawhark.face")
                    .put("pipeline_manifest", manifest.absolutePath)
                    .put("pipeline_manifest_sha256", manifestSha)
                    .put("pipeline_overall_ready", true)
                    .put(
                        "devices",
                        JSONArray()
                            .put(
                                JSONObject()
                                    .put("label", "pixel")
                                    .put("family", "pixel_watch")
                                    .put("installed", true)
                                    .put("watchface_package_installed", true)
                                    .put("watchface_selected", true)
                                    .put("tested", true)
                                    .put("mic_unsilenced", true)
                                    .put("drive_upload_verified", true)
                                    .put("watchface_opens_clawhark", true)
                                    .put("agent_executor_contract_verified", true)
                                    .put("agent_drive_payload_verified", true)
                                    .put("agent_watchface_plan_verified", true)
                                    .put("agent_drive_background_verified", true)
                                    .put("post_install_pipeline_manifest", manifest.absolutePath)
                                    .put("post_install_pipeline_manifest_sha256", manifestSha)
                                    .put("post_install_pipeline_overall_ready", true)
                                    .put("installed_source", "adb_probe")
                                    .put("watchface_package_installed_source", "adb_probe")
                                    .put("watchface_selected_source", "adb_probe")
                                    .put("tested_source", "post_install_pipeline_matrix")
                                    .put("mic_unsilenced_source", "adb_probe")
                                    .put("drive_upload_verified_source", "post_install_pipeline_matrix")
                                    .put("watchface_opens_clawhark_source", "adb_probe")
                                    .put("agent_executor_contract_verified_source", "adb_probe")
                                    .put("agent_drive_payload_verified_source", "adb_probe")
                                    .put("agent_watchface_plan_verified_source", "adb_probe")
                                    .put("agent_drive_background_verified_source", "adb_probe")
                            )
                    )
                    .toString()
            )

            val run = runEvidence("--validate", evidence.absolutePath, "--strict")

            assertEquals(run.output, 1, run.exitCode)
            assertTrue(run.output.contains("installed_adb_probe_missing"))
            assertTrue(run.output.contains("watchface_selected_adb_probe_missing"))
            assertTrue(run.output.contains("mic_unsilenced_adb_probe_missing"))
            assertTrue(run.output.contains("agent_executor_contract_verified_adb_probe_missing"))
            assertTrue(run.output.contains("agent_drive_payload_verified_adb_probe_missing"))
            assertTrue(run.output.contains("agent_watchface_plan_verified_adb_probe_missing"))
            assertTrue(run.output.contains("agent_drive_background_verified_adb_probe_missing"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun finalInstallAdbProbeSurfacesLastAgentFacePayloadRejection() {
        val root = Files.createTempDirectory("agent-final-install-rejected-agent-face").toFile()
        val pipelineDir = writePipeline(root)
        val fakeAdb = writeFakeAdb(
            root,
            JSONObject()
                .put("hrv_available", true)
                .put("hrv_rmssd_ms", 42.5)
                .put("samsung_heart_rate_tracker_started", true)
                .put("samsung_heart_rate_continuous_ibi_samples_seen", 12),
            statusOverrides = JSONObject()
                .put("agent_face_last_payload_rejected", true)
                .put("agent_face_last_rejection_at_ms", 123_456L)
                .put(
                    "agent_face_last_rejection_reason",
                    "agent_face.json is not publishable to the watch: control plane fields"
                )
                .put("agent_face_last_rejection_payload_sha256", "b".repeat(64))
                .put("agent_face_last_rejection_payload_bytes", 222)
                .put("agent_face_last_rejection_action_required", "publish_valid_agent_drive_payload")
        )
        try {
            val run = runEvidence(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--device", "pixel=pixel_watch",
                "--serial", "pixel=pixel-serial",
                "--adb", fakeAdb.absolutePath,
                "--probe-adb",
                "--tap-watchface",
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val result = JSONObject(run.output)
            assertFalse(result.getJSONObject("validation").getBoolean("valid"))
            val probe = result.getJSONObject("evidence")
                .getJSONArray("devices")
                .getJSONObject(0)
                .getJSONObject("adb_probe")
            val diagnostics = probe.getJSONObject("agent_drive_payload_diagnostics")
            assertTrue(
                diagnostics.getJSONArray("failures")
                    .join("\n")
                    .contains("agent_face_last_payload_rejected")
            )
            assertTrue(
                diagnostics.getString("agent_face_last_rejection_reason")
                    .contains("control plane fields")
            )
            assertEquals(
                "publish_valid_agent_drive_payload",
                diagnostics.getString("agent_face_last_rejection_action_required")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun finalInstallAdbProbeRequiresSelectedClawHarkWffFace() {
        val root = Files.createTempDirectory("agent-final-install-selected-wff").toFile()
        val pipelineDir = writePipeline(root)
        val fakeAdb = writeFakeAdb(
            root,
            JSONObject()
                .put("hrv_available", true)
                .put("hrv_rmssd_ms", 42.5)
                .put("samsung_heart_rate_tracker_started", true)
                .put("samsung_heart_rate_continuous_ibi_samples_seen", 12),
            watchfaceSelectedPackage = "com.example.other.face"
        )
        try {
            val run = runEvidence(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--device", "pixel=pixel_watch",
                "--device", "watch5=samsung_watch5_pro",
                "--serial", "pixel=pixel-serial",
                "--serial", "watch5=watch5-serial",
                "--adb", fakeAdb.absolutePath,
                "--probe-adb",
                "--tap-watchface",
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val result = JSONObject(run.output)
            assertFalse(result.getJSONObject("validation").getBoolean("valid"))
            val failed = result.getJSONObject("validation").getJSONObject("failed_device_checks")
            assertTrue(failed.getJSONArray("pixel").join("\n").contains("watchface_selected"))
            val probe = result.getJSONObject("evidence")
                .getJSONArray("devices")
                .getJSONObject(0)
                .getJSONObject("adb_probe")
            assertTrue(probe.getBoolean("watchface_selection_readable"))
            assertFalse(probe.getBoolean("watchface_selected"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun finalInstallAdbProbeRequiresLiveAgentExecutorContract() {
        val root = Files.createTempDirectory("agent-final-install-executor-contract").toFile()
        val pipelineDir = writePipeline(root)
        val fakeAdb = writeFakeAdb(
            root,
            JSONObject()
                .put("hrv_available", true)
                .put("hrv_rmssd_ms", 42.5)
                .put("samsung_heart_rate_tracker_started", true)
                .put("samsung_heart_rate_continuous_ibi_samples_seen", 12),
            includeAgentExecutorContract = false
        )
        try {
            val run = runEvidence(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--device", "pixel=pixel_watch",
                "--device", "watch5=samsung_watch5_pro",
                "--serial", "pixel=pixel-serial",
                "--serial", "watch5=watch5-serial",
                "--adb", fakeAdb.absolutePath,
                "--probe-adb",
                "--tap-watchface",
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val result = JSONObject(run.output)
            assertFalse(result.getJSONObject("validation").getBoolean("valid"))
            val failed = result.getJSONObject("validation").getJSONObject("failed_device_checks")
            assertTrue(failed.getJSONArray("pixel").join("\n").contains("agent_executor_contract_verified"))
            assertTrue(run.output.contains("agent_executor_contract_verified"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun finalInstallAdbProbeRequiresLiveWatchfaceDecisionTrace() {
        val root = Files.createTempDirectory("agent-final-install-decision-trace").toFile()
        val pipelineDir = writePipeline(root)
        val fakeAdb = writeFakeAdb(
            root,
            JSONObject()
                .put("hrv_available", true)
                .put("hrv_rmssd_ms", 42.5)
                .put("samsung_heart_rate_tracker_started", true)
                .put("samsung_heart_rate_continuous_ibi_samples_seen", 12),
            includeWatchfaceDecisionTrace = false
        )
        try {
            val run = runEvidence(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--device", "pixel=pixel_watch",
                "--device", "watch5=samsung_watch5_pro",
                "--serial", "pixel=pixel-serial",
                "--serial", "watch5=watch5-serial",
                "--adb", fakeAdb.absolutePath,
                "--probe-adb",
                "--tap-watchface",
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val result = JSONObject(run.output)
            assertFalse(result.getJSONObject("validation").getBoolean("valid"))
            val failed = result.getJSONObject("validation").getJSONObject("failed_device_checks")
            assertTrue(failed.getJSONArray("pixel").join("\n").contains("watchface_decision_trace_verified"))
            assertTrue(failed.getJSONArray("pixel").join("\n").contains("agent_executor_contract_verified"))
            val probe = result.getJSONObject("evidence")
                .getJSONArray("devices")
                .getJSONObject(0)
                .getJSONObject("adb_probe")
            assertFalse(probe.getBoolean("watchface_decision_trace_verified"))
            assertFalse(probe.getBoolean("agent_executor_contract_verified"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun finalInstallAdbProbeRequiresDriveBackedWatchfaceDecisionTrace() {
        val root = Files.createTempDirectory("agent-final-install-trace-drive-backed").toFile()
        val pipelineDir = writePipeline(root)
        val fakeAdb = writeFakeAdb(
            root,
            JSONObject()
                .put("hrv_available", true)
                .put("hrv_rmssd_ms", 42.5)
                .put("samsung_heart_rate_tracker_started", true)
                .put("samsung_heart_rate_continuous_ibi_samples_seen", 12),
            tracePayloadDriveBacked = false
        )
        try {
            val run = runEvidence(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--device", "pixel=pixel_watch",
                "--device", "watch5=samsung_watch5_pro",
                "--serial", "pixel=pixel-serial",
                "--serial", "watch5=watch5-serial",
                "--adb", fakeAdb.absolutePath,
                "--probe-adb",
                "--tap-watchface",
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val result = JSONObject(run.output)
            val probe = result.getJSONObject("evidence")
                .getJSONArray("devices")
                .getJSONObject(0)
                .getJSONObject("adb_probe")
            assertFalse(probe.getBoolean("watchface_decision_trace_payload_drive_backed"))
            assertFalse(probe.getBoolean("watchface_decision_trace_verified"))
            assertFalse(probe.getBoolean("agent_executor_contract_verified"))
            assertTrue(
                probe.getJSONObject("watchface_decision_trace_diagnostics")
                    .getJSONArray("failures")
                    .join("\n")
                    .contains("payload_drive_backed")
            )
            assertTrue(
                probe.getJSONArray("watchface_decision_trace_blockers")
                    .join("\n")
                    .contains("payload_drive_backed")
            )
            assertTrue(
                result.getJSONObject("validation")
                    .getJSONObject("failed_device_checks")
                    .getJSONArray("pixel")
                    .join("\n")
                    .contains("watchface_decision_trace_verified")
            )
        } finally {
            root.deleteRecursively()
        }
    }


    @Test
    fun finalInstallAdbProbeRequiresLiveAgentDrivePayloadIntegrity() {
        val root = Files.createTempDirectory("agent-final-install-drive-payload").toFile()
        val pipelineDir = writePipeline(root)
        val fakeAdb = writeFakeAdb(
            root,
            JSONObject()
                .put("hrv_available", true)
                .put("hrv_rmssd_ms", 42.5)
                .put("samsung_heart_rate_tracker_started", true)
                .put("samsung_heart_rate_continuous_ibi_samples_seen", 12),
            includeAgentDrivePayload = false
        )
        try {
            val run = runEvidence(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--device", "pixel=pixel_watch",
                "--device", "watch5=samsung_watch5_pro",
                "--serial", "pixel=pixel-serial",
                "--serial", "watch5=watch5-serial",
                "--adb", fakeAdb.absolutePath,
                "--probe-adb",
                "--tap-watchface",
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val result = JSONObject(run.output)
            assertFalse(result.getJSONObject("validation").getBoolean("valid"))
            val failed = result.getJSONObject("validation").getJSONObject("failed_device_checks")
            assertTrue(failed.getJSONArray("pixel").join("\n").contains("agent_drive_payload_verified"))
            assertTrue(run.output.contains("agent_drive_payload_verified"))
            val probe = result.getJSONObject("evidence")
                .getJSONArray("devices")
                .getJSONObject(0)
                .getJSONObject("adb_probe")
            assertTrue(
                probe.getJSONArray("agent_drive_payload_blockers")
                    .join("\n")
                    .contains("drive_backed")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun finalInstallAdbProbeRequiresLiveAgentStandingDirectivesInPayloadFile() {
        val root = Files.createTempDirectory("agent-final-install-drive-directives").toFile()
        val pipelineDir = writePipeline(root)
        val fakeAdb = writeFakeAdb(
            root,
            JSONObject()
                .put("hrv_available", true)
                .put("hrv_rmssd_ms", 42.5)
                .put("samsung_heart_rate_tracker_started", true)
                .put("samsung_heart_rate_continuous_ibi_samples_seen", 12),
            includeAgentFaceStandingDirectives = false
        )
        try {
            val run = runEvidence(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--device", "pixel=pixel_watch",
                "--device", "watch5=samsung_watch5_pro",
                "--serial", "pixel=pixel-serial",
                "--serial", "watch5=watch5-serial",
                "--adb", fakeAdb.absolutePath,
                "--probe-adb",
                "--tap-watchface",
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val result = JSONObject(run.output)
            assertFalse(result.getJSONObject("validation").getBoolean("valid"))
            val probe = result.getJSONObject("evidence")
                .getJSONArray("devices")
                .getJSONObject(0)
                .getJSONObject("adb_probe")
            assertTrue(
                probe.getJSONArray("agent_drive_payload_blockers")
                    .join("\n")
                    .contains("agent_face_file_standing_directive_required_names")
            )
            assertTrue(
                probe.getJSONObject("agent_drive_payload_diagnostics")
                    .getJSONArray("agent_face_file_standing_directive_missing_names")
                    .join("\n")
                    .contains("always_on_microphone")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun finalInstallAdbProbeRequiresLiveAgentWatchfacePlan() {
        val root = Files.createTempDirectory("agent-final-install-watchface-plan").toFile()
        val pipelineDir = writePipeline(root)
        val fakeAdb = writeFakeAdb(
            root,
            JSONObject()
                .put("hrv_available", true)
                .put("hrv_rmssd_ms", 42.5)
                .put("samsung_heart_rate_tracker_started", true)
                .put("samsung_heart_rate_continuous_ibi_samples_seen", 12),
            includeAgentWatchfacePlan = false
        )
        try {
            val run = runEvidence(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--device", "pixel=pixel_watch",
                "--device", "watch5=samsung_watch5_pro",
                "--serial", "pixel=pixel-serial",
                "--serial", "watch5=watch5-serial",
                "--adb", fakeAdb.absolutePath,
                "--probe-adb",
                "--tap-watchface",
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val result = JSONObject(run.output)
            assertFalse(result.getJSONObject("validation").getBoolean("valid"))
            val failed = result.getJSONObject("validation").getJSONObject("failed_device_checks")
            assertTrue(failed.getJSONArray("pixel").join("\n").contains("agent_watchface_plan_verified"))
            assertTrue(run.output.contains("agent_watchface_plan_verified"))
            val probe = result.getJSONObject("evidence")
                .getJSONArray("devices")
                .getJSONObject(0)
                .getJSONObject("adb_probe")
            assertTrue(
                probe.getJSONArray("agent_watchface_plan_blockers")
                    .join("\n")
                    .contains("explicit_watchface_lines_minimum")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun finalInstallAdbProbeRequiresLiveAgentDriveBackgroundProof() {
        val root = Files.createTempDirectory("agent-final-install-drive-background").toFile()
        val pipelineDir = writePipeline(root)
        val fakeAdb = writeFakeAdb(
            root,
            JSONObject()
                .put("hrv_available", true)
                .put("hrv_rmssd_ms", 42.5)
                .put("samsung_heart_rate_tracker_started", true)
                .put("samsung_heart_rate_continuous_ibi_samples_seen", 12),
            includeAgentDriveBackground = false
        )
        try {
            val run = runEvidence(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--device", "pixel=pixel_watch",
                "--device", "watch5=samsung_watch5_pro",
                "--serial", "pixel=pixel-serial",
                "--serial", "watch5=watch5-serial",
                "--adb", fakeAdb.absolutePath,
                "--probe-adb",
                "--tap-watchface",
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val result = JSONObject(run.output)
            assertFalse(result.getJSONObject("validation").getBoolean("valid"))
            val failed = result.getJSONObject("validation").getJSONObject("failed_device_checks")
            assertTrue(failed.getJSONArray("pixel").join("\n").contains("agent_drive_background_verified"))
            assertTrue(run.output.contains("agent_drive_background_verified"))
            val probe = result.getJSONObject("evidence")
                .getJSONArray("devices")
                .getJSONObject(0)
                .getJSONObject("adb_probe")
            assertTrue(
                probe.getJSONArray("agent_drive_background_blockers")
                    .join("\n")
                    .contains("requested_background_name")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun finalInstallAdbProbeRequiresCoherentAgentExecutionDecision() {
        val root = Files.createTempDirectory("agent-final-install-executor-decision").toFile()
        val pipelineDir = writePipeline(root)
        val fakeAdb = writeFakeAdb(
            root,
            JSONObject()
                .put("hrv_available", true)
                .put("hrv_rmssd_ms", 42.5)
                .put("samsung_heart_rate_tracker_started", true)
                .put("samsung_heart_rate_continuous_ibi_samples_seen", 12),
            agentExecutionOutcome = "SafetyPreempt",
            agentExecutionOwner = "Agent"
        )
        try {
            val run = runEvidence(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--device", "pixel=pixel_watch",
                "--device", "watch5=samsung_watch5_pro",
                "--serial", "pixel=pixel-serial",
                "--serial", "watch5=watch5-serial",
                "--adb", fakeAdb.absolutePath,
                "--probe-adb",
                "--tap-watchface",
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val result = JSONObject(run.output)
            assertFalse(result.getJSONObject("validation").getBoolean("valid"))
            val failed = result.getJSONObject("validation").getJSONObject("failed_device_checks")
            assertTrue(failed.getJSONArray("pixel").join("\n").contains("agent_executor_contract_verified"))
            val probe = result.getJSONObject("evidence")
                .getJSONArray("devices")
                .getJSONObject(0)
                .getJSONObject("adb_probe")
            assertEquals("DirectAgentExecutor", probe.getString("watch_executor_role"))
            assertEquals("SafetyPreempt", probe.getString("agent_execution_outcome"))
            assertFalse(probe.getBoolean("agent_executor_contract_verified"))
            assertTrue(
                probe.getJSONArray("agent_executor_contract_blockers")
                    .join("\n")
                    .contains("execution_decision")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun finalInstallAdbProbeRequiresExactUnsilencedClawHarkMicSession() {
        val root = Files.createTempDirectory("agent-final-install-mic-audio").toFile()
        val pipelineDir = writePipeline(root)
        val fakeAdb = writeFakeAdb(
            root,
            JSONObject()
                .put("hrv_available", true)
                .put("hrv_rmssd_ms", 42.5)
                .put("samsung_heart_rate_tracker_started", true)
                .put("samsung_heart_rate_continuous_ibi_samples_seen", 12),
            micAudioPackage = "ai.etti.clawhark.face"
        )
        try {
            val run = runEvidence(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--device", "pixel=pixel_watch",
                "--device", "watch5=samsung_watch5_pro",
                "--serial", "pixel=pixel-serial",
                "--serial", "watch5=watch5-serial",
                "--adb", fakeAdb.absolutePath,
                "--probe-adb",
                "--tap-watchface",
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val result = JSONObject(run.output)
            assertFalse(result.getJSONObject("validation").getBoolean("valid"))
            val failed = result.getJSONObject("validation").getJSONObject("failed_device_checks")
            assertTrue(failed.getJSONArray("pixel").join("\n").contains("mic_unsilenced"))
            val probe = result.getJSONObject("evidence")
                .getJSONArray("devices")
                .getJSONObject(0)
                .getJSONObject("adb_probe")
            assertFalse(probe.getBoolean("mic_audio_dumpsys_exact_package"))
            assertFalse(probe.getBoolean("mic_unsilenced"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun finalInstallAdbProbeRequiresLockedRotation() {
        val root = Files.createTempDirectory("agent-final-install-rotation-lock").toFile()
        val pipelineDir = writePipeline(root)
        val fakeAdb = writeFakeAdb(
            root,
            JSONObject()
                .put("hrv_available", true)
                .put("hrv_rmssd_ms", 42.5)
                .put("samsung_heart_rate_tracker_started", true)
                .put("samsung_heart_rate_continuous_ibi_samples_seen", 12),
            rotationLocked = false
        )
        try {
            val run = runEvidence(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--device", "watch5=samsung_watch5_pro",
                "--serial", "watch5=watch5-serial",
                "--adb", fakeAdb.absolutePath,
                "--probe-adb",
                "--tap-watchface",
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val result = JSONObject(run.output)
            val failed = result.getJSONObject("validation").getJSONObject("failed_device_checks")
            assertTrue(failed.getJSONArray("watch5").join("\n").contains("rotation_locked"))
            val probe = result.getJSONObject("evidence")
                .getJSONArray("devices")
                .getJSONObject(0)
                .getJSONObject("adb_probe")
            assertFalse(probe.getBoolean("rotation_locked"))
            assertFalse(probe.getBoolean("rotation_accelerometer_disabled"))
            assertFalse(probe.getBoolean("rotation_user_rotation_zero"))
            assertFalse(probe.getBoolean("rotation_user_rotation_locked"))
            assertEquals("1", probe.getString("rotation_accelerometer_rotation"))
            assertEquals("1", probe.getString("rotation_user_rotation"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun finalInstallAdbProbeReportsUnreadableMicAudioDumpsys() {
        val root = Files.createTempDirectory("agent-final-install-mic-audio-unreadable").toFile()
        val pipelineDir = writePipeline(root)
        val fakeAdb = writeFakeAdb(
            root,
            JSONObject()
                .put("hrv_available", true)
                .put("hrv_rmssd_ms", 42.5)
                .put("samsung_heart_rate_tracker_started", true)
                .put("samsung_heart_rate_continuous_ibi_samples_seen", 12),
            micAudioExitCode = 1,
            micAudioError = "error: device not found"
        )
        try {
            val run = runEvidence(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--device", "watch5=samsung_watch5_pro",
                "--serial", "watch5=watch5-serial",
                "--adb", fakeAdb.absolutePath,
                "--probe-adb",
                "--tap-watchface",
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val result = JSONObject(run.output)
            val failed = result.getJSONObject("validation").getJSONObject("failed_device_checks")
            assertTrue(failed.getJSONArray("watch5").join("\n").contains("mic_unsilenced"))
            val probe = result.getJSONObject("evidence")
                .getJSONArray("devices")
                .getJSONObject(0)
                .getJSONObject("adb_probe")
            assertTrue(probe.getBoolean("mic_status_unsilenced"))
            assertEquals(1, probe.getInt("mic_audio_dumpsys_exit_code"))
            assertTrue(probe.getString("mic_audio_dumpsys_error").contains("device not found"))
            assertFalse(probe.getBoolean("mic_audio_dumpsys_readable"))
            assertFalse(probe.getBoolean("mic_audio_dumpsys_verified"))
            assertFalse(probe.getBoolean("mic_unsilenced"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun finalInstallEvidenceRejectsMissingPipelineManifestReference() {
        val root = Files.createTempDirectory("agent-final-install-missing-manifest").toFile()
        val evidence = File(root, "final-install-evidence.json")
        try {
            evidence.writeText(
                JSONObject()
                    .put("schema_version", 1)
                    .put("role", "clawhark_final_install_evidence")
                    .put("pipeline_manifest", File(root, "missing-manifest.json").absolutePath)
                    .put("pipeline_overall_ready", true)
                    .put(
                        "devices",
                        JSONArray()
                            .put(
                                JSONObject()
                                    .put("label", "pixel")
                                    .put("family", "pixel_watch")
                                    .put("installed", true)
                                    .put("watchface_package_installed", true)
                                    .put("tested", true)
                                    .put("mic_unsilenced", true)
                                    .put("drive_upload_verified", true)
                                    .put("watchface_opens_clawhark", true)
                                    .put("post_install_pipeline_manifest", File(root, "missing-manifest.json").absolutePath)
                                    .put("post_install_pipeline_overall_ready", true)
                            )
                    )
                    .toString()
            )

            val run = runEvidence("--validate", evidence.absolutePath, "--strict")
            assertEquals(run.output, 1, run.exitCode)
            assertTrue(run.output.contains("file_missing"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun finalInstallAdbProbeDoesNotTreatSamsungIbiSupportAsHrvProof() {
        val root = Files.createTempDirectory("agent-final-install-hrv-probe").toFile()
        val pipelineDir = writePipeline(root, watch5HrvStatus = "unverified")
        val fakeAdb = writeFakeAdb(
            root,
            JSONObject()
                .put("hrv_available", true)
                .put("samsung_heart_rate_ibi_supported", true)
                .put("samsung_heart_rate_tracker_started", true)
                .put("samsung_health_sensor_started_tracker_types", JSONArray().put("HEART_RATE_CONTINUOUS"))
                .put("samsung_heart_rate_continuous_ibi_samples_seen", 12)
        )
        try {
            val run = runEvidence(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--device", "watch5=samsung_watch5_pro",
                "--serial", "watch5=watch5-serial",
                "--adb", fakeAdb.absolutePath,
                "--probe-adb",
                "--tap-watchface",
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val result = JSONObject(run.output)
            val failed = result.getJSONObject("validation").getJSONObject("failed_device_checks")
            assertTrue(failed.getJSONArray("watch5").join("\n").contains("hrv_verified"))
            val probe = result.getJSONObject("evidence")
                .getJSONArray("devices")
                .getJSONObject(0)
                .getJSONObject("adb_probe")
            assertFalse(probe.getBoolean("hrv_verified"))
            assertFalse(probe.getBoolean("hrv_accepted_rmssd_present"))
            assertTrue(probe.getBoolean("hrv_tracker_started"))
            assertTrue(probe.getBoolean("hrv_ibi_seen"))
            assertEquals(12, probe.getInt("hrv_samsung_ibi_samples_seen"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun finalInstallEvidenceDoesNotTreatFailedMatrixHrvAsFinalProof() {
        val root = Files.createTempDirectory("agent-final-install-stale-hrv-matrix").toFile()
        val pipelineDir = writePipeline(root, pipelineReady = false, matrixReady = false, watch5Ready = false)
        try {
            val run = runEvidence(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--device", "watch5=samsung_watch5_pro",
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val result = JSONObject(run.output)
            val device = result.getJSONObject("evidence")
                .getJSONArray("devices")
                .getJSONObject(0)
            assertFalse(device.getBoolean("hrv_verified"))
            assertTrue(device.getBoolean("hrv_matrix_component_verified"))
            assertFalse(device.getBoolean("hrv_matrix_watch_ready"))
            assertFalse(device.getBoolean("hrv_matrix_overall_ready"))
            assertFalse(device.getBoolean("hrv_pipeline_overall_ready"))
            assertFalse(device.has("hrv_verified_source"))
            val failures = result.getJSONObject("validation")
                .getJSONObject("failed_device_checks")
                .getJSONArray("watch5")
                .join("\n")
            assertTrue(failures.contains("hrv_verified"))
            assertTrue(failures.contains("pipeline_overall_ready"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun finalInstallEvidenceTreatsCompleteAdbRuntimeProbeAsTested() {
        val root = Files.createTempDirectory("agent-final-install-adb-tested").toFile()
        val pipelineDir = writePipeline(root, pipelineReady = false, matrixReady = false, watch5Ready = false)
        val fakeAdb = writeFakeAdb(
            root,
            JSONObject()
                .put("hrv_available", true)
                .put("hrv_rmssd_ms", 42.5)
                .put("samsung_heart_rate_continuous_at_ms", 199_600L)
                .put("samsung_heart_rate_continuous_samples_seen", 42)
                .put("samsung_heart_rate_continuous_ibi_samples_seen", 12)
                .put("samsung_heart_rate_continuous_ibi_count", 2)
        )
        try {
            val run = runEvidence(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--device", "watch5=samsung_watch5_pro",
                "--serial", "watch5=watch5-serial",
                "--adb", fakeAdb.absolutePath,
                "--probe-adb",
                "--tap-watchface"
            )

            assertEquals(run.output, 0, run.exitCode)
            val result = JSONObject(run.output)
            val validation = result.getJSONObject("validation")
            assertFalse(validation.getBoolean("valid"))
            assertTrue(validation.getBoolean("component_valid"))
            assertFalse(validation.getJSONObject("component_failed_device_checks").has("watch5"))
            val device = result.getJSONObject("evidence")
                .getJSONArray("devices")
                .getJSONObject(0)
            assertTrue(device.getBoolean("tested"))
            assertEquals("adb_probe", device.getString("tested_source"))
            val failures = validation
                .getJSONObject("failed_device_checks")
                .getJSONArray("watch5")
                .join("\n")
            assertFalse(failures.contains("tested"))
            assertTrue(failures.contains("post_install_pipeline_overall_ready"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun finalInstallMarkdownExplainsMissingHrvComponent() {
        val root = Files.createTempDirectory("agent-final-install-hrv-markdown").toFile()
        val pipelineDir = writePipeline(root, watch5HrvStatus = "unverified")
        val fakeAdb = writeFakeAdb(
            root,
            JSONObject()
                .put("hrv_available", true)
                .put("samsung_heart_rate_tracker_started", true)
                .put("samsung_health_sensor_started_tracker_types", JSONArray().put("HEART_RATE_CONTINUOUS"))
                .put("samsung_heart_rate_continuous_ibi_samples_seen", 12)
        )
        try {
            val run = runEvidence(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--device", "watch5=samsung_watch5_pro",
                "--serial", "watch5=watch5-serial",
                "--adb", fakeAdb.absolutePath,
                "--probe-adb",
                "--tap-watchface",
                "--format", "markdown",
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            assertTrue(run.output.contains("Watch5 HRV verified: no (none)"))
            assertTrue(run.output.contains("Component valid: no"))
            assertTrue(run.output.contains("ADB HRV accepted RMSSD: no"))
            assertTrue(run.output.contains("ADB HRV tracker started: yes"))
            assertTrue(run.output.contains("ADB HRV IBI seen: yes"))
            assertTrue(run.output.contains("ADB HRV Samsung IBI samples seen: 12"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun finalInstallAdbProbeAcceptsSamsungRmssdWithLiveIbiStream() {
        val root = Files.createTempDirectory("agent-final-install-hrv-rmssd-probe").toFile()
        val pipelineDir = writePipeline(root, watch5HrvStatus = "unverified")
        val fakeAdb = writeFakeAdb(
            root,
            JSONObject()
                .put("hrv_available", true)
                .put("hrv_rmssd_ms", 42.5)
                .put("samsung_heart_rate_continuous_at_ms", 199_600L)
                .put("samsung_heart_rate_continuous_samples_seen", 42)
                .put("samsung_heart_rate_continuous_ibi_samples_seen", 12)
                .put("samsung_heart_rate_continuous_ibi_count", 2)
        )
        try {
            val run = runEvidence(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--device", "watch5=samsung_watch5_pro",
                "--serial", "watch5=watch5-serial",
                "--adb", fakeAdb.absolutePath,
                "--probe-adb",
                "--tap-watchface",
                "--strict"
            )

            assertEquals(run.output, 0, run.exitCode)
            val result = JSONObject(run.output)
            assertTrue(result.getJSONObject("validation").getBoolean("valid"))
            val probe = result.getJSONObject("evidence")
                .getJSONArray("devices")
                .getJSONObject(0)
                .getJSONObject("adb_probe")
            assertTrue(probe.getBoolean("hrv_verified"))
            assertTrue(probe.getBoolean("hrv_accepted_rmssd_present"))
            assertTrue(probe.getBoolean("hrv_tracker_started"))
            assertTrue(probe.getBoolean("hrv_continuous_stream_seen"))
            assertTrue(probe.getBoolean("hrv_ibi_seen"))
            assertEquals(42.5, probe.getDouble("hrv_rmssd_ms"), 0.001)
            assertEquals(42.5, probe.getDouble("hrv_accepted_rmssd_ms"), 0.001)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun finalInstallAdbProbeAcceptsCurrentDriveSuccessFields() {
        val root = Files.createTempDirectory("agent-final-install-drive-current-probe").toFile()
        val pipelineDir = writePipeline(root, driveStatus = "unverified")
        val fakeAdb = writeFakeAdb(
            root,
            JSONObject()
                .put("hrv_available", true)
                .put("hrv_rmssd_ms", 42.5)
                .put("samsung_heart_rate_tracker_started", true)
                .put("samsung_heart_rate_continuous_ibi_samples_seen", 12),
            statusOverrides = JSONObject()
                .put("last_drive_status", "Not checked yet")
                .put("drive_last_success", true)
                .put("drive_last_operation", "health_upload")
                .put("drive_last_stage", "upload")
                .put("drive_folder_known", true)
                .put("drive_account_email", "user@example.com")
                .put("health_upload_status", "OK 1 batch")
                .put("health_last_uploaded_path", "ClawHark/2026-05-29/health/health.jsonl")
        )
        try {
            val run = runEvidence(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--device", "watch5=samsung_watch5_pro",
                "--serial", "watch5=watch5-serial",
                "--adb", fakeAdb.absolutePath,
                "--probe-adb",
                "--tap-watchface",
                "--strict"
            )

            assertEquals(run.output, 0, run.exitCode)
            val probe = JSONObject(run.output)
                .getJSONObject("evidence")
                .getJSONArray("devices")
                .getJSONObject(0)
                .getJSONObject("adb_probe")
            assertTrue(probe.getBoolean("drive_upload_verified"))
            assertFalse(probe.getBoolean("drive_upload_legacy_status_ok"))
            assertTrue(probe.getBoolean("drive_last_success"))
            assertTrue(probe.getBoolean("drive_health_upload_ok"))
            assertTrue(probe.getBoolean("drive_account_present"))
            assertEquals("health_upload", probe.getString("drive_last_operation"))
            val device = JSONObject(run.output)
                .getJSONObject("evidence")
                .getJSONArray("devices")
                .getJSONObject(0)
            assertEquals("adb_probe", device.getString("drive_upload_verified_source"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun finalInstallAdbProbeRejectsDriveUploadWithoutAccountProof() {
        val root = Files.createTempDirectory("agent-final-install-drive-no-account").toFile()
        val pipelineDir = writePipeline(root, driveStatus = "unverified")
        val fakeAdb = writeFakeAdb(
            root,
            JSONObject()
                .put("hrv_available", true)
                .put("hrv_rmssd_ms", 42.5)
                .put("samsung_heart_rate_tracker_started", true)
                .put("samsung_heart_rate_continuous_ibi_samples_seen", 12),
            statusOverrides = JSONObject()
                .put("last_drive_status", "OK")
                .put("drive_folder_known", false)
                .put("drive_account_email", JSONObject.NULL)
                .put("health_upload_status", JSONObject.NULL)
                .put("health_last_uploaded_path", JSONObject.NULL)
        )
        try {
            val run = runEvidence(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--device", "watch5=samsung_watch5_pro",
                "--serial", "watch5=watch5-serial",
                "--adb", fakeAdb.absolutePath,
                "--probe-adb",
                "--tap-watchface",
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val result = JSONObject(run.output)
            assertFalse(result.getJSONObject("validation").getBoolean("valid"))
            val device = result.getJSONObject("evidence")
                .getJSONArray("devices")
                .getJSONObject(0)
            assertFalse(device.getBoolean("drive_upload_verified"))
            val probe = device.getJSONObject("adb_probe")
            assertTrue(probe.getBoolean("drive_upload_verified"))
            assertFalse(probe.getBoolean("drive_account_present"))
            assertEquals("OK", probe.getString("last_drive_status"))
            val failed = result.getJSONObject("validation").getJSONObject("failed_device_checks")
            assertTrue(failed.getJSONArray("watch5").join("\n").contains("drive_upload_verified"))
        } finally {
            root.deleteRecursively()
        }
    }

    private fun runEvidence(vararg args: String): RunResult {
        val script = File("../skills/clawhark-watch/scripts/agent_final_install_evidence.py").absoluteFile
        val outputFile = Files.createTempFile("agent-final-install-evidence", ".txt").toFile()
        try {
            val process = ProcessBuilder(listOf("python3", script.path) + args.toList())
                .directory(File(".."))
                .redirectErrorStream(true)
                .redirectOutput(outputFile)
                .start()
            if (!awaitProcessExit(process, 30)) {
                process.destroyForcibly()
                awaitProcessExit(process, 5)
                assertTrue(
                    "Agent final install evidence script did not finish\n" + outputFile.readText(),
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

    private fun sha256(file: File): String {
        return sha256(file.readBytes())
    }

    private fun sha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun standingDirectives(): JSONArray {
        val directives = JSONArray()
        listOf(
            "always_on_microphone" to "directive-always-on-microphone",
            "sensor_quality_and_stress" to "directive-sensor-quality-and-stress",
            "cycling_zone_2" to "directive-cycling-zone-2",
            "multi_watch_data_completeness" to "directive-multi-watch-data-completeness",
            "battery_16h" to "directive-battery-16h",
            "drive_control_plane_integrity" to "directive-drive-control-plane-integrity"
        ).forEachIndexed { index, (name, feedbackKey) ->
            directives.put(
                JSONObject()
                    .put("name", name)
                    .put("objective", "$name objective")
                    .put("priority", 80 - index)
                    .put("cadence_minutes", 60)
                    .put("feedback_key", feedbackKey)
                    .put("required_signals", JSONArray().put("${name}_signal"))
            )
        }
        return directives
    }

    private fun writePipeline(
        root: File,
        watch5HrvStatus: String = "pass",
        driveStatus: String = "pass",
        pipelineReady: Boolean = true,
        matrixReady: Boolean = true,
        watch5Ready: Boolean = true
    ): File {
        val pipelineDir = File(root, "pipeline")
        pipelineDir.mkdirs()
        File(pipelineDir, "manifest.json").writeText(
            JSONObject()
                .put("schema_version", 1)
                .put("role", "agent_export_pipeline_manifest")
                .put("overall_ready", pipelineReady)
                .put("watches", JSONArray())
                .toString()
        )
        File(pipelineDir, "multi_watch_readiness.json").writeText(
            JSONObject()
                .put("schema_version", 1)
                .put("role", "clawhark_multi_watch_readiness_matrix")
                .put("overall_ready", matrixReady)
                .put(
                    "watches",
                    JSONArray()
                        .put(watch("pixel", "pixel_watch", hrvStatus = "not_required"))
                        .put(
                            watch(
                                "watch5",
                                "samsung_watch5_pro",
                                hrvStatus = watch5HrvStatus,
                                driveStatus = driveStatus,
                                ready = watch5Ready
                            )
                        )
                )
                .toString()
        )
        return pipelineDir
    }

    private fun writeFakeAdb(
        root: File,
        healthJson: JSONObject,
        includeAgentExecutorContract: Boolean = true,
        includeAgentDrivePayload: Boolean = true,
        includeAgentFaceStandingDirectives: Boolean = true,
        includeAgentWatchfacePlan: Boolean = true,
        includeAgentDriveBackground: Boolean = true,
        micAudioPackage: String = "ai.etti.clawhark",
        micAudioSilenced: Boolean = false,
        micAudioExitCode: Int = 0,
        micAudioError: String = "",
        watchfaceSelectedPackage: String = "ai.etti.clawhark.face",
        agentExecutionOutcome: String = "ExecuteAgent",
        agentExecutionOwner: String = "Agent",
        includeWatchfaceDecisionTrace: Boolean = true,
        tracePayloadDriveBacked: Boolean = true,
        rotationLocked: Boolean = true,
        packageVersionCode: Int = 28,
        packageVersionName: String = "1.4.0",
        statusOverrides: JSONObject = JSONObject()
    ): File {
        val script = File(root, "fake-adb.py")
        val decisionLines = JSONArray()
            .put("Focus")
            .put("Next action")
            .put("Start now")
        val statusJson = JSONObject()
            .put("recording", true)
            .put("audio_record_active", true)
            .put("recorder_service_recording", true)
            .put("mic_hardware_active", true)
            .put("mic_session_present", true)
            .put("mic_session_active", true)
            .put("mic_session_observable", true)
            .put("audio_session_id", 123)
            .put("mic_silenced_by_system", false)
            .put("mic_session_silenced", false)
            .put("last_drive_status", "OK")
            .put("drive_folder_known", true)
            .put("drive_account_email", "user@example.com")
            .put("health_upload_status", "OK 1 batch")
            .put("health_last_uploaded_path", "ClawHark/2026-05-29/health/health.jsonl")
        val agentFaceJson = JSONObject()
            .put("payload_schema_version", 1)
            .put("decision_authority", "Agent")
            .put("watch_role", "executor_only")
            .put("control_plane", "Drive")
            .put("executor_boundary", "execute_agent_with_jit_overlay_and_safety_feedback")
            .put("decision_id", "agent-final-install-test")
            .apply {
                if (includeAgentFaceStandingDirectives) {
                    put("standing_directives", standingDirectives())
                }
            }
            .toString()
        val agentFaceBytes = agentFaceJson.toByteArray(Charsets.UTF_8)
        val agentFaceSha = sha256(agentFaceBytes)
        if (includeAgentExecutorContract) {
            statusJson
                .put("agent_executor_schema_version", 1)
                .put("agent_decision_authority", "Agent")
                .put("agent_is_decision_authority", true)
                .put("watch_executor_role", "DirectAgentExecutor")
                .put("watch_executor_boundary", "execute_agent_with_jit_overlay_and_safety_feedback")
                .put("agent_watch_relationship", "boss_employee")
                .put("agent_is_boss", true)
                .put("watch_is_employee", true)
                .put("agent_execution_owner", agentExecutionOwner)
                .put("agent_execution_outcome", agentExecutionOutcome)
                .put("agent_execution_reason", "agent_primary_decision")
                .put("agent_executed_mode", "focus")
                .put("agent_execution_evidence", decisionLines)
                .put(
                    "watch_executor_allowed_autonomy",
                    JSONArray()
                        .put("mic_recorder_safety")
                        .put("no_contact_or_stale_sensor_truth")
                        .put("cycling_zone_2")
                        .put("acute_physiology")
                        .put("battery_survival")
                        .put("delivery_integrity")
                )
                .put(
                    "watch_executor_never_allowed",
                    JSONArray()
                        .put("watch_invents_non_safety_plan")
                        .put("watch_optimizes_by_stopping_microphone")
                        .put("watch_shows_operational_chatter_as_primary_content")
                )
                .put("watch_executor_must_report_overlay", true)
            if (includeWatchfaceDecisionTrace) {
                statusJson
                    .put("watchface_decision_trace_schema_version", 1)
                    .put("watchface_decision_trace_surface", "status_bridge")
                    .put("watchface_decision_trace_presentation_mode", "focus")
                    .put("watchface_decision_trace_owner", agentExecutionOwner)
                    .put("watchface_decision_trace_outcome", agentExecutionOutcome)
                    .put("watchface_decision_trace_reason", "agent_primary_decision")
                    .put("watchface_decision_trace_why", "agent_primary_decision")
                    .put("watchface_decision_trace_decision_authority", "Agent")
                    .put("watchface_decision_trace_agent_is_authority", true)
                    .put("watchface_decision_trace_executor_role", "DirectAgentExecutor")
                    .put("watchface_decision_trace_executed_mode", "focus")
                    .put("watchface_decision_trace_evidence", decisionLines)
                    .put("watchface_decision_trace_evidence_count", 3)
                    .put("watchface_decision_trace_evidence_present", true)
                    .put("watchface_decision_trace_visible_lines", decisionLines)
                    .put("watchface_decision_trace_visible_line_count", 3)
                    .put("watchface_decision_trace_payload_drive_backed", tracePayloadDriveBacked)
                    .put("watchface_decision_trace_payload_expired", false)
                    .put("watchface_decision_trace_payload_decision_id", "agent-final-install-test")
                    .put("watchface_decision_trace_payload_updated_at_ms", 90_000L)
                    .put("watchface_decision_trace_payload_expires_at_ms", 3_690_000L)
                    .put("watchface_decision_trace_agent_present", true)
                    .put("watchface_decision_trace_local_dynamic_present", false)
                    .put("watchface_decision_trace_local_overlay_present", false)
                    .put("watchface_decision_trace_agent_can_learn", true)
                    .put("watchface_decision_trace_candidate_dynamic_present", true)
                    .put("watchface_decision_trace_candidate_dynamic_mode", "focus")
                    .put("watchface_decision_trace_candidate_dynamic_priority", 80)
                    .put("watchface_decision_trace_candidate_dynamic_priority_base", 80)
                    .put("watchface_decision_trace_candidate_dynamic_priority_source", "agent")
                    .put("watchface_decision_trace_candidate_dynamic_priority_reason", "agent_primary_decision")
                    .put("watchface_decision_trace_candidate_dynamic_feedback_key", "field-focus")
                    .put("watchface_decision_trace_selected_dynamic_present", true)
                    .put("watchface_decision_trace_selected_dynamic_mode", "focus")
                    .put("watchface_decision_trace_selected_dynamic_priority", 80)
                    .put("watchface_decision_trace_selected_dynamic_priority_base", 80)
                    .put("watchface_decision_trace_selected_dynamic_priority_source", "agent")
                    .put("watchface_decision_trace_selected_dynamic_priority_reason", "agent_primary_decision")
                    .put("watchface_decision_trace_selected_dynamic_feedback_key", "field-focus")
                    .put("watchface_decision_trace_competing_dynamic_present", false)
                    .put("watchface_decision_trace_agent_dynamic_present", true)
                    .put("watchface_decision_trace_agent_dynamic_mode", "focus")
                    .put("watchface_decision_trace_agent_dynamic_priority", 80)
                    .put("watchface_decision_trace_agent_dynamic_priority_base", 80)
                    .put("watchface_decision_trace_agent_dynamic_priority_source", "agent")
                    .put("watchface_decision_trace_agent_dynamic_priority_reason", "agent_primary_decision")
                    .put("watchface_decision_trace_agent_dynamic_feedback_key", "field-focus")
            }
        }
        if (includeAgentDrivePayload) {
            val fingerprint = "a".repeat(64)
            statusJson
                .put("agent_face_drive_backed", true)
                .put("agent_face_expired", false)
                .put("agent_face_control_plane_verified", true)
                .put("agent_face_decision_authority", "Agent")
                .put("agent_face_watch_role", "executor_only")
                .put("agent_face_control_plane", "Drive")
                .put("agent_face_executor_boundary", "execute_agent_with_jit_overlay_and_safety_feedback")
                .put("agent_face_payload_schema_version", 1)
                .put("agent_face_decision_id", "agent-final-install-test")
                .put("agent_face_decision_epoch_ms", 90_000L)
                .put("agent_face_payload_fingerprint_declared", true)
                .put("agent_face_payload_fingerprint_verified", true)
                .put("agent_face_payload_fingerprint", fingerprint)
                .put("agent_face_computed_payload_fingerprint", fingerprint)
                .put("agent_face_drive_marker_payload_sha256", agentFaceSha)
                .put("agent_face_drive_marker_payload_bytes", agentFaceBytes.size)
        }
        if (includeAgentDriveBackground) {
            statusJson
                .put("agent_face_background_image", "pineapple.png")
                .put("agent_face_background_image_valid_drive_name", true)
                .put("agent_face_background_drive_file_name", "pineapple.png")
                .put("agent_face_background_source", "Drive")
        }
        if (includeAgentWatchfacePlan) {
            statusJson
                .put("agent_face_watchface_lines", decisionLines)
                .put("agent_face_visible_watchface_lines", decisionLines)
                .put("agent_face_visible_watchface_line_count", 3)
        }
        statusOverrides.keys().forEach { key ->
            statusJson.put(key, statusOverrides.get(key))
        }
        script.writeText(
            """
            #!/usr/bin/env python3
            import sys

            status_json = '''${statusJson}'''
            health_json = '''${healthJson}'''
            agent_face_json = '''$agentFaceJson'''
            background_metadata_json = '''${
                JSONObject()
                    .put("drive_file_name", "pineapple.png")
                    .put("drive_file_id", "drive-file-1")
                    .put("drive_modified_time", "2026-05-27T20:09:31.589Z")
                    .put("drive_size_bytes", 64)
                    .put("drive_md5_checksum", "0123456789abcdef0123456789abcdef")
                    .put("cached_at_ms", 90_000)
            }'''
            include_background = ${if (includeAgentDriveBackground) "True" else "False"}
            mic_audio_package = "$micAudioPackage"
            mic_audio_silenced = "${if (micAudioSilenced) "true" else "false"}"
            mic_audio_exit_code = $micAudioExitCode
            mic_audio_error = "$micAudioError"
            watchface_selected_package = "$watchfaceSelectedPackage"
            rotation_locked = ${if (rotationLocked) "True" else "False"}
            args = sys.argv[1:]
            if len(args) >= 2 and args[0] == "connect":
                print(f"connected to {args[1]}")
                raise SystemExit(0)
            if len(args) >= 3 and args[0] == "-s" and args[2] == "get-state":
                print("device")
                raise SystemExit(0)
            if len(args) >= 5 and args[0] == "-s" and args[2] == "exec-out":
                command = args[3:]
                if command[:3] == ["run-as", "ai.etti.clawhark", "cat"] and command[3] == "files/status/agent_face.json":
                    sys.stdout.write(agent_face_json)
                    raise SystemExit(0)
            if len(args) >= 5 and args[0] == "-s" and args[2] == "shell":
                command = args[3:]
                if command[:2] == ["pm", "path"]:
                    package_name = command[2]
                    if package_name in {"ai.etti.clawhark", "ai.etti.clawhark.face"}:
                        print(f"package:/data/app/{package_name}/base.apk")
                        raise SystemExit(0)
                if command[:2] == ["dumpsys", "package"]:
                    package_name = command[2]
                    if package_name in {"ai.etti.clawhark", "ai.etti.clawhark.face"}:
                        print(f"Package [{{package_name}}] versionCode=$packageVersionCode versionName=$packageVersionName")
                        raise SystemExit(0)
                if command[:2] == ["dumpsys", "wallpaper"]:
                    print(f"mWallpaperComponent=ComponentInfo{{{watchface_selected_package}/com.google.android.wearable.watchface.WatchFaceService}}")
                    raise SystemExit(0)
                if command[:4] == ["settings", "get", "system", "accelerometer_rotation"]:
                    print("0" if rotation_locked else "1")
                    raise SystemExit(0)
                if command[:4] == ["settings", "get", "system", "user_rotation"]:
                    print("0" if rotation_locked else "1")
                    raise SystemExit(0)
                if command[:3] == ["cmd", "window", "user-rotation"]:
                    print("lock 0" if rotation_locked else "free")
                    raise SystemExit(0)
                if command[:3] == ["dumpsys", "window", "displays"]:
                    print("mDisplayRotation=ROTATION_0" if rotation_locked else "mDisplayRotation=ROTATION_90")
                    raise SystemExit(0)
                if command[:3] == ["run-as", "ai.etti.clawhark", "cat"]:
                    path = command[3]
                    if path == "files/status/clawhark_status.json":
                        print(status_json)
                        raise SystemExit(0)
                    if path == "files/status/health_latest.json":
                        print(health_json)
                        raise SystemExit(0)
                    if path == "files/status/agent_face_background.meta.json" and include_background:
                        print(background_metadata_json)
                        raise SystemExit(0)
                if command[:4] == ["run-as", "ai.etti.clawhark", "ls", "-l"]:
                    path = command[4]
                    if path == "files/status/agent_face_background" and include_background:
                        print("-rw------- 1 u0_a123 u0_a123 64 2026-05-27 20:09 files/status/agent_face_background")
                        raise SystemExit(0)
                if command[:2] == ["wm", "size"]:
                    print("Physical size: 454x454")
                    raise SystemExit(0)
                if command[:2] == ["input", "keyevent"]:
                    raise SystemExit(0)
                if command[:2] == ["input", "tap"]:
                    raise SystemExit(0)
                if command[:3] == ["dumpsys", "activity", "activities"]:
                    print("topResumedActivity=ActivityRecord{ai.etti.clawhark/.MainActivity}")
                    raise SystemExit(0)
                if command[:2] == ["dumpsys", "audio"]:
                    if mic_audio_exit_code != 0:
                        print(mic_audio_error, file=sys.stderr)
                        raise SystemExit(mic_audio_exit_code)
                    print(f"source client=MIC pack:{mic_audio_package}")
                    print(f"  silenced:{mic_audio_silenced}")
                    raise SystemExit(0)
            raise SystemExit(1)
            """.trimIndent()
        )
        script.setExecutable(true)
        return script
    }

    private fun writeFailedConnectFakeAdb(root: File): File {
        val script = File(root, "fake-adb-connect-failed.py")
        script.writeText(
            """
            #!/usr/bin/env python3
            import sys

            args = sys.argv[1:]
            if len(args) >= 2 and args[0] == "connect":
                print(f"failed to connect to '{args[1]}': Connection refused")
                raise SystemExit(0)
            if len(args) >= 3 and args[0] == "-s" and args[2] == "get-state":
                print("device")
                raise SystemExit(0)
            raise SystemExit(1)
            """.trimIndent()
        )
        script.setExecutable(true)
        return script
    }

    private fun writeUnreachableFakeAdb(root: File): File {
        val script = File(root, "fake-adb-unreachable.py")
        script.writeText(
            """
            #!/usr/bin/env python3
            import sys

            args = sys.argv[1:]
            if len(args) >= 3 and args[0] == "-s" and args[2] == "get-state":
                print("offline")
                print("error: device not connected", file=sys.stderr)
                raise SystemExit(1)
            raise SystemExit(1)
            """.trimIndent()
        )
        script.setExecutable(true)
        return script
    }

    private fun watch(
        label: String,
        family: String,
        hrvStatus: String,
        driveStatus: String = "pass",
        ready: Boolean = true
    ): JSONObject {
        return JSONObject()
            .put("label", label)
            .put("family", family)
            .put("ready", ready)
            .put(
                "checks",
                JSONArray()
                    .put(check("drive_manifest_integrity", driveStatus))
                    .put(check("hrv_to_ability", hrvStatus))
            )
    }

    private fun check(name: String, status: String): JSONObject {
        return JSONObject()
            .put("name", name)
            .put("status", status)
    }

    private data class RunResult(
        val exitCode: Int,
        val output: String
    )
}
