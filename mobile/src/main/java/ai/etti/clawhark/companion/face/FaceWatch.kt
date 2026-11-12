package ai.etti.clawhark.companion.face

/**
 * Pure rules for noticing that the agent published a new watch face.
 *
 * There is no backend to push from, so "push" is the phone doing the waiting: it asks
 * Drive about one small file every minute (cheap on a phone) and nudges the watch only
 * when that file actually changed. The watch then fetches it through its normal,
 * validated path instead of polling Drive itself every 30 minutes.
 */
object FaceWatch {
    const val FILE_NAME = "agent_face.json"
    const val CHECK_INTERVAL_MS = 60_000L

    /** After repeated failures (offline, Drive unhappy) ease off rather than hammer. */
    const val MAX_BACKOFF_MS = 10 * 60_000L

    /** Identifies one published version of the face. Any new upload changes it. */
    fun signature(fileId: String?, md5: String?, modifiedTime: String?): String? {
        if (fileId.isNullOrBlank()) return null
        return listOf(fileId, md5.orEmpty(), modifiedTime.orEmpty()).joinToString("|")
    }

    enum class Action {
        /** Nothing published, or the watch already has this version. */
        Nothing,
        /** A version the watch has not been told about. */
        NudgeWatch
    }

    fun decide(current: String?, lastDelivered: String?): Action =
        if (current != null && current != lastDelivered) Action.NudgeWatch else Action.Nothing

    fun nextDelayMs(consecutiveFailures: Int): Long {
        if (consecutiveFailures <= 0) return CHECK_INTERVAL_MS
        val backoff = CHECK_INTERVAL_MS shl consecutiveFailures.coerceAtMost(6)
        return backoff.coerceAtMost(MAX_BACKOFF_MS)
    }
}
