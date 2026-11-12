package ai.etti.clawhark

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DriveManifestEvidenceTest {
    @Test
    fun localManifestEntryHashesFileWithSha256() {
        val file = File.createTempFile("clawhark-drive-manifest", ".txt")
        try {
            file.writeText("hello")

            val entry = driveManifestEntry(
                kind = DriveManifestKind.HealthBatch,
                file = file,
                remotePath = "ClawHark/2026-05-28/health/health.jsonl"
            )

            assertEquals(DriveManifestKind.HealthBatch, entry.kind)
            assertEquals(file.absolutePath, entry.localPath)
            assertEquals("ClawHark/2026-05-28/health/health.jsonl", entry.remotePath)
            assertEquals(5L, entry.sizeBytes)
            assertEquals("2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824", entry.sha256)
            assertEquals("5d41402abc4b2a76b9719d911017c592", driveManifestMd5(file))
        } finally {
            file.delete()
        }
    }

    @Test
    fun eventExposesVerifiedUploadIntegrityForAgent() {
        val local = DriveManifestEntry(
            kind = DriveManifestKind.AudioChunk,
            localPath = "/data/data/ai.etti.clawhark/files/recordings/chunk.m4a",
            remotePath = "ClawHark/chunk.m4a",
            sizeBytes = 1234L,
            sha256 = "abc123",
            modifiedAtMs = 1000L
        )
        val remote = DriveRemoteEntry(
            driveFileId = "drive-file-1",
            remotePath = "ClawHark/chunk.m4a",
            sizeBytes = 1234L,
            sha256 = "abc123",
            modifiedTime = "2026-05-28T08:15:00.000Z"
        )
        val decision = DriveSyncManifestPolicy.decide(local, remote)

        val json = DriveManifestEvidenceEvent.toJson(
            DriveManifestUploadEvidence(
                operation = "recording_upload",
                status = DriveManifestUploadStatus.UploadedVerified,
                local = local,
                remote = remote,
                decision = decision,
                httpCode = 200,
                atMs = 2000L
            )
        )

        assertEquals("drive_manifest", json.getString("type"))
        assertEquals(2000L, json.getLong("timestamp_ms"))
        assertEquals("recording_upload", json.getString("drive_manifest_operation"))
        assertEquals("uploaded_verified", json.getString("drive_manifest_status"))
        assertTrue(json.getBoolean("drive_manifest_success"))
        assertTrue(json.getBoolean("drive_manifest_verified"))
        assertEquals("AudioChunk", json.getString("drive_manifest_kind"))
        assertEquals("ClawHark/chunk.m4a", json.getString("drive_manifest_remote_path"))
        assertEquals("abc123", json.getString("drive_manifest_local_sha256"))
        assertEquals("abc123", json.getString("drive_manifest_remote_sha256"))
        assertEquals("SkipVerified", json.getString("drive_manifest_action"))
        assertTrue(json.getBoolean("drive_manifest_delete_local_after_verified"))
    }

    @Test
    fun failedUploadEvidenceKeepsLocalFile() {
        val local = DriveManifestEntry(
            kind = DriveManifestKind.HealthBatch,
            localPath = "/tmp/health.jsonl",
            remotePath = "ClawHark/2026-05-28/health/health.jsonl",
            sizeBytes = 99L,
            sha256 = "def456",
            modifiedAtMs = 1000L
        )

        val json = DriveManifestEvidenceEvent.toJson(
            DriveManifestUploadEvidence(
                operation = "health_upload",
                status = DriveManifestUploadStatus.Failed,
                local = local,
                decision = DriveManifestDecision(
                    action = DriveManifestAction.Upload,
                    deleteLocalAfterVerified = false,
                    reason = "timeout"
                ),
                errorKind = "timeout",
                atMs = 2000L
            )
        )

        assertFalse(json.getBoolean("drive_manifest_success"))
        assertFalse(json.getBoolean("drive_manifest_verified"))
        assertFalse(json.getBoolean("drive_manifest_delete_local_after_verified"))
        assertEquals("timeout", json.getString("drive_manifest_reason"))
        assertEquals("timeout", json.getString("drive_manifest_error_kind"))
    }

    @Test
    fun eventExposesVerifiedAgentFaceDownloadIntegrityForAgent() {
        val payload = AgentFacePayload(
            headline = "Focus block",
            message = "Protect the next hour.",
            decisionAuthority = AgentFacePayload.DECISION_AUTHORITY_AGENT,
            watchRole = AgentFacePayload.WATCH_ROLE_EXECUTOR_ONLY,
            controlPlane = AgentFacePayload.CONTROL_PLANE_DRIVE,
            executorBoundary = AgentFacePayload.EXECUTOR_BOUNDARY_AGENT_WITH_JIT_OVERLAY,
            payloadSchemaVersion = 1,
            decisionId = "agent-20260529-focus",
            decisionEpochMs = 3_500L,
            payloadFingerprint = "declared-fingerprint",
            computedPayloadFingerprint = "declared-fingerprint",
            payloadFingerprintVerified = true,
            watchFaceLines = listOf("Focus block", "Protect the next hour", "No distractions"),
            standingDirectives = listOf(
                AgentStandingDirective(
                    name = "drive_control_plane_integrity",
                    objective = "Drive payload must prove Agent authority before watch execution.",
                    requiredSignals = listOf("agent_face_control_plane_verified"),
                    feedbackKey = "directive-drive-control-plane"
                )
            ),
            driveSyncedAtMs = 3000L,
            drivePayloadSha256 = "sha256",
            drivePayloadBytes = 17L,
            driveBacked = true
        )
        val json = DriveManifestEvidenceEvent.toJson(
            DriveManifestDownloadEvidence(
                operation = "agent_face_json_download",
                status = DriveManifestDownloadStatus.DownloadedVerified,
                kind = DriveManifestKind.AgentFaceJson,
                localPath = "memory:agent_face.json",
                remotePath = "ClawHark/agent_face.json",
                reason = "remote_md5_and_size_verified",
                driveFileId = "agent-face-json",
                localSizeBytes = 17L,
                localSha256 = "sha256",
                localMd5 = "md5",
                localModifiedAtMs = 3000L,
                remoteSizeBytes = 17L,
                remoteMd5 = "md5",
                remoteModifiedTime = "2026-05-28T08:15:00.000Z",
                httpCode = 200,
                agentFacePayload = payload,
                atMs = 4000L
            )
        )

        assertEquals("drive_manifest", json.getString("type"))
        assertEquals("download", json.getString("drive_manifest_direction"))
        assertEquals("agent_face_json_download", json.getString("drive_manifest_operation"))
        assertEquals("downloaded_verified", json.getString("drive_manifest_status"))
        assertTrue(json.getBoolean("drive_manifest_success"))
        assertTrue(json.getBoolean("drive_manifest_verified"))
        assertEquals("AgentFaceJson", json.getString("drive_manifest_kind"))
        assertEquals("Download", json.getString("drive_manifest_action"))
        assertEquals("md5", json.getString("drive_manifest_local_md5"))
        assertEquals("md5", json.getString("drive_manifest_remote_md5"))
        assertEquals("remote_md5_and_size_verified", json.getString("drive_manifest_reason"))
        assertFalse(json.getBoolean("drive_manifest_delete_local_after_verified"))
        assertTrue(json.getBoolean("agent_face_drive_backed"))
        assertTrue(json.getBoolean("agent_face_control_plane_verified"))
        assertEquals("Agent", json.getString("agent_face_decision_authority"))
        assertEquals("executor_only", json.getString("agent_face_watch_role"))
        assertEquals("Drive", json.getString("agent_face_control_plane"))
        assertEquals(
            "execute_agent_with_jit_overlay_and_safety_feedback",
            json.getString("agent_face_executor_boundary")
        )
        assertEquals(1, json.getInt("agent_face_payload_schema_version"))
        assertEquals("agent-20260529-focus", json.getString("agent_face_decision_id"))
        assertTrue(json.getBoolean("agent_face_payload_fingerprint_declared"))
        assertTrue(json.getBoolean("agent_face_payload_fingerprint_verified"))
        assertEquals("sha256", json.getString("agent_face_drive_marker_payload_sha256"))
        assertEquals(17L, json.getLong("agent_face_drive_marker_payload_bytes"))
        assertEquals(1, json.getInt("agent_face_standing_directive_count"))
        assertEquals(
            listOf("drive_control_plane_integrity"),
            json.getJSONArray("agent_face_standing_directive_names").toStringList()
        )
        assertEquals(
            listOf("agent_face_control_plane_verified"),
            json.getJSONArray("agent_face_standing_directive_required_signals").toStringList()
        )
        assertEquals(
            listOf("directive-drive-control-plane"),
            json.getJSONArray("agent_face_standing_directive_feedback_keys").toStringList()
        )
    }

    @Test
    fun accountIdentityEvidenceIsFirstClassManifestProofForAgent() {
        val json = DriveManifestEvidenceEvent.toJson(
            DriveManifestAccountEvidence(
                accountEmail = "watch-uploader@example.com",
                accountDisplayName = "Watch Uploader",
                accountPermissionId = "perm123",
                httpCode = 200,
                atMs = 5000L
            )
        )

        assertEquals("drive_manifest", json.getString("type"))
        assertEquals(5000L, json.getLong("timestamp_ms"))
        assertEquals("identity", json.getString("drive_manifest_direction"))
        assertEquals("drive_account_identity", json.getString("drive_manifest_operation"))
        assertEquals("identity_verified", json.getString("drive_manifest_status"))
        assertTrue(json.getBoolean("drive_manifest_success"))
        assertTrue(json.getBoolean("drive_manifest_verified"))
        assertEquals("VerifyIdentity", json.getString("drive_manifest_action"))
        assertEquals("drive_account_identity_verified", json.getString("drive_manifest_reason"))
        assertEquals("drive_account_identity", json.getString("drive_last_operation"))
        assertEquals("identity", json.getString("drive_last_stage"))
        assertTrue(json.getBoolean("drive_last_success"))
        assertEquals("watch-uploader@example.com", json.getString("drive_account_email"))
        assertEquals("Watch Uploader", json.getString("drive_account_display_name"))
        assertEquals("perm123", json.getString("drive_account_permission_id"))
        assertEquals(5000L, json.getLong("drive_account_identity_at_ms"))
        assertEquals(200, json.getInt("drive_manifest_http_code"))
        assertEquals(200, json.getInt("drive_last_http_code"))
    }

    @Test
    fun failedAccountIdentityEvidenceCarriesErrorForReadinessAudit() {
        val json = DriveManifestEvidenceEvent.toJson(
            DriveManifestAccountEvidence(
                errorKind = "http_401",
                httpCode = 401,
                atMs = 6000L
            )
        )

        assertEquals("drive_account_identity", json.getString("drive_manifest_operation"))
        assertEquals("identity_failed", json.getString("drive_manifest_status"))
        assertFalse(json.getBoolean("drive_manifest_success"))
        assertFalse(json.getBoolean("drive_manifest_verified"))
        assertFalse(json.getBoolean("drive_last_success"))
        assertEquals("http_401", json.getString("drive_manifest_error_kind"))
        assertEquals("http_401", json.getString("drive_last_error_kind"))
        assertEquals("http_401", json.getString("drive_account_identity_error_kind"))
        assertEquals(401, json.getInt("drive_manifest_http_code"))
    }

    private fun JSONArray.toStringList(): List<String> =
        (0 until length()).map { index -> getString(index) }
}
