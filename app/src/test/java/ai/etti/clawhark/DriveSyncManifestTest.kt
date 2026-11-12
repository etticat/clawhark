package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveSyncManifestTest {
    @Test
    fun missingRemoteUploadsAndKeepsLocalUntilVerified() {
        val decision = DriveSyncManifestPolicy.decide(audioEntry(), remote = null)

        assertEquals(DriveManifestAction.Upload, decision.action)
        assertFalse(decision.deleteLocalAfterVerified)
        assertEquals("remote_missing", decision.reason)
    }

    @Test
    fun verifiedAudioChunkCanDeleteLocalAfterUpload() {
        val entry = audioEntry()
        val decision = DriveSyncManifestPolicy.decide(
            entry,
            DriveRemoteEntry(
                driveFileId = "drive-id",
                remotePath = entry.remotePath,
                sizeBytes = entry.sizeBytes,
                sha256 = entry.sha256
            )
        )

        assertEquals(DriveManifestAction.SkipVerified, decision.action)
        assertTrue(decision.deleteLocalAfterVerified)
        assertEquals("remote_hash_and_size_verified", decision.reason)
    }

    @Test
    fun verifiedAgentFaceBackgroundIsNotDeletedLocally() {
        val entry = audioEntry().copy(kind = DriveManifestKind.AgentFaceBackground)
        val decision = DriveSyncManifestPolicy.decide(
            entry,
            DriveRemoteEntry(
                driveFileId = "drive-id",
                remotePath = entry.remotePath,
                sizeBytes = entry.sizeBytes,
                sha256 = entry.sha256
            )
        )

        assertEquals(DriveManifestAction.SkipVerified, decision.action)
        assertFalse(decision.deleteLocalAfterVerified)
    }

    @Test
    fun sizeOnlyMatchRequestsRemoteVerification() {
        val entry = audioEntry()
        val decision = DriveSyncManifestPolicy.decide(
            entry,
            DriveRemoteEntry(
                driveFileId = "drive-id",
                remotePath = entry.remotePath,
                sizeBytes = entry.sizeBytes,
                sha256 = null
            )
        )

        assertEquals(DriveManifestAction.VerifyRemote, decision.action)
        assertEquals("remote_size_matches_hash_missing", decision.reason)
    }

    private fun audioEntry() = DriveManifestEntry(
        kind = DriveManifestKind.AudioChunk,
        localPath = "files/recordings/chunk.m4a",
        remotePath = "ClawHark/chunk.m4a",
        sizeBytes = 1234L,
        sha256 = "abc123",
        modifiedAtMs = 1000L
    )
}

