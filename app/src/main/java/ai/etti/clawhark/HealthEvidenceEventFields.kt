package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject

internal fun isRejectedHeartRateFresh(latest: HealthMetricsLatest, nowMs: Long): Boolean {
    val hasRejectedHeartRateDiagnostic = latest.heartRateRejectedReason != null ||
        latest.heartRateRejectedBpm?.isFinite() == true
    return hasRejectedHeartRateDiagnostic &&
        HealthSignalFreshness.isHeartRateFresh(latest.heartRateRejectedAtMs, nowMs)
}

internal fun hasInvalidStressScore(latest: HealthMetricsLatest): Boolean {
    val score = latest.stressScore ?: return false
    return score !in 0..100
}

internal fun isInvalidStressScoreFresh(latest: HealthMetricsLatest, nowMs: Long): Boolean {
    return hasInvalidStressScore(latest) && HealthSignalFreshness.isStressFresh(latest.stressAtMs, nowMs)
}

private fun nonNegativeFiniteDoubleOrNull(value: Double?): Double? {
    return value?.takeIf { it.isFinite() && it >= 0.0 }
}

private fun acceptedDailyStepsPerMinOrNull(value: Double?): Double? {
    return nonNegativeFiniteDoubleOrNull(value)
        ?.takeIf { it <= HealthMetricsMath.MAX_DAILY_STEPS_PER_MIN }
}

private fun acceptedDailyDistanceMPerMinOrNull(value: Double?): Double? {
    return nonNegativeFiniteDoubleOrNull(value)
        ?.takeIf { it <= HealthMetricsMath.MAX_DAILY_DISTANCE_M_PER_MIN }
}

private fun acceptedDailyCaloriesPerMinOrNull(value: Double?): Double? {
    return nonNegativeFiniteDoubleOrNull(value)
        ?.takeIf { it <= HealthMetricsMath.MAX_DAILY_CALORIES_PER_MIN }
}

object HealthEvidenceEventFields {
    fun latestFrom(status: ClawHarkStatus): HealthMetricsLatest {
        return HealthMetricsLatest(
            status = status.healthStatus,
            watchManufacturer = status.watchManufacturer,
            watchBrand = status.watchBrand,
            watchModel = status.watchModel,
            watchDevice = status.watchDevice,
            androidSdkInt = status.androidSdkInt,
            appTargetSdkInt = status.appTargetSdkInt,
            heartRateAvailable = status.heartRateAvailable,
            heartRateMeasureAvailable = status.heartRateMeasureAvailable,
            passiveHeartRateAvailable = status.passiveHeartRateAvailable,
            passiveHeartRateAvailabilityAtMs = status.passiveHeartRateAvailabilityAtMs,
            passiveHeartRateAvailabilitySource = status.passiveHeartRateAvailabilitySource,
            passiveHeartRateAvailabilityReason = status.passiveHeartRateAvailabilityReason,
            heartRateAvailabilityAtMs = status.heartRateAvailabilityAtMs,
            heartRateAvailabilitySource = status.heartRateAvailabilitySource,
            heartRateAvailabilityReason = status.heartRateAvailabilityReason,
            heartRateBpm = status.heartRateBpm,
            heartRateAtMs = status.heartRateAtMs,
            heartRateSource = status.heartRateSource,
            heartRateAccuracy = status.heartRateAccuracy,
            heartRateBaselineBpm = status.heartRateBaselineBpm,
            heartRateBaselineSamples = status.heartRateBaselineSamples,
            heartRateBaselineUpdated = status.heartRateBaselineUpdated,
            heartRateBaselineStatus = status.heartRateBaselineStatus,
            heartRateAvg1mBpm = status.heartRateAvg1mBpm,
            heartRateAvg5mBpm = status.heartRateAvg5mBpm,
            heartRateTrendBpmPerMin = status.heartRateTrendBpmPerMin,
            heartRateSamples1m = status.heartRateSamples1m,
            heartRateSamples5m = status.heartRateSamples5m,
            heartRateSampleQuality = status.heartRateSampleQuality,
            heartRateRejectedBpm = rejectedHeartRateBpmDiagnosticOrNull(
                status.heartRateRejectedBpm,
                status.heartRateRejectedReason
            ),
            heartRateRejectedAtMs = status.heartRateRejectedAtMs,
            heartRateRejectedSampleAtMs = status.heartRateRejectedSampleAtMs,
            heartRateRejectedSource = status.heartRateRejectedSource,
            heartRateRejectedAccuracy = status.heartRateRejectedAccuracy,
            heartRateRejectedReason = status.heartRateRejectedReason,
            heartRateRejectedPreviousBpm = status.heartRateRejectedPreviousBpm,
            heartRateRejectedPreviousAtMs = status.heartRateRejectedPreviousAtMs,
            heartRateRejectedElapsedMs = status.heartRateRejectedElapsedMs,
            hrvRmssdMs = status.hrvRmssdMs,
            hrvAtMs = status.hrvAtMs,
            hrvSource = status.hrvSource,
            hrvAvailable = status.hrvAvailable,
            hrvAvailabilityAtMs = status.hrvAvailabilityAtMs,
            hrvAvailabilitySource = status.hrvAvailabilitySource,
            hrvAvailabilityReason = status.hrvAvailabilityReason,
            hrvQuality = status.hrvQuality,
            hrvWindowMs = status.hrvWindowMs,
            hrvWindowStartMs = status.hrvWindowStartMs,
            hrvWindowEndMs = status.hrvWindowEndMs,
            hrvMeanHeartRateBpm = status.hrvMeanHeartRateBpm,
            hrvSdnnMs = status.hrvSdnnMs,
            hrvPnn50Pct = status.hrvPnn50Pct,
            hrvAvg1mMs = status.hrvAvg1mMs,
            hrvAvg5mMs = status.hrvAvg5mMs,
            hrvTrendMsPerMin = status.hrvTrendMsPerMin,
            hrvSamples1m = status.hrvSamples1m,
            hrvSamples5m = status.hrvSamples5m,
            hrvCleanRrCount = status.hrvCleanRrCount,
            hrvRawRrCount = status.hrvRawRrCount,
            hrvRejectedRrCount = status.hrvRejectedRrCount,
            hrvLowConfidenceRrCount = status.hrvLowConfidenceRrCount,
            hrvSampleQuality = status.hrvSampleQuality,
            hrvRmssdRejectedMs = status.hrvRmssdRejectedMs,
            hrvRmssdRejectedAtMs = status.hrvRmssdRejectedAtMs,
            hrvRmssdRejectedSampleAtMs = status.hrvRmssdRejectedSampleAtMs,
            hrvRmssdRejectedSource = status.hrvRmssdRejectedSource,
            hrvRmssdRejectedReason = status.hrvRmssdRejectedReason,
            hrvRmssdRejectedQuality = status.hrvRmssdRejectedQuality,
            hrvRmssdRejectedWindowMs = status.hrvRmssdRejectedWindowMs,
            hrvRmssdRejectedWindowStartMs = status.hrvRmssdRejectedWindowStartMs,
            hrvRmssdRejectedWindowEndMs = status.hrvRmssdRejectedWindowEndMs,
            hrvRmssdRejectedMeanHeartRateBpm = status.hrvRmssdRejectedMeanHeartRateBpm,
            hrvRmssdRejectedReferenceHeartRateBpm = status.hrvRmssdRejectedReferenceHeartRateBpm,
            hrvRmssdRejectedReferenceHeartRateAtMs = status.hrvRmssdRejectedReferenceHeartRateAtMs,
            hrvRmssdRejectedReferenceHeartRateSource = status.hrvRmssdRejectedReferenceHeartRateSource,
            hrvRmssdRejectedPreviousMs = status.hrvRmssdRejectedPreviousMs,
            hrvRmssdRejectedPreviousAtMs = status.hrvRmssdRejectedPreviousAtMs,
            hrvRmssdRejectedCleanRrCount = status.hrvRmssdRejectedCleanRrCount,
            hrvRmssdRejectedRawRrCount = status.hrvRmssdRejectedRawRrCount,
            hrvRmssdRejectedRrCount = status.hrvRmssdRejectedRrCount,
            hrvRmssdRejectedLowConfidenceRrCount = status.hrvRmssdRejectedLowConfidenceRrCount,
            hrvBaselineRmssdMs = status.hrvBaselineRmssdMs,
            hrvBaselineSamples = status.hrvBaselineSamples,
            hrvBaselineUpdated = status.hrvBaselineUpdated,
            hrvBaselineStatus = status.hrvBaselineStatus,
            dailyMetricsAvailable = status.dailyMetricsAvailable,
            dailyMetricsAvailabilityAtMs = status.dailyMetricsAvailabilityAtMs,
            dailyMetricsAvailabilitySource = status.dailyMetricsAvailabilitySource,
            dailyMetricsAvailabilityReason = status.dailyMetricsAvailabilityReason,
            passiveActivityAvailable = status.passiveActivityAvailable,
            passiveActivityAvailabilityAtMs = status.passiveActivityAvailabilityAtMs,
            passiveActivityAvailabilitySource = status.passiveActivityAvailabilitySource,
            passiveActivityAvailabilityReason = status.passiveActivityAvailabilityReason,
            stepsDaily = status.stepsDaily,
            stepsDailyAtMs = status.stepsDailyAtMs,
            caloriesDaily = status.caloriesDaily,
            caloriesDailyAtMs = status.caloriesDailyAtMs,
            distanceDailyM = status.distanceDailyM,
            distanceDailyMAtMs = status.distanceDailyMAtMs,
            stepsDelta = status.stepsDelta,
            stepsDeltaWindowMs = status.stepsDeltaWindowMs,
            movementActive = status.movementActive,
            movementAtMs = status.movementAtMs,
            movementSource = status.movementSource,
            stepsPerMin = status.stepsPerMin,
            stepsPerMinAtMs = status.stepsPerMinAtMs,
            caloriesDelta = status.caloriesDelta,
            caloriesDeltaWindowMs = status.caloriesDeltaWindowMs,
            caloriesPerMin = status.caloriesPerMin,
            caloriesPerMinAtMs = status.caloriesPerMinAtMs,
            distanceDeltaM = status.distanceDeltaM,
            distanceDeltaWindowMs = status.distanceDeltaWindowMs,
            distanceMPerMin = status.distanceMPerMin,
            distanceMPerMinAtMs = status.distanceMPerMinAtMs,
            activityState = status.activityState,
            exerciseType = status.exerciseType,
            activityAtMs = status.activityAtMs,
            dailyMetricRejectedMetric = status.dailyMetricRejectedMetric,
            dailyMetricRejectedValue = status.dailyMetricRejectedValue,
            dailyMetricRejectedAtMs = status.dailyMetricRejectedAtMs,
            dailyMetricRejectedSampleAtMs = status.dailyMetricRejectedSampleAtMs,
            dailyMetricRejectedSource = status.dailyMetricRejectedSource,
            dailyMetricRejectedReason = status.dailyMetricRejectedReason,
            userActivityRejectedState = status.userActivityRejectedState,
            userActivityRejectedExerciseType = status.userActivityRejectedExerciseType,
            userActivityRejectedAtMs = status.userActivityRejectedAtMs,
            userActivityRejectedSampleAtMs = status.userActivityRejectedSampleAtMs,
            userActivityRejectedSource = status.userActivityRejectedSource,
            userActivityRejectedReason = status.userActivityRejectedReason,
            stressScore = status.stressScore,
            stressAvailable = status.stressAvailable,
            stressLevel = status.stressScore
                ?.takeIf { status.stressAvailable }
                ?.let { StressDisplayPolicy.stressLevel(it, status.stressConfidence) }
                ?: status.stressLevel,
            stressConfidence = status.stressConfidence,
            stressConfidenceTier = status.stressConfidenceTier,
            stressDisplayable = status.stressDisplayable,
            stressDisplayState = status.stressDisplayState,
            stressStaleAfterMs = status.stressStaleAfterMs,
            stressRetainedLastKnown = status.stressRetainedLastKnown,
            stressShortText = status.stressScore
                ?.takeIf { status.stressAvailable }
                ?.let { StressDisplayPolicy.latestStressShortText(it, status.stressConfidence) }
                ?: status.stressShortText,
            stressLabel = status.stressScore
                ?.takeIf { status.stressAvailable }
                ?.let { StressDisplayPolicy.stressLabel(it, status.stressConfidence) }
                ?: status.stressLabel,
            stressAtMs = status.stressAtMs,
            stressCalculatedAtMs = status.stressCalculatedAtMs,
            stressPrimaryDriver = status.stressPrimaryDriver,
            stressInsightTitle = status.stressInsightTitle,
            stressInsightHeadline = status.stressInsightHeadline,
            stressInsightMessage = status.stressInsightMessage,
            stressDrivers = status.stressDrivers,
            stressDisplayBlockers = status.stressDisplayBlockers,
            stressModelVersion = status.stressModelVersion,
            stressHeartRateScore = status.stressHeartRateScore,
            stressHrvScore = status.stressHrvScore,
            stressEdaScore = status.stressEdaScore,
            stressHeartRateWeight = status.stressHeartRateWeight,
            stressHrvWeight = status.stressHrvWeight,
            stressEdaWeight = status.stressEdaWeight,
            stressHeartRateBaselineMaturity = status.stressHeartRateBaselineMaturity,
            stressHrvBaselineMaturity = status.stressHrvBaselineMaturity,
            stressHrvQualityWeight = status.stressHrvQualityWeight,
            stressHrvDiagnosticAdjustment = status.stressHrvDiagnosticAdjustment,
            stressSignalAlignment = status.stressSignalAlignment,
            stressSignalConfidenceAdjustment = status.stressSignalConfidenceAdjustment,
            stressSignalSkewMs = status.stressSignalSkewMs,
            stressHrOnlyFallback = status.stressHrOnlyFallback,
            stressHrvOnlyFallback = status.stressHrvOnlyFallback,
            healthCapabilitiesAtMs = status.healthCapabilitiesAtMs,
            androidSensorCapabilitiesAtMs = status.androidSensorCapabilitiesAtMs,
            healthServicesMeasureDataTypes = status.healthServicesMeasureDataTypes,
            healthServicesPassiveDataTypes = status.healthServicesPassiveDataTypes,
            samsungHealthSensorTrackerTypes = status.samsungHealthSensorTrackerTypes,
            samsungHealthSensorStartedTrackerTypes = status.samsungHealthSensorStartedTrackerTypes,
            samsungHealthSensorTrackerStartErrors = status.samsungHealthSensorTrackerStartErrors,
            samsungHealthSensorCorePermissions = status.samsungHealthSensorCorePermissions,
            samsungHealthSensorAdvancedPermissions = status.samsungHealthSensorAdvancedPermissions,
            samsungHealthSensorMissingCorePermissions = status.samsungHealthSensorMissingCorePermissions,
            samsungHealthSensorMissingAdvancedPermissions = status.samsungHealthSensorMissingAdvancedPermissions,
            samsungHealthSensorSdkAvailable = status.samsungHealthSensorSdkAvailable,
            samsungHealthPlatformConnected = status.samsungHealthPlatformConnected,
            samsungHealthConnectionErrorCode = status.samsungHealthConnectionErrorCode,
            samsungHealthConnectionErrorName = status.samsungHealthConnectionErrorName,
            samsungHealthConnectionResolutionAvailable = status.samsungHealthConnectionResolutionAvailable,
            samsungHeartRateIbiSupported = status.samsungHeartRateIbiSupported,
            samsungHeartRateTrackerStarted = status.samsungHeartRateTrackerStarted,
            samsungHeartRateContinuousRuntime = status.samsungHeartRateContinuousRuntime,
            samsungPpgContinuousSupported = status.samsungPpgContinuousSupported,
            samsungEdaContinuousSupported = status.samsungEdaContinuousSupported,
            samsungEdaTrackerStarted = status.samsungEdaTrackerStarted,
            samsungMfBiaOnDemandSupported = status.samsungMfBiaOnDemandSupported,
            heartRateMeasureSupported = status.heartRateMeasureSupported,
            heartRatePassiveSupported = status.heartRatePassiveSupported,
            dailyStepsSupported = status.dailyStepsSupported,
            dailyCaloriesSupported = status.dailyCaloriesSupported,
            dailyDistanceSupported = status.dailyDistanceSupported,
            rawHeartBeatSensorAvailable = status.rawHeartBeatSensorAvailable,
            rawHeartBeatSensorName = status.rawHeartBeatSensorName
                .takeIf { status.rawHeartBeatSensorAvailable == true },
            rawHeartRateSensorAvailable = status.rawHeartRateSensorAvailable,
            rawHeartRateSensorName = status.rawHeartRateSensorName
                .takeIf { status.rawHeartRateSensorAvailable == true },
            edaAvailable = status.edaAvailable,
            edaAtMs = status.edaAtMs,
            edaSkinConductanceUs = status.edaSkinConductanceUs,
            edaStatus = status.edaStatus,
            edaSource = status.edaSource,
            edaRawTimestamp = status.edaRawTimestamp,
            edaTimestampMode = status.edaTimestampMode,
            edaSampleQuality = status.edaSampleQuality,
            edaAvailabilityAtMs = status.edaAvailabilityAtMs,
            edaAvailabilitySource = status.edaAvailabilitySource,
            edaAvailabilityReason = status.edaAvailabilityReason
        ).also { latest ->
            latest.stressPriorAudit = StressPriorAuditFields(
                scoreBlendedWithPrior = status.stressScoreBlendedWithPrior,
                score = status.stressPriorScore,
                weight = status.stressPriorWeight,
                ageMs = status.stressPriorAgeMs,
                ageMin = status.stressPriorAgeMin,
                source = status.stressPriorSource,
                originalConfidence = status.stressPriorOriginalConfidence,
                requiresFreshPhysiology = status.stressPriorRequiresFreshPhysiology,
                contributesToPhysiology = status.stressPriorContributesToPhysiology
            )
        }
    }

    fun putInto(json: JSONObject, status: ClawHarkStatus, nowMs: Long) {
        putInto(json, status, latestHealth = null, nowMs = nowMs)
    }

    fun putInto(json: JSONObject, status: ClawHarkStatus, latestHealth: HealthMetricsLatest?, nowMs: Long) {
        putRuntimeStatusFields(json, status)
        putHealthUploadFields(json, status)
        putInto(json, latestHealth ?: latestFrom(status), nowMs)
        putStatusExecutorRuntimeFields(json, status)
    }

    private fun putRuntimeStatusFields(json: JSONObject, status: ClawHarkStatus) {
        json.put("recorder_enabled", status.recorderEnabled)
        json.put("recording", status.recording)
        json.put("recorder_service_recording", status.recorderServiceRecording)
        json.put("audio_record_recording_state", status.audioRecordRecordingState)
        json.put("audio_record_active", status.audioRecordActive)
        json.put("mic_hardware_active", status.micHardwareActive)
        json.put("mic_session_present", status.micSessionPresent)
        json.put("mic_session_active", status.micSessionActive)
        json.put("mic_session_observable", status.micSessionObservable)
        if (status.audioSessionId > 0) json.put("audio_session_id", status.audioSessionId)
        if (status.recordingStartedMs > 0) json.put("recording_started_ms", status.recordingStartedMs)
        json.put("total_chunks", status.totalChunks)
        json.put("chunks_with_voice", status.chunksWithVoice)
        json.put("chunks_without_voice", status.chunksWithoutVoice)
        json.put("read_errors", status.readErrors)
        json.put("pending_local_chunks", status.pendingChunks)
        json.put("uploads_succeeded", status.uploadsSucceeded)
        json.put("uploads_failed", status.uploadsFailed)
        json.put("uploads_attempted", status.uploadsAttempted)
        status.recordingUploadStrategy?.takeIf { it.isNotBlank() }?.let {
            json.put("recording_upload_strategy", it)
        }
        if (status.recordingUploadTrickleIntervalMs > 0L) {
            json.put("recording_upload_trickle_interval_ms", status.recordingUploadTrickleIntervalMs)
        }
        status.recordingUploadBatchLimit?.let { json.put("recording_upload_batch_limit", it) }
        status.recordingUploadPendingAtDecision?.let { json.put("recording_upload_pending_at_decision", it) }
        status.recordingUploadExpectedRemainingAfterBatch
            ?.let { json.put("recording_upload_expected_remaining_after_batch", it) }
        status.recordingUploadBudgetReason?.takeIf { it.isNotBlank() }
            ?.let { json.put("recording_upload_budget_reason", it) }
        RecordingUploadBatchEvidence.putInto(
            json = json,
            strategy = status.recordingUploadStrategy,
            batchLimit = status.recordingUploadBatchLimit,
            pendingAtDecision = status.recordingUploadPendingAtDecision,
            expectedRemainingAfterBatch = status.recordingUploadExpectedRemainingAfterBatch,
            lastBatchLimit = status.recordingUploadLastBatchLimit,
            lastBatchPendingAtStart = status.recordingUploadLastBatchPendingAtStart,
            lastBatchAttempted = status.recordingUploadLastBatchAttempted,
            lastBatchSucceeded = status.recordingUploadLastBatchSucceeded,
            lastBatchFailed = status.recordingUploadLastBatchFailed,
            lastBatchRemaining = status.recordingUploadLastBatchRemaining,
            lastBatchReason = status.recordingUploadLastBatchReason
        )
        json.put("recording_upload_warning", status.hasRecordingUploadWarning)
        json.put("last_drive_status", status.driveStatus)
        status.driveLastOperation?.let { json.put("drive_last_operation", it) }
        status.driveLastStage?.let { json.put("drive_last_stage", it) }
        status.driveLastSuccess?.let { json.put("drive_last_success", it) }
        status.driveLastHttpCode?.let { json.put("drive_last_http_code", it) }
        status.driveLastErrorKind?.let { json.put("drive_last_error_kind", it) }
        if (status.driveLastDiagnosticAtMs > 0L) {
            json.put("drive_last_diagnostic_at_ms", status.driveLastDiagnosticAtMs)
        }
        json.put("drive_consecutive_failures", status.driveConsecutiveFailures)
        json.put("drive_token_refresh_count", status.driveTokenRefreshCount)
        status.driveFolderKnown?.let { json.put("drive_folder_known", it) }
        status.driveAccountEmail?.let { json.put("drive_account_email", it) }
        status.driveAccountDisplayName?.let { json.put("drive_account_display_name", it) }
        status.driveAccountPermissionId?.let { json.put("drive_account_permission_id", it) }
        if (status.driveAccountIdentityAtMs > 0L) {
            json.put("drive_account_identity_at_ms", status.driveAccountIdentityAtMs)
        }
        status.driveAccountIdentityErrorKind?.let { json.put("drive_account_identity_error_kind", it) }
        DriveTransferAttributionFields.putInto(json, status.driveTransferAttribution)
        json.put("last_unexpected_status", status.lastUnexpected)
        json.put("mic_silenced_by_system", status.micSilencedBySystem)
        json.put("mic_rearm_attempts", status.micRearmAttempts)
        json.put("mic_rearm_in_flight", status.micRearmInFlight)
        json.put("audio_read_restart_in_flight", status.audioReadRestartInFlight)
        json.put("health_status", status.healthStatus)
        status.appVersionName?.let { json.put("app_version_name", it) }
        status.appVersionCode?.let { json.put("app_version_code", it) }
        json.put("watchface_package_installed", status.watchfacePackageInstalled)
        status.watchfaceVersionName?.let { json.put("watchface_version_name", it) }
        status.watchfaceVersionCode?.let { json.put("watchface_version_code", it) }
        json.put("watchface_version_aligned", status.watchfaceVersionAligned)
        status.batteryLevel
            ?.takeIf { it in 0..100 }
            ?.let { level ->
                json.put("battery_level", level)
                json.put("battery_charging", status.batteryCharging)
                status.batteryDrainPercentPerHour
                    ?.takeIf { it.isFinite() }
                    ?.let { json.put("battery_drain_percent_per_hour", it) }
            }
    }

    private fun putHealthUploadFields(json: JSONObject, status: ClawHarkStatus) {
        json.put("health_upload_status", status.healthUploadStatus)
        json.put("health_upload_running", status.healthUploadRunning)
        json.put("health_upload_warning", status.hasHealthUploadWarning)
        status.healthLastUploadedPath?.let { json.put("health_last_uploaded_path", it) }
        status.healthLastFailedPath?.let { json.put("health_last_failed_path", it) }
        if (status.healthLastUploadCompletedMs > 0L) {
            json.put("health_last_upload_completed_ms", status.healthLastUploadCompletedMs)
        }
        json.put("health_pending_batches", status.healthPendingBatches)
        json.put("health_pending_bytes", status.healthPendingBytes)
        status.healthOldestPendingBatch?.let { json.put("health_oldest_pending_batch", it) }
        status.healthNewestPendingBatch?.let { json.put("health_newest_pending_batch", it) }
    }

    private fun putStatusExecutorRuntimeFields(json: JSONObject, status: ClawHarkStatus) {
        val micDecision = MicExecutionContract.evaluate(status)
        MicContractEvidenceFields.putInto(json, micDecision)
        AdaptiveBatteryEvidenceFields.putInto(json, status, micDecision)
        CapabilityEvidenceFields.putInto(json, status)
    }

    fun putInto(json: JSONObject, rawLatest: HealthMetricsLatest, nowMs: Long) {
        clearOptionalEvidenceFields(json)

        val invalidHeartRateFresh = hasHeartRateEvidenceProvenance(
            heartRateAvailable = rawLatest.heartRateAvailable,
            heartRateSource = rawLatest.heartRateSource
        ) &&
            rawLatest.heartRateBpm != null &&
            acceptedHeartRateBpmOrNull(rawLatest.heartRateBpm) == null &&
            HealthSignalFreshness.isHeartRateFresh(rawLatest.heartRateAtMs, nowMs)
        val invalidHrvFresh = hasHrvEvidenceProvenance(
            hrvAvailable = rawLatest.hrvAvailable,
            hrvSource = rawLatest.hrvSource
        ) &&
            rawLatest.hrvRmssdMs != null &&
            acceptedHrvRmssdMsOrNull(rawLatest.hrvRmssdMs) == null &&
            HealthSignalFreshness.isHrvFresh(rawLatest.hrvAtMs, nowMs)
        val invalidStressScoreFresh = isInvalidStressScoreFresh(rawLatest, nowMs)
        val latest = rawLatest.sanitizedForEvidence()
        val heartRateSampleTracked = hasHeartRateEvidenceProvenance(
            heartRateAvailable = latest.heartRateAvailable,
            heartRateSource = latest.heartRateSource
        ) &&
            latest.heartRateBpm != null
        val heartRateFresh = heartRateSampleTracked &&
            HealthSignalFreshness.isHeartRateFresh(latest.heartRateAtMs, nowMs)
        val rejectedHeartRateFresh = isRejectedHeartRateFresh(latest, nowMs)
        val hrvSampleTracked = latest.hrvAvailable && latest.hrvRmssdMs != null
        val hrvTimestampFresh = hrvSampleTracked &&
            HealthSignalFreshness.isHrvFresh(latest.hrvAtMs, nowMs)
        val hrvFresh = hrvTimestampFresh && HealthMetricsMath.isHrvSampleQualityUsable(latest.hrvQuality)
        val rejectedHrvFresh = isRejectedHrvFresh(latest, nowMs)
        val edaHasEvidenceProvenance = hasEdaEvidenceProvenance(
            edaAvailable = latest.edaAvailable,
            edaSource = latest.edaSource
        )
        val edaSampleQualityAllowsAccepted = sampleQualityAllowsAcceptedCurrentSample(latest.edaSampleQuality)
        val edaSampleTracked = edaHasEvidenceProvenance &&
            HealthMetricsMath.acceptedEdaSkinConductanceUsOrNull(latest.edaSkinConductanceUs) != null &&
            edaSampleQualityAllowsAccepted
        val edaTimestampFresh = edaHasEvidenceProvenance &&
            latest.edaSkinConductanceUs != null &&
            HealthSignalFreshness.isEdaFresh(latest.edaAtMs, nowMs)
        val edaFresh = edaTimestampFresh &&
            HealthMetricsMath.acceptedEdaSkinConductanceUsOrNull(latest.edaSkinConductanceUs) != null &&
            edaSampleQualityAllowsAccepted
        val invalidEdaFresh = edaTimestampFresh &&
            edaSampleQualityAllowsAccepted &&
            HealthMetricsMath.acceptedEdaSkinConductanceUsOrNull(latest.edaSkinConductanceUs) == null
        val stressDisplayDecision = StressDisplayPolicy.displayDecision(latest, nowMs)
        val stressAvailable = stressDisplayDecision.available
        val stressScore = stressDisplayDecision.score
        val stressEvidenceFresh = HealthSignalFreshness.isStressFresh(latest.stressAtMs, nowMs)
        val retainedStressForAudit = latest.stressRetainedLastKnown &&
            stressScore != null &&
            latest.stressAtMs > 0L &&
            !invalidStressScoreFresh
        val stressFresh = stressAvailable && stressEvidenceFresh
        val freshStressDrivers = HealthSignalFreshness.stressDrivers(latest, nowMs)
        val movementContext = HealthSignalFreshness.movementContext(latest, nowMs)
        val movementFresh = movementContext != null
        val stepsRateFresh = HealthSignalFreshness.isFreshPlausibleStepsRate(
            latest.stepsPerMin,
            latest.stepsPerMinAtMs,
            nowMs
        )
        val distanceRateFresh = HealthSignalFreshness.isFreshPlausibleDistanceRate(
            latest.distanceMPerMin,
            latest.distanceMPerMinAtMs,
            nowMs
        )
        val caloriesRateFresh = HealthSignalFreshness.isFreshPlausibleCaloriesRate(
            latest.caloriesPerMin,
            latest.caloriesPerMinAtMs,
            nowMs
        )
        val activityFresh = HealthSignalFreshness.isActivityFresh(latest.activityAtMs, nowMs)
        val exerciseFresh = HealthSignalFreshness.hasFreshExerciseContext(latest, nowMs)
        val rejectedDailyMetricFresh = latest.dailyMetricRejectedReason != null &&
            HealthSignalFreshness.isMovementContextFresh(latest.dailyMetricRejectedAtMs, nowMs)
        val rejectedUserActivityFresh = latest.userActivityRejectedReason != null &&
            HealthSignalFreshness.isMovementContextFresh(latest.userActivityRejectedAtMs, nowMs)
        val heartRatePresentation = HeartRatePresentation.select(rawLatest, nowMs)
        val hrvPresentation = HrvPresentationCopy.select(rawLatest, nowMs)

        json.put("health_status", latest.status)
        latest.watchManufacturer?.takeIf { it.isNotBlank() }?.let { json.put("watch_manufacturer", it) }
        latest.watchBrand?.takeIf { it.isNotBlank() }?.let { json.put("watch_brand", it) }
        latest.watchModel?.takeIf { it.isNotBlank() }?.let { json.put("watch_model", it) }
        latest.watchDevice?.takeIf { it.isNotBlank() }?.let { json.put("watch_device", it) }
        latest.androidSdkInt?.takeIf { it > 0 }?.let { json.put("android_sdk_int", it) }
        json.put("heart_rate_available", latest.heartRateAvailable)
        json.put("heart_rate_measure_available", latest.heartRateMeasureAvailable)
        json.put("passive_heart_rate_available", latest.passiveHeartRateAvailable)
        putAvailabilityDiagnosticFields(
            json = json,
            prefix = "passive_heart_rate",
            atMs = latest.passiveHeartRateAvailabilityAtMs,
            source = latest.passiveHeartRateAvailabilitySource,
            reason = latest.passiveHeartRateAvailabilityReason
        )
        if (latest.healthCapabilitiesAtMs > 0L) json.put("health_capabilities_at_ms", latest.healthCapabilitiesAtMs)
        if (latest.androidSensorCapabilitiesAtMs > 0L) {
            json.put("android_sensor_capabilities_at_ms", latest.androidSensorCapabilitiesAtMs)
        }
        latest.appTargetSdkInt?.takeIf { it > 0 }?.let { json.put("app_target_sdk_int", it) }
        json.put("health_services_measure_data_types", JSONArray(latest.healthServicesMeasureDataTypes))
        json.put("health_services_passive_data_types", JSONArray(latest.healthServicesPassiveDataTypes))
        json.put("samsung_health_sensor_tracker_types", JSONArray(latest.samsungHealthSensorTrackerTypes))
        json.put(
            "samsung_health_sensor_started_tracker_types",
            JSONArray(latest.samsungHealthSensorStartedTrackerTypes)
        )
        json.put(
            "samsung_health_sensor_tracker_start_errors",
            JSONArray(latest.samsungHealthSensorTrackerStartErrors)
        )
        json.put(
            "samsung_health_sensor_core_permissions",
            JSONArray(latest.samsungHealthSensorCorePermissions)
        )
        json.put(
            "samsung_health_sensor_advanced_permissions",
            JSONArray(latest.samsungHealthSensorAdvancedPermissions)
        )
        json.put(
            "samsung_health_sensor_missing_core_permissions",
            JSONArray(latest.samsungHealthSensorMissingCorePermissions)
        )
        json.put(
            "samsung_health_sensor_missing_advanced_permissions",
            JSONArray(latest.samsungHealthSensorMissingAdvancedPermissions)
        )
        latest.samsungHealthSensorSdkAvailable?.let { json.put("samsung_health_sensor_sdk_available", it) }
        latest.samsungHealthPlatformConnected?.let { json.put("samsung_health_platform_connected", it) }
        latest.samsungHealthConnectionErrorCode?.let { json.put("samsung_health_connection_error_code", it) }
        latest.samsungHealthConnectionErrorName?.takeIf { it.isNotBlank() }
            ?.let { json.put("samsung_health_connection_error_name", it) }
        latest.samsungHealthConnectionResolutionAvailable
            ?.let { json.put("samsung_health_connection_resolution_available", it) }
        latest.samsungHeartRateIbiSupported?.let { json.put("samsung_heart_rate_ibi_supported", it) }
        latest.samsungHeartRateTrackerStarted?.let { json.put("samsung_heart_rate_tracker_started", it) }
        latest.samsungHeartRateContinuousRuntime.putInto(json)
        latest.samsungPpgContinuousSupported?.let { json.put("samsung_ppg_continuous_supported", it) }
        latest.samsungEdaContinuousSupported?.let { json.put("samsung_eda_continuous_supported", it) }
        latest.samsungEdaTrackerStarted?.let { json.put("samsung_eda_tracker_started", it) }
        latest.samsungMfBiaOnDemandSupported?.let { json.put("samsung_mf_bia_on_demand_supported", it) }
        if (latest.samsungRawSensorProbeAtMs > 0L) {
            json.put("samsung_raw_sensor_probe_at_ms", latest.samsungRawSensorProbeAtMs)
            latest.samsungRawSensorProbeLast?.let { json.put("samsung_raw_sensor_probe_last", it) }
            latest.samsungRawSensorProbeSamples?.let { json.put("samsung_raw_sensor_probe_samples", it) }
            json.put("samsung_raw_sensor_probe_value_sensors", JSONArray(latest.samsungRawSensorProbeValueSensors))
        }
        latest.heartRateMeasureSupported?.let { json.put("heart_rate_measure_supported", it) }
        latest.heartRatePassiveSupported?.let { json.put("heart_rate_passive_supported", it) }
        latest.dailyStepsSupported?.let { json.put("daily_steps_supported", it) }
        latest.dailyCaloriesSupported?.let { json.put("daily_calories_supported", it) }
        latest.dailyDistanceSupported?.let { json.put("daily_distance_supported", it) }
        latest.rawHeartBeatSensorAvailable?.let { json.put("raw_heart_beat_sensor_available", it) }
        latest.rawHeartBeatSensorName
            ?.takeIf { latest.rawHeartBeatSensorAvailable == true }
            ?.let { json.put("raw_heart_beat_sensor_name", it) }
        latest.rawHeartRateSensorAvailable?.let { json.put("raw_heart_rate_sensor_available", it) }
        latest.rawHeartRateSensorName
            ?.takeIf { latest.rawHeartRateSensorAvailable == true }
            ?.let { json.put("raw_heart_rate_sensor_name", it) }
        json.put("eda_available", latest.edaAvailable)
        latest.edaSkinConductanceUs?.let { json.put("eda_skin_conductance_us", it) }
        if (latest.edaAtMs > 0L) json.put("eda_at_ms", latest.edaAtMs)
        latest.edaStatus?.let { json.put("eda_status", it) }
        latest.edaSource?.let { json.put("eda_source", it) }
        latest.edaRawTimestamp?.let { json.put("eda_raw_timestamp", it) }
        latest.edaTimestampMode?.let { json.put("eda_timestamp_mode", it) }
        latest.edaSampleQuality?.let { json.put("eda_sample_quality", it) }
        json.put("eda_fresh", edaFresh)
        json.put("eda_invalid_value_fresh", invalidEdaFresh)
        putSampleFreshnessFields(
            json = json,
            prefix = "eda",
            hasAcceptedSample = edaSampleTracked,
            atMs = latest.edaAtMs,
            nowMs = nowMs,
            staleAfterMs = HealthSignalFreshness.EDA_MS
        )
        putAvailabilityDiagnosticFields(
            json = json,
            prefix = "heart_rate",
            atMs = latest.heartRateAvailabilityAtMs,
            source = latest.heartRateAvailabilitySource,
            reason = latest.heartRateAvailabilityReason
        )
        json.put("heart_rate_fresh", heartRateFresh)
        json.put("heart_rate_invalid_value_fresh", invalidHeartRateFresh)
        json.put("heart_rate_rejected_fresh", rejectedHeartRateFresh)
        putSampleFreshnessFields(
            json = json,
            prefix = "heart_rate",
            hasAcceptedSample = heartRateSampleTracked,
            atMs = latest.heartRateAtMs,
            nowMs = nowMs,
            staleAfterMs = HealthSignalFreshness.HEART_RATE_MS
        )
        putHeartRateBaselineAuditFields(json, latest)
        putHeartRatePresentation(json, heartRatePresentation, nowMs)
        putHrvPresentation(json, hrvPresentation)
        json.put("hrv_available", latest.hrvAvailable)
        putAvailabilityDiagnosticFields(
            json = json,
            prefix = "hrv",
            atMs = latest.hrvAvailabilityAtMs,
            source = latest.hrvAvailabilitySource,
            reason = latest.hrvAvailabilityReason
        )
        json.put("hrv_fresh", hrvFresh)
        json.put("hrv_invalid_value_fresh", invalidHrvFresh)
        json.put("hrv_rejected_fresh", rejectedHrvFresh)
        putSampleFreshnessFields(
            json = json,
            prefix = "hrv",
            hasAcceptedSample = hrvSampleTracked,
            atMs = latest.hrvAtMs,
            nowMs = nowMs,
            staleAfterMs = HealthSignalFreshness.HRV_MS
        )
        putHrvBaselineAuditFields(json, latest)
        json.put("daily_metrics_available", latest.dailyMetricsAvailable)
        putAvailabilityDiagnosticFields(
            json = json,
            prefix = "daily_metrics",
            atMs = latest.dailyMetricsAvailabilityAtMs,
            source = latest.dailyMetricsAvailabilitySource,
            reason = latest.dailyMetricsAvailabilityReason
        )
        json.put("passive_activity_available", latest.passiveActivityAvailable)
        putAvailabilityDiagnosticFields(
            json = json,
            prefix = "passive_activity",
            atMs = latest.passiveActivityAvailabilityAtMs,
            source = latest.passiveActivityAvailabilitySource,
            reason = latest.passiveActivityAvailabilityReason
        )
        json.put("daily_metric_rejected_fresh", rejectedDailyMetricFresh)
        json.put("user_activity_rejected_fresh", rejectedUserActivityFresh)
        json.put("movement_fresh", movementFresh)
        json.put("activity_fresh", activityFresh)
        json.put("exercise_fresh", exerciseFresh)
        json.put("stress_available", stressAvailable)
        json.put("stress_fresh", stressFresh)
        json.put("stress_invalid_score_fresh", invalidStressScoreFresh)
        val stressDisplayBlockers = stressDisplayDecision.displayBlockers
        json.put("stress_displayable", stressDisplayDecision.displayable)
        json.put("stress_confidence_tier", stressDisplayDecision.confidenceTier)
        json.put("stress_display_state", stressDisplayDecision.displayState)
        if (latest.stressRetainedLastKnown) {
            json.put("stress_retained_last_known", true)
        }
        if (invalidStressScoreFresh) {
            rawLatest.stressScore?.let { json.put("stress_invalid_score", it) }
            json.put("stress_invalid_at_ms", rawLatest.stressAtMs)
        }
        StressDisplayPolicy.staleAfterMs(latest.stressAtMs)?.let { json.put("stress_stale_after_ms", it) }
        if (latest.stressCalculatedAtMs > 0L) {
            json.put("stress_calculated_at_ms", latest.stressCalculatedAtMs)
        }
        if (stressFresh) {
            json.put(
                "stress_confidence_line",
                StressSignalCopy.confidenceLine(latest.stressConfidence, latest.stressSignalAlignment)
            )
            StressSignalCopy.alignmentBadge(latest.stressSignalAlignment)
                ?.let { json.put("stress_signal_badge", it) }
        }
        json.put("stress_drivers", JSONArray(freshStressDrivers))
        val stressInsightSummary = if (stressEvidenceFresh && (stressAvailable || freshStressDrivers.isNotEmpty())) {
            StressInsightSummary.fromComponents(
                drivers = freshStressDrivers,
                heartRateScore = latest.stressHeartRateScore,
                hrvScore = latest.stressHrvScore,
                edaScore = latest.stressEdaScore,
                heartRateWeight = latest.stressHeartRateWeight,
                hrvWeight = latest.stressHrvWeight,
                edaWeight = latest.stressEdaWeight,
                hrOnlyFallback = latest.stressHrOnlyFallback,
                hrvOnlyFallback = latest.stressHrvOnlyFallback,
                explicitPrimaryDriver = latest.stressPrimaryDriver
            ).withDisplayCopy(
                title = latest.stressInsightTitle,
                headline = latest.stressInsightHeadline,
                message = latest.stressInsightMessage
            )
        } else {
            null
        }
        if (stressInsightSummary != null &&
            stressInsightSummary.primaryDriver != StressInsightSummary.DRIVER_UNKNOWN
        ) {
            val stressInsightLevel = stressScore
                ?.let { StressDisplayPolicy.stressLevel(it, latest.stressConfidence) }
                ?: latest.stressLevel
            json.put("stress_primary_driver", stressInsightSummary.primaryDriver)
            json.put("stress_insight_title", stressInsightSummary.watchTitle)
            json.put("stress_insight_headline", stressInsightSummary.headlineForLevel(stressInsightLevel))
            json.put("stress_insight_message", stressInsightSummary.message)
        } else {
            json.remove("stress_primary_driver")
            json.remove("stress_insight_title")
            json.remove("stress_insight_headline")
            json.remove("stress_insight_message")
        }
        json.put(
            "stress_display_blockers",
            JSONArray(stressDisplayBlockers)
        )
        RecentStressEvidenceFields.putInto(json, latest, nowMs)
        putRetainedStressPriorAuditFields(json, latest, nowMs)
        json.put("stress_signal", JSONArray(HealthSignalFreshness.stressSignal(rawLatest, nowMs)))

        if (heartRateFresh) {
            latest.heartRateBpm?.let { json.put("heart_rate_bpm", it) }
            json.put("heart_rate_at_ms", latest.heartRateAtMs)
            latest.heartRateSource?.let { json.put("heart_rate_source", it) }
            latest.heartRateAccuracy?.let { json.put("heart_rate_accuracy", it) }
            HealthMetricsMath.acceptedRollingHeartRateAvg1mBpmOrNull(
                latest.heartRateAvg1mBpm,
                latest.heartRateSamples1m
            )?.let { json.put("heart_rate_1m_avg_bpm", it) }
            HealthMetricsMath.acceptedRollingHeartRateAvg5mBpmOrNull(
                latest.heartRateAvg5mBpm,
                latest.heartRateSamples5m
            )?.let { json.put("heart_rate_5m_avg_bpm", it) }
            HealthMetricsMath.acceptedRollingHeartRateTrendBpmPerMinOrNull(
                latest.heartRateTrendBpmPerMin,
                latest.heartRateSamples5m
            )?.let { json.put("heart_rate_trend_bpm_per_min", it) }
            json.put("heart_rate_1m_samples", latest.heartRateSamples1m)
            json.put("heart_rate_5m_samples", latest.heartRateSamples5m)
            latest.heartRateSampleQuality?.let { json.put("heart_rate_sample_quality", it) }
        }
        if (invalidHeartRateFresh) {
            rawLatest.heartRateBpm?.takeIf { it.isFinite() }?.let { json.put("heart_rate_invalid_bpm", it) }
            json.put("heart_rate_invalid_at_ms", rawLatest.heartRateAtMs)
        }
        if (rejectedHeartRateFresh) {
            latest.heartRateRejectedBpm?.let { json.put("heart_rate_rejected_bpm", it) }
            json.put("heart_rate_rejected_at_ms", latest.heartRateRejectedAtMs)
            if (latest.heartRateRejectedSampleAtMs > 0L) {
                json.put("heart_rate_rejected_sample_at_ms", latest.heartRateRejectedSampleAtMs)
            }
            latest.heartRateRejectedSource?.let { json.put("heart_rate_rejected_source", it) }
            latest.heartRateRejectedAccuracy?.let { json.put("heart_rate_rejected_accuracy", it) }
            latest.heartRateRejectedReason?.let { json.put("heart_rate_rejected_reason", it) }
            latest.heartRateRejectedPreviousBpm?.let { json.put("heart_rate_rejected_previous_bpm", it) }
            if (latest.heartRateRejectedPreviousAtMs > 0L) {
                json.put("heart_rate_rejected_previous_at_ms", latest.heartRateRejectedPreviousAtMs)
            }
            latest.heartRateRejectedElapsedMs?.let { json.put("heart_rate_rejected_elapsed_ms", it) }
        }
        if (hrvFresh) {
            latest.hrvRmssdMs?.let { json.put("hrv_rmssd_ms", it) }
            json.put("hrv_at_ms", latest.hrvAtMs)
            latest.hrvSource?.let { json.put("hrv_source", it) }
            latest.hrvSampleQuality?.let { json.put("hrv_sample_quality", it) }
            latest.hrvQuality?.let { json.put("hrv_quality", it) }
            latest.hrvWindowMs?.let { json.put("hrv_window_ms", it) }
            if (latest.hrvWindowStartMs > 0L) json.put("hrv_window_start_ms", latest.hrvWindowStartMs)
            if (latest.hrvWindowEndMs > 0L) json.put("hrv_window_end_ms", latest.hrvWindowEndMs)
            latest.hrvMeanHeartRateBpm?.let { json.put("hrv_mean_heart_rate_bpm", it) }
            latest.hrvSdnnMs?.let { json.put("hrv_sdnn_ms", it) }
            latest.hrvPnn50Pct?.let { json.put("hrv_pnn50_pct", it) }
            HealthMetricsMath.acceptedRollingHrvAvg1mMsOrNull(
                latest.hrvAvg1mMs,
                latest.hrvSamples1m
            )?.let { json.put("hrv_1m_avg_ms", it) }
            HealthMetricsMath.acceptedRollingHrvAvg5mMsOrNull(
                latest.hrvAvg5mMs,
                latest.hrvSamples5m
            )?.let { json.put("hrv_5m_avg_ms", it) }
            HealthMetricsMath.acceptedRollingHrvTrendMsPerMinOrNull(
                latest.hrvTrendMsPerMin,
                latest.hrvSamples5m
            )?.let { json.put("hrv_trend_ms_per_min", it) }
            json.put("hrv_1m_samples", latest.hrvSamples1m)
            json.put("hrv_5m_samples", latest.hrvSamples5m)
            putNonNegativeCount(json, "hrv_clean_rr_count", latest.hrvCleanRrCount)
            putNonNegativeCount(json, "hrv_raw_rr_count", latest.hrvRawRrCount)
            putNonNegativeCount(json, "hrv_rejected_rr_count", latest.hrvRejectedRrCount)
            putNonNegativeCount(json, "hrv_low_confidence_rr_count", latest.hrvLowConfidenceRrCount)
        }
        if (invalidHrvFresh) {
            rawLatest.hrvRmssdMs?.takeIf { it.isFinite() }?.let { json.put("hrv_invalid_rmssd_ms", it) }
            json.put("hrv_invalid_at_ms", rawLatest.hrvAtMs)
        }
        if (rejectedHrvFresh) {
            latest.hrvRmssdRejectedMs?.let { json.put("hrv_rmssd_rejected_ms", it) }
            json.put("hrv_rmssd_rejected_at_ms", latest.hrvRmssdRejectedAtMs)
            if (latest.hrvRmssdRejectedSampleAtMs > 0L) {
                json.put("hrv_rmssd_rejected_sample_at_ms", latest.hrvRmssdRejectedSampleAtMs)
            }
            latest.hrvRmssdRejectedSource?.let { json.put("hrv_rmssd_rejected_source", it) }
            latest.hrvRmssdRejectedReason?.let { json.put("hrv_rmssd_rejected_reason", it) }
            latest.hrvRmssdRejectedQuality?.let { json.put("hrv_rmssd_rejected_quality", it) }
            latest.hrvRmssdRejectedWindowMs?.let { json.put("hrv_rmssd_rejected_window_ms", it) }
            if (latest.hrvRmssdRejectedWindowStartMs > 0L) {
                json.put("hrv_rmssd_rejected_window_start_ms", latest.hrvRmssdRejectedWindowStartMs)
            }
            if (latest.hrvRmssdRejectedWindowEndMs > 0L) {
                json.put("hrv_rmssd_rejected_window_end_ms", latest.hrvRmssdRejectedWindowEndMs)
            }
            latest.hrvRmssdRejectedMeanHeartRateBpm?.let { json.put("hrv_rmssd_rejected_mean_heart_rate_bpm", it) }
            latest.hrvRmssdRejectedReferenceHeartRateBpm?.let {
                json.put("hrv_rmssd_rejected_reference_heart_rate_bpm", it)
            }
            if (latest.hrvRmssdRejectedReferenceHeartRateAtMs > 0L) {
                json.put("hrv_rmssd_rejected_reference_heart_rate_at_ms", latest.hrvRmssdRejectedReferenceHeartRateAtMs)
            }
            if (latest.hrvRmssdRejectedReferenceHeartRateBpm != null) {
                latest.hrvRmssdRejectedReferenceHeartRateSource?.let {
                    json.put("hrv_rmssd_rejected_reference_heart_rate_source", it)
                }
            }
            latest.hrvRmssdRejectedPreviousMs?.let { json.put("hrv_rmssd_rejected_previous_ms", it) }
            if (latest.hrvRmssdRejectedPreviousAtMs > 0L) {
                json.put("hrv_rmssd_rejected_previous_at_ms", latest.hrvRmssdRejectedPreviousAtMs)
            }
            putNonNegativeCount(json, "hrv_rmssd_rejected_clean_rr_count", latest.hrvRmssdRejectedCleanRrCount)
            putNonNegativeCount(json, "hrv_rmssd_rejected_raw_rr_count", latest.hrvRmssdRejectedRawRrCount)
            putNonNegativeCount(json, "hrv_rmssd_rejected_rr_count", latest.hrvRmssdRejectedRrCount)
            putNonNegativeCount(
                json,
                "hrv_rmssd_rejected_low_confidence_rr_count",
                latest.hrvRmssdRejectedLowConfidenceRrCount
            )
        }
        json.put("movement_active", movementFresh)
        putObservedMovementRate(
            json = json,
            prefix = "steps_per_min",
            value = rawLatest.stepsPerMin,
            atMs = rawLatest.stepsPerMinAtMs,
            nowMs = nowMs,
            emittedAsFresh = stepsRateFresh,
            plausible = acceptedDailyStepsPerMinOrNull(rawLatest.stepsPerMin) != null,
            movementActive = HealthMetricsMath.isMovementActive(
                stepsPerMin = rawLatest.stepsPerMin,
                distanceMPerMin = null,
                caloriesPerMin = null,
                activityState = null
            ),
            deltaPrefix = "steps_delta",
            delta = rawLatest.stepsDelta,
            deltaWindowMs = rawLatest.stepsDeltaWindowMs
        )
        putObservedMovementRate(
            json = json,
            prefix = "distance_m_per_min",
            value = rawLatest.distanceMPerMin,
            atMs = rawLatest.distanceMPerMinAtMs,
            nowMs = nowMs,
            emittedAsFresh = distanceRateFresh,
            plausible = acceptedDailyDistanceMPerMinOrNull(rawLatest.distanceMPerMin) != null,
            movementActive = HealthMetricsMath.isMovementActive(
                stepsPerMin = null,
                distanceMPerMin = rawLatest.distanceMPerMin,
                caloriesPerMin = null,
                activityState = null
            ),
            deltaPrefix = "distance_delta_m",
            delta = rawLatest.distanceDeltaM,
            deltaWindowMs = rawLatest.distanceDeltaWindowMs
        )
        putObservedMovementRate(
            json = json,
            prefix = "calories_per_min",
            value = rawLatest.caloriesPerMin,
            atMs = rawLatest.caloriesPerMinAtMs,
            nowMs = nowMs,
            emittedAsFresh = caloriesRateFresh,
            plausible = acceptedDailyCaloriesPerMinOrNull(rawLatest.caloriesPerMin) != null,
            movementActive = HealthMetricsMath.isMovementActive(
                stepsPerMin = null,
                distanceMPerMin = null,
                caloriesPerMin = rawLatest.caloriesPerMin,
                activityState = null
            ),
            deltaPrefix = "calories_delta",
            delta = rawLatest.caloriesDelta,
            deltaWindowMs = rawLatest.caloriesDeltaWindowMs
        )
        if (movementFresh) {
            movementContext?.let {
                json.put("movement_at_ms", it.atMs)
                json.put("movement_source", it.source)
            }
            if (stepsRateFresh) {
                latest.stepsPerMin?.let { json.put("steps_per_min", it) }
                json.put("steps_per_min_at_ms", latest.stepsPerMinAtMs)
                latest.stepsDelta?.let { json.put("steps_delta", it) }
                latest.stepsDeltaWindowMs?.let { json.put("steps_delta_window_ms", it) }
            }
            if (distanceRateFresh) {
                latest.distanceMPerMin?.let { json.put("distance_m_per_min", it) }
                json.put("distance_m_per_min_at_ms", latest.distanceMPerMinAtMs)
                latest.distanceDeltaM?.let { json.put("distance_delta_m", it) }
                latest.distanceDeltaWindowMs?.let { json.put("distance_delta_window_ms", it) }
            }
            if (caloriesRateFresh) {
                latest.caloriesPerMin?.let { json.put("calories_per_min", it) }
                json.put("calories_per_min_at_ms", latest.caloriesPerMinAtMs)
                latest.caloriesDelta?.let { json.put("calories_delta", it) }
                latest.caloriesDeltaWindowMs?.let { json.put("calories_delta_window_ms", it) }
            }
        }
        if (latest.motionSummaryAtMs > 0L) {
            latest.motionSummaryActive?.let { json.put("motion_summary_active", it) }
            json.put("motion_summary_at_ms", latest.motionSummaryAtMs)
            latest.motionSummarySource?.let { json.put("motion_summary_source", it) }
            json.put("motion_summary_sample_count", latest.motionSummarySampleCount.coerceAtLeast(0))
            if (latest.motionSummaryWindowDurationMs > 0L) {
                json.put("motion_summary_window_duration_ms", latest.motionSummaryWindowDurationMs)
            }
            latest.motionSummarySampleRateHz?.let { json.put("motion_summary_sample_rate_hz", it) }
            latest.motionSummaryMeanMagnitudeG?.let { json.put("motion_summary_mean_magnitude_g", it) }
            latest.motionSummaryStdMagnitudeG?.let { json.put("motion_summary_std_magnitude_g", it) }
            latest.motionSummaryMinMagnitudeG?.let { json.put("motion_summary_min_magnitude_g", it) }
            latest.motionSummaryMaxMagnitudeG?.let { json.put("motion_summary_max_magnitude_g", it) }
            latest.motionSummaryMaxDeltaG?.let { json.put("motion_summary_max_delta_g", it) }
            latest.motionSummaryMeanXG?.let { json.put("motion_summary_mean_x_g", it) }
            latest.motionSummaryMeanYG?.let { json.put("motion_summary_mean_y_g", it) }
            latest.motionSummaryMeanZG?.let { json.put("motion_summary_mean_z_g", it) }
            latest.motionSummaryStdXG?.let { json.put("motion_summary_std_x_g", it) }
            latest.motionSummaryStdYG?.let { json.put("motion_summary_std_y_g", it) }
            latest.motionSummaryStdZG?.let { json.put("motion_summary_std_z_g", it) }
            latest.motionSummaryActiveReason?.let { json.put("motion_summary_active_reason", it) }
            json.put("motion_summary_active_count", latest.motionSummaryActiveCount.coerceAtLeast(0))
            if (latest.motionSummaryActiveStreakDurationMs > 0L) {
                json.put("motion_summary_active_streak_duration_ms", latest.motionSummaryActiveStreakDurationMs)
            }
            if (latest.motionSummaryActiveStreakStartMs > 0L) {
                json.put("motion_summary_active_streak_start_ms", latest.motionSummaryActiveStreakStartMs)
            }
            putSampleFreshnessFields(
                json = json,
                prefix = "motion_summary",
                hasAcceptedSample = true,
                atMs = latest.motionSummaryAtMs,
                nowMs = nowMs,
                staleAfterMs = HealthSignalFreshness.MOVEMENT_RATE_CONTEXT_MS
            )
        }
        latest.stepsDaily?.let { json.put("steps_daily", it) }
        if (latest.stepsDailyAtMs > 0L) json.put("steps_daily_at_ms", latest.stepsDailyAtMs)
        latest.caloriesDaily?.let { json.put("calories_daily", it) }
        if (latest.caloriesDailyAtMs > 0L) json.put("calories_daily_at_ms", latest.caloriesDailyAtMs)
        latest.distanceDailyM?.let { json.put("distance_daily_m", it) }
        if (latest.distanceDailyMAtMs > 0L) json.put("distance_daily_m_at_ms", latest.distanceDailyMAtMs)
        if (rejectedDailyMetricFresh) {
            latest.dailyMetricRejectedMetric?.let { json.put("daily_metric_rejected_metric", it) }
            latest.dailyMetricRejectedValue?.let { json.put("daily_metric_rejected_value", it) }
            json.put("daily_metric_rejected_at_ms", latest.dailyMetricRejectedAtMs)
            if (latest.dailyMetricRejectedSampleAtMs > 0L) {
                json.put("daily_metric_rejected_sample_at_ms", latest.dailyMetricRejectedSampleAtMs)
            }
            latest.dailyMetricRejectedSource?.let { json.put("daily_metric_rejected_source", it) }
            latest.dailyMetricRejectedReason?.let { json.put("daily_metric_rejected_reason", it) }
        }
        if (rejectedUserActivityFresh) {
            latest.userActivityRejectedState?.let { json.put("user_activity_rejected_state", it) }
            latest.userActivityRejectedExerciseType?.let { json.put("user_activity_rejected_exercise_type", it) }
            json.put("user_activity_rejected_at_ms", latest.userActivityRejectedAtMs)
            if (latest.userActivityRejectedSampleAtMs > 0L) {
                json.put("user_activity_rejected_sample_at_ms", latest.userActivityRejectedSampleAtMs)
            }
            latest.userActivityRejectedSource?.let { json.put("user_activity_rejected_source", it) }
            latest.userActivityRejectedReason?.let { json.put("user_activity_rejected_reason", it) }
        }
        if (stressEvidenceFresh || retainedStressForAudit) {
            if (!invalidStressScoreFresh) {
                stressScore?.let { json.put("stress_score", it) }
                json.put(
                    "stress_level",
                    stressScore?.let { StressDisplayPolicy.stressLevel(it, latest.stressConfidence) }
                        ?: latest.stressLevel
                )
                json.put("stress_confidence", latest.stressConfidence)
                json.put(
                    "stress_short_text",
                    stressScore?.let { StressDisplayPolicy.latestStressShortText(it, latest.stressConfidence) }
                        ?: latest.stressShortText
                )
                json.put(
                    "stress_label",
                    stressScore?.let { StressDisplayPolicy.stressLabel(it, latest.stressConfidence) }
                        ?: latest.stressLabel
                )
                json.put("stress_at_ms", latest.stressAtMs)
                if (latest.stressCalculatedAtMs > 0L) {
                    json.put("stress_calculated_at_ms", latest.stressCalculatedAtMs)
                }
            }
            putStressModelAuditFields(json, latest)
        }
        if (activityFresh) {
            latest.activityState?.let { json.put("activity_state", it) }
            latest.exerciseType?.let { json.put("exercise_type", it) }
            json.put("activity_at_ms", latest.activityAtMs)
        }
        AgentExecutorEvidenceEnvelopeFields.putHealthSnapshotEnvelope(json)
        CapabilityEvidenceFields.putInto(json, latest)
        PhysiologyEvidenceFields.putInto(json, latest, nowMs)
        MovementModeEvidenceFields.putInto(json, latest, nowMs)
    }

    private fun clearOptionalEvidenceFields(json: JSONObject) {
        OPTIONAL_EVIDENCE_FIELDS.forEach(json::remove)
    }

    private fun putHeartRatePresentation(json: JSONObject, presentation: HeartRatePresentationState, nowMs: Long) {
        json.put("heart_rate_presentation_label", presentation.label)
        json.put("heart_rate_presentation_visible_text", presentation.visibleText)
        json.put("heart_rate_presentation_title", presentation.title)
        json.put("heart_rate_presentation_content_description", presentation.contentDescription)
        json.put("heart_rate_presentation_state", presentation.state)
        presentation.reason?.let { json.put("heart_rate_presentation_reason", it) }
            ?: json.remove("heart_rate_presentation_reason")
        json.put("heart_rate_presentation_valid_for_ms", ComplicationFreshnessPolicy.HEART_RATE_VALID_MS)
        json.put(
            "heart_rate_presentation_valid_until_ms",
            ComplicationFreshnessPolicy.validUntilMs(nowMs, ComplicationFreshnessPolicy.HEART_RATE_VALID_MS)
        )
        presentation.freshBpm?.let { json.put("heart_rate_presentation_fresh_bpm", it) }
            ?: json.remove("heart_rate_presentation_fresh_bpm")
    }

    private fun putHrvPresentation(json: JSONObject, presentation: HrvPresentationState) {
        json.put("hrv_presentation_line", presentation.line)
        json.put("hrv_presentation_state", presentation.state)
        presentation.reason?.let { json.put("hrv_presentation_reason", it) }
            ?: json.remove("hrv_presentation_reason")
        presentation.freshRmssdMs?.let { json.put("hrv_presentation_fresh_rmssd_ms", it) }
            ?: json.remove("hrv_presentation_fresh_rmssd_ms")
    }

    private fun putHeartRateBaselineAuditFields(json: JSONObject, latest: HealthMetricsLatest) {
        val status = latest.heartRateBaselineStatus?.let(::stressEvidenceTokenOrNull)
        if (!latest.hasHeartRateBaselineAudit(status)) return
        latest.heartRateBaselineBpm?.let { json.put("heart_rate_baseline_bpm", it) }
        json.put("heart_rate_baseline_samples", latest.heartRateBaselineSamples.coerceAtLeast(0))
        json.put("heart_rate_baseline_updated", latest.heartRateBaselineUpdated)
        status?.let { json.put("heart_rate_baseline_status", it) }
    }

    private fun putHrvBaselineAuditFields(json: JSONObject, latest: HealthMetricsLatest) {
        val status = latest.hrvBaselineStatus?.let(::stressEvidenceTokenOrNull)
        if (!latest.hasHrvBaselineAudit(status)) return
        latest.hrvBaselineRmssdMs?.let { json.put("hrv_baseline_rmssd_ms", it) }
        json.put("hrv_baseline_samples", latest.hrvBaselineSamples.coerceAtLeast(0))
        json.put("hrv_baseline_updated", latest.hrvBaselineUpdated)
        status?.let { json.put("hrv_baseline_status", it) }
    }

    private fun HealthMetricsLatest.hasHeartRateBaselineAudit(status: String?): Boolean {
        return heartRateBaselineBpm != null ||
            heartRateBaselineSamples > 0 ||
            heartRateBaselineUpdated ||
            status != null
    }

    private fun HealthMetricsLatest.hasHrvBaselineAudit(status: String?): Boolean {
        return hrvBaselineRmssdMs != null ||
            hrvBaselineSamples > 0 ||
            hrvBaselineUpdated ||
            status != null
    }

    private fun putSampleFreshnessFields(
        json: JSONObject,
        prefix: String,
        hasAcceptedSample: Boolean,
        atMs: Long,
        nowMs: Long,
        staleAfterMs: Long
    ) {
        json.remove("${prefix}_age_ms")
        json.remove("${prefix}_stale_after_ms")
        json.remove("${prefix}_stale")

        if (!hasAcceptedSample || atMs <= 0L) return
        val ageMs = nowMs - atMs
        if (ageMs < 0L) return
        json.put("${prefix}_age_ms", ageMs)
        json.put("${prefix}_stale_after_ms", staleAfterMs)
        json.put("${prefix}_stale", ageMs > staleAfterMs)
    }

    private fun putAvailabilityDiagnosticFields(
        json: JSONObject,
        prefix: String,
        atMs: Long,
        source: String?,
        reason: String?
    ) {
        if (atMs > 0L) json.put("${prefix}_availability_at_ms", atMs)
        source?.trim()?.takeIf { it.isNotEmpty() }?.let { json.put("${prefix}_availability_source", it) }
        reason?.trim()?.takeIf { it.isNotEmpty() }?.let { json.put("${prefix}_availability_reason", it) }
    }

    private fun putObservedMovementRate(
        json: JSONObject,
        prefix: String,
        value: Double?,
        atMs: Long,
        nowMs: Long,
        emittedAsFresh: Boolean,
        plausible: Boolean,
        movementActive: Boolean,
        deltaPrefix: String,
        delta: Double?,
        deltaWindowMs: Long?
    ) {
        if (emittedAsFresh) return
        val finiteValue = value?.takeIf { it.isFinite() } ?: return
        json.put("${prefix}_observed", finiteValue)
        if (atMs > 0L) {
            json.put("${prefix}_observed_at_ms", atMs)
            val ageMs = nowMs - atMs
            if (ageMs >= 0L) {
                json.put("${prefix}_observed_age_ms", ageMs)
                json.put("${prefix}_observed_stale", ageMs > HealthSignalFreshness.MOVEMENT_RATE_CONTEXT_MS)
            }
        }
        json.put(
            "${prefix}_observed_reason",
            movementRateObservationReason(
                atMs = atMs,
                nowMs = nowMs,
                plausible = plausible,
                movementActive = movementActive
            )
        )
        delta?.takeIf { it.isFinite() && it >= 0.0 }?.let {
            json.put("${deltaPrefix}_observed", it)
        }
        deltaWindowMs?.takeIf { it > 0L }?.let {
            json.put("${deltaPrefix}_window_ms_observed", it)
        }
    }

    private fun movementRateObservationReason(
        atMs: Long,
        nowMs: Long,
        plausible: Boolean,
        movementActive: Boolean
    ): String {
        if (atMs <= 0L) return "timestamp_missing"
        val ageMs = nowMs - atMs
        if (ageMs < 0L) return "timestamp_future"
        if (ageMs > HealthSignalFreshness.MOVEMENT_RATE_CONTEXT_MS) return "stale"
        if (!plausible) return "implausible"
        if (!movementActive) return "below_movement_threshold"
        return "suppressed"
    }

    private fun putNonNegativeCount(json: JSONObject, key: String, value: Int) {
        if (value >= 0) json.put(key, value)
    }

    private fun putStressModelAuditFields(json: JSONObject, latest: HealthMetricsLatest) {
        if (!latest.hasStressModelAuditFields()) return
        latest.stressModelVersion?.let { json.put("stress_model_version", it) }
        latest.stressHeartRateScore?.let { json.put("stress_heart_rate_score", it) }
        latest.stressHrvScore?.let { json.put("stress_hrv_score", it) }
        latest.stressEdaScore?.let { json.put("stress_eda_score", it) }
        latest.stressHeartRateWeight?.let { json.put("stress_heart_rate_weight", it) }
        latest.stressHrvWeight?.let { json.put("stress_hrv_weight", it) }
        latest.stressEdaWeight?.let { json.put("stress_eda_weight", it) }
        latest.stressHeartRateBaselineMaturity?.let {
            json.put("stress_heart_rate_baseline_maturity", it)
        }
        latest.stressHrvBaselineMaturity?.let { json.put("stress_hrv_baseline_maturity", it) }
        latest.stressHrvQualityWeight?.let { json.put("stress_hrv_quality_weight", it) }
        latest.stressHrvDiagnosticAdjustment?.let { json.put("stress_hrv_diagnostic_adjustment", it) }
        latest.stressSignalAlignment?.let { json.put("stress_signal_alignment", it) }
        latest.stressSignalConfidenceAdjustment?.let {
            json.put("stress_signal_confidence_adjustment", it)
        }
        latest.stressSignalSkewMs?.let { json.put("stress_signal_skew_ms", it) }
        if (latest.stressScoreBlendedWithPrior) {
            json.put("stress_score_blended_with_prior", true)
        }
        json.put("stress_hr_only_fallback", latest.stressHrOnlyFallback)
        json.put("stress_hrv_only_fallback", latest.stressHrvOnlyFallback)
    }

    private fun HealthMetricsLatest.hasStressModelAuditFields(): Boolean {
        return stressModelVersion != null ||
            stressHeartRateScore != null ||
            stressHrvScore != null ||
            stressEdaScore != null ||
            stressHeartRateWeight != null ||
            stressHrvWeight != null ||
            stressEdaWeight != null ||
            stressHeartRateBaselineMaturity != null ||
            stressHrvBaselineMaturity != null ||
            stressHrvQualityWeight != null ||
            stressHrvDiagnosticAdjustment != null ||
            stressSignalAlignment != null ||
            stressSignalConfidenceAdjustment != null ||
            stressSignalSkewMs != null ||
            stressScoreBlendedWithPrior
    }

    private fun stressScoreComponentOrNull(value: Double?): Double? {
        return value?.takeIf { it.isFinite() && it in 0.0..100.0 }
    }

    private fun stressUnitWeightOrNull(value: Double?): Double? {
        return value?.takeIf { it.isFinite() && it in 0.0..1.0 }
    }

    private fun stressHrvDiagnosticAdjustmentOrNull(value: Double?): Double? {
        return value?.takeIf { it.isFinite() && it in -10.0..10.0 }
    }

    private val OPTIONAL_EVIDENCE_FIELDS = buildList {
        add("watch_manufacturer")
        add("watch_brand")
        add("watch_model")
        add("watch_device")
        add("android_sdk_int")
        add("app_target_sdk_int")
        add("health_capabilities_at_ms")
        add("android_sensor_capabilities_at_ms")
        add("heart_rate_measure_supported")
        add("heart_rate_passive_supported")
        add("daily_steps_supported")
        add("daily_calories_supported")
        add("daily_distance_supported")
        add("samsung_health_sensor_core_permissions")
        add("samsung_health_sensor_advanced_permissions")
        add("samsung_health_sensor_missing_core_permissions")
        add("samsung_health_sensor_missing_advanced_permissions")
        add("samsung_health_sensor_sdk_available")
        add("samsung_health_platform_connected")
        add("samsung_health_connection_error_code")
        add("samsung_health_connection_error_name")
        add("samsung_health_connection_resolution_available")
        add("samsung_heart_rate_ibi_supported")
        add("samsung_heart_rate_tracker_started")
        add("samsung_heart_rate_continuous_at_ms")
        add("samsung_heart_rate_continuous_raw_timestamp")
        add("samsung_heart_rate_continuous_timestamp_mode")
        add("samsung_heart_rate_continuous_capture_reason")
        add("samsung_heart_rate_continuous_samples_seen")
        add("samsung_heart_rate_continuous_ibi_samples_seen")
        add("samsung_heart_rate_continuous_heart_rate_bpm")
        add("samsung_heart_rate_continuous_heart_rate_status")
        add("samsung_heart_rate_continuous_heart_rate_status_label")
        add("samsung_heart_rate_continuous_ibi_ms")
        add("samsung_heart_rate_continuous_ibi_status")
        add("samsung_heart_rate_continuous_ibi_count")
        add("samsung_heart_rate_continuous_ibi_status_count")
        add("samsung_heart_rate_continuous_clean_ibi_count")
        add("samsung_heart_rate_continuous_low_confidence_ibi_count")
        add("samsung_heart_rate_continuous_non_positive_ibi_count")
        add("samsung_heart_rate_continuous_ibi_status_mismatch")
        add("samsung_ppg_continuous_supported")
        add("samsung_eda_continuous_supported")
        add("samsung_eda_tracker_started")
        add("samsung_mf_bia_on_demand_supported")
        add("samsung_raw_sensor_probe_at_ms")
        add("samsung_raw_sensor_probe_last")
        add("samsung_raw_sensor_probe_samples")
        add("samsung_raw_sensor_probe_value_sensors")
        add("raw_heart_beat_sensor_available")
        add("raw_heart_beat_sensor_name")
        add("raw_heart_rate_sensor_available")
        add("raw_heart_rate_sensor_name")
        add("agent_executor_schema_version")
        add("agent_decision_authority")
        add("agent_is_decision_authority")
        add("watch_executor_role")
        add("watch_executor_boundary")
        add("agent_watch_relationship")
        add("agent_is_boss")
        add("watch_is_employee")
        add("watch_executor_allowed_autonomy")
        add("watch_executor_never_allowed")
        add("watch_executor_must_report_overlay")
        add("agent_execution_owner")
        add("agent_execution_outcome")
        add("agent_requested_mode")
        add("agent_executed_mode")
        add("agent_execution_feedback_key")
        add("agent_execution_reason")
        add("agent_execution_evidence")
        add("mic_contract_state")
        add("mic_contract_action")
        add("mic_contract_blocks_agent")
        add("mic_contract_capturing")
        add("mic_contract_reason")
        add("mic_contract_evidence")
        add("adaptive_battery_pressure")
        add("adaptive_battery_mic_always_on")
        add("adaptive_battery_recording_upload_interval_ms")
        add("adaptive_battery_recording_upload_strategy")
        add("adaptive_battery_recording_upload_max_files_per_window")
        add("adaptive_battery_health_upload_interval_ms")
        add("adaptive_battery_investigation_upload_interval_ms")
        add("adaptive_battery_agent_face_sync_interval_ms")
        add("adaptive_battery_health_presentation_refresh_min_ms")
        add("adaptive_battery_non_mic_sensor_tracking_enabled")
        add("adaptive_battery_charging_sensor_suppression_enabled")
        add("adaptive_battery_charging_sensor_suppressed")
        add("adaptive_battery_charging_sensor_suppression_reason")
        add("adaptive_battery_keep_samsung_hrv_enabled")
        add("adaptive_battery_keep_passive_movement_enabled")
        add("adaptive_battery_reason")
        add("watch_family")
        add("capability_microphone")
        add("capability_drive_sync")
        add("capability_live_heart_rate")
        add("capability_live_hrv")
        add("capability_movement")
        add("capability_drive_background_images")
        add("capability_blockers")
        add("physiology_state")
        add("physiology_score")
        add("physiology_confidence")
        add("physiology_mental_stress_eligible")
        add("physiology_primary_driver")
        add("physiology_fresh_signal_count")
        add("physiology_heart_rate_baseline_maturity")
        add("physiology_hrv_baseline_maturity")
        add("physiology_heart_rate_score")
        add("physiology_hrv_score")
        add("physiology_stress_model_score")
        add("physiology_evidence")
        add("movement_mode")
        add("movement_mode_confidence")
        add("movement_mode_source")
        add("movement_suppresses_mental_stress")
        add("movement_mode_evidence")

        listOf(
            "passive_heart_rate",
            "heart_rate",
            "hrv",
            "eda",
            "daily_metrics",
            "passive_activity"
        ).forEach { prefix ->
            add("${prefix}_availability_at_ms")
            add("${prefix}_availability_source")
            add("${prefix}_availability_reason")
        }

        add("eda_skin_conductance_us")
        add("eda_at_ms")
        add("eda_status")
        add("eda_source")
        add("eda_raw_timestamp")
        add("eda_timestamp_mode")
        add("eda_sample_quality")
        add("eda_age_ms")
        add("eda_stale_after_ms")
        add("eda_stale")
        add("eda_fresh")
        add("eda_invalid_value_fresh")

        add("heart_rate_age_ms")
        add("heart_rate_stale_after_ms")
        add("heart_rate_stale")
        add("heart_rate_baseline_bpm")
        add("heart_rate_baseline_samples")
        add("heart_rate_baseline_updated")
        add("heart_rate_baseline_status")
        add("heart_rate_presentation_reason")
        add("heart_rate_presentation_fresh_bpm")
        add("heart_rate_bpm")
        add("heart_rate_at_ms")
        add("heart_rate_source")
        add("heart_rate_accuracy")
        add("heart_rate_1m_avg_bpm")
        add("heart_rate_5m_avg_bpm")
        add("heart_rate_trend_bpm_per_min")
        add("heart_rate_1m_samples")
        add("heart_rate_5m_samples")
        add("heart_rate_sample_quality")
        add("heart_rate_invalid_bpm")
        add("heart_rate_invalid_at_ms")
        add("heart_rate_rejected_bpm")
        add("heart_rate_rejected_at_ms")
        add("heart_rate_rejected_sample_at_ms")
        add("heart_rate_rejected_source")
        add("heart_rate_rejected_accuracy")
        add("heart_rate_rejected_reason")
        add("heart_rate_rejected_previous_bpm")
        add("heart_rate_rejected_previous_at_ms")
        add("heart_rate_rejected_elapsed_ms")

        add("hrv_age_ms")
        add("hrv_stale_after_ms")
        add("hrv_stale")
        add("hrv_baseline_rmssd_ms")
        add("hrv_baseline_samples")
        add("hrv_baseline_updated")
        add("hrv_baseline_status")
        add("hrv_presentation_reason")
        add("hrv_presentation_fresh_rmssd_ms")
        add("hrv_rmssd_ms")
        add("hrv_at_ms")
        add("hrv_source")
        add("hrv_sample_quality")
        add("hrv_quality")
        add("hrv_window_ms")
        add("hrv_window_start_ms")
        add("hrv_window_end_ms")
        add("hrv_mean_heart_rate_bpm")
        add("hrv_sdnn_ms")
        add("hrv_pnn50_pct")
        add("hrv_1m_avg_ms")
        add("hrv_5m_avg_ms")
        add("hrv_trend_ms_per_min")
        add("hrv_1m_samples")
        add("hrv_5m_samples")
        add("hrv_clean_rr_count")
        add("hrv_raw_rr_count")
        add("hrv_rejected_rr_count")
        add("hrv_low_confidence_rr_count")
        add("hrv_invalid_rmssd_ms")
        add("hrv_invalid_at_ms")
        add("hrv_rmssd_rejected_ms")
        add("hrv_rmssd_rejected_at_ms")
        add("hrv_rmssd_rejected_sample_at_ms")
        add("hrv_rmssd_rejected_source")
        add("hrv_rmssd_rejected_reason")
        add("hrv_rmssd_rejected_quality")
        add("hrv_rmssd_rejected_window_ms")
        add("hrv_rmssd_rejected_window_start_ms")
        add("hrv_rmssd_rejected_window_end_ms")
        add("hrv_rmssd_rejected_mean_heart_rate_bpm")
        add("hrv_rmssd_rejected_reference_heart_rate_bpm")
        add("hrv_rmssd_rejected_reference_heart_rate_at_ms")
        add("hrv_rmssd_rejected_reference_heart_rate_source")
        add("hrv_rmssd_rejected_previous_ms")
        add("hrv_rmssd_rejected_previous_at_ms")
        add("hrv_rmssd_rejected_clean_rr_count")
        add("hrv_rmssd_rejected_raw_rr_count")
        add("hrv_rmssd_rejected_rr_count")
        add("hrv_rmssd_rejected_low_confidence_rr_count")

        add("movement_active")
        add("movement_at_ms")
        add("movement_source")
        add("steps_per_min")
        add("steps_per_min_at_ms")
        add("steps_delta")
        add("steps_delta_window_ms")
        add("steps_per_min_observed")
        add("steps_per_min_observed_at_ms")
        add("steps_per_min_observed_age_ms")
        add("steps_per_min_observed_stale")
        add("steps_per_min_observed_reason")
        add("steps_delta_observed")
        add("steps_delta_window_ms_observed")
        add("distance_m_per_min")
        add("distance_m_per_min_at_ms")
        add("distance_delta_m")
        add("distance_delta_window_ms")
        add("distance_m_per_min_observed")
        add("distance_m_per_min_observed_at_ms")
        add("distance_m_per_min_observed_age_ms")
        add("distance_m_per_min_observed_stale")
        add("distance_m_per_min_observed_reason")
        add("distance_delta_m_observed")
        add("distance_delta_m_window_ms_observed")
        add("calories_per_min")
        add("calories_per_min_at_ms")
        add("calories_delta")
        add("calories_delta_window_ms")
        add("calories_per_min_observed")
        add("calories_per_min_observed_at_ms")
        add("calories_per_min_observed_age_ms")
        add("calories_per_min_observed_stale")
        add("calories_per_min_observed_reason")
        add("calories_delta_observed")
        add("calories_delta_window_ms_observed")
        add("motion_summary_active")
        add("motion_summary_at_ms")
        add("motion_summary_source")
        add("motion_summary_sample_count")
        add("motion_summary_window_duration_ms")
        add("motion_summary_sample_rate_hz")
        add("motion_summary_mean_magnitude_g")
        add("motion_summary_std_magnitude_g")
        add("motion_summary_min_magnitude_g")
        add("motion_summary_max_magnitude_g")
        add("motion_summary_max_delta_g")
        add("motion_summary_mean_x_g")
        add("motion_summary_mean_y_g")
        add("motion_summary_mean_z_g")
        add("motion_summary_std_x_g")
        add("motion_summary_std_y_g")
        add("motion_summary_std_z_g")
        add("motion_summary_active_reason")
        add("motion_summary_active_count")
        add("motion_summary_active_streak_duration_ms")
        add("motion_summary_active_streak_start_ms")
        add("motion_summary_age_ms")
        add("motion_summary_stale_after_ms")
        add("motion_summary_stale")
        add("steps_daily")
        add("steps_daily_at_ms")
        add("calories_daily")
        add("calories_daily_at_ms")
        add("distance_daily_m")
        add("distance_daily_m_at_ms")
        add("daily_metric_rejected_metric")
        add("daily_metric_rejected_value")
        add("daily_metric_rejected_at_ms")
        add("daily_metric_rejected_sample_at_ms")
        add("daily_metric_rejected_source")
        add("daily_metric_rejected_reason")
        add("user_activity_rejected_state")
        add("user_activity_rejected_exercise_type")
        add("user_activity_rejected_at_ms")
        add("user_activity_rejected_sample_at_ms")
        add("user_activity_rejected_source")
        add("user_activity_rejected_reason")

        add("stress_score")
        add("stress_invalid_score")
        add("stress_invalid_at_ms")
        add("stress_level")
        add("stress_confidence")
        add("stress_short_text")
        add("stress_label")
        add("stress_at_ms")
        add("stress_stale_after_ms")
        add("stress_retained_last_known")
        add("stress_calculated_at_ms")
        add("stress_primary_driver")
        add("stress_insight_title")
        add("stress_insight_headline")
        add("stress_insight_message")
        add("stress_model_version")
        add("stress_heart_rate_score")
        add("stress_hrv_score")
        add("stress_eda_score")
        add("stress_heart_rate_weight")
        add("stress_hrv_weight")
        add("stress_eda_weight")
        add("stress_heart_rate_baseline_maturity")
        add("stress_hrv_baseline_maturity")
        add("stress_hrv_quality_weight")
        add("stress_hrv_diagnostic_adjustment")
        add("stress_signal_alignment")
        add("stress_signal_badge")
        add("stress_confidence_line")
        add("stress_signal_confidence_adjustment")
        add("stress_signal_skew_ms")
        add("stress_score_blended_with_prior")
        add("stress_hr_only_fallback")
        add("stress_hrv_only_fallback")
        add("stress_prior_score")
        add("stress_prior_weight")
        add("stress_prior_age_ms")
        add("stress_prior_age_min")
        add("stress_prior_source")
        add("stress_prior_original_confidence")
        add("stress_prior_requires_fresh_physiology")
        add("stress_prior_contributes_to_physiology")
        addAll(RecentStressEvidenceFields.keys)

        add("activity_state")
        add("exercise_type")
        add("activity_at_ms")
    }

    private fun HealthMetricsLatest.sanitizedForEvidence(): HealthMetricsLatest {
        val safeHeartRateAtMs = heartRateAtMs.takeIf { it > 0L } ?: 0L
        val safeHrvAtMs = hrvAtMs.takeIf { it > 0L } ?: 0L
        val heartRateSampleQualityAllowsAccepted = sampleQualityAllowsAcceptedCurrentSample(
            heartRateSampleQuality
        )
        val hrvSampleQualityAllowsAccepted = sampleQualityAllowsAcceptedCurrentSample(hrvSampleQuality)
        val hrvHasEvidenceProvenance = hasHrvEvidenceProvenance(
            hrvAvailable = hrvAvailable,
            hrvSource = hrvSource
        )
        val acceptedHeartRate = acceptedHeartRateBpmOrNull(heartRateBpm)
            ?.takeIf { safeHeartRateAtMs > 0L }
            ?.takeIf { heartRateSampleQualityAllowsAccepted }
        val acceptedHrv = acceptedHrvRmssdMsOrNull(hrvRmssdMs)
            ?.takeIf { safeHrvAtMs > 0L }
            ?.takeIf { hrvHasEvidenceProvenance }
            ?.takeIf { hrvSampleQualityAllowsAccepted }
        val hasAcceptedHeartRate = acceptedHeartRate != null
        val hasAcceptedHrv = acceptedHrv != null
        val safeHeartRateSamples1m = if (hasAcceptedHeartRate) heartRateSamples1m.coerceAtLeast(0) else 0
        val safeHeartRateSamples5m = if (hasAcceptedHeartRate) heartRateSamples5m.coerceAtLeast(0) else 0
        val safeHrvSamples1m = if (hasAcceptedHrv) hrvSamples1m.coerceAtLeast(0) else 0
        val safeHrvSamples5m = if (hasAcceptedHrv) hrvSamples5m.coerceAtLeast(0) else 0
        val safeHrvWindowEndMs = hrvWindowEndMsDiagnosticOrNull(hrvWindowEndMs)
            .takeIf { hasAcceptedHrv }
            ?: 0L
        val safeHrvWindowStartMs = hrvWindowStartMsDiagnosticOrNull(
            hrvWindowStartMs,
            safeHrvWindowEndMs
        ).takeIf { hasAcceptedHrv && safeHrvWindowEndMs > 0L } ?: 0L
        val safeRejectedHrvWindowEndMs = hrvWindowEndMsDiagnosticOrNull(hrvRmssdRejectedWindowEndMs) ?: 0L
        val safeRejectedHrvWindowStartMs = hrvWindowStartMsDiagnosticOrNull(
            hrvRmssdRejectedWindowStartMs,
            safeRejectedHrvWindowEndMs
        ).takeIf { safeRejectedHrvWindowEndMs > 0L } ?: 0L
        val safeStressSignalAlignment = stressSignalAlignmentOrNull(stressSignalAlignment)
        val safeStepsDailyAtMs = stepsDailyAtMs.takeIf { it > 0L } ?: 0L
        val safeCaloriesDailyAtMs = caloriesDailyAtMs.takeIf { it > 0L } ?: 0L
        val safeDistanceDailyMAtMs = distanceDailyMAtMs.takeIf { it > 0L } ?: 0L
        val safeStepsDaily = nonNegativeFiniteDoubleOrNull(stepsDaily)?.takeIf { safeStepsDailyAtMs > 0L }
        val safeCaloriesDaily = nonNegativeFiniteDoubleOrNull(caloriesDaily)?.takeIf { safeCaloriesDailyAtMs > 0L }
        val safeDistanceDailyM = nonNegativeFiniteDoubleOrNull(distanceDailyM)?.takeIf { safeDistanceDailyMAtMs > 0L }
        val safeStepsPerMinAtMs = stepsPerMinAtMs.takeIf { it > 0L } ?: 0L
        val safeStepsPerMin = acceptedDailyStepsPerMinOrNull(stepsPerMin)?.takeIf { safeStepsPerMinAtMs > 0L }
        val safeStepsDelta = safeStepsPerMin?.let { nonNegativeFiniteDoubleOrNull(stepsDelta) }
        val safeCaloriesPerMinAtMs = caloriesPerMinAtMs.takeIf { it > 0L } ?: 0L
        val safeCaloriesPerMin = acceptedDailyCaloriesPerMinOrNull(caloriesPerMin)
            ?.takeIf { safeCaloriesPerMinAtMs > 0L }
        val safeCaloriesDelta = safeCaloriesPerMin?.let { nonNegativeFiniteDoubleOrNull(caloriesDelta) }
        val safeDistanceMPerMinAtMs = distanceMPerMinAtMs.takeIf { it > 0L } ?: 0L
        val safeDistanceMPerMin = acceptedDailyDistanceMPerMinOrNull(distanceMPerMin)
            ?.takeIf { safeDistanceMPerMinAtMs > 0L }
        val safeDistanceDeltaM = safeDistanceMPerMin?.let { nonNegativeFiniteDoubleOrNull(distanceDeltaM) }
        val safeMotionSummaryAtMs = motionSummaryAtMs.takeIf { it > 0L } ?: 0L
        val hasMotionSummary = safeMotionSummaryAtMs > 0L
        val safeSamsungRawSensorProbeAtMs = samsungRawSensorProbeAtMs.takeIf { it > 0L } ?: 0L
        val safeEdaAtMs = edaAtMs.takeIf { it > 0L } ?: 0L
        val safeEdaSampleQuality = acceptedSampleQualityOrNull(edaSampleQuality)
        val edaSampleQualityAllowsAccepted = sampleQualityAllowsAcceptedCurrentSample(edaSampleQuality)
        val safeEda = HealthMetricsMath.acceptedEdaSkinConductanceUsOrNull(edaSkinConductanceUs)
            ?.takeIf { edaAvailable && safeEdaAtMs > 0L && edaSampleQualityAllowsAccepted }
        val sanitizedMotionSummaryFields = HealthMotionSummaryFields(
            active = motionSummaryActive.takeIf { hasMotionSummary },
            atMs = safeMotionSummaryAtMs,
            source = motionSummarySource?.trim()?.takeIf { hasMotionSummary && it.isNotEmpty() },
            sampleCount = if (hasMotionSummary) motionSummarySampleCount.coerceAtLeast(0) else 0,
            windowDurationMs = motionSummaryWindowDurationMs.takeIf { hasMotionSummary && it > 0L } ?: 0L,
            sampleRateHz = nonNegativeFiniteDoubleOrNull(motionSummarySampleRateHz).takeIf { hasMotionSummary },
            meanMagnitudeG = nonNegativeFiniteDoubleOrNull(motionSummaryMeanMagnitudeG)
                .takeIf { hasMotionSummary },
            stdMagnitudeG = nonNegativeFiniteDoubleOrNull(motionSummaryStdMagnitudeG)
                .takeIf { hasMotionSummary },
            minMagnitudeG = nonNegativeFiniteDoubleOrNull(motionSummaryMinMagnitudeG)
                .takeIf { hasMotionSummary },
            maxMagnitudeG = nonNegativeFiniteDoubleOrNull(motionSummaryMaxMagnitudeG)
                .takeIf { hasMotionSummary },
            maxDeltaG = nonNegativeFiniteDoubleOrNull(motionSummaryMaxDeltaG).takeIf { hasMotionSummary },
            meanXG = motionSummaryMeanXG?.takeIf { hasMotionSummary && it.isFinite() },
            meanYG = motionSummaryMeanYG?.takeIf { hasMotionSummary && it.isFinite() },
            meanZG = motionSummaryMeanZG?.takeIf { hasMotionSummary && it.isFinite() },
            stdXG = nonNegativeFiniteDoubleOrNull(motionSummaryStdXG).takeIf { hasMotionSummary },
            stdYG = nonNegativeFiniteDoubleOrNull(motionSummaryStdYG).takeIf { hasMotionSummary },
            stdZG = nonNegativeFiniteDoubleOrNull(motionSummaryStdZG).takeIf { hasMotionSummary },
            activeReason = motionSummaryActiveReason?.trim()?.takeIf { hasMotionSummary && it.isNotEmpty() },
            activeCount = if (hasMotionSummary) motionSummaryActiveCount.coerceAtLeast(0) else 0,
            activeStreakDurationMs =
                motionSummaryActiveStreakDurationMs.takeIf { hasMotionSummary && it > 0L } ?: 0L,
            activeStreakStartMs =
                motionSummaryActiveStreakStartMs.takeIf { hasMotionSummary && it > 0L } ?: 0L
        )
        val sanitizedSamsungRawSensorProbeFields = SamsungRawSensorProbeFields(
            atMs = safeSamsungRawSensorProbeAtMs,
            last = samsungRawSensorProbeLast?.takeIf { safeSamsungRawSensorProbeAtMs > 0L },
            samples = samsungRawSensorProbeSamples?.takeIf { safeSamsungRawSensorProbeAtMs > 0L },
            valueSensors = if (safeSamsungRawSensorProbeAtMs > 0L) {
                samsungRawSensorProbeValueSensors.filter { it.isNotBlank() }.distinct()
            } else {
                emptyList()
            }
        )
        return copy(
            heartRateBpm = acceptedHeartRate,
            heartRateAtMs = if (acceptedHeartRate != null) safeHeartRateAtMs else 0L,
            heartRateSource = heartRateSource?.trim()?.takeIf { hasAcceptedHeartRate && it.isNotEmpty() },
            heartRateAccuracy = heartRateAccuracy?.trim()?.takeIf { hasAcceptedHeartRate && it.isNotEmpty() },
            heartRateBaselineBpm = acceptedHeartRateBpmOrNull(heartRateBaselineBpm),
            heartRateAvg1mBpm = HealthMetricsMath.acceptedRollingHeartRateAvg1mBpmOrNull(
                heartRateAvg1mBpm,
                safeHeartRateSamples1m
            ),
            heartRateAvg5mBpm = HealthMetricsMath.acceptedRollingHeartRateAvg5mBpmOrNull(
                heartRateAvg5mBpm,
                safeHeartRateSamples5m
            ),
            heartRateTrendBpmPerMin = HealthMetricsMath.acceptedRollingHeartRateTrendBpmPerMinOrNull(
                heartRateTrendBpmPerMin,
                safeHeartRateSamples5m
            ),
            heartRateSamples1m = safeHeartRateSamples1m,
            heartRateSamples5m = safeHeartRateSamples5m,
            heartRateSampleQuality = acceptedSampleQualityOrNull(heartRateSampleQuality)
                .takeIf { hasAcceptedHeartRate },
            heartRateRejectedBpm = rejectedHeartRateBpmDiagnosticOrNull(
                heartRateRejectedBpm,
                heartRateRejectedReason
            ),
            heartRateRejectedPreviousBpm = acceptedHeartRateBpmOrNull(heartRateRejectedPreviousBpm),
            hrvRmssdMs = acceptedHrv,
            hrvAtMs = if (acceptedHrv != null) safeHrvAtMs else 0L,
            hrvSource = hrvSource?.trim()?.takeIf { hasAcceptedHrv && it.isNotEmpty() },
            hrvSampleQuality = acceptedSampleQualityOrNull(hrvSampleQuality).takeIf { hasAcceptedHrv },
            hrvQuality = hrvQualityDiagnosticOrNull(hrvQuality).takeIf { hasAcceptedHrv },
            hrvWindowMs = hrvWindowMsDiagnosticOrNull(hrvWindowMs).takeIf { hasAcceptedHrv },
            hrvWindowEndMs = safeHrvWindowEndMs,
            hrvWindowStartMs = safeHrvWindowStartMs,
            hrvMeanHeartRateBpm = hrvMeanHeartRateDiagnosticOrNull(hrvMeanHeartRateBpm).takeIf { hasAcceptedHrv },
            hrvSdnnMs = hrvSdnnMsDiagnosticOrNull(hrvSdnnMs).takeIf { hasAcceptedHrv },
            hrvPnn50Pct = hrvPnn50PctDiagnosticOrNull(hrvPnn50Pct).takeIf { hasAcceptedHrv },
            hrvAvg1mMs = HealthMetricsMath.acceptedRollingHrvAvg1mMsOrNull(hrvAvg1mMs, safeHrvSamples1m),
            hrvAvg5mMs = HealthMetricsMath.acceptedRollingHrvAvg5mMsOrNull(hrvAvg5mMs, safeHrvSamples5m),
            hrvTrendMsPerMin = HealthMetricsMath.acceptedRollingHrvTrendMsPerMinOrNull(
                hrvTrendMsPerMin,
                safeHrvSamples5m
            ),
            hrvSamples1m = safeHrvSamples1m,
            hrvSamples5m = safeHrvSamples5m,
            hrvCleanRrCount = if (hasAcceptedHrv) hrvCleanRrCount else 0,
            hrvRawRrCount = if (hasAcceptedHrv) hrvRawRrCount else 0,
            hrvRejectedRrCount = if (hasAcceptedHrv) hrvRejectedRrCount else 0,
            hrvLowConfidenceRrCount = if (hasAcceptedHrv) hrvLowConfidenceRrCount else 0,
            hrvRmssdRejectedMs = hrvRmssdRejectedMs?.takeIf { it.isFinite() },
            hrvRmssdRejectedSource = hrvRmssdRejectedSource?.trim()?.takeIf { it.isNotEmpty() },
            hrvRmssdRejectedQuality = hrvQualityDiagnosticOrNull(hrvRmssdRejectedQuality),
            hrvRmssdRejectedWindowMs = hrvWindowMsDiagnosticOrNull(hrvRmssdRejectedWindowMs),
            hrvRmssdRejectedWindowEndMs = safeRejectedHrvWindowEndMs,
            hrvRmssdRejectedWindowStartMs = safeRejectedHrvWindowStartMs,
            hrvRmssdRejectedMeanHeartRateBpm = hrvMeanHeartRateDiagnosticOrNull(hrvRmssdRejectedMeanHeartRateBpm),
            hrvRmssdRejectedReferenceHeartRateBpm = hrvMeanHeartRateDiagnosticOrNull(
                hrvRmssdRejectedReferenceHeartRateBpm
            ),
            hrvRmssdRejectedReferenceHeartRateSource = hrvRmssdRejectedReferenceHeartRateSource
                ?.trim()
                ?.takeIf { it.isNotEmpty() },
            hrvRmssdRejectedPreviousMs = acceptedHrvRmssdMsOrNull(hrvRmssdRejectedPreviousMs),
            hrvBaselineRmssdMs = acceptedHrvRmssdMsOrNull(hrvBaselineRmssdMs),
            stressDrivers = stressDrivers.mapNotNull(::stressEvidenceTokenOrNull).distinct(),
            stressDisplayBlockers = stressDisplayBlockers.mapNotNull(::stressEvidenceTokenOrNull).distinct(),
            stressModelVersion = stressModelVersion?.trim()?.takeIf { it.isNotEmpty() },
            stressHeartRateScore = stressScoreComponentOrNull(stressHeartRateScore),
            stressHrvScore = stressScoreComponentOrNull(stressHrvScore),
            stressEdaScore = stressScoreComponentOrNull(stressEdaScore),
            stressHeartRateWeight = stressUnitWeightOrNull(stressHeartRateWeight),
            stressHrvWeight = stressUnitWeightOrNull(stressHrvWeight),
            stressEdaWeight = stressUnitWeightOrNull(stressEdaWeight),
            stressHeartRateBaselineMaturity = stressUnitWeightOrNull(stressHeartRateBaselineMaturity),
            stressHrvBaselineMaturity = stressUnitWeightOrNull(stressHrvBaselineMaturity),
            stressHrvQualityWeight = stressUnitWeightOrNull(stressHrvQualityWeight),
            stressHrvDiagnosticAdjustment = stressHrvDiagnosticAdjustmentOrNull(stressHrvDiagnosticAdjustment),
            stressSignalAlignment = safeStressSignalAlignment,
            stressSignalConfidenceAdjustment = stressSignalConfidenceAdjustmentOrNull(
                stressSignalConfidenceAdjustment
            ).takeIf { safeStressSignalAlignment != null },
            stressSignalSkewMs = stressSignalSkewMsOrNull(stressSignalSkewMs)
                .takeIf { safeStressSignalAlignment != null },
            stepsDaily = safeStepsDaily,
            stepsDailyAtMs = if (safeStepsDaily != null) safeStepsDailyAtMs else 0L,
            caloriesDaily = safeCaloriesDaily,
            caloriesDailyAtMs = if (safeCaloriesDaily != null) safeCaloriesDailyAtMs else 0L,
            distanceDailyM = safeDistanceDailyM,
            distanceDailyMAtMs = if (safeDistanceDailyM != null) safeDistanceDailyMAtMs else 0L,
            stepsPerMin = safeStepsPerMin,
            stepsPerMinAtMs = if (safeStepsPerMin != null) safeStepsPerMinAtMs else 0L,
            stepsDelta = safeStepsDelta,
            stepsDeltaWindowMs = if (safeStepsDelta != null) {
                stepsDeltaWindowMs?.takeIf { it > 0L }
            } else {
                null
            },
            caloriesPerMin = safeCaloriesPerMin,
            caloriesPerMinAtMs = if (safeCaloriesPerMin != null) safeCaloriesPerMinAtMs else 0L,
            caloriesDelta = safeCaloriesDelta,
            caloriesDeltaWindowMs = if (safeCaloriesDelta != null) {
                caloriesDeltaWindowMs?.takeIf { it > 0L }
            } else {
                null
            },
            distanceMPerMin = safeDistanceMPerMin,
            distanceMPerMinAtMs = if (safeDistanceMPerMin != null) safeDistanceMPerMinAtMs else 0L,
            distanceDeltaM = safeDistanceDeltaM,
            distanceDeltaWindowMs = if (safeDistanceDeltaM != null) {
                distanceDeltaWindowMs?.takeIf { it > 0L }
            } else {
                null
            },
            edaSkinConductanceUs = safeEda,
            edaAtMs = if (safeEda != null) safeEdaAtMs else 0L,
            edaStatus = edaStatus.takeIf { safeEda != null },
            edaSource = edaSource?.trim()?.takeIf { safeEda != null && it.isNotEmpty() },
            edaRawTimestamp = edaRawTimestamp?.takeIf { safeEda != null && it >= 0L },
            edaTimestampMode = edaTimestampMode?.trim()?.takeIf { safeEda != null && it.isNotEmpty() },
            edaSampleQuality = safeEdaSampleQuality.takeIf { safeEda != null }
        ).also { latest ->
            latest.motionSummaryFields = sanitizedMotionSummaryFields
            latest.samsungRawSensorProbeFields = sanitizedSamsungRawSensorProbeFields
            latest.stressPriorAudit = StressPriorAuditFields(
                scoreBlendedWithPrior = stressScoreBlendedWithPrior,
                score = stressPriorScore,
                weight = stressPriorWeight,
                ageMs = stressPriorAgeMs,
                ageMin = stressPriorAgeMin,
                source = stressPriorSource,
                originalConfidence = stressPriorOriginalConfidence,
                requiresFreshPhysiology = stressPriorRequiresFreshPhysiology,
                contributesToPhysiology = stressPriorContributesToPhysiology
            )
        }
    }

    private fun putRetainedStressPriorAuditFields(json: JSONObject, latest: HealthMetricsLatest, nowMs: Long) {
        clearRetainedStressPriorAuditFields(json)
        if (latest.stressPriorScore != null) {
            json.put("stress_prior_score", latest.stressPriorScore)
            latest.stressPriorWeight?.let { json.put("stress_prior_weight", it) }
            latest.stressPriorAgeMs.takeIf { it >= 0L }?.let { json.put("stress_prior_age_ms", it) }
            latest.stressPriorAgeMin?.takeIf { it >= 0 }?.let { json.put("stress_prior_age_min", it) }
            latest.stressPriorSource?.let { json.put("stress_prior_source", it) }
            latest.stressPriorOriginalConfidence?.let {
                json.put("stress_prior_original_confidence", it)
            }
            json.put(
                "stress_prior_requires_fresh_physiology",
                latest.stressPriorRequiresFreshPhysiology
            )
            json.put(
                "stress_prior_contributes_to_physiology",
                latest.stressPriorContributesToPhysiology
            )
            if (latest.stressScoreBlendedWithPrior) {
                json.put("stress_score_blended_with_prior", true)
            }
            return
        }
        val hasFreshPhysiology = freshAcceptedHeartRateBpmOrNull(
            heartRateAvailable = latest.heartRateAvailable,
            heartRateBpm = latest.heartRateBpm,
            heartRateAtMs = latest.heartRateAtMs,
            nowMs = nowMs,
            heartRateSource = latest.heartRateSource,
            heartRateSampleQuality = latest.heartRateSampleQuality
        ) != null || freshAcceptedHrvRmssdOrNull(
            hrvAvailable = latest.hrvAvailable,
            hrvRmssdMs = latest.hrvRmssdMs,
            hrvAtMs = latest.hrvAtMs,
            hrvQuality = latest.hrvQuality,
            nowMs = nowMs,
            hrvSampleQuality = latest.hrvSampleQuality,
            hrvSource = latest.hrvSource
        ) != null
        val prior = RetainedStressPriorEvidence.from(
            score = StressDisplayPolicy.latestStressScoreOrNull(latest),
            retainedLastKnown = latest.stressRetainedLastKnown,
            atMs = latest.stressAtMs,
            nowMs = nowMs,
            hasFreshPhysiology = hasFreshPhysiology
        ) ?: return

        json.put("stress_prior_score", prior.score)
        json.put("stress_prior_weight", prior.weight)
        json.put("stress_prior_age_ms", prior.ageMs)
        json.put("stress_prior_age_min", prior.ageMinutes)
        json.put("stress_prior_source", prior.source)
        json.put("stress_prior_original_confidence", latest.stressConfidence)
        json.put("stress_prior_requires_fresh_physiology", true)
        json.put("stress_prior_contributes_to_physiology", true)
    }

    private fun clearRetainedStressPriorAuditFields(json: JSONObject) {
        listOf(
            "stress_prior_score",
            "stress_prior_weight",
            "stress_prior_age_ms",
            "stress_prior_age_min",
            "stress_prior_source",
            "stress_prior_original_confidence",
            "stress_prior_requires_fresh_physiology",
            "stress_prior_contributes_to_physiology",
            "stress_score_blended_with_prior"
        ).forEach(json::remove)
    }
}
