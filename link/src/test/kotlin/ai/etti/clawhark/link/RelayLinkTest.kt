package ai.etti.clawhark.link

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RelayLinkTest {
    private val sha = "a".repeat(64)

    @Test
    fun onlyRecorderOutputIsRelayable() {
        assertTrue(RelayLink.isRelayableName("chunk_2026-11-12_11-55-41_368_capture_2.wav"))
        assertTrue(RelayLink.isRelayableName("chunk_2026-11-12_11-55-41_368.m4a"))
        assertFalse(RelayLink.isRelayableName("../chunk_2026-11-12_11-55-41_368.m4a"))
        assertFalse(RelayLink.isRelayableName("chunk_2026-11-12/evil.m4a"))
        assertFalse(RelayLink.isRelayableName("clawhark_auth_enc.xml"))
        assertFalse(RelayLink.isRelayableName("chunk_2026-11-12_11-55-41_368.m4a.part"))
        assertFalse(RelayLink.isRelayableName("chunk_.m4a"))
    }

    @Test
    fun segmentPathRoundTripsAndRejectsForeignPaths() {
        val file = RelayLink.FileRef("chunk_2026-11-12_11-55-41_368.m4a", 7_185_000, sha)
        val segment = RelayLink.Segment(file, 3L * RelayLink.SEGMENT_BYTES)
        assertEquals(segment, RelayLink.Segment.fromChannelPath(segment.channelPath()))
        assertNull(RelayLink.Segment.fromChannelPath("/clawhark/rpc"))
        assertNull(RelayLink.Segment.fromChannelPath(RelayLink.FILE_PATH_PREFIX + "../../shared_prefs/x.wav/0/10/$sha"))
        assertNull(RelayLink.Segment.fromChannelPath(RelayLink.FILE_PATH_PREFIX + "${file.name}/0/10/nothex"))
        // An offset at or past the end, or a negative one, is never a valid segment.
        assertNull(RelayLink.Segment.fromChannelPath(RelayLink.FILE_PATH_PREFIX + "${file.name}/10/10/$sha"))
        assertNull(RelayLink.Segment.fromChannelPath(RelayLink.FILE_PATH_PREFIX + "${file.name}/-1/10/$sha"))
        assertNull(RelayLink.Segment.fromChannelPath(RelayLink.FILE_PATH_PREFIX + file.name))
    }

    @Test
    fun segmentsOnlyAppendContiguouslyOrRestartFromZero() {
        assertEquals(RelayLink.SegmentAction.Append, RelayLink.segmentAction(heldBytes = 0, segmentOffset = 0))
        assertEquals(RelayLink.SegmentAction.Append, RelayLink.segmentAction(2_097_152, 2_097_152))
        assertEquals(RelayLink.SegmentAction.Restart, RelayLink.segmentAction(heldBytes = 4_579_328, segmentOffset = 0))
        // A gap or an overlap would corrupt the file.
        assertEquals(RelayLink.SegmentAction.Reject, RelayLink.segmentAction(1_048_576, 2_097_152))
        assertEquals(RelayLink.SegmentAction.Reject, RelayLink.segmentAction(2_097_152, 1_048_576))
    }

    @Test
    fun fileRefRoundTripsAndRejectsGarbage() {
        val ref = RelayLink.FileRef("chunk_2026-11-12_11-55-41_368.m4a", 7_185_000, sha)
        assertEquals(ref, RelayLink.FileRef.decode(ref.encode()))
        assertNull(RelayLink.FileRef.decode(null))
        assertNull(RelayLink.FileRef.decode("nope".toByteArray()))
        assertNull(RelayLink.FileRef.decode(ref.copy(sizeBytes = 0).encode()))
        assertNull(RelayLink.FileRef.decode(ref.copy(sha256 = "abc").encode()))
        assertNull(RelayLink.FileRef.decode(ref.copy(name = "notes.txt").encode()))
    }

    @Test
    fun statusRoundTripsAndUnknownStatesAreNotTrusted() {
        val resuming = RelayLink.Status(RelayLink.State.Unknown, phoneCanUpload = true, receivedBytes = 4_579_328)
        assertEquals(resuming, RelayLink.Status.decode(resuming.encode()))
        val status = RelayLink.Status(RelayLink.State.Uploaded, phoneCanUpload = true, detail = "drive-id")
        assertEquals(status, RelayLink.Status.decode(status.encode()))
        // Anything unrecognised must never read as "uploaded": that would delete audio.
        val odd = RelayLink.Status.decode("""{"v":1,"state":"definitely_done","can_upload":true}""".toByteArray())
        assertEquals(RelayLink.State.Unknown, odd?.state)
        assertEquals(false, RelayLink.Status.decode("""{"v":1,"state":"stored"}""".toByteArray())?.phoneCanUpload)
        assertNull(RelayLink.Status.decode("garbage".toByteArray()))
    }

    @Test
    fun rawAndCompressedNamesMapToTheSameRecording() {
        assertEquals("chunk_2026-11-12_11-55-41_368.m4a", RelayLink.compressedNameFor("chunk_2026-11-12_11-55-41_368_capture_2.wav"))
        assertEquals("chunk_2026-05-30_18-57-50.m4a", RelayLink.compressedNameFor("chunk_2026-05-30_18-57-50_capture_11.wav"))
        assertEquals("chunk_2026-11-12_11-55-41_368.m4a", RelayLink.compressedNameFor("chunk_2026-11-12_11-55-41_368.m4a"))
        assertNull(RelayLink.compressedNameFor("recording.wav"))
    }

    @Test
    fun sharedDriveCredentialsRoundTripAndNeverPrint() {
        val creds = WatchReply.DriveCredentials("1//token", "web-client", "secret")
        val decoded = WatchReply.decode(WatchReply(ok = true, drive = creds).encode())
        assertEquals(creds, decoded?.drive)
        assertFalse(creds.toString().contains("token"))
        assertNull(WatchReply.decode(WatchReply(ok = true).encode())?.drive)
    }
}
