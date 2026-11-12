package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import java.nio.file.Files
import java.util.concurrent.TimeUnit

class AgentPayloadContractScriptTest {
    @Test
    fun payloadContractValidatesEveryFieldProtocolPayload() {
        val root = Files.createTempDirectory("agent-payload-contract-protocol").toFile()
        val outputDir = File(root, "protocol")
        try {
            val protocol = runProtocol(
                "--output-dir", outputDir.absolutePath,
                "--updated-at-ms", "123456"
            )
            assertEquals(protocol.output, 0, protocol.exitCode)

            val run = runContract("--protocol", outputDir.absolutePath, "--strict")

            assertEquals(run.output, 0, run.exitCode)
            val result = JSONObject(run.output)
            assertTrue(result.getBoolean("valid"))
            assertEquals("agent_payload_contract_validation", result.getString("role"))
            assertTrue(
                result.getJSONObject("required_control_fields")
                    .toString()
                    .contains("execute_agent_with_jit_overlay_and_safety_feedback")
            )
            assertEquals(10, result.getInt("payload_count"))

            val payloads = result.getJSONArray("payloads")
            for (index in 0 until payloads.length()) {
                val report = payloads.getJSONObject(index)
                assertTrue(report.getString("label"), report.getBoolean("valid"))
                assertTrue(report.getInt("root_visible_line_count") >= 3)
                val integrity = report.getJSONObject("control_plane_integrity")
                assertTrue(integrity.getBoolean("payload_fingerprint_verified"))
                assertTrue(integrity.getString("decision_id").startsWith("agent-123456-"))
                assertEquals(1, integrity.getInt("payload_schema_version"))
                val directives = report.getJSONObject("standing_directives")
                assertEquals(6, directives.getInt("count"))
                assertTrue(
                    directives.getJSONArray("names")
                        .join("\n")
                        .contains("always_on_microphone")
                )
                assertTrue(
                    directives.getJSONArray("feedback_keys")
                        .join("\n")
                        .contains("directive-drive-control-plane-integrity")
                )
                assertTrue(
                    directives.getJSONArray("canonical_feedback_keys")
                        .join("\n")
                        .contains("directive-battery-16h")
                )
                val batterySignals = directives.getJSONObject("required_signals_by_name")
                    .getJSONArray("battery_16h")
                    .join("\n")
                assertTrue(batterySignals.contains("adaptive_battery_plan"))
                assertTrue(batterySignals.contains("mic_governor_preserved"))
                assertTrue(batterySignals.contains("mic_runtime_proven"))
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun payloadContractRejectsStandingDirectiveLearningChannelDrift() {
        val root = Files.createTempDirectory("agent-payload-contract-directives").toFile()
        val outputDir = File(root, "protocol")
        try {
            val protocol = runProtocol(
                "--output-dir", outputDir.absolutePath,
                "--updated-at-ms", "123456"
            )
            assertEquals(protocol.output, 0, protocol.exitCode)
            val protocolFile = outputDir.resolve("field_protocol.json")
            val protocolJson = JSONObject(protocolFile.readText())
            val payload = protocolJson.getJSONObject("payloads")
                .getJSONObject("drive_background_contract")
            val directives = payload.getJSONArray("standing_directives")
            for (index in 0 until directives.length()) {
                val directive = directives.getJSONObject(index)
                if (directive.getString("name") == "battery_16h") {
                    directive.put("feedback_key", "wrong-battery-key")
                    directive.put(
                        "required_signals",
                        JSONArray().put("observed_drain_percent_per_hour")
                    )
                }
            }
            protocolFile.writeText(protocolJson.toString(2))

            val run = runContract("--protocol", outputDir.absolutePath, "--strict")

            assertEquals(run.output, 1, run.exitCode)
            assertTrue(run.output.contains("feedback_key must be directive-battery-16h"))
            assertTrue(
                run.output.contains(
                    "required_signals missing canonical signals for battery_16h"
                )
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun payloadContractRejectsMissingControlMetadataAndSparseCopy() {
        val root = Files.createTempDirectory("agent-payload-contract-reject").toFile()
        val payload = File(root, "agent_face.json")
        try {
            payload.writeText(
                JSONObject()
                    .put("headline", "Too sparse")
                    .put("message", "Missing executor contract")
                    .put("updated_at_ms", 123456)
                    .put("priority", 80)
                    .put("priority_reason", "Companion picked this")
                    .put("feedback_key", "missing-control")
                    .put("watchface_lines", JSONArray().put("Only one line"))
                    .toString()
            )

            val run = runContract("--file", payload.absolutePath, "--strict")

            assertEquals(run.output, 1, run.exitCode)
            assertTrue(run.output.contains("decision_authority must be Agent"))
            assertTrue(run.output.contains("payload_schema_version must be 1"))
            assertTrue(run.output.contains("payload_fingerprint is required"))
            assertTrue(run.output.contains("watchface_lines must contain at least 3 distinct visible lines"))
            assertTrue(run.output.contains("standing_directives is required"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun payloadContractNormalizesMarkdownFencedAgentFaceJsonFile() {
        val root = Files.createTempDirectory("agent-payload-contract-fenced").toFile()
        val payload = File(root, "agent_face.json")
        try {
            val helperRun = runPayloadHelper(
                "--headline", "Drive sync fixed",
                "--message", "Agent command arrived wrapped but valid.",
                "--priority-reason", "Normalize wrapped Drive JSON before contract validation.",
                "--feedback-key", "payload-contract-fenced-json",
                "--watchface-line", "Drive sync fixed",
                "--watchface-line", "Wrapped JSON valid",
                "--watchface-line", "Agent stays boss",
                "--watchface-line", "Mic stays on"
            )
            assertEquals(helperRun.output, 0, helperRun.exitCode)
            payload.writeText("Agent decision:\n```json\n${helperRun.output}\n```\n")

            val run = runContract("--file", payload.absolutePath, "--strict")

            assertEquals(run.output, 0, run.exitCode)
            val report = JSONObject(run.output)
                .getJSONArray("payloads")
                .getJSONObject(0)
            assertTrue(report.getBoolean("valid"))
            assertTrue(
                report.getJSONObject("control_plane_integrity")
                    .getBoolean("payload_fingerprint_verified")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun payloadHelperNormalizesDoubleEncodedAgentFaceJsonFile() {
        val root = Files.createTempDirectory("agent-payload-helper-double-encoded").toFile()
        val payload = File(root, "agent_face.json")
        try {
            val helperRun = runPayloadHelper(
                "--headline", "Drive sync fixed",
                "--message", "Double encoded payload still executes.",
                "--priority-reason", "Normalize double encoded Drive JSON before helper validation.",
                "--feedback-key", "payload-helper-double-encoded-json",
                "--watchface-line", "Drive sync fixed",
                "--watchface-line", "Double JSON valid",
                "--watchface-line", "Agent stays boss",
                "--watchface-line", "Mic stays on"
            )
            assertEquals(helperRun.output, 0, helperRun.exitCode)
            payload.writeText(JSONObject.quote(helperRun.output))

            val run = runPayloadHelper("--file", payload.absolutePath)

            assertEquals(run.output, 0, run.exitCode)
            val normalized = JSONObject(run.output)
            assertEquals("Agent", normalized.getString("decision_authority"))
            assertTrue(normalized.getString("payload_fingerprint").length == 64)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun driveRootPrepublishAllowsValidPayloadAndDriveBackground() {
        val root = Files.createTempDirectory("agent-payload-drive-root-valid").toFile()
        val outputDir = File(root, "protocol")
        val driveRoot = File(root, "drive-root")
        try {
            val protocol = runProtocol(
                "--output-dir", outputDir.absolutePath,
                "--updated-at-ms", "123456"
            )
            assertEquals(protocol.output, 0, protocol.exitCode)
            driveRoot.mkdirs()
            outputDir.resolve("drive_background_contract.json")
                .copyTo(File(driveRoot, "agent_face.json"))
            outputDir.resolve("agent_face_background.png")
                .copyTo(File(driveRoot, "agent_face_background.png"))
            val payload = File(driveRoot, "agent_face.json")
            val background = File(driveRoot, "agent_face_background.png")
            File(root, "drive-root-search.json").writeText(
                JSONObject()
                    .put(
                        "files",
                        JSONArray()
                            .put(
                                JSONObject()
                                    .put("name", "agent_face.json")
                                    .put("id", "active-agent-face")
                                    .put("modifiedTime", "2026-05-30T08:15:00.000Z")
                                    .put("size", payload.length().toString())
                            )
                            .put(
                                JSONObject()
                                    .put("name", "agent_face_background.png")
                                    .put("id", "active-background")
                                    .put("modifiedTime", "2026-05-30T08:15:01.000Z")
                                    .put("size", background.length().toString())
                            )
                    )
                    .toString()
            )

            val run = runContract(
                "--drive-root", driveRoot.absolutePath,
                "--require-background",
                "--strict"
            )

            assertEquals(run.output, 0, run.exitCode)
            val result = JSONObject(run.output)
            assertTrue(result.getBoolean("valid"))
            val preflight = result.getJSONObject("drive_root_preflight")
            assertTrue(preflight.getBoolean("safe_to_publish"))
            assertEquals("agent_face_background.png", preflight.getString("referenced_background_file"))
            assertEquals(0, preflight.getJSONArray("oversize_background_files").length())
            assertTrue(preflight.getJSONArray("agent_actions").join("\n").contains("publish_allowed"))
            val active = preflight.getJSONObject("active_command_manifest")
            assertEquals("agent_active_drive_command_manifest", active.getString("role"))
            assertEquals("ready", active.getString("status"))
            assertTrue(active.getBoolean("ready"))
            assertEquals("Agent", active.getString("decision_authority"))
            assertEquals("Drive", active.getString("control_plane"))
            assertEquals("executor_only", active.getString("watch_role"))
            assertEquals(
                "execute_agent_with_jit_overlay_and_safety_feedback",
                active.getString("executor_boundary")
            )
            assertEquals(
                "active-agent-face",
                active.getJSONObject("agent_face_json").getString("drive_file_id")
            )
            assertEquals(
                "active-background",
                active.getJSONObject("referenced_background").getString("drive_file_id")
            )
            assertEquals(
                payload.length(),
                active.getJSONObject("agent_face_json").getLong("local_size_bytes")
            )
            assertTrue(active.getJSONObject("agent_face_json").has("local_sha256"))
            assertTrue(
                active.getJSONObject("standing_directives")
                    .getJSONArray("names")
                    .length() > 0
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun driveRootPrepublishRejectsOversizeBackgroundBeforePublish() {
        val root = Files.createTempDirectory("agent-payload-drive-root-oversize").toFile()
        val outputDir = File(root, "protocol")
        val driveRoot = File(root, "drive-root")
        try {
            val protocol = runProtocol(
                "--output-dir", outputDir.absolutePath,
                "--updated-at-ms", "123456"
            )
            assertEquals(protocol.output, 0, protocol.exitCode)
            driveRoot.mkdirs()
            outputDir.resolve("drive_background_contract.json")
                .copyTo(File(driveRoot, "agent_face.json"))
            File(driveRoot, "agent_face_background.png").writeBytes(ByteArray(1_048_577) { 1 })

            val run = runContract(
                "--drive-root", driveRoot.absolutePath,
                "--require-background",
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            assertTrue(run.output.contains("safe_to_publish"))
            assertTrue(run.output.contains("Drive background files must be resized or replaced before publish"))
            assertTrue(run.output.contains("referenced background_image agent_face_background.png exceeds 1048576 bytes"))
            assertTrue(run.output.contains("resize_or_replace_oversize_drive_backgrounds_before_publish"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun driveRootPrepublishRejectsDuplicateDriveListingNamesBeforePublish() {
        val root = Files.createTempDirectory("agent-payload-drive-root-duplicates").toFile()
        val outputDir = File(root, "protocol")
        val driveRoot = File(root, "drive-root")
        try {
            val protocol = runProtocol(
                "--output-dir", outputDir.absolutePath,
                "--updated-at-ms", "123456"
            )
            assertEquals(protocol.output, 0, protocol.exitCode)
            driveRoot.mkdirs()
            val payload = File(driveRoot, "agent_face.json")
            outputDir.resolve("drive_background_contract.json")
                .copyTo(payload)
            val background = File(driveRoot, "agent_face_background.png")
            outputDir.resolve("agent_face_background.png")
                .copyTo(background)
            File(root, "drive-root-search.json").writeText(
                JSONObject()
                    .put(
                        "files",
                        JSONArray()
                            .put(
                                JSONObject()
                                    .put("name", "agent_face.json")
                                    .put("id", "old-agent-face")
                                    .put("modifiedTime", "2026-05-28T10:00:00.000Z")
                                    .put("size", payload.length().toString())
                            )
                            .put(
                                JSONObject()
                                    .put("name", "agent_face.json")
                                    .put("id", "new-agent-face")
                                    .put("modifiedTime", "2026-05-29T20:35:39.783Z")
                                    .put("size", (payload.length() + 1).toString())
                            )
                            .put(
                                JSONObject()
                                    .put("name", "agent_face_background.png")
                                    .put("id", "background-old")
                                    .put("modifiedTime", "2026-05-28T10:00:00.000Z")
                                    .put("size", background.length().toString())
                            )
                            .put(
                                JSONObject()
                                    .put("name", "agent_face_background.png")
                                    .put("id", "background-new")
                                    .put("modifiedTime", "2026-05-29T20:35:39.783Z")
                                    .put("size", (background.length() + 1).toString())
                            )
                    )
                    .toString()
            )

            val run = runContract(
                "--drive-root", driveRoot.absolutePath,
                "--require-background",
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val result = JSONObject(run.output)
            val preflight = result.getJSONObject("drive_root_preflight")
            assertTrue(preflight.getBoolean("drive_root_search_present"))
            assertEquals(2, preflight.getInt("drive_root_duplicate_name_count"))
            assertEquals(2, preflight.getInt("agent_face_json_drive_search_count"))
            assertEquals("new-agent-face", preflight.getString("latest_agent_face_json_drive_file_id"))
            val driveSearchCandidates = preflight.getJSONObject("drive_root_search")
                .getJSONObject("candidates_by_name")
            assertEquals(
                "new-agent-face",
                driveSearchCandidates.getJSONArray("agent_face.json")
                    .getJSONObject(0)
                    .getString("id")
            )
            assertEquals(
                "old-agent-face",
                driveSearchCandidates.getJSONArray("agent_face.json")
                    .getJSONObject(1)
                    .getString("id")
            )
            assertFalse(preflight.getBoolean("agent_face_json_size_matches_latest_drive_search"))
            assertEquals(2, preflight.getInt("referenced_background_drive_search_count"))
            assertEquals(
                "background-new",
                preflight.getString("latest_referenced_background_drive_file_id")
            )
            assertFalse(preflight.getBoolean("referenced_background_size_matches_latest_drive_search"))
            val cleanup = preflight.getJSONObject("drive_root_cleanup_plan")
            assertEquals("cleanup_required", cleanup.getString("status"))
            assertTrue(
                cleanup.getJSONArray("required_actions")
                    .join("\n")
                    .contains("archive_duplicate_drive_root_files_except_keep_candidates")
            )
            assertTrue(
                cleanup.getJSONArray("required_actions")
                    .join("\n")
                    .contains("refresh_local_agent_face_json_from_newest_drive_candidate")
            )
            assertTrue(
                cleanup.getJSONArray("required_actions")
                    .join("\n")
                    .contains("refresh_local_referenced_background_from_newest_drive_candidate")
            )
            assertEquals(
                "new-agent-face",
                cleanup.getJSONObject("canonical_agent_face_json").getString("id")
            )
            assertFalse(cleanup.getJSONObject("canonical_agent_face_json").getBoolean("local_size_matches"))
            assertEquals(
                "background-new",
                cleanup.getJSONObject("referenced_background").getString("id")
            )
            assertEquals(2, cleanup.getJSONObject("referenced_background").getInt("candidate_count"))
            val active = preflight.getJSONObject("active_command_manifest")
            assertEquals("cleanup_required", active.getString("status"))
            assertFalse(active.getBoolean("ready"))
            assertEquals(
                "new-agent-face",
                active.getJSONObject("agent_face_json").getString("drive_file_id")
            )
            assertTrue(
                active.getJSONArray("cleanup_required_actions")
                    .join("\n")
                    .contains("archive_duplicate_drive_root_files_except_keep_candidates")
            )
            val duplicateActions = cleanup.getJSONArray("duplicate_name_actions")
            assertEquals(
                "new-agent-face",
                duplicateActions.getJSONObject(0).getJSONObject("keep").getString("id")
            )
            assertEquals(
                "old-agent-face",
                duplicateActions.getJSONObject(0).getJSONArray("archive").getJSONObject(0).getString("id")
            )
            assertTrue(run.output.contains("exactly one active agent_face.json"))
            assertTrue(run.output.contains("Drive background filenames must be unique"))
            assertTrue(run.output.contains("does not match the newest Drive listing candidate by size"))
            assertTrue(run.output.contains("local referenced background_image agent_face_background.png"))
            assertTrue(run.output.contains("remove_or_archive_duplicate_drive_root_names_before_publish"))
            assertTrue(run.output.contains("refresh_local_referenced_background_from_newest_drive_candidate"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun publishStagedAgentFaceScriptRejectsInvalidPayloadBeforeAdb() {
        val root = Files.createTempDirectory("agent-publish-staged-invalid").toFile()
        try {
            val payload = File(root, "agent_face.json")
            payload.writeText(
                JSONObject()
                    .put("headline", "Invalid")
                    .put("message", "Missing Agent executor envelope")
                    .put("updated_at_ms", 123456)
                    .toString()
            )
            val fakeAdb = installFakeAdb(root)

            val run = runPublishStagedScript(
                root = root,
                payload = payload,
                fakeAdbDir = fakeAdb.first,
                "--serial", "fake-watch",
                "--payload", payload.absolutePath,
                "--no-background"
            )

            assertEquals(run.output, 2, run.exitCode)
            assertTrue(run.output.contains("decision_authority must be Agent"))
            assertTrue(run.output.contains("standing_directives is required"))
            assertFalse(fakeAdb.second.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun publishStagedAgentFaceScriptRejectsUnsafeBackgroundNameBeforeAdb() {
        val root = Files.createTempDirectory("agent-publish-staged-unsafe-background").toFile()
        try {
            val payload = File(root, "agent_face.json")
            val helperRun = runPayloadHelper(
                "--headline", "Unsafe background",
                "--message", "Reject path-like background names.",
                "--priority-reason", "Publish script unsafe background regression.",
                "--feedback-key", "publish-script-unsafe-background-test",
                "--watchface-line", "Agent image",
                "--watchface-line", "Unsafe path",
                "--watchface-line", "Reject local",
                "--watchface-line", "Mic stays on"
            )
            assertEquals(helperRun.output, 0, helperRun.exitCode)
            val json = JSONObject(helperRun.output)
                .put("background_image", "../pineapple.png")
            payload.writeText(json.toString())
            val fakeAdb = installFakeAdb(root)

            val run = runPublishStagedScript(
                root = root,
                payload = payload,
                fakeAdbDir = fakeAdb.first,
                "--serial", "fake-watch",
                "--payload", payload.absolutePath
            )

            assertEquals(run.output, 2, run.exitCode)
            assertTrue(run.output.contains("background_image"))
            assertFalse(fakeAdb.second.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun publishStagedAgentFaceScriptRejectsDiagnosticWatchfaceCopyBeforeAdb() {
        val root = Files.createTempDirectory("agent-publish-staged-diagnostic-copy").toFile()
        try {
            val payload = File(root, "agent_face.json")
            val helperRun = runPayloadHelper(
                "--print-watch5-priority-smoke",
                "--watch5-priority-smoke-phase",
                "selected",
                "--smoke-updated-at-ms",
                "1000000"
            )
            assertEquals(helperRun.output, 0, helperRun.exitCode)
            payload.writeText(helperRun.output)
            val fakeAdb = installFakeAdb(root)

            val run = runPublishStagedScript(
                root = root,
                payload = payload,
                fakeAdbDir = fakeAdb.first,
                "--serial", "fake-watch",
                "--payload", payload.absolutePath,
                "--no-background"
            )

            assertEquals(run.output, 2, run.exitCode)
            assertTrue(run.output.contains("diagnostic watchface copy refused"))
            assertTrue(run.output.contains("Priority smoke"))
            assertFalse(fakeAdb.second.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun publishStagedAgentFaceScriptAllowsDiagnosticWatchfaceCopyOnlyWithExplicitFlag() {
        val root = Files.createTempDirectory("agent-publish-staged-diagnostic-copy-allowed").toFile()
        try {
            val payload = File(root, "agent_face.json")
            val helperRun = runPayloadHelper(
                "--print-watch5-priority-smoke",
                "--watch5-priority-smoke-phase",
                "selected",
                "--smoke-updated-at-ms",
                "1000000"
            )
            assertEquals(helperRun.output, 0, helperRun.exitCode)
            payload.writeText(helperRun.output)
            val fakeAdb = installFakeAdb(root)

            val run = runPublishStagedScript(
                root = root,
                payload = payload,
                fakeAdbDir = fakeAdb.first,
                "--serial", "fake-watch",
                "--payload", payload.absolutePath,
                "--no-background",
                "--allow-diagnostic-watchface-copy",
                "--timeout", "5"
            )

            assertEquals(run.output, 0, run.exitCode)
            assertTrue(run.output.contains("Agent Face Drive publish verified on watch"))
            assertTrue(fakeAdb.second.readText().contains("files/field_control/agent_face.json"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun publishStagedAgentFaceScriptPublishesNeutralPayloadWithoutBackgroundStage() {
        val root = Files.createTempDirectory("agent-publish-staged-neutral").toFile()
        try {
            val payload = File(root, "agent_face.json")
            val helperRun = runPayloadHelper(
                "--headline", "Agent online",
                "--message", "Drive control ready.",
                "--priority-reason", "Publish script neutral payload regression.",
                "--feedback-key", "publish-script-neutral-test",
                "--watchface-line", "Agent online",
                "--watchface-line", "Drive ready",
                "--watchface-line", "Uploads verified",
                "--watchface-line", "Mic stays on"
            )
            assertEquals(helperRun.output, 0, helperRun.exitCode)
            payload.writeText(helperRun.output)
            val fakeAdb = installFakeAdb(root)

            val run = runPublishStagedScript(
                root = root,
                payload = payload,
                fakeAdbDir = fakeAdb.first,
                "--serial", "fake-watch",
                "--payload", payload.absolutePath,
                "--no-background",
                "--timeout", "5"
            )

            assertEquals(run.output, 0, run.exitCode)
            assertTrue(run.output.contains("Agent Face Drive publish verified on watch"))
            val adbLog = fakeAdb.second.readText()
            assertTrue(adbLog.contains("get-state"))
            assertTrue(adbLog.contains("files/field_control/agent_face.json"))
            assertFalse(adbLog.contains("files/field_control/agent_face_background.png"))
            assertFalse(adbLog.contains("files/field_control/pineapple.png"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun publishStagedAgentFaceScriptNormalizesWrappedPayloadBeforeHashProof() {
        val root = Files.createTempDirectory("agent-publish-staged-wrapped").toFile()
        try {
            val payload = File(root, "agent_face.json")
            val helperRun = runPayloadHelper(
                "--headline", "Agent online",
                "--message", "Wrapped Drive command remains executable.",
                "--priority-reason", "Publish script wrapped payload regression.",
                "--feedback-key", "publish-script-wrapped-test",
                "--watchface-line", "Agent online",
                "--watchface-line", "Wrapped JSON valid",
                "--watchface-line", "Uploads verified",
                "--watchface-line", "Mic stays on"
            )
            assertEquals(helperRun.output, 0, helperRun.exitCode)
            payload.writeText("```json\n${helperRun.output}\n```")
            val fakeAdb = installFakeAdb(root)

            val run = runPublishStagedScriptWithExpectedSha(
                root = root,
                payload = payload,
                fakeAdbDir = fakeAdb.first,
                expectedSha = sha256Text(helperRun.output),
                "--serial", "fake-watch",
                "--payload", payload.absolutePath,
                "--no-background",
                "--timeout", "5"
            )

            assertEquals(run.output, 0, run.exitCode)
            assertTrue(run.output.contains("Agent Face Drive publish verified on watch"))
            assertTrue(fakeAdb.second.readText().contains("files/field_control/agent_face.json"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun publishStagedAgentFaceScriptStagesReferencedBackgroundByDriveFileName() {
        val root = Files.createTempDirectory("agent-publish-staged-background").toFile()
        try {
            val payload = File(root, "agent_face.json")
            val background = File(root, "pineapple.png")
            background.writeBytes(ByteArray(128) { index -> index.toByte() })
            val helperRun = runPayloadHelper(
                "--headline", "Agent background",
                "--message", "Use the Drive image.",
                "--priority-reason", "Publish script background payload regression.",
                "--feedback-key", "publish-script-background-test",
                "--background-image", "pineapple.png",
                "--watchface-line", "Agent image",
                "--watchface-line", "Drive pineapple",
                "--watchface-line", "No local image",
                "--watchface-line", "Mic stays on"
            )
            assertEquals(helperRun.output, 0, helperRun.exitCode)
            payload.writeText(helperRun.output)
            val fakeAdb = installFakeAdb(root)

            val run = runPublishStagedScript(
                root = root,
                payload = payload,
                fakeAdbDir = fakeAdb.first,
                "--serial", "fake-watch",
                "--payload", payload.absolutePath,
                "--background", background.absolutePath,
                "--timeout", "5"
            )

            assertEquals(run.output, 0, run.exitCode)
            val adbLog = fakeAdb.second.readText()
            assertTrue(adbLog.contains("files/field_control/agent_face.json"))
            assertTrue(adbLog.contains("files/field_control/pineapple.png"))
            assertFalse(adbLog.contains("files/field_control/agent_face_background.png"))
        } finally {
            root.deleteRecursively()
        }
    }

    private fun runProtocol(vararg args: String): RunResult {
        val script = File("../skills/clawhark-watch/scripts/agent_field_protocol.py").absoluteFile
        return runProcess(
            description = "Agent field protocol script",
            timeoutSeconds = 10,
            command = listOf("python3", script.path) + args.toList()
        )
    }

    private fun runContract(vararg args: String): RunResult {
        val script = File("../skills/clawhark-watch/scripts/agent_payload_contract.py").absoluteFile
        return runProcess(
            description = "Agent payload contract script",
            timeoutSeconds = 10,
            command = listOf("python3", script.path) + args.toList()
        )
    }

    private fun runPayloadHelper(vararg args: String): RunResult {
        val script = File("../skills/clawhark-watch/scripts/agent_face_payload.py").absoluteFile
        return runProcess(
            description = "Agent Face payload helper script",
            timeoutSeconds = 10,
            command = listOf("python3", script.path) + args.toList()
        )
    }

    private fun runPublishStagedScript(
        root: File,
        payload: File,
        fakeAdbDir: File,
        vararg args: String
    ): RunResult {
        return runPublishStagedScriptWithExpectedSha(root, payload, fakeAdbDir, sha256(payload), *args)
    }

    private fun runPublishStagedScriptWithExpectedSha(
        root: File,
        payload: File,
        fakeAdbDir: File,
        expectedSha: String,
        vararg args: String
    ): RunResult {
        val script = File("../scripts/publish_staged_agent_face_to_watch_drive.sh").absoluteFile
        return runProcess(
            description = "Staged Agent Face publish script",
            timeoutSeconds = 15,
            command = listOf("bash", script.path) + args.toList()
        ) {
            environment()["PATH"] = fakeAdbDir.absolutePath +
                File.pathSeparator +
                (environment()["PATH"] ?: "")
            environment()["ADB_LOG"] = File(root, "adb.log").absolutePath
            environment()["EXPECTED_SHA"] = expectedSha
        }
    }

    private fun runProcess(
        description: String,
        timeoutSeconds: Long,
        command: List<String>,
        configure: ProcessBuilder.() -> Unit = {}
    ): RunResult {
        val outputFile = Files.createTempFile("agent-payload-contract", ".txt").toFile()
        try {
            val process = ProcessBuilder(command)
                .directory(File(".."))
                .redirectErrorStream(true)
                .redirectOutput(outputFile)
                .apply(configure)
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

    private fun installFakeAdb(root: File): Pair<File, File> {
        val bin = File(root, "bin").apply { mkdirs() }
        val log = File(root, "adb.log")
        val fakeAdb = File(bin, "adb")
        fakeAdb.writeText(
            """
            #!/usr/bin/env bash
            printf '%s\n' "${'$'}*" >> "${'$'}ADB_LOG"
            if [[ "${'$'}*" == *"get-state"* ]]; then
              exit 0
            fi
            if [[ "${'$'}*" == *"sha256sum files/status/agent_face.json"* ]]; then
              printf '%s  files/status/agent_face.json\n' "${'$'}EXPECTED_SHA"
              exit 0
            fi
            if [[ "${'$'}*" == *"exec-in"* ]]; then
              cat >/dev/null || true
            fi
            exit 0
            """.trimIndent()
        )
        fakeAdb.setExecutable(true)
        return Pair(bin, log)
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(file.readBytes())
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun sha256Text(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private data class RunResult(
        val exitCode: Int,
        val output: String
    )
}
