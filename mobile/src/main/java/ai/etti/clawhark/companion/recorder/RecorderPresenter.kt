package ai.etti.clawhark.companion.recorder

import ai.etti.clawhark.companion.recorder.upload.UploadBlock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

enum class MicPermission { Granted, NotAsked, Denied, DeniedForever }

/** Everything the screen is derived from. Plain data so every state can be tested. */
data class RecorderInputs(
    val snapshot: RecorderSnapshot = RecorderSnapshot(),
    val uploads: UploadStatus = UploadStatus(),
    val battery: BatteryReading = BatteryReading(null, false),
    val freeBytes: Long = Long.MAX_VALUE,
    val consentAccepted: Boolean = false,
    val mic: MicPermission = MicPermission.NotAsked,
    val notificationsAllowed: Boolean = true,
    val notificationsAskable: Boolean = false,
    val driveLinked: Boolean = false,
    val interruptionAcknowledged: Boolean = true,
    val nowMs: Long = 0L,
    val nowElapsedMs: Long = 0L,
    val zone: TimeZone = TimeZone.getDefault()
)

/** Meaning, not colour: the screen maps these to the palette and always pairs them with words. */
enum class Tone { Live, Neutral, Muted, Warn, Good }

enum class HeroDial { Live, Idle, Absent }

data class Hero(
    val dial: HeroDial,
    val label: String,
    val tone: Tone,
    val headline: String,
    val detail: String,
    val meter: Boolean
)

enum class PrimaryAction { Start, StartAnyway, Resume, AllowMic, OpenSettings, Stop, None }

data class Primary(val action: PrimaryAction, val label: String, val enabled: Boolean = true, val busy: Boolean = false)

enum class NoticeKind {
    CallNotRecorded, SystemSilenced, MicLost, BackAfterGap,
    BatteryLow, BatterySaver, BatteryOverride, BatteryTooLow,
    StorageLow, StorageFull,
    DriveNotLinked, UploadWaiting, DriveFull, UploadTrouble,
    NotificationsOff,
    LastInterrupted, LastStoppedBattery, LastStoppedStorage, LastStoppedShutdown, LastStartRefused, LastPermissionLost
}

enum class NoticeAction { ConnectDrive, RetryUpload, AllowNotifications, OpenSettings, Dismiss }

data class Notice(
    val kind: NoticeKind,
    val tone: Tone,
    val title: String,
    val body: String,
    val action: NoticeAction? = null,
    val actionLabel: String? = null
)

data class Stat(val label: String, val value: String, val unit: String)

data class LogLine(val time: String, val text: String)

data class RecorderUi(
    val hero: Hero,
    val primary: Primary,
    val notices: List<Notice>,
    val stats: List<Stat>,
    val log: List<LogLine>,
    val driveLinked: Boolean
)

/** Turns recorder state into words. No Android types, so every state has a test. */
object RecorderPresenter {

    fun present(input: RecorderInputs): RecorderUi = RecorderUi(
        hero = hero(input),
        primary = primary(input),
        notices = notices(input),
        stats = stats(input),
        log = input.snapshot.log.takeLast(MAX_LOG_LINES).reversed().map { logLine(it, input.zone) },
        driveLinked = input.driveLinked
    )

    // --- Hero -------------------------------------------------------------------------------

    private fun hero(input: RecorderInputs): Hero {
        val snap = input.snapshot
        val sessionMs = (input.nowElapsedMs - snap.startedAtElapsedMs).coerceAtLeast(0L)
        val gapMs = (input.nowElapsedMs - snap.gapSinceElapsedMs).coerceAtLeast(0L)
        return when (snap.phase) {
            Phase.Starting -> Hero(HeroDial.Idle, "Starting", Tone.Neutral, "0:00", "Opening the microphone", false)
            Phase.Recording -> Hero(HeroDial.Live, "Recording", Tone.Live, clock(sessionMs), "on this phone", true)
            Phase.Silenced -> when {
                snap.machine.silenceCause == SilenceCause.PhoneCall && snap.callActive -> Hero(
                    HeroDial.Absent, "Paused by call", Tone.Warn, clock(gapMs),
                    "Calls can't be recorded. Resumes by itself.", false
                )
                snap.machine.silenceCause == SilenceCause.PhoneCall -> Hero(
                    HeroDial.Absent, "Resuming", Tone.Warn, clock(gapMs),
                    "Call ended. Waiting for the microphone.", false
                )
                else -> Hero(
                    HeroDial.Absent, "Mic silenced", Tone.Warn, clock(gapMs),
                    "Android is sending silence. Resumes by itself.", false
                )
            }
            Phase.Recovering -> Hero(
                HeroDial.Absent, "Reconnecting", Tone.Warn, "Retrying",
                "Microphone unavailable. Attempt ${snap.machine.recoverAttempt}.", false
            )
            Phase.Stopping -> Hero(HeroDial.Idle, "Saving", Tone.Neutral, clock(sessionMs), "Closing the recording", false)
            Phase.Idle -> idleHero(input)
        }
    }

    private fun idleHero(input: RecorderInputs): Hero {
        val interrupted = interruptedPending(input)
        return when {
            input.mic == MicPermission.DeniedForever -> Hero(
                HeroDial.Absent, "Needs you", Tone.Warn, "Mic is off", "Microphone access is blocked for ClawHark", false
            )
            input.mic == MicPermission.Denied -> Hero(
                HeroDial.Idle, "Needs you", Tone.Warn, "Mic needed", "ClawHark can't record without the microphone", false
            )
            interrupted != null -> Hero(
                HeroDial.Idle, "Interrupted", Tone.Warn, "Cut short",
                "Saved up to ${time(interrupted.endedAtMs, input.zone)}", false
            )
            !StoragePolicy.canStart(input.freeBytes) -> Hero(
                HeroDial.Absent, "Storage full", Tone.Warn, "No room", "Free up space on this phone to record", false
            )
            batteryBlocksStart(input) -> Hero(
                HeroDial.Idle, "Battery ${input.battery.percent}%", Tone.Warn, "Very low", "Recording now may drain the phone", false
            )
            input.uploads.uploadingName != null -> Hero(
                HeroDial.Idle, "Uploading", Tone.Neutral, "Sending",
                if (input.uploads.pendingCount == 1) "Last recording on its way to Drive"
                else "${input.uploads.pendingCount} recordings on their way to Drive",
                false
            )
            else -> Hero(
                HeroDial.Idle, "Standing by", Tone.Muted, "Ready", "Records here when your watch can't", false
            )
        }
    }

    // --- Primary action ---------------------------------------------------------------------

    private fun primary(input: RecorderInputs): Primary = when (input.snapshot.phase) {
        Phase.Starting -> Primary(PrimaryAction.None, "Starting", enabled = false, busy = true)
        Phase.Recording, Phase.Silenced, Phase.Recovering -> Primary(PrimaryAction.Stop, "Stop and upload")
        Phase.Stopping -> Primary(PrimaryAction.None, "Saving", enabled = false, busy = true)
        Phase.Idle -> when {
            input.mic == MicPermission.DeniedForever -> Primary(PrimaryAction.OpenSettings, "Open settings")
            input.mic == MicPermission.Denied -> Primary(PrimaryAction.AllowMic, "Allow microphone")
            !StoragePolicy.canStart(input.freeBytes) -> Primary(PrimaryAction.Start, "Start recording", enabled = false)
            batteryBlocksStart(input) -> Primary(PrimaryAction.StartAnyway, "Record anyway")
            interruptedPending(input) != null -> Primary(PrimaryAction.Resume, "Resume recording")
            else -> Primary(PrimaryAction.Start, "Start recording")
        }
    }

    fun batteryBlocksStart(input: RecorderInputs): Boolean =
        BatteryPolicy.mustStop(BatteryPolicy.tier(input.battery), userOverride = false)

    private fun interruptedPending(input: RecorderInputs): LastSession? =
        input.snapshot.last?.takeIf { it.reason == StopReason.Interrupted && !input.interruptionAcknowledged }

    // --- Notices ----------------------------------------------------------------------------

    private fun notices(input: RecorderInputs): List<Notice> = buildList {
        val snap = input.snapshot
        val machine = snap.machine
        val zone = input.zone

        when (snap.phase) {
            Phase.Silenced -> if (machine.silenceCause == SilenceCause.PhoneCall) {
                add(
                    Notice(
                        NoticeKind.CallNotRecorded, Tone.Warn, "This call is not being recorded",
                        "Android does not let apps record phone calls, so the microphone went silent at " +
                            "${time(snap.gapSinceMs, zone)}. Recording restarts by itself once the call ends. " +
                            "Everything before the call is already saved."
                    )
                )
            } else {
                add(
                    Notice(
                        NoticeKind.SystemSilenced, Tone.Warn, "Android is sending silence",
                        "Since ${time(snap.gapSinceMs, zone)} the microphone has delivered nothing. Another app may " +
                            "be using it, or microphone access is switched off in Quick Settings. Recording " +
                            "restarts by itself when sound returns."
                    )
                )
            }
            Phase.Recovering -> add(
                Notice(
                    NoticeKind.MicLost, Tone.Warn, "Microphone unavailable",
                    "The audio stream stopped. ClawHark keeps trying to reopen it; what was recorded so far is saved."
                )
            )
            Phase.Recording -> snap.log.lastOrNull()
                ?.takeIf { it.kind == SessionEvent.Kind.Resumed && input.nowMs - it.atMs < BACK_NOTICE_MS }
                ?.let { resumed ->
                    add(
                        Notice(
                            NoticeKind.BackAfterGap, Tone.Good, "Recording again",
                            "Nothing was recorded from ${time(resumed.atMs - resumed.durationMs, zone)} to " +
                                "${time(resumed.atMs, zone)} (${span(resumed.durationMs)})."
                        )
                    )
                }
            else -> Unit
        }

        if (machine.active) {
            when {
                machine.batteryOverride && machine.batteryTier == BatteryTier.Critical -> add(
                    Notice(
                        NoticeKind.BatteryOverride, Tone.Warn, "Recording to the last percent",
                        "You chose to keep going below ${BatteryPolicy.CRITICAL_PERCENT}%. Audio is saved every " +
                            "2 seconds, so only a moment is lost if the phone dies."
                    )
                )
                machine.batteryTier >= BatteryTier.Saver -> add(
                    Notice(
                        NoticeKind.BatterySaver, Tone.Warn, "Battery at ${percent(input)}",
                        "Recordings now go to Drive in 5-minute pieces. At ${BatteryPolicy.CRITICAL_PERCENT}% " +
                            "ClawHark saves, uploads and stops so your phone stays on."
                    )
                )
                machine.batteryTier == BatteryTier.Low -> add(
                    Notice(
                        NoticeKind.BatteryLow, Tone.Warn, "Battery at ${percent(input)}",
                        "Still recording. At ${BatteryPolicy.CRITICAL_PERCENT}% ClawHark saves, uploads and stops " +
                            "so your phone stays on."
                    )
                )
            }
            if (machine.storageTier == StorageTier.Low) add(storageLow(input))
        } else {
            lastSessionNotice(input)?.let(::add)
            if (batteryBlocksStart(input)) {
                add(
                    Notice(
                        NoticeKind.BatteryTooLow, Tone.Warn, "Battery at ${percent(input)}",
                        "ClawHark normally stops at ${BatteryPolicy.CRITICAL_PERCENT}% so the phone stays usable. " +
                            "You can record anyway; audio is saved every 2 seconds until the phone turns off."
                    )
                )
            }
            when {
                !StoragePolicy.canStart(input.freeBytes) -> add(
                    Notice(
                        NoticeKind.StorageFull, Tone.Warn, "Not enough storage",
                        "ClawHark needs ${StoragePolicy.START_MIN_BYTES / StoragePolicy.MB} MB free to start. " +
                            "Recordings already made are kept."
                    )
                )
                StoragePolicy.tier(input.freeBytes) == StorageTier.Low -> add(storageLow(input))
            }
        }

        uploadNotice(input)?.let(::add)

        if (!input.notificationsAllowed) {
            add(
                Notice(
                    NoticeKind.NotificationsOff, Tone.Neutral, "Notifications are off",
                    "Recording still works, but there is no Stop button or warning outside this screen.",
                    if (input.notificationsAskable) NoticeAction.AllowNotifications else NoticeAction.OpenSettings,
                    if (input.notificationsAskable) "Allow" else "Settings"
                )
            )
        }
    }

    private fun storageLow(input: RecorderInputs) = Notice(
        NoticeKind.StorageLow, Tone.Warn, "Storage is running low",
        "Room for about ${hours(StoragePolicy.hoursLeft(input.freeBytes))} of recording. " +
            "ClawHark stops before the phone fills up and never deletes a recording that isn't in Drive yet."
    )

    private fun lastSessionNotice(input: RecorderInputs): Notice? {
        val last = input.snapshot.last ?: return null
        val at = time(last.endedAtMs, input.zone)
        return when (last.reason) {
            StopReason.Interrupted -> if (input.interruptionAcknowledged) null else Notice(
                NoticeKind.LastInterrupted, Tone.Warn, "The last recording was cut short",
                "Android closed the recorder, or the phone lost power, around $at. Everything up to that " +
                    "moment was saved. Android only lets a recording start while the app is open, so it " +
                    "could not restart by itself.",
                NoticeAction.Dismiss, "Got it"
            )
            StopReason.BatteryCritical -> if (last.startedAtMs == 0L) null else Notice(
                NoticeKind.LastStoppedBattery, Tone.Warn, "Stopped at ${BatteryPolicy.CRITICAL_PERCENT}% battery",
                "ClawHark saved the recording and stopped at $at to keep your phone on.",
                NoticeAction.Dismiss, "Got it"
            )
            StopReason.StorageFull -> if (last.startedAtMs == 0L) null else Notice(
                NoticeKind.LastStoppedStorage, Tone.Warn, "Stopped: phone storage is full",
                "ClawHark saved the recording and stopped at $at.",
                NoticeAction.Dismiss, "Got it"
            )
            StopReason.DeviceShutdown -> Notice(
                NoticeKind.LastStoppedShutdown, Tone.Neutral, "Stopped when the phone shut down",
                "The recording was saved at $at.",
                NoticeAction.Dismiss, "Got it"
            )
            StopReason.StartNotAllowed -> Notice(
                NoticeKind.LastStartRefused, Tone.Warn, "Android didn't allow recording to start",
                "A recording can only start while ClawHark is open on screen. Try again from here.",
                NoticeAction.Dismiss, "Got it"
            )
            StopReason.PermissionMissing -> if (input.mic == MicPermission.Granted) null else Notice(
                NoticeKind.LastPermissionLost, Tone.Warn, "Microphone access was removed",
                "Recording stopped at $at. Allow the microphone to record again."
            )
            StopReason.User, StopReason.ConsentMissing -> null
        }
    }

    private fun uploadNotice(input: RecorderInputs): Notice? {
        val uploads = input.uploads
        val waiting = waitingText(uploads)
        if (!input.driveLinked) {
            return Notice(
                NoticeKind.DriveNotLinked, Tone.Neutral, "Drive is not connected",
                if (uploads.pendingCount > 0) {
                    "$waiting on this phone. They upload as soon as Google Drive is connected."
                } else {
                    "You can record now. Recordings stay on this phone and upload once Google Drive is connected."
                },
                NoticeAction.ConnectDrive, "Connect Drive"
            )
        }
        if (uploads.pendingCount == 0) return null
        return when (uploads.block) {
            null -> null
            UploadBlock.Offline -> Notice(
                NoticeKind.UploadWaiting, Tone.Neutral, "Waiting for a connection",
                "$waiting on this phone. They upload when you're back online.",
                NoticeAction.RetryUpload, "Try now"
            )
            UploadBlock.NotLinked -> Notice(
                NoticeKind.DriveNotLinked, Tone.Warn, "Drive access was removed",
                "$waiting on this phone. Connect Google Drive again to upload them.",
                NoticeAction.ConnectDrive, "Connect Drive"
            )
            UploadBlock.QuotaExceeded -> Notice(
                NoticeKind.DriveFull, Tone.Warn, "Google Drive is full",
                "$waiting on this phone. Free up space in Drive and they will upload.",
                NoticeAction.RetryUpload, "Try now"
            )
            else -> Notice(
                NoticeKind.UploadTrouble, Tone.Neutral, "Drive isn't taking uploads right now",
                "$waiting on this phone. ClawHark keeps retrying.",
                NoticeAction.RetryUpload, "Try now"
            )
        }
    }

    // --- Stats and log ----------------------------------------------------------------------

    private fun stats(input: RecorderInputs): List<Stat> {
        val uploads = input.uploads
        return listOf(
            Stat("Battery", percent(input), if (input.battery.charging) "charging" else "this phone"),
            Stat(
                "Waiting",
                "${uploads.pendingCount}",
                when {
                    uploads.uploadingName != null -> "uploading now"
                    // Only claim Drive once something has actually reached it.
                    uploads.pendingCount == 0 && uploads.lastUploadedAtMs > 0 -> "all in Drive"
                    uploads.pendingCount == 0 -> "nothing waiting"
                    else -> megabytes(uploads.pendingBytes)
                }
            ),
            Stat(
                "Last upload",
                if (uploads.lastUploadedAtMs > 0) ago(input.nowMs - uploads.lastUploadedAtMs) else "–",
                if (uploads.lastUploadedAtMs > 0) "ago, to Drive" else "nothing yet"
            )
        )
    }

    private fun logLine(event: SessionEvent, zone: TimeZone): LogLine = LogLine(
        time(event.atMs, zone),
        when (event.kind) {
            SessionEvent.Kind.Started -> "Recording started"
            SessionEvent.Kind.SilencedByCall -> "Silenced by a phone call"
            SessionEvent.Kind.SilencedBySystem -> "Silenced by Android"
            SessionEvent.Kind.Resumed -> "Recording again after ${span(event.durationMs)}"
            SessionEvent.Kind.MicLost -> "Microphone lost, retrying"
            SessionEvent.Kind.MicRestored -> "Microphone back after ${span(event.durationMs)}"
            SessionEvent.Kind.BatteryLow -> "Battery low"
            SessionEvent.Kind.BatterySaver -> "Battery very low, sending in short pieces"
            SessionEvent.Kind.StorageLow -> "Storage running low"
        }
    )

    // --- Notification -----------------------------------------------------------------------

    data class NotificationCopy(val title: String, val text: String, val chronometer: Boolean)

    fun notification(snapshot: RecorderSnapshot, battery: BatteryReading): NotificationCopy {
        val machine = snapshot.machine
        val batteryNote = when {
            machine.batteryTier >= BatteryTier.Low && battery.percent != null -> " Battery ${battery.percent}%."
            else -> ""
        }
        return when (snapshot.phase) {
            Phase.Recording -> NotificationCopy("ClawHark is recording", "This phone's microphone is on.$batteryNote", true)
            Phase.Silenced -> if (machine.silenceCause == SilenceCause.PhoneCall) {
                NotificationCopy("Paused by a phone call", "Calls can't be recorded. Resumes by itself afterwards.", false)
            } else {
                NotificationCopy("Microphone silenced by Android", "Resumes by itself when sound returns.", false)
            }
            Phase.Recovering -> NotificationCopy("Microphone unavailable", "Trying to reopen it.$batteryNote", false)
            Phase.Stopping -> NotificationCopy("Saving the recording", "Closing the file.", false)
            Phase.Starting, Phase.Idle -> NotificationCopy("Starting the recorder", "Opening the microphone.", false)
        }
    }

    /**
     * Loud, separate notice while capture is paused, so nobody assumes a call or a moment
     * was recorded when it was not. Null whenever audio is actually being captured.
     */
    fun pausedNotice(snapshot: RecorderSnapshot): NotificationCopy? {
        if (snapshot.phase != Phase.Silenced) return null
        return if (snapshot.machine.silenceCause == SilenceCause.PhoneCall) {
            NotificationCopy(
                "PAUSED: this call is NOT being recorded",
                "Android blocks call recording for every app. Everything before the call is saved. " +
                    "ClawHark starts recording again by itself when the call ends.",
                false
            )
        } else {
            NotificationCopy(
                "PAUSED: nothing is being recorded",
                "Android has silenced the microphone, usually because another app is using it. " +
                    "ClawHark starts recording again by itself when sound returns.",
                false
            )
        }
    }

    /** One-off alert for a stop the user did not ask for. Null when nothing needs saying. */
    fun stopAlert(reason: StopReason): NotificationCopy? = when (reason) {
        StopReason.BatteryCritical -> NotificationCopy(
            "Recording stopped at ${BatteryPolicy.CRITICAL_PERCENT}% battery",
            "Saved and stopped to keep your phone on. Tap to record again.", false
        )
        StopReason.StorageFull -> NotificationCopy(
            "Recording stopped: storage is full", "What was recorded is saved. Free up space to record again.", false
        )
        StopReason.Interrupted -> NotificationCopy(
            "Recording was interrupted", "Everything up to that moment was saved. Tap to resume.", false
        )
        StopReason.PermissionMissing -> NotificationCopy(
            "Recording stopped: microphone access removed", "Tap to allow the microphone again.", false
        )
        else -> null
    }

    // --- Formatting -------------------------------------------------------------------------

    /** "0:07", "12:03", "1:12:03". */
    fun clock(durationMs: Long): String {
        val total = durationMs.coerceAtLeast(0L) / 1000
        val hours = total / 3600
        val minutes = (total % 3600) / 60
        val seconds = total % 60
        return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds) else "%d:%02d".format(minutes, seconds)
    }

    /** "8 s", "6 min 32 s", "1 h 04 min". */
    fun span(durationMs: Long): String {
        val total = durationMs.coerceAtLeast(0L) / 1000
        return when {
            total < 60 -> "$total s"
            total < 3600 -> "${total / 60} min ${total % 60} s"
            else -> "${total / 3600} h %02d min".format((total % 3600) / 60)
        }
    }

    fun time(epochMs: Long, zone: TimeZone): String =
        SimpleDateFormat("HH:mm:ss", Locale.US).apply { timeZone = zone }.format(Date(epochMs))

    private fun ago(deltaMs: Long): String {
        val minutes = deltaMs.coerceAtLeast(0L) / 60_000L
        return when {
            minutes < 1 -> "<1 min"
            minutes < 60 -> "$minutes min"
            minutes < 48 * 60 -> "${minutes / 60} h"
            else -> "${minutes / (24 * 60)} d"
        }
    }

    private fun percent(input: RecorderInputs): String = input.battery.percent?.let { "$it%" } ?: "–"

    private fun megabytes(bytes: Long): String = "%.1f MB".format(Locale.US, bytes / (1024.0 * 1024.0))

    private fun hours(value: Double): String = if (value < 1.0) "under an hour" else "${value.toInt()} h"

    private fun waitingText(uploads: UploadStatus): String =
        if (uploads.pendingCount == 1) "1 recording (${megabytes(uploads.pendingBytes)}) is waiting"
        else "${uploads.pendingCount} recordings (${megabytes(uploads.pendingBytes)}) are waiting"

    private const val MAX_LOG_LINES = 8
    private const val BACK_NOTICE_MS = 5 * 60_000L
}
