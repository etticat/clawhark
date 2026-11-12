package ai.etti.clawhark.companion.recorder

import ai.etti.clawhark.companion.recorder.upload.UploadBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class RecorderPresenterTest {
    private val utc = TimeZone.getTimeZone("UTC")
    private val noon = 12 * 3_600_000L // 12:00:00 UTC on day zero

    /** A phone that is set up and idle: consent given, mic granted, Drive linked, healthy battery. */
    private val ready = RecorderInputs(
        battery = BatteryReading(80, false),
        freeBytes = 10_000 * StoragePolicy.MB,
        consentAccepted = true,
        mic = MicPermission.Granted,
        driveLinked = true,
        nowMs = noon,
        nowElapsedMs = 1_000_000,
        zone = utc
    )

    private fun session(phase: Phase, machine: MachineState = MachineState(phase)) = RecorderSnapshot(
        machine = machine.copy(phase = phase),
        sessionId = "s1",
        startedAtMs = noon - 723_000,
        startedAtElapsedMs = 1_000_000 - 723_000
    )

    private fun ui(input: RecorderInputs) = RecorderPresenter.present(input)
    private fun RecorderUi.kinds() = notices.map { it.kind }

    @Test
    fun idleAndReady() {
        val ui = ui(ready)
        assertEquals("Standing by", ui.hero.label)
        assertEquals(HeroDial.Idle, ui.hero.dial)
        assertEquals(Primary(PrimaryAction.Start, "Start recording"), ui.primary)
        assertTrue(ui.notices.isEmpty())
        assertFalse(ui.hero.meter)
    }

    @Test
    fun firstRunStillOffersOneObviousAction() {
        val ui = ui(ready.copy(consentAccepted = false, mic = MicPermission.NotAsked, driveLinked = false))
        assertEquals(PrimaryAction.Start, ui.primary.action)
        // Recording works without Drive; the notice says where audio waits.
        val drive = ui.notices.single { it.kind == NoticeKind.DriveNotLinked }
        assertTrue(drive.body.contains("You can record now"))
        assertEquals(NoticeAction.ConnectDrive, drive.action)
    }

    @Test
    fun microphoneDeniedOnceCanBeAskedAgain() {
        val ui = ui(ready.copy(mic = MicPermission.Denied))
        assertEquals(Primary(PrimaryAction.AllowMic, "Allow microphone"), ui.primary)
        assertEquals("Needs you", ui.hero.label)
    }

    @Test
    fun microphoneDeniedForGoodSendsTheUserToSettings() {
        val ui = ui(ready.copy(mic = MicPermission.DeniedForever))
        assertEquals(Primary(PrimaryAction.OpenSettings, "Open settings"), ui.primary)
        assertEquals(HeroDial.Absent, ui.hero.dial)
        assertTrue(ui.hero.detail.contains("blocked"))
    }

    @Test
    fun recordingShowsElapsedTimeAndTheMeter() {
        val ui = ui(ready.copy(snapshot = session(Phase.Recording)))
        assertEquals("Recording", ui.hero.label)
        assertEquals(Tone.Live, ui.hero.tone)
        assertEquals(HeroDial.Live, ui.hero.dial)
        assertEquals("12:03", ui.hero.headline)
        assertTrue(ui.hero.meter)
        assertEquals(Primary(PrimaryAction.Stop, "Stop and upload"), ui.primary)
    }

    @Test
    fun elapsedTimeIgnoresWallClockChanges() {
        // The user flies west and the wall clock jumps back three hours mid-session.
        val ui = ui(ready.copy(snapshot = session(Phase.Recording), nowMs = noon - 3 * 3_600_000L))
        assertEquals("12:03", ui.hero.headline)
    }

    @Test
    fun aCallIsExplainedHonestly() {
        val snapshot = session(Phase.Silenced, MachineState(silenceCause = SilenceCause.PhoneCall)).copy(
            gapSinceElapsedMs = 1_000_000 - 95_000, gapSinceMs = noon - 95_000, callActive = true
        )
        val ui = ui(ready.copy(snapshot = snapshot))
        assertEquals("Paused by call", ui.hero.label)
        assertEquals(HeroDial.Absent, ui.hero.dial)
        assertEquals("1:35", ui.hero.headline)
        assertFalse(ui.hero.meter)
        val notice = ui.notices.single { it.kind == NoticeKind.CallNotRecorded }
        assertEquals("This call is not being recorded", notice.title)
        assertTrue(notice.body.contains("11:58:25"))
        assertTrue(notice.body.contains("restarts by itself"))
        // Stopping must stay possible during a call.
        assertEquals(PrimaryAction.Stop, ui.primary.action)
    }

    @Test
    fun afterTheCallItSaysResumingUntilAudioIsVerified() {
        val snapshot = session(Phase.Silenced, MachineState(silenceCause = SilenceCause.PhoneCall)).copy(
            gapSinceElapsedMs = 900_000, gapSinceMs = noon - 100_000, callActive = false
        )
        assertEquals("Resuming", ui(ready.copy(snapshot = snapshot)).hero.label)
    }

    @Test
    fun silenceWithoutACallDoesNotBlameACall() {
        val snapshot = session(Phase.Silenced, MachineState(silenceCause = SilenceCause.System)).copy(
            gapSinceElapsedMs = 990_000, gapSinceMs = noon - 10_000
        )
        val ui = ui(ready.copy(snapshot = snapshot))
        assertEquals("Mic silenced", ui.hero.label)
        assertEquals(listOf(NoticeKind.SystemSilenced), ui.kinds())
        assertFalse(ui.notices.single().body.contains("call", ignoreCase = true))
    }

    @Test
    fun theGapIsReportedOnceRecordingIsBack() {
        val log = listOf(
            SessionEvent(noon - 500_000, SessionEvent.Kind.SilencedByCall),
            SessionEvent(noon - 108_000, SessionEvent.Kind.Resumed, durationMs = 392_000)
        )
        val ui = ui(ready.copy(snapshot = session(Phase.Recording).copy(log = log)))
        val notice = ui.notices.single { it.kind == NoticeKind.BackAfterGap }
        assertEquals(Tone.Good, notice.tone)
        assertTrue(notice.body, notice.body.contains("from 11:51:40 to 11:58:12 (6 min 32 s)"))
        assertEquals(listOf("Recording again after 6 min 32 s", "Silenced by a phone call"), ui.log.map { it.text })
        assertEquals("11:58:12", ui.log.first().time)

        // Five minutes later the banner has gone; the log line stays.
        val later = ui(ready.copy(snapshot = session(Phase.Recording).copy(log = log), nowMs = noon + 300_000))
        assertFalse(NoticeKind.BackAfterGap in later.kinds())
        assertEquals(2, later.log.size)
    }

    @Test
    fun reconnectingAndSavingStates() {
        val recovering = ui(ready.copy(snapshot = session(Phase.Recovering, MachineState(recoverAttempt = 3))))
        assertEquals("Reconnecting", recovering.hero.label)
        assertTrue(recovering.hero.detail.contains("Attempt 3"))
        assertEquals(PrimaryAction.Stop, recovering.primary.action)
        assertTrue(NoticeKind.MicLost in recovering.kinds())

        val stopping = ui(ready.copy(snapshot = session(Phase.Stopping)))
        assertEquals("Saving", stopping.hero.label)
        assertTrue(stopping.primary.busy)
        assertFalse(stopping.primary.enabled)

        val starting = ui(ready.copy(snapshot = session(Phase.Starting)))
        assertEquals("Starting", starting.hero.label)
        assertFalse(starting.primary.enabled)
    }

    @Test
    fun lowBatteryWhileRecordingSaysWhatWillHappen() {
        val low = ui(ready.copy(
            snapshot = session(Phase.Recording, MachineState(batteryTier = BatteryTier.Low)),
            battery = BatteryReading(18, false)
        ))
        val notice = low.notices.single { it.kind == NoticeKind.BatteryLow }
        assertEquals("Battery at 18%", notice.title)
        assertTrue(notice.body.contains("5%"))
        assertEquals("Recording", low.hero.label)

        val saver = ui(ready.copy(
            snapshot = session(Phase.Recording, MachineState(batteryTier = BatteryTier.Saver)),
            battery = BatteryReading(9, false)
        ))
        assertTrue(saver.notices.single { it.kind == NoticeKind.BatterySaver }.body.contains("5-minute"))

        val override = ui(ready.copy(
            snapshot = session(Phase.Recording, MachineState(batteryTier = BatteryTier.Critical, batteryOverride = true)),
            battery = BatteryReading(3, false)
        ))
        assertEquals(listOf(NoticeKind.BatteryOverride), override.kinds())
    }

    @Test
    fun criticalBatteryWhenIdleOffersAnInformedOverride() {
        val ui = ui(ready.copy(battery = BatteryReading(4, false)))
        assertEquals(Primary(PrimaryAction.StartAnyway, "Record anyway"), ui.primary)
        assertEquals("Battery 4%", ui.hero.label)
        assertTrue(NoticeKind.BatteryTooLow in ui.kinds())
        // On the charger there is nothing to warn about.
        assertEquals(PrimaryAction.Start, ui(ready.copy(battery = BatteryReading(4, true))).primary.action)
    }

    @Test
    fun fullStorageBlocksStartAndSaysWhy() {
        val ui = ui(ready.copy(freeBytes = 20 * StoragePolicy.MB))
        assertFalse(ui.primary.enabled)
        assertEquals("Storage full", ui.hero.label)
        assertEquals(listOf(NoticeKind.StorageFull), ui.kinds())

        val low = ui(ready.copy(freeBytes = 120 * StoragePolicy.MB))
        assertTrue(low.primary.enabled)
        assertTrue(low.notices.single { it.kind == NoticeKind.StorageLow }.body.contains("never deletes"))
    }

    @Test
    fun interruptedSessionIsExplainedAndOffersResume() {
        val last = LastSession(StopReason.Interrupted, noon - 3_600_000, noon - 1_800_000, 0, 2)
        val ui = ui(ready.copy(snapshot = RecorderSnapshot(last = last), interruptionAcknowledged = false))
        assertEquals("Interrupted", ui.hero.label)
        assertEquals("Saved up to 11:30:00", ui.hero.detail)
        assertEquals(Primary(PrimaryAction.Resume, "Resume recording"), ui.primary)
        val notice = ui.notices.single { it.kind == NoticeKind.LastInterrupted }
        assertTrue(notice.body.contains("could not restart by itself"))
        assertEquals(NoticeAction.Dismiss, notice.action)

        val acknowledged = ui(ready.copy(snapshot = RecorderSnapshot(last = last), interruptionAcknowledged = true))
        assertEquals("Standing by", acknowledged.hero.label)
        assertTrue(acknowledged.notices.isEmpty())
    }

    @Test
    fun stopForBatteryIsExplainedAfterwards() {
        val last = LastSession(StopReason.BatteryCritical, noon - 3_600_000, noon - 60_000, 3_000_000, 4)
        val ui = ui(ready.copy(snapshot = RecorderSnapshot(last = last), battery = BatteryReading(30, false)))
        val notice = ui.notices.single { it.kind == NoticeKind.LastStoppedBattery }
        assertTrue(notice.body.contains("11:59:00"))
        // A plain user stop needs no explanation.
        val user = ui(ready.copy(snapshot = RecorderSnapshot(last = last.copy(reason = StopReason.User))))
        assertTrue(user.notices.isEmpty())
    }

    @Test
    fun uploadBacklogStates() {
        val waiting = UploadStatus(pendingCount = 3, pendingBytes = 4_300_000, block = UploadBlock.Offline)
        val offline = ui(ready.copy(uploads = waiting))
        val notice = offline.notices.single()
        assertEquals(NoticeKind.UploadWaiting, notice.kind)
        assertTrue(notice.body.startsWith("3 recordings (4.1 MB) are waiting"))
        assertEquals(NoticeAction.RetryUpload, notice.action)
        assertEquals(Stat("Waiting", "3", "4.1 MB"), offline.stats[1])

        assertEquals(NoticeKind.DriveFull, ui(ready.copy(uploads = waiting.copy(block = UploadBlock.QuotaExceeded))).notices.single().kind)
        assertEquals(NoticeKind.UploadTrouble, ui(ready.copy(uploads = waiting.copy(block = UploadBlock.ServerError))).notices.single().kind)

        val revoked = ui(ready.copy(uploads = waiting.copy(block = UploadBlock.NotLinked))).notices.single()
        assertEquals("Drive access was removed", revoked.title)

        val unlinked = ui(ready.copy(driveLinked = false, uploads = waiting.copy(pendingCount = 1, block = UploadBlock.NotLinked))).notices.single()
        assertEquals(NoticeKind.DriveNotLinked, unlinked.kind)
        assertTrue(unlinked.body.startsWith("1 recording (4.1 MB) is waiting"))

        // In flight with no problem: no notice, the stat says so.
        val uploading = ui(ready.copy(uploads = UploadStatus(pendingCount = 2, pendingBytes = 1, uploadingName = "x")))
        assertEquals("uploading now", uploading.stats[1].unit)
        assertEquals("Uploading", uploading.hero.label)
        assertTrue(uploading.notices.isEmpty())
    }

    @Test
    fun statsReadWithoutColour() {
        val ui = ui(ready.copy(
            battery = BatteryReading(64, true),
            uploads = UploadStatus(lastUploadedAtMs = noon - 14 * 60_000, uploadedTotal = 9)
        ))
        assertEquals(Stat("Battery", "64%", "charging"), ui.stats[0])
        assertEquals(Stat("Waiting", "0", "all in Drive"), ui.stats[1])
        assertEquals(Stat("Last upload", "14 min", "ago, to Drive"), ui.stats[2])
        assertEquals("–", ui(ready.copy(battery = BatteryReading(null, false))).stats[0].value)
    }

    @Test
    fun notificationsOffIsMentionedButNeverBlocks() {
        val askable = ui(ready.copy(notificationsAllowed = false, notificationsAskable = true))
        assertEquals(NoticeAction.AllowNotifications, askable.notices.single().action)
        assertEquals(PrimaryAction.Start, askable.primary.action)
        val settings = ui(ready.copy(notificationsAllowed = false, notificationsAskable = false))
        assertEquals(NoticeAction.OpenSettings, settings.notices.single().action)
    }

    @Test
    fun notificationCopyNeverClaimsCallRecording() {
        val battery = BatteryReading(80, false)
        val call = RecorderPresenter.notification(session(Phase.Silenced, MachineState(silenceCause = SilenceCause.PhoneCall)), battery)
        assertEquals("Paused by a phone call", call.title)
        assertTrue(call.text.contains("can't be recorded"))
        assertFalse(call.chronometer)

        val system = RecorderPresenter.notification(session(Phase.Silenced, MachineState(silenceCause = SilenceCause.System)), battery)
        assertFalse(system.title.contains("call", ignoreCase = true))

        val recording = RecorderPresenter.notification(session(Phase.Recording), battery)
        assertTrue(recording.chronometer)
        assertEquals("ClawHark is recording", recording.title)

        val low = RecorderPresenter.notification(
            session(Phase.Recording, MachineState(batteryTier = BatteryTier.Low)), BatteryReading(17, false)
        )
        assertTrue(low.text.contains("Battery 17%"))
    }

    @Test
    fun onlyUnrequestedStopsRaiseAnAlert() {
        assertNull(RecorderPresenter.stopAlert(StopReason.User))
        assertNull(RecorderPresenter.stopAlert(StopReason.DeviceShutdown))
        assertNotNull(RecorderPresenter.stopAlert(StopReason.BatteryCritical))
        assertNotNull(RecorderPresenter.stopAlert(StopReason.StorageFull))
        assertTrue(RecorderPresenter.stopAlert(StopReason.Interrupted)!!.text.contains("Tap to resume"))
    }

    @Test
    fun formatting() {
        assertEquals("0:00", RecorderPresenter.clock(-5))
        assertEquals("0:07", RecorderPresenter.clock(7_900))
        assertEquals("12:03", RecorderPresenter.clock(723_000))
        assertEquals("1:12:03", RecorderPresenter.clock(4_323_000))
        assertEquals("26:00:00", RecorderPresenter.clock(26 * 3_600_000L))
        assertEquals("8 s", RecorderPresenter.span(8_400))
        assertEquals("6 min 32 s", RecorderPresenter.span(392_000))
        assertEquals("1 h 04 min", RecorderPresenter.span(3_870_000))
    }

    @Test
    fun logShowsNewestFirstAndIsBounded() {
        val log = (1..20).map { SessionEvent(noon + it * 1_000L, SessionEvent.Kind.BatteryLow) }
        val ui = ui(ready.copy(snapshot = session(Phase.Recording).copy(log = log)))
        assertEquals(8, ui.log.size)
        assertEquals("12:00:20", ui.log.first().time)
    }
}
