package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ComplicationRefreshPolicyTest {
    @Test
    fun firstRequestRefreshesImmediately() {
        assertTrue(
            ComplicationRefreshPolicy.shouldRequestUpdate(
                signature = "center-a",
                lastSignature = null,
                atMs = 1_000L,
                lastAtMs = 0L,
                minIntervalMs = 15_000L,
                keepAliveMs = 60_000L
            )
        )
    }

    @Test
    fun stableSignatureBeforeKeepAliveDoesNotRefresh() {
        assertFalse(
            ComplicationRefreshPolicy.shouldRequestUpdate(
                signature = "center-a",
                lastSignature = "center-a",
                atMs = 10_000L,
                lastAtMs = 1_000L,
                minIntervalMs = 15_000L,
                keepAliveMs = 60_000L
            )
        )
    }

    @Test
    fun changedSignatureRefreshesAfterMinimumInterval() {
        assertTrue(
            ComplicationRefreshPolicy.shouldRequestUpdate(
                signature = "center-b",
                lastSignature = "center-a",
                atMs = 16_000L,
                lastAtMs = 1_000L,
                minIntervalMs = 15_000L,
                keepAliveMs = 60_000L
            )
        )
    }

    @Test
    fun changedSignatureBeforeMinimumIntervalDoesNotRefresh() {
        assertFalse(
            ComplicationRefreshPolicy.shouldRequestUpdate(
                signature = "center-b",
                lastSignature = "center-a",
                atMs = 10_000L,
                lastAtMs = 1_000L,
                minIntervalMs = 15_000L,
                keepAliveMs = 60_000L
            )
        )
    }

    @Test
    fun urgentChangedSignatureRefreshesBeforeMinimumInterval() {
        assertTrue(
            ComplicationRefreshPolicy.shouldRequestUpdate(
                signature = "heart-rate-high",
                lastSignature = "agent-drive",
                atMs = 3_000L,
                lastAtMs = 1_000L,
                minIntervalMs = 15_000L,
                keepAliveMs = 60_000L,
                urgentSignatureChange = true
            )
        )
    }

    @Test
    fun stableUrgentSignatureStillWaitsForKeepAlive() {
        assertFalse(
            ComplicationRefreshPolicy.shouldRequestUpdate(
                signature = "heart-rate-high",
                lastSignature = "heart-rate-high",
                atMs = 3_000L,
                lastAtMs = 1_000L,
                minIntervalMs = 15_000L,
                keepAliveMs = 60_000L,
                urgentSignatureChange = true
            )
        )
    }

    @Test
    fun keepAliveRefreshesEvenWhenSignatureIsStable() {
        assertTrue(
            ComplicationRefreshPolicy.shouldRequestUpdate(
                signature = "center-a",
                lastSignature = "center-a",
                atMs = 61_000L,
                lastAtMs = 1_000L,
                minIntervalMs = 15_000L,
                keepAliveMs = 60_000L
            )
        )
    }

    @Test
    fun clockRollbackRefreshesInsteadOfKeepingStaleFaceState() {
        assertTrue(
            ComplicationRefreshPolicy.shouldRequestUpdate(
                signature = "agent-drive",
                lastSignature = "agent-drive",
                atMs = 500L,
                lastAtMs = 60_000L,
                minIntervalMs = 15_000L,
                keepAliveMs = 60_000L
            )
        )
    }

    @Test
    fun heartRateSignatureTracksVisibleComplicationText() {
        val hr80 = HeartRatePresentationState(
            label = "HR 80",
            title = "Measure HR",
            contentDescription = "HR 80 Measure HR",
            freshBpm = 79.6
        )
        val stillHr80 = hr80.copy(freshBpm = 80.4)
        val hr81 = HeartRatePresentationState(
            label = "HR 81",
            title = "Measure HR",
            contentDescription = "HR 81 Measure HR",
            freshBpm = 80.6
        )

        assertEquals(
            ComplicationRefreshPolicy.heartRateSignature(hr80),
            ComplicationRefreshPolicy.heartRateSignature(stillHr80)
        )
        assertNotEquals(
            ComplicationRefreshPolicy.heartRateSignature(hr80),
            ComplicationRefreshPolicy.heartRateSignature(hr81)
        )

        val visibleDiagnostic = HeartRatePresentationState(
            label = "HR --",
            title = "HR invalid",
            contentDescription = "HR -- HR invalid",
            freshBpm = null,
            visibleText = "HR invalid"
        )
        assertNotEquals(
            ComplicationRefreshPolicy.heartRateSignature(visibleDiagnostic),
            ComplicationRefreshPolicy.heartRateSignature(visibleDiagnostic.copy(visibleText = "HR --"))
        )
    }

    @Test
    fun heartRateSignatureTracksFreshSampleMinuteForRegularRefreshes() {
        val hr86 = HeartRatePresentationState(
            label = "HR 86",
            title = "Measure HR",
            contentDescription = "HR 86 Measure HR",
            freshBpm = 86.2
        )
        val firstMinute = ComplicationRefreshPolicy.heartRateSignature(hr86, sampleAtMs = 60_000L)
        val sameMinute = ComplicationRefreshPolicy.heartRateSignature(hr86, sampleAtMs = 119_000L)
        val nextMinute = ComplicationRefreshPolicy.heartRateSignature(hr86, sampleAtMs = 120_000L)

        assertEquals(firstMinute, sameMinute)
        assertNotEquals(firstMinute, nextMinute)
        assertTrue(
            ComplicationRefreshPolicy.shouldRequestUpdate(
                signature = nextMinute,
                lastSignature = firstMinute,
                atMs = 121_000L,
                lastAtMs = 60_000L,
                minIntervalMs = RecorderBatteryLifePolicy.HEART_RATE_COMPLICATION_REFRESH_MIN_MS,
                keepAliveMs = RecorderBatteryLifePolicy.HEART_RATE_COMPLICATION_REFRESH_KEEPALIVE_MS
            )
        )
    }

    @Test
    fun stressSignatureTracksFreshSampleMinuteForRegularRefreshes() {
        fun status(stressAtMs: Long) = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            stressFields = StatusStressFields(
                stressScore = 67,
                stressAvailable = true,
                stressConfidence = 0.82,
                stressDisplayable = true,
                stressAtMs = stressAtMs,
                stressLabel = "Elevated stress 67",
                stressShortText = "STR 67"
            )
        )

        val firstMinute = ComplicationRefreshPolicy.stressSignature(status(60_000L), nowMs = 121_000L)
        val sameMinute = ComplicationRefreshPolicy.stressSignature(status(119_000L), nowMs = 121_000L)
        val nextMinute = ComplicationRefreshPolicy.stressSignature(status(120_000L), nowMs = 121_000L)

        assertEquals(firstMinute, sameMinute)
        assertNotEquals(firstMinute, nextMinute)
        assertTrue(
            ComplicationRefreshPolicy.shouldRequestUpdate(
                signature = nextMinute,
                lastSignature = firstMinute,
                atMs = 121_000L,
                lastAtMs = 60_000L,
                minIntervalMs = RecorderBatteryLifePolicy.HEALTH_PRESENTATION_REFRESH_MIN_MS,
                keepAliveMs = RecorderBatteryLifePolicy.HEALTH_PRESENTATION_REFRESH_KEEPALIVE_MS
            )
        )
    }

    @Test
    fun stressRecoveryFromUnavailableRefreshesImmediately() {
        val recovered = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            stressFields = StatusStressFields(
                stressScore = 64,
                stressAvailable = true,
                stressConfidence = 0.64,
                stressDisplayable = false,
                stressAtMs = 99_000L,
                stressShortText = "STR 64"
            )
        )

        assertTrue(
            ComplicationRefreshPolicy.isImmediateStressSignatureChange(
                status = recovered,
                lastSignature = "STR --|Stress unknown|||unavailable|",
                nowMs = 100_000L
            )
        )
        assertTrue(
            ComplicationRefreshPolicy.shouldRequestUpdate(
                signature = ComplicationRefreshPolicy.stressSignature(recovered, nowMs = 100_000L),
                lastSignature = "STR --|Stress unknown|||unavailable|",
                atMs = 100_000L,
                lastAtMs = 99_000L,
                minIntervalMs = RecorderBatteryLifePolicy.HEALTH_PRESENTATION_REFRESH_MIN_MS,
                keepAliveMs = RecorderBatteryLifePolicy.HEALTH_PRESENTATION_REFRESH_KEEPALIVE_MS,
                urgentSignatureChange = ComplicationRefreshPolicy.isImmediateStressSignatureChange(
                    status = recovered,
                    lastSignature = "STR --|Stress unknown|||unavailable|",
                    nowMs = 100_000L
                )
            )
        )
    }

    @Test
    fun urgentHeartRatePresentationIncludesAttentionHrAndBadSignalDiagnostics() {
        assertFalse(
            ComplicationRefreshPolicy.isUrgentHeartRatePresentation(
                HeartRatePresentationState(
                    label = "HR 99",
                    title = "Measure HR",
                    contentDescription = "HR 99 Measure HR",
                    freshBpm = 99.4
                )
            )
        )
        assertTrue(
            ComplicationRefreshPolicy.isUrgentHeartRatePresentation(
                HeartRatePresentationState(
                    label = "HR 100",
                    title = "Measure HR",
                    contentDescription = "HR 100 Measure HR",
                    freshBpm = 99.6
                )
            )
        )
        assertTrue(
            ComplicationRefreshPolicy.isUrgentHeartRatePresentation(
                HeartRatePresentationState(
                    label = "HR --",
                    title = "No contact",
                    contentDescription = "HR -- No contact",
                    freshBpm = null
                )
            )
        )
        assertTrue(
            ComplicationRefreshPolicy.isUrgentHeartRatePresentation(
                HeartRatePresentationState(
                    label = "HR --",
                    title = "HR low accuracy",
                    contentDescription = "HR -- HR low accuracy",
                    freshBpm = null
                )
            )
        )
    }

    @Test
    fun urgentHeartRateSignatureChangeRefreshesBeforeMinimumInterval() {
        assertTrue(
            ComplicationRefreshPolicy.shouldRequestUpdate(
                signature = "HR 101|Measure HR|HR 101 Measure HR",
                lastSignature = "HR 99|Measure HR|HR 99 Measure HR",
                atMs = 2_000L,
                lastAtMs = 1_000L,
                minIntervalMs = 3_000L,
                keepAliveMs = 30_000L,
                urgentSignatureChange = true
            )
        )
    }

    @Test
    fun firstFreshHeartRateAfterWaitingRefreshesBeforeMinimumInterval() {
        val waiting = HeartRatePresentationState(
            label = "HR --",
            title = "HR waiting",
            contentDescription = "HR -- HR waiting",
            freshBpm = null
        )
        val freshLow = HeartRatePresentationState(
            label = "HR 72",
            title = "Measure HR",
            contentDescription = "HR 72 Measure HR",
            freshBpm = 72.0
        )

        assertTrue(
            ComplicationRefreshPolicy.isImmediateHeartRateSignatureChange(
                presentation = freshLow,
                lastSignature = ComplicationRefreshPolicy.heartRateSignature(waiting)
            )
        )
        assertTrue(
            ComplicationRefreshPolicy.shouldRequestUpdate(
                signature = ComplicationRefreshPolicy.heartRateSignature(freshLow),
                lastSignature = ComplicationRefreshPolicy.heartRateSignature(waiting),
                atMs = 2_000L,
                lastAtMs = 1_000L,
                minIntervalMs = 3_000L,
                keepAliveMs = 30_000L,
                urgentSignatureChange = ComplicationRefreshPolicy.isImmediateHeartRateSignatureChange(
                    presentation = freshLow,
                    lastSignature = ComplicationRefreshPolicy.heartRateSignature(waiting)
                )
            )
        )
    }

    @Test
    fun lowHeartRateChangeAfterFreshHeartRateStillRespectsMinimumInterval() {
        val hr72 = HeartRatePresentationState(
            label = "HR 72",
            title = "Measure HR",
            contentDescription = "HR 72 Measure HR",
            freshBpm = 72.0
        )
        val hr73 = HeartRatePresentationState(
            label = "HR 73",
            title = "Measure HR",
            contentDescription = "HR 73 Measure HR",
            freshBpm = 73.0
        )

        assertFalse(
            ComplicationRefreshPolicy.isImmediateHeartRateSignatureChange(
                presentation = hr73,
                lastSignature = ComplicationRefreshPolicy.heartRateSignature(hr72)
            )
        )
        assertFalse(
            ComplicationRefreshPolicy.shouldRequestUpdate(
                signature = ComplicationRefreshPolicy.heartRateSignature(hr73),
                lastSignature = ComplicationRefreshPolicy.heartRateSignature(hr72),
                atMs = 2_000L,
                lastAtMs = 1_000L,
                minIntervalMs = 3_000L,
                keepAliveMs = 30_000L,
                urgentSignatureChange = ComplicationRefreshPolicy.isImmediateHeartRateSignatureChange(
                    presentation = hr73,
                    lastSignature = ComplicationRefreshPolicy.heartRateSignature(hr72)
                )
            )
        )
    }

    @Test
    fun staleHeartRateDiagnosticRefreshesBeforeMinimumInterval() {
        val stale = HeartRatePresentationState(
            label = "HR --",
            title = "HR stale",
            contentDescription = "HR -- HR stale",
            freshBpm = null,
            visibleText = "HR stale"
        )

        assertTrue(ComplicationRefreshPolicy.isUrgentHeartRatePresentation(stale))
        assertTrue(
            ComplicationRefreshPolicy.isImmediateHeartRateSignatureChange(
                presentation = stale,
                lastSignature = "HR 72|HR 72|Measure HR|HR 72 Measure HR"
            )
        )
    }

    @Test
    fun urgentCenterPresentationIncludesHealthAndRecorderTakeovers() {
        assertFalse(
            ComplicationRefreshPolicy.isUrgentCenterPresentation(
                ClawHarkPresentation(
                    mode = "agent_drive",
                    title = "Focus",
                    shortText = "Focus",
                    detailText = "Open the draft",
                    rangeValue = 50f,
                    warning = false
                )
            )
        )

        assertTrue(
            ComplicationRefreshPolicy.isUrgentCenterPresentation(
                ClawHarkPresentation(
                    mode = "heart_rate_high",
                    title = "HR 116",
                    shortText = "HR 116",
                    detailText = "Heart rate high",
                    rangeValue = 90f,
                    warning = false
                )
            )
        )
        assertTrue(
            ComplicationRefreshPolicy.isUrgentCenterPresentation(
                ClawHarkPresentation(
                    mode = "hrv_suppressed",
                    title = "HRV 16",
                    shortText = "HRV 16",
                    detailText = "HRV very low",
                    rangeValue = 68f,
                    warning = false
                )
            )
        )
        assertTrue(
            ComplicationRefreshPolicy.isUrgentCenterPresentation(
                ClawHarkPresentation(
                    mode = "hrv_recent_drop",
                    title = "HRV 45",
                    shortText = "HRV 45",
                    detailText = "HRV dropped",
                    rangeValue = 76f,
                    warning = false
                )
            )
        )
        assertTrue(
            ComplicationRefreshPolicy.isUrgentCenterPresentation(
                ClawHarkPresentation(
                    mode = "stress_elevated",
                    title = "STR 64",
                    shortText = "STR 64",
                    detailText = "HRV stress rising",
                    rangeValue = 64f,
                    warning = false
                )
            )
        )
        assertTrue(
            ComplicationRefreshPolicy.isUrgentCenterPresentation(
                ClawHarkPresentation(
                    mode = "stress_mixed_hrv_high",
                    title = "HRV MIX",
                    shortText = "HRV MIX",
                    detailText = "HRV strain, HR calm",
                    rangeValue = 72f,
                    warning = false
                )
            )
        )
        assertTrue(
            ComplicationRefreshPolicy.isUrgentCenterPresentation(
                ClawHarkPresentation(
                    mode = "hr_hrv_strain",
                    title = "STRAIN",
                    shortText = "STRAIN",
                    detailText = "HR up + HRV down\nHR 96 (+28 vs 5m)\nHRV 42 (-50% vs 5m)",
                    rangeValue = 76f,
                    warning = false
                )
            )
        )
        assertTrue(
            ComplicationRefreshPolicy.shouldRequestUpdate(
                signature = "hr_hrv_strain|STRAIN|STRAIN|HR up + HRV down",
                lastSignature = "agent_drive|Focus|Focus|Call Alex",
                atMs = 3_000L,
                lastAtMs = 1_000L,
                minIntervalMs = 15_000L,
                keepAliveMs = 60_000L,
                urgentSignatureChange = ComplicationRefreshPolicy.isUrgentCenterPresentation(
                    ClawHarkPresentation(
                        mode = "hr_hrv_strain",
                        title = "STRAIN",
                        shortText = "STRAIN",
                        detailText = "HR up + HRV down\nHR 96 (+28 vs 5m)\nHRV 42 (-50% vs 5m)",
                        rangeValue = 76f,
                        warning = false
                    )
                )
            )
        )
        assertTrue(
            ComplicationRefreshPolicy.isUrgentCenterPresentation(
                ClawHarkPresentation(
                    mode = "mic_rearm_required",
                    title = "Mic muted",
                    shortText = "MIC",
                    detailText = "Foreground re-arm needed",
                    rangeValue = 95f,
                    warning = true
                )
            )
        )
        assertTrue(
            ComplicationRefreshPolicy.isUrgentCenterPresentation(
                ClawHarkPresentation(
                    mode = "mic_inactive",
                    title = "Mic inactive",
                    shortText = "MIC?",
                    detailText = "Hardware mic not active",
                    rangeValue = 92f,
                    warning = false
                )
            )
        )
        assertFalse(
            ComplicationRefreshPolicy.isUrgentCenterPresentation(
                ClawHarkPresentation(
                    mode = "battery_low",
                    title = "BAT 12%",
                    shortText = "BAT 12%",
                    detailText = "Charge soon",
                    rangeValue = 88f,
                    warning = false
                )
            )
        )
    }
}
