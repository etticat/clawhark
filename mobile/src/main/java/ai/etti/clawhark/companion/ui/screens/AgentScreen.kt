package ai.etti.clawhark.companion.ui.screens

import ai.etti.clawhark.companion.agent.AgentPrompt
import ai.etti.clawhark.companion.agent.AgentScope
import ai.etti.clawhark.companion.ui.UiState
import ai.etti.clawhark.companion.ui.components.Eyebrow
import ai.etti.clawhark.companion.ui.components.GhostButton
import ai.etti.clawhark.companion.ui.components.Hairline
import ai.etti.clawhark.companion.ui.components.Panel
import ai.etti.clawhark.companion.ui.components.PrimaryButton
import ai.etti.clawhark.companion.ui.theme.Ink
import ai.etti.clawhark.companion.ui.theme.Mono
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private val AGENTS = listOf("OpenClaw", "Hermes", "Claude Code", "Codex", "Grok", "Muse", "any agent with a shell")

@Composable
fun AgentScreen(
    state: UiState,
    prompt: String?,
    onToggleScope: (AgentScope) -> Unit,
    onCopy: (String) -> Unit,
    onShare: (String) -> Unit,
    onOpenUrl: (String) -> Unit,
    onConnectDrive: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier.verticalScroll(rememberScrollState())) {
        Column(Modifier.padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(20.dp))
            Eyebrow("Agent-first", color = Ink.RedBright)
            Spacer(Modifier.height(10.dp))
            Text("Hand it to\nyour agent.", style = MaterialTheme.typography.displayMedium)
            Spacer(Modifier.height(12.dp))
            Text(
                "ClawHark has no assistant of its own. It gives yours ears. Paste one prompt into the " +
                    "agent you already use and it takes over: recordings, transcripts, the watch face.",
                style = MaterialTheme.typography.bodyLarge,
                color = Ink.TextDim
            )
        }
        Spacer(Modifier.height(16.dp))
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AGENTS.forEach { name ->
                Text(
                    name,
                    style = MaterialTheme.typography.labelMedium,
                    color = Ink.TextDim,
                    modifier = Modifier
                        .background(Ink.Surface, MaterialTheme.shapes.small)
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                )
            }
        }

        Column(Modifier.padding(horizontal = 20.dp)) {
            if (!state.driveConnected) {
                Spacer(Modifier.height(24.dp))
                Panel(raised = true) {
                    Text("Connect Drive first", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Your agent reads recordings from your Drive, so there's nothing for it to find yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Ink.TextDim
                    )
                    Spacer(Modifier.height(14.dp))
                    GhostButton("Connect Drive", onConnectDrive)
                }
            }

            Spacer(Modifier.height(28.dp))
            Eyebrow("What it should set up")
            Spacer(Modifier.height(12.dp))
            Panel(padding = 0.dp) {
                ScopeRow("Recordings", "Pull new audio from your Drive on a schedule.", checked = true, locked = true) {}
                AgentScope.entries.forEach { scope ->
                    Hairline()
                    ScopeRow(scope.title, scope.blurb, checked = scope in state.agentScopes, locked = false) {
                        onToggleScope(scope)
                    }
                }
            }

            Spacer(Modifier.height(28.dp))
            Eyebrow("Your prompt")
            Spacer(Modifier.height(12.dp))
            if (prompt == null) {
                Panel(raised = true) {
                    Text("This build can't make a prompt", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "It was built without a Google OAuth client (oauth_config.json), so there's " +
                            "nothing for an agent to connect with. Install ClawHark from Google Play, " +
                            "or add the file and rebuild.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Ink.TextDim
                    )
                }
            } else {
                PromptPanel(prompt, onCopy, onShare)
                Spacer(Modifier.height(14.dp))
                Text(
                    "Your agent will show you a short Google code to approve. That gives it its own " +
                        "access to your ClawHark folder, and only that folder. Nothing passes through us.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Ink.TextMuted
                )
            }

            Spacer(Modifier.height(28.dp))
            Eyebrow("For the curious")
            Spacer(Modifier.height(12.dp))
            Panel(padding = 0.dp) {
                LinkRow("Read the agent guide", "The exact steps your agent follows") { onOpenUrl(AgentPrompt.GUIDE_URL) }
                Hairline()
                LinkRow("Source on GitHub", "MIT licensed. Audit every line.") { onOpenUrl(AgentPrompt.REPO_URL) }
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun PromptPanel(prompt: String, onCopy: (String) -> Unit, onShare: (String) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(2200)
            copied = false
        }
    }
    Panel(raised = true, padding = 0.dp) {
        Box(Modifier.fillMaxWidth().animateContentSize()) {
            Text(
                prompt,
                style = TextStyle(fontFamily = Mono, fontSize = 12.sp, lineHeight = 19.sp, color = Ink.Text),
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (expanded) Modifier else Modifier.heightIn(max = 208.dp).clipToBounds())
                    .padding(20.dp)
            )
            if (!expanded) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(96.dp)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Ink.SurfaceRaised)))
                )
            }
        }
        Text(
            if (expanded) "Show less" else "Read the whole prompt",
            style = MaterialTheme.typography.labelMedium,
            color = Ink.TextDim,
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(horizontal = 20.dp, vertical = 14.dp)
        )
        Hairline()
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PrimaryButton(
                if (copied) "Copied" else "Copy prompt",
                onClick = {
                    onCopy(prompt)
                    copied = true
                },
                icon = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                modifier = Modifier.weight(1f)
            )
            GhostButton("Share", { onShare(prompt) }, icon = Icons.Outlined.IosShare)
        }
    }
}

@Composable
private fun ScopeRow(title: String, detail: String, checked: Boolean, locked: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(
                if (locked) Modifier
                else Modifier.toggleable(checked, role = Role.Switch, onValueChange = { onToggle() })
            )
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = Ink.TextDim)
        }
        if (locked) {
            Eyebrow("Always")
        } else {
            Switch(checked = checked, onCheckedChange = null, colors = clawSwitchColors())
        }
    }
}

@Composable
fun clawSwitchColors() = SwitchDefaults.colors(
    checkedThumbColor = Color.White,
    checkedTrackColor = Ink.Red,
    checkedBorderColor = Ink.Red,
    uncheckedThumbColor = Ink.TextMuted,
    uncheckedTrackColor = Ink.Background,
    uncheckedBorderColor = Ink.HairlineStrong,
    disabledCheckedTrackColor = Ink.Red.copy(alpha = 0.35f),
    disabledCheckedThumbColor = Ink.TextDim,
    disabledCheckedBorderColor = Color.Transparent,
    disabledUncheckedTrackColor = Ink.Background,
    disabledUncheckedThumbColor = Ink.Hairline,
    disabledUncheckedBorderColor = Ink.Hairline
)

@Composable
fun LinkRow(title: String, detail: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = Ink.TextDim)
        }
        Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, tint = Ink.TextMuted, modifier = Modifier.size(18.dp))
    }
}
