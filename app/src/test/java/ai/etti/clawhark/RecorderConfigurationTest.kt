package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class RecorderConfigurationTest {
    @Test
    fun clawHarkStatusConstructorStaysBelowJvmSignatureLimit() {
        val source = File("src/main/java/ai/etti/clawhark/ClawHarkStatus.kt").readText()
        val classStart = source.indexOf("data class ClawHarkStatus(")
        assertTrue("ClawHarkStatus data class not found", classStart >= 0)
        val constructorBody = source.substring(
            source.indexOf('(', classStart) + 1,
            primaryConstructorClose(source, classStart)
        )
        val topLevelConstructorFields = Regex("""\bval\s+(\w+)\s*:""")
            .findAll(constructorBody)
            .map { it.groupValues[1] }
            .toList()

        assertTrue(
            "ClawHarkStatus must stay grouped so the JVM can load its constructor/copy methods: " +
                topLevelConstructorFields,
            topLevelConstructorFields.size <= 40
        )
        assertTrue(source.contains("data class StatusHeartRateFields("))
        assertTrue(source.contains("data class StatusHrvFields("))
        assertTrue(source.contains("data class StatusStressFields("))
        assertTrue(source.contains("val heartRateBpm: Double?"))
        assertTrue(source.contains("get() = heartRateFields.heartRateBpm"))
        assertTrue(source.contains("val stressScore: Int?"))
        assertTrue(source.contains("get() = stressFields.stressScore"))
    }

    @Test
    fun watch5VerifierReportsOfflineAdbBeforePackageChecks() {
        val run = runWatch5VerifierWithOfflineAdb("--serial", "watch-offline", "--allow-missing-samsung-aar")

        assertEquals(run.output, 0, run.exitCode)
        assertTrue(run.output.contains("ADB device is not online: offline; skipping on-watch checks"))
        assertFalse(run.output.contains("ai.etti.clawhark not installed"))
        assertFalse(run.output.contains("ai.etti.clawhark.face not installed"))
        assertTrue(run.output.contains("summary: 0 failure(s)"))
    }

    @Test
    fun watch5VerifierFailsStrictRequiredOfflineAdbWithoutPackageFalsePositives() {
        val run = runWatch5VerifierWithOfflineAdb(
            "--serial",
            "watch-offline",
            "--require-device",
            "--allow-missing-samsung-aar"
        )

        assertEquals(run.output, 1, run.exitCode)
        assertTrue(run.output.contains("FAIL ADB device is not online: offline"))
        assertFalse(run.output.contains("ai.etti.clawhark not installed"))
        assertFalse(run.output.contains("ai.etti.clawhark.face not installed"))
        assertTrue(run.output.contains("summary: 1 failure(s)"))
    }

    @Test
    fun driveRootControlFileHelpersTargetExactClawHarkFiles() {
        val query = driveRootFileSearchQuery("folder'id", "agent_face.json")

        assertEquals("'folder\\'id' in parents and name='agent_face.json' and trashed=false", query)
        assertTrue(driveRootFileSearchUrl("folder'id", "agent_face.json").contains("pageSize=10"))
        assertTrue(driveRootFileNameIsSafe("agent_face.json"))
        assertTrue(driveRootFileNameIsSafe("agent_face_background.png"))
        assertFalse(driveRootFileNameIsSafe("nested/agent_face.json"))
        assertFalse(driveRootFileNameIsSafe(" agent_face.json"))
        assertEquals("application/json", driveUploadMimeType("agent_face.json"))
        assertEquals("image/png", driveUploadMimeType("agent_face_background.png"))
    }

    @Test
    fun watch5VerifierFailsWhenPackagedLauncherIconDensityIsMissing() {
        val entries = standardAppApkEntries()
            .filterNot { it == "res/mipmap-xxhdpi-v4/ic_launcher.png" }
        val run = runWatch5VerifierWithFakeAdb(
            """
            #!/usr/bin/env bash
            if [[ "${'$'}*" == "devices" ]]; then
              printf 'List of devices attached\n'
              exit 0
            fi
            echo "unexpected adb call: ${'$'}*" >&2
            exit 7
            """.trimIndent(),
            entries,
            "--allow-missing-samsung-aar"
        )

        assertEquals(run.output, 1, run.exitCode)
        assertTrue(run.output.contains("FAIL app/build/outputs/apk/debug/app-debug.apk missing packaged launcher icon for xxhdpi"))
    }

    @Test
    fun watch5VerifierFailsWhenSamsungAarWasNotPackagedIntoRebuiltApk() {
        val run = runWatch5VerifierWithFakeAdbWithSamsungAar(
            """
            #!/usr/bin/env bash
            if [[ "${'$'}*" == "devices" ]]; then
              printf 'List of devices attached\n'
              exit 0
            fi
            echo "unexpected adb call: ${'$'}*" >&2
            exit 7
            """.trimIndent(),
            standardAppApkEntries()
        )

        assertEquals(run.output, 1, run.exitCode)
        assertTrue(run.output, run.output.contains("OK   Samsung Health Sensor SDK AAR contents verified"))
        assertTrue(
            run.output,
            run.output.contains("FAIL app/build/outputs/apk/debug/app-debug.apk missing packaged Samsung SDK class reference")
        )
        assertTrue(run.output, run.output.contains("rebuild after adding app/libs/samsung-health-sensor-api.aar"))
    }

    @Test
    fun watch5VerifierCanPreflightCandidateSamsungAarWithoutPackagingIt() {
        val candidateRoot = Files.createTempDirectory("clawhark-samsung-aar-candidate").toFile()
        try {
            val candidate = File(candidateRoot, "candidate/samsung-health-sensor-api.aar")
            writeSamsungSensorAar(candidate)

            val run = runWatch5VerifierWithFakeAdb(
                """
                #!/usr/bin/env bash
                if [[ "${'$'}*" == "devices" ]]; then
                  printf 'List of devices attached\n'
                  exit 0
                fi
                echo "unexpected adb call: ${'$'}*" >&2
                exit 7
                """.trimIndent(),
                standardAppApkEntries(),
                "--samsung-aar",
                candidate.absolutePath
            )

            assertEquals(run.output, 1, run.exitCode)
            assertTrue(run.output, run.output.contains("OK   Samsung Health Sensor SDK candidate AAR present: ${candidate.absolutePath}"))
            assertTrue(run.output, run.output.contains("OK   Samsung Health Sensor SDK AAR contents verified"))
            assertTrue(run.output, run.output.contains("WARN candidate AAR is not packaged yet; run: mkdir -p app/libs && cp"))
            assertTrue(run.output, run.output.contains("FAIL app/libs/samsung-health-sensor-api.aar missing"))
            assertFalse(run.output, run.output.contains("missing packaged Samsung SDK class reference"))
        } finally {
            candidateRoot.deleteRecursively()
        }
    }

    @Test
    fun watch5VerifierPassesStrictWatch5WithPackagedSamsungAarAndSamsungHeartRateTrackerStarted() {
        val dynamicContextJson = listOf(
            """"agent_face_drive_backed":true""",
            """"agent_face_decision_signature":"sig-dynamic-80"""",
            """"agent_face_decision_signature_version":1""",
            """"agent_face_dynamic_context_mode":"weather"""",
            """"agent_face_dynamic_context_active":true""",
            """"agent_face_dynamic_context_eligible":true""",
            """"agent_face_dynamic_context_eligibility_reason":"eligible"""",
            """"agent_face_dynamic_context_priority":80""",
            """"agent_face_dynamic_context_effective_priority":80""",
            """"agent_face_dynamic_context_priority_fresh_for_ms":600000""",
            """"agent_face_dynamic_context_priority_decay_per_hour":12.0""",
            """"agent_face_dynamic_context_feedback_key":"dynamic-weather-80"""",
            """"agent_face_dynamic_context_visible_line_count":4""",
            """"agent_face_dynamic_context_min_visible_lines":3""",
            """"agent_face_dynamic_context_min_takeover_priority":25""",
            """"agent_face_dynamic_context_candidate":true""",
            """"agent_face_dynamic_context_selected":true""",
            """"agent_face_dynamic_context_selection_reason":"selected"""",
            """"agent_face_dynamic_context_selection_outcome":"selected"""",
            """"agent_face_priority_feedback_schema_version":1""",
            """"agent_face_priority_feedback_events":[{"target":"dynamic_context","feedback_key":"dynamic-weather-80","feedback_key_source":"companion","feedback_key_generated":false,"outcome":"selected","reason":"selected","decision_signature":"sig-dynamic-80","decision_signature_version":1,"effective_priority":80,"base_priority":80,"mode":"weather","priority_fresh_for_ms":600000,"priority_decay_per_hour":12.0,"selected":true,"candidate":true,"visible_line_count":4,"min_visible_lines":3,"min_takeover_priority":25}]"""
        ).joinToString(",")
        val run = runWatch5VerifierWithFakeAdbWithPackagedSamsungAar(
            """
            #!/usr/bin/env bash
            args="${'$'}*"
            if [[ "${'$'}args" == "devices" ]]; then
              printf 'List of devices attached\nwatch5\tdevice\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"get-state"* ]]; then
              echo device
              exit 0
            fi
            if [[ "${'$'}args" == *"getprop ro.product.manufacturer"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.brand"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.model"* ]]; then echo "Galaxy Watch5 Pro"; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.build.version.sdk"* ]]; then echo 35; exit 0; fi
            if [[ "${'$'}args" == *"pm list packages"* ]]; then
              printf 'package:ai.etti.clawhark\npackage:ai.etti.clawhark.face\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys wallpaper"* ]]; then
              printf 'mWallpaperComponent=ComponentInfo{ai.etti.clawhark.face/com.google.android.wearable.watchface.WatchFaceService}\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys package ai.etti.clawhark"* ]]; then
              printf 'Packages:\n  Package [ai.etti.clawhark] targetSdk=33\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"cmd package check-permission"* ]]; then
              echo granted
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/clawhark_status.json"* ]]; then
              cat <<'JSON'
            ${watch5BridgeStatusJson(dynamicContextJson)}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/health_latest.json"* ]]; then
              cat <<'JSON'
            {"watch_model":"Galaxy Watch5 Pro","heart_rate_presentation_visible_text":"HR 72","samsung_health_sensor_sdk_available":true,"app_target_sdk_int":33,"samsung_health_sensor_core_permissions":["android.permission.BODY_SENSORS"],"samsung_health_sensor_advanced_permissions":[],"samsung_health_sensor_missing_core_permissions":[],"samsung_health_sensor_missing_advanced_permissions":[],"samsung_heart_rate_ibi_supported":true,"samsung_heart_rate_tracker_started":true,"samsung_health_sensor_started_tracker_types":["HEART_RATE_CONTINUOUS"],"samsung_health_sensor_tracker_start_errors":[],"samsung_health_platform_connected":true,${watch5RawSensorProbeJsonFields()},${watch5HeartRateContinuousStreamJsonFields()},$dynamicContextJson}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys audio"* ]]; then
              printf 'source client=MIC pack:ai.etti.clawhark\n  silenced:false\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"exec-out screencap -p"* ]]; then
              printf '\211PNG\r\n\032\n'
              exit 0
            fi
            echo "unexpected adb call: ${'$'}args" >&2
            exit 7
            """.trimIndent(),
            "--serial",
            "watch5",
            "--require-device"
        )

        assertEquals(run.output, 0, run.exitCode)
        assertTrue(run.output, run.output.contains("OK   Samsung Health Sensor SDK AAR contents verified"))
        assertTrue(
            run.output,
            run.output.contains(
                "OK   app/build/outputs/apk/debug/app-debug.apk packages Samsung SDK class reference: " +
                    "com/samsung/android/service/health/tracking/HealthTrackingService"
            )
        )
        assertTrue(run.output, run.output.contains("OK   Samsung HEART_RATE_CONTINUOUS tracker started"))
        assertTrue(run.output, run.output.contains("OK   health latest includes Samsung raw sensor diagnostic probe"))
        assertTrue(run.output, run.output.contains("OK   dumpsys audio exact ClawHark MIC source confirmed"))
        assertTrue(run.output, run.output.contains("OK   dumpsys wallpaper reports ClawHark WFF face selected"))
        assertTrue(run.output, run.output.contains("OK   bridge status includes current 16h runtime battery profile"))
        assertTrue(run.output, run.output.contains("OK   screenshot saved to "))
        assertTrue(run.output, run.output.contains("summary: 0 failure(s)"))
    }

    @Test
    fun watch5VerifierAcceptsSamsungGenericWffRuntimeSelection() {
        val idleDecisionSignatureJson = listOf(
            """"agent_face_drive_backed":false""",
            """"agent_face_decision_signature":"agent_face_drive_backed=false|agent_face_mode=idle"""",
            """"agent_face_decision_signature_version":1"""
        ).joinToString(",")
        val run = runWatch5VerifierWithFakeAdbWithPackagedSamsungAar(
            """
            #!/usr/bin/env bash
            args="${'$'}*"
            if [[ "${'$'}args" == "devices" ]]; then
              printf 'List of devices attached\nwatch5\tdevice\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"get-state"* ]]; then echo device; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.manufacturer"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.brand"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.model"* ]]; then echo "Galaxy Watch5 Pro"; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.build.version.sdk"* ]]; then echo 35; exit 0; fi
            if [[ "${'$'}args" == *"pm list packages"* ]]; then
              printf 'package:ai.etti.clawhark\npackage:ai.etti.clawhark.face\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys wallpaper"* ]]; then
              printf 'mWallpaperComponent=ComponentInfo{com.samsung.wear.watchface.runtime/com.google.wear.watchface.runtime.DeclarativeWatchFaceRuntime0}\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys package ai.etti.clawhark"* ]]; then
              printf 'Packages:\n  Package [ai.etti.clawhark] targetSdk=33\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"cmd package check-permission"* ]]; then echo granted; exit 0; fi
            if [[ "${'$'}args" == *"files/status/clawhark_status.json"* ]]; then
              cat <<'JSON'
            ${watch5BridgeStatusJson(idleDecisionSignatureJson)}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/health_latest.json"* ]]; then
              cat <<'JSON'
            {"watch_model":"Galaxy Watch5 Pro","heart_rate_presentation_visible_text":"HR 72","samsung_health_sensor_sdk_available":true,"app_target_sdk_int":33,"samsung_health_sensor_core_permissions":["android.permission.BODY_SENSORS"],"samsung_health_sensor_advanced_permissions":[],"samsung_health_sensor_missing_core_permissions":[],"samsung_health_sensor_missing_advanced_permissions":[],"samsung_heart_rate_ibi_supported":true,"samsung_heart_rate_tracker_started":true,"samsung_health_sensor_started_tracker_types":["HEART_RATE_CONTINUOUS"],"samsung_health_sensor_tracker_start_errors":[],"samsung_health_platform_connected":true,${watch5RawSensorProbeJsonFields()},${watch5HeartRateContinuousStreamJsonFields()},$idleDecisionSignatureJson}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys audio"* ]]; then
              printf 'source client=MIC pack:ai.etti.clawhark\n  silenced:false\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"exec-out screencap -p"* ]]; then
              printf '\211PNG\r\n\032\n'
              exit 0
            fi
            echo "unexpected adb call: ${'$'}args" >&2
            exit 7
            """.trimIndent(),
            "--serial",
            "watch5",
            "--require-device"
        )

        assertEquals(run.output, 0, run.exitCode)
        assertTrue(
            run.output,
            run.output.contains("OK   dumpsys wallpaper reports generic WFF runtime active")
        )
        assertFalse(run.output, run.output.contains("priority feedback audit missing"))
        assertTrue(run.output, run.output.contains("summary: 0 failure(s)"))
    }

    @Test
    fun finalInstallEvidenceAcceptsSamsungGenericWffRuntimeWithPackageStatusAndScreenshotProof() {
        val run = runFinalInstallEvidenceWithFakeAdb(
            finalInstallEvidenceFakeAdbScript(watchfaceVersionAligned = true)
        )

        assertEquals(run.output, 0, run.exitCode)
        val json = JSONObject(run.output)
        val device = json.getJSONObject("evidence").getJSONArray("devices").getJSONObject(0)
        val probe = device.getJSONObject("adb_probe")
        assertTrue(device.getBoolean("watchface_selected"))
        assertEquals("adb_probe", device.getString("watchface_selected_source"))
        assertEquals("generic_wff_runtime", probe.getString("watchface_selection_kind"))
        assertEquals(
            "com.samsung.wear.watchface.runtime/com.google.wear.watchface.runtime.DeclarativeWatchFaceRuntime0",
            probe.getString("watchface_selected_runtime_component")
        )
        assertTrue(probe.getBoolean("watchface_screenshot_valid_png"))
        assertEquals("ai.etti.clawhark.face", probe.getString("watchface_selected_package"))
        assertTrue(json.getJSONObject("validation").getBoolean("valid"))
    }

    @Test
    fun finalInstallEvidenceRejectsSamsungGenericWffRuntimeWithoutAlignedWatchfaceStatus() {
        val run = runFinalInstallEvidenceWithFakeAdb(
            finalInstallEvidenceFakeAdbScript(watchfaceVersionAligned = false)
        )

        assertEquals(run.output, 1, run.exitCode)
        val json = JSONObject(run.output)
        val device = json.getJSONObject("evidence").getJSONArray("devices").getJSONObject(0)
        val failures = json.getJSONObject("validation")
            .getJSONObject("failed_device_checks")
            .getJSONArray("watch5")
            .join("\n")
        assertFalse(device.getBoolean("watchface_selected"))
        assertTrue(failures.contains("watchface_selected"))
    }

    @Test
    fun finalInstallEvidenceNamesChargingHrvDeferralBlocker() {
        val chargingHrvSuppressedHealth = JSONObject()
            .put("hrv_available", false)
            .put("hrv_availability_source", "battery_policy")
            .put("hrv_availability_reason", "charging_mic_only")
            .put("battery_charging", true)
            .put("adaptive_battery_pressure", "Charging")
            .put("adaptive_battery_non_mic_sensor_tracking_enabled", false)
            .put("adaptive_battery_charging_sensor_suppressed", true)
            .put("adaptive_battery_charging_sensor_suppression_reason", "charging_mic_only")
            .put("adaptive_battery_keep_samsung_hrv_enabled", false)
            .put(
                "samsung_health_sensor_tracker_start_errors",
                JSONArray().put("continuous trackers stopped by policy: charging_mic_only")
            )
        val run = runFinalInstallEvidenceWithFakeAdb(
            finalInstallEvidenceFakeAdbScript(
                watchfaceVersionAligned = true,
                healthJsonOverride = chargingHrvSuppressedHealth
            )
        )

        assertEquals(run.output, 1, run.exitCode)
        val json = JSONObject(run.output)
        val device = json.getJSONObject("evidence").getJSONArray("devices").getJSONObject(0)
        val probe = device.getJSONObject("adb_probe")
        val failures = json.getJSONObject("validation")
            .getJSONObject("failed_device_checks")
            .getJSONArray("watch5")
            .join("\n")
        val blockers = probe.getJSONArray("hrv_blockers").join("\n")
        assertFalse(device.getBoolean("hrv_verified"))
        assertTrue(failures, failures.contains("hrv_verified"))
        assertTrue(probe.getBoolean("hrv_deferred_by_charging_mic_only"))
        assertEquals(
            "off_charger_on_wrist_non_mic_sensors_enabled",
            probe.getString("hrv_required_runtime_condition")
        )
        assertTrue(blockers, blockers.contains("hrv_deferred_by_charging_mic_only"))
        assertTrue(blockers, blockers.contains("accepted_rmssd_missing"))
        assertTrue(blockers, blockers.contains("samsung_ibi_samples_missing"))
    }

    @Test
    fun agentBatterySimulationSeparatesGovernorMicPolicyFromRuntimeMicProof() {
        val run = runBatterySimulationHelper(
            batterySimulationSummary(
                micHealthy = false,
                micContinuous = false,
                micSilencedRows = 2
            ),
            strict = true
        )

        assertEquals(run.output, 1, run.exitCode)
        val json = JSONObject(run.output)
        val watch = json.getJSONArray("watches").getJSONObject(0)
        val failures = json.getJSONObject("validation")
            .getJSONObject("watch_failures")
            .getJSONArray("watch5")
            .join("\n")
        assertTrue(watch.getBoolean("mic_governor_preserved"))
        assertFalse(watch.getBoolean("mic_runtime_proven"))
        assertFalse(watch.getBoolean("mic_preserved"))
        assertTrue(watch.getJSONArray("mic_runtime_blockers").join("\n").contains("mic_silenced_by_system"))
        assertFalse(failures.contains("mic_governor_preserved"))
        assertTrue(failures.contains("mic_runtime_proven"))
        val scenarios = watch.getJSONArray("scenarios")
        for (index in 0 until scenarios.length()) {
            assertTrue(scenarios.getJSONObject(index).getBoolean("mic_always_on"))
        }
    }

    @Test
    fun agentBatterySimulationPassesWhenGovernorAndRuntimeMicAreBothProven() {
        val run = runBatterySimulationHelper(
            batterySimulationSummary(
                micHealthy = true,
                micContinuous = true,
                micSilencedRows = 0
            ),
            strict = true
        )

        assertEquals(run.output, 0, run.exitCode)
        val json = JSONObject(run.output)
        val watch = json.getJSONArray("watches").getJSONObject(0)
        assertEquals("pass", watch.getString("status"))
        assertTrue(watch.getBoolean("mic_governor_preserved"))
        assertTrue(watch.getBoolean("mic_runtime_proven"))
        assertTrue(watch.getBoolean("mic_preserved"))
        assertTrue(json.getJSONObject("validation").getBoolean("valid"))
    }

    @Test
    fun watch5VerifierFailsStrictRuntimeWhenCaptureProfileIsStale() {
        val run = runWatch5VerifierWithFakeAdbWithPackagedSamsungAar(
            """
            #!/usr/bin/env bash
            args="${'$'}*"
            if [[ "${'$'}args" == "devices" ]]; then
              printf 'List of devices attached\nwatch5\tdevice\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"get-state"* ]]; then echo device; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.manufacturer"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.brand"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.model"* ]]; then echo "Galaxy Watch5 Pro"; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.build.version.sdk"* ]]; then echo 35; exit 0; fi
            if [[ "${'$'}args" == *"pm list packages"* ]]; then
              printf 'package:ai.etti.clawhark\npackage:ai.etti.clawhark.face\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys wallpaper"* ]]; then
              printf 'mWallpaperComponent=ComponentInfo{ai.etti.clawhark.face/com.google.android.wearable.watchface.WatchFaceService}\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys package ai.etti.clawhark"* ]]; then
              printf 'Packages:\n  Package [ai.etti.clawhark] targetSdk=33\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"cmd package check-permission"* ]]; then echo granted; exit 0; fi
            if [[ "${'$'}args" == *"files/status/clawhark_status.json"* ]]; then
              cat <<'JSON'
            {"recorder_enabled":true,"recording":true,"audio_record_active":true,"mic_hardware_active":true,"mic_silenced_by_system":false,"watchface_package_installed":true,"watchface_version_aligned":true,"sample_rate_hz":16000,"audio_read_buffer_ms":2000,"chunk_duration_ms":300000,"aac_bit_rate_bps":32000,"recording_upload_interval_ms":300000,"passive_daily_metrics_enabled":false}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/health_latest.json"* ]]; then
              cat <<'JSON'
            {"watch_model":"Galaxy Watch5 Pro","heart_rate_presentation_visible_text":"HR 72","samsung_health_sensor_sdk_available":true,"app_target_sdk_int":33,"samsung_health_sensor_core_permissions":["android.permission.BODY_SENSORS"],"samsung_health_sensor_advanced_permissions":[],"samsung_health_sensor_missing_core_permissions":[],"samsung_health_sensor_missing_advanced_permissions":[],"samsung_heart_rate_ibi_supported":true,"samsung_heart_rate_tracker_started":false,"samsung_health_sensor_started_tracker_types":[],"samsung_health_sensor_tracker_start_errors":["continuous trackers disabled by 16h battery policy"],"samsung_health_platform_connected":true}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys audio"* ]]; then
              printf 'source client=MIC pack:ai.etti.clawhark\n  silenced:false\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"exec-out screencap -p"* ]]; then
              printf '\211PNG\r\n\032\n'
              exit 0
            fi
            echo "unexpected adb call: ${'$'}args" >&2
            exit 7
            """.trimIndent(),
            "--serial",
            "watch5",
            "--require-device"
        )

        assertEquals(run.output, 1, run.exitCode)
        assertTrue(
            run.output,
            run.output.contains("FAIL bridge status runtime capture profile mismatch audio_read_buffer_ms != 10000")
        )
        assertTrue(
            run.output,
            run.output.contains("FAIL bridge status runtime capture profile mismatch chunk_duration_ms != 1800000")
        )
        assertTrue(
            run.output,
            run.output.contains("FAIL bridge status runtime battery profile mismatch recording_upload_interval_ms != 1800000")
        )
        assertTrue(
            run.output,
            run.output.contains("FAIL bridge status runtime battery profile mismatch passive_daily_metrics_enabled != true")
        )
        assertTrue(
            run.output,
            run.output.contains("FAIL bridge status missing runtime battery profile field battery_profile_name")
        )
        assertTrue(
            run.output,
            run.output.contains("FAIL bridge status missing runtime battery profile field battery_target_runtime_ms")
        )
        assertTrue(
            run.output,
            run.output.contains("FAIL bridge status missing runtime battery profile field battery_target_max_drain_percent_per_hour")
        )
        assertTrue(
            run.output,
            run.output.contains("FAIL bridge status missing runtime battery profile field health_upload_interval_ms")
        )
        assertTrue(
            run.output,
            run.output.contains("FAIL bridge status missing runtime battery profile field mic_health_check_interval_ms")
        )
        assertTrue(
            run.output,
            run.output.contains("FAIL bridge status missing runtime battery profile field watchdog_healthy_restart_interval_ms")
        )
        assertTrue(
            run.output,
            run.output.contains("FAIL bridge status missing runtime battery profile field watchdog_immediate_restart_delay_ms")
        )
    }

    @Test
    fun watch5VerifierInstallPathInstallsGrantsSelectsFaceAndLaunchesRecorderSurface() {
        val run = runWatch5VerifierWithFakeAdbWithPackagedSamsungAar(
            """
            #!/usr/bin/env bash
            args="${'$'}*"
            if [[ "${'$'}args" == "devices" ]]; then
              printf 'List of devices attached\nwatch5\tdevice\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"get-state"* ]]; then
              echo device
              exit 0
            fi
            if [[ "${'$'}args" == *"getprop ro.product.manufacturer"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.brand"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.model"* ]]; then echo "Galaxy Watch5 Pro"; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.build.version.sdk"* ]]; then echo 35; exit 0; fi
            if [[ "${'$'}args" == *"install -r app/build/outputs/apk/debug/app-debug.apk"* ]]; then
              echo Success
              exit 0
            fi
            if [[ "${'$'}args" == *"install -r watchface/build/outputs/apk/debug/watchface-debug.apk"* ]]; then
              echo Success
              exit 0
            fi
            if [[ "${'$'}args" == *"shell pm grant ai.etti.clawhark"* ]]; then
              exit 0
            fi
            if [[ "${'$'}args" == *"am broadcast -a com.google.android.wearable.app.DEBUG_SURFACE"* ]]; then
              echo "Broadcast completed: result=0"
              exit 0
            fi
            if [[ "${'$'}args" == *"am start -n ai.etti.clawhark/.MainActivity"* ]]; then
              echo "Starting: Intent { cmp=ai.etti.clawhark/.MainActivity }"
              exit 0
            fi
            if [[ "${'$'}args" == *"pm list packages"* ]]; then
              printf 'package:ai.etti.clawhark\npackage:ai.etti.clawhark.face\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys wallpaper"* ]]; then
              printf 'mWallpaperComponent=ComponentInfo{ai.etti.clawhark.face/com.google.android.wearable.watchface.WatchFaceService}\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys package ai.etti.clawhark"* ]]; then
              printf 'Packages:\n  Package [ai.etti.clawhark] targetSdk=33\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"cmd package check-permission"* ]]; then
              echo granted
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/clawhark_status.json"* ]]; then
              cat <<'JSON'
            ${watch5BridgeStatusJson()}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/health_latest.json"* ]]; then
              cat <<'JSON'
            {"watch_model":"Galaxy Watch5 Pro","heart_rate_presentation_visible_text":"HR 72","samsung_health_sensor_sdk_available":true,"app_target_sdk_int":33,"samsung_health_sensor_core_permissions":["android.permission.BODY_SENSORS"],"samsung_health_sensor_advanced_permissions":[],"samsung_health_sensor_missing_core_permissions":[],"samsung_health_sensor_missing_advanced_permissions":[],"samsung_heart_rate_ibi_supported":true,"samsung_heart_rate_tracker_started":true,"samsung_health_sensor_started_tracker_types":["HEART_RATE_CONTINUOUS"],"samsung_health_sensor_tracker_start_errors":[],"samsung_health_platform_connected":true,${watch5HeartRateContinuousStreamJsonFields()}}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys audio"* ]]; then
              printf 'source client=MIC pack:ai.etti.clawhark\n  silenced:false\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"exec-out screencap -p"* ]]; then
              printf '\211PNG\r\n\032\n'
              exit 0
            fi
            echo "unexpected adb call: ${'$'}args" >&2
            exit 7
            """.trimIndent(),
            "--serial",
            "watch5",
            "--install"
        )

        assertEquals(run.output, 0, run.exitCode)
        assertTrue(run.output, run.output.contains("OK   app install succeeded"))
        assertTrue(run.output, run.output.contains("OK   watchface install succeeded"))
        assertTrue(run.output, run.output.contains("OK   requested runtime permission grants"))
        assertTrue(run.output, run.output.contains("OK   requested ClawHark WFF face selection"))
        assertTrue(run.output, run.output.contains("OK   launched MainActivity to start recorder"))
        assertTrue(run.output, run.output.contains("OK   bridge recording=true"))
        assertTrue(run.output, run.output.contains("OK   dumpsys audio exact ClawHark MIC source confirmed"))
        assertTrue(run.output, run.output.contains("summary: 0 failure(s)"))
    }

    @Test
    fun watch5VerifierInstallPathSkipsDownstreamActionsWhenAppInstallFails() {
        val run = runWatch5VerifierWithFakeAdbWithPackagedSamsungAar(
            """
            #!/usr/bin/env bash
            args="${'$'}*"
            if [[ "${'$'}args" == "devices" ]]; then
              printf 'List of devices attached\nwatch5\tdevice\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"get-state"* ]]; then
              echo device
              exit 0
            fi
            if [[ "${'$'}args" == *"getprop ro.product.manufacturer"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.brand"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.model"* ]]; then echo "Galaxy Watch5 Pro"; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.build.version.sdk"* ]]; then echo 35; exit 0; fi
            if [[ "${'$'}args" == *"install -r app/build/outputs/apk/debug/app-debug.apk"* ]]; then
              echo "Failure [INSTALL_FAILED_TEST]"
              exit 1
            fi
            if [[ "${'$'}args" == *"install -r watchface/build/outputs/apk/debug/watchface-debug.apk"* ]]; then
              echo "post app install side effect should not run" >&2
              exit 7
            fi
            if [[ "${'$'}args" == *"shell pm grant ai.etti.clawhark"* ]]; then
              echo "post app install side effect should not run" >&2
              exit 7
            fi
            if [[ "${'$'}args" == *"am broadcast -a com.google.android.wearable.app.DEBUG_SURFACE"* ]]; then
              echo "post app install side effect should not run" >&2
              exit 7
            fi
            if [[ "${'$'}args" == *"am start -n ai.etti.clawhark/.MainActivity"* ]]; then
              echo "post app install side effect should not run" >&2
              exit 7
            fi
            if [[ "${'$'}args" == *"pm list packages"* ]]; then
              printf 'package:ai.etti.clawhark\npackage:ai.etti.clawhark.face\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys wallpaper"* ]]; then
              printf 'mWallpaperComponent=ComponentInfo{ai.etti.clawhark.face/com.google.android.wearable.watchface.WatchFaceService}\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys package ai.etti.clawhark"* ]]; then
              printf 'Packages:\n  Package [ai.etti.clawhark] targetSdk=33\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"cmd package check-permission"* ]]; then
              echo granted
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/clawhark_status.json"* ]]; then
              cat <<'JSON'
            ${watch5BridgeStatusJson()}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/health_latest.json"* ]]; then
              cat <<'JSON'
            {"watch_model":"Galaxy Watch5 Pro","heart_rate_presentation_visible_text":"HR 72","samsung_health_sensor_sdk_available":true,"app_target_sdk_int":33,"samsung_health_sensor_core_permissions":["android.permission.BODY_SENSORS"],"samsung_health_sensor_advanced_permissions":[],"samsung_health_sensor_missing_core_permissions":[],"samsung_health_sensor_missing_advanced_permissions":[],"samsung_heart_rate_ibi_supported":true,"samsung_heart_rate_tracker_started":false,"samsung_health_sensor_started_tracker_types":[],"samsung_health_sensor_tracker_start_errors":["continuous trackers disabled by 16h battery policy"],"samsung_health_platform_connected":true}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys audio"* ]]; then
              printf 'source client=MIC pack:ai.etti.clawhark\n  silenced:false\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"exec-out screencap -p"* ]]; then
              printf '\211PNG\r\n\032\n'
              exit 0
            fi
            echo "unexpected adb call: ${'$'}args" >&2
            exit 7
            """.trimIndent(),
            "--serial",
            "watch5",
            "--install"
        )

        assertEquals(run.output, 1, run.exitCode)
        assertTrue(run.output, run.output.contains("FAIL app install failed"))
        assertTrue(run.output, run.output.contains("FAIL watchface install skipped because app install failed"))
        assertTrue(run.output, run.output.contains("FAIL post-install actions skipped because APK install stage failed"))
        assertFalse(run.output, run.output.contains("post app install side effect should not run"))
        assertFalse(run.output, run.output.contains("OK   watchface install succeeded"))
        assertFalse(run.output, run.output.contains("OK   requested runtime permission grants"))
        assertFalse(run.output, run.output.contains("OK   requested ClawHark WFF face selection"))
        assertFalse(run.output, run.output.contains("OK   launched MainActivity to start recorder"))
        assertTrue(run.output, run.output.contains("summary: 3 failure(s)"))
    }

    @Test
    fun watch5VerifierInstallPathSkipsPostInstallActionsWhenWatchfaceInstallFails() {
        val run = runWatch5VerifierWithFakeAdbWithPackagedSamsungAar(
            """
            #!/usr/bin/env bash
            args="${'$'}*"
            if [[ "${'$'}args" == "devices" ]]; then
              printf 'List of devices attached\nwatch5\tdevice\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"get-state"* ]]; then
              echo device
              exit 0
            fi
            if [[ "${'$'}args" == *"getprop ro.product.manufacturer"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.brand"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.model"* ]]; then echo "Galaxy Watch5 Pro"; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.build.version.sdk"* ]]; then echo 35; exit 0; fi
            if [[ "${'$'}args" == *"install -r app/build/outputs/apk/debug/app-debug.apk"* ]]; then
              echo Success
              exit 0
            fi
            if [[ "${'$'}args" == *"install -r watchface/build/outputs/apk/debug/watchface-debug.apk"* ]]; then
              echo "Failure [INSTALL_FAILED_TEST]"
              exit 1
            fi
            if [[ "${'$'}args" == *"shell pm grant ai.etti.clawhark"* ]]; then
              echo "post watchface install side effect should not run" >&2
              exit 7
            fi
            if [[ "${'$'}args" == *"am broadcast -a com.google.android.wearable.app.DEBUG_SURFACE"* ]]; then
              echo "post watchface install side effect should not run" >&2
              exit 7
            fi
            if [[ "${'$'}args" == *"am start -n ai.etti.clawhark/.MainActivity"* ]]; then
              echo "post watchface install side effect should not run" >&2
              exit 7
            fi
            if [[ "${'$'}args" == *"pm list packages"* ]]; then
              printf 'package:ai.etti.clawhark\npackage:ai.etti.clawhark.face\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys wallpaper"* ]]; then
              printf 'mWallpaperComponent=ComponentInfo{ai.etti.clawhark.face/com.google.android.wearable.watchface.WatchFaceService}\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys package ai.etti.clawhark"* ]]; then
              printf 'Packages:\n  Package [ai.etti.clawhark] targetSdk=33\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"cmd package check-permission"* ]]; then
              echo granted
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/clawhark_status.json"* ]]; then
              cat <<'JSON'
            ${watch5BridgeStatusJson()}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/health_latest.json"* ]]; then
              cat <<'JSON'
            {"watch_model":"Galaxy Watch5 Pro","heart_rate_presentation_visible_text":"HR 72","samsung_health_sensor_sdk_available":true,"app_target_sdk_int":33,"samsung_health_sensor_core_permissions":["android.permission.BODY_SENSORS"],"samsung_health_sensor_advanced_permissions":[],"samsung_health_sensor_missing_core_permissions":[],"samsung_health_sensor_missing_advanced_permissions":[],"samsung_heart_rate_ibi_supported":true,"samsung_heart_rate_tracker_started":false,"samsung_health_sensor_started_tracker_types":[],"samsung_health_sensor_tracker_start_errors":["continuous trackers disabled by 16h battery policy"],"samsung_health_platform_connected":true}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys audio"* ]]; then
              printf 'source client=MIC pack:ai.etti.clawhark\n  silenced:false\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"exec-out screencap -p"* ]]; then
              printf '\211PNG\r\n\032\n'
              exit 0
            fi
            echo "unexpected adb call: ${'$'}args" >&2
            exit 7
            """.trimIndent(),
            "--serial",
            "watch5",
            "--install"
        )

        assertEquals(run.output, 1, run.exitCode)
        assertTrue(run.output, run.output.contains("OK   app install succeeded"))
        assertTrue(run.output, run.output.contains("FAIL watchface install failed"))
        assertTrue(run.output, run.output.contains("FAIL post-install actions skipped because APK install stage failed"))
        assertFalse(run.output, run.output.contains("post watchface install side effect should not run"))
        assertFalse(run.output, run.output.contains("OK   watchface install succeeded"))
        assertFalse(run.output, run.output.contains("OK   requested runtime permission grants"))
        assertFalse(run.output, run.output.contains("OK   requested ClawHark WFF face selection"))
        assertFalse(run.output, run.output.contains("OK   launched MainActivity to start recorder"))
        assertTrue(run.output, run.output.contains("summary: 2 failure(s)"))
    }

    @Test
    fun watch5VerifierInstallPathSkipsInstallWhenStrictPreflightAlreadyFailed() {
        val run = runWatch5VerifierWithFakeAdb(
            """
            #!/usr/bin/env bash
            args="${'$'}*"
            if [[ "${'$'}args" == "devices" ]]; then
              printf 'List of devices attached\nwatch5\tdevice\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"get-state"* ]]; then
              echo device
              exit 0
            fi
            if [[ "${'$'}args" == *"getprop ro.product.manufacturer"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.brand"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.model"* ]]; then echo "Galaxy Watch5 Pro"; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.build.version.sdk"* ]]; then echo 35; exit 0; fi
            if [[ "${'$'}args" == *"install -r"* || "${'$'}args" == *"shell pm grant ai.etti.clawhark"* ]]; then
              echo "install side effect should not run" >&2
              exit 7
            fi
            if [[ "${'$'}args" == *"am broadcast -a com.google.android.wearable.app.DEBUG_SURFACE"* ]]; then
              echo "install side effect should not run" >&2
              exit 7
            fi
            if [[ "${'$'}args" == *"am start -n ai.etti.clawhark/.MainActivity"* ]]; then
              echo "install side effect should not run" >&2
              exit 7
            fi
            if [[ "${'$'}args" == *"pm list packages"* ]]; then
              printf 'package:ai.etti.clawhark\npackage:ai.etti.clawhark.face\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys wallpaper"* ]]; then
              printf 'mWallpaperComponent=ComponentInfo{ai.etti.clawhark.face/com.google.android.wearable.watchface.WatchFaceService}\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys package ai.etti.clawhark"* ]]; then
              printf 'Packages:\n  Package [ai.etti.clawhark] targetSdk=33\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"cmd package check-permission"* ]]; then
              echo granted
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/clawhark_status.json"* ]]; then
              cat <<'JSON'
            ${watch5BridgeStatusJson()}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/health_latest.json"* ]]; then
              cat <<'JSON'
            {"watch_model":"Galaxy Watch5 Pro","heart_rate_presentation_visible_text":"HR 72","samsung_health_sensor_sdk_available":true,"app_target_sdk_int":33,"samsung_health_sensor_core_permissions":["android.permission.BODY_SENSORS"],"samsung_health_sensor_advanced_permissions":[],"samsung_health_sensor_missing_core_permissions":[],"samsung_health_sensor_missing_advanced_permissions":[],"samsung_heart_rate_ibi_supported":true,"samsung_heart_rate_tracker_started":false,"samsung_health_sensor_started_tracker_types":[],"samsung_health_sensor_tracker_start_errors":["continuous trackers disabled by 16h battery policy"],"samsung_health_platform_connected":true}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys audio"* ]]; then
              printf 'source client=MIC pack:ai.etti.clawhark\n  silenced:false\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"exec-out screencap -p"* ]]; then
              printf '\211PNG\r\n\032\n'
              exit 0
            fi
            echo "unexpected adb call: ${'$'}args" >&2
            exit 7
            """.trimIndent(),
            "--serial",
            "watch5",
            "--install"
        )

        assertEquals(run.output, 1, run.exitCode)
        assertTrue(run.output, run.output.contains("FAIL app/libs/samsung-health-sensor-api.aar missing"))
        assertTrue(run.output, run.output.contains("FAIL install skipped because pre-install verification has 1 failure(s)"))
        assertFalse(run.output, run.output.contains("install side effect should not run"))
        assertFalse(run.output, run.output.contains("OK   app install succeeded"))
        assertFalse(run.output, run.output.contains("OK   watchface install succeeded"))
        assertFalse(run.output, run.output.contains("OK   requested runtime permission grants"))
        assertFalse(run.output, run.output.contains("OK   requested ClawHark WFF face selection"))
        assertFalse(run.output, run.output.contains("OK   launched MainActivity to start recorder"))
        assertTrue(run.output, run.output.contains("summary: 2 failure(s)"))
    }

    @Test
    fun watch5VerifierInstallPathRejectsPortableMissingSamsungAarMode() {
        val run = runWatch5VerifierWithFakeAdb(
            """
            #!/usr/bin/env bash
            args="${'$'}*"
            if [[ "${'$'}args" == "devices" ]]; then
              printf 'List of devices attached\nwatch5\tdevice\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"get-state"* ]]; then
              echo device
              exit 0
            fi
            if [[ "${'$'}args" == *"getprop ro.product.manufacturer"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.brand"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.model"* ]]; then echo "Galaxy Watch5 Pro"; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.build.version.sdk"* ]]; then echo 35; exit 0; fi
            if [[ "${'$'}args" == *"install -r"* || "${'$'}args" == *"shell pm grant ai.etti.clawhark"* ]]; then
              echo "install side effect should not run" >&2
              exit 7
            fi
            if [[ "${'$'}args" == *"am broadcast -a com.google.android.wearable.app.DEBUG_SURFACE"* ]]; then
              echo "install side effect should not run" >&2
              exit 7
            fi
            if [[ "${'$'}args" == *"am start -n ai.etti.clawhark/.MainActivity"* ]]; then
              echo "install side effect should not run" >&2
              exit 7
            fi
            if [[ "${'$'}args" == *"pm list packages"* ]]; then
              printf 'package:ai.etti.clawhark\npackage:ai.etti.clawhark.face\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys wallpaper"* ]]; then
              printf 'mWallpaperComponent=ComponentInfo{ai.etti.clawhark.face/com.google.android.wearable.watchface.WatchFaceService}\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys package ai.etti.clawhark"* ]]; then
              printf 'Packages:\n  Package [ai.etti.clawhark] targetSdk=33\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"cmd package check-permission"* ]]; then
              echo granted
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/clawhark_status.json"* ]]; then
              cat <<'JSON'
            ${watch5BridgeStatusJson()}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/health_latest.json"* ]]; then
              cat <<'JSON'
            {"watch_model":"Galaxy Watch5 Pro","heart_rate_presentation_visible_text":"HR 72","samsung_health_sensor_sdk_available":true,"app_target_sdk_int":33,"samsung_health_sensor_core_permissions":["android.permission.BODY_SENSORS"],"samsung_health_sensor_advanced_permissions":[],"samsung_health_sensor_missing_core_permissions":[],"samsung_health_sensor_missing_advanced_permissions":[],"samsung_heart_rate_ibi_supported":true,"samsung_heart_rate_tracker_started":false,"samsung_health_sensor_started_tracker_types":[],"samsung_health_sensor_tracker_start_errors":["continuous trackers disabled by 16h battery policy"],"samsung_health_platform_connected":true}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys audio"* ]]; then
              printf 'source client=MIC pack:ai.etti.clawhark\n  silenced:false\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"exec-out screencap -p"* ]]; then
              printf '\211PNG\r\n\032\n'
              exit 0
            fi
            echo "unexpected adb call: ${'$'}args" >&2
            exit 7
            """.trimIndent(),
            "--serial",
            "watch5",
            "--allow-missing-samsung-aar",
            "--install"
        )

        assertEquals(run.output, 1, run.exitCode)
        assertTrue(
            run.output,
            run.output.contains(
                "FAIL --install requires a packaged Samsung Health Sensor SDK AAR; " +
                    "remove --allow-missing-samsung-aar for final Watch5 Pro deploy"
            )
        )
        assertTrue(run.output, run.output.contains("WARN app/libs/samsung-health-sensor-api.aar missing"))
        assertTrue(run.output, run.output.contains("FAIL install skipped because pre-install verification has 1 failure(s)"))
        assertFalse(run.output, run.output.contains("install side effect should not run"))
        assertFalse(run.output, run.output.contains("OK   app install succeeded"))
        assertFalse(run.output, run.output.contains("OK   watchface install succeeded"))
        assertFalse(run.output, run.output.contains("OK   requested runtime permission grants"))
        assertFalse(run.output, run.output.contains("OK   requested ClawHark WFF face selection"))
        assertFalse(run.output, run.output.contains("OK   launched MainActivity to start recorder"))
        assertTrue(run.output, run.output.contains("summary: 2 failure(s)"))
    }

    @Test
    fun watch5VerifierInstallPathSkipsInstallWhenLegacyPackageIsAlreadyPresent() {
        val run = runWatch5VerifierWithFakeAdbWithPackagedSamsungAar(
            """
            #!/usr/bin/env bash
            args="${'$'}*"
            if [[ "${'$'}args" == "devices" ]]; then
              printf 'List of devices attached\nwatch5\tdevice\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"get-state"* ]]; then
              echo device
              exit 0
            fi
            if [[ "${'$'}args" == *"getprop ro.product.manufacturer"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.brand"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.model"* ]]; then echo "Galaxy Watch5 Pro"; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.build.version.sdk"* ]]; then echo 35; exit 0; fi
            if [[ "${'$'}args" == *"install -r"* || "${'$'}args" == *"shell pm grant ai.etti.clawhark"* ]]; then
              echo "install side effect should not run" >&2
              exit 7
            fi
            if [[ "${'$'}args" == *"am broadcast -a com.google.android.wearable.app.DEBUG_SURFACE"* ]]; then
              echo "install side effect should not run" >&2
              exit 7
            fi
            if [[ "${'$'}args" == *"am start -n ai.etti.clawhark/.MainActivity"* ]]; then
              echo "install side effect should not run" >&2
              exit 7
            fi
            if [[ "${'$'}args" == *"pm list packages"* ]]; then
              printf 'package:ai.etti.clawhark\npackage:ai.etti.clawhark.face\npackage:com.example.legacyrecorder\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys wallpaper"* ]]; then
              printf 'mWallpaperComponent=ComponentInfo{ai.etti.clawhark.face/com.google.android.wearable.watchface.WatchFaceService}\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys package ai.etti.clawhark"* ]]; then
              printf 'Packages:\n  Package [ai.etti.clawhark] targetSdk=33\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"cmd package check-permission"* ]]; then
              echo granted
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/clawhark_status.json"* ]]; then
              cat <<'JSON'
            ${watch5BridgeStatusJson()}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/health_latest.json"* ]]; then
              cat <<'JSON'
            {"watch_model":"Galaxy Watch5 Pro","heart_rate_presentation_visible_text":"HR 72","samsung_health_sensor_sdk_available":true,"app_target_sdk_int":33,"samsung_health_sensor_core_permissions":["android.permission.BODY_SENSORS"],"samsung_health_sensor_advanced_permissions":[],"samsung_health_sensor_missing_core_permissions":[],"samsung_health_sensor_missing_advanced_permissions":[],"samsung_heart_rate_ibi_supported":true,"samsung_heart_rate_tracker_started":false,"samsung_health_sensor_started_tracker_types":[],"samsung_health_sensor_tracker_start_errors":["continuous trackers disabled by 16h battery policy"],"samsung_health_platform_connected":true}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys audio"* ]]; then
              printf 'source client=MIC pack:ai.etti.clawhark\n  silenced:false\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"exec-out screencap -p"* ]]; then
              printf '\211PNG\r\n\032\n'
              exit 0
            fi
            echo "unexpected adb call: ${'$'}args" >&2
            exit 7
            """.trimIndent(),
            "--serial",
            "watch5",
            "--install"
        )

        assertEquals(run.output, 1, run.exitCode)
        assertTrue(
            run.output,
            run.output.contains(
                "FAIL stale com.example.legacyrecorder package installed before deploy; " +
                    "back up and uninstall it before final Watch5 Pro install"
            )
        )
        assertTrue(run.output, run.output.contains("FAIL install skipped because pre-install verification has 1 failure(s)"))
        assertTrue(run.output, run.output.contains("FAIL stale com.example.legacyrecorder package still installed"))
        assertFalse(run.output, run.output.contains("install side effect should not run"))
        assertFalse(run.output, run.output.contains("OK   app install succeeded"))
        assertFalse(run.output, run.output.contains("OK   watchface install succeeded"))
        assertFalse(run.output, run.output.contains("OK   requested runtime permission grants"))
        assertFalse(run.output, run.output.contains("OK   requested ClawHark WFF face selection"))
        assertFalse(run.output, run.output.contains("OK   launched MainActivity to start recorder"))
        assertTrue(run.output, run.output.contains("summary: 3 failure(s)"))
    }

    @Test
    fun watch5VerifierInstallPathSkipsInstallWhenConnectedDeviceIsNotSamsungWatch() {
        val run = runWatch5VerifierWithFakeAdbWithPackagedSamsungAar(
            """
            #!/usr/bin/env bash
            args="${'$'}*"
            if [[ "${'$'}args" == "devices" ]]; then
              printf 'List of devices attached\npixel-watch\tdevice\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"get-state"* ]]; then
              echo device
              exit 0
            fi
            if [[ "${'$'}args" == *"getprop ro.product.manufacturer"* ]]; then echo Google; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.brand"* ]]; then echo google; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.model"* ]]; then echo "Pixel Watch 3"; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.build.version.sdk"* ]]; then echo 35; exit 0; fi
            if [[ "${'$'}args" == *"install -r"* || "${'$'}args" == *"shell pm grant ai.etti.clawhark"* ]]; then
              echo "install side effect should not run" >&2
              exit 7
            fi
            if [[ "${'$'}args" == *"am broadcast -a com.google.android.wearable.app.DEBUG_SURFACE"* ]]; then
              echo "install side effect should not run" >&2
              exit 7
            fi
            if [[ "${'$'}args" == *"am start -n ai.etti.clawhark/.MainActivity"* ]]; then
              echo "install side effect should not run" >&2
              exit 7
            fi
            if [[ "${'$'}args" == *"pm list packages"* ]]; then
              printf 'package:ai.etti.clawhark\npackage:ai.etti.clawhark.face\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys wallpaper"* ]]; then
              printf 'mWallpaperComponent=ComponentInfo{ai.etti.clawhark.face/com.google.android.wearable.watchface.WatchFaceService}\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys package ai.etti.clawhark"* ]]; then
              printf 'Packages:\n  Package [ai.etti.clawhark] targetSdk=33\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"cmd package check-permission"* ]]; then
              echo granted
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/clawhark_status.json"* ]]; then
              cat <<'JSON'
            ${watch5BridgeStatusJson()}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/health_latest.json"* ]]; then
              cat <<'JSON'
            {"watch_model":"Pixel Watch 3","heart_rate_presentation_visible_text":"HR 72","samsung_health_sensor_sdk_available":false,"app_target_sdk_int":33,"samsung_health_sensor_core_permissions":[],"samsung_health_sensor_advanced_permissions":[],"samsung_health_sensor_missing_core_permissions":[],"samsung_health_sensor_missing_advanced_permissions":[],"samsung_heart_rate_ibi_supported":false,"samsung_heart_rate_tracker_started":false,"samsung_health_sensor_started_tracker_types":[],"samsung_health_sensor_tracker_start_errors":[],"samsung_health_platform_connected":false}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys audio"* ]]; then
              printf 'source client=MIC pack:ai.etti.clawhark\n  silenced:false\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"exec-out screencap -p"* ]]; then
              printf '\211PNG\r\n\032\n'
              exit 0
            fi
            echo "unexpected adb call: ${'$'}args" >&2
            exit 7
            """.trimIndent(),
            "--serial",
            "pixel-watch",
            "--install"
        )

        assertEquals(run.output, 1, run.exitCode)
        assertTrue(
            run.output,
            run.output.contains(
                "FAIL connected device is not a Samsung watch for final Watch5 Pro install: " +
                    "Google google Pixel Watch 3 (SDK 35)"
            )
        )
        assertTrue(run.output, run.output.contains("FAIL install skipped because pre-install verification has 1 failure(s)"))
        assertFalse(run.output, run.output.contains("install side effect should not run"))
        assertFalse(run.output, run.output.contains("OK   app install succeeded"))
        assertFalse(run.output, run.output.contains("OK   watchface install succeeded"))
        assertFalse(run.output, run.output.contains("OK   requested runtime permission grants"))
        assertFalse(run.output, run.output.contains("OK   requested ClawHark WFF face selection"))
        assertFalse(run.output, run.output.contains("OK   launched MainActivity to start recorder"))
        assertTrue(run.output, run.output.contains("summary: 2 failure(s)"))
    }

    @Test
    fun watch5VerifierFailsStrictDeviceWhenSelectedWatchfaceIsNotClawHark() {
        val run = runWatch5VerifierWithFakeAdb(
            """
            #!/usr/bin/env bash
            args="${'$'}*"
            if [[ "${'$'}args" == "devices" ]]; then
              printf 'List of devices attached\nwatch5\tdevice\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"get-state"* ]]; then
              echo device
              exit 0
            fi
            if [[ "${'$'}args" == *"getprop ro.product.manufacturer"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.brand"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.model"* ]]; then echo "Galaxy Watch5 Pro"; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.build.version.sdk"* ]]; then echo 35; exit 0; fi
            if [[ "${'$'}args" == *"pm list packages"* ]]; then
              printf 'package:ai.etti.clawhark\npackage:ai.etti.clawhark.face\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys wallpaper"* ]]; then
              printf 'mWallpaperComponent=ComponentInfo{com.example.other.face/com.example.OtherFaceService}\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys package ai.etti.clawhark"* ]]; then
              printf 'Packages:\n  Package [ai.etti.clawhark] targetSdk=33\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"cmd package check-permission"* ]]; then
              echo granted
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/clawhark_status.json"* ]]; then
              cat <<'JSON'
            ${watch5BridgeStatusJson()}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/health_latest.json"* ]]; then
              cat <<'JSON'
            {"watch_model":"Galaxy Watch5 Pro","heart_rate_presentation_visible_text":"HR 72","samsung_health_sensor_sdk_available":true,"app_target_sdk_int":33,"samsung_health_sensor_core_permissions":["android.permission.BODY_SENSORS"],"samsung_health_sensor_advanced_permissions":[],"samsung_health_sensor_missing_core_permissions":[],"samsung_health_sensor_missing_advanced_permissions":[],"samsung_heart_rate_ibi_supported":true,"samsung_heart_rate_tracker_started":false,"samsung_health_sensor_started_tracker_types":[],"samsung_health_sensor_tracker_start_errors":["continuous trackers disabled by 16h battery policy"],"samsung_health_platform_connected":true}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys audio"* ]]; then
              printf 'source client=MIC pack:ai.etti.clawhark\n  silenced:false\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"exec-out screencap -p"* ]]; then
              printf '\211PNG\r\n\032\n'
              exit 0
            fi
            echo "unexpected adb call: ${'$'}args" >&2
            exit 7
            """.trimIndent(),
            "--serial",
            "watch5",
            "--require-device",
            "--allow-missing-samsung-aar"
        )

        assertEquals(run.output, 1, run.exitCode)
        assertTrue(run.output, run.output.contains("FAIL selected watch face is not ai.etti.clawhark.face"))
        assertTrue(run.output, run.output.contains("summary: 1 failure(s)"))
    }

    @Test
    fun watch5VerifierDoesNotTreatWatchfacePackageAsMainAppInstall() {
        val run = runWatch5VerifierWithFakeAdb(
            """
            #!/usr/bin/env bash
            args="${'$'}*"
            if [[ "${'$'}args" == "devices" ]]; then
              printf 'List of devices attached\nwatch-online\tdevice\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"get-state"* ]]; then
              echo device
              exit 0
            fi
            if [[ "${'$'}args" == *"getprop ro.product.manufacturer"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.brand"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.model"* ]]; then echo "Galaxy Watch5 Pro"; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.build.version.sdk"* ]]; then echo 35; exit 0; fi
            if [[ "${'$'}args" == *"pm list packages"* ]]; then
              printf 'package:ai.etti.clawhark.face\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys package ai.etti.clawhark"* ]]; then
              echo "dumpsys package should not run when main app is absent" >&2
              exit 7
            fi
            if [[ "${'$'}args" == *"files/status/clawhark_status.json"* ]]; then
              cat <<'JSON'
            ${watch5BridgeStatusJson()}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/health_latest.json"* ]]; then
              cat <<'JSON'
            {"watch_model":"Galaxy Watch5 Pro","heart_rate_presentation_visible_text":"HR 72","samsung_health_sensor_sdk_available":true,"samsung_health_sensor_started_tracker_types":[],"samsung_health_sensor_tracker_start_errors":[],"samsung_health_platform_connected":true}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys audio"* ]]; then
              printf 'source client=MIC pack:ai.etti.clawhark\n  silenced:false\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"exec-out screencap -p"* ]]; then
              printf 'PNG'
              exit 0
            fi
            echo "unexpected adb call: ${'$'}args" >&2
            exit 7
            """.trimIndent(),
            "--serial",
            "watch-online",
            "--allow-missing-samsung-aar"
        )

        assertEquals(run.output, 1, run.exitCode)
        assertTrue(run.output, run.output.contains("FAIL ai.etti.clawhark not installed"))
        assertTrue(run.output, run.output.contains("OK   ai.etti.clawhark.face installed"))
        assertFalse(run.output, run.output.contains("OK   ai.etti.clawhark installed"))
        assertFalse(run.output, run.output.contains("dumpsys package should not run"))
        assertTrue(run.output.contains("summary: 1 failure(s)"))
    }

    @Test
    fun watch5VerifierDoesNotTreatWatchfaceAudioClientAsRecorderMicSession() {
        val run = runWatch5VerifierWithFakeAdb(
            """
            #!/usr/bin/env bash
            args="${'$'}*"
            if [[ "${'$'}args" == "devices" ]]; then
              printf 'List of devices attached\nwatch-online\tdevice\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"get-state"* ]]; then
              echo device
              exit 0
            fi
            if [[ "${'$'}args" == *"getprop ro.product.manufacturer"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.brand"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.model"* ]]; then echo "Galaxy Watch5 Pro"; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.build.version.sdk"* ]]; then echo 35; exit 0; fi
            if [[ "${'$'}args" == *"pm list packages"* ]]; then
              printf 'package:ai.etti.clawhark\npackage:ai.etti.clawhark.face\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys package ai.etti.clawhark"* ]]; then
              printf 'Packages:\n  Package [ai.etti.clawhark] targetSdk=33\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"cmd package check-permission"* ]]; then
              echo granted
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/clawhark_status.json"* ]]; then
              cat <<'JSON'
            ${watch5BridgeStatusJson()}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/health_latest.json"* ]]; then
              cat <<'JSON'
            {"watch_model":"Galaxy Watch5 Pro","heart_rate_presentation_visible_text":"HR 72","samsung_health_sensor_sdk_available":true,"app_target_sdk_int":33,"samsung_health_sensor_core_permissions":["android.permission.BODY_SENSORS"],"samsung_health_sensor_advanced_permissions":[],"samsung_health_sensor_missing_core_permissions":[],"samsung_health_sensor_missing_advanced_permissions":[],"samsung_heart_rate_ibi_supported":false,"samsung_health_sensor_started_tracker_types":[],"samsung_health_sensor_tracker_start_errors":[],"samsung_health_platform_connected":true}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys audio"* ]]; then
              printf 'source client=MIC pack:ai.etti.clawhark.face\n  silenced:false\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"exec-out screencap -p"* ]]; then
              printf 'PNG'
              exit 0
            fi
            echo "unexpected adb call: ${'$'}args" >&2
            exit 7
            """.trimIndent(),
            "--serial",
            "watch-online",
            "--allow-missing-samsung-aar"
        )

        assertEquals(run.output, 1, run.exitCode)
        assertTrue(run.output, run.output.contains("FAIL dumpsys audio does not show exact ClawHark MIC client"))
        assertFalse(run.output, run.output.contains("OK   dumpsys audio contains exact ClawHark recording client"))
        assertFalse(run.output, run.output.contains("OK   ClawHark MIC session unsilenced"))
        assertTrue(run.output.contains("summary: 1 failure(s)"))
    }

    @Test
    fun watch5VerifierDoesNotTreatNotGrantedRuntimePermissionAsGranted() {
        val run = runWatch5VerifierWithFakeAdb(
            """
            #!/usr/bin/env bash
            args="${'$'}*"
            if [[ "${'$'}args" == "devices" ]]; then
              printf 'List of devices attached\nwatch-online\tdevice\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"get-state"* ]]; then
              echo device
              exit 0
            fi
            if [[ "${'$'}args" == *"getprop ro.product.manufacturer"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.brand"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.model"* ]]; then echo "Galaxy Watch5 Pro"; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.build.version.sdk"* ]]; then echo 35; exit 0; fi
            if [[ "${'$'}args" == *"pm list packages"* ]]; then
              printf 'package:ai.etti.clawhark\npackage:ai.etti.clawhark.face\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys package ai.etti.clawhark"* ]]; then
              printf 'Packages:\n  Package [ai.etti.clawhark] targetSdk=33\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"cmd package check-permission android.permission.RECORD_AUDIO ai.etti.clawhark"* ]]; then
              echo 'not granted'
              exit 0
            fi
            if [[ "${'$'}args" == *"cmd package check-permission"* ]]; then
              echo granted
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/clawhark_status.json"* ]]; then
              cat <<'JSON'
            {"recorder_enabled":true,"recording":true,"audio_record_active":true,"mic_hardware_active":true,"mic_silenced_by_system":false,"watchface_package_installed":true,"watchface_version_aligned":true}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/health_latest.json"* ]]; then
              cat <<'JSON'
            {"watch_model":"Galaxy Watch5 Pro","heart_rate_presentation_visible_text":"HR 72","samsung_health_sensor_sdk_available":true,"app_target_sdk_int":33,"samsung_health_sensor_core_permissions":["android.permission.BODY_SENSORS"],"samsung_health_sensor_advanced_permissions":[],"samsung_health_sensor_missing_core_permissions":[],"samsung_health_sensor_missing_advanced_permissions":[],"samsung_heart_rate_ibi_supported":false,"samsung_health_sensor_started_tracker_types":[],"samsung_health_sensor_tracker_start_errors":[],"samsung_health_platform_connected":true}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys audio"* ]]; then
              printf 'source client=MIC pack:ai.etti.clawhark\n  silenced:false\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"exec-out screencap -p"* ]]; then
              printf 'PNG'
              exit 0
            fi
            echo "unexpected adb call: ${'$'}args" >&2
            exit 7
            """.trimIndent(),
            "--serial",
            "watch-online",
            "--allow-missing-samsung-aar"
        )

        assertEquals(run.output, 1, run.exitCode)
        assertTrue(run.output, run.output.contains("FAIL RECORD_AUDIO not granted"))
        assertFalse(run.output, run.output.contains("OK   RECORD_AUDIO granted"))
        assertTrue(run.output.contains("summary: 1 failure(s)"))
    }

    @Test
    fun watch5VerifierFallsBackToDumpsysPackagePermissionsWhenCheckPermissionIsUnavailable() {
        val run = runWatch5VerifierWithFakeAdb(
            """
            #!/usr/bin/env bash
            args="${'$'}*"
            if [[ "${'$'}args" == "devices" ]]; then
              printf 'List of devices attached\nwatch-online\tdevice\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"get-state"* ]]; then
              echo device
              exit 0
            fi
            if [[ "${'$'}args" == *"getprop ro.product.manufacturer"* ]]; then echo Google; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.brand"* ]]; then echo google; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.model"* ]]; then echo "Pixel Watch 3"; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.build.version.sdk"* ]]; then echo 36; exit 0; fi
            if [[ "${'$'}args" == *"pm list packages"* ]]; then
              printf 'package:ai.etti.clawhark\npackage:ai.etti.clawhark.face\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys package ai.etti.clawhark"* ]]; then
              cat <<'DUMP'
            Packages:
              Package [ai.etti.clawhark] targetSdk=33
              runtime permissions:
                android.permission.POST_NOTIFICATIONS: granted=true
                android.permission.BODY_SENSORS: granted=true
                android.permission.BODY_SENSORS_BACKGROUND: granted=true
                android.permission.ACTIVITY_RECOGNITION: granted=true
                android.permission.RECORD_AUDIO: granted=true
            DUMP
              exit 0
            fi
            if [[ "${'$'}args" == *"cmd package check-permission"* ]]; then
              echo 'Unknown command: check-permission'
              exit 255
            fi
            if [[ "${'$'}args" == *"files/status/clawhark_status.json"* ]]; then
              cat <<'JSON'
            {"recorder_enabled":true,"recording":true,"audio_record_active":true,"mic_hardware_active":true,"mic_silenced_by_system":false,"watchface_package_installed":true,"watchface_version_aligned":true}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/health_latest.json"* ]]; then
              cat <<'JSON'
            {"watch_model":"Pixel Watch 3","heart_rate_presentation_visible_text":"HR 72"}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys audio"* ]]; then
              printf 'source client=MIC pack:ai.etti.clawhark\n  silenced:false\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"exec-out screencap -p"* ]]; then
              printf 'PNG'
              exit 0
            fi
            echo "unexpected adb call: ${'$'}args" >&2
            exit 7
            """.trimIndent(),
            "--serial",
            "watch-online",
            "--allow-missing-samsung-aar"
        )

        assertEquals(run.output, 0, run.exitCode)
        assertTrue(run.output, run.output.contains("OK   RECORD_AUDIO granted"))
        assertTrue(run.output, run.output.contains("OK   BODY_SENSORS granted"))
        assertTrue(run.output, run.output.contains("OK   ClawHark MIC session unsilenced"))
        assertTrue(run.output.contains("summary: 0 failure(s)"))
    }

    @Test
    fun watch5VerifierFailsStrictDeviceWhenRequiredRuntimeArtifactsAreUnreadable() {
        val run = runWatch5VerifierWithFakeAdb(
            """
            #!/usr/bin/env bash
            args="${'$'}*"
            if [[ "${'$'}args" == "devices" ]]; then
              printf 'List of devices attached\nwatch-online\tdevice\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"get-state"* ]]; then
              echo device
              exit 0
            fi
            if [[ "${'$'}args" == *"getprop ro.product.manufacturer"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.brand"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.model"* ]]; then echo "Galaxy Watch5 Pro"; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.build.version.sdk"* ]]; then echo 35; exit 0; fi
            if [[ "${'$'}args" == *"pm list packages"* ]]; then
              printf 'package:ai.etti.clawhark\npackage:ai.etti.clawhark.face\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys package ai.etti.clawhark"* ]]; then
              printf 'Packages:\n  Package [ai.etti.clawhark] targetSdk=33\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"cmd package check-permission"* ]]; then
              echo granted
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/clawhark_status.json"* ]]; then
              exit 1
            fi
            if [[ "${'$'}args" == *"files/status/health_latest.json"* ]]; then
              exit 1
            fi
            if [[ "${'$'}args" == *"dumpsys audio"* ]]; then
              printf 'source client=MIC pack:ai.etti.clawhark\n  silenced:false\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"exec-out screencap -p"* ]]; then
              exit 0
            fi
            echo "unexpected adb call: ${'$'}args" >&2
            exit 7
            """.trimIndent(),
            "--serial",
            "watch-online",
            "--require-device",
            "--allow-missing-samsung-aar"
        )

        assertEquals(run.output, 1, run.exitCode)
        assertTrue(run.output, run.output.contains("FAIL could not read files/status/clawhark_status.json"))
        assertTrue(run.output, run.output.contains("FAIL could not read files/status/health_latest.json"))
        assertTrue(run.output, run.output.contains("FAIL screenshot capture produced no image bytes"))
        assertTrue(run.output.contains("summary: 3 failure(s)"))
    }

    @Test
    fun watch5VerifierFailsStrictDeviceWhenScreenshotIsNotPng() {
        val run = runWatch5VerifierWithFakeAdb(
            """
            #!/usr/bin/env bash
            args="${'$'}*"
            if [[ "${'$'}args" == "devices" ]]; then
              printf 'List of devices attached\nwatch-online\tdevice\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"get-state"* ]]; then
              echo device
              exit 0
            fi
            if [[ "${'$'}args" == *"getprop ro.product.manufacturer"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.brand"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.model"* ]]; then echo "Galaxy Watch5 Pro"; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.build.version.sdk"* ]]; then echo 35; exit 0; fi
            if [[ "${'$'}args" == *"pm list packages"* ]]; then
              printf 'package:ai.etti.clawhark\npackage:ai.etti.clawhark.face\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys package ai.etti.clawhark"* ]]; then
              printf 'Packages:\n  Package [ai.etti.clawhark] targetSdk=33\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"cmd package check-permission"* ]]; then
              echo granted
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/clawhark_status.json"* ]]; then
              cat <<'JSON'
            ${watch5BridgeStatusJson()}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/health_latest.json"* ]]; then
              cat <<'JSON'
            {"watch_model":"Galaxy Watch5 Pro","heart_rate_presentation_visible_text":"HR 72","samsung_health_sensor_sdk_available":true,"app_target_sdk_int":33,"samsung_health_sensor_core_permissions":["android.permission.BODY_SENSORS"],"samsung_health_sensor_advanced_permissions":[],"samsung_health_sensor_missing_core_permissions":[],"samsung_health_sensor_missing_advanced_permissions":[],"samsung_heart_rate_ibi_supported":false,"samsung_health_sensor_started_tracker_types":[],"samsung_health_sensor_tracker_start_errors":[],"samsung_health_platform_connected":true}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys audio"* ]]; then
              printf 'source client=MIC pack:ai.etti.clawhark\n  silenced:false\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"exec-out screencap -p"* ]]; then
              printf 'not-a-png'
              exit 0
            fi
            echo "unexpected adb call: ${'$'}args" >&2
            exit 7
            """.trimIndent(),
            "--serial",
            "watch-online",
            "--require-device",
            "--allow-missing-samsung-aar"
        )

        assertEquals(run.output, 1, run.exitCode)
        assertTrue(run.output, run.output.contains("FAIL screenshot capture did not produce a PNG image"))
        assertTrue(run.output.contains("summary: 1 failure(s)"))
    }

    @Test
    fun watch5VerifierConfirmsRuntimeDynamicContextAuditFieldsWhenPresent() {
        val dynamicContextJson = listOf(
            """"agent_face_dynamic_context_mode":"weather"""",
            """"agent_face_dynamic_context_active":true""",
            """"agent_face_dynamic_context_eligible":true""",
            """"agent_face_dynamic_context_eligibility_reason":"eligible"""",
            """"agent_face_dynamic_context_priority_fresh_for_ms":600000""",
            """"agent_face_dynamic_context_priority_decay_per_hour":12.0""",
            """"agent_face_dynamic_context_visible_line_count":4""",
            """"agent_face_dynamic_context_min_visible_lines":3""",
            """"agent_face_dynamic_context_min_takeover_priority":25""",
            """"agent_face_dynamic_context_candidate":true""",
            """"agent_face_dynamic_context_selected":true""",
            """"agent_face_dynamic_context_selection_reason":"selected"""",
            """"agent_face_dynamic_context_selection_outcome":"selected""""
        ).joinToString(",")
        val run = runWatch5VerifierWithFakeAdb(
            """
            #!/usr/bin/env bash
            args="${'$'}*"
            if [[ "${'$'}args" == "devices" ]]; then
              printf 'List of devices attached\nwatch-online\tdevice\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"get-state"* ]]; then
              echo device
              exit 0
            fi
            if [[ "${'$'}args" == *"getprop ro.product.manufacturer"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.brand"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.model"* ]]; then echo "Galaxy Watch5 Pro"; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.build.version.sdk"* ]]; then echo 35; exit 0; fi
            if [[ "${'$'}args" == *"pm list packages"* ]]; then
              printf 'package:ai.etti.clawhark\npackage:ai.etti.clawhark.face\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys package ai.etti.clawhark"* ]]; then
              printf 'Packages:\n  Package [ai.etti.clawhark] targetSdk=33\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"cmd package check-permission"* ]]; then
              echo granted
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/clawhark_status.json"* ]]; then
              cat <<'JSON'
            ${watch5BridgeStatusJson(dynamicContextJson)}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/health_latest.json"* ]]; then
              cat <<'JSON'
            {"watch_model":"Galaxy Watch5 Pro","heart_rate_presentation_visible_text":"HR 72","samsung_health_sensor_sdk_available":true,"samsung_heart_rate_ibi_supported":false,"samsung_health_sensor_started_tracker_types":[],"samsung_health_sensor_tracker_start_errors":[],"samsung_health_platform_connected":true,$dynamicContextJson}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys audio"* ]]; then
              printf 'source client=MIC pack:ai.etti.clawhark\n  silenced:false\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"exec-out screencap -p"* ]]; then
              printf 'PNG'
              exit 0
            fi
            echo "unexpected adb call: ${'$'}args" >&2
            exit 7
            """.trimIndent(),
            "--serial",
            "watch-online",
            "--allow-missing-samsung-aar"
        )

        assertEquals(run.output, 0, run.exitCode)
        assertTrue(run.output, run.output.contains("bridge status includes Agent dynamic-context selection audit"))
        assertTrue(run.output, run.output.contains("health latest includes Agent dynamic-context selection audit"))
        assertTrue(run.output.contains("summary: 0 failure(s)"))
    }

    @Test
    fun agentFacePayloadHelperEnforcesVisibleLineContracts() {
        val sparse = runAgentFacePayloadHelper(
            "--headline",
            "Focus",
            "--message",
            "",
            "--watchface-line",
            "Focus",
            "--watchface-line",
            "focus",
            "--watchface-line",
            "FOCUS"
        )

        assertEquals(sparse.output, 1, sparse.exitCode)
        assertTrue(sparse.output.contains("Payload must produce at least 3 distinct watchface_lines"))

        val dynamic = runAgentFacePayloadHelper(
            "--headline",
            "Bring umbrella",
            "--message",
            "Rain starts near the commute.",
            "--mode",
            "weather",
            "--priority-fresh-for-ms",
            "3600000",
            "--priority-decay-per-hour",
            "4",
            "--dynamic-mode",
            "weather",
            "--dynamic-large-text",
            "RAIN",
            "--dynamic-headline",
            "Rain by commute",
            "--dynamic-message",
            "Take the umbrella before leaving.",
            "--dynamic-evidence",
            "Rain starts near departure",
            "--dynamic-evidence",
            "Commute window overlaps rain"
        )

        assertEquals(dynamic.output, 0, dynamic.exitCode)
        val json = JSONObject(dynamic.output)
        assertEquals(3_600_000L, json.getLong("priority_fresh_for_ms"))
        assertEquals(4.0, json.getDouble("priority_decay_per_hour"), 0.001)
        val dynamicLines = json.getJSONObject("dynamic_face").getJSONArray("watchface_lines")
        assertTrue(dynamicLines.length() >= 3)
        assertEquals("RAIN", dynamicLines.getString(0))
        assertEquals("Rain by commute", dynamicLines.getString(1))

        val camelCasePayload = File.createTempFile("agent-face-dynamic-alias", ".json").apply {
            writeText(
                """
                {
                  "headline": "Bring umbrella",
                  "message": "Rain starts near the commute.",
                  "watchFaceLines": [
                    "Bring umbrella",
                    "Rain starts soon",
                    "Take shell"
                  ],
                  "dynamicFace": {
                    "mode": "weather",
                    "largeText": "RAIN",
                    "headline": "Rain by commute",
                    "message": "Take umbrella before leaving.",
                    "priorityFreshForMs": 60000,
                    "evidence": [
                      "Rain starts near departure"
                    ]
                  }
                }
                """.trimIndent()
            )
            deleteOnExit()
        }
        val alias = runAgentFacePayloadHelper("--file", camelCasePayload.absolutePath)

        assertEquals(alias.output, 0, alias.exitCode)
        val aliasJson = JSONObject(alias.output)
        val aliasDynamicLines = aliasJson.getJSONObject("dynamicFace").getJSONArray("watchface_lines")
        assertTrue(aliasDynamicLines.length() >= 3)
        assertEquals("RAIN", aliasDynamicLines.getString(0))
        assertEquals("Rain by commute", aliasDynamicLines.getString(1))
    }

    @Test
    fun agentFacePayloadHelperValidatesPriorityScale() {
        val invalidRootPriority = runAgentFacePayloadHelper("--priority", "later")

        assertEquals(invalidRootPriority.output, 1, invalidRootPriority.exitCode)
        assertTrue(invalidRootPriority.output.contains("--priority must be integer 1-100"))
        assertTrue(invalidRootPriority.output.contains("80=important, beats mild HR 101 but loses to HR 110"))
        assertTrue(invalidRootPriority.output.contains("got 'later'"))

        val invalidDynamicPriority = runAgentFacePayloadHelper(
            "--dynamic-mode",
            "weather",
            "--dynamic-priority",
            "80.5"
        )

        assertEquals(invalidDynamicPriority.output, 1, invalidDynamicPriority.exitCode)
        assertTrue(invalidDynamicPriority.output.contains("--dynamic-priority must be integer 1-100"))
        assertTrue(invalidDynamicPriority.output.contains("100=critical companion, still loses to mic safety"))
        assertTrue(invalidDynamicPriority.output.contains("got '80.5'"))

        val clampedPriority = runAgentFacePayloadHelper(
            "--headline",
            "Bring umbrella",
            "--message",
            "Rain starts near the commute.",
            "--watchface-line",
            "Bring umbrella",
            "--watchface-line",
            "Rain starts soon",
            "--watchface-line",
            "Take shell",
            "--priority",
            "urgent",
            "--dynamic-mode",
            "weather",
            "--dynamic-large-text",
            "RAIN",
            "--dynamic-headline",
            "Rain by commute",
            "--dynamic-message",
            "Take umbrella before leaving.",
            "--dynamic-evidence",
            "Leave by 07:40",
            "--dynamic-priority",
            "120"
        )

        assertEquals(clampedPriority.output, 0, clampedPriority.exitCode)
        val json = JSONObject(clampedPriority.output)
        assertEquals("urgent", json.getString("priority"))
        assertEquals(100, json.getJSONObject("dynamic_face").getInt("priority"))
    }

    @Test
    fun agentFacePayloadHelperPrintsMachineReadablePriorityFeedbackContract() {
        val contractRun = runAgentFacePayloadHelper("--print-contract")

        assertEquals(contractRun.output, 0, contractRun.exitCode)
        val contract = JSONObject(contractRun.output)
        val priority = contract.getJSONObject("priority")
        val aliases = priority.getJSONObject("aliases")
        val freshness = contract.getJSONObject("freshness")
        val standingDirectives = contract.getJSONObject("standing_directives")
        val localArbitration = contract.getJSONObject("local_arbitration")
        val localProtectedModesJson = localArbitration.getJSONArray("protected_local_modes")
        val localProtectedModes = (0 until localProtectedModesJson.length()).map(localProtectedModesJson::getString)
        val localProtectedConditionsJson = localArbitration.getJSONArray("protected_local_mode_conditions")
        val localProtectedConditions = (0 until localProtectedConditionsJson.length())
            .map(localProtectedConditionsJson::getJSONObject)
            .associateBy { it.getString("mode") }
        val localAnchorsJson = localArbitration.getJSONArray("anchors")
        val localAnchors = (0 until localAnchorsJson.length())
            .map(localAnchorsJson::getJSONObject)
            .associateBy { it.getString("mode") }
        val audit = contract.getJSONObject("audit")
        val feedbackFieldsJson = audit.getJSONArray("feedback_event_fields")
        val feedbackRequiredFieldsJson = audit.getJSONArray("feedback_event_required_fields")
        val feedbackTargetsJson = audit.getJSONArray("feedback_event_targets")
        val feedbackFields = (0 until feedbackFieldsJson.length()).map(feedbackFieldsJson::getString)
        val feedbackRequiredFields = (0 until feedbackRequiredFieldsJson.length())
            .map(feedbackRequiredFieldsJson::getString)
        val feedbackTargets = (0 until feedbackTargetsJson.length()).map(feedbackTargetsJson::getString)

        assertEquals("clawhark_agent_face_priority_contract", contract.getString("schema"))
        assertEquals(1, contract.getInt("schema_version"))
        assertEquals(DynamicFacePriority.MIN_PRIORITY, priority.getInt("min"))
        assertEquals(DynamicFacePriority.MAX_PRIORITY, priority.getInt("max"))
        assertEquals(DynamicFacePriority.DEFAULT_AGENT_PRIORITY, priority.getInt("default"))
        assertEquals(DynamicFacePriority.MIN_AGENT_TAKEOVER_PRIORITY, priority.getInt("min_dynamic_takeover"))
        assertEquals(DynamicFacePriority.priorityRubric(), priority.getString("rubric"))
        assertTrue(priority.getString("rubric").contains("90=urgent, local ties win"))
        assertEquals(DynamicFacePriority.DEBUG_PRIORITY, aliases.getInt("debug"))
        assertEquals(DynamicFacePriority.NICE_TO_KNOW_PRIORITY, aliases.getInt("background"))
        assertEquals(DynamicFacePriority.SOFT_REMINDER_PRIORITY, aliases.getInt("soft"))
        assertEquals(DynamicFacePriority.IMPORTANT_PRIORITY, aliases.getInt("important"))
        assertEquals(DynamicFacePriority.MAX_PRIORITY, aliases.getInt("critical"))
        assertEquals(DynamicFacePriority.DEFAULT_AGENT_FRESH_FOR_MS, freshness.getLong("default_fresh_for_ms"))
        assertEquals(DynamicFacePriority.MAX_AGENT_FRESH_FOR_MS, freshness.getLong("max_fresh_for_ms"))
        assertEquals(DynamicFacePriority.MIN_AGENT_DECAY_PER_HOUR, freshness.getDouble("min_decay_per_hour"), 0.001)
        assertEquals(DynamicFacePriority.DEFAULT_AGENT_DECAY_PER_HOUR, freshness.getDouble("default_decay_per_hour"), 0.001)
        assertEquals(DynamicFacePriority.MAX_AGENT_FUTURE_SKEW_MS, freshness.getLong("max_future_skew_ms"))
        assertEquals("drive_sync_marker", freshness.getString("updated_at_source_fallback"))
        assertTrue(standingDirectives.getJSONArray("required_names").join("\n").contains("always_on_microphone"))
        assertTrue(standingDirectives.getJSONArray("required_names").join("\n").contains("battery_16h"))
        assertTrue(localArbitration.getBoolean("strict_greater_priority_wins"))
        assertTrue(localArbitration.getBoolean("local_tie_wins"))
        assertFalse(localArbitration.getBoolean("battery_drain_visible"))
        assertTrue(localArbitration.getBoolean("battery_drain_audit_only"))
        assertTrue(localProtectedModes.contains("biking_hr"))
        assertTrue(localProtectedModes.contains("exercise_hr"))
        assertTrue(localProtectedModes.contains("heart_rate_critical"))
        assertTrue(localProtectedModes.contains("battery_low"))
        assertFalse(localProtectedModes.contains("stress_high"))
        assertFalse(localProtectedModes.contains("stress_mixed_hr_high"))
        assertFalse(localProtectedModes.contains("stress_mixed_hrv_high"))
        assertEquals("always", localProtectedConditions.getValue("biking_hr").getString("protected"))
        assertEquals("always", localProtectedConditions.getValue("exercise_hr").getString("protected"))
        assertEquals("always", localProtectedConditions.getValue("heart_rate_critical").getString("protected"))
        assertEquals("always", localProtectedConditions.getValue("battery_low").getString("protected"))
        assertEquals(60, localAnchors.getValue("heart_rate_rising").getInt("priority"))
        assertEquals(64, localAnchors.getValue("heart_rate_attention").getInt("priority"))
        assertEquals("HR 101", localAnchors.getValue("heart_rate_attention").getString("example"))
        assertEquals(
            "companion_wins",
            localAnchors.getValue("heart_rate_attention").getString("companion_priority_80_result")
        )
        assertEquals(67, localAnchors.getValue("stress_elevated").getInt("priority"))
        assertEquals(68, localAnchors.getValue("hrv_recent_drop").getInt("priority"))
        assertEquals(68, localAnchors.getValue("hrv_suppressed").getInt("priority"))
        assertEquals(72, localAnchors.getValue("hr_hrv_strain").getInt("priority"))
        assertEquals(72, localAnchors.getValue("stress_mixed_hr_high").getInt("priority_caution"))
        assertEquals(82, localAnchors.getValue("stress_mixed_hr_high").getInt("priority_high_min"))
        assertEquals(98, localAnchors.getValue("stress_mixed_hr_high").getInt("priority_high_max"))
        assertFalse(localAnchors.getValue("stress_mixed_hr_high").getBoolean("protected"))
        assertEquals(
            "companion_wins",
            localAnchors.getValue("stress_mixed_hr_high").getString("companion_priority_100_result")
        )
        assertEquals(72, localAnchors.getValue("stress_mixed_hrv_high").getInt("priority_caution"))
        assertEquals(82, localAnchors.getValue("stress_mixed_hrv_high").getInt("priority_high_min"))
        assertEquals(98, localAnchors.getValue("stress_mixed_hrv_high").getInt("priority_high_max"))
        assertFalse(localAnchors.getValue("stress_mixed_hrv_high").getBoolean("protected"))
        assertEquals(
            "companion_wins",
            localAnchors.getValue("stress_mixed_hrv_high").getString("companion_priority_100_result")
        )
        assertEquals(74, localAnchors.getValue("stress_hr_attention").getInt("priority"))
        assertEquals(74, localAnchors.getValue("battery_low").getInt("priority"))
        assertTrue(localAnchors.getValue("battery_low").getBoolean("protected"))
        assertEquals(64, localAnchors.getValue("movement_hr").getInt("priority_attention"))
        assertEquals(90, localAnchors.getValue("movement_hr").getInt("priority_high_min"))
        assertEquals(94, localAnchors.getValue("movement_hr").getInt("priority_critical_context"))
        assertEquals(
            "companion_wins_until_hr_110",
            localAnchors.getValue("movement_hr").getString("companion_priority_80_result")
        )
        assertEquals(90, localAnchors.getValue("heart_rate_high").getInt("priority"))
        assertEquals("HR 110", localAnchors.getValue("heart_rate_high").getString("example"))
        assertEquals("local_wins", localAnchors.getValue("heart_rate_high").getString("companion_priority_80_result"))
        assertEquals(93, localAnchors.getValue("exercise_hr").getInt("priority_without_fresh_hr"))
        assertEquals(94, localAnchors.getValue("exercise_hr").getInt("priority_with_fresh_hr"))
        assertEquals(95, localAnchors.getValue("biking_hr").getInt("priority_without_fresh_hr"))
        assertEquals(96, localAnchors.getValue("biking_hr").getInt("priority_with_fresh_hr"))
        assertEquals(100, localAnchors.getValue("heart_rate_critical").getInt("priority"))
        assertTrue(localAnchors.getValue("heart_rate_critical").getBoolean("protected"))
        assertEquals(82, localAnchors.getValue("stress_high").getInt("priority_min"))
        assertEquals(98, localAnchors.getValue("stress_high").getInt("priority_max"))
        assertFalse(localAnchors.getValue("stress_high").getBoolean("protected"))
        assertEquals("companion_wins", localAnchors.getValue("stress_high").getString("companion_priority_100_result"))
        assertEquals(1, audit.getInt("decision_signature_version"))
        assertEquals(1, audit.getInt("feedback_schema_version"))
        assertEquals("agent_face_priority_feedback_events", audit.getString("feedback_events_field"))
        assertEquals("agent_face_decision_signature", audit.getString("feedback_event_decision_signature_source"))
        assertEquals(1, audit.getInt("feedback_event_decision_signature_version"))
        assertTrue(audit.getString("feedback_key_fallback").contains("auto-root-*"))
        assertTrue(audit.getString("feedback_key_fallback").contains("auto-dynamic_context-*"))
        assertEquals(listOf("root", "dynamic_context"), feedbackTargets)
        assertTrue(feedbackFields.contains("feedback_key"))
        assertTrue(feedbackFields.contains("feedback_key_source"))
        assertTrue(feedbackFields.contains("feedback_key_generated"))
        assertTrue(feedbackFields.contains("outcome"))
        assertTrue(feedbackFields.contains("decision_signature"))
        assertTrue(feedbackFields.contains("decision_signature_version"))
        assertTrue(feedbackFields.contains("effective_priority"))
        assertTrue(feedbackFields.contains("mode"))
        assertTrue(feedbackFields.contains("priority_age_ms"))
        assertTrue(feedbackFields.contains("priority_fresh_for_ms"))
        assertTrue(feedbackFields.contains("priority_requested_fresh_for_ms"))
        assertTrue(feedbackFields.contains("priority_decay_per_hour"))
        assertTrue(feedbackFields.contains("priority_requested_decay_per_hour"))
        assertTrue(feedbackFields.contains("priority_reason"))
        assertTrue(feedbackFields.contains("priority_margin"))
        assertTrue(feedbackFields.contains("visible_line_count"))
        assertTrue(feedbackFields.contains("min_visible_lines"))
        assertTrue(feedbackFields.contains("min_takeover_priority"))
        assertTrue(feedbackFields.contains("competing_priority_source"))
        assertTrue(feedbackFields.contains("competing_protected"))
        assertTrue(feedbackRequiredFields.contains("target"))
        assertTrue(feedbackRequiredFields.contains("feedback_key"))
        assertTrue(feedbackRequiredFields.contains("feedback_key_source"))
        assertTrue(feedbackRequiredFields.contains("feedback_key_generated"))
        assertTrue(feedbackRequiredFields.contains("decision_signature"))
        assertTrue(feedbackRequiredFields.contains("decision_signature_version"))
        assertTrue(feedbackRequiredFields.contains("effective_priority"))
        assertTrue(feedbackRequiredFields.contains("mode"))
        assertTrue(feedbackRequiredFields.contains("selected"))
        assertTrue(feedbackRequiredFields.contains("candidate"))
        assertTrue(feedbackRequiredFields.contains("visible_line_count"))
        assertTrue(feedbackRequiredFields.contains("min_visible_lines"))
        assertTrue(feedbackRequiredFields.contains("min_takeover_priority"))
    }

    @Test
    fun agentFacePayloadHelperPrintsWatch5PrioritySmokePayload() {
        val selectedHelperRun = runAgentFacePayloadHelper(
            "--print-watch5-priority-smoke",
            "--watch5-priority-smoke-phase",
            "selected",
            "--smoke-updated-at-ms",
            "1000000"
        )
        val lostHelperRun = runAgentFacePayloadHelper(
            "--print-watch5-priority-smoke",
            "--watch5-priority-smoke-phase",
            "lost",
            "--smoke-updated-at-ms",
            "1000000"
        )

        assertEquals(selectedHelperRun.output, 0, selectedHelperRun.exitCode)
        assertEquals(lostHelperRun.output, 0, lostHelperRun.exitCode)
        val selectedPayloadJson = JSONObject(selectedHelperRun.output)
        val selectedPayload = AgentFacePayload.fromJson(selectedHelperRun.output)
        val lostPayloadJson = JSONObject(lostHelperRun.output)
        val lostPayload = AgentFacePayload.fromJson(lostHelperRun.output)
        val nowMs = 1_030_000L
        val mildHrStatus = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                passiveHeartRateAvailable = true,
                heartRateBpm = 101.0,
                heartRateAtMs = nowMs - 1_000L,
                heartRateSource = "health_services_passive",
                heartRateSampleQuality = "accepted"
            )
        )
        val highHrStatus = mildHrStatus.copy(
            heartRateFields = mildHrStatus.heartRateFields.copy(heartRateBpm = 110.0)
        )

        val mildDecision = WatchFaceDecisionSelector.select(mildHrStatus, selectedPayload, nowMs)
        val mildEvent = DynamicFaceEvent.toJson(
            state = mildDecision.selectedDynamicFace,
            status = mildHrStatus,
            payload = selectedPayload,
            nowMs = nowMs,
            triggerEvent = "watch5-priority-smoke",
            presentation = mildDecision.presentation,
            competingDynamicState = mildDecision.competingDynamicCandidate
        )
        val highDecision = WatchFaceDecisionSelector.select(highHrStatus, lostPayload, nowMs)
        val highEvent = DynamicFaceEvent.toJson(
            state = highDecision.selectedDynamicFace,
            status = highHrStatus,
            payload = lostPayload,
            nowMs = nowMs,
            triggerEvent = "watch5-priority-smoke",
            presentation = highDecision.presentation,
            competingDynamicState = highDecision.competingDynamicCandidate
        )

        assertEquals(1_000_000L, selectedPayloadJson.getLong("updated_at_ms"))
        assertEquals(1_000_000L, lostPayloadJson.getLong("updated_at_ms"))
        assertEquals("80", selectedPayload.priority)
        assertEquals("80", lostPayload.priority)
        assertEquals("watch5-priority-smoke-root-selected", selectedPayload.feedbackKey)
        assertEquals("watch5-priority-smoke-root-lost", lostPayload.feedbackKey)
        assertEquals("priority_smoke", selectedPayload.dynamicContext!!.mode)
        assertEquals("priority_smoke", lostPayload.dynamicContext!!.mode)
        assertEquals(80, selectedPayload.dynamicContext!!.priority)
        assertEquals(80, lostPayload.dynamicContext!!.priority)
        assertEquals(
            "watch5-priority-smoke-dynamic-selected",
            selectedPayload.dynamicContext!!.feedbackKey
        )
        assertEquals(
            "watch5-priority-smoke-dynamic-lost",
            lostPayload.dynamicContext!!.feedbackKey
        )
        assertEquals(
            listOf("SMOKE", "Priority 80", "Beats mild HR", "Selected phase"),
            WatchFaceCenterText.lines(mildDecision.presentation)
        )
        assertEquals("heart_rate_attention", mildDecision.localDynamicCandidate!!.mode)
        assertEquals("agent_priority_smoke", mildDecision.selectedDynamicFace!!.mode)
        assertEquals("selected", mildEvent.getString("agent_face_dynamic_context_selection_outcome"))
        assertEquals("watch5-priority-smoke-dynamic-selected", mildEvent.getString("agent_face_dynamic_context_feedback_key"))
        assertEquals("watch5-priority-smoke-root-selected", mildEvent.getString("agent_face_feedback_key"))
        assertEquals(1, mildEvent.getInt("agent_face_priority_feedback_schema_version"))
        val mildFeedbackEvents = mildEvent.getJSONArray("agent_face_priority_feedback_events")
        assertTrue(mildFeedbackEvents.length() >= 2)
        val mildRootFeedback = feedbackEvent(mildFeedbackEvents, "root")
        val mildDynamicFeedback = feedbackEvent(mildFeedbackEvents, "dynamic_context")
        assertEquals("not_evaluated", mildRootFeedback.getString("outcome"))
        assertEquals("selection_not_evaluated", mildRootFeedback.getString("reason"))
        assertEquals("root", mildRootFeedback.getString("mode"))
        assertEquals(80, mildRootFeedback.getInt("effective_priority"))
        assertEquals(80, mildRootFeedback.getInt("base_priority"))
        assertEquals(30_000L, mildRootFeedback.getLong("priority_age_ms"))
        assertEquals(600_000L, mildRootFeedback.getLong("priority_fresh_for_ms"))
        assertEquals(12.0, mildRootFeedback.getDouble("priority_decay_per_hour"), 0.001)
        assertEquals(
            "Field smoke: beat mild HR 101 and keep Agent selected over HR 110.",
            mildRootFeedback.getString("priority_reason")
        )
        assertFalse(mildRootFeedback.getBoolean("selected"))
        assertFalse(mildRootFeedback.getBoolean("candidate"))
        assertEquals(4, mildRootFeedback.getInt("visible_line_count"))
        assertEquals(3, mildRootFeedback.getInt("min_visible_lines"))
        assertEquals(25, mildRootFeedback.getInt("min_takeover_priority"))
        assertEquals("selected", mildDynamicFeedback.getString("outcome"))
        assertEquals("selected", mildDynamicFeedback.getString("reason"))
        assertEquals("priority_smoke", mildDynamicFeedback.getString("mode"))
        assertEquals(
            mildEvent.getInt("agent_face_dynamic_context_visible_line_count"),
            mildDynamicFeedback.getInt("visible_line_count")
        )
        assertEquals(3, mildDynamicFeedback.getInt("min_visible_lines"))
        assertEquals(25, mildDynamicFeedback.getInt("min_takeover_priority"))
        assertEquals(30_000L, mildDynamicFeedback.getLong("priority_age_ms"))

        assertEquals("heart_rate_high", highDecision.localDynamicCandidate!!.mode)
        assertEquals("agent_priority_smoke", highDecision.selectedDynamicFace!!.mode)
        assertEquals("heart_rate_high", highDecision.competingDynamicCandidate!!.mode)
        assertEquals("selected", highEvent.getString("agent_face_dynamic_context_selection_outcome"))
        assertEquals("selected", highEvent.getString("agent_face_dynamic_context_selection_reason"))
        assertEquals("watch5-priority-smoke-dynamic-lost", highEvent.getString("agent_face_dynamic_context_feedback_key"))
        assertEquals("watch5-priority-smoke-root-lost", highEvent.getString("agent_face_feedback_key"))
        val highFeedbackEvents = highEvent.getJSONArray("agent_face_priority_feedback_events")
        assertEquals("not_evaluated", feedbackEvent(highFeedbackEvents, "root").getString("outcome"))
        val highDynamicFeedback = feedbackEvent(highFeedbackEvents, "dynamic_context")
        assertEquals("selected", highDynamicFeedback.getString("outcome"))
        assertEquals("selected", highDynamicFeedback.getString("reason"))
        assertEquals("watch5-priority-smoke-dynamic-lost", highDynamicFeedback.getString("feedback_key"))
        assertEquals(10, highDynamicFeedback.getInt("priority_margin"))
        assertFalse(highDynamicFeedback.getBoolean("competing_protected"))
    }

    @Test
    fun agentFacePayloadHelperPrintsWatch5RootSelectedDriveSmokePayload() {
        val helperRun = runAgentFacePayloadHelper(
            "--print-watch5-root-selected-smoke",
            "--smoke-updated-at-ms",
            "1000000"
        )

        assertEquals(helperRun.output, 0, helperRun.exitCode)
        val payloadJson = JSONObject(helperRun.output)
        val payload = AgentFacePayload.fromJson(helperRun.output)
        val nowMs = 1_030_000L
        val normalStatus = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            micFields = StatusMicFields(
                audioRecordActive = true,
                micHardwareActive = true,
                micSessionPresent = true,
                micSessionActive = true
            )
        )

        val decision = WatchFaceDecisionSelector.select(normalStatus, payload, nowMs)
        val event = DynamicFaceEvent.toJson(
            state = decision.dynamicCandidate,
            status = normalStatus,
            payload = payload,
            nowMs = nowMs,
            triggerEvent = "watch5-root-selected-smoke",
            presentation = decision.presentation,
            competingDynamicState = decision.competingDynamicCandidate
        )

        assertEquals(1_000_000L, payloadJson.getLong("updated_at_ms"))
        assertEquals("Agent", payloadJson.getString("decision_authority"))
        assertEquals("executor_only", payloadJson.getString("watch_role"))
        assertEquals("Drive", payloadJson.getString("control_plane"))
        assertEquals(
            "execute_agent_with_jit_overlay_and_safety_feedback",
            payloadJson.getString("executor_boundary")
        )
        assertEquals(1, payloadJson.getInt("payload_schema_version"))
        assertEquals(1_000_000L, payloadJson.getLong("decision_epoch_ms"))
        assertTrue(payloadJson.getLong("expires_at_ms") > 1_000_000L)
        assertTrue(payloadJson.getString("decision_id").isNotBlank())
        assertEquals("Agent", payload.decisionAuthority)
        assertEquals("executor_only", payload.watchRole)
        assertEquals("Drive", payload.controlPlane)
        assertEquals(
            "execute_agent_with_jit_overlay_and_safety_feedback",
            payload.executorBoundary
        )
        assertEquals(1, payload.payloadSchemaVersion)
        assertEquals(1_000_000L, payload.decisionEpochMs)
        assertTrue((payload.expiresAtMs ?: 0L) > 1_000_000L)
        assertTrue(payload.decisionId?.isNotBlank() == true)
        assertEquals("80", payload.priority)
        assertEquals("watch5-root-selected-drive", payload.feedbackKey)
        assertTrue(payload.dynamicContext == null)
        assertEquals("agent_drive", decision.presentation.mode)
        assertTrue(decision.selectedDynamicFace == null)
        assertEquals(
            listOf("Agent active", "Zone 2 ready", "Mic live always", "Drive controls face"),
            WatchFaceCenterText.lines(decision.presentation)
        )
        assertEquals("selected_drive", event.getString("agent_face_priority_selection_outcome"))
        assertEquals("selected_drive", event.getString("agent_face_priority_selection_reason"))
        assertEquals("agent_drive", event.getString("agent_face_priority_selection_mode"))
        val rootFeedback = feedbackEvent(
            event.getJSONArray("agent_face_priority_feedback_events"),
            "root"
        )
        assertEquals("watch5-root-selected-drive", rootFeedback.getString("feedback_key"))
        assertEquals("selected_drive", rootFeedback.getString("outcome"))
        assertEquals("selected_drive", rootFeedback.getString("reason"))
        assertEquals("agent_drive", rootFeedback.getString("mode"))
        assertTrue(rootFeedback.getBoolean("selected"))
        assertFalse(rootFeedback.getBoolean("candidate"))
        assertEquals(4, rootFeedback.getInt("visible_line_count"))
        assertEquals(3, rootFeedback.getInt("min_visible_lines"))
        assertFalse(rootFeedback.has("competing_mode"))
        assertFalse(rootFeedback.has("priority_margin"))
    }

    @Test
    fun agentFacePayloadHelperPrintsWatch5PriorityTieSmokePayloads() {
        val dynamicHelperRun = runAgentFacePayloadHelper(
            "--print-watch5-priority-tie-smoke",
            "--smoke-updated-at-ms",
            "1000000"
        )
        val rootHelperRun = runAgentFacePayloadHelper(
            "--print-watch5-root-priority-tie-smoke",
            "--smoke-updated-at-ms",
            "1000000"
        )

        assertEquals(dynamicHelperRun.output, 0, dynamicHelperRun.exitCode)
        assertEquals(rootHelperRun.output, 0, rootHelperRun.exitCode)
        val dynamicPayloadJson = JSONObject(dynamicHelperRun.output)
        val dynamicPayload = AgentFacePayload.fromJson(dynamicHelperRun.output)
        val rootPayloadJson = JSONObject(rootHelperRun.output)
        val rootPayload = AgentFacePayload.fromJson(rootHelperRun.output)
        val nowMs = 1_030_000L
        val highHrStatus = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            micFields = StatusMicFields(
                audioRecordActive = true,
                micHardwareActive = true,
                micSessionPresent = true,
                micSessionActive = true
            ),
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                passiveHeartRateAvailable = true,
                heartRateBpm = 110.0,
                heartRateAtMs = nowMs - 1_000L,
                heartRateSource = "health_services_passive",
                heartRateSampleQuality = "accepted"
            )
        )

        val dynamicDecision = WatchFaceDecisionSelector.select(highHrStatus, dynamicPayload, nowMs)
        val dynamicEvent = DynamicFaceEvent.toJson(
            state = dynamicDecision.dynamicCandidate,
            status = highHrStatus,
            payload = dynamicPayload,
            nowMs = nowMs,
            triggerEvent = "watch5-priority-tie-smoke",
            presentation = dynamicDecision.presentation,
            competingDynamicState = dynamicDecision.competingDynamicCandidate
        )
        val rootDecision = WatchFaceDecisionSelector.select(highHrStatus, rootPayload, nowMs)
        val rootEvent = DynamicFaceEvent.toJson(
            state = rootDecision.dynamicCandidate,
            status = highHrStatus,
            payload = rootPayload,
            nowMs = nowMs,
            triggerEvent = "watch5-root-priority-tie-smoke",
            presentation = rootDecision.presentation,
            competingDynamicState = rootDecision.competingDynamicCandidate
        )

        assertEquals(1_000_000L, dynamicPayloadJson.getLong("updated_at_ms"))
        assertEquals("90", dynamicPayload.priority)
        assertEquals("urgent-weather-tie-root", dynamicPayload.feedbackKey)
        assertEquals("weather", dynamicPayload.dynamicContext!!.mode)
        assertEquals(90, dynamicPayload.dynamicContext!!.priority)
        assertEquals("urgent-weather-tie", dynamicPayload.dynamicContext!!.feedbackKey)
        assertEquals("heart_rate_high", dynamicDecision.localDynamicCandidate!!.mode)
        assertEquals("agent_weather", dynamicDecision.selectedDynamicFace!!.mode)
        assertEquals("heart_rate_high", dynamicDecision.competingDynamicCandidate!!.mode)
        assertEquals("selected", dynamicEvent.getString("agent_face_dynamic_context_selection_outcome"))
        assertEquals("selected", dynamicEvent.getString("agent_face_dynamic_context_selection_reason"))
        assertEquals(0, dynamicEvent.getInt("agent_face_dynamic_context_priority_margin"))
        val dynamicFeedback = feedbackEvent(
            dynamicEvent.getJSONArray("agent_face_priority_feedback_events"),
            "dynamic_context"
        )
        assertEquals("urgent-weather-tie", dynamicFeedback.getString("feedback_key"))
        assertEquals("selected", dynamicFeedback.getString("outcome"))
        assertEquals("selected", dynamicFeedback.getString("reason"))
        assertEquals(0, dynamicFeedback.getInt("priority_margin"))
        assertEquals("heart_rate_high", dynamicFeedback.getString("competing_mode"))
        assertFalse(dynamicFeedback.getBoolean("competing_protected"))

        assertEquals(1_000_000L, rootPayloadJson.getLong("updated_at_ms"))
        assertEquals("90", rootPayload.priority)
        assertEquals("urgent-root-tie", rootPayload.feedbackKey)
        assertTrue(rootPayload.dynamicContext == null)
        assertEquals("heart_rate_high", rootDecision.localDynamicCandidate!!.mode)
        assertEquals("agent_drive", rootDecision.presentation.mode)
        assertEquals("selected_drive", rootEvent.getString("agent_face_priority_selection_outcome"))
        assertEquals("selected_drive", rootEvent.getString("agent_face_priority_selection_reason"))
        assertEquals(0, rootEvent.getInt("agent_face_priority_selection_margin"))
        val rootFeedback = feedbackEvent(
            rootEvent.getJSONArray("agent_face_priority_feedback_events"),
            "root"
        )
        assertEquals("urgent-root-tie", rootFeedback.getString("feedback_key"))
        assertEquals("selected_drive", rootFeedback.getString("outcome"))
        assertEquals("selected_drive", rootFeedback.getString("reason"))
        assertEquals(0, rootFeedback.getInt("priority_margin"))
        assertEquals("heart_rate_high", rootFeedback.getString("competing_mode"))
        assertFalse(rootFeedback.getBoolean("competing_protected"))
    }

    @Test
    fun agentFacePayloadHelperPrintsWatch5RootMicPreemptSmokePayload() {
        val helperRun = runAgentFacePayloadHelper(
            "--print-watch5-root-mic-preempt-smoke",
            "--smoke-updated-at-ms",
            "1000000"
        )

        assertEquals(helperRun.output, 0, helperRun.exitCode)
        val payloadJson = JSONObject(helperRun.output)
        val payload = AgentFacePayload.fromJson(helperRun.output)
        val nowMs = 1_030_000L
        val micSafetyStatus = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            recorderEnabled = true,
            micFields = StatusMicFields(
                micSilencedBySystem = true,
                audioRecordActive = true,
                micHardwareActive = true,
                micSessionPresent = true,
                micSessionActive = true
            )
        )

        val decision = WatchFaceDecisionSelector.select(micSafetyStatus, payload, nowMs)
        val event = DynamicFaceEvent.toJson(
            state = decision.dynamicCandidate,
            status = micSafetyStatus,
            payload = payload,
            nowMs = nowMs,
            triggerEvent = "watch5-root-mic-preempt-smoke",
            presentation = decision.presentation,
            competingDynamicState = decision.competingDynamicCandidate
        )

        assertEquals(1_000_000L, payloadJson.getLong("updated_at_ms"))
        assertEquals("100", payload.priority)
        assertEquals("watch5-root-mic-preempt-priority-100", payload.feedbackKey)
        assertTrue(payload.dynamicContext == null)
        assertEquals("mic_rearm_required", decision.presentation.mode)
        assertTrue(decision.selectedDynamicFace == null)
        assertEquals("preempted", event.getString("agent_face_priority_selection_outcome"))
        assertEquals(
            "preempted_by_mic_rearm_required",
            event.getString("agent_face_priority_selection_reason")
        )
        assertEquals("agent_drive", event.getString("agent_face_priority_selection_mode"))
        assertEquals(0, event.getInt("agent_face_priority_selection_margin"))
        val rootFeedback = feedbackEvent(
            event.getJSONArray("agent_face_priority_feedback_events"),
            "root"
        )
        assertEquals("watch5-root-mic-preempt-priority-100", rootFeedback.getString("feedback_key"))
        assertEquals("preempted", rootFeedback.getString("outcome"))
        assertEquals("preempted_by_mic_rearm_required", rootFeedback.getString("reason"))
        assertEquals("agent_drive", rootFeedback.getString("mode"))
        assertFalse(rootFeedback.getBoolean("selected"))
        assertTrue(rootFeedback.getBoolean("candidate"))
        assertEquals(0, rootFeedback.getInt("priority_margin"))
        assertEquals("mic_rearm_required", rootFeedback.getString("competing_mode"))
        assertEquals("safety", rootFeedback.getString("competing_priority_source"))
        assertTrue(rootFeedback.getBoolean("competing_protected"))
    }

    @Test
    fun warLogAnalyzerLearnsFromCompanionHelperTieSmokePayloadsEndToEnd() {
        val dynamicHelperRun = runAgentFacePayloadHelper(
            "--print-watch5-priority-tie-smoke",
            "--smoke-updated-at-ms",
            "1000000"
        )
        val rootHelperRun = runAgentFacePayloadHelper(
            "--print-watch5-root-priority-tie-smoke",
            "--smoke-updated-at-ms",
            "1000000"
        )

        assertEquals(dynamicHelperRun.output, 0, dynamicHelperRun.exitCode)
        assertEquals(rootHelperRun.output, 0, rootHelperRun.exitCode)
        val dynamicPayload = AgentFacePayload.fromJson(dynamicHelperRun.output)
        val rootPayload = AgentFacePayload.fromJson(rootHelperRun.output)
        val nowMs = 1_030_000L
        val highHrStatus = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            micFields = StatusMicFields(
                audioRecordActive = true,
                micHardwareActive = true,
                micSessionPresent = true,
                micSessionActive = true
            ),
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                passiveHeartRateAvailable = true,
                heartRateBpm = 110.0,
                heartRateAtMs = nowMs - 1_000L,
                heartRateSource = "health_services_passive",
                heartRateSampleQuality = "accepted"
            )
        )
        val dynamicDecision = WatchFaceDecisionSelector.select(highHrStatus, dynamicPayload, nowMs)
        val dynamicEvent = DynamicFaceEvent.toJson(
            state = dynamicDecision.dynamicCandidate,
            status = highHrStatus,
            payload = dynamicPayload,
            nowMs = nowMs,
            triggerEvent = "helper-dynamic-tie",
            presentation = dynamicDecision.presentation,
            competingDynamicState = dynamicDecision.competingDynamicCandidate
        )
        val rootDecision = WatchFaceDecisionSelector.select(highHrStatus, rootPayload, nowMs + 1_000L)
        val rootEvent = DynamicFaceEvent.toJson(
            state = rootDecision.dynamicCandidate,
            status = highHrStatus,
            payload = rootPayload,
            nowMs = nowMs + 1_000L,
            triggerEvent = "helper-root-tie",
            presentation = rootDecision.presentation,
            competingDynamicState = rootDecision.competingDynamicCandidate
        )
        val soakRows = (0..6).map { index ->
            soakRow(
                timestampMs = index * 10 * 60 * 1000L + 1_000L,
                batteryLevel = 100 - (index * 5 / 6),
                recording = true,
                audioRecordActive = true,
                micHardwareActive = true,
                micSilenced = false
            )
        }
        val root = writeWarLogBundle(
            "helper-priority-feedback",
            soakRows + dynamicEvent + rootEvent
        )

        val run = runWarLogAnalyzer(
            root,
            "--json",
            "--require-valid-jsonl",
            "--require-mic",
            "--require-16h",
            "--require-battery-rows",
            "--require-current-battery-profile",
            "--require-priority-feedback",
            "--require-priority-feedback-freshness",
            "--require-priority-feedback-decay",
            "--require-priority-feedback-signatures",
            "--require-priority-feedback-embedded-signatures",
            "--require-priority-feedback-target",
            "root",
            "--require-priority-feedback-target",
            "dynamic_context",
            "--require-priority-feedback-event",
            "dynamic_context:selected:selected:heart_rate_high:0:urgent-weather-tie",
            "--require-priority-feedback-event",
            "root:selected_drive:selected_drive:heart_rate_high:0:urgent-root-tie",
            "--require-priority-feedback-unprotected-competitor",
            "--min-priority-feedback-keys",
            "3",
            "--require-priority-feedback-schema-version",
            "1",
            "--require-priority-feedback-decision-signature-version",
            "1",
            "--require-priority-feedback-embedded-decision-signature-version",
            "1",
            "--min-hours",
            "1"
        )

        assertEquals(run.output, 0, run.exitCode)
        val analyzer = JSONObject(run.output)
        val controlPlane = analyzer.getJSONObject("agent_face_control_plane")
        assertTrue(controlPlane.getInt("standing_directive_rows") > 0)
        assertTrue(controlPlane.getJSONObject("standing_directive_names").has("always_on_microphone"))
        assertTrue(controlPlane.getJSONObject("standing_directive_names").has("battery_16h"))
        assertTrue(controlPlane.getJSONObject("standing_directive_required_signals").has("accepted_hrv_or_capability_gap"))
        assertTrue(controlPlane.getJSONObject("standing_directive_feedback_keys").has("directive-battery-16h"))
        val executor = analyzer.getJSONObject("agent_executor")
        assertTrue(executor.getInt("standing_directive_rows") > 0)
        assertTrue(executor.getJSONObject("standing_directive_names").has("drive_control_plane_integrity"))
        assertTrue(executor.getJSONObject("standing_directive_feedback_keys").has("directive-drive-control-plane-integrity"))
        val feedback = analyzer.getJSONObject("priority_feedback")
        assertEquals(3, feedback.getInt("events_with_priority_freshness"))
        assertEquals(3, feedback.getInt("events_with_priority_decay"))
        assertEquals(3, feedback.getJSONObject("priority_fresh_for_ms").getInt("count"))
        assertEquals(3, feedback.getJSONObject("priority_decay_per_hour").getInt("count"))
        assertEquals(600_000.0, feedback.getJSONObject("priority_fresh_for_ms").getDouble("average"), 0.001)
        assertEquals(3, feedback.getInt("feedback_key_summary_count"))
        val summaries = feedback.getJSONArray("feedback_key_summaries")
        val dynamicSummary = feedbackSummary(summaries, "urgent-weather-tie")
        assertEquals(1, dynamicSummary.getJSONObject("target_outcomes").getInt("dynamic_context:selected"))
        assertEquals(0.0, dynamicSummary.getJSONObject("priority_margin").getDouble("average"), 0.001)
        assertEquals(600_000.0, dynamicSummary.getJSONObject("priority_fresh_for_ms").getDouble("average"), 0.001)
        assertEquals("heart_rate_high", dynamicSummary.getJSONObject("latest_event").getString("competing_mode"))
        val rootSummary = feedbackSummary(summaries, "urgent-root-tie")
        assertEquals(1, rootSummary.getJSONObject("target_outcomes").getInt("root:selected_drive"))
        assertEquals(0.0, rootSummary.getJSONObject("priority_margin").getDouble("average"), 0.001)
        assertEquals("heart_rate_high", rootSummary.getJSONObject("latest_event").getString("competing_mode"))
        val dynamicRootSummary = feedbackSummary(summaries, "urgent-weather-tie-root")
        assertEquals(1, dynamicRootSummary.getJSONObject("target_outcomes").getInt("root:not_evaluated"))
        assertEquals(90.0, dynamicRootSummary.getJSONObject("effective_priority").getDouble("average"), 0.001)
    }

    @Test
    fun agentFacePayloadHelperPrintsWatch5ProtectedPrioritySmokePayload() {
        val helperRun = runAgentFacePayloadHelper(
            "--print-watch5-protected-priority-smoke",
            "--smoke-updated-at-ms",
            "1000000"
        )

        assertEquals(helperRun.output, 0, helperRun.exitCode)
        val payloadJson = JSONObject(helperRun.output)
        val payload = AgentFacePayload.fromJson(helperRun.output)
        val nowMs = 1_030_000L
        val protectedStressStatus = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                passiveHeartRateAvailable = true,
                heartRateBpm = 78.0,
                heartRateAtMs = nowMs - 1_000L,
                heartRateSource = "health_services_passive",
                heartRateBaselineBpm = 70.0,
                heartRateBaselineSamples = 8,
                heartRateSampleQuality = "accepted"
            ),
            hrvFields = StatusHrvFields(
                hrvAvailable = true,
                hrvRmssdMs = 18.0,
                hrvAtMs = nowMs - 1_000L,
                hrvSource = "samsung_health_sensor",
                hrvQuality = 0.91,
                hrvSampleQuality = "accepted",
                hrvBaselineRmssdMs = 54.0,
                hrvBaselineSamples = 8
            ),
            stressFields = StatusStressFields(
                stressScore = 76,
                stressLevel = "high",
                stressConfidence = 0.64,
                stressDisplayable = true,
                stressAtMs = nowMs - 1_000L,
                stressCalculatedAtMs = nowMs - 1_000L,
                stressDrivers = listOf("hrv_below_baseline_67pct", "stress_signals_mixed_hrv_high"),
                stressHeartRateScore = 36.0,
                stressHrvScore = 92.0,
                stressSignalAlignment = "mixed_hrv_high",
                stressSignalConfidenceAdjustment = -0.08
            )
        )

        val decision = WatchFaceDecisionSelector.select(protectedStressStatus, payload, nowMs)
        val event = DynamicFaceEvent.toJson(
            state = decision.dynamicCandidate,
            status = protectedStressStatus,
            payload = payload,
            nowMs = nowMs,
            triggerEvent = "watch5-protected-priority-smoke",
            presentation = decision.presentation,
            competingDynamicState = decision.competingDynamicCandidate
        )

        assertEquals(1_000_000L, payloadJson.getLong("updated_at_ms"))
        assertEquals("100", payload.priority)
        assertEquals("watch5-priority-smoke-root-protected", payload.feedbackKey)
        assertEquals("priority_protected_smoke", payload.dynamicContext!!.mode)
        assertEquals(100, payload.dynamicContext!!.priority)
        assertEquals(
            "watch5-priority-smoke-dynamic-protected",
            payload.dynamicContext!!.feedbackKey
        )
        val protectedLines = WatchFaceCenterText.lines(decision.presentation)
        assertEquals(4, protectedLines.size)
        assertEquals("AGENT", protectedLines.first())
        assertTrue(protectedLines.any { it.contains("Stress audit only") })
        assertTrue(protectedLines.any { it.contains("Safety still wins") })
        assertEquals("stress_mixed_hrv_high", decision.localDynamicCandidate!!.mode)
        assertEquals("agent_priority_protected_smoke", decision.selectedDynamicFace!!.mode)
        assertEquals("stress_mixed_hrv_high", decision.competingDynamicCandidate!!.mode)
        assertEquals("selected", event.getString("agent_face_dynamic_context_selection_outcome"))
        assertEquals("selected", event.getString("agent_face_dynamic_context_selection_reason"))
        assertEquals(-17, event.getInt("agent_face_dynamic_context_priority_margin"))
        assertFalse(event.getBoolean("agent_face_dynamic_context_competing_protected"))

        val feedbackEvents = event.getJSONArray("agent_face_priority_feedback_events")
        val rootFeedback = feedbackEvent(feedbackEvents, "root")
        val dynamicFeedback = feedbackEvent(feedbackEvents, "dynamic_context")
        assertEquals("not_evaluated", rootFeedback.getString("outcome"))
        assertEquals("selected", dynamicFeedback.getString("outcome"))
        assertEquals("selected", dynamicFeedback.getString("reason"))
        assertEquals("stress_mixed_hrv_high", dynamicFeedback.getString("competing_mode"))
        assertEquals(83, dynamicFeedback.getInt("competing_priority"))
        assertFalse(dynamicFeedback.getBoolean("competing_protected"))
    }

    @Test
    fun agentFacePayloadHelperOutputParsesAndArbitratesOnWatchPriorityScale() {
        val helperRun = runAgentFacePayloadHelper(
            "--headline",
            "Bring umbrella",
            "--message",
            "Rain starts near the commute.",
            "--mode",
            "weather",
            "--priority",
            "80",
            "--priority-reason",
            "Weather overlaps commute",
            "--feedback-key",
            "helper-root-weather-80",
            "--priority-fresh-for-ms",
            "7200000",
            "--priority-decay-per-hour",
            "6",
            "--watchface-line",
            "Bring umbrella",
            "--watchface-line",
            "Rain starts soon",
            "--watchface-line",
            "Take shell",
            "--watchface-line",
            "Leave before 07:40",
            "--dynamic-mode",
            "weather",
            "--dynamic-large-text",
            "RAIN",
            "--dynamic-headline",
            "Rain by commute",
            "--dynamic-message",
            "Take umbrella before leaving.",
            "--dynamic-priority",
            "80",
            "--dynamic-priority-reason",
            "Weather overlaps commute",
            "--dynamic-feedback-key",
            "helper-dynamic-weather-80",
            "--dynamic-evidence",
            "Rain starts near departure",
            "--dynamic-watchface-line",
            "RAIN",
            "--dynamic-watchface-line",
            "Rain by commute",
            "--dynamic-watchface-line",
            "Take umbrella",
            "--dynamic-watchface-line",
            "Leave before 07:40"
        )

        assertEquals(helperRun.output, 0, helperRun.exitCode)
        val payload = AgentFacePayload.fromJson(helperRun.output)
        val nowMs = payload.updatedAtMs!! + 30_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                passiveHeartRateAvailable = true,
                heartRateBpm = 101.0,
                heartRateAtMs = nowMs - 1_000L,
                heartRateSource = "health_services_passive",
                heartRateSampleQuality = "accepted"
            )
        )

        val decision = WatchFaceDecisionSelector.select(status, payload, nowMs)
        val event = DynamicFaceEvent.toJson(
            state = decision.selectedDynamicFace,
            status = status,
            payload = payload,
            nowMs = nowMs,
            triggerEvent = "helper-priority-roundtrip",
            presentation = decision.presentation,
            competingDynamicState = decision.competingDynamicCandidate
        )

        assertEquals("80", payload.priority)
        assertEquals("Weather overlaps commute", payload.priorityReason)
        assertEquals("helper-root-weather-80", payload.feedbackKey)
        assertEquals("weather", payload.dynamicContext!!.mode)
        assertEquals(80, payload.dynamicContext!!.priority)
        assertEquals("Weather overlaps commute", payload.dynamicContext!!.priorityReason)
        assertEquals("helper-dynamic-weather-80", payload.dynamicContext!!.feedbackKey)
        assertEquals("heart_rate_attention", decision.localDynamicCandidate!!.mode)
        assertEquals(64, decision.localDynamicCandidate!!.priority)
        assertEquals("agent_weather", decision.selectedDynamicFace!!.mode)
        assertEquals("agent_weather", decision.presentation.mode)
        assertEquals(
            listOf("RAIN", "Rain by commute", "Take umbrella", "Leave before 07:40"),
            WatchFaceCenterText.lines(decision.presentation)
        )
        assertEquals("selected", event.getString("agent_face_dynamic_context_selection_outcome"))
        assertEquals(80, event.getInt("agent_face_dynamic_context_effective_priority"))
        assertEquals("Weather overlaps commute", event.getString("agent_face_dynamic_context_priority_reason"))
        assertEquals("helper-dynamic-weather-80", event.getString("agent_face_dynamic_context_feedback_key"))
        assertEquals("helper-root-weather-80", event.getString("agent_face_feedback_key"))
        assertEquals("heart_rate_attention", event.getString("agent_face_dynamic_context_competing_mode"))
        assertEquals(64, event.getInt("agent_face_dynamic_context_competing_priority"))
        assertEquals(-16, event.getInt("agent_face_dynamic_context_priority_margin"))
    }

    @Test
    fun agentFacePayloadHelperFingerprintMatchesWatchSlashEscaping() {
        val slashPayload = File.createTempFile("agent-face-slash-fingerprint", ".json").apply {
            writeText(
                """
                {
                  "updated_at_ms": 1779000000000,
                  "headline": "Slash check",
                  "message": "Collect body/battery/movement evidence.",
                  "mode": "audit",
                  "priority": 80,
                  "priority_reason": "Verify body/battery/movement fingerprint parity.",
                  "feedback_key": "slash-fingerprint-check",
                  "watchface_lines": [
                    "Slash check",
                    "Body battery movement",
                    "Fingerprint parity"
                  ]
                }
                """.trimIndent()
            )
            deleteOnExit()
        }

        val helperRun = runAgentFacePayloadHelper("--file", slashPayload.absolutePath)

        assertEquals(helperRun.output, 0, helperRun.exitCode)
        val payload = AgentFacePayload.fromJson(helperRun.output)
        assertEquals("Collect body/battery/movement evidence.", payload.message)
        assertTrue(payload.payloadFingerprintVerified)
        assertEquals(payload.payloadFingerprint, payload.computedPayloadFingerprint)
    }

    @Test
    fun agentFacePayloadHelperOutputDecaysAndYieldsToFreshLocalSignals() {
        val helperRun = runAgentFacePayloadHelper(
            "--headline",
            "Bring umbrella",
            "--message",
            "Rain starts near the commute.",
            "--mode",
            "weather",
            "--watchface-line",
            "Bring umbrella",
            "--watchface-line",
            "Rain starts soon",
            "--watchface-line",
            "Take shell",
            "--dynamic-mode",
            "weather",
            "--dynamic-large-text",
            "RAIN",
            "--dynamic-headline",
            "Rain by commute",
            "--dynamic-message",
            "Take umbrella before leaving.",
            "--dynamic-priority",
            "80",
            "--dynamic-priority-fresh-for-ms",
            "300000",
            "--dynamic-priority-decay-per-hour",
            "60",
            "--dynamic-priority-reason",
            "Weather model aged quickly",
            "--dynamic-feedback-key",
            "helper-weather-aged",
            "--dynamic-watchface-line",
            "RAIN",
            "--dynamic-watchface-line",
            "Rain by commute",
            "--dynamic-watchface-line",
            "Take umbrella"
        )

        assertEquals(helperRun.output, 0, helperRun.exitCode)
        val payload = AgentFacePayload.fromJson(helperRun.output)
        val nowMs = payload.updatedAtMs!! + 35 * 60 * 1000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                passiveHeartRateAvailable = true,
                heartRateBpm = 101.0,
                heartRateAtMs = nowMs - 1_000L,
                heartRateSource = "health_services_passive",
                heartRateSampleQuality = "accepted"
            )
        )

        val decision = WatchFaceDecisionSelector.select(status, payload, nowMs)
        val event = DynamicFaceEvent.toJson(
            state = decision.selectedDynamicFace,
            status = status,
            payload = payload,
            nowMs = nowMs,
            triggerEvent = "helper-priority-decay-roundtrip",
            presentation = decision.presentation,
            competingDynamicState = decision.competingDynamicCandidate
        )

        assertEquals("heart_rate_attention", decision.localDynamicCandidate!!.mode)
        assertEquals(64, decision.localDynamicCandidate!!.priority)
        assertEquals("agent_weather", decision.agentDynamicCandidate!!.mode)
        assertEquals(50, decision.agentDynamicCandidate!!.priority)
        assertEquals("agent_weather", decision.selectedDynamicFace!!.mode)
        assertEquals("agent_weather", decision.presentation.mode)
        assertEquals("RAIN", decision.presentation.title)
        assertEquals("heart_rate_attention", decision.competingDynamicCandidate!!.mode)
        assertEquals("agent_weather", event.getString("dynamic_face_mode"))
        assertEquals(50, event.getInt("dynamic_face_priority"))
        assertEquals("heart_rate_attention", event.getString("dynamic_face_competing_mode"))
        assertEquals(64, event.getInt("dynamic_face_competing_priority"))
        assertEquals(14, event.getInt("dynamic_face_competing_priority_margin"))
        assertEquals(80, event.getInt("agent_face_dynamic_context_priority"))
        assertEquals(50, event.getInt("agent_face_dynamic_context_effective_priority"))
        assertEquals(35 * 60 * 1000L, event.getLong("agent_face_dynamic_context_priority_age_ms"))
        assertEquals(300_000L, event.getLong("agent_face_dynamic_context_priority_fresh_for_ms"))
        assertEquals(60.0, event.getDouble("agent_face_dynamic_context_priority_decay_per_hour"), 0.001)
        assertEquals("Weather model aged quickly", event.getString("agent_face_dynamic_context_priority_reason"))
        assertEquals("helper-weather-aged", event.getString("agent_face_dynamic_context_feedback_key"))
        assertEquals("selected", event.getString("agent_face_dynamic_context_selection_reason"))
        assertEquals("selected", event.getString("agent_face_dynamic_context_selection_outcome"))
        assertEquals(14, event.getInt("agent_face_dynamic_context_priority_margin"))
        assertEquals("heart_rate_attention", event.getString("agent_face_dynamic_context_competing_mode"))
        assertEquals(64, event.getInt("agent_face_dynamic_context_competing_priority"))
    }

    @Test
    fun agentFacePayloadHelperRejectsMalformedTimingAndScaleArgs() {
        val negativeFreshness = runAgentFacePayloadHelper("--priority-fresh-for-ms", "-1")

        assertEquals(negativeFreshness.output, 2, negativeFreshness.exitCode)
        assertTrue(negativeFreshness.output.contains("--priority-fresh-for-ms"))
        assertTrue(negativeFreshness.output.contains("must be a non-negative integer"))

        val nonFiniteDecay = runAgentFacePayloadHelper("--dynamic-priority-decay-per-hour", "NaN")

        assertEquals(nonFiniteDecay.output, 2, nonFiniteDecay.exitCode)
        assertTrue(nonFiniteDecay.output.contains("--dynamic-priority-decay-per-hour"))
        assertTrue(nonFiniteDecay.output.contains("must be a finite number"))

        val negativeTimestamp = runAgentFacePayloadHelper("--dynamic-starts-at-ms", "-100")

        assertEquals(negativeTimestamp.output, 2, negativeTimestamp.exitCode)
        assertTrue(negativeTimestamp.output.contains("--dynamic-starts-at-ms"))
        assertTrue(negativeTimestamp.output.contains("must be a non-negative integer"))
    }

    @Test
    fun agentFacePayloadHelperValidatesLoadedPayloadNumericFields() {
        val canonicalPayload = File.createTempFile("agent-face-canonical-numerics", ".json").apply {
            writeText(
                """
                {
                  "updated_at_ms": "1779000000000",
                  "headline": "Bring umbrella",
                  "message": "Rain starts soon",
                  "priority": "Urgent",
                  "priority_fresh_for_ms": "3600000",
                  "priority_decay_per_hour": "6",
                  "watchface_lines": ["Bring umbrella", "Rain starts soon", "Take shell"],
                  "items": [
                    {"text": "Review next step", "due_at_ms": "1779003600000"}
                  ],
                  "dynamic_face": {
                    "mode": "weather",
                    "large_text": "RAIN",
                    "headline": "Rain by commute",
                    "message": "Take umbrella before leaving.",
                    "priority": "120",
                    "priority_fresh_for_ms": "600000",
                    "priority_decay_per_hour": "18",
                    "metric_scale": "1.1",
                    "starts_at_ms": "1779000000000",
                    "expires_at_ms": "1779003600000",
                    "evidence": ["Leave by 07:40"]
                  }
                }
                """.trimIndent()
            )
            deleteOnExit()
        }

        val canonicalRun = runAgentFacePayloadHelper("--file", canonicalPayload.absolutePath)

        assertEquals(canonicalRun.output, 0, canonicalRun.exitCode)
        val canonicalJson = JSONObject(canonicalRun.output)
        assertEquals(1_779_000_000_000L, canonicalJson.getLong("updated_at_ms"))
        assertEquals("urgent", canonicalJson.getString("priority"))
        assertEquals(3_600_000L, canonicalJson.getLong("priority_fresh_for_ms"))
        assertEquals(6.0, canonicalJson.getDouble("priority_decay_per_hour"), 0.001)
        assertEquals(1_779_003_600_000L, canonicalJson.getJSONArray("items").getJSONObject(0).getLong("due_at_ms"))
        val canonicalDynamic = canonicalJson.getJSONObject("dynamic_face")
        assertEquals(100, canonicalDynamic.getInt("priority"))
        assertEquals(600_000L, canonicalDynamic.getLong("priority_fresh_for_ms"))
        assertEquals(18.0, canonicalDynamic.getDouble("priority_decay_per_hour"), 0.001)
        assertEquals(1.1, canonicalDynamic.getDouble("metric_scale"), 0.001)
        assertEquals(1_779_000_000_000L, canonicalDynamic.getLong("starts_at_ms"))
        assertEquals(1_779_003_600_000L, canonicalDynamic.getLong("expires_at_ms"))

        val negativeRootFreshness = File.createTempFile("agent-face-invalid-root-freshness", ".json").apply {
            writeText(
                """
                {
                  "headline": "Focus",
                  "message": "Choose one action",
                  "watchface_lines": ["Focus", "Choose one action", "Review next step"],
                  "priority_fresh_for_ms": -1
                }
                """.trimIndent()
            )
            deleteOnExit()
        }

        val rootRun = runAgentFacePayloadHelper("--file", negativeRootFreshness.absolutePath)

        assertEquals(rootRun.output, 1, rootRun.exitCode)
        assertTrue(rootRun.output.contains("payload.priority_fresh_for_ms must be a non-negative integer"))

        val nonFiniteDynamicMetric = File.createTempFile("agent-face-invalid-dynamic-metric", ".json").apply {
            writeText(
                """
                {
                  "headline": "Bring umbrella",
                  "message": "Rain starts soon",
                  "watchface_lines": ["Bring umbrella", "Rain starts soon", "Take shell"],
                  "dynamic_face": {
                    "mode": "weather",
                    "large_text": "RAIN",
                    "headline": "Rain by commute",
                    "message": "Take umbrella before leaving.",
                    "metric_scale": NaN,
                    "evidence": ["Leave by 07:40"]
                  }
                }
                """.trimIndent()
            )
            deleteOnExit()
        }

        val dynamicRun = runAgentFacePayloadHelper("--file", nonFiniteDynamicMetric.absolutePath)

        assertEquals(dynamicRun.output, 1, dynamicRun.exitCode)
        assertTrue(dynamicRun.output.contains("dynamic_face.metric_scale must be a finite number"))

        val fractionalItemTimestamp = File.createTempFile("agent-face-invalid-item-due", ".json").apply {
            writeText(
                """
                {
                  "headline": "Focus",
                  "message": "Choose one action",
                  "watchface_lines": ["Focus", "Choose one action", "Review next step"],
                  "items": [
                    {"text": "Review next step", "due_at_ms": 123.4}
                  ]
                }
                """.trimIndent()
            )
            deleteOnExit()
        }

        val itemRun = runAgentFacePayloadHelper("--file", fractionalItemTimestamp.absolutePath)

        assertEquals(itemRun.output, 1, itemRun.exitCode)
        assertTrue(itemRun.output.contains("items[0].due_at_ms must be a non-negative integer"))
    }

    @Test
    fun agentFacePayloadHelperRejectsAmbiguousAliases() {
        val ambiguousRootFreshness = File.createTempFile("agent-face-ambiguous-root-freshness", ".json").apply {
            writeText(
                """
                {
                  "headline": "Focus",
                  "message": "Choose one action",
                  "watchface_lines": ["Focus", "Choose one action", "Review next step"],
                  "priority_fresh_for_ms": 60000,
                  "priorityFreshForMs": 120000
                }
                """.trimIndent()
            )
            deleteOnExit()
        }

        val rootRun = runAgentFacePayloadHelper("--file", ambiguousRootFreshness.absolutePath)

        assertEquals(rootRun.output, 1, rootRun.exitCode)
        assertTrue(rootRun.output.contains("payload must use only one of priority_fresh_for_ms, priorityFreshForMs"))
        assertTrue(rootRun.output.contains("found priority_fresh_for_ms, priorityFreshForMs"))

        val ambiguousDynamicStart = File.createTempFile("agent-face-ambiguous-dynamic-start", ".json").apply {
            writeText(
                """
                {
                  "headline": "Bring umbrella",
                  "message": "Rain starts soon",
                  "watchface_lines": ["Bring umbrella", "Rain starts soon", "Take shell"],
                  "dynamicFace": {
                    "mode": "weather",
                    "largeText": "RAIN",
                    "headline": "Rain by commute",
                    "message": "Take umbrella before leaving.",
                    "starts_at_ms": 1779000000000,
                    "startsAtMs": 1779000600000,
                    "evidence": ["Leave by 07:40"]
                  }
                }
                """.trimIndent()
            )
            deleteOnExit()
        }

        val dynamicRun = runAgentFacePayloadHelper("--file", ambiguousDynamicStart.absolutePath)

        assertEquals(dynamicRun.output, 1, dynamicRun.exitCode)
        assertTrue(dynamicRun.output.contains("dynamic_face must use only one of starts_at_ms, startsAtMs"))
        assertTrue(dynamicRun.output.contains("found starts_at_ms, startsAtMs"))

        val ambiguousItemDue = File.createTempFile("agent-face-ambiguous-item-due", ".json").apply {
            writeText(
                """
                {
                  "headline": "Focus",
                  "message": "Choose one action",
                  "watchface_lines": ["Focus", "Choose one action", "Review next step"],
                  "items": [
                    {"text": "Review next step", "due_at_ms": 1779000000000, "dueAtMs": 1779003600000}
                  ]
                }
                """.trimIndent()
            )
            deleteOnExit()
        }

        val itemRun = runAgentFacePayloadHelper("--file", ambiguousItemDue.absolutePath)

        assertEquals(itemRun.output, 1, itemRun.exitCode)
        assertTrue(itemRun.output.contains("items[0] must use only one of due_at_ms, dueAtMs"))
        assertTrue(itemRun.output.contains("found due_at_ms, dueAtMs"))
    }

    @Test
    fun agentFacePayloadHelperValidatesLoadedPayloadStructure() {
        val arrayPayload = File.createTempFile("agent-face-array-payload", ".json").apply {
            writeText("""[]""")
            deleteOnExit()
        }

        val arrayRun = runAgentFacePayloadHelper("--file", arrayPayload.absolutePath)

        assertEquals(arrayRun.output, 1, arrayRun.exitCode)
        assertTrue(arrayRun.output.contains("must be a JSON object"))

        val malformedDynamic = File.createTempFile("agent-face-malformed-dynamic", ".json").apply {
            writeText(
                """
                {
                  "headline": "Focus",
                  "message": "Choose one action",
                  "watchface_lines": ["Focus", "Choose one action", "Review next step"],
                  "dynamic_face": "weather"
                }
                """.trimIndent()
            )
            deleteOnExit()
        }

        val dynamicRun = runAgentFacePayloadHelper("--file", malformedDynamic.absolutePath)

        assertEquals(dynamicRun.output, 1, dynamicRun.exitCode)
        assertTrue(dynamicRun.output.contains("payload.dynamic_face must be a JSON object"))

        val malformedItems = File.createTempFile("agent-face-malformed-items", ".json").apply {
            writeText(
                """
                {
                  "headline": "Focus",
                  "message": "Choose one action",
                  "watchface_lines": ["Focus", "Choose one action", "Review next step"],
                  "items": {"text": "Review next step"}
                }
                """.trimIndent()
            )
            deleteOnExit()
        }

        val itemsRun = runAgentFacePayloadHelper("--file", malformedItems.absolutePath)

        assertEquals(itemsRun.output, 1, itemsRun.exitCode)
        assertTrue(itemsRun.output.contains("payload.items must be a JSON array"))

        val blankItem = File.createTempFile("agent-face-blank-item", ".json").apply {
            writeText(
                """
                {
                  "headline": "Focus",
                  "message": "Choose one action",
                  "watchface_lines": ["Focus", "Choose one action", "Review next step"],
                  "items": ["   "]
                }
                """.trimIndent()
            )
            deleteOnExit()
        }

        val blankItemRun = runAgentFacePayloadHelper("--file", blankItem.absolutePath)

        assertEquals(blankItemRun.output, 1, blankItemRun.exitCode)
        assertTrue(blankItemRun.output.contains("items[0] string must not be blank"))

        fun assertInvalidLoadedPayload(name: String, raw: String, expectedMessage: String) {
            val file = File.createTempFile(name, ".json").apply {
                writeText(raw.trimIndent())
                deleteOnExit()
            }
            val run = runAgentFacePayloadHelper("--file", file.absolutePath)

            assertEquals(run.output, 1, run.exitCode)
            assertTrue(run.output, run.output.contains(expectedMessage))
        }

        assertInvalidLoadedPayload(
            "agent-face-malformed-root-lines",
            """
            {
              "headline": "Focus",
              "message": "Choose one action",
              "watchface_lines": [123]
            }
            """,
            "payload.watchface_lines[0] must be a string or JSON object"
        )
        assertInvalidLoadedPayload(
            "agent-face-malformed-nested-lines",
            """
            {
              "headline": "Focus",
              "message": "Choose one action",
              "watchface": {
                "lines": {"text": "Focus"}
              }
            }
            """,
            "payload.watchface.lines must be a string or JSON array"
        )
        assertInvalidLoadedPayload(
            "agent-face-malformed-dynamic-lines",
            """
            {
              "headline": "Bring umbrella",
              "message": "Rain starts soon",
              "watchface_lines": ["Bring umbrella", "Rain starts soon", "Take shell"],
              "dynamic_face": {
                "mode": "weather",
                "watchface_lines": [{"kind": "note"}]
              }
            }
            """,
            "dynamic_face.watchface_lines[0].text must not be blank"
        )
        assertInvalidLoadedPayload(
            "agent-face-malformed-evidence",
            """
            {
              "headline": "Bring umbrella",
              "message": "Rain starts soon",
              "watchface_lines": ["Bring umbrella", "Rain starts soon", "Take shell"],
              "dynamic_face": {
                "mode": "weather",
                "evidence": [123]
              }
            }
            """,
            "dynamic_face.evidence[0] must be a string or JSON object"
        )

        val canonicalTakeover = File.createTempFile("agent-face-canonical-takeover", ".json").apply {
            writeText(
                """
                {
                  "headline": "Bring umbrella",
                  "message": "Rain starts soon",
                  "watchface_lines": ["Bring umbrella", "Rain starts soon", "Take shell"],
                  "dynamic_face": {
                    "mode": "weather",
                    "large_text": "RAIN",
                    "headline": "Rain by commute",
                    "message": "Take umbrella before leaving.",
                    "takeover": "false",
                    "minimal": "yes",
                    "evidence": ["Leave by 07:40"]
                  }
                }
                """.trimIndent()
            )
            deleteOnExit()
        }

        val takeoverRun = runAgentFacePayloadHelper("--file", canonicalTakeover.absolutePath)

        assertEquals(takeoverRun.output, 0, takeoverRun.exitCode)
        assertFalse(JSONObject(takeoverRun.output).getJSONObject("dynamic_face").getBoolean("takeover"))
        assertTrue(JSONObject(takeoverRun.output).getJSONObject("dynamic_face").getBoolean("minimal"))

        val malformedTakeover = File.createTempFile("agent-face-malformed-takeover", ".json").apply {
            writeText(
                """
                {
                  "headline": "Bring umbrella",
                  "message": "Rain starts soon",
                  "watchface_lines": ["Bring umbrella", "Rain starts soon", "Take shell"],
                  "dynamic_face": {
                    "mode": "weather",
                    "large_text": "RAIN",
                    "headline": "Rain by commute",
                    "message": "Take umbrella before leaving.",
                    "takeover": "maybe",
                    "evidence": ["Leave by 07:40"]
                  }
                }
                """.trimIndent()
            )
            deleteOnExit()
        }

        val malformedTakeoverRun = runAgentFacePayloadHelper("--file", malformedTakeover.absolutePath)

        assertEquals(malformedTakeoverRun.output, 1, malformedTakeoverRun.exitCode)
        assertTrue(
            malformedTakeoverRun.output.contains(
                "dynamic_face.takeover must be a boolean or one of true/false/1/0/yes/no/on/off"
            )
        )
    }

    @Test
    fun agentFaceDrivePayloadFailuresRefreshVisibleFallback() {
        val serviceSource = File("src/main/java/ai/etti/clawhark/RecordingService.kt").readText()
        val mainSource = File("src/main/java/ai/etti/clawhark/MainActivity.kt").readText()
        val agentFaceActivitySource = File("src/main/java/ai/etti/clawhark/AgentFaceActivity.kt").readText()
        val complicationSource = File("src/main/java/ai/etti/clawhark/RecordingComplicationService.kt").readText()
        val policySource = File("src/main/java/ai/etti/clawhark/RecorderBatteryLifePolicy.kt").readText()
        val autoSyncFunction = serviceSource.substring(
            serviceSource.indexOf("private fun syncAgentFaceFromDrive"),
            serviceSource.indexOf("private suspend fun syncAgentFaceBackground")
        )
        val autoSyncFailure = autoSyncFunction.substring(autoSyncFunction.indexOf("} catch (e: Exception) {"))
        val manualRefreshFunction = mainSource.substring(
            mainSource.indexOf("private fun refreshAgentFaceFromDrive"),
            mainSource.indexOf("private suspend fun syncAgentFaceBackground")
        )
        val manualRefreshFailure = manualRefreshFunction.substring(
            manualRefreshFunction.indexOf("} catch (e: Exception) {")
        )
        val agentFaceSyncFunction = agentFaceActivitySource.substring(
            agentFaceActivitySource.indexOf("private fun syncFromDrive"),
            agentFaceActivitySource.indexOf("private fun ensureRecordingStarted")
        )
        val agentFaceSyncFailure = agentFaceSyncFunction.substring(
            agentFaceSyncFunction.indexOf("} catch (e: Exception) {")
        )

        assertTrue(autoSyncFailure.contains("AppLog.e(TAG, \"Agent Face auto-sync failed\", e)"))
        assertTrue(autoSyncFailure.contains("requestComplicationRefresh()"))
        assertTrue(autoSyncFailure.contains("writeBridgeStatus(\"agent-face-sync-failed\")"))
        assertTrue(
            autoSyncFailure.indexOf("requestComplicationRefresh()") <
                autoSyncFailure.indexOf("writeBridgeStatus(\"agent-face-sync-failed\")")
        )
        assertTrue(manualRefreshFailure.contains("AppLog.e(TAG, \"Upload button Agent Face refresh failed\", e)"))
        assertTrue(manualRefreshFailure.contains("requestComplicationRefresh()"))
        assertTrue(manualRefreshFunction.contains("updateUI()"))
        assertTrue(agentFaceSyncFailure.contains("AppLog.e(TAG, \"Downloaded invalid agent face payload\", e)"))
        assertTrue(agentFaceSyncFailure.contains("syncText.text = drivePayloadRejectionText(e)"))
        assertTrue(agentFaceActivitySource.contains("\"Drive payload rejected\""))
        assertTrue(agentFaceActivitySource.contains("\"Drive payload rejected: ${'$'}detail\""))
        assertTrue(agentFaceSyncFailure.contains("requestComplicationRefresh()"))
        assertTrue(agentFaceSyncFailure.contains("render(store.read())"))
        assertTrue(
            agentFaceSyncFailure.indexOf("requestComplicationRefresh()") <
                agentFaceSyncFailure.indexOf("render(store.read())")
        )
        assertTrue(policySource.contains("const val AGENT_FACE_BACKGROUND_IMAGES_ENABLED = true"))
        assertTrue(serviceSource.contains("AgentFaceBackgroundImage.syncFromDrive"))
        assertTrue(mainSource.contains("AgentFaceBackgroundImage.syncFromDrive"))
        assertTrue(agentFaceActivitySource.contains("AgentFaceBackgroundImage.syncFromDrive"))
        assertTrue(complicationSource.contains("PhotoImageComplicationData.Builder"))
        val watchface = File("../watchface/src/main/res/raw/watchface.xml").readText()
        assertTrue(watchface.contains("name=\"ClawHarkBackground\""))
        assertTrue(watchface.contains("supportedTypes=\"PHOTO_IMAGE\""))
        assertTrue(watchface.contains("<Image resource=\"[COMPLICATION.PHOTO_IMAGE]\" />"))
    }

    @Test
    fun watch5VerifierUsesTargetSdkForSamsungApi36PermissionChecks() {
        val run = runWatch5VerifierWithFakeAdb(
            """
            #!/usr/bin/env bash
            args="${'$'}*"
            if [[ "${'$'}args" == "devices" ]]; then
              printf 'List of devices attached\nwatch8\tdevice\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"get-state"* ]]; then
              echo device
              exit 0
            fi
            if [[ "${'$'}args" == *"getprop ro.product.manufacturer"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.brand"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.model"* ]]; then echo "Galaxy Watch8"; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.build.version.sdk"* ]]; then echo 36; exit 0; fi
            if [[ "${'$'}args" == *"pm list packages"* ]]; then
              printf 'package:ai.etti.clawhark\npackage:ai.etti.clawhark.face\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys package ai.etti.clawhark"* ]]; then
              printf 'Packages:\n  Package [ai.etti.clawhark] targetSdk=33\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"cmd package check-permission android.permission.BODY_SENSORS ai.etti.clawhark"* ]]; then
              echo denied
              exit 0
            fi
            if [[ "${'$'}args" == *"cmd package check-permission"* ]]; then
              echo granted
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/clawhark_status.json"* ]]; then
              cat <<'JSON'
            {"recorder_enabled":true,"recording":true,"audio_record_active":true,"mic_hardware_active":true,"mic_silenced_by_system":false,"watchface_package_installed":true,"watchface_version_aligned":true}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/health_latest.json"* ]]; then
              cat <<'JSON'
            {"watch_model":"Galaxy Watch8","heart_rate_presentation_visible_text":"HR 72","samsung_health_sensor_sdk_available":true,"samsung_heart_rate_ibi_supported":true,"samsung_heart_rate_tracker_started":true,"samsung_health_sensor_started_tracker_types":["HEART_RATE_CONTINUOUS"],"samsung_health_sensor_tracker_start_errors":[],"samsung_health_platform_connected":true,${watch5HeartRateContinuousStreamJsonFields()}}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys audio"* ]]; then
              printf 'source client=MIC pack:ai.etti.clawhark\n  silenced:false\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"exec-out screencap -p"* ]]; then
              printf 'PNG'
              exit 0
            fi
            echo "unexpected adb call: ${'$'}args" >&2
            exit 7
            """.trimIndent(),
            "--serial",
            "watch8",
            "--allow-missing-samsung-aar"
        )

        assertEquals(run.output, 1, run.exitCode)
        assertTrue(run.output, run.output.contains("OK   app targetSdk: 33"))
        assertTrue(run.output, run.output.contains("FAIL BODY_SENSORS not granted"))
        assertTrue(run.output, run.output.contains("Health Services targetSdk<36 path uses BODY_SENSORS"))
        assertTrue(run.output, run.output.contains("Samsung Health Sensor targetSdk<36 trackers use BODY_SENSORS"))
        assertFalse(run.output, run.output.contains("Samsung READ_ADDITIONAL_HEALTH_DATA not granted"))
        assertTrue(run.output.contains("summary: 1 failure(s)"))
    }

    @Test
    fun watch5VerifierAcceptsSamsungIbiDiagnosticsOnlyBatteryPolicy() {
        val run = runWatch5VerifierWithFakeAdb(
            """
            #!/usr/bin/env bash
            args="${'$'}*"
            if [[ "${'$'}args" == "devices" ]]; then
              printf 'List of devices attached\nwatch5\tdevice\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"get-state"* ]]; then
              echo device
              exit 0
            fi
            if [[ "${'$'}args" == *"getprop ro.product.manufacturer"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.brand"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.model"* ]]; then echo "Galaxy Watch5 Pro"; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.build.version.sdk"* ]]; then echo 35; exit 0; fi
            if [[ "${'$'}args" == *"pm list packages"* ]]; then
              printf 'package:ai.etti.clawhark\npackage:ai.etti.clawhark.face\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys package ai.etti.clawhark"* ]]; then
              printf 'Packages:\n  Package [ai.etti.clawhark] targetSdk=33\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"cmd package check-permission"* ]]; then
              echo granted
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/clawhark_status.json"* ]]; then
              cat <<'JSON'
            {"recorder_enabled":true,"recording":true,"audio_record_active":true,"mic_hardware_active":true,"mic_silenced_by_system":false,"watchface_package_installed":true,"watchface_version_aligned":true}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/health_latest.json"* ]]; then
              cat <<'JSON'
            {"watch_model":"Galaxy Watch5 Pro","heart_rate_presentation_visible_text":"HR 72","samsung_health_sensor_sdk_available":true,"app_target_sdk_int":33,"samsung_health_sensor_core_permissions":["android.permission.BODY_SENSORS"],"samsung_health_sensor_advanced_permissions":[],"samsung_health_sensor_missing_core_permissions":[],"samsung_health_sensor_missing_advanced_permissions":[],"samsung_heart_rate_ibi_supported":true,"samsung_heart_rate_tracker_started":false,"samsung_health_sensor_started_tracker_types":[],"samsung_health_sensor_tracker_start_errors":["continuous trackers disabled by 16h battery policy"],"samsung_health_platform_connected":true}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys audio"* ]]; then
              printf 'source client=MIC pack:ai.etti.clawhark\n  silenced:false\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"exec-out screencap -p"* ]]; then
              printf 'PNG'
              exit 0
            fi
            echo "unexpected adb call: ${'$'}args" >&2
            exit 7
            """.trimIndent(),
            "--serial",
            "watch5",
            "--allow-missing-samsung-aar"
        )

        assertEquals(run.output, 0, run.exitCode)
        assertTrue(
            run.output,
            run.output.contains("OK   Samsung HEART_RATE_CONTINUOUS intentionally disabled by 16h battery policy")
        )
        assertFalse(
            run.output,
            run.output.contains("Samsung IBI is supported but samsung_heart_rate_tracker_started is not true")
        )
        assertTrue(run.output.contains("summary: 0 failure(s)"))
    }

    @Test
    fun watch5VerifierFailsDiagnosticsOnlyWhenHrvRuntimeRequired() {
        val run = runWatch5VerifierWithFakeAdb(
            """
            #!/usr/bin/env bash
            args="${'$'}*"
            if [[ "${'$'}args" == "devices" ]]; then
              printf 'List of devices attached\nwatch5\tdevice\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"get-state"* ]]; then
              echo device
              exit 0
            fi
            if [[ "${'$'}args" == *"getprop ro.product.manufacturer"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.brand"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.model"* ]]; then echo "Galaxy Watch5 Pro"; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.build.version.sdk"* ]]; then echo 35; exit 0; fi
            if [[ "${'$'}args" == *"pm list packages"* ]]; then
              printf 'package:ai.etti.clawhark\npackage:ai.etti.clawhark.face\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys package ai.etti.clawhark"* ]]; then
              printf 'Packages:\n  Package [ai.etti.clawhark] targetSdk=33\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"cmd package check-permission"* ]]; then
              echo granted
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/clawhark_status.json"* ]]; then
              cat <<'JSON'
            {"recorder_enabled":true,"recording":true,"audio_record_active":true,"mic_hardware_active":true,"mic_silenced_by_system":false,"watchface_package_installed":true,"watchface_version_aligned":true}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/health_latest.json"* ]]; then
              cat <<'JSON'
            {"watch_model":"Galaxy Watch5 Pro","heart_rate_presentation_visible_text":"HR 72","samsung_health_sensor_sdk_available":true,"app_target_sdk_int":33,"samsung_health_sensor_core_permissions":["android.permission.BODY_SENSORS"],"samsung_health_sensor_advanced_permissions":[],"samsung_health_sensor_missing_core_permissions":[],"samsung_health_sensor_missing_advanced_permissions":[],"samsung_heart_rate_ibi_supported":true,"samsung_heart_rate_tracker_started":false,"samsung_health_sensor_started_tracker_types":[],"samsung_health_sensor_tracker_start_errors":["continuous trackers disabled by 16h battery policy"],"samsung_health_platform_connected":true}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys audio"* ]]; then
              printf 'source client=MIC pack:ai.etti.clawhark\n  silenced:false\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"exec-out screencap -p"* ]]; then
              printf 'PNG'
              exit 0
            fi
            echo "unexpected adb call: ${'$'}args" >&2
            exit 7
            """.trimIndent(),
            "--serial",
            "watch5",
            "--require-device",
            "--require-hrv-runtime",
            "--allow-missing-samsung-aar"
        )

        assertEquals(run.output, 1, run.exitCode)
        assertTrue(
            run.output,
            run.output.contains(
                "FAIL Samsung HEART_RATE_CONTINUOUS is required for Watch5 HRV " +
                    "but samsung_heart_rate_tracker_started is not true"
            )
        )
        assertTrue(
            run.output,
            run.output.contains(
                "FAIL health latest missing required Samsung HEART_RATE_CONTINUOUS tracker start for HRV"
            )
        )
        assertFalse(
            run.output,
            run.output.contains("OK   Samsung HEART_RATE_CONTINUOUS intentionally disabled by 16h battery policy")
        )
    }

    @Test
    fun watch5VerifierAuditsRootPriorityRuntimeFieldsWhenDrivePriorityIsPresent() {
        val rootPriorityJson = listOf(
            """"agent_face_decision_signature":"sig-root-80"""",
            """"agent_face_decision_signature_version":1""",
            """"agent_face_feedback_key":"root-weather-80"""",
            """"agent_face_priority_base":80""",
            """"agent_face_effective_priority":80""",
            """"agent_face_priority_fresh_for_ms":600000""",
            """"agent_face_priority_decay_per_hour":12.0""",
            """"agent_face_priority_selection_candidate":false""",
            """"agent_face_priority_selection_selected":true""",
            """"agent_face_priority_selection_reason":"selected_drive"""",
            """"agent_face_priority_selection_outcome":"selected_drive"""",
            """"agent_face_priority_selection_visible_line_count":4""",
            """"agent_face_priority_selection_min_visible_lines":3""",
            """"agent_face_priority_min_takeover_priority":25""",
            """"agent_face_priority_feedback_schema_version":1""",
            """"agent_face_priority_feedback_events":[{"target":"root","feedback_key":"root-weather-80","feedback_key_source":"companion","feedback_key_generated":false,"outcome":"selected_drive","reason":"selected_drive","decision_signature":"sig-root-80","decision_signature_version":1,"effective_priority":80,"base_priority":80,"mode":"agent_drive","priority_fresh_for_ms":600000,"priority_decay_per_hour":12.0,"selected":true,"candidate":false,"visible_line_count":4,"min_visible_lines":3,"min_takeover_priority":25}]"""
        ).joinToString(",")
        val run = runWatch5VerifierWithFakeAdb(
            """
            #!/usr/bin/env bash
            args="${'$'}*"
            if [[ "${'$'}args" == "devices" ]]; then
              printf 'List of devices attached\nwatch5\tdevice\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"get-state"* ]]; then
              echo device
              exit 0
            fi
            if [[ "${'$'}args" == *"getprop ro.product.manufacturer"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.brand"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.model"* ]]; then echo "Galaxy Watch5 Pro"; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.build.version.sdk"* ]]; then echo 35; exit 0; fi
            if [[ "${'$'}args" == *"pm list packages"* ]]; then
              printf 'package:ai.etti.clawhark\npackage:ai.etti.clawhark.face\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys wallpaper"* ]]; then
              printf 'mWallpaperComponent=ComponentInfo{ai.etti.clawhark.face/com.google.android.wearable.watchface.WatchFaceService}\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys package ai.etti.clawhark"* ]]; then
              printf 'Packages:\n  Package [ai.etti.clawhark] targetSdk=33\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"cmd package check-permission"* ]]; then
              echo granted
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/clawhark_status.json"* ]]; then
              cat <<'JSON'
            ${watch5BridgeStatusJson(rootPriorityJson)}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/health_latest.json"* ]]; then
              cat <<'JSON'
            {"watch_model":"Galaxy Watch5 Pro","heart_rate_presentation_visible_text":"HR 72","samsung_health_sensor_sdk_available":true,"app_target_sdk_int":33,"samsung_health_sensor_core_permissions":["android.permission.BODY_SENSORS"],"samsung_health_sensor_advanced_permissions":[],"samsung_health_sensor_missing_core_permissions":[],"samsung_health_sensor_missing_advanced_permissions":[],"samsung_heart_rate_ibi_supported":true,"samsung_heart_rate_tracker_started":false,"samsung_health_sensor_started_tracker_types":[],"samsung_health_sensor_tracker_start_errors":["continuous trackers disabled by 16h battery policy"],"samsung_health_platform_connected":true,$rootPriorityJson}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys audio"* ]]; then
              printf 'source client=MIC pack:ai.etti.clawhark\n  silenced:false\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"exec-out screencap -p"* ]]; then
              printf '\211PNG\r\n\032\n'
              exit 0
            fi
            echo "unexpected adb call: ${'$'}args" >&2
            exit 7
            """.trimIndent(),
            "--serial",
            "watch5",
            "--allow-missing-samsung-aar"
        )

        assertEquals(run.output, 0, run.exitCode)
        assertTrue(run.output, run.output.contains("OK   bridge status includes Agent Face root-priority decision audit"))
        assertTrue(run.output, run.output.contains("OK   health latest includes Agent Face root-priority decision audit"))
        assertTrue(run.output, run.output.contains("OK   bridge status includes Agent Face priority feedback event audit"))
        assertTrue(run.output, run.output.contains("OK   health latest includes Agent Face priority feedback event audit"))
        assertFalse(run.output, run.output.contains("root priority audit missing"))
        assertFalse(run.output, run.output.contains("priority feedback audit missing"))
    }

    @Test
    fun watch5VerifierFailsStrictRuntimeWhenDecisionSignatureLacksFeedbackEvents() {
        val rootPriorityWithoutFeedbackEventsJson = listOf(
            """"agent_face_decision_signature":"sig-root-80"""",
            """"agent_face_decision_signature_version":1""",
            """"agent_face_priority_base":80""",
            """"agent_face_effective_priority":80""",
            """"agent_face_priority_selection_candidate":true""",
            """"agent_face_priority_selection_selected":true""",
            """"agent_face_priority_selection_reason":"selected_drive"""",
            """"agent_face_priority_selection_outcome":"selected_drive"""",
            """"agent_face_priority_selection_visible_line_count":4""",
            """"agent_face_priority_selection_min_visible_lines":3""",
            """"agent_face_priority_min_takeover_priority":25"""
        ).joinToString(",")
        val run = runWatch5VerifierWithFakeAdbWithPackagedSamsungAar(
            """
            #!/usr/bin/env bash
            args="${'$'}*"
            if [[ "${'$'}args" == "devices" ]]; then
              printf 'List of devices attached\nwatch5\tdevice\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"get-state"* ]]; then
              echo device
              exit 0
            fi
            if [[ "${'$'}args" == *"getprop ro.product.manufacturer"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.brand"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.model"* ]]; then echo "Galaxy Watch5 Pro"; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.build.version.sdk"* ]]; then echo 35; exit 0; fi
            if [[ "${'$'}args" == *"pm list packages"* ]]; then
              printf 'package:ai.etti.clawhark\npackage:ai.etti.clawhark.face\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys wallpaper"* ]]; then
              printf 'mWallpaperComponent=ComponentInfo{ai.etti.clawhark.face/com.google.android.wearable.watchface.WatchFaceService}\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys package ai.etti.clawhark"* ]]; then
              printf 'Packages:\n  Package [ai.etti.clawhark] targetSdk=33\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"cmd package check-permission"* ]]; then
              echo granted
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/clawhark_status.json"* ]]; then
              cat <<'JSON'
            ${watch5BridgeStatusJson(rootPriorityWithoutFeedbackEventsJson)}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/health_latest.json"* ]]; then
              cat <<'JSON'
            {"watch_model":"Galaxy Watch5 Pro","heart_rate_presentation_visible_text":"HR 72","samsung_health_sensor_sdk_available":true,"app_target_sdk_int":33,"samsung_health_sensor_core_permissions":["android.permission.BODY_SENSORS"],"samsung_health_sensor_advanced_permissions":[],"samsung_health_sensor_missing_core_permissions":[],"samsung_health_sensor_missing_advanced_permissions":[],"samsung_heart_rate_ibi_supported":true,"samsung_heart_rate_tracker_started":false,"samsung_health_sensor_started_tracker_types":[],"samsung_health_sensor_tracker_start_errors":["continuous trackers disabled by 16h battery policy"],"samsung_health_platform_connected":true}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys audio"* ]]; then
              printf 'source client=MIC pack:ai.etti.clawhark\n  silenced:false\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"exec-out screencap -p"* ]]; then
              printf '\211PNG\r\n\032\n'
              exit 0
            fi
            echo "unexpected adb call: ${'$'}args" >&2
            exit 7
            """.trimIndent(),
            "--serial",
            "watch5",
            "--require-device"
        )

        assertEquals(run.output, 1, run.exitCode)
        assertTrue(
            run.output,
            run.output.contains(
                "FAIL bridge status priority feedback audit missing agent_face_priority_feedback_schema_version"
            )
        )
        assertTrue(
            run.output,
            run.output.contains(
                "FAIL bridge status priority feedback audit missing agent_face_priority_feedback_events"
            )
        )
    }

    @Test
    fun watch5VerifierFailsStrictRuntimeWhenPriorityFeedbackEventsAreMalformed() {
        val malformedPriorityFeedbackJson = listOf(
            """"agent_face_decision_signature":"sig-root-80"""",
            """"agent_face_decision_signature_version":2""",
            """"agent_face_feedback_key":"root-weather-80"""",
            """"agent_face_priority_base":80""",
            """"agent_face_effective_priority":80""",
            """"agent_face_priority_selection_candidate":true""",
            """"agent_face_priority_selection_selected":true""",
            """"agent_face_priority_selection_reason":"selected_drive"""",
            """"agent_face_priority_selection_outcome":"selected_drive"""",
            """"agent_face_priority_selection_visible_line_count":4""",
            """"agent_face_priority_selection_min_visible_lines":3""",
            """"agent_face_priority_min_takeover_priority":25""",
            """"agent_face_priority_feedback_schema_version":2""",
            """"agent_face_priority_feedback_events":[{"target":"root","feedback_key":"root-weather-80","feedback_key_source":"auto_decision_signature","feedback_key_generated":false,"outcome":"selected_drive","reason":"selected_drive","effective_priority":80,"base_priority":80,"mode":"agent_drive","selected":true,"candidate":true,"priority_age_ms":"old","priority_margin":"10","priority_requested_decay_per_hour":"slow","competing_priority":101,"competing_priority_source":"remote","competing_protected":"false"},{"target":"dynamic_context","feedback_key":"manual-dynamic","feedback_key_source":"companion","feedback_key_generated":true,"outcome":"selected","reason":"selected","decision_signature":"sig-root-80","decision_signature_version":1,"effective_priority":80,"base_priority":80,"mode":"weather","priority_fresh_for_ms":600000,"priority_decay_per_hour":12.0,"selected":true,"candidate":true,"visible_line_count":4,"min_visible_lines":3,"min_takeover_priority":25}]"""
        ).joinToString(",")
        val run = runWatch5VerifierWithFakeAdbWithPackagedSamsungAar(
            """
            #!/usr/bin/env bash
            args="${'$'}*"
            if [[ "${'$'}args" == "devices" ]]; then
              printf 'List of devices attached\nwatch5\tdevice\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"get-state"* ]]; then
              echo device
              exit 0
            fi
            if [[ "${'$'}args" == *"getprop ro.product.manufacturer"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.brand"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.model"* ]]; then echo "Galaxy Watch5 Pro"; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.build.version.sdk"* ]]; then echo 35; exit 0; fi
            if [[ "${'$'}args" == *"pm list packages"* ]]; then
              printf 'package:ai.etti.clawhark\npackage:ai.etti.clawhark.face\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys wallpaper"* ]]; then
              printf 'mWallpaperComponent=ComponentInfo{ai.etti.clawhark.face/com.google.android.wearable.watchface.WatchFaceService}\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys package ai.etti.clawhark"* ]]; then
              printf 'Packages:\n  Package [ai.etti.clawhark] targetSdk=33\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"cmd package check-permission"* ]]; then
              echo granted
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/clawhark_status.json"* ]]; then
              cat <<'JSON'
            ${watch5BridgeStatusJson(malformedPriorityFeedbackJson)}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/health_latest.json"* ]]; then
              cat <<'JSON'
            {"watch_model":"Galaxy Watch5 Pro","heart_rate_presentation_visible_text":"HR 72","samsung_health_sensor_sdk_available":true,"app_target_sdk_int":33,"samsung_health_sensor_core_permissions":["android.permission.BODY_SENSORS"],"samsung_health_sensor_advanced_permissions":[],"samsung_health_sensor_missing_core_permissions":[],"samsung_health_sensor_missing_advanced_permissions":[],"samsung_heart_rate_ibi_supported":true,"samsung_heart_rate_tracker_started":false,"samsung_health_sensor_started_tracker_types":[],"samsung_health_sensor_tracker_start_errors":["continuous trackers disabled by 16h battery policy"],"samsung_health_platform_connected":true}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys audio"* ]]; then
              printf 'source client=MIC pack:ai.etti.clawhark\n  silenced:false\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"exec-out screencap -p"* ]]; then
              printf '\211PNG\r\n\032\n'
              exit 0
            fi
            echo "unexpected adb call: ${'$'}args" >&2
            exit 7
            """.trimIndent(),
            "--serial",
            "watch5",
            "--require-device"
        )

        assertEquals(run.output, 1, run.exitCode)
        assertTrue(
            run.output,
            run.output.contains(
                "FAIL bridge status priority feedback audit invalid: agent_face_decision_signature_version != 1"
            )
        )
        assertTrue(
            run.output,
            run.output.contains(
                "FAIL bridge status priority feedback audit invalid: agent_face_priority_feedback_schema_version != 1"
            )
        )
        assertTrue(
            run.output,
            run.output.contains(
                "FAIL bridge status priority feedback audit invalid: event 0 missing decision_signature"
            )
        )
        assertTrue(
            run.output,
            run.output.contains(
                "FAIL bridge status priority feedback audit invalid: event 0 feedback_key_generated false for auto_decision_signature"
            )
        )
        assertTrue(
            run.output,
            run.output.contains(
                "FAIL bridge status priority feedback audit invalid: event 0 decision_signature_version != 1"
            )
        )
        assertTrue(
            run.output,
            run.output.contains(
                "FAIL bridge status priority feedback audit invalid: event 0 missing integer priority_fresh_for_ms"
            )
        )
        assertTrue(
            run.output,
            run.output.contains(
                "FAIL bridge status priority feedback audit invalid: event 0 malformed integer priority_age_ms"
            )
        )
        assertTrue(
            run.output,
            run.output.contains(
                "FAIL bridge status priority feedback audit invalid: event 0 malformed integer priority_margin"
            )
        )
        assertTrue(
            run.output,
            run.output.contains(
                "FAIL bridge status priority feedback audit invalid: event 0 malformed numeric priority_requested_decay_per_hour"
            )
        )
        assertTrue(
            run.output,
            run.output.contains(
                "FAIL bridge status priority feedback audit invalid: event 0 competing_priority above 100"
            )
        )
        assertTrue(
            run.output,
            run.output.contains(
                "FAIL bridge status priority feedback audit invalid: event 0 unknown competing_priority_source remote"
            )
        )
        assertTrue(
            run.output,
            run.output.contains(
                "FAIL bridge status priority feedback audit invalid: event 0 malformed boolean competing_protected"
            )
        )
        assertTrue(
            run.output,
            run.output.contains(
                "FAIL bridge status priority feedback audit invalid: event 1 feedback_key_generated true for companion"
            )
        )
        assertTrue(
            run.output,
            run.output.contains(
                "FAIL bridge status priority feedback audit invalid: event 1 generated feedback_key missing auto-dynamic_context- prefix"
            )
        )
    }

    @Test
    fun watch5VerifierUsesReadHeartRateForApi36Target36PermissionChecks() {
        val run = runWatch5VerifierWithFakeAdb(
            """
            #!/usr/bin/env bash
            args="${'$'}*"
            if [[ "${'$'}args" == "devices" ]]; then
              printf 'List of devices attached\nwatch8\tdevice\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"get-state"* ]]; then
              echo device
              exit 0
            fi
            if [[ "${'$'}args" == *"getprop ro.product.manufacturer"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.brand"* ]]; then echo samsung; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.product.model"* ]]; then echo "Galaxy Watch8"; exit 0; fi
            if [[ "${'$'}args" == *"getprop ro.build.version.sdk"* ]]; then echo 36; exit 0; fi
            if [[ "${'$'}args" == *"pm list packages"* ]]; then
              printf 'package:ai.etti.clawhark\npackage:ai.etti.clawhark.face\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys package ai.etti.clawhark"* ]]; then
              printf 'Packages:\n  Package [ai.etti.clawhark] targetSdk=36\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"cmd package check-permission android.permission.BODY_SENSORS ai.etti.clawhark"* ]]; then
              echo denied
              exit 0
            fi
            if [[ "${'$'}args" == *"cmd package check-permission"* ]]; then
              echo granted
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/clawhark_status.json"* ]]; then
              cat <<'JSON'
            {"recorder_enabled":true,"recording":true,"audio_record_active":true,"mic_hardware_active":true,"mic_silenced_by_system":false,"watchface_package_installed":true,"watchface_version_aligned":true}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/health_latest.json"* ]]; then
              cat <<'JSON'
            {"watch_model":"Galaxy Watch8","heart_rate_presentation_visible_text":"HR 72","samsung_health_sensor_sdk_available":true,"app_target_sdk_int":36,"samsung_health_sensor_core_permissions":["android.permission.health.READ_HEART_RATE"],"samsung_health_sensor_advanced_permissions":["com.samsung.android.hardware.sensormanager.permission.READ_ADDITIONAL_HEALTH_DATA"],"samsung_health_sensor_missing_core_permissions":[],"samsung_health_sensor_missing_advanced_permissions":[],"samsung_heart_rate_ibi_supported":true,"samsung_heart_rate_tracker_started":true,"samsung_health_sensor_started_tracker_types":["HEART_RATE_CONTINUOUS"],"samsung_health_sensor_tracker_start_errors":[],"samsung_health_platform_connected":true,${watch5HeartRateContinuousStreamJsonFields()}}
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys audio"* ]]; then
              printf 'source client=MIC pack:ai.etti.clawhark\n  silenced:false\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"exec-out screencap -p"* ]]; then
              printf 'PNG'
              exit 0
            fi
            echo "unexpected adb call: ${'$'}args" >&2
            exit 7
            """.trimIndent(),
            "--serial",
            "watch8",
            "--allow-missing-samsung-aar"
        )

        assertEquals(run.output, 0, run.exitCode)
        assertTrue(run.output, run.output.contains("OK   app targetSdk: 36"))
        assertTrue(run.output, run.output.contains("READ_HEART_RATE granted"))
        assertTrue(run.output, run.output.contains("Health Services targetSdk>=36 path uses READ_HEART_RATE"))
        assertFalse(run.output, run.output.contains("BODY_SENSORS not granted"))
        assertTrue(run.output.contains("summary: 0 failure(s)"))
    }

    @Test
    fun settingsCanTurnOffHealthMonitoringWithoutTouchingTheMic() {
        val settingsSource = File("src/main/java/ai/etti/clawhark/RecorderSettings.kt").readText()
        val settingsActivitySource = File("src/main/java/ai/etti/clawhark/SettingsActivity.kt").readText()
        val settingsLayout = File("src/main/res/layout/activity_settings.xml").readText()
        val serviceSource = File("src/main/java/ai/etti/clawhark/RecordingService.kt").readText()
        val trackerSource = File("src/main/java/ai/etti/clawhark/HealthMetricsTracker.kt").readText()
        val healthBranch = serviceSource.substring(
            serviceSource.indexOf("ACTION_APPLY_HEALTH_SETTING -> {"),
            serviceSource.indexOf("ACTION_DISABLE_FROM_SETTINGS -> {")
        )

        assertTrue(settingsSource.contains("const val DEFAULT_HEALTH_MONITORING_ENABLED = true"))
        assertTrue(settingsSource.contains("fun isHealthMonitoringEnabled(context: Context): Boolean"))
        assertTrue(settingsLayout.contains("@+id/healthBtn"))
        assertTrue(settingsActivitySource.contains("RecorderSettings.setHealthMonitoringEnabled(this, next)"))
        assertTrue(settingsActivitySource.contains("RecordingService.ACTION_APPLY_HEALTH_SETTING"))
        assertTrue(serviceSource.contains("healthMonitoringEnabled = RecorderSettings.isHealthMonitoringEnabled(this)"))
        assertTrue(healthBranch.contains("healthMetricsTracker.refreshAdaptiveBatteryPlan(currentAdaptiveBatteryPlan())"))
        // Turning health off must never stop or restart the microphone.
        assertFalse(healthBranch.contains("stopRecording()"))
        assertFalse(healthBranch.contains("startRecording("))
        // Sensor-off rows carry the plan's reason so "turned off" is not mislabelled as charging.
        assertTrue(trackerSource.contains("runtimeAdaptiveBatteryPlan.sensorSuppressionReason"))
    }

    @Test
    fun recorderIsAlwaysOnByDefaultAndOnlySettingsCanPersistentlyDisableIt() {
        val settingsSource = File("src/main/java/ai/etti/clawhark/RecorderSettings.kt").readText()
        val settingsActivitySource = File("src/main/java/ai/etti/clawhark/SettingsActivity.kt").readText()
        val settingsLayout = File("src/main/res/layout/activity_settings.xml").readText()
        val togglePolicySource = File("src/main/java/ai/etti/clawhark/RecorderTogglePolicy.kt").readText()
        val mainSource = File("src/main/java/ai/etti/clawhark/MainActivity.kt").readText()
        val bootSource = File("src/main/java/ai/etti/clawhark/BootReceiver.kt").readText()
        val agentFaceSource = File("src/main/java/ai/etti/clawhark/AgentFaceActivity.kt").readText()
        val serviceSource = File("src/main/java/ai/etti/clawhark/RecordingService.kt").readText()
        val layout = File("src/main/res/layout/activity_main.xml").readText()
        val agentFaceLayout = File("src/main/res/layout/activity_agent_face.xml").readText()
        val buildFile = File("build.gradle.kts").readText()
        val watchfaceBuildFile = File("../watchface/build.gradle.kts").readText()
        val settingsDisableBranch = serviceSource.substring(
            serviceSource.indexOf("ACTION_DISABLE_FROM_SETTINGS -> {"),
            serviceSource.indexOf("ACTION_STOP, \"STOP\" -> {")
        )

        assertTrue(settingsSource.contains("const val DEFAULT_RECORDER_ENABLED = true"))
        assertFalse(mainSource.contains("RecorderSettings.setRecorderEnabled(this, false)"))
        assertFalse(mainSource.contains("RecordingService.ACTION_STOP"))
        assertTrue(mainSource.contains("startActivity(Intent(this, SettingsActivity::class.java))"))
        assertTrue(togglePolicySource.contains("fun buttonLabel(recorderEnabled: Boolean)"))
        assertTrue(togglePolicySource.contains("if (recorderEnabled)"))
        assertTrue(mainSource.contains("toggleBtn.text = RecorderTogglePolicy.buttonLabel(recorderEnabled)"))
        assertTrue(!mainSource.contains("toggleBtn.text = \"Enable recorder\""))
        assertTrue(!mainSource.contains("toggleBtn.text = \"Disable recorder\""))
        assertTrue(bootSource.contains("RecorderSettings.isRecorderEnabled(context)"))
        assertTrue(bootSource.contains("RecordingService.ACTION_ENSURE_RECORDING"))
        assertTrue(bootSource.contains("RecordingService.EXTRA_REFRESH_AGENT_FACE"))
        assertTrue(bootSource.contains("action != ACTION_WATCHDOG_RESTART"))
        assertTrue(bootSource.contains("ContextCompat.startForegroundService(context, serviceIntent)"))
        assertTrue(bootSource.contains("Failed to start RecordingService"))
        assertTrue(bootSource.contains("scheduleNextWatchdog(context)"))
        assertTrue(bootSource.contains("Watchdog retrying recorder"))
        assertTrue(bootSource.contains("writeReceiverBridgeStatus(context, \"recorder-disabled\", action)"))
        assertTrue(bootSource.contains("writeReceiverBridgeStatus(context, \"receiver-start-failed\", action, e)"))
        assertTrue(bootSource.contains("requestComplicationRefresh(context)"))
        assertTrue(bootSource.contains("put(\"boot_receiver_action\", action)"))
        assertTrue(bootSource.contains("put(\"boot_receiver_error\", it.javaClass.simpleName)"))
        assertTrue(bootSource.contains("File(statusDir, \"clawhark_status.json\").writeTextAtomically(status.toString(2))"))
        assertTrue(agentFaceSource.contains("RecorderSettings.isRecorderEnabled(this)"))
        assertTrue(agentFaceSource.contains("recorderToggleButton.text = RecorderTogglePolicy.buttonLabel"))
        assertFalse(agentFaceSource.contains("RecorderSettings.setRecorderEnabled(this, false)"))
        assertFalse(agentFaceSource.contains("RecordingService.ACTION_STOP"))
        assertTrue(agentFaceSource.contains("startActivity(Intent(this, SettingsActivity::class.java))"))
        assertTrue(settingsActivitySource.contains("recorderBtn.setOnLongClickListener"))
        assertTrue(settingsActivitySource.contains("RecorderSettings.setRecorderEnabled(this, enabled)"))
        assertTrue(settingsActivitySource.contains("RecordingService.ACTION_DISABLE_FROM_SETTINGS"))
        assertTrue(settingsActivitySource.contains("RecordingService.ACTION_ENSURE_RECORDING"))
        assertTrue(settingsActivitySource.contains("Tap-to-disable ignored"))
        assertTrue(settingsLayout.contains("Only this Settings control can disable it"))
        assertTrue(agentFaceLayout.indexOf("faceSyncButton") < agentFaceLayout.indexOf("faceRecorderToggleButton"))
        assertTrue(agentFaceLayout.contains("Recorder ON · Settings"))
        assertTrue(settingsDisableBranch.indexOf("stopRecording()") < settingsDisableBranch.indexOf("writeBridgeStatus(\"settings-disabled\")"))
        assertTrue(settingsDisableBranch.contains("requestComplicationRefresh()"))
        assertTrue(serviceSource.contains("Ignored STOP request while always-on recording is enabled"))
        assertTrue(serviceSource.contains("writeBridgeStatus(\"stop-rejected-always-on\")"))
        assertTrue(layout.indexOf("reconnectDriveBtn") < layout.indexOf("toggleBtn"))
        assertTrue(layout.contains("Recorder ON · Settings"))
        assertTrue(buildFile.contains("targetSdk = 35"))
        assertTrue(watchfaceBuildFile.contains("versionCode = 29"))
        assertTrue(watchfaceBuildFile.contains("versionName = \"1.4.0\""))
        assertTrue(buildFile.contains("versionCode = 29"))
        assertTrue(buildFile.contains("versionName = \"1.4.0\""))
    }

    @Test
    fun watchfaceComplicationAndZeroAudioPathCanRearmRecorder() {
        val serviceSource = File("src/main/java/ai/etti/clawhark/RecordingService.kt").readText()
        val complicationSource = File("src/main/java/ai/etti/clawhark/RecordingComplicationService.kt").readText()
        val heartRateComplicationSource = File("src/main/java/ai/etti/clawhark/HeartRateComplicationService.kt").readText()
        val micMonitorSource = File("src/main/java/ai/etti/clawhark/MicRecordingMonitor.kt").readText()
        val micRecoveryPolicySource = File("src/main/java/ai/etti/clawhark/MicSessionRecoveryPolicy.kt").readText()
        val manifest = File("src/main/AndroidManifest.xml").readText()
        val micRearmFunction = serviceSource.substring(
            serviceSource.indexOf("private fun restartRecordingForMicRearm()"),
            serviceSource.indexOf("fun requestForceUploadNow()")
        )
        val startRequestBranchStart =
            serviceSource.indexOf("val micRecoveryStarted = maybeRestartInactiveAudioRecord(\"ensure-recording\")")
        val startRequestBranch = serviceSource.substring(
            startRequestBranchStart,
            serviceSource.indexOf(
                "if (intent?.getBooleanExtra(EXTRA_REFRESH_AGENT_FACE, false) == true)",
                startRequestBranchStart
            )
        )

        assertTrue(serviceSource.contains("ACTION_REARM_MIC"))
        assertTrue(serviceSource.contains("zeroAudioReadsSinceLastNonZero"))
        assertTrue(serviceSource.contains("AudioReadErrorPolicy.shouldCountAsSilentMicRead(readBytes)"))
        assertTrue(serviceSource.contains("maybeLaunchMicRearm(zeroAudioReadsSinceLastNonZero, chunkNumber)"))
        assertTrue(serviceSource.contains("MicRearmActivity::class.java"))
        assertTrue(serviceSource.contains("ensureForegroundSession()"))
        assertTrue(serviceSource.contains("fun rearmMicFromVisibleActivity(reason: String)"))
        assertTrue(serviceSource.contains("Visible activity rearming microphone directly"))
        assertTrue(serviceSource.contains("START requested while mic session is silenced"))
        assertTrue(serviceSource.contains("isOwnMicSilencedBySystem()"))
        assertTrue(serviceSource.contains("mic_silenced_by_system"))
        assertTrue(serviceSource.contains("isAudioRecordStarted()"))
        assertTrue(serviceSource.contains("AudioRecord.RECORDSTATE_RECORDING"))
        assertTrue(serviceSource.contains("audio-record-stale-recording-state"))
        assertTrue(serviceSource.contains("audio-record-not-recording"))
        assertTrue(serviceSource.contains("maybeRestartInactiveAudioRecord(\"periodic-status\")"))
        assertTrue(serviceSource.contains("maybeRestartInactiveAudioRecord(\"ensure-recording\")"))
        assertTrue(serviceSource.contains("START requested while mic session needs recovery"))
        assertTrue(serviceSource.contains("start-requested-mic-recovery"))
        assertTrue(startRequestBranch.contains("val startRequestBridgeEvent = when"))
        assertTrue(
            startRequestBranch.indexOf("startRecording()") <
                startRequestBranch.indexOf("val startRequestedStarted = isRecording && isAudioRecordStarted()")
        )
        assertTrue(
            startRequestBranch.indexOf("if (!startRequestedStarted)") <
                startRequestBranch.indexOf("verifyMicRearmResult(\"start-requested\")")
        )
        assertTrue(startRequestBranch.contains("preserving failed start bridge state"))
        assertTrue(serviceSource.contains("startRequestBridgeEvent?.let(::writeBridgeStatus)"))
        assertTrue(!serviceSource.contains("writeBridgeStatus(if (micRecoveryStarted)"))
        assertTrue(serviceSource.contains("recorder_service_recording"))
        assertTrue(serviceSource.contains("audio_record_recording_state"))
        assertTrue(serviceSource.contains("audio_record_active"))
        assertTrue(serviceSource.contains("mic_hardware_active"))
        assertTrue(serviceSource.contains("mic_session_present"))
        assertTrue(serviceSource.contains("mic_session_active"))
        assertTrue(serviceSource.contains("mic_session_observable"))
        assertTrue(serviceSource.contains("missing-mic-session"))
        assertTrue(serviceSource.contains("MicAutoRecoveryPolicy.delayMs"))
        assertTrue(serviceSource.contains("mic_auto_recovery_scheduled"))
        assertTrue(serviceSource.contains("mic_auto_recovery_succeeded"))
        assertTrue(serviceSource.contains("mic_auto_recovery_failed"))
        assertTrue(micRecoveryPolicySource.contains("if (!micSessionState.observable) return Action.None"))
        assertTrue(micRecoveryPolicySource.contains("if (micSessionState.silenced || !micSessionState.present)"))
        assertTrue(serviceSource.contains("\"silenced-mic-session:${'$'}reason\""))
        assertTrue(serviceSource.contains("requestAudioRecordRestart(recoveryReason)"))
        assertTrue(serviceSource.contains("MicSessionRecoveryPolicy.action"))
        assertTrue(serviceSource.contains("\"missing-mic-session:${'$'}reason\""))
        assertFalse(serviceSource.contains("requestForegroundMicRearmActivity"))
        assertTrue(serviceSource.contains("verifyMicRearmResult(\"start-requested\")"))
        assertTrue(serviceSource.contains("AudioReadErrorPolicy.shouldRestartRecorder(readBytes)"))
        assertTrue(serviceSource.contains("requestAudioRecordRestartFromRecordLoop"))
        assertTrue(serviceSource.contains("audio_read_restart_in_flight"))
        assertTrue(serviceSource.contains("audio-read-restarted"))
        assertTrue(serviceSource.contains("notification-mic-silenced"))
        assertTrue(serviceSource.contains("recorder_enabled"))
        assertTrue(serviceSource.contains("private fun handleAudioStartFailure(bridgeEvent: String, retry: Boolean = true)"))
        assertTrue(serviceSource.contains("handleAudioStartFailure(\"audio-record-mic-permission-missing\", retry = false)"))
        assertTrue(serviceSource.contains("handleAudioStartFailure(\"audio-record-create-failed\")"))
        assertTrue(serviceSource.contains("handleAudioStartFailure(\"audio-record-not-initialized\")"))
        assertTrue(serviceSource.contains("handleAudioStartFailure(\"audio-record-not-recording\")"))
        assertTrue(serviceSource.contains("handleAudioStartFailure(\"audio-record-start-failed\")"))
        assertTrue(serviceSource.contains("if (retry && RecorderSettings.isRecorderEnabled(this))"))
        assertTrue(serviceSource.contains("if (!explicitStopRequested && RecorderSettings.isRecorderEnabled(this))"))
        assertTrue(serviceSource.contains("Unexpected service destroy while recorder enabled"))
        assertTrue(serviceSource.contains("if (RecorderSettings.isRecorderEnabled(this)) scheduleWatchdog(immediate = true)"))
        assertTrue(File("src/main/java/ai/etti/clawhark/MainActivity.kt").readText().contains("rearmExisting = true"))
        assertFalse(complicationSource.contains("ensureRecorderFromWatchFace(status)"))
        assertFalse(complicationSource.contains("RecorderRecoveryState"))
        assertFalse(complicationSource.contains("ACTION_ENSURE_RECORDING"))
        assertTrue(serviceSource.contains("EXTRA_REFRESH_AGENT_FACE"))
        assertTrue(serviceSource.contains("getBooleanExtra(EXTRA_REFRESH_AGENT_FACE, false)"))
        assertTrue(serviceSource.contains("syncAgentFaceFromDrive()"))
        assertTrue(serviceSource.contains("put(\"audio_session_id\", activeAudioSessionId)"))
        assertFalse(complicationSource.contains("putExtra(RecordingService.EXTRA_REFRESH_AGENT_FACE, true)"))
        assertFalse(complicationSource.contains("startForegroundService"))
        assertTrue(!complicationSource.contains("startActivity(Intent(this, MicRearmActivity::class.java)"))
        assertFalse(complicationSource.contains("MicRecordingMonitor.isMicSessionSilenced"))
        assertFalse(heartRateComplicationSource.contains("RecorderRecoveryState"))
        assertFalse(heartRateComplicationSource.contains("heart-rate-complication-stale"))
        assertFalse(heartRateComplicationSource.contains("MicRecordingMonitor.isMicSessionSilenced"))
        assertFalse(heartRateComplicationSource.contains("startForegroundService"))
        assertTrue(!heartRateComplicationSource.contains("EXTRA_REFRESH_AGENT_FACE"))
        assertTrue(micMonitorSource.contains("activeRecordingConfigurations"))
        assertTrue(micMonitorSource.contains("data class MicSessionState"))
        assertTrue(micMonitorSource.contains("fun isMicSessionActive"))
        assertTrue(micMonitorSource.contains("fun micSessionState"))
        assertTrue(micMonitorSource.contains("observable = false"))
        assertTrue(micMonitorSource.contains("clientAudioSessionId == audioSessionId"))
        assertTrue(micMonitorSource.contains("clientAudioSource == MediaRecorder.AudioSource.MIC"))
        assertTrue(micMonitorSource.contains("isClientSilenced"))
        assertTrue(manifest.contains("MicRearmActivity"))
        assertTrue(
            micRearmFunction.indexOf("startRecording()") <
                micRearmFunction.indexOf("val micRearmStarted = isRecording && isAudioRecordStarted()")
        )
        assertTrue(
            micRearmFunction.indexOf("if (!micRearmStarted)") <
                micRearmFunction.indexOf("writeBridgeStatus(\"mic-rearmed\")")
        )
        assertTrue(micRearmFunction.contains("preserving failed start bridge state"))
        assertTrue(
            micRearmFunction.indexOf("writeBridgeStatus(\"mic-rearmed\")") <
                micRearmFunction.indexOf("verifyMicRearmResult(\"mic-rearmed\")")
        )
        assertTrue(!serviceSource.contains("Recording · upload OK"))
        assertTrue(!serviceSource.contains("Recording · pending upload OK"))
        assertTrue(serviceSource.contains("Recording · upload failed"))
    }

    @Test
    fun recorderPreservesQuietMicBuffersAndAvoidsReadLoopAllocationChurn() {
        val serviceSource = File("src/main/java/ai/etti/clawhark/RecordingService.kt").readText()
        val readLoop = serviceSource.substring(
            serviceSource.indexOf("private suspend fun recordLoop"),
            serviceSource.indexOf("private fun logPeriodicStatus")
        )
        val readme = File("../docs/WATCH_APP_REFERENCE.md").readText()
        val runbook = File("../docs/OPERATOR_RUNBOOK.md").readText()
        val skill = File("../skills/clawhark-watch/SKILL.md").readText()

        assertTrue(serviceSource.contains("losslessMic=true"))
        assertTrue(readLoop.contains("Voice activity is logged for status only. It must never drop delivered mic audio."))
        assertTrue(serviceSource.contains("private const val AUDIO_READ_BUFFER_MS = RecorderBatteryLifePolicy.AUDIO_READ_BUFFER_MS"))
        assertTrue(serviceSource.contains("private const val ZERO_AUDIO_REARM_READS = RecorderBatteryLifePolicy.ZERO_AUDIO_REARM_READS"))
        assertTrue(serviceSource.contains("private fun audioReadBufferConfig(minBufferBytes: Int): AudioReadBufferConfig"))
        assertTrue(serviceSource.contains("readBufferSamples=${'$'}{bufferConfig.readBufferSamples}"))
        assertTrue(serviceSource.contains("recordBufferBytes=${'$'}{bufferConfig.recordBufferBytes}"))
        assertTrue(serviceSource.contains("catch (e: CancellationException)"))
        assertTrue(serviceSource.contains("recordLoop cancelled after final chunk cleanup"))
        assertTrue(readLoop.contains("val byteBuffer = ByteArray(readBufferSamples * 2)"))
        assertTrue(!readLoop.contains("ShortArray(readBufferSamples)"))
        assertTrue(readLoop.contains("audioRecord?.read("))
        assertTrue(readLoop.contains("byteBuffer.size"))
        assertTrue(readLoop.contains("AudioRecord.READ_BLOCKING"))
        assertTrue(readLoop.contains("AudioPcmReadPolicy.alignedByteCount(readBytes)"))
        assertTrue(readLoop.contains("AudioPcmReadPolicy.hasPartialFrame(readBytes)"))
        assertTrue(readLoop.contains("val output = chunkOutput"))
        assertTrue(readLoop.contains("output.write(byteBuffer, 0, byteCount)"))
        assertTrue(readLoop.contains("chunkPcmBytes += byteCount"))
        assertTrue(readLoop.contains("if (chunkPcmBytes > 0"))
        assertTrue(readLoop.contains("fun queueBufferedChunk(finalChunk: Boolean, forceUpload: Boolean = false)"))
        assertTrue(readLoop.contains("queueDurablePcmChunkForEncoding("))
        assertTrue(Regex("queueBufferedChunk\\(finalChunk = ").findAll(readLoop).count() >= 2)
        assertTrue(readLoop.contains("try {"))
        assertTrue(readLoop.contains("} finally {"))
        assertTrue(readLoop.contains("Record loop ending — finalizing last chunk"))
        val finalizerIndex = readLoop.indexOf("Record loop ending — finalizing last chunk")
        assertTrue(readLoop.lastIndexOf("} finally {", finalizerIndex) > readLoop.indexOf("while (isRecording)"))
        assertTrue(
            readLoop.indexOf(
                "queueBufferedChunk(finalChunk = true)",
                finalizerIndex
            ) > finalizerIndex
        )
        assertTrue(readLoop.contains("queueBufferedChunk(finalChunk = false)"))
        val normalRotationQueueIndex = readLoop.indexOf("queueBufferedChunk(finalChunk = false)")
        assertTrue(normalRotationQueueIndex > 0)
        assertTrue(normalRotationQueueIndex < readLoop.indexOf("writeBridgeStatus(if (forcedRotation)", normalRotationQueueIndex))
        assertTrue(normalRotationQueueIndex < readLoop.indexOf("startNewChunk()", normalRotationQueueIndex))
        assertTrue(serviceSource.contains("private val chunkEncodeUploadMutex = Mutex()"))
        assertTrue(serviceSource.contains("private val driveOperationMutex = Mutex()"))
        assertTrue(serviceSource.contains("private suspend fun <T> withSerializedDriveOperation("))
        assertTrue(serviceSource.contains("driveOperationMutex.withLock"))
        assertTrue(serviceSource.contains("withSerializedDriveOperation(\"drive-test\")"))
        assertTrue(serviceSource.contains("withSerializedDriveOperation(\"health-upload\")"))
        assertTrue(serviceSource.contains("withSerializedDriveOperation(\"agent-face-sync\")"))
        assertTrue(serviceSource.contains("withSerializedDriveOperation(\"agent-face-background\")"))
        assertTrue(serviceSource.contains("withSerializedDriveOperation(\"investigation-upload\")"))
        assertTrue(serviceSource.contains("withSerializedDriveOperation(\"recording-upload\")"))
        assertTrue(serviceSource.contains("private val inFlightDurableChunkSnapshots"))
        assertTrue(serviceSource.contains("private suspend fun uploadEncodedPcmChunk"))
        assertTrue(serviceSource.contains("chunkEncodeUploadMutex.withLock"))
        assertTrue(serviceSource.contains("private suspend fun uploadEncodedPcmChunkLocked"))
        assertTrue(serviceSource.contains("private fun createDurablePcmSnapshot("))
        assertTrue(serviceSource.contains("private fun finalizeDurablePcmSnapshot("))
        assertTrue(serviceSource.contains("private suspend fun encodePcmWavToAac("))
        assertTrue(
            serviceSource.contains(
                "outputFile: File,\n        force: Boolean,\n        batteryTrickle: Boolean\n    ): File?"
            )
        )
        assertTrue(serviceSource.contains("if (!canContinueAacEncoding(force, batteryTrickle))"))
        assertTrue(serviceSource.contains("force = forceUpload,"))
        assertTrue(!serviceSource.contains("forceUpload || finalChunk"))
        assertTrue(serviceSource.contains("Durable PCM snapshot queued"))
        assertTrue(serviceSource.contains("chunk_${'$'}{timestamp}_${'$'}{suffix}_${'$'}{chunkNumber}.wav"))
        assertTrue(serviceSource.contains("it.absolutePath !in inFlightDurableChunkSnapshots"))
        assertTrue(serviceSource.contains("val recordings = storedAudioArtifacts()"))
        assertTrue(serviceSource.contains("recordings.forEach { it.delete() }"))
        assertTrue(!serviceSource.contains("getChunkDir().listFiles()?.forEach { it.delete() }"))
        assertTrue(serviceSource.contains("private fun queueRecordingFileForUpload("))
        assertTrue(serviceSource.contains("recording-upload-deferred"))
        assertTrue(serviceSource.contains("private fun writePcmWavFallback(pcmData: ByteArray, outputFile: File): File?"))
        assertTrue(serviceSource.contains("AAC encoding failed for chunk #${'$'}chunkNumber — keeping durable raw WAV fallback"))
        assertTrue(serviceSource.contains("inFlightDurableChunkSnapshots.remove(rawFallback.absolutePath)"))
        assertTrue(readLoop.contains("if (hasVoiceInChunk) chunksWithVoice++ else chunksWithoutVoice++"))
        assertTrue(!serviceSource.contains("ByteArrayOutputStream"))
        assertTrue(!readLoop.contains("buffer.take(read)"))
        assertTrue(!readLoop.contains("maxOfOrNull"))
        assertTrue(!readLoop.contains("encodePcmToAac(allPcm"))
        assertTrue(!readLoop.contains("lastVoiceTime"))
        assertTrue(!serviceSource.contains("VAD_SILENCE_TIMEOUT_MS"))
        assertTrue(!serviceSource.contains("totalSilenceSkipped"))
        assertTrue(!readLoop.contains("hasVoiceInChunk && pcmSize > 0"))
        assertTrue(!readLoop.contains("silent — discarded"))
        assertTrue(!readLoop.contains("Final chunk had no voice"))
        assertTrue(readme.contains("every positive `AudioRecord.read()` buffer is encoded and retained for upload"))
        assertTrue(readme.contains("read frame-aligned PCM bytes directly from `AudioRecord`"))
        assertTrue(readme.contains("30-minute chunks spool directly into a durable local WAV snapshot"))
        assertTrue(readme.contains("encoded from that snapshot outside the read loop"))
        assertTrue(readme.contains("AAC failures keep a raw 16kHz mono WAV fallback"))
        assertTrue(runbook.contains("Voice activity detection is telemetry"))
        assertTrue(runbook.contains("read frame-aligned bytes directly from `AudioRecord`"))
        assertTrue(runbook.contains("must not block the `AudioRecord` read loop on AAC encoding or Drive upload"))
        assertTrue(runbook.contains("delivered PCM must spool directly into a durable local WAV snapshot"))
        assertTrue(runbook.contains("encoding should stay serialized while Drive upload is interval-throttled"))
        assertTrue(runbook.contains("If AAC encoding fails, keep the captured PCM as a raw 16kHz mono WAV fallback"))
        assertTrue(skill.contains("voice activity detection is telemetry only"))
        assertTrue(skill.contains("read frame-aligned PCM bytes directly from `AudioRecord`"))
        assertTrue(skill.contains("30-minute chunks spool directly into a durable local WAV snapshot"))
        assertTrue(skill.contains("encoded from that snapshot by serialized AAC work"))
        assertTrue(skill.contains("Recording uploads, health batches, investigation logs, and Agent Face sync must have a 30-minute Drive ceiling"))
        assertTrue(skill.contains("startup uploads are deferred"))
        assertTrue(skill.contains("slow uploads cannot create overlapping encode/network spikes"))
        assertTrue(skill.contains("If MediaCodec AAC fails, preserve the PCM as a raw WAV fallback"))
    }

    @Test
    fun recorderNotificationUsesStablePhraseWindowInsteadOfStatusCadenceRotation() {
        val serviceSource = File("src/main/java/ai/etti/clawhark/RecordingService.kt").readText()
        val notificationPolicySource = File("src/main/java/ai/etti/clawhark/NotificationTextPolicy.kt").readText()
        val notificationTextFunction = serviceSource.substring(
            serviceSource.indexOf("private fun listeningNotificationText()"),
            serviceSource.indexOf("private fun createNotification(")
        )
        val updateNotificationFunction = serviceSource.substring(
            serviceSource.indexOf("private fun updateNotification("),
            serviceSource.indexOf("@SuppressLint(\"WakelockTimeout\")")
        )
        val ensureForegroundSessionFunction = serviceSource.substring(
            serviceSource.indexOf("private fun ensureForegroundSession()"),
            serviceSource.indexOf("private fun updateNotification(")
        )
        val periodicStatusFunction = serviceSource.substring(
            serviceSource.indexOf("private fun logPeriodicStatus()"),
            serviceSource.indexOf("private fun requestAudioRecordRestartFromRecordLoop(")
        )

        assertTrue(notificationPolicySource.contains("const val LISTENING_PHRASE_REFRESH_MS = 3 * 60 * 60 * 1000L"))
        assertTrue(notificationPolicySource.contains("const val PREFS = \"notification_text\""))
        assertTrue(notificationPolicySource.contains("const val KEY_LISTENING_PHRASE = \"listening_phrase\""))
        assertTrue(notificationPolicySource.contains("const val KEY_LISTENING_PHRASE_SELECTED_AT_MS = \"listening_phrase_selected_at_ms\""))
        assertTrue(serviceSource.contains("private val notificationPhraseRotator by lazy"))
        assertTrue(serviceSource.contains("getSharedPreferences(NotificationTextPolicy.PREFS, Context.MODE_PRIVATE)"))
        assertTrue(serviceSource.contains("initialPhrase = prefs.getString(NotificationTextPolicy.KEY_LISTENING_PHRASE, null)"))
        assertTrue(serviceSource.contains("initialSelectedAtMs = prefs.getLong(NotificationTextPolicy.KEY_LISTENING_PHRASE_SELECTED_AT_MS, 0L)"))
        assertTrue(serviceSource.contains("putString(NotificationTextPolicy.KEY_LISTENING_PHRASE, phrase)"))
        assertTrue(serviceSource.contains("putLong(NotificationTextPolicy.KEY_LISTENING_PHRASE_SELECTED_AT_MS, selectedAtMs)"))
        assertTrue(notificationTextFunction.contains("notificationPhraseRotator.phrase(System.currentTimeMillis())"))
        assertTrue(!notificationTextFunction.contains("elapsedRealtime"))
        assertTrue(!notificationTextFunction.contains("Random"))
        assertTrue(ensureForegroundSessionFunction.contains("if (!foregroundSessionStarted)"))
        assertTrue(ensureForegroundSessionFunction.contains("startForeground("))
        assertTrue(ensureForegroundSessionFunction.contains("NOTIFICATION_ID,"))
        assertTrue(ensureForegroundSessionFunction.contains("createNotification(contentText),"))
        assertTrue(ensureForegroundSessionFunction.contains("recorderForegroundServiceType()"))
        assertTrue(ensureForegroundSessionFunction.contains("} else {\n            updateNotification(contentText)\n        }"))
        assertTrue(updateNotificationFunction.contains("if (contentText == lastNotificationContentText && rearmAction == lastNotificationRearmAction) return"))
        assertTrue(periodicStatusFunction.contains("updateNotification(listeningNotificationText())"))
    }

    @Test
    fun watchPullScriptProvidesDriveFirstWarLogBundleAndAdbFallback() {
        val script = File("../watch_pull.sh")
        val source = script.readText()
        val readme = File("../docs/WATCH_APP_REFERENCE.md").readText()
        val runbook = File("../docs/OPERATOR_RUNBOOK.md").readText()
        val skill = File("../skills/clawhark-watch/SKILL.md").readText()

        assertTrue(script.exists())
        assertTrue(script.canExecute())
        assertTrue(source.startsWith("#!/usr/bin/env bash"))
        assertTrue(source.contains("set -euo pipefail"))
        assertTrue(source.contains("CLAW_HARK_DRIVE_CLIENT_ID"))
        assertTrue(source.contains("CLAW_HARK_DRIVE_CLIENT_SECRET"))
        assertTrue(source.contains("CLAW_HARK_DRIVE_REFRESH_TOKEN"))
        assertTrue(source.contains("CLAWHARK_CREDENTIALS"))
        assertTrue(source.contains(".clawhark/credentials.json"))
        assertTrue(source.contains("json_value \"${'$'}CREDS_FILE\" client_id"))
        assertFalse(source.contains("read_kotlin_const"))
        assertTrue(source.contains("Drive credentials unavailable"))
        assertTrue(source.contains("Drive token refresh failed HTTP"))
        assertTrue(source.contains("continuing to ADB fallback"))
        assertTrue(source.contains("isinstance(value, list)"))
        assertTrue(source.contains("https://oauth2.googleapis.com/token"))
        assertTrue(source.contains("https://www.googleapis.com/drive/v3/files"))
        assertTrue(source.contains("download_children \"${'$'}HEALTH_ID\" \"${'$'}{OUT_DIR}/drive-health/${'$'}{RANGE_DAY}\""))
        assertTrue(source.contains("download_tree_recursive \"${'$'}INVESTIGATION_ID\""))
        assertTrue(source.contains("nextPageToken"))
        assertTrue(source.contains("pageSize=1000"))
        assertTrue(source.contains("--from YYYY-MM-DD"))
        assertTrue(source.contains("--to YYYY-MM-DD"))
        assertTrue(source.contains("--require-complete"))
        assertTrue(source.contains("--require-diagnostic-completeness"))
        assertTrue(source.contains("download_children \"${'$'}ROOT_ID\" \"${'$'}{OUT_DIR}/drive-recordings\""))
        assertTrue(source.contains("download_children \"${'$'}ROOT_ID\" \"${'$'}{OUT_DIR}/drive-root\""))
        assertTrue(source.contains("DELETE_AFTER_DOWNLOAD=false"))
        assertTrue(source.contains("--delete-after-download"))
        assertTrue(source.contains("--no-recordings"))
        assertTrue(source.contains("DOWNLOAD_RECORDINGS=true"))
        assertTrue(source.contains("size mismatch"))
        assertTrue(source.contains("run-as \"${'$'}APP_PACKAGE\""))
        assertTrue(source.contains("files/status/clawhark_status.json"))
        assertTrue(source.contains("files/status/health_latest.json"))
        assertTrue(source.contains("adb_pull_tree \"${'$'}ADB_TARGET\" \"files/health\""))
        assertTrue(source.contains("adb_pull_tree \"${'$'}ADB_TARGET\" \"files/logs\""))
        assertTrue(source.contains("if [[ \"${'$'}DOWNLOAD_RECORDINGS\" == true ]]"))
        assertTrue(source.contains("adb_pull_tree \"${'$'}ADB_TARGET\" \"files/recordings\""))
        assertTrue(source.contains("ADB recordings: skipped by --no-recordings"))
        assertTrue(source.contains("file-list.txt"))
        assertTrue(source.contains("analyze_war_logs.py"))
        assertTrue(readme.contains("watch_pull.sh` is Drive-first"))
        assertTrue(readme.contains("`--no-recordings` for health-only smoke pulls"))
        assertTrue(readme.contains("does not delete Drive files unless `--delete-after-download` is passed"))
        assertTrue(runbook.contains("bash watch_pull.sh --day YYYY-MM-DD"))
        assertTrue(runbook.contains("only uses ADB as a fallback"))
        assertTrue(skill.contains("## Drive Pull Bundle"))
        assertTrue(skill.contains("watch_pull.sh` creates a timestamped"))
        assertTrue(skill.contains("CLAWHARK_CREDENTIALS"))
    }

    @Test
    fun watchDriveTokenProvisioningHelperTargetsOneSerialAndAvoidsPrintingSecrets() {
        val script = File("../scripts/provision_watch_drive_token.py")
        val source = script.readText()

        assertTrue(script.exists())
        assertTrue(script.canExecute())
        assertTrue(source.startsWith("#!/usr/bin/env python3"))
        assertTrue(source.contains("--serial"))
        assertTrue(source.contains("--require-email"))
        assertTrue(source.contains("--require-model-contains"))
        assertTrue(source.contains("Drive token validation failed"))
        assertTrue(source.contains("DRIVE_ABOUT_URL"))
        assertTrue(source.contains("run_adb(args.serial"))
        assertTrue(source.contains("shared_prefs/clawhark_auth.xml"))
        assertTrue(source.contains("AuthManager already migrates"))
        assertTrue(source.contains("token_values_printed: no"))
        assertFalse(source.contains("print(credentials[\"refresh_token\"]"))
        assertFalse(source.contains("print(refresh_token"))
        assertFalse(source.contains("set -x"))
    }

    @Test
    fun driveAuthUsesLocalConfigAndEncryptedWatchTokenStorage() {
        val authSource = File("src/main/java/ai/etti/clawhark/AuthManager.kt").readText()
        val uploaderSource = File("src/main/java/ai/etti/clawhark/DriveUploader.kt").readText()
        val mainActivitySource = File("src/main/java/ai/etti/clawhark/MainActivity.kt").readText()
        val serviceSource = File("src/main/java/ai/etti/clawhark/RecordingService.kt").readText()
        val agentFaceSource = File("src/main/java/ai/etti/clawhark/AgentFaceActivity.kt").readText()
        val buildSource = File("build.gradle.kts").readText()
        val gitignore = File("../.gitignore").readText()

        assertTrue(File("src/main/assets/oauth_config.json.example").exists())
        assertTrue(gitignore.contains("app/src/main/assets/oauth_config.json"))
        assertTrue(buildSource.contains("androidx.security:security-crypto"))
        assertTrue(authSource.contains("EncryptedSharedPreferences"))
        assertTrue(authSource.contains("oauth_config.json"))
        assertTrue(authSource.contains("https://oauth2.googleapis.com/device/code"))
        assertTrue(authSource.contains("https://www.googleapis.com/auth/drive.file"))
        assertTrue(mainActivitySource.contains("AuthManager.init(this)"))
        assertTrue(serviceSource.contains("AuthManager.init(this)"))
        assertTrue(agentFaceSource.contains("AuthManager.init(this)"))
        assertTrue(mainActivitySource.contains("R.id.linkDriveBtn"))
        assertTrue(mainActivitySource.contains("requestDeviceCode()"))
        assertTrue(uploaderSource.contains("AuthManager.getAccessToken()"))
        assertFalse(uploaderSource.contains("private const val CLIENT_ID"))
        assertFalse(uploaderSource.contains("private const val CLIENT_SECRET"))
        assertFalse(uploaderSource.contains("private const val REFRESH_TOKEN"))
    }

    @Test
    fun watchHardwareDocsKeepSupportedDeviceGuidanceClawHarkSpecific() {
        val selection = File("../docs/WATCH_SELECTION.md").readText()
        val support = File("../docs/WATCH_SUPPORT.md").readText()
        val supportedDevices = File("../docs/SUPPORTED_DEVICES.md").readText()
        val skill = File("../skills/clawhark-watch/SKILL.md").readText()

        assertTrue(selection.contains("Supported-Device Score Rubric"))
        assertTrue(selection.contains("Supported-Device Deep Dive Register"))
        assertTrue(selection.contains("Supported Devices](SUPPORTED_DEVICES.md)"))
        assertTrue(selection.contains("Primary supported"))
        assertTrue(selection.contains("Battery experiment"))
        assertTrue(selection.contains("Companion only"))
        assertTrue(selection.contains("This is why Pixel Watch 3 can be the primary supported baseline"))
        assertTrue(supportedDevices.contains("Current Support Matrix"))
        assertTrue(supportedDevices.contains("Continuous Microphone Battery Model"))
        assertTrue(supportedDevices.contains("Samsung Health Sensor SDK publicly documents continuous heart-rate IBI and raw PPG"))
        assertTrue(supportedDevices.contains("Battery optimization may not duty-cycle the mic, skip silence, or gate uploads on voice activity"))
        assertTrue(support.contains("Stress API Reality Matrix"))
        assertTrue(support.contains("Device-Family Proof Checklist"))
        assertTrue(support.contains("Supported Devices](SUPPORTED_DEVICES.md)"))
        assertTrue(support.contains("Consumer stress/recovery feature"))
        assertTrue(support.contains("Samsung Health Sensor SDK: `HEART_RATE_CONTINUOUS` IBI"))
        assertTrue(support.contains("No public OPPO/OnePlus raw IBI/raw PPG/stress developer API found"))
	        assertTrue(support.contains("WHOOP API recovery records include RMSSD HRV and RHR after sync"))
	        assertTrue(support.contains("passive user activity and passive daily movement metrics enabled for local dynamic takeovers"))
	        assertTrue(support.contains("derived movement rates fresh across the 15-minute battery cadence"))
	        assertTrue(support.contains("Biking/cycling is a long-lived state-change context"))
	        assertTrue(support.contains("health JSONL and investigation log uploads plus Agent Face sync to 30 minutes"))
        assertFalse(support.contains("disabling passive activity/daily metric collection by default"))
        assertTrue(skill.contains("docs/SUPPORTED_DEVICES.md"))
        assertTrue(skill.contains("Supported-Device Score Rubric"))
        assertTrue(skill.contains("Supported-Device Deep Dive Register"))
        assertTrue(skill.contains("Device-Family Proof Checklist"))
	        assertTrue(skill.contains("Stress API Reality Matrix"))
	        assertTrue(skill.contains("consumer stress/readiness/body-response/HRV labels are never enough"))
	        assertTrue(skill.contains("long-ride `BIKING_CONTEXT_MS` window"))
	        assertTrue(skill.contains("derived daily steps/distance/calorie rates stay fresh for `MOVEMENT_RATE_CONTEXT_MS`"))
	    }

    @Test
    fun samsungWatch5ProVerifierAndPriorityDocsStayAligned() {
        val buildFile = File("build.gradle.kts").readText()
        val manifest = File("src/main/AndroidManifest.xml").readText()
        val samsungSource = File("src/main/java/ai/etti/clawhark/SamsungHealthSensorSupport.kt").readText()
        val trackerSource = File("src/main/java/ai/etti/clawhark/HealthMetricsTracker.kt").readText()
        val storeSource = File("src/main/java/ai/etti/clawhark/HealthMetricsStore.kt").readText()
        val stressEventSource = File("src/main/java/ai/etti/clawhark/HealthStressEvent.kt").readText()
        val agentFacePayloadSource = File("src/main/java/ai/etti/clawhark/AgentFacePayload.kt").readText()
        val agentFaceStoreSource = File("src/main/java/ai/etti/clawhark/AgentFaceStore.kt").readText()
        val readme = File("../docs/WATCH_APP_REFERENCE.md").readText()
        val dynamicDoc = File("../docs/DYNAMIC_WATCHFACE.md").readText()
        val runbook = File("../docs/OPERATOR_RUNBOOK.md").readText()
        val support = File("../docs/WATCH_SUPPORT.md").readText()
        val supportedDevices = File("../docs/SUPPORTED_DEVICES.md").readText()
        val installGuide = File("../docs/AGENT_INSTALL.md").readText()
        val skill = File("../skills/clawhark-watch/SKILL.md").readText()
        val verifier = File("../skills/clawhark-watch/scripts/watch5_pro_predeploy.sh").readText()
        val payloadHelper = File("../skills/clawhark-watch/scripts/agent_face_payload.py").readText()
        val warLogAnalyzer = File("../skills/clawhark-watch/scripts/analyze_war_logs.py").readText()
        val libsReadme = File("libs/README.md").readText()
        val gitignore = File("../.gitignore").readText()
        val priorityDocs = listOf(readme, dynamicDoc, runbook, support, skill).joinToString("\n")

        assertTrue(buildFile.contains("implementation(fileTree(mapOf(\"dir\" to \"libs\", \"include\" to listOf(\"*.aar\"))))"))
        assertTrue(manifest.contains("android.permission.health.READ_HEART_RATE"))
        assertTrue(manifest.contains("android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND"))
        assertTrue(manifest.contains("<uses-permission android:name=\"android.permission.BODY_SENSORS_BACKGROUND\" />"))
        assertTrue(manifest.contains("com.samsung.android.hardware.sensormanager.permission.READ_ADDITIONAL_HEALTH_DATA"))
        assertTrue(samsungSource.contains("SamsungIbiHrvAccumulator"))
        assertTrue(samsungSource.contains("\"HEART_RATE_CONTINUOUS\""))
        assertTrue(samsungSource.contains("IBI_LIST"))
        assertTrue(samsungSource.contains("IBI_STATUS_LIST"))
        assertTrue(samsungSource.contains("\"EDA_CONTINUOUS\""))
        assertTrue(samsungSource.contains("samsung-health-sensor-api.aar missing"))
        assertTrue(samsungSource.contains("HealthTrackerException"))
        assertTrue(samsungSource.contains("getErrorCode"))
        assertTrue(samsungSource.contains("hasResolution"))
        assertTrue(samsungSource.contains("health_platform_package_not_installed"))
        assertTrue(samsungSource.contains("health_platform_old_version"))
        assertTrue(samsungSource.contains("SamsungHealthSensorTrackerRuntimeError"))
        assertTrue(samsungSource.contains("handleTrackerError"))
        assertTrue(samsungSource.contains("startedTrackerTypesSnapshot()"))
        assertTrue(samsungSource.contains("appendHeartRateTrackerUnavailable"))
        assertTrue(samsungSource.contains("appendEdaTrackerUnavailable"))
        assertTrue(samsungSource.contains("HEART_RATE_CONTINUOUS unsupported"))
        assertTrue(samsungSource.contains("EDA_CONTINUOUS unsupported"))
        assertTrue(samsungSource.contains("store.appendAvailability(\"heart_rate\", false, SAMSUNG_HEALTH_SENSOR_HEART_RATE_SOURCE"))
        assertTrue(samsungSource.contains("store.appendAvailability(\"hrv_rmssd\", false, SAMSUNG_HEALTH_SENSOR_HRV_SOURCE"))
        assertTrue(samsungSource.contains("store.appendAvailability(\"eda\", false, SAMSUNG_HEALTH_SENSOR_EDA_SOURCE"))
        assertTrue(samsungSource.contains("trackerStartErrors = listOf(\"${'$'}trackerType: ${'$'}summary\")"))
        assertTrue(samsungSource.contains("startMissingTrackersIfConnected()"))
        assertTrue(samsungSource.contains("if (running)"))
        assertTrue(samsungSource.contains("edaTracker != null"))
        assertTrue(samsungSource.contains("missingHeartRateContinuousKeys()"))
        assertTrue(samsungSource.contains("missingEdaContinuousKeys()"))
        assertTrue(samsungSource.contains("missing value keys"))
        assertTrue(samsungSource.contains("appendHeartRateContinuousDiagnosticSample("))
        assertTrue(samsungSource.contains("heartRateContinuousSamplesSeen"))
        assertTrue(samsungSource.contains("heartRateContinuousIbiSamplesSeen"))
        assertTrue(samsungSource.contains("RecorderBatteryLifePolicy.SAMSUNG_HEART_RATE_CONTINUOUS_DIAGNOSTIC_INTERVAL_MS"))
        assertTrue(samsungSource.contains("store.appendSamsungHeartRateContinuousSample("))
        assertTrue(trackerSource.contains("SamsungHealthSensorTracker(context, store)"))
        assertTrue(storeSource.contains("samsung_heart_rate_ibi_supported"))
        assertTrue(storeSource.contains("samsung_heart_rate_tracker_started"))
        assertTrue(storeSource.contains("samsung_health_sensor_started_tracker_types"))
        assertTrue(storeSource.contains("samsung_health_sensor_tracker_start_errors"))
        assertTrue(storeSource.contains("samsung_health_connection_error_code"))
        assertTrue(storeSource.contains("samsung_health_connection_error_name"))
        assertTrue(storeSource.contains("samsung_health_connection_resolution_available"))
        assertTrue(storeSource.contains("\"PPG_CONTINUOUS\""))
        assertTrue(storeSource.contains("samsung_eda_continuous_supported"))
        assertTrue(storeSource.contains("samsung_eda_tracker_started"))
        assertTrue(storeSource.contains("\"MF_BIA_ON_DEMAND\""))
        assertTrue(storeSource.contains("fun appendSamsungHeartRateContinuousSample("))
        assertTrue(storeSource.contains("\"samsung_heart_rate_continuous\""))
        assertTrue(storeSource.contains("\"samsung_heart_rate_continuous_raw_timestamp\""))
        assertTrue(storeSource.contains("\"samsung_heart_rate_continuous_timestamp_mode\""))
        assertTrue(storeSource.contains("\"samsung_heart_rate_continuous_heart_rate_bpm\""))
        assertTrue(storeSource.contains("\"samsung_heart_rate_continuous_heart_rate_status\""))
        assertTrue(storeSource.contains("\"samsung_heart_rate_continuous_ibi_ms\""))
        assertTrue(storeSource.contains("\"samsung_heart_rate_continuous_ibi_status\""))
        assertTrue(storeSource.contains("\"samsung_heart_rate_continuous_clean_ibi_count\""))
        assertTrue(stressEventSource.contains("SAMSUNG_HEART_RATE_CONTINUOUS_EVIDENCE_FIELDS"))
        assertTrue(stressEventSource.contains("putSamsungHeartRateContinuousEvidence(latest, this)"))
        assertTrue(gitignore.contains("app/libs/*.aar"))
        assertTrue(libsReadme.contains("Samsung Health Sensor SDK v1.4.1"))
        assertTrue(libsReadme.contains("samsung-health-sensor-api.aar"))
        assertTrue(libsReadme.contains("accepting Samsung's SDK license"))
        assertTrue(libsReadme.contains("mkdir -p app/libs"))
        assertTrue(libsReadme.contains("cp /path/to/samsung-health-sensor-api.aar app/libs/samsung-health-sensor-api.aar"))
        assertTrue(libsReadme.contains("--samsung-aar /path/to/samsung-health-sensor-api.aar"))
        assertTrue(libsReadme.contains("SAMSUNG_AAR_CANDIDATE=/path/to/samsung-health-sensor-api.aar"))
        assertTrue(libsReadme.contains("HealthTrackingService"))
        assertTrue(libsReadme.contains("HealthTrackerType"))
        assertTrue(libsReadme.contains("ValueKey${'$'}HeartRateSet"))
        assertTrue(libsReadme.contains("HealthTrackerException"))
        assertTrue(libsReadme.contains("health_platform_package_not_installed"))
        assertTrue(libsReadme.contains("health_platform_old_version"))
        assertTrue(libsReadme.contains("Samsung Health Data SDK"))
        assertTrue(libsReadme.contains("Health Platform developer mode"))
        assertTrue(libsReadme.contains("SDK_POLICY_ERROR"))
        assertTrue(skill.contains("--samsung-aar /path/to/samsung-health-sensor-api.aar"))
        assertTrue(skill.contains("SAMSUNG_AAR_CANDIDATE=/path/to/samsung-health-sensor-api.aar"))

        assertTrue(verifier.contains("watch5_pro_predeploy.sh [options]"))
        assertTrue(verifier.contains("validate_samsung_sensor_aar"))
        assertTrue(verifier.contains("validate_samsung_sdk_packaged_in_apk"))
        assertTrue(verifier.contains("REQUIRE_SAMSUNG_AAR=true"))
        assertTrue(verifier.contains("SAMSUNG_AAR=\"app/libs/samsung-health-sensor-api.aar\""))
        assertTrue(verifier.contains("SAMSUNG_AAR_CANDIDATE"))
        assertTrue(verifier.contains("--allow-missing-samsung-aar"))
        assertTrue(verifier.contains("--samsung-aar PATH"))
        assertTrue(verifier.contains("strict companion priority validation"))
        assertTrue(verifier.contains("validatePriorityField(\"payload\", \"priority\")"))
        assertTrue(verifier.contains("validatePriorityField(\"dynamic_face\", \"priority\")"))
        assertTrue(verifier.contains("Samsung Health Sensor SDK candidate AAR present"))
        assertTrue(verifier.contains("candidate AAR is not packaged yet"))
        assertTrue(verifier.contains("mkdir -p app/libs && cp"))
        assertTrue(verifier.contains("unzip -tqq"))
        assertTrue(verifier.contains("classes.jar"))
        assertTrue(verifier.contains("HealthTrackingService.class"))
        assertTrue(verifier.contains("HealthTrackerException.class"))
        assertTrue(verifier.contains("HealthTrackerType.class"))
        assertTrue(verifier.contains("ValueKey${'$'}AccelerometerSet.class"))
        assertTrue(verifier.contains("ValueKey${'$'}BiaSet.class"))
        assertTrue(verifier.contains("ValueKey${'$'}EcgSet.class"))
        assertTrue(verifier.contains("ValueKey${'$'}HeartRateSet.class"))
        assertTrue(verifier.contains("ValueKey${'$'}EdaSet.class"))
        assertTrue(verifier.contains("ValueKey${'$'}MfBiaSet.class"))
        assertTrue(verifier.contains("ValueKey${'$'}PpgSet.class"))
        assertTrue(verifier.contains("ValueKey${'$'}SkinTemperatureSet.class"))
        assertTrue(verifier.contains("ValueKey${'$'}SpO2Set.class"))
        assertTrue(verifier.contains("ValueKey${'$'}SweatLossSet.class"))
        assertTrue(verifier.contains("grep -Fxq \"${'$'}class_name\""))
        assertTrue(verifier.contains("does not look like Samsung Health Sensor SDK"))
        assertTrue(verifier.contains("missing packaged Samsung SDK class reference"))
        assertTrue(verifier.contains("rebuild after adding ${'$'}SAMSUNG_AAR"))
        assertTrue(verifier.contains("samsung_aar_missing_message"))
        assertTrue(verifier.contains("Download Samsung Health Sensor SDK v1.4.1"))
        assertTrue(verifier.contains("Do not substitute Samsung Health Data SDK"))
        assertTrue(verifier.contains("./gradlew assembleDebug"))
        assertTrue(verifier.contains("dumpsys audio"))
        assertTrue(verifier.contains("dumpsys wallpaper"))
        assertTrue(verifier.contains("DEBUG_SURFACE"))
        assertTrue(verifier.contains("watchFaceId ai.etti.clawhark.face"))
        assertTrue(verifier.contains("requested ClawHark WFF face selection"))
        assertTrue(verifier.contains("selected watch face is not ai.etti.clawhark.face"))
        assertTrue(verifier.contains("mic_hardware_active"))
        assertTrue(verifier.contains("watchface_version_aligned"))
        assertTrue(verifier.contains("detect_app_target_sdk"))
        assertTrue(verifier.contains("targetSdk"))
        assertTrue(verifier.contains("Samsung Health Sensor targetSdk<"))
        assertTrue(verifier.contains("check_runtime_permissions"))
        assertTrue(verifier.contains("check_runtime_battery_profile"))
        assertTrue(verifier.contains("includes current 16h runtime battery profile"))
        assertTrue(verifier.contains("missing runtime battery profile field"))
        assertTrue(verifier.contains("runtime capture profile mismatch chunk_duration_ms != 1800000"))
        assertTrue(verifier.contains("runtime battery profile mismatch"))
        assertTrue(verifier.contains("recording_upload_interval_ms:1800000"))
        assertTrue(verifier.contains("passive_daily_metrics_enabled"))
        assertTrue(verifier.contains("watch5ProUrgentDynamicContextTieLosesToFreshLocalHighHr"))
        assertTrue(verifier.contains("watch5ProUrgentRootDriveTieDoesNotPreemptFreshLocalHighHr"))
        assertTrue(
            verifier.contains(
                """assertEquals(\"selected\", event.getString(\"agent_face_dynamic_context_selection_outcome\"))"""
            )
        )
        assertTrue(
            verifier.contains(
                """assertEquals(\"selected_drive\", event.getString(\"agent_face_priority_selection_outcome\"))"""
            )
        )
        assertTrue(verifier.contains("cmd package check-permission"))
        assertTrue(verifier.contains("package_list_has"))
        assertTrue(verifier.contains("grep -Fxq \"package:${'$'}package_name\""))
        assertTrue(verifier.contains("CLAW_HARK_AUDIO_PACK_PATTERN"))
        assertTrue(verifier.contains("clawhark_audio_context"))
        assertTrue(verifier.contains("dumpsys audio contains exact ClawHark recording client"))
        assertTrue(verifier.contains("dumpsys audio exact ClawHark MIC source confirmed"))
        assertTrue(verifier.contains("permission_check_granted"))
        assertTrue(verifier.contains("\"${'$'}normalized\" == \"granted\""))
        assertTrue(verifier.contains("runtime_artifact_fail_or_warn"))
        assertTrue(verifier.contains("screenshot_png_signature_valid"))
        assertTrue(verifier.contains("could not read files/status/clawhark_status.json"))
        assertTrue(verifier.contains("could not read files/status/health_latest.json"))
        assertTrue(verifier.contains("screenshot capture produced no image bytes"))
        assertTrue(verifier.contains("screenshot capture did not produce a PNG image"))
        assertTrue(verifier.contains("RECORD_AUDIO"))
        assertTrue(verifier.contains("READ_HEART_RATE"))
        assertTrue(verifier.contains("BODY_SENSORS"))
        assertTrue(verifier.contains("Samsung BODY_SENSORS"))
        assertTrue(verifier.contains("ACTIVITY_RECOGNITION"))
        assertTrue(verifier.contains("READ_ADDITIONAL_HEALTH_DATA"))
        assertTrue(verifier.contains("samsung_heart_rate_ibi_supported"))
        assertTrue(verifier.contains("samsung_heart_rate_tracker_started"))
        assertTrue(verifier.contains("samsung_health_sensor_started_tracker_types"))
        assertTrue(verifier.contains("samsung_health_sensor_tracker_start_errors"))
        assertTrue(verifier.contains("WATCH5_REQUIRE_HRV_RUNTIME"))
        assertTrue(verifier.contains("--require-hrv-runtime"))
        assertTrue(verifier.contains("watch5_require_hrv_runtime"))
        assertTrue(verifier.contains("required for Watch5 HRV"))
        assertTrue(verifier.contains("check_samsung_heart_rate_continuous_stream_runtime"))
        assertTrue(verifier.contains("samsung_heart_rate_continuous_ibi_ms"))
        assertTrue(verifier.contains("samsung_heart_rate_continuous_ibi_status"))
        assertTrue(verifier.contains("accepted_samsung_hrv"))
        assertTrue(verifier.contains("did not provide accepted clean RR evidence for HRV"))
        assertFalse(verifier.contains("stress_hrv_weight is lower than heart-rate weight"))
        assertTrue(verifier.contains("samsung_continuous_trackers_disabled_by_policy"))
        assertTrue(verifier.contains("intentionally disabled by 16h battery policy"))
        assertTrue(verifier.contains("validate_samsung_raw_sensor_probe_contract"))
        assertTrue(verifier.contains("check_samsung_raw_sensor_probe_runtime"))
        assertTrue(verifier.contains("samsung_raw_sensor_probe_last"))
        assertTrue(verifier.contains("value_packed_24bit_counts"))
        assertTrue(verifier.contains("requires_samsung_signature_ssensor_permission"))
        assertTrue(verifier.contains("app_target_sdk_int"))
        assertTrue(verifier.contains("samsung_health_sensor_core_permissions"))
        assertTrue(verifier.contains("samsung_health_sensor_advanced_permissions"))
        assertTrue(verifier.contains("samsung_health_sensor_missing_core_permissions"))
        assertTrue(verifier.contains("samsung_health_sensor_missing_advanced_permissions"))
        assertTrue(verifier.contains("samsung_health_connection_error_name"))
        assertTrue(verifier.contains("samsung_health_connection_resolution_available"))
        assertTrue(verifier.contains("screencap -p"))
        assertTrue(verifier.contains("validate_dynamic_context_audit_contract"))
        assertTrue(verifier.contains("DEFAULT_AGENT_PRIORITY = 50"))
        assertTrue(verifier.contains("normal priority 50"))
        assertTrue(verifier.contains("MAX_AGENT_FRESH_FOR_MS = 4 * 60 * 60 * 1000L"))
        assertTrue(verifier.contains("coerceAtMost(MAX_AGENT_FRESH_FOR_MS)"))
        assertTrue(verifier.contains("MIN_AGENT_TAKEOVER_PRIORITY = SOFT_REMINDER_PRIORITY"))
        assertTrue(verifier.contains("priority_below_takeover_threshold"))
        assertTrue(verifier.contains("missing safety-preemption priority audit source"))
        assertTrue(verifier.contains("val preemptedByPresentation = contextCandidate"))
        assertTrue(verifier.contains("val contextSelected = selectedDynamicState?.prioritySource == \"agent\" &&"))
        assertTrue(verifier.contains("val rootSelected = selectedDynamicState?.prioritySource == \"agent\" &&"))
        assertTrue(verifier.contains("val safetyCompetitor = safetyPresentationCompetitorOrNull("))
        assertTrue(verifier.contains("candidateDynamicState"))
        assertTrue(verifier.contains("val legacyRootSafetyCompetitor = safetyPresentationCompetitorOrNull("))
        assertTrue(verifier.contains("rootCandidateState"))
        assertTrue(verifier.contains("safetyPresentationCompetitorForModeOrNull(presentationMode)"))
        assertTrue(verifier.contains("drivePreemptedBySafety"))
        assertTrue(verifier.contains("\"preempted_by_${'$'}safetyToken\""))
        assertTrue(verifier.contains("check_dynamic_context_runtime_audit"))
        assertTrue(verifier.contains("validate_app_apk_identity_and_icons"))
        assertTrue(verifier.contains("validate_watchface_apk_identity"))
        assertTrue(verifier.contains("validate_battery_life_policy_contract"))
        assertTrue(verifier.contains("16-hour battery-life source contract present"))
        assertTrue(verifier.contains("const val TARGET_RUNTIME_MS = 16 * 60 * 60 * 1000L"))
        assertTrue(verifier.contains("\\\"battery_runtime\\\", 1.5"))
        assertTrue(verifier.contains("\\\"dynamic_face\\\", 4.5"))
        assertTrue(verifier.contains("\\\"complication_insight\\\", 4.5"))
        assertTrue(verifier.contains("const val AUDIO_CHUNK_DURATION_MS = 30 * 60 * 1000L"))
        assertTrue(verifier.contains("const val AUDIO_READ_BUFFER_MS = 10 * 1000L"))
        assertTrue(verifier.contains("const val ZERO_AUDIO_REARM_READS = 3"))
        assertTrue(verifier.contains("const val RECORDING_UPLOAD_INTERVAL_MS = MAX_DRIVE_UPLOAD_INTERVAL_MS"))
        assertTrue(verifier.contains("const val MAX_DRIVE_UPLOAD_INTERVAL_MS = 30 * 60 * 1000L"))
        assertTrue(verifier.contains("const val RECORDING_UPLOAD_TRICKLE_INTERVAL_MS = MAX_DRIVE_UPLOAD_INTERVAL_MS"))
        assertTrue(verifier.contains("const val MIC_HEALTH_CHECK_INTERVAL_MS = 15 * 1000L"))
        assertTrue(verifier.contains("const val MIC_HEARTBEAT_INTERVAL_MS = 5 * 60 * 1000L"))
        assertTrue(verifier.contains("const val ROUTINE_MAINTENANCE_INTERVAL_MS = 5 * 60 * 1000L"))
        assertTrue(verifier.contains("const val WATCHDOG_HEALTHY_RESTART_INTERVAL_MS = 10 * 60 * 1000L"))
        assertTrue(verifier.contains("const val WATCHDOG_IMMEDIATE_RESTART_DELAY_MS = 15 * 1000L"))
        assertTrue(verifier.contains("const val CENTER_COMPLICATION_UPDATE_PERIOD_SECONDS = 15 * 60"))
        assertTrue(verifier.contains("const val CENTER_STATUS_VALID_MS = 15 * 60 * 1000L"))
        assertTrue(verifier.contains("const val HEART_RATE_COMPLICATION_UPDATE_PERIOD_SECONDS = 15 * 60"))
        assertTrue(verifier.contains("const val SAMSUNG_HEART_RATE_CONTINUOUS_HRV_ENABLED = true"))
        assertTrue(verifier.contains("const val SAMSUNG_EDA_CONTINUOUS_TRACKING_ENABLED = false"))
        assertTrue(verifier.contains("const val CONTINUOUS_SAMSUNG_HEALTH_SENSOR_TRACKING_ENABLED ="))
        assertTrue(
            verifier.contains(
                "SAMSUNG_HEART_RATE_CONTINUOUS_HRV_ENABLED || SAMSUNG_EDA_CONTINUOUS_TRACKING_ENABLED"
            )
        )
	        assertTrue(verifier.contains("const val SAMSUNG_HEART_RATE_CONTINUOUS_HRV_EMIT_INTERVAL_MS = 5 * 60 * 1000L"))
	        assertTrue(verifier.contains("SAMSUNG_HEART_RATE_CONTINUOUS_DIAGNOSTIC_INTERVAL_MS ="))
	        assertTrue(verifier.contains("const val MOVEMENT_RATE_CONTEXT_MS = 15 * 60 * 1000L"))
	        assertTrue(verifier.contains("fun isMovementRateContextFresh("))
	        assertTrue(verifier.contains("isMovementRateContextFresh(stepsPerMinAtMs, nowMs)"))
	        assertTrue(verifier.contains("const val BIKING_CONTEXT_MS = 2 * 60 * 60 * 1000L"))
	        assertTrue(verifier.contains("fun isBikingContextFresh("))
	        assertTrue(verifier.contains("HealthSignalFreshness.isBikingContextFresh("))
	        assertTrue(verifier.contains("freshActivityContradictsCycling(status, nowMs)"))
	        assertTrue(verifier.contains("HealthSignalFreshness.isMovementRateContextFresh(status.stepsPerMinAtMs, nowMs)"))
	        assertTrue(verifier.contains("INFERRED_CYCLING_MIN_DISTANCE_M_PER_MIN"))
	        assertTrue(verifier.contains("INFERRED_CYCLING_MIN_CALORIES_PER_MIN_WITHOUT_DISTANCE"))
	        assertTrue(verifier.contains("fun isInferredCyclingContext("))
        assertTrue(verifier.contains("Cycling inferred"))
        assertTrue(verifier.contains("CyclingHeartRateZonePolicy.dynamicState(status, nowMs, cyclingZoneTarget)?.let { return it }"))
        assertTrue(verifier.contains("data class DriveDiagnosticSnapshot"))
        assertTrue(verifier.contains("drive_last_error_kind"))
        assertTrue(verifier.contains("DRIVE_ACCOUNT_FIELDS"))
        assertTrue(verifier.contains("private val driveNetworkMutex = Mutex()"))
        assertTrue(verifier.contains("private suspend fun <T> withDriveNetworkSlot("))
        assertTrue(verifier.contains("withDriveNetworkSlot(\\\"health_upload\\\")"))
        assertTrue(verifier.contains("withDriveNetworkSlot(\\\"agent_face_download\\\")"))
        assertTrue(verifier.contains("withDriveNetworkSlot(\\\"investigation_upload\\\")"))
        assertTrue(verifier.contains("data class DriveFileDownloadResult"))
        assertTrue(verifier.contains("cachedFileId: String? = null"))
        assertTrue(verifier.contains("cachedModifiedTime: String? = null"))
        assertTrue(verifier.contains("fields=files(id,name,modifiedTime,size,md5Checksum)"))
        assertTrue(verifier.contains("DriveFileDownloadStatus.NOT_MODIFIED"))
        assertTrue(verifier.contains("markDiagnostic(\\\"agent_face_file_download\\\", \\\"not_modified\\\""))
        assertTrue(verifier.contains("Agent Face background cache contract"))
        assertTrue(verifier.contains("agent_face_background.meta.json"))
        assertTrue(verifier.contains("cachedMetadataForRequest("))
        assertTrue(verifier.contains("readCachedMetadata(filesDir)"))
        assertTrue(verifier.contains("writeCachedMetadata(filesDir, imageName, result)"))
        assertTrue(verifier.contains("drive_account_email"))
        assertTrue(verifier.contains("audioRecord?.read("))
        assertTrue(verifier.contains("byteBuffer.size"))
        assertTrue(verifier.contains("AudioPcmReadPolicy.alignedByteCount(readBytes)"))
        assertTrue(verifier.contains("AudioPcmReadPolicy.hasPartialFrame(readBytes)"))
        assertTrue(verifier.contains("mic hot loop reads direct PCM bytes"))
        assertTrue(verifier.contains("output.write(byteBuffer, 0, byteCount)"))
        assertTrue(verifier.contains("inFlightDurableChunkSnapshots.remove(rawFallback.absolutePath)"))
        assertTrue(verifier.contains("val recordings = storedAudioArtifacts()"))
        assertTrue(verifier.contains("recordings.forEach { it.delete() }"))
        assertTrue(verifier.contains("queueDurablePcmChunkForEncoding("))
        assertTrue(verifier.contains("createDurablePcmSnapshot("))
        assertTrue(verifier.contains("finalizeDurablePcmSnapshot("))
        assertTrue(verifier.contains("ManualRecordingUploadWorker.enqueue(this)"))
        assertTrue(verifier.contains("queueBufferedChunk(finalChunk = true)"))
        assertTrue(verifier.contains("final recovery chunks stay upload-throttled"))
        assertTrue(verifier.contains("forceUpload || finalChunk"))
        assertTrue(verifier.contains("encodePcmWavToAac("))
        assertTrue(verifier.contains("recorder keepalive battery gate"))
        assertTrue(verifier.contains("HEALTHY_BRIDGE_STALE_MS = RecorderBatteryLifePolicy.STATUS_SNAPSHOT_INTERVAL_MS + 2 * 60 * 1000L"))
        assertTrue(verifier.contains("currentMicSilencedBySystem: Boolean = false"))
        assertFalse(verifier.contains("RecorderKeepAlivePolicy.shouldEnsureRecorder(status, nowMs)"))
        assertTrue(verifier.contains("never latches recovery from stale display state"))
        assertTrue(verifier.contains("startForegroundService"))
        assertTrue(verifier.contains("timestampMs = json.optNonNegativeLongOrNull"))
        assertTrue(verifier.contains("battery profile telemetry"))
        assertTrue(verifier.contains("dynamic face event battery emission cap"))
        assertTrue(verifier.contains("complication event battery emission cap"))
        assertTrue(verifier.contains("battery_profile_name"))
        assertTrue(verifier.contains("16h_mic_always_on"))
        assertTrue(verifier.contains("private val driveOperationMutex = Mutex()"))
        assertTrue(verifier.contains("withSerializedDriveOperation(\\\"health-upload\\\")"))
        assertTrue(verifier.contains("withSerializedDriveOperation(\\\"investigation-upload\\\")"))
        assertTrue(verifier.contains("withSerializedDriveOperation(\\\"recording-upload\\\")"))
        assertTrue(verifier.contains("recording_upload_interval_ms"))
        assertTrue(verifier.contains("mic_health_check_interval_ms"))
        assertTrue(verifier.contains("mic_heartbeat_interval_ms"))
        assertTrue(verifier.contains("watchdog_healthy_restart_interval_ms"))
        assertTrue(verifier.contains("passive_daily_metrics_enabled"))
        assertTrue(verifier.contains("accelerometer_movement_summary_enabled"))
        assertTrue(verifier.contains("accelerometer_movement_summary_interval_ms"))
        assertTrue(verifier.contains("health tracker starts accelerometer movement before health permission gates"))
        assertTrue(verifier.contains("health tracker movement-only runtime contract"))
        assertTrue(verifier.contains("const val ACCELEROMETER_MOVEMENT_SUMMARY_ENABLED = true"))
        assertTrue(verifier.contains("samsungContinuousHeartRateOwnsPrimary"))
        assertTrue(verifier.contains("SamsungHealthSensorPolicy.isLikelySamsungDevice()"))
        assertTrue(verifier.contains("passiveHealthMonitoringConfig("))
        assertTrue(verifier.contains("superseded by Samsung HEART_RATE_CONTINUOUS for 16h battery policy"))
        assertTrue(verifier.contains("currentPassiveMonitoringConfig() == passiveConfig"))
        assertTrue(verifier.contains("Passive Health Services listener already matches 16h battery config"))
        assertTrue(verifier.contains("const val PASSIVE_ACTIVITY_MIN_UPDATE_INTERVAL_MS = 15 * 60 * 1000L"))
        assertTrue(verifier.contains("const val REJECTED_ACTIVITY_DIAGNOSTIC_MIN_INTERVAL_MS = 30 * 60 * 1000L"))
        assertTrue(verifier.contains("shouldSkipBatteryProfileActivityUpdate"))
        assertTrue(verifier.contains("shouldSkipBatteryProfileRejectedActivityDiagnostic"))
        assertTrue(verifier.contains("passive_activity_min_update_interval_ms:900000"))
        assertTrue(verifier.contains("rejected_activity_diagnostic_min_interval_ms:1800000"))
        assertTrue(verifier.contains("passive_activity_min_update_interval_ms"))
        assertTrue(verifier.contains("rejected_activity_diagnostic_min_interval_ms"))
        assertTrue(verifier.contains("RecorderBatteryLifePolicy.REJECTED_HEART_RATE_DIAGNOSTIC_MIN_INTERVAL_MS"))
        assertTrue(verifier.contains("RecorderBatteryLifePolicy.REJECTED_ACTIVITY_DIAGNOSTIC_MIN_INTERVAL_MS"))
        assertTrue(verifier.contains("RecorderBatteryLifePolicy.AVAILABILITY_DIAGNOSTIC_MIN_INTERVAL_MS"))
        assertTrue(verifier.contains("DynamicFaceEvent.decisionEmissionSignature"))
        assertTrue(verifier.contains("ComplicationInsightEvent.decisionEmissionSignature"))
        assertTrue(verifier.contains("healthMetricsStore.appendHealthSnapshot("))
        assertTrue(verifier.contains("healthMetricsStore.appendMicHeartbeat("))
        assertTrue(verifier.contains("mic heartbeat proof runs before 15 minute status snapshot throttle"))
        assertTrue(verifier.contains("HealthRuntimeRecoveryPolicy.shouldEnablePortableHeartRateFallback(decision)"))
        assertTrue(verifier.contains("healthMetricsTracker.refreshRuntime("))
        assertTrue(verifier.contains("enablePortableHeartRateFallback = enablePortableHeartRateFallback"))
        assertTrue(verifier.contains("fun refreshRuntime("))
        assertTrue(verifier.contains("adaptivePlan: AdaptiveBatteryPlan = runtimeAdaptiveBatteryPlan"))
        assertTrue(verifier.contains("refreshAdaptiveBatteryPlan(adaptivePlan: AdaptiveBatteryPlan)"))
        assertTrue(verifier.contains("keepPassiveMovementEnabled = runtimeAdaptiveBatteryPlan.keepPassiveMovementEnabled"))
        assertTrue(verifier.contains("startHealthServicesHeartRate(forceFallback = true)"))
        assertTrue(verifier.contains("startRawHeartRateSensorFallback(forceFallback = true)"))
        assertTrue(verifier.contains("samsungHealthSensorTracker.restart("))
        assertTrue(verifier.contains("source_must_order()"))
        assertTrue(verifier.contains("health runtime recovery runs before 15 minute status snapshot throttle"))
        assertTrue(verifier.contains("fun appendHealthSnapshot("))
        assertTrue(verifier.contains("fun appendDriveTransferAttribution("))
        assertTrue(verifier.contains("fun appendMicHeartbeat("))
        assertTrue(verifier.contains("\\\"health_snapshot\\\", 4.5"))
        assertTrue(verifier.contains("\\\"drive_transfer_attribution\\\", 4.5"))
        assertTrue(verifier.contains("\\\"mic_heartbeat\\\", 72.0"))
        assertTrue(verifier.contains("resolve_aapt"))
        assertTrue(verifier.contains("app source applicationId ai.etti.clawhark"))
        assertTrue(verifier.contains("app source label ClawHark"))
        assertTrue(verifier.contains("app source RECORD_AUDIO permission"))
        assertTrue(verifier.contains("app source BODY_SENSORS permission"))
        assertTrue(verifier.contains("app source READ_HEART_RATE permission"))
        assertTrue(verifier.contains("app source Samsung additional health data permission"))
        assertTrue(verifier.contains("app source foreground microphone service permission"))
        assertTrue(verifier.contains("app source recorder foreground service type microphone|health"))
        assertTrue(verifier.contains("app source center provider large-image background support"))
        assertTrue(verifier.contains("app source safe WFF photo background support"))
        assertTrue(verifier.contains("app source center complication 15 minute battery cadence"))
        assertTrue(verifier.contains("app source heart-rate complication 15 minute battery cadence"))
        assertTrue(verifier.contains("read_agent_face_payload_size_bytes"))
        assertTrue(verifier.contains("read_agent_face_payload_sha256"))
        assertTrue(verifier.contains("AGENT_FACE_PAYLOAD_BYTES"))
        assertTrue(verifier.contains("AGENT_FACE_PAYLOAD_SHA256"))
        assertTrue(verifier.contains("packaged launcher icon for"))
        assertTrue(verifier.contains("aapt not found; APK identity verified"))
        assertTrue(verifier.contains("aapt package name ai.etti.clawhark"))
        assertTrue(verifier.contains("watchface source applicationId ai.etti.clawhark.face"))
        assertTrue(verifier.contains("watchface source WFF manifest has no app code"))
        assertTrue(verifier.contains("watchface source declares WFF version"))
        assertTrue(verifier.contains("watchface source heart-rate complication"))
        assertTrue(verifier.contains("watchface source tap opens ClawHark Agent Face"))
        assertTrue(verifier.contains("watchface source non-empty full-face tap target"))
        assertTrue(verifier.contains("watchface source Drive background slot"))
        assertTrue(verifier.contains("watchface source PHOTO_IMAGE background type"))
        assertTrue(verifier.contains("watchface source Drive background image expression"))
        assertTrue(verifier.contains("watchface source neutral fallback background"))
        assertTrue(verifier.contains("AGENT_FACE_BACKGROUND_IMAGES_ENABLED = true"))
        assertTrue(verifier.contains("recorder service bounds Drive background images"))
        assertTrue(verifier.contains("main activity bounds Drive background images"))
        assertTrue(verifier.contains("agent face bounds Drive background images"))
        assertTrue(verifier.contains("center complication serves Drive background images"))
        assertTrue(verifier.contains("stress display current movement veto"))
        assertTrue(verifier.contains("currentContextDisplayBlockers(status, nowMs)"))
        assertTrue(verifier.contains("currentContextDisplayBlockers(latest, nowMs)"))
        assertTrue(verifier.contains("HealthSignalFreshness.hasFreshExerciseContext(status, nowMs)"))
        assertTrue(verifier.contains("latestHasReliableMovementContext(latest, nowMs)"))
        assertTrue(verifier.contains("MovementModePolicy.classify(status, nowMs).suppressesMentalStress"))
        assertTrue(verifier.contains("HealthSignalFreshness.freshUnderlyingMovementContext("))
        assertTrue(verifier.contains("samsungHealthSensorTracker.appendUnsupportedDeviceSnapshot()"))
        assertTrue(verifier.contains("not_samsung_device"))
        assertTrue(verifier.contains("""<Launch target="ai.etti.clawhark/ai.etti.clawhark.AgentFaceActivity" />"""))
        assertTrue(verifier.contains("app install succeeded"))
        assertTrue(verifier.contains("watchface install succeeded"))
        assertTrue(verifier.contains("requested runtime permission grants"))
        assertTrue(verifier.contains("launched MainActivity to start recorder"))
        assertTrue(verifier.contains("install skipped because pre-install verification has"))
        listOf(
            "agent_face_dynamic_context_active",
            "agent_face_dynamic_context_eligible",
            "agent_face_dynamic_context_eligibility_reason",
            "agent_face_dynamic_context_priority_fresh_for_ms",
            "agent_face_dynamic_context_priority_requested_fresh_for_ms",
            "agent_face_dynamic_context_visible_line_count",
            "agent_face_dynamic_context_min_visible_lines",
            "agent_face_dynamic_context_candidate",
            "agent_face_dynamic_context_selected",
            "agent_face_dynamic_context_selection_reason",
            "agent_face_dynamic_context_selection_outcome",
            "agent_face_dynamic_context_min_takeover_priority",
            "agent_face_dynamic_context_priority_margin",
            "agent_face_dynamic_context_priority_future_skew_ms",
            "agent_face_dynamic_context_priority_timestamp_fault",
            "agent_face_dynamic_context_competing_mode",
            "agent_face_dynamic_context_competing_priority",
            "agent_face_dynamic_context_competing_priority_source",
            "agent_face_dynamic_context_competing_protected",
            "dynamic_face_competing_mode",
            "dynamic_face_competing_priority",
            "dynamic_face_competing_priority_source",
            "dynamic_face_competing_priority_margin",
            "complication_dynamic_candidate_mode",
            "complication_dynamic_candidate_priority",
            "complication_dynamic_candidate_priority_source",
            "complication_dynamic_selected_mode",
            "complication_dynamic_selected_priority",
            "complication_dynamic_selected_priority_source",
            "complication_dynamic_competing_mode",
            "complication_dynamic_competing_priority",
            "complication_dynamic_competing_priority_source",
            "complication_dynamic_competing_priority_margin"
        ).forEach { field ->
            assertTrue(verifier.contains(field))
        }
        listOf(
            "ROOT_PRIORITY_FEEDBACK_AUDIT_FIELDS",
            "ROOT_PRIORITY_RUNTIME_AUDIT_FIELDS",
            "AGENT_FACE_SIGNATURE_AUDIT_FIELDS",
            "agent_face_priority_fresh_for_ms",
            "agent_face_priority_requested_fresh_for_ms",
            "agent_face_dynamic_context_priority_requested_fresh_for_ms",
            "agent_face_dynamic_context_priority_decay_per_hour",
            "agent_face_dynamic_context_priority_requested_decay_per_hour",
            "MAX_AGENT_FRESH_FOR_MS",
            "coerceAtMost(MAX_AGENT_FRESH_FOR_MS)",
            "agent_face_priority_decay_per_hour",
            "agent_face_priority_requested_decay_per_hour",
            "agent_face_priority_reason",
            "agent_face_feedback_key",
            "feedback_key_source",
            "feedback_key_generated",
            "agent_face_priority_feedback_schema_version",
            "agent_face_priority_feedback_events",
            "agent_face_dynamic_context_effective_priority",
            "payload.priorityFreshForMs",
            "payload.priorityDecayPerHour",
            "payload.priorityReason",
            "payload.feedbackKey",
            "DynamicFacePriority.effectiveDecayPerHour(requested)",
            "json.put(effectiveKey, effective)",
            "agent_face_decision_signature",
            "agent_face_decision_signature_version",
            "signatureFrom(json)",
            "DECISION_SIGNATURE_VERSION",
            "preempted_by_local",
            "fun isProtectedLocalDynamicState",
            "preemptsNonProtectedLocal",
            "DynamicFaceRules.isProtectedLocalDynamicState",
            "AgentFaceScreenSelector.select",
            "WatchFaceDecisionSelector.select",
            "WatchFaceCenterText.lines(presentation)",
            "AgentFaceScreenText.dynamic",
            "AgentFaceScreenText.drive",
            "AgentFaceAuditFields.putInto",
            "feedbackAuditByTarget",
            "auto feedback",
            "renderDynamicState(screen.state, screen.presentation, payload, status, now)",
            "renderPresentation",
            "priorityAuditText(payload, status, nowMs, presentation)",
            "dynamic screen must keep Sync Drive and recorder toggle reachable",
            "fun decisionSignature(",
            "SIGNATURE_FIELDS.joinToString",
            "AgentFaceAuditFields.decisionSignature(",
            "agentFaceSignature = agentFaceSignature",
            "agentFaceSignature: String? = null",
            "\"agent_face=${'$'}{agentFaceSignature.orEmpty()}\"",
            "validate_agent_face_payload_helper_contract",
            "validate_war_log_analyzer_contract",
            "Watch5 war-log analyzer presets cover 16h soak and priority learning",
            "python3 \"${'$'}analyzer\" --help",
            "--print-watch5-priority-smoke --watch5-priority-smoke-phase selected --smoke-updated-at-ms 1000000",
            "--print-watch5-priority-smoke --watch5-priority-smoke-phase lost --smoke-updated-at-ms 1000000",
            "--print-watch5-protected-priority-smoke --smoke-updated-at-ms 1000000",
            "--print-watch5-priority-tie-smoke --smoke-updated-at-ms 1000000",
            "--print-watch5-root-selected-smoke --smoke-updated-at-ms 1000000",
            "--print-watch5-root-priority-tie-smoke --smoke-updated-at-ms 1000000",
            "--print-watch5-root-mic-preempt-smoke --smoke-updated-at-ms 1000000",
            "Agent Face companion priority helper emits valid contract and Watch5 priority smoke/tie payloads",
            "check_root_priority_runtime_audit",
            "check_priority_feedback_runtime_audit",
            "validate_priority_feedback_runtime_payload",
            "! json_field_present \"${'$'}json\" \"agent_face_priority_base\"",
            "! json_bool_true \"${'$'}json\" \"agent_face_drive_backed\"",
            "check_runtime_battery_profile",
            "must not keep the Agent Face detail screen awake",
            "sample_rate_hz",
            "audio_read_buffer_ms",
            "chunk_duration_ms",
            "aac_bit_rate_bps",
            "recording_upload_interval_ms",
            "recording_upload_strategy",
            "recording_upload_trickle_interval_ms",
            "battery_target_runtime_ms",
            "battery_target_max_drain_percent_per_hour",
            "mic_health_check_interval_ms",
            "mic_heartbeat_interval_ms",
            "routine_maintenance_interval_ms",
            "watchdog_healthy_restart_interval_ms",
            "watchdog_immediate_restart_delay_ms",
            "continuous_health_services_measure_enabled",
            "passive_daily_metrics_enabled",
            "accelerometer_movement_summary_enabled",
            "accelerometerSampleG(",
            "accelerometerMovementActiveReason(",
            "includes Agent Face root-priority decision audit",
            "includes Agent Face priority feedback event audit",
            "priority feedback audit missing",
            "priority feedback audit invalid",
            "WATCH5_16H_SOAK_MAX_HEALTH_EVENTS_PER_HOUR = 300.0",
            "\\\"daily_metric\\\", 4.5",
            "\\\"daily_metric_rejected\\\", 0.0",
            "\\\"heart_rate_source_upgrade\\\", 0.0",
            "\\\"hrv_rmssd\\\", 12.5",
            "\\\"samsung_heart_rate_continuous\\\", 12.5",
            "\\\"motion_summary\\\", 12.5",
            "\\\"stress\\\", 12.5",
            "motion_summary_sample_rate_hz",
            "motion_summary_active_streak_duration_ms",
            "motion_summary_active_reasons",
            "raw_sensor_probe_rows",
            "raw_sensor_probe_value_sensors",
            "\\\"user_activity\\\", 4.5",
            "\\\"user_activity_rejected\\\", 1.0",
            "WATCH5_PRIORITY_LEARNING_KEYS",
            "WATCH5_PRIORITY_LEARNING_EVENTS",
            "root:selected_drive",
            "root:preempted",
            "watch5-root-selected-drive",
            "watch5-root-mic-preempt-priority-100",
            "--require-priority-feedback-key",
            "priority feedback key missing",
            "normalize_preset",
            "--preset",
            "watch5-pro-16h-soak",
            "priority-learning",
            "apply_watch5_priority_learning_preset(args)",
            "agent_face_decision_signature_version != 1",
            "agent_face_priority_feedback_schema_version != 1",
            "agent_face_priority_feedback_events is empty or not an array",
            "event {index} missing decision_signature",
            "event {index} decision_signature does not match agent_face_decision_signature",
            "event {index} decision_signature_version != 1",
            "event {index} missing boolean feedback_key_generated",
            "event {index} unknown feedback_key_source {feedback_key_source}",
            "event {index} feedback_key_generated false for auto_decision_signature",
            "event {index} feedback_key_generated true for companion",
            "event {index} generated feedback_key missing {expected_prefix} prefix",
            "def require_int(event, index, key, *, minimum=None, maximum=None):",
            "def optional_int(event, index, key, *, minimum=None, maximum=None):",
            "def optional_priority_source(event, index, key):",
            "require_int(event, index, \"priority_fresh_for_ms\", minimum=0, maximum=14400000)",
            "event {index} missing integer {key}",
            "event {index} malformed integer {key}",
            "event {index} malformed boolean {key}",
            "event {index} unknown {key} {value}",
            "root priority audit missing"
        ).forEach { field ->
            assertTrue(verifier.contains(field))
        }
        assertTrue(verifier.contains("Agent dynamic-context selection audit contract present in source"))
        assertTrue(verifier.contains("has no Drive-backed Agent dynamic-context audit yet"))
        assertTrue(verifier.contains("includes Agent dynamic-context selection audit"))
        assertTrue(readme.contains("screenshot capture must produce valid PNG image bytes"))
        assertTrue(readme.contains("selected WFF state via `dumpsys wallpaper`"))
        assertTrue(dynamicDoc.contains("screenshot capture must produce valid PNG image bytes"))
        assertTrue(dynamicDoc.contains("selected WFF state from `dumpsys wallpaper`"))
        assertTrue(installGuide.contains("screenshot capture must produce valid PNG image bytes"))
        assertTrue(installGuide.contains("selected WFF state from `dumpsys wallpaper`"))
        assertTrue(skill.contains("screenshot capture must produce valid PNG image bytes"))
        assertTrue(skill.contains("checks `dumpsys wallpaper`"))
        assertTrue(priorityDocs.contains("--watch5-16h-soak"))
        assertTrue(priorityDocs.contains("--watch5-priority-learning"))
        assertTrue(priorityDocs.contains("min-hours 16"))
        assertTrue(priorityDocs.contains("--require-valid-jsonl"))
        assertTrue(priorityDocs.contains("--require-priority-feedback-target-outcome root:selected_drive"))
        assertTrue(priorityDocs.contains("--require-priority-feedback-target-outcome dynamic_context:selected"))
        assertTrue(priorityDocs.contains("--require-priority-feedback-target-outcome dynamic_context:lost_to_local"))
        assertTrue(priorityDocs.contains("--require-priority-feedback-target-outcome root:preempted"))
        assertTrue(priorityDocs.contains("--require-priority-feedback-event dynamic_context:lost_to_local:lost_to_local_heart_rate_high:heart_rate_high:10"))
        assertTrue(priorityDocs.contains("--require-priority-feedback-event dynamic_context:selected:selected:heart_rate_high:0:urgent-weather-tie"))
        assertTrue(priorityDocs.contains("--require-priority-feedback-event root:selected_drive:selected_drive:heart_rate_high:0:urgent-root-tie"))
        assertTrue(priorityDocs.contains("--require-priority-feedback-event dynamic_context:selected:selected:stress_mixed_hrv_high:-17:watch5-priority-smoke-dynamic-protected"))
        assertTrue(priorityDocs.contains("--require-priority-feedback-event dynamic_context:preempted:preempted_by_mic_rearm_required:mic_rearm_required:0:watch5-mic-preempt-priority-100"))
        assertTrue(priorityDocs.contains("--require-priority-feedback-event root:preempted:preempted_by_mic_rearm_required:mic_rearm_required:0:watch5-root-mic-preempt-priority-100"))
        assertTrue(priorityDocs.contains("--require-priority-feedback-competitor-source local"))
        assertTrue(priorityDocs.contains("--require-priority-feedback-competitor-source safety"))
        assertTrue(priorityDocs.contains("--require-priority-feedback-key watch5-root-selected-drive"))
        assertTrue(priorityDocs.contains("--require-priority-feedback-key watch5-priority-smoke-root-selected"))
        assertTrue(priorityDocs.contains("--require-priority-feedback-key watch5-priority-smoke-root-lost"))
        assertTrue(priorityDocs.contains("--require-priority-feedback-key watch5-priority-smoke-root-protected"))
        assertTrue(priorityDocs.contains("--min-priority-feedback-keys 12"))
        assertTrue(priorityDocs.contains("--require-priority-feedback-protected-competitor"))
        assertTrue(priorityDocs.contains("--require-priority-feedback-unprotected-competitor"))
        assertTrue(priorityDocs.contains("--require-priority-feedback-freshness"))
        assertTrue(priorityDocs.contains("--require-priority-feedback-decay"))
        assertTrue(priorityDocs.contains("daily_metric_rejected"))
        assertTrue(priorityDocs.contains("heart_rate_source_upgrade"))
        assertTrue(priorityDocs.contains("target/outcome-mispaired"))
        assertTrue(priorityDocs.contains("decay-missing"))
        assertTrue(priorityDocs.contains("protected-competitor-missing"))
        assertTrue(priorityDocs.contains("explicit dynamic_face smoke"))
        assertTrue(priorityDocs.contains("--print-watch5-root-selected-smoke"))
        assertTrue(priorityDocs.contains("--print-watch5-priority-tie-smoke"))
        assertTrue(priorityDocs.contains("--print-watch5-root-priority-tie-smoke"))
        assertTrue(priorityDocs.contains("--print-watch5-protected-priority-smoke"))
        assertTrue(priorityDocs.contains("--print-watch5-root-mic-preempt-smoke"))
        assertTrue(priorityDocs.contains("--watch5-priority-smoke-phase selected"))
        assertTrue(priorityDocs.contains("--watch5-priority-smoke-phase lost"))
        assertTrue(priorityDocs.contains("root event is correlation-only"))
        assertTrue(priorityDocs.contains("visible-line count"))
        assertTrue(priorityDocs.contains("takeover threshold"))
        assertTrue(priorityDocs.contains("age/freshness/requested-freshness/requested-decay/reason/margin/competitor"))
        assertTrue(skill.contains("`priority_margin` is competitor priority minus effective companion priority"))
        assertTrue(
            skill.contains(
                "`competing_protected=true` means tune the protected rule, timing, or copy " +
                    "instead of simply raising priority"
            )
        )
        assertTrue(priorityDocs.contains("per-feedback-key"))
        assertTrue(priorityDocs.contains("feedback_key_summaries"))
        assertTrue(priorityDocs.contains("auto-vs-companion feedback-key counts"))
        assertTrue(priorityDocs.contains("feedback_key_source=auto_decision_signature"))
        assertTrue(priorityDocs.contains("feedback_key_generated=true"))
        assertTrue(skill.contains("Each `agent_face_priority_feedback_events` item carries its own mode"))
        assertTrue(warLogAnalyzer.contains("competing_protected_events"))
        assertTrue(warLogAnalyzer.contains("competing_unprotected_events"))
        assertTrue(warLogAnalyzer.contains("competing_modes"))
        assertTrue(warLogAnalyzer.contains("event_patterns"))
        assertTrue(warLogAnalyzer.contains("feedback_key_summaries"))
        assertTrue(warLogAnalyzer.contains("generated_keys"))
        assertTrue(warLogAnalyzer.contains("companion_keys"))
        assertTrue(warLogAnalyzer.contains("feedback_key_sources"))
        assertTrue(warLogAnalyzer.contains("feedback_key_summary_count"))
        assertTrue(warLogAnalyzer.contains("--preset"))
        assertTrue(warLogAnalyzer.contains("watch5-pro-16h-soak"))
        assertTrue(warLogAnalyzer.contains("priority-learning"))
        assertTrue(warLogAnalyzer.contains("normalize_preset"))
        assertTrue(warLogAnalyzer.contains("--watch5-16h-soak"))
        assertTrue(warLogAnalyzer.contains("WATCH5_16H_SOAK_MIN_HOURS = 16.0"))
        assertTrue(warLogAnalyzer.contains("--require-health-snapshots"))
        assertTrue(warLogAnalyzer.contains("args.require_health_snapshots = True"))
        assertTrue(warLogAnalyzer.contains("--require-recording-started-health-snapshot"))
        assertTrue(warLogAnalyzer.contains("args.require_recording_started_health_snapshot = True"))
        assertTrue(warLogAnalyzer.contains("health_snapshot_startup_rows"))
        assertTrue(warLogAnalyzer.contains("health_snapshot_periodic_rows"))
        assertTrue(warLogAnalyzer.contains("--require-health-snapshot-runtime-evidence"))
        assertTrue(warLogAnalyzer.contains("args.require_health_snapshot_runtime_evidence = True"))
        assertTrue(warLogAnalyzer.contains("health_snapshot_runtime_rows"))
        assertTrue(warLogAnalyzer.contains("health snapshot runtime evidence incomplete"))
        assertTrue(warLogAnalyzer.contains("periodic health snapshot Samsung stream evidence incomplete"))
        assertTrue(warLogAnalyzer.contains("--require-drive-account-evidence"))
        assertTrue(warLogAnalyzer.contains("args.require_drive_account_evidence = True"))
        assertTrue(warLogAnalyzer.contains("Drive account identity evidence is missing"))
        assertTrue(warLogAnalyzer.contains("--require-drive-manifest-evidence"))
        assertTrue(warLogAnalyzer.contains("args.require_drive_manifest_evidence = True"))
        assertTrue(warLogAnalyzer.contains("Drive manifest verified operation evidence is missing"))
        assertTrue(warLogAnalyzer.contains("--require-agent-executor-evidence"))
        assertTrue(warLogAnalyzer.contains("args.require_agent_executor_evidence = True"))
        assertTrue(warLogAnalyzer.contains("Agent executor evidence is missing"))
        assertTrue(warLogAnalyzer.contains("--require-agent-overlay-audit"))
        assertTrue(warLogAnalyzer.contains("args.require_agent_overlay_audit = True"))
        assertTrue(warLogAnalyzer.contains("Agent overlay audit evidence is missing for non-direct watch execution"))
        assertTrue(warLogAnalyzer.contains("watchface_decision_trace_rows"))
        assertTrue(warLogAnalyzer.contains("watchface_decision_trace_battery_runtime_rows"))
        assertTrue(warLogAnalyzer.contains("watchface_decision_trace_dynamic_face_missing"))
        assertTrue(warLogAnalyzer.contains("--require-agent-update-bundle"))
        assertTrue(warLogAnalyzer.contains("args.require_agent_update_bundle = True"))
        assertTrue(warLogAnalyzer.contains("Agent update bundle cadence incomplete"))
        assertTrue(warLogAnalyzer.contains("--require-mic-contract-executor-evidence"))
        assertTrue(warLogAnalyzer.contains("args.require_mic_contract_executor_evidence = True"))
        assertTrue(warLogAnalyzer.contains("mic contract never proves active capture"))
        assertTrue(warLogAnalyzer.contains("--require-adaptive-battery-executor-evidence"))
        assertTrue(warLogAnalyzer.contains("adaptive battery evidence never preserves always-on mic"))
        assertTrue(warLogAnalyzer.contains("--require-capability-profile-executor-evidence"))
        assertTrue(warLogAnalyzer.contains("capability profile executor evidence is incomplete"))
        assertTrue(warLogAnalyzer.contains("--require-physiology-executor-evidence"))
        assertTrue(warLogAnalyzer.contains("personal physiology executor evidence is missing"))
        assertTrue(warLogAnalyzer.contains("--require-movement-mode-executor-evidence"))
        assertTrue(warLogAnalyzer.contains("movement mode source evidence is missing"))
        assertTrue(warLogAnalyzer.contains("agent_executor_health_snapshot_rows"))
        assertTrue(warLogAnalyzer.contains("\"health_snapshot\", 4.5"))
        assertTrue(warLogAnalyzer.contains("\"drive_manifest\", 4.5"))
        assertTrue(warLogAnalyzer.contains("\"drive_transfer_attribution\", 4.5"))
        assertTrue(warLogAnalyzer.contains("\"agent_overlay_audit\", 4.5"))
        assertTrue(warLogAnalyzer.contains("\"agent_update_bundle\", 4.5"))
        assertTrue(warLogAnalyzer.contains("health_snapshot_rows"))
        assertTrue(warLogAnalyzer.contains("apply_watch5_16h_soak_preset"))
        assertTrue(warLogAnalyzer.contains("inferred_cycling_candidate_rows"))
        assertTrue(warLogAnalyzer.contains("motion_summary_sample_rate_hz"))
        assertTrue(warLogAnalyzer.contains("motion_summary_active_streak_duration_ms"))
        assertTrue(warLogAnalyzer.contains("motion_summary_active_reasons"))
        assertTrue(warLogAnalyzer.contains("raw_sensor_probe_rows"))
        assertTrue(warLogAnalyzer.contains("raw_sensor_probe_value_sensors"))
        assertTrue(warLogAnalyzer.contains("stress_movement_blocked_rows"))
        assertTrue(warLogAnalyzer.contains("--require-movement-evidence"))
        assertTrue(warLogAnalyzer.contains("--require-movement-rate-evidence"))
        assertTrue(warLogAnalyzer.contains("--require-cycling-evidence"))
        assertTrue(warLogAnalyzer.contains("--require-hrv-evidence"))
        assertTrue(warLogAnalyzer.contains("--require-accepted-hrv"))
        assertTrue(warLogAnalyzer.contains("--require-samsung-ibi-packets"))
        assertTrue(warLogAnalyzer.contains("--require-stress-model-evidence"))
        assertTrue(warLogAnalyzer.contains("--require-stress-hrv-evidence"))
        assertTrue(warLogAnalyzer.contains("--require-stress-eda-evidence"))
        assertTrue(warLogAnalyzer.contains("args.require_samsung_heart_rate_tracker_started = True"))
        assertTrue(warLogAnalyzer.contains("args.require_samsung_ibi_packets = True"))
        assertTrue(warLogAnalyzer.contains("args.require_accepted_hrv = True"))
        assertTrue(warLogAnalyzer.contains("args.require_stress_hrv_evidence = True"))
        assertTrue(warLogAnalyzer.contains("HEART_RATE_CONTINUOUS tracker started"))
        assertTrue(warLogAnalyzer.contains("heart_rate_continuous_ibi_packet_rows"))
        assertTrue(warLogAnalyzer.contains("hrv_component_rows"))
        assertTrue(warLogAnalyzer.contains("hrv_scored_component_rows"))
        assertTrue(warLogAnalyzer.contains("scored stress HRV component evidence is missing"))
        assertTrue(warLogAnalyzer.contains("stress EDA component evidence is missing"))
        assertTrue(warLogAnalyzer.contains("--watch5-priority-learning"))
        assertTrue(warLogAnalyzer.contains("WATCH5_PRIORITY_LEARNING_MIN_KEYS = 12"))
        assertTrue(warLogAnalyzer.contains("at least 12 feedback keys"))
        assertTrue(warLogAnalyzer.contains("WATCH5_PRIORITY_LEARNING_KEYS"))
        assertTrue(warLogAnalyzer.contains("WATCH5_PRIORITY_LEARNING_COMPETITOR_SOURCES"))
        assertTrue(warLogAnalyzer.contains("apply_watch5_priority_learning_preset"))
        assertTrue(warLogAnalyzer.contains("--require-priority-feedback-key"))
        assertTrue(warLogAnalyzer.contains("--require-priority-feedback-event"))
        assertTrue(warLogAnalyzer.contains("--require-priority-feedback-protected-competitor"))
        assertTrue(warLogAnalyzer.contains("--require-priority-feedback-unprotected-competitor"))
        assertTrue(warLogAnalyzer.contains("--require-priority-feedback-competitor-source"))
        assertTrue(warLogAnalyzer.contains("--require-priority-feedback-freshness"))
        assertTrue(warLogAnalyzer.contains("--require-priority-feedback-decay"))
        assertTrue(warLogAnalyzer.contains("--require-priority-feedback-requested-freshness"))
        assertTrue(warLogAnalyzer.contains("competing_priority_sources"))
        assertTrue(warLogAnalyzer.contains("events_with_priority_freshness"))
        assertTrue(warLogAnalyzer.contains("events_with_requested_freshness"))
        assertTrue(warLogAnalyzer.contains("events_with_priority_decay"))
        assertTrue(warLogAnalyzer.contains("priority feedback events missing effective freshness windows"))
        assertTrue(warLogAnalyzer.contains("priority feedback events missing effective decay rates"))
        assertTrue(warLogAnalyzer.contains("priority feedback event missing"))
        assertTrue(warLogAnalyzer.contains("priority feedback competitor source missing"))
        assertTrue(warLogAnalyzer.contains("priority feedback protected competitor is missing"))
        assertTrue(installGuide.contains("watch5_pro_predeploy.sh --serial \"${'$'}SERIAL\" --install"))
        assertTrue(dynamicDoc.contains("watch5_pro_predeploy.sh --serial \"${'$'}SERIAL\" --install"))
        assertTrue(skill.contains("watch5_pro_predeploy.sh --serial \"${'$'}SERIAL\" --install"))
        assertTrue(readme.contains("samsung_health_connection_error_code"))
        assertTrue(readme.contains("samsung_heart_rate_tracker_started"))
        assertTrue(readme.contains("Samsung tracker startup failures and runtime `onError` callbacks remain Drive-visible"))
        assertTrue(readme.contains("Samsung Health Platform developer mode"))
        assertTrue(readme.contains("SDK_POLICY_ERROR"))
        assertTrue(installGuide.contains("HealthTrackerException"))
        assertTrue(installGuide.contains("Samsung Health Platform developer mode"))
        assertTrue(installGuide.contains("SDK_POLICY_ERROR"))
        assertTrue(dynamicDoc.contains("samsung_health_connection_error_name"))
        assertTrue(support.contains("HealthTrackerException"))
        assertTrue(support.contains("samsung_health_connection_error_name"))
        assertTrue(support.contains("samsung_health_sensor_started_tracker_types"))
        assertTrue(support.contains("Samsung Health Platform developer mode"))
        assertTrue(support.contains("SDK_POLICY_ERROR"))
        assertTrue(supportedDevices.contains("Samsung Health Platform developer mode"))
        assertTrue(supportedDevices.contains("SDK_POLICY_ERROR"))
        assertTrue(skill.contains("Samsung tracker startup failures and runtime `onError` callbacks must become Drive-visible"))
        assertTrue(skill.contains("samsung_health_connection_error_code"))
        assertTrue(skill.contains("samsung_heart_rate_tracker_started"))
        assertTrue(skill.contains("Samsung Health Platform developer mode"))
        assertTrue(skill.contains("SDK_POLICY_ERROR"))
        assertTrue(libsReadme.contains("samsung_health_sensor_tracker_start_errors"))
        assertTrue(libsReadme.contains("runtime tracker errors"))

        assertTrue(payloadHelper.contains("--dynamic-priority-fresh-for-ms"))
        assertTrue(payloadHelper.contains("--dynamic-priority-decay-per-hour"))
        assertTrue(payloadHelper.contains("--dynamic-priority-reason"))
        assertTrue(payloadHelper.contains("--dynamic-feedback-key"))
        assertTrue(payloadHelper.contains("--print-contract"))
        assertTrue(payloadHelper.contains("--print-watch5-priority-smoke"))
        assertTrue(payloadHelper.contains("--print-watch5-protected-priority-smoke"))
        assertTrue(payloadHelper.contains("--print-watch5-priority-tie-smoke"))
        assertTrue(payloadHelper.contains("--print-watch5-root-selected-smoke"))
        assertTrue(payloadHelper.contains("--print-watch5-root-priority-tie-smoke"))
        assertTrue(payloadHelper.contains("--print-watch5-root-mic-preempt-smoke"))
        assertTrue(payloadHelper.contains("--watch5-priority-smoke-phase"))
        assertTrue(payloadHelper.contains("WATCH5_PRIORITY_SMOKE_PHASES"))
        assertTrue(payloadHelper.contains("watch5-priority-smoke-dynamic-selected"))
        assertTrue(payloadHelper.contains("watch5-priority-smoke-dynamic-lost"))
        assertTrue(payloadHelper.contains("watch5-priority-smoke-dynamic-protected"))
        assertTrue(payloadHelper.contains("--smoke-updated-at-ms"))
        assertTrue(payloadHelper.contains("watch5_priority_smoke_payload"))
        assertTrue(payloadHelper.contains("watch5_protected_priority_smoke_payload"))
        assertTrue(payloadHelper.contains("watch5_priority_tie_smoke_payload"))
        assertTrue(payloadHelper.contains("watch5_root_selected_drive_smoke_payload"))
        assertTrue(payloadHelper.contains("watch5_root_priority_tie_smoke_payload"))
        assertTrue(payloadHelper.contains("watch5_root_mic_preempt_smoke_payload"))
        assertTrue(payloadHelper.contains("clawhark_agent_face_priority_contract"))
        assertTrue(payloadHelper.contains("agent_face_priority_feedback_events"))
        assertTrue(payloadHelper.contains("feedback_event_required_fields"))
        assertTrue(payloadHelper.contains("feedback_event_decision_signature_source"))
        assertTrue(payloadHelper.contains("feedback_event_decision_signature_version"))
        assertTrue(payloadHelper.contains("\"mode\""))
        assertTrue(payloadHelper.contains("\"visible_line_count\""))
        assertTrue(payloadHelper.contains("\"min_visible_lines\""))
        assertTrue(payloadHelper.contains("\"min_takeover_priority\""))
        assertTrue(payloadHelper.contains("\"competing_protected\""))
        assertTrue(payloadHelper.contains("--priority-reason"))
        assertTrue(payloadHelper.contains("--feedback-key"))
        assertTrue(payloadHelper.contains("--priority-fresh-for-ms"))
        assertTrue(payloadHelper.contains("--priority-decay-per-hour"))
        assertTrue(payloadHelper.contains("--cycling-zone-2-low-bpm"))
        assertTrue(payloadHelper.contains("--cycling-zone-2-high-bpm"))
        assertTrue(payloadHelper.contains("validate_cycling_zone_target"))
        assertTrue(payloadHelper.contains("\"cycling_zone_2_low_bpm\""))
        assertTrue(payloadHelper.contains("\"cycling_zone_2_high_bpm\""))
        assertTrue(payloadHelper.contains("def priority_value"))
        assertTrue(payloadHelper.contains("PRIORITY_ALIAS_VALUES"))
        assertTrue(payloadHelper.contains("PRIORITY_ALIASES"))
        assertTrue(payloadHelper.contains("\"debug\": 1"))
        assertTrue(payloadHelper.contains("\"background\": 10"))
        assertTrue(payloadHelper.contains("\"low\": 25"))
        assertTrue(payloadHelper.contains("\"important\": 80"))
        assertTrue(payloadHelper.contains("validate_payload_structure"))
        assertTrue(payloadHelper.contains("require_object"))
        assertTrue(payloadHelper.contains("canonical_bool"))
        assertTrue(payloadHelper.contains("for key in (\"takeover\", \"minimal\")"))
        assertTrue(payloadHelper.contains("normalize_priority_fields"))
        assertTrue(payloadHelper.contains("validate_alias_conflicts"))
        assertTrue(payloadHelper.contains("reject_duplicate_aliases"))
        assertTrue(payloadHelper.contains("ROOT_ALIAS_GROUPS"))
        assertTrue(payloadHelper.contains("DYNAMIC_ALIAS_GROUPS"))
        assertTrue(payloadHelper.contains("clamp_priority"))
        assertTrue(payloadHelper.contains("non_negative_int_arg"))
        assertTrue(payloadHelper.contains("non_negative_float_arg"))
        assertTrue(payloadHelper.contains("finite_float_arg"))
        assertTrue(payloadHelper.contains("validate_payload_numeric_fields"))
        assertTrue(payloadHelper.contains("coerce_non_negative_integer"))
        assertTrue(payloadHelper.contains("coerce_finite_float"))
        assertTrue(payloadHelper.contains("\"background_image\", \"backgroundImage\", \"background_image_file\", \"backgroundImageFile\""))
        assertTrue(payloadHelper.contains("parser.add_argument(\"--dynamic-priority\")"))
        assertTrue(!payloadHelper.contains("parser.add_argument(\"--dynamic-priority\", type=int)"))
        assertTrue(payloadHelper.contains("\"priority_fresh_for_ms\""))
        assertTrue(payloadHelper.contains("\"priority_decay_per_hour\""))
        assertTrue(payloadHelper.contains("\"priority_reason\""))
        assertTrue(payloadHelper.contains("\"feedback_key\""))
        assertTrue(agentFacePayloadSource.contains("validateAliasConflicts"))
        assertTrue(agentFacePayloadSource.contains("validatePayloadStructure"))
        assertTrue(agentFacePayloadSource.contains("validateItemsStructure"))
        assertTrue(agentFacePayloadSource.contains("validateRootNumericFields"))
        assertTrue(agentFacePayloadSource.contains("validateItemNumericFields"))
        assertTrue(agentFacePayloadSource.contains("validateDynamicNumericFields"))
        assertTrue(agentFacePayloadSource.contains("parseNonNegativeLongValue"))
        assertTrue(agentFacePayloadSource.contains("parseFiniteDoubleValue"))
        assertTrue(agentFacePayloadSource.contains("optCompanionBoolean(\"takeover\", true)"))
        assertTrue(agentFacePayloadSource.contains("optCompanionBoolean(\"minimal\", false)"))
        assertTrue(agentFacePayloadSource.contains("requireSingleAlias"))
        assertTrue(agentFacePayloadSource.contains("requireObjectIfPresent(\"dynamic_face\", \"payload.dynamic_face\")"))
        assertTrue(agentFacePayloadSource.contains("requireObjectIfPresent(\"dynamicFace\", \"payload.dynamicFace\")"))
        assertTrue(agentFacePayloadSource.contains("requireArrayIfPresent(\"items\", \"payload.items\")"))
        assertTrue(agentFacePayloadSource.contains("items[\$index] string must not be blank"))
        assertTrue(agentFacePayloadSource.contains("items[\$index] must be a string or JSON object"))
        assertTrue(agentFacePayloadSource.contains("items[\$index].text must not be blank"))
        assertTrue(agentFacePayloadSource.contains("arrayOf(\"dynamic_face\", \"dynamicFace\")"))
        assertTrue(agentFacePayloadSource.contains("arrayOf(\"priority_fresh_for_ms\", \"priorityFreshForMs\")"))
        assertTrue(agentFacePayloadSource.contains("arrayOf(\"feedback_key\", \"feedbackKey\", \"priority_feedback_key\", \"priorityFeedbackKey\")"))
        assertTrue(agentFacePayloadSource.contains("arrayOf(\"cycling_zone_2_low_bpm\", \"cyclingZone2LowBpm\")"))
        assertTrue(agentFacePayloadSource.contains("arrayOf(\"cycling_zone_2_high_bpm\", \"cyclingZone2HighBpm\")"))
        assertTrue(agentFacePayloadSource.contains("validateCyclingZoneTarget"))
        assertTrue(agentFacePayloadSource.contains("optCyclingZoneTarget"))
        assertTrue(agentFacePayloadSource.contains("validatePriorityField(\"payload\", \"priority\")"))
        assertTrue(agentFacePayloadSource.contains("validatePriorityField(\"dynamic_face\", \"priority\")"))
        assertTrue(agentFacePayloadSource.contains("DynamicFacePriority.isValidCompanionPriorityValue(value)"))
        val agentFaceSaveFunction = agentFaceStoreSource.substring(
            agentFaceStoreSource.indexOf("fun save(rawJson: String)"),
            agentFaceStoreSource.indexOf("private fun driveMarkerForSavedPayload")
        )
        assertTrue(
            agentFaceSaveFunction.indexOf("val payload = try") <
                agentFaceSaveFunction.indexOf("payloadFile.writeTextAtomically(normalizedJson)")
        )
        assertTrue(agentFaceSaveFunction.contains("AgentFacePayload.normalizedJsonObjectText(rawJson)"))
        assertTrue(agentFaceSaveFunction.contains("AgentFacePayloadDriveContract.requirePublishable"))
        assertTrue(agentFaceSaveFunction.contains("recordRejection(rawJson, syncedAtMs, e)"))
        assertFalse(agentFaceSaveFunction.contains("payloadFile.delete()"))
        assertFalse(agentFaceSaveFunction.contains("markerFile.delete()"))

        assertTrue(priorityDocs.contains("1-100"))
        assertTrue(priorityDocs.contains("mild HR 101"))
        assertTrue(priorityDocs.contains("Agent priority 80"))
        assertTrue(priorityDocs.contains("protected local modes"))
        assertTrue(priorityDocs.contains("urgent"))
        assertTrue(priorityDocs.contains("critical"))
        assertTrue(priorityDocs.contains("debug` / `audit` = 1"))
        assertTrue(priorityDocs.contains("background` / `info` / `nice_to_know` / `fyi` = 10"))
        assertTrue(priorityDocs.contains("low` / `soft` = 25"))
        assertTrue(priorityDocs.contains("priority_below_takeover_threshold"))
        assertTrue(priorityDocs.contains("agent_face_dynamic_context_min_takeover_priority"))
        assertTrue(priorityDocs.contains("normal Agent default priority of 50"))
        assertTrue(priorityDocs.contains("Missing priorities use the normal Agent default priority of 50"))
        assertTrue(
            priorityDocs.contains(
                "malformed priorities such as unknown labels, booleans, fractional numbers, non-finite numbers, or objects are rejected"
            )
        )
        assertTrue(priorityDocs.contains("malformed root or dynamic priority values"))
        assertTrue(priorityDocs.contains("`important` = 80"))
        assertTrue(priorityDocs.contains("priorityFeedbackKey"))
        assertTrue(priorityDocs.contains("agent_face_priority_feedback_events"))
        assertTrue(priorityDocs.contains("competing_protected"))
        assertTrue(priorityDocs.contains("agent_face_dynamic_context_competing_protected"))
        assertTrue(priorityDocs.contains("agent_face_updated_at_source"))
        assertTrue(priorityDocs.contains("drive_sync_marker"))
        assertTrue(priorityDocs.contains("agent_face_priority_fresh_for_ms"))
        assertTrue(priorityDocs.contains("agent_face_priority_requested_fresh_for_ms"))
        assertTrue(priorityDocs.contains("4 hours"))
        assertTrue(priorityDocs.contains("full-strength indefinitely"))
        assertTrue(priorityDocs.contains("agent_face_priority_decay_per_hour"))
        assertTrue(priorityDocs.contains("agent_face_priority_reason"))
        assertTrue(priorityDocs.contains("agent_face_feedback_key"))
        assertTrue(priorityDocs.contains("cycling_zone_2_low_bpm"))
        assertTrue(priorityDocs.contains("cycling_zone_2_high_bpm"))
        assertTrue(priorityDocs.contains("agent_face_cycling_zone_2_low_bpm"))
        assertTrue(priorityDocs.contains("self-contained"))
        assertTrue(priorityDocs.contains("selected/candidate"))
        assertTrue(priorityDocs.contains("minimum visible lines"))
        assertTrue(priorityDocs.contains("--require-priority-feedback-embedded-signatures"))
        assertTrue(priorityDocs.contains("--require-priority-feedback-embedded-decision-signature-version 1"))
        assertTrue(priorityDocs.contains("feedback-correlated without explicit `dynamic_face`"))
        assertTrue(priorityDocs.contains("dynamic_face_competing_mode"))
        assertTrue(priorityDocs.contains("complication_dynamic_candidate_*"))
        assertTrue(priorityDocs.contains("complication_dynamic_competing_*"))
        assertTrue(priorityDocs.contains("arbitration-aware decision signature"))
        assertTrue(priorityDocs.contains("Agent 78 beat local HR 64"))
        assertTrue(priorityDocs.contains("competing local or safety priority minus effective Agent priority"))
        assertTrue(priorityDocs.contains("duplicate alias spellings"))
        assertTrue(priorityDocs.contains("watch parser"))
        assertTrue(priorityDocs.contains("payload error"))
        assertTrue(priorityDocs.contains("non-object `dynamic_face`"))
        assertTrue(priorityDocs.contains("non-array `items`"))
        assertTrue(priorityDocs.contains("blank item strings"))
        assertTrue(priorityDocs.contains("non-object/non-string item entries"))
        assertTrue(priorityDocs.contains("takeover/minimal strings to booleans"))
        assertTrue(priorityDocs.contains("malformed `takeover` / `minimal`"))
        assertTrue(priorityDocs.contains("malformed root/dynamic priority fields"))
        assertTrue(priorityDocs.contains("malformed root/dynamic priority freshness and decay fields"))
        assertTrue(priorityDocs.contains("silently changing priority behavior"))
        assertTrue(!priorityDocs.contains("unknown or fractional values fall back"))
        assertTrue(!priorityDocs.contains("unknown labels fall back"))
        assertTrue(!priorityDocs.contains("fall back to the normal Agent default priority"))
        assertTrue(!priorityDocs.contains("Missing `updated_at_ms` disables decay"))
        assertTrue(!priorityDocs.contains("cap priority at 67"))
        assertTrue(!priorityDocs.contains("1-67"))
        assertTrue(!priorityDocs.contains("maximum-priority Agent weather/commute copy"))
        assertTrue(!priorityDocs.contains("must beat even maximum-priority Agent"))
    }

    @Test
    fun agentWatchfaceDocsKeepStressAndUploadAuditOnly() {
        val docs = listOf(
            File("../docs/WATCH_APP_REFERENCE.md"),
            File("../docs/DYNAMIC_WATCHFACE.md"),
            File("../docs/OPERATOR_RUNBOOK.md"),
            File("../docs/WATCH_SUPPORT.md"),
            File("../docs/AGENT_EXECUTOR_ARCHITECTURE.md"),
            File("../skills/clawhark-watch/SKILL.md")
        ).joinToString("\n") { it.readText() }

        assertTrue(
            docs.contains("priority-100 Agent payload can own the face over stress-only context")
        )
        assertTrue(docs.contains("stress-only context is not protected"))
        assertTrue(docs.contains("Routine upload/backlog state is audit-only"))
        assertTrue(
            docs.contains(
                "Drive upload uses a 30-minute trickle ceiling for recording, health, investigation, and Agent Face work"
            )
        )
        assertTrue(docs.contains("low-battery safety"))

        listOf(
            "Protected local modes still always win: mic/recorder recovery, biking/exercise HR, critical HR, and high stress.",
            "Protected local modes always win: mic/recorder recovery, biking/exercise HR, critical HR, and high stress.",
            "protected high stress/critical HR/exercise",
            "uses protected high-stress priority",
            "Agent never hides recording or health upload warnings",
            "Agent dynamic context must yield to recording/health upload warnings",
            "Agent dynamic context yields to active recorder/health upload warnings",
            "yield to upload warnings after selection",
            "If no upload warning is active",
            "upload warnings override normal Drive content",
            "recorder/mic/upload safety surfaces",
            "mic/upload safety competitors",
            "upload/recording safety UI",
            "a mic, recorder, upload, or other preempting presentation",
            "recording-upload warnings win first; health-upload warnings win before stress/words",
            "recording uploads are normally every 16 hours, health uploads are normally hourly, investigation uploads are normally hourly",
            "chunks stay local until the 16-hour battery-life upload window"
        ).forEach { stalePhrase ->
            assertFalse("Stale Agent watchface doc phrase remains: $stalePhrase", docs.contains(stalePhrase))
        }
    }

    @Test
    fun manifestKeepsMicrophoneForegroundServiceAndWffSafeProvider() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        val watchface = File("../watchface/src/main/res/raw/watchface.xml").readText()
        val watchfaceManifest = File("../watchface/src/main/AndroidManifest.xml").readText()
        val complicationSource = File("src/main/java/ai/etti/clawhark/RecordingComplicationService.kt").readText()
        val heartRateComplicationSource = File("src/main/java/ai/etti/clawhark/HeartRateComplicationService.kt").readText()
        val stressComplicationSource = File("src/main/java/ai/etti/clawhark/StressComplicationService.kt").readText()
        val heartRatePresentationSource = File("src/main/java/ai/etti/clawhark/HeartRatePresentation.kt").readText()
        val complicationFreshnessSource = File("src/main/java/ai/etti/clawhark/ComplicationFreshnessPolicy.kt").readText()
        val agentWatchFaceSource = File("src/main/java/ai/etti/clawhark/AgentWatchFaceService.kt").readText()
        val statusPresentationSource = File("src/main/java/ai/etti/clawhark/WatchFaceStatusPresentation.kt").readText()
        val watchFaceDecisionSource = File("src/main/java/ai/etti/clawhark/WatchFaceDecision.kt").readText()
        val dynamicFaceEventSource = File("src/main/java/ai/etti/clawhark/DynamicFaceEvent.kt").readText()
        val agentFaceStoreSource = File("src/main/java/ai/etti/clawhark/AgentFaceStore.kt").readText()
        val readme = File("../docs/WATCH_APP_REFERENCE.md").readText()
        val installGuide = File("../docs/AGENT_INSTALL.md").readText()
        val skill = File("../skills/clawhark-watch/SKILL.md").readText()
        val minimalRenderFunction = agentWatchFaceSource.substring(
            agentWatchFaceSource.indexOf("private fun renderMinimalDynamicState("),
            agentWatchFaceSource.indexOf("private fun readStatus()")
        )

        assertTrue(manifest.contains("android:foregroundServiceType=\"microphone|health\""))
        assertTrue(manifest.contains("android.permission.FOREGROUND_SERVICE_MICROPHONE"))
        assertTrue(manifest.contains("android.permission.FOREGROUND_SERVICE_HEALTH"))
        assertTrue(manifest.contains("<queries>"))
        assertTrue(manifest.contains("<package android:name=\"ai.etti.clawhark.face\" />"))
        assertTrue(manifest.contains("android.support.wearable.complications.SAFE_WATCH_FACES"))
        assertTrue(manifest.contains("com.google.wear.watchface.runtime"))
        assertTrue(manifest.contains("HeartRateComplicationService"))
        assertTrue(manifest.contains("StressComplicationService"))
        assertTrue(manifest.contains("ClawHark avg stress"))
        assertTrue(manifest.contains("DEFAULT_CONFIG_SUPPORTED"))
        assertTrue(manifest.contains("android:value=\"SHORT_TEXT,LONG_TEXT,PHOTO_IMAGE\""))
        assertTrue(manifest.contains("android:value=\"SHORT_TEXT,LONG_TEXT,RANGED_VALUE,LARGE_IMAGE\""))
        assertTrue(watchfaceManifest.contains("RECEIVE_COMPLICATION_DATA"))
        assertTrue(watchface.contains("RecordingComplicationService"))
        assertTrue(watchface.contains("HeartRateComplicationService"))
        assertTrue(watchface.contains("StressComplicationService"))
        assertTrue(watchface.contains("ClawHarkHeartRate"))
        assertTrue(watchface.contains("ClawHarkStress"))
        assertTrue(watchface.contains("[BATTERY_PERCENT]"))
        assertTrue(watchface.contains("name=\"Battery\""))
        // Battery sits on the bottom line, between heart rate and stress, so the text
        // block owns everything between the time and that line.
        assertTrue(watchface.contains("<PartText x=\"181\" y=\"392\" width=\"88\" height=\"28\" name=\"Battery\">"))
        assertTrue(watchface.contains("<![CDATA[%d%%]]>"))
        assertTrue(watchface.contains("<![CDATA[LOW %d%%]]>"))
        assertTrue(!watchface.contains("BAT %d"))
        assertTrue(watchface.contains("x=\"92\" y=\"392\" width=\"84\" height=\"28\""))
        assertTrue(watchface.contains("x=\"274\" y=\"392\" width=\"84\" height=\"28\""))
        assertTrue(!watchface.contains("[HEART_RATE]"))
        assertTrue(!watchface.contains("HeartRateAttention"))
        assertTrue(!watchface.contains("HeartRateHigh"))
        assertTrue(watchface.contains("supportedTypes=\"LONG_TEXT SHORT_TEXT\""))
        assertTrue(watchface.contains("isCustomizable=\"false\""))
        assertTrue(watchface.contains("x=\"40\" y=\"104\" width=\"370\" height=\"284\""))
        assertTrue(watchface.contains("<BoundingRoundBox x=\"0\" y=\"0\" width=\"370\" height=\"284\" cornerRadius=\"24\" />"))
        assertTrue(watchface.contains("<PartText x=\"28\" y=\"50\" width=\"314\" height=\"228\">"))
        assertTrue(watchface.contains("<Text align=\"CENTER\" ellipsis=\"TRUE\" maxLines=\"8\" isAutoSize=\"TRUE\">"))
        assertTrue(watchface.contains("<PartText x=\"28\" y=\"4\" width=\"314\" height=\"44\">"))
        assertTrue(watchface.contains("<Parameter expression=\"[COMPLICATION.TITLE]\" />"))
        assertTrue(watchface.contains("<Font family=\"SYNC_TO_DEVICE\" size=\"27\" color=\"#ffffffff\">"))
        // Plain black-and-white face: every text colour is white and there are
        // no tinted panels, pills, accent bars, or divider lines.
        val fontColors = Regex("""<Font [^>]*color="(#[0-9a-fA-F]{8})"""").findAll(watchface).map { it.groupValues[1] }.toList()
        assertTrue(fontColors.isNotEmpty())
        assertTrue("WFF text must be white: $fontColors", fontColors.all { it == "#ffffffff" })
        listOf("StatusAccent", "StatusDivider", "TimeAccent", "TimePanel", "InfoPanel", "HeartRatePill", "StressPill", "BatteryPill")
            .forEach { assertTrue("WFF must not draw $it", !watchface.contains("name=\"$it\"")) }
        assertTrue(!watchface.contains("<RoundRectangle"))
        assertTrue(!watchface.contains("#ffb54d43"))
        assertTrue(!watchface.contains("#ff121b24"))
        assertTrue(watchface.contains("isAutoSize=\"TRUE\""))
        assertTrue(watchface.indexOf("</Group>") < watchface.indexOf("<ComplicationSlot"))
        assertTrue(watchface.contains("""<Launch target="ai.etti.clawhark/ai.etti.clawhark.AgentFaceActivity" />"""))
        assertTrue(!watchface.contains("TapForDetails"))
        assertTrue(!watchface.contains("ClawHark live"))
        assertTrue(!watchface.contains("Tap for ClawHark"))
        assertTrue(!watchface.contains("Live prompt inside"))
        assertTrue(!watchface.contains("Latest context in app"))
        assertTrue(!watchface.contains("Auto-syncs in app"))
        assertTrue(!watchface.contains("Recorder keeps updating"))
        assertTrue(complicationSource.contains("WatchFaceDecisionSelector.select(status, payload, nowMs)"))
        assertTrue(!complicationSource.contains("WatchFaceStatusPresentation.select(status, payload"))
        assertTrue(statusPresentationSource.contains("WatchFaceDecisionSelector.select(status, payload, nowMs).presentation"))
        assertTrue(statusPresentationSource.contains("internal fun selectForExecutorCandidate"))
        assertTrue(watchFaceDecisionSource.contains("WatchFaceStatusPresentation.selectForExecutorCandidate"))
        assertTrue(dynamicFaceEventSource.contains("WatchFaceDecisionSelector"))
        assertTrue(!dynamicFaceEventSource.contains("WatchFaceStatusPresentation"))
        assertTrue(!statusPresentationSource.contains("dynamicCandidate = DynamicFaceRules.select(status, payload, nowMs)"))
        assertTrue(complicationSource.contains("WatchFaceCenterText.title(presentation)"))
        assertTrue(complicationSource.contains("WatchFaceCenterText.body(presentation)"))
        assertTrue(complicationSource.contains("WatchFaceCenterText.wffBody(presentation)"))
        assertTrue(heartRateComplicationSource.contains("presentation.visibleText"))
        assertTrue(stressComplicationSource.contains("WatchFaceMetricLabels.stress(status, nowMs)"))
        assertTrue(stressComplicationSource.contains("StressDisplayPolicy.displayDecision(status, nowMs)"))
        assertTrue(stressComplicationSource.contains("takeIf { stressDecision.displayable }"))
        assertTrue(stressComplicationSource.contains("Avg stress"))
        assertTrue(stressComplicationSource.contains("ComplicationFreshnessPolicy.STRESS_VALID_MS"))
        assertFalse(stressComplicationSource.contains("stress-complication-stale"))
        assertFalse(stressComplicationSource.contains("RecorderRecoveryState"))
        assertFalse(stressComplicationSource.contains("startForegroundService"))
        assertTrue(!complicationSource.contains("replace(Regex(\"\\\\s*\\\\r?\\\\n\\\\s*\"), \" \")"))
        assertTrue(complicationSource.contains("WatchFaceCenterText.complicationText(presentation)"))
        assertTrue(complicationSource.contains("val detail = complicationText"))
        assertTrue(complicationSource.contains("ComplicationType.RANGED_VALUE -> RangedValueComplicationData.Builder"))
        assertTrue(!complicationSource.contains("val presentation = status.toPresentation()"))
        assertTrue(!watchface.contains("<PartText x=\"16\" y=\"12\" width=\"382\" height=\"56\">"))
        assertTrue(!watchface.contains("<PartText x=\"16\" y=\"70\" width=\"382\" height=\"178\">"))
        assertTrue(!watchface.contains("<PartText x=\"18\" y=\"16\" width=\"378\" height=\"226\">"))
        assertTrue(watchface.contains("<Parameter expression=\"[BATTERY_PERCENT]\" />"))
        assertTrue(watchface.contains("<Expression name=\"battery_low\"><![CDATA[[BATTERY_IS_LOW]]]></Expression>"))
        assertTrue(!watchface.contains("[HEART_RATE]"))
        assertTrue(complicationSource.contains("text = PlainComplicationText.Builder(wffText.ifBlank { title }.take(MAX_LONG_TEXT_CHARS)).build()"))
        assertTrue(complicationSource.contains(".setTitle(PlainComplicationText.Builder(text.take(MAX_LONG_TEXT_CHARS)).build())"))
        assertTrue(complicationSource.contains("ComplicationFreshnessPolicy.CENTER_STATUS_VALID_MS"))
        assertTrue(complicationSource.contains(".setValidTimeRange(validTimeRange)"))
        assertTrue(heartRateComplicationSource.contains("ComplicationFreshnessPolicy.HEART_RATE_VALID_MS"))
        assertTrue(heartRateComplicationSource.contains(".setValidTimeRange(validTimeRange)"))
        assertTrue(complicationFreshnessSource.contains("HEART_RATE_VALID_MS = 2 * 60 * 1000L"))
        assertTrue(complicationFreshnessSource.contains("CENTER_STATUS_VALID_MS = 15 * 60 * 1000L"))
        assertTrue(manifest.contains("android:value=\"900\""))
        assertTrue(complicationFreshnessSource.contains("TimeRange.before"))
        assertTrue(!complicationSource.contains(".setTapAction"))
        assertTrue(!complicationSource.contains("buildPromptData"))
        assertTrue(!complicationSource.contains("Agent update"))
        assertTrue(!complicationSource.contains("Open Agent details."))
        assertTrue(!complicationSource.contains("Play cars"))
        assertTrue(complicationSource.contains("watchFaceLines = listOf("))
        assertTrue(File("src/main/java/ai/etti/clawhark/WatchFaceStatusPresentation.kt").readText().contains("joinToString(\"\\n\")"))
        assertTrue(File("src/main/java/ai/etti/clawhark/WatchFaceCenterText.kt").readText().contains("fun wffBody(presentation: ClawHarkPresentation): String"))
        assertTrue(File("src/main/java/ai/etti/clawhark/WatchFaceCenterText.kt").readText().contains("{ \"\\u2022\\u00a0\$it\" }"))
        assertTrue(File("src/main/java/ai/etti/clawhark/AgentFaceVisibleLines.kt").readText().contains("const val MIN_LINES = 3"))
        assertTrue(File("src/main/java/ai/etti/clawhark/AgentFaceAuditFields.kt").readText().contains("agent_face_visible_watchface_lines"))
        assertTrue(skill.contains("Inline accepted rolling trends into the HR/HRV evidence line"))
        assertTrue(agentFaceStoreSource.contains("MARKER_FILE_NAME = \"agent_face.drive_marker.json\""))
        assertTrue(agentFaceStoreSource.contains("payload_sha256"))
        assertTrue(agentFaceStoreSource.contains("driveMarkerForSavedPayload(rawJson)"))
        assertTrue(agentFaceStoreSource.contains("updatedAtMs = payload.updatedAtMs ?: marker?.syncedAtMs"))
        assertTrue(agentFaceStoreSource.contains("UPDATED_AT_SOURCE_DRIVE_SYNC_MARKER"))
        assertTrue(agentWatchFaceSource.contains("WatchFaceDecisionSelector.select(status, payload, nowMs)"))
        assertTrue(agentWatchFaceSource.contains("val dynamicState = watchFaceDecision.selectedDynamicFace"))
        assertTrue(agentWatchFaceSource.contains("renderDynamicState(canvas, bounds, zonedDateTime, dynamicState, presentation"))
        assertTrue(agentWatchFaceSource.contains("metricLabels.stress.fitForWidth"))
        assertTrue(agentWatchFaceSource.contains("private fun dynamicPresentationBodyText(presentation: ClawHarkPresentation)"))
        assertTrue(agentWatchFaceSource.contains("WatchFaceCenterText.body(presentation)"))
        assertTrue(agentWatchFaceSource.contains("text = dynamicPresentationBodyText(presentation)"))
        assertTrue(minimalRenderFunction.contains("presentation: ClawHarkPresentation"))
        assertTrue(minimalRenderFunction.contains("dynamicPresentationBodyText(presentation)"))
        assertTrue(minimalRenderFunction.contains("state.largeText == \"HR --\""))
        assertTrue(minimalRenderFunction.contains("drawCenteredLines("))
        assertTrue(!agentWatchFaceSource.contains("text = state.message"))
        assertTrue(!agentWatchFaceSource.contains("state.evidence.take"))
        assertTrue(skill.contains("DynamicFaceState.message"))
        assertTrue(skill.contains("WatchFaceCenterText.body(presentation)"))
        assertTrue(skill.contains("minimal dynamic states must receive `ClawHarkPresentation`"))
        assertTrue(readme.contains("minimal health modes when the large metric is missing"))
        assertTrue(agentWatchFaceSource.contains("presentation.mode == \"agent_drive\""))
        assertTrue(!agentWatchFaceSource.contains("normalStatusLabel"))
        assertTrue(!agentWatchFaceSource.contains("payload.ageLabel(nowMs)"))
        assertTrue(!agentWatchFaceSource.contains("\"REC /"))
        assertTrue(agentWatchFaceSource.contains("presentation.watchFaceBodyText()"))
        assertTrue(agentWatchFaceSource.contains("headlinePaint.textSize = 37f"))
        assertTrue(agentWatchFaceSource.contains("bodyPaint.textSize = 29f"))
        assertTrue(agentWatchFaceSource.contains("MAX_DRIVE_BODY_LINES"))
        assertTrue(agentWatchFaceSource.contains("MAX_DRIVE_BODY_LINES = 4"))
        assertTrue(!agentWatchFaceSource.contains("MAX_DRIVE_BODY_LINES = 3"))
        assertTrue(agentWatchFaceSource.contains("split(Regex(\"\\\\r?\\\\n\"))"))
        assertFalse(agentWatchFaceSource.contains("ensureRecorderFromWatchFace(status, nowMs)"))
        assertFalse(agentWatchFaceSource.contains("RecorderRecoveryState"))
        assertFalse(agentWatchFaceSource.contains("startForegroundService"))
        assertFalse(agentWatchFaceSource.contains("putExtra(RecordingService.EXTRA_REFRESH_AGENT_FACE, true)"))
        assertFalse(agentWatchFaceSource.contains("app-rendered-watchface-stale"))
        assertTrue(agentWatchFaceSource.contains("WatchFaceMetricLabels.from(status, nowMs)"))
        assertTrue(agentWatchFaceSource.contains("metricLabels.heartRate.fitForWidth"))
        assertTrue(agentWatchFaceSource.contains("metricLabels.battery.fitForWidth"))
        assertTrue(agentWatchFaceSource.contains("val metricWidth = 96f * densityScale"))
        assertTrue(!agentWatchFaceSource.contains("text = payload.headline"))
        assertTrue(!agentWatchFaceSource.contains("text = payload.message"))
        assertTrue(heartRateComplicationSource.contains("ClawHarkStatusReader.read"))
        assertTrue(heartRateComplicationSource.contains("HeartRatePresentation.select"))
        assertTrue(!heartRateComplicationSource.contains(".setTapAction"))
        assertFalse(heartRateComplicationSource.contains("ensureRecorderFromWatchFace(status)"))
        assertFalse(heartRateComplicationSource.contains("RecorderRecoveryState"))
        assertFalse(heartRateComplicationSource.contains("startForegroundService"))
        assertFalse(heartRateComplicationSource.contains("heart-rate-complication-stale"))
        assertTrue(!heartRateComplicationSource.contains("putExtra(RecordingService.EXTRA_REFRESH_AGENT_FACE, true)"))
        assertTrue(heartRatePresentationSource.contains("\"HR --\""))
        assertTrue(readme.contains("watchface/build/outputs/apk/debug/watchface-debug.apk"))
        assertTrue(installGuide.contains("watchface/build/outputs/apk/debug/watchface-debug.apk"))
        assertTrue(skill.contains("watchface/build/outputs/apk/debug/watchface-debug.apk"))
        assertTrue(installGuide.contains("dumpsys package ai.etti.clawhark.face"))
        assertTrue(skill.contains("dumpsys package ai.etti.clawhark.face"))
        val recordingServiceSource = File("src/main/java/ai/etti/clawhark/RecordingService.kt").readText()
        val healthStoreSource = File("src/main/java/ai/etti/clawhark/HealthMetricsStore.kt").readText()
        val healthTrackerSource = File("src/main/java/ai/etti/clawhark/HealthMetricsTracker.kt").readText()
        val samsungSource = File("src/main/java/ai/etti/clawhark/SamsungHealthSensorSupport.kt").readText()
        val putStressFieldsBody = healthStoreSource.substring(
            healthStoreSource.indexOf("private fun putStressFields"),
            healthStoreSource.indexOf("private fun maybeAppendStress")
        )
        assertTrue(recordingServiceSource.contains("healthMetricsStore.refreshLatestFreshness(now)"))
        assertTrue(healthStoreSource.contains("putLatestFreshnessAndStressFields(json, nowMs)"))
        assertTrue(putStressFieldsBody.contains("putLatestFreshnessAndStressFields(latest, nowMs)"))
        assertTrue(!putStressFieldsBody.contains("putLatestStressFields(latest, nowMs)"))
        assertTrue(healthStoreSource.contains("maybeAppendStress(json)"))
        assertTrue(healthStoreSource.contains("presentationUpdateListener?.invoke(latestHealth, nowMs, \"health-latest-freshness\")"))
        assertTrue(healthStoreSource.contains("HealthMetricsLatest.fromJson(json, preserveInvalidCurrentVitals = true)"))
        assertTrue(healthStoreSource.contains("val json = JSONObject(file.readText())"))
        assertTrue(recordingServiceSource.contains("WatchFaceDecisionSelector.select(status, agentFacePayload, atMs)"))
        assertTrue(recordingServiceSource.contains("WatchFaceDecisionSelector.select(dynamicFaceStatus, agentFacePayload, now)"))
        assertTrue(recordingServiceSource.contains("DynamicFaceBridgeFields.putInto("))
        assertTrue(recordingServiceSource.contains("watchFaceDecision.presentation"))
        assertTrue(recordingServiceSource.contains("candidateDynamicState = watchFaceDecision.dynamicCandidate"))
        assertTrue(recordingServiceSource.contains("selectedDynamicState = watchFaceDecision.selectedDynamicFace"))
        assertTrue(recordingServiceSource.contains("WatchFaceDecisionTraceFields.putInto("))
        assertTrue(recordingServiceSource.contains("surface = \"status_bridge\""))
        assertTrue(recordingServiceSource.contains("executionDecision = watchFaceDecision.agentExecutionDecision"))
        val bridgeComplicationPutStart = recordingServiceSource.indexOf("ComplicationInsightBridgeFields.putInto(")
        val bridgeComplicationPutBody = recordingServiceSource.substring(
            bridgeComplicationPutStart,
            recordingServiceSource.indexOf("healthMetricsStore.recordComplicationInsight(", bridgeComplicationPutStart)
        )
        assertTrue(bridgeComplicationPutBody.contains("candidateDynamicState = watchFaceDecision.dynamicCandidate"))
        assertTrue(bridgeComplicationPutBody.contains("selectedDynamicState = watchFaceDecision.selectedDynamicFace"))
        assertTrue(bridgeComplicationPutBody.contains("competingDynamicState = watchFaceDecision.competingDynamicCandidate"))
        assertTrue(recordingServiceSource.contains("state = watchFaceDecision.dynamicCandidate"))
        assertTrue(recordingServiceSource.contains("payload = agentFacePayload"))
        val complicationInsightSource = File("src/main/java/ai/etti/clawhark/ComplicationInsightEvent.kt").readText()
        assertTrue(complicationInsightSource.contains("AgentFaceAuditFields.putInto("))
        assertTrue(complicationInsightSource.contains("candidateDynamicState = candidateDynamicState"))
        assertTrue(complicationInsightSource.contains("selectedDynamicState = selectedDynamicState"))
        assertTrue(complicationInsightSource.contains("presentationMode = presentation.mode"))
        val agentFaceAuditSource = File("src/main/java/ai/etti/clawhark/AgentFaceAuditFields.kt").readText()
        assertTrue(agentFaceAuditSource.contains("agent_face_dynamic_context_eligible"))
        assertTrue(agentFaceAuditSource.contains("agent_face_dynamic_context_visible_line_count"))
        assertTrue(agentFaceAuditSource.contains("ineligible_${'$'}{eligibility.reason}"))
        assertTrue(agentFaceAuditSource.contains("insufficient_visible_lines"))
        assertTrue(healthStoreSource.contains("candidateDynamicState = state"))
        assertTrue(healthStoreSource.contains("selectedDynamicState = visibleState"))
        assertTrue(healthStoreSource.contains("candidateDynamicState: DynamicFaceState? = null"))
        assertTrue(healthStoreSource.contains("presentationMode = presentation?.mode ?: dynamicPresentation?.mode"))
        assertTrue(healthStoreSource.contains("DynamicFaceEvent.decisionEmissionSignature("))
        assertTrue(healthStoreSource.contains("ComplicationInsightEvent.decisionEmissionSignature("))
        assertTrue(healthStoreSource.contains("AgentFaceAuditFields.decisionSignature("))
        assertTrue(healthStoreSource.contains("agentFaceSignature = agentFaceSignature"))
        assertTrue(healthStoreSource.contains("presentationSignature = (presentation ?: dynamicPresentation)"))
        assertTrue(healthStoreSource.contains("presentation = presentation ?: dynamicPresentation"))
        assertTrue(healthStoreSource.contains("surface = \"dynamic_face_latest\""))
        assertTrue(healthStoreSource.contains("surface = \"complication_latest\""))
        val agentUpdateBundleSource = File("src/main/java/ai/etti/clawhark/AgentUpdateBundleEvent.kt").readText()
        assertTrue(agentUpdateBundleSource.contains("WatchFaceDecisionTraceFields.putInto("))
        assertTrue(agentUpdateBundleSource.contains("surface = TYPE"))
        assertTrue(agentUpdateBundleSource.contains("executionDecision = decision"))
        assertTrue(File("src/main/java/ai/etti/clawhark/DynamicFaceEvent.kt").readText().contains("presentationMode = presentation?.mode ?: dynamicPresentation?.mode"))
        assertTrue(recordingServiceSource.contains("PERIODIC_STATUS_INTERVAL_MS = RecorderBatteryLifePolicy.MIC_HEALTH_CHECK_INTERVAL_MS"))
        assertTrue(recordingServiceSource.contains("MIC_HEARTBEAT_INTERVAL_MS = RecorderBatteryLifePolicy.MIC_HEARTBEAT_INTERVAL_MS"))
        assertTrue(recordingServiceSource.contains("RecorderBatteryLifePolicy.STATUS_SNAPSHOT_INTERVAL_MS"))
        assertTrue(recordingServiceSource.contains("RecorderBatteryLifePolicy.AGENT_FACE_SYNC_INTERVAL_MS"))
        assertTrue(recordingServiceSource.contains("RecorderBatteryLifePolicy.AGENT_FACE_RENDER_INTERVAL_MS"))
        assertTrue(recordingServiceSource.contains("RecorderBatteryLifePolicy.MAIN_ACTIVITY_REFRESH_MS"))
        assertTrue(recordingServiceSource.contains("RecorderBatteryLifePolicy.HEALTH_UPLOAD_INTERVAL_MS"))
        assertTrue(recordingServiceSource.contains("RecorderBatteryLifePolicy.INVESTIGATION_UPLOAD_INTERVAL_MS"))
        assertTrue(recordingServiceSource.contains("RecorderBatteryLifePolicy.HEALTH_UPLOAD_FAILURE_RETRY_MS"))
        assertTrue(recordingServiceSource.contains("RecorderBatteryLifePolicy.RECORDING_UPLOAD_FAILURE_RETRY_MS"))
        assertTrue(recordingServiceSource.contains("RecorderBatteryLifePolicy.BATTERY_TELEMETRY_INTERVAL_MS"))
        assertTrue(recordingServiceSource.contains("RecorderBatteryLifePolicy.RECORDING_UPLOAD_INTERVAL_MS"))
        assertTrue(recordingServiceSource.contains("RecorderBatteryLifePolicy.MIC_HEALTH_CHECK_INTERVAL_MS"))
        assertTrue(recordingServiceSource.contains("RecorderBatteryLifePolicy.AUDIO_PROGRESS_LOG_INTERVAL_MS"))
        assertTrue(recordingServiceSource.contains("RecorderBatteryLifePolicy.WATCHDOG_HEALTHY_RESTART_INTERVAL_MS"))
        assertTrue(recordingServiceSource.contains("RecorderBatteryLifePolicy.WATCHDOG_IMMEDIATE_RESTART_DELAY_MS"))
        assertTrue(recordingServiceSource.contains("recorderForegroundServiceType()"))
        assertTrue(recordingServiceSource.contains("ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE"))
        assertTrue(recordingServiceSource.contains("ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH"))
        assertTrue(recordingServiceSource.contains("appendRuntimeHealthSnapshot(\"recording-started\")"))
        assertTrue(recordingServiceSource.contains("maybeAppendMicHeartbeat(\"recording-started\", force = true)"))
        assertTrue(recordingServiceSource.contains("maybeAppendMicHeartbeat(\"periodic-status\", now)"))
        assertTrue(recordingServiceSource.contains("appendRuntimeHealthSnapshot(\"periodic-status\", now, latestHealth)"))
        assertTrue(recordingServiceSource.contains("val snapshotStatus = healthPresentationStatus("))
        assertTrue(recordingServiceSource.contains("healthMetricsStore.appendHealthSnapshot(reason, latestHealth, now, snapshotStatus, snapshotPayload)"))
        assertTrue(recordingServiceSource.contains("copyNewestLastKnownStressFieldsFrom("))
        assertTrue(recordingServiceSource.contains("readLastKnownStressSnapshot(dir)"))
        assertTrue(recordingServiceSource.contains("reason == \"recording-started\" && snapshotPayload != null"))
        assertTrue(recordingServiceSource.contains("statusOverride = snapshotStatus"))
        assertTrue(recordingServiceSource.contains("payloadOverride = snapshotPayload"))
        assertTrue(recordingServiceSource.contains("HealthRuntimeRecoveryPolicy.shouldEnablePortableHeartRateFallback(decision)"))
        assertTrue(recordingServiceSource.contains("healthMetricsTracker.refreshRuntime("))
        assertTrue(recordingServiceSource.contains("enablePortableHeartRateFallback = enablePortableHeartRateFallback"))
        val recordLoopBody = recordingServiceSource.substring(
            recordingServiceSource.indexOf("private suspend fun recordLoop"),
            recordingServiceSource.indexOf("private fun queueDurablePcmChunkForEncoding")
        )
        assertTrue(recordLoopBody.contains("maybeAppendMicHeartbeat(\"audio-read\", now)"))
        assertTrue(
            recordLoopBody.indexOf("totalBytesWritten += byteCount") <
                recordLoopBody.indexOf("maybeAppendMicHeartbeat(\"audio-read\", now)")
        )
        val periodicStatusBody = recordingServiceSource.substring(
            recordingServiceSource.indexOf("private fun logPeriodicStatus()"),
            recordingServiceSource.indexOf("private fun maybeRefreshHealthTrackersForRuntime")
        )
        assertTrue(
            periodicStatusBody.indexOf("maybeAppendMicHeartbeat(\"periodic-status\", now)") <
                periodicStatusBody.indexOf("IntervalThrottlePolicy.shouldRun(")
        )
        assertTrue(
            periodicStatusBody.indexOf("IntervalThrottlePolicy.shouldRun(") <
                periodicStatusBody.indexOf("maybeRefreshHealthTrackersForRuntime(latestHealth, now)")
        )
        assertTrue(recordingServiceSource.contains("driveDiagnostic = driveUploader.diagnosticSnapshot()"))
        assertTrue(recordingServiceSource.contains("driveTransferAttribution = currentDriveTransferAttribution()"))
        assertTrue(recordingServiceSource.contains("appendDriveTransferAttribution(\"recording-upload-batch-finished\""))
        assertTrue(recordingServiceSource.contains("DriveTransferAttributionFields.putInto(this, currentDriveTransferAttribution())"))
        assertTrue(recordingServiceSource.contains("put(\"battery_profile_name\", \"16h_mic_always_on\")"))
        assertTrue(recordingServiceSource.contains("put(\"battery_target_runtime_ms\", RecorderBatteryLifePolicy.TARGET_RUNTIME_MS)"))
        assertTrue(recordingServiceSource.contains("\"battery_target_max_drain_percent_per_hour\""))
        assertTrue(recordingServiceSource.contains("put(\"recording_upload_interval_ms\", RECORDING_UPLOAD_INTERVAL_MS)"))
        assertTrue(recordingServiceSource.contains("put(\"recording_upload_policy\", RecordingUploadBudgetPolicy.POLICY)"))
        assertTrue(recordingServiceSource.contains("put(\"recording_upload_strategy\", RecordingUploadBudgetPolicy.STRATEGY)"))
        assertTrue(recordingServiceSource.contains("\"recording_upload_backlog_drain_retry_ms\""))
        assertTrue(recordingServiceSource.contains("put(\"recording_upload_batch_limit\", recordingUploadBudget.maxFiles)"))
        assertTrue(recordingServiceSource.contains("RecordingUploadBatchEvidence.putInto("))
        assertTrue(recordingServiceSource.contains("put(\"agent_face_render_interval_ms\", RecorderBatteryLifePolicy.AGENT_FACE_RENDER_INTERVAL_MS)"))
        assertTrue(recordingServiceSource.contains("put(\"main_activity_refresh_ms\", RecorderBatteryLifePolicy.MAIN_ACTIVITY_REFRESH_MS)"))
        assertTrue(recordingServiceSource.contains("put(\"startup_recording_upload_enabled\", RecorderBatteryLifePolicy.STARTUP_RECORDING_UPLOAD_ENABLED)"))
        assertTrue(recordingServiceSource.contains("put(\"startup_health_upload_enabled\", RecorderBatteryLifePolicy.STARTUP_HEALTH_UPLOAD_ENABLED)"))
        assertTrue(recordingServiceSource.contains("put(\"startup_agent_face_sync_enabled\", RecorderBatteryLifePolicy.STARTUP_AGENT_FACE_SYNC_ENABLED)"))
        assertTrue(recordingServiceSource.contains("put(\"startup_battery_telemetry_enabled\", RecorderBatteryLifePolicy.STARTUP_BATTERY_TELEMETRY_ENABLED)"))
        assertTrue(recordingServiceSource.contains("put(\"mic_health_check_interval_ms\", PERIODIC_STATUS_INTERVAL_MS)"))
        assertTrue(recordingServiceSource.contains("put(\"mic_heartbeat_interval_ms\", MIC_HEARTBEAT_INTERVAL_MS)"))
        assertTrue(recordingServiceSource.contains("put(\"routine_maintenance_interval_ms\", ROUTINE_MAINTENANCE_INTERVAL_MS)"))
        assertTrue(recordingServiceSource.contains("put(\"watchdog_healthy_restart_interval_ms\", WATCHDOG_HEALTHY_RESTART_INTERVAL_MS)"))
        assertTrue(recordingServiceSource.contains("put(\"passive_activity_min_update_interval_ms\""))
        assertTrue(recordingServiceSource.contains("RecorderBatteryLifePolicy.PASSIVE_ACTIVITY_MIN_UPDATE_INTERVAL_MS"))
        assertTrue(recordingServiceSource.contains("put(\"rejected_activity_diagnostic_min_interval_ms\""))
        assertTrue(recordingServiceSource.contains("RecorderBatteryLifePolicy.REJECTED_ACTIVITY_DIAGNOSTIC_MIN_INTERVAL_MS"))
        assertTrue(recordingServiceSource.contains("put(\"passive_daily_metrics_enabled\", RecorderBatteryLifePolicy.PASSIVE_DAILY_METRICS_ENABLED)"))
        assertTrue(recordingServiceSource.contains("accelerometer_movement_summary_enabled"))
        assertTrue(recordingServiceSource.contains("RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_SUMMARY_INTERVAL_MS"))
        assertTrue(recordingServiceSource.contains("maybeUploadInvestigationLogs(\"periodic-status\")"))
        assertTrue(recordingServiceSource.contains("BatteryTelemetryEvent.toJson"))
        assertTrue(healthStoreSource.contains("fun appendBatteryTelemetry(event: JSONObject)"))
        assertTrue(healthStoreSource.contains("fun appendDriveTransferAttribution("))
        assertTrue(healthStoreSource.contains("fun appendHealthSnapshot("))
        assertTrue(healthStoreSource.contains("fun appendMicHeartbeat("))
        assertTrue(healthStoreSource.contains("status: ClawHarkStatus? = null"))
        assertTrue(healthStoreSource.contains("payload: AgentFacePayload? = null"))
        assertTrue(healthStoreSource.contains("HealthEvidenceEventFields.putInto(this, status, latestHealth, atMs)"))
        assertTrue(healthStoreSource.contains("\"health_snapshot\""))
        assertTrue(healthStoreSource.contains("\"health_snapshot_interval_ms\""))
        assertTrue(healthStoreSource.contains("\"mic_heartbeat\""))
        assertTrue(healthStoreSource.contains("\"mic_heartbeat_interval_ms\""))
        assertTrue(healthTrackerSource.contains("fun refreshRuntime("))
        assertTrue(healthTrackerSource.contains("adaptivePlan: AdaptiveBatteryPlan = runtimeAdaptiveBatteryPlan"))
        assertTrue(healthTrackerSource.contains("refreshAdaptiveBatteryPlan(adaptivePlan: AdaptiveBatteryPlan)"))
        assertTrue(healthTrackerSource.contains("keepPassiveMovementEnabled = runtimeAdaptiveBatteryPlan.keepPassiveMovementEnabled"))
        assertTrue(healthTrackerSource.contains("startHealthServicesHeartRate(forceFallback = true)"))
        assertTrue(healthTrackerSource.contains("startRawHeartRateSensorFallback(forceFallback = true)"))
        assertTrue(healthTrackerSource.contains("samsungHealthSensorTracker.restart("))
        assertTrue(samsungSource.contains("fun restart("))
        assertTrue(recordingServiceSource.contains("HeartRatePresentation.select(status, atMs)"))
        assertTrue(recordingServiceSource.contains("ComplicationRefreshPolicy.heartRateSignature"))
        assertTrue(recordingServiceSource.contains("sampleAtMs = status.heartRateAtMs"))
        assertTrue(recordingServiceSource.contains("ComplicationRefreshPolicy.stressSignature(status, atMs)"))
        assertTrue(recordingServiceSource.contains("ComplicationRefreshPolicy.isImmediateHeartRateSignatureChange"))
        assertTrue(recordingServiceSource.contains("HeartRateComplicationService::class.java"))
        assertTrue(recordingServiceSource.contains("StressComplicationService::class.java"))
        assertTrue(recordingServiceSource.contains("HEART_RATE_COMPLICATION_REFRESH_KEEPALIVE_MS"))
    }

    @Test
    fun sixteenHourBatteryPolicyDoesNotThrottleMicrophoneCapture() {
        val recordingServiceSource = File("src/main/java/ai/etti/clawhark/RecordingService.kt").readText()
        val healthTrackerSource = File("src/main/java/ai/etti/clawhark/HealthMetricsTracker.kt").readText()
        val healthStoreSource = File("src/main/java/ai/etti/clawhark/HealthMetricsStore.kt").readText()
        val dynamicFaceEventSource = File("src/main/java/ai/etti/clawhark/DynamicFaceEvent.kt").readText()
        val complicationInsightEventSource = File("src/main/java/ai/etti/clawhark/ComplicationInsightEvent.kt").readText()
        val samsungSource = File("src/main/java/ai/etti/clawhark/SamsungHealthSensorSupport.kt").readText()
        val mainActivitySource = File("src/main/java/ai/etti/clawhark/MainActivity.kt").readText()
        val agentFaceActivitySource = File("src/main/java/ai/etti/clawhark/AgentFaceActivity.kt").readText()
        val agentWatchFaceSource = File("src/main/java/ai/etti/clawhark/AgentWatchFaceService.kt").readText()
        val micRearmActivitySource = File("src/main/java/ai/etti/clawhark/MicRearmActivity.kt").readText()
        val manifestSource = File("src/main/AndroidManifest.xml").readText()
        val mainActivityManifest = manifestSource.substring(
            manifestSource.indexOf("android:name=\".MainActivity\""),
            manifestSource.indexOf("<intent-filter>")
        )
        val agentFaceActivityManifest = manifestSource.substring(
            manifestSource.indexOf("android:name=\".AgentFaceActivity\""),
            manifestSource.indexOf("android:name=\".MicRearmActivity\"")
        )
        val micRearmActivityManifest = manifestSource.substring(
            manifestSource.indexOf("android:name=\".MicRearmActivity\""),
            manifestSource.indexOf("<service")
        )
        val serviceCreateBlock = recordingServiceSource.substring(
            recordingServiceSource.indexOf("override fun onCreate()"),
            recordingServiceSource.indexOf("override fun onStartCommand")
        )
        val ensureForegroundSessionBody = recordingServiceSource.substring(
            recordingServiceSource.indexOf("private fun ensureForegroundSession()"),
            recordingServiceSource.indexOf("private fun deferOrRunStartupRecordingUpload()")
        )
        val startRecordingBody = recordingServiceSource.substring(
            recordingServiceSource.indexOf("fun startRecording()"),
            recordingServiceSource.indexOf("private fun audioReadBufferConfig")
        )
        val postMicStartupBody = recordingServiceSource.substring(
            recordingServiceSource.indexOf("private fun startPostMicTelemetryAndUploads()"),
            recordingServiceSource.indexOf("private fun audioReadBufferConfig")
        )

        assertEquals(16 * 60 * 60 * 1000L, RecorderBatteryLifePolicy.TARGET_RUNTIME_MS)
        assertEquals(5.625, RecorderBatteryLifePolicy.TARGET_MAX_DRAIN_PERCENT_PER_HOUR, 0.001)
        assertEquals(30 * 60 * 1000L, RecorderBatteryLifePolicy.AUDIO_CHUNK_DURATION_MS)
        assertEquals(10 * 1000L, RecorderBatteryLifePolicy.AUDIO_READ_BUFFER_MS)
        assertEquals(3, RecorderBatteryLifePolicy.ZERO_AUDIO_REARM_READS)
        assertEquals(30 * 60 * 1000L, RecorderBatteryLifePolicy.MAX_DRIVE_UPLOAD_INTERVAL_MS)
        assertEquals(RecorderBatteryLifePolicy.MAX_DRIVE_UPLOAD_INTERVAL_MS, RecorderBatteryLifePolicy.RECORDING_UPLOAD_INTERVAL_MS)
        assertEquals(RecorderBatteryLifePolicy.MAX_DRIVE_UPLOAD_INTERVAL_MS, RecorderBatteryLifePolicy.RECORDING_UPLOAD_TRICKLE_INTERVAL_MS)
        assertEquals(24, RecorderBatteryLifePolicy.RECORDING_UPLOAD_NORMAL_MAX_FILES_PER_WINDOW)
        assertEquals(96, RecorderBatteryLifePolicy.RECORDING_UPLOAD_CHARGING_MAX_FILES_PER_WINDOW)
        assertEquals(1, RecorderBatteryLifePolicy.RECORDING_UPLOAD_PRESSURE_MAX_FILES_PER_WINDOW)
        assertEquals(0, RecorderBatteryLifePolicy.RECORDING_UPLOAD_CRITICAL_MAX_FILES_PER_WINDOW)
        assertEquals(128, RecorderBatteryLifePolicy.RECORDING_UPLOAD_FORCE_MAX_FILES_PER_WINDOW)
        assertEquals(4, RecorderBatteryLifePolicy.RECORDING_UPLOAD_FORCE_CRITICAL_MAX_FILES_PER_WINDOW)
        assertEquals(RecorderBatteryLifePolicy.MAX_DRIVE_UPLOAD_INTERVAL_MS, RecorderBatteryLifePolicy.HEALTH_UPLOAD_INTERVAL_MS)
        assertEquals(RecorderBatteryLifePolicy.MAX_DRIVE_UPLOAD_INTERVAL_MS, RecorderBatteryLifePolicy.INVESTIGATION_UPLOAD_INTERVAL_MS)
        assertEquals(5 * 60 * 1000L, RecorderBatteryLifePolicy.HEALTH_UPLOAD_FAILURE_RETRY_MS)
        assertEquals(5 * 60 * 1000L, RecorderBatteryLifePolicy.RECORDING_UPLOAD_FAILURE_RETRY_MS)
        assertEquals(60 * 1000L, RecorderBatteryLifePolicy.RECORDING_UPLOAD_BACKLOG_DRAIN_RETRY_MS)
        assertEquals(30 * 60 * 1000L, RecorderBatteryLifePolicy.AGENT_FACE_SYNC_INTERVAL_MS)
        assertEquals(60 * 1000L, RecorderBatteryLifePolicy.AGENT_FACE_RENDER_INTERVAL_MS)
        assertEquals(60 * 1000L, RecorderBatteryLifePolicy.MAIN_ACTIVITY_REFRESH_MS)
        assertEquals(72, RecorderBatteryLifePolicy.RECORDING_UPLOAD_WARNING_PENDING_CHUNKS)
        assertEquals(96, RecorderBatteryLifePolicy.RECORDING_UPLOAD_VISIBLE_WARNING_PENDING_CHUNKS)
        assertEquals(24, RecorderBatteryLifePolicy.HEALTH_UPLOAD_WARNING_PENDING_BATCHES)
        assertEquals(36, RecorderBatteryLifePolicy.HEALTH_UPLOAD_VISIBLE_WARNING_PENDING_BATCHES)
        assertTrue(RecorderBatteryLifePolicy.STARTUP_RECORDING_UPLOAD_ENABLED)
        assertTrue(RecorderBatteryLifePolicy.STARTUP_HEALTH_UPLOAD_ENABLED)
        assertTrue(RecorderBatteryLifePolicy.STARTUP_AGENT_FACE_SYNC_ENABLED)
        assertTrue(RecorderBatteryLifePolicy.STARTUP_BATTERY_TELEMETRY_ENABLED)
        assertEquals(15 * 1000L, RecorderBatteryLifePolicy.MIC_HEALTH_CHECK_INTERVAL_MS)
        assertEquals(5 * 60 * 1000L, RecorderBatteryLifePolicy.MIC_HEARTBEAT_INTERVAL_MS)
        assertEquals(5 * 60 * 1000L, RecorderBatteryLifePolicy.ROUTINE_MAINTENANCE_INTERVAL_MS)
        assertEquals(15 * 60 * 1000L, RecorderBatteryLifePolicy.STATUS_SNAPSHOT_INTERVAL_MS)
        assertEquals(30 * 60 * 1000L, RecorderBatteryLifePolicy.AUDIO_PROGRESS_LOG_INTERVAL_MS)
        assertEquals(10 * 60 * 1000L, RecorderBatteryLifePolicy.WATCHDOG_HEALTHY_RESTART_INTERVAL_MS)
        assertEquals(15 * 1000L, RecorderBatteryLifePolicy.WATCHDOG_IMMEDIATE_RESTART_DELAY_MS)
        assertEquals(60 * 1000L, RecorderBatteryLifePolicy.HEALTH_PRESENTATION_REFRESH_MIN_MS)
        assertEquals(15 * 60 * 1000L, RecorderBatteryLifePolicy.HEALTH_PRESENTATION_REFRESH_KEEPALIVE_MS)
        assertEquals(15 * 60, RecorderBatteryLifePolicy.CENTER_COMPLICATION_UPDATE_PERIOD_SECONDS)
        assertEquals(60 * 1000L, RecorderBatteryLifePolicy.HEART_RATE_COMPLICATION_REFRESH_MIN_MS)
        assertEquals(15 * 60 * 1000L, RecorderBatteryLifePolicy.HEART_RATE_COMPLICATION_REFRESH_KEEPALIVE_MS)
        assertEquals(15 * 60, RecorderBatteryLifePolicy.HEART_RATE_COMPLICATION_UPDATE_PERIOD_SECONDS)
        assertEquals(15 * 60 * 1000L, RecorderBatteryLifePolicy.DYNAMIC_FACE_EVENT_EMIT_INTERVAL_MS)
        assertEquals(15 * 60 * 1000L, RecorderBatteryLifePolicy.COMPLICATION_EVENT_EMIT_INTERVAL_MS)
        assertEquals(5 * 60 * 1000L, RecorderBatteryLifePolicy.STRESS_EVENT_EMIT_INTERVAL_MS)
        assertEquals(15 * 60 * 1000L, RecorderBatteryLifePolicy.STRESS_EVENT_KEEPALIVE_INTERVAL_MS)
        assertFalse(RecorderBatteryLifePolicy.CONTINUOUS_HEALTH_SERVICES_MEASURE_ENABLED)
        assertFalse(RecorderBatteryLifePolicy.RAW_HEART_RATE_SENSOR_FALLBACK_ENABLED)
        assertFalse(RecorderBatteryLifePolicy.RAW_HEARTBEAT_HRV_ENABLED)
        assertTrue(RecorderBatteryLifePolicy.SAMSUNG_HEART_RATE_CONTINUOUS_HRV_ENABLED)
        assertFalse(RecorderBatteryLifePolicy.SAMSUNG_EDA_CONTINUOUS_TRACKING_ENABLED)
        assertTrue(RecorderBatteryLifePolicy.CONTINUOUS_SAMSUNG_HEALTH_SENSOR_TRACKING_ENABLED)
        assertEquals(5 * 60 * 1000L, RecorderBatteryLifePolicy.SAMSUNG_HEART_RATE_CONTINUOUS_HRV_EMIT_INTERVAL_MS)
        assertEquals(
            RecorderBatteryLifePolicy.SAMSUNG_HEART_RATE_CONTINUOUS_HRV_EMIT_INTERVAL_MS,
            RecorderBatteryLifePolicy.SAMSUNG_HEART_RATE_CONTINUOUS_DIAGNOSTIC_INTERVAL_MS
        )
        assertTrue(RecorderBatteryLifePolicy.PASSIVE_HEART_RATE_ENABLED)
        assertTrue(RecorderBatteryLifePolicy.PASSIVE_USER_ACTIVITY_ENABLED)
        assertTrue(RecorderBatteryLifePolicy.PASSIVE_DAILY_METRICS_ENABLED)
        assertTrue(RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_SUMMARY_ENABLED)
        assertEquals(5 * 60 * 1000L, RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_SUMMARY_INTERVAL_MS)
        assertEquals(8, RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_MIN_SAMPLES)
        assertEquals(60 * 1000L, RecorderBatteryLifePolicy.HEART_RATE_MIN_UPDATE_INTERVAL_MS)
        assertEquals(15 * 60 * 1000L, RecorderBatteryLifePolicy.PASSIVE_ACTIVITY_MIN_UPDATE_INTERVAL_MS)
        assertEquals(30 * 60 * 1000L, RecorderBatteryLifePolicy.REJECTED_ACTIVITY_DIAGNOSTIC_MIN_INTERVAL_MS)
        assertEquals(60 * 60 * 1000L, RecorderBatteryLifePolicy.DAILY_METRIC_MIN_UPDATE_INTERVAL_MS)

        assertTrue(recordingServiceSource.contains("const val SAMPLE_RATE = 16000"))
        assertTrue(recordingServiceSource.contains("private const val AUDIO_READ_BUFFER_MS = RecorderBatteryLifePolicy.AUDIO_READ_BUFFER_MS"))
        assertTrue(recordingServiceSource.contains("private const val ZERO_AUDIO_REARM_READS = RecorderBatteryLifePolicy.ZERO_AUDIO_REARM_READS"))
        assertTrue(recordingServiceSource.contains("AudioRecord.READ_BLOCKING"))
        assertTrue(recordingServiceSource.contains("output.write(byteBuffer, 0, byteCount)"))
        assertTrue(recordingServiceSource.contains("Voice activity is logged for status only. It must never drop delivered mic audio."))
        assertTrue(recordingServiceSource.contains("queueBufferedChunk(finalChunk = false)"))
        assertTrue(recordingServiceSource.contains("recording-upload-deferred"))
        assertTrue(recordingServiceSource.contains("deferOrRunStartupRecordingUpload()"))
        assertTrue(recordingServiceSource.contains("deferOrRunStartupHealthUpload()"))
        assertTrue(recordingServiceSource.contains("deferOrRunStartupAgentFaceSync()"))
        assertFalse(serviceCreateBlock.contains("writeBridgeStatus(\"service-created\")"))
        assertFalse(ensureForegroundSessionBody.contains("healthMetricsTracker.start("))
        assertFalse(ensureForegroundSessionBody.contains("deferOrRunStartupRecordingUpload()"))
        assertFalse(ensureForegroundSessionBody.contains("deferOrRunStartupHealthUpload()"))
        assertFalse(ensureForegroundSessionBody.contains("deferOrRunStartupAgentFaceSync()"))
        assertTrue(startRecordingBody.indexOf("recordLoop(bufferConfig.readBufferSamples, sessionGeneration)") >= 0)
        assertTrue(
            startRecordingBody.indexOf("recordLoop(bufferConfig.readBufferSamples, sessionGeneration)") <
                startRecordingBody.indexOf("writeBridgeStatus(\"recording-started\")")
        )
        assertTrue(postMicStartupBody.contains("if (!isRecording || !isAudioRecordStarted()) return"))
        assertTrue(
            postMicStartupBody.indexOf("healthMetricsTracker.start(currentAdaptiveBatteryPlan())") <
                postMicStartupBody.indexOf("writeBridgeStatus(\"recording-started\")")
        )
        assertTrue(
            postMicStartupBody.indexOf("writeBridgeStatus(\"recording-started\")") <
                postMicStartupBody.indexOf("appendRuntimeHealthSnapshot(\"recording-started\")")
        )
        assertTrue(
            postMicStartupBody.indexOf("appendRuntimeHealthSnapshot(\"recording-started\")") <
                postMicStartupBody.indexOf("logBatteryStatus(\"recording-started\", forceTelemetry = true)")
        )
        assertTrue(
            postMicStartupBody.indexOf("logBatteryStatus(\"recording-started\", forceTelemetry = true)") <
                postMicStartupBody.indexOf("deferOrRunStartupHealthUpload()")
        )
        assertTrue(recordingServiceSource.contains("RecorderBatteryLifePolicy.STARTUP_BATTERY_TELEMETRY_ENABLED"))
        assertTrue(recordingServiceSource.contains("force = forceTelemetry || snapshot.shouldLogHourly"))
        val runtimeSnapshotBody = recordingServiceSource.substring(
            recordingServiceSource.indexOf("private fun appendRuntimeHealthSnapshot("),
            recordingServiceSource.indexOf("private fun maybeRefreshHealthTrackersForRuntime")
        )
        assertTrue(
            runtimeSnapshotBody.indexOf("healthMetricsStore.appendHealthSnapshot(reason, latestHealth, now, snapshotStatus, snapshotPayload)") <
                runtimeSnapshotBody.indexOf("recordHealthPresentationDecisions(")
        )
        assertTrue(
            postMicStartupBody.indexOf("healthMetricsTracker.start(currentAdaptiveBatteryPlan())") <
                postMicStartupBody.indexOf("deferOrRunStartupRecordingUpload()")
        )
        assertTrue(
            postMicStartupBody.indexOf("deferOrRunStartupRecordingUpload()") <
                postMicStartupBody.indexOf("deferOrRunStartupAgentFaceSync()")
        )
        assertTrue(
            postMicStartupBody.indexOf("deferOrRunStartupAgentFaceSync()") <
                postMicStartupBody.indexOf("deferOrRunStartupHealthUpload()")
        )
        assertTrue(recordingServiceSource.contains("RecorderBatteryLifePolicy.STARTUP_AGENT_FACE_SYNC_ENABLED"))
        assertTrue(recordingServiceSource.contains("lastAgentFaceSyncMs = System.currentTimeMillis()"))
        assertFalse(serviceCreateBlock.contains("syncAgentFaceFromDrive("))
        assertTrue(recordingServiceSource.contains("ACTION_REFRESH_AGENT_FACE ->"))
        assertTrue(recordingServiceSource.contains("syncAgentFaceFromDrive(force = true)"))
        assertTrue(recordingServiceSource.contains("const val ACTION_FORCE_UPLOAD = \"ai.etti.clawhark.FORCE_UPLOAD\""))
        assertTrue(recordingServiceSource.contains("ACTION_FORCE_UPLOAD ->"))
        assertTrue(recordingServiceSource.contains("lastPeriodicStatusSnapshotMs"))
        assertTrue(recordingServiceSource.contains("WATCHDOG_HEALTHY_RESTART_INTERVAL_MS"))
        assertTrue(recordingServiceSource.contains("WATCHDOG_IMMEDIATE_RESTART_DELAY_MS"))
        val forceUploadBody = recordingServiceSource.substring(
            recordingServiceSource.indexOf("fun requestForceUploadNow()"),
            recordingServiceSource.indexOf("fun testDriveConnection()")
        )
        assertTrue(forceUploadBody.contains("ManualRecordingUploadWorker.enqueue(this)"))
        assertTrue(forceUploadBody.contains("forceRotateRequested = true"))
        val periodicStatusBody = recordingServiceSource.substring(
            recordingServiceSource.indexOf("private fun logPeriodicStatus()"),
            recordingServiceSource.indexOf("private fun maybeAppendMicHeartbeat(")
        )
        assertTrue(
            periodicStatusBody.indexOf("uploadHealthMetrics()") <
                periodicStatusBody.indexOf("lastPeriodicStatusSnapshotMs")
        )
        assertTrue(
            periodicStatusBody.indexOf("uploadPendingRecordings(reason = \"periodic-status\")") <
                periodicStatusBody.indexOf("lastPeriodicStatusSnapshotMs")
        )
        assertTrue(recordingServiceSource.contains("scheduleHealthUploadRetrySoon()"))
        assertTrue(recordingServiceSource.contains("scheduleRecordingUploadRetrySoon()"))
        assertTrue(recordingServiceSource.contains("throttleTimestampForRetryDelay("))
        assertTrue(mainActivitySource.contains("intent?.action == RecordingService.ACTION_FORCE_UPLOAD"))
        assertTrue(mainActivitySource.contains("MainActivity external force upload requested"))
        assertTrue(mainActivitySource.contains("requestForceUpload(\"main-force-upload\")"))
        assertTrue(mainActivitySource.contains("startForceUploadService(\"external-force-upload\")"))
        assertTrue(mainActivitySource.contains("ContextCompat.startForegroundService("))
        assertTrue(mainActivitySource.contains("svc.requestForceUploadNow()"))
        assertTrue(recordingServiceSource.contains("intent?.getBooleanExtra(EXTRA_REFRESH_AGENT_FACE, false) == true"))
        assertFalse(recordingServiceSource.substringAfter("fun refreshHealthTrackingPermissions()").substringBefore("fun getUploadSummary()").contains("force = true"))
        assertTrue(recordingServiceSource.contains("lastRecordingUploadMs"))
        assertTrue(recordingServiceSource.contains("private fun currentAdaptiveBatteryPlan("))
        assertTrue(recordingServiceSource.contains("AdaptiveBatteryCadencePolicy.shouldRun("))
        assertTrue(recordingServiceSource.contains("AdaptiveBatteryWork.RecordingUpload"))
        assertTrue(recordingServiceSource.contains("AdaptiveBatteryWork.HealthUpload"))
        assertTrue(recordingServiceSource.contains("AdaptiveBatteryWork.InvestigationUpload"))
        assertTrue(recordingServiceSource.contains("AdaptiveBatteryWork.AgentFaceSync"))
        assertTrue(recordingServiceSource.contains("AdaptiveBatteryWork.HealthPresentationRefresh"))
        assertTrue(recordingServiceSource.contains("micFields = currentMicStatusFields()"))
        assertTrue(manifestSource.contains("android:value=\"900\""))
        assertTrue(mainActivityManifest.contains("android:screenOrientation=\"portrait\""))
        assertTrue(agentFaceActivityManifest.contains("android:screenOrientation=\"portrait\""))
        assertTrue(micRearmActivityManifest.contains("android:screenOrientation=\"portrait\""))
        assertTrue(
            "Portrait-locked activities must not make Play hide the app from round watches",
            manifestSource.contains("<uses-feature android:name=\"android.hardware.screen.portrait\" android:required=\"false\" />")
        )

        assertTrue(healthTrackerSource.contains("CONTINUOUS_HEALTH_SERVICES_MEASURE_ENABLED"))
        assertTrue(healthTrackerSource.contains("RAW_HEART_RATE_SENSOR_FALLBACK_ENABLED"))
        assertTrue(healthTrackerSource.contains("RAW_HEARTBEAT_HRV_ENABLED"))
        assertTrue(healthTrackerSource.contains("CONTINUOUS_SAMSUNG_HEALTH_SENSOR_TRACKING_ENABLED"))
        assertTrue(healthTrackerSource.contains("disabled by 16h battery policy"))
        assertTrue(healthTrackerSource.contains("PASSIVE_HEART_RATE_ENABLED"))
        assertTrue(healthTrackerSource.contains("PASSIVE_USER_ACTIVITY_ENABLED"))
        assertTrue(healthTrackerSource.contains("PASSIVE_DAILY_METRICS_ENABLED"))
        assertTrue(healthTrackerSource.contains("ACCELEROMETER_MOVEMENT_SUMMARY_ENABLED"))
        assertTrue(healthTrackerSource.contains("startAccelerometerMovementSummary()"))
        assertTrue(healthTrackerSource.contains("appendAccelerometerMovementSample("))
        assertTrue(healthTrackerSource.contains("samsungContinuousHeartRateOwnsPrimary"))
        assertTrue(healthTrackerSource.contains("SamsungHealthSensorPolicy.isLikelySamsungDevice()"))
        assertTrue(healthTrackerSource.contains("passiveHealthMonitoringConfig("))
        assertTrue(healthTrackerSource.contains("superseded by Samsung HEART_RATE_CONTINUOUS for 16h battery policy"))
        assertTrue(healthTrackerSource.contains("currentPassiveMonitoringConfig() == passiveConfig"))
        assertTrue(healthTrackerSource.contains("Passive Health Services listener already matches 16h battery config"))
        assertTrue(healthTrackerSource.contains("store.appendAvailability(\"passive_activity\""))
        assertTrue(samsungSource.contains("diagnosticsOnly"))
        assertTrue(samsungSource.contains("continuous trackers disabled by 16h battery policy"))
        assertTrue(healthStoreSource.contains("shouldSkipBatteryProfileDailyMetricUpdate"))
        assertTrue(healthStoreSource.contains("shouldSkipBatteryProfileHeartRateUpdate"))
        assertTrue(healthStoreSource.contains("shouldSkipBatteryProfileActivityUpdate"))
        assertTrue(healthStoreSource.contains("shouldSkipBatteryProfileRejectedDailyMetricDiagnostic"))
        assertTrue(healthStoreSource.contains("shouldSkipBatteryProfileRejectedHeartRateDiagnostic"))
        assertTrue(healthStoreSource.contains("shouldSkipBatteryProfileDeferredHeartRateDiagnostic"))
        assertTrue(healthStoreSource.contains("val shouldEmitDeferredDiagnostic"))
        assertFalse(healthTrackerSource.contains("Health sample HR="))
        assertFalse(healthStoreSource.contains("Skipped high-frequency HR sample"))
        assertFalse(healthStoreSource.contains("Skipped repeated HR rejection"))
        assertFalse(healthStoreSource.contains("Dropped duplicate HR sample"))
        assertFalse(healthStoreSource.contains("Skipped high-frequency daily metric"))
        assertFalse(healthStoreSource.contains("Skipped repeated daily metric rejection"))
        assertFalse(healthStoreSource.contains("Skipped repeated activity rejection"))
        assertFalse(healthStoreSource.contains("Skipped repeated passive activity"))
        assertFalse(healthStoreSource.contains("Skipped repeated availability diagnostic"))
        assertTrue(healthStoreSource.contains("shouldSkipBatteryProfileRejectedActivityDiagnostic"))
        assertTrue(healthStoreSource.contains("fun appendMotionSummary("))
        assertTrue(healthStoreSource.contains("\"motion_summary\""))
        assertTrue(healthStoreSource.contains("shouldSkipBatteryProfileAvailabilityDiagnostic"))
        assertTrue(healthStoreSource.contains("isBatteryProfileSourceOnlyAvailability"))
        assertTrue(healthStoreSource.contains("putBatteryProfileSourceOnlyAvailabilityLatestFields"))
        assertTrue(healthStoreSource.contains("androidRawHeartbeatCapabilityOwnsPrimaryHrv"))
        assertTrue(healthStoreSource.contains("RecorderBatteryLifePolicy.PASSIVE_ACTIVITY_MIN_UPDATE_INTERVAL_MS"))
        assertTrue(healthStoreSource.contains("RecorderBatteryLifePolicy.REJECTED_ACTIVITY_DIAGNOSTIC_MIN_INTERVAL_MS"))
        assertTrue(healthStoreSource.contains("RecorderBatteryLifePolicy.DYNAMIC_FACE_EVENT_EMIT_INTERVAL_MS"))
        assertTrue(healthStoreSource.contains("RecorderBatteryLifePolicy.COMPLICATION_EVENT_EMIT_INTERVAL_MS"))
        assertTrue(healthStoreSource.contains("RecorderBatteryLifePolicy.STRESS_EVENT_EMIT_INTERVAL_MS"))
        assertTrue(healthStoreSource.contains("DynamicFaceEvent.decisionEmissionSignature"))
        assertTrue(healthStoreSource.contains("ComplicationInsightEvent.decisionEmissionSignature"))
        assertTrue(dynamicFaceEventSource.contains("fun emissionSignature(state: DynamicFaceState?)"))
        assertTrue(dynamicFaceEventSource.contains("fun decisionEmissionSignature("))
        assertTrue(complicationInsightEventSource.contains("fun emissionSignature(presentation: ClawHarkPresentation)"))
        assertTrue(complicationInsightEventSource.contains("fun decisionEmissionSignature("))
        assertTrue(mainActivitySource.contains("delay(RecorderBatteryLifePolicy.MAIN_ACTIVITY_REFRESH_MS)"))
        assertTrue(mainActivitySource.contains("private fun mainMicRearmNeeded(status: ClawHarkStatus): Boolean"))
        assertTrue(mainActivitySource.contains("val status = readStatus()"))
        assertTrue(mainActivitySource.contains("forceRearm || (rearmExisting && mainMicRearmNeeded(status))"))
        assertTrue(mainActivitySource.contains("private fun launchForegroundMicRearm(reason: String): Boolean"))
        assertTrue(mainActivitySource.contains("prepareVisibleMicRearmHostWindow()"))
        assertTrue(mainActivitySource.contains("requestForegroundServiceMicRearm(reason)"))
        assertTrue(mainActivitySource.contains("Requesting foreground-service microphone rearm from visible MainActivity"))
        assertTrue(mainActivitySource.contains("delay(VISIBLE_MIC_REARM_LAUNCH_DELAY_MS)"))
        assertTrue(mainActivitySource.contains("VISIBLE_MIC_REARM_LAUNCH_DELAY_MS = 1_500L"))
        assertTrue(mainActivitySource.contains("setShowWhenLocked(true)"))
        assertTrue(mainActivitySource.contains("setTurnScreenOn(true)"))
        assertTrue(mainActivitySource.contains("WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON"))
        assertTrue(mainActivitySource.contains("requestDismissKeyguard(this, null)"))
        assertTrue(mainActivitySource.contains("startActivity(Intent(this@MainActivity, MicRearmActivity::class.java).apply"))
        assertTrue(mainActivitySource.contains("if (!shouldRearm) foregroundMicRearmRequested = false"))
        assertTrue(mainActivitySource.contains("status.micRearmInFlight ||"))
        assertTrue(mainActivitySource.contains("status.audioReadRestartInFlight ||"))
        assertTrue(mainActivitySource.contains("private fun consumeMicRearmIntent()"))
        assertTrue(mainActivitySource.contains("if (forceMicRearm) consumeMicRearmIntent()"))
        assertTrue(mainActivitySource.contains("ClawHarkStatusReader.read(filesDir, fallbackChunks)"))
        assertTrue(agentFaceActivitySource.contains("requestForegroundServiceMicRearm(reason)"))
        assertTrue(agentFaceActivitySource.contains("Requesting foreground-service microphone rearm from visible Agent Face"))
        assertTrue(agentFaceActivitySource.contains("putExtra(RecordingService.EXTRA_REFRESH_AGENT_FACE, true)"))
        assertTrue(agentFaceActivitySource.contains("delay(VISIBLE_MIC_REARM_LAUNCH_DELAY_MS)"))
        assertTrue(agentFaceActivitySource.contains("VISIBLE_MIC_REARM_LAUNCH_DELAY_MS = 1_500L"))
        assertFalse(agentFaceActivitySource.contains("FLAG_KEEP_SCREEN_ON"))
        assertFalse(agentFaceActivitySource.contains("setTurnScreenOn(true)"))
        assertFalse(agentFaceActivitySource.contains("ensureRecordingStarted(reason = \"agent-face-created\")"))
        assertTrue(agentFaceActivitySource.contains("delay(RecorderBatteryLifePolicy.AGENT_FACE_RENDER_INTERVAL_MS)"))
        assertTrue(agentFaceActivitySource.contains("private var driveSyncRunning = false"))
        assertTrue(agentFaceActivitySource.contains("private var lastAutomaticDriveSyncAtMs = 0L"))
        assertTrue(
            agentFaceActivitySource.contains(
                "AUTOMATIC_DRIVE_SYNC_MIN_INTERVAL_MS =\n            RecorderBatteryLifePolicy.AGENT_FACE_SYNC_INTERVAL_MS"
            )
        )
        assertTrue(agentFaceActivitySource.contains("if (driveSyncRunning)"))
        assertTrue(agentFaceActivitySource.contains("syncFromDrive(force = false)"))
        assertTrue(agentFaceActivitySource.contains("RecordingService.ACTION_ENSURE_RECORDING"))
        assertTrue(agentFaceActivitySource.contains("RecordingService.ACTION_REARM_MIC"))
        assertTrue(agentFaceActivitySource.contains("override fun onNewIntent(intent: Intent?)"))
        assertTrue(agentFaceActivitySource.contains("private fun launchForegroundMicRearm(reason: String): Boolean"))
        assertTrue(agentFaceActivitySource.contains("private fun agentFaceMicRearmNeeded(status: ClawHarkStatus): Boolean"))
        assertTrue(agentFaceActivitySource.contains("status.micRearmInFlight ||"))
        assertTrue(agentFaceActivitySource.contains("status.audioReadRestartInFlight ||"))
        assertTrue(agentFaceActivitySource.contains("status.micSilencedBySystem ||"))
        assertTrue(
            agentFaceActivitySource.contains(
                "(status.recorderServiceRecording && (!status.audioRecordActive || !status.micHardwareActive))"
            )
        )
        assertTrue(agentFaceActivitySource.contains("if (!shouldRearm) foregroundMicRearmRequested = false"))
        assertTrue(agentFaceActivitySource.contains("private fun consumeMicRearmIntent()"))
        assertTrue(agentFaceActivitySource.contains("if (forceMicRearm) consumeMicRearmIntent()"))
        assertTrue(
            agentWatchFaceSource.contains(
                "CanvasType.SOFTWARE,\n    RecorderBatteryLifePolicy.AGENT_FACE_RENDER_INTERVAL_MS,"
            )
        )
        assertFalse(agentWatchFaceSource.contains("CanvasType.SOFTWARE,\n    1_000L,"))
        assertTrue(micRearmActivitySource.contains("REARM_SERVICE_START_DELAY_MS = 1_500L"))
        assertTrue(micRearmActivitySource.contains("DIRECT_REARM_AFTER_FALLBACK_DELAY_MS = REARM_SERVICE_START_DELAY_MS + 500L"))
        assertTrue(micRearmActivitySource.contains("REARM_VISIBLE_MS = 30_000L"))
        assertTrue(micRearmActivitySource.contains("setShowWhenLocked(true)"))
        assertTrue(micRearmActivitySource.contains("setTurnScreenOn(true)"))
        assertTrue(micRearmActivitySource.contains("requestDismissKeyguard(this, null)"))
        assertTrue(micRearmActivitySource.contains("override fun onResume()"))
        assertTrue(micRearmActivitySource.contains("requestForegroundServiceMicRearm(\"visible-activity-resume\")"))
        assertTrue(
            micRearmActivitySource.indexOf("requestForegroundServiceMicRearm(\"visible-activity-resume\")") <
                micRearmActivitySource.indexOf("bindService(Intent(this, RecordingService::class.java), connection, Context.BIND_AUTO_CREATE)")
        )
        assertTrue(micRearmActivitySource.contains("bindService(Intent(this, RecordingService::class.java), connection, Context.BIND_AUTO_CREATE)"))
        assertTrue(micRearmActivitySource.contains("boundService.rearmMicFromVisibleActivity(rearmReason)"))
        assertTrue(micRearmActivitySource.contains("handler.postDelayed(::requestForegroundMicRearm, DIRECT_REARM_AFTER_FALLBACK_DELAY_MS)"))
        assertTrue(micRearmActivitySource.contains("MicRearmVisibleRecoveryPolicy.needsVisibleRearm"))
        assertTrue(micRearmActivitySource.contains("Rearming microphone from visible foreground activity"))
        assertTrue(micRearmActivitySource.contains("Requesting microphone rearm through foreground service fallback"))
    }

    @Test
    fun warLogAnalyzerTurnsWatchSoakEvidenceIntoBatteryAndMicGates() {
        val passingRows = (0..6).map { index ->
            val timestampMs = index * 10 * 60 * 1000L + 1_000L
            val row = if (index == 0 || index == 6) {
                soakRow(
                    timestampMs = timestampMs,
                    batteryLevel = 100 - (index * 5 / 6),
                    recording = true,
                    audioRecordActive = true,
                    micHardwareActive = true,
                    micSilenced = false
                )
            } else {
                soakMicStatusRow(
                    timestampMs = timestampMs,
                    recording = true,
                    audioRecordActive = true,
                    micHardwareActive = true,
                    micSilenced = false
                )
            }
            row.apply {
                if (index == 6) {
                    put("agent_face_priority_selection_outcome", "selected_drive")
                    put("agent_face_decision_signature", "sig-root-weather-80")
                    put("agent_face_decision_signature_version", 1)
                    put("agent_face_priority_feedback_schema_version", 1)
                    put("samsung_health_sensor_sdk_available", true)
                    put("samsung_health_platform_connected", true)
                    put("samsung_heart_rate_ibi_supported", true)
                    put("samsung_heart_rate_tracker_started", true)
                    put("samsung_health_sensor_tracker_types", JSONArray().put("HEART_RATE_CONTINUOUS"))
                    put("samsung_health_sensor_started_tracker_types", JSONArray().put("HEART_RATE_CONTINUOUS"))
                    put("samsung_health_sensor_tracker_start_errors", JSONArray())
                    put(
                        "agent_face_priority_feedback_events",
                        JSONArray()
                            .put(
                                JSONObject()
                                    .put("target", "root")
                                    .put("feedback_key", "root-weather-80")
                                    .put("feedback_key_source", "companion")
                                    .put("feedback_key_generated", false)
                                    .put("outcome", "selected_drive")
                                    .put("reason", "root_priority_selected_drive")
                                    .put("decision_signature", "sig-root-weather-80")
                                    .put("decision_signature_version", 1)
                                    .put("effective_priority", 80)
                                    .put("base_priority", 80)
                                    .put("priority_fresh_for_ms", 600_000L)
                                    .put("priority_decay_per_hour", 12.0)
                                    .put("mode", "agent_drive")
                                    .put("visible_line_count", 4)
                                    .put("min_visible_lines", 3)
                                    .put("min_takeover_priority", 25)
                                    .put("selected", true)
                                    .put("candidate", true)
                                    .put("priority_margin", -16)
                                    .put("competing_mode", "heart_rate_attention")
                                    .put("competing_priority", 64)
                                    .put("competing_priority_source", "local")
                                    .put("competing_protected", false)
                            )
                            .put(
                                JSONObject()
                                    .put("target", "dynamic_context")
                                    .put("feedback_key", "dynamic-weather-70")
                                    .put("feedback_key_source", "companion")
                                    .put("feedback_key_generated", false)
                                    .put("outcome", "lost_to_local")
                                    .put("reason", "lost_to_local_heart_rate_high")
                                    .put("decision_signature", "sig-root-weather-80")
                                    .put("decision_signature_version", 1)
                                    .put("effective_priority", 70)
                                    .put("base_priority", 80)
                                    .put("priority_fresh_for_ms", 600_000L)
                                    .put("priority_decay_per_hour", 12.0)
                                    .put("mode", "weather")
                                    .put("visible_line_count", 4)
                                    .put("min_visible_lines", 3)
                                    .put("min_takeover_priority", 25)
                                    .put("selected", false)
                                    .put("candidate", true)
                                    .put("priority_margin", 10)
                                    .put("competing_mode", "heart_rate_high")
                                    .put("competing_priority", 80)
                                    .put("competing_priority_source", "local")
                                    .put("competing_protected", false)
                            )
                    )
                }
            }
        }
        val passingRowsWithMotion = passingRows + JSONObject()
            .put("type", "motion_summary")
            .put("timestamp_ms", 6 * 10 * 60 * 1000L + 2_000L)
            .put("sample_rate_hz", 14.0)
            .put("sample_count", 120)
            .put("std_magnitude_g", 0.04)
            .put("max_delta_g", 0.12)
            .put("movement_active", false) +
            soakDriveTransferAttributionRow(6 * 10 * 60 * 1000L + 3_000L)
        val passingRoot = writeWarLogBundle(
            "passing",
            passingRowsWithMotion
        )
        val passing = runWarLogAnalyzer(
            passingRoot,
            "--json",
            "--require-mic",
            "--require-16h",
            "--require-battery-rows",
            "--require-priority-feedback",
            "--require-priority-feedback-freshness",
            "--require-priority-feedback-signatures",
            "--require-priority-feedback-embedded-signatures",
            "--require-priority-feedback-target",
            "root",
            "--require-priority-feedback-target",
            "dynamic_context",
            "--require-priority-feedback-outcome",
            "selected_drive",
            "--require-priority-feedback-outcome",
            "lost_to_local",
            "--require-priority-feedback-target-outcome",
            "root:selected_drive",
            "--require-priority-feedback-target-outcome",
            "dynamic_context:lost_to_local",
            "--require-priority-feedback-event",
            "dynamic_context:lost_to_local:lost_to_local_heart_rate_high:heart_rate_high:10:dynamic-weather-70",
            "--require-priority-feedback-unprotected-competitor",
            "--require-priority-feedback-competitor-source",
            "local",
            "--min-priority-feedback-keys",
            "2",
            "--require-priority-feedback-schema-version",
            "1",
            "--require-priority-feedback-decision-signature-version",
            "1",
            "--require-priority-feedback-embedded-decision-signature-version",
            "1",
            "--require-samsung-sdk-audit",
            "--require-samsung-sdk-available",
            "--require-samsung-platform-connected",
            "--require-samsung-ibi-ready",
            "--require-current-battery-profile",
            "--min-hours",
            "1",
            "--max-health-events-per-hour",
            "10",
            "--max-event-type-rate",
            "daily_metric:0",
            "--max-event-type-rate",
            "battery_runtime:2"
        )

        assertEquals(passing.output, 0, passing.exitCode)
        val passingJson = JSONObject(passing.output)
        val textSummary = runWarLogAnalyzer(passingRoot, "--summary", "--min-hours", "1")

        assertEquals(textSummary.output, 0, textSummary.exitCode)
        assertTrue(textSummary.output.contains("ClawHark war-log analysis"))
        assertTrue(textSummary.output.contains("battery: 100% -> 95%"))
        assertTrue(textSummary.output.contains("readiness: all_day_ready="))
        assertTrue(textSummary.output.contains("result: OK"))
        assertTrue(passingJson.getJSONObject("mic").getBoolean("healthy"))
        assertTrue(passingJson.getJSONObject("mic").getBoolean("continuous"))
        assertEquals(10 * 60 * 1000L, passingJson.getJSONObject("mic").getLong("max_evidence_gap_ms"))
        assertEquals(15 * 60 * 1000L, passingJson.getJSONObject("mic").getLong("max_allowed_evidence_gap_ms"))
        assertEquals(2.0, passingJson.getJSONObject("event_rates_per_hour").getDouble("battery_runtime"), 0.01)
        assertEquals(0.0, passingJson.getJSONObject("event_rates_per_hour").optDouble("daily_metric", 0.0), 0.001)
        assertTrue(passingJson.getJSONArray("top_event_types").getJSONObject(0).has("rate_per_hour"))
        assertTrue(passingJson.getJSONObject("event_bytes_by_type").has("battery_runtime"))
        assertTrue(passingJson.getJSONArray("top_event_type_bytes").getJSONObject(0).has("bytes_per_hour"))
        assertTrue(passingJson.getJSONObject("battery").getBoolean("meets_16h_target"))
        assertEquals(
            RecorderBatteryLifePolicy.AUDIO_CHUNK_DURATION_MS.toInt(),
            passingJson.getJSONObject("audio").getInt("latest_chunk_duration_ms")
        )
        assertEquals(
            RecorderBatteryLifePolicy.AUDIO_READ_BUFFER_MS.toInt(),
            passingJson.getJSONObject("audio").getInt("latest_audio_read_buffer_ms")
        )
        assertEquals(16_000, passingJson.getJSONObject("audio").getInt("latest_sample_rate_hz"))
        assertEquals(32_000, passingJson.getJSONObject("audio").getInt("latest_aac_bit_rate_bps"))
        assertEquals(1, passingJson.getJSONObject("movement").getInt("motion_summary_rows"))
        assertEquals(
            14.0,
            passingJson.getJSONObject("movement")
                .getJSONObject("motion_summary_sample_rate_hz")
                .getDouble("average"),
            0.001
        )
        val batteryProfile = passingJson.getJSONObject("battery_profile")
        val latestProfile = batteryProfile.getJSONObject("latest")
        assertEquals("16h_mic_always_on", latestProfile.getString("battery_profile_name"))
        assertEquals(
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_INTERVAL_MS,
            latestProfile.getLong("recording_upload_interval_ms")
        )
        assertEquals(RecordingUploadBudgetPolicy.POLICY, latestProfile.getString("recording_upload_policy"))
        assertEquals(RecordingUploadBudgetPolicy.STRATEGY, latestProfile.getString("recording_upload_strategy"))
        assertEquals(
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_TRICKLE_INTERVAL_MS,
            latestProfile.getLong("recording_upload_trickle_interval_ms")
        )
        assertEquals(
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_BACKLOG_DRAIN_RETRY_MS,
            latestProfile.getLong("recording_upload_backlog_drain_retry_ms")
        )
        assertEquals(
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_NORMAL_MAX_FILES_PER_WINDOW,
            latestProfile.getInt("recording_upload_normal_max_files_per_window")
        )
        assertEquals(
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_FORCE_CRITICAL_MAX_FILES_PER_WINDOW,
            latestProfile.getInt("recording_upload_force_critical_max_files_per_window")
        )
        assertEquals(
            RecorderBatteryLifePolicy.HEALTH_UPLOAD_INTERVAL_MS,
            latestProfile.getLong("health_upload_interval_ms")
        )
        assertEquals(
            RecorderBatteryLifePolicy.AGENT_FACE_SYNC_INTERVAL_MS,
            latestProfile.getLong("agent_face_sync_interval_ms")
        )
        assertEquals(
            RecorderBatteryLifePolicy.AGENT_FACE_RENDER_INTERVAL_MS,
            latestProfile.getLong("agent_face_render_interval_ms")
        )
        assertEquals(
            RecorderBatteryLifePolicy.MAIN_ACTIVITY_REFRESH_MS,
            latestProfile.getLong("main_activity_refresh_ms")
        )
        assertTrue(latestProfile.getBoolean("startup_agent_face_sync_enabled"))
        assertEquals(
            RecorderBatteryLifePolicy.MIC_HEALTH_CHECK_INTERVAL_MS,
            latestProfile.getLong("mic_health_check_interval_ms")
        )
        assertEquals(
            RecorderBatteryLifePolicy.MIC_HEARTBEAT_INTERVAL_MS,
            latestProfile.getLong("mic_heartbeat_interval_ms")
        )
        assertEquals(
            RecorderBatteryLifePolicy.ROUTINE_MAINTENANCE_INTERVAL_MS,
            latestProfile.getLong("routine_maintenance_interval_ms")
        )
        assertEquals(
            RecorderBatteryLifePolicy.WATCHDOG_HEALTHY_RESTART_INTERVAL_MS,
            latestProfile.getLong("watchdog_healthy_restart_interval_ms")
        )
        assertEquals(
            RecorderBatteryLifePolicy.WATCHDOG_IMMEDIATE_RESTART_DELAY_MS,
            latestProfile.getLong("watchdog_immediate_restart_delay_ms")
        )
        assertFalse(latestProfile.getBoolean("continuous_health_services_measure_enabled"))
        assertFalse(latestProfile.getBoolean("raw_heart_rate_sensor_fallback_enabled"))
        assertFalse(latestProfile.getBoolean("raw_heartbeat_hrv_enabled"))
        assertTrue(latestProfile.getBoolean("samsung_heart_rate_continuous_hrv_enabled"))
        assertFalse(latestProfile.getBoolean("samsung_eda_continuous_tracking_enabled"))
        assertTrue(latestProfile.getBoolean("continuous_samsung_health_sensor_tracking_enabled"))
        assertEquals(
            RecorderBatteryLifePolicy.SAMSUNG_HEART_RATE_CONTINUOUS_HRV_EMIT_INTERVAL_MS,
            latestProfile.getLong("samsung_heart_rate_continuous_hrv_emit_interval_ms")
        )
        assertEquals(
            RecorderBatteryLifePolicy.SAMSUNG_HEART_RATE_CONTINUOUS_DIAGNOSTIC_INTERVAL_MS,
            latestProfile.getLong("samsung_heart_rate_continuous_diagnostic_interval_ms")
        )
        assertTrue(latestProfile.getBoolean("passive_heart_rate_enabled"))
        assertTrue(latestProfile.getBoolean("passive_user_activity_enabled"))
        assertTrue(latestProfile.getBoolean("passive_daily_metrics_enabled"))
        val drive = passingJson.getJSONObject("drive")
        assertTrue(drive.getInt("recording_upload_budget_rows") > 0)
        assertTrue(drive.getJSONObject("recording_upload_strategies").has(RecordingUploadBudgetPolicy.STRATEGY))
        assertTrue(
            drive.getJSONObject("recording_upload_budget_reasons")
                .has("trickle_budgeted+normal+mic_never_disabled")
        )
        assertEquals(
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_NORMAL_MAX_FILES_PER_WINDOW.toDouble(),
            drive.getJSONObject("recording_upload_batch_limit").getDouble("max"),
            0.001
        )
        assertEquals(1, drive.getInt("drive_transfer_attribution_rows"))
        assertEquals(
            662_800_000.0,
            drive.getJSONObject("drive_transfer_session_bytes").getDouble("max"),
            0.001
        )
        assertEquals(
            1.0,
            drive.getJSONObject("drive_transfer_session_battery_delta_percent").getDouble("max"),
            0.001
        )
        assertEquals(1, passingJson.getJSONObject("dynamic").getInt("priority_rows"))
        val feedback = passingJson.getJSONObject("priority_feedback")
        assertEquals(1, feedback.getInt("rows"))
        assertEquals(2, feedback.getInt("events"))
        assertEquals(2, feedback.getInt("events_with_priority_freshness"))
        assertEquals(2, feedback.getInt("events_with_priority_decay"))
        assertEquals(0, feedback.getInt("events_with_requested_freshness"))
        assertEquals(2, feedback.getInt("events_with_decision_signature"))
        assertEquals(2, feedback.getInt("events_with_decision_signature_version"))
        assertEquals(2, feedback.getInt("events_with_embedded_decision_signature"))
        assertEquals(2, feedback.getInt("events_with_embedded_decision_signature_version"))
        assertEquals(2, feedback.getInt("keys"))
        assertEquals(0, feedback.getInt("generated_keys"))
        assertEquals(2, feedback.getInt("companion_keys"))
        assertEquals(2, feedback.getJSONObject("feedback_key_sources").getInt("companion"))
        assertEquals(1, feedback.getInt("selected_events"))
        assertEquals(2, feedback.getInt("candidate_events"))
        assertEquals(0, feedback.getInt("competing_protected_events"))
        assertEquals(2, feedback.getInt("competing_unprotected_events"))
        assertEquals(2, feedback.getJSONObject("competing_priority_sources").getInt("local"))
        assertEquals(1, feedback.getJSONObject("schema_versions").getInt("1"))
        assertEquals(2, feedback.getJSONObject("decision_signature_versions").getInt("1"))
        assertEquals(2, feedback.getJSONObject("embedded_decision_signature_versions").getInt("1"))
        assertEquals(1, feedback.getJSONObject("targets").getInt("root"))
        assertEquals(1, feedback.getJSONObject("targets").getInt("dynamic_context"))
        assertEquals(1, feedback.getJSONObject("outcomes").getInt("selected_drive"))
        assertEquals(1, feedback.getJSONObject("outcomes").getInt("lost_to_local"))
        assertEquals(1, feedback.getJSONObject("target_outcomes").getInt("root:selected_drive"))
        assertEquals(1, feedback.getJSONObject("target_outcomes").getInt("dynamic_context:lost_to_local"))
        assertEquals(1, feedback.getJSONObject("competing_modes").getInt("heart_rate_high"))
        assertEquals(1, feedback.getJSONObject("competing_modes").getInt("heart_rate_attention"))
        assertEquals(
            1,
            feedback.getJSONObject("event_patterns")
                .getInt("dynamic_context:lost_to_local:lost_to_local_heart_rate_high:heart_rate_high:10")
        )
        assertEquals(
            1,
            feedback.getJSONObject("keyed_event_patterns")
                .getInt("dynamic_context:lost_to_local:lost_to_local_heart_rate_high:heart_rate_high:10:dynamic-weather-70")
        )
        assertEquals(-16.0, feedback.getJSONObject("priority_margin").getDouble("min"), 0.001)
        assertEquals(10.0, feedback.getJSONObject("priority_margin").getDouble("max"), 0.001)
        assertEquals(-3.0, feedback.getJSONObject("priority_margin").getDouble("average"), 0.001)
        assertEquals(2, feedback.getJSONObject("priority_fresh_for_ms").getInt("count"))
        assertEquals(600_000.0, feedback.getJSONObject("priority_fresh_for_ms").getDouble("average"), 0.001)
        assertEquals(2, feedback.getJSONObject("priority_decay_per_hour").getInt("count"))
        assertEquals(12.0, feedback.getJSONObject("priority_decay_per_hour").getDouble("average"), 0.001)
        assertEquals(0, feedback.getJSONObject("priority_requested_fresh_for_ms").getInt("count"))
        assertTrue(feedback.getJSONArray("recent_events").toString().contains("sig-root-weather-80"))
        assertTrue(feedback.getJSONArray("top_feedback_keys").toString().contains("root-weather-80"))
        assertTrue(feedback.getJSONArray("top_feedback_keys").toString().contains("dynamic-weather-70"))
        assertEquals(2, feedback.getInt("feedback_key_summary_count"))
        val feedbackKeySummaries = feedback.getJSONArray("feedback_key_summaries")
        val rootFeedbackSummary = feedbackSummary(feedbackKeySummaries, "root-weather-80")
        assertEquals(1, rootFeedbackSummary.getInt("events"))
        assertEquals(1, rootFeedbackSummary.getInt("selected_events"))
        assertEquals(1, rootFeedbackSummary.getInt("candidate_events"))
        assertEquals(1, rootFeedbackSummary.getInt("competing_unprotected_events"))
        assertEquals(1, rootFeedbackSummary.getJSONObject("competing_priority_sources").getInt("local"))
        assertEquals(1, rootFeedbackSummary.getJSONObject("targets").getInt("root"))
        assertEquals(1, rootFeedbackSummary.getJSONObject("outcomes").getInt("selected_drive"))
        assertEquals(1, rootFeedbackSummary.getJSONObject("target_outcomes").getInt("root:selected_drive"))
        assertEquals(1, rootFeedbackSummary.getJSONObject("competing_modes").getInt("heart_rate_attention"))
        assertEquals(-16.0, rootFeedbackSummary.getJSONObject("priority_margin").getDouble("min"), 0.001)
        assertEquals(80.0, rootFeedbackSummary.getJSONObject("effective_priority").getDouble("average"), 0.001)
        assertEquals(600_000.0, rootFeedbackSummary.getJSONObject("priority_fresh_for_ms").getDouble("average"), 0.001)
        assertEquals(12.0, rootFeedbackSummary.getJSONObject("priority_decay_per_hour").getDouble("average"), 0.001)
        assertEquals("sig-root-weather-80", rootFeedbackSummary.getJSONObject("latest_event").getString("decision_signature"))
        val dynamicFeedbackSummary = feedbackSummary(feedbackKeySummaries, "dynamic-weather-70")
        assertEquals(1, dynamicFeedbackSummary.getInt("events"))
        assertEquals(0, dynamicFeedbackSummary.getInt("selected_events"))
        assertEquals(1, dynamicFeedbackSummary.getInt("candidate_events"))
        assertEquals(1, dynamicFeedbackSummary.getInt("competing_unprotected_events"))
        assertEquals(1, dynamicFeedbackSummary.getJSONObject("competing_priority_sources").getInt("local"))
        assertEquals(1, dynamicFeedbackSummary.getJSONObject("targets").getInt("dynamic_context"))
        assertEquals(1, dynamicFeedbackSummary.getJSONObject("outcomes").getInt("lost_to_local"))
        assertEquals(1, dynamicFeedbackSummary.getJSONObject("target_outcomes").getInt("dynamic_context:lost_to_local"))
        assertEquals(1, dynamicFeedbackSummary.getJSONObject("competing_modes").getInt("heart_rate_high"))
        assertEquals(10.0, dynamicFeedbackSummary.getJSONObject("priority_margin").getDouble("max"), 0.001)
        assertEquals(70.0, dynamicFeedbackSummary.getJSONObject("effective_priority").getDouble("average"), 0.001)
        assertEquals(600_000.0, dynamicFeedbackSummary.getJSONObject("priority_fresh_for_ms").getDouble("average"), 0.001)
        assertEquals(12.0, dynamicFeedbackSummary.getJSONObject("priority_decay_per_hour").getDouble("average"), 0.001)
        val samsung = passingJson.getJSONObject("samsung")
        assertEquals(1, samsung.getInt("rows"))
        assertEquals(1, samsung.getInt("sdk_audited_rows"))
        assertEquals(1, samsung.getInt("sdk_available_rows"))
        assertEquals(1, samsung.getInt("platform_connected_rows"))
        assertEquals(1, samsung.getInt("ibi_supported_rows"))
        assertEquals(1, samsung.getInt("heart_rate_tracker_started_rows"))
        assertEquals(0, samsung.getInt("heart_rate_tracker_disabled_by_policy_rows"))
        assertTrue(samsung.getBoolean("ibi_ready"))
        assertTrue(samsung.getBoolean("heart_rate_tracker_started"))
        assertEquals(1, samsung.getJSONObject("tracker_types").getInt("HEART_RATE_CONTINUOUS"))
        assertFalse(samsung.getJSONObject("tracker_start_errors").has("continuous trackers disabled by 16h battery policy"))

        val passingWithExplicitGateNames = runWarLogAnalyzer(
            passingRoot,
            "--json",
            "--require-mic-always-on",
            "--require-16h-battery-profile",
            "--require-current-battery-profile"
        )

        assertEquals(passingWithExplicitGateNames.output, 0, passingWithExplicitGateNames.exitCode)

        val batteryRuntimeTraceRoot = writeWarLogBundle(
            "battery-runtime-trace",
            listOf(
                soakRow(
                    timestampMs = 1_000L,
                    batteryLevel = 96,
                    recording = true,
                    audioRecordActive = true,
                    micHardwareActive = true,
                    micSilenced = false
                )
                    .putAgentExecutorEvidence()
                    .putWatchfaceDecisionTrace("battery_runtime")
            )
        )
        val batteryRuntimeTrace = runWarLogAnalyzer(batteryRuntimeTraceRoot, "--json")

        assertEquals(batteryRuntimeTrace.output, 0, batteryRuntimeTrace.exitCode)
        val batteryTraceSummary = JSONObject(batteryRuntimeTrace.output).getJSONObject("watchface_decision_trace")
        assertEquals(1, batteryTraceSummary.getInt("rows"))
        assertEquals(1, batteryTraceSummary.getInt("battery_runtime_rows"))
        assertEquals(0, batteryTraceSummary.getInt("dynamic_face_rows"))
        assertEquals(0, batteryTraceSummary.getInt("complication_insight_rows"))
        assertEquals(1, batteryTraceSummary.getJSONObject("surfaces").getInt("battery_runtime"))
        assertEquals(1, batteryTraceSummary.getInt("authority_true"))
        assertEquals(1, batteryTraceSummary.getInt("payload_drive_backed_rows"))

        val requestedFreshnessRoot = writeWarLogBundle(
            "requested-freshness-feedback",
            passingRows.map { row ->
                JSONObject(row.toString()).apply {
                    optJSONArray("agent_face_priority_feedback_events")
                        ?.optJSONObject(0)
                        ?.put("priority_requested_fresh_for_ms", 24 * 60 * 60 * 1000L)
                }
            }
        )
        val requestedFreshness = runWarLogAnalyzer(
            requestedFreshnessRoot,
            "--json",
            "--require-priority-feedback",
            "--require-priority-feedback-freshness",
            "--require-priority-feedback-requested-freshness",
            "--min-hours",
            "1"
        )

        assertEquals(requestedFreshness.output, 0, requestedFreshness.exitCode)
        val requestedFreshnessFeedback = JSONObject(requestedFreshness.output).getJSONObject("priority_feedback")
        assertEquals(1, requestedFreshnessFeedback.getInt("events_with_requested_freshness"))
        assertEquals(1, requestedFreshnessFeedback.getJSONObject("priority_requested_fresh_for_ms").getInt("count"))
        assertEquals(
            24 * 60 * 60 * 1000.0,
            requestedFreshnessFeedback.getJSONObject("priority_requested_fresh_for_ms").getDouble("max"),
            0.001
        )

        val missingFreshnessRoot = writeWarLogBundle(
            "missing-freshness-feedback",
            passingRows.map { row ->
                JSONObject(row.toString()).apply {
                    optJSONArray("agent_face_priority_feedback_events")?.let { events ->
                        for (eventIndex in 0 until events.length()) {
                            events.getJSONObject(eventIndex).remove("priority_fresh_for_ms")
                        }
                    }
                }
            }
        )
        val missingFreshness = runWarLogAnalyzer(
            missingFreshnessRoot,
            "--json",
            "--require-priority-feedback",
            "--require-priority-feedback-freshness",
            "--min-hours",
            "1"
        )

        assertEquals(missingFreshness.output, 1, missingFreshness.exitCode)
        assertTrue(
            missingFreshness.output,
            JSONObject(missingFreshness.output).getJSONArray("failures").join("\n")
                .contains("priority feedback events missing effective freshness windows: 0/2")
        )

        val missingDecayRoot = writeWarLogBundle(
            "missing-decay-feedback",
            passingRows.map { row ->
                JSONObject(row.toString()).apply {
                    optJSONArray("agent_face_priority_feedback_events")?.let { events ->
                        for (eventIndex in 0 until events.length()) {
                            events.getJSONObject(eventIndex).remove("priority_decay_per_hour")
                        }
                    }
                }
            }
        )
        val missingDecay = runWarLogAnalyzer(
            missingDecayRoot,
            "--json",
            "--require-priority-feedback",
            "--require-priority-feedback-decay",
            "--min-hours",
            "1"
        )

        assertEquals(missingDecay.output, 1, missingDecay.exitCode)
        assertTrue(
            missingDecay.output,
            JSONObject(missingDecay.output).getJSONArray("failures").join("\n")
                .contains("priority feedback events missing effective decay rates: 0/2")
        )

        val dailyMetricChurnRoot = writeWarLogBundle(
            "daily-metric-churn",
            passingRows + (0..12).map { index ->
                JSONObject()
                    .put("type", "daily_metric")
                    .put("timestamp_ms", 5_000L + index * 1_000L)
                    .put("metric", "steps_daily")
                    .put("value", 1_000 + index)
                    .put("source", "health_services_passive")
            }
        )
        val dailyMetricChurn = runWarLogAnalyzer(
            dailyMetricChurnRoot,
            "--json",
            "--min-hours",
            "1",
            "--max-event-type-rate",
            "daily_metric:12"
        )

        assertEquals(dailyMetricChurn.output, 1, dailyMetricChurn.exitCode)
        val dailyMetricChurnJson = JSONObject(dailyMetricChurn.output)
        assertEquals(13.0, dailyMetricChurnJson.getJSONObject("event_rates_per_hour").getDouble("daily_metric"), 0.001)
        assertTrue(
            dailyMetricChurn.output,
            dailyMetricChurnJson.getJSONArray("failures").join("\n")
                .contains("event type churn above limit: daily_metric 13.0 events/h > 12.0 events/h")
        )

        val oldProfileDiagnosticChurnRoot = writeWarLogBundle(
            "old-profile-diagnostic-churn",
            passingRows + listOf(
                JSONObject()
                    .put("type", "daily_metric_rejected")
                    .put("timestamp_ms", 7_000L)
                    .put("daily_metric_rejected_reason", "missing_timestamp"),
                JSONObject()
                    .put("type", "heart_rate_source_upgrade")
                    .put("timestamp_ms", 8_000L)
                    .put("heart_rate_source", "health_services_passive")
            )
        )
        val oldProfileDiagnosticChurn = runWarLogAnalyzer(
            oldProfileDiagnosticChurnRoot,
            "--json",
            "--min-hours",
            "1",
            "--max-event-type-rate",
            "daily_metric_rejected:0",
            "--max-event-type-rate",
            "heart_rate_source_upgrade:0"
        )

        assertEquals(oldProfileDiagnosticChurn.output, 1, oldProfileDiagnosticChurn.exitCode)
        val oldProfileDiagnosticFailures =
            JSONObject(oldProfileDiagnosticChurn.output).getJSONArray("failures").join("\n")
        assertTrue(
            oldProfileDiagnosticChurn.output,
            oldProfileDiagnosticFailures.contains("event type churn above limit: daily_metric_rejected ") &&
                oldProfileDiagnosticFailures.contains("daily_metric_rejected") &&
                oldProfileDiagnosticFailures.contains("> 0.0 events/h")
        )
        assertTrue(
            oldProfileDiagnosticChurn.output,
            oldProfileDiagnosticFailures.contains("event type churn above limit: heart_rate_source_upgrade ") &&
                oldProfileDiagnosticFailures.contains("heart_rate_source_upgrade") &&
                oldProfileDiagnosticFailures.contains("> 0.0 events/h")
        )

        val rowSignedOnlyRoot = writeWarLogBundle(
            "row-signed-only-feedback",
            passingRows.map {
                JSONObject(it.toString()).apply {
                    optJSONArray("agent_face_priority_feedback_events")?.let { events ->
                        for (eventIndex in 0 until events.length()) {
                            events.getJSONObject(eventIndex)
                                .remove("decision_signature")
                            events.getJSONObject(eventIndex)
                                .remove("decision_signature_version")
                        }
                    }
                }
            }
        )
        val rowSignedOnlyEmbeddedGate = runWarLogAnalyzer(
            rowSignedOnlyRoot,
            "--json",
            "--require-mic",
            "--require-16h",
            "--require-battery-rows",
            "--require-priority-feedback",
            "--require-priority-feedback-signatures",
            "--require-priority-feedback-embedded-signatures",
            "--require-priority-feedback-embedded-decision-signature-version",
            "1",
            "--min-hours",
            "1"
        )

        assertEquals(rowSignedOnlyEmbeddedGate.output, 1, rowSignedOnlyEmbeddedGate.exitCode)
        val rowSignedOnlyEmbeddedFailures =
            JSONObject(rowSignedOnlyEmbeddedGate.output).getJSONArray("failures").join("\n")
        assertTrue(
            rowSignedOnlyEmbeddedGate.output,
            rowSignedOnlyEmbeddedFailures.contains(
                "priority feedback events missing embedded decision signatures: 0/2"
            )
        )
        assertTrue(
            rowSignedOnlyEmbeddedGate.output,
            rowSignedOnlyEmbeddedFailures.contains(
                "priority feedback events missing embedded decision signature version 1: 0/2"
            )
        )

        val eventSignedRoot = writeWarLogBundle(
            "event-signed-feedback",
            passingRows.map {
                JSONObject(it.toString()).apply {
                    val signature = optString("agent_face_decision_signature")
                    optJSONArray("agent_face_priority_feedback_events")?.let { events ->
                        for (eventIndex in 0 until events.length()) {
                            events.getJSONObject(eventIndex)
                                .put("decision_signature", signature)
                                .put("decision_signature_version", 1)
                        }
                    }
                    remove("agent_face_decision_signature")
                    remove("agent_face_decision_signature_version")
                }
            }
        )
        val eventSigned = runWarLogAnalyzer(
            eventSignedRoot,
            "--json",
            "--require-mic",
            "--require-16h",
            "--require-battery-rows",
            "--require-priority-feedback",
            "--require-priority-feedback-signatures",
            "--require-priority-feedback-embedded-signatures",
            "--require-priority-feedback-schema-version",
            "1",
            "--require-priority-feedback-decision-signature-version",
            "1",
            "--require-priority-feedback-embedded-decision-signature-version",
            "1",
            "--min-hours",
            "1"
        )

        assertEquals(eventSigned.output, 0, eventSigned.exitCode)
        val eventSignedFeedback = JSONObject(eventSigned.output).getJSONObject("priority_feedback")
        assertEquals(2, eventSignedFeedback.getInt("events_with_decision_signature"))
        assertEquals(2, eventSignedFeedback.getInt("events_with_decision_signature_version"))
        assertEquals(2, eventSignedFeedback.getInt("events_with_embedded_decision_signature"))
        assertEquals(2, eventSignedFeedback.getInt("events_with_embedded_decision_signature_version"))
        assertEquals(2, eventSignedFeedback.getJSONObject("decision_signature_versions").getInt("1"))
        assertEquals(2, eventSignedFeedback.getJSONObject("embedded_decision_signature_versions").getInt("1"))
        assertTrue(
            eventSigned.output,
            eventSignedFeedback.getJSONArray("recent_events").toString().contains("sig-root-weather-80")
        )

        val highChurn = runWarLogAnalyzer(
            passingRoot,
            "--json",
            "--max-health-events-per-hour",
            "3",
            "--min-hours",
            "1"
        )

        assertEquals(highChurn.output, 1, highChurn.exitCode)
        val highChurnJson = JSONObject(highChurn.output)
        assertTrue(highChurnJson.getDouble("event_rate_per_hour") >= 8.9)
        assertTrue(highChurnJson.getDouble("event_rate_per_hour_exact") >= 8.9)
        assertTrue(
            highChurn.output,
            highChurnJson.getJSONArray("failures").join("\n")
                .contains("events/h > 3.0 events/h")
        )

        val roundedDownChurnRoot = writeWarLogBundle(
            "rounded-down-churn",
            listOf(
                soakRow(
                    timestampMs = 1_000L,
                    batteryLevel = 100,
                    recording = true,
                    audioRecordActive = true,
                    micHardwareActive = true,
                    micSilenced = false
                ),
                soakRow(
                    timestampMs = 1_800_820L,
                    batteryLevel = 99,
                    recording = true,
                    audioRecordActive = true,
                    micHardwareActive = true,
                    micSilenced = false
                ),
                soakRow(
                    timestampMs = 3_600_640L,
                    batteryLevel = 98,
                    recording = true,
                    audioRecordActive = true,
                    micHardwareActive = true,
                    micSilenced = false
                )
            )
        )
        val roundedDownChurn = runWarLogAnalyzer(
            roundedDownChurnRoot,
            "--json",
            "--max-health-events-per-hour",
            "3"
        )

        assertEquals(roundedDownChurn.output, 1, roundedDownChurn.exitCode)
        val roundedDownChurnJson = JSONObject(roundedDownChurn.output)
        assertEquals(3.0, roundedDownChurnJson.getDouble("event_rate_per_hour"), 0.001)
        assertEquals(3.0003, roundedDownChurnJson.getDouble("event_rate_per_hour_exact"), 0.00001)
        assertTrue(
            roundedDownChurn.output,
            roundedDownChurnJson.getJSONArray("failures").join("\n")
                .contains("health JSONL churn above limit: 3.0003 events/h > 3.0 events/h")
        )

        val parseErrorRoot = writeWarLogBundle(
            "parse-error",
            passingRows
        )
        File(parseErrorRoot, "drive-health/health.jsonl").appendText("\n{\"broken\"\n")
        val parseErrorRun = runWarLogAnalyzer(
            parseErrorRoot,
            "--json",
            "--require-valid-jsonl",
            "--require-mic",
            "--require-16h",
            "--require-battery-rows",
            "--min-hours",
            "1"
        )

        assertEquals(parseErrorRun.output, 1, parseErrorRun.exitCode)
        val parseErrorJson = JSONObject(parseErrorRun.output)
        assertEquals(1, parseErrorJson.getInt("parse_error_count"))
        assertTrue(parseErrorJson.getJSONArray("parse_errors").getString(0).startsWith("health.jsonl:8:"))
        assertTrue(
            parseErrorRun.output,
            parseErrorJson.getJSONArray("failures").join("\n").contains("JSONL parse errors present: 1")
        )

        val noSamsungRoot = writeWarLogBundle(
            "no-samsung",
            passingRows.map {
                JSONObject(it.toString()).apply {
                    remove("samsung_health_sensor_sdk_available")
                    remove("samsung_health_platform_connected")
                    remove("samsung_heart_rate_ibi_supported")
                    remove("samsung_heart_rate_tracker_started")
                    remove("samsung_health_sensor_tracker_types")
                    remove("samsung_health_sensor_started_tracker_types")
                    remove("samsung_health_sensor_tracker_start_errors")
                }
            }
        )
        val noSamsung = runWarLogAnalyzer(
            noSamsungRoot,
            "--json",
            "--require-mic",
            "--require-16h",
            "--require-battery-rows",
            "--require-samsung-sdk-audit",
            "--require-samsung-sdk-available",
            "--require-samsung-platform-connected",
            "--require-samsung-ibi-ready",
            "--min-hours",
            "1"
        )

        assertEquals(noSamsung.output, 1, noSamsung.exitCode)
        val noSamsungFailures = JSONObject(noSamsung.output).getJSONArray("failures").join("\n")
        assertTrue(noSamsung.output, noSamsungFailures.contains("Samsung SDK audit rows are missing"))
        assertTrue(noSamsung.output, noSamsungFailures.contains("Samsung SDK availability was not observed"))
        assertTrue(
            noSamsung.output,
            noSamsungFailures.contains("Samsung Health Platform connection was not observed")
        )
        assertTrue(noSamsung.output, noSamsungFailures.contains("Samsung IBI readiness missing"))

        val diagnosticsOnlySamsungRoot = writeWarLogBundle(
            "diagnostics-only-samsung",
            listOf(
                JSONObject()
                    .put("type", "health_capabilities")
                    .put("timestamp_ms", 1_000L)
                    .put("samsung_health_sensor_sdk_available", true)
                    .put("samsung_health_platform_connected", true)
                    .put("samsung_heart_rate_ibi_supported", true)
                    .put("samsung_heart_rate_tracker_started", false)
                    .put("samsung_health_sensor_tracker_types", JSONArray().put("HEART_RATE_CONTINUOUS"))
                    .put("samsung_health_sensor_started_tracker_types", JSONArray())
                    .put(
                        "samsung_health_sensor_tracker_start_errors",
                        JSONArray().put("continuous trackers disabled by 16h battery policy")
                    )
            )
        )
        val diagnosticsOnlySamsung = runWarLogAnalyzer(
            diagnosticsOnlySamsungRoot,
            "--json",
            "--require-samsung-ibi-ready"
        )

        assertEquals(diagnosticsOnlySamsung.output, 1, diagnosticsOnlySamsung.exitCode)
        val diagnosticsOnlyJson = JSONObject(diagnosticsOnlySamsung.output)
        assertFalse(diagnosticsOnlyJson.getJSONObject("samsung").getBoolean("ibi_ready"))
        assertEquals(
            1,
            diagnosticsOnlyJson.getJSONObject("samsung").getInt("heart_rate_tracker_disabled_by_policy_rows")
        )
        assertTrue(
            diagnosticsOnlySamsung.output,
            diagnosticsOnlyJson.getJSONArray("failures").join("\n")
                .contains("Samsung IBI readiness missing: need IBI support plus HEART_RATE_CONTINUOUS tracker started")
        )

        val missingFeedbackEvent = runWarLogAnalyzer(
            passingRoot,
            "--json",
            "--require-priority-feedback",
            "--require-priority-feedback-event",
            "dynamic_context:lost_to_local:lost_to_local_heart_rate_high:heart_rate_high:0:dynamic-weather-70"
        )

        assertEquals(missingFeedbackEvent.output, 1, missingFeedbackEvent.exitCode)
        assertTrue(
            missingFeedbackEvent.output,
            JSONObject(missingFeedbackEvent.output).getJSONArray("failures").join("\n")
                .contains(
                    "priority feedback event missing: " +
                        "dynamic_context:lost_to_local:lost_to_local_heart_rate_high:heart_rate_high:0:dynamic-weather-70"
                )
        )

        val noFeedbackRoot = writeWarLogBundle(
            "no-feedback",
            passingRows.map {
                JSONObject(it.toString()).apply {
                    remove("agent_face_priority_feedback_schema_version")
                    remove("agent_face_priority_feedback_events")
                    remove("agent_face_decision_signature")
                    remove("agent_face_decision_signature_version")
                }
            }
        )
        val noFeedback = runWarLogAnalyzer(
            noFeedbackRoot,
            "--json",
            "--require-mic",
            "--require-16h",
            "--require-battery-rows",
            "--require-priority-feedback",
            "--min-hours",
            "1"
        )

        assertEquals(noFeedback.output, 1, noFeedback.exitCode)
        val noFeedbackJson = JSONObject(noFeedback.output)
        assertEquals(0, noFeedbackJson.getJSONObject("priority_feedback").getInt("events"))
        assertTrue(
            noFeedback.output,
            noFeedbackJson.getJSONArray("failures").join("\n").contains("priority feedback events are missing")
        )

        val noProtectedCompetitor = runWarLogAnalyzer(
            passingRoot,
            "--json",
            "--require-mic",
            "--require-16h",
            "--require-battery-rows",
            "--require-priority-feedback",
            "--require-priority-feedback-protected-competitor",
            "--min-hours",
            "1"
        )

        assertEquals(noProtectedCompetitor.output, 1, noProtectedCompetitor.exitCode)
        val noProtectedCompetitorJson = JSONObject(noProtectedCompetitor.output)
        assertEquals(0, noProtectedCompetitorJson.getJSONObject("priority_feedback").getInt("competing_protected_events"))
        assertEquals(2, noProtectedCompetitorJson.getJSONObject("priority_feedback").getInt("competing_unprotected_events"))
        assertTrue(
            noProtectedCompetitor.output,
            noProtectedCompetitorJson.getJSONArray("failures").join("\n")
                .contains("priority feedback protected competitor is missing")
        )

        val noSafetyCompetitorSource = runWarLogAnalyzer(
            passingRoot,
            "--json",
            "--require-mic",
            "--require-16h",
            "--require-battery-rows",
            "--require-priority-feedback",
            "--require-priority-feedback-competitor-source",
            "safety",
            "--min-hours",
            "1"
        )

        assertEquals(noSafetyCompetitorSource.output, 1, noSafetyCompetitorSource.exitCode)
        val noSafetyCompetitorSourceJson = JSONObject(noSafetyCompetitorSource.output)
        assertEquals(
            2,
            noSafetyCompetitorSourceJson.getJSONObject("priority_feedback")
                .getJSONObject("competing_priority_sources")
                .getInt("local")
        )
        assertTrue(
            noSafetyCompetitorSource.output,
            noSafetyCompetitorSourceJson.getJSONArray("failures").join("\n")
                .contains("priority feedback competitor source missing: safety")
        )

        val protectedCompetitorRoot = writeWarLogBundle(
            "protected-competitor-feedback",
            passingRows.map {
                JSONObject(it.toString()).apply {
                    optJSONArray("agent_face_priority_feedback_events")?.let { events ->
                        events.getJSONObject(1)
                            .put("reason", "lost_to_local_heart_rate_critical")
                            .put("priority_margin", 0)
                            .put("competing_mode", "heart_rate_critical")
                            .put("competing_priority", 100)
                            .put("competing_priority_source", "local")
                            .put("competing_protected", true)
                    }
                }
            }
        )
        val protectedCompetitor = runWarLogAnalyzer(
            protectedCompetitorRoot,
            "--json",
            "--require-mic",
            "--require-16h",
            "--require-battery-rows",
            "--require-priority-feedback",
            "--require-priority-feedback-protected-competitor",
            "--min-hours",
            "1"
        )

        assertEquals(protectedCompetitor.output, 0, protectedCompetitor.exitCode)
        val protectedCompetitorFeedback = JSONObject(protectedCompetitor.output).getJSONObject("priority_feedback")
        assertEquals(1, protectedCompetitorFeedback.getInt("competing_protected_events"))
        assertEquals(1, protectedCompetitorFeedback.getInt("competing_unprotected_events"))
        assertTrue(
            protectedCompetitor.output,
            protectedCompetitorFeedback.getJSONArray("recent_events").toString()
                .contains("\"competing_protected\":true")
        )

        val mispairedFeedbackRoot = writeWarLogBundle(
            "mispaired-feedback",
            passingRows.map {
                JSONObject(it.toString()).apply {
                    optJSONArray("agent_face_priority_feedback_events")?.let { events ->
                        val rootEvent = JSONObject(events.getJSONObject(0).toString())
                            .put("outcome", "lost_to_local")
                            .put("reason", "mispaired_root_loss")
                        val dynamicEvent = JSONObject(events.getJSONObject(1).toString())
                            .put("outcome", "selected_drive")
                            .put("reason", "mispaired_dynamic_selected_drive")
                        put("agent_face_priority_feedback_events", JSONArray().put(rootEvent).put(dynamicEvent))
                    }
                }
            }
        )
        val mispairedFeedback = runWarLogAnalyzer(
            mispairedFeedbackRoot,
            "--json",
            "--require-mic",
            "--require-16h",
            "--require-battery-rows",
            "--require-priority-feedback",
            "--require-priority-feedback-target",
            "root",
            "--require-priority-feedback-target",
            "dynamic_context",
            "--require-priority-feedback-outcome",
            "selected_drive",
            "--require-priority-feedback-outcome",
            "lost_to_local",
            "--require-priority-feedback-target-outcome",
            "dynamic_context:lost_to_local",
            "--min-hours",
            "1"
        )

        assertEquals(mispairedFeedback.output, 1, mispairedFeedback.exitCode)
        val mispairedFeedbackJson = JSONObject(mispairedFeedback.output)
        assertEquals(1, mispairedFeedbackJson.getJSONObject("priority_feedback").getJSONObject("targets").getInt("root"))
        assertEquals(1, mispairedFeedbackJson.getJSONObject("priority_feedback").getJSONObject("targets").getInt("dynamic_context"))
        assertEquals(1, mispairedFeedbackJson.getJSONObject("priority_feedback").getJSONObject("outcomes").getInt("selected_drive"))
        assertEquals(1, mispairedFeedbackJson.getJSONObject("priority_feedback").getJSONObject("outcomes").getInt("lost_to_local"))
        assertTrue(
            mispairedFeedback.output,
            mispairedFeedbackJson.getJSONArray("failures").join("\n")
                .contains("priority feedback target/outcome missing: dynamic_context:lost_to_local")
        )

        val incompleteFeedbackRoot = writeWarLogBundle(
            "incomplete-feedback",
            passingRows.map {
                JSONObject(it.toString()).apply {
                    optJSONArray("agent_face_priority_feedback_events")?.let { events ->
                        put("agent_face_priority_feedback_events", JSONArray().put(events.getJSONObject(0)))
                    }
                }
            }
        )
        val incompleteFeedback = runWarLogAnalyzer(
            incompleteFeedbackRoot,
            "--json",
            "--require-mic",
            "--require-16h",
            "--require-battery-rows",
            "--require-priority-feedback",
            "--require-priority-feedback-signatures",
            "--require-priority-feedback-embedded-signatures",
            "--require-priority-feedback-target",
            "root",
            "--require-priority-feedback-target",
            "dynamic_context",
            "--require-priority-feedback-outcome",
            "selected_drive",
            "--require-priority-feedback-outcome",
            "lost_to_local",
            "--min-priority-feedback-keys",
            "2",
            "--require-priority-feedback-schema-version",
            "1",
            "--require-priority-feedback-decision-signature-version",
            "1",
            "--min-hours",
            "1"
        )

        assertEquals(incompleteFeedback.output, 1, incompleteFeedback.exitCode)
        val incompleteFeedbackFailures = JSONObject(incompleteFeedback.output).getJSONArray("failures").join("\n")
        assertTrue(
            incompleteFeedback.output,
            incompleteFeedbackFailures.contains("priority feedback target missing: dynamic_context")
        )
        assertTrue(
            incompleteFeedback.output,
            incompleteFeedbackFailures.contains("priority feedback outcome missing: lost_to_local")
        )
        assertTrue(
            incompleteFeedback.output,
            incompleteFeedbackFailures.contains("priority feedback keys below required: 1 < 2")
        )

        val unsignedFeedbackRoot = writeWarLogBundle(
            "unsigned-feedback",
            passingRows.map {
                JSONObject(it.toString()).apply {
                    remove("agent_face_decision_signature")
                    optJSONArray("agent_face_priority_feedback_events")?.let { events ->
                        for (eventIndex in 0 until events.length()) {
                            events.getJSONObject(eventIndex)
                                .remove("decision_signature")
                        }
                    }
                }
            }
        )
        val unsignedFeedback = runWarLogAnalyzer(
            unsignedFeedbackRoot,
            "--json",
            "--require-mic",
            "--require-16h",
            "--require-battery-rows",
            "--require-priority-feedback",
            "--require-priority-feedback-signatures",
            "--min-hours",
            "1"
        )

        assertEquals(unsignedFeedback.output, 1, unsignedFeedback.exitCode)
        assertTrue(
            unsignedFeedback.output,
            JSONObject(unsignedFeedback.output).getJSONArray("failures").join("\n")
                .contains("priority feedback events missing decision signatures: 0/2")
        )

        val staleSignatureVersionRoot = writeWarLogBundle(
            "stale-signature-version",
            passingRows.map {
                JSONObject(it.toString()).apply {
                    if (has("agent_face_priority_feedback_events")) {
                        put("agent_face_decision_signature_version", 2)
                        optJSONArray("agent_face_priority_feedback_events")?.let { events ->
                            for (eventIndex in 0 until events.length()) {
                                events.getJSONObject(eventIndex)
                                    .put("decision_signature_version", 2)
                            }
                        }
                    }
                }
            }
        )
        val staleSignatureVersion = runWarLogAnalyzer(
            staleSignatureVersionRoot,
            "--json",
            "--require-mic",
            "--require-16h",
            "--require-battery-rows",
            "--require-priority-feedback",
            "--require-priority-feedback-signatures",
            "--require-priority-feedback-decision-signature-version",
            "1",
            "--min-hours",
            "1"
        )

        assertEquals(staleSignatureVersion.output, 1, staleSignatureVersion.exitCode)
        assertTrue(
            staleSignatureVersion.output,
            JSONObject(staleSignatureVersion.output).getJSONArray("failures").join("\n")
                .contains("priority feedback events missing decision signature version 1: 0/2")
        )

        val oldMajorityLatestCurrentRoot = writeWarLogBundle(
            "old-majority-latest-current-profile",
            passingRows.mapIndexed { index, row ->
                JSONObject(row.toString()).apply {
                    if (index < 6) {
                        put("chunk_duration_ms", 300_000)
                        put("audio_read_buffer_ms", 2_000)
                    }
                }
            }
        )
        val oldMajorityLatestCurrent = runWarLogAnalyzer(
            oldMajorityLatestCurrentRoot,
            "--json",
            "--require-mic",
            "--require-16h",
            "--require-battery-rows",
            "--require-current-battery-profile",
            "--min-hours",
            "1"
        )

        assertEquals(oldMajorityLatestCurrent.output, 0, oldMajorityLatestCurrent.exitCode)
        val oldMajorityLatestCurrentAudio = JSONObject(oldMajorityLatestCurrent.output).getJSONObject("audio")
        assertEquals(RecorderBatteryLifePolicy.AUDIO_CHUNK_DURATION_MS.toInt(), oldMajorityLatestCurrentAudio.getInt("latest_chunk_duration_ms"))
        assertEquals(RecorderBatteryLifePolicy.AUDIO_READ_BUFFER_MS.toInt(), oldMajorityLatestCurrentAudio.getInt("latest_audio_read_buffer_ms"))
        assertEquals(6, oldMajorityLatestCurrentAudio.getJSONObject("chunk_duration_counts").getInt("300000"))
        assertEquals(1, oldMajorityLatestCurrentAudio.getJSONObject("chunk_duration_counts").getInt("1800000"))

        val latestStaleProfileRoot = writeWarLogBundle(
            "latest-stale-profile",
            passingRows.mapIndexed { index, row ->
                JSONObject(row.toString()).apply {
                    if (index == 6) {
                        put("chunk_duration_ms", 300_000)
                        put("audio_read_buffer_ms", 2_000)
                    }
                }
            }
        )
        val latestStaleProfile = runWarLogAnalyzer(
            latestStaleProfileRoot,
            "--json",
            "--require-mic",
            "--require-16h",
            "--require-battery-rows",
            "--require-current-battery-profile",
            "--min-hours",
            "1"
        )

        assertEquals(latestStaleProfile.output, 1, latestStaleProfile.exitCode)
        val latestStaleProfileFailures = JSONObject(latestStaleProfile.output).getJSONArray("failures").join("\n")
        assertTrue(
            latestStaleProfile.output,
            latestStaleProfileFailures.contains("current battery profile mismatch: chunk duration 300000 != 1800000")
        )
        assertTrue(
            latestStaleProfile.output,
            latestStaleProfileFailures.contains("current battery profile mismatch: audio read buffer 2000 != 10000")
        )
        val latestStaleReadiness = JSONObject(latestStaleProfile.output).getJSONObject("readiness")
        assertTrue(
            latestStaleProfile.output,
            latestStaleReadiness.getJSONArray("blockers").join("\n")
                .contains("audio_chunk_duration_not_16h_profile")
        )
        assertTrue(
            latestStaleProfile.output,
            latestStaleReadiness.getJSONArray("blockers").join("\n")
                .contains("audio_read_buffer_not_16h_profile")
        )

        val staleBatteryPolicyRoot = writeWarLogBundle(
            "stale-battery-policy",
            passingRows.mapIndexed { index, row ->
                JSONObject(row.toString()).apply {
                    if (index == 6) {
                        put("recording_upload_interval_ms", 5 * 60 * 1000L)
                        put("continuous_health_services_measure_enabled", true)
                        put("passive_daily_metrics_enabled", false)
                    }
                }
            }
        )
        val staleBatteryPolicy = runWarLogAnalyzer(
            staleBatteryPolicyRoot,
            "--json",
            "--require-mic",
            "--require-16h",
            "--require-battery-rows",
            "--require-current-battery-profile",
            "--min-hours",
            "1"
        )

        assertEquals(staleBatteryPolicy.output, 1, staleBatteryPolicy.exitCode)
        val staleBatteryPolicyFailures = JSONObject(staleBatteryPolicy.output).getJSONArray("failures").join("\n")
        assertTrue(
            staleBatteryPolicy.output,
            staleBatteryPolicyFailures.contains(
                "current battery profile mismatch: recording upload interval 300000 != 1800000"
            )
        )
        assertTrue(
            staleBatteryPolicy.output,
            staleBatteryPolicyFailures.contains(
                "current battery profile mismatch: continuous Health Services measure true != false"
            )
        )
        assertTrue(
            staleBatteryPolicy.output,
            staleBatteryPolicyFailures.contains(
                "current battery profile mismatch: passive daily metrics false != true"
            )
        )

        val missingBatteryPolicyRoot = writeWarLogBundle(
            "missing-battery-policy",
            passingRows.map { row ->
                JSONObject(row.toString()).apply {
                    remove("battery_profile_name")
                    remove("recording_upload_interval_ms")
                    remove("continuous_health_services_measure_enabled")
                }
            }
        )
        val missingBatteryPolicy = runWarLogAnalyzer(
            missingBatteryPolicyRoot,
            "--json",
            "--require-mic",
            "--require-16h",
            "--require-battery-rows",
            "--require-current-battery-profile",
            "--min-hours",
            "1"
        )

        assertEquals(missingBatteryPolicy.output, 1, missingBatteryPolicy.exitCode)
        val missingBatteryPolicyFailures = JSONObject(missingBatteryPolicy.output).getJSONArray("failures").join("\n")
        assertTrue(
            missingBatteryPolicy.output,
            missingBatteryPolicyFailures.contains("current battery profile evidence missing profile name")
        )
        assertTrue(
            missingBatteryPolicy.output,
            missingBatteryPolicyFailures.contains("current battery profile evidence missing recording upload interval")
        )
        assertTrue(
            missingBatteryPolicy.output,
            missingBatteryPolicyFailures.contains("current battery profile evidence missing continuous Health Services measure")
        )

        val staleProfileRoot = writeWarLogBundle(
            "stale-profile",
            passingRows.map {
                JSONObject(it.toString()).apply {
                    put("chunk_duration_ms", 300_000)
                    put("audio_read_buffer_ms", 2_000)
                }
            }
        )
        val staleProfile = runWarLogAnalyzer(
            staleProfileRoot,
            "--json",
            "--require-mic",
            "--require-16h",
            "--require-battery-rows",
            "--require-current-battery-profile",
            "--min-hours",
            "1"
        )

        assertEquals(staleProfile.output, 1, staleProfile.exitCode)
        val staleProfileJson = JSONObject(staleProfile.output)
        val staleProfileFailures = staleProfileJson.getJSONArray("failures").join("\n")
        assertTrue(
            staleProfile.output,
            staleProfileFailures.contains("current battery profile mismatch: chunk duration 300000 != 1800000")
        )
        assertTrue(
            staleProfile.output,
            staleProfileFailures.contains("current battery profile mismatch: audio read buffer 2000 != 10000")
        )

        val failingRoot = writeWarLogBundle(
            "failing",
            listOf(
                soakRow(
                    timestampMs = 1_000L,
                    batteryLevel = 100,
                    recording = true,
                    audioRecordActive = true,
                    micHardwareActive = true,
                    micSilenced = false
                ),
                soakRow(
                    timestampMs = 60 * 60 * 1000L + 1_000L,
                    batteryLevel = 80,
                    recording = true,
                    audioRecordActive = false,
                    micHardwareActive = false,
                    micSilenced = true
                )
            )
        )
        val failing = runWarLogAnalyzer(
            failingRoot,
            "--json",
            "--require-mic",
            "--require-16h",
            "--require-battery-rows",
            "--min-hours",
            "1"
        )

        assertEquals(failing.output, 1, failing.exitCode)
        val failingJson = JSONObject(failing.output)
        assertFalse(failingJson.getJSONObject("mic").getBoolean("healthy"))
        assertFalse(failingJson.getJSONObject("battery").getBoolean("meets_16h_target"))
        assertTrue(
            failing.output,
            failingJson.getJSONArray("failures").join("\n").contains("battery drain does not meet 16h target")
        )
        assertTrue(
            failing.output,
            failingJson.getJSONArray("failures").join("\n").contains("mic evidence contains inactive")
        )

        val sparseMicRoot = writeWarLogBundle(
            "sparse-mic",
            listOf(
                soakRow(
                    timestampMs = 1_000L,
                    batteryLevel = 100,
                    recording = true,
                    audioRecordActive = true,
                    micHardwareActive = true,
                    micSilenced = false
                ),
                soakRow(
                    timestampMs = 60 * 60 * 1000L + 1_000L,
                    batteryLevel = 95,
                    recording = true,
                    audioRecordActive = true,
                    micHardwareActive = true,
                    micSilenced = false
                )
            )
        )
        val sparseMic = runWarLogAnalyzer(
            sparseMicRoot,
            "--json",
            "--require-mic",
            "--require-16h",
            "--require-battery-rows",
            "--min-hours",
            "1"
        )

        assertEquals(sparseMic.output, 1, sparseMic.exitCode)
        val sparseMicJson = JSONObject(sparseMic.output)
        assertFalse(sparseMicJson.getJSONObject("mic").getBoolean("healthy"))
        assertFalse(sparseMicJson.getJSONObject("mic").getBoolean("continuous"))
        assertEquals(60 * 60 * 1000L, sparseMicJson.getJSONObject("mic").getLong("max_evidence_gap_ms"))
        assertTrue(
            sparseMic.output,
            sparseMicJson.getJSONArray("failures").join("\n").contains("mic evidence gap exceeds always-on limit")
        )

        val heartbeatRoot = writeWarLogBundle(
            "mic-heartbeat",
            listOf(
                soakRow(
                    timestampMs = 1_000L,
                    batteryLevel = 100,
                    recording = true,
                    audioRecordActive = true,
                    micHardwareActive = true,
                    micSilenced = false
                ),
                soakRow(
                    timestampMs = 60 * 60 * 1000L + 1_000L,
                    batteryLevel = 95,
                    recording = true,
                    audioRecordActive = true,
                    micHardwareActive = true,
                    micSilenced = false
                )
            ) + (0..6).map { index ->
                soakMicHeartbeatRow(index * 10 * 60 * 1000L + 1_000L)
            }
        )
        val heartbeat = runWarLogAnalyzer(
            heartbeatRoot,
            "--json",
            "--require-mic",
            "--require-16h",
            "--require-battery-rows",
            "--min-hours",
            "1"
        )

        assertEquals(heartbeat.output, 0, heartbeat.exitCode)
        val heartbeatJson = JSONObject(heartbeat.output)
        assertTrue(heartbeatJson.getJSONObject("mic").getBoolean("healthy"))
        assertEquals(7, heartbeatJson.getJSONObject("mic").getInt("heartbeat_rows"))
        assertEquals(
            7,
            heartbeatJson.getJSONObject("mic")
                .getJSONObject("heartbeat_reasons")
                .getInt("periodic-status")
        )
        assertEquals(
            RecorderBatteryLifePolicy.MIC_HEARTBEAT_INTERVAL_MS.toDouble(),
            heartbeatJson.getJSONObject("mic")
                .getJSONObject("heartbeat_interval_ms")
                .getDouble("average"),
            0.001
        )
    }

    @Test
    fun warLogAnalyzerSummarizesMovementCyclingAndStressSuppressionEvidence() {
        val movementRoot = writeWarLogBundle(
            "movement-cycling",
            listOf(
                JSONObject()
                    .put("type", "stress")
                    .put("timestamp_ms", 100_000L)
                    .put("stress_available", true)
                    .put("stress_score", 88)
                    .put("stress_confidence", 0.9)
                    .put("stress_display_blockers", JSONArray(listOf("movement_context")))
                    .put("movement_active", true)
                    .put("movement_at_ms", 99_000L)
                    .put("steps_per_min", 14.0)
                    .put("steps_per_min_at_ms", 99_000L)
                    .put("distance_m_per_min", 190.0)
                    .put("distance_m_per_min_at_ms", 99_000L)
                    .put("calories_per_min", 6.0)
                    .put("calories_per_min_at_ms", 99_000L)
                    .put("activity_state", "USER_ACTIVITY_ACTIVE")
                    .put("activity_at_ms", 99_000L)
                    .put("heart_rate_bpm", 128.0)
                    .put("heart_rate_at_ms", 99_500L)
                    .put("heart_rate_sample_quality", "accepted")
                    .put("last_drive_status", "FAILED")
                    .put("health_upload_status", "FAILED health_2026-05-19_08-00-00.jsonl")
                    .put("drive_last_operation", "health_upload")
                    .put("drive_last_stage", "folder_create_health")
                    .put("drive_last_success", false)
                    .put("drive_last_error_kind", "http_403")
                    .put("drive_last_http_code", 403)
                    .put("drive_consecutive_failures", 3)
                    .put("drive_token_refresh_count", 2)
                    .put("drive_folder_known", false)
                    .put("drive_account_email", "watch-uploader@example.com")
                    .put("drive_account_permission_id", "perm123")
                    .put("health_last_failed_path", "ClawHark/2026-05-19/health/health_2026-05-19_08-00-00.jsonl"),
                JSONObject()
                    .put("type", "stress")
                    .put("timestamp_ms", 100_500L)
                    .put("stress_available", true)
                    .put("stress_score", 82)
                    .put("stress_confidence", 0.8)
                    .put("stress_display_blockers", JSONArray(listOf("movement_context")))
                    .put("movement_active", true)
                    .put("movement_at_ms", 100_000L)
                    .put("calories_per_min", 6.0)
                    .put("calories_per_min_at_ms", 100_000L)
                    .put("activity_state", "USER_ACTIVITY_ACTIVE")
                    .put("activity_at_ms", 100_000L)
                    .put("heart_rate_bpm", 128.0)
                    .put("heart_rate_at_ms", 100_000L)
                    .put("heart_rate_sample_quality", "accepted"),
                JSONObject()
                    .put("type", "dynamic_face")
                    .put("timestamp_ms", 101_000L)
                    .put("dynamic_face_mode", "biking_hr")
                    .put("agent_face_cycling_zone_2_low_bpm", 120)
                    .put("agent_face_cycling_zone_2_high_bpm", 140)
                    .put("dynamic_face_visible_lines", JSONArray(listOf("Z2 128", "Hold Z2", "Target Z2 120-140")))
                    .put(
                        "dynamic_face_evidence",
                        JSONArray(listOf("Cycling inferred", "HR 128", "Zone 2", "Target Z2 120-140", "Hold Z2"))
                    ),
                JSONObject()
                    .put("type", "motion_summary")
                    .put("timestamp_ms", 101_500L)
                    .put("source", "android_accelerometer_motion")
                    .put("window_start_ms", 41_500L)
                    .put("window_duration_ms", 60_000L)
                    .put("sample_count", 120)
                    .put("sample_rate_hz", 2.0)
                    .put("mean_magnitude_g", 1.01)
                    .put("std_magnitude_g", 0.08)
                    .put("min_magnitude_g", 0.91)
                    .put("max_magnitude_g", 1.22)
                    .put("max_delta_g", 0.22)
                    .put("motion_summary_active_count", 3)
                    .put("motion_summary_active_streak_duration_ms", 180_000)
                    .put("mean_x_g", 0.02)
                    .put("mean_y_g", 0.10)
                    .put("mean_z_g", 1.00)
                    .put("std_x_g", 0.03)
                    .put("std_y_g", 0.06)
                    .put("std_z_g", 0.04)
                    .put("active_reason", "std_and_delta")
                    .put("movement_active", true),
                JSONObject()
                    .put("type", "user_activity")
                    .put("timestamp_ms", 102_000L)
                    .put("activity_state", "USER_ACTIVITY_BIKING")
                    .put("exercise_type", "BIKING")
                    .put("activity_at_ms", 102_000L),
                JSONObject()
                    .put("type", "daily_metric")
                    .put("timestamp_ms", 103_000L)
                    .put("metric", "distance_daily_m")
                    .put("value", 11_400.0)
                    .put("source", "health_services_passive")
            )
        )

        val movement = runWarLogAnalyzer(
            movementRoot,
            "--json",
            "--require-movement-evidence",
            "--require-movement-rate-evidence",
            "--require-cycling-evidence"
        )

        assertEquals(movement.output, 0, movement.exitCode)
        val movementJson = JSONObject(movement.output).getJSONObject("movement")
        assertEquals(5, movementJson.getInt("rows"))
        assertEquals(3, movementJson.getInt("active_true"))
        assertEquals(1, movementJson.getInt("daily_metric_rows"))
        assertEquals(1, movementJson.getInt("motion_summary_rows"))
        assertEquals(1, movementJson.getInt("user_activity_rows"))
        assertEquals(2, movementJson.getJSONObject("activity_states").getInt("USER_ACTIVITY_ACTIVE"))
        assertEquals(1, movementJson.getJSONObject("activity_states").getInt("USER_ACTIVITY_BIKING"))
        assertEquals(1, movementJson.getJSONObject("exercise_types").getInt("BIKING"))
        assertEquals(1, movementJson.getJSONObject("daily_metrics").getInt("distance_daily_m"))
        assertEquals(1, movementJson.getJSONObject("steps_per_min").getInt("count"))
        assertEquals(14.0, movementJson.getJSONObject("steps_per_min").getDouble("average"), 0.001)
        assertEquals(1, movementJson.getJSONObject("distance_m_per_min").getInt("count"))
        assertEquals(190.0, movementJson.getJSONObject("distance_m_per_min").getDouble("average"), 0.001)
        assertEquals(2, movementJson.getJSONObject("calories_per_min").getInt("count"))
        assertEquals(6.0, movementJson.getJSONObject("calories_per_min").getDouble("average"), 0.001)
        assertEquals(1, movementJson.getInt("explicit_biking_rows"))
        assertEquals(2, movementJson.getInt("inferred_cycling_candidate_rows"))
        assertEquals(1, movementJson.getInt("cycling_inferred_evidence_rows"))
        assertEquals(1, movementJson.getInt("biking_face_rows"))
        assertEquals(1, movementJson.getInt("zone2_exact_heart_rate_rows"))
        assertEquals(1, movementJson.getInt("zone2_target_band_rows"))
        assertEquals(1, movementJson.getInt("zone2_guidance_rows"))
        assertEquals(1, movementJson.getInt("zone2_payload_target_rows"))
        assertEquals(1, movementJson.getInt("zone2_runtime_rows"))
        assertEquals(2, movementJson.getInt("stress_movement_blocked_rows"))
        assertEquals(2, movementJson.getJSONObject("stress_display_blockers").getInt("movement_context"))
        assertEquals(1, movementJson.getJSONObject("motion_summary_sample_count").getInt("count"))
        assertEquals(120.0, movementJson.getJSONObject("motion_summary_sample_count").getDouble("average"), 0.001)
        assertEquals(2.0, movementJson.getJSONObject("motion_summary_sample_rate_hz").getDouble("average"), 0.001)
        assertEquals(0.08, movementJson.getJSONObject("motion_summary_std_magnitude_g").getDouble("average"), 0.001)
        assertEquals(0.22, movementJson.getJSONObject("motion_summary_max_delta_g").getDouble("average"), 0.001)
        assertEquals(180_000.0, movementJson.getJSONObject("motion_summary_active_streak_duration_ms").getDouble("average"), 0.001)
        assertEquals(0.03, movementJson.getJSONObject("motion_summary_std_x_g").getDouble("average"), 0.001)
        assertEquals(0.06, movementJson.getJSONObject("motion_summary_std_y_g").getDouble("average"), 0.001)
        assertEquals(0.04, movementJson.getJSONObject("motion_summary_std_z_g").getDouble("average"), 0.001)
        assertEquals(1, movementJson.getJSONObject("motion_summary_active_reasons").getInt("std_and_delta"))
        val driveJson = JSONObject(movement.output).getJSONObject("drive")
        assertEquals(1, driveJson.getJSONObject("last_drive_statuses").getInt("FAILED"))
        assertEquals(1, driveJson.getJSONObject("operations").getInt("health_upload"))
        assertEquals(1, driveJson.getJSONObject("stages").getInt("folder_create_health"))
        assertEquals(1, driveJson.getJSONObject("failed_stages").getInt("folder_create_health"))
        assertEquals(1, driveJson.getInt("success_false"))
        assertEquals(1, driveJson.getJSONObject("error_kinds").getInt("http_403"))
        assertEquals(1, driveJson.getJSONObject("http_codes").getInt("403"))
        assertEquals(3.0, driveJson.getJSONObject("consecutive_failures").getDouble("max"), 0.001)
        assertEquals(2.0, driveJson.getJSONObject("token_refresh_count").getDouble("max"), 0.001)
        assertEquals(1, driveJson.getInt("folder_known_false"))
        assertEquals(1, driveJson.getInt("account_rows"))
        assertEquals(1, driveJson.getJSONObject("account_emails").getInt("watch-uploader@example.com"))
        assertEquals(1, driveJson.getJSONObject("account_permission_ids").getInt("perm123"))
        assertEquals(
            1,
            driveJson.getJSONObject("health_failed_paths")
                .getInt("ClawHark/2026-05-19/health/health_2026-05-19_08-00-00.jsonl")
        )

        val textSummary = runWarLogAnalyzer(movementRoot, "--summary")

        assertEquals(textSummary.output, 0, textSummary.exitCode)
        assertTrue(textSummary.output.contains("movement: rows=5"))
        assertTrue(textSummary.output.contains("motion: rows=1"))
        assertTrue(textSummary.output.contains("inferred_cycling_candidates=2"))
        assertTrue(textSummary.output.contains("drive: statuses={"))
        assertTrue(textSummary.output.contains("accounts={'watch-uploader@example.com': 1}"))
        assertTrue(textSummary.output.contains("operations={'health_upload': 1}"))
        assertTrue(textSummary.output.contains("failed_stages={'folder_create_health': 1}"))

        val accountOnlyRoot = writeWarLogBundle(
            "drive-account-identity-manifest",
            listOf(
                JSONObject()
                    .put("type", "drive_manifest")
                    .put("timestamp_ms", 100_000L)
                    .put("drive_manifest_operation", "drive_account_identity")
                    .put("drive_manifest_direction", "identity")
                    .put("drive_manifest_status", "identity_verified")
                    .put("drive_manifest_success", true)
                    .put("drive_manifest_verified", true)
                    .put("drive_account_email", "watch-uploader@example.com")
                    .put("drive_account_permission_id", "perm123")
                    .put("drive_account_identity_at_ms", 100_000L)
            )
        )
        val accountOnly = runWarLogAnalyzer(accountOnlyRoot, "--json", "--require-drive-account-evidence")
        assertEquals(accountOnly.output, 0, accountOnly.exitCode)
        val accountDriveJson = JSONObject(accountOnly.output).getJSONObject("drive")
        assertEquals(0, accountDriveJson.getInt("diagnostic_rows"))
        assertEquals(1, accountDriveJson.getInt("account_rows"))
        assertEquals(1, accountDriveJson.getJSONObject("account_emails").getInt("watch-uploader@example.com"))
        assertEquals(1, accountDriveJson.getJSONObject("account_permission_ids").getInt("perm123"))
        assertEquals(1, accountDriveJson.getInt("manifest_rows"))
        assertEquals(1, accountDriveJson.getJSONObject("manifest_operations").getInt("drive_account_identity"))

        val backgroundKindRoot = writeWarLogBundle(
            "drive-background-kind-normalization",
            listOf(
                JSONObject()
                    .put("type", "drive_manifest")
                    .put("timestamp_ms", 110_000L)
                    .put("drive_manifest_operation", "agent_face_background_download")
                    .put("drive_manifest_direction", "download")
                    .put("drive_manifest_status", "downloaded_verified")
                    .put("drive_manifest_success", true)
                    .put("drive_manifest_verified", true)
                    .put("drive_manifest_kind", "AgentFaceBackground")
            )
        )
        val backgroundKind = runWarLogAnalyzer(backgroundKindRoot, "--json")
        assertEquals(backgroundKind.output, 0, backgroundKind.exitCode)
        val backgroundDriveJson = JSONObject(backgroundKind.output).getJSONObject("drive")
        assertEquals(1, backgroundDriveJson.getJSONObject("manifest_kinds").getInt("agent_face_background"))
        assertEquals(0, backgroundDriveJson.getJSONObject("manifest_kinds").optInt("AgentFaceBackground", 0))
        assertEquals(
            1,
            backgroundDriveJson.getJSONObject("manifest_operations").getInt("agent_face_background_download")
        )

        val missingMovementRoot = writeWarLogBundle(
            "missing-movement",
            listOf(soakHeartRateRow(timestampMs = 100_000L))
        )
        val missingMovement = runWarLogAnalyzer(
            missingMovementRoot,
            "--json",
            "--require-movement-evidence",
            "--require-movement-rate-evidence",
            "--require-cycling-evidence"
        )

        assertEquals(missingMovement.output, 1, missingMovement.exitCode)
        val missingFailures = JSONObject(missingMovement.output).getJSONArray("failures").join("\n")
        assertTrue(missingMovement.output, missingFailures.contains("movement evidence is missing"))
        assertTrue(missingMovement.output, missingFailures.contains("movement rate evidence is missing"))
        assertTrue(missingMovement.output, missingFailures.contains("cycling evidence is missing"))
    }

    @Test
    fun warLogAnalyzerSeparatesObservedMovementRateDiagnosticsFromFreshCyclingEvidence() {
        val diagnosticRoot = writeWarLogBundle(
            "observed-movement-rates",
            listOf(
                JSONObject()
                    .put("type", "health_snapshot")
                    .put("timestamp_ms", 1_000_000L)
                    .put("movement_active", false)
                    .put("distance_m_per_min_observed", 190.0)
                    .put("distance_m_per_min_observed_at_ms", 99_000L)
                    .put("distance_m_per_min_observed_age_ms", 901_000L)
                    .put("distance_m_per_min_observed_stale", true)
                    .put("distance_m_per_min_observed_reason", "stale")
            )
        )

        val diagnostic = runWarLogAnalyzer(
            diagnosticRoot,
            "--json",
            "--require-movement-evidence"
        )

        assertEquals(diagnostic.output, 0, diagnostic.exitCode)
        val movementJson = JSONObject(diagnostic.output).getJSONObject("movement")
        assertEquals(1, movementJson.getInt("rows"))
        assertEquals(1, movementJson.getInt("observed_rate_rows"))
        assertEquals(1, movementJson.getInt("observed_rate_stale_true"))
        assertEquals(1, movementJson.getJSONObject("observed_rate_reasons").getInt("stale"))
        assertEquals(0, movementJson.getJSONObject("distance_m_per_min").getInt("count"))
        assertEquals(1, movementJson.getJSONObject("distance_m_per_min_observed").getInt("count"))
        assertEquals(190.0, movementJson.getJSONObject("distance_m_per_min_observed").getDouble("average"), 0.001)
        assertTrue(
            diagnostic.output,
            JSONObject(diagnostic.output).getJSONObject("readiness").getJSONArray("warnings").join("\n")
                .contains("movement_rate_evidence_observed_only")
        )

        val strictRate = runWarLogAnalyzer(
            diagnosticRoot,
            "--json",
            "--require-movement-rate-evidence"
        )

        assertEquals(strictRate.output, 1, strictRate.exitCode)
        assertTrue(
            strictRate.output,
            JSONObject(strictRate.output).getJSONArray("failures").join("\n")
                .contains("movement rate evidence is missing")
        )
    }

    @Test
    fun warLogAnalyzerMatchesInferredCyclingDistanceAndVehicleGuards() {
        fun inferredCyclingRow(
            activityState: String,
            timestampMs: Long = 100_000L
        ): JSONObject {
            return JSONObject()
                .put("type", "stress")
                .put("timestamp_ms", timestampMs)
                .put("stress_available", true)
                .put("stress_score", 74)
                .put("stress_confidence", 0.7)
                .put("stress_display_blockers", JSONArray(listOf("movement_context")))
                .put("movement_active", true)
                .put("movement_at_ms", timestampMs - 1_000L)
                .put("distance_m_per_min", 190.0)
                .put("distance_m_per_min_at_ms", timestampMs - 1_000L)
                .put("activity_state", activityState)
                .put("activity_at_ms", timestampMs - 1_000L)
                .put("heart_rate_bpm", 128.0)
                .put("heart_rate_at_ms", timestampMs - 500L)
                .put("heart_rate_sample_quality", "accepted")
        }

        val mixedRoot = writeWarLogBundle(
            "inferred-cycling-distance-guards",
            listOf(
                inferredCyclingRow("USER_ACTIVITY_ACTIVE"),
                inferredCyclingRow("USER_ACTIVITY_IN_VEHICLE", timestampMs = 101_000L)
            )
        )

        val mixed = runWarLogAnalyzer(mixedRoot, "--json", "--require-cycling-evidence")

        assertEquals(mixed.output, 0, mixed.exitCode)
        val movementJson = JSONObject(mixed.output).getJSONObject("movement")
        assertEquals(2, movementJson.getInt("rows"))
        assertEquals(1, movementJson.getInt("inferred_cycling_candidate_rows"))
        assertEquals(1, movementJson.getJSONObject("activity_states").getInt("USER_ACTIVITY_ACTIVE"))
        assertEquals(1, movementJson.getJSONObject("activity_states").getInt("USER_ACTIVITY_IN_VEHICLE"))

        val vehicleOnlyRoot = writeWarLogBundle(
            "vehicle-only-cycling-rejected",
            listOf(inferredCyclingRow("USER_ACTIVITY_IN_VEHICLE"))
        )

        val vehicleOnly = runWarLogAnalyzer(vehicleOnlyRoot, "--json", "--require-cycling-evidence")

        assertEquals(vehicleOnly.output, 1, vehicleOnly.exitCode)
        val vehicleJson = JSONObject(vehicleOnly.output)
        assertEquals(0, vehicleJson.getJSONObject("movement").getInt("inferred_cycling_candidate_rows"))
        assertTrue(
            vehicleOnly.output,
            vehicleJson.getJSONArray("failures").join("\n").contains("cycling evidence is missing")
        )
    }

    @Test
    fun warLogAnalyzerMatchesInferredCyclingFreshnessWindows() {
        fun inferredCyclingRow(
            activityState: String,
            timestampMs: Long,
            activityAtMs: Long,
            distanceAtMs: Long
        ): JSONObject {
            return JSONObject()
                .put("type", "stress")
                .put("timestamp_ms", timestampMs)
                .put("stress_available", true)
                .put("stress_score", 74)
                .put("stress_confidence", 0.7)
                .put("stress_display_blockers", JSONArray(listOf("movement_context")))
                .put("movement_active", true)
                .put("movement_at_ms", distanceAtMs)
                .put("distance_m_per_min", 190.0)
                .put("distance_m_per_min_at_ms", distanceAtMs)
                .put("activity_state", activityState)
                .put("activity_at_ms", activityAtMs)
                .put("heart_rate_bpm", 128.0)
                .put("heart_rate_at_ms", timestampMs - 500L)
                .put("heart_rate_sample_quality", "accepted")
        }

        val root = writeWarLogBundle(
            "inferred-cycling-freshness-windows",
            listOf(
                inferredCyclingRow(
                    activityState = "USER_ACTIVITY_WALKING",
                    timestampMs = 1_000_000L,
                    activityAtMs = 1_000_000L - 10 * 60 * 1_000L,
                    distanceAtMs = 1_000_000L - 1_000L
                ),
                inferredCyclingRow(
                    activityState = "USER_ACTIVITY_WALKING",
                    timestampMs = 1_001_000L,
                    activityAtMs = 1_001_000L - 1_000L,
                    distanceAtMs = 1_001_000L - 1_000L
                ),
                inferredCyclingRow(
                    activityState = "USER_ACTIVITY_ACTIVE",
                    timestampMs = 1_002_000L,
                    activityAtMs = 1_002_000L - 1_000L,
                    distanceAtMs = 1_002_000L - 10 * 60 * 1_000L
                )
            )
        )

        val run = runWarLogAnalyzer(root, "--json", "--require-cycling-evidence")

        assertEquals(run.output, 0, run.exitCode)
        val movementJson = JSONObject(run.output).getJSONObject("movement")
        assertEquals(3, movementJson.getInt("rows"))
        assertEquals(2, movementJson.getInt("inferred_cycling_candidate_rows"))
        assertEquals(2, movementJson.getJSONObject("activity_states").getInt("USER_ACTIVITY_WALKING"))
        assertEquals(1, movementJson.getJSONObject("activity_states").getInt("USER_ACTIVITY_ACTIVE"))
    }

    @Test
    fun warLogAnalyzerSummarizesHrvIbiAndStressModelEvidence() {
        val samsungShortCleanIbi = List(9) { listOf(840, 880) }.flatten()
        val samsungNoisyIbiTail = List(40) { 760 }
        val samsungIbiPacket = samsungShortCleanIbi + samsungNoisyIbiTail
        val samsungIbiStatus = List(samsungShortCleanIbi.size) { 0 } + List(samsungNoisyIbiTail.size) { -1 }
        val hrvStressRoot = writeWarLogBundle(
            "hrv-stress",
            listOf(
                JSONObject()
                    .put("type", "samsung_heart_rate_continuous")
                    .put("timestamp_ms", 100_000L)
                    .put("samsung_heart_rate_continuous_at_ms", 100_000L)
                    .put("samsung_heart_rate_continuous_capture_reason", "diagnostic_ibi_packet")
                    .put("samsung_heart_rate_continuous_samples_seen", 7L)
                    .put("samsung_heart_rate_continuous_ibi_samples_seen", 2L)
                    .put("samsung_heart_rate_continuous_heart_rate_bpm", 73.0)
                    .put("samsung_heart_rate_continuous_heart_rate_status_label", "normal")
                    .put("samsung_heart_rate_continuous_ibi_ms", JSONArray(samsungIbiPacket))
                    .put("samsung_heart_rate_continuous_ibi_status", JSONArray(samsungIbiStatus))
                    .put("samsung_heart_rate_continuous_ibi_count", samsungIbiPacket.size)
                    .put("samsung_heart_rate_continuous_clean_ibi_count", samsungShortCleanIbi.size)
                    .put("samsung_heart_rate_continuous_low_confidence_ibi_count", samsungNoisyIbiTail.size)
                    .put("samsung_heart_rate_continuous_non_positive_ibi_count", 0)
                    .put("samsung_heart_rate_continuous_ibi_status_mismatch", false),
                JSONObject()
                    .put("type", "samsung_raw_sensor_probe")
                    .put("timestamp_ms", 100_250L)
                    .put(
                        "sample",
                        JSONObject()
                            .put("sensor_name", "Samsung HR Raw Sensor")
                            .put("sensor_string_type", "com.samsung.sensor.hr_raw")
                            .put("sensor_required_permission", "android.permission.BODY_SENSORS")
                            .put("registered", true)
                            .put("value_count", 4)
                            .put("value_decoded_kind", "packed_raw_24bit_counts")
                            .put("value_packed_24bit_nonzero_count", 4)
                    ),
                JSONObject()
                    .put("type", "eda")
                    .put("timestamp_ms", 100_500L)
                    .put("eda_raw_timestamp", 100_400_000L)
                    .put("eda_timestamp_mode", "elapsed_realtime_us")
                    .put("eda_skin_conductance_us", 3.5)
                    .put("eda_sample_quality", "accepted"),
                JSONObject()
                    .put("type", "eda_rejected")
                    .put("timestamp_ms", 100_600L)
                    .put("eda_raw_timestamp", 100_500_000L)
                    .put("eda_timestamp_mode", "elapsed_realtime_us")
                    .put("reason", "low_signal_quality"),
                JSONObject()
                    .put("type", "health_snapshot")
                    .put("timestamp_ms", 100_700L)
                    .put("eda_rejected_raw_timestamp", 100_600_000L)
                    .put("eda_rejected_timestamp_mode", "elapsed_realtime_us"),
                JSONObject()
                    .put("type", "hrv_rmssd")
                    .put("timestamp_ms", 101_000L)
                    .put("hrv_rmssd_ms", 42.0)
                    .put("hrv_sample_quality", "accepted")
                    .put("rr_interval_count", 8)
                    .put("raw_rr_interval_count", 10)
                    .put("rejected_rr_interval_count", 1)
                    .put("low_confidence_rr_interval_count", 1)
                    .put("hrv_window_ms", 45_000.0)
                    .put("hrv_mean_heart_rate_bpm", 73.0)
                    .put("hrv_sdnn_ms", 31.0)
                    .put("hrv_pnn50_pct", 44.4)
                    .put("hrv_quality", 0.94)
                    .put("source", "samsung_health_sensor_ibi"),
                JSONObject()
                    .put("type", "hrv_rmssd_rejected")
                    .put("timestamp_ms", 102_000L)
                    .put("hrv_rmssd_ms", 12.0)
                    .put("hrv_sample_quality", "excessive_low_confidence_rr")
                    .put("reason", "excessive_low_confidence_rr")
                    .put("rr_interval_count", 2)
                    .put("raw_rr_interval_count", 8)
                    .put("rejected_rr_interval_count", 4)
                    .put("low_confidence_rr_interval_count", 3)
                    .put("hrv_quality", 0.42)
                    .put("clears_accepted_hrv", true)
                    .put("source", "samsung_health_sensor_ibi"),
                JSONObject()
                    .put("type", "agent_update_bundle")
                    .put("timestamp_ms", 102_500L)
                    .put("health_evidence_compacted", true)
                    .put("health_evidence_compaction_version", 2)
                    .put("agent_update_bundle_compacted", true)
                    .put("agent_update_bundle_compaction_version", 1)
                    .put(
                        "agent_update_bundle_omitted_sources",
                        JSONArray(
                            listOf(
                                "agent_face_standing_directives",
                                "agent_face_items",
                                "watchface_decision_trace_evidence"
                            )
                        )
                    )
                    .put("samsung_raw_sensor_probe_ref", "samsung_raw_sensor_probe:100250")
                    .put("samsung_raw_sensor_probe_ref_at_ms", 100_250L)
                    .put("samsung_raw_sensor_probe_ref_sample_count", 1)
                    .put(
                        "samsung_raw_sensor_probe_ref_value_sensors",
                        JSONArray(listOf("Samsung HR Raw Sensor"))
                    )
                    .put("samsung_raw_sensor_probe_ref_last_sensor_name", "Samsung HR Raw Sensor")
                    .put("samsung_raw_sensor_probe_ref_last_registered", true)
                    .put("samsung_raw_sensor_probe_ref_last_value_count", 4)
                    .put("samsung_raw_sensor_probe_ref_last_decoded_kind", "packed_raw_24bit_counts")
                    .put(
                        "health_evidence_omitted_sources",
                        JSONArray(
                            listOf(
                                "samsung_raw_sensor_probe",
                                "samsung_heart_rate_continuous_raw_ibi_arrays",
                                "health_services_capability_arrays"
                            )
                        )
                    ),
                JSONObject()
                    .put("type", "dynamic_face")
                    .put("timestamp_ms", 102_600L)
                    .put("dynamic_face_payload_compacted", true)
                    .put("dynamic_face_payload_compaction_version", 1)
                    .put(
                        "dynamic_face_payload_omitted_sources",
                        JSONArray(listOf("agent_face_items", "watchface_decision_trace_evidence"))
                    ),
                JSONObject()
                    .put("type", "complication_insight")
                    .put("timestamp_ms", 102_700L)
                    .put("complication_payload_compacted", true)
                    .put("complication_payload_compaction_version", 1)
                    .put(
                        "complication_payload_omitted_sources",
                        JSONArray(
                            listOf(
                                "agent_face_dynamic_context_evidence",
                                "watchface_decision_trace_evidence"
                            )
                        )
                    ),
                JSONObject()
                    .put("type", "stress")
                    .put("timestamp_ms", 103_000L)
                    .put("stress_available", true)
                    .put("stress_score", 83)
                    .put("stress_confidence", 0.78)
                    .put("stress_displayable", true)
                    .put("stress_model_version", "10")
                    .put("stress_primary_driver", "hrv_below_baseline_60pct")
                    .put(
                        "stress_drivers",
                        JSONArray(
                            listOf(
                                "hrv_below_baseline_60pct",
                                "stress_signals_mixed_hrv_high",
                                "eda_skin_conductance_support"
                            )
                        )
                    )
                    .put("stress_display_blockers", JSONArray())
                    .put("stress_heart_rate_score", 61.0)
                    .put("stress_hrv_score", 88.0)
                    .put("stress_eda_score", 40.0)
                    .put("stress_heart_rate_weight", 0.35)
                    .put("stress_hrv_weight", 0.55)
                    .put("stress_eda_weight", 0.10)
                    .put("stress_hrv_quality_weight", 0.94)
                    .put("stress_hrv_diagnostic_adjustment", -0.03)
                    .put("stress_signal_alignment", "mixed_hrv_high")
                    .put("stress_signal_confidence_adjustment", -0.04)
                    .put("stress_signal_skew_ms", 22_000L)
                    .put("stress_hr_only_fallback", false)
                    .put("stress_hrv_only_fallback", false)
                    .put("stress_prior_score", 64)
                    .put("stress_prior_weight", 0.38)
                    .put("stress_prior_age_ms", 180_000L)
                    .put("stress_prior_source", "retained_last_known")
                    .put("stress_evidence_compacted", true)
                    .put("stress_evidence_compaction_version", 2)
                    .put("samsung_raw_sensor_probe_ref", "samsung_raw_sensor_probe:100250")
                    .put("samsung_raw_sensor_probe_ref_at_ms", 100_250L)
                    .put("samsung_raw_sensor_probe_ref_sample_count", 1)
                    .put(
                        "samsung_raw_sensor_probe_ref_value_sensors",
                        JSONArray(listOf("Samsung HR Raw Sensor"))
                    )
                    .put("samsung_raw_sensor_probe_ref_last_sensor_name", "Samsung HR Raw Sensor")
                    .put("samsung_raw_sensor_probe_ref_last_registered", true)
                    .put("samsung_raw_sensor_probe_ref_last_value_count", 4)
                    .put("samsung_raw_sensor_probe_ref_last_decoded_kind", "packed_raw_24bit_counts")
                    .put(
                        "stress_evidence_omitted_sources",
                        JSONArray(
                            listOf(
                                "samsung_raw_sensor_probe",
                                "samsung_heart_rate_continuous_raw_ibi_arrays"
                            )
                        )
                    )
            )
        )
        val summary = runWarLogAnalyzer(
            hrvStressRoot,
            "--json",
            "--require-hrv-evidence",
            "--require-accepted-hrv",
            "--require-samsung-ibi-packets",
            "--require-stress-model-evidence",
            "--require-stress-hrv-evidence",
            "--require-stress-eda-evidence"
        )

        assertEquals(summary.output, 0, summary.exitCode)
        val json = JSONObject(summary.output)
        val hrv = json.getJSONObject("hrv")
        assertEquals(2, hrv.getInt("rows"))
        assertEquals(1, hrv.getInt("accepted_rows"))
        assertEquals(1, hrv.getInt("rejected_rows"))
        assertEquals(1, hrv.getInt("clears_accepted_rows"))
        assertEquals(0, hrv.getInt("clears_accepted_with_previous_rows"))
        assertEquals(1, hrv.getInt("clears_accepted_without_previous_rows"))
        assertEquals(0, hrv.getInt("preserved_accepted_rows"))
        assertEquals(
            1,
            hrv.getJSONObject("clear_accepted_reasons").getInt("excessive_low_confidence_rr")
        )
        assertEquals(2, hrv.getJSONObject("sources").getInt("samsung_health_sensor_ibi"))
        assertEquals(1, hrv.getJSONObject("sample_qualities").getInt("accepted"))
        assertEquals(
            1,
            hrv.getJSONObject("rejection_reasons").getInt("excessive_low_confidence_rr")
        )
        assertEquals(1, hrv.getJSONObject("rmssd_ms").getInt("count"))
        assertEquals(42.0, hrv.getJSONObject("rmssd_ms").getDouble("average"), 0.001)
        assertEquals(1, hrv.getJSONObject("sdnn_ms").getInt("count"))
        assertEquals(1, hrv.getJSONObject("pnn50_pct").getInt("count"))
        assertEquals(2, hrv.getJSONObject("clean_rr_count").getInt("count"))
        val samsung = json.getJSONObject("samsung")
        assertEquals(1, samsung.getInt("heart_rate_continuous_rows"))
        assertEquals(1, samsung.getInt("heart_rate_continuous_ibi_packet_rows"))
        assertEquals(
            1,
            samsung.getJSONObject("heart_rate_continuous_capture_reasons")
                .getInt("diagnostic_ibi_packet")
        )
        assertEquals(
            18.0,
            samsung.getJSONObject("heart_rate_continuous_clean_ibi_count").getDouble("average"),
            0.001
        )
        assertEquals(1, samsung.getInt("heart_rate_continuous_short_clean_hrv_candidate_rows"))
        assertEquals(
            18.0,
            samsung.getJSONObject("heart_rate_continuous_short_clean_hrv_candidate_clean_rr_count")
                .getDouble("average"),
            0.001
        )
        assertEquals(
            15_480.0,
            samsung.getJSONObject("heart_rate_continuous_short_clean_hrv_candidate_window_ms")
                .getDouble("average"),
            0.001
        )
        assertTrue(
            samsung.getJSONObject("heart_rate_continuous_short_clean_hrv_candidate_rmssd_ms")
                .getDouble("average") > 0.0
        )
        assertEquals(1, samsung.getJSONObject("eda_timestamp_modes").getInt("elapsed_realtime_us"))
        assertEquals(1, samsung.getJSONObject("eda_raw_timestamp").getInt("count"))
        assertEquals(2, samsung.getJSONObject("eda_rejected_timestamp_modes").getInt("elapsed_realtime_us"))
        assertEquals(2, samsung.getJSONObject("eda_rejected_raw_timestamp").getInt("count"))
        assertEquals(1, samsung.getInt("raw_sensor_probe_rows"))
        assertEquals(1, samsung.getInt("raw_sensor_probe_value_rows"))
        assertEquals(2, samsung.getInt("raw_sensor_probe_reference_rows"))
        assertEquals(
            1,
            samsung.getJSONObject("raw_sensor_probe_reference_event_types").getInt("stress")
        )
        assertEquals(
            1,
            samsung.getJSONObject("raw_sensor_probe_reference_event_types").getInt("agent_update_bundle")
        )
        assertEquals(
            2,
            samsung.getJSONObject("raw_sensor_probe_reference_value_sensors").getInt("Samsung HR Raw Sensor")
        )
        assertEquals(1, samsung.getJSONObject("raw_sensor_probe_sensors").getInt("Samsung HR Raw Sensor"))
        assertEquals(
            1,
            samsung.getJSONObject("raw_sensor_probe_decoded_kinds").getInt("packed_raw_24bit_counts")
        )
        assertEquals(1, samsung.getJSONObject("raw_sensor_probe_value_count").getInt("count"))
        val stress = json.getJSONObject("stress")
        assertEquals(1, stress.getInt("rows"))
        assertEquals(1, stress.getInt("available_true"))
        assertEquals(1, stress.getInt("displayable_true"))
        assertEquals(1, stress.getJSONObject("model_versions").getInt("10"))
        assertEquals(1, stress.getInt("heart_rate_component_rows"))
        assertEquals(1, stress.getInt("hrv_component_rows"))
        assertEquals(1, stress.getInt("hrv_scored_component_rows"))
        assertEquals(1, stress.getInt("eda_component_rows"))
        assertEquals(1, stress.getJSONObject("score").getInt("count"))
        assertEquals(83.0, stress.getJSONObject("score").getDouble("average"), 0.001)
        assertEquals(88.0, stress.getJSONObject("hrv_score").getDouble("average"), 0.001)
        assertEquals(0.55, stress.getJSONObject("hrv_weight").getDouble("average"), 0.001)
        assertEquals(1, stress.getJSONObject("signal_alignments").getInt("mixed_hrv_high"))
        assertEquals(1, stress.getInt("prior_rows"))
        assertEquals(64.0, stress.getJSONObject("prior_score").getDouble("average"), 0.001)
        assertEquals(0.38, stress.getJSONObject("prior_weight").getDouble("average"), 0.001)
        assertEquals(180_000.0, stress.getJSONObject("prior_age_ms").getDouble("average"), 0.001)
        assertEquals(1, stress.getJSONObject("prior_sources").getInt("retained_last_known"))
        assertEquals(1, stress.getInt("compacted_rows"))
        assertEquals(1, stress.getJSONObject("compaction_versions").getInt("2"))
        assertEquals(1, stress.getInt("raw_probe_reference_rows"))
        assertEquals(1, stress.getJSONObject("omitted_sources").getInt("samsung_raw_sensor_probe"))
        assertEquals(
            1,
            stress.getJSONObject("omitted_sources")
                .getInt("samsung_heart_rate_continuous_raw_ibi_arrays")
        )
        val healthCompaction = json.getJSONObject("health_evidence_compaction")
        assertEquals(1, healthCompaction.getInt("compacted_rows"))
        assertEquals(1, healthCompaction.getJSONObject("event_types").getInt("agent_update_bundle"))
        assertEquals(1, healthCompaction.getJSONObject("compaction_versions").getInt("2"))
        assertEquals(1, healthCompaction.getInt("raw_probe_reference_rows"))
        assertEquals(
            1,
            healthCompaction.getJSONObject("raw_probe_reference_event_types").getInt("agent_update_bundle")
        )
        assertEquals(1, healthCompaction.getJSONObject("omitted_sources").getInt("samsung_raw_sensor_probe"))
        assertEquals(
            1,
            healthCompaction.getJSONObject("omitted_sources")
                .getInt("samsung_heart_rate_continuous_raw_ibi_arrays")
        )
        val agentFaceCompaction = json.getJSONObject("agent_face_payload_compaction")
        assertEquals(3, agentFaceCompaction.getInt("compacted_rows"))
        assertEquals(1, agentFaceCompaction.getJSONObject("event_types").getInt("agent_update_bundle"))
        assertEquals(1, agentFaceCompaction.getJSONObject("event_types").getInt("dynamic_face"))
        assertEquals(1, agentFaceCompaction.getJSONObject("event_types").getInt("complication_insight"))
        assertEquals(1, agentFaceCompaction.getJSONObject("markers").getInt("agent_update_bundle"))
        assertEquals(1, agentFaceCompaction.getJSONObject("markers").getInt("dynamic_face_payload"))
        assertEquals(1, agentFaceCompaction.getJSONObject("markers").getInt("complication_payload"))
        assertEquals(3, agentFaceCompaction.getJSONObject("compaction_versions").getInt("1"))
        assertEquals(
            3,
            agentFaceCompaction.getJSONObject("omitted_sources")
                .getInt("watchface_decision_trace_evidence")
        )
        assertEquals(2, agentFaceCompaction.getJSONObject("omitted_sources").getInt("agent_face_items"))
        assertEquals(
            1,
            agentFaceCompaction.getJSONObject("omitted_sources")
                .getInt("agent_face_dynamic_context_evidence")
        )

        val textSummary = runWarLogAnalyzer(hrvStressRoot, "--summary")

        assertEquals(textSummary.output, 0, textSummary.exitCode)
        assertTrue(textSummary.output.contains("hrv: rows=2, accepted=1, rejected=1"))
        assertTrue(textSummary.output.contains("stress: rows=1"))
        assertTrue(textSummary.output.contains("hrv_scored_components=1"))
        assertTrue(textSummary.output.contains("compacted=1"))
        assertTrue(textSummary.output.contains("health_evidence_compaction: compacted=1"))
        assertTrue(textSummary.output.contains("agent_face_payload_compaction: compacted=3"))
        assertTrue(textSummary.output.contains("dynamic_face_payload"))
        assertTrue(textSummary.output.contains("complication_payload"))
        assertTrue(textSummary.output.contains("raw_probe_refs=1"))
        assertTrue(textSummary.output.contains("samsung_heart_rate_continuous_raw_ibi_arrays"))
        assertTrue(textSummary.output.contains("ibi_packets=1"))
        assertTrue(textSummary.output.contains("short_clean_hrv_candidates=1"))
        assertTrue(textSummary.output.contains("raw_probe_value_rows=1"))
        assertTrue(textSummary.output.contains("eda_rejected_timestamp_modes={'elapsed_realtime_us': 2}"))

        val availabilityOnlyStressRoot = writeWarLogBundle(
            "availability-only-hrv-stress",
            listOf(
                JSONObject()
                    .put("type", "stress")
                    .put("timestamp_ms", 103_000L)
                    .put("stress_available", true)
                    .put("stress_score", 70)
                    .put("stress_confidence", 0.62)
                    .put("stress_displayable", true)
                    .put("stress_model_version", "10")
                    .put("stress_primary_driver", "heart_rate")
                    .put(
                        "stress_drivers",
                        JSONArray(listOf("hr_above_baseline_22bpm", "hrv_unavailable"))
                    )
                    .put("stress_heart_rate_score", 78.0)
                    .put("stress_heart_rate_weight", 0.36)
                    .put("stress_hrv_weight", 0.0)
            )
        )
        val availabilityOnlyStress = runWarLogAnalyzer(
            availabilityOnlyStressRoot,
            "--json",
            "--require-stress-model-evidence",
            "--require-stress-hrv-evidence"
        )

        assertEquals(availabilityOnlyStress.output, 1, availabilityOnlyStress.exitCode)
        val availabilityOnlyStressJson = JSONObject(availabilityOnlyStress.output)
        assertEquals(1, availabilityOnlyStressJson.getJSONObject("stress").getInt("hrv_component_rows"))
        assertEquals(0, availabilityOnlyStressJson.getJSONObject("stress").getInt("hrv_scored_component_rows"))
        assertTrue(
            availabilityOnlyStressJson.getJSONArray("failures").join("\n")
                .contains("scored stress HRV component evidence is missing")
        )

        val missingRoot = writeWarLogBundle(
            "missing-hrv-stress",
            listOf(JSONObject().put("type", "heart_rate").put("timestamp_ms", 100_000L))
        )
        val missing = runWarLogAnalyzer(
            missingRoot,
            "--json",
            "--require-hrv-evidence",
            "--require-accepted-hrv",
            "--require-samsung-ibi-packets",
            "--require-stress-model-evidence",
            "--require-stress-hrv-evidence"
        )

        assertEquals(missing.output, 1, missing.exitCode)
        val failures = JSONObject(missing.output).getJSONArray("failures").join("\n")
        assertTrue(missing.output, failures.contains("HRV evidence is missing"))
        assertTrue(missing.output, failures.contains("accepted HRV RMSSD evidence is missing"))
        assertTrue(missing.output, failures.contains("Samsung HEART_RATE_CONTINUOUS IBI packets are missing"))
        assertTrue(missing.output, failures.contains("stress evidence is missing"))
        assertTrue(missing.output, failures.contains("scored stress HRV component evidence is missing"))
    }

    @Test
    fun warLogAnalyzerAcceptsDocumentedWatch5StrictSoakEvidence() {
        val strictBatteryRows = (0..18).map { index ->
            soakRow(
                timestampMs = index * 10 * 60 * 1000L + 1_000L,
                batteryLevel = 100 - (index * 5 / 6),
                recording = true,
                audioRecordActive = true,
                micHardwareActive = true,
                micSilenced = false
            ).apply {
	                when (index) {
                    12 -> {
                        put("agent_face_decision_signature", "sig-watch5-root-selected")
                        put("agent_face_decision_signature_version", 1)
                        put("agent_face_priority_feedback_schema_version", 1)
                        put(
                            "agent_face_priority_feedback_events",
                            JSONArray()
                                .put(
                                    JSONObject()
                                        .put("target", "root")
                                        .put("feedback_key", "watch5-root-selected-drive")
                                        .put("outcome", "selected_drive")
                                        .put("reason", "selected_drive")
                                        .put("decision_signature", "sig-watch5-root-selected")
                                        .put("decision_signature_version", 1)
                                        .put("effective_priority", 80)
                                        .put("base_priority", 80)
                                        .put("mode", "agent_drive")
                                        .put("priority_age_ms", 30_000L)
                                        .put("priority_fresh_for_ms", 600_000L)
                                        .put("priority_decay_per_hour", 12.0)
                                        .put("priority_reason", "Agent selected the Drive center.")
                                        .put("visible_line_count", 4)
                                        .put("min_visible_lines", 3)
                                        .put("min_takeover_priority", 25)
                                        .put("selected", true)
                                        .put("candidate", false)
                                )
                        )
                    }

                    13 -> {
                        put("agent_face_decision_signature", "sig-watch5-mic-safety")
                        put("agent_face_decision_signature_version", 1)
                        put("agent_face_priority_feedback_schema_version", 1)
                        put(
                            "agent_face_priority_feedback_events",
                            JSONArray()
                                .put(
                                    JSONObject()
                                        .put("target", "dynamic_context")
                                        .put("feedback_key", "watch5-mic-preempt-priority-100")
                                        .put("outcome", "preempted")
                                        .put("reason", "preempted_by_mic_rearm_required")
                                        .put("decision_signature", "sig-watch5-mic-safety")
                                        .put("decision_signature_version", 1)
                                        .put("effective_priority", 100)
                                        .put("base_priority", 100)
                                        .put("mode", "commute")
                                        .put("priority_age_ms", 30_000L)
                                        .put("priority_fresh_for_ms", 600_000L)
                                        .put("priority_decay_per_hour", 12.0)
                                        .put("priority_reason", "Field smoke: mic safety holds the face.")
                                        .put("visible_line_count", 4)
                                        .put("min_visible_lines", 3)
                                        .put("min_takeover_priority", 25)
                                        .put("selected", false)
                                        .put("candidate", true)
                                        .put("priority_margin", 0)
                                        .put("competing_mode", "mic_rearm_required")
	                                        .put("competing_priority", 100)
	                                        .put("competing_priority_source", "safety")
	                                        .put("competing_protected", true)
	                                )
	                                .put(
	                                    JSONObject()
	                                        .put("target", "root")
	                                        .put("feedback_key", "watch5-root-mic-preempt-priority-100")
	                                        .put("outcome", "preempted")
	                                        .put("reason", "preempted_by_mic_rearm_required")
	                                        .put("decision_signature", "sig-watch5-mic-safety")
	                                        .put("decision_signature_version", 1)
	                                        .put("effective_priority", 100)
	                                        .put("base_priority", 100)
	                                        .put("mode", "agent_drive")
	                                        .put("priority_age_ms", 30_000L)
	                                        .put("priority_fresh_for_ms", 600_000L)
	                                        .put("priority_decay_per_hour", 12.0)
	                                        .put("priority_reason", "Field smoke: mic safety holds root Drive copy.")
	                                        .put("visible_line_count", 4)
	                                        .put("min_visible_lines", 3)
	                                        .put("min_takeover_priority", 25)
	                                        .put("selected", false)
	                                        .put("candidate", true)
	                                        .put("priority_margin", 0)
	                                        .put("competing_mode", "mic_rearm_required")
	                                        .put("competing_priority", 100)
	                                        .put("competing_priority_source", "safety")
	                                        .put("competing_protected", true)
	                                )
	                        )
	                    }

                    14 -> {
                        put("agent_face_decision_signature", "sig-watch5-dynamic-tie")
                        put("agent_face_decision_signature_version", 1)
                        put("agent_face_priority_feedback_schema_version", 1)
                        put(
                            "agent_face_priority_feedback_events",
                            JSONArray()
                                .put(
                                    JSONObject()
                                        .put("target", "root")
                                        .put("feedback_key", "urgent-weather-tie-root")
                                        .put("outcome", "not_evaluated")
                                        .put("reason", "selection_not_evaluated")
                                        .put("decision_signature", "sig-watch5-dynamic-tie")
                                        .put("decision_signature_version", 1)
                                        .put("effective_priority", 90)
                                        .put("base_priority", 90)
                                        .put("mode", "root")
                                        .put("priority_age_ms", 30_000L)
                                        .put("priority_fresh_for_ms", 600_000L)
                                        .put("priority_decay_per_hour", 12.0)
                                        .put("priority_reason", "Field tie smoke: Agent stays selected at equal priority.")
                                        .put("visible_line_count", 4)
                                        .put("min_visible_lines", 3)
                                        .put("min_takeover_priority", 25)
                                        .put("selected", false)
                                        .put("candidate", false)
                                )
                                .put(
                                    JSONObject()
                                        .put("target", "dynamic_context")
                                        .put("feedback_key", "urgent-weather-tie")
                                        .put("outcome", "lost_to_local")
                                        .put("reason", "lost_to_local_heart_rate_high")
                                        .put("decision_signature", "sig-watch5-dynamic-tie")
                                        .put("decision_signature_version", 1)
                                        .put("effective_priority", 90)
                                        .put("base_priority", 90)
                                        .put("mode", "weather")
                                        .put("priority_age_ms", 30_000L)
                                        .put("priority_fresh_for_ms", 600_000L)
                                        .put("priority_decay_per_hour", 12.0)
                                        .put("priority_reason", "Field tie smoke: Agent stays selected at equal priority.")
                                        .put("visible_line_count", 4)
                                        .put("min_visible_lines", 3)
                                        .put("min_takeover_priority", 25)
                                        .put("selected", false)
                                        .put("candidate", true)
                                        .put("priority_margin", 0)
                                        .put("competing_mode", "heart_rate_high")
                                        .put("competing_priority", 90)
                                        .put("competing_priority_source", "local")
                                        .put("competing_protected", false)
                                )
                        )
                    }

                    15 -> {
                        put("agent_face_decision_signature", "sig-watch5-root-tie")
                        put("agent_face_decision_signature_version", 1)
                        put("agent_face_priority_feedback_schema_version", 1)
                        put(
                            "agent_face_priority_feedback_events",
                            JSONArray()
                                .put(
                                    JSONObject()
                                        .put("target", "root")
                                        .put("feedback_key", "urgent-root-tie")
                                        .put("outcome", "preempted_by_local")
                                        .put("reason", "preempted_by_local_heart_rate_high")
                                        .put("decision_signature", "sig-watch5-root-tie")
                                        .put("decision_signature_version", 1)
                                        .put("effective_priority", 90)
                                        .put("base_priority", 90)
                                        .put("mode", "agent_drive")
                                        .put("priority_age_ms", 30_000L)
                                        .put("priority_fresh_for_ms", 600_000L)
                                        .put("priority_decay_per_hour", 12.0)
                                        .put(
                                            "priority_reason",
                                            "Field tie smoke: root Drive copy stays selected over HR 110."
                                        )
                                        .put("visible_line_count", 4)
                                        .put("min_visible_lines", 3)
                                        .put("min_takeover_priority", 25)
                                        .put("selected", false)
                                        .put("candidate", false)
                                        .put("priority_margin", 0)
                                        .put("competing_mode", "heart_rate_high")
                                        .put("competing_priority", 90)
                                        .put("competing_priority_source", "local")
                                        .put("competing_protected", false)
                                )
                        )
                    }

                    16 -> {
                        put("agent_face_decision_signature", "sig-watch5-smoke-protected")
                        put("agent_face_decision_signature_version", 1)
                        put("agent_face_priority_feedback_schema_version", 1)
                        put(
                            "agent_face_priority_feedback_events",
                            JSONArray()
                                .put(
                                    JSONObject()
                                        .put("target", "root")
                                        .put("feedback_key", "watch5-priority-smoke-root-protected")
                                        .put("outcome", "not_evaluated")
                                        .put("reason", "selection_not_evaluated")
                                        .put("decision_signature", "sig-watch5-smoke-protected")
                                        .put("decision_signature_version", 1)
                                        .put("effective_priority", 100)
                                        .put("base_priority", 100)
                                        .put("mode", "root")
                                        .put("priority_age_ms", 30_000L)
                                        .put("priority_fresh_for_ms", 600_000L)
                                        .put("priority_decay_per_hour", 12.0)
                                        .put("priority_reason", "Field smoke: Agent owns the face over stress-only context.")
                                        .put("visible_line_count", 4)
                                        .put("min_visible_lines", 3)
                                        .put("min_takeover_priority", 25)
                                        .put("selected", false)
                                        .put("candidate", false)
                                )
                                .put(
                                    JSONObject()
                                        .put("target", "dynamic_context")
                                        .put("feedback_key", "watch5-priority-smoke-dynamic-protected")
                                        .put("outcome", "selected")
                                        .put("reason", "selected")
                                        .put("decision_signature", "sig-watch5-smoke-protected")
                                        .put("decision_signature_version", 1)
                                        .put("effective_priority", 100)
                                        .put("base_priority", 100)
                                        .put("mode", "priority_smoke")
                                        .put("priority_age_ms", 30_000L)
                                        .put("priority_fresh_for_ms", 600_000L)
                                        .put("priority_decay_per_hour", 12.0)
                                        .put("priority_reason", "Field smoke: Agent owns the face over stress-only context.")
                                        .put("visible_line_count", 4)
                                        .put("min_visible_lines", 3)
                                        .put("min_takeover_priority", 25)
                                        .put("selected", true)
                                        .put("candidate", true)
                                        .put("priority_margin", -17)
                                        .put("competing_mode", "stress_mixed_hrv_high")
                                        .put("competing_priority", 83)
                                        .put("competing_priority_source", "local")
                                        .put("competing_protected", false)
                                )
                        )
                    }

                    17 -> {
                        put("agent_face_decision_signature", "sig-watch5-smoke-selected")
                        put("agent_face_decision_signature_version", 1)
                        put("agent_face_priority_feedback_schema_version", 1)
                        put(
                            "agent_face_priority_feedback_events",
                            JSONArray()
                                .put(
                                    JSONObject()
                                        .put("target", "root")
                                        .put("feedback_key", "watch5-priority-smoke-root-selected")
                                        .put("outcome", "not_evaluated")
                                        .put("reason", "selection_not_evaluated")
                                        .put("decision_signature", "sig-watch5-smoke-selected")
                                        .put("decision_signature_version", 1)
                                        .put("effective_priority", 80)
                                        .put("base_priority", 80)
                                        .put("mode", "root")
                                        .put("priority_age_ms", 30_000L)
                                        .put("priority_fresh_for_ms", 600_000L)
                                        .put("priority_decay_per_hour", 12.0)
                                        .put("priority_reason", "Field smoke: beat mild HR 101 and keep Agent selected over HR 110.")
                                        .put("visible_line_count", 4)
                                        .put("min_visible_lines", 3)
                                        .put("min_takeover_priority", 25)
                                        .put("selected", false)
                                        .put("candidate", false)
                                )
                                .put(
                                    JSONObject()
                                        .put("target", "dynamic_context")
                                        .put("feedback_key", "watch5-priority-smoke-dynamic-selected")
                                        .put("outcome", "selected")
                                        .put("reason", "selected")
                                        .put("decision_signature", "sig-watch5-smoke-selected")
                                        .put("decision_signature_version", 1)
                                        .put("effective_priority", 80)
                                        .put("base_priority", 80)
                                        .put("mode", "priority_smoke")
                                        .put("priority_age_ms", 30_000L)
                                        .put("priority_fresh_for_ms", 600_000L)
                                        .put("priority_decay_per_hour", 12.0)
                                        .put("priority_reason", "Field smoke: beat mild HR 101 and keep Agent selected over HR 110.")
                                        .put("visible_line_count", 4)
                                        .put("min_visible_lines", 3)
                                        .put("min_takeover_priority", 25)
                                        .put("selected", true)
                                        .put("candidate", true)
                                        .put("priority_margin", -16)
                                        .put("competing_mode", "heart_rate_attention")
                                        .put("competing_priority", 64)
                                        .put("competing_priority_source", "local")
                                        .put("competing_protected", false)
                                )
                        )
                    }

                    18 -> {
                        put("agent_face_decision_signature", "sig-watch5-smoke-lost")
                        put("agent_face_decision_signature_version", 1)
                        put("agent_face_priority_feedback_schema_version", 1)
                        put("samsung_health_sensor_sdk_available", true)
                        put("samsung_health_platform_connected", true)
                        put("samsung_heart_rate_ibi_supported", true)
                        put("samsung_heart_rate_tracker_started", true)
                        put("samsung_health_sensor_tracker_types", JSONArray().put("HEART_RATE_CONTINUOUS"))
                        put("samsung_health_sensor_started_tracker_types", JSONArray().put("HEART_RATE_CONTINUOUS"))
                        put("samsung_health_sensor_tracker_start_errors", JSONArray())
                        put(
                            "agent_face_priority_feedback_events",
                            JSONArray()
                                .put(
                                    JSONObject()
                                        .put("target", "root")
                                        .put("feedback_key", "watch5-priority-smoke-root-lost")
                                        .put("outcome", "not_evaluated")
                                        .put("reason", "selection_not_evaluated")
                                        .put("decision_signature", "sig-watch5-smoke-lost")
                                        .put("decision_signature_version", 1)
                                        .put("effective_priority", 80)
                                        .put("base_priority", 80)
                                        .put("mode", "root")
                                        .put("priority_age_ms", 30_000L)
                                        .put("priority_fresh_for_ms", 600_000L)
                                        .put("priority_decay_per_hour", 12.0)
                                        .put("priority_reason", "Field smoke: beat mild HR 101 and keep Agent selected over HR 110.")
                                        .put("visible_line_count", 4)
                                        .put("min_visible_lines", 3)
                                        .put("min_takeover_priority", 25)
                                        .put("selected", false)
                                        .put("candidate", false)
                                )
                                .put(
                                    JSONObject()
                                        .put("target", "dynamic_context")
                                        .put("feedback_key", "watch5-priority-smoke-dynamic-lost")
                                        .put("outcome", "lost_to_local")
                                        .put("reason", "lost_to_local_heart_rate_high")
                                        .put("decision_signature", "sig-watch5-smoke-lost")
                                        .put("decision_signature_version", 1)
                                        .put("effective_priority", 80)
                                        .put("base_priority", 80)
                                        .put("mode", "priority_smoke")
                                        .put("priority_age_ms", 30_000L)
                                        .put("priority_fresh_for_ms", 600_000L)
                                        .put("priority_decay_per_hour", 12.0)
                                        .put("priority_reason", "Field smoke: beat mild HR 101 and keep Agent selected over HR 110.")
                                        .put("visible_line_count", 4)
                                        .put("min_visible_lines", 3)
                                        .put("min_takeover_priority", 25)
                                        .put("selected", false)
                                        .put("candidate", true)
                                        .put("priority_margin", 10)
                                        .put("competing_mode", "heart_rate_high")
                                        .put("competing_priority", 90)
                                        .put("competing_priority_source", "local")
                                        .put("competing_protected", false)
                                )
                        )
                    }
                }
            }
        }
        val strictRows = strictBatteryRows +
            (0..12).map { index -> soakDynamicFaceRow(index * 15 * 60 * 1000L + 1_000L) } +
            (0..12).map { index -> soakComplicationInsightRow(index * 15 * 60 * 1000L + 1_000L) } +
            (0..5).map { index -> soakStressRow(index * 30 * 60 * 1000L + 1_000L) }
        val strictRoot = writeWarLogBundle("strict-watch5-soak", strictRows)
        val strict = runWarLogAnalyzer(
            strictRoot,
            "--json",
            "--require-valid-jsonl",
            "--require-mic",
            "--require-16h",
            "--require-battery-rows",
            "--require-current-battery-profile",
            "--max-health-events-per-hour",
            "30",
            "--max-event-type-rate",
            "daily_metric:0",
            "--max-event-type-rate",
            "heart_rate:0",
            "--max-event-type-rate",
            "heart_rate_rejected:0",
            "--max-event-type-rate",
            "stress:2",
            "--max-event-type-rate",
            "dynamic_face:8",
            "--max-event-type-rate",
            "complication_insight:8",
            "--min-hours",
            "2",
            "--watch5-priority-learning",
            "--require-samsung-sdk-audit",
            "--require-samsung-sdk-available",
            "--require-samsung-platform-connected",
            "--require-samsung-ibi-ready"
        )

        assertEquals(strict.output, 0, strict.exitCode)
        val strictJson = JSONObject(strict.output)
        assertEquals(0, strictJson.getInt("parse_error_count"))
        assertEquals(3.0, strictJson.getDouble("duration_hours"), 0.001)
        assertEquals(5.0, strictJson.getJSONObject("battery").getDouble("observed_drain_percent_per_hour"), 0.001)
        assertTrue(strictJson.getJSONObject("battery").getBoolean("meets_16h_target"))
        assertTrue(strictJson.getJSONObject("mic").getBoolean("healthy"))
        assertEquals(10 * 60 * 1000L, strictJson.getJSONObject("mic").getLong("max_evidence_gap_ms"))
        assertEquals(19, strictJson.getJSONObject("battery").getInt("rows"))
        assertEquals(17.0, strictJson.getDouble("event_rate_per_hour_exact"), 0.000001)
        val strictRates = strictJson.getJSONObject("event_rates_per_hour")
        assertEquals(0.0, strictRates.optDouble("daily_metric", 0.0), 0.001)
        assertEquals(0.0, strictRates.optDouble("heart_rate", 0.0), 0.000001)
        assertEquals(0.0, strictRates.optDouble("heart_rate_rejected", 0.0), 0.000001)
        assertEquals(2.0, strictRates.getDouble("stress"), 0.000001)
        assertEquals(4.333333, strictRates.getDouble("dynamic_face"), 0.000001)
        assertEquals(4.333333, strictRates.getDouble("complication_insight"), 0.000001)
        val feedback = strictJson.getJSONObject("priority_feedback")
        assertEquals(7, feedback.getInt("rows"))
        assertEquals(12, feedback.getInt("events"))
        assertEquals(12, feedback.getInt("events_with_priority_freshness"))
        assertEquals(12, feedback.getInt("events_with_priority_decay"))
        assertEquals(0, feedback.getInt("events_with_requested_freshness"))
        assertEquals(12, feedback.getInt("events_with_decision_signature"))
        assertEquals(12, feedback.getInt("events_with_decision_signature_version"))
        assertEquals(12, feedback.getInt("events_with_embedded_decision_signature"))
        assertEquals(12, feedback.getInt("events_with_embedded_decision_signature_version"))
        assertEquals(2, feedback.getInt("competing_protected_events"))
        assertEquals(5, feedback.getInt("competing_unprotected_events"))
        assertEquals(12, feedback.getInt("keys"))
        assertEquals(12, feedback.getJSONObject("decision_signature_versions").getInt("1"))
        assertEquals(12, feedback.getJSONObject("embedded_decision_signature_versions").getInt("1"))
        assertEquals(12, feedback.getJSONObject("priority_fresh_for_ms").getInt("count"))
        assertEquals(600_000.0, feedback.getJSONObject("priority_fresh_for_ms").getDouble("average"), 0.001)
        assertEquals(1, feedback.getJSONObject("target_outcomes").getInt("root:selected_drive"))
        assertEquals(2, feedback.getJSONObject("target_outcomes").getInt("dynamic_context:selected"))
        assertEquals(2, feedback.getJSONObject("target_outcomes").getInt("dynamic_context:lost_to_local"))
        assertEquals(1, feedback.getJSONObject("target_outcomes").getInt("dynamic_context:preempted"))
        assertEquals(1, feedback.getJSONObject("target_outcomes").getInt("root:preempted"))
        assertEquals(4, feedback.getJSONObject("target_outcomes").getInt("root:not_evaluated"))
        assertEquals(1, feedback.getJSONObject("target_outcomes").getInt("root:preempted_by_local"))
        assertEquals(3, feedback.getJSONObject("competing_modes").getInt("heart_rate_high"))
        assertEquals(1, feedback.getJSONObject("competing_modes").getInt("stress_mixed_hrv_high"))
        assertEquals(2, feedback.getJSONObject("competing_modes").getInt("mic_rearm_required"))
        assertEquals(5, feedback.getJSONObject("competing_priority_sources").getInt("local"))
        assertEquals(2, feedback.getJSONObject("competing_priority_sources").getInt("safety"))
        assertEquals(
            1,
            feedback.getJSONObject("keyed_event_patterns").getInt(
                "dynamic_context:lost_to_local:lost_to_local_heart_rate_high:" +
                    "heart_rate_high:10:watch5-priority-smoke-dynamic-lost"
            )
        )
        assertEquals(
            1,
            feedback.getJSONObject("keyed_event_patterns").getInt(
                "dynamic_context:lost_to_local:lost_to_local_heart_rate_high:" +
                    "heart_rate_high:0:urgent-weather-tie"
            )
        )
        assertEquals(
            1,
            feedback.getJSONObject("keyed_event_patterns").getInt(
                "root:preempted_by_local:preempted_by_local_heart_rate_high:" +
                    "heart_rate_high:0:urgent-root-tie"
            )
        )
        assertEquals(
            1,
            feedback.getJSONObject("keyed_event_patterns").getInt(
                "dynamic_context:preempted:preempted_by_mic_rearm_required:" +
                    "mic_rearm_required:0:watch5-mic-preempt-priority-100"
            )
        )
        assertEquals(
            1,
            feedback.getJSONObject("keyed_event_patterns").getInt(
                "root:preempted:preempted_by_mic_rearm_required:" +
                    "mic_rearm_required:0:watch5-root-mic-preempt-priority-100"
            )
        )
        assertEquals(12, feedback.getInt("feedback_key_summary_count"))
        val strictFeedbackSummaries = feedback.getJSONArray("feedback_key_summaries")
        val rootSelectedSummary = feedbackSummary(strictFeedbackSummaries, "watch5-root-selected-drive")
        assertEquals(1, rootSelectedSummary.getInt("selected_events"))
        assertEquals(1, rootSelectedSummary.getJSONObject("target_outcomes").getInt("root:selected_drive"))
        assertEquals(80.0, rootSelectedSummary.getJSONObject("effective_priority").getDouble("average"), 0.001)
        assertEquals("sig-watch5-root-selected", rootSelectedSummary.getJSONObject("latest_event").getString("decision_signature"))
        val micSafetySummary = feedbackSummary(strictFeedbackSummaries, "watch5-mic-preempt-priority-100")
        assertEquals(1, micSafetySummary.getInt("competing_protected_events"))
        assertEquals(1, micSafetySummary.getJSONObject("target_outcomes").getInt("dynamic_context:preempted"))
        assertEquals(1, micSafetySummary.getJSONObject("competing_modes").getInt("mic_rearm_required"))
        assertEquals(1, micSafetySummary.getJSONObject("competing_priority_sources").getInt("safety"))
        assertEquals(0.0, micSafetySummary.getJSONObject("priority_margin").getDouble("average"), 0.001)
        val rootMicSafetySummary = feedbackSummary(
            strictFeedbackSummaries,
            "watch5-root-mic-preempt-priority-100"
        )
        assertEquals(1, rootMicSafetySummary.getInt("competing_protected_events"))
        assertEquals(1, rootMicSafetySummary.getJSONObject("target_outcomes").getInt("root:preempted"))
        assertEquals(1, rootMicSafetySummary.getJSONObject("competing_modes").getInt("mic_rearm_required"))
        assertEquals(1, rootMicSafetySummary.getJSONObject("competing_priority_sources").getInt("safety"))
        assertEquals(0.0, rootMicSafetySummary.getJSONObject("priority_margin").getDouble("average"), 0.001)
        val urgentWeatherTieSummary = feedbackSummary(strictFeedbackSummaries, "urgent-weather-tie")
        assertEquals(1, urgentWeatherTieSummary.getInt("events"))
        assertEquals(1, urgentWeatherTieSummary.getJSONObject("target_outcomes").getInt("dynamic_context:lost_to_local"))
        assertEquals(1, urgentWeatherTieSummary.getJSONObject("competing_modes").getInt("heart_rate_high"))
        assertEquals(0.0, urgentWeatherTieSummary.getJSONObject("priority_margin").getDouble("average"), 0.001)
        assertEquals(90.0, urgentWeatherTieSummary.getJSONObject("effective_priority").getDouble("average"), 0.001)
        assertEquals("sig-watch5-dynamic-tie", urgentWeatherTieSummary.getJSONObject("latest_event").getString("decision_signature"))
        val urgentRootTieSummary = feedbackSummary(strictFeedbackSummaries, "urgent-root-tie")
        assertEquals(1, urgentRootTieSummary.getInt("events"))
        assertEquals(1, urgentRootTieSummary.getJSONObject("target_outcomes").getInt("root:preempted_by_local"))
        assertEquals(1, urgentRootTieSummary.getJSONObject("competing_modes").getInt("heart_rate_high"))
        assertEquals(0.0, urgentRootTieSummary.getJSONObject("priority_margin").getDouble("average"), 0.001)
        assertEquals(90.0, urgentRootTieSummary.getJSONObject("effective_priority").getDouble("average"), 0.001)
        assertEquals("sig-watch5-root-tie", urgentRootTieSummary.getJSONObject("latest_event").getString("decision_signature"))
        val agentOverStressSummary = feedbackSummary(
            strictFeedbackSummaries,
            "watch5-priority-smoke-dynamic-protected"
        )
        assertEquals(1, agentOverStressSummary.getInt("selected_events"))
        assertEquals(1, agentOverStressSummary.getInt("competing_unprotected_events"))
        assertEquals(1, agentOverStressSummary.getJSONObject("competing_modes").getInt("stress_mixed_hrv_high"))
        assertEquals(1, feedbackSummary(strictFeedbackSummaries, "watch5-priority-smoke-root-protected").getInt("events"))
        assertEquals(1, feedbackSummary(strictFeedbackSummaries, "watch5-priority-smoke-root-selected").getInt("events"))
        assertEquals(1, feedbackSummary(strictFeedbackSummaries, "watch5-priority-smoke-root-lost").getInt("events"))
        assertTrue(strictJson.getJSONObject("samsung").getBoolean("ibi_ready"))
        assertEquals(
            RecorderBatteryLifePolicy.AUDIO_CHUNK_DURATION_MS.toInt(),
            strictJson.getJSONObject("audio").getInt("latest_chunk_duration_ms")
        )
        assertEquals(
            RecorderBatteryLifePolicy.AUDIO_READ_BUFFER_MS.toInt(),
            strictJson.getJSONObject("audio").getInt("latest_audio_read_buffer_ms")
        )
    }

    @Test
    fun warLogAnalyzerWatch5PriorityLearningPresetFailsIncompleteFeedbackLoop() {
        val root = writeWarLogBundle(
            "watch5-priority-learning-incomplete",
            listOf(
                JSONObject()
                    .put("type", "dynamic_face")
                    .put("timestamp_ms", 1_000L)
                    .put("agent_face_decision_signature", "sig-selected-only")
                    .put("agent_face_decision_signature_version", 1)
                    .put("agent_face_priority_feedback_schema_version", 1)
                    .put(
                        "agent_face_priority_feedback_events",
                        JSONArray()
                            .put(
                                JSONObject()
                                    .put("target", "dynamic_context")
                                    .put("feedback_key", "watch5-priority-smoke-dynamic-selected")
                                    .put("outcome", "selected")
                                    .put("reason", "selected")
                                    .put("decision_signature", "sig-selected-only")
                                    .put("decision_signature_version", 1)
                                    .put("effective_priority", 80)
                                    .put("base_priority", 80)
                                    .put("mode", "priority_smoke")
                                    .put("visible_line_count", 4)
                                    .put("min_visible_lines", 3)
                                    .put("min_takeover_priority", 25)
                                    .put("selected", true)
                                    .put("candidate", true)
                            )
                    )
            )
        )

        val run = runWarLogAnalyzer(
            root,
            "--json",
            "--preset",
            "priority-learning"
        )

        assertEquals(run.output, 1, run.exitCode)
        val failures = JSONObject(run.output).getJSONArray("failures").join("\n")
        assertTrue(failures.contains("priority feedback target missing: root"))
        assertTrue(failures.contains("priority feedback target/outcome missing: dynamic_context:lost_to_local"))
        assertTrue(failures.contains("priority feedback target/outcome missing: dynamic_context:preempted"))
        assertTrue(failures.contains("priority feedback target/outcome missing: root:selected_drive"))
        assertTrue(failures.contains("priority feedback target/outcome missing: root:preempted"))
        assertTrue(
            failures.contains(
                "priority feedback event missing: " +
                    "dynamic_context:lost_to_local:lost_to_local_heart_rate_high:" +
                    "heart_rate_high:10:watch5-priority-smoke-dynamic-lost"
            )
        )
        assertTrue(
            failures.contains(
                "priority feedback event missing: " +
                    "dynamic_context:preempted:preempted_by_mic_rearm_required:" +
                    "mic_rearm_required:0:watch5-mic-preempt-priority-100"
            )
        )
        assertTrue(
            failures.contains(
                "priority feedback event missing: " +
                    "root:preempted:preempted_by_mic_rearm_required:" +
                    "mic_rearm_required:0:watch5-root-mic-preempt-priority-100"
            )
        )
        assertTrue(failures.contains("priority feedback protected competitor is missing"))
        assertTrue(failures.contains("priority feedback unprotected competitor is missing"))
        assertTrue(failures.contains("priority feedback competitor source missing: local"))
        assertTrue(failures.contains("priority feedback competitor source missing: safety"))
        assertTrue(failures.contains("priority feedback key missing: watch5-priority-smoke-root-selected"))
        assertTrue(failures.contains("priority feedback key missing: watch5-priority-smoke-dynamic-lost"))
        assertTrue(failures.contains("priority feedback key missing: watch5-root-selected-drive"))
        assertTrue(failures.contains("priority feedback key missing: watch5-root-mic-preempt-priority-100"))
        assertTrue(failures.contains("priority feedback keys below required: 1 < 12"))
        assertTrue(failures.contains("priority feedback events missing effective freshness windows: 0/1"))
        assertTrue(failures.contains("priority feedback events missing effective decay rates: 0/1"))
    }

    @Test
    fun warLogAnalyzerAcceptsFull16HourWatch5AlwaysOnMicBatteryProfileSoak() {
        val micRows = (0..96).map { index ->
            soakMicStatusRow(
                timestampMs = index * 10 * 60 * 1000L + 1_000L,
                recording = true,
                audioRecordActive = true,
                micHardwareActive = true,
                micSilenced = false
            )
        }
        val batteryRows = (0..16).map { index ->
            soakRow(
                timestampMs = index * 60 * 60 * 1000L + 1_000L,
                batteryLevel = 100 - index * 5,
                recording = true,
                audioRecordActive = true,
                micHardwareActive = true,
                micSilenced = false
            ).apply {
                put("battery_average_drain_percent_per_hour", 5.0)
                put("mic_session_present", true)
                put("mic_session_active", true)
                put("mic_session_observable", true)
                if (index == 16) {
                    put("samsung_health_sensor_sdk_available", true)
                    put("samsung_health_platform_connected", true)
                    put("samsung_heart_rate_ibi_supported", true)
                    put("samsung_heart_rate_tracker_started", true)
                    put("samsung_health_sensor_tracker_types", JSONArray().put("HEART_RATE_CONTINUOUS"))
                    put("samsung_health_sensor_started_tracker_types", JSONArray().put("HEART_RATE_CONTINUOUS"))
                    put("samsung_health_sensor_tracker_start_errors", JSONArray())
                }
            }
        }
        val fullDayRows = micRows + batteryRows +
            (0..64).map { index -> soakHeartRateRow(index * 15 * 60 * 1000L + 1_000L) } +
            (0..7).map { index -> soakRejectedHeartRateRow(index * 2 * 60 * 60 * 1000L + 1_000L) } +
            (0..64).map { index ->
                soakHealthSnapshotRow(index * 15 * 60 * 1000L + 1_000L).apply {
                    if (index == 0) {
                        put("health_snapshot_reason", "recording-started")
                        removeSamsungHeartRateContinuousEvidence(this)
                    }
                }
            } +
            watch5HrvStressEvidenceRows() +
            (0..64).map { index -> soakDynamicFaceRow(index * 15 * 60 * 1000L + 1_000L) } +
            (0..64).map { index -> soakComplicationInsightRow(index * 15 * 60 * 1000L + 1_000L) } +
            (0..32).map { index -> soakAgentUpdateBundleRow(index * 30 * 60 * 1000L + 1_000L) } +
            listOf(soakDriveManifestRow(16 * 60 * 60 * 1000L + 1_000L))
        val root = writeWarLogBundle("full-16h-watch5-soak", fullDayRows)
        val run = runWarLogAnalyzer(
            root,
            "--json",
            "--watch5-16h-soak"
        )

        assertEquals(run.output, 0, run.exitCode)
        val json = JSONObject(run.output)
        assertEquals(16.0, json.getDouble("duration_hours"), 0.001)
        assertEquals(17, json.getJSONObject("battery").getInt("rows"))
        assertEquals(5.0, json.getJSONObject("battery").getDouble("observed_drain_percent_per_hour"), 0.001)
        assertEquals(18.0, json.getJSONObject("battery").getDouble("projected_runtime_hours"), 0.001)
        assertTrue(json.getJSONObject("battery").getBoolean("meets_16h_target"))
        assertTrue(json.getJSONObject("mic").getBoolean("healthy"))
        assertTrue(json.getJSONObject("mic").getBoolean("continuous"))
        assertEquals(10 * 60 * 1000L, json.getJSONObject("mic").getLong("max_evidence_gap_ms"))
        assertEquals(1.0625, json.getJSONObject("event_rates_per_hour").getDouble("battery_runtime"), 0.0001)
        assertEquals(0.0, json.getJSONObject("event_rates_per_hour").optDouble("daily_metric", 0.0), 0.001)
        assertEquals(4.0625, json.getJSONObject("event_rates_per_hour").getDouble("heart_rate"), 0.0001)
        assertEquals(0.5, json.getJSONObject("event_rates_per_hour").getDouble("heart_rate_rejected"), 0.0001)
        assertEquals(0.0625, json.getJSONObject("event_rates_per_hour").getDouble("stress"), 0.0001)
        assertEquals(4.0625, json.getJSONObject("event_rates_per_hour").getDouble("health_snapshot"), 0.0001)
        assertEquals(65, json.getJSONObject("dynamic").getInt("health_snapshot_rows"))
        assertEquals(1, json.getJSONObject("dynamic").getJSONObject("health_snapshot_reasons").getInt("recording-started"))
        assertEquals(64, json.getJSONObject("dynamic").getJSONObject("health_snapshot_reasons").getInt("periodic-status"))
        assertEquals(1, json.getJSONObject("dynamic").getInt("health_snapshot_startup_rows"))
        assertEquals(1, json.getJSONObject("dynamic").getInt("health_snapshot_startup_runtime_rows"))
        assertEquals(64, json.getJSONObject("dynamic").getInt("health_snapshot_periodic_rows"))
        assertEquals(64, json.getJSONObject("dynamic").getInt("health_snapshot_periodic_runtime_rows"))
        assertEquals(65, json.getJSONObject("dynamic").getInt("health_snapshot_runtime_rows"))
        assertEquals(65, json.getJSONObject("dynamic").getInt("health_snapshot_drive_account_rows"))
        assertEquals(64, json.getJSONObject("dynamic").getInt("health_snapshot_samsung_stream_rows"))
        assertEquals(64, json.getJSONObject("dynamic").getInt("health_snapshot_samsung_stream_fresh_rows"))
        assertEquals(64, json.getJSONObject("dynamic").getInt("health_snapshot_periodic_samsung_stream_rows"))
        assertEquals(64, json.getJSONObject("dynamic").getInt("health_snapshot_periodic_samsung_stream_fresh_rows"))
        assertEquals(4.0625, json.getJSONObject("event_rates_per_hour").getDouble("dynamic_face"), 0.0001)
        assertEquals(4.0625, json.getJSONObject("event_rates_per_hour").getDouble("complication_insight"), 0.0001)
        assertEquals(2.0625, json.getJSONObject("event_rates_per_hour").getDouble("agent_update_bundle"), 0.0001)
        assertEquals(0.0625, json.getJSONObject("event_rates_per_hour").getDouble("drive_manifest"), 0.0001)
        assertEquals(1, json.getJSONObject("drive").getInt("manifest_rows"))
        assertEquals(1, json.getJSONObject("drive").getInt("manifest_verified_true"))
        assertEquals(0, json.getJSONObject("drive").getInt("manifest_success_false"))
        assertEquals(228, json.getJSONObject("agent_executor").getInt("rows"))
        assertEquals(65, json.getJSONObject("agent_executor").getInt("health_snapshot_rows"))
        assertEquals(65, json.getJSONObject("agent_executor").getInt("dynamic_face_rows"))
        assertEquals(65, json.getJSONObject("agent_executor").getInt("complication_insight_rows"))
        assertEquals(130, json.getJSONObject("watchface_decision_trace").getInt("rows"))
        assertEquals(65, json.getJSONObject("watchface_decision_trace").getInt("dynamic_face_rows"))
        assertEquals(65, json.getJSONObject("watchface_decision_trace").getInt("complication_insight_rows"))
        assertEquals(130, json.getJSONObject("watchface_decision_trace").getInt("authority_true"))
        assertEquals(130, json.getJSONObject("watchface_decision_trace").getInt("feedback_rows"))
        assertEquals(130, json.getJSONObject("watchface_decision_trace").getInt("evidence_rows"))
        assertEquals(130, json.getJSONObject("watchface_decision_trace").getInt("visible_line_rows"))
        assertEquals(130, json.getJSONObject("watchface_decision_trace").getInt("payload_drive_backed_rows"))
        assertEquals(0, json.getJSONObject("watchface_decision_trace").getInt("payload_expired_rows"))
        assertEquals(
            65,
            json.getJSONObject("watchface_decision_trace").getJSONObject("surfaces").getInt("dynamic_face")
        )
        assertEquals(
            65,
            json.getJSONObject("watchface_decision_trace").getJSONObject("surfaces").getInt("complication")
        )
        assertEquals(228, json.getJSONObject("agent_executor").getInt("authority_true"))
        assertEquals(228, json.getJSONObject("agent_executor").getInt("boss_true"))
        assertEquals(228, json.getJSONObject("agent_executor").getInt("employee_true"))
        assertEquals(
            228,
            json.getJSONObject("agent_executor")
                .getJSONObject("relationships")
                .getInt("boss_employee")
        )
        assertEquals(228, json.getJSONObject("agent_executor").getInt("allowed_autonomy_complete_rows"))
        assertEquals(228, json.getJSONObject("agent_executor").getInt("never_allowed_complete_rows"))
        assertEquals(228, json.getJSONObject("agent_executor").getInt("must_report_overlay_true"))
        assertEquals(228, json.getJSONObject("agent_executor").getInt("mic_contract_capturing_true"))
        assertEquals(228, json.getJSONObject("agent_executor").getInt("adaptive_battery_mic_always_on_true"))
        assertEquals(228, json.getJSONObject("agent_executor").getInt("adaptive_battery_interval_rows"))
        assertEquals(228, json.getJSONObject("agent_executor").getInt("physiology_confidence_positive_rows"))
        assertEquals(228, json.getJSONObject("agent_executor").getInt("physiology_fresh_signal_rows"))
        assertEquals(228, json.getJSONObject("agent_executor").getInt("physiology_component_score_rows"))
        assertEquals(228, json.getJSONObject("agent_executor").getInt("physiology_heart_rate_score_rows"))
        assertEquals(228, json.getJSONObject("agent_executor").getInt("physiology_hrv_score_rows"))
        assertEquals(228, json.getJSONObject("agent_executor").getInt("physiology_stress_model_score_rows"))
        assertEquals(
            3.0,
            json.getJSONObject("agent_executor")
                .getJSONObject("physiology_fresh_signal_count")
                .getDouble("average"),
            0.001
        )
        assertEquals(
            1.0,
            json.getJSONObject("agent_executor")
                .getJSONObject("physiology_heart_rate_baseline_maturity")
                .getDouble("average"),
            0.001
        )
        assertEquals(
            1.0,
            json.getJSONObject("agent_executor")
                .getJSONObject("physiology_hrv_baseline_maturity")
                .getDouble("average"),
            0.001
        )
        assertEquals(228, json.getJSONObject("agent_executor").getInt("movement_evidence_rows"))
        assertEquals(0, json.getJSONObject("agent_executor").getInt("operational_chatter_primary_rows"))
        assertEquals(
            228,
            json.getJSONObject("agent_executor")
                .getJSONObject("capability_watch_families")
                .getInt("Samsung")
        )
        assertEquals(33, json.getJSONObject("agent_update_bundle").getInt("rows"))
        assertEquals(33, json.getJSONObject("agent_update_bundle").getInt("authority_true"))
        assertEquals(33, json.getJSONObject("agent_update_bundle").getInt("standing_directive_rows"))
        assertTrue(
            json.getJSONObject("agent_update_bundle")
                .getJSONObject("standing_directive_feedback_keys")
                .has("directive-drive-control-plane-integrity")
        )
        assertTrue(
            json.getJSONObject("agent_update_bundle")
                .getJSONObject("standing_directive_required_signals")
                .has("accepted_hrv_or_capability_gap")
        )
        assertEquals("16h_mic_always_on", json.getJSONObject("battery_profile").getJSONObject("latest").getString("battery_profile_name"))
        assertTrue(json.getJSONObject("samsung").getBoolean("ibi_ready"))
        assertTrue(json.getJSONObject("samsung").getBoolean("heart_rate_tracker_started"))
        assertEquals(1, json.getJSONObject("samsung").getInt("heart_rate_tracker_started_rows"))
        assertEquals(1, json.getJSONObject("samsung").getInt("heart_rate_continuous_ibi_packet_rows"))
        assertEquals(
            65,
            json.getJSONObject("samsung")
                .getJSONObject("heart_rate_continuous_timestamp_modes")
                .getInt("epoch_ms")
        )
        assertEquals(
            65,
            json.getJSONObject("samsung")
                .getJSONObject("heart_rate_continuous_raw_timestamp")
                .getInt("count")
        )
        assertEquals(1, json.getJSONObject("hrv").getInt("accepted_rows"))
        assertEquals(1, json.getJSONObject("stress").getInt("hrv_component_rows"))
        assertEquals(1, json.getJSONObject("stress").getInt("hrv_scored_component_rows"))
        assertEquals(0, json.getJSONObject("samsung").getInt("heart_rate_tracker_disabled_by_policy_rows"))
    }

    @Test
    fun warLogAnalyzerWatch5PresetFailsHealthOnlySnapshotsWithoutRuntimeEvidence() {
        val micRows = (0..96).map { index ->
            soakMicStatusRow(
                timestampMs = index * 10 * 60 * 1000L + 1_000L,
                recording = true,
                audioRecordActive = true,
                micHardwareActive = true,
                micSilenced = false
            )
        }
        val batteryRows = (0..16).map { index ->
            soakRow(
                timestampMs = index * 60 * 60 * 1000L + 1_000L,
                batteryLevel = 100 - index * 5,
                recording = true,
                audioRecordActive = true,
                micHardwareActive = true,
                micSilenced = false
            ).apply {
                put("battery_average_drain_percent_per_hour", 5.0)
                if (index == 16) putWatch5SamsungBatteryPolicyDiagnostics()
            }
        }
        val healthOnlySnapshots = (0..64).map { index ->
            JSONObject().apply {
                val timestampMs = index * 15 * 60 * 1000L + 1_000L
                put("type", "health_snapshot")
                put("timestamp_ms", timestampMs)
                put("health_snapshot_reason", "periodic-status")
                put("health_snapshot_interval_ms", RecorderBatteryLifePolicy.STATUS_SNAPSHOT_INTERVAL_MS)
                put("heart_rate_available", true)
                put("heart_rate_bpm", 72.0)
                put("heart_rate_at_ms", timestampMs)
                put("heart_rate_source", "health_services_passive")
                put("heart_rate_sample_quality", "accepted")
                put("movement_active", false)
                put("drive_account_email", "watch-uploader@example.com")
                putCurrentBatteryProfile()
            }
        }
        val root = writeWarLogBundle(
            "watch5-health-only-snapshots",
            micRows + batteryRows + healthOnlySnapshots + watch5HrvStressEvidenceRows()
        )
        val run = runWarLogAnalyzer(root, "--json", "--watch5-16h-soak")

        assertEquals(run.output, 1, run.exitCode)
        val json = JSONObject(run.output)
        assertEquals(65, json.getJSONObject("dynamic").getInt("health_snapshot_rows"))
        assertEquals(0, json.getJSONObject("dynamic").getInt("health_snapshot_runtime_rows"))
        assertEquals(65, json.getJSONObject("dynamic").getInt("health_snapshot_drive_account_rows"))
        assertEquals(0, json.getJSONObject("dynamic").getInt("health_snapshot_samsung_stream_rows"))
        assertEquals(0, json.getJSONObject("dynamic").getInt("health_snapshot_samsung_stream_fresh_rows"))
        assertEquals(0, json.getJSONObject("dynamic").getInt("health_snapshot_startup_rows"))
        assertEquals(65, json.getJSONObject("dynamic").getInt("health_snapshot_periodic_rows"))
        assertTrue(
            json.getJSONArray("failures").join("\n")
                .contains("health snapshot runtime evidence incomplete: 0/65")
        )
        assertTrue(
            json.getJSONArray("failures").join("\n")
                .contains("recording-started health snapshot is missing")
        )
        assertTrue(
            json.getJSONArray("failures").join("\n")
                .contains("periodic health snapshot Samsung stream evidence incomplete: 0/65")
        )
    }

    @Test
    fun warLogAnalyzerWatch5PresetFailsRuntimeSnapshotsWithoutSamsungStreamEvidence() {
        val micRows = (0..96).map { index ->
            soakMicStatusRow(
                timestampMs = index * 10 * 60 * 1000L + 1_000L,
                recording = true,
                audioRecordActive = true,
                micHardwareActive = true,
                micSilenced = false
            )
        }
        val batteryRows = (0..16).map { index ->
            soakRow(
                timestampMs = index * 60 * 60 * 1000L + 1_000L,
                batteryLevel = 100 - index * 5,
                recording = true,
                audioRecordActive = true,
                micHardwareActive = true,
                micSilenced = false
            ).apply {
                put("battery_average_drain_percent_per_hour", 5.0)
                if (index == 16) putWatch5SamsungBatteryPolicyDiagnostics()
            }
        }
        val runtimeSnapshots = (0..64).map { index ->
            removeSamsungHeartRateContinuousEvidence(
                soakHealthSnapshotRow(index * 15 * 60 * 1000L + 1_000L)
            )
        }
        val root = writeWarLogBundle(
            "watch5-runtime-snapshots-without-samsung-stream",
            micRows + batteryRows + runtimeSnapshots + watch5HrvStressEvidenceRows()
        )
        val run = runWarLogAnalyzer(root, "--json", "--watch5-16h-soak")

        assertEquals(run.output, 1, run.exitCode)
        val json = JSONObject(run.output)
        assertEquals(65, json.getJSONObject("dynamic").getInt("health_snapshot_rows"))
        assertEquals(65, json.getJSONObject("dynamic").getInt("health_snapshot_runtime_rows"))
        assertEquals(65, json.getJSONObject("dynamic").getInt("health_snapshot_drive_account_rows"))
        assertEquals(0, json.getJSONObject("dynamic").getInt("health_snapshot_samsung_stream_rows"))
        assertEquals(0, json.getJSONObject("dynamic").getInt("health_snapshot_samsung_stream_fresh_rows"))
        assertEquals(0, json.getJSONObject("dynamic").getInt("health_snapshot_startup_rows"))
        assertEquals(65, json.getJSONObject("dynamic").getInt("health_snapshot_periodic_rows"))
        assertTrue(
            json.getJSONArray("failures").join("\n")
                .contains("recording-started health snapshot is missing")
        )
        assertTrue(
            json.getJSONArray("failures").join("\n")
                .contains("periodic health snapshot Samsung stream evidence incomplete: 0/65")
        )
    }

    @Test
    fun warLogAnalyzerFailsDriveManifestGateWithoutVerifiedUpload() {
        val root = writeWarLogBundle(
            "drive-manifest-unverified",
            listOf(
                JSONObject().apply {
                    put("type", "drive_manifest")
                    put("timestamp_ms", 1_000L)
                    put("drive_manifest_operation", "health_upload")
                    put("drive_manifest_status", "failed")
                    put("drive_manifest_success", false)
                    put("drive_manifest_verified", false)
                    put("drive_manifest_kind", "HealthBatch")
                    put("drive_manifest_action", "Upload")
                    put("drive_manifest_reason", "timeout")
                    put("drive_manifest_error_kind", "timeout")
                }
            )
        )
        val run = runWarLogAnalyzer(
            root,
            "--json",
            "--require-drive-manifest-evidence",
            "--require-drive-manifest-clean"
        )

        assertEquals(run.output, 1, run.exitCode)
        val json = JSONObject(run.output)
        assertEquals(1, json.getJSONObject("drive").getInt("manifest_rows"))
        assertEquals(0, json.getJSONObject("drive").getInt("manifest_verified_true"))
        assertEquals(1, json.getJSONObject("drive").getInt("manifest_success_false"))
        val failures = json.getJSONArray("failures").join("\n")
        assertTrue(failures.contains("Drive manifest verified operation evidence is missing"))
        assertTrue(failures.contains("Drive manifest contains failed operations: 1"))
        assertTrue(failures.contains("Drive manifest contains unverified operations: 1"))
    }

    @Test
    fun warLogAnalyzerFailsOverlayAuditGateWhenNonDirectDynamicFaceHasNoDedicatedAuditRow() {
        val root = writeWarLogBundle(
            "agent-overlay-audit-missing",
            listOf(
                JSONObject().apply {
                    put("type", "dynamic_face")
                    put("timestamp_ms", 1_000L)
                    put("agent_executor_schema_version", 1)
                    put("agent_is_decision_authority", true)
                    put("agent_decision_authority", "Agent")
                    put("watch_executor_role", "JustInTimeOverlay")
                    put("agent_execution_outcome", "ApplyLocalOverlay")
                    put("agent_execution_reason", "live_cycling_zone_overlay")
                }
            )
        )
        val run = runWarLogAnalyzer(
            root,
            "--json",
            "--require-agent-overlay-audit"
        )

        assertEquals(run.output, 1, run.exitCode)
        val json = JSONObject(run.output)
        val overlay = json.getJSONObject("agent_overlay_audit")
        assertEquals(0, overlay.getInt("rows"))
        assertEquals(1, overlay.getInt("dynamic_face_non_direct_rows"))
        assertTrue(
            json.getJSONArray("failures").join("\n")
                .contains("Agent overlay audit evidence is missing for non-direct watch execution")
        )
    }

    @Test
    fun warLogAnalyzerFailsAgentUpdateBundleGateWhenCadenceIsMissing() {
        val root = writeWarLogBundle(
            "agent-update-bundle-missing",
            listOf(
                soakRow(
                    timestampMs = 1_000L,
                    batteryLevel = 100,
                    recording = true,
                    audioRecordActive = true,
                    micHardwareActive = true,
                    micSilenced = false
                ),
                soakRow(
                    timestampMs = 16 * 60 * 60 * 1000L + 1_000L,
                    batteryLevel = 4,
                    recording = true,
                    audioRecordActive = true,
                    micHardwareActive = true,
                    micSilenced = false
                )
            )
        )
        val run = runWarLogAnalyzer(
            root,
            "--json",
            "--require-agent-update-bundle"
        )

        assertEquals(run.output, 1, run.exitCode)
        val json = JSONObject(run.output)
        assertEquals(0, json.getJSONObject("agent_update_bundle").getInt("rows"))
        assertTrue(
            json.getJSONArray("failures").join("\n")
                .contains("Agent update bundle cadence incomplete: 0/31")
        )
    }

    @Test
    fun warLogAnalyzerFailsExecutorPolicyEvidenceGatesWhenFieldsArePartial() {
        val root = writeWarLogBundle(
            "agent-executor-policy-fields-partial",
            listOf(
                JSONObject().apply {
                    put("type", "dynamic_face")
                    put("timestamp_ms", 1_000L)
                    put("agent_executor_schema_version", 1)
                    put("agent_is_decision_authority", true)
                    put("agent_decision_authority", "Agent")
                    put("watch_executor_role", "DirectAgentExecutor")
                    put("agent_execution_outcome", "ExecuteAgent")
                    put("mic_contract_state", "RecorderStopped")
                    put("mic_contract_capturing", false)
                    put("adaptive_battery_pressure", "Normal")
                    put("adaptive_battery_mic_always_on", false)
                    put("movement_mode", "Still")
                }
            )
        )
        val run = runWarLogAnalyzer(
            root,
            "--json",
            "--require-mic-contract-executor-evidence",
            "--require-adaptive-battery-executor-evidence",
            "--require-capability-profile-executor-evidence",
            "--require-physiology-executor-evidence",
            "--require-movement-mode-executor-evidence"
        )

        assertEquals(run.output, 1, run.exitCode)
        val failures = JSONObject(run.output).getJSONArray("failures").join("\n")
        assertTrue(failures.contains("mic contract never proves active capture"))
        assertTrue(failures.contains("adaptive battery evidence never preserves always-on mic"))
        assertTrue(failures.contains("adaptive battery evidence disables mic"))
        assertTrue(failures.contains("adaptive battery cadence interval evidence is missing"))
        assertTrue(failures.contains("capability profile executor evidence is incomplete"))
        assertTrue(failures.contains("personal physiology executor evidence is missing"))
        assertTrue(failures.contains("movement mode source evidence is missing"))
    }

    @Test
    fun warLogAnalyzerFailsPhysiologyGateWhenGradedFieldsAreMissing() {
        val root = writeWarLogBundle(
            "agent-executor-physiology-graded-fields-missing",
            listOf(
                JSONObject().apply {
                    put("type", "dynamic_face")
                    put("timestamp_ms", 1_000L)
                    put("agent_executor_schema_version", 1)
                    put("physiology_state", "Recovered")
                    put("physiology_confidence", 0.8)
                    put("physiology_evidence", JSONArray().put("hr=72").put("rmssd=42"))
                }
            )
        )
        val run = runWarLogAnalyzer(
            root,
            "--json",
            "--require-physiology-executor-evidence"
        )

        assertEquals(run.output, 1, run.exitCode)
        val failures = JSONObject(run.output).getJSONArray("failures").join("\n")
        assertTrue(failures.contains("personal physiology fresh signal evidence is missing"))
        assertTrue(failures.contains("personal physiology component score evidence is missing"))
        assertTrue(failures.contains("personal physiology baseline maturity evidence is missing"))
    }

    @Test
    fun warLogAnalyzerFailsAgentExecutorGateWhenBroadRowsAreMissing() {
        val root = writeWarLogBundle(
            "agent-executor-dynamic-only",
            listOf(soakDynamicFaceRow(1_000L))
        )
        val run = runWarLogAnalyzer(
            root,
            "--json",
            "--require-agent-executor-evidence",
            "--require-agent-executor-health-snapshot",
            "--require-agent-executor-dynamic-face",
            "--require-agent-executor-complication"
        )

        assertEquals(run.output, 1, run.exitCode)
        val json = JSONObject(run.output)
        assertEquals(1, json.getJSONObject("agent_executor").getInt("rows"))
        assertEquals(1, json.getJSONObject("agent_executor").getInt("dynamic_face_rows"))
        assertEquals(0, json.getJSONObject("agent_executor").getInt("health_snapshot_rows"))
        assertEquals(0, json.getJSONObject("agent_executor").getInt("complication_insight_rows"))
        val failures = json.getJSONArray("failures").join("\n")
        assertTrue(failures.contains("Agent executor health_snapshot evidence is missing"))
        assertTrue(failures.contains("Agent executor complication_insight evidence is missing"))
        assertFalse(failures.contains("Agent executor dynamic_face evidence is missing"))
    }

    @Test
    fun warLogAnalyzerFailsAgentExecutorGateWhenBossEmployeeContractIsMissing() {
        val root = writeWarLogBundle(
            "agent-executor-contract-missing",
            listOf(
                JSONObject().apply {
                    put("type", "dynamic_face")
                    put("timestamp_ms", 1_000L)
                    put("agent_executor_schema_version", 1)
                    put("agent_is_decision_authority", true)
                    put("agent_decision_authority", "Agent")
                    put("watch_executor_role", "DirectAgentExecutor")
                    put("agent_execution_outcome", "ExecuteAgent")
                }
            )
        )
        val run = runWarLogAnalyzer(
            root,
            "--json",
            "--require-agent-executor-evidence"
        )

        assertEquals(run.output, 1, run.exitCode)
        val json = JSONObject(run.output)
        assertEquals(1, json.getJSONObject("agent_executor").getInt("rows"))
        assertEquals(0, json.getJSONObject("agent_executor").getInt("boss_true"))
        assertTrue(
            json.getJSONArray("failures").join("\n")
                .contains("Agent boss/watch employee contract evidence is missing")
        )
    }

    @Test
    fun warLogAnalyzerFailsAgentExecutorGateWhenOperationalChatterIsPrimaryContent() {
        val root = writeWarLogBundle(
            "agent-operational-primary-content",
            listOf(
                soakDynamicFaceRow(1_000L).apply {
                    put("dynamic_face_mode", "recording_upload_warning")
                    put("dynamic_face_large_text", "REC")
                    put("dynamic_face_visible_lines", JSONArray().put("REC").put("27 local").put("0 up"))
                },
                soakComplicationInsightRow(2_000L).apply {
                    put("complication_mode", "health_upload_warning")
                    put("complication_title", "Health backlog")
                    put("complication_short_text", "HLTH")
                    put("complication_detail_text", "Health upload stuck\n3 pending batches")
                    put(
                        "complication_visible_lines",
                        JSONArray().put("Health backlog").put("Health upload stuck").put("3 pending batches")
                    )
                }
            )
        )
        val run = runWarLogAnalyzer(
            root,
            "--json",
            "--require-agent-executor-evidence"
        )

        assertEquals(run.output, 1, run.exitCode)
        val json = JSONObject(run.output)
        val executor = json.getJSONObject("agent_executor")
        assertEquals(2, executor.getInt("operational_chatter_primary_rows"))
        assertEquals(2, executor.getInt("operational_chatter_primary_mode_rows"))
        assertEquals(2, executor.getInt("operational_chatter_primary_text_rows"))
        assertEquals(
            1,
            executor.getJSONObject("operational_chatter_primary_modes")
                .getInt("dynamic_face_mode:recording_upload_warning")
        )
        assertEquals(
            1,
            executor.getJSONObject("operational_chatter_primary_modes")
                .getInt("complication_mode:health_upload_warning")
        )
        assertTrue(
            json.getJSONArray("failures").join("\n")
                .contains("watchface showed operational chatter as primary content: 2")
        )
    }

    @Test
    fun warLogAnalyzerWatch5PresetFailsRuntimeSnapshotsWithStaleSamsungStreamEvidence() {
        val micRows = (0..96).map { index ->
            soakMicStatusRow(
                timestampMs = index * 10 * 60 * 1000L + 1_000L,
                recording = true,
                audioRecordActive = true,
                micHardwareActive = true,
                micSilenced = false
            )
        }
        val batteryRows = (0..16).map { index ->
            soakRow(
                timestampMs = index * 60 * 60 * 1000L + 1_000L,
                batteryLevel = 100 - index * 5,
                recording = true,
                audioRecordActive = true,
                micHardwareActive = true,
                micSilenced = false
            ).apply {
                put("battery_average_drain_percent_per_hour", 5.0)
                if (index == 16) putWatch5SamsungBatteryPolicyDiagnostics()
            }
        }
        val staleStreamSnapshots = (0..64).map { index ->
            val timestampMs = index * 15 * 60 * 1000L + 1_000L
            soakHealthSnapshotRow(timestampMs).apply {
                put(
                    "samsung_heart_rate_continuous_at_ms",
                    timestampMs - HealthRuntimeRecoveryPolicy.SAMSUNG_CONTINUOUS_STREAM_STALE_MS - 1_000L
                )
            }
        }
        val root = writeWarLogBundle(
            "watch5-runtime-snapshots-with-stale-samsung-stream",
            micRows + batteryRows + staleStreamSnapshots + watch5HrvStressEvidenceRows()
        )
        val run = runWarLogAnalyzer(root, "--json", "--watch5-16h-soak")

        assertEquals(run.output, 1, run.exitCode)
        val json = JSONObject(run.output)
        assertEquals(65, json.getJSONObject("dynamic").getInt("health_snapshot_rows"))
        assertEquals(65, json.getJSONObject("dynamic").getInt("health_snapshot_runtime_rows"))
        assertEquals(65, json.getJSONObject("dynamic").getInt("health_snapshot_drive_account_rows"))
        assertEquals(65, json.getJSONObject("dynamic").getInt("health_snapshot_samsung_stream_rows"))
        assertEquals(0, json.getJSONObject("dynamic").getInt("health_snapshot_samsung_stream_fresh_rows"))
        assertEquals(0, json.getJSONObject("dynamic").getInt("health_snapshot_startup_rows"))
        assertEquals(65, json.getJSONObject("dynamic").getInt("health_snapshot_periodic_rows"))
        assertFalse(
            json.getJSONArray("failures").join("\n")
                .contains("periodic health snapshot Samsung stream evidence incomplete")
        )
        assertTrue(
            json.getJSONArray("failures").join("\n")
                .contains("recording-started health snapshot is missing")
        )
        assertTrue(
            json.getJSONArray("failures").join("\n")
                .contains("periodic health snapshot Samsung stream freshness incomplete: 0/65")
        )
    }

    @Test
    fun warLogAnalyzerAcceptsDocumentedWatch5PostSoakCommandWithPriorityLearning() {
        val micRows = (0..96).map { index ->
            soakMicStatusRow(
                timestampMs = index * 10 * 60 * 1000L + 1_000L,
                recording = true,
                audioRecordActive = true,
                micHardwareActive = true,
                micSilenced = false
            ).apply {
                when (index) {
                    89 -> putPriorityFeedback(
                        signature = "sig-watch5-root-selected",
                        events = JSONArray()
                            .put(
                                priorityFeedbackEvent(
                                    target = "root",
                                    feedbackKey = "watch5-root-selected-drive",
                                    outcome = "selected_drive",
                                    reason = "selected_drive",
                                    signature = "sig-watch5-root-selected",
                                    effectivePriority = 80,
                                    basePriority = 80,
                                    mode = "agent_drive",
                                    selected = true,
                                    priorityReason = "Agent selected the Drive center."
                                )
                            )
                    )

                    90 -> putPriorityFeedback(
                        signature = "sig-watch5-mic-safety",
                        events = JSONArray()
                            .put(
                                priorityFeedbackEvent(
                                    target = "dynamic_context",
                                    feedbackKey = "watch5-mic-preempt-priority-100",
                                    outcome = "preempted",
                                    reason = "preempted_by_mic_rearm_required",
                                    signature = "sig-watch5-mic-safety",
                                    effectivePriority = 100,
                                    basePriority = 100,
                                    mode = "commute",
                                    candidate = true,
                                    priorityReason = "Field smoke: mic safety holds the face.",
                                    priorityMargin = 0,
                                    competingMode = "mic_rearm_required",
                                    competingPriority = 100,
	                                    competingPrioritySource = "safety",
	                                    competingProtected = true
	                                )
	                            )
	                            .put(
	                                priorityFeedbackEvent(
	                                    target = "root",
	                                    feedbackKey = "watch5-root-mic-preempt-priority-100",
	                                    outcome = "preempted",
	                                    reason = "preempted_by_mic_rearm_required",
	                                    signature = "sig-watch5-mic-safety",
	                                    effectivePriority = 100,
	                                    basePriority = 100,
	                                    mode = "agent_drive",
	                                    candidate = true,
	                                    priorityReason = "Field smoke: mic safety holds root Drive copy.",
	                                    priorityMargin = 0,
	                                    competingMode = "mic_rearm_required",
	                                    competingPriority = 100,
	                                    competingPrioritySource = "safety",
	                                    competingProtected = true
	                                )
	                            )
	                    )

                    91 -> putPriorityFeedback(
                        signature = "sig-watch5-dynamic-tie",
                        events = JSONArray()
                            .put(
                                priorityFeedbackEvent(
                                    target = "root",
                                    feedbackKey = "urgent-weather-tie-root",
                                    outcome = "not_evaluated",
                                    reason = "selection_not_evaluated",
                                    signature = "sig-watch5-dynamic-tie",
                                    effectivePriority = 90,
                                    basePriority = 90,
                                    mode = "root",
                                    priorityReason = "Field tie smoke: Agent stays selected at equal priority."
                                )
                            )
                            .put(
                                priorityFeedbackEvent(
                                    target = "dynamic_context",
                                    feedbackKey = "urgent-weather-tie",
                                    outcome = "lost_to_local",
                                    reason = "lost_to_local_heart_rate_high",
                                    signature = "sig-watch5-dynamic-tie",
                                    effectivePriority = 90,
                                    basePriority = 90,
                                    mode = "weather",
                                    candidate = true,
                                    priorityReason = "Field tie smoke: Agent stays selected at equal priority.",
                                    priorityMargin = 0,
                                    competingMode = "heart_rate_high",
                                    competingPriority = 90,
                                    competingPrioritySource = "local",
                                    competingProtected = false
                                )
                            )
                    )

                    92 -> putPriorityFeedback(
                        signature = "sig-watch5-root-tie",
                        events = JSONArray()
                            .put(
                                priorityFeedbackEvent(
                                    target = "root",
                                    feedbackKey = "urgent-root-tie",
                                    outcome = "preempted_by_local",
                                    reason = "preempted_by_local_heart_rate_high",
                                    signature = "sig-watch5-root-tie",
                                    effectivePriority = 90,
                                    basePriority = 90,
                                    mode = "agent_drive",
                                    priorityReason = "Field tie smoke: root Drive copy stays selected over HR 110.",
                                    priorityMargin = 0,
                                    competingMode = "heart_rate_high",
                                    competingPriority = 90,
                                    competingPrioritySource = "local",
                                    competingProtected = false
                                )
                            )
                    )

                    93 -> putPriorityFeedback(
                        signature = "sig-watch5-protected",
                        events = JSONArray()
                            .put(
                                priorityFeedbackEvent(
                                    target = "root",
                                    feedbackKey = "watch5-priority-smoke-root-protected",
                                    outcome = "not_evaluated",
                                    reason = "selection_not_evaluated",
                                    signature = "sig-watch5-protected",
                                    effectivePriority = 100,
                                    basePriority = 100,
                                    mode = "root",
                                    priorityReason = "Field smoke: Agent owns the face over stress-only context."
                                )
                            )
                            .put(
                                priorityFeedbackEvent(
                                    target = "dynamic_context",
                                    feedbackKey = "watch5-priority-smoke-dynamic-protected",
                                    outcome = "selected",
                                    reason = "selected",
                                    signature = "sig-watch5-protected",
                                    effectivePriority = 100,
                                    basePriority = 100,
                                    mode = "priority_smoke",
                                    candidate = true,
                                    priorityReason = "Field smoke: Agent owns the face over stress-only context.",
                                    priorityMargin = -17,
                                    competingMode = "stress_mixed_hrv_high",
                                    competingPriority = 83,
                                    competingPrioritySource = "local",
                                    competingProtected = false
                                )
                            )
                    )

                    94 -> putPriorityFeedback(
                        signature = "sig-watch5-selected",
                        events = JSONArray()
                            .put(
                                priorityFeedbackEvent(
                                    target = "root",
                                    feedbackKey = "watch5-priority-smoke-root-selected",
                                    outcome = "not_evaluated",
                                    reason = "selection_not_evaluated",
                                    signature = "sig-watch5-selected",
                                    effectivePriority = 80,
                                    basePriority = 80,
                                    mode = "root",
                                    priorityReason = "Field smoke: beat mild HR 101 and keep Agent selected over HR 110."
                                )
                            )
                            .put(
                                priorityFeedbackEvent(
                                    target = "dynamic_context",
                                    feedbackKey = "watch5-priority-smoke-dynamic-selected",
                                    outcome = "selected",
                                    reason = "selected",
                                    signature = "sig-watch5-selected",
                                    effectivePriority = 80,
                                    basePriority = 80,
                                    mode = "priority_smoke",
                                    selected = true,
                                    candidate = true,
                                    priorityReason = "Field smoke: beat mild HR 101 and keep Agent selected over HR 110.",
                                    priorityMargin = -16,
                                    competingMode = "heart_rate_attention",
                                    competingPriority = 64,
                                    competingPrioritySource = "local",
                                    competingProtected = false
                                )
                            )
                    )

                    95 -> putPriorityFeedback(
                        signature = "sig-watch5-lost",
                        events = JSONArray()
                            .put(
                                priorityFeedbackEvent(
                                    target = "root",
                                    feedbackKey = "watch5-priority-smoke-root-lost",
                                    outcome = "not_evaluated",
                                    reason = "selection_not_evaluated",
                                    signature = "sig-watch5-lost",
                                    effectivePriority = 80,
                                    basePriority = 80,
                                    mode = "root",
                                    priorityReason = "Field smoke: beat mild HR 101 and keep Agent selected over HR 110."
                                )
                            )
                            .put(
                                priorityFeedbackEvent(
                                    target = "dynamic_context",
                                    feedbackKey = "watch5-priority-smoke-dynamic-lost",
                                    outcome = "lost_to_local",
                                    reason = "lost_to_local_heart_rate_high",
                                    signature = "sig-watch5-lost",
                                    effectivePriority = 80,
                                    basePriority = 80,
                                    mode = "priority_smoke",
                                    candidate = true,
                                    priorityReason = "Field smoke: beat mild HR 101 and keep Agent selected over HR 110.",
                                    priorityMargin = 10,
                                    competingMode = "heart_rate_high",
                                    competingPriority = 90,
                                    competingPrioritySource = "local",
                                    competingProtected = false
                                )
                            )
                    )
                }
            }
        }
        val batteryRows = (0..16).map { index ->
            soakRow(
                timestampMs = index * 60 * 60 * 1000L + 1_000L,
                batteryLevel = 100 - index * 5,
                recording = true,
                audioRecordActive = true,
                micHardwareActive = true,
                micSilenced = false
            ).apply {
                put("battery_average_drain_percent_per_hour", 5.0)
                if (index == 16) putWatch5SamsungBatteryPolicyDiagnostics()
            }
        }
        val root = writeWarLogBundle(
            "documented-16h-watch5-priority-learning",
            micRows + batteryRows +
                (0..64).map { index ->
                    soakHealthSnapshotRow(index * 15 * 60 * 1000L + 1_000L).apply {
                        if (index == 0) {
                            put("health_snapshot_reason", "recording-started")
                            removeSamsungHeartRateContinuousEvidence(this)
                        }
                    }
                } +
                watch5HrvStressEvidenceRows() +
                (0..64).map { index -> soakDynamicFaceRow(index * 15 * 60 * 1000L + 1_000L) } +
                (0..64).map { index -> soakComplicationInsightRow(index * 15 * 60 * 1000L + 1_000L) } +
                (0..32).map { index -> soakAgentUpdateBundleRow(index * 30 * 60 * 1000L + 1_000L) } +
                listOf(soakDriveManifestRow(16 * 60 * 60 * 1000L + 1_000L))
        )
        val run = runWarLogAnalyzer(
            root,
            "--json",
            "--preset",
            "watch5-pro-16h-soak",
            "--preset",
            "priority-learning"
        )

        assertEquals(run.output, 0, run.exitCode)
        val json = JSONObject(run.output)
        assertEquals(16.0, json.getDouble("duration_hours"), 0.001)
        assertEquals(21.625, json.getDouble("event_rate_per_hour_exact"), 0.0001)
        assertEquals(17, json.getJSONObject("battery").getInt("rows"))
        assertEquals(5.0, json.getJSONObject("battery").getDouble("observed_drain_percent_per_hour"), 0.001)
        assertEquals(18.0, json.getJSONObject("battery").getDouble("projected_runtime_hours"), 0.001)
        assertTrue(json.getJSONObject("battery").getBoolean("meets_16h_target"))
        assertTrue(json.getJSONObject("mic").getBoolean("healthy"))
        assertEquals(65, json.getJSONObject("dynamic").getInt("health_snapshot_rows"))
        assertEquals(65, json.getJSONObject("dynamic").getInt("health_snapshot_runtime_rows"))
        assertEquals(65, json.getJSONObject("dynamic").getInt("health_snapshot_drive_account_rows"))
        assertEquals(1, json.getJSONObject("dynamic").getInt("health_snapshot_startup_rows"))
        assertEquals(64, json.getJSONObject("dynamic").getInt("health_snapshot_periodic_rows"))
        assertTrue(json.getJSONObject("mic").getBoolean("continuous"))
        assertEquals(10 * 60 * 1000L, json.getJSONObject("mic").getLong("max_evidence_gap_ms"))
        assertEquals(64, json.getJSONObject("dynamic").getInt("health_snapshot_samsung_stream_rows"))
        assertEquals(64, json.getJSONObject("dynamic").getInt("health_snapshot_samsung_stream_fresh_rows"))
        assertEquals(64, json.getJSONObject("dynamic").getInt("health_snapshot_periodic_samsung_stream_rows"))
        assertEquals(64, json.getJSONObject("dynamic").getInt("health_snapshot_periodic_samsung_stream_fresh_rows"))
        assertEquals(1.0625, json.getJSONObject("event_rates_per_hour").getDouble("battery_runtime"), 0.0001)
        assertEquals(4.0625, json.getJSONObject("event_rates_per_hour").getDouble("dynamic_face"), 0.0001)
        assertEquals(4.0625, json.getJSONObject("event_rates_per_hour").getDouble("complication_insight"), 0.0001)
        assertEquals(2.0625, json.getJSONObject("event_rates_per_hour").getDouble("agent_update_bundle"), 0.0001)
        assertEquals(0.0625, json.getJSONObject("event_rates_per_hour").getDouble("drive_manifest"), 0.0001)
        assertEquals(0.0, json.getJSONObject("event_rates_per_hour").optDouble("daily_metric", 0.0), 0.001)
        assertEquals(1, json.getJSONObject("drive").getInt("manifest_verified_true"))
        assertEquals(228, json.getJSONObject("agent_executor").getInt("rows"))
        assertEquals(65, json.getJSONObject("agent_executor").getInt("health_snapshot_rows"))
        assertEquals(65, json.getJSONObject("agent_executor").getInt("dynamic_face_rows"))
        assertEquals(65, json.getJSONObject("agent_executor").getInt("complication_insight_rows"))
        assertEquals(130, json.getJSONObject("watchface_decision_trace").getInt("rows"))
        assertEquals(130, json.getJSONObject("watchface_decision_trace").getInt("authority_true"))
        assertEquals(228, json.getJSONObject("agent_executor").getInt("mic_contract_capturing_true"))
        assertEquals(228, json.getJSONObject("agent_executor").getInt("adaptive_battery_interval_rows"))
        assertEquals(228, json.getJSONObject("agent_executor").getInt("physiology_evidence_rows"))
        assertEquals(228, json.getJSONObject("agent_executor").getInt("physiology_fresh_signal_rows"))
        assertEquals(228, json.getJSONObject("agent_executor").getInt("physiology_component_score_rows"))
        assertEquals(0, json.getJSONObject("agent_executor").getInt("operational_chatter_primary_rows"))
        assertEquals(33, json.getJSONObject("agent_update_bundle").getInt("rows"))
        assertEquals(33, json.getJSONObject("agent_update_bundle").getInt("standing_directive_rows"))
        assertTrue(
            json.getJSONObject("agent_update_bundle")
                .getJSONObject("standing_directive_names")
                .has("battery_16h")
        )
        assertTrue(
            json.getJSONObject("agent_update_bundle")
                .getJSONObject("standing_directive_required_signals")
                .has("trusted_cycling_context")
        )
        assertEquals(
            "16h_mic_always_on",
            json.getJSONObject("battery_profile").getJSONObject("latest").getString("battery_profile_name")
        )
        assertTrue(json.getJSONObject("samsung").getBoolean("ibi_ready"))
        assertTrue(json.getJSONObject("samsung").getBoolean("heart_rate_tracker_started"))
        assertEquals(1, json.getJSONObject("samsung").getInt("heart_rate_tracker_started_rows"))
        assertEquals(1, json.getJSONObject("samsung").getInt("heart_rate_continuous_ibi_packet_rows"))
        assertEquals(1, json.getJSONObject("hrv").getInt("accepted_rows"))
        assertEquals(1, json.getJSONObject("stress").getInt("hrv_component_rows"))
        assertEquals(1, json.getJSONObject("stress").getInt("hrv_scored_component_rows"))
        assertEquals(0, json.getJSONObject("samsung").getInt("heart_rate_tracker_disabled_by_policy_rows"))

        val feedback = json.getJSONObject("priority_feedback")
        assertEquals(7, feedback.getInt("rows"))
        assertEquals(12, feedback.getInt("events"))
        assertEquals(12, feedback.getInt("events_with_priority_freshness"))
        assertEquals(12, feedback.getInt("events_with_priority_decay"))
        assertEquals(0, feedback.getInt("events_with_requested_freshness"))
        assertEquals(12, feedback.getInt("events_with_decision_signature"))
        assertEquals(12, feedback.getInt("events_with_decision_signature_version"))
        assertEquals(12, feedback.getInt("events_with_embedded_decision_signature"))
        assertEquals(12, feedback.getInt("events_with_embedded_decision_signature_version"))
        assertEquals(12, feedback.getInt("keys"))
        assertEquals(12, feedback.getInt("feedback_key_summary_count"))
        assertEquals(7, feedback.getJSONObject("schema_versions").getInt("1"))
        assertEquals(12, feedback.getJSONObject("decision_signature_versions").getInt("1"))
        assertEquals(12, feedback.getJSONObject("embedded_decision_signature_versions").getInt("1"))
        assertEquals(12, feedback.getJSONObject("priority_fresh_for_ms").getInt("count"))
        assertEquals(12, feedback.getJSONObject("priority_decay_per_hour").getInt("count"))
        assertEquals(600_000.0, feedback.getJSONObject("priority_fresh_for_ms").getDouble("average"), 0.001)
        assertEquals(1, feedback.getJSONObject("target_outcomes").getInt("root:selected_drive"))
        assertEquals(2, feedback.getJSONObject("target_outcomes").getInt("dynamic_context:selected"))
        assertEquals(2, feedback.getJSONObject("target_outcomes").getInt("dynamic_context:lost_to_local"))
        assertEquals(1, feedback.getJSONObject("target_outcomes").getInt("dynamic_context:preempted"))
        assertEquals(1, feedback.getJSONObject("target_outcomes").getInt("root:preempted"))
        assertEquals(1, feedback.getJSONObject("target_outcomes").getInt("root:preempted_by_local"))
        assertEquals(2, feedback.getInt("competing_protected_events"))
        assertEquals(5, feedback.getInt("competing_unprotected_events"))
        assertEquals(3, feedback.getJSONObject("competing_modes").getInt("heart_rate_high"))
        assertEquals(1, feedback.getJSONObject("competing_modes").getInt("stress_mixed_hrv_high"))
        assertEquals(2, feedback.getJSONObject("competing_modes").getInt("mic_rearm_required"))
        assertEquals(5, feedback.getJSONObject("competing_priority_sources").getInt("local"))
        assertEquals(2, feedback.getJSONObject("competing_priority_sources").getInt("safety"))
        assertEquals(
            1,
            feedback.getJSONObject("keyed_event_patterns").getInt(
                "dynamic_context:lost_to_local:lost_to_local_heart_rate_high:" +
                    "heart_rate_high:10:watch5-priority-smoke-dynamic-lost"
            )
        )
        assertEquals(
            1,
            feedback.getJSONObject("keyed_event_patterns").getInt(
                "dynamic_context:lost_to_local:lost_to_local_heart_rate_high:" +
                    "heart_rate_high:0:urgent-weather-tie"
            )
        )
        assertEquals(
            1,
            feedback.getJSONObject("keyed_event_patterns").getInt(
                "root:preempted_by_local:preempted_by_local_heart_rate_high:" +
                    "heart_rate_high:0:urgent-root-tie"
            )
        )
        assertEquals(
            1,
            feedback.getJSONObject("keyed_event_patterns").getInt(
                "dynamic_context:selected:selected:" +
                    "stress_mixed_hrv_high:-17:watch5-priority-smoke-dynamic-protected"
            )
        )
        assertEquals(
            1,
            feedback.getJSONObject("keyed_event_patterns").getInt(
                "dynamic_context:preempted:preempted_by_mic_rearm_required:" +
                    "mic_rearm_required:0:watch5-mic-preempt-priority-100"
            )
        )
        assertEquals(
            1,
            feedback.getJSONObject("keyed_event_patterns").getInt(
                "root:preempted:preempted_by_mic_rearm_required:" +
                    "mic_rearm_required:0:watch5-root-mic-preempt-priority-100"
            )
        )
        val feedbackSummaries = feedback.getJSONArray("feedback_key_summaries")
        val rootSelectedSummary = feedbackSummary(feedbackSummaries, "watch5-root-selected-drive")
        assertEquals(1, rootSelectedSummary.getInt("selected_events"))
        assertEquals(1, rootSelectedSummary.getJSONObject("target_outcomes").getInt("root:selected_drive"))
        assertEquals(80.0, rootSelectedSummary.getJSONObject("effective_priority").getDouble("average"), 0.001)
        assertEquals(
            "sig-watch5-root-selected",
            rootSelectedSummary.getJSONObject("latest_event").getString("decision_signature")
        )
    }

    @Test
    fun warLogAnalyzerWatch5PresetFailsShortSoaksEvenWhenOtherSignalsPass() {
        val shortMicRows = (0..12).map { index ->
            soakMicStatusRow(
                timestampMs = index * 10 * 60 * 1000L + 1_000L,
                recording = true,
                audioRecordActive = true,
                micHardwareActive = true,
                micSilenced = false
            )
        }
        val shortBatteryRows = (0..2).map { index ->
            soakRow(
                timestampMs = index * 60 * 60 * 1000L + 1_000L,
                batteryLevel = 100 - index * 5,
                recording = true,
                audioRecordActive = true,
                micHardwareActive = true,
                micSilenced = false
            ).apply {
                put("battery_average_drain_percent_per_hour", 5.0)
                if (index == 2) {
                    put("samsung_health_sensor_sdk_available", true)
                    put("samsung_health_platform_connected", true)
                    put("samsung_heart_rate_ibi_supported", true)
                    put("samsung_heart_rate_tracker_started", true)
                    put("samsung_health_sensor_tracker_types", JSONArray().put("HEART_RATE_CONTINUOUS"))
                    put("samsung_health_sensor_started_tracker_types", JSONArray().put("HEART_RATE_CONTINUOUS"))
                    put("samsung_health_sensor_tracker_start_errors", JSONArray())
                }
            }
        }
        val shortRows = shortMicRows + shortBatteryRows
        val root = writeWarLogBundle("short-watch5-soak-preset", shortRows)
        val run = runWarLogAnalyzer(root, "--json", "--preset", "watch5-pro-16h-soak")

        assertEquals(run.output, 1, run.exitCode)
        val json = JSONObject(run.output)
        assertTrue(json.getJSONObject("battery").getBoolean("meets_16h_target"))
        assertTrue(json.getJSONObject("mic").getBoolean("healthy"))
        assertTrue(
            json.getJSONArray("failures").join("\n").contains("duration below required soak window")
        )
        assertTrue(json.getJSONArray("failures").join("\n").contains("< 16.0h"))
    }

    @Test
    fun wffBottomLineKeepsHeartRateBatteryAndStressFromColliding() {
        val watchface = File("../watchface/src/main/res/raw/watchface.xml").readText()
        val heartRateSlot = watchface.extractXmlBounds("""<ComplicationSlot\s+([^>]*name="ClawHarkHeartRate"[^>]*)>""")
        val stressSlot = watchface.extractXmlBounds("""<ComplicationSlot\s+([^>]*name="ClawHarkStress"[^>]*)>""")
        val battery = watchface.extractXmlBounds("""<PartText\s+([^>]*name="Battery"[^>]*)>""")
        val centerSlot = watchface.extractXmlBounds("""<ComplicationSlot\s+([^>]*name="ClawHarkStatus"[^>]*)>""")
        val hrBatteryGap = battery.x - (heartRateSlot.x + heartRateSlot.width)
        val batteryStressGap = stressSlot.x - (battery.x + battery.width)

        // One small line at the very bottom: heart rate, battery, stress. Heart rate and
        // stress vanish when health sensing is off; the text block owns everything above.
        assertTrue("Expected at least 4px gap between HR and battery labels, got $hrBatteryGap", hrBatteryGap >= 4)
        assertTrue("Expected at least 4px gap between battery and stress labels, got $batteryStressGap", batteryStressGap >= 4)
        assertTrue("Battery should sit between HR and stress", heartRateSlot.x < battery.x && battery.x < stressSlot.x)
        listOf(heartRateSlot.y, stressSlot.y, battery.y).forEach {
            assertTrue("Bottom line must start below the text block", it >= centerSlot.y + centerSlot.height)
        }
        // At this height a 450px round screen is about 268px wide; stay inside it.
        assertTrue("Bottom line must fit the round screen", heartRateSlot.x >= 91 && stressSlot.x + stressSlot.width <= 359)
        assertTrue("WFF must use app HR provider instead of stale platform HR", !watchface.contains("[HEART_RATE]"))
        assertTrue("WFF top row must use app stress provider", watchface.contains("StressComplicationService"))
        assertTrue(
            "Tapping the WFF face should open the ClawHark Agent Face",
            watchface.contains("""<Launch target="ai.etti.clawhark/ai.etti.clawhark.AgentFaceActivity" />""")
        )
        assertTrue(
            "The full-face WFF tap target should be nearly invisible, but not fully transparent",
            watchface.contains("""<Fill color="#01000000" />""")
        )
    }

    @Test
    fun wffCenterComplicationTextStaysInsideRoundScreenSafeBand() {
        val watchface = File("../watchface/src/main/res/raw/watchface.xml").readText()
        val centerSlot = watchface.extractXmlBounds("""<ComplicationSlot\s+([^>]*name="ClawHarkStatus"[^>]*)>""")
        val longBody = watchface.extractXmlBounds(
            """<Complication type="LONG_TEXT">.*?<PartText\s+([^>]*x="28"\s+y="50"\s+width="314"\s+height="228"[^>]*)>"""
        )
        val shortBody = watchface.extractXmlBounds(
            """<Complication type="SHORT_TEXT">.*?<PartText\s+([^>]*x="28"\s+y="50"\s+width="314"\s+height="228"[^>]*)>"""
        )

        assertEquals(40, centerSlot.x)
        assertEquals(104, centerSlot.y)
        assertEquals(370, centerSlot.width)
        assertEquals(284, centerSlot.height)
        listOf(longBody, shortBody).forEach { body ->
            val absolute = body.offsetBy(centerSlot)
            assertTrue("center body left should stay in round safe band: $absolute", absolute.x >= 68)
            assertTrue("center body right should stay in round safe band: $absolute", absolute.right <= 390)
            assertTrue("center body should use the lower safe area without clipping: $absolute", absolute.bottom <= 382)
        }
    }

    @Test
    fun bridgeStatusUsesSharedFreshHealthEvidenceWriter() {
        val serviceSource = File("src/main/java/ai/etti/clawhark/RecordingService.kt").readText()

        assertTrue(serviceSource.contains("HealthEvidenceEventFields.putInto(this, latestHealth, now)"))
        assertTrue(serviceSource.contains("AdaptiveBatteryEvidenceFields.putInto(this, adaptivePlan)"))
        assertTrue(serviceSource.contains("RecordingUploadBudgetPolicy.budget("))
        assertTrue(serviceSource.contains("\"recording_upload_warning\""))
        assertTrue(serviceSource.contains("isRecordingUploadWarning("))
        assertTrue(serviceSource.contains("put(\"health_upload_warning\", isHealthUploadWarning("))
        assertTrue(serviceSource.contains("latestHealth.heartRateMeasureSupported?.let { put(\"heart_rate_measure_supported\", it) }"))
        assertTrue(serviceSource.contains("latestHealth.heartRatePassiveSupported?.let { put(\"heart_rate_passive_supported\", it) }"))
        assertTrue(serviceSource.contains("latestHealth.dailyStepsSupported?.let { put(\"daily_steps_supported\", it) }"))
        assertTrue(serviceSource.contains("latestHealth.dailyCaloriesSupported?.let { put(\"daily_calories_supported\", it) }"))
        assertTrue(serviceSource.contains("latestHealth.dailyDistanceSupported?.let { put(\"daily_distance_supported\", it) }"))
        assertTrue(!serviceSource.contains("latestHealth.heartRateBpm?.let { put(\"heart_rate_bpm\""))
        assertTrue(!serviceSource.contains("latestHealth.hrvRmssdMs?.let { put(\"hrv_rmssd_ms\""))
        assertTrue(!serviceSource.contains("HealthSignalFreshness.stressSignal(latestHealth, now)"))
    }

    @Test
    fun healthSnapshotEvidenceCarriesMotionSummaryAndRawSamsungProbe() {
        val nowMs = 200_000L
        val rawProbeSample = JSONObject()
            .put("sensor_name", "Samsung HR Raw Sensor")
            .put("sensor_string_type", "com.samsung.sensor.hr_raw")
            .put("sensor_required_permission", "android.permission.BODY_SENSORS")
            .put("registered", true)
            .put("value_count", 4)
            .put("value_decoded_kind", "packed_raw_24bit_counts")
            .put("value_packed_24bit_nonzero_count", 4)
        val latest = HealthMetricsLatest.fromJson(
            JSONObject()
                .put("motion_summary_active", true)
                .put("motion_summary_at_ms", 198_500L)
                .put("motion_summary_source", "accelerometer")
                .put("motion_summary_sample_count", 120)
                .put("motion_summary_window_duration_ms", 60_000L)
                .put("motion_summary_sample_rate_hz", 2.0)
                .put("motion_summary_mean_magnitude_g", 1.01)
                .put("motion_summary_std_magnitude_g", 0.08)
                .put("motion_summary_max_delta_g", 0.22)
                .put("motion_summary_std_x_g", 0.03)
                .put("motion_summary_std_y_g", 0.06)
                .put("motion_summary_std_z_g", 0.04)
                .put("motion_summary_active_reason", "std_and_delta")
                .put("motion_summary_active_count", 3)
                .put("motion_summary_active_streak_duration_ms", 180_000L)
                .put("motion_summary_active_streak_start_ms", 18_500L)
                .put("samsung_raw_sensor_probe_at_ms", 199_000L)
                .put("samsung_raw_sensor_probe_last", rawProbeSample)
                .put("samsung_raw_sensor_probe_samples", JSONArray(listOf(rawProbeSample)))
                .put("samsung_raw_sensor_probe_value_sensors", JSONArray(listOf("Samsung HR Raw Sensor")))
        )
        val evidence = JSONObject()

        HealthEvidenceEventFields.putInto(evidence, latest, nowMs)

        assertTrue(evidence.getBoolean("motion_summary_active"))
        assertEquals(198_500L, evidence.getLong("motion_summary_at_ms"))
        assertEquals("accelerometer", evidence.getString("motion_summary_source"))
        assertEquals(120, evidence.getInt("motion_summary_sample_count"))
        assertEquals(2.0, evidence.getDouble("motion_summary_sample_rate_hz"), 0.001)
        assertEquals(0.08, evidence.getDouble("motion_summary_std_magnitude_g"), 0.001)
        assertEquals(0.22, evidence.getDouble("motion_summary_max_delta_g"), 0.001)
        assertEquals("std_and_delta", evidence.getString("motion_summary_active_reason"))
        assertEquals(3, evidence.getInt("motion_summary_active_count"))
        assertEquals(180_000L, evidence.getLong("motion_summary_active_streak_duration_ms"))
        assertEquals(1_500L, evidence.getLong("motion_summary_age_ms"))
        assertFalse(evidence.getBoolean("motion_summary_stale"))
        assertEquals(199_000L, evidence.getLong("samsung_raw_sensor_probe_at_ms"))
        assertEquals(
            "Samsung HR Raw Sensor",
            evidence.getJSONObject("samsung_raw_sensor_probe_last").getString("sensor_name")
        )
        assertEquals(1, evidence.getJSONArray("samsung_raw_sensor_probe_samples").length())
        assertEquals(
            "Samsung HR Raw Sensor",
            evidence.getJSONArray("samsung_raw_sensor_probe_value_sensors").getString(0)
        )
    }

    private data class XmlBounds(
        val x: Int,
        val y: Int,
        val width: Int,
        val height: Int
    ) {
        val right: Int
            get() = x + width
        val bottom: Int
            get() = y + height

        fun offsetBy(parent: XmlBounds): XmlBounds =
            copy(x = parent.x + x, y = parent.y + y)
    }

    private data class VerifierRun(
        val exitCode: Int,
        val output: String
    )

    private fun watch5BridgeStatusJson(extraFields: String = ""): String {
        val fields = listOfNotNull(
            """"recorder_enabled":true""",
            """"recording":true""",
            """"audio_record_active":true""",
            """"mic_hardware_active":true""",
            """"mic_silenced_by_system":false""",
            """"watchface_package_installed":true""",
            """"watchface_version_aligned":true""",
            watch5RuntimeBatteryProfileJson(),
            extraFields.takeIf { it.isNotBlank() }
        )
        return fields.joinToString(",", prefix = "{", postfix = "}")
    }

    private fun watch5RawSensorProbeJsonFields(): String {
        val valueSample =
            """"sensor_key":"samsung_raw_0_samsung_hr_raw_sensor","sensor_type":69682,"sensor_name":"Samsung HR Raw Sensor","sensor_string_type":"com.samsung.sensor.hr_raw","sensor_required_permission":"android.permission.BODY_SENSORS","registered":true,"accuracy":"ACCURACY_HIGH","value_count":4,"values":[5.934894E-39,3.138241E-39,1.096426E-38,1.270713E-38],"value_raw_ints":[2664082,2239143,7833961,9043877],"value_raw_u32":[2664082,2239143,7833961,9043877],"value_raw_hex":["0x0028a692","0x00222aa7","0x00778969","0x0089ffa5"],"value_decoded_kind":"packed_raw_24bit_counts","value_packed_24bit_counts":[2664082,2239143,7833961,9043877],"value_packed_24bit_nonzero_count":4,"value_packed_24bit_min":2239143,"value_packed_24bit_max":9043877"""
        val ssensorBlockedSample =
            """"sensor_key":"samsung_raw_1_adpd6000_ecg","sensor_type":69669,"sensor_name":"ADPD6000 ECG","sensor_string_type":"com.samsung.sensor.ecg","sensor_required_permission":"com.samsung.permission.SSENSOR","registered":false,"error":"registration failed","registration_blocker":"requires_samsung_signature_ssensor_permission""""
        return listOf(
            """"samsung_raw_sensor_probe_at_ms":1779743000000""",
            """"samsung_raw_sensor_probe_last":{$valueSample}""",
            """"samsung_raw_sensor_probe_samples":[{$valueSample},{$ssensorBlockedSample}]""",
            """"samsung_raw_sensor_probe_value_sensors":["Samsung HR Raw Sensor"]"""
        ).joinToString(",")
    }

    private fun watch5HeartRateContinuousStreamJsonFields(): String {
        return listOf(
            """"samsung_heart_rate_continuous_at_ms":1779743001000""",
            """"samsung_heart_rate_continuous_raw_timestamp":1779743001000""",
            """"samsung_heart_rate_continuous_timestamp_mode":"epoch_ms"""",
            """"samsung_heart_rate_continuous_samples_seen":42""",
            """"samsung_heart_rate_continuous_ibi_samples_seen":17""",
            """"samsung_heart_rate_continuous_heart_rate_bpm":72.0""",
            """"samsung_heart_rate_continuous_heart_rate_status":1""",
            """"samsung_heart_rate_continuous_heart_rate_status_label":"SAMSUNG_STATUS_SUCCESS"""",
            """"samsung_heart_rate_continuous_ibi_ms":[980,1020]""",
            """"samsung_heart_rate_continuous_ibi_status":[0,0]""",
            """"samsung_heart_rate_continuous_ibi_count":2""",
            """"samsung_heart_rate_continuous_ibi_status_count":2""",
            """"samsung_heart_rate_continuous_clean_ibi_count":2""",
            """"samsung_heart_rate_continuous_low_confidence_ibi_count":0""",
            """"samsung_heart_rate_continuous_non_positive_ibi_count":0""",
            """"samsung_heart_rate_continuous_ibi_status_mismatch":false"""
        ).joinToString(",")
    }

    private fun watch5RuntimeBatteryProfileJson(): String {
        return listOf(
            """"sample_rate_hz":16000""",
            """"audio_read_buffer_ms":${RecorderBatteryLifePolicy.AUDIO_READ_BUFFER_MS}""",
            """"chunk_duration_ms":${RecorderBatteryLifePolicy.AUDIO_CHUNK_DURATION_MS}""",
            """"aac_bit_rate_bps":32000""",
            """"battery_profile_name":"16h_mic_always_on"""",
            """"battery_target_runtime_ms":${RecorderBatteryLifePolicy.TARGET_RUNTIME_MS}""",
            """"battery_target_max_drain_percent_per_hour":${RecorderBatteryLifePolicy.TARGET_MAX_DRAIN_PERCENT_PER_HOUR}""",
            """"recording_upload_interval_ms":${RecorderBatteryLifePolicy.RECORDING_UPLOAD_INTERVAL_MS}""",
            """"recording_upload_policy":"${RecordingUploadBudgetPolicy.POLICY}"""",
            """"recording_upload_strategy":"${RecordingUploadBudgetPolicy.STRATEGY}"""",
            """"recording_upload_trickle_interval_ms":${RecorderBatteryLifePolicy.RECORDING_UPLOAD_TRICKLE_INTERVAL_MS}""",
            """"recording_upload_backlog_drain_retry_ms":${RecorderBatteryLifePolicy.RECORDING_UPLOAD_BACKLOG_DRAIN_RETRY_MS}""",
            """"recording_upload_normal_max_files_per_window":${RecorderBatteryLifePolicy.RECORDING_UPLOAD_NORMAL_MAX_FILES_PER_WINDOW}""",
            """"recording_upload_charging_max_files_per_window":${RecorderBatteryLifePolicy.RECORDING_UPLOAD_CHARGING_MAX_FILES_PER_WINDOW}""",
            """"recording_upload_pressure_max_files_per_window":${RecorderBatteryLifePolicy.RECORDING_UPLOAD_PRESSURE_MAX_FILES_PER_WINDOW}""",
            """"recording_upload_critical_max_files_per_window":${RecorderBatteryLifePolicy.RECORDING_UPLOAD_CRITICAL_MAX_FILES_PER_WINDOW}""",
            """"recording_upload_force_max_files_per_window":${RecorderBatteryLifePolicy.RECORDING_UPLOAD_FORCE_MAX_FILES_PER_WINDOW}""",
            """"recording_upload_force_critical_max_files_per_window":${RecorderBatteryLifePolicy.RECORDING_UPLOAD_FORCE_CRITICAL_MAX_FILES_PER_WINDOW}""",
            """"health_upload_interval_ms":${RecorderBatteryLifePolicy.HEALTH_UPLOAD_INTERVAL_MS}""",
            """"investigation_upload_interval_ms":${RecorderBatteryLifePolicy.INVESTIGATION_UPLOAD_INTERVAL_MS}""",
            """"agent_face_sync_interval_ms":${RecorderBatteryLifePolicy.AGENT_FACE_SYNC_INTERVAL_MS}""",
            """"agent_face_render_interval_ms":${RecorderBatteryLifePolicy.AGENT_FACE_RENDER_INTERVAL_MS}""",
            """"main_activity_refresh_ms":${RecorderBatteryLifePolicy.MAIN_ACTIVITY_REFRESH_MS}""",
            """"startup_recording_upload_enabled":${RecorderBatteryLifePolicy.STARTUP_RECORDING_UPLOAD_ENABLED}""",
            """"startup_health_upload_enabled":${RecorderBatteryLifePolicy.STARTUP_HEALTH_UPLOAD_ENABLED}""",
            """"startup_agent_face_sync_enabled":${RecorderBatteryLifePolicy.STARTUP_AGENT_FACE_SYNC_ENABLED}""",
            """"startup_battery_telemetry_enabled":${RecorderBatteryLifePolicy.STARTUP_BATTERY_TELEMETRY_ENABLED}""",
            """"battery_telemetry_interval_ms":${RecorderBatteryLifePolicy.BATTERY_TELEMETRY_INTERVAL_MS}""",
            """"mic_health_check_interval_ms":${RecorderBatteryLifePolicy.MIC_HEALTH_CHECK_INTERVAL_MS}""",
            """"mic_heartbeat_interval_ms":${RecorderBatteryLifePolicy.MIC_HEARTBEAT_INTERVAL_MS}""",
            """"routine_maintenance_interval_ms":${RecorderBatteryLifePolicy.ROUTINE_MAINTENANCE_INTERVAL_MS}""",
            """"status_snapshot_interval_ms":${RecorderBatteryLifePolicy.STATUS_SNAPSHOT_INTERVAL_MS}""",
            """"audio_progress_log_interval_ms":${RecorderBatteryLifePolicy.AUDIO_PROGRESS_LOG_INTERVAL_MS}""",
            """"watchdog_healthy_restart_interval_ms":${RecorderBatteryLifePolicy.WATCHDOG_HEALTHY_RESTART_INTERVAL_MS}""",
            """"watchdog_immediate_restart_delay_ms":${RecorderBatteryLifePolicy.WATCHDOG_IMMEDIATE_RESTART_DELAY_MS}""",
            """"health_presentation_refresh_min_ms":${RecorderBatteryLifePolicy.HEALTH_PRESENTATION_REFRESH_MIN_MS}""",
            """"health_presentation_refresh_keepalive_ms":${RecorderBatteryLifePolicy.HEALTH_PRESENTATION_REFRESH_KEEPALIVE_MS}""",
            """"heart_rate_complication_refresh_min_ms":${RecorderBatteryLifePolicy.HEART_RATE_COMPLICATION_REFRESH_MIN_MS}""",
            """"heart_rate_complication_refresh_keepalive_ms":${RecorderBatteryLifePolicy.HEART_RATE_COMPLICATION_REFRESH_KEEPALIVE_MS}""",
            """"dynamic_face_event_emit_interval_ms":${RecorderBatteryLifePolicy.DYNAMIC_FACE_EVENT_EMIT_INTERVAL_MS}""",
            """"complication_event_emit_interval_ms":${RecorderBatteryLifePolicy.COMPLICATION_EVENT_EMIT_INTERVAL_MS}""",
            """"stress_event_emit_interval_ms":${RecorderBatteryLifePolicy.STRESS_EVENT_EMIT_INTERVAL_MS}""",
            """"stress_event_keepalive_interval_ms":${RecorderBatteryLifePolicy.STRESS_EVENT_KEEPALIVE_INTERVAL_MS}""",
            """"continuous_health_services_measure_enabled":${RecorderBatteryLifePolicy.CONTINUOUS_HEALTH_SERVICES_MEASURE_ENABLED}""",
            """"raw_heart_rate_sensor_fallback_enabled":${RecorderBatteryLifePolicy.RAW_HEART_RATE_SENSOR_FALLBACK_ENABLED}""",
            """"raw_heartbeat_hrv_enabled":${RecorderBatteryLifePolicy.RAW_HEARTBEAT_HRV_ENABLED}""",
            """"samsung_heart_rate_continuous_hrv_enabled":${RecorderBatteryLifePolicy.SAMSUNG_HEART_RATE_CONTINUOUS_HRV_ENABLED}""",
            """"samsung_eda_continuous_tracking_enabled":${RecorderBatteryLifePolicy.SAMSUNG_EDA_CONTINUOUS_TRACKING_ENABLED}""",
            """"continuous_samsung_health_sensor_tracking_enabled":${RecorderBatteryLifePolicy.CONTINUOUS_SAMSUNG_HEALTH_SENSOR_TRACKING_ENABLED}""",
            """"samsung_heart_rate_continuous_hrv_emit_interval_ms":${RecorderBatteryLifePolicy.SAMSUNG_HEART_RATE_CONTINUOUS_HRV_EMIT_INTERVAL_MS}""",
            """"samsung_heart_rate_continuous_diagnostic_interval_ms":${RecorderBatteryLifePolicy.SAMSUNG_HEART_RATE_CONTINUOUS_DIAGNOSTIC_INTERVAL_MS}""",
            """"passive_heart_rate_enabled":${RecorderBatteryLifePolicy.PASSIVE_HEART_RATE_ENABLED}""",
            """"passive_user_activity_enabled":${RecorderBatteryLifePolicy.PASSIVE_USER_ACTIVITY_ENABLED}""",
            """"passive_activity_min_update_interval_ms":${RecorderBatteryLifePolicy.PASSIVE_ACTIVITY_MIN_UPDATE_INTERVAL_MS}""",
            """"rejected_activity_diagnostic_min_interval_ms":${RecorderBatteryLifePolicy.REJECTED_ACTIVITY_DIAGNOSTIC_MIN_INTERVAL_MS}""",
            """"passive_daily_metrics_enabled":${RecorderBatteryLifePolicy.PASSIVE_DAILY_METRICS_ENABLED}""",
            """"accelerometer_movement_summary_enabled":${RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_SUMMARY_ENABLED}""",
            """"accelerometer_movement_summary_interval_ms":${RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_SUMMARY_INTERVAL_MS}""",
            """"accelerometer_movement_min_samples":${RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_MIN_SAMPLES}""",
            """"accelerometer_movement_active_std_g":${RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_ACTIVE_STD_G}""",
            """"accelerometer_movement_active_max_delta_g":${RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_ACTIVE_MAX_DELTA_G}"""
        ).joinToString(",")
    }

    private fun runWatch5VerifierWithOfflineAdb(vararg args: String): VerifierRun {
        return runWatch5VerifierWithFakeAdb(
            """
            #!/usr/bin/env bash
            if [[ "${'$'}*" == *"get-state"* ]]; then
              echo offline
              exit 0
            fi
            if [[ "${'$'}*" == "devices" ]]; then
              printf 'List of devices attached\nwatch-offline\toffline\n'
              exit 0
            fi
            echo "unexpected adb call: ${'$'}*" >&2
            exit 7
            """.trimIndent(),
            *args
        )
    }

    private fun runWatch5VerifierWithFakeAdb(adbScript: String, vararg args: String): VerifierRun {
        return runWatch5VerifierWithFakeAdbInternal(
            adbScript = adbScript,
            appApkEntries = standardAppApkEntries(),
            includeSamsungAar = false,
            args = args
        )
    }

    private fun runWatch5VerifierWithFakeAdb(
        adbScript: String,
        appApkEntries: List<String>,
        vararg args: String
    ): VerifierRun {
        return runWatch5VerifierWithFakeAdbInternal(
            adbScript = adbScript,
            appApkEntries = appApkEntries,
            includeSamsungAar = false,
            args = args
        )
    }

    private fun runWatch5VerifierWithFakeAdbWithSamsungAar(
        adbScript: String,
        appApkEntries: List<String>,
        vararg args: String
    ): VerifierRun {
        return runWatch5VerifierWithFakeAdbInternal(
            adbScript = adbScript,
            appApkEntries = appApkEntries,
            includeSamsungAar = true,
            args = args
        )
    }

    private fun runWatch5VerifierWithFakeAdbInternal(
        adbScript: String,
        appApkEntries: List<String>,
        includeSamsungAar: Boolean,
        appApkEntryContents: Map<String, String> = emptyMap(),
        args: Array<out String>
    ): VerifierRun {
        val script = File("../skills/clawhark-watch/scripts/watch5_pro_predeploy.sh").absoluteFile
        val tmpRoot = Files.createTempDirectory("clawhark-predeploy-offline").toFile()
        val fakeBin = File(tmpRoot, "bin").apply { mkdirs() }
        File(tmpRoot, "app/build/outputs/apk/debug").mkdirs()
        File(tmpRoot, "watchface/build/outputs/apk/debug").mkdirs()
        writeZip(File(tmpRoot, "app/build/outputs/apk/debug/app-debug.apk"), appApkEntries, appApkEntryContents)
        writeZip(File(tmpRoot, "watchface/build/outputs/apk/debug/watchface-debug.apk"), standardWatchfaceApkEntries())
        writePredeployVerifierSourceContractFixtures(tmpRoot)
        if (includeSamsungAar) {
            writeSamsungSensorAar(File(tmpRoot, "app/libs/samsung-health-sensor-api.aar"))
        }
        File(fakeBin, "adb").apply {
            writeText(adbScript)
            setExecutable(true)
        }
        File(fakeBin, "aapt").apply {
            writeText(
                """
                #!/usr/bin/env bash
                if [[ "${'$'}*" == *"dump badging"* ]]; then
                  cat <<'BADGING'
                package: name='ai.etti.clawhark' versionCode='25' versionName='1.4.0'
                application-label:'ClawHark'
                application: label='ClawHark' icon='res/mipmap-mdpi-v4/ic_launcher.png'
                launchable-activity: name='ai.etti.clawhark.MainActivity' label='ClawHark' icon='res/mipmap-mdpi-v4/ic_launcher.png'
                application-icon-160:'res/mipmap-mdpi-v4/ic_launcher.png'
                application-icon-240:'res/mipmap-hdpi-v4/ic_launcher.png'
                application-icon-320:'res/mipmap-xhdpi-v4/ic_launcher.png'
                application-icon-480:'res/mipmap-xxhdpi-v4/ic_launcher.png'
                application-icon-640:'res/mipmap-xxxhdpi-v4/ic_launcher.png'
                BADGING
                  exit 0
                fi
                echo "unexpected aapt call: ${'$'}*" >&2
                exit 7
                """.trimIndent()
            )
            setExecutable(true)
        }

        val verifierOutput = File(tmpRoot, "watch5-verifier-output.txt")
        val process = ProcessBuilder(listOf("bash", script.path) + args.toList())
            .directory(File(".."))
            .redirectErrorStream(true)
            .redirectOutput(verifierOutput)
            .apply {
                environment()["CLAW_HARK_REPO"] = tmpRoot.absolutePath
                environment()["PATH"] = fakeBin.absolutePath + File.pathSeparator + environment()["PATH"]
                environment()["WATCH5_RUNTIME_READY_TIMEOUT_SECONDS"] = "1"
                environment()["WATCH5_HRV_STREAM_TIMEOUT_SECONDS"] = "1"
            }
            .start()
        if (!awaitProcessExit(process, 30)) {
            process.destroyForcibly()
            awaitProcessExit(process, 5)
            assertTrue(
                "verifier did not finish\n" + verifierOutput.takeIf { it.exists() }?.readText().orEmpty(),
                false
            )
        }
        return VerifierRun(
            exitCode = process.exitValue(),
            output = verifierOutput.takeIf { it.exists() }?.readText().orEmpty()
        )
    }

    private fun runWatch5VerifierWithFakeAdbWithPackagedSamsungAar(
        adbScript: String,
        vararg args: String
    ): VerifierRun {
        return runWatch5VerifierWithFakeAdbInternal(
            adbScript = adbScript,
            appApkEntries = standardAppApkEntries(),
            includeSamsungAar = true,
            appApkEntryContents = packagedSamsungSdkAppApkEntryContents(),
            args = args
        )
    }

    private fun runFinalInstallEvidenceWithFakeAdb(adbScript: String): VerifierRun {
        val script = File("../skills/clawhark-watch/scripts/agent_final_install_evidence.py").absoluteFile
        val tmpRoot = Files.createTempDirectory("clawhark-final-install-evidence").toFile()
        val fakeAdb = File(tmpRoot, "adb").apply {
            writeText(adbScript)
            setExecutable(true)
        }
        val pipeline = File(tmpRoot, "pipeline").apply { mkdirs() }
        File(pipeline, "manifest.json").writeText(
            JSONObject()
                .put("role", "agent_export_pipeline_manifest")
                .put("overall_ready", true)
                .toString()
        )
        File(pipeline, "multi_watch_readiness.json").writeText(
            JSONObject()
                .put(
                    "watches",
                    JSONArray().put(
                        JSONObject()
                            .put("label", "watch5")
                            .put("family", "samsung_watch5_pro")
                            .put("ready", true)
                            .put(
                                "checks",
                                JSONArray()
                                    .put(JSONObject().put("name", "drive_manifest_integrity").put("status", "pass"))
                                    .put(JSONObject().put("name", "hrv_to_ability").put("status", "pass"))
                            )
                    )
                )
                .toString()
        )

        val outputFile = File(tmpRoot, "final-install-output.txt")
        val process = ProcessBuilder(
            listOf(
                "python3",
                script.path,
                "--pipeline-dir",
                pipeline.absolutePath,
                "--device",
                "watch5=samsung_watch5_pro",
                "--serial",
                "watch5=watch5",
                "--probe-adb",
                "--tap-watchface",
                "--adb",
                fakeAdb.absolutePath,
                "--strict"
            )
        )
            .directory(File(".."))
            .redirectErrorStream(true)
            .redirectOutput(outputFile)
            .start()
        if (!awaitProcessExit(process, 10)) {
            process.destroyForcibly()
            awaitProcessExit(process, 5)
            assertTrue(
                "final install evidence helper did not finish\n" + outputFile.takeIf { it.exists() }?.readText().orEmpty(),
                false
            )
        }
        return VerifierRun(
            exitCode = process.exitValue(),
            output = outputFile.takeIf { it.exists() }?.readText().orEmpty()
        )
    }

    private fun awaitProcessExit(process: Process, timeoutSeconds: Long): Boolean {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds)
        while (process.isAlive) {
            if (System.nanoTime() >= deadline) return false
            Thread.sleep(25)
        }
        return true
    }

    private fun finalInstallEvidenceFakeAdbScript(
        watchfaceVersionAligned: Boolean,
        healthJsonOverride: JSONObject? = null
    ): String {
        val agentFaceJson = finalInstallAgentFaceJson().toString()
        val agentFaceBytes = "$agentFaceJson\n".toByteArray(Charsets.UTF_8)
        val agentFaceSha = sha256Hex(agentFaceBytes)
        val statusJson = finalInstallStatusJson(
            watchfaceVersionAligned = watchfaceVersionAligned,
            agentFaceSha = agentFaceSha,
            agentFaceBytes = agentFaceBytes.size
        )
        val healthJson = (
            healthJsonOverride ?: JSONObject()
                .put("hrv_available", true)
                .put("hrv_rmssd_ms", 42.0)
                .put("samsung_heart_rate_tracker_started", true)
                .put("samsung_health_sensor_started_tracker_types", JSONArray().put("HEART_RATE_CONTINUOUS"))
                .put("samsung_heart_rate_continuous_ibi_count", 2)
            ).toString()
        val backgroundJson = JSONObject()
            .put("drive_file_name", "pineapple.png")
            .put("drive_file_id", "drive-file-1")
            .put("drive_modified_time", "2026-05-28T00:00:00Z")
            .put("drive_size_bytes", 321)
            .put("drive_md5_checksum", "0123456789abcdef0123456789abcdef")
            .put("cached_at_ms", 1779743000000L)
            .toString()
        return """
            #!/usr/bin/env bash
            args="${'$'}*"
            if [[ "${'$'}args" == *"get-state"* ]]; then
              echo device
              exit 0
            fi
            if [[ "${'$'}args" == *"pm path ai.etti.clawhark.face"* ]]; then
              printf 'package:/data/app/ai.etti.clawhark.face/base.apk\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"pm path ai.etti.clawhark"* ]]; then
              printf 'package:/data/app/ai.etti.clawhark/base.apk\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys package ai.etti.clawhark.face"* ]]; then
              printf "Package [ai.etti.clawhark.face] versionCode=29 versionName=1.4.0\n"
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys package ai.etti.clawhark"* ]]; then
              printf "Package [ai.etti.clawhark] versionCode=29 versionName=1.4.0\n"
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys wallpaper"* ]]; then
              printf 'mWallpaperComponent=ComponentInfo{com.samsung.wear.watchface.runtime/com.google.wear.watchface.runtime.DeclarativeWatchFaceRuntime0}\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"settings get system accelerometer_rotation"* ]]; then
              printf '0\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"settings get system user_rotation"* ]]; then
              printf '0\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"cmd window user-rotation"* ]]; then
              printf 'lock 0\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys window displays"* ]]; then
              printf 'mDisplayRotation=ROTATION_0\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/clawhark_status.json"* ]]; then
              cat <<'JSON'
            $statusJson
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/agent_face.json"* ]]; then
              cat <<'JSON'
            $agentFaceJson
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/health_latest.json"* ]]; then
              cat <<'JSON'
            $healthJson
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"files/status/agent_face_background.meta.json"* ]]; then
              cat <<'JSON'
            $backgroundJson
            JSON
              exit 0
            fi
            if [[ "${'$'}args" == *"ls -l files/status/agent_face_background"* ]]; then
              printf -- '-rw-rw---- 1 u0_a123 u0_a123 321 2026-05-28 00:00 agent_face_background\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys audio"* ]]; then
              printf 'source client=MIC pack:ai.etti.clawhark\n  silenced:false\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"wm size"* ]]; then
              printf 'Physical size: 450x450\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"dumpsys activity activities"* ]]; then
              printf 'mResumedActivity: ActivityRecord{ai.etti.clawhark/.MainActivity}\n'
              exit 0
            fi
            if [[ "${'$'}args" == *"input keyevent"* || "${'$'}args" == *"input tap"* ]]; then
              exit 0
            fi
            if [[ "${'$'}args" == *"exec-out screencap -p"* ]]; then
              printf '\211PNG\r\n\032\nfinal-install-proof'
              exit 0
            fi
            echo "unexpected adb call: ${'$'}args" >&2
            exit 7
        """.trimIndent()
    }

    private fun finalInstallStatusJson(
        watchfaceVersionAligned: Boolean,
        agentFaceSha: String,
        agentFaceBytes: Int
    ): String {
        return JSONObject().apply {
            putAgentExecutorEvidence()
            putWatchfaceDecisionTrace("dynamic_face")
            put("recording", true)
            put("audio_record_active", true)
            put("mic_hardware_active", true)
            put("mic_silenced_by_system", false)
            put("mic_session_present", true)
            put("mic_session_active", true)
            put("mic_session_observable", true)
            put("audio_session_id", 12)
            put("last_drive_status", "OK")
            put("watchface_package_installed", true)
            put("watchface_version_aligned", watchfaceVersionAligned)
            put("agent_execution_reason", "agent_primary_decision")
            put("agent_execution_evidence", JSONArray().put("Agent payload selected"))
            put("agent_face_drive_backed", true)
            put("agent_face_expired", false)
            put("agent_face_control_plane_verified", true)
            put("agent_face_decision_authority", "Agent")
            put("agent_face_watch_role", "executor_only")
            put("agent_face_control_plane", "Drive")
            put("agent_face_executor_boundary", "execute_agent_with_jit_overlay_and_safety_feedback")
            put("agent_face_payload_schema_version", 1)
            put("agent_face_decision_id", "decision-1")
            put("agent_face_decision_epoch_ms", 1779743000000L)
            put("agent_face_payload_fingerprint_declared", true)
            put("agent_face_payload_fingerprint_verified", true)
            put("agent_face_payload_fingerprint", agentFaceSha)
            put("agent_face_computed_payload_fingerprint", agentFaceSha)
            put("agent_face_drive_marker_payload_sha256", agentFaceSha)
            put("agent_face_drive_marker_payload_bytes", agentFaceBytes)
            put("agent_face_visible_watchface_line_count", 3)
            put("agent_face_visible_watchface_lines", JSONArray().put("Focus").put("Next").put("Now"))
            put("agent_face_watchface_lines", JSONArray().put("Focus").put("Next").put("Now"))
            put("agent_face_background_drive_file_name", "pineapple.png")
            put("agent_face_background_image_valid_drive_name", true)
            put("agent_face_background_source", "Drive")
            put("watchface_decision_trace_payload_decision_id", "decision-1")
            put("watchface_decision_trace_payload_updated_at_ms", 1779743000000L)
            put("watchface_decision_trace_payload_expires_at_ms", 1779743600000L)
            put("watchface_decision_trace_candidate_dynamic_present", false)
            put("watchface_decision_trace_selected_dynamic_present", false)
            put("watchface_decision_trace_competing_dynamic_present", false)
            put("watchface_decision_trace_agent_dynamic_present", false)
        }.toString()
    }

    private fun finalInstallAgentFaceJson(): JSONObject {
        val directives = JSONArray()
        listOf(
            "always_on_microphone",
            "sensor_quality_and_stress",
            "cycling_zone_2",
            "multi_watch_data_completeness",
            "battery_16h",
            "drive_control_plane_integrity"
        ).forEach { name ->
            directives.put(
                JSONObject()
                    .put("name", name)
                    .put("feedback_key", "directive-$name")
                    .put("required_signals", JSONArray().put("${name}_signal"))
            )
        }
        return JSONObject()
            .put("payload_schema_version", 1)
            .put("decision_authority", "Agent")
            .put("watch_role", "executor_only")
            .put("control_plane", "Drive")
            .put("executor_boundary", "execute_agent_with_jit_overlay_and_safety_feedback")
            .put("decision_id", "decision-1")
            .put("watchface_lines", JSONArray().put("Focus").put("Next").put("Now"))
            .put("standing_directives", directives)
    }

    private fun sha256Hex(bytes: ByteArray): String {
        return MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private fun runBatterySimulationHelper(summary: JSONObject, strict: Boolean): VerifierRun {
        val script = File("../skills/clawhark-watch/scripts/agent_battery_simulation.py").absoluteFile
        val tmpRoot = Files.createTempDirectory("clawhark-battery-simulation").toFile()
        val summaryFile = File(tmpRoot, "summary.json").apply {
            writeText(summary.toString())
        }
        val command = mutableListOf(
            "python3",
            script.path,
            "--summary-json",
            "--watch",
            "watch5=${summaryFile.absolutePath}"
        )
        if (strict) {
            command += "--strict"
        }
        val run = ScriptProcessRunner.run(
            description = "battery simulation helper",
            timeoutSeconds = 10,
            command = command
        )
        return VerifierRun(
            exitCode = run.exitCode,
            output = run.output
        )
    }

    private fun batterySimulationSummary(
        micHealthy: Boolean,
        micContinuous: Boolean,
        micSilencedRows: Int
    ): JSONObject {
        return JSONObject()
            .put("watch_models", JSONObject().put("Galaxy Watch5 Pro", 1))
            .put(
                "battery",
                JSONObject()
                    .put("rows", 8)
                    .put("observed_drain_percent_per_hour", 3.2)
                    .put("projected_runtime_hours", 31.25)
                    .put("target_runtime_hours", 16.0)
                    .put("meets_16h_target", true)
            )
            .put(
                "battery_profile",
                JSONObject()
                    .put(
                        "counts",
                        JSONObject()
                            .put("battery_profile_name", JSONObject().put("16h_mic_always_on", 8))
                    )
            )
            .put(
                "agent_executor",
                JSONObject()
                    .put("adaptive_battery_interval_rows", 8)
                    .put("adaptive_battery_mic_always_on_true", 8)
                    .put("adaptive_battery_mic_always_on_false", 0)
                    .put("adaptive_battery_non_mic_sensor_tracking_true", 7)
                    .put("adaptive_battery_non_mic_sensor_tracking_false", 1)
                    .put("adaptive_battery_charging_sensor_suppression_enabled_true", 8)
                    .put("adaptive_battery_charging_sensor_suppression_enabled_false", 0)
                    .put("adaptive_battery_charging_sensor_suppressed_true", 1)
                    .put("adaptive_battery_charging_sensor_suppressed_false", 7)
                    .put(
                        "adaptive_battery_charging_sensor_suppression_reasons",
                        JSONObject().put("charging_mic_only", 1)
                    )
                    .put("adaptive_battery_charging_policy_rows", 1)
                    .put("adaptive_battery_charging_mic_always_on_true", 1)
                    .put("adaptive_battery_charging_mic_always_on_false", 0)
                    .put("adaptive_battery_charging_non_mic_sensor_tracking_true", 0)
                    .put("adaptive_battery_charging_non_mic_sensor_tracking_false", 1)
                    .put("adaptive_battery_charging_sensor_policy_enabled_true", 1)
                    .put("adaptive_battery_charging_sensor_policy_enabled_false", 0)
                    .put("adaptive_battery_charging_sensor_suppressed_true_rows", 1)
                    .put("adaptive_battery_charging_sensor_suppressed_false_rows", 0)
                    .put(
                        "adaptive_battery_charging_policy_suppression_reasons",
                        JSONObject().put("charging_mic_only", 1)
                    )
                    .put("adaptive_battery_pressures", JSONObject().put("Normal", 7).put("Charging", 1))
            )
            .put(
                "mic",
                JSONObject()
                    .put("rows", 8)
                    .put("healthy", micHealthy)
                    .put("continuous", micContinuous)
                    .put("mic_silenced_true", micSilencedRows)
            )
    }

    private fun runAgentFacePayloadHelper(vararg args: String): VerifierRun {
        val script = File("../skills/clawhark-watch/scripts/agent_face_payload.py").absoluteFile
        val run = ScriptProcessRunner.run(
            description = "payload helper",
            timeoutSeconds = 10,
            command = listOf("python3", script.path) + args.toList()
        )
        return VerifierRun(
            exitCode = run.exitCode,
            output = run.output
        )
    }

    private fun runWarLogAnalyzer(bundle: File, vararg args: String): VerifierRun {
        val script = File("../skills/clawhark-watch/scripts/analyze_war_logs.py").absoluteFile
        val outputFile = File.createTempFile("clawhark-war-log-analyzer", ".out")
        try {
            val run = ScriptProcessRunner.run(
                description = "war-log analyzer",
                timeoutSeconds = 30,
                command = listOf("python3", script.path, bundle.absolutePath) + args.toList(),
                outputFile = outputFile,
                deleteOutput = false
            )
            return VerifierRun(
                exitCode = run.exitCode,
                output = run.output
            )
        } finally {
            outputFile.delete()
        }
    }

    private fun writeWarLogBundle(name: String, rows: List<JSONObject>): File {
        val root = Files.createTempDirectory("clawhark-war-log-$name").toFile()
        val healthDir = File(root, "drive-health").apply { mkdirs() }
        File(healthDir, "health.jsonl").writeText(rows.joinToString("\n") { it.toString() })
        return root
    }

    private fun feedbackEvent(events: JSONArray, target: String): JSONObject {
        for (index in 0 until events.length()) {
            val event = events.getJSONObject(index)
            if (event.optString("target") == target) return event
        }
        error("Missing priority feedback event target: $target")
    }

    private fun feedbackSummary(summaries: JSONArray, feedbackKey: String): JSONObject {
        for (index in 0 until summaries.length()) {
            val summary = summaries.getJSONObject(index)
            if (summary.optString("feedback_key") == feedbackKey) return summary
        }
        error("Missing priority feedback summary key: $feedbackKey")
    }

    private fun JSONObject.putWatch5SamsungBatteryPolicyDiagnostics(): JSONObject = apply {
        put("samsung_health_sensor_sdk_available", true)
        put("samsung_health_platform_connected", true)
        put("samsung_heart_rate_ibi_supported", true)
        put("samsung_heart_rate_tracker_started", true)
        put("samsung_health_sensor_tracker_types", JSONArray().put("HEART_RATE_CONTINUOUS"))
        put("samsung_health_sensor_started_tracker_types", JSONArray().put("HEART_RATE_CONTINUOUS"))
        put("samsung_health_sensor_tracker_start_errors", JSONArray())
    }

    private fun watch5HrvStressEvidenceRows(baseMs: Long = 15 * 60 * 60 * 1000L + 30_000L): List<JSONObject> {
        return listOf(
            JSONObject()
                .put("type", "samsung_heart_rate_continuous")
                .put("timestamp_ms", baseMs)
                .put("samsung_heart_rate_continuous_at_ms", baseMs)
                .put("samsung_heart_rate_continuous_raw_timestamp", baseMs)
                .put("samsung_heart_rate_continuous_timestamp_mode", "epoch_ms")
                .put("samsung_heart_rate_continuous_capture_reason", "diagnostic_ibi_packet")
                .put("samsung_heart_rate_continuous_samples_seen", 120L)
                .put("samsung_heart_rate_continuous_ibi_samples_seen", 12L)
                .put("samsung_heart_rate_continuous_heart_rate_bpm", 74.0)
                .put("samsung_heart_rate_continuous_heart_rate_status_label", "normal")
                .put("samsung_heart_rate_continuous_ibi_ms", JSONArray(listOf(800, 812, 798)))
                .put("samsung_heart_rate_continuous_ibi_status", JSONArray(listOf(0, 0, 0)))
                .put("samsung_heart_rate_continuous_ibi_count", 3)
                .put("samsung_heart_rate_continuous_clean_ibi_count", 3)
                .put("samsung_heart_rate_continuous_low_confidence_ibi_count", 0)
                .put("samsung_heart_rate_continuous_non_positive_ibi_count", 0)
                .put("samsung_heart_rate_continuous_ibi_status_mismatch", false),
            JSONObject()
                .put("type", "hrv_rmssd")
                .put("timestamp_ms", baseMs + 1_000L)
                .put("hrv_rmssd_ms", 43.0)
                .put("hrv_sample_quality", "accepted")
                .put("rr_interval_count", 8)
                .put("raw_rr_interval_count", 8)
                .put("rejected_rr_interval_count", 0)
                .put("low_confidence_rr_interval_count", 0)
                .put("hrv_window_ms", 45_000.0)
                .put("hrv_mean_heart_rate_bpm", 74.0)
                .put("hrv_sdnn_ms", 32.0)
                .put("hrv_pnn50_pct", 38.0)
                .put("hrv_quality", 0.96)
                .put("source", "samsung_health_sensor_ibi"),
            JSONObject()
                .put("type", "stress")
                .put("timestamp_ms", baseMs + 2_000L)
                .put("stress_available", true)
                .put("stress_score", 76)
                .put("stress_confidence", 0.72)
                .put("stress_displayable", true)
                .put("stress_model_version", "10")
                .put("stress_primary_driver", "stress_signals_mixed_hrv_high")
                .put(
                    "stress_drivers",
                    JSONArray(listOf("hrv_below_baseline_52pct", "stress_signals_mixed_hrv_high"))
                )
                .put("stress_heart_rate_score", 58.0)
                .put("stress_hrv_score", 82.0)
                .put("stress_heart_rate_weight", 0.40)
                .put("stress_hrv_weight", 0.60)
                .put("stress_hrv_quality_weight", 0.96)
                .put("stress_signal_alignment", "mixed_hrv_high")
                .put("movement_active", false)
                .put("movement_at_ms", baseMs + 2_000L)
                .put("movement_source", "activity_state")
                .put("activity_state", "USER_ACTIVITY_PASSIVE")
                .put("activity_at_ms", baseMs + 2_000L)
        )
    }

    private fun JSONObject.putPriorityFeedback(signature: String, events: JSONArray): JSONObject = apply {
        put("agent_face_decision_signature", signature)
        put("agent_face_decision_signature_version", 1)
        put("agent_face_priority_feedback_schema_version", 1)
        put("agent_face_priority_feedback_events", events)
    }

    private fun priorityFeedbackEvent(
        target: String,
        feedbackKey: String,
        outcome: String,
        reason: String,
        signature: String,
        effectivePriority: Int,
        basePriority: Int,
        mode: String,
        selected: Boolean = false,
        candidate: Boolean = false,
        priorityReason: String,
        priorityMargin: Int? = null,
        competingMode: String? = null,
        competingPriority: Int? = null,
        competingPrioritySource: String? = null,
        competingProtected: Boolean? = null
    ): JSONObject {
        return JSONObject().apply {
            put("target", target)
            put("feedback_key", feedbackKey)
            put("feedback_key_source", "companion")
            put("feedback_key_generated", false)
            put("outcome", outcome)
            put("reason", reason)
            put("decision_signature", signature)
            put("decision_signature_version", 1)
            put("effective_priority", effectivePriority)
            put("base_priority", basePriority)
            put("mode", mode)
            put("priority_age_ms", 30_000L)
            put("priority_fresh_for_ms", 600_000L)
            put("priority_decay_per_hour", 12.0)
            put("priority_reason", priorityReason)
            put("visible_line_count", 4)
            put("min_visible_lines", 3)
            put("min_takeover_priority", 25)
            put("selected", selected)
            put("candidate", candidate)
            priorityMargin?.let { put("priority_margin", it) }
            competingMode?.let { put("competing_mode", it) }
            competingPriority?.let { put("competing_priority", it) }
            competingPrioritySource?.let { put("competing_priority_source", it) }
            competingProtected?.let { put("competing_protected", it) }
        }
    }

    private fun soakRow(
        timestampMs: Long,
        batteryLevel: Int,
        recording: Boolean,
        audioRecordActive: Boolean,
        micHardwareActive: Boolean,
        micSilenced: Boolean
    ): JSONObject {
        return JSONObject().apply {
            put("type", "battery_runtime")
            put("timestamp_ms", timestampMs)
            put("battery_level", batteryLevel)
            put("battery_charging", false)
            put("battery_average_drain_percent_per_hour", 100 - batteryLevel)
            put("recording", recording)
            put("audio_record_active", audioRecordActive)
            put("mic_hardware_active", micHardwareActive)
            put("mic_silenced_by_system", micSilenced)
            put("chunk_duration_ms", RecorderBatteryLifePolicy.AUDIO_CHUNK_DURATION_MS)
            put("audio_read_buffer_ms", RecorderBatteryLifePolicy.AUDIO_READ_BUFFER_MS)
            put("sample_rate_hz", 16_000)
            put("aac_bit_rate_bps", 32_000)
            putCurrentBatteryProfile()
        }
    }

    private fun soakMicStatusRow(
        timestampMs: Long,
        recording: Boolean,
        audioRecordActive: Boolean,
        micHardwareActive: Boolean,
        micSilenced: Boolean
    ): JSONObject {
        return JSONObject().apply {
            put("type", "status_snapshot")
            put("timestamp_ms", timestampMs)
            put("recording", recording)
            put("audio_record_active", audioRecordActive)
            put("mic_hardware_active", micHardwareActive)
            put("mic_silenced_by_system", micSilenced)
            put("mic_session_present", true)
            put("mic_session_active", !micSilenced && micHardwareActive)
            put("mic_session_observable", true)
            put("chunk_duration_ms", RecorderBatteryLifePolicy.AUDIO_CHUNK_DURATION_MS)
            put("audio_read_buffer_ms", RecorderBatteryLifePolicy.AUDIO_READ_BUFFER_MS)
            put("sample_rate_hz", 16_000)
            put("aac_bit_rate_bps", 32_000)
            putCurrentBatteryProfile()
        }
    }

    private fun soakMicHeartbeatRow(timestampMs: Long): JSONObject {
        return JSONObject().apply {
            put("type", "mic_heartbeat")
            put("timestamp_ms", timestampMs)
            put("mic_heartbeat_reason", "periodic-status")
            put("mic_heartbeat_interval_ms", RecorderBatteryLifePolicy.MIC_HEARTBEAT_INTERVAL_MS)
            put("routine_maintenance_interval_ms", RecorderBatteryLifePolicy.ROUTINE_MAINTENANCE_INTERVAL_MS)
            put("mic_capture_contract", "always_on")
            put("recorder_enabled", true)
            put("recording", true)
            put("recorder_service_recording", true)
            put("audio_record_active", true)
            put("mic_hardware_active", true)
            put("mic_silenced_by_system", false)
            put("mic_session_present", true)
            put("mic_session_active", true)
            put("mic_session_observable", true)
            put("chunk_duration_ms", RecorderBatteryLifePolicy.AUDIO_CHUNK_DURATION_MS)
            put("audio_read_buffer_ms", RecorderBatteryLifePolicy.AUDIO_READ_BUFFER_MS)
            put("sample_rate_hz", 16_000)
            put("aac_bit_rate_bps", 32_000)
        }
    }

    private fun soakDynamicFaceRow(timestampMs: Long): JSONObject {
        return JSONObject().apply {
            put("type", "dynamic_face")
            put("timestamp_ms", timestampMs)
            put("trigger_event", "synthetic-strict-soak")
            put("dynamic_face_mode", "agent_priority_smoke")
            put("dynamic_face_priority", 80)
            put("dynamic_face_priority_base", 80)
            put("dynamic_face_priority_source", "agent")
            put("dynamic_face_visible_line_count", 4)
            put("agent_face_dynamic_context_selection_outcome", "selected")
            put("agent_face_dynamic_context_feedback_key", "watch5-priority-smoke-dynamic-selected")
            putAgentExecutorEvidence()
            putWatchfaceDecisionTrace("dynamic_face")
        }
    }

    private fun soakHealthSnapshotRow(timestampMs: Long): JSONObject {
        return JSONObject().apply {
            put("type", "health_snapshot")
            put("timestamp_ms", timestampMs)
            put("health_snapshot_reason", "periodic-status")
            put("health_snapshot_interval_ms", RecorderBatteryLifePolicy.STATUS_SNAPSHOT_INTERVAL_MS)
            put("heart_rate_available", true)
            put("heart_rate_bpm", 72.0)
            put("heart_rate_at_ms", timestampMs)
            put("heart_rate_source", "health_services_passive")
            put("heart_rate_sample_quality", "accepted")
            put("movement_active", false)
            put("recording", true)
            put("audio_record_active", true)
            put("mic_hardware_active", true)
            put("mic_silenced_by_system", false)
            put("last_drive_status", "Uploaded health batch")
            put("drive_last_operation", "health_upload")
            put("drive_last_stage", "response")
            put("drive_last_success", true)
            put("drive_last_http_code", 200)
            put("drive_folder_known", true)
            put("drive_account_email", "watch-uploader@example.com")
            put("drive_account_identity_at_ms", timestampMs)
            put("samsung_heart_rate_continuous_at_ms", timestampMs)
            put("samsung_heart_rate_continuous_raw_timestamp", timestampMs)
            put("samsung_heart_rate_continuous_timestamp_mode", "epoch_ms")
            put("samsung_heart_rate_continuous_capture_reason", "periodic_snapshot")
            put("samsung_heart_rate_continuous_samples_seen", timestampMs / 60_000L)
            put("samsung_heart_rate_continuous_ibi_samples_seen", timestampMs / 60_000L)
            put("samsung_heart_rate_continuous_heart_rate_bpm", 72.0)
            put("samsung_heart_rate_continuous_heart_rate_status_label", "SAMSUNG_STATUS_SUCCESS")
            put("samsung_heart_rate_continuous_ibi_ms", JSONArray(listOf(800, 812)))
            put("samsung_heart_rate_continuous_ibi_status", JSONArray(listOf(0, 0)))
            put("samsung_heart_rate_continuous_ibi_count", 2)
            put("samsung_heart_rate_continuous_ibi_status_count", 2)
            put("samsung_heart_rate_continuous_clean_ibi_count", 2)
            put("samsung_heart_rate_continuous_low_confidence_ibi_count", 0)
            put("samsung_heart_rate_continuous_non_positive_ibi_count", 0)
            put("samsung_heart_rate_continuous_ibi_status_mismatch", false)
            putCurrentBatteryProfile()
            putAgentExecutorEvidence()
        }
    }

    private fun removeSamsungHeartRateContinuousEvidence(row: JSONObject): JSONObject {
        val keysToRemove = mutableListOf<String>()
        val keys = row.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (key.startsWith("samsung_heart_rate_continuous_")) {
                keysToRemove += key
            }
        }
        keysToRemove.forEach { key -> row.remove(key) }
        return row
    }

    private fun soakComplicationInsightRow(timestampMs: Long): JSONObject {
        return JSONObject().apply {
            put("type", "complication_insight")
            put("timestamp_ms", timestampMs)
            put("trigger_event", "synthetic-strict-soak")
            put("complication_mode", "agent_priority_smoke")
            put("complication_visible_line_count", 4)
            put("complication_dynamic_selected_mode", "agent_priority_smoke")
            put("complication_dynamic_selected_priority", 80)
            put("complication_dynamic_selected_priority_source", "agent")
            putAgentExecutorEvidence()
            putWatchfaceDecisionTrace("complication")
        }
    }

    private fun soakDriveManifestRow(timestampMs: Long): JSONObject {
        return JSONObject().apply {
            put("type", "drive_manifest")
            put("timestamp_ms", timestampMs)
            put("drive_manifest_operation", "health_upload")
            put("drive_manifest_status", "uploaded_verified")
            put("drive_manifest_success", true)
            put("drive_manifest_verified", true)
            put("drive_manifest_kind", "HealthBatch")
            put("drive_manifest_action", "SkipVerified")
            put("drive_manifest_delete_local_after_verified", true)
            put("drive_manifest_reason", "remote_hash_and_size_verified")
            put("drive_manifest_local_size_bytes", 12345)
            put("drive_manifest_remote_size_bytes", 12345)
            put("drive_manifest_local_sha256", "abc123")
            put("drive_manifest_remote_sha256", "abc123")
            put("drive_manifest_remote_path", "ClawHark/2026-05-28/health/health.jsonl")
        }
    }

    private fun soakDriveTransferAttributionRow(timestampMs: Long): JSONObject {
        return JSONObject().apply {
            put("type", "drive_transfer_attribution")
            put("timestamp_ms", timestampMs)
            put("drive_transfer_attribution_reason", "recording-upload-batch-finished")
            put("drive_transfer_attribution_schema_version", 1)
            put("drive_transfer_session_id", "recording_upload:${timestampMs - 353_000L}")
            put("drive_transfer_session_operation", "recording_upload")
            put("drive_transfer_session_reason", "trickle_budgeted+normal+mic_never_disabled")
            put("drive_transfer_session_active", false)
            put("drive_transfer_session_started_at_ms", timestampMs - 353_000L)
            put("drive_transfer_session_updated_at_ms", timestampMs)
            put("drive_transfer_session_finished_at_ms", timestampMs)
            put("drive_transfer_session_duration_ms", 353_000L)
            put("drive_transfer_session_file_count", 73)
            put("drive_transfer_session_success_count", 73)
            put("drive_transfer_session_failure_count", 0)
            put("drive_transfer_session_verified_count", 73)
            put("drive_transfer_session_bytes", 662_800_000L)
            put("drive_transfer_session_uploaded_bytes", 662_800_000L)
            put("drive_transfer_session_downloaded_bytes", 0L)
            put("drive_transfer_session_succeeded_bytes", 662_800_000L)
            put("drive_transfer_session_failed_bytes", 0L)
            put("drive_transfer_session_average_bytes_per_second", 1_877_620.397)
            put("drive_transfer_session_battery_start_level", 83)
            put("drive_transfer_session_battery_end_level", 82)
            put("drive_transfer_session_battery_delta_percent", 1)
            put("drive_transfer_session_battery_drain_percent_per_hour", 10.198)
            put("drive_transfer_last_operation", "recording_upload")
            put("drive_transfer_last_direction", "upload")
            put("drive_transfer_last_kind", "AudioChunk")
            put("drive_transfer_last_success", true)
            put("drive_transfer_last_verified", true)
            put("drive_transfer_last_bytes", 9_080_000L)
            put("drive_transfer_last_at_ms", timestampMs)
        }
    }

    private fun soakAgentUpdateBundleRow(timestampMs: Long): JSONObject {
        return JSONObject().apply {
            put("type", "agent_update_bundle")
            put("timestamp_ms", timestampMs)
            put("agent_update_bundle_schema_version", 1)
            put("agent_update_bundle_role", "watch_executor_feedback")
            put("agent_update_bundle_target", "agent")
            put("agent_update_bundle_contains_overlay", false)
            put("agent_update_bundle_reason", "agent_primary_decision")
            put("agent_update_bundle_executed_mode", "agent_priority_smoke")
            put("agent_update_bundle_standing_directive_count", 6)
            put("agent_update_bundle_standing_directive_names", standingDirectiveNamesArray())
            put("agent_update_bundle_standing_directive_required_signals", standingDirectiveSignalsArray())
            put("agent_update_bundle_standing_directive_feedback_keys", standingDirectiveFeedbackKeysArray())
            putAgentExecutorEvidence()
        }
    }

    private fun soakStressRow(timestampMs: Long): JSONObject {
        return JSONObject().apply {
            put("type", "stress")
            put("timestamp_ms", timestampMs)
            put("stress_available", true)
            put("stress_score", 42)
            put("stress_level", "steady")
            put("stress_confidence", 0.72)
        }
    }

    private fun soakHeartRateRow(timestampMs: Long): JSONObject {
        return JSONObject().apply {
            put("type", "heart_rate")
            put("timestamp_ms", timestampMs)
            put("heart_rate_bpm", 72 + ((timestampMs / (5 * 60 * 1000L)) % 6))
            put("heart_rate_source", "health_services_passive")
            put("heart_rate_sample_quality", "accepted")
        }
    }

    private fun soakRejectedHeartRateRow(timestampMs: Long): JSONObject {
        return JSONObject().apply {
            put("type", "heart_rate_rejected")
            put("timestamp_ms", timestampMs)
            put("heart_rate_rejected_reason", "battery_profile_duplicate_band")
            put("heart_rate_source", "health_services_passive")
        }
    }

    private fun JSONObject.putAgentExecutorEvidence(): JSONObject {
        put("agent_executor_schema_version", 1)
        put("agent_decision_authority", "Agent")
        put("agent_is_decision_authority", true)
        put("watch_executor_role", "DirectAgentExecutor")
        put("watch_executor_boundary", "execute_agent_with_jit_overlay_and_safety_feedback")
        put("agent_watch_relationship", "boss_employee")
        put("agent_is_boss", true)
        put("watch_is_employee", true)
        put(
            "watch_executor_allowed_autonomy",
            JSONArray(AgentExecutorBridgeFields.WATCH_EXECUTOR_ALLOWED_AUTONOMY)
        )
        put(
            "watch_executor_never_allowed",
            JSONArray(AgentExecutorBridgeFields.WATCH_EXECUTOR_NEVER_ALLOWED)
        )
        put("watch_executor_must_report_overlay", true)
        put("agent_standing_directive_count", 6)
        put("agent_standing_directive_names", standingDirectiveNamesArray())
        put("agent_standing_directive_required_signals", standingDirectiveSignalsArray())
        put("agent_standing_directive_feedback_keys", standingDirectiveFeedbackKeysArray())
        put("mic_contract_state", "Capturing")
        put("mic_contract_action", "None")
        put("mic_contract_blocks_agent", false)
        put("mic_contract_capturing", true)
        put("adaptive_battery_pressure", "Normal")
        put("adaptive_battery_mic_always_on", true)
        put("adaptive_battery_recording_upload_interval_ms", RecorderBatteryLifePolicy.RECORDING_UPLOAD_TRICKLE_INTERVAL_MS)
        put("adaptive_battery_recording_upload_strategy", RecordingUploadBudgetPolicy.STRATEGY)
        put(
            "adaptive_battery_recording_upload_max_files_per_window",
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_NORMAL_MAX_FILES_PER_WINDOW
        )
        put("adaptive_battery_health_upload_interval_ms", RecorderBatteryLifePolicy.HEALTH_UPLOAD_INTERVAL_MS)
        put(
            "adaptive_battery_investigation_upload_interval_ms",
            RecorderBatteryLifePolicy.INVESTIGATION_UPLOAD_INTERVAL_MS
        )
        put("adaptive_battery_agent_face_sync_interval_ms", RecorderBatteryLifePolicy.AGENT_FACE_SYNC_INTERVAL_MS)
        put(
            "adaptive_battery_health_presentation_refresh_min_ms",
            RecorderBatteryLifePolicy.HEALTH_PRESENTATION_REFRESH_MIN_MS
        )
        put("watch_family", "Samsung")
        put("capability_microphone", "Proven")
        put("capability_drive_sync", "Proven")
        put("capability_live_heart_rate", "Proven")
        put("capability_live_hrv", "Proven")
        put("capability_movement", "Proven")
        put("capability_drive_background_images", "Proven")
        put("capability_blockers", JSONArray())
        put("physiology_state", "Recovered")
        put("physiology_score", 18)
        put("physiology_confidence", 0.8)
        put("physiology_mental_stress_eligible", true)
        put("physiology_primary_driver", "hrv")
        put("physiology_fresh_signal_count", 3)
        put("physiology_heart_rate_baseline_maturity", 1.0)
        put("physiology_hrv_baseline_maturity", 1.0)
        put("physiology_heart_rate_score", 12.0)
        put("physiology_hrv_score", 18.0)
        put("physiology_stress_model_score", 22)
        put(
            "physiology_evidence",
            JSONArray()
                .put("hr=72")
                .put("rmssd=42")
                .put("stress=22")
                .put("hr_base_maturity=100pct")
                .put("hrv_base_maturity=100pct")
                .put("signals=3")
                .put("movement=still")
        )
        put("movement_mode", "Still")
        put("movement_mode_confidence", 0.75)
        put("movement_mode_source", "activity")
        put("movement_suppresses_mental_stress", false)
        put("movement_mode_evidence", JSONArray().put("activity=USER_ACTIVITY_STILL"))
        put("agent_execution_owner", "Agent")
        put("agent_execution_outcome", "ExecuteAgent")
        put("agent_executed_mode", "agent_priority_smoke")
        return this
    }

    private fun JSONObject.putWatchfaceDecisionTrace(surface: String): JSONObject {
        put("watchface_decision_trace_schema_version", 1)
        put("watchface_decision_trace_surface", surface)
        put("watchface_decision_trace_presentation_mode", "agent_priority_smoke")
        put("watchface_decision_trace_owner", "Agent")
        put("watchface_decision_trace_outcome", "ExecuteAgent")
        put("watchface_decision_trace_reason", "agent_primary_decision")
        put("watchface_decision_trace_why", "agent_primary_decision")
        put("watchface_decision_trace_decision_authority", "Agent")
        put("watchface_decision_trace_agent_is_authority", true)
        put("watchface_decision_trace_executor_role", "DirectAgentExecutor")
        put("watchface_decision_trace_executed_mode", "agent_priority_smoke")
        put("watchface_decision_trace_feedback_key", "watch5-priority-smoke-dynamic-selected")
        put("watchface_decision_trace_evidence", JSONArray().put("Agent payload selected"))
        put("watchface_decision_trace_evidence_count", 1)
        put("watchface_decision_trace_evidence_present", true)
        put("watchface_decision_trace_visible_lines", JSONArray().put("Focus").put("Next").put("Now"))
        put("watchface_decision_trace_visible_line_count", 3)
        put("watchface_decision_trace_payload_drive_backed", true)
        put("watchface_decision_trace_payload_expired", false)
        put("watchface_decision_trace_agent_present", true)
        put("watchface_decision_trace_local_dynamic_present", false)
        put("watchface_decision_trace_local_overlay_present", false)
        put("watchface_decision_trace_agent_can_learn", true)
        return this
    }

    private fun standingDirectiveNamesArray(): JSONArray {
        return JSONArray()
            .put("always_on_microphone")
            .put("sensor_quality_and_stress")
            .put("cycling_zone_2")
            .put("multi_watch_data_completeness")
            .put("battery_16h")
            .put("drive_control_plane_integrity")
    }

    private fun standingDirectiveSignalsArray(): JSONArray {
        return JSONArray()
            .put("mic_contract")
            .put("accepted_hrv_or_capability_gap")
            .put("trusted_cycling_context")
            .put("observed_drain_percent_per_hour")
            .put("mic_governor_preserved")
            .put("mic_runtime_proven")
            .put("mic_preserved")
            .put("drive_manifest_integrity")
    }

    private fun standingDirectiveFeedbackKeysArray(): JSONArray {
        return JSONArray()
            .put("directive-always-on-microphone")
            .put("directive-sensor-quality-and-stress")
            .put("directive-cycling-zone-2")
            .put("directive-multi-watch-data-completeness")
            .put("directive-battery-16h")
            .put("directive-drive-control-plane-integrity")
    }

    private fun JSONObject.putCurrentBatteryProfile() {
        put("battery_profile_name", "16h_mic_always_on")
        put("battery_target_runtime_ms", RecorderBatteryLifePolicy.TARGET_RUNTIME_MS)
        put("battery_target_max_drain_percent_per_hour", RecorderBatteryLifePolicy.TARGET_MAX_DRAIN_PERCENT_PER_HOUR)
        put("recording_upload_interval_ms", RecorderBatteryLifePolicy.RECORDING_UPLOAD_INTERVAL_MS)
        put("recording_upload_policy", RecordingUploadBudgetPolicy.POLICY)
        put("recording_upload_strategy", RecordingUploadBudgetPolicy.STRATEGY)
        put("recording_upload_trickle_interval_ms", RecorderBatteryLifePolicy.RECORDING_UPLOAD_TRICKLE_INTERVAL_MS)
        put("recording_upload_backlog_drain_retry_ms", RecorderBatteryLifePolicy.RECORDING_UPLOAD_BACKLOG_DRAIN_RETRY_MS)
        put(
            "recording_upload_normal_max_files_per_window",
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_NORMAL_MAX_FILES_PER_WINDOW
        )
        put(
            "recording_upload_charging_max_files_per_window",
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_CHARGING_MAX_FILES_PER_WINDOW
        )
        put(
            "recording_upload_pressure_max_files_per_window",
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_PRESSURE_MAX_FILES_PER_WINDOW
        )
        put(
            "recording_upload_critical_max_files_per_window",
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_CRITICAL_MAX_FILES_PER_WINDOW
        )
        put(
            "recording_upload_force_max_files_per_window",
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_FORCE_MAX_FILES_PER_WINDOW
        )
        put(
            "recording_upload_force_critical_max_files_per_window",
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_FORCE_CRITICAL_MAX_FILES_PER_WINDOW
        )
        put("startup_recording_upload_enabled", RecorderBatteryLifePolicy.STARTUP_RECORDING_UPLOAD_ENABLED)
        put("startup_health_upload_enabled", RecorderBatteryLifePolicy.STARTUP_HEALTH_UPLOAD_ENABLED)
        put("startup_agent_face_sync_enabled", RecorderBatteryLifePolicy.STARTUP_AGENT_FACE_SYNC_ENABLED)
        put("startup_battery_telemetry_enabled", RecorderBatteryLifePolicy.STARTUP_BATTERY_TELEMETRY_ENABLED)
        val pendingChunks = optInt(
            "pending_local_chunks",
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_NORMAL_MAX_FILES_PER_WINDOW + 1
        ).coerceAtLeast(0)
        val batchLimit = RecorderBatteryLifePolicy.RECORDING_UPLOAD_NORMAL_MAX_FILES_PER_WINDOW
            .coerceAtMost(pendingChunks)
        put("recording_upload_batch_limit", batchLimit)
        put("recording_upload_pending_at_decision", pendingChunks)
        put("recording_upload_expected_remaining_after_batch", (pendingChunks - batchLimit).coerceAtLeast(0))
        put("recording_upload_budget_reason", "trickle_budgeted+normal+mic_never_disabled")
        put("health_upload_interval_ms", RecorderBatteryLifePolicy.HEALTH_UPLOAD_INTERVAL_MS)
        put("investigation_upload_interval_ms", RecorderBatteryLifePolicy.INVESTIGATION_UPLOAD_INTERVAL_MS)
        put("agent_face_sync_interval_ms", RecorderBatteryLifePolicy.AGENT_FACE_SYNC_INTERVAL_MS)
        put("agent_face_render_interval_ms", RecorderBatteryLifePolicy.AGENT_FACE_RENDER_INTERVAL_MS)
        put("main_activity_refresh_ms", RecorderBatteryLifePolicy.MAIN_ACTIVITY_REFRESH_MS)
        put("startup_agent_face_sync_enabled", RecorderBatteryLifePolicy.STARTUP_AGENT_FACE_SYNC_ENABLED)
        put("battery_telemetry_interval_ms", RecorderBatteryLifePolicy.BATTERY_TELEMETRY_INTERVAL_MS)
        put("mic_health_check_interval_ms", RecorderBatteryLifePolicy.MIC_HEALTH_CHECK_INTERVAL_MS)
        put("mic_heartbeat_interval_ms", RecorderBatteryLifePolicy.MIC_HEARTBEAT_INTERVAL_MS)
        put("routine_maintenance_interval_ms", RecorderBatteryLifePolicy.ROUTINE_MAINTENANCE_INTERVAL_MS)
        put("status_snapshot_interval_ms", RecorderBatteryLifePolicy.STATUS_SNAPSHOT_INTERVAL_MS)
        put("audio_progress_log_interval_ms", RecorderBatteryLifePolicy.AUDIO_PROGRESS_LOG_INTERVAL_MS)
        put("watchdog_healthy_restart_interval_ms", RecorderBatteryLifePolicy.WATCHDOG_HEALTHY_RESTART_INTERVAL_MS)
        put("watchdog_immediate_restart_delay_ms", RecorderBatteryLifePolicy.WATCHDOG_IMMEDIATE_RESTART_DELAY_MS)
        put("health_presentation_refresh_min_ms", RecorderBatteryLifePolicy.HEALTH_PRESENTATION_REFRESH_MIN_MS)
        put("health_presentation_refresh_keepalive_ms", RecorderBatteryLifePolicy.HEALTH_PRESENTATION_REFRESH_KEEPALIVE_MS)
        put("heart_rate_complication_refresh_min_ms", RecorderBatteryLifePolicy.HEART_RATE_COMPLICATION_REFRESH_MIN_MS)
        put(
            "heart_rate_complication_refresh_keepalive_ms",
            RecorderBatteryLifePolicy.HEART_RATE_COMPLICATION_REFRESH_KEEPALIVE_MS
        )
        put("dynamic_face_event_emit_interval_ms", RecorderBatteryLifePolicy.DYNAMIC_FACE_EVENT_EMIT_INTERVAL_MS)
        put("complication_event_emit_interval_ms", RecorderBatteryLifePolicy.COMPLICATION_EVENT_EMIT_INTERVAL_MS)
        put("stress_event_emit_interval_ms", RecorderBatteryLifePolicy.STRESS_EVENT_EMIT_INTERVAL_MS)
        put("stress_event_keepalive_interval_ms", RecorderBatteryLifePolicy.STRESS_EVENT_KEEPALIVE_INTERVAL_MS)
        put("continuous_health_services_measure_enabled", RecorderBatteryLifePolicy.CONTINUOUS_HEALTH_SERVICES_MEASURE_ENABLED)
        put("raw_heart_rate_sensor_fallback_enabled", RecorderBatteryLifePolicy.RAW_HEART_RATE_SENSOR_FALLBACK_ENABLED)
        put("raw_heartbeat_hrv_enabled", RecorderBatteryLifePolicy.RAW_HEARTBEAT_HRV_ENABLED)
        put(
            "samsung_heart_rate_continuous_hrv_enabled",
            RecorderBatteryLifePolicy.SAMSUNG_HEART_RATE_CONTINUOUS_HRV_ENABLED
        )
        put(
            "samsung_eda_continuous_tracking_enabled",
            RecorderBatteryLifePolicy.SAMSUNG_EDA_CONTINUOUS_TRACKING_ENABLED
        )
        put(
            "continuous_samsung_health_sensor_tracking_enabled",
            RecorderBatteryLifePolicy.CONTINUOUS_SAMSUNG_HEALTH_SENSOR_TRACKING_ENABLED
        )
        put(
            "samsung_heart_rate_continuous_hrv_emit_interval_ms",
            RecorderBatteryLifePolicy.SAMSUNG_HEART_RATE_CONTINUOUS_HRV_EMIT_INTERVAL_MS
        )
        put(
            "samsung_heart_rate_continuous_diagnostic_interval_ms",
            RecorderBatteryLifePolicy.SAMSUNG_HEART_RATE_CONTINUOUS_DIAGNOSTIC_INTERVAL_MS
        )
        put("passive_heart_rate_enabled", RecorderBatteryLifePolicy.PASSIVE_HEART_RATE_ENABLED)
        put("passive_user_activity_enabled", RecorderBatteryLifePolicy.PASSIVE_USER_ACTIVITY_ENABLED)
        put("passive_activity_min_update_interval_ms", RecorderBatteryLifePolicy.PASSIVE_ACTIVITY_MIN_UPDATE_INTERVAL_MS)
        put(
            "rejected_activity_diagnostic_min_interval_ms",
            RecorderBatteryLifePolicy.REJECTED_ACTIVITY_DIAGNOSTIC_MIN_INTERVAL_MS
        )
        put("passive_daily_metrics_enabled", RecorderBatteryLifePolicy.PASSIVE_DAILY_METRICS_ENABLED)
        put(
            "accelerometer_movement_summary_enabled",
            RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_SUMMARY_ENABLED
        )
        put(
            "accelerometer_movement_summary_interval_ms",
            RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_SUMMARY_INTERVAL_MS
        )
        put(
            "accelerometer_movement_min_samples",
            RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_MIN_SAMPLES
        )
        put(
            "accelerometer_movement_active_std_g",
            RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_ACTIVE_STD_G
        )
        put(
            "accelerometer_movement_active_max_delta_g",
            RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_ACTIVE_MAX_DELTA_G
        )
    }

    private fun writePredeployVerifierSourceContractFixtures(root: File) {
        File(root, "skills/clawhark-watch/scripts").apply { mkdirs() }
        File(root, "skills/clawhark-watch/scripts/agent_face_payload.py")
            .writeText(File("../skills/clawhark-watch/scripts/agent_face_payload.py").readText())
        File(root, "skills/clawhark-watch/scripts/analyze_war_logs.py")
            .writeText(File("../skills/clawhark-watch/scripts/analyze_war_logs.py").readText())
        File(root, "skills/clawhark-watch/scripts/agent_field_proof_contract.py")
            .writeText(File("../skills/clawhark-watch/scripts/agent_field_proof_contract.py").readText())
        File(root, "skills/clawhark-watch/scripts/agent_watchface_trace.py")
            .writeText(File("../skills/clawhark-watch/scripts/agent_watchface_trace.py").readText())

        File(root, "app").mkdirs()
        File(root, "app/build.gradle.kts").writeText(
            """
            android {
                namespace = "ai.etti.clawhark"
                defaultConfig {
                    applicationId = "ai.etti.clawhark"
                    targetSdk = 33
                }
            }
            """.trimIndent()
        )
        File(root, "app/src/main").mkdirs()
        File(root, "app/src/main/AndroidManifest.xml").writeText(
            """
            <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                <uses-feature android:name="android.hardware.microphone" android:required="true" />
                <uses-permission android:name="android.permission.RECORD_AUDIO" />
                <uses-permission android:name="android.permission.BODY_SENSORS" />
                <uses-permission android:name="android.permission.BODY_SENSORS_BACKGROUND" />
                <uses-permission android:name="android.permission.health.READ_HEART_RATE" />
                <uses-permission android:name="android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND" />
                <uses-permission android:name="com.samsung.android.hardware.sensormanager.permission.READ_ADDITIONAL_HEALTH_DATA" />
                <uses-permission android:name="android.permission.ACTIVITY_RECOGNITION" />
                <uses-permission android:name="android.permission.FOREGROUND_SERVICE_MICROPHONE" />
                <uses-permission android:name="android.permission.FOREGROUND_SERVICE_HEALTH" />
                <application android:label="ClawHark" android:icon="@mipmap/ic_launcher">
                    <activity android:name=".MainActivity">
                        <intent-filter>
                            <category android:name="android.intent.category.LAUNCHER" />
                        </intent-filter>
                    </activity>
                    <service
                        android:name=".RecordingService"
                        android:foregroundServiceType="microphone|health" />
                    <meta-data
                        android:name="android.support.wearable.complications.SUPPORTED_TYPES"
                        android:value="SHORT_TEXT,LONG_TEXT,RANGED_VALUE,LARGE_IMAGE" />
                    <meta-data
                        android:name="androidx.wear.watchface.complications.datasource.SAFE_WATCH_FACE_SUPPORTED_TYPES"
                        android:value="SHORT_TEXT,LONG_TEXT,PHOTO_IMAGE" />
                    <meta-data
                        android:name="android.support.wearable.complications.UPDATE_PERIOD_SECONDS"
                        android:value="900" />
                    <meta-data
                        android:name="android.support.wearable.complications.UPDATE_PERIOD_SECONDS"
                        android:value="900" />
                </application>
            </manifest>
            """.trimIndent()
        )
        listOf("mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi").forEach { density ->
            File(root, "app/src/main/res/mipmap-$density").apply { mkdirs() }
            File(root, "app/src/main/res/mipmap-$density/ic_launcher.png").writeText("png")
        }

        File(root, "watchface").mkdirs()
        File(root, "watchface/build.gradle.kts").writeText(
            """
            android {
                namespace = "ai.etti.clawhark.face"
                defaultConfig {
                    applicationId = "ai.etti.clawhark.face"
                }
            }
            """.trimIndent()
        )
        File(root, "watchface/src/main").mkdirs()
        File(root, "watchface/src/main/AndroidManifest.xml").writeText(
            """
            <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                <application android:hasCode="false" android:label="ClawHark">
                    <property
                        android:name="com.google.wear.watchface.format.version"
                        android:value="1" />
                </application>
            </manifest>
            """.trimIndent()
        )
        File(root, "watchface/src/main/res/raw").apply { mkdirs() }
        File(root, "watchface/src/main/res/raw/watchface.xml").writeText(
            """
            <WatchFace>
                <Group name="NeutralBackground" />
                <ComplicationSlot
                    x="0" y="0" width="450" height="450"
                    name="ClawHarkBackground"
                    supportedTypes="PHOTO_IMAGE">
                    <Complication type="PHOTO_IMAGE">
                        <PartImage x="0" y="0" width="450" height="450">
                            <Image resource="[COMPLICATION.PHOTO_IMAGE]" />
                        </PartImage>
                    </Complication>
                </ComplicationSlot>
                <ComplicationSlot x="40" y="104" width="370" height="284">
                    <Complication type="LONG_TEXT">
                        <PartText x="28" y="50" width="314" height="228">
                        </PartText>
                    </Complication>
                </ComplicationSlot>
                RecordingComplicationService
                HeartRateComplicationService
                StressComplicationService
                <PartDraw x="0" y="0" width="450" height="450" name="OpenClawHarkTapTarget">
                    <Launch target="ai.etti.clawhark/ai.etti.clawhark.AgentFaceActivity" />
                    <Rectangle x="0" y="0" width="450" height="450">
                        <Fill color="#01000000" />
                    </Rectangle>
                </PartDraw>
            </WatchFace>
            """.trimIndent()
        )

        val sourceDir = File(root, "app/src/main/java/ai/etti/clawhark").apply { mkdirs() }
        val testSourceDir = File(root, "app/src/test/java/ai/etti/clawhark").apply { mkdirs() }
        File(testSourceDir, "Watch5ProDeploymentScenarioTest.kt").writeText(
            """
            class Watch5ProDeploymentScenarioTest {
                fun watch5ProUrgentDynamicContextTieLosesToFreshLocalHighHr() {
                    "urgent-weather-tie"
                    assertEquals("selected", event.getString("agent_face_dynamic_context_selection_outcome"))
                    "agent_face_dynamic_context_priority_margin"
                    assertEquals(0, event.getInt("dynamic_face_competing_priority_margin"))
                    assertEquals(0, event.getInt("agent_face_dynamic_context_priority_margin"))
                }

                fun watch5ProUrgentRootDriveTieDoesNotPreemptFreshLocalHighHr() {
                    "urgent-root-tie"
                    assertEquals("selected_drive", event.getString("agent_face_priority_selection_outcome"))
                    "agent_face_priority_selection_margin"
                    assertEquals(0, event.getInt("agent_face_priority_selection_margin"))
                }
            }
            """.trimIndent()
        )
        val dynamicContextAuditFields = listOf(
            "agent_face_dynamic_context_active",
            "agent_face_dynamic_context_eligible",
            "agent_face_dynamic_context_eligibility_reason",
            "agent_face_dynamic_context_priority_fresh_for_ms",
            "agent_face_dynamic_context_priority_requested_fresh_for_ms",
            "agent_face_dynamic_context_priority_decay_per_hour",
            "agent_face_dynamic_context_priority_requested_decay_per_hour",
            "agent_face_dynamic_context_visible_line_count",
            "agent_face_dynamic_context_min_visible_lines",
            "agent_face_dynamic_context_candidate",
            "agent_face_dynamic_context_selected",
            "agent_face_dynamic_context_selection_reason",
            "agent_face_dynamic_context_selection_outcome",
            "agent_face_dynamic_context_min_takeover_priority"
        )
        File(sourceDir, "AgentFaceAuditFields.kt").writeText(
            "fun decisionSignature(\n" +
                "SIGNATURE_FIELDS.joinToString\n" +
                "private val SIGNATURE_FIELDS = listOf(\n" +
                dynamicContextAuditFields.joinToString(separator = "\n") { "\"$it\"" } +
                "\n\"agent_face_dynamic_context_effective_priority\"\n" +
                "\n\"agent_face_dynamic_context_priority_margin\"\n" +
                "\"agent_face_dynamic_context_feedback_key\"\n" +
                "\"agent_face_dynamic_context_competing_mode\"\n" +
                "\"agent_face_dynamic_context_competing_priority\"\n" +
                "\"agent_face_dynamic_context_competing_priority_source\"\n" +
                "\"agent_face_dynamic_context_competing_protected\"\n" +
                "\"agent_face_dynamic_context_priority_future_skew_ms\"\n" +
                "\"agent_face_dynamic_context_priority_timestamp_fault\"\n" +
                "\"agent_face_dynamic_context_priority_requested_fresh_for_ms\"\n" +
                "\"agent_face_decision_signature\"\n" +
                "\"agent_face_decision_signature_version\"\n" +
                "\"agent_face_priority_fresh_for_ms\"\n" +
                "\"agent_face_priority_requested_fresh_for_ms\"\n" +
                "\"agent_face_priority_decay_per_hour\"\n" +
                "\"agent_face_priority_requested_decay_per_hour\"\n" +
                "\"agent_face_priority_reason\"\n" +
                "\"agent_face_feedback_key\"\n" +
                "\"agent_face_priority_selection_candidate\"\n" +
                "\"agent_face_priority_selection_selected\"\n" +
                "\"agent_face_priority_selection_reason\"\n" +
                "\"agent_face_priority_selection_outcome\"\n" +
                "\"agent_face_priority_selection_mode\"\n" +
                "\"agent_face_priority_selection_visible_line_count\"\n" +
                "\"agent_face_priority_selection_min_visible_lines\"\n" +
                "\"agent_face_priority_min_takeover_priority\"\n" +
                "\"agent_face_priority_selection_margin\"\n" +
                "\"agent_face_priority_selection_competing_mode\"\n" +
                "\"agent_face_priority_selection_competing_priority\"\n" +
                "\"agent_face_priority_selection_competing_priority_source\"\n" +
                "\"agent_face_priority_selection_competing_protected\"\n" +
                "\"agent_face_priority_feedback_schema_version\"\n" +
                "\"agent_face_priority_feedback_events\"\n" +
                "signatureFrom(json)\n" +
                "DECISION_SIGNATURE_VERSION\n" +
                "priority_below_takeover_threshold\n" +
                "competingDynamicState\n" +
                "competingLocalState\n" +
                "payload.priorityFreshForMs\n" +
                "payload.priorityDecayPerHour\n" +
                "payload.priorityReason\n" +
                "payload.feedbackKey\n" +
                "DynamicFacePriority.effectiveDecayPerHour(requested)\n" +
                "json.put(effectiveKey, effective)\n" +
                "rootPrioritySelectionReason\n" +
                "rootPrioritySelectionOutcome\n" +
                "preempted_by_local\n" +
                "val preemptedByPresentation = contextCandidate\n" +
                "val contextSelected = selectedDynamicState?.prioritySource == \"agent\" &&\n" +
                "!preemptedByPresentation\n" +
	                "val rootSelected = selectedDynamicState?.prioritySource == \"agent\" &&\n" +
	                "val safetyCompetitor = safetyPresentationCompetitorOrNull(\n" +
	                "candidateDynamicState\n" +
	                "val legacyRootSafetyCompetitor = safetyPresentationCompetitorOrNull(\n" +
	                "rootCandidateState\n" +
	                "safetyPresentationCompetitorForModeOrNull(presentationMode)\n" +
	                "drivePreemptedBySafety\n" +
	                "\"preempted_by_${'$'}safetyToken\"\n" +
                "AgentFaceVisibleLines.MIN_LINES\n" +
                "\"ineligible_\${eligibility.reason}\"\n" +
                "AgentDynamicContextContract.visibleLineCount\n"
        )
        File(sourceDir, "AgentDynamicContextContract.kt").writeText(
            """
            const val MIN_VISIBLE_LINES = 3
            fun normalizeMode() {}
            fun evidenceLines() {}
            fun visibleLineCount() {}
            """.trimIndent()
        )
        File(sourceDir, "DynamicFaceRules.kt").writeText(
            """
            AgentDynamicContextContract.normalizeMode
            AgentDynamicContextContract.evidenceLines
            AgentDynamicContextContract.hasMinimumVisibleLines
            fun isProtectedLocalDynamicState
            priority = movementHeartRatePriority(freshHrBpm)
            const val MOVEMENT_HEART_RATE_ATTENTION_PRIORITY = 64
            const val MOVEMENT_HEART_RATE_HIGH_PRIORITY = 90
            const val MOVEMENT_HEART_RATE_CRITICAL_PRIORITY = 94
            CyclingHeartRateZonePolicy.dynamicState(status, nowMs, cyclingZoneTarget)?.let { return it }
            """.trimIndent()
        )
	        File(sourceDir, "HealthSignalFreshness.kt").writeText(
	            """
	            const val MOVEMENT_RATE_CONTEXT_MS = 15 * 60 * 1000L
	            fun isMovementRateContextFresh(
	            isMovementRateContextFresh(stepsPerMinAtMs, nowMs)
	            isMovementRateContextFresh(distanceMPerMinAtMs, nowMs)
	            isMovementRateContextFresh(caloriesPerMinAtMs, nowMs)
	            const val BIKING_CONTEXT_MS = 2 * 60 * 60 * 1000L
	            fun isBikingContextFresh(
	            if (isBikingContextFresh(activityState, exerciseType, activityAtMs, nowMs)) return true
            """.trimIndent()
        )
	        File(sourceDir, "CyclingHeartRateZonePolicy.kt").writeText(
	            """
	            HealthSignalFreshness.isBikingContextFresh(
	            freshActivityContradictsCycling(status, nowMs)
	            HealthSignalFreshness.isMovementRateContextFresh(status.stepsPerMinAtMs, nowMs)
	            INFERRED_CYCLING_MIN_DISTANCE_M_PER_MIN
	            INFERRED_CYCLING_MIN_CALORIES_PER_MIN_WITHOUT_DISTANCE
	            fun isInferredCyclingContext(
            Cycling inferred
            """.trimIndent()
        )
        File(sourceDir, "DynamicFacePriority.kt").writeText(
            """
            const val DEFAULT_AGENT_PRIORITY = 50
            const val MAX_AGENT_FRESH_FOR_MS = 4 * 60 * 60 * 1000L
            coerceAtMost(MAX_AGENT_FRESH_FOR_MS)
            const val MIN_AGENT_DECAY_PER_HOUR = 1.0
            coerceAtLeast(MIN_AGENT_DECAY_PER_HOUR)
            const val SOFT_REMINDER_PRIORITY = 25
            const val MIN_AGENT_TAKEOVER_PRIORITY = SOFT_REMINDER_PRIORITY
            fun isValidCompanionPriorityValue(value: Any?) = true
            """.trimIndent()
        )
        File(sourceDir, "AgentFacePayload.kt").writeText(
            """
            validatePriorityField("payload", "priority")
            validatePriorityField("dynamic_face", "priority")
            DynamicFacePriority.isValidCompanionPriorityValue(value)
            """.trimIndent()
        )
        File(sourceDir, "RecorderBatteryLifePolicy.kt").writeText(
            """
            const val TARGET_RUNTIME_MS = 16 * 60 * 60 * 1000L
            const val TARGET_USABLE_BATTERY_PERCENT = 90.0
            const val TARGET_MAX_DRAIN_PERCENT_PER_HOUR = TARGET_USABLE_BATTERY_PERCENT / 16.0
            const val AUDIO_CHUNK_DURATION_MS = 30 * 60 * 1000L
            const val AUDIO_READ_BUFFER_MS = 10 * 1000L
            const val ZERO_AUDIO_REARM_READS = 3
            const val RECORDING_UPLOAD_INTERVAL_MS = MAX_DRIVE_UPLOAD_INTERVAL_MS
            const val MAX_DRIVE_UPLOAD_INTERVAL_MS = 30 * 60 * 1000L
            const val RECORDING_UPLOAD_TRICKLE_INTERVAL_MS = MAX_DRIVE_UPLOAD_INTERVAL_MS
            const val RECORDING_UPLOAD_NORMAL_MAX_FILES_PER_WINDOW = 24
            const val RECORDING_UPLOAD_CHARGING_MAX_FILES_PER_WINDOW = 96
            const val RECORDING_UPLOAD_PRESSURE_MAX_FILES_PER_WINDOW = 1
            const val RECORDING_UPLOAD_CRITICAL_MAX_FILES_PER_WINDOW = 0
            const val RECORDING_UPLOAD_FORCE_MAX_FILES_PER_WINDOW = 128
            const val RECORDING_UPLOAD_FORCE_CRITICAL_MAX_FILES_PER_WINDOW = 4
            const val HEALTH_UPLOAD_INTERVAL_MS = MAX_DRIVE_UPLOAD_INTERVAL_MS
            const val INVESTIGATION_UPLOAD_INTERVAL_MS = MAX_DRIVE_UPLOAD_INTERVAL_MS
            const val HEALTH_UPLOAD_FAILURE_RETRY_MS = 5 * 60 * 1000L
            const val RECORDING_UPLOAD_FAILURE_RETRY_MS = 5 * 60 * 1000L
            const val RECORDING_UPLOAD_BACKLOG_DRAIN_RETRY_MS = 60 * 1000L
            const val AGENT_FACE_SYNC_INTERVAL_MS = 30 * 60 * 1000L
            const val AGENT_FACE_RENDER_INTERVAL_MS = 60 * 1000L
            const val MAIN_ACTIVITY_REFRESH_MS = 60 * 1000L
            const val BATTERY_TELEMETRY_INTERVAL_MS = 60 * 60 * 1000L
            const val RECORDING_UPLOAD_WARNING_PENDING_CHUNKS = 72
            const val RECORDING_UPLOAD_VISIBLE_WARNING_PENDING_CHUNKS = 96
            const val HEALTH_UPLOAD_WARNING_PENDING_BATCHES = 24
            const val HEALTH_UPLOAD_VISIBLE_WARNING_PENDING_BATCHES = 36
            const val STARTUP_RECORDING_UPLOAD_ENABLED = true
            const val STARTUP_HEALTH_UPLOAD_ENABLED = true
            const val STARTUP_AGENT_FACE_SYNC_ENABLED = true
            const val STARTUP_BATTERY_TELEMETRY_ENABLED = true
            const val AGENT_FACE_BACKGROUND_IMAGES_ENABLED = true
            const val MIC_HEALTH_CHECK_INTERVAL_MS = 15 * 1000L
            const val MIC_HEARTBEAT_INTERVAL_MS = 5 * 60 * 1000L
            const val ROUTINE_MAINTENANCE_INTERVAL_MS = 5 * 60 * 1000L
            const val STATUS_SNAPSHOT_INTERVAL_MS = 15 * 60 * 1000L
            const val AUDIO_PROGRESS_LOG_INTERVAL_MS = 30 * 60 * 1000L
            const val WATCHDOG_HEALTHY_RESTART_INTERVAL_MS = 10 * 60 * 1000L
            const val WATCHDOG_IMMEDIATE_RESTART_DELAY_MS = 15 * 1000L
            const val HEALTH_PRESENTATION_REFRESH_MIN_MS = 60 * 1000L
            const val HEALTH_PRESENTATION_REFRESH_KEEPALIVE_MS = 15 * 60 * 1000L
            const val CENTER_COMPLICATION_UPDATE_PERIOD_SECONDS = 15 * 60
            const val HEART_RATE_COMPLICATION_REFRESH_MIN_MS = 60 * 1000L
            const val HEART_RATE_COMPLICATION_REFRESH_KEEPALIVE_MS = 15 * 60 * 1000L
            const val HEART_RATE_COMPLICATION_UPDATE_PERIOD_SECONDS = 15 * 60
            const val DYNAMIC_FACE_EVENT_EMIT_INTERVAL_MS = 15 * 60 * 1000L
            const val COMPLICATION_EVENT_EMIT_INTERVAL_MS = 15 * 60 * 1000L
            const val STRESS_EVENT_EMIT_INTERVAL_MS = 5 * 60 * 1000L
            const val STRESS_EVENT_KEEPALIVE_INTERVAL_MS = 15 * 60 * 1000L
            const val CONTINUOUS_HEALTH_SERVICES_MEASURE_ENABLED = false
            const val RAW_HEART_RATE_SENSOR_FALLBACK_ENABLED = false
            const val RAW_HEARTBEAT_HRV_ENABLED = false
            const val SAMSUNG_HEART_RATE_CONTINUOUS_HRV_ENABLED = true
            const val SAMSUNG_EDA_CONTINUOUS_TRACKING_ENABLED = false
            const val CONTINUOUS_SAMSUNG_HEALTH_SENSOR_TRACKING_ENABLED =
                SAMSUNG_HEART_RATE_CONTINUOUS_HRV_ENABLED || SAMSUNG_EDA_CONTINUOUS_TRACKING_ENABLED
            const val SAMSUNG_RAW_SENSOR_DIAGNOSTIC_ENABLED = true
            const val ACCELEROMETER_MOVEMENT_SUMMARY_ENABLED = true
            const val PASSIVE_HEART_RATE_ENABLED = true
            const val PASSIVE_USER_ACTIVITY_ENABLED = true
            const val PASSIVE_DAILY_METRICS_ENABLED = true
            const val PASSIVE_ACTIVITY_MIN_UPDATE_INTERVAL_MS = 15 * 60 * 1000L
            const val SAMSUNG_RAW_SENSOR_DIAGNOSTIC_DELAY_US = SensorManager.SENSOR_DELAY_NORMAL
            const val SAMSUNG_RAW_SENSOR_DIAGNOSTIC_MAX_REPORT_LATENCY_US = 5 * 1000 * 1000
            const val SAMSUNG_RAW_SENSOR_DIAGNOSTIC_WINDOW_MS = 15 * 1000L
            const val SAMSUNG_RAW_SENSOR_DIAGNOSTIC_MIN_INTERVAL_MS = 6 * 60 * 60 * 1000L
            const val ACCELEROMETER_MOVEMENT_SUMMARY_INTERVAL_MS = 5 * 60 * 1000L
            const val ACCELEROMETER_MOVEMENT_ACTIVE_STD_G = 0.045
            const val SAMSUNG_HEART_RATE_CONTINUOUS_HRV_EMIT_INTERVAL_MS = 5 * 60 * 1000L
            const val SAMSUNG_HEART_RATE_CONTINUOUS_DIAGNOSTIC_INTERVAL_MS =
                SAMSUNG_HEART_RATE_CONTINUOUS_HRV_EMIT_INTERVAL_MS
            const val REJECTED_HEART_RATE_DIAGNOSTIC_MIN_INTERVAL_MS = 30 * 60 * 1000L
            const val REJECTED_ACTIVITY_DIAGNOSTIC_MIN_INTERVAL_MS = 30 * 60 * 1000L
            const val REJECTED_DAILY_METRIC_DIAGNOSTIC_MIN_INTERVAL_MS = 60 * 60 * 1000L
            const val AVAILABILITY_DIAGNOSTIC_MIN_INTERVAL_MS = 30 * 60 * 1000L
            """.trimIndent()
        )
        File(sourceDir, "ComplicationFreshnessPolicy.kt").writeText(
            """
            const val HEART_RATE_VALID_MS = 2 * 60 * 1000L
            const val CENTER_STATUS_VALID_MS = 15 * 60 * 1000L
            """.trimIndent()
        )
        File(sourceDir, "RecorderKeepAlivePolicy.kt").writeText(
            """
            const val HEALTHY_BRIDGE_STALE_MS = RecorderBatteryLifePolicy.STATUS_SNAPSHOT_INTERVAL_MS + 2 * 60 * 1000L
            currentMicSilencedBySystem: Boolean = false
            currentMicSilencedBySystem ||
            status.micSilencedBySystem || status.micRearmInFlight || status.audioReadRestartInFlight
            !status.audioRecordActive || !status.micHardwareActive
            ageMs > HEALTHY_BRIDGE_STALE_MS
            """.trimIndent()
        )
        File(sourceDir, "ClawHarkStatus.kt").writeText(
            """
            val timestampMs: Long = 0L
            timestampMs = json.optNonNegativeLongOrNull("timestamp_ms") ?: 0L
            val edaRawTimestamp: Long? = null
            val edaTimestampMode: String? = null
            get() = extendedHealthFields.edaRawTimestamp
            get() = extendedHealthFields.edaTimestampMode
            edaRawTimestamp = json.optNonNegativeLongOrNull("eda_raw_timestamp")
            edaTimestampMode = json.optCleanString("eda_timestamp_mode")
            driveLastOperation = json.optCleanString("drive_last_operation")
            driveLastErrorKind = json.optCleanString("drive_last_error_kind")
            driveAccountEmail = json.optCleanString("drive_account_email")
            """.trimIndent()
        )
        File(sourceDir, "BatteryTelemetryEvent.kt").writeText(
            """
            putBatteryProfile()
            "battery_profile_name", "16h_mic_always_on"
            "battery_target_runtime_ms", RecorderBatteryLifePolicy.TARGET_RUNTIME_MS
            "battery_target_max_drain_percent_per_hour", RecorderBatteryLifePolicy.TARGET_MAX_DRAIN_PERCENT_PER_HOUR
            "recording_upload_interval_ms", RecorderBatteryLifePolicy.RECORDING_UPLOAD_INTERVAL_MS
            "recording_upload_policy", RecordingUploadBudgetPolicy.POLICY
            "recording_upload_strategy", RecordingUploadBudgetPolicy.STRATEGY
            "recording_upload_trickle_interval_ms", RecorderBatteryLifePolicy.RECORDING_UPLOAD_TRICKLE_INTERVAL_MS
            "recording_upload_backlog_drain_retry_ms", RecorderBatteryLifePolicy.RECORDING_UPLOAD_BACKLOG_DRAIN_RETRY_MS
            "health_upload_interval_ms", RecorderBatteryLifePolicy.HEALTH_UPLOAD_INTERVAL_MS
            "agent_face_sync_interval_ms", RecorderBatteryLifePolicy.AGENT_FACE_SYNC_INTERVAL_MS
            "agent_face_render_interval_ms", RecorderBatteryLifePolicy.AGENT_FACE_RENDER_INTERVAL_MS
            "main_activity_refresh_ms", RecorderBatteryLifePolicy.MAIN_ACTIVITY_REFRESH_MS
            "startup_recording_upload_enabled", RecorderBatteryLifePolicy.STARTUP_RECORDING_UPLOAD_ENABLED
            "startup_health_upload_enabled", RecorderBatteryLifePolicy.STARTUP_HEALTH_UPLOAD_ENABLED
            "startup_agent_face_sync_enabled", RecorderBatteryLifePolicy.STARTUP_AGENT_FACE_SYNC_ENABLED
            "startup_battery_telemetry_enabled", RecorderBatteryLifePolicy.STARTUP_BATTERY_TELEMETRY_ENABLED
            "mic_health_check_interval_ms", RecorderBatteryLifePolicy.MIC_HEALTH_CHECK_INTERVAL_MS
            "mic_heartbeat_interval_ms", RecorderBatteryLifePolicy.MIC_HEARTBEAT_INTERVAL_MS
            "routine_maintenance_interval_ms", RecorderBatteryLifePolicy.ROUTINE_MAINTENANCE_INTERVAL_MS
            "watchdog_healthy_restart_interval_ms",
            "watchdog_immediate_restart_delay_ms", RecorderBatteryLifePolicy.WATCHDOG_IMMEDIATE_RESTART_DELAY_MS
            "dynamic_face_event_emit_interval_ms", RecorderBatteryLifePolicy.DYNAMIC_FACE_EVENT_EMIT_INTERVAL_MS
            "continuous_health_services_measure_enabled", RecorderBatteryLifePolicy.CONTINUOUS_HEALTH_SERVICES_MEASURE_ENABLED
            "samsung_heart_rate_continuous_hrv_enabled",
            "samsung_eda_continuous_tracking_enabled",
            "continuous_samsung_health_sensor_tracking_enabled",
            "samsung_heart_rate_continuous_hrv_emit_interval_ms",
            "samsung_heart_rate_continuous_diagnostic_interval_ms",
            "passive_activity_min_update_interval_ms", RecorderBatteryLifePolicy.PASSIVE_ACTIVITY_MIN_UPDATE_INTERVAL_MS
            "rejected_activity_diagnostic_min_interval_ms",
            "passive_daily_metrics_enabled", RecorderBatteryLifePolicy.PASSIVE_DAILY_METRICS_ENABLED
            accelerometer_movement_summary_enabled
            accelerometer_movement_summary_interval_ms
            drive_last_operation
            drive_last_error_kind
            drive_account_email
            DriveTransferAttributionFields.putInto
            """.trimIndent()
        )
        File(sourceDir, "DynamicFaceEvent.kt").writeText(
            """
            fun emissionSignature(state: DynamicFaceState?)
            fun decisionEmissionSignature(
            "dynamic_face_competing_mode"
            "dynamic_face_competing_priority"
            "dynamic_face_competing_priority_source"
            "dynamic_face_competing_priority_margin"
            agentFaceSignature: String? = null
            "agent_face=${'$'}{agentFaceSignature.orEmpty()}"
            """.trimIndent()
        )
        File(sourceDir, "ComplicationInsightEvent.kt").writeText(
            """
            fun emissionSignature(presentation: ClawHarkPresentation)
            fun decisionEmissionSignature(
            "complication_dynamic_candidate_mode"
            "complication_dynamic_candidate_priority"
            "complication_dynamic_candidate_priority_source"
            "complication_dynamic_selected_mode"
            "complication_dynamic_selected_priority"
            "complication_dynamic_selected_priority_source"
            "complication_dynamic_competing_mode"
            "complication_dynamic_competing_priority"
            "complication_dynamic_competing_priority_source"
            "complication_dynamic_competing_priority_margin"
            agentFaceSignature: String? = null
            "agent_face=${'$'}{agentFaceSignature.orEmpty()}"
            """.trimIndent()
        )
        File(sourceDir, "WatchFaceStatusPresentation.kt").writeText(
            """
            AgentDynamicContextContract.MIN_VISIBLE_LINES
            preemptsNonProtectedLocal
            DynamicFaceRules.isProtectedLocalDynamicState
            """.trimIndent()
        )
        File(sourceDir, "AgentFaceScreenContent.kt").writeText(
            """
            WatchFaceDecisionSelector.select
            object AgentFaceScreenText
            fun dynamic(
            WatchFaceCenterText.lines(presentation)
            AgentFaceScreenContent.Dynamic
            AgentFaceScreenContent.Drive
            AgentFaceScreenContent.Presentation
            priorityAuditText(payload, status, nowMs, presentation)
            AgentFaceAuditFields.putInto
            feedbackAuditByTarget
            rootPriorityAuditLine
            dynamicPriorityAuditLine
            feedbackKey
            auto feedback
            """.trimIndent()
        )
        File(sourceDir, "MainActivity.kt").writeText(
            """
            delay(RecorderBatteryLifePolicy.MAIN_ACTIVITY_REFRESH_MS)
            private fun mainMicRearmNeeded(status: ClawHarkStatus): Boolean
            val status = readStatus()
            forceRearm || (rearmExisting && mainMicRearmNeeded(status))
            status.micSilencedBySystem ||
            status.micRearmInFlight ||
            status.audioReadRestartInFlight ||
            (status.recorderServiceRecording && (!status.audioRecordActive || !status.micHardwareActive))
            if (!shouldRearm) foregroundMicRearmRequested = false
            requestForegroundServiceMicRearm(reason)
            delay(VISIBLE_MIC_REARM_LAUNCH_DELAY_MS)
            putExtra(RecordingService.EXTRA_REFRESH_AGENT_FACE, true)
            ClawHarkStatusReader.read(filesDir, fallbackChunks)
            AgentFaceBackgroundImage.syncFromDrive
            """.trimIndent()
        )
        File(sourceDir, "AgentFaceActivity.kt").writeText(
            """
            AgentFaceScreenSelector.select
            renderDynamicState(screen.state, screen.presentation, payload, status, now)
            renderDrivePayload(screen.payload, screen.presentation
            AgentFaceScreenText.dynamic
            AgentFaceScreenText.drive
            renderDrivePayload
            renderPresentation
            private fun renderDynamicState(
            syncButton.visibility = View.VISIBLE
            recorderToggleButton.visibility = View.VISIBLE
            RecorderTogglePolicy.buttonLabel
            private var driveSyncRunning = false
            private var lastAutomaticDriveSyncAtMs = 0L
            AUTOMATIC_DRIVE_SYNC_MIN_INTERVAL_MS =
            RecorderBatteryLifePolicy.AGENT_FACE_SYNC_INTERVAL_MS
            delay(RecorderBatteryLifePolicy.AGENT_FACE_RENDER_INTERVAL_MS)
            if (driveSyncRunning)
            syncFromDrive(force = false)
            RecordingService.ACTION_ENSURE_RECORDING
            RecordingService.ACTION_REARM_MIC
            private fun agentFaceMicRearmNeeded(status: ClawHarkStatus): Boolean
            status.micSilencedBySystem ||
            status.micRearmInFlight ||
            status.audioReadRestartInFlight ||
            (status.recorderServiceRecording && (!status.audioRecordActive || !status.micHardwareActive))
            if (!shouldRearm) foregroundMicRearmRequested = false
            requestForegroundServiceMicRearm(reason)
            delay(VISIBLE_MIC_REARM_LAUNCH_DELAY_MS)
            putExtra(RecordingService.EXTRA_REFRESH_AGENT_FACE, true)
            private fun applyBackgroundImage
            AgentFaceBackgroundImage.syncFromDrive
            """.trimIndent()
        )
        File(sourceDir, "AgentWatchFaceService.kt").writeText(
            """
            RecorderBatteryLifePolicy.AGENT_FACE_RENDER_INTERVAL_MS
            WatchFaceDecisionSelector.select(status, payload, nowMs)
            """.trimIndent()
        )
        File(sourceDir, "RecordingComplicationService.kt").writeText(
            """
            PhotoImageComplicationData.Builder
            ClawHarkStatusReader.read
            """.trimIndent()
        )
        File(sourceDir, "HeartRateComplicationService.kt").writeText(
            """
            HeartRatePresentation.select
            """.trimIndent()
        )
        File(sourceDir, "StressComplicationService.kt").writeText(
            """
            WatchFaceMetricLabels.stress(status, nowMs)
            ComplicationFreshnessPolicy.CENTER_STATUS_VALID_MS
            """.trimIndent()
        )
        File(sourceDir, "WatchFaceMetricLabels.kt").writeText(
            """
            object WatchFaceMetricLabels {
                fun stress(status: ClawHarkStatus, nowMs: Long): String {
                    val decision = StressDisplayPolicy.displayDecision(status, nowMs)
                    val score = decision.score
                    return if (decision.displayable && score != null) {
                        StressDisplayPolicy.stressShortText(score, status.stressConfidence)
                    } else {
                        "STR --"
                    }
                }
            }
            """.trimIndent()
        )
        File(sourceDir, "StressDisplayPolicy.kt").writeText(
            """
            currentContextDisplayBlockers(status, nowMs)
            currentContextDisplayBlockers(latest, nowMs)
            HealthSignalFreshness.hasFreshExerciseContext(status, nowMs)
            latestHasReliableMovementContext(latest, nowMs)
            MovementModePolicy.classify(status, nowMs).suppressesMentalStress
            HealthSignalFreshness.freshUnderlyingMovementContext(
            """.trimIndent()
        )
        File(sourceDir, "HealthMetricsStore.kt").writeText(
            """
            candidateDynamicState = state
            selectedDynamicState = visibleState
            competingDynamicState = competingDynamicState
            competingState = competingDynamicState
            presentationMode = presentation?.mode ?: dynamicPresentation?.mode
            DynamicFaceEvent.decisionEmissionSignature(
            ComplicationInsightEvent.decisionEmissionSignature(
            AgentFaceAuditFields.decisionSignature(
            agentFaceSignature = agentFaceSignature
            presentationSignature = (presentation ?: dynamicPresentation)
            presentation = presentation ?: dynamicPresentation
            shouldSkipBatteryProfileHeartRateUpdate
            shouldSkipBatteryProfileActivityUpdate
            heartRateBatteryProfilePresentationBand
            HealthInsightPolicy.HR_HIGH_BPM
            HealthInsightPolicy.HR_CRITICAL_BPM
            shouldSkipBatteryProfileDailyMetricUpdate
            shouldSkipBatteryProfileRejectedHeartRateDiagnostic
            shouldSkipBatteryProfileDeferredHeartRateDiagnostic
            shouldSkipBatteryProfileRejectedActivityDiagnostic
            shouldSkipBatteryProfileRejectedDailyMetricDiagnostic
            shouldSkipBatteryProfileAvailabilityDiagnostic
            isBatteryProfileSourceOnlyAvailability
            putBatteryProfileSourceOnlyAvailabilityLatestFields
            androidRawHeartbeatCapabilityOwnsPrimaryHrv
            RecorderBatteryLifePolicy.PASSIVE_ACTIVITY_MIN_UPDATE_INTERVAL_MS
            RecorderBatteryLifePolicy.REJECTED_HEART_RATE_DIAGNOSTIC_MIN_INTERVAL_MS
            RecorderBatteryLifePolicy.REJECTED_ACTIVITY_DIAGNOSTIC_MIN_INTERVAL_MS
            RecorderBatteryLifePolicy.REJECTED_DAILY_METRIC_DIAGNOSTIC_MIN_INTERVAL_MS
            RecorderBatteryLifePolicy.AVAILABILITY_DIAGNOSTIC_MIN_INTERVAL_MS
            fun appendMotionSummary(
            "motion_summary"
            "sample_rate_hz"
            "active_reason"
            "motion_summary_active_count"
            "motion_summary_active_streak_duration_ms"
            fun appendHealthSnapshot(
            fun appendDriveTransferAttribution(
            fun appendMicHeartbeat(
            status: ClawHarkStatus? = null
            payload: AgentFacePayload? = null
            HealthEvidenceEventFields.putInto(this, status, latestHealth, atMs)
            "health_snapshot"
            "mic_heartbeat"
            appendSamsungRawSensorProbe(
            sensor.requiredPermission
            SamsungRawSensorValueDecoder.decode
            "sensor_required_permission"
            "registration_blocker"
            "value_raw_ints"
            "value_raw_u32"
            "value_raw_hex"
            "value_decoded_kind"
            "value_packed_24bit_counts"
            "samsung_raw_sensor_probe_last"
            "samsung_raw_sensor_probe_samples"
            "samsung_raw_sensor_probe_value_sensors"
            fun appendSamsungHeartRateContinuousSample(
            "samsung_heart_rate_continuous"
            "samsung_heart_rate_continuous_raw_timestamp"
            "samsung_heart_rate_continuous_timestamp_mode"
            "samsung_heart_rate_continuous_heart_rate_bpm"
            "samsung_heart_rate_continuous_heart_rate_status"
            "samsung_heart_rate_continuous_heart_rate_status_label"
            "samsung_heart_rate_continuous_capture_reason"
            "samsung_heart_rate_continuous_ibi_ms"
            "samsung_heart_rate_continuous_ibi_status"
            "samsung_heart_rate_continuous_clean_ibi_count"
            "samsung_heart_rate_continuous_low_confidence_ibi_count"
            "samsung_heart_rate_continuous_non_positive_ibi_count"
            "samsung_heart_rate_continuous_ibi_status_mismatch"
            val edaRawTimestamp: Long? = null
            val edaTimestampMode: String? = null
            json.optNonNegativeLongOrNull("eda_raw_timestamp")
            json.optCleanString("eda_timestamp_mode")
            rawTimestamp?.let { latest.put("eda_raw_timestamp", it) }
            safeTimestampMode?.let { latest.put("eda_timestamp_mode", it) }
            latest.remove("eda_raw_timestamp")
            latest.remove("eda_timestamp_mode")
            latest.remove("eda_sample_quality")
            "samsung_health_sensor_sdk_tracker_types"
            "samsung_health_sensor_sdk_value_keys"
            "samsung_heart_rate_continuous_value_keys"
            "samsung_eda_continuous_value_keys"
            """.trimIndent()
        )
        File(sourceDir, "HealthEvidenceEventFields.kt").writeText(
            """
            edaRawTimestamp = status.edaRawTimestamp
            edaTimestampMode = status.edaTimestampMode
            json.put("eda_raw_timestamp", it)
            json.put("eda_timestamp_mode", it)
            add("eda_raw_timestamp")
            add("eda_timestamp_mode")
            putObservedMovementRate(
            "${'$'}{prefix}_observed"
            "${'$'}{prefix}_observed_reason"
            HealthSignalFreshness.MOVEMENT_RATE_CONTEXT_MS
            "below_movement_threshold"
            "motion_summary_at_ms"
            "motion_summary_sample_count"
            "motion_summary_active_streak_duration_ms"
            "samsung_raw_sensor_probe_at_ms"
            "samsung_raw_sensor_probe_last"
            "samsung_raw_sensor_probe_samples"
            "samsung_raw_sensor_probe_value_sensors"
            """.trimIndent()
        )
        File(sourceDir, "HealthEvidenceCompaction.kt").writeText(
            """
            "samsung_raw_sensor_probe_ref"
            "samsung_raw_sensor_probe_ref_at_ms"
            "samsung_raw_sensor_probe_ref_sample_count"
            "samsung_raw_sensor_probe_ref_value_sensors"
            "samsung_raw_sensor_probe_ref_last_sensor_name"
            "samsung_raw_sensor_probe_ref_last_decoded_kind"
            """.trimIndent()
        )
        File(sourceDir, "DriveUploader.kt").writeText(
            """
            data class DriveDiagnosticSnapshot
            data class DriveFileDownloadResult
            fun diagnosticSnapshot()
            DRIVE_ACCOUNT_FIELDS
            fun driveAccountAboutUrl()
            private val driveNetworkMutex = Mutex()
            private suspend fun <T> withDriveNetworkSlot(
            withDriveNetworkSlot("test_connection")
            withDriveNetworkSlot("recording_upload")
            withDriveNetworkSlot("health_upload")
            withDriveNetworkSlot("agent_face_download")
            withDriveNetworkSlot("agent_face_file_download")
            withDriveNetworkSlot("investigation_upload")
            cachedFileId: String? = null
            cachedModifiedTime: String? = null
            fields=files(id,name,modifiedTime,size,md5Checksum)
            DriveFileDownloadStatus.NOT_MODIFIED
            markDiagnostic("agent_face_file_download", "not_modified"
            accountEmail
            driveFolderDiagnosticStage(
            driveHttpErrorKind(
            markDiagnostic("health_upload"
            markDiagnostic(operation, "upload"
            DRIVE_FOLDER_SEARCH_FIELDS = "files(id,name,modifiedTime,createdTime)"
            DRIVE_FOLDER_SEARCH_ORDER_BY = "modifiedTime desc"
            DRIVE_FOLDER_SEARCH_PAGE_SIZE = 10
            fun driveFolderSearchUrl(
            driveFolderSearchUrl(name, parentId)
            Found ${'$'}{files.length()} Drive folders named
            """.trimIndent()
        )
        File(sourceDir, "AgentFaceBackgroundImage.kt").writeText(
            """
            const val METADATA_FILE_NAME = "agent_face_background.meta.json"
            cachedMetadataForRequest(
            readCachedMetadata(filesDir)
            cachedFileId = cachedMetadata?.driveFileId
            cachedModifiedTime = cachedMetadata?.driveModifiedTime
            DriveFileDownloadStatus.NOT_MODIFIED
            writeCachedMetadata(filesDir, imageName, result)
            """.trimIndent()
        )
        File(sourceDir, "SamsungHealthSensorSupport.kt").writeText(
            """
            appendHeartRateContinuousDiagnosticSample(
            RecorderBatteryLifePolicy.SAMSUNG_HEART_RATE_CONTINUOUS_DIAGNOSTIC_INTERVAL_MS
            SamsungHeartRateContinuousCapturePolicy.captureReason(
            hasIbiPacket = ibiList.isNotEmpty()
            diagnosticDue = diagnosticDue
            ) ?: return
            store.appendSamsungHeartRateContinuousSample(
            rawTimestamp = timestamp.rawTimestamp
            timestampMode = timestamp.mode
            heartRateContinuousSamplesSeen
            heartRateContinuousIbiSamplesSeen
            ValueKey\${'$'}AccelerometerSet
            ValueKey\${'$'}BiaSet
            ValueKey\${'$'}EcgSet
            ValueKey\${'$'}EdaSet
            ValueKey\${'$'}HeartRateSet
            ValueKey\${'$'}MfBiaSet
            ValueKey\${'$'}PpgGreenSet
            ValueKey\${'$'}PpgIrSet
            ValueKey\${'$'}PpgRedSet
            ValueKey\${'$'}PpgSet
            ValueKey\${'$'}SkinTemperatureSet
            ValueKey\${'$'}SpO2Set
            ValueKey\${'$'}SweatLossSet
            staticValueKeyNames(
            sdkValueKeys = allSdkValueKeys.sorted()
            heartRateContinuousValueKeys = heartRateContinuousValueKeys.sorted()
            edaContinuousValueKeys = edaContinuousValueKeys.sorted()
            return SamsungHealthSensorPolicy.isLikelySamsungDevice()
            fun appendUnsupportedDeviceSnapshot()
            fun restart(
            not_samsung_device
            val classes = if (sdkAvailable) SamsungReflectionClasses.load() else null
            """.trimIndent()
        )
        File(sourceDir, "HealthMetricsTracker.kt").writeText(
            """
            RecorderBatteryLifePolicy.CONTINUOUS_HEALTH_SERVICES_MEASURE_ENABLED
            RecorderBatteryLifePolicy.RAW_HEART_RATE_SENSOR_FALLBACK_ENABLED
            RecorderBatteryLifePolicy.RAW_HEARTBEAT_HRV_ENABLED
            RecorderBatteryLifePolicy.CONTINUOUS_SAMSUNG_HEALTH_SENSOR_TRACKING_ENABLED
            RecorderBatteryLifePolicy.PASSIVE_HEART_RATE_ENABLED
            RecorderBatteryLifePolicy.PASSIVE_USER_ACTIVITY_ENABLED
            RecorderBatteryLifePolicy.PASSIVE_DAILY_METRICS_ENABLED
            RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_SUMMARY_ENABLED
            startAccelerometerMovementSummary()
            if (!permissionPlan.canTrackAnyTelemetry && !shouldProbeSamsung)
            running = accelerometerMovementRequested
            stopVitalMonitoring(stopMovement = false)
            stopPortableVitalMonitoring(stopMovement = false)
            if (stopMovement) stopAccelerometerMovementSummary()
            appendAccelerometerMovementSample(
            accelerometerSampleG(
            accelerometerMovementActiveReason(
            samsungContinuousHeartRateOwnsPrimary
            SamsungHealthSensorPolicy.isLikelySamsungDevice()
            passiveHealthMonitoringConfig(
            superseded by Samsung HEART_RATE_CONTINUOUS for 16h battery policy
            currentPassiveMonitoringConfig() == passiveConfig
            Passive Health Services listener already matches 16h battery config
            fun refreshRuntime(
            adaptivePlan: AdaptiveBatteryPlan = runtimeAdaptiveBatteryPlan
            refreshAdaptiveBatteryPlan(adaptivePlan: AdaptiveBatteryPlan)
            keepPassiveMovementEnabled = runtimeAdaptiveBatteryPlan.keepPassiveMovementEnabled
            startHealthServicesHeartRate(forceFallback = true)
            startRawHeartRateSensorFallback(forceFallback = true)
            samsungHealthSensorTracker.restart(
            samsungHealthSensorTracker.appendUnsupportedDeviceSnapshot()
            disabled by 16h battery policy
            store.appendAvailability("passive_activity",
            startSamsungRawSensorDiagnosticProbe()
            SamsungHealthSensorPolicy.isLikelySamsungDevice()
            samsungRawDiagnosticSensors()
            RecorderBatteryLifePolicy.SAMSUNG_RAW_SENSOR_DIAGNOSTIC_WINDOW_MS
            requiredPermission = requiredPermissionOrNull()
            javaClass.getMethod("getRequiredPermission")
            "hr_raw" in identity
            "ppg" in identity
            """.trimIndent()
        )
        File(sourceDir, "HealthCapabilitySnapshot.kt").writeText(
            """
            val requiredPermission: String? = null
            samsungSdkTrackerTypes
            samsungSdkValueKeys
            samsungHeartRateContinuousValueKeys
            samsungEdaContinuousValueKeys
            "samsung_health_sensor_sdk_tracker_types"
            "samsung_health_sensor_sdk_value_keys"
            "samsung_heart_rate_continuous_value_keys"
            "samsung_eda_continuous_value_keys"
            put("required_permission", it)
            """.trimIndent()
        )
        File(sourceDir, "SamsungRawSensorValueDecoder.kt").writeText(
            """
            object SamsungRawSensorValueDecoder
            java.lang.Float.floatToRawIntBits
            "packed_raw_24bit_counts"
            "hr_raw" !in type && "ppg" !in type
            PACKED_24_BIT_MASK = 0x00ffffff
            """.trimIndent()
        )
        File(sourceDir, "RecordingService.kt").writeText(
            """
            override fun onCreate()
            override fun onStartCommand
            fun refreshHealthTrackingPermissions()
            uploadHealthMetrics()
            fun getUploadSummary()
            private val driveOperationMutex = Mutex()
            private suspend fun <T> withSerializedDriveOperation(
            withSerializedDriveOperation("drive-test")
            withSerializedDriveOperation("health-upload")
            withSerializedDriveOperation("agent-face-sync")
            withSerializedDriveOperation("agent-face-background")
            withSerializedDriveOperation("investigation-upload")
            withSerializedDriveOperation("recording-upload")
            candidateDynamicState = watchFaceDecision.dynamicCandidate
            selectedDynamicState = watchFaceDecision.selectedDynamicFace
            competingDynamicState = watchFaceDecision.competingDynamicCandidate
            state = watchFaceDecision.dynamicCandidate
            ComplicationInsightBridgeFields.putInto(
            candidateDynamicState = watchFaceDecision.dynamicCandidate
            selectedDynamicState = watchFaceDecision.selectedDynamicFace
            competingDynamicState = watchFaceDecision.competingDynamicCandidate
            healthMetricsStore.recordComplicationInsight(
            ACTION_FORCE_UPLOAD ->
            requestForceUploadNow()
            ACTION_REFRESH_AGENT_FACE ->
            syncAgentFaceFromDrive(force = true)
            private fun ensureForegroundSession()
            startForeground(NOTIFICATION_ID, createNotification(contentText))
            recorderForegroundServiceType()
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH
            private fun deferOrRunStartupRecordingUpload()
            deferOrRunStartupRecordingUpload()
            deferOrRunStartupHealthUpload()
            deferOrRunStartupAgentFaceSync()
            recordLoop(bufferConfig.readBufferSamples)
            private fun startPostMicTelemetryAndUploads()
            if (!isRecording || !isAudioRecordStarted()) return
                    healthMetricsTracker.start(currentAdaptiveBatteryPlan())
                    writeBridgeStatus("recording-started")
                    maybeAppendMicHeartbeat("recording-started", force = true)
                    appendRuntimeHealthSnapshot("recording-started")
                    logBatteryStatus("recording-started", forceTelemetry = true)
                    deferOrRunStartupRecordingUpload()
                    deferOrRunStartupAgentFaceSync()
                    deferOrRunStartupHealthUpload()
            RecorderBatteryLifePolicy.STARTUP_AGENT_FACE_SYNC_ENABLED
            RecorderBatteryLifePolicy.STARTUP_RECORDING_UPLOAD_ENABLED
            RecorderBatteryLifePolicy.STARTUP_HEALTH_UPLOAD_ENABLED
            RecorderBatteryLifePolicy.STARTUP_BATTERY_TELEMETRY_ENABLED
            maybeRestartInactiveAudioRecord("periodic-status")
            RecorderBatteryLifePolicy.MIC_HEALTH_CHECK_INTERVAL_MS
            RecorderBatteryLifePolicy.MIC_HEARTBEAT_INTERVAL_MS
            RecorderBatteryLifePolicy.STATUS_SNAPSHOT_INTERVAL_MS
            RecorderBatteryLifePolicy.AUDIO_PROGRESS_LOG_INTERVAL_MS
            RecorderBatteryLifePolicy.WATCHDOG_HEALTHY_RESTART_INTERVAL_MS
            RecorderBatteryLifePolicy.WATCHDOG_IMMEDIATE_RESTART_DELAY_MS
            RecorderBatteryLifePolicy.AUDIO_READ_BUFFER_MS
            RecorderBatteryLifePolicy.ZERO_AUDIO_REARM_READS
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_INTERVAL_MS
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_TRICKLE_INTERVAL_MS
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_BACKLOG_DRAIN_RETRY_MS
            RecorderBatteryLifePolicy.HEALTH_UPLOAD_INTERVAL_MS
            RecorderBatteryLifePolicy.INVESTIGATION_UPLOAD_INTERVAL_MS
            RecorderBatteryLifePolicy.HEALTH_UPLOAD_FAILURE_RETRY_MS
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_FAILURE_RETRY_MS
            RecorderBatteryLifePolicy.BATTERY_TELEMETRY_INTERVAL_MS
            healthMetricsStore.appendHealthSnapshot(
            healthMetricsStore.appendMicHeartbeat(
            val snapshotStatus = healthPresentationStatus(
            appendRuntimeHealthSnapshot("recording-started")
            force = forceTelemetry || snapshot.shouldLogHourly
            maybeAppendMicHeartbeat("periodic-status", now)
            appendRuntimeHealthSnapshot("periodic-status", now, latestHealth)
            healthMetricsStore.appendHealthSnapshot(reason, latestHealth, now, snapshotStatus, snapshotPayload)
            HealthRuntimeRecoveryPolicy.shouldEnablePortableHeartRateFallback(decision)
            healthMetricsTracker.refreshRuntime(
            enablePortableHeartRateFallback = enablePortableHeartRateFallback
            maybeRefreshHealthTrackersForRuntime(latestHealth, now)
            IntervalThrottlePolicy.shouldRun(
            lastAtMs = lastPeriodicStatusSnapshotMs
            driveDiagnostic = driveUploader.diagnosticSnapshot()
            put("battery_profile_name", "16h_mic_always_on")
            put("battery_target_runtime_ms", RecorderBatteryLifePolicy.TARGET_RUNTIME_MS)
            "battery_target_max_drain_percent_per_hour"
            put("recording_upload_interval_ms", RECORDING_UPLOAD_INTERVAL_MS)
            put("recording_upload_policy", RecordingUploadBudgetPolicy.POLICY)
            put("recording_upload_strategy", RecordingUploadBudgetPolicy.STRATEGY)
            put("recording_upload_backlog_drain_retry_ms",
            put("recording_upload_batch_limit", recordingUploadBudget.maxFiles)
            put("agent_face_render_interval_ms", RecorderBatteryLifePolicy.AGENT_FACE_RENDER_INTERVAL_MS)
            put("main_activity_refresh_ms", RecorderBatteryLifePolicy.MAIN_ACTIVITY_REFRESH_MS)
            put("startup_recording_upload_enabled", RecorderBatteryLifePolicy.STARTUP_RECORDING_UPLOAD_ENABLED)
            put("startup_health_upload_enabled", RecorderBatteryLifePolicy.STARTUP_HEALTH_UPLOAD_ENABLED)
            put("startup_agent_face_sync_enabled", RecorderBatteryLifePolicy.STARTUP_AGENT_FACE_SYNC_ENABLED)
            put("startup_battery_telemetry_enabled", RecorderBatteryLifePolicy.STARTUP_BATTERY_TELEMETRY_ENABLED)
            put("mic_heartbeat_interval_ms", MIC_HEARTBEAT_INTERVAL_MS)
            put("routine_maintenance_interval_ms", ROUTINE_MAINTENANCE_INTERVAL_MS)
            "samsung_heart_rate_continuous_hrv_emit_interval_ms"
            "samsung_heart_rate_continuous_diagnostic_interval_ms"
            put("passive_activity_min_update_interval_ms", RecorderBatteryLifePolicy.PASSIVE_ACTIVITY_MIN_UPDATE_INTERVAL_MS)
            put("rejected_activity_diagnostic_min_interval_ms", RecorderBatteryLifePolicy.REJECTED_ACTIVITY_DIAGNOSTIC_MIN_INTERVAL_MS)
            put("passive_daily_metrics_enabled", RecorderBatteryLifePolicy.PASSIVE_DAILY_METRICS_ENABLED)
            maybeUploadInvestigationLogs("periodic-status")
            audioRecord?.read(
            byteBuffer.size
            AudioPcmReadPolicy.alignedByteCount(readBytes)
            AudioPcmReadPolicy.hasPartialFrame(readBytes)
            output.write(byteBuffer, 0, byteCount)
            inFlightDurableChunkSnapshots.remove(rawFallback.absolutePath)
            val recordings = storedAudioArtifacts()
            recordings.forEach { it.delete() }
            queueDurablePcmChunkForEncoding(
            createDurablePcmSnapshot(
            finalizeDurablePcmSnapshot(
            ManualRecordingUploadWorker.enqueue(this)
            queueBufferedChunk(finalChunk = true)
            force = forceUpload,
            encodePcmWavToAac(
            AgentFaceBackgroundImage.syncFromDrive
            """.trimIndent()
        )
    }

    private fun standardAppApkEntries(): List<String> = listOf(
        "AndroidManifest.xml",
        "resources.arsc",
        "classes.dex",
        "res/mipmap-mdpi-v4/ic_launcher.png",
        "res/mipmap-hdpi-v4/ic_launcher.png",
        "res/mipmap-xhdpi-v4/ic_launcher.png",
        "res/mipmap-xxhdpi-v4/ic_launcher.png",
        "res/mipmap-xxxhdpi-v4/ic_launcher.png"
    )

    private fun standardWatchfaceApkEntries(): List<String> = listOf(
        "AndroidManifest.xml",
        "resources.arsc",
        "res/drawable/preview.xml"
    )

    private fun packagedSamsungSdkAppApkEntryContents(): Map<String, String> = mapOf(
        "classes.dex" to listOf(
            "com/samsung/android/service/health/tracking/HealthTrackingService",
            "com/samsung/android/service/health/tracking/data/HealthTrackerType",
            "com/samsung/android/service/health/tracking/data/ValueKey${'$'}AccelerometerSet",
            "com/samsung/android/service/health/tracking/data/ValueKey${'$'}EdaSet",
            "com/samsung/android/service/health/tracking/data/ValueKey${'$'}HeartRateSet",
            "com/samsung/android/service/health/tracking/data/ValueKey${'$'}PpgSet",
            "com/samsung/android/service/health/tracking/data/ValueKey${'$'}SpO2Set"
        ).joinToString(separator = "\n")
    )

    private fun writeZip(file: File, entries: List<String>, entryContents: Map<String, String> = emptyMap()) {
        ZipOutputStream(file.outputStream()).use { zip ->
            entries.forEach { name ->
                zip.putNextEntry(ZipEntry(name))
                zip.write((entryContents[name] ?: name).toByteArray())
                zip.closeEntry()
            }
        }
    }

    private fun writeSamsungSensorAar(file: File) {
        file.parentFile?.mkdirs()
        val classesJarBytes = zipBytes(
            listOf(
                "com/samsung/android/service/health/tracking/HealthTrackingService.class",
                "com/samsung/android/service/health/tracking/HealthTracker.class",
                "com/samsung/android/service/health/tracking/HealthTrackerException.class",
                "com/samsung/android/service/health/tracking/data/HealthTrackerType.class",
                "com/samsung/android/service/health/tracking/data/ValueKey${'$'}AccelerometerSet.class",
                "com/samsung/android/service/health/tracking/data/ValueKey${'$'}BiaSet.class",
                "com/samsung/android/service/health/tracking/data/ValueKey${'$'}EcgSet.class",
                "com/samsung/android/service/health/tracking/data/ValueKey${'$'}EdaSet.class",
                "com/samsung/android/service/health/tracking/data/ValueKey${'$'}HeartRateSet.class",
                "com/samsung/android/service/health/tracking/data/ValueKey${'$'}MfBiaSet.class",
                "com/samsung/android/service/health/tracking/data/ValueKey${'$'}PpgGreenSet.class",
                "com/samsung/android/service/health/tracking/data/ValueKey${'$'}PpgIrSet.class",
                "com/samsung/android/service/health/tracking/data/ValueKey${'$'}PpgRedSet.class",
                "com/samsung/android/service/health/tracking/data/ValueKey${'$'}PpgSet.class",
                "com/samsung/android/service/health/tracking/data/ValueKey${'$'}SkinTemperatureSet.class",
                "com/samsung/android/service/health/tracking/data/ValueKey${'$'}SpO2Set.class",
                "com/samsung/android/service/health/tracking/data/ValueKey${'$'}SweatLossSet.class"
            )
        )
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("classes.jar"))
            zip.write(classesJarBytes)
            zip.closeEntry()
        }
    }

    private fun zipBytes(entries: List<String>): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            entries.forEach { name ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(name.toByteArray())
                zip.closeEntry()
            }
        }
        return output.toByteArray()
    }

    private fun primaryConstructorClose(source: String, classStart: Int): Int {
        val openParen = source.indexOf('(', classStart)
        assertTrue("Primary constructor open paren not found", openParen >= 0)
        var depth = 0
        for (index in openParen until source.length) {
            when (source[index]) {
                '(' -> depth++
                ')' -> {
                    depth--
                    if (depth == 0) return index
                }
            }
        }
        error("Primary constructor close paren not found")
    }

    private fun String.extractXmlBounds(pattern: String): XmlBounds {
        val attributes = Regex(pattern, RegexOption.DOT_MATCHES_ALL)
            .find(this)
            ?.groupValues
            ?.get(1)
            ?: error("Missing XML element for pattern: $pattern")
        return XmlBounds(
            x = attributes.extractIntAttribute("x"),
            y = attributes.extractIntAttribute("y"),
            width = attributes.extractIntAttribute("width"),
            height = attributes.extractIntAttribute("height")
        )
    }

    private fun String.extractIntAttribute(name: String): Int {
        return Regex("""$name="(\d+)"""")
            .find(this)
            ?.groupValues
            ?.get(1)
            ?.toInt()
            ?: error("Missing integer XML attribute: $name")
    }
}
