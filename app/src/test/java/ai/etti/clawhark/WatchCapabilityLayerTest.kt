package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchCapabilityLayerTest {
    @Test
    fun samsungIbiProfileMarksHrvExpectedWhenTrackerStarted() {
        val profile = WatchCapabilityLayer.profile(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                micFields = capturingMic(),
                uploadFields = StatusUploadFields(driveLastSuccess = true),
                watchIdentity = StatusWatchIdentity(
                    watchManufacturer = "samsung",
                    watchModel = "SM-R920",
                    androidSdkInt = 34
                ),
                extendedHealthFields = StatusExtendedHealthFields(
                    samsungHealthSensorSdkAvailable = true,
                    samsungHeartRateTrackerStarted = true
                ),
                appFields = StatusAppFields(
                    watchfacePackageInstalled = true,
                    watchfaceVersionAligned = true
                )
            )
        )

        assertEquals(WatchFamily.Samsung, profile.family)
        assertEquals(CapabilityState.Proven, profile.microphone)
        assertEquals(CapabilityState.Proven, profile.driveSync)
        assertEquals(CapabilityState.Expected, profile.liveHrv)
        assertEquals(CapabilityState.Proven, profile.driveBackgroundImages)
    }

    @Test
    fun pixelWithoutHeartbeatSensorMarksLiveHrvUnavailable() {
        val profile = WatchCapabilityLayer.profile(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                watchIdentity = StatusWatchIdentity(
                    watchManufacturer = "Google",
                    watchModel = "Pixel Watch 3",
                    androidSdkInt = 35
                ),
                healthCapabilityFields = StatusHealthCapabilityFields(
                    rawHeartBeatSensorAvailable = false
                )
            )
        )

        assertEquals(WatchFamily.Pixel, profile.family)
        assertEquals(CapabilityState.Unavailable, profile.liveHrv)
    }

    @Test
    fun samsungPolicyErrorIsCapabilityBlocker() {
        val profile = WatchCapabilityLayer.profile(
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                watchIdentity = StatusWatchIdentity(watchManufacturer = "samsung"),
                extendedHealthFields = StatusExtendedHealthFields(
                    samsungHealthConnectionErrorName = "sdk_policy_error"
                )
            )
        )

        assertEquals(CapabilityState.Blocked, profile.liveHrv)
        assertTrue(profile.blockers.contains("samsung_sdk_policy_error"))
    }

    private fun capturingMic() = StatusMicFields(
        recorderServiceRecording = true,
        audioRecordRecordingState = 3,
        audioRecordActive = true,
        micHardwareActive = true,
        micSessionPresent = true,
        micSessionActive = true
    )
}

