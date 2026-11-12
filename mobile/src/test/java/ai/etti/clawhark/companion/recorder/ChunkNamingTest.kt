package ai.etti.clawhark.companion.recorder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class ChunkNamingTest {
    private val berlin = TimeZone.getTimeZone("Europe/Berlin")

    private fun at(zone: TimeZone, y: Int, mo: Int, d: Int, h: Int, mi: Int, s: Int, ms: Int): Long =
        Calendar.getInstance(zone).apply {
            clear()
            set(y, mo - 1, d, h, mi, s)
            set(Calendar.MILLISECOND, ms)
        }.timeInMillis

    private val sample = at(berlin, 2026, 11, 12, 14, 3, 22, 123)

    @Test
    fun nameIsLocalTimeWithPhoneMarker() {
        assertEquals("chunk_2026-11-12_14-03-22_123_phone.aac", ChunkNaming.fileName(sample, berlin))
    }

    /** The exact patterns the agent-side scripts use; if these stop matching, uploads go unseen. */
    @Test
    fun nameSatisfiesPullAndTranscribeScripts() {
        val name = ChunkNaming.fileName(sample, berlin)
        // scripts/pull.sh and watch_pull.sh: [[ "$FILENAME" =~ \.(m4a|wav|aac)$ ]]
        assertTrue(Regex("""\.(m4a|wav|aac)$""").containsMatchIn(name))
        // scripts/pull.sh date folder: grep -oE '[0-9]{4}-[0-9]{2}-[0-9]{2}' | head -1
        assertEquals("2026-11-12", Regex("""[0-9]{4}-[0-9]{2}-[0-9]{2}""").find(name)?.value)
        // scripts/transcribe.py: AUDIO_PATTERNS "chunk_*.aac"
        assertTrue(name.startsWith("chunk_") && name.endsWith(".aac"))
        // scripts/transcribe.py: CHUNK_TIMESTAMP_RE.search(path.stem), then strptime("%Y-%m-%d_%H-%M-%S")
        val stem = name.substringBeforeLast('.')
        val stamp = Regex("""chunk_(\d{4}-\d{2}-\d{2}_\d{2}-\d{2}-\d{2})""").find(stem)?.groupValues?.get(1)
        assertEquals("2026-11-12_14-03-22", stamp)
        // The phone's DriveClient overview looks for "name contains 'chunk_'".
        assertTrue(name.contains("chunk_"))
    }

    @Test
    fun remotePathMatchesWatchConvention() {
        assertEquals("ClawHark/chunk_2026-11-12_14-03-22_123_phone.aac", ChunkNaming.remotePath(ChunkNaming.fileName(sample, berlin)))
    }

    @Test
    fun startTimeRoundTrips() {
        val name = ChunkNaming.fileName(sample, berlin)
        assertEquals(sample, ChunkNaming.startMs(name, berlin))
        assertEquals(sample, ChunkNaming.startMs(ChunkNaming.partialName(name), berlin))
        assertNull(ChunkNaming.startMs("chunk_2026-11-12_14-03-22_123.m4a", berlin))
        assertNull(ChunkNaming.startMs("notes.txt", berlin))
    }

    @Test
    fun partialAndFinalNamesAreDistinguished() {
        val name = ChunkNaming.fileName(sample, berlin)
        val partial = ChunkNaming.partialName(name)
        assertTrue(ChunkNaming.isFinalChunk(name))
        assertFalse(ChunkNaming.isFinalChunk(partial))
        assertTrue(ChunkNaming.isPartialChunk(partial))
        assertFalse(ChunkNaming.isPartialChunk(name))
        assertEquals(name, ChunkNaming.finalNameOf(partial))
        // A partial must never look uploadable to the pull scripts' extension filter.
        assertFalse(Regex("""\.(m4a|wav|aac)$""").containsMatchIn(partial))
        // Watch files are not ours.
        assertFalse(ChunkNaming.isFinalChunk("chunk_2026-11-12_14-03-22_123.m4a"))
    }

    @Test
    fun clockJumpingBackNeverReusesAName() {
        val taken = mutableSetOf<String>()
        repeat(5) {
            val name = ChunkNaming.uniqueFileName(sample, berlin) { it in taken }
            assertTrue(taken.add(name))
            assertTrue(ChunkNaming.isFinalChunk(name))
        }
        assertEquals(
            listOf(123, 124, 125, 126, 127),
            taken.sorted().map { it.substringAfterLast("22_").substringBefore("_phone").toInt() }
        )
    }

    @Test
    fun namesSortChronologically() {
        val earlier = ChunkNaming.fileName(sample, berlin)
        val later = ChunkNaming.fileName(sample + 15 * 60_000L, berlin)
        assertTrue(earlier < later)
        assertNotEquals(earlier, later)
    }

    @Test
    fun timezoneOnlyChangesTheLocalStamp() {
        val tokyo = TimeZone.getTimeZone("Asia/Tokyo")
        assertEquals("chunk_2026-11-12_22-03-22_123_phone.aac", ChunkNaming.fileName(sample, tokyo))
    }
}
