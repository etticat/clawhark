package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Random

class NotificationTextPolicyTest {
    @Test
    fun defaultListeningPhraseWindowIsHoursNotSeconds() {
        assertEquals(3 * 60 * 60 * 1000L, NotificationTextPolicy.LISTENING_PHRASE_REFRESH_MS)
    }

    @Test
    fun listeningPhraseDoesNotRotateBeforeRefreshWindow() {
        val rotator = ListeningNotificationPhraseRotator(
            phrases = listOf("first", "second"),
            random = SequenceRandom(0, 1),
            refreshIntervalMs = 1_000L
        )

        assertEquals("first", rotator.phrase(nowMs = 10_000L))
        assertEquals("first", rotator.phrase(nowMs = 10_999L))
    }

    @Test
    fun listeningPhraseCanRotateAfterRefreshWindow() {
        val rotator = ListeningNotificationPhraseRotator(
            phrases = listOf("first", "second"),
            random = SequenceRandom(0, 1),
            refreshIntervalMs = 1_000L
        )

        assertEquals("first", rotator.phrase(nowMs = 10_000L))
        assertEquals("second", rotator.phrase(nowMs = 11_000L))
        assertEquals("second", rotator.phrase(nowMs = 11_500L))
    }

    @Test
    fun listeningPhraseSurvivesClockMovingBackwards() {
        val rotator = ListeningNotificationPhraseRotator(
            phrases = listOf("first", "second"),
            random = SequenceRandom(0, 1),
            refreshIntervalMs = 1_000L
        )

        assertEquals("first", rotator.phrase(nowMs = 10_000L))
        assertEquals("first", rotator.phrase(nowMs = 9_000L))
    }

    @Test
    fun emptyPhraseListUsesStableFallback() {
        val rotator = ListeningNotificationPhraseRotator(
            phrases = emptyList(),
            random = SequenceRandom(0),
            refreshIntervalMs = 1_000L
        )

        assertEquals(NotificationTextPolicy.FALLBACK_LISTENING_PHRASE, rotator.phrase(nowMs = 10_000L))
        assertEquals(NotificationTextPolicy.FALLBACK_LISTENING_PHRASE, rotator.phrase(nowMs = 10_999L))
    }

    @Test
    fun listeningPhraseCanResumePersistedWindowAfterServiceRestart() {
        val selections = mutableListOf<Pair<String, Long>>()
        val firstInstance = ListeningNotificationPhraseRotator(
            phrases = listOf("first", "second"),
            random = SequenceRandom(0),
            refreshIntervalMs = 1_000L,
            onPhraseSelected = { phrase, selectedAtMs -> selections += phrase to selectedAtMs }
        )

        assertEquals("first", firstInstance.phrase(nowMs = 10_000L))
        assertEquals(listOf("first" to 10_000L), selections)

        val restartedInstance = ListeningNotificationPhraseRotator(
            phrases = listOf("first", "second"),
            random = SequenceRandom(1),
            refreshIntervalMs = 1_000L,
            initialPhrase = selections.last().first,
            initialSelectedAtMs = selections.last().second,
            onPhraseSelected = { phrase, selectedAtMs -> selections += phrase to selectedAtMs }
        )

        assertEquals("first", restartedInstance.phrase(nowMs = 10_999L))
        assertEquals(listOf("first" to 10_000L), selections)
        assertEquals("second", restartedInstance.phrase(nowMs = 11_000L))
        assertEquals(listOf("first" to 10_000L, "second" to 11_000L), selections)
    }

    private class SequenceRandom(vararg values: Int) : Random() {
        private val sequence = values.toList().ifEmpty { listOf(0) }
        private var index = 0

        override fun nextInt(bound: Int): Int {
            val value = sequence[index % sequence.size]
            index += 1
            return value.floorMod(bound)
        }

        private fun Int.floorMod(bound: Int): Int {
            return ((this % bound) + bound) % bound
        }
    }
}
