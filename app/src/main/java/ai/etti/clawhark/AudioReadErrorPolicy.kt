package ai.etti.clawhark

object AudioReadErrorPolicy {
    const val ERROR_INVALID_OPERATION = -3
    const val ERROR_BAD_VALUE = -2
    const val ERROR_DEAD_OBJECT = -6

    fun errorName(readResult: Int): String {
        return when (readResult) {
            ERROR_INVALID_OPERATION -> "ERROR_INVALID_OPERATION"
            ERROR_BAD_VALUE -> "ERROR_BAD_VALUE"
            ERROR_DEAD_OBJECT -> "ERROR_DEAD_OBJECT"
            else -> "ERROR($readResult)"
        }
    }

    fun shouldRestartRecorder(readResult: Int): Boolean {
        return readResult == ERROR_DEAD_OBJECT ||
            readResult == ERROR_INVALID_OPERATION
    }

    fun shouldCountAsSilentMicRead(readResult: Int): Boolean {
        return readResult == 0
    }
}
