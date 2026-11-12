package ai.etti.clawhark

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

class MultiWatchReadinessScriptTest {
    @Test
    fun strictMatrixAcceptsPixelAndSamsungToTheirCapabilities() {
        val pixel = writeSummary("pixel", goodSummary(model = "Google Pixel Watch 3", samsung = false))
        val samsung = writeSummary("samsung", goodSummary(model = "SM-R920", samsung = true))
        try {
            val run = runMatrix(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${samsung.absolutePath}"
            )

            assertEquals(run.output, 0, run.exitCode)
            val matrix = JSONObject(run.output)
            assertTrue(matrix.getBoolean("overall_ready"))
            assertTrue(matrix.getJSONArray("families_present").join("\n").contains("pixel_watch"))
            assertTrue(matrix.getJSONArray("families_present").join("\n").contains("samsung_watch5_pro"))

            val pixelReport = matrix.getJSONArray("watches").getJSONObject(0)
            assertEquals("pixel_watch", pixelReport.getString("family"))
            assertEquals("not_required", checkStatus(pixelReport, "hrv_to_ability"))

            val samsungReport = matrix.getJSONArray("watches").getJSONObject(1)
            assertEquals("samsung_watch5_pro", samsungReport.getString("family"))
            assertEquals("pass", checkStatus(samsungReport, "hrv_to_ability"))
            assertEquals("pass", checkStatus(samsungReport, "agent_executor_contract"))
            assertEquals("pass", checkStatus(samsungReport, "watchface_decision_trace_contract"))
        } finally {
            pixel.delete()
            samsung.delete()
        }
    }

    @Test
    fun backgroundImageCheckRecognizesActualBackgroundDownloadOperations() {
        val samsung = writeSummary(
            "samsung-background-download",
            goodSummary(model = "SM-R920", samsung = true).apply {
                getJSONObject("drive")
                    .put("manifest_kinds", JSONObject())
                    .put("operations", JSONObject())
                    .put(
                        "manifest_operations",
                        JSONObject().put("agent_face_background_download", 1)
                    )
            }
        )
        try {
            val run = runMatrix(
                "--summary-json",
                "--strict",
                "--watch", "watch5=${samsung.absolutePath}"
            )

            assertEquals(run.output, 0, run.exitCode)
            val matrix = JSONObject(run.output)
            assertTrue(matrix.getBoolean("overall_ready"))
            val report = matrix.getJSONArray("watches").getJSONObject(0)
            assertEquals("warn", checkStatus(report, "drive_background_image"))
            assertTrue(report.toString().contains("background_download_rows"))
        } finally {
            samsung.delete()
        }
    }

    @Test
    fun backgroundImageCheckAcceptsVerifiedStatusBackgroundBytes() {
        val samsung = writeSummary(
            "samsung-background-status",
            goodSummary(model = "SM-R920", samsung = true).apply {
                getJSONObject("drive")
                    .put("manifest_kinds", JSONObject())
                    .put("operations", JSONObject())
                    .put("manifest_operations", JSONObject())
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
            val run = runMatrix(
                "--summary-json",
                "--strict",
                "--watch", "watch5=${samsung.absolutePath}"
            )

            assertEquals(run.output, 0, run.exitCode)
            val matrix = JSONObject(run.output)
            assertTrue(matrix.getBoolean("overall_ready"))
            val report = matrix.getJSONArray("watches").getJSONObject(0)
            assertEquals("pass", checkStatus(report, "drive_background_image"))
            assertTrue(report.toString().contains("verified_status_rows"))
        } finally {
            samsung.delete()
        }
    }

    @Test
    fun strictMatrixRejectsStaleAdbBundleSummaryWhenCurrentSummaryExists() {
        val bundle = Files.createTempDirectory("multi-watch-stale-adb-bundle").toFile()
        val stale = File(bundle, "summary.json")
        val current = File(bundle, "summary.current.json")
        try {
            stale.writeText(
                goodSummary(model = "SM-R920", samsung = true).apply {
                    getJSONObject("drive").remove("background_status")
                }.toString()
            )
            current.writeText(goodSummary(model = "SM-R920", samsung = true).toString())

            val run = runMatrix(
                "--summary-json",
                "--strict",
                "--watch", "watch5=${stale.absolutePath}"
            )

            assertEquals(run.output, 1, run.exitCode)
            assertTrue(run.output, run.output.contains("summary.current.json"))
            assertTrue(run.output, run.output.contains("ADB bundle directory"))
        } finally {
            bundle.deleteRecursively()
        }
    }

    @Test
    fun watchfaceTraceAcceptsStatusBridgeAsVisibleExecutionSurface() {
        val samsung = writeSummary(
            "samsung-status-bridge-trace",
            goodSummary(model = "SM-R920", samsung = true).apply {
                getJSONObject("watchface_decision_trace")
                    .put("dynamic_face_rows", 0)
                    .put("complication_insight_rows", 0)
                    .put("overlay_audit_rows", 0)
                    .put(
                        "surfaces",
                        JSONObject()
                            .put("status_bridge", 1)
                            .put("agent_update_bundle", 1)
                    )
            }
        )
        try {
            val run = runMatrix(
                "--summary-json",
                "--strict",
                "--watch", "watch5=${samsung.absolutePath}"
            )

            assertEquals(run.output, 0, run.exitCode)
            val matrix = JSONObject(run.output)
            assertTrue(matrix.getBoolean("overall_ready"))
            val report = matrix.getJSONArray("watches").getJSONObject(0)
            assertEquals("pass", checkStatus(report, "watchface_decision_trace_contract"))
            assertTrue(report.toString().contains("visible_surface_rows"))
        } finally {
            samsung.delete()
        }
    }

    @Test
    fun movementCheckWarnsWhenRatesHaveNoCyclingZone2Proof() {
        val samsung = writeSummary("samsung-movement-rates-only", goodSummary(model = "SM-R920", samsung = true))
        try {
            val run = runMatrix(
                "--summary-json",
                "--strict",
                "--watch", "watch5=${samsung.absolutePath}"
            )

            assertEquals(run.output, 0, run.exitCode)
            val matrix = JSONObject(run.output)
            assertTrue(matrix.getBoolean("overall_ready"))
            val report = matrix.getJSONArray("watches").getJSONObject(0)
            assertEquals("warn", checkStatus(report, "movement_to_ability"))
            assertTrue(report.toString().contains("ordinary_rate_rows"))
            assertTrue(report.toString().contains("trusted_cycling_rows"))
            assertTrue(report.toString().contains("cycling/Zone 2 proof is missing"))
        } finally {
            samsung.delete()
        }
    }

    @Test
    fun movementCheckPassesWithTrustedCyclingZone2Evidence() {
        val samsung = writeSummary(
            "samsung-cycling-zone2",
            goodSummary(model = "SM-R920", samsung = true).apply {
                getJSONObject("movement")
                    .put("explicit_biking_rows", 2)
                    .put("biking_face_rows", 2)
                    .put("zone2_exact_heart_rate_rows", 2)
                    .put("zone2_target_band_rows", 2)
                    .put("zone2_guidance_rows", 2)
                    .put("zone2_payload_target_rows", 2)
                    .put("zone2_runtime_rows", 2)
                getJSONObject("agent_executor")
                    .put("movement_modes", JSONObject().put("cycling", 4))
            }
        )
        try {
            val run = runMatrix(
                "--summary-json",
                "--strict",
                "--watch", "watch5=${samsung.absolutePath}"
            )

            assertEquals(run.output, 0, run.exitCode)
            val report = JSONObject(run.output).getJSONArray("watches").getJSONObject(0)
            assertEquals("pass", checkStatus(report, "movement_to_ability"))
            assertTrue(report.toString().contains("trusted context, exact HR, target band, guidance"))
        } finally {
            samsung.delete()
        }
    }

    @Test
    fun movementCheckRejectsSelfProvingZone2FaceWithoutTrustedCyclingContext() {
        val samsung = writeSummary(
            "samsung-zone2-face-only",
            goodSummary(model = "SM-R920", samsung = true).apply {
                getJSONObject("movement")
                    .put("observed_rate_rows", 0)
                    .put("motion_summary_rows", 0)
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
                    .put("movement_modes", JSONObject().put("Still", 4))
            }
        )
        try {
            val run = runMatrix(
                "--summary-json",
                "--strict",
                "--watch", "watch5=${samsung.absolutePath}"
            )

            assertEquals(run.output, 0, run.exitCode)
            val report = JSONObject(run.output).getJSONArray("watches").getJSONObject(0)
            assertEquals("warn", checkStatus(report, "movement_to_ability"))
            assertTrue(report.toString().contains("\"trusted_cycling_rows\":0"))
            assertTrue(report.toString().contains("trusted_cycling_context_missing"))
            assertTrue(report.toString().contains("trusted cycling context is missing"))
        } finally {
            samsung.delete()
        }
    }

    @Test
    fun driveAccountCheckIgnoresNonIdentityOperationErrors() {
        val samsung = writeSummary(
            "samsung-drive-account-operation-errors",
            goodSummary(model = "SM-R920", samsung = true).apply {
                getJSONObject("drive")
                    .put("account_identity_error_kinds", JSONObject())
                    .put("error_kinds", JSONObject().put("no_access_token", 2))
            }
        )
        try {
            val run = runMatrix(
                "--summary-json",
                "--strict",
                "--watch", "watch5=${samsung.absolutePath}"
            )

            assertEquals(run.output, 0, run.exitCode)
            val report = JSONObject(run.output).getJSONArray("watches").getJSONObject(0)
            assertEquals("pass", checkStatus(report, "drive_account"))
            assertTrue(report.toString().contains("operation_errors"))
        } finally {
            samsung.delete()
        }
    }

    @Test
    fun strictMatrixFailsWhenExecutorContractIsMissing() {
        val samsung = writeSummary(
            "samsung-missing-contract",
            goodSummary(model = "SM-R920", samsung = true).apply {
                put("agent_executor", JSONObject().put("rows", 3).put("authority_true", 3))
            }
        )
        try {
            val run = runMatrix(
                "--summary-json",
                "--strict",
                "--watch", "watch5=${samsung.absolutePath}"
            )

            assertEquals(run.output, 1, run.exitCode)
            val matrix = JSONObject(run.output)
            assertFalse(matrix.getBoolean("overall_ready"))
            val report = matrix.getJSONArray("watches").getJSONObject(0)
            assertEquals("fail", checkStatus(report, "agent_executor_contract"))
        } finally {
            samsung.delete()
        }
    }

    @Test
    fun strictMatrixFailsWhenOperationalChatterIsVisible() {
        val samsung = writeSummary(
            "samsung-operational-chatter",
            goodSummary(model = "SM-R920", samsung = true).apply {
                getJSONObject("agent_executor")
                    .put("operational_chatter_primary_rows", 2)
                    .put(
                        "operational_chatter_primary_modes",
                        JSONObject().put("complication_mode:health_upload_warning", 1)
                    )
            }
        )
        try {
            val run = runMatrix(
                "--summary-json",
                "--strict",
                "--watch", "watch5=${samsung.absolutePath}"
            )

            assertEquals(run.output, 1, run.exitCode)
            val matrix = JSONObject(run.output)
            assertFalse(matrix.getBoolean("overall_ready"))
            val report = matrix.getJSONArray("watches").getJSONObject(0)
            assertEquals("fail", checkStatus(report, "agent_executor_contract"))
        } finally {
            samsung.delete()
        }
    }

    @Test
    fun strictMatrixFailsWhenAgentControlPlaneEvidenceIsMissing() {
        val samsung = writeSummary(
            "samsung-missing-control-plane",
            goodSummary(model = "SM-R920", samsung = true).apply {
                remove("agent_face_control_plane")
            }
        )
        try {
            val run = runMatrix(
                "--summary-json",
                "--strict",
                "--watch", "watch5=${samsung.absolutePath}"
            )

            assertEquals(run.output, 1, run.exitCode)
            val matrix = JSONObject(run.output)
            assertFalse(matrix.getBoolean("overall_ready"))
            val report = matrix.getJSONArray("watches").getJSONObject(0)
            assertEquals("fail", checkStatus(report, "drive_manifest_integrity"))
            assertTrue(
                report.toString().contains("payload_fingerprint_verified_true")
            )
        } finally {
            samsung.delete()
        }
    }

    @Test
    fun strictMatrixFailsWhenStandingDirectiveFeedbackKeysAreMissing() {
        val samsung = writeSummary(
            "samsung-missing-directive-feedback",
            goodSummary(model = "SM-R920", samsung = true).apply {
                getJSONObject("agent_face_control_plane").remove("standing_directive_feedback_keys")
            }
        )
        try {
            val run = runMatrix(
                "--summary-json",
                "--strict",
                "--watch", "watch5=${samsung.absolutePath}"
            )

            assertEquals(run.output, 1, run.exitCode)
            val matrix = JSONObject(run.output)
            assertFalse(matrix.getBoolean("overall_ready"))
            val report = matrix.getJSONArray("watches").getJSONObject(0)
            assertEquals("fail", checkStatus(report, "drive_manifest_integrity"))
            assertTrue(report.toString().contains("standing_directive_feedback_keys"))
        } finally {
            samsung.delete()
        }
    }

    @Test
    fun strictMatrixFailsWhenWatchfaceTraceIsNotDriveBacked() {
        val samsung = writeSummary(
            "samsung-missing-drive-trace",
            goodSummary(model = "SM-R920", samsung = true).apply {
                getJSONObject("watchface_decision_trace")
                    .put("payload_drive_backed_rows", 0)
                    .put("payload_expired_rows", 0)
            }
        )
        try {
            val run = runMatrix(
                "--summary-json",
                "--strict",
                "--watch", "watch5=${samsung.absolutePath}"
            )

            assertEquals(run.output, 1, run.exitCode)
            val matrix = JSONObject(run.output)
            assertFalse(matrix.getBoolean("overall_ready"))
            val report = matrix.getJSONArray("watches").getJSONObject(0)
            assertEquals("fail", checkStatus(report, "watchface_decision_trace_contract"))
            assertTrue(report.toString().contains("missing_drive_backed_payload"))
        } finally {
            samsung.delete()
        }
    }

    @Test
    fun strictMatrixFailsWhenUpdateBundleDirectiveFeedbackKeysAreMissing() {
        val samsung = writeSummary(
            "samsung-missing-update-directive-feedback",
            goodSummary(model = "SM-R920", samsung = true).apply {
                getJSONObject("agent_update_bundle").remove("standing_directive_feedback_keys")
            }
        )
        try {
            val run = runMatrix(
                "--summary-json",
                "--strict",
                "--watch", "watch5=${samsung.absolutePath}"
            )

            assertEquals(run.output, 1, run.exitCode)
            val matrix = JSONObject(run.output)
            assertFalse(matrix.getBoolean("overall_ready"))
            val report = matrix.getJSONArray("watches").getJSONObject(0)
            assertEquals("fail", checkStatus(report, "agent_update_bundle"))
            assertTrue(report.toString().contains("standing_directive_feedback_keys"))
        } finally {
            samsung.delete()
        }
    }

    @Test
    fun strictMatrixFailsWhenUpdateBundleDirectiveRequiredSignalsAreMissing() {
        val samsung = writeSummary(
            "samsung-missing-update-directive-required-signals",
            goodSummary(model = "SM-R920", samsung = true).apply {
                getJSONObject("agent_update_bundle").remove("standing_directive_required_signals")
            }
        )
        try {
            val run = runMatrix(
                "--summary-json",
                "--strict",
                "--watch", "watch5=${samsung.absolutePath}"
            )

            assertEquals(run.output, 1, run.exitCode)
            val matrix = JSONObject(run.output)
            assertFalse(matrix.getBoolean("overall_ready"))
            val report = matrix.getJSONArray("watches").getJSONObject(0)
            assertEquals("fail", checkStatus(report, "agent_update_bundle"))
            assertTrue(report.toString().contains("standing_directive_required_signals"))
        } finally {
            samsung.delete()
        }
    }

    private fun checkStatus(report: JSONObject, name: String): String {
        val checks = report.getJSONArray("checks")
        for (index in 0 until checks.length()) {
            val check = checks.getJSONObject(index)
            if (check.getString("name") == name) return check.getString("status")
        }
        throw AssertionError("missing check $name in $report")
    }

    private fun runMatrix(vararg args: String): RunResult {
        val script = File("../skills/clawhark-watch/scripts/multi_watch_readiness.py").absoluteFile
        val outputFile = Files.createTempFile("multi-watch-readiness", ".txt").toFile()
        try {
            val process = ProcessBuilder(listOf("python3", script.path) + args.toList())
                .directory(File(".."))
                .redirectErrorStream(true)
                .redirectOutput(outputFile)
                .start()
            if (!awaitProcessExit(process, 10)) {
                process.destroyForcibly()
                awaitProcessExit(process, 5)
                assertTrue(
                    "multi-watch readiness script did not finish\n" + outputFile.readText(),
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

    private fun writeSummary(label: String, summary: JSONObject): File {
        val file = Files.createTempFile("multi-watch-$label", ".json").toFile()
        file.writeText(summary.toString())
        return file
    }

    private fun goodSummary(model: String, samsung: Boolean): JSONObject {
        return JSONObject()
            .put("duration_hours", 16.0)
            .put("watch_models", JSONObject().put(model, 42))
            .put(
                "mic",
                JSONObject()
                    .put("rows", 64)
                    .put("healthy", true)
                    .put("continuous", true)
                    .put("max_evidence_gap_ms", 600_000)
            )
            .put(
                "battery",
                JSONObject()
                    .put("meets_16h_target", true)
                    .put("observed_drain_percent_per_hour", 4.2)
                    .put("projected_runtime_hours", 23.8)
            )
            .put(
                "battery_profile",
                JSONObject().put(
                    "counts",
                    JSONObject().put(
                        "battery_profile_name",
                        JSONObject().put("16h_mic_always_on", 16)
                    )
                )
            )
            .put(
                "drive",
                JSONObject()
                    .put("account_emails", JSONObject().put("watch-owner@example.com", 8))
                    .put("error_kinds", JSONObject())
                    .put("manifest_rows", 3)
                    .put("manifest_verified_true", 3)
                    .put("manifest_success_false", 0)
                    .put("manifest_verified_false", 0)
                    .put("manifest_operations", JSONObject().put("health_upload", 1))
                    .put("manifest_kinds", JSONObject().put("agent_face_background", 1))
                    .put("operations", JSONObject().put("agent_face_download", 1))
            )
            .put(
                "agent_face_control_plane",
                JSONObject()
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
                            .put("observed_drain_percent_per_hour", 8)
                    )
                    .put("standing_directive_feedback_keys", standingDirectiveFeedbackKeys())
            )
            .put("event_rates_per_hour", JSONObject().put("heart_rate", 60.0))
            .put("dynamic", JSONObject().put("health_snapshot_rows", 64))
            .put(
                "hrv",
                JSONObject()
                    .put("accepted_rows", if (samsung) 4 else 0)
                    .put("rejected_rows", 0)
            )
            .put(
                "samsung",
                JSONObject()
                    .put("heart_rate_continuous_ibi_packet_rows", if (samsung) 40 else 0)
            )
            .put(
                "movement",
                JSONObject()
                    .put("observed_rate_rows", 12)
                    .put("motion_summary_rows", 12)
                    .put("activity_states", JSONObject().put("USER_ACTIVITY_WALKING", 12))
            )
            .put(
                "agent_executor",
                JSONObject()
                    .put("rows", 64)
                    .put("authority_true", 64)
                    .put("boss_true", 64)
                    .put("employee_true", 64)
                    .put("relationships", JSONObject().put("boss_employee", 64))
                    .put("allowed_autonomy_complete_rows", 64)
                    .put("never_allowed_complete_rows", 64)
                    .put("must_report_overlay_true", 64)
                    .put("operational_chatter_primary_rows", 0)
            )
            .put(
                "agent_update_bundle",
                updateBundle()
            )
            .put("watchface_decision_trace", watchfaceDecisionTrace())
            .put(
                "priority_feedback",
                JSONObject()
                    .put("events", 12)
                    .put("keys", 4)
            )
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

    private fun standingDirectiveNames(): JSONObject {
        return JSONObject()
            .put("always_on_microphone", 32)
            .put("sensor_quality_and_stress", 32)
            .put("cycling_zone_2", 32)
            .put("multi_watch_data_completeness", 32)
            .put("battery_16h", 32)
            .put("drive_control_plane_integrity", 32)
    }

    private fun standingDirectiveRequiredSignals(): JSONObject {
        return JSONObject()
            .put("mic_contract", 32)
            .put("accepted_hrv_or_capability_gap", 32)
            .put("trusted_cycling_context", 32)
            .put("observed_drain_percent_per_hour", 32)
            .put("drive_manifest_integrity", 32)
    }

    private fun updateBundle(): JSONObject {
        return JSONObject()
            .put("rows", 32)
            .put("authority_true", 32)
            .put("roles", JSONObject().put("watch_executor_feedback", 32))
            .put("targets", JSONObject().put("agent", 32))
            .put("standing_directive_rows", 32)
            .put("standing_directive_names", standingDirectiveNames())
            .put("standing_directive_required_signals", standingDirectiveRequiredSignals())
            .put("standing_directive_feedback_keys", standingDirectiveFeedbackKeys())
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

    private data class RunResult(
        val exitCode: Int,
        val output: String
    )
}
