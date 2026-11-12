package ai.etti.clawhark

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

class AgentGalaxyLiveTestScriptTest {
    @Test
    fun liveTestReportsClosedAdvertisedPortWithoutInstalling() {
        val root = Files.createTempDirectory("agent-galaxy-live-closed").toFile()
        val fakeAdb = File(root, "adb").apply {
            writeText(
                """
                #!/usr/bin/env bash
                if [[ "${'$'}*" == "devices -l" ]]; then
                  printf 'List of devices attached\n'
                  exit 0
                fi
                if [[ "${'$'}*" == "mdns services" ]]; then
                  printf 'List of discovered mdns services\n'
                  printf 'adb-EXAMPLEWATCH5-PAIRING\t_adb-tls-connect._tcp\t127.0.0.1:1\n'
                  exit 0
                fi
                echo "unexpected adb call: ${'$'}*" >&2
                exit 7
                """.trimIndent()
            )
            setExecutable(true)
        }
        try {
            val run = runLiveTest(
                root,
                "--adb", fakeAdb.absolutePath,
                "--host", "127.0.0.1",
                "--install",
                "--strict"
            )

            assertEquals(run.output, 2, run.exitCode)
            val result = JSONObject(run.output)
            assertFalse(result.getBoolean("adb_ready"))
            assertFalse(result.getBoolean("install_attempted"))
            assertEquals("adb_port_closed", result.getString("blocking_condition"))
            assertEquals(
                "re_enable_wireless_debugging_or_use_current_connect_port",
                result.getString("recovery_action")
            )
            val connectAttempts = result.getJSONObject("discovery")
                .getJSONArray("connect_attempts")
            assertTrue(connectAttempts.length() >= 1)
            assertFalse(connectAttempts.getJSONObject(0).getBoolean("port_open"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun liveTestUsesExplicitPixelHostWhenPixelFamilyRequested() {
        val root = Files.createTempDirectory("agent-pixel-live-default-host").toFile()
        val fakeAdb = File(root, "adb").apply {
            writeText(
                """
                #!/usr/bin/env bash
                if [[ "${'$'}*" == "devices -l" ]]; then
                  printf 'List of devices attached\n'
                  exit 0
                fi
                if [[ "${'$'}*" == "mdns services" ]]; then
                  printf 'List of discovered mdns services\n'
                  exit 0
                fi
                if [[ "${'$'}1" == "connect" ]]; then
                  echo "failed to connect to ${'$'}2"
                  exit 1
                fi
                echo "unexpected adb call: ${'$'}*" >&2
                exit 7
                """.trimIndent()
            )
            setExecutable(true)
        }
        try {
            val run = runLiveTest(
                root,
                "--adb", fakeAdb.absolutePath,
                "--family", "pixel_watch",
                "--host", "192.0.2.10",
                "--skip-port-check",
                "--strict"
            )

            assertEquals(run.output, 2, run.exitCode)
            val result = JSONObject(run.output)
            assertEquals("192.0.2.10", result.getString("host"))
            assertEquals("192.0.2.10", result.getJSONArray("hosts").getString(0))
            val candidateEndpoints = result.getJSONObject("discovery")
                .getJSONArray("candidate_endpoints")
                .join("\n")
            assertTrue(candidateEndpoints, candidateEndpoints.contains("192.0.2.10:43913"))
            assertFalse(candidateEndpoints, candidateEndpoints.contains("192.0.2.20"))
            assertFalse(result.getBoolean("adb_ready"))
            assertFalse(result.getBoolean("install_attempted"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun liveTestEndpointCandidatesHonorRepeatedExplicitHosts() {
        val outputFile = Files.createTempFile("agent-live-host-candidates", ".json").toFile()
        try {
            val script = """
                import argparse
                import json
                import sys
                from pathlib import Path
                sys.path.insert(0, str(Path('skills/clawhark-watch/scripts').resolve()))
                import agent_galaxy_live_test as live

                def args(family, hosts):
                    return argparse.Namespace(family=family, host=hosts)

                explicit_hosts = live.live_test_host_candidates(
                    args('pixel_watch', ['192.0.2.20', '192.0.2.20', '192.0.2.10'])
                )
                candidates = live.endpoint_candidates(
                    explicit_hosts,
                    [43913, 43913],
                    [
                        ('adb-watch5', '192.0.2.20', 44763),
                        ('adb-pixel', '192.0.2.10', 43913),
                        ('adb-other', '192.0.2.30', 44444),
                    ],
                )
                print(json.dumps({
                    'pixel_hosts': live.live_test_host_candidates(args('pixel_watch', [])),
                    'samsung_hosts': live.live_test_host_candidates(args('samsung_watch5_pro', [])),
                    'explicit_hosts': explicit_hosts,
                    'candidates': candidates,
                }))
            """.trimIndent()
            val run = runPythonHelper("live host candidate helper", outputFile, script)
            assertEquals(run.output, 0, run.exitCode)
            val result = JSONObject(run.output)
            assertEquals(0, result.getJSONArray("pixel_hosts").length())
            assertEquals(0, result.getJSONArray("samsung_hosts").length())
            assertEquals(2, result.getJSONArray("explicit_hosts").length())
            val candidates = result.getJSONArray("candidates").join("\n")
            assertTrue(candidates, candidates.contains("192.0.2.20:44763"))
            assertTrue(candidates, candidates.contains("192.0.2.10:43913"))
            assertFalse(candidates, candidates.contains("192.0.2.30:44444"))
        } finally {
            outputFile.delete()
        }
    }

    @Test
    fun liveTestAutoDiscoverySkipsConnectedPixelWhenGalaxyRequested() {
        val root = Files.createTempDirectory("agent-galaxy-live-family-select").toFile()
        val pipeline = File(root, "pipeline").apply { mkdirs() }
        File(pipeline, "manifest.json").writeText("""{"overall_ready":true}""")
        File(pipeline, "multi_watch_readiness.json").writeText("""{"watches":[]}""")
        val fakeAdb = File(root, "adb").apply {
            writeText(
                """
                #!/usr/bin/env bash
                if [[ "${'$'}*" == "devices -l" ]]; then
                  printf 'List of devices attached\n'
                  printf 'pixel-serial\tdevice product:pixel model:Google_Pixel_Watch_3\n'
                  printf 'watch5-serial\tdevice product:watch5 model:SM_R920\n'
                  exit 0
                fi
                if [[ "${'$'}*" == "-s pixel-serial shell getprop ro.product.model" ]]; then
                  echo "Google Pixel Watch 3"
                  exit 0
                fi
                if [[ "${'$'}*" == "-s pixel-serial shell getprop ro.product.manufacturer" ]]; then
                  echo "Google"
                  exit 0
                fi
                if [[ "${'$'}*" == "-s watch5-serial shell getprop ro.product.model" ]]; then
                  echo "SM-R920"
                  exit 0
                fi
                if [[ "${'$'}*" == "-s watch5-serial shell getprop ro.product.manufacturer" ]]; then
                  echo "samsung"
                  exit 0
                fi
                if [[ "${'$'}*" == "-s watch5-serial shell am start -n ai.etti.clawhark/.MainActivity -a ai.etti.clawhark.FORCE_UPLOAD" ]]; then
                  echo "Starting: Intent { act=ai.etti.clawhark.FORCE_UPLOAD cmp=ai.etti.clawhark/.MainActivity }"
                  exit 0
                fi
                echo "unexpected adb call: ${'$'}*" >&2
                exit 7
                """.trimIndent()
            )
            setExecutable(true)
        }
        val fakePredeploy = File(root, "predeploy.sh").apply {
            writeText(
                """
                #!/usr/bin/env bash
                if [[ "${'$'}*" != *"--serial watch5-serial"* ]]; then
                  echo "wrong serial: ${'$'}*" >&2
                  exit 8
                fi
                printf 'OK fake predeploy %s\n' "${'$'}*"
                exit 0
                """.trimIndent()
            )
            setExecutable(true)
        }
        val fakeBundle = File(root, "bundle.py").apply {
            writeText(
                """
                #!/usr/bin/env python3
                import json, pathlib, sys
                out = pathlib.Path(sys.argv[sys.argv.index('--output-dir') + 1])
                out.mkdir(parents=True, exist_ok=True)
                (out / 'adb_bundle_manifest.json').write_text(json.dumps({'validation': {'valid': True}}))
                summary = {
                  'duration_hours': 0.1,
                  'mic': {'healthy': True, 'continuous': True},
                  'drive': {
                    'account_rows': 1,
                    'account_identity_error_kinds': {},
                    'manifest_rows': 1,
                    'manifest_verified_false': 0,
                    'background_status': {'verified': True}
                  },
                  'samsung': {
                    'heart_rate_continuous_rows': 4,
                    'heart_rate_continuous_ibi_packet_rows': 4
                  },
                  'hrv': {'accepted_rows': 2},
                  'stress': {'hrv_scored_component_rows': 2, 'hr_only_fallback_rows': 0},
                  'package_versions': {'current': True},
                  'agent_executor': {'authority_true': 1, 'boss_true': 1, 'employee_true': 1},
                  'watchface_decision_trace': {'contract_ready': True},
                  'movement': {'generic_active_rows': 0}
                }
                (out / 'summary.json').write_text(json.dumps(summary))
                print(json.dumps({'validation': {'valid': True}}))
                """.trimIndent()
            )
            setExecutable(true)
        }
        val fakeFinal = File(root, "final.py").apply {
            writeText(
                """
                #!/usr/bin/env python3
                import json, pathlib, sys
                out = pathlib.Path(sys.argv[sys.argv.index('--output') + 1])
                payload = {'validation': {'valid': True, 'component_valid': True}}
                out.write_text(json.dumps(payload))
                print(json.dumps(payload))
                """.trimIndent()
            )
            setExecutable(true)
        }
        try {
            val run = runLiveTest(
                root,
                "--adb", fakeAdb.absolutePath,
                "--pipeline-dir", pipeline.absolutePath,
                "--predeploy-script", fakePredeploy.absolutePath,
                "--adb-bundle-script", fakeBundle.absolutePath,
                "--final-install-script", fakeFinal.absolutePath,
                "--install",
                "--strict"
            )

            assertEquals(run.output, 0, run.exitCode)
            val result = JSONObject(run.output)
            assertEquals("watch5-serial", result.getString("selected_serial"))
            assertTrue(result.getBoolean("adb_ready"))
            assertTrue(result.getJSONObject("validation").getBoolean("valid"))
            val probes = result.getJSONObject("discovery").getJSONArray("connected_device_probes")
            assertEquals("pixel-serial", probes.getJSONObject(0).getString("serial"))
            assertEquals("pixel_watch", probes.getJSONObject(0).getString("detected_family"))
            assertFalse(probes.getJSONObject(0).getBoolean("family_matches"))
            assertEquals("watch5-serial", probes.getJSONObject(1).getString("serial"))
            assertEquals("samsung_watch5_pro", probes.getJSONObject(1).getString("detected_family"))
            assertTrue(probes.getJSONObject(1).getBoolean("family_matches"))
            assertTrue(result.getBoolean("force_upload_requested"))
            assertTrue(result.getBoolean("force_upload_attempted"))
            assertTrue(result.getJSONObject("validation").getBoolean("force_upload_requested"))
            assertTrue(result.getJSONObject("validation").getBoolean("force_upload_attempted"))
            val commands = result.getJSONArray("commands").join("\n")
            assertTrue(commands, commands.contains("watch5-serial"))
            assertTrue(commands, commands.contains("ai.etti.clawhark.FORCE_UPLOAD"))
            assertFalse(commands, commands.contains("pixel-serial"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun liveTestExplicitSerialRejectsPixelWhenGalaxyRequested() {
        val root = Files.createTempDirectory("agent-galaxy-live-explicit-family").toFile()
        val fakeAdb = File(root, "adb").apply {
            writeText(
                """
                #!/usr/bin/env bash
                if [[ "${'$'}*" == "-s pixel-serial get-state" ]]; then
                  echo device
                  exit 0
                fi
                if [[ "${'$'}*" == "-s pixel-serial shell getprop ro.product.model" ]]; then
                  echo "Google Pixel Watch 3"
                  exit 0
                fi
                if [[ "${'$'}*" == "-s pixel-serial shell getprop ro.product.manufacturer" ]]; then
                  echo "Google"
                  exit 0
                fi
                echo "unexpected adb call: ${'$'}*" >&2
                exit 7
                """.trimIndent()
            )
            setExecutable(true)
        }
        try {
            val run = runLiveTest(
                root,
                "--adb", fakeAdb.absolutePath,
                "--serial", "pixel-serial",
                "--family", "samsung_watch5_pro",
                "--install",
                "--strict"
            )

            assertEquals(run.output, 2, run.exitCode)
            val result = JSONObject(run.output)
            assertFalse(result.getBoolean("adb_ready"))
            assertFalse(result.getBoolean("install_attempted"))
            assertEquals("adb_family_mismatch", result.getString("blocking_condition"))
            assertEquals("use_serial_for_requested_watch_family", result.getString("recovery_action"))
            val familyProbe = result.getJSONObject("discovery")
                .getJSONObject("serial_probe")
                .getJSONObject("family_probe")
            assertEquals("pixel_watch", familyProbe.getString("detected_family"))
            assertEquals("samsung_watch5_pro", familyProbe.getString("requested_family"))
            assertFalse(familyProbe.getBoolean("family_matches"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun liveTestExplicitNetworkSerialRejectsPixelWhenGalaxyRequested() {
        val root = Files.createTempDirectory("agent-galaxy-live-network-family").toFile()
        val serial = "127.0.0.1:7777"
        val fakeAdb = File(root, "adb").apply {
            writeText(
                """
                #!/usr/bin/env bash
                if [[ "${'$'}*" == "connect $serial" ]]; then
                  echo "connected to $serial"
                  exit 0
                fi
                if [[ "${'$'}*" == "-s $serial get-state" ]]; then
                  echo device
                  exit 0
                fi
                if [[ "${'$'}*" == "-s $serial shell getprop ro.product.model" ]]; then
                  echo "Google Pixel Watch 3"
                  exit 0
                fi
                if [[ "${'$'}*" == "-s $serial shell getprop ro.product.manufacturer" ]]; then
                  echo "Google"
                  exit 0
                fi
                echo "unexpected adb call: ${'$'}*" >&2
                exit 7
                """.trimIndent()
            )
            setExecutable(true)
        }
        try {
            val run = runLiveTest(
                root,
                "--adb", fakeAdb.absolutePath,
                "--serial", serial,
                "--skip-port-check",
                "--family", "samsung_watch5_pro",
                "--install",
                "--strict"
            )

            assertEquals(run.output, 2, run.exitCode)
            val result = JSONObject(run.output)
            assertFalse(result.getBoolean("adb_ready"))
            assertFalse(result.getBoolean("install_attempted"))
            assertEquals("adb_family_mismatch", result.getString("blocking_condition"))
            val serialProbe = result.getJSONObject("discovery").getJSONObject("serial_probe")
            assertEquals("explicit_serial", serialProbe.getString("source"))
            assertTrue(serialProbe.getBoolean("port_open"))
            val familyProbe = serialProbe.getJSONObject("family_probe")
            assertEquals("pixel_watch", familyProbe.getString("detected_family"))
            assertFalse(familyProbe.getBoolean("family_matches"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun liveTestRunsInstallBundleAndFinalEvidenceWhenSerialReady() {
        val root = Files.createTempDirectory("agent-galaxy-live-ready").toFile()
        val pipeline = File(root, "pipeline").apply { mkdirs() }
        File(pipeline, "manifest.json").writeText("""{"overall_ready":false}""")
        File(pipeline, "multi_watch_readiness.json").writeText("""{"watches":[]}""")
        val fakeAdb = File(root, "adb").apply {
            writeText(
                """
                #!/usr/bin/env bash
                if [[ "${'$'}*" == "-s watch5-serial get-state" ]]; then
                  echo device
                  exit 0
                fi
                if [[ "${'$'}*" == "-s watch5-serial shell getprop ro.product.model" ]]; then
                  echo "SM-R920"
                  exit 0
                fi
                if [[ "${'$'}*" == "-s watch5-serial shell getprop ro.product.manufacturer" ]]; then
                  echo "samsung"
                  exit 0
                fi
                if [[ "${'$'}*" == "-s watch5-serial shell am start -n ai.etti.clawhark/.MainActivity -a ai.etti.clawhark.FORCE_UPLOAD" ]]; then
                  echo "Starting: Intent { act=ai.etti.clawhark.FORCE_UPLOAD cmp=ai.etti.clawhark/.MainActivity }"
                  exit 0
                fi
                echo "unexpected adb call: ${'$'}*" >&2
                exit 7
                """.trimIndent()
            )
            setExecutable(true)
        }
        val fakePredeploy = File(root, "predeploy.sh").apply {
            writeText(
                """
                #!/usr/bin/env bash
                printf 'OK fake predeploy %s\n' "${'$'}*"
                exit 0
                """.trimIndent()
            )
            setExecutable(true)
        }
        val fakeBundle = File(root, "bundle.py").apply {
            writeText(
                """
                #!/usr/bin/env python3
                import json, pathlib, sys
                out = pathlib.Path(sys.argv[sys.argv.index('--output-dir') + 1])
                out.mkdir(parents=True, exist_ok=True)
                (out / 'adb_bundle_manifest.json').write_text(json.dumps({'validation': {'valid': True}}))
                summary = {
                  'duration_hours': 0.05,
                  'mic': {'healthy': True, 'continuous': True},
                  'drive': {
                    'account_rows': 1,
                    'account_identity_error_kinds': {},
                    'manifest_rows': 1,
                    'manifest_verified_false': 0,
                    'background_status': {'verified': True}
                  },
                  'samsung': {
                    'heart_rate_continuous_rows': 4,
                    'heart_rate_continuous_ibi_packet_rows': 4
                  },
                  'hrv': {'accepted_rows': 2},
                  'stress': {'hrv_scored_component_rows': 2, 'hr_only_fallback_rows': 0},
                  'package_versions': {'current': True},
                  'agent_executor': {'authority_true': 1, 'boss_true': 1, 'employee_true': 1},
                  'watchface_decision_trace': {'contract_ready': True},
                  'movement': {'false_positive_risk_reasons': ['generic_active_audited']},
                  'field_proof': {
                    'status': 'fail',
                    'requirement_count': 18,
                    'expected_requirement_count': 18,
                    'failing_requirement_ids': ['battery_attribution_every_runtime_row'],
                    'warning_requirement_ids': [],
                    'missing_requirement_ids': []
                  }
                }
                (out / 'summary.json').write_text(json.dumps(summary))
                print(json.dumps({'validation': {'valid': True}}))
                """.trimIndent()
            )
            setExecutable(true)
        }
        val fakeFinal = File(root, "final.py").apply {
            writeText(
                """
                #!/usr/bin/env python3
                import json, pathlib, sys
                out = pathlib.Path(sys.argv[sys.argv.index('--output') + 1])
                payload = {
                  'validation': {
                    'valid': True,
                    'component_valid': True,
                    'component_failed_device_checks': {}
                  }
                }
                out.write_text(json.dumps(payload))
                print(json.dumps(payload))
                """.trimIndent()
            )
            setExecutable(true)
        }
        try {
            val run = runLiveTest(
                root,
                "--adb", fakeAdb.absolutePath,
                "--serial", "watch5-serial",
                "--pipeline-dir", pipeline.absolutePath,
                "--predeploy-script", fakePredeploy.absolutePath,
                "--adb-bundle-script", fakeBundle.absolutePath,
                "--final-install-script", fakeFinal.absolutePath,
                "--install",
                "--require-hrv-runtime"
            )

            assertEquals(run.output, 0, run.exitCode)
            val result = JSONObject(run.output)
            assertTrue(result.getBoolean("adb_ready"))
            assertEquals("watch5-serial", result.getString("selected_serial"))
            assertTrue(result.getBoolean("install_attempted"))
            assertTrue(result.getBoolean("force_upload_requested"))
            assertTrue(result.getBoolean("force_upload_attempted"))
            assertTrue(result.getBoolean("adb_bundle_valid"))
            assertTrue(result.getBoolean("final_install_component_valid"))
            assertTrue(result.getJSONObject("validation").getBoolean("valid"))
            assertTrue(result.getJSONObject("validation").getBoolean("force_upload_requested"))
            assertTrue(result.getJSONObject("validation").getBoolean("force_upload_attempted"))
            assertTrue(result.getJSONObject("validation").getBoolean("adb_bundle_smoke_valid"))
            assertFalse(result.getJSONObject("validation").getBoolean("field_proof_valid"))
            assertTrue(
                result.getJSONObject("validation")
                    .getJSONArray("missing_perfection_proof")
                    .join("\n")
                    .contains("field_proof:battery_attribution_every_runtime_row")
            )
            val commands = result.getJSONArray("commands").join("\n")
            assertTrue(commands.contains("--install"))
            assertTrue(commands.contains("--require-hrv-runtime"))
            assertTrue(commands.contains("ai.etti.clawhark.FORCE_UPLOAD"))
            assertTrue(File(root, "out/adb_bundle/adb_bundle_manifest.json").isFile)
            assertTrue(File(root, "out/final_install_evidence.json").isFile)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun liveTestRunsPixelDirectApkInstallWithoutHrvRequirement() {
        val root = Files.createTempDirectory("agent-pixel-live-ready").toFile()
        val pipeline = File(root, "pipeline").apply { mkdirs() }
        File(pipeline, "manifest.json").writeText("""{"overall_ready":false}""")
        File(pipeline, "multi_watch_readiness.json").writeText("""{"watches":[]}""")
        val fakeAdb = File(root, "adb").apply {
            writeText(
                """
                #!/usr/bin/env bash
                if [[ "${'$'}*" == "-s pixel-serial get-state" ]]; then
                  echo device
                  exit 0
                fi
                if [[ "${'$'}*" == "-s pixel-serial shell getprop ro.product.model" ]]; then
                  echo "Google Pixel Watch 3"
                  exit 0
                fi
                if [[ "${'$'}*" == "-s pixel-serial shell getprop ro.product.manufacturer" ]]; then
                  echo "Google"
                  exit 0
                fi
                if [[ "${'$'}*" == -s\ pixel-serial\ install\ -r* ]]; then
                  echo Success
                  exit 0
                fi
                if [[ "${'$'}*" == "-s pixel-serial shell am start -n ai.etti.clawhark/.MainActivity -a ai.etti.clawhark.FORCE_UPLOAD" ]]; then
                  echo "Starting: Intent { act=ai.etti.clawhark.FORCE_UPLOAD cmp=ai.etti.clawhark/.MainActivity }"
                  exit 0
                fi
                echo "unexpected adb call: ${'$'}*" >&2
                exit 7
                """.trimIndent()
            )
            setExecutable(true)
        }
        val fakeBundle = File(root, "bundle.py").apply {
            writeText(
                """
                #!/usr/bin/env python3
                import json, pathlib, sys
                sys.path.insert(0, str(pathlib.Path('skills/clawhark-watch/scripts').resolve()))
                import agent_field_proof_contract
                def passing_field_proof():
                    rows = []
                    by_id = {}
                    for requirement in agent_field_proof_contract.FIELD_PROOF_REQUIREMENTS:
                        row = {
                            'id': requirement['id'],
                            'goal_item': requirement['goal_item'],
                            'source_tracker': agent_field_proof_contract.FIELD_PROOF_SOURCE_TRACKER,
                            'tracker_requirement': requirement['tracker_requirement'],
                            'event_types': list(requirement.get('event_types', [])),
                            'required_fields': list(requirement.get('required_fields', [])),
                            'success_criteria': list(requirement.get('success_criteria', [])),
                            'contract_refs': requirement.get('contract_refs', {}),
                            'status': 'pass',
                            'blockers': [],
                            'warnings': [],
                            'observed': {},
                        }
                        rows.append(row)
                        by_id[row['id']] = row
                    ids = [row['id'] for row in rows]
                    return {
                        'schema_version': 1,
                        'role': 'agent_export_field_proof_status',
                        'source_tracker': agent_field_proof_contract.FIELD_PROOF_SOURCE_TRACKER,
                        'status': 'pass',
                        'requirement_count': len(ids),
                        'expected_requirement_count': len(ids),
                        'status_counts': {'pass': len(ids)},
                        'requirement_ids': ids,
                        'missing_requirement_ids': [],
                        'extra_requirement_ids': [],
                        'failing_requirement_ids': [],
                        'warning_requirement_ids': [],
                        'requirements': rows,
                        'requirements_by_id': by_id,
                    }
                out = pathlib.Path(sys.argv[sys.argv.index('--output-dir') + 1])
                out.mkdir(parents=True, exist_ok=True)
                (out / 'adb_bundle_manifest.json').write_text(json.dumps({'validation': {'valid': True}}))
                summary = {
                  'duration_hours': 16.1,
                  'battery': {
                    'meets_16h_target': True,
                    'observed_drain_percent_per_hour': 6.0,
                    'projected_runtime_hours': 16.2,
                    'target_runtime_hours': 16.0
                  },
                  'mic': {'healthy': True, 'continuous': True},
                  'drive': {
                    'account_rows': 1,
                    'account_identity_error_kinds': {},
                    'manifest_rows': 1,
                    'manifest_verified_false': 0,
                    'background_status': {'verified': True}
                  },
                  'heart_rate': {'rows': 8},
                  'hrv': {'accepted_rows': 0},
                  'stress': {'hrv_scored_component_rows': 0, 'hr_only_fallback_rows': 0},
                  'package_versions': {'current': True},
                  'agent_executor': {'authority_true': 1, 'boss_true': 1, 'employee_true': 1},
                  'watchface_decision_trace': {'contract_ready': True},
                  'movement': {'generic_active_rows': 0},
                  'field_proof': passing_field_proof()
                }
                (out / 'summary.json').write_text(json.dumps(summary))
                print(json.dumps({'validation': {'valid': True}}))
                """.trimIndent()
            )
            setExecutable(true)
        }
        val fakeFinal = File(root, "final.py").apply {
            writeText(
                """
                #!/usr/bin/env python3
                import json, pathlib, sys
                out = pathlib.Path(sys.argv[sys.argv.index('--output') + 1])
                payload = {'validation': {'valid': True, 'component_valid': True}}
                out.write_text(json.dumps(payload))
                print(json.dumps(payload))
                """.trimIndent()
            )
            setExecutable(true)
        }
        try {
            val run = runLiveTest(
                root,
                "--adb", fakeAdb.absolutePath,
                "--label", "pixel",
                "--family", "pixel_watch",
                "--serial", "pixel-serial",
                "--pipeline-dir", pipeline.absolutePath,
                "--adb-bundle-script", fakeBundle.absolutePath,
                "--final-install-script", fakeFinal.absolutePath,
                "--install",
                "--install-mode", "adb_apks",
                "--require-field-proof",
                "--strict"
            )

            assertEquals(run.output, 0, run.exitCode)
            val result = JSONObject(run.output)
            assertEquals("pixel", result.getString("label"))
            assertEquals("pixel_watch", result.getString("family"))
            assertEquals("adb_apks", result.getString("install_mode"))
            assertTrue(result.getBoolean("install_attempted"))
            assertTrue(result.getBoolean("force_upload_requested"))
            assertTrue(result.getBoolean("force_upload_attempted"))
            assertTrue(result.getJSONObject("validation").getBoolean("valid"))
            assertTrue(result.getJSONObject("validation").getBoolean("force_upload_requested"))
            assertTrue(result.getJSONObject("validation").getBoolean("force_upload_attempted"))
            assertTrue(result.getJSONObject("validation").getBoolean("field_proof_valid"))
            assertTrue(result.getJSONObject("validation").getBoolean("adb_bundle_smoke_valid"))
            val commands = result.getJSONArray("commands").join("\n")
            assertTrue(commands.contains("adb direct APK install"))
            assertTrue(commands.contains("app-debug.apk"))
            assertTrue(commands.contains("watchface-debug.apk"))
            assertTrue(commands.contains("ai.etti.clawhark.FORCE_UPLOAD"))
            assertFalse(commands.contains("watch5_pro_predeploy.sh"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun liveTestStrictRejectsComponentOnlyFinalInstallEvidence() {
        val root = Files.createTempDirectory("agent-galaxy-live-component-only").toFile()
        val pipeline = File(root, "pipeline").apply { mkdirs() }
        File(pipeline, "manifest.json").writeText("""{"overall_ready":false}""")
        File(pipeline, "multi_watch_readiness.json").writeText("""{"watches":[]}""")
        val fakeAdb = File(root, "adb").apply {
            writeText(
                """
                #!/usr/bin/env bash
                if [[ "${'$'}*" == "-s watch5-serial get-state" ]]; then
                  echo device
                  exit 0
                fi
                if [[ "${'$'}*" == "-s watch5-serial shell getprop ro.product.model" ]]; then
                  echo "SM-R920"
                  exit 0
                fi
                if [[ "${'$'}*" == "-s watch5-serial shell getprop ro.product.manufacturer" ]]; then
                  echo "samsung"
                  exit 0
                fi
                if [[ "${'$'}*" == "-s watch5-serial shell am start -n ai.etti.clawhark/.MainActivity -a ai.etti.clawhark.FORCE_UPLOAD" ]]; then
                  echo "Starting: Intent { act=ai.etti.clawhark.FORCE_UPLOAD cmp=ai.etti.clawhark/.MainActivity }"
                  exit 0
                fi
                echo "unexpected adb call: ${'$'}*" >&2
                exit 7
                """.trimIndent()
            )
            setExecutable(true)
        }
        val fakePredeploy = File(root, "predeploy.sh").apply {
            writeText(
                """
                #!/usr/bin/env bash
                exit 0
                """.trimIndent()
            )
            setExecutable(true)
        }
        val fakeBundle = File(root, "bundle.py").apply {
            writeText(
                """
                #!/usr/bin/env python3
                import json, pathlib, sys
                sys.path.insert(0, str(pathlib.Path('skills/clawhark-watch/scripts').resolve()))
                import agent_field_proof_contract
                def passing_field_proof():
                    rows = []
                    by_id = {}
                    for requirement in agent_field_proof_contract.FIELD_PROOF_REQUIREMENTS:
                        row = {
                            'id': requirement['id'],
                            'goal_item': requirement['goal_item'],
                            'source_tracker': agent_field_proof_contract.FIELD_PROOF_SOURCE_TRACKER,
                            'tracker_requirement': requirement['tracker_requirement'],
                            'event_types': list(requirement.get('event_types', [])),
                            'required_fields': list(requirement.get('required_fields', [])),
                            'success_criteria': list(requirement.get('success_criteria', [])),
                            'contract_refs': requirement.get('contract_refs', {}),
                            'status': 'pass',
                            'blockers': [],
                            'warnings': [],
                            'observed': {},
                        }
                        rows.append(row)
                        by_id[row['id']] = row
                    ids = [row['id'] for row in rows]
                    return {
                        'schema_version': 1,
                        'role': 'agent_export_field_proof_status',
                        'source_tracker': agent_field_proof_contract.FIELD_PROOF_SOURCE_TRACKER,
                        'status': 'pass',
                        'requirement_count': len(ids),
                        'expected_requirement_count': len(ids),
                        'status_counts': {'pass': len(ids)},
                        'requirement_ids': ids,
                        'missing_requirement_ids': [],
                        'extra_requirement_ids': [],
                        'failing_requirement_ids': [],
                        'warning_requirement_ids': [],
                        'requirements': rows,
                        'requirements_by_id': by_id,
                    }
                out = pathlib.Path(sys.argv[sys.argv.index('--output-dir') + 1])
                out.mkdir(parents=True, exist_ok=True)
                (out / 'adb_bundle_manifest.json').write_text(json.dumps({'validation': {'valid': True}}))
                summary = {
                  'duration_hours': 16.1,
                  'battery': {
                    'meets_16h_target': True,
                    'observed_drain_percent_per_hour': 6.0,
                    'projected_runtime_hours': 16.2,
                    'target_runtime_hours': 16.0
                  },
                  'mic': {'healthy': True, 'continuous': True},
                  'drive': {
                    'account_rows': 1,
                    'account_identity_error_kinds': {},
                    'manifest_rows': 1,
                    'manifest_verified_false': 0,
                    'background_status': {'verified': True}
                  },
                  'samsung': {
                    'heart_rate_continuous_rows': 4,
                    'heart_rate_continuous_ibi_packet_rows': 4
                  },
                  'hrv': {'accepted_rows': 2},
                  'stress': {'hrv_scored_component_rows': 2, 'hr_only_fallback_rows': 0},
                  'package_versions': {'current': True},
                  'agent_executor': {'authority_true': 1, 'boss_true': 1, 'employee_true': 1},
                  'watchface_decision_trace': {'contract_ready': True},
                  'movement': {'generic_active_rows': 0},
                  'field_proof': passing_field_proof()
                }
                (out / 'summary.json').write_text(json.dumps(summary))
                print(json.dumps({'validation': {'valid': True}}))
                """.trimIndent()
            )
            setExecutable(true)
        }
        val fakeFinal = File(root, "final.py").apply {
            writeText(
                """
                #!/usr/bin/env python3
                import json, pathlib, sys
                out = pathlib.Path(sys.argv[sys.argv.index('--output') + 1])
                payload = {
                  'validation': {
                    'valid': False,
                    'component_valid': True,
                    'component_failed_device_checks': {}
                  }
                }
                out.write_text(json.dumps(payload))
                print(json.dumps(payload))
                """.trimIndent()
            )
            setExecutable(true)
        }
        try {
            val run = runLiveTest(
                root,
                "--adb", fakeAdb.absolutePath,
                "--serial", "watch5-serial",
                "--pipeline-dir", pipeline.absolutePath,
                "--predeploy-script", fakePredeploy.absolutePath,
                "--adb-bundle-script", fakeBundle.absolutePath,
                "--final-install-script", fakeFinal.absolutePath,
                "--install",
                "--require-hrv-runtime",
                "--require-field-proof",
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val result = JSONObject(run.output)
            assertEquals("final_install_evidence_incomplete", result.getString("blocking_condition"))
            assertEquals(
                "regenerate_final_install_evidence_after_pipeline_ready",
                result.getString("recovery_action")
            )
            assertTrue(result.getJSONObject("validation").getBoolean("field_proof_valid"))
            assertTrue(result.getJSONObject("validation").getBoolean("adb_bundle_smoke_valid"))
            assertTrue(result.getJSONObject("validation").getBoolean("final_install_component_valid"))
            assertFalse(result.getJSONObject("validation").getBoolean("final_install_valid"))
            assertFalse(result.getJSONObject("validation").getBoolean("valid"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun liveTestStrictFieldProofRequiresFinal16hSoak() {
        val root = Files.createTempDirectory("agent-galaxy-live-short-soak").toFile()
        val pipeline = File(root, "pipeline").apply { mkdirs() }
        File(pipeline, "manifest.json").writeText("""{"overall_ready":false}""")
        File(pipeline, "multi_watch_readiness.json").writeText("""{"watches":[]}""")
        val fakeAdb = File(root, "adb").apply {
            writeText(
                """
                #!/usr/bin/env bash
                if [[ "${'$'}*" == "-s watch5-serial get-state" ]]; then
                  echo device
                  exit 0
                fi
                if [[ "${'$'}*" == "-s watch5-serial shell getprop ro.product.model" ]]; then
                  echo "SM-R920"
                  exit 0
                fi
                if [[ "${'$'}*" == "-s watch5-serial shell getprop ro.product.manufacturer" ]]; then
                  echo "samsung"
                  exit 0
                fi
                if [[ "${'$'}*" == "-s watch5-serial shell am start -n ai.etti.clawhark/.MainActivity -a ai.etti.clawhark.FORCE_UPLOAD" ]]; then
                  echo "Starting: Intent { act=ai.etti.clawhark.FORCE_UPLOAD cmp=ai.etti.clawhark/.MainActivity }"
                  exit 0
                fi
                echo "unexpected adb call: ${'$'}*" >&2
                exit 7
                """.trimIndent()
            )
            setExecutable(true)
        }
        val fakePredeploy = File(root, "predeploy.sh").apply {
            writeText(
                """
                #!/usr/bin/env bash
                exit 0
                """.trimIndent()
            )
            setExecutable(true)
        }
        val fakeBundle = File(root, "bundle.py").apply {
            writeText(
                """
                #!/usr/bin/env python3
                import json, pathlib, sys
                sys.path.insert(0, str(pathlib.Path('skills/clawhark-watch/scripts').resolve()))
                import agent_field_proof_contract
                def passing_field_proof():
                    rows = []
                    by_id = {}
                    for requirement in agent_field_proof_contract.FIELD_PROOF_REQUIREMENTS:
                        row = {
                            'id': requirement['id'],
                            'goal_item': requirement['goal_item'],
                            'source_tracker': agent_field_proof_contract.FIELD_PROOF_SOURCE_TRACKER,
                            'tracker_requirement': requirement['tracker_requirement'],
                            'event_types': list(requirement.get('event_types', [])),
                            'required_fields': list(requirement.get('required_fields', [])),
                            'success_criteria': list(requirement.get('success_criteria', [])),
                            'contract_refs': requirement.get('contract_refs', {}),
                            'status': 'pass',
                            'blockers': [],
                            'warnings': [],
                            'observed': {},
                        }
                        rows.append(row)
                        by_id[row['id']] = row
                    ids = [row['id'] for row in rows]
                    return {
                        'schema_version': 1,
                        'role': 'agent_export_field_proof_status',
                        'source_tracker': agent_field_proof_contract.FIELD_PROOF_SOURCE_TRACKER,
                        'status': 'pass',
                        'requirement_count': len(ids),
                        'expected_requirement_count': len(ids),
                        'status_counts': {'pass': len(ids)},
                        'requirement_ids': ids,
                        'missing_requirement_ids': [],
                        'extra_requirement_ids': [],
                        'failing_requirement_ids': [],
                        'warning_requirement_ids': [],
                        'requirements': rows,
                        'requirements_by_id': by_id,
                    }
                out = pathlib.Path(sys.argv[sys.argv.index('--output-dir') + 1])
                out.mkdir(parents=True, exist_ok=True)
                (out / 'adb_bundle_manifest.json').write_text(json.dumps({'validation': {'valid': True}}))
                summary = {
                  'duration_hours': 3.0,
                  'battery': {
                    'meets_16h_target': True,
                    'observed_drain_percent_per_hour': 6.0,
                    'projected_runtime_hours': 16.2,
                    'target_runtime_hours': 16.0
                  },
                  'mic': {'healthy': True, 'continuous': True},
                  'drive': {
                    'account_rows': 1,
                    'account_identity_error_kinds': {},
                    'manifest_rows': 1,
                    'manifest_verified_false': 0,
                    'background_status': {'verified': True}
                  },
                  'samsung': {
                    'heart_rate_continuous_rows': 4,
                    'heart_rate_continuous_ibi_packet_rows': 4
                  },
                  'hrv': {'accepted_rows': 2},
                  'stress': {'hrv_scored_component_rows': 2, 'hr_only_fallback_rows': 0},
                  'package_versions': {'current': True},
                  'agent_executor': {'authority_true': 1, 'boss_true': 1, 'employee_true': 1},
                  'watchface_decision_trace': {'contract_ready': True},
                  'movement': {'false_positive_risk_reasons': ['generic_active_audited']},
                  'field_proof': passing_field_proof()
                }
                (out / 'summary.json').write_text(json.dumps(summary))
                print(json.dumps({'validation': {'valid': True}}))
                """.trimIndent()
            )
            setExecutable(true)
        }
        val fakeFinal = File(root, "final.py").apply {
            writeText(
                """
                #!/usr/bin/env python3
                import json, pathlib, sys
                out = pathlib.Path(sys.argv[sys.argv.index('--output') + 1])
                payload = {'validation': {'valid': True, 'component_valid': True}}
                out.write_text(json.dumps(payload))
                print(json.dumps(payload))
                """.trimIndent()
            )
            setExecutable(true)
        }
        try {
            val run = runLiveTest(
                root,
                "--adb", fakeAdb.absolutePath,
                "--serial", "watch5-serial",
                "--pipeline-dir", pipeline.absolutePath,
                "--predeploy-script", fakePredeploy.absolutePath,
                "--adb-bundle-script", fakeBundle.absolutePath,
                "--final-install-script", fakeFinal.absolutePath,
                "--install",
                "--require-hrv-runtime",
                "--require-field-proof",
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val result = JSONObject(run.output)
            assertEquals("field_proof_incomplete", result.getString("blocking_condition"))
            assertEquals(
                "run_full_watch5_field_soak_and_export_until_field_proof_passes",
                result.getString("recovery_action")
            )
            val validation = result.getJSONObject("validation")
            assertTrue(validation.getBoolean("field_proof_valid"))
            assertTrue(validation.getBoolean("adb_bundle_smoke_valid"))
            assertTrue(validation.getBoolean("final_install_valid"))
            assertTrue(validation.getBoolean("final_install_component_valid"))
            assertFalse(validation.getBoolean("valid"))
            val summary = result.getJSONObject("adb_bundle_summary")
            assertFalse(summary.getBoolean("final_soak_valid"))
            assertTrue(
                validation.getJSONArray("missing_perfection_proof").join("\n"),
                validation.getJSONArray("missing_perfection_proof").join("\n")
                    .contains("soak:duration_at_least_16h")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun summaryReportRejectsLoweredBatteryRuntimeTarget() {
        val outputFile = Files.createTempFile("agent-galaxy-live-lowered-battery-target", ".json").toFile()
        try {
            val script = """
                import json
                import sys
                from pathlib import Path
                sys.path.insert(0, str(Path('skills/clawhark-watch/scripts').resolve()))
                import agent_galaxy_live_test
                summary = {
                  'duration_hours': 16.1,
                  'battery': {
                    'meets_16h_target': True,
                    'observed_drain_percent_per_hour': 6.0,
                    'projected_runtime_hours': 16.7,
                    'target_runtime_hours': 15.0
                  }
                }
                print(json.dumps(agent_galaxy_live_test.galaxy_final_soak_checks(summary)))
            """.trimIndent()
            val run = runPythonHelper("final soak helper", outputFile, script)
            assertEquals(run.output, 0, run.exitCode)
            val checks = JSONObject(run.output)
            assertTrue(checks.getBoolean("duration_at_least_16h"))
            assertTrue(checks.getBoolean("battery_meets_16h_target"))
            assertTrue(checks.getBoolean("battery_projected_runtime_at_least_target"))
            assertTrue(checks.getBoolean("battery_observed_drain_present"))
            assertTrue(checks.getBoolean("battery_observed_drain_at_or_below_16h_max"))
            assertTrue(checks.getBoolean("battery_observed_runtime_at_least_target"))
            assertFalse(checks.getBoolean("battery_target_runtime_at_least_16h"))
        } finally {
            outputFile.delete()
        }
    }

    @Test
    fun summaryReportRejectsProjectionWithoutObservedDrain() {
        val outputFile = Files.createTempFile("agent-galaxy-live-missing-observed-drain", ".json").toFile()
        try {
            val script = """
                import json
                import sys
                from pathlib import Path
                sys.path.insert(0, str(Path('skills/clawhark-watch/scripts').resolve()))
                import agent_galaxy_live_test
                summary = {
                  'duration_hours': 16.1,
                  'battery': {
                    'meets_16h_target': True,
                    'projected_runtime_hours': 16.7,
                    'target_runtime_hours': 16.0
                  }
                }
                print(json.dumps(agent_galaxy_live_test.galaxy_final_soak_checks(summary)))
            """.trimIndent()
            val run = runPythonHelper("final soak helper", outputFile, script)
            assertEquals(run.output, 0, run.exitCode)
            val checks = JSONObject(run.output)
            assertTrue(checks.getBoolean("duration_at_least_16h"))
            assertTrue(checks.getBoolean("battery_target_runtime_at_least_16h"))
            assertTrue(checks.getBoolean("battery_meets_16h_target"))
            assertTrue(checks.getBoolean("battery_projected_runtime_at_least_target"))
            assertFalse(checks.getBoolean("battery_observed_drain_present"))
            assertFalse(checks.getBoolean("battery_observed_drain_at_or_below_16h_max"))
            assertFalse(checks.getBoolean("battery_observed_runtime_at_least_target"))
        } finally {
            outputFile.delete()
        }
    }

    @Test
    fun summaryReportRejectsObservedDrainAbove16hBudget() {
        val outputFile = Files.createTempFile("agent-galaxy-live-high-observed-drain", ".json").toFile()
        try {
            val script = """
                import json
                import sys
                from pathlib import Path
                sys.path.insert(0, str(Path('skills/clawhark-watch/scripts').resolve()))
                import agent_galaxy_live_test
                summary = {
                  'duration_hours': 16.1,
                  'battery': {
                    'meets_16h_target': True,
                    'observed_drain_percent_per_hour': 8.0,
                    'projected_runtime_hours': 16.7,
                    'target_runtime_hours': 16.0
                  }
                }
                print(json.dumps(agent_galaxy_live_test.galaxy_final_soak_checks(summary)))
            """.trimIndent()
            val run = runPythonHelper("final soak helper", outputFile, script)
            assertEquals(run.output, 0, run.exitCode)
            val checks = JSONObject(run.output)
            assertTrue(checks.getBoolean("duration_at_least_16h"))
            assertTrue(checks.getBoolean("battery_target_runtime_at_least_16h"))
            assertTrue(checks.getBoolean("battery_observed_drain_present"))
            assertTrue(checks.getBoolean("battery_meets_16h_target"))
            assertTrue(checks.getBoolean("battery_projected_runtime_at_least_target"))
            assertFalse(checks.getBoolean("battery_observed_drain_at_or_below_16h_max"))
            assertFalse(checks.getBoolean("battery_observed_runtime_at_least_target"))
        } finally {
            outputFile.delete()
        }
    }

    @Test
    fun summaryReportRejectsForgedPassingFieldProofShape() {
        val outputFile = Files.createTempFile("agent-galaxy-live-forged-field-proof", ".json").toFile()
        try {
            val script = """
                import json
                import sys
                from pathlib import Path
                sys.path.insert(0, str(Path('skills/clawhark-watch/scripts').resolve()))
                import agent_galaxy_live_test
                summary = {
                  'mic': {'healthy': True, 'continuous': True},
                  'drive': {
                    'account_rows': 1,
                    'account_identity_error_kinds': {},
                    'manifest_rows': 1,
                    'manifest_verified_false': 0,
                    'background_status': {'verified': True}
                  },
                  'heart_rate': {'rows': 8},
                  'hrv': {'accepted_rows': 0},
                  'stress': {'hrv_scored_component_rows': 0, 'hr_only_fallback_rows': 0},
                  'package_versions': {'current': True},
                  'agent_executor': {'authority_true': 1, 'boss_true': 1, 'employee_true': 1},
                  'watchface_decision_trace': {'contract_ready': True},
                  'movement': {'generic_active_rows': 0},
                  'field_proof': {
                    'status': 'pass',
                    'requirement_count': 18,
                    'expected_requirement_count': 18,
                    'failing_requirement_ids': [],
                    'warning_requirement_ids': [],
                    'missing_requirement_ids': []
                  }
                }
                print(json.dumps(agent_galaxy_live_test.galaxy_summary_report(summary, 'pixel_watch')))
            """.trimIndent()
            val run = runPythonHelper("summary report helper", outputFile, script)
            assertEquals(run.output, 0, run.exitCode)
            val report = JSONObject(run.output)
            assertFalse(report.getBoolean("field_proof_valid"))
            assertEquals("fail", report.getString("field_proof_status"))
            assertEquals("pass", report.getString("field_proof_reported_status"))
            assertTrue(
                report.getJSONArray("field_proof_shape_issues").join("\n"),
                report.getJSONArray("field_proof_shape_issues").join("\n")
                    .contains("role_not_agent_export_field_proof_status")
            )
            assertTrue(
                report.getJSONArray("missing_perfection_proof").join("\n"),
                report.getJSONArray("missing_perfection_proof").join("\n")
                    .contains("field_proof_shape:")
            )
        } finally {
            outputFile.delete()
        }
    }

    @Test
    fun liveTestCommandIssueContractsMatchAcceptanceReplay() {
        val outputFile = Files.createTempFile("agent-galaxy-live-command-contract", ".json").toFile()
        try {
            val script = """
                import json
                import sys
                from pathlib import Path
                sys.path.insert(0, str(Path('skills/clawhark-watch/scripts').resolve()))
                import agent_acceptance_run
                import agent_acceptance_verify
                report = {
                    'family': 'samsung_watch5_pro',
                    'selected_serial': 'watch5-serial',
                    'install_mode': 'watch5_predeploy',
                    'tap_watchface_requested': True,
                    'force_upload_requested': True,
                    'force_upload_attempted': True,
                    'commands': [
                        {
                            'argv': [
                                'bash',
                                'watch5_pro_predeploy.sh',
                                '--install',
                                '--require-device',
                                '--require-hrv-runtime'
                            ],
                            'exit_code': 0
                        },
                        {
                            'argv': [
                                'adb',
                                '-s',
                                'watch5-serial',
                                'shell',
                                'am',
                                'start',
                                '-n',
                                'ai.etti.clawhark/.MainActivity',
                                '-a',
                                'ai.etti.clawhark.FORCE_UPLOAD'
                            ],
                            'exit_code': 0
                        },
                        {
                            'argv': [
                                'python3',
                                'agent_adb_bundle.py',
                                '--analyze',
                                '--strict',
                                '--tap-watchface'
                            ],
                            'exit_code': 0
                        }
                    ]
                }
                print(json.dumps({
                    'run': agent_acceptance_run.live_test_command_issues(report),
                    'replay': agent_acceptance_verify.live_test_command_issues(report),
                }))
            """.trimIndent()
            val run = runPythonHelper("command contract helper", outputFile, script)
            assertEquals(run.output, 0, run.exitCode)
            val report = JSONObject(run.output)
            val runIssues = report.getJSONArray("run")
            val replayIssues = report.getJSONArray("replay")
            assertEquals(replayIssues.toString(), runIssues.toString())
            assertEquals(1, countJsonString(runIssues, "final_install_command_missing"))
            assertEquals(0, countJsonString(runIssues, "watch5_predeploy_command_missing"))
            assertEquals(0, countJsonString(runIssues, "adb_bundle_command_missing"))
            assertEquals(0, countJsonString(runIssues, "force_upload_command_missing"))
        } finally {
            outputFile.delete()
        }
    }

    @Test
    fun liveTestShapeValidationContractsMatchAcceptanceReplay() {
        val outputFile = Files.createTempFile("agent-galaxy-live-shape-contract", ".json").toFile()
        try {
            val script = """
                import json
                import sys
                from pathlib import Path
                sys.path.insert(0, str(Path('skills/clawhark-watch/scripts').resolve()))
                import agent_acceptance_run
                import agent_acceptance_verify
                import agent_field_proof_contract
                expected_count = len(agent_field_proof_contract.FIELD_PROOF_REQUIREMENT_IDS)
                report = {
                    'schema_version': 1,
                    'role': 'agent_galaxy_live_test',
                    'label': 'watch5',
                    'family': 'samsung_watch5_pro',
                    'adb_ready': True,
                    'selected_serial': 'watch5-serial',
                    'install_requested': True,
                    'install_attempted': True,
                    'install_mode': 'watch5_predeploy',
                    'adb_bundle_valid': True,
                    'adb_bundle_dir': '/tmp/adb_bundle',
                    'adb_bundle_manifest': '/tmp/adb_bundle/adb_bundle_manifest.json',
                    'adb_bundle_manifest_sha256': 'a' * 64,
                    'tap_watchface_requested': True,
                    'force_upload_requested': True,
                    'force_upload_attempted': True,
                    'field_proof_required': True,
                    'final_install_component_valid': True,
                    'final_install_valid': True,
                    'final_install_evidence': '/tmp/final_install_evidence.json',
                    'final_install_evidence_sha256': 'b' * 64,
                    'final_install_stdout': '/tmp/final_install_stdout.json',
                    'final_install_stdout_sha256': 'c' * 64,
                    'validation': {
                        'valid': True,
                        'adb_bundle_valid': True,
                        'adb_bundle_smoke_valid': True,
                        'field_proof_valid': True,
                        'final_install_valid': True
                    },
                    'adb_bundle_summary': {
                        'summary_present': True,
                        'field_proof_valid': True,
                        'field_proof_status': 'pass',
                        'field_proof_requirement_count': expected_count,
                        'field_proof_expected_requirement_count': expected_count,
                        'field_proof_failing_requirement_ids': [],
                        'field_proof_warning_requirement_ids': [],
                        'field_proof_missing_requirement_ids': [],
                        'field_proof_shape_issues': [],
                        'smoke_valid': True,
                        'final_soak_valid': True,
                        'smoke_checks': {'mic': True},
                        'missing_smoke_checks': [],
                        'final_soak_checks': {'battery': True},
                        'missing_final_soak_checks': [],
                        'missing_perfection_proof': []
                    },
                    'commands': [
                        {
                            'argv': [
                                'bash',
                                'watch5_pro_predeploy.sh',
                                '--install',
                                '--require-device',
                                '--require-hrv-runtime'
                            ],
                            'exit_code': 0
                        },
                        {
                            'argv': [
                                'adb',
                                '-s',
                                'watch5-serial',
                                'shell',
                                'am',
                                'start',
                                '-n',
                                'ai.etti.clawhark/.MainActivity',
                                '-a',
                                'ai.etti.clawhark.FORCE_UPLOAD'
                            ],
                            'exit_code': 0
                        },
                        {
                            'argv': [
                                'python3',
                                'agent_adb_bundle.py',
                                '--analyze',
                                '--strict',
                                '--tap-watchface'
                            ],
                            'exit_code': 0
                        },
                        {
                            'argv': [
                                'python3',
                                'agent_final_install_evidence.py',
                                '--probe-adb',
                                '--adb-bundle',
                                'watch5=/tmp/adb_bundle',
                                '--format',
                                'json',
                                '--tap-watchface'
                            ],
                            'exit_code': 0
                        }
                    ]
                }
                print(json.dumps({
                    'run': agent_acceptance_run.validate_live_test_evidence(report),
                    'replay': agent_acceptance_verify.validate_live_test_report(report),
                }))
            """.trimIndent()
            val run = runPythonHelper("shape contract helper", outputFile, script)
            assertEquals(run.output, 0, run.exitCode)
            val report = JSONObject(run.output)
            val runValidation = report.getJSONObject("run")
            val replayValidation = report.getJSONObject("replay")
            assertEquals(replayValidation.toString(), runValidation.toString())
            assertTrue(runValidation.getBoolean("valid"))
            assertTrue(runValidation.getBoolean("adb_ready"))
            assertEquals(0, runValidation.getJSONArray("issues").length())
        } finally {
            outputFile.delete()
        }
    }

    @Test
    fun liveTestCommandIssueRequiresForceUploadWhenRequested() {
        val outputFile = Files.createTempFile("agent-live-force-upload-contract", ".json").toFile()
        try {
            val script = """
                import json
                import sys
                from pathlib import Path
                sys.path.insert(0, str(Path('skills/clawhark-watch/scripts').resolve()))
                import agent_acceptance_run
                import agent_acceptance_verify
                report = {
                    'family': 'samsung_watch5_pro',
                    'selected_serial': 'watch5-serial',
                    'install_mode': 'watch5_predeploy',
                    'tap_watchface_requested': True,
                    'force_upload_requested': True,
                    'force_upload_attempted': True,
                    'commands': [
                        {
                            'argv': [
                                'bash',
                                'watch5_pro_predeploy.sh',
                                '--install',
                                '--require-device',
                                '--require-hrv-runtime'
                            ],
                            'exit_code': 0
                        },
                        {
                            'argv': [
                                'python3',
                                'agent_adb_bundle.py',
                                '--analyze',
                                '--strict',
                                '--tap-watchface'
                            ],
                            'exit_code': 0
                        },
                        {
                            'argv': [
                                'python3',
                                'agent_final_install_evidence.py',
                                '--probe-adb',
                                '--adb-bundle',
                                'watch5=/tmp/adb_bundle',
                                '--format',
                                'json',
                                '--tap-watchface'
                            ],
                            'exit_code': 0
                        }
                    ]
                }
                print(json.dumps({
                    'run': agent_acceptance_run.live_test_command_issues(report),
                    'replay': agent_acceptance_verify.live_test_command_issues(report),
                }))
            """.trimIndent()
            val run = runPythonHelper("force-upload command contract helper", outputFile, script)
            assertEquals(run.output, 0, run.exitCode)
            val report = JSONObject(run.output)
            val runIssues = report.getJSONArray("run")
            val replayIssues = report.getJSONArray("replay")
            assertEquals(replayIssues.toString(), runIssues.toString())
            assertEquals(1, countJsonString(runIssues, "force_upload_command_missing"))
            assertEquals(0, countJsonString(runIssues, "watch5_predeploy_command_missing"))
            assertEquals(0, countJsonString(runIssues, "adb_bundle_command_missing"))
            assertEquals(0, countJsonString(runIssues, "final_install_command_missing"))
        } finally {
            outputFile.delete()
        }
    }

    @Test
    fun liveTestCommandIssueRejectsNestedNonzeroExitCodes() {
        val outputFile = Files.createTempFile("agent-live-nested-exit-contract", ".json").toFile()
        try {
            val script = """
                import json
                import sys
                from pathlib import Path
                sys.path.insert(0, str(Path('skills/clawhark-watch/scripts').resolve()))
                import agent_acceptance_run
                import agent_acceptance_verify
                report = {
                    'family': 'samsung_watch5_pro',
                    'selected_serial': 'watch5-serial',
                    'install_mode': 'watch5_predeploy',
                    'tap_watchface_requested': True,
                    'commands': [
                        {
                            'argv': [
                                'bash',
                                'watch5_pro_predeploy.sh',
                                '--install',
                                '--require-device',
                                '--require-hrv-runtime'
                            ],
                            'exit_code': 0
                        },
                        {
                            'argv': [
                                'python3',
                                'agent_adb_bundle.py',
                                '--analyze',
                                '--strict',
                                '--tap-watchface'
                            ],
                            'commands': [
                                {
                                    'argv': [
                                        'adb',
                                        '-s',
                                        'watch5-serial',
                                        'pull',
                                        '/sdcard/Android/data/ai.etti.clawhark/files'
                                    ],
                                    'exit_code': 37
                                }
                            ],
                            'exit_code': 0
                        },
                        {
                            'argv': [
                                'python3',
                                'agent_final_install_evidence.py',
                                '--probe-adb',
                                '--adb-bundle',
                                'watch5=/tmp/adb_bundle',
                                '--format',
                                'json',
                                '--tap-watchface'
                            ],
                            'exit_code': 0
                        }
                    ]
                }
                print(json.dumps({
                    'run': agent_acceptance_run.live_test_command_issues(report),
                    'replay': agent_acceptance_verify.live_test_command_issues(report),
                }))
            """.trimIndent()
            val run = runPythonHelper("nested command contract helper", outputFile, script)
            assertEquals(run.output, 0, run.exitCode)
            val report = JSONObject(run.output)
            val runIssues = report.getJSONArray("run")
            val replayIssues = report.getJSONArray("replay")
            assertEquals(replayIssues.toString(), runIssues.toString())
            assertEquals(1, countJsonString(runIssues, "command_exit_code_nonzero"))
            assertEquals(0, countJsonString(runIssues, "watch5_predeploy_command_missing"))
            assertEquals(0, countJsonString(runIssues, "adb_bundle_command_missing"))
            assertEquals(0, countJsonString(runIssues, "final_install_command_missing"))
        } finally {
            outputFile.delete()
        }
    }

    @Test
    fun liveTestCommandIssueIgnoresDisplayNamesForRequiredCommands() {
        val outputFile = Files.createTempFile("agent-live-name-only-command-contract", ".json").toFile()
        try {
            val script = """
                import json
                import sys
                from pathlib import Path
                sys.path.insert(0, str(Path('skills/clawhark-watch/scripts').resolve()))
                import agent_acceptance_run
                import agent_acceptance_verify
                report = {
                    'family': 'samsung_watch5_pro',
                    'selected_serial': 'watch5-serial',
                    'install_mode': 'watch5_predeploy',
                    'tap_watchface_requested': True,
                    'commands': [
                        {
                            'name': 'bash watch5_pro_predeploy.sh --install --require-device --require-hrv-runtime',
                            'argv': ['true'],
                            'exit_code': 0
                        },
                        {
                            'name': 'python3 agent_adb_bundle.py --analyze --strict --tap-watchface',
                            'argv': ['true'],
                            'exit_code': 0
                        },
                        {
                            'name': 'python3 agent_final_install_evidence.py --probe-adb --adb-bundle --format json --tap-watchface',
                            'argv': ['true'],
                            'exit_code': 0
                        }
                    ]
                }
                print(json.dumps({
                    'run': agent_acceptance_run.live_test_command_issues(report),
                    'replay': agent_acceptance_verify.live_test_command_issues(report),
                }))
            """.trimIndent()
            val run = runPythonHelper("name-only command contract helper", outputFile, script)
            assertEquals(run.output, 0, run.exitCode)
            val report = JSONObject(run.output)
            val runIssues = report.getJSONArray("run")
            val replayIssues = report.getJSONArray("replay")
            assertEquals(replayIssues.toString(), runIssues.toString())
            assertEquals(0, countJsonString(runIssues, "command_exit_code_nonzero"))
            assertEquals(1, countJsonString(runIssues, "watch5_predeploy_command_missing"))
            assertEquals(1, countJsonString(runIssues, "adb_bundle_command_missing"))
            assertEquals(1, countJsonString(runIssues, "adb_bundle_tap_watchface_missing"))
            assertEquals(1, countJsonString(runIssues, "final_install_command_missing"))
            assertEquals(1, countJsonString(runIssues, "final_install_tap_watchface_missing"))
        } finally {
            outputFile.delete()
        }
    }

    @Test
    fun liveTestCommandIssueRequiresRequiredTokensInOneInvocation() {
        val outputFile = Files.createTempFile("agent-live-sibling-token-contract", ".json").toFile()
        try {
            val script = """
                import json
                import sys
                from pathlib import Path
                sys.path.insert(0, str(Path('skills/clawhark-watch/scripts').resolve()))
                import agent_acceptance_run
                import agent_acceptance_verify
                report = {
                    'family': 'samsung_watch5_pro',
                    'selected_serial': 'watch5-serial',
                    'install_mode': 'watch5_predeploy',
                    'tap_watchface_requested': True,
                    'commands': [
                        {
                            'argv': [
                                'bash',
                                'watch5_pro_predeploy.sh',
                                '--install',
                                '--require-device',
                                '--require-hrv-runtime'
                            ],
                            'exit_code': 0
                        },
                        {
                            'argv': ['python3', 'wrapper.py'],
                            'commands': [
                                {'argv': ['python3', 'agent_adb_bundle.py'], 'exit_code': 0},
                                {'argv': ['--analyze'], 'exit_code': 0},
                                {'argv': ['--strict'], 'exit_code': 0},
                                {'argv': ['--tap-watchface'], 'exit_code': 0}
                            ],
                            'exit_code': 0
                        },
                        {
                            'argv': [
                                'python3',
                                'agent_final_install_evidence.py',
                                '--probe-adb',
                                '--adb-bundle',
                                'watch5=/tmp/adb_bundle',
                                '--format',
                                'json',
                                '--tap-watchface'
                            ],
                            'exit_code': 0
                        }
                    ]
                }
                print(json.dumps({
                    'run': agent_acceptance_run.live_test_command_issues(report),
                    'replay': agent_acceptance_verify.live_test_command_issues(report),
                }))
            """.trimIndent()
            val run = runPythonHelper("sibling-token command contract helper", outputFile, script)
            assertEquals(run.output, 0, run.exitCode)
            val report = JSONObject(run.output)
            val runIssues = report.getJSONArray("run")
            val replayIssues = report.getJSONArray("replay")
            assertEquals(replayIssues.toString(), runIssues.toString())
            assertEquals(1, countJsonString(runIssues, "adb_bundle_command_missing"))
            assertEquals(1, countJsonString(runIssues, "adb_bundle_tap_watchface_missing"))
            assertEquals(0, countJsonString(runIssues, "watch5_predeploy_command_missing"))
            assertEquals(0, countJsonString(runIssues, "final_install_command_missing"))
            assertEquals(0, countJsonString(runIssues, "final_install_tap_watchface_missing"))
        } finally {
            outputFile.delete()
        }
    }

    @Test
    fun liveTestPixelCommandIssueRequiresSeparateApkInstallLeaves() {
        val outputFile = Files.createTempFile("agent-pixel-live-command-contract", ".json").toFile()
        try {
            val script = """
                import json
                import sys
                from pathlib import Path
                sys.path.insert(0, str(Path('skills/clawhark-watch/scripts').resolve()))
                import agent_acceptance_run
                import agent_acceptance_verify
                report = {
                    'family': 'pixel_watch',
                    'selected_serial': '192.0.2.10:43913',
                    'install_mode': 'adb_apks',
                    'tap_watchface_requested': True,
                    'commands': [
                        {
                            'name': 'adb direct APK install 192.0.2.10:43913',
                            'argv': [
                                'adb', '-s', '192.0.2.10:43913', 'install', '-r',
                                'app/build/outputs/apk/debug/app-debug.apk',
                                'watchface/build/outputs/apk/debug/watchface-debug.apk'
                            ],
                            'commands': [
                                {
                                    'argv': [
                                        'adb', '-s', '192.0.2.10:43913', 'install', '-r',
                                        'app/build/outputs/apk/debug/app-debug.apk'
                                    ],
                                    'exit_code': 0
                                }
                            ],
                            'exit_code': 0
                        },
                        {
                            'argv': [
                                'python3', 'agent_adb_bundle.py',
                                '--analyze', '--strict', '--tap-watchface'
                            ],
                            'exit_code': 0
                        },
                        {
                            'argv': [
                                'python3', 'agent_final_install_evidence.py',
                                '--probe-adb', '--adb-bundle', 'pixel=/tmp/adb_bundle',
                                '--format', 'json', '--tap-watchface'
                            ],
                            'exit_code': 0
                        }
                    ]
                }
                print(json.dumps({
                    'run': agent_acceptance_run.live_test_command_issues(report),
                    'replay': agent_acceptance_verify.live_test_command_issues(report),
                }))
            """.trimIndent()
            val run = runPythonHelper("command contract helper", outputFile, script)
            assertEquals(run.output, 0, run.exitCode)
            val report = JSONObject(run.output)
            val runIssues = report.getJSONArray("run")
            val replayIssues = report.getJSONArray("replay")
            assertEquals(replayIssues.toString(), runIssues.toString())
            assertEquals(0, countJsonString(runIssues, "pixel_app_apk_install_command_missing"))
            assertEquals(1, countJsonString(runIssues, "pixel_watchface_apk_install_command_missing"))
            assertEquals(1, countJsonString(runIssues, "pixel_direct_apk_install_command_missing"))
            assertEquals(0, countJsonString(runIssues, "adb_bundle_command_missing"))
            assertEquals(0, countJsonString(runIssues, "final_install_command_missing"))
        } finally {
            outputFile.delete()
        }
    }

    @Test
    fun liveTestStrictFieldProofFailsShortGalaxySmoke() {
        val root = Files.createTempDirectory("agent-galaxy-live-field-proof").toFile()
        val pipeline = File(root, "pipeline").apply { mkdirs() }
        File(pipeline, "manifest.json").writeText("""{"overall_ready":false}""")
        File(pipeline, "multi_watch_readiness.json").writeText("""{"watches":[]}""")
        val fakeAdb = File(root, "adb").apply {
            writeText(
                """
                #!/usr/bin/env bash
                if [[ "${'$'}*" == "-s watch5-serial get-state" ]]; then
                  echo device
                  exit 0
                fi
                if [[ "${'$'}*" == "-s watch5-serial shell getprop ro.product.model" ]]; then
                  echo "SM-R920"
                  exit 0
                fi
                if [[ "${'$'}*" == "-s watch5-serial shell getprop ro.product.manufacturer" ]]; then
                  echo "samsung"
                  exit 0
                fi
                if [[ "${'$'}*" == "-s watch5-serial shell am start -n ai.etti.clawhark/.MainActivity -a ai.etti.clawhark.FORCE_UPLOAD" ]]; then
                  echo "Starting: Intent { act=ai.etti.clawhark.FORCE_UPLOAD cmp=ai.etti.clawhark/.MainActivity }"
                  exit 0
                fi
                echo "unexpected adb call: ${'$'}*" >&2
                exit 7
                """.trimIndent()
            )
            setExecutable(true)
        }
        val fakePredeploy = File(root, "predeploy.sh").apply {
            writeText(
                """
                #!/usr/bin/env bash
                exit 0
                """.trimIndent()
            )
            setExecutable(true)
        }
        val fakeBundle = File(root, "bundle.py").apply {
            writeText(
                """
                #!/usr/bin/env python3
                import json, pathlib, sys
                out = pathlib.Path(sys.argv[sys.argv.index('--output-dir') + 1])
                out.mkdir(parents=True, exist_ok=True)
                (out / 'adb_bundle_manifest.json').write_text(json.dumps({'validation': {'valid': True}}))
                summary = {
                  'mic': {'healthy': True, 'continuous': True},
                  'drive': {
                    'account_rows': 1,
                    'account_identity_error_kinds': {},
                    'manifest_rows': 1,
                    'manifest_verified_false': 0,
                    'background_status': {'verified': True}
                  },
                  'samsung': {
                    'heart_rate_continuous_rows': 4,
                    'heart_rate_continuous_ibi_packet_rows': 4
                  },
                  'hrv': {'accepted_rows': 2},
                  'stress': {'hrv_scored_component_rows': 2, 'hr_only_fallback_rows': 0},
                  'package_versions': {'current': True},
                  'agent_executor': {'authority_true': 1, 'boss_true': 1, 'employee_true': 1},
                  'watchface_decision_trace': {'contract_ready': True},
                  'movement': {'false_positive_risk_reasons': ['generic_active_audited']},
                  'field_proof': {
                    'status': 'fail',
                    'requirement_count': 18,
                    'expected_requirement_count': 18,
                    'failing_requirement_ids': ['zone2_face_exact_target'],
                    'warning_requirement_ids': [],
                    'missing_requirement_ids': []
                  }
                }
                (out / 'summary.json').write_text(json.dumps(summary))
                print(json.dumps({'validation': {'valid': True}}))
                """.trimIndent()
            )
            setExecutable(true)
        }
        val fakeFinal = File(root, "final.py").apply {
            writeText(
                """
                #!/usr/bin/env python3
                import json, pathlib, sys
                out = pathlib.Path(sys.argv[sys.argv.index('--output') + 1])
                payload = {'validation': {'valid': False, 'component_valid': True}}
                out.write_text(json.dumps(payload))
                print(json.dumps(payload))
                """.trimIndent()
            )
            setExecutable(true)
        }
        try {
            val run = runLiveTest(
                root,
                "--adb", fakeAdb.absolutePath,
                "--serial", "watch5-serial",
                "--pipeline-dir", pipeline.absolutePath,
                "--predeploy-script", fakePredeploy.absolutePath,
                "--adb-bundle-script", fakeBundle.absolutePath,
                "--final-install-script", fakeFinal.absolutePath,
                "--require-field-proof",
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val result = JSONObject(run.output)
            assertTrue(result.getBoolean("adb_ready"))
            assertEquals("field_proof_incomplete", result.getString("blocking_condition"))
            assertTrue(result.getJSONObject("validation").getBoolean("adb_bundle_smoke_valid"))
            assertFalse(result.getJSONObject("validation").getBoolean("field_proof_valid"))
            assertTrue(
                result.getJSONObject("validation")
                    .getJSONArray("missing_perfection_proof")
                    .join("\n")
                    .contains("field_proof:zone2_face_exact_target")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    private fun runLiveTest(root: File, vararg args: String): RunResult {
        val script = File("../skills/clawhark-watch/scripts/agent_galaxy_live_test.py").absoluteFile
        val outputDir = File(root, "out")
        return runProcess(
            description = "live test script",
            timeoutSeconds = 20,
            command = listOf(
                "python3",
                script.path,
                "--output-dir",
                outputDir.absolutePath
            ) + args.toList()
        )
    }

    private fun runPythonHelper(description: String, outputFile: File, script: String): RunResult {
        return runProcess(
            description = description,
            timeoutSeconds = 20,
            command = listOf("python3", "-c", script),
            outputFile = outputFile,
            deleteOutput = false
        )
    }

    private fun runProcess(
        description: String,
        timeoutSeconds: Long,
        command: List<String>,
        outputFile: File = Files.createTempFile("agent-galaxy-live", ".log").toFile(),
        deleteOutput: Boolean = true
    ): RunResult {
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
            return RunResult(process.exitValue(), outputFile.readText())
        } finally {
            if (deleteOutput) outputFile.delete()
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

    private fun countJsonString(array: org.json.JSONArray, value: String): Int {
        var count = 0
        for (index in 0 until array.length()) {
            if (array.getString(index) == value) {
                count += 1
            }
        }
        return count
    }

    private data class RunResult(val exitCode: Int, val output: String)
}
