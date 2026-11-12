package ai.etti.clawhark

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

class AgentAdbBundleScriptTest {
    @Test
    fun adbBundleCollectsAnalyzerReadyWatchEvidence() {
        val root = Files.createTempDirectory("agent-adb-bundle").toFile()
        val outputDir = File(root, "bundle")
        val fakeAdb = writeFakeAdb(root, includeHealth = true)
        try {
            val run = runBundle(
                "--adb", fakeAdb.absolutePath,
                "--serial", "watch5-serial",
                "--output-dir", outputDir.absolutePath,
                "--analyze",
                "--strict"
            )

            assertEquals(run.output, 0, run.exitCode)
            val manifest = JSONObject(run.output)
            assertTrue(manifest.getJSONObject("validation").getBoolean("valid"))
            assertEquals("watch5-serial", manifest.getString("serial"))
            assertEquals(1, manifest.getJSONArray("health_jsonl_files").length())
            assertEquals(1, manifest.getJSONArray("synthetic_jsonl_files").length())
            assertTrue(File(outputDir, "drive-health/health_current.jsonl").isFile)
            assertTrue(File(outputDir, "drive-health/adb_status_snapshot.jsonl").isFile)
            assertTrue(File(outputDir, "status/clawhark_status.json").isFile)
            assertTrue(File(outputDir, "status/health_latest.json").isFile)
            assertTrue(File(outputDir, "status/agent_face_background").isFile)
            assertTrue(File(outputDir, "logs/clawhark.log").isFile)
            assertTrue(File(outputDir, "pm-path-ai.etti.clawhark.txt").isFile)
            assertTrue(File(outputDir, "pm-path-ai.etti.clawhark.face.txt").isFile)
            assertTrue(File(outputDir, "cmd-window-user-rotation.txt").isFile)
            assertTrue(File(outputDir, "dumpsys-window-displays.txt").isFile)
            assertTrue(File(outputDir, "dumpsys-audio.txt").readText().contains("silenced:false"))
            assertTrue(File(outputDir, "adb_bundle_manifest.json").isFile)
            assertManifestEntryMatchesFile(
                manifest,
                "health_jsonl_files",
                "drive-health/health_current.jsonl",
                File(outputDir, "drive-health/health_current.jsonl")
            )
            assertManifestEntryMatchesFile(
                manifest,
                "synthetic_jsonl_files",
                "drive-health/adb_status_snapshot.jsonl",
                File(outputDir, "drive-health/adb_status_snapshot.jsonl")
            )
            assertManifestEntryMatchesFile(
                manifest,
                "status_files",
                "status/clawhark_status.json",
                File(outputDir, "status/clawhark_status.json")
            )
            assertManifestEntryMatchesFile(
                manifest,
                "binary_status_files",
                "status/agent_face_background",
                File(outputDir, "status/agent_face_background")
            )
            assertManifestEntryMatchesFile(
                manifest,
                "runtime_dumps",
                "dumpsys-audio.txt",
                File(outputDir, "dumpsys-audio.txt")
            )
            assertManifestEntryMatchesFile(
                manifest,
                "log_files",
                "logs/clawhark.log",
                File(outputDir, "logs/clawhark.log")
            )

            val summaryFile = File(outputDir, "summary.json")
            val analysis = manifest.getJSONObject("analysis")
            assertEquals(summaryFile.length(), analysis.getLong("summary_bytes"))
            assertEquals(sha256(summaryFile), analysis.getString("summary_sha256"))
            val summary = JSONObject(summaryFile.readText())
            val versions = summary.getJSONObject("package_versions")
            assertEquals("pass", versions.getString("status"))
            assertTrue(versions.getBoolean("package_versions_current"))
            assertEquals("1.3.0", versions.getJSONObject("latest").getString("app_version_name"))
            assertEquals(26, versions.getJSONObject("latest").getInt("app_version_code"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun adbBundleCanCollectTapToOpenFinalInstallProof() {
        val root = Files.createTempDirectory("agent-adb-bundle-tap").toFile()
        val outputDir = File(root, "bundle")
        val fakeAdb = writeFakeAdb(root, includeHealth = true)
        try {
            val run = runBundle(
                "--adb", fakeAdb.absolutePath,
                "--serial", "watch5-serial",
                "--output-dir", outputDir.absolutePath,
                "--tap-watchface",
                "--strict"
            )

            assertEquals(run.output, 0, run.exitCode)
            val manifest = JSONObject(run.output)
            assertTrue(manifest.getJSONObject("validation").getBoolean("valid"))
            assertTrue(manifest.getBoolean("tap_watchface_requested"))
            assertTrue(manifest.getBoolean("tap_watchface_collected"))
            assertTrue(File(outputDir, "wm-size.txt").readText().contains("450x450"))
            assertTrue(
                File(outputDir, "watchface-tap-activity.txt")
                    .readText()
                    .contains("ai.etti.clawhark/.MainActivity")
            )
            assertTrue(
                File(outputDir, "screencap.png")
                    .readBytes()
                    .copyOfRange(0, pngHeader().size)
                    .contentEquals(pngHeader())
            )
            assertManifestEntryMatchesFile(manifest, "runtime_dumps", "wm-size.txt", File(outputDir, "wm-size.txt"))
            assertManifestEntryMatchesFile(
                manifest,
                "runtime_dumps",
                "watchface-tap-activity.txt",
                File(outputDir, "watchface-tap-activity.txt")
            )
            assertManifestEntryMatchesFile(manifest, "runtime_dumps", "screencap.png", File(outputDir, "screencap.png"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun adbBundleStrictUsesStatusSnapshotWhenPendingHealthJsonlIsMissing() {
        val root = Files.createTempDirectory("agent-adb-bundle-missing-health").toFile()
        val outputDir = File(root, "bundle")
        val fakeAdb = writeFakeAdb(root, includeHealth = false)
        try {
            val run = runBundle(
                "--adb", fakeAdb.absolutePath,
                "--serial", "watch5-serial",
                "--output-dir", outputDir.absolutePath,
                "--analyze",
                "--strict"
            )

            assertEquals(run.output, 0, run.exitCode)
            val manifest = JSONObject(run.output)
            assertTrue(manifest.getJSONObject("validation").getBoolean("valid"))
            assertEquals(0, manifest.getJSONArray("health_jsonl_files").length())
            assertEquals(1, manifest.getJSONArray("synthetic_jsonl_files").length())
            assertTrue(
                manifest.getJSONArray("collection_warnings")
                    .join("\n")
                    .contains("pending_health_jsonl_missing_used_status_snapshot")
            )
            assertTrue(File(outputDir, "status/clawhark_status.json").isFile)
            val summary = JSONObject(File(outputDir, "summary.json").readText())
            assertTrue(summary.getJSONObject("package_versions").getBoolean("package_versions_current"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun adbBundleStrictFailsWhenNoAnalyzerJsonlCanBeProduced() {
        val root = Files.createTempDirectory("agent-adb-bundle-no-jsonl").toFile()
        val outputDir = File(root, "bundle")
        val fakeAdb = writeFakeAdb(root, includeHealth = false, includeStatus = false)
        try {
            val run = runBundle(
                "--adb", fakeAdb.absolutePath,
                "--serial", "watch5-serial",
                "--output-dir", outputDir.absolutePath,
                "--strict"
            )

            assertEquals(run.output, 1, run.exitCode)
            val manifest = JSONObject(run.output)
            assertFalse(manifest.getJSONObject("validation").getBoolean("valid"))
            assertTrue(
                manifest.getJSONObject("validation")
                    .getJSONArray("failures")
                    .join("\n")
                    .contains("analyzer_health_jsonl_missing")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    private fun runBundle(vararg args: String): RunResult {
        val script = File("../skills/clawhark-watch/scripts/agent_adb_bundle.py").absoluteFile
        val outputFile = Files.createTempFile("agent-adb-bundle", ".log").toFile()
        try {
            val process = ProcessBuilder(listOf("python3", script.path) + args)
                .directory(File(".."))
                .redirectErrorStream(true)
                .redirectOutput(outputFile)
                .start()
            if (!awaitProcessExit(process, 30)) {
                process.destroyForcibly()
                awaitProcessExit(process, 5)
                assertTrue(
                    "bundle script did not finish\n" + outputFile.readText(),
                    false
                )
            }
            return RunResult(process.exitValue(), outputFile.readText())
        } finally {
            outputFile.delete()
        }
    }

    private fun writeFakeAdb(
        root: File,
        includeHealth: Boolean,
        includeStatus: Boolean = true
    ): File {
        val script = File(root, "fake-adb.py")
        val healthLine = JSONObject()
            .put("type", "health_snapshot")
            .put("timestamp_ms", 2_000L)
            .put("app_version_name", "1.3.0")
            .put("app_version_code", 26)
            .put("watchface_version_name", "1.3.0")
            .put("watchface_version_code", 26)
            .put("watchface_version_aligned", true)
            .toString()
        val status = JSONObject()
            .put("timestamp_ms", 2_500L)
            .put("app_version_name", "1.3.0")
            .put("app_version_code", 26)
            .put("watchface_version_name", "1.3.0")
            .put("watchface_version_code", 26)
            .put("watchface_version_aligned", true)
            .put("recording", true)
            .put("audio_record_active", true)
            .put("mic_hardware_active", true)
            .put("battery_charging", true)
            .put("adaptive_battery_charging_sensor_suppressed", true)
            .toString()
        val latest = JSONObject()
            .put("adaptive_battery_charging_sensor_suppressed", true)
            .toString()
        script.writeText(
            """
            #!/usr/bin/env python3
            import sys
            cmd = " ".join(sys.argv[1:])
            if "find files/health/pending" in cmd:
                if ${includeHealth.toString().replaceFirstChar { it.uppercaseChar() }}:
                    print("files/health/pending/health_current.jsonl")
                sys.exit(0)
            if "cat files/health/pending/health_current.jsonl" in cmd:
                print(${healthLine.quoteForPython()})
                sys.exit(0)
            if "cat files/status/clawhark_status.json" in cmd:
                if not ${includeStatus.toString().replaceFirstChar { it.uppercaseChar() }}:
                    sys.stderr.write("missing status")
                    sys.exit(1)
                print(${status.quoteForPython()})
                sys.exit(0)
            if "cat files/status/health_latest.json" in cmd:
                print(${latest.quoteForPython()})
                sys.exit(0)
            if "cat files/status/agent_face.json" in cmd:
                print("{}")
                sys.exit(0)
            if "cat files/status/agent_face.drive_marker.json" in cmd:
                print("{}")
                sys.exit(0)
            if "cat files/status/agent_face_background.meta.json" in cmd:
                print("{}")
                sys.exit(0)
            if "cat files/status/agent_face_background" in cmd:
                sys.stdout.buffer.write(b"background-bytes")
                sys.exit(0)
            if "cat files/logs/clawhark.log" in cmd:
                print("log")
                sys.exit(0)
            if "pm path ai.etti.clawhark.face" in cmd:
                print("package:/data/app/ai.etti.clawhark.face/base.apk")
                sys.exit(0)
            if "pm path ai.etti.clawhark" in cmd:
                print("package:/data/app/ai.etti.clawhark/base.apk")
                sys.exit(0)
            if "dumpsys audio" in cmd:
                print("session:1 -- source client=MIC -- pack:ai.etti.clawhark -- silenced:false")
                sys.exit(0)
            if "dumpsys battery" in cmd:
                print("Wireless powered: true\nstatus: 2\nlevel: 11")
                sys.exit(0)
            if "dumpsys package ai.etti.clawhark.face" in cmd:
                print("Package [ai.etti.clawhark.face] versionCode=26 versionName=1.3.0")
                sys.exit(0)
            if "dumpsys package ai.etti.clawhark" in cmd:
                print("Package [ai.etti.clawhark] versionCode=26 versionName=1.3.0")
                sys.exit(0)
            if "dumpsys wallpaper" in cmd:
                print("ai.etti.clawhark.face")
                sys.exit(0)
            if "settings get system" in cmd:
                print("0\n0")
                sys.exit(0)
            if "cmd window user-rotation" in cmd:
                print("lock 0")
                sys.exit(0)
            if "dumpsys window displays" in cmd:
                print("mDisplayRotation=ROTATION_0")
                sys.exit(0)
            if "exec-out screencap -p" in cmd:
                sys.stdout.buffer.write(b"\x89PNG\r\n\x1a\nbundle-shot")
                sys.exit(0)
            if "input keyevent KEYCODE_WAKEUP" in cmd or "input tap" in cmd:
                sys.exit(0)
            if "wm size" in cmd:
                print("Physical size: 450x450")
                sys.exit(0)
            if "dumpsys activity activities" in cmd:
                print("mResumedActivity: ActivityRecord{ai.etti.clawhark/.MainActivity}")
                sys.exit(0)
            sys.stderr.write("unhandled adb command: " + cmd)
            sys.exit(1)
            """.trimIndent()
        )
        script.setExecutable(true)
        return script
    }

    private fun String.quoteForPython(): String = JSONObject.quote(this)

    private fun pngHeader(): ByteArray = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    private fun assertManifestEntryMatchesFile(
        manifest: JSONObject,
        collection: String,
        bundlePath: String,
        file: File
    ) {
        val items = manifest.getJSONArray(collection)
        for (index in 0 until items.length()) {
            val item = items.getJSONObject(index)
            if (item.optString("bundle_path") == bundlePath) {
                assertEquals(file.length(), item.getLong("bytes"))
                assertEquals(sha256(file), item.getString("sha256"))
                return
            }
        }
        throw AssertionError("$collection missing $bundlePath")
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
        return digest.joinToString("") { "%02x".format(it) }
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
