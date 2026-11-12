package ai.etti.clawhark

import java.util.Locale

object WatchFaceCenterText {
    fun lines(presentation: ClawHarkPresentation): List<String> {
        val sourceLines = if (presentation.mode == "agent_drive") {
            presentation.evidence
        } else {
            listOf(presentation.title) + presentation.detailText
                .replace(" \u00b7 ", "\n")
                .replace(" / ", "\n")
                .split(Regex("\\r?\\n"))
        }
        return sourceLines
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.US) }
            .take(MAX_CENTER_LINES)
    }

    fun title(presentation: ClawHarkPresentation): String {
        return lines(presentation).firstOrNull() ?: presentation.title
    }

    fun body(presentation: ClawHarkPresentation): String {
        return lines(presentation).drop(1).joinToString("\n")
    }

    fun wffBody(presentation: ClawHarkPresentation): String {
        // Samsung's WFF expression renderer removes ASCII newlines and renders
        // Unicode line separators as tofu. Keep items atomic with a bullet/NBSP;
        // the round-safe fixed-width WFF column then wraps each item distinctly.
        return lines(presentation)
            .drop(1)
            .joinToString(" ") { "\u2022\u00a0$it" }
    }

    fun complicationText(presentation: ClawHarkPresentation): String {
        return lines(presentation).joinToString("\n")
    }

    fun all(presentation: ClawHarkPresentation): String {
        return lines(presentation).joinToString("\n")
    }

    private const val MAX_CENTER_LINES = 4
}
