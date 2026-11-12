package ai.etti.clawhark.companion.ui.screens

import ai.etti.clawhark.companion.ui.components.DialMode
import ai.etti.clawhark.companion.ui.components.Eyebrow
import ai.etti.clawhark.companion.ui.components.FlowDiagram
import ai.etti.clawhark.companion.ui.components.Panel
import ai.etti.clawhark.companion.ui.components.PrimaryButton
import ai.etti.clawhark.companion.ui.components.StatusLabel
import ai.etti.clawhark.companion.ui.components.WatchDial
import ai.etti.clawhark.companion.ui.theme.Ink
import ai.etti.clawhark.companion.ui.theme.Mono
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private data class Page(val eyebrow: String, val title: String, val body: String)

private val PAGES = listOf(
    Page(
        "Your watch, listening",
        "A private AI wearable, on the watch you own.",
        "ClawHark records all day from your Wear OS watch. This app sets it up, and can record in its place when the watch can't."
    ),
    Page(
        "No backend",
        "Everything lives in your Google Drive.",
        "Audio goes straight from your devices to a folder in your own Drive. ClawHark runs no servers, has no accounts and collects nothing."
    ),
    Page(
        "Agent-first",
        "Then you hand it to your agent.",
        "One prompt gives the agent you already use your recordings, transcripts and the watch face. It runs things from there."
    )
)

@Composable
fun OnboardingScreen(onDone: () -> Unit, modifier: Modifier = Modifier) {
    val pager = rememberPagerState(pageCount = { PAGES.size })
    val scope = rememberCoroutineScope()
    val last = pager.currentPage == PAGES.lastIndex
    BackHandler(enabled = pager.currentPage > 0) {
        scope.launch { pager.animateScrollToPage(pager.currentPage - 1) }
    }

    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDone) {
                Text("Skip", color = if (last) Ink.Background else Ink.TextDim, style = MaterialTheme.typography.labelLarge)
            }
        }
        HorizontalPager(pager, Modifier.weight(1f)) { index ->
            val page = PAGES[index]
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp)) {
                Box(Modifier.fillMaxWidth().height(280.dp), contentAlignment = Alignment.Center) {
                    when (index) {
                        0 -> WatchDial(DialMode.Live, Modifier.widthIn(max = 250.dp)) {
                            StatusLabel("Recording", Ink.RedBright, live = true)
                            Spacer(Modifier.height(10.dp))
                            Text("5h 42m", style = MaterialTheme.typography.displayMedium)
                        }
                        1 -> FlowDiagram()
                        else -> Panel(raised = true) {
                            Eyebrow("Prompt")
                            Spacer(Modifier.height(12.dp))
                            Text(
                                "Set up ClawHark for me.\n\nMy watch records continuously and syncs to a ClawHark/ folder in my own Google Drive…",
                                style = TextStyle(fontFamily = Mono, fontSize = 13.sp, lineHeight = 20.sp, color = Ink.Text)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Eyebrow(page.eyebrow, color = Ink.RedBright)
                Spacer(Modifier.height(12.dp))
                Text(page.title, style = MaterialTheme.typography.displayMedium)
                Spacer(Modifier.height(14.dp))
                Text(page.body, style = MaterialTheme.typography.bodyLarge, color = Ink.TextDim)
                Spacer(Modifier.height(24.dp))
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 28.dp).padding(bottom = 24.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PAGES.indices.forEach { i ->
                    val width by animateDpAsState(if (i == pager.currentPage) 22.dp else 6.dp, label = "pip")
                    Box(
                        Modifier.height(6.dp).width(width)
                            .background(if (i == pager.currentPage) Ink.Red else Ink.HairlineStrong, CircleShape)
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
            PrimaryButton(
                if (last) "Set up ClawHark" else "Continue",
                onClick = {
                    if (last) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
