package ai.etti.clawhark

import ai.etti.clawhark.link.WatchReply
import ai.etti.clawhark.link.WatchRequest
import ai.etti.clawhark.link.WatchSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneLinkHandlerTest {
    private class FakeEffects(
        var recorderEnabled: Boolean = true,
        var micStartAllowed: Boolean = true,
        var serviceReachable: Boolean = true
    ) : PhoneLinkHandler.Effects {
        val calls = mutableListOf<String>()
        override fun snapshot() = WatchSnapshot(recorderEnabled = recorderEnabled)
        override fun isRecorderEnabled() = recorderEnabled
        override fun enableRecorder(): Boolean {
            calls += "enable"
            recorderEnabled = true
            return micStartAllowed
        }
        override fun disableRecorder() { calls += "disable"; recorderEnabled = false }
        override fun setHealthMonitoring(enabled: Boolean) { calls += "health=$enabled" }
        override fun setUploadWifiOnly(wifiOnly: Boolean) { calls += "wifi=$wifiOnly" }
        override fun setDiagnosticsUpload(enabled: Boolean) { calls += "diagnostics=$enabled" }
        override fun setPhoneRelay(enabled: Boolean) { calls += "relay=$enabled" }
        override fun setPauseWhenNotWorn(enabled: Boolean) { calls += "pause:$enabled" }
        override fun adoptDriveToken(refreshToken: String, clientId: String?, clientSecret: String?) {
            calls += "adopt=$refreshToken" + (clientId?.let { "@$it" } ?: "")
        }
        override fun unlinkDrive() { calls += "unlink" }
        override fun uploadNow(): Boolean { calls += "upload"; return serviceReachable }
        override fun refreshAgentFace(): Boolean { calls += "face"; return serviceReachable }
        var driveLinked = true
        override fun driveCredentials(): WatchReply.DriveCredentials? {
            calls += "share"
            return if (driveLinked) WatchReply.DriveCredentials("tok", null, null) else null
        }
    }

    private fun run(effects: FakeEffects, request: WatchRequest): WatchReply =
        WatchReply.decode(PhoneLinkHandler(effects).handle(request.encode()))!!

    @Test
    fun malformedRequestHasNoSideEffects() {
        val effects = FakeEffects()
        val reply = WatchReply.decode(PhoneLinkHandler(effects).handle("garbage".toByteArray()))!!
        assertFalse(reply.ok)
        assertEquals(WatchReply.NOTE_BAD_REQUEST, reply.note)
        assertNull(reply.snapshot)
        assertTrue(effects.calls.isEmpty())
    }

    @Test
    fun statusIsReadOnly() {
        val effects = FakeEffects()
        val reply = run(effects, WatchRequest.GetStatus)
        assertTrue(reply.ok)
        assertTrue(effects.calls.isEmpty())
        assertEquals(true, reply.snapshot?.recorderEnabled)
    }

    @Test
    fun settingsOnlyTouchWhatWasSent() {
        val effects = FakeEffects()
        run(effects, WatchRequest.UpdateSettings(uploadWifiOnly = true))
        assertEquals(listOf("wifi=true"), effects.calls)
    }

    @Test
    fun recordingOnlySwitchesReachTheWatchWithoutTouchingTheRecorder() {
        val effects = FakeEffects()
        run(effects, WatchRequest.UpdateSettings(healthMonitoringEnabled = false, diagnosticsUploadEnabled = false))
        run(effects, WatchRequest.UpdateSettings(phoneRelayEnabled = false))
        assertEquals(listOf("diagnostics=false", "health=false", "relay=false"), effects.calls)
        assertTrue(effects.recorderEnabled)
    }

    @Test
    fun disablingRecorderIsAppliedOnceAndReflectedInReply() {
        val effects = FakeEffects(recorderEnabled = true)
        val reply = run(effects, WatchRequest.UpdateSettings(recorderEnabled = false))
        assertEquals(listOf("disable"), effects.calls)
        assertEquals(false, reply.snapshot?.recorderEnabled)
        run(effects, WatchRequest.UpdateSettings(recorderEnabled = false))
        assertEquals(listOf("disable"), effects.calls)
    }

    @Test
    fun enablingAlreadyEnabledRecorderDoesNothing() {
        val effects = FakeEffects(recorderEnabled = true)
        val reply = run(effects, WatchRequest.UpdateSettings(recorderEnabled = true))
        assertTrue(effects.calls.isEmpty())
        assertNull(reply.note)
    }

    @Test
    fun enableThatCannotStartMicAsksUserToOpenWatchApp() {
        val effects = FakeEffects(recorderEnabled = false, micStartAllowed = false)
        val reply = run(effects, WatchRequest.UpdateSettings(recorderEnabled = true))
        assertTrue(reply.ok)
        assertEquals(WatchReply.NOTE_OPEN_WATCH_APP, reply.note)
    }

    @Test
    fun driveLinkAndUnlinkReachEffects() {
        val effects = FakeEffects()
        run(effects, WatchRequest.LinkDrive("tok"))
        run(effects, WatchRequest.LinkDrive("tok2", "web-client", "secret"))
        run(effects, WatchRequest.UnlinkDrive)
        assertEquals(listOf("adopt=tok", "adopt=tok2@web-client", "unlink"), effects.calls)
    }

    @Test
    fun sharingDriveReturnsCredentialsOnlyWhenLinkedAndOnlyForThatRequest() {
        val linked = run(FakeEffects(), WatchRequest.ShareDrive)
        assertTrue(linked.ok)
        assertEquals("tok", linked.drive?.refreshToken)
        val unlinked = run(FakeEffects().apply { driveLinked = false }, WatchRequest.ShareDrive)
        assertFalse(unlinked.ok)
        assertNull(unlinked.drive)
        // No other request may ever carry credentials back.
        assertNull(run(FakeEffects(), WatchRequest.GetStatus).drive)
        assertNull(run(FakeEffects(), WatchRequest.UploadNow).drive)
    }

    @Test
    fun uploadNowReportsUnreachableService() {
        val reply = run(FakeEffects(serviceReachable = false), WatchRequest.UploadNow)
        assertFalse(reply.ok)
        assertEquals(WatchReply.NOTE_OPEN_WATCH_APP, reply.note)
        assertTrue(run(FakeEffects(), WatchRequest.RefreshAgentFace).ok)
    }
}
