package ai.etti.clawhark

import java.util.Locale
import kotlin.math.roundToInt

object WatchFaceStatusPresentation {
    fun select(
        status: ClawHarkStatus,
        payload: AgentFacePayload,
        nowMs: Long
    ): ClawHarkPresentation {
        return WatchFaceDecisionSelector.select(status, payload, nowMs).presentation
    }

    internal fun selectForExecutorCandidate(
        status: ClawHarkStatus,
        payload: AgentFacePayload,
        nowMs: Long,
        dynamicCandidate: DynamicFaceState?
    ): ClawHarkPresentation {
        val normalDriveSummary = drivePayloadSummary(payload, nowMs)
        capturePausedWarning(status)?.let { return it }
        micSilencedWarning(status)?.let { return it }
        audioReadRestartWarning(status)?.let { return it }
        recorderDisabledWarning(status)?.let { return it }
        micPermissionWarning(status)?.let { return it }
        micInactiveWarning(status)?.let { return it }
        recorderStoppedWarning(status)?.let { return it }
        watchfaceMismatchWarning(status)?.let { return it }
        driveAuthWarning(status)?.let { return it }
        dynamicCandidate
            ?.takeUnless { it.isAgentContext() }
            ?.let { dynamic ->
                if (
                    normalDriveSummary != null &&
                    normalDriveSummary.preemptsNonProtectedLocal(dynamic)
                ) {
                    return normalDriveSummary
                }
                return dynamic.toPresentation(status, nowMs)
            }
        dynamicCandidate?.let { dynamic -> return dynamic.toPresentation(status, nowMs) }
        normalDriveSummary?.let { return it }
        return normalHealthSummary(status, nowMs)
    }

    private fun DynamicFaceState.isAgentContext(): Boolean {
        return mode.startsWith("agent_")
    }

    private fun ClawHarkPresentation.preemptsNonProtectedLocal(dynamic: DynamicFaceState): Boolean {
        if (mode != "agent_drive") return false
        if (DynamicFaceRules.isProtectedLocalDynamicState(dynamic)) return false
        return true
    }

    private fun DynamicFaceState.toPresentation(status: ClawHarkStatus, nowMs: Long): ClawHarkPresentation {
        val matchingComplicationPresentation = status.toPresentation(nowMs).takeIf { it.mode == mode }
        val detail = watchFaceDetailLines().joinToString("\n")
        return ClawHarkPresentation(
            mode = mode,
            title = largeText,
            shortText = largeText.take(MAX_SHORT_TEXT_CHARS),
            detailText = detail,
            rangeValue = matchingComplicationPresentation?.rangeValue ?: rangeValueFor(status, nowMs),
            warning = matchingComplicationPresentation?.warning ?: (!minimal && priority >= WARNING_PRIORITY),
            evidence = evidence,
            auditEvidence = auditEvidence
        )
    }

    private fun DynamicFaceState.rangeValueFor(status: ClawHarkStatus, nowMs: Long): Float {
        return when {
            mode.startsWith("stress_") ->
                StressDisplayPolicy.displayDecision(status, nowMs)
                    .takeIf { it.displayable }
                    ?.score
                    ?.toFloat()
                    ?.coerceIn(0f, 100f)
            mode == CyclingHeartRateZonePolicy.MODE ->
                CyclingHeartRateZonePolicy.rangeValue(status, nowMs)
            mode.startsWith("heart_rate_") || mode == "movement_hr" || mode == "exercise_hr" ->
                HealthInsightPolicy.heartRateInsight(status, nowMs)?.rangeValue
            mode == "hrv_suppressed" || mode == "hrv_recent_drop" ->
                HealthInsightPolicy.hrvInsight(status, nowMs)?.rangeValue
            mode == "hr_hrv_strain" ->
                DynamicFaceRules.recentStrainRangeValue(status, nowMs)
            mode.startsWith("battery_") ->
                status.batteryRiskRangeValue()
            else -> null
        } ?: priority.toFloat().coerceIn(0f, 100f)
    }

    private fun ClawHarkStatus.batteryRiskRangeValue(): Float? {
        val level = batteryLevel?.takeIf { it in 0..100 }
        return level?.let { (100 - it).coerceIn(0, 100).toFloat() }
    }

    private fun DynamicFaceState.watchFaceDetailLines(): List<String> {
        if (mode.startsWith("stress_")) {
            return stressWatchFaceDetailLines()
        }
        if (mode == CyclingHeartRateZonePolicy.MODE) {
            return bikingWatchFaceDetailLines()
        }
        if (mode.startsWith("heart_rate_")) {
            return heartRateWatchFaceDetailLines()
        }
        if (mode == "hrv_suppressed" || mode == "hrv_recent_drop") {
            return hrvWatchFaceDetailLines()
        }
        if (mode.startsWith("battery_")) {
            return batteryWatchFaceDetailLines()
        }
        explicitAgentWatchFaceDetailLines()?.let { return it }

        val duplicateTitle = largeText
            .replace(Regex("\\s+"), " ")
            .trim()
            .lowercase(Locale.US)
            .takeIf { mode.startsWith("agent_") }
        val lines = buildList {
            headline.toWatchFacePart(MAX_DYNAMIC_LINE_CHARS).takeIf { it.isNotEmpty() }?.let(::add)
            addAll(message.toWatchFaceLines(MAX_DYNAMIC_LINE_CHARS).take(MAX_DYNAMIC_MESSAGE_LINES))
            addAll(evidence.map { it.toWatchFacePart(MAX_DYNAMIC_LINE_CHARS) })
            if (isEmpty()) add(largeText.toWatchFacePart(MAX_DYNAMIC_LINE_CHARS))
        }
            .filter { it.isNotEmpty() }
            .filter { line -> duplicateTitle == null || line.lowercase(Locale.US) != duplicateTitle }
            .distinctBy { it.lowercase(Locale.US) }
            .take(MAX_DRIVE_LINES)
        return lines.ifEmpty { listOf(largeText.toWatchFacePart(MAX_DYNAMIC_LINE_CHARS)) }
    }

    private fun DynamicFaceState.explicitAgentWatchFaceDetailLines(): List<String>? {
        if (!mode.startsWith("agent_")) return null
        val duplicateTitle = largeText
            .replace(Regex("\\s+"), " ")
            .trim()
            .lowercase(Locale.US)
        val lines = watchFaceLines
            .map { it.toWatchFacePart(MAX_DYNAMIC_LINE_CHARS) }
            .filter { it.isNotEmpty() }
            .filter { it.lowercase(Locale.US) != duplicateTitle }
            .distinctBy { it.lowercase(Locale.US) }
            .take(MAX_DRIVE_LINES - 1)
        return lines.takeIf { it.size >= AgentDynamicContextContract.MIN_VISIBLE_LINES - 1 }
    }

    private fun DynamicFaceState.bikingWatchFaceDetailLines(): List<String> {
        val title = largeText.toWatchFacePart(MAX_DYNAMIC_LINE_CHARS)
        val explicitLines = watchFaceLines
            .drop(1)
            .map { it.toWatchFacePart(MAX_DYNAMIC_LINE_CHARS) }
            .filter { it.isNotEmpty() }
            .filterNot { it.equals(title, ignoreCase = true) }
            .distinctBy { it.lowercase(Locale.US) }
            .take(MAX_DRIVE_LINES - 1)
        if (explicitLines.isNotEmpty()) return explicitLines

        if (title != "HR --") {
            return evidence
                .map { it.toWatchFacePart(MAX_DYNAMIC_LINE_CHARS) }
                .filter { it.startsWith("Z") }
                .distinctBy { it.lowercase(Locale.US) }
                .take(MAX_DRIVE_LINES - 1)
        }

        return evidence
            .map { it.toWatchFacePart(MAX_DYNAMIC_LINE_CHARS) }
            .filter { it.isNotEmpty() }
            .filterNot { it.equals(title, ignoreCase = true) }
            .filterNot(ExercisePresentation::isBikingType)
            .distinctBy { it.lowercase(Locale.US) }
            .take(MAX_DRIVE_LINES - 1)
            .ifEmpty { listOf("HR waiting") }
    }

    private fun DynamicFaceState.heartRateWatchFaceDetailLines(): List<String> {
        val lines = buildList {
            headline.toWatchFacePart(MAX_DYNAMIC_LINE_CHARS).takeIf { it.isNotEmpty() }?.let(::add)
            addAll(message.firstWatchFaceSentenceLines())
            addAll(evidence.map { it.toWatchFacePart(MAX_DYNAMIC_LINE_CHARS) })
            if (isEmpty()) add(largeText.toWatchFacePart(MAX_DYNAMIC_LINE_CHARS))
        }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.US) }
            .take(MAX_DRIVE_LINES)
        return lines.ifEmpty { listOf(largeText.toWatchFacePart(MAX_DYNAMIC_LINE_CHARS)) }
    }

    private fun DynamicFaceState.stressWatchFaceDetailLines(): List<String> {
        val compactEvidence = evidence.compactStressEvidenceForWatchFace()
        val primaryEvidence = compactEvidence.firstOrNull { it.hasCompactStressVitalsPair() }
            ?: compactEvidence.firstOrNull { it.isStressVitalLine() }
        val confidenceLine = compactEvidence.firstOrNull { it.startsWith("Stress ") }
        val headlineLine = headline.toWatchFacePart(MAX_DYNAMIC_LINE_CHARS).takeIf { it.isNotEmpty() }
        val visibleHeadline = if (primaryEvidence != null) {
            headlineLine?.withStressConfidenceSuffix(confidenceLine?.stressConfidenceSuffix())
        } else {
            headlineLine
        }
        val actionLine = stressActionLine()
        val lines = buildList {
            visibleHeadline?.let(::add)
            if (primaryEvidence != null) {
                add(primaryEvidence)
                actionLine?.let(::add)
                if (size < MAX_STRESS_BODY_LINES) confidenceLine?.let(::add)
            } else {
                headlineLine?.let(::add)
                confidenceLine?.let(::add)
                actionLine?.let(::add)
                addAll(compactEvidence.filter { it != confidenceLine })
            }
        }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.US) }
            .take(MAX_STRESS_BODY_LINES)
        return lines.ifEmpty { listOf(largeText.toWatchFacePart(MAX_DYNAMIC_LINE_CHARS)) }
    }

    private fun DynamicFaceState.stressActionLine(): String? {
        val compactMessage = message
            .replace(Regex("\\s+"), " ")
            .trim()
            .takeIf { it.isNotEmpty() && it.length <= MAX_DYNAMIC_LINE_CHARS }
        val fallback = when {
            mode == "stress_mixed_hrv_high" -> "Treat as body strain"
            mode == "stress_mixed_hr_high" -> "Check context before stress"
            headline.contains("HR + HRV", ignoreCase = true) -> "Downshift before continuing"
            headline.contains("HRV", ignoreCase = true) -> "Reduce load, breathe slowly"
            headline.contains("HR ", ignoreCase = true) || headline.contains("heart rate", ignoreCase = true) ->
                "Slow the next minute"
            else -> "Downshift before continuing"
        }
        return (compactMessage ?: fallback).toWatchFacePart(MAX_DYNAMIC_LINE_CHARS)
    }

    private fun DynamicFaceState.hrvWatchFaceDetailLines(): List<String> {
        val lines = buildList {
            headline.toWatchFacePart(MAX_DYNAMIC_LINE_CHARS).takeIf { it.isNotEmpty() }?.let(::add)
            addAll(evidence.map { it.toWatchFacePart(MAX_DYNAMIC_LINE_CHARS) })
            if (size < MAX_DRIVE_LINES) {
                addAll(message.toWatchFaceLines(MAX_DYNAMIC_LINE_CHARS).take(1))
            }
        }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.US) }
            .take(MAX_DRIVE_LINES)
        return lines.ifEmpty { listOf(largeText.toWatchFacePart(MAX_DYNAMIC_LINE_CHARS)) }
    }

    private fun DynamicFaceState.batteryWatchFaceDetailLines(): List<String> {
        val lines = buildList {
            headline.toWatchFacePart(MAX_DYNAMIC_LINE_CHARS).takeIf { it.isNotEmpty() }?.let(::add)
            addAll(evidence.map { it.toWatchFacePart(MAX_DYNAMIC_LINE_CHARS) })
            if (size < MAX_DRIVE_LINES) {
                addAll(message.toWatchFaceLines(MAX_DYNAMIC_LINE_CHARS).take(1))
            }
        }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.US) }
            .take(MAX_DRIVE_LINES)
        return lines.ifEmpty { listOf(largeText.toWatchFacePart(MAX_DYNAMIC_LINE_CHARS)) }
    }

    private fun List<String>.compactStressEvidenceForWatchFace(): List<String> {
        val normalized = map { it.toWatchFacePart(MAX_DYNAMIC_LINE_CHARS) }
            .filter { it.isNotEmpty() }
        val stress = normalized.firstOrNull { it.startsWith("Stress ") }
        val confidence = normalized.firstOrNull { it.startsWith("Conf ") }
        val vitalsPair = compactStressVitalsPair(normalized)
        val combined = if (stress != null && confidence != null) {
            "$stress $confidence".toWatchFacePart(MAX_DYNAMIC_LINE_CHARS)
        } else {
            null
        }
        return buildList {
            combined?.let(::add)
            vitalsPair?.let(::add)
            addAll(normalized.filter { line ->
                (combined == null || (line != stress && line != confidence)) &&
                    (vitalsPair == null || !line.isStressVitalLine())
            })
        }
            .distinctBy { it.lowercase(Locale.US) }
            .take(MAX_DRIVE_LINES)
    }

    private fun compactStressVitalsPair(lines: List<String>): String? {
        val orderedVitals = buildList {
            var hasHr = false
            var hasHrv = false
            for (line in lines) {
                when {
                    !hasHr && line.isAtomicStressHrLine() -> {
                        add(line.compactStressVitalLine())
                        hasHr = true
                    }
                    !hasHrv && line.isAtomicStressHrvLine() -> {
                        add(line.compactStressVitalLine())
                        hasHrv = true
                    }
                }
                if (hasHr && hasHrv) break
            }
        }
        if (orderedVitals.size < 2) return null
        return orderedVitals.joinToString(" | ").toWatchFacePart(MAX_DYNAMIC_LINE_CHARS)
    }

    private fun String.isAtomicStressHrLine(): Boolean {
        return startsWith("HR ") && !contains("HRV ")
    }

    private fun String.isAtomicStressHrvLine(): Boolean {
        return startsWith("HRV ")
    }

    private fun String.isStressVitalLine(): Boolean {
        return startsWith("HR ") || startsWith("HRV ")
    }

    private fun String.hasCompactStressVitalsPair(): Boolean {
        return contains(" | HR ") || contains(" | HRV ")
    }

    private fun String.stressConfidenceSuffix(): String? {
        val match = Regex("""\bConf\s+(\d+%)(?:\s+(.+))?""")
            .find(this)
            ?: return null
        val pct = match.groupValues.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return null
        val badge = match.groupValues.getOrNull(2)?.trim()?.takeIf { it.isNotEmpty() }
        return listOfNotNull(pct, badge)
            .joinToString(" ")
            .takeIf { it.length <= MAX_STRESS_CONFIDENCE_SUFFIX_CHARS }
    }

    private fun String.withStressConfidenceSuffix(suffix: String?): String {
        val compactSuffix = suffix?.takeIf { it.isNotBlank() } ?: return this
        val candidate = "$this $compactSuffix"
        if (candidate.length <= MAX_DYNAMIC_LINE_CHARS) return candidate

        val suffixWithSeparator = " $compactSuffix"
        val baseBudget = MAX_DYNAMIC_LINE_CHARS - suffixWithSeparator.length
        if (baseBudget <= 0) return this
        val compactBase = ellipsizeDrivePart(baseBudget)
        val compactCandidate = "$compactBase$suffixWithSeparator"
        return if (compactCandidate.length <= MAX_DYNAMIC_LINE_CHARS) compactCandidate else this
    }

    private fun String.compactStressVitalLine(): String {
        val metric = substringBefore(" (").trim()
        val firstQualifier = Regex("""\(([^,)]+)""")
            .find(this)
            ?.groupValues
            ?.getOrNull(1)
            ?.replace(" vs base", "")
            ?.trim()
        return listOfNotNull(metric, firstQualifier)
            .joinToString(" ")
            .toWatchFacePart(MAX_DYNAMIC_LINE_CHARS)
    }

    private fun normalHealthSummary(status: ClawHarkStatus, nowMs: Long): ClawHarkPresentation {
        val freshHr = freshHeartRate(status, nowMs)
        val freshHrv = freshHrv(status, nowMs)
        val stressDisplayDecision = StressDisplayPolicy.displayDecision(status, nowMs)
        val suppressStressForMovement = MovementStressPolicy.suppressesStress(status, nowMs)
        val displayableStress = stressDisplayDecision.displayable && !suppressStressForMovement
        val visibleStressScore = stressDisplayDecision.score
            ?.takeIf { displayableStress }
        val freshStressScore = visibleStressScore?.takeIf {
            HealthSignalFreshness.isStressFresh(status.stressAtMs, nowMs)
        }
        val displayStressShortText = StressDisplayPolicy.stressShortText(freshStressScore, status.stressConfidence)
        val title = when {
            displayableStress -> stressTitle(status, nowMs)
            freshHr != null || freshHrv != null -> "Vitals live"
            status.heartRateAvailable || status.passiveHeartRateAvailable ||
                status.dailyMetricsAvailable || status.heartRateBaselineBpm != null -> "Vitals waiting"
            else -> "Vitals unavailable"
        }
        val heartRateLine = vitalStatusLine(status, heartRateText(status, freshHr, nowMs))
        val evidence = buildList {
            if (displayableStress) {
                add(stressText(status, visibleStressScore, displayableStress))
            }
            add(heartRateLine)
            add(hrvText(status, nowMs))
            movementText(status, nowMs)?.let(::add)
        }
        val shortText = when {
            displayableStress -> displayStressShortText
            freshHr != null -> "HR ${heartRateDisplayBpm(freshHr)}"
            freshHrv != null -> "HRV ${freshHrv.toInt()}"
            else -> "STR --"
        }.take(MAX_SHORT_TEXT_CHARS)

        return ClawHarkPresentation(
            mode = when {
                displayableStress -> "watchface_stress"
                freshHr != null || freshHrv != null -> "watchface_health"
                else -> "watchface_vitals_waiting"
            },
            title = title,
            shortText = shortText,
            detailText = evidence.joinToString(" · "),
            rangeValue = visibleStressScore?.toFloat()?.coerceIn(0f, 100f) ?: if (freshHr != null || freshHrv != null) 70f else 25f,
            warning = displayableStress &&
                StressDisplayPolicy.stressLevel(freshStressScore, status.stressConfidence)
                    .lowercase(Locale.US) in setOf("high", "elevated"),
            evidence = evidence,
            auditEvidence = evidence.withHealthSourceAuditLines(status, nowMs)
        )
    }

    private fun audioReadRestartWarning(status: ClawHarkStatus): ClawHarkPresentation? {
        if (!status.recording && !status.audioReadRestartInFlight) return null
        if (!status.audioReadRestartInFlight) return null

        val evidence = listOf(
            "Rebuilding hardware recorder",
            "AudioRead restart active",
            "Verify mic if it sticks"
        )
        return ClawHarkPresentation(
            mode = "mic_restarting",
            title = "Mic restarting",
            shortText = "MIC",
            detailText = evidence.joinToString("\n"),
            rangeValue = 88f,
            warning = true,
            evidence = evidence
        )
    }

    private fun recorderDisabledWarning(status: ClawHarkStatus): ClawHarkPresentation? {
        if (status.recorderEnabled) return null

        val evidence = listOf(
            "Enable recorder in app",
            "Watchface resumes capture",
            "Drive audit marks disabled"
        )
        return ClawHarkPresentation(
            mode = "recorder_disabled",
            title = "Recorder off",
            shortText = "OFF",
            detailText = evidence.joinToString("\n"),
            rangeValue = 10f,
            warning = true,
            evidence = evidence
        )
    }

    private fun micPermissionWarning(status: ClawHarkStatus): ClawHarkPresentation? {
        if (!status.recorderEnabled || status.recording || status.audioReadRestartInFlight) return null
        if (!status.lastUnexpected.contains("mic", ignoreCase = true) ||
            !status.lastUnexpected.contains("permission", ignoreCase = true)
        ) {
            return null
        }

        val evidence = listOf(
            "Grant microphone in app",
            "Capture is paused",
            "Recorder setting stays enabled"
        )
        return ClawHarkPresentation(
            mode = "mic_permission_missing",
            title = "Mic permission",
            shortText = "MIC",
            detailText = evidence.joinToString("\n"),
            rangeValue = 96f,
            warning = true,
            evidence = evidence
        )
    }

    private fun micInactiveWarning(status: ClawHarkStatus): ClawHarkPresentation? {
        if (!status.recorderEnabled || status.recording || status.audioReadRestartInFlight) return null
        val staleMicSession = status.recorderServiceRecording ||
            status.audioRecordActive ||
            status.lastUnexpected.contains("mic hardware inactive", ignoreCase = true) ||
            status.lastUnexpected.contains("mic session missing", ignoreCase = true)
        if (!staleMicSession) return null

        val evidence = listOf(
            "Hardware mic not active",
            "Rebuilding recorder",
            "Keep watchface visible"
        )
        return ClawHarkPresentation(
            mode = "mic_inactive",
            title = "Mic inactive",
            shortText = "MIC?",
            detailText = evidence.joinToString("\n"),
            rangeValue = 92f,
            warning = true,
            evidence = evidence
        )
    }

    private fun capturePausedWarning(status: ClawHarkStatus): ClawHarkPresentation? {
        if (status.recording || !status.recorderEnabled) return null
        val detail = when (status.capturePauseReason) {
            "charging" -> "Paused on the charger"
            "off_wrist" -> "Paused off wrist"
            "asleep" -> "Paused while asleep"
            "checking_wrist" -> "Checking wrist detection"
            else -> return null
        }
        return ClawHarkPresentation(
            mode = "capture_paused",
            title = "NOT RECORDING",
            shortText = "PAUSED",
            detailText = detail,
            rangeValue = 0f,
            warning = true,
            evidence = listOf(detail)
        )
    }

    private fun recorderStoppedWarning(status: ClawHarkStatus): ClawHarkPresentation? {
        if (!status.recorderEnabled || status.recording || status.audioReadRestartInFlight) return null

        val evidence = listOf(
            "Watchface is re-arming",
            "Recorder setting is enabled",
            "Check mic if it sticks"
        )
        return ClawHarkPresentation(
            mode = "recorder_stopped",
            title = "NOT RECORDING",
            shortText = "REC?",
            detailText = evidence.joinToString("\n"),
            rangeValue = 15f,
            warning = true,
            evidence = evidence
        )
    }

    private fun watchfaceMismatchWarning(status: ClawHarkStatus): ClawHarkPresentation? {
        val appVersionKnown = status.appVersionName != null || status.appVersionCode != null
        if (!appVersionKnown) return null
        val mismatch = !status.watchfacePackageInstalled ||
            (status.watchfaceVersionCode != null && !status.watchfaceVersionAligned)
        if (!mismatch) return null

        val evidence = buildList {
            add(if (status.watchfacePackageInstalled) "Reinstall watchface APK" else "Install watchface APK")
            status.appVersionName?.let { add("App $it installed") }
            status.watchfaceVersionName?.let { add("Face $it installed") }
                ?: add("Face package missing")
        }
            .distinct()
            .take(MAX_DRIVE_LINES - 1)
        return ClawHarkPresentation(
            mode = "watchface_reinstall_required",
            title = "Face reinstall",
            shortText = "FACE",
            detailText = evidence.joinToString("\n"),
            rangeValue = 90f,
            warning = true,
            evidence = evidence
        )
    }

    private fun micSilencedWarning(status: ClawHarkStatus): ClawHarkPresentation? {
        if (!status.recorderEnabled) return null

        val unexpectedMicSilence = status.lastUnexpected.contains("mic", ignoreCase = true) &&
            status.lastUnexpected.contains("silent", ignoreCase = true)
        val recorderAttemptActive = status.recording ||
            status.recorderServiceRecording ||
            status.audioRecordActive ||
            status.micSessionPresent
        if (!recorderAttemptActive || (!status.micSilencedBySystem && !unexpectedMicSilence)) return null

        val evidence = listOf(
            "Foreground re-arm needed",
            "Android blocked background mic",
            "Recorder stays enabled"
        )
        return ClawHarkPresentation(
            mode = "mic_rearm_required",
            title = "Mic muted",
            shortText = "MIC",
            detailText = evidence.joinToString("\n"),
            rangeValue = 95f,
            warning = true,
            evidence = evidence
        )
    }

    private fun drivePayloadSummary(payload: AgentFacePayload, nowMs: Long): ClawHarkPresentation? {
        val lines = AgentFaceVisibleLines.lastKnownDriveLines(payload)
        if (lines.isEmpty()) return null
        val title = lines.first()
        val bodyLines = lines.drop(1)
        val priority = rootPayloadPriority(payload, nowMs)

        return ClawHarkPresentation(
            mode = "agent_drive",
            title = title.take(AgentFaceVisibleLines.MAX_TITLE_CHARS),
            shortText = lines.first().take(MAX_SHORT_TEXT_CHARS),
            detailText = bodyLines.joinToString("\n"),
            rangeValue = priority.toFloat(),
            warning = priority >= WARNING_PRIORITY,
            evidence = lines
        )
    }

    private fun driveAuthWarning(status: ClawHarkStatus): ClawHarkPresentation? {
        val evidenceText = listOfNotNull(
            status.driveLastErrorKind,
            status.driveStatus,
            status.lastUnexpected
        ).joinToString(" ").lowercase(Locale.US)
        val authFailure = status.driveLastHttpCode == 401 ||
            "http_401" in evidenceText ||
            "unauthorized" in evidenceText ||
            ("auth" in evidenceText && ("failed" in evidenceText || "expired" in evidenceText))
        if (!authFailure) return null

        val evidence = listOf(
            "Relink Drive on watch",
            "Mic audio stays local",
            "Uploads resume after auth"
        )
        return ClawHarkPresentation(
            mode = "drive_auth_required",
            title = "Drive auth",
            shortText = "AUTH",
            detailText = evidence.joinToString("\n"),
            rangeValue = 98f,
            warning = true,
            evidence = evidence
        )
    }

    private fun rootPayloadPriority(payload: AgentFacePayload, nowMs: Long): Int {
        return payload.rootEffectivePriority(nowMs)
    }

    private fun stressText(
        status: ClawHarkStatus,
        freshStressScore: Int?,
        displayableStress: Boolean
    ): String {
        return when {
            displayableStress -> {
                "${StressDisplayPolicy.stressShortText(freshStressScore, status.stressConfidence)} ${StressSignalCopy.inlineConfidence(
                    confidence = status.stressConfidence,
                    signalAlignment = status.stressSignalAlignment
                )}"
            }
            freshStressScore != null -> {
                val confidence = (status.stressConfidence.coerceIn(0.0, 1.0) * 100.0).roundToInt()
                val detail = "logged"
                "STR $freshStressScore $detail ${loggedStressConfidenceSuffix(status, confidence, detail)}"
            }
            else -> "STR --"
        }
    }

    private fun loggedStressConfidenceSuffix(status: ClawHarkStatus, confidence: Int, detail: String): String {
        val badge = StressSignalCopy.alignmentBadge(status.stressSignalAlignment)
            ?.takeUnless { detail.contains(it, ignoreCase = true) }
        return listOfNotNull("$confidence%", badge).joinToString(" ")
    }

    private fun heartRateText(status: ClawHarkStatus, freshHr: Double?, nowMs: Long): String {
        if (freshHr != null) {
            val baseline = acceptedHeartRateBpmOrNull(status.heartRateBaselineBpm)
            val delta = baseline?.let { freshHr - it }
            return buildString {
                append("HR ").append(heartRateDisplayBpm(freshHr))
                delta?.let {
                    append(" ")
                    append(if (it >= 0) "+" else "-")
                    append(heartRateDeltaDisplayBpm(it))
                } ?: status.freshHeartRateRecentRiseBpm(nowMs)?.let { riseBpm ->
                    append(" +").append(heartRateDeltaDisplayBpm(riseBpm)).append(" vs 5m")
                }
                HealthMetricsMath.acceptedRollingHeartRateAvg1mBpmOrNull(
                    status.heartRateAvg1mBpm,
                    status.heartRateSamples1m
                )?.let {
                    append(" · 1m ").append(heartRateDisplayBpm(it))
                }
            }
        }

        HeartRateRejectionCopy.futureTimestampWatchFaceLine(
            heartRateAvailable = status.heartRateAvailable,
            heartRateBpm = status.heartRateBpm,
            heartRateAtMs = status.heartRateAtMs,
            heartRateSource = status.heartRateSource,
            nowMs = nowMs
        )?.let { diagnostic ->
            return diagnostic
        }

        HeartRateRejectionCopy.freshWatchFaceLine(
            reason = status.heartRateRejectedReason,
            rejectedBpm = status.heartRateRejectedBpm,
            atMs = status.heartRateRejectedAtMs,
            nowMs = nowMs
        )?.let { diagnostic ->
            return diagnostic
        }

        status.heartRateSampleQuality
            ?.takeUnless(::sampleQualityAllowsAcceptedCurrentSample)
            ?.takeIf { HealthSignalFreshness.isHeartRateFresh(status.heartRateAtMs, nowMs) }
            ?.let(HeartRateRejectionCopy::watchFaceLine)
            ?.let { diagnostic ->
                return diagnostic
            }

        HeartRateRejectionCopy.staleOrInvalidWatchFaceLine(
            heartRateAvailable = status.heartRateAvailable,
            heartRateBpm = status.heartRateBpm,
            heartRateAtMs = status.heartRateAtMs,
            heartRateSource = status.heartRateSource,
            nowMs = nowMs
        )?.let { diagnostic ->
            return diagnostic
        }

        val baseline = acceptedHeartRateBpmOrNull(status.heartRateBaselineBpm)
        HeartRateAvailabilityCopy.watchFaceLine(
            heartRateAvailable = status.heartRateAvailable,
            passiveHeartRateAvailable = status.passiveHeartRateAvailable,
            source = status.heartRateAvailabilitySource,
            reason = status.heartRateAvailabilityReason,
            atMs = status.heartRateAvailabilityAtMs,
            passiveSource = status.passiveHeartRateAvailabilitySource,
            passiveReason = status.passiveHeartRateAvailabilityReason,
            passiveAtMs = status.passiveHeartRateAvailabilityAtMs,
            nowMs = nowMs
        )?.let { return it }
        return when {
            status.heartRateAvailable || status.passiveHeartRateAvailable -> {
                baseline?.let { "HR waiting base ${it.toInt()}" } ?: "HR waiting"
            }
            else -> "HR unavailable"
        }
    }

    private fun vitalStatusLine(status: ClawHarkStatus, heartRateText: String): String {
        return buildList {
            add(heartRateText)
            status.batteryLevel?.let { level ->
                add(if (status.batteryCharging) "BAT $level% CHG" else "BAT $level%")
            }
        }.joinToString(" | ")
    }

    private fun hrvText(status: ClawHarkStatus, nowMs: Long): String {
        val presentation = HrvPresentationCopy.select(status, nowMs)
        val freshHrv = presentation.freshRmssdMs ?: return presentation.line
        if (acceptedHrvRmssdMsOrNull(status.hrvBaselineRmssdMs) != null) return presentation.line
        val recentDropPct = status.freshHrvRecentDropPct(nowMs) ?: return presentation.line
        val quality = hrvQualityDiagnosticOrNull(status.hrvQuality)
            ?.let { " q${(it.coerceIn(0.0, 1.0) * 100.0).roundToInt()}%" }
            .orEmpty()
        return "HRV ${freshHrv.toInt()} -${recentDropPct.roundToInt()}% vs 5m$quality"
    }

    private fun movementText(status: ClawHarkStatus, nowMs: Long): String? {
        if (HealthInsightPolicy.hasFreshExerciseContext(status, nowMs)) {
            return status.exerciseType
                ?.takeIf { it.isNotBlank() }
                ?.let(ExercisePresentation::label)
                ?: "Exercise"
        }
        val decision = MovementModePolicy.classify(status, nowMs)
        return MovementModePolicy.visibleStatusLabelOrNull(decision)
    }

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

    private fun freshHrv(status: ClawHarkStatus, nowMs: Long): Double? {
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

    private fun stressTitle(status: ClawHarkStatus, nowMs: Long): String {
        val decision = StressDisplayPolicy.displayDecision(status, nowMs)
        val level = StressDisplayPolicy.stressLevel(decision.score, status.stressConfidence).lowercase(Locale.US)
        if (level in setOf("high", "elevated")) {
            val summary = StressInsightSummary.forStatusPresentation(status, nowMs)
            if (summary.primaryDriver != StressInsightSummary.DRIVER_UNKNOWN) return summary.watchTitle
        }
        return when (level) {
            "high" -> "Stress high"
            "elevated" -> "Stress up"
            "steady" -> "Stress steady"
            "low" -> "Stress low"
            else -> "Stress"
        }
    }

    private fun String.toWatchFacePart(maxChars: Int): String {
        return replace(Regex("\\s+"), " ")
            .trim()
            .ellipsizeDrivePart(maxChars)
    }

    private fun String.firstWatchFaceSentenceLines(): List<String> {
        val trimmed = replace(Regex("\\s+"), " ").trim()
        if (trimmed.isEmpty()) return emptyList()
        val sentenceEnd = listOf('.', '!', '?')
            .map { trimmed.indexOf(it) }
            .filter { it >= 0 }
            .minOrNull()
            ?.plus(1)
            ?: trimmed.length
        return trimmed
            .take(sentenceEnd)
            .trim()
            .toWatchFaceLines(MAX_DYNAMIC_LINE_CHARS)
            .take(1)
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
                if (lines.size >= MAX_DRIVE_LINES) break
            }
        }
        if (current.isNotEmpty() && lines.size < MAX_DRIVE_LINES) {
            lines += current.toString()
        }
        return lines.map { it.ellipsizeDrivePart(maxChars) }
    }

    private fun String.ellipsizeDrivePart(maxChars: Int): String {
        if (length <= maxChars) return this
        return take((maxChars - 3).coerceAtLeast(0)).trimEnd() + "..."
    }

    private const val MAX_SHORT_TEXT_CHARS = 12
    private const val MAX_DYNAMIC_LINE_CHARS = 34
    private const val MAX_DYNAMIC_MESSAGE_LINES = 2
    private const val MAX_DRIVE_LINES = 4
    private const val MAX_STRESS_BODY_LINES = 3
    private const val MAX_STRESS_CONFIDENCE_SUFFIX_CHARS = 18
    private const val WARNING_PRIORITY = 74
}
