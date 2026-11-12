package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HeartRatePresentationTest {
    @Test
    fun freshAcceptedMeasureHeartRateIsShown() {
        val presentation = HeartRatePresentation.select(
            status(
                heartRateAvailable = true,
                heartRateBpm = 78.4,
                heartRateAtMs = 99_000L,
                heartRateSource = "health_services_measure"
            ),
            nowMs = 100_000L
        )

        assertEquals("HR 78", presentation.label)
        assertEquals("HR 78", presentation.visibleText)
        assertEquals("Measure HR", presentation.title)
        assertEquals("HR 78 Measure HR", presentation.contentDescription)
        assertEquals(78.4, presentation.freshBpm!!, 0.001)
        assertEquals("accepted", presentation.state)
        assertNull(presentation.reason)
    }

    @Test
    fun freshAcceptedHeartRateIsShownWhenAvailabilityDiagnosticIsWaiting() {
        val presentation = HeartRatePresentation.select(
            status(
                heartRateAvailable = false,
                heartRateBpm = 101.2,
                heartRateAtMs = 99_000L,
                heartRateSource = "health_services_measure",
                heartRateAvailabilitySource = "sensor_type_heart_rate",
                heartRateAvailabilityReason = "waiting for heart-rate samples"
            ),
            nowMs = 100_000L
        )

        assertEquals("HR 101", presentation.label)
        assertEquals("Measure HR", presentation.title)
        assertEquals("HR 101 Measure HR", presentation.contentDescription)
        assertEquals(101.2, presentation.freshBpm!!, 0.001)
    }

    @Test
    fun freshAcceptedHeartRateWithoutSourceShowsSourceMissingAudit() {
        val presentation = HeartRatePresentation.select(
            status(
                heartRateAvailable = true,
                heartRateBpm = 83.2,
                heartRateAtMs = 99_000L
            ),
            nowMs = 100_000L
        )

        assertEquals("HR 83", presentation.label)
        assertEquals("HR 83", presentation.visibleText)
        assertEquals("HR source missing", presentation.title)
        assertEquals("HR 83 HR source missing", presentation.contentDescription)
        assertEquals(83.2, presentation.freshBpm!!, 0.001)
        assertEquals("accepted", presentation.state)
        assertNull(presentation.reason)
    }

    @Test
    fun staleHeartRateIsNotShownAsCurrent() {
        val presentation = HeartRatePresentation.select(
            status(
                heartRateAvailable = true,
                heartRateBpm = 104.0,
                heartRateAtMs = 100_000L,
                heartRateSource = "health_services_measure"
            ),
            nowMs = 400_000L
        )

        assertEquals("HR --", presentation.label)
        assertEquals("HR stale", presentation.visibleText)
        assertEquals("HR stale", presentation.title)
        assertNull(presentation.freshBpm)
        assertEquals("stale", presentation.state)
        assertEquals("stale_sample", presentation.reason)
    }

    @Test
    fun futureHeartRateTimestampShowsTimestampDiagnostic() {
        val presentation = HeartRatePresentation.select(
            status(
                heartRateAvailable = true,
                heartRateBpm = 104.0,
                heartRateAtMs = 105_000L,
                heartRateSource = "health_services_measure"
            ),
            nowMs = 100_000L
        )

        assertEquals("HR --", presentation.label)
        assertEquals("HR timestamp", presentation.visibleText)
        assertEquals("HR timestamp", presentation.title)
        assertEquals("HR -- HR timestamp", presentation.contentDescription)
        assertNull(presentation.freshBpm)
        assertEquals("timestamp", presentation.state)
        assertEquals("future_timestamp", presentation.reason)
    }

    @Test
    fun futureHeartRateTimestampBeatsFreshRejectedDiagnostic() {
        val presentation = HeartRatePresentation.select(
            status(
                heartRateAvailable = true,
                heartRateBpm = 104.0,
                heartRateAtMs = 105_000L,
                heartRateSource = "health_services_measure",
                heartRateRejectedReason = "low_accuracy",
                heartRateRejectedAtMs = 99_500L
            ),
            nowMs = 100_000L
        )

        assertEquals("HR --", presentation.label)
        assertEquals("HR timestamp", presentation.visibleText)
        assertEquals("HR timestamp", presentation.title)
        assertEquals("HR -- HR timestamp", presentation.contentDescription)
        assertNull(presentation.freshBpm)
        assertEquals("timestamp", presentation.state)
        assertEquals("future_timestamp", presentation.reason)
    }

    @Test
    fun impossibleHeartRateIsNotShownAsCurrent() {
        val presentation = HeartRatePresentation.select(
            status(
                heartRateAvailable = true,
                heartRateBpm = 500.0,
                heartRateAtMs = 99_000L,
                heartRateSource = "health_services_measure"
            ),
            nowMs = 100_000L
        )

        assertEquals("HR --", presentation.label)
        assertEquals("HR invalid", presentation.visibleText)
        assertEquals("HR invalid", presentation.title)
        assertNull(presentation.freshBpm)
        assertEquals("invalid", presentation.state)
        assertEquals("invalid_value", presentation.reason)
    }

    @Test
    fun rejectedSampleQualityDoesNotShowPlausibleHeartRateAsCurrent() {
        val presentation = HeartRatePresentation.select(
            status(
                heartRateAvailable = true,
                heartRateBpm = 92.0,
                heartRateAtMs = 99_000L,
                heartRateSource = "health_services_measure",
                heartRateSampleQuality = "low_accuracy"
            ),
            nowMs = 100_000L
        )

        assertEquals("HR --", presentation.label)
        assertEquals("HR low accuracy", presentation.visibleText)
        assertEquals("HR low accuracy", presentation.title)
        assertNull(presentation.freshBpm)
        assertEquals("rejected", presentation.state)
        assertEquals("low_accuracy", presentation.reason)
    }

    @Test
    fun staleImpossibleHeartRateIsNotShownAsCurrentInvalidDiagnostic() {
        val presentation = HeartRatePresentation.select(
            status(
                heartRateAvailable = true,
                heartRateBpm = 500.0,
                heartRateAtMs = 100_000L,
                heartRateSource = "health_services_measure"
            ),
            nowMs = 400_000L
        )

        assertEquals("HR --", presentation.label)
        assertEquals("HR stale", presentation.visibleText)
        assertEquals("HR stale", presentation.title)
        assertEquals("HR -- HR stale", presentation.contentDescription)
        assertNull(presentation.freshBpm)
    }

    @Test
    fun missingTimestampImpossibleHeartRateFallsBackToAvailability() {
        val presentation = HeartRatePresentation.select(
            status(
                heartRateAvailable = true,
                heartRateBpm = 500.0,
                heartRateAtMs = 0L,
                heartRateSource = "health_services_measure"
            ),
            nowMs = 100_000L
        )

        assertEquals("HR --", presentation.label)
        assertEquals("HR --", presentation.visibleText)
        assertEquals("HR waiting", presentation.title)
        assertEquals("HR -- HR waiting", presentation.contentDescription)
        assertNull(presentation.freshBpm)
        assertEquals("waiting", presentation.state)
        assertEquals("waiting_for_sample", presentation.reason)
    }

    @Test
    fun freshRejectedNoContactDiagnosticBeatsWaitingCopy() {
        val presentation = HeartRatePresentation.select(
            status(
                heartRateAvailable = true,
                heartRateRejectedReason = "no_sensor_contact",
                heartRateRejectedAtMs = 99_000L
            ),
            nowMs = 100_000L
        )

        assertEquals("HR --", presentation.label)
        assertEquals("No contact", presentation.visibleText)
        assertEquals("No contact", presentation.title)
        assertNull(presentation.freshBpm)
        assertEquals("rejected", presentation.state)
        assertEquals("no_sensor_contact", presentation.reason)
    }

    @Test
    fun freshRejectedLowAccuracyDiagnosticBeatsWaitingCopy() {
        val presentation = HeartRatePresentation.select(
            status(
                heartRateAvailable = true,
                heartRateRejectedReason = "low_accuracy",
                heartRateRejectedAtMs = 99_000L
            ),
            nowMs = 100_000L
        )

        assertEquals("HR --", presentation.label)
        assertEquals("HR low accuracy", presentation.visibleText)
        assertEquals("HR low accuracy", presentation.title)
        assertEquals("HR -- HR low accuracy", presentation.contentDescription)
        assertNull(presentation.freshBpm)
        assertEquals("rejected", presentation.state)
        assertEquals("low_accuracy", presentation.reason)
    }

    @Test
    fun freshRejectedAbruptStepDiagnosticBeatsWaitingCopy() {
        val presentation = HeartRatePresentation.select(
            status(
                heartRateAvailable = true,
                heartRateRejectedReason = "abrupt_non_exercise_step",
                heartRateRejectedAtMs = 99_000L
            ),
            nowMs = 100_000L
        )

        assertEquals("HR --", presentation.label)
        assertEquals("HR artifact", presentation.visibleText)
        assertEquals("HR artifact", presentation.title)
        assertEquals("HR -- HR artifact", presentation.contentDescription)
        assertNull(presentation.freshBpm)
    }

    @Test
    fun freshReasonlessRejectedHeartRateValueBeatsWaitingCopy() {
        val presentation = HeartRatePresentation.select(
            status(
                heartRateAvailable = true,
                heartRateRejectedBpm = 158.0,
                heartRateRejectedAtMs = 99_000L
            ),
            nowMs = 100_000L
        )

        assertEquals("HR --", presentation.label)
        assertEquals("HR rejected", presentation.visibleText)
        assertEquals("HR rejected", presentation.title)
        assertEquals("HR -- HR rejected", presentation.contentDescription)
        assertNull(presentation.freshBpm)
        assertEquals("rejected", presentation.state)
        assertEquals("rejected_sample", presentation.reason)
    }

    @Test
    fun passiveAvailabilityUsesPassiveWaitingTitleWhenNoFreshHrExists() {
        val presentation = HeartRatePresentation.select(
            status(passiveHeartRateAvailable = true),
            nowMs = 100_000L
        )

        assertEquals("HR --", presentation.label)
        assertEquals("HR --", presentation.visibleText)
        assertEquals("Passive HR", presentation.title)
        assertNull(presentation.freshBpm)
        assertEquals("waiting", presentation.state)
        assertEquals("passive_heart_rate_available", presentation.reason)
    }

    @Test
    fun permissionAvailabilityReasonExplainsUnavailableHeartRate() {
        val presentation = HeartRatePresentation.select(
            status(
                heartRateAvailable = false,
                heartRateAvailabilitySource = "permission",
                heartRateAvailabilityReason = "READ_HEART_RATE missing",
                heartRateAvailabilityAtMs = 99_000L
            ),
            nowMs = 100_000L
        )

        assertEquals("HR --", presentation.label)
        assertEquals("HR permission", presentation.visibleText)
        assertEquals("HR permission", presentation.title)
        assertEquals("HR -- HR permission", presentation.contentDescription)
        assertNull(presentation.freshBpm)
        assertEquals("unavailable", presentation.state)
        assertEquals("read_heart_rate_missing", presentation.reason)
    }

    @Test
    fun offBodyAvailabilityReasonExplainsUnavailableHeartRate() {
        val presentation = HeartRatePresentation.select(
            status(
                heartRateAvailable = false,
                heartRateAvailabilitySource = "health_services",
                heartRateAvailabilityReason = "UNAVAILABLE_DEVICE_OFF_BODY",
                heartRateAvailabilityAtMs = 99_000L
            ),
            nowMs = 100_000L
        )

        assertEquals("HR --", presentation.label)
        assertEquals("Off wrist", presentation.visibleText)
        assertEquals("Off wrist", presentation.title)
        assertNull(presentation.freshBpm)
        assertEquals("unavailable", presentation.state)
        assertEquals("unavailable_device_off_body", presentation.reason)
    }

    @Test
    fun userTurnedOffHealthMonitoringShowsHrOffEvenWhenRowIsOld() {
        val presentation = HeartRatePresentation.select(
            status(
                heartRateAvailable = false,
                heartRateAvailabilitySource = RecorderBatteryLifePolicy.USER_HEALTH_MONITORING_OFF_SOURCE,
                heartRateAvailabilityReason = RecorderBatteryLifePolicy.USER_HEALTH_MONITORING_OFF_REASON,
                heartRateAvailabilityAtMs = 1_000L
            ),
            nowMs = 6L * 60 * 60 * 1000L
        )

        assertEquals("HR off", presentation.visibleText)
        assertEquals("HR off", presentation.title)
        assertNull(presentation.freshBpm)
    }

    @Test
    fun offBodyAvailabilityReasonSurvivesBetweenSparsePixelWatchCallbacks() {
        val presentation = HeartRatePresentation.select(
            status(
                heartRateAvailable = false,
                heartRateAvailabilitySource = "health_services_measure",
                heartRateAvailabilityReason = "UNAVAILABLE_DEVICE_OFF_BODY",
                heartRateAvailabilityAtMs = 100_000L
            ),
            nowMs = 230_000L
        )

        assertEquals("HR --", presentation.label)
        assertEquals("Off wrist", presentation.visibleText)
        assertEquals("Off wrist", presentation.title)
        assertEquals("HR -- Off wrist", presentation.contentDescription)
        assertNull(presentation.freshBpm)
        assertEquals("unavailable", presentation.state)
        assertEquals("unavailable_device_off_body", presentation.reason)
    }

    @Test
    fun passiveOffBodyAvailabilityReasonExplainsUnavailableHeartRate() {
        val presentation = HeartRatePresentation.select(
            status(
                heartRateAvailable = false,
                passiveHeartRateAvailable = false,
                heartRateAvailabilitySource = "health_services_measure",
                heartRateAvailabilityReason = "sample accepted",
                heartRateAvailabilityAtMs = 99_000L,
                passiveHeartRateAvailabilitySource = "health_services_passive",
                passiveHeartRateAvailabilityReason = "UNAVAILABLE_DEVICE_OFF_BODY",
                passiveHeartRateAvailabilityAtMs = 99_500L
            ),
            nowMs = 100_000L
        )

        assertEquals("HR --", presentation.label)
        assertEquals("Off wrist", presentation.visibleText)
        assertEquals("Off wrist", presentation.title)
        assertEquals("HR -- Off wrist", presentation.contentDescription)
        assertNull(presentation.freshBpm)
    }

    @Test
    fun freshPassiveOffBodyDiagnosticBeatsGenericMeasureWaiting() {
        val presentation = HeartRatePresentation.select(
            status(
                heartRateAvailable = true,
                heartRateAvailabilitySource = "health_services_measure",
                heartRateAvailabilityReason = "sample accepted",
                heartRateAvailabilityAtMs = 99_000L,
                passiveHeartRateAvailable = false,
                passiveHeartRateAvailabilitySource = "health_services_passive",
                passiveHeartRateAvailabilityReason = "UNAVAILABLE_DEVICE_OFF_BODY",
                passiveHeartRateAvailabilityAtMs = 99_500L
            ),
            nowMs = 100_000L
        )

        assertEquals("HR --", presentation.label)
        assertEquals("Off wrist", presentation.visibleText)
        assertEquals("Off wrist", presentation.title)
        assertEquals("HR -- Off wrist", presentation.contentDescription)
        assertNull(presentation.freshBpm)
    }

    @Test
    fun stalePassiveOffBodyDiagnosticDoesNotBeatGenericMeasureWaiting() {
        val presentation = HeartRatePresentation.select(
            status(
                heartRateAvailable = true,
                heartRateAvailabilitySource = "health_services_measure",
                heartRateAvailabilityReason = "sample accepted",
                heartRateAvailabilityAtMs = 799_000L,
                passiveHeartRateAvailable = false,
                passiveHeartRateAvailabilitySource = "health_services_passive",
                passiveHeartRateAvailabilityReason = "UNAVAILABLE_DEVICE_OFF_BODY",
                passiveHeartRateAvailabilityAtMs = 1_000L
            ),
            nowMs = 800_000L
        )

        assertEquals("HR --", presentation.label)
        assertEquals("HR --", presentation.visibleText)
        assertEquals("HR waiting", presentation.title)
        assertEquals("HR -- HR waiting", presentation.contentDescription)
        assertNull(presentation.freshBpm)
        assertEquals("waiting", presentation.state)
        assertEquals("waiting_for_sample", presentation.reason)
    }

    @Test
    fun rawSensorWaitingDoesNotBeatGenericMeasureWaiting() {
        val presentation = HeartRatePresentation.select(
            status(
                heartRateAvailable = true,
                heartRateAvailabilitySource = "sensor_type_heart_rate",
                heartRateAvailabilityReason = "waiting for heart-rate samples",
                heartRateAvailabilityAtMs = 99_000L
            ),
            nowMs = 100_000L
        )

        assertEquals("HR --", presentation.label)
        assertEquals("HR --", presentation.visibleText)
        assertEquals("HR waiting", presentation.title)
        assertEquals("HR -- HR waiting", presentation.contentDescription)
        assertNull(presentation.freshBpm)
    }

    @Test
    fun rawHeartRateSensorWaitingReasonExplainsUnavailableHeartRate() {
        val presentation = HeartRatePresentation.select(
            status(
                heartRateAvailable = false,
                heartRateAvailabilitySource = "sensor_type_heart_rate",
                heartRateAvailabilityReason = "waiting for heart-rate samples",
                heartRateAvailabilityAtMs = 99_000L
            ),
            nowMs = 100_000L
        )

        assertEquals("HR --", presentation.label)
        assertEquals("Sensor HR wait", presentation.visibleText)
        assertEquals("Sensor HR wait", presentation.title)
        assertEquals("HR -- Sensor HR wait", presentation.contentDescription)
        assertNull(presentation.freshBpm)
        assertEquals("waiting", presentation.state)
        assertEquals("waiting_for_heart_rate_samples", presentation.reason)
    }

    @Test
    fun tokenizedRawHeartRateSensorWaitingReasonExplainsUnavailableHeartRate() {
        val presentation = HeartRatePresentation.select(
            status(
                heartRateAvailable = false,
                heartRateAvailabilitySource = "sensor_type_heart_rate",
                heartRateAvailabilityReason = "waiting_for_heart_rate_samples",
                heartRateAvailabilityAtMs = 99_000L
            ),
            nowMs = 100_000L
        )

        assertEquals("HR --", presentation.label)
        assertEquals("Sensor HR wait", presentation.visibleText)
        assertEquals("Sensor HR wait", presentation.title)
        assertEquals("HR -- Sensor HR wait", presentation.contentDescription)
        assertNull(presentation.freshBpm)
        assertEquals("waiting", presentation.state)
        assertEquals("waiting_for_heart_rate_samples", presentation.reason)
    }

    @Test
    fun rawHeartRateSensorUnavailableReasonExplainsUnavailableHeartRate() {
        val presentation = HeartRatePresentation.select(
            status(
                heartRateAvailable = false,
                heartRateAvailabilitySource = "sensor_type_heart_rate",
                heartRateAvailabilityReason = "sensor unavailable",
                heartRateAvailabilityAtMs = 99_000L
            ),
            nowMs = 100_000L
        )

        assertEquals("HR --", presentation.label)
        assertEquals("Sensor HR off", presentation.visibleText)
        assertEquals("Sensor HR off", presentation.title)
        assertEquals("HR -- Sensor HR off", presentation.contentDescription)
        assertNull(presentation.freshBpm)
    }

    @Test
    fun tokenizedRawHeartRateSensorUnavailableReasonExplainsUnavailableHeartRate() {
        val presentation = HeartRatePresentation.select(
            status(
                heartRateAvailable = false,
                heartRateAvailabilitySource = "sensor_type_heart_rate",
                heartRateAvailabilityReason = "sensor_unavailable",
                heartRateAvailabilityAtMs = 99_000L
            ),
            nowMs = 100_000L
        )

        assertEquals("HR --", presentation.label)
        assertEquals("Sensor HR off", presentation.visibleText)
        assertEquals("Sensor HR off", presentation.title)
        assertEquals("HR -- Sensor HR off", presentation.contentDescription)
        assertNull(presentation.freshBpm)
        assertEquals("unavailable", presentation.state)
        assertEquals("sensor_unavailable", presentation.reason)
    }

    @Test
    fun rawHeartRateSensorRegistrationFailureExplainsUnavailableHeartRate() {
        val presentation = HeartRatePresentation.select(
            status(
                heartRateAvailable = false,
                heartRateAvailabilitySource = "sensor_type_heart_rate",
                heartRateAvailabilityReason = "registration failed",
                heartRateAvailabilityAtMs = 99_000L
            ),
            nowMs = 100_000L
        )

        assertEquals("HR --", presentation.label)
        assertEquals("Sensor HR fail", presentation.visibleText)
        assertEquals("Sensor HR fail", presentation.title)
        assertEquals("HR -- Sensor HR fail", presentation.contentDescription)
        assertNull(presentation.freshBpm)
        assertEquals("unavailable", presentation.state)
        assertEquals("registration_failed", presentation.reason)
    }

    @Test
    fun latestHealthUsesSamePresentationPolicy() {
        val presentation = HeartRatePresentation.select(
            HealthMetricsLatest(
                heartRateAvailable = true,
                heartRateBpm = 109.6,
                heartRateAtMs = 99_500L,
                heartRateSource = "health_services_passive"
            ),
            nowMs = 100_000L
        )

        assertEquals("HR 110", presentation.label)
        assertEquals("Passive HR", presentation.title)
        assertEquals(109.6, presentation.freshBpm!!, 0.001)
    }

    @Test
    fun heartbeatSensorFallbackHeartRateHasReadableSourceTitle() {
        val presentation = HeartRatePresentation.select(
            status(
                heartRateAvailable = true,
                heartRateBpm = 87.9,
                heartRateAtMs = 99_500L,
                heartRateSource = "sensor_type_heart_beat"
            ),
            nowMs = 100_000L
        )

        assertEquals("HR 88", presentation.label)
        assertEquals("Beat HR", presentation.title)
        assertEquals(87.9, presentation.freshBpm!!, 0.001)
    }

    @Test
    fun rawHeartRateSensorFallbackHeartRateHasReadableSourceTitle() {
        val presentation = HeartRatePresentation.select(
            status(
                heartRateAvailable = true,
                heartRateBpm = 87.9,
                heartRateAtMs = 99_500L,
                heartRateSource = "sensor_type_heart_rate"
            ),
            nowMs = 100_000L
        )

        assertEquals("HR 88", presentation.label)
        assertEquals("Sensor HR", presentation.title)
        assertEquals(87.9, presentation.freshBpm!!, 0.001)
    }

    private fun status(
        heartRateAvailable: Boolean = false,
        passiveHeartRateAvailable: Boolean = false,
        heartRateBpm: Double? = null,
        heartRateAtMs: Long = 0L,
        heartRateSource: String? = null,
        heartRateSampleQuality: String? = null,
        heartRateAvailabilitySource: String? = null,
        heartRateAvailabilityReason: String? = null,
        heartRateAvailabilityAtMs: Long = 0L,
        passiveHeartRateAvailabilitySource: String? = null,
        passiveHeartRateAvailabilityReason: String? = null,
        passiveHeartRateAvailabilityAtMs: Long = 0L,
        heartRateRejectedBpm: Double? = null,
        heartRateRejectedReason: String? = null,
        heartRateRejectedAtMs: Long = 0L
    ): ClawHarkStatus {
        return ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            heartRateFields = StatusHeartRateFields(
                heartRateAvailable = heartRateAvailable,
                passiveHeartRateAvailable = passiveHeartRateAvailable,
                heartRateBpm = heartRateBpm,
                heartRateAtMs = heartRateAtMs,
                heartRateSource = heartRateSource,
                heartRateSampleQuality = heartRateSampleQuality,
                heartRateAvailabilitySource = heartRateAvailabilitySource,
                heartRateAvailabilityReason = heartRateAvailabilityReason,
                heartRateAvailabilityAtMs = heartRateAvailabilityAtMs,
                heartRateRejectedBpm = heartRateRejectedBpm,
                heartRateRejectedReason = heartRateRejectedReason,
                heartRateRejectedAtMs = heartRateRejectedAtMs
            ),
            healthCapabilityFields = StatusHealthCapabilityFields(
                passiveHeartRateAvailabilitySource = passiveHeartRateAvailabilitySource,
                passiveHeartRateAvailabilityReason = passiveHeartRateAvailabilityReason,
                passiveHeartRateAvailabilityAtMs = passiveHeartRateAvailabilityAtMs
            )
        )
    }
}
