package ai.etti.clawhark.companion.ui

/** "just now", "14 min ago", "3 h ago", "2 d ago". */
fun relativeTime(thenMs: Long, nowMs: Long = System.currentTimeMillis()): String {
    if (thenMs <= 0L) return "never"
    val minutes = ((nowMs - thenMs).coerceAtLeast(0L)) / 60_000L
    return when {
        minutes < 1 -> "just now"
        minutes < 60 -> "$minutes min ago"
        minutes < 48 * 60 -> "${minutes / 60} h ago"
        else -> "${minutes / (24 * 60)} d ago"
    }
}

/** "42m", "5h 42m". */
fun compactDuration(durationMs: Long): String {
    val minutes = durationMs.coerceAtLeast(0L) / 60_000L
    return if (minutes < 60) "${minutes}m" else "${minutes / 60}h ${"%02d".format(minutes % 60)}m"
}
