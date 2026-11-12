package ai.etti.clawhark

import java.util.Locale

object AgentDynamicContextContract {
    const val MIN_VISIBLE_LINES = 3
    const val MAX_LARGE_TEXT_CHARS = 14
    const val MAX_HEADLINE_CHARS = 42
    const val MAX_MESSAGE_CHARS = 120
    const val MAX_EVIDENCE_LINES = 3

    fun normalizeMode(mode: String): String {
        val normalized = mode
            .lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .ifBlank { "context" }
        return if (normalized.startsWith("agent_")) normalized else "agent_$normalized"
    }

    fun defaultLargeText(normalizedMode: String, headline: String): String {
        return when {
            normalizedMode == "agent_weather" && headline.contains("rain", ignoreCase = true) -> "RAIN"
            normalizedMode == "agent_commute" -> "LEAVE"
            else -> headline
        }
    }

    fun evidenceLines(
        explicit: List<String>,
        payload: AgentFacePayload,
        exclude: List<String>
    ): List<String> {
        val excluded = exclude
            .map(::normalizeVisibleLine)
            .filter { it.isNotEmpty() }
            .map { it.lowercase(Locale.US) }
            .toSet()
        return buildList {
            addAll(explicit)
            addAll(payload.watchFaceLines)
            addAll(payload.displayItems(limit = MAX_EVIDENCE_LINES))
        }
            .map(::normalizeVisibleLine)
            .filter { it.isNotEmpty() }
            .filter { it.lowercase(Locale.US) !in excluded }
            .distinctBy { it.lowercase(Locale.US) }
            .take(MAX_EVIDENCE_LINES)
    }

    fun hasMinimumVisibleLines(
        largeText: String,
        headline: String,
        message: String,
        evidence: List<String>
    ): Boolean {
        return visibleLineCount(largeText, headline, message, evidence) >= MIN_VISIBLE_LINES
    }

    fun visibleLineCount(
        largeText: String,
        headline: String,
        message: String,
        evidence: List<String>
    ): Int {
        return listOf(largeText, headline, message)
            .plus(evidence)
            .map(::normalizeVisibleLine)
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.US) }
            .size
    }

    fun normalizeVisibleLine(value: String): String =
        value.replace(Regex("\\s+"), " ").trim()
}
