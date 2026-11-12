package ai.etti.clawhark.companion.ui.screens

import ai.etti.clawhark.companion.recorder.HeroDial
import ai.etti.clawhark.companion.recorder.LogLine
import ai.etti.clawhark.companion.recorder.Notice
import ai.etti.clawhark.companion.recorder.NoticeAction
import ai.etti.clawhark.companion.recorder.NoticeKind
import ai.etti.clawhark.companion.recorder.Primary
import ai.etti.clawhark.companion.recorder.PrimaryAction
import ai.etti.clawhark.companion.recorder.RecorderUi
import ai.etti.clawhark.companion.recorder.RecorderViewModel
import ai.etti.clawhark.companion.recorder.Stat
import ai.etti.clawhark.companion.recorder.Tone
import ai.etti.clawhark.companion.ui.components.DialMode
import ai.etti.clawhark.companion.ui.components.Eyebrow
import ai.etti.clawhark.companion.ui.components.GhostButton
import ai.etti.clawhark.companion.ui.components.Hairline
import ai.etti.clawhark.companion.ui.components.Panel
import ai.etti.clawhark.companion.ui.components.PrimaryButton
import ai.etti.clawhark.companion.ui.components.StatusLabel
import ai.etti.clawhark.companion.ui.components.WatchDial
import ai.etti.clawhark.companion.ui.theme.Ink
import ai.etti.clawhark.companion.ui.theme.Mono
import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryAlert
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.PhonePaused
import androidx.compose.material.icons.outlined.SdStorage
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.withResumed
import kotlinx.coroutines.delay

/**
 * The phone recorder: an emergency stand-in for the watch. One primary action, and the
 * truth about what the microphone is doing right now.
 *
 * Self-contained: mount it with `RecorderScreen(modifier)`. [onConnectDrive] is optional;
 * pass the companion's Drive link action to give the "Drive is not connected" notice a button.
 * [resumeRequest] is used by [ai.etti.clawhark.companion.recorder.RecorderActivity] when the
 * user taps a "tap to resume" notification.
 */
@Composable
fun RecorderScreen(
    modifier: Modifier = Modifier,
    onConnectDrive: (() -> Unit)? = null,
    resumeRequest: Int = 0,
    viewModel: RecorderViewModel = viewModel()
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current

    var showConsent by rememberSaveable { mutableStateOf(false) }
    // Non-null while a start is waiting on consent or a permission prompt; the value is the battery override.
    var pendingStart by rememberSaveable { mutableStateOf<Boolean?>(null) }

    val notificationPrompt = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.onNotificationPermissionAsked()
        // Recording does not depend on the answer.
        pendingStart?.let(viewModel::start)
        pendingStart = null
    }
    val micPrompt = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        viewModel.onMicPermissionResult(granted, activity)
        val override = pendingStart
        when {
            !granted || override == null -> pendingStart = null
            viewModel.shouldAskNotifications -> notificationPrompt.launch(Manifest.permission.POST_NOTIFICATIONS)
            else -> {
                viewModel.start(override)
                pendingStart = null
            }
        }
    }

    fun beginStart(batteryOverride: Boolean) {
        pendingStart = batteryOverride
        when {
            !viewModel.consentAccepted -> showConsent = true
            !viewModel.micGranted -> micPrompt.launch(Manifest.permission.RECORD_AUDIO)
            viewModel.shouldAskNotifications -> notificationPrompt.launch(Manifest.permission.POST_NOTIFICATIONS)
            else -> {
                viewModel.start(batteryOverride)
                pendingStart = null
            }
        }
    }

    // Keep battery, storage, permissions and the clock current, but only while on screen.
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            viewModel.refresh(activity)
            while (true) {
                delay(1_000)
                viewModel.refresh(null)
            }
        }
    }

    // "Tap to resume" from a notification: start once this screen is genuinely in front.
    var handledResume by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(resumeRequest) {
        if (resumeRequest > handledResume) {
            handledResume = resumeRequest
            lifecycleOwner.lifecycle.withResumed {
                if (!viewModel.recording.value.machine.active) beginStart(batteryOverride = false)
            }
        }
    }

    val onPrimary: () -> Unit = {
        when (ui.primary.action) {
            PrimaryAction.Start, PrimaryAction.Resume -> beginStart(batteryOverride = false)
            PrimaryAction.StartAnyway -> beginStart(batteryOverride = true)
            PrimaryAction.AllowMic -> {
                pendingStart = null
                micPrompt.launch(Manifest.permission.RECORD_AUDIO)
            }
            PrimaryAction.OpenSettings -> context.openAppSettings()
            PrimaryAction.Stop -> viewModel.stop()
            PrimaryAction.None -> Unit
        }
    }
    val onNotice: (NoticeAction) -> Unit = { action ->
        when (action) {
            NoticeAction.ConnectDrive -> onConnectDrive?.invoke()
            NoticeAction.RetryUpload -> viewModel.retryUploads()
            NoticeAction.AllowNotifications -> notificationPrompt.launch(Manifest.permission.POST_NOTIFICATIONS)
            NoticeAction.OpenSettings -> context.openNotificationSettings()
            NoticeAction.Dismiss -> viewModel.acknowledgeLast()
        }
    }

    RecorderContent(
        ui = ui,
        message = message,
        levelSource = { viewModel.level.value },
        canConnectDrive = onConnectDrive != null,
        onPrimary = onPrimary,
        onNotice = onNotice,
        onDismissMessage = viewModel::consumeMessage,
        modifier = modifier
    )

    if (showConsent) {
        ConsentSheet(
            onAccept = {
                viewModel.acceptConsent()
                showConsent = false
                pendingStart?.let(::beginStart)
            },
            onDismiss = {
                showConsent = false
                pendingStart = null
            }
        )
    }
}

@Composable
private fun RecorderContent(
    ui: RecorderUi,
    message: String?,
    levelSource: () -> Float,
    canConnectDrive: Boolean,
    onPrimary: () -> Unit,
    onNotice: (NoticeAction) -> Unit,
    onDismissMessage: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Recorder",
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.semantics { heading() }
                )
                Text("This phone, when your watch can't", style = MaterialTheme.typography.bodySmall, color = Ink.TextMuted)
            }
            StatusLabel(
                if (ui.driveLinked) "Drive on" else "Drive off",
                if (ui.driveLinked) Ink.Good else Ink.TextMuted
            )
        }

        val hero = ui.hero
        WatchDial(
            mode = when (hero.dial) {
                HeroDial.Live -> DialMode.Live
                HeroDial.Idle -> DialMode.Idle
                HeroDial.Absent -> DialMode.Absent
            },
            modifier = Modifier.padding(top = 8.dp).widthIn(max = 300.dp).fillMaxWidth(0.82f)
        ) {
            StatusLabel(
                hero.label,
                hero.tone.color(),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                live = hero.dial == HeroDial.Live
            )
            Spacer(Modifier.height(8.dp))
            Text(
                hero.headline,
                style = MaterialTheme.typography.displayMedium.merge(TextStyle(fontFeatureSettings = "tnum")),
                textAlign = TextAlign.Center,
                maxLines = 1
            )
            Spacer(Modifier.height(8.dp))
            LevelMeter(active = hero.meter, levelSource = levelSource, modifier = Modifier.width(132.dp).height(26.dp))
            Spacer(Modifier.height(8.dp))
            Text(
                hero.detail,
                style = MaterialTheme.typography.bodySmall,
                color = Ink.TextDim,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(Modifier.height(20.dp))
        PrimaryControl(ui.primary, onPrimary)

        Column(Modifier.fillMaxWidth().animateContentSize()) {
            if (message != null) {
                Spacer(Modifier.height(16.dp))
                NoticeCard(
                    Notice(NoticeKind.LastStartRefused, Tone.Warn, "Couldn't start", message, NoticeAction.Dismiss, "Got it"),
                    canConnectDrive = false,
                    onAction = { onDismissMessage() }
                )
            }
            ui.notices.forEach { notice ->
                Spacer(Modifier.height(12.dp))
                NoticeCard(notice, canConnectDrive, onNotice)
            }
        }

        Spacer(Modifier.height(20.dp))
        Panel(padding = 0.dp) {
            Row(Modifier.fillMaxWidth().padding(vertical = 16.dp)) {
                ui.stats.forEachIndexed { index, stat ->
                    if (index > 0) Box(Modifier.width(1.dp).height(56.dp).background(Ink.Hairline))
                    StatCell(stat)
                }
            }
        }

        if (ui.log.isNotEmpty()) {
            Spacer(Modifier.height(28.dp))
            Eyebrow("This session", Modifier.fillMaxWidth())
            Spacer(Modifier.height(12.dp))
            Panel(padding = 0.dp) {
                ui.log.forEachIndexed { index, line ->
                    if (index > 0) Hairline()
                    LogRow(line)
                }
            }
        }

        Spacer(Modifier.height(28.dp))
        Eyebrow("Good to know", Modifier.fillMaxWidth())
        Spacer(Modifier.height(12.dp))
        Panel(padding = 0.dp) {
            FactRow(
                Icons.Outlined.PhonePaused,
                "Phone calls are never recorded",
                "Android blocks call audio for every app. During a call the recorder pauses, marks the gap, and starts again by itself."
            )
            Hairline()
            FactRow(
                Icons.Outlined.CheckCircle,
                "Saved every two seconds",
                "If the phone dies or Android closes the app, you lose a moment, not the recording."
            )
            Hairline()
            FactRow(
                Icons.Outlined.CloudUpload,
                "Same place as your watch",
                "Drive › ClawHark, in 15-minute files named chunk_…_phone.aac. Your agent picks them up like any other."
            )
            Hairline()
            FactRow(
                Icons.Outlined.Groups,
                "Tell the people around you",
                "Recording others can require their consent. The law depends on where you are."
            )
        }
        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun PrimaryControl(primary: Primary, onClick: () -> Unit) {
    AnimatedContent(
        targetState = primary.action == PrimaryAction.Stop,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "primary"
    ) { stop ->
        if (stop) {
            // Red stays reserved for the live microphone, so stopping is the quiet outline button.
            GhostButton(primary.label, onClick, Modifier.fillMaxWidth(), icon = Icons.Outlined.Stop, enabled = primary.enabled)
        } else {
            PrimaryButton(
                primary.label,
                onClick,
                Modifier.fillMaxWidth(),
                icon = when (primary.action) {
                    PrimaryAction.OpenSettings -> Icons.Outlined.Settings
                    else -> Icons.Outlined.Mic
                },
                enabled = primary.enabled,
                loading = primary.busy
            )
        }
    }
}

/**
 * Recent input level as a strip of bars, newest on the right. It reads the real microphone
 * level ten times a second, so a flat strip while "Recording" means the room is silent.
 */
@Composable
private fun LevelMeter(active: Boolean, levelSource: () -> Float, modifier: Modifier = Modifier) {
    var history by remember { mutableStateOf(FloatArray(METER_BARS)) }
    LaunchedEffect(active) {
        if (!active) {
            history = FloatArray(METER_BARS)
            return@LaunchedEffect
        }
        var shown = 0f
        while (true) {
            // Quick to rise, slower to fall, so speech reads as shapes rather than flicker.
            shown = maxOf(levelSource(), shown * 0.72f)
            history = history.copyOfRange(1, METER_BARS) + shown
            delay(100)
        }
    }
    val hearing = active && history.takeLast(10).any { it > 0.12f }
    Canvas(
        modifier.semantics {
            contentDescription = "Microphone level"
            stateDescription = when {
                !active -> "Off"
                hearing -> "Hearing sound"
                else -> "Quiet"
            }
        }
    ) {
        val gap = 2.5.dp.toPx()
        val barWidth = (size.width - gap * (METER_BARS - 1)) / METER_BARS
        val floor = 2.dp.toPx()
        for (i in 0 until METER_BARS) {
            val barHeight = maxOf(floor, history[i] * size.height)
            drawRoundRect(
                color = if (active) Ink.RedBright.copy(alpha = 0.30f + 0.70f * i / (METER_BARS - 1)) else Ink.HairlineStrong,
                topLeft = Offset(i * (barWidth + gap), (size.height - barHeight) / 2f),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth / 2f)
            )
        }
    }
}

@Composable
private fun NoticeCard(notice: Notice, canConnectDrive: Boolean, onAction: (NoticeAction) -> Unit) {
    val tint = notice.tone.color()
    Panel(raised = notice.tone == Tone.Warn) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(notice.kind.icon(), contentDescription = null, tint = tint, modifier = Modifier.padding(top = 2.dp).size(20.dp))
            Column(Modifier.weight(1f)) {
                Text(notice.title, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(notice.body, style = MaterialTheme.typography.bodyMedium, color = Ink.TextDim)
                val action = notice.action
                val label = notice.actionLabel
                val offered = action != null && label != null && (action != NoticeAction.ConnectDrive || canConnectDrive)
                if (offered) {
                    Spacer(Modifier.height(14.dp))
                    GhostButton(label!!, { onAction(action!!) })
                } else if (action == NoticeAction.ConnectDrive) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Connect it from the Watch tab in ClawHark.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Ink.TextMuted
                    )
                }
            }
        }
    }
}

@Composable
private fun RowScope.StatCell(stat: Stat) {
    Column(
        Modifier.weight(1f).padding(horizontal = 8.dp).semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Eyebrow(stat.label)
        Spacer(Modifier.height(8.dp))
        Text(stat.value, style = MaterialTheme.typography.headlineMedium, maxLines = 1)
        Text(stat.unit, style = MaterialTheme.typography.bodySmall, color = Ink.TextMuted, maxLines = 1)
    }
}

@Composable
private fun LogRow(line: LogLine) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp).semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(line.time, style = TextStyle(fontFamily = Mono, fontSize = 12.sp, lineHeight = 16.sp), color = Ink.TextMuted)
        Text(line.text, style = MaterialTheme.typography.bodyMedium, color = Ink.TextDim, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun FactRow(icon: ImageVector, title: String, body: String) {
    Row(
        Modifier.fillMaxWidth().padding(20.dp).semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Icon(icon, contentDescription = null, tint = Ink.TextMuted, modifier = Modifier.padding(top = 2.dp).size(20.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(2.dp))
            Text(body, style = MaterialTheme.typography.bodyMedium, color = Ink.TextDim)
        }
    }
}

/** One-time disclosure before the first recording. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConsentSheet(onAccept: () -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Ink.Surface,
        contentColor = Ink.Text,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = {
            Box(Modifier.padding(top = 12.dp).size(width = 36.dp, height = 4.dp).background(Ink.HairlineStrong, CircleShape))
        }
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(top = 20.dp, bottom = 24.dp)
                .navigationBarsPadding()
        ) {
            Eyebrow("Before you record")
            Spacer(Modifier.height(10.dp))
            Text(
                "This phone will listen\nuntil you stop it",
                style = MaterialTheme.typography.headlineLarge,
                modifier = Modifier.semantics { heading() }
            )
            Spacer(Modifier.height(20.dp))
            ConsentPoint(
                "Everything in earshot is recorded",
                "From the moment you start until you stop, including other people nearby. Android shows its microphone indicator the whole time."
            )
            ConsentPoint(
                "Other people may need to agree",
                "In many places it is illegal to record a conversation unless everyone in it consents. Telling people, and following the law where you are, is your responsibility."
            )
            ConsentPoint(
                "Phone calls are not recorded",
                "Android blocks call recording for every app. The recorder pauses during a call and resumes afterwards."
            )
            ConsentPoint(
                "It goes to your Drive, nowhere else",
                "Recordings upload to the ClawHark folder in your own Google Drive, next to your watch's. ClawHark has no servers."
            )
            Spacer(Modifier.height(12.dp))
            PrimaryButton("I understand, continue", onAccept, Modifier.fillMaxWidth(), icon = Icons.Outlined.Mic)
            Spacer(Modifier.height(10.dp))
            GhostButton("Not now", onDismiss, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun ConsentPoint(title: String, body: String) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = 18.dp).semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(Modifier.padding(top = 8.dp).size(6.dp).background(Ink.Red, CircleShape))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(2.dp))
            Text(body, style = MaterialTheme.typography.bodyMedium, color = Ink.TextDim)
        }
    }
}

private fun Tone.color(): Color = when (this) {
    Tone.Live -> Ink.RedBright
    Tone.Neutral -> Ink.TextDim
    Tone.Muted -> Ink.TextMuted
    Tone.Warn -> Ink.Warn
    Tone.Good -> Ink.Good
}

private fun NoticeKind.icon(): ImageVector = when (this) {
    NoticeKind.CallNotRecorded -> Icons.Outlined.PhonePaused
    NoticeKind.SystemSilenced, NoticeKind.MicLost, NoticeKind.LastPermissionLost -> Icons.Outlined.MicOff
    NoticeKind.BackAfterGap -> Icons.Outlined.CheckCircle
    NoticeKind.BatteryLow, NoticeKind.BatterySaver, NoticeKind.BatteryOverride,
    NoticeKind.BatteryTooLow, NoticeKind.LastStoppedBattery -> Icons.Outlined.BatteryAlert
    NoticeKind.StorageLow, NoticeKind.StorageFull, NoticeKind.LastStoppedStorage -> Icons.Outlined.SdStorage
    NoticeKind.DriveNotLinked, NoticeKind.DriveFull -> Icons.Outlined.CloudOff
    NoticeKind.UploadWaiting, NoticeKind.UploadTrouble -> Icons.Outlined.CloudUpload
    NoticeKind.NotificationsOff -> Icons.Outlined.NotificationsOff
    NoticeKind.LastInterrupted, NoticeKind.LastStartRefused -> Icons.Outlined.WarningAmber
    NoticeKind.LastStoppedShutdown -> Icons.Outlined.Info
}

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

private fun Context.openAppSettings() {
    runCatching {
        startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

private fun Context.openNotificationSettings() {
    runCatching {
        startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.onFailure { openAppSettings() }
}

private const val METER_BARS = 26
