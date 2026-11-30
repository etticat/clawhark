package ai.etti.clawhark.companion.ui.screens

import ai.etti.clawhark.companion.ui.UiState
import ai.etti.clawhark.companion.ui.WatchStage
import ai.etti.clawhark.companion.ui.compactDuration
import ai.etti.clawhark.companion.ui.components.DialMode
import ai.etti.clawhark.companion.ui.components.Eyebrow
import ai.etti.clawhark.companion.ui.components.FlowDiagram
import ai.etti.clawhark.companion.ui.components.GhostButton
import ai.etti.clawhark.companion.ui.components.Hairline
import ai.etti.clawhark.companion.ui.components.Panel
import ai.etti.clawhark.companion.ui.components.PrimaryButton
import ai.etti.clawhark.companion.ui.components.StatusLabel
import ai.etti.clawhark.companion.ui.components.WatchDial
import ai.etti.clawhark.companion.ui.relativeTime
import ai.etti.clawhark.companion.ui.theme.Ink
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private data class DialCopy(
    val mode: DialMode,
    val label: String,
    val labelColor: Color,
    val headline: String,
    val detail: String
)

private fun dialCopy(state: UiState, nowMs: Long): DialCopy {
    val watch = state.watch
    val name = watch.name ?: "your watch"
    val snap = watch.snapshot
    return when (watch.stage) {
        WatchStage.Searching -> DialCopy(DialMode.Absent, "Looking", Ink.TextMuted, "One moment", "Finding your watch")
        WatchStage.NoWatch -> DialCopy(
            DialMode.Absent, "No watch", Ink.TextMuted, "Not paired", "ClawHark runs on a Wear OS watch"
        )
        WatchStage.AppMissing -> DialCopy(
            DialMode.Absent, "Watch found", Ink.Warn, "Nearly", "ClawHark on $name isn't answering yet"
        )
        WatchStage.Installed -> when {
            snap == null -> DialCopy(DialMode.Absent, "Connecting", Ink.TextMuted, "One moment", "Asking $name")
            !watch.reachable -> DialCopy(
                DialMode.Absent, "Out of range", Ink.TextMuted, "Away",
                "Last heard from $name ${relativeTime(watch.snapshotAtMs, nowMs)}"
            )
            !snap.disclosureAccepted -> DialCopy(
                DialMode.Idle, "Needs you", Ink.Warn, "Open watch", "Finish setup in ClawHark on $name"
            )
            !snap.recorderEnabled -> DialCopy(DialMode.Idle, "Off", Ink.TextDim, "Off", "Recording is turned off")
            snap.recording -> DialCopy(
                DialMode.Live, "Recording", Ink.RedBright,
                if (snap.recordingStartedMs > 0) compactDuration(nowMs - snap.recordingStartedMs) else "Live",
                "on $name"
            )
            snap.capturePauseReason != null -> DialCopy(
                DialMode.Idle, "Mic paused", Ink.TextDim, "Paused",
                when (snap.capturePauseReason) {
                    "charging" -> "$name is on its charger"
                    "off_wrist" -> "$name is off wrist"
                    "asleep" -> "Paused while asleep"
                    else -> "$name is checking whether it's being worn"
                }
            )
            else -> DialCopy(DialMode.Idle, "Mic paused", Ink.Warn, "Paused", "Open ClawHark on $name to resume")
        }
    }
}

@Composable
fun HomeScreen(
    state: UiState,
    onRefresh: () -> Unit,
    onSelectWatch: (String?) -> Unit,
    onInstallOnWatch: () -> Unit,
    onConnectDrive: () -> Unit,
    onUploadNow: () -> Unit,
    onOpenAgent: () -> Unit,
    modifier: Modifier = Modifier
) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = System.currentTimeMillis()
        }
    }
    val copy = dialCopy(state, now)
    val snap = state.watch.snapshot

    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("ClawHark", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            IconButton(onClick = onRefresh, enabled = !state.refreshing) {
                if (state.refreshing) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = Ink.TextDim, strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Outlined.Refresh, contentDescription = "Refresh", tint = Ink.TextDim)
                }
            }
        }

        WatchPicker(state, onSelectWatch)

        WatchDial(copy.mode, Modifier.padding(top = 4.dp).widthIn(max = 300.dp).fillMaxWidth(0.82f)) {
            StatusLabel(copy.label, copy.labelColor, live = copy.mode == DialMode.Live)
            Spacer(Modifier.height(10.dp))
            Text(
                copy.headline,
                // Durations are short; words like "Not paired" need the smaller cut to fit the dial.
                style = if (copy.headline.length <= 7) {
                    MaterialTheme.typography.displayMedium
                } else {
                    MaterialTheme.typography.headlineLarge
                },
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false
            )
            Spacer(Modifier.height(6.dp))
            Text(
                copy.detail,
                style = MaterialTheme.typography.bodySmall,
                color = Ink.TextDim,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (state.watch.stage == WatchStage.Installed && snap != null) {
            Spacer(Modifier.height(20.dp))
            Panel(padding = 0.dp) {
                Row(Modifier.fillMaxWidth().padding(vertical = 16.dp)) {
                    Stat(
                        "Battery",
                        snap.batteryLevel?.let { "$it%" } ?: "–",
                        if (snap.batteryCharging) "charging" else "watch"
                    )
                    StatDivider()
                    Stat("On watch", "${snap.pendingChunks}", if (snap.pendingChunks == 1) "file waiting" else "files waiting")
                    StatDivider()
                    Stat(
                        "Last sync",
                        if (snap.lastUploadCompletedMs > 0) relativeTime(snap.lastUploadCompletedMs, now).removeSuffix(" ago") else "–",
                        if (snap.lastUploadCompletedMs > 0) "ago, to Drive" else "nothing yet"
                    )
                }
                Hairline()
                // The watch batches uploads to save battery; this is the "I need it now" button.
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    val uploading = state.busy == "upload"
                    PrimaryButton(
                        text = if (uploading) "Asking your watch" else "Upload now",
                        onClick = onUploadNow,
                        modifier = Modifier.fillMaxWidth(),
                        icon = Icons.Outlined.CloudUpload,
                        enabled = state.watch.reachable && snap.driveLinked && state.busy == null,
                        loading = uploading
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        when {
                            !state.watch.reachable -> "Your watch is out of range, so this can't reach it right now."
                            !snap.driveLinked -> "Connect Drive first; the watch has nowhere to upload to."
                            else -> "Sends everything on the watch to your Drive right away, including what it is " +
                                "recording now. While this phone is nearby, recordings travel through it: the watch " +
                                "hands them over by Bluetooth and the phone does the uploading."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = Ink.TextMuted
                    )
                }
            }
        }

        Spacer(Modifier.height(28.dp))
        SetupSteps(state, onInstallOnWatch, onConnectDrive, onOpenAgent)

        Spacer(Modifier.height(28.dp))
        Eyebrow("How it works", Modifier.fillMaxWidth())
        Spacer(Modifier.height(12.dp))
        Panel {
            FlowDiagram(Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(20.dp))
            Text("No backend. Not even ours.", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            Text(
                "Your watch uploads straight to a ClawHark folder in your own Google Drive. " +
                    "Your agent reads it there. ClawHark runs no servers, has no accounts and collects nothing.",
                style = MaterialTheme.typography.bodyMedium,
                color = Ink.TextDim
            )
        }
        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Stat(label: String, value: String, unit: String) {
    Column(Modifier.weight(1f).padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Eyebrow(label)
        Spacer(Modifier.height(8.dp))
        Text(value, style = MaterialTheme.typography.headlineMedium, maxLines = 1)
        Text(unit, style = MaterialTheme.typography.bodySmall, color = Ink.TextMuted, maxLines = 1)
    }
}

@Composable
private fun StatDivider() {
    Box(Modifier.width(1.dp).height(56.dp).background(Ink.Hairline))
}

private data class Step(
    val title: String,
    val detail: String,
    val done: Boolean,
    val action: String? = null,
    val onAction: (() -> Unit)? = null
)

@Composable
private fun SetupSteps(
    state: UiState,
    onInstallOnWatch: () -> Unit,
    onConnectDrive: () -> Unit,
    onOpenAgent: () -> Unit
) {
    val watch = state.watch
    val name = watch.name ?: "your watch"
    val watchStep = when {
        state.watchReady -> Step("Watch is ready", "ClawHark ${watch.snapshot?.appVersionName.orEmpty()} on $name".trim(), true)
        watch.stage == WatchStage.Installed && watch.snapshot != null -> Step(
            "Finish setup on your watch",
            "Open ClawHark on $name, accept the recording notice and allow the microphone.",
            false
        )
        watch.stage == WatchStage.Installed -> Step("Bring your watch closer", "ClawHark is installed on $name but it isn't answering yet.", false)
        // The phone cannot tell "not installed" from "installed, but too old to answer":
        // both end at the same Play Store page, with Install or Update on it.
        watch.stage == WatchStage.AppMissing && state.installSentToWatch -> Step(
            "Look at your watch",
            "The Play Store is open on $name. Tap Install, or Update if ClawHark is already there. " +
                "This step ticks itself off when the watch answers. Nothing on the watch? " +
                "Open the Play Store there and search for ClawHark.",
            false, "Open it again", onInstallOnWatch
        )
        watch.stage == WatchStage.AppMissing -> Step(
            "Get ClawHark on your watch",
            "$name is connected, but ClawHark isn't answering on it. Install it, or update it " +
                "if it's already there. We'll open the Play Store on the watch for you.",
            false, "Open Play Store on watch", onInstallOnWatch
        )
        else -> Step(
            "Pair a Wear OS watch",
            "ClawHark records on the watch. Pair one with this phone, and it will show up here.",
            false
        )
    }
    val driveStep = when {
        state.drive.handoffPending -> Step(
            "Drive approved",
            "We'll hand the connection to your watch as soon as it's in range.",
            true
        )
        state.driveConnected -> Step("Drive is connected", state.driveEmail ?: "Uploading to Drive › ClawHark", true)
        else -> Step(
            "Connect your Google Drive",
            "Recordings go to a ClawHark folder in your Drive. ClawHark can only see files it created.",
            false, "Connect Drive", onConnectDrive
        )
    }
    val agentStep = if (state.agentHandoffDone) {
        Step("Handed to your agent", "Open the Agent tab any time to copy the prompt again.", true, "Open", onOpenAgent)
    } else {
        Step(
            "Hand it to your agent",
            "One prompt gives your agent the recordings, transcripts and the watch face.",
            false, "Get the prompt", onOpenAgent
        )
    }
    val steps = listOf(watchStep, driveStep, agentStep)
    val firstOpen = steps.indexOfFirst { !it.done }

    Eyebrow(if (firstOpen == -1) "Setup complete" else "Setup · ${steps.count { it.done }} of 3", Modifier.fillMaxWidth())
    Spacer(Modifier.height(12.dp))
    Panel(padding = 0.dp) {
        steps.forEachIndexed { index, step ->
            if (index > 0) Hairline()
            StepRow(index + 1, step, active = index == firstOpen)
        }
    }
}

@Composable
private fun StepRow(number: Int, step: Step, active: Boolean) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (active) Ink.SurfaceRaised else Color.Transparent)
            .padding(20.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Box(
            Modifier
                .size(28.dp)
                .background(if (step.done) Ink.Good.copy(alpha = 0.14f) else Color.Transparent, CircleShape)
                .border(1.dp, if (step.done) Color.Transparent else if (active) Ink.Red else Ink.HairlineStrong, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (step.done) {
                Icon(Icons.Outlined.Check, contentDescription = "Done", tint = Ink.Good, modifier = Modifier.size(16.dp))
            } else {
                Text(
                    "$number",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (active) Ink.RedBright else Ink.TextMuted
                )
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                step.title,
                style = MaterialTheme.typography.titleMedium,
                color = if (step.done || active) Ink.Text else Ink.TextDim
            )
            Spacer(Modifier.height(2.dp))
            Text(step.detail, style = MaterialTheme.typography.bodyMedium, color = Ink.TextDim)
            if (step.action != null && step.onAction != null && !step.done) {
                Spacer(Modifier.height(14.dp))
                if (active) {
                    PrimaryButton(step.action, step.onAction, icon = Icons.AutoMirrored.Outlined.ArrowForward)
                } else {
                    GhostButton(step.action, step.onAction)
                }
            }
        }
    }
}
