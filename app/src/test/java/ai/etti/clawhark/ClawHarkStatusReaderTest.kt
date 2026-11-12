package ai.etti.clawhark

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ClawHarkStatusReaderTest {
    @Test
    fun parsesRecorderHardwareStateDiagnosticsSeparatelyFromServiceFlag() {
        val status = ClawHarkStatus.fromJson(
            JSONObject().apply {
                put("recording", false)
                put("recorder_service_recording", true)
                put("audio_session_id", 42)
                put("recording_started_ms", 95_000L)
                put("total_chunks", 12)
                put("chunks_with_voice", 7)
                put("chunks_without_voice", 5)
                put("read_errors", 3)
                put("audio_record_recording_state", 1)
                put("audio_record_active", false)
                put("mic_hardware_active", false)
                put("mic_session_present", false)
                put("mic_session_active", false)
                put("mic_session_observable", true)
                put("mic_silenced_by_system", false)
                put("mic_rearm_attempts", 3)
                put("mic_rearm_in_flight", true)
                put("pending_local_chunks", 0)
            }.toString()
        )

        assertFalse(status.recording)
        assertTrue(status.recorderServiceRecording)
        assertEquals(42, status.audioSessionId)
        assertEquals(95_000L, status.recordingStartedMs)
        assertEquals(12, status.totalChunks)
        assertEquals(7, status.chunksWithVoice)
        assertEquals(5, status.chunksWithoutVoice)
        assertEquals(3, status.readErrors)
        assertEquals(1, status.audioRecordRecordingState)
        assertFalse(status.audioRecordActive)
        assertFalse(status.micHardwareActive)
        assertFalse(status.micSessionPresent)
        assertFalse(status.micSessionActive)
        assertTrue(status.micSessionObservable)
        assertEquals(3, status.micRearmAttempts)
        assertTrue(status.micRearmInFlight)
    }

    @Test
    fun mergeOverlaysLatestHealthWithoutLosingRecordingOrUploadState() {
        val bridge = JSONObject().apply {
            put("recording", true)
            put("pending_local_chunks", 2)
            put("uploads_succeeded", 17)
            put("last_drive_status", "OK")
            put("words_today", 8421)
            put("battery_level", 91)
            put("battery_charging", false)
            put("heart_rate_available", true)
            put("heart_rate_bpm", 80.0)
            put("heart_rate_at_ms", 1_000L)
        }
        val latestHealth = JSONObject().apply {
            put("heart_rate_available", true)
            put("heart_rate_bpm", 118.0)
            put("heart_rate_at_ms", 99_000L)
            put("heart_rate_source", "health_services_measure")
            put("heart_rate_sample_quality", "accepted")
            put("stress_score", 72)
            put("stress_level", "elevated")
            put("stress_confidence", 0.62)
            put("stress_short_text", "STR 72")
            put("stress_at_ms", 99_000L)
            put("stress_primary_driver", StressInsightSummary.DRIVER_HRV)
            put("stress_insight_title", "HRV stress")
            put("stress_insight_headline", "HRV stress likely")
            put("stress_insight_message", "Recovery signal is low. Consider slowing down.")
        }

        val status = ClawHarkStatus.fromJson(
            mergeBridgeStatusWithLatestHealth(bridge, latestHealth).toString()
        )

        assertTrue(status.recording)
        assertEquals(2, status.pendingChunks)
        assertEquals(17, status.uploadsSucceeded)
        assertEquals(8421, status.wordsToday)
        assertEquals(91, status.batteryLevel)
        assertEquals(false, status.batteryCharging)
        assertEquals(118.0, status.heartRateBpm!!, 0.001)
        assertEquals(99_000L, status.heartRateAtMs)
        assertEquals("health_services_measure", status.heartRateSource)
        assertEquals("accepted", status.heartRateSampleQuality)
        assertEquals(72, status.stressScore)
        assertEquals(StressInsightSummary.DRIVER_HRV, status.stressPrimaryDriver)
        assertEquals("HRV stress", status.stressInsightTitle)
        assertEquals("HRV stress likely", status.stressInsightHeadline)
        assertEquals("Recovery signal is low. Consider slowing down.", status.stressInsightMessage)
        assertTrue(status.stressAvailable)
    }

    @Test
    fun mergePreservesExplicitUnavailableStressFromLatestHealth() {
        val bridge = JSONObject().apply {
            put("recording", true)
            put("pending_local_chunks", 0)
            put("stress_score", 91)
            put("stress_available", true)
            put("stress_displayable", true)
            put("stress_at_ms", 10_000L)
        }
        val latestHealth = JSONObject().apply {
            put("stress_available", false)
            put("stress_score", 84)
            put("stress_displayable", true)
            put("stress_confidence", 0.86)
            put("stress_at_ms", 99_000L)
            put("stress_label", "Suppressed stress score")
        }

        val status = ClawHarkStatus.fromJson(
            mergeBridgeStatusWithLatestHealth(bridge, latestHealth).toString()
        )

        assertEquals(84, status.stressScore)
        assertFalse(status.stressAvailable)
        assertFalse(status.hasFreshStressInsight(nowMs = 100_000L))
    }

    @Test
    fun parserRejectsExplicitAvailableStressWithoutValidScore() {
        val status = ClawHarkStatus.fromJson(
            JSONObject().apply {
                put("recording", true)
                put("pending_local_chunks", 0)
                put("stress_available", true)
                put("stress_score", 160)
                put("stress_displayable", true)
                put("stress_confidence", 0.90)
                put("stress_short_text", "STR 160!")
                put("stress_at_ms", 99_000L)
            }.toString()
        )

        assertNull(status.stressScore)
        assertFalse(status.stressAvailable)
        assertFalse(status.stressDisplayable)
        assertFalse(status.hasFreshStressInsight(nowMs = 100_000L))
        assertEquals("ready", status.toPresentation(nowMs = 100_000L).mode)
    }

    @Test
    fun readerDoesNotAttachRejectedSampleQualityToAcceptedVitals() {
        val status = ClawHarkStatus.fromJson(
            JSONObject().apply {
                put("recording", true)
                put("pending_local_chunks", 0)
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
            }.toString()
        )

        assertNull(status.heartRateBpm)
        assertEquals("rejected", status.heartRateSampleQuality)
        assertEquals("abrupt_non_exercise_step", status.heartRateRejectedReason)
        assertNull(status.hrvRmssdMs)
        assertEquals("low_quality", status.hrvSampleQuality)
        assertEquals("low_quality", status.hrvRmssdRejectedReason)
    }

    @Test
    fun mergeTreatsMissingLatestHealthVitalsAsAuthoritativeClearExceptLastStressScore() {
        val bridge = JSONObject().apply {
            put("recording", true)
            put("pending_local_chunks", 0)
            put("uploads_succeeded", 17)
            put("heart_rate_available", true)
            put("heart_rate_bpm", 118.0)
            put("heart_rate_at_ms", 95_000L)
            put("heart_rate_source", "health_services_measure")
            put("heart_rate_sample_quality", "accepted")
            put("heart_rate_1m_avg_bpm", 114.0)
            put("hrv_available", true)
            put("hrv_source", "sensor_type_heart_beat")
            put("hrv_rmssd_ms", 16.0)
            put("hrv_at_ms", 95_000L)
            put("stress_score", 91)
            put("stress_available", true)
            put("stress_displayable", true)
            put("stress_at_ms", 95_000L)
            put("movement_active", true)
            put("movement_at_ms", 95_000L)
            put("movement_source", "steps_per_min")
            put("steps_per_min", 90.0)
            put("eda_available", true)
            put("eda_skin_conductance_us", 8.5)
            put("eda_at_ms", 95_000L)
            put("eda_source", "samsung_health_sensor_eda")
            put("eda_raw_timestamp", 95_000_000L)
            put("eda_timestamp_mode", "elapsed_realtime_us")
            put("samsung_health_sensor_sdk_available", true)
            put("samsung_health_platform_connected", true)
            put("samsung_heart_rate_ibi_supported", true)
            put("samsung_heart_rate_tracker_started", true)
            put("samsung_heart_rate_continuous_at_ms", 95_000L)
            put("samsung_heart_rate_continuous_heart_rate_bpm", 112.0)
            put("samsung_heart_rate_continuous_ibi_count", 3)
            put("samsung_eda_continuous_supported", true)
            put("samsung_eda_tracker_started", true)
            put("android_sensor_capabilities_at_ms", 95_000L)
            put("raw_heart_rate_sensor_available", true)
        }
        val latestHealth = JSONObject().apply {
            put("heart_rate_available", true)
            put("heart_rate_sample_quality", "rejected")
            put("heart_rate_rejected_reason", "low_accuracy")
            put("heart_rate_rejected_accuracy", "ACCURACY_LOW")
            put("heart_rate_rejected_at_ms", 100_000L)
            put("heart_rate_1m_samples", 0)
            put("heart_rate_5m_samples", 0)
            put("hrv_available", true)
            put("hrv_source", "sensor_type_heart_beat")
            put("hrv_rmssd_ms", 42.0)
            put("hrv_at_ms", 99_000L)
            put("hrv_sample_quality", "accepted")
            put("stress_available", false)
            put("stress_displayable", false)
            put("stress_display_state", "unavailable")
            put("eda_available", false)
            put("eda_availability_at_ms", 100_000L)
            put("eda_availability_source", "samsung_health_sensor_eda")
            put("eda_availability_reason", "SDK_POLICY_ERROR")
        }

        val merged = mergeBridgeStatusWithLatestHealth(bridge, latestHealth)
        val status = ClawHarkStatus.fromJson(merged.toString())

        assertTrue(status.recording)
        assertEquals(17, status.uploadsSucceeded)
        assertNull(status.heartRateBpm)
        assertEquals(0L, status.heartRateAtMs)
        assertFalse(merged.has("heart_rate_bpm"))
        assertFalse(merged.has("heart_rate_at_ms"))
        assertFalse(merged.has("heart_rate_source"))
        assertFalse(merged.has("heart_rate_1m_avg_bpm"))
        assertEquals("rejected", status.heartRateSampleQuality)
        assertEquals("low_accuracy", status.heartRateRejectedReason)
        assertEquals("ACCURACY_LOW", status.heartRateRejectedAccuracy)
        assertEquals(42.0, status.hrvRmssdMs!!, 0.001)
        assertEquals(99_000L, status.hrvAtMs)
        assertEquals(91, status.stressScore)
        assertTrue(status.stressAvailable)
        assertFalse(status.stressDisplayable)
        assertEquals("STR 91!", WatchFaceMetricLabels.stress(status, nowMs = 100_000L))
        assertFalse(status.hasFreshStressInsight(nowMs = 100_000L))
        assertFalse(status.movementActive)
        assertFalse(merged.has("movement_active"))
        assertFalse(merged.has("steps_per_min"))
        assertFalse(merged.has("movement_source"))
        assertFalse(status.edaAvailable)
        assertNull(status.edaSkinConductanceUs)
        assertEquals("SDK_POLICY_ERROR", status.edaAvailabilityReason)
        assertFalse(merged.has("eda_skin_conductance_us"))
        assertFalse(merged.has("eda_at_ms"))
        assertFalse(merged.has("eda_source"))
        assertFalse(merged.has("eda_raw_timestamp"))
        assertFalse(merged.has("eda_timestamp_mode"))
        assertFalse(merged.has("samsung_health_sensor_sdk_available"))
        assertFalse(merged.has("samsung_health_platform_connected"))
        assertFalse(merged.has("samsung_heart_rate_ibi_supported"))
        assertFalse(merged.has("samsung_heart_rate_tracker_started"))
        assertFalse(merged.has("samsung_heart_rate_continuous_at_ms"))
        assertFalse(merged.has("samsung_heart_rate_continuous_heart_rate_bpm"))
        assertFalse(merged.has("samsung_heart_rate_continuous_ibi_count"))
        assertFalse(merged.has("samsung_eda_continuous_supported"))
        assertFalse(merged.has("samsung_eda_tracker_started"))
        assertFalse(merged.has("android_sensor_capabilities_at_ms"))
        assertFalse(merged.has("raw_heart_rate_sensor_available"))
    }

    @Test
    fun copyLastKnownStressFieldsKeepsBridgeWriterFromBlankingStress() {
        val previous = JSONObject().apply {
            put("stress_available", true)
            put("stress_score", 64)
            put("stress_confidence", 0.54)
            put("stress_short_text", "STR 64")
            put("stress_at_ms", 99_000L)
            put("stress_displayable", true)
        }
        val next = JSONObject().apply {
            put("stress_available", false)
            put("stress_displayable", false)
            put("stress_display_state", "unavailable")
        }

        next.copyLastKnownStressFieldsFrom(previous)
        val status = ClawHarkStatus.fromJson(next.toString())

        assertEquals(64, status.stressScore)
        assertTrue(status.stressAvailable)
        assertFalse(status.stressDisplayable)
        assertTrue(next.getBoolean("stress_retained_last_known"))
        assertEquals("STR 64", WatchFaceMetricLabels.stress(status, nowMs = 200_000L))
    }

    @Test
    fun copyLastKnownStressFieldsRecoversDisplayOnlyStressText() {
        val previous = JSONObject().apply {
            put("stress_available", false)
            put("stress_confidence", 0.54)
            put("stress_short_text", "STR 64")
            put("stress_label", "Elevated stress 64")
            put("stress_at_ms", 99_000L)
            put("stress_displayable", false)
        }
        val next = JSONObject().apply {
            put("stress_available", false)
            put("stress_displayable", false)
            put("stress_display_state", "unavailable")
        }

        next.copyLastKnownStressFieldsFrom(previous)
        val status = ClawHarkStatus.fromJson(next.toString())

        assertEquals(64, status.stressScore)
        assertTrue(status.stressAvailable)
        assertFalse(status.stressDisplayable)
        assertTrue(next.getBoolean("stress_retained_last_known"))
        assertEquals("STR 64", WatchFaceMetricLabels.stress(status, nowMs = 200_000L))
    }

    @Test
    fun bridgeWriterMergePromotesPersistedStressSnapshotWhenItIsNewest() {
        val statusDir = Files.createTempDirectory("clawhark-status-writer-stress-snapshot").toFile()
        try {
            File(statusDir, STRESS_LATEST_FILE_NAME).writeText(
                JSONObject().apply {
                    put("stress_score", 73)
                    put("stress_confidence", 0.70)
                    put("stress_short_text", "STR 73")
                    put("stress_label", "Elevated stress 73")
                    put("stress_at_ms", 240_000L)
                }.toString()
            )
            val bridge = JSONObject().apply {
                put("stress_score", 51)
                put("stress_confidence", 0.42)
                put("stress_short_text", "STR 51")
                put("stress_label", "Steady stress 51")
                put("stress_at_ms", 120_000L)
            }
            val next = JSONObject().apply {
                put("stress_available", false)
                put("stress_displayable", false)
                put("stress_short_text", "STR --")
            }

            next.copyNewestLastKnownStressFieldsFrom(
                bridge,
                readLastKnownStressSnapshot(statusDir)
            )
            val status = ClawHarkStatus.fromJson(next.toString())

            assertEquals(73, status.stressScore)
            assertTrue(status.stressAvailable)
            assertFalse(status.stressDisplayable)
            assertTrue(status.stressRetainedLastKnown)
            assertEquals(240_000L, status.stressAtMs)
            assertEquals("STR 73", WatchFaceMetricLabels.stress(status, nowMs = 260_000L))
        } finally {
            statusDir.deleteRecursively()
        }
    }

    @Test
    fun mergeKeepsBridgeStressValueEvenWhenTimestampWasMissing() {
        val bridge = JSONObject().apply {
            put("recording", true)
            put("stress_available", false)
            put("stress_confidence", 0.54)
            put("stress_short_text", "STR 64")
            put("stress_label", "Elevated stress 64")
            put("updated_at_ms", 120_000L)
        }
        val latestHealth = JSONObject().apply {
            put("health_status", "tracking")
            put("heart_rate_available", true)
        }

        val merged = mergeBridgeStatusWithLatestHealth(bridge, latestHealth)
        val status = ClawHarkStatus.fromJson(merged.toString())

        assertEquals(64, status.stressScore)
        assertTrue(status.stressAvailable)
        assertFalse(status.stressDisplayable)
        assertTrue(merged.getBoolean("stress_retained_last_known"))
        assertEquals(120_000L, status.stressAtMs)
        assertEquals("STR 64", WatchFaceMetricLabels.stress(status, nowMs = 200_000L))
    }

    @Test
    fun bridgeWriterRestoresLatestKnownStressWhenSharedEvidenceSuppressesStaleScore() {
        val latest = HealthMetricsLatest(
            stressScore = 84,
            stressAvailable = true,
            stressDisplayable = false,
            stressConfidence = 0.86,
            stressDisplayState = "stale",
            stressAtMs = 100_000L,
            stressCalculatedAtMs = 500_000L,
            stressModelVersion = HealthMetricsMath.STRESS_MODEL_VERSION,
            stressHeartRateScore = 72.5,
            stressHrvScore = 91.25,
            stressHeartRateWeight = 0.4,
            stressHrvWeight = 0.54,
            stressHeartRateBaselineMaturity = 1.0,
            stressHrvBaselineMaturity = 1.0,
            stressHrvQualityWeight = 0.9,
            stressDrivers = listOf("hrv_below_baseline_44pct"),
            stressDisplayBlockers = listOf("stale")
        )
        val bridge = JSONObject().apply {
            HealthEvidenceEventFields.putInto(this, latest, nowMs = 500_000L)
            assertFalse(has("stress_score"))
            copyLastKnownStressFieldsFrom(latest)
        }
        val status = ClawHarkStatus.fromJson(bridge.toString())

        assertEquals(84, status.stressScore)
        assertTrue(status.stressAvailable)
        assertFalse(status.stressDisplayable)
        assertTrue(bridge.getBoolean("stress_retained_last_known"))
        assertEquals("STR 84!", WatchFaceMetricLabels.stress(status, nowMs = 500_000L))
        assertEquals(HealthMetricsMath.STRESS_MODEL_VERSION, bridge.getString("stress_model_version"))
        assertEquals(91.25, bridge.getDouble("stress_hrv_score"), 0.001)
    }

    @Test
    fun mergeTreatsLatestHealthStatusAsAuthoritative() {
        val staleBridge = JSONObject().apply {
            put("recording", true)
            put("pending_local_chunks", 0)
            put("health_status", "tracking")
        }
        val latestWithoutStatus = JSONObject().apply {
            put("heart_rate_available", false)
        }
        val latestWithStatus = JSONObject().apply {
            put("heart_rate_available", true)
            put("status", "partial")
        }

        val cleared = mergeBridgeStatusWithLatestHealth(staleBridge, latestWithoutStatus)
        val updated = mergeBridgeStatusWithLatestHealth(staleBridge, latestWithStatus)

        assertFalse(cleared.has("health_status"))
        assertFalse(cleared.has("status"))
        assertEquals("unknown", ClawHarkStatus.fromJson(cleared.toString()).healthStatus)
        assertEquals("partial", ClawHarkStatus.fromJson(updated.toString()).healthStatus)
    }

    @Test
    fun readerUsesHealthLatestForFaceDecisionsWhenBridgeHealthIsStale() {
        val filesDir = Files.createTempDirectory("clawhark-status-reader").toFile()
        try {
            val statusDir = File(filesDir, "status").apply { mkdirs() }
            File(statusDir, "clawhark_status.json").writeText(
                JSONObject().apply {
                    put("recording", true)
                    put("pending_local_chunks", 0)
                    put("uploads_succeeded", 20)
                    put("last_drive_status", "OK")
                    put("heart_rate_available", true)
                    put("heart_rate_bpm", 82.0)
                    put("heart_rate_at_ms", 1_000L)
                    put("words_today", 8421)
                }.toString()
            )
            File(statusDir, "health_latest.json").writeText(
                JSONObject().apply {
                    put("heart_rate_available", true)
                    put("heart_rate_bpm", 116.0)
                    put("heart_rate_at_ms", 99_000L)
                    put("heart_rate_baseline_bpm", 72.0)
                    put("heart_rate_1m_avg_bpm", 112.0)
                    put("heart_rate_1m_samples", 3)
                    put("heart_rate_5m_avg_bpm", 104.0)
                    put("heart_rate_5m_samples", 5)
                    put("heart_rate_trend_bpm_per_min", 4.4)
                    put("status", "tracking")
                }.toString()
            )

            val status = ClawHarkStatusReader.read(filesDir, fallbackChunks = 0)
            val presentation = status.toPresentation(nowMs = 100_000L)

            assertTrue(status.recording)
            assertEquals(20, status.uploadsSucceeded)
            assertEquals(8421, status.wordsToday)
            assertEquals("tracking", status.healthStatus)
            assertEquals("HR high", presentation.title)
            assertEquals("HR 116!", presentation.shortText)
            assertEquals("HR 116 · +44 base · 1m 112 · +4/min · 8.4k words", presentation.detailText)
        } finally {
            filesDir.deleteRecursively()
        }
    }

    @Test
    fun readerPreservesInvalidLatestHealthVitalsForFaceDiagnostics() {
        val filesDir = Files.createTempDirectory("clawhark-status-reader-invalid-vitals").toFile()
        try {
            val statusDir = File(filesDir, "status").apply { mkdirs() }
            File(statusDir, "clawhark_status.json").writeText(
                JSONObject().apply {
                    put("recording", true)
                    put("pending_local_chunks", 0)
                    put("uploads_succeeded", 20)
                    put("last_drive_status", "OK")
                }.toString()
            )
            File(statusDir, "health_latest.json").writeText(
                JSONObject().apply {
                    put("heart_rate_available", true)
                    put("heart_rate_bpm", 500.0)
                    put("heart_rate_at_ms", 99_000L)
                    put("heart_rate_source", "health_services_measure")
                    put("hrv_available", true)
                    put("hrv_source", "sensor_type_heart_beat")
                    put("hrv_rmssd_ms", 400.0)
                    put("hrv_at_ms", 99_000L)
                    put("status", "tracking")
                }.toString()
            )

            val status = ClawHarkStatusReader.read(filesDir, fallbackChunks = 0)
            val heartRatePresentation = HeartRatePresentation.select(status, nowMs = 100_000L)
            val hrvPresentation = HrvPresentationCopy.select(status, nowMs = 100_000L)

            assertEquals(500.0, status.heartRateBpm!!, 0.001)
            assertEquals(99_000L, status.heartRateAtMs)
            assertEquals("HR invalid", heartRatePresentation.visibleText)
            assertEquals("HR invalid", heartRatePresentation.title)
            assertNull(heartRatePresentation.freshBpm)
            assertEquals(400.0, status.hrvRmssdMs!!, 0.001)
            assertEquals(99_000L, status.hrvAtMs)
            assertEquals("HRV invalid", hrvPresentation.line)
            assertNull(hrvPresentation.freshRmssdMs)
        } finally {
            filesDir.deleteRecursively()
        }
    }

    @Test
    fun readerPreservesSourceMissingHrvForFaceDiagnosticsOnly() {
        val filesDir = Files.createTempDirectory("clawhark-status-reader-source-missing-hrv").toFile()
        try {
            val statusDir = File(filesDir, "status").apply { mkdirs() }
            File(statusDir, "clawhark_status.json").writeText(
                JSONObject().apply {
                    put("recording", true)
                    put("pending_local_chunks", 0)
                    put("uploads_succeeded", 20)
                    put("last_drive_status", "OK")
                }.toString()
            )
            File(statusDir, "health_latest.json").writeText(
                JSONObject().apply {
                    put("hrv_available", true)
                    put("hrv_rmssd_ms", 42.0)
                    put("hrv_at_ms", 99_000L)
                    put("hrv_sample_quality", "accepted")
                    put("hrv_quality", 0.86)
                    put("hrv_1m_avg_ms", 40.0)
                    put("hrv_1m_samples", 3)
                    put("status", "tracking")
                }.toString()
            )

            val status = ClawHarkStatusReader.read(filesDir, fallbackChunks = 0)
            val hrvPresentation = HrvPresentationCopy.select(status, nowMs = 100_000L)

            assertEquals(42.0, status.hrvRmssdMs!!, 0.001)
            assertEquals(99_000L, status.hrvAtMs)
            assertNull(status.hrvSource)
            assertNull(status.hrvQuality)
            assertNull(status.hrvAvg1mMs)
            assertEquals(0, status.hrvSamples1m)
            assertEquals("HRV source missing", hrvPresentation.line)
            assertEquals("invalid", hrvPresentation.state)
            assertEquals("missing_source", hrvPresentation.reason)
            assertNull(hrvPresentation.freshRmssdMs)
        } finally {
            filesDir.deleteRecursively()
        }
    }

    @Test
    fun readerUsesStoredPrimaryStressDriverWhenAuditComponentsAreMissing() {
        val filesDir = Files.createTempDirectory("clawhark-status-reader-primary-driver").toFile()
        try {
            val statusDir = File(filesDir, "status").apply { mkdirs() }
            File(statusDir, "clawhark_status.json").writeText(
                JSONObject().apply {
                    put("recording", true)
                    put("pending_local_chunks", 0)
                    put("uploads_succeeded", 20)
                    put("last_drive_status", "OK")
                }.toString()
            )
            File(statusDir, "health_latest.json").writeText(
                JSONObject().apply {
                    put("stress_score", 82)
                    put("stress_level", "high")
                    put("stress_confidence", 0.86)
                    put("stress_displayable", true)
                    put("stress_short_text", "STR 82!")
                    put("stress_at_ms", 99_000L)
                    put("stress_primary_driver", StressInsightSummary.DRIVER_HRV)
                    put("stress_insight_title", "Body strain")
                    put("stress_insight_headline", "Reduce input now")
                    put("stress_insight_message", "Keep the next minute quiet.")
                    put("status", "tracking")
                }.toString()
            )

            val status = ClawHarkStatusReader.read(filesDir, fallbackChunks = 0)
            val presentation = status.toPresentation(nowMs = 100_000L)

            assertEquals(StressInsightSummary.DRIVER_HRV, status.stressPrimaryDriver)
            assertEquals("tracking", status.healthStatus)
            assertEquals("Body strain", status.stressInsightTitle)
            assertEquals("Reduce input now", status.stressInsightHeadline)
            assertEquals("Keep the next minute quiet.", status.stressInsightMessage)
            assertEquals("Body strain", presentation.title)
            assertEquals("STR 82!", presentation.shortText)
        } finally {
            filesDir.deleteRecursively()
        }
    }

    @Test
    fun readerUsesPersistedStressSnapshotWhenLatestHealthHasNoStress() {
        val filesDir = Files.createTempDirectory("clawhark-status-reader-stress-snapshot").toFile()
        try {
            val statusDir = File(filesDir, "status").apply { mkdirs() }
            File(statusDir, "clawhark_status.json").writeText(
                JSONObject().apply {
                    put("recording", true)
                    put("pending_local_chunks", 0)
                }.toString()
            )
            File(statusDir, "health_latest.json").writeText(
                JSONObject().apply {
                    put("health_status", "tracking")
                    put("heart_rate_available", true)
                    put("heart_rate_bpm", 82.0)
                    put("heart_rate_at_ms", 260_000L)
                    put("heart_rate_source", "health_services_passive")
                }.toString()
            )
            File(statusDir, STRESS_LATEST_FILE_NAME).writeText(
                JSONObject().apply {
                    put("stress_score", 67)
                    put("stress_confidence", 0.62)
                    put("stress_short_text", "STR 67")
                    put("stress_label", "Elevated stress 67")
                    put("stress_at_ms", 180_000L)
                }.toString()
            )

            val status = ClawHarkStatusReader.read(filesDir, fallbackChunks = 0)

            assertEquals(67, status.stressScore)
            assertTrue(status.stressAvailable)
            assertFalse(status.stressDisplayable)
            assertTrue(status.stressRetainedLastKnown)
            assertEquals("STR 67", WatchFaceMetricLabels.stress(status, nowMs = 260_000L))
        } finally {
            filesDir.deleteRecursively()
        }
    }

    @Test
    fun readerFallsBackToLatestHealthAndStressSnapshotWhenBridgeIsMidWrite() {
        val filesDir = Files.createTempDirectory("clawhark-status-reader-midwrite").toFile()
        try {
            val statusDir = File(filesDir, "status").apply { mkdirs() }
            File(statusDir, "clawhark_status.json").writeText("{")
            File(statusDir, "health_latest.json").writeText(
                JSONObject().apply {
                    put("health_status", "tracking")
                    put("heart_rate_available", true)
                    put("heart_rate_bpm", 82.0)
                    put("heart_rate_at_ms", 260_000L)
                    put("heart_rate_source", "health_services_passive")
                    put("stress_available", false)
                    put("stress_displayable", false)
                    put("stress_short_text", "STR --")
                }.toString()
            )
            File(statusDir, STRESS_LATEST_FILE_NAME).writeText(
                JSONObject().apply {
                    put("stress_score", 73)
                    put("stress_confidence", 0.70)
                    put("stress_short_text", "STR 73")
                    put("stress_label", "Elevated stress 73")
                    put("stress_at_ms", 240_000L)
                }.toString()
            )

            val status = ClawHarkStatusReader.read(filesDir, fallbackChunks = 0)

            assertEquals(73, status.stressScore)
            assertTrue(status.stressAvailable)
            assertFalse(status.stressDisplayable)
            assertTrue(status.stressRetainedLastKnown)
            assertEquals("STR 73", WatchFaceMetricLabels.stress(status, nowMs = 260_000L))
            assertEquals("HR 82", WatchFaceMetricLabels.heartRate(status, nowMs = 260_000L))
        } finally {
            filesDir.deleteRecursively()
        }
    }

    @Test
    fun readerUsesNewestRetainedStressInsteadOfOlderBridgeStress() {
        val filesDir = Files.createTempDirectory("clawhark-status-reader-newest-stress").toFile()
        try {
            val statusDir = File(filesDir, "status").apply { mkdirs() }
            File(statusDir, "clawhark_status.json").writeText(
                JSONObject().apply {
                    put("recording", true)
                    put("pending_local_chunks", 0)
                    put("stress_score", 51)
                    put("stress_confidence", 0.42)
                    put("stress_short_text", "STR 51")
                    put("stress_label", "Steady stress 51")
                    put("stress_at_ms", 120_000L)
                }.toString()
            )
            File(statusDir, "health_latest.json").writeText(
                JSONObject().apply {
                    put("health_status", "tracking")
                    put("stress_available", false)
                    put("stress_displayable", false)
                    put("stress_short_text", "STR --")
                    put("heart_rate_available", true)
                    put("heart_rate_bpm", 82.0)
                    put("heart_rate_at_ms", 260_000L)
                    put("heart_rate_source", "health_services_passive")
                }.toString()
            )
            File(statusDir, STRESS_LATEST_FILE_NAME).writeText(
                JSONObject().apply {
                    put("stress_score", 73)
                    put("stress_confidence", 0.70)
                    put("stress_short_text", "STR 73")
                    put("stress_label", "Elevated stress 73")
                    put("stress_at_ms", 240_000L)
                }.toString()
            )

            val status = ClawHarkStatusReader.read(filesDir, fallbackChunks = 0)

            assertEquals(73, status.stressScore)
            assertTrue(status.stressAvailable)
            assertFalse(status.stressDisplayable)
            assertTrue(status.stressRetainedLastKnown)
            assertEquals("retained_last_known", status.stressDisplayState)
            assertEquals(240_000L, status.stressAtMs)
            assertEquals("STR 73", WatchFaceMetricLabels.stress(status, nowMs = 260_000L))
        } finally {
            filesDir.deleteRecursively()
        }
    }

    @Test
    fun readerFallsBackToMostRecentStressInPendingHealthLogs() {
        val filesDir = Files.createTempDirectory("clawhark-status-reader-stress-log").toFile()
        try {
            val statusDir = File(filesDir, "status").apply { mkdirs() }
            File(statusDir, "clawhark_status.json").writeText(
                JSONObject().apply {
                    put("recording", true)
                    put("pending_local_chunks", 0)
                }.toString()
            )
            File(statusDir, "health_latest.json").writeText(
                JSONObject().apply {
                    put("health_status", "tracking")
                    put("heart_rate_available", true)
                    put("heart_rate_bpm", 82.0)
                    put("heart_rate_at_ms", 260_000L)
                    put("heart_rate_source", "health_services_passive")
                }.toString()
            )
            val pendingDir = File(filesDir, "health/pending").apply { mkdirs() }
            File(pendingDir, "health_2026-05-29_08-00-00_active.jsonl").writeText(
                listOf(
                    JSONObject().apply {
                        put("type", "stress")
                        put("timestamp_ms", 160_000L)
                        put("stress_score", 51)
                        put("stress_confidence", 0.40)
                        put("stress_short_text", "STR 51")
                        put("stress_at_ms", 160_000L)
                    }.toString(),
                    JSONObject().apply {
                        put("type", "stress")
                        put("timestamp_ms", 190_000L)
                        put("stress_score", 73)
                        put("stress_confidence", 0.70)
                        put("stress_short_text", "STR 73")
                        put("stress_at_ms", 190_000L)
                    }.toString()
                ).joinToString("\n")
            )

            val status = ClawHarkStatusReader.read(filesDir, fallbackChunks = 0)

            assertEquals(73, status.stressScore)
            assertTrue(status.stressAvailable)
            assertFalse(status.stressDisplayable)
            assertTrue(status.stressRetainedLastKnown)
            assertEquals("STR 73", WatchFaceMetricLabels.stress(status, nowMs = 260_000L))
        } finally {
            filesDir.deleteRecursively()
        }
    }
}
