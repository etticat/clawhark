package ai.etti.clawhark.companion.ui

import ai.etti.clawhark.link.WatchSnapshot
import org.junit.Assert.assertEquals
import org.junit.Test

class WatchSelectionTest {
    private val galaxy = WatchUi(WatchStage.Installed, "Galaxy", "galaxy", WatchSnapshot(batteryCharging = true), true)
    private val pixel = WatchUi(WatchStage.Installed, "Pixel", "pixel", WatchSnapshot(recording = true), true)

    @Test fun automaticFollowsActualCaptureAcrossSwaps() {
        assertEquals(pixel, selectDisplayedWatch(listOf(galaxy, pixel), null, galaxy.nodeId))
        val galaxyRecording = galaxy.copy(snapshot = WatchSnapshot(recording = true))
        val pixelCharging = pixel.copy(snapshot = WatchSnapshot(batteryCharging = true))
        assertEquals(galaxyRecording, selectDisplayedWatch(listOf(galaxyRecording, pixelCharging), null, pixel.nodeId))
    }

    @Test fun explicitSelectionAllowsManagingTheChargingWatch() {
        assertEquals(galaxy, selectDisplayedWatch(listOf(pixel, galaxy), galaxy.nodeId, pixel.nodeId))
    }

    @Test fun missingPinnedWatchNeverRetargetsControls() {
        assertEquals(WatchStage.NoWatch, selectDisplayedWatch(listOf(pixel), galaxy.nodeId, null)?.stage)
    }

    @Test fun offlineCachedRecordingLosesToLiveWatch() {
        val offline = pixel.copy(reachable = false)
        assertEquals(galaxy, selectDisplayedWatch(listOf(offline, galaxy), null, pixel.nodeId))
    }
}
