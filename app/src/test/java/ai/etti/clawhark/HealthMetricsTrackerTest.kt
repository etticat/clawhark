package ai.etti.clawhark

import android.hardware.SensorManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class HealthMetricsTrackerTest {
    @Test
    fun fallbackHeartRateIngestionClassifiesEveryCallbackWithoutOneHzPersistence() {
        val now = 300_000L
        assertEquals(
            HeartRateIngestOutcome.Accepted,
            fallbackHeartRateIngestOutcome(
                latest = HealthMetricsLatest(),
                bpm = 80.0,
                candidateAtMs = now,
                nowMs = now,
                lastForwardedAtMs = 0L,
                lastForwardedBpm = null
            )
        )
        assertEquals(
            HeartRateIngestOutcome.Rejected,
            fallbackHeartRateIngestOutcome(
                latest = HealthMetricsLatest(),
                bpm = 260.0,
                candidateAtMs = now,
                nowMs = now,
                lastForwardedAtMs = 0L,
                lastForwardedBpm = null
            )
        )
        assertEquals(
            HeartRateIngestOutcome.Deferred,
            fallbackHeartRateIngestOutcome(
                latest = HealthMetricsLatest(
                    heartRateAvailable = true,
                    heartRateBpm = 81.0,
                    heartRateAtMs = now - 1_000L,
                    heartRateSource = "health_services_measure"
                ),
                bpm = 82.0,
                candidateAtMs = now,
                nowMs = now,
                lastForwardedAtMs = 0L,
                lastForwardedBpm = null
            )
        )
        assertEquals(
            HeartRateIngestOutcome.Deduplicated,
            fallbackHeartRateIngestOutcome(
                latest = HealthMetricsLatest(),
                bpm = 80.5,
                candidateAtMs = now,
                nowMs = now,
                lastForwardedAtMs = now - 1_000L,
                lastForwardedBpm = 80.0
            )
        )
    }

    @Test
    fun passiveHealthMonitoringConfigKeepsBudgetedPassiveSignalsForMovementInvestigation() {
        val config = passiveHealthMonitoringConfig(
            HealthPermissionPlan(
                coreMissing = emptyList(),
                passiveActivityMissing = emptyList(),
                passiveHeartRateMissing = emptyList()
            )
        )

        assertTrue(config.heartRate)
        assertTrue(config.dailyMetrics)
        assertTrue(config.userActivity)
        assertTrue(config.hasRequests)
    }

    @Test
    fun passiveHealthMonitoringConfigHonorsMissingPermissions() {
        val missingPassiveHeartRate = passiveHealthMonitoringConfig(
            HealthPermissionPlan(
                coreMissing = emptyList(),
                passiveActivityMissing = emptyList(),
                passiveHeartRateMissing = listOf("missing-background-heart-rate")
            )
        )
        assertFalse(missingPassiveHeartRate.heartRate)
        assertTrue(missingPassiveHeartRate.dailyMetrics)
        assertTrue(missingPassiveHeartRate.userActivity)

        val missingPassiveActivity = passiveHealthMonitoringConfig(
            HealthPermissionPlan(
                coreMissing = emptyList(),
                passiveActivityMissing = listOf("missing-activity"),
                passiveHeartRateMissing = emptyList()
            )
        )
        assertTrue(missingPassiveActivity.heartRate)
        assertFalse(missingPassiveActivity.dailyMetrics)
        assertFalse(missingPassiveActivity.userActivity)

        val missingCoreVitals = passiveHealthMonitoringConfig(
            HealthPermissionPlan(
                coreMissing = listOf("missing-core-hr"),
                passiveActivityMissing = emptyList(),
                passiveHeartRateMissing = emptyList()
            )
        )
        assertFalse(missingCoreVitals.heartRate)
        assertTrue(missingCoreVitals.dailyMetrics)
        assertTrue(missingCoreVitals.userActivity)
    }

    @Test
    fun passiveHealthMonitoringConfigLetsSamsungContinuousHeartRateOwnPrimaryVitals() {
        val config = passiveHealthMonitoringConfig(
            permissionPlan = HealthPermissionPlan(
                coreMissing = emptyList(),
                passiveActivityMissing = emptyList(),
                passiveHeartRateMissing = emptyList()
            ),
            samsungContinuousHeartRateOwnsPrimary = true
        )

        assertFalse(config.heartRate)
        assertTrue(config.dailyMetrics)
        assertTrue(config.userActivity)
        assertTrue(config.hasRequests)
    }

    @Test
    fun passiveHealthMonitoringConfigDropsMovementOnlyWhenAdaptiveBatteryRequiresIt() {
        val config = passiveHealthMonitoringConfig(
            permissionPlan = HealthPermissionPlan(
                coreMissing = emptyList(),
                passiveActivityMissing = emptyList(),
                passiveHeartRateMissing = emptyList()
            ),
            keepPassiveMovementEnabled = false
        )

        assertTrue(config.heartRate)
        assertFalse(config.dailyMetrics)
        assertFalse(config.userActivity)
        assertTrue(config.hasRequests)
    }

    @Test
    fun passiveHealthMonitoringConfigDropsEveryPassiveSensorWhenChargingSuppressesNonMicSensors() {
        val config = passiveHealthMonitoringConfig(
            permissionPlan = HealthPermissionPlan(
                coreMissing = emptyList(),
                passiveActivityMissing = emptyList(),
                passiveHeartRateMissing = emptyList()
            ),
            keepPassiveMovementEnabled = true,
            nonMicSensorTrackingEnabled = false
        )

        assertFalse(config.heartRate)
        assertFalse(config.dailyMetrics)
        assertFalse(config.userActivity)
        assertFalse(config.hasRequests)
    }

    @Test
    fun sleepPauseRequestsOnlyActivityStateWithHealthMonitoringOff() {
        val permissions = HealthPermissionPlan(
            coreMissing = emptyList(),
            passiveActivityMissing = emptyList(),
            passiveHeartRateMissing = emptyList()
        )
        fun config(plan: HealthPermissionPlan) = passiveHealthMonitoringConfig(
            permissionPlan = plan,
            keepPassiveMovementEnabled = false,
            nonMicSensorTrackingEnabled = false,
            sleepPauseEnabled = true
        )
        assertEquals(PassiveHealthMonitoringConfig(false, false, true), config(permissions))
        assertFalse(config(permissions.copy(passiveActivityMissing = listOf("activity recognition"))).hasRequests)
    }

    @Test
    fun accelerometerMovementSummaryUsesMagnitudeVarianceAndDelta() {
        assertEquals(
            1.0,
            accelerometerMagnitudeG(floatArrayOf(0f, 0f, SensorManager.GRAVITY_EARTH)),
            0.001
        )
        val sample = accelerometerSampleG(
            floatArrayOf(
                SensorManager.GRAVITY_EARTH,
                0f,
                0f
            )
        )
        assertNotNull(sample)
        assertEquals(1.0, sample!!.xG, 0.001)
        assertEquals(0.0, sample.yG, 0.001)
        assertEquals(0.0, sample.zG, 0.001)
        assertEquals(1.0, sample.magnitudeG, 0.001)
        assertEquals(
            "insufficient_samples",
            accelerometerMovementActiveReason(
                sampleCount = RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_MIN_SAMPLES - 1,
                stdMagnitudeG = RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_ACTIVE_STD_G,
                maxDeltaG = RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_ACTIVE_MAX_DELTA_G
            )
        )
        assertEquals(
            "below_threshold",
            accelerometerMovementActiveReason(
                sampleCount = RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_MIN_SAMPLES,
                stdMagnitudeG = 0.01,
                maxDeltaG = 0.02
            )
        )
        assertFalse(
            accelerometerMovementActive(
                sampleCount = RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_MIN_SAMPLES,
                stdMagnitudeG = 0.01,
                maxDeltaG = 0.02
            )
        )
        assertTrue(
            accelerometerMovementActive(
                sampleCount = RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_MIN_SAMPLES,
                stdMagnitudeG = RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_ACTIVE_STD_G,
                maxDeltaG = 0.02
            )
        )
        assertEquals(
            "std_magnitude_g",
            accelerometerMovementActiveReason(
                sampleCount = RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_MIN_SAMPLES,
                stdMagnitudeG = RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_ACTIVE_STD_G,
                maxDeltaG = 0.02
            )
        )
        assertTrue(
            accelerometerMovementActive(
                sampleCount = RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_MIN_SAMPLES,
                stdMagnitudeG = 0.01,
                maxDeltaG = RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_ACTIVE_MAX_DELTA_G
            )
        )
        assertEquals(
            "max_delta_g",
            accelerometerMovementActiveReason(
                sampleCount = RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_MIN_SAMPLES,
                stdMagnitudeG = 0.01,
                maxDeltaG = RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_ACTIVE_MAX_DELTA_G
            )
        )
    }

    @Test
    fun wallTimeFromBootDurationUsesCurrentBootWallClockOffset() {
        assertEquals(
            990_000L,
            wallTimeMsFromBootDuration(
                durationFromBootMs = 40_000L,
                nowMs = 1_000_000L,
                elapsedRealtimeMs = 50_000L
            )
        )
    }

    @Test
    fun accelerometerMovementRejectsImplausibleFutureTimestamps() {
        assertTrue(
            shouldAppendAccelerometerMotionSample(
                atMs = 1_000_000L,
                nowMs = 1_000_000L
            )
        )
        assertTrue(
            shouldAppendAccelerometerMotionSample(
                atMs = 1_005_000L,
                nowMs = 1_000_000L
            )
        )
        assertFalse(
            shouldAppendAccelerometerMotionSample(
                atMs = 1_005_001L,
                nowMs = 1_000_000L
            )
        )
    }

    @Test
    fun heartbeatDerivedHeartRateIsFallbackWhenHealthServicesHrIsMissingOrStale() {
        assertTrue(
            shouldAppendHeartbeatDerivedHeartRate(
                latest = HealthMetricsLatest(
                    heartRateAvailable = true,
                    heartRateBpm = 92.0,
                    heartRateAtMs = 100_000L,
                    heartRateSource = "health_services_measure"
                ),
                candidateBpm = 94.0,
                candidateAtMs = 300_000L,
                nowMs = 300_000L
            )
        )
        assertTrue(
            shouldAppendHeartbeatDerivedHeartRate(
                latest = HealthMetricsLatest(heartRateAvailable = false),
                candidateBpm = 88.0,
                candidateAtMs = 300_000L,
                nowMs = 300_000L
            )
        )
    }

    @Test
    fun heartbeatDerivedHeartRateDoesNotOverrideFreshOrNewerAcceptedHr() {
        assertFalse(
            shouldAppendHeartbeatDerivedHeartRate(
                latest = HealthMetricsLatest(
                    heartRateAvailable = true,
                    heartRateBpm = 92.0,
                    heartRateAtMs = 299_000L,
                    heartRateSource = "health_services_measure"
                ),
                candidateBpm = 94.0,
                candidateAtMs = 300_000L,
                nowMs = 300_000L
            )
        )
        assertFalse(
            shouldAppendHeartbeatDerivedHeartRate(
                latest = HealthMetricsLatest(
                    heartRateAvailable = true,
                    heartRateBpm = 92.0,
                    heartRateAtMs = 301_000L,
                    heartRateSource = "health_services_measure"
                ),
                candidateBpm = 94.0,
                candidateAtMs = 300_000L,
                nowMs = 500_000L
            )
        )
    }

    @Test
    fun heartbeatDerivedHeartRateDoesNotOverrideFreshSourceTaggedPrimaryHrWhenAvailabilityIsFalse() {
        assertFalse(
            shouldAppendHeartbeatDerivedHeartRate(
                latest = HealthMetricsLatest(
                    heartRateAvailable = false,
                    heartRateBpm = 92.0,
                    heartRateAtMs = 299_000L,
                    heartRateSource = "health_services_measure"
                ),
                candidateBpm = 94.0,
                candidateAtMs = 300_000L,
                nowMs = 300_000L
            )
        )
    }

    @Test
    fun heartbeatDerivedHeartRateRefreshesOlderRawFallbackSources() {
        assertTrue(
            shouldAppendHeartbeatDerivedHeartRate(
                latest = HealthMetricsLatest(
                    heartRateAvailable = true,
                    heartRateBpm = 86.0,
                    heartRateAtMs = 260_000L,
                    heartRateSource = "sensor_type_heart_beat"
                ),
                candidateBpm = 92.0,
                candidateAtMs = 300_000L,
                nowMs = 300_000L
            )
        )
        assertTrue(
            shouldAppendHeartbeatDerivedHeartRate(
                latest = HealthMetricsLatest(
                    heartRateAvailable = true,
                    heartRateBpm = 86.0,
                    heartRateAtMs = 260_000L,
                    heartRateSource = "sensor_type_heart_rate"
                ),
                candidateBpm = 92.0,
                candidateAtMs = 300_000L,
                nowMs = 300_000L
            )
        )
    }

    @Test
    fun heartbeatDerivedHeartRateRejectsFutureAndOutOfOrderFallbackSamples() {
        assertFalse(
            shouldAppendHeartbeatDerivedHeartRate(
                latest = HealthMetricsLatest(heartRateAvailable = false),
                candidateBpm = 88.0,
                candidateAtMs = 306_000L,
                nowMs = 300_000L
            )
        )
        assertFalse(
            shouldAppendHeartbeatDerivedHeartRate(
                latest = HealthMetricsLatest(
                    heartRateAvailable = true,
                    heartRateBpm = 86.0,
                    heartRateAtMs = 301_000L,
                    heartRateSource = "sensor_type_heart_beat"
                ),
                candidateBpm = 92.0,
                candidateAtMs = 300_000L,
                nowMs = 300_000L
            )
        )
    }

    @Test
    fun heartbeatDerivedHeartRateRequiresPlausibleCandidate() {
        assertFalse(
            shouldAppendHeartbeatDerivedHeartRate(
                latest = HealthMetricsLatest(heartRateAvailable = false),
                candidateBpm = 260.0,
                candidateAtMs = 300_000L,
                nowMs = 300_000L
            )
        )
        assertFalse(
            shouldAppendHeartbeatDerivedHeartRate(
                latest = HealthMetricsLatest(heartRateAvailable = false),
                candidateBpm = 88.0,
                candidateAtMs = 0L,
                nowMs = 300_000L
            )
        )
    }

    @Test
    fun rawHeartRateSensorFallbackDoesNotOverrideFreshPrimaryHr() {
        assertFalse(
            shouldAppendRawHeartRateSensorSample(
                latest = HealthMetricsLatest(
                    heartRateAvailable = true,
                    heartRateBpm = 92.0,
                    heartRateAtMs = 299_000L,
                    heartRateSource = "health_services_measure"
                ),
                candidateAtMs = 300_000L,
                nowMs = 300_000L
            )
        )
        assertFalse(
            shouldAppendRawHeartRateSensorSample(
                latest = HealthMetricsLatest(
                    heartRateAvailable = true,
                    heartRateBpm = 92.0,
                    heartRateAtMs = 299_000L,
                    heartRateSource = "health_services_passive"
                ),
                candidateAtMs = 300_000L,
                nowMs = 300_000L
            )
        )
    }

    @Test
    fun rawHeartRateSensorFallbackDoesNotOverrideFreshSourceTaggedPrimaryHrWhenAvailabilityIsFalse() {
        assertFalse(
            shouldAppendRawHeartRateSensorSample(
                latest = HealthMetricsLatest(
                    heartRateAvailable = false,
                    heartRateBpm = 92.0,
                    heartRateAtMs = 299_000L,
                    heartRateSource = "health_services_measure"
                ),
                candidateAtMs = 300_000L,
                nowMs = 300_000L
            )
        )
    }

    @Test
    fun rawHeartRateSensorFallbackRunsWhenPrimaryHrIsMissingOrStale() {
        assertTrue(
            shouldAppendRawHeartRateSensorSample(
                latest = HealthMetricsLatest(heartRateAvailable = false),
                candidateAtMs = 300_000L,
                nowMs = 300_000L
            )
        )
        assertTrue(
            shouldAppendRawHeartRateSensorSample(
                latest = HealthMetricsLatest(
                    heartRateAvailable = true,
                    heartRateBpm = 92.0,
                    heartRateAtMs = 100_000L,
                    heartRateSource = "health_services_measure"
                ),
                candidateAtMs = 300_000L,
                nowMs = 300_000L
            )
        )
    }

    @Test
    fun rawHeartRateSensorFallbackRefreshesOlderRawFallbackButNotNewerAcceptedHr() {
        assertTrue(
            shouldAppendRawHeartRateSensorSample(
                latest = HealthMetricsLatest(
                    heartRateAvailable = true,
                    heartRateBpm = 86.0,
                    heartRateAtMs = 260_000L,
                    heartRateSource = "sensor_type_heart_beat"
                ),
                candidateAtMs = 300_000L,
                nowMs = 300_000L
            )
        )
        assertTrue(
            shouldAppendRawHeartRateSensorSample(
                latest = HealthMetricsLatest(
                    heartRateAvailable = true,
                    heartRateBpm = 88.0,
                    heartRateAtMs = 280_000L,
                    heartRateSource = "sensor_type_heart_rate"
                ),
                candidateAtMs = 300_000L,
                nowMs = 300_000L
            )
        )
        assertFalse(
            shouldAppendRawHeartRateSensorSample(
                latest = HealthMetricsLatest(
                    heartRateAvailable = true,
                    heartRateBpm = 88.0,
                    heartRateAtMs = 301_000L,
                    heartRateSource = "sensor_type_heart_rate"
                ),
                candidateAtMs = 300_000L,
                nowMs = 300_000L
            )
        )
    }

    @Test
    fun rawHeartbeatConfidenceTreatsMissingOrOutOfRangeAsUncertain() {
        assertEquals(0.82, heartbeatConfidenceOrUncertain(floatArrayOf(0.82f)), 0.001)
        assertEquals(0.0, heartbeatConfidenceOrUncertain(floatArrayOf()), 0.001)
        assertEquals(0.0, heartbeatConfidenceOrUncertain(floatArrayOf(-0.1f)), 0.001)
        assertEquals(0.0, heartbeatConfidenceOrUncertain(floatArrayOf(1.1f)), 0.001)
        assertEquals(0.0, heartbeatConfidenceOrUncertain(floatArrayOf(Float.NaN)), 0.001)
    }

    @Test
    fun rawHeartRateSensorValueAndAccuracyAreNormalizedForStoreQualityChecks() {
        assertEquals(87.5, rawHeartRateBpmOrNaN(floatArrayOf(87.5f)), 0.001)
        assertTrue(rawHeartRateBpmOrNaN(floatArrayOf()).isNaN())
        assertEquals("NO_CONTACT", rawHeartRateAccuracyLabel(SensorManager.SENSOR_STATUS_NO_CONTACT))
        assertEquals("UNRELIABLE", rawHeartRateAccuracyLabel(SensorManager.SENSOR_STATUS_UNRELIABLE))
        assertEquals("ACCURACY_LOW", rawHeartRateAccuracyLabel(SensorManager.SENSOR_STATUS_ACCURACY_LOW))
        assertEquals("ACCURACY_MEDIUM", rawHeartRateAccuracyLabel(SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM))
        assertEquals("ACCURACY_HIGH", rawHeartRateAccuracyLabel(SensorManager.SENSOR_STATUS_ACCURACY_HIGH))
    }

    @Test
    fun heartbeatHrvEventTimestampValidationRejectsMalformedBeatEvents() {
        assertEquals(
            "missing_timestamp",
            heartbeatHrvEventTimestampRejectionReason(
                sensorTimestampNs = 0L,
                atMs = 100_000L,
                nowMs = 100_000L
            )
        )
        assertEquals(
            "future_timestamp",
            heartbeatHrvEventTimestampRejectionReason(
                sensorTimestampNs = 1_000_000_000L,
                atMs = 106_000L,
                nowMs = 100_000L
            )
        )
        assertNull(
            heartbeatHrvEventTimestampRejectionReason(
                sensorTimestampNs = 1_000_000_000L,
                atMs = 100_000L,
                nowMs = 100_000L
            )
        )
        assertEquals(0L, heartbeatHrvRejectedEventAtMs(sensorTimestampNs = 0L, atMs = 100_000L))
        assertEquals(100_000L, heartbeatHrvRejectedEventAtMs(sensorTimestampNs = 1L, atMs = 100_000L))
    }

    @Test
    fun passivePermissionLossRefreshesPlanInsteadOfClearingCoreHeartRateInline() {
        val source = File("src/main/java/ai/etti/clawhark/HealthMetricsTracker.kt").readText()
        val permissionLostBody = source.substringAfter("override fun onPermissionLost()")
            .substringBefore("private val heartbeatListener")

        assertTrue(permissionLostBody.contains("refreshPermissions()"))
        assertFalse(permissionLostBody.contains("store.appendAvailability(\"heart_rate\""))
        assertFalse(permissionLostBody.contains("store.appendAvailability(\"hrv_rmssd\""))
    }

    @Test
    fun heartbeatHrvAvailabilityRequiresValidatedBeatEventsAfterRegistration() {
        val source = File("src/main/java/ai/etti/clawhark/HealthMetricsTracker.kt").readText()
        val startBody = source.substringAfter("private fun startHeartbeatSensorHrv()")
            .substringBefore("private fun markHeartbeatHrvWaitingForBeatEvents()")
        val listenerBody = source.substringAfter("private val heartbeatListener")
            .substringBefore("private fun appendHeartbeatDerivedHeartRateIfUseful")

        assertTrue(startBody.contains("markHeartbeatHrvWaitingForBeatEvents()"))
        assertFalse(startBody.contains("store.appendAvailability(\"hrv_rmssd\", ok"))
        assertTrue(source.contains("store.appendAvailability(\"hrv_rmssd\", false, HEALTH_SOURCE_RAW_HEART_BEAT, \"waiting for beat events\")"))
        assertTrue(listenerBody.contains("heartbeatHrvEventTimestampRejectionReason("))
        assertTrue(listenerBody.contains("markHrvAvailable = false"))
        assertTrue(listenerBody.contains("markHeartbeatHrvBeatObserved()"))
        assertTrue(
            listenerBody.indexOf("heartbeatHrvEventTimestampRejectionReason(") <
                listenerBody.indexOf("markHeartbeatHrvBeatObserved()")
        )
        assertTrue(source.contains("store.appendAvailability(\"hrv_rmssd\", true, HEALTH_SOURCE_RAW_HEART_BEAT, \"beat events observed\")"))
    }

    @Test
    fun heartbeatHrvSensorUsesBatteryPolicyAndIsDisabledByDefault() {
        val source = File("src/main/java/ai/etti/clawhark/HealthMetricsTracker.kt").readText()
        val startBody = source.substringAfter("private fun startHeartbeatSensorHrv()")
            .substringBefore("private fun markHeartbeatHrvWaitingForBeatEvents()")

        assertFalse(RecorderBatteryLifePolicy.RAW_HEARTBEAT_HRV_ENABLED)
        assertTrue(startBody.contains("if (!RecorderBatteryLifePolicy.RAW_HEARTBEAT_HRV_ENABLED)"))
        assertTrue(startBody.contains("disabled by 16h battery policy"))
        assertTrue(source.contains("HEARTBEAT_SENSOR_DELAY_US = RecorderBatteryLifePolicy.HEARTBEAT_SENSOR_DELAY_US"))
        assertTrue(source.contains("HEARTBEAT_MAX_REPORT_LATENCY_US = RecorderBatteryLifePolicy.HEARTBEAT_MAX_REPORT_LATENCY_US"))
        assertTrue(startBody.contains("sensorManager.registerListener("))
        assertTrue(
            startBody.indexOf("if (!RecorderBatteryLifePolicy.RAW_HEARTBEAT_HRV_ENABLED)") <
                startBody.indexOf("sensorManager.registerListener(")
        )
        assertTrue(startBody.contains("HEARTBEAT_SENSOR_DELAY_US"))
        assertTrue(startBody.contains("HEARTBEAT_MAX_REPORT_LATENCY_US"))
    }

    @Test
    fun rawHeartRateSensorFallbackIsRegisteredBesideHealthServicesHr() {
        val source = File("src/main/java/ai/etti/clawhark/HealthMetricsTracker.kt").readText()
        val startBody = source.substringAfter("fun start(")
            .substringBefore("fun refreshPermissions(")
        val refreshBody = source.substringAfter("fun refreshPermissions(")
            .substringBefore("fun stop()")
        val stopBody = source.substringAfter("private fun stopVitalMonitoring(")
            .substringBefore("private fun startHealthServicesHeartRate()")
        val rawStartBody = source.substringAfter("private fun startRawHeartRateSensorFallback()")
            .substringBefore("private fun startHeartbeatSensorHrv()")

        assertTrue(startBody.contains("startHealthServicesHeartRate()"))
        assertTrue(startBody.contains("startRawHeartRateSensorFallback()"))
        assertTrue(refreshBody.contains("startRawHeartRateSensorFallback()"))
        assertTrue(stopBody.contains("sensorManager.unregisterListener(rawHeartRateListener)"))
        assertTrue(source.contains("sensorManager.getDefaultSensor(Sensor.TYPE_HEART_RATE)"))
        assertTrue(source.contains("source = HEALTH_SOURCE_RAW_HEART_RATE"))
        assertTrue(source.contains("private const val HEALTH_SOURCE_RAW_HEART_RATE = RAW_HEART_RATE_HEART_RATE_SOURCE"))
        assertTrue(rawStartBody.contains("store.appendAvailability(\"heart_rate\", false, HEALTH_SOURCE_RAW_HEART_RATE, \"sensor unavailable\")"))
        assertTrue(rawStartBody.contains("store.appendAvailability(\"heart_rate\", false, HEALTH_SOURCE_RAW_HEART_RATE, \"waiting for heart-rate samples\")"))
        assertTrue(rawStartBody.contains("store.appendAvailability(\"heart_rate\", false, HEALTH_SOURCE_RAW_HEART_RATE, \"registration failed\")"))
        assertTrue(rawStartBody.contains("store.appendAvailability(\"heart_rate\", false, HEALTH_SOURCE_RAW_HEART_RATE, e.message)"))
    }

    @Test
    fun samsungRawSensorDiagnosticProbeIsBoundedAndPersistsRealEventValues() {
        val trackerSource = File("src/main/java/ai/etti/clawhark/HealthMetricsTracker.kt").readText()
        val storeSource = File("src/main/java/ai/etti/clawhark/HealthMetricsStore.kt").readText()
        val policySource = File("src/main/java/ai/etti/clawhark/RecorderBatteryLifePolicy.kt").readText()
        val probeBody = trackerSource.substringAfter("private fun startSamsungRawSensorDiagnosticProbe()")
            .substringBefore("private fun stopSamsungRawSensorDiagnosticProbe()")

        assertTrue(RecorderBatteryLifePolicy.SAMSUNG_RAW_SENSOR_DIAGNOSTIC_ENABLED)
        assertTrue(policySource.contains("SAMSUNG_RAW_SENSOR_DIAGNOSTIC_WINDOW_MS = 15 * 1000L"))
        assertTrue(policySource.contains("SAMSUNG_RAW_SENSOR_DIAGNOSTIC_MIN_INTERVAL_MS = 6 * 60 * 60 * 1000L"))
        assertTrue(trackerSource.contains("startSamsungRawSensorDiagnosticProbe()"))
        assertTrue(probeBody.contains("SamsungHealthSensorPolicy.isLikelySamsungDevice()"))
        assertTrue(probeBody.contains("samsungRawSensorProbeLastStartedElapsedMs"))
        assertTrue(probeBody.contains("samsungRawSensorProbeLastCapabilitySignature"))
        assertTrue(probeBody.contains("capabilityChanged"))
        assertTrue(probeBody.contains("!capabilityChanged"))
        assertTrue(probeBody.contains("SAMSUNG_RAW_SENSOR_DIAGNOSTIC_MIN_INTERVAL_MS"))
        assertTrue(probeBody.contains("samsungRawDiagnosticSensors()"))
        assertTrue(trackerSource.contains("private fun samsungRawDiagnosticCapabilitySignature"))
        assertTrue(probeBody.contains("sensorManager.registerListener("))
        assertTrue(probeBody.contains("SAMSUNG_RAW_SENSOR_DIAGNOSTIC_MAX_REPORT_LATENCY_US"))
        assertTrue(probeBody.contains("event.values.copyOf()"))
        assertTrue(probeBody.contains("store.appendSamsungRawSensorProbe("))
        assertTrue(probeBody.contains("Handler(Looper.getMainLooper()).postDelayed"))
        assertTrue(probeBody.contains("RecorderBatteryLifePolicy.SAMSUNG_RAW_SENSOR_DIAGNOSTIC_WINDOW_MS"))
        assertTrue(trackerSource.contains("\"hr_raw\" in identity"))
        assertTrue(trackerSource.contains("\"ecg\" in identity"))
        assertTrue(trackerSource.contains("MAX_SAMSUNG_RAW_DIAGNOSTIC_SENSORS = 6"))
        assertTrue(storeSource.contains("fun appendSamsungRawSensorProbe("))
        assertTrue(storeSource.contains("\"samsung_raw_sensor_probe_samples\""))
        assertTrue(storeSource.contains("\"samsung_raw_sensor_probe_value_sensors\""))
        assertTrue(storeSource.contains("\"sensor_required_permission\""))
        assertTrue(storeSource.contains("\"registration_blocker\""))
        assertTrue(storeSource.contains("requires_samsung_signature_ssensor_permission"))
        assertTrue(storeSource.contains("\"value_raw_hex\""))
        assertTrue(storeSource.contains("\"value_packed_24bit_counts\""))
        assertTrue(storeSource.contains("SamsungRawSensorValueDecoder.decode"))
        assertTrue(storeSource.contains("SAMSUNG_RAW_SENSOR_PROBE_MAX_VALUES = 16"))
    }

    @Test
    fun samsungHealthSensorTrackerFollowsCoreVitalLifecycle() {
        val source = File("src/main/java/ai/etti/clawhark/HealthMetricsTracker.kt").readText()
        val samsungSource = File("src/main/java/ai/etti/clawhark/SamsungHealthSensorSupport.kt").readText()
        val startBody = source.substringAfter("fun start(")
            .substringBefore("fun refreshPermissions(")
        val refreshBody = source.substringAfter("fun refreshPermissions(")
            .substringBefore("fun stop()")
        val publicStopBody = source.substringAfter("fun stop()")
            .substringBefore("private fun stopVitalMonitoring(")
        val stopBody = source.substringAfter("private fun stopVitalMonitoring(")
            .substringBefore("private fun startHealthServicesHeartRate()")

        assertTrue(source.contains("private val samsungHealthSensorTracker = SamsungHealthSensorTracker(context, store)"))
        assertTrue(source.contains("val shouldProbeSamsung = samsungHealthSensorTracker.shouldProbeForDiagnostics()"))
        assertTrue(source.contains("val canTrackSamsungVitals = samsungHealthSensorTracker.canTrackVitals()"))
        assertTrue(source.contains("samsungHealthSensorTracker.appendUnsupportedDeviceSnapshot()"))
        assertTrue(source.contains("if (!permissionPlan.canTrackAnyTelemetry && !shouldProbeSamsung)"))
        assertTrue(source.contains("if (!permissionPlan.canTrackAnyTelemetry && !canTrackSamsungVitals)"))
        assertTrue(startBody.contains("samsungHealthSensorTracker.start("))
        assertTrue(startBody.contains("diagnosticsOnly = !RecorderBatteryLifePolicy.CONTINUOUS_SAMSUNG_HEALTH_SENSOR_TRACKING_ENABLED"))
        assertTrue(startBody.contains("heartRateTrackingEnabled = samsungHeartRateTrackingEnabled()"))
        assertTrue(startBody.contains("edaTrackingEnabled = samsungEdaTrackingEnabled()"))
        assertTrue(refreshBody.contains("samsungHealthSensorTracker.start("))
        assertTrue(refreshBody.contains("diagnosticsOnly = !RecorderBatteryLifePolicy.CONTINUOUS_SAMSUNG_HEALTH_SENSOR_TRACKING_ENABLED"))
        assertTrue(refreshBody.contains("heartRateTrackingEnabled = samsungHeartRateTrackingEnabled()"))
        assertTrue(refreshBody.contains("edaTrackingEnabled = samsungEdaTrackingEnabled()"))
        assertTrue(source.contains("private fun samsungHeartRateTrackingEnabled(): Boolean"))
        assertTrue(source.contains("runtimeAdaptiveBatteryPlan.keepSamsungHrvEnabled"))
        assertTrue(source.contains("private fun samsungEdaTrackingEnabled(): Boolean"))
        assertTrue(source.contains("runtimeAdaptiveBatteryPlan.nonMicSensorTrackingEnabled"))
        assertTrue(refreshBody.contains("stopPortableVitalMonitoring(stopMovement = false)"))
        assertTrue(publicStopBody.contains("if (!running)"))
        assertTrue(publicStopBody.contains("stopAccelerometerMovementSummary()"))
        assertTrue(publicStopBody.contains("stopSamsungRawSensorDiagnosticProbe()"))
        assertTrue(publicStopBody.contains("samsungHealthSensorTracker.stop()"))
        assertTrue(stopBody.contains("samsungHealthSensorTracker.stop()"))
        assertTrue(samsungSource.contains("fun shouldProbeForDiagnostics(): Boolean = shouldProbe()"))
        assertTrue(samsungSource.contains("fun canTrackVitals(): Boolean"))
        assertTrue(samsungSource.contains("return SamsungHealthSensorPolicy.isLikelySamsungDevice()"))
        assertFalse(
            samsungSource.contains(
                "return SamsungHealthSensorPolicy.isLikelySamsungDevice() || SamsungReflectionClasses.isSdkPresent()"
            )
        )
        assertFalse(startBody.substringBefore("if (permissionPlan.canTrackPassiveActivity)").contains("missingOptionalHealthPermissions"))
    }

    @Test
    fun chargingSuppressionClearsSamsungStartedTrackerEvidence() {
        val source = File("src/main/java/ai/etti/clawhark/HealthMetricsTracker.kt").readText()
        val samsungSource = File("src/main/java/ai/etti/clawhark/SamsungHealthSensorSupport.kt").readText()
        val suppressionBody = source.substringAfter("private fun applyChargingSensorSuppressionIfNeeded()")
            .substringBefore("private fun clearChargingSensorSuppressionStateIfNeeded()")
        val stoppedSnapshotBody = samsungSource.substringAfter("fun appendStoppedByPolicySnapshot(reason: String)")
            .substringBefore("fun start(")

        assertTrue(suppressionBody.contains("stopVitalMonitoring()"))
        assertTrue(suppressionBody.contains("samsungHealthSensorTracker.appendStoppedByPolicySnapshot("))
        // The plan's reason is charging_mic_only while charging, or health_monitoring_off
        // when the user turned health sensing off in Settings.
        assertTrue(suppressionBody.contains("runtimeAdaptiveBatteryPlan.sensorSuppressionReason"))
        assertTrue(stoppedSnapshotBody.contains("startedTrackerTypes = emptyList()"))
        assertTrue(stoppedSnapshotBody.contains("continuous trackers stopped by policy"))
        assertTrue(stoppedSnapshotBody.contains("trackerTypes = knownTrackerTypes"))
    }

    @Test
    fun accelerometerMovementSummaryStartsWithoutHealthPermissions() {
        val source = File("src/main/java/ai/etti/clawhark/HealthMetricsTracker.kt").readText()
        val startBody = source.substringAfter("fun start(")
            .substringBefore("fun refreshPermissions(")
        val refreshBody = source.substringAfter("fun refreshPermissions(")
            .substringBefore("fun refreshRuntime(")
        val stopPortableBody = source.substringAfter("private fun stopPortableVitalMonitoring(")
            .substringBefore("private fun startAccelerometerMovementSummary()")

        assertTrue(startBody.contains("startAccelerometerMovementSummary()"))
        assertTrue(
            startBody.indexOf("startAccelerometerMovementSummary()") <
                startBody.indexOf("if (!permissionPlan.canTrackAnyTelemetry && !shouldProbeSamsung)")
        )
        assertTrue(startBody.contains("running = accelerometerMovementRequested"))
        assertFalse(
            startBody.substringAfter("if (!permissionPlan.canTrackAnyTelemetry && !shouldProbeSamsung)")
                .substringBefore("if (!permissionPlan.canTrackAnyTelemetry && !canTrackSamsungVitals)")
                .contains("running = false")
        )
        assertTrue(refreshBody.contains("startAccelerometerMovementSummary()"))
        assertTrue(
            refreshBody.indexOf("startAccelerometerMovementSummary()") <
                refreshBody.indexOf("if (!permissionPlan.canTrackAnyTelemetry && !shouldProbeSamsung)")
        )
        assertTrue(refreshBody.contains("stopVitalMonitoring(stopMovement = false)"))
        assertTrue(refreshBody.contains("stopPortableVitalMonitoring(stopMovement = false)"))
        assertTrue(refreshBody.contains("running = accelerometerMovementRequested"))
        assertTrue(stopPortableBody.contains("if (stopMovement) stopAccelerometerMovementSummary()"))
    }

    @Test
    fun androidSensorCapabilitiesLogInventoryMetadataWithoutPollingAllSensors() {
        val source = File("src/main/java/ai/etti/clawhark/HealthMetricsTracker.kt").readText()
        val appendBody = source.substringAfter("private fun appendSensorCapabilities()")
            .substringBefore("private fun appendHealthServicesCapabilities()")
        val capabilityBody = source.substringAfter("private fun Sensor.toCapability(key: String): HealthSensorCapability")
            .substringBefore("private fun startRawHeartRateSensorFallback()")

        assertTrue(appendBody.contains("sensorManager.getSensorList(Sensor.TYPE_ALL)"))
        assertTrue(appendBody.contains("sensor.samePhysicalSensor(defaultHeartBeat) -> \"heart_beat\""))
        assertTrue(appendBody.contains("sensor.samePhysicalSensor(defaultHeartRate) -> \"heart_rate\""))
        assertFalse(appendBody.contains("registerListener"))
        assertTrue(capabilityBody.contains("stringType = stringType"))
        assertTrue(capabilityBody.contains("minDelayUs = minDelay"))
        assertTrue(capabilityBody.contains("maxDelayUs = maxDelay"))
        assertTrue(capabilityBody.contains("resolution = resolution"))
        assertTrue(capabilityBody.contains("powerMa = power"))
    }

    @Test
    fun healthServicesAvailabilityUsesMeasureAndPassiveSourceNames() {
        val source = File("src/main/java/ai/etti/clawhark/HealthMetricsTracker.kt").readText()
        val measureBody = source.substringAfter("private val measureCallback")
            .substringBefore("private fun appendHealthData")
        val passiveBody = source.substringAfter("private val passiveCallback")
            .substringBefore("private val heartbeatListener")

        assertTrue(measureBody.contains("store.appendAvailability(\"heart_rate\", true, HEALTH_SOURCE_MEASURE"))
        assertTrue(measureBody.contains("store.appendAvailability(\"heart_rate\", false, HEALTH_SOURCE_MEASURE"))
        assertFalse(measureBody.contains("store.appendAvailability(\"heart_rate\", true, \"health_services\""))
        assertFalse(measureBody.contains("store.appendAvailability(\"heart_rate\", false, \"health_services\""))

        assertTrue(passiveBody.contains("store.appendAvailability(\"passive_heart_rate\", true, HEALTH_SOURCE_PASSIVE"))
        assertTrue(passiveBody.contains("store.appendAvailability(\"daily_metrics\", true, HEALTH_SOURCE_PASSIVE"))
        assertTrue(passiveBody.contains("store.appendAvailability(\"passive_activity\", true, HEALTH_SOURCE_PASSIVE"))
        assertTrue(passiveBody.contains("source = HEALTH_SOURCE_PASSIVE"))
        assertFalse(passiveBody.contains("\"health_services\""))
    }

    @Test
    fun healthServicesBatchesAreAppendedChronologically() {
        val source = File("src/main/java/ai/etti/clawhark/HealthMetricsTracker.kt").readText()
        val appendBody = source.substringAfter("private fun appendHealthData")
            .substringBefore("private val passiveCallback")

        assertTrue(appendBody.contains("data.getData(DataType.HEART_RATE_BPM)"))
        assertTrue(appendBody.contains(".sortedBy { it.timeDurationFromBoot.toMillis() }"))
        assertTrue(appendBody.contains("data.getData(DataType.STEPS_DAILY)"))
        assertTrue(appendBody.contains("data.getData(DataType.CALORIES_DAILY)"))
        assertTrue(appendBody.contains("data.getData(DataType.DISTANCE_DAILY)"))
        assertEquals(3, Regex("""\.sortedBy \{ it\.endDurationFromBoot\.toMillis\(\) }""").findAll(appendBody).count())
    }

    @Test
    fun passiveMonitoringRefreshSkipsUnchangedBatteryProfileConfig() {
        val source = File("src/main/java/ai/etti/clawhark/HealthMetricsTracker.kt").readText()
        val startPassiveBody = source.substringAfter("private fun startPassiveMonitoring")
            .substringBefore("private fun currentPassiveMonitoringConfig")

        assertTrue(startPassiveBody.contains("val samsungContinuousHeartRateOwnsPrimary ="))
        assertTrue(startPassiveBody.contains("SamsungHealthSensorPolicy.isLikelySamsungDevice()"))
        assertTrue(startPassiveBody.contains("val passiveConfig = passiveHealthMonitoringConfig("))
        assertTrue(startPassiveBody.contains("samsungContinuousHeartRateOwnsPrimary = samsungContinuousHeartRateOwnsPrimary"))
        assertTrue(startPassiveBody.contains("keepPassiveMovementEnabled = runtimeAdaptiveBatteryPlan.keepPassiveMovementEnabled"))
        assertTrue(startPassiveBody.contains("nonMicSensorTrackingEnabled = runtimeAdaptiveBatteryPlan.nonMicSensorTrackingEnabled"))
        assertTrue(startPassiveBody.contains("superseded by Samsung HEART_RATE_CONTINUOUS for 16h battery policy"))
        assertTrue(startPassiveBody.contains("if (currentPassiveMonitoringConfig() == passiveConfig)"))
        assertTrue(startPassiveBody.contains("Passive Health Services listener already matches 16h battery config"))
        assertTrue(startPassiveBody.contains("passiveHeartRateRequested = passiveConfig.heartRate"))
        assertTrue(startPassiveBody.contains("passiveDailyMetricsRequested = passiveConfig.dailyMetrics"))
        assertTrue(startPassiveBody.contains("passiveActivityRequested = passiveConfig.userActivity"))
        assertTrue(source.contains("private fun currentPassiveMonitoringConfig(): PassiveHealthMonitoringConfig"))
    }

    @Test
    fun healthServicesCapabilityProbeRecordsSynchronousFailures() {
        val source = File("src/main/java/ai/etti/clawhark/HealthMetricsTracker.kt").readText()
        val capabilityBody = source.substringAfter("private fun appendHealthServicesCapabilities()")
            .substringBefore("private fun Sensor.toCapability")

        assertTrue(capabilityBody.contains("try {"))
        assertTrue(capabilityBody.contains("appendCapabilitySnapshotFailure(\"health_services\", e)"))
        assertTrue(capabilityBody.contains("appendCapabilitySnapshotFailure(\"health_services_measure\", e)"))
        assertTrue(capabilityBody.contains("appendCapabilitySnapshotFailure(\"health_services_passive\", e)"))
        assertTrue(capabilityBody.contains("appendCapabilitySnapshotFailure(\"health_services_measure\", t)"))
        assertTrue(capabilityBody.contains("appendCapabilitySnapshotFailure(\"health_services_passive\", t)"))
        assertTrue(source.contains("private fun appendCapabilitySnapshotFailure(source: String, throwable: Throwable)"))
    }
}
