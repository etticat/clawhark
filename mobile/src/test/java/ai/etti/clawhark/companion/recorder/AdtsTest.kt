package ai.etti.clawhark.companion.recorder

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class AdtsTest {
    private fun frame(payload: Int, fill: Byte = 0x55): ByteArray =
        Adts.header(payload, 16_000, 1) + ByteArray(payload) { fill }

    private fun scan(bytes: ByteArray) = Adts.scan(ByteArrayInputStream(bytes))

    /** ffmpeg writes `ff f1 60 40 27 ff fc` for a 319-byte AAC-LC 16 kHz mono frame. */
    @Test
    fun headerMatchesFfmpegByteForByte() {
        val expected = byteArrayOf(0xFF.toByte(), 0xF1.toByte(), 0x60, 0x40, 0x27, 0xFF.toByte(), 0xFC.toByte())
        assertArrayEquals(expected, Adts.header(319 - Adts.HEADER_BYTES, 16_000, 1))
    }

    @Test
    fun headerEncodesLengthAcrossAllThreeBytes() {
        for (payload in listOf(0, 1, 249, 250, 2041, 4096, Adts.MAX_FRAME_BYTES - Adts.HEADER_BYTES)) {
            val result = scan(frame(payload))
            assertEquals(1, result.frames)
            assertEquals((payload + Adts.HEADER_BYTES).toLong(), result.validBytes)
            assertEquals(16_000, result.sampleRate)
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun oversizedFrameIsRejected() {
        Adts.header(Adts.MAX_FRAME_BYTES, 16_000, 1)
    }

    @Test
    fun realFfmpegFileScansCompletely() {
        val bytes = javaClass.getResourceAsStream("/adts_1s_16k_mono.bin")!!.readBytes()
        val result = scan(bytes)
        assertEquals(bytes.size.toLong(), result.validBytes)
        assertEquals(16_000, result.sampleRate)
        // One second at 16 kHz is 15.6 frames of 1024 samples, plus encoder priming.
        assertTrue("frames=${result.frames}", result.frames in 15..18)
        assertTrue(result.durationMs in 960..1152)
    }

    /** Re-derive every header of a real ffmpeg file from its payload length alone. */
    @Test
    fun everyHeaderOfARealFileIsReproduced() {
        val bytes = javaClass.getResourceAsStream("/adts_1s_16k_mono.bin")!!.readBytes()
        var offset = 0
        var frames = 0
        while (offset < bytes.size) {
            val length = ((bytes[offset + 3].toInt() and 0x3) shl 11) or
                ((bytes[offset + 4].toInt() and 0xFF) shl 3) or
                ((bytes[offset + 5].toInt() and 0xE0) shr 5)
            assertArrayEquals(
                bytes.copyOfRange(offset, offset + Adts.HEADER_BYTES),
                Adts.header(length - Adts.HEADER_BYTES, 16_000, 1)
            )
            offset += length
            frames += 1
        }
        assertEquals(bytes.size, offset)
        assertEquals(scan(bytes).frames, frames.toLong())
    }

    @Test
    fun fileCutMidFrameKeepsEveryWholeFrame() {
        val whole = frame(200) + frame(210) + frame(190)
        val cut = whole.copyOf(whole.size - 37)
        val result = scan(cut)
        assertEquals(2, result.frames)
        assertEquals((207 + 217).toLong(), result.validBytes)
        assertEquals(128, result.durationMs)
    }

    @Test
    fun fileCutMidHeaderKeepsEveryWholeFrame() {
        val cut = frame(200) + Adts.header(200, 16_000, 1).copyOf(4)
        assertEquals(1, scan(cut).frames)
        assertEquals(207, scan(cut).validBytes)
    }

    /** After power loss a filesystem can leave a tail of zeros or stale blocks. */
    @Test
    fun garbageTailIsNotCounted() {
        val good = frame(200) + frame(200)
        assertEquals(good.size.toLong(), scan(good + ByteArray(4096)).validBytes)
        assertEquals(good.size.toLong(), scan(good + ByteArray(500) { 0x7F }).validBytes)
    }

    @Test
    fun emptyAndForeignFilesHaveNoFrames() {
        assertEquals(0, scan(ByteArray(0)).frames)
        assertEquals(0, scan("RIFF....WAVEfmt ".toByteArray()).frames)
        assertEquals(0, scan(ByteArray(3)).validBytes)
    }

    @Test
    fun realFileTruncatedAnywhereStillScansToAFrameBoundary() {
        val bytes = javaClass.getResourceAsStream("/adts_1s_16k_mono.bin")!!.readBytes()
        val full = scan(bytes)
        for (cutAt in listOf(1, 6, 7, 100, bytes.size / 2, bytes.size - 1)) {
            val result = scan(bytes.copyOf(cutAt))
            assertTrue(result.validBytes <= cutAt)
            assertTrue(result.frames < full.frames)
            // Whatever survives must itself be a clean file.
            assertEquals(result.frames, scan(bytes.copyOf(result.validBytes.toInt())).frames)
        }
    }

    @Test
    fun sampleRateIndexCoversSpeechRates() {
        assertEquals(8, Adts.sampleRateIndex(16_000))
        assertEquals(3, Adts.sampleRateIndex(48_000))
    }
}
