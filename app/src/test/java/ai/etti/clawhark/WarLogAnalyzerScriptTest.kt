package ai.etti.clawhark

import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream

class WarLogAnalyzerScriptTest {
    @Test
    fun analyzerDeduplicatesAndValidatesDiagnosticHashChain() {
        val bundle = Files.createTempDirectory("clawhark-diagnostic-chain").toFile()
        val outputFile = Files.createTempFile("clawhark-diagnostic-chain", ".json").toFile()
        try {
            val logs = File(bundle, "drive-investigations/2026-08-21/run/logs").also { it.mkdirs() }
            val first = writeDiagnosticSegment(logs, sequence = 1, previousSha256 = null)
            val second = writeDiagnosticSegment(
                logs,
                sequence = 2,
                previousSha256 = sha256(first)
            )
            val duplicateDir = File(bundle, "duplicate").also { it.mkdirs() }
            second.copyTo(File(duplicateDir, second.name), overwrite = true)

            val run = runAnalyzer(
                bundle,
                outputFile,
                "--json",
                "--require-diagnostic-completeness"
            )
            assertEquals(run.output, 0, run.exitCode)
            val diagnostics = JSONObject(run.output).getJSONObject("diagnostic_segments")
            assertTrue(diagnostics.getBoolean("complete"))
            assertEquals(2, diagnostics.getInt("unique_segments"))
            assertEquals(1, diagnostics.getInt("duplicate_segment_files"))
            assertEquals(0, diagnostics.getJSONArray("missing_sequences").length())
            assertEquals(0, diagnostics.getJSONArray("chain_breaks").length())
            assertEquals(
                2,
                diagnostics.getJSONObject("timelines")
                    .getJSONObject("codec")
                    .getInt("event_count")
            )
        } finally {
            bundle.deleteRecursively()
            outputFile.delete()
        }
    }

    @Test
    fun analyzerCompletenessGateRejectsSilentDiagnosticSequenceGap() {
        val bundle = Files.createTempDirectory("clawhark-diagnostic-gap").toFile()
        val outputFile = Files.createTempFile("clawhark-diagnostic-gap", ".json").toFile()
        try {
            val logs = File(bundle, "logs").also { it.mkdirs() }
            val first = writeDiagnosticSegment(logs, sequence = 1, previousSha256 = null)
            writeDiagnosticSegment(logs, sequence = 3, previousSha256 = sha256(first))

            val run = runAnalyzer(
                bundle,
                outputFile,
                "--json",
                "--require-diagnostic-completeness"
            )
            assertEquals(run.output, 1, run.exitCode)
            val summary = JSONObject(run.output)
            assertFalse(summary.getJSONObject("diagnostic_segments").getBoolean("complete"))
            assertEquals(
                1,
                summary.getJSONObject("diagnostic_segments")
                    .getJSONArray("missing_sequences").length()
            )
            assertTrue(summary.getJSONArray("failures").join("\n").contains("incomplete"))
        } finally {
            bundle.deleteRecursively()
            outputFile.delete()
        }
    }

    @Test
    fun analyzerAcceptsSyntheticThirtyDayHistoryAndPreservesEvictionAndAckEvidence() {
        val bundle = Files.createTempDirectory("clawhark-diagnostic-thirty-day").toFile()
        val outputFile = Files.createTempFile("clawhark-diagnostic-thirty-day", ".json").toFile()
        try {
            var previousSha256: String? = null
            repeat(30) { dayIndex ->
                val day = (dayIndex + 1).toString().padStart(2, '0')
                val logs = File(bundle, "drive-investigations/2026-07-$day/run/logs")
                    .also { it.mkdirs() }
                val segment = writeDiagnosticSegment(
                    directory = logs,
                    sequence = dayIndex + 1,
                    previousSha256 = previousSha256,
                    startedAtMs = 1_784_000_000_000L + dayIndex * 24L * 60 * 60 * 1000L
                )
                previousSha256 = sha256(segment)
            }
            File(bundle, "diagnostic_ledger.jsonl").writeText(
                listOf(
                    JSONObject()
                        .put("timestamp_ms", 1_784_100_000_000L)
                        .put("event", "segment_evicted_for_quota")
                        .put(
                            "details",
                            JSONObject()
                                .put("reason", "diagnostic_spool_quota")
                                .put("bytes", 2_097_152)
                                .put("first_event_at_ms", 1_784_000_000_000L)
                                .put("last_event_at_ms", 1_784_001_000_000L)
                        )
                        .toString(),
                    JSONObject()
                        .put("timestamp_ms", 1_784_100_001_000L)
                        .put("event", "segment_upload_verified")
                        .put("details", JSONObject().put("sha256", previousSha256))
                        .toString()
                ).joinToString("\n", postfix = "\n")
            )

            val run = runAnalyzer(
                bundle,
                outputFile,
                "--json",
                "--require-diagnostic-completeness"
            )
            assertEquals(run.output, 0, run.exitCode)
            val diagnostics = JSONObject(run.output).getJSONObject("diagnostic_segments")
            assertTrue(diagnostics.getBoolean("complete"))
            assertEquals(30, diagnostics.getInt("unique_segments"))
            assertEquals(0, diagnostics.getJSONArray("missing_sequences").length())
            assertEquals(0, diagnostics.getJSONArray("chain_breaks").length())
            assertEquals(1, diagnostics.getJSONArray("evicted_intervals").length())
            assertEquals(1, diagnostics.getInt("upload_acknowledgements"))
            assertEquals(
                30,
                diagnostics.getJSONObject("timelines")
                    .getJSONObject("codec")
                    .getInt("event_count")
            )
        } finally {
            bundle.deleteRecursively()
            outputFile.delete()
        }
    }

    @Test
    fun analyzerSummarizesBatteryAttributionBuckets() {
        val bundle = Files.createTempDirectory("clawhark-war-battery-attribution").toFile()
        val outputFile = Files.createTempFile("clawhark-war-battery-attribution", ".json").toFile()
        try {
            File(bundle, "drive-health").mkdirs()
            File(bundle, "drive-health/health.jsonl").writeText(
                JSONObject()
                    .put("type", "battery_runtime")
                    .put("timestamp_ms", 2_000L)
                    .put("battery_level", 82)
                    .put("battery_charging", false)
                    .put("battery_attribution_schema_version", 1)
                    .put("battery_attribution_confidence", "heuristic")
                    .put("battery_attribution_audio_active", true)
                    .put("battery_attribution_upload_active", true)
                    .put("battery_attribution_health_sensors_active", true)
                    .put("battery_attribution_audio_percent_per_hour", 1.6)
                    .put("battery_attribution_upload_percent_per_hour", 1.9)
                    .put("battery_attribution_health_sensors_percent_per_hour", 1.4)
                    .put("battery_attribution_render_percent_per_hour", 0.2)
                    .put("battery_attribution_idle_percent_per_hour", 0.9)
                    .put("battery_attribution_total_drain_percent_per_hour", 6.0)
                    .put("battery_attribution_evidence", JSONArray().put("audio=mic_always_on"))
                    .toString() + "\n"
            )
            val run = runAnalyzer(bundle, outputFile, "--json")
            assertEquals(run.output, 0, run.exitCode)
            val summary = JSONObject(run.output)
            val battery = summary.getJSONObject("battery")

            assertEquals(1, battery.getInt("attribution_rows"))
            assertEquals(1, battery.getInt("attribution_complete_rows"))
            assertEquals(1, battery.getJSONObject("attribution_confidences").getInt("heuristic"))
            assertEquals(1, battery.getJSONObject("attribution_active").getInt("audio"))
            assertEquals(1.6, battery.getJSONObject("attribution_audio_percent_per_hour").getDouble("average"), 0.001)
            assertEquals(6.0, battery.getJSONObject("attribution_total_drain_percent_per_hour").getDouble("average"), 0.001)

            val fieldProof = summary.getJSONObject("field_proof")
            assertEquals("agent_export_field_proof_status", fieldProof.getString("role"))
            assertEquals(18, fieldProof.getInt("requirement_count"))
            assertEquals(18, fieldProof.getInt("expected_requirement_count"))
            val batteryRequirement = fieldProof.getJSONObject("requirements_by_id")
                .getJSONObject("battery_attribution_every_runtime_row")
            assertEquals("pass", batteryRequirement.getString("status"))
            assertTrue(batteryRequirement.getJSONArray("success_criteria").length() > 0)
            assertTrue(
                batteryRequirement.getJSONObject("contract_refs")
                    .getJSONArray("completion_requirement_ids")
                    .join("\n")
                    .contains("item_3_adaptive_battery")
            )
            assertEquals(1, batteryRequirement.getJSONObject("observed").getInt("battery_runtime_rows"))
            assertEquals(1, batteryRequirement.getJSONObject("observed").getInt("battery_attribution_rows"))
            assertEquals(1, batteryRequirement.getJSONObject("observed").getInt("battery_attribution_complete_rows"))
        } finally {
            bundle.deleteRecursively()
            outputFile.delete()
        }
    }

    @Test
    fun analyzerFieldProofRejectsIncompleteBatteryAttributionRows() {
        val bundle = Files.createTempDirectory("clawhark-war-battery-attribution-incomplete").toFile()
        val outputFile = Files.createTempFile("clawhark-war-battery-attribution-incomplete", ".json").toFile()
        try {
            File(bundle, "drive-health").mkdirs()
            File(bundle, "drive-health/health.jsonl").writeText(
                JSONObject()
                    .put("type", "battery_runtime")
                    .put("timestamp_ms", 2_000L)
                    .put("battery_level", 82)
                    .put("battery_charging", false)
                    .put("battery_attribution_schema_version", 1)
                    .toString() + "\n"
            )
            val run = runAnalyzer(bundle, outputFile, "--json")
            assertEquals(run.output, 0, run.exitCode)
            val summary = JSONObject(run.output)
            val battery = summary.getJSONObject("battery")
            assertEquals(1, battery.getInt("attribution_rows"))
            assertEquals(0, battery.getInt("attribution_complete_rows"))
            assertTrue(
                battery.getJSONObject("attribution_missing_fields")
                    .has("battery_attribution_evidence")
            )

            val batteryRequirement = summary.getJSONObject("field_proof")
                .getJSONObject("requirements_by_id")
                .getJSONObject("battery_attribution_every_runtime_row")
            assertEquals("fail", batteryRequirement.getString("status"))
            val blockers = batteryRequirement.getJSONArray("blockers").join("\n")
            assertTrue(blockers, blockers.contains("battery_attribution_complete_rows_missing"))
            assertTrue(blockers, blockers.contains("battery_attribution_incomplete_rows"))
        } finally {
            bundle.deleteRecursively()
            outputFile.delete()
        }
    }

    @Test
    fun analyzerDisplayCadenceFieldProofRequiresAllObservedCountsAtSixtySeconds() {
        val bundle = Files.createTempDirectory("clawhark-war-display-cadence-counts").toFile()
        val outputFile = Files.createTempFile("clawhark-war-display-cadence-counts", ".json").toFile()
        try {
            File(bundle, "drive-health").mkdirs()
            val oldCadence = JSONObject()
                .put("type", "battery_runtime")
                .put("timestamp_ms", 1_000L)
                .put("battery_profile_name", "16h_mic_always_on")
                .put("agent_face_render_interval_ms", 30_000)
                .put("main_activity_refresh_ms", 30_000)
            val newCadence = JSONObject()
                .put("type", "battery_runtime")
                .put("timestamp_ms", 2_000L)
                .put("battery_profile_name", "16h_mic_always_on")
                .put("agent_face_render_interval_ms", 60_000)
                .put("main_activity_refresh_ms", 60_000)
            File(bundle, "drive-health/health.jsonl").writeText(
                listOf(oldCadence, newCadence).joinToString("\n") { it.toString() } + "\n"
            )
            val run = runAnalyzer(bundle, outputFile, "--json")
            assertEquals(run.output, 0, run.exitCode)
            val summary = JSONObject(run.output)
            val profile = summary.getJSONObject("battery_profile")
            assertEquals(60_000, profile.getJSONObject("latest").getInt("agent_face_render_interval_ms"))
            assertEquals(
                1,
                profile.getJSONObject("counts")
                    .getJSONObject("agent_face_render_interval_ms")
                    .getInt("30000")
            )
            assertEquals(
                1,
                profile.getJSONObject("counts")
                    .getJSONObject("agent_face_render_interval_ms")
                    .getInt("60000")
            )

            val displayRequirement = summary.getJSONObject("field_proof")
                .getJSONObject("requirements_by_id")
                .getJSONObject("display_cadence_60s")
            assertEquals("fail", displayRequirement.getString("status"))
            val blockers = displayRequirement.getJSONArray("blockers").join("\n")
            assertTrue(blockers, blockers.contains("agent_face_render_interval_ms_mixed_count_history"))
            assertTrue(blockers, blockers.contains("main_activity_refresh_ms_mixed_count_history"))
        } finally {
            bundle.deleteRecursively()
            outputFile.delete()
        }
    }

    @Test
    fun analyzerUploadTrickleFieldProofRequiresBatchCapsAndMatchingTransferRows() {
        val bundle = Files.createTempDirectory("clawhark-war-upload-trickle-proof").toFile()
        val outputFile = Files.createTempFile("clawhark-war-upload-trickle-proof", ".json").toFile()
        try {
            File(bundle, "drive-health").mkdirs()
            val budget = JSONObject()
                .put("type", "battery_runtime")
                .put("timestamp_ms", 1_000L)
                .put("recording_upload_strategy", "trickle_budgeted")
                .put("recording_upload_trickle_interval_ms", 1_800_000)
                .put("health_upload_interval_ms", 1_800_000)
                .put("investigation_upload_interval_ms", 1_800_000)
                .put("agent_face_sync_interval_ms", 1_800_000)
                .put("recording_upload_batch_limit", 2)
                .put("recording_upload_last_batch_attempted", 2)
            val manifestOne = JSONObject()
                .put("type", "drive_manifest")
                .put("timestamp_ms", 2_000L)
                .put("drive_manifest_operation", "recording_upload")
                .put("drive_manifest_success", true)
                .put("drive_manifest_verified", true)
            val manifestTwo = JSONObject()
                .put("type", "drive_manifest")
                .put("timestamp_ms", 3_000L)
                .put("drive_manifest_operation", "recording_upload")
                .put("drive_manifest_success", true)
                .put("drive_manifest_verified", true)
            val transferOne = JSONObject()
                .put("type", "drive_transfer_attribution")
                .put("timestamp_ms", 4_000L)
                .put("drive_transfer_session_operation", "recording_upload")
            val transferTwo = JSONObject()
                .put("type", "drive_transfer_attribution")
                .put("timestamp_ms", 5_000L)
                .put("drive_transfer_session_operation", "recording_upload")
            File(bundle, "drive-health/health.jsonl").writeText(
                listOf(budget, manifestOne, manifestTwo, transferOne, transferTwo)
                    .joinToString("\n") { it.toString() } + "\n"
            )
            val run = runAnalyzer(bundle, outputFile, "--json")
            assertEquals(run.output, 0, run.exitCode)
            val uploadRequirement = JSONObject(run.output)
                .getJSONObject("field_proof")
                .getJSONObject("requirements_by_id")
                .getJSONObject("recording_upload_trickle_attributed")
            assertEquals("pass", uploadRequirement.getString("status"))
            assertEquals(2, uploadRequirement.getJSONObject("observed").getInt("recording_upload_manifest_rows"))
            assertEquals(
                2,
                uploadRequirement.getJSONObject("observed")
                    .getInt("drive_transfer_recording_upload_rows")
            )
        } finally {
            bundle.deleteRecursively()
            outputFile.delete()
        }
    }

    @Test
    fun analyzerUploadTrickleFieldProofRejectsUploadIntervalAboveThirtyMinutes() {
        val bundle = Files.createTempDirectory("clawhark-war-upload-ceiling").toFile()
        val outputFile = Files.createTempFile("clawhark-war-upload-ceiling", ".json").toFile()
        try {
            File(bundle, "drive-health").mkdirs()
            val budget = JSONObject()
                .put("type", "battery_runtime")
                .put("timestamp_ms", 1_000L)
                .put("recording_upload_strategy", "trickle_budgeted")
                .put("recording_upload_trickle_interval_ms", 1_800_000)
                .put("health_upload_interval_ms", 3_600_000)
                .put("investigation_upload_interval_ms", 1_800_000)
                .put("agent_face_sync_interval_ms", 1_800_000)
                .put("recording_upload_batch_limit", 2)
                .put("recording_upload_last_batch_attempted", 0)
            File(bundle, "drive-health/health.jsonl").writeText(budget.toString() + "\n")
            val run = runAnalyzer(bundle, outputFile, "--json")
            assertEquals(run.output, 0, run.exitCode)
            val uploadRequirement = JSONObject(run.output)
                .getJSONObject("field_proof")
                .getJSONObject("requirements_by_id")
                .getJSONObject("recording_upload_trickle_attributed")
            assertEquals("fail", uploadRequirement.getString("status"))
            val blockers = uploadRequirement.getJSONArray("blockers").join("\n")
            assertTrue(blockers.contains("health_upload_interval_ms_latest_3600000_exceeds_1800000"))
            assertTrue(blockers.contains("health_upload_interval_ms_observed_3600000_exceeds_1800000"))
            val uploadCeiling = uploadRequirement.getJSONObject("observed")
                .getJSONObject("upload_ceiling")
            assertFalse(uploadCeiling.getBoolean("proven_30m_upload_ceiling"))
        } finally {
            bundle.deleteRecursively()
            outputFile.delete()
        }
    }

    @Test
    fun analyzerUploadTrickleFieldProofRejectsThinTransferAndMissingBatchEvidence() {
        val bundle = Files.createTempDirectory("clawhark-war-upload-trickle-thin").toFile()
        val outputFile = Files.createTempFile("clawhark-war-upload-trickle-thin", ".json").toFile()
        try {
            File(bundle, "drive-health").mkdirs()
            val budget = JSONObject()
                .put("type", "battery_runtime")
                .put("timestamp_ms", 1_000L)
                .put("recording_upload_strategy", "trickle_budgeted")
            val manifestOne = JSONObject()
                .put("type", "drive_manifest")
                .put("timestamp_ms", 2_000L)
                .put("drive_manifest_operation", "recording_upload")
                .put("drive_manifest_success", true)
                .put("drive_manifest_verified", true)
            val manifestTwo = JSONObject()
                .put("type", "drive_manifest")
                .put("timestamp_ms", 3_000L)
                .put("drive_manifest_operation", "recording_upload")
                .put("drive_manifest_success", true)
                .put("drive_manifest_verified", true)
            val transferOne = JSONObject()
                .put("type", "drive_transfer_attribution")
                .put("timestamp_ms", 4_000L)
                .put("drive_transfer_session_operation", "recording_upload")
            File(bundle, "drive-health/health.jsonl").writeText(
                listOf(budget, manifestOne, manifestTwo, transferOne)
                    .joinToString("\n") { it.toString() } + "\n"
            )
            val run = runAnalyzer(bundle, outputFile, "--json")
            assertEquals(run.output, 0, run.exitCode)
            val uploadRequirement = JSONObject(run.output)
                .getJSONObject("field_proof")
                .getJSONObject("requirements_by_id")
                .getJSONObject("recording_upload_trickle_attributed")
            assertEquals("fail", uploadRequirement.getString("status"))
            val blockers = uploadRequirement.getJSONArray("blockers").join("\n")
            assertTrue(blockers, blockers.contains("recording_upload_batch_limit_missing"))
            assertTrue(blockers, blockers.contains("recording_upload_last_batch_attempted_missing"))
            assertTrue(blockers, blockers.contains("recording_upload_transfer_rows_less_than_manifests"))
        } finally {
            bundle.deleteRecursively()
            outputFile.delete()
        }
    }

    @Test
    fun analyzerUploadTrickleFieldProofTreatsZeroAttemptAsObservedNoBatchEvidence() {
        val bundle = Files.createTempDirectory("clawhark-war-upload-trickle-zero").toFile()
        val outputFile = Files.createTempFile("clawhark-war-upload-trickle-zero", ".json").toFile()
        try {
            File(bundle, "drive-health").mkdirs()
            val budget = JSONObject()
                .put("type", "battery_runtime")
                .put("timestamp_ms", 1_000L)
                .put("recording_upload_strategy", "trickle_budgeted")
                .put("recording_upload_trickle_interval_ms", 1_800_000)
                .put("health_upload_interval_ms", 1_800_000)
                .put("investigation_upload_interval_ms", 1_800_000)
                .put("agent_face_sync_interval_ms", 1_800_000)
                .put("recording_upload_batch_limit", 2)
                .put("recording_upload_last_batch_attempted", 0)
                .put("recording_upload_last_batch_succeeded", 0)
                .put("recording_upload_last_batch_failed", 0)
                .put("recording_upload_last_batch_remaining", 3)
                .put("recording_upload_last_batch_reason", RecordingUploadBatchEvidence.NO_BATCH_ATTEMPTED_REASON)
            File(bundle, "drive-health/health.jsonl").writeText(budget.toString() + "\n")
            val run = runAnalyzer(bundle, outputFile, "--json")
            assertEquals(run.output, 0, run.exitCode)
            val uploadRequirement = JSONObject(run.output)
                .getJSONObject("field_proof")
                .getJSONObject("requirements_by_id")
                .getJSONObject("recording_upload_trickle_attributed")
            assertEquals("warn", uploadRequirement.getString("status"))
            val blockers = uploadRequirement.getJSONArray("blockers").join("\n")
            assertFalse(blockers, blockers.contains("recording_upload_last_batch_attempted_missing"))
            assertTrue(
                uploadRequirement.getJSONArray("warnings").join("\n"),
                uploadRequirement.getJSONArray("warnings").join("\n")
                    .contains("recording_upload_transfer_not_observed")
            )
        } finally {
            bundle.deleteRecursively()
            outputFile.delete()
        }
    }

    @Test
    fun analyzerJsonlBudgetFieldProofRequiresCompactionVersionAndTopStreams() {
        val bundle = Files.createTempDirectory("clawhark-war-jsonl-budget-proof").toFile()
        val outputFile = Files.createTempFile("clawhark-war-jsonl-budget-proof", ".json").toFile()
        try {
            File(bundle, "drive-health").mkdirs()
            val compactedWithoutVersion = JSONObject()
                .put("type", "stress")
                .put("timestamp_ms", 1_000L)
                .put("health_evidence_compacted", true)
                .put("health_evidence_omitted_sources", JSONArray().put("samsung_raw_probe"))
            val later = JSONObject()
                .put("type", "health_snapshot")
                .put("timestamp_ms", 3_601_000L)
            File(bundle, "drive-health/health.jsonl").writeText(
                listOf(compactedWithoutVersion, later).joinToString("\n") { it.toString() } + "\n"
            )
            val run = runAnalyzer(bundle, outputFile, "--json")
            assertEquals(run.output, 0, run.exitCode)
            val budgetRequirement = JSONObject(run.output)
                .getJSONObject("field_proof")
                .getJSONObject("requirements_by_id")
                .getJSONObject("health_jsonl_budget_compaction")
            assertEquals("fail", budgetRequirement.getString("status"))
            val blockers = budgetRequirement.getJSONArray("blockers").join("\n")
            assertTrue(blockers, blockers.contains("health_evidence_compaction_version_missing"))
            assertFalse(blockers, blockers.contains("health_jsonl_top_event_rates_missing"))
            assertFalse(blockers, blockers.contains("health_jsonl_top_event_bytes_missing"))
            val observed = budgetRequirement.getJSONObject("observed")
            assertTrue(observed.getJSONArray("health_jsonl_top_event_rates").length() > 0)
            assertTrue(observed.getJSONArray("health_jsonl_top_event_bytes").length() > 0)
        } finally {
            bundle.deleteRecursively()
            outputFile.delete()
        }
    }

    @Test
    fun analyzerJsonlBudgetFieldProofRequiresAgentFacePayloadCompactionForAgentRows() {
        val outputFile = Files.createTempFile("clawhark-war-agent-face-compaction-proof", ".json").toFile()
        try {
            val script = """
                import copy
                import json
                import sys
                from pathlib import Path
                sys.path.insert(0, str(Path('skills/clawhark-watch/scripts').resolve()))
                import analyze_war_logs
                summary = {
                    'event_rate_per_hour_exact': 120.0,
                    'bytes_per_hour_exact': 420000.0,
                    'event_rates_per_hour': {'agent_update_bundle': 12.0},
                    'event_bytes_by_type': {'agent_update_bundle': 1024},
                    'event_bytes_per_hour': {'agent_update_bundle': 512},
                    'top_event_types': [{'type': 'agent_update_bundle', 'count': 2}],
                    'top_event_type_bytes': [
                        {
                            'type': 'agent_update_bundle',
                            'bytes': 1024,
                            'bytes_per_hour_exact': 512,
                            'count': 2,
                            'average_bytes': 512.0,
                        },
                    ],
                    'health_evidence_compaction': {
                        'compacted_rows': 4,
                        'event_types': {'stress': 4},
                        'compaction_versions': {'2': 4},
                        'omitted_sources': {'raw_samsung_probe': 4},
                    },
                }
                missing = analyze_war_logs.field_proof_summary(summary)['requirements_by_id']['health_jsonl_budget_compaction']
                compacted_summary = copy.deepcopy(summary)
                compacted_summary['agent_face_payload_compaction'] = {
                    'compacted_rows': 3,
                    'event_types': {'agent_update_bundle': 3},
                    'markers': {'agent_update_bundle': 3},
                    'compaction_versions': {'1': 3},
                    'omitted_sources': {'agent_face_items': 3},
                }
                passing = analyze_war_logs.field_proof_summary(compacted_summary)['requirements_by_id']['health_jsonl_budget_compaction']
                print(json.dumps({'missing': missing, 'passing': passing}))
            """.trimIndent()
            val run = runPythonHelper("field proof helper", outputFile, script)
            assertEquals(run.output, 0, run.exitCode)
            val result = JSONObject(run.output)
            val missing = result.getJSONObject("missing")
            assertEquals("fail", missing.getString("status"))
            assertTrue(
                missing.getJSONArray("blockers").join("\n"),
                missing.getJSONArray("blockers").join("\n")
                    .contains("agent_face_payload_compaction_missing")
            )
            assertTrue(
                missing.getJSONObject("observed")
                    .getBoolean("agent_face_payload_compaction_expected")
            )
            val passing = result.getJSONObject("passing")
            assertEquals("pass", passing.getString("status"))
            assertEquals(
                3,
                passing.getJSONObject("observed")
                    .getInt("agent_face_payload_compacted_rows")
            )
            assertEquals(
                3,
                passing.getJSONObject("observed")
                    .getJSONObject("agent_face_payload_compaction_markers")
                    .getInt("agent_update_bundle")
            )
        } finally {
            outputFile.delete()
        }
    }

    @Test
    fun analyzerEventByteFieldProofRejectsIncompleteTopByteMetrics() {
        val outputFile = Files.createTempFile("clawhark-war-event-byte-field-proof", ".json").toFile()
        try {
            val script = """
                import json
                import sys
                from pathlib import Path
                sys.path.insert(0, str(Path('skills/clawhark-watch/scripts').resolve()))
                import analyze_war_logs
                summary = {
                    'event_bytes_by_type': {'stress': 128},
                    'event_bytes_per_hour': {'stress': 64},
                    'top_event_type_bytes': [{'type': 'stress', 'count': 1}],
                }
                proof = analyze_war_logs.field_proof_summary(summary)
                print(json.dumps(proof['requirements_by_id']['event_byte_family_attribution']))
            """.trimIndent()
            val run = runPythonHelper("field proof helper", outputFile, script)
            assertEquals(run.output, 0, run.exitCode)
            val requirement = JSONObject(run.output)
            assertEquals("fail", requirement.getString("status"))
            assertTrue(
                requirement.getJSONArray("blockers").join("\n"),
                requirement.getJSONArray("blockers").join("\n")
                    .contains("top_event_type_bytes_0_metrics_missing")
            )
        } finally {
            outputFile.delete()
        }
    }

    @Test
    fun analyzerHrvQualityFieldProofRequiresLowConfidenceAndStressDiagnostics() {
        val bundle = Files.createTempDirectory("clawhark-war-hrv-quality-thin").toFile()
        val outputFile = Files.createTempFile("clawhark-war-hrv-quality-thin", ".json").toFile()
        try {
            File(bundle, "drive-health").mkdirs()
            val acceptedHrv = JSONObject()
                .put("type", "hrv_rmssd")
                .put("timestamp_ms", 1_000L)
                .put("hrv_rmssd_ms", 31.0)
                .put("hrv_sample_quality", "low_confidence")
                .put("hrv_quality", 0.42)
                .put("hrv_clean_rr_count", 4)
                .put("hrv_raw_rr_count", 7)
            val stress = JSONObject()
                .put("type", "stress")
                .put("timestamp_ms", 2_000L)
                .put("stress_score", 46)
                .put("stress_hrv_score", 52)
                .put("stress_hrv_quality_weight", 0.42)
            File(bundle, "drive-health/health.jsonl").writeText(
                listOf(acceptedHrv, stress).joinToString("\n") { it.toString() } + "\n"
            )
            val run = runAnalyzer(bundle, outputFile, "--json")
            assertEquals(run.output, 0, run.exitCode)
            val hrvRequirement = JSONObject(run.output)
                .getJSONObject("field_proof")
                .getJSONObject("requirements_by_id")
                .getJSONObject("hrv_quality_weighted_stress")
            assertEquals("fail", hrvRequirement.getString("status"))
            val blockers = hrvRequirement.getJSONArray("blockers").join("\n")
            assertTrue(blockers, blockers.contains("hrv_low_confidence_rr_count_rows_missing"))
            assertTrue(blockers, blockers.contains("stress_hrv_diagnostic_adjustment_rows_missing"))
        } finally {
            bundle.deleteRecursively()
            outputFile.delete()
        }
    }

    @Test
    fun analyzerHrvQualityFieldProofAcceptsWeightedLowConfidenceEvidence() {
        val bundle = Files.createTempDirectory("clawhark-war-hrv-quality-complete").toFile()
        val outputFile = Files.createTempFile("clawhark-war-hrv-quality-complete", ".json").toFile()
        try {
            File(bundle, "drive-health").mkdirs()
            val acceptedHrv = JSONObject()
                .put("type", "hrv_rmssd")
                .put("timestamp_ms", 1_000L)
                .put("hrv_rmssd_ms", 29.0)
                .put("hrv_sample_quality", "low_confidence")
                .put("hrv_quality", 0.44)
                .put("hrv_clean_rr_count", 4)
                .put("hrv_raw_rr_count", 7)
                .put("hrv_low_confidence_rr_count", 3)
            val stress = JSONObject()
                .put("type", "stress")
                .put("timestamp_ms", 2_000L)
                .put("stress_score", 48)
                .put("stress_hrv_score", 53)
                .put("stress_drivers", JSONArray().put("hrv_low_confidence_weighted"))
                .put("stress_hrv_quality_weight", 0.44)
                .put("stress_hrv_diagnostic_adjustment", -0.12)
            File(bundle, "drive-health/health.jsonl").writeText(
                listOf(acceptedHrv, stress).joinToString("\n") { it.toString() } + "\n"
            )
            val run = runAnalyzer(bundle, outputFile, "--json")
            assertEquals(run.output, 0, run.exitCode)
            val hrvRequirement = JSONObject(run.output)
                .getJSONObject("field_proof")
                .getJSONObject("requirements_by_id")
                .getJSONObject("hrv_quality_weighted_stress")
            assertEquals("pass", hrvRequirement.getString("status"))
            val observed = hrvRequirement.getJSONObject("observed")
            assertEquals(1, observed.getJSONObject("hrv_sample_qualities").getInt("low_confidence"))
            assertEquals(1, observed.getJSONObject("hrv_low_confidence_rr_count").getInt("count"))
            assertEquals(1, observed.getJSONObject("stress_hrv_diagnostic_adjustment").getInt("count"))
        } finally {
            bundle.deleteRecursively()
            outputFile.delete()
        }
    }

    @Test
    fun analyzerHrvResetFieldProofRequiresSamsungIbiAndPreviousContext() {
        val bundle = Files.createTempDirectory("clawhark-war-hrv-reset-thin").toFile()
        val outputFile = Files.createTempFile("clawhark-war-hrv-reset-thin", ".json").toFile()
        try {
            File(bundle, "drive-health").mkdirs()
            val acceptedHrv = JSONObject()
                .put("type", "hrv_rmssd")
                .put("timestamp_ms", 1_000L)
                .put("hrv_rmssd_ms", 31.0)
                .put("hrv_sample_quality", "low_confidence")
                .put("hrv_quality", 0.42)
                .put("hrv_clean_rr_count", 4)
                .put("hrv_raw_rr_count", 7)
                .put("hrv_low_confidence_rr_count", 3)
            val reset = JSONObject()
                .put("type", "hrv_rmssd_rejected")
                .put("timestamp_ms", 2_000L)
                .put("hrv_rmssd_rejected_reason", "sensor_gap_reset")
                .put("hrv_rmssd_rejected_clean_rr_count", 0)
                .put("hrv_rmssd_rejected_raw_rr_count", 0)
                .put("hrv_rmssd_rejected_low_confidence_rr_count", 0)
            File(bundle, "drive-health/health.jsonl").writeText(
                listOf(acceptedHrv, reset).joinToString("\n") { it.toString() } + "\n"
            )
            val run = runAnalyzer(bundle, outputFile, "--json")
            assertEquals(run.output, 0, run.exitCode)
            val resetRequirement = JSONObject(run.output)
                .getJSONObject("field_proof")
                .getJSONObject("requirements_by_id")
                .getJSONObject("hrv_reset_churn_control")
            assertEquals("fail", resetRequirement.getString("status"))
            val blockers = resetRequirement.getJSONArray("blockers").join("\n")
            assertTrue(blockers, blockers.contains("samsung_clean_ibi_count_rows_missing"))
            assertTrue(blockers, blockers.contains("sensor_gap_reset_previous_hrv_context_missing"))
        } finally {
            bundle.deleteRecursively()
            outputFile.delete()
        }
    }

    @Test
    fun analyzerStressPriorFieldProofRequiresBlendAndFreshSignalEvidence() {
        val bundle = Files.createTempDirectory("clawhark-war-stress-prior-thin").toFile()
        val outputFile = Files.createTempFile("clawhark-war-stress-prior-thin", ".json").toFile()
        try {
            File(bundle, "drive-health").mkdirs()
            val stress = JSONObject()
                .put("type", "stress")
                .put("timestamp_ms", 1_000L)
                .put("stress_score", 52)
                .put("stress_prior_score", 48)
                .put("stress_prior_weight", 0.32)
                .put("stress_prior_age_ms", 240_000L)
                .put("stress_prior_source", "last_known_stress")
            val executor = JSONObject()
                .put("type", "health_snapshot")
                .put("timestamp_ms", 2_000L)
                .put("agent_executor_schema_version", 1)
                .put("physiology_evidence", JSONArray().put("stress_prior"))
            File(bundle, "drive-health/health.jsonl").writeText(
                listOf(stress, executor).joinToString("\n") { it.toString() } + "\n"
            )
            val run = runAnalyzer(bundle, outputFile, "--json")
            assertEquals(run.output, 0, run.exitCode)
            val priorRequirement = JSONObject(run.output)
                .getJSONObject("field_proof")
                .getJSONObject("requirements_by_id")
                .getJSONObject("stress_prior_blending")
            assertEquals("fail", priorRequirement.getString("status"))
            val blockers = priorRequirement.getJSONArray("blockers").join("\n")
            assertTrue(blockers, blockers.contains("stress_score_blended_with_prior_rows_missing"))
            assertTrue(blockers, blockers.contains("stress_prior_requires_fresh_physiology_missing"))
            assertTrue(blockers, blockers.contains("stress_prior_contributes_to_physiology_missing"))
            assertTrue(blockers, blockers.contains("physiology_fresh_signal_rows_missing"))
            assertTrue(blockers, blockers.contains("physiology_stress_prior_weight_rows_missing"))
            assertTrue(blockers, blockers.contains("physiology_stress_prior_age_rows_missing"))
        } finally {
            bundle.deleteRecursively()
            outputFile.delete()
        }
    }

    @Test
    fun analyzerStressPriorFieldProofAcceptsDecayedFreshPhysiologyPrior() {
        val bundle = Files.createTempDirectory("clawhark-war-stress-prior-complete").toFile()
        val outputFile = Files.createTempFile("clawhark-war-stress-prior-complete", ".json").toFile()
        try {
            File(bundle, "drive-health").mkdirs()
            val stress = JSONObject()
                .put("type", "stress")
                .put("timestamp_ms", 1_000L)
                .put("stress_score", 54)
                .put("stress_score_blended_with_prior", true)
                .put("stress_prior_score", 48)
                .put("stress_prior_weight", 0.32)
                .put("stress_prior_age_ms", 240_000L)
                .put("stress_prior_source", "last_known_stress")
                .put("stress_prior_requires_fresh_physiology", true)
                .put("stress_prior_contributes_to_physiology", true)
            val executor = JSONObject()
                .put("type", "health_snapshot")
                .put("timestamp_ms", 2_000L)
                .put("agent_executor_schema_version", 1)
                .put("physiology_fresh_signal_count", 2)
                .put(
                    "physiology_evidence",
                    JSONArray()
                        .put("heart_rate")
                        .put("stress_prior")
                        .put("stress_prior_weight=32pct")
                        .put("stress_prior_age=4m")
                )
            File(bundle, "drive-health/health.jsonl").writeText(
                listOf(stress, executor).joinToString("\n") { it.toString() } + "\n"
            )
            val run = runAnalyzer(bundle, outputFile, "--json")
            assertEquals(run.output, 0, run.exitCode)
            val priorRequirement = JSONObject(run.output)
                .getJSONObject("field_proof")
                .getJSONObject("requirements_by_id")
                .getJSONObject("stress_prior_blending")
            assertEquals("pass", priorRequirement.getString("status"))
            val observed = priorRequirement.getJSONObject("observed")
            assertEquals(1, observed.getInt("stress_score_blended_with_prior_rows"))
            assertEquals(1, observed.getInt("stress_prior_requires_fresh_physiology_rows"))
            assertEquals(1, observed.getInt("stress_prior_contributes_to_physiology_rows"))
            assertEquals(1, observed.getInt("physiology_fresh_signal_rows"))
            assertEquals(1, observed.getInt("physiology_stress_prior_rows"))
        } finally {
            bundle.deleteRecursively()
            outputFile.delete()
        }
    }

    @Test
    fun analyzerZone2FieldProofRejectsWatchfaceAsSelfProvingCyclingContext() {
        val bundle = Files.createTempDirectory("clawhark-war-zone2-self-proof").toFile()
        val outputFile = Files.createTempFile("clawhark-war-zone2-self-proof", ".json").toFile()
        try {
            File(bundle, "drive-health").mkdirs()
            val face = JSONObject()
                .put("type", "dynamic_face")
                .put("timestamp_ms", 1_000L)
                .put("dynamic_face_mode", "biking_hr")
                .put(
                    "dynamic_face_visible_lines",
                    JSONArray()
                        .put("Z2 132")
                        .put("Target Z2 120-140")
                        .put("Hold Z2")
                )
                .put("agent_face_cycling_zone_2_low_bpm", 120)
                .put("agent_face_cycling_zone_2_high_bpm", 140)
                .put("stress_display_blockers", JSONArray().put("exercise_context"))
            File(bundle, "drive-health/health.jsonl").writeText(face.toString() + "\n")
            val run = runAnalyzer(bundle, outputFile, "--json")
            assertEquals(run.output, 0, run.exitCode)
            val requirements = JSONObject(run.output)
                .getJSONObject("field_proof")
                .getJSONObject("requirements_by_id")
            val trusted = requirements.getJSONObject("zone2_trusted_cycling_only")
            assertEquals("fail", trusted.getString("status"))
            assertTrue(
                trusted.getJSONArray("blockers").join("\n"),
                trusted.getJSONArray("blockers").join("\n").contains("trusted_cycling_context_rows_missing")
            )
            assertEquals(0, trusted.getJSONObject("observed").getInt("trusted_cycling_context_rows"))

            val faceRequirement = requirements.getJSONObject("zone2_face_exact_target")
            assertEquals("fail", faceRequirement.getString("status"))
            assertTrue(
                faceRequirement.getJSONArray("blockers").join("\n"),
                faceRequirement.getJSONArray("blockers").join("\n").contains("trusted_cycling_context_rows_missing")
            )
        } finally {
            bundle.deleteRecursively()
            outputFile.delete()
        }
    }

    @Test
    fun analyzerZone2FieldProofAcceptsExternalCyclingContextPlusExactFace() {
        val bundle = Files.createTempDirectory("clawhark-war-zone2-complete").toFile()
        val outputFile = Files.createTempFile("clawhark-war-zone2-complete", ".json").toFile()
        try {
            File(bundle, "drive-health").mkdirs()
            val activity = JSONObject()
                .put("type", "user_activity")
                .put("timestamp_ms", 1_000L)
                .put("activity_state", "BIKING")
                .put("activity_at_ms", 1_000L)
            val face = JSONObject()
                .put("type", "dynamic_face")
                .put("timestamp_ms", 2_000L)
                .put("dynamic_face_mode", "biking_hr")
                .put(
                    "dynamic_face_visible_lines",
                    JSONArray()
                        .put("Z2 132")
                        .put("Target Z2 120-140")
                        .put("Hold Z2")
                )
                .put("agent_face_cycling_zone_2_low_bpm", 120)
                .put("agent_face_cycling_zone_2_high_bpm", 140)
            val stress = JSONObject()
                .put("type", "stress")
                .put("timestamp_ms", 2_000L)
                .put("stress_score", 44)
                .put("stress_display_blockers", JSONArray().put("exercise_context"))
            File(bundle, "drive-health/health.jsonl").writeText(
                listOf(activity, face, stress).joinToString("\n") { it.toString() } + "\n"
            )
            val run = runAnalyzer(bundle, outputFile, "--json")
            assertEquals(run.output, 0, run.exitCode)
            val requirements = JSONObject(run.output)
                .getJSONObject("field_proof")
                .getJSONObject("requirements_by_id")
            val trusted = requirements.getJSONObject("zone2_trusted_cycling_only")
            assertEquals("pass", trusted.getString("status"))
            assertEquals(1, trusted.getJSONObject("observed").getInt("trusted_cycling_context_rows"))
            assertEquals(1, trusted.getJSONObject("observed").getInt("explicit_biking_rows"))

            val faceRequirement = requirements.getJSONObject("zone2_face_exact_target")
            assertEquals("pass", faceRequirement.getString("status"))
            val observed = faceRequirement.getJSONObject("observed")
            assertEquals(1, observed.getInt("zone2_exact_heart_rate_rows"))
            assertEquals(1, observed.getInt("zone2_target_band_rows"))
            assertEquals(1, observed.getInt("zone2_guidance_rows"))
            assertEquals(1, observed.getInt("zone2_payload_target_rows"))
        } finally {
            bundle.deleteRecursively()
            outputFile.delete()
        }
    }

    @Test
    fun analyzerRequireFieldProofFailsWithActionableRequirementBlockers() {
        val bundle = Files.createTempDirectory("clawhark-war-field-proof-fail").toFile()
        val outputFile = Files.createTempFile("clawhark-war-field-proof-fail", ".txt").toFile()
        try {
            File(bundle, "drive-health").mkdirs()
            File(bundle, "drive-health/health.jsonl").writeText(
                JSONObject()
                    .put("type", "health_snapshot")
                    .put("timestamp_ms", 2_000L)
                    .toString() + "\n"
            )

            val run = runAnalyzer(bundle, outputFile, "--require-field-proof")
            assertEquals(run.output, 1, run.exitCode)
            val output = run.output
            assertTrue(output.contains("field_proof: status=fail"))
            assertTrue(output.contains("field proof requirement failed: battery_attribution_every_runtime_row"))
            assertTrue(output.contains("battery_runtime_rows_missing"))
            assertTrue(output.contains("battery_attribution_rows_missing"))
        } finally {
            bundle.deleteRecursively()
            outputFile.delete()
        }
    }

    @Test
    fun analyzerRequireFieldProofGateRejectsTamperedPassingFieldProof() {
        val fieldProof = AgentFieldProofTestFixture.passingFieldProof()
        val requirementId = "battery_attribution_every_runtime_row"
        val tampered = fieldProof.getJSONObject("requirements_by_id")
            .getJSONObject(requirementId)
            .put("event_types", JSONArray().put("wrong_event"))
            .put("required_fields", JSONArray().put("wrong_field"))
        val requirements = fieldProof.getJSONArray("requirements")
        for (index in 0 until requirements.length()) {
            if (requirements.getJSONObject(index).getString("id") == requirementId) {
                requirements.put(index, tampered)
            }
        }

        val fieldProofFile = Files.createTempFile("clawhark-war-field-proof-gate", ".json").toFile()
        val outputFile = Files.createTempFile("clawhark-war-field-proof-gate", ".txt").toFile()
        try {
            fieldProofFile.writeText(fieldProof.toString())
            val script = """
                import json
                import sys
                from pathlib import Path
                sys.path.insert(0, str(Path('skills/clawhark-watch/scripts').resolve()))
                import analyze_war_logs
                field_proof = json.loads(Path(sys.argv[1]).read_text())
                messages = analyze_war_logs.field_proof_failure_messages({'field_proof': field_proof})
                print(json.dumps(messages))
            """.trimIndent()
            val run = runPythonHelper("analyzer field-proof helper", outputFile, script, fieldProofFile.absolutePath)
            assertEquals(run.output, 0, run.exitCode)
            val messages = JSONArray(run.output).join("\n")
            assertTrue(
                messages,
                messages.contains("field proof shape invalid: requirements_by_id_${requirementId}_event_types_mismatch")
            )
            assertTrue(
                messages,
                messages.contains("field proof shape invalid: requirements_by_id_${requirementId}_required_fields_mismatch")
            )
            assertFalse(messages, messages.contains("field proof requirement failed: $requirementId"))
        } finally {
            fieldProofFile.delete()
            outputFile.delete()
        }
    }

    @Test
    fun analyzerSummarizesChargingSensorSuppressionEvidence() {
        val bundle = Files.createTempDirectory("clawhark-war-charging-sensor-suppression").toFile()
        val outputFile = Files.createTempFile("clawhark-war-charging-sensor-suppression", ".json").toFile()
        try {
            File(bundle, "drive-health").mkdirs()
            File(bundle, "drive-health/health.jsonl").writeText(
                JSONObject()
                    .put("type", "battery_runtime")
                    .put("timestamp_ms", 2_000L)
                    .put("agent_executor_schema_version", 1)
                    .put("adaptive_battery_pressure", "Charging")
                    .put("adaptive_battery_mic_always_on", true)
                    .put("adaptive_battery_non_mic_sensor_tracking_enabled", false)
                    .put("adaptive_battery_charging_sensor_suppression_enabled", true)
                    .put("adaptive_battery_charging_sensor_suppressed", true)
                    .put("adaptive_battery_charging_sensor_suppression_reason", "charging_mic_only")
                    .put("adaptive_battery_recording_upload_interval_ms", 3_600_000)
                    .put("adaptive_battery_health_upload_interval_ms", 3_600_000)
                    .put("adaptive_battery_investigation_upload_interval_ms", 3_600_000)
                    .put("adaptive_battery_agent_face_sync_interval_ms", 1_800_000)
                    .put("adaptive_battery_health_presentation_refresh_min_ms", 60_000)
                    .toString() + "\n"
            )
            val run = runAnalyzer(bundle, outputFile, "--json")
            assertEquals(run.output, 0, run.exitCode)
            val executor = JSONObject(run.output).getJSONObject("agent_executor")

            assertEquals(1, executor.getJSONObject("adaptive_battery_pressures").getInt("Charging"))
            assertEquals(1, executor.getInt("adaptive_battery_mic_always_on_true"))
            assertEquals(1, executor.getInt("adaptive_battery_non_mic_sensor_tracking_false"))
            assertEquals(
                1,
                executor.getInt("adaptive_battery_charging_sensor_suppression_enabled_true")
            )
            assertEquals(1, executor.getInt("adaptive_battery_charging_sensor_suppressed_true"))
            assertEquals(
                1,
                executor.getJSONObject("adaptive_battery_charging_sensor_suppression_reasons")
                    .getInt("charging_mic_only")
            )
            assertEquals(1, executor.getInt("adaptive_battery_charging_policy_rows"))
            assertEquals(1, executor.getInt("adaptive_battery_charging_mic_always_on_true"))
            assertEquals(0, executor.getInt("adaptive_battery_charging_mic_always_on_false"))
            assertEquals(1, executor.getInt("adaptive_battery_charging_non_mic_sensor_tracking_false"))
            assertEquals(0, executor.getInt("adaptive_battery_charging_non_mic_sensor_tracking_true"))
            assertEquals(1, executor.getInt("adaptive_battery_charging_sensor_policy_enabled_true"))
            assertEquals(0, executor.getInt("adaptive_battery_charging_sensor_policy_enabled_false"))
            assertEquals(1, executor.getInt("adaptive_battery_charging_sensor_suppressed_true_rows"))
            assertEquals(0, executor.getInt("adaptive_battery_charging_sensor_suppressed_false_rows"))
            assertEquals(
                1,
                executor.getJSONObject("adaptive_battery_charging_policy_suppression_reasons")
                    .getInt("charging_mic_only")
            )
        } finally {
            bundle.deleteRecursively()
            outputFile.delete()
        }
    }

    @Test
    fun analyzerChargingFieldProofRejectsMixedChargingPolicyRows() {
        val bundle = Files.createTempDirectory("clawhark-war-charging-mixed-policy").toFile()
        val outputFile = Files.createTempFile("clawhark-war-charging-mixed-policy", ".json").toFile()
        try {
            File(bundle, "drive-health").mkdirs()
            val goodChargingStatus = JSONObject()
                .put("type", "status_snapshot")
                .put("timestamp_ms", 1_000L)
                .put("agent_executor_schema_version", 1)
                .put("adaptive_battery_pressure", "Charging")
                .put("adaptive_battery_mic_always_on", true)
                .put("adaptive_battery_non_mic_sensor_tracking_enabled", false)
                .put("adaptive_battery_charging_sensor_suppression_enabled", true)
                .put("adaptive_battery_charging_sensor_suppressed", true)
                .put("adaptive_battery_charging_sensor_suppression_reason", "charging_mic_only")
                .put("recording", true)
                .put("audio_record_active", true)
                .put("mic_hardware_active", true)
                .put("mic_silenced_by_system", false)
                .put("mic_contract_state", "Capturing")
                .put("mic_contract_capturing", true)
            val badChargingStatus = JSONObject()
                .put("type", "status_snapshot")
                .put("timestamp_ms", 61_000L)
                .put("agent_executor_schema_version", 1)
                .put("adaptive_battery_pressure", "Charging")
                .put("adaptive_battery_mic_always_on", false)
                .put("adaptive_battery_non_mic_sensor_tracking_enabled", true)
                .put("adaptive_battery_charging_sensor_suppression_enabled", false)
                .put("adaptive_battery_charging_sensor_suppressed", false)
                .put("adaptive_battery_charging_sensor_suppression_reason", "not_suppressed")
                .put("recording", true)
                .put("audio_record_active", true)
                .put("mic_hardware_active", true)
                .put("mic_silenced_by_system", false)
                .put("mic_contract_state", "Capturing")
                .put("mic_contract_capturing", true)
            File(bundle, "drive-health/health.jsonl").writeText(
                listOf(goodChargingStatus, badChargingStatus).joinToString("\n") { it.toString() } + "\n"
            )
            val run = runAnalyzer(bundle, outputFile, "--json")
            assertEquals(run.output, 0, run.exitCode)
            val summary = JSONObject(run.output)
            val executor = summary.getJSONObject("agent_executor")
            assertEquals(2, executor.getInt("adaptive_battery_charging_policy_rows"))
            assertEquals(1, executor.getInt("adaptive_battery_charging_sensor_policy_enabled_false"))
            assertEquals(1, executor.getInt("adaptive_battery_charging_sensor_suppressed_false_rows"))
            assertEquals(1, executor.getInt("adaptive_battery_charging_non_mic_sensor_tracking_true"))
            assertEquals(1, executor.getInt("adaptive_battery_charging_mic_always_on_false"))

            val chargingRequirement = summary.getJSONObject("field_proof")
                .getJSONObject("requirements_by_id")
                .getJSONObject("charging_mic_only_sensor_suppression")
            assertEquals("fail", chargingRequirement.getString("status"))
            val blockers = chargingRequirement.getJSONArray("blockers").join("\n")
            assertTrue(blockers, blockers.contains("charging_sensor_suppression_policy_false_rows"))
            assertTrue(blockers, blockers.contains("charging_sensor_unsuppressed_rows"))
            assertTrue(blockers, blockers.contains("charging_non_mic_sensor_enabled_rows"))
            assertTrue(blockers, blockers.contains("charging_mic_always_on_false_rows"))
            val observed = chargingRequirement.getJSONObject("observed")
            assertEquals(1, observed.getInt("charging_sensor_policy_enabled_false"))
            assertEquals(1, observed.getInt("charging_sensor_suppressed_false"))
            assertEquals(1, observed.getInt("charging_non_mic_sensor_tracking_true"))
            assertEquals(1, observed.getInt("charging_mic_always_on_false"))
        } finally {
            bundle.deleteRecursively()
            outputFile.delete()
        }
    }

    @Test
    fun analyzerChargingFieldProofAcceptsRecoveredLatestMicState() {
        val bundle = Files.createTempDirectory("clawhark-war-charging-recovered-mic").toFile()
        val outputFile = Files.createTempFile("clawhark-war-charging-recovered-mic", ".json").toFile()
        try {
            File(bundle, "drive-health").mkdirs()
            val startupRecovery = JSONObject()
                .put("type", "agent_update_bundle")
                .put("timestamp_ms", 1_000L)
                .put("agent_executor_schema_version", 1)
                .put("adaptive_battery_pressure", "Charging")
                .put("adaptive_battery_mic_always_on", true)
                .put("adaptive_battery_non_mic_sensor_tracking_enabled", false)
                .put("adaptive_battery_charging_sensor_suppression_enabled", true)
                .put("adaptive_battery_charging_sensor_suppressed", true)
                .put("adaptive_battery_charging_sensor_suppression_reason", "charging_mic_only")
                .put("recording", false)
                .put("audio_record_active", true)
                .put("mic_hardware_active", false)
                .put("mic_silenced_by_system", false)
                .put("mic_contract_state", "MissingHardwareSession")
                .put("mic_contract_capturing", false)
            val recoveredStatus = JSONObject()
                .put("type", "status_snapshot")
                .put("timestamp_ms", 61_000L)
                .put("agent_executor_schema_version", 1)
                .put("adaptive_battery_pressure", "Charging")
                .put("adaptive_battery_mic_always_on", true)
                .put("adaptive_battery_non_mic_sensor_tracking_enabled", false)
                .put("adaptive_battery_charging_sensor_suppression_enabled", true)
                .put("adaptive_battery_charging_sensor_suppressed", true)
                .put("adaptive_battery_charging_sensor_suppression_reason", "charging_mic_only")
                .put("recording", true)
                .put("audio_record_active", true)
                .put("mic_hardware_active", true)
                .put("mic_silenced_by_system", false)
                .put("mic_contract_state", "Capturing")
                .put("mic_contract_capturing", true)
            File(bundle, "drive-health/health.jsonl").writeText(
                listOf(startupRecovery, recoveredStatus).joinToString("\n") { it.toString() } + "\n"
            )
            val run = runAnalyzer(bundle, outputFile, "--json")
            assertEquals(run.output, 0, run.exitCode)
            val summary = JSONObject(run.output)
            val mic = summary.getJSONObject("mic")
            assertFalse(mic.getBoolean("healthy"))
            assertTrue(mic.getBoolean("latest_healthy"))
            assertTrue(mic.getBoolean("recovered_to_latest_healthy"))
            assertEquals("status_snapshot", mic.getString("latest_event_type"))

            val chargingRequirement = summary.getJSONObject("field_proof")
                .getJSONObject("requirements_by_id")
                .getJSONObject("charging_mic_only_sensor_suppression")
            assertEquals("pass", chargingRequirement.getString("status"))
            val blockers = chargingRequirement.getJSONArray("blockers").join("\n")
            assertFalse(blockers, blockers.contains("mic_runtime_not_healthy"))
            assertFalse(blockers, blockers.contains("mic_latest_not_healthy"))
            assertTrue(chargingRequirement.getJSONObject("observed").getBoolean("mic_latest_healthy"))
            assertTrue(chargingRequirement.getJSONObject("observed").getBoolean("mic_recovered_to_latest_healthy"))
        } finally {
            bundle.deleteRecursively()
            outputFile.delete()
        }
    }

    @Test
    fun analyzerChargingFieldProofWarnsForRecoveredHistoricalMicSilence() {
        val bundle = Files.createTempDirectory("clawhark-war-charging-recovered-silenced-mic").toFile()
        val outputFile = Files.createTempFile("clawhark-war-charging-recovered-silenced-mic", ".json").toFile()
        try {
            File(bundle, "drive-health").mkdirs()
            val silencedStatus = JSONObject()
                .put("type", "status_snapshot")
                .put("timestamp_ms", 1_000L)
                .put("agent_executor_schema_version", 1)
                .put("adaptive_battery_pressure", "Charging")
                .put("adaptive_battery_mic_always_on", true)
                .put("adaptive_battery_non_mic_sensor_tracking_enabled", false)
                .put("adaptive_battery_charging_sensor_suppression_enabled", true)
                .put("adaptive_battery_charging_sensor_suppressed", true)
                .put("adaptive_battery_charging_sensor_suppression_reason", "charging_mic_only")
                .put("recording", false)
                .put("audio_record_active", true)
                .put("mic_hardware_active", false)
                .put("mic_silenced_by_system", true)
                .put("mic_contract_state", "SilencedBySystem")
                .put("mic_contract_capturing", false)
            val recoveredStatus = JSONObject()
                .put("type", "status_snapshot")
                .put("timestamp_ms", 61_000L)
                .put("agent_executor_schema_version", 1)
                .put("adaptive_battery_pressure", "Charging")
                .put("adaptive_battery_mic_always_on", true)
                .put("adaptive_battery_non_mic_sensor_tracking_enabled", false)
                .put("adaptive_battery_charging_sensor_suppression_enabled", true)
                .put("adaptive_battery_charging_sensor_suppressed", true)
                .put("adaptive_battery_charging_sensor_suppression_reason", "charging_mic_only")
                .put("recording", true)
                .put("audio_record_active", true)
                .put("mic_hardware_active", true)
                .put("mic_silenced_by_system", false)
                .put("mic_contract_state", "Capturing")
                .put("mic_contract_capturing", true)
            File(bundle, "drive-health/health.jsonl").writeText(
                listOf(silencedStatus, recoveredStatus).joinToString("\n") { it.toString() } + "\n"
            )
            val run = runAnalyzer(bundle, outputFile, "--json")
            assertEquals(run.output, 0, run.exitCode)
            val summary = JSONObject(run.output)
            val mic = summary.getJSONObject("mic")
            assertFalse(mic.getBoolean("healthy"))
            assertTrue(mic.getBoolean("latest_healthy"))
            assertTrue(mic.getBoolean("recovered_to_latest_healthy"))
            assertEquals(1, mic.getInt("mic_silenced_true"))

            val chargingRequirement = summary.getJSONObject("field_proof")
                .getJSONObject("requirements_by_id")
                .getJSONObject("charging_mic_only_sensor_suppression")
            assertEquals("warn", chargingRequirement.getString("status"))
            val blockers = chargingRequirement.getJSONArray("blockers").join("\n")
            val warnings = chargingRequirement.getJSONArray("warnings").join("\n")
            assertFalse(blockers, blockers.contains("mic_latest_not_healthy"))
            assertFalse(blockers, blockers.contains("mic_silenced_rows_present"))
            assertTrue(warnings, warnings.contains("mic_recovered_from_silenced_rows"))
            assertTrue(chargingRequirement.getJSONObject("observed").getBoolean("mic_latest_healthy"))
            assertTrue(chargingRequirement.getJSONObject("observed").getBoolean("mic_recovered_to_latest_healthy"))
        } finally {
            bundle.deleteRecursively()
            outputFile.delete()
        }
    }

    @Test
    fun analyzerSummarizesPackageVersionsAgainstCurrentBuild() {
        val bundle = Files.createTempDirectory("clawhark-war-package-versions").toFile()
        val outputFile = Files.createTempFile("clawhark-war-package-versions", ".json").toFile()
        try {
            File(bundle, "drive-health").mkdirs()
            File(bundle, "drive-health/health.jsonl").writeText(
                JSONObject()
                    .put("type", "health_snapshot")
                    .put("timestamp_ms", 2_000L)
                    .put("app_version_name", "1.3.0")
                    .put("app_version_code", 26)
                    .put("watchface_version_name", "1.3.0")
                    .put("watchface_version_code", 26)
                    .put("watchface_version_aligned", true)
                    .toString() + "\n"
            )
            val run = runAnalyzer(bundle, outputFile, "--json")
            assertEquals(run.output, 0, run.exitCode)
            val packageVersions = JSONObject(run.output).getJSONObject("package_versions")

            assertEquals("pass", packageVersions.getString("status"))
            assertTrue(packageVersions.getBoolean("current"))
            assertTrue(packageVersions.getBoolean("package_versions_current"))
            assertTrue(packageVersions.getBoolean("app_current"))
            assertTrue(packageVersions.getBoolean("watchface_current"))
            assertTrue(packageVersions.getBoolean("app_watchface_version_aligned"))
            assertEquals(1, packageVersions.getInt("rows"))
            val latest = packageVersions.getJSONObject("latest")
            assertEquals("1.3.0", latest.getString("app_version_name"))
            assertEquals(26, latest.getInt("app_version_code"))
            assertEquals("1.3.0", latest.getString("watchface_version_name"))
            assertEquals(26, latest.getInt("watchface_version_code"))
            assertTrue(latest.getBoolean("watchface_version_aligned"))
            assertEquals(0, packageVersions.getJSONArray("blockers").length())
        } finally {
            bundle.deleteRecursively()
            outputFile.delete()
        }
    }

    @Test
    fun analyzerRejectsStalePackageVersionsInLatestExportRows() {
        val bundle = Files.createTempDirectory("clawhark-war-stale-package-versions").toFile()
        val outputFile = Files.createTempFile("clawhark-war-stale-package-versions", ".json").toFile()
        try {
            File(bundle, "drive-health").mkdirs()
            File(bundle, "drive-health/health.jsonl").writeText(
                listOf(
                    JSONObject()
                        .put("type", "health_snapshot")
                        .put("timestamp_ms", 1_000L)
                        .put("app_version_name", "1.3.0")
                        .put("app_version_code", 26)
                        .put("watchface_version_name", "1.3.0")
                        .put("watchface_version_code", 26)
                        .put("watchface_version_aligned", true),
                    JSONObject()
                        .put("type", "health_snapshot")
                        .put("timestamp_ms", 2_000L)
                        .put("app_version_name", "1.2.18")
                        .put("app_version_code", 22)
                        .put("watchface_version_name", "1.2.18")
                        .put("watchface_version_code", 22)
                        .put("watchface_version_aligned", true)
                ).joinToString("\n") { it.toString() } + "\n"
            )
            val run = runAnalyzer(bundle, outputFile, "--json")
            assertEquals(run.output, 0, run.exitCode)
            val packageVersions = JSONObject(run.output).getJSONObject("package_versions")

            assertEquals("fail", packageVersions.getString("status"))
            assertFalse(packageVersions.getBoolean("current"))
            assertFalse(packageVersions.getBoolean("app_current"))
            assertFalse(packageVersions.getBoolean("watchface_current"))
            val blockers = packageVersions.getJSONArray("blockers").join("\n")
            assertTrue(blockers.contains("app_version_name_stale:1.2.18!=1.3.0"))
            assertTrue(blockers.contains("app_version_code_stale:22!=26"))
            assertTrue(blockers.contains("watchface_version_name_stale:1.2.18!=1.3.0"))
            assertTrue(blockers.contains("watchface_version_code_stale:22!=26"))
        } finally {
            bundle.deleteRecursively()
            outputFile.delete()
        }
    }

    @Test
    fun analyzerReportsRuntimeGapDiagnosticsAndInferredGapWindows() {
        val bundle = Files.createTempDirectory("clawhark-war-runtime-gaps").toFile()
        val outputFile = Files.createTempFile("clawhark-war-runtime-gaps", ".json").toFile()
        try {
            File(bundle, "drive-health").mkdirs()
            val firstStatus = JSONObject()
                .put("type", "status_snapshot")
                .put("timestamp_ms", 1_000L)
                .put("recording", true)
                .put("audio_record_active", true)
                .put("mic_hardware_active", true)
                .put("mic_silenced_by_system", false)
                .put("movement_active", true)
                .put("movement_at_ms", 1_000L)
            val firstStress = JSONObject()
                .put("type", "stress")
                .put("timestamp_ms", 1_000L)
                .put("stress_score", 42)
            val gapDiagnostic = JSONObject()
                .put("type", "runtime_gap_diagnostic")
                .put("timestamp_ms", 1_201_000L)
                .put("runtime_gap_channel", "mic_heartbeat")
                .put("runtime_gap_reason", "mic_heartbeat_resume_after_gap")
                .put("runtime_gap_ms", 1_200_000L)
                .put("runtime_gap_expected_intervals_missed", 20)
                .put("runtime_gap_exceeds_mic_continuity_limit", true)
                .put("recording", true)
                .put("audio_record_active", true)
                .put("mic_hardware_active", true)
                .put("mic_silenced_by_system", false)
            val secondStatus = JSONObject()
                .put("type", "status_snapshot")
                .put("timestamp_ms", 1_201_000L)
                .put("recording", true)
                .put("audio_record_active", true)
                .put("mic_hardware_active", true)
                .put("mic_silenced_by_system", false)
                .put("movement_active", true)
                .put("movement_at_ms", 1_201_000L)
            val secondStress = JSONObject()
                .put("type", "stress")
                .put("timestamp_ms", 1_201_000L)
                .put("stress_score", 43)
            File(bundle, "drive-health/health.jsonl").writeText(
                listOf(firstStatus, firstStress, gapDiagnostic, secondStatus, secondStress)
                    .joinToString("\n") { it.toString() } + "\n"
            )
            val run = runAnalyzer(bundle, outputFile, "--json")
            assertEquals(run.output, 0, run.exitCode)
            val runtimeGaps = JSONObject(run.output).getJSONObject("runtime_gaps")

            assertEquals(1, runtimeGaps.getInt("diagnostic_rows"))
            assertEquals(1, runtimeGaps.getJSONObject("diagnostic_channels").getInt("mic_heartbeat"))
            assertEquals(
                1_200_000.0,
                runtimeGaps.getJSONObject("diagnostic_gap_ms").getDouble("max"),
                0.001
            )
            assertEquals(1_200_000L, runtimeGaps.getJSONObject("global").getLong("max_gap_ms"))
            assertEquals(1_200_000L, runtimeGaps.getJSONObject("mic").getLong("max_gap_ms"))
            assertEquals(1_200_000L, runtimeGaps.getJSONObject("movement").getLong("max_gap_ms"))
            assertTrue(runtimeGaps.getJSONObject("global").getJSONArray("top_gaps").length() > 0)

            val eventTypes = runtimeGaps.getJSONArray("event_types")
            var stressGapFound = false
            for (index in 0 until eventTypes.length()) {
                val item = eventTypes.getJSONObject(index)
                if (item.getString("type") == "stress" && item.getLong("max_gap_ms") == 1_200_000L) {
                    stressGapFound = true
                }
            }
            assertTrue(stressGapFound)
        } finally {
            bundle.deleteRecursively()
            outputFile.delete()
        }
    }

    @Test
    fun analyzerRuntimeGapFieldProofRequiresDiagnosticDetails() {
        val bundle = Files.createTempDirectory("clawhark-war-runtime-gap-thin-diagnostic").toFile()
        val outputFile = Files.createTempFile("clawhark-war-runtime-gap-thin-diagnostic", ".json").toFile()
        try {
            File(bundle, "drive-health").mkdirs()
            val firstStatus = JSONObject()
                .put("type", "status_snapshot")
                .put("timestamp_ms", 1_000L)
                .put("recording", true)
                .put("audio_record_active", true)
                .put("mic_hardware_active", true)
                .put("mic_silenced_by_system", false)
            val thinGapDiagnostic = JSONObject()
                .put("type", "runtime_gap_diagnostic")
                .put("timestamp_ms", 1_201_000L)
            val secondStatus = JSONObject()
                .put("type", "status_snapshot")
                .put("timestamp_ms", 1_201_000L)
                .put("recording", true)
                .put("audio_record_active", true)
                .put("mic_hardware_active", true)
                .put("mic_silenced_by_system", false)
            File(bundle, "drive-health/health.jsonl").writeText(
                listOf(firstStatus, thinGapDiagnostic, secondStatus)
                    .joinToString("\n") { it.toString() } + "\n"
            )
            val run = runAnalyzer(bundle, outputFile, "--json")
            assertEquals(run.output, 0, run.exitCode)
            val gapRequirement = JSONObject(run.output)
                .getJSONObject("field_proof")
                .getJSONObject("requirements_by_id")
                .getJSONObject("runtime_gap_diagnostic")
            assertEquals("fail", gapRequirement.getString("status"))
            val blockers = gapRequirement.getJSONArray("blockers").join("\n")
            assertTrue(blockers, blockers.contains("runtime_gap_diagnostic_channels_missing"))
            assertTrue(blockers, blockers.contains("runtime_gap_diagnostic_reasons_missing"))
            assertTrue(blockers, blockers.contains("runtime_gap_diagnostic_gap_ms_missing"))
            assertTrue(blockers, blockers.contains("runtime_gap_expected_intervals_missed_missing"))
            assertTrue(blockers, blockers.contains("runtime_gap_exceeds_mic_limit_evidence_missing"))
            assertTrue(blockers, blockers.contains("runtime_gap_exceeds_mic_limit_true_missing"))
        } finally {
            bundle.deleteRecursively()
            outputFile.delete()
        }
    }

    @Test
    fun analyzerAuditsDriveRootPayloadAndBackgroundFiles() {
        val bundle = Files.createTempDirectory("clawhark-war-analyzer").toFile()
        val outputFile = Files.createTempFile("clawhark-war-analyzer", ".json").toFile()
        try {
            File(bundle, "drive-health").mkdirs()
            File(bundle, "drive-health/health.jsonl").writeText(
                JSONObject()
                    .put("type", "health_snapshot")
                    .put("timestamp_ms", 2_000L)
                    .toString() + "\n"
            )
            val driveRoot = File(bundle, "drive-root").also { it.mkdirs() }
            File(driveRoot, "agent_face.json").writeText(
                JSONObject()
                    .put("updated_at_ms", 1_000L)
                    .put("expires_at_ms", 1_500L)
                    .put("background_image", "drive_background_ref.png")
                    .put("headline", "Legacy")
                    .put("message", "Missing Agent envelope.")
                    .toString()
            )
            File(driveRoot, "pineapple.png").writeBytes(byteArrayOf(1, 2, 3))
            File(driveRoot, "drive_background_ref.png").writeBytes(byteArrayOf(4, 5, 6, 7))
            File(driveRoot, "agent_face_background.png").writeBytes(ByteArray(1_048_577) { 7 })
            File(bundle, "drive-root-search.json").writeText(
                JSONObject()
                    .put(
                        "files",
                        JSONArray()
                            .put(
                                JSONObject()
                                    .put("name", "agent_face.json")
                                    .put("id", "old-agent-face")
                                    .put("modifiedTime", "2026-05-28T10:00:00.000Z")
                                    .put("size", "476")
                            )
                            .put(
                                JSONObject()
                                    .put("name", "agent_face.json")
                                    .put("id", "new-agent-face")
                                    .put("modifiedTime", "2026-05-29T20:35:39.783Z")
                                    .put("size", "530")
                            )
                            .put(
                                JSONObject()
                                    .put("name", "pineapple.png")
                                    .put("id", "pineapple-old")
                                    .put("modifiedTime", "2026-05-26T21:32:23.919Z")
                                    .put("size", "37381")
                            )
                            .put(
                                JSONObject()
                                    .put("name", "pineapple.png")
                                    .put("id", "pineapple-new")
                                    .put("modifiedTime", "2026-05-27T06:12:34.195Z")
                                    .put("size", "37381")
                            )
                            .put(
                                JSONObject()
                                    .put("name", "drive_background_ref.png")
                                    .put("id", "background-ref-new")
                                    .put("modifiedTime", "2026-05-29T20:35:39.783Z")
                                    .put("size", "5")
                            )
                    )
                    .toString()
            )
            val run = runAnalyzer(bundle, outputFile, "--json")
            assertEquals(run.output, 0, run.exitCode)
            val summary = JSONObject(run.output)
            val driveRootSummary = summary.getJSONObject("drive_root")

            assertTrue(driveRootSummary.getBoolean("present"))
            assertTrue(driveRootSummary.getBoolean("drive_root_search_present"))
            assertTrue(driveRootSummary.getBoolean("agent_face_json_present"))
            assertEquals(2, driveRootSummary.getInt("drive_root_duplicate_name_count"))
            assertEquals(2, driveRootSummary.getInt("agent_face_json_drive_search_count"))
            assertEquals("new-agent-face", driveRootSummary.getString("latest_agent_face_json_drive_file_id"))
            assertEquals(530, driveRootSummary.getInt("latest_agent_face_json_drive_size_bytes"))
            val driveSearchCandidates = driveRootSummary.getJSONObject("drive_root_search")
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
            assertFalse(driveRootSummary.getBoolean("agent_face_json_size_matches_latest_drive_search"))
            assertFalse(driveRootSummary.getBoolean("agent_face_contract_valid"))
            assertTrue(driveRootSummary.getBoolean("agent_face_payload_expired_at_export_end"))
            assertEquals(1_000L, driveRootSummary.getLong("agent_face_age_ms_at_export_end"))
            assertEquals(
                "agent_face_background.png",
                driveRootSummary.getJSONArray("oversize_background_files").getString(0)
            )
            assertEquals(
                "pineapple.png",
                driveRootSummary.getJSONArray("unreferenced_usable_background_files").getString(0)
            )
            assertEquals(
                "drive_background_ref.png",
                driveRootSummary.getString("referenced_background_file")
            )
            assertTrue(driveRootSummary.getBoolean("referenced_background_present"))
            assertEquals(1, driveRootSummary.getInt("referenced_background_drive_search_count"))
            assertEquals(
                "background-ref-new",
                driveRootSummary.getString("latest_referenced_background_drive_file_id")
            )
            assertEquals(5, driveRootSummary.getInt("latest_referenced_background_drive_size_bytes"))
            assertFalse(
                driveRootSummary.getBoolean("referenced_background_size_matches_latest_drive_search")
            )
            val cleanup = driveRootSummary.getJSONObject("drive_root_cleanup_plan")
            assertEquals("cleanup_required", cleanup.getString("status"))
            val cleanupActions = cleanup.getJSONArray("required_actions").join("\n")
            assertTrue(cleanupActions.contains("archive_duplicate_drive_root_files_except_keep_candidates"))
            assertTrue(cleanupActions.contains("replace_agent_face_json_with_signed_agent_control_payload"))
            assertTrue(cleanupActions.contains("refresh_expired_agent_face_json"))
            assertTrue(cleanupActions.contains("refresh_local_agent_face_json_from_newest_drive_candidate"))
            assertTrue(cleanupActions.contains("refresh_local_referenced_background_from_newest_drive_candidate"))
            assertTrue(cleanupActions.contains("resize_or_archive_oversize_background_files"))
            assertEquals(
                "new-agent-face",
                cleanup.getJSONObject("canonical_agent_face_json").getString("id")
            )
            assertEquals(530, cleanup.getJSONObject("canonical_agent_face_json").getInt("size_bytes"))
            assertFalse(cleanup.getJSONObject("canonical_agent_face_json").getBoolean("local_size_matches"))
            assertEquals(
                "drive_background_ref.png",
                cleanup.getJSONObject("referenced_background").getString("name")
            )
            assertEquals(
                "background-ref-new",
                cleanup.getJSONObject("referenced_background").getString("id")
            )
            assertFalse(cleanup.getJSONObject("referenced_background").getBoolean("local_size_matches"))
            val cleanupDuplicates = cleanup.getJSONArray("duplicate_name_actions")
            var sawAgentFaceArchive = false
            var sawPineappleArchive = false
            for (index in 0 until cleanupDuplicates.length()) {
                val action = cleanupDuplicates.getJSONObject(index)
                if (action.getString("name") == "agent_face.json") {
                    sawAgentFaceArchive = true
                    assertEquals("new-agent-face", action.getJSONObject("keep").getString("id"))
                    assertEquals(1, action.getInt("archive_count"))
                    assertEquals(
                        "old-agent-face",
                        action.getJSONArray("archive").getJSONObject(0).getString("id")
                    )
                }
                if (action.getString("name") == "pineapple.png") {
                    sawPineappleArchive = true
                    assertEquals("pineapple-new", action.getJSONObject("keep").getString("id"))
                    assertEquals("pineapple-old", action.getJSONArray("archive").getJSONObject(0).getString("id"))
                }
            }
            assertTrue(sawAgentFaceArchive)
            assertTrue(sawPineappleArchive)
            assertTrue(cleanup.getString("prepublish_command").contains("agent_payload_contract.py"))
            val active = driveRootSummary.getJSONObject("active_command_manifest")
            assertEquals("cleanup_required", active.getString("status"))
            assertFalse(active.getBoolean("ready"))
            assertEquals(
                "new-agent-face",
                active.getJSONObject("agent_face_json").getString("drive_file_id")
            )
            assertEquals(
                driveRootSummary.getString("agent_face_json_sha256"),
                active.getJSONObject("agent_face_json").getString("local_sha256")
            )
            assertTrue(
                active.getJSONArray("cleanup_required_actions")
                    .join("\n")
                    .contains("archive_duplicate_drive_root_files_except_keep_candidates")
            )
            val driveRootFieldProof = summary.getJSONObject("field_proof")
                .getJSONObject("requirements_by_id")
                .getJSONObject("drive_root_cleanup_clean")
            val driveRootFieldProofBlockers = driveRootFieldProof.getJSONArray("blockers").join("\n")
            assertTrue(driveRootFieldProofBlockers.contains("active_command_manifest_status_not_ready"))
            assertTrue(driveRootFieldProofBlockers.contains("active_command_manifest_ready_false"))
            assertFalse(driveRootFieldProofBlockers.contains("active_command_manifest_payload_sha_missing"))
            assertEquals(
                active.getJSONObject("agent_face_json").getString("local_sha256"),
                driveRootFieldProof.getJSONObject("observed")
                    .getJSONObject("active_command_manifest")
                    .getJSONObject("agent_face_json")
                    .getString("local_sha256")
            )
            assertTrue(
                driveRootSummary.getJSONArray("agent_face_contract_failures")
                    .join("\n")
                    .contains("decision_authority must be Agent")
            )
        } finally {
            bundle.deleteRecursively()
            outputFile.delete()
        }
    }

    @Test
    fun analyzerBuildsCleanupPlanWhenDriveRootSearchListingIsMissing() {
        val bundle = Files.createTempDirectory("clawhark-war-drive-root-no-search").toFile()
        val outputFile = Files.createTempFile("clawhark-war-drive-root-no-search", ".json").toFile()
        try {
            File(bundle, "drive-health").mkdirs()
            File(bundle, "drive-health/health.jsonl").writeText(
                JSONObject()
                    .put("type", "health_snapshot")
                    .put("timestamp_ms", 2_000L)
                    .toString() + "\n"
            )
            val driveRoot = File(bundle, "drive-root").also { it.mkdirs() }
            File(driveRoot, "agent_face.json").writeText(
                JSONObject()
                    .put("updated_at_ms", 1_000L)
                    .put("expires_at_ms", 1_500L)
                    .put("background_image", "drive_background_ref.png")
                    .put("headline", "Legacy")
                    .put("message", "Missing Agent envelope.")
                    .toString()
            )
            File(driveRoot, "drive_background_ref.png").writeBytes(byteArrayOf(4, 5, 6, 7))
            val run = runAnalyzer(bundle, outputFile, "--json")
            assertEquals(run.output, 0, run.exitCode)
            val driveRootSummary = JSONObject(run.output)
                .getJSONObject("drive_root")
            val cleanup = driveRootSummary
                .getJSONObject("drive_root_cleanup_plan")

            assertEquals("cleanup_required", cleanup.getString("status"))
            assertEquals(0, cleanup.getJSONObject("referenced_background").getInt("candidate_count"))
            assertTrue(
                cleanup.getJSONArray("required_actions")
                    .join("\n")
                    .contains("publish_referenced_background_to_drive_root")
            )
            val active = driveRootSummary.getJSONObject("active_command_manifest")
            assertEquals("cleanup_required", active.getString("status"))
            assertFalse(active.getBoolean("ready"))
            assertTrue(active.getJSONArray("cleanup_required_actions").length() > 0)
        } finally {
            bundle.deleteRecursively()
            outputFile.delete()
        }
    }

    @Test
    fun analyzerSurfacesAgentFaceRejectionForAgentRepair() {
        val bundle = Files.createTempDirectory("clawhark-war-agent-face-rejection").toFile()
        val outputFile = Files.createTempFile("clawhark-war-agent-face-rejection", ".json").toFile()
        try {
            File(bundle, "drive-health").mkdirs()
            File(bundle, "drive-health/health.jsonl").writeText(
                JSONObject()
                    .put("type", "health_snapshot")
                    .put("timestamp_ms", 123_500L)
                    .put("agent_face_last_payload_rejected", true)
                    .put("agent_face_last_rejection_at_ms", 123_456L)
                    .put(
                        "agent_face_last_rejection_reason",
                        "agent_face.json is not publishable to the watch: control plane fields"
                    )
                    .put("agent_face_last_rejection_action_required", "publish_valid_agent_drive_payload")
                    .put("agent_face_last_rejection_payload_sha256", "b".repeat(64))
                    .put("agent_face_last_rejection_payload_bytes", 222)
                    .put("agent_face_last_rejection_json_object_valid", true)
                    .put("agent_face_last_rejection_top_level_keys", JSONArray().put("watchface_lines"))
                    .toString() + "\n"
            )
            val statusDir = File(bundle, "status").also { it.mkdirs() }
            File(statusDir, "agent_face.rejection.json").writeText(
                JSONObject()
                    .put("source", "drive")
                    .put("rejected_at_ms", 123_456L)
                    .put("payload_sha256", "b".repeat(64))
                    .put("payload_bytes", 222)
                    .put("reason", "control plane fields")
                    .put("json_object_valid", true)
                    .put("top_level_keys", JSONArray().put("watchface_lines"))
                    .put("action_required", "publish_valid_agent_drive_payload")
                    .toString()
            )
            val run = runAnalyzer(bundle, outputFile, "--json")
            assertEquals(run.output, 0, run.exitCode)
            val summary = JSONObject(run.output)
            val rejection = summary.getJSONObject("agent_face_rejection")
            assertTrue(rejection.getBoolean("present"))
            assertEquals(1, rejection.getInt("rows"))
            assertTrue(rejection.getBoolean("marker_present"))
            assertEquals(
                "publish_valid_agent_drive_payload",
                rejection.getJSONObject("latest").getString("action_required")
            )
            assertTrue(
                rejection.getJSONObject("latest").getString("reason")
                    .contains("control plane fields")
            )
            val driveRootFieldProof = summary.getJSONObject("field_proof")
                .getJSONObject("requirements_by_id")
                .getJSONObject("drive_root_cleanup_clean")
            assertTrue(
                driveRootFieldProof.getJSONArray("blockers")
                    .join("\n")
                    .contains("agent_face_payload_rejected_on_watch")
            )
        } finally {
            bundle.deleteRecursively()
            outputFile.delete()
        }
    }

    private fun runAnalyzer(
        bundle: File,
        outputFile: File,
        vararg args: String
    ): ScriptProcessResult {
        val script = File("../skills/clawhark-watch/scripts/analyze_war_logs.py").absoluteFile
        return ScriptProcessRunner.run(
            description = "analyzer",
            timeoutSeconds = 20,
            command = listOf("python3", script.path, bundle.absolutePath) + args.toList(),
            outputFile = outputFile,
            deleteOutput = false
        )
    }

    private fun writeDiagnosticSegment(
        directory: File,
        sequence: Int,
        previousSha256: String?,
        startedAtMs: Long = sequence * 1_000L
    ): File {
        val header = JSONObject()
            .put("type", "segment_header")
            .put("schema_version", 2)
            .put("session_id", "test-session")
            .put("process_id", 42)
            .put("sequence", sequence)
            .put("started_at_ms", startedAtMs)
            .put("previous_segment_sha256", previousSha256 ?: JSONObject.NULL)
        val body = buildString {
            append("# CLAWHARK_SEGMENT ").append(header).append('\n')
            append("2026-08-21 12:00:00.000 I/WR.Test: AAC encoding event-").append(sequence).append('\n')
        }
        val footer = JSONObject()
            .put("type", "segment_footer")
            .put("schema_version", 2)
            .put("session_id", "test-session")
            .put("process_id", 42)
            .put("sequence", sequence)
            .put("first_event_at_ms", startedAtMs)
            .put("last_event_at_ms", startedAtMs + 500L)
            .put("sealed_at_ms", startedAtMs + 600L)
            .put("content_sha256", sha256(body.toByteArray()))
            .put("dropped_writes", 0)
        val file = File(directory, "clawhark_test-session_p42_s${sequence.toString().padStart(4, '0')}.log.gz")
        GZIPOutputStream(FileOutputStream(file)).bufferedWriter(Charsets.UTF_8).use { writer ->
            writer.write(body)
            writer.write("# CLAWHARK_SEGMENT ${footer}\n")
        }
        return file
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun runPythonHelper(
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
