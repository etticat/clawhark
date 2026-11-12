package ai.etti.clawhark.companion.relay

import ai.etti.clawhark.companion.recorder.upload.ChunkMeta
import ai.etti.clawhark.companion.recorder.upload.LocalChunk
import ai.etti.clawhark.companion.recorder.upload.UploadPolicy
import ai.etti.clawhark.link.RelayLink
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RelayLedgerTest {
    private val sha = "b".repeat(64)
    private val ref = RelayLink.FileRef("chunk_2026-11-12_11-55-41_368_capture_2.wav", 57_920_044, sha)
    private fun entry(state: RelayLink.State) = RelayEntry(ref.name, ref.sizeBytes, sha, state)

    @Test
    fun uploadedIsOnlyReportedForTheExactFile() {
        assertEquals(RelayLink.State.Uploaded, RelayLedger.statusFor(ref, entry(RelayLink.State.Uploaded), inboxHasFile = false))
        // Same hash recorded under another name or size is not this file: never say "uploaded".
        val otherName = entry(RelayLink.State.Uploaded).copy(name = "chunk_2026-11-12_11-55-41_368.m4a")
        assertEquals(RelayLink.State.Unknown, RelayLedger.statusFor(ref, otherName, false))
        val otherSize = entry(RelayLink.State.Uploaded).copy(sizeBytes = 1)
        assertEquals(RelayLink.State.Unknown, RelayLedger.statusFor(ref, otherSize, false))
        assertEquals(RelayLink.State.Unknown, RelayLedger.statusFor(ref, null, true))
    }

    @Test
    fun storedNeedsTheBytesToStillBeHere() {
        assertEquals(RelayLink.State.Stored, RelayLedger.statusFor(ref, entry(RelayLink.State.Stored), inboxHasFile = true))
        assertEquals(RelayLink.State.Unknown, RelayLedger.statusFor(ref, entry(RelayLink.State.Stored), inboxHasFile = false))
        assertEquals(RelayLink.State.Failed, RelayLedger.statusFor(ref, entry(RelayLink.State.Failed), inboxHasFile = false))
    }

    @Test
    fun pruningForgetsOldUploadsBeforeAnythingStillInProgress() {
        val uploaded = (0 until RelayLedger.MAX_ENTRIES).map {
            RelayEntry("chunk_u$it.m4a", 1, "u$it", RelayLink.State.Uploaded, updatedAtMs = it.toLong())
        }
        val stored = (0 until 5).map {
            RelayEntry("chunk_s$it.wav", 1, "s$it", RelayLink.State.Stored, updatedAtMs = 0)
        }
        val kept = RelayLedger.prune(uploaded + stored)
        assertEquals(RelayLedger.MAX_ENTRIES, kept.size)
        assertTrue(kept.containsAll(stored))
        // The oldest uploads are the ones dropped.
        assertTrue(kept.none { it.sha256 == "u0" })
        assertTrue(kept.any { it.sha256 == "u${RelayLedger.MAX_ENTRIES - 1}" })
    }

    private fun header(rate: Int = 16_000, channels: Int = 1, bits: Int = 16, format: Int = 1): ByteArray =
        ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(0); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(format.toShort()); putShort(channels.toShort())
            putInt(rate); putInt(rate * channels * bits / 8); putShort((channels * bits / 8).toShort()); putShort(bits.toShort())
            put("data".toByteArray()); putInt(0)
        }.array()

    @Test
    fun wavLengthComesFromTheFileNotAStaleHeader() {
        // The header claims 0 data bytes (interrupted capture); 30 minutes of samples are on disk.
        val info = WavInfo.parse(header(), 44 + 57_600_000L)!!
        assertEquals(57_600_000L, info.pcmBytes)
        assertEquals(1_800_000L, info.durationMs)
        // A trailing half sample is dropped rather than fed to the encoder.
        assertEquals(10L, WavInfo.parse(header(), 44 + 11L)!!.pcmBytes)
    }

    @Test
    fun wavParserRejectsAnythingThatIsNotPlainPcm() {
        assertNull(WavInfo.parse(header(bits = 8), 1_000))
        assertNull(WavInfo.parse(header(format = 3), 1_000))
        assertNull(WavInfo.parse(header(rate = 1), 1_000))
        assertNull(WavInfo.parse(ByteArray(44), 1_000))
        assertNull(WavInfo.parse(header(), 44))
        assertNull(WavInfo.parse(ByteArray(10), 1_000))
    }

    @Test
    fun relayedWatchFilesAreLabelledAsWatchAudio() {
        val local = LocalChunk("chunk_2026-11-12_11-55-41_368.m4a", 7_185_000, sha, "md5")
        val meta = UploadPolicy.fileMetadata("folder", local, "pathsha", ChunkMeta(startCause = "watch_relay"), source = "watch")
        assertEquals("watch", meta.getJSONObject("appProperties").getString("clawhark_source"))
        assertEquals(UploadPolicy.WATCH_RELAY_DESCRIPTION, meta.getString("description"))
        assertEquals("audio/mp4", UploadPolicy.mimeTypeFor(local.name))
        assertEquals("audio/aac", UploadPolicy.mimeTypeFor("chunk_2026-11-12_11-55-41_368_phone.aac"))
        // Phone recordings keep their existing label.
        val phone = UploadPolicy.fileMetadata("folder", local, "pathsha", ChunkMeta())
        assertEquals("phone", phone.getJSONObject("appProperties").getString("clawhark_source"))
    }
}
