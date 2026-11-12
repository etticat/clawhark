package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveTransferAttributionTest {
    @Test
    fun recordingUploadSessionAggregatesBytesAndBatteryDrain() {
        val tracker = DriveTransferAttributionTracker()
        tracker.beginSession(
            operation = "recording_upload",
            reason = "trickle_budgeted+normal+mic_never_disabled",
            nowMs = 1_000L,
            batterySample = DriveTransferBatterySample(
                level = 80,
                charging = false,
                drainPercentPerHour = 4.6
            )
        )

        tracker.recordEvidence(
            evidence = uploadEvidence(
                bytes = 2_000L,
                success = true,
                verified = true,
                atMs = 2_000L
            ),
            nowMs = 2_000L,
            batterySample = DriveTransferBatterySample(level = 80, charging = false, drainPercentPerHour = 4.8)
        )
        tracker.recordEvidence(
            evidence = uploadEvidence(
                bytes = 1_000L,
                success = false,
                verified = false,
                atMs = 3_000L
            ),
            nowMs = 3_000L,
            batterySample = DriveTransferBatterySample(level = 80, charging = false, drainPercentPerHour = 5.0)
        )

        val snapshot = tracker.finishSession(
            nowMs = 61_000L,
            batterySample = DriveTransferBatterySample(level = 79, charging = false, drainPercentPerHour = 6.1)
        )

        assertEquals("recording_upload:1000", snapshot.sessionId)
        assertEquals("recording_upload", snapshot.sessionOperation)
        assertEquals("trickle_budgeted+normal+mic_never_disabled", snapshot.sessionReason)
        assertFalse(snapshot.sessionActive)
        assertEquals(60_000L, snapshot.sessionDurationMs)
        assertEquals(2, snapshot.sessionFileCount)
        assertEquals(1, snapshot.sessionSuccessCount)
        assertEquals(1, snapshot.sessionFailureCount)
        assertEquals(1, snapshot.sessionVerifiedCount)
        assertEquals(3_000L, snapshot.sessionBytes)
        assertEquals(3_000L, snapshot.sessionUploadedBytes)
        assertEquals(0L, snapshot.sessionDownloadedBytes)
        assertEquals(2_000L, snapshot.sessionSucceededBytes)
        assertEquals(1_000L, snapshot.sessionFailedBytes)
        assertEquals(50.0, snapshot.sessionAverageBytesPerSecond!!, 0.001)
        assertEquals(80, snapshot.sessionBatteryStartLevel)
        assertEquals(79, snapshot.sessionBatteryEndLevel)
        assertEquals(1, snapshot.sessionBatteryDeltaPercent)
        assertEquals(60.0, snapshot.sessionBatteryDrainPercentPerHour!!, 0.001)
        assertEquals(4.6, snapshot.sessionBatteryStartDrainPercentPerHour!!, 0.001)
        assertEquals(6.1, snapshot.sessionBatteryLatestDrainPercentPerHour!!, 0.001)
        assertEquals("upload", snapshot.lastDirection)
        assertEquals("AudioChunk", snapshot.lastKind)
        assertFalse(snapshot.lastSuccess!!)
        assertFalse(snapshot.lastVerified!!)
        assertEquals(1_000L, snapshot.lastBytes)
    }

    @Test
    fun attributionEventSerializesCompactAgentEvidence() {
        val tracker = DriveTransferAttributionTracker()
        val snapshot = tracker.recordEvidence(
            evidence = DriveManifestDownloadEvidence(
                operation = "agent_face_background_download",
                status = DriveManifestDownloadStatus.DownloadedVerified,
                kind = DriveManifestKind.AgentFaceBackground,
                localPath = "/data/data/ai.etti.clawhark/files/agent_face_background.png",
                remotePath = "ClawHark/pineapple.png",
                reason = "remote_md5_and_size_verified",
                localSizeBytes = 37_381L,
                remoteSizeBytes = 37_381L,
                atMs = 10_000L
            ),
            nowMs = 10_000L,
            batterySample = DriveTransferBatterySample(level = 88, charging = false, drainPercentPerHour = 5.2),
            reason = "agent-face-background"
        )!!

        val json = DriveTransferAttributionEvent.toJson(snapshot, "drive-operation-finished", atMs = 11_000L)

        assertEquals("drive_transfer_attribution", json.getString("type"))
        assertEquals(11_000L, json.getLong("timestamp_ms"))
        assertEquals(1, json.getInt("drive_transfer_attribution_schema_version"))
        assertEquals("drive-operation-finished", json.getString("drive_transfer_attribution_reason"))
        assertEquals("agent_face_background_download", json.getString("drive_transfer_session_operation"))
        assertEquals("agent-face-background", json.getString("drive_transfer_session_reason"))
        assertTrue(json.getBoolean("drive_transfer_session_active"))
        assertEquals(1, json.getInt("drive_transfer_session_file_count"))
        assertEquals(37_381L, json.getLong("drive_transfer_session_bytes"))
        assertEquals(37_381L, json.getLong("drive_transfer_session_downloaded_bytes"))
        assertEquals("download", json.getString("drive_transfer_last_direction"))
        assertEquals("AgentFaceBackground", json.getString("drive_transfer_last_kind"))
        assertTrue(json.getBoolean("drive_transfer_last_success"))
        assertTrue(json.getBoolean("drive_transfer_last_verified"))
    }

    private fun uploadEvidence(
        bytes: Long,
        success: Boolean,
        verified: Boolean,
        atMs: Long
    ): DriveManifestUploadEvidence {
        val local = DriveManifestEntry(
            kind = DriveManifestKind.AudioChunk,
            localPath = "/data/data/ai.etti.clawhark/files/recordings/chunk-$atMs.m4a",
            remotePath = "ClawHark/chunk-$atMs.m4a",
            sizeBytes = bytes,
            sha256 = "sha-$atMs",
            modifiedAtMs = atMs - 100L
        )
        val remote = if (success) {
            DriveRemoteEntry(
                driveFileId = "drive-$atMs",
                remotePath = local.remotePath,
                sizeBytes = bytes,
                sha256 = if (verified) local.sha256 else null,
                modifiedTime = "2026-05-29T10:41:00.000Z"
            )
        } else {
            null
        }
        val decision = remote
            ?.let { DriveSyncManifestPolicy.decide(local, it) }
            ?: DriveManifestDecision(
                action = DriveManifestAction.Upload,
                deleteLocalAfterVerified = false,
                reason = "timeout"
            )
        return DriveManifestUploadEvidence(
            operation = "recording_upload",
            status = when {
                !success -> DriveManifestUploadStatus.Failed
                verified -> DriveManifestUploadStatus.UploadedVerified
                else -> DriveManifestUploadStatus.UploadedUnverified
            },
            local = local,
            remote = remote,
            decision = decision,
            errorKind = if (success) null else "timeout",
            atMs = atMs
        )
    }
}

