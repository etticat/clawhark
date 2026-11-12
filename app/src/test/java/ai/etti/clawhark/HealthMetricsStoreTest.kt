package ai.etti.clawhark

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.text.SimpleDateFormat
import java.util.Locale

class HealthMetricsStoreTest {
    @Test
    fun rotatedHealthBatchNamePreservesActiveBatchTimestamp() {
        assertEquals(
            "health_2026-05-18_23-58-02.jsonl",
            rotatedHealthBatchName(
                activeName = "health_2026-05-18_23-58-02_active.jsonl",
                fallbackTimestamp = "2026-05-19_00-04-10"
            )
        )
    }

    @Test
    fun rotatedHealthBatchNameFallsBackForUnexpectedActiveName() {
        assertEquals(
            "health_2026-05-19_00-04-10.jsonl",
            rotatedHealthBatchName(
                activeName = "health-active.tmp",
                fallbackTimestamp = "2026-05-19_00-04-10"
            )
        )
    }

    @Test
    fun healthBatchSampleTimeParsesBaseActiveAndCollisionNames() {
        val expected = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US)
            .parse("2026-05-18_23-58-02")!!
            .time

        assertEquals(expected, healthBatchSampleTimeMs("health_2026-05-18_23-58-02.jsonl", 0L))
        assertEquals(expected, healthBatchSampleTimeMs("health_2026-05-18_23-58-02_active.jsonl", 0L))
        assertEquals(expected, healthBatchSampleTimeMs("health_2026-05-18_23-58-02_1.jsonl", 0L))
    }

    @Test
    fun healthBatchSampleTimeFallsBackForUnexpectedNames() {
        assertEquals(123L, healthBatchSampleTimeMs("notes.jsonl", 123L))
        assertEquals(456L, healthBatchSampleTimeMs("health_2026-05-18.jsonl", 456L))
    }

    @Test
    fun healthDriveRelativePathUsesSampleDayAndFileName() {
        assertEquals(
            "ClawHark/1970-01-01/health/health_2026-05-18_23-58-02.jsonl",
            healthDriveRelativePath("health_2026-05-18_23-58-02.jsonl", 0L)
        )
    }

    @Test
    fun summarizeHealthPendingFilesCountsNonEmptyJsonlInNameOrder() {
        val dir = Files.createTempDirectory("health-pending").toFile()
        try {
            File(dir, "health_2026-05-18_23-00-00.jsonl").writeText("12345")
            File(dir, "health_2026-05-19_00-00-00_active.jsonl").writeText("12")
            File(dir, "health_2026-05-19_01-00-00.jsonl").writeText("")
            File(dir, "notes.txt").writeText("ignored")

            val summary = summarizeHealthPendingFiles(dir.listFiles()?.toList() ?: emptyList())

            assertEquals(2, summary.batches)
            assertEquals(7L, summary.bytes)
            assertEquals("health_2026-05-18_23-00-00.jsonl", summary.oldestBatch)
            assertEquals("health_2026-05-19_00-00-00_active.jsonl", summary.newestBatch)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun healthUploadFilesExcludeUnrotatedActiveBatches() {
        val dir = Files.createTempDirectory("health-upload").toFile()
        try {
            File(dir, "health_2026-05-18_23-00-00.jsonl").writeText("ready")
            File(dir, "health_2026-05-19_00-00-00_active.jsonl").writeText("still writing")
            File(dir, "health_2026-05-19_01-00-00.jsonl").writeText("")
            File(dir, "notes.jsonl").writeText("manual notes")

            val uploadFiles = healthUploadFiles(dir.listFiles()?.toList() ?: emptyList()).map { it.name }

            assertEquals(
                listOf("health_2026-05-18_23-00-00.jsonl"),
                uploadFiles
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun rotatePendingForUploadMakesCurrentActiveBatchUploadable() {
        val root = Files.createTempDirectory("health-upload-rotate").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            store.appendBatteryTelemetry(
                JSONObject()
                    .put("type", "battery_runtime")
                    .put("timestamp_ms", 1_800_000L)
                    .put("battery_level", 94)
            )

            val uploadFiles = store.rotatePendingForUpload()

            assertEquals(1, uploadFiles.size)
            assertFalse(uploadFiles.single().name.endsWith("_active.jsonl"))
            assertTrue(uploadFiles.single().readText().contains("battery_runtime"))
            assertEquals(uploadFiles.map { it.name }, store.pendingFiles().map { it.name })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun micHeartbeatWritesCompactAlwaysOnProofToHealthStream() {
        val root = Files.createTempDirectory("mic-heartbeat").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            store.appendMicHeartbeat(
                reason = "periodic-status",
                micFields = StatusMicFields(
                    micSilencedBySystem = false,
                    audioSessionId = 321,
                    recordingStartedMs = 10_000L,
                    totalChunks = 4,
                    chunksWithVoice = 3,
                    chunksWithoutVoice = 1,
                    readErrors = 0,
                    recorderServiceRecording = true,
                    audioRecordRecordingState = 3,
                    audioRecordActive = true,
                    micHardwareActive = true,
                    micSessionPresent = true,
                    micSessionActive = true,
                    micSessionObservable = true,
                    micRearmAttempts = 1,
                    micRearmInFlight = false,
                    audioReadRestartInFlight = false
                ),
                atMs = 70_000L,
                recorderEnabled = true,
                sampleRateHz = 16_000,
                audioReadBufferMs = RecorderBatteryLifePolicy.AUDIO_READ_BUFFER_MS,
                chunkDurationMs = RecorderBatteryLifePolicy.AUDIO_CHUNK_DURATION_MS,
                aacBitRateBps = 32_000,
                heartbeatIntervalMs = RecorderBatteryLifePolicy.MIC_HEARTBEAT_INTERVAL_MS
            )

            val event = healthEvents(root).single()
            assertEquals("mic_heartbeat", event.getString("type"))
            assertEquals("periodic-status", event.getString("mic_heartbeat_reason"))
            assertEquals(1, event.getInt("mic_heartbeat_version"))
            assertEquals("always_on", event.getString("mic_capture_contract"))
            assertEquals(RecorderBatteryLifePolicy.MIC_HEARTBEAT_INTERVAL_MS, event.getLong("mic_heartbeat_interval_ms"))
            assertTrue(event.getBoolean("recorder_enabled"))
            assertTrue(event.getBoolean("recording"))
            assertTrue(event.getBoolean("recorder_service_recording"))
            assertTrue(event.getBoolean("audio_record_active"))
            assertTrue(event.getBoolean("mic_hardware_active"))
            assertTrue(event.getBoolean("mic_session_active"))
            assertFalse(event.getBoolean("mic_silenced_by_system"))
            assertEquals(321, event.getInt("audio_session_id"))
            assertEquals(4, event.getInt("total_chunks"))
            assertEquals(0, event.getInt("read_errors"))
            assertEquals(16_000, event.getInt("sample_rate_hz"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun runtimeGapDiagnosticWritesGapAndMicRecoveryProof() {
        val root = Files.createTempDirectory("runtime-gap-diagnostic").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            store.appendRuntimeGapDiagnostic(
                channel = "mic_heartbeat",
                reason = "mic_heartbeat_resume_after_gap",
                previousAtMs = 1_000L,
                atMs = 901_001L,
                expectedIntervalMs = RecorderBatteryLifePolicy.MIC_HEARTBEAT_INTERVAL_MS,
                micFields = StatusMicFields(
                    micSilencedBySystem = false,
                    audioSessionId = 321,
                    recordingStartedMs = 10_000L,
                    totalChunks = 4,
                    chunksWithVoice = 3,
                    chunksWithoutVoice = 1,
                    readErrors = 0,
                    recorderServiceRecording = true,
                    audioRecordRecordingState = 3,
                    audioRecordActive = true,
                    micHardwareActive = true,
                    micSessionPresent = true,
                    micSessionActive = true,
                    micSessionObservable = true,
                    micRearmAttempts = 1,
                    micRearmInFlight = false,
                    audioReadRestartInFlight = false
                )
            )

            val event = healthEvents(root).single()
            assertEquals("runtime_gap_diagnostic", event.getString("type"))
            assertEquals(1, event.getInt("runtime_gap_diagnostic_version"))
            assertEquals("mic_heartbeat", event.getString("runtime_gap_channel"))
            assertEquals("mic_heartbeat_resume_after_gap", event.getString("runtime_gap_reason"))
            assertEquals(900_001L, event.getLong("runtime_gap_ms"))
            assertEquals(3L, event.getLong("runtime_gap_expected_intervals_missed"))
            assertTrue(event.getBoolean("runtime_gap_exceeds_mic_continuity_limit"))
            assertTrue(event.getBoolean("recording"))
            assertTrue(event.getBoolean("audio_record_active"))
            assertTrue(event.getBoolean("mic_hardware_active"))
            assertFalse(event.getBoolean("mic_silenced_by_system"))

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertEquals(900_001L, latest.getLong("runtime_gap_ms"))
            assertEquals("mic_heartbeat", latest.getString("runtime_gap_channel"))
            assertEquals(3L, latest.getLong("runtime_gap_expected_intervals_missed"))
            assertTrue(latest.getBoolean("runtime_gap_exceeds_mic_continuity_limit"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun healthRuntimeRecoveryEventIsWrittenToUploadableHealthStreamAndLatest() {
        val root = Files.createTempDirectory("health-runtime-recovery").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            store.appendHealthRuntimeRecovery(
                decision = HealthRuntimeRecoveryDecision(
                    shouldRefresh = true,
                    reason = "samsung_heart_rate_continuous_hrv_stale",
                    staleMs = 420_000L
                ),
                latestHealth = HealthMetricsLatest(
                    heartRateSource = SAMSUNG_HEALTH_SENSOR_HEART_RATE_SOURCE,
                    heartRateAtMs = 100_000L,
                    hrvSource = SAMSUNG_HEALTH_SENSOR_HRV_SOURCE,
                    hrvAtMs = 120_000L,
                    hrvAvailabilitySource = SAMSUNG_HEALTH_SENSOR_HRV_SOURCE,
                    hrvAvailabilityReason = "waiting for IBI packets",
                    hrvAvailabilityAtMs = 120_000L,
                    hrvRmssdRejectedAtMs = 499_000L,
                    hrvRmssdRejectedSampleAtMs = 498_500L,
                    hrvRmssdRejectedSource = SAMSUNG_HEALTH_SENSOR_HRV_SOURCE,
                    hrvRmssdRejectedReason = "insufficient_clean_rr",
                    hrvRmssdRejectedQuality = 0.42,
                    hrvRmssdRejectedWindowMs = 45_000.0,
                    hrvRmssdRejectedWindowStartMs = 453_500L,
                    hrvRmssdRejectedWindowEndMs = 498_500L,
                    hrvRmssdRejectedCleanRrCount = 2,
                    hrvRmssdRejectedRawRrCount = 7,
                    hrvRmssdRejectedRrCount = 7,
                    samsungHeartRateIbiSupported = true,
                    samsungHeartRateTrackerStarted = true,
                    samsungHeartRateContinuousRuntime = SamsungHeartRateContinuousRuntime(
                        atMs = 499_000L,
                        captureReason = "diagnostic_ibi_packet",
                        samplesSeen = 120L,
                        ibiSamplesSeen = 12L,
                        heartRateBpm = 88.0,
                        heartRateStatusLabel = "SAMSUNG_STATUS_SUCCESS",
                        ibiMs = listOf(800, 812),
                        ibiStatus = listOf(0, 0),
                        ibiCount = 2,
                        ibiStatusCount = 2,
                        cleanIbiCount = 2,
                        lowConfidenceIbiCount = 0,
                        nonPositiveIbiCount = 0,
                        ibiStatusMismatch = false
                    ),
                    samsungHealthSensorTrackerTypes = listOf("HEART_RATE_CONTINUOUS"),
                    samsungHealthSensorStartedTrackerTypes = listOf("HEART_RATE_CONTINUOUS"),
                    healthCapabilitiesAtMs = 90_000L
                ),
                atMs = 500_000L
            )

            val pending = store.pendingFiles().single().readText()
            assertTrue(pending.contains("\"type\":\"health_runtime_recovery\""))
            assertTrue(pending.contains("\"health_runtime_recovery_reason\":\"samsung_heart_rate_continuous_hrv_stale\""))
            assertTrue(pending.contains("\"health_runtime_recovery_stale_ms\":420000"))
            assertTrue(pending.contains("\"samsung_heart_rate_tracker_started\":true"))
            assertTrue(pending.contains("\"samsung_heart_rate_continuous_at_ms\":499000"))
            assertTrue(pending.contains("\"samsung_heart_rate_continuous_samples_seen\":120"))
            assertTrue(pending.contains("\"samsung_heart_rate_continuous_ibi_ms\":[800,812]"))
            assertTrue(pending.contains("\"hrv_rmssd_rejected_source\":\"samsung_health_sensor_ibi\""))
            assertTrue(pending.contains("\"hrv_rmssd_rejected_reason\":\"insufficient_clean_rr\""))
            assertTrue(pending.contains("\"hrv_rmssd_rejected_raw_rr_count\":7"))

            val latest = store.latest()
            assertEquals(
                "samsung_heart_rate_continuous_hrv_stale",
                JSONObject(File(root, "status/health_latest.json").readText())
                    .getString("health_runtime_recovery_reason")
            )
            assertEquals("unknown", latest.status)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun healthSnapshotEventWritesFullSensorEvidenceForDriveInvestigation() {
        val root = Files.createTempDirectory("health-snapshot").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            store.appendHealthSnapshot(
                reason = "periodic-status",
                latestHealth = HealthMetricsLatest(
                    heartRateBpm = 116.0,
                    heartRateAtMs = 480_000L,
                    heartRateSource = SAMSUNG_HEALTH_SENSOR_HEART_RATE_SOURCE,
                    heartRateSampleQuality = "accepted",
                    heartRateAvailable = true,
                    hrvRmssdMs = 42.0,
                    hrvAtMs = 482_000L,
                    hrvSource = SAMSUNG_HEALTH_SENSOR_HRV_SOURCE,
                    hrvQuality = 0.84,
                    hrvWindowMs = 60_000.0,
                    hrvWindowStartMs = 422_000L,
                    hrvWindowEndMs = 482_000L,
                    hrvSdnnMs = 54.0,
                    hrvPnn50Pct = 23.0,
                    hrvCleanRrCount = 52,
                    hrvRawRrCount = 60,
                    hrvSampleQuality = "accepted",
                    hrvAvailable = true,
                    distanceMPerMin = 180.0,
                    distanceMPerMinAtMs = 495_000L,
                    distanceDeltaM = 180.0,
                    distanceDeltaWindowMs = 60_000L,
                    caloriesPerMin = 7.5,
                    caloriesPerMinAtMs = 495_000L,
                    caloriesDelta = 7.5,
                    caloriesDeltaWindowMs = 60_000L,
                    movementActive = true,
                    movementAtMs = 495_000L,
                    movementSource = "distance_m_per_min",
                    activityState = "USER_ACTIVITY_EXERCISE",
                    exerciseType = "BIKING",
                    activityAtMs = 495_000L,
                    stressScore = 31,
                    stressDisplayable = false,
                    stressConfidence = 0.78,
                    stressAtMs = 490_000L,
                    stressCalculatedAtMs = 490_000L,
                    stressDisplayBlockers = listOf("exercise"),
                    stressModelVersion = HealthMetricsMath.STRESS_MODEL_VERSION,
                    stressHeartRateScore = 0.30,
                    stressHrvScore = 0.22,
                    stressHeartRateWeight = 0.28,
                    stressHrvWeight = 0.62,
                    stressHrvQualityWeight = 0.84,
                    stressSignalAlignment = "aligned",
                    samsungHeartRateIbiSupported = true,
                    samsungHeartRateTrackerStarted = true,
                    samsungHealthSensorTrackerTypes = listOf("HEART_RATE_CONTINUOUS"),
                    samsungHealthSensorStartedTrackerTypes = listOf("HEART_RATE_CONTINUOUS"),
                    healthCapabilitiesAtMs = 400_000L,
                    status = "tracking"
                ),
                atMs = 500_000L,
                status = ClawHarkStatus(
                    recording = true,
                    pendingChunks = 3,
                    uploadFields = StatusUploadFields(
                        uploadsSucceeded = 7,
                        uploadsFailed = 1,
                        uploadsAttempted = 8,
                        driveStatus = "Uploaded health_2026-05-27.jsonl",
                        driveLastOperation = "health_upload",
                        driveLastStage = "response",
                        driveLastSuccess = true,
                        driveLastHttpCode = 200,
                        driveConsecutiveFailures = 0,
                        driveTokenRefreshCount = 2,
                        driveFolderKnown = true,
                        driveAccountEmail = "watch-uploader@example.com",
                        driveAccountIdentityAtMs = 499_000L,
                        lastUnexpected = "None"
                    ),
                    micFields = StatusMicFields(
                        micSilencedBySystem = false,
                        audioSessionId = 123,
                        recordingStartedMs = 120_000L,
                        totalChunks = 12,
                        chunksWithVoice = 5,
                        chunksWithoutVoice = 7,
                        recorderServiceRecording = true,
                        audioRecordRecordingState = 3,
                        audioRecordActive = true,
                        micHardwareActive = true,
                        micSessionPresent = true,
                        micSessionActive = true,
                        micSessionObservable = true
                    ),
                    batteryFields = StatusBatteryFields(
                        batteryLevel = 78,
                        batteryCharging = false,
                        batteryDrainPercentPerHour = 4.2
                    ),
                    healthUploadFields = StatusHealthUploadFields(
                        healthStatus = "tracking",
                        healthUploadStatus = "OK",
                        healthUploadRunning = false,
                        healthPendingBatches = 2,
                        healthPendingBytes = 4096L
                    )
                ),
                payload = AgentFacePayload(
                    headline = "Recovery",
                    message = "Agent owns the snapshot decision.",
                    mode = "recovery",
                    priority = "normal",
                    watchFaceLines = listOf("Recovery", "Hydrate", "Log evidence"),
                    updatedAtMs = 499_000L
                )
            )

            val event = healthEvents(root).single()
            assertEquals("health_snapshot", event.getString("type"))
            assertEquals("periodic-status", event.getString("health_snapshot_reason"))
            assertEquals(
                RecorderBatteryLifePolicy.STATUS_SNAPSHOT_INTERVAL_MS,
                event.getLong("health_snapshot_interval_ms")
            )
            assertEquals(116.0, event.getDouble("heart_rate_bpm"), 0.001)
            assertEquals(42.0, event.getDouble("hrv_rmssd_ms"), 0.001)
            assertEquals(54.0, event.getDouble("hrv_sdnn_ms"), 0.001)
            assertEquals(23.0, event.getDouble("hrv_pnn50_pct"), 0.001)
            assertEquals(52, event.getInt("hrv_clean_rr_count"))
            assertTrue(event.getBoolean("movement_active"))
            assertEquals(180.0, event.getDouble("distance_m_per_min"), 0.001)
            assertEquals("BIKING", event.getString("exercise_type"))
            assertEquals(31, event.getInt("stress_score"))
            assertEquals(0.62, event.getDouble("stress_hrv_weight"), 0.001)
            assertTrue(event.getBoolean("samsung_heart_rate_tracker_started"))
            assertTrue(event.getBoolean("recording"))
            assertTrue(event.getBoolean("audio_record_active"))
            assertTrue(event.getBoolean("mic_hardware_active"))
            assertFalse(event.getBoolean("mic_silenced_by_system"))
            assertEquals(123, event.getInt("audio_session_id"))
            assertEquals(3, event.getInt("pending_local_chunks"))
            assertEquals("health_upload", event.getString("drive_last_operation"))
            assertEquals("watch-uploader@example.com", event.getString("drive_account_email"))
            assertEquals(2, event.getInt("health_pending_batches"))
            assertEquals(78, event.getInt("battery_level"))
            assertEquals(1, event.getInt("agent_executor_schema_version"))
            assertEquals("Agent", event.getString("agent_decision_authority"))
            assertTrue(event.getBoolean("agent_is_decision_authority"))
            assertEquals("recovery", event.getString("agent_executed_mode"))
            assertEquals("Recovery", event.getString("agent_face_headline"))
            assertEquals(3, event.getInt("agent_face_visible_watchface_line_count"))
            assertEquals(1, event.getInt("watchface_decision_trace_schema_version"))
            assertEquals("health_snapshot", event.getString("watchface_decision_trace_surface"))
            assertEquals("Agent", event.getString("watchface_decision_trace_decision_authority"))
            assertEquals("ExecuteAgent", event.getString("watchface_decision_trace_outcome"))
            assertTrue(event.getBoolean("watchface_decision_trace_agent_is_authority"))
            assertTrue(event.getBoolean("watchface_decision_trace_payload_drive_backed"))
            assertFalse(event.getBoolean("watchface_decision_trace_payload_expired"))
            assertEquals(
                "auto-agent-recovery",
                event.getString("watchface_decision_trace_feedback_key")
            )
            assertTrue(event.getInt("watchface_decision_trace_visible_line_count") >= AgentFaceVisibleLines.MIN_LINES)
            assertTrue(event.getBoolean("watchface_decision_trace_evidence_present"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun healthActiveBatchFilesExcludeNonHealthActiveFiles() {
        val dir = Files.createTempDirectory("health-active").toFile()
        try {
            File(dir, "health_2026-05-19_00-00-00_active.jsonl").writeText("still writing")
            File(dir, "health_2026-05-19_01-00-00.jsonl").writeText("ready")
            File(dir, "notes_active.jsonl").writeText("manual notes")

            val activeFiles = healthActiveBatchFiles(dir.listFiles()?.toList() ?: emptyList()).map { it.name }

            assertEquals(
                listOf("health_2026-05-19_00-00-00_active.jsonl"),
                activeFiles
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun healthSignalDecisionTimestampUsesReceiptTimeForInvalidOrDelayedSamples() {
        val sampleAtMs = 106_000L
        val receivedAtMs = 100_000L

        assertEquals(sampleAtMs, healthSignalDecisionTimestamp(sampleAtMs, receivedAtMs, null))
        assertEquals(sampleAtMs, healthSignalDecisionTimestamp(sampleAtMs, receivedAtMs, "low_quality"))
        assertEquals(receivedAtMs, healthSignalDecisionTimestamp(sampleAtMs, receivedAtMs, "missing_timestamp"))
        assertEquals(receivedAtMs, healthSignalDecisionTimestamp(sampleAtMs, receivedAtMs, "future_timestamp"))
        assertEquals(receivedAtMs, healthSignalDecisionTimestamp(99_000L, receivedAtMs, "out_of_order_timestamp"))
    }

    @Test
    fun duplicateHeartRateUpgradesToHigherQualitySourceWithoutCountingNewSample() {
        assertEquals(
            HeartRateDuplicateDecision.UpgradeSource,
            heartRateDuplicateDecision(
                bpm = 72.0,
                atMs = 10_050L,
                source = "health_services_measure",
                previousBpm = 72.0,
                previousAtMs = 10_000L,
                previousSource = "sensor_type_heart_rate"
            )
        )
        assertEquals(
            HeartRateDuplicateDecision.UpgradeSource,
            heartRateDuplicateDecision(
                bpm = 72.0,
                atMs = 10_050L,
                source = "health_services_passive",
                previousBpm = 72.0,
                previousAtMs = 10_000L,
                previousSource = "sensor_type_heart_beat"
            )
        )
    }

    @Test
    fun duplicateHeartRateDropsSameOrLowerQualitySource() {
        val acceptedQuality = HeartRateSampleQuality(
            accepted = true,
            reason = "accepted",
            previousBpm = 72.0,
            previousAtMs = 10_000L
        )

        assertEquals(
            HeartRateDuplicateDecision.Drop,
            heartRateDuplicateDecision(
                bpm = 72.0,
                atMs = 10_050L,
                source = "sensor_type_heart_rate",
                previousBpm = 72.0,
                previousAtMs = 10_000L,
                previousSource = "health_services_measure"
            )
        )
        assertEquals(
            HeartRateDuplicateDecision.Drop,
            heartRateDuplicateDecision(
                bpm = 72.0,
                atMs = 10_050L,
                source = "health_services_passive",
                previousBpm = 72.0,
                previousAtMs = 10_000L,
                previousSource = "health_services_passive"
            )
        )
        assertTrue(
            heartRateDuplicateShouldDropWithoutDiagnostics(
                duplicateDecision = HeartRateDuplicateDecision.Drop,
                quality = acceptedQuality
            )
        )
    }

    @Test
    fun rejectedDuplicateHeartRateStillKeepsDiagnostics() {
        val rejectedQuality = HeartRateSampleQuality.rejected(
            reason = "low_accuracy",
            previousBpm = 72.0,
            previousAtMs = 10_000L
        )

        assertEquals(
            HeartRateDuplicateDecision.Drop,
            heartRateDuplicateDecision(
                bpm = 72.0,
                atMs = 10_050L,
                source = "health_services_passive",
                previousBpm = 72.0,
                previousAtMs = 10_000L,
                previousSource = "health_services_passive"
            )
        )
        assertFalse(
            heartRateDuplicateShouldDropWithoutDiagnostics(
                duplicateDecision = HeartRateDuplicateDecision.Drop,
                quality = rejectedQuality
            )
        )
        assertFalse(rejectedHeartRateClearsAcceptedHeartRateForSample(rejectedQuality.reason, HeartRateDuplicateDecision.Drop))
        assertFalse(rejectedHeartRateMarksCurrentSampleRejected(HeartRateDuplicateDecision.Drop))
    }

    @Test
    fun nonDuplicateHeartRateUsesSeparateFreshSourcePriorityGuard() {
        val acceptedQuality = HeartRateSampleQuality(
            accepted = true,
            reason = "accepted",
            previousBpm = 72.0,
            previousAtMs = 10_000L,
            elapsedMs = 50L
        )
        val rejectedQuality = HeartRateSampleQuality.rejected(
            reason = "outside_plausible_range",
            previousBpm = 72.0,
            previousAtMs = 10_000L
        )
        assertEquals(
            HeartRateDuplicateDecision.Accept,
            heartRateDuplicateDecision(
                bpm = 74.0,
                atMs = 10_050L,
                source = "sensor_type_heart_rate",
                previousBpm = 72.0,
                previousAtMs = 10_000L,
                previousSource = "health_services_measure"
            )
        )
        assertEquals(
            "lower_priority_fresh_source",
            lowerPriorityFreshHeartRateSourceReason(
                quality = acceptedQuality,
                atMs = 10_050L,
                source = "sensor_type_heart_rate",
                previousBpm = 72.0,
                previousAtMs = 10_000L,
                previousSource = "health_services_measure",
                nowMs = 20_000L
            )
        )
        assertNull(
            lowerPriorityFreshHeartRateSourceReason(
                quality = rejectedQuality,
                atMs = 10_050L,
                source = "sensor_type_heart_rate",
                previousBpm = 72.0,
                previousAtMs = 10_000L,
                previousSource = "health_services_measure",
                nowMs = 20_000L
            )
        )
        assertEquals(
            HeartRateDuplicateDecision.Accept,
            heartRateDuplicateDecision(
                bpm = 72.0,
                atMs = 11_000L,
                source = "sensor_type_heart_rate",
                previousBpm = 72.0,
                previousAtMs = 10_000L,
                previousSource = "health_services_measure"
            )
        )
        assertNull(
            lowerPriorityFreshHeartRateSourceReason(
                quality = acceptedQuality,
                atMs = 11_000L,
                source = "sensor_type_heart_rate",
                previousBpm = 72.0,
                previousAtMs = 10_000L,
                previousSource = "health_services_measure",
                nowMs = 200_001L
            )
        )
        assertNull(
            lowerPriorityFreshHeartRateSourceReason(
                quality = acceptedQuality,
                atMs = 11_000L,
                source = "health_services_measure",
                previousBpm = 72.0,
                previousAtMs = 10_000L,
                previousSource = "sensor_type_heart_rate",
                nowMs = 20_000L
            )
        )
    }

    @Test
    fun latestVitalFreshnessFieldsMarkAcceptedSamplesWithoutRemovingHistory() {
        val latest = JSONObject().apply {
            put("heart_rate_available", true)
            put("heart_rate_bpm", 104.0)
            put("heart_rate_at_ms", 100_000L)
            put("hrv_available", true)
                put("hrv_source", "sensor_type_heart_beat")
            put("hrv_rmssd_ms", 44.0)
            put("hrv_at_ms", 100_000L)
        }

        putLatestVitalFreshnessFields(latest, nowMs = 500_000L)

        assertFalse(latest.getBoolean("heart_rate_fresh"))
        assertFalse(latest.getBoolean("heart_rate_invalid_value_fresh"))
        assertFalse(latest.getBoolean("heart_rate_rejected_fresh"))
        assertEquals(104.0, latest.getDouble("heart_rate_bpm"), 0.001)
        assertEquals(400_000L, latest.getLong("heart_rate_age_ms"))
        assertEquals(HealthSignalFreshness.HEART_RATE_MS, latest.getLong("heart_rate_stale_after_ms"))
        assertTrue(latest.getBoolean("heart_rate_stale"))
        assertFalse(latest.getBoolean("hrv_fresh"))
        assertFalse(latest.getBoolean("hrv_invalid_value_fresh"))
        assertFalse(latest.getBoolean("hrv_rejected_fresh"))
        assertEquals(44.0, latest.getDouble("hrv_rmssd_ms"), 0.001)
        assertEquals(400_000L, latest.getLong("hrv_age_ms"))
        assertEquals(HealthSignalFreshness.HRV_MS, latest.getLong("hrv_stale_after_ms"))
        assertTrue(latest.getBoolean("hrv_stale"))
    }

    @Test
    fun latestVitalFreshnessFieldsExposeExplicitFreshFlagsAndQualityGateHrv() {
        val latest = JSONObject().apply {
            put("heart_rate_available", true)
            put("heart_rate_bpm", 88.0)
            put("heart_rate_at_ms", 100_000L)
            put("heart_rate_source", "health_services_measure")
            put("heart_rate_rejected_reason", "low_accuracy")
            put("heart_rate_rejected_at_ms", 100_500L)
            put("hrv_available", true)
                put("hrv_source", "sensor_type_heart_beat")
            put("hrv_rmssd_ms", 32.0)
            put("hrv_at_ms", 100_000L)
            put("hrv_quality", 0.30)
            put("hrv_rmssd_rejected_reason", "low_quality")
            put("hrv_rmssd_rejected_at_ms", 100_500L)
        }

        putLatestVitalFreshnessFields(latest, nowMs = 101_000L)

        assertTrue(latest.getBoolean("heart_rate_fresh"))
        assertFalse(latest.getBoolean("heart_rate_invalid_value_fresh"))
        assertTrue(latest.getBoolean("heart_rate_rejected_fresh"))
        assertTrue(latest.getBoolean("hrv_fresh"))
        assertFalse(latest.getBoolean("hrv_invalid_value_fresh"))
        assertTrue(latest.getBoolean("hrv_rejected_fresh"))
        assertEquals(1_000L, latest.getLong("hrv_age_ms"))

        latest.put("hrv_quality", 0.80)
        latest.remove("hrv_rmssd_rejected_reason")
        putLatestVitalFreshnessFields(latest, nowMs = 101_000L)

        assertTrue(latest.getBoolean("hrv_fresh"))
        assertFalse(latest.getBoolean("hrv_rejected_fresh"))
    }

    @Test
    fun latestVitalFreshnessFieldsClearWhenCurrentSampleIsMissingOrInvalid() {
        val latest = JSONObject().apply {
            put("heart_rate_available", false)
            put("heart_rate_bpm", 104.0)
            put("heart_rate_at_ms", 100_000L)
            put("heart_rate_age_ms", 1L)
            put("heart_rate_stale_after_ms", 2L)
            put("heart_rate_stale", true)
            put("hrv_available", true)
                put("hrv_source", "sensor_type_heart_beat")
            put("hrv_rmssd_ms", 400.0)
            put("hrv_at_ms", 100_000L)
            put("hrv_age_ms", 1L)
            put("hrv_stale_after_ms", 2L)
            put("hrv_stale", true)
        }

        putLatestVitalFreshnessFields(latest, nowMs = 101_000L)

        assertFalse(latest.getBoolean("heart_rate_fresh"))
        assertFalse(latest.getBoolean("heart_rate_invalid_value_fresh"))
        assertFalse(latest.getBoolean("heart_rate_rejected_fresh"))
        assertFalse(latest.getBoolean("hrv_fresh"))
        assertTrue(latest.getBoolean("hrv_invalid_value_fresh"))
        assertFalse(latest.getBoolean("hrv_rejected_fresh"))
        assertFalse(latest.has("heart_rate_age_ms"))
        assertFalse(latest.has("heart_rate_stale_after_ms"))
        assertFalse(latest.has("heart_rate_stale"))
        assertFalse(latest.has("hrv_age_ms"))
        assertFalse(latest.has("hrv_stale_after_ms"))
        assertFalse(latest.has("hrv_stale"))
    }

    @Test
    fun latestVitalFreshnessFieldsKeepSourceProvenancedAcceptedHeartRate() {
        val latest = JSONObject().apply {
            put("heart_rate_available", false)
            put("heart_rate_bpm", 104.0)
            put("heart_rate_at_ms", 100_000L)
            put("heart_rate_source", "health_services_measure")
            put("heart_rate_availability_source", "sensor_type_heart_rate")
            put("heart_rate_availability_reason", "waiting for heart-rate samples")
        }

        putLatestVitalFreshnessFields(latest, nowMs = 101_000L)

        assertTrue(latest.getBoolean("heart_rate_fresh"))
        assertFalse(latest.getBoolean("heart_rate_invalid_value_fresh"))
        assertEquals(1_000L, latest.getLong("heart_rate_age_ms"))
        assertEquals(HealthSignalFreshness.HEART_RATE_MS, latest.getLong("heart_rate_stale_after_ms"))
        assertFalse(latest.getBoolean("heart_rate_stale"))
    }

    @Test
    fun latestVitalFreshnessFieldsRejectHrvWithoutSourceProvenance() {
        val latest = JSONObject().apply {
            put("hrv_available", true)
            put("hrv_rmssd_ms", 44.0)
            put("hrv_at_ms", 100_000L)
            put("hrv_quality", 0.80)
            put("hrv_age_ms", 1L)
            put("hrv_stale_after_ms", 2L)
            put("hrv_stale", false)
        }

        putLatestVitalFreshnessFields(latest, nowMs = 101_000L)

        assertFalse(latest.getBoolean("hrv_fresh"))
        assertFalse(latest.getBoolean("hrv_invalid_value_fresh"))
        assertFalse(latest.getBoolean("hrv_rejected_fresh"))
        assertFalse(latest.has("hrv_age_ms"))
        assertFalse(latest.has("hrv_stale_after_ms"))
        assertFalse(latest.has("hrv_stale"))
    }

    @Test
    fun latestFreshnessRefreshWritesCurrentPresentationFields() {
        val latest = JSONObject().apply {
            put("heart_rate_available", true)
            put("heart_rate_bpm", 84.0)
            put("heart_rate_at_ms", 99_000L)
            put("heart_rate_source", "health_services_measure")
            put("heart_rate_presentation_reason", "stale_sample")
            put("hrv_available", true)
                put("hrv_source", "sensor_type_heart_beat")
            put("hrv_rmssd_ms", 44.4)
            put("hrv_at_ms", 99_000L)
            put("hrv_quality", 0.80)
            put("hrv_baseline_rmssd_ms", 40.0)
        }

        putLatestFreshnessAndStressFields(latest, nowMs = 100_000L)

        assertEquals("HR 84", latest.getString("heart_rate_presentation_label"))
        assertEquals("HR 84", latest.getString("heart_rate_presentation_visible_text"))
        assertEquals("Measure HR", latest.getString("heart_rate_presentation_title"))
        assertEquals("HR 84 Measure HR", latest.getString("heart_rate_presentation_content_description"))
        assertEquals("accepted", latest.getString("heart_rate_presentation_state"))
        assertFalse(latest.has("heart_rate_presentation_reason"))
        assertEquals(2 * 60 * 1000L, latest.getLong("heart_rate_presentation_valid_for_ms"))
        assertEquals(220_000L, latest.getLong("heart_rate_presentation_valid_until_ms"))
        assertEquals(84.0, latest.getDouble("heart_rate_presentation_fresh_bpm"), 0.001)
        assertEquals("HRV 44 +11% q80%", latest.getString("hrv_presentation_line"))
        assertEquals("accepted", latest.getString("hrv_presentation_state"))
        assertFalse(latest.has("hrv_presentation_reason"))
        assertEquals(44.4, latest.getDouble("hrv_presentation_fresh_rmssd_ms"), 0.001)
    }

    @Test
    fun latestFreshnessRefreshRestoresPersistedStressWhenCurrentSignalsCannotScore() {
        val root = Files.createTempDirectory("health-latest-stress-retain").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val latestFile = File(root, "status/health_latest.json").apply {
                parentFile?.mkdirs()
                writeText(
                    JSONObject()
                        .put("stress_available", true)
                        .put("stress_displayable", true)
                        .put("stress_score", 64)
                        .put("stress_confidence", 0.64)
                        .put("stress_short_text", "STR 64")
                        .put("stress_at_ms", 99_000L)
                        .toString()
                )
            }
            store.refreshLatestFreshness(nowMs = 100_000L)

            latestFile.writeText(
                JSONObject()
                    .put("heart_rate_available", true)
                    .put("heart_rate_rejected_reason", "unreliable_accuracy")
                    .put("heart_rate_rejected_at_ms", 260_001L)
                    .toString()
            )

            val latest = store.refreshLatestFreshness(nowMs = 260_001L)
            val latestJson = JSONObject(latestFile.readText())
            val stressSnapshot = JSONObject(File(root, "status/$STRESS_LATEST_FILE_NAME").readText())

            assertEquals(64, latest.stressScore)
            assertTrue(latest.stressAvailable)
            assertFalse(latest.stressDisplayable)
            assertEquals("stale", latest.stressDisplayState)
            assertTrue(latestJson.getBoolean("stress_retained_last_known"))
            assertEquals(64, stressSnapshot.getInt("stress_score"))
            assertTrue(stressSnapshot.getBoolean("stress_retained_last_known"))
            assertEquals("STR 64", WatchFaceMetricLabels.stress(ClawHarkStatus.fromJson(latestJson.toString()), 260_001L))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun latestFreshnessRefreshDoesNotRestorePersistedStressOnFreshNoSensorContact() {
        val root = Files.createTempDirectory("health-latest-stress-off-wrist").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val latestFile = File(root, "status/health_latest.json").apply {
                parentFile?.mkdirs()
                writeText(
                    JSONObject()
                        .put("stress_available", true)
                        .put("stress_displayable", true)
                        .put("stress_score", 72)
                        .put("stress_confidence", 0.72)
                        .put("stress_short_text", "STR 72")
                        .put("stress_at_ms", 99_000L)
                        .toString()
                )
            }
            store.refreshLatestFreshness(nowMs = 100_000L)

            latestFile.writeText(
                JSONObject()
                    .put("heart_rate_rejected_reason", "no_sensor_contact")
                    .put("heart_rate_rejected_at_ms", 120_000L)
                    .toString()
            )

            val latest = store.refreshLatestFreshness(nowMs = 120_000L)
            val latestJson = JSONObject(latestFile.readText())

            assertNull(latest.stressScore)
            assertFalse(latest.stressAvailable)
            assertFalse(latestJson.has("stress_score"))
            assertFalse(latestJson.has("stress_retained_last_known"))
            assertEquals("fresh_off_wrist_no_contact", latestJson.getString("stress_retention_suppressed_reason"))
            assertEquals("STR --", WatchFaceMetricLabels.stress(ClawHarkStatus.fromJson(latestJson.toString()), 120_000L))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun latestFreshnessRefreshDoesNotRestoreTooOldPersistedStress() {
        val root = Files.createTempDirectory("health-latest-stress-too-old").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val latestFile = File(root, "status/health_latest.json").apply {
                parentFile?.mkdirs()
                writeText(
                    JSONObject()
                        .put("stress_available", true)
                        .put("stress_displayable", true)
                        .put("stress_score", 64)
                        .put("stress_confidence", 0.64)
                        .put("stress_short_text", "STR 64")
                        .put("stress_at_ms", 99_000L)
                        .toString()
                )
            }
            store.refreshLatestFreshness(nowMs = 100_000L)

            latestFile.writeText(JSONObject().toString())

            val latest = store.refreshLatestFreshness(nowMs = 99_000L + 21 * 60 * 1000L)
            val latestJson = JSONObject(latestFile.readText())

            assertNull(latest.stressScore)
            assertFalse(latest.stressAvailable)
            assertFalse(latestJson.has("stress_score"))
            assertEquals("stress_last_known_too_old", latestJson.getString("stress_retention_suppressed_reason"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun latestFreshnessRefreshDoesNotPersistBlankStressTextForLowConfidenceScore() {
        val root = Files.createTempDirectory("health-latest-stress-low-confidence").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val latestFile = File(root, "status/health_latest.json").apply {
                parentFile?.mkdirs()
                writeText(
                    JSONObject()
                        .put("stress_available", true)
                        .put("stress_displayable", false)
                        .put("stress_score", 64)
                        .put("stress_confidence", 0.10)
                        .put("stress_short_text", "STR --")
                        .put("stress_at_ms", 99_000L)
                        .toString()
                )
            }

            val latest = store.refreshLatestFreshness(nowMs = 100_000L)
            val latestJson = JSONObject(latestFile.readText())
            val status = ClawHarkStatus.fromJson(latestJson.toString())

            assertEquals(64, latest.stressScore)
            assertEquals("STR 64", latest.stressShortText)
            assertEquals("STR 64", latestJson.getString("stress_short_text"))
            assertEquals("STR 64", WatchFaceMetricLabels.stress(status, nowMs = 100_000L))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun latestParserKeepsNumericStressTextWhenScoreIsUnavailableForAlerts() {
        val latest = HealthMetricsLatest.fromJson(
            JSONObject()
                .put("stress_available", false)
                .put("stress_displayable", false)
                .put("stress_score", 64)
                .put("stress_confidence", 0.54)
                .put("stress_short_text", "STR --")
                .put("stress_label", "Stress unknown")
                .put("stress_at_ms", 99_000L)
        )

        assertEquals(64, latest.stressScore)
        assertFalse(latest.stressAvailable)
        assertEquals("STR 64", latest.stressShortText)
        assertEquals("Elevated stress 64 low conf", latest.stressLabel)
    }

    @Test
    fun latestSummaryShowsAuditOnlyRetainedStressScore() {
        val latest = HealthMetricsLatest(
            stressScore = 64,
            stressAvailable = false,
            stressDisplayable = false,
            stressConfidence = 0.64,
            stressDisplayState = "stale",
            stressShortText = "STR 64",
            stressAtMs = 99_000L,
            stressRetainedLastKnown = true
        )

        assertEquals(
            "STR 64 · HR -- · HRV unavailable · no sample",
            latest.toSummary(nowMs = 260_001L)
        )
    }

    @Test
    fun latestFreshnessRefreshWritesRecentStressEvidenceScalars() {
        val latest = JSONObject().apply {
            put("heart_rate_available", true)
            put("heart_rate_bpm", 104.0)
            put("heart_rate_at_ms", 99_000L)
            put("heart_rate_source", "health_services_measure")
            put("heart_rate_5m_avg_bpm", 78.0)
            put("heart_rate_5m_samples", 5)
            put("hrv_available", true)
                put("hrv_source", "sensor_type_heart_beat")
            put("hrv_rmssd_ms", 45.0)
            put("hrv_at_ms", 99_000L)
            put("hrv_quality", 0.90)
            put("hrv_5m_avg_ms", 100.0)
            put("hrv_5m_samples", 5)
        }

        putLatestFreshnessAndStressFields(latest, nowMs = 100_000L)

        assertEquals(26.0, latest.getDouble("heart_rate_recent_rise_bpm"), 0.001)
        assertEquals(78.0, latest.getDouble("heart_rate_recent_rise_reference_bpm"), 0.001)
        assertEquals(55.0, latest.getDouble("hrv_recent_drop_pct"), 0.001)
        assertEquals(100.0, latest.getDouble("hrv_recent_drop_reference_ms"), 0.001)
        assertTrue(latest.getJSONArray("stress_signal").toStringList().contains("hr_recent_rise=26bpm"))
        assertTrue(latest.getJSONArray("stress_signal").toStringList().contains("rmssd_recent_drop=55pct"))
    }

    @Test
    fun latestFreshnessRefreshClearsStaleRecentStressEvidenceScalars() {
        val latest = JSONObject().apply {
            put("heart_rate_recent_rise_bpm", 26.0)
            put("heart_rate_recent_rise_reference_bpm", 78.0)
            put("hrv_recent_drop_pct", 55.0)
            put("hrv_recent_drop_reference_ms", 100.0)
        }

        putLatestFreshnessAndStressFields(latest, nowMs = 100_000L)

        assertFalse(latest.has("heart_rate_recent_rise_bpm"))
        assertFalse(latest.has("heart_rate_recent_rise_reference_bpm"))
        assertFalse(latest.has("hrv_recent_drop_pct"))
        assertFalse(latest.has("hrv_recent_drop_reference_ms"))
    }

    @Test
    fun latestParserCarriesConsistentRecentStressEvidenceScalars() {
        val parsed = HealthMetricsLatest.fromJson(
            JSONObject().apply {
                put("heart_rate_available", true)
                put("heart_rate_bpm", 104.0)
                put("heart_rate_at_ms", 99_000L)
                put("heart_rate_5m_avg_bpm", 78.0)
                put("heart_rate_5m_samples", 5)
                put("heart_rate_recent_rise_bpm", 26.0)
                put("heart_rate_recent_rise_reference_bpm", 78.0)
                put("hrv_available", true)
                put("hrv_source", "sensor_type_heart_beat")
                put("hrv_rmssd_ms", 45.0)
                put("hrv_at_ms", 99_000L)
                put("hrv_quality", 0.90)
                put("hrv_5m_avg_ms", 100.0)
                put("hrv_5m_samples", 5)
                put("hrv_recent_drop_pct", 55.0)
                put("hrv_recent_drop_reference_ms", 100.0)
            }
        )

        assertEquals(26.0, parsed.heartRateRecentRiseBpm!!, 0.001)
        assertEquals(78.0, parsed.heartRateRecentRiseReferenceBpm!!, 0.001)
        assertEquals(55.0, parsed.hrvRecentDropPct!!, 0.001)
        assertEquals(100.0, parsed.hrvRecentDropReferenceMs!!, 0.001)
    }

    @Test
    fun recentStressEvidenceValidatorDropsInconsistentScalars() {
        val heartRateRecentRise = RecentStressEvidenceFields.heartRateRecentRiseOrNull(
            explicitRiseBpm = 99.0,
            explicitReferenceBpm = 78.0,
            heartRateBpm = 104.0,
            heartRateAvg5mBpm = 78.0,
            heartRateSamples5m = 5
        )
        val hrvRecentDrop = RecentStressEvidenceFields.hrvRecentDropOrNull(
            explicitDropPct = 99.0,
            explicitReferenceMs = 100.0,
            hrvRmssdMs = 45.0,
            hrvQuality = 0.90,
            hrvAvg5mMs = 100.0,
            hrvSamples5m = 5,
            hrvSource = "sensor_type_heart_beat"
        )

        assertNull(heartRateRecentRise)
        assertNull(hrvRecentDrop)
    }

    @Test
    fun recentStressEvidenceValidatorRequiresHrvSourceForRecentDropScalars() {
        val hrvRecentDrop = RecentStressEvidenceFields.hrvRecentDropOrNull(
            explicitDropPct = 55.0,
            explicitReferenceMs = 100.0,
            hrvRmssdMs = 45.0,
            hrvQuality = 0.90,
            hrvAvg5mMs = 100.0,
            hrvSamples5m = 5,
            hrvSource = null
        )

        assertNull(hrvRecentDrop)
    }

    @Test
    fun latestFreshnessRefreshUsesFreshRawBeatCapabilityAsHrvWaitingDiagnostic() {
        val latest = JSONObject().apply {
            put("hrv_available", false)
            put("raw_heart_beat_sensor_available", true)
            put("health_capabilities_at_ms", 98_000L)
            put("android_sensor_capabilities_at_ms", 99_000L)
        }

        putLatestFreshnessAndStressFields(latest, nowMs = 100_000L)

        assertEquals("HRV waiting beats", latest.getString("hrv_presentation_line"))
        assertEquals("waiting", latest.getString("hrv_presentation_state"))
        assertEquals("waiting_for_beat_events", latest.getString("hrv_presentation_reason"))
        assertFalse(latest.has("hrv_presentation_fresh_rmssd_ms"))
        assertFalse(latest.getBoolean("stress_available"))
        assertEquals(99_000L, latest.getLong("stress_at_ms"))
        assertTrue(
            latest.getJSONArray("stress_drivers")
                .toStringList()
                .contains("hrv_unavailable_reason_waiting_for_beat_events")
        )
        assertTrue(
            latest.getJSONArray("stress_drivers")
                .toStringList()
                .contains("hrv_availability_source_android_sensor_manager")
        )
    }

    @Test
    fun latestFreshnessRefreshUsesFreshMissingRawBeatCapabilityAsUnavailableHrvDiagnostic() {
        val latest = JSONObject().apply {
            put("hrv_available", false)
            put("raw_heart_beat_sensor_available", false)
            put("health_capabilities_at_ms", 98_000L)
            put("android_sensor_capabilities_at_ms", 99_000L)
        }

        putLatestFreshnessAndStressFields(latest, nowMs = 100_000L)

        assertEquals("HRV no raw beats", latest.getString("hrv_presentation_line"))
        assertEquals("unavailable", latest.getString("hrv_presentation_state"))
        assertEquals("sensor_unavailable", latest.getString("hrv_presentation_reason"))
        assertFalse(latest.getBoolean("stress_available"))
        assertEquals(99_000L, latest.getLong("stress_at_ms"))
        assertTrue(
            latest.getJSONArray("stress_drivers")
                .toStringList()
                .contains("hrv_unavailable_reason_sensor_unavailable")
        )
        assertTrue(
            latest.getJSONArray("stress_drivers")
                .toStringList()
                .contains("hrv_availability_source_android_sensor_manager")
        )
    }

    @Test
    fun latestFreshnessRefreshPrefersFreshSamsungRejectedHrvOverAndroidUnavailableDiagnostic() {
        val latest = JSONObject().apply {
            put("hrv_available", false)
            put("raw_heart_beat_sensor_available", false)
            put("android_sensor_capabilities_at_ms", 99_000L)
            put("hrv_availability_at_ms", 99_000L)
            put("hrv_availability_source", "android_sensor_manager")
            put("hrv_availability_reason", "sensor unavailable")
            put("hrv_rmssd_rejected_at_ms", 99_500L)
            put("hrv_rmssd_rejected_source", SAMSUNG_HEALTH_SENSOR_HRV_SOURCE)
            put("hrv_rmssd_rejected_reason", "insufficient_clean_rr")
            put("hrv_rmssd_rejected_clean_rr_count", 7)
            put("hrv_rmssd_rejected_raw_rr_count", 24)
        }

        putLatestFreshnessAndStressFields(latest, nowMs = 100_000L)

        assertEquals("HRV building 7/24", latest.getString("hrv_presentation_line"))
        assertEquals("rejected", latest.getString("hrv_presentation_state"))
        assertEquals("insufficient_clean_rr", latest.getString("hrv_presentation_reason"))
        assertFalse(latest.getBoolean("stress_available"))
        assertEquals(99_500L, latest.getLong("stress_at_ms"))
        val stressDrivers = latest.getJSONArray("stress_drivers").toStringList()
        assertTrue(stressDrivers.contains("hrv_unavailable"))
        assertTrue(stressDrivers.contains("hrv_rejected_insufficient_clean_rr"))
        assertTrue(stressDrivers.contains("hrv_rejected_source_samsung_health_sensor_ibi"))
        assertTrue(stressDrivers.contains("hrv_rejected_rr_7_24"))
        assertFalse(stressDrivers.contains("hrv_unavailable_reason_sensor_unavailable"))
        assertFalse(stressDrivers.contains("hrv_availability_source_android_sensor_manager"))
        val stressSignal = latest.getJSONArray("stress_signal").toStringList()
        assertTrue(stressSignal.contains("hrv_rejected=insufficient_clean_rr"))
        assertTrue(stressSignal.contains("hrv_rejected_source=samsung_health_sensor_ibi"))
        assertTrue(stressSignal.contains("hrv_rejected_rr=7/24"))
        assertFalse(stressSignal.contains("hrv_unavailable_reason=sensor_unavailable"))
        assertFalse(stressSignal.contains("hrv_availability_source=android_sensor_manager"))
    }

    @Test
    fun latestFreshnessRefreshKeepsMissingRawBeatCapabilityBeyondRmssdWindow() {
        val latest = JSONObject().apply {
            put("hrv_available", false)
            put("raw_heart_beat_sensor_available", false)
            put("android_sensor_capabilities_at_ms", 99_000L)
        }

        putLatestFreshnessAndStressFields(
            latest,
            nowMs = 99_000L + HealthSignalFreshness.HRV_MS + 1L
        )

        assertEquals("HRV no raw beats", latest.getString("hrv_presentation_line"))
        assertEquals("unavailable", latest.getString("hrv_presentation_state"))
        assertEquals("sensor_unavailable", latest.getString("hrv_presentation_reason"))
        assertFalse(latest.getBoolean("stress_available"))
        assertEquals(99_000L, latest.getLong("stress_at_ms"))
        assertTrue(
            latest.getJSONArray("stress_drivers")
                .toStringList()
                .contains("hrv_unavailable_reason_sensor_unavailable")
        )
        assertTrue(
            latest.getJSONArray("stress_drivers")
                .toStringList()
                .contains("hrv_availability_source_android_sensor_manager")
        )
    }

    @Test
    fun latestFreshnessRefreshDoesNotUseGlobalCapabilityTimestampForRawBeatDiagnostic() {
        val latest = JSONObject().apply {
            put("hrv_available", false)
            put("raw_heart_beat_sensor_available", true)
            put("health_capabilities_at_ms", 499_000L)
            put("android_sensor_capabilities_at_ms", 99_000L)
        }

        putLatestFreshnessAndStressFields(
            latest,
            nowMs = 99_000L + HealthSignalFreshness.HRV_AVAILABILITY_MS + 1L
        )

        assertEquals("HRV waiting beats", latest.getString("hrv_presentation_line"))
        assertEquals("waiting", latest.getString("hrv_presentation_state"))
        assertFalse(latest.getBoolean("stress_available"))
        assertEquals(0L, latest.getLong("stress_at_ms"))
        assertTrue(
            !latest.getJSONArray("stress_drivers")
                .toStringList()
                .contains("hrv_unavailable_reason_waiting_for_beat_events")
        )
        assertTrue(
            !latest.getJSONArray("stress_drivers")
                .toStringList()
                .contains("hrv_availability_source_android_sensor_manager")
        )
    }

    @Test
    fun latestFreshnessRefreshClearsStalePresentationFreshValues() {
        val latest = JSONObject().apply {
            put("heart_rate_available", true)
            put("heart_rate_bpm", 84.0)
            put("heart_rate_at_ms", 100_000L)
            put("heart_rate_source", "health_services_measure")
            put("heart_rate_presentation_fresh_bpm", 84.0)
            put("heart_rate_presentation_reason", "low_accuracy")
            put("hrv_available", true)
                put("hrv_source", "sensor_type_heart_beat")
            put("hrv_rmssd_ms", 44.4)
            put("hrv_at_ms", 100_000L)
            put("hrv_quality", 0.80)
            put("hrv_presentation_fresh_rmssd_ms", 44.4)
            put("hrv_presentation_reason", "low_quality")
        }

        putLatestFreshnessAndStressFields(latest, nowMs = 500_000L)

        assertEquals("HR --", latest.getString("heart_rate_presentation_label"))
        assertEquals("HR stale", latest.getString("heart_rate_presentation_visible_text"))
        assertEquals("HR stale", latest.getString("heart_rate_presentation_title"))
        assertEquals("stale", latest.getString("heart_rate_presentation_state"))
        assertEquals("stale_sample", latest.getString("heart_rate_presentation_reason"))
        assertEquals(2 * 60 * 1000L, latest.getLong("heart_rate_presentation_valid_for_ms"))
        assertEquals(620_000L, latest.getLong("heart_rate_presentation_valid_until_ms"))
        assertFalse(latest.has("heart_rate_presentation_fresh_bpm"))
        assertEquals("HRV stale", latest.getString("hrv_presentation_line"))
        assertEquals("stale", latest.getString("hrv_presentation_state"))
        assertEquals("stale_sample", latest.getString("hrv_presentation_reason"))
        assertFalse(latest.has("hrv_presentation_fresh_rmssd_ms"))
    }

    @Test
    fun latestFreshnessRefreshDoesNotCoerceMalformedVitalTimestamps() {
        val latest = JSONObject().apply {
            put("heart_rate_available", true)
            put("heart_rate_bpm", 116.0)
            put("heart_rate_at_ms", 99_000.5)
            put("heart_rate_source", "health_services_measure")
            put("heart_rate_baseline_bpm", 72.0)
            put("heart_rate_baseline_samples", 12)
            put("hrv_available", true)
                put("hrv_source", "sensor_type_heart_beat")
            put("hrv_rmssd_ms", 18.0)
            put("hrv_at_ms", 99_000.5)
            put("hrv_quality", 0.92)
            put("hrv_baseline_rmssd_ms", 54.0)
            put("hrv_baseline_samples", 12)
        }

        putLatestFreshnessAndStressFields(latest, nowMs = 100_000L)

        assertFalse(latest.has("heart_rate_age_ms"))
        assertFalse(latest.has("heart_rate_stale"))
        assertFalse(latest.has("heart_rate_presentation_fresh_bpm"))
        assertEquals("HR --", latest.getString("heart_rate_presentation_visible_text"))
        assertEquals("HR waiting", latest.getString("heart_rate_presentation_title"))
        assertEquals("waiting", latest.getString("heart_rate_presentation_state"))
        assertEquals("waiting_for_sample", latest.getString("heart_rate_presentation_reason"))
        assertFalse(latest.has("hrv_age_ms"))
        assertFalse(latest.has("hrv_stale"))
        assertFalse(latest.has("hrv_presentation_fresh_rmssd_ms"))
        assertEquals("HRV waiting", latest.getString("hrv_presentation_line"))
        assertEquals("waiting", latest.getString("hrv_presentation_state"))
        assertEquals("waiting_for_sample", latest.getString("hrv_presentation_reason"))
        assertFalse(latest.getBoolean("stress_available"))
        assertFalse(latest.has("stress_score"))
        assertEquals(0L, latest.getLong("stress_at_ms"))
    }

    @Test
    fun latestFreshnessRefreshClearsExpiredMovementButKeepsActivityAudit() {
        val latest = JSONObject().apply {
            put("steps_delta", 42.0)
            put("steps_delta_window_ms", 60_000L)
            put("steps_per_min", 42.0)
            put("steps_per_min_at_ms", 99_000L)
            put("movement_active", true)
            put("movement_at_ms", 99_000L)
            put("movement_source", "steps_per_min")
            put("activity_state", "USER_ACTIVITY_ACTIVE")
            put("activity_at_ms", 99_000L)
        }

        putLatestFreshnessAndStressFields(latest, nowMs = 1_100_000L)

        assertFalse(latest.getBoolean("movement_active"))
        assertFalse(latest.getBoolean("movement_fresh"))
        assertFalse(latest.has("movement_at_ms"))
        assertFalse(latest.has("movement_source"))
        assertTrue(latest.getBoolean("activity_fresh"))
        assertFalse(latest.getBoolean("exercise_fresh"))
    }

    @Test
    fun latestFreshnessRefreshDoesNotCoerceMalformedMovementTimestamps() {
        val latest = JSONObject().apply {
            put("steps_delta", 42.0)
            put("steps_delta_window_ms", 60_000L)
            put("steps_per_min", 42.0)
            put("steps_per_min_at_ms", 99_000.5)
            put("distance_delta_m", 90.0)
            put("distance_delta_window_ms", 60_000L)
            put("distance_m_per_min", 90.0)
            put("distance_m_per_min_at_ms", -1L)
            put("activity_state", "USER_ACTIVITY_ACTIVE")
            put("activity_at_ms", 99_500.5)
            put("movement_active", true)
            put("movement_at_ms", 99_000L)
            put("movement_source", "steps_per_min")
        }

        putLatestFreshnessAndStressFields(latest, nowMs = 100_000L)

        assertFalse(latest.getBoolean("movement_active"))
        assertFalse(latest.getBoolean("movement_fresh"))
        assertFalse(latest.has("movement_at_ms"))
        assertFalse(latest.has("movement_source"))
        assertFalse(latest.getBoolean("activity_fresh"))
        assertFalse(latest.getBoolean("exercise_fresh"))
        assertEquals(emptyList<String>(), HealthSignalFreshness.stressSignal(
            HealthMetricsLatest.fromJson(latest),
            nowMs = 100_000L
        ))
    }

    @Test
    fun latestFreshnessRefreshSeparatesExerciseContextFromLongLivedActivity() {
        val latest = JSONObject().apply {
            put("activity_state", "USER_ACTIVITY_EXERCISE")
            put("exercise_type", "RUNNING")
            put("activity_at_ms", 100_000L)
        }

        putLatestFreshnessAndStressFields(latest, nowMs = 2_000_001L)

        assertTrue(latest.getBoolean("activity_fresh"))
        assertFalse(latest.getBoolean("exercise_fresh"))
        assertFalse(latest.getBoolean("movement_fresh"))
        assertFalse(latest.getBoolean("movement_active"))
    }

    @Test
    fun latestFreshnessRefreshRecomputesStressDisplayStateWhenEvidenceStales() {
        val latest = JSONObject().apply {
            put("heart_rate_available", true)
            put("heart_rate_bpm", 116.0)
            put("heart_rate_at_ms", 99_000L)
            put("heart_rate_baseline_bpm", 72.0)
            put("heart_rate_baseline_samples", 12)
            put("heart_rate_1m_avg_bpm", 112.0)
            put("heart_rate_5m_avg_bpm", 104.0)
            put("heart_rate_trend_bpm_per_min", 4.0)
            put("heart_rate_5m_samples", 8)
            put("hrv_available", true)
                put("hrv_source", "sensor_type_heart_beat")
            put("hrv_rmssd_ms", 18.0)
            put("hrv_at_ms", 99_000L)
            put("hrv_quality", 0.82)
            put("hrv_baseline_rmssd_ms", 54.0)
            put("hrv_baseline_samples", 12)
            put("hrv_5m_avg_ms", 24.0)
            put("hrv_trend_ms_per_min", -4.2)
            put("hrv_5m_samples", 8)
        }

        putLatestFreshnessAndStressFields(latest, nowMs = 100_000L)

        assertTrue(latest.getBoolean("stress_displayable"))
        assertEquals("strong", latest.getString("stress_display_state"))
        assertEquals(emptyList<String>(), latest.getJSONArray("stress_display_blockers").toStringList())
        assertTrue(latest.getString("stress_confidence_line").startsWith("Conf "))

        putLatestFreshnessAndStressFields(latest, nowMs = 500_000L)

        assertEquals(401_000L, latest.getLong("heart_rate_age_ms"))
        assertTrue(latest.getBoolean("heart_rate_stale"))
        assertEquals(401_000L, latest.getLong("hrv_age_ms"))
        assertTrue(latest.getBoolean("hrv_stale"))
        assertTrue(latest.getBoolean("stress_available"))
        assertTrue(latest.has("stress_score"))
        assertFalse(latest.getBoolean("stress_displayable"))
        assertEquals("stale", latest.getString("stress_display_state"))
        assertEquals(
            listOf("stale", "confidence_below_0_55"),
            latest.getJSONArray("stress_display_blockers").toStringList()
        )
        assertTrue(latest.getJSONArray("stress_drivers").toStringList().contains("hrv_lookback_18ms"))
        assertTrue(latest.getJSONArray("stress_drivers").toStringList().contains("hrv_lookback_age_6m"))
        assertEquals(500_000L, latest.getLong("stress_calculated_at_ms"))
        assertFalse(latest.has("stress_confidence_line"))
        assertFalse(latest.has("stress_signal_badge"))
        assertEquals(emptyList<String>(), latest.getJSONArray("stress_signal").toStringList())
    }

    @Test
    fun timeSkewedHrHrvStressCanRemainDisplayableWithReducedConfidence() {
        val latest = JSONObject().apply {
            put("heart_rate_available", true)
            put("heart_rate_bpm", 100.0)
            put("heart_rate_at_ms", 99_000L)
            put("heart_rate_source", "health_services_measure")
            put("heart_rate_baseline_bpm", 70.0)
            put("heart_rate_baseline_samples", 8)
            put("hrv_available", true)
                put("hrv_source", "sensor_type_heart_beat")
            put("hrv_rmssd_ms", 18.0)
            put("hrv_at_ms", 8_000L)
            put("hrv_quality", 0.90)
            put("hrv_baseline_rmssd_ms", 54.0)
            put("hrv_baseline_samples", 8)
        }

        putLatestFreshnessAndStressFields(latest, nowMs = 100_000L)

        assertTrue(latest.getBoolean("stress_available"))
        assertEquals("time_skewed", latest.getString("stress_signal_alignment"))
        assertEquals("time gap", latest.getString("stress_signal_badge"))
        assertTrue(latest.getString("stress_confidence_line").startsWith("Conf "))
        assertTrue(latest.getString("stress_confidence_line").endsWith(" time gap"))
        assertEquals(0.62, latest.getDouble("stress_confidence"), 0.001)
        assertTrue(latest.getBoolean("stress_displayable"))
        assertEquals("displayable", latest.getString("stress_display_state"))
        assertEquals(emptyList<String>(), latest.getJSONArray("stress_display_blockers").toStringList())
        assertEquals(
            listOf(
                "stress_alignment=time_skewed",
                "stress_conf_adj=-0.04",
                "stress_skew_ms=91000",
                "hr=100",
                "hr_source=health_services_measure",
                "hr_base=70",
                "hr_base_n=8",
                "rmssd=18",
                "hrv_source=sensor_type_heart_beat",
                "hrv_q=0.90",
                "rmssd_base=54",
                "rmssd_base_n=8"
            ),
            latest.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun latestStressAuditUsesPassiveHeartRateAvailabilityDiagnostic() {
        val latest = JSONObject().apply {
            put("heart_rate_available", false)
            put("passive_heart_rate_available", false)
            put("heart_rate_availability_at_ms", 99_000L)
            put("heart_rate_availability_source", "health_services_measure")
            put("heart_rate_availability_reason", "sample accepted")
            put("passive_heart_rate_availability_at_ms", 99_500L)
            put("passive_heart_rate_availability_source", "health_services_passive")
            put("passive_heart_rate_availability_reason", "UNAVAILABLE_DEVICE_OFF_BODY")
        }

        putLatestFreshnessAndStressFields(latest, nowMs = 100_000L)

        assertFalse(latest.getBoolean("stress_available"))
        assertEquals(99_500L, latest.getLong("stress_at_ms"))
        assertTrue(latest.getJSONArray("stress_drivers").toStringList().contains(
            "hr_unavailable_reason_unavailable_device_off_body"
        ))
        assertTrue(latest.getJSONArray("stress_drivers").toStringList().contains(
            "hr_availability_source_health_services_passive"
        ))
    }

    @Test
    fun unsustainedHrvOnlyStressIsLoggedButNotDisplayableInLatest() {
        val latest = JSONObject().apply {
            put("hrv_available", true)
                put("hrv_source", "sensor_type_heart_beat")
            put("hrv_rmssd_ms", 18.0)
            put("hrv_at_ms", 99_000L)
            put("hrv_quality", 0.92)
            put("hrv_baseline_rmssd_ms", 54.0)
            put("hrv_baseline_samples", 12)
            put("hrv_1m_avg_ms", 48.0)
            put("hrv_5m_avg_ms", 52.0)
            put("hrv_1m_samples", 2)
            put("hrv_5m_samples", 4)
        }

        putLatestFreshnessAndStressFields(latest, nowMs = 100_000L)

        assertTrue(latest.getBoolean("stress_available"))
        assertFalse(latest.getBoolean("stress_displayable"))
        assertEquals("blocked", latest.getString("stress_display_state"))
        assertFalse(latest.getBoolean("stress_hrv_only_fallback"))
        assertTrue(latest.getDouble("stress_confidence") < StressDisplayPolicy.MIN_DISPLAY_CONFIDENCE)
        assertTrue(latest.getJSONArray("stress_drivers").toStringList().contains("hrv_only_not_sustained"))
        assertEquals(
            listOf("confidence_below_0_55", "hrv_only_not_sustained"),
            latest.getJSONArray("stress_display_blockers").toStringList()
        )
    }

    @Test
    fun sparseHrOnlyStressIsLoggedButNotDisplayableInLatest() {
        val latest = JSONObject().apply {
            put("heart_rate_available", true)
            put("heart_rate_bpm", 104.0)
            put("heart_rate_at_ms", 99_000L)
            put("heart_rate_baseline_bpm", 70.0)
            put("heart_rate_baseline_samples", 12)
            put("heart_rate_1m_avg_bpm", 101.0)
            put("heart_rate_5m_avg_bpm", 98.0)
            put("heart_rate_1m_samples", 1)
            put("heart_rate_5m_samples", 5)
            put("hrv_available", false)
        }

        putLatestFreshnessAndStressFields(latest, nowMs = 100_000L)

        assertTrue(latest.getBoolean("stress_available"))
        assertFalse(latest.getBoolean("stress_displayable"))
        assertEquals("blocked", latest.getString("stress_display_state"))
        assertFalse(latest.getBoolean("stress_hr_only_fallback"))
        assertTrue(latest.getDouble("stress_confidence") < StressDisplayPolicy.MIN_DISPLAY_CONFIDENCE)
        assertTrue(latest.getJSONArray("stress_drivers").toStringList().contains("hr_only_sparse_short_window"))
        assertEquals(
            listOf("confidence_below_0_55", "hr_only_sparse_short_window"),
            latest.getJSONArray("stress_display_blockers").toStringList()
        )
    }

    @Test
    fun lowConfidenceStressUsesDecayedPreviousStressAsPrior() {
        val base = JSONObject().apply {
            put("heart_rate_available", true)
            put("heart_rate_bpm", 104.0)
            put("heart_rate_at_ms", 99_000L)
            put("heart_rate_source", "health_services_measure")
            put("heart_rate_baseline_bpm", 70.0)
            put("heart_rate_baseline_samples", 12)
            put("heart_rate_1m_avg_bpm", 101.0)
            put("heart_rate_5m_avg_bpm", 98.0)
            put("heart_rate_1m_samples", 1)
            put("heart_rate_5m_samples", 5)
            put("hrv_available", false)
        }
        val withoutPrior = JSONObject(base.toString())
        val withPrior = JSONObject(base.toString()).apply {
            put("stress_score", 90)
            put("stress_confidence", 0.80)
            put("stress_at_ms", 70_000L)
        }

        putLatestFreshnessAndStressFields(withoutPrior, nowMs = 100_000L)
        putLatestFreshnessAndStressFields(withPrior, nowMs = 100_000L)

        assertTrue(withPrior.getBoolean("stress_score_blended_with_prior"))
        assertEquals(90, withPrior.getInt("stress_prior_score"))
        assertEquals("last_known_stress", withPrior.getString("stress_prior_source"))
        assertEquals(30_000L, withPrior.getLong("stress_prior_age_ms"))
        assertEquals(0, withPrior.getInt("stress_prior_age_min"))
        assertTrue(withPrior.getDouble("stress_prior_weight") in 0.20..0.43)
        assertTrue(withPrior.getBoolean("stress_prior_requires_fresh_physiology"))
        assertTrue(withPrior.getBoolean("stress_prior_contributes_to_physiology"))
        val currentScore = withoutPrior.getInt("stress_score")
        val blendedScore = withPrior.getInt("stress_score")
        assertTrue(blendedScore != currentScore)
        assertTrue(blendedScore in minOf(currentScore, 90)..maxOf(currentScore, 90))
        assertTrue(withPrior.getDouble("stress_confidence") <= withoutPrior.getDouble("stress_confidence"))
        assertTrue(
            withPrior.getJSONArray("stress_drivers")
                .toStringList()
                .contains("stress_prior_last_known_stress")
        )
    }

    @Test
    fun freshOffWristNoContactBlocksPreviousStressPrior() {
        val latest = JSONObject().apply {
            put("heart_rate_available", true)
            put("heart_rate_bpm", 104.0)
            put("heart_rate_at_ms", 99_000L)
            put("heart_rate_source", "health_services_measure")
            put("heart_rate_baseline_bpm", 70.0)
            put("heart_rate_baseline_samples", 12)
            put("heart_rate_1m_avg_bpm", 101.0)
            put("heart_rate_5m_avg_bpm", 98.0)
            put("heart_rate_1m_samples", 1)
            put("heart_rate_5m_samples", 5)
            put("heart_rate_rejected_at_ms", 99_500L)
            put("heart_rate_rejected_reason", "NO_SENSOR_CONTACT")
            put("stress_score", 90)
            put("stress_confidence", 0.80)
            put("stress_at_ms", 70_000L)
        }

        putLatestFreshnessAndStressFields(latest, nowMs = 100_000L)

        assertTrue(latest.getBoolean("stress_available"))
        assertFalse(latest.has("stress_score_blended_with_prior"))
        assertFalse(latest.has("stress_prior_score"))
        assertFalse(
            latest.getJSONArray("stress_drivers")
                .toStringList()
                .contains("stress_prior_last_known_stress")
        )
    }

    @Test
    fun sustainedHrvOnlyStressIsDisplayableAtMinimumHighQualityBoundaryInLatest() {
        val latest = JSONObject().apply {
            put("hrv_available", true)
                put("hrv_source", "sensor_type_heart_beat")
            put("hrv_rmssd_ms", 18.0)
            put("hrv_at_ms", 99_000L)
            put("hrv_quality", 0.85)
            put("hrv_baseline_rmssd_ms", 54.0)
            put("hrv_baseline_samples", 12)
            put("hrv_1m_avg_ms", 20.0)
            put("hrv_5m_avg_ms", 24.0)
            put("hrv_1m_samples", 2)
            put("hrv_5m_samples", 4)
        }

        putLatestFreshnessAndStressFields(latest, nowMs = 100_000L)

        assertTrue(latest.getBoolean("stress_available"))
        assertTrue(latest.getBoolean("stress_displayable"))
        assertEquals(emptyList<String>(), latest.getJSONArray("stress_display_blockers").toStringList())
        assertTrue(latest.getBoolean("stress_hrv_only_fallback"))
        assertTrue(latest.getDouble("stress_confidence") >= StressDisplayPolicy.MIN_DISPLAY_CONFIDENCE)
        assertTrue(latest.getJSONArray("stress_drivers").toStringList().contains("hrv_only_mature_sustained_signal"))
    }

    @Test
    fun emptyMeasureCapabilitySnapshotClearsStaleMeasureSupport() {
        val latest = JSONObject().apply {
            put("health_services_measure_data_types", JSONArray(listOf("HeartRate")))
            put("heart_rate_measure_supported", true)
            put("health_capabilities_error", "previous failure")
            put("android_sensor_capabilities_at_ms", 150_000L)
        }

        putCapabilitySnapshotLatestFields(
            latest,
            HealthCapabilitySnapshot(
                source = "health_services_measure",
                atMs = 200_000L,
                measureDataTypes = emptyList()
            )
        )

        assertEquals(200_000L, latest.getLong("health_capabilities_at_ms"))
        assertEquals(150_000L, latest.getLong("android_sensor_capabilities_at_ms"))
        assertEquals(0, latest.getJSONArray("health_services_measure_data_types").length())
        assertFalse(latest.getBoolean("heart_rate_measure_supported"))
        assertFalse(latest.has("health_capabilities_error"))
    }

    @Test
    fun passiveCapabilitySnapshotReplacesAllPassiveSupportFlags() {
        val latest = JSONObject().apply {
            put("health_services_passive_data_types", JSONArray(listOf("HeartRate", "DailySteps", "DailyCalories", "DailyDistance")))
            put("heart_rate_passive_supported", true)
            put("daily_steps_supported", true)
            put("daily_calories_supported", true)
            put("daily_distance_supported", true)
        }

        putCapabilitySnapshotLatestFields(
            latest,
            HealthCapabilitySnapshot(
                source = "health_services_passive",
                atMs = 200_000L,
                passiveDataTypes = listOf("Daily Steps")
            )
        )

        assertEquals(listOf("Daily Steps"), latest.getJSONArray("health_services_passive_data_types").toStringList())
        assertFalse(latest.getBoolean("heart_rate_passive_supported"))
        assertTrue(latest.getBoolean("daily_steps_supported"))
        assertFalse(latest.getBoolean("daily_calories_supported"))
        assertFalse(latest.getBoolean("daily_distance_supported"))
    }

    @Test
    fun capabilitySnapshotLatestFlagsAcceptSdkConstantNames() {
        val latest = JSONObject()

        putCapabilitySnapshotLatestFields(
            latest,
            HealthCapabilitySnapshot(
                source = "health_services_measure",
                atMs = 200_000L,
                measureDataTypes = listOf("HEART_RATE_BPM")
            )
        )
        putCapabilitySnapshotLatestFields(
            latest,
            HealthCapabilitySnapshot(
                source = "health_services_passive",
                atMs = 201_000L,
                passiveDataTypes = listOf("STEPS_DAILY", "CALORIES_DAILY", "DISTANCE_DAILY")
            )
        )

        assertEquals(listOf("HEART_RATE_BPM"), latest.getJSONArray("health_services_measure_data_types").toStringList())
        assertTrue(latest.getBoolean("heart_rate_measure_supported"))
        assertFalse(latest.getBoolean("heart_rate_passive_supported"))
        assertTrue(latest.getBoolean("daily_steps_supported"))
        assertTrue(latest.getBoolean("daily_calories_supported"))
        assertTrue(latest.getBoolean("daily_distance_supported"))
    }

    @Test
    fun capabilityErrorDoesNotClearPreviousSupportFlags() {
        val latest = JSONObject().apply {
            put("health_services_measure_data_types", JSONArray(listOf("HeartRate")))
            put("heart_rate_measure_supported", true)
        }

        putCapabilitySnapshotLatestFields(
            latest,
            HealthCapabilitySnapshot(
                source = "health_services_measure",
                atMs = 200_000L,
                error = "service unavailable"
            )
        )

        assertEquals(listOf("HeartRate"), latest.getJSONArray("health_services_measure_data_types").toStringList())
        assertTrue(latest.getBoolean("heart_rate_measure_supported"))
        assertEquals("service unavailable", latest.getString("health_capabilities_error"))
    }

    @Test
    fun sensorCapabilitySnapshotClearsStaleRawSensorNamesWhenAbsent() {
        val latest = JSONObject().apply {
            put("raw_heart_beat_sensor_available", true)
            put("raw_heart_beat_sensor_name", "Old raw beat")
            put("raw_heart_rate_sensor_available", true)
            put("raw_heart_rate_sensor_name", "Old optical HR")
            put("hrv_available", true)
                put("hrv_source", "sensor_type_heart_beat")
            put("hrv_rmssd_ms", 42.0)
            put("hrv_at_ms", 199_000L)
            put("hrv_quality", 0.92)
        }

        putCapabilitySnapshotLatestFields(
            latest,
            HealthCapabilitySnapshot(
                source = "android_sensor_manager",
                atMs = 200_000L,
                sensors = listOf(
                    HealthSensorCapability(
                        key = "heart_rate",
                        sensorType = 21,
                        name = "Current optical HR",
                        vendor = "Google",
                        version = 7
                    )
                )
            )
        )

        assertEquals(200_000L, latest.getLong("health_capabilities_at_ms"))
        assertEquals(200_000L, latest.getLong("android_sensor_capabilities_at_ms"))
        assertFalse(latest.getBoolean("raw_heart_beat_sensor_available"))
        assertFalse(latest.has("raw_heart_beat_sensor_name"))
        assertFalse(latest.getBoolean("hrv_available"))
        assertEquals(200_000L, latest.getLong("hrv_availability_at_ms"))
        assertEquals("android_sensor_manager", latest.getString("hrv_availability_source"))
        assertEquals("sensor unavailable", latest.getString("hrv_availability_reason"))
        assertFalse(latest.has("hrv_rmssd_ms"))
        assertFalse(latest.has("hrv_at_ms"))
        assertFalse(latest.has("hrv_quality"))
        assertEquals("unavailable", latest.getString("hrv_sample_quality"))
        assertTrue(latest.getBoolean("raw_heart_rate_sensor_available"))
        assertEquals("Current optical HR", latest.getString("raw_heart_rate_sensor_name"))
    }

    @Test
    fun appendSensorCapabilitySnapshotWritesExplicitHrvUnavailableLatest() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))

            store.appendCapabilitySnapshot(
                HealthCapabilitySnapshot(
                    source = "android_sensor_manager",
                    atMs = 100_000L,
                    sensors = listOf(
                        HealthSensorCapability(
                            key = "heart_rate",
                            sensorType = 21,
                            name = "Pixel optical HR",
                            vendor = "Google",
                            version = 7
                        )
                    )
                )
            )

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertFalse(latest.getBoolean("raw_heart_beat_sensor_available"))
            assertFalse(latest.getBoolean("hrv_available"))
            assertEquals(100_000L, latest.getLong("hrv_availability_at_ms"))
            assertEquals("android_sensor_manager", latest.getString("hrv_availability_source"))
            assertEquals("sensor unavailable", latest.getString("hrv_availability_reason"))
            assertEquals("HRV no raw beats", latest.getString("hrv_presentation_line"))
            assertEquals("sensor_unavailable", latest.getString("hrv_presentation_reason"))
            assertEquals(
                listOf(
                    "hrv_unavailable_reason=sensor_unavailable",
                    "hrv_availability_source=android_sensor_manager"
                ),
                latest.getJSONArray("stress_signal").toStringList()
            )
            assertEquals(100_000L, latest.getLong("stress_at_ms"))
            assertTrue(
                latest.getJSONArray("stress_drivers")
                    .toStringList()
                    .contains("hrv_unavailable_reason_sensor_unavailable")
            )
            assertTrue(
                latest.getJSONArray("stress_drivers")
                    .toStringList()
                    .contains("hrv_availability_source_android_sensor_manager")
            )

            val capability = healthEvents(root).single { it.optString("type") == "health_capabilities" }
            assertFalse(capability.getBoolean("raw_heart_beat_sensor_available"))
            assertFalse(capability.getBoolean("hrv_available"))
            assertEquals("android_sensor_manager", capability.getString("hrv_availability_source"))
            assertEquals("sensor unavailable", capability.getString("hrv_availability_reason"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun appendSamsungCapabilitySnapshotWritesTrackerSupportLatest() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))

            store.appendCapabilitySnapshot(
                HealthCapabilitySnapshot(
                    source = SAMSUNG_HEALTH_SENSOR_CAPABILITY_SOURCE,
                    atMs = 100_000L,
                    androidSdkInt = 36,
                    appTargetSdkInt = 33,
                    samsungTrackerTypes = listOf("HEART_RATE_CONTINUOUS", "EDA_CONTINUOUS"),
                    samsungStartedTrackerTypes = listOf("HEART_RATE_CONTINUOUS"),
                    samsungTrackerStartErrors = listOf("EDA_CONTINUOUS: permission missing"),
                    samsungSdkTrackerTypes = listOf("HEART_RATE_CONTINUOUS", "EDA_CONTINUOUS", "SPO2"),
                    samsungSdkValueKeys = listOf("HeartRateSet.HEART_RATE", "HeartRateSet.IBI_LIST", "SpO2Set.SPO2"),
                    samsungHeartRateContinuousValueKeys = listOf(
                        "HeartRateSet.HEART_RATE",
                        "HeartRateSet.HEART_RATE_STATUS",
                        "HeartRateSet.IBI_LIST",
                        "HeartRateSet.IBI_STATUS_LIST"
                    ),
                    samsungEdaContinuousValueKeys = listOf("EdaSet.SKIN_CONDUCTANCE", "EdaSet.STATUS"),
                    samsungCorePermissions = listOf(HealthPermissionPolicy.PERMISSION_BODY_SENSORS),
                    samsungAdvancedPermissions = listOf(HealthPermissionPolicy.PERMISSION_BODY_SENSORS),
                    samsungMissingAdvancedPermissions = listOf(HealthPermissionPolicy.PERMISSION_BODY_SENSORS),
                    samsungSdkAvailable = true,
                    samsungPlatformConnected = true
                )
            )

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertEquals(36, latest.getInt("android_sdk_int"))
            assertEquals(33, latest.getInt("app_target_sdk_int"))
            assertEquals(
                listOf("EDA_CONTINUOUS", "HEART_RATE_CONTINUOUS"),
                latest.getJSONArray("samsung_health_sensor_tracker_types").toStringList()
            )
            assertEquals(
                listOf(HealthPermissionPolicy.PERMISSION_BODY_SENSORS),
                latest.getJSONArray("samsung_health_sensor_core_permissions").toStringList()
            )
            assertEquals(
                listOf(HealthPermissionPolicy.PERMISSION_BODY_SENSORS),
                latest.getJSONArray("samsung_health_sensor_advanced_permissions").toStringList()
            )
            assertEquals(
                emptyList<String>(),
                latest.getJSONArray("samsung_health_sensor_missing_core_permissions").toStringList()
            )
            assertEquals(
                listOf(HealthPermissionPolicy.PERMISSION_BODY_SENSORS),
                latest.getJSONArray("samsung_health_sensor_missing_advanced_permissions").toStringList()
            )
            assertEquals(
                listOf("HEART_RATE_CONTINUOUS"),
                latest.getJSONArray("samsung_health_sensor_started_tracker_types").toStringList()
            )
            assertEquals(
                listOf("EDA_CONTINUOUS: permission missing"),
                latest.getJSONArray("samsung_health_sensor_tracker_start_errors").toStringList()
            )
            assertEquals(
                listOf("EDA_CONTINUOUS", "HEART_RATE_CONTINUOUS", "SPO2"),
                latest.getJSONArray("samsung_health_sensor_sdk_tracker_types").toStringList()
            )
            assertEquals(
                listOf("HeartRateSet.HEART_RATE", "HeartRateSet.IBI_LIST", "SpO2Set.SPO2"),
                latest.getJSONArray("samsung_health_sensor_sdk_value_keys").toStringList()
            )
            assertEquals(
                listOf(
                    "HeartRateSet.HEART_RATE",
                    "HeartRateSet.HEART_RATE_STATUS",
                    "HeartRateSet.IBI_LIST",
                    "HeartRateSet.IBI_STATUS_LIST"
                ),
                latest.getJSONArray("samsung_heart_rate_continuous_value_keys").toStringList()
            )
            assertEquals(
                listOf("EdaSet.SKIN_CONDUCTANCE", "EdaSet.STATUS"),
                latest.getJSONArray("samsung_eda_continuous_value_keys").toStringList()
            )
            assertTrue(latest.getBoolean("samsung_health_sensor_sdk_available"))
            assertTrue(latest.getBoolean("samsung_health_platform_connected"))
            assertTrue(latest.getBoolean("samsung_heart_rate_ibi_supported"))
            assertTrue(latest.getBoolean("samsung_heart_rate_tracker_started"))
            assertFalse(latest.getBoolean("samsung_ppg_continuous_supported"))
            assertTrue(latest.getBoolean("samsung_eda_continuous_supported"))
            assertFalse(latest.getBoolean("samsung_eda_tracker_started"))
            assertFalse(latest.getBoolean("samsung_mf_bia_on_demand_supported"))

            val capability = healthEvents(root).single { it.optString("type") == "health_capabilities" }
            assertEquals(33, capability.getInt("app_target_sdk_int"))
            assertTrue(capability.getBoolean("samsung_health_sensor_sdk_available"))
            assertEquals(
                listOf(HealthPermissionPolicy.PERMISSION_BODY_SENSORS),
                capability.getJSONArray("samsung_health_sensor_missing_advanced_permissions").toStringList()
            )
            assertTrue(capability.getBoolean("samsung_heart_rate_ibi_supported"))
            assertTrue(capability.getBoolean("samsung_heart_rate_tracker_started"))
            assertTrue(capability.getBoolean("samsung_eda_continuous_supported"))
            assertFalse(capability.getBoolean("samsung_eda_tracker_started"))
            assertTrue(
                capability.getJSONArray("samsung_health_sensor_sdk_value_keys")
                    .toStringList()
                    .contains("HeartRateSet.IBI_LIST")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun appendUnsupportedSamsungSnapshotClearsStaleSamsungSupportOnPixel() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))

            store.appendCapabilitySnapshot(
                HealthCapabilitySnapshot(
                    source = SAMSUNG_HEALTH_SENSOR_CAPABILITY_SOURCE,
                    atMs = 90_000L,
                    watchManufacturer = "samsung",
                    watchModel = "SM-R920",
                    samsungTrackerTypes = listOf("HEART_RATE_CONTINUOUS"),
                    samsungStartedTrackerTypes = listOf("HEART_RATE_CONTINUOUS"),
                    samsungSdkTrackerTypes = listOf("HEART_RATE_CONTINUOUS"),
                    samsungSdkValueKeys = listOf("HeartRateSet.IBI_LIST"),
                    samsungHeartRateContinuousValueKeys = listOf("HeartRateSet.IBI_LIST"),
                    samsungSdkAvailable = true,
                    samsungPlatformConnected = true
                )
            )
            store.appendCapabilitySnapshot(
                HealthCapabilitySnapshot(
                    source = SAMSUNG_HEALTH_SENSOR_CAPABILITY_SOURCE,
                    atMs = 100_000L,
                    watchManufacturer = "Google",
                    watchBrand = "google",
                    watchModel = "Pixel Watch 3",
                    watchDevice = "aurora",
                    androidSdkInt = 36,
                    appTargetSdkInt = 33,
                    samsungSdkAvailable = false,
                    samsungPlatformConnected = false,
                    error = "not_samsung_device"
                )
            )

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertEquals(100_000L, latest.getLong("health_capabilities_at_ms"))
            assertEquals("Google", latest.getString("watch_manufacturer"))
            assertEquals("Pixel Watch 3", latest.getString("watch_model"))
            assertFalse(latest.getBoolean("samsung_health_sensor_sdk_available"))
            assertFalse(latest.getBoolean("samsung_health_platform_connected"))
            assertEquals(0, latest.getJSONArray("samsung_health_sensor_tracker_types").length())
            assertEquals(0, latest.getJSONArray("samsung_health_sensor_started_tracker_types").length())
            assertEquals(0, latest.getJSONArray("samsung_health_sensor_sdk_tracker_types").length())
            assertEquals(0, latest.getJSONArray("samsung_health_sensor_sdk_value_keys").length())
            assertEquals(0, latest.getJSONArray("samsung_heart_rate_continuous_value_keys").length())
            assertFalse(latest.getBoolean("samsung_heart_rate_ibi_supported"))
            assertFalse(latest.getBoolean("samsung_heart_rate_tracker_started"))
            assertFalse(latest.has("samsung_health_connection_error_code"))
            assertFalse(latest.has("samsung_health_connection_error_name"))
            assertEquals("not_samsung_device", latest.getString("health_capabilities_error"))

            val parsed = HealthMetricsLatest.fromJson(latest)
            assertEquals(false, parsed.samsungHealthSensorSdkAvailable)
            assertEquals(false, parsed.samsungHealthPlatformConnected)
            assertEquals(emptyList<String>(), parsed.samsungHealthSensorTrackerTypes)
            assertEquals(emptyList<String>(), parsed.samsungHealthSensorStartedTrackerTypes)
            assertEquals(false, parsed.samsungHeartRateIbiSupported)
            assertEquals(false, parsed.samsungHeartRateTrackerStarted)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun samsungRuntimeTrackerErrorClearsCurrentSamsungVitalsButPreservesSupportedTrackerEvidence() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val sampleAtMs = System.currentTimeMillis() - 2_000L
            val runtimeError = "tracker_error_42; sample paused"

            store.appendHeartRate(
                bpm = 76.0,
                source = SAMSUNG_HEALTH_SENSOR_HEART_RATE_SOURCE,
                atMs = sampleAtMs
            )
            store.appendHrvRmssd(
                rmssdMs = 42.0,
                rrCount = 42,
                source = SAMSUNG_HEALTH_SENSOR_HRV_SOURCE,
                atMs = sampleAtMs,
                rawRrCount = 44,
                rejectedRrCount = 2,
                lowConfidenceRrCount = 0,
                windowMs = 45_000.0,
                windowStartMs = sampleAtMs - 45_000L,
                windowEndMs = sampleAtMs,
                meanHeartRateBpm = 76.0,
                quality = 0.92
            )

            val beforeError = JSONObject(File(root, "status/health_latest.json").readText())
            assertEquals(SAMSUNG_HEALTH_SENSOR_HEART_RATE_SOURCE, beforeError.getString("heart_rate_source"))
            assertEquals(SAMSUNG_HEALTH_SENSOR_HRV_SOURCE, beforeError.getString("hrv_source"))
            assertEquals("accepted", beforeError.getString("heart_rate_sample_quality"))
            assertEquals("accepted", beforeError.getString("hrv_sample_quality"))

            store.appendAvailability(
                metric = "heart_rate",
                available = false,
                source = SAMSUNG_HEALTH_SENSOR_HEART_RATE_SOURCE,
                reason = runtimeError
            )
            store.appendAvailability(
                metric = "hrv_rmssd",
                available = false,
                source = SAMSUNG_HEALTH_SENSOR_HRV_SOURCE,
                reason = runtimeError
            )
            store.appendCapabilitySnapshot(
                HealthCapabilitySnapshot(
                    source = SAMSUNG_HEALTH_SENSOR_CAPABILITY_SOURCE,
                    atMs = sampleAtMs + 1_000L,
                    samsungTrackerTypes = listOf("HEART_RATE_CONTINUOUS"),
                    samsungStartedTrackerTypes = emptyList(),
                    samsungTrackerStartErrors = listOf("HEART_RATE_CONTINUOUS: $runtimeError"),
                    samsungSdkAvailable = true,
                    samsungPlatformConnected = true,
                    error = "HEART_RATE_CONTINUOUS: $runtimeError"
                )
            )

            val latestJson = JSONObject(File(root, "status/health_latest.json").readText())
            assertFalse(latestJson.getBoolean("heart_rate_available"))
            assertFalse(latestJson.has("heart_rate_bpm"))
            assertFalse(latestJson.has("heart_rate_at_ms"))
            assertFalse(latestJson.has("heart_rate_source"))
            assertEquals("unavailable", latestJson.getString("heart_rate_sample_quality"))
            assertEquals(
                SAMSUNG_HEALTH_SENSOR_HEART_RATE_SOURCE,
                latestJson.getString("heart_rate_availability_source")
            )
            assertEquals(runtimeError, latestJson.getString("heart_rate_availability_reason"))
            assertFalse(latestJson.getBoolean("hrv_available"))
            assertFalse(latestJson.has("hrv_rmssd_ms"))
            assertFalse(latestJson.has("hrv_at_ms"))
            assertFalse(latestJson.has("hrv_source"))
            assertEquals(
                SAMSUNG_HEALTH_SENSOR_HRV_SOURCE,
                latestJson.getString("hrv_availability_source")
            )
            assertEquals(runtimeError, latestJson.getString("hrv_availability_reason"))
            assertEquals(
                listOf("HEART_RATE_CONTINUOUS"),
                latestJson.getJSONArray("samsung_health_sensor_tracker_types").toStringList()
            )
            assertEquals(0, latestJson.getJSONArray("samsung_health_sensor_started_tracker_types").length())
            assertEquals(
                listOf("HEART_RATE_CONTINUOUS: $runtimeError"),
                latestJson.getJSONArray("samsung_health_sensor_tracker_start_errors").toStringList()
            )
            assertTrue(latestJson.getBoolean("samsung_heart_rate_ibi_supported"))
            assertFalse(latestJson.getBoolean("samsung_heart_rate_tracker_started"))

            val latest = HealthMetricsLatest.fromJson(latestJson)
            assertFalse(latest.heartRateAvailable)
            assertNull(latest.heartRateBpm)
            assertFalse(latest.hrvAvailable)
            assertNull(latest.hrvRmssdMs)
            assertEquals(true, latest.samsungHeartRateIbiSupported)
            assertEquals(false, latest.samsungHeartRateTrackerStarted)
            assertEquals(
                listOf("HEART_RATE_CONTINUOUS: $runtimeError"),
                latest.samsungHealthSensorTrackerStartErrors
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun samsungHeartRateAvailabilityFailureDoesNotEraseFreshHealthServicesHeartRate() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val sampleAtMs = System.currentTimeMillis() - 2_000L

            store.appendHeartRate(
                bpm = 72.0,
                source = "health_services_measure",
                atMs = sampleAtMs
            )
            store.appendAvailability(
                metric = "heart_rate",
                available = false,
                source = SAMSUNG_HEALTH_SENSOR_HEART_RATE_SOURCE,
                reason = "tracker_error_42"
            )

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertTrue(latest.getBoolean("heart_rate_available"))
            assertEquals(72.0, latest.getDouble("heart_rate_bpm"), 0.001)
            assertEquals(sampleAtMs, latest.getLong("heart_rate_at_ms"))
            assertEquals("health_services_measure", latest.getString("heart_rate_source"))
            assertEquals("accepted", latest.getString("heart_rate_sample_quality"))
            assertEquals(
                SAMSUNG_HEALTH_SENSOR_HEART_RATE_SOURCE,
                latest.getString("heart_rate_availability_source")
            )
            assertEquals("tracker_error_42", latest.getString("heart_rate_availability_reason"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun batteryProfileDisabledPortableHeartRatePathsDoNotOwnPrimaryAvailability() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val sampleAtMs = System.currentTimeMillis() - 2_000L
            val batteryPolicyReason = "disabled by 16h battery policy"

            store.appendAvailability(
                metric = "heart_rate",
                available = false,
                source = "health_services_measure",
                reason = batteryPolicyReason,
                atMs = sampleAtMs - 1_000L
            )

            val policyOnlyLatest = JSONObject(File(root, "status/health_latest.json").readText())
            assertFalse(policyOnlyLatest.optBoolean("heart_rate_available", false))
            assertFalse(policyOnlyLatest.has("heart_rate_availability_source"))
            assertEquals(false, policyOnlyLatest.getBoolean("heart_rate_measure_available"))
            assertEquals(
                "health_services_measure",
                policyOnlyLatest.getString("heart_rate_measure_availability_source")
            )
            assertEquals(batteryPolicyReason, policyOnlyLatest.getString("heart_rate_measure_availability_reason"))

            store.appendHeartRate(
                bpm = 78.0,
                source = SAMSUNG_HEALTH_SENSOR_HEART_RATE_SOURCE,
                atMs = sampleAtMs
            )
            store.appendAvailability(
                metric = "heart_rate",
                available = false,
                source = "health_services_measure",
                reason = batteryPolicyReason,
                atMs = sampleAtMs + 1_000L
            )
            store.appendAvailability(
                metric = "heart_rate",
                available = false,
                source = "sensor_type_heart_rate",
                reason = batteryPolicyReason,
                atMs = sampleAtMs + 2_000L
            )
            store.appendAvailability(
                metric = "heart_rate",
                available = false,
                source = RecorderBatteryLifePolicy.CHARGING_NON_MIC_SENSOR_POLICY_SOURCE,
                reason = RecorderBatteryLifePolicy.CHARGING_NON_MIC_SENSOR_SUPPRESSION_REASON,
                atMs = sampleAtMs + 3_000L
            )

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertTrue(latest.getBoolean("heart_rate_available"))
            assertEquals(78.0, latest.getDouble("heart_rate_bpm"), 0.001)
            assertEquals(SAMSUNG_HEALTH_SENSOR_HEART_RATE_SOURCE, latest.getString("heart_rate_source"))
            assertEquals("accepted", latest.getString("heart_rate_sample_quality"))
            assertEquals(SAMSUNG_HEALTH_SENSOR_HEART_RATE_SOURCE, latest.getString("heart_rate_availability_source"))
            assertEquals("sample accepted", latest.getString("heart_rate_availability_reason"))
            assertEquals(
                "health_services_measure",
                latest.getString("heart_rate_measure_availability_source")
            )
            assertEquals(
                "sensor_type_heart_rate",
                latest.getString("raw_heart_rate_fallback_availability_source")
            )

            val availabilityEvents = healthEvents(root).filter { it.optString("type") == "availability" }
            assertEquals(2, availabilityEvents.count { it.optString("reason") == batteryPolicyReason })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun batteryProfileDisabledRawHeartbeatHrvDoesNotClearSamsungHrv() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val sampleAtMs = System.currentTimeMillis() - 2_000L
            val batteryPolicyReason = "disabled by 16h battery policy"

            store.appendHrvRmssd(
                rmssdMs = 46.0,
                rrCount = 42,
                source = SAMSUNG_HEALTH_SENSOR_HRV_SOURCE,
                atMs = sampleAtMs,
                rawRrCount = 44,
                rejectedRrCount = 2,
                lowConfidenceRrCount = 0,
                windowMs = 45_000.0,
                windowStartMs = sampleAtMs - 45_000L,
                windowEndMs = sampleAtMs,
                meanHeartRateBpm = 78.0,
                quality = 0.92
            )
            store.appendAvailability(
                metric = "hrv_rmssd",
                available = false,
                source = "sensor_type_heart_beat",
                reason = batteryPolicyReason,
                atMs = sampleAtMs + 1_000L
            )
            store.appendAvailability(
                metric = "hrv_rmssd",
                available = false,
                source = RecorderBatteryLifePolicy.CHARGING_NON_MIC_SENSOR_POLICY_SOURCE,
                reason = RecorderBatteryLifePolicy.CHARGING_NON_MIC_SENSOR_SUPPRESSION_REASON,
                atMs = sampleAtMs + 2_000L
            )

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertTrue(latest.getBoolean("hrv_available"))
            assertEquals(46.0, latest.getDouble("hrv_rmssd_ms"), 0.001)
            assertEquals(SAMSUNG_HEALTH_SENSOR_HRV_SOURCE, latest.getString("hrv_source"))
            assertEquals("accepted", latest.getString("hrv_sample_quality"))
            assertEquals(SAMSUNG_HEALTH_SENSOR_HRV_SOURCE, latest.getString("hrv_availability_source"))
            assertEquals("sample accepted", latest.getString("hrv_availability_reason"))
            assertEquals(false, latest.getBoolean("raw_heartbeat_hrv_available"))
            assertEquals(
                "sensor_type_heart_beat",
                latest.getString("raw_heartbeat_hrv_availability_source")
            )
            assertEquals(batteryPolicyReason, latest.getString("raw_heartbeat_hrv_availability_reason"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun androidSensorCapabilityWithoutRawHeartbeatDoesNotClearSamsungHrv() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val sampleAtMs = System.currentTimeMillis() - 2_000L

            store.appendHrvRmssd(
                rmssdMs = 51.0,
                rrCount = 42,
                source = SAMSUNG_HEALTH_SENSOR_HRV_SOURCE,
                atMs = sampleAtMs,
                rawRrCount = 44,
                rejectedRrCount = 2,
                lowConfidenceRrCount = 0,
                windowMs = 45_000.0,
                windowStartMs = sampleAtMs - 45_000L,
                windowEndMs = sampleAtMs,
                meanHeartRateBpm = 76.0,
                quality = 0.92
            )
            store.appendCapabilitySnapshot(
                HealthCapabilitySnapshot(
                    source = "android_sensor_manager",
                    atMs = sampleAtMs + 1_000L,
                    sensors = listOf(
                        HealthSensorCapability(
                            key = "heart_rate",
                            sensorType = 21,
                            name = "Optical HR",
                            vendor = "Samsung",
                            version = 7
                        )
                    )
                )
            )

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertFalse(latest.getBoolean("raw_heart_beat_sensor_available"))
            assertTrue(latest.getBoolean("hrv_available"))
            assertEquals(51.0, latest.getDouble("hrv_rmssd_ms"), 0.001)
            assertEquals(SAMSUNG_HEALTH_SENSOR_HRV_SOURCE, latest.getString("hrv_source"))
            assertEquals(SAMSUNG_HEALTH_SENSOR_HRV_SOURCE, latest.getString("hrv_availability_source"))
            assertEquals("sample accepted", latest.getString("hrv_availability_reason"))
            assertEquals("accepted", latest.getString("hrv_sample_quality"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun recordPresentationDecisionsWriteStructuredStrainFieldsToLatestAndClearThem() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val nowMs = 100_000L
            val status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 84
                ),
                healthUploadFields = StatusHealthUploadFields(
                    healthUploadStatus = "OK 1 batch"
                ),
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 96.0,
                    heartRateAtMs = 99_250L,
                    heartRateSource = "health_services_measure",
                    heartRateAvg1mBpm = 94.0,
                    heartRateAvg5mBpm = 68.0,
                    heartRateSamples1m = 3,
                    heartRateSamples5m = 5
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvRmssdMs = 42.0,
                    hrvAtMs = 99_000L,
                    hrvSource = "sensor_type_heart_beat",
                    hrvQuality = 0.90,
                    hrvAvg5mMs = 84.0,
                    hrvSamples5m = 5
                )
            )
            val state = DynamicFaceRules.select(status, nowMs)
            val presentation = WatchFaceStatusPresentation.selectForExecutorCandidate(
                status = status,
                payload = AgentFacePayload.EMPTY,
                nowMs = nowMs,
                dynamicCandidate = state
            )

            assertEquals("hr_hrv_strain", state!!.mode)
            assertEquals("hr_hrv_strain", presentation.mode)

            store.recordDynamicFaceDecision(
                state = state,
                status = status,
                payload = AgentFacePayload.EMPTY,
                triggerEvent = "health-latest-updated",
                atMs = nowMs,
                force = true,
                presentation = presentation
            )
            store.recordComplicationInsight(
                presentation = presentation,
                status = status,
                payload = AgentFacePayload.EMPTY,
                triggerEvent = "health-refresh",
                atMs = nowMs,
                force = true
            )

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertEquals("hr_hrv_strain", latest.getString("dynamic_face_mode"))
            assertEquals(250L, latest.getLong("dynamic_face_hr_hrv_signal_skew_ms"))
            assertTrue(latest.getBoolean("dynamic_face_hr_hrv_signal_aligned"))
            assertEquals(45_000L, latest.getLong("dynamic_face_hr_hrv_signal_max_skew_ms"))
            assertTrue(latest.getBoolean("dynamic_face_hr_hrv_baseline_warmup"))
            assertFalse(latest.getBoolean("dynamic_face_heart_rate_baseline_mature"))
            assertEquals(0, latest.getInt("dynamic_face_heart_rate_baseline_samples"))
            assertFalse(latest.getBoolean("dynamic_face_hrv_baseline_mature"))
            assertEquals(0, latest.getInt("dynamic_face_hrv_baseline_samples"))
            assertEquals("hr_hrv_strain", latest.getString("complication_mode"))
            assertEquals(250L, latest.getLong("complication_hr_hrv_signal_skew_ms"))
            assertTrue(latest.getBoolean("complication_hr_hrv_signal_aligned"))
            assertEquals(45_000L, latest.getLong("complication_hr_hrv_signal_max_skew_ms"))
            assertTrue(latest.getBoolean("complication_hr_hrv_baseline_warmup"))
            assertFalse(latest.getBoolean("complication_heart_rate_baseline_mature"))
            assertEquals(0, latest.getInt("complication_heart_rate_baseline_samples"))
            assertFalse(latest.getBoolean("complication_hrv_baseline_mature"))
            assertEquals(0, latest.getInt("complication_hrv_baseline_samples"))

            val normalPresentation = ClawHarkPresentation(
                mode = "normal",
                title = "ClawHark",
                shortText = "REC",
                detailText = "REC",
                rangeValue = 0f,
                warning = false
            )
            store.recordDynamicFaceDecision(
                state = null,
                status = status,
                payload = AgentFacePayload.EMPTY,
                triggerEvent = "health-latest-updated",
                atMs = nowMs + 1_000L,
                force = true
            )
            store.recordComplicationInsight(
                presentation = normalPresentation,
                status = status,
                payload = AgentFacePayload.EMPTY,
                triggerEvent = "health-refresh",
                atMs = nowMs + 1_000L,
                force = true
            )

            val cleared = JSONObject(File(root, "status/health_latest.json").readText())
            assertEquals("normal", cleared.getString("dynamic_face_mode"))
            assertFalse(cleared.has("dynamic_face_hr_hrv_signal_skew_ms"))
            assertFalse(cleared.has("dynamic_face_hr_hrv_signal_aligned"))
            assertFalse(cleared.has("dynamic_face_hr_hrv_signal_max_skew_ms"))
            assertFalse(cleared.has("dynamic_face_hr_hrv_baseline_warmup"))
            assertFalse(cleared.has("dynamic_face_heart_rate_baseline_mature"))
            assertFalse(cleared.has("dynamic_face_heart_rate_baseline_samples"))
            assertFalse(cleared.has("dynamic_face_hrv_baseline_mature"))
            assertFalse(cleared.has("dynamic_face_hrv_baseline_samples"))
            assertEquals("normal", cleared.getString("complication_mode"))
            assertFalse(cleared.has("complication_hr_hrv_signal_skew_ms"))
            assertFalse(cleared.has("complication_hr_hrv_signal_aligned"))
            assertFalse(cleared.has("complication_hr_hrv_signal_max_skew_ms"))
            assertFalse(cleared.has("complication_hr_hrv_baseline_warmup"))
            assertFalse(cleared.has("complication_heart_rate_baseline_mature"))
            assertFalse(cleared.has("complication_heart_rate_baseline_samples"))
            assertFalse(cleared.has("complication_hrv_baseline_mature"))
            assertFalse(cleared.has("complication_hrv_baseline_samples"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun recordComplicationInsightPreservesAgentPrioritySelectionAuditInLatest() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val nowMs = 100_000L
            val status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                micFields = StatusMicFields(
                    recorderServiceRecording = true,
                    audioRecordRecordingState = 3,
                    audioRecordActive = true,
                    micHardwareActive = true,
                    micSessionPresent = true,
                    micSessionActive = true
                )
            )
            val payload = AgentFacePayload(
                headline = "Leave soon",
                message = "Rain starts near departure.",
                updatedAtMs = 95_000L,
                dynamicContext = AgentFaceDynamicContext(
                    mode = "weather",
                    largeText = "RAIN",
                    priority = 90,
                    priorityReason = "Rain overlaps commute",
                    feedbackKey = "weather-commute-2026-05-22",
                    watchFaceLines = listOf(
                        "RAIN",
                        "Rain near departure",
                        "Take umbrella",
                        "Leave 07:40"
                    )
                )
            )
            val decision = WatchFaceDecisionSelector.select(status, payload, nowMs)

            assertEquals("agent_weather", decision.dynamicCandidate!!.mode)
            assertEquals("agent_weather", decision.selectedDynamicFace!!.mode)

            store.recordDynamicFaceDecision(
                state = decision.dynamicCandidate,
                status = status,
                payload = payload,
                triggerEvent = "agent-face-sync",
                atMs = nowMs,
                force = true,
                presentation = decision.presentation
            )
            store.recordComplicationInsight(
                presentation = decision.presentation,
                status = status,
                payload = payload,
                triggerEvent = "agent-face-sync",
                atMs = nowMs,
                force = true,
                candidateDynamicState = decision.dynamicCandidate,
                selectedDynamicState = decision.selectedDynamicFace
            )

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertEquals("agent_weather", latest.getString("dynamic_face_mode"))
            assertEquals("agent_weather", latest.getString("complication_mode"))
            assertEquals("weather", latest.getString("agent_face_dynamic_context_mode"))
            assertTrue(latest.getBoolean("agent_face_dynamic_context_active"))
            assertTrue(latest.getBoolean("agent_face_dynamic_context_candidate"))
            assertTrue(latest.getBoolean("agent_face_dynamic_context_selected"))
            assertEquals("selected", latest.getString("agent_face_dynamic_context_selection_reason"))
            assertEquals("weather-commute-2026-05-22", latest.getString("agent_face_dynamic_context_feedback_key"))
            assertEquals(1, latest.getInt("agent_face_priority_feedback_schema_version"))
            assertEquals(1, latest.getInt("watchface_decision_trace_schema_version"))
            assertEquals("complication_latest", latest.getString("watchface_decision_trace_surface"))
            assertEquals("Agent", latest.getString("watchface_decision_trace_owner"))
            assertEquals("ExecuteAgent", latest.getString("watchface_decision_trace_outcome"))
            assertEquals("agent_primary_decision", latest.getString("watchface_decision_trace_why"))
            assertTrue(latest.getBoolean("watchface_decision_trace_agent_is_authority"))
            assertTrue(latest.getBoolean("watchface_decision_trace_agent_present"))
            assertFalse(latest.getBoolean("watchface_decision_trace_local_overlay_present"))
            val latestFeedbackEvents = latest.getJSONArray("agent_face_priority_feedback_events")
            assertEquals(1, latestFeedbackEvents.length())
            assertEquals(
                "weather-commute-2026-05-22",
                latestFeedbackEvents.getJSONObject(0).getString("feedback_key")
            )

            val events = healthEvents(root)
            val dynamicEvent = events.single { it.optString("type") == "dynamic_face" }
            val complicationEvent = events.single { it.optString("type") == "complication_insight" }
            val dynamicFeedbackEvent = dynamicEvent
                .getJSONArray("agent_face_priority_feedback_events")
                .getJSONObject(0)
            val complicationFeedbackEvent = complicationEvent
                .getJSONArray("agent_face_priority_feedback_events")
                .getJSONObject(0)
            assertEquals("dynamic_context", dynamicFeedbackEvent.getString("target"))
            assertEquals("weather-commute-2026-05-22", dynamicFeedbackEvent.getString("feedback_key"))
            assertEquals("selected", dynamicFeedbackEvent.getString("outcome"))
            assertEquals("dynamic_context", complicationFeedbackEvent.getString("target"))
            assertEquals("weather-commute-2026-05-22", complicationFeedbackEvent.getString("feedback_key"))
            assertEquals("selected", complicationFeedbackEvent.getString("outcome"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun recordComplicationInsightEmitsAgentUpdateBundleForWffOnlyDecisionPath() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val nowMs = 100_000L
            val status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                micFields = StatusMicFields(
                    recorderServiceRecording = true,
                    audioRecordRecordingState = 3,
                    audioRecordActive = true,
                    micHardwareActive = true,
                    micSessionPresent = true,
                    micSessionActive = true
                )
            )
            val payload = AgentFacePayload(
                headline = "Focus",
                message = "Review Agent plan.",
                updatedAtMs = 95_000L,
                dynamicContext = AgentFaceDynamicContext(
                    mode = "focus",
                    largeText = "FOCUS",
                    priority = 90,
                    feedbackKey = "focus-feedback",
                    watchFaceLines = listOf("FOCUS", "Review plan", "Send feedback")
                ),
                standingDirectives = listOf(
                    AgentStandingDirective(
                        name = "drive_control_plane_integrity",
                        objective = "Keep Drive decisions learnable.",
                        requiredSignals = listOf("payload_fingerprint_verified", "watchface_decision_trace"),
                        feedbackKey = "directive-drive-control-plane-integrity"
                    )
                )
            )
            val decision = WatchFaceDecisionSelector.select(status, payload, nowMs)

            store.recordComplicationInsight(
                presentation = decision.presentation,
                status = status,
                payload = payload,
                triggerEvent = "wff-complication-refresh",
                atMs = nowMs,
                force = true,
                candidateDynamicState = decision.dynamicCandidate,
                selectedDynamicState = decision.selectedDynamicFace,
                competingDynamicState = decision.competingDynamicCandidate
            )

            val events = healthEvents(root)
            assertFalse(events.any { it.optString("type") == "dynamic_face" })
            val bundle = events.single { it.optString("type") == "agent_update_bundle" }
            val overlayAudit = events.single { it.optString("type") == "agent_overlay_audit" }
            val complication = events.single { it.optString("type") == "complication_insight" }
            assertEquals("wff-complication-refresh", bundle.getString("trigger_event"))
            assertEquals("watch_executor_feedback", bundle.getString("agent_update_bundle_role"))
            assertEquals("agent", bundle.getString("agent_update_bundle_target"))
            assertEquals("Agent", bundle.getString("agent_decision_authority"))
            assertTrue(bundle.getBoolean("agent_is_decision_authority"))
            assertEquals("focus-feedback", bundle.getString("agent_update_bundle_feedback_key"))
            assertTrue(
                bundle.getJSONArray("agent_update_bundle_standing_directive_required_signals")
                    .toStringList()
                    .contains("watchface_decision_trace")
            )
            assertEquals(1, bundle.getInt("watchface_decision_trace_schema_version"))
            assertEquals("agent_update_bundle", bundle.getString("watchface_decision_trace_surface"))
            assertEquals("Agent", bundle.getString("watchface_decision_trace_decision_authority"))
            assertEquals("ExecuteAgent", bundle.getString("watchface_decision_trace_outcome"))
            assertTrue(bundle.getBoolean("watchface_decision_trace_agent_is_authority"))
            assertTrue(bundle.getBoolean("watchface_decision_trace_agent_present"))
            assertTrue(bundle.getInt("watchface_decision_trace_visible_line_count") >= AgentFaceVisibleLines.MIN_LINES)
            assertFalse(overlayAudit.getBoolean("agent_overlay_required"))
            assertEquals("ExecuteAgent", overlayAudit.getString("agent_overlay_outcome"))
            assertEquals("DirectAgentExecutor", overlayAudit.getString("agent_overlay_executor_role"))
            assertEquals("agent_overlay_audit", overlayAudit.getString("watchface_decision_trace_surface"))
            assertEquals("ExecuteAgent", overlayAudit.getString("watchface_decision_trace_outcome"))
            assertTrue(overlayAudit.getBoolean("watchface_decision_trace_agent_is_authority"))
            assertEquals("agent_focus", complication.getString("complication_mode"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun agentComplicationFeedbackThrottleSurvivesMultipleStoreInstances() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val context = TestContext(root)
            val firstStore = HealthMetricsStore(context)
            val secondStore = HealthMetricsStore(context)
            val status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                micFields = StatusMicFields(
                    recorderServiceRecording = true,
                    audioRecordRecordingState = 3,
                    audioRecordActive = true,
                    micHardwareActive = true,
                    micSessionPresent = true,
                    micSessionActive = true
                )
            )
            val payload = AgentFacePayload(
                headline = "Focus",
                message = "Review Agent plan.",
                updatedAtMs = 95_000L,
                dynamicContext = AgentFaceDynamicContext(
                    mode = "focus",
                    largeText = "FOCUS",
                    priority = 90,
                    feedbackKey = "focus-feedback",
                    watchFaceLines = listOf("FOCUS", "Review plan", "Send feedback")
                ),
                standingDirectives = listOf(
                    AgentStandingDirective(
                        name = "drive_control_plane_integrity",
                        objective = "Keep Drive decisions learnable.",
                        requiredSignals = listOf("payload_fingerprint_verified", "watchface_decision_trace"),
                        feedbackKey = "directive-drive-control-plane-integrity"
                    )
                )
            )
            val decision = WatchFaceDecisionSelector.select(status, payload, 100_000L)

            firstStore.recordComplicationInsight(
                presentation = decision.presentation,
                status = status,
                payload = payload,
                triggerEvent = "wff-complication-refresh",
                atMs = 100_000L,
                force = true,
                candidateDynamicState = decision.dynamicCandidate,
                selectedDynamicState = decision.selectedDynamicFace,
                competingDynamicState = decision.competingDynamicCandidate
            )
            secondStore.recordComplicationInsight(
                presentation = decision.presentation,
                status = status,
                payload = payload,
                triggerEvent = "wff-complication-refresh",
                atMs = 103_000L,
                force = true,
                candidateDynamicState = decision.dynamicCandidate,
                selectedDynamicState = decision.selectedDynamicFace,
                competingDynamicState = decision.competingDynamicCandidate
            )

            val events = healthEvents(root)
            assertEquals(1, events.count { it.optString("type") == "agent_update_bundle" })
            assertEquals(1, events.count { it.optString("type") == "agent_overlay_audit" })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun recordComplicationInsightEmitsOverlayAuditForWffOnlyLocalOverlay() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val nowMs = 100_000L
            val status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                micFields = StatusMicFields(
                    recorderServiceRecording = true,
                    audioRecordRecordingState = 3,
                    audioRecordActive = true,
                    micHardwareActive = true,
                    micSessionPresent = true,
                    micSessionActive = true
                ),
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 128.0,
                    heartRateAtMs = 99_000L,
                    heartRateSampleQuality = "accepted"
                ),
                movementFields = StatusMovementFields(
                    activityState = "USER_ACTIVITY_BIKING",
                    activityAtMs = 99_000L
                )
            )
            val payload = AgentFacePayload(
                headline = "Focus",
                message = "Do the next task",
                updatedAtMs = 95_000L,
                dynamicContext = AgentFaceDynamicContext(
                    mode = "focus",
                    largeText = "FOCUS",
                    priority = 80,
                    feedbackKey = "focus-while-cycling",
                    watchFaceLines = listOf("Focus", "Do task", "Then stop")
                )
            )
            val decision = WatchFaceDecisionSelector.select(status, payload, nowMs)

            assertEquals(AgentExecutionOutcome.ApplyLocalOverlay, decision.agentExecutionDecision!!.outcome)
            store.recordComplicationInsight(
                presentation = decision.presentation,
                status = status,
                payload = payload,
                triggerEvent = "wff-complication-refresh",
                atMs = nowMs,
                force = true,
                candidateDynamicState = decision.dynamicCandidate,
                selectedDynamicState = decision.selectedDynamicFace,
                competingDynamicState = decision.competingDynamicCandidate
            )

            val events = healthEvents(root)
            assertFalse(events.any { it.optString("type") == "dynamic_face" })
            assertEquals(1, events.count { it.optString("type") == "complication_insight" })
            assertEquals(1, events.count { it.optString("type") == "agent_update_bundle" })
            val overlayAudit = events.single { it.optString("type") == "agent_overlay_audit" }
            assertEquals("wff-complication-refresh", overlayAudit.getString("trigger_event"))
            assertTrue(overlayAudit.getBoolean("agent_overlay_required"))
            assertTrue(overlayAudit.getBoolean("agent_overlay_jit_overlay"))
            assertEquals("ApplyLocalOverlay", overlayAudit.getString("agent_overlay_outcome"))
            assertEquals(CyclingHeartRateZonePolicy.MODE, overlayAudit.getString("agent_overlay_local_mode"))
            assertEquals("agent_focus", overlayAudit.getString("agent_overlay_agent_mode"))
            assertEquals("agent_overlay_audit", overlayAudit.getString("watchface_decision_trace_surface"))
            assertEquals("ApplyLocalOverlay", overlayAudit.getString("watchface_decision_trace_outcome"))
            assertTrue(overlayAudit.getBoolean("watchface_decision_trace_agent_is_authority"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun recordDynamicFaceDecisionWritesOverlayAuditWhenWatchOverridesAgent() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val nowMs = 100_000L
            val status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                micFields = StatusMicFields(
                    recorderServiceRecording = true,
                    audioRecordRecordingState = 3,
                    audioRecordActive = true,
                    micHardwareActive = true,
                    micSessionPresent = true,
                    micSessionActive = true
                ),
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 128.0,
                    heartRateAtMs = 99_000L,
                    heartRateSampleQuality = "accepted"
                ),
                movementFields = StatusMovementFields(
                    activityState = "USER_ACTIVITY_BIKING",
                    activityAtMs = 99_000L
                )
            )
            val payload = AgentFacePayload(
                headline = "Focus",
                message = "Do the next task",
                updatedAtMs = 95_000L,
                dynamicContext = AgentFaceDynamicContext(
                    mode = "focus",
                    largeText = "FOCUS",
                    priority = 80,
                    feedbackKey = "focus-while-cycling",
                    watchFaceLines = listOf("Focus", "Do task", "Then stop")
                )
            )
            val decision = WatchFaceDecisionSelector.select(status, payload, nowMs)

            assertEquals(CyclingHeartRateZonePolicy.MODE, decision.dynamicCandidate!!.mode)
            assertEquals(AgentExecutionOutcome.ApplyLocalOverlay, decision.agentExecutionDecision!!.outcome)

            store.recordDynamicFaceDecision(
                state = decision.dynamicCandidate,
                status = status,
                payload = payload,
                triggerEvent = "health-latest-updated",
                atMs = nowMs,
                force = true,
                presentation = decision.presentation,
                competingDynamicState = decision.competingDynamicCandidate,
                agentExecutionDecision = decision.agentExecutionDecision
            )

            val events = healthEvents(root)
            assertEquals(1, events.count { it.optString("type") == "dynamic_face" })
            val overlayAudit = events.single { it.optString("type") == "agent_overlay_audit" }
            assertTrue(overlayAudit.getBoolean("agent_overlay_required"))
            assertTrue(overlayAudit.getBoolean("agent_overlay_jit_overlay"))
            assertEquals("Agent", overlayAudit.getString("agent_overlay_decision_authority"))
            assertEquals("ApplyLocalOverlay", overlayAudit.getString("agent_overlay_outcome"))
            assertEquals(CyclingHeartRateZonePolicy.MODE, overlayAudit.getString("agent_overlay_local_mode"))
            assertEquals("agent_focus", overlayAudit.getString("agent_overlay_agent_mode"))
            assertEquals("JustInTimeOverlay", overlayAudit.getString("watch_executor_role"))
            assertEquals(1, overlayAudit.getInt("watchface_decision_trace_schema_version"))
            assertEquals(
                "agent_overlay_audit",
                overlayAudit.getString("watchface_decision_trace_surface")
            )
            assertEquals("WatchOverlay", overlayAudit.getString("watchface_decision_trace_owner"))
            assertEquals(
                "watch_just_in_time_overlay:live_cycling_zone_overlay",
                overlayAudit.getString("watchface_decision_trace_why")
            )
            assertTrue(overlayAudit.getBoolean("watchface_decision_trace_agent_is_authority"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun recordDynamicAndComplicationEventsDoNotChurnWhenOnlyAgentPriorityAgeChanges() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val status = ClawHarkStatus(recording = true, pendingChunks = 0)
            val payload = AgentFacePayload(
                headline = "Rain soon",
                message = "Take umbrella before leaving.",
                updatedAtMs = 90_000L,
                dynamicContext = AgentFaceDynamicContext(
                    mode = "weather",
                    largeText = "RAIN",
                    priority = 90,
                    priorityReason = "Rain overlaps commute",
                    feedbackKey = "weather-commute-2026-05-22",
                    watchFaceLines = listOf(
                        "RAIN",
                        "Rain near departure",
                        "Take umbrella",
                        "Leave 07:40"
                    )
                )
            )
            val firstDecision = WatchFaceDecisionSelector.select(status, payload, nowMs = 100_000L)
            val secondDecision = WatchFaceDecisionSelector.select(status, payload, nowMs = 101_000L)

            assertEquals("agent_weather", firstDecision.selectedDynamicFace!!.mode)
            assertEquals("agent_weather", secondDecision.selectedDynamicFace!!.mode)
            assertEquals(10_000L, firstDecision.selectedDynamicFace!!.priorityAgeMs)
            assertEquals(11_000L, secondDecision.selectedDynamicFace!!.priorityAgeMs)
            assertEquals(firstDecision.selectedDynamicFace!!.priority, secondDecision.selectedDynamicFace!!.priority)

            store.recordDynamicFaceDecision(
                state = firstDecision.dynamicCandidate,
                status = status,
                payload = payload,
                triggerEvent = "health-latest",
                atMs = 100_000L,
                presentation = firstDecision.presentation
            )
            store.recordComplicationInsight(
                presentation = firstDecision.presentation,
                status = status,
                payload = payload,
                triggerEvent = "health-latest",
                atMs = 100_000L,
                candidateDynamicState = firstDecision.dynamicCandidate,
                selectedDynamicState = firstDecision.selectedDynamicFace,
                competingDynamicState = firstDecision.competingDynamicCandidate
            )
            store.recordDynamicFaceDecision(
                state = secondDecision.dynamicCandidate,
                status = status,
                payload = payload,
                triggerEvent = "health-latest",
                atMs = 101_000L,
                presentation = secondDecision.presentation
            )
            store.recordComplicationInsight(
                presentation = secondDecision.presentation,
                status = status,
                payload = payload,
                triggerEvent = "health-latest",
                atMs = 101_000L,
                candidateDynamicState = secondDecision.dynamicCandidate,
                selectedDynamicState = secondDecision.selectedDynamicFace,
                competingDynamicState = secondDecision.competingDynamicCandidate
            )

            val events = healthEvents(root)
            val dynamicEvents = events.filter { it.optString("type") == "dynamic_face" }
            val complicationEvents = events.filter { it.optString("type") == "complication_insight" }
            assertEquals(1, dynamicEvents.size)
            assertEquals(1, complicationEvents.size)

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertEquals(11_000L, latest.getLong("dynamic_face_priority_age_ms"))
            assertEquals(11_000L, latest.getLong("agent_face_dynamic_context_priority_age_ms"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun recordPresentationEventsThrottleLocalHeartRateValueChurnButRefreshLatest() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            fun record(bpm: Double, nowMs: Long) {
                val status = ClawHarkStatus(
                    recording = true,
                    pendingChunks = 0,
                    heartRateFields = StatusHeartRateFields(
                        heartRateAvailable = true,
                        heartRateBpm = bpm,
                        heartRateAtMs = nowMs,
                        heartRateSource = "health_services_passive",
                        heartRateSampleQuality = "accepted"
                    )
                )
                val decision = WatchFaceDecisionSelector.select(status, AgentFacePayload.EMPTY, nowMs)

                assertEquals("heart_rate_high", decision.dynamicCandidate!!.mode)
                assertEquals("heart_rate_high", decision.selectedDynamicFace!!.mode)
                store.recordDynamicFaceDecision(
                    state = decision.dynamicCandidate,
                    status = status,
                    payload = AgentFacePayload.EMPTY,
                    triggerEvent = "health-latest",
                    atMs = nowMs,
                    presentation = decision.presentation,
                    competingDynamicState = decision.competingDynamicCandidate
                )
                store.recordComplicationInsight(
                    presentation = decision.presentation,
                    status = status,
                    payload = AgentFacePayload.EMPTY,
                    triggerEvent = "health-latest",
                    atMs = nowMs,
                    candidateDynamicState = decision.dynamicCandidate,
                    selectedDynamicState = decision.selectedDynamicFace,
                    competingDynamicState = decision.competingDynamicCandidate
                )
            }

            record(110.0, 100_000L)
            record(111.0, 160_000L)
            record(112.0, 1_000_000L)

            val events = healthEvents(root)
            val dynamicEvents = events.filter { it.optString("type") == "dynamic_face" }
            val complicationEvents = events.filter { it.optString("type") == "complication_insight" }
            assertEquals(listOf(100_000L, 1_000_000L), dynamicEvents.map { it.getLong("timestamp_ms") })
            assertEquals(listOf(100_000L, 1_000_000L), complicationEvents.map { it.getLong("timestamp_ms") })

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertEquals("HR 112", latest.getString("dynamic_face_large_text"))
            assertEquals("HR 112", latest.getString("complication_title"))
            assertEquals("HR 112", dynamicEvents.last().getString("dynamic_face_large_text"))
            assertEquals("HR 112", complicationEvents.last().getString("complication_title"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun passiveHeartRateKeepsLocalTakeoversButSkipsBatteryProfileNoise() {
        val root = Files.createTempDirectory("health-store-passive-hr").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val baseMs = System.currentTimeMillis() - 20 * 60 * 1000L

            store.appendHeartRate(72.0, source = "health_services_passive", atMs = baseMs)
            store.appendHeartRate(73.0, source = "health_services_passive", atMs = baseMs + 30_000L)
            store.appendHeartRate(102.0, source = "health_services_passive", atMs = baseMs + 60_000L)
            store.appendHeartRate(104.0, source = "health_services_passive", atMs = baseMs + 90_000L)
            store.appendHeartRate(110.0, source = "health_services_passive", atMs = baseMs + 2 * 60_000L)

            val heartRateEvents = healthEvents(root)
                .filter { it.optString("type") == "heart_rate" }

            assertEquals(listOf(72.0, 102.0, 110.0), heartRateEvents.map { it.getDouble("heart_rate_bpm") })
            assertTrue(heartRateEvents.all { it.getString("source") == "health_services_passive" })

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertEquals(110.0, latest.getDouble("heart_rate_bpm"), 0.001)
            assertEquals("health_services_passive", latest.getString("heart_rate_source"))
            assertTrue(latest.getBoolean("passive_heart_rate_available"))
            assertEquals("sample accepted", latest.getString("passive_heart_rate_availability_reason"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun syntheticSixteenHourDecisionSoakDecaysAgentWithoutIncreasingBatteryProfileCadence() {
        val root = Files.createTempDirectory("health-store-sixteen-hour-soak").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val startMs = 100_000L
            val sixteenHoursMs = RecorderBatteryLifePolicy.TARGET_RUNTIME_MS
            val minuteCount = (sixteenHoursMs / 60_000L).toInt()
            val status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                micFields = StatusMicFields(
                    micSilencedBySystem = false,
                    recorderServiceRecording = true,
                    audioRecordActive = true,
                    micHardwareActive = true,
                    micSessionPresent = true,
                    micSessionActive = true,
                    micSessionObservable = true
                )
            )
            val payload = AgentFacePayload(
                headline = "Rain commute",
                message = "Take umbrella before leaving.",
                priority = "80",
                priorityFreshForMs = sixteenHoursMs + RecorderBatteryLifePolicy.AGENT_FACE_SYNC_INTERVAL_MS,
                priorityDecayPerHour = 0.0,
                priorityReason = "All-day weather context with minimum decay",
                feedbackKey = "sixteen-hour-weather-soak",
                updatedAtMs = startMs,
                watchFaceLines = listOf(
                    "Rain commute",
                    "Take umbrella",
                    "Leave by 07:40"
                ),
                dynamicContext = AgentFaceDynamicContext(
                    mode = "weather",
                    largeText = "RAIN",
                    priority = 80,
                    priorityFreshForMs = sixteenHoursMs + RecorderBatteryLifePolicy.AGENT_FACE_SYNC_INTERVAL_MS,
                    priorityDecayPerHour = 0.0,
                    priorityReason = "All-day weather context with minimum decay",
                    feedbackKey = "sixteen-hour-weather-soak",
                    watchFaceLines = listOf(
                        "RAIN",
                        "Rain during commute",
                        "Take umbrella",
                        "Leave by 07:40"
                    )
                )
            )

            for (minute in 0..minuteCount) {
                val nowMs = startMs + (minute * 60_000L)
                val decision = WatchFaceDecisionSelector.select(status, payload, nowMs)

                assertEquals("agent_weather", decision.dynamicCandidate!!.mode)
                assertEquals("agent_weather", decision.selectedDynamicFace!!.mode)
                assertEquals("agent_weather", decision.presentation.mode)

                store.recordDynamicFaceDecision(
                    state = decision.dynamicCandidate,
                    status = status,
                    payload = payload,
                    triggerEvent = "synthetic-soak",
                    atMs = nowMs,
                    presentation = decision.presentation,
                    competingDynamicState = decision.competingDynamicCandidate
                )
                store.recordComplicationInsight(
                    presentation = decision.presentation,
                    status = status,
                    payload = payload,
                    triggerEvent = "synthetic-soak",
                    atMs = nowMs,
                    candidateDynamicState = decision.dynamicCandidate,
                    selectedDynamicState = decision.selectedDynamicFace,
                    competingDynamicState = decision.competingDynamicCandidate
                )
            }

            val events = healthEvents(root)
            val dynamicEvents = events.filter { it.optString("type") == "dynamic_face" }
            val complicationEvents = events.filter { it.optString("type") == "complication_insight" }
            val expectedKeepalives = (sixteenHoursMs / RecorderBatteryLifePolicy.DYNAMIC_FACE_EVENT_EMIT_INTERVAL_MS)
                .toInt() + 1
            val expectedTimestamps = (0 until expectedKeepalives).map { index ->
                startMs + (index * RecorderBatteryLifePolicy.DYNAMIC_FACE_EVENT_EMIT_INTERVAL_MS)
            }

            assertEquals(expectedKeepalives, dynamicEvents.size)
            assertEquals(expectedKeepalives, complicationEvents.size)
            assertEquals(expectedTimestamps, dynamicEvents.map { it.getLong("timestamp_ms") })
            assertEquals(expectedTimestamps, complicationEvents.map { it.getLong("timestamp_ms") })
            assertTrue(dynamicEvents.all { it.getBoolean("audio_record_active") })
            assertTrue(dynamicEvents.all { it.getBoolean("mic_hardware_active") })
            assertTrue(dynamicEvents.none { it.getBoolean("mic_silenced_by_system") })
            assertTrue(complicationEvents.all { it.getString("agent_face_dynamic_context_feedback_key") == "sixteen-hour-weather-soak" })

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertEquals("agent_weather", latest.getString("dynamic_face_mode"))
            assertEquals("agent_weather", latest.getString("complication_mode"))
            assertEquals(sixteenHoursMs, latest.getLong("dynamic_face_priority_age_ms"))
            assertEquals(sixteenHoursMs, latest.getLong("agent_face_dynamic_context_priority_age_ms"))
            assertEquals(68, latest.getInt("agent_face_dynamic_context_effective_priority"))
            assertEquals(1.0, latest.getDouble("agent_face_dynamic_context_priority_decay_per_hour"), 0.001)
            assertEquals(0.0, latest.getDouble("agent_face_dynamic_context_priority_requested_decay_per_hour"), 0.001)
            assertEquals("selected", latest.getString("agent_face_dynamic_context_selection_reason"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun recordDynamicFaceDecisionThrottlesHiddenAgentCandidateChangesUnderSafetyUiButRefreshesLatest() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val nowMs = 100_000L
            val status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                healthUploadFields = StatusHealthUploadFields(
                    healthUploadStatus = "PARTIAL 1 ok, failed health_2026-05-22_08-05-00.jsonl",
                    healthPendingBatches = 3
                )
            )
            val weatherPayload = AgentFacePayload(
                headline = "Rain soon",
                message = "Rain starts near departure.",
                updatedAtMs = 99_000L,
                dynamicContext = AgentFaceDynamicContext(
                    mode = "weather",
                    largeText = "RAIN",
                    priority = 90,
                    watchFaceLines = listOf(
                        "RAIN",
                        "Rain near departure",
                        "Take umbrella",
                        "Leave 07:40"
                    )
                )
            )
            val commutePayload = AgentFacePayload(
                headline = "Leave now",
                message = "Commute window starts.",
                updatedAtMs = 99_500L,
                dynamicContext = AgentFaceDynamicContext(
                    mode = "commute",
                    largeText = "LEAVE",
                    priority = 90,
                    watchFaceLines = listOf(
                        "LEAVE",
                        "Use train entrance",
                        "Platform 2",
                        "Umbrella too"
                    )
                )
            )
            val weatherDecision = WatchFaceDecisionSelector.select(status, weatherPayload, nowMs)
            val commuteDecision = WatchFaceDecisionSelector.select(status, commutePayload, nowMs + 1_000L)

            assertEquals("agent_weather", weatherDecision.dynamicCandidate!!.mode)
            assertEquals("agent_weather", weatherDecision.presentation.mode)
            assertEquals("agent_weather", weatherDecision.selectedDynamicFace!!.mode)
            assertEquals("agent_commute", commuteDecision.dynamicCandidate!!.mode)
            assertEquals("agent_commute", commuteDecision.presentation.mode)
            assertEquals("agent_commute", commuteDecision.selectedDynamicFace!!.mode)

            store.recordDynamicFaceDecision(
                state = weatherDecision.dynamicCandidate,
                status = status,
                payload = weatherPayload,
                triggerEvent = "agent-face-sync",
                atMs = nowMs,
                presentation = weatherDecision.presentation
            )
            store.recordDynamicFaceDecision(
                state = commuteDecision.dynamicCandidate,
                status = status,
                payload = commutePayload,
                triggerEvent = "agent-face-sync",
                atMs = nowMs + 1_000L,
                presentation = commuteDecision.presentation
            )

            val events = healthEvents(root).filter { it.optString("type") == "dynamic_face" }
            assertEquals(1, events.size)
            assertEquals("agent_weather", events[0].getString("dynamic_face_mode"))
            assertEquals("selected", events[0].getString("agent_face_dynamic_context_selection_reason"))
            assertEquals("weather", events[0].getString("agent_face_dynamic_context_mode"))

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertEquals("agent_commute", latest.getString("dynamic_face_mode"))
            assertEquals("selected", latest.getString("agent_face_dynamic_context_selection_reason"))
            assertEquals("commute", latest.getString("agent_face_dynamic_context_mode"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun recordComplicationInsightThrottlesHiddenAgentCandidateChangesUnderSafetyUiButRefreshesLatest() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val nowMs = 100_000L
            val status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                healthUploadFields = StatusHealthUploadFields(
                    healthUploadStatus = "PARTIAL 1 ok, failed health_2026-05-22_08-05-00.jsonl",
                    healthPendingBatches = 3
                )
            )
            val weatherPayload = AgentFacePayload(
                headline = "Rain soon",
                message = "Rain starts near departure.",
                updatedAtMs = 99_000L,
                dynamicContext = AgentFaceDynamicContext(
                    mode = "weather",
                    largeText = "RAIN",
                    priority = 90,
                    watchFaceLines = listOf(
                        "RAIN",
                        "Rain near departure",
                        "Take umbrella",
                        "Leave 07:40"
                    )
                )
            )
            val commutePayload = AgentFacePayload(
                headline = "Leave now",
                message = "Commute window starts.",
                updatedAtMs = 99_500L,
                dynamicContext = AgentFaceDynamicContext(
                    mode = "commute",
                    largeText = "LEAVE",
                    priority = 90,
                    watchFaceLines = listOf(
                        "LEAVE",
                        "Use train entrance",
                        "Platform 2",
                        "Umbrella too"
                    )
                )
            )
            val weatherDecision = WatchFaceDecisionSelector.select(status, weatherPayload, nowMs)
            val commuteDecision = WatchFaceDecisionSelector.select(status, commutePayload, nowMs + 1_000L)

            assertEquals("agent_weather", weatherDecision.dynamicCandidate!!.mode)
            assertEquals("agent_weather", weatherDecision.presentation.mode)
            assertEquals("agent_weather", weatherDecision.selectedDynamicFace!!.mode)
            assertEquals("agent_commute", commuteDecision.dynamicCandidate!!.mode)
            assertEquals("agent_commute", commuteDecision.presentation.mode)
            assertEquals("agent_commute", commuteDecision.selectedDynamicFace!!.mode)

            store.recordComplicationInsight(
                presentation = weatherDecision.presentation,
                status = status,
                payload = weatherPayload,
                triggerEvent = "agent-face-sync",
                atMs = nowMs,
                candidateDynamicState = weatherDecision.dynamicCandidate,
                selectedDynamicState = weatherDecision.selectedDynamicFace,
                competingDynamicState = weatherDecision.competingDynamicCandidate
            )
            store.recordComplicationInsight(
                presentation = commuteDecision.presentation,
                status = status,
                payload = commutePayload,
                triggerEvent = "agent-face-sync",
                atMs = nowMs + 1_000L,
                candidateDynamicState = commuteDecision.dynamicCandidate,
                selectedDynamicState = commuteDecision.selectedDynamicFace,
                competingDynamicState = commuteDecision.competingDynamicCandidate
            )

            val events = healthEvents(root).filter { it.optString("type") == "complication_insight" }
            assertEquals(1, events.size)
            assertEquals("agent_weather", events[0].getString("complication_mode"))
            assertEquals("weather", events[0].getString("agent_face_dynamic_context_mode"))
            assertEquals("agent_weather", events[0].getString("complication_dynamic_candidate_mode"))
            assertEquals("selected", events[0].getString("agent_face_dynamic_context_selection_reason"))
            assertEquals("agent_weather", events[0].getString("complication_dynamic_selected_mode"))

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertEquals("agent_commute", latest.getString("complication_mode"))
            assertEquals("commute", latest.getString("agent_face_dynamic_context_mode"))
            assertEquals("agent_commute", latest.getString("complication_dynamic_candidate_mode"))
            assertEquals("selected", latest.getString("agent_face_dynamic_context_selection_reason"))
            assertEquals("agent_commute", latest.getString("complication_dynamic_selected_mode"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun recordDynamicFaceDecisionThrottlesNormalDriveRootPriorityChangesButRefreshesLatest() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val nowMs = 100_000L
            val status = ClawHarkStatus(recording = true, pendingChunks = 0)
            val basePayload = AgentFacePayload(
                headline = "Deep work",
                message = "Draft outline and send notes.",
                priority = "normal",
                feedbackKey = "deep-work-root-feedback",
                updatedAtMs = nowMs,
                watchFaceLines = listOf(
                    "Deep work",
                    "Draft outline",
                    "Send notes"
                )
            )
            val urgentPayload = basePayload.copy(priority = "urgent")
            val baseDecision = WatchFaceDecisionSelector.select(status, basePayload, nowMs)
            val urgentDecision = WatchFaceDecisionSelector.select(status, urgentPayload, nowMs + 1_000L)

            assertNull(baseDecision.dynamicCandidate)
            assertNull(urgentDecision.dynamicCandidate)
            assertEquals("agent_drive", baseDecision.presentation.mode)
            assertEquals("agent_drive", urgentDecision.presentation.mode)
            assertEquals(50f, baseDecision.presentation.rangeValue, 0.001f)
            assertEquals(90f, urgentDecision.presentation.rangeValue, 0.001f)

            store.recordDynamicFaceDecision(
                state = baseDecision.dynamicCandidate,
                status = status,
                payload = basePayload,
                triggerEvent = "agent-face-sync",
                atMs = nowMs,
                presentation = baseDecision.presentation
            )
            store.recordDynamicFaceDecision(
                state = urgentDecision.dynamicCandidate,
                status = status,
                payload = urgentPayload,
                triggerEvent = "agent-face-sync",
                atMs = nowMs + 1_000L,
                presentation = urgentDecision.presentation
            )

            val events = healthEvents(root).filter { it.optString("type") == "dynamic_face" }
            assertEquals(1, events.size)
            assertEquals(50, events[0].getInt("agent_face_effective_priority"))
            assertFalse(events[0].has("agent_face_priority_timestamp_fault"))
            assertEquals("root", events[0]
                .getJSONArray("agent_face_priority_feedback_events")
                .getJSONObject(0)
                .getString("target"))
            assertEquals("deep-work-root-feedback", events[0]
                .getJSONArray("agent_face_priority_feedback_events")
                .getJSONObject(0)
                .getString("feedback_key"))
            assertEquals("selected_drive", events[0]
                .getJSONArray("agent_face_priority_feedback_events")
                .getJSONObject(0)
                .getString("outcome"))
            assertEquals(50, events[0]
                .getJSONArray("agent_face_priority_feedback_events")
                .getJSONObject(0)
                .getInt("effective_priority"))

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertEquals(90, latest.getInt("agent_face_effective_priority"))
            assertFalse(latest.has("agent_face_priority_timestamp_fault"))
            assertEquals(90, latest
                .getJSONArray("agent_face_priority_feedback_events")
                .getJSONObject(0)
                .getInt("effective_priority"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun recordDynamicAndComplicationEventsEmitWhenHiddenLocalCandidateChangesBehindNormalDrive() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val payload = AgentFacePayload(
                headline = "Prepare notes",
                message = "Review the brief before the call.",
                priority = "80",
                updatedAtMs = 99_000L,
                watchFaceLines = listOf(
                    "Prepare notes",
                    "Review the brief",
                    "Send one update"
                )
            )
            val firstStatus = hiddenLocalHrStatus(bpm = 101.0, atMs = 99_000L)
            val secondStatus = hiddenLocalHrvStatus(rmssdMs = 16.0, atMs = 100_000L)
            val firstDecision = WatchFaceDecisionSelector.select(firstStatus, payload, nowMs = 100_000L)
            val secondDecision = WatchFaceDecisionSelector.select(secondStatus, payload, nowMs = 101_000L)

            assertEquals("heart_rate_attention", firstDecision.dynamicCandidate!!.mode)
            assertNull(firstDecision.selectedDynamicFace)
            assertEquals("agent_drive", firstDecision.presentation.mode)
            assertEquals("hrv_suppressed", secondDecision.dynamicCandidate!!.mode)
            assertNull(secondDecision.selectedDynamicFace)
            assertEquals("agent_drive", secondDecision.presentation.mode)
            assertEquals(firstDecision.presentation.title, secondDecision.presentation.title)

            store.recordDynamicFaceDecision(
                state = firstDecision.dynamicCandidate,
                status = firstStatus,
                payload = payload,
                triggerEvent = "health-latest",
                atMs = 100_000L,
                presentation = firstDecision.presentation,
                competingDynamicState = firstDecision.competingDynamicCandidate
            )
            store.recordComplicationInsight(
                presentation = firstDecision.presentation,
                status = firstStatus,
                payload = payload,
                triggerEvent = "health-latest",
                atMs = 100_000L,
                candidateDynamicState = firstDecision.dynamicCandidate,
                selectedDynamicState = firstDecision.selectedDynamicFace,
                competingDynamicState = firstDecision.competingDynamicCandidate
            )
            store.recordDynamicFaceDecision(
                state = secondDecision.dynamicCandidate,
                status = secondStatus,
                payload = payload,
                triggerEvent = "health-latest",
                atMs = 101_000L,
                presentation = secondDecision.presentation,
                competingDynamicState = secondDecision.competingDynamicCandidate
            )
            store.recordComplicationInsight(
                presentation = secondDecision.presentation,
                status = secondStatus,
                payload = payload,
                triggerEvent = "health-latest",
                atMs = 101_000L,
                candidateDynamicState = secondDecision.dynamicCandidate,
                selectedDynamicState = secondDecision.selectedDynamicFace,
                competingDynamicState = secondDecision.competingDynamicCandidate
            )

            val events = healthEvents(root)
            val dynamicEvents = events.filter { it.optString("type") == "dynamic_face" }
            val complicationEvents = events.filter { it.optString("type") == "complication_insight" }
            assertEquals(1, dynamicEvents.size)
            assertEquals(1, complicationEvents.size)
            assertEquals("normal", dynamicEvents[0].getString("dynamic_face_mode"))
            assertEquals("selected_drive", dynamicEvents[0].getString("agent_face_priority_selection_outcome"))
            assertEquals("heart_rate_attention", dynamicEvents[0].getString("agent_face_priority_selection_competing_mode"))
            assertEquals(101.0, dynamicEvents[0].getDouble("heart_rate_bpm"), 0.001)
            assertEquals("heart_rate_attention", complicationEvents[0].getString("complication_dynamic_candidate_mode"))
            assertFalse(complicationEvents[0].has("complication_dynamic_selected_mode"))
            assertEquals(101.0, complicationEvents[0].getDouble("heart_rate_bpm"), 0.001)

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertEquals("normal", latest.getString("dynamic_face_mode"))
            assertEquals("selected_drive", latest.getString("agent_face_priority_selection_outcome"))
            assertEquals("hrv_suppressed", latest.getString("agent_face_priority_selection_competing_mode"))
            assertEquals("hrv_suppressed", latest.getString("complication_dynamic_candidate_mode"))
            assertFalse(latest.has("complication_dynamic_selected_mode"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun appendSamsungConnectionErrorSnapshotWritesLatestDiagnostics() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))

            store.appendCapabilitySnapshot(
                HealthCapabilitySnapshot(
                    source = SAMSUNG_HEALTH_SENSOR_CAPABILITY_SOURCE,
                    atMs = 100_000L,
                    samsungSdkAvailable = true,
                    samsungPlatformConnected = false,
                    samsungConnectionErrorCode = 1,
                    samsungConnectionErrorName = "health_platform_old_version",
                    samsungConnectionResolutionAvailable = true,
                    error = "health_platform_old_version; resolution_available=true"
                )
            )

            val latestJson = JSONObject(File(root, "status/health_latest.json").readText())
            assertEquals(100_000L, latestJson.getLong("health_capabilities_at_ms"))
            assertTrue(latestJson.getBoolean("samsung_health_sensor_sdk_available"))
            assertFalse(latestJson.getBoolean("samsung_health_platform_connected"))
            assertEquals(1, latestJson.getInt("samsung_health_connection_error_code"))
            assertEquals("health_platform_old_version", latestJson.getString("samsung_health_connection_error_name"))
            assertTrue(latestJson.getBoolean("samsung_health_connection_resolution_available"))
            assertEquals(0, latestJson.getJSONArray("samsung_health_sensor_tracker_types").length())
            assertEquals(0, latestJson.getJSONArray("samsung_health_sensor_started_tracker_types").length())
            assertFalse(latestJson.getBoolean("samsung_heart_rate_ibi_supported"))
            assertFalse(latestJson.getBoolean("samsung_heart_rate_tracker_started"))
            assertFalse(latestJson.getBoolean("samsung_ppg_continuous_supported"))
            assertFalse(latestJson.getBoolean("samsung_eda_continuous_supported"))
            assertFalse(latestJson.getBoolean("samsung_eda_tracker_started"))
            assertFalse(latestJson.getBoolean("samsung_mf_bia_on_demand_supported"))
            assertEquals(
                "health_platform_old_version; resolution_available=true",
                latestJson.getString("health_capabilities_error")
            )

            val latest = HealthMetricsLatest.fromJson(latestJson)
            assertEquals(true, latest.samsungHealthSensorSdkAvailable)
            assertEquals(false, latest.samsungHealthPlatformConnected)
            assertEquals(1, latest.samsungHealthConnectionErrorCode)
            assertEquals("health_platform_old_version", latest.samsungHealthConnectionErrorName)
            assertEquals(true, latest.samsungHealthConnectionResolutionAvailable)
            assertEquals(emptyList<String>(), latest.samsungHealthSensorTrackerTypes)
            assertEquals(emptyList<String>(), latest.samsungHealthSensorStartedTrackerTypes)
            assertEquals(false, latest.samsungHeartRateIbiSupported)
            assertEquals(false, latest.samsungHeartRateTrackerStarted)

            val capability = healthEvents(root).single { it.optString("type") == "health_capabilities" }
            assertEquals(1, capability.getInt("samsung_health_connection_error_code"))
            assertEquals("health_platform_old_version", capability.getString("samsung_health_connection_error_name"))
            assertTrue(capability.getBoolean("samsung_health_connection_resolution_available"))
            assertTrue(capability.getString("error").contains("health_platform_old_version"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun sensorCapabilityErrorDoesNotClearPreviousRawSensorSupportFlags() {
        val latest = JSONObject().apply {
            put("raw_heart_beat_sensor_available", true)
            put("raw_heart_beat_sensor_name", "Pixel raw beat")
            put("raw_heart_rate_sensor_available", true)
            put("raw_heart_rate_sensor_name", "Pixel optical HR")
            put("android_sensor_capabilities_at_ms", 150_000L)
        }

        putCapabilitySnapshotLatestFields(
            latest,
            HealthCapabilitySnapshot(
                source = "android_sensor_manager",
                atMs = 200_000L,
                error = "sensor manager unavailable"
            )
        )

        assertEquals(200_000L, latest.getLong("health_capabilities_at_ms"))
        assertEquals(150_000L, latest.getLong("android_sensor_capabilities_at_ms"))
        assertTrue(latest.getBoolean("raw_heart_beat_sensor_available"))
        assertEquals("Pixel raw beat", latest.getString("raw_heart_beat_sensor_name"))
        assertTrue(latest.getBoolean("raw_heart_rate_sensor_available"))
        assertEquals("Pixel optical HR", latest.getString("raw_heart_rate_sensor_name"))
        assertEquals("sensor manager unavailable", latest.getString("health_capabilities_error"))
    }

    @Test
    fun latestParsesNormalizedCapabilitySupportFlags() {
        val latest = HealthMetricsLatest.fromJson(
            JSONObject().apply {
                put("health_capabilities_at_ms", 200_000L)
                put("android_sensor_capabilities_at_ms", 199_000L)
                put("health_services_measure_data_types", JSONArray(listOf("HeartRate")))
                put("health_services_passive_data_types", JSONArray(listOf("Daily Steps")))
                put("heart_rate_measure_supported", true)
                put("heart_rate_passive_supported", false)
                put("daily_steps_supported", true)
                put("daily_calories_supported", false)
                put("daily_distance_supported", false)
                put("raw_heart_beat_sensor_available", true)
                put("raw_heart_beat_sensor_name", "Pixel raw beat")
                put("raw_heart_rate_sensor_available", false)
                put("raw_heart_rate_sensor_name", "Pixel optical HR")
            }
        )

        assertEquals(200_000L, latest.healthCapabilitiesAtMs)
        assertEquals(199_000L, latest.androidSensorCapabilitiesAtMs)
        assertEquals(listOf("HeartRate"), latest.healthServicesMeasureDataTypes)
        assertEquals(listOf("Daily Steps"), latest.healthServicesPassiveDataTypes)
        assertEquals(true, latest.heartRateMeasureSupported)
        assertEquals(false, latest.heartRatePassiveSupported)
        assertEquals(true, latest.dailyStepsSupported)
        assertEquals(false, latest.dailyCaloriesSupported)
        assertEquals(false, latest.dailyDistanceSupported)
        assertEquals(true, latest.rawHeartBeatSensorAvailable)
        assertEquals("Pixel raw beat", latest.rawHeartBeatSensorName)
        assertEquals(false, latest.rawHeartRateSensorAvailable)
        assertNull(latest.rawHeartRateSensorName)
    }

    @Test
    fun hrvRmssdValidationRejectsInvalidFutureAndOutOfOrderTimestamps() {
        assertNull(hrvRmssdRejectionReason(atMs = 100_000L, nowMs = 100_000L))
        assertEquals("missing_timestamp", hrvRmssdRejectionReason(atMs = 0L, nowMs = 100_000L))
        assertEquals("future_timestamp", hrvRmssdRejectionReason(atMs = 106_000L, nowMs = 100_000L))
        assertEquals(
            "out_of_order_timestamp",
            hrvRmssdRejectionReason(
                atMs = 99_000L,
                nowMs = 100_000L,
                latestAcceptedAtMs = 100_000L
            )
        )
        assertNull(
            hrvRmssdRejectionReason(
                atMs = 100_000L,
                nowMs = 100_000L,
                latestAcceptedAtMs = 100_000L
            )
        )
    }

    @Test
    fun rejectedHrvWindowTimingProtectsNewerAcceptedRmssdFromDelayedRejectedWindow() {
        val latest = JSONObject().apply {
            put("hrv_available", true)
            put("hrv_source", "sensor_type_heart_beat")
            put("hrv_sample_quality", "accepted")
            put("hrv_rmssd_ms", 42.0)
            put("hrv_at_ms", 101_000L)
            put("hrv_5m_avg_ms", 44.0)
            put("hrv_5m_samples", 5)
        }

        val delayed = hrvRejectedWindowTimingDecision(
            atMs = 99_000L,
            receivedAtMs = 110_000L,
            reason = "sensor_gap_reset",
            latestBefore = latest
        )
        val current = hrvRejectedWindowTimingDecision(
            atMs = 101_000L,
            receivedAtMs = 110_000L,
            reason = "sensor_gap_reset",
            latestBefore = latest
        )

        assertEquals("out_of_order_timestamp", delayed.reason)
        assertEquals(110_000L, delayed.decisionAtMs)
        assertFalse(delayed.clearAccepted)
        assertEquals(42.0, delayed.previousRmssdMs!!, 0.001)
        assertEquals(101_000L, delayed.previousAtMs)

        assertEquals("sensor_gap_reset", current.reason)
        assertEquals(101_000L, current.decisionAtMs)
        assertFalse(current.clearAccepted)
        assertEquals(42.0, current.previousRmssdMs!!, 0.001)
        assertEquals(101_000L, current.previousAtMs)
    }

    @Test
    fun rejectedHrvWindowTimingIgnoresMalformedAcceptedTimestamp() {
        val latest = JSONObject().apply {
            put("hrv_rmssd_ms", 42.0)
            put("hrv_at_ms", 101_000.5)
        }

        val decision = hrvRejectedWindowTimingDecision(
            atMs = 99_000L,
            receivedAtMs = 110_000L,
            reason = "sensor_gap_reset",
            latestBefore = latest
        )

        assertEquals("sensor_gap_reset", decision.reason)
        assertEquals(99_000L, decision.decisionAtMs)
        assertTrue(decision.clearAccepted)
        assertNull(decision.previousRmssdMs)
        assertEquals(0L, decision.previousAtMs)
    }

    @Test
    fun rejectedHrvWindowTimingDoesNotReportAcceptedClearWhenNoHrvStateExists() {
        val decision = hrvRejectedWindowTimingDecision(
            atMs = 99_000L,
            receivedAtMs = 110_000L,
            reason = "sensor_gap_reset",
            latestBefore = JSONObject()
        )

        assertEquals("sensor_gap_reset", decision.reason)
        assertEquals(99_000L, decision.decisionAtMs)
        assertFalse(decision.clearAccepted)
        assertNull(decision.previousRmssdMs)
        assertEquals(0L, decision.previousAtMs)
    }

    @Test
    fun rejectedHrvWindowTimingIgnoresUnavailableOrSourceMissingAcceptedHrv() {
        val unavailableLatest = JSONObject().apply {
            put("hrv_available", false)
            put("hrv_source", "sensor_type_heart_beat")
            put("hrv_rmssd_ms", 42.0)
            put("hrv_at_ms", 101_000L)
        }
        val sourceMissingLatest = JSONObject().apply {
            put("hrv_available", true)
            put("hrv_rmssd_ms", 42.0)
            put("hrv_at_ms", 101_000L)
        }
        val rejectedQualityLatest = JSONObject().apply {
            put("hrv_available", true)
            put("hrv_source", "sensor_type_heart_beat")
            put("hrv_sample_quality", "low_quality")
            put("hrv_rmssd_ms", 42.0)
            put("hrv_at_ms", 101_000L)
        }

        listOf(unavailableLatest, sourceMissingLatest, rejectedQualityLatest).forEach { latest ->
            val decision = hrvRejectedWindowTimingDecision(
                atMs = 99_000L,
                receivedAtMs = 110_000L,
                reason = "sensor_gap_reset",
                latestBefore = latest
            )

            assertEquals("sensor_gap_reset", decision.reason)
            assertEquals(99_000L, decision.decisionAtMs)
            assertTrue(decision.clearAccepted)
            assertNull(decision.previousRmssdMs)
            assertEquals(0L, decision.previousAtMs)
        }
    }

    @Test
    fun hrvRmssdValidationRejectsBadValuesBeforeTheyCanBecomeAcceptedHrv() {
        assertNull(hrvRmssdValueRejectionReason(0.0))
        assertNull(hrvRmssdValueRejectionReason(42.0))
        assertNull(hrvRmssdValueRejectionReason(300.0))
        assertEquals("non_finite_value", hrvRmssdValueRejectionReason(Double.NaN))
        assertEquals("non_finite_value", hrvRmssdValueRejectionReason(Double.POSITIVE_INFINITY))
        assertEquals("outside_plausible_range", hrvRmssdValueRejectionReason(-0.1))
        assertEquals("outside_plausible_range", hrvRmssdValueRejectionReason(300.1))
    }

    @Test
    fun hrvHeartRateMismatchUsesFreshKnownIndependentHeartRateOnlyForExtremeConflicts() {
        val latest = JSONObject().apply {
            put("heart_rate_available", true)
            put("heart_rate_bpm", 118.0)
            put("heart_rate_at_ms", 99_000L)
        }

        assertNull(hrvHeartRateMismatch(latest, hrvAtMs = 100_000L, meanHeartRateBpm = 74.0))

        latest.put("heart_rate_source", "health_services_measure")
        val mismatch = hrvHeartRateMismatch(latest, hrvAtMs = 100_000L, meanHeartRateBpm = 74.0)!!

        assertEquals("hrv_heart_rate_mismatch", mismatch.reason)
        assertEquals(118.0, mismatch.referenceHeartRateBpm, 0.001)
        assertEquals(99_000L, mismatch.referenceHeartRateAtMs)
        assertEquals("health_services_measure", mismatch.referenceHeartRateSource)
        assertEquals(44.0, mismatch.deltaBpm, 0.001)
        assertNull(hrvHeartRateMismatch(latest, hrvAtMs = 100_000L, meanHeartRateBpm = 93.0))

        latest.put("heart_rate_at_ms", 1L)
        assertNull(hrvHeartRateMismatch(latest, hrvAtMs = 250_000L, meanHeartRateBpm = 74.0))

        latest.put("heart_rate_at_ms", 99_000L)
        latest.put("heart_rate_available", false)
        assertEquals(
            "hrv_heart_rate_mismatch",
            hrvHeartRateMismatch(latest, hrvAtMs = 100_000L, meanHeartRateBpm = 74.0)?.reason
        )

        latest.put("heart_rate_available", true)
        latest.put("heart_rate_source", "unknown_vendor_hr")
        assertNull(hrvHeartRateMismatch(latest, hrvAtMs = 100_000L, meanHeartRateBpm = 74.0))
    }

    @Test
    fun hrvHeartRateMismatchRequiresAcceptedReferenceQualityWhenPresent() {
        val latest = JSONObject().apply {
            put("heart_rate_available", true)
            put("heart_rate_bpm", 118.0)
            put("heart_rate_at_ms", 99_000L)
            put("heart_rate_source", "health_services_measure")
            put("heart_rate_sample_quality", "low_accuracy")
        }

        assertNull(hrvHeartRateMismatch(latest, hrvAtMs = 100_000L, meanHeartRateBpm = 74.0))

        latest.put("heart_rate_sample_quality", "unavailable")
        assertNull(hrvHeartRateMismatch(latest, hrvAtMs = 100_000L, meanHeartRateBpm = 74.0))

        latest.remove("heart_rate_sample_quality")
        assertEquals(
            "hrv_heart_rate_mismatch",
            hrvHeartRateMismatch(latest, hrvAtMs = 100_000L, meanHeartRateBpm = 74.0)?.reason
        )

        latest.put("heart_rate_sample_quality", "accepted")
        assertEquals(
            "hrv_heart_rate_mismatch",
            hrvHeartRateMismatch(latest, hrvAtMs = 100_000L, meanHeartRateBpm = 74.0)?.reason
        )
    }

    @Test
    fun hrvHeartRateMismatchDoesNotUseRawHeartbeatDerivedHrAsReference() {
        val latest = JSONObject().apply {
            put("heart_rate_available", true)
            put("heart_rate_bpm", 118.0)
            put("heart_rate_at_ms", 99_000L)
            put("heart_rate_source", "sensor_type_heart_beat")
        }

        assertFalse(heartRateReferenceCanRejectHrv("sensor_type_heart_beat"))
        assertNull(hrvHeartRateMismatch(latest, hrvAtMs = 100_000L, meanHeartRateBpm = 74.0))

        latest.put("heart_rate_source", "sensor_type_heart_rate")
        assertEquals(
            "hrv_heart_rate_mismatch",
            hrvHeartRateMismatch(latest, hrvAtMs = 100_000L, meanHeartRateBpm = 74.0)?.reason
        )
    }

    @Test
    fun hrvHeartRateMismatchUsesNearbyFutureHeartRateToo() {
        val latest = JSONObject().apply {
            put("heart_rate_available", true)
            put("heart_rate_bpm", 118.0)
            put("heart_rate_at_ms", 101_000L)
            put("heart_rate_source", "health_services_measure")
        }

        val mismatch = hrvHeartRateMismatch(latest, hrvAtMs = 100_000L, meanHeartRateBpm = 74.0)!!

        assertEquals("hrv_heart_rate_mismatch", mismatch.reason)
        assertEquals(118.0, mismatch.referenceHeartRateBpm, 0.001)
        assertEquals(101_000L, mismatch.referenceHeartRateAtMs)
        assertEquals("health_services_measure", mismatch.referenceHeartRateSource)
        assertEquals(44.0, mismatch.deltaBpm, 0.001)

        latest.put("heart_rate_at_ms", 221_001L)
        assertNull(hrvHeartRateMismatch(latest, hrvAtMs = 100_000L, meanHeartRateBpm = 74.0))
    }

    @Test
    fun hrvHeartRateMismatchIgnoresMalformedReferenceTimestamps() {
        val latest = JSONObject().apply {
            put("heart_rate_available", true)
            put("heart_rate_bpm", 118.0)
            put("heart_rate_at_ms", 101_000.5)
            put("heart_rate_source", "health_services_measure")
        }

        assertNull(hrvHeartRateMismatch(latest, hrvAtMs = 100_000L, meanHeartRateBpm = 74.0))

        latest.put("heart_rate_at_ms", 101_000L)
        latest.put("hrv_available", true)
        latest.put("hrv_rmssd_ms", 18.0)
        latest.put("hrv_at_ms", 100_000.5)
        latest.put("hrv_mean_heart_rate_bpm", 74.0)

        assertNull(
            acceptedHrvHeartRateMismatch(
                latest = latest,
                referenceHeartRateBpm = 118.0,
                referenceHeartRateAtMs = 101_000L,
                referenceHeartRateSource = "health_services_measure"
            )
        )
    }

    @Test
    fun acceptedHrvHeartRateMismatchLetsLaterHeartRateInvalidateCurrentRmssd() {
        val latest = JSONObject().apply {
            put("hrv_available", true)
            put("hrv_rmssd_ms", 18.0)
            put("hrv_at_ms", 100_000L)
            put("hrv_source", "sensor_type_heart_beat")
            put("hrv_sample_quality", "accepted")
            put("hrv_quality", 0.92)
            put("hrv_window_ms", 45_000.0)
            put("hrv_mean_heart_rate_bpm", 74.0)
            put("hrv_clean_rr_count", 40)
            put("hrv_raw_rr_count", 42)
            put("hrv_rejected_rr_count", 2)
        }

        val mismatch = acceptedHrvHeartRateMismatch(
            latest = latest,
            referenceHeartRateBpm = 118.0,
            referenceHeartRateAtMs = 101_000L,
            referenceHeartRateSource = "health_services_measure"
        )!!

        assertEquals("hrv_heart_rate_mismatch", mismatch.reason)
        assertEquals(118.0, mismatch.referenceHeartRateBpm, 0.001)
        assertEquals(101_000L, mismatch.referenceHeartRateAtMs)
        assertEquals("health_services_measure", mismatch.referenceHeartRateSource)
        assertEquals(44.0, mismatch.deltaBpm, 0.001)

        putRejectedHrvLatestFields(
            latest = latest,
            rmssdMs = latest.optAcceptedHrvRmssdMsOrNull("hrv_rmssd_ms"),
            atMs = mismatch.referenceHeartRateAtMs,
            sampleAtMs = latest.getLong("hrv_at_ms"),
            source = "sensor_type_heart_beat",
            reason = mismatch.reason,
            quality = 0.92,
            windowMs = 45_000.0,
            meanHeartRateBpm = 74.0,
            cleanRrCount = 40,
            rawRrCount = 42,
            rejectedRrCount = 2,
            lowConfidenceRrCount = 0,
            referenceHeartRateBpm = mismatch.referenceHeartRateBpm,
            referenceHeartRateAtMs = mismatch.referenceHeartRateAtMs,
            referenceHeartRateSource = mismatch.referenceHeartRateSource,
            previousRmssdMs = 18.0,
            previousAtMs = 100_000L
        )

        assertFalse(latest.has("hrv_rmssd_ms"))
        assertEquals("hrv_heart_rate_mismatch", latest.getString("hrv_rmssd_rejected_reason"))
        assertEquals(101_000L, latest.getLong("hrv_rmssd_rejected_at_ms"))
        assertEquals(100_000L, latest.getLong("hrv_rmssd_rejected_sample_at_ms"))
        assertEquals(118.0, latest.getDouble("hrv_rmssd_rejected_reference_heart_rate_bpm"), 0.001)
        assertEquals(101_000L, latest.getLong("hrv_rmssd_rejected_reference_heart_rate_at_ms"))
        assertEquals(
            "health_services_measure",
            latest.getString("hrv_rmssd_rejected_reference_heart_rate_source")
        )
    }

    @Test
    fun acceptedHrvHeartRateMismatchDoesNotUseRawHeartbeatDerivedHrAsReference() {
        val latest = JSONObject().apply {
            put("hrv_available", true)
            put("hrv_source", "sensor_type_heart_beat")
            put("hrv_sample_quality", "accepted")
            put("hrv_rmssd_ms", 18.0)
            put("hrv_at_ms", 100_000L)
            put("hrv_mean_heart_rate_bpm", 74.0)
        }

        assertNull(
            acceptedHrvHeartRateMismatch(
                latest = latest,
                referenceHeartRateBpm = 118.0,
                referenceHeartRateAtMs = 101_000L
            )
        )
        assertNull(
            acceptedHrvHeartRateMismatch(
                latest = latest,
                referenceHeartRateBpm = 118.0,
                referenceHeartRateAtMs = 101_000L,
                referenceHeartRateSource = "unknown_vendor_hr"
            )
        )
        assertNull(
            acceptedHrvHeartRateMismatch(
                latest = latest,
                referenceHeartRateBpm = 118.0,
                referenceHeartRateAtMs = 101_000L,
                referenceHeartRateSource = "sensor_type_heart_beat"
            )
        )
        val healthServicesMismatch = acceptedHrvHeartRateMismatch(
            latest = latest,
            referenceHeartRateBpm = 118.0,
            referenceHeartRateAtMs = 101_000L,
            referenceHeartRateSource = "health_services_measure"
        )
        assertEquals("hrv_heart_rate_mismatch", healthServicesMismatch?.reason)
        assertEquals("health_services_measure", healthServicesMismatch?.referenceHeartRateSource)
    }

    @Test
    fun acceptedHrvHeartRateMismatchRequiresAvailableAcceptedRmssdAndMeanHeartRate() {
        val latest = JSONObject().apply {
            put("hrv_available", true)
            put("hrv_source", "sensor_type_heart_beat")
            put("hrv_sample_quality", "accepted")
            put("hrv_rmssd_ms", 18.0)
            put("hrv_at_ms", 100_000L)
            put("hrv_mean_heart_rate_bpm", 74.0)
        }

        assertNull(
            acceptedHrvHeartRateMismatch(
                latest = latest.put("hrv_available", false),
                referenceHeartRateBpm = 118.0,
                referenceHeartRateAtMs = 101_000L
            )
        )

        latest.put("hrv_available", true)
        latest.remove("hrv_source")
        assertNull(
            acceptedHrvHeartRateMismatch(
                latest = latest,
                referenceHeartRateBpm = 118.0,
                referenceHeartRateAtMs = 101_000L,
                referenceHeartRateSource = "health_services_measure"
            )
        )

        latest.put("hrv_source", "sensor_type_heart_beat")
        latest.put("hrv_sample_quality", "low_quality")
        assertNull(
            acceptedHrvHeartRateMismatch(
                latest = latest,
                referenceHeartRateBpm = 118.0,
                referenceHeartRateAtMs = 101_000L,
                referenceHeartRateSource = "health_services_measure"
            )
        )

        latest.put("hrv_sample_quality", "accepted")
        latest.remove("hrv_mean_heart_rate_bpm")
        assertNull(
            acceptedHrvHeartRateMismatch(
                latest = latest,
                referenceHeartRateBpm = 118.0,
                referenceHeartRateAtMs = 101_000L
            )
        )

        latest.put("hrv_mean_heart_rate_bpm", 74.0)
        latest.put("hrv_rmssd_ms", 400.0)
        assertNull(
            acceptedHrvHeartRateMismatch(
                latest = latest,
                referenceHeartRateBpm = 118.0,
                referenceHeartRateAtMs = 101_000L
            )
        )
    }

    @Test
    fun laterAcceptedHeartRateLogsHrvMismatchEventAndClearsAcceptedHrv() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))

            store.appendHrvRmssd(
                rmssdMs = 18.0,
                rrCount = 40,
                source = "sensor_type_heart_beat",
                atMs = 100_000L,
                rawRrCount = 42,
                rejectedRrCount = 2,
                lowConfidenceRrCount = 0,
                windowMs = 45_000.0,
                windowStartMs = 55_000L,
                windowEndMs = 100_000L,
                meanHeartRateBpm = 74.0,
                quality = 0.92
            )
            store.appendHeartRate(
                bpm = 118.0,
                source = "health_services_measure",
                atMs = 101_000L
            )

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertFalse(latest.has("hrv_rmssd_ms"))
            assertFalse(latest.has("hrv_at_ms"))
            assertEquals("hrv_heart_rate_mismatch", latest.getString("hrv_rmssd_rejected_reason"))
            assertEquals(101_000L, latest.getLong("hrv_rmssd_rejected_at_ms"))
            assertEquals(100_000L, latest.getLong("hrv_rmssd_rejected_sample_at_ms"))
            assertEquals(118.0, latest.getDouble("hrv_rmssd_rejected_reference_heart_rate_bpm"), 0.001)
            assertEquals(101_000L, latest.getLong("hrv_rmssd_rejected_reference_heart_rate_at_ms"))
            assertEquals(
                "health_services_measure",
                latest.getString("hrv_rmssd_rejected_reference_heart_rate_source")
            )

            val mismatchEvents = healthEvents(root).filter {
                it.optString("type") == "hrv_rmssd_rejected" &&
                    it.optString("reason") == "hrv_heart_rate_mismatch"
            }
            assertEquals(1, mismatchEvents.size)
            val event = mismatchEvents.single()
            assertEquals(101_000L, event.getLong("timestamp_ms"))
            assertEquals(100_000L, event.getLong("sample_at_ms"))
            assertEquals(18.0, event.getDouble("hrv_rmssd_ms"), 0.001)
            assertEquals(74.0, event.getDouble("hrv_mean_heart_rate_bpm"), 0.001)
            assertEquals(118.0, event.getDouble("hrv_rmssd_rejected_reference_heart_rate_bpm"), 0.001)
            assertEquals(101_000L, event.getLong("hrv_rmssd_rejected_reference_heart_rate_at_ms"))
            assertEquals(
                "health_services_measure",
                event.getString("hrv_rmssd_rejected_reference_heart_rate_source")
            )
            assertTrue(event.getBoolean("clears_accepted_hrv"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun laterAcceptedHeartRateDoesNotTreatSourceMissingHrvAsMismatchCandidate() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            File(root, "status").mkdirs()
            File(root, "status/health_latest.json").writeText(
                JSONObject().apply {
                    put("status", "tracking")
                    put("hrv_available", true)
                    put("hrv_rmssd_ms", 18.0)
                    put("hrv_at_ms", 100_000L)
                    put("hrv_sample_quality", "accepted")
                    put("hrv_quality", 0.92)
                    put("hrv_mean_heart_rate_bpm", 74.0)
                }.toString()
            )

            val store = HealthMetricsStore(TestContext(root))
            store.appendHeartRate(
                bpm = 118.0,
                source = "health_services_measure",
                atMs = 101_000L
            )

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertEquals(18.0, latest.getDouble("hrv_rmssd_ms"), 0.001)
            assertEquals(100_000L, latest.getLong("hrv_at_ms"))
            assertFalse(latest.has("hrv_source"))
            assertFalse(latest.has("hrv_rmssd_rejected_reason"))
            assertFalse(
                healthEvents(root).any {
                    it.optString("type") == "hrv_rmssd_rejected" &&
                        it.optString("reason") == "hrv_heart_rate_mismatch"
                }
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun delayedAcceptedHrvRmssdIsAuditedWithoutReplacingCurrentWindow() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val acceptedAtMs = System.currentTimeMillis() - 30_000L
            val delayedAtMs = acceptedAtMs - 2_000L

            store.appendHrvRmssd(
                rmssdMs = 42.0,
                rrCount = 42,
                source = "sensor_type_heart_beat",
                atMs = acceptedAtMs,
                rawRrCount = 44,
                rejectedRrCount = 2,
                lowConfidenceRrCount = 0,
                windowMs = 45_000.0,
                windowStartMs = acceptedAtMs - 45_000L,
                windowEndMs = acceptedAtMs,
                meanHeartRateBpm = 74.0,
                quality = 0.92
            )
            store.appendHrvRmssd(
                rmssdMs = 18.0,
                rrCount = 40,
                source = "sensor_type_heart_beat",
                atMs = delayedAtMs,
                rawRrCount = 42,
                rejectedRrCount = 2,
                lowConfidenceRrCount = 0,
                windowMs = 45_000.0,
                windowStartMs = delayedAtMs - 45_000L,
                windowEndMs = delayedAtMs,
                meanHeartRateBpm = 75.0,
                quality = 0.91
            )

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertEquals(42.0, latest.getDouble("hrv_rmssd_ms"), 0.001)
            assertEquals(acceptedAtMs, latest.getLong("hrv_at_ms"))
            assertEquals("accepted", latest.getString("hrv_sample_quality"))
            assertEquals(42.0, latest.getDouble("hrv_1m_avg_ms"), 0.001)
            assertEquals(1, latest.getInt("hrv_1m_samples"))
            assertEquals(42.0, latest.getDouble("hrv_5m_avg_ms"), 0.001)
            assertEquals(1, latest.getInt("hrv_5m_samples"))
            assertEquals("out_of_order_timestamp", latest.getString("hrv_rmssd_rejected_reason"))
            assertEquals(delayedAtMs, latest.getLong("hrv_rmssd_rejected_sample_at_ms"))
            assertEquals(42.0, latest.getDouble("hrv_rmssd_rejected_previous_ms"), 0.001)
            assertEquals(acceptedAtMs, latest.getLong("hrv_rmssd_rejected_previous_at_ms"))
            assertEquals(1, latest.getInt("hrv_baseline_samples"))

            val rejected = healthEvents(root).single {
                it.optString("type") == "hrv_rmssd_rejected" &&
                    it.optString("reason") == "out_of_order_timestamp"
            }
            assertEquals(delayedAtMs, rejected.getLong("sample_at_ms"))
            assertEquals(18.0, rejected.getDouble("hrv_rmssd_ms"), 0.001)
            assertEquals(42.0, rejected.getDouble("previous_hrv_rmssd_ms"), 0.001)
            assertEquals(acceptedAtMs, rejected.getLong("previous_hrv_at_ms"))
            assertFalse(rejected.getBoolean("clears_accepted_hrv"))
            assertFalse(rejected.getBoolean("hrv_baseline_updated"))
            assertEquals(1, rejected.getInt("hrv_baseline_samples"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun malformedLatestHrvDoesNotBlockValidRmssdReplacement() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val acceptedAtMs = System.currentTimeMillis() - 30_000L
            val delayedAtMs = acceptedAtMs - 2_000L
            File(root, "status").mkdirs()
            File(root, "status/health_latest.json").writeText(
                JSONObject().apply {
                    put("status", "tracking")
                    put("hrv_available", true)
                put("hrv_source", "sensor_type_heart_beat")
                    put("hrv_rmssd_ms", 400.0)
                    put("hrv_at_ms", acceptedAtMs)
                }.toString()
            )

            val store = HealthMetricsStore(TestContext(root))
            store.appendHrvRmssd(
                rmssdMs = 18.0,
                rrCount = 40,
                source = "sensor_type_heart_beat",
                atMs = delayedAtMs,
                rawRrCount = 42,
                rejectedRrCount = 2,
                lowConfidenceRrCount = 0,
                windowMs = 45_000.0,
                windowStartMs = delayedAtMs - 45_000L,
                windowEndMs = delayedAtMs,
                meanHeartRateBpm = 75.0,
                quality = 0.91
            )

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertEquals(18.0, latest.getDouble("hrv_rmssd_ms"), 0.001)
            assertEquals(delayedAtMs, latest.getLong("hrv_at_ms"))
            assertEquals("accepted", latest.getString("hrv_sample_quality"))
            assertFalse(latest.has("hrv_rmssd_rejected_reason"))

            val accepted = healthEvents(root).single {
                it.optString("type") == "hrv_rmssd"
            }
            assertEquals(delayedAtMs, accepted.getLong("timestamp_ms"))
            assertEquals(18.0, accepted.getDouble("hrv_rmssd_ms"), 0.001)
            assertFalse(healthEvents(root).any { it.optString("type") == "hrv_rmssd_rejected" })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun unavailableSourceMissingLatestHrvDoesNotBlockValidRmssdReplacement() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val staleAtMs = System.currentTimeMillis() - 30_000L
            val replacementAtMs = staleAtMs - 2_000L
            File(root, "status").mkdirs()
            File(root, "status/health_latest.json").writeText(
                JSONObject().apply {
                    put("status", "tracking")
                    put("hrv_available", false)
                    put("hrv_availability_reason", "waiting for beat events")
                    put("hrv_availability_source", "sensor_type_heart_beat")
                    put("hrv_availability_at_ms", staleAtMs)
                    put("hrv_rmssd_ms", 42.0)
                    put("hrv_at_ms", staleAtMs)
                    put("hrv_sample_quality", "accepted")
                }.toString()
            )

            val store = HealthMetricsStore(TestContext(root))
            store.appendHrvRmssd(
                rmssdMs = 18.0,
                rrCount = 40,
                source = "sensor_type_heart_beat",
                atMs = replacementAtMs,
                rawRrCount = 42,
                rejectedRrCount = 2,
                lowConfidenceRrCount = 0,
                windowMs = 45_000.0,
                windowStartMs = replacementAtMs - 45_000L,
                windowEndMs = replacementAtMs,
                meanHeartRateBpm = 75.0,
                quality = 0.91
            )

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertTrue(latest.getBoolean("hrv_available"))
            assertEquals(18.0, latest.getDouble("hrv_rmssd_ms"), 0.001)
            assertEquals(replacementAtMs, latest.getLong("hrv_at_ms"))
            assertEquals("sensor_type_heart_beat", latest.getString("hrv_source"))
            assertEquals("accepted", latest.getString("hrv_sample_quality"))
            assertFalse(latest.has("hrv_rmssd_rejected_reason"))

            val accepted = healthEvents(root).single {
                it.optString("type") == "hrv_rmssd"
            }
            assertEquals(replacementAtMs, accepted.getLong("timestamp_ms"))
            assertEquals(18.0, accepted.getDouble("hrv_rmssd_ms"), 0.001)
            assertFalse(healthEvents(root).any { it.optString("type") == "hrv_rmssd_rejected" })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectedHrvWindowClearsMalformedLatestHrvInsteadOfProtectingTimestamp() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val acceptedAtMs = System.currentTimeMillis() - 30_000L
            val delayedAtMs = acceptedAtMs - 2_000L
            File(root, "status").mkdirs()
            File(root, "status/health_latest.json").writeText(
                JSONObject().apply {
                    put("status", "tracking")
                    put("hrv_available", true)
                put("hrv_source", "sensor_type_heart_beat")
                    put("hrv_rmssd_ms", 400.0)
                    put("hrv_at_ms", acceptedAtMs)
                }.toString()
            )

            val store = HealthMetricsStore(TestContext(root))
            store.appendRejectedHrvWindow(
                source = "sensor_type_heart_beat",
                atMs = delayedAtMs,
                cleanRrCount = 8,
                rawRrCount = 16,
                rejectedRrCount = 8,
                lowConfidenceRrCount = 0,
                windowMs = 8_000.0,
                windowStartMs = delayedAtMs - 8_000L,
                windowEndMs = delayedAtMs,
                meanHeartRateBpm = 75.0,
                quality = 0.34,
                reason = "sensor_gap_reset"
            )

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertFalse(latest.has("hrv_rmssd_ms"))
            assertFalse(latest.has("hrv_at_ms"))
            assertEquals("sensor_gap_reset", latest.getString("hrv_sample_quality"))
            assertEquals("sensor_gap_reset", latest.getString("hrv_rmssd_rejected_reason"))
            assertFalse(latest.has("hrv_rmssd_rejected_previous_ms"))
            assertFalse(latest.has("hrv_rmssd_rejected_previous_at_ms"))

            val rejected = healthEvents(root).single {
                it.optString("type") == "hrv_rmssd_rejected" &&
                    it.optString("reason") == "sensor_gap_reset"
            }
            assertEquals(delayedAtMs, rejected.getLong("timestamp_ms"))
            assertTrue(rejected.getBoolean("clears_accepted_hrv"))
            assertFalse(rejected.has("previous_hrv_rmssd_ms"))
            assertFalse(rejected.has("previous_hrv_at_ms"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectedHrvWindowWithoutPriorHrvDoesNotClaimAcceptedSampleWasCleared() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            store.appendRejectedHrvWindow(
                source = "sensor_type_heart_beat",
                atMs = 100_000L,
                cleanRrCount = 1,
                rawRrCount = 15,
                rejectedRrCount = 14,
                lowConfidenceRrCount = 14,
                windowMs = 719.0,
                windowStartMs = 99_281L,
                windowEndMs = 100_000L,
                meanHeartRateBpm = 83.4,
                quality = 0.22,
                reason = "sensor_gap_reset"
            )

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertTrue(latest.getBoolean("hrv_available"))
            assertFalse(latest.has("hrv_rmssd_ms"))
            assertFalse(latest.has("hrv_at_ms"))
            assertFalse(latest.has("hrv_sample_quality"))
            assertEquals("sensor_gap_reset", latest.getString("hrv_rmssd_rejected_reason"))

            val rejected = healthEvents(root).single {
                it.optString("type") == "hrv_rmssd_rejected" &&
                    it.optString("reason") == "sensor_gap_reset"
            }
            assertFalse(rejected.getBoolean("clears_accepted_hrv"))
            assertFalse(rejected.has("previous_hrv_rmssd_ms"))
            assertFalse(rejected.has("previous_hrv_at_ms"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectedHrvWindowAfterAcceptedSensorGapPreservesAcceptedRmssdWithAudit() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            store.appendHrvRmssd(
                rmssdMs = 42.0,
                rrCount = 42,
                source = SAMSUNG_HEALTH_SENSOR_HRV_SOURCE,
                atMs = 100_000L,
                rawRrCount = 44,
                rejectedRrCount = 2,
                lowConfidenceRrCount = 1,
                windowMs = 45_000.0,
                windowStartMs = 55_000L,
                windowEndMs = 100_000L,
                meanHeartRateBpm = 74.0,
                sdnnMs = 38.0,
                pnn50Pct = 12.0,
                quality = 0.86
            )

            store.appendRejectedHrvWindow(
                source = SAMSUNG_HEALTH_SENSOR_HRV_SOURCE,
                atMs = 110_000L,
                cleanRrCount = 1,
                rawRrCount = 15,
                rejectedRrCount = 14,
                lowConfidenceRrCount = 14,
                windowMs = 719.0,
                windowStartMs = 109_281L,
                windowEndMs = 110_000L,
                meanHeartRateBpm = 83.4,
                quality = 0.22,
                reason = "sensor_gap_reset"
            )

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertTrue(latest.getBoolean("hrv_available"))
            assertEquals(42.0, latest.getDouble("hrv_rmssd_ms"), 0.001)
            assertEquals(100_000L, latest.getLong("hrv_at_ms"))
            assertEquals(SAMSUNG_HEALTH_SENSOR_HRV_SOURCE, latest.getString("hrv_source"))
            assertEquals("accepted", latest.getString("hrv_sample_quality"))
            assertEquals(0.86, latest.getDouble("hrv_quality"), 0.001)
            assertEquals(42, latest.getInt("hrv_clean_rr_count"))
            assertEquals(44, latest.getInt("hrv_raw_rr_count"))
            assertEquals("sensor_gap_reset", latest.getString("hrv_rmssd_rejected_reason"))
            assertEquals(42.0, latest.getDouble("hrv_rmssd_rejected_previous_ms"), 0.001)
            assertEquals(100_000L, latest.getLong("hrv_rmssd_rejected_previous_at_ms"))
            assertEquals(1, latest.getInt("hrv_rmssd_rejected_clean_rr_count"))
            assertEquals(15, latest.getInt("hrv_rmssd_rejected_raw_rr_count"))

            val rejected = healthEvents(root).single {
                it.optString("type") == "hrv_rmssd_rejected" &&
                    it.optString("reason") == "sensor_gap_reset"
            }
            assertEquals(110_000L, rejected.getLong("timestamp_ms"))
            assertEquals(42.0, rejected.getDouble("previous_hrv_rmssd_ms"), 0.001)
            assertEquals(100_000L, rejected.getLong("previous_hrv_at_ms"))
            assertFalse(rejected.getBoolean("clears_accepted_hrv"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun lowConfidenceSamsungIbiRmssdIsStoredAsAcceptedWithQualityCounts() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val samples = listOf(
                RrIntervalSample(intervalMs = 620.0, confidence = 1.0, startAtMs = 97_400L, endAtMs = 98_020L),
                RrIntervalSample(intervalMs = 640.0, confidence = 1.0, startAtMs = 98_020L, endAtMs = 98_660L),
                RrIntervalSample(intervalMs = 660.0, confidence = 1.0, startAtMs = 98_660L, endAtMs = 99_320L),
                RrIntervalSample(intervalMs = 680.0, confidence = 1.0, startAtMs = 99_320L, endAtMs = 100_000L)
            )
            val estimate = HealthMetricsMath.samsungIbiPacketHrvEstimateFromSamples(samples)!!
            assertTrue(estimate.quality in 0.10..0.55)

            val store = HealthMetricsStore(TestContext(root))
            store.appendHrvRmssd(
                rmssdMs = estimate.rmssdMs,
                rrCount = estimate.cleanRrCount,
                source = SAMSUNG_HEALTH_SENSOR_HRV_SOURCE,
                atMs = estimate.windowEndMs,
                rawRrCount = estimate.rawRrCount,
                rejectedRrCount = estimate.rejectedRrCount,
                lowConfidenceRrCount = estimate.lowConfidenceRrCount,
                windowMs = estimate.windowMs,
                windowStartMs = estimate.windowStartMs,
                windowEndMs = estimate.windowEndMs,
                meanHeartRateBpm = estimate.meanHeartRateBpm,
                sdnnMs = estimate.sdnnMs,
                pnn50Pct = estimate.pnn50Pct,
                quality = estimate.quality
            )

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertTrue(latest.getBoolean("hrv_available"))
            assertEquals(SAMSUNG_HEALTH_SENSOR_HRV_SOURCE, latest.getString("hrv_source"))
            assertEquals("accepted", latest.getString("hrv_sample_quality"))
            assertEquals(estimate.rmssdMs, latest.getDouble("hrv_rmssd_ms"), 0.001)
            assertEquals(estimate.quality, latest.getDouble("hrv_quality"), 0.001)
            assertEquals(4, latest.getInt("hrv_clean_rr_count"))
            assertEquals(4, latest.getInt("hrv_raw_rr_count"))
            assertEquals(0, latest.getInt("hrv_rejected_rr_count"))
            assertFalse(latest.has("hrv_rmssd_rejected_reason"))

            val accepted = healthEvents(root).single { it.optString("type") == "hrv_rmssd" }
            assertEquals(estimate.rmssdMs, accepted.getDouble("hrv_rmssd_ms"), 0.001)
            assertEquals(estimate.quality, accepted.getDouble("hrv_quality"), 0.001)
            assertEquals(4, accepted.getInt("rr_interval_count"))
            assertEquals(4, accepted.getInt("raw_rr_interval_count"))
            assertFalse(healthEvents(root).any { it.optString("type") == "hrv_rmssd_rejected" })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectedHrvWindowCanPreserveWaitingAvailabilityForMalformedBeatEvents() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            store.appendAvailability(
                metric = "hrv_rmssd",
                available = false,
                source = "sensor_type_heart_beat",
                reason = "waiting for beat events"
            )

            store.appendRejectedHrvWindow(
                source = "sensor_type_heart_beat",
                atMs = 0L,
                cleanRrCount = 0,
                rawRrCount = 0,
                rejectedRrCount = 0,
                lowConfidenceRrCount = 0,
                windowMs = null,
                windowStartMs = null,
                windowEndMs = null,
                meanHeartRateBpm = null,
                quality = null,
                reason = "missing_timestamp",
                markHrvAvailable = false
            )

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertFalse(latest.getBoolean("hrv_available"))
            assertEquals("waiting for beat events", latest.getString("hrv_availability_reason"))
            assertEquals("unavailable", latest.getString("hrv_sample_quality"))
            assertEquals("missing_timestamp", latest.getString("hrv_rmssd_rejected_reason"))
            assertEquals("HRV waiting beats", latest.getString("hrv_presentation_line"))
            assertEquals("waiting", latest.getString("hrv_presentation_state"))
            assertEquals("waiting_for_beat_events", latest.getString("hrv_presentation_reason"))
            assertFalse(latest.has("hrv_rmssd_ms"))

            val rejected = healthEvents(root).single {
                it.optString("type") == "hrv_rmssd_rejected" &&
                    it.optString("reason") == "missing_timestamp"
            }
            assertFalse(rejected.getBoolean("clears_accepted_hrv"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectedHrvRmssdMalformedTimestampDoesNotUpgradeWaitingAvailability() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            store.appendAvailability(
                metric = "hrv_rmssd",
                available = false,
                source = "sensor_type_heart_beat",
                reason = "waiting for beat events"
            )

            store.appendHrvRmssd(
                rmssdMs = 42.0,
                rrCount = 0,
                source = "sensor_type_heart_beat",
                atMs = 0L,
                rawRrCount = 0,
                rejectedRrCount = 0,
                lowConfidenceRrCount = 0,
                windowMs = null,
                windowStartMs = null,
                windowEndMs = null,
                meanHeartRateBpm = null,
                quality = null
            )

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertFalse(latest.getBoolean("hrv_available"))
            assertEquals("waiting for beat events", latest.getString("hrv_availability_reason"))
            assertEquals("unavailable", latest.getString("hrv_sample_quality"))
            assertEquals("missing_timestamp", latest.getString("hrv_rmssd_rejected_reason"))
            assertEquals("HRV waiting beats", latest.getString("hrv_presentation_line"))
            assertEquals("waiting_for_beat_events", latest.getString("hrv_presentation_reason"))
            assertFalse(latest.has("hrv_rmssd_ms"))

            val rejected = healthEvents(root).single {
                it.optString("type") == "hrv_rmssd_rejected" &&
                    it.optString("reason") == "missing_timestamp"
            }
            assertFalse(rejected.getBoolean("clears_accepted_hrv"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectedHrvRmssdFutureTimestampPreservesExistingAcceptedAvailability() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val acceptedAtMs = System.currentTimeMillis() - 30_000L
            val futureAtMs = System.currentTimeMillis() + 10_000L
            store.appendHrvRmssd(
                rmssdMs = 42.0,
                rrCount = 42,
                source = "sensor_type_heart_beat",
                atMs = acceptedAtMs,
                rawRrCount = 44,
                rejectedRrCount = 2,
                lowConfidenceRrCount = 0,
                windowMs = 45_000.0,
                windowStartMs = acceptedAtMs - 45_000L,
                windowEndMs = acceptedAtMs,
                meanHeartRateBpm = 74.0,
                quality = 0.92
            )

            store.appendHrvRmssd(
                rmssdMs = 39.0,
                rrCount = 40,
                source = "sensor_type_heart_beat",
                atMs = futureAtMs,
                rawRrCount = 42,
                rejectedRrCount = 2,
                lowConfidenceRrCount = 0,
                windowMs = 45_000.0,
                windowStartMs = futureAtMs - 45_000L,
                windowEndMs = futureAtMs,
                meanHeartRateBpm = 75.0,
                quality = 0.91
            )

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertTrue(latest.getBoolean("hrv_available"))
            assertEquals(42.0, latest.getDouble("hrv_rmssd_ms"), 0.001)
            assertEquals(acceptedAtMs, latest.getLong("hrv_at_ms"))
            assertEquals("accepted", latest.getString("hrv_sample_quality"))
            assertEquals("future_timestamp", latest.getString("hrv_rmssd_rejected_reason"))
            assertEquals(futureAtMs, latest.getLong("hrv_rmssd_rejected_sample_at_ms"))
            assertEquals("HRV 42 +0% q92%", latest.getString("hrv_presentation_line"))

            val rejected = healthEvents(root).single {
                it.optString("type") == "hrv_rmssd_rejected" &&
                    it.optString("reason") == "future_timestamp"
            }
            assertFalse(rejected.getBoolean("clears_accepted_hrv"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun lowerPriorityDuplicateHeartRateIsAuditedAsDeferred() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val firstAtMs = System.currentTimeMillis() - 1_000L

            store.appendHeartRate(
                bpm = 82.0,
                source = "health_services_measure",
                atMs = firstAtMs
            )
            store.appendHeartRate(
                bpm = 82.0,
                source = "sensor_type_heart_rate",
                atMs = firstAtMs + 50L
            )

            val events = healthEvents(root)
            val acceptedEvents = events.filter { it.optString("type") == "heart_rate" }
            val deferredEvents = events.filter { it.optString("type") == "heart_rate_deferred" }

            assertEquals(1, acceptedEvents.size)
            assertEquals(1, deferredEvents.size)
            val deferred = deferredEvents.single()
            assertEquals(firstAtMs + 50L, deferred.getLong("timestamp_ms"))
            assertEquals(82.0, deferred.getDouble("heart_rate_bpm"), 0.001)
            assertEquals("sensor_type_heart_rate", deferred.getString("source"))
            assertEquals("health_services_measure", deferred.getString("previous_source"))
            assertEquals(82.0, deferred.getDouble("previous_heart_rate_bpm"), 0.001)
            assertEquals(firstAtMs, deferred.getLong("previous_heart_rate_at_ms"))
            assertEquals("lower_priority_fresh_source", deferred.getString("reason"))
            assertFalse(deferred.getBoolean("updates_latest"))
            assertFalse(deferred.getBoolean("updates_baseline"))
            assertFalse(deferred.getBoolean("updates_rolling_window"))

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertEquals(82.0, latest.getDouble("heart_rate_bpm"), 0.001)
            assertEquals(firstAtMs, latest.getLong("heart_rate_at_ms"))
            assertEquals("health_services_measure", latest.getString("heart_rate_source"))
            assertEquals(1, latest.getInt("heart_rate_1m_samples"))
            assertEquals(1, latest.getInt("heart_rate_5m_samples"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun repeatedLowerPriorityHeartRateDeferralsAreThrottledForBatteryProfile() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val firstAtMs = System.currentTimeMillis() - 1_000L

            store.appendHeartRate(
                bpm = 82.0,
                source = "health_services_measure",
                atMs = firstAtMs
            )
            store.appendHeartRate(
                bpm = 82.0,
                source = "sensor_type_heart_rate",
                atMs = firstAtMs + 50L
            )
            store.appendHeartRate(
                bpm = 83.0,
                source = "sensor_type_heart_rate",
                atMs = firstAtMs + 100L
            )

            val events = healthEvents(root)
            val deferredEvents = events.filter { it.optString("type") == "heart_rate_deferred" }

            assertEquals(1, events.count { it.optString("type") == "heart_rate" })
            assertEquals(1, deferredEvents.size)
            assertEquals(firstAtMs + 50L, deferredEvents.single().getLong("timestamp_ms"))
            assertEquals("lower_priority_fresh_source", deferredEvents.single().getString("reason"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun higherPriorityDuplicateHeartRateUpgradesLatestWithoutJsonlChurn() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val firstAtMs = System.currentTimeMillis() - 1_000L

            store.appendHeartRate(
                bpm = 72.0,
                source = "sensor_type_heart_rate",
                atMs = firstAtMs
            )
            store.appendHeartRate(
                bpm = 72.0,
                source = "health_services_measure",
                accuracy = "ACCURACY_HIGH",
                atMs = firstAtMs + 50L
            )

            val events = healthEvents(root)
            assertEquals(1, events.count { it.optString("type") == "heart_rate" })
            assertFalse(events.any { it.optString("type") == "heart_rate_source_upgrade" })
            assertFalse(events.any { it.optString("type") == "heart_rate_deferred" })

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertEquals(72.0, latest.getDouble("heart_rate_bpm"), 0.001)
            assertEquals(firstAtMs + 50L, latest.getLong("heart_rate_at_ms"))
            assertEquals("health_services_measure", latest.getString("heart_rate_source"))
            assertEquals("ACCURACY_HIGH", latest.getString("heart_rate_accuracy"))
            assertEquals("accepted", latest.getString("heart_rate_sample_quality"))
            assertEquals(1, latest.getInt("heart_rate_1m_samples"))
            assertEquals(1, latest.getInt("heart_rate_5m_samples"))
            assertEquals(1, latest.getInt("heart_rate_baseline_samples"))
            assertTrue(latest.getBoolean("heart_rate_available"))
            assertEquals("health_services_measure", latest.getString("heart_rate_availability_source"))
            assertEquals(firstAtMs + 50L, latest.getLong("heart_rate_availability_at_ms"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rawHeartRateFallbackReplacesStaleHealthServicesPrimary() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val nowMs = System.currentTimeMillis()
            val staleMeasureAtMs = nowMs - HealthSignalFreshness.HEART_RATE_MS - 10_000L
            val rawAtMs = nowMs - 1_000L

            store.appendHeartRate(
                bpm = 88.0,
                source = "health_services_measure",
                atMs = staleMeasureAtMs
            )
            store.appendHeartRate(
                bpm = 92.0,
                source = "sensor_type_heart_rate",
                atMs = rawAtMs
            )

            val events = healthEvents(root)
            val acceptedEvents = events.filter { it.optString("type") == "heart_rate" }
            assertEquals(2, acceptedEvents.size)
            assertFalse(events.any { it.optString("type") == "heart_rate_deferred" })
            assertEquals("health_services_measure", acceptedEvents[0].getString("source"))
            assertEquals("sensor_type_heart_rate", acceptedEvents[1].getString("source"))

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertTrue(latest.getBoolean("heart_rate_available"))
            assertEquals(92.0, latest.getDouble("heart_rate_bpm"), 0.001)
            assertEquals(rawAtMs, latest.getLong("heart_rate_at_ms"))
            assertEquals("sensor_type_heart_rate", latest.getString("heart_rate_source"))
            assertEquals("accepted", latest.getString("heart_rate_sample_quality"))
            assertEquals("sensor_type_heart_rate", latest.getString("heart_rate_availability_source"))
            assertEquals("sample accepted", latest.getString("heart_rate_availability_reason"))
            assertEquals(rawAtMs, latest.getLong("heart_rate_availability_at_ms"))
            assertEquals("HR 92", latest.getString("heart_rate_presentation_visible_text"))
            assertEquals("Sensor HR", latest.getString("heart_rate_presentation_title"))
            assertEquals("accepted", latest.getString("heart_rate_presentation_state"))
            assertEquals(92.0, latest.getDouble("heart_rate_presentation_fresh_bpm"), 0.001)
            assertEquals(1, latest.getInt("heart_rate_1m_samples"))
            assertEquals(2, latest.getInt("heart_rate_5m_samples"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun motionSummaryLogsAccelerometerMovementAndFeedsMovementContext() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val source = "android_accelerometer_motion"

            store.appendMotionSummary(
                source = source,
                atMs = 100_000L,
                windowStartMs = 40_000L,
                windowDurationMs = 60_000L,
                sampleCount = 120,
                sampleRateHz = 2.0,
                meanMagnitudeG = 1.01,
                stdMagnitudeG = 0.08,
                minMagnitudeG = 0.92,
                maxMagnitudeG = 1.21,
                maxDeltaG = 0.22,
                meanXG = 0.04,
                meanYG = 0.10,
                meanZG = 1.00,
                stdXG = 0.03,
                stdYG = 0.06,
                stdZG = 0.04,
                activeReason = "std_and_delta",
                active = true
            )

            val events = healthEvents(root)
            val event = events.single { it.optString("type") == "motion_summary" }
            assertEquals(source, event.getString("source"))
            assertEquals(120, event.getInt("sample_count"))
            assertEquals(2.0, event.getDouble("sample_rate_hz"), 0.001)
            assertEquals(0.08, event.getDouble("std_magnitude_g"), 0.001)
            assertEquals(0.92, event.getDouble("min_magnitude_g"), 0.001)
            assertEquals(1.21, event.getDouble("max_magnitude_g"), 0.001)
            assertEquals(0.04, event.getDouble("mean_x_g"), 0.001)
            assertEquals(0.10, event.getDouble("mean_y_g"), 0.001)
            assertEquals(1.00, event.getDouble("mean_z_g"), 0.001)
            assertEquals(0.03, event.getDouble("std_x_g"), 0.001)
            assertEquals(0.06, event.getDouble("std_y_g"), 0.001)
            assertEquals(0.04, event.getDouble("std_z_g"), 0.001)
            assertEquals("std_and_delta", event.getString("active_reason"))
            assertTrue(event.getBoolean("movement_active"))
            assertEquals(1, event.getInt("motion_summary_active_count"))
            assertEquals(40_000L, event.getLong("motion_summary_active_streak_start_ms"))
            assertEquals(60_000L, event.getLong("motion_summary_active_streak_duration_ms"))

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertTrue(latest.getBoolean("motion_summary_active"))
            assertEquals(source, latest.getString("motion_summary_source"))
            assertEquals(2.0, latest.getDouble("motion_summary_sample_rate_hz"), 0.001)
            assertEquals(0.92, latest.getDouble("motion_summary_min_magnitude_g"), 0.001)
            assertEquals(1.21, latest.getDouble("motion_summary_max_magnitude_g"), 0.001)
            assertEquals(0.04, latest.getDouble("motion_summary_mean_x_g"), 0.001)
            assertEquals(0.10, latest.getDouble("motion_summary_mean_y_g"), 0.001)
            assertEquals(1.00, latest.getDouble("motion_summary_mean_z_g"), 0.001)
            assertEquals(0.03, latest.getDouble("motion_summary_std_x_g"), 0.001)
            assertEquals(0.06, latest.getDouble("motion_summary_std_y_g"), 0.001)
            assertEquals(0.04, latest.getDouble("motion_summary_std_z_g"), 0.001)
            assertEquals("std_and_delta", latest.getString("motion_summary_active_reason"))
            assertEquals(1, latest.getInt("motion_summary_active_count"))
            assertEquals(40_000L, latest.getLong("motion_summary_active_streak_start_ms"))
            assertEquals(60_000L, latest.getLong("motion_summary_active_streak_duration_ms"))
            assertEquals("USER_ACTIVITY_ACTIVE", latest.getString("activity_state"))
            assertEquals(source, latest.getString("activity_source"))
            assertFalse(latest.getBoolean("movement_active"))
            assertFalse(latest.has("movement_source"))

            store.appendMotionSummary(
                source = source,
                atMs = 170_000L,
                windowStartMs = 110_000L,
                windowDurationMs = 60_000L,
                sampleCount = 120,
                meanMagnitudeG = 1.03,
                stdMagnitudeG = 0.09,
                maxDeltaG = 0.24,
                activeReason = "std_and_delta",
                active = true
            )

            val sustainedLatest = JSONObject(File(root, "status/health_latest.json").readText())
            assertTrue(sustainedLatest.getBoolean("motion_summary_active"))
            assertEquals(2, sustainedLatest.getInt("motion_summary_active_count"))
            assertEquals(40_000L, sustainedLatest.getLong("motion_summary_active_streak_start_ms"))
            assertEquals(130_000L, sustainedLatest.getLong("motion_summary_active_streak_duration_ms"))

            store.appendMotionSummary(
                source = source,
                atMs = 240_000L,
                windowStartMs = 180_000L,
                windowDurationMs = 60_000L,
                sampleCount = 120,
                meanMagnitudeG = 1.0,
                stdMagnitudeG = 0.01,
                maxDeltaG = 0.02,
                active = false
            )

            val inactiveLatest = JSONObject(File(root, "status/health_latest.json").readText())
            assertFalse(inactiveLatest.getBoolean("motion_summary_active"))
            assertEquals(0, inactiveLatest.getInt("motion_summary_active_count"))
            assertEquals(0L, inactiveLatest.getLong("motion_summary_active_streak_duration_ms"))
            assertFalse(inactiveLatest.has("motion_summary_active_streak_start_ms"))
            assertEquals("USER_ACTIVITY_STILL", inactiveLatest.getString("activity_state"))
            assertFalse(inactiveLatest.getBoolean("movement_active"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun malformedHeartRateMemoryDoesNotPairLatestBpmWithStalePrefsTimestamp() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val context = TestContext(root)
            val store = HealthMetricsStore(context)
            val firstAtMs = System.currentTimeMillis() - 30_000L
            val freshAtMs = firstAtMs + 1_000L

            store.appendHeartRate(
                bpm = 82.0,
                source = "health_services_measure",
                atMs = firstAtMs
            )
            context.getSharedPreferences("health_metrics", Context.MODE_PRIVATE)
                .edit()
                .remove("last_hr_sample_bpm")
                .putLong("last_hr_sample_at_ms", firstAtMs + 10_000L)
                .putString("last_hr_sample_source", "health_services_measure")
                .apply()

            store.appendHeartRate(
                bpm = 84.0,
                source = "health_services_measure",
                atMs = freshAtMs
            )

            val events = healthEvents(root)
            assertEquals(2, events.count { it.optString("type") == "heart_rate" })
            assertFalse(
                events.any {
                    it.optString("type") == "heart_rate_rejected" &&
                        it.optString("reason") == "out_of_order_timestamp"
                }
            )

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertEquals(84.0, latest.getDouble("heart_rate_bpm"), 0.001)
            assertEquals(freshAtMs, latest.getLong("heart_rate_at_ms"))
            assertEquals("health_services_measure", latest.getString("heart_rate_source"))
            assertEquals("accepted", latest.getString("heart_rate_sample_quality"))
            assertEquals(2, latest.getInt("heart_rate_1m_samples"))
            assertEquals(2, latest.getInt("heart_rate_5m_samples"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun malformedHeartRateMemoryDoesNotPromoteRawDuplicateWhenPrefsSourceMissing() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val context = TestContext(root)
            val store = HealthMetricsStore(context)
            val firstAtMs = System.currentTimeMillis() - 1_000L

            store.appendHeartRate(
                bpm = 82.0,
                source = "health_services_measure",
                atMs = firstAtMs
            )
            context.getSharedPreferences("health_metrics", Context.MODE_PRIVATE)
                .edit()
                .remove("last_hr_sample_source")
                .apply()

            store.appendHeartRate(
                bpm = 82.0,
                source = "sensor_type_heart_rate",
                atMs = firstAtMs + 50L
            )

            val events = healthEvents(root)
            assertEquals(1, events.count { it.optString("type") == "heart_rate" })
            assertEquals(1, events.count { it.optString("type") == "heart_rate_deferred" })
            assertFalse(events.any { it.optString("type") == "heart_rate_source_upgrade" })

            val deferred = events.single { it.optString("type") == "heart_rate_deferred" }
            assertEquals("lower_priority_fresh_source", deferred.getString("reason"))
            assertEquals("sensor_type_heart_rate", deferred.getString("source"))
            assertEquals("health_services_measure", deferred.getString("previous_source"))
            assertEquals(82.0, deferred.getDouble("previous_heart_rate_bpm"), 0.001)
            assertEquals(firstAtMs, deferred.getLong("previous_heart_rate_at_ms"))

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertEquals(82.0, latest.getDouble("heart_rate_bpm"), 0.001)
            assertEquals(firstAtMs, latest.getLong("heart_rate_at_ms"))
            assertEquals("health_services_measure", latest.getString("heart_rate_source"))
            assertEquals(1, latest.getInt("heart_rate_1m_samples"))
            assertEquals(1, latest.getInt("heart_rate_5m_samples"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun malformedLatestRejectedHeartRateDoesNotBlockFreshAcceptedSample() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val staleAtMs = System.currentTimeMillis() - 20_000L
            val freshAtMs = staleAtMs - 1_000L
            File(root, "status").mkdirs()
            File(root, "status/health_latest.json").writeText(
                JSONObject().apply {
                    put("status", "tracking")
                    put("heart_rate_available", true)
                    put("heart_rate_bpm", 82.0)
                    put("heart_rate_at_ms", staleAtMs)
                    put("heart_rate_source", "health_services_measure")
                    put("heart_rate_sample_quality", "no_sensor_contact")
                    put("heart_rate_rejected_reason", "no_sensor_contact")
                }.toString()
            )

            val store = HealthMetricsStore(TestContext(root))
            store.appendHeartRate(
                bpm = 84.0,
                source = "health_services_measure",
                atMs = freshAtMs
            )

            val events = healthEvents(root)
            assertEquals(1, events.count { it.optString("type") == "heart_rate" })
            assertFalse(
                events.any {
                    it.optString("type") == "heart_rate_rejected" &&
                        it.optString("reason") == "out_of_order_timestamp"
                }
            )

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertEquals(84.0, latest.getDouble("heart_rate_bpm"), 0.001)
            assertEquals(freshAtMs, latest.getLong("heart_rate_at_ms"))
            assertEquals("health_services_measure", latest.getString("heart_rate_source"))
            assertEquals("accepted", latest.getString("heart_rate_sample_quality"))
            assertEquals(1, latest.getInt("heart_rate_1m_samples"))
            assertEquals(1, latest.getInt("heart_rate_5m_samples"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun lowerPriorityRejectedHeartRateDoesNotClearFreshPrimaryHr() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val nowMs = System.currentTimeMillis()
            val firstAtMs = nowMs - 30_000L
            val rejectedAtMs = nowMs - 1_000L

            store.appendHeartRate(
                bpm = 82.0,
                source = "health_services_measure",
                atMs = firstAtMs
            )
            store.appendHeartRate(
                bpm = 78.0,
                source = "sensor_type_heart_rate",
                accuracy = "NO_CONTACT",
                atMs = rejectedAtMs
            )

            val events = healthEvents(root)
            assertEquals(1, events.count { it.optString("type") == "heart_rate" })
            val rejected = events.single { it.optString("type") == "heart_rate_rejected" }
            assertEquals(rejectedAtMs, rejected.getLong("timestamp_ms"))
            assertEquals("sensor_type_heart_rate", rejected.getString("source"))
            assertEquals("no_sensor_contact", rejected.getString("reason"))
            assertFalse(rejected.has("heart_rate_bpm"))
            assertEquals("NO_CONTACT", rejected.getString("accuracy"))

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertEquals(82.0, latest.getDouble("heart_rate_bpm"), 0.001)
            assertEquals(firstAtMs, latest.getLong("heart_rate_at_ms"))
            assertEquals("health_services_measure", latest.getString("heart_rate_source"))
            assertEquals("accepted", latest.getString("heart_rate_sample_quality"))
            assertEquals("no_sensor_contact", latest.getString("heart_rate_rejected_reason"))
            assertEquals("sensor_type_heart_rate", latest.getString("heart_rate_rejected_source"))
            assertEquals("NO_CONTACT", latest.getString("heart_rate_rejected_accuracy"))
            assertFalse(latest.has("heart_rate_rejected_bpm"))
            assertEquals(1, latest.getInt("heart_rate_1m_samples"))
            assertEquals(1, latest.getInt("heart_rate_5m_samples"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun dailyMetricValidationRejectsBadShapeBeforeMovementCanUseIt() {
        assertNull(dailyMetricRejectionReason("steps_daily", 1200.0, atMs = 100_000L, nowMs = 100_000L))
        assertEquals("unknown_metric", dailyMetricRejectionReason("floors_daily", 12.0, atMs = 100_000L, nowMs = 100_000L))
        assertEquals("non_finite_value", dailyMetricRejectionReason("steps_daily", Double.NaN, atMs = 100_000L, nowMs = 100_000L))
        assertEquals("negative_value", dailyMetricRejectionReason("distance_daily_m", -1.0, atMs = 100_000L, nowMs = 100_000L))
        assertEquals("missing_timestamp", dailyMetricRejectionReason("calories_daily", 120.0, atMs = 0L, nowMs = 100_000L))
        assertEquals("future_timestamp", dailyMetricRejectionReason("steps_daily", 1200.0, atMs = 106_000L, nowMs = 100_000L))
        assertEquals(
            "out_of_order_timestamp",
            dailyMetricRejectionReason(
                "steps_daily",
                1180.0,
                atMs = 99_000L,
                nowMs = 100_000L,
                latestAcceptedAtMs = 100_000L
            )
        )
        assertNull(
            dailyMetricRejectionReason(
                "steps_daily",
                1210.0,
                atMs = 100_000L,
                nowMs = 100_000L,
                latestAcceptedAtMs = 100_000L
            )
        )
    }

    @Test
    fun batteryProfileSkipsSmallDailyMetricUpdatesInsideHourButKeepsHourlyTotals() {
        val root = Files.createTempDirectory("health-store-daily-metric-battery").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val firstAtMs = System.currentTimeMillis() -
                RecorderBatteryLifePolicy.DAILY_METRIC_MIN_UPDATE_INTERVAL_MS -
                120_000L

            store.appendDailyMetric(
                name = "steps_daily",
                value = 100.0,
                source = "health_services_passive",
                atMs = firstAtMs
            )
            store.appendDailyMetric(
                name = "steps_daily",
                value = 105.0,
                source = "health_services_passive",
                atMs = firstAtMs + 30_000L
            )
            store.appendDailyMetric(
                name = "steps_daily",
                value = 120.0,
                source = "health_services_passive",
                atMs = firstAtMs + 45_000L
            )
            store.appendDailyMetric(
                name = "steps_daily",
                value = 125.0,
                source = "health_services_passive",
                atMs = firstAtMs + RecorderBatteryLifePolicy.DAILY_METRIC_MIN_UPDATE_INTERVAL_MS + 1_000L
            )
            store.appendDailyMetric(
                name = "steps_daily",
                value = 350.0,
                source = "health_services_passive",
                atMs = firstAtMs + RecorderBatteryLifePolicy.DAILY_METRIC_MIN_UPDATE_INTERVAL_MS + 2_000L
            )

            val events = healthEvents(root)
            assertEquals(2, events.count { it.optString("type") == "daily_metric" })
            assertFalse(events.any { it.optString("type") == "daily_metric_rejected" })

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertEquals(125.0, latest.getDouble("steps_daily"), 0.001)
            assertEquals(
                firstAtMs + RecorderBatteryLifePolicy.DAILY_METRIC_MIN_UPDATE_INTERVAL_MS + 1_000L,
                latest.getLong("steps_daily_at_ms")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun batteryProfileAcceptsSignificantDailyMetricDeltaInsideHourForMovementRate() {
        val root = Files.createTempDirectory("health-store-daily-metric-movement-rate").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val firstAtMs = System.currentTimeMillis() -
                RecorderBatteryLifePolicy.DAILY_METRIC_MIN_UPDATE_INTERVAL_MS -
                120_000L
            val secondAtMs = firstAtMs + 10 * 60 * 1000L

            store.appendDailyMetric(
                name = "distance_daily_m",
                value = 1_000.0,
                source = "health_services_passive",
                atMs = firstAtMs
            )
            store.appendDailyMetric(
                name = "distance_daily_m",
                value = 1_600.0,
                source = "health_services_passive",
                atMs = secondAtMs
            )

            val allEvents = healthEvents(root)
            val metricEvents = allEvents.filter { it.optString("type") == "daily_metric" }
            assertEquals(2, metricEvents.size)
            assertFalse(allEvents.any { it.optString("type") == "daily_metric_rejected" })

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertEquals(1_600.0, latest.getDouble("distance_daily_m"), 0.001)
            assertEquals(secondAtMs, latest.getLong("distance_daily_m_at_ms"))
            assertEquals(600.0, latest.getDouble("distance_delta_m"), 0.001)
            assertEquals(10 * 60 * 1000L, latest.getLong("distance_delta_window_ms"))
            assertEquals(60.0, latest.getDouble("distance_m_per_min"), 0.001)
            assertEquals(secondAtMs, latest.getLong("distance_m_per_min_at_ms"))
            assertTrue(latest.getBoolean("movement_active"))
            assertEquals(secondAtMs, latest.getLong("movement_at_ms"))
            assertEquals("distance_m_per_min", latest.getString("movement_source"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun batteryProfileThrottlesRepeatedRejectedDailyMetricDiagnostics() {
        val root = Files.createTempDirectory("health-store-daily-metric-rejected-battery").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val firstAtMs = System.currentTimeMillis() -
                RecorderBatteryLifePolicy.REJECTED_DAILY_METRIC_DIAGNOSTIC_MIN_INTERVAL_MS -
                60_000L
            val withinThrottleAtMs = firstAtMs + 1_000L
            val afterThrottleAtMs = firstAtMs +
                RecorderBatteryLifePolicy.REJECTED_DAILY_METRIC_DIAGNOSTIC_MIN_INTERVAL_MS +
                1_000L

            store.appendDailyMetric(
                name = "steps_daily",
                value = Double.NaN,
                source = "health_services_passive",
                atMs = firstAtMs
            )
            store.appendDailyMetric(
                name = "steps_daily",
                value = Double.NaN,
                source = "health_services_passive",
                atMs = withinThrottleAtMs
            )
            store.appendDailyMetric(
                name = "steps_daily",
                value = Double.NaN,
                source = "health_services_passive",
                atMs = afterThrottleAtMs
            )

            val rejected = healthEvents(root).filter { it.optString("type") == "daily_metric_rejected" }
            assertEquals(2, rejected.size)
            assertEquals(listOf(firstAtMs, afterThrottleAtMs), rejected.map { it.getLong("timestamp_ms") })
            assertTrue(rejected.all { it.getString("reason") == "non_finite_value" })

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertEquals("steps_daily", latest.getString("daily_metric_rejected_metric"))
            assertEquals("non_finite_value", latest.getString("daily_metric_rejected_reason"))
            assertEquals(afterThrottleAtMs, latest.getLong("daily_metric_rejected_at_ms"))
            assertFalse(latest.has("daily_metric_rejected_value"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun batteryProfileThrottlesFrequentHeartRateSamplesButKeepsAttentionUpdates() {
        val root = Files.createTempDirectory("health-store-heart-rate-battery").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val firstAtMs = System.currentTimeMillis() -
                (2 * RecorderBatteryLifePolicy.HEART_RATE_MIN_UPDATE_INTERVAL_MS) -
                180_000L

            store.appendHeartRate(
                bpm = 80.0,
                source = "health_services_passive",
                accuracy = "ACCURACY_HIGH",
                atMs = firstAtMs
            )
            store.appendHeartRate(
                bpm = 82.0,
                source = "health_services_passive",
                accuracy = "ACCURACY_HIGH",
                atMs = firstAtMs + 30_000L
            )
            store.appendHeartRate(
                bpm = 88.0,
                source = "health_services_passive",
                accuracy = "ACCURACY_HIGH",
                atMs = firstAtMs + 45_000L
            )
            store.appendHeartRate(
                bpm = 89.0,
                source = "health_services_passive",
                accuracy = "ACCURACY_HIGH",
                atMs = firstAtMs + 90_000L
            )
            store.appendHeartRate(
                bpm = 91.0,
                source = "health_services_passive",
                accuracy = "ACCURACY_HIGH",
                atMs = firstAtMs + RecorderBatteryLifePolicy.HEART_RATE_MIN_UPDATE_INTERVAL_MS + 45_000L
            )
            store.appendHeartRate(
                bpm = 101.0,
                source = "health_services_passive",
                accuracy = "ACCURACY_HIGH",
                atMs = firstAtMs + (2 * RecorderBatteryLifePolicy.HEART_RATE_MIN_UPDATE_INTERVAL_MS) + 50_000L
            )
            store.appendHeartRate(
                bpm = 102.0,
                source = "health_services_passive",
                accuracy = "ACCURACY_HIGH",
                atMs = firstAtMs + (2 * RecorderBatteryLifePolicy.HEART_RATE_MIN_UPDATE_INTERVAL_MS) + 80_000L
            )
            store.appendHeartRate(
                bpm = 103.0,
                source = "health_services_passive",
                accuracy = "ACCURACY_HIGH",
                atMs = firstAtMs + (2 * RecorderBatteryLifePolicy.HEART_RATE_MIN_UPDATE_INTERVAL_MS) + 115_000L
            )

            val events = healthEvents(root).filter { it.optString("type") == "heart_rate" }
            assertEquals(4, events.size)
            assertEquals(listOf(80.0, 89.0, 101.0, 103.0), events.map { it.getDouble("heart_rate_bpm") })

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertEquals(103.0, latest.getDouble("heart_rate_bpm"), 0.001)
            assertEquals(
                firstAtMs + (2 * RecorderBatteryLifePolicy.HEART_RATE_MIN_UPDATE_INTERVAL_MS) + 115_000L,
                latest.getLong("heart_rate_at_ms")
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun batteryProfileKeepsHeartRateThresholdCrossingsImmediate() {
        val root = Files.createTempDirectory("health-store-heart-rate-thresholds").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val firstAtMs = System.currentTimeMillis() - 1_200_000L
            listOf(
                99.0 to 0L,
                100.0 to 10_000L,
                109.0 to 70_000L,
                110.0 to 80_000L,
                119.0 to 140_000L,
                120.0 to 150_000L
            ).forEach { (bpm, offsetMs) ->
                store.appendHeartRate(
                    bpm = bpm,
                    source = "health_services_passive",
                    accuracy = "ACCURACY_HIGH",
                    atMs = firstAtMs + offsetMs
                )
            }

            val events = healthEvents(root).filter { it.optString("type") == "heart_rate" }
            assertEquals(
                listOf(99.0, 100.0, 109.0, 110.0, 119.0, 120.0),
                events.map { it.getDouble("heart_rate_bpm") }
            )

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertEquals(120.0, latest.getDouble("heart_rate_bpm"), 0.001)
            assertEquals("HR 120", latest.getString("heart_rate_presentation_visible_text"))
            latest.put("recording", true)
            val status = ClawHarkStatus.fromJson(latest.toString())
            val decision = WatchFaceDecisionSelector.select(status, AgentFacePayload.EMPTY, firstAtMs + 150_000L)
            assertEquals("heart_rate_critical", decision.dynamicCandidate!!.mode)
            assertEquals("heart_rate_critical", decision.selectedDynamicFace!!.mode)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun batteryProfileThrottlesRepeatedRejectedHeartRateDiagnostics() {
        val root = Files.createTempDirectory("health-store-heart-rate-rejected-battery").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val firstAtMs = System.currentTimeMillis() -
                RecorderBatteryLifePolicy.REJECTED_HEART_RATE_DIAGNOSTIC_MIN_INTERVAL_MS -
                60_000L
            val withinThrottleAtMs = firstAtMs + 1_000L
            val afterThrottleAtMs = firstAtMs +
                RecorderBatteryLifePolicy.REJECTED_HEART_RATE_DIAGNOSTIC_MIN_INTERVAL_MS +
                1_000L

            store.appendHeartRate(
                bpm = 82.0,
                source = "sensor_type_heart_rate",
                accuracy = "NO_CONTACT",
                atMs = firstAtMs
            )
            store.appendHeartRate(
                bpm = 84.0,
                source = "sensor_type_heart_rate",
                accuracy = "NO_CONTACT",
                atMs = withinThrottleAtMs
            )
            store.appendHeartRate(
                bpm = 86.0,
                source = "sensor_type_heart_rate",
                accuracy = "NO_CONTACT",
                atMs = afterThrottleAtMs
            )

            val rejected = healthEvents(root).filter { it.optString("type") == "heart_rate_rejected" }
            assertEquals(2, rejected.size)
            assertEquals(listOf(firstAtMs, afterThrottleAtMs), rejected.map { it.getLong("timestamp_ms") })
            assertTrue(rejected.all { it.getString("reason") == "no_sensor_contact" })
            assertFalse(healthEvents(root).any { it.optString("type") == "heart_rate" })

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertEquals("sensor_type_heart_rate", latest.getString("heart_rate_rejected_source"))
            assertEquals("no_sensor_contact", latest.getString("heart_rate_rejected_reason"))
            assertEquals(afterThrottleAtMs, latest.getLong("heart_rate_rejected_at_ms"))
            assertEquals(afterThrottleAtMs, latest.getLong("heart_rate_rejected_sample_at_ms"))
            assertFalse(latest.has("heart_rate_bpm"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun batteryProfileThrottlesRepeatedAvailabilityDiagnosticsAndForcedStress() {
        val root = Files.createTempDirectory("health-store-availability-battery").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val firstAtMs = System.currentTimeMillis() -
                RecorderBatteryLifePolicy.AVAILABILITY_DIAGNOSTIC_MIN_INTERVAL_MS -
                60_000L
            val withinThrottleAtMs = firstAtMs + 1_000L
            val interleavedAtMs = firstAtMs + 2_000L
            val repeatedAfterInterleavedAtMs = firstAtMs + 3_000L
            val changedReasonAtMs = firstAtMs + 4_000L
            val afterThrottleAtMs = firstAtMs +
                RecorderBatteryLifePolicy.AVAILABILITY_DIAGNOSTIC_MIN_INTERVAL_MS +
                1_000L

            store.appendAvailability(
                metric = "heart_rate",
                available = false,
                source = "health_services_measure",
                reason = "UNAVAILABLE",
                atMs = firstAtMs
            )
            store.appendAvailability(
                metric = "heart_rate",
                available = false,
                source = "health_services_measure",
                reason = "UNAVAILABLE",
                atMs = withinThrottleAtMs
            )
            store.appendAvailability(
                metric = "hrv_rmssd",
                available = false,
                source = "android_sensor_manager",
                reason = "waiting for beat events",
                atMs = interleavedAtMs
            )
            store.appendAvailability(
                metric = "heart_rate",
                available = false,
                source = "health_services_measure",
                reason = "UNAVAILABLE",
                atMs = repeatedAfterInterleavedAtMs
            )
            store.appendAvailability(
                metric = "heart_rate",
                available = false,
                source = "health_services_measure",
                reason = "UNAVAILABLE_DEVICE_OFF_BODY",
                atMs = changedReasonAtMs
            )
            store.appendAvailability(
                metric = "heart_rate",
                available = false,
                source = "health_services_measure",
                reason = "UNAVAILABLE",
                atMs = afterThrottleAtMs
            )

            val events = healthEvents(root)
            val availability = events.filter { it.optString("type") == "availability" }
            assertEquals(4, availability.size)
            assertEquals(
                listOf(firstAtMs, interleavedAtMs, changedReasonAtMs, afterThrottleAtMs),
                availability.map { it.getLong("timestamp_ms") }
            )
            assertEquals(
                listOf("heart_rate", "hrv_rmssd", "heart_rate", "heart_rate"),
                availability.map { it.getString("metric") }
            )
            assertEquals(
                listOf("UNAVAILABLE", "waiting for beat events", "UNAVAILABLE_DEVICE_OFF_BODY", "UNAVAILABLE"),
                availability.map { it.getString("reason") }
            )

            val stressEvents = events.filter { it.optString("type") == "stress" }
            assertEquals(4, stressEvents.size)
            assertEquals(
                availability.map { it.getLong("timestamp_ms") },
                stressEvents.map { it.getLong("timestamp_ms") }
            )

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertEquals("health_services_measure", latest.getString("heart_rate_availability_source"))
            assertEquals("UNAVAILABLE", latest.getString("heart_rate_availability_reason"))
            assertEquals(afterThrottleAtMs, latest.getLong("heart_rate_availability_at_ms"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun passiveActivityValidationRejectsBlankAndInvalidClocks() {
        assertNull(passiveActivityRejectionReason("USER_ACTIVITY_ACTIVE", atMs = 100_000L, nowMs = 100_000L))
        assertEquals("missing_activity_state", passiveActivityRejectionReason("", atMs = 100_000L, nowMs = 100_000L))
        assertEquals("missing_timestamp", passiveActivityRejectionReason("USER_ACTIVITY_ACTIVE", atMs = 0L, nowMs = 100_000L))
        assertEquals("future_timestamp", passiveActivityRejectionReason("USER_ACTIVITY_EXERCISE", atMs = 106_000L, nowMs = 100_000L))
        assertEquals(
            "out_of_order_timestamp",
            passiveActivityRejectionReason(
                "USER_ACTIVITY_EXERCISE",
                atMs = 99_000L,
                nowMs = 100_000L,
                latestAcceptedAtMs = 100_000L
            )
        )
        assertNull(
            passiveActivityRejectionReason(
                "USER_ACTIVITY_ACTIVE",
                atMs = 100_000L,
                nowMs = 100_000L,
                latestAcceptedAtMs = 100_000L
            )
        )
    }

    @Test
    fun batteryProfileThrottlesRepeatedPassiveActivityCallbacksButKeepsStateChanges() {
        val root = Files.createTempDirectory("health-store-activity-battery").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val firstAtMs = System.currentTimeMillis() -
                RecorderBatteryLifePolicy.PASSIVE_ACTIVITY_MIN_UPDATE_INTERVAL_MS -
                180_000L

            store.appendActivity(
                state = "USER_ACTIVITY_ACTIVE",
                exerciseType = null,
                source = "health_services_passive",
                atMs = firstAtMs
            )
            store.appendActivity(
                state = "USER_ACTIVITY_ACTIVE",
                exerciseType = null,
                source = "health_services_passive",
                atMs = firstAtMs + 60_000L
            )
            store.appendActivity(
                state = "USER_ACTIVITY_EXERCISE",
                exerciseType = "BIKING",
                source = "health_services_passive",
                atMs = firstAtMs + 120_000L
            )
            store.appendActivity(
                state = "USER_ACTIVITY_EXERCISE",
                exerciseType = "BIKING",
                source = "health_services_passive",
                atMs = firstAtMs + 180_000L
            )
            val afterThrottleAtMs = firstAtMs +
                RecorderBatteryLifePolicy.PASSIVE_ACTIVITY_MIN_UPDATE_INTERVAL_MS +
                120_000L
            store.appendActivity(
                state = "USER_ACTIVITY_EXERCISE",
                exerciseType = "BIKING",
                source = "health_services_passive",
                atMs = afterThrottleAtMs
            )

            val events = healthEvents(root).filter { it.optString("type") == "user_activity" }
            assertEquals(3, events.size)
            assertEquals(
                listOf(firstAtMs, firstAtMs + 120_000L, afterThrottleAtMs),
                events.map { it.getLong("timestamp_ms") }
            )
            assertEquals(
                listOf("USER_ACTIVITY_ACTIVE", "USER_ACTIVITY_EXERCISE", "USER_ACTIVITY_EXERCISE"),
                events.map { it.getString("activity_state") }
            )
            assertFalse(events.first().has("exercise_type"))
            assertEquals("BIKING", events[1].getString("exercise_type"))
            assertEquals("BIKING", events[2].getString("exercise_type"))

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertEquals("USER_ACTIVITY_EXERCISE", latest.getString("activity_state"))
            assertEquals("BIKING", latest.getString("exercise_type"))
            assertEquals(afterThrottleAtMs, latest.getLong("activity_at_ms"))
            assertTrue(latest.getBoolean("passive_activity_available"))
            assertEquals("sample accepted", latest.getString("passive_activity_availability_reason"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun batteryProfileThrottlesRepeatedRejectedPassiveActivityDiagnostics() {
        val root = Files.createTempDirectory("health-store-activity-rejected-battery").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val firstAtMs = System.currentTimeMillis() -
                RecorderBatteryLifePolicy.REJECTED_ACTIVITY_DIAGNOSTIC_MIN_INTERVAL_MS -
                60_000L
            val withinThrottleAtMs = firstAtMs + 1_000L
            val afterThrottleAtMs = firstAtMs +
                RecorderBatteryLifePolicy.REJECTED_ACTIVITY_DIAGNOSTIC_MIN_INTERVAL_MS +
                1_000L

            store.appendActivity("", null, source = "health_services_passive", atMs = firstAtMs)
            store.appendActivity("", null, source = "health_services_passive", atMs = withinThrottleAtMs)
            store.appendActivity("", null, source = "health_services_passive", atMs = afterThrottleAtMs)

            val rejected = healthEvents(root).filter { it.optString("type") == "user_activity_rejected" }
            assertEquals(2, rejected.size)
            assertEquals(listOf(firstAtMs, afterThrottleAtMs), rejected.map { it.getLong("timestamp_ms") })
            assertTrue(rejected.all { it.getString("reason") == "missing_activity_state" })
            assertTrue(rejected.all { it.getString("source") == "health_services_passive" })
            assertFalse(healthEvents(root).any { it.optString("type") == "user_activity" })

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertEquals("health_services_passive", latest.getString("user_activity_rejected_source"))
            assertEquals("missing_activity_state", latest.getString("user_activity_rejected_reason"))
            assertEquals(afterThrottleAtMs, latest.getLong("user_activity_rejected_at_ms"))
            assertEquals(afterThrottleAtMs, latest.getLong("user_activity_rejected_sample_at_ms"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectedHeartRateLatestFieldsOmitNonFiniteBpmButKeepDiagnostics() {
        val latest = JSONObject().apply {
            put("heart_rate_rejected_bpm", 158.0)
        }

        putRejectedHeartRateLatestFields(
            latest = latest,
            bpm = Double.NaN,
            atMs = 100_000L,
            sampleAtMs = 99_500L,
            source = "health_services_measure",
            accuracy = "ACCURACY_HIGH",
            quality = HeartRateSampleQuality.rejected(
                reason = "non_finite_value",
                previousBpm = 72.0,
                previousAtMs = 99_000L
            )
        )

        assertEquals("rejected", latest.getString("heart_rate_sample_quality"))
        assertFalse(latest.has("heart_rate_rejected_bpm"))
        assertEquals(100_000L, latest.getLong("heart_rate_rejected_at_ms"))
        assertEquals(99_500L, latest.getLong("heart_rate_rejected_sample_at_ms"))
        assertEquals("health_services_measure", latest.getString("heart_rate_rejected_source"))
        assertEquals("ACCURACY_HIGH", latest.getString("heart_rate_rejected_accuracy"))
        assertEquals("non_finite_value", latest.getString("heart_rate_rejected_reason"))
        assertEquals(72.0, latest.getDouble("heart_rate_rejected_previous_bpm"), 0.001)
        assertEquals(99_000L, latest.getLong("heart_rate_rejected_previous_at_ms"))

        val parsed = HealthMetricsLatest.fromJson(latest)
        assertNull(parsed.heartRateRejectedBpm)
        assertEquals("non_finite_value", parsed.heartRateRejectedReason)
    }

    @Test
    fun latestReaderDoesNotAttachRejectedSampleQualityToAcceptedVitals() {
        val parsed = HealthMetricsLatest.fromJson(
            JSONObject().apply {
                put("heart_rate_available", true)
                put("heart_rate_bpm", 96.0)
                put("heart_rate_at_ms", 99_000L)
                put("heart_rate_source", "health_services_measure")
                put("heart_rate_sample_quality", "rejected")
                put("heart_rate_rejected_reason", "abrupt_non_exercise_step")
                put("heart_rate_rejected_at_ms", 99_500L)
                put("hrv_available", true)
                put("hrv_source", "sensor_type_heart_beat")
                put("hrv_rmssd_ms", 42.0)
                put("hrv_at_ms", 99_000L)
                put("hrv_quality", 0.88)
                put("hrv_sample_quality", "low_quality")
                put("hrv_rmssd_rejected_reason", "low_quality")
                put("hrv_rmssd_rejected_at_ms", 99_500L)
            }
        )

        assertNull(parsed.heartRateBpm)
        assertEquals("rejected", parsed.heartRateSampleQuality)
        assertEquals("abrupt_non_exercise_step", parsed.heartRateRejectedReason)
        assertNull(parsed.hrvRmssdMs)
        assertEquals("low_quality", parsed.hrvSampleQuality)
        assertEquals("low_quality", parsed.hrvRmssdRejectedReason)
    }

    @Test
    fun latestSummaryDoesNotShowRejectedSampleQualityVitalsAsAccepted() {
        val summary = HealthMetricsLatest(
            heartRateBpm = 96.0,
            heartRateAtMs = 99_000L,
            heartRateSource = "health_services_measure",
            heartRateAvailable = true,
            heartRateSampleQuality = "low_accuracy",
            hrvRmssdMs = 42.0,
            hrvAtMs = 99_000L,
            hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
            hrvSampleQuality = "low_quality",
            hrvQuality = 0.88
        ).toSummary(nowMs = 100_000L)

        assertFalse(summary.contains("96 bpm"))
        assertFalse(summary.contains("HRV 42"))
        assertTrue(summary.contains("HR low accuracy"))
        assertTrue(summary.contains("HRV low quality"))
    }

    @Test
    fun noContactRejectedHeartRateClearsAcceptedCurrentSample() {
        val latest = JSONObject().apply {
            put("heart_rate_available", true)
            put("heart_rate_bpm", 82.0)
            put("heart_rate_at_ms", 99_000L)
            put("heart_rate_source", "health_services_measure")
            put("heart_rate_accuracy", "ACCURACY_HIGH")
            put("heart_rate_sample_quality", "accepted")
            put("heart_rate_1m_avg_bpm", 81.0)
            put("heart_rate_5m_avg_bpm", 80.0)
            put("heart_rate_1m_samples", 3)
            put("heart_rate_5m_samples", 8)
            put("hrv_available", true)
                put("hrv_source", "sensor_type_heart_beat")
            put("hrv_rmssd_ms", 42.0)
            put("hrv_at_ms", 99_000L)
            put("hrv_sample_quality", "accepted")
            put("hrv_quality", 0.88)
            put("hrv_window_ms", 45_000.0)
            put("hrv_mean_heart_rate_bpm", 82.0)
            put("hrv_sdnn_ms", 35.0)
            put("hrv_pnn50_pct", 18.0)
            put("hrv_1m_avg_ms", 41.0)
            put("hrv_5m_avg_ms", 44.0)
            put("hrv_1m_samples", 2)
            put("hrv_5m_samples", 6)
            put("hrv_baseline_rmssd_ms", 54.0)
            put("hrv_baseline_samples", 8)
        }
        val quality = HeartRateSampleQuality.rejected(
            reason = "no_sensor_contact",
            previousBpm = 82.0,
            previousAtMs = 99_000L
        )

        assertTrue(rejectedHeartRateClearsContactDependentVitals(quality.reason))
        assertTrue(rejectedHeartRateClearsAcceptedHeartRate(quality.reason))
        clearAcceptedContactDependentVitalsLatestFields(latest)
        putRejectedHeartRateLatestFields(
            latest = latest,
            bpm = 0.0,
            atMs = 100_000L,
            sampleAtMs = 100_000L,
            source = "health_services_measure",
            accuracy = "NO_CONTACT",
            quality = quality
        )

        assertFalse(latest.getBoolean("heart_rate_available"))
        assertFalse(latest.has("heart_rate_bpm"))
        assertFalse(latest.has("heart_rate_at_ms"))
        assertFalse(latest.has("heart_rate_source"))
        assertFalse(latest.has("heart_rate_1m_avg_bpm"))
        assertFalse(latest.has("heart_rate_5m_avg_bpm"))
        assertEquals(0, latest.getInt("heart_rate_1m_samples"))
        assertEquals(0, latest.getInt("heart_rate_5m_samples"))
        assertEquals("rejected", latest.getString("heart_rate_sample_quality"))
        assertEquals("no_sensor_contact", latest.getString("heart_rate_rejected_reason"))
        assertEquals("NO_CONTACT", latest.getString("heart_rate_rejected_accuracy"))
        assertFalse(latest.has("heart_rate_rejected_bpm"))
        assertFalse(latest.getBoolean("hrv_available"))
        assertFalse(latest.has("hrv_rmssd_ms"))
        assertFalse(latest.has("hrv_at_ms"))
        assertFalse(latest.has("hrv_quality"))
        assertFalse(latest.has("hrv_1m_avg_ms"))
        assertFalse(latest.has("hrv_5m_avg_ms"))
        assertEquals("unavailable", latest.getString("hrv_sample_quality"))
        assertEquals(0, latest.getInt("hrv_1m_samples"))
        assertEquals(0, latest.getInt("hrv_5m_samples"))
        assertEquals(54.0, latest.getDouble("hrv_baseline_rmssd_ms"), 0.001)

        val parsed = HealthMetricsLatest.fromJson(latest)
        assertNull(parsed.heartRateRejectedBpm)
        assertEquals("no_sensor_contact", parsed.heartRateRejectedReason)
    }

    @Test
    fun lowAccuracyRejectedHeartRateClearsAcceptedHeartRateButKeepsHrv() {
        val latest = JSONObject().apply {
            put("heart_rate_available", true)
            put("heart_rate_bpm", 82.0)
            put("heart_rate_at_ms", 99_000L)
            put("heart_rate_source", "health_services_measure")
            put("heart_rate_accuracy", "ACCURACY_HIGH")
            put("heart_rate_sample_quality", "accepted")
            put("heart_rate_1m_avg_bpm", 81.0)
            put("heart_rate_5m_avg_bpm", 80.0)
            put("heart_rate_1m_samples", 3)
            put("heart_rate_5m_samples", 8)
            put("hrv_available", true)
                put("hrv_source", "sensor_type_heart_beat")
            put("hrv_rmssd_ms", 42.0)
            put("hrv_at_ms", 99_000L)
            put("hrv_sample_quality", "accepted")
            put("hrv_quality", 0.88)
            put("hrv_1m_avg_ms", 41.0)
            put("hrv_5m_avg_ms", 44.0)
            put("hrv_1m_samples", 2)
            put("hrv_5m_samples", 6)
        }
        val quality = HeartRateSampleQuality.rejected(
            reason = "low_accuracy",
            previousBpm = 82.0,
            previousAtMs = 99_000L
        )

        assertFalse(rejectedHeartRateClearsContactDependentVitals(quality.reason))
        assertTrue(rejectedHeartRateClearsAcceptedHeartRate(quality.reason))
        clearAcceptedHeartRateLatestFields(latest)
        putRejectedHeartRateLatestFields(
            latest = latest,
            bpm = 91.0,
            atMs = 100_000L,
            sampleAtMs = 100_000L,
            source = "health_services_measure",
            accuracy = "ACCURACY_LOW",
            quality = quality
        )

        assertTrue(latest.getBoolean("heart_rate_available"))
        assertFalse(latest.has("heart_rate_bpm"))
        assertFalse(latest.has("heart_rate_at_ms"))
        assertFalse(latest.has("heart_rate_source"))
        assertEquals(0, latest.getInt("heart_rate_1m_samples"))
        assertEquals(0, latest.getInt("heart_rate_5m_samples"))
        assertEquals("rejected", latest.getString("heart_rate_sample_quality"))
        assertEquals("low_accuracy", latest.getString("heart_rate_rejected_reason"))
        assertEquals("ACCURACY_LOW", latest.getString("heart_rate_rejected_accuracy"))
        assertTrue(latest.getBoolean("hrv_available"))
        assertEquals(42.0, latest.getDouble("hrv_rmssd_ms"), 0.001)
        assertEquals(99_000L, latest.getLong("hrv_at_ms"))
        assertEquals(0.88, latest.getDouble("hrv_quality"), 0.001)
        assertEquals(2, latest.getInt("hrv_1m_samples"))
        assertEquals(6, latest.getInt("hrv_5m_samples"))
    }

    @Test
    fun unreliableHeartRateAccuracyClearsAcceptedHeartRateButArtifactJumpDoesNot() {
        assertFalse(rejectedHeartRateClearsContactDependentVitals("unreliable_accuracy"))
        assertTrue(rejectedHeartRateClearsAcceptedHeartRate("unreliable_accuracy"))
        assertFalse(rejectedHeartRateClearsContactDependentVitals("abrupt_non_exercise_step"))
        assertFalse(rejectedHeartRateClearsAcceptedHeartRate("abrupt_non_exercise_step"))
    }

    @Test
    fun corroboratedAbruptHeartRateUpdatesLatestAfterInitialArtifactRejection() {
        val root = Files.createTempDirectory("health-store").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))

            store.appendHeartRate(
                bpm = 72.0,
                source = "health_services_measure",
                atMs = 100_000L
            )
            store.appendHeartRate(
                bpm = 130.0,
                source = "health_services_measure",
                atMs = 105_000L
            )
            store.appendHeartRate(
                bpm = 132.0,
                source = "health_services_measure",
                atMs = 110_000L
            )

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertEquals(132.0, latest.getDouble("heart_rate_bpm"), 0.001)
            assertEquals(110_000L, latest.getLong("heart_rate_at_ms"))
            assertEquals("accepted_corroborated_abrupt_step", latest.getString("heart_rate_sample_quality"))
            assertEquals("abrupt_non_exercise_step", latest.getString("heart_rate_rejected_reason"))
            assertEquals(130.0, latest.getDouble("heart_rate_rejected_bpm"), 0.001)
            assertEquals(105_000L, latest.getLong("heart_rate_rejected_sample_at_ms"))

            val events = healthEvents(root)
            assertEquals(
                2,
                events.count { it.optString("type") == "heart_rate" }
            )
            val rejected = events.single { it.optString("type") == "heart_rate_rejected" }
            assertEquals("abrupt_non_exercise_step", rejected.getString("reason"))
            val corroborated = events.last { it.optString("type") == "heart_rate" }
            assertEquals("accepted_corroborated_abrupt_step", corroborated.getString("heart_rate_sample_quality"))
            assertEquals(132.0, corroborated.getDouble("heart_rate_bpm"), 0.001)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun rejectedDuplicateSourceUpgradeKeepsAcceptedHeartRateCurrent() {
        val latest = JSONObject().apply {
            put("heart_rate_available", true)
            put("passive_heart_rate_available", true)
            put("heart_rate_bpm", 92.0)
            put("heart_rate_at_ms", 100_000L)
            put("heart_rate_source", "health_services_passive")
            put("heart_rate_accuracy", "ACCURACY_HIGH")
            put("heart_rate_sample_quality", "accepted")
            put("heart_rate_baseline_bpm", 70.0)
            put("heart_rate_baseline_samples", 8)
            put("heart_rate_baseline_status", "accepted")
        }
        val duplicateDecision = heartRateDuplicateDecision(
            bpm = 92.0,
            atMs = 100_000L,
            source = "health_services_measure",
            previousBpm = 92.0,
            previousAtMs = 100_000L,
            previousSource = "health_services_passive"
        )
        val quality = HeartRateSampleQuality.rejected(
            reason = "low_accuracy",
            previousBpm = 92.0,
            previousAtMs = 100_000L
        )

        assertEquals(HeartRateDuplicateDecision.UpgradeSource, duplicateDecision)
        assertFalse(rejectedHeartRateClearsAcceptedHeartRateForSample(quality.reason, duplicateDecision))
        assertFalse(rejectedHeartRateMarksCurrentSampleRejected(duplicateDecision))
        putRejectedHeartRateLatestFields(
            latest = latest,
            bpm = 92.0,
            atMs = 101_000L,
            sampleAtMs = 100_000L,
            source = "health_services_measure",
            accuracy = "ACCURACY_LOW",
            quality = quality,
            markCurrentSampleRejected = rejectedHeartRateMarksCurrentSampleRejected(duplicateDecision)
        )

        assertEquals(92.0, latest.getDouble("heart_rate_bpm"), 0.001)
        assertEquals(100_000L, latest.getLong("heart_rate_at_ms"))
        assertEquals("health_services_passive", latest.getString("heart_rate_source"))
        assertEquals("ACCURACY_HIGH", latest.getString("heart_rate_accuracy"))
        assertEquals("accepted", latest.getString("heart_rate_sample_quality"))
        assertEquals("accepted", latest.getString("heart_rate_baseline_status"))
        assertEquals(92.0, latest.getDouble("heart_rate_rejected_bpm"), 0.001)
        assertEquals(101_000L, latest.getLong("heart_rate_rejected_at_ms"))
        assertEquals(100_000L, latest.getLong("heart_rate_rejected_sample_at_ms"))
        assertEquals("health_services_measure", latest.getString("heart_rate_rejected_source"))
        assertEquals("ACCURACY_LOW", latest.getString("heart_rate_rejected_accuracy"))
        assertEquals("low_accuracy", latest.getString("heart_rate_rejected_reason"))
    }

    @Test
    fun rejectedHrvLatestFieldsClearCurrentAcceptedRmssd() {
        val latest = JSONObject().apply {
            put("hrv_available", true)
                put("hrv_source", "sensor_type_heart_beat")
            put("hrv_rmssd_ms", 16.0)
            put("hrv_at_ms", 99_000L)
            put("hrv_sample_quality", "accepted")
            put("hrv_quality", 0.88)
            put("hrv_window_ms", 45_000.0)
            put("hrv_window_start_ms", 54_000L)
            put("hrv_window_end_ms", 99_000L)
            put("hrv_mean_heart_rate_bpm", 76.0)
            put("hrv_sdnn_ms", 22.0)
            put("hrv_pnn50_pct", 12.0)
            put("hrv_1m_avg_ms", 18.0)
            put("hrv_5m_avg_ms", 22.0)
            put("hrv_trend_ms_per_min", -2.4)
            put("hrv_1m_samples", 2)
            put("hrv_5m_samples", 6)
            put("hrv_clean_rr_count", 34)
            put("hrv_raw_rr_count", 36)
            put("hrv_rejected_rr_count", 2)
            put("hrv_low_confidence_rr_count", 1)
        }

        putRejectedHrvLatestFields(
            latest = latest,
            rmssdMs = null,
            atMs = 100_000L,
            reason = "insufficient_clean_rr",
            quality = 0.18,
            windowMs = 0.0,
            meanHeartRateBpm = null,
            cleanRrCount = 0,
            rawRrCount = 30,
            rejectedRrCount = 30,
            lowConfidenceRrCount = 30
        )

        assertFalse(latest.has("hrv_rmssd_ms"))
        assertFalse(latest.has("hrv_at_ms"))
        assertFalse(latest.has("hrv_quality"))
        assertFalse(latest.has("hrv_window_ms"))
        assertFalse(latest.has("hrv_window_start_ms"))
        assertFalse(latest.has("hrv_window_end_ms"))
        assertFalse(latest.has("hrv_mean_heart_rate_bpm"))
        assertFalse(latest.has("hrv_sdnn_ms"))
        assertFalse(latest.has("hrv_pnn50_pct"))
        assertFalse(latest.has("hrv_1m_avg_ms"))
        assertFalse(latest.has("hrv_5m_avg_ms"))
        assertFalse(latest.has("hrv_trend_ms_per_min"))
        assertEquals(0, latest.getInt("hrv_1m_samples"))
        assertEquals(0, latest.getInt("hrv_5m_samples"))
        assertEquals("insufficient_clean_rr", latest.getString("hrv_sample_quality"))
        assertEquals(0, latest.getInt("hrv_clean_rr_count"))
        assertEquals(0, latest.getInt("hrv_raw_rr_count"))
        assertEquals(0, latest.getInt("hrv_rejected_rr_count"))
        assertEquals(0, latest.getInt("hrv_low_confidence_rr_count"))
        assertFalse(latest.has("hrv_rmssd_rejected_ms"))
        assertEquals(100_000L, latest.getLong("hrv_rmssd_rejected_at_ms"))
        assertEquals(100_000L, latest.getLong("hrv_rmssd_rejected_sample_at_ms"))
        assertEquals("insufficient_clean_rr", latest.getString("hrv_rmssd_rejected_reason"))
        assertEquals(0.18, latest.getDouble("hrv_rmssd_rejected_quality"), 0.001)
        assertEquals(0.0, latest.getDouble("hrv_rmssd_rejected_window_ms"), 0.001)
        assertEquals(0, latest.getInt("hrv_rmssd_rejected_clean_rr_count"))
        assertEquals(30, latest.getInt("hrv_rmssd_rejected_raw_rr_count"))
        assertEquals(30, latest.getInt("hrv_rmssd_rejected_rr_count"))
        assertEquals(30, latest.getInt("hrv_rmssd_rejected_low_confidence_rr_count"))

        val parsed = HealthMetricsLatest.fromJson(latest)
        assertEquals(null, parsed.hrvRmssdMs)
        assertEquals(0L, parsed.hrvAtMs)
        assertEquals(true, parsed.hrvAvailable)
        assertEquals("insufficient_clean_rr", parsed.hrvSampleQuality)
        assertEquals(100_000L, parsed.hrvRmssdRejectedSampleAtMs)
        assertEquals("insufficient_clean_rr", parsed.hrvRmssdRejectedReason)
        assertFalse(parsed.hrvRmssdMs != null && HealthSignalFreshness.isHrvFresh(parsed.hrvAtMs, 100_000L))
    }

    @Test
    fun missingQualityRejectedHrvLatestFieldsClearCurrentAcceptedRmssd() {
        val latest = JSONObject().apply {
            put("hrv_available", true)
                put("hrv_source", "sensor_type_heart_beat")
            put("hrv_rmssd_ms", 16.0)
            put("hrv_at_ms", 99_000L)
            put("hrv_sample_quality", "accepted")
            put("hrv_quality", 0.88)
            put("hrv_window_ms", 45_000.0)
            put("hrv_mean_heart_rate_bpm", 76.0)
            put("hrv_1m_avg_ms", 18.0)
            put("hrv_5m_avg_ms", 22.0)
            put("hrv_trend_ms_per_min", -2.4)
            put("hrv_1m_samples", 2)
            put("hrv_5m_samples", 6)
            put("hrv_clean_rr_count", 34)
            put("hrv_raw_rr_count", 36)
            put("hrv_rejected_rr_count", 2)
            put("hrv_low_confidence_rr_count", 1)
        }

        putRejectedHrvLatestFields(
            latest = latest,
            rmssdMs = 14.0,
            atMs = 100_000L,
            reason = "missing_quality",
            quality = null,
            windowMs = 45_000.0,
            meanHeartRateBpm = 74.0,
            cleanRrCount = 32,
            rawRrCount = 36,
            rejectedRrCount = 4,
            lowConfidenceRrCount = 0
        )

        assertFalse(latest.has("hrv_rmssd_ms"))
        assertFalse(latest.has("hrv_at_ms"))
        assertFalse(latest.has("hrv_quality"))
        assertFalse(latest.has("hrv_1m_avg_ms"))
        assertFalse(latest.has("hrv_5m_avg_ms"))
        assertFalse(latest.has("hrv_trend_ms_per_min"))
        assertEquals("missing_quality", latest.getString("hrv_sample_quality"))
        assertEquals("missing_quality", latest.getString("hrv_rmssd_rejected_reason"))
        assertEquals(14.0, latest.getDouble("hrv_rmssd_rejected_ms"), 0.001)
        assertFalse(latest.has("hrv_rmssd_rejected_quality"))
        assertEquals(100_000L, latest.getLong("hrv_rmssd_rejected_at_ms"))
        assertEquals(100_000L, latest.getLong("hrv_rmssd_rejected_sample_at_ms"))
        assertEquals(0, latest.getInt("hrv_1m_samples"))
        assertEquals(0, latest.getInt("hrv_5m_samples"))

        val parsed = HealthMetricsLatest.fromJson(latest)
        assertNull(parsed.hrvRmssdMs)
        assertEquals(0L, parsed.hrvAtMs)
        assertEquals(true, parsed.hrvAvailable)
        assertEquals("missing_quality", parsed.hrvSampleQuality)
        assertEquals("missing_quality", parsed.hrvRmssdRejectedReason)
        assertNull(parsed.hrvRmssdRejectedQuality)
    }

    @Test
    fun rejectedHrvLatestFieldsSeparateDecisionSampleAndPreviousAcceptedWindow() {
        val latest = JSONObject().apply {
            put("hrv_rmssd_ms", 42.0)
            put("hrv_at_ms", 101_000L)
            put("hrv_5m_avg_ms", 44.0)
            put("hrv_5m_samples", 5)
        }

        putRejectedHrvLatestFields(
            latest = latest,
            rmssdMs = 18.0,
            atMs = 100_000L,
            sampleAtMs = 99_000L,
            reason = "out_of_order_timestamp",
            quality = 0.92,
            windowMs = 45_000.0,
            meanHeartRateBpm = 74.0,
            cleanRrCount = 40,
            rawRrCount = 42,
            rejectedRrCount = 2,
            lowConfidenceRrCount = 0,
            previousRmssdMs = 42.0,
            previousAtMs = 101_000L,
            clearAccepted = false
        )

        assertEquals(42.0, latest.getDouble("hrv_rmssd_ms"), 0.001)
        assertEquals(101_000L, latest.getLong("hrv_at_ms"))
        assertEquals(44.0, latest.getDouble("hrv_5m_avg_ms"), 0.001)
        assertEquals(5, latest.getInt("hrv_5m_samples"))
        assertEquals(100_000L, latest.getLong("hrv_rmssd_rejected_at_ms"))
        assertEquals(99_000L, latest.getLong("hrv_rmssd_rejected_sample_at_ms"))
        assertEquals("out_of_order_timestamp", latest.getString("hrv_rmssd_rejected_reason"))
        assertEquals(42.0, latest.getDouble("hrv_rmssd_rejected_previous_ms"), 0.001)
        assertEquals(101_000L, latest.getLong("hrv_rmssd_rejected_previous_at_ms"))

        val parsed = HealthMetricsLatest.fromJson(latest)
        assertEquals(100_000L, parsed.hrvRmssdRejectedAtMs)
        assertEquals(99_000L, parsed.hrvRmssdRejectedSampleAtMs)
        assertEquals(42.0, parsed.hrvRmssdRejectedPreviousMs!!, 0.001)
        assertEquals(101_000L, parsed.hrvRmssdRejectedPreviousAtMs)
    }

    @Test
    fun rejectedHrvLatestFieldsCarryReferenceHeartRateForMismatch() {
        val latest = JSONObject()

        putRejectedHrvLatestFields(
            latest = latest,
            rmssdMs = 18.0,
            atMs = 100_000L,
            reason = "hrv_heart_rate_mismatch",
            quality = 0.92,
            windowMs = 45_000.0,
            meanHeartRateBpm = 74.0,
            cleanRrCount = 40,
            rawRrCount = 42,
            rejectedRrCount = 2,
            lowConfidenceRrCount = 0,
            referenceHeartRateBpm = 118.0,
            referenceHeartRateAtMs = 99_000L,
            referenceHeartRateSource = "sensor_type_heart_rate"
        )

        assertEquals(118.0, latest.getDouble("hrv_rmssd_rejected_reference_heart_rate_bpm"), 0.001)
        assertEquals(99_000L, latest.getLong("hrv_rmssd_rejected_reference_heart_rate_at_ms"))
        assertEquals("sensor_type_heart_rate", latest.getString("hrv_rmssd_rejected_reference_heart_rate_source"))

        val parsed = HealthMetricsLatest.fromJson(latest)
        assertEquals(118.0, parsed.hrvRmssdRejectedReferenceHeartRateBpm!!, 0.001)
        assertEquals(99_000L, parsed.hrvRmssdRejectedReferenceHeartRateAtMs)
        assertEquals("sensor_type_heart_rate", parsed.hrvRmssdRejectedReferenceHeartRateSource)
    }

    @Test
    fun hrvDiagnosticSanitizersRequireFiniteSaneValues() {
        assertEquals(0.55, hrvQualityDiagnosticOrNull(0.55)!!, 0.001)
        assertEquals(1.0, hrvQualityDiagnosticOrNull(1.0)!!, 0.001)
        assertNull(hrvQualityDiagnosticOrNull(Double.NaN))
        assertNull(hrvQualityDiagnosticOrNull(Double.POSITIVE_INFINITY))
        assertNull(hrvQualityDiagnosticOrNull(-0.01))
        assertNull(hrvQualityDiagnosticOrNull(1.01))

        assertEquals(0.0, hrvWindowMsDiagnosticOrNull(0.0)!!, 0.001)
        assertNull(hrvWindowMsDiagnosticOrNull(-1.0))
        assertNull(hrvWindowMsDiagnosticOrNull(Double.NEGATIVE_INFINITY))
        assertEquals(100_000L, hrvWindowEndMsDiagnosticOrNull(100_000L))
        assertNull(hrvWindowEndMsDiagnosticOrNull(0L))
        assertEquals(55_000L, hrvWindowStartMsDiagnosticOrNull(55_000L, 100_000L))
        assertEquals(55_000L, hrvWindowStartMsDiagnosticOrNull(55_000L, null))
        assertNull(hrvWindowStartMsDiagnosticOrNull(100_001L, 100_000L))
        assertNull(hrvWindowStartMsDiagnosticOrNull(0L, 100_000L))
        assertEquals(55_000L, hrvWindowStartMsFromEndAndDuration(100_000L, 45_000.0))

        assertEquals(74.0, hrvMeanHeartRateDiagnosticOrNull(74.0)!!, 0.001)
        assertNull(hrvMeanHeartRateDiagnosticOrNull(Double.NaN))
        assertNull(hrvMeanHeartRateDiagnosticOrNull(500.0))

        assertEquals(22.0, hrvSdnnMsDiagnosticOrNull(22.0)!!, 0.001)
        assertNull(hrvSdnnMsDiagnosticOrNull(-0.1))
        assertNull(hrvSdnnMsDiagnosticOrNull(Double.NaN))

        assertEquals(12.0, hrvPnn50PctDiagnosticOrNull(12.0)!!, 0.001)
        assertNull(hrvPnn50PctDiagnosticOrNull(-0.1))
        assertNull(hrvPnn50PctDiagnosticOrNull(100.1))
        assertNull(hrvPnn50PctDiagnosticOrNull(Double.POSITIVE_INFINITY))
    }

    @Test
    fun hrvWindowBoundariesParseAndReachDriveEvidence() {
        val latest = JSONObject().apply {
            put("hrv_available", true)
            put("hrv_source", "sensor_type_heart_beat")
            put("hrv_rmssd_ms", 42.0)
            put("hrv_at_ms", 100_000L)
            put("hrv_sample_quality", "accepted")
            put("hrv_quality", 0.88)
            put("hrv_window_ms", 45_000.0)
            put("hrv_window_start_ms", 55_000L)
            put("hrv_window_end_ms", 100_000L)
            put("hrv_mean_heart_rate_bpm", 76.0)
            put("hrv_rmssd_rejected_at_ms", 99_500L)
            put("hrv_rmssd_rejected_sample_at_ms", 99_000L)
            put("hrv_rmssd_rejected_reason", "low_quality")
            put("hrv_rmssd_rejected_quality", 0.20)
            put("hrv_rmssd_rejected_window_ms", 44_000.0)
            put("hrv_rmssd_rejected_window_start_ms", 55_000L)
            put("hrv_rmssd_rejected_window_end_ms", 99_000L)
        }

        val parsed = HealthMetricsLatest.fromJson(latest)
        assertEquals(55_000L, parsed.hrvWindowStartMs)
        assertEquals(100_000L, parsed.hrvWindowEndMs)
        assertEquals(55_000L, parsed.hrvRmssdRejectedWindowStartMs)
        assertEquals(99_000L, parsed.hrvRmssdRejectedWindowEndMs)

        val status = ClawHarkStatus.fromJson(latest.toString())
        assertEquals(55_000L, status.hrvWindowStartMs)
        assertEquals(100_000L, status.hrvWindowEndMs)
        assertEquals(55_000L, status.hrvRmssdRejectedWindowStartMs)
        assertEquals(99_000L, status.hrvRmssdRejectedWindowEndMs)

        val event = JSONObject()
        HealthEvidenceEventFields.putInto(event, parsed, nowMs = 100_000L)
        assertEquals(55_000L, event.getLong("hrv_window_start_ms"))
        assertEquals(100_000L, event.getLong("hrv_window_end_ms"))
        assertEquals(55_000L, event.getLong("hrv_rmssd_rejected_window_start_ms"))
        assertEquals(99_000L, event.getLong("hrv_rmssd_rejected_window_end_ms"))
    }

    @Test
    fun latestJsonDropsImpossibleAcceptedVitalsButKeepsFiniteRejectedAuditValues() {
        val latest = JSONObject().apply {
            put("heart_rate_available", true)
            put("heart_rate_bpm", 500.0)
            put("heart_rate_at_ms", 99_000L)
            put("heart_rate_baseline_bpm", 500.0)
            put("heart_rate_baseline_samples", -8)
            put("heart_rate_1m_avg_bpm", 500.0)
            put("heart_rate_1m_samples", -1)
            put("heart_rate_5m_avg_bpm", 500.0)
            put("heart_rate_5m_samples", -5)
            put("heart_rate_rejected_bpm", 500.0)
            put("heart_rate_rejected_previous_bpm", 500.0)
            put("hrv_available", true)
                put("hrv_source", "sensor_type_heart_beat")
            put("hrv_rmssd_ms", 400.0)
            put("hrv_at_ms", 99_000L)
            put("hrv_quality", 1.2)
            put("hrv_window_ms", -1.0)
            put("hrv_window_start_ms", 100_000L)
            put("hrv_window_end_ms", 99_000L)
            put("hrv_mean_heart_rate_bpm", 500.0)
            put("hrv_sdnn_ms", -1.0)
            put("hrv_pnn50_pct", 100.1)
            put("hrv_1m_avg_ms", 400.0)
            put("hrv_1m_samples", -1)
            put("hrv_5m_avg_ms", 400.0)
            put("hrv_5m_samples", -5)
            put("hrv_clean_rr_count", -34)
            put("hrv_raw_rr_count", -36)
            put("hrv_rejected_rr_count", -2)
            put("hrv_low_confidence_rr_count", -1)
            put("hrv_baseline_rmssd_ms", 400.0)
            put("hrv_baseline_samples", -8)
            put("hrv_rmssd_rejected_ms", 400.0)
            put("hrv_rmssd_rejected_quality", 1.2)
            put("hrv_rmssd_rejected_window_ms", -1.0)
            put("hrv_rmssd_rejected_window_start_ms", 100_000L)
            put("hrv_rmssd_rejected_window_end_ms", 99_000L)
            put("hrv_rmssd_rejected_mean_heart_rate_bpm", 500.0)
            put("hrv_rmssd_rejected_reference_heart_rate_bpm", 500.0)
            put("hrv_rmssd_rejected_previous_ms", 400.0)
            put("hrv_rmssd_rejected_clean_rr_count", -25)
            put("hrv_rmssd_rejected_raw_rr_count", -42)
            put("hrv_rmssd_rejected_rr_count", -17)
            put("hrv_rmssd_rejected_low_confidence_rr_count", -9)
        }

        val parsed = HealthMetricsLatest.fromJson(latest)

        assertNull(parsed.heartRateBpm)
        assertEquals(0L, parsed.heartRateAtMs)
        assertNull(parsed.heartRateBaselineBpm)
        assertEquals(0, parsed.heartRateBaselineSamples)
        assertNull(parsed.heartRateAvg1mBpm)
        assertEquals(0, parsed.heartRateSamples1m)
        assertNull(parsed.heartRateAvg5mBpm)
        assertEquals(0, parsed.heartRateSamples5m)
        assertEquals(500.0, parsed.heartRateRejectedBpm!!, 0.001)
        assertNull(parsed.heartRateRejectedPreviousBpm)
        assertNull(parsed.hrvRmssdMs)
        assertEquals(0L, parsed.hrvAtMs)
        assertNull(parsed.hrvQuality)
        assertNull(parsed.hrvWindowMs)
        assertEquals(0L, parsed.hrvWindowStartMs)
        assertEquals(0L, parsed.hrvWindowEndMs)
        assertNull(parsed.hrvMeanHeartRateBpm)
        assertNull(parsed.hrvSdnnMs)
        assertNull(parsed.hrvPnn50Pct)
        assertNull(parsed.hrvAvg1mMs)
        assertEquals(0, parsed.hrvSamples1m)
        assertNull(parsed.hrvAvg5mMs)
        assertEquals(0, parsed.hrvSamples5m)
        assertEquals(0, parsed.hrvCleanRrCount)
        assertEquals(0, parsed.hrvRawRrCount)
        assertEquals(0, parsed.hrvRejectedRrCount)
        assertEquals(0, parsed.hrvLowConfidenceRrCount)
        assertNull(parsed.hrvBaselineRmssdMs)
        assertEquals(0, parsed.hrvBaselineSamples)
        assertEquals(400.0, parsed.hrvRmssdRejectedMs!!, 0.001)
        assertNull(parsed.hrvRmssdRejectedQuality)
        assertNull(parsed.hrvRmssdRejectedWindowMs)
        assertEquals(0L, parsed.hrvRmssdRejectedWindowStartMs)
        assertEquals(99_000L, parsed.hrvRmssdRejectedWindowEndMs)
        assertNull(parsed.hrvRmssdRejectedMeanHeartRateBpm)
        assertNull(parsed.hrvRmssdRejectedReferenceHeartRateBpm)
        assertNull(parsed.hrvRmssdRejectedReferenceHeartRateSource)
        assertNull(parsed.hrvRmssdRejectedPreviousMs)
        assertEquals(0, parsed.hrvRmssdRejectedCleanRrCount)
        assertEquals(0, parsed.hrvRmssdRejectedRawRrCount)
        assertEquals(0, parsed.hrvRmssdRejectedRrCount)
        assertEquals(0, parsed.hrvRmssdRejectedLowConfidenceRrCount)
    }

    @Test
    fun latestAndStatusDropRollingVitalsWithoutBackingSampleCounts() {
        val latest = JSONObject().apply {
            put("heart_rate_available", true)
            put("heart_rate_bpm", 82.0)
            put("heart_rate_at_ms", 99_000L)
            put("heart_rate_1m_avg_bpm", 84.0)
            put("heart_rate_5m_avg_bpm", 86.0)
            put("heart_rate_trend_bpm_per_min", 2.5)
            put("hrv_available", true)
                put("hrv_source", "sensor_type_heart_beat")
            put("hrv_rmssd_ms", 42.0)
            put("hrv_at_ms", 99_000L)
            put("hrv_1m_avg_ms", 40.0)
            put("hrv_5m_avg_ms", 38.0)
            put("hrv_trend_ms_per_min", -2.0)
        }

        val parsedLatest = HealthMetricsLatest.fromJson(latest)
        val parsedStatus = ClawHarkStatus.fromJson(latest.toString())

        assertNull(parsedLatest.heartRateAvg1mBpm)
        assertNull(parsedLatest.heartRateAvg5mBpm)
        assertNull(parsedLatest.heartRateTrendBpmPerMin)
        assertNull(parsedLatest.hrvAvg1mMs)
        assertNull(parsedLatest.hrvAvg5mMs)
        assertNull(parsedLatest.hrvTrendMsPerMin)
        assertNull(parsedStatus.heartRateAvg1mBpm)
        assertNull(parsedStatus.heartRateAvg5mBpm)
        assertNull(parsedStatus.heartRateTrendBpmPerMin)
        assertNull(parsedStatus.hrvAvg1mMs)
        assertNull(parsedStatus.hrvAvg5mMs)
        assertNull(parsedStatus.hrvTrendMsPerMin)
    }

    @Test
    fun latestAndStatusDropAcceptedVitalDiagnosticsWithoutCurrentSamples() {
        val latest = JSONObject().apply {
            put("heart_rate_available", true)
            put("heart_rate_source", "health_services_measure")
            put("heart_rate_accuracy", "SensorAccuracy(3)")
            put("heart_rate_sample_quality", "accepted")
            put("heart_rate_1m_avg_bpm", 112.0)
            put("heart_rate_5m_avg_bpm", 118.0)
            put("heart_rate_trend_bpm_per_min", 3.5)
            put("heart_rate_1m_samples", 4)
            put("heart_rate_5m_samples", 8)
            put("hrv_available", true)
            put("hrv_source", "sensor_type_heart_beat")
            put("hrv_sample_quality", "accepted")
            put("hrv_quality", 0.92)
            put("hrv_window_ms", 45_000.0)
            put("hrv_window_start_ms", 54_000L)
            put("hrv_window_end_ms", 99_000L)
            put("hrv_mean_heart_rate_bpm", 88.0)
            put("hrv_sdnn_ms", 22.0)
            put("hrv_pnn50_pct", 12.5)
            put("hrv_1m_avg_ms", 18.0)
            put("hrv_5m_avg_ms", 20.0)
            put("hrv_trend_ms_per_min", -3.0)
            put("hrv_1m_samples", 4)
            put("hrv_5m_samples", 8)
            put("hrv_clean_rr_count", 32)
            put("hrv_raw_rr_count", 36)
            put("hrv_rejected_rr_count", 2)
            put("hrv_low_confidence_rr_count", 1)
        }

        val parsedLatest = HealthMetricsLatest.fromJson(latest)
        val parsedStatus = ClawHarkStatus.fromJson(latest.toString())

        assertNull(parsedLatest.heartRateBpm)
        assertEquals(0L, parsedLatest.heartRateAtMs)
        assertNull(parsedLatest.heartRateSource)
        assertNull(parsedLatest.heartRateAccuracy)
        assertNull(parsedLatest.heartRateSampleQuality)
        assertNull(parsedLatest.heartRateAvg1mBpm)
        assertNull(parsedLatest.heartRateAvg5mBpm)
        assertNull(parsedLatest.heartRateTrendBpmPerMin)
        assertEquals(0, parsedLatest.heartRateSamples1m)
        assertEquals(0, parsedLatest.heartRateSamples5m)
        assertNull(parsedLatest.hrvRmssdMs)
        assertEquals(0L, parsedLatest.hrvAtMs)
        assertNull(parsedLatest.hrvSource)
        assertNull(parsedLatest.hrvSampleQuality)
        assertNull(parsedLatest.hrvQuality)
        assertNull(parsedLatest.hrvWindowMs)
        assertEquals(0L, parsedLatest.hrvWindowStartMs)
        assertEquals(0L, parsedLatest.hrvWindowEndMs)
        assertNull(parsedLatest.hrvMeanHeartRateBpm)
        assertNull(parsedLatest.hrvSdnnMs)
        assertNull(parsedLatest.hrvPnn50Pct)
        assertNull(parsedLatest.hrvAvg1mMs)
        assertNull(parsedLatest.hrvAvg5mMs)
        assertNull(parsedLatest.hrvTrendMsPerMin)
        assertEquals(0, parsedLatest.hrvSamples1m)
        assertEquals(0, parsedLatest.hrvSamples5m)
        assertEquals(0, parsedLatest.hrvCleanRrCount)
        assertEquals(0, parsedLatest.hrvRawRrCount)
        assertEquals(0, parsedLatest.hrvRejectedRrCount)
        assertEquals(0, parsedLatest.hrvLowConfidenceRrCount)

        assertNull(parsedStatus.heartRateBpm)
        assertEquals(0L, parsedStatus.heartRateAtMs)
        assertNull(parsedStatus.heartRateSource)
        assertNull(parsedStatus.heartRateAccuracy)
        assertNull(parsedStatus.heartRateSampleQuality)
        assertNull(parsedStatus.heartRateAvg1mBpm)
        assertNull(parsedStatus.heartRateAvg5mBpm)
        assertNull(parsedStatus.heartRateTrendBpmPerMin)
        assertEquals(0, parsedStatus.heartRateSamples1m)
        assertEquals(0, parsedStatus.heartRateSamples5m)
        assertNull(parsedStatus.hrvRmssdMs)
        assertEquals(0L, parsedStatus.hrvAtMs)
        assertNull(parsedStatus.hrvSource)
        assertNull(parsedStatus.hrvSampleQuality)
        assertNull(parsedStatus.hrvQuality)
        assertNull(parsedStatus.hrvWindowMs)
        assertEquals(0L, parsedStatus.hrvWindowStartMs)
        assertEquals(0L, parsedStatus.hrvWindowEndMs)
        assertNull(parsedStatus.hrvMeanHeartRateBpm)
        assertNull(parsedStatus.hrvSdnnMs)
        assertNull(parsedStatus.hrvPnn50Pct)
        assertNull(parsedStatus.hrvAvg1mMs)
        assertNull(parsedStatus.hrvAvg5mMs)
        assertNull(parsedStatus.hrvTrendMsPerMin)
        assertEquals(0, parsedStatus.hrvSamples1m)
        assertEquals(0, parsedStatus.hrvSamples5m)
        assertEquals(0, parsedStatus.hrvCleanRrCount)
        assertEquals(0, parsedStatus.hrvRawRrCount)
        assertEquals(0, parsedStatus.hrvRejectedRrCount)
        assertEquals(0, parsedStatus.hrvLowConfidenceRrCount)
    }

    @Test
    fun latestAndStatusKeepSourceMissingHrvDiagnosticWithoutAcceptedEvidence() {
        val latest = JSONObject().apply {
            put("hrv_available", true)
            put("hrv_rmssd_ms", 42.0)
            put("hrv_at_ms", 99_500L)
            put("hrv_sample_quality", "accepted")
            put("hrv_quality", 0.92)
            put("hrv_window_ms", 45_000.0)
            put("hrv_window_start_ms", 54_500L)
            put("hrv_window_end_ms", 99_500L)
            put("hrv_mean_heart_rate_bpm", 78.0)
            put("hrv_sdnn_ms", 28.0)
            put("hrv_pnn50_pct", 16.0)
            put("hrv_1m_avg_ms", 40.0)
            put("hrv_5m_avg_ms", 45.0)
            put("hrv_trend_ms_per_min", -2.0)
            put("hrv_1m_samples", 3)
            put("hrv_5m_samples", 6)
            put("hrv_clean_rr_count", 34)
            put("hrv_raw_rr_count", 36)
        }

        val parsedLatest = HealthMetricsLatest.fromJson(latest)
        val parsedStatus = ClawHarkStatus.fromJson(latest.toString())

        assertEquals(42.0, parsedLatest.hrvRmssdMs!!, 0.001)
        assertEquals(99_500L, parsedLatest.hrvAtMs)
        assertNull(parsedLatest.hrvSource)
        assertNull(parsedLatest.hrvSampleQuality)
        assertNull(parsedLatest.hrvQuality)
        assertNull(parsedLatest.hrvWindowMs)
        assertEquals(0L, parsedLatest.hrvWindowStartMs)
        assertEquals(0L, parsedLatest.hrvWindowEndMs)
        assertNull(parsedLatest.hrvMeanHeartRateBpm)
        assertNull(parsedLatest.hrvSdnnMs)
        assertNull(parsedLatest.hrvPnn50Pct)
        assertNull(parsedLatest.hrvAvg1mMs)
        assertNull(parsedLatest.hrvAvg5mMs)
        assertNull(parsedLatest.hrvTrendMsPerMin)
        assertEquals(0, parsedLatest.hrvSamples1m)
        assertEquals(0, parsedLatest.hrvSamples5m)
        assertEquals(0, parsedLatest.hrvCleanRrCount)
        assertEquals(0, parsedLatest.hrvRawRrCount)
        assertNull(
            freshAcceptedHrvRmssdOrNull(
                hrvAvailable = parsedLatest.hrvAvailable,
                hrvRmssdMs = parsedLatest.hrvRmssdMs,
                hrvAtMs = parsedLatest.hrvAtMs,
                hrvQuality = parsedLatest.hrvQuality,
                nowMs = 100_000L,
                hrvSampleQuality = parsedLatest.hrvSampleQuality,
                hrvSource = parsedLatest.hrvSource
            )
        )
        assertEquals("HRV source missing", HrvPresentationCopy.select(parsedLatest, nowMs = 100_000L).line)
        assertEquals(
            listOf("hrv_source_missing"),
            HealthSignalFreshness.stressSignal(parsedLatest, nowMs = 100_000L)
        )

        assertEquals(42.0, parsedStatus.hrvRmssdMs!!, 0.001)
        assertEquals(99_500L, parsedStatus.hrvAtMs)
        assertNull(parsedStatus.hrvSource)
        assertNull(parsedStatus.hrvSampleQuality)
        assertNull(parsedStatus.hrvQuality)
        assertNull(parsedStatus.hrvWindowMs)
        assertEquals(0L, parsedStatus.hrvWindowStartMs)
        assertEquals(0L, parsedStatus.hrvWindowEndMs)
        assertNull(parsedStatus.hrvMeanHeartRateBpm)
        assertNull(parsedStatus.hrvSdnnMs)
        assertNull(parsedStatus.hrvPnn50Pct)
        assertNull(parsedStatus.hrvAvg1mMs)
        assertNull(parsedStatus.hrvAvg5mMs)
        assertNull(parsedStatus.hrvTrendMsPerMin)
        assertEquals(0, parsedStatus.hrvSamples1m)
        assertEquals(0, parsedStatus.hrvSamples5m)
        assertEquals(0, parsedStatus.hrvCleanRrCount)
        assertEquals(0, parsedStatus.hrvRawRrCount)
        assertNull(
            freshAcceptedHrvRmssdOrNull(
                hrvAvailable = parsedStatus.hrvAvailable,
                hrvRmssdMs = parsedStatus.hrvRmssdMs,
                hrvAtMs = parsedStatus.hrvAtMs,
                hrvQuality = parsedStatus.hrvQuality,
                nowMs = 100_000L,
                hrvSampleQuality = parsedStatus.hrvSampleQuality,
                hrvSource = parsedStatus.hrvSource
            )
        )
        assertEquals("HRV source missing", HrvPresentationCopy.select(parsedStatus, nowMs = 100_000L).line)
    }

    @Test
    fun latestAndStatusKeepRollingVitalsWithBackingSampleCounts() {
        val latest = JSONObject().apply {
            put("heart_rate_available", true)
            put("heart_rate_bpm", 82.0)
            put("heart_rate_at_ms", 99_000L)
            put("heart_rate_1m_avg_bpm", 84.0)
            put("heart_rate_5m_avg_bpm", 86.0)
            put("heart_rate_trend_bpm_per_min", 2.5)
            put("heart_rate_1m_samples", 3)
            put("heart_rate_5m_samples", 6)
            put("hrv_available", true)
                put("hrv_source", "sensor_type_heart_beat")
            put("hrv_rmssd_ms", 42.0)
            put("hrv_at_ms", 99_000L)
            put("hrv_source", "sensor_type_heart_beat")
            put("hrv_1m_avg_ms", 40.0)
            put("hrv_5m_avg_ms", 38.0)
            put("hrv_trend_ms_per_min", -2.0)
            put("hrv_1m_samples", 2)
            put("hrv_5m_samples", 6)
        }

        val parsedLatest = HealthMetricsLatest.fromJson(latest)
        val parsedStatus = ClawHarkStatus.fromJson(latest.toString())

        assertEquals(84.0, parsedLatest.heartRateAvg1mBpm!!, 0.001)
        assertEquals(86.0, parsedLatest.heartRateAvg5mBpm!!, 0.001)
        assertEquals(2.5, parsedLatest.heartRateTrendBpmPerMin!!, 0.001)
        assertEquals(40.0, parsedLatest.hrvAvg1mMs!!, 0.001)
        assertEquals(38.0, parsedLatest.hrvAvg5mMs!!, 0.001)
        assertEquals(-2.0, parsedLatest.hrvTrendMsPerMin!!, 0.001)
        assertEquals(84.0, parsedStatus.heartRateAvg1mBpm!!, 0.001)
        assertEquals(86.0, parsedStatus.heartRateAvg5mBpm!!, 0.001)
        assertEquals(2.5, parsedStatus.heartRateTrendBpmPerMin!!, 0.001)
        assertEquals(40.0, parsedStatus.hrvAvg1mMs!!, 0.001)
        assertEquals(38.0, parsedStatus.hrvAvg5mMs!!, 0.001)
        assertEquals(-2.0, parsedStatus.hrvTrendMsPerMin!!, 0.001)
    }

    @Test
    fun rejectedHrvLatestFieldsDropInvalidDiagnostics() {
        val latest = JSONObject().apply {
            put("hrv_rmssd_rejected_ms", 18.0)
            put("hrv_rmssd_rejected_quality", 0.92)
            put("hrv_rmssd_rejected_window_ms", 45_000.0)
            put("hrv_rmssd_rejected_mean_heart_rate_bpm", 74.0)
            put("hrv_rmssd_rejected_reference_heart_rate_bpm", 118.0)
            put("hrv_rmssd_rejected_reference_heart_rate_at_ms", 99_000L)
            put("hrv_rmssd_rejected_reference_heart_rate_source", "health_services_measure")
            put("hrv_rmssd_rejected_previous_ms", 42.0)
            put("hrv_rmssd_rejected_previous_at_ms", 101_000L)
        }

        putRejectedHrvLatestFields(
            latest = latest,
            rmssdMs = Double.NaN,
            atMs = 100_000L,
            reason = "low_quality",
            quality = Double.NaN,
            windowMs = Double.POSITIVE_INFINITY,
            windowStartMs = 101_000L,
            windowEndMs = 100_000L,
            meanHeartRateBpm = 500.0,
            cleanRrCount = 12,
            rawRrCount = 30,
            rejectedRrCount = 18,
            lowConfidenceRrCount = 10,
            referenceHeartRateBpm = Double.NaN,
            referenceHeartRateAtMs = 99_000L,
            previousRmssdMs = Double.NaN,
            previousAtMs = 101_000L
        )

        assertFalse(latest.has("hrv_rmssd_rejected_ms"))
        assertFalse(latest.has("hrv_rmssd_rejected_quality"))
        assertFalse(latest.has("hrv_rmssd_rejected_window_ms"))
        assertFalse(latest.has("hrv_rmssd_rejected_window_start_ms"))
        assertEquals(100_000L, latest.getLong("hrv_rmssd_rejected_window_end_ms"))
        assertFalse(latest.has("hrv_rmssd_rejected_mean_heart_rate_bpm"))
        assertFalse(latest.has("hrv_rmssd_rejected_reference_heart_rate_bpm"))
        assertFalse(latest.has("hrv_rmssd_rejected_reference_heart_rate_at_ms"))
        assertFalse(latest.has("hrv_rmssd_rejected_reference_heart_rate_source"))
        assertFalse(latest.has("hrv_rmssd_rejected_previous_ms"))
        assertFalse(latest.has("hrv_rmssd_rejected_previous_at_ms"))
        assertEquals("low_quality", latest.getString("hrv_rmssd_rejected_reason"))
        assertEquals(12, latest.getInt("hrv_rmssd_rejected_clean_rr_count"))
        assertEquals(30, latest.getInt("hrv_rmssd_rejected_raw_rr_count"))
        assertEquals(18, latest.getInt("hrv_rmssd_rejected_rr_count"))
        assertEquals(10, latest.getInt("hrv_rmssd_rejected_low_confidence_rr_count"))

        val parsed = HealthMetricsLatest.fromJson(latest)
        assertNull(parsed.hrvRmssdRejectedMs)
        assertNull(parsed.hrvRmssdRejectedQuality)
        assertNull(parsed.hrvRmssdRejectedWindowMs)
        assertNull(parsed.hrvRmssdRejectedMeanHeartRateBpm)
        assertNull(parsed.hrvRmssdRejectedReferenceHeartRateBpm)
        assertNull(parsed.hrvRmssdRejectedPreviousMs)
    }

    @Test
    fun acceptedHrvLatestCountFieldsRemoveNegativeRrCountsAtWriteTime() {
        val latest = JSONObject().apply {
            put("hrv_clean_rr_count", 25)
            put("hrv_raw_rr_count", 42)
            put("hrv_rejected_rr_count", 17)
            put("hrv_low_confidence_rr_count", 9)
        }

        putAcceptedHrvLatestCountFields(
            latest = latest,
            cleanRrCount = -25,
            rawRrCount = -42,
            rejectedRrCount = -17,
            lowConfidenceRrCount = -9
        )

        assertFalse(latest.has("hrv_clean_rr_count"))
        assertFalse(latest.has("hrv_raw_rr_count"))
        assertFalse(latest.has("hrv_rejected_rr_count"))
        assertFalse(latest.has("hrv_low_confidence_rr_count"))

        val parsed = HealthMetricsLatest.fromJson(latest)
        assertEquals(0, parsed.hrvCleanRrCount)
        assertEquals(0, parsed.hrvRawRrCount)
        assertEquals(0, parsed.hrvRejectedRrCount)
        assertEquals(0, parsed.hrvLowConfidenceRrCount)
    }

    @Test
    fun rejectedHrvLatestFieldsRemoveNegativeRrCountsAtWriteTime() {
        val latest = JSONObject().apply {
            put("hrv_rmssd_rejected_clean_rr_count", 25)
            put("hrv_rmssd_rejected_raw_rr_count", 42)
            put("hrv_rmssd_rejected_rr_count", 17)
            put("hrv_rmssd_rejected_low_confidence_rr_count", 9)
        }

        putRejectedHrvLatestFields(
            latest = latest,
            rmssdMs = 18.0,
            atMs = 100_000L,
            reason = "low_quality",
            quality = 0.42,
            windowMs = 45_000.0,
            meanHeartRateBpm = 74.0,
            cleanRrCount = -25,
            rawRrCount = -42,
            rejectedRrCount = -17,
            lowConfidenceRrCount = -9
        )

        assertFalse(latest.has("hrv_rmssd_rejected_clean_rr_count"))
        assertFalse(latest.has("hrv_rmssd_rejected_raw_rr_count"))
        assertFalse(latest.has("hrv_rmssd_rejected_rr_count"))
        assertFalse(latest.has("hrv_rmssd_rejected_low_confidence_rr_count"))

        val parsed = HealthMetricsLatest.fromJson(latest)
        assertEquals(0, parsed.hrvRmssdRejectedCleanRrCount)
        assertEquals(0, parsed.hrvRmssdRejectedRawRrCount)
        assertEquals(0, parsed.hrvRmssdRejectedRrCount)
        assertEquals(0, parsed.hrvRmssdRejectedLowConfidenceRrCount)
    }

    @Test
    fun unavailableHeartRateClearsAcceptedSampleAndRollingWindow() {
        val latest = JSONObject().apply {
            put("heart_rate_available", false)
            put("heart_rate_bpm", 116.0)
            put("heart_rate_at_ms", 99_000L)
            put("heart_rate_source", "health_services_measure")
            put("heart_rate_accuracy", "ACCURACY_HIGH")
            put("heart_rate_sample_quality", "accepted")
            put("heart_rate_1m_avg_bpm", 112.0)
            put("heart_rate_5m_avg_bpm", 105.0)
            put("heart_rate_trend_bpm_per_min", 4.0)
            put("heart_rate_1m_samples", 3)
            put("heart_rate_5m_samples", 8)
            put("heart_rate_baseline_bpm", 72.0)
            put("heart_rate_baseline_samples", 8)
        }

        clearAcceptedHeartRateLatestFields(latest)
        latest.put("heart_rate_available", true)

        assertFalse(latest.has("heart_rate_bpm"))
        assertFalse(latest.has("heart_rate_at_ms"))
        assertFalse(latest.has("heart_rate_source"))
        assertFalse(latest.has("heart_rate_accuracy"))
        assertFalse(latest.has("heart_rate_1m_avg_bpm"))
        assertFalse(latest.has("heart_rate_5m_avg_bpm"))
        assertFalse(latest.has("heart_rate_trend_bpm_per_min"))
        assertEquals("unavailable", latest.getString("heart_rate_sample_quality"))
        assertEquals(0, latest.getInt("heart_rate_1m_samples"))
        assertEquals(0, latest.getInt("heart_rate_5m_samples"))
        assertEquals(72.0, latest.getDouble("heart_rate_baseline_bpm"), 0.001)

        val parsed = HealthMetricsLatest.fromJson(latest)
        assertNull(parsed.heartRateBpm)
        assertEquals(0L, parsed.heartRateAtMs)
        assertEquals(true, parsed.heartRateAvailable)
        assertFalse(parsed.heartRateBpm != null && HealthSignalFreshness.isHeartRateFresh(parsed.heartRateAtMs, 100_000L))
    }

    @Test
    fun unavailablePassiveHeartRateClearsAcceptedSampleOnlyWhenPassiveWasCurrentSource() {
        val passiveLatest = JSONObject().apply {
            put("heart_rate_available", true)
            put("heart_rate_bpm", 118.0)
            put("heart_rate_at_ms", 99_000L)
            put("heart_rate_source", "health_services_passive")
            put("heart_rate_accuracy", "ACCURACY_HIGH")
            put("heart_rate_sample_quality", "accepted")
            put("heart_rate_1m_avg_bpm", 116.0)
            put("heart_rate_5m_avg_bpm", 110.0)
            put("heart_rate_trend_bpm_per_min", 3.0)
            put("heart_rate_1m_samples", 3)
            put("heart_rate_5m_samples", 5)
            put("heart_rate_baseline_bpm", 72.0)
            put("heart_rate_baseline_samples", 8)
        }
        val measureLatest = JSONObject(passiveLatest.toString()).apply {
            put("heart_rate_source", "health_services_measure")
        }

        assertTrue(clearAcceptedPassiveHeartRateLatestFields(passiveLatest))
        assertFalse(passiveLatest.getBoolean("heart_rate_available"))
        assertFalse(passiveLatest.has("heart_rate_bpm"))
        assertFalse(passiveLatest.has("heart_rate_at_ms"))
        assertFalse(passiveLatest.has("heart_rate_source"))
        assertFalse(passiveLatest.has("heart_rate_accuracy"))
        assertFalse(passiveLatest.has("heart_rate_1m_avg_bpm"))
        assertFalse(passiveLatest.has("heart_rate_5m_avg_bpm"))
        assertFalse(passiveLatest.has("heart_rate_trend_bpm_per_min"))
        assertEquals("unavailable", passiveLatest.getString("heart_rate_sample_quality"))
        assertEquals(0, passiveLatest.getInt("heart_rate_1m_samples"))
        assertEquals(0, passiveLatest.getInt("heart_rate_5m_samples"))
        assertEquals(72.0, passiveLatest.getDouble("heart_rate_baseline_bpm"), 0.001)

        assertFalse(clearAcceptedPassiveHeartRateLatestFields(measureLatest))
        assertTrue(measureLatest.getBoolean("heart_rate_available"))
        assertEquals(118.0, measureLatest.getDouble("heart_rate_bpm"), 0.001)
        assertEquals(99_000L, measureLatest.getLong("heart_rate_at_ms"))
        assertEquals("health_services_measure", measureLatest.getString("heart_rate_source"))
        assertEquals("ACCURACY_HIGH", measureLatest.getString("heart_rate_accuracy"))
        assertEquals(116.0, measureLatest.getDouble("heart_rate_1m_avg_bpm"), 0.001)
        assertEquals(110.0, measureLatest.getDouble("heart_rate_5m_avg_bpm"), 0.001)
        assertEquals(3, measureLatest.getInt("heart_rate_1m_samples"))
        assertEquals(5, measureLatest.getInt("heart_rate_5m_samples"))
    }

    @Test
    fun unavailableMeasureHeartRatePreservesAcceptedNonMeasureSamples() {
        val passiveLatest = JSONObject().apply {
            put("heart_rate_available", true)
            put("heart_rate_measure_available", false)
            put("passive_heart_rate_available", true)
            put("heart_rate_bpm", 118.0)
            put("heart_rate_at_ms", 99_000L)
            put("heart_rate_source", "health_services_passive")
            put("heart_rate_accuracy", "ACCURACY_HIGH")
            put("heart_rate_sample_quality", "accepted")
            put("heart_rate_1m_avg_bpm", 116.0)
            put("heart_rate_5m_avg_bpm", 110.0)
            put("heart_rate_trend_bpm_per_min", 3.0)
            put("heart_rate_1m_samples", 3)
            put("heart_rate_5m_samples", 5)
        }
        val measureLatest = JSONObject(passiveLatest.toString()).apply {
            put("heart_rate_source", "health_services_measure")
        }
        val rawHeartRateLatest = JSONObject(passiveLatest.toString()).apply {
            put("heart_rate_source", "sensor_type_heart_rate")
            remove("heart_rate_accuracy")
            put("heart_rate_availability_source", "sensor_type_heart_rate")
        }
        val rawHeartbeatLatest = JSONObject(passiveLatest.toString()).apply {
            put("heart_rate_source", "sensor_type_heart_beat")
            remove("heart_rate_accuracy")
            put("heart_rate_availability_source", "sensor_type_heart_beat")
        }

        assertFalse(clearAcceptedMeasureHeartRateLatestFields(passiveLatest))
        assertTrue(passiveLatest.getBoolean("heart_rate_available"))
        assertEquals(118.0, passiveLatest.getDouble("heart_rate_bpm"), 0.001)
        assertEquals("health_services_passive", passiveLatest.getString("heart_rate_source"))
        assertEquals(116.0, passiveLatest.getDouble("heart_rate_1m_avg_bpm"), 0.001)
        assertEquals(110.0, passiveLatest.getDouble("heart_rate_5m_avg_bpm"), 0.001)
        assertEquals(5, passiveLatest.getInt("heart_rate_5m_samples"))

        assertFalse(clearAcceptedMeasureHeartRateLatestFields(rawHeartRateLatest))
        assertTrue(rawHeartRateLatest.getBoolean("heart_rate_available"))
        assertEquals(118.0, rawHeartRateLatest.getDouble("heart_rate_bpm"), 0.001)
        assertEquals("sensor_type_heart_rate", rawHeartRateLatest.getString("heart_rate_source"))
        assertEquals(116.0, rawHeartRateLatest.getDouble("heart_rate_1m_avg_bpm"), 0.001)
        assertEquals(5, rawHeartRateLatest.getInt("heart_rate_5m_samples"))

        assertFalse(clearAcceptedMeasureHeartRateLatestFields(rawHeartbeatLatest))
        assertTrue(rawHeartbeatLatest.getBoolean("heart_rate_available"))
        assertEquals(118.0, rawHeartbeatLatest.getDouble("heart_rate_bpm"), 0.001)
        assertEquals("sensor_type_heart_beat", rawHeartbeatLatest.getString("heart_rate_source"))
        assertEquals(116.0, rawHeartbeatLatest.getDouble("heart_rate_1m_avg_bpm"), 0.001)
        assertEquals(5, rawHeartbeatLatest.getInt("heart_rate_5m_samples"))

        assertTrue(clearAcceptedMeasureHeartRateLatestFields(measureLatest))
        assertFalse(measureLatest.getBoolean("heart_rate_available"))
        assertFalse(measureLatest.has("heart_rate_bpm"))
        assertFalse(measureLatest.has("heart_rate_at_ms"))
        assertFalse(measureLatest.has("heart_rate_source"))
        assertFalse(measureLatest.has("heart_rate_1m_avg_bpm"))
        assertFalse(measureLatest.has("heart_rate_5m_avg_bpm"))
        assertEquals("unavailable", measureLatest.getString("heart_rate_sample_quality"))
        assertEquals(0, measureLatest.getInt("heart_rate_5m_samples"))
    }

    @Test
    fun unavailableMeasureHeartRateStillClearsLegacySourceMissingSample() {
        val legacyLatest = JSONObject().apply {
            put("heart_rate_available", true)
            put("heart_rate_bpm", 118.0)
            put("heart_rate_at_ms", 99_000L)
            put("heart_rate_sample_quality", "accepted")
            put("heart_rate_1m_avg_bpm", 116.0)
            put("heart_rate_5m_avg_bpm", 110.0)
            put("heart_rate_1m_samples", 3)
            put("heart_rate_5m_samples", 5)
        }

        assertTrue(clearAcceptedMeasureHeartRateLatestFields(legacyLatest))
        assertFalse(legacyLatest.getBoolean("heart_rate_available"))
        assertFalse(legacyLatest.has("heart_rate_bpm"))
        assertFalse(legacyLatest.has("heart_rate_at_ms"))
        assertEquals("unavailable", legacyLatest.getString("heart_rate_sample_quality"))
        assertEquals(0, legacyLatest.getInt("heart_rate_1m_samples"))
        assertEquals(0, legacyLatest.getInt("heart_rate_5m_samples"))
    }

    @Test
    fun acceptedMeasureHeartRateMarksMeasureSourceAvailableOnly() {
        val latest = JSONObject().apply {
            put("heart_rate_available", false)
            put("heart_rate_measure_available", false)
            put("passive_heart_rate_available", false)
        }

        putAcceptedHeartRateAvailabilityFields(latest, "health_services_measure")

        assertTrue(latest.getBoolean("heart_rate_available"))
        assertTrue(latest.getBoolean("heart_rate_measure_available"))
        assertFalse(latest.getBoolean("passive_heart_rate_available"))
    }

    @Test
    fun acceptedMeasureHeartRateRefreshesMeasureAvailabilityDiagnostic() {
        val latest = JSONObject().apply {
            put("heart_rate_available", false)
            put("heart_rate_measure_available", false)
            put("passive_heart_rate_available", true)
            put("heart_rate_availability_at_ms", 90_000L)
            put("heart_rate_availability_source", "permission")
            put("heart_rate_availability_reason", "READ_HEART_RATE missing")
            put("passive_heart_rate_availability_at_ms", 89_000L)
            put("passive_heart_rate_availability_source", "health_services_passive")
            put("passive_heart_rate_availability_reason", "sample accepted")
        }

        putAcceptedHeartRateAvailabilityFields(latest, "health_services_measure", 123_000L)

        assertTrue(latest.getBoolean("heart_rate_available"))
        assertTrue(latest.getBoolean("heart_rate_measure_available"))
        assertTrue(latest.getBoolean("passive_heart_rate_available"))
        assertEquals(123_000L, latest.getLong("heart_rate_availability_at_ms"))
        assertEquals("health_services_measure", latest.getString("heart_rate_availability_source"))
        assertEquals("sample accepted", latest.getString("heart_rate_availability_reason"))
        assertEquals(89_000L, latest.getLong("passive_heart_rate_availability_at_ms"))
        assertEquals("health_services_passive", latest.getString("passive_heart_rate_availability_source"))
    }

    @Test
    fun acceptedPassiveHeartRateMarksPassiveSourceAvailableOnly() {
        val latest = JSONObject().apply {
            put("heart_rate_available", false)
            put("heart_rate_measure_available", false)
            put("passive_heart_rate_available", false)
        }

        putAcceptedHeartRateAvailabilityFields(latest, "health_services_passive")

        assertTrue(latest.getBoolean("heart_rate_available"))
        assertFalse(latest.getBoolean("heart_rate_measure_available"))
        assertTrue(latest.getBoolean("passive_heart_rate_available"))
    }

    @Test
    fun acceptedPassiveHeartRateRefreshesPassiveAvailabilityDiagnosticOnly() {
        val latest = JSONObject().apply {
            put("heart_rate_available", false)
            put("heart_rate_measure_available", false)
            put("passive_heart_rate_available", false)
            put("heart_rate_availability_at_ms", 90_000L)
            put("heart_rate_availability_source", "health_services_measure")
            put("heart_rate_availability_reason", "UNAVAILABLE")
            put("passive_heart_rate_availability_at_ms", 88_000L)
            put("passive_heart_rate_availability_source", "permission")
            put("passive_heart_rate_availability_reason", "READ_HEALTH_DATA_IN_BACKGROUND missing")
        }

        putAcceptedHeartRateAvailabilityFields(latest, "health_services_passive", 124_000L)

        assertTrue(latest.getBoolean("heart_rate_available"))
        assertFalse(latest.getBoolean("heart_rate_measure_available"))
        assertTrue(latest.getBoolean("passive_heart_rate_available"))
        assertEquals(90_000L, latest.getLong("heart_rate_availability_at_ms"))
        assertEquals("health_services_measure", latest.getString("heart_rate_availability_source"))
        assertEquals("UNAVAILABLE", latest.getString("heart_rate_availability_reason"))
        assertEquals(124_000L, latest.getLong("passive_heart_rate_availability_at_ms"))
        assertEquals("health_services_passive", latest.getString("passive_heart_rate_availability_source"))
        assertEquals("sample accepted", latest.getString("passive_heart_rate_availability_reason"))
    }

    @Test
    fun acceptedUnknownHeartRateSourceDoesNotInventSourceAvailability() {
        val latest = JSONObject().apply {
            put("heart_rate_available", false)
            put("heart_rate_measure_available", false)
            put("passive_heart_rate_available", false)
        }

        putAcceptedHeartRateAvailabilityFields(latest, "external")

        assertTrue(latest.getBoolean("heart_rate_available"))
        assertFalse(latest.getBoolean("heart_rate_measure_available"))
        assertFalse(latest.getBoolean("passive_heart_rate_available"))
    }

    @Test
    fun acceptedRawHeartbeatHeartRateRefreshesGenericAvailabilityDiagnosticOnly() {
        val latest = JSONObject().apply {
            put("heart_rate_available", false)
            put("heart_rate_measure_available", false)
            put("passive_heart_rate_available", false)
            put("heart_rate_availability_at_ms", 90_000L)
            put("heart_rate_availability_source", "health_services_measure")
            put("heart_rate_availability_reason", "UNAVAILABLE")
        }

        putAcceptedHeartRateAvailabilityFields(latest, "sensor_type_heart_beat", 128_000L)

        assertTrue(latest.getBoolean("heart_rate_available"))
        assertFalse(latest.getBoolean("heart_rate_measure_available"))
        assertFalse(latest.getBoolean("passive_heart_rate_available"))
        assertEquals(128_000L, latest.getLong("heart_rate_availability_at_ms"))
        assertEquals("sensor_type_heart_beat", latest.getString("heart_rate_availability_source"))
        assertEquals("sample accepted", latest.getString("heart_rate_availability_reason"))
    }

    @Test
    fun acceptedTelemetryRefreshesAvailabilityDiagnosticsWithoutCoercingBadTimestamps() {
        val latest = JSONObject().apply {
            put("daily_metrics_availability_at_ms", 80_000L)
            put("daily_metrics_availability_source", "permission")
            put("daily_metrics_availability_reason", "ACTIVITY_RECOGNITION missing")
            put("passive_activity_availability_at_ms", 81_000L)
            put("passive_activity_availability_source", "permission")
            put("passive_activity_availability_reason", "ACTIVITY_RECOGNITION missing")
            put("hrv_availability_at_ms", 82_000L)
            put("hrv_availability_source", "sensor_type_heart_beat")
            put("hrv_availability_reason", "waiting for beat events")
        }

        putAcceptedAvailabilityDiagnosticLatestFields(latest, "daily_metrics", 125_000L, "health_services_passive")
        putAcceptedAvailabilityDiagnosticLatestFields(latest, "passive_activity", 126_000L, "health_services_passive")
        putAcceptedAvailabilityDiagnosticLatestFields(latest, "hrv_rmssd", 127_000L, "sensor_type_heart_beat")

        assertEquals(125_000L, latest.getLong("daily_metrics_availability_at_ms"))
        assertEquals("health_services_passive", latest.getString("daily_metrics_availability_source"))
        assertEquals("sample accepted", latest.getString("daily_metrics_availability_reason"))
        assertEquals(126_000L, latest.getLong("passive_activity_availability_at_ms"))
        assertEquals("health_services_passive", latest.getString("passive_activity_availability_source"))
        assertEquals("sample accepted", latest.getString("passive_activity_availability_reason"))
        assertEquals(127_000L, latest.getLong("hrv_availability_at_ms"))
        assertEquals("sensor_type_heart_beat", latest.getString("hrv_availability_source"))
        assertEquals("sample accepted", latest.getString("hrv_availability_reason"))

        putAcceptedAvailabilityDiagnosticLatestFields(latest, "daily_metrics", 0L, "ignored")
        assertEquals(125_000L, latest.getLong("daily_metrics_availability_at_ms"))
        assertEquals("health_services_passive", latest.getString("daily_metrics_availability_source"))
    }

    @Test
    fun offBodyMeasureAvailabilityClearsAcceptedPassiveSample() {
        val passiveLatest = JSONObject().apply {
            put("heart_rate_available", true)
            put("heart_rate_measure_available", false)
            put("passive_heart_rate_available", true)
            put("heart_rate_bpm", 118.0)
            put("heart_rate_at_ms", 99_000L)
            put("heart_rate_source", "health_services_passive")
            put("heart_rate_accuracy", "ACCURACY_HIGH")
            put("heart_rate_sample_quality", "accepted")
            put("heart_rate_1m_avg_bpm", 116.0)
            put("heart_rate_5m_avg_bpm", 110.0)
            put("heart_rate_trend_bpm_per_min", 3.0)
            put("heart_rate_1m_samples", 3)
            put("heart_rate_5m_samples", 5)
        }

        assertTrue(
            heartRateAvailabilityClearsAllAcceptedSamples(
                source = "health_services",
                reason = "UNAVAILABLE_DEVICE_OFF_BODY"
            )
        )
        clearAcceptedContactDependentVitalsLatestFields(passiveLatest)

        assertFalse(passiveLatest.getBoolean("heart_rate_available"))
        assertFalse(passiveLatest.has("heart_rate_bpm"))
        assertFalse(passiveLatest.has("heart_rate_at_ms"))
        assertFalse(passiveLatest.has("heart_rate_source"))
        assertFalse(passiveLatest.has("heart_rate_1m_avg_bpm"))
        assertFalse(passiveLatest.has("heart_rate_5m_avg_bpm"))
        assertEquals("unavailable", passiveLatest.getString("heart_rate_sample_quality"))
        assertEquals(0, passiveLatest.getInt("heart_rate_1m_samples"))
        assertEquals(0, passiveLatest.getInt("heart_rate_5m_samples"))
        assertFalse(passiveLatest.getBoolean("hrv_available"))
        assertFalse(passiveLatest.has("hrv_rmssd_ms"))
        assertEquals("unavailable", passiveLatest.getString("hrv_sample_quality"))
    }

    @Test
    fun genericMeasureAvailabilityDoesNotClearAllAcceptedSamples() {
        assertFalse(
            heartRateAvailabilityClearsAllAcceptedSamples(
                source = "health_services",
                reason = "UNAVAILABLE"
            )
        )
        assertTrue(
            heartRateAvailabilityClearsAllAcceptedSamples(
                source = "permission",
                reason = "BODY_SENSORS missing"
            )
        )
    }

    @Test
    fun rawHeartRateAvailabilityDoesNotMutateMeasureAvailabilityOrClearCurrentHr() {
        val latest = JSONObject().apply {
            put("heart_rate_available", true)
            put("heart_rate_measure_available", true)
            put("passive_heart_rate_available", false)
            put("heart_rate_bpm", 92.0)
            put("heart_rate_at_ms", 100_000L)
            put("heart_rate_source", "health_services_measure")
            put("heart_rate_sample_quality", "accepted")
            put("heart_rate_1m_avg_bpm", 91.0)
            put("heart_rate_5m_avg_bpm", 88.0)
            put("heart_rate_1m_samples", 3)
            put("heart_rate_5m_samples", 5)
        }

        val sideEffects = putHeartRateAvailabilityLatestFields(
            latest = latest,
            available = false,
            source = "sensor_type_heart_rate",
            reason = "registration failed"
        )

        assertFalse(sideEffects.clearAcceptedHeartRateMemory)
        assertFalse(sideEffects.clearAcceptedHrvMemory)
        assertTrue(latest.getBoolean("heart_rate_available"))
        assertTrue(latest.getBoolean("heart_rate_measure_available"))
        assertEquals(92.0, latest.getDouble("heart_rate_bpm"), 0.001)
        assertEquals(100_000L, latest.getLong("heart_rate_at_ms"))
        assertEquals("health_services_measure", latest.getString("heart_rate_source"))
        assertEquals(91.0, latest.getDouble("heart_rate_1m_avg_bpm"), 0.001)
        assertEquals(5, latest.getInt("heart_rate_5m_samples"))
    }

    @Test
    fun measureAvailabilityClearsOnlyMeasureOrLegacyHrMemory() {
        val measureLatest = JSONObject().apply {
            put("heart_rate_available", true)
            put("heart_rate_measure_available", true)
            put("heart_rate_bpm", 92.0)
            put("heart_rate_at_ms", 100_000L)
            put("heart_rate_source", "health_services_measure")
            put("heart_rate_sample_quality", "accepted")
            put("heart_rate_1m_samples", 3)
            put("heart_rate_5m_samples", 5)
        }
        val rawLatest = JSONObject(measureLatest.toString()).apply {
            put("heart_rate_source", "sensor_type_heart_rate")
        }

        val measureSideEffects = putHeartRateAvailabilityLatestFields(
            latest = measureLatest,
            available = false,
            source = "health_services_measure",
            reason = "UNAVAILABLE"
        )
        val rawSideEffects = putHeartRateAvailabilityLatestFields(
            latest = rawLatest,
            available = false,
            source = "health_services_measure",
            reason = "UNAVAILABLE"
        )

        assertTrue(measureSideEffects.clearAcceptedHeartRateMemory)
        assertFalse(measureSideEffects.clearAcceptedHrvMemory)
        assertFalse(measureLatest.getBoolean("heart_rate_available"))
        assertFalse(measureLatest.has("heart_rate_bpm"))
        assertEquals("unavailable", measureLatest.getString("heart_rate_sample_quality"))

        assertFalse(rawSideEffects.clearAcceptedHeartRateMemory)
        assertFalse(rawSideEffects.clearAcceptedHrvMemory)
        assertTrue(rawLatest.getBoolean("heart_rate_available"))
        assertEquals(92.0, rawLatest.getDouble("heart_rate_bpm"), 0.001)
        assertEquals("sensor_type_heart_rate", rawLatest.getString("heart_rate_source"))
    }

    @Test
    fun permissionHeartRateAvailabilityClearsContactDependentVitalsAcrossSources() {
        val latest = JSONObject().apply {
            put("heart_rate_available", true)
            put("heart_rate_measure_available", true)
            put("passive_heart_rate_available", true)
            put("heart_rate_bpm", 92.0)
            put("heart_rate_at_ms", 100_000L)
            put("heart_rate_source", "sensor_type_heart_rate")
            put("heart_rate_sample_quality", "accepted")
            put("hrv_available", true)
                put("hrv_source", "sensor_type_heart_beat")
            put("hrv_rmssd_ms", 42.0)
            put("hrv_at_ms", 100_000L)
            put("hrv_sample_quality", "accepted")
        }

        val sideEffects = putHeartRateAvailabilityLatestFields(
            latest = latest,
            available = false,
            source = "permission",
            reason = "READ_HEART_RATE missing"
        )

        assertTrue(sideEffects.clearAcceptedHeartRateMemory)
        assertTrue(sideEffects.clearAcceptedHrvMemory)
        assertFalse(latest.getBoolean("heart_rate_measure_available"))
        assertFalse(latest.getBoolean("passive_heart_rate_available"))
        assertFalse(latest.getBoolean("heart_rate_available"))
        assertFalse(latest.has("heart_rate_bpm"))
        assertFalse(latest.getBoolean("hrv_available"))
        assertFalse(latest.has("hrv_rmssd_ms"))
    }

    @Test
    fun passiveHeartRateOffWristAvailabilityClearsContactDependentVitalsAcrossSources() {
        val latest = JSONObject().apply {
            put("heart_rate_available", true)
            put("heart_rate_measure_available", true)
            put("passive_heart_rate_available", true)
            put("heart_rate_bpm", 92.0)
            put("heart_rate_at_ms", 100_000L)
            put("heart_rate_source", "health_services_measure")
            put("heart_rate_sample_quality", "accepted")
            put("hrv_available", true)
                put("hrv_source", "sensor_type_heart_beat")
            put("hrv_rmssd_ms", 42.0)
            put("hrv_at_ms", 100_000L)
            put("hrv_sample_quality", "accepted")
        }

        val sideEffects = putPassiveHeartRateAvailabilityLatestFields(
            latest = latest,
            available = false,
            source = "health_services_passive",
            reason = "UNAVAILABLE_DEVICE_OFF_BODY"
        )

        assertTrue(sideEffects.clearAcceptedHeartRateMemory)
        assertTrue(sideEffects.clearAcceptedHrvMemory)
        assertFalse(latest.getBoolean("heart_rate_measure_available"))
        assertFalse(latest.getBoolean("passive_heart_rate_available"))
        assertFalse(latest.getBoolean("heart_rate_available"))
        assertFalse(latest.has("heart_rate_bpm"))
        assertFalse(latest.getBoolean("hrv_available"))
        assertFalse(latest.has("hrv_rmssd_ms"))
    }

    @Test
    fun availabilityDiagnosticsPersistAndParseForAgent() {
        val latest = JSONObject().apply {
            put("recording", true)
            put("pending_local_chunks", 0)
            put("hrv_available", false)
        }

        putAvailabilityDiagnosticLatestFields(
            latest = latest,
            metric = "hrv_rmssd",
            atMs = 98_000L,
            source = "sensor_type_heart_beat",
            reason = "waiting for beat events"
        )
        putAvailabilityDiagnosticLatestFields(
            latest = latest,
            metric = "passive_heart_rate",
            atMs = 97_000L,
            source = "health_services_passive",
            reason = "background permission missing"
        )
        putAvailabilityDiagnosticLatestFields(
            latest = latest,
            metric = "daily_metrics",
            atMs = 96_000L,
            source = "health_services_passive",
            reason = "ACTIVITY_RECOGNITION missing"
        )
        putAvailabilityDiagnosticLatestFields(
            latest = latest,
            metric = "passive_activity",
            atMs = 95_000L,
            source = "health_services_passive",
            reason = "registration failed"
        )

        assertEquals(98_000L, latest.getLong("hrv_availability_at_ms"))
        assertEquals("sensor_type_heart_beat", latest.getString("hrv_availability_source"))
        assertEquals("waiting for beat events", latest.getString("hrv_availability_reason"))
        assertEquals(97_000L, latest.getLong("passive_heart_rate_availability_at_ms"))
        assertEquals("health_services_passive", latest.getString("passive_heart_rate_availability_source"))
        assertEquals("background permission missing", latest.getString("passive_heart_rate_availability_reason"))
        assertEquals(96_000L, latest.getLong("daily_metrics_availability_at_ms"))
        assertEquals("health_services_passive", latest.getString("daily_metrics_availability_source"))
        assertEquals("ACTIVITY_RECOGNITION missing", latest.getString("daily_metrics_availability_reason"))
        assertEquals(95_000L, latest.getLong("passive_activity_availability_at_ms"))
        assertEquals("health_services_passive", latest.getString("passive_activity_availability_source"))
        assertEquals("registration failed", latest.getString("passive_activity_availability_reason"))

        val parsedLatest = HealthMetricsLatest.fromJson(latest)
        assertFalse(parsedLatest.hrvAvailable)
        assertEquals(98_000L, parsedLatest.hrvAvailabilityAtMs)
        assertEquals("sensor_type_heart_beat", parsedLatest.hrvAvailabilitySource)
        assertEquals("waiting for beat events", parsedLatest.hrvAvailabilityReason)
        assertEquals(97_000L, parsedLatest.passiveHeartRateAvailabilityAtMs)
        assertEquals("health_services_passive", parsedLatest.passiveHeartRateAvailabilitySource)
        assertEquals("background permission missing", parsedLatest.passiveHeartRateAvailabilityReason)
        assertEquals(96_000L, parsedLatest.dailyMetricsAvailabilityAtMs)
        assertEquals("health_services_passive", parsedLatest.dailyMetricsAvailabilitySource)
        assertEquals("ACTIVITY_RECOGNITION missing", parsedLatest.dailyMetricsAvailabilityReason)
        assertEquals(95_000L, parsedLatest.passiveActivityAvailabilityAtMs)
        assertEquals("health_services_passive", parsedLatest.passiveActivityAvailabilitySource)
        assertEquals("registration failed", parsedLatest.passiveActivityAvailabilityReason)

        val status = ClawHarkStatus.fromJson(latest.toString())
        assertFalse(status.hrvAvailable)
        assertEquals(98_000L, status.hrvAvailabilityAtMs)
        assertEquals("sensor_type_heart_beat", status.hrvAvailabilitySource)
        assertEquals("waiting for beat events", status.hrvAvailabilityReason)
        assertEquals(97_000L, status.passiveHeartRateAvailabilityAtMs)
        assertEquals("health_services_passive", status.passiveHeartRateAvailabilitySource)
        assertEquals("background permission missing", status.passiveHeartRateAvailabilityReason)
        assertEquals(96_000L, status.dailyMetricsAvailabilityAtMs)
        assertEquals("health_services_passive", status.dailyMetricsAvailabilitySource)
        assertEquals("ACTIVITY_RECOGNITION missing", status.dailyMetricsAvailabilityReason)
        assertEquals(95_000L, status.passiveActivityAvailabilityAtMs)
        assertEquals("health_services_passive", status.passiveActivityAvailabilitySource)
        assertEquals("registration failed", status.passiveActivityAvailabilityReason)
    }

    @Test
    fun unavailableHrvClearsAcceptedRmssdWithoutLosingBaselineOrRejectedDiagnostics() {
        val latest = JSONObject().apply {
            put("hrv_available", false)
            put("hrv_rmssd_ms", 18.0)
            put("hrv_at_ms", 99_000L)
            put("hrv_source", "sensor_type_heart_beat")
            put("hrv_sample_quality", "accepted")
            put("hrv_quality", 0.88)
            put("hrv_window_ms", 45_000.0)
            put("hrv_mean_heart_rate_bpm", 76.0)
            put("hrv_sdnn_ms", 22.0)
            put("hrv_pnn50_pct", 12.0)
            put("hrv_clean_rr_count", 34)
            put("hrv_raw_rr_count", 36)
            put("hrv_rejected_rr_count", 2)
            put("hrv_low_confidence_rr_count", 1)
            put("hrv_baseline_rmssd_ms", 54.0)
            put("hrv_baseline_samples", 8)
            put("hrv_rmssd_rejected_reason", "low_quality")
            put("hrv_rmssd_rejected_at_ms", 98_000L)
        }

        clearAcceptedHrvLatestFields(latest)
        latest.put("hrv_available", true)

        assertFalse(latest.has("hrv_rmssd_ms"))
        assertFalse(latest.has("hrv_at_ms"))
        assertFalse(latest.has("hrv_source"))
        assertFalse(latest.has("hrv_quality"))
        assertFalse(latest.has("hrv_window_ms"))
        assertFalse(latest.has("hrv_mean_heart_rate_bpm"))
        assertFalse(latest.has("hrv_sdnn_ms"))
        assertFalse(latest.has("hrv_pnn50_pct"))
        assertEquals("unavailable", latest.getString("hrv_sample_quality"))
        assertEquals(0, latest.getInt("hrv_clean_rr_count"))
        assertEquals(0, latest.getInt("hrv_raw_rr_count"))
        assertEquals(0, latest.getInt("hrv_rejected_rr_count"))
        assertEquals(0, latest.getInt("hrv_low_confidence_rr_count"))
        assertEquals(54.0, latest.getDouble("hrv_baseline_rmssd_ms"), 0.001)
        assertEquals("low_quality", latest.getString("hrv_rmssd_rejected_reason"))

        val parsed = HealthMetricsLatest.fromJson(latest)
        assertNull(parsed.hrvRmssdMs)
        assertEquals(0L, parsed.hrvAtMs)
        assertEquals(true, parsed.hrvAvailable)
        assertFalse(parsed.hrvRmssdMs != null && HealthSignalFreshness.isHrvFresh(parsed.hrvAtMs, 100_000L))
    }

    @Test
    fun latestParserDropsUnavailableHrvSampleFieldsEvenWhenBridgeStillHasOldRmssd() {
        val latest = JSONObject().apply {
            put("hrv_available", false)
            put("hrv_rmssd_ms", 44.0)
            put("hrv_at_ms", 100_000L)
            put("hrv_source", "sensor_type_heart_beat")
            put("hrv_sample_quality", "accepted")
            put("hrv_quality", 0.88)
            put("hrv_window_ms", 45_000.0)
            put("hrv_window_start_ms", 55_000L)
            put("hrv_window_end_ms", 100_000L)
            put("hrv_mean_heart_rate_bpm", 76.0)
            put("hrv_sdnn_ms", 22.0)
            put("hrv_pnn50_pct", 12.0)
            put("hrv_1m_avg_ms", 45.0)
            put("hrv_5m_avg_ms", 46.0)
            put("hrv_trend_ms_per_min", -1.5)
            put("hrv_1m_samples", 2)
            put("hrv_5m_samples", 3)
            put("hrv_clean_rr_count", 34)
            put("hrv_raw_rr_count", 36)
            put("hrv_rejected_rr_count", 2)
            put("hrv_low_confidence_rr_count", 1)
            put("hrv_availability_at_ms", 101_000L)
            put("hrv_availability_source", "sensor_type_heart_beat")
            put("hrv_availability_reason", "sensor unavailable")
        }

        val parsed = HealthMetricsLatest.fromJson(latest, preserveInvalidCurrentVitals = true)

        assertFalse(parsed.hrvAvailable)
        assertNull(parsed.hrvRmssdMs)
        assertEquals(0L, parsed.hrvAtMs)
        assertNull(parsed.hrvSource)
        assertNull(parsed.hrvQuality)
        assertNull(parsed.hrvWindowMs)
        assertEquals(0L, parsed.hrvWindowStartMs)
        assertEquals(0L, parsed.hrvWindowEndMs)
        assertNull(parsed.hrvMeanHeartRateBpm)
        assertNull(parsed.hrvSdnnMs)
        assertNull(parsed.hrvPnn50Pct)
        assertNull(parsed.hrvAvg1mMs)
        assertNull(parsed.hrvAvg5mMs)
        assertNull(parsed.hrvTrendMsPerMin)
        assertEquals(0, parsed.hrvSamples1m)
        assertEquals(0, parsed.hrvSamples5m)
        assertEquals(0, parsed.hrvCleanRrCount)
        assertEquals(0, parsed.hrvRawRrCount)
        assertEquals(0, parsed.hrvRejectedRrCount)
        assertEquals(0, parsed.hrvLowConfidenceRrCount)
        assertEquals("sensor unavailable", parsed.hrvAvailabilityReason)
    }

    @Test
    fun readersDoNotPromoteNonAcceptedCurrentVitalsWithPlausibleValues() {
        val latest = JSONObject().apply {
            put("heart_rate_available", true)
            put("heart_rate_bpm", 92.0)
            put("heart_rate_at_ms", 100_000L)
            put("heart_rate_source", "health_services_measure")
            put("heart_rate_accuracy", "ACCURACY_HIGH")
            put("heart_rate_sample_quality", "rejected")
            put("heart_rate_1m_avg_bpm", 91.0)
            put("heart_rate_5m_avg_bpm", 90.0)
            put("heart_rate_1m_samples", 4)
            put("heart_rate_5m_samples", 8)
            put("heart_rate_rejected_reason", "low_accuracy")
            put("heart_rate_rejected_at_ms", 100_000L)
            put("heart_rate_rejected_source", "health_services_measure")
            put("heart_rate_rejected_accuracy", "ACCURACY_LOW")

            put("hrv_available", true)
                put("hrv_source", "sensor_type_heart_beat")
            put("hrv_rmssd_ms", 42.0)
            put("hrv_at_ms", 100_000L)
            put("hrv_source", "sensor_type_heart_beat")
            put("hrv_sample_quality", "low_quality")
            put("hrv_quality", 0.42)
            put("hrv_window_ms", 45_000.0)
            put("hrv_window_start_ms", 55_000L)
            put("hrv_window_end_ms", 100_000L)
            put("hrv_mean_heart_rate_bpm", 76.0)
            put("hrv_sdnn_ms", 22.0)
            put("hrv_pnn50_pct", 12.0)
            put("hrv_1m_avg_ms", 43.0)
            put("hrv_5m_avg_ms", 44.0)
            put("hrv_1m_samples", 2)
            put("hrv_5m_samples", 5)
            put("hrv_clean_rr_count", 30)
            put("hrv_raw_rr_count", 34)
            put("hrv_rmssd_rejected_reason", "low_quality")
            put("hrv_rmssd_rejected_at_ms", 100_000L)
            put("hrv_rmssd_rejected_quality", 0.42)
            put("hrv_rmssd_rejected_clean_rr_count", 30)
            put("hrv_rmssd_rejected_raw_rr_count", 34)
        }

        val parsedLatest = HealthMetricsLatest.fromJson(latest, preserveInvalidCurrentVitals = true)
        assertNull(parsedLatest.heartRateBpm)
        assertEquals(0L, parsedLatest.heartRateAtMs)
        assertNull(parsedLatest.heartRateSource)
        assertEquals(0, parsedLatest.heartRateSamples1m)
        assertEquals(0, parsedLatest.heartRateSamples5m)
        assertEquals("rejected", parsedLatest.heartRateSampleQuality)
        assertEquals("low_accuracy", parsedLatest.heartRateRejectedReason)
        assertNull(parsedLatest.hrvRmssdMs)
        assertEquals(0L, parsedLatest.hrvAtMs)
        assertNull(parsedLatest.hrvSource)
        assertNull(parsedLatest.hrvQuality)
        assertEquals(0, parsedLatest.hrvSamples1m)
        assertEquals(0, parsedLatest.hrvSamples5m)
        assertEquals("low_quality", parsedLatest.hrvSampleQuality)
        assertEquals("low_quality", parsedLatest.hrvRmssdRejectedReason)
        val signal = HealthSignalFreshness.stressSignal(parsedLatest, nowMs = 100_500L)
        assertFalse(signal.any { it.startsWith("hr=") })
        assertFalse(signal.any { it.startsWith("rmssd=") })
        assertTrue(signal.contains("hr_rejected=low_accuracy"))
        assertTrue(signal.contains("hrv_rejected=low_quality"))

        val parsedStatus = ClawHarkStatus.fromJson(latest.toString())
        assertNull(parsedStatus.heartRateBpm)
        assertEquals(0L, parsedStatus.heartRateAtMs)
        assertNull(parsedStatus.heartRateSource)
        assertEquals("rejected", parsedStatus.heartRateSampleQuality)
        assertEquals("HR low accuracy", HeartRatePresentation.select(parsedStatus, nowMs = 100_500L).title)
        assertNull(parsedStatus.hrvRmssdMs)
        assertEquals(0L, parsedStatus.hrvAtMs)
        assertNull(parsedStatus.hrvSource)
        assertNull(parsedStatus.hrvQuality)
        assertEquals("low_quality", parsedStatus.hrvSampleQuality)
        assertEquals("HRV low quality q42%", HrvPresentationCopy.select(parsedStatus, nowMs = 100_500L).line)
    }

    @Test
    fun rejectedHrvLatestFieldsPersistSourceAndClearAcceptedSource() {
        val latest = JSONObject().apply {
            put("hrv_rmssd_ms", 42.0)
            put("hrv_at_ms", 99_000L)
            put("hrv_source", "sensor_type_heart_beat")
        }

        putRejectedHrvLatestFields(
            latest = latest,
            rmssdMs = 12.0,
            atMs = 100_000L,
            source = "sensor_type_heart_beat",
            reason = "low_quality",
            quality = 0.42,
            windowMs = 45_000.0,
            meanHeartRateBpm = 118.0,
            cleanRrCount = 25,
            rawRrCount = 42,
            rejectedRrCount = 17,
            lowConfidenceRrCount = 9
        )

        assertFalse(latest.has("hrv_rmssd_ms"))
        assertFalse(latest.has("hrv_at_ms"))
        assertFalse(latest.has("hrv_source"))
        assertEquals(12.0, latest.getDouble("hrv_rmssd_rejected_ms"), 0.001)
        assertEquals(100_000L, latest.getLong("hrv_rmssd_rejected_at_ms"))
        assertEquals("sensor_type_heart_beat", latest.getString("hrv_rmssd_rejected_source"))
        assertEquals("low_quality", latest.getString("hrv_rmssd_rejected_reason"))

        val parsed = HealthMetricsLatest.fromJson(latest)
        assertNull(parsed.hrvRmssdMs)
        assertEquals("sensor_type_heart_beat", parsed.hrvRmssdRejectedSource)
    }

    @Test
    fun dailyMetricCounterResetClearsFreshMovementRateFields() {
        val latest = JSONObject().apply {
            put("steps_daily", 12_400.0)
            put("steps_daily_at_ms", 99_000L)
            put("steps_delta", 48.0)
            put("steps_delta_window_ms", 60_000L)
            put("steps_per_min", 48.0)
            put("steps_per_min_at_ms", 99_000L)
        }

        putDailyMetricRateLatestFields(
            latest = latest,
            atMs = 100_000L,
            rate = null,
            deltaKey = "steps_delta",
            windowKey = "steps_delta_window_ms",
            perMinuteKey = "steps_per_min",
            currentValue = 12.0,
            previousValue = 12_400.0,
            previousAtMs = 99_000L
        )

        assertFalse(latest.has("steps_delta"))
        assertFalse(latest.has("steps_delta_window_ms"))
        assertFalse(latest.has("steps_per_min"))
        assertFalse(latest.has("steps_per_min_at_ms"))
    }

    @Test
    fun tooFrequentDailyMetricUpdateKeepsRecentMovementRateFields() {
        val latest = JSONObject().apply {
            put("distance_delta_m", 30.0)
            put("distance_delta_window_ms", 60_000L)
            put("distance_m_per_min", 30.0)
            put("distance_m_per_min_at_ms", 99_000L)
        }

        putDailyMetricRateLatestFields(
            latest = latest,
            atMs = 104_000L,
            rate = null,
            deltaKey = "distance_delta_m",
            windowKey = "distance_delta_window_ms",
            perMinuteKey = "distance_m_per_min",
            currentValue = 1_034.0,
            previousValue = 1_030.0,
            previousAtMs = 99_000L
        )

        assertEquals(30.0, latest.getDouble("distance_delta_m"), 0.001)
        assertEquals(60_000L, latest.getLong("distance_delta_window_ms"))
        assertEquals(30.0, latest.getDouble("distance_m_per_min"), 0.001)
        assertEquals(99_000L, latest.getLong("distance_m_per_min_at_ms"))
    }

    @Test
    fun staleDailyMetricRateFieldsClearOnAdvancedCounterSample() {
        val latest = JSONObject().apply {
            put("steps_delta", 42.0)
            put("steps_delta_window_ms", 60_000L)
            put("steps_per_min", 42.0)
            put("steps_per_min_at_ms", 100_000L)
        }

        putDailyMetricRateLatestFields(
            latest = latest,
            atMs = 400_001L,
            rate = null,
            deltaKey = "steps_delta",
            windowKey = "steps_delta_window_ms",
            perMinuteKey = "steps_per_min",
            currentValue = 1_500.0,
            previousValue = 1_460.0,
            previousAtMs = 100_000L
        )

        assertFalse(latest.has("steps_delta"))
        assertFalse(latest.has("steps_delta_window_ms"))
        assertFalse(latest.has("steps_per_min"))
        assertFalse(latest.has("steps_per_min_at_ms"))
    }

    @Test
    fun implausibleDailyMetricJumpClearsFreshMovementRateFields() {
        val latest = JSONObject().apply {
            put("steps_daily", 1_000.0)
            put("steps_daily_at_ms", 99_000L)
            put("steps_delta", 48.0)
            put("steps_delta_window_ms", 60_000L)
            put("steps_per_min", 48.0)
            put("steps_per_min_at_ms", 99_000L)
            put("movement_active", true)
            put("movement_at_ms", 99_000L)
        }

        putDailyMetricRateLatestFields(
            latest = latest,
            atMs = 159_000L,
            rate = HealthMetricsMath.dailyMetricRatePerMinute(
                currentValue = 1_400.0,
                atMs = 159_000L,
                previousValue = 1_000.0,
                previousAtMs = 99_000L,
                maxPerMinute = HealthMetricsMath.MAX_DAILY_STEPS_PER_MIN
            ),
            deltaKey = "steps_delta",
            windowKey = "steps_delta_window_ms",
            perMinuteKey = "steps_per_min",
            currentValue = 1_400.0,
            previousValue = 1_000.0,
            previousAtMs = 99_000L,
            maxPerMinute = HealthMetricsMath.MAX_DAILY_STEPS_PER_MIN
        )
        putMovementLatestFields(latest, 159_000L)

        assertFalse(latest.has("steps_delta"))
        assertFalse(latest.has("steps_delta_window_ms"))
        assertFalse(latest.has("steps_per_min"))
        assertFalse(latest.has("steps_per_min_at_ms"))
        assertFalse(latest.getBoolean("movement_active"))
        assertFalse(latest.has("movement_at_ms"))
        assertFalse(latest.has("movement_source"))
    }

    @Test
    fun unavailableDailyMetricsClearsRateEvidenceWithoutDeletingDailyTotals() {
        val latest = JSONObject().apply {
            put("steps_daily", 12_400.0)
            put("steps_daily_at_ms", 99_000L)
            put("distance_daily_m", 8_100.0)
            put("distance_daily_m_at_ms", 99_000L)
            put("steps_delta", 48.0)
            put("steps_delta_window_ms", 60_000L)
            put("steps_per_min", 48.0)
            put("steps_per_min_at_ms", 99_000L)
            put("distance_delta_m", 90.0)
            put("distance_delta_window_ms", 60_000L)
            put("distance_m_per_min", 90.0)
            put("distance_m_per_min_at_ms", 99_000L)
            put("calories_delta", 6.0)
            put("calories_delta_window_ms", 60_000L)
            put("calories_per_min", 6.0)
            put("calories_per_min_at_ms", 99_000L)
            put("movement_active", true)
            put("movement_at_ms", 99_000L)
        }

        clearDailyMetricMovementLatestFields(latest)
        putMovementLatestFields(latest, 100_000L)

        assertEquals(12_400.0, latest.getDouble("steps_daily"), 0.001)
        assertEquals(99_000L, latest.getLong("steps_daily_at_ms"))
        assertEquals(8_100.0, latest.getDouble("distance_daily_m"), 0.001)
        assertEquals(99_000L, latest.getLong("distance_daily_m_at_ms"))
        assertFalse(latest.has("steps_delta"))
        assertFalse(latest.has("steps_delta_window_ms"))
        assertFalse(latest.has("steps_per_min"))
        assertFalse(latest.has("steps_per_min_at_ms"))
        assertFalse(latest.has("distance_delta_m"))
        assertFalse(latest.has("distance_delta_window_ms"))
        assertFalse(latest.has("distance_m_per_min"))
        assertFalse(latest.has("distance_m_per_min_at_ms"))
        assertFalse(latest.has("calories_delta"))
        assertFalse(latest.has("calories_delta_window_ms"))
        assertFalse(latest.has("calories_per_min"))
        assertFalse(latest.has("calories_per_min_at_ms"))
        assertFalse(latest.getBoolean("movement_active"))
        assertFalse(latest.has("movement_at_ms"))
        assertFalse(latest.has("movement_source"))
    }

    @Test
    fun movementFieldsUseFreshCalorieRateAsUnderlyingMovementEvidence() {
        val latest = JSONObject().apply {
            put("calories_delta", 6.0)
            put("calories_delta_window_ms", 60_000L)
            put("calories_per_min", 6.0)
            put("calories_per_min_at_ms", 99_000L)
        }

        putMovementLatestFields(latest, 100_000L)

        assertTrue(latest.getBoolean("movement_active"))
        assertEquals(99_000L, latest.getLong("movement_at_ms"))
        assertEquals("calories_per_min", latest.getString("movement_source"))
    }

    @Test
    fun movementFieldsUseUnderlyingMovementEvidenceTimestamp() {
        val latest = JSONObject().apply {
            put("steps_delta", 42.0)
            put("steps_delta_window_ms", 60_000L)
            put("steps_per_min", 42.0)
            put("steps_per_min_at_ms", 99_000L)
            put("movement_active", true)
            put("movement_at_ms", 100_000L)
        }

        putMovementLatestFields(latest, 100_000L)

        assertTrue(latest.getBoolean("movement_active"))
        assertEquals(99_000L, latest.getLong("movement_at_ms"))
        assertEquals("steps_per_min", latest.getString("movement_source"))

        putMovementLatestFields(latest, 1_000_001L)

        assertFalse(latest.getBoolean("movement_active"))
        assertFalse(latest.has("movement_at_ms"))
        assertFalse(latest.has("movement_source"))
    }

    @Test
    fun latestParserPreservesDailyMetricTimestampsAndAvailability() {
        val parsed = HealthMetricsLatest.fromJson(
            JSONObject().apply {
                put("daily_metrics_available", true)
                put("passive_activity_available", true)
                put("passive_heart_rate_available", true)
                put("steps_daily", 12_400.0)
                put("steps_daily_at_ms", 99_000L)
                put("calories_daily", 1_640.0)
                put("calories_daily_at_ms", 99_100L)
                put("calories_delta", 6.0)
                put("calories_delta_window_ms", 60_000L)
                put("calories_per_min", 6.0)
                put("calories_per_min_at_ms", 99_100L)
                put("distance_daily_m", 8_100.0)
                put("distance_daily_m_at_ms", 99_200L)
                put("movement_active", true)
                put("movement_at_ms", 99_500L)
                put("movement_source", "activity_state")
                put("daily_metric_rejected_metric", "steps_daily")
                put("daily_metric_rejected_value", 99_999.0)
                put("daily_metric_rejected_at_ms", 99_300L)
                put("daily_metric_rejected_sample_at_ms", 106_000L)
                put("daily_metric_rejected_source", "health_services_passive")
                put("daily_metric_rejected_reason", "future_timestamp")
                put("user_activity_rejected_state", "USER_ACTIVITY_EXERCISE")
                put("user_activity_rejected_exercise_type", "BIKING")
                put("user_activity_rejected_at_ms", 99_400L)
                put("user_activity_rejected_sample_at_ms", 106_100L)
                put("user_activity_rejected_source", "health_services")
                put("user_activity_rejected_reason", "future_timestamp")
            }
        )

        assertEquals(true, parsed.dailyMetricsAvailable)
        assertEquals(true, parsed.passiveActivityAvailable)
        assertEquals(true, parsed.passiveHeartRateAvailable)
        assertEquals(12_400.0, parsed.stepsDaily!!, 0.001)
        assertEquals(99_000L, parsed.stepsDailyAtMs)
        assertEquals(1_640.0, parsed.caloriesDaily!!, 0.001)
        assertEquals(99_100L, parsed.caloriesDailyAtMs)
        assertEquals(6.0, parsed.caloriesDelta!!, 0.001)
        assertEquals(60_000L, parsed.caloriesDeltaWindowMs)
        assertEquals(6.0, parsed.caloriesPerMin!!, 0.001)
        assertEquals(99_100L, parsed.caloriesPerMinAtMs)
        assertEquals(8_100.0, parsed.distanceDailyM!!, 0.001)
        assertEquals(99_200L, parsed.distanceDailyMAtMs)
        assertTrue(parsed.movementActive)
        assertEquals(99_500L, parsed.movementAtMs)
        assertEquals("activity_state", parsed.movementSource)
        assertEquals("steps_daily", parsed.dailyMetricRejectedMetric)
        assertEquals(99_999.0, parsed.dailyMetricRejectedValue!!, 0.001)
        assertEquals(99_300L, parsed.dailyMetricRejectedAtMs)
        assertEquals(106_000L, parsed.dailyMetricRejectedSampleAtMs)
        assertEquals("health_services_passive", parsed.dailyMetricRejectedSource)
        assertEquals("future_timestamp", parsed.dailyMetricRejectedReason)
        assertEquals("USER_ACTIVITY_EXERCISE", parsed.userActivityRejectedState)
        assertEquals("BIKING", parsed.userActivityRejectedExerciseType)
        assertEquals(99_400L, parsed.userActivityRejectedAtMs)
        assertEquals(106_100L, parsed.userActivityRejectedSampleAtMs)
        assertEquals("health_services", parsed.userActivityRejectedSource)
        assertEquals("future_timestamp", parsed.userActivityRejectedReason)
    }

    @Test
    fun unavailableDailyMetricsLeavesFreshPassiveActivityMovementContext() {
        val latest = JSONObject().apply {
            put("steps_delta", 42.0)
            put("steps_delta_window_ms", 60_000L)
            put("steps_per_min", 42.0)
            put("steps_per_min_at_ms", 99_000L)
            put("activity_state", "USER_ACTIVITY_ACTIVE")
            put("activity_at_ms", 99_500L)
            put("movement_active", true)
            put("movement_at_ms", 99_000L)
        }

        clearDailyMetricMovementLatestFields(latest)
        putMovementLatestFields(latest, 100_000L)

        assertFalse(latest.has("steps_delta"))
        assertFalse(latest.has("steps_delta_window_ms"))
        assertFalse(latest.has("steps_per_min"))
        assertFalse(latest.has("steps_per_min_at_ms"))
        assertFalse(latest.getBoolean("movement_active"))
        assertFalse(latest.has("movement_at_ms"))
        assertFalse(latest.has("movement_source"))
        assertEquals("USER_ACTIVITY_ACTIVE", latest.getString("activity_state"))
        assertEquals(99_500L, latest.getLong("activity_at_ms"))
    }

    @Test
    fun unavailablePassiveActivityClearsActivityContextButKeepsMetricMovement() {
        val latest = JSONObject().apply {
            put("activity_state", "USER_ACTIVITY_EXERCISE")
            put("exercise_type", "BIKING")
            put("activity_at_ms", 99_500L)
            put("steps_delta", 42.0)
            put("steps_delta_window_ms", 60_000L)
            put("steps_per_min", 42.0)
            put("steps_per_min_at_ms", 99_000L)
            put("movement_active", true)
            put("movement_at_ms", 99_500L)
        }

        clearPassiveActivityLatestFields(latest)
        putMovementLatestFields(latest, 100_000L)

        assertFalse(latest.has("activity_state"))
        assertFalse(latest.has("exercise_type"))
        assertFalse(latest.has("activity_at_ms"))
        assertTrue(latest.getBoolean("movement_active"))
        assertEquals(99_000L, latest.getLong("movement_at_ms"))
        assertEquals("steps_per_min", latest.getString("movement_source"))
        assertEquals(42.0, latest.getDouble("steps_per_min"), 0.001)
        assertEquals(99_000L, latest.getLong("steps_per_min_at_ms"))
    }

    @Test
    fun appendsBatteryRuntimeTelemetryToHealthJsonlForDriveUpload() {
        val root = Files.createTempDirectory("health-store-battery-telemetry").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))

            store.appendBatteryTelemetry(
                JSONObject().apply {
                    put("type", "battery_runtime")
                    put("timestamp_ms", 100_000L)
                    put("battery_level", 82)
                    put("battery_average_drain_percent_per_hour", 5.5)
                    put("raw_heart_rate_sensor_available", true)
                }
            )

            val event = healthEvents(root).single()
            assertEquals("battery_runtime", event.getString("type"))
            assertEquals(82, event.getInt("battery_level"))
            assertEquals(5.5, event.getDouble("battery_average_drain_percent_per_hour"), 0.001)
            assertTrue(event.getBoolean("raw_heart_rate_sensor_available"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun appendEdaWritesAcceptedSampleAndRejectedDiagnostics() {
        val root = Files.createTempDirectory("health-store-eda").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))

            store.appendEda(
                skinConductanceUs = 3.5,
                status = 0,
                source = SAMSUNG_HEALTH_SENSOR_EDA_SOURCE,
                atMs = 100_000L,
                rawTimestamp = 99_000_000L,
                timestampMode = "elapsed_realtime_us"
            )
            store.appendEda(
                skinConductanceUs = 3.6,
                status = -10,
                source = SAMSUNG_HEALTH_SENSOR_EDA_SOURCE,
                atMs = 101_000L,
                rawTimestamp = 100_000_000L,
                timestampMode = "elapsed_realtime_us"
            )

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertTrue(latest.getBoolean("eda_available"))
            assertEquals(3.5, latest.getDouble("eda_skin_conductance_us"), 0.001)
            assertEquals(100_000L, latest.getLong("eda_at_ms"))
            assertEquals(99_000_000L, latest.getLong("eda_raw_timestamp"))
            assertEquals("elapsed_realtime_us", latest.getString("eda_timestamp_mode"))
            assertEquals(SAMSUNG_HEALTH_SENSOR_EDA_SOURCE, latest.getString("eda_source"))
            assertEquals("low_signal_quality", latest.getString("eda_rejected_reason"))
            assertEquals(101_000L, latest.getLong("eda_rejected_sample_at_ms"))
            assertEquals(100_000_000L, latest.getLong("eda_rejected_raw_timestamp"))
            assertEquals("elapsed_realtime_us", latest.getString("eda_rejected_timestamp_mode"))

            val typedLatest = store.latest()
            assertEquals(99_000_000L, typedLatest.edaRawTimestamp)
            assertEquals("elapsed_realtime_us", typedLatest.edaTimestampMode)

            val events = healthEvents(root)
            val eda = events.single { it.optString("type") == "eda" }
            val rejected = events.single { it.optString("type") == "eda_rejected" }
            assertEquals(3.5, eda.getDouble("eda_skin_conductance_us"), 0.001)
            assertEquals("accepted", eda.getString("eda_sample_quality"))
            assertEquals(99_000_000L, eda.getLong("eda_raw_timestamp"))
            assertEquals("elapsed_realtime_us", eda.getString("eda_timestamp_mode"))
            assertEquals("low_signal_quality", rejected.getString("reason"))
            assertEquals(-10, rejected.getInt("eda_status"))
            assertEquals(100_000_000L, rejected.getLong("eda_raw_timestamp"))
            assertEquals("elapsed_realtime_us", rejected.getString("eda_timestamp_mode"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun edaAvailabilityFailureClearsAcceptedProvenance() {
        val root = Files.createTempDirectory("health-store-eda-availability").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))

            store.appendEda(
                skinConductanceUs = 3.5,
                status = 0,
                source = SAMSUNG_HEALTH_SENSOR_EDA_SOURCE,
                atMs = 100_000L,
                rawTimestamp = 99_000_000L,
                timestampMode = "elapsed_realtime_us"
            )
            store.appendAvailability(
                metric = "eda",
                available = false,
                source = SAMSUNG_HEALTH_SENSOR_EDA_SOURCE,
                reason = "sensor unavailable",
                atMs = 101_000L
            )

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertFalse(latest.getBoolean("eda_available"))
            assertFalse(latest.has("eda_skin_conductance_us"))
            assertFalse(latest.has("eda_at_ms"))
            assertFalse(latest.has("eda_status"))
            assertFalse(latest.has("eda_source"))
            assertFalse(latest.has("eda_raw_timestamp"))
            assertFalse(latest.has("eda_timestamp_mode"))
            assertFalse(latest.has("eda_sample_quality"))
            assertEquals(SAMSUNG_HEALTH_SENSOR_EDA_SOURCE, latest.getString("eda_availability_source"))
            assertEquals("sensor unavailable", latest.getString("eda_availability_reason"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun appendEdaFeedsFreshStressAuditWithoutDisplayConfidence() {
        val root = Files.createTempDirectory("health-store-eda-stress").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val atMs = System.currentTimeMillis() - 1_000L

            store.appendEda(
                skinConductanceUs = 12.0,
                status = 0,
                source = SAMSUNG_HEALTH_SENSOR_EDA_SOURCE,
                atMs = atMs
            )

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertTrue(latest.getBoolean("eda_fresh"))
            assertEquals("accepted", latest.getString("eda_sample_quality"))
            assertEquals(74.0, latest.getDouble("stress_eda_score"), 0.001)
            assertFalse(RecorderBatteryLifePolicy.SAMSUNG_EDA_CONTINUOUS_TRACKING_ENABLED)
            assertTrue(latest.getDouble("stress_confidence") < StressDisplayPolicy.MIN_DISPLAY_CONFIDENCE)
            assertFalse(latest.getBoolean("stress_displayable"))
            assertTrue(latest.getJSONArray("stress_signal").toStringList().contains("eda=12.00"))

            val stressEvent = HealthStressEvent.toJson(latest, atMs)
            assertEquals(74.0, stressEvent.getDouble("stress_eda_score"), 0.001)
            assertTrue(stressEvent.getJSONArray("stress_signal").toStringList().contains("eda=12.00"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun appendSamsungHeartRateContinuousSampleLogsRawIbiStreamAndStressEvidence() {
        val root = Files.createTempDirectory("health-store-samsung-hr-continuous").toFile()
        try {
            val store = HealthMetricsStore(TestContext(root))
            val baseAtMs = System.currentTimeMillis() - 6 * 60 * 1000L

            store.appendSamsungHeartRateContinuousSample(
                heartRateBpm = 74.0,
                heartRateStatus = 1,
                heartRateStatusLabel = "SAMSUNG_STATUS_SUCCESS",
                ibiMs = listOf(980, 1_020, 0, 1_010),
                ibiStatus = listOf(0, -1, 0, 0),
                samplesSeen = 42,
                ibiSamplesSeen = 17,
                atMs = baseAtMs,
                captureReason = "ibi_packet",
                rawTimestamp = 86_392_500_000_000L,
                timestampMode = "elapsed_realtime_ns"
            )

            repeat(8) { index ->
                val atMs = baseAtMs + index * 30_000L
                store.appendHeartRate(
                    bpm = 70.0,
                    source = SAMSUNG_HEALTH_SENSOR_HEART_RATE_SOURCE,
                    atMs = atMs
                )
                store.appendHrvRmssd(
                    rmssdMs = 54.0,
                    rrCount = 40,
                    source = SAMSUNG_HEALTH_SENSOR_HRV_SOURCE,
                    atMs = atMs,
                    rawRrCount = 40,
                    rejectedRrCount = 0,
                    lowConfidenceRrCount = 0,
                    windowMs = 45_000.0,
                    windowStartMs = atMs - 45_000L,
                    windowEndMs = atMs,
                    meanHeartRateBpm = 70.0,
                    sdnnMs = 48.0,
                    pnn50Pct = 20.0,
                    quality = 0.92
                )
            }

            val finalAtMs = System.currentTimeMillis() - 2_000L
            store.appendHeartRate(
                bpm = 104.0,
                source = SAMSUNG_HEALTH_SENSOR_HEART_RATE_SOURCE,
                atMs = finalAtMs
            )
            store.appendHrvRmssd(
                rmssdMs = 18.0,
                rrCount = 40,
                source = SAMSUNG_HEALTH_SENSOR_HRV_SOURCE,
                atMs = finalAtMs,
                rawRrCount = 42,
                rejectedRrCount = 1,
                lowConfidenceRrCount = 1,
                windowMs = 45_000.0,
                windowStartMs = finalAtMs - 45_000L,
                windowEndMs = finalAtMs,
                meanHeartRateBpm = 104.0,
                sdnnMs = 21.0,
                pnn50Pct = 3.0,
                quality = 0.90
            )

            val latest = JSONObject(File(root, "status/health_latest.json").readText())
            assertEquals(baseAtMs, latest.getLong("samsung_heart_rate_continuous_at_ms"))
            assertEquals(86_392_500_000_000L, latest.getLong("samsung_heart_rate_continuous_raw_timestamp"))
            assertEquals("elapsed_realtime_ns", latest.getString("samsung_heart_rate_continuous_timestamp_mode"))
            assertEquals(42L, latest.getLong("samsung_heart_rate_continuous_samples_seen"))
            assertEquals(17L, latest.getLong("samsung_heart_rate_continuous_ibi_samples_seen"))
            assertEquals("ibi_packet", latest.getString("samsung_heart_rate_continuous_capture_reason"))
            assertEquals(74.0, latest.getDouble("samsung_heart_rate_continuous_heart_rate_bpm"), 0.001)
            assertEquals(1, latest.getInt("samsung_heart_rate_continuous_heart_rate_status"))
            assertEquals(
                "SAMSUNG_STATUS_SUCCESS",
                latest.getString("samsung_heart_rate_continuous_heart_rate_status_label")
            )
            assertEquals(
                listOf("980", "1020", "0", "1010"),
                latest.getJSONArray("samsung_heart_rate_continuous_ibi_ms").toStringList()
            )
            assertEquals(
                listOf("0", "-1", "0", "0"),
                latest.getJSONArray("samsung_heart_rate_continuous_ibi_status").toStringList()
            )
            assertEquals(4, latest.getInt("samsung_heart_rate_continuous_ibi_count"))
            assertEquals(4, latest.getInt("samsung_heart_rate_continuous_ibi_status_count"))
            assertEquals(2, latest.getInt("samsung_heart_rate_continuous_clean_ibi_count"))
            assertEquals(1, latest.getInt("samsung_heart_rate_continuous_low_confidence_ibi_count"))
            assertEquals(1, latest.getInt("samsung_heart_rate_continuous_non_positive_ibi_count"))
            assertFalse(latest.getBoolean("samsung_heart_rate_continuous_ibi_status_mismatch"))
            val runtime = store.latest().samsungHeartRateContinuousRuntime
            assertEquals(baseAtMs, runtime.atMs)
            assertEquals(86_392_500_000_000L, runtime.rawTimestamp)
            assertEquals("elapsed_realtime_ns", runtime.timestampMode)
            assertEquals("ibi_packet", runtime.captureReason)
            assertEquals(42L, runtime.samplesSeen)
            assertEquals(17L, runtime.ibiSamplesSeen)
            assertEquals(74.0, runtime.heartRateBpm ?: -1.0, 0.001)
            assertEquals("SAMSUNG_STATUS_SUCCESS", runtime.heartRateStatusLabel)
            assertEquals(listOf(980, 1_020, 0, 1_010), runtime.ibiMs)
            assertEquals(listOf(0, -1, 0, 0), runtime.ibiStatus)
            assertEquals(SAMSUNG_HEALTH_SENSOR_HRV_SOURCE, latest.getString("hrv_source"))
            assertTrue(latest.getJSONArray("stress_signal").toStringList().contains("hrv_source=$SAMSUNG_HEALTH_SENSOR_HRV_SOURCE"))
            assertTrue(latest.has("stress_hrv_score"))

            val streamEvent = healthEvents(root).single { it.optString("type") == "samsung_heart_rate_continuous" }
            assertEquals("HEART_RATE_CONTINUOUS", streamEvent.getString("tracker_type"))
            assertEquals("ibi_packet", streamEvent.getString("samsung_heart_rate_continuous_capture_reason"))
            assertEquals(
                86_392_500_000_000L,
                streamEvent.getLong("samsung_heart_rate_continuous_raw_timestamp")
            )
            assertEquals(
                "elapsed_realtime_ns",
                streamEvent.getString("samsung_heart_rate_continuous_timestamp_mode")
            )
            assertEquals(
                listOf("980", "1020", "0", "1010"),
                streamEvent.getJSONArray("samsung_heart_rate_continuous_ibi_ms").toStringList()
            )
            assertEquals(1, streamEvent.getInt("samsung_heart_rate_continuous_low_confidence_ibi_count"))

            val stressEvent = HealthStressEvent.toJson(latest, finalAtMs)
            assertEquals(
                86_392_500_000_000L,
                stressEvent.getLong("samsung_heart_rate_continuous_raw_timestamp")
            )
            assertEquals(
                "elapsed_realtime_ns",
                stressEvent.getString("samsung_heart_rate_continuous_timestamp_mode")
            )
            assertFalse(stressEvent.has("samsung_heart_rate_continuous_ibi_ms"))
            assertFalse(stressEvent.has("samsung_heart_rate_continuous_ibi_status"))
            assertEquals(4, stressEvent.getInt("samsung_heart_rate_continuous_ibi_count"))
            assertEquals(4, stressEvent.getInt("samsung_heart_rate_continuous_ibi_status_count"))
            assertEquals(2, stressEvent.getInt("samsung_heart_rate_continuous_clean_ibi_count"))
            assertEquals(1, stressEvent.getInt("samsung_heart_rate_continuous_low_confidence_ibi_count"))
            assertTrue(stressEvent.getBoolean("stress_evidence_compacted"))
            assertTrue(
                stressEvent.getJSONArray("stress_evidence_omitted_sources")
                    .toStringList()
                    .contains("samsung_heart_rate_continuous_raw_ibi_arrays")
            )
            assertTrue(stressEvent.getJSONArray("stress_signal").toStringList().contains("hrv_source=$SAMSUNG_HEALTH_SENSOR_HRV_SOURCE"))
        } finally {
            root.deleteRecursively()
        }
    }

    private fun JSONArray.toStringList(): List<String> {
        val array = this
        return buildList {
            for (i in 0 until array.length()) add(array.get(i).toString())
        }
    }

    private fun healthEvents(root: File): List<JSONObject> {
        val pendingDir = File(root, "health/pending")
        return pendingDir.listFiles()
            ?.sortedBy { it.name }
            ?.flatMap { file ->
                file.readLines()
                    .filter { it.isNotBlank() }
                    .map(::JSONObject)
            }
            ?: emptyList()
    }

    private fun hiddenLocalHrStatus(bpm: Double, atMs: Long): ClawHarkStatus {
        return ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateSource = SAMSUNG_HEALTH_SENSOR_HEART_RATE_SOURCE,
                heartRateBpm = bpm,
                heartRateAtMs = atMs,
                heartRateSampleQuality = "accepted"
            )
        )
    }

    private fun hiddenLocalHrvStatus(rmssdMs: Double, atMs: Long): ClawHarkStatus {
        return ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            hrvFields = StatusHrvFields(
                hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
                hrvRmssdMs = rmssdMs,
                hrvAtMs = atMs,
                hrvQuality = 0.90,
                hrvAvg5mMs = 45.0,
                hrvSamples5m = 5
            )
        )
    }

    private class TestContext(private val root: File) : ContextWrapper(null) {
        private val prefs = linkedMapOf<String, SharedPreferences>()

        override fun getApplicationContext(): Context = this

        override fun getFilesDir(): File {
            root.mkdirs()
            return root
        }

        override fun getPackageName(): String = "ai.etti.clawhark.test"

        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences {
            return prefs.getOrPut(name.orEmpty()) { InMemorySharedPreferences() }
        }
    }

    private class InMemorySharedPreferences : SharedPreferences {
        private val values = linkedMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = LinkedHashMap(values)

        override fun getString(key: String?, defValue: String?): String? {
            return values[key] as? String ?: defValue
        }

        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? {
            return (values[key] as? Set<String>)?.toMutableSet() ?: defValues
        }

        override fun getInt(key: String?, defValue: Int): Int {
            return values[key] as? Int ?: defValue
        }

        override fun getLong(key: String?, defValue: Long): Long {
            return when (val value = values[key]) {
                is Long -> value
                is Int -> value.toLong()
                else -> defValue
            }
        }

        override fun getFloat(key: String?, defValue: Float): Float {
            return values[key] as? Float ?: defValue
        }

        override fun getBoolean(key: String?, defValue: Boolean): Boolean {
            return values[key] as? Boolean ?: defValue
        }

        override fun contains(key: String?): Boolean = values.containsKey(key)

        override fun edit(): SharedPreferences.Editor = Editor()

        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?
        ) = Unit

        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?
        ) = Unit

        private inner class Editor : SharedPreferences.Editor {
            private val updates = linkedMapOf<String, Any?>()
            private var clearRequested = false

            override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply {
                key?.let { updates[it] = value }
            }

            override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor = apply {
                key?.let { updates[it] = values?.toSet() }
            }

            override fun putInt(key: String?, value: Int): SharedPreferences.Editor = apply {
                key?.let { updates[it] = value }
            }

            override fun putLong(key: String?, value: Long): SharedPreferences.Editor = apply {
                key?.let { updates[it] = value }
            }

            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = apply {
                key?.let { updates[it] = value }
            }

            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = apply {
                key?.let { updates[it] = value }
            }

            override fun remove(key: String?): SharedPreferences.Editor = apply {
                key?.let { updates[it] = Removed }
            }

            override fun clear(): SharedPreferences.Editor = apply {
                clearRequested = true
            }

            override fun commit(): Boolean {
                apply()
                return true
            }

            override fun apply() {
                if (clearRequested) values.clear()
                updates.forEach { (key, value) ->
                    if (value === Removed) {
                        values.remove(key)
                    } else {
                        values[key] = value
                    }
                }
            }
        }

        private object Removed
    }
}
