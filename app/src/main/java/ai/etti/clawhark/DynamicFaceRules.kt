package ai.etti.clawhark

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

data class DynamicFaceState(
    val mode: String,
    val priority: Int,
    val largeText: String,
    val headline: String,
    val message: String,
    val accentColor: Int,
    val backgroundColor: Int,
    val metricScale: Float,
    val evidence: List<String>,
    val takeover: Boolean = true,
    val minimal: Boolean = false,
    val watchFaceLines: List<String> = emptyList(),
    val auditEvidence: List<String> = evidence,
    val priorityBase: Int = priority,
    val prioritySource: String = "local",
    val priorityAgeMs: Long? = null,
    val priorityFutureSkewMs: Long? = null,
    val priorityTimestampFault: Boolean = false,
    val priorityReason: String? = null,
    val feedbackKey: String? = null
)

data class DynamicFaceArbitration(
    val localState: DynamicFaceState?,
    val agentState: DynamicFaceState?,
    val selectedState: DynamicFaceState?
)

private data class ExerciseContextLabel(
    val label: String,
    val biking: Boolean
)

object DynamicFaceRules {
    fun select(status: ClawHarkStatus, payload: AgentFacePayload, nowMs: Long): DynamicFaceState? {
        return arbitrate(status, payload, nowMs).selectedState
    }

    fun arbitrate(status: ClawHarkStatus, payload: AgentFacePayload, nowMs: Long): DynamicFaceArbitration {
        val cyclingZoneTarget = payload.cyclingZoneTarget ?: CyclingZoneTarget.DEFAULT
        val healthState = select(status, nowMs, cyclingZoneTarget)
        val agentState = selectAgentContext(payload, nowMs)
        return DynamicFaceArbitration(
            localState = healthState,
            agentState = agentState,
            selectedState = chooseDynamicState(healthState, agentState)
        )
    }

    fun select(status: ClawHarkStatus, nowMs: Long): DynamicFaceState? {
        return select(status, nowMs, CyclingZoneTarget.DEFAULT)
    }

    private fun select(
        status: ClawHarkStatus,
        nowMs: Long,
        cyclingZoneTarget: CyclingZoneTarget
    ): DynamicFaceState? {
        val freshHr = freshHeartRate(status, nowMs)
        val freshHrBpm = freshHr?.let(::heartRateDisplayBpm)
        val freshHrv = freshHrvRmssd(status, nowMs)
        val stressDisplayDecision = StressDisplayPolicy.displayDecision(status, nowMs)
        val reliableStressScore = stressDisplayDecision.score
            ?.takeIf { stressDisplayDecision.displayable }
        val reliableStressLevel = StressDisplayPolicy.stressLevel(reliableStressScore, status.stressConfidence)
        val exerciseContextLabel = freshExerciseContextLabel(status, nowMs)
        val exerciseContext = exerciseContextLabel != null
        val movementDecision = MovementModePolicy.classify(status, nowMs)
        val movementContext = !exerciseContext && movementDecision.suppressesMentalStress
        val movementVisibleLabel = MovementModePolicy.visibleStatusLabelOrNull(movementDecision)
        CyclingHeartRateZonePolicy.dynamicState(status, nowMs, cyclingZoneTarget)?.let { return it }

        if (exerciseContext && freshHr != null && freshHrBpm != null) {
            val exerciseLabel = exerciseContextLabel?.label ?: "Exercise"
            val evidence = listOf(exerciseLabel, "HR $freshHrBpm")
            return DynamicFaceState(
                mode = "exercise_hr",
                priority = 94,
                largeText = "HR $freshHrBpm",
                headline = exerciseLabel,
                message = "",
                accentColor = when {
                    freshHrBpm >= HealthInsightPolicy.HR_CRITICAL_BPM -> 0xFFFF6B35.toInt()
                    freshHrBpm >= HealthInsightPolicy.HR_HIGH_BPM -> 0xFFFFC04D.toInt()
                    else -> 0xFF5BD6AC.toInt()
                },
                backgroundColor = 0xFF020507.toInt(),
                metricScale = heartRateMetricScale(freshHr),
                evidence = evidence,
                auditEvidence = evidence.withHealthSourceAuditLines(status, nowMs),
                minimal = true
            )
        }

        if (exerciseContext) {
            val exerciseLabel = exerciseContextLabel?.label ?: "Exercise"
            val heartRateWaitingLine = heartRateWaitingLine(status, nowMs)
            val evidence = listOf(exerciseLabel, heartRateWaitingLine)
            return DynamicFaceState(
                mode = "exercise_hr",
                priority = 93,
                largeText = "HR --",
                headline = exerciseLabel,
                message = "",
                accentColor = 0xFF7A8994.toInt(),
                backgroundColor = 0xFF020507.toInt(),
                metricScale = 0.94f,
                evidence = evidence,
                auditEvidence = evidence.withHealthSourceAuditLines(status, nowMs),
                minimal = true
            )
        }

        if (
            movementContext &&
            movementVisibleLabel != null &&
            freshHr != null &&
            freshHrBpm != null &&
            freshHrBpm >= HealthInsightPolicy.HR_ATTENTION_BPM &&
            freshHrBpm < HealthInsightPolicy.HR_MOVEMENT_CRITICAL_BPM
        ) {
            val movementLabel = movementVisibleLabel
            val evidence = movementEvidence(status, nowMs, freshHr, movementLabel)
            return DynamicFaceState(
                mode = "movement_hr",
                priority = movementHeartRatePriority(freshHrBpm),
                largeText = "HR $freshHrBpm",
                headline = movementLabel,
                message = "",
                accentColor = 0xFF5BD6AC.toInt(),
                backgroundColor = 0xFF03100D.toInt(),
                metricScale = heartRateMetricScale(freshHr),
                evidence = evidence,
                auditEvidence = evidence.withHealthSourceAuditLines(status, nowMs),
                minimal = true
            )
        }

        if (freshHr != null && freshHrBpm != null && freshHrBpm >= HealthInsightPolicy.HR_CRITICAL_BPM) {
            val evidence = evidence(status, nowMs)
            return DynamicFaceState(
                mode = "heart_rate_critical",
                priority = 100,
                largeText = "HR $freshHrBpm",
                headline = "Heart rate very high",
                message = "Stop for a moment. Check context, breathe slowly, and make sure this matches what you are doing.",
                accentColor = 0xFFFF3B30.toInt(),
                backgroundColor = 0xFF210305.toInt(),
                metricScale = heartRateMetricScale(freshHr),
                evidence = evidence,
                auditEvidence = evidence.withHealthSourceAuditLines(status, nowMs)
            )
        }

        if (freshHr != null && freshHrBpm != null && freshHrBpm >= HealthInsightPolicy.HR_HIGH_BPM) {
            val evidence = evidence(status, nowMs)
            return DynamicFaceState(
                mode = "heart_rate_high",
                priority = 90,
                largeText = "HR $freshHrBpm",
                headline = "Heart rate high",
                message = "Take the next minute slower. If this is not exercise, downshift before continuing.",
                accentColor = 0xFFFF6B35.toInt(),
                backgroundColor = 0xFF180805.toInt(),
                metricScale = heartRateMetricScale(freshHr),
                evidence = evidence,
                auditEvidence = evidence.withHealthSourceAuditLines(status, nowMs)
            )
        }

        val mixedStressCaution = mixedStressCaution(status, nowMs)
        if (
            reliableStressScore != null &&
            reliableStressScore >= STRESS_ELEVATED_SCORE &&
            mixedStressCaution != null &&
            (!movementContext || reliableStressScore >= STRESS_HIGH_SCORE)
        ) {
            val stressSummary = StressInsightSummary.forStatusPresentation(status, nowMs)
            val priority = mixedStressPriority(reliableStressScore)
            return DynamicFaceState(
                mode = mixedStressCaution.mode,
                priority = priority,
                largeText = mixedStressCaution.largeText,
                headline = stressSummary.headlineForLevel(reliableStressLevel),
                message = stressSummary.message,
                accentColor = mixedStressCaution.accentColor,
                backgroundColor = mixedStressCaution.backgroundColor,
                metricScale = 0.98f,
                evidence = stressEvidence(status, nowMs),
                auditEvidence = stressAuditEvidence(status, nowMs),
                priorityReason = if (priority >= STRESS_HIGH_PROTECTED_PRIORITY) {
                    "high stress with mixed HR/HRV evidence"
                } else {
                    null
                }
            )
        }

        if (movementContext) return null

        if (reliableStressScore != null && reliableStressScore >= STRESS_HIGH_SCORE) {
            val stressSummary = StressInsightSummary.forStatusPresentation(status, nowMs)
            return DynamicFaceState(
                mode = "stress_high",
                priority = stressHighPriority(reliableStressScore),
                largeText = "STR $reliableStressScore",
                headline = stressSummary.headlineForLevel(reliableStressLevel),
                message = stressSummary.message,
                accentColor = 0xFFFF8A3D.toInt(),
                backgroundColor = 0xFF160A02.toInt(),
                metricScale = 1.08f,
                evidence = stressEvidence(status, nowMs),
                auditEvidence = stressAuditEvidence(status, nowMs)
            )
        }

        if (
            reliableStressScore != null &&
            reliableStressScore >= STRESS_ELEVATED_SCORE &&
            freshHr != null &&
            freshHrBpm != null &&
            freshHrBpm >= HealthInsightPolicy.HR_ATTENTION_BPM
        ) {
            val stressSummary = StressInsightSummary.forStatusPresentation(status, nowMs)
            return DynamicFaceState(
                mode = "stress_hr_attention",
                priority = 74,
                largeText = "STR $reliableStressScore",
                headline = stressSummary.headlineForLevel(reliableStressLevel),
                message = stressSummary.message,
                accentColor = 0xFFFFC04D.toInt(),
                backgroundColor = 0xFF111006.toInt(),
                metricScale = heartRateMetricScale(freshHr),
                evidence = stressEvidence(status, nowMs),
                auditEvidence = stressAuditEvidence(status, nowMs)
            )
        }

        return listOfNotNull(
            recentStrainCandidate(status, nowMs, freshHr, freshHrBpm, freshHrv),
            hrvSuppressionCandidate(status, nowMs, freshHrv),
            stressElevatedCandidate(status, nowMs, reliableStressScore, reliableStressLevel),
            heartRateAttentionCandidate(status, nowMs, freshHr, freshHrBpm),
            heartRateRecentRiseCandidate(status, nowMs, freshHr)
        ).maxByOrNull { it.priority }
    }

    private fun freshExerciseContextLabel(status: ClawHarkStatus, nowMs: Long): ExerciseContextLabel? {
        if (!HealthSignalFreshness.isExerciseContextFresh(status.activityAtMs, nowMs)) return null
        status.exerciseType
            ?.takeIf { it.isNotBlank() }
            ?.let { type ->
                val biking = ExercisePresentation.isBikingType(type)
                return ExerciseContextLabel(
                    label = ExercisePresentation.label(type),
                    biking = biking
                )
            }
        if (ExercisePresentation.isBikingActivityState(status.activityState)) {
            return ExerciseContextLabel(label = "Biking", biking = true)
        }
        return status.activityState
            ?.takeIf { it.uppercase(Locale.US).contains("EXERCISE") }
            ?.let { ExerciseContextLabel(label = "Exercise", biking = false) }
    }

    fun modeName(state: DynamicFaceState?): String = state?.mode ?: "normal"

    private fun selectAgentContext(payload: AgentFacePayload, nowMs: Long): DynamicFaceState? {
        if (!payload.driveBacked) return null
        if (payload.isExpired(nowMs)) return null
        payload.dynamicContext?.let { context ->
            return context
                .takeIf { it.isActive(nowMs) }
                ?.toDynamicFaceState(payload, nowMs)
        }

        val context = listOf(
            payload.mode,
            payload.priority,
            payload.headline,
            payload.message,
            payload.items.joinToString(" ") { it.text }
        )
            .joinToString(" ")
            .lowercase(Locale.US)

        val commute = context.contains("commute") || context.contains("leave for work") || context.contains("leaving for work")
        val weather = context.contains("weather") || context.contains("rain") || context.contains("umbrella")
        if (!commute && !weather) return null
        val rootBasePriority = payload.rootPriorityBase()
        val rootPriority = payload.rootEffectivePriority(nowMs)
        if (rootPriority < DynamicFacePriority.MIN_AGENT_TAKEOVER_PRIORITY) return null
        if (!weather && rootPriority < LEGACY_AGENT_COMMUTE_PRIORITY) return null
        val headline = payload.headline.takeIf { it.isNotBlank() } ?: return null
        val message = payload.message.take(AgentDynamicContextContract.MAX_MESSAGE_CHARS)
        val largeText = if (weather && context.contains("rain")) "RAIN" else headline.take(12).uppercase(Locale.US)
        val evidence = AgentDynamicContextContract.evidenceLines(
            explicit = emptyList(),
            payload = payload,
            exclude = listOf(headline, message)
        )
        if (!AgentDynamicContextContract.hasMinimumVisibleLines(largeText, headline, message, evidence)) return null

        return DynamicFaceState(
            mode = if (weather) "agent_weather" else "agent_commute",
            priority = rootPriority,
            largeText = largeText,
            headline = headline,
            message = message,
            accentColor = if (weather) 0xFF7EC8FF.toInt() else 0xFFB5F06A.toInt(),
            backgroundColor = if (weather) 0xFF03111C.toInt() else 0xFF071207.toInt(),
            metricScale = if (weather) 1.02f else 0.96f,
            evidence = evidence,
            priorityBase = rootBasePriority,
            prioritySource = "agent",
            priorityAgeMs = payload.rootPriorityAgeMs(nowMs),
            priorityFutureSkewMs = payload.rootPriorityFutureSkewMs(nowMs),
            priorityTimestampFault = payload.hasRootPriorityTimestampFault(nowMs),
            priorityReason = payload.priorityReason,
            feedbackKey = payload.feedbackKey
        )
    }

    private fun AgentFaceDynamicContext.toDynamicFaceState(
        payload: AgentFacePayload,
        nowMs: Long
    ): DynamicFaceState? {
        val normalizedMode = AgentDynamicContextContract.normalizeMode(mode)
        val explicitWatchFaceLines = watchFaceLines
            .map(AgentDynamicContextContract::normalizeVisibleLine)
            .filter { it.isNotEmpty() }
        val explicitHeadline = headline?.takeIf { it.isNotBlank() }
        val payloadHeadline = payload.headline.takeIf { it.isNotBlank() }
        val faceHeadline = explicitHeadline ?: payloadHeadline ?: explicitWatchFaceLines.firstOrNull() ?: return null
        val modeLargeText = AgentDynamicContextContract.defaultLargeText(normalizedMode, faceHeadline)
        val faceLargeText = (largeText?.takeIf { it.isNotBlank() } ?: modeLargeText)
            .take(AgentDynamicContextContract.MAX_LARGE_TEXT_CHARS)
        val messageText = (message?.takeIf { it.isNotBlank() } ?: payload.message)
            .take(AgentDynamicContextContract.MAX_MESSAGE_CHARS)
        val evidenceLines = AgentDynamicContextContract.evidenceLines(
            explicit = explicitWatchFaceLines + evidence,
            payload = payload,
            exclude = listOf(faceHeadline, messageText)
        )
        if (!AgentDynamicContextContract.hasMinimumVisibleLines(faceLargeText, faceHeadline, messageText, evidenceLines)) {
            return null
        }
        val effectivePriority = effectivePriority(payload.updatedAtMs, nowMs)
        if (effectivePriority < DynamicFacePriority.MIN_AGENT_TAKEOVER_PRIORITY) {
            return null
        }

        return DynamicFaceState(
            mode = normalizedMode,
            priority = effectivePriority,
            largeText = faceLargeText,
            headline = faceHeadline.take(AgentDynamicContextContract.MAX_HEADLINE_CHARS),
            message = messageText,
            accentColor = accentColor.parseHexColorOrNull() ?: normalizedMode.defaultAgentAccentColor(),
            backgroundColor = backgroundColor.parseHexColorOrNull() ?: normalizedMode.defaultAgentBackgroundColor(),
            metricScale = metricScale
                ?.takeIf { it.isFinite() }
                ?.coerceIn(0.80f, 1.18f)
                ?: normalizedMode.defaultAgentMetricScale(),
            evidence = evidenceLines,
            minimal = minimal,
            watchFaceLines = explicitWatchFaceLines,
            priorityBase = priority,
            prioritySource = "agent",
            priorityAgeMs = priorityAgeMs(payload.updatedAtMs, nowMs),
            priorityFutureSkewMs = priorityFutureSkewMs(payload.updatedAtMs, nowMs),
            priorityTimestampFault = hasPriorityTimestampFault(payload.updatedAtMs, nowMs),
            priorityReason = priorityReason,
            feedbackKey = feedbackKey
        )
    }

    private fun chooseDynamicState(
        healthState: DynamicFaceState?,
        agentState: DynamicFaceState?
    ): DynamicFaceState? {
        return when {
            healthState == null -> agentState
            agentState == null -> healthState
            isProtectedLocalDynamicState(healthState) -> healthState
            agentState.priority > healthState.priority -> agentState
            else -> healthState
        }
    }

    fun isProtectedLocalDynamicState(state: DynamicFaceState): Boolean =
        !state.mode.startsWith("agent_") &&
            (
                state.mode == CyclingHeartRateZonePolicy.MODE ||
                    state.mode == "exercise_hr" ||
                    state.mode == "heart_rate_critical"
                )

    private fun freshHeartRate(status: ClawHarkStatus, nowMs: Long): Double? {
        return freshAcceptedHeartRateBpmOrNull(
            heartRateAvailable = status.heartRateAvailable,
            heartRateBpm = status.heartRateBpm,
            heartRateAtMs = status.heartRateAtMs,
            nowMs = nowMs,
            heartRateSource = status.heartRateSource,
            heartRateSampleQuality = status.heartRateSampleQuality
        )
    }

    private fun freshHrvRmssd(status: ClawHarkStatus, nowMs: Long): Double? {
        return freshDisplayHrvRmssdOrNull(
            hrvAvailable = status.hrvAvailable,
            hrvRmssdMs = status.hrvRmssdMs,
            hrvAtMs = status.hrvAtMs,
            hrvQuality = status.hrvQuality,
            nowMs = nowMs,
            hrvSampleQuality = status.hrvSampleQuality,
            hrvSource = status.hrvSource
        )
    }

    private fun hrvSuppressionCandidate(
        status: ClawHarkStatus,
        nowMs: Long,
        freshHrv: Double?
    ): DynamicFaceState? {
        freshHrv ?: return null
        val hrvSuppressionReason = HealthInsightPolicy.hrvSuppressionReason(status, nowMs) ?: return null
        val evidence = hrvEvidence(status, nowMs)
        return DynamicFaceState(
            mode = when (hrvSuppressionReason) {
                HrvSuppressionReason.RecentDrop -> "hrv_recent_drop"
                HrvSuppressionReason.AbsoluteLow,
                HrvSuppressionReason.MatureBaselineDrop -> "hrv_suppressed"
            },
            priority = 68,
            largeText = "HRV ${freshHrv.toInt()}",
            headline = when (hrvSuppressionReason) {
                HrvSuppressionReason.AbsoluteLow -> "HRV very low"
                HrvSuppressionReason.MatureBaselineDrop -> "Recovery signal low"
                HrvSuppressionReason.RecentDrop -> "HRV dropped"
            },
            message = when (hrvSuppressionReason) {
                HrvSuppressionReason.AbsoluteLow ->
                    "Your RMSSD is very low right now. Reduce friction and avoid unnecessary intensity."
                HrvSuppressionReason.MatureBaselineDrop ->
                    "Your RMSSD is low for the current baseline. Reduce friction and avoid unnecessary intensity."
                HrvSuppressionReason.RecentDrop ->
                    "RMSSD dropped against the recent window. Reduce friction and watch the next few minutes."
            },
            accentColor = 0xFFFFD54F.toInt(),
            backgroundColor = 0xFF121006.toInt(),
            metricScale = 0.94f,
            evidence = evidence,
            auditEvidence = evidence.withHealthSourceAuditLines(status, nowMs)
        )
    }

    private fun recentStrainCandidate(
        status: ClawHarkStatus,
        nowMs: Long,
        freshHr: Double?,
        freshHrBpm: Int?,
        freshHrv: Double?
    ): DynamicFaceState? {
        if (freshHr == null || freshHrBpm == null || freshHrv == null) return null
        if (freshHrBpm < HealthInsightPolicy.HR_RECENT_RISE_MIN_BPM) return null
        if (hasMatureRecentStrainBaselines(status)) return null
        if (!recentStrainSignalsAligned(status)) return null
        val riseBpm = status.freshHeartRateRecentRiseBpm(nowMs)
            ?.takeIf { it.isFinite() && it >= HealthInsightPolicy.HR_RECENT_RISE_ATTENTION_BPM }
            ?: return null
        val dropPct = status.freshHrvRecentDropPct(nowMs)
            ?.takeIf { it.isFinite() && it >= HealthInsightPolicy.MIN_HRV_RECENT_DROP_INSIGHT_PCT }
            ?: return null

        val evidence = recentStrainEvidence(status, freshHr, freshHrv, riseBpm, dropPct)
        return DynamicFaceState(
            mode = "hr_hrv_strain",
            priority = RECENT_STRAIN_PRIORITY,
            largeText = "STRAIN",
            headline = "HR up + HRV down",
            message = "",
            accentColor = 0xFFFFD54F.toInt(),
            backgroundColor = 0xFF121006.toInt(),
            metricScale = recentStrainMetricScale(freshHrBpm, riseBpm, dropPct),
            evidence = evidence.take(4),
            auditEvidence = recentStrainAuditEvidence(status, nowMs, freshHr, freshHrv, riseBpm, dropPct)
        )
    }

    private fun heartRateAttentionCandidate(
        status: ClawHarkStatus,
        nowMs: Long,
        freshHr: Double?,
        freshHrBpm: Int?
    ): DynamicFaceState? {
        if (freshHr == null || freshHrBpm == null || freshHrBpm < HealthInsightPolicy.HR_ATTENTION_BPM) return null
        val evidence = evidence(status, nowMs)
        return DynamicFaceState(
            mode = "heart_rate_attention",
            priority = 64,
            largeText = "HR $freshHrBpm",
            headline = "Heart rate up",
            message = "Notice the context. If this is not activity, slow the next few minutes.",
            accentColor = 0xFFFFC04D.toInt(),
            backgroundColor = 0xFF111006.toInt(),
            metricScale = heartRateMetricScale(freshHr),
            evidence = evidence,
            auditEvidence = evidence.withHealthSourceAuditLines(status, nowMs)
        )
    }

    private fun heartRateRecentRiseCandidate(
        status: ClawHarkStatus,
        nowMs: Long,
        freshHr: Double?
    ): DynamicFaceState? {
        freshHr ?: return null
        val insight = HealthInsightPolicy.heartRateInsight(status, nowMs)
            ?.takeIf { it.mode == "heart_rate_rising" }
            ?: return null
        return DynamicFaceState(
            mode = insight.mode,
            priority = 60,
            largeText = insight.shortText,
            headline = "HR rising fast",
            message = "Check context; slow down.",
            accentColor = 0xFFFFC04D.toInt(),
            backgroundColor = 0xFF111006.toInt(),
            metricScale = 1.02f,
            evidence = insight.evidence,
            auditEvidence = insight.evidence.withHealthSourceAuditLines(status, nowMs)
        )
    }

    private fun stressElevatedCandidate(
        status: ClawHarkStatus,
        nowMs: Long,
        reliableStressScore: Int?,
        reliableStressLevel: String
    ): DynamicFaceState? {
        reliableStressScore
            ?.takeIf { it in STRESS_ELEVATED_SCORE until STRESS_HIGH_SCORE }
            ?: return null
        val stressSummary = StressInsightSummary.forStatusPresentation(status, nowMs)
        return DynamicFaceState(
            mode = "stress_elevated",
            priority = STRESS_ELEVATED_PRIORITY,
            largeText = "STR $reliableStressScore",
            headline = stressSummary.headlineForLevel(reliableStressLevel),
            message = stressSummary.message,
            accentColor = 0xFFFFD54F.toInt(),
            backgroundColor = 0xFF121006.toInt(),
            metricScale = 1.0f,
            evidence = stressEvidence(status, nowMs),
            auditEvidence = stressAuditEvidence(status, nowMs)
        )
    }

    private fun stressHighPriority(score: Int): Int {
        val load = ((score - STRESS_HIGH_SCORE).coerceAtLeast(0) / (100 - STRESS_HIGH_SCORE).toDouble())
            .coerceIn(0.0, 1.0)
        return (82 + (load * 16.0).roundToInt()).coerceIn(82, 98)
    }

    private fun mixedStressPriority(score: Int): Int {
        return if (score >= STRESS_HIGH_SCORE) {
            stressHighPriority(score)
        } else {
            STRESS_MIXED_CAUTION_PRIORITY
        }
    }

    private fun heartRateWaitingLine(status: ClawHarkStatus, nowMs: Long): String {
        return HeartRateRejectionCopy.futureTimestampWatchFaceLine(
            heartRateAvailable = status.heartRateAvailable,
            heartRateBpm = status.heartRateBpm,
            heartRateAtMs = status.heartRateAtMs,
            heartRateSource = status.heartRateSource,
            nowMs = nowMs
        ) ?: HeartRateRejectionCopy.freshWatchFaceLine(
            reason = status.heartRateRejectedReason,
            rejectedBpm = status.heartRateRejectedBpm,
            atMs = status.heartRateRejectedAtMs,
            nowMs = nowMs
        ) ?: status.heartRateSampleQuality
            ?.takeUnless(::sampleQualityAllowsAcceptedCurrentSample)
            ?.takeIf { HealthSignalFreshness.isHeartRateFresh(status.heartRateAtMs, nowMs) }
            ?.let(HeartRateRejectionCopy::watchFaceLine)
            ?: HeartRateRejectionCopy.staleOrInvalidWatchFaceLine(
                heartRateAvailable = status.heartRateAvailable,
                heartRateBpm = status.heartRateBpm,
                heartRateAtMs = status.heartRateAtMs,
                heartRateSource = status.heartRateSource,
                nowMs = nowMs
            ) ?: HeartRateAvailabilityCopy.watchFaceLine(
            heartRateAvailable = status.heartRateAvailable,
            passiveHeartRateAvailable = status.passiveHeartRateAvailable,
            source = status.heartRateAvailabilitySource,
            reason = status.heartRateAvailabilityReason,
            atMs = status.heartRateAvailabilityAtMs,
            passiveSource = status.passiveHeartRateAvailabilitySource,
            passiveReason = status.passiveHeartRateAvailabilityReason,
            passiveAtMs = status.passiveHeartRateAvailabilityAtMs,
            nowMs = nowMs
        ) ?: "HR waiting"
    }

    private fun heartRateMetricScale(hr: Double): Float {
        val displayBpm = heartRateDisplayBpm(hr)
        return when {
            displayBpm >= HealthInsightPolicy.HR_CRITICAL_BPM -> 1.34f
            displayBpm >= HealthInsightPolicy.HR_HIGH_BPM -> 1.22f
            displayBpm >= HealthInsightPolicy.HR_ATTENTION_BPM -> 1.08f
            else -> 0.98f
        }
    }

    private fun movementHeartRatePriority(displayBpm: Int): Int {
        return when {
            displayBpm >= HealthInsightPolicy.HR_CRITICAL_BPM -> MOVEMENT_HEART_RATE_CRITICAL_PRIORITY
            displayBpm >= HealthInsightPolicy.HR_HIGH_BPM -> MOVEMENT_HEART_RATE_HIGH_PRIORITY
            else -> MOVEMENT_HEART_RATE_ATTENTION_PRIORITY
        }
    }

    private fun recentStrainMetricScale(freshHrBpm: Int, riseBpm: Double, dropPct: Double): Float {
        return when {
            freshHrBpm >= HealthInsightPolicy.HR_ATTENTION_BPM ||
                riseBpm >= HealthInsightPolicy.HR_RECENT_RISE_ATTENTION_BPM * 1.5 ||
                dropPct >= 55.0 -> 1.08f
            else -> 1.0f
        }
    }

    internal fun recentStrainRangeValue(status: ClawHarkStatus, nowMs: Long): Float? {
        if (hasMatureRecentStrainBaselines(status)) return null
        if (!recentStrainSignalsAligned(status)) return null
        val freshHrBpm = freshHeartRate(status, nowMs)?.let(::heartRateDisplayBpm) ?: return null
        val riseBpm = status.freshHeartRateRecentRiseBpm(nowMs)
            ?.takeIf { it.isFinite() && it >= HealthInsightPolicy.HR_RECENT_RISE_ATTENTION_BPM }
            ?: return null
        val dropPct = status.freshHrvRecentDropPct(nowMs)
            ?.takeIf { it.isFinite() && it >= HealthInsightPolicy.MIN_HRV_RECENT_DROP_INSIGHT_PCT }
            ?: return null
        val hrLoad = ((freshHrBpm - HealthInsightPolicy.HR_RECENT_RISE_MIN_BPM) / 28.0)
            .coerceIn(0.0, 1.0)
        val riseLoad = ((riseBpm - HealthInsightPolicy.HR_RECENT_RISE_ATTENTION_BPM) / 36.0)
            .coerceIn(0.0, 1.0)
        val dropLoad = ((dropPct - HealthInsightPolicy.MIN_HRV_RECENT_DROP_INSIGHT_PCT) / 35.0)
            .coerceIn(0.0, 1.0)
        return (64.0 + ((hrLoad * 0.25 + riseLoad * 0.35 + dropLoad * 0.40) * 28.0))
            .toFloat()
            .coerceIn(0f, 100f)
    }

    private fun recentStrainSignalsAligned(status: ClawHarkStatus): Boolean {
        return RecentStrainSignalPolicy.samplesAligned(status)
    }

    private fun hasMatureRecentStrainBaselines(status: ClawHarkStatus): Boolean {
        return !RecentStrainSignalPolicy.baselineWarmup(status)
    }

    private fun recentStrainSignalSkewMs(status: ClawHarkStatus): Long? {
        return RecentStrainSignalPolicy.sampleSkewMs(status)
    }

    private fun recentStrainSignalSkewEvidence(status: ClawHarkStatus): String? {
        val skewMs = recentStrainSignalSkewMs(status) ?: return null
        val seconds = (skewMs / 1000.0).roundToInt().coerceAtLeast(0)
        return "HR/HRV sync ${seconds}s"
    }

    private fun recentStrainEvidence(
        status: ClawHarkStatus,
        freshHr: Double,
        freshHrv: Double,
        riseBpm: Double,
        dropPct: Double
    ): List<String> {
        return buildList {
            add("HR ${heartRateDisplayBpm(freshHr)} (+${heartRateDeltaDisplayBpm(riseBpm)} vs 5m)")
            add("HRV ${freshHrv.toInt()} (-${dropPct.roundToInt()}% vs 5m)")
            HealthMetricsMath.acceptedRollingHeartRateAvg5mBpmOrNull(
                status.heartRateAvg5mBpm,
                status.heartRateSamples5m
            )?.let { add("HR 5m ${heartRateDisplayBpm(it)}") }
            HealthMetricsMath.acceptedRollingHrvAvg5mMsOrNull(status.hrvAvg5mMs, status.hrvSamples5m)
                ?.let { add("HRV 5m ${it.toInt()}") }
        }
    }

    private fun recentStrainAuditEvidence(
        status: ClawHarkStatus,
        nowMs: Long,
        freshHr: Double,
        freshHrv: Double,
        riseBpm: Double,
        dropPct: Double
    ): List<String> {
        return buildList {
            addAll(recentStrainEvidence(status, freshHr, freshHrv, riseBpm, dropPct))
            recentStrainSignalSkewEvidence(status)?.let(::add)
            hrvQualityDiagnosticOrNull(status.hrvQuality)?.let { quality ->
                add("HRV q ${(quality.coerceIn(0.0, 1.0) * 100.0).toInt()}%")
            }
            HealthMetricsMath.acceptedRollingHeartRateAvg1mBpmOrNull(
                status.heartRateAvg1mBpm,
                status.heartRateSamples1m
            )?.let { add("HR 1m ${heartRateDisplayBpm(it)}") }
        }
            .withHealthSourceAuditLines(status, nowMs)
            .take(8)
    }

    private fun evidence(status: ClawHarkStatus, nowMs: Long): List<String> {
        val items = mutableListOf<String>()
        val activityFresh = HealthSignalFreshness.isActivityFresh(status.activityAtMs, nowMs)
        val freshHr = freshHeartRate(status, nowMs)
        val freshHrv = freshHrvRmssd(status, nowMs)
        val hrFresh = freshHr != null
        val hrvFresh = freshHrv != null
        val stressDisplayDecision = StressDisplayPolicy.displayDecision(status, nowMs)
        val stressFresh = stressDisplayDecision.displayable
        val freshStressDrivers = HealthSignalFreshness.stressDrivers(status, nowMs)
        val hrOnlySustainedStress = stressFresh &&
            (status.stressHrOnlyFallback || freshStressDrivers.contains("hr_only_mature_sustained_signal"))
        val hrvOnlySustainedStress = stressFresh &&
            (status.stressHrvOnlyFallback || freshStressDrivers.contains("hrv_only_mature_sustained_signal"))

        status.exerciseType
            ?.takeIf { HealthSignalFreshness.isExerciseContextFresh(status.activityAtMs, nowMs) && it.isNotBlank() }
            ?.let { items += it.replace('_', ' ') }
        freshHr?.let { hr ->
            val baseline = acceptedHeartRateBpmOrNull(status.heartRateBaselineBpm)
            items += if (baseline != null) {
                val delta = hr - baseline
                "HR ${heartRateDisplayBpm(hr)} (${if (delta >= 0) "+" else "-"}${heartRateDeltaDisplayBpm(delta)} vs base)"
            } else {
                status.freshHeartRateRecentRiseBpm(nowMs)
                    ?.let { recentRiseBpm ->
                        "HR ${heartRateDisplayBpm(hr)} (+${heartRateDeltaDisplayBpm(recentRiseBpm)} vs 5m)"
                    }
                    ?: "HR ${heartRateDisplayBpm(hr)}"
            }
            if (hrOnlySustainedStress) {
                items += "HR-only sustained"
            }
        }
        if (hrFresh) {
            HealthMetricsMath.acceptedRollingHeartRateAvg1mBpmOrNull(
                status.heartRateAvg1mBpm,
                status.heartRateSamples1m
            )?.let { avg -> items += "HR 1m ${heartRateDisplayBpm(avg)}" }
            HealthMetricsMath.acceptedRollingHeartRateTrendBpmPerMinOrNull(
                status.heartRateTrendBpmPerMin,
                status.heartRateSamples5m
            )?.let { trend ->
                if (abs(trend) >= 2.0) items += "Trend ${if (trend >= 0) "+" else ""}${heartRateTrendDisplayBpmPerMin(trend)}/min"
            }
        }
        freshHrv?.let { hrv ->
            val baseline = acceptedHrvRmssdMsOrNull(status.hrvBaselineRmssdMs)?.takeIf { it > 0.0 }
            items += if (baseline != null) {
                val pct = ((hrv - baseline) / baseline * 100.0).toInt()
                "HRV ${hrv.toInt()} (${if (pct >= 0) "+" else ""}$pct%)"
            } else {
                status.freshHrvRecentDropPct(nowMs)
                    ?.let { recentDropPct -> "HRV ${hrv.toInt()} (-${recentDropPct.roundToInt()}% vs 5m)" }
                    ?: "HRV ${hrv.toInt()}"
            }
            if (baseline != null && status.hrvBaselineSamples in 1 until HealthInsightPolicy.MIN_HRV_BASELINE_SAMPLES) {
                items += "HRV base ${status.hrvBaselineSamples}/${HealthInsightPolicy.MIN_HRV_BASELINE_SAMPLES}"
            }
            hrvPnn50PctDiagnosticOrNull(status.hrvPnn50Pct)?.let { items += "pNN50 ${String.format(Locale.US, "%.0f", it)}%" }
            HealthMetricsMath.acceptedRollingHrvAvg5mMsOrNull(status.hrvAvg5mMs, status.hrvSamples5m)
                ?.let { items += "HRV 5m ${it.toInt()}" }
            HealthMetricsMath.acceptedRollingHrvTrendMsPerMinOrNull(status.hrvTrendMsPerMin, status.hrvSamples5m)
                ?.takeIf { abs(it) >= 1.0 }
                ?.let { trend ->
                items += "HRV ${if (trend >= 0) "+" else ""}${trend.toInt()}/min"
            }
        }
        stressDisplayDecision.score?.takeIf { stressFresh }?.let { score ->
            val level = StressDisplayPolicy.stressLevel(score, status.stressConfidence)
            items += "Stress $score ${level.lowercase(Locale.US)}"
            items += stressConfidenceEvidence(status)
            if (hrOnlySustainedStress && !items.contains("HR-only sustained")) {
                items += "HR-only sustained"
            }
            if (hrvOnlySustainedStress && !items.contains("HRV-only sustained")) {
                items += "HRV-only sustained"
            }
        }
        return items.take(4)
    }

    private fun stressEvidence(status: ClawHarkStatus, nowMs: Long): List<String> {
        return StressEvidenceFormatter.watchFaceEvidence(status, nowMs)
    }

    private fun stressAuditEvidence(status: ClawHarkStatus, nowMs: Long): List<String> {
        return StressEvidenceFormatter.auditEvidence(status, nowMs)
    }

    private fun stressConfidenceEvidence(status: ClawHarkStatus): String {
        return StressSignalCopy.confidenceLine(
            confidence = status.stressConfidence,
            signalAlignment = status.stressSignalAlignment
        )
    }

    private fun mixedStressCaution(status: ClawHarkStatus, nowMs: Long): MixedStressCaution? {
        val alignment = status.stressSignalAlignment?.lowercase(Locale.US)
        val drivers = HealthSignalFreshness.stressDrivers(status, nowMs).toSet()
        return when {
            alignment == "mixed_hrv_high" || "stress_signals_mixed_hrv_high" in drivers ->
                MixedStressCaution(
                    mode = "stress_mixed_hrv_high",
                    largeText = "HRV MIX",
                    priority = STRESS_MIXED_CAUTION_PRIORITY,
                    accentColor = 0xFFFFD54F.toInt(),
                    backgroundColor = 0xFF141005.toInt()
                )
            alignment == "mixed_hr_high" || "stress_signals_mixed_hr_high" in drivers ->
                MixedStressCaution(
                    mode = "stress_mixed_hr_high",
                    largeText = "HR MIX",
                    priority = STRESS_MIXED_CAUTION_PRIORITY,
                    accentColor = 0xFFFFC04D.toInt(),
                    backgroundColor = 0xFF111006.toInt()
                )
            else -> null
        }
    }

    private fun hrvEvidence(status: ClawHarkStatus, nowMs: Long): List<String> {
        val items = mutableListOf<String>()
        val freshHrv = freshHrvRmssd(status, nowMs)
        val freshHr = freshHeartRate(status, nowMs)

        freshHrv?.let { hrv ->
            val baseline = acceptedHrvRmssdMsOrNull(status.hrvBaselineRmssdMs)?.takeIf { it > 0.0 }
            items += if (baseline != null) {
                val pct = ((hrv - baseline) / baseline * 100.0).toInt()
                "HRV ${hrv.toInt()} (${if (pct >= 0) "+" else ""}$pct%)"
            } else {
                status.freshHrvRecentDropPct(nowMs)
                    ?.let { recentDropPct -> "HRV ${hrv.toInt()} (-${recentDropPct.roundToInt()}% vs 5m)" }
                    ?: "HRV ${hrv.toInt()}"
            }
            HealthMetricsMath.acceptedRollingHrvAvg5mMsOrNull(status.hrvAvg5mMs, status.hrvSamples5m)
                ?.let { items += "HRV 5m ${it.toInt()}" }
            HealthMetricsMath.acceptedRollingHrvTrendMsPerMinOrNull(status.hrvTrendMsPerMin, status.hrvSamples5m)
                ?.takeIf { abs(it) >= 1.0 }
                ?.let { trend ->
                items += "HRV ${if (trend >= 0) "+" else ""}${trend.toInt()}/min"
            }
            hrvQualityDiagnosticOrNull(status.hrvQuality)?.let { quality ->
                items += "HRV q ${(quality.coerceIn(0.0, 1.0) * 100.0).toInt()}%"
            }
        }
        freshHr?.let { hr ->
            items += "HR ${heartRateDisplayBpm(hr)}"
        }
        return items.take(4)
    }

    private fun movementEvidence(
        status: ClawHarkStatus,
        nowMs: Long,
        freshHr: Double,
        movementLabel: String
    ): List<String> {
        val items = mutableListOf(movementLabel, "HR ${heartRateDisplayBpm(freshHr)}")
        val stepsRateFresh = HealthSignalFreshness.isFreshPlausibleStepsRate(
            status.stepsPerMin,
            status.stepsPerMinAtMs,
            nowMs
        )
        val distanceRateFresh = HealthSignalFreshness.isFreshPlausibleDistanceRate(
            status.distanceMPerMin,
            status.distanceMPerMinAtMs,
            nowMs
        )
        val caloriesRateFresh = HealthSignalFreshness.isFreshPlausibleCaloriesRate(
            status.caloriesPerMin,
            status.caloriesPerMinAtMs,
            nowMs
        )
        if (stepsRateFresh || distanceRateFresh || caloriesRateFresh) {
            status.stepsPerMin?.takeIf { stepsRateFresh }?.let { items += "Steps ${it.toInt()}/min" }
            status.distanceMPerMin?.takeIf { distanceRateFresh }?.let { items += "Pace ${it.toInt()} m/min" }
            status.caloriesPerMin?.takeIf { caloriesRateFresh }?.let { items += "Cal ${it.toInt()}/min" }
        }
        if (HealthSignalFreshness.isMovementContextFresh(status.activityAtMs, nowMs)) {
            status.activityState?.takeIf { it.isNotBlank() }?.let { items += "Activity ${it.toActivityLabel()}" }
        }
        return items.take(4)
    }

    private fun String.toActivityLabel(): String {
        return lowercase(Locale.US)
            .removePrefix("user_activity_")
            .split('_')
            .filter { it.isNotBlank() }
            .joinToString(" ") { it.replaceFirstChar { char -> char.titlecase(Locale.US) } }
            .ifBlank { "Active" }
    }

    private fun String.defaultAgentAccentColor(): Int = when (this) {
        "agent_weather", "agent_rain" -> 0xFF7EC8FF.toInt()
        "agent_commute" -> 0xFFB5F06A.toInt()
        else -> 0xFFB7F2D0.toInt()
    }

    private fun String.defaultAgentBackgroundColor(): Int = when (this) {
        "agent_weather", "agent_rain" -> 0xFF03111C.toInt()
        "agent_commute" -> 0xFF071207.toInt()
        else -> 0xFF05080C.toInt()
    }

    private fun String.defaultAgentMetricScale(): Float = when (this) {
        "agent_weather", "agent_rain" -> 1.02f
        "agent_commute" -> 0.96f
        else -> 0.92f
    }

    private fun String?.parseHexColorOrNull(): Int? {
        val value = this?.trim()?.removePrefix("#") ?: return null
        if (value.length != 6 && value.length != 8) return null
        val parsed = value.toLongOrNull(radix = 16) ?: return null
        return if (value.length == 6) {
            (0xFF000000L or parsed).toInt()
        } else {
            parsed.toInt()
        }
    }

    private const val STRESS_ELEVATED_SCORE = 55
    private const val STRESS_HIGH_SCORE = 75
    private const val STRESS_ELEVATED_PRIORITY = 67
    private const val STRESS_HIGH_PROTECTED_PRIORITY = 82
    private const val STRESS_MIXED_CAUTION_PRIORITY = 72
    private const val RECENT_STRAIN_PRIORITY = 72
    private const val MOVEMENT_HEART_RATE_ATTENTION_PRIORITY = 64
    private const val MOVEMENT_HEART_RATE_HIGH_PRIORITY = 90
    private const val MOVEMENT_HEART_RATE_CRITICAL_PRIORITY = 94
    private const val LEGACY_AGENT_COMMUTE_PRIORITY = 70

    private data class MixedStressCaution(
        val mode: String,
        val largeText: String,
        val priority: Int,
        val accentColor: Int,
        val backgroundColor: Int
    )
}
