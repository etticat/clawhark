package ai.etti.clawhark

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AgentBatterySimulationScriptTest {
    @Test
    fun simulationModelsAgentBatteryGovernorWithoutDisablingMic() {
        val root = Files.createTempDirectory("agent-battery-simulation").toFile()
        val watch5 = writeSummary(root, "watch5", summary(drain = 4.0, projectedHours = 25.0))
        try {
            val run = runSimulation(
                "--summary-json",
                "--strict",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(run.output, 0, run.exitCode)
            val simulation = JSONObject(run.output)
            assertEquals("agent_battery_governor_simulation", simulation.getString("role"))
            assertEquals("Agent", simulation.getString("decision_authority"))
            assertEquals("executor_only", simulation.getString("watch_role"))
            assertTrue(simulation.getBoolean("overall_ready_for_field_test"))
            assertTrue(simulation.getJSONObject("mic_policy").getBoolean("mic_never_disabled"))
            val watch = simulation.getJSONArray("watches").getJSONObject(0)
            assertTrue(watch.getBoolean("mic_governor_preserved"))
            assertTrue(watch.getBoolean("mic_runtime_proven"))
            assertEquals(0, watch.getJSONArray("mic_runtime_blockers").length())
            assertTrue(watch.getBoolean("mic_preserved"))
            assertTrue(watch.getBoolean("charging_sensor_suppression_proven"))
            assertEquals(0, watch.getJSONArray("charging_sensor_suppression_blockers").length())
            assertEquals("pass", watch.getString("status"))
            val scenarios = watch.getJSONArray("scenarios")
            val critical = scenarioByName(watch, "critical_battery_survival")
            assertTrue(critical.getBoolean("mic_always_on"))
            assertEquals(4, critical.getInt("cadence_multiplier"))
            assertFalse(critical.getBoolean("keep_samsung_hrv_enabled"))
            assertFalse(critical.getBoolean("keep_passive_movement_enabled"))
            assertEquals(1, critical.getInt("agent_face_multiplier"))
            assertEquals(
                30,
                critical.getJSONObject("cadences").getInt("agent_face_sync_minutes")
            )
            assertEquals(
                4,
                critical.getJSONObject("cadences").getInt("health_presentation_refresh_min_minutes")
            )
            val elevated = scenarioByName(watch, "elevated_drain_local_throttle")
            assertFalse(elevated.getBoolean("keep_passive_movement_enabled"))
            assertEquals(1, elevated.getInt("agent_face_multiplier"))
            assertEquals(
                30,
                elevated.getJSONObject("cadences").getInt("agent_face_sync_minutes")
            )
            assertTrue(elevated.getJSONArray("local_executor_actions").join("\n").contains("pause_passive_movement"))
            assertTrue(elevated.getJSONArray("local_executor_actions").join("\n").contains("keep_agent_face_sync_at_or_below_30m"))
            val charging = scenarioByName(watch, "charging_mic_only_sensor_suppression")
            assertTrue(charging.getBoolean("mic_always_on"))
            assertFalse(charging.getBoolean("non_mic_sensor_tracking_enabled"))
            assertFalse(charging.getBoolean("keep_passive_movement_enabled"))
            assertTrue(charging.getBoolean("charging_sensor_suppressed"))
            assertEquals("charging_mic_only", charging.getString("charging_sensor_suppression_reason"))
            assertTrue(charging.getJSONArray("local_executor_actions").join("\n").contains("suppress_non_mic"))
            assertTrue(scenarios.join("\n").contains("urgent_agent_plan"))
            val urgent = scenarioByName(watch, "urgent_agent_plan")
            assertEquals(1, urgent.getInt("agent_face_multiplier"))
            assertEquals(
                30,
                urgent.getJSONObject("cadences").getInt("agent_face_sync_minutes")
            )
            assertTrue(urgent.getBoolean("keep_passive_movement_enabled"))
            assertTrue(
                simulation.getJSONObject("agent_planning_contract")
                    .getJSONArray("watch_executes")
                    .join("\n")
                    .contains("30-minute Agent Face sync")
            )
            assertTrue(
                simulation.getJSONObject("agent_planning_contract")
                    .getJSONArray("watch_executes")
                    .join("\n")
                    .contains("defer passive movement sensors")
            )
            assertTrue(
                simulation.getJSONObject("agent_planning_contract")
                    .getJSONArray("watch_never_does")
                    .join("\n")
                    .contains("disable_microphone_for_battery")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun strictSimulationFailsWhenChargingRowsDoNotSuppressNonMicSensors() {
        val root = Files.createTempDirectory("agent-battery-simulation-charging-fail").toFile()
        val broken = summary(drain = 4.0, projectedHours = 25.0).apply {
            val executor = getJSONObject("agent_executor")
            executor.put("adaptive_battery_pressures", JSONObject().put("Normal", 62).put("Charging", 2))
            executor.put("adaptive_battery_non_mic_sensor_tracking_true", 64)
            executor.put("adaptive_battery_non_mic_sensor_tracking_false", 0)
            executor.put("adaptive_battery_charging_sensor_suppressed_true", 0)
            executor.put("adaptive_battery_charging_sensor_suppressed_false", 64)
            executor.put("adaptive_battery_charging_policy_rows", 2)
            executor.put("adaptive_battery_charging_mic_always_on_true", 2)
            executor.put("adaptive_battery_charging_mic_always_on_false", 0)
            executor.put("adaptive_battery_charging_non_mic_sensor_tracking_true", 2)
            executor.put("adaptive_battery_charging_non_mic_sensor_tracking_false", 0)
            executor.put("adaptive_battery_charging_sensor_policy_enabled_true", 2)
            executor.put("adaptive_battery_charging_sensor_policy_enabled_false", 0)
            executor.put("adaptive_battery_charging_sensor_suppressed_true_rows", 0)
            executor.put("adaptive_battery_charging_sensor_suppressed_false_rows", 2)
        }
        val watch5 = writeSummary(root, "watch5", broken)
        try {
            val run = runSimulation(
                "--summary-json",
                "--strict",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(run.output, 1, run.exitCode)
            val simulation = JSONObject(run.output)
            val watch = simulation.getJSONArray("watches").getJSONObject(0)
            assertEquals("fail", watch.getString("status"))
            assertFalse(watch.getBoolean("charging_sensor_suppression_proven"))
            assertTrue(
                watch.getJSONArray("charging_sensor_suppression_blockers")
                    .join("\n")
                    .contains("charging_rows_without_non_mic_sensor_suppression")
            )
            assertTrue(
                watch.getJSONArray("charging_sensor_suppression_blockers")
                    .join("\n")
                    .contains("charging_non_mic_sensor_enabled_rows")
            )
            assertTrue(
                watch.getJSONArray("agent_recommendations")
                    .join("\n")
                    .contains("fix_charging_mic_only_sensor_suppression")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun strictSimulationFailsWhenProjectedRuntimeMissesTarget() {
        val root = Files.createTempDirectory("agent-battery-simulation-fail").toFile()
        val watch5 = writeSummary(root, "watch5", summary(drain = 9.0, projectedHours = 11.1))
        try {
            val run = runSimulation(
                "--summary-json",
                "--strict",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(run.output, 1, run.exitCode)
            val simulation = JSONObject(run.output)
            assertEquals("fail", simulation.getString("overall_status"))
            val watch = simulation.getJSONArray("watches").getJSONObject(0)
            assertEquals("fail", watch.getString("status"))
            assertTrue(
                watch.getJSONArray("agent_recommendations")
                    .join("\n")
                    .contains("do_not_start_field_run")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun markdownShowsAgentKnobsWatchActionsScenariosAndMicBlockers() {
        val root = Files.createTempDirectory("agent-battery-simulation-md").toFile()
        val watch5 = writeSummary(
            root,
            "watch5",
            summary(drain = 4.0, projectedHours = 25.0).apply {
                getJSONObject("mic")
                    .put("continuous", false)
                    .put("mic_silenced_true", 1)
            }
        )
        try {
            val run = runSimulation(
                "--summary-json",
                "--format", "markdown",
                "--watch", "watch5=${watch5.absolutePath}"
            )

            assertEquals(run.output, 0, run.exitCode)
            assertTrue(run.output.contains("## Control Contract"))
            assertTrue(run.output.contains("agent_decides: Drive payload copy"))
            assertTrue(run.output.contains("watch_executes: preserve microphone capture"))
            assertTrue(run.output.contains("watch_never_does: disable_microphone_for_battery"))
            assertTrue(run.output.contains("### watch5 (samsung_watch5_pro)"))
            assertTrue(run.output.contains("mic_runtime_blockers: mic_not_continuous, mic_silenced_by_system"))
            assertTrue(run.output.contains("regular_agent_plan"))
            assertTrue(run.output.contains("urgent_agent_plan"))
            assertTrue(run.output.contains("critical_battery_survival"))
            assertTrue(run.output.contains("charging_mic_only_sensor_suppression"))
            assertTrue(run.output.contains("non_mic_sensor_tracking_enabled=false"))
            assertTrue(run.output.contains("charging_sensor_suppressed=true"))
            assertTrue(run.output.contains("agent_allowed_knobs: set_drive_payload_priority_and_reason"))
            assertTrue(run.output.contains("watch_executor_actions: keep_microphone_running"))
            assertTrue(run.output.contains("cadences: recording_upload_minutes="))
        } finally {
            root.deleteRecursively()
        }
    }

    private fun scenarioByName(watch: JSONObject, name: String): JSONObject {
        val scenarios = watch.getJSONArray("scenarios")
        for (index in 0 until scenarios.length()) {
            val item = scenarios.getJSONObject(index)
            if (item.getString("name") == name) return item
        }
        throw AssertionError("missing scenario $name in $watch")
    }

    private fun writeSummary(root: File, name: String, summary: JSONObject): File {
        val file = File(root, "$name.summary.json")
        file.writeText(summary.toString())
        return file
    }

    private fun summary(drain: Double, projectedHours: Double): JSONObject {
        return JSONObject()
            .put("duration_hours", 16.0)
            .put("watch_models", JSONObject().put("SM-R920", 24))
            .put("readiness", JSONObject().put("all_day_ready", projectedHours >= 16.0).put("watch5_hrv_ready", true))
            .put(
                "mic",
                JSONObject()
                    .put("rows", 64)
                    .put("healthy", true)
                    .put("continuous", true)
                    .put("mic_silenced_true", 0)
            )
            .put(
                "battery",
                JSONObject()
                    .put("rows", 16)
                    .put("meets_16h_target", projectedHours >= 16.0)
                    .put("observed_drain_percent_per_hour", drain)
                    .put("projected_runtime_hours", projectedHours)
                    .put("target_runtime_hours", 16.0)
            )
            .put(
                "battery_profile",
                JSONObject().put(
                    "counts",
                    JSONObject().put("battery_profile_name", JSONObject().put("16h_mic_always_on", 16))
                )
            )
            .put(
                "agent_executor",
                JSONObject()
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
                        JSONObject().put("charging_mic_only", 4)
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
                    .put("adaptive_battery_interval_rows", 64)
                    .put("adaptive_battery_pressures", JSONObject().put("Normal", 60).put("Charging", 4))
            )
    }

    private fun runSimulation(vararg args: String): RunResult {
        val script = File("../skills/clawhark-watch/scripts/agent_battery_simulation.py").absoluteFile
        val run = ScriptProcessRunner.run(
            description = "Agent battery simulation",
            timeoutSeconds = 10,
            command = listOf("python3", script.path) + args.toList()
        )
        return RunResult(run.exitCode, run.output)
    }

    private data class RunResult(
        val exitCode: Int,
        val output: String
    )
}
