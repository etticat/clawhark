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

class AgentAdbBundleFinalInstallEvidenceScriptTest {
    @Test
    fun finalInstallEvidenceAcceptsFreshAdbBundleWhenLiveAdbIsUnavailable() {
        val root = Files.createTempDirectory("agent-final-install-bundle").toFile()
        try {
            val pipeline = writePipeline(root)
            val bundle = writeAdbBundle(root, collectedAtMs = System.currentTimeMillis())

            val run = runFinalInstall(
                "--pipeline-dir", pipeline.absolutePath,
                "--device", "watch5=samsung_watch5_pro",
                "--adb-bundle", "watch5=${bundle.absolutePath}",
                "--tap-watchface",
                "--strict"
            )

            assertEquals(run.output, 0, run.exitCode)
            val json = JSONObject(run.output)
            assertTrue(json.getJSONObject("validation").getBoolean("valid"))
            val device = json.getJSONObject("evidence").getJSONArray("devices").getJSONObject(0)
            assertTrue(device.getBoolean("installed"))
            assertTrue(device.getBoolean("watchface_selected"))
            assertTrue(device.getBoolean("mic_unsilenced"))
            assertTrue(device.getBoolean("watchface_opens_clawhark"))
            assertTrue(device.getBoolean("agent_drive_background_verified"))
            assertTrue(device.getBoolean("hrv_verified"))
            assertEquals("adb_probe", device.getString("watchface_opens_clawhark_source"))
            val probe = device.getJSONObject("adb_probe")
            assertEquals("adb_bundle", probe.getString("adb_probe_source_kind"))
            assertTrue(probe.getBoolean("adb_bundle_fresh"))
            assertTrue(probe.getBoolean("watchface_tap_activity_readable"))
            assertTrue(probe.getBoolean("watchface_screenshot_valid_png"))
            assertTrue(probe.getBoolean("agent_face_file_readable"))
            val payloadDiagnostics = probe.getJSONObject("agent_drive_payload_diagnostics")
            assertTrue(payloadDiagnostics.getBoolean("drive_marker_sha_matches_agent_face_file"))
            assertTrue(payloadDiagnostics.getBoolean("drive_marker_bytes_match_agent_face_file"))
            assertTrue(
                payloadDiagnostics.getJSONArray("agent_face_file_standing_directive_names")
                    .join("\n")
                    .contains("drive_control_plane_integrity")
            )
            assertEquals(
                0,
                payloadDiagnostics
                    .getJSONArray("agent_face_file_standing_directive_missing_names")
                    .length()
            )
            assertEquals("pineapple.png", probe.getString("agent_face_background_drive_file_name"))
            assertEquals(321, probe.getInt("background_file_bytes"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun finalInstallEvidenceRejectsStaleAdbBundleProof() {
        val root = Files.createTempDirectory("agent-final-install-stale-bundle").toFile()
        try {
            val pipeline = writePipeline(root)
            val staleBundle = writeAdbBundle(
                root,
                collectedAtMs = System.currentTimeMillis() - TimeUnit.HOURS.toMillis(4)
            )

            val run = runFinalInstall(
                "--pipeline-dir", pipeline.absolutePath,
                "--device", "watch5=samsung_watch5_pro",
                "--adb-bundle", "watch5=${staleBundle.absolutePath}",
                "--adb-bundle-max-age-minutes", "30",
                "--tap-watchface",
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val json = JSONObject(run.output)
            assertFalse(json.getJSONObject("validation").getBoolean("valid"))
            val failures = json.getJSONObject("validation")
                .getJSONObject("failed_device_checks")
                .getJSONArray("watch5")
                .join("\n")
            assertTrue(failures.contains("adb_bundle_stale"))
            val probe = json.getJSONObject("evidence")
                .getJSONArray("devices")
                .getJSONObject(0)
                .getJSONObject("adb_probe")
            assertEquals("adb_bundle_stale", probe.getString("probe_error"))
            assertFalse(probe.getBoolean("adb_bundle_fresh"))
        } finally {
            root.deleteRecursively()
        }
    }

    private fun runFinalInstall(vararg args: String): RunResult {
        val script = File("../skills/clawhark-watch/scripts/agent_final_install_evidence.py").absoluteFile
        val run = ScriptProcessRunner.run(
            description = "final install evidence script",
            timeoutSeconds = 10,
            command = listOf("python3", script.path) + args
        )
        return RunResult(run.exitCode, run.output)
    }

    private fun writePipeline(root: File): File {
        val pipeline = File(root, "pipeline").apply { mkdirs() }
        File(pipeline, "manifest.json").writeText(
            JSONObject()
                .put("role", "agent_export_pipeline_manifest")
                .put("overall_ready", true)
                .toString()
        )
        File(pipeline, "multi_watch_readiness.json").writeText(
            JSONObject()
                .put("overall_ready", true)
                .put(
                    "watches",
                    JSONArray().put(
                        JSONObject()
                            .put("label", "watch5")
                            .put("family", "samsung_watch5_pro")
                            .put("ready", true)
                            .put(
                                "checks",
                                JSONArray()
                                    .put(JSONObject().put("name", "drive_manifest_integrity").put("status", "pass"))
                                    .put(JSONObject().put("name", "hrv_to_ability").put("status", "pass"))
                            )
                    )
                )
                .toString()
        )
        return pipeline
    }

    private fun writeAdbBundle(root: File, collectedAtMs: Long): File {
        val bundle = File(root, "adb-bundle").apply { mkdirs() }
        File(bundle, "status").mkdirs()
        File(bundle, "status/clawhark_status.json").writeText(statusJson().toString())
        File(bundle, "status/health_latest.json").writeText(healthJson().toString())
        File(bundle, "status/agent_face.json").writeText(agentFaceJson())
        File(bundle, "status/agent_face_background.meta.json").writeText(backgroundMetaJson().toString())
        File(bundle, "status/agent_face_background").writeBytes(ByteArray(321) { 7 })
        File(bundle, "pm-path-ai.etti.clawhark.txt")
            .writeText("package:/data/app/ai.etti.clawhark/base.apk\n")
        File(bundle, "pm-path-ai.etti.clawhark.face.txt")
            .writeText("package:/data/app/ai.etti.clawhark.face/base.apk\n")
        File(bundle, "package-ai.etti.clawhark.txt")
            .writeText("Package [ai.etti.clawhark] versionCode=29 versionName=1.4.0\n")
        File(bundle, "package-ai.etti.clawhark.face.txt")
            .writeText("Package [ai.etti.clawhark.face] versionCode=29 versionName=1.4.0\n")
        File(bundle, "dumpsys-wallpaper.txt").writeText(
            "mWallpaperComponent=ComponentInfo{com.samsung.wear.watchface.runtime/" +
                "com.google.wear.watchface.runtime.DeclarativeWatchFaceRuntime0}\n"
        )
        File(bundle, "dumpsys-audio.txt")
            .writeText("source client=MIC pack:ai.etti.clawhark\n  silenced:false\n")
        File(bundle, "settings-rotation.txt").writeText("0\n0\n")
        File(bundle, "cmd-window-user-rotation.txt").writeText("lock 0\n")
        File(bundle, "dumpsys-window-displays.txt").writeText("mDisplayRotation=ROTATION_0\n")
        File(bundle, "watchface-tap-activity.txt")
            .writeText("mResumedActivity: ActivityRecord{ai.etti.clawhark/.MainActivity}\n")
        File(bundle, "screencap.png").writeBytes(
            byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3)
        )
        File(bundle, "adb_bundle_manifest.json").writeText(
            JSONObject()
                .put("role", "clawhark_adb_bundle")
                .put("schema_version", 1)
                .put("serial", "watch5")
                .put("package", "ai.etti.clawhark")
                .put("watchface_package", "ai.etti.clawhark.face")
                .put("collected_at_ms", collectedAtMs)
                .put("tap_watchface_requested", true)
                .put("tap_watchface_collected", true)
                .put("validation", JSONObject().put("valid", true).put("failures", JSONArray()))
                .toString()
        )
        return bundle
    }

    private fun statusJson(): JSONObject {
        val payloadBytes = agentFaceJson().toByteArray(Charsets.UTF_8)
        val sha = sha256(payloadBytes)
        return JSONObject()
            .put("recording", true)
            .put("audio_record_active", true)
            .put("mic_hardware_active", true)
            .put("mic_silenced_by_system", false)
            .put("mic_session_present", true)
            .put("mic_session_active", true)
            .put("mic_session_observable", true)
            .put("audio_session_id", 12)
            .put("last_drive_status", "OK")
            .put("watchface_package_installed", true)
            .put("watchface_version_aligned", true)
            .put("agent_executor_schema_version", 1)
            .put("agent_decision_authority", "Agent")
            .put("agent_is_decision_authority", true)
            .put("agent_watch_relationship", "boss_employee")
            .put("agent_is_boss", true)
            .put("watch_is_employee", true)
            .put("watch_executor_role", "DirectAgentExecutor")
            .put("watch_executor_boundary", "execute_agent_with_jit_overlay_and_safety_feedback")
            .put("watch_executor_must_report_overlay", true)
            .put("watch_executor_allowed_autonomy", JSONArray(requiredAllowedAutonomy()))
            .put("watch_executor_never_allowed", JSONArray(requiredNeverAllowed()))
            .put("agent_execution_owner", "Agent")
            .put("agent_execution_outcome", "ExecuteAgent")
            .put("agent_execution_reason", "agent_primary_decision")
            .put("agent_executed_mode", "dynamic_face")
            .put("agent_execution_evidence", JSONArray().put("Agent payload selected"))
            .put("agent_execution_feedback_key", "bundle-final-proof")
            .put("watchface_decision_trace_schema_version", 1)
            .put("watchface_decision_trace_surface", "dynamic_face")
            .put("watchface_decision_trace_presentation_mode", "dynamic_face")
            .put("watchface_decision_trace_owner", "Agent")
            .put("watchface_decision_trace_outcome", "ExecuteAgent")
            .put("watchface_decision_trace_reason", "agent_primary_decision")
            .put("watchface_decision_trace_why", "agent_primary_decision")
            .put("watchface_decision_trace_decision_authority", "Agent")
            .put("watchface_decision_trace_agent_is_authority", true)
            .put("watchface_decision_trace_executor_role", "DirectAgentExecutor")
            .put("watchface_decision_trace_executed_mode", "dynamic_face")
            .put("watchface_decision_trace_feedback_key", "bundle-final-proof")
            .put("watchface_decision_trace_evidence", JSONArray().put("Agent payload selected"))
            .put("watchface_decision_trace_evidence_count", 1)
            .put("watchface_decision_trace_evidence_present", true)
            .put("watchface_decision_trace_visible_lines", JSONArray().put("Focus").put("Next").put("Now"))
            .put("watchface_decision_trace_visible_line_count", 3)
            .put("watchface_decision_trace_payload_drive_backed", true)
            .put("watchface_decision_trace_payload_expired", false)
            .put("watchface_decision_trace_payload_decision_id", "decision-1")
            .put("watchface_decision_trace_payload_updated_at_ms", 1779743000000L)
            .put("watchface_decision_trace_payload_expires_at_ms", 1779743600000L)
            .put("watchface_decision_trace_agent_present", true)
            .put("watchface_decision_trace_local_dynamic_present", false)
            .put("watchface_decision_trace_local_overlay_present", false)
            .put("watchface_decision_trace_agent_can_learn", true)
            .put("watchface_decision_trace_candidate_dynamic_present", false)
            .put("watchface_decision_trace_selected_dynamic_present", false)
            .put("watchface_decision_trace_competing_dynamic_present", false)
            .put("watchface_decision_trace_agent_dynamic_present", false)
            .put("agent_face_drive_backed", true)
            .put("agent_face_expired", false)
            .put("agent_face_control_plane_verified", true)
            .put("agent_face_decision_authority", "Agent")
            .put("agent_face_watch_role", "executor_only")
            .put("agent_face_control_plane", "Drive")
            .put("agent_face_executor_boundary", "execute_agent_with_jit_overlay_and_safety_feedback")
            .put("agent_face_payload_schema_version", 1)
            .put("agent_face_decision_id", "decision-1")
            .put("agent_face_decision_epoch_ms", 1779743000000L)
            .put("agent_face_payload_fingerprint_declared", true)
            .put("agent_face_payload_fingerprint_verified", true)
            .put("agent_face_payload_fingerprint", sha)
            .put("agent_face_computed_payload_fingerprint", sha)
            .put("agent_face_drive_marker_payload_sha256", sha)
            .put("agent_face_drive_marker_payload_bytes", payloadBytes.size)
            .put("agent_face_visible_watchface_line_count", 3)
            .put("agent_face_visible_watchface_lines", JSONArray().put("Focus").put("Next").put("Now"))
            .put("agent_face_watchface_lines", JSONArray().put("Focus").put("Next").put("Now"))
            .put("agent_face_background_drive_file_name", "pineapple.png")
            .put("agent_face_background_image_valid_drive_name", true)
            .put("agent_face_background_source", "Drive")
    }

    private fun agentFaceJson(): String = JSONObject()
        .put("payload_schema_version", 1)
        .put("decision_authority", "Agent")
        .put("watch_role", "executor_only")
        .put("control_plane", "Drive")
        .put("executor_boundary", "execute_agent_with_jit_overlay_and_safety_feedback")
        .put("decision_id", "decision-1")
        .put("standing_directives", standingDirectives())
        .toString()

    private fun healthJson(): JSONObject = JSONObject()
        .put("hrv_available", true)
        .put("hrv_rmssd_ms", 42.0)
        .put("samsung_heart_rate_tracker_started", true)
        .put("samsung_health_sensor_started_tracker_types", JSONArray().put("HEART_RATE_CONTINUOUS"))
        .put("samsung_heart_rate_continuous_ibi_count", 2)

    private fun backgroundMetaJson(): JSONObject = JSONObject()
        .put("drive_file_name", "pineapple.png")
        .put("drive_file_id", "drive-file-1")
        .put("drive_modified_time", "2026-05-28T00:00:00Z")
        .put("drive_size_bytes", 321)
        .put("drive_md5_checksum", "0123456789abcdef0123456789abcdef")
        .put("cached_at_ms", 1779743000000L)

    private fun requiredAllowedAutonomy(): Array<String> = arrayOf(
        "mic_recorder_safety",
        "no_contact_or_stale_sensor_truth",
        "cycling_zone_2",
        "acute_physiology",
        "battery_survival",
        "delivery_integrity"
    )

    private fun requiredNeverAllowed(): Array<String> = arrayOf(
        "watch_invents_non_safety_plan",
        "watch_optimizes_by_stopping_microphone",
        "watch_shows_operational_chatter_as_primary_content"
    )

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

    private fun sha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    private data class RunResult(
        val exitCode: Int,
        val output: String
    )
}
