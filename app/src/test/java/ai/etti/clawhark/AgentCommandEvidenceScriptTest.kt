package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AgentCommandEvidenceScriptTest {
    @Test
    fun commandEvidenceValidatesRequiredFinalLocalGateCommands() {
        val root = Files.createTempDirectory("agent-command-evidence-pass").toFile()
        val output = File(root, "command-evidence.json")
        try {
            output.writeText(commandEvidence().toString())

            val validate = runEvidence(
                "--validate", output.absolutePath,
                "--require-final-local-gate",
                "--strict"
            )

            assertEquals(validate.output, 0, validate.exitCode)
            val result = JSONObject(validate.output)
            val validation = result.getJSONObject("validation")
            assertTrue(validation.getBoolean("valid"))
            assertTrue(validation.getBoolean("repo_state_present"))
            assertTrue(validation.getBoolean("final_gate_preset_valid"))
            assertTrue(validation.getString("git_head").isNotBlank())
            assertTrue(validation.getString("worktree_fingerprint").isNotBlank())
            assertTrue(output.isFile)
            assertEquals(5, validation.getInt("command_count"))
            val saved = JSONObject(output.readText())
            assertEquals("clawhark_command_evidence", saved.getString("role"))
            assertEquals("final-local-gate", saved.getString("preset"))
            assertTrue(saved.getBoolean("all_passed"))
            assertTrue(saved.getJSONObject("repo_state").getString("git_head").isNotBlank())
            assertTrue(saved.getJSONObject("repo_state").getString("worktree_fingerprint").isNotBlank())
            assertTrue(saved.getJSONObject("repo_state").has("dirty"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun finalLocalGatePyCompileCoversSharedAgentHelpers() {
        val script = """
            import json
            import sys
            from pathlib import Path
            sys.path.insert(0, str(Path('skills/clawhark-watch/scripts').resolve()))
            import agent_command_evidence
            print(json.dumps(agent_command_evidence.final_gate_commands_by_key()["py_compile"]))
        """.trimIndent()
        val run = runProcess(
            description = "final gate command probe",
            timeoutSeconds = 10,
            command = listOf("python3", "-c", script)
        )
        val output = run.output
        assertEquals(output, 0, run.exitCode)
        val command = JSONArray(output)
        val joined = command.join("\n")
        assertTrue(joined.contains("agent_face_payload.py"))
        assertTrue(joined.contains("analyze_war_logs.py"))
        assertTrue(joined.contains("agent_adb_bundle.py"))
        assertTrue(joined.contains("agent_field_proof_contract.py"))
    }

    @Test
    fun finalLocalGateShellSyntaxCoversWatchControlScripts() {
        val script = """
            import json
            import sys
            from pathlib import Path
            sys.path.insert(0, str(Path('skills/clawhark-watch/scripts').resolve()))
            import agent_command_evidence
            print(json.dumps(agent_command_evidence.final_gate_commands_by_key()["shell_syntax"]))
        """.trimIndent()
        val run = runProcess(
            description = "final gate shell command probe",
            timeoutSeconds = 10,
            command = listOf("python3", "-c", script)
        )
        val output = run.output
        assertEquals(output, 0, run.exitCode)
        val command = JSONArray(output)
        val joined = command.join("\n")
        assertTrue(joined.contains("bash"))
        assertTrue(joined.contains("-n"))
        assertTrue(joined.contains("scripts/publish_staged_agent_face_to_watch_drive.sh"))
        assertTrue(joined.contains("skills/clawhark-watch/scripts/watch5_pro_predeploy.sh"))
    }

    @Test
    fun commandEvidenceStrictFailsWhenPassStatusContradictsExitCode() {
        val root = Files.createTempDirectory("agent-command-evidence-contradictory").toFile()
        val evidence = File(root, "command-evidence.json")
        try {
            val json = commandEvidence()
            json.getJSONArray("commands")
                .getJSONObject(2)
                .put("exit_code", 7)
                .put("status", "pass")
            evidence.writeText(json.toString())

            val run = runEvidence(
                "--validate", evidence.absolutePath,
                "--require-final-local-gate",
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val validation = JSONObject(run.output).getJSONObject("validation")
            assertTrue(!validation.getBoolean("valid"))
            assertTrue(
                validation.getJSONArray("failed_commands")
                    .join("\n")
                    .contains("testDebugUnitTest")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun commandEvidenceStrictFailsOnMissingOrFailedRequiredCommands() {
        val run = runEvidence(
            "--require-final-local-gate",
            "--strict",
            "--command", "py_compile scripts=python3 -c \"print('compile')\"",
            "--command", "testDebugUnitTest=python3 -c \"import sys; sys.exit(7)\""
        )

        assertEquals(run.output, 1, run.exitCode)
        val result = JSONObject(run.output)
        val validation = result.getJSONObject("validation")
        assertTrue(!validation.getBoolean("valid"))
        assertTrue(validation.getJSONArray("failed_commands").join("\n").contains("testDebugUnitTest"))
        assertTrue(validation.getJSONArray("missing_required_commands").join("\n").contains("assembleDebug"))
        assertTrue(validation.getJSONArray("missing_required_commands").join("\n").contains("git diff --check"))
        assertTrue(validation.getJSONArray("missing_required_commands").join("\n").contains("shell_syntax"))
        assertTrue(validation.getJSONArray("noncanonical_required_commands").join("\n").contains("py_compile"))
        assertTrue(!validation.getBoolean("final_gate_preset_valid"))
    }

    @Test
    fun commandEvidenceStrictFailsWithoutRepoState() {
        val root = Files.createTempDirectory("agent-command-evidence-no-repo").toFile()
        val evidence = File(root, "command-evidence.json")
        try {
            evidence.writeText(
                JSONObject()
                    .put("schema_version", 1)
                    .put("role", "clawhark_command_evidence")
                    .put("preset", "final-local-gate")
                    .put("all_passed", true)
                    .put("commands", finalGateCommands())
                    .toString()
            )

            val run = runEvidence(
                "--validate", evidence.absolutePath,
                "--require-final-local-gate",
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val validation = JSONObject(run.output).getJSONObject("validation")
            assertTrue(!validation.getBoolean("repo_state_present"))
            assertTrue(validation.getJSONArray("missing_repo_state").join("\n").contains("repo_root"))
            assertTrue(validation.getJSONArray("missing_repo_state").join("\n").contains("git_head"))
            assertTrue(validation.getJSONArray("missing_repo_state").join("\n").contains("worktree_fingerprint"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun commandEvidenceStrictFailsWhenOutputFileChangesRepoFingerprint() {
        val output = File("../agent-command-evidence-unignored-test.json").absoluteFile
        try {
            output.delete()

            val run = runEvidence(
                "--output", output.absolutePath,
                "--require-final-local-gate",
                "--strict",
                "--command", "py_compile scripts=python3 -c \"print('compile')\"",
                "--command", "testDebugUnitTest=python3 -c \"print('tests')\"",
                "--command", "assembleDebug=python3 -c \"print('assemble')\"",
                "--command", "git diff --check=python3 -c \"print('diff')\""
            )

            assertEquals(run.output, 1, run.exitCode)
            val validation = JSONObject(run.output).getJSONObject("validation")
            assertTrue(
                validation.getJSONArray("current_repo_mismatches")
                    .join("\n")
                    .contains("worktree_fingerprint")
            )
            assertTrue(output.isFile)
        } finally {
            output.delete()
        }
    }

    private fun commandEvidence(): JSONObject {
        return JSONObject()
            .put("schema_version", 1)
            .put("role", "clawhark_command_evidence")
            .put("preset", "final-local-gate")
            .put("repo_root", File("..").canonicalFile.absolutePath)
            .put("repo_state", currentRepoState())
            .put("all_passed", true)
            .put("commands", finalGateCommands())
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

    private fun runEvidence(vararg args: String): RunResult {
        val script = File("../skills/clawhark-watch/scripts/agent_command_evidence.py").absoluteFile
        return runProcess(
            description = "Agent command evidence script",
            timeoutSeconds = 10,
            command = listOf("python3", script.path) + args.toList()
        )
    }

    private fun runProcess(description: String, timeoutSeconds: Long, command: List<String>): RunResult {
        val run = ScriptProcessRunner.run(
            description = description,
            timeoutSeconds = timeoutSeconds,
            command = command
        )
        return RunResult(run.exitCode, run.output)
    }

    private data class RunResult(
        val exitCode: Int,
        val output: String
    )
}
