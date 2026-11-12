package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AgentFieldProofContractScriptTest {
    @Test
    fun fieldProofContractDoesNotDriftBetweenAnalyzerPipelineDashboardAndReplay() {
        val outputFile = Files.createTempFile("agent-field-proof-contract", ".json").toFile()
        try {
            val script = """
                import json
                import sys
                from pathlib import Path
                sys.path.insert(0, str(Path('skills/clawhark-watch/scripts').resolve()))
                import agent_export_pipeline
                import agent_acceptance_verify
                import agent_intelligence_dashboard
                import agent_field_proof_contract
                import analyze_war_logs

                def normalize_refs(value):
                    return {
                        key: sorted(list(items))
                        for key, items in dict(value or {}).items()
                    }

                shared_requirements = agent_field_proof_contract.FIELD_PROOF_REQUIREMENTS
                export_requirements = agent_export_pipeline.FIELD_PROOF_REQUIREMENTS
                export_ids = [item['id'] for item in export_requirements]
                export_by_id = {
                    item['id']: {
                        'id': item.get('id'),
                        'goal_item': item.get('goal_item'),
                        'tracker_requirement': item.get('tracker_requirement'),
                        'event_types': list(item.get('event_types', [])),
                        'required_fields': list(item.get('required_fields', [])),
                        'success_criteria': list(item.get('success_criteria', [])),
                        'contract_refs': normalize_refs(item.get('contract_refs', {})),
                    }
                    for item in export_requirements
                }
                acceptance_by_id = {
                    key: {
                        'id': value.get('id'),
                        'goal_item': value.get('goal_item'),
                        'tracker_requirement': value.get('tracker_requirement'),
                        'event_types': list(value.get('event_types', ())),
                        'required_fields': list(value.get('required_fields', ())),
                        'success_criteria': list(value.get('success_criteria', ())),
                        'contract_refs': normalize_refs(value.get('contract_refs', {})),
                    }
                    for key, value in agent_acceptance_verify.field_proof_expected_requirements().items()
                }
                shared_by_id = {
                    key: {
                        'id': value.get('id'),
                        'goal_item': value.get('goal_item'),
                        'tracker_requirement': value.get('tracker_requirement'),
                        'event_types': list(value.get('event_types', ())),
                        'required_fields': list(value.get('required_fields', ())),
                        'success_criteria': list(value.get('success_criteria', ())),
                        'contract_refs': normalize_refs(value.get('contract_refs', {})),
                    }
                    for key, value in agent_field_proof_contract.field_proof_expected_requirements().items()
                }
                errors = []
                if export_requirements is not shared_requirements:
                    errors.append('export_pipeline_not_using_shared_requirement_contract')
                if shared_by_id != acceptance_by_id:
                    errors.append('acceptance_not_using_shared_event_field_contract')
                if list(analyze_war_logs.FIELD_PROOF_REQUIREMENT_IDS) != export_ids:
                    errors.append('analyzer_ids_drifted')
                if list(agent_intelligence_dashboard.FIELD_PROOF_EXPECTED_IDS) != export_ids:
                    errors.append('dashboard_ids_drifted')
                if list(agent_field_proof_contract.FIELD_PROOF_REQUIREMENT_IDS) != export_ids:
                    errors.append('shared_contract_ids_drifted')
                if list(agent_acceptance_verify.field_proof_expected_ids()) != export_ids:
                    errors.append('acceptance_ids_drifted')
                if acceptance_by_id != export_by_id:
                    errors.append('acceptance_event_or_field_contract_drifted')
                source_trackers = {
                    'shared_contract': agent_field_proof_contract.FIELD_PROOF_SOURCE_TRACKER,
                    'analyzer': analyze_war_logs.FIELD_PROOF_SOURCE_TRACKER,
                    'export_pipeline': agent_export_pipeline.FIELD_PROOF_SOURCE_TRACKER,
                    'dashboard': agent_intelligence_dashboard.FIELD_PROOF_SOURCE_TRACKER,
                    'acceptance': agent_acceptance_verify.FIELD_PROOF_SOURCE_TRACKER,
                }
                if len(set(source_trackers.values())) != 1:
                    errors.append('source_tracker_drifted')
                print(json.dumps({
                    'errors': errors,
                    'requirement_count': len(export_ids),
                    'source_trackers': source_trackers,
                    'export_ids': export_ids,
                }, indent=2, sort_keys=True))
                raise SystemExit(1 if errors else 0)
            """.trimIndent()
            val run = runPythonScript("field proof contract check", outputFile, script)
            val output = run.output
            assertEquals(output, 0, run.exitCode)
            val result = JSONObject(output)
            assertEquals(18, result.getInt("requirement_count"))
            assertEquals(0, result.getJSONArray("errors").length())
        } finally {
            outputFile.delete()
        }
    }

    @Test
    fun fieldProofValidatorRejectsTamperedIdentityFields() {
        val fieldProof = AgentFieldProofTestFixture.passingFieldProof()
        val requirementId = "display_cadence_60s"
        val original = fieldProof.getJSONObject("requirements_by_id").getJSONObject(requirementId)
        val tamperedById = JSONObject(original.toString())
            .put("id", "battery_attribution_every_runtime_row")
            .put("goal_item", 99)
            .put("tracker_requirement", "accept any display cadence")
        fieldProof.getJSONObject("requirements_by_id").put(requirementId, tamperedById)
        val requirements = fieldProof.getJSONArray("requirements")
        for (index in 0 until requirements.length()) {
            if (requirements.getJSONObject(index).getString("id") == requirementId) {
                requirements.put(
                    index,
                    JSONObject(original.toString())
                        .put("goal_item", 99)
                        .put("tracker_requirement", "accept any display cadence")
                )
            }
        }

        val fieldProofFile = Files.createTempFile("agent-field-proof-identity", ".json").toFile()
        val outputFile = Files.createTempFile("agent-field-proof-identity", ".txt").toFile()
        try {
            fieldProofFile.writeText(fieldProof.toString())
            val script = """
                import json
                import sys
                from pathlib import Path
                sys.path.insert(0, str(Path('skills/clawhark-watch/scripts').resolve()))
                import agent_field_proof_contract
                field_proof = json.loads(Path(sys.argv[1]).read_text())
                report = agent_field_proof_contract.validate_export_field_proof_status(field_proof)
                print(json.dumps(report, sort_keys=True))
            """.trimIndent()
            val run = runPythonScript("field proof identity check", outputFile, script, fieldProofFile.absolutePath)
            val output = run.output
            assertEquals(output, 0, run.exitCode)
            val shapeIssues = JSONObject(output).getJSONArray("shape_issues").join("\n")
            assertTrue(shapeIssues, shapeIssues.contains("requirements_by_id_${requirementId}_id_mismatch"))
            assertTrue(shapeIssues, shapeIssues.contains("requirements_by_id_${requirementId}_goal_item_mismatch"))
            assertTrue(shapeIssues, shapeIssues.contains("requirements_list_${requirementId}_goal_item_mismatch"))
            assertTrue(
                shapeIssues,
                shapeIssues.contains("requirements_by_id_${requirementId}_tracker_requirement_mismatch")
            )
            assertTrue(
                shapeIssues,
                shapeIssues.contains("requirements_list_${requirementId}_tracker_requirement_mismatch")
            )
        } finally {
            fieldProofFile.delete()
            outputFile.delete()
        }
    }

    @Test
    fun fieldProofValidatorRejectsForgedPassWithFailingRequirementRows() {
        val fieldProof = AgentFieldProofTestFixture.passingFieldProof()
        val requirementId = "battery_attribution_every_runtime_row"
        val failed = fieldProof.getJSONObject("requirements_by_id")
            .getJSONObject(requirementId)
            .put("status", "fail")
            .put("blockers", JSONArray().put("hidden_failure"))
        val requirements = fieldProof.getJSONArray("requirements")
        for (index in 0 until requirements.length()) {
            if (requirements.getJSONObject(index).getString("id") == requirementId) {
                requirements.put(index, failed)
            }
        }

        val fieldProofFile = Files.createTempFile("agent-field-proof-forged-pass", ".json").toFile()
        val outputFile = Files.createTempFile("agent-field-proof-forged-pass", ".txt").toFile()
        try {
            fieldProofFile.writeText(fieldProof.toString())
            val script = """
                import json
                import sys
                from pathlib import Path
                sys.path.insert(0, str(Path('skills/clawhark-watch/scripts').resolve()))
                import agent_field_proof_contract
                field_proof = json.loads(Path(sys.argv[1]).read_text())
                report = agent_field_proof_contract.validate_export_field_proof_status(field_proof)
                print(json.dumps(report, sort_keys=True))
            """.trimIndent()
            val run = runPythonScript("field proof validator check", outputFile, script, fieldProofFile.absolutePath)
            val output = run.output
            assertEquals(output, 0, run.exitCode)
            val report = JSONObject(output)
            assertEquals("fail", report.getString("status"))
            assertEquals("pass", report.getString("reported_status"))
            val shapeIssues = report.getJSONArray("shape_issues").join("\n")
            assertTrue(shapeIssues, shapeIssues.contains("status_counts_fail_mismatch"))
            assertTrue(shapeIssues, shapeIssues.contains("status_counts_pass_mismatch"))
            assertTrue(shapeIssues, shapeIssues.contains("failing_requirement_ids_mismatch"))
            assertTrue(shapeIssues, shapeIssues.contains("reported_status_mismatch"))
        } finally {
            fieldProofFile.delete()
            outputFile.delete()
        }
    }

    @Test
    fun fieldProofValidatorRejectsTamperedSuccessCriteriaAndContractRefs() {
        val fieldProof = AgentFieldProofTestFixture.passingFieldProof()
        val requirementId = "package_versions_current_export_and_adb"
        val tampered = fieldProof.getJSONObject("requirements_by_id")
            .getJSONObject(requirementId)
            .put("success_criteria", JSONArray().put("accept_any_installed_version"))
            .put(
                "contract_refs",
                JSONObject().put("completion_requirement_ids", JSONArray().put("item_2_mic_contract"))
            )
        val requirements = fieldProof.getJSONArray("requirements")
        for (index in 0 until requirements.length()) {
            if (requirements.getJSONObject(index).getString("id") == requirementId) {
                requirements.put(index, tampered)
            }
        }

        val fieldProofFile = Files.createTempFile("agent-field-proof-contract-refs", ".json").toFile()
        val outputFile = Files.createTempFile("agent-field-proof-contract-refs", ".txt").toFile()
        try {
            fieldProofFile.writeText(fieldProof.toString())
            val script = """
                import json
                import sys
                from pathlib import Path
                sys.path.insert(0, str(Path('skills/clawhark-watch/scripts').resolve()))
                import agent_field_proof_contract
                field_proof = json.loads(Path(sys.argv[1]).read_text())
                report = agent_field_proof_contract.validate_export_field_proof_status(field_proof)
                print(json.dumps(report, sort_keys=True))
            """.trimIndent()
            val run = runPythonScript("field proof validator check", outputFile, script, fieldProofFile.absolutePath)
            val output = run.output
            assertEquals(output, 0, run.exitCode)
            val shapeIssues = JSONObject(output).getJSONArray("shape_issues").join("\n")
            assertTrue(
                shapeIssues,
                shapeIssues.contains("requirements_by_id_${requirementId}_success_criteria_mismatch")
            )
            assertTrue(
                shapeIssues,
                shapeIssues.contains("requirements_by_id_${requirementId}_contract_refs_mismatch")
            )
        } finally {
            fieldProofFile.delete()
            outputFile.delete()
        }
    }

    @Test
    fun acceptanceReplayRejectsTamperedNextRuntimeFieldProofIdentity() {
        val outputFile = Files.createTempFile("agent-next-runtime-field-proof-identity", ".json").toFile()
        try {
            val script = """
                import json
                import sys
                from pathlib import Path
                sys.path.insert(0, str(Path('skills/clawhark-watch/scripts').resolve()))
                import agent_acceptance_verify
                import agent_export_pipeline

                field_proof = agent_export_pipeline.build_field_proof_requirements([], 'incomplete')
                plan = {
                    'role': 'agent_next_runtime_evidence',
                    'status': 'incomplete',
                    'required_actions': [],
                    'agent_runtime_schedule': {'batch_count': 0, 'batches': []},
                    'field_proof_requirements': field_proof,
                    'field_proof_requirement_count': field_proof['requirement_count'],
                }
                plan['agent_work_order'] = agent_export_pipeline.build_agent_work_order(plan)
                clean = agent_acceptance_verify.validate_next_runtime_field_proof_requirements(plan, [])

                id_tampered = json.loads(json.dumps(plan))
                original_id = id_tampered['field_proof_requirements']['requirements'][0]['id']
                id_tampered['field_proof_requirements']['requirements'][0]['id'] = 'wrong_id'
                dirty_id = agent_acceptance_verify.validate_next_runtime_field_proof_requirements(
                    id_tampered,
                    [],
                )

                contract_tampered = json.loads(json.dumps(plan))
                target = contract_tampered['field_proof_requirements']['requirements'][0]
                target['goal_item'] = 99
                target['tracker_requirement'] = 'accept any runtime proof'
                target['success_criteria'] = ['accept any row']
                target['contract_refs'] = {'completion_requirement_ids': ['item_2_mic_contract']}
                dirty_contract = agent_acceptance_verify.validate_next_runtime_field_proof_requirements(
                    contract_tampered,
                    [],
                )
                print(json.dumps({
                    'clean': clean,
                    'dirty_id': dirty_id,
                    'dirty_contract': dirty_contract,
                    'original_id': original_id,
                }, sort_keys=True))
            """.trimIndent()
            val run = runPythonScript("next-runtime field proof check", outputFile, script)
            val output = run.output
            assertEquals(output, 0, run.exitCode)
            val result = JSONObject(output)
            assertTrue(result.getJSONObject("clean").getBoolean("valid"))
            val dirtyId = result.getJSONObject("dirty_id")
            assertEquals(false, dirtyId.getBoolean("valid"))
            assertTrue(
                dirtyId.getJSONArray("missing_requirement_ids").join("\n"),
                dirtyId.getJSONArray("missing_requirement_ids").join("\n")
                    .contains(result.getString("original_id"))
            )
            assertTrue(dirtyId.getJSONArray("extra_requirement_ids").join("\n").contains("wrong_id"))
            val dirtyContract = result.getJSONObject("dirty_contract")
            assertEquals(false, dirtyContract.getBoolean("valid"))
            val invalid = dirtyContract.getJSONArray("invalid_requirements").toString()
            assertTrue(invalid, invalid.contains("goal_item"))
            assertTrue(invalid, invalid.contains("tracker_requirement"))
            assertTrue(invalid, invalid.contains("success_criteria"))
            assertTrue(invalid, invalid.contains("contract_refs"))
        } finally {
            outputFile.delete()
        }
    }

    private fun runPythonScript(
        description: String,
        outputFile: File,
        script: String,
        vararg args: String
    ): ScriptProcessResult {
        return ScriptProcessRunner.run(
            description = description,
            timeoutSeconds = 20,
            command = listOf("python3", "-c", script) + args.toList(),
            outputFile = outputFile,
            deleteOutput = false
        )
    }
}
