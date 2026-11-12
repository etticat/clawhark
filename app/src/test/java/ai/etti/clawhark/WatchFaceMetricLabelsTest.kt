package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class WatchFaceMetricLabelsTest {
    @Test
    fun freshHeartRateStressAndBatteryStayAsSeparateTopRowLabels() {
        val labels = WatchFaceMetricLabels.from(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 84
                ),
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 88.0,
                    heartRateAtMs = 99_000L
                ),
                stressFields = StatusStressFields(
                    stressScore = 64,
                    stressConfidence = 0.82,
                    stressShortText = "STR 64",
                    stressLabel = "Elevated stress 64",
                    stressDisplayable = true,
                    stressAtMs = 99_000L
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("HR 88", labels.heartRate)
        assertEquals("STR 64", labels.stress)
        assertEquals("BAT 84%", labels.battery)
    }

    @Test
    fun waitingHeartRateNeverFallsBackToZeroBpm() {
        val labels = WatchFaceMetricLabels.from(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 84
                ),
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("HR --", labels.heartRate)
        assertFalse(labels.heartRate.contains("0"))
        assertEquals("STR --", labels.stress)
        assertEquals("BAT 84%", labels.battery)
    }

    @Test
    fun bikingMiddleMetricShowsZoneInsteadOfStress() {
        val labels = WatchFaceMetricLabels.from(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 84
                ),
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 132.0,
                    heartRateAtMs = 99_000L
                ),
                movementFields = StatusMovementFields(
                    exerciseType = "BIKING",
                    activityAtMs = 98_000L
                ),
                stressFields = StatusStressFields(
                    stressScore = 88,
                    stressConfidence = 0.9,
                    stressDisplayable = true,
                    stressAtMs = 99_000L
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("HR 132", labels.heartRate)
        assertEquals("Z2 132", labels.stress)
        assertEquals("BAT 84%", labels.battery)
    }

    @Test
    fun reliableMovementKeepsLatestStressValueWithoutShowingMove() {
        val labels = WatchFaceMetricLabels.from(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 84
                ),
                movementFields = StatusMovementFields(
                    movementActive = true,
                    movementAtMs = 99_000L,
                    stepsPerMin = 42.0,
                    stepsPerMinAtMs = 99_000L
                ),
                stressFields = StatusStressFields(
                    stressScore = 88,
                    stressConfidence = 0.9,
                    stressDisplayable = true,
                    stressAtMs = 99_000L
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("STR 88!", labels.stress)
    }

    @Test
    fun summaryOnlyMovementDoesNotHideStressMetric() {
        val labels = WatchFaceMetricLabels.from(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 84
                ),
                movementFields = StatusMovementFields(
                    movementActive = true,
                    movementAtMs = 99_000L
                ),
                stressFields = StatusStressFields(
                    stressScore = 64,
                    stressConfidence = 0.9,
                    stressDisplayable = true,
                    stressAtMs = 99_000L
                )
            ),
            nowMs = 100_000L
        )

        assertEquals("STR 64", labels.stress)
    }

    @Test
    fun stressLabelUsesCanonicalShortTextAndUnknownFallback() {
        assertEquals(
            "STR --",
            WatchFaceMetricLabels.stress(
                ClawHarkStatus(recording = true, pendingChunks = 0),
                nowMs = 100_000L
            )
        )
        assertEquals(
            "STR 84!",
            WatchFaceMetricLabels.stress(
                ClawHarkStatus(
                    recording = true,
                    pendingChunks = 0,
                    stressFields = StatusStressFields(
                        stressScore = 84,
                        stressConfidence = 0.9,
                        stressShortText = "stale copy should not win",
                        stressDisplayable = true,
                        stressAtMs = 99_000L
                    )
                ),
                nowMs = 100_000L
            )
        )
    }

    @Test
    fun stressMetricShowsLatestStaleOrBlockedScores() {
        val staleStatus = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            stressFields = StatusStressFields(
                stressScore = 84,
                stressConfidence = 0.9,
                stressShortText = "STR 84!",
                stressDisplayable = true,
                stressAtMs = 99_000L
            )
        )
        val blockedStatus = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            stressFields = StatusStressFields(
                stressScore = 84,
                stressConfidence = 0.9,
                stressShortText = "STR 84!",
                stressDisplayable = false,
                stressAtMs = 199_000L,
                stressDisplayBlockers = listOf("hrv_only_sparse_short_window")
            )
        )

        assertEquals("STR 84!", WatchFaceMetricLabels.stress(staleStatus, nowMs = 260_001L))
        assertEquals("STR 84!", WatchFaceMetricLabels.stress(blockedStatus, nowMs = 200_000L))
    }

    @Test
    fun stressMetricShowsExplicitLatestScoreEvenWhenUnavailableForAlerts() {
        assertEquals(
            "STR 64",
            WatchFaceMetricLabels.stress(
                ClawHarkStatus(
                    recording = true,
                    pendingChunks = 0,
                    stressFields = StatusStressFields(
                        stressScore = 64,
                        stressAvailable = false,
                        stressConfidence = 0.54,
                        stressAtMs = 99_000L
                    )
                ),
                nowMs = 100_000L
            )
        )
    }

    @Test
    fun parsedStatusKeepsNumericStressTextEvenWhenUnavailableForAlerts() {
        val status = ClawHarkStatus.fromJson(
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
        )

        assertEquals(64, status.stressScore)
        assertFalse(status.stressAvailable)
        assertEquals("STR 64", status.stressShortText)
        assertEquals("STR 64", WatchFaceMetricLabels.stress(status, nowMs = 100_000L))
    }

    @Test
    fun stressMetricUsesRetainedDisplayTextWhenNumericScoreWasDropped() {
        assertEquals(
            "STR 64",
            WatchFaceMetricLabels.stress(
                ClawHarkStatus(
                    recording = true,
                    pendingChunks = 0,
                    stressFields = StatusStressFields(
                        stressAvailable = false,
                        stressConfidence = 0.64,
                        stressShortText = "STR 64",
                        stressAtMs = 99_000L
                    )
                ),
                nowMs = 260_001L
            )
        )
        assertEquals(
            "CALM",
            WatchFaceMetricLabels.stress(
                ClawHarkStatus(
                    recording = true,
                    pendingChunks = 0,
                    stressFields = StatusStressFields(
                        stressAvailable = false,
                        stressShortText = "CALM",
                        stressAtMs = 99_000L
                    )
                ),
                nowMs = 260_001L
            )
        )
    }

    @Test
    fun stressMetricUsesLatestStressLabelWhenScoreAndShortTextAreUnavailable() {
        assertEquals(
            "STR 64",
            WatchFaceMetricLabels.stress(
                ClawHarkStatus(
                    recording = true,
                    pendingChunks = 0,
                    stressFields = StatusStressFields(
                        stressAvailable = false,
                        stressShortText = "STR --",
                        stressLabel = "Elevated stress 64",
                        stressAtMs = 99_000L
                    )
                ),
                nowMs = 260_001L
            )
        )
    }

    @Test
    fun stressMetricAndStatusTextKeepNumericLatestScoreWhenConfidenceIsLow() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "recording": true,
              "pending_local_chunks": 0,
              "stress_available": true,
              "stress_score": 64,
              "stress_confidence": 0.10,
              "stress_displayable": false,
              "stress_short_text": "STR --",
              "stress_label": "Unknown stress 64 low conf",
              "stress_at_ms": 99000
            }
            """.trimIndent()
        )

        assertEquals("STR 64", status.stressShortText)
        assertEquals("STR 64", WatchFaceMetricLabels.stress(status, nowMs = 100_000L))
    }

    @Test
    fun batteryLabelShowsUnknownAndChargingStateExplicitly() {
        assertEquals(
            "BAT --",
            WatchFaceMetricLabels.battery(
                ClawHarkStatus(recording = true, pendingChunks = 0)
            )
        )
        assertEquals(
            "BAT 100% CHG",
            WatchFaceMetricLabels.battery(
                ClawHarkStatus(
                    recording = true,
                    pendingChunks = 0,
                    batteryFields = StatusBatteryFields(
                        batteryLevel = 100,
                        batteryCharging = true
                    )
                )
            )
        )
    }
}
