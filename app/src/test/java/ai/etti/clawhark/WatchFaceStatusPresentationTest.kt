package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchFaceStatusPresentationTest {
    @Test
    fun normalModeUsesDriveAgentCopyBeforeHealthSummary() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                uploadFields = StatusUploadFields(
                    uploadsSucceeded = 3
                ),
                batteryFields = StatusBatteryFields(
                    batteryLevel = 84
                ),
                heartRateFields = StatusHeartRateFields(
                    passiveHeartRateAvailable = true,
                    heartRateBaselineBpm = 70.0,
                    heartRateBaselineSamples = 12
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = false
                ),
                movementFields = StatusMovementFields(
                    dailyMetricsAvailable = true
                ),
                stressFields = StatusStressFields(
                    stressShortText = "STR --"
                )
            ),
            payload = AgentFacePayload(
                headline = "Start with home",
                message = "One visible home deposit before the work stack opens.",
                updatedAtMs = 70_000L,
                items = listOf(
                    AgentFaceItem("Offboard cleanly", "focus"),
                    AgentFaceItem("Keep coplanner spend explicit", "money")
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("agent_drive", presentation.mode)
        assertEquals("Start with home", presentation.title)
        assertEquals(
            "One visible home deposit before\n" +
                "the work stack opens.\n" +
                "focus: Offboard cleanly",
            presentation.detailText
        )
        assertEquals(
            listOf(
                "Start with home",
                "One visible home deposit before",
                "the work stack opens.",
                "focus: Offboard cleanly"
            ),
            presentation.visibleLines()
        )
        assertEquals(4, presentation.visibleLines().size)
        assertFalse(presentation.visibleLines().any { it.contains("Mindful") || it.contains("just now") })
        assertFalse(presentation.detailText.contains("HR waiting"))
    }

    @Test
    fun normalDrivePayloadUsesEffectiveRootPriorityForRangeAndWarning() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(recording = true, pendingChunks = 0),
            payload = AgentFacePayload(
                headline = "Prepare notes",
                message = "Review the brief before the call.",
                priority = "80",
                updatedAtMs = 95_000L,
                watchFaceLines = listOf(
                    "Prepare notes",
                    "Review the brief",
                    "Send one update"
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("agent_drive", presentation.mode)
        assertEquals(80f, presentation.rangeValue, 0.001f)
        assertTrue(presentation.warning)
    }

    @Test
    fun normalDrivePriorityPreemptsMildLocalHrButNotAsDynamicFace() {
        val decision = WatchFaceDecisionSelector.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 101.0,
                    heartRateAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload(
                headline = "Prepare notes",
                message = "Review the brief before the call.",
                priority = "80",
                updatedAtMs = 99_000L,
                watchFaceLines = listOf(
                    "Prepare notes",
                    "Review the brief",
                    "Send one update"
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("heart_rate_attention", decision.dynamicCandidate!!.mode)
        assertNull(decision.selectedDynamicFace)
        assertEquals("agent_drive", decision.presentation.mode)
        assertEquals(80f, decision.presentation.rangeValue, 0.001f)
        assertEquals(listOf("Prepare notes", "Review the brief", "Send one update"), decision.presentation.visibleLines())
        assertFalse(decision.presentation.detailText.contains("HR 101"))
    }

    @Test
    fun normalDrivePriorityPreemptsNonProtectedHighHr() {
        val decision = WatchFaceDecisionSelector.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 110.0,
                    heartRateAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload(
                headline = "Prepare notes",
                message = "Review the brief before the call.",
                priority = "80",
                updatedAtMs = 99_000L,
                watchFaceLines = listOf(
                    "Prepare notes",
                    "Review the brief",
                    "Send one update"
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("heart_rate_high", decision.dynamicCandidate!!.mode)
        assertNull(decision.selectedDynamicFace)
        assertEquals("agent_drive", decision.presentation.mode)
        assertEquals("Prepare notes", decision.presentation.title)
        assertTrue(decision.presentation.detailText.contains("Review the brief"))
    }

    @Test
    fun normalDrivePriorityPreemptsHighStressBecauseAgentOwnsTheFace() {
        val decision = WatchFaceDecisionSelector.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                stressFields = StatusStressFields(
                    stressScore = 88,
                    stressLevel = "high",
                    stressConfidence = 0.90,
                    stressDisplayable = true,
                    stressShortText = "STR 88!",
                    stressAtMs = 99_000L
                ),
                micFields = StatusMicFields(
                    recorderServiceRecording = true,
                    audioRecordActive = true,
                    micHardwareActive = true,
                    micSessionPresent = true,
                    micSessionActive = true,
                    micSessionObservable = true
                )
            ),
            payload = AgentFacePayload(
                headline = "Critical briefing",
                message = "This should wait while local stress is current.",
                priority = "critical",
                updatedAtMs = 99_000L,
                watchFaceLines = listOf(
                    "Critical briefing",
                    "Review the brief",
                    "Send one update"
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("stress_high", decision.dynamicCandidate!!.mode)
        assertNull(decision.selectedDynamicFace)
        assertEquals(AgentExecutionOutcome.ExecuteAgent, decision.agentExecutionDecision!!.outcome)
        assertEquals("agent_drive", decision.presentation.mode)
        assertEquals("Critical briefing", decision.presentation.title)
        assertTrue(decision.presentation.detailText.contains("Review the brief"))
        assertFalse(decision.presentation.detailText.contains("STR 88"))
    }

    @Test
    fun routineUploadBacklogDoesNotPreemptUsefulDriveCopy() {
        val decision = WatchFaceDecisionSelector.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 6,
                uploadFields = StatusUploadFields(
                    uploadsSucceeded = 4
                ),
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 101.0,
                    heartRateAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload(
                headline = "Critical briefing",
                message = "This should wait while upload backlog is visible.",
                priority = "critical",
                updatedAtMs = 99_000L,
                watchFaceLines = listOf(
                    "Critical briefing",
                    "Review the brief",
                    "Send one update"
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("heart_rate_attention", decision.dynamicCandidate!!.mode)
        assertNull(decision.selectedDynamicFace)
        assertEquals("agent_drive", decision.presentation.mode)
        assertEquals(listOf("Critical briefing", "Review the brief", "Send one update"), decision.presentation.visibleLines())
        assertFalse(decision.presentation.detailText.contains("local"))
    }

    @Test
    fun validAgentDriveSuppressesStaleStressAndOperationalBacklogCopy() {
        val decision = WatchFaceDecisionSelector.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 12,
                uploadFields = StatusUploadFields(
                    uploadsSucceeded = 4,
                    recordingUploadLastBatchRemaining = 12,
                    driveStatus = "OK"
                ),
                healthUploadFields = StatusHealthUploadFields(
                    healthStatus = "local",
                    healthUploadStatus = "BACKLOG",
                    healthPendingBatches = 27
                ),
                stressFields = StatusStressFields(
                    stressScore = 67,
                    stressLevel = "elevated",
                    stressConfidence = 0.74,
                    stressDisplayable = false,
                    stressShortText = "STR --",
                    stressDisplayState = "stale",
                    stressDisplayBlockers = listOf("stale"),
                    stressAtMs = 10_000L
                )
            ),
            payload = AgentFacePayload(
                headline = "Agent task",
                message = "Do the thing Agent picked.",
                priority = "normal",
                updatedAtMs = 99_000L,
                watchFaceLines = listOf(
                    "Agent task",
                    "Do the picked thing",
                    "Keep it concrete"
                )
            ),
            nowMs = 100_000L
        )

        assertNull(decision.selectedDynamicFace)
        assertEquals("agent_drive", decision.presentation.mode)
        assertEquals(
            listOf("Agent task", "Do the picked thing", "Keep it concrete"),
            decision.presentation.visibleLines()
        )
        val centerText = WatchFaceCenterText.lines(decision.presentation).joinToString("\n")
        assertFalse(centerText.contains("STR --"))
        assertFalse(centerText.contains("stale", ignoreCase = true))
        assertFalse(centerText.contains("backlog", ignoreCase = true))
        assertFalse(centerText.contains("Health", ignoreCase = true))
    }

    @Test
    fun expiredDriveBackedAgentStillDefinesWatchfaceInsteadOfStaleStressCopy() {
        val decision = WatchFaceDecisionSelector.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 12,
                uploadFields = StatusUploadFields(
                    recordingUploadLastBatchRemaining = 12,
                    driveStatus = "OK"
                ),
                healthUploadFields = StatusHealthUploadFields(
                    healthUploadStatus = "BACKLOG",
                    healthPendingBatches = 27
                ),
                micFields = StatusMicFields(
                    recorderServiceRecording = true,
                    audioRecordActive = true,
                    micHardwareActive = true,
                    micSessionPresent = true,
                    micSessionActive = true,
                    micSessionObservable = true
                ),
                stressFields = StatusStressFields(
                    stressScore = 67,
                    stressLevel = "elevated",
                    stressConfidence = 0.74,
                    stressDisplayable = false,
                    stressShortText = "STR --",
                    stressDisplayState = "stale",
                    stressDisplayBlockers = listOf("stale"),
                    stressAtMs = 10_000L
                )
            ),
            payload = AgentFacePayload(
                headline = "Agent last known",
                message = "Keep executing the latest Drive-backed decision.",
                priority = "normal",
                updatedAtMs = 40_000L,
                expiresAtMs = 50_000L,
                watchFaceLines = listOf(
                    "Agent last known",
                    "Use Drive command",
                    "Do not show ops"
                )
            ),
            nowMs = 100_000L
        )

        assertEquals(AgentExecutionOutcome.RejectStaleAgent, decision.agentExecutionDecision!!.outcome)
        assertEquals("agent_drive", decision.presentation.mode)
        assertEquals(
            listOf("Agent last known", "Use Drive command", "Do not show ops"),
            WatchFaceCenterText.lines(decision.presentation)
        )
        val centerText = WatchFaceCenterText.all(decision.presentation)
        assertFalse(centerText.contains("STR --"))
        assertFalse(centerText.contains("stale", ignoreCase = true))
        assertFalse(centerText.contains("backlog", ignoreCase = true))
        assertFalse(centerText.contains("Health", ignoreCase = true))
    }

    @Test
    fun uploadFailureDoesNotPreemptNormalDriveCopy() {
        val decision = WatchFaceDecisionSelector.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 2,
                uploadFields = StatusUploadFields(
                    uploadsSucceeded = 4,
                    uploadsFailed = 1
                ),
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 101.0,
                    heartRateAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload(
                headline = "Critical briefing",
                message = "This should wait while upload failure is visible.",
                priority = "critical",
                updatedAtMs = 99_000L,
                watchFaceLines = listOf(
                    "Critical briefing",
                    "Review the brief",
                    "Send one update"
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("heart_rate_attention", decision.dynamicCandidate!!.mode)
        assertNull(decision.selectedDynamicFace)
        assertEquals("agent_drive", decision.presentation.mode)
        assertEquals("Critical briefing", decision.presentation.title)
        assertFalse(decision.presentation.detailText.contains("local"))
    }

    @Test
    fun driveAuth401PreemptsDriveCopyAsHighPriorityLocalFailure() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 12,
                uploadFields = StatusUploadFields(
                    uploadsSucceeded = 8,
                    driveStatus = "FAILED",
                    driveLastHttpCode = 401,
                    driveLastErrorKind = "http_401"
                )
            ),
            payload = AgentFacePayload(
                headline = "Repair then reset",
                message = "One calm repair sentence, then stop reopening work.",
                priority = "80",
                updatedAtMs = 99_000L,
                watchFaceLines = listOf(
                    "Repair then reset",
                    "One calm sentence",
                    "Monday exit kit"
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("drive_auth_required", presentation.mode)
        assertEquals("Drive auth", presentation.title)
        assertEquals("AUTH", presentation.shortText)
        assertTrue(presentation.warning)
        assertTrue(presentation.detailText.contains("Relink Drive on watch"))
        assertFalse(presentation.detailText.contains("Repair then reset"))
    }

    @Test
    fun normalDrivePayloadPriorityDecaysBeforeWarning() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(recording = true, pendingChunks = 0),
            payload = AgentFacePayload(
                headline = "Review notes",
                message = "This context is old.",
                priority = "urgent",
                updatedAtMs = 0L,
                watchFaceLines = listOf(
                    "Review notes",
                    "Old planning context",
                    "Confirm before acting"
                )
            ),
            nowMs = DynamicFacePriority.DEFAULT_AGENT_FRESH_FOR_MS + 2 * 60 * 60 * 1000L
        )

        assertEquals("agent_drive", presentation.mode)
        assertEquals(66f, presentation.rangeValue, 0.001f)
        assertFalse(presentation.warning)
    }

    @Test
    fun normalDrivePayloadUsesRootPriorityFreshnessOverrideForRangeAndWarning() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(recording = true, pendingChunks = 0),
            payload = AgentFacePayload(
                headline = "Hourly planning",
                message = "Keep this visible through the planning block.",
                priority = "urgent",
                priorityFreshForMs = 2 * 60 * 60 * 1000L,
                priorityDecayPerHour = 6.0,
                updatedAtMs = 0L,
                watchFaceLines = listOf(
                    "Hourly planning",
                    "Keep visible",
                    "Review the plan"
                )
            ),
            nowMs = 2 * 60 * 60 * 1000L
        )

        assertEquals("agent_drive", presentation.mode)
        assertEquals(90f, presentation.rangeValue, 0.001f)
        assertTrue(presentation.warning)
    }

    @Test
    fun normalModePrefersExplicitDriveWatchfaceLines() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 84
                ),
                heartRateFields = StatusHeartRateFields(
                    passiveHeartRateAvailable = true,
                    heartRateBaselineBpm = 70.0
                )
            ),
            payload = AgentFacePayload(
                headline = "Hidden fallback headline",
                message = "Hidden fallback message.",
                updatedAtMs = 70_000L,
                watchFaceLines = listOf(
                    "Leave in ten",
                    "Rain starts near departure",
                    "Take umbrella",
                    "Next train 07:42"
                ),
                items = listOf(AgentFaceItem("Hidden item", "note"))
            ),
            nowMs = 100_000L
        )

        assertEquals("agent_drive", presentation.mode)
        assertEquals("Leave in ten", presentation.title)
        assertEquals(
            "Rain starts near departure\n" +
                "Take umbrella\n" +
                "Next train 07:42",
            presentation.detailText
        )
        assertEquals(
            listOf("Leave in ten", "Rain starts near departure", "Take umbrella", "Next train 07:42"),
            presentation.visibleLines()
        )
        assertEquals(4, presentation.visibleLines().size)
        assertFalse(presentation.detailText.contains("Hidden"))
        assertFalse(presentation.detailText.contains("HR waiting"))
    }

    @Test
    fun normalModeCapsExplicitDriveWatchfaceLinesAtFour() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 84
                ),
                heartRateFields = StatusHeartRateFields(
                    passiveHeartRateAvailable = true,
                    heartRateBaselineBpm = 70.0
                )
            ),
            payload = AgentFacePayload(
                headline = "Hidden fallback headline",
                message = "Hidden fallback message.",
                watchFaceLines = listOf(
                    "Leave in ten",
                    "Rain starts near departure",
                    "Take umbrella",
                    "Next train 07:42",
                    "Hidden fifth line"
                ),
                items = listOf(AgentFaceItem("Hidden item", "note"))
            ),
            nowMs = 100_000L
        )

        assertEquals("agent_drive", presentation.mode)
        assertEquals(
            listOf("Leave in ten", "Rain starts near departure", "Take umbrella", "Next train 07:42"),
            presentation.visibleLines()
        )
        assertEquals(4, presentation.visibleLines().size)
        assertFalse(presentation.visibleLines().contains("Hidden fifth line"))
        assertFalse(presentation.detailText.contains("Hidden fallback"))
    }

    @Test
    fun shortDrivePayloadWithoutThreeContentLinesFallsBackToHealthSummary() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 84
                ),
                heartRateFields = StatusHeartRateFields(
                    passiveHeartRateAvailable = true,
                    heartRateBaselineBpm = 70.0
                )
            ),
            payload = AgentFacePayload(
                headline = "Focus",
                message = "One thing.",
                mode = "commute",
                updatedAtMs = 70_000L
            ),
            nowMs = 100_000L
        )

        assertEquals("watchface_vitals_waiting", presentation.mode)
        assertTrue(presentation.detailText.contains("HR waiting base 70"))
        assertTrue(presentation.detailText.contains("BAT 84%"))
        assertFalse(presentation.detailText.contains("Updated just now"))
        assertFalse(presentation.detailText.contains("Commute"))
    }

    @Test
    fun healthSummaryUsesFreshAcceptedHeartRateDespiteWaitingAvailabilityDiagnostic() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 84
                ),
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = false,
                    heartRateBpm = 88.0,
                    heartRateAtMs = 99_000L,
                    heartRateSource = "health_services_measure",
                    heartRateAvailabilitySource = "sensor_type_heart_rate",
                    heartRateAvailabilityReason = "waiting for heart-rate samples"
                )
            ),
            payload = AgentFacePayload.EMPTY,
            nowMs = 100_000L
        )

        assertEquals("watchface_health", presentation.mode)
        assertEquals("HR 88", presentation.shortText)
        assertTrue(presentation.detailText.contains("HR 88"))
        assertFalse(presentation.detailText.contains("Sensor HR waiting"))
    }

    @Test
    fun normalHealthCenterKeepsBatteryVisibleWithFreshVitals() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 84
                ),
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 88.0,
                    heartRateAtMs = 99_000L,
                    heartRateSource = "health_services_measure"
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 42.0,
                    hrvAtMs = 98_000L,
                    hrvQuality = 0.92
                )
            ),
            payload = AgentFacePayload.EMPTY,
            nowMs = 100_000L
        )

        assertEquals("watchface_health", presentation.mode)
        assertEquals(
            listOf(
                "Vitals live",
                "HR 88 | BAT 84%",
                "HRV 42 q92%"
            ),
            WatchFaceCenterText.lines(presentation)
        )
        assertFalse(WatchFaceCenterText.lines(presentation).contains("STR --"))
    }

    @Test
    fun normalHealthCenterDoesNotShowRejectedSampleQualityVitalsAsAccepted() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 84
                ),
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 88.0,
                    heartRateAtMs = 99_000L,
                    heartRateSource = "health_services_measure",
                    heartRateSampleQuality = "low_accuracy"
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 42.0,
                    hrvAtMs = 98_000L,
                    hrvSampleQuality = "low_quality",
                    hrvQuality = 0.92
                )
            ),
            payload = AgentFacePayload.EMPTY,
            nowMs = 100_000L
        )

        val lines = WatchFaceCenterText.lines(presentation)
        assertEquals("watchface_vitals_waiting", presentation.mode)
        assertTrue(lines.contains("HR low accuracy | BAT 84%"))
        assertTrue(lines.contains("HRV low quality q92%"))
        assertFalse(lines.any { it.contains("HR 88") })
        assertFalse(lines.any { it == "HRV 42 q92%" })
    }

    @Test
    fun normalHealthCenterShowsRecentHeartRateRiseWithoutMatureBaseline() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 84
                ),
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 99.0,
                    heartRateAtMs = 99_000L,
                    heartRateSource = "health_services_measure",
                    heartRateAvg5mBpm = 86.0,
                    heartRateSamples5m = 5
                )
            ),
            payload = AgentFacePayload.EMPTY,
            nowMs = 100_000L
        )

        assertEquals("watchface_health", presentation.mode)
        assertTrue(WatchFaceCenterText.lines(presentation).contains("HR 99 +13 vs 5m | BAT 84%"))
    }

    @Test
    fun normalHealthCenterShowsAuditOnlyRecentHrvDropWithoutMatureBaseline() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 84
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 72.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.90,
                    hrvAvg5mMs = 100.0,
                    hrvSamples5m = 5
                )
            ),
            payload = AgentFacePayload.EMPTY,
            nowMs = 100_000L
        )

        assertEquals("watchface_health", presentation.mode)
        assertTrue(WatchFaceCenterText.lines(presentation).contains("HRV 72 -28% vs 5m q90%"))
    }

    @Test
    fun fallbackHealthCenterNormalizesHealthServicesExerciseTypeLabels() {
        val presentation = WatchFaceStatusPresentation.selectForExecutorCandidate(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 84
                ),
                heartRateFields = StatusHeartRateFields(
                    passiveHeartRateAvailable = true,
                    heartRateBaselineBpm = 70.0
                ),
                movementFields = StatusMovementFields(
                    exerciseType = "EXERCISE_TYPE_BIKING",
                    activityAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload.EMPTY,
            nowMs = 100_000L,
            dynamicCandidate = null
        )

        assertEquals("watchface_vitals_waiting", presentation.mode)
        assertTrue(presentation.detailText.contains("Biking"))
        assertFalse(presentation.detailText.contains("Exercise Type Biking"))
    }

    @Test
    fun bikingTakeoverShowsHeartRateZoneOnCenterWhenHrIsFresh() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 118.0,
                    heartRateAtMs = 99_000L,
                    heartRateSource = "health_services_measure"
                ),
                movementFields = StatusMovementFields(
                    exerciseType = "EXERCISE_TYPE_BIKING",
                    activityAtMs = 98_000L
                ),
                stressFields = StatusStressFields(
                    stressScore = 88,
                    stressLevel = "high",
                    stressConfidence = 0.90,
                    stressDisplayable = true,
                    stressAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload(
                headline = "Rain soon",
                message = "Take umbrella before the commute.",
                mode = "weather",
                priority = "high"
            ),
            nowMs = 100_000L
        )

        assertEquals("biking_hr", presentation.mode)
        assertEquals("Z1 118", presentation.title)
        assertEquals("Move up to Z2\nTarget Z2 120-140", presentation.detailText)
        assertEquals(
            listOf("Z1 118", "Move up to Z2", "Target Z2 120-140"),
            WatchFaceCenterText.lines(presentation)
        )
        assertEquals(
            listOf("Biking", "HR 118", "Zone 1", "Target Z2 120-140", "Move up to Z2"),
            presentation.evidence
        )
    }

    @Test
    fun bikingActivityStateWithoutExerciseTypeStillShowsHeartRateZone() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 118.0,
                    heartRateAtMs = 99_000L,
                    heartRateSource = "health_services_measure"
                ),
                movementFields = StatusMovementFields(
                    activityState = "USER_ACTIVITY_BIKING",
                    activityAtMs = 98_000L
                ),
                stressFields = StatusStressFields(
                    stressScore = 88,
                    stressLevel = "high",
                    stressConfidence = 0.90,
                    stressDisplayable = true,
                    stressAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload(
                headline = "Rain soon",
                message = "Take umbrella before the commute.",
                mode = "weather",
                priority = "high",
                watchFaceLines = listOf("Rain soon", "Take umbrella", "Leave in ten")
            ),
            nowMs = 100_000L
        )

        assertEquals("biking_hr", presentation.mode)
        assertEquals("Z1 118", presentation.title)
        assertEquals("Move up to Z2\nTarget Z2 120-140", presentation.detailText)
        assertEquals(
            listOf("Z1 118", "Move up to Z2", "Target Z2 120-140"),
            WatchFaceCenterText.lines(presentation)
        )
        assertEquals(
            listOf("Biking", "HR 118", "Zone 1", "Target Z2 120-140", "Move up to Z2"),
            presentation.evidence
        )
    }

    @Test
    fun runningExerciseShowsExerciseHeartRateInsteadOfStress() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 132.0,
                    heartRateAtMs = 99_000L,
                    heartRateSource = "health_services_measure"
                ),
                movementFields = StatusMovementFields(
                    exerciseType = "EXERCISE_TYPE_RUNNING",
                    activityAtMs = 98_000L
                ),
                stressFields = StatusStressFields(
                    stressScore = 91,
                    stressLevel = "high",
                    stressConfidence = 0.92,
                    stressDisplayable = true,
                    stressAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload.EMPTY,
            nowMs = 100_000L
        )

        assertEquals("exercise_hr", presentation.mode)
        assertEquals("HR 132", presentation.title)
        assertEquals("Running\nHR 132", presentation.detailText)
        assertEquals(listOf("HR 132", "Running"), WatchFaceCenterText.lines(presentation))
        assertEquals(listOf("Running", "HR 132"), presentation.evidence)
        assertFalse(presentation.warning)
    }

    @Test
    fun bikingTakeoverShowsHeartRateDiagnosticWhenHrIsMissing() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailabilitySource = "sensor_type_heart_rate",
                    heartRateAvailabilityReason = "waiting for heart-rate samples",
                    heartRateAvailabilityAtMs = 99_000L
                ),
                movementFields = StatusMovementFields(
                    exerciseType = "MOUNTAIN_BIKING",
                    activityAtMs = 98_000L
                )
            ),
            payload = AgentFacePayload.EMPTY,
            nowMs = 100_000L
        )

        assertEquals("biking_hr", presentation.mode)
        assertEquals("Z2 --", presentation.title)
        assertEquals("Target Z2 120-140\nSensor HR waiting", presentation.detailText)
        assertEquals(
            listOf("Z2 --", "Target Z2 120-140", "Sensor HR waiting"),
            WatchFaceCenterText.lines(presentation)
        )
        assertFalse(WatchFaceCenterText.lines(presentation).contains("Mountain Biking"))
    }

    @Test
    fun highBatteryDrainStaysNormalVitalsFallback() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 56,
                    batteryCharging = false,
                    batteryDrainPercentPerHour = 16.0
                )
            ),
            payload = AgentFacePayload.EMPTY,
            nowMs = 100_000L
        )

        assertEquals("watchface_vitals_waiting", presentation.mode)
        assertTrue(WatchFaceCenterText.lines(presentation).contains("HR unavailable | BAT 56%"))
        assertFalse(WatchFaceCenterText.lines(presentation).any { it.contains("Drain") })
        assertEquals(25f, presentation.rangeValue, 0.001f)
        assertFalse(presentation.warning)
    }

    @Test
    fun highBatteryDrainDoesNotCreateDynamicCandidateAgainstDriveCenter() {
        val decision = WatchFaceDecisionSelector.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 56,
                    batteryCharging = false,
                    batteryDrainPercentPerHour = 16.0
                )
            ),
            payload = AgentFacePayload(
                headline = "Drive line",
                message = "Focus line and admin line.",
                watchFaceLines = listOf("Drive line", "Focus line", "Admin line")
            ),
            nowMs = 100_000L
        )

        assertNull(decision.dynamicCandidate)
        assertNull(decision.selectedDynamicFace)
        assertEquals("agent_drive", decision.presentation.mode)
        assertEquals(listOf("Drive line", "Focus line", "Admin line"), WatchFaceCenterText.lines(decision.presentation))
    }

    @Test
    fun lowBatteryDoesNotTakeOverTheWatchFaceCenter() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 12,
                    batteryCharging = false,
                    batteryDrainPercentPerHour = 19.0
                )
            ),
            payload = AgentFacePayload.EMPTY,
            nowMs = 100_000L
        )

        assertEquals("watchface_vitals_waiting", presentation.mode)
        assertFalse(presentation.warning)
        assertFalse(WatchFaceCenterText.lines(presentation).any { it.contains("Drain") })
        assertFalse(presentation.evidence.any { it.contains("Drain") })
        assertFalse(WatchFaceCenterText.lines(presentation).contains("Charge soon"))
    }

    @Test
    fun ordinaryMovementSuppressesStressWithoutShowingLowBatteryCopy() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 9,
                    batteryCharging = false,
                    batteryDrainPercentPerHour = 18.0
                ),
                movementFields = StatusMovementFields(
                    movementActive = true,
                    movementAtMs = 98_000L,
                    stepsPerMin = 38.0,
                    stepsPerMinAtMs = 98_000L
                ),
                stressFields = StatusStressFields(
                    stressScore = 84,
                    stressLevel = "high",
                    stressConfidence = 0.86,
                    stressDisplayable = true,
                    stressAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload.EMPTY,
            nowMs = 100_000L
        )

        assertEquals("watchface_vitals_waiting", presentation.mode)
        assertFalse(presentation.warning)
        assertFalse(WatchFaceCenterText.lines(presentation).contains("Charge soon"))
    }

    @Test
    fun summaryOnlyMovementDoesNotShowMoveLineInNormalFallback() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                movementFields = StatusMovementFields(
                    movementActive = true,
                    movementAtMs = 98_000L
                )
            ),
            payload = AgentFacePayload.EMPTY,
            nowMs = 100_000L
        )

        assertFalse(presentation.detailText.contains("Moving"))
        assertFalse(presentation.detailText.contains("MOVE"))
        assertFalse(WatchFaceCenterText.lines(presentation).any { it == "Moving" || it == "MOVE" || it == "Active" })
    }

    @Test
    fun genericActiveMovementDoesNotShowMoveLineWithoutRates() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                movementFields = StatusMovementFields(
                    activityState = "USER_ACTIVITY_ACTIVE",
                    activityAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload.EMPTY,
            nowMs = 100_000L
        )

        assertFalse(presentation.detailText.contains("Moving"))
        assertFalse(presentation.detailText.contains("MOVE"))
        assertFalse(WatchFaceCenterText.lines(presentation).any { it == "Moving" || it == "MOVE" || it == "Active" })
    }

    @Test
    fun walkingMovementShowsSpecificWalkingLineInNormalFallback() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                movementFields = StatusMovementFields(
                    stepsPerMin = 72.0,
                    stepsPerMinAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload.EMPTY,
            nowMs = 100_000L
        )

        assertTrue(WatchFaceCenterText.lines(presentation).contains("Walking"))
        assertFalse(presentation.detailText.contains("Moving"))
        assertFalse(presentation.detailText.contains("MOVE"))
    }

    @Test
    fun parsedNewlineWatchfaceLinesCreateDriveSurface() {
        val payload = AgentFacePayload.fromJson(
            """
            {
              "mode": "commute",
              "updated_at_ms": 70000,
              "watchface_lines": "Leave in ten\nRain near departure\nTake umbrella\nNext train 07:42"
            }
            """.trimIndent()
        )
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    passiveHeartRateAvailable = true,
                    heartRateBaselineBpm = 70.0
                )
            ),
            payload = payload,
            nowMs = 100_000L
        )

        assertEquals("agent_drive", presentation.mode)
        assertEquals("Leave in ten", presentation.title)
        assertEquals(
            listOf("Leave in ten", "Rain near departure", "Take umbrella", "Next train 07:42"),
            presentation.visibleLines()
        )
        assertEquals(4, presentation.visibleLines().size)
        assertFalse(presentation.detailText.contains("Waiting for Agent"))
        assertFalse(presentation.detailText.contains("HR waiting"))
    }

    @Test
    fun longDriveWatchfaceStringWrapsIntoFourDriveLines() {
        val payload = AgentFacePayload.fromJson(
            """
            {
              "mode": "commute",
              "updated_at_ms": 70000,
              "watchface": "Leave in ten because rain starts near departure and the train boards at zero seven forty two take umbrella before stepping outside"
            }
            """.trimIndent()
        )
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    passiveHeartRateAvailable = true,
                    heartRateBaselineBpm = 70.0
                )
            ),
            payload = payload,
            nowMs = 100_000L
        )

        assertEquals("agent_drive", presentation.mode)
        assertEquals(
            listOf(
                "Leave in ten because rain starts",
                "near departure and the train",
                "boards at zero seven forty two",
                "take umbrella before stepping"
            ),
            presentation.visibleLines()
        )
        assertEquals(4, presentation.visibleLines().size)
        assertFalse(presentation.detailText.contains("HR waiting"))
    }

    @Test
    fun nestedDriveWatchfaceLinesCreateDriveSurface() {
        val payload = AgentFacePayload.fromJson(
            """
            {
              "mode": "commute",
              "updated_at_ms": 70000,
              "watchface": {
                "lines": [
                  "Leave in ten",
                  "Rain near departure",
                  "Take umbrella",
                  "Next train 07:42"
                ]
              }
            }
            """.trimIndent()
        )
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    passiveHeartRateAvailable = true,
                    heartRateBaselineBpm = 70.0
                )
            ),
            payload = payload,
            nowMs = 100_000L
        )

        assertEquals("agent_drive", presentation.mode)
        assertEquals(
            listOf("Leave in ten", "Rain near departure", "Take umbrella", "Next train 07:42"),
            presentation.visibleLines()
        )
        assertFalse(presentation.detailText.contains("HR waiting"))
    }

    @Test
    fun agentDynamicContextUsesThreeDistinctDriveVisibleLines() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(recording = true, pendingChunks = 0),
            payload = AgentFacePayload(
                headline = "Call Alex",
                message = "Before the commute.",
                watchFaceLines = listOf(
                    "Confirm meeting",
                    "Take umbrella"
                ),
                dynamicContext = AgentFaceDynamicContext(mode = "attention")
            ),
            nowMs = 100_000L
        )

        assertEquals("agent_attention", presentation.mode)
        assertEquals(
            listOf("Call Alex", "Before the commute.", "Confirm meeting", "Take umbrella"),
            presentation.visibleLines()
        )
        assertEquals(1, presentation.visibleLines().count { it == "Call Alex" })
    }

    @Test
    fun agentDynamicContextPrefersNestedWatchfaceLinesForExactCenterCopy() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(recording = true, pendingChunks = 0),
            payload = AgentFacePayload(
                headline = "",
                message = "",
                mode = "weather",
                priority = "high",
                dynamicContext = AgentFaceDynamicContext(
                    mode = "weather",
                    largeText = "RAIN",
                    watchFaceLines = listOf(
                        "RAIN",
                        "Rain by commute",
                        "Take umbrella",
                        "Leave by 07:40"
                    ),
                    evidence = listOf("Hidden evidence fallback")
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("agent_weather", presentation.mode)
        assertEquals("RAIN", presentation.title)
        assertEquals(
            listOf("RAIN", "Rain by commute", "Take umbrella", "Leave by 07:40"),
            presentation.visibleLines()
        )
        assertFalse(presentation.visibleLines().any { it.contains("Hidden") })
    }

    @Test
    fun partialExplicitDriveLinesCanUseOtherDriveContentToReachMinimum() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    passiveHeartRateAvailable = true,
                    heartRateBaselineBpm = 70.0
                )
            ),
            payload = AgentFacePayload(
                headline = "Work stack",
                message = "Open the draft first.",
                watchFaceLines = listOf("Leave in ten", "Take umbrella"),
                items = listOf(AgentFaceItem("Next review 07:42", "calendar"))
            ),
            nowMs = 100_000L
        )

        assertEquals("agent_drive", presentation.mode)
        assertEquals("Leave in ten", presentation.title)
        assertEquals(
            listOf("Leave in ten", "Take umbrella", "Work stack", "Open the draft first."),
            presentation.visibleLines()
        )
        assertEquals(4, presentation.visibleLines().size)
        assertFalse(presentation.detailText.contains("Updated"))
    }

    @Test
    fun driveStringItemsCanFillNormalCenterMinimum() {
        val payload = AgentFacePayload.fromJson(
            """
            {
              "headline": "Leave in ten",
              "items": [
                "Open draft",
                "Send update"
              ]
            }
            """.trimIndent()
        )
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    passiveHeartRateAvailable = true,
                    heartRateBaselineBpm = 70.0
                )
            ),
            payload = payload,
            nowMs = 100_000L
        )

        assertEquals("agent_drive", presentation.mode)
        assertEquals(
            listOf("Leave in ten", "Open draft", "Send update"),
            presentation.visibleLines()
        )
        assertEquals("Open draft\nSend update", presentation.detailText)
        assertFalse(presentation.detailText.contains("HR waiting"))
    }

    @Test
    fun visibleDriveCenterUsesThreeDriveLinesWithoutMetadata() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(recording = true, pendingChunks = 0),
            payload = AgentFacePayload(
                headline = "Hidden fallback",
                message = "Hidden fallback message.",
                mode = "mindful",
                updatedAtMs = 70_000L,
                watchFaceLines = listOf(
                    "Rain near commute",
                    "Take umbrella",
                    "Leave by 07:40"
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("agent_drive", presentation.mode)
        assertEquals(
            listOf("Rain near commute", "Take umbrella", "Leave by 07:40"),
            presentation.visibleLines()
        )
        assertEquals(3, presentation.visibleLines().size)
        assertFalse(presentation.visibleLines().any { it.contains("weather", ignoreCase = true) })
        assertFalse(presentation.visibleLines().any { it.contains("ago", ignoreCase = true) })
    }

    @Test
    fun caseOnlyDuplicateDriveLinesDoNotSatisfyNormalCenterMinimum() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 84
                ),
                heartRateFields = StatusHeartRateFields(
                    passiveHeartRateAvailable = true,
                    heartRateBaselineBpm = 70.0
                )
            ),
            payload = AgentFacePayload(
                headline = "",
                message = "",
                watchFaceLines = listOf(
                    "Rain near commute",
                    "rain near commute",
                    "Take umbrella"
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("watchface_vitals_waiting", presentation.mode)
        assertTrue(presentation.detailText.contains("HR waiting base 70"))
        assertFalse(presentation.visibleLines().any { it == "rain near commute" })
    }

    @Test
    fun caseOnlyDuplicateDriveLinesCollapseBeforeDerivedDriveContentFillsCenter() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(recording = true, pendingChunks = 0),
            payload = AgentFacePayload(
                headline = "Work stack",
                message = "Open the draft first.",
                watchFaceLines = listOf(
                    "Leave in ten",
                    "leave in ten",
                    "Take umbrella"
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("agent_drive", presentation.mode)
        assertEquals(
            listOf("Leave in ten", "Take umbrella", "Work stack", "Open the draft first."),
            presentation.visibleLines()
        )
    }

    @Test
    fun localPlaceholderPayloadDoesNotOccupyWatchfaceCenter() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    passiveHeartRateAvailable = true,
                    heartRateBaselineBpm = 70.0
                )
            ),
            payload = AgentFacePayload.EMPTY,
            nowMs = 100_000L
        )

        assertEquals("watchface_vitals_waiting", presentation.mode)
        assertFalse(presentation.detailText.contains("Waiting for Agent"))
        assertTrue(presentation.detailText.contains("HR waiting base 70"))
    }

    @Test
    fun normalHealthSummaryUsesPassiveHeartRateAvailabilityDiagnostic() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 84
                ),
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = false,
                    passiveHeartRateAvailable = false,
                    heartRateAvailabilitySource = "health_services_measure",
                    heartRateAvailabilityReason = "sample accepted",
                    heartRateAvailabilityAtMs = 99_000L
                ),
                healthCapabilityFields = StatusHealthCapabilityFields(
                    passiveHeartRateAvailabilitySource = "health_services_passive",
                    passiveHeartRateAvailabilityReason = "UNAVAILABLE_DEVICE_OFF_BODY",
                    passiveHeartRateAvailabilityAtMs = 99_500L
                )
            ),
            payload = AgentFacePayload.EMPTY,
            nowMs = 100_000L
        )

        assertEquals("watchface_vitals_waiting", presentation.mode)
        assertTrue(presentation.detailText.contains("HR off wrist"))
        assertTrue(presentation.detailText.contains("BAT 84%"))
        assertFalse(presentation.detailText.contains("HR unavailable"))
    }

    @Test
    fun localNonDriveWatchfaceLinesDoNotOccupyNormalCenter() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    passiveHeartRateAvailable = true,
                    heartRateBaselineBpm = 70.0
                )
            ),
            payload = AgentFacePayload(
                headline = "Local debug",
                message = "This was not synced from Drive.",
                watchFaceLines = listOf(
                    "Local line one",
                    "Local line two",
                    "Local line three",
                    "Local line four"
                ),
                driveBacked = false
            ),
            nowMs = 100_000L
        )

        assertEquals("watchface_vitals_waiting", presentation.mode)
        assertTrue(presentation.detailText.contains("HR waiting base 70"))
        assertFalse(presentation.visibleLines().any { it.contains("Local line") })
        assertFalse(presentation.detailText.contains("Local debug"))
    }

    @Test
    fun localNonDriveDynamicContextDoesNotOccupyWatchfaceCenter() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    passiveHeartRateAvailable = true,
                    heartRateBaselineBpm = 70.0
                )
            ),
            payload = AgentFacePayload(
                headline = "Local commute",
                message = "This was not synced from Drive.",
                watchFaceLines = listOf(
                    "Leave in ten",
                    "Take umbrella",
                    "Next train 07:42"
                ),
                dynamicContext = AgentFaceDynamicContext(mode = "commute"),
                driveBacked = false
            ),
            nowMs = 100_000L
        )

        assertEquals("watchface_vitals_waiting", presentation.mode)
        assertTrue(presentation.detailText.contains("HR waiting base 70"))
        assertFalse(presentation.visibleLines().any { it.contains("Leave in ten") })
        assertFalse(presentation.visibleLines().any { it.contains("Local commute") })
    }

    @Test
    fun driveCenterFormatterUsesThreeOrFourDriveLinesOnly() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(recording = true, pendingChunks = 0),
            payload = AgentFacePayload(
                headline = "Hidden fallback",
                message = "Hidden fallback message.",
                watchFaceLines = listOf(
                    "Leave in ten",
                    "Rain near departure",
                    "Take umbrella",
                    "Next train 07:42"
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("agent_drive", presentation.mode)
        assertEquals(
            listOf("Leave in ten", "Rain near departure", "Take umbrella", "Next train 07:42"),
            WatchFaceCenterText.lines(presentation)
        )
        assertEquals("Leave in ten", WatchFaceCenterText.title(presentation))
        assertEquals("Rain near departure\nTake umbrella\nNext train 07:42", WatchFaceCenterText.body(presentation))
        assertFalse(WatchFaceCenterText.all(presentation).contains("Hidden fallback"))
    }

    @Test
    fun oversizedDriveLinesAreWrappedBeforeCenterRendering() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(recording = true, pendingChunks = 0),
            payload = AgentFacePayload(
                headline = "Hidden fallback",
                message = "This raw payload bypassed the helper.",
                watchFaceLines = listOf(
                    "Rain arrives around commute departure with heavy showers take umbrella before leaving"
                )
            ),
            nowMs = 100_000L
        )

        val lines = WatchFaceCenterText.lines(presentation)
        assertEquals("agent_drive", presentation.mode)
        assertTrue(lines.size in AgentFaceVisibleLines.MIN_LINES..AgentFaceVisibleLines.MAX_LINES)
        assertTrue(lines.all { it.length <= AgentFaceVisibleLines.MAX_LINE_CHARS })
        assertFalse(WatchFaceCenterText.all(presentation).contains("Hidden fallback"))
    }

    @Test
    fun oversizedDynamicLinesAreEllipsizedBeforeCenterRendering() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(recording = true, pendingChunks = 0),
            payload = AgentFacePayload(
                headline = "",
                message = "",
                dynamicContext = AgentFaceDynamicContext(
                    mode = "weather",
                    largeText = "RAIN",
                    priority = 100,
                    watchFaceLines = listOf(
                        "RAIN",
                        "Heavy rain will arrive during your exact commute window",
                        "Take the compact umbrella before you walk out the door",
                        "Use the covered station entrance near platform two"
                    )
                )
            ),
            nowMs = 100_000L
        )

        val lines = WatchFaceCenterText.lines(presentation)
        assertEquals("agent_weather", presentation.mode)
        assertEquals(AgentFaceVisibleLines.MAX_LINES, lines.size)
        assertTrue(lines.all { it.length <= AgentFaceVisibleLines.MAX_LINE_CHARS })
        assertEquals("RAIN", lines.first())
    }

    @Test
    fun wffComplicationTextUsesFullDriveLineBlock() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(recording = true, pendingChunks = 0),
            payload = AgentFacePayload(
                headline = "Hidden fallback",
                message = "Hidden fallback message.",
                watchFaceLines = listOf(
                    "Leave in ten",
                    "Rain near departure",
                    "Take umbrella",
                    "Next train 07:42"
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("agent_drive", presentation.mode)
        assertEquals(
            "Leave in ten\nRain near departure\nTake umbrella\nNext train 07:42",
            WatchFaceCenterText.complicationText(presentation)
        )
        assertEquals(4, WatchFaceCenterText.complicationText(presentation).lines().size)
        assertFalse(WatchFaceCenterText.complicationText(presentation).contains("Hidden fallback"))
    }

    @Test
    fun blankDrivePayloadFallsBackToHealthSummary() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 84
                ),
                heartRateFields = StatusHeartRateFields(
                    passiveHeartRateAvailable = true,
                    heartRateBaselineBpm = 70.0
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertEquals("watchface_vitals_waiting", presentation.mode)
        assertEquals("Vitals waiting", presentation.title)
        assertTrue(presentation.detailText.contains("HR waiting base 70"))
        assertTrue(presentation.detailText.contains("BAT 84%"))
    }

    @Test
    fun micSilencedWarningOverridesNormalDrivePayload() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                micFields = StatusMicFields(
                    micSilencedBySystem = true
                )
            ),
            payload = AgentFacePayload(
                headline = "Start with home",
                message = "This should wait until the microphone is active again."
            ),
            nowMs = 100_000L
        )

        assertEquals("mic_rearm_required", presentation.mode)
        assertEquals("Mic muted", presentation.title)
        assertTrue(presentation.warning)
        assertTrue(presentation.detailText.contains("Foreground re-arm needed"))
        assertFalse(presentation.detailText.contains("Tap ClawHark"))
        assertEquals(
            listOf(
                "Mic muted",
                "Foreground re-arm needed",
                "Android blocked background mic",
                "Recorder stays enabled"
            ),
            presentation.visibleLines()
        )
        assertFalse(presentation.detailText.contains("This should wait"))
    }

    @Test
    fun micSilencedWarningOverridesUrgentHealthTakeover() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                micFields = StatusMicFields(
                    micSilencedBySystem = true
                ),
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 124.0,
                    heartRateAtMs = 99_000L
                ),
                stressFields = StatusStressFields(
                    stressScore = 88,
                    stressLevel = "high",
                    stressConfidence = 0.90,
                    stressDisplayable = true,
                    stressShortText = "STR 88!",
                    stressAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertEquals("mic_rearm_required", presentation.mode)
        assertEquals("Mic muted", presentation.title)
        assertFalse(presentation.detailText.contains("HR 124"))
        assertFalse(presentation.detailText.contains("STR 88"))
    }

    @Test
    fun audioReadRestartWarningOverridesNormalDrivePayload() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = false,
                pendingChunks = 0,
                uploadFields = StatusUploadFields(
                    lastUnexpected = "Mic read failed; restarting recorder"
                ),
                micFields = StatusMicFields(
                    audioReadRestartInFlight = true
                )
            ),
            payload = AgentFacePayload(
                headline = "Start with home",
                message = "This should wait until hardware capture is active.",
                watchFaceLines = listOf(
                    "Start with home",
                    "Open the draft",
                    "Take umbrella",
                    "Next train 07:42"
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("mic_restarting", presentation.mode)
        assertEquals("Mic restarting", presentation.title)
        assertTrue(presentation.warning)
        assertTrue(presentation.detailText.contains("Rebuilding hardware recorder"))
        assertFalse(presentation.detailText.contains("Open the draft"))
    }

    @Test
    fun micInactiveWarningOverridesNormalDrivePayloadWhenServiceFlagIsStale() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = false,
                recorderEnabled = true,
                pendingChunks = 0,
                uploadFields = StatusUploadFields(
                    lastUnexpected = "Mic session missing; restarting recorder"
                ),
                micFields = StatusMicFields(
                    recorderServiceRecording = true,
                    audioRecordActive = true,
                    micHardwareActive = false,
                    micSessionPresent = false,
                    micSessionActive = false,
                    micSessionObservable = true
                )
            ),
            payload = AgentFacePayload(
                headline = "Start with home",
                message = "This should wait until the microphone is active again.",
                watchFaceLines = listOf("Open the draft", "Take umbrella", "Next train 07:42")
            ),
            nowMs = 100_000L
        )

        assertEquals("mic_inactive", presentation.mode)
        assertEquals("Mic inactive", presentation.title)
        assertEquals("MIC?", presentation.shortText)
        assertTrue(presentation.warning)
        assertTrue(presentation.detailText.contains("Hardware mic not active"))
        assertFalse(presentation.detailText.contains("Open the draft"))
    }

    @Test
    fun micSilencedWarningUsesRecorderAttemptEvenWhenHardwareRecordingIsFalse() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = false,
                recorderEnabled = true,
                pendingChunks = 0,
                uploadFields = StatusUploadFields(
                    lastUnexpected = "Mic stream silent; foreground re-arm needed"
                ),
                micFields = StatusMicFields(
                    recorderServiceRecording = true,
                    audioRecordActive = true,
                    micHardwareActive = false,
                    micSessionPresent = true,
                    micSessionActive = false,
                    micSessionObservable = true,
                    micSilencedBySystem = true
                )
            ),
            payload = AgentFacePayload(
                headline = "Start with home",
                message = "This should wait until the microphone is re-armed.",
                watchFaceLines = listOf("Open the draft", "Take umbrella", "Next train 07:42")
            ),
            nowMs = 100_000L
        )

        assertEquals("mic_rearm_required", presentation.mode)
        assertEquals("Mic muted", presentation.title)
        assertEquals("MIC", presentation.shortText)
        assertTrue(presentation.warning)
        assertTrue(presentation.detailText.contains("Foreground re-arm needed"))
        assertFalse(presentation.detailText.contains("Hardware mic not active"))
        assertFalse(presentation.detailText.contains("Open the draft"))
    }

    @Test
    fun recorderDisabledWarningOverridesNormalDrivePayload() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = false,
                pendingChunks = 0,
                recorderEnabled = false
            ),
            payload = AgentFacePayload(
                headline = "Start with home",
                message = "Drive content should wait while capture is disabled.",
                watchFaceLines = listOf(
                    "Start with home",
                    "Open the draft",
                    "Take umbrella",
                    "Next train 07:42"
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("recorder_disabled", presentation.mode)
        assertEquals("Recorder off", presentation.title)
        assertEquals("OFF", presentation.shortText)
        assertTrue(presentation.warning)
        assertEquals(
            listOf(
                "Recorder off",
                "Enable recorder in app",
                "Watchface resumes capture",
                "Drive audit marks disabled"
            ),
            presentation.visibleLines()
        )
        assertFalse(presentation.detailText.contains("Open the draft"))
    }

    @Test
    fun recorderDisabledWarningOverridesUrgentHealthTakeover() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = false,
                pendingChunks = 0,
                recorderEnabled = false,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 124.0,
                    heartRateAtMs = 99_000L
                ),
                stressFields = StatusStressFields(
                    stressScore = 88,
                    stressLevel = "high",
                    stressConfidence = 0.90,
                    stressDisplayable = true,
                    stressShortText = "STR 88!",
                    stressAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertEquals("recorder_disabled", presentation.mode)
        assertEquals("Recorder off", presentation.title)
        assertFalse(presentation.detailText.contains("HR 124"))
        assertFalse(presentation.detailText.contains("STR 88"))
    }

    @Test
    fun recorderDisabledWarningOverridesStaleSilencedMicAttempt() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = false,
                pendingChunks = 0,
                recorderEnabled = false,
                uploadFields = StatusUploadFields(
                    lastUnexpected = "Mic stream silent; foreground re-arm needed"
                ),
                micFields = StatusMicFields(
                    recorderServiceRecording = true,
                    audioRecordActive = true,
                    micSessionPresent = true,
                    micSilencedBySystem = true
                )
            ),
            payload = AgentFacePayload(
                headline = "Start with home",
                message = "Drive content should wait while capture is disabled.",
                watchFaceLines = listOf("Open the draft", "Take umbrella", "Next train 07:42")
            ),
            nowMs = 100_000L
        )

        assertEquals("recorder_disabled", presentation.mode)
        assertEquals("Recorder off", presentation.title)
        assertEquals("OFF", presentation.shortText)
        assertFalse(presentation.detailText.contains("Foreground re-arm needed"))
        assertFalse(presentation.detailText.contains("Open the draft"))
    }

    @Test
    fun micPermissionWarningOverridesGenericRecorderStoppedState() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = false,
                recorderEnabled = true,
                pendingChunks = 0,
                uploadFields = StatusUploadFields(
                    lastUnexpected = "Mic permission missing"
                )
            ),
            payload = AgentFacePayload(
                headline = "Start with home",
                message = "Drive content should wait while capture cannot access the microphone.",
                watchFaceLines = listOf("Open the draft", "Take umbrella", "Next train 07:42")
            ),
            nowMs = 100_000L
        )

        assertEquals("mic_permission_missing", presentation.mode)
        assertEquals("Mic permission", presentation.title)
        assertEquals("MIC", presentation.shortText)
        assertTrue(presentation.warning)
        assertEquals(
            listOf(
                "Mic permission",
                "Grant microphone in app",
                "Capture is paused",
                "Recorder setting stays enabled"
            ),
            presentation.visibleLines()
        )
        assertFalse(presentation.detailText.contains("Watchface is re-arming"))
        assertFalse(presentation.detailText.contains("Open the draft"))
    }

    @Test
    fun swappingShowsNotRecordingOverOtherFaceContent() {
        val cases = mapOf(
            "charging" to "Paused on the charger",
            "off_wrist" to "Paused off wrist",
            "checking_wrist" to "Checking wrist detection",
            "asleep" to "Paused while asleep"
        )
        for ((reason, detail) in cases) {
            val status = ClawHarkStatus(recording = false, pendingChunks = 0, capturePauseReason = reason)
            val presentation = WatchFaceStatusPresentation.select(
                status,
                AgentFacePayload(headline = "Agent message", message = "Keep visible", watchFaceLines = listOf("One", "Two", "Three")),
                nowMs = 100_000L
            )
            assertEquals("capture_paused", presentation.mode)
            assertEquals("NOT RECORDING", WatchFaceCenterText.title(presentation))
            assertTrue(WatchFaceCenterText.body(presentation).contains(detail))
        }
    }

    @Test
    fun recorderStoppedWarningOverridesNormalDrivePayload() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = false,
                recorderEnabled = true,
                pendingChunks = 0
            ),
            payload = AgentFacePayload(
                headline = "Start with home",
                message = "Drive content should wait while capture is stopped.",
                watchFaceLines = listOf(
                    "Start with home",
                    "Open the draft",
                    "Take umbrella",
                    "Next train 07:42"
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("recorder_stopped", presentation.mode)
        assertEquals("NOT RECORDING", presentation.title)
        assertEquals("REC?", presentation.shortText)
        assertTrue(presentation.warning)
        assertEquals(
            listOf(
                "NOT RECORDING",
                "Watchface is re-arming",
                "Recorder setting is enabled",
                "Check mic if it sticks"
            ),
            presentation.visibleLines()
        )
        assertFalse(presentation.detailText.contains("Open the draft"))
    }

    @Test
    fun recorderStoppedWarningOverridesUrgentHealthTakeover() {
        val decision = WatchFaceDecisionSelector.select(
            status = ClawHarkStatus(
                recording = false,
                recorderEnabled = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 124.0,
                    heartRateAtMs = 99_000L
                ),
                stressFields = StatusStressFields(
                    stressScore = 88,
                    stressLevel = "high",
                    stressConfidence = 0.90,
                    stressDisplayable = true,
                    stressShortText = "STR 88!",
                    stressAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )
        val presentation = decision.presentation

        assertEquals("heart_rate_critical", decision.dynamicCandidate!!.mode)
        assertNull(decision.selectedDynamicFace)
        assertEquals("recorder_stopped", presentation.mode)
        assertEquals("NOT RECORDING", presentation.title)
        assertFalse(presentation.detailText.contains("HR 124"))
        assertFalse(presentation.detailText.contains("STR 88"))
    }

    @Test
    fun audioReadRestartWarningOverridesRecorderStoppedWarning() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = false,
                recorderEnabled = true,
                pendingChunks = 0,
                micFields = StatusMicFields(
                    audioReadRestartInFlight = true
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertEquals("mic_restarting", presentation.mode)
        assertEquals("Mic restarting", presentation.title)
        assertFalse(presentation.detailText.contains("Recorder setting is enabled"))
    }

    @Test
    fun recordingUploadWarningDoesNotOverrideAgentDynamicContext() {
        val decision = WatchFaceDecisionSelector.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 6,
                uploadFields = StatusUploadFields(
                    uploadsSucceeded = 4,
                    uploadsFailed = 1
                )
            ),
            payload = AgentFacePayload(
                headline = "Bring umbrella",
                message = "Rain starts near the commute.",
                mode = "weather",
                priority = "high",
                watchFaceLines = listOf(
                    "Rain near commute",
                    "Take umbrella",
                    "Leave by 07:40"
                ),
                dynamicContext = AgentFaceDynamicContext(
                    mode = "weather",
                    largeText = "RAIN",
                    headline = "Rain by commute",
                    message = "Take the umbrella before leaving.",
                    evidence = listOf("Rain starts near departure")
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("agent_weather", decision.dynamicCandidate!!.mode)
        assertEquals("agent_weather", decision.selectedDynamicFace!!.mode)
        assertEquals("agent_weather", decision.presentation.mode)
        assertEquals("RAIN", decision.presentation.title)
        assertFalse(decision.presentation.title.contains("backlog", ignoreCase = true))
    }

    @Test
    fun healthUploadWarningDoesNotOverrideAgentDynamicContext() {
        val decision = WatchFaceDecisionSelector.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                healthUploadFields = StatusHealthUploadFields(
                    healthUploadStatus = "PARTIAL 2 ok, failed health_2026-05-20_08-05-00.jsonl",
                    healthPendingBatches = 3
                )
            ),
            payload = AgentFacePayload(
                headline = "Leave soon",
                message = "Rain starts near the commute.",
                mode = "weather",
                priority = "high",
                dynamicContext = AgentFaceDynamicContext(
                    mode = "weather",
                    largeText = "RAIN",
                    headline = "Rain by commute",
                    message = "Take the umbrella before leaving.",
                    evidence = listOf("Rain starts near departure")
                ),
                watchFaceLines = listOf(
                    "Rain near commute",
                    "Take umbrella",
                    "Leave by 07:40"
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("agent_weather", decision.dynamicCandidate!!.mode)
        assertEquals("agent_weather", decision.selectedDynamicFace!!.mode)
        assertEquals("agent_weather", decision.presentation.mode)
        assertEquals("RAIN", decision.presentation.title)
        assertFalse(decision.presentation.title.contains("backlog", ignoreCase = true))
    }

    @Test
    fun watchfaceVersionMismatchOverridesDriveAndHealthCopy() {
        val decision = WatchFaceDecisionSelector.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                appFields = StatusAppFields(
                    appVersionName = "1.2.12",
                    appVersionCode = 16,
                    watchfacePackageInstalled = true,
                    watchfaceVersionName = "1.2.11",
                    watchfaceVersionCode = 15,
                    watchfaceVersionAligned = false
                ),
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 104.0,
                    heartRateAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload(
                headline = "Focus block",
                message = "Choose the next grounded action.",
                priority = "critical",
                updatedAtMs = 99_000L,
                watchFaceLines = listOf(
                    "Focus block",
                    "Choose next action",
                    "Keep the ask explicit"
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("heart_rate_attention", decision.dynamicCandidate!!.mode)
        assertNull(decision.selectedDynamicFace)
        assertEquals("watchface_reinstall_required", decision.presentation.mode)
        assertEquals("Face reinstall", decision.presentation.title)
        assertTrue(decision.presentation.detailText.contains("Reinstall watchface APK"))
        assertFalse(decision.presentation.detailText.contains("Focus block"))
        assertFalse(decision.presentation.detailText.contains("HR 104"))
    }

    @Test
    fun missingWatchfacePackageWithKnownAppVersionRequiresInstall() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                appFields = StatusAppFields(
                    appVersionName = "1.2.12",
                    appVersionCode = 16,
                    watchfacePackageInstalled = false
                )
            ),
            payload = AgentFacePayload(
                headline = "Focus block",
                message = "Choose the next grounded action.",
                watchFaceLines = listOf(
                    "Focus block",
                    "Choose next action",
                    "Keep the ask explicit"
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("watchface_reinstall_required", presentation.mode)
        assertEquals("Install watchface APK", presentation.evidence.first())
        assertTrue(presentation.detailText.contains("Face package missing"))
    }

    @Test
    fun urgentHealthDynamicStillOverridesUploadWarning() {
        val decision = WatchFaceDecisionSelector.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 18,
                uploadFields = StatusUploadFields(
                    uploadsSucceeded = 4
                ),
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 124.0,
                    heartRateAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload(
                headline = "Bring umbrella",
                message = "Rain starts near the commute.",
                mode = "weather",
                priority = "high",
                dynamicContext = AgentFaceDynamicContext(mode = "weather", largeText = "RAIN")
            ),
            nowMs = 100_000L
        )

        assertEquals("heart_rate_critical", decision.dynamicCandidate!!.mode)
        assertEquals("heart_rate_critical", decision.selectedDynamicFace!!.mode)
        assertEquals("heart_rate_critical", decision.presentation.mode)
        assertEquals("HR 124", decision.presentation.title)
    }

    @Test
    fun nonUrgentUploadBacklogDoesNotHideHealthDynamic() {
        val decision = WatchFaceDecisionSelector.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 6,
                uploadFields = StatusUploadFields(
                    uploadsSucceeded = 4
                ),
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 102.0,
                    heartRateAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertEquals("heart_rate_attention", decision.dynamicCandidate!!.mode)
        assertEquals("heart_rate_attention", decision.selectedDynamicFace!!.mode)
        assertEquals("heart_rate_attention", decision.presentation.mode)
        assertEquals("HR 102", decision.presentation.title)
        assertFalse(decision.presentation.evidence.contains("local_chunks=6"))
    }

    @Test
    fun warningGradeStressDynamicOverridesUploadWarning() {
        val decision = WatchFaceDecisionSelector.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 18,
                uploadFields = StatusUploadFields(
                    uploadsSucceeded = 4
                ),
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 104.0,
                    heartRateAtMs = 99_000L,
                    heartRateBaselineBpm = 72.0,
                    heartRateSamples5m = 5,
                    heartRateTrendBpmPerMin = 4.6
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 22.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.86,
                    hrvBaselineRmssdMs = 55.0,
                    hrvSamples5m = 5,
                    hrvTrendMsPerMin = -4.2
                ),
                stressFields = StatusStressFields(
                    stressScore = 84,
                    stressLevel = "high",
                    stressConfidence = 0.86,
                    stressDisplayable = true,
                    stressAtMs = 99_000L,
                    stressHeartRateScore = 82.0,
                    stressHrvScore = 96.0,
                    stressHeartRateWeight = 0.34,
                    stressHrvWeight = 0.54,
                    stressDrivers = listOf(
                                        "hr_above_baseline_32bpm",
                                        "hrv_below_baseline_60pct"
                                    )
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertEquals("stress_high", decision.dynamicCandidate!!.mode)
        assertEquals("stress_high", decision.selectedDynamicFace!!.mode)
        assertEquals("stress_high", decision.presentation.mode)
        assertEquals("STR 84", decision.presentation.title)
    }

    @Test
    fun freshNoContactDiagnosticIsVisibleWhileWaitingForHeartRate() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    passiveHeartRateAvailable = true,
                    heartRateRejectedReason = "no_sensor_contact",
                    heartRateRejectedAtMs = 99_000L
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = false
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertEquals("Vitals waiting", presentation.title)
        assertTrue(presentation.detailText.contains("HR no contact"))
        assertTrue(presentation.detailText.contains("HRV unavailable"))
    }

    @Test
    fun heartRatePermissionReasonIsVisibleWhileWaitingForVitals() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = false,
                    heartRateAvailabilitySource = "permission",
                    heartRateAvailabilityReason = "READ_HEART_RATE missing",
                    heartRateAvailabilityAtMs = 99_000L
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = false
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertEquals("Vitals unavailable", presentation.title)
        assertTrue(presentation.detailText.contains("HR permission off"))
        assertFalse(presentation.detailText.contains("HR unavailable"))
    }

    @Test
    fun rawHeartRateSensorWaitingReasonIsVisibleWhileWaitingForVitals() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = false,
                    heartRateAvailabilitySource = "sensor_type_heart_rate",
                    heartRateAvailabilityReason = "waiting for heart-rate samples",
                    heartRateAvailabilityAtMs = 99_000L
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = false
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertEquals("Vitals unavailable", presentation.title)
        assertTrue(presentation.detailText.contains("Sensor HR waiting"))
        assertFalse(presentation.detailText.contains("HR unavailable"))
    }

    @Test
    fun rawBeatWaitingReasonIsVisibleWhenHrvIsUnavailable() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    passiveHeartRateAvailable = true
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = false,
                    hrvAvailabilityAtMs = 99_000L,
                    hrvAvailabilitySource = "sensor_type_heart_beat",
                    hrvAvailabilityReason = "waiting for beat events"
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertEquals("Vitals waiting", presentation.title)
        assertTrue(presentation.detailText.contains("HRV waiting beats"))
        assertFalse(presentation.detailText.contains("HRV unavailable"))
    }

    @Test
    fun hrvPermissionReasonIsVisibleWhenHrvIsUnavailable() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    passiveHeartRateAvailable = true
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = false,
                    hrvAvailabilityAtMs = 99_000L,
                    hrvAvailabilitySource = "permission",
                    hrvAvailabilityReason = "BODY_SENSORS missing"
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertEquals("Vitals waiting", presentation.title)
        assertTrue(presentation.detailText.contains("HRV permission off"))
    }

    @Test
    fun freshLowAccuracyDiagnosticIsVisibleWhileWaitingForHeartRate() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    passiveHeartRateAvailable = true,
                    heartRateRejectedReason = "low_accuracy",
                    heartRateRejectedAtMs = 99_000L
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = false
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertEquals("Vitals waiting", presentation.title)
        assertTrue(presentation.detailText.contains("HR low accuracy"))
        assertFalse(presentation.detailText.contains("HR waiting"))
    }

    @Test
    fun futureHeartRateTimestampIsVisibleBeforeRejectedDiagnosticWhileWaitingForVitals() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 84
                ),
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 104.0,
                    heartRateAtMs = 105_000L,
                    heartRateSource = "health_services_measure",
                    heartRateRejectedReason = "low_accuracy",
                    heartRateRejectedAtMs = 99_500L
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = false
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertEquals("Vitals waiting", presentation.title)
        assertTrue(presentation.detailText.contains("HR timestamp | BAT 84%"))
        assertFalse(presentation.detailText.contains("HR low accuracy"))
        assertFalse(presentation.detailText.contains("HR waiting"))
    }

    @Test
    fun freshAbruptStepDiagnosticIsVisibleWhileWaitingForHeartRate() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    passiveHeartRateAvailable = true,
                    heartRateRejectedReason = "abrupt_non_exercise_step",
                    heartRateRejectedAtMs = 99_000L
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = false
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertEquals("Vitals waiting", presentation.title)
        assertTrue(presentation.detailText.contains("HR jump rejected"))
        assertFalse(presentation.detailText.contains("HR waiting"))
    }

    @Test
    fun freshReasonlessRejectedHeartRateIsVisibleWhileWaitingForHeartRate() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    passiveHeartRateAvailable = true,
                    heartRateRejectedBpm = 158.0,
                    heartRateRejectedAtMs = 99_000L
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = false
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertEquals("Vitals waiting", presentation.title)
        assertTrue(presentation.detailText.contains("HR rejected"))
        assertFalse(presentation.detailText.contains("HR waiting"))
    }

    @Test
    fun lowQualityHrvIsNotShownAsCurrentWatchfaceEvidence() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 84.0,
                    heartRateAtMs = 99_000L
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 14.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.20,
                    hrvBaselineRmssdMs = 50.0
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertTrue(presentation.detailText.contains("HR 84"))
        assertTrue(presentation.detailText.contains("HRV low quality q20%"))
        assertFalse(presentation.detailText.contains("HRV 14"))
    }

    @Test
    fun missingQualityHrvIsNotShownAsCurrentWatchfaceEvidence() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 84.0,
                    heartRateAtMs = 99_000L
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 14.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = null,
                    hrvBaselineRmssdMs = 50.0
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertTrue(presentation.detailText.contains("HR 84"))
        assertTrue(presentation.detailText.contains("HRV q missing"))
        assertFalse(presentation.detailText.contains("HRV 14"))
    }

    @Test
    fun rejectedInsufficientHrvWindowIsVisibleAsBuilding() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 84.0,
                    heartRateAtMs = 99_000L
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdRejectedReason = "insufficient_clean_rr",
                    hrvRmssdRejectedAtMs = 99_000L,
                    hrvRmssdRejectedCleanRrCount = 12,
                    hrvRmssdRejectedRawRrCount = 20
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertTrue(presentation.detailText.contains("HRV building 12/20"))
    }

    @Test
    fun rejectedNoisyHrvWindowIsVisibleAsNoisy() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 84.0,
                    heartRateAtMs = 99_000L
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdRejectedReason = "excessive_low_confidence_rr",
                    hrvRmssdRejectedAtMs = 99_000L,
                    hrvRmssdRejectedCleanRrCount = 32,
                    hrvRmssdRejectedRawRrCount = 57,
                    hrvRmssdRejectedLowConfidenceRrCount = 20
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertTrue(presentation.detailText.contains("HRV noisy 32/57"))
        assertFalse(presentation.detailText.contains("HRV 16"))
    }

    @Test
    fun rejectedHrvMismatchNamesReferenceHeartRateOnWatchface() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 84.0,
                    heartRateAtMs = 99_000L
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdRejectedReason = "hrv_heart_rate_mismatch",
                    hrvRmssdRejectedAtMs = 99_000L,
                    hrvRmssdRejectedReferenceHeartRateBpm = 118.0,
                    hrvRmssdRejectedReferenceHeartRateAtMs = 99_000L,
                    hrvRmssdRejectedReferenceHeartRateSource = "health_services_measure"
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertTrue(presentation.detailText.contains("HRV vs HR 118"))
        assertFalse(presentation.detailText.contains("HRV mismatch"))
    }

    @Test
    fun reasonlessFreshRejectedHrvCountsAreVisibleAsBuilding() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 84.0,
                    heartRateAtMs = 99_000L
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdRejectedAtMs = 99_000L,
                    hrvRmssdRejectedCleanRrCount = 3,
                    hrvRmssdRejectedRawRrCount = 8
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertTrue(presentation.detailText.contains("HRV building 3/8"))
        assertFalse(presentation.detailText.contains("HRV waiting"))
    }

    @Test
    fun reasonlessFreshRejectedHrvQualityIsVisibleAsLowQuality() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 84.0,
                    heartRateAtMs = 99_000L
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdRejectedAtMs = 99_000L,
                    hrvRmssdRejectedQuality = 0.42
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertTrue(presentation.detailText.contains("HRV low quality q42%"))
        assertFalse(presentation.detailText.contains("HRV waiting"))
    }

    @Test
    fun staleReasonlessRejectedHrvCountsDoNotDriveFallbackCopy() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 84.0,
                    heartRateAtMs = 99_000L
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdRejectedAtMs = 1L,
                    hrvRmssdRejectedCleanRrCount = 3,
                    hrvRmssdRejectedRawRrCount = 8
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000_000L
        )

        assertFalse(presentation.detailText.contains("HRV building 3/8"))
        assertTrue(presentation.detailText.contains("HRV waiting"))
    }

    @Test
    fun actualRawHeartbeatResetReasonsAreVisibleAsHrvReset() {
        listOf("sensor_gap_reset", "non_monotonic_timestamp", "non_monotonic_wall_time").forEach { reason ->
            val presentation = WatchFaceStatusPresentation.select(
                status = ClawHarkStatus(
                    recording = true,
                    pendingChunks = 0,
                    heartRateFields = StatusHeartRateFields(
                        heartRateAvailable = true,
                        heartRateBpm = 84.0,
                        heartRateAtMs = 99_000L
                    ),
                    hrvFields = StatusHrvFields(
                        hrvAvailable = true,
                        hrvSource = "sensor_type_heart_beat",
                        hrvRmssdRejectedReason = reason,
                        hrvRmssdRejectedAtMs = 99_000L,
                        hrvRmssdRejectedCleanRrCount = 12,
                        hrvRmssdRejectedRawRrCount = 20
                    )
                ),
                payload = AgentFacePayload(headline = "", message = ""),
                nowMs = 100_000L
            )

            assertTrue("Expected HRV reset for $reason", presentation.detailText.contains("HRV reset"))
        }
    }

    @Test
    fun displayableSteadyStressIsFallbackWhenDrivePayloadIsBlank() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 82.0,
                    heartRateAtMs = 99_000L,
                    heartRateBaselineBpm = 72.0,
                    heartRateBaselineSamples = 8
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 44.0,
                    hrvAtMs = 98_000L,
                    hrvQuality = 0.90,
                    hrvBaselineRmssdMs = 52.0,
                    hrvBaselineSamples = 8
                ),
                stressFields = StatusStressFields(
                    stressScore = 42,
                    stressLevel = "steady",
                    stressConfidence = 0.68,
                    stressDisplayable = true,
                    stressShortText = "OK 42",
                    stressAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertEquals("watchface_stress", presentation.mode)
        assertEquals("Stress steady", presentation.title)
        assertEquals("OK 42", presentation.shortText)
        assertTrue(presentation.detailText.contains("OK 42 conf 68%"))
        assertTrue(presentation.detailText.contains("HR 82 +10"))
        assertTrue(presentation.detailText.contains("HRV 44 -15% q90%"))
        assertFalse(presentation.warning)
    }

    @Test
    fun steadyStressFallbackShowsSignalAlignmentBadge() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 82.0,
                    heartRateAtMs = 99_000L
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 44.0,
                    hrvAtMs = 98_000L,
                    hrvQuality = 0.90
                ),
                stressFields = StatusStressFields(
                    stressScore = 42,
                    stressLevel = "steady",
                    stressConfidence = 0.68,
                    stressDisplayable = true,
                    stressShortText = "OK 42",
                    stressAtMs = 99_000L,
                    stressSignalAlignment = "aligned_high"
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertEquals("watchface_stress", presentation.mode)
        assertTrue(presentation.detailText.contains("OK 42 conf 68% agree"))
        assertTrue(
            WatchFaceCenterText.lines(presentation).contains("OK 42 conf 68% agree")
        )
    }

    @Test
    fun elevatedStressDynamicTakeoverNamesHrvDriverWhenDrivePayloadIsBlank() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                stressFields = StatusStressFields(
                    stressScore = 61,
                    stressLevel = "elevated",
                    stressConfidence = 0.70,
                    stressDisplayable = true,
                    stressShortText = "STR 61",
                    stressAtMs = 99_000L,
                    stressHrvScore = 88.0,
                    stressHrvWeight = 0.54,
                    stressDrivers = listOf("hrv_below_baseline_60pct", "hrv_trend_down_3ms_per_min")
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertEquals("stress_elevated", presentation.mode)
        assertEquals("STR 61", presentation.title)
        assertEquals("STR 61", presentation.shortText)
        assertFalse(presentation.warning)
        assertEquals(
            listOf(
                "STR 61",
                "HRV stress rising",
                "Stress 61 elevated Conf 70%",
                "Reduce load, breathe slowly"
            ),
            WatchFaceCenterText.lines(presentation)
        )
    }

    @Test
    fun unsustainedHrvOnlyStressStaysLoggedInsteadOfTakingWatchface() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 42.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.92,
                    hrvBaselineRmssdMs = 54.0,
                    hrvBaselineSamples = 8,
                    hrvSamples5m = 1
                ),
                stressFields = StatusStressFields(
                    stressScore = 84,
                    stressLevel = "high",
                    stressConfidence = 0.86,
                    stressDisplayable = true,
                    stressShortText = "STR 84!",
                    stressAtMs = 99_000L,
                    stressHrvOnlyFallback = true,
                    stressDrivers = listOf(
                                        "hrv_below_baseline_22pct",
                                        "hrv_only_not_sustained",
                                        "hr_unavailable"
                                    )
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertEquals("watchface_health", presentation.mode)
        assertEquals("Vitals live", presentation.title)
        assertEquals("HRV 42", presentation.shortText)
        assertFalse(presentation.warning)
        assertFalse(presentation.detailText.contains("STR 84"))
        assertFalse(presentation.detailText.contains("low conf"))
    }

    @Test
    fun retainedStressScoreStaysOffNormalWatchfaceWhenFreshVitalsAreUnavailable() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                stressFields = StatusStressFields(
                    stressScore = 64,
                    stressAvailable = true,
                    stressLevel = "elevated",
                    stressConfidence = 0.64,
                    stressDisplayable = false,
                    stressDisplayState = "stale",
                    stressShortText = "STR 64",
                    stressAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 260_001L
        )

        assertEquals("watchface_vitals_waiting", presentation.mode)
        assertEquals("Vitals unavailable", presentation.title)
        assertEquals("STR --", presentation.shortText)
        assertFalse(presentation.detailText.contains("STR 64"))
    }

    @Test
    fun auditOnlyRetainedStressScoreStaysOffNormalWatchface() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                stressFields = StatusStressFields(
                    stressScore = 64,
                    stressAvailable = false,
                    stressLevel = "elevated",
                    stressConfidence = 0.64,
                    stressDisplayable = false,
                    stressDisplayState = "stale",
                    stressShortText = "STR 64",
                    stressAtMs = 99_000L,
                    stressRetainedLastKnown = true
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 260_001L
        )

        assertEquals("watchface_vitals_waiting", presentation.mode)
        assertEquals("Vitals unavailable", presentation.title)
        assertEquals("STR --", presentation.shortText)
        assertFalse(presentation.detailText.contains("STR 64"))
        assertFalse(presentation.warning)
    }

    @Test
    fun unavailableLatestStressLabelStaysOffNormalWatchface() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                stressFields = StatusStressFields(
                    stressAvailable = false,
                    stressConfidence = 0.64,
                    stressDisplayable = false,
                    stressDisplayState = "unavailable",
                    stressShortText = "STR --",
                    stressLabel = "Elevated stress 64",
                    stressAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertEquals("watchface_vitals_waiting", presentation.mode)
        assertEquals("Vitals unavailable", presentation.title)
        assertEquals("STR --", presentation.shortText)
        assertFalse(presentation.detailText.contains("STR 64"))
        assertFalse(presentation.warning)
    }

    @Test
    fun unavailableNumericStressScoreStaysOffNormalWatchface() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus.fromJson(
                """
                {
                  "recording": true,
                  "pending_local_chunks": 0,
                  "stress_available": false,
                  "stress_score": 64,
                  "stress_confidence": 0.54,
                  "stress_displayable": false,
                  "stress_short_text": "STR --",
                  "stress_label": "Stress unknown",
                  "stress_at_ms": 99000
                }
                """.trimIndent()
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertEquals("watchface_vitals_waiting", presentation.mode)
        assertEquals("Vitals unavailable", presentation.title)
        assertEquals("STR --", presentation.shortText)
        assertFalse(presentation.detailText.contains("STR 64"))
        assertFalse(presentation.warning)
    }

    @Test
    fun sparseHrOnlyStressStaysOffNormalWatchface() {
        val presentation = WatchFaceStatusPresentation.selectForExecutorCandidate(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 104.0,
                    heartRateAtMs = 99_000L,
                    heartRateBaselineBpm = 70.0,
                    heartRateBaselineSamples = 8,
                    heartRateAvg1mBpm = 101.0,
                    heartRateAvg5mBpm = 98.0,
                    heartRateSamples1m = 1,
                    heartRateSamples5m = 5
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = false
                ),
                stressFields = StatusStressFields(
                    stressScore = 72,
                    stressLevel = "elevated",
                    stressConfidence = 0.48,
                    stressDisplayable = true,
                    stressShortText = "STR 72",
                    stressAtMs = 99_000L,
                    stressHrOnlyFallback = false,
                    stressSignalAlignment = "mixed_hr_high",
                    stressDrivers = listOf(
                                        "hr_above_baseline_34bpm",
                                        "hr_only_sparse_short_window",
                                        "hrv_unavailable"
                                    )
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L,
            dynamicCandidate = null
        )

        assertEquals("watchface_health", presentation.mode)
        assertEquals("Vitals live", presentation.title)
        assertEquals("HR 104", presentation.shortText)
        assertFalse(presentation.warning)
        assertFalse(presentation.detailText.contains("STR 72"))
        assertFalse(presentation.detailText.contains("low conf"))
    }

    @Test
    fun timeSkewedStressStaysOffNormalWatchface() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 96.0,
                    heartRateAtMs = 99_000L
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 42.0,
                    hrvAtMs = 30_000L,
                    hrvQuality = 0.92
                ),
                stressFields = StatusStressFields(
                    stressScore = 74,
                    stressLevel = "elevated",
                    stressConfidence = 0.78,
                    stressDisplayable = true,
                    stressShortText = "STR 74",
                    stressAtMs = 99_000L,
                    stressSignalAlignment = "time_skewed",
                    stressSignalSkewMs = 69_000L,
                    stressDisplayBlockers = listOf("stress_signals_time_skewed"),
                    stressDrivers = listOf("stress_signals_time_skewed")
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertEquals("watchface_health", presentation.mode)
        assertEquals("Vitals live", presentation.title)
        assertEquals("HR 96", presentation.shortText)
        assertFalse(presentation.warning)
        assertFalse(presentation.detailText.contains("STR 74"))
        assertFalse(presentation.detailText.contains("time gap"))
        assertEquals(
            listOf(
                "Vitals live",
                "HR 96",
                "HRV 42 q92%"
            ),
            WatchFaceCenterText.lines(presentation)
        )
    }

    @Test
    fun invalidFreshStressScoreDoesNotBecomeLoggedWatchfaceStress() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            batteryFields = StatusBatteryFields(
                batteryLevel = 84
            ),
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 88.0,
                heartRateAtMs = 99_000L,
                heartRateSource = "health_services_measure"
            ),
            stressFields = StatusStressFields(
                stressScore = 160,
                stressAvailable = true,
                stressDisplayable = true,
                stressLevel = "high",
                stressConfidence = 0.90,
                stressShortText = "STR 160!",
                stressLabel = "High stress 160",
                stressAtMs = 99_000L
            )
        )
        val presentation = WatchFaceStatusPresentation.selectForExecutorCandidate(
            status = status,
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L,
            dynamicCandidate = null
        )

        assertFalse(status.hasFreshStressInsight(nowMs = 100_000L))
        assertEquals("watchface_health", presentation.mode)
        assertEquals("Vitals live", presentation.title)
        assertEquals("HR 88", presentation.shortText)
        assertFalse(presentation.detailText.contains("160"))
        assertFalse(WatchFaceCenterText.lines(presentation).any { it.contains("160") })
    }

    @Test
    fun validStressUsesValidatedScoreCopyInsteadOfMalformedBridgeText() {
        val presentation = WatchFaceStatusPresentation.selectForExecutorCandidate(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 88.0,
                    heartRateAtMs = 99_000L
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 48.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.90
                ),
                stressFields = StatusStressFields(
                    stressScore = 42,
                    stressLevel = "high",
                    stressConfidence = 0.68,
                    stressDisplayable = true,
                    stressShortText = "STR 160!",
                    stressLabel = "High stress 160",
                    stressAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L,
            dynamicCandidate = null
        )

        assertEquals("watchface_stress", presentation.mode)
        assertEquals("Stress steady", presentation.title)
        assertEquals("OK 42", presentation.shortText)
        assertFalse(presentation.warning)
        assertTrue(presentation.detailText.contains("OK 42 conf 68%"))
        assertFalse(presentation.detailText.contains("160"))
        assertFalse(WatchFaceCenterText.lines(presentation).any { it.contains("160") })
    }

    @Test
    fun stressDynamicTakeoverUsesCompactEvidenceFirstLines() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 104.0,
                    heartRateAtMs = 99_000L,
                    heartRateBaselineBpm = 72.0,
                    heartRateSamples5m = 5,
                    heartRateTrendBpmPerMin = 4.6
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 22.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.86,
                    hrvBaselineRmssdMs = 55.0,
                    hrvSamples5m = 5,
                    hrvTrendMsPerMin = -4.2
                ),
                stressFields = StatusStressFields(
                    stressScore = 84,
                    stressLevel = "high",
                    stressConfidence = 0.86,
                    stressDisplayable = true,
                    stressAtMs = 99_000L,
                    stressHeartRateScore = 82.0,
                    stressHrvScore = 96.0,
                    stressHeartRateWeight = 0.34,
                    stressHrvWeight = 0.54,
                    stressDrivers = listOf(
                                        "hr_above_baseline_32bpm",
                                        "hrv_below_baseline_60pct"
                                    )
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertEquals("stress_high", presentation.mode)
        assertEquals("STR 84", presentation.title)
        assertEquals(84f, presentation.rangeValue, 0.01f)
        assertEquals(
            listOf(
                "STR 84",
                "HRV stress likely 86%",
                "HRV 22 -60% | HR 104 +32",
                "Reduce load, breathe slowly"
            ),
            presentation.visibleLines()
        )
        assertEquals(
            listOf(
                "STR 84",
                "HRV stress likely 86%",
                "HRV 22 -60% | HR 104 +32",
                "Reduce load, breathe slowly"
            ),
            WatchFaceCenterText.lines(presentation)
        )
        assertFalse(WatchFaceCenterText.lines(presentation).any { it.startsWith("Stress 84") })
    }

    @Test
    fun blockedStressDynamicCandidateDoesNotUseSuppressedScoreForRange() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            stressFields = StatusStressFields(
                stressScore = 84,
                stressAvailable = true,
                stressConfidence = 0.86,
                stressDisplayable = true,
                stressDisplayBlockers = listOf("movement_context"),
                stressAtMs = 99_000L
            )
        )
        val presentation = WatchFaceStatusPresentation.selectForExecutorCandidate(
            status = status,
            payload = AgentFacePayload.EMPTY,
            nowMs = 100_000L,
            dynamicCandidate = DynamicFaceState(
                mode = "stress_high",
                priority = 91,
                largeText = "STR 84",
                headline = "Stress blocked",
                message = "Do not treat as visible stress.",
                accentColor = 0xFFFF3B30.toInt(),
                backgroundColor = 0xFF210305.toInt(),
                metricScale = 1.0f,
                evidence = listOf("stress blocked")
            )
        )

        assertFalse(StressDisplayPolicy.displayDecision(status, nowMs = 100_000L).displayable)
        assertEquals("stress_high", presentation.mode)
        assertEquals(91f, presentation.rangeValue, 0.01f)
    }

    @Test
    fun heartRateDrivenStressCompactPairKeepsHeartRateFirst() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 104.0,
                    heartRateAtMs = 99_000L,
                    heartRateBaselineBpm = 70.0,
                    heartRateSamples5m = 5
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 58.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.92,
                    hrvBaselineRmssdMs = 54.0,
                    hrvSamples5m = 5
                ),
                stressFields = StatusStressFields(
                    stressScore = 78,
                    stressLevel = "high",
                    stressConfidence = 0.58,
                    stressDisplayable = true,
                    stressAtMs = 99_000L,
                    stressPrimaryDriver = StressInsightSummary.DRIVER_HR_ONLY,
                    stressHeartRateScore = 86.0,
                    stressHrvScore = 8.0,
                    stressHeartRateWeight = 0.4,
                    stressHrvWeight = 0.0,
                    stressHrOnlyFallback = true,
                    stressDrivers = listOf(
                                        "hr_above_baseline_34bpm",
                                        "hr_1m_avg_102bpm",
                                        "hr_only_mature_sustained_signal"
                                    )
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertEquals("stress_high", presentation.mode)
        assertEquals("HR stress likely 58%", presentation.visibleLines()[1])
        assertEquals("HR 104 +34 | HRV 58 +7%", presentation.visibleLines()[2])
        assertFalse(presentation.visibleLines()[2].startsWith("HRV"))
    }

    @Test
    fun mixedDriverStressCompactPairSkipsCombinedVitalsEvidence() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 104.0,
                    heartRateAtMs = 99_000L,
                    heartRateBaselineBpm = 72.0
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 22.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.86,
                    hrvBaselineRmssdMs = 55.0
                ),
                stressFields = StatusStressFields(
                    stressScore = 84,
                    stressLevel = "high",
                    stressConfidence = 0.86,
                    stressDisplayable = true,
                    stressAtMs = 99_000L,
                    stressHeartRateScore = 90.0,
                    stressHrvScore = 88.0,
                    stressHeartRateWeight = 0.50,
                    stressHrvWeight = 0.50,
                    stressDrivers = listOf(
                                        "hr_above_baseline_32bpm",
                                        "hrv_below_baseline_60pct"
                                    )
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertEquals("stress_high", presentation.mode)
        assertEquals(
            listOf(
                "STR 84",
                "HR + HRV stress 86%",
                "HRV 22 -60% | HR 104 +32",
                "Downshift before continuing"
            ),
            WatchFaceCenterText.lines(presentation)
        )
        assertFalse(WatchFaceCenterText.lines(presentation).any { it.contains("HR 104, HRV 22") })
    }

    @Test
    fun stressDynamicTakeoverPrefersParsedInsightCopy() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                stressFields = StatusStressFields(
                    stressScore = 86,
                    stressLevel = "high",
                    stressConfidence = 0.62,
                    stressDisplayable = true,
                    stressShortText = "STR 86!",
                    stressAtMs = 99_000L,
                    stressPrimaryDriver = StressInsightSummary.DRIVER_HRV,
                    stressInsightTitle = "Body strain",
                    stressInsightHeadline = "Reduce input now",
                    stressInsightMessage = "Keep the next minute quiet."
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertEquals("stress_high", presentation.mode)
        assertEquals("STR 86", presentation.title)
        assertEquals(86f, presentation.rangeValue, 0.01f)
        assertEquals(
            listOf(
                "STR 86",
                "Reduce input now",
                "Stress 86 high Conf 62%",
                "Keep the next minute quiet."
            ),
            presentation.visibleLines()
        )
    }

    @Test
    fun stressDynamicTakeoverTrimsLongInsightHeadlineToKeepConfidenceAlignment() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 104.0,
                    heartRateAtMs = 99_000L,
                    heartRateBaselineBpm = 72.0
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 22.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.86,
                    hrvBaselineRmssdMs = 55.0
                ),
                stressFields = StatusStressFields(
                    stressScore = 84,
                    stressLevel = "high",
                    stressConfidence = 0.86,
                    stressDisplayable = true,
                    stressAtMs = 99_000L,
                    stressHeartRateScore = 90.0,
                    stressHrvScore = 88.0,
                    stressHeartRateWeight = 0.50,
                    stressHrvWeight = 0.50,
                    stressSignalAlignment = "aligned_high",
                    stressInsightHeadline = "Heart rate and recovery signal both look stressed right now",
                    stressInsightMessage = "Keep next minute quiet.",
                    stressDrivers = listOf(
                                        "hr_above_baseline_32bpm",
                                        "hrv_below_baseline_60pct",
                                        "stress_signals_aligned_high"
                                    )
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )
        val centerLines = WatchFaceCenterText.lines(presentation)

        assertEquals("stress_high", presentation.mode)
        assertEquals(4, centerLines.size)
        assertEquals("STR 84", centerLines[0])
        assertTrue(centerLines[1].contains("86% agree"))
        assertTrue(centerLines[1].length <= 34)
        assertEquals("HRV 22 -60% | HR 104 +32", centerLines[2])
        assertEquals("Keep next minute quiet.", centerLines[3])
        assertFalse(centerLines.any { it.startsWith("Stress 84") })
    }

    @Test
    fun mixedStressDynamicTakeoverShowsCautionWithoutWarning() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 78.0,
                    heartRateAtMs = 99_000L,
                    heartRateBaselineBpm = 70.0
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 18.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.9,
                    hrvBaselineRmssdMs = 54.0,
                    hrvBaselineSamples = 8
                ),
                stressFields = StatusStressFields(
                    stressScore = 76,
                    stressLevel = "high",
                    stressConfidence = 0.64,
                    stressDisplayable = true,
                    stressAtMs = 99_000L,
                    stressHrvScore = 92.0,
                    stressHeartRateScore = 36.0,
                    stressSignalAlignment = "mixed_hrv_high",
                    stressSignalConfidenceAdjustment = -0.08,
                    stressDrivers = listOf(
                                        "hrv_below_baseline_67pct",
                                        "stress_signals_mixed_hrv_high"
                                    )
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertEquals("stress_mixed_hrv_high", presentation.mode)
        assertEquals("HRV MIX", presentation.title)
        assertTrue(presentation.warning)
        assertEquals(
            listOf(
                "HRV MIX",
                "HRV strain, HR calm 64% HRV mix",
                "HRV 18 -66% | HR 78 +8",
                "Treat as body strain"
            ),
            presentation.visibleLines()
        )
        assertEquals(
            listOf(
                "HRV MIX",
                "HRV strain, HR calm 64% HRV mix",
                "HRV 18 -66% | HR 78 +8",
                "Treat as body strain"
            ),
            WatchFaceCenterText.lines(presentation)
        )
    }

    @Test
    fun hrvSuppressedTakeoverPrioritizesRmssdEvidenceOverGenericActionCopy() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 104.0,
                    heartRateAtMs = 99_000L
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 16.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.82,
                    hrvBaselineRmssdMs = 50.0,
                    hrvAvg5mMs = 21.0,
                    hrvTrendMsPerMin = -3.7,
                    hrvSamples5m = 6
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertEquals("hrv_suppressed", presentation.mode)
        assertEquals("HRV 16", presentation.title)
        assertEquals(84f, presentation.rangeValue, 0.01f)
        assertEquals(
            listOf(
                "HRV 16",
                "HRV very low",
                "HRV 16 (-68%)",
                "HRV 5m 21",
                "HRV -3/min"
            ),
            presentation.visibleLines()
        )
        assertFalse(presentation.detailText.contains("Your RMSSD"))
    }

    @Test
    fun recentHrvDropTakeoverUsesVisibleRmssdEvidence() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 45.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.90,
                    hrvAvg5mMs = 100.0,
                    hrvSamples5m = 5
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertEquals("hrv_recent_drop", presentation.mode)
        assertEquals("HRV 45", presentation.title)
        assertTrue(presentation.warning)
        assertEquals(
            listOf(
                "HRV 45",
                "HRV dropped",
                "HRV 45 (-55% vs 5m)",
                "HRV 5m 100",
                "HRV q 90%"
            ),
            presentation.visibleLines()
        )
    }

    @Test
    fun combinedRecentHeartRateRiseAndHrvDropUseFourLineStrainCenter() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 96.0,
                    heartRateAtMs = 99_000L,
                    heartRateAvg1mBpm = 94.0,
                    heartRateAvg5mBpm = 68.0,
                    heartRateSamples1m = 3,
                    heartRateSamples5m = 5
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 42.0,
                    hrvAtMs = 99_000L,
                    hrvQuality = 0.90,
                    hrvAvg5mMs = 84.0,
                    hrvSamples5m = 5
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertEquals("hr_hrv_strain", presentation.mode)
        assertEquals("STRAIN", presentation.title)
        assertFalse(presentation.warning)
        assertTrue(presentation.rangeValue > 70f)
        assertEquals(
            listOf(
                "STRAIN",
                "HR up + HRV down",
                "HR 96 (+28 vs 5m)",
                "HRV 42 (-50% vs 5m)"
            ),
            WatchFaceCenterText.lines(presentation)
        )
        assertTrue(presentation.visibleLines().contains("HR 5m 68"))
        assertTrue(presentation.evidence.contains("HRV 5m 84"))
        assertTrue(presentation.auditEvidence.contains("HR/HRV sync 0s"))
    }

    @Test
    fun skewedRecentHeartRateRiseAndHrvDropDoNotRenderAsCombinedStrain() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 96.0,
                    heartRateAtMs = 99_000L,
                    heartRateAvg1mBpm = 94.0,
                    heartRateAvg5mBpm = 68.0,
                    heartRateSamples1m = 3,
                    heartRateSamples5m = 5
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 42.0,
                    hrvAtMs = 53_000L,
                    hrvQuality = 0.90,
                    hrvAvg5mMs = 84.0,
                    hrvSamples5m = 5
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertEquals("hrv_recent_drop", presentation.mode)
        assertEquals(
            listOf(
                "HRV 42",
                "HRV dropped",
                "HRV 42 (-50% vs 5m)",
                "HRV 5m 84"
            ),
            WatchFaceCenterText.lines(presentation)
        )
        assertFalse(WatchFaceCenterText.lines(presentation).any { it.contains("HR up + HRV") })
    }

    @Test
    fun matureBaselinesKeepRecentStrainOutOfVisibleCenter() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 96.0,
                    heartRateAtMs = 99_000L,
                    heartRateBaselineBpm = 90.0,
                    heartRateBaselineSamples = 12,
                    heartRateAvg1mBpm = 94.0,
                    heartRateAvg5mBpm = 68.0,
                    heartRateSamples1m = 3,
                    heartRateSamples5m = 5
                ),
                hrvFields = StatusHrvFields(
                    hrvAvailable = true,
                    hrvSource = "sensor_type_heart_beat",
                    hrvRmssdMs = 42.0,
                    hrvAtMs = 99_000L,
                    hrvBaselineRmssdMs = 60.0,
                    hrvBaselineSamples = 12,
                    hrvQuality = 0.90,
                    hrvAvg5mMs = 84.0,
                    hrvSamples5m = 5
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertFalse(presentation.mode == "hr_hrv_strain")
        assertFalse(WatchFaceCenterText.lines(presentation).any { it == "STRAIN" })
        assertFalse(WatchFaceCenterText.lines(presentation).any { it.contains("HR up + HRV") })
    }

    @Test
    fun explicitUnavailableStressScoreShowsAsLoggedButDoesNotWarn() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 84
                ),
                heartRateFields = StatusHeartRateFields(
                    passiveHeartRateAvailable = true,
                    heartRateBaselineBpm = 70.0
                ),
                stressFields = StatusStressFields(
                    stressScore = 88,
                    stressAvailable = false,
                    stressLevel = "high",
                    stressConfidence = 0.90,
                    stressDisplayable = true,
                    stressShortText = "STR 88!",
                    stressAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload(headline = "", message = ""),
            nowMs = 100_000L
        )

        assertEquals("watchface_vitals_waiting", presentation.mode)
        assertEquals("Vitals waiting", presentation.title)
        assertEquals("STR --", presentation.shortText)
        assertFalse(presentation.detailText.contains("STR 88"))
        assertFalse(presentation.detailText.contains("low conf"))
        assertTrue(presentation.detailText.contains("HR waiting base 70"))
        assertTrue(presentation.detailText.contains("BAT 84%"))
        assertFalse(presentation.warning)
    }

    @Test
    fun urgentDynamicHealthTakeoverStillWins() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 116.0,
                    heartRateAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload(headline = "Prompt", message = "Later"),
            nowMs = 100_000L
        )

        assertEquals("heart_rate_high", presentation.mode)
        assertEquals("HR 116", presentation.title)
        assertEquals(
            listOf(
                "Heart rate high",
                "Take the next minute slower.",
                "HR 116"
            ),
            presentation.detailText.lines()
        )
        assertTrue(presentation.warning)
    }

    @Test
    fun dynamicRecentHeartRateRiseUsesRecentWindowEvidence() {
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 96.0,
                    heartRateAtMs = 99_000L,
                    heartRateAvg1mBpm = 94.0,
                    heartRateAvg5mBpm = 68.0,
                    heartRateSamples1m = 3,
                    heartRateSamples5m = 5
                )
            ),
            payload = AgentFacePayload(headline = "Prompt", message = "Later"),
            nowMs = 100_000L
        )

        assertEquals("heart_rate_rising", presentation.mode)
        assertEquals("HR 96", presentation.title)
        assertEquals(
            listOf(
                "HR 96",
                "HR rising fast",
                "Check context; slow down.",
                "HR 96 (+28 vs 5m)"
            ),
            WatchFaceCenterText.lines(presentation)
        )
        assertEquals(
            listOf("HR 96 (+28 vs 5m)", "1m 94", "5m 68"),
            presentation.evidence
        )
        assertTrue(presentation.warning)
    }

    private fun ClawHarkPresentation.visibleLines(): List<String> {
        return (listOf(title) + detailText.lines())
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }
}
