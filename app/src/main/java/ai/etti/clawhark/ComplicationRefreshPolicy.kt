package ai.etti.clawhark

object ComplicationRefreshPolicy {
    fun shouldRequestUpdate(
        signature: String,
        lastSignature: String?,
        atMs: Long,
        lastAtMs: Long,
        minIntervalMs: Long,
        keepAliveMs: Long,
        urgentSignatureChange: Boolean = false
    ): Boolean {
        if (lastAtMs <= 0L) return true
        val elapsedMs = atMs - lastAtMs
        if (elapsedMs < 0L) return true
        if (elapsedMs >= keepAliveMs) return true
        val changed = signature != lastSignature
        if (changed && urgentSignatureChange) return true
        return changed && elapsedMs >= minIntervalMs
    }

    fun heartRateSignature(presentation: HeartRatePresentationState, sampleAtMs: Long = 0L): String {
        return listOf(
            presentation.visibleText,
            presentation.label,
            presentation.title,
            presentation.contentDescription,
            sampleMinuteBucket(sampleAtMs)
        ).joinToString("|")
    }

    fun stressSignature(status: ClawHarkStatus, nowMs: Long = System.currentTimeMillis()): String {
        return listOf(
            WatchFaceMetricLabels.stress(status, nowMs),
            status.stressLabel,
            status.stressScore?.toString().orEmpty(),
            status.stressConfidenceTier,
            status.stressDisplayState,
            sampleMinuteBucket(status.stressAtMs)
        ).joinToString("|")
    }

    fun isUrgentStress(status: ClawHarkStatus): Boolean {
        return status.stressDisplayable && status.stressScore?.let { it >= 75 } == true
    }

    fun isImmediateStressSignatureChange(
        status: ClawHarkStatus,
        lastSignature: String?,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (isUrgentStress(status)) return true
        val currentVisibleText = WatchFaceMetricLabels.stress(status, nowMs)
        val currentHasValue = currentVisibleText != "STR --"
        if (!currentHasValue) return false
        val previousVisibleText = lastSignature?.substringBefore('|').orEmpty()
        return previousVisibleText.isEmpty() || previousVisibleText == "STR --"
    }

    fun isUrgentHeartRatePresentation(presentation: HeartRatePresentationState): Boolean {
        presentation.freshBpm?.let { bpm ->
            return heartRateDisplayBpm(bpm) >= HealthInsightPolicy.HR_ATTENTION_BPM
        }
        return presentation.title in URGENT_HEART_RATE_TITLES
    }

    fun isImmediateHeartRateSignatureChange(
        presentation: HeartRatePresentationState,
        lastSignature: String?
    ): Boolean {
        if (isUrgentHeartRatePresentation(presentation)) return true
        val currentFresh = presentation.freshBpm != null
        if (!currentFresh) return false
        val previousFresh = lastSignature?.let(::signatureLooksLikeFreshHeartRate) == true
        return !previousFresh
    }

    fun isUrgentCenterPresentation(presentation: ClawHarkPresentation): Boolean {
        return presentation.warning || presentation.mode in URGENT_CENTER_MODES
    }

    private val URGENT_HEART_RATE_TITLES = setOf(
        "No contact",
        "HR low accuracy",
        "HR artifact",
        "HR timestamp",
        "HR stale",
        "HR invalid",
        "HR permission",
        "Off wrist",
        "Sensor HR fail"
    )

    private fun signatureLooksLikeFreshHeartRate(signature: String): Boolean {
        val visibleText = signature.substringBefore('|')
        return FRESH_HEART_RATE_TEXT.matches(visibleText)
    }

    private fun sampleMinuteBucket(sampleAtMs: Long): String {
        return sampleAtMs
            .takeIf { it > 0L }
            ?.let { "sample_min=${it / 60_000L}" }
            .orEmpty()
    }

    private val FRESH_HEART_RATE_TEXT = Regex("""HR \d{2,3}""")

    private val URGENT_CENTER_MODES = setOf(
        "mic_rearm_required",
        "mic_restarting",
        "mic_permission_missing",
        "mic_inactive",
        "recorder_disabled",
        "biking_hr",
        "exercise_hr",
        "movement_hr",
        "heart_rate_rising",
        "heart_rate_attention",
        "heart_rate_high",
        "heart_rate_critical",
        "stress_elevated",
        "stress_high",
        "stress_hr_attention",
        "stress_mixed_hr_high",
        "stress_mixed_hrv_high",
        "hr_hrv_strain",
        "hrv_suppressed",
        "hrv_recent_drop"
    )
}
