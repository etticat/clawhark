package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WatchCapturePauseTest {
    @Test fun configuredWatchPausesOnChargerEvenIfSensorStillSaysWorn() {
        assertEquals("charging", watchCapturePause(enabled = true, docked = true, worn = true))
    }

    @Test fun offWristOrAwaitingAnAvailableSensorPausesCapture() {
        assertEquals("off_wrist", watchCapturePause(enabled = true, docked = false, worn = false))
        assertEquals("checking_wrist", watchCapturePause(enabled = true, docked = false, worn = null, sensorAvailable = true))
    }

    @Test fun wornWatchOrUndockedWatchWithoutSensorCanRecord() {
        assertNull(watchCapturePause(enabled = true, docked = false, worn = true, sensorAvailable = true))
        assertNull(watchCapturePause(enabled = true, docked = false, worn = null))
    }

    @Test fun singleWatchBehaviourRemainsTheDefault() {
        assertNull(watchCapturePause(enabled = false, docked = true, worn = false))
    }
    @Test fun sleepPauseWorksIndependentlyOfWatchSwapMode() {
        assertEquals("asleep", watchCapturePause(enabled = false, docked = false, worn = true, pauseForSleep = true))
        assertNull(watchCapturePause(enabled = true, docked = false, worn = true, pauseForSleep = false))
    }

    @Test fun anOffWristOrChargingWatchStaysPausedAfterWake() {
        assertEquals("charging", watchCapturePause(enabled = true, docked = true, worn = true, pauseForSleep = true))
        assertEquals("off_wrist", watchCapturePause(enabled = true, docked = false, worn = false, pauseForSleep = false))
    }
}
