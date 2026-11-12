package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files

object AgentFieldProofTestFixture {
    private const val SOURCE_TRACKER = "docs/AGENT_ITEMS_2_8_GOAL_TRACKER.md#field-proof-still-needed"

    private val requirements: JSONArray by lazy { loadRequirements() }

    fun passingFieldProof(): JSONObject {
        val rows = JSONArray()
        val byId = JSONObject()
        requirementObjects().forEach { contract ->
            val row = JSONObject()
                .put("id", contract.getString("id"))
                .put("goal_item", contract.getInt("goal_item"))
                .put("source_tracker", SOURCE_TRACKER)
                .put("tracker_requirement", contract.getString("tracker_requirement"))
                .put("event_types", copyArray(contract.getJSONArray("event_types")))
                .put("required_fields", copyArray(contract.getJSONArray("required_fields")))
                .put("success_criteria", copyArray(contract.getJSONArray("success_criteria")))
                .put("contract_refs", copyObject(contract.getJSONObject("contract_refs")))
                .put("status", "pass")
                .put("blockers", JSONArray())
                .put("warnings", JSONArray())
                .put("observed", JSONObject())
            rows.put(row)
            byId.put(row.getString("id"), row)
        }
        val ids = requirementIds()
        return JSONObject()
            .put("schema_version", 1)
            .put("role", "agent_export_field_proof_status")
            .put("source_tracker", SOURCE_TRACKER)
            .put("status", "pass")
            .put("requirement_count", ids.size)
            .put("expected_requirement_count", ids.size)
            .put("status_counts", JSONObject().put("pass", ids.size))
            .put("requirement_ids", JSONArray(ids))
            .put("missing_requirement_ids", JSONArray())
            .put("extra_requirement_ids", JSONArray())
            .put("failing_requirement_ids", JSONArray())
            .put("warning_requirement_ids", JSONArray())
            .put("requirements", rows)
            .put("requirements_by_id", byId)
    }

    fun requirementIds(): List<String> {
        return requirementObjects().map { it.getString("id") }
    }

    private fun requirementObjects(): List<JSONObject> {
        return (0 until requirements.length()).map { requirements.getJSONObject(it) }
    }

    private fun copyArray(value: JSONArray): JSONArray = JSONArray(value.toString())

    private fun copyObject(value: JSONObject): JSONObject = JSONObject(value.toString())

    private fun loadRequirements(): JSONArray {
        val outputFile = Files.createTempFile("agent-field-proof-fixture", ".json").toFile()
        val root = repoRoot()
        return try {
            val script = """
                import json
                import sys
                from pathlib import Path
                sys.path.insert(0, str(Path('skills/clawhark-watch/scripts').resolve()))
                import agent_field_proof_contract
                print(json.dumps(agent_field_proof_contract.FIELD_PROOF_REQUIREMENTS))
            """.trimIndent()
            val run = ScriptProcessRunner.run(
                description = "field proof fixture loader",
                timeoutSeconds = 20,
                command = listOf("python3", "-c", script),
                workingDirectory = root,
                outputFile = outputFile,
                deleteOutput = false
            )
            if (run.exitCode != 0) {
                throw AssertionError(run.output)
            }
            JSONArray(run.output)
        } finally {
            outputFile.delete()
        }
    }

    private fun repoRoot(): File {
        val current = File(".").canonicalFile
        if (File(current, "skills/clawhark-watch/scripts/agent_field_proof_contract.py").isFile) {
            return current
        }
        val parent = File("..").canonicalFile
        if (File(parent, "skills/clawhark-watch/scripts/agent_field_proof_contract.py").isFile) {
            return parent
        }
        throw AssertionError("cannot locate repo root for Agent field-proof fixture")
    }
}
