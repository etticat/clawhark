package ai.etti.clawhark.companion.recorder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecorderPoliciesTest {
    private fun onBattery(percent: Int?) = BatteryReading(percent, charging = false)

    @Test
    fun tiersFollowThresholds() {
        assertEquals(BatteryTier.Normal, BatteryPolicy.tier(onBattery(100)))
        assertEquals(BatteryTier.Normal, BatteryPolicy.tier(onBattery(21)))
        assertEquals(BatteryTier.Low, BatteryPolicy.tier(onBattery(20)))
        assertEquals(BatteryTier.Low, BatteryPolicy.tier(onBattery(11)))
        assertEquals(BatteryTier.Saver, BatteryPolicy.tier(onBattery(10)))
        assertEquals(BatteryTier.Saver, BatteryPolicy.tier(onBattery(6)))
        assertEquals(BatteryTier.Critical, BatteryPolicy.tier(onBattery(5)))
        assertEquals(BatteryTier.Critical, BatteryPolicy.tier(onBattery(0)))
    }

    @Test
    fun chargingPhoneIsNeverLimited() {
        assertEquals(BatteryTier.Normal, BatteryPolicy.tier(BatteryReading(2, charging = true)))
        assertEquals(BatteryTier.Normal, BatteryPolicy.tier(BatteryReading(2, charging = true), BatteryTier.Critical))
    }

    @Test
    fun unknownLevelIsNotTreatedAsEmpty() {
        assertEquals(BatteryTier.Normal, BatteryPolicy.tier(onBattery(null)))
        assertEquals(BatteryTier.Normal, BatteryPolicy.tier(onBattery(null), BatteryTier.Saver))
    }

    @Test
    fun tierDoesNotFlapAtAThreshold() {
        // Dropped to 20, then the gauge reports 21 and 22: still Low. 23 clears it.
        assertEquals(BatteryTier.Low, BatteryPolicy.tier(onBattery(21), BatteryTier.Low))
        assertEquals(BatteryTier.Low, BatteryPolicy.tier(onBattery(22), BatteryTier.Low))
        assertEquals(BatteryTier.Normal, BatteryPolicy.tier(onBattery(23), BatteryTier.Low))
        assertEquals(BatteryTier.Critical, BatteryPolicy.tier(onBattery(7), BatteryTier.Critical))
        assertEquals(BatteryTier.Saver, BatteryPolicy.tier(onBattery(8), BatteryTier.Critical))
        // Getting worse is immediate.
        assertEquals(BatteryTier.Critical, BatteryPolicy.tier(onBattery(5), BatteryTier.Low))
    }

    @Test
    fun criticalStopsUnlessTheUserInsists() {
        assertTrue(BatteryPolicy.mustStop(BatteryTier.Critical, userOverride = false))
        assertFalse(BatteryPolicy.mustStop(BatteryTier.Critical, userOverride = true))
        assertFalse(BatteryPolicy.mustStop(BatteryTier.Saver, userOverride = false))
    }

    @Test
    fun chunksShortenWhenBatteryIsNearlyGone() {
        assertEquals(15 * 60_000L, BatteryPolicy.chunkMs(BatteryTier.Normal))
        assertEquals(15 * 60_000L, BatteryPolicy.chunkMs(BatteryTier.Low))
        assertEquals(5 * 60_000L, BatteryPolicy.chunkMs(BatteryTier.Saver))
        assertEquals(5 * 60_000L, BatteryPolicy.chunkMs(BatteryTier.Critical))
    }

    /** Drive documents 5 MB as the ceiling for a single-request multipart upload. */
    @Test
    fun fullChunkFitsDriveMultipartLimit() {
        val bytes = RecorderFormat.BYTES_PER_SECOND * (RecorderFormat.CHUNK_MS / 1000)
        assertTrue("chunk is $bytes bytes", bytes < 5L * 1024 * 1024)
        assertTrue(bytes > 3L * 1024 * 1024)
    }

    @Test
    fun storageTiers() {
        val mb = StoragePolicy.MB
        assertEquals(StorageTier.Ok, StoragePolicy.tier(200 * mb))
        assertEquals(StorageTier.Low, StoragePolicy.tier(200 * mb - 1))
        assertEquals(StorageTier.Low, StoragePolicy.tier(25 * mb))
        assertEquals(StorageTier.Full, StoragePolicy.tier(25 * mb - 1))
        assertTrue(StoragePolicy.canStart(50 * mb))
        assertFalse(StoragePolicy.canStart(50 * mb - 1))
    }

    @Test
    fun startThresholdLeavesRealRecordingTime() {
        assertTrue(StoragePolicy.hoursLeft(StoragePolicy.START_MIN_BYTES) > 1.5)
        assertEquals(0.0, StoragePolicy.hoursLeft(0), 0.0)
        // A gigabyte is roughly three days.
        assertTrue(StoragePolicy.hoursLeft(1024 * StoragePolicy.MB) > 60)
    }

    @Test
    fun pcmStats() {
        val silence = ShortArray(1600)
        assertTrue(Pcm.analyze(silence, silence.size).allZero)
        assertEquals(0f, Pcm.meterLevel(0.0), 0f)

        val quiet = ShortArray(1600) { if (it % 2 == 0) 1 else -1 }
        val stats = Pcm.analyze(quiet, quiet.size)
        assertFalse("one LSB of noise is not digital silence", stats.allZero)
        assertEquals(1, stats.peak)

        val loud = ShortArray(1600) { if (it % 2 == 0) Short.MAX_VALUE else Short.MIN_VALUE }
        assertEquals(1f, Pcm.meterLevel(Pcm.analyze(loud, loud.size).rms), 0.001f)
        assertEquals(32768, Pcm.analyze(loud, loud.size).peak)
        assertTrue(Pcm.analyze(silence, 0).allZero)
        // Only the counted part of the buffer is examined.
        val tail = ShortArray(10).also { it[9] = 500 }
        assertTrue(Pcm.analyze(tail, 9).allZero)
    }
}
