package ai.etti.clawhark

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SurgicalReliabilityRepairContractTest {
    @Test
    fun aacPublishingIsTransactionalAndRoutineUploadExcludesRecoveryWav() {
        val source = File("src/main/java/ai/etti/clawhark/RecordingService.kt").readText()
        val recovery = source.substringAfter("private fun recoverInterruptedAudioArtifacts()")
            .substringBefore("private fun queueRecordingFileForUpload(")
        val recordings = source.substringAfter("fun getRecordings(includeRawRecovery: Boolean = false)")
            .substringBefore("fun getStorageUsed()")

        assertTrue(source.contains("private fun getEncodingDir()"))
        assertTrue(source.contains(".m4a.encoding"))
        assertTrue(source.contains("isValidAacContainer"))
        assertTrue(source.contains("StandardCopyOption.ATOMIC_MOVE"))
        assertTrue(recovery.contains("promoteEncodedFile"))
        assertTrue(recovery.contains("scheduleInterruptedAudioRecovery"))
        assertTrue(recovery.contains("RecoveryEncodingPolicy.STARTUP_DELAY_MS"))
        assertTrue(recovery.contains("RecoveryEncodingPolicy.canEncode"))
        assertTrue(source.contains("aac_encode_deferred_unplugged"))
        assertTrue(source.contains("private fun canContinueAacEncoding"))
        assertTrue(source.contains("RecoveryEncodingPolicy.canContinue("))
        assertTrue(source.contains("charging_or_bounded_overdue_recovery"))
        assertTrue(source.contains("KEY_LAST_BATTERY_RECOVERY_ENCODE_ATTEMPT_MS"))
        assertFalse(
            recovery.substringBefore("private fun scheduleInterruptedAudioRecovery")
                .contains("queueDurablePcmChunkForEncoding")
        )
        assertTrue(recordings.contains("it.extension.equals(\"m4a\""))
        assertTrue(recordings.contains("includeRawRecovery && it.extension.equals(\"wav\""))
    }

    @Test
    fun complicationsNeverLaunchBackgroundMicrophoneService() {
        val sources = listOf(
            "RecordingComplicationService.kt",
            "HeartRateComplicationService.kt",
            "StressComplicationService.kt",
            "AgentWatchFaceService.kt"
        ).map { name -> File("src/main/java/ai/etti/clawhark/$name").readText() }

        sources.forEach { source ->
            assertFalse(source.contains("startForegroundService"))
            assertFalse(source.contains("RecorderRecoveryState"))
        }
    }

    @Test
    fun microphoneRecoveryIsLocalAggressiveAndGenerationBound() {
        val source = File("src/main/java/ai/etti/clawhark/RecordingService.kt").readText()
        val duplicateRecoveryBranch = source.substringAfter("if (audioReadRestartInFlight) {")
            .substringBefore("val delayMs =")
        val verifiedRecovery = source.substringAfter("private fun verifyMicRearmResult(reason: String)")
            .substringBefore("private fun isOwnMicSilencedBySystem")

        assertFalse(duplicateRecoveryBranch.contains("isRecording = false"))
        assertTrue(source.contains("MicAutoRecoveryPolicy.delayMs(micAutoRecoveryFailures)"))
        assertTrue(source.contains("requestAudioRecordRestart(\"automatic-retry:${'$'}reason\")"))
        assertTrue(source.contains("sessionGeneration == recordingSessionGeneration"))
        assertTrue(source.contains("ROUTINE_MAINTENANCE_INTERVAL_MS"))
        assertFalse(source.contains("requestForegroundMicRearmActivity"))
        assertTrue(verifiedRecovery.contains("writeBridgeStatus(\"mic-active\")"))
        assertTrue(
            verifiedRecovery.contains(
                "requestComplicationRefresh(listOf(RecordingComplicationService::class.java))"
            )
        )
    }

    @Test
    fun diagnosticLoggerUsesImmutableChainedSegmentsAndProtectedLedger() {
        val source = File("src/main/java/ai/etti/clawhark/AppLog.kt").readText()

        assertTrue(source.contains("MAX_SEGMENT_BYTES = 2 * 1024 * 1024L"))
        assertTrue(source.contains("MAX_SEGMENT_AGE_MS = 6 * 60 * 60 * 1000L"))
        assertTrue(source.contains("FLUSH_INTERVAL_MS = 30 * 1000L"))
        assertTrue(source.contains("LOCAL_SPOOL_MAX_BYTES = 64 * 1024 * 1024L"))
        assertTrue(source.contains("LEDGER_RETENTION_MS = 30L * 24 * 60 * 60 * 1000L"))
        assertTrue(source.contains("previous_segment_sha256"))
        assertTrue(source.contains("content_sha256"))
        assertTrue(source.contains("segment_evicted_for_quota"))
        assertTrue(source.contains("segment_crash_recovered"))
        assertTrue(source.contains("segment_upload_verified"))
        assertTrue(source.contains("GZIPOutputStream"))
    }

    @Test
    fun driveTransfersHaveDedupDeadlinesVerificationAndCompactPaths() {
        val source = File("src/main/java/ai/etti/clawhark/DriveUploader.kt").readText()

        assertTrue(source.contains("DRIVE_UPLOAD_MAX_WALL_CLOCK_MS = 10L * 60 * 1000L"))
        assertTrue(source.contains("DRIVE_UPLOAD_NO_PROGRESS_MS = 120L * 1000L"))
        assertTrue(source.contains("findExistingVerifiedUpload"))
        assertTrue(source.contains("clawhark_remote_path_sha256"))
        assertTrue(source.contains("clawhark_sha256"))
        assertTrue(source.contains("agent_face_payload_quarantined_unchanged"))
        assertTrue(source.contains("KEY_REJECTED_FINGERPRINT"))
        assertTrue(source.contains("KEY_REJECTED_FINGERPRINTS"))
        assertTrue(source.contains("MAX_QUARANTINED_AGENT_FACE_CANDIDATES"))
        assertTrue(source.contains("putStringSet(KEY_REJECTED_FINGERPRINTS"))
        assertTrue(source.split("DriveUploadDeadline(conn).use").size - 1 >= 2)
        assertTrue(source.split("deadline.markProgress()").size - 1 >= 2)
    }

    @Test
    fun watchdogOutageIsLatchedAndNotifiedOnlyOnceUntilRecovery() {
        val recovery = File("src/main/java/ai/etti/clawhark/RecorderRecoveryState.kt").readText()
        val boot = File("src/main/java/ai/etti/clawhark/BootReceiver.kt").readText()

        assertTrue(recovery.contains("KEY_NOTIFICATION_POSTED"))
        assertTrue(recovery.contains("if (alreadyPending)"))
        assertTrue(recovery.contains("return"))
        assertTrue(recovery.contains("MicRearmActivity"))
        assertTrue(recovery.contains("fun clear("))
        assertTrue(boot.contains("isBridgeHealthy"))
        assertTrue(boot.contains("isRecordingServiceRunning"))
        assertTrue(boot.contains("ignoring stale bridge heartbeat"))
        assertTrue(boot.contains("recovery.pending"))
        assertTrue(boot.contains("markPending"))
    }

    @Test
    fun adaptivePolicyAndBackoffArePersistedAcrossProcessRestarts() {
        val source = File("src/main/java/ai/etti/clawhark/NetworkUploadPolicy.kt").readText()

        assertTrue(source.contains("SharedPreferences"))
        assertTrue(source.contains("BASE_DELAY_MS = 5L * 60 * 1000L"))
        assertTrue(source.contains("MAX_DELAY_MS = 6L * 60 * 60 * 1000L"))
        assertTrue(source.contains("METERED_WINDOW_MAX_BYTES = 8L * 1024 * 1024"))
        assertTrue(source.contains("PRESSURE_BATTERY_MIN_PERCENT = 30"))
        assertTrue(source.contains("METERED_FALLBACK_AGE_MS = 24L * 60 * 60 * 1000L"))
        assertTrue(source.contains("KEY_NETWORK_SIGNATURE"))
    }

    @Test
    fun runtimeMaintenanceAvoidsFalseRecoveryAndDuplicateDriveDeferrals() {
        val source = File("src/main/java/ai/etti/clawhark/RecordingService.kt").readText()
        val healthRecovery = source.substringAfter("private fun maybeRefreshHealthTrackersForRuntime")
            .substringBefore("private fun requestAudioRecordRestartFromRecordLoop")
        val agentFaceSync = source.substringAfter("private fun syncAgentFaceFromDrive")
            .substringBefore("private fun uploadPendingRecordings")

        assertTrue(healthRecovery.contains("samsungHeartRateContinuousEnabled = adaptivePlan.keepSamsungHrvEnabled"))
        assertTrue(healthRecovery.contains("lastUnexpectedStatus = \"None\""))
        assertTrue(agentFaceSync.contains("if (!force) lastAgentFaceSyncMs = now"))
        assertTrue(source.contains("battery_adaptive_drain_actionable"))
        assertTrue(source.contains("audio_vad_sample_stride_frames"))
    }
}
