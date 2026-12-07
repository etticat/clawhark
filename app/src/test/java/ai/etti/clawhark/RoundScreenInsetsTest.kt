package ai.etti.clawhark

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RoundScreenInsetsTest {
    @Test
    fun insetMatchesTheInscribedSquareOfARoundScreen() {
        // (1 - 1/sqrt(2)) / 2 of the diameter keeps content inside the circle at mid-screen.
        assertEquals(66, RoundScreenInsets.insetPx(454))
        assertEquals(70, RoundScreenInsets.insetPx(480))
        assertEquals(56, RoundScreenInsets.insetPx(384))
    }

    @Test
    fun everyScrollingScreenAppliesRoundInsets() {
        // Play rejected watch versionCode 27 (Wear quality: watch shapes) because the main
        // screen's text ran into the curved edge of a round watch.
        val activities = mapOf(
            "MainActivity" to "RoundScreenInsets.apply(rootScroll)",
            "SettingsActivity" to "RoundScreenInsets.apply(findViewById(R.id.settingsScroll))",
            "AgentFaceActivity" to "RoundScreenInsets.apply(findViewById(R.id.agentFaceScroll))"
        )
        activities.forEach { (name, call) ->
            val source = File("src/main/java/ai/etti/clawhark/$name.kt").readText()
            assertTrue("$name must keep its content inside round screens", source.contains(call))
        }
        val agentFaceLayout = File("src/main/res/layout/activity_agent_face.xml").readText()
        assertTrue(agentFaceLayout.contains("android:id=\"@+id/agentFaceScroll\""))
    }
}
