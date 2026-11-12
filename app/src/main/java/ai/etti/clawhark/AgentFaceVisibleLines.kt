package ai.etti.clawhark

import java.util.Locale

object AgentFaceVisibleLines {
    const val MIN_LINES = 3
    const val MAX_LINES = 4
    const val MAX_LINE_CHARS = 34
    const val MAX_TITLE_CHARS = 40

    fun normalDriveLines(payload: AgentFacePayload, nowMs: Long): List<String> {
        if (!payload.driveBacked) return emptyList()
        if (payload.isExpired(nowMs)) return emptyList()
        return driveContentLines(payload)
    }

    fun lastKnownDriveLines(payload: AgentFacePayload): List<String> {
        if (!payload.driveBacked) return emptyList()
        val rootLines = driveContentLines(payload)
        if (rootLines.isNotEmpty()) return rootLines
        return payload.dynamicContext
            ?.watchFaceLines
            ?.flatMap { it.toWatchFaceLines(MAX_LINE_CHARS) }
            ?.filter { it.isNotEmpty() }
            ?.distinctDriveContent()
            ?.take(MAX_LINES)
            ?.takeIf { it.size >= MIN_LINES }
            .orEmpty()
    }

    fun driveContentLines(payload: AgentFacePayload): List<String> {
        val explicit = payload.watchFaceLines
            .flatMap { it.toWatchFaceLines(MAX_LINE_CHARS) }
            .filter { it.isNotEmpty() }
            .distinctDriveContent()
            .take(MAX_LINES)

        if (explicit.size >= MIN_LINES) return explicit
        if (payload.controlPlaneVerified()) return emptyList()

        val derived = buildList {
            payload.headline.toWatchFacePart(MAX_LINE_CHARS).takeIf { it.isNotEmpty() }?.let(::add)
            addAll(payload.message.toWatchFaceLines(MAX_LINE_CHARS))
            addAll(payload.displayItems(limit = 3).map { it.toWatchFacePart(MAX_LINE_CHARS) })
        }
            .filter { it.isNotEmpty() }
            .distinctDriveContent()
            .take(MAX_LINES)

        val content = if (explicit.isNotEmpty()) {
            (explicit + derived).distinctDriveContent().take(MAX_LINES)
        } else {
            derived
        }

        return content.takeIf { it.size >= MIN_LINES } ?: emptyList()
    }

    private fun String.toWatchFacePart(maxChars: Int): String {
        return replace(Regex("\\s+"), " ")
            .trim()
            .ellipsizeDrivePart(maxChars)
    }

    private fun String.toWatchFaceLines(maxChars: Int): List<String> {
        val normalized = replace(Regex("\\s+"), " ").trim()
        if (normalized.isEmpty()) return emptyList()
        val words = normalized.split(' ').filter { it.isNotBlank() }
        val lines = mutableListOf<String>()
        var current = StringBuilder()
        for (word in words) {
            if (current.isEmpty()) {
                current.append(word)
            } else if (current.length + 1 + word.length <= maxChars) {
                current.append(' ').append(word)
            } else {
                lines += current.toString()
                current = StringBuilder(word)
                if (lines.size >= MAX_LINES) break
            }
        }
        if (current.isNotEmpty() && lines.size < MAX_LINES) {
            lines += current.toString()
        }
        return lines.map { it.ellipsizeDrivePart(maxChars) }
    }

    private fun String.ellipsizeDrivePart(maxChars: Int): String {
        if (length <= maxChars) return this
        return take((maxChars - 3).coerceAtLeast(0)).trimEnd() + "..."
    }

    private fun List<String>.distinctDriveContent(): List<String> =
        distinctBy { it.lowercase(Locale.US) }
}
