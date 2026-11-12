package ai.etti.clawhark

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AgentWatchFaceTapContractTest {
    @Test
    fun appRenderedWatchfaceDoesNotDrawRoutineRecorderOrPayloadAgeStatus() {
        val source = File("src/main/java/ai/etti/clawhark/AgentWatchFaceService.kt").readText()

        assertTrue(source.contains("WatchFaceMetricLabels.from(status, nowMs)"))
        assertTrue(!source.contains("normalStatusLabel"))
        assertTrue(!source.contains("payload.ageLabel(nowMs)"))
        assertTrue(!source.contains("\"REC /"))
        assertTrue(!source.contains("\"OFF /"))
    }

    @Test
    fun watchfaceTapOpensVisibleClawHarkAgentFacePath() {
        val source = File("src/main/java/ai/etti/clawhark/AgentWatchFaceService.kt").readText()

        assertTrue(source.contains(".setTapListener"))
        assertTrue(source.contains("tapType == TapType.UP"))
        assertTrue(source.contains("Intent(this, AgentFaceActivity::class.java)"))
        assertTrue(source.contains("Intent.FLAG_ACTIVITY_NEW_TASK"))
        assertTrue(source.contains("""putExtra(RecordingService.EXTRA_REASON, "watchface-tap")"""))
    }

    @Test
    fun wffWatchfaceTapOpensVisibleClawHarkAgentFacePath() {
        val watchface = File("../watchface/src/main/res/raw/watchface.xml").readText()

        assertTrue(watchface.contains("""<Launch target="ai.etti.clawhark/ai.etti.clawhark.AgentFaceActivity" />"""))
        assertTrue(!watchface.contains("""<Launch target="ai.etti.clawhark/ai.etti.clawhark.MainActivity" />"""))
        assertTrue(watchface.contains("""<Fill color="#01000000" />"""))
    }

    @Test
    fun agentFaceUsesWatchfaceTapReasonForVisibleMicRearm() {
        val source = File("src/main/java/ai/etti/clawhark/AgentFaceActivity.kt").readText()

        assertTrue(source.contains("ensureRecordingStarted(reason = visibleLaunchReason())"))
        assertTrue(source.contains("intent?.getStringExtra(RecordingService.EXTRA_REASON)"))
        assertTrue(source.contains("\"agent-face-visible\""))
    }
}
