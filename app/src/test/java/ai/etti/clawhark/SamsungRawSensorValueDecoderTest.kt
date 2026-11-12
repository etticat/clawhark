package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SamsungRawSensorValueDecoderTest {
    @Test
    fun decodesGalaxyWatchHrRawPackedValuesAs24BitCounts() {
        val values = intArrayOf(
            0x0028a692,
            0x00222aa7,
            0x00778969,
            0x0089ffa5,
            0x00200000
        ).map { java.lang.Float.intBitsToFloat(it) }.toFloatArray()

        val decoded = SamsungRawSensorValueDecoder.decode(values, "com.samsung.sensor.hr_raw")

        assertEquals("packed_raw_24bit_counts", decoded.decodedKind)
        assertEquals(
            listOf(0x0028a692, 0x00222aa7, 0x00778969, 0x0089ffa5, 0x00200000),
            decoded.packed24BitCounts
        )
        assertEquals(
            listOf(2664082L, 2239143L, 7833961L, 9043877L, 2097152L),
            decoded.rawUnsignedIntBits
        )
    }

    @Test
    fun leavesNormalHeartRateFloatsUndecoded() {
        val decoded = SamsungRawSensorValueDecoder.decode(floatArrayOf(66f, 67f), "android.sensor.heart_rate")

        assertNull(decoded.decodedKind)
        assertEquals(emptyList<Int>(), decoded.packed24BitCounts)
    }
}
