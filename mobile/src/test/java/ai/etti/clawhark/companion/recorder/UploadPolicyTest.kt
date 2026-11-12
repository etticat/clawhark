package ai.etti.clawhark.companion.recorder

import ai.etti.clawhark.companion.recorder.upload.ChunkMeta
import ai.etti.clawhark.companion.recorder.upload.LocalChunk
import ai.etti.clawhark.companion.recorder.upload.NextStep
import ai.etti.clawhark.companion.recorder.upload.RemoteFile
import ai.etti.clawhark.companion.recorder.upload.UploadBlock
import ai.etti.clawhark.companion.recorder.upload.UploadPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UploadPolicyTest {
    private val sha = "a".repeat(64)
    private val pathSha = "b".repeat(64)
    private val local = LocalChunk("chunk_2026-11-12_14-03-22_123_phone.aac", 3_700_000, sha, "0123456789abcdef0123456789abcdef")

    @Test
    fun httpFailuresAreClassified() {
        assertEquals(UploadBlock.AuthRejected, UploadPolicy.classify(401))
        assertEquals(UploadBlock.QuotaExceeded, UploadPolicy.classify(403, """{"error":{"errors":[{"reason":"storageQuotaExceeded"}]}}"""))
        assertEquals(UploadBlock.RateLimited, UploadPolicy.classify(403, """{"error":{"errors":[{"reason":"userRateLimitExceeded"}]}}"""))
        assertEquals(UploadBlock.RateLimited, UploadPolicy.classify(429))
        assertEquals(UploadBlock.ServerError, UploadPolicy.classify(500))
        assertEquals(UploadBlock.ServerError, UploadPolicy.classify(503))
        assertEquals(UploadBlock.Rejected, UploadPolicy.classify(403, "insufficientPermissions"))
        assertEquals(UploadBlock.Rejected, UploadPolicy.classify(404))
        assertEquals(UploadBlock.Rejected, UploadPolicy.classify(400))
    }

    @Test
    fun everyBlockKeepsTheFileAndSaysWhatHappensNext() {
        assertEquals(NextStep.WaitForLink, UploadPolicy.nextStep(UploadBlock.NotLinked))
        assertEquals(NextStep.RetrySlowly, UploadPolicy.nextStep(UploadBlock.QuotaExceeded))
        assertEquals(NextStep.RetrySlowly, UploadPolicy.nextStep(UploadBlock.Rejected))
        for (block in listOf(UploadBlock.Offline, UploadBlock.AuthRejected, UploadBlock.RateLimited, UploadBlock.ServerError)) {
            assertEquals(NextStep.Retry, UploadPolicy.nextStep(block))
        }
    }

    @Test
    fun backoffDoublesAndIsCapped() {
        val delays = (1..8).map { UploadPolicy.backoffMs(UploadBlock.Offline, it) }
        assertEquals(listOf(30_000L, 60_000L, 120_000L, 240_000L, 480_000L, 900_000L, 900_000L, 900_000L), delays)
        assertEquals(30_000L, UploadPolicy.backoffMs(UploadBlock.ServerError, 0))
        // A full Drive is not hammered.
        assertEquals(30 * 60_000L, UploadPolicy.backoffMs(UploadBlock.QuotaExceeded, 1))
        assertEquals(30 * 60_000L, UploadPolicy.backoffMs(UploadBlock.QuotaExceeded, 9))
    }

    @Test
    fun localFileIsOnlyReleasedOnExactMatch() {
        assertTrue(UploadPolicy.verified(local, RemoteFile("id1", local.sizeBytes, local.md5)))
        assertTrue(UploadPolicy.verified(local, RemoteFile("id1", local.sizeBytes, local.md5.uppercase())))
        assertFalse(UploadPolicy.verified(local, null))
        assertFalse(UploadPolicy.verified(local, RemoteFile("", local.sizeBytes, local.md5)))
        assertFalse(UploadPolicy.verified(local, RemoteFile("id1", local.sizeBytes - 1, local.md5)))
        assertFalse(UploadPolicy.verified(local, RemoteFile("id1", local.sizeBytes, "ffffffffffffffffffffffffffffffff")))
        // Drive did not report a checksum: not proof.
        assertFalse(UploadPolicy.verified(local, RemoteFile("id1", local.sizeBytes, null)))
        assertFalse(UploadPolicy.verified(local, RemoteFile("id1", -1, local.md5)))
    }

    @Test
    fun folderQueryMatchesTheWatch() {
        assertEquals(
            "name='ClawHark' and mimeType='application/vnd.google-apps.folder' and trashed=false",
            UploadPolicy.folderQuery()
        )
    }

    @Test
    fun dedupeQueryUsesTheWatchKeysInsideTheFolder() {
        val query = UploadPolicy.dedupeQuery("folder'1", local, pathSha)
        assertTrue(query.startsWith("'folder\\'1' in parents and trashed=false"))
        assertTrue(query.contains("appProperties has { key='clawhark_sha256' and value='$sha' }"))
        assertTrue(query.contains("appProperties has { key='clawhark_remote_path_sha256' and value='$pathSha' }"))
    }

    @Test
    fun metadataCarriesWatchCompatiblePropertiesAndThePhoneMarker() {
        val meta = ChunkMeta(
            sessionId = "ab12cd34", startedAtMs = 1_794_000_000_000, tzOffsetMinutes = 60, durationMs = 900_000,
            startCause = "resumed_after_call", endCause = "rotation", gapBeforeMs = 392_000
        )
        val json = UploadPolicy.fileMetadata("folder1", local, pathSha, meta)
        assertEquals(local.name, json.getString("name"))
        assertEquals("folder1", json.getJSONArray("parents").getString(0))
        val props = json.getJSONObject("appProperties")
        assertEquals("AudioChunk", props.getString("clawhark_kind"))
        assertEquals(sha, props.getString("clawhark_sha256"))
        assertEquals(pathSha, props.getString("clawhark_remote_path_sha256"))
        assertEquals("phone", props.getString("clawhark_source"))
        assertEquals("900000", props.getString("clawhark_duration_ms"))
        assertEquals("392000", props.getString("clawhark_gap_before_ms"))
        assertEquals("resumed_after_call", props.getString("clawhark_start_cause"))
        for (key in props.keys()) {
            val bytes = (key + props.getString(key)).toByteArray().size
            assertTrue("$key is $bytes bytes", bytes <= UploadPolicy.APP_PROPERTY_LIMIT_BYTES)
        }
        assertTrue(json.getString("description").contains("the call itself was not recorded"))
        assertTrue(json.getString("description").contains("392 s"))
    }

    @Test
    fun emptyMetadataIsOmittedNotSentBlank() {
        val props = UploadPolicy.fileMetadata("f", local, pathSha, ChunkMeta()).getJSONObject("appProperties")
        assertFalse(props.has("clawhark_session"))
        assertFalse(props.has("clawhark_started_ms"))
        assertFalse(props.has("clawhark_gap_before_ms"))
        assertTrue(props.has("clawhark_sha256"))
    }

    @Test
    fun descriptionNeverClaimsACallWasRecorded() {
        val endings = listOf("silenced_by_call", "silenced_by_system", "low_battery", "interrupted", "storage_full", "rotation", "stopped")
        for (end in endings) {
            val text = UploadPolicy.description(ChunkMeta(endCause = end))
            assertTrue(text.startsWith("ClawHark phone recorder"))
            assertFalse(text, text.contains("recorded the call", ignoreCase = true))
        }
        assertTrue(UploadPolicy.description(ChunkMeta(endCause = "silenced_by_call")).contains("phone call silenced the microphone"))
        assertTrue(UploadPolicy.description(ChunkMeta(endCause = "interrupted")).contains("abruptly"))
    }

    @Test
    fun chunkMetaRoundTrips() {
        val meta = ChunkMeta("s1", 123L, -300, 4_000L, "session_start", "stopped", 0L)
        assertEquals(meta, ChunkMeta.parse(meta.toJson().toString()))
        assertEquals(null, ChunkMeta.parse("not json"))
    }
}
