package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthPresentationStatusTest {
    @Test
    fun mapsRecentStressEvidenceScalarsOntoPresentationStatusAndBridgeLatest() {
        val status = healthPresentationStatus(
            latestHealth = HealthMetricsLatest(
                heartRateAvailable = true,
                heartRateBpm = 104.0,
                heartRateAtMs = 99_000L,
                heartRateAvg5mBpm = 78.0,
                heartRateSamples5m = 5,
                hrvAvailable = true,
                hrvSource = "sensor_type_heart_beat",
                hrvRmssdMs = 45.0,
                hrvAtMs = 99_000L,
                hrvQuality = 0.90,
                hrvAvg5mMs = 100.0,
                hrvSamples5m = 5,
                status = "tracking"
            ),
            runtime = HealthPresentationRuntime(
                recording = true,
                pendingChunks = 0,
                uploadsSucceeded = 0,
                uploadsFailed = 0,
                uploadsAttempted = 0,
                driveStatus = "OK",
                lastUnexpected = "None",
                healthUploadStatus = "OK",
                healthUploadRunning = false,
                healthLastUploadedPath = null,
                healthLastFailedPath = null,
                healthLastUploadCompletedMs = 0L,
                healthPending = HealthPendingSummary(batches = 0, bytes = 0L),
                wordsToday = null
            )
        )
        val latest = HealthEvidenceEventFields.latestFrom(status)

        assertEquals(26.0, status.heartRateRecentRiseBpm!!, 0.001)
        assertEquals(78.0, status.heartRateRecentRiseReferenceBpm!!, 0.001)
        assertEquals(55.0, status.hrvRecentDropPct!!, 0.001)
        assertEquals(100.0, status.hrvRecentDropReferenceMs!!, 0.001)
        assertEquals(26.0, latest.heartRateRecentRiseBpm!!, 0.001)
        assertEquals(78.0, latest.heartRateRecentRiseReferenceBpm!!, 0.001)
        assertEquals(55.0, latest.hrvRecentDropPct!!, 0.001)
        assertEquals(100.0, latest.hrvRecentDropReferenceMs!!, 0.001)
    }

    @Test
    fun mapsDriveDiagnosticsOntoPresentationStatusAndEvidenceFields() {
        val latestHealth = HealthMetricsLatest(status = "tracking")
        val status = healthPresentationStatus(
            latestHealth = latestHealth,
            runtime = HealthPresentationRuntime(
                recording = true,
                pendingChunks = 0,
                uploadsSucceeded = 3,
                uploadsFailed = 1,
                uploadsAttempted = 4,
                driveStatus = "Uploaded health batch",
                lastUnexpected = "None",
                driveDiagnostic = DriveDiagnosticSnapshot(
                    operation = "health_upload",
                    stage = "response",
                    success = true,
                    httpCode = 200,
                    atMs = 99_000L,
                    consecutiveFailures = 0,
                    tokenRefreshCount = 2,
                    folderKnown = true,
                    accountEmail = "watch-uploader@example.com",
                    accountDisplayName = "Watch Uploader",
                    accountPermissionId = "perm123",
                    accountIdentityAtMs = 98_500L
                ),
                healthUploadStatus = "OK",
                healthUploadRunning = false,
                healthLastUploadedPath = null,
                healthLastFailedPath = null,
                healthLastUploadCompletedMs = 0L,
                healthPending = HealthPendingSummary(batches = 0, bytes = 0L),
                wordsToday = null
            )
        )
        val json = JSONObject()
        HealthEvidenceEventFields.putInto(json, status, latestHealth, nowMs = 100_000L)

        assertEquals("health_upload", status.driveLastOperation)
        assertEquals("response", status.driveLastStage)
        assertEquals(true, status.driveLastSuccess)
        assertEquals(200, status.driveLastHttpCode)
        assertEquals("watch-uploader@example.com", status.driveAccountEmail)
        assertEquals("health_upload", json.getString("drive_last_operation"))
        assertEquals("watch-uploader@example.com", json.getString("drive_account_email"))
        assertEquals("perm123", json.getString("drive_account_permission_id"))
        assertEquals(98_500L, json.getLong("drive_account_identity_at_ms"))
    }

    @Test
    fun dropsRecentHrvDropScalarsWithoutAcceptedHrvSource() {
        val status = healthPresentationStatus(
            latestHealth = HealthMetricsLatest(
                heartRateAvailable = true,
                heartRateSource = "health_services_measure",
                heartRateBpm = 104.0,
                heartRateAtMs = 99_000L,
                heartRateAvg5mBpm = 78.0,
                heartRateSamples5m = 5,
                hrvAvailable = true,
                hrvRmssdMs = 45.0,
                hrvAtMs = 99_000L,
                hrvQuality = 0.90,
                hrvAvg5mMs = 100.0,
                hrvSamples5m = 5,
                status = "tracking"
            ),
            runtime = HealthPresentationRuntime(
                recording = true,
                pendingChunks = 0,
                uploadsSucceeded = 0,
                uploadsFailed = 0,
                uploadsAttempted = 0,
                driveStatus = "OK",
                lastUnexpected = "None",
                healthUploadStatus = "OK",
                healthUploadRunning = false,
                healthLastUploadedPath = null,
                healthLastFailedPath = null,
                healthLastUploadCompletedMs = 0L,
                healthPending = HealthPendingSummary(batches = 0, bytes = 0L),
                wordsToday = null
            )
        )
        val latest = HealthEvidenceEventFields.latestFrom(status)

        assertNull(status.hrvRecentDropPct)
        assertNull(status.hrvRecentDropReferenceMs)
        assertNull(latest.hrvRecentDropPct)
        assertNull(latest.hrvRecentDropReferenceMs)
    }

    @Test
    fun mapsSamsungConnectionDiagnosticsOntoPresentationStatusAndBridgeLatest() {
        val status = healthPresentationStatus(
            latestHealth = HealthMetricsLatest(
                healthCapabilitiesAtMs = 98_500L,
                samsungHealthSensorSdkAvailable = true,
                samsungHealthPlatformConnected = false,
                samsungHealthConnectionErrorCode = 0,
                samsungHealthConnectionErrorName = "health_platform_package_not_installed",
                samsungHealthConnectionResolutionAvailable = true,
                status = "tracking"
            ),
            runtime = HealthPresentationRuntime(
                recording = true,
                pendingChunks = 0,
                uploadsSucceeded = 0,
                uploadsFailed = 0,
                uploadsAttempted = 0,
                driveStatus = "OK",
                lastUnexpected = "None",
                healthUploadStatus = "OK",
                healthUploadRunning = false,
                healthLastUploadedPath = null,
                healthLastFailedPath = null,
                healthLastUploadCompletedMs = 0L,
                healthPending = HealthPendingSummary(batches = 0, bytes = 0L),
                wordsToday = null
            )
        )
        val latest = HealthEvidenceEventFields.latestFrom(status)
        val bridgeEvidence = JSONObject().apply {
            HealthEvidenceEventFields.putInto(this, status, nowMs = 100_000L)
        }

        assertEquals(true, status.samsungHealthSensorSdkAvailable)
        assertEquals(false, status.samsungHealthPlatformConnected)
        assertEquals(0, status.samsungHealthConnectionErrorCode)
        assertEquals("health_platform_package_not_installed", status.samsungHealthConnectionErrorName)
        assertEquals(true, status.samsungHealthConnectionResolutionAvailable)
        assertEquals(0, latest.samsungHealthConnectionErrorCode)
        assertEquals("health_platform_package_not_installed", latest.samsungHealthConnectionErrorName)
        assertEquals(true, latest.samsungHealthConnectionResolutionAvailable)
        assertEquals(0, bridgeEvidence.getInt("samsung_health_connection_error_code"))
        assertEquals(
            "health_platform_package_not_installed",
            bridgeEvidence.getString("samsung_health_connection_error_name")
        )
        assertEquals(true, bridgeEvidence.getBoolean("samsung_health_connection_resolution_available"))
    }

    @Test
    fun mapsLatestHealthOntoRuntimeStatusForPresentationDecisions() {
        val status = healthPresentationStatus(
            latestHealth = HealthMetricsLatest(
                heartRateAvailable = true,
                heartRateAvailabilityAtMs = 97_000L,
                heartRateAvailabilitySource = "health_services_measure",
                heartRateAvailabilityReason = "callback active",
                heartRateBpm = 116.0,
                heartRateAtMs = 99_000L,
                heartRateBaselineBpm = 72.0,
                heartRateBaselineSamples = 8,
                heartRateAvg1mBpm = 112.0,
                heartRateTrendBpmPerMin = 4.0,
                heartRateSampleQuality = "accepted",
                heartRateRejectedBpm = 180.0,
                heartRateRejectedAtMs = 99_500L,
                heartRateRejectedSampleAtMs = 106_000L,
                heartRateRejectedReason = "future_timestamp",
                hrvAvailable = true,
                hrvAvailabilityAtMs = 97_500L,
                hrvAvailabilitySource = "sensor_type_heart_beat",
                hrvAvailabilityReason = "beat events observed",
                hrvRmssdMs = 34.0,
                hrvAtMs = 98_000L,
                hrvAvg1mMs = 35.0,
                hrvAvg5mMs = 42.0,
                hrvTrendMsPerMin = -2.5,
                hrvSamples1m = 2,
                hrvSamples5m = 6,
                healthCapabilitiesAtMs = 98_500L,
                androidSensorCapabilitiesAtMs = 98_250L,
                healthServicesMeasureDataTypes = listOf("HeartRate"),
                healthServicesPassiveDataTypes = listOf("Daily Steps", "Daily Calories", "Daily Distance"),
                samsungHealthSensorTrackerTypes = listOf("HEART_RATE_CONTINUOUS", "EDA_CONTINUOUS"),
                samsungHealthSensorStartedTrackerTypes = listOf("HEART_RATE_CONTINUOUS", "EDA_CONTINUOUS"),
                samsungHealthSensorSdkAvailable = true,
                samsungHealthPlatformConnected = true,
                samsungHeartRateIbiSupported = true,
                samsungHeartRateTrackerStarted = true,
                samsungPpgContinuousSupported = false,
                samsungEdaContinuousSupported = true,
                samsungEdaTrackerStarted = true,
                samsungMfBiaOnDemandSupported = false,
                heartRateMeasureSupported = true,
                heartRatePassiveSupported = true,
                dailyStepsSupported = true,
                dailyCaloriesSupported = false,
                dailyDistanceSupported = true,
                rawHeartBeatSensorAvailable = false,
                rawHeartBeatSensorName = "Pixel raw beat",
                rawHeartRateSensorAvailable = true,
                rawHeartRateSensorName = "Pixel optical HR",
                passiveHeartRateAvailable = true,
                passiveHeartRateAvailabilityAtMs = 97_100L,
                passiveHeartRateAvailabilitySource = "health_services_passive",
                passiveHeartRateAvailabilityReason = "passive callback active",
                dailyMetricsAvailable = true,
                dailyMetricsAvailabilityAtMs = 97_200L,
                dailyMetricsAvailabilitySource = "health_services_passive",
                dailyMetricsAvailabilityReason = "daily callback active",
                passiveActivityAvailable = true,
                passiveActivityAvailabilityAtMs = 97_300L,
                passiveActivityAvailabilitySource = "health_services_passive",
                passiveActivityAvailabilityReason = "activity callback active",
                edaAvailable = true,
                edaAtMs = 98_750L,
                edaSkinConductanceUs = 4.5,
                edaStatus = 0,
                edaSource = "samsung_health_sensor_eda",
                edaAvailabilityAtMs = 98_700L,
                edaAvailabilitySource = "samsung_health_sensor_eda",
                edaAvailabilityReason = "sample accepted",
                stepsDaily = 8_421.0,
                stepsDailyAtMs = 98_000L,
                caloriesDaily = 1_240.0,
                caloriesDailyAtMs = 98_100L,
                distanceDailyM = 6_200.0,
                distanceDailyMAtMs = 98_200L,
                dailyMetricRejectedMetric = "steps_daily",
                dailyMetricRejectedValue = 99_999.0,
                dailyMetricRejectedAtMs = 99_300L,
                dailyMetricRejectedSampleAtMs = 106_000L,
                dailyMetricRejectedSource = "health_services_passive",
                dailyMetricRejectedReason = "future_timestamp",
                userActivityRejectedState = "USER_ACTIVITY_EXERCISE",
                userActivityRejectedExerciseType = "BIKING",
                userActivityRejectedAtMs = 99_400L,
                userActivityRejectedSampleAtMs = 106_100L,
                userActivityRejectedSource = "health_services",
                userActivityRejectedReason = "future_timestamp",
                stressScore = 82,
                stressLevel = "high",
                stressConfidence = 0.86,
                stressConfidenceTier = "strong",
                stressDisplayable = true,
                stressShortText = "STR 82!",
                stressAtMs = 99_000L,
                stressPrimaryDriver = StressInsightSummary.DRIVER_HRV,
                stressHrOnlyFallback = false,
                stressHrvOnlyFallback = true,
                status = "tracking"
            ),
            runtime = HealthPresentationRuntime(
                recording = true,
                pendingChunks = 1,
                audioSessionId = 42,
                recordingStartedMs = 95_000L,
                totalChunks = 12,
                chunksWithVoice = 7,
                chunksWithoutVoice = 5,
                readErrors = 3,
                recorderServiceRecording = true,
                audioRecordRecordingState = 3,
                audioRecordActive = true,
                micHardwareActive = true,
                micSessionPresent = true,
                micSessionActive = true,
                micSessionObservable = true,
                micRearmAttempts = 1,
                micRearmInFlight = true,
                uploadsSucceeded = 12,
                uploadsFailed = 0,
                uploadsAttempted = 12,
                driveStatus = "OK",
                lastUnexpected = "None",
                audioReadRestartInFlight = true,
                micSilencedBySystem = false,
                batteryLevel = 84,
                batteryCharging = false,
                batteryDrainPercentPerHour = 4.25,
                healthUploadStatus = "OK 1 batch",
                healthUploadRunning = false,
                healthLastUploadedPath = "ClawHark/2026-05-19/health/health_2026-05-19_08-00-00.jsonl",
                healthLastFailedPath = null,
                healthLastUploadCompletedMs = 100_000L,
                healthPending = HealthPendingSummary(
                    batches = 2,
                    bytes = 2048L,
                    oldestBatch = "health_2026-05-19_08-00-00_active.jsonl",
                    newestBatch = "health_2026-05-19_08-05-00.jsonl"
                ),
                wordsToday = 8_421
            )
        )

        val face = DynamicFaceRules.select(status, nowMs = 100_000L)
        val presentation = status.toPresentation(nowMs = 100_000L)
        val bridgeEvidence = JSONObject().apply {
            HealthEvidenceEventFields.putInto(this, status, nowMs = 100_000L)
        }

        assertEquals("heart_rate_high", face!!.mode)
        assertEquals("HR 116", face.largeText)
        assertEquals(true, status.recording)
        assertEquals(true, status.recorderEnabled)
        assertEquals(1, status.pendingChunks)
        assertEquals(42, status.audioSessionId)
        assertEquals(95_000L, status.recordingStartedMs)
        assertEquals(12, status.totalChunks)
        assertEquals(7, status.chunksWithVoice)
        assertEquals(5, status.chunksWithoutVoice)
        assertEquals(3, status.readErrors)
        assertEquals(true, status.recorderServiceRecording)
        assertEquals(3, status.audioRecordRecordingState)
        assertEquals(true, status.audioRecordActive)
        assertEquals(true, status.micHardwareActive)
        assertEquals(true, status.micSessionPresent)
        assertEquals(true, status.micSessionActive)
        assertEquals(true, status.micSessionObservable)
        assertEquals(1, status.micRearmAttempts)
        assertEquals(true, status.micRearmInFlight)
        assertEquals(12, status.uploadsSucceeded)
        assertTrue(status.audioReadRestartInFlight)
        assertEquals(false, status.micSilencedBySystem)
        assertEquals(84, status.batteryLevel)
        assertEquals(false, status.batteryCharging)
        assertEquals(4.25, status.batteryDrainPercentPerHour!!, 0.001)
        assertEquals("tracking", status.healthStatus)
        assertEquals("OK 1 batch", status.healthUploadStatus)
        assertEquals(2, status.healthPendingBatches)
        assertEquals(true, status.passiveHeartRateAvailable)
        assertEquals(98_500L, status.healthCapabilitiesAtMs)
        assertEquals(98_250L, status.androidSensorCapabilitiesAtMs)
        assertEquals(listOf("HeartRate"), status.healthServicesMeasureDataTypes)
        assertEquals(listOf("Daily Steps", "Daily Calories", "Daily Distance"), status.healthServicesPassiveDataTypes)
        assertEquals(listOf("HEART_RATE_CONTINUOUS", "EDA_CONTINUOUS"), status.samsungHealthSensorTrackerTypes)
        assertEquals(listOf("HEART_RATE_CONTINUOUS", "EDA_CONTINUOUS"), status.samsungHealthSensorStartedTrackerTypes)
        assertEquals(true, status.samsungHealthSensorSdkAvailable)
        assertEquals(true, status.samsungHealthPlatformConnected)
        assertEquals(true, status.samsungHeartRateIbiSupported)
        assertEquals(true, status.samsungHeartRateTrackerStarted)
        assertEquals(false, status.samsungPpgContinuousSupported)
        assertEquals(true, status.samsungEdaContinuousSupported)
        assertEquals(true, status.samsungEdaTrackerStarted)
        assertEquals(false, status.samsungMfBiaOnDemandSupported)
        assertEquals(true, status.heartRateMeasureSupported)
        assertEquals(true, status.heartRatePassiveSupported)
        assertEquals(true, status.dailyStepsSupported)
        assertEquals(false, status.dailyCaloriesSupported)
        assertEquals(true, status.dailyDistanceSupported)
        assertEquals(false, status.rawHeartBeatSensorAvailable)
        assertNull(status.rawHeartBeatSensorName)
        assertEquals(true, status.rawHeartRateSensorAvailable)
        assertEquals("Pixel optical HR", status.rawHeartRateSensorName)
        assertEquals(true, status.dailyMetricsAvailable)
        assertEquals(97_200L, status.dailyMetricsAvailabilityAtMs)
        assertEquals("health_services_passive", status.dailyMetricsAvailabilitySource)
        assertEquals("daily callback active", status.dailyMetricsAvailabilityReason)
        assertEquals(true, status.passiveActivityAvailable)
        assertEquals(97_300L, status.passiveActivityAvailabilityAtMs)
        assertEquals("health_services_passive", status.passiveActivityAvailabilitySource)
        assertEquals("activity callback active", status.passiveActivityAvailabilityReason)
        assertEquals(97_100L, status.passiveHeartRateAvailabilityAtMs)
        assertEquals("health_services_passive", status.passiveHeartRateAvailabilitySource)
        assertEquals("passive callback active", status.passiveHeartRateAvailabilityReason)
        assertEquals(true, status.edaAvailable)
        assertEquals(98_750L, status.edaAtMs)
        assertEquals(4.5, status.edaSkinConductanceUs!!, 0.001)
        assertEquals(0, status.edaStatus)
        assertEquals("samsung_health_sensor_eda", status.edaSource)
        assertEquals(98_700L, status.edaAvailabilityAtMs)
        assertEquals("samsung_health_sensor_eda", status.edaAvailabilitySource)
        assertEquals("sample accepted", status.edaAvailabilityReason)
        assertEquals(8_421.0, status.stepsDaily!!, 0.001)
        assertEquals(98_000L, status.stepsDailyAtMs)
        assertEquals(1_240.0, status.caloriesDaily!!, 0.001)
        assertEquals(98_100L, status.caloriesDailyAtMs)
        assertEquals(6_200.0, status.distanceDailyM!!, 0.001)
        assertEquals(98_200L, status.distanceDailyMAtMs)
        assertEquals(180.0, status.heartRateRejectedBpm!!, 0.001)
        assertEquals("accepted", status.heartRateSampleQuality)
        assertEquals("accepted", bridgeEvidence.getString("heart_rate_sample_quality"))
        assertEquals(98_250L, bridgeEvidence.getLong("android_sensor_capabilities_at_ms"))
        assertEquals(
            listOf("HEART_RATE_CONTINUOUS", "EDA_CONTINUOUS"),
            bridgeEvidence.getJSONArray("samsung_health_sensor_tracker_types").toStringList()
        )
        assertEquals(
            listOf("HEART_RATE_CONTINUOUS", "EDA_CONTINUOUS"),
            bridgeEvidence.getJSONArray("samsung_health_sensor_started_tracker_types").toStringList()
        )
        assertEquals(true, bridgeEvidence.getBoolean("samsung_health_sensor_sdk_available"))
        assertEquals(true, bridgeEvidence.getBoolean("samsung_heart_rate_ibi_supported"))
        assertEquals(true, bridgeEvidence.getBoolean("samsung_heart_rate_tracker_started"))
        assertEquals(true, bridgeEvidence.getBoolean("eda_available"))
        assertEquals(4.5, bridgeEvidence.getDouble("eda_skin_conductance_us"), 0.001)
        assertEquals(97_000L, status.heartRateAvailabilityAtMs)
        assertEquals("health_services_measure", status.heartRateAvailabilitySource)
        assertEquals("callback active", status.heartRateAvailabilityReason)
        assertEquals(99_500L, status.heartRateRejectedAtMs)
        assertEquals(106_000L, status.heartRateRejectedSampleAtMs)
        assertEquals("future_timestamp", status.heartRateRejectedReason)
        assertEquals(35.0, status.hrvAvg1mMs!!, 0.001)
        assertEquals(97_500L, status.hrvAvailabilityAtMs)
        assertEquals("sensor_type_heart_beat", status.hrvAvailabilitySource)
        assertEquals("beat events observed", status.hrvAvailabilityReason)
        assertEquals(42.0, status.hrvAvg5mMs!!, 0.001)
        assertEquals(-2.5, status.hrvTrendMsPerMin!!, 0.001)
        assertEquals(2, status.hrvSamples1m)
        assertEquals(6, status.hrvSamples5m)
        assertEquals("steps_daily", status.dailyMetricRejectedMetric)
        assertEquals(99_999.0, status.dailyMetricRejectedValue!!, 0.001)
        assertEquals(99_300L, status.dailyMetricRejectedAtMs)
        assertEquals(106_000L, status.dailyMetricRejectedSampleAtMs)
        assertEquals("health_services_passive", status.dailyMetricRejectedSource)
        assertEquals("future_timestamp", status.dailyMetricRejectedReason)
        assertEquals("USER_ACTIVITY_EXERCISE", status.userActivityRejectedState)
        assertEquals("BIKING", status.userActivityRejectedExerciseType)
        assertEquals(99_400L, status.userActivityRejectedAtMs)
        assertEquals(106_100L, status.userActivityRejectedSampleAtMs)
        assertEquals("health_services", status.userActivityRejectedSource)
        assertEquals("future_timestamp", status.userActivityRejectedReason)
        assertEquals(StressInsightSummary.DRIVER_HRV, status.stressPrimaryDriver)
        assertEquals("strong", status.stressConfidenceTier)
        assertEquals(false, status.stressHrOnlyFallback)
        assertEquals(true, status.stressHrvOnlyFallback)
        assertEquals(8_421, status.wordsToday)
        assertEquals("heart_rate_high", presentation.mode)
        assertTrue(presentation.detailText.contains("8.4k words"))
    }

    @Test
    fun mappedRuntimeMicSilenceOverridesHealthAndDrivePresentationAudit() {
        val nowMs = 500_000L
        val status = healthPresentationStatus(
            latestHealth = HealthMetricsLatest(
                heartRateAvailable = true,
                heartRateBpm = 124.0,
                heartRateAtMs = 499_000L,
                stressScore = 88,
                stressLevel = "high",
                stressConfidence = 0.90,
                stressDisplayable = true,
                stressShortText = "STR 88!",
                stressAtMs = 499_000L
            ),
            runtime = HealthPresentationRuntime(
                recording = false,
                pendingChunks = 0,
                audioSessionId = 99,
                recorderServiceRecording = true,
                audioRecordRecordingState = 3,
                audioRecordActive = true,
                micHardwareActive = false,
                micSessionPresent = true,
                micSessionActive = false,
                micSessionObservable = true,
                uploadsSucceeded = 20,
                uploadsFailed = 0,
                uploadsAttempted = 20,
                driveStatus = "OK",
                lastUnexpected = "None",
                micSilencedBySystem = true,
                healthUploadStatus = "OK 1 batch",
                healthUploadRunning = false,
                healthLastUploadedPath = null,
                healthLastFailedPath = null,
                healthLastUploadCompletedMs = 499_500L,
                healthPending = HealthPendingSummary(batches = 0, bytes = 0L),
                wordsToday = null
            )
        )
        val payload = AgentFacePayload(
            headline = "Drive line one",
            message = "Drive line two. Drive line three."
        )
        val decision = WatchFaceDecisionSelector.select(status, payload, nowMs)
        val presentation = decision.presentation
        val event = ComplicationInsightEvent.toJson(
            presentation = presentation,
            status = status,
            nowMs = nowMs,
            triggerEvent = "periodic-status"
        )
        val dynamicBridge = JSONObject().apply {
            DynamicFaceBridgeFields.putInto(this, decision.selectedDynamicFace, nowMs)
        }

        assertEquals(true, status.micSilencedBySystem)
        assertEquals(false, status.recording)
        assertEquals(true, status.recorderServiceRecording)
        assertEquals(true, status.audioRecordActive)
        assertEquals(true, status.micSessionPresent)
        assertEquals("heart_rate_critical", decision.dynamicCandidate!!.mode)
        assertEquals(null, decision.selectedDynamicFace)
        assertEquals("normal", dynamicBridge.getString("dynamic_face_mode"))
        assertEquals(false, dynamicBridge.getBoolean("dynamic_face_takeover"))
        assertEquals(0, dynamicBridge.getJSONArray("dynamic_face_evidence").length())
        assertEquals("mic_rearm_required", presentation.mode)
        assertEquals("mic_rearm_required", event.getString("complication_mode"))
        assertEquals("Mic muted", event.getString("complication_title"))
        assertTrue(event.getBoolean("complication_warning"))
        assertTrue(event.getJSONArray("complication_evidence").toStringList().contains("Android blocked background mic"))
    }

    @Test
    fun disabledRecorderOverridesDynamicDriveAndLogsNormalDynamicAudit() {
        val nowMs = 520_000L
        val status = healthPresentationStatus(
            latestHealth = HealthMetricsLatest(
                heartRateAvailable = true,
                heartRateBpm = 124.0,
                heartRateAtMs = 519_000L,
                stressScore = 88,
                stressLevel = "high",
                stressConfidence = 0.90,
                stressDisplayable = true,
                stressShortText = "STR 88!",
                stressAtMs = 519_000L
            ),
            runtime = HealthPresentationRuntime(
                recording = false,
                pendingChunks = 0,
                recorderEnabled = false,
                uploadsSucceeded = 20,
                uploadsFailed = 0,
                uploadsAttempted = 20,
                driveStatus = "OK",
                lastUnexpected = "None",
                healthUploadStatus = "OK 1 batch",
                healthUploadRunning = false,
                healthLastUploadedPath = null,
                healthLastFailedPath = null,
                healthLastUploadCompletedMs = 519_500L,
                healthPending = HealthPendingSummary(batches = 0, bytes = 0L),
                wordsToday = null
            )
        )
        val payload = AgentFacePayload(
            headline = "Leave in 12",
            message = "Rain starting soon. Pack jacket.",
            priority = "high",
            watchFaceLines = listOf(
                "Leave in 12",
                "Rain soon",
                "Pack jacket",
                "Train on time"
            )
        )
        val decision = WatchFaceDecisionSelector.select(status, payload, nowMs)
        val dynamicBridge = JSONObject().apply {
            DynamicFaceBridgeFields.putInto(this, decision.selectedDynamicFace, nowMs)
        }

        assertEquals(false, status.recorderEnabled)
        assertEquals("heart_rate_critical", decision.dynamicCandidate!!.mode)
        assertEquals(null, decision.selectedDynamicFace)
        assertEquals("recorder_disabled", decision.presentation.mode)
        assertEquals("Recorder off", decision.presentation.title)
        assertEquals("normal", dynamicBridge.getString("dynamic_face_mode"))
        assertEquals(false, dynamicBridge.getBoolean("dynamic_face_takeover"))
    }

    @Test
    fun mappedRuntimeBatteryFeedsHealthFallbackPresentation() {
        val nowMs = 500_000L
        val status = healthPresentationStatus(
            latestHealth = HealthMetricsLatest(
                passiveHeartRateAvailable = true,
                heartRateBaselineBpm = 70.0
            ),
            runtime = HealthPresentationRuntime(
                recording = true,
                pendingChunks = 0,
                uploadsSucceeded = 20,
                uploadsFailed = 0,
                uploadsAttempted = 20,
                driveStatus = "OK",
                lastUnexpected = "None",
                batteryLevel = 17,
                batteryCharging = true,
                batteryDrainPercentPerHour = 5.5,
                healthUploadStatus = "OK 1 batch",
                healthUploadRunning = false,
                healthLastUploadedPath = null,
                healthLastFailedPath = null,
                healthLastUploadCompletedMs = 499_500L,
                healthPending = HealthPendingSummary(batches = 0, bytes = 0L),
                wordsToday = null
            )
        )
        val presentation = WatchFaceStatusPresentation.select(
            status = status,
            payload = AgentFacePayload.EMPTY,
            nowMs = nowMs
        )

        assertEquals(17, status.batteryLevel)
        assertEquals(true, status.batteryCharging)
        assertEquals(5.5, status.batteryDrainPercentPerHour!!, 0.001)
        assertEquals("watchface_vitals_waiting", presentation.mode)
        assertTrue(presentation.detailText.contains("BAT 17% CHG"))
        assertTrue(presentation.evidence.any { it.contains("BAT 17% CHG") })
        assertTrue(WatchFaceCenterText.lines(presentation).any { it.contains("BAT 17% CHG") })
    }

    @Test
    fun mappedHrvOnlyFallbackSurvivesPresentationDriveAudit() {
        val nowMs = 500_000L
        val status = healthPresentationStatus(
            latestHealth = HealthMetricsLatest(
                hrvAvailable = true,
                hrvRmssdMs = 18.0,
                hrvAtMs = 499_000L,
                hrvQuality = 0.92,
                hrvBaselineRmssdMs = 54.0,
                hrvBaselineSamples = 8,
                hrvAvg5mMs = 24.0,
                hrvTrendMsPerMin = -4.2,
                stressScore = 86,
                stressLevel = "high",
                stressConfidence = 0.58,
                stressDisplayable = true,
                stressShortText = "STR 86!",
                stressAtMs = 499_000L,
                stressPrimaryDriver = StressInsightSummary.DRIVER_HRV,
                stressInsightTitle = "HRV stress",
                stressInsightHeadline = "HRV stress likely",
                stressInsightMessage = "Recovery signal is low. Consider slowing down.",
                stressHrvScore = 96.0,
                stressHeartRateWeight = 0.0,
                stressHrvWeight = 0.55,
                stressHrvOnlyFallback = true,
                stressDrivers = listOf(
                    "hrv_below_baseline_67pct",
                    "hrv_5m_avg_24ms",
                    "hr_unavailable"
                )
            ),
            runtime = HealthPresentationRuntime(
                recording = true,
                pendingChunks = 0,
                uploadsSucceeded = 20,
                uploadsFailed = 0,
                uploadsAttempted = 20,
                driveStatus = "OK",
                lastUnexpected = "None",
                healthUploadStatus = "OK 1 batch",
                healthUploadRunning = false,
                healthLastUploadedPath = "ClawHark/2026-05-19/health/health_2026-05-19_08-00-00.jsonl",
                healthLastFailedPath = null,
                healthLastUploadCompletedMs = 499_500L,
                healthPending = HealthPendingSummary(batches = 0, bytes = 0L),
                wordsToday = null
            )
        )
        val presentation = status.toPresentation(nowMs)

        val event = ComplicationInsightEvent.toJson(
            presentation = presentation,
            status = status,
            nowMs = nowMs,
            triggerEvent = "periodic-status"
        )

        assertEquals("stress_hrv_only", presentation.mode)
        assertEquals("HRV stress", status.stressInsightTitle)
        assertEquals("HRV stress likely", status.stressInsightHeadline)
        assertEquals("Recovery signal is low. Consider slowing down.", status.stressInsightMessage)
        assertEquals(true, event.getBoolean("stress_hrv_only_fallback"))
        assertEquals(false, event.getBoolean("stress_hr_only_fallback"))
        assertEquals(StressInsightSummary.DRIVER_HRV, event.getString("stress_primary_driver"))
        assertEquals("stress_hrv_only", event.getString("complication_mode"))
    }

    private fun JSONArray.toStringList(): List<String> {
        return buildList {
            for (i in 0 until length()) add(getString(i))
        }
    }
}
