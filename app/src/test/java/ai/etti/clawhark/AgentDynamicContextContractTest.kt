package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentDynamicContextContractTest {
    @Test
    fun normalizesCompanionModesToAgentNamespace() {
        assertEquals("agent_weather", AgentDynamicContextContract.normalizeMode("weather"))
        assertEquals("agent_leave_now", AgentDynamicContextContract.normalizeMode("Leave now"))
        assertEquals("agent_weather", AgentDynamicContextContract.normalizeMode("agent_weather"))
        assertEquals("agent_context", AgentDynamicContextContract.normalizeMode("   "))
    }

    @Test
    fun countsDistinctVisibleLinesAfterWhitespaceAndCaseNormalization() {
        assertFalse(
            AgentDynamicContextContract.hasMinimumVisibleLines(
                largeText = "RAIN",
                headline = " rain ",
                message = "RAIN",
                evidence = listOf(" rain ")
            )
        )
        assertTrue(
            AgentDynamicContextContract.hasMinimumVisibleLines(
                largeText = "RAIN",
                headline = "Rain soon",
                message = "Take umbrella",
                evidence = listOf("Rain soon", "Leave 07:40")
            )
        )
        assertEquals(
            4,
            AgentDynamicContextContract.visibleLineCount(
                largeText = "RAIN",
                headline = "Rain soon",
                message = "Take umbrella",
                evidence = listOf("Rain soon", "Leave 07:40")
            )
        )
    }

    @Test
    fun evidenceLinesUseDriveCopyAndExcludeAlreadyVisibleText() {
        val payload = AgentFacePayload(
            headline = "Bring umbrella",
            message = "Take umbrella",
            watchFaceLines = listOf("RAIN", "Take umbrella", "Train 07:52"),
            items = listOf(AgentFaceItem("Rain starts 08:10", "weather"))
        )

        assertEquals(
            listOf("RAIN", "Train 07:52", "weather: Rain starts 08:10"),
            AgentDynamicContextContract.evidenceLines(
                explicit = listOf("  Take umbrella  ", "RAIN"),
                payload = payload,
                exclude = listOf("Take umbrella")
            )
        )
    }
}
