package ai.etti.clawhark.companion.recorder

import ai.etti.clawhark.companion.recorder.upload.ChunkMeta
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile

/**
 * Recorder files on disk.
 *
 * `live/` holds the one chunk being written (`*.aac.part`) and its metadata. A chunk moves to
 * `outbox/` with a single rename once it is closed and synced; only the outbox is uploaded.
 * A `.part` file nobody is writing is an orphan from a dead process and is recovered, not lost.
 *
 * The writer's claim on its file and every scan for orphans happen under one process-wide
 * lock, so an upload pass can never mistake the chunk that was created a moment ago for an
 * orphan. The app points this at private storage that is excluded from backup.
 */
class ChunkFiles(private val root: File) {
    val liveDir = File(root, "live")
    val outboxDir = File(root, "outbox")

    fun freeBytes(): Long {
        root.mkdirs()
        return runCatching { root.usableSpace }.getOrDefault(Long.MAX_VALUE)
    }

    /**
     * Create and claim a fresh `live/chunk_..._phone.aac.part`, named for when its first
     * sample was heard. The file exists and is protected from orphan recovery before this
     * returns. Claiming a new chunk gives up the claim on the previous one.
     */
    fun newPartial(startedAtMs: Long): File = synchronized(LOCK) {
        liveDir.mkdirs()
        outboxDir.mkdirs()
        val name = ChunkNaming.uniqueFileName(startedAtMs) { candidate ->
            File(outboxDir, candidate).exists() || File(liveDir, ChunkNaming.partialName(candidate)).exists()
        }
        val partial = File(liveDir, ChunkNaming.partialName(name))
        partial.createNewFile()
        active = partial
        partial
    }

    /** The chunk a live writer in this process owns right now, if any. */
    fun activePartial(): File? = active

    /**
     * Give up the claim without saving, so the file becomes an ordinary orphan. For a writer
     * that failed, or a microphone thread that had to be left behind.
     */
    fun release(partial: File? = active) = synchronized(LOCK) {
        if (partial != null && active?.absolutePath == partial.absolutePath) active = null
    }

    fun writeLiveMeta(partial: File, meta: ChunkMeta) = synchronized(LOCK) {
        writeAtomically(File(liveDir, ChunkNaming.metaName(ChunkNaming.finalNameOf(partial.name))), meta.toJson().toString())
    }

    /**
     * Move a closed, synced chunk into the outbox and drop the claim on it. Metadata lands
     * first, so an audio file in the outbox always has its description. Returns null if
     * there was nothing worth keeping.
     */
    fun moveToOutbox(partial: File, meta: ChunkMeta): File? = synchronized(LOCK) {
        release(partial)
        val finalName = ChunkNaming.finalNameOf(partial.name)
        val liveMeta = File(liveDir, ChunkNaming.metaName(finalName))
        if (!partial.exists() || partial.length() <= Adts.HEADER_BYTES) {
            partial.delete()
            liveMeta.delete()
            return null
        }
        outboxDir.mkdirs()
        val target = File(outboxDir, finalName)
        writeAtomically(File(outboxDir, ChunkNaming.metaName(finalName)), meta.toJson().toString())
        liveMeta.delete()
        if (partial.renameTo(target)) target else null
    }

    /** Finished chunks waiting for Drive, oldest first. */
    fun pending(): List<File> = synchronized(LOCK) {
        outboxDir.listFiles { file -> file.isFile && ChunkNaming.isFinalChunk(file.name) }
            ?.sortedBy { it.name }
            .orEmpty()
    }

    fun metaFor(chunk: File): ChunkMeta {
        val file = File(chunk.parentFile, ChunkNaming.metaName(chunk.name))
        val stored = runCatching { file.readText() }.getOrNull()?.let(ChunkMeta::parse)
        return stored ?: ChunkMeta(startedAtMs = ChunkNaming.startMs(chunk.name) ?: 0L)
    }

    /** Only ever called after Drive has confirmed it holds the same bytes. */
    fun deleteUploaded(chunk: File) = synchronized(LOCK) {
        chunk.delete()
        File(chunk.parentFile, ChunkNaming.metaName(chunk.name)).delete()
    }

    /**
     * Rescue chunks left behind by a dead process (or an abandoned writer): trim to the last
     * whole frame, mark as interrupted, move to the outbox. The claimed chunk is never
     * touched. Returns how many chunks were rescued.
     */
    fun recoverOrphans(): Int = synchronized(LOCK) {
        val claimed = active?.absolutePath
        val partials = liveDir.listFiles { file -> file.isFile && ChunkNaming.isPartialChunk(file.name) }.orEmpty()
        var rescued = 0
        for (partial in partials) {
            if (partial.absolutePath == claimed) continue
            val finalName = ChunkNaming.finalNameOf(partial.name)
            val scan = runCatching { partial.inputStream().buffered().use(Adts::scan) }.getOrNull()
            if (scan == null || scan.frames == 0L) {
                partial.delete()
                File(liveDir, ChunkNaming.metaName(finalName)).delete()
                continue
            }
            if (scan.validBytes < partial.length()) {
                runCatching { RandomAccessFile(partial, "rw").use { it.setLength(scan.validBytes) } }
            }
            val known = runCatching { File(liveDir, ChunkNaming.metaName(finalName)).readText() }
                .getOrNull()?.let(ChunkMeta::parse)
                ?: ChunkMeta(startedAtMs = ChunkNaming.startMs(finalName) ?: 0L)
            if (moveToOutbox(partial, known.copy(durationMs = scan.durationMs, endCause = "interrupted")) != null) rescued += 1
        }
        // Metadata whose audio is gone (never the claimed chunk's).
        liveDir.listFiles { file -> file.name.endsWith(ChunkNaming.META_SUFFIX) }?.forEach { meta ->
            val partial = File(liveDir, ChunkNaming.partialName(meta.name.removeSuffix(ChunkNaming.META_SUFFIX)))
            if (!partial.exists() && partial.absolutePath != claimed) meta.delete()
        }
        rescued
    }

    /** Newest modification time among orphaned partials: the best estimate of when a dead session last wrote. */
    fun lastOrphanWriteMs(): Long = synchronized(LOCK) {
        val claimed = active?.absolutePath
        liveDir.listFiles { file -> ChunkNaming.isPartialChunk(file.name) }
            ?.filter { it.absolutePath != claimed }
            ?.maxOfOrNull { it.lastModified() } ?: 0L
    }

    private fun writeAtomically(target: File, text: String) {
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, target.name + ".tmp")
        FileOutputStream(temp).use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.fd.sync()
        }
        if (!temp.renameTo(target)) temp.delete()
    }

    private companion object {
        /** One lock for the process: the service, the upload worker and the screen share these folders. */
        val LOCK = Any()

        /** The single chunk a live writer owns. Guarded by [LOCK]; in memory only, so a dead process holds no claim. */
        @Volatile
        var active: File? = null
    }
}
