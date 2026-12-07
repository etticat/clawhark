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

class AgentAcceptanceRunScriptTest {
    @Test
    fun acceptanceRunPassesWithFreshPipelineCommandAndInstallEvidence() {
        val root = Files.createTempDirectory("agent-acceptance-pass").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol)
        val outputDir = File(root, "acceptance")
        val installEvidence = writeInstallEvidence(root, File(pipelineDir, "manifest.json"))
        val watch5AdbBundle = writeAcceptanceAdbBundleSource(root)
        attachAdbBundleToInstallEvidence(installEvidence, "watch5", watch5AdbBundle)
        val pixelLiveTestEvidence = writeLiveTestEvidence(
            root,
            valid = true,
            label = "pixel",
            family = "pixel_watch"
        )
        val watch5LiveTestEvidence = writeLiveTestEvidence(root, valid = true)
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--live-test-evidence", pixelLiveTestEvidence.absolutePath,
                "--live-test-evidence", watch5LiveTestEvidence.absolutePath,
                "--require-live-test-evidence",
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )

            assertEquals(run.output, 0, run.exitCode)
            val manifest = JSONObject(run.output)
            assertTrue(manifest.getBoolean("overall_complete"))
            assertTrue(manifest.getBoolean("completion_audit_complete"))
            assertTrue(manifest.getBoolean("command_evidence_valid"))
            assertTrue(manifest.getBoolean("field_protocol_valid"))
            assertTrue(manifest.getBoolean("final_install_evidence_valid"))
            assertTrue(manifest.getBoolean("live_test_evidence_valid"))
            assertTrue(manifest.getBoolean("live_test_evidence_required"))
            assertTrue(manifest.getBoolean("pipeline_artifact_archive_valid"))
            assertTrue(manifest.getBoolean("acceptance_input_archive_valid"))
            assertTrue(manifest.getBoolean("overall_complete_without_replay_verification"))
            assertTrue(manifest.getBoolean("acceptance_replay_verification_valid"))
            assertEquals(0, manifest.getJSONArray("failed_requirements").length())
            assertEquals(0, manifest.getJSONArray("unverified_requirements").length())
            assertTrue(File(outputDir, "acceptance_manifest.json").isFile)
            assertTrue(File(outputDir, "completion_audit.json").isFile)
            val replayArtifact = File(
                manifest.getJSONObject("artifacts")
                    .getString("acceptance_replay_verification_json")
            )
            assertTrue(replayArtifact.isFile)
            val nextRuntimeArtifact = File(
                manifest.getJSONObject("artifacts")
                    .getString("acceptance_next_runtime_evidence_json")
            )
            assertTrue(nextRuntimeArtifact.isFile)
            val nextRuntime = JSONObject(nextRuntimeArtifact.readText())
            assertEquals("agent_acceptance_next_runtime_evidence_plan", nextRuntime.getString("role"))
            assertEquals("ready", nextRuntime.getString("status"))
            assertEquals("ready", nextRuntime.getString("overall_status"))
            assertTrue(nextRuntime.getBoolean("ready_for_completion_claim"))
            assertEquals(0, nextRuntime.getInt("required_action_count"))
            assertFalse(nextRuntime.getJSONArray("blockers").join("\n").contains("live_test_evidence_failed"))
            assertTrue(nextRuntime.getJSONObject("live_test_evidence").getBoolean("valid"))
            assertEquals(2, nextRuntime.getJSONObject("live_test_evidence").getInt("count"))
            assertEquals(2, nextRuntime.getJSONObject("live_test_evidence").getInt("valid_count"))
            assertEquals(0, nextRuntime.getJSONObject("live_test_evidence").getInt("failed_count"))
            assertEquals(
                nextRuntimeArtifact.absolutePath,
                manifest.getJSONObject("next_runtime_evidence").getString("path")
            )
            assertEquals("ready", manifest.getJSONObject("next_runtime_evidence").getString("status"))
            val replayArtifactJson = JSONObject(replayArtifact.readText())
            assertTrue(replayArtifactJson.getBoolean("valid"))
            assertEquals(
                "agent_acceptance_replay_verification",
                replayArtifactJson.getString("role")
            )
            val archivedCommand = File(outputDir, "evidence/command_evidence.json")
            val archivedInstall = File(outputDir, "evidence/final_install_evidence.json")
            val archivedPixelLiveTest = File(outputDir, "evidence/live_test_evidence_pixel.json")
            val archivedWatch5LiveTest = File(outputDir, "evidence/live_test_evidence_watch5.json")
            val archivedPipelineManifest = File(outputDir, "evidence/pipeline_manifest.json")
            val archivedProtocol = File(outputDir, "field_protocol")
            assertTrue(archivedCommand.isFile)
            assertTrue(archivedInstall.isFile)
            assertTrue(archivedPixelLiveTest.isFile)
            assertTrue(archivedWatch5LiveTest.isFile)
            assertTrue(archivedPipelineManifest.isFile)
            assertTrue(archivedProtocol.resolve("field_protocol.json").isFile)
            assertTrue(archivedProtocol.resolve("agent_decision_authority_pack.json").isFile)
            assertTrue(archivedProtocol.resolve("agent_skill_pack.json").isFile)
            assertTrue(archivedProtocol.resolve("agent_drive_dispatch_manifest.json").isFile)
            assertTrue(archivedProtocol.resolve("agent_face_background.png").isFile)
            assertTrue(archivedProtocol.resolve("root_selected_drive.json").isFile)
            assertTrue(archivedProtocol.resolve("cycling_zone_2.json").isFile)
            val driveDispatch = JSONObject(
                archivedProtocol.resolve("agent_drive_dispatch_manifest.json").readText()
            )
            assertEquals("agent_drive_dispatch_manifest", driveDispatch.getString("role"))
            assertEquals("same_google_account_connected_on_watch", driveDispatch.getString("target_drive_account"))
            assertTrue(
                driveDispatch.getJSONArray("entries")
                    .join("\n")
                    .contains("ClawHark/agent_face_background.png")
            )
            assertEquals(archivedCommand.absolutePath, manifest.getJSONObject("command_evidence").getString("path"))
            assertEquals(archivedInstall.absolutePath, manifest.getJSONObject("final_install_evidence").getString("path"))
            assertEquals(2, manifest.getJSONObject("live_test_evidence").getInt("count"))
            assertTrue(
                manifest.getJSONObject("live_test_evidence")
                    .getJSONArray("paths")
                    .join("\n")
                    .contains(archivedPixelLiveTest.absolutePath)
            )
            assertTrue(
                manifest.getJSONObject("live_test_evidence")
                    .getJSONArray("paths")
                    .join("\n")
                    .contains(archivedWatch5LiveTest.absolutePath)
            )
            assertEquals(archivedProtocol.absolutePath, manifest.getJSONObject("field_protocol").getString("path"))
            assertEquals(archivedPipelineManifest.absolutePath, manifest.getJSONObject("pipeline_manifest_archive").getString("path"))
            assertEquals(sha256(archivedPipelineManifest), manifest.getString("pipeline_manifest_sha256"))
            assertEquals(sha256(archivedPipelineManifest), manifest.getJSONObject("pipeline_manifest_archive").getString("sha256"))
            assertEquals(
                JSONObject(archivedInstall.readText()).getString("pipeline_manifest_sha256"),
                manifest.getString("pipeline_manifest_sha256")
            )
            assertEquals(
                archivedCommand.absolutePath,
                manifest.getJSONObject("artifacts").getString("command_evidence_json")
            )
            assertEquals(
                archivedPipelineManifest.absolutePath,
                manifest.getJSONObject("artifacts").getString("pipeline_manifest_json")
            )
            val pipelineArchive = manifest.getJSONObject("pipeline_artifact_archive")
            assertTrue(pipelineArchive.getBoolean("valid"))
            assertEquals("agent_acceptance_pipeline_artifact_archive", pipelineArchive.getString("role"))
            val archiveIndex = pipelineArchive.getJSONObject("index")
            val archiveIndexFile = File(archiveIndex.getString("path"))
            assertTrue(archiveIndexFile.isFile)
            assertEquals(sha256(archiveIndexFile), archiveIndex.getString("sha256"))
            assertEquals(archiveIndexFile.length(), archiveIndex.getLong("bytes"))
            assertEquals(
                "agent_acceptance_pipeline_artifact_archive",
                JSONObject(archiveIndexFile.readText()).getString("role")
            )
            assertArchiveContains(pipelineArchive, "artifacts.multi_watch_readiness_json")
            assertArchiveContains(pipelineArchive, "artifacts.agent_handoff_json")
            assertArchiveContains(pipelineArchive, "artifacts.agent_intelligence_dashboard_json")
            assertArchiveContains(pipelineArchive, "artifacts.agent_battery_simulation_json")
            assertArchiveContains(pipelineArchive, "watch.pixel.summary_json")
            assertArchiveContains(pipelineArchive, "watch.watch5.feedback_json")
            val inputArchive = manifest.getJSONObject("acceptance_input_archive")
            assertTrue(inputArchive.getBoolean("valid"))
            assertEquals("agent_acceptance_input_archive", inputArchive.getString("role"))
            assertArchiveContains(inputArchive, "command_evidence_json")
            assertArchiveContains(inputArchive, "final_install_evidence_json")
            assertArchiveContains(inputArchive, "live_test_evidence_json_1")
            assertArchiveContains(inputArchive, "live_test_evidence_json_2")
            assertArchiveContains(inputArchive, "pipeline_manifest_json")
            assertArchiveContains(inputArchive, "pipeline_artifact_archive_index")
            assertArchiveContains(inputArchive, "field_protocol.field_protocol.json")
            assertArchiveContains(inputArchive, "field_protocol.agent_decision_authority_pack.json")
            assertArchiveContains(inputArchive, "field_protocol.agent_skill_pack.json")
            assertArchiveContains(inputArchive, "field_protocol.agent_drive_dispatch_manifest.json")
            assertArchiveContains(inputArchive, "field_protocol.agent_face_background.png")
            assertArchiveContains(inputArchive, "field_protocol.cycling_zone_2.json")
            assertArchiveContains(inputArchive, "adb_bundle.watch5.adb_bundle_manifest.json")
            assertArchiveContains(inputArchive, "live_adb_bundle.pixel.adb_bundle_manifest.json")
            assertArchiveContains(inputArchive, "live_adb_bundle.watch5.adb_bundle_manifest.json")
            assertArchiveContains(inputArchive, "live_final_install.pixel.final_install_evidence.json")
            assertArchiveContains(inputArchive, "live_final_install.watch5.final_install_evidence.json")
            assertArchiveContains(inputArchive, "live_final_install.watch5.final_install_stdout.json")
            assertArchiveContains(inputArchive, "adb_bundle.watch5.status/clawhark_status.json")
            assertArchiveContains(inputArchive, "live_adb_bundle.watch5.status/clawhark_status.json")
            assertArchiveContains(inputArchive, "adb_bundle.watch5.dumpsys-audio.txt")
            assertArchiveContains(inputArchive, "live_adb_bundle.watch5.dumpsys-audio.txt")
            assertArchiveContains(inputArchive, "adb_bundle.watch5.watchface-tap-activity.txt")
            assertArchiveContains(inputArchive, "live_adb_bundle.watch5.watchface-tap-activity.txt")
            val inputIndex = inputArchive.getJSONObject("index")
            val inputIndexFile = File(inputIndex.getString("path"))
            assertTrue(inputIndexFile.isFile)
            assertEquals(sha256(inputIndexFile), inputIndex.getString("sha256"))
            assertEquals(
                inputIndexFile.absolutePath,
                manifest.getJSONObject("artifacts").getString("acceptance_input_archive_json")
            )
            val verify = runVerify(
                "--manifest", File(outputDir, "acceptance_manifest.json").absolutePath,
                "--strict"
            )
            assertEquals(verify.output, 0, verify.exitCode)
            val replay = JSONObject(verify.output)
            assertTrue(replay.getBoolean("valid"))
            assertEquals("agent_acceptance_replay_verification", replay.getString("role"))
            assertTrue(
                replay.getJSONObject("checks")
                    .getBoolean("final_install_agent_control_model")
            )
            assertTrue(
                replay.getJSONObject("checks")
                    .getBoolean("archived_per_watch_summary_contract_valid")
            )
            assertTrue(
                replay.getJSONObject("checks")
                    .getBoolean("archived_per_watch_feedback_packet_contract_valid")
            )
            assertTrue(
                replay.getJSONObject("checks")
                    .getBoolean("archived_per_watch_summary_feedback_consistency_valid")
            )
            assertTrue(
                replay.getJSONObject("checks")
                    .getJSONObject("archived_agent_handoff_skill_pack")
                    .getBoolean("ok")
            )
            assertTrue(
                replay.getJSONObject("checks")
                    .getJSONObject("acceptance_next_runtime_evidence")
                    .getInt("required_action_count") == 0
            )
            assertTrue(
                replay.getJSONObject("checks")
                    .getJSONObject("final_install_adb_bundle_source_archives")
                    .getInt("bundle_device_count") == 1
            )
            assertTrue(
                replay.getJSONObject("checks")
                    .getBoolean("final_install_adb_bundle_source_archives_valid")
            )

            val originalNextRuntime = nextRuntimeArtifact.readText()
            val tamperedActionCountJson = JSONObject(originalNextRuntime)
                .put("required_action_count", 99)
            nextRuntimeArtifact.writeText(tamperedActionCountJson.toString(2))
            val tamperedActionCount = runVerify(
                "--manifest", File(outputDir, "acceptance_manifest.json").absolutePath,
                "--strict"
            )
            assertEquals(tamperedActionCount.output, 1, tamperedActionCount.exitCode)
            assertTrue(
                tamperedActionCount.output.contains(
                    "acceptance next-runtime evidence required_action_count must match required_actions"
                )
            )
            nextRuntimeArtifact.writeText(originalNextRuntime)

            val tamperedNextRuntimeJson = JSONObject(originalNextRuntime)
                .put("role", "not_the_acceptance_next_runtime_plan")
            nextRuntimeArtifact.writeText(tamperedNextRuntimeJson.toString(2))
            val tamperedNextRuntime = runVerify(
                "--manifest", File(outputDir, "acceptance_manifest.json").absolutePath,
                "--strict"
            )
            assertEquals(tamperedNextRuntime.output, 1, tamperedNextRuntime.exitCode)
            assertTrue(
                tamperedNextRuntime.output.contains(
                    "acceptance next-runtime evidence must be a Agent acceptance evidence plan"
                )
            )
            nextRuntimeArtifact.writeText(originalNextRuntime)

            val archivedHandoff = archiveFileFor(pipelineArchive, "artifacts.agent_handoff_json")
            val handoffJson = JSONObject(archivedHandoff.readText())
            handoffJson.put("decision_authority", "Watch")
            archivedHandoff.writeText(handoffJson.toString())
            val tamperedHandoff = runVerify(
                "--manifest", File(outputDir, "acceptance_manifest.json").absolutePath,
                "--strict"
            )
            assertEquals(tamperedHandoff.output, 1, tamperedHandoff.exitCode)
            assertTrue(tamperedHandoff.output.contains("archived Agent handoff must preserve"))

            archivedCommand.appendText("\n")
            val tampered = runVerify(
                "--manifest", File(outputDir, "acceptance_manifest.json").absolutePath,
                "--strict"
            )
            assertEquals(tampered.output, 1, tampered.exitCode)
            assertTrue(tampered.output.contains("sha256 mismatch"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceReplayRejectsLiveAdbBundleManifestTamperingEvenWhenArchiveHashesAreUpdated() {
        val root = Files.createTempDirectory("agent-acceptance-forged-live-adb-bundle").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol)
        val outputDir = File(root, "acceptance")
        val installEvidence = writeInstallEvidence(root, File(pipelineDir, "manifest.json"))
        val watch5AdbBundle = writeAcceptanceAdbBundleSource(root)
        attachAdbBundleToInstallEvidence(installEvidence, "watch5", watch5AdbBundle)
        val pixelLiveTestEvidence = writeLiveTestEvidence(
            root,
            valid = true,
            label = "pixel",
            family = "pixel_watch"
        )
        val watch5LiveTestEvidence = writeLiveTestEvidence(root, valid = true)
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--live-test-evidence", pixelLiveTestEvidence.absolutePath,
                "--live-test-evidence", watch5LiveTestEvidence.absolutePath,
                "--require-live-test-evidence",
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )
            assertEquals(run.output, 0, run.exitCode)

            val manifestFile = File(outputDir, "acceptance_manifest.json")
            val manifest = JSONObject(manifestFile.readText())
            val inputArchive = manifest.getJSONObject("acceptance_input_archive")
            val archivedLiveTest = archiveFileFor(inputArchive, "live_test_evidence_json_2")
            val archivedBundleManifest = archiveFileFor(
                inputArchive,
                "live_adb_bundle.watch5.adb_bundle_manifest.json"
            )
            val bundleManifestJson = JSONObject(archivedBundleManifest.readText())
            bundleManifestJson.getJSONObject("validation")
                .put("valid", false)
                .put("failures", JSONArray().put("forged_validation"))
            archivedBundleManifest.writeText(bundleManifestJson.toString(2))
            val liveTestJson = JSONObject(archivedLiveTest.readText())
                .put("adb_bundle_manifest_sha256", sha256(archivedBundleManifest))
            archivedLiveTest.writeText(liveTestJson.toString(2))
            updateAcceptanceInputRecord(
                manifest,
                "live_adb_bundle.watch5.adb_bundle_manifest.json",
                archivedBundleManifest
            )
            updateAcceptanceInputRecord(manifest, "live_test_evidence_json_2", archivedLiveTest)
            manifestFile.writeText(manifest.toString(2))

            val verify = runVerify("--manifest", manifestFile.absolutePath, "--strict")

            assertEquals(verify.output, 1, verify.exitCode)
            assertTrue(verify.output, verify.output.contains("source live-test ADB bundle files"))
            assertTrue(verify.output, verify.output.contains("adb_bundle_manifest.json:validation.valid"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceReplayRejectsLiveAdbBundleSummaryTamperingEvenWhenArchiveHashesAreUpdated() {
        val root = Files.createTempDirectory("agent-acceptance-forged-live-adb-summary").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol)
        val outputDir = File(root, "acceptance")
        val installEvidence = writeInstallEvidence(root, File(pipelineDir, "manifest.json"))
        val watch5AdbBundle = writeAcceptanceAdbBundleSource(root)
        attachAdbBundleToInstallEvidence(installEvidence, "watch5", watch5AdbBundle)
        val pixelLiveTestEvidence = writeLiveTestEvidence(
            root,
            valid = true,
            label = "pixel",
            family = "pixel_watch"
        )
        val watch5LiveTestEvidence = writeLiveTestEvidence(root, valid = true)
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--live-test-evidence", pixelLiveTestEvidence.absolutePath,
                "--live-test-evidence", watch5LiveTestEvidence.absolutePath,
                "--require-live-test-evidence",
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )
            assertEquals(run.output, 0, run.exitCode)

            val manifestFile = File(outputDir, "acceptance_manifest.json")
            val manifest = JSONObject(manifestFile.readText())
            val inputArchive = manifest.getJSONObject("acceptance_input_archive")
            val archivedSummary = archiveFileFor(inputArchive, "live_adb_bundle.watch5.summary.json")
            val summaryJson = JSONObject(archivedSummary.readText())
            summaryJson.getJSONObject("drive")
                .getJSONObject("background_status")
                .put("verified", false)
            archivedSummary.writeText(summaryJson.toString(2))
            updateAcceptanceInputRecord(manifest, "live_adb_bundle.watch5.summary.json", archivedSummary)
            manifestFile.writeText(manifest.toString(2))

            val verify = runVerify("--manifest", manifestFile.absolutePath, "--strict")

            assertEquals(verify.output, 1, verify.exitCode)
            assertTrue(verify.output, verify.output.contains("source live-test ADB bundle files"))
            assertTrue(verify.output, verify.output.contains("summary.json:derived:adb_bundle_smoke_summary_not_valid"))
            assertTrue(verify.output, verify.output.contains("summary.json:live_report_mismatch"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceReplayRejectsLiveAdbBundleFileTamperingEvenWhenArchiveHashesAreUpdated() {
        val root = Files.createTempDirectory("agent-acceptance-forged-live-adb-file").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol)
        val outputDir = File(root, "acceptance")
        val installEvidence = writeInstallEvidence(root, File(pipelineDir, "manifest.json"))
        val watch5AdbBundle = writeAcceptanceAdbBundleSource(root)
        attachAdbBundleToInstallEvidence(installEvidence, "watch5", watch5AdbBundle)
        val pixelLiveTestEvidence = writeLiveTestEvidence(
            root,
            valid = true,
            label = "pixel",
            family = "pixel_watch"
        )
        val watch5LiveTestEvidence = writeLiveTestEvidence(root, valid = true)
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--live-test-evidence", pixelLiveTestEvidence.absolutePath,
                "--live-test-evidence", watch5LiveTestEvidence.absolutePath,
                "--require-live-test-evidence",
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )
            assertEquals(run.output, 0, run.exitCode)

            val manifestFile = File(outputDir, "acceptance_manifest.json")
            val manifest = JSONObject(manifestFile.readText())
            val inputArchive = manifest.getJSONObject("acceptance_input_archive")
            val archivedAudio = archiveFileFor(inputArchive, "live_adb_bundle.watch5.dumpsys-audio.txt")
            archivedAudio.writeText(
                archivedAudio.readText().replace("ai.etti.clawhark", "ai.etti.badwatch")
            )
            updateAcceptanceInputRecord(manifest, "live_adb_bundle.watch5.dumpsys-audio.txt", archivedAudio)
            manifestFile.writeText(manifest.toString(2))

            val verify = runVerify("--manifest", manifestFile.absolutePath, "--strict")

            assertEquals(verify.output, 1, verify.exitCode)
            assertTrue(verify.output, verify.output.contains("source live-test ADB bundle files"))
            assertTrue(verify.output, verify.output.contains("manifest_sha256_mismatch:dumpsys-audio.txt"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceReplayRejectsManifestListedNonRequiredAdbBundleTamperingEvenWhenArchiveHashesAreUpdated() {
        val root = Files.createTempDirectory("agent-acceptance-forged-live-adb-extra-file").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol)
        val outputDir = File(root, "acceptance")
        val installEvidence = writeInstallEvidence(root, File(pipelineDir, "manifest.json"))
        val watch5AdbBundle = writeAcceptanceAdbBundleSource(root)
        attachAdbBundleToInstallEvidence(installEvidence, "watch5", watch5AdbBundle)
        val pixelLiveTestEvidence = writeLiveTestEvidence(
            root,
            valid = true,
            label = "pixel",
            family = "pixel_watch"
        )
        val watch5LiveTestEvidence = writeLiveTestEvidence(root, valid = true)
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--live-test-evidence", pixelLiveTestEvidence.absolutePath,
                "--live-test-evidence", watch5LiveTestEvidence.absolutePath,
                "--require-live-test-evidence",
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )
            assertEquals(run.output, 0, run.exitCode)

            val manifestFile = File(outputDir, "acceptance_manifest.json")
            val manifest = JSONObject(manifestFile.readText())
            val inputArchive = manifest.getJSONObject("acceptance_input_archive")
            val archivedLog = archiveFileFor(inputArchive, "live_adb_bundle.watch5.logs/clawhark.log")
            archivedLog.writeText(archivedLog.readText().replace("active", "forged"))
            updateAcceptanceInputRecord(manifest, "live_adb_bundle.watch5.logs/clawhark.log", archivedLog)
            manifestFile.writeText(manifest.toString(2))

            val verify = runVerify("--manifest", manifestFile.absolutePath, "--strict")

            assertEquals(verify.output, 1, verify.exitCode)
            assertTrue(verify.output, verify.output.contains("source live-test ADB bundle files"))
            assertTrue(verify.output, verify.output.contains("manifest_sha256_mismatch:logs/clawhark.log"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceReplayRejectsFinalInstallAdbBundleSummaryTamperingEvenWhenArchiveHashesAreUpdated() {
        val root = Files.createTempDirectory("agent-acceptance-forged-install-adb-summary").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol)
        val outputDir = File(root, "acceptance")
        val installEvidence = writeInstallEvidence(root, File(pipelineDir, "manifest.json"))
        val watch5AdbBundle = writeAcceptanceAdbBundleSource(root)
        attachAdbBundleToInstallEvidence(installEvidence, "watch5", watch5AdbBundle)
        val pixelLiveTestEvidence = writeLiveTestEvidence(
            root,
            valid = true,
            label = "pixel",
            family = "pixel_watch"
        )
        val watch5LiveTestEvidence = writeLiveTestEvidence(root, valid = true)
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--live-test-evidence", pixelLiveTestEvidence.absolutePath,
                "--live-test-evidence", watch5LiveTestEvidence.absolutePath,
                "--require-live-test-evidence",
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )
            assertEquals(run.output, 0, run.exitCode)

            val manifestFile = File(outputDir, "acceptance_manifest.json")
            val manifest = JSONObject(manifestFile.readText())
            val inputArchive = manifest.getJSONObject("acceptance_input_archive")
            val archivedSummary = archiveFileFor(inputArchive, "adb_bundle.watch5.summary.json")
            val summaryJson = JSONObject(archivedSummary.readText())
            summaryJson.getJSONObject("drive")
                .getJSONObject("background_status")
                .put("verified", false)
            archivedSummary.writeText(summaryJson.toString(2))
            updateAcceptanceInputRecord(manifest, "adb_bundle.watch5.summary.json", archivedSummary)
            manifestFile.writeText(manifest.toString(2))

            val verify = runVerify("--manifest", manifestFile.absolutePath, "--strict")

            assertEquals(verify.output, 1, verify.exitCode)
            assertTrue(verify.output, verify.output.contains("bundle-backed final install evidence"))
            assertTrue(verify.output, verify.output.contains("summary.json:analysis.summary_sha256_mismatch"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceReplayRejectsLiveFinalInstallContentTamperingEvenWhenArchiveHashesAreUpdated() {
        val root = Files.createTempDirectory("agent-acceptance-forged-live-final-install").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol)
        val outputDir = File(root, "acceptance")
        val installEvidence = writeInstallEvidence(root, File(pipelineDir, "manifest.json"))
        val watch5AdbBundle = writeAcceptanceAdbBundleSource(root)
        attachAdbBundleToInstallEvidence(installEvidence, "watch5", watch5AdbBundle)
        val pixelLiveTestEvidence = writeLiveTestEvidence(
            root,
            valid = true,
            label = "pixel",
            family = "pixel_watch"
        )
        val watch5LiveTestEvidence = writeLiveTestEvidence(root, valid = true)
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--live-test-evidence", pixelLiveTestEvidence.absolutePath,
                "--live-test-evidence", watch5LiveTestEvidence.absolutePath,
                "--require-live-test-evidence",
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )
            assertEquals(run.output, 0, run.exitCode)

            val manifestFile = File(outputDir, "acceptance_manifest.json")
            val manifest = JSONObject(manifestFile.readText())
            val inputArchive = manifest.getJSONObject("acceptance_input_archive")
            val archivedLiveTest = archiveFileFor(inputArchive, "live_test_evidence_json_2")
            val archivedEvidence = archiveFileFor(
                inputArchive,
                "live_final_install.watch5.final_install_evidence.json"
            )
            val archivedStdout = archiveFileFor(
                inputArchive,
                "live_final_install.watch5.final_install_stdout.json"
            )
            val evidenceJson = JSONObject(archivedEvidence.readText())
            evidenceJson.getJSONArray("devices")
                .getJSONObject(0)
                .put("hrv_verified", false)
            archivedEvidence.writeText(evidenceJson.toString(2))
            val stdoutJson = JSONObject(archivedStdout.readText())
            stdoutJson.put("evidence", evidenceJson)
            archivedStdout.writeText(stdoutJson.toString(2))
            val liveTestJson = JSONObject(archivedLiveTest.readText())
                .put("final_install_evidence_sha256", sha256(archivedEvidence))
                .put("final_install_stdout_sha256", sha256(archivedStdout))
            archivedLiveTest.writeText(liveTestJson.toString(2))
            updateAcceptanceInputRecord(
                manifest,
                "live_final_install.watch5.final_install_evidence.json",
                archivedEvidence
            )
            updateAcceptanceInputRecord(
                manifest,
                "live_final_install.watch5.final_install_stdout.json",
                archivedStdout
            )
            updateAcceptanceInputRecord(manifest, "live_test_evidence_json_2", archivedLiveTest)
            manifestFile.writeText(manifest.toString(2))

            val verify = runVerify("--manifest", manifestFile.absolutePath, "--strict")

            assertEquals(verify.output, 1, verify.exitCode)
            assertTrue(verify.output, verify.output.contains("live final-install evidence files"))
            assertTrue(verify.output, verify.output.contains("device.component_field:hrv_verified"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceReplayRejectsLiveFinalInstallWithoutMachineSourceEvenWhenArchiveHashesAreUpdated() {
        val root = Files.createTempDirectory("agent-acceptance-forged-live-final-install-source").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol)
        val outputDir = File(root, "acceptance")
        val installEvidence = writeInstallEvidence(root, File(pipelineDir, "manifest.json"))
        val watch5AdbBundle = writeAcceptanceAdbBundleSource(root)
        attachAdbBundleToInstallEvidence(installEvidence, "watch5", watch5AdbBundle)
        val pixelLiveTestEvidence = writeLiveTestEvidence(
            root,
            valid = true,
            label = "pixel",
            family = "pixel_watch"
        )
        val watch5LiveTestEvidence = writeLiveTestEvidence(root, valid = true)
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--live-test-evidence", pixelLiveTestEvidence.absolutePath,
                "--live-test-evidence", watch5LiveTestEvidence.absolutePath,
                "--require-live-test-evidence",
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )
            assertEquals(run.output, 0, run.exitCode)

            val manifestFile = File(outputDir, "acceptance_manifest.json")
            val manifest = JSONObject(manifestFile.readText())
            val inputArchive = manifest.getJSONObject("acceptance_input_archive")
            val archivedLiveTest = archiveFileFor(inputArchive, "live_test_evidence_json_2")
            val archivedEvidence = archiveFileFor(
                inputArchive,
                "live_final_install.watch5.final_install_evidence.json"
            )
            val archivedStdout = archiveFileFor(
                inputArchive,
                "live_final_install.watch5.final_install_stdout.json"
            )
            val evidenceJson = JSONObject(archivedEvidence.readText())
            evidenceJson.getJSONArray("devices")
                .getJSONObject(0)
                .remove("mic_unsilenced_source")
            archivedEvidence.writeText(evidenceJson.toString(2))
            val stdoutJson = JSONObject(archivedStdout.readText())
            stdoutJson.put("evidence", evidenceJson)
            archivedStdout.writeText(stdoutJson.toString(2))
            val liveTestJson = JSONObject(archivedLiveTest.readText())
                .put("final_install_evidence_sha256", sha256(archivedEvidence))
                .put("final_install_stdout_sha256", sha256(archivedStdout))
            archivedLiveTest.writeText(liveTestJson.toString(2))
            updateAcceptanceInputRecord(
                manifest,
                "live_final_install.watch5.final_install_evidence.json",
                archivedEvidence
            )
            updateAcceptanceInputRecord(
                manifest,
                "live_final_install.watch5.final_install_stdout.json",
                archivedStdout
            )
            updateAcceptanceInputRecord(manifest, "live_test_evidence_json_2", archivedLiveTest)
            manifestFile.writeText(manifest.toString(2))

            val verify = runVerify("--manifest", manifestFile.absolutePath, "--strict")

            assertEquals(verify.output, 1, verify.exitCode)
            assertTrue(verify.output, verify.output.contains("live final-install evidence files"))
            assertTrue(verify.output, verify.output.contains("component_validation.component_valid"))
            assertTrue(verify.output, verify.output.contains("component_validation.watch5:mic_unsilenced_source"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceRunRequiresLiveTestEvidenceForEveryRequiredFamily() {
        val root = Files.createTempDirectory("agent-acceptance-live-required").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol)
        val outputDir = File(root, "acceptance")
        val installEvidence = writeInstallEvidence(root, File(pipelineDir, "manifest.json"))
        val watch5AdbBundle = writeAcceptanceAdbBundleSource(root)
        attachAdbBundleToInstallEvidence(installEvidence, "watch5", watch5AdbBundle)
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--require-live-test-evidence",
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val manifest = JSONObject(run.output)
            assertFalse(manifest.getBoolean("overall_complete"))
            assertTrue(manifest.getBoolean("completion_audit_complete"))
            assertTrue(manifest.getBoolean("final_install_evidence_valid"))
            assertTrue(manifest.getBoolean("live_test_evidence_required"))
            assertFalse(manifest.getBoolean("live_test_evidence_valid"))
            val liveValidation = manifest.getJSONObject("live_test_evidence").getJSONObject("validation")
            assertEquals(0, liveValidation.getInt("count"))
            assertTrue(
                liveValidation.getJSONArray("missing_required_families")
                    .join("\n")
                    .contains("pixel_watch")
            )
            assertTrue(
                liveValidation.getJSONArray("missing_required_families")
                    .join("\n")
                    .contains("samsung_watch5_pro")
            )
            val nextRuntime = JSONObject(
                File(
                    manifest.getJSONObject("artifacts")
                        .getString("acceptance_next_runtime_evidence_json")
                ).readText()
            )
            assertTrue(nextRuntime.getJSONArray("blockers").join("\n").contains("live_test_evidence_failed"))
            assertEquals(0, nextRuntime.getJSONObject("live_test_evidence").getInt("count"))
            assertTrue(
                nextRuntime.getJSONObject("live_test_evidence")
                    .getJSONArray("missing_required_families")
                    .join("\n")
                    .contains("pixel_watch")
            )
            assertFalse(
                nextRuntime.getJSONObject("artifact_readiness")
                    .getBoolean("live_test_evidence_ready")
            )
            assertTrue(
                nextRuntime.getJSONObject("artifact_readiness")
                    .getBoolean("live_test_evidence_failed")
            )
            val liveActions = nextRuntime.getJSONArray("required_actions")
                .toObjectList()
                .filter { it.getString("key") == "live_test_missing_evidence" }
            assertTrue(liveActions.any { it.getString("scope") == "final_install:pixel_watch" })
            assertTrue(liveActions.any { it.getString("scope") == "final_install:samsung_watch5_pro" })

            val replay = JSONObject(
                File(
                    manifest.getJSONObject("artifacts")
                        .getString("acceptance_replay_verification_json")
                ).readText()
            )
            assertFalse(replay.getBoolean("valid"))
            assertTrue(
                replay.getJSONObject("checks")
                    .getBoolean("live_test_evidence_required_missing_blocks_completion")
            )
            assertTrue(
                replay.getJSONObject("checks")
                    .getJSONObject("acceptance_next_runtime_evidence")
                    .getJSONObject("live_test_evidence")
                    .getBoolean("valid")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceNextRuntimeEvidenceCarriesFinalInstallProofBlockers() {
        val root = Files.createTempDirectory("agent-acceptance-proof-blockers").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol)
        val outputDir = File(root, "acceptance")
        val installEvidence = writeInstallEvidence(root, File(pipelineDir, "manifest.json"))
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
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val manifest = JSONObject(run.output)
            assertFalse(manifest.getBoolean("overall_complete"))
            assertFalse(manifest.getBoolean("final_install_evidence_valid"))
            val manifestFile = File(outputDir, "acceptance_manifest.json")
            val nextRuntimeFile = File(
                manifest.getJSONObject("artifacts")
                    .getString("acceptance_next_runtime_evidence_json")
            )
            val nextRuntime = JSONObject(nextRuntimeFile.readText())
            assertEquals("agent_acceptance_next_runtime_evidence_plan", nextRuntime.getString("role"))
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
            assertEquals(
                "action__final_install_pixel_watch__agent_drive_payload_verified__failed",
                payloadAction.getString("action_id")
            )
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
            val driveDispatchPlan = nextRuntime.getJSONObject("agent_drive_dispatch_plan")
            assertEquals("agent_drive_dispatch_plan", driveDispatchPlan.getString("role"))
            assertEquals(10, driveDispatchPlan.getInt("payload_entry_count"))
            assertTrue(
                driveDispatchPlan.getJSONArray("drive_paths")
                    .toStringList()
                    .contains("ClawHark/agent_face.json")
            )
            val dispatchContract = payloadAction.getJSONObject("evidence_contract")
                .getJSONObject("drive_dispatch_contract")
            assertEquals("agent_drive_dispatch_action_contract", dispatchContract.getString("role"))
            assertTrue(dispatchContract.getString("manifest_file").endsWith("agent_drive_dispatch_manifest.json"))
            assertTrue(dispatchContract.getJSONArray("payload_keys").toStringList().contains("cycling_zone_2"))
            assertEquals("ClawHark/agent_face_background.png", dispatchContract.getString("background_drive_path"))
            val markdown = File(
                manifest.getJSONObject("artifacts")
                    .getString("acceptance_next_runtime_evidence_markdown")
            ).readText()
            assertTrue(markdown.contains("proof_blockers: fingerprint_matches_computed"))
            assertTrue(markdown.contains("## Agent Drive Dispatch"))
            assertTrue(markdown.contains("drive_dispatch_manifest:"))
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
            val payloadTask = nextRuntime.getJSONObject("agent_work_order")
                .getJSONArray("action_tasks")
                .toObjectList()
                .first {
                    it.getString("scope") == "final_install:pixel_watch" &&
                        it.getString("key") == "agent_drive_payload_verified"
                }
            assertEquals(payloadAction.getString("action_id"), payloadTask.getString("action_id"))
            val skillRouteActionIds = nextRuntime.getJSONObject("agent_work_order")
                .getJSONArray("agent_skill_routes")
                .toObjectList()
                .flatMap { it.getJSONArray("action_ids").toStringList() }
            assertTrue(skillRouteActionIds.contains(payloadAction.getString("action_id")))
            assertTrue(
                payloadTask.getJSONObject("contract")
                    .getJSONArray("proof_blockers")
                    .join("\n")
                    .contains("fingerprint_matches_computed")
            )
            assertEquals(
                "agent_drive_dispatch_action_contract",
                payloadTask.getJSONObject("contract")
                    .getJSONObject("drive_dispatch_contract")
                    .getString("role")
            )
            payloadAction.remove("proof_blockers")
            payloadAction.getJSONObject("evidence_contract").remove("proof_blockers")
            payloadTask.getJSONObject("contract").remove("proof_blockers")
            nextRuntimeFile.writeText(nextRuntime.toString(2))
            val verify = runVerify("--manifest", manifestFile.absolutePath, "--strict")
            assertEquals(verify.output, 1, verify.exitCode)
            assertTrue(
                verify.output.contains(
                    "acceptance next-runtime final-install proof blockers must match required actions and contracts"
                )
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceArchivesArtifactsFromRelativePipelineManifestPaths() {
        val root = Files.createTempDirectory("agent-acceptance-relative-pipeline").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val plannedPipelineDir = File(root, "pipeline")
        val relativePipeline = relativeToRepo(plannedPipelineDir)
        val pipelineDir = writePipelineOutput(
            root,
            pixel,
            watch5,
            commandEvidence,
            fieldProtocol,
            outputDirArg = relativePipeline
        )
        val outputDir = File(root, "acceptance")
        val installEvidence = writeInstallEvidence(root, File(pipelineDir, "manifest.json"))
        try {
            val pipelineManifest = JSONObject(File(pipelineDir, "manifest.json").readText())
            assertEquals(relativePipeline, pipelineManifest.getString("output_dir"))
            assertFalse(
                File(
                    pipelineManifest.getJSONObject("artifacts")
                        .getString("multi_watch_readiness_json")
                ).isAbsolute
            )

            val run = runAcceptance(
                "--pipeline-dir", relativePipeline,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )

            assertEquals(run.output, 0, run.exitCode)
            val manifest = JSONObject(run.output)
            val pipelineArchive = manifest.getJSONObject("pipeline_artifact_archive")
            assertTrue(pipelineArchive.getBoolean("valid"))
            assertEquals(0, pipelineArchive.getJSONArray("missing").length())
            assertArchiveContains(pipelineArchive, "artifacts.multi_watch_readiness_json")
            assertArchiveContains(pipelineArchive, "artifacts.agent_handoff_json")
            assertArchiveContains(pipelineArchive, "watch.pixel.summary_json")
            assertArchiveContains(pipelineArchive, "watch.watch5.feedback_json")
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceRunStrictFailsWhenEvidenceIsMissing() {
        val root = Files.createTempDirectory("agent-acceptance-missing").toFile()
        val pipelineDir = File(root, "pipeline").apply { mkdirs() }
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--output-dir", File(root, "out").absolutePath,
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val manifest = JSONObject(run.output)
            assertFalse(manifest.getBoolean("overall_complete"))
            assertFalse(manifest.getBoolean("command_evidence_valid"))
            assertFalse(manifest.getBoolean("field_protocol_valid"))
            assertFalse(manifest.getBoolean("final_install_evidence_valid"))
            assertTrue(manifest.getJSONArray("failed_requirements").length() > 0)
            assertFalse(manifest.getBoolean("pipeline_artifact_archive_valid"))
            assertFalse(manifest.getBoolean("acceptance_input_archive_valid"))
            assertFalse(manifest.getBoolean("acceptance_replay_verification_valid"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceReplayRejectsNoncanonicalCommandEvidenceEvenWhenArchiveHashesAreUpdated() {
        val root = Files.createTempDirectory("agent-acceptance-forged-command").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol)
        val outputDir = File(root, "acceptance")
        val installEvidence = writeInstallEvidence(root, File(pipelineDir, "manifest.json"))
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )
            assertEquals(run.output, 0, run.exitCode)

            val manifestFile = File(outputDir, "acceptance_manifest.json")
            val manifest = JSONObject(manifestFile.readText())
            val archivedCommand = File(outputDir, "evidence/command_evidence.json")
            val commandJson = JSONObject(archivedCommand.readText())
            commandJson.getJSONArray("commands")
                .getJSONObject(0)
                .put("command", JSONArray(listOf("python3", "-c", "print('fake compile')")))
            archivedCommand.writeText(commandJson.toString(2))
            updateAcceptanceInputRecord(manifest, "command_evidence_json", archivedCommand)
            manifestFile.writeText(manifest.toString(2))

            val verify = runVerify("--manifest", manifestFile.absolutePath, "--strict")

            assertEquals(verify.output, 1, verify.exitCode)
            assertTrue(verify.output.contains("archived command evidence must pass canonical"))
            assertTrue(verify.output.contains("noncanonical_required_commands"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceReplayRejectsDrivePayloadBooleanWithoutDiagnosticsEvenWhenArchiveHashesAreUpdated() {
        val root = Files.createTempDirectory("agent-acceptance-forged-drive-payload").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol)
        val outputDir = File(root, "acceptance")
        val installEvidence = writeInstallEvidence(root, File(pipelineDir, "manifest.json"))
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )
            assertEquals(run.output, 0, run.exitCode)

            val manifestFile = File(outputDir, "acceptance_manifest.json")
            val manifest = JSONObject(manifestFile.readText())
            val archivedInstall = File(outputDir, "evidence/final_install_evidence.json")
            val install = JSONObject(archivedInstall.readText())
            for (index in 0 until install.getJSONArray("devices").length()) {
                val device = install.getJSONArray("devices").getJSONObject(index)
                device.put("agent_drive_payload_verified", true)
                val adbProbe = device.getJSONObject("adb_probe")
                adbProbe.put("agent_drive_payload_verified", true)
                adbProbe.put("agent_face_file_readable", true)
                adbProbe.put("agent_drive_payload_blockers", JSONArray())
                adbProbe.remove("agent_drive_payload_diagnostics")
            }
            archivedInstall.writeText(install.toString(2))
            updateAcceptanceInputRecord(manifest, "final_install_evidence_json", archivedInstall)
            manifestFile.writeText(manifest.toString(2))

            val verify = runVerify("--manifest", manifestFile.absolutePath, "--strict")

            assertEquals(verify.output, 1, verify.exitCode)
            val replay = JSONObject(verify.output)
            assertFalse(replay.getBoolean("valid"))
            assertFalse(
                replay.getJSONObject("checks")
                    .getBoolean("final_install_agent_control_model")
            )
            assertTrue(
                replay.getJSONObject("checks")
                    .getJSONArray("final_install_agent_control_model_details")
                    .join("\n")
                    .contains("\"adb_drive_payload_details_verified\":false")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceReplayRejectsWatchfacePlanBooleanWithoutDiagnosticsEvenWhenArchiveHashesAreUpdated() {
        val root = Files.createTempDirectory("agent-acceptance-forged-watchface-plan").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol)
        val outputDir = File(root, "acceptance")
        val installEvidence = writeInstallEvidence(root, File(pipelineDir, "manifest.json"))
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )
            assertEquals(run.output, 0, run.exitCode)

            val manifestFile = File(outputDir, "acceptance_manifest.json")
            val manifest = JSONObject(manifestFile.readText())
            val archivedInstall = File(outputDir, "evidence/final_install_evidence.json")
            val install = JSONObject(archivedInstall.readText())
            for (index in 0 until install.getJSONArray("devices").length()) {
                val device = install.getJSONArray("devices").getJSONObject(index)
                device.put("agent_watchface_plan_verified", true)
                val adbProbe = device.getJSONObject("adb_probe")
                adbProbe.put("agent_watchface_plan_verified", true)
                adbProbe.put("agent_watchface_plan_blockers", JSONArray())
                adbProbe.remove("agent_watchface_plan_diagnostics")
            }
            archivedInstall.writeText(install.toString(2))
            updateAcceptanceInputRecord(manifest, "final_install_evidence_json", archivedInstall)
            manifestFile.writeText(manifest.toString(2))

            val verify = runVerify("--manifest", manifestFile.absolutePath, "--strict")

            assertEquals(verify.output, 1, verify.exitCode)
            val replay = JSONObject(verify.output)
            assertFalse(replay.getBoolean("valid"))
            assertFalse(
                replay.getJSONObject("checks")
                    .getBoolean("final_install_agent_control_model")
            )
            assertTrue(
                replay.getJSONObject("checks")
                    .getJSONArray("final_install_agent_control_model_details")
                    .join("\n")
                    .contains("\"adb_watchface_plan_details_verified\":false")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceReplayRejectsTraceContractTamperingEvenWhenArchiveHashesAreUpdated() {
        val root = Files.createTempDirectory("agent-acceptance-forged-trace").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol)
        val outputDir = File(root, "acceptance")
        val installEvidence = writeInstallEvidence(root, File(pipelineDir, "manifest.json"))
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )
            assertEquals(run.output, 0, run.exitCode)

            val manifestFile = File(outputDir, "acceptance_manifest.json")
            val manifest = JSONObject(manifestFile.readText())
            val pipelineArchive = manifest.getJSONObject("pipeline_artifact_archive")
            val matrixFile = archiveFileFor(pipelineArchive, "artifacts.multi_watch_readiness_json")
            val matrix = JSONObject(matrixFile.readText())
            for (watchIndex in 0 until matrix.getJSONArray("watches").length()) {
                val checks = matrix.getJSONArray("watches").getJSONObject(watchIndex).getJSONArray("checks")
                for (checkIndex in 0 until checks.length()) {
                    val check = checks.getJSONObject(checkIndex)
                    if (check.getString("name") == "watchface_decision_trace_contract") {
                        check.put("status", "pass")
                        check.getJSONObject("evidence")
                            .put("contract_ready", false)
                            .put("contract_issues", JSONArray(listOf("missing_drive_backed_payload")))
                    }
                }
            }
            matrixFile.writeText(matrix.toString(2))
            updatePipelineArchiveRecord(manifest, "artifacts.multi_watch_readiness_json", matrixFile)

            val dashboardFile = archiveFileFor(pipelineArchive, "artifacts.agent_intelligence_dashboard_json")
            val dashboard = JSONObject(dashboardFile.readText())
            for (watchIndex in 0 until dashboard.getJSONArray("watches").length()) {
                val feedback = dashboard.getJSONArray("watches")
                    .getJSONObject(watchIndex)
                    .getJSONObject("feedback")
                feedback.put("watchface_decision_trace_contract_ready", false)
                feedback.put("watchface_decision_trace_fresh_drive_backed_payload_rows", 0)
                feedback.put(
                    "watchface_decision_trace_contract_issues",
                    JSONArray(listOf("missing_drive_backed_payload"))
                )
            }
            dashboardFile.writeText(dashboard.toString(2))
            updatePipelineArchiveRecord(manifest, "artifacts.agent_intelligence_dashboard_json", dashboardFile)

            val pipelineIndex = File(
                manifest.getJSONObject("pipeline_artifact_archive")
                    .getJSONObject("index")
                    .getString("path")
            )
            updateAcceptanceInputRecord(manifest, "pipeline_artifact_archive_index", pipelineIndex)
            manifestFile.writeText(manifest.toString(2))

            val verify = runVerify("--manifest", manifestFile.absolutePath, "--strict")

            assertEquals(verify.output, 1, verify.exitCode)
            assertTrue(
                verify.output.contains(
                    "archived multi-watch readiness matrix must include passing watchface trace contracts"
                )
            )
            assertTrue(verify.output.contains("missing_drive_backed_payload"))
            assertTrue(verify.output.contains("pixel"))
            assertTrue(verify.output.contains("watch5"))
            assertTrue(
                verify.output.contains(
                    "archived Agent dashboard must include passing watchface trace contracts"
                )
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceReplayRejectsDashboardSourceWatchTamperingEvenWhenArchiveHashesAreUpdated() {
        val root = Files.createTempDirectory("agent-acceptance-forged-dashboard-source").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol)
        val outputDir = File(root, "acceptance")
        val installEvidence = writeInstallEvidence(root, File(pipelineDir, "manifest.json"))
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )
            assertEquals(run.output, 0, run.exitCode)

            val manifestFile = File(outputDir, "acceptance_manifest.json")
            val manifest = JSONObject(manifestFile.readText())
            val pipelineArchive = manifest.getJSONObject("pipeline_artifact_archive")
            val dashboardFile = archiveFileFor(
                pipelineArchive,
                "artifacts.agent_intelligence_dashboard_json"
            )
            val dashboard = JSONObject(dashboardFile.readText())
            dashboard.getJSONArray("watches").getJSONObject(0)
                .put("source", "forged-dashboard-source")
            dashboard.getJSONObject("source_watch_contract")
                .getJSONArray("source_watch_refs")
                .getJSONObject(0)
                .put("source", "forged-dashboard-source")
            dashboard.getJSONObject("source_watch_contract")
                .getJSONArray("dashboard_watch_refs")
                .getJSONObject(0)
                .put("source", "forged-dashboard-source")
            dashboard.getJSONArray("item_reports").getJSONObject(0)
                .put("id", "item_9_forged_dashboard_report")
            dashboardFile.writeText(dashboard.toString(2))
            updatePipelineArchiveRecord(
                manifest,
                "artifacts.agent_intelligence_dashboard_json",
                dashboardFile
            )

            val pipelineIndex = File(
                manifest.getJSONObject("pipeline_artifact_archive")
                    .getJSONObject("index")
                    .getString("path")
            )
            updateAcceptanceInputRecord(manifest, "pipeline_artifact_archive_index", pipelineIndex)
            manifestFile.writeText(manifest.toString(2))

            val verify = runVerify("--manifest", manifestFile.absolutePath, "--strict")

            assertEquals(verify.output, 1, verify.exitCode)
            assertTrue(
                verify.output.contains(
                    "archived Agent dashboard watch rows must match the accepted pipeline watches and matrix"
                )
            )
            assertTrue(verify.output.contains("source_watch_contract.source_watch_refs"))
            assertTrue(verify.output.contains("item_reports.ids"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceReplayRejectsDashboardSkillPackTamperingEvenWhenArchiveHashesAreUpdated() {
        val root = Files.createTempDirectory("agent-acceptance-forged-dashboard-skill-pack").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol)
        val outputDir = File(root, "acceptance")
        val installEvidence = writeInstallEvidence(root, File(pipelineDir, "manifest.json"))
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )
            assertEquals(run.output, 0, run.exitCode)

            val manifestFile = File(outputDir, "acceptance_manifest.json")
            val manifest = JSONObject(manifestFile.readText())
            val pipelineArchive = manifest.getJSONObject("pipeline_artifact_archive")
            val dashboardFile = archiveFileFor(
                pipelineArchive,
                "artifacts.agent_intelligence_dashboard_json"
            )
            val dashboard = JSONObject(dashboardFile.readText())
            dashboard.getJSONObject("agent_skill_pack")
                .put("decision_authority", "Watch")
                .put("app_role", "dashboard_decider")
            dashboardFile.writeText(dashboard.toString(2))
            updatePipelineArchiveRecord(
                manifest,
                "artifacts.agent_intelligence_dashboard_json",
                dashboardFile
            )

            val pipelineIndex = File(
                manifest.getJSONObject("pipeline_artifact_archive")
                    .getJSONObject("index")
                    .getString("path")
            )
            updateAcceptanceInputRecord(manifest, "pipeline_artifact_archive_index", pipelineIndex)
            manifestFile.writeText(manifest.toString(2))

            val verify = runVerify("--manifest", manifestFile.absolutePath, "--strict")

            assertEquals(verify.output, 1, verify.exitCode)
            assertTrue(
                verify.output.contains(
                    "archived Agent intelligence dashboard must be ready for Agent planning"
                )
            )
            assertTrue(verify.output.contains("archived_agent_dashboard_skill_pack"))
            assertTrue(verify.output.contains("decision_authority"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceReplayRejectsPerWatchSummaryTamperingEvenWhenArchiveHashesAreUpdated() {
        val root = Files.createTempDirectory("agent-acceptance-forged-watch-summary").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol)
        val outputDir = File(root, "acceptance")
        val installEvidence = writeInstallEvidence(root, File(pipelineDir, "manifest.json"))
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )
            assertEquals(run.output, 0, run.exitCode)

            val manifestFile = File(outputDir, "acceptance_manifest.json")
            val manifest = JSONObject(manifestFile.readText())
            val pipelineArchive = manifest.getJSONObject("pipeline_artifact_archive")
            val summaryFile = archiveFileFor(pipelineArchive, "watch.watch5.summary_json")
            val summary = JSONObject(summaryFile.readText())
            summary.getJSONObject("hrv").put("accepted_rows", 0)
            summary.getJSONObject("watchface_decision_trace").put("payload_drive_backed_rows", 0)
            summaryFile.writeText(summary.toString(2))
            updatePipelineArchiveRecord(manifest, "watch.watch5.summary_json", summaryFile)

            val pipelineIndex = File(
                manifest.getJSONObject("pipeline_artifact_archive")
                    .getJSONObject("index")
                    .getString("path")
            )
            updateAcceptanceInputRecord(manifest, "pipeline_artifact_archive_index", pipelineIndex)
            manifestFile.writeText(manifest.toString(2))

            val verify = runVerify("--manifest", manifestFile.absolutePath, "--strict")

            assertEquals(verify.output, 1, verify.exitCode)
            assertTrue(
                verify.output.contains(
                    "archived per-watch summaries must preserve Agent executor readiness semantics"
                )
            )
            assertTrue(verify.output.contains("hrv_to_ability"))
            assertTrue(verify.output.contains("watchface_decision_trace_contract"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceReplayRejectsHandoffAuthorityPackTamperingEvenWhenArchiveHashesAreUpdated() {
        val root = Files.createTempDirectory("agent-acceptance-forged-authority-pack").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol)
        val outputDir = File(root, "acceptance")
        val installEvidence = writeInstallEvidence(root, File(pipelineDir, "manifest.json"))
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )
            assertEquals(run.output, 0, run.exitCode)

            val manifestFile = File(outputDir, "acceptance_manifest.json")
            val manifest = JSONObject(manifestFile.readText())
            val pipelineArchive = manifest.getJSONObject("pipeline_artifact_archive")
            val handoffFile = archiveFileFor(pipelineArchive, "artifacts.agent_handoff_json")
            val handoff = JSONObject(handoffFile.readText())
            handoff.getJSONObject("agent_decision_authority_pack")
                .put("decision_authority", "Watch")
                .put("relationship", "peer")
            handoffFile.writeText(handoff.toString(2))
            updatePipelineArchiveRecord(manifest, "artifacts.agent_handoff_json", handoffFile)

            val pipelineIndex = File(
                manifest.getJSONObject("pipeline_artifact_archive")
                    .getJSONObject("index")
                    .getString("path")
            )
            updateAcceptanceInputRecord(manifest, "pipeline_artifact_archive_index", pipelineIndex)
            manifestFile.writeText(manifest.toString(2))

            val verify = runVerify("--manifest", manifestFile.absolutePath, "--strict")

            assertEquals(verify.output, 1, verify.exitCode)
            assertTrue(
                verify.output.contains(
                    "archived Agent handoff must preserve Agent executor-only planning authority"
                )
            )
            assertTrue(verify.output.contains("archived_agent_handoff_authority_pack"))
            assertTrue(verify.output.contains("decision_authority"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceReplayRejectsHandoffSkillPackTamperingEvenWhenArchiveHashesAreUpdated() {
        val root = Files.createTempDirectory("agent-acceptance-forged-skill-pack").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol)
        val outputDir = File(root, "acceptance")
        val installEvidence = writeInstallEvidence(root, File(pipelineDir, "manifest.json"))
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )
            assertEquals(run.output, 0, run.exitCode)

            val manifestFile = File(outputDir, "acceptance_manifest.json")
            val manifest = JSONObject(manifestFile.readText())
            val pipelineArchive = manifest.getJSONObject("pipeline_artifact_archive")
            val handoffFile = archiveFileFor(pipelineArchive, "artifacts.agent_handoff_json")
            val handoff = JSONObject(handoffFile.readText())
            val skillPack = handoff.getJSONObject("agent_skill_pack")
            skillPack.put("decision_authority", "Watch")
            skillPack.getJSONArray("skills").getJSONObject(0)
                .put("not_just_in_time", false)
                .put("watch_role", "local_decider")
            handoffFile.writeText(handoff.toString(2))
            updatePipelineArchiveRecord(manifest, "artifacts.agent_handoff_json", handoffFile)

            val pipelineIndex = File(
                manifest.getJSONObject("pipeline_artifact_archive")
                    .getJSONObject("index")
                    .getString("path")
            )
            updateAcceptanceInputRecord(manifest, "pipeline_artifact_archive_index", pipelineIndex)
            manifestFile.writeText(manifest.toString(2))

            val verify = runVerify("--manifest", manifestFile.absolutePath, "--strict")

            assertEquals(verify.output, 1, verify.exitCode)
            assertTrue(
                verify.output.contains(
                    "archived Agent handoff must preserve Agent executor-only planning authority"
                )
            )
            assertTrue(verify.output.contains("archived_agent_handoff_skill_pack"))
            assertTrue(verify.output.contains("not_just_in_time"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceReplayRejectsWorkOrderSkillRouteDirectiveDrift() {
        val root = Files.createTempDirectory("agent-acceptance-work-order-route-directive").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol)
        val outputDir = File(root, "acceptance")
        val installEvidence = writeAdbUnreachableInstallEvidence(root, File(pipelineDir, "manifest.json"))
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )
            assertEquals(run.output, 1, run.exitCode)

            val manifestFile = File(outputDir, "acceptance_manifest.json")
            val manifest = JSONObject(manifestFile.readText())
            val nextRuntimeFile = File(
                manifest.getJSONObject("artifacts")
                    .getString("acceptance_next_runtime_evidence_json")
            )
            val nextRuntime = JSONObject(nextRuntimeFile.readText())
            val route = nextRuntime.getJSONObject("agent_work_order")
                .getJSONArray("agent_skill_routes")
                .getJSONObject(0)
            val skillId = route.getString("skill_id")
            route.getJSONArray("directive_feedback_keys")
                .put("directive-forged-route-only")
            val invocation = nextRuntime.getJSONObject("agent_skill_execution_plan")
                .getJSONArray("skill_invocations")
                .toObjectList()
                .first { it.getString("skill_id") == skillId }
            invocation.getJSONArray("directive_feedback_keys")
                .put("directive-forged-route-only")
            nextRuntimeFile.writeText(nextRuntime.toString(2))

            val verify = runVerify("--manifest", manifestFile.absolutePath, "--strict")

            assertEquals(verify.output, 1, verify.exitCode)
            assertTrue(
                verify.output.contains(
                    "acceptance next-runtime evidence must include a valid Agent regular-cycle work order"
                )
            )
            assertTrue(verify.output.contains("skill_route"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceReplayRejectsDuplicateSkillExecutionInvocations() {
        val root = Files.createTempDirectory("agent-acceptance-duplicate-skill-invocation").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol)
        val outputDir = File(root, "acceptance")
        val installEvidence = writeAdbUnreachableInstallEvidence(root, File(pipelineDir, "manifest.json"))
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )
            assertEquals(run.output, 1, run.exitCode)

            val manifestFile = File(outputDir, "acceptance_manifest.json")
            val manifest = JSONObject(manifestFile.readText())
            val nextRuntimeFile = File(
                manifest.getJSONObject("artifacts")
                    .getString("acceptance_next_runtime_evidence_json")
            )
            val nextRuntime = JSONObject(nextRuntimeFile.readText())
            val skillPlan = nextRuntime.getJSONObject("agent_skill_execution_plan")
            val invocations = skillPlan.getJSONArray("skill_invocations")
            val duplicate = JSONObject(invocations.getJSONObject(0).toString())
            invocations.put(duplicate)
            skillPlan.put("skill_invocation_count", skillPlan.getInt("skill_invocation_count") + 1)
            skillPlan.put(
                "action_ref_count",
                skillPlan.getInt("action_ref_count") + duplicate.getInt("action_count")
            )
            skillPlan.put(
                "deferred_action_ref_count",
                skillPlan.getInt("deferred_action_ref_count") +
                    duplicate.getJSONArray("deferred_action_ids").length()
            )
            nextRuntimeFile.writeText(nextRuntime.toString(2))

            val verify = runVerify("--manifest", manifestFile.absolutePath, "--strict")

            assertEquals(verify.output, 1, verify.exitCode)
            assertTrue(
                verify.output.contains(
                    "acceptance next-runtime skill execution plan must match Agent work-order routes and action graph"
                )
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceReplayRejectsArchivedPipelineWorkOrderSkillRouteTampering() {
        val root = Files.createTempDirectory("agent-acceptance-pipeline-work-order-route").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol)
        val outputDir = File(root, "acceptance")
        val installEvidence = writeInstallEvidence(root, File(pipelineDir, "manifest.json"))
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )
            assertEquals(run.output, 0, run.exitCode)

            val manifestFile = File(outputDir, "acceptance_manifest.json")
            val manifest = JSONObject(manifestFile.readText())
            val pipelineArchive = manifest.getJSONObject("pipeline_artifact_archive")
            val nextRuntimeFile = archiveFileFor(
                pipelineArchive,
                "artifacts.agent_next_runtime_evidence_json"
            )
            val nextRuntime = JSONObject(nextRuntimeFile.readText())
            val workOrder = nextRuntime.getJSONObject("agent_work_order")
            workOrder.getJSONArray("action_tasks").getJSONObject(0)
                .getJSONObject("agent_skill_route")
                .put("skill_ids", JSONArray().put("local_planner"))
                .put("directive_feedback_keys", JSONArray())
            workOrder.getJSONObject("regular_cycle_contract")
                .put("skill_ids", JSONArray().put("local_planner"))
            nextRuntimeFile.writeText(nextRuntime.toString(2))
            updatePipelineArchiveRecord(
                manifest,
                "artifacts.agent_next_runtime_evidence_json",
                nextRuntimeFile
            )
            val pipelineIndex = File(
                manifest.getJSONObject("pipeline_artifact_archive")
                    .getJSONObject("index")
                    .getString("path")
            )
            updateAcceptanceInputRecord(manifest, "pipeline_artifact_archive_index", pipelineIndex)
            manifestFile.writeText(manifest.toString(2))

            val verify = runVerify("--manifest", manifestFile.absolutePath, "--strict")

            assertEquals(verify.output, 1, verify.exitCode)
            assertTrue(
                verify.output.contains(
                    "archived pipeline next-runtime evidence must include a valid Agent regular-cycle work order"
                )
            )
            assertTrue(verify.output.contains("skill_route"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceReplayRejectsHandoffWorkOrderTamperingEvenWhenArchiveHashesAreUpdated() {
        val root = Files.createTempDirectory("agent-acceptance-forged-handoff-work-order").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol)
        val outputDir = File(root, "acceptance")
        val installEvidence = writeInstallEvidence(root, File(pipelineDir, "manifest.json"))
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )
            assertEquals(run.output, 0, run.exitCode)

            val manifestFile = File(outputDir, "acceptance_manifest.json")
            val manifest = JSONObject(manifestFile.readText())
            val pipelineArchive = manifest.getJSONObject("pipeline_artifact_archive")
            val handoffFile = archiveFileFor(pipelineArchive, "artifacts.agent_handoff_json")
            val handoff = JSONObject(handoffFile.readText())
            handoff.getJSONObject("agent_work_order")
                .put("action_task_count", 0)
                .put("source_plan_status", "forged")
            handoff.getJSONObject("agent_skill_execution_plan")
                .put("covered_action_count", 0)
            handoffFile.writeText(handoff.toString(2))
            updatePipelineArchiveRecord(manifest, "artifacts.agent_handoff_json", handoffFile)

            val pipelineIndex = File(
                manifest.getJSONObject("pipeline_artifact_archive")
                    .getJSONObject("index")
                    .getString("path")
            )
            updateAcceptanceInputRecord(manifest, "pipeline_artifact_archive_index", pipelineIndex)
            manifestFile.writeText(manifest.toString(2))

            val verify = runVerify("--manifest", manifestFile.absolutePath, "--strict")

            assertEquals(verify.output, 1, verify.exitCode)
            assertTrue(
                verify.output.contains(
                    "archived Agent handoff must preserve the exact next-runtime regular-cycle work order"
                )
            )
            assertTrue(verify.output.contains("archived_agent_handoff_work_order"))
            assertTrue(
                verify.output.contains(
                    "archived Agent handoff must preserve the exact next-runtime skill execution plan"
                )
            )
            assertTrue(verify.output.contains("archived_agent_handoff_skill_execution_plan"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceReplayRejectsHandoffPrimaryFeedbackTamperingEvenWhenArchiveHashesAreUpdated() {
        val root = Files.createTempDirectory("agent-acceptance-forged-handoff-feedback").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol)
        val outputDir = File(root, "acceptance")
        val installEvidence = writeInstallEvidence(root, File(pipelineDir, "manifest.json"))
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )
            assertEquals(run.output, 0, run.exitCode)

            val manifestFile = File(outputDir, "acceptance_manifest.json")
            val manifest = JSONObject(manifestFile.readText())
            val pipelineArchive = manifest.getJSONObject("pipeline_artifact_archive")
            val handoffFile = archiveFileFor(pipelineArchive, "artifacts.agent_handoff_json")
            val handoff = JSONObject(handoffFile.readText())
            handoff.put("recommended_actions_for_agent", JSONArray().put("forged Agent action"))
            handoff.getJSONObject("source_feedback_contract")
                .put("selected_recommended_action_count", 1)
            handoff.getJSONObject("executor_evidence")
                .getJSONObject("readiness")
                .put("status", "forged")
            handoffFile.writeText(handoff.toString(2))
            updatePipelineArchiveRecord(manifest, "artifacts.agent_handoff_json", handoffFile)

            val pipelineIndex = File(
                manifest.getJSONObject("pipeline_artifact_archive")
                    .getJSONObject("index")
                    .getString("path")
            )
            updateAcceptanceInputRecord(manifest, "pipeline_artifact_archive_index", pipelineIndex)
            manifestFile.writeText(manifest.toString(2))

            val verify = runVerify("--manifest", manifestFile.absolutePath, "--strict")

            assertEquals(verify.output, 1, verify.exitCode)
            assertTrue(
                verify.output.contains(
                    "archived Agent handoff must preserve primary feedback packet actions and executor evidence"
                )
            )
            assertTrue(verify.output.contains("recommended_actions_for_agent"))
            assertTrue(verify.output.contains("executor_evidence.readiness"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceReplayRejectsPerWatchFeedbackTamperingEvenWhenArchiveHashesAreUpdated() {
        val root = Files.createTempDirectory("agent-acceptance-forged-watch-feedback").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol)
        val outputDir = File(root, "acceptance")
        val installEvidence = writeInstallEvidence(root, File(pipelineDir, "manifest.json"))
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )
            assertEquals(run.output, 0, run.exitCode)

            val manifestFile = File(outputDir, "acceptance_manifest.json")
            val manifest = JSONObject(manifestFile.readText())
            val pipelineArchive = manifest.getJSONObject("pipeline_artifact_archive")
            val feedbackFile = archiveFileFor(pipelineArchive, "watch.watch5.feedback_json")
            val feedback = JSONObject(feedbackFile.readText())
            feedback.put("decision_authority", "Watch")
            feedback.put("recommended_actions", JSONArray())
            feedback.remove("agent_skill_inputs")
            feedback.getJSONObject("capabilities")
                .getJSONObject("hrv")
                .put("status", "missing")
                .put("accepted_rmssd_windows", 0)
            feedbackFile.writeText(feedback.toString(2))
            updatePipelineArchiveRecord(manifest, "watch.watch5.feedback_json", feedbackFile)

            val pipelineIndex = File(
                manifest.getJSONObject("pipeline_artifact_archive")
                    .getJSONObject("index")
                    .getString("path")
            )
            updateAcceptanceInputRecord(manifest, "pipeline_artifact_archive_index", pipelineIndex)
            manifestFile.writeText(manifest.toString(2))

            val verify = runVerify("--manifest", manifestFile.absolutePath, "--strict")

            assertEquals(verify.output, 1, verify.exitCode)
            assertTrue(
                verify.output.contains(
                    "archived per-watch feedback packets must preserve Agent handoff semantics"
                )
            )
            assertTrue(verify.output.contains("decision_authority"))
            assertTrue(verify.output.contains("capabilities.hrv.status"))
            assertTrue(verify.output.contains("agent_skill_inputs"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceReplayRejectsSummaryFeedbackMetricDriftEvenWhenArchiveHashesAreUpdated() {
        val root = Files.createTempDirectory("agent-acceptance-forged-watch-feedback-drift").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol)
        val outputDir = File(root, "acceptance")
        val installEvidence = writeInstallEvidence(root, File(pipelineDir, "manifest.json"))
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )
            assertEquals(run.output, 0, run.exitCode)

            val manifestFile = File(outputDir, "acceptance_manifest.json")
            val manifest = JSONObject(manifestFile.readText())
            val pipelineArchive = manifest.getJSONObject("pipeline_artifact_archive")
            val feedbackFile = archiveFileFor(pipelineArchive, "watch.watch5.feedback_json")
            val feedback = JSONObject(feedbackFile.readText())
            feedback.getJSONObject("capabilities")
                .getJSONObject("hrv")
                .put("accepted_rmssd_windows", 99)
            feedback.getJSONObject("feedback_loop").put("priority_feedback_events", 99)
            feedback.getJSONObject("agent_skill_inputs")
                .getJSONArray("skill_inputs")
                .getJSONObject(0)
                .getJSONObject("evidence")
                .put("priority_feedback_outcomes", JSONObject().put("events", 99))
            feedbackFile.writeText(feedback.toString(2))
            updatePipelineArchiveRecord(manifest, "watch.watch5.feedback_json", feedbackFile)

            val pipelineIndex = File(
                manifest.getJSONObject("pipeline_artifact_archive")
                    .getJSONObject("index")
                    .getString("path")
            )
            updateAcceptanceInputRecord(manifest, "pipeline_artifact_archive_index", pipelineIndex)
            manifestFile.writeText(manifest.toString(2))

            val verify = runVerify("--manifest", manifestFile.absolutePath, "--strict")

            assertEquals(verify.output, 1, verify.exitCode)
            assertTrue(
                verify.output.contains(
                    "archived per-watch summaries and feedback packets must agree on Agent evidence metrics"
                )
            )
            assertTrue(verify.output.contains("hrv.accepted_rmssd_windows"))
            assertTrue(verify.output.contains("feedback_loop.priority_feedback_events"))
            assertTrue(verify.output.contains("agent_skill_inputs"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceReplayRejectsMissingFinalInstallFamilyEvenWhenArchiveHashesAreUpdated() {
        val root = Files.createTempDirectory("agent-acceptance-missing-install-family").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol)
        val outputDir = File(root, "acceptance")
        val installEvidence = writeInstallEvidence(root, File(pipelineDir, "manifest.json"))
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )
            assertEquals(run.output, 0, run.exitCode)

            val manifestFile = File(outputDir, "acceptance_manifest.json")
            val manifest = JSONObject(manifestFile.readText())
            val archivedInstall = File(outputDir, "evidence/final_install_evidence.json")
            val install = JSONObject(archivedInstall.readText())
            val remainingDevices = JSONArray()
            for (index in 0 until install.getJSONArray("devices").length()) {
                val device = install.getJSONArray("devices").getJSONObject(index)
                if (device.getString("family") != "pixel_watch") {
                    remainingDevices.put(device)
                }
            }
            install.put("devices", remainingDevices)
            archivedInstall.writeText(install.toString(2))
            updateAcceptanceInputRecord(manifest, "final_install_evidence_json", archivedInstall)
            manifestFile.writeText(manifest.toString(2))

            val verify = runVerify("--manifest", manifestFile.absolutePath, "--strict")

            assertEquals(verify.output, 1, verify.exitCode)
            assertTrue(
                verify.output.contains(
                    "final install evidence must include Pixel and Watch5 device proof, with Watch5 HRV verified"
                )
            )
            assertTrue(verify.output.contains("missing_required_families"))
            assertTrue(verify.output.contains("pixel_watch"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceRunRejectsFieldProtocolJsonWithoutDriveReadyPayloadFiles() {
        val root = Files.createTempDirectory("agent-acceptance-json-only-field-protocol").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol)
        val jsonOnlyProtocol = File(root, "field_protocol.json").apply {
            writeText(File(fieldProtocol, "field_protocol.json").readText())
        }
        val outputDir = File(root, "acceptance")
        val installEvidence = writeInstallEvidence(root, File(pipelineDir, "manifest.json"))
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", jsonOnlyProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val manifest = JSONObject(run.output)
            assertFalse(manifest.getBoolean("overall_complete"))
            assertFalse(manifest.getBoolean("field_protocol_valid"))
            assertTrue(manifest.toString().contains("root_selected_drive.json missing"))
            assertTrue(manifest.toString().contains("agent_drive_dispatch_manifest.json missing"))
            assertTrue(manifest.toString().contains("agent_face_background.png missing"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceRunRejectsInstallEvidenceFromDifferentPipelineManifest() {
        val root = Files.createTempDirectory("agent-acceptance-wrong-manifest").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol)
        val wrongManifest = writePipelineManifest(root, "wrong-pipeline-manifest.json")
        val installEvidence = writeInstallEvidence(root, wrongManifest)
        val outputDir = File(root, "acceptance")
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val manifest = JSONObject(run.output)
            assertFalse(manifest.getBoolean("overall_complete"))
            assertFalse(manifest.getBoolean("completion_audit_complete"))
            assertFalse(manifest.getBoolean("final_install_evidence_valid"))
            assertTrue(manifest.toString().contains("path_mismatch"))
            val nextRuntime = JSONObject(
                File(
                    manifest.getJSONObject("artifacts")
                        .getString("acceptance_next_runtime_evidence_json")
                ).readText()
            )
            assertEquals(
                "agent_acceptance_next_runtime_evidence_plan",
                nextRuntime.getString("role")
            )
            assertEquals("needs_runtime_evidence", nextRuntime.getString("status"))
            assertEquals("needs_runtime_evidence", nextRuntime.getString("overall_status"))
            assertEquals(
                nextRuntime.getJSONArray("required_actions").length(),
                nextRuntime.getInt("required_action_count")
            )
            assertTrue(nextRuntime.getJSONArray("blockers").join("\n").contains("final_install_evidence_failed"))
            assertTrue(nextRuntime.getJSONArray("final_install_failed_scopes").join("\n").contains("pipeline"))
            assertTrue(
                nextRuntime.getJSONObject("final_install_failed_device_checks")
                    .getJSONArray("pipeline")
                    .join("\n")
                    .contains("path_mismatch")
            )
            assertTrue(
                nextRuntime.getJSONArray("required_actions")
                    .join("\n")
                    .contains("exact pipeline manifest now being audited")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceNextRuntimePreservesCleanComponentProofWhenOnlyPipelineReadinessFails() {
        val root = Files.createTempDirectory("agent-acceptance-install-component-clean").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol)
        val installEvidence = writeInstallEvidence(root, File(pipelineDir, "manifest.json"))
        val evidence = JSONObject(installEvidence.readText())
        evidence.put("pipeline_overall_ready", false)
        val devices = evidence.getJSONArray("devices")
        for (index in 0 until devices.length()) {
            val device = devices.getJSONObject(index)
            if (device.optString("family") == "samsung_watch5_pro") {
                device.put("hrv_verified_source", "adb_probe")
            }
            device.put("post_install_pipeline_overall_ready", false)
        }
        installEvidence.writeText(evidence.toString())
        val outputDir = File(root, "acceptance")
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val manifest = JSONObject(run.output)
            assertFalse(manifest.getBoolean("overall_complete"))
            assertFalse(manifest.getBoolean("final_install_evidence_valid"))
            assertTrue(
                manifest.getJSONObject("final_install_evidence")
                    .getJSONObject("validation")
                    .getBoolean("component_valid")
            )
            val nextRuntime = JSONObject(
                File(
                    manifest.getJSONObject("artifacts")
                        .getString("acceptance_next_runtime_evidence_json")
                ).readText()
            )
            val completionAction = nextRuntime.getJSONArray("required_actions")
                .toObjectList()
                .first {
                    it.getString("scope") == "completion_audit" &&
                        it.getString("key") == "final_install_validation"
                }
            assertTrue(
                completionAction.getString("action")
                    .contains("Keep the clean machine-derived final-install component proof")
            )
            assertTrue(
                completionAction.getString("action")
                    .contains("post-install pipeline/readiness gate")
            )
            assertFalse(
                completionAction.getString("action")
                    .contains("Run final install evidence with ADB probes")
            )
            val actionsText = nextRuntime.getJSONArray("required_actions").join("\n")
            assertTrue(actionsText.contains("Keep any clean final-install component proof"))
            assertTrue(actionsText.contains("Keep the machine-derived device component proof"))
            val finalInstallPlan = nextRuntime.getJSONArray("completion_requirement_plans")
                .toObjectList()
                .first { it.getString("id") == "final_install_validation" }
            assertTrue(finalInstallPlan.getJSONArray("affected_watches").join("\n").contains("pixel"))
            assertTrue(finalInstallPlan.getJSONArray("affected_watches").join("\n").contains("watch5"))
            assertTrue(
                finalInstallPlan.getJSONObject("failed_device_checks")
                    .getJSONArray("pipeline")
                    .join("\n")
                    .contains("pipeline_overall_ready")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceReplayRejectsNextRuntimeEvidenceContractTampering() {
        val root = Files.createTempDirectory("agent-acceptance-next-runtime-contract").toFile()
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
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol, expectedExitCode = 1)
        val outputDir = File(root, "acceptance")
        val installEvidence = writeInstallEvidence(root, File(pipelineDir, "manifest.json"))
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )
            assertEquals(run.output, 1, run.exitCode)

            val manifestFile = File(outputDir, "acceptance_manifest.json")
            val manifest = JSONObject(manifestFile.readText())
            val nextRuntimeFile = File(
                manifest.getJSONObject("artifacts")
                    .getString("acceptance_next_runtime_evidence_json")
            )
            val nextRuntime = JSONObject(nextRuntimeFile.readText())
            val dashboardPlan = nextRuntime.getJSONArray("dashboard_item_plans")
                .toObjectList()
                .first { it.getJSONArray("required_actions").length() > 0 }
            dashboardPlan.getJSONArray("required_actions").getJSONObject(0)
                .put("scope", "dashboard:tampered")
                .remove("evidence_contract")
            val completionPlan = nextRuntime.getJSONArray("completion_requirement_plans")
                .toObjectList()
                .first { it.getJSONArray("required_actions").length() > 0 }
            completionPlan.remove("evidence_contract")
            completionPlan.getJSONArray("required_actions").getJSONObject(0)
                .put("scope", "completion_audit:tampered")
                .remove("evidence_contract")
            nextRuntime.getJSONArray("completion_failed_requirements").put("ghost_requirement")
            nextRuntime.getJSONArray("failed_watches").put("ghost_watch")
            val pixelPlan = nextRuntime.getJSONArray("watch_plans")
                .toObjectList()
                .first { it.getString("label") == "pixel" }
            pixelPlan.getJSONArray("required_actions")
                .toObjectList()
                .first { it.getString("key") == "mic_always_on" }
                .put("scope", "watch:tampered")
                .remove("evidence_contract")
            nextRuntime.getJSONArray("required_actions")
                .toObjectList()
                .first { it.getString("scope") == "completion_audit" }
                .remove("evidence_contract")
            nextRuntime.getJSONArray("required_actions")
                .toObjectList()
                .first { it.getString("scope").startsWith("final_install:") }
                .remove("evidence_contract")
            nextRuntime.getJSONArray("blockers").put("ghost_blocker")
            nextRuntime.getJSONObject("artifact_readiness")
                .put("field_protocol_ready", false)
                .getJSONObject("required_artifacts")
                .put("command_evidence", JSONArray())
            nextRuntime.put("hard_rules", JSONArray())
            nextRuntime.put("final_runtime_phases", JSONArray().put("tampered phase"))
            nextRuntime.getJSONObject("agent_drive_dispatch_plan")
                .put("payload_entry_count", 0)
            nextRuntime.getJSONObject("field_proof_requirements")
                .put("requirement_count", 0)
                .getJSONArray("requirements")
                .getJSONObject(0)
                .put("required_fields", JSONArray())
            nextRuntime.getJSONObject("agent_work_order")
                .put("action_task_count", 0)
                .getJSONObject("regular_cycle_contract")
                .put("inputs", JSONArray())
            nextRuntime.getJSONObject("agent_skill_execution_plan")
                .put("covered_action_count", 0)
            nextRuntimeFile.writeText(nextRuntime.toString(2))

            val verify = runVerify("--manifest", manifestFile.absolutePath, "--strict")

            assertEquals(verify.output, 1, verify.exitCode)
            assertTrue(
                verify.output.contains("dashboard next-runtime actions must carry valid evidence contracts")
            )
            assertTrue(
                verify.output.contains("completion next-runtime actions must carry valid evidence contracts")
            )
            assertTrue(
                verify.output.contains("watch next-runtime actions must carry valid evidence contracts")
            )
            assertTrue(
                verify.output.contains(
                    "dashboard next-runtime plan actions must match required dashboard actions"
                )
            )
            assertTrue(
                verify.output.contains(
                    "completion next-runtime plan actions must match required completion actions"
                )
            )
            assertTrue(
                verify.output.contains("completion next-runtime plans must match completion requirements")
            )
            assertTrue(
                verify.output.contains(
                    "acceptance next-runtime completion requirements must match manifest state"
                )
            )
            assertTrue(
                verify.output.contains(
                    "acceptance next-runtime watch scope must match accepted pipeline manifest"
                )
            )
            assertTrue(
                verify.output.contains("watch next-runtime plan actions must match required watch actions")
            )
            assertTrue(
                verify.output.contains(
                    "acceptance next-runtime required actions must all carry valid evidence contracts"
                )
            )
            assertTrue(
                verify.output.contains("runtime schedule actions must preserve all evidence contracts")
            )
            assertTrue(
                verify.output.contains("acceptance next-runtime evidence blockers must match manifest state")
            )
            assertTrue(
                verify.output.contains(
                    "acceptance next-runtime artifact readiness must match manifest artifacts and final-install state"
                )
            )
            assertTrue(
                verify.output.contains(
                    "acceptance next-runtime hard rules must preserve mic, Drive, background, stale-export, and Agent authority constraints"
                )
            )
            assertTrue(
                verify.output.contains(
                    "acceptance next-runtime final runtime phases must preserve the final evidence protocol"
                )
            )
            assertTrue(
                verify.output.contains(
                    "acceptance next-runtime evidence must include a valid Agent regular-cycle work order"
                )
            )
            assertTrue(
                verify.output.contains(
                    "acceptance next-runtime Drive dispatch plan must match field-protocol upload manifest and final-install Drive proof contracts"
                )
            )
            assertTrue(
                verify.output.contains(
                    "acceptance next-runtime field-proof requirements must preserve every tracker field checklist for Agent"
                )
            )
            assertTrue(
                verify.output.contains(
                    "acceptance next-runtime skill execution plan must match Agent work-order routes and action graph"
                )
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceReplayRejectsArchivedPipelineNextRuntimeEvidenceContractTampering() {
        val root = Files.createTempDirectory("agent-acceptance-pipeline-next-runtime-contract").toFile()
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
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol, expectedExitCode = 1)
        val outputDir = File(root, "acceptance")
        val installEvidence = writeInstallEvidence(root, File(pipelineDir, "manifest.json"))
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )
            assertEquals(run.output, 1, run.exitCode)

            val manifestFile = File(outputDir, "acceptance_manifest.json")
            val manifest = JSONObject(manifestFile.readText())
            val pipelineArchive = manifest.getJSONObject("pipeline_artifact_archive")
            val nextRuntimeFile = archiveFileFor(
                pipelineArchive,
                "artifacts.agent_next_runtime_evidence_json"
            )
            val nextRuntime = JSONObject(nextRuntimeFile.readText())
            val dashboardPlan = nextRuntime.getJSONArray("dashboard_item_plans")
                .toObjectList()
                .first { it.getJSONArray("required_actions").length() > 0 }
            dashboardPlan.getJSONArray("required_actions").getJSONObject(0)
                .put("scope", "dashboard:tampered")
                .remove("evidence_contract")
            val completionPlan = nextRuntime.getJSONArray("completion_requirement_plans")
                .toObjectList()
                .first { it.getJSONArray("required_actions").length() > 0 }
            completionPlan.remove("evidence_contract")
            completionPlan.getJSONArray("required_actions").getJSONObject(0)
                .put("scope", "completion_audit:tampered")
                .remove("evidence_contract")
            nextRuntime.getJSONArray("completion_failed_requirements").put("ghost_requirement")
            nextRuntime.getJSONArray("failed_watches").put("ghost_watch")
            val pixelPlan = nextRuntime.getJSONArray("watch_plans")
                .toObjectList()
                .first { it.getString("label") == "pixel" }
            pixelPlan.getJSONArray("required_actions")
                .toObjectList()
                .first { it.getString("key") == "mic_always_on" }
                .put("scope", "watch:tampered")
                .remove("evidence_contract")
            nextRuntime.getJSONArray("required_actions")
                .toObjectList()
                .first { it.getString("scope") == "completion_audit" }
                .remove("evidence_contract")
            nextRuntime.getJSONArray("blockers").put("ghost_blocker")
            nextRuntime.getJSONObject("artifact_readiness")
                .put("command_evidence_ready", false)
                .getJSONObject("required_artifacts")
                .put("field_protocol", JSONObject.NULL)
            nextRuntime.put("hard_rules", JSONArray())
            nextRuntime.put("final_runtime_phases", JSONArray().put("tampered phase"))
            nextRuntime.getJSONObject("agent_drive_dispatch_plan")
                .put("payload_entry_count", 0)
            nextRuntime.getJSONObject("field_proof_requirements")
                .put("requirement_count", 0)
                .getJSONArray("requirements")
                .getJSONObject(0)
                .put("required_fields", JSONArray())
            nextRuntime.getJSONObject("agent_work_order")
                .put("action_task_count", 0)
                .getJSONObject("regular_cycle_contract")
                .put("inputs", JSONArray())
            nextRuntime.getJSONObject("agent_skill_execution_plan")
                .put("covered_action_count", 0)
            nextRuntimeFile.writeText(nextRuntime.toString(2))
            updatePipelineArchiveRecord(
                manifest,
                "artifacts.agent_next_runtime_evidence_json",
                nextRuntimeFile
            )
            val pipelineIndex = File(
                manifest.getJSONObject("pipeline_artifact_archive")
                    .getJSONObject("index")
                    .getString("path")
            )
            updateAcceptanceInputRecord(manifest, "pipeline_artifact_archive_index", pipelineIndex)
            manifestFile.writeText(manifest.toString(2))

            val verify = runVerify("--manifest", manifestFile.absolutePath, "--strict")

            assertEquals(verify.output, 1, verify.exitCode)
            assertTrue(
                verify.output.contains(
                    "archived pipeline dashboard next-runtime actions must carry valid evidence contracts"
                )
            )
            assertTrue(
                verify.output.contains(
                    "archived pipeline completion next-runtime actions must carry valid evidence contracts"
                )
            )
            assertTrue(
                verify.output.contains(
                    "archived pipeline watch next-runtime actions must carry valid evidence contracts"
                )
            )
            assertTrue(
                verify.output.contains(
                    "archived pipeline dashboard next-runtime plan actions must match required dashboard actions"
                )
            )
            assertTrue(
                verify.output.contains(
                    "archived pipeline completion next-runtime plan actions must match required completion actions"
                )
            )
            assertTrue(
                verify.output.contains(
                    "archived pipeline completion next-runtime plans must match completion requirements"
                )
            )
            assertTrue(
                verify.output.contains(
                    "archived pipeline next-runtime completion requirements must match accepted pipeline manifest"
                )
            )
            assertTrue(
                verify.output.contains(
                    "archived pipeline next-runtime watch scope must match accepted pipeline manifest"
                )
            )
            assertTrue(
                verify.output.contains(
                    "archived pipeline watch next-runtime plan actions must match required watch actions"
                )
            )
            assertTrue(
                verify.output.contains(
                    "archived pipeline next-runtime required actions must all carry valid evidence contracts"
                )
            )
            assertTrue(
                verify.output.contains(
                    "archived pipeline runtime schedule actions must preserve all evidence contracts"
                )
            )
            assertTrue(
                verify.output.contains(
                    "archived pipeline next-runtime evidence blockers must match accepted pipeline state"
                )
            )
            assertTrue(
                verify.output.contains(
                    "archived pipeline next-runtime artifact readiness must match required artifacts and final-install state"
                )
            )
            assertTrue(
                verify.output.contains(
                    "archived pipeline next-runtime hard rules must preserve mic, Drive, background, stale-export, and Agent authority constraints"
                )
            )
            assertTrue(
                verify.output.contains(
                    "archived pipeline next-runtime final runtime phases must preserve the final evidence protocol"
                )
            )
            assertTrue(
                verify.output.contains(
                    "archived pipeline next-runtime evidence must include a valid Agent regular-cycle work order"
                )
            )
            assertTrue(
                verify.output.contains(
                    "archived pipeline next-runtime skill execution plan must match Agent work-order routes and action graph"
                )
            )
            assertTrue(
                verify.output.contains(
                    "archived pipeline next-runtime Drive dispatch plan must match field-protocol upload manifest and final-install Drive proof contracts"
                )
            )
            assertTrue(
                verify.output.contains(
                    "archived pipeline next-runtime field-proof requirements must preserve every tracker field checklist for Agent"
                )
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceReplayRejectsArchivedPipelineProofBlockerTampering() {
        val root = Files.createTempDirectory("agent-acceptance-pipeline-proof-blockers").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val acceptedManifest = writePipelineManifest(root, "accepted-manifest.json")
        val staleInstallEvidence = writeInstallEvidence(root, acceptedManifest)
        JSONObject(staleInstallEvidence.readText()).also { evidence ->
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
            staleInstallEvidence.writeText(evidence.toString())
        }
        val pipelineDir = writePipelineOutput(
            root,
            pixel,
            watch5,
            commandEvidence,
            fieldProtocol,
            installEvidence = staleInstallEvidence
        )
        val outputDir = File(root, "acceptance")
        val installEvidence = writeInstallEvidence(root, File(pipelineDir, "manifest.json"))
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )
            assertEquals(run.output, 0, run.exitCode)

            val manifestFile = File(outputDir, "acceptance_manifest.json")
            val manifest = JSONObject(manifestFile.readText())
            val pipelineArchive = manifest.getJSONObject("pipeline_artifact_archive")
            val nextRuntimeFile = archiveFileFor(
                pipelineArchive,
                "artifacts.agent_next_runtime_evidence_json"
            )
            val nextRuntime = JSONObject(nextRuntimeFile.readText())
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
            payloadAction.remove("proof_blockers")
            payloadAction.getJSONObject("evidence_contract").remove("proof_blockers")
            nextRuntime.getJSONObject("agent_work_order")
                .getJSONArray("action_tasks")
                .toObjectList()
                .first {
                    it.getString("scope") == "final_install:pixel_watch" &&
                        it.getString("key") == "agent_drive_payload_verified"
                }
                .getJSONObject("contract")
                .remove("proof_blockers")
            nextRuntimeFile.writeText(nextRuntime.toString(2))
            updatePipelineArchiveRecord(
                manifest,
                "artifacts.agent_next_runtime_evidence_json",
                nextRuntimeFile
            )
            val pipelineIndex = File(
                manifest.getJSONObject("pipeline_artifact_archive")
                    .getJSONObject("index")
                    .getString("path")
            )
            updateAcceptanceInputRecord(manifest, "pipeline_artifact_archive_index", pipelineIndex)
            manifestFile.writeText(manifest.toString(2))

            val verify = runVerify("--manifest", manifestFile.absolutePath, "--strict")

            assertEquals(verify.output, 1, verify.exitCode)
            assertTrue(
                verify.output.contains(
                    "archived pipeline final-install proof blockers must match required actions and contracts"
                )
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceRunRejectsLiveTestThatSkippedRequiredFieldProof() {
        val root = Files.createTempDirectory("agent-acceptance-live-weak-field-proof").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol)
        val installEvidence = writeInstallEvidence(root, File(pipelineDir, "manifest.json"))
        val watch5AdbBundle = writeAcceptanceAdbBundleSource(root)
        attachAdbBundleToInstallEvidence(installEvidence, "watch5", watch5AdbBundle)
        val pixelLiveTestEvidence = writeLiveTestEvidence(
            root,
            valid = true,
            label = "pixel",
            family = "pixel_watch"
        )
        val watch5LiveTestEvidence = writeLiveTestEvidence(
            root,
            valid = true,
            fieldProofRequired = false
        )
        val outputDir = File(root, "acceptance")
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--live-test-evidence", pixelLiveTestEvidence.absolutePath,
                "--live-test-evidence", watch5LiveTestEvidence.absolutePath,
                "--require-live-test-evidence",
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val manifest = JSONObject(run.output)
            assertFalse(manifest.getBoolean("overall_complete"))
            assertFalse(manifest.getBoolean("live_test_evidence_valid"))
            assertTrue(
                manifest.getJSONObject("live_test_evidence")
                    .getJSONObject("validation")
                    .getJSONArray("issues")
                    .join("\n")
                    .contains("watch5:valid_without_required_field_proof")
            )
            val nextRuntime = JSONObject(
                File(
                    manifest.getJSONObject("artifacts")
                        .getString("acceptance_next_runtime_evidence_json")
                ).readText()
            )
            val liveAction = nextRuntime.getJSONArray("required_actions")
                .toObjectList()
                .first { it.getString("key") == "live_test_live_test_invalid" }
            assertEquals("final_install:samsung_watch5_pro", liveAction.getString("scope"))
            assertTrue(
                liveAction.getJSONArray("proof_blockers")
                    .join("\n")
                    .contains("live_test_issue:valid_without_required_field_proof")
            )
            val replay = JSONObject(
                File(
                    manifest.getJSONObject("artifacts")
                        .getString("acceptance_replay_verification_json")
                ).readText()
            )
            assertFalse(replay.getBoolean("valid"))
            assertTrue(
                replay.getJSONObject("checks")
                    .getJSONObject("live_test_evidence")
                    .getJSONArray("issues")
                    .join("\n")
                    .contains("watch5:valid_without_required_field_proof")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceRunRejectsLiveTestWithoutCommandTranscript() {
        val root = Files.createTempDirectory("agent-acceptance-live-no-commands").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol)
        val installEvidence = writeInstallEvidence(root, File(pipelineDir, "manifest.json"))
        val watch5AdbBundle = writeAcceptanceAdbBundleSource(root)
        attachAdbBundleToInstallEvidence(installEvidence, "watch5", watch5AdbBundle)
        val pixelLiveTestEvidence = writeLiveTestEvidence(
            root,
            valid = true,
            label = "pixel",
            family = "pixel_watch"
        )
        val watch5LiveTestEvidence = writeLiveTestEvidence(
            root,
            valid = true,
            commandTranscript = false
        )
        val outputDir = File(root, "acceptance")
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--live-test-evidence", pixelLiveTestEvidence.absolutePath,
                "--live-test-evidence", watch5LiveTestEvidence.absolutePath,
                "--require-live-test-evidence",
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val manifest = JSONObject(run.output)
            assertFalse(manifest.getBoolean("overall_complete"))
            assertFalse(manifest.getBoolean("live_test_evidence_valid"))
            assertTrue(
                manifest.getJSONObject("live_test_evidence")
                    .getJSONObject("validation")
                    .getJSONArray("issues")
                    .join("\n")
                    .contains("watch5:commands_missing")
            )
            val nextRuntime = JSONObject(
                File(
                    manifest.getJSONObject("artifacts")
                        .getString("acceptance_next_runtime_evidence_json")
                ).readText()
            )
            val liveAction = nextRuntime.getJSONArray("required_actions")
                .toObjectList()
                .first { it.getString("key") == "live_test_live_test_invalid" }
            assertEquals("final_install:samsung_watch5_pro", liveAction.getString("scope"))
            assertTrue(
                liveAction.getJSONArray("proof_blockers")
                    .join("\n")
                    .contains("live_test_issue:commands_missing")
            )
            val replay = JSONObject(
                File(
                    manifest.getJSONObject("artifacts")
                        .getString("acceptance_replay_verification_json")
                ).readText()
            )
            assertFalse(replay.getBoolean("valid"))
            assertTrue(
                replay.getJSONObject("checks")
                    .getJSONObject("live_test_evidence")
                    .getJSONArray("issues")
                    .join("\n")
                    .contains("watch5:commands_missing")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceRunRejectsLiveTestWithoutAdbBundleSummary() {
        val root = Files.createTempDirectory("agent-acceptance-live-no-bundle-summary").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol)
        val installEvidence = writeInstallEvidence(root, File(pipelineDir, "manifest.json"))
        val watch5AdbBundle = writeAcceptanceAdbBundleSource(root)
        attachAdbBundleToInstallEvidence(installEvidence, "watch5", watch5AdbBundle)
        val pixelLiveTestEvidence = writeLiveTestEvidence(
            root,
            valid = true,
            label = "pixel",
            family = "pixel_watch"
        )
        val watch5LiveTestEvidence = writeLiveTestEvidence(
            root,
            valid = true,
            adbBundleSummary = false
        )
        val outputDir = File(root, "acceptance")
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--live-test-evidence", pixelLiveTestEvidence.absolutePath,
                "--live-test-evidence", watch5LiveTestEvidence.absolutePath,
                "--require-live-test-evidence",
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val manifest = JSONObject(run.output)
            assertFalse(manifest.getBoolean("overall_complete"))
            assertFalse(manifest.getBoolean("live_test_evidence_valid"))
            assertTrue(
                manifest.getJSONObject("live_test_evidence")
                    .getJSONObject("validation")
                    .getJSONArray("issues")
                    .join("\n")
                    .contains("watch5:adb_bundle_summary_missing")
            )
            val nextRuntime = JSONObject(
                File(
                    manifest.getJSONObject("artifacts")
                        .getString("acceptance_next_runtime_evidence_json")
                ).readText()
            )
            val liveAction = nextRuntime.getJSONArray("required_actions")
                .toObjectList()
                .first { it.getString("key") == "live_test_live_test_invalid" }
            assertEquals("final_install:samsung_watch5_pro", liveAction.getString("scope"))
            assertTrue(
                liveAction.getJSONArray("proof_blockers")
                    .join("\n")
                    .contains("live_test_issue:adb_bundle_summary_missing")
            )
            val replay = JSONObject(
                File(
                    manifest.getJSONObject("artifacts")
                        .getString("acceptance_replay_verification_json")
                ).readText()
            )
            assertFalse(replay.getBoolean("valid"))
            assertTrue(
                replay.getJSONObject("checks")
                    .getJSONObject("live_test_evidence")
                    .getJSONArray("issues")
                    .join("\n")
                    .contains("watch5:adb_bundle_summary_missing")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceRunCarriesBlockedGalaxyLiveTestIntoAgentRecoveryPlan() {
        val root = Files.createTempDirectory("agent-acceptance-live-blocked").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol)
        val installEvidence = writeInstallEvidence(root, File(pipelineDir, "manifest.json"))
        val watch5AdbBundle = writeAcceptanceAdbBundleSource(root)
        attachAdbBundleToInstallEvidence(installEvidence, "watch5", watch5AdbBundle)
        val pixelLiveTestEvidence = writeLiveTestEvidence(
            root,
            valid = true,
            label = "pixel",
            family = "pixel_watch"
        )
        val watch5LiveTestEvidence = writeLiveTestEvidence(root, valid = false)
        val outputDir = File(root, "acceptance")
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--live-test-evidence", pixelLiveTestEvidence.absolutePath,
                "--live-test-evidence", watch5LiveTestEvidence.absolutePath,
                "--require-live-test-evidence",
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val manifest = JSONObject(run.output)
            assertFalse(manifest.getBoolean("overall_complete"))
            assertTrue(manifest.getBoolean("completion_audit_complete"))
            assertTrue(manifest.getBoolean("final_install_evidence_valid"))
            assertFalse(manifest.getBoolean("live_test_evidence_valid"))
            assertTrue(manifest.getBoolean("live_test_evidence_required"))
            assertArchiveContains(manifest.getJSONObject("acceptance_input_archive"), "live_test_evidence_json_1")
            assertArchiveContains(manifest.getJSONObject("acceptance_input_archive"), "live_test_evidence_json_2")
            val nextRuntime = JSONObject(
                File(
                    manifest.getJSONObject("artifacts")
                        .getString("acceptance_next_runtime_evidence_json")
                ).readText()
            )
            assertTrue(nextRuntime.getJSONArray("blockers").join("\n").contains("live_test_evidence_failed"))
            assertEquals(2, nextRuntime.getJSONObject("live_test_evidence").getInt("count"))
            assertEquals(1, nextRuntime.getJSONObject("live_test_evidence").getInt("valid_count"))
            assertEquals(1, nextRuntime.getJSONObject("live_test_evidence").getInt("failed_count"))
            assertEquals(
                "adb_port_closed",
                nextRuntime.getJSONObject("live_test_evidence")
                    .getJSONArray("items")
                    .toObjectList()
                    .first { !it.getBoolean("valid") }
                    .getString("blocking_condition")
            )
            assertTrue(
                nextRuntime.getJSONObject("artifact_readiness")
                    .getBoolean("live_test_evidence_failed")
            )
            val liveAction = nextRuntime.getJSONArray("required_actions")
                .toObjectList()
                .first { it.getString("key") == "live_test_adb_port_closed" }
            assertEquals("final_install:samsung_watch5_pro", liveAction.getString("scope"))
            assertEquals("adb_preflight", liveAction.getString("phase"))
            assertTrue(
                liveAction.getJSONArray("proof_blockers")
                    .join("\n")
                    .contains("live_test_blocking_condition:adb_port_closed")
            )
            assertTrue(
                liveAction.getJSONArray("proof_blockers")
                    .join("\n")
                    .contains("live_test_recovery_action:re_enable_wireless_debugging_or_use_current_connect_port")
            )
            val replay = JSONObject(
                File(
                    manifest.getJSONObject("artifacts")
                        .getString("acceptance_replay_verification_json")
                ).readText()
            )
            assertTrue(
                replay.getJSONObject("checks")
                    .getJSONObject("acceptance_next_runtime_evidence")
                    .getJSONObject("live_test_evidence")
                    .getBoolean("valid")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceReplayRejectsDeferredFinalInstallCheckTampering() {
        val root = Files.createTempDirectory("agent-acceptance-deferred-install-checks").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol)
        val outputDir = File(root, "acceptance")
        val installEvidence = writeAdbUnreachableInstallEvidence(root, File(pipelineDir, "manifest.json"))
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )
            assertEquals(run.output, 1, run.exitCode)

            val manifestFile = File(outputDir, "acceptance_manifest.json")
            val manifest = JSONObject(manifestFile.readText())
            val nextRuntimeFile = File(
                manifest.getJSONObject("artifacts")
                    .getString("acceptance_next_runtime_evidence_json")
            )
            val nextRuntime = JSONObject(nextRuntimeFile.readText())
            assertTrue(
                nextRuntime.getJSONObject("final_install_deferred_device_checks")
                    .getJSONObject("samsung_watch5_pro")
                    .getJSONArray("checks")
                    .join("\n")
                    .contains("installed")
            )
            val deferred = nextRuntime.getJSONObject("final_install_deferred_device_checks")
                .getJSONObject("samsung_watch5_pro")
            assertEquals(
                "action__final_install_samsung_watch5_pro__adb_connect_failed__failed",
                deferred.getString("blocked_by_action_id")
            )
            assertTrue(
                deferred.getJSONArray("deferred_action_ids")
                    .join("\n")
                    .contains("action__final_install_samsung_watch5_pro__installed__failed")
            )
            val preflightAction = nextRuntime.getJSONArray("required_actions")
                .toObjectList()
                .first { it.getString("action_id") == deferred.getString("blocked_by_action_id") }
            assertTrue(
                preflightAction.getJSONArray("proof_blockers")
                    .join("\n")
                    .contains("adb_connect_failure_kind:connection_refused")
            )
            assertTrue(
                preflightAction.getJSONArray("proof_blockers")
                    .join("\n")
                    .contains("adb_connect_recovery_action:re_enable_wireless_debugging_or_use_current_connect_port")
            )
            assertTrue(
                preflightAction.getJSONArray("unblocks_action_ids")
                    .join("\n")
                    .contains("action__final_install_samsung_watch5_pro__installed__failed")
            )
            assertEquals(
                deferred.getJSONArray("checks").length(),
                preflightAction.getInt("blocked_check_count")
            )
            val graph = nextRuntime.getJSONObject("agent_action_graph")
            assertEquals("agent_action_dependency_graph", graph.getString("role"))
            assertTrue(
                graph.getJSONArray("edges")
                    .join("\n")
                    .contains("action__final_install_samsung_watch5_pro__installed__failed")
            )
            val skillPlan = nextRuntime.getJSONObject("agent_skill_execution_plan")
            assertTrue(
                skillPlan.getJSONArray("deferred_action_ids")
                    .join("\n")
                    .contains("action__final_install_samsung_watch5_pro__installed__failed")
            )
            assertTrue(
                skillPlan.getJSONArray("skill_invocations")
                    .join("\n")
                    .contains("action__final_install_samsung_watch5_pro__installed__failed")
            )
            val deferredNode = graph.getJSONArray("nodes")
                .toObjectList()
                .first {
                    it.getString("action_id") ==
                        "action__final_install_samsung_watch5_pro__installed__failed"
                }
            assertEquals("deferred_final_install_check", deferredNode.getString("node_type"))
            assertEquals(
                "action__final_install_samsung_watch5_pro__adb_connect_failed__failed",
                deferredNode.getJSONArray("blocked_by_action_ids").getString(0)
            )
            nextRuntime.put("final_install_deferred_device_checks", JSONObject())
            nextRuntime.getJSONObject("agent_action_graph").put("edges", JSONArray())
            nextRuntime.getJSONObject("agent_skill_execution_plan")
                .put("deferred_action_ids", JSONArray())
                .put("deferred_action_count", 0)
            nextRuntimeFile.writeText(nextRuntime.toString(2))

            val verify = runVerify("--manifest", manifestFile.absolutePath, "--strict")

            assertEquals(verify.output, 1, verify.exitCode)
            assertTrue(
                verify.output.contains(
                    "acceptance next-runtime deferred final-install checks must match failed device checks"
                )
            )
            assertTrue(
                verify.output.contains(
                    "acceptance next-runtime action graph must match required actions and deferred dependencies"
                )
            )
            assertTrue(
                verify.output.contains(
                    "acceptance next-runtime skill execution plan must match Agent work-order routes and action graph"
                )
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceReplayRejectsActionGraphEdgeMetadataTampering() {
        val root = Files.createTempDirectory("agent-acceptance-action-graph-edge").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol)
        val outputDir = File(root, "acceptance")
        val installEvidence = writeAdbUnreachableInstallEvidence(root, File(pipelineDir, "manifest.json"))
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )
            assertEquals(run.output, 1, run.exitCode)

            val manifestFile = File(outputDir, "acceptance_manifest.json")
            val manifest = JSONObject(manifestFile.readText())
            val nextRuntimeFile = File(
                manifest.getJSONObject("artifacts")
                    .getString("acceptance_next_runtime_evidence_json")
            )
            val nextRuntime = JSONObject(nextRuntimeFile.readText())
            val edges = nextRuntime.getJSONObject("agent_action_graph").getJSONArray("edges")
            assertTrue(edges.length() > 0)
            edges.getJSONObject(0)
                .put("scope", "watch:samsung_watch5_pro")
                .put("key", "forged_edge_scope")
            nextRuntimeFile.writeText(nextRuntime.toString(2))

            val verify = runVerify("--manifest", manifestFile.absolutePath, "--strict")

            assertEquals(verify.output, 1, verify.exitCode)
            assertTrue(
                verify.output.contains(
                    "acceptance next-runtime action graph must match required actions and deferred dependencies"
                )
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceReplayRejectsArchivedPipelineDeferredFinalInstallCheckTampering() {
        val root = Files.createTempDirectory("agent-acceptance-pipeline-deferred-install").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val acceptedManifest = writePipelineManifest(root, "accepted-manifest.json")
        val staleInstallEvidence = writeAdbUnreachableInstallEvidence(root, acceptedManifest)
        val pipelineDir = writePipelineOutput(
            root,
            pixel,
            watch5,
            commandEvidence,
            fieldProtocol,
            installEvidence = staleInstallEvidence
        )
        val outputDir = File(root, "acceptance")
        val installEvidence = writeInstallEvidence(root, File(pipelineDir, "manifest.json"))
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )
            assertEquals(run.output, 0, run.exitCode)

            val manifestFile = File(outputDir, "acceptance_manifest.json")
            val manifest = JSONObject(manifestFile.readText())
            val pipelineArchive = manifest.getJSONObject("pipeline_artifact_archive")
            val nextRuntimeFile = archiveFileFor(
                pipelineArchive,
                "artifacts.agent_next_runtime_evidence_json"
            )
            val nextRuntime = JSONObject(nextRuntimeFile.readText())
            assertTrue(
                nextRuntime.getJSONObject("final_install_deferred_device_checks")
                    .getJSONObject("samsung_watch5_pro")
                    .getJSONArray("checks")
                    .join("\n")
                    .contains("installed")
            )
            val deferred = nextRuntime.getJSONObject("final_install_deferred_device_checks")
                .getJSONObject("samsung_watch5_pro")
            assertEquals(
                "action__final_install_samsung_watch5_pro__adb_connect_failed__failed",
                deferred.getString("blocked_by_action_id")
            )
            assertTrue(
                deferred.getJSONArray("deferred_action_ids")
                    .join("\n")
                    .contains("action__final_install_samsung_watch5_pro__installed__failed")
            )
            val preflightAction = nextRuntime.getJSONArray("required_actions")
                .toObjectList()
                .first { it.getString("action_id") == deferred.getString("blocked_by_action_id") }
            assertTrue(
                preflightAction.getJSONArray("unblocks_action_ids")
                    .join("\n")
                    .contains("action__final_install_samsung_watch5_pro__installed__failed")
            )
            val graph = nextRuntime.getJSONObject("agent_action_graph")
            assertTrue(
                graph.getJSONArray("edges")
                    .join("\n")
                    .contains("action__final_install_samsung_watch5_pro__installed__failed")
            )
            val skillPlan = nextRuntime.getJSONObject("agent_skill_execution_plan")
            assertTrue(
                skillPlan.getJSONArray("deferred_action_ids")
                    .join("\n")
                    .contains("action__final_install_samsung_watch5_pro__installed__failed")
            )
            assertTrue(
                skillPlan.getJSONArray("skill_invocations")
                    .join("\n")
                    .contains("action__final_install_samsung_watch5_pro__installed__failed")
            )
            nextRuntime.put("final_install_deferred_device_checks", JSONObject())
            nextRuntime.getJSONObject("agent_action_graph").put("edges", JSONArray())
            nextRuntime.getJSONObject("agent_skill_execution_plan")
                .put("deferred_action_ids", JSONArray())
                .put("deferred_action_count", 0)
            nextRuntimeFile.writeText(nextRuntime.toString(2))
            updatePipelineArchiveRecord(
                manifest,
                "artifacts.agent_next_runtime_evidence_json",
                nextRuntimeFile
            )
            val pipelineIndex = File(
                manifest.getJSONObject("pipeline_artifact_archive")
                    .getJSONObject("index")
                    .getString("path")
            )
            updateAcceptanceInputRecord(manifest, "pipeline_artifact_archive_index", pipelineIndex)
            manifestFile.writeText(manifest.toString(2))

            val verify = runVerify("--manifest", manifestFile.absolutePath, "--strict")

            assertEquals(verify.output, 1, verify.exitCode)
            assertTrue(
                verify.output.contains(
                    "archived pipeline deferred final-install checks must match failed device checks"
                )
            )
            assertTrue(
                verify.output.contains(
                    "archived pipeline next-runtime action graph must match required actions and deferred dependencies"
                )
            )
            assertTrue(
                verify.output.contains(
                    "archived pipeline next-runtime skill execution plan must match Agent work-order routes and action graph"
                )
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceRunRejectsFinalInstallEvidenceWhenBuildingFreshPipeline() {
        val root = Files.createTempDirectory("agent-acceptance-fresh-pipeline-with-install").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val manifest = writePipelineManifest(root, "manifest.json")
        val installEvidence = writeInstallEvidence(root, manifest)
        val outputDir = File(root, "acceptance")
        try {
            val run = runAcceptance(
                "--summary-json",
                "--watch", "pixel=${pixel.absolutePath}",
                "--watch", "watch5=${watch5.absolutePath}",
                "--primary", "watch5",
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )

            assertEquals(run.output, 2, run.exitCode)
            assertTrue(run.output.contains("--final-install-evidence is pinned to an existing pipeline manifest"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun acceptanceRunRejectsMissingPipelineArtifactArchive() {
        val root = Files.createTempDirectory("agent-acceptance-missing-pipeline-artifact").toFile()
        val pixel = writeSummary(root, "pixel", summary(model = "Google Pixel Watch 3", samsung = false))
        val watch5 = writeSummary(root, "watch5", summary(model = "SM-R920", samsung = true))
        val commandEvidence = writeCommandEvidence(root)
        val fieldProtocol = writeFieldProtocol(root)
        val pipelineDir = writePipelineOutput(root, pixel, watch5, commandEvidence, fieldProtocol)
        val installEvidence = writeInstallEvidence(root, File(pipelineDir, "manifest.json"))
        val outputDir = File(root, "acceptance")
        File(pipelineDir, "multi_watch_readiness.json").delete()
        try {
            val run = runAcceptance(
                "--pipeline-dir", pipelineDir.absolutePath,
                "--command-evidence", commandEvidence.absolutePath,
                "--field-protocol", fieldProtocol.absolutePath,
                "--final-install-evidence", installEvidence.absolutePath,
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val manifest = JSONObject(run.output)
            assertFalse(manifest.getBoolean("overall_complete"))
            assertFalse(manifest.getBoolean("pipeline_artifact_archive_valid"))
            val archiveIndex = manifest.getJSONObject("pipeline_artifact_archive")
                .getJSONObject("index")
            assertTrue(File(archiveIndex.getString("path")).isFile)
            assertTrue(
                manifest.getJSONObject("pipeline_artifact_archive")
                    .getJSONArray("missing")
                    .toString()
                    .contains("artifacts.multi_watch_readiness_json")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    private fun runAcceptance(vararg args: String): RunResult {
        val script = File("../skills/clawhark-watch/scripts/agent_acceptance_run.py").absoluteFile
        return runProcess(
            description = "Agent acceptance run",
            timeoutSeconds = 30,
            command = listOf("python3", script.path) + args.toList()
        )
    }

    private fun runVerify(vararg args: String): RunResult {
        val script = File("../skills/clawhark-watch/scripts/agent_acceptance_verify.py").absoluteFile
        return runProcess(
            description = "Agent acceptance verifier",
            timeoutSeconds = 20,
            command = listOf("python3", script.path) + args.toList()
        )
    }

    private fun updateAcceptanceInputRecord(manifest: JSONObject, key: String, file: File) {
        val inputArchive = manifest.getJSONObject("acceptance_input_archive")
        updateFileRecord(inputArchive.getJSONArray("files"), key, file)
        val inputIndexRecord = inputArchive.getJSONObject("index")
        val inputIndexFile = File(inputIndexRecord.getString("path"))
        val inputIndex = JSONObject(inputIndexFile.readText())
        updateFileRecord(inputIndex.getJSONArray("files"), key, file)
        inputIndexFile.writeText(inputIndex.toString(2))
        inputIndexRecord.put("sha256", sha256(inputIndexFile))
        inputIndexRecord.put("bytes", inputIndexFile.length())
    }

    private fun updatePipelineArchiveRecord(manifest: JSONObject, key: String, file: File) {
        val pipelineArchive = manifest.getJSONObject("pipeline_artifact_archive")
        updateFileRecord(pipelineArchive.getJSONArray("files"), key, file)
        val pipelineIndexRecord = pipelineArchive.getJSONObject("index")
        val pipelineIndexFile = File(pipelineIndexRecord.getString("path"))
        val pipelineIndex = JSONObject(pipelineIndexFile.readText())
        updateFileRecord(pipelineIndex.getJSONArray("files"), key, file)
        pipelineIndexFile.writeText(pipelineIndex.toString(2))
        pipelineIndexRecord.put("sha256", sha256(pipelineIndexFile))
        pipelineIndexRecord.put("bytes", pipelineIndexFile.length())
    }

    private fun updateFileRecord(files: JSONArray, key: String, file: File) {
        for (index in 0 until files.length()) {
            val record = files.getJSONObject(index)
            if (record.getString("key") == key) {
                record.put("sha256", sha256(file))
                record.put("bytes", file.length())
                return
            }
        }
        throw AssertionError("Archive did not contain $key: $files")
    }

    private fun archiveFileFor(archive: JSONObject, key: String): File {
        return File(archiveFileRecordFor(archive, key).getString("path"))
    }

    private fun archiveFileRecordFor(archive: JSONObject, key: String): JSONObject {
        val files = archive.getJSONArray("files")
        for (index in 0 until files.length()) {
            val file = files.getJSONObject(index)
            if (file.getString("key") == key) {
                return file
            }
        }
        throw AssertionError("Archive did not contain $key: $files")
    }

    private fun assertArchiveContains(archive: JSONObject, key: String) {
        val record = archiveFileRecordFor(archive, key)
        val archived = archiveFileFor(archive, key)
        assertTrue("$key archive missing", archived.isFile)
        assertTrue("$key archive empty", record.getLong("bytes") > 0L)
        assertEquals(sha256(archived), record.getString("sha256"))
    }

    private fun writePipelineOutput(
        root: File,
        pixel: File,
        watch5: File,
        commandEvidence: File,
        fieldProtocol: File,
        outputDirArg: String = File(root, "pipeline").absolutePath,
        expectedExitCode: Int = 0,
        installEvidence: File? = null
    ): File {
        val pipelineDir = File(root, "pipeline")
        val script = File("../skills/clawhark-watch/scripts/agent_export_pipeline.py").absoluteFile
        val args = mutableListOf(
            "python3",
            script.path,
            "--summary-json",
            "--strict",
            "--require-family", "pixel_watch",
            "--require-family", "samsung_watch5_pro",
            "--primary", "watch5",
            "--verification-json", commandEvidence.absolutePath,
            "--field-protocol", fieldProtocol.absolutePath,
            "--output-dir", outputDirArg,
            "--watch", "pixel=${pixel.absolutePath}",
            "--watch", "watch5=${watch5.absolutePath}"
        )
        if (installEvidence != null) {
            args += listOf("--install-evidence", installEvidence.absolutePath)
        }
        val run = runProcess(
            description = "Agent export pipeline",
            timeoutSeconds = 10,
            command = args
        )
        assertEquals(run.output, expectedExitCode, run.exitCode)
        return pipelineDir
    }

    private fun relativeToRepo(file: File): String {
        val repoRoot = File("..").canonicalFile.toPath()
        return repoRoot.relativize(file.canonicalFile.toPath()).toString()
    }

    private fun writeSummary(root: File, name: String, summary: JSONObject): File {
        val file = File(root, "$name.summary.json")
        file.writeText(summary.toString())
        return file
    }

    private fun writeCommandEvidence(root: File): File {
        val file = File(root, "command-evidence.json")
        file.writeText(
            JSONObject()
                .put("schema_version", 1)
                .put("role", "clawhark_command_evidence")
                .put("preset", "final-local-gate")
                .put("repo_root", File("..").canonicalFile.absolutePath)
                .put("repo_state", repoState())
                .put("all_passed", true)
                .put("commands", finalGateCommands())
                .toString()
        )
        return file
    }

    private fun repoState(): JSONObject {
        return currentRepoState()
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

    private fun writeInstallEvidence(root: File, manifest: File): File {
        val file = File(root, "final-install-evidence.json")
        val manifestSha = sha256(manifest)
        file.writeText(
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
                        .put(device("pixel_watch", hrv = false, manifest.absolutePath, manifestSha))
                        .put(device("samsung_watch5_pro", hrv = true, manifest.absolutePath, manifestSha))
                )
                .toString()
        )
        return file
    }

    private fun writeLiveTestEvidence(
        root: File,
        valid: Boolean,
        label: String = "watch5",
        family: String = "samsung_watch5_pro",
        fieldProofRequired: Boolean = true,
        fieldProofValid: Boolean = valid,
        tapWatchfaceRequested: Boolean = true,
        finalInstallValid: Boolean = valid,
        commandTranscript: Boolean = valid,
        adbBundleSummary: Boolean = valid,
        installMode: String = if (family == "pixel_watch") "adb_apks" else "watch5_predeploy",
        selectedSerial: String = if (family == "pixel_watch") "192.0.2.10:43913" else "192.0.2.20:44763"
    ): File {
        val result = if (valid) "pass" else "blocked"
        val file = File(root, "$label-live-test-$result.json")
        val validation = JSONObject()
            .put("valid", valid)
            .put("adb_ready", valid)
            .put("install_requested", true)
            .put("install_attempted", valid)
            .put("force_upload_requested", true)
            .put("force_upload_attempted", valid)
            .put("adb_bundle_valid", valid)
            .put("adb_bundle_smoke_valid", valid)
            .put("field_proof_required", fieldProofRequired)
            .put("field_proof_valid", fieldProofValid)
            .put("final_install_valid", finalInstallValid)
            .put("final_install_component_valid", valid)
        val body = JSONObject()
            .put("schema_version", 1)
            .put("role", "agent_galaxy_live_test")
            .put("label", label)
            .put("family", family)
            .put("host", "192.0.2.20")
            .put("known_ports", JSONArray().put(44763).put(43913).put(38939))
            .put("install_mode", installMode)
            .put("selected_serial", selectedSerial)
            .put("adb_ready", valid)
            .put("install_requested", true)
            .put("install_attempted", valid)
            .put("force_upload_requested", true)
            .put("force_upload_attempted", valid)
            .put("tap_watchface_requested", tapWatchfaceRequested)
            .put("field_proof_required", fieldProofRequired)
            .put("adb_bundle_valid", valid)
            .put("final_install_valid", finalInstallValid)
            .put("final_install_component_valid", valid)
        if (commandTranscript) {
            body.put("commands", liveTestCommands(label, family, installMode, selectedSerial))
        }
        if (adbBundleSummary) {
            val bundle = writeAcceptanceAdbBundleSource(root, "$label-live-adb-bundle", family = family)
            val bundleManifest = File(bundle, "adb_bundle_manifest.json")
            val liveFinalInstallEvidence = writeLiveFinalInstallEvidence(root, label, family)
            val liveFinalInstallStdout = writeLiveFinalInstallStdout(root, label, liveFinalInstallEvidence)
            body
                .put("adb_bundle_dir", bundle.absolutePath)
                .put("adb_bundle_manifest", bundleManifest.absolutePath)
                .put("adb_bundle_manifest_sha256", sha256(bundleManifest))
                .put("final_install_evidence", liveFinalInstallEvidence.absolutePath)
                .put("final_install_evidence_sha256", sha256(liveFinalInstallEvidence))
                .put("final_install_stdout", liveFinalInstallStdout.absolutePath)
                .put("final_install_stdout_sha256", sha256(liveFinalInstallStdout))
            body.put("adb_bundle_summary", liveTestAdbBundleSummary(family, fieldProofValid))
        }
        if (!valid) {
            body
                .put("blocking_condition", "adb_port_closed")
                .put("recovery_action", "re_enable_wireless_debugging_or_use_current_connect_port")
            validation
                .put("blocking_condition", "adb_port_closed")
                .put("recovery_action", "re_enable_wireless_debugging_or_use_current_connect_port")
        }
        body.put("validation", validation)
        file.writeText(body.toString())
        return file
    }

    private fun liveTestAdbBundleSummary(family: String, fieldProofValid: Boolean): JSONObject {
        val fieldProofStatus = if (fieldProofValid) "pass" else "fail"
        val failingIds = if (fieldProofValid) JSONArray() else JSONArray().put("battery_attribution_every_runtime_row")
        val finalSoakChecks = JSONObject()
            .put("duration_at_least_16h", true)
            .put("battery_target_runtime_at_least_16h", true)
            .put("battery_observed_drain_present", true)
            .put("battery_observed_drain_at_or_below_16h_max", true)
            .put("battery_observed_runtime_at_least_target", true)
            .put("battery_meets_16h_target", true)
            .put("battery_projected_runtime_at_least_target", true)
        val smokeChecks = JSONObject()
            .put("summary_present", true)
            .put("mic_always_on", true)
            .put("drive_account", true)
            .put("drive_manifest", true)
            .put("drive_background", true)
            .put("live_heart_rate", true)
            .put("hrv_to_ability", true)
            .put("hrv_scored_stress", true)
            .put("package_versions_current", true)
            .put("agent_executor_contract", true)
            .put("watchface_decision_trace", true)
            .put("movement_false_positive_audited", true)
        return JSONObject()
            .put("summary_present", true)
            .put("family", family)
            .put("duration_hours", 16.1)
            .put("field_proof_valid", fieldProofValid)
            .put("field_proof_status", fieldProofStatus)
            .put("field_proof_reported_status", fieldProofStatus)
            .put("field_proof_requirement_count", 18)
            .put("field_proof_expected_requirement_count", 18)
            .put("field_proof_failing_requirement_ids", failingIds)
            .put("field_proof_warning_requirement_ids", JSONArray())
            .put("field_proof_missing_requirement_ids", JSONArray())
            .put("field_proof_shape_issues", JSONArray())
            .put("smoke_checks", smokeChecks)
            .put("smoke_valid", fieldProofValid)
            .put("missing_smoke_checks", JSONArray())
            .put("final_soak_checks", finalSoakChecks)
            .put("final_soak_valid", true)
            .put("missing_final_soak_checks", JSONArray())
            .put(
                "missing_perfection_proof",
                if (fieldProofValid) JSONArray() else JSONArray().put("field_proof:battery_attribution_every_runtime_row")
            )
    }

    private fun writeLiveFinalInstallEvidence(root: File, label: String, family: String): File {
        val file = File(root, "$label-live-final-install-evidence.json")
        val pipelineManifest = File(root, "pipeline/manifest.json")
        assertTrue("live final-install test fixture needs a pipeline manifest", pipelineManifest.isFile)
        val manifestSha = sha256(pipelineManifest)
        val hrv = family == "samsung_watch5_pro"
        val device = device(family, hrv, pipelineManifest.absolutePath, manifestSha)
            .put("label", label)
        file.writeText(
            JSONObject()
                .put("role", "clawhark_final_install_evidence")
                .put("schema_version", 1)
                .put("app_package", "ai.etti.clawhark")
                .put("watchface_package", "ai.etti.clawhark.face")
                .put("pipeline_manifest", pipelineManifest.absolutePath)
                .put("pipeline_manifest_sha256", manifestSha)
                .put("pipeline_overall_ready", true)
                .put("devices", JSONArray().put(device))
                .toString()
        )
        return file
    }

    private fun writeLiveFinalInstallStdout(root: File, label: String, evidence: File): File {
        val file = File(root, "$label-live-final-install-stdout.json")
        file.writeText(
            JSONObject()
                .put("evidence", JSONObject(evidence.readText()))
                .put(
                    "validation",
                    JSONObject()
                        .put("valid", true)
                        .put("component_valid", true)
                        .put("device_count", 1)
                )
                .toString()
        )
        return file
    }

    private fun liveTestCommands(
        label: String,
        family: String,
        installMode: String,
        selectedSerial: String
    ): JSONArray {
        val installCommand = if (family == "pixel_watch" || installMode == "adb_apks") {
            liveCommand(
                "adb direct APK install $selectedSerial",
                listOf(
                    "adb", "-s", selectedSerial, "install", "-r",
                    "app/build/outputs/apk/debug/app-debug.apk",
                    "adb", "-s", selectedSerial, "install", "-r",
                    "watchface/build/outputs/apk/debug/watchface-debug.apk"
                )
            ).put(
                "commands",
                JSONArray()
                    .put(
                        liveCommand(
                            "adb -s $selectedSerial install -r app/build/outputs/apk/debug/app-debug.apk",
                            listOf(
                                "adb", "-s", selectedSerial, "install", "-r",
                                "app/build/outputs/apk/debug/app-debug.apk"
                            )
                        )
                    )
                    .put(
                        liveCommand(
                            "adb -s $selectedSerial install -r watchface/build/outputs/apk/debug/watchface-debug.apk",
                            listOf(
                                "adb", "-s", selectedSerial, "install", "-r",
                                "watchface/build/outputs/apk/debug/watchface-debug.apk"
                            )
                        )
                    )
            )
        } else {
            liveCommand(
                "bash skills/clawhark-watch/scripts/watch5_pro_predeploy.sh --serial $selectedSerial --require-device --install --require-hrv-runtime",
                listOf(
                    "bash",
                    "skills/clawhark-watch/scripts/watch5_pro_predeploy.sh",
                    "--serial",
                    selectedSerial,
                    "--require-device",
                    "--install",
                    "--require-hrv-runtime"
                )
            )
        }
        return JSONArray()
            .put(installCommand)
            .put(
                liveCommand(
                    "adb -s $selectedSerial shell am start -n ai.etti.clawhark/.MainActivity -a ai.etti.clawhark.FORCE_UPLOAD",
                    listOf(
                        "adb",
                        "-s",
                        selectedSerial,
                        "shell",
                        "am",
                        "start",
                        "-n",
                        "ai.etti.clawhark/.MainActivity",
                        "-a",
                        "ai.etti.clawhark.FORCE_UPLOAD"
                    )
                )
            )
            .put(
                liveCommand(
                    "python3 skills/clawhark-watch/scripts/agent_adb_bundle.py --analyze --strict --tap-watchface",
                    listOf(
                        "python3",
                        "skills/clawhark-watch/scripts/agent_adb_bundle.py",
                        "--serial",
                        selectedSerial,
                        "--adb",
                        "adb",
                        "--output-dir",
                        "/tmp/adb_bundle",
                        "--analyze",
                        "--strict",
                        "--tap-watchface"
                    )
                )
            )
            .put(
                liveCommand(
                    "python3 skills/clawhark-watch/scripts/agent_final_install_evidence.py --probe-adb --adb-bundle --format json --tap-watchface",
                    listOf(
                        "python3",
                        "skills/clawhark-watch/scripts/agent_final_install_evidence.py",
                        "--pipeline-dir",
                        "/tmp/pipeline",
                        "--device",
                        "$label=$family",
                        "--serial",
                        "$label=$selectedSerial",
                        "--adb",
                        "adb",
                        "--probe-adb",
                        "--adb-bundle",
                        "$label=/tmp/adb_bundle",
                        "--output",
                        "/tmp/final_install_evidence.json",
                        "--format",
                        "json",
                        "--tap-watchface"
                    )
                )
            )
    }

    private fun liveCommand(name: String, argv: List<String>): JSONObject {
        return JSONObject()
            .put("name", name)
            .put("argv", JSONArray(argv))
            .put("exit_code", 0)
            .put("stdout", "")
            .put("stderr", "")
    }

    private fun attachAdbBundleToInstallEvidence(installEvidence: File, label: String, bundleDir: File) {
        val evidence = JSONObject(installEvidence.readText())
        val devices = evidence.getJSONArray("devices")
        for (index in 0 until devices.length()) {
            val device = devices.getJSONObject(index)
            if (device.optString("label") != label) {
                continue
            }
            device.getJSONObject("adb_probe")
                .put("adb_probe_source_kind", "adb_bundle")
                .put("adb_bundle_dir", bundleDir.absolutePath)
                .put("adb_bundle_manifest", File(bundleDir, "adb_bundle_manifest.json").absolutePath)
                .put("adb_bundle_manifest_sha256", sha256(File(bundleDir, "adb_bundle_manifest.json")))
                .put("adb_bundle_manifest_readable", true)
                .put("adb_bundle_manifest_valid", true)
                .put("adb_bundle_fresh", true)
                .put("adb_bundle_max_age_minutes", 120)
            installEvidence.writeText(evidence.toString())
            return
        }
        throw AssertionError("device $label not found in install evidence")
    }

    private fun writeAcceptanceAdbBundleSource(
        root: File,
        name: String = "watch5-adb-bundle",
        family: String = "samsung_watch5_pro"
    ): File {
        val bundle = File(root, name).apply { mkdirs() }
        val statusDir = File(bundle, "status").apply { mkdirs() }
        val logsDir = File(bundle, "logs").apply { mkdirs() }
        val clawharkStatus = File(statusDir, "clawhark_status.json").apply { writeText("{}") }
        val healthLatest = File(statusDir, "health_latest.json").apply { writeText("{}") }
        val backgroundMeta = File(statusDir, "agent_face_background.meta.json").apply { writeText("{}") }
        val background = File(statusDir, "agent_face_background").apply { writeBytes(ByteArray(64) { 1 }) }
        val logFile = File(logsDir, "clawhark.log").apply {
            writeText("active ClawHark runtime log\n")
        }
        val appPath = File(bundle, "pm-path-ai.etti.clawhark.txt").apply {
            writeText("package:/data/app/ai.etti.clawhark/base.apk\n")
        }
        val facePath = File(bundle, "pm-path-ai.etti.clawhark.face.txt").apply {
            writeText("package:/data/app/ai.etti.clawhark.face/base.apk\n")
        }
        val appPackage = File(bundle, "package-ai.etti.clawhark.txt").apply {
            writeText("Package [ai.etti.clawhark] versionCode=29 versionName=1.4.0\n")
        }
        val facePackage = File(bundle, "package-ai.etti.clawhark.face.txt").apply {
            writeText("Package [ai.etti.clawhark.face] versionCode=29 versionName=1.4.0\n")
        }
        val wallpaper = File(bundle, "dumpsys-wallpaper.txt").apply {
            writeText("ai.etti.clawhark.face\n")
        }
        val audio = File(bundle, "dumpsys-audio.txt").apply {
            writeText("source client=MIC pack:ai.etti.clawhark\nsilenced:false\n")
        }
        val settingsRotation = File(bundle, "settings-rotation.txt").apply { writeText("0\n0\n") }
        val cmdRotation = File(bundle, "cmd-window-user-rotation.txt").apply { writeText("lock 0\n") }
        val displays = File(bundle, "dumpsys-window-displays.txt").apply {
            writeText("mDisplayRotation=ROTATION_0\n")
        }
        val screencap = File(bundle, "screencap.png").apply {
            writeBytes(
                byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1)
            )
        }
        val tapActivity = File(bundle, "watchface-tap-activity.txt").apply {
            writeText("mResumedActivity: ActivityRecord{ai.etti.clawhark/.MainActivity}\n")
        }
        val model = if (family == "pixel_watch") "Google Pixel Watch 3" else "SM-R920"
        val summaryFile = File(bundle, "summary.json").apply {
            writeText(summary(model = model, samsung = family == "samsung_watch5_pro").toString())
        }
        File(bundle, "adb_bundle_manifest.json").writeText(
            JSONObject()
                .put("role", "clawhark_adb_bundle")
                .put("schema_version", 1)
                .put("serial", "watch5")
                .put("package", "ai.etti.clawhark")
                .put("watchface_package", "ai.etti.clawhark.face")
                .put("collected_at_ms", 1779743000000L)
                .put("tap_watchface_requested", true)
                .put("tap_watchface_collected", true)
                .put(
                    "analysis",
                    JSONObject()
                        .put("exit_code", 0)
                        .put("summary_path", "summary.json")
                        .put("summary_bytes", summaryFile.length())
                        .put("summary_sha256", sha256(summaryFile))
                )
                .put("collection_errors", JSONArray())
                .put("collection_warnings", JSONArray())
                .put(
                    "status_files",
                    JSONArray()
                        .put(
                            adbBundleFileEntry(
                                clawharkStatus,
                                "status/clawhark_status.json",
                                devicePath = "files/status/clawhark_status.json"
                            )
                        )
                        .put(
                            adbBundleFileEntry(
                                healthLatest,
                                "status/health_latest.json",
                                devicePath = "files/status/health_latest.json"
                            )
                        )
                        .put(
                            adbBundleFileEntry(
                                backgroundMeta,
                                "status/agent_face_background.meta.json",
                                devicePath = "files/status/agent_face_background.meta.json"
                            )
                        )
                )
                .put(
                    "binary_status_files",
                    JSONArray()
                        .put(
                            adbBundleFileEntry(
                                background,
                                "status/agent_face_background",
                                devicePath = "files/status/agent_face_background"
                            )
                        )
                )
                .put(
                    "log_files",
                    JSONArray()
                        .put(
                            adbBundleFileEntry(
                                logFile,
                                "logs/clawhark.log",
                                devicePath = "files/logs/clawhark.log"
                            )
                        )
                )
                .put(
                    "runtime_dumps",
                    JSONArray()
                        .put(
                            adbBundleFileEntry(
                                appPath,
                                "pm-path-ai.etti.clawhark.txt",
                                command = "pm path ai.etti.clawhark"
                            )
                        )
                        .put(
                            adbBundleFileEntry(
                                facePath,
                                "pm-path-ai.etti.clawhark.face.txt",
                                command = "pm path ai.etti.clawhark.face"
                            )
                        )
                        .put(
                            adbBundleFileEntry(
                                appPackage,
                                "package-ai.etti.clawhark.txt",
                                command = "dumpsys package ai.etti.clawhark"
                            )
                        )
                        .put(
                            adbBundleFileEntry(
                                facePackage,
                                "package-ai.etti.clawhark.face.txt",
                                command = "dumpsys package ai.etti.clawhark.face"
                            )
                        )
                        .put(
                            adbBundleFileEntry(
                                wallpaper,
                                "dumpsys-wallpaper.txt",
                                command = "dumpsys wallpaper"
                            )
                        )
                        .put(
                            adbBundleFileEntry(
                                audio,
                                "dumpsys-audio.txt",
                                command = "dumpsys audio"
                            )
                        )
                        .put(
                            adbBundleFileEntry(
                                settingsRotation,
                                "settings-rotation.txt",
                                command = "settings get system accelerometer_rotation; settings get system user_rotation"
                            )
                        )
                        .put(
                            adbBundleFileEntry(
                                cmdRotation,
                                "cmd-window-user-rotation.txt",
                                command = "cmd window user-rotation"
                            )
                        )
                        .put(
                            adbBundleFileEntry(
                                displays,
                                "dumpsys-window-displays.txt",
                                command = "dumpsys window displays"
                            )
                        )
                        .put(
                            adbBundleFileEntry(
                                screencap,
                                "screencap.png",
                                command = "exec-out screencap -p"
                            )
                        )
                        .put(
                            adbBundleFileEntry(
                                tapActivity,
                                "watchface-tap-activity.txt",
                                command = "dumpsys activity activities"
                            )
                        )
                )
                .put("validation", JSONObject().put("valid", true).put("failures", JSONArray()))
                .toString()
        )
        return bundle
    }

    private fun adbBundleFileEntry(
        file: File,
        bundlePath: String,
        devicePath: String? = null,
        command: String? = null
    ): JSONObject {
        val entry = JSONObject()
            .put("bundle_path", bundlePath)
            .put("bytes", file.length())
            .put("sha256", sha256(file))
        if (devicePath != null) {
            entry.put("device_path", devicePath)
        }
        if (command != null) {
            entry.put("command", command)
        }
        return entry
    }

    private fun writeAdbUnreachableInstallEvidence(root: File, manifest: File): File {
        val file = File(root, "final-install-evidence-adb-unreachable.json")
        val manifestSha = sha256(manifest)
        val devices = JSONArray()
            .put(device("pixel_watch", hrv = false, manifest.absolutePath, manifestSha))
            .put(device("samsung_watch5_pro", hrv = true, manifest.absolutePath, manifestSha))
        val watch5 = devices.getJSONObject(1)
        val adbProbe = watch5.getJSONObject("adb_probe")
        val adbCheckedFields = listOf(
            "installed",
            "watchface_package_installed",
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
        )
        adbCheckedFields.forEach { field ->
            watch5.put(field, false)
            watch5.put("${field}_source", "adb_probe")
            adbProbe.put(field, false)
        }
        adbProbe
            .put("adb_reachable", false)
            .put("adb_serial", "192.0.2.20:44763")
            .put("probe_error", "adb_connect_failed")
            .put("adb_connect_exit_code", 124)
            .put("adb_connect_failure_kind", "connection_refused")
            .put("adb_connect_recovery_action", "re_enable_wireless_debugging_or_use_current_connect_port")
            .put("adb_connect_host", "192.0.2.20")
            .put("adb_connect_port", 44763)
            .put("adb_connect_port_open", false)
        file.writeText(
            JSONObject()
                .put("schema_version", 1)
                .put("role", "clawhark_final_install_evidence")
                .put("app_package", "ai.etti.clawhark")
                .put("watchface_package", "ai.etti.clawhark.face")
                .put("pipeline_manifest", manifest.absolutePath)
                .put("pipeline_manifest_sha256", manifestSha)
                .put("pipeline_overall_ready", true)
                .put("devices", devices)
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

    private fun device(family: String, hrv: Boolean, manifestPath: String, manifestSha: String): JSONObject {
        val label = if (family == "samsung_watch5_pro") "watch5" else "pixel"
        val device = JSONObject()
            .put("label", label)
            .put("family", family)
            .put("installed", true)
            .put("watchface_package_installed", true)
            .put("package_versions_current", true)
            .put("watchface_selected", true)
            .put("tested", true)
            .put("mic_unsilenced", true)
            .put("drive_upload_verified", true)
            .put("watchface_opens_clawhark", true)
            .put("agent_executor_contract_verified", true)
            .put("watchface_decision_trace_verified", true)
            .put("agent_drive_payload_verified", true)
            .put("agent_watchface_plan_verified", true)
            .put("agent_drive_background_verified", true)
            .put("rotation_locked", true)
            .put("post_install_pipeline_manifest", manifestPath)
            .put("post_install_pipeline_manifest_sha256", manifestSha)
            .put("post_install_pipeline_overall_ready", true)
            .put("hrv_verified", hrv)
            .put(
                "adb_probe",
                JSONObject()
                    .put("installed", true)
                    .put("app_package_installed", true)
                    .put("app_package_path_readable", true)
                    .put("app_package_path_exact_package", true)
                    .put("watchface_package_installed", true)
                    .put("watchface_package_path_readable", true)
                    .put("watchface_package_path_exact_package", true)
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
                    .put("watchface_selected", true)
                    .put("watchface_selection_readable", true)
                    .put("watchface_selection_kind", "clawhark_package")
                    .put("watchface_selected_package", "ai.etti.clawhark.face")
                    .put("mic_unsilenced", true)
                    .put("status_readable", true)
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
                    .put("watchface_opens_clawhark", true)
                    .put("watchface_tap_activity_readable", true)
                    .put("watchface_tap_activity_exact_package", true)
                    .put("watchface_tap_activity_resumed_marker", true)
                    .put("watchface_tap_activity_line_count", 1)
                    .put("agent_executor_contract_verified", true)
                    .put("watch_executor_role", "DirectAgentExecutor")
                    .put("agent_execution_owner", "Agent")
                    .put("agent_execution_outcome", "ExecuteAgent")
                    .put("agent_execution_reason", "agent_primary_decision")
                    .put("agent_executed_mode", "focus")
                    .put("agent_execution_evidence_present", true)
                    .put("agent_execution_evidence_count", 3)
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
                    .put("agent_drive_payload_verified", true)
                    .put("agent_face_file_readable", true)
                    .put("agent_drive_payload_blockers", JSONArray())
                    .put("agent_drive_payload_diagnostics", drivePayloadProbeDiagnostics())
                    .put("agent_watchface_plan_verified", true)
                    .put("agent_watchface_plan_blockers", JSONArray())
                    .put("agent_watchface_plan_diagnostics", watchfacePlanProbeDiagnostics())
                    .put("agent_drive_background_verified", true)
                    .put("rotation_locked", true)
                    .put("rotation_settings_readable", true)
                    .put("rotation_accelerometer_disabled", true)
                    .put("rotation_user_rotation_zero", true)
                    .put("rotation_user_rotation_locked", true)
                    .put("background_metadata_readable", true)
                    .put("background_file_present", true)
                    .put("agent_face_background_drive_file_name", "pineapple.png")
                    .put("background_metadata_drive_file_name", "pineapple.png")
                    .put("background_file_bytes", 64)
                    .put("background_metadata_drive_size_bytes", 64)
                    .put("background_metadata_drive_file_id_present", true)
                    .put("background_metadata_drive_modified_time_present", true)
                    .put("background_metadata_cached_at_ms", 90_000L)
                    .put("background_file_matches_drive_size", true)
                    .put("hrv_verified", hrv)
                    .put("health_readable", hrv)
            )
        listOf(
            "installed",
            "watchface_package_installed",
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
        if (hrv) {
            device.put("hrv_verified_source", "post_install_pipeline_matrix")
        }
        return device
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

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
        return digest.joinToString("") { "%02x".format(it) }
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
                    .put("account_rows", 8)
                    .put("account_identity_error_kinds", JSONObject())
                    .put("error_kinds", JSONObject())
                    .put("manifest_rows", 4)
                    .put("manifest_verified_true", 4)
                    .put("manifest_success_false", 0)
                    .put("manifest_verified_false", 0)
                    .put("manifest_operations", JSONObject().put("health_upload", 1).put("recording_upload", 4))
                    .put("manifest_kinds", JSONObject().put("agent_face_background", 1))
                    .put("manifest_local_bytes_by_operation", JSONObject().put("recording_upload", 32_000_000))
                    .put("background_status", JSONObject().put("verified", true))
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
            .put("heart_rate", JSONObject().put("rows", 60).put("events_per_hour", 60.0))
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
                    .put("biking_face_rows", 2)
                    .put("zone2_exact_heart_rate_rows", 2)
                    .put("zone2_target_band_rows", 2)
                    .put("zone2_guidance_rows", 2)
                    .put("zone2_payload_target_rows", 2)
                    .put("zone2_runtime_rows", 2)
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
                    .put("allowed_autonomy_complete_rows", 64)
                    .put("never_allowed_complete_rows", 64)
                    .put("must_report_overlay_true", 64)
                    .put("mic_contract_capturing_true", 64)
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
            )
            .put(
                "agent_update_bundle",
                updateBundle()
            )
            .put("agent_overlay_audit", JSONObject().put("rows", 4).put("authority_true", 4))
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
            .put("contract_ready", true)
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
        val outputFile = Files.createTempFile("agent-acceptance-script", ".log").toFile()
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
