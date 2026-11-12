package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentFaceScreenSelectorTest {
    @Test
    fun rootDrivePriorityKeepsAgentFaceScreenAlignedWhenItPreemptsMildHr() {
        val screen = AgentFaceScreenSelector.select(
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
                headline = "Focus block",
                message = "Choose the next concrete action.",
                priority = "80",
                updatedAtMs = 99_000L,
                watchFaceLines = listOf(
                    "Focus block",
                    "Choose next action",
                    "Send one reply"
                )
            ),
            nowMs = 100_000L
        )

        assertTrue(screen is AgentFaceScreenContent.Drive)
        val drive = screen as AgentFaceScreenContent.Drive
        assertEquals("agent_drive", drive.presentation.mode)
        assertEquals(80f, drive.presentation.rangeValue, 0.001f)
        assertFalse(drive.presentation.detailText.contains("HR 101"))
    }

    @Test
    fun healthUploadWarningStaysAuditOnlyWhenAgentTakesOver() {
        val screen = AgentFaceScreenSelector.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                healthUploadFields = StatusHealthUploadFields(
                    healthStatus = "tracking",
                    healthUploadStatus = "PARTIAL failed health batch",
                    healthPendingBatches = 3,
                    healthPendingBytes = 4_096L
                )
            ),
            payload = priorityHundredAgentPayload(),
            nowMs = 100_000L
        )

        assertTrue(screen is AgentFaceScreenContent.Dynamic)
        val dynamic = screen as AgentFaceScreenContent.Dynamic
        assertEquals("agent_commute", dynamic.state.mode)
        assertEquals("agent_commute", dynamic.presentation.mode)
        assertEquals("LEAVE", dynamic.presentation.title)
        assertFalse(dynamic.presentation.title.contains("backlog", ignoreCase = true))
    }

    @Test
    fun dynamicScreenHidesPriorityAuditWhenAgentWinsOverUploadBacklog() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            healthUploadFields = StatusHealthUploadFields(
                healthStatus = "tracking",
                healthUploadStatus = "PARTIAL failed health batch",
                healthPendingBatches = 3,
                healthPendingBytes = 4_096L
            )
        )
        val payload = priorityHundredAgentPayload()
        val screen = AgentFaceScreenSelector.select(
            status = status,
            payload = payload,
            nowMs = 100_000L
        )

        assertTrue(screen is AgentFaceScreenContent.Dynamic)
        val dynamic = screen as AgentFaceScreenContent.Dynamic
        val text = AgentFaceScreenText.dynamic(
            state = dynamic.state,
            presentation = dynamic.presentation,
            payload = payload,
            status = status,
            nowMs = 100_000L
        )

        assertEquals("", text.statusText)
    }

    @Test
    fun selectedAgentDynamicContextStillUsesDynamicAgentFaceScreen() {
        val screen = AgentFaceScreenSelector.select(
            status = ClawHarkStatus(recording = true, pendingChunks = 0),
            payload = priorityHundredAgentPayload(),
            nowMs = 100_000L
        )

        assertTrue(screen is AgentFaceScreenContent.Dynamic)
        val dynamic = screen as AgentFaceScreenContent.Dynamic
        assertEquals("agent_commute", dynamic.state.mode)
        assertEquals("agent_commute", dynamic.presentation.mode)
        assertEquals("LEAVE", dynamic.state.largeText)
    }

    @Test
    fun driveScreenHidesLowPriorityDynamicAuditBelowTakeoverThreshold() {
        val status = ClawHarkStatus(recording = true, pendingChunks = 0)
        val payload = AgentFacePayload(
            headline = "Rain later",
            message = "Nice-to-know weather context.",
            updatedAtMs = 99_000L,
            watchFaceLines = listOf(
                "Rain later",
                "No action needed",
                "Check again later"
            ),
            dynamicContext = AgentFaceDynamicContext(
                mode = "weather",
                largeText = "RAIN",
                headline = "Rain later",
                message = "No action needed yet.",
                priority = 10,
                priorityReason = "Nice-to-know weather context",
                feedbackKey = "weather-low-priority",
                watchFaceLines = listOf(
                    "Rain later",
                    "No action needed",
                    "Check again later"
                )
            )
        )
        val screen = AgentFaceScreenSelector.select(
            status = status,
            payload = payload,
            nowMs = 100_000L
        )

        assertTrue(screen is AgentFaceScreenContent.Drive)
        val drive = screen as AgentFaceScreenContent.Drive
        val text = AgentFaceScreenText.drive(
            payload = drive.payload,
            presentation = drive.presentation,
            status = status,
            nowMs = 100_000L
        )

        assertEquals("", text.statusText)
        assertFalse(text.headlineText.contains("RAIN"))
    }

    @Test
    fun dynamicScreenKeepsAgentContentOverStressWithoutAuditFooter() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            stressFields = StatusStressFields(
                stressScore = 84,
                stressLevel = "high",
                stressConfidence = 0.86,
                stressDisplayable = true,
                stressAtMs = 99_000L
            )
        )
        val payload = priorityHundredAgentPayload()
        val screen = AgentFaceScreenSelector.select(
            status = status,
            payload = payload,
            nowMs = 100_000L
        )

        assertTrue(screen is AgentFaceScreenContent.Dynamic)
        val dynamic = screen as AgentFaceScreenContent.Dynamic
        val text = AgentFaceScreenText.dynamic(
            state = dynamic.state,
            presentation = dynamic.presentation,
            payload = payload,
            status = status,
            nowMs = 100_000L
        )

        assertEquals("agent_commute", dynamic.state.mode)
        assertEquals("", text.statusText)
        assertTrue(text.messageText.contains("Use train entrance"))
    }

    @Test
    fun driveScreenTextUsesSelectedWatchfaceLinesInsteadOfFallbackPayloadCopy() {
        val status = ClawHarkStatus(recording = true, pendingChunks = 0)
        val payload = AgentFacePayload(
            headline = "Hidden fallback",
            message = "This should stay in detail audit only.",
            priority = "80",
            updatedAtMs = 99_000L,
            watchFaceLines = listOf(
                "Leave now",
                "Rain starts soon",
                "Take umbrella"
            )
        )
        val screen = AgentFaceScreenSelector.select(
            status = status,
            payload = payload,
            nowMs = 100_000L
        )

        assertTrue(screen is AgentFaceScreenContent.Drive)
        val drive = screen as AgentFaceScreenContent.Drive
        val text = AgentFaceScreenText.drive(
            payload = drive.payload,
            presentation = drive.presentation,
            status = status,
            nowMs = 100_000L
        )

        assertEquals("Leave now", text.headlineText)
        assertEquals("Rain starts soon\nTake umbrella", text.messageText)
        assertEquals("", text.itemsText)
        assertFalse(text.headlineText.contains("Hidden fallback"))
        assertFalse(text.messageText.contains("This should stay"))
    }

    @Test
    fun driveScreenVisibleTextUsesSelectedPresentationInsteadOfHiddenLocalStatus() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 101.0,
                heartRateAtMs = 99_000L
            )
        )
        val payload = AgentFacePayload(
            headline = "Focus block",
            message = "Choose the next concrete action.",
            priority = "80",
            priorityReason = "Hourly planning item still relevant",
            feedbackKey = "focus-root-80",
            updatedAtMs = 99_000L,
            watchFaceLines = listOf(
                "Focus block",
                "Choose next action",
                "Send one reply"
            )
        )
        val screen = AgentFaceScreenSelector.select(
            status = status,
            payload = payload,
            nowMs = 100_000L
        )

        assertTrue(screen is AgentFaceScreenContent.Drive)
        val drive = screen as AgentFaceScreenContent.Drive
        val text = AgentFaceScreenText.drive(
            payload = drive.payload,
            presentation = drive.presentation,
            status = status,
            nowMs = 100_000L
        )

        assertEquals("", text.statusText)
        assertFalse(text.statusText.contains("HR 101"))
        assertFalse(text.statusText.contains("Heart rate up"))
    }

    @Test
    fun expiredDrivePayloadStillShowsAgentCopyInsteadOfStaleStressStatus() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            stressFields = StatusStressFields(
                stressScore = 84,
                stressLevel = "high",
                stressConfidence = 0.86,
                stressDisplayable = false,
                stressDisplayState = "stale",
                stressAtMs = 99_000L,
                stressDisplayBlockers = listOf("stale")
            )
        )
        val payload = AgentFacePayload(
            headline = "Focus block",
            message = "Choose the next concrete action.",
            mode = "focus",
            priority = "80",
            priorityReason = "Hourly planning item still relevant",
            feedbackKey = "focus-root-80",
            updatedAtMs = 50_000L,
            expiresAtMs = 60_000L,
            watchFaceLines = listOf(
                "Focus block",
                "Choose next action",
                "Send one reply"
            )
        )

        val screen = AgentFaceScreenSelector.select(
            status = status,
            payload = payload,
            nowMs = 100_000L
        )

        assertTrue(screen is AgentFaceScreenContent.Drive)
        val drive = screen as AgentFaceScreenContent.Drive
        val text = AgentFaceScreenText.drive(
            payload = drive.payload,
            presentation = drive.presentation,
            status = status,
            nowMs = 100_000L
        )

        assertEquals("Focus block", text.headlineText)
        assertEquals("Choose next action\nSend one reply", text.messageText)
        assertEquals("", text.statusText)
        assertEquals("", text.modeText)
        assertFalse(text.messageText.contains("stress", ignoreCase = true))
        assertFalse(text.messageText.contains("stale", ignoreCase = true))
    }

    @Test
    fun directDriveDetailFallbackUsesAgentDecisionPolicy() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 101.0,
                heartRateAtMs = 99_000L,
                heartRateSampleQuality = "accepted"
            )
        )
        val payload = AgentFacePayload(
            headline = "Focus block",
            message = "Choose the next concrete action.",
            priority = "80",
            priorityReason = "Hourly planning item still relevant",
            feedbackKey = "focus-root-80",
            updatedAtMs = 99_000L,
            watchFaceLines = listOf(
                "Focus block",
                "Choose next action",
                "Send one reply"
            )
        )

        val detail = AgentFaceScreenText.detailText(
            payload = payload,
            status = status,
            nowMs = 100_000L
        )

        assertTrue(detail.contains("Watch: Choose next action\nSend one reply"))
        assertTrue(detail.contains("Priority: root 80/80"))
        assertTrue(detail.contains("feedback focus-root-80"))
        assertTrue(detail.contains("Hourly planning item still relevant"))
        assertFalse(detail.contains("HR 101"))
        assertFalse(detail.contains("Drive:"))
    }

    @Test
    fun driveScreenDetailShowsAutoRootFeedbackKeyWhenCompanionOmitsExplicitKey() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 101.0,
                heartRateAtMs = 99_000L
            )
        )
        val payload = AgentFacePayload(
            headline = "Focus block",
            message = "Choose the next concrete action.",
            priority = "80",
            priorityReason = "Hourly planning item still relevant",
            updatedAtMs = 99_000L,
            watchFaceLines = listOf(
                "Focus block",
                "Choose next action",
                "Send one reply"
            )
        )
        val screen = AgentFaceScreenSelector.select(
            status = status,
            payload = payload,
            nowMs = 100_000L
        )

        assertTrue(screen is AgentFaceScreenContent.Drive)
        val drive = screen as AgentFaceScreenContent.Drive
        val text = AgentFaceScreenText.drive(
            payload = drive.payload,
            presentation = drive.presentation,
            status = status,
            nowMs = 100_000L
        )

        assertEquals("", text.statusText)
        val detail = AgentFaceScreenText.detailText(
            payload = drive.payload,
            status = status,
            nowMs = 100_000L,
            selectedPresentation = drive.presentation
        )
        assertTrue(detail.contains("Priority: root 80/80 \u00b7 agent_drive"))
        assertTrue(detail.contains("auto feedback auto-root-"))
        assertFalse(detail.contains("feedback null"))
    }

    @Test
    fun dynamicScreenStatusExplainsRootPriorityTieLostToLocalHr() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = true,
                heartRateBpm = 110.0,
                heartRateAtMs = 99_000L
            )
        )
        val payload = AgentFacePayload(
            headline = "Leave now",
            message = "This urgent root context ties local high HR.",
            priority = "urgent",
            priorityReason = "Urgent root context ties local high HR",
            feedbackKey = "urgent-root-tie",
            updatedAtMs = 99_000L,
            watchFaceLines = listOf(
                "Leave now",
                "Use train entrance",
                "Platform 2"
            )
        )
        val screen = AgentFaceScreenSelector.select(
            status = status,
            payload = payload,
            nowMs = 100_000L
        )

        assertTrue(screen is AgentFaceScreenContent.Drive)
        val drive = screen as AgentFaceScreenContent.Drive
        val text = AgentFaceScreenText.drive(
            payload = drive.payload,
            presentation = drive.presentation,
            status = status,
            nowMs = 100_000L
        )

        assertEquals("agent_drive", drive.presentation.mode)
        assertEquals("Leave now", text.headlineText)
        assertEquals("", text.statusText)
        assertTrue(text.messageText.contains("Use train entrance"))
    }

    @Test
    fun dynamicScreenTextUsesSelectedWatchfaceLinesInsteadOfFallbackDynamicCopy() {
        val screen = AgentFaceScreenSelector.select(
            status = ClawHarkStatus(recording = true, pendingChunks = 0),
            payload = priorityHundredAgentPayload(),
            nowMs = 100_000L
        )

        assertTrue(screen is AgentFaceScreenContent.Dynamic)
        val dynamic = screen as AgentFaceScreenContent.Dynamic
        val text = AgentFaceScreenText.dynamic(
            state = dynamic.state,
            presentation = dynamic.presentation,
            payload = priorityHundredAgentPayload(),
            status = ClawHarkStatus(recording = true, pendingChunks = 0),
            nowMs = 100_000L
        )

        assertEquals("LEAVE", text.headlineText)
        assertEquals("Leave now\nUse train entrance\nPlatform 2", text.messageText)
        assertEquals("", text.statusText)
        assertFalse(text.messageText.contains("Use the train entrance."))
    }

    @Test
    fun dynamicScreenDetailShowsAutoDynamicFeedbackKeyWhenCompanionOmitsExplicitKey() {
        val status = ClawHarkStatus(recording = true, pendingChunks = 0)
        val payload = AgentFacePayload(
            headline = "Leave now",
            message = "Use the train entrance.",
            updatedAtMs = 99_000L,
            dynamicContext = AgentFaceDynamicContext(
                mode = "commute",
                largeText = "LEAVE",
                headline = "Leave now",
                message = "Use the train entrance.",
                priority = 100,
                priorityReason = "calendar departure",
                watchFaceLines = listOf(
                    "Leave now",
                    "Use train entrance",
                    "Platform 2"
                )
            )
        )
        val screen = AgentFaceScreenSelector.select(
            status = status,
            payload = payload,
            nowMs = 100_000L
        )

        assertTrue(screen is AgentFaceScreenContent.Dynamic)
        val dynamic = screen as AgentFaceScreenContent.Dynamic
        val text = AgentFaceScreenText.dynamic(
            state = dynamic.state,
            presentation = dynamic.presentation,
            payload = payload,
            status = status,
            nowMs = 100_000L
        )

        assertEquals("", text.statusText)
    }

    @Test
    fun minimalDynamicScreenTextKeepsCuratedMissingHrFooter() {
        val screen = AgentFaceScreenSelector.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                movementFields = StatusMovementFields(
                    exerciseType = "BIKING",
                    activityAtMs = 99_000L
                )
            ),
            payload = AgentFacePayload.EMPTY,
            nowMs = 100_000L
        )

        assertTrue(screen is AgentFaceScreenContent.Dynamic)
        val dynamic = screen as AgentFaceScreenContent.Dynamic
        val text = AgentFaceScreenText.dynamic(
            state = dynamic.state,
            presentation = dynamic.presentation
        )

        assertEquals("biking_hr", dynamic.state.mode)
        assertEquals("Z2 --", text.headlineText)
        assertEquals("Target Z2 120-140\nHR waiting", text.messageText)
        assertFalse(text.messageText.contains("Biking"))
    }

    private fun priorityHundredAgentPayload(): AgentFacePayload {
        return AgentFacePayload(
            headline = "Leave now",
            message = "Use the train entrance.",
            updatedAtMs = 99_000L,
            dynamicContext = AgentFaceDynamicContext(
                mode = "commute",
                largeText = "LEAVE",
                headline = "Leave now",
                message = "Use the train entrance.",
                priority = 100,
                priorityReason = "calendar departure",
                feedbackKey = "commute_departure_0742",
                watchFaceLines = listOf(
                    "Leave now",
                    "Use train entrance",
                    "Platform 2"
                )
            )
        )
    }
}
