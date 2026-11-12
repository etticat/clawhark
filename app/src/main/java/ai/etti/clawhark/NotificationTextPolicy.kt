package ai.etti.clawhark

import java.util.Random

internal object NotificationTextPolicy {
    const val PREFS = "notification_text"
    const val KEY_LISTENING_PHRASE = "listening_phrase"
    const val KEY_LISTENING_PHRASE_SELECTED_AT_MS = "listening_phrase_selected_at_ms"
    const val LISTENING_PHRASE_REFRESH_MS = 3 * 60 * 60 * 1000L
    const val FALLBACK_LISTENING_PHRASE = "Listening quietly..."

    val LISTENING_PHRASES = listOf(
        "Listening...",
        "Tuning in...",
        "Keeping an ear out...",
        "Catching the thread...",
        "Recording quietly...",
        "Still listening...",
        "Listening in the background..."
    )
}

internal class ListeningNotificationPhraseRotator(
    private val phrases: List<String> = NotificationTextPolicy.LISTENING_PHRASES,
    private val random: Random = Random(),
    private val refreshIntervalMs: Long = NotificationTextPolicy.LISTENING_PHRASE_REFRESH_MS,
    initialPhrase: String? = null,
    initialSelectedAtMs: Long = 0L,
    private val onPhraseSelected: (phrase: String, selectedAtMs: Long) -> Unit = { _, _ -> }
) {
    private var currentPhrase: String? = initialPhrase?.takeIf { it.isNotBlank() }
    private var selectedAtMs: Long = if (currentPhrase != null) initialSelectedAtMs else 0L

    fun phrase(nowMs: Long): String {
        val existing = currentPhrase
        if (existing != null && nowMs - selectedAtMs < refreshIntervalMs) {
            return existing
        }

        val selectable = phrases.filter { it.isNotBlank() }
        val next = selectable
            .takeIf { it.isNotEmpty() }
            ?.let { it[random.nextInt(it.size)] }
            ?: NotificationTextPolicy.FALLBACK_LISTENING_PHRASE
        currentPhrase = next
        selectedAtMs = nowMs
        onPhraseSelected(next, nowMs)
        return next
    }
}
