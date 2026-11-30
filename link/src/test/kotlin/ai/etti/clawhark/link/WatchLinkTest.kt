package ai.etti.clawhark.link

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchLinkTest {
    private fun roundTrip(request: WatchRequest) = WatchRequest.decode(request.encode())

    @Test
    fun everyRequestSurvivesARoundTrip() {
        val requests = listOf(
            WatchRequest.GetStatus,
            WatchRequest.UpdateSettings(recorderEnabled = false),
            WatchRequest.UpdateSettings(healthMonitoringEnabled = true, uploadWifiOnly = false),
            WatchRequest.UpdateSettings(diagnosticsUploadEnabled = false),
            WatchRequest.UpdateSettings(pauseWhenNotWorn = true),
            WatchRequest.UpdateSettings(pauseWhenNotWorn = false),
            WatchRequest.UpdateSettings(phoneRelayEnabled = false, healthMonitoringEnabled = false),
            WatchRequest.LinkDrive("1//0abc-DEF_123"),
            WatchRequest.LinkDrive("1//0abc", "123-web.apps.googleusercontent.com", "GOCSPX-x"),
            WatchRequest.LinkDrive("1//0abc", "123-android.apps.googleusercontent.com", null),
            WatchRequest.UnlinkDrive,
            WatchRequest.UploadNow,
            WatchRequest.RefreshAgentFace,
            WatchRequest.ShareDrive
        )
        requests.forEach { assertEquals(it, roundTrip(it)) }
    }

    @Test
    fun settingsRequestKeepsUntouchedSettingsNull() {
        val decoded = roundTrip(WatchRequest.UpdateSettings(uploadWifiOnly = true)) as WatchRequest.UpdateSettings
        assertNull(decoded.recorderEnabled)
        assertNull(decoded.healthMonitoringEnabled)
        assertEquals(true, decoded.uploadWifiOnly)
    }

    @Test
    fun malformedRequestsAreRejected() {
        assertNull(WatchRequest.decode(null))
        assertNull(WatchRequest.decode(ByteArray(0)))
        assertNull(WatchRequest.decode("not json".toByteArray()))
        assertNull(WatchRequest.decode("""{"v":1,"op":"format_watch"}""".toByteArray()))
        assertNull(WatchRequest.decode("""{"v":99,"op":"status"}""".toByteArray()))
        assertNull(WatchRequest.decode("""{"op":"status"}""".toByteArray()))
        assertNull(WatchRequest.decode(ByteArray(WatchLink.MAX_REQUEST_BYTES + 1) { ' '.code.toByte() }))
    }

    @Test
    fun settingsRequestThatChangesNothingIsRejected() {
        assertNull(WatchRequest.decode("""{"v":1,"op":"settings"}""".toByteArray()))
        // Non-boolean values must not be coerced into a recorder toggle.
        assertNull(WatchRequest.decode("""{"v":1,"op":"settings","recorder_enabled":"false"}""".toByteArray()))
    }

    @Test
    fun linkDriveRejectsBlankOrSuspiciousTokens() {
        assertNull(WatchRequest.decode("""{"v":1,"op":"link_drive"}""".toByteArray()))
        assertNull(WatchRequest.decode("""{"v":1,"op":"link_drive","refresh_token":"  "}""".toByteArray()))
        assertNull(WatchRequest.decode("""{"v":1,"op":"link_drive","refresh_token":"a b"}""".toByteArray()))
        assertNull(WatchRequest.decode(WatchRequest.LinkDrive("x".repeat(2049)).encode()))
    }

    @Test
    fun linkDriveNeverDropsAnUnusableClientSilently() {
        assertNull(WatchRequest.decode("""{"v":1,"op":"link_drive","refresh_token":"t","client_id":"a b"}""".toByteArray()))
        assertNull(WatchRequest.decode("""{"v":1,"op":"link_drive","refresh_token":"t","client_id":""}""".toByteArray()))
        // A secret without a client id is meaningless and is ignored.
        assertEquals(
            WatchRequest.LinkDrive("t"),
            WatchRequest.decode("""{"v":1,"op":"link_drive","refresh_token":"t","client_secret":"s"}""".toByteArray())
        )
    }

    @Test
    fun replyRoundTripsSnapshotIncludingNulls() {
        val snapshot = WatchSnapshot(
            appVersionName = "1.4.0",
            recorderEnabled = true,
            pauseWhenNotWorn = true,
            capturePauseReason = "charging",
            recording = true,
            recordingStartedMs = 1_700_000_000_000,
            pendingChunks = 3,
            lastUploadCompletedMs = 1_700_000_100_000,
            driveLinked = true,
            driveAccountEmail = null,
            healthMonitoringEnabled = false,
            uploadWifiOnly = true,
            diagnosticsUploadEnabled = false,
            phoneRelayEnabled = false,
            disclosureAccepted = true,
            batteryLevel = null,
            batteryCharging = true,
            watchfaceInstalled = true,
            statusTimestampMs = 1_700_000_200_000
        )
        val decoded = WatchReply.decode(WatchReply(ok = true, snapshot = snapshot).encode())
        assertEquals(WatchReply(ok = true, note = null, snapshot = snapshot), decoded)

        val withValues = snapshot.copy(driveAccountEmail = "me@example.com", batteryLevel = 0)
        assertEquals(withValues, WatchReply.decode(WatchReply(true, "n", withValues).encode())?.snapshot)
    }

    @Test
    fun replyWithoutSnapshotAndGarbageReplies() {
        val decoded = WatchReply.decode(WatchReply(ok = false, note = WatchReply.NOTE_BAD_REQUEST).encode())
        assertEquals(false, decoded?.ok)
        assertEquals(WatchReply.NOTE_BAD_REQUEST, decoded?.note)
        assertNull(decoded?.snapshot)
        assertNull(WatchReply.decode("{}".toByteArray()))
        assertNull(WatchReply.decode(null))
    }

    @Test
    fun snapshotDefaultsAreSafeForOlderWatches() {
        val snapshot = WatchSnapshot.fromJson(org.json.JSONObject("{}"))
        assertTrue(snapshot.healthMonitoringEnabled)
        // A watch too old to report these is uploading diagnostics and has no relay to disable.
        assertTrue(snapshot.diagnosticsUploadEnabled)
        assertTrue(snapshot.phoneRelayEnabled)
        assertEquals(false, snapshot.driveLinked)
        assertNull(snapshot.batteryLevel)
    }
}
