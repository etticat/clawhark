package ai.etti.clawhark.companion.ui.screens

import ai.etti.clawhark.companion.ui.LinkFlow
import ai.etti.clawhark.companion.ui.components.Eyebrow
import ai.etti.clawhark.companion.ui.components.GhostButton
import ai.etti.clawhark.companion.ui.components.PrimaryButton
import ai.etti.clawhark.companion.ui.theme.Ink
import ai.etti.clawhark.companion.ui.theme.Mono
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DriveLinkSheet(
    flow: LinkFlow,
    watchName: String?,
    onOpenGoogle: (url: String) -> Unit,
    onCopyCode: (String) -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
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
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = 20.dp, bottom = 24.dp).navigationBarsPadding()) {
            when (flow) {
                is LinkFlow.GoogleSignIn, LinkFlow.Requesting -> {
                    Eyebrow("Google Drive")
                    Spacer(Modifier.height(10.dp))
                    Text(
                        if (flow is LinkFlow.GoogleSignIn) "Choose your Google account" else "Connecting to Google",
                        style = MaterialTheme.typography.headlineLarge
                    )
                    Spacer(Modifier.height(28.dp))
                    CircularProgressIndicator(Modifier.size(28.dp), color = Ink.Red, strokeWidth = 2.5.dp)
                    Spacer(Modifier.height(28.dp))
                }
                is LinkFlow.Awaiting -> {
                    Eyebrow("Google Drive")
                    Spacer(Modifier.height(10.dp))
                    Text("Finish in Google", style = MaterialTheme.typography.headlineLarge)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Google opens with everything filled in. Tap Continue, choose the account " +
                            "you want recordings saved to, and allow. We bring you straight back.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Ink.TextDim
                    )
                    Spacer(Modifier.height(20.dp))
                    PrimaryButton(
                        "Continue with Google",
                        { onOpenGoogle(flow.approvalUrl) },
                        Modifier.fillMaxWidth(),
                        icon = Icons.AutoMirrored.Outlined.OpenInNew
                    )
                    Spacer(Modifier.height(18.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(Modifier.size(14.dp), color = Ink.TextMuted, strokeWidth = 1.5.dp)
                        Text("Waiting for you to allow access", style = MaterialTheme.typography.bodySmall, color = Ink.TextMuted)
                    }
                    Spacer(Modifier.height(18.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(Ink.Background, RoundedCornerShape(16.dp))
                            .border(1.dp, Ink.Hairline, RoundedCornerShape(16.dp))
                            .clickable(role = Role.Button) { onCopyCode(flow.userCode) }
                            .semantics { contentDescription = "Google will show the code ${flow.userCode.toList().joinToString(" ")}. Tap to copy." }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Google will show this code",
                            style = MaterialTheme.typography.bodySmall,
                            color = Ink.TextMuted,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            flow.userCode,
                            style = TextStyle(fontFamily = Mono, fontSize = 15.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.06.em)
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        "ClawHark asks for the narrowest Drive permission Google offers: it can see " +
                            "only the files it creates. Never the rest of your Drive.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Ink.TextMuted
                    )
                }
                is LinkFlow.Done -> {
                    Box(Modifier.size(48.dp).background(Ink.Good.copy(alpha = 0.14f), CircleShape), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Check, contentDescription = null, tint = Ink.Good)
                    }
                    Spacer(Modifier.height(18.dp))
                    Text("Drive is connected", style = MaterialTheme.typography.headlineLarge)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        if (flow.sentToWatch) {
                            "${watchName ?: "Your watch"} has the connection too and will start uploading to Drive › ClawHark."
                        } else {
                            "We'll hand the connection to your watch as soon as it's in range. Nothing else to do."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = Ink.TextDim
                    )
                    Spacer(Modifier.height(24.dp))
                    PrimaryButton("Done", onDismiss, Modifier.fillMaxWidth())
                }
                is LinkFlow.Failed -> {
                    Eyebrow("Google Drive", color = Ink.Warn)
                    Spacer(Modifier.height(10.dp))
                    Text("That didn't connect", style = MaterialTheme.typography.headlineLarge)
                    Spacer(Modifier.height(10.dp))
                    Text(flow.message, style = MaterialTheme.typography.bodyMedium, color = Ink.TextDim)
                    Spacer(Modifier.height(24.dp))
                    PrimaryButton("Try again", onRetry, Modifier.fillMaxWidth())
                    Spacer(Modifier.height(10.dp))
                    GhostButton("Not now", onDismiss, Modifier.fillMaxWidth())
                }
            }
        }
    }
}
