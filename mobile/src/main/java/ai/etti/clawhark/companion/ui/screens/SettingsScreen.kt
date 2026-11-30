package ai.etti.clawhark.companion.ui.screens

import ai.etti.clawhark.companion.BuildConfig
import ai.etti.clawhark.companion.agent.AgentPrompt
import ai.etti.clawhark.companion.ui.UiState
import ai.etti.clawhark.companion.ui.WatchStage
import ai.etti.clawhark.companion.ui.components.Eyebrow
import ai.etti.clawhark.companion.ui.components.GhostButton
import ai.etti.clawhark.companion.ui.components.Hairline
import ai.etti.clawhark.companion.ui.components.Panel
import ai.etti.clawhark.companion.ui.components.PrimaryButton
import ai.etti.clawhark.companion.ui.relativeTime
import ai.etti.clawhark.companion.ui.theme.Ink
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

@Composable
fun SettingsScreen(
    state: UiState,
    onRecorder: (Boolean) -> Unit,
    onPauseWhenNotWorn: (Boolean) -> Unit,
    onSelectWatch: (String?) -> Unit,
    onLinkWatchDrive: () -> Unit,
    onHealth: (Boolean) -> Unit,
    onWifiOnly: (Boolean) -> Unit,
    onDiagnosticsUpload: (Boolean) -> Unit,
    onPhoneRelay: (Boolean) -> Unit,
    onRecordingOnly: () -> Unit,
    onFastFaceUpdates: (Boolean) -> Unit,
    onUploadNow: () -> Unit,
    onRefreshFace: () -> Unit,
    onConnectDrive: () -> Unit,
    onDisconnectDrive: () -> Unit,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var confirmStop by remember(state.watch.nodeId) { mutableStateOf(false) }
    var confirmDisconnect by remember { mutableStateOf(false) }
    val live = state.watch.live
    val snap = state.watch.snapshot
    val controllable = live != null && state.busy == null
    val name = state.watch.name ?: "your watch"

    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(20.dp))
        Text("Settings", style = MaterialTheme.typography.displayMedium)

        Spacer(Modifier.height(28.dp))
        Eyebrow(name)
        WatchPicker(state, onSelectWatch)
        Spacer(Modifier.height(12.dp))
        Panel(padding = 0.dp) {
            if (live == null) {
                Text(
                    when (state.watch.stage) {
                        WatchStage.Installed -> "$name is out of range. These apply the moment it's back, so they're locked for now."
                        WatchStage.AppMissing -> "Install ClawHark on $name to control it from here."
                        else -> "Pair a Wear OS watch to control it from here."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = Ink.Warn,
                    modifier = Modifier.padding(20.dp)
                )
                Hairline()
            }
            ToggleRow(
                "Always-on recording",
                "Keeps the microphone running all day. Turning it off stops all capture.",
                checked = snap?.recorderEnabled ?: false,
                enabled = controllable
            ) { on -> if (on) onRecorder(true) else confirmStop = true }
            if (snap?.pauseWhenNotWorn != null) {
                Hairline()
                ToggleRow(
                    "Pause when switching watches",
                    "Pauses on the charger, and off the wrist on watches with a wear sensor.",
                    checked = snap.pauseWhenNotWorn == true,
                    enabled = controllable,
                    onChange = onPauseWhenNotWorn
                )
            }
            if (state.drive.phoneLinked && live?.driveLinked == false && live.disclosureAccepted) {
                Hairline()
                TextButton(onClick = onLinkWatchDrive, enabled = controllable, modifier = Modifier.padding(8.dp)) {
                    Text("Connect $name to this phone's Drive")
                }
            }
            Hairline()
            ToggleRow(
                "Heart rate, stress and movement",
                "The watch's health sensors. Off saves battery and removes heart rate and stress from the " +
                    "watch face; the microphone is unaffected.",
                checked = snap?.healthMonitoringEnabled ?: false,
                enabled = controllable,
                onChange = onHealth
            )
            Hairline()
            ToggleRow(
                "Send health and diagnostics to Drive",
                "Off means recordings are the only thing that leaves the watch. Health data and logs stay " +
                    "on the watch for a few days, then are discarded.",
                checked = snap?.diagnosticsUploadEnabled ?: false,
                enabled = controllable,
                onChange = onDiagnosticsUpload
            )
            if (snap != null && (snap.healthMonitoringEnabled || snap.diagnosticsUploadEnabled)) {
                Hairline()
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text("Just the microphone?", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Turns both of the above off in one go.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Ink.TextDim
                        )
                    }
                    GhostButton("Recording only", onRecordingOnly, enabled = controllable)
                }
            }
            Hairline()
            ToggleRow(
                "Upload through this phone",
                "When the phone is nearby the watch hands recordings over by Bluetooth and the phone uploads " +
                    "them, which saves the watch's battery. Off makes the watch always upload by itself.",
                checked = snap?.phoneRelayEnabled ?: false,
                enabled = controllable,
                onChange = onPhoneRelay
            )
            Hairline()
            ToggleRow(
                "Upload on Wi-Fi only",
                "For the times the watch uploads by itself: hold recordings until it's on Wi-Fi.",
                checked = snap?.uploadWifiOnly ?: false,
                enabled = controllable,
                onChange = onWifiOnly
            )
            Hairline()
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostButton("Upload now", onUploadNow, Modifier.weight(1f), enabled = controllable)
                GhostButton("Sync face", onRefreshFace, Modifier.weight(1f), enabled = controllable)
            }
        }

        if (BuildConfig.FACE_WATCH_SERVICE) {
        Spacer(Modifier.height(28.dp))
        Eyebrow("Watch face")
        Spacer(Modifier.height(12.dp))
        Panel(padding = 0.dp) {
            ToggleRow(
                "Instant watch face updates",
                "This phone checks your Drive every minute and tells the watch the moment your agent " +
                    "publishes a new face, instead of the watch checking every 30 minutes. Shows a quiet " +
                    "notification on this phone while it runs.",
                checked = state.fastFaceUpdates,
                enabled = true,
                onChange = onFastFaceUpdates
            )
        }
        }

        Spacer(Modifier.height(28.dp))
        Eyebrow("Google Drive")
        Spacer(Modifier.height(12.dp))
        Panel {
            if (state.driveConnected) {
                Text(state.driveEmail ?: "Connected", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                val overview = state.drive.overview
                Text(
                    when {
                        state.drive.handoffPending -> "Approved here. Waiting to hand the connection to your watch."
                        overview?.latestRecordingAtMs?.let { it > 0 } == true ->
                            "Drive › ClawHark · newest recording ${relativeTime(overview.latestRecordingAtMs)}"
                        overview != null && !overview.folderFound ->
                            "Connected. The ClawHark folder appears after the first upload."
                        !state.drive.phoneLinked -> "Connected on your watch. Recordings upload to Drive › ClawHark."
                        else -> "Recordings upload to Drive › ClawHark."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = Ink.TextDim
                )
                Spacer(Modifier.height(16.dp))
                GhostButton("Disconnect Drive", { confirmDisconnect = true }, danger = true, enabled = state.busy == null)
            } else {
                Text("Not connected", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Recordings stay on the watch until you connect a Drive to send them to.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Ink.TextDim
                )
                Spacer(Modifier.height(16.dp))
                PrimaryButton("Connect Drive", onConnectDrive, enabled = state.oauthConfigured)
            }
        }

        Spacer(Modifier.height(28.dp))
        Eyebrow("Privacy")
        Spacer(Modifier.height(12.dp))
        Panel(padding = 0.dp) {
            Text(
                "ClawHark has no backend. No account, no analytics, no tracking. This app talks to " +
                    "your watch over Bluetooth and to Google Drive: to connect it, and to upload " +
                    "what you record on this phone or what your watch hands over. That is all.",
                style = MaterialTheme.typography.bodyMedium,
                color = Ink.TextDim,
                modifier = Modifier.padding(20.dp)
            )
            Hairline()
            LinkRow("Privacy policy", "What is stored, and where") { onOpenUrl("${AgentPrompt.REPO_URL}/blob/main/PRIVACY.md") }
            Hairline()
            LinkRow("Source code", "MIT licensed on GitHub") { onOpenUrl(AgentPrompt.REPO_URL) }
        }

        Spacer(Modifier.height(24.dp))
        Text(
            buildString {
                append("ClawHark ${BuildConfig.VERSION_NAME} on this phone")
                snap?.appVersionName?.takeIf { it.isNotBlank() }?.let { append(" · $it on $name") }
            },
            style = MaterialTheme.typography.labelSmall,
            color = Ink.TextMuted
        )
        Spacer(Modifier.height(28.dp))
    }

    if (confirmStop) {
        ConfirmDialog(
            title = "Stop recording?",
            body = "Your watch stops capturing audio until you turn this back on. To start again you may need to open ClawHark on the watch.",
            confirm = "Stop recording",
            onConfirm = {
                confirmStop = false
                onRecorder(false)
            },
            onDismiss = { confirmStop = false }
        )
    }
    if (confirmDisconnect) {
        ConfirmDialog(
            title = "Disconnect Drive?",
            body = "This revokes ClawHark's access for your watch, this phone and any agent you set up. Files already in your Drive stay there. New recordings wait on the watch.",
            confirm = "Disconnect",
            onConfirm = {
                confirmDisconnect = false
                onDisconnectDrive()
            },
            onDismiss = { confirmDisconnect = false }
        )
    }
}

@Composable
private fun ToggleRow(title: String, detail: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = if (enabled) Ink.Text else Ink.TextDim)
            Spacer(Modifier.height(2.dp))
            Text(detail, style = MaterialTheme.typography.bodySmall, color = if (enabled) Ink.TextDim else Ink.TextMuted)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled, colors = clawSwitchColors())
    }
}

@Composable
private fun ConfirmDialog(title: String, body: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ink.SurfaceRaised,
        titleContentColor = Ink.Text,
        textContentColor = Ink.TextDim,
        title = { Text(title, style = MaterialTheme.typography.headlineMedium) },
        text = { Text(body, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(confirm, color = Ink.RedBright, style = MaterialTheme.typography.labelLarge) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Keep it", color = Ink.Text, style = MaterialTheme.typography.labelLarge) }
        }
    )
}
