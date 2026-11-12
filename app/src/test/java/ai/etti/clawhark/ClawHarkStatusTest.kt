package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClawHarkStatusTest {
    @Test
    fun parsesRecentStressEvidenceScalarsWhenConsistentWithCurrentSignals() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "recording": true,
              "pending_local_chunks": 0,
              "heart_rate_available": true,
              "heart_rate_bpm": 104,
              "heart_rate_at_ms": 99000,
              "heart_rate_5m_avg_bpm": 78,
              "heart_rate_5m_samples": 5,
              "heart_rate_recent_rise_bpm": 26,
              "heart_rate_recent_rise_reference_bpm": 78,
              "hrv_available": true,
              "hrv_source": "sensor_type_heart_beat",
              "hrv_rmssd_ms": 45,
              "hrv_at_ms": 99000,
              "hrv_quality": 0.90,
              "hrv_5m_avg_ms": 100,
              "hrv_5m_samples": 5,
              "hrv_recent_drop_pct": 55,
              "hrv_recent_drop_reference_ms": 100
            }
            """.trimIndent()
        )

        assertEquals(26.0, status.heartRateRecentRiseBpm!!, 0.001)
        assertEquals(78.0, status.heartRateRecentRiseReferenceBpm!!, 0.001)
        assertEquals(55.0, status.hrvRecentDropPct!!, 0.001)
        assertEquals(100.0, status.hrvRecentDropReferenceMs!!, 0.001)
    }

    @Test
    fun freshRecentStressEvidenceScalarsExpireWithTheirCurrentSamples() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "recording": true,
              "pending_local_chunks": 0,
              "heart_rate_available": true,
              "heart_rate_bpm": 104,
              "heart_rate_at_ms": 99000,
              "heart_rate_5m_avg_bpm": 78,
              "heart_rate_5m_samples": 5,
              "heart_rate_recent_rise_bpm": 26,
              "heart_rate_recent_rise_reference_bpm": 78,
              "hrv_available": true,
              "hrv_source": "sensor_type_heart_beat",
              "hrv_rmssd_ms": 45,
              "hrv_at_ms": 99000,
              "hrv_quality": 0.90,
              "hrv_5m_avg_ms": 100,
              "hrv_5m_samples": 5,
              "hrv_recent_drop_pct": 55,
              "hrv_recent_drop_reference_ms": 100
            }
            """.trimIndent()
        )

        assertEquals(26.0, status.heartRateRecentRiseBpm!!, 0.001)
        assertEquals(55.0, status.hrvRecentDropPct!!, 0.001)

        assertEquals(26.0, status.freshHeartRateRecentRiseBpm(nowMs = 100_000L)!!, 0.001)
        assertEquals(78.0, status.freshHeartRateRecentRiseReferenceBpm(nowMs = 100_000L)!!, 0.001)
        assertEquals(55.0, status.freshHrvRecentDropPct(nowMs = 100_000L)!!, 0.001)
        assertEquals(100.0, status.freshHrvRecentDropReferenceMs(nowMs = 100_000L)!!, 0.001)

        assertNull(status.freshHeartRateRecentRiseBpm(nowMs = 500_000L))
        assertNull(status.freshHeartRateRecentRiseReferenceBpm(nowMs = 500_000L))
        assertNull(status.freshHrvRecentDropPct(nowMs = 500_000L))
        assertNull(status.freshHrvRecentDropReferenceMs(nowMs = 500_000L))
    }

    @Test
    fun dropsRecentHrvDropScalarsWhenAcceptedHrvSourceIsMissing() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "recording": true,
              "pending_local_chunks": 0,
              "hrv_available": true,
              "hrv_rmssd_ms": 45,
              "hrv_at_ms": 99000,
              "hrv_quality": 0.90,
              "hrv_5m_avg_ms": 100,
              "hrv_5m_samples": 5,
              "hrv_recent_drop_pct": 55,
              "hrv_recent_drop_reference_ms": 100
            }
            """.trimIndent()
        )

        assertNull(status.hrvRecentDropPct)
        assertNull(status.hrvRecentDropReferenceMs)
    }

    @Test
    fun dropsRecentStressEvidenceScalarsWhenTheyDoNotMatchCurrentSignals() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "recording": true,
              "pending_local_chunks": 0,
              "heart_rate_available": true,
              "heart_rate_bpm": 89,
              "heart_rate_at_ms": 99000,
              "heart_rate_5m_avg_bpm": 78,
              "heart_rate_5m_samples": 5,
              "heart_rate_recent_rise_bpm": 99,
              "heart_rate_recent_rise_reference_bpm": 78,
              "hrv_available": true,
              "hrv_source": "sensor_type_heart_beat",
              "hrv_rmssd_ms": 85,
              "hrv_at_ms": 99000,
              "hrv_quality": 0.90,
              "hrv_5m_avg_ms": 100,
              "hrv_5m_samples": 5,
              "hrv_recent_drop_pct": 99,
              "hrv_recent_drop_reference_ms": 100
            }
            """.trimIndent()
        )

        assertNull(status.heartRateRecentRiseBpm)
        assertNull(status.heartRateRecentRiseReferenceBpm)
        assertNull(status.hrvRecentDropPct)
        assertNull(status.hrvRecentDropReferenceMs)
    }

    @Test
    fun parsesBridgeJsonWithWordsMetric() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "recording": true,
              "pending_local_chunks": 2,
              "uploads_succeeded": 14,
              "uploads_failed": 0,
              "uploads_attempted": 14,
              "mic_last_upload_completed_ms": 123456,
              "last_drive_status": "OK",
              "last_unexpected_status": "None",
              "mic_silenced_by_system": true,
              "audio_session_id": 42,
              "recording_started_ms": 95000,
              "total_chunks": 12,
              "chunks_with_voice": 7,
              "chunks_without_voice": 5,
              "read_errors": 3,
              "mic_rearm_attempts": 2,
              "mic_rearm_in_flight": true,
              "health_status": "tracking",
              "health_upload_status": "OK 1 batch",
              "words_today": 8421
            }
            """.trimIndent()
        )

        assertTrue(status.recording)
        assertEquals(2, status.pendingChunks)
        assertEquals(14, status.uploadsSucceeded)
        assertEquals(123_456L, status.micLastUploadCompletedMs)
        assertEquals(8421, status.wordsToday)
        assertTrue(status.micSilencedBySystem)
        assertEquals(42, status.audioSessionId)
        assertEquals(95_000L, status.recordingStartedMs)
        assertEquals(12, status.totalChunks)
        assertEquals(7, status.chunksWithVoice)
        assertEquals(5, status.chunksWithoutVoice)
        assertEquals(3, status.readErrors)
        assertEquals(2, status.micRearmAttempts)
        assertTrue(status.micRearmInFlight)
        assertEquals("tracking", status.healthStatus)
        assertEquals("OK 1 batch", status.healthUploadStatus)
        assertFalse(status.hasUploadWarning)

        val presentation = status.toPresentation()
        assertEquals("Words today", presentation.title)
        assertEquals("8.4k", presentation.shortText)
        assertEquals("8.4k words", presentation.detailText)
        assertEquals(100f, presentation.rangeValue, 0.01f)
    }

    @Test
    fun parsesHealthStatusSeparatelyFromHealthUploadStatus() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "recording": true,
              "pending_local_chunks": 0,
              "health_status": "partial",
              "health_upload_status": "FAILED network"
            }
            """.trimIndent()
        )

        assertEquals("partial", status.healthStatus)
        assertEquals("FAILED network", status.healthUploadStatus)
        assertTrue(status.hasHealthUploadWarning)

        val presentation = status.toPresentation(nowMs = 100_000L)
        assertEquals("ready", presentation.mode)
        assertEquals("OK", presentation.shortText)
        assertFalse(presentation.warning)
        assertTrue(presentation.auditEvidence.contains("health_status=partial"))
        assertTrue(presentation.auditEvidence.contains("health_upload_status=FAILED network"))
    }

    @Test
    fun parsesAudioReadRestartBridgeFlag() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "recording": false,
              "pending_local_chunks": 0,
              "audio_read_restart_in_flight": true,
              "last_unexpected_status": "Mic read failed; restarting recorder"
            }
            """.trimIndent()
        )

        assertTrue(status.audioReadRestartInFlight)
        assertEquals("Mic read failed; restarting recorder", status.lastUnexpected)
    }

    @Test
    fun parsesRecorderEnabledBridgeFlag() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "recording": false,
              "recorder_enabled": false,
              "pending_local_chunks": 0
            }
            """.trimIndent()
        )

        assertFalse(status.recording)
        assertFalse(status.recorderEnabled)
    }

    @Test
    fun parsesAppAndWatchfaceVersionBridgeFields() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "recording": true,
              "pending_local_chunks": 0,
              "app_version_name": "1.2.11",
              "app_version_code": 15,
              "watchface_package_installed": true,
              "watchface_version_name": "1.2.11",
              "watchface_version_code": 15,
              "watchface_version_aligned": true
            }
            """.trimIndent()
        )

        assertEquals("1.2.11", status.appVersionName)
        assertEquals(15L, status.appVersionCode)
        assertTrue(status.watchfacePackageInstalled)
        assertEquals("1.2.11", status.watchfaceVersionName)
        assertEquals(15L, status.watchfaceVersionCode)
        assertTrue(status.watchfaceVersionAligned)
    }

    @Test
    fun parsesSamsungHeartRateContinuousRuntimeFields() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "samsung_heart_rate_continuous_at_ms": 99500,
              "samsung_heart_rate_continuous_raw_timestamp": 99500000000,
              "samsung_heart_rate_continuous_timestamp_mode": "elapsed_realtime_us",
              "samsung_heart_rate_continuous_capture_reason": "diagnostic_ibi_packet",
              "samsung_heart_rate_continuous_samples_seen": 42,
              "samsung_heart_rate_continuous_ibi_samples_seen": 17,
              "samsung_heart_rate_continuous_heart_rate_bpm": 74.0,
              "samsung_heart_rate_continuous_heart_rate_status": 1,
              "samsung_heart_rate_continuous_heart_rate_status_label": "SAMSUNG_STATUS_SUCCESS",
              "samsung_heart_rate_continuous_ibi_ms": [800, 812, 0],
              "samsung_heart_rate_continuous_ibi_status": [0, 0, -2],
              "samsung_heart_rate_continuous_ibi_count": 3,
              "samsung_heart_rate_continuous_ibi_status_count": 3,
              "samsung_heart_rate_continuous_clean_ibi_count": 2,
              "samsung_heart_rate_continuous_low_confidence_ibi_count": 0,
              "samsung_heart_rate_continuous_non_positive_ibi_count": 1,
              "samsung_heart_rate_continuous_ibi_status_mismatch": false
            }
            """.trimIndent()
        )

        val runtime = status.samsungHeartRateContinuousRuntime
        assertEquals(99_500L, runtime.atMs)
        assertEquals(99_500_000_000L, runtime.rawTimestamp)
        assertEquals("elapsed_realtime_us", runtime.timestampMode)
        assertEquals("diagnostic_ibi_packet", runtime.captureReason)
        assertEquals(42L, runtime.samplesSeen)
        assertEquals(17L, runtime.ibiSamplesSeen)
        assertEquals(74.0, runtime.heartRateBpm!!, 0.001)
        assertEquals(1, runtime.heartRateStatus)
        assertEquals("SAMSUNG_STATUS_SUCCESS", runtime.heartRateStatusLabel)
        assertEquals(listOf(800, 812, 0), runtime.ibiMs)
        assertEquals(listOf(0, 0, -2), runtime.ibiStatus)
        assertEquals(3, runtime.ibiCount)
        assertEquals(3, runtime.ibiStatusCount)
        assertEquals(2, runtime.cleanIbiCount)
        assertEquals(0, runtime.lowConfidenceIbiCount)
        assertEquals(1, runtime.nonPositiveIbiCount)
        assertEquals(false, runtime.ibiStatusMismatch)
    }

    @Test
    fun malformedBridgeAuditLongFieldsAreDropped() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "recording": true,
              "pending_local_chunks": 0,
              "health_last_upload_completed_ms": 99500.5,
              "health_pending_bytes": -1,
              "app_version_code": 15.5,
              "watchface_version_code": 15.5,
              "health_capabilities_at_ms": 99500.5,
              "stress_stale_after_ms": 219000.5
            }
            """.trimIndent()
        )

        assertEquals(0L, status.healthLastUploadCompletedMs)
        assertEquals(0L, status.healthPendingBytes)
        assertNull(status.appVersionCode)
        assertNull(status.watchfaceVersionCode)
        assertEquals(0L, status.healthCapabilitiesAtMs)
        assertEquals(0L, status.stressStaleAfterMs)
    }

    @Test
    fun parsesOnlyKnownStressSignalAlignmentAuditFields() {
        val valid = ClawHarkStatus.fromJson(
            """
            {
              "stress_signal_alignment": "time_offset",
              "stress_signal_confidence_adjustment": -0.02,
              "stress_signal_skew_ms": 55000
            }
            """.trimIndent()
        )
        val invalid = ClawHarkStatus.fromJson(
            """
            {
              "stress_signal_alignment": "mixed<script>",
              "stress_signal_confidence_adjustment": -0.08,
              "stress_signal_skew_ms": 91000
            }
            """.trimIndent()
        )

        assertEquals("time_offset", valid.stressSignalAlignment)
        assertEquals(-0.02, valid.stressSignalConfidenceAdjustment!!, 0.001)
        assertEquals(55_000L, valid.stressSignalSkewMs)
        assertNull(invalid.stressSignalAlignment)
        assertNull(invalid.stressSignalConfidenceAdjustment)
        assertNull(invalid.stressSignalSkewMs)
    }

    @Test
    fun parsesNoContactRejectedHeartRateAsReasonOnlyDiagnostic() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "heart_rate_rejected_bpm": 0,
              "heart_rate_rejected_at_ms": 99500,
              "heart_rate_rejected_reason": "no_sensor_contact",
              "heart_rate_rejected_accuracy": "NO_CONTACT"
            }
            """.trimIndent()
        )

        assertNull(status.heartRateRejectedBpm)
        assertEquals(99_500L, status.heartRateRejectedAtMs)
        assertEquals("no_sensor_contact", status.heartRateRejectedReason)
        assertEquals("NO_CONTACT", status.heartRateRejectedAccuracy)
    }

    @Test
    fun parsesHrvSourceBridgeFields() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "hrv_available": true,
              "hrv_rmssd_ms": 42.0,
              "hrv_at_ms": 99500,
              "hrv_source": "sensor_type_heart_beat",
              "hrv_rmssd_rejected_at_ms": 99000,
              "hrv_rmssd_rejected_source": "sensor_type_heart_beat",
              "hrv_rmssd_rejected_reason": "low_quality"
            }
            """.trimIndent()
        )

        assertEquals(42.0, status.hrvRmssdMs!!, 0.001)
        assertEquals(99_500L, status.hrvAtMs)
        assertEquals("sensor_type_heart_beat", status.hrvSource)
        assertEquals(99_000L, status.hrvRmssdRejectedAtMs)
        assertEquals("sensor_type_heart_beat", status.hrvRmssdRejectedSource)
        assertEquals("low_quality", status.hrvRmssdRejectedReason)
    }

    @Test
    fun keepsSourceMissingHrvDiagnosticWhileDroppingAcceptedCompanionFields() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "hrv_available": true,
              "hrv_rmssd_ms": 42.0,
              "hrv_at_ms": 99500,
              "hrv_sample_quality": "accepted",
              "hrv_quality": 0.91,
              "hrv_window_ms": 45000.0,
              "hrv_window_start_ms": 54500,
              "hrv_window_end_ms": 99500,
              "hrv_mean_heart_rate_bpm": 78.0,
              "hrv_sdnn_ms": 28.0,
              "hrv_pnn50_pct": 16.0,
              "hrv_1m_avg_ms": 40.0,
              "hrv_5m_avg_ms": 45.0,
              "hrv_trend_ms_per_min": -2.0,
              "hrv_1m_samples": 3,
              "hrv_5m_samples": 6,
              "hrv_clean_rr_count": 34,
              "hrv_raw_rr_count": 36
            }
            """.trimIndent()
        )

        assertEquals(42.0, status.hrvRmssdMs!!, 0.001)
        assertEquals(99_500L, status.hrvAtMs)
        assertNull(status.hrvSource)
        assertNull(status.hrvSampleQuality)
        assertNull(status.hrvQuality)
        assertNull(status.hrvWindowMs)
        assertEquals(0L, status.hrvWindowStartMs)
        assertEquals(0L, status.hrvWindowEndMs)
        assertNull(status.hrvMeanHeartRateBpm)
        assertNull(status.hrvSdnnMs)
        assertNull(status.hrvPnn50Pct)
        assertNull(status.hrvAvg1mMs)
        assertNull(status.hrvAvg5mMs)
        assertNull(status.hrvTrendMsPerMin)
        assertEquals(0, status.hrvSamples1m)
        assertEquals(0, status.hrvSamples5m)
        assertEquals(0, status.hrvCleanRrCount)
        assertEquals(0, status.hrvRawRrCount)
        assertNull(
            freshAcceptedHrvRmssdOrNull(
                hrvAvailable = status.hrvAvailable,
                hrvRmssdMs = status.hrvRmssdMs,
                hrvAtMs = status.hrvAtMs,
                hrvQuality = status.hrvQuality,
                nowMs = 100_000L,
                hrvSampleQuality = status.hrvSampleQuality,
                hrvSource = status.hrvSource
            )
        )
        assertEquals("HRV source missing", HrvPresentationCopy.select(status, nowMs = 100_000L).line)
    }

    @Test
    fun sanitizesStressEvidenceTokenListsFromBridgeJson() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "stress_drivers": [
                "HR_ONLY_MATURE_SUSTAINED_SIGNAL",
                "movement_context",
                "bad<script>",
                "movement__context",
                "123"
              ],
              "stress_display_blockers": [
                "STALE",
                "confidence_below_0_55",
                "bad<script>",
                "123"
              ]
            }
            """.trimIndent()
        )

        assertEquals(
            listOf("hr_only_mature_sustained_signal", "movement_context"),
            status.stressDrivers
        )
        assertEquals(
            listOf("stale", "confidence_below_0_55"),
            status.stressDisplayBlockers
        )
    }

    @Test
    fun warnsWhenBacklogIsGrowing() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = RecorderBatteryLifePolicy.RECORDING_UPLOAD_VISIBLE_WARNING_PENDING_CHUNKS,
            uploadFields = StatusUploadFields(
                uploadsSucceeded = 5
            )
        )

        assertTrue(status.hasUploadWarning)
        assertFalse(isRecordingUploadWarning(uploadsFailed = 0, pendingChunks = 25, driveStatus = "OK"))
        assertFalse(
            isRecordingUploadWarning(
                uploadsFailed = 0,
                pendingChunks = RecorderBatteryLifePolicy.RECORDING_UPLOAD_WARNING_PENDING_CHUNKS + 1,
                driveStatus = "OK"
            )
        )
        assertTrue(
            isRecordingUploadWarning(
                uploadsFailed = 0,
                pendingChunks = RecorderBatteryLifePolicy.RECORDING_UPLOAD_VISIBLE_WARNING_PENDING_CHUNKS,
                driveStatus = "OK"
            )
        )

        val presentation = status.toPresentation()
        assertEquals("ClawHark", presentation.title)
        assertEquals("OK", presentation.shortText)
        assertEquals("Ready", presentation.detailText)
        assertEquals(100f, presentation.rangeValue, 0.01f)
        assertFalse(presentation.warning)
        assertTrue(presentation.auditEvidence.contains("recording_upload_warning=true"))
        assertTrue(presentation.auditEvidence.contains("local_chunks=96"))
    }

    @Test
    fun warnsWhenAnyUploadFailed() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            uploadFields = StatusUploadFields(
                uploadsSucceeded = 7,
                uploadsFailed = 1
            )
        )

        assertTrue(status.hasUploadWarning)
        assertTrue(isRecordingUploadWarning(uploadsFailed = 1, pendingChunks = 0, driveStatus = "OK"))

        val presentation = status.toPresentation()
        assertEquals("OK", presentation.shortText)
        assertEquals("Ready", presentation.detailText)
        assertEquals(100f, presentation.rangeValue, 0.01f)
        assertFalse(presentation.warning)
        assertTrue(presentation.auditEvidence.contains("upload_failures=1"))
    }

    @Test
    fun warnsWhenDriveStatusFailed() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            uploadFields = StatusUploadFields(
                uploadsSucceeded = 3,
                driveStatus = "FAILED"
            )
        )

        assertTrue(status.hasUploadWarning)
        assertTrue(isRecordingUploadWarning(uploadsFailed = 0, pendingChunks = 0, driveStatus = "FAILED"))
        assertEquals("OK", status.toPresentation().shortText)
    }

    @Test
    fun parsesHealthUploadBacklogFields() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "recording": true,
              "pending_local_chunks": 0,
              "uploads_succeeded": 7,
              "last_drive_status": "OK",
              "drive_last_operation": "health_upload",
              "drive_last_stage": "upload",
              "drive_last_success": false,
              "drive_last_http_code": 403,
              "drive_last_error_kind": "http_403",
              "drive_last_diagnostic_at_ms": 1779177899000,
              "drive_consecutive_failures": 2,
              "drive_token_refresh_count": 4,
              "drive_folder_known": true,
              "drive_account_email": "watch-uploader@example.com",
              "drive_account_display_name": "Watch Uploader",
              "drive_account_permission_id": "perm123",
              "drive_account_identity_at_ms": 1779177898500,
              "health_upload_status": "PARTIAL 2 ok, failed health_2026-05-19_08-05-00.jsonl",
              "health_upload_running": true,
              "health_last_uploaded_path": "ClawHark/2026-05-19/health/health_2026-05-19_08-00-00.jsonl",
              "health_last_failed_path": "ClawHark/2026-05-19/health/health_2026-05-19_08-05-00.jsonl",
              "health_last_upload_completed_ms": 1779177900000,
              "health_pending_batches": 3,
              "health_pending_bytes": 2048,
              "health_oldest_pending_batch": "health_2026-05-19_08-05-00.jsonl",
              "health_newest_pending_batch": "health_2026-05-19_08-10-00_active.jsonl"
            }
            """.trimIndent()
        )

        assertEquals("PARTIAL 2 ok, failed health_2026-05-19_08-05-00.jsonl", status.healthUploadStatus)
        assertEquals("health_upload", status.driveLastOperation)
        assertEquals("upload", status.driveLastStage)
        assertFalse(status.driveLastSuccess!!)
        assertEquals(403, status.driveLastHttpCode)
        assertEquals("http_403", status.driveLastErrorKind)
        assertEquals(1_779_177_899_000L, status.driveLastDiagnosticAtMs)
        assertEquals(2, status.driveConsecutiveFailures)
        assertEquals(4, status.driveTokenRefreshCount)
        assertTrue(status.driveFolderKnown!!)
        assertEquals("watch-uploader@example.com", status.driveAccountEmail)
        assertEquals("Watch Uploader", status.driveAccountDisplayName)
        assertEquals("perm123", status.driveAccountPermissionId)
        assertEquals(1_779_177_898_500L, status.driveAccountIdentityAtMs)
        assertTrue(status.healthUploadRunning)
        assertEquals("ClawHark/2026-05-19/health/health_2026-05-19_08-00-00.jsonl", status.healthLastUploadedPath)
        assertEquals("ClawHark/2026-05-19/health/health_2026-05-19_08-05-00.jsonl", status.healthLastFailedPath)
        assertEquals(1_779_177_900_000L, status.healthLastUploadCompletedMs)
        assertEquals(3, status.healthPendingBatches)
        assertEquals(2048L, status.healthPendingBytes)
        assertEquals("health_2026-05-19_08-05-00.jsonl", status.healthOldestPendingBatch)
        assertEquals("health_2026-05-19_08-10-00_active.jsonl", status.healthNewestPendingBatch)
        assertTrue(status.hasHealthUploadWarning)
        assertTrue(
            isHealthUploadWarning(
                healthUploadStatus = "PARTIAL 2 ok, failed health_2026-05-19_08-05-00.jsonl",
                healthPendingBatches = 3
            )
        )
        assertTrue(status.hasUploadWarning)
    }

    @Test
    fun parsesHealthCapabilitySupportFlagsFromBridge() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "recording": true,
              "pending_local_chunks": 0,
              "health_capabilities_at_ms": 1779177900000,
              "android_sensor_capabilities_at_ms": 1779177800000,
              "health_services_measure_data_types": ["HeartRate"],
              "health_services_passive_data_types": ["Daily Steps", "Daily Calories", "Daily Distance"],
              "heart_rate_measure_supported": true,
              "heart_rate_passive_supported": false,
              "daily_steps_supported": true,
              "daily_calories_supported": true,
              "daily_distance_supported": false,
              "raw_heart_beat_sensor_available": false,
              "raw_heart_beat_sensor_name": "Pixel raw beat",
              "raw_heart_rate_sensor_available": true,
              "raw_heart_rate_sensor_name": "Pixel optical HR"
            }
            """.trimIndent()
        )

        assertEquals(1_779_177_900_000L, status.healthCapabilitiesAtMs)
        assertEquals(1_779_177_800_000L, status.androidSensorCapabilitiesAtMs)
        assertEquals(listOf("HeartRate"), status.healthServicesMeasureDataTypes)
        assertEquals(
            listOf("Daily Steps", "Daily Calories", "Daily Distance"),
            status.healthServicesPassiveDataTypes
        )
        assertEquals(true, status.heartRateMeasureSupported)
        assertEquals(false, status.heartRatePassiveSupported)
        assertEquals(true, status.dailyStepsSupported)
        assertEquals(true, status.dailyCaloriesSupported)
        assertEquals(false, status.dailyDistanceSupported)
        assertEquals(false, status.rawHeartBeatSensorAvailable)
        assertNull(status.rawHeartBeatSensorName)
        assertEquals(true, status.rawHeartRateSensorAvailable)
        assertEquals("Pixel optical HR", status.rawHeartRateSensorName)
    }

    @Test
    fun parsesBatteryBridgeFieldsForWatchFace() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "recording": true,
              "pending_local_chunks": 0,
              "battery_level": 87,
              "battery_charging": true,
              "battery_drain_percent_per_hour": 2.5
            }
            """.trimIndent()
        )

        assertEquals(87, status.batteryLevel)
        assertTrue(status.batteryCharging)
        assertEquals(2.5, status.batteryDrainPercentPerHour!!, 0.001)
    }

    @Test
    fun rejectsInvalidBatteryBridgeFields() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "recording": true,
              "pending_local_chunks": 0,
              "battery_level": 142,
              "battery_charging": true,
              "battery_drain_percent_per_hour": "nope"
            }
            """.trimIndent()
        )

        assertEquals(null, status.batteryLevel)
        assertTrue(status.batteryCharging)
        assertEquals(null, status.batteryDrainPercentPerHour)
    }

    @Test
    fun healthUploadWarningSurfacesWhenRecordingUploadsAreHealthy() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            uploadFields = StatusUploadFields(
                uploadsSucceeded = 7,
                driveStatus = "OK"
            ),
            healthUploadFields = StatusHealthUploadFields(
                healthUploadStatus = "FAILED health_2026-05-19_08-05-00.jsonl",
                healthPendingBatches = 2
            )
        )

        val presentation = status.toPresentation()
        assertEquals("ClawHark", presentation.title)
        assertEquals("OK", presentation.shortText)
        assertEquals("Ready", presentation.detailText)
        assertEquals(100f, presentation.rangeValue, 0.01f)
        assertFalse(presentation.warning)
        assertTrue(presentation.auditEvidence.contains("health_upload_warning=true"))
        assertTrue(presentation.auditEvidence.contains("health_pending_batches=2"))
    }

    @Test
    fun routineHealthBacklogStaysAuditOnlyBelowVisibleThreshold() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            uploadFields = StatusUploadFields(
                uploadsSucceeded = 7,
                driveStatus = "OK"
            ),
            healthUploadFields = StatusHealthUploadFields(
                healthUploadStatus = "OK 1 batch",
                healthPendingBatches = RecorderBatteryLifePolicy.HEALTH_UPLOAD_WARNING_PENDING_BATCHES + 3
            )
        )

        assertFalse(status.hasHealthUploadWarning)

        val presentation = status.toPresentation()
        assertEquals("ready", presentation.mode)
        assertFalse(presentation.detailText.contains("health"))
    }

    @Test
    fun stoppedStateUsesOffText() {
        val status = ClawHarkStatus(recording = false, pendingChunks = 0)

        val presentation = status.toPresentation()
        assertFalse(status.hasUploadWarning)
        assertEquals("ClawHark", presentation.title)
        assertEquals("OFF", presentation.shortText)
        assertEquals("Recorder off", presentation.detailText)
    }

    @Test
    fun fallbackChunksUsedWhenBridgeOmitsPendingChunks() {
        val status = ClawHarkStatus.fromJson(
            """{"recording":true}""",
            fallbackChunks = RecorderBatteryLifePolicy.RECORDING_UPLOAD_VISIBLE_WARNING_PENDING_CHUNKS
        )

        assertEquals(RecorderBatteryLifePolicy.RECORDING_UPLOAD_VISIBLE_WARNING_PENDING_CHUNKS, status.pendingChunks)
        assertTrue(status.hasUploadWarning)
    }

    @Test
    fun stressInsightTakesComplicationSpaceWhenUploadsAreHealthy() {
        val nowMs = 100_000L
        val status = ClawHarkStatus.fromJson(
            """
            {
              "recording": true,
              "pending_local_chunks": 0,
              "uploads_succeeded": 20,
              "uploads_failed": 0,
              "last_drive_status": "OK",
              "heart_rate_available": true,
              "heart_rate_bpm": 96,
              "heart_rate_at_ms": 99000,
              "heart_rate_source": "health_services_measure",
              "heart_rate_accuracy": "SensorAccuracy(2)",
              "heart_rate_baseline_bpm": 70,
              "heart_rate_baseline_samples": 8,
              "heart_rate_1m_samples": 4,
              "heart_rate_5m_samples": 9,
              "heart_rate_rejected_bpm": 172,
              "heart_rate_rejected_at_ms": 99500,
              "heart_rate_rejected_sample_at_ms": 106000,
              "heart_rate_rejected_reason": "future_timestamp",
              "hrv_available": true,
              "hrv_source": "sensor_type_heart_beat",
              "hrv_rmssd_ms": 18,
              "hrv_at_ms": 99000,
              "hrv_quality": 0.90,
              "hrv_sdnn_ms": 22,
              "hrv_pnn50_pct": 12.5,
              "hrv_baseline_rmssd_ms": 52,
              "hrv_baseline_samples": 8,
              "stress_score": 84,
              "stress_level": "high",
              "stress_confidence": 0.86,
              "stress_confidence_tier": "strong",
              "stress_displayable": true,
              "stress_display_state": "strong",
              "stress_stale_after_ms": 219000,
              "stress_short_text": "STR 84!",
              "stress_label": "High stress 84",
              "stress_at_ms": 99000,
              "stress_calculated_at_ms": 100000,
              "stress_drivers": ["hr_above_baseline_26bpm", "hrv_below_baseline_65pct"],
              "stress_display_blockers": [],
              "words_today": 8421
            }
            """.trimIndent()
        )

        assertTrue(status.hasFreshStressInsight(nowMs))
        assertTrue(status.stressDisplayable)
        assertEquals("strong", status.stressConfidenceTier)
        assertEquals("strong", status.stressDisplayState)
        assertEquals(219_000L, status.stressStaleAfterMs)
        assertEquals("health_services_measure", status.heartRateSource)
        assertEquals("SensorAccuracy(2)", status.heartRateAccuracy)
        assertEquals(8, status.heartRateBaselineSamples)
        assertEquals(4, status.heartRateSamples1m)
        assertEquals(9, status.heartRateSamples5m)
        assertEquals(172.0, status.heartRateRejectedBpm!!, 0.001)
        assertEquals(99_500L, status.heartRateRejectedAtMs)
        assertEquals(106_000L, status.heartRateRejectedSampleAtMs)
        assertEquals("future_timestamp", status.heartRateRejectedReason)
        assertEquals(22.0, status.hrvSdnnMs!!, 0.001)
        assertEquals(12.5, status.hrvPnn50Pct!!, 0.001)
        assertEquals(8, status.hrvBaselineSamples)
        assertEquals(100_000L, status.stressCalculatedAtMs)
        assertEquals(listOf("hr_above_baseline_26bpm", "hrv_below_baseline_65pct"), status.stressDrivers)
        assertEquals(emptyList<String>(), status.stressDisplayBlockers)
        val presentation = status.toPresentation(nowMs)
        assertEquals("HR + HRV stress", presentation.title)
        assertEquals("STR 84!", presentation.shortText)
        assertEquals(
            "STR 84! · conf 86% · HR 96, HRV 18 · HRV 18 (-65%) · HRV q 90% · HRV SDNN 22 · HRV pNN50 13% · HR 96 (+26 vs base) · 8.4k words",
            presentation.detailText
        )
        assertEquals(84f, presentation.rangeValue, 0.01f)
        assertTrue(presentation.warning)
        assertEquals(
            listOf(
                "STR 84!",
                "conf 86%",
                "HR 96, HRV 18",
                "HRV 18 (-65%)",
                "HRV q 90%",
                "HRV SDNN 22",
                "HRV pNN50 13%",
                "HR 96 (+26 vs base)"
            ),
            presentation.evidence
        )
    }

    @Test
    fun exerciseWithoutFreshHeartRateUsesHrWaitingComplicationInsteadOfStressOrHrv() {
        val nowMs = 100_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            uploadFields = StatusUploadFields(
                uploadsSucceeded = 20,
                driveStatus = "OK"
            ),
            hrvFields = StatusHrvFields(
                hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
                hrvRmssdMs = 12.0,
                hrvAtMs = 99_000L,
                hrvQuality = 0.9,
                hrvBaselineRmssdMs = 50.0,
                hrvBaselineSamples = 8
            ),
            movementFields = StatusMovementFields(
                exerciseType = "BIKING",
                activityAtMs = 98_000L
            ),
            stressFields = StatusStressFields(
                stressScore = 88,
                stressLevel = "high",
                stressConfidence = 0.9,
                stressDisplayable = true,
                stressShortText = "STR 88!",
                stressAtMs = 99_000L
            )
        )

        assertFalse(status.hasFreshStressInsight(nowMs))
        val presentation = status.toPresentation(nowMs)

        assertEquals("biking_hr", presentation.mode)
        assertEquals("Zone 2 target", presentation.title)
        assertEquals("Z2 --", presentation.shortText)
        assertEquals(
            "Biking · HR waiting · Target Z2 120-140",
            presentation.detailText
        )
        assertEquals(0f, presentation.rangeValue, 0.01f)
        assertFalse(presentation.warning)
        assertEquals(listOf("Biking", "HR waiting", "Target Z2 120-140"), presentation.evidence)
    }

    @Test
    fun exerciseWithoutFreshHeartRateShowsFutureTimestampBeforeRejectedDiagnostic() {
        val nowMs = 100_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            uploadFields = StatusUploadFields(
                uploadsSucceeded = 20,
                driveStatus = "OK"
            ),
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 104.0,
                heartRateAtMs = 105_000L,
                heartRateSource = "health_services_measure",
                heartRateRejectedReason = "low_accuracy",
                heartRateRejectedAtMs = 99_500L
            ),
            movementFields = StatusMovementFields(
                exerciseType = "BIKING",
                activityAtMs = 98_000L
            ),
            stressFields = StatusStressFields(
                stressScore = 88,
                stressLevel = "high",
                stressConfidence = 0.9,
                stressDisplayable = true,
                stressShortText = "STR 88!",
                stressAtMs = 99_000L
            )
        )

        val presentation = status.toPresentation(nowMs)

        assertEquals("biking_hr", presentation.mode)
        assertEquals("Zone 2 target", presentation.title)
        assertEquals("Z2 --", presentation.shortText)
        assertEquals(
            "Biking · HR timestamp · Target Z2 120-140",
            presentation.detailText
        )
        assertFalse(presentation.warning)
        assertEquals(listOf("Biking", "HR timestamp", "Target Z2 120-140"), presentation.evidence)
    }

    @Test
    fun explicitStressDisplayBlockersHardVetoFreshInsightButTimeSkewDriverDoesNot() {
        val nowMs = 100_000L
        val explicitBlocker = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            stressFields = StatusStressFields(
                stressScore = 78,
                stressLevel = "high",
                stressConfidence = 0.86,
                stressDisplayable = true,
                stressAtMs = 99_000L,
                stressDisplayBlockers = listOf("stress_signals_time_skewed")
            )
        )
        val modelBlocker = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            stressFields = StatusStressFields(
                stressScore = 78,
                stressLevel = "high",
                stressConfidence = 0.86,
                stressDisplayable = true,
                stressAtMs = 99_000L,
                stressDrivers = listOf("stress_signals_time_skewed")
            )
        )

        assertFalse(explicitBlocker.hasFreshStressInsight(nowMs))
        assertTrue(modelBlocker.hasFreshStressInsight(nowMs))
    }

    @Test
    fun bikingComplicationShowsFreshRejectedHeartRateDiagnostic() {
        val nowMs = 100_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            uploadFields = StatusUploadFields(
                uploadsSucceeded = 20,
                driveStatus = "OK"
            ),
            heartRateFields = StatusHeartRateFields(
                heartRateRejectedReason = "abrupt_non_exercise_step",
                heartRateRejectedAtMs = 99_000L
            ),
            movementFields = StatusMovementFields(
                exerciseType = "BIKING",
                activityAtMs = 98_000L
            ),
            stressFields = StatusStressFields(
                stressScore = 88,
                stressLevel = "high",
                stressConfidence = 0.9,
                stressDisplayable = true,
                stressShortText = "STR 88!",
                stressAtMs = 99_000L
            )
        )

        val presentation = status.toPresentation(nowMs)

        assertEquals("biking_hr", presentation.mode)
        assertEquals("Zone 2 target", presentation.title)
        assertEquals(
            "Biking · HR jump rejected · Target Z2 120-140",
            presentation.detailText
        )
        assertEquals(listOf("Biking", "HR jump rejected", "Target Z2 120-140"), presentation.evidence)
    }

    @Test
    fun bikingComplicationShowsReasonlessRejectedHeartRateDiagnostic() {
        val nowMs = 100_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            uploadFields = StatusUploadFields(
                uploadsSucceeded = 20,
                driveStatus = "OK"
            ),
            heartRateFields = StatusHeartRateFields(
                heartRateRejectedBpm = 158.0,
                heartRateRejectedAtMs = 99_000L
            ),
            movementFields = StatusMovementFields(
                exerciseType = "BIKING",
                activityAtMs = 98_000L
            ),
            stressFields = StatusStressFields(
                stressScore = 88,
                stressLevel = "high",
                stressConfidence = 0.9,
                stressDisplayable = true,
                stressShortText = "STR 88!",
                stressAtMs = 99_000L
            )
        )

        val presentation = status.toPresentation(nowMs)

        assertEquals("biking_hr", presentation.mode)
        assertEquals("Zone 2 target", presentation.title)
        assertEquals(
            "Biking · HR rejected · Target Z2 120-140",
            presentation.detailText
        )
        assertEquals(listOf("Biking", "HR rejected", "Target Z2 120-140"), presentation.evidence)
    }

    @Test
    fun bikingComplicationShowsHeartRateAvailabilityDiagnostic() {
        val nowMs = 100_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            uploadFields = StatusUploadFields(
                uploadsSucceeded = 20,
                driveStatus = "OK"
            ),
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = false,
                heartRateAvailabilitySource = "permission",
                heartRateAvailabilityReason = "BODY_SENSORS missing",
                heartRateAvailabilityAtMs = 99_000L
            ),
            movementFields = StatusMovementFields(
                exerciseType = "BIKING",
                activityAtMs = 98_000L
            ),
            stressFields = StatusStressFields(
                stressScore = 88,
                stressLevel = "high",
                stressConfidence = 0.9,
                stressDisplayable = true,
                stressShortText = "STR 88!",
                stressAtMs = 99_000L
            )
        )

        val presentation = status.toPresentation(nowMs)

        assertEquals("biking_hr", presentation.mode)
        assertEquals("Zone 2 target", presentation.title)
        assertEquals(
            "Biking · HR permission off · Target Z2 120-140",
            presentation.detailText
        )
        assertEquals(listOf("Biking", "HR permission off", "Target Z2 120-140"), presentation.evidence)
    }

    @Test
    fun bikingComplicationUsesPassiveHeartRateAvailabilityDiagnostic() {
        val nowMs = 100_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            uploadFields = StatusUploadFields(
                uploadsSucceeded = 20,
                driveStatus = "OK"
            ),
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = false,
                passiveHeartRateAvailable = false,
                heartRateAvailabilitySource = "health_services_measure",
                heartRateAvailabilityReason = "sample accepted",
                heartRateAvailabilityAtMs = 99_000L
            ),
            movementFields = StatusMovementFields(
                exerciseType = "BIKING",
                activityAtMs = 98_000L
            ),
            stressFields = StatusStressFields(
                stressScore = 88,
                stressLevel = "high",
                stressConfidence = 0.9,
                stressDisplayable = true,
                stressShortText = "STR 88!",
                stressAtMs = 99_000L
            ),
            healthCapabilityFields = StatusHealthCapabilityFields(
                passiveHeartRateAvailabilitySource = "health_services_passive",
                passiveHeartRateAvailabilityReason = "UNAVAILABLE_DEVICE_OFF_BODY",
                passiveHeartRateAvailabilityAtMs = 99_500L
            )
        )

        val presentation = status.toPresentation(nowMs)

        assertEquals("biking_hr", presentation.mode)
        assertEquals("Zone 2 target", presentation.title)
        assertEquals(
            "Biking · HR off wrist · Target Z2 120-140",
            presentation.detailText
        )
        assertEquals(listOf("Biking", "HR off wrist", "Target Z2 120-140"), presentation.evidence)
    }

    @Test
    fun explicitStressDisplayableFalseSuppressesComplicationStressEvenWhenScoreIsFresh() {
        val nowMs = 100_000L
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            uploadFields = StatusUploadFields(
                uploadsSucceeded = 20
            ),
            appFields = StatusAppFields(
                wordsToday = 8421
            ),
            stressFields = StatusStressFields(
                stressScore = 88,
                stressLevel = "high",
                stressConfidence = 0.9,
                stressDisplayable = false,
                stressShortText = "STR 88!",
                stressAtMs = 99_000L
            )
        )

        assertFalse(status.hasFreshStressInsight(nowMs))
        val presentation = status.toPresentation(nowMs)

        assertEquals("Words today", presentation.title)
        assertEquals("8.4k", presentation.shortText)
        assertEquals("8.4k words", presentation.detailText)
    }

    @Test
    fun parsesFreshRejectedHrvDiagnosticsFromBridgeJson() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "recording": true,
              "pending_local_chunks": 0,
              "hrv_available": true,
              "hrv_source": "sensor_type_heart_beat",
              "hrv_sample_quality": "low_quality",
              "hrv_window_ms": 45200,
	              "hrv_mean_heart_rate_bpm": 76.4,
	              "hrv_rmssd_rejected_ms": 14,
	              "hrv_rmssd_rejected_at_ms": 99000,
	              "hrv_rmssd_rejected_sample_at_ms": 106000,
		              "hrv_rmssd_rejected_reason": "low_quality",
		              "hrv_rmssd_rejected_quality": 0.42,
		              "hrv_rmssd_rejected_window_ms": 24000,
		              "hrv_rmssd_rejected_window_start_ms": 82000,
		              "hrv_rmssd_rejected_window_end_ms": 106000,
	              "hrv_rmssd_rejected_mean_heart_rate_bpm": 74,
	              "hrv_rmssd_rejected_reference_heart_rate_bpm": 118,
	              "hrv_rmssd_rejected_reference_heart_rate_at_ms": 98500,
	              "hrv_rmssd_rejected_reference_heart_rate_source": "health_services_measure",
	              "hrv_rmssd_rejected_previous_ms": 42,
	              "hrv_rmssd_rejected_previous_at_ms": 97000,
	              "hrv_rmssd_rejected_clean_rr_count": 25,
              "hrv_rmssd_rejected_raw_rr_count": 42,
              "hrv_rmssd_rejected_rr_count": 17,
              "hrv_rmssd_rejected_low_confidence_rr_count": 9
            }
            """.trimIndent()
        )

        assertEquals("low_quality", status.hrvSampleQuality)
        assertEquals(14.0, status.hrvRmssdRejectedMs!!, 0.001)
        assertEquals(99_000L, status.hrvRmssdRejectedAtMs)
        assertEquals(106_000L, status.hrvRmssdRejectedSampleAtMs)
        assertEquals("low_quality", status.hrvRmssdRejectedReason)
        assertNull(status.hrvWindowMs)
        assertNull(status.hrvMeanHeartRateBpm)
        assertEquals(0.42, status.hrvRmssdRejectedQuality!!, 0.001)
        assertEquals(24_000.0, status.hrvRmssdRejectedWindowMs!!, 0.001)
        assertEquals(82_000L, status.hrvRmssdRejectedWindowStartMs)
        assertEquals(106_000L, status.hrvRmssdRejectedWindowEndMs)
        assertEquals(74.0, status.hrvRmssdRejectedMeanHeartRateBpm!!, 0.001)
        assertEquals(118.0, status.hrvRmssdRejectedReferenceHeartRateBpm!!, 0.001)
        assertEquals(98_500L, status.hrvRmssdRejectedReferenceHeartRateAtMs)
        assertEquals("health_services_measure", status.hrvRmssdRejectedReferenceHeartRateSource)
        assertEquals(42.0, status.hrvRmssdRejectedPreviousMs!!, 0.001)
        assertEquals(97_000L, status.hrvRmssdRejectedPreviousAtMs)
        assertEquals(25, status.hrvRmssdRejectedCleanRrCount)
        assertEquals(42, status.hrvRmssdRejectedRawRrCount)
        assertEquals(17, status.hrvRmssdRejectedRrCount)
        assertEquals(9, status.hrvRmssdRejectedLowConfidenceRrCount)
    }

    @Test
    fun parsesNegativeHrvDiagnosticCountsAsZero() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "recording": true,
              "pending_local_chunks": 0,
              "heart_rate_baseline_samples": -8,
              "heart_rate_1m_samples": -1,
              "heart_rate_5m_samples": -5,
              "hrv_baseline_samples": -8,
              "hrv_1m_samples": -1,
              "hrv_5m_samples": -5,
              "hrv_clean_rr_count": -34,
              "hrv_raw_rr_count": -36,
              "hrv_rejected_rr_count": -2,
              "hrv_low_confidence_rr_count": -1,
              "hrv_rmssd_rejected_clean_rr_count": -25,
              "hrv_rmssd_rejected_raw_rr_count": -42,
              "hrv_rmssd_rejected_rr_count": -17,
              "hrv_rmssd_rejected_low_confidence_rr_count": -9
            }
            """.trimIndent()
        )

        assertEquals(0, status.heartRateBaselineSamples)
        assertEquals(0, status.heartRateSamples1m)
        assertEquals(0, status.heartRateSamples5m)
        assertEquals(0, status.hrvBaselineSamples)
        assertEquals(0, status.hrvSamples1m)
        assertEquals(0, status.hrvSamples5m)
        assertEquals(0, status.hrvCleanRrCount)
        assertEquals(0, status.hrvRawRrCount)
        assertEquals(0, status.hrvRejectedRrCount)
        assertEquals(0, status.hrvLowConfidenceRrCount)
        assertEquals(0, status.hrvRmssdRejectedCleanRrCount)
        assertEquals(0, status.hrvRmssdRejectedRawRrCount)
        assertEquals(0, status.hrvRmssdRejectedRrCount)
        assertEquals(0, status.hrvRmssdRejectedLowConfidenceRrCount)
    }

    @Test
    fun parsesDailyMovementMetricsFromBridgeJson() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "recording": true,
              "pending_local_chunks": 0,
              "daily_metrics_available": true,
              "passive_activity_available": true,
              "steps_daily": 8421,
              "steps_daily_at_ms": 98000,
              "calories_daily": 1240,
              "calories_daily_at_ms": 98100,
              "distance_daily_m": 6200,
              "distance_daily_m_at_ms": 98200,
              "steps_delta": 21,
              "steps_delta_window_ms": 30000,
              "steps_per_min": 42,
              "steps_per_min_at_ms": 99000,
              "distance_delta_m": 45,
              "distance_delta_window_ms": 30000,
              "distance_m_per_min": 90,
              "distance_m_per_min_at_ms": 99000,
              "calories_delta": 3,
              "calories_delta_window_ms": 30000,
              "calories_per_min": 6,
              "calories_per_min_at_ms": 99000,
              "movement_active": true,
              "movement_at_ms": 99000,
              "movement_source": "steps_per_min",
              "daily_metric_rejected_metric": "steps_daily",
              "daily_metric_rejected_value": 99999,
              "daily_metric_rejected_at_ms": 99500,
              "daily_metric_rejected_sample_at_ms": 106000,
              "daily_metric_rejected_source": "health_services_passive",
              "daily_metric_rejected_reason": "future_timestamp",
              "user_activity_rejected_state": "USER_ACTIVITY_EXERCISE",
              "user_activity_rejected_exercise_type": "BIKING",
              "user_activity_rejected_at_ms": 99600,
              "user_activity_rejected_sample_at_ms": 106100,
              "user_activity_rejected_source": "health_services",
              "user_activity_rejected_reason": "future_timestamp"
            }
            """.trimIndent()
        )

        assertTrue(status.dailyMetricsAvailable)
        assertTrue(status.passiveActivityAvailable)
        assertEquals(8_421.0, status.stepsDaily!!, 0.001)
        assertEquals(98_000L, status.stepsDailyAtMs)
        assertEquals(1_240.0, status.caloriesDaily!!, 0.001)
        assertEquals(98_100L, status.caloriesDailyAtMs)
        assertEquals(6_200.0, status.distanceDailyM!!, 0.001)
        assertEquals(98_200L, status.distanceDailyMAtMs)
        assertEquals(21.0, status.stepsDelta!!, 0.001)
        assertEquals(30_000L, status.stepsDeltaWindowMs)
        assertEquals(42.0, status.stepsPerMin!!, 0.001)
        assertEquals(99_000L, status.stepsPerMinAtMs)
        assertEquals(45.0, status.distanceDeltaM!!, 0.001)
        assertEquals(30_000L, status.distanceDeltaWindowMs)
        assertEquals(90.0, status.distanceMPerMin!!, 0.001)
        assertEquals(99_000L, status.distanceMPerMinAtMs)
        assertEquals(3.0, status.caloriesDelta!!, 0.001)
        assertEquals(30_000L, status.caloriesDeltaWindowMs)
        assertEquals(6.0, status.caloriesPerMin!!, 0.001)
        assertEquals(99_000L, status.caloriesPerMinAtMs)
        assertTrue(status.movementActive)
        assertEquals(99_000L, status.movementAtMs)
        assertEquals("steps_per_min", status.movementSource)
        assertEquals("steps_daily", status.dailyMetricRejectedMetric)
        assertEquals(99_999.0, status.dailyMetricRejectedValue!!, 0.001)
        assertEquals(99_500L, status.dailyMetricRejectedAtMs)
        assertEquals(106_000L, status.dailyMetricRejectedSampleAtMs)
        assertEquals("health_services_passive", status.dailyMetricRejectedSource)
        assertEquals("future_timestamp", status.dailyMetricRejectedReason)
        assertEquals("USER_ACTIVITY_EXERCISE", status.userActivityRejectedState)
        assertEquals("BIKING", status.userActivityRejectedExerciseType)
        assertEquals(99_600L, status.userActivityRejectedAtMs)
        assertEquals(106_100L, status.userActivityRejectedSampleAtMs)
        assertEquals("health_services", status.userActivityRejectedSource)
        assertEquals("future_timestamp", status.userActivityRejectedReason)
    }

    @Test
    fun dropsSemanticallyImpossibleDailyMovementMetricsFromBridgeJson() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "recording": true,
              "pending_local_chunks": 0,
              "daily_metrics_available": true,
              "steps_daily": -1,
              "steps_daily_at_ms": 98000,
              "calories_daily": -2,
              "calories_daily_at_ms": 98100,
              "distance_daily_m": -3,
              "distance_daily_m_at_ms": 98200,
              "steps_delta": -4,
              "steps_delta_window_ms": -30000,
              "steps_per_min": ${HealthMetricsMath.MAX_DAILY_STEPS_PER_MIN + 1.0},
              "steps_per_min_at_ms": 99000,
              "distance_delta_m": -5,
              "distance_delta_window_ms": -30000,
              "distance_m_per_min": ${HealthMetricsMath.MAX_DAILY_DISTANCE_M_PER_MIN + 1.0},
              "distance_m_per_min_at_ms": 99000,
              "calories_delta": -6,
              "calories_delta_window_ms": -30000,
              "calories_per_min": ${HealthMetricsMath.MAX_DAILY_CALORIES_PER_MIN + 1.0},
              "calories_per_min_at_ms": 99000
            }
            """.trimIndent()
        )

        assertNull(status.stepsDaily)
        assertEquals(0L, status.stepsDailyAtMs)
        assertNull(status.caloriesDaily)
        assertEquals(0L, status.caloriesDailyAtMs)
        assertNull(status.distanceDailyM)
        assertEquals(0L, status.distanceDailyMAtMs)
        assertNull(status.stepsDelta)
        assertNull(status.stepsDeltaWindowMs)
        assertNull(status.stepsPerMin)
        assertEquals(0L, status.stepsPerMinAtMs)
        assertNull(status.distanceDeltaM)
        assertNull(status.distanceDeltaWindowMs)
        assertNull(status.distanceMPerMin)
        assertEquals(0L, status.distanceMPerMinAtMs)
        assertNull(status.caloriesDelta)
        assertNull(status.caloriesDeltaWindowMs)
        assertNull(status.caloriesPerMin)
        assertEquals(0L, status.caloriesPerMinAtMs)
    }

    @Test
    fun dropsDailyMovementMetricsWithoutValidTimestampsFromBridgeJson() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "recording": true,
              "pending_local_chunks": 0,
              "daily_metrics_available": true,
              "steps_daily": 8421,
              "steps_daily_at_ms": -1,
              "calories_daily": 1240,
              "calories_daily_at_ms": 98100.5,
              "distance_daily_m": 6200,
              "steps_delta": 21,
              "steps_delta_window_ms": 30000,
              "steps_per_min": 42,
              "steps_per_min_at_ms": 99000.5,
              "distance_delta_m": 45,
              "distance_delta_window_ms": 30000,
              "distance_m_per_min": 90,
              "distance_m_per_min_at_ms": -1,
              "calories_delta": 3,
              "calories_delta_window_ms": 30000,
              "calories_per_min": 6,
              "calories_per_min_at_ms": 0
            }
            """.trimIndent()
        )

        assertNull(status.stepsDaily)
        assertEquals(0L, status.stepsDailyAtMs)
        assertNull(status.caloriesDaily)
        assertEquals(0L, status.caloriesDailyAtMs)
        assertNull(status.distanceDailyM)
        assertEquals(0L, status.distanceDailyMAtMs)
        assertNull(status.stepsDelta)
        assertNull(status.stepsDeltaWindowMs)
        assertNull(status.stepsPerMin)
        assertEquals(0L, status.stepsPerMinAtMs)
        assertNull(status.distanceDeltaM)
        assertNull(status.distanceDeltaWindowMs)
        assertNull(status.distanceMPerMin)
        assertEquals(0L, status.distanceMPerMinAtMs)
        assertNull(status.caloriesDelta)
        assertNull(status.caloriesDeltaWindowMs)
        assertNull(status.caloriesPerMin)
        assertEquals(0L, status.caloriesPerMinAtMs)
    }

    @Test
    fun stressInsightDoesNotShowStaleHrOrHrvEvidence() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "recording": true,
              "pending_local_chunks": 0,
              "uploads_succeeded": 20,
              "heart_rate_available": true,
              "heart_rate_bpm": 96,
              "heart_rate_at_ms": 1000,
              "hrv_available": true,
              "hrv_source": "sensor_type_heart_beat",
              "hrv_rmssd_ms": 18,
              "hrv_at_ms": 1000,
              "stress_score": 84,
              "stress_level": "high",
              "stress_confidence": 0.86,
              "stress_displayable": true,
              "stress_short_text": "STR 84!",
              "stress_at_ms": 499000
            }
            """.trimIndent()
        )

        val presentation = status.toPresentation(nowMs = 500_000L)

        assertEquals("Stress high", presentation.title)
        assertEquals("STR 84!", presentation.shortText)
        assertEquals("STR 84! · conf 86%", presentation.detailText)
    }

    @Test
    fun hrvUnavailableSuppressesComplicationHrvEvidenceEvenWhenValueIsFresh() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "recording": true,
              "pending_local_chunks": 0,
              "uploads_succeeded": 20,
              "heart_rate_available": true,
              "heart_rate_bpm": 96,
              "heart_rate_at_ms": 499000,
              "hrv_available": false,
              "hrv_rmssd_ms": 18,
              "hrv_at_ms": 499000,
              "stress_score": 84,
              "stress_level": "high",
              "stress_confidence": 0.86,
              "stress_displayable": true,
              "stress_short_text": "STR 84!",
              "stress_at_ms": 499000
            }
            """.trimIndent()
        )

        val presentation = status.toPresentation(nowMs = 500_000L)

        assertEquals("STR 84! · conf 86% · HR 96", presentation.detailText)
    }

    @Test
    fun statusParserDropsUnavailableHrvSampleFieldsEvenWhenBridgeStillHasOldRmssd() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "recording": true,
              "pending_local_chunks": 0,
              "hrv_available": false,
              "hrv_rmssd_ms": 44,
              "hrv_at_ms": 100000,
              "hrv_source": "sensor_type_heart_beat",
              "hrv_sample_quality": "accepted",
              "hrv_quality": 0.88,
              "hrv_window_ms": 45000,
              "hrv_window_start_ms": 55000,
              "hrv_window_end_ms": 100000,
              "hrv_mean_heart_rate_bpm": 76,
              "hrv_sdnn_ms": 22,
              "hrv_pnn50_pct": 12,
              "hrv_1m_avg_ms": 45,
              "hrv_5m_avg_ms": 46,
              "hrv_trend_ms_per_min": -1.5,
              "hrv_1m_samples": 2,
              "hrv_5m_samples": 3,
              "hrv_clean_rr_count": 34,
              "hrv_raw_rr_count": 36,
              "hrv_rejected_rr_count": 2,
              "hrv_low_confidence_rr_count": 1,
              "hrv_availability_at_ms": 101000,
              "hrv_availability_source": "sensor_type_heart_beat",
              "hrv_availability_reason": "sensor unavailable"
            }
            """.trimIndent()
        )

        assertFalse(status.hrvAvailable)
        assertNull(status.hrvRmssdMs)
        assertEquals(0L, status.hrvAtMs)
        assertNull(status.hrvSource)
        assertNull(status.hrvQuality)
        assertNull(status.hrvWindowMs)
        assertEquals(0L, status.hrvWindowStartMs)
        assertEquals(0L, status.hrvWindowEndMs)
        assertNull(status.hrvMeanHeartRateBpm)
        assertNull(status.hrvSdnnMs)
        assertNull(status.hrvPnn50Pct)
        assertNull(status.hrvAvg1mMs)
        assertNull(status.hrvAvg5mMs)
        assertNull(status.hrvTrendMsPerMin)
        assertEquals(0, status.hrvSamples1m)
        assertEquals(0, status.hrvSamples5m)
        assertEquals(0, status.hrvCleanRrCount)
        assertEquals(0, status.hrvRawRrCount)
        assertEquals(0, status.hrvRejectedRrCount)
        assertEquals(0, status.hrvLowConfidenceRrCount)
        assertEquals("sensor unavailable", status.hrvAvailabilityReason)
    }

    @Test
    fun malformedNumericBridgeFieldsAreTreatedAsMissingVitals() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "recording": true,
              "pending_local_chunks": 0,
              "uploads_succeeded": 20,
              "heart_rate_available": true,
              "heart_rate_bpm": "not-a-number",
              "heart_rate_at_ms": 499000,
              "heart_rate_baseline_bpm": "Infinity",
              "hrv_available": true,
              "hrv_source": "sensor_type_heart_beat",
              "hrv_rmssd_ms": "NaN",
              "hrv_at_ms": 499000,
              "hrv_baseline_rmssd_ms": "not-a-number",
              "stress_score": 84,
              "stress_level": "high",
              "stress_confidence": 0.86,
              "stress_displayable": true,
              "stress_short_text": "STR 84!",
              "stress_at_ms": 499000,
              "words_today": 8421
            }
            """.trimIndent()
        )

        val presentation = status.toPresentation(nowMs = 500_000L)

        assertEquals(null, status.heartRateBpm)
        assertEquals(null, status.heartRateBaselineBpm)
        assertEquals(0, status.heartRateBaselineSamples)
        assertEquals(null, status.hrvRmssdMs)
        assertEquals(null, status.hrvBaselineRmssdMs)
        assertEquals(0, status.hrvBaselineSamples)
        assertEquals("STR 84! · conf 86% · 8.4k words", presentation.detailText)
        assertEquals(listOf("STR 84!", "conf 86%"), presentation.evidence)
    }

    @Test
    fun impossibleBridgeVitalsArePreservedForPresentationDiagnostics() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "recording": true,
              "pending_local_chunks": 0,
              "uploads_succeeded": 20,
              "heart_rate_available": true,
              "heart_rate_bpm": 500,
              "heart_rate_at_ms": 499000,
              "heart_rate_baseline_bpm": 500,
              "heart_rate_1m_avg_bpm": 500,
              "heart_rate_rejected_bpm": 500,
              "hrv_available": true,
              "hrv_source": "sensor_type_heart_beat",
              "hrv_rmssd_ms": 400,
              "hrv_at_ms": 499000,
              "hrv_quality": 1.2,
              "hrv_baseline_rmssd_ms": 400,
              "hrv_rmssd_rejected_ms": 400,
              "hrv_rmssd_rejected_quality": 1.2,
              "stress_score": 84,
              "stress_level": "high",
              "stress_confidence": 0.86,
              "stress_displayable": true,
              "stress_short_text": "STR 84!",
              "stress_at_ms": 499000
            }
            """.trimIndent()
        )

        val presentation = status.toPresentation(nowMs = 500_000L)
        val heartRatePresentation = HeartRatePresentation.select(status, nowMs = 500_000L)
        val hrvPresentation = HrvPresentationCopy.select(status, nowMs = 500_000L)

        assertEquals(500.0, status.heartRateBpm!!, 0.001)
        assertEquals(499_000L, status.heartRateAtMs)
        assertEquals("HR invalid", heartRatePresentation.visibleText)
        assertEquals("HR invalid", heartRatePresentation.title)
        assertNull(heartRatePresentation.freshBpm)
        assertEquals(null, status.heartRateBaselineBpm)
        assertEquals(null, status.heartRateAvg1mBpm)
        assertEquals(500.0, status.heartRateRejectedBpm!!, 0.001)
        assertEquals(400.0, status.hrvRmssdMs!!, 0.001)
        assertEquals(499_000L, status.hrvAtMs)
        assertEquals("HRV invalid", hrvPresentation.line)
        assertNull(hrvPresentation.freshRmssdMs)
        assertEquals(null, status.hrvQuality)
        assertEquals(null, status.hrvBaselineRmssdMs)
        assertEquals(400.0, status.hrvRmssdRejectedMs!!, 0.001)
        assertEquals(null, status.hrvRmssdRejectedQuality)
        assertEquals("STR 84! · conf 86%", presentation.detailText)
        assertEquals(listOf("STR 84!", "conf 86%"), presentation.evidence)
    }

    @Test
    fun currentVitalsWithoutValidTimestampsAreTreatedAsMissingCurrentEvidence() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "recording": true,
              "pending_local_chunks": 0,
              "heart_rate_available": true,
              "heart_rate_bpm": 84,
              "heart_rate_at_ms": 499000.5,
              "hrv_available": true,
              "hrv_source": "sensor_type_heart_beat",
              "hrv_rmssd_ms": 42,
              "hrv_at_ms": -1,
              "hrv_quality": 0.90
            }
            """.trimIndent()
        )

        assertEquals(null, status.heartRateBpm)
        assertEquals(0L, status.heartRateAtMs)
        assertEquals(null, status.hrvRmssdMs)
        assertEquals(0L, status.hrvAtMs)
    }

    @Test
    fun malformedMovementAndActivityTimestampsDoNotCreateExerciseFace() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "recording": true,
              "pending_local_chunks": 0,
              "uploads_succeeded": 20,
              "heart_rate_available": true,
              "heart_rate_bpm": 116,
              "heart_rate_at_ms": 499000,
              "movement_active": true,
              "movement_at_ms": 499000.5,
              "activity_state": "USER_ACTIVITY_EXERCISE",
              "exercise_type": "BIKING",
              "activity_at_ms": 499000.5,
              "daily_metric_rejected_reason": "bad_timestamp",
              "daily_metric_rejected_at_ms": 499000.5,
              "user_activity_rejected_reason": "bad_timestamp",
              "user_activity_rejected_at_ms": -1
            }
            """.trimIndent()
        )
        val dynamicFace = DynamicFaceRules.select(status, nowMs = 500_000L)

        assertFalse(status.movementActive)
        assertEquals(0L, status.movementAtMs)
        assertNull(status.activityState)
        assertNull(status.exerciseType)
        assertEquals(0L, status.activityAtMs)
        assertEquals(0L, status.dailyMetricRejectedAtMs)
        assertEquals(0L, status.userActivityRejectedAtMs)
        assertFalse(HealthSignalFreshness.hasFreshMovementContext(status, nowMs = 500_000L))
        assertFalse(HealthSignalFreshness.hasFreshExerciseContext(status, nowMs = 500_000L))
        assertEquals("heart_rate_high", dynamicFace?.mode)
    }

    @Test
    fun malformedAvailabilityTimestampsDoNotCreateVisibleAvailabilityCopy() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "recording": true,
              "pending_local_chunks": 0,
              "heart_rate_available": false,
              "heart_rate_availability_source": "permission",
              "heart_rate_availability_reason": "READ_HEART_RATE missing",
              "heart_rate_availability_at_ms": 499000.5,
              "passive_heart_rate_available": false,
              "passive_heart_rate_availability_source": "health_services_passive",
              "passive_heart_rate_availability_reason": "UNAVAILABLE_DEVICE_OFF_BODY",
              "passive_heart_rate_availability_at_ms": -1,
              "hrv_available": false,
              "hrv_availability_source": "sensor_type_heart_beat",
              "hrv_availability_reason": "waiting for beat events",
              "hrv_availability_at_ms": 499000.5,
              "daily_metrics_available": false,
              "daily_metrics_availability_source": "health_services_passive",
              "daily_metrics_availability_reason": "ACTIVITY_RECOGNITION missing",
              "daily_metrics_availability_at_ms": 499000.5,
              "passive_activity_available": false,
              "passive_activity_availability_source": "health_services_passive",
              "passive_activity_availability_reason": "registration failed",
              "passive_activity_availability_at_ms": -1
            }
            """.trimIndent()
        )

        assertEquals(0L, status.heartRateAvailabilityAtMs)
        assertEquals(0L, status.passiveHeartRateAvailabilityAtMs)
        assertEquals(0L, status.hrvAvailabilityAtMs)
        assertEquals(0L, status.dailyMetricsAvailabilityAtMs)
        assertEquals(0L, status.passiveActivityAvailabilityAtMs)
        assertEquals("HR unavailable", HeartRatePresentation.select(status, nowMs = 500_000L).title)
        assertEquals(
            emptyList<String>(),
            HealthSignalFreshness.stressSignal(HealthEvidenceEventFields.latestFrom(status), nowMs = 500_000L)
        )
    }

    @Test
    fun rawBeatCapabilityExplainsUnavailableHrvWithoutCurrentReason() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "recording": true,
              "pending_local_chunks": 0,
              "hrv_available": false,
              "raw_heart_beat_sensor_available": true,
              "raw_heart_beat_sensor_name": "Pixel raw beat"
            }
            """.trimIndent()
        )

        val hrvPresentation = HrvPresentationCopy.select(status, nowMs = 500_000L)

        assertEquals("HRV waiting beats", hrvPresentation.line)
        assertEquals("waiting", hrvPresentation.state)
        assertEquals("waiting_for_beat_events", hrvPresentation.reason)
        assertNull(hrvPresentation.freshRmssdMs)
    }

    @Test
    fun malformedRejectedTimestampsDoNotCreateVisibleRejectedCopy() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "recording": true,
              "pending_local_chunks": 0,
              "heart_rate_available": false,
              "heart_rate_rejected_reason": "non_finite_value",
              "heart_rate_rejected_bpm": 158,
              "heart_rate_rejected_at_ms": 499000.5,
              "heart_rate_rejected_sample_at_ms": -1,
              "heart_rate_rejected_previous_at_ms": 498000.5,
              "heart_rate_rejected_elapsed_ms": 500.5,
              "hrv_available": false,
              "hrv_rmssd_rejected_reason": "low_quality",
              "hrv_rmssd_rejected_ms": 33,
              "hrv_rmssd_rejected_at_ms": 499000.5,
              "hrv_rmssd_rejected_sample_at_ms": -1,
              "hrv_rmssd_rejected_window_start_ms": 490000.5,
              "hrv_rmssd_rejected_window_end_ms": 499000.5,
              "hrv_rmssd_rejected_reference_heart_rate_at_ms": 498000.5,
              "hrv_rmssd_rejected_previous_at_ms": 497000.5
            }
            """.trimIndent()
        )

        assertEquals(0L, status.heartRateRejectedAtMs)
        assertEquals(0L, status.heartRateRejectedSampleAtMs)
        assertEquals(0L, status.heartRateRejectedPreviousAtMs)
        assertNull(status.heartRateRejectedElapsedMs)
        assertEquals(0L, status.hrvRmssdRejectedAtMs)
        assertEquals(0L, status.hrvRmssdRejectedSampleAtMs)
        assertEquals(0L, status.hrvRmssdRejectedWindowStartMs)
        assertEquals(0L, status.hrvRmssdRejectedWindowEndMs)
        assertEquals(0L, status.hrvRmssdRejectedReferenceHeartRateAtMs)
        assertEquals(0L, status.hrvRmssdRejectedPreviousAtMs)
        assertEquals("HR unavailable", HeartRatePresentation.select(status, nowMs = 500_000L).title)
        assertNull(HrvPresentationCopy.rejectedLine(status, nowMs = 500_000L))
    }

    @Test
    fun malformedStressScoreAndConfidenceDoNotCreateDisplayableStress() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "recording": true,
              "pending_local_chunks": 0,
              "uploads_succeeded": 20,
              "stress_score": "not-a-number",
              "stress_level": "high",
              "stress_confidence": "NaN",
              "stress_displayable": true,
              "stress_short_text": "STR 84!",
              "stress_at_ms": 499000,
              "words_today": 8421
            }
            """.trimIndent()
        )

        val presentation = status.toPresentation(nowMs = 500_000L)

        assertEquals(null, status.stressScore)
        assertEquals(0.0, status.stressConfidence, 0.001)
        assertFalse(status.hasFreshStressInsight(nowMs = 500_000L))
        assertEquals("Words today", presentation.title)
        assertEquals("8.4k", presentation.shortText)
    }

    @Test
    fun malformedStressTimestampDoesNotCreateDisplayableStress() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "recording": true,
              "pending_local_chunks": 0,
              "uploads_succeeded": 20,
              "stress_score": 84,
              "stress_level": "high",
              "stress_confidence": 0.86,
              "stress_displayable": true,
              "stress_short_text": "STR 84!",
              "stress_at_ms": 499000.5,
              "stress_calculated_at_ms": 500000.5,
              "words_today": 8421
            }
            """.trimIndent()
        )
        val decision = StressDisplayPolicy.displayDecision(status, nowMs = 500_000L)
        val presentation = status.toPresentation(nowMs = 500_000L)

        assertEquals(84, status.stressScore)
        assertEquals(0L, status.stressAtMs)
        assertEquals(0L, status.stressCalculatedAtMs)
        assertFalse(status.hasFreshStressInsight(nowMs = 500_000L))
        assertFalse(decision.displayable)
        assertEquals("missing_timestamp", decision.displayState)
        assertEquals(listOf("timestamp_missing"), decision.displayBlockers)
        assertEquals("Words today", presentation.title)
        assertEquals("8.4k", presentation.shortText)
    }

    @Test
    fun hrOnlyStressInsightLabelsComplicationEvidenceSource() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "recording": true,
              "pending_local_chunks": 0,
              "uploads_succeeded": 20,
              "heart_rate_available": true,
              "heart_rate_bpm": 104,
              "heart_rate_at_ms": 499000,
              "hrv_available": false,
              "stress_score": 78,
              "stress_level": "high",
              "stress_confidence": 0.58,
              "stress_displayable": true,
              "stress_short_text": "STR 78!",
              "stress_at_ms": 499000,
              "stress_hr_only_fallback": true,
              "stress_drivers": [
                "hr_above_baseline_34bpm",
                "hr_1m_avg_101bpm",
                "hrv_unavailable"
              ]
            }
            """.trimIndent()
        )

        val presentation = status.toPresentation(nowMs = 500_000L)

        assertEquals("HR stress", presentation.title)
        assertEquals("STR 78!", presentation.shortText)
        assertEquals("STR 78! · conf 58% · HR 104 · HR-only", presentation.detailText)
        assertEquals(78f, presentation.rangeValue, 0.01f)
        assertTrue(presentation.warning)
        assertEquals(listOf("STR 78!", "conf 58%", "HR 104", "HR-only"), presentation.evidence)
    }

    @Test
    fun hrvOnlyStressInsightLabelsComplicationEvidenceSource() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "recording": true,
              "pending_local_chunks": 0,
              "uploads_succeeded": 20,
              "hrv_available": true,
              "hrv_source": "sensor_type_heart_beat",
              "hrv_rmssd_ms": 18,
              "hrv_at_ms": 499000,
              "hrv_quality": 0.92,
              "hrv_baseline_rmssd_ms": 54,
              "hrv_baseline_samples": 8,
              "hrv_5m_avg_ms": 24,
              "hrv_trend_ms_per_min": -4.2,
              "hrv_5m_samples": 6,
              "stress_score": 86,
              "stress_level": "high",
              "stress_confidence": 0.58,
              "stress_displayable": true,
              "stress_short_text": "STR 86!",
              "stress_at_ms": 499000,
              "stress_hrv_only_fallback": true,
              "stress_drivers": [
                "hrv_below_baseline_67pct",
                "hrv_5m_avg_24ms",
                "hrv_only_mature_sustained_signal",
                "hr_unavailable"
              ]
            }
            """.trimIndent()
        )

        val presentation = status.toPresentation(nowMs = 500_000L)

        assertEquals("stress_hrv_only", presentation.mode)
        assertEquals("HRV stress", presentation.title)
        assertEquals("STR 86!", presentation.shortText)
        assertEquals(
            "STR 86! · conf 58% · HRV 18 (-66%) · HRV q 92% · HRV 5m 24 · HRV -4/min · HRV-only",
            presentation.detailText
        )
        assertEquals(86f, presentation.rangeValue, 0.01f)
        assertTrue(presentation.warning)
        assertEquals(
            listOf("STR 86!", "conf 58%", "HRV 18 (-66%)", "HRV q 92%", "HRV 5m 24", "HRV -4/min", "HRV-only"),
            presentation.evidence
        )
    }

    @Test
    fun stressComplicationEvidenceIncludesRollingHrAndHrvContext() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            uploadFields = StatusUploadFields(
                uploadsSucceeded = 20
            ),
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 104.0,
                heartRateAtMs = 499_000L,
                heartRateAvg1mBpm = 101.0,
                heartRateTrendBpmPerMin = 4.4,
                heartRateSamples1m = 3,
                heartRateSamples5m = 8
            ),
            hrvFields = StatusHrvFields(
                hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
                hrvRmssdMs = 24.0,
                hrvAtMs = 499_000L,
                hrvQuality = 0.90,
                hrvAvg5mMs = 31.0,
                hrvTrendMsPerMin = -3.6,
                hrvSamples5m = 6
            ),
            stressFields = StatusStressFields(
                stressScore = 82,
                stressLevel = "high",
                stressConfidence = 0.74,
                stressDisplayable = true,
                stressShortText = "STR 82!",
                stressAtMs = 499_000L
            )
        )

        val presentation = status.toPresentation(nowMs = 500_000L)

        assertEquals("Stress high", presentation.title)
        assertEquals(
            listOf("STR 82!", "conf 74%", "HR 104", "HR 1m 101", "HR +4/min", "HRV 24 (-22% vs 5m)", "HRV q 90%", "HRV 5m 31", "HRV -3/min"),
            presentation.evidence
        )
        assertEquals(
            "STR 82! · conf 74% · HR 104 · HR 1m 101 · HR +4/min · HRV 24 (-22% vs 5m) · HRV q 90% · HRV 5m 31 · HRV -3/min",
            presentation.detailText
        )
        assertTrue(presentation.warning)
    }

    @Test
    fun missingAvailabilityFlagsSuppressComplicationVitalEvidence() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "recording": true,
              "pending_local_chunks": 0,
              "uploads_succeeded": 20,
              "heart_rate_bpm": 96,
              "heart_rate_at_ms": 499000,
              "hrv_rmssd_ms": 18,
              "hrv_at_ms": 499000,
              "stress_score": 84,
              "stress_level": "high",
              "stress_confidence": 0.86,
              "stress_displayable": true,
              "stress_short_text": "STR 84!",
              "stress_at_ms": 499000
            }
            """.trimIndent()
        )

        val presentation = status.toPresentation(nowMs = 500_000L)

        assertFalse(status.heartRateAvailable)
        assertFalse(status.hrvAvailable)
        assertEquals("STR 84! · conf 86%", presentation.detailText)
    }

    @Test
    fun parsesStressModelAuditFields() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "recording": true,
              "pending_local_chunks": 0,
              "stress_score": 84,
              "stress_level": "high",
              "stress_confidence": 0.86,
              "stress_displayable": true,
              "stress_short_text": "STR 84!",
              "stress_at_ms": 499000,
              "stress_model_version": "${HealthMetricsMath.STRESS_MODEL_VERSION}",
              "stress_heart_rate_score": 72.5,
              "stress_hrv_score": 91.25,
              "stress_heart_rate_weight": 0.4,
              "stress_hrv_weight": 0.54,
              "stress_heart_rate_baseline_maturity": 1.0,
              "stress_hrv_baseline_maturity": 1.0,
              "stress_hrv_quality_weight": 0.9,
              "stress_hrv_diagnostic_adjustment": 10.0,
              "stress_hr_only_fallback": true,
              "stress_hrv_only_fallback": false
            }
            """.trimIndent()
        )

        assertEquals(HealthMetricsMath.STRESS_MODEL_VERSION, status.stressModelVersion)
        assertEquals(72.5, status.stressHeartRateScore!!, 0.001)
        assertEquals(91.25, status.stressHrvScore!!, 0.001)
        assertEquals(0.4, status.stressHeartRateWeight!!, 0.001)
        assertEquals(0.54, status.stressHrvWeight!!, 0.001)
        assertEquals(1.0, status.stressHeartRateBaselineMaturity!!, 0.001)
        assertEquals(1.0, status.stressHrvBaselineMaturity!!, 0.001)
        assertEquals(0.9, status.stressHrvQualityWeight!!, 0.001)
        assertEquals(10.0, status.stressHrvDiagnosticAdjustment!!, 0.001)
        assertTrue(status.stressHrOnlyFallback)
        assertFalse(status.stressHrvOnlyFallback)
    }

    @Test
    fun heartRateUnavailableSuppressesComplicationHrEvidenceEvenWhenValueIsFresh() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "recording": true,
              "pending_local_chunks": 0,
              "uploads_succeeded": 20,
              "heart_rate_available": false,
              "heart_rate_bpm": 96,
              "heart_rate_at_ms": 499000,
              "stress_score": 84,
              "stress_level": "high",
              "stress_confidence": 0.86,
              "stress_displayable": true,
              "stress_short_text": "STR 84!",
              "stress_at_ms": 499000
            }
            """.trimIndent()
        )

        val presentation = status.toPresentation(nowMs = 500_000L)

        assertFalse(status.heartRateAvailable)
        assertEquals("STR 84! · conf 86%", presentation.detailText)
    }

    @Test
    fun uploadWarningsStayAuditOnlyAndDoNotOverrideStressInsight() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = RecorderBatteryLifePolicy.RECORDING_UPLOAD_VISIBLE_WARNING_PENDING_CHUNKS,
            uploadFields = StatusUploadFields(
                uploadsSucceeded = 20
            ),
            heartRateFields = StatusHeartRateFields(
                heartRateBpm = 96.0
            ),
            stressFields = StatusStressFields(
                stressScore = 84,
                stressLevel = "high",
                stressConfidence = 0.86,
                stressDisplayable = true,
                stressShortText = "STR 84!",
                stressAtMs = 99_000L
            )
        )

        val presentation = status.toPresentation(nowMs = 100_000L)
        assertEquals("stress", presentation.mode)
        assertEquals("STR 84!", presentation.shortText)
        assertEquals(84f, presentation.rangeValue, 0.01f)
        assertTrue(presentation.auditEvidence.contains("recording_upload_warning=true"))
    }

    @Test
    fun lowConfidenceStressDoesNotDisplaceRecordingState() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            uploadFields = StatusUploadFields(
                uploadsSucceeded = 2
            ),
            stressFields = StatusStressFields(
                stressScore = 61,
                stressLevel = "elevated",
                stressConfidence = 0.2,
                stressShortText = "STR 61",
                stressAtMs = 99_000L
            )
        )

        assertFalse(status.hasFreshStressInsight(nowMs = 100_000L))
        assertEquals("OK", status.toPresentation(nowMs = 100_000L).shortText)
    }

    @Test
    fun mediumConfidenceHrOnlyStressDoesNotDisplaceRecordingState() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            uploadFields = StatusUploadFields(
                uploadsSucceeded = 2
            ),
            appFields = StatusAppFields(
                wordsToday = 8421
            ),
            heartRateFields = StatusHeartRateFields(
                heartRateBpm = 118.0,
                heartRateAtMs = 99_000L
            ),
            stressFields = StatusStressFields(
                stressScore = 78,
                stressLevel = "high",
                stressConfidence = 0.45,
                stressShortText = "STR 78!",
                stressAtMs = 99_000L
            )
        )

        assertFalse(status.hasFreshStressInsight(nowMs = 100_000L))
        val presentation = status.toPresentation(nowMs = 100_000L)
        assertEquals("Words today", presentation.title)
        assertEquals("8.4k", presentation.shortText)
        assertEquals("8.4k words", presentation.detailText)
    }

    @Test
    fun freshSuppressedHrvTakesComplicationSpaceWhenStressIsNotDisplayable() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            uploadFields = StatusUploadFields(
                uploadsSucceeded = 2
            ),
            appFields = StatusAppFields(
                wordsToday = 8421
            ),
            hrvFields = StatusHrvFields(
                hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
                hrvRmssdMs = 16.0,
                hrvAtMs = 99_000L,
                hrvQuality = 0.82,
                hrvWindowMs = 45_200.0,
                hrvBaselineRmssdMs = 50.0,
                hrvBaselineSamples = 8
            ),
            stressFields = StatusStressFields(
                stressScore = 61,
                stressLevel = "elevated",
                stressConfidence = 0.42,
                stressShortText = "STR 61",
                stressAtMs = 99_000L
            )
        )

        assertFalse(status.hasFreshStressInsight(nowMs = 100_000L))
        val presentation = status.toPresentation(nowMs = 100_000L)
        assertEquals("HRV very low", presentation.title)
        assertEquals("HRV 16!", presentation.shortText)
        assertEquals("HRV 16 · -68% base · q 82% · 45s RR · 8.4k words", presentation.detailText)
        assertEquals(84f, presentation.rangeValue, 0.01f)
        assertTrue(presentation.warning)
    }

    @Test
    fun matureHrvBaselineDropNeedsRollingConfirmationForComplicationSpace() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            uploadFields = StatusUploadFields(
                uploadsSucceeded = 2
            ),
            appFields = StatusAppFields(
                wordsToday = 8421
            ),
            hrvFields = StatusHrvFields(
                hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
                hrvRmssdMs = 28.0,
                hrvAtMs = 99_000L,
                hrvQuality = 0.82,
                hrvBaselineRmssdMs = 60.0,
                hrvBaselineSamples = 8
            )
        )

        val presentation = status.toPresentation(nowMs = 100_000L)

        assertEquals("Words today", presentation.title)
        assertEquals("8.4k", presentation.shortText)
    }

    @Test
    fun lowQualityHrvDoesNotTakeComplicationSpace() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            uploadFields = StatusUploadFields(
                uploadsSucceeded = 2
            ),
            appFields = StatusAppFields(
                wordsToday = 8421
            ),
            hrvFields = StatusHrvFields(
                hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
                hrvRmssdMs = 12.0,
                hrvAtMs = 99_000L,
                hrvQuality = 0.20,
                hrvBaselineRmssdMs = 50.0,
                hrvBaselineSamples = 8
            )
        )

        val presentation = status.toPresentation(nowMs = 100_000L)

        assertEquals("Words today", presentation.title)
        assertEquals("8.4k", presentation.shortText)
        assertEquals("8.4k words", presentation.detailText)
    }

    @Test
    fun missingQualityHrvDoesNotTakeComplicationSpace() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            uploadFields = StatusUploadFields(
                uploadsSucceeded = 2
            ),
            appFields = StatusAppFields(
                wordsToday = 8421
            ),
            hrvFields = StatusHrvFields(
                hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
                hrvRmssdMs = 12.0,
                hrvAtMs = 99_000L,
                hrvQuality = null,
                hrvBaselineRmssdMs = 50.0,
                hrvBaselineSamples = 8
            )
        )

        val presentation = status.toPresentation(nowMs = 100_000L)

        assertEquals("Words today", presentation.title)
        assertEquals("8.4k", presentation.shortText)
        assertEquals("8.4k words", presentation.detailText)
    }

    @Test
    fun freshHighHeartRateTakesComplicationSpaceWhenStressIsNotDisplayable() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            uploadFields = StatusUploadFields(
                uploadsSucceeded = 2
            ),
            appFields = StatusAppFields(
                wordsToday = 8421
            ),
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 116.0,
                heartRateAtMs = 99_000L,
                heartRateBaselineBpm = 72.0,
                heartRateAvg1mBpm = 112.0,
                heartRateTrendBpmPerMin = 4.4,
                heartRateSamples1m = 3,
                heartRateSamples5m = 8
            ),
            stressFields = StatusStressFields(
                stressScore = 61,
                stressLevel = "elevated",
                stressConfidence = 0.42,
                stressShortText = "STR 61",
                stressAtMs = 99_000L
            )
        )

        assertFalse(status.hasFreshStressInsight(nowMs = 100_000L))
        val presentation = status.toPresentation(nowMs = 100_000L)
        assertEquals("HR high", presentation.title)
        assertEquals("HR 116!", presentation.shortText)
        assertEquals("HR 116 · +44 base · 1m 112 · +4/min · 8.4k words", presentation.detailText)
        assertEquals(89f, presentation.rangeValue, 0.01f)
        assertTrue(presentation.warning)
    }

    @Test
    fun bikingHeartRateTakesComplicationSpaceInsteadOfStressOrHrv() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            uploadFields = StatusUploadFields(
                uploadsSucceeded = 20
            ),
            appFields = StatusAppFields(
                wordsToday = 8421
            ),
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 118.0,
                heartRateAtMs = 99_000L
            ),
            hrvFields = StatusHrvFields(
                hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
                hrvRmssdMs = 16.0,
                hrvAtMs = 99_000L,
                hrvQuality = 0.82,
                hrvBaselineRmssdMs = 50.0,
                hrvBaselineSamples = 8
            ),
            movementFields = StatusMovementFields(
                exerciseType = "BIKING",
                activityAtMs = 98_000L
            ),
            stressFields = StatusStressFields(
                stressScore = 84,
                stressLevel = "high",
                stressConfidence = 0.86,
                stressShortText = "STR 84!",
                stressAtMs = 99_000L
            )
        )

        val presentation = status.toPresentation(nowMs = 100_000L)
        assertEquals("Below Z2", presentation.title)
        assertEquals("Z1 118", presentation.shortText)
        assertEquals(
            "Biking · HR 118 · Zone 1 · Target Z2 120-140 · Move up to Z2 · 8.4k words",
            presentation.detailText
        )
        assertEquals(31.11f, presentation.rangeValue, 0.01f)
        assertFalse(presentation.warning)
    }

    @Test
    fun staleHighHeartRateDoesNotTakeComplicationSpace() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            uploadFields = StatusUploadFields(
                uploadsSucceeded = 2
            ),
            appFields = StatusAppFields(
                wordsToday = 8421
            ),
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 116.0,
                heartRateAtMs = 1_000L
            )
        )

        val presentation = status.toPresentation(nowMs = 500_000L)
        assertEquals("Words today", presentation.title)
        assertEquals("8.4k", presentation.shortText)
        assertEquals("8.4k words", presentation.detailText)
    }

    @Test
    fun staleStressDoesNotDisplaceRecordingState() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            uploadFields = StatusUploadFields(
                uploadsSucceeded = 2
            ),
            appFields = StatusAppFields(
                wordsToday = 8421
            ),
            stressFields = StatusStressFields(
                stressScore = 84,
                stressLevel = "high",
                stressConfidence = 0.86,
                stressShortText = "STR 84!",
                stressAtMs = 1_000L
            )
        )

        assertFalse(status.hasFreshStressInsight(nowMs = 500_000L))
        val presentation = status.toPresentation(nowMs = 500_000L)
        assertEquals("Words today", presentation.title)
        assertEquals("8.4k", presentation.shortText)
        assertEquals("8.4k words", presentation.detailText)
    }

    @Test
    fun futureStressTimestampDoesNotDisplaceRecordingState() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            uploadFields = StatusUploadFields(
                uploadsSucceeded = 2
            ),
            stressFields = StatusStressFields(
                stressScore = 84,
                stressLevel = "high",
                stressConfidence = 0.86,
                stressShortText = "STR 84!",
                stressAtMs = 600_000L
            )
        )

        assertFalse(status.hasFreshStressInsight(nowMs = 500_000L))
        assertEquals("OK", status.toPresentation(nowMs = 500_000L).shortText)
    }

    @Test
    fun presentationAuditKeepsHeartRateSourceMissingWithoutChangingVisibleEvidence() {
        val presentation = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            uploadFields = StatusUploadFields(
                uploadsSucceeded = 2
            ),
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 116.0,
                heartRateAtMs = 99_000L
            )
        ).toPresentation(nowMs = 100_000L)

        assertEquals("heart_rate_high", presentation.mode)
        assertFalse(presentation.evidence.contains("HR source missing"))
        assertTrue(presentation.auditEvidence.contains("HR source missing"))
    }

    @Test
    fun compactNumberKeepsComplicationTextShort() {
        assertEquals("999", ClawHarkStatus.compactNumber(999))
        assertEquals("1.0k", ClawHarkStatus.compactNumber(1000))
        assertEquals("12.3k", ClawHarkStatus.compactNumber(12345))
        assertEquals("1.2m", ClawHarkStatus.compactNumber(1234567))
    }
}
