package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthSignalFreshnessTest {
    @Test
    fun defaultLatestDoesNotClaimHeartRateAvailableBeforeTrackingStarts() {
        val latest = HealthMetricsLatest()

        assertFalse(latest.heartRateAvailable)
        assertEquals("STR -- · HR -- · HRV unavailable · no sample", latest.toSummary(nowMs = 100_000L))
    }

    @Test
    fun freshnessRejectsMissingStaleAndFutureTimestamps() {
        assertFalse(HealthSignalFreshness.isHeartRateFresh(0L, nowMs = 100_000L))
        assertFalse(HealthSignalFreshness.isHeartRateFresh(1_000L, nowMs = 500_000L))
        assertFalse(HealthSignalFreshness.isHeartRateFresh(120_000L, nowMs = 100_000L))
        assertTrue(HealthSignalFreshness.isHeartRateFresh(99_000L, nowMs = 100_000L))
        assertTrue(HealthSignalFreshness.isExerciseContextFresh(100_000L, nowMs = 1_000_000L))
        assertFalse(HealthSignalFreshness.isExerciseContextFresh(100_000L, nowMs = 1_500_000L))
        assertTrue(HealthSignalFreshness.isActivityFresh(100_000L, nowMs = 1_500_000L))
        assertTrue(
            HealthSignalFreshness.hasFreshExerciseContext(
                activityState = "USER_ACTIVITY_PASSIVE",
                exerciseType = "BIKING",
                activityAtMs = 100_000L,
                nowMs = 1_000_000L
            )
        )
        assertTrue(
            HealthSignalFreshness.hasFreshExerciseContext(
                activityState = "USER_ACTIVITY_EXERCISE",
                exerciseType = null,
                activityAtMs = 100_000L,
                nowMs = 1_000_000L
            )
        )
        assertTrue(
            HealthSignalFreshness.hasFreshExerciseContext(
                activityState = "USER_ACTIVITY_BIKING",
                exerciseType = null,
                activityAtMs = 100_000L,
                nowMs = 1_000_000L
            )
        )
        assertFalse(
            HealthSignalFreshness.hasFreshExerciseContext(
                activityState = "USER_ACTIVITY_EXERCISE",
                exerciseType = "RUNNING",
                activityAtMs = 100_000L,
                nowMs = 1_500_000L
            )
        )
        assertTrue(
            HealthSignalFreshness.hasFreshExerciseContext(
                activityState = "USER_ACTIVITY_EXERCISE",
                exerciseType = "BIKING",
                activityAtMs = 100_000L,
                nowMs = 5_500_000L
            )
        )
        assertTrue(
            HealthSignalFreshness.hasFreshExerciseContext(
                activityState = "USER_ACTIVITY_BIKING",
                exerciseType = null,
                activityAtMs = 100_000L,
                nowMs = 5_500_000L
            )
        )
        assertFalse(
            HealthSignalFreshness.hasFreshExerciseContext(
                activityState = "USER_ACTIVITY_BIKING",
                exerciseType = null,
                activityAtMs = 100_000L,
                nowMs = 8_000_000L
            )
        )
    }

    @Test
    fun stressSignalIncludesOnlyFreshHealthEvidence() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = true,
            heartRateBpm = 96.0,
            heartRateAtMs = 99_000L,
            heartRateSource = "health_services_measure",
            heartRateBaselineBpm = 70.0,
            heartRateBaselineSamples = 8,
            heartRateAvg1mBpm = 93.0,
            heartRateAvg5mBpm = 88.0,
            heartRateTrendBpmPerMin = 4.2,
            heartRateSamples1m = 3,
            heartRateSamples5m = 8,
            hrvRmssdMs = 21.0,
            hrvAtMs = 98_000L,
            hrvAvailable = true,
            hrvSource = "sensor_type_heart_beat",
            hrvQuality = 0.78,
            hrvAvg1mMs = 24.0,
            hrvAvg5mMs = 31.0,
            hrvTrendMsPerMin = -3.2,
            hrvSamples1m = 2,
            hrvSamples5m = 6,
            hrvSdnnMs = 28.0,
            hrvPnn50Pct = 14.0,
            hrvCleanRrCount = 34,
            hrvRawRrCount = 38,
            hrvLowConfidenceRrCount = 2,
            hrvBaselineRmssdMs = 52.0,
            hrvBaselineSamples = 8,
            movementActive = true,
            movementAtMs = 96_000L,
            stepsPerMin = 32.4,
            stepsPerMinAtMs = 96_000L,
            activityState = "USER_ACTIVITY_EXERCISE",
            exerciseType = "BIKING",
            activityAtMs = 97_000L
        )

        assertEquals(
            listOf(
                "hr=96",
                "hr_source=health_services_measure",
                "hr_1m=93",
                "hr_5m=88",
                "hr_trend=4.2",
                "hr_base=70",
                "hr_base_n=8",
                "rmssd=21",
                "hrv_source=sensor_type_heart_beat",
                "rmssd_1m=24",
                "rmssd_5m=31",
                "rmssd_recent_drop=32pct",
                "rmssd_trend=-3.2",
                "sdnn=28",
                "pnn50=14pct",
                "hrv_q=0.78",
                "hrv_rr=34/38",
                "hrv_low_conf_rr=2",
                "rmssd_base=52",
                "rmssd_base_n=8",
                "movement=active",
                "steps_per_min=32.4",
                "exercise=BIKING",
                "activity=USER_ACTIVITY_EXERCISE"
            ),
            HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L)
        )
    }

    @Test
    fun stressSignalIncludesRecentHeartRateRiseAgainstFiveMinuteWindow() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = true,
            heartRateBpm = 104.0,
            heartRateAtMs = 99_000L,
            heartRateSource = "health_services_measure",
            heartRateAvg5mBpm = 78.0,
            heartRateSamples5m = 5
        )

        assertEquals(
            listOf(
                "hr=104",
                "hr_source=health_services_measure",
                "hr_5m=78",
                "hr_recent_rise=26bpm"
            ),
            HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L)
        )
    }

    @Test
    fun stressSignalIgnoresRollingFieldsWithoutSampleCounts() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = true,
            heartRateBpm = 82.0,
            heartRateAtMs = 99_000L,
            heartRateSource = "health_services_measure",
            heartRateAvg1mBpm = 140.0,
            heartRateAvg5mBpm = 140.0,
            heartRateTrendBpmPerMin = 40.0,
            heartRateSamples1m = 0,
            heartRateSamples5m = 0,
            hrvRmssdMs = 44.0,
            hrvAtMs = 98_000L,
            hrvAvailable = true,
            hrvSource = "sensor_type_heart_beat",
            hrvQuality = 0.78,
            hrvAvg1mMs = 10.0,
            hrvAvg5mMs = 10.0,
            hrvTrendMsPerMin = -120.0,
            hrvSamples1m = 0,
            hrvSamples5m = 0
        )

        assertEquals(
            listOf(
                "hr=82",
                "hr_source=health_services_measure",
                "rmssd=44",
                "hrv_source=sensor_type_heart_beat",
                "hrv_q=0.78"
            ),
            HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L)
        )
    }

    @Test
    fun stressSignalIncludesFreshHeartRateSourceAndAccuracy() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = true,
            heartRateBpm = 82.0,
            heartRateAtMs = 99_000L,
            heartRateSource = "Health Services Measure",
            heartRateAccuracy = "SensorAccuracy(3)"
        )

        assertEquals(
            listOf("hr=82", "hr_source=health_services_measure", "hr_accuracy=sensoraccuracy_3"),
            HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L)
        )
    }

    @Test
    fun stressSignalIncludesFreshHeartRateSourceMissingDiagnostic() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = true,
            heartRateBpm = 82.0,
            heartRateAtMs = 99_000L,
            heartRateAccuracy = "SensorAccuracy(3)"
        )

        assertEquals(
            listOf("hr=82", "hr_source_missing", "hr_accuracy=sensoraccuracy_3"),
            HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L)
        )
    }

    @Test
    fun stressSignalReportsFutureHeartRateWithoutSourceAsSourceAndTimestampFault() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = true,
            heartRateBpm = 82.0,
            heartRateAtMs = 106_000L
        )

        assertEquals(
            listOf("hr_source_missing", "hr_timestamp=future"),
            HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L)
        )
    }

    @Test
    fun stressSignalDoesNotTreatStaleHeartRateWithoutSourceAsCurrentSignal() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = true,
            heartRateBpm = 82.0,
            heartRateAtMs = 100_000L
        )

        assertEquals(
            emptyList<String>(),
            HealthSignalFreshness.stressSignal(latest, nowMs = 400_000L)
        )
    }

    @Test
    fun stressSignalIncludesFreshHrvSource() {
        val latest = HealthMetricsLatest(
            hrvAvailable = true,
            hrvRmssdMs = 42.0,
            hrvAtMs = 99_000L,
            hrvSource = "Sensor.TYPE_HEART_BEAT",
            hrvQuality = 0.78
        )

        assertEquals(
            listOf("rmssd=42", "hrv_source=sensor_type_heart_beat", "hrv_q=0.78"),
            HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L)
        )
    }

    @Test
    fun stressSignalDoesNotAcceptHrvWithoutSource() {
        val latest = HealthMetricsLatest(
            hrvAvailable = true,
            hrvRmssdMs = 42.0,
            hrvAtMs = 99_000L,
            hrvQuality = 0.78,
            hrvAvg1mMs = 40.0,
            hrvAvg5mMs = 45.0,
            hrvSamples1m = 3,
            hrvSamples5m = 6
        )

        assertEquals(
            listOf("hrv_source_missing"),
            HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L)
        )
    }

    @Test
    fun stressSignalReportsFutureHrvWithoutSourceAsSourceAndTimestampFault() {
        val latest = HealthMetricsLatest(
            hrvAvailable = true,
            hrvRmssdMs = 42.0,
            hrvAtMs = 106_000L,
            hrvQuality = 0.78
        )

        assertEquals(
            listOf("hrv_source_missing", "hrv_timestamp=future"),
            HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L)
        )
    }

    @Test
    fun stressSignalDoesNotTreatStaleHrvWithoutSourceAsCurrentSignal() {
        val latest = HealthMetricsLatest(
            hrvAvailable = true,
            hrvRmssdMs = 42.0,
            hrvAtMs = 100_000L,
            hrvQuality = 0.78
        )

        assertEquals(
            emptyList<String>(),
            HealthSignalFreshness.stressSignal(latest, nowMs = 700_000L)
        )
    }

    @Test
    fun stressSignalIncludesFreshRejectedHrvSource() {
        val latest = HealthMetricsLatest(
            hrvRmssdRejectedAtMs = 99_000L,
            hrvRmssdRejectedSource = "Sensor.TYPE_HEART_BEAT",
            hrvRmssdRejectedReason = "low_quality",
            hrvRmssdRejectedQuality = 0.42,
            hrvRmssdRejectedReferenceHeartRateBpm = 118.0,
            hrvRmssdRejectedReferenceHeartRateSource = "Health Services Measure",
            hrvRmssdRejectedCleanRrCount = 25,
            hrvRmssdRejectedRawRrCount = 42
        )

        assertEquals(
            listOf(
                "hrv_rejected=low_quality",
                "hrv_rejected_source=sensor_type_heart_beat",
                "hrv_rejected_ref_hr=118",
                "hrv_rejected_ref_source=health_services_measure",
                "hrv_rejected_q=0.42",
                "hrv_rejected_rr=25/42"
            ),
            HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L)
        )
    }

    @Test
    fun stressSignalIncludesHrvAvailabilityDiagnosticsWhenRmssdIsMissing() {
        val latest = HealthMetricsLatest(
            hrvAvailable = false,
            hrvAvailabilityAtMs = 98_000L,
            hrvAvailabilitySource = "sensor_type_heart_beat",
            hrvAvailabilityReason = "waiting for beat events"
        )

        assertEquals(
            listOf(
                "hrv_unavailable_reason=waiting_for_beat_events",
                "hrv_availability_source=sensor_type_heart_beat"
            ),
            HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L)
        )
    }

    @Test
    fun stressSignalKeepsLongLivedHrvAvailabilityDiagnosticsBeyondRmssdWindow() {
        val latest = HealthMetricsLatest(
            hrvAvailable = false,
            hrvAvailabilityAtMs = 98_000L,
            hrvAvailabilitySource = "sensor_type_heart_beat",
            hrvAvailabilityReason = "sensor unavailable"
        )

        assertEquals(
            listOf(
                "hrv_unavailable_reason=sensor_unavailable",
                "hrv_availability_source=sensor_type_heart_beat"
            ),
            HealthSignalFreshness.stressSignal(
                latest,
                nowMs = 98_000L + HealthSignalFreshness.HRV_MS + 1L
            )
        )
    }

    @Test
    fun stressSignalUsesFreshRawBeatCapabilityAsWaitingHrvDiagnostic() {
        val latest = HealthMetricsLatest(
            hrvAvailable = false,
            rawHeartBeatSensorAvailable = true,
            androidSensorCapabilitiesAtMs = 98_000L
        )

        assertEquals(
            listOf(
                "hrv_unavailable_reason=waiting_for_beat_events",
                "hrv_availability_source=android_sensor_manager"
            ),
            HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L)
        )
    }

    @Test
    fun stressSignalUsesFreshMissingRawBeatCapabilityAsUnavailableHrvDiagnostic() {
        val latest = HealthMetricsLatest(
            hrvAvailable = false,
            rawHeartBeatSensorAvailable = false,
            androidSensorCapabilitiesAtMs = 98_000L
        )

        assertEquals(
            listOf(
                "hrv_unavailable_reason=sensor_unavailable",
                "hrv_availability_source=android_sensor_manager"
            ),
            HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L)
        )
    }

    @Test
    fun stressSignalDoesNotUseStaleRawBeatCapabilityAsCurrentHrvDiagnostic() {
        val latest = HealthMetricsLatest(
            hrvAvailable = false,
            rawHeartBeatSensorAvailable = true,
            androidSensorCapabilitiesAtMs = 98_000L
        )

        assertEquals(
            emptyList<String>(),
            HealthSignalFreshness.stressSignal(
                latest,
                nowMs = 98_000L + HealthSignalFreshness.HRV_AVAILABILITY_MS + 1L
            )
        )
    }

    @Test
    fun stressSignalDoesNotUseFreshGlobalCapabilitiesForStaleRawBeatCapability() {
        val latest = HealthMetricsLatest(
            hrvAvailable = false,
            rawHeartBeatSensorAvailable = true,
            healthCapabilitiesAtMs = 499_000L,
            androidSensorCapabilitiesAtMs = 98_000L
        )

        assertEquals(
            emptyList<String>(),
            HealthSignalFreshness.stressSignal(
                latest,
                nowMs = 98_000L + HealthSignalFreshness.HRV_AVAILABILITY_MS + 1L
            )
        )
    }

    @Test
    fun stressSignalDoesNotKeepLongLivedHrvAvailabilityDiagnosticsAfterAvailabilityWindow() {
        val latest = HealthMetricsLatest(
            hrvAvailable = false,
            hrvAvailabilityAtMs = 98_000L,
            hrvAvailabilitySource = "sensor_type_heart_beat",
            hrvAvailabilityReason = "waiting for beat events"
        )

        assertEquals(
            emptyList<String>(),
            HealthSignalFreshness.stressSignal(
                latest,
                nowMs = 98_000L + HealthSignalFreshness.HRV_AVAILABILITY_MS + 1L
            )
        )
    }

    @Test
    fun stressSignalDoesNotKeepTransientHrvAvailabilityDiagnosticsBeyondRmssdWindow() {
        val latest = HealthMetricsLatest(
            hrvAvailable = false,
            hrvAvailabilityAtMs = 98_000L,
            hrvAvailabilitySource = "sensor_type_heart_beat",
            hrvAvailabilityReason = "registration failed"
        )

        assertEquals(
            emptyList<String>(),
            HealthSignalFreshness.stressSignal(
                latest,
                nowMs = 98_000L + HealthSignalFreshness.HRV_MS + 1L
            )
        )
    }

    @Test
    fun stressSignalIncludesHeartRateAvailabilityDiagnosticsWhenHrIsMissing() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = false,
            heartRateAvailabilityAtMs = 99_000L,
            heartRateAvailabilitySource = "permission",
            heartRateAvailabilityReason = "READ_HEART_RATE missing"
        )

        assertEquals(
            listOf(
                "hr_unavailable_reason=read_heart_rate_missing",
                "hr_availability_source=permission"
            ),
            HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L)
        )
    }

    @Test
    fun stressSignalUsesPassiveHeartRateAvailabilityWhenItIsMoreSpecific() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = false,
            passiveHeartRateAvailable = false,
            heartRateAvailabilityAtMs = 99_000L,
            heartRateAvailabilitySource = "health_services_measure",
            heartRateAvailabilityReason = "sample accepted",
            passiveHeartRateAvailabilityAtMs = 99_500L,
            passiveHeartRateAvailabilitySource = "health_services_passive",
            passiveHeartRateAvailabilityReason = "UNAVAILABLE_DEVICE_OFF_BODY"
        )

        assertEquals(
            listOf(
                "hr_unavailable_reason=unavailable_device_off_body",
                "hr_availability_source=health_services_passive"
            ),
            HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L)
        )
    }

    @Test
    fun stressSignalDoesNotTreatSampleAcceptedAsUnavailableReason() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = false,
            passiveHeartRateAvailable = false,
            heartRateAvailabilityAtMs = 99_000L,
            heartRateAvailabilitySource = "health_services_measure",
            heartRateAvailabilityReason = "sample accepted"
        )

        assertEquals(emptyList<String>(), HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L))
    }

    @Test
    fun stressSignalKeepsSparseHeartRateAvailabilityDiagnosticsCurrent() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = false,
            heartRateAvailabilityAtMs = 99_000L,
            heartRateAvailabilitySource = "permission",
            heartRateAvailabilityReason = "READ_HEART_RATE missing"
        )

        assertEquals(
            listOf(
                "hr_unavailable_reason=read_heart_rate_missing",
                "hr_availability_source=permission"
            ),
            HealthSignalFreshness.stressSignal(latest, nowMs = 500_000L)
        )
    }

    @Test
    fun stressSignalStillExpiresStaleHeartRateAvailabilityDiagnostics() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = false,
            heartRateAvailabilityAtMs = 99_000L,
            heartRateAvailabilitySource = "permission",
            heartRateAvailabilityReason = "READ_HEART_RATE missing"
        )

        assertEquals(emptyList<String>(), HealthSignalFreshness.stressSignal(latest, nowMs = 800_000L))
    }

    @Test
    fun stressSignalDoesNotTreatObservedRawBeatsAsMissingHrvReason() {
        val latest = HealthMetricsLatest(
            hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
            hrvAvailabilityAtMs = 98_000L,
            hrvAvailabilitySource = "sensor_type_heart_beat",
            hrvAvailabilityReason = "beat events observed"
        )

        assertEquals(emptyList<String>(), HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L))
    }

    @Test
    fun stressSignalDoesNotTreatAcceptedHrvSampleMarkerAsMissingHrvReason() {
        val latest = HealthMetricsLatest(
            hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
            hrvAvailabilityAtMs = 98_000L,
            hrvAvailabilitySource = "sensor_type_heart_beat",
            hrvAvailabilityReason = "sample accepted"
        )

        assertEquals(emptyList<String>(), HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L))
    }

    @Test
    fun stressSignalRevalidatesFreshImplausibleVitals() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = true,
            heartRateBpm = 500.0,
            heartRateAtMs = 99_000L,
            heartRateBaselineBpm = 500.0,
            heartRateAvg1mBpm = 500.0,
            heartRateAvg5mBpm = 500.0,
            hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
            hrvRmssdMs = 400.0,
            hrvAtMs = 99_000L,
            hrvQuality = 0.90,
            hrvBaselineRmssdMs = 400.0,
            hrvAvg1mMs = 400.0,
            hrvAvg5mMs = 400.0
        )

        val signal = HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L)

        assertEquals(listOf("hr_invalid_value", "hrv_invalid_value"), signal)
        assertFalse(signal.any { it.startsWith("hr=500") })
        assertFalse(signal.any { it.startsWith("hr_1m=500") })
        assertFalse(signal.any { it.startsWith("rmssd=400") })
        assertFalse(signal.any { it.startsWith("rmssd_1m=400") })
    }

    @Test
    fun stressSignalDoesNotEmitAcceptedVitalsFromRejectedCurrentSampleQuality() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = true,
            heartRateBpm = 96.0,
            heartRateAtMs = 99_000L,
            heartRateSource = "health_services_measure",
            heartRateSampleQuality = "low_accuracy",
            heartRateAvg5mBpm = 80.0,
            heartRateSamples5m = 5,
            hrvAvailable = true,
            hrvRmssdMs = 42.0,
            hrvAtMs = 99_000L,
            hrvSource = "sensor_type_heart_beat",
            hrvSampleQuality = "low_quality",
            hrvQuality = 0.90,
            hrvAvg5mMs = 80.0,
            hrvSamples5m = 5
        )

        val signal = HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L)

        assertEquals(
            listOf(
                "hr_sample_rejected=low_accuracy",
                "hrv_sample_rejected=low_quality"
            ),
            signal
        )
        assertFalse(signal.any { it.startsWith("hr=") })
        assertFalse(signal.any { it.startsWith("hr_5m=") })
        assertFalse(signal.any { it.startsWith("rmssd=") })
        assertFalse(signal.any { it.startsWith("rmssd_5m=") })
    }

    @Test
    fun stressSignalRevalidatesOptionalHrvDiagnostics() {
        val latest = HealthMetricsLatest(
            hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
            hrvRmssdMs = 32.0,
            hrvAtMs = 99_000L,
            hrvQuality = 0.80,
            hrvSdnnMs = -4.0,
            hrvPnn50Pct = 140.0,
            hrvCleanRrCount = -1,
            hrvRawRrCount = 36,
            hrvLowConfidenceRrCount = -2,
            hrvRmssdRejectedReason = "low_quality",
            hrvRmssdRejectedMs = 31.0,
            hrvRmssdRejectedAtMs = 99_500L,
            hrvRmssdRejectedQuality = 2.0,
            hrvRmssdRejectedCleanRrCount = -1,
            hrvRmssdRejectedRawRrCount = 30,
            hrvRmssdRejectedLowConfidenceRrCount = -3
        )

        val signal = HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L)

        assertEquals(
            listOf(
                "rmssd=32",
                "hrv_source=sensor_type_heart_beat",
                "hrv_q=0.80",
                "hrv_rejected=low_quality",
                "rmssd_rejected=31"
            ),
            signal
        )
        assertFalse(signal.any { it.startsWith("sdnn=") })
        assertFalse(signal.any { it.startsWith("pnn50=") })
        assertFalse(signal.any { it.startsWith("hrv_rr=") })
        assertFalse(signal.any { it.startsWith("hrv_rejected_q=") })
        assertFalse(signal.any { it.startsWith("hrv_rejected_rr=") })
    }

    @Test
    fun stressSignalGatesMovementRatesByTheirOwnTimestamps() {
        val nowMs = 1_000_000L
        val latest = HealthMetricsLatest(
            movementActive = true,
            movementAtMs = nowMs - 1_000L,
            stepsPerMin = 42.0,
            stepsPerMinAtMs = nowMs - 1_000L,
            distanceMPerMin = 90.0,
            distanceMPerMinAtMs = 1_000L
        )

        assertEquals(
            listOf("movement=active", "steps_per_min=42.0"),
            HealthSignalFreshness.stressSignal(latest, nowMs)
        )
    }

    @Test
    fun sharedMovementRateFreshnessRequiresFreshPlausibleRates() {
        val nowMs = 500_000L

        assertEquals(
            42.0,
            HealthSignalFreshness.freshPlausibleStepsRateOrNull(
                stepsPerMin = 42.0,
                stepsPerMinAtMs = 499_000L,
                nowMs = nowMs
            )!!,
            0.001
        )
        assertEquals(
            90.0,
            HealthSignalFreshness.freshPlausibleDistanceRateOrNull(
                distanceMPerMin = 90.0,
                distanceMPerMinAtMs = 499_000L,
                nowMs = nowMs
            )!!,
            0.001
        )
        assertNull(
            HealthSignalFreshness.freshPlausibleStepsRateOrNull(
                stepsPerMin = HealthMetricsMath.MAX_DAILY_STEPS_PER_MIN + 1.0,
                stepsPerMinAtMs = 499_000L,
                nowMs = nowMs
            )
        )
        assertNull(
            HealthSignalFreshness.freshPlausibleDistanceRateOrNull(
                distanceMPerMin = HealthMetricsMath.MAX_DAILY_DISTANCE_M_PER_MIN + 1.0,
                distanceMPerMinAtMs = 499_000L,
                nowMs = nowMs
            )
        )
        assertFalse(
            HealthSignalFreshness.isFreshPlausibleStepsRate(
                stepsPerMin = 42.0,
                stepsPerMinAtMs = nowMs - HealthSignalFreshness.MOVEMENT_RATE_CONTEXT_MS - 1_000L,
                nowMs = nowMs
            )
        )
    }

    @Test
    fun stressSignalRejectsImplausibleMovementRatesFromBridge() {
        val latest = HealthMetricsLatest(
            movementActive = true,
            movementAtMs = 499_000L,
            stepsPerMin = HealthMetricsMath.MAX_DAILY_STEPS_PER_MIN + 1.0,
            stepsPerMinAtMs = 499_000L,
            distanceMPerMin = HealthMetricsMath.MAX_DAILY_DISTANCE_M_PER_MIN + 1.0,
            distanceMPerMinAtMs = 499_000L,
            caloriesPerMin = HealthMetricsMath.MAX_DAILY_CALORIES_PER_MIN + 1.0,
            caloriesPerMinAtMs = 499_000L
        )

        assertFalse(HealthSignalFreshness.hasFreshMovementContext(latest, nowMs = 500_000L))
        assertNull(HealthSignalFreshness.movementContext(latest, nowMs = 500_000L))
        assertEquals(emptyList<String>(), HealthSignalFreshness.stressSignal(latest, nowMs = 500_000L))
    }

    @Test
    fun stressSignalKeepsActiveActivityAuditOnlyWhenMovementRatesAreImplausible() {
        val latest = HealthMetricsLatest(
            activityState = "USER_ACTIVITY_ACTIVE",
            activityAtMs = 499_000L,
            stepsPerMin = HealthMetricsMath.MAX_DAILY_STEPS_PER_MIN + 1.0,
            stepsPerMinAtMs = 499_000L,
            distanceMPerMin = HealthMetricsMath.MAX_DAILY_DISTANCE_M_PER_MIN + 1.0,
            distanceMPerMinAtMs = 499_000L,
            caloriesPerMin = HealthMetricsMath.MAX_DAILY_CALORIES_PER_MIN + 1.0,
            caloriesPerMinAtMs = 499_000L
        )

        assertNull(HealthSignalFreshness.movementContext(latest, nowMs = 500_000L))
        assertEquals(
            listOf("activity=USER_ACTIVITY_ACTIVE"),
            HealthSignalFreshness.stressSignal(latest, nowMs = 500_000L)
        )
    }

    @Test
    fun movementContextCanUseFreshCalorieRateSource() {
        val latest = HealthMetricsLatest(
            caloriesPerMin = 6.0,
            caloriesPerMinAtMs = 499_000L,
            caloriesDelta = 6.0,
            caloriesDeltaWindowMs = 60_000L
        )

        assertEquals(
            MovementContextEvidence(atMs = 499_000L, source = "calories_per_min"),
            HealthSignalFreshness.movementContext(latest, nowMs = 500_000L)
        )
        assertEquals(499_000L, HealthSignalFreshness.movementContextAtMs(latest, nowMs = 500_000L))
        assertEquals(
            listOf("movement=active", "calories_per_min=6.0"),
            HealthSignalFreshness.stressSignal(latest, nowMs = 500_000L)
        )
    }

    @Test
    fun movementRateContextStaysFreshAcrossBatteryProfileDailyMetricThrottleWindow() {
        val nowMs = 1_000_000L
        val latest = HealthMetricsLatest(
            caloriesPerMin = 6.0,
            caloriesPerMinAtMs = nowMs - HealthSignalFreshness.MOVEMENT_CONTEXT_MS - 60_000L,
            caloriesDelta = 48.0,
            caloriesDeltaWindowMs = 8 * 60_000L
        )

        assertTrue(
            HealthSignalFreshness.isFreshPlausibleCaloriesRate(
                latest.caloriesPerMin,
                latest.caloriesPerMinAtMs,
                nowMs
            )
        )
        assertEquals(
            MovementContextEvidence(atMs = latest.caloriesPerMinAtMs, source = "calories_per_min"),
            HealthSignalFreshness.movementContext(latest, nowMs)
        )
        assertEquals(
            listOf("movement=active", "calories_per_min=6.0"),
            HealthSignalFreshness.stressSignal(latest, nowMs)
        )
    }

    @Test
    fun movementSummaryCanProvideContextWhenUnderlyingDetailsAreAbsent() {
        val latest = HealthMetricsLatest(
            movementActive = true,
            movementAtMs = 499_000L
        )

        assertTrue(HealthSignalFreshness.hasFreshMovementContext(latest, nowMs = 500_000L))
        assertEquals(499_000L, HealthSignalFreshness.movementContextAtMs(latest, nowMs = 500_000L))
        assertEquals(
            MovementContextEvidence(atMs = 499_000L, source = "summary"),
            HealthSignalFreshness.movementContext(latest, nowMs = 500_000L)
        )
        assertEquals(
            listOf("movement=active"),
            HealthSignalFreshness.stressSignal(latest, nowMs = 500_000L)
        )
    }

    @Test
    fun movementContextReportsNewestRateSource() {
        val latest = HealthMetricsLatest(
            movementActive = true,
            movementAtMs = 499_500L,
            stepsPerMin = 42.0,
            stepsPerMinAtMs = 498_000L,
            distanceMPerMin = 84.0,
            distanceMPerMinAtMs = 499_000L
        )

        assertEquals(
            MovementContextEvidence(atMs = 499_000L, source = "distance_m_per_min"),
            HealthSignalFreshness.movementContext(latest, nowMs = 500_000L)
        )
        assertEquals(499_000L, HealthSignalFreshness.movementContextAtMs(latest, nowMs = 500_000L))
    }

    @Test
    fun movementContextIgnoresRefreshedDerivedTimestampWhenSourceEvidenceIsStale() {
        val nowMs = 2_000_000L
        val latest = HealthMetricsLatest(
            movementActive = true,
            movementAtMs = nowMs,
            stepsPerMin = 42.0,
            stepsPerMinAtMs = nowMs - HealthSignalFreshness.MOVEMENT_RATE_CONTEXT_MS - 1_000L,
            distanceMPerMin = 90.0,
            distanceMPerMinAtMs = nowMs - HealthSignalFreshness.MOVEMENT_RATE_CONTEXT_MS - 1_000L
        )

        assertFalse(HealthSignalFreshness.hasFreshMovementContext(latest, nowMs))
        assertEquals(0L, HealthSignalFreshness.movementContextAtMs(latest, nowMs))
        assertNull(HealthSignalFreshness.movementContext(latest, nowMs))
        assertEquals(emptyList<String>(), HealthSignalFreshness.stressSignal(latest, nowMs))
    }

    @Test
    fun stressSignalOmitsStaleAndFutureEvidence() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = true,
            heartRateBpm = 96.0,
            heartRateAtMs = 1_000L,
            heartRateAvg1mBpm = 93.0,
            hrvRmssdMs = 21.0,
            hrvAtMs = 26_000_000L,
            hrvQuality = 0.78,
            activityState = "USER_ACTIVITY_EXERCISE",
            exerciseType = "RUNNING",
            activityAtMs = 1_000L
        )

        assertEquals(emptyList<String>(), HealthSignalFreshness.stressSignal(latest, nowMs = 25_000_000L))
    }

    @Test
    fun stressDriversAreFreshnessGatedForBridgeAndEvents() {
        val latest = HealthMetricsLatest(
            stressAtMs = 99_000L,
            stressDrivers = listOf("hr_above_baseline_28bpm", "hrv_below_baseline_44pct")
        )
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            stressFields = StatusStressFields(
                stressAtMs = 99_000L,
                stressDrivers = listOf("hr_above_baseline_28bpm", "hrv_below_baseline_44pct")
            )
        )

        assertEquals(latest.stressDrivers, HealthSignalFreshness.stressDrivers(latest, nowMs = 100_000L))
        assertEquals(emptyList<String>(), HealthSignalFreshness.stressDrivers(latest, nowMs = 500_000L))
        assertEquals(status.stressDrivers, HealthSignalFreshness.stressDrivers(status, nowMs = 100_000L))
        assertEquals(emptyList<String>(), HealthSignalFreshness.stressDrivers(status, nowMs = 500_000L))
    }

    @Test
    fun stressDriversAreTokenSanitizedForFreshEvidence() {
        val latest = HealthMetricsLatest(
            stressAtMs = 99_000L,
            stressDrivers = listOf(
                "hr_recent_84bpm",
                " HR_RECENT_84BPM ",
                "movement_context",
                "bad<script>",
                "movement__context",
                "123",
                "x".repeat(97)
            )
        )

        assertEquals(
            listOf("hr_recent_84bpm", "movement_context"),
            HealthSignalFreshness.stressDrivers(latest, nowMs = 100_000L)
        )
    }

    @Test
    fun stressSignalOmitsHrvWhenAvailabilityIsFalseEvenIfTimestampIsFresh() {
        val latest = HealthMetricsLatest(
            hrvAvailable = false,
            hrvRmssdMs = 14.0,
            hrvAtMs = 99_000L,
            hrvQuality = 0.82,
            hrvBaselineRmssdMs = 50.0,
            hrvBaselineSamples = 8
        )

        assertEquals(emptyList<String>(), HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L))
    }

    @Test
    fun stressSignalIncludesLowQualityHrvAsReducedConfidenceEvidence() {
        val latest = HealthMetricsLatest(
            hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
            hrvRmssdMs = 14.0,
            hrvAtMs = 99_000L,
            hrvQuality = 0.20,
            hrvBaselineRmssdMs = 50.0,
            hrvBaselineSamples = 8
        )

        assertEquals(
            listOf(
                "rmssd=14",
                "hrv_source=sensor_type_heart_beat",
                "hrv_q=0.20",
                "rmssd_base=50",
                "rmssd_base_n=8"
            ),
            HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L)
        )
    }

    @Test
    fun stressSignalOmitsMissingQualityHrvAsCurrentEvidence() {
        val latest = HealthMetricsLatest(
            hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
            hrvRmssdMs = 14.0,
            hrvAtMs = 99_000L,
            hrvQuality = null,
            hrvBaselineRmssdMs = 50.0,
            hrvBaselineSamples = 8
        )

        assertEquals(
            listOf("hrv_q_rejected=missing"),
            HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L)
        )
    }

    @Test
    fun stressSignalIncludesFreshRejectedHrvWindowDiagnosticWithoutMakingItCurrentHrv() {
        val latest = HealthMetricsLatest(
            hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
            hrvRmssdRejectedMs = 12.0,
            hrvRmssdRejectedAtMs = 99_500L,
            hrvRmssdRejectedReason = "low_quality",
            hrvRmssdRejectedQuality = 0.42,
            hrvRmssdRejectedCleanRrCount = 25,
            hrvRmssdRejectedRawRrCount = 42,
            hrvRmssdRejectedLowConfidenceRrCount = 9
        )

        assertEquals(
            listOf(
                "hrv_rejected=low_quality",
                "rmssd_rejected=12",
                "hrv_rejected_q=0.42",
                "hrv_rejected_rr=25/42",
                "hrv_rejected_low_conf_rr=9"
            ),
            HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L)
        )
    }

    @Test
    fun stressSignalOmitsStaleRejectedHrvWindowDiagnostic() {
        val latest = HealthMetricsLatest(
            hrvRmssdRejectedMs = 12.0,
            hrvRmssdRejectedAtMs = 1_000L,
            hrvRmssdRejectedReason = "low_quality",
            hrvRmssdRejectedQuality = 0.42
        )

        assertEquals(emptyList<String>(), HealthSignalFreshness.stressSignal(latest, nowMs = 500_000L))
    }

    @Test
    fun stressSignalKeepsFreshRejectedHrvDiagnosticsWhenReasonIsMissing() {
        val latest = HealthMetricsLatest(
            hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
            hrvRmssdRejectedMs = 12.0,
            hrvRmssdRejectedAtMs = 99_500L,
            hrvRmssdRejectedCleanRrCount = 3,
            hrvRmssdRejectedRawRrCount = 8
        )

        assertEquals(
            listOf(
                "rmssd_rejected=12",
                "hrv_rejected_rr=3/8"
            ),
            HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L)
        )
    }

    @Test
    fun stressSignalSanitizesFreeformRejectedReasonsForDriveAudit() {
        val latest = HealthMetricsLatest(
            heartRateRejectedAtMs = 99_500L,
            heartRateRejectedReason = "Low Accuracy <debug>",
            hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
            hrvRmssdRejectedAtMs = 99_500L,
            hrvRmssdRejectedReason = "Low Quality <debug>"
        )

        assertEquals(
            listOf(
                "hr_rejected=low_accuracy_debug",
                "hrv_rejected=low_quality_debug"
            ),
            HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L)
        )
    }

    @Test
    fun stressSignalOmitsNonFiniteRejectedHrvValueButKeepsReason() {
        val latest = HealthMetricsLatest(
            hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
            hrvRmssdRejectedMs = Double.NaN,
            hrvRmssdRejectedAtMs = 99_500L,
            hrvRmssdRejectedReason = "low_quality"
        )

        assertEquals(
            listOf("hrv_rejected=low_quality"),
            HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L)
        )
    }

    @Test
    fun stressSignalOmitsHeartRateWhenAvailabilityIsFalseEvenIfTimestampIsFresh() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = false,
            heartRateBpm = 132.0,
            heartRateAtMs = 99_000L,
            heartRateBaselineBpm = 70.0,
            heartRateBaselineSamples = 8,
            heartRateAvg1mBpm = 126.0
        )

        assertEquals(emptyList<String>(), HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L))
    }

    @Test
    fun stressSignalIncludesSourceProvenancedHeartRateWhenAvailabilityIsWaiting() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = false,
            heartRateBpm = 132.0,
            heartRateAtMs = 99_000L,
            heartRateSource = "health_services_measure",
            heartRateBaselineBpm = 70.0,
            heartRateBaselineSamples = 8,
            heartRateAvg1mBpm = 126.0,
            heartRateSamples1m = 2
        )

        assertEquals(
            listOf(
                "hr=132",
                "hr_source=health_services_measure",
                "hr_1m=126",
                "hr_base=70",
                "hr_base_n=8"
            ),
            HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L)
        )
    }

    @Test
    fun stressSignalIncludesFreshRejectedHeartRateDiagnosticWithoutMakingItCurrentHr() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = false,
            heartRateBpm = 132.0,
            heartRateAtMs = 99_000L,
            heartRateRejectedBpm = 158.0,
            heartRateRejectedAtMs = 99_500L,
            heartRateRejectedReason = "abrupt_non_exercise_step"
        )

        assertEquals(
            listOf("hr_rejected=abrupt_non_exercise_step", "hr_rejected_bpm=158"),
            HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L)
        )
    }

    @Test
    fun stressSignalIncludesRejectedHeartRateSourceAndAccuracy() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = false,
            heartRateRejectedBpm = 158.0,
            heartRateRejectedAtMs = 99_500L,
            heartRateRejectedReason = "abrupt_non_exercise_step",
            heartRateRejectedSource = "health_services_passive",
            heartRateRejectedAccuracy = "SensorAccuracy(1)"
        )

        assertEquals(
            listOf(
                "hr_rejected=abrupt_non_exercise_step",
                "hr_rejected_bpm=158",
                "hr_rejected_source=health_services_passive",
                "hr_rejected_accuracy=sensoraccuracy_1"
            ),
            HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L)
        )
    }

    @Test
    fun stressSignalOmitsNoContactRejectedHeartRateBpmButKeepsReason() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = false,
            heartRateRejectedBpm = 0.0,
            heartRateRejectedAtMs = 99_500L,
            heartRateRejectedReason = "no_sensor_contact"
        )

        assertEquals(
            listOf("hr_rejected=no_sensor_contact"),
            HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L)
        )
    }

    @Test
    fun stressSignalIncludesFreshReasonlessRejectedHeartRateValue() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = false,
            heartRateRejectedBpm = 158.0,
            heartRateRejectedAtMs = 99_500L
        )

        assertEquals(
            listOf("hr_rejected_bpm=158"),
            HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L)
        )
    }

    @Test
    fun stressSignalOmitsReasonlessNonFiniteRejectedHeartRateValue() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = false,
            heartRateRejectedBpm = Double.NaN,
            heartRateRejectedAtMs = 99_500L
        )

        assertEquals(
            emptyList<String>(),
            HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L)
        )
    }

    @Test
    fun stressSignalOmitsStaleRejectedHeartRateDiagnostic() {
        val latest = HealthMetricsLatest(
            heartRateRejectedBpm = 158.0,
            heartRateRejectedAtMs = 1_000L,
            heartRateRejectedReason = "abrupt_non_exercise_step"
        )

        assertEquals(emptyList<String>(), HealthSignalFreshness.stressSignal(latest, nowMs = 500_000L))
    }

    @Test
    fun stressSignalOmitsStaleExerciseButKeepsNonExerciseActivityEvidence() {
        val nowMs = 2_000_000L
        val staleExercise = HealthMetricsLatest(
            activityState = "USER_ACTIVITY_EXERCISE",
            exerciseType = "RUNNING",
            activityAtMs = nowMs - HealthSignalFreshness.EXERCISE_CONTEXT_MS - 1_000L
        )
        val passive = HealthMetricsLatest(
            activityState = "USER_ACTIVITY_PASSIVE",
            activityAtMs = nowMs - HealthSignalFreshness.EXERCISE_CONTEXT_MS - 1_000L
        )

        assertEquals(emptyList<String>(), HealthSignalFreshness.stressSignal(staleExercise, nowMs))
        assertFalse(HealthSignalFreshness.hasFreshExerciseContext(staleExercise, nowMs))
        assertEquals(listOf("activity=USER_ACTIVITY_PASSIVE"), HealthSignalFreshness.stressSignal(passive, nowMs))
    }

    @Test
    fun stressSignalKeepsLongBikingStateAsExerciseEvidence() {
        val nowMs = 5_500_000L
        val latest = HealthMetricsLatest(
            activityState = "USER_ACTIVITY_EXERCISE",
            exerciseType = "BIKING",
            activityAtMs = 100_000L
        )

        assertTrue(HealthSignalFreshness.hasFreshExerciseContext(latest, nowMs))
        assertEquals(
            listOf("exercise=BIKING", "activity=USER_ACTIVITY_EXERCISE"),
            HealthSignalFreshness.stressSignal(latest, nowMs)
        )
    }

    @Test
    fun stressSignalSanitizesActivityAndExerciseTokensForDriveAudit() {
        val latest = HealthMetricsLatest(
            activityState = "USER_ACTIVITY_EXERCISE<script>",
            exerciseType = "RUNNING<script>",
            activityAtMs = 99_500L
        )

        assertEquals(
            listOf(
                "exercise=RUNNING_script",
                "activity=USER_ACTIVITY_EXERCISE_script"
            ),
            HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L)
        )
    }

    @Test
    fun bikingActivityStateIsExerciseSignalNotGenericMovement() {
        val latest = HealthMetricsLatest(
            activityState = "USER_ACTIVITY_BIKING",
            activityAtMs = 99_000L
        )

        assertTrue(HealthSignalFreshness.hasFreshExerciseContext(latest, nowMs = 100_000L))
        assertFalse(HealthSignalFreshness.hasFreshMovementContext(latest, nowMs = 100_000L))
        assertEquals(
            listOf("exercise=BIKING", "activity=USER_ACTIVITY_BIKING"),
            HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L)
        )
    }

    @Test
    fun activeActivityStateWithoutFreshMovementRateIsAuditOnlyForStressEvidence() {
        val latest = HealthMetricsLatest(
            activityState = "USER_ACTIVITY_ACTIVE",
            activityAtMs = 99_000L,
            stepsPerMin = 40.0
        )

        assertFalse(HealthSignalFreshness.hasFreshMovementContext(latest, nowMs = 100_000L))
        assertEquals(0L, HealthSignalFreshness.movementContextAtMs(latest, nowMs = 100_000L))
        assertNull(HealthSignalFreshness.movementContext(latest, nowMs = 100_000L))
        assertEquals(
            listOf("activity=USER_ACTIVITY_ACTIVE"),
            HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L)
        )
    }

    @Test
    fun freshExerciseActivityStateDoesNotCountAsGenericMovementContext() {
        val latest = HealthMetricsLatest(
            activityState = "USER_ACTIVITY_EXERCISE",
            exerciseType = "RUNNING",
            activityAtMs = 99_000L
        )

        assertFalse(HealthSignalFreshness.isNonExerciseMovementActivityState(latest.activityState))
        assertFalse(HealthSignalFreshness.hasFreshMovementContext(latest, nowMs = 100_000L))
        assertEquals(0L, HealthSignalFreshness.movementContextAtMs(latest, nowMs = 100_000L))
        assertEquals(
            listOf("exercise=RUNNING", "activity=USER_ACTIVITY_EXERCISE"),
            HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L)
        )
    }

    @Test
    fun staleActiveActivityStateDoesNotCountAsFreshMovementContext() {
        val nowMs = 500_000L
        val latest = HealthMetricsLatest(
            activityState = "USER_ACTIVITY_ACTIVE",
            activityAtMs = nowMs - HealthSignalFreshness.MOVEMENT_CONTEXT_MS - 1_000L
        )

        assertFalse(HealthSignalFreshness.hasFreshMovementContext(latest, nowMs))
        assertEquals(0L, HealthSignalFreshness.movementContextAtMs(latest, nowMs))
        assertEquals(listOf("activity=USER_ACTIVITY_ACTIVE"), HealthSignalFreshness.stressSignal(latest, nowMs))
    }

    @Test
    fun latestHealthParsesFreshnessRelatedFieldsFromJson() {
        val latest = HealthMetricsLatest.fromJson(
            JSONObject().apply {
                put("heart_rate_bpm", 84.0)
                put("heart_rate_available", true)
                put("heart_rate_at_ms", 99_000L)
                put("heart_rate_source", "health_services_measure")
                put("heart_rate_accuracy", "SensorAccuracy(2)")
                put("heart_rate_baseline_updated", false)
                put("heart_rate_baseline_status", "above_current_baseline")
                put("heart_rate_baseline_samples", 4)
                put("heart_rate_1m_avg_bpm", 82.0)
                put("heart_rate_1m_samples", 3)
                put("heart_rate_rejected_bpm", 158.0)
                put("heart_rate_rejected_at_ms", 98_700L)
                put("heart_rate_rejected_sample_at_ms", 106_000L)
                put("heart_rate_rejected_source", "health_services_passive")
                put("heart_rate_rejected_accuracy", "SensorAccuracy(1)")
                put("heart_rate_rejected_reason", "abrupt_non_exercise_step")
                put("heart_rate_rejected_elapsed_ms", 500L)
                put("steps_per_min", 28.0)
                put("steps_per_min_at_ms", 98_500L)
                put("distance_m_per_min", 86.0)
                put("distance_m_per_min_at_ms", 98_200L)
                put("movement_active", true)
                put("movement_at_ms", 98_500L)
                put("hrv_available", true)
                put("hrv_source", "sensor_type_heart_beat")
                put("hrv_rmssd_ms", 33.0)
                put("hrv_at_ms", 98_000L)
                put("hrv_1m_avg_ms", 35.0)
                put("hrv_5m_avg_ms", 42.0)
                put("hrv_trend_ms_per_min", -2.5)
                put("hrv_1m_samples", 2)
                put("hrv_5m_samples", 6)
                put("hrv_clean_rr_count", 35)
                put("hrv_raw_rr_count", 39)
                put("hrv_rejected_rr_count", 4)
                put("hrv_low_confidence_rr_count", 2)
                put("hrv_baseline_updated", false)
                put("hrv_baseline_status", "below_current_baseline")
                put("hrv_baseline_samples", 5)
                put("activity_state", "USER_ACTIVITY_PASSIVE")
                put("activity_at_ms", 97_000L)
                put("stress_available", false)
                put("stress_displayable", false)
                put("stress_confidence_tier", "unavailable")
                put("stress_display_state", "unavailable")
                put("stress_stale_after_ms", 220_000L)
                put("stress_primary_driver", StressInsightSummary.DRIVER_HRV)
                put("stress_insight_title", "HRV stress")
                put("stress_insight_headline", "HRV stress likely")
                put("stress_insight_message", "Recovery signal is low. Consider slowing down.")
                put("passive_heart_rate_available", false)
                put("daily_metrics_available", true)
                put("passive_activity_available", true)
                put("stress_drivers", JSONArray(listOf("hr_recent_84bpm")))
                put("stress_display_blockers", JSONArray(listOf("confidence_below_0_55")))
            }
        )

        assertEquals(84.0, latest.heartRateBpm!!, 0.001)
        assertTrue(latest.heartRateAvailable)
        assertEquals(99_000L, latest.heartRateAtMs)
        assertEquals("health_services_measure", latest.heartRateSource)
        assertEquals("SensorAccuracy(2)", latest.heartRateAccuracy)
        assertFalse(latest.heartRateBaselineUpdated)
        assertEquals("above_current_baseline", latest.heartRateBaselineStatus)
        assertEquals(4, latest.heartRateBaselineSamples)
        assertEquals(82.0, latest.heartRateAvg1mBpm!!, 0.001)
        assertEquals(158.0, latest.heartRateRejectedBpm!!, 0.001)
        assertEquals(98_700L, latest.heartRateRejectedAtMs)
        assertEquals(106_000L, latest.heartRateRejectedSampleAtMs)
        assertEquals("health_services_passive", latest.heartRateRejectedSource)
        assertEquals("SensorAccuracy(1)", latest.heartRateRejectedAccuracy)
        assertEquals("abrupt_non_exercise_step", latest.heartRateRejectedReason)
        assertEquals(500L, latest.heartRateRejectedElapsedMs)
        assertEquals(28.0, latest.stepsPerMin!!, 0.001)
        assertEquals(98_500L, latest.stepsPerMinAtMs)
        assertEquals(86.0, latest.distanceMPerMin!!, 0.001)
        assertEquals(98_200L, latest.distanceMPerMinAtMs)
        assertTrue(latest.movementActive)
        assertEquals(98_500L, latest.movementAtMs)
        assertEquals(33.0, latest.hrvRmssdMs!!, 0.001)
        assertEquals(98_000L, latest.hrvAtMs)
        assertEquals(35.0, latest.hrvAvg1mMs!!, 0.001)
        assertEquals(42.0, latest.hrvAvg5mMs!!, 0.001)
        assertEquals(-2.5, latest.hrvTrendMsPerMin!!, 0.001)
        assertEquals(2, latest.hrvSamples1m)
        assertEquals(6, latest.hrvSamples5m)
        assertEquals(35, latest.hrvCleanRrCount)
        assertEquals(39, latest.hrvRawRrCount)
        assertEquals(4, latest.hrvRejectedRrCount)
        assertEquals(2, latest.hrvLowConfidenceRrCount)
        assertFalse(latest.hrvBaselineUpdated)
        assertEquals("below_current_baseline", latest.hrvBaselineStatus)
        assertEquals(5, latest.hrvBaselineSamples)
        assertEquals("USER_ACTIVITY_PASSIVE", latest.activityState)
        assertFalse(latest.stressAvailable)
        assertFalse(latest.stressDisplayable)
        assertEquals("unavailable", latest.stressConfidenceTier)
        assertEquals("unavailable", latest.stressDisplayState)
        assertEquals(220_000L, latest.stressStaleAfterMs)
        assertEquals(StressInsightSummary.DRIVER_HRV, latest.stressPrimaryDriver)
        assertEquals("HRV stress", latest.stressInsightTitle)
        assertEquals("HRV stress likely", latest.stressInsightHeadline)
        assertEquals("Recovery signal is low. Consider slowing down.", latest.stressInsightMessage)
        assertFalse(latest.passiveHeartRateAvailable)
        assertTrue(latest.dailyMetricsAvailable)
        assertTrue(latest.passiveActivityAvailable)
        assertEquals(listOf("hr_recent_84bpm"), latest.stressDrivers)
        assertEquals(listOf("confidence_below_0_55"), latest.stressDisplayBlockers)
    }

    @Test
    fun latestHealthRequiresExplicitHeartRateAvailabilityWhenParsingJson() {
        val latest = HealthMetricsLatest.fromJson(
            JSONObject().apply {
                put("heart_rate_bpm", 84.0)
                put("heart_rate_at_ms", 99_000L)
            }
        )

        assertFalse(latest.heartRateAvailable)
        assertEquals(emptyList<String>(), HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L))
    }

    @Test
    fun latestHealthDropsMalformedNumericFieldsWhenParsingJson() {
        val latest = HealthMetricsLatest.fromJson(
            JSONObject(
                """
                {
                  "heart_rate_available": true,
                  "heart_rate_bpm": "not-a-number",
                  "heart_rate_at_ms": 99000,
                  "heart_rate_baseline_bpm": "Infinity",
                  "hrv_available": true,
              "hrv_source": "sensor_type_heart_beat",
                  "hrv_rmssd_ms": "NaN",
                  "hrv_at_ms": 98000,
                  "hrv_baseline_rmssd_ms": "bad",
                  "steps_per_min": "not-a-number",
                  "steps_per_min_at_ms": 98500,
                  "stress_score": "not-a-number",
                  "stress_confidence": "NaN",
                  "stress_signal_alignment": "aligned<script>",
                  "stress_signal_confidence_adjustment": 2.0,
                  "stress_drivers": ["hr_recent_84bpm", "bad<script>", "123"],
                  "stress_display_blockers": ["confidence_below_0_55", "bad<script>", "123"]
                }
                """.trimIndent()
            )
        )

        assertEquals(null, latest.heartRateBpm)
        assertEquals(null, latest.heartRateBaselineBpm)
        assertEquals(0, latest.heartRateBaselineSamples)
        assertEquals(null, latest.hrvRmssdMs)
        assertEquals(null, latest.hrvBaselineRmssdMs)
        assertEquals(0, latest.hrvBaselineSamples)
        assertEquals(null, latest.stepsPerMin)
        assertEquals(null, latest.stressScore)
        assertEquals(0.0, latest.stressConfidence, 0.001)
        assertNull(latest.stressSignalAlignment)
        assertNull(latest.stressSignalConfidenceAdjustment)
        assertFalse(latest.stressAvailable)
        assertEquals(listOf("hr_recent_84bpm"), latest.stressDrivers)
        assertEquals(listOf("confidence_below_0_55"), latest.stressDisplayBlockers)
        assertEquals(emptyList<String>(), HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L))
    }

    @Test
    fun latestHealthRejectsExplicitAvailableStressWithoutValidScore() {
        val latest = HealthMetricsLatest.fromJson(
            JSONObject().apply {
                put("stress_available", true)
                put("stress_score", 160)
                put("stress_displayable", true)
                put("stress_confidence", 0.90)
                put("stress_short_text", "STR 160!")
                put("stress_at_ms", 99_000L)
            }
        )

        assertNull(latest.stressScore)
        assertFalse(latest.stressAvailable)
        assertFalse(latest.stressDisplayable)
        assertEquals(
            "STR -- · HR -- · HRV unavailable · no sample",
            latest.toSummary(nowMs = 100_000L)
        )
    }

    @Test
    fun latestHealthDropsCurrentVitalsWithoutValidTimestampsWhenParsingJson() {
        val latest = HealthMetricsLatest.fromJson(
            JSONObject().apply {
                put("heart_rate_available", true)
                put("heart_rate_bpm", 84.0)
                put("heart_rate_at_ms", 99_000.5)
                put("hrv_available", true)
                put("hrv_source", "sensor_type_heart_beat")
                put("hrv_rmssd_ms", 42.0)
                put("hrv_at_ms", -1L)
                put("hrv_quality", 0.90)
            }
        )

        assertNull(latest.heartRateBpm)
        assertEquals(0L, latest.heartRateAtMs)
        assertNull(latest.hrvRmssdMs)
        assertEquals(0L, latest.hrvAtMs)
        assertEquals(emptyList<String>(), HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L))
    }

    @Test
    fun latestHealthDoesNotTreatMalformedStressTimestampAsDisplayable() {
        val latest = HealthMetricsLatest.fromJson(
            JSONObject().apply {
                put("stress_score", 84)
                put("stress_available", true)
                put("stress_confidence", 0.86)
                put("stress_displayable", true)
                put("stress_at_ms", 499_000.5)
                put("stress_calculated_at_ms", 500_000.5)
            }
        )
        val decision = StressDisplayPolicy.displayDecision(latest, nowMs = 500_000L)

        assertEquals(84, latest.stressScore)
        assertEquals(0L, latest.stressAtMs)
        assertEquals(0L, latest.stressCalculatedAtMs)
        assertFalse(decision.displayable)
        assertEquals("missing_timestamp", decision.displayState)
        assertEquals(listOf("timestamp_missing"), decision.displayBlockers)
    }

    @Test
    fun latestHealthDoesNotTreatMalformedAvailabilityTimestampsAsFreshDiagnostics() {
        val latest = HealthMetricsLatest.fromJson(
            JSONObject().apply {
                put("heart_rate_available", false)
                put("heart_rate_availability_source", "permission")
                put("heart_rate_availability_reason", "READ_HEART_RATE missing")
                put("heart_rate_availability_at_ms", 99_000.5)
                put("passive_heart_rate_available", false)
                put("passive_heart_rate_availability_source", "health_services_passive")
                put("passive_heart_rate_availability_reason", "UNAVAILABLE_DEVICE_OFF_BODY")
                put("passive_heart_rate_availability_at_ms", -1L)
                put("hrv_available", false)
                put("hrv_availability_source", "sensor_type_heart_beat")
                put("hrv_availability_reason", "waiting for beat events")
                put("hrv_availability_at_ms", 98_000.5)
                put("daily_metrics_available", false)
                put("daily_metrics_availability_source", "health_services_passive")
                put("daily_metrics_availability_reason", "ACTIVITY_RECOGNITION missing")
                put("daily_metrics_availability_at_ms", 97_000.5)
                put("passive_activity_available", false)
                put("passive_activity_availability_source", "health_services_passive")
                put("passive_activity_availability_reason", "registration failed")
                put("passive_activity_availability_at_ms", -1L)
            }
        )

        assertEquals(0L, latest.heartRateAvailabilityAtMs)
        assertEquals(0L, latest.passiveHeartRateAvailabilityAtMs)
        assertEquals(0L, latest.hrvAvailabilityAtMs)
        assertEquals(0L, latest.dailyMetricsAvailabilityAtMs)
        assertEquals(0L, latest.passiveActivityAvailabilityAtMs)
        assertEquals(emptyList<String>(), HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L))
        assertEquals("HR unavailable", HeartRatePresentation.select(latest, nowMs = 100_000L).title)
    }

    @Test
    fun latestHealthDoesNotTreatMalformedRejectedTimestampsAsFreshDiagnostics() {
        val latest = HealthMetricsLatest.fromJson(
            JSONObject().apply {
                put("heart_rate_rejected_reason", "non_finite_value")
                put("heart_rate_rejected_bpm", 158.0)
                put("heart_rate_rejected_at_ms", 99_000.5)
                put("heart_rate_rejected_sample_at_ms", -1L)
                put("heart_rate_rejected_previous_at_ms", 98_000.5)
                put("heart_rate_rejected_elapsed_ms", 500.5)
                put("hrv_rmssd_rejected_reason", "low_quality")
                put("hrv_rmssd_rejected_ms", 33.0)
                put("hrv_rmssd_rejected_at_ms", 99_000.5)
                put("hrv_rmssd_rejected_sample_at_ms", -1L)
                put("hrv_rmssd_rejected_window_start_ms", 90_000.5)
                put("hrv_rmssd_rejected_window_end_ms", 99_000.5)
                put("hrv_rmssd_rejected_reference_heart_rate_at_ms", 98_000.5)
                put("hrv_rmssd_rejected_previous_at_ms", 97_000.5)
            }
        )

        assertEquals(0L, latest.heartRateRejectedAtMs)
        assertEquals(0L, latest.heartRateRejectedSampleAtMs)
        assertEquals(0L, latest.heartRateRejectedPreviousAtMs)
        assertNull(latest.heartRateRejectedElapsedMs)
        assertEquals(0L, latest.hrvRmssdRejectedAtMs)
        assertEquals(0L, latest.hrvRmssdRejectedSampleAtMs)
        assertEquals(0L, latest.hrvRmssdRejectedWindowStartMs)
        assertEquals(0L, latest.hrvRmssdRejectedWindowEndMs)
        assertEquals(0L, latest.hrvRmssdRejectedReferenceHeartRateAtMs)
        assertEquals(0L, latest.hrvRmssdRejectedPreviousAtMs)
        assertFalse(isRejectedHeartRateFresh(latest, nowMs = 100_000L))
        assertFalse(isRejectedHrvFresh(latest, nowMs = 100_000L))
        assertEquals(emptyList<String>(), HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L))
    }

    @Test
    fun latestHealthDropsSemanticallyImpossibleMovementAndDailyFieldsWhenParsingJson() {
        val latest = HealthMetricsLatest.fromJson(
            JSONObject().apply {
                put("daily_metrics_available", true)
                put("steps_daily", -1.0)
                put("steps_daily_at_ms", 99_000L)
                put("calories_daily", -2.0)
                put("calories_daily_at_ms", 99_000L)
                put("distance_daily_m", -3.0)
                put("distance_daily_m_at_ms", 99_000L)
                put("steps_delta", -4.0)
                put("steps_delta_window_ms", -60_000L)
                put("steps_per_min", HealthMetricsMath.MAX_DAILY_STEPS_PER_MIN + 1.0)
                put("steps_per_min_at_ms", 99_000L)
                put("distance_delta_m", -5.0)
                put("distance_delta_window_ms", -60_000L)
                put("distance_m_per_min", HealthMetricsMath.MAX_DAILY_DISTANCE_M_PER_MIN + 1.0)
                put("distance_m_per_min_at_ms", 99_000L)
            }
        )

        assertNull(latest.stepsDaily)
        assertEquals(0L, latest.stepsDailyAtMs)
        assertNull(latest.caloriesDaily)
        assertEquals(0L, latest.caloriesDailyAtMs)
        assertNull(latest.distanceDailyM)
        assertEquals(0L, latest.distanceDailyMAtMs)
        assertNull(latest.stepsDelta)
        assertNull(latest.stepsDeltaWindowMs)
        assertNull(latest.stepsPerMin)
        assertEquals(0L, latest.stepsPerMinAtMs)
        assertNull(latest.distanceDeltaM)
        assertNull(latest.distanceDeltaWindowMs)
        assertNull(latest.distanceMPerMin)
        assertEquals(0L, latest.distanceMPerMinAtMs)
    }

    @Test
    fun latestHealthDropsMovementAndDailyFieldsWithoutValidTimestampsWhenParsingJson() {
        val latest = HealthMetricsLatest.fromJson(
            JSONObject().apply {
                put("daily_metrics_available", true)
                put("steps_daily", 1_200.0)
                put("steps_daily_at_ms", -1L)
                put("calories_daily", 220.0)
                put("calories_daily_at_ms", 99_000.5)
                put("distance_daily_m", 820.0)
                put("steps_delta", 21.0)
                put("steps_delta_window_ms", 30_000L)
                put("steps_per_min", 42.0)
                put("steps_per_min_at_ms", 99_000.5)
                put("distance_delta_m", 42.0)
                put("distance_delta_window_ms", 30_000L)
                put("distance_m_per_min", 84.0)
                put("distance_m_per_min_at_ms", -1L)
                put("movement_active", true)
                put("movement_at_ms", 99_000.5)
                put("activity_state", "USER_ACTIVITY_EXERCISE")
                put("exercise_type", "BIKING")
                put("activity_at_ms", 99_000.5)
                put("daily_metric_rejected_reason", "bad_timestamp")
                put("daily_metric_rejected_at_ms", 99_000.5)
                put("daily_metric_rejected_sample_at_ms", -1L)
                put("user_activity_rejected_reason", "bad_timestamp")
                put("user_activity_rejected_state", "USER_ACTIVITY_EXERCISE")
                put("user_activity_rejected_at_ms", -1L)
                put("user_activity_rejected_sample_at_ms", 99_000.5)
            }
        )

        assertNull(latest.stepsDaily)
        assertEquals(0L, latest.stepsDailyAtMs)
        assertNull(latest.caloriesDaily)
        assertEquals(0L, latest.caloriesDailyAtMs)
        assertNull(latest.distanceDailyM)
        assertEquals(0L, latest.distanceDailyMAtMs)
        assertNull(latest.stepsDelta)
        assertNull(latest.stepsDeltaWindowMs)
        assertNull(latest.stepsPerMin)
        assertEquals(0L, latest.stepsPerMinAtMs)
        assertNull(latest.distanceDeltaM)
        assertNull(latest.distanceDeltaWindowMs)
        assertNull(latest.distanceMPerMin)
        assertEquals(0L, latest.distanceMPerMinAtMs)
        assertFalse(latest.movementActive)
        assertEquals(0L, latest.movementAtMs)
        assertNull(latest.activityState)
        assertNull(latest.exerciseType)
        assertEquals(0L, latest.activityAtMs)
        assertEquals(0L, latest.dailyMetricRejectedAtMs)
        assertEquals(0L, latest.dailyMetricRejectedSampleAtMs)
        assertEquals(0L, latest.userActivityRejectedAtMs)
        assertEquals(0L, latest.userActivityRejectedSampleAtMs)
        assertFalse(HealthSignalFreshness.hasFreshMovementContext(latest, nowMs = 100_000L))
        assertFalse(HealthSignalFreshness.hasFreshExerciseContext(latest, nowMs = 100_000L))
    }

    @Test
    fun latestHealthCanPreserveInvalidCurrentVitalsForDiagnosticsOnly() {
        val json = JSONObject().apply {
            put("heart_rate_available", true)
            put("heart_rate_bpm", 500.0)
            put("heart_rate_at_ms", 99_000L)
            put("hrv_available", true)
                put("hrv_source", "sensor_type_heart_beat")
            put("hrv_rmssd_ms", 400.0)
            put("hrv_at_ms", 99_000L)
            put("hrv_quality", 0.90)
            put("stress_available", true)
            put("stress_score", 160)
            put("stress_displayable", true)
            put("stress_confidence", 0.90)
            put("stress_short_text", "STR 160!")
            put("stress_at_ms", 99_000L)
        }

        val defaultLatest = HealthMetricsLatest.fromJson(json)
        val diagnosticLatest = HealthMetricsLatest.fromJson(json, preserveInvalidCurrentVitals = true)

        assertNull(defaultLatest.heartRateBpm)
        assertEquals(0L, defaultLatest.heartRateAtMs)
        assertNull(defaultLatest.hrvRmssdMs)
        assertEquals(0L, defaultLatest.hrvAtMs)
        assertNull(defaultLatest.stressScore)
        assertFalse(defaultLatest.stressAvailable)
        assertEquals(500.0, diagnosticLatest.heartRateBpm!!, 0.001)
        assertEquals(99_000L, diagnosticLatest.heartRateAtMs)
        assertEquals(400.0, diagnosticLatest.hrvRmssdMs!!, 0.001)
        assertEquals(99_000L, diagnosticLatest.hrvAtMs)
        assertEquals(160, diagnosticLatest.stressScore)
        assertTrue(diagnosticLatest.stressAvailable)
        assertEquals(
            listOf("stress_invalid_score=160", "hr_invalid_value", "hrv_invalid_value"),
            HealthSignalFreshness.stressSignal(diagnosticLatest, nowMs = 100_000L)
        )
    }

    @Test
    fun latestHealthSummaryCallsOutStaleSignals() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = true,
            heartRateBpm = 84.0,
            heartRateAtMs = 100_000L,
            hrvRmssdMs = 32.0,
            hrvAtMs = 100_000L,
            hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
            stressScore = 62,
            stressLevel = "elevated",
            stressConfidence = 0.6,
            stressShortText = "STR 62",
            stressAtMs = 100_000L
        )

        assertEquals(
            "STR 62 stale · HR stale 10m · HRV stale 10m · 10m ago",
            latest.toSummary(nowMs = 700_000L)
        )
    }

    @Test
    fun latestHealthSummaryCallsOutFutureSignalTimestamps() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = true,
            heartRateBpm = 84.0,
            heartRateAtMs = 106_000L,
            heartRateSource = "health_services_measure",
            hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
            hrvRmssdMs = 32.0,
            hrvAtMs = 106_000L,
            hrvQuality = 0.80,
            stressScore = 62,
            stressAvailable = true,
            stressLevel = "elevated",
            stressConfidence = 0.6,
            stressShortText = "STR 62",
            stressAtMs = 106_000L
        )

        assertEquals(
            "STR 62 timestamp · HR timestamp · HRV timestamp · 0s ago",
            latest.toSummary(nowMs = 100_000L)
        )
        assertEquals(
            listOf("hr_timestamp=future", "hrv_timestamp=future"),
            HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L)
        )
    }

    @Test
    fun latestHealthSummaryUsesStressDisplayPolicyForDisplayableStress() {
        val latest = HealthMetricsLatest(
            stressAvailable = true,
            stressDisplayable = true,
            stressScore = 82,
            stressConfidence = 0.86,
            stressAtMs = 99_000L
        )

        assertEquals(
            "STR 82! (86%) · HR -- · HRV unavailable · no sample",
            latest.toSummary(nowMs = 100_000L)
        )
    }

    @Test
    fun latestHealthSummaryDoesNotPresentLoggedStressAsCurrentStress() {
        val latest = HealthMetricsLatest(
            stressAvailable = true,
            stressDisplayable = true,
            stressScore = 66,
            stressConfidence = 0.40,
            stressAtMs = 99_000L
        )

        assertEquals(
            "STR 66 logged · HR -- · HRV unavailable · no sample",
            latest.toSummary(nowMs = 100_000L)
        )
    }

    @Test
    fun latestHealthSummaryNamesMovementBlockedStressAsSuppressed() {
        val latest = HealthMetricsLatest(
            stressAvailable = true,
            stressDisplayable = true,
            stressScore = 84,
            stressConfidence = 0.88,
            stressAtMs = 99_000L,
            stressDrivers = listOf("movement_context")
        )

        assertEquals(
            "STR 84! suppressed · HR -- · HRV unavailable · no sample",
            latest.toSummary(nowMs = 100_000L)
        )
    }

    @Test
    fun stressFieldsRetainLastKnownScoreWhenCurrentEstimateIsUnavailable() {
        val latest = JSONObject().apply {
            put("stress_available", true)
            put("stress_displayable", true)
            put("stress_score", 64)
            put("stress_confidence", 0.64)
            put("stress_short_text", "STR 64")
            put("stress_label", "Elevated stress 64")
            put("stress_at_ms", 99_000L)
        }

        putLatestStressFields(latest, nowMs = 260_001L)

        assertEquals(64, latest.getInt("stress_score"))
        assertTrue(latest.getBoolean("stress_available"))
        assertFalse(latest.getBoolean("stress_displayable"))
        assertTrue(latest.getBoolean("stress_retained_last_known"))
        assertEquals("stale", latest.getString("stress_display_state"))
        assertEquals("STR 64", WatchFaceMetricLabels.stress(ClawHarkStatus.fromJson(latest.toString()), 260_001L))
    }

    @Test
    fun movementContextKeepsLatestStressValueVisibleWithoutMakingItAlertable() {
        val latest = JSONObject().apply {
            put("heart_rate_available", true)
            put("heart_rate_bpm", 118.0)
            put("heart_rate_at_ms", 99_000L)
            put("heart_rate_source", "health_services_measure")
            put("heart_rate_baseline_bpm", 70.0)
            put("heart_rate_baseline_samples", 8)
            put("movement_active", true)
            put("movement_at_ms", 98_000L)
            put("movement_source", "steps_per_min")
            put("steps_per_min", 42.0)
            put("steps_per_min_at_ms", 98_000L)
        }

        putLatestStressFields(latest, nowMs = 100_000L)
        val status = ClawHarkStatus.fromJson(latest.toString())

        assertTrue(latest.getBoolean("stress_available"))
        assertTrue(latest.has("stress_score"))
        assertFalse(latest.getBoolean("stress_displayable"))
        assertEquals("blocked", latest.getString("stress_display_state"))
        assertTrue(latest.getJSONArray("stress_display_blockers").toString().contains("movement_context"))
        assertFalse(WatchFaceMetricLabels.stress(status, nowMs = 100_000L) == "STR --")
    }

    @Test
    fun latestHealthSummaryTreatsRetainedHrvValueAsUnavailableWhenAvailabilityIsFalse() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = true,
            heartRateBpm = 84.0,
            heartRateAtMs = 100_000L,
            hrvAvailable = false,
            hrvRmssdMs = 32.0,
            hrvAtMs = 100_000L
        )

        assertEquals(
            "STR -- · 84 bpm · HRV unavailable · 0s ago",
            latest.toSummary(nowMs = 100_000L)
        )
    }

    @Test
    fun latestHealthSummaryExplainsFreshHrvWithoutSourceAsProvenanceFault() {
        val latest = HealthMetricsLatest(
            hrvAvailable = true,
            hrvRmssdMs = 32.0,
            hrvAtMs = 100_000L,
            hrvQuality = 0.80
        )

        assertEquals(
            "STR -- · HR -- · HRV source missing · no sample",
            latest.toSummary(nowMs = 100_000L)
        )
    }

    @Test
    fun latestHealthSummaryExplainsStaleHrvWithoutSourceAsProvenanceFault() {
        val latest = HealthMetricsLatest(
            hrvAvailable = true,
            hrvRmssdMs = 32.0,
            hrvAtMs = 100_000L,
            hrvQuality = 0.80
        )

        assertEquals(
            "STR -- · HR -- · HRV source missing · no sample",
            latest.toSummary(nowMs = 700_000L)
        )
    }

    @Test
    fun latestHealthSummaryDoesNotShowAgeForSourceLessUnavailableHeartRate() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = false,
            heartRateBpm = 104.0,
            heartRateAtMs = 99_000L
        )

        assertEquals(
            "STR -- · HR unavailable · HRV unavailable · no sample",
            latest.toSummary(nowMs = 100_000L)
        )
    }

    @Test
    fun latestHealthSummaryUsesFreshAcceptedHrvAgeWhenHeartRateIsMissing() {
        val latest = HealthMetricsLatest(
            hrvAvailable = true,
            hrvSource = "sensor_type_heart_beat",
            hrvRmssdMs = 42.0,
            hrvAtMs = 99_000L,
            hrvQuality = 0.82
        )

        assertEquals(
            "STR -- · HR -- · HRV 42 ms · 1s ago",
            latest.toSummary(nowMs = 100_000L)
        )
    }

    @Test
    fun latestHealthSummaryUsesFreshestAcceptedVitalAge() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = true,
            heartRateBpm = 84.0,
            heartRateAtMs = 100_000L,
            heartRateSource = "health_services_measure",
            hrvAvailable = true,
            hrvSource = "sensor_type_heart_beat",
            hrvRmssdMs = 42.0,
            hrvAtMs = 699_000L,
            hrvQuality = 0.82
        )

        assertEquals(
            "STR -- · HR stale 10m · HRV 42 ms · 1s ago",
            latest.toSummary(nowMs = 700_000L)
        )
    }

    @Test
    fun latestHealthSummaryExplainsRawHeartRateSensorStartupDiagnostics() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = false,
            heartRateAvailabilitySource = "sensor_type_heart_rate",
            heartRateAvailabilityReason = "waiting for heart-rate samples",
            heartRateAvailabilityAtMs = 99_000L
        )

        assertEquals(
            "STR -- · Sensor HR waiting · HRV unavailable · no sample",
            latest.toSummary(nowMs = 100_000L)
        )
    }

    @Test
    fun latestHealthSummaryUsesPassiveHeartRateAvailabilityDiagnostics() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = false,
            passiveHeartRateAvailable = false,
            heartRateAvailabilitySource = "health_services_measure",
            heartRateAvailabilityReason = "sample accepted",
            passiveHeartRateAvailabilitySource = "health_services_passive",
            passiveHeartRateAvailabilityReason = "UNAVAILABLE_DEVICE_OFF_BODY",
            passiveHeartRateAvailabilityAtMs = 99_000L
        )

        assertEquals(
            "STR -- · HR off wrist · HRV unavailable · no sample",
            latest.toSummary(nowMs = 100_000L)
        )
    }

    @Test
    fun latestHealthSummaryShowsWaitingWhenHeartRateSourceIsAvailableWithoutSamples() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = true
        )

        assertEquals(
            "STR -- · HR waiting · HRV unavailable · no sample",
            latest.toSummary(nowMs = 100_000L)
        )
    }

    @Test
    fun latestHealthSummaryExplainsHrvBeatWaitingDiagnostics() {
        val latest = HealthMetricsLatest(
            hrvAvailable = false,
            hrvAvailabilitySource = "sensor_type_heart_beat",
            hrvAvailabilityReason = "waiting for beat events",
            hrvAvailabilityAtMs = 99_000L
        )

        assertEquals(
            "STR -- · HR -- · HRV waiting beats · no sample",
            latest.toSummary(nowMs = 100_000L)
        )
    }

    @Test
    fun latestHealthSummaryIgnoresStaleHrvAvailabilityDiagnostics() {
        val latest = HealthMetricsLatest(
            hrvAvailable = false,
            hrvAvailabilitySource = "sensor_type_heart_beat",
            hrvAvailabilityReason = "registration failed",
            hrvAvailabilityAtMs = 1_000L
        )

        assertEquals(
            "STR -- · HR -- · HRV unavailable · no sample",
            latest.toSummary(nowMs = 500_000L)
        )
    }

    @Test
    fun latestHealthSummaryExplainsFreshHrvRejectedBuildingDiagnostics() {
        val latest = HealthMetricsLatest(
            hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
            hrvRmssdRejectedAtMs = 99_000L,
            hrvRmssdRejectedReason = "insufficient_clean_rr",
            hrvRmssdRejectedCleanRrCount = 6,
            hrvRmssdRejectedRawRrCount = 12
        )

        assertEquals(
            "STR -- · HR -- · HRV building 6/12 · no sample",
            latest.toSummary(nowMs = 100_000L)
        )
    }

    @Test
    fun latestHealthSummaryExplainsFreshNoisyHrvRejectedDiagnostics() {
        val latest = HealthMetricsLatest(
            hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
            hrvRmssdRejectedAtMs = 99_000L,
            hrvRmssdRejectedReason = "excessive_low_confidence_rr",
            hrvRmssdRejectedCleanRrCount = 32,
            hrvRmssdRejectedRawRrCount = 57,
            hrvRmssdRejectedLowConfidenceRrCount = 20
        )

        assertEquals(
            "STR -- · HR -- · HRV noisy 32/57 · no sample",
            latest.toSummary(nowMs = 100_000L)
        )
        assertEquals(
            listOf(
                "hrv_rejected=excessive_low_confidence_rr",
                "hrv_rejected_rr=32/57",
                "hrv_rejected_low_conf_rr=20"
            ),
            HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L)
        )
    }

    @Test
    fun latestHealthSummaryExplainsCurrentLowConfidenceHrvRejectedDiagnostic() {
        val latest = HealthMetricsLatest(
            hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
            hrvRmssdRejectedAtMs = 99_000L,
            hrvRmssdRejectedReason = "current_low_confidence_rr",
            hrvRmssdRejectedCleanRrCount = 56,
            hrvRmssdRejectedRawRrCount = 57,
            hrvRmssdRejectedLowConfidenceRrCount = 1
        )

        assertEquals(
            "STR -- · HR -- · HRV low confidence · no sample",
            latest.toSummary(nowMs = 100_000L)
        )
        assertEquals(
            listOf(
                "hrv_rejected=current_low_confidence_rr",
                "hrv_rejected_rr=56/57",
                "hrv_rejected_low_conf_rr=1"
            ),
            HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L)
        )
    }

    @Test
    fun latestHealthSummaryExplainsCurrentRrArtifactHrvRejectedDiagnostic() {
        val latest = HealthMetricsLatest(
            hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
            hrvRmssdRejectedAtMs = 99_000L,
            hrvRmssdRejectedReason = "current_rr_artifact",
            hrvRmssdRejectedCleanRrCount = 56,
            hrvRmssdRejectedRawRrCount = 57,
            hrvRmssdRejectedRrCount = 1
        )

        assertEquals(
            "STR -- · HR -- · HRV artifact · no sample",
            latest.toSummary(nowMs = 100_000L)
        )
        assertEquals(
            listOf(
                "hrv_rejected=current_rr_artifact",
                "hrv_rejected_rr=56/57"
            ),
            HealthSignalFreshness.stressSignal(latest, nowMs = 100_000L)
        )
    }

    @Test
    fun latestHealthSummaryDoesNotCallLowQualityHrvFresh() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = true,
            heartRateBpm = 84.0,
            heartRateAtMs = 100_000L,
            hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
            hrvRmssdMs = 14.0,
            hrvAtMs = 100_000L,
            hrvQuality = 0.20
        )

        assertEquals(
            "STR -- · 84 bpm · HRV low quality q20% · 0s ago",
            latest.toSummary(nowMs = 100_000L)
        )
    }

    @Test
    fun latestHealthSummaryDoesNotDisplayFreshImplausibleVitals() {
        val latest = HealthMetricsLatest(
            heartRateAvailable = true,
            heartRateBpm = 500.0,
            heartRateAtMs = 100_000L,
            hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
            hrvRmssdMs = 400.0,
            hrvAtMs = 100_000L,
            hrvQuality = 0.90,
            stressScore = 160,
            stressAvailable = true,
            stressShortText = "STR 160",
            stressAtMs = 100_000L
        )

        assertEquals(
            "STR invalid · HR invalid · HRV invalid · 0s ago",
            latest.toSummary(nowMs = 100_000L)
        )
    }
}
