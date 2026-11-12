package ai.etti.clawhark.companion.recorder

import ai.etti.clawhark.companion.recorder.upload.ChunkMeta
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ChunkFilesTest {
    private lateinit var root: File
    private lateinit var files: ChunkFiles
    private val t0 = 1_794_000_000_000L

    @Before
    fun setUp() {
        root = Files.createTempDirectory("clawhark-recorder").toFile()
        files = ChunkFiles(root)
    }

    @After
    fun tearDown() {
        files.release()
        root.deleteRecursively()
    }

    private fun frames(count: Int): ByteArray =
        (0 until count).fold(ByteArray(0)) { acc, _ -> acc + Adts.header(250, 16_000, 1) + ByteArray(250) { 0x21 } }

    /** A chunk a writer is still working on: created, claimed, some bytes on disk. */
    private fun writePartial(startMs: Long, bytes: ByteArray, meta: ChunkMeta? = ChunkMeta(sessionId = "s1", startedAtMs = startMs)): File {
        val partial = files.newPartial(startMs)
        if (meta != null) files.writeLiveMeta(partial, meta)
        partial.writeBytes(bytes)
        return partial
    }

    /** The same, after its process died: the in-memory claim is gone, the bytes are not. */
    private fun orphan(startMs: Long, bytes: ByteArray, meta: ChunkMeta? = ChunkMeta(sessionId = "s1", startedAtMs = startMs)): File =
        writePartial(startMs, bytes, meta).also { files.release(it) }

    @Test
    fun aClosedChunkMovesToTheOutboxWithItsMetadata() {
        val partial = writePartial(t0, frames(10))
        val saved = files.moveToOutbox(partial, ChunkMeta("s1", t0, 60, 640, "session_start", "stopped"))!!
        assertFalse(partial.exists())
        assertEquals(files.outboxDir, saved.parentFile)
        assertTrue(ChunkNaming.isFinalChunk(saved.name))
        assertEquals(listOf(saved), files.pending())
        assertEquals("stopped", files.metaFor(saved).endCause)
        assertEquals(640, files.metaFor(saved).durationMs)
        assertTrue(files.liveDir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun anEmptyChunkIsDiscardedNotUploaded() {
        val partial = writePartial(t0, ByteArray(0))
        assertNull(files.moveToOutbox(partial, ChunkMeta()))
        assertTrue(files.pending().isEmpty())
        assertTrue(files.liveDir.listFiles().orEmpty().isEmpty())
    }

    /** The core crash-safety promise: a process that dies mid-write loses a frame, not the chunk. */
    @Test
    fun aChunkLeftByADeadProcessIsTrimmedAndRescued() {
        val whole = frames(100)
        val partial = orphan(t0, whole.copyOf(whole.size - 91)) // died mid-frame
        assertTrue(files.pending().isEmpty())

        assertEquals(1, files.recoverOrphans())

        val rescued = files.pending().single()
        assertFalse(partial.exists())
        assertEquals(99L * 257, rescued.length())
        val scan = rescued.inputStream().use(Adts::scan)
        assertEquals(99, scan.frames)
        assertEquals(rescued.length(), scan.validBytes)
        val meta = files.metaFor(rescued)
        assertEquals("interrupted", meta.endCause)
        assertEquals("s1", meta.sessionId)
        assertEquals(99L * 1024 * 1000 / 16_000, meta.durationMs)
    }

    @Test
    fun rescueWorksEvenIfTheMetadataNeverReachedDisk() {
        orphan(t0, frames(5) + ByteArray(300), meta = null)
        assertEquals(1, files.recoverOrphans())
        val rescued = files.pending().single()
        assertEquals(5L * 257, rescued.length())
        assertEquals("interrupted", files.metaFor(rescued).endCause)
        assertEquals(ChunkNaming.startMs(rescued.name), files.metaFor(rescued).startedAtMs)
    }

    @Test
    fun theChunkBeingWrittenRightNowIsNeverTouched() {
        val orphan = orphan(t0, frames(3))
        val active = writePartial(t0 + 60_000, frames(20))
        assertEquals(active, files.activePartial())
        assertEquals(1, files.recoverOrphans())
        assertTrue(active.exists())
        assertEquals(frames(20).size.toLong(), active.length())
        assertFalse(orphan.exists())
        assertEquals(1, files.pending().size)
        // The live chunk keeps its metadata too.
        assertTrue(File(files.liveDir, ChunkNaming.metaName(ChunkNaming.finalNameOf(active.name))).exists())
    }

    /**
     * The rotation race: an upload pass starts just as the recorder opens its next chunk.
     * The new file is empty and seconds old, exactly what a worthless orphan looks like.
     */
    @Test
    fun aChunkCreatedAMomentAgoIsProtectedBeforeItsFirstByte() {
        val fresh = files.newPartial(t0)
        files.writeLiveMeta(fresh, ChunkMeta(sessionId = "s1", startedAtMs = t0))
        assertTrue(fresh.exists())

        assertEquals(0, files.recoverOrphans())

        assertTrue("live chunk must survive an upload pass", fresh.exists())
        assertTrue(File(files.liveDir, ChunkNaming.metaName(ChunkNaming.finalNameOf(fresh.name))).exists())
        assertTrue(files.pending().isEmpty())

        // And it is released exactly when it is saved.
        fresh.writeBytes(frames(3))
        assertNotNull(files.moveToOutbox(fresh, ChunkMeta()))
        assertNull(files.activePartial())
    }

    @Test
    fun claimingANewChunkOrphansTheOneLeftBehind() {
        val stuck = writePartial(t0, frames(6)) // a stalled microphone thread never closed this
        val next = writePartial(t0 + 30_000, frames(1))
        assertEquals(1, files.recoverOrphans())
        assertFalse(stuck.exists())
        assertTrue(next.exists())
        // The stalled thread waking up later cannot release its successor's claim.
        files.release(stuck)
        assertEquals(next, files.activePartial())
    }

    @Test
    fun anOrphanWithNoWholeFrameIsRemoved() {
        orphan(t0, ByteArray(5) { 0xFF.toByte() })
        assertEquals(0, files.recoverOrphans())
        assertTrue(files.pending().isEmpty())
        assertTrue(files.liveDir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun recoveryIsIdempotent() {
        orphan(t0, frames(4))
        assertEquals(1, files.recoverOrphans())
        assertEquals(0, files.recoverOrphans())
        assertEquals(1, files.pending().size)
    }

    @Test
    fun namesStayUniqueWhenTheClockRepeatsAMillisecond() {
        val first = writePartial(t0, frames(2))
        val second = files.newPartial(t0)
        assertNotEquals(first.name, second.name)
        // Also unique against chunks already waiting in the outbox.
        val saved = files.moveToOutbox(first, ChunkMeta())!!
        val third = files.newPartial(t0)
        assertNotEquals(saved.name, ChunkNaming.finalNameOf(third.name))
    }

    @Test
    fun outboxIsOldestFirstAndIgnoresStrangers() {
        val later = files.moveToOutbox(writePartial(t0 + 900_000, frames(2)), ChunkMeta())!!
        val earlier = files.moveToOutbox(writePartial(t0, frames(2)), ChunkMeta())!!
        File(files.outboxDir, "notes.txt").writeText("x")
        File(files.outboxDir, "chunk_2026-01-01_00-00-00_000.m4a").writeText("watch file, not ours")
        assertEquals(listOf(earlier, later), files.pending())
    }

    @Test
    fun deletingAnUploadedChunkRemovesItsMetadataToo() {
        val saved = files.moveToOutbox(writePartial(t0, frames(2)), ChunkMeta("s1", t0))!!
        files.deleteUploaded(saved)
        assertTrue(files.pending().isEmpty())
        assertTrue(files.outboxDir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun lastOrphanWriteIsReportedForTheInterruptionTime() {
        assertEquals(0L, files.lastOrphanWriteMs())
        val partial = writePartial(t0, frames(2))
        partial.setLastModified(t0 + 5_000)
        // Still claimed by a live writer: not an orphan.
        assertEquals(0L, files.lastOrphanWriteMs())
        files.release(partial)
        assertEquals(t0 + 5_000, files.lastOrphanWriteMs())
    }
}
