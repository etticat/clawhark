package ai.etti.clawhark

/** Fast local recovery while the microphone foreground service is already alive. */
object MicAutoRecoveryPolicy {
    private val DELAYS_MS = longArrayOf(500L, 2_000L, 5_000L, 15_000L, 60_000L)

    fun delayMs(consecutiveFailures: Int): Long =
        DELAYS_MS[consecutiveFailures.coerceIn(0, DELAYS_MS.lastIndex)]
}
