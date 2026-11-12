package ai.etti.clawhark

internal object RetainedStressPriorEvidence {
    private const val LOOKBACK_MS = 60 * 60 * 1000L
    private const val MAX_WEIGHT = 0.42
    private const val MIN_WEIGHT = 0.12

    data class Prior(
        val score: Int,
        val ageMs: Long,
        val weight: Double,
        val source: String = "retained_last_known"
    ) {
        val ageMinutes: Int = (ageMs / 60_000L).coerceAtLeast(0L).toInt()
    }

    fun from(
        score: Int?,
        retainedLastKnown: Boolean,
        atMs: Long,
        nowMs: Long,
        hasFreshPhysiology: Boolean
    ): Prior? {
        if (!hasFreshPhysiology || !retainedLastKnown) return null
        val safeScore = StressDisplayPolicy.validStressScoreOrNull(score) ?: return null
        if (atMs <= 0L) return null
        val ageMs = nowMs - atMs
        if (ageMs !in 0L..LOOKBACK_MS) return null
        val weight = retainedStressPriorWeight(ageMs)
        return Prior(score = safeScore, ageMs = ageMs, weight = weight)
    }

    private fun retainedStressPriorWeight(ageMs: Long): Double {
        if (ageMs <= HealthSignalFreshness.STRESS_MS) return MAX_WEIGHT
        val decayWindowMs = (LOOKBACK_MS - HealthSignalFreshness.STRESS_MS).coerceAtLeast(1L)
        val staleFraction = ((ageMs - HealthSignalFreshness.STRESS_MS).toDouble() / decayWindowMs.toDouble())
            .coerceIn(0.0, 1.0)
        return (MAX_WEIGHT - staleFraction * (MAX_WEIGHT - MIN_WEIGHT))
            .coerceIn(MIN_WEIGHT, MAX_WEIGHT)
    }
}
