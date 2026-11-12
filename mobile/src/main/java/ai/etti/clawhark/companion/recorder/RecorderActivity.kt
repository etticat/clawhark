package ai.etti.clawhark.companion.recorder

import ai.etti.clawhark.companion.ui.screens.RecorderScreen
import ai.etti.clawhark.companion.ui.theme.ClawHarkTheme
import ai.etti.clawhark.companion.ui.theme.Ink
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier

/**
 * The recorder on its own, opened from its notifications. It exists so that "tap to resume"
 * lands on a real, visible screen: Android only lets a microphone service start from one.
 * The same [RecorderScreen] is mounted as a tab in the main activity.
 */
class RecorderActivity : ComponentActivity() {
    /** Bumped each time a notification asks for the recording to be resumed. */
    private val resumeRequests = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) noteResumeRequest(intent)
        setContent {
            ClawHarkTheme {
                Box(Modifier.fillMaxSize().background(Ink.Background).systemBarsPadding()) {
                    RecorderScreen(Modifier.fillMaxSize(), resumeRequest = resumeRequests.intValue)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        noteResumeRequest(intent)
    }

    private fun noteResumeRequest(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_RESUME, false) == true) {
            intent.removeExtra(EXTRA_RESUME)
            resumeRequests.intValue += 1
        }
    }

    companion object {
        const val EXTRA_RESUME = "ai.etti.clawhark.companion.recorder.RESUME"
    }
}
