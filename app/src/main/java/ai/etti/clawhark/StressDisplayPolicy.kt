package ai.etti.clawhark

object StressDisplayPolicy {
    const val MIN_DISPLAY_CONFIDENCE = 0.55
    private const val STRONG_CONFIDENCE = 0.75
    private const val LOGGED_CONFIDENCE = 0.30
    private const val MIN_COPY_CONFIDENCE = 0.20
    private val SCORE_TEXT_PATTERN = Regex("""\b(?:STR|OK|stress)\s+(\d{1,3})!?""", RegexOption.IGNORE_CASE)

    data class DisplayDecision(
        val score: Int?,
        val available: Boolean,
        val displayable: Boolean,
        val displayState: String,
        val confidenceTier: String,
        val displayBlockers: List<String>
    )

    fun isDisplayable(score: Int?, confidence: Double, atMs: Long, nowMs: Long): Boolean {
        return isDisplayableScore(score, confidence) &&
            HealthSignalFreshness.isStressFresh(atMs, nowMs)
    }

    fun isDisplayableScore(score: Int?, confidence: Double): Boolean {
        return validStressScoreOrNull(score) != null && confidence >= MIN_DISPLAY_CONFIDENCE
    }

    fun displayBlockers(
        score: Int?,
        confidence: Double,
        atMs: Long,
        nowMs: Long,
        producerDisplayable: Boolean = isDisplayableScore(score, confidence),
        modelBlockers: List<String> = emptyList()
    ): List<String> {
        val safeScore = validStressScoreOrNull(score)
        if (safeScore == null) {
            val scoreBlocker = if (score == null) "score_missing" else "score_invalid"
            return (listOf(scoreBlocker) + modelBlockers).distinct()
        }
        val blockers = mutableListOf<String>()
        if (atMs <= 0L) {
            blockers += "timestamp_missing"
        } else {
            val ageMs = nowMs - atMs
            when {
                ageMs < 0L -> blockers += "timestamp_future"
                ageMs > HealthSignalFreshness.STRESS_MS -> blockers += "stale"
            }
        }
        if (confidence < MIN_DISPLAY_CONFIDENCE) {
            blockers += "confidence_below_0_55"
        }
        if (!producerDisplayable && blockers.isEmpty()) {
            blockers += "producer_displayable_false"
        }
        return (blockers + modelBlockers).distinct()
    }

    fun displayBlockers(latest: HealthMetricsLatest, nowMs: Long): List<String> {
        val score = latest.stressScore.takeIf { latest.stressAvailable }
        return displayBlockers(
            score = score,
            confidence = latest.stressConfidence,
            atMs = latest.stressAtMs,
            nowMs = nowMs,
            producerDisplayable = latest.stressDisplayable,
            modelBlockers = explicitDisplayBlockers(latest.stressDisplayBlockers) +
                modelDisplayBlockers(HealthSignalFreshness.stressDrivers(latest, nowMs)) +
                currentContextDisplayBlockers(latest, nowMs)
        )
    }

    fun displayBlockers(status: ClawHarkStatus, nowMs: Long): List<String> {
        val score = status.stressScore.takeIf { status.stressAvailable }
        return displayBlockers(
            score = score,
            confidence = status.stressConfidence,
            atMs = status.stressAtMs,
            nowMs = nowMs,
            producerDisplayable = status.stressDisplayable,
            modelBlockers = explicitDisplayBlockers(status.stressDisplayBlockers) +
                modelDisplayBlockers(HealthSignalFreshness.stressDrivers(status, nowMs)) +
                currentContextDisplayBlockers(status, nowMs)
        )
    }

    fun latestDisplayBlockers(status: ClawHarkStatus, nowMs: Long): List<String> {
        return displayBlockers(
            score = latestStressScoreOrNull(status),
            confidence = status.stressConfidence,
            atMs = status.stressAtMs,
            nowMs = nowMs,
            producerDisplayable = status.stressDisplayable,
            modelBlockers = explicitDisplayBlockers(status.stressDisplayBlockers) +
                modelDisplayBlockers(HealthSignalFreshness.stressDrivers(status, nowMs)) +
                currentContextDisplayBlockers(status, nowMs)
        )
    }

    fun displayDecision(latest: HealthMetricsLatest, nowMs: Long): DisplayDecision {
        val score = latest.stressScore.takeIf { latest.stressAvailable }
        return displayDecision(
            score = score,
            confidence = latest.stressConfidence,
            atMs = latest.stressAtMs,
            nowMs = nowMs,
            producerDisplayable = latest.stressDisplayable,
            displayBlockers = displayBlockers(latest, nowMs)
        )
    }

    fun displayDecision(status: ClawHarkStatus, nowMs: Long): DisplayDecision {
        val score = status.stressScore.takeIf { status.stressAvailable }
        return displayDecision(
            score = score,
            confidence = status.stressConfidence,
            atMs = status.stressAtMs,
            nowMs = nowMs,
            producerDisplayable = status.stressDisplayable,
            displayBlockers = displayBlockers(status, nowMs)
        )
    }

    fun latestStressScoreOrNull(status: ClawHarkStatus): Int? {
        return validStressScoreOrNull(status.stressScore)
            ?: stressScoreFromDisplayTextOrNull(status.stressShortText)
            ?: stressScoreFromDisplayTextOrNull(status.stressLabel)
    }

    fun latestStressScoreOrNull(latest: HealthMetricsLatest): Int? {
        return validStressScoreOrNull(latest.stressScore)
            ?: stressScoreFromDisplayTextOrNull(latest.stressShortText)
            ?: stressScoreFromDisplayTextOrNull(latest.stressLabel)
    }

    fun modelDisplayBlockers(drivers: List<String>): List<String> {
        val safeDrivers = drivers.mapNotNull(::stressEvidenceTokenOrNull).distinct()
        return buildList {
            if (safeDrivers.any { it == "exercise_context" || it.startsWith("exercise_context_") }) {
                add("exercise_context")
            }
            if (safeDrivers.any { it == "movement_context" || it.startsWith("movement_context_") }) {
                add("movement_context")
            }
            if (safeDrivers.any { it == "hr_only_not_sustained" }) {
                add("hr_only_not_sustained")
            }
            if (safeDrivers.any { it == "hr_only_sparse_short_window" }) {
                add("hr_only_sparse_short_window")
            }
            if (safeDrivers.any { it == "hrv_only_not_sustained" }) {
                add("hrv_only_not_sustained")
            }
            if (safeDrivers.any { it == "hrv_only_sparse_short_window" }) {
                add("hrv_only_sparse_short_window")
            }
        }
    }

    fun displayState(
        score: Int?,
        confidence: Double,
        atMs: Long,
        nowMs: Long,
        displayBlockers: List<String> = emptyList()
    ): String {
        if (score == null) return "unavailable"
        if (validStressScoreOrNull(score) == null) return "invalid"
        if (atMs <= 0L) return "missing_timestamp"
        val ageMs = nowMs - atMs
        if (ageMs < 0L) return "future"
        if (ageMs > HealthSignalFreshness.STRESS_MS) return "stale"
        val hardBlockers = displayBlockers
            .mapNotNull(::stressEvidenceTokenOrNull)
            .filterNot { it == "confidence_below_0_55" }
        if (hardBlockers.isNotEmpty()) return "blocked"
        return confidenceTier(score, confidence)
    }

    fun staleAfterMs(atMs: Long): Long? {
        return atMs.takeIf { it > 0L }?.let { it + HealthSignalFreshness.STRESS_MS }
    }

    fun confidenceTier(score: Int?, confidence: Double): String {
        if (validStressScoreOrNull(score) == null) return "unavailable"
        return when {
            confidence >= STRONG_CONFIDENCE -> "strong"
            confidence >= MIN_DISPLAY_CONFIDENCE -> "displayable"
            confidence >= LOGGED_CONFIDENCE -> "logged"
            else -> "low"
        }
    }

    fun stressLevel(score: Int?, confidence: Double): String {
        val safeScore = validStressScoreOrNull(score) ?: return "unknown"
        if (confidence < MIN_COPY_CONFIDENCE) return "unknown"
        return when {
            safeScore >= 75 -> "high"
            safeScore >= 55 -> "elevated"
            safeScore >= 35 -> "steady"
            else -> "low"
        }
    }

    fun stressShortText(score: Int?, confidence: Double): String {
        val safeScore = validStressScoreOrNull(score) ?: return "STR --"
        return when (stressLevel(safeScore, confidence)) {
            "high" -> "STR $safeScore!"
            "elevated" -> "STR $safeScore"
            "steady" -> "OK $safeScore"
            "low" -> "CALM"
            else -> "STR --"
        }
    }

    fun latestStressShortText(score: Int?, confidence: Double): String {
        val safeScore = validStressScoreOrNull(score) ?: return "STR --"
        return stressShortText(safeScore, confidence)
            .takeUnless { it == "STR --" }
            ?: stressScoreText(safeScore)
    }

    fun stressScoreText(score: Int?): String {
        val safeScore = validStressScoreOrNull(score) ?: return "STR --"
        return if (safeScore >= 75) "STR $safeScore!" else "STR $safeScore"
    }

    fun stressScoreFromDisplayTextOrNull(text: String?): Int? {
        val cleaned = text?.trim()?.takeIf { it.isNotEmpty() && it.length <= 64 } ?: return null
        return SCORE_TEXT_PATTERN.find(cleaned)
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
            ?.let(::validStressScoreOrNull)
    }

    fun retainedShortTextOrNull(text: String?): String? {
        val cleaned = text?.trim()?.takeIf { it.isNotEmpty() && it.length <= 8 } ?: return null
        if (cleaned == "STR --") return null
        if (cleaned == "CALM") return cleaned
        return cleaned.takeIf {
            (Regex("""STR \d{1,3}!?""").matches(it) || Regex("""OK \d{1,3}""").matches(it)) &&
                stressScoreFromDisplayTextOrNull(it) != null
        }
    }

    fun stressLabel(score: Int?, confidence: Double): String {
        val safeScore = validStressScoreOrNull(score) ?: return "Stress unknown"
        val level = stressLevel(safeScore, confidence)
        val suffix = if (confidence < MIN_DISPLAY_CONFIDENCE) " low conf" else ""
        return "${level.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }} stress $safeScore$suffix"
    }

    private fun displayDecision(
        score: Int?,
        confidence: Double,
        atMs: Long,
        nowMs: Long,
        producerDisplayable: Boolean,
        displayBlockers: List<String>
    ): DisplayDecision {
        val safeScore = validStressScoreOrNull(score)
        val available = safeScore != null
        val displayable = available &&
            producerDisplayable &&
            displayBlockers.isEmpty() &&
            isDisplayable(
                score = safeScore,
                confidence = confidence,
                atMs = atMs,
                nowMs = nowMs
            )
        return DisplayDecision(
            score = safeScore,
            available = available,
            displayable = displayable,
            displayState = displayState(
                score = score,
                confidence = confidence,
                atMs = atMs,
                nowMs = nowMs,
                displayBlockers = displayBlockers
            ),
            confidenceTier = confidenceTier(score, confidence),
            displayBlockers = displayBlockers
        )
    }

    private fun explicitDisplayBlockers(blockers: List<String>): List<String> {
        return blockers.mapNotNull(::stressEvidenceTokenOrNull).distinct()
    }

    private fun currentContextDisplayBlockers(latest: HealthMetricsLatest, nowMs: Long): List<String> {
        return buildList {
            val exerciseContext = HealthSignalFreshness.hasFreshExerciseContext(latest, nowMs)
            if (exerciseContext) add("exercise_context")
            if (!exerciseContext && latestHasReliableMovementContext(latest, nowMs)) {
                add("movement_context")
            }
        }
    }

    private fun currentContextDisplayBlockers(status: ClawHarkStatus, nowMs: Long): List<String> {
        return buildList {
            val exerciseContext = HealthSignalFreshness.hasFreshExerciseContext(status, nowMs)
            if (exerciseContext) add("exercise_context")
            if (!exerciseContext && MovementModePolicy.classify(status, nowMs).suppressesMentalStress) {
                add("movement_context")
            }
        }
    }

    fun validStressScoreOrNull(score: Int?): Int? {
        return score?.takeIf { it in 0..100 }
    }

    private fun latestHasReliableMovementContext(latest: HealthMetricsLatest, nowMs: Long): Boolean {
        return HealthSignalFreshness.freshUnderlyingMovementContext(
            stepsPerMin = latest.stepsPerMin,
            stepsPerMinAtMs = latest.stepsPerMinAtMs,
            distanceMPerMin = latest.distanceMPerMin,
            distanceMPerMinAtMs = latest.distanceMPerMinAtMs,
            caloriesPerMin = latest.caloriesPerMin,
            caloriesPerMinAtMs = latest.caloriesPerMinAtMs,
            activityState = latest.activityState,
            activityAtMs = latest.activityAtMs,
            nowMs = nowMs
        ) != null
    }
}
