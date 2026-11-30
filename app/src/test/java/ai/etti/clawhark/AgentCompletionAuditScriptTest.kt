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

class AgentCompletionAuditScriptTest {
    @Test
    fun completionAuditPassesOnlyWithPipelineBuildAndInstallEvidence() {
        val root = Files.createTempDirectory("agent-completion-audit-pass").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val verification = writeVerification(root)
        val fieldProtocol = writeFieldProtocol(root)
        val outputDir = File(root, "out")
        val installEvidence = writeInstallEvidence(root, File(outputDir, "manifest.json"))
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(pipeline.output, 0, pipeline.exitCode)
            val manifest = JSONObject(pipeline.output)
            assertTrue(manifest.getBoolean("completion_overall_complete"))
            assertEquals(0, manifest.getJSONArray("completion_failed_requirements").length())
            assertEquals(0, manifest.getJSONArray("completion_unverified_requirements").length())

            val audit = JSONObject(File(outputDir, "completion_audit.json").readText())
            assertTrue(audit.getBoolean("overall_complete"))
            assertEquals("complete", audit.getString("overall_status"))
            assertRequirementStatus(audit, "agent_intelligence_dashboard", "pass")
            assertRequirementStatus(audit, "item_2_mic_contract", "pass")
            assertRequirementStatus(audit, "item_6_personal_physiology", "pass")
            assertRequirementStatus(audit, "item_7_movement_cycling", "pass")
            assertRequirementStatus(audit, "field_protocol", "pass")
            assertRequirementStatus(audit, "field_proof_validation", "pass")
            assertRequirementStatus(audit, "final_install_validation", "pass")

            val directAudit = runCompletionAudit(outputDir, "--strict")
            assertEquals(directAudit.output, 1, directAudit.exitCode)
            assertTrue(directAudit.output.contains("final_install_validation"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditRequiresFreshChargingMicOnlyRuntimeProof() {
        val root = Files.createTempDirectory("agent-completion-audit-charging-proof").toFile()
        val pixel = writeSummary(
            root,
            "pixel",
            withoutChargingSensorSuppressionProof(summary(model = "Google Pixel Watch 3", samsung = false))
        )
        val watch5 = writeSummary(
            root,
            "watch5",
            withoutChargingSensorSuppressionProof(summary(model = "SM-R920", samsung = true))
        )
        val verification = writeVerification(root)
        val fieldProtocol = writeFieldProtocol(root)
        val outputDir = File(root, "out")
        val installEvidence = writeInstallEvidence(root, File(outputDir, "manifest.json"))
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(pipeline.output, 0, pipeline.exitCode)
            val manifest = JSONObject(pipeline.output)
            assertFalse(manifest.getBoolean("completion_overall_complete"))
            assertTrue(
                manifest.getJSONArray("completion_failed_requirements")
                    .join("\n")
                    .contains("item_3_adaptive_battery")
            )
            val audit = JSONObject(File(outputDir, "completion_audit.json").readText())
            assertRequirementStatus(audit, "item_3_adaptive_battery", "fail")
            val batteryRequirement = requirementById(audit, "item_3_adaptive_battery")
            val blockers = batteryRequirement.getJSONObject("evidence")
                .getJSONObject("charging_sensor_suppression_completion_blockers")
                .toString()
            assertTrue(blockers.contains("charging_pressure_rows_missing"))
            assertTrue(blockers.contains("charging_policy_rows_missing"))
            assertTrue(blockers.contains("charging_sensor_suppression_policy_unproven"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditAcceptsDriveBackgroundCapabilityTelemetryKey() {
        val root = Files.createTempDirectory("agent-completion-audit-background-capability").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5Summary = summary(model = "SM-R920", samsung = true).apply {
            getJSONObject("agent_executor")
                .remove("capability_background_images")
            getJSONObject("agent_executor")
                .put("capability_drive_background_images", JSONObject().put("Proven", 64))
        }
        val watch5 = writeSummary(root, "watch5", watch5Summary)
        val verification = writeVerification(root)
        val fieldProtocol = writeFieldProtocol(root)
        val outputDir = File(root, "out")
        val installEvidence = writeInstallEvidence(root, File(outputDir, "manifest.json"))
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(pipeline.output, 0, pipeline.exitCode)
            val audit = JSONObject(File(outputDir, "completion_audit.json").readText())
            assertRequirementStatus(audit, "item_4_capability_layer", "pass")
            val requirement = requirementById(audit, "item_4_capability_layer")
            assertFalse(
                requirement.getJSONObject("evidence")
                    .getJSONObject("missing_executor_capability_maps")
                    .has("watch5")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditRejectsSelfProvingZone2FaceWithoutTrustedCyclingContext() {
        val root = Files.createTempDirectory("agent-completion-audit-zone2-context").toFile()
        val pixel = writeSummary(
            root,
            "pixel",
            withoutTrustedCyclingContext(summary(model = "Google Pixel Watch 3", samsung = false))
        )
        val watch5 = writeSummary(
            root,
            "watch5",
            withoutTrustedCyclingContext(summary(model = "SM-R920", samsung = true))
        )
        val verification = writeVerification(root)
        val fieldProtocol = writeFieldProtocol(root)
        val outputDir = File(root, "out")
        val installEvidence = writeInstallEvidence(root, File(outputDir, "manifest.json"))
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(pipeline.output, 0, pipeline.exitCode)
            val manifest = JSONObject(pipeline.output)
            assertFalse(manifest.getBoolean("completion_overall_complete"))
            assertTrue(
                manifest.getJSONArray("completion_unverified_requirements")
                    .join("\n")
                    .contains("item_7_movement_cycling")
            )
            val audit = JSONObject(File(outputDir, "completion_audit.json").readText())
            assertRequirementStatus(audit, "item_7_movement_cycling", "unverified")
            val movementRequirement = requirementById(audit, "item_7_movement_cycling")
            val cyclingEvidence = movementRequirement.getJSONObject("evidence")
                .getJSONObject("cycling_runtime_rows")
                .toString()
            assertTrue(cyclingEvidence.contains("zone2_completion_blockers"))
            assertTrue(cyclingEvidence.contains("trusted_cycling_context_missing"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditRejectsMixedChargingMicOnlyRuntimeProof() {
        val root = Files.createTempDirectory("agent-completion-audit-mixed-charging-proof").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(
            root,
            "watch5",
            withMixedChargingSensorSuppressionProof(summary(model = "SM-R920", samsung = true))
        )
        val verification = writeVerification(root)
        val fieldProtocol = writeFieldProtocol(root)
        val outputDir = File(root, "out")
        val installEvidence = writeInstallEvidence(root, File(outputDir, "manifest.json"))
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(pipeline.output, 1, pipeline.exitCode)
            val manifest = JSONObject(pipeline.output)
            assertFalse(manifest.getBoolean("completion_overall_complete"))
            assertTrue(
                manifest.getJSONArray("completion_failed_requirements")
                    .join("\n")
                    .contains("item_3_adaptive_battery")
            )
            val audit = JSONObject(File(outputDir, "completion_audit.json").readText())
            assertRequirementStatus(audit, "item_3_adaptive_battery", "fail")
            val blockers = requirementById(audit, "item_3_adaptive_battery")
                .getJSONObject("evidence")
                .getJSONObject("charging_sensor_suppression_completion_blockers")
                .getJSONArray("watch5")
                .join("\n")
            assertTrue(blockers, blockers.contains("charging_sensor_suppression_policy_disabled"))
            assertTrue(blockers, blockers.contains("charging_sensor_unsuppressed_rows"))
            assertTrue(blockers, blockers.contains("charging_non_mic_sensor_enabled_rows"))
            assertTrue(blockers, blockers.contains("charging_mic_always_on_false_rows"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditRejectsPerWatchFeedbackSkillInputTampering() {
        val root = Files.createTempDirectory("agent-completion-audit-feedback-tamper").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val verification = writeVerification(root)
        val fieldProtocol = writeFieldProtocol(root)
        val outputDir = File(root, "out")
        val installEvidence = writeInstallEvidence(root, File(outputDir, "manifest.json"))
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(pipeline.output, 0, pipeline.exitCode)
            val feedbackFile = File(outputDir, "feedback/watch5.feedback.json")
            val feedback = JSONObject(feedbackFile.readText())
            feedback.remove("agent_skill_inputs")
            feedbackFile.writeText(feedback.toString(2))

            val auditRun = runCompletionAudit(
                outputDir,
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--verification-json", verification.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--install-evidence", installEvidence.absolutePath,
                "--strict"
            )

            assertEquals(auditRun.output, 1, auditRun.exitCode)
            val audit = JSONObject(auditRun.output)
            assertRequirementStatus(audit, "item_8_agent_feedback_loop", "fail")
            assertTrue(audit.toString().contains("feedback_packet_failures"))
            assertTrue(audit.toString().contains("agent_skill_inputs"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditRejectsTamperedFieldProofSummaryArtifact() {
        val root = Files.createTempDirectory("agent-completion-audit-field-proof-tamper").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val verification = writeVerification(root)
        val fieldProtocol = writeFieldProtocol(root)
        val outputDir = File(root, "out")
        val installEvidence = writeInstallEvidence(root, File(outputDir, "manifest.json"))
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(pipeline.output, 0, pipeline.exitCode)
            val summaryFile = File(outputDir, "summaries/watch5.summary.json")
            val summaryJson = JSONObject(summaryFile.readText())
            val fieldProof = summaryJson.getJSONObject("field_proof")
            val requirementId = "battery_attribution_every_runtime_row"
            val failed = fieldProof.getJSONObject("requirements_by_id")
                .getJSONObject(requirementId)
                .put("status", "fail")
                .put("blockers", JSONArray().put("hidden_after_pipeline"))
            val requirements = fieldProof.getJSONArray("requirements")
            for (index in 0 until requirements.length()) {
                if (requirements.getJSONObject(index).getString("id") == requirementId) {
                    requirements.put(index, failed)
                }
            }
            summaryFile.writeText(summaryJson.toString(2))

            val auditRun = runCompletionAudit(
                outputDir,
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--verification-json", verification.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--install-evidence", installEvidence.absolutePath,
                "--strict"
            )

            assertEquals(auditRun.output, 1, auditRun.exitCode)
            val audit = JSONObject(auditRun.output)
            assertFalse(audit.getBoolean("overall_complete"))
            assertRequirementStatus(audit, "field_proof_validation", "fail")
            val evidence = requirementById(audit, "field_proof_validation").getJSONObject("evidence")
            val failedWatch = evidence.getJSONObject("failed_watches").getJSONObject("watch5")
            assertEquals("fail", failedWatch.getString("status"))
            assertEquals("pass", failedWatch.getString("reported_status"))
            assertTrue(
                failedWatch.getJSONArray("shape_issues").join("\n").contains("reported_status_mismatch")
            )
            assertTrue(
                failedWatch.getJSONArray("shape_issues").join("\n").contains("failing_requirement_ids_mismatch")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditStaysIncompleteWithoutFieldProtocolEvidence() {
        val root = Files.createTempDirectory("agent-completion-audit-no-field-protocol").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val verification = writeVerification(root)
        val outputDir = File(root, "out")
        val installEvidence = writeInstallEvidence(root, File(outputDir, "manifest.json"))
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(pipeline.output, 0, pipeline.exitCode)
            val manifest = JSONObject(pipeline.output)
            assertFalse(manifest.getBoolean("completion_overall_complete"))
            assertTrue(
                manifest.getJSONArray("completion_unverified_requirements")
                    .join("\n")
                    .contains("field_protocol")
            )
            val audit = JSONObject(File(outputDir, "completion_audit.json").readText())
            assertRequirementStatus(audit, "field_protocol", "unverified")
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditStaysIncompleteWithoutFinalInstallEvidence() {
        val root = Files.createTempDirectory("agent-completion-audit-unverified").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val verification = writeVerification(root)
        val outputDir = File(root, "out")
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(pipeline.output, 0, pipeline.exitCode)
            val manifest = JSONObject(pipeline.output)
            assertFalse(manifest.getBoolean("completion_overall_complete"))
            assertTrue(
                manifest.getJSONArray("completion_unverified_requirements")
                    .join("\n")
                    .contains("final_install_validation")
            )

            val strictAudit = runCompletionAudit(outputDir, "--strict")
            assertEquals(strictAudit.output, 1, strictAudit.exitCode)
            val audit = JSONObject(strictAudit.output)
            assertFalse(audit.getBoolean("overall_complete"))
            assertRequirementStatus(audit, "final_install_validation", "unverified")
            assertRequirementStatus(audit, "tests_and_build", "unverified")
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditDistinguishesPresentFamiliesFromFailedWatchReadiness() {
        val root = Files.createTempDirectory("agent-completion-audit-family-present-watch-failed").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val verification = writeVerification(root)
        val fieldProtocol = writeFieldProtocol(root)
        val outputDir = File(root, "out")
        val installEvidence = writeInstallEvidence(root, File(outputDir, "manifest.json"))
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(pipeline.output, 0, pipeline.exitCode)
            val matrixFile = File(outputDir, "multi_watch_readiness.json")
            val matrix = JSONObject(matrixFile.readText())
                .put("overall_ready", false)
                .put("missing_required_families", JSONArray())
                .put("failed_watches", JSONArray().put("watch5"))
            matrixFile.writeText(matrix.toString())

            val auditRun = runCompletionAudit(
                outputDir,
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--verification-json", verification.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--install-evidence", installEvidence.absolutePath,
                "--strict"
            )

            assertEquals(auditRun.output, 1, auditRun.exitCode)
            val audit = JSONObject(auditRun.output)
            val requirement = requirementById(audit, "required_watch_families")
            assertEquals("fail", requirement.getString("status"))
            assertTrue(requirement.getString("detail").contains("per-watch readiness is incomplete"))
            val evidence = requirement.getJSONObject("evidence")
            assertTrue(evidence.getBoolean("family_coverage_complete"))
            assertFalse(evidence.getBoolean("watch_readiness_complete"))
            assertEquals(0, evidence.getJSONArray("missing_required_families").length())
            assertTrue(evidence.getJSONArray("failed_watches").join("\n").contains("watch5"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditStaysIncompleteWhenInstallEvidenceMissesRequiredFamily() {
        val root = Files.createTempDirectory("agent-completion-audit-missing-install-family").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val verification = writeVerification(root)
        val fieldProtocol = writeFieldProtocol(root)
        val outputDir = File(root, "out")
        val installEvidence = writeInstallEvidence(root, File(outputDir, "manifest.json"))
        val installJson = JSONObject(installEvidence.readText())
        val remainingDevices = JSONArray()
        for (index in 0 until installJson.getJSONArray("devices").length()) {
            val device = installJson.getJSONArray("devices").getJSONObject(index)
            if (device.getString("family") != "pixel_watch") {
                remainingDevices.put(device)
            }
        }
        installJson.put("devices", remainingDevices)
        installEvidence.writeText(installJson.toString())
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(pipeline.output, 0, pipeline.exitCode)
            val audit = JSONObject(File(outputDir, "completion_audit.json").readText())
            assertRequirementStatus(audit, "final_install_validation", "unverified")
            val requirement = requirementById(audit, "final_install_validation")
            assertTrue(
                requirement.getJSONObject("evidence")
                    .getJSONArray("missing_families")
                    .join("\n")
                    .contains("pixel_watch")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditRejectsInstallEvidenceFromDifferentPipelineManifest() {
        val root = Files.createTempDirectory("agent-completion-audit-wrong-manifest").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val verification = writeVerification(root)
        val wrongManifest = writePipelineManifest(root, "wrong-pipeline-manifest.json")
        val installEvidence = writeInstallEvidence(root, wrongManifest)
        val outputDir = File(root, "out")
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(pipeline.output, 0, pipeline.exitCode)
            val manifest = JSONObject(pipeline.output)
            assertFalse(manifest.getBoolean("completion_overall_complete"))
            assertTrue(
                manifest.getJSONArray("completion_failed_requirements")
                    .join("\n")
                    .contains("final_install_validation")
            )
            val audit = JSONObject(File(outputDir, "completion_audit.json").readText())
            assertTrue(audit.toString().contains("path_mismatch"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditRejectsMachineSourceWithoutBackingProbeFacts() {
        val root = Files.createTempDirectory("agent-completion-audit-unbacked-machine-source").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val verification = writeVerification(root)
        val outputDir = File(root, "out")
        val installEvidence = writeInstallEvidence(root, File(outputDir, "manifest.json"), includeProbeFacts = false)
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(pipeline.output, 0, pipeline.exitCode)
            val audit = JSONObject(File(outputDir, "completion_audit.json").readText())
            assertRequirementStatus(audit, "final_install_validation", "fail")
            assertTrue(audit.toString().contains("installed_adb_probe_missing"))
            assertTrue(audit.toString().contains("mic_unsilenced_adb_probe_missing"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditRejectsDrivePayloadProbeWithoutCommandFileDiagnostics() {
        val root = Files.createTempDirectory("agent-completion-audit-shallow-drive-payload").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val verification = writeVerification(root)
        val outputDir = File(root, "out")
        val installEvidence = writeInstallEvidence(root, File(outputDir, "manifest.json"))
        val evidence = JSONObject(installEvidence.readText())
        evidence.getJSONArray("devices").getJSONObject(0)
            .getJSONObject("adb_probe")
            .remove("agent_drive_payload_diagnostics")
        installEvidence.writeText(evidence.toString())
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(pipeline.output, 0, pipeline.exitCode)
            val audit = JSONObject(File(outputDir, "completion_audit.json").readText())
            assertRequirementStatus(audit, "final_install_validation", "fail")
            assertTrue(audit.toString().contains("agent_drive_payload_verified_adb_probe_missing"))
            val blockers = requirementById(audit, "final_install_validation")
                .getJSONObject("evidence")
                .getJSONObject("failed_device_check_blockers")
                .getJSONObject("pixel_watch")
                .getJSONArray("agent_drive_payload_verified")
                .join("\n")
            assertTrue(blockers, blockers.contains("agent_drive_payload_diagnostics_missing"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditSurfacesAdbUnreachableFromInstallEvidence() {
        val root = Files.createTempDirectory("agent-completion-audit-adb-unreachable").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val verification = writeVerification(root)
        val outputDir = File(root, "out")
        val installEvidence = writeInstallEvidence(root, File(outputDir, "manifest.json"))
        markAdbUnreachable(installEvidence, "watch5")
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(pipeline.output, 0, pipeline.exitCode)
            val audit = JSONObject(File(outputDir, "completion_audit.json").readText())
            assertRequirementStatus(audit, "final_install_validation", "fail")
            val failedChecks = requirementById(audit, "final_install_validation")
                .getJSONObject("evidence")
                .getJSONObject("failed_device_checks")
            assertTrue(failedChecks.getJSONArray("samsung_watch5_pro").join("\n").contains("adb_unreachable"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditCarriesAdbConnectDiagnosticsAsProofBlockers() {
        val root = Files.createTempDirectory("agent-completion-audit-adb-connect-diagnostics").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val verification = writeVerification(root)
        val outputDir = File(root, "out")
        val installEvidence = writeInstallEvidence(root, File(outputDir, "manifest.json"))
        markAdbConnectFailed(installEvidence, "watch5")
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(pipeline.output, 0, pipeline.exitCode)
            val audit = JSONObject(File(outputDir, "completion_audit.json").readText())
            assertRequirementStatus(audit, "final_install_validation", "fail")
            val requirement = requirementById(audit, "final_install_validation")
            val failedChecks = requirement
                .getJSONObject("evidence")
                .getJSONObject("failed_device_checks")
                .getJSONArray("samsung_watch5_pro")
            assertTrue(failedChecks.join("\n").contains("adb_connect_failed"))
            val blockers = requirement
                .getJSONObject("evidence")
                .getJSONObject("failed_device_check_blockers")
                .getJSONObject("samsung_watch5_pro")
                .getJSONArray("adb_connect_failed")
            assertTrue(blockers.join("\n").contains("adb_connect_failure_kind:connection_refused"))
            assertTrue(blockers.join("\n").contains("adb_connect_recovery_action:re_enable_wireless_debugging_or_use_current_connect_port"))
            assertTrue(blockers.join("\n").contains("adb_connect_host:192.0.2.20"))
            assertTrue(blockers.join("\n").contains("adb_connect_port:33265"))
            assertTrue(blockers.join("\n").contains("adb_connect_port_open:false"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditCarriesHrvChargingDeferralAsProofBlockers() {
        val root = Files.createTempDirectory("agent-completion-audit-hrv-charging-deferral").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val verification = writeVerification(root)
        val outputDir = File(root, "out")
        val installEvidence = writeInstallEvidence(root, File(outputDir, "manifest.json"))
        val evidence = JSONObject(installEvidence.readText())
        val devices = evidence.getJSONArray("devices")
        for (index in 0 until devices.length()) {
            val device = devices.getJSONObject(index)
            if (device.getString("family") == "samsung_watch5_pro") {
                device.put("hrv_verified", false)
                device.remove("hrv_verified_source")
                device.getJSONObject("adb_probe")
                    .put("health_readable", true)
                    .put("hrv_verified", false)
                    .put("hrv_deferred_by_charging_mic_only", true)
                    .put("hrv_required_runtime_condition", "off_charger_on_wrist_non_mic_sensors_enabled")
                    .put(
                        "hrv_blockers",
                        JSONArray()
                            .put("accepted_rmssd_missing")
                            .put("hrv_deferred_by_charging_mic_only")
                    )
                break
            }
        }
        installEvidence.writeText(evidence.toString())
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(pipeline.output, 0, pipeline.exitCode)
            val audit = JSONObject(File(outputDir, "completion_audit.json").readText())
            val blockers = requirementById(audit, "final_install_validation")
                .getJSONObject("evidence")
                .getJSONObject("failed_device_check_blockers")
                .getJSONObject("samsung_watch5_pro")
                .getJSONArray("hrv_verified")
                .join("\n")
            assertTrue(blockers, blockers.contains("accepted_rmssd_missing"))
            assertTrue(blockers, blockers.contains("hrv_deferred_by_charging_mic_only"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditRejectsInstallEvidenceWithoutMicDumpsysProbeDetails() {
        val root = Files.createTempDirectory("agent-completion-audit-no-mic-dumpsys").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val verification = writeVerification(root)
        val outputDir = File(root, "out")
        val installEvidence = writeInstallEvidence(
            root,
            File(outputDir, "manifest.json"),
            includeMicDumpsysDetails = false
        )
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(pipeline.output, 0, pipeline.exitCode)
            val audit = JSONObject(File(outputDir, "completion_audit.json").readText())
            assertRequirementStatus(audit, "final_install_validation", "fail")
            assertTrue(audit.toString().contains("mic_unsilenced_adb_probe_missing"))
        } finally {
            root.deleteRecursively()
        }
    }


    @Test
    fun completionAuditRejectsInstallEvidenceWithoutWatchfacePackageProof() {
        val root = Files.createTempDirectory("agent-completion-audit-no-face-package").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val verification = writeVerification(root)
        val outputDir = File(root, "out")
        val installEvidence = writeInstallEvidence(root, File(outputDir, "manifest.json"), includeWatchfacePackage = false)
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(pipeline.output, 0, pipeline.exitCode)
            val manifest = JSONObject(pipeline.output)
            assertFalse(manifest.getBoolean("completion_overall_complete"))
            val audit = JSONObject(File(outputDir, "completion_audit.json").readText())
            assertRequirementStatus(audit, "final_install_validation", "fail")
            assertTrue(audit.toString().contains("watchface_package_installed"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditRejectsInstallEvidenceWithoutSelectedWatchfaceProbe() {
        val root = Files.createTempDirectory("agent-completion-audit-no-selected-wff").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val verification = writeVerification(root)
        val outputDir = File(root, "out")
        val installEvidence = writeInstallEvidence(
            root,
            File(outputDir, "manifest.json"),
            includeWatchfaceSelectedProbe = false
        )
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(pipeline.output, 0, pipeline.exitCode)
            val audit = JSONObject(File(outputDir, "completion_audit.json").readText())
            assertRequirementStatus(audit, "final_install_validation", "fail")
            assertTrue(audit.toString().contains("watchface_selected_adb_probe_missing"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditRejectsInstallEvidenceWithWrongRole() {
        val root = Files.createTempDirectory("agent-completion-audit-wrong-role").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val verification = writeVerification(root)
        val outputDir = File(root, "out")
        val installEvidence = writeInstallEvidence(root, File(outputDir, "manifest.json"), role = "hand_written_install_claim")
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(pipeline.output, 0, pipeline.exitCode)
            val manifest = JSONObject(pipeline.output)
            assertFalse(manifest.getBoolean("completion_overall_complete"))
            val audit = JSONObject(File(outputDir, "completion_audit.json").readText())
            assertRequirementStatus(audit, "final_install_validation", "fail")
            assertTrue(audit.toString().contains("role"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditRejectsInstallEvidenceWithoutSourceProvenance() {
        val root = Files.createTempDirectory("agent-completion-audit-no-source").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val verification = writeVerification(root)
        val outputDir = File(root, "out")
        val installEvidence = writeInstallEvidence(
            root,
            File(outputDir, "manifest.json"),
            includeSources = false
        )
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(pipeline.output, 0, pipeline.exitCode)
            val manifest = JSONObject(pipeline.output)
            assertFalse(manifest.getBoolean("completion_overall_complete"))
            val audit = JSONObject(File(outputDir, "completion_audit.json").readText())
            assertRequirementStatus(audit, "final_install_validation", "fail")
            assertTrue(audit.toString().contains("installed_source"))
            assertTrue(audit.toString().contains("hrv_verified_source"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditRejectsInstallEvidenceWithoutLiveAgentExecutorProbe() {
        val root = Files.createTempDirectory("agent-completion-audit-no-executor-probe").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val verification = writeVerification(root)
        val outputDir = File(root, "out")
        val installEvidence = writeInstallEvidence(
            root,
            File(outputDir, "manifest.json"),
            includeExecutorContractProbe = false
        )
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(pipeline.output, 0, pipeline.exitCode)
            val audit = JSONObject(File(outputDir, "completion_audit.json").readText())
            assertRequirementStatus(audit, "final_install_validation", "fail")
            assertTrue(audit.toString().contains("agent_executor_contract_verified_adb_probe_missing"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditRejectsInstallEvidenceWithoutLiveAgentExecutionDecisionDetails() {
        val root = Files.createTempDirectory("agent-completion-audit-no-executor-decision").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val verification = writeVerification(root)
        val outputDir = File(root, "out")
        val installEvidence = writeInstallEvidence(
            root,
            File(outputDir, "manifest.json"),
            includeExecutorDecisionDetails = false
        )
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(pipeline.output, 0, pipeline.exitCode)
            val audit = JSONObject(File(outputDir, "completion_audit.json").readText())
            assertRequirementStatus(audit, "final_install_validation", "fail")
            assertTrue(audit.toString().contains("agent_executor_contract_verified_adb_probe_missing"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditRejectsInstallEvidenceWithoutWatchfaceDecisionTraceProof() {
        val root = Files.createTempDirectory("agent-completion-audit-no-decision-trace").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val verification = writeVerification(root)
        val outputDir = File(root, "out")
        val installEvidence = writeInstallEvidence(
            root,
            File(outputDir, "manifest.json"),
            includeWatchfaceDecisionTraceProbe = false
        )
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(pipeline.output, 0, pipeline.exitCode)
            val audit = JSONObject(File(outputDir, "completion_audit.json").readText())
            assertRequirementStatus(audit, "final_install_validation", "fail")
            assertTrue(audit.toString().contains("watchface_decision_trace_verified"))
            assertTrue(audit.toString().contains("agent_executor_contract_verified_adb_probe_missing"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditRejectsInstallEvidenceWithoutLiveAgentDrivePayloadProbe() {
        val root = Files.createTempDirectory("agent-completion-audit-no-drive-payload-probe").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val verification = writeVerification(root)
        val outputDir = File(root, "out")
        val installEvidence = writeInstallEvidence(
            root,
            File(outputDir, "manifest.json"),
            includeDrivePayloadProbe = false
        )
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(pipeline.output, 0, pipeline.exitCode)
            val audit = JSONObject(File(outputDir, "completion_audit.json").readText())
            assertRequirementStatus(audit, "final_install_validation", "fail")
            assertTrue(audit.toString().contains("agent_drive_payload_verified_adb_probe_missing"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditRejectsInstallEvidenceWithoutLiveAgentWatchfacePlanProbe() {
        val root = Files.createTempDirectory("agent-completion-audit-no-watchface-plan-probe").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val verification = writeVerification(root)
        val outputDir = File(root, "out")
        val installEvidence = writeInstallEvidence(
            root,
            File(outputDir, "manifest.json"),
            includeWatchfacePlanProbe = false
        )
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(pipeline.output, 0, pipeline.exitCode)
            val audit = JSONObject(File(outputDir, "completion_audit.json").readText())
            assertRequirementStatus(audit, "final_install_validation", "fail")
            assertTrue(audit.toString().contains("agent_watchface_plan_verified_adb_probe_missing"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditRejectsInstallEvidenceWithoutLiveDriveBackgroundProbe() {
        val root = Files.createTempDirectory("agent-completion-audit-no-background-probe").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val verification = writeVerification(root)
        val outputDir = File(root, "out")
        val installEvidence = writeInstallEvidence(
            root,
            File(outputDir, "manifest.json"),
            includeDriveBackgroundProbe = false
        )
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(pipeline.output, 0, pipeline.exitCode)
            val audit = JSONObject(File(outputDir, "completion_audit.json").readText())
            assertRequirementStatus(audit, "final_install_validation", "fail")
            assertTrue(audit.toString().contains("agent_drive_background_verified_adb_probe_missing"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditRejectsInstallEvidenceWithoutDriveBackgroundProbeDetails() {
        val root = Files.createTempDirectory("agent-completion-audit-no-background-details").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val verification = writeVerification(root)
        val outputDir = File(root, "out")
        val installEvidence = writeInstallEvidence(
            root,
            File(outputDir, "manifest.json"),
            includeDriveBackgroundDetails = false
        )
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(pipeline.output, 0, pipeline.exitCode)
            val audit = JSONObject(File(outputDir, "completion_audit.json").readText())
            assertRequirementStatus(audit, "final_install_validation", "fail")
            assertTrue(audit.toString().contains("agent_drive_background_verified_adb_probe_missing"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditRejectsMissingAgentControlPlaneEvidence() {
        val root = Files.createTempDirectory("agent-completion-audit-no-control-plane").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(
            root,
            "watch5",
            summary(model = "SM-R920", samsung = true).apply {
                remove("agent_face_control_plane")
            }
        )
        val verification = writeVerification(root)
        val outputDir = File(root, "out")
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(pipeline.output, 1, pipeline.exitCode)
            val audit = JSONObject(File(outputDir, "completion_audit.json").readText())
            assertRequirementStatus(audit, "item_5_drive_manifest", "fail")
            assertRequirementStatus(audit, "item_8_agent_feedback_loop", "fail")
            assertTrue(audit.toString().contains("missing_agent_face_control_plane"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditRejectsWatchfaceTraceWithoutDriveBackedAgentDecision() {
        val root = Files.createTempDirectory("agent-completion-audit-no-drive-trace").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(
            root,
            "watch5",
            summary(model = "SM-R920", samsung = true).apply {
                getJSONObject("watchface_decision_trace")
                    .put("payload_drive_backed_rows", 0)
                    .put("payload_expired_rows", 0)
            }
        )
        val verification = writeVerification(root)
        val outputDir = File(root, "out")
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(pipeline.output, 1, pipeline.exitCode)
            val audit = JSONObject(File(outputDir, "completion_audit.json").readText())
            assertRequirementStatus(audit, "item_8_agent_feedback_loop", "fail")
            assertTrue(audit.toString().contains("watchface_decision_trace_contract_issues"))
            assertTrue(audit.toString().contains("missing_drive_backed_payload"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditRejectsMissingIntelligenceDashboardArtifact() {
        val root = Files.createTempDirectory("agent-completion-audit-no-dashboard").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val verification = writeVerification(root)
        val outputDir = File(root, "out")
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )
            assertEquals(pipeline.output, 0, pipeline.exitCode)

            assertTrue(File(outputDir, "agent_intelligence_dashboard.json").delete())
            val auditRun = runCompletionAudit(outputDir)

            assertEquals(auditRun.output, 0, auditRun.exitCode)
            val audit = JSONObject(auditRun.output)
            assertRequirementStatus(audit, "pipeline_artifacts", "fail")
            assertRequirementStatus(audit, "agent_intelligence_dashboard", "fail")
            assertTrue(audit.toString().contains("agent_intelligence_dashboard"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditRejectsDashboardWithoutSkillPack() {
        val root = Files.createTempDirectory("agent-completion-audit-dashboard-no-skill-pack").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val verification = writeVerification(root)
        val outputDir = File(root, "out")
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )
            assertEquals(pipeline.output, 0, pipeline.exitCode)

            val dashboardFile = File(outputDir, "agent_intelligence_dashboard.json")
            val dashboard = JSONObject(dashboardFile.readText())
            dashboard.remove("agent_skill_pack")
            dashboardFile.writeText(dashboard.toString(2))

            val auditRun = runCompletionAudit(outputDir)

            assertEquals(auditRun.output, 0, auditRun.exitCode)
            val audit = JSONObject(auditRun.output)
            assertRequirementStatus(audit, "agent_intelligence_dashboard", "fail")
            assertTrue(audit.toString().contains("agent_skill_pack"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditRejectsMissingBatterySimulationArtifact() {
        val root = Files.createTempDirectory("agent-completion-audit-no-battery-sim").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val verification = writeVerification(root)
        val outputDir = File(root, "out")
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )
            assertEquals(pipeline.output, 0, pipeline.exitCode)

            assertTrue(File(outputDir, "agent_battery_simulation.json").delete())
            val auditRun = runCompletionAudit(outputDir)

            assertEquals(auditRun.output, 0, auditRun.exitCode)
            val audit = JSONObject(auditRun.output)
            assertRequirementStatus(audit, "pipeline_artifacts", "fail")
            assertRequirementStatus(audit, "item_3_adaptive_battery", "fail")
            assertTrue(audit.toString().contains("agent_battery_simulation"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditRejectsStaleVerificationRepoState() {
        val root = Files.createTempDirectory("agent-completion-audit-stale-verification").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val verification = writeVerification(root, gitHead = "0000000000000000000000000000000000000000")
        val outputDir = File(root, "out")
        val installEvidence = writeInstallEvidence(root, File(outputDir, "manifest.json"))
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(pipeline.output, 0, pipeline.exitCode)
            val manifest = JSONObject(pipeline.output)
            assertFalse(manifest.getBoolean("completion_overall_complete"))
            assertTrue(
                manifest.getJSONArray("completion_failed_requirements")
                    .join("\n")
                    .contains("tests_and_build")
            )
            val audit = JSONObject(File(outputDir, "completion_audit.json").readText())
            assertRequirementStatus(audit, "tests_and_build", "fail")
            assertTrue(audit.toString().contains("mismatched_repo_states"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditRejectsStaleVerificationWorktreeFingerprint() {
        val root = Files.createTempDirectory("agent-completion-audit-stale-fingerprint").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val verification = writeVerification(root)
        val verificationJson = JSONObject(verification.readText())
        verificationJson.getJSONObject("repo_state")
            .put("worktree_fingerprint", "bad-fingerprint")
        verification.writeText(verificationJson.toString())
        val outputDir = File(root, "out")
        val installEvidence = writeInstallEvidence(root, File(outputDir, "manifest.json"))
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(pipeline.output, 0, pipeline.exitCode)
            val audit = JSONObject(File(outputDir, "completion_audit.json").readText())
            assertRequirementStatus(audit, "tests_and_build", "fail")
            assertTrue(audit.toString().contains("current_worktree_fingerprint"))
            assertTrue(audit.toString().contains("bad-fingerprint"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditRejectsHandoffWithoutAgentDecisionBrief() {
        val root = Files.createTempDirectory("agent-completion-audit-no-decision-brief").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val verification = writeVerification(root)
        val outputDir = File(root, "out")
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )
            assertEquals(pipeline.output, 0, pipeline.exitCode)

            val handoffFile = File(outputDir, "agent_handoff.json")
            val handoff = JSONObject(handoffFile.readText())
            handoff.remove("agent_decision_brief")
            handoffFile.writeText(handoff.toString())

            val auditRun = runCompletionAudit(outputDir)

            assertEquals(auditRun.output, 0, auditRun.exitCode)
            val audit = JSONObject(auditRun.output)
            assertRequirementStatus(audit, "item_8_agent_feedback_loop", "fail")
            assertTrue(audit.toString().contains("agent_decision_brief_ok"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditRejectsWeakDecisionBriefDriveGuidance() {
        val root = Files.createTempDirectory("agent-completion-audit-weak-drive-guidance").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val verification = writeVerification(root)
        val outputDir = File(root, "out")
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )
            assertEquals(pipeline.output, 0, pipeline.exitCode)

            val handoffFile = File(outputDir, "agent_handoff.json")
            val handoff = JSONObject(handoffFile.readText())
            val guidance = handoff.getJSONObject("agent_decision_brief")
                .getJSONObject("drive_payload_guidance")
            guidance.put("control_plane", "local_app")
            guidance.remove("required_payload_fields")
            handoffFile.writeText(handoff.toString())

            val auditRun = runCompletionAudit(outputDir)

            assertEquals(auditRun.output, 0, auditRun.exitCode)
            val audit = JSONObject(auditRun.output)
            assertRequirementStatus(audit, "item_8_agent_feedback_loop", "fail")
            assertTrue(audit.toString().contains("brief_drive_guidance_ok"))
            assertTrue(audit.toString().contains("missing_brief_payload_fields"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditRejectsHandoffWithoutRegularPlanningCycle() {
        val root = Files.createTempDirectory("agent-completion-audit-no-regular-cycle").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val verification = writeVerification(root)
        val outputDir = File(root, "out")
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )
            assertEquals(pipeline.output, 0, pipeline.exitCode)

            val handoffFile = File(outputDir, "agent_handoff.json")
            val handoff = JSONObject(handoffFile.readText())
            handoff.remove("agent_regular_planning_cycle")
            handoff.getJSONObject("agent_decision_brief").remove("regular_planning_cycle")
            handoffFile.writeText(handoff.toString())

            val auditRun = runCompletionAudit(outputDir)

            assertEquals(auditRun.output, 0, auditRun.exitCode)
            val audit = JSONObject(auditRun.output)
            assertRequirementStatus(audit, "item_8_agent_feedback_loop", "fail")
            assertTrue(audit.toString().contains("handoff_regular_planning_cycle"))
            assertTrue(audit.toString().contains("brief_regular_planning_cycle"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditRejectsHandoffWithoutAuthorityPack() {
        val root = Files.createTempDirectory("agent-completion-audit-no-authority-pack").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val verification = writeVerification(root)
        val outputDir = File(root, "out")
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )
            assertEquals(pipeline.output, 0, pipeline.exitCode)

            val handoffFile = File(outputDir, "agent_handoff.json")
            val handoff = JSONObject(handoffFile.readText())
            handoff.remove("agent_decision_authority_pack")
            handoffFile.writeText(handoff.toString())

            val auditRun = runCompletionAudit(outputDir)

            assertEquals(auditRun.output, 0, auditRun.exitCode)
            val audit = JSONObject(auditRun.output)
            assertRequirementStatus(audit, "item_8_agent_feedback_loop", "fail")
            assertTrue(audit.toString().contains("handoff_authority_pack"))
            assertTrue(audit.toString().contains("agent_decision_authority_pack"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditRejectsHandoffWithoutSkillPack() {
        val root = Files.createTempDirectory("agent-completion-audit-no-skill-pack").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val verification = writeVerification(root)
        val outputDir = File(root, "out")
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )
            assertEquals(pipeline.output, 0, pipeline.exitCode)

            val handoffFile = File(outputDir, "agent_handoff.json")
            val handoff = JSONObject(handoffFile.readText())
            handoff.remove("agent_skill_pack")
            handoffFile.writeText(handoff.toString())

            val auditRun = runCompletionAudit(outputDir)

            assertEquals(auditRun.output, 0, auditRun.exitCode)
            val audit = JSONObject(auditRun.output)
            assertRequirementStatus(audit, "item_8_agent_feedback_loop", "fail")
            assertTrue(audit.toString().contains("handoff_skill_pack"))
            assertTrue(audit.toString().contains("agent_skill_pack"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun completionAuditRejectsHandoffMissingCanonicalDirectiveGuidance() {
        val root = Files.createTempDirectory("agent-completion-audit-directive-guidance").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val verification = writeVerification(root)
        val outputDir = File(root, "out")
        try {
            val pipeline = runPipeline(
                "--summary-json",
                "--strict",
                "--require-family", "pixel_watch",
                "--require-family", "samsung_watch5_pro",
                "--primary", "watch5",
                "--verification-json", verification.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}"
            )
            assertEquals(pipeline.output, 0, pipeline.exitCode)

            val handoffFile = File(outputDir, "agent_handoff.json")
            val handoff = JSONObject(handoffFile.readText())
            handoff.getJSONObject("output_contract")
                .getJSONObject("standing_directives")
                .remove("required_feedback_keys")
            handoff.getJSONObject("agent_decision_brief")
                .getJSONObject("drive_payload_guidance")
                .getJSONObject("standing_directives")
                .getJSONObject("required_signals_by_name")
                .put("battery_16h", JSONArray().put("observed_drain_percent_per_hour"))
            handoffFile.writeText(handoff.toString())

            val auditRun = runCompletionAudit(outputDir)

            assertEquals(auditRun.output, 0, auditRun.exitCode)
            val audit = JSONObject(auditRun.output)
            assertRequirementStatus(audit, "item_8_agent_feedback_loop", "fail")
            assertTrue(audit.toString().contains("handoff_standing_directives"))
            assertTrue(audit.toString().contains("brief_standing_directives"))
            assertTrue(audit.toString().contains("directive-battery-16h"))
            assertTrue(audit.toString().contains("adaptive_battery_plan"))
        } finally {
            root.deleteRecursively()
        }
    }

    private fun runPipeline(vararg args: String): RunResult {
        val argList = args.toMutableList()
        val outputDir = valueAfter(argList, "--output-dir")?.let(::File)
        val installEvidence = valueAfter(argList, "--install-evidence")?.let(::File)
        val expectedManifest = outputDir?.let { File(it, "manifest.json") }
        if (
            outputDir != null &&
            expectedManifest != null &&
            installEvidence != null &&
            installEvidenceReferencesManifest(installEvidence, expectedManifest)
        ) {
            val pipeline = runPipelineProcess(withoutOptionPair(argList, "--install-evidence"))
            if (expectedManifest.isFile) {
                pinInstallEvidenceToManifest(installEvidence, expectedManifest)
                val auditArgs = completionAuditArgs(argList)
                val auditRun = runCompletionAudit(outputDir, *auditArgs.toTypedArray())
                assertEquals(auditRun.output, 0, auditRun.exitCode)
                val audit = JSONObject(auditRun.output)
                File(outputDir, "completion_audit.json").writeText(audit.toString())
                val manifest = JSONObject(pipeline.output)
                manifest.put("completion_overall_complete", audit.getBoolean("overall_complete"))
                manifest.put("completion_failed_requirements", audit.getJSONArray("failed_requirements"))
                manifest.put("completion_unverified_requirements", audit.getJSONArray("unverified_requirements"))
                val exitCode = if (argList.contains("--strict") && !manifest.getBoolean("overall_ready")) 1 else 0
                return RunResult(exitCode = exitCode, output = manifest.toString())
            }
            return pipeline
        }
        return runPipelineProcess(argList)
    }

    private fun runPipelineProcess(args: List<String>): RunResult {
        val script = File("../skills/clawhark-watch/scripts/agent_export_pipeline.py").absoluteFile
        return runProcess(
            description = "Agent export pipeline",
            timeoutSeconds = 10,
            command = listOf("python3", script.path) + args
        )
    }

    private fun completionAuditArgs(args: List<String>): List<String> {
        val auditArgs = mutableListOf<String>()
        optionValues(args, "--require-family").forEach {
            auditArgs.add("--require-family")
            auditArgs.add(it)
        }
        optionValues(args, "--verification-json").forEach {
            auditArgs.add("--verification-json")
            auditArgs.add(it)
        }
        valueAfter(args, "--field-protocol")?.let {
            auditArgs.add("--field-protocol")
            auditArgs.add(it)
        }
        valueAfter(args, "--install-evidence")?.let {
            auditArgs.add("--install-evidence")
            auditArgs.add(it)
        }
        return auditArgs
    }

    private fun withoutOptionPair(args: List<String>, option: String): List<String> {
        val cleaned = mutableListOf<String>()
        var index = 0
        while (index < args.size) {
            if (args[index] == option && index + 1 < args.size) {
                index += 2
            } else {
                cleaned.add(args[index])
                index += 1
            }
        }
        return cleaned
    }

    private fun valueAfter(args: List<String>, option: String): String? {
        val index = args.indexOf(option)
        return if (index >= 0 && index + 1 < args.size) args[index + 1] else null
    }

    private fun optionValues(args: List<String>, option: String): List<String> {
        val values = mutableListOf<String>()
        var index = 0
        while (index < args.size - 1) {
            if (args[index] == option) {
                values.add(args[index + 1])
                index += 2
            } else {
                index += 1
            }
        }
        return values
    }

    private fun installEvidenceReferencesManifest(installEvidence: File, manifest: File): Boolean {
        if (!installEvidence.isFile) {
            return false
        }
        return JSONObject(installEvidence.readText()).optString("pipeline_manifest") == manifest.absolutePath
    }

    private fun pinInstallEvidenceToManifest(installEvidence: File, manifest: File) {
        val manifestSha = sha256(manifest)
        val evidence = JSONObject(installEvidence.readText())
        evidence.put("pipeline_manifest_sha256", manifestSha)
        val devices = evidence.optJSONArray("devices") ?: JSONArray()
        for (index in 0 until devices.length()) {
            val device = devices.getJSONObject(index)
            if (device.optString("post_install_pipeline_manifest") == manifest.absolutePath) {
                device.put("post_install_pipeline_manifest_sha256", manifestSha)
            }
        }
        installEvidence.writeText(evidence.toString())
    }

    private fun markAdbUnreachable(installEvidence: File, label: String) {
        val evidence = JSONObject(installEvidence.readText())
        val devices = evidence.getJSONArray("devices")
        for (index in 0 until devices.length()) {
            val device = devices.getJSONObject(index)
            if (device.optString("label") == label) {
                device.getJSONObject("adb_probe")
                    .put("adb_reachable", false)
                    .put("probe_error", "adb_unreachable")
            }
        }
        installEvidence.writeText(evidence.toString())
    }

    private fun markAdbConnectFailed(installEvidence: File, label: String) {
        val evidence = JSONObject(installEvidence.readText())
        val devices = evidence.getJSONArray("devices")
        for (index in 0 until devices.length()) {
            val device = devices.getJSONObject(index)
            if (device.optString("label") == label) {
                device.getJSONObject("adb_probe")
                    .put("adb_reachable", false)
                    .put("probe_error", "adb_connect_failed")
                    .put("adb_connect_failure_kind", "connection_refused")
                    .put("adb_connect_recovery_action", "re_enable_wireless_debugging_or_use_current_connect_port")
                    .put("adb_connect_host", "192.0.2.20")
                    .put("adb_connect_port", 33265)
                    .put("adb_connect_port_open", false)
            }
        }
        installEvidence.writeText(evidence.toString())
    }

    private fun runCompletionAudit(outputDir: File, vararg args: String): RunResult {
        val script = File("../skills/clawhark-watch/scripts/agent_completion_audit.py").absoluteFile
        return runProcess(
            description = "Agent completion audit",
            timeoutSeconds = 10,
            command = listOf("python3", script.path, outputDir.absolutePath) + args.toList()
        )
    }

    private fun writeSummary(root: File, name: String, summary: JSONObject): File {
        val file = File(root, "$name.summary.json")
        file.writeText(summary.toString())
        return file
    }

    private fun writeVerification(root: File, gitHead: String = currentRepoState().getString("git_head")): File {
        val file = File(root, "verification.json")
        file.writeText(
            JSONObject()
                .put("schema_version", 1)
                .put("role", "clawhark_command_evidence")
                .put("preset", "final-local-gate")
                .put("repo_root", File("..").canonicalFile.absolutePath)
                .put("repo_state", repoState(gitHead))
                .put("all_passed", true)
                .put("commands", finalGateCommands())
                .toString()
        )
        return file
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

    private fun repoState(gitHead: String): JSONObject {
        return currentRepoState().put("git_head", gitHead)
    }

    private fun currentRepoState(): JSONObject {
        val script = """
            import json
            import sys
            from pathlib import Path
            sys.path.insert(0, str(Path('skills/clawhark-watch/scripts').resolve()))
            import agent_command_evidence
            print(json.dumps(agent_command_evidence.repo_state(Path.cwd())))
        """.trimIndent()
        val run = runProcess(
            description = "repo state probe",
            timeoutSeconds = 10,
            command = listOf("python3", "-c", script)
        )
        assertEquals(run.output, 0, run.exitCode)
        return JSONObject(run.output)
    }

    private fun runProcess(
        description: String,
        timeoutSeconds: Long,
        command: List<String>
    ): RunResult {
        val outputFile = Files.createTempFile("agent-completion-audit", ".txt").toFile()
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

    private fun writeInstallEvidence(
        root: File,
        manifest: File,
        includeWatchfacePackage: Boolean = true,
        role: String = "clawhark_final_install_evidence",
        includeSources: Boolean = true,
        includeProbeFacts: Boolean = true,
        includeExecutorContractProbe: Boolean = true,
        includeDrivePayloadProbe: Boolean = true,
        includeWatchfacePlanProbe: Boolean = true,
        includeDriveBackgroundProbe: Boolean = true,
        includeDriveBackgroundDetails: Boolean = true,
        includeMicDumpsysDetails: Boolean = true,
        includeWatchfaceSelectedProbe: Boolean = true,
        includeExecutorDecisionDetails: Boolean = true,
        includeWatchfaceDecisionTraceProbe: Boolean = true
    ): File {
        val file = File(root, "install-evidence.json")
        val manifestSha = if (manifest.isFile) sha256(manifest) else null
        file.writeText(
            JSONObject()
                .put("schema_version", 1)
                .put("role", role)
                .put("app_package", "ai.etti.clawhark")
                .put("watchface_package", "ai.etti.clawhark.face")
                .put("pipeline_manifest", manifest.absolutePath)
                .apply {
                    if (manifestSha != null) {
                        put("pipeline_manifest_sha256", manifestSha)
                    }
                }
                .put("pipeline_overall_ready", true)
                .put(
                    "devices",
                    JSONArray()
                        .put(
                            installDevice(
                                "pixel_watch",
                                "pixel",
                                includeWatchfacePackage,
                                hrv = false,
                                manifest,
                                includeSources,
                                includeProbeFacts,
                                includeExecutorContractProbe,
                                includeDrivePayloadProbe,
                                includeWatchfacePlanProbe,
                                includeDriveBackgroundProbe,
                                includeDriveBackgroundDetails,
                                includeMicDumpsysDetails,
                                includeWatchfaceSelectedProbe,
                                includeExecutorDecisionDetails,
                                includeWatchfaceDecisionTraceProbe,
                                manifestSha
                            )
                        )
                        .put(
                            installDevice(
                                "samsung_watch5_pro",
                                "watch5",
                                includeWatchfacePackage,
                                hrv = true,
                                manifest,
                                includeSources,
                                includeProbeFacts,
                                includeExecutorContractProbe,
                                includeDrivePayloadProbe,
                                includeWatchfacePlanProbe,
                                includeDriveBackgroundProbe,
                                includeDriveBackgroundDetails,
                                includeMicDumpsysDetails,
                                includeWatchfaceSelectedProbe,
                                includeExecutorDecisionDetails,
                                includeWatchfaceDecisionTraceProbe,
                                manifestSha
                            )
                        )
                )
                .toString()
        )
        return file
    }

    private fun installDevice(
        family: String,
        label: String,
        includeWatchfacePackage: Boolean,
        hrv: Boolean,
        manifest: File,
        includeSources: Boolean,
        includeProbeFacts: Boolean,
        includeExecutorContractProbe: Boolean,
        includeDrivePayloadProbe: Boolean,
        includeWatchfacePlanProbe: Boolean,
        includeDriveBackgroundProbe: Boolean,
        includeDriveBackgroundDetails: Boolean,
        includeMicDumpsysDetails: Boolean,
        includeWatchfaceSelectedProbe: Boolean,
        includeExecutorDecisionDetails: Boolean,
        includeWatchfaceDecisionTraceProbe: Boolean,
        manifestSha: String?
    ): JSONObject {
        val device = JSONObject()
            .put("family", family)
            .put("label", label)
            .put("installed", true)
            .put("watchface_package_installed", includeWatchfacePackage)
            .put("package_versions_current", true)
            .put("watchface_selected", true)
            .put("tested", true)
            .put("mic_unsilenced", true)
            .put("drive_upload_verified", true)
            .put("watchface_opens_clawhark", true)
            .put("agent_executor_contract_verified", true)
            .put("watchface_decision_trace_verified", includeWatchfaceDecisionTraceProbe)
            .put("agent_drive_payload_verified", true)
            .put("agent_watchface_plan_verified", true)
            .put("agent_drive_background_verified", true)
            .put("rotation_locked", true)
            .put("post_install_pipeline_manifest", manifest.absolutePath)
            .apply {
                if (manifestSha != null) {
                    put("post_install_pipeline_manifest_sha256", manifestSha)
                }
            }
            .put("post_install_pipeline_overall_ready", true)
        if (hrv) {
            device.put("hrv_verified", true)
        }
        if (includeSources) {
            addInstallSources(device, includeWatchfacePackage, hrv)
        }
        if (includeProbeFacts) {
            addAdbProbeFacts(
                device,
                includeWatchfacePackage,
                hrv,
                includeExecutorContractProbe,
                includeDrivePayloadProbe,
                includeWatchfacePlanProbe,
                includeDriveBackgroundProbe,
                includeDriveBackgroundDetails,
                includeMicDumpsysDetails,
                includeWatchfaceSelectedProbe,
                includeExecutorDecisionDetails,
                includeWatchfaceDecisionTraceProbe
            )
        }
        return device
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun addInstallSources(device: JSONObject, includeWatchfacePackage: Boolean, hrv: Boolean) {
        listOf(
            "installed",
            "package_versions_current",
            "watchface_selected",
            "mic_unsilenced",
            "watchface_opens_clawhark",
            "agent_executor_contract_verified",
            "watchface_decision_trace_verified",
            "agent_drive_payload_verified",
            "agent_watchface_plan_verified",
            "agent_drive_background_verified",
            "rotation_locked"
        ).forEach { device.put("${it}_source", "adb_probe") }
        listOf(
            "tested",
            "drive_upload_verified"
        ).forEach { device.put("${it}_source", "post_install_pipeline_matrix") }
        if (includeWatchfacePackage) {
            device.put("watchface_package_installed_source", "adb_probe")
        }
        if (hrv) {
            device.put("hrv_verified_source", "post_install_pipeline_matrix")
        }
    }

    private fun addAdbProbeFacts(
        device: JSONObject,
        includeWatchfacePackage: Boolean,
        hrv: Boolean,
        includeExecutorContractProbe: Boolean,
        includeDrivePayloadProbe: Boolean,
        includeWatchfacePlanProbe: Boolean,
        includeDriveBackgroundProbe: Boolean,
        includeDriveBackgroundDetails: Boolean,
        includeMicDumpsysDetails: Boolean,
        includeWatchfaceSelectedProbe: Boolean,
        includeExecutorDecisionDetails: Boolean,
        includeWatchfaceDecisionTraceProbe: Boolean
    ) {
        val probe = JSONObject()
            .put("installed", true)
            .put("app_package_installed", true)
            .put("app_package_path_readable", true)
            .put("app_package_path_exact_package", true)
            .put("watchface_package_installed", includeWatchfacePackage)
            .put("watchface_package_path_readable", includeWatchfacePackage)
            .put("watchface_package_path_exact_package", includeWatchfacePackage)
            .put("package_versions_current", true)
            .put("app_package_version_readable", true)
            .put("watchface_package_version_readable", true)
            .put("app_version_current", true)
            .put("watchface_version_current", true)
            .put("app_watchface_version_aligned", true)
            .put("app_version_code", 27)
            .put("app_version_name", "1.4.0")
            .put("watchface_version_code", 27)
            .put("watchface_version_name", "1.4.0")
            .put("expected_app_version_code", 27)
            .put("expected_app_version_name", "1.4.0")
            .put("expected_watchface_version_code", 27)
            .put("expected_watchface_version_name", "1.4.0")
            .put("mic_unsilenced", true)
            .put("status_readable", true)
            .put("background_metadata_readable", includeDriveBackgroundProbe)
            .put("background_file_present", includeDriveBackgroundProbe)
            .put("watchface_opens_clawhark", true)
            .put("watchface_tap_activity_readable", true)
            .put("watchface_tap_activity_exact_package", true)
            .put("watchface_tap_activity_resumed_marker", true)
            .put("watchface_tap_activity_line_count", 1)
            .put("rotation_locked", true)
            .put("rotation_settings_readable", true)
            .put("rotation_accelerometer_disabled", true)
            .put("rotation_user_rotation_zero", true)
            .put("rotation_user_rotation_locked", true)
            .put("hrv_verified", hrv)
            .put("health_readable", hrv)
        if (includeWatchfaceSelectedProbe) {
            probe
                .put("watchface_selected", true)
                .put("watchface_selection_readable", true)
                .put("watchface_selection_kind", "clawhark_package")
                .put("watchface_selected_package", "ai.etti.clawhark.face")
        }
        if (includeExecutorContractProbe) {
            probe.put("agent_executor_contract_verified", true)
            if (includeExecutorDecisionDetails) {
                probe
                    .put("watch_executor_role", "DirectAgentExecutor")
                    .put("agent_execution_owner", "Agent")
                    .put("agent_execution_outcome", "ExecuteAgent")
                    .put("agent_execution_reason", "agent_primary_decision")
                    .put("agent_executed_mode", "focus")
                    .put("agent_execution_evidence_present", true)
                    .put("agent_execution_evidence_count", 3)
                if (includeWatchfaceDecisionTraceProbe) {
                    putWatchfaceDecisionTrace(probe)
                }
            }
        }
        if (includeDrivePayloadProbe) {
            probe
                .put("agent_drive_payload_verified", true)
                .put("agent_face_file_readable", true)
                .put("agent_drive_payload_blockers", JSONArray())
                .put("agent_drive_payload_diagnostics", drivePayloadProbeDiagnostics())
        }
        if (includeWatchfacePlanProbe) {
            probe
                .put("agent_watchface_plan_verified", true)
                .put("agent_watchface_plan_blockers", JSONArray())
                .put("agent_watchface_plan_diagnostics", watchfacePlanProbeDiagnostics())
        }
        if (includeDriveBackgroundProbe) {
            probe.put("agent_drive_background_verified", true)
        }
        if (includeDriveBackgroundDetails) {
            probe
                .put("agent_face_background_drive_file_name", "pineapple.png")
                .put("background_metadata_drive_file_name", "pineapple.png")
                .put("background_file_bytes", 64)
                .put("background_metadata_drive_size_bytes", 64)
                .put("background_metadata_drive_file_id_present", true)
                .put("background_metadata_drive_modified_time_present", true)
                .put("background_metadata_cached_at_ms", 90_000L)
                .put("background_file_matches_drive_size", true)
        }
        if (includeMicDumpsysDetails) {
            probe
                .put("mic_status_unsilenced", true)
                .put("mic_status_recording", true)
                .put("mic_status_audio_record_active", true)
                .put("mic_status_hardware_active", true)
                .put("mic_status_session_present", true)
                .put("mic_status_session_active", true)
                .put("mic_status_session_observable", true)
                .put("mic_status_audio_session_id", 123)
                .put("mic_audio_dumpsys_readable", true)
                .put("mic_audio_dumpsys_exact_package", true)
                .put("mic_audio_dumpsys_mic_source", true)
                .put("mic_audio_dumpsys_unsilenced", true)
                .put("mic_audio_dumpsys_verified", true)
        }
        device.put(
            "adb_probe",
            probe
        )
    }

    private fun drivePayloadProbeDiagnostics(): JSONObject {
        val sha = "a".repeat(64)
        return JSONObject()
            .put("verified", true)
            .put("failures", JSONArray())
            .put("drive_marker_sha_matches_agent_face_file", true)
            .put("drive_marker_bytes_match_agent_face_file", true)
            .put("agent_face_file_sha256", sha)
            .put("agent_face_file_bytes", 432)
            .put(
                "agent_face_file_standing_directive_names",
                JSONArray()
                    .put("always_on_microphone")
                    .put("sensor_quality_and_stress")
                    .put("cycling_zone_2")
                    .put("multi_watch_data_completeness")
                    .put("battery_16h")
                    .put("drive_control_plane_integrity")
            )
            .put(
                "agent_face_file_standing_directive_feedback_keys",
                JSONArray()
                    .put("directive-always-on-microphone")
                    .put("directive-sensor-quality-and-stress")
                    .put("directive-cycling-zone-2")
                    .put("directive-multi-watch-data-completeness")
                    .put("directive-battery-16h")
                    .put("directive-drive-control-plane-integrity")
            )
            .put("agent_face_file_standing_directive_missing_names", JSONArray())
            .put("agent_face_file_standing_directive_missing_feedback_keys", JSONArray())
            .put("agent_face_file_standing_directive_missing_required_signals", JSONArray())
    }

    private fun watchfacePlanProbeDiagnostics(): JSONObject {
        return JSONObject()
            .put("verified", true)
            .put("failures", JSONArray())
            .put("minimum_required_lines", 3)
            .put("visible_line_count", 3)
            .put("visible_lines_count", 3)
            .put("explicit_watchface_lines_count", 3)
            .put("visible_line_count_minimum", true)
            .put("visible_lines_minimum", true)
            .put("explicit_watchface_lines_minimum", true)
    }

    private fun putWatchfaceDecisionTrace(probe: JSONObject) {
        probe
            .put("watchface_decision_trace_verified", true)
            .put("watchface_decision_trace_schema_version", 1)
            .put("watchface_decision_trace_surface", "status_bridge")
            .put("watchface_decision_trace_presentation_mode", "focus")
            .put("watchface_decision_trace_owner", "Agent")
            .put("watchface_decision_trace_outcome", "ExecuteAgent")
            .put("watchface_decision_trace_reason", "agent_primary_decision")
            .put("watchface_decision_trace_why", "agent_primary_decision")
            .put("watchface_decision_trace_decision_authority", "Agent")
            .put("watchface_decision_trace_agent_is_authority", true)
            .put("watchface_decision_trace_executor_role", "DirectAgentExecutor")
            .put("watchface_decision_trace_executed_mode", "focus")
            .put("watchface_decision_trace_evidence_present", true)
            .put("watchface_decision_trace_evidence_count", 3)
            .put(
                "watchface_decision_trace_visible_lines",
                JSONArray()
                    .put("Focus")
                    .put("Next action")
                    .put("Start now")
            )
            .put("watchface_decision_trace_visible_line_count", 3)
            .put("watchface_decision_trace_payload_drive_backed", true)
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
            .put("watchface_decision_trace_candidate_dynamic_priority_source", "agent")
            .put("watchface_decision_trace_selected_dynamic_present", true)
            .put("watchface_decision_trace_selected_dynamic_mode", "focus")
            .put("watchface_decision_trace_selected_dynamic_priority", 80)
            .put("watchface_decision_trace_selected_dynamic_priority_source", "agent")
            .put("watchface_decision_trace_competing_dynamic_present", false)
            .put("watchface_decision_trace_agent_dynamic_present", true)
            .put("watchface_decision_trace_agent_dynamic_mode", "focus")
            .put("watchface_decision_trace_agent_dynamic_priority", 80)
            .put("watchface_decision_trace_agent_dynamic_priority_source", "agent")
    }

    private fun writePipelineManifest(root: File, name: String): File {
        val file = File(root, name)
        file.writeText(
            JSONObject()
                .put("schema_version", 1)
                .put("role", "agent_export_pipeline_manifest")
                .put("overall_ready", true)
                .toString()
        )
        return file
    }

    private fun finalGateCommands(): JSONArray {
        return JSONArray()
            .put(command("py_compile agent scripts", pyCompileArgv()))
            .put(command("bash -n agent shell scripts", shellSyntaxArgv()))
            .put(
                command(
                    "./gradlew testDebugUnitTest --console=plain",
                    listOf("./gradlew", "testDebugUnitTest", "--console=plain")
                )
            )
            .put(
                command(
                    "./gradlew assembleDebug --console=plain",
                    listOf("./gradlew", "assembleDebug", "--console=plain")
                )
            )
            .put(command("git diff --check", listOf("git", "diff", "--check")))
    }

    private fun pyCompileArgv(): List<String> {
        return listOf(
            "python3",
            "-m",
            "py_compile",
            "skills/clawhark-watch/scripts/analyze_war_logs.py",
            "skills/clawhark-watch/scripts/agent_face_payload.py",
            "skills/clawhark-watch/scripts/agent_acceptance_run.py",
            "skills/clawhark-watch/scripts/agent_acceptance_verify.py",
            "skills/clawhark-watch/scripts/agent_adb_bundle.py",
            "skills/clawhark-watch/scripts/agent_battery_simulation.py",
            "skills/clawhark-watch/scripts/agent_command_evidence.py",
            "skills/clawhark-watch/scripts/agent_completion_audit.py",
            "skills/clawhark-watch/scripts/agent_export_pipeline.py",
            "skills/clawhark-watch/scripts/agent_feedback_packet.py",
            "skills/clawhark-watch/scripts/agent_field_proof_contract.py",
            "skills/clawhark-watch/scripts/agent_field_protocol.py",
            "skills/clawhark-watch/scripts/agent_field_protocol_install.py",
            "skills/clawhark-watch/scripts/agent_final_install_evidence.py",
            "skills/clawhark-watch/scripts/agent_galaxy_live_test.py",
            "skills/clawhark-watch/scripts/agent_handoff.py",
            "skills/clawhark-watch/scripts/agent_intelligence_dashboard.py",
            "skills/clawhark-watch/scripts/agent_live_test_contract.py",
            "skills/clawhark-watch/scripts/agent_payload_contract.py",
            "skills/clawhark-watch/scripts/agent_watchface_trace.py",
            "skills/clawhark-watch/scripts/multi_watch_readiness.py"
        )
    }

    private fun shellSyntaxArgv(): List<String> {
        return listOf(
            "bash",
            "-n",
            "scripts/pull.sh",
            "scripts/publish_staged_agent_face_to_watch_drive.sh",
            "skills/clawhark-watch/scripts/watch5_pro_predeploy.sh"
        )
    }

    private fun command(name: String, argv: List<String>): JSONObject {
        return JSONObject()
            .put("name", name)
            .put("command", JSONArray(argv))
            .put("exit_code", 0)
            .put("status", "pass")
    }

    private fun summary(model: String, samsung: Boolean): JSONObject {
        return JSONObject()
            .put("duration_hours", 16.0)
            .put("watch_models", JSONObject().put(model, 24))
            .put("readiness", JSONObject().put("all_day_ready", true).put("watch5_hrv_ready", samsung))
            .put("field_proof", passingFieldProof())
            .put("package_versions", passingPackageVersions())
            .put(
                "mic",
                JSONObject()
                    .put("rows", 64)
                    .put("healthy", true)
                    .put("continuous", true)
                    .put("max_evidence_gap_ms", 600_000)
                    .put("recording_false", 0)
                    .put("audio_record_false", 0)
                    .put("mic_hardware_false", 0)
                    .put("mic_silenced_true", 0)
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
                            .put("battery_profile_name", JSONObject().put("16h_mic_always_on", 16))
                            .put("agent_face_render_interval_ms", JSONObject().put("60000", 16))
                            .put("main_activity_refresh_ms", JSONObject().put("60000", 16))
                            .put("recording_upload_trickle_interval_ms", JSONObject().put("1800000", 16))
                            .put("health_upload_interval_ms", JSONObject().put("1800000", 16))
                            .put("investigation_upload_interval_ms", JSONObject().put("1800000", 16))
                            .put("agent_face_sync_interval_ms", JSONObject().put("1800000", 16))
                    )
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
                    .put("standing_directive_names", standingDirectiveNames())
                    .put("standing_directive_required_signals", standingDirectiveSignals())
                    .put("standing_directive_feedback_keys", standingDirectiveFeedbackKeys())
            )
            .put("event_rates_per_hour", JSONObject().put("heart_rate", 60.0))
            .put("dynamic", JSONObject().put("health_snapshot_rows", 64))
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
                    .put("explicit_biking_rows", 2)
                    .put("inferred_cycling_candidate_rows", 0)
                    .put("cycling_inferred_evidence_rows", 0)
                    .put("biking_face_rows", 2)
                    .put("zone2_exact_heart_rate_rows", 2)
                    .put("zone2_target_band_rows", 2)
                    .put("zone2_guidance_rows", 2)
                    .put("zone2_payload_target_rows", 2)
                    .put("zone2_runtime_rows", 2)
                    .put("activity_states", JSONObject().put("biking", 2))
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
                    .put("mic_contract_capturing_true", 64)
                    .put("mic_contract_capturing_false", 0)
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
                    .put("capability_watch_families", JSONObject().put(if (samsung) "samsung_watch5_pro" else "pixel_watch", 64))
                    .put("capability_microphones", JSONObject().put("available", 64))
                    .put("capability_drive_sync", JSONObject().put("available", 64))
                    .put("capability_live_heart_rate", JSONObject().put("available", 64))
                    .put("capability_live_hrv", JSONObject().put(if (samsung) "available" else "not_required", 64))
                    .put("capability_movement", JSONObject().put("available", 64))
                    .put("capability_background_images", JSONObject().put("drive", 64))
                    .put("capability_blocker_rows", 0)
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
                    .put("movement_modes", JSONObject().put("cycling", 64))
                    .put("movement_sources", JSONObject().put("explicit_biking", 64))
                    .put("movement_evidence_rows", 64)
                    .put("operational_chatter_primary_rows", 0)
            )
            .put(
                "agent_update_bundle",
                updateBundle()
            )
            .put(
                "agent_overlay_audit",
                JSONObject()
                    .put("rows", 4)
                    .put("authority_true", 4)
                    .put("dynamic_face_non_direct_rows", 4)
            )
            .put("watchface_decision_trace", watchfaceDecisionTrace())
            .put("priority_feedback", JSONObject().put("events", 8).put("keys", 4))
    }

    private fun withoutTrustedCyclingContext(summary: JSONObject): JSONObject {
        summary.getJSONObject("movement")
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
        summary.getJSONObject("agent_executor")
            .put("movement_modes", JSONObject().put("Still", 64))
            .put("movement_sources", JSONObject().put("face_only", 64))
            .put("movement_evidence_rows", 64)
        return summary
    }

    private fun withoutChargingSensorSuppressionProof(summary: JSONObject): JSONObject {
        val executor = summary.getJSONObject("agent_executor")
        executor.put("adaptive_battery_pressures", JSONObject().put("Normal", 64))
        executor.put("adaptive_battery_non_mic_sensor_tracking_true", 64)
        executor.put("adaptive_battery_non_mic_sensor_tracking_false", 0)
        executor.put("adaptive_battery_charging_sensor_suppression_enabled_true", 64)
        executor.put("adaptive_battery_charging_sensor_suppression_enabled_false", 0)
        executor.put("adaptive_battery_charging_sensor_suppressed_true", 0)
        executor.put("adaptive_battery_charging_sensor_suppressed_false", 64)
        executor.put("adaptive_battery_charging_sensor_suppression_reasons", JSONObject())
        executor.put("adaptive_battery_charging_policy_rows", 0)
        executor.put("adaptive_battery_charging_mic_always_on_true", 0)
        executor.put("adaptive_battery_charging_mic_always_on_false", 0)
        executor.put("adaptive_battery_charging_non_mic_sensor_tracking_true", 0)
        executor.put("adaptive_battery_charging_non_mic_sensor_tracking_false", 0)
        executor.put("adaptive_battery_charging_sensor_policy_enabled_true", 0)
        executor.put("adaptive_battery_charging_sensor_policy_enabled_false", 0)
        executor.put("adaptive_battery_charging_sensor_suppressed_true_rows", 0)
        executor.put("adaptive_battery_charging_sensor_suppressed_false_rows", 0)
        executor.put("adaptive_battery_charging_policy_suppression_reasons", JSONObject())
        return summary
    }

    private fun withMixedChargingSensorSuppressionProof(summary: JSONObject): JSONObject {
        val executor = summary.getJSONObject("agent_executor")
        executor.put("adaptive_battery_pressures", JSONObject().put("Normal", 60).put("Charging", 4))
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

    private fun assertRequirementStatus(audit: JSONObject, id: String, status: String) {
        val item = requirementById(audit, id)
        assertEquals(item.toString(), status, item.getString("status"))
    }

    private fun requirementById(audit: JSONObject, id: String): JSONObject {
        val requirements = audit.getJSONArray("requirements")
        for (index in 0 until requirements.length()) {
            val item = requirements.getJSONObject(index)
            if (item.getString("id") == id) {
                return item
            }
        }
        throw AssertionError("Missing requirement $id")
    }

    private data class RunResult(
        val exitCode: Int,
        val output: String
    )
}
