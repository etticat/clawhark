package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioPcmReadPolicyTest {
    @Test
    fun alignedByteCountKeepsOnlyCompletePcm16Frames() {
        assertEquals(0, AudioPcmReadPolicy.alignedByteCount(-1))
        assertEquals(0, AudioPcmReadPolicy.alignedByteCount(0))
        assertEquals(0, AudioPcmReadPolicy.alignedByteCount(1))
        assertEquals(2, AudioPcmReadPolicy.alignedByteCount(2))
        assertEquals(2, AudioPcmReadPolicy.alignedByteCount(3))
        assertEquals(320_000, AudioPcmReadPolicy.alignedByteCount(320_000))
    }

    @Test
    fun partialFrameDetectionIsOnlyForPositiveOddReads() {
        assertFalse(AudioPcmReadPolicy.hasPartialFrame(-1))
        assertFalse(AudioPcmReadPolicy.hasPartialFrame(0))
        assertTrue(AudioPcmReadPolicy.hasPartialFrame(1))
        assertFalse(AudioPcmReadPolicy.hasPartialFrame(2))
        assertTrue(AudioPcmReadPolicy.hasPartialFrame(3))
    }

    @Test
    fun diagnosticAmplitudeSamplesSparselyWithoutChangingPcmRetention() {
        val pcm = byteArrayOf(
            0x10, 0x00,
            0x20, 0x00,
            0x30, 0x00,
            0x40, 0x00,
            0x00, 0x40
        )

        assertEquals(16_384, AudioPcmReadPolicy.diagnosticMaxAmplitude(pcm, pcm.size, strideFrames = 4))
        assertEquals(16_384, AudioPcmReadPolicy.diagnosticMaxAmplitude(pcm, pcm.size, strideFrames = 1))
        assertEquals(pcm.size, AudioPcmReadPolicy.alignedByteCount(pcm.size))
    }
}
