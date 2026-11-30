package ai.etti.clawhark

import org.json.JSONObject
import java.util.Locale

data class CaloriesMovementRate(
    val delta: Double? = null,
    val deltaWindowMs: Long? = null,
    val perMin: Double? = null,
    val perMinAtMs: Long = 0L
)

data class StatusHealthCapabilityTimestamps(
    val healthCapabilitiesAtMs: Long = 0L,
    val androidSensorCapabilitiesAtMs: Long = 0L
)

data class StatusWatchIdentity(
    val watchManufacturer: String? = null,
    val watchBrand: String? = null,
    val watchModel: String? = null,
    val watchDevice: String? = null,
    val androidSdkInt: Int? = null,
    val appTargetSdkInt: Int? = null
)

data class StatusExtendedHealthFields(
    val samsungHealthSensorTrackerTypes: List<String> = emptyList(),
    val samsungHealthSensorStartedTrackerTypes: List<String> = emptyList(),
    val samsungHealthSensorTrackerStartErrors: List<String> = emptyList(),
    val samsungHealthSensorCorePermissions: List<String> = emptyList(),
    val samsungHealthSensorAdvancedPermissions: List<String> = emptyList(),
    val samsungHealthSensorMissingCorePermissions: List<String> = emptyList(),
    val samsungHealthSensorMissingAdvancedPermissions: List<String> = emptyList(),
    val samsungHealthSensorSdkAvailable: Boolean? = null,
    val samsungHealthPlatformConnected: Boolean? = null,
    val samsungHealthConnectionErrorCode: Int? = null,
    val samsungHealthConnectionErrorName: String? = null,
    val samsungHealthConnectionResolutionAvailable: Boolean? = null,
    val samsungHeartRateIbiSupported: Boolean? = null,
    val samsungHeartRateTrackerStarted: Boolean? = null,
    val samsungHeartRateContinuousRuntime: SamsungHeartRateContinuousRuntime = SamsungHeartRateContinuousRuntime(),
    val samsungPpgContinuousSupported: Boolean? = null,
    val samsungEdaContinuousSupported: Boolean? = null,
    val samsungEdaTrackerStarted: Boolean? = null,
    val samsungMfBiaOnDemandSupported: Boolean? = null,
    val edaAvailable: Boolean = false,
    val edaAtMs: Long = 0L,
    val edaSkinConductanceUs: Double? = null,
    val edaStatus: Int? = null,
    val edaSource: String? = null,
    val edaRawTimestamp: Long? = null,
    val edaTimestampMode: String? = null,
    val edaSampleQuality: String? = null,
    val edaAvailabilityAtMs: Long = 0L,
    val edaAvailabilitySource: String? = null,
    val edaAvailabilityReason: String? = null
)


data class StatusUploadFields(
    val uploadsSucceeded: Int = 0,
    val uploadsFailed: Int = 0,
    val uploadsAttempted: Int = 0,
    val micLastUploadCompletedMs: Long = 0L,
    val recordingUploadStrategy: String? = null,
    val recordingUploadTrickleIntervalMs: Long = 0L,
    val recordingUploadBatchLimit: Int? = null,
    val recordingUploadPendingAtDecision: Int? = null,
    val recordingUploadExpectedRemainingAfterBatch: Int? = null,
    val recordingUploadBudgetReason: String? = null,
    val recordingUploadLastBatchLimit: Int? = null,
    val recordingUploadLastBatchPendingAtStart: Int? = null,
    val recordingUploadLastBatchAttempted: Int? = null,
    val recordingUploadLastBatchSucceeded: Int? = null,
    val recordingUploadLastBatchFailed: Int? = null,
    val recordingUploadLastBatchRemaining: Int? = null,
    val recordingUploadLastBatchReason: String? = null,
    val driveStatus: String = "Unknown",
    val driveLastOperation: String? = null,
    val driveLastStage: String? = null,
    val driveLastSuccess: Boolean? = null,
    val driveLastHttpCode: Int? = null,
    val driveLastErrorKind: String? = null,
    val driveLastDiagnosticAtMs: Long = 0L,
    val driveConsecutiveFailures: Int = 0,
    val driveTokenRefreshCount: Int = 0,
    val driveFolderKnown: Boolean? = null,
    val driveAccountEmail: String? = null,
    val driveAccountDisplayName: String? = null,
    val driveAccountPermissionId: String? = null,
    val driveAccountIdentityAtMs: Long = 0L,
    val driveAccountIdentityErrorKind: String? = null,
    val driveTransferAttribution: DriveTransferAttributionSnapshot = DriveTransferAttributionSnapshot(),
    val lastUnexpected: String = "None"
)

data class StatusMicFields(
    val micSilencedBySystem: Boolean = false,
    val audioSessionId: Int = 0,
    val recordingStartedMs: Long = 0L,
    val totalChunks: Int = 0,
    val chunksWithVoice: Int = 0,
    val chunksWithoutVoice: Int = 0,
    val readErrors: Int = 0,
    val recorderServiceRecording: Boolean = false,
    val audioRecordRecordingState: Int = 0,
    val audioRecordActive: Boolean = false,
    val micHardwareActive: Boolean = false,
    val micSessionPresent: Boolean = false,
    val micSessionActive: Boolean = false,
    val micSessionObservable: Boolean = false,
    val micRearmAttempts: Int = 0,
    val micRearmInFlight: Boolean = false,
    val audioReadRestartInFlight: Boolean = false
)

data class StatusBatteryFields(
    val batteryLevel: Int? = null,
    val batteryCharging: Boolean = false,
    val batteryDrainPercentPerHour: Double? = null
)

data class StatusHealthUploadFields(
    val healthStatus: String = "unknown",
    val healthUploadStatus: String = "Unknown",
    val healthUploadRunning: Boolean = false,
    val healthLastUploadedPath: String? = null,
    val healthLastFailedPath: String? = null,
    val healthLastUploadCompletedMs: Long = 0L,
    val healthPendingBatches: Int = 0,
    val healthPendingBytes: Long = 0L,
    val healthOldestPendingBatch: String? = null,
    val healthNewestPendingBatch: String? = null
)

data class StatusAppFields(
    val wordsToday: Int? = null,
    val appVersionName: String? = null,
    val appVersionCode: Long? = null,
    val watchfacePackageInstalled: Boolean = false,
    val watchfaceVersionName: String? = null,
    val watchfaceVersionCode: Long? = null,
    val watchfaceVersionAligned: Boolean = false
)

data class StatusHeartRateFields(
    val heartRateAvailable: Boolean = false,
    val heartRateMeasureAvailable: Boolean = false,
    val passiveHeartRateAvailable: Boolean = false,
    val heartRateAvailabilityAtMs: Long = 0L,
    val heartRateAvailabilitySource: String? = null,
    val heartRateAvailabilityReason: String? = null,
    val heartRateBpm: Double? = null,
    val heartRateAtMs: Long = 0L,
    val heartRateSource: String? = null,
    val heartRateAccuracy: String? = null,
    val heartRateBaselineBpm: Double? = null,
    val heartRateBaselineSamples: Int = 0,
    val heartRateBaselineUpdated: Boolean = false,
    val heartRateBaselineStatus: String? = null,
    val heartRateAvg1mBpm: Double? = null,
    val heartRateAvg5mBpm: Double? = null,
    val heartRateTrendBpmPerMin: Double? = null,
    val heartRateSamples1m: Int = 0,
    val heartRateSamples5m: Int = 0,
    val heartRateSampleQuality: String? = null,
    val heartRateRejectedBpm: Double? = null,
    val heartRateRejectedAtMs: Long = 0L,
    val heartRateRejectedSampleAtMs: Long = 0L,
    val heartRateRejectedSource: String? = null,
    val heartRateRejectedAccuracy: String? = null,
    val heartRateRejectedReason: String? = null,
    val heartRateRejectedPreviousBpm: Double? = null,
    val heartRateRejectedPreviousAtMs: Long = 0L,
    val heartRateRejectedElapsedMs: Long? = null
)

data class StatusHrvFields(
    val hrvRmssdMs: Double? = null,
    val hrvAtMs: Long = 0L,
    val hrvSource: String? = null,
    val hrvAvailable: Boolean = false,
    val hrvAvailabilityAtMs: Long = 0L,
    val hrvAvailabilitySource: String? = null,
    val hrvAvailabilityReason: String? = null,
    val hrvQuality: Double? = null,
    val hrvWindowMs: Double? = null,
    val hrvWindowStartMs: Long = 0L,
    val hrvWindowEndMs: Long = 0L,
    val hrvMeanHeartRateBpm: Double? = null,
    val hrvSdnnMs: Double? = null,
    val hrvPnn50Pct: Double? = null,
    val hrvAvg1mMs: Double? = null,
    val hrvAvg5mMs: Double? = null,
    val hrvTrendMsPerMin: Double? = null,
    val hrvSamples1m: Int = 0,
    val hrvSamples5m: Int = 0,
    val hrvCleanRrCount: Int = 0,
    val hrvRawRrCount: Int = 0,
    val hrvRejectedRrCount: Int = 0,
    val hrvLowConfidenceRrCount: Int = 0,
    val hrvSampleQuality: String? = null,
    val hrvRmssdRejectedMs: Double? = null,
    val hrvRmssdRejectedAtMs: Long = 0L,
    val hrvRmssdRejectedSampleAtMs: Long = 0L,
    val hrvRmssdRejectedSource: String? = null,
    val hrvRmssdRejectedReason: String? = null,
    val hrvRmssdRejectedQuality: Double? = null,
    val hrvRmssdRejectedWindowMs: Double? = null,
    val hrvRmssdRejectedWindowStartMs: Long = 0L,
    val hrvRmssdRejectedWindowEndMs: Long = 0L,
    val hrvRmssdRejectedMeanHeartRateBpm: Double? = null,
    val hrvRmssdRejectedReferenceHeartRateBpm: Double? = null,
    val hrvRmssdRejectedReferenceHeartRateAtMs: Long = 0L,
    val hrvRmssdRejectedReferenceHeartRateSource: String? = null,
    val hrvRmssdRejectedPreviousMs: Double? = null,
    val hrvRmssdRejectedPreviousAtMs: Long = 0L,
    val hrvRmssdRejectedCleanRrCount: Int = 0,
    val hrvRmssdRejectedRawRrCount: Int = 0,
    val hrvRmssdRejectedRrCount: Int = 0,
    val hrvRmssdRejectedLowConfidenceRrCount: Int = 0,
    val hrvBaselineRmssdMs: Double? = null,
    val hrvBaselineSamples: Int = 0,
    val hrvBaselineUpdated: Boolean = false,
    val hrvBaselineStatus: String? = null
)

data class StatusMovementFields(
    val dailyMetricsAvailable: Boolean = false,
    val dailyMetricsAvailabilityAtMs: Long = 0L,
    val dailyMetricsAvailabilitySource: String? = null,
    val dailyMetricsAvailabilityReason: String? = null,
    val passiveActivityAvailable: Boolean = false,
    val passiveActivityAvailabilityAtMs: Long = 0L,
    val passiveActivityAvailabilitySource: String? = null,
    val passiveActivityAvailabilityReason: String? = null,
    val stepsDaily: Double? = null,
    val stepsDailyAtMs: Long = 0L,
    val caloriesDaily: Double? = null,
    val caloriesDailyAtMs: Long = 0L,
    val caloriesMovementRate: CaloriesMovementRate = CaloriesMovementRate(),
    val distanceDailyM: Double? = null,
    val distanceDailyMAtMs: Long = 0L,
    val stepsDelta: Double? = null,
    val stepsDeltaWindowMs: Long? = null,
    val movementActive: Boolean = false,
    val movementAtMs: Long = 0L,
    val movementSource: String? = null,
    val stepsPerMin: Double? = null,
    val stepsPerMinAtMs: Long = 0L,
    val distanceDeltaM: Double? = null,
    val distanceDeltaWindowMs: Long? = null,
    val distanceMPerMin: Double? = null,
    val distanceMPerMinAtMs: Long = 0L,
    val activityState: String? = null,
    val exerciseType: String? = null,
    val activityAtMs: Long = 0L,
    val dailyMetricRejectedMetric: String? = null,
    val dailyMetricRejectedValue: Double? = null,
    val dailyMetricRejectedAtMs: Long = 0L,
    val dailyMetricRejectedSampleAtMs: Long = 0L,
    val dailyMetricRejectedSource: String? = null,
    val dailyMetricRejectedReason: String? = null,
    val userActivityRejectedState: String? = null,
    val userActivityRejectedExerciseType: String? = null,
    val userActivityRejectedAtMs: Long = 0L,
    val userActivityRejectedSampleAtMs: Long = 0L,
    val userActivityRejectedSource: String? = null,
    val userActivityRejectedReason: String? = null
)

data class StatusStressFields(
    val stressScore: Int? = null,
    val stressAvailable: Boolean = stressScore != null,
    val stressLevel: String = "unknown",
    val stressConfidence: Double = 0.0,
    val stressConfidenceTier: String = "unavailable",
    val stressDisplayable: Boolean = false,
    val stressDisplayState: String = "unavailable",
    val stressStaleAfterMs: Long = 0L,
    val stressRetainedLastKnown: Boolean = false,
    val stressShortText: String = "STR --",
    val stressLabel: String = "Stress unknown",
    val stressAtMs: Long = 0L,
    val stressCalculatedAtMs: Long = 0L,
    val stressPrimaryDriver: String = StressInsightSummary.DRIVER_UNKNOWN,
    val stressInsightTitle: String? = null,
    val stressInsightHeadline: String? = null,
    val stressInsightMessage: String? = null,
    val stressDrivers: List<String> = emptyList(),
    val stressDisplayBlockers: List<String> = emptyList(),
    val stressModelVersion: String? = null,
    val stressHeartRateScore: Double? = null,
    val stressHrvScore: Double? = null,
    val stressEdaScore: Double? = null,
    val stressHeartRateWeight: Double? = null,
    val stressHrvWeight: Double? = null,
    val stressEdaWeight: Double? = null,
    val stressHeartRateBaselineMaturity: Double? = null,
    val stressHrvBaselineMaturity: Double? = null,
    val stressHrvQualityWeight: Double? = null,
    val stressHrvDiagnosticAdjustment: Double? = null,
    val stressSignalAlignment: String? = null,
    val stressSignalConfidenceAdjustment: Double? = null,
    val stressSignalSkewMs: Long? = null,
    val stressScoreBlendedWithPrior: Boolean = false,
    val stressPriorScore: Int? = null,
    val stressPriorWeight: Double? = null,
    val stressPriorAgeMs: Long = 0L,
    val stressPriorAgeMin: Int? = null,
    val stressPriorSource: String? = null,
    val stressPriorOriginalConfidence: Double? = null,
    val stressPriorRequiresFreshPhysiology: Boolean = false,
    val stressPriorContributesToPhysiology: Boolean = false,
    val stressHrOnlyFallback: Boolean = false,
    val stressHrvOnlyFallback: Boolean = false
)

data class StatusHealthCapabilityFields(
    val heartRateMeasureSupported: Boolean? = null,
    val heartRatePassiveSupported: Boolean? = null,
    val dailyStepsSupported: Boolean? = null,
    val dailyCaloriesSupported: Boolean? = null,
    val dailyDistanceSupported: Boolean? = null,
    val rawHeartBeatSensorAvailable: Boolean? = null,
    val rawHeartBeatSensorName: String? = null,
    val rawHeartRateSensorAvailable: Boolean? = null,
    val rawHeartRateSensorName: String? = null,
    val passiveHeartRateAvailabilityAtMs: Long = 0L,
    val passiveHeartRateAvailabilitySource: String? = null,
    val passiveHeartRateAvailabilityReason: String? = null
)

internal fun isRecordingUploadWarning(
    uploadsFailed: Int,
    pendingChunks: Int,
    driveStatus: String
): Boolean {
    return uploadsFailed > 0 ||
        pendingChunks >= ClawHarkStatus.VISIBLE_WARNING_PENDING_CHUNKS ||
        driveStatus.equals("FAILED", ignoreCase = true)
}

internal fun isHealthUploadWarning(
    healthUploadStatus: String,
    healthPendingBatches: Int
): Boolean {
    return isHealthUploadStatusWarning(healthUploadStatus) ||
        healthPendingBatches >= ClawHarkStatus.VISIBLE_WARNING_HEALTH_PENDING_BATCHES
}

data class ClawHarkStatus(
    val recording: Boolean,
    val pendingChunks: Int,
    val recorderEnabled: Boolean = true,
    val uploadFields: StatusUploadFields = StatusUploadFields(),
    val micFields: StatusMicFields = StatusMicFields(),
    val batteryFields: StatusBatteryFields = StatusBatteryFields(),
    val healthUploadFields: StatusHealthUploadFields = StatusHealthUploadFields(),
    val appFields: StatusAppFields = StatusAppFields(),
    val heartRateFields: StatusHeartRateFields = StatusHeartRateFields(),
    val hrvFields: StatusHrvFields = StatusHrvFields(),
    val movementFields: StatusMovementFields = StatusMovementFields(),
    val stressFields: StatusStressFields = StatusStressFields(),
    val healthCapabilityFields: StatusHealthCapabilityFields = StatusHealthCapabilityFields(),
    val watchIdentity: StatusWatchIdentity = StatusWatchIdentity(),
    val healthCapabilityTimestamps: StatusHealthCapabilityTimestamps = StatusHealthCapabilityTimestamps(),
    val healthServicesMeasureDataTypes: List<String> = emptyList(),
    val healthServicesPassiveDataTypes: List<String> = emptyList(),
    val extendedHealthFields: StatusExtendedHealthFields = StatusExtendedHealthFields(),
    val capturePauseReason: String? = null,
    val timestampMs: Long = 0L
) {
    val uploadsSucceeded: Int
        get() = uploadFields.uploadsSucceeded

    val uploadsFailed: Int
        get() = uploadFields.uploadsFailed

    val uploadsAttempted: Int
        get() = uploadFields.uploadsAttempted

    val micLastUploadCompletedMs: Long
        get() = uploadFields.micLastUploadCompletedMs

    val recordingUploadStrategy: String?
        get() = uploadFields.recordingUploadStrategy

    val recordingUploadTrickleIntervalMs: Long
        get() = uploadFields.recordingUploadTrickleIntervalMs

    val recordingUploadBatchLimit: Int?
        get() = uploadFields.recordingUploadBatchLimit

    val recordingUploadPendingAtDecision: Int?
        get() = uploadFields.recordingUploadPendingAtDecision

    val recordingUploadExpectedRemainingAfterBatch: Int?
        get() = uploadFields.recordingUploadExpectedRemainingAfterBatch

    val recordingUploadBudgetReason: String?
        get() = uploadFields.recordingUploadBudgetReason

    val recordingUploadLastBatchLimit: Int?
        get() = uploadFields.recordingUploadLastBatchLimit

    val recordingUploadLastBatchPendingAtStart: Int?
        get() = uploadFields.recordingUploadLastBatchPendingAtStart

    val recordingUploadLastBatchAttempted: Int?
        get() = uploadFields.recordingUploadLastBatchAttempted

    val recordingUploadLastBatchSucceeded: Int?
        get() = uploadFields.recordingUploadLastBatchSucceeded

    val recordingUploadLastBatchFailed: Int?
        get() = uploadFields.recordingUploadLastBatchFailed

    val recordingUploadLastBatchRemaining: Int?
        get() = uploadFields.recordingUploadLastBatchRemaining

    val recordingUploadLastBatchReason: String?
        get() = uploadFields.recordingUploadLastBatchReason

    val driveStatus: String
        get() = uploadFields.driveStatus

    val driveLastOperation: String?
        get() = uploadFields.driveLastOperation

    val driveLastStage: String?
        get() = uploadFields.driveLastStage

    val driveLastSuccess: Boolean?
        get() = uploadFields.driveLastSuccess

    val driveLastHttpCode: Int?
        get() = uploadFields.driveLastHttpCode

    val driveLastErrorKind: String?
        get() = uploadFields.driveLastErrorKind

    val driveLastDiagnosticAtMs: Long
        get() = uploadFields.driveLastDiagnosticAtMs

    val driveConsecutiveFailures: Int
        get() = uploadFields.driveConsecutiveFailures

    val driveTokenRefreshCount: Int
        get() = uploadFields.driveTokenRefreshCount

    val driveFolderKnown: Boolean?
        get() = uploadFields.driveFolderKnown

    val driveAccountEmail: String?
        get() = uploadFields.driveAccountEmail

    val driveAccountDisplayName: String?
        get() = uploadFields.driveAccountDisplayName

    val driveAccountPermissionId: String?
        get() = uploadFields.driveAccountPermissionId

    val driveAccountIdentityAtMs: Long
        get() = uploadFields.driveAccountIdentityAtMs

    val driveAccountIdentityErrorKind: String?
        get() = uploadFields.driveAccountIdentityErrorKind

    val driveTransferAttribution: DriveTransferAttributionSnapshot
        get() = uploadFields.driveTransferAttribution

    val lastUnexpected: String
        get() = uploadFields.lastUnexpected

    val micSilencedBySystem: Boolean
        get() = micFields.micSilencedBySystem

    val audioSessionId: Int
        get() = micFields.audioSessionId

    val recordingStartedMs: Long
        get() = micFields.recordingStartedMs

    val totalChunks: Int
        get() = micFields.totalChunks

    val chunksWithVoice: Int
        get() = micFields.chunksWithVoice

    val chunksWithoutVoice: Int
        get() = micFields.chunksWithoutVoice

    val readErrors: Int
        get() = micFields.readErrors

    val recorderServiceRecording: Boolean
        get() = micFields.recorderServiceRecording

    val audioRecordRecordingState: Int
        get() = micFields.audioRecordRecordingState

    val audioRecordActive: Boolean
        get() = micFields.audioRecordActive

    val micHardwareActive: Boolean
        get() = micFields.micHardwareActive

    val micSessionPresent: Boolean
        get() = micFields.micSessionPresent

    val micSessionActive: Boolean
        get() = micFields.micSessionActive

    val micSessionObservable: Boolean
        get() = micFields.micSessionObservable

    val micRearmAttempts: Int
        get() = micFields.micRearmAttempts

    val micRearmInFlight: Boolean
        get() = micFields.micRearmInFlight

    val audioReadRestartInFlight: Boolean
        get() = micFields.audioReadRestartInFlight

    val batteryLevel: Int?
        get() = batteryFields.batteryLevel

    val batteryCharging: Boolean
        get() = batteryFields.batteryCharging

    val batteryDrainPercentPerHour: Double?
        get() = batteryFields.batteryDrainPercentPerHour

    val healthStatus: String
        get() = healthUploadFields.healthStatus

    val healthUploadStatus: String
        get() = healthUploadFields.healthUploadStatus

    val healthUploadRunning: Boolean
        get() = healthUploadFields.healthUploadRunning

    val healthLastUploadedPath: String?
        get() = healthUploadFields.healthLastUploadedPath

    val healthLastFailedPath: String?
        get() = healthUploadFields.healthLastFailedPath

    val healthLastUploadCompletedMs: Long
        get() = healthUploadFields.healthLastUploadCompletedMs

    val healthPendingBatches: Int
        get() = healthUploadFields.healthPendingBatches

    val healthPendingBytes: Long
        get() = healthUploadFields.healthPendingBytes

    val healthOldestPendingBatch: String?
        get() = healthUploadFields.healthOldestPendingBatch

    val healthNewestPendingBatch: String?
        get() = healthUploadFields.healthNewestPendingBatch

    val wordsToday: Int?
        get() = appFields.wordsToday

    val appVersionName: String?
        get() = appFields.appVersionName

    val appVersionCode: Long?
        get() = appFields.appVersionCode

    val watchfacePackageInstalled: Boolean
        get() = appFields.watchfacePackageInstalled

    val watchfaceVersionName: String?
        get() = appFields.watchfaceVersionName

    val watchfaceVersionCode: Long?
        get() = appFields.watchfaceVersionCode

    val watchfaceVersionAligned: Boolean
        get() = appFields.watchfaceVersionAligned

    val heartRateAvailable: Boolean
        get() = heartRateFields.heartRateAvailable

    val heartRateMeasureAvailable: Boolean
        get() = heartRateFields.heartRateMeasureAvailable

    val passiveHeartRateAvailable: Boolean
        get() = heartRateFields.passiveHeartRateAvailable

    val heartRateAvailabilityAtMs: Long
        get() = heartRateFields.heartRateAvailabilityAtMs

    val heartRateAvailabilitySource: String?
        get() = heartRateFields.heartRateAvailabilitySource

    val heartRateAvailabilityReason: String?
        get() = heartRateFields.heartRateAvailabilityReason

    val heartRateBpm: Double?
        get() = heartRateFields.heartRateBpm

    val heartRateAtMs: Long
        get() = heartRateFields.heartRateAtMs

    val heartRateSource: String?
        get() = heartRateFields.heartRateSource

    val heartRateAccuracy: String?
        get() = heartRateFields.heartRateAccuracy

    val heartRateBaselineBpm: Double?
        get() = heartRateFields.heartRateBaselineBpm

    val heartRateBaselineSamples: Int
        get() = heartRateFields.heartRateBaselineSamples

    val heartRateBaselineUpdated: Boolean
        get() = heartRateFields.heartRateBaselineUpdated

    val heartRateBaselineStatus: String?
        get() = heartRateFields.heartRateBaselineStatus

    val heartRateAvg1mBpm: Double?
        get() = heartRateFields.heartRateAvg1mBpm

    val heartRateAvg5mBpm: Double?
        get() = heartRateFields.heartRateAvg5mBpm

    val heartRateTrendBpmPerMin: Double?
        get() = heartRateFields.heartRateTrendBpmPerMin

    val heartRateSamples1m: Int
        get() = heartRateFields.heartRateSamples1m

    val heartRateSamples5m: Int
        get() = heartRateFields.heartRateSamples5m

    val heartRateSampleQuality: String?
        get() = heartRateFields.heartRateSampleQuality

    val heartRateRejectedBpm: Double?
        get() = heartRateFields.heartRateRejectedBpm

    val heartRateRejectedAtMs: Long
        get() = heartRateFields.heartRateRejectedAtMs

    val heartRateRejectedSampleAtMs: Long
        get() = heartRateFields.heartRateRejectedSampleAtMs

    val heartRateRejectedSource: String?
        get() = heartRateFields.heartRateRejectedSource

    val heartRateRejectedAccuracy: String?
        get() = heartRateFields.heartRateRejectedAccuracy

    val heartRateRejectedReason: String?
        get() = heartRateFields.heartRateRejectedReason

    val heartRateRejectedPreviousBpm: Double?
        get() = heartRateFields.heartRateRejectedPreviousBpm

    val heartRateRejectedPreviousAtMs: Long
        get() = heartRateFields.heartRateRejectedPreviousAtMs

    val heartRateRejectedElapsedMs: Long?
        get() = heartRateFields.heartRateRejectedElapsedMs

    val hrvRmssdMs: Double?
        get() = hrvFields.hrvRmssdMs

    val hrvAtMs: Long
        get() = hrvFields.hrvAtMs

    val hrvSource: String?
        get() = hrvFields.hrvSource

    val hrvAvailable: Boolean
        get() = hrvFields.hrvAvailable

    val hrvAvailabilityAtMs: Long
        get() = hrvFields.hrvAvailabilityAtMs

    val hrvAvailabilitySource: String?
        get() = hrvFields.hrvAvailabilitySource

    val hrvAvailabilityReason: String?
        get() = hrvFields.hrvAvailabilityReason

    val hrvQuality: Double?
        get() = hrvFields.hrvQuality

    val hrvWindowMs: Double?
        get() = hrvFields.hrvWindowMs

    val hrvWindowStartMs: Long
        get() = hrvFields.hrvWindowStartMs

    val hrvWindowEndMs: Long
        get() = hrvFields.hrvWindowEndMs

    val hrvMeanHeartRateBpm: Double?
        get() = hrvFields.hrvMeanHeartRateBpm

    val hrvSdnnMs: Double?
        get() = hrvFields.hrvSdnnMs

    val hrvPnn50Pct: Double?
        get() = hrvFields.hrvPnn50Pct

    val hrvAvg1mMs: Double?
        get() = hrvFields.hrvAvg1mMs

    val hrvAvg5mMs: Double?
        get() = hrvFields.hrvAvg5mMs

    val hrvTrendMsPerMin: Double?
        get() = hrvFields.hrvTrendMsPerMin

    val hrvSamples1m: Int
        get() = hrvFields.hrvSamples1m

    val hrvSamples5m: Int
        get() = hrvFields.hrvSamples5m

    val hrvCleanRrCount: Int
        get() = hrvFields.hrvCleanRrCount

    val hrvRawRrCount: Int
        get() = hrvFields.hrvRawRrCount

    val hrvRejectedRrCount: Int
        get() = hrvFields.hrvRejectedRrCount

    val hrvLowConfidenceRrCount: Int
        get() = hrvFields.hrvLowConfidenceRrCount

    val hrvSampleQuality: String?
        get() = hrvFields.hrvSampleQuality

    val hrvRmssdRejectedMs: Double?
        get() = hrvFields.hrvRmssdRejectedMs

    val hrvRmssdRejectedAtMs: Long
        get() = hrvFields.hrvRmssdRejectedAtMs

    val hrvRmssdRejectedSampleAtMs: Long
        get() = hrvFields.hrvRmssdRejectedSampleAtMs

    val hrvRmssdRejectedSource: String?
        get() = hrvFields.hrvRmssdRejectedSource

    val hrvRmssdRejectedReason: String?
        get() = hrvFields.hrvRmssdRejectedReason

    val hrvRmssdRejectedQuality: Double?
        get() = hrvFields.hrvRmssdRejectedQuality

    val hrvRmssdRejectedWindowMs: Double?
        get() = hrvFields.hrvRmssdRejectedWindowMs

    val hrvRmssdRejectedWindowStartMs: Long
        get() = hrvFields.hrvRmssdRejectedWindowStartMs

    val hrvRmssdRejectedWindowEndMs: Long
        get() = hrvFields.hrvRmssdRejectedWindowEndMs

    val hrvRmssdRejectedMeanHeartRateBpm: Double?
        get() = hrvFields.hrvRmssdRejectedMeanHeartRateBpm

    val hrvRmssdRejectedReferenceHeartRateBpm: Double?
        get() = hrvFields.hrvRmssdRejectedReferenceHeartRateBpm

    val hrvRmssdRejectedReferenceHeartRateAtMs: Long
        get() = hrvFields.hrvRmssdRejectedReferenceHeartRateAtMs

    val hrvRmssdRejectedReferenceHeartRateSource: String?
        get() = hrvFields.hrvRmssdRejectedReferenceHeartRateSource

    val hrvRmssdRejectedPreviousMs: Double?
        get() = hrvFields.hrvRmssdRejectedPreviousMs

    val hrvRmssdRejectedPreviousAtMs: Long
        get() = hrvFields.hrvRmssdRejectedPreviousAtMs

    val hrvRmssdRejectedCleanRrCount: Int
        get() = hrvFields.hrvRmssdRejectedCleanRrCount

    val hrvRmssdRejectedRawRrCount: Int
        get() = hrvFields.hrvRmssdRejectedRawRrCount

    val hrvRmssdRejectedRrCount: Int
        get() = hrvFields.hrvRmssdRejectedRrCount

    val hrvRmssdRejectedLowConfidenceRrCount: Int
        get() = hrvFields.hrvRmssdRejectedLowConfidenceRrCount

    val hrvBaselineRmssdMs: Double?
        get() = hrvFields.hrvBaselineRmssdMs

    val hrvBaselineSamples: Int
        get() = hrvFields.hrvBaselineSamples

    val hrvBaselineUpdated: Boolean
        get() = hrvFields.hrvBaselineUpdated

    val hrvBaselineStatus: String?
        get() = hrvFields.hrvBaselineStatus

    val dailyMetricsAvailable: Boolean
        get() = movementFields.dailyMetricsAvailable

    val dailyMetricsAvailabilityAtMs: Long
        get() = movementFields.dailyMetricsAvailabilityAtMs

    val dailyMetricsAvailabilitySource: String?
        get() = movementFields.dailyMetricsAvailabilitySource

    val dailyMetricsAvailabilityReason: String?
        get() = movementFields.dailyMetricsAvailabilityReason

    val passiveActivityAvailable: Boolean
        get() = movementFields.passiveActivityAvailable

    val passiveActivityAvailabilityAtMs: Long
        get() = movementFields.passiveActivityAvailabilityAtMs

    val passiveActivityAvailabilitySource: String?
        get() = movementFields.passiveActivityAvailabilitySource

    val passiveActivityAvailabilityReason: String?
        get() = movementFields.passiveActivityAvailabilityReason

    val stepsDaily: Double?
        get() = movementFields.stepsDaily

    val stepsDailyAtMs: Long
        get() = movementFields.stepsDailyAtMs

    val caloriesDaily: Double?
        get() = movementFields.caloriesDaily

    val caloriesDailyAtMs: Long
        get() = movementFields.caloriesDailyAtMs

    val caloriesMovementRate: CaloriesMovementRate
        get() = movementFields.caloriesMovementRate

    val distanceDailyM: Double?
        get() = movementFields.distanceDailyM

    val distanceDailyMAtMs: Long
        get() = movementFields.distanceDailyMAtMs

    val stepsDelta: Double?
        get() = movementFields.stepsDelta

    val stepsDeltaWindowMs: Long?
        get() = movementFields.stepsDeltaWindowMs

    val movementActive: Boolean
        get() = movementFields.movementActive

    val movementAtMs: Long
        get() = movementFields.movementAtMs

    val movementSource: String?
        get() = movementFields.movementSource

    val stepsPerMin: Double?
        get() = movementFields.stepsPerMin

    val stepsPerMinAtMs: Long
        get() = movementFields.stepsPerMinAtMs

    val distanceDeltaM: Double?
        get() = movementFields.distanceDeltaM

    val distanceDeltaWindowMs: Long?
        get() = movementFields.distanceDeltaWindowMs

    val distanceMPerMin: Double?
        get() = movementFields.distanceMPerMin

    val distanceMPerMinAtMs: Long
        get() = movementFields.distanceMPerMinAtMs

    val activityState: String?
        get() = movementFields.activityState

    val exerciseType: String?
        get() = movementFields.exerciseType

    val activityAtMs: Long
        get() = movementFields.activityAtMs

    val dailyMetricRejectedMetric: String?
        get() = movementFields.dailyMetricRejectedMetric

    val dailyMetricRejectedValue: Double?
        get() = movementFields.dailyMetricRejectedValue

    val dailyMetricRejectedAtMs: Long
        get() = movementFields.dailyMetricRejectedAtMs

    val dailyMetricRejectedSampleAtMs: Long
        get() = movementFields.dailyMetricRejectedSampleAtMs

    val dailyMetricRejectedSource: String?
        get() = movementFields.dailyMetricRejectedSource

    val dailyMetricRejectedReason: String?
        get() = movementFields.dailyMetricRejectedReason

    val userActivityRejectedState: String?
        get() = movementFields.userActivityRejectedState

    val userActivityRejectedExerciseType: String?
        get() = movementFields.userActivityRejectedExerciseType

    val userActivityRejectedAtMs: Long
        get() = movementFields.userActivityRejectedAtMs

    val userActivityRejectedSampleAtMs: Long
        get() = movementFields.userActivityRejectedSampleAtMs

    val userActivityRejectedSource: String?
        get() = movementFields.userActivityRejectedSource

    val userActivityRejectedReason: String?
        get() = movementFields.userActivityRejectedReason

    val stressScore: Int?
        get() = stressFields.stressScore

    val stressAvailable: Boolean
        get() = stressFields.stressAvailable

    val stressLevel: String
        get() = stressFields.stressLevel

    val stressConfidence: Double
        get() = stressFields.stressConfidence

    val stressConfidenceTier: String
        get() = stressFields.stressConfidenceTier

    val stressDisplayable: Boolean
        get() = stressFields.stressDisplayable

    val stressDisplayState: String
        get() = stressFields.stressDisplayState

    val stressStaleAfterMs: Long
        get() = stressFields.stressStaleAfterMs

    val stressRetainedLastKnown: Boolean
        get() = stressFields.stressRetainedLastKnown

    val stressShortText: String
        get() = stressFields.stressShortText

    val stressLabel: String
        get() = stressFields.stressLabel

    val stressAtMs: Long
        get() = stressFields.stressAtMs

    val stressCalculatedAtMs: Long
        get() = stressFields.stressCalculatedAtMs

    val stressPrimaryDriver: String
        get() = stressFields.stressPrimaryDriver

    val stressInsightTitle: String?
        get() = stressFields.stressInsightTitle

    val stressInsightHeadline: String?
        get() = stressFields.stressInsightHeadline

    val stressInsightMessage: String?
        get() = stressFields.stressInsightMessage

    val stressDrivers: List<String>
        get() = stressFields.stressDrivers

    val stressDisplayBlockers: List<String>
        get() = stressFields.stressDisplayBlockers

    val stressModelVersion: String?
        get() = stressFields.stressModelVersion

    val stressHeartRateScore: Double?
        get() = stressFields.stressHeartRateScore

    val stressHrvScore: Double?
        get() = stressFields.stressHrvScore

    val stressEdaScore: Double?
        get() = stressFields.stressEdaScore

    val stressHeartRateWeight: Double?
        get() = stressFields.stressHeartRateWeight

    val stressHrvWeight: Double?
        get() = stressFields.stressHrvWeight

    val stressEdaWeight: Double?
        get() = stressFields.stressEdaWeight

    val stressHeartRateBaselineMaturity: Double?
        get() = stressFields.stressHeartRateBaselineMaturity

    val stressHrvBaselineMaturity: Double?
        get() = stressFields.stressHrvBaselineMaturity

    val stressHrvQualityWeight: Double?
        get() = stressFields.stressHrvQualityWeight

    val stressHrvDiagnosticAdjustment: Double?
        get() = stressFields.stressHrvDiagnosticAdjustment

    val stressSignalAlignment: String?
        get() = stressFields.stressSignalAlignment

    val stressSignalConfidenceAdjustment: Double?
        get() = stressFields.stressSignalConfidenceAdjustment

    val stressSignalSkewMs: Long?
        get() = stressFields.stressSignalSkewMs

    val stressScoreBlendedWithPrior: Boolean
        get() = stressFields.stressScoreBlendedWithPrior

    val stressPriorScore: Int?
        get() = stressFields.stressPriorScore

    val stressPriorWeight: Double?
        get() = stressFields.stressPriorWeight

    val stressPriorAgeMs: Long
        get() = stressFields.stressPriorAgeMs

    val stressPriorAgeMin: Int?
        get() = stressFields.stressPriorAgeMin

    val stressPriorSource: String?
        get() = stressFields.stressPriorSource

    val stressPriorOriginalConfidence: Double?
        get() = stressFields.stressPriorOriginalConfidence

    val stressPriorRequiresFreshPhysiology: Boolean
        get() = stressFields.stressPriorRequiresFreshPhysiology

    val stressPriorContributesToPhysiology: Boolean
        get() = stressFields.stressPriorContributesToPhysiology

    val stressHrOnlyFallback: Boolean
        get() = stressFields.stressHrOnlyFallback

    val stressHrvOnlyFallback: Boolean
        get() = stressFields.stressHrvOnlyFallback

    val heartRateMeasureSupported: Boolean?
        get() = healthCapabilityFields.heartRateMeasureSupported

    val heartRatePassiveSupported: Boolean?
        get() = healthCapabilityFields.heartRatePassiveSupported

    val dailyStepsSupported: Boolean?
        get() = healthCapabilityFields.dailyStepsSupported

    val dailyCaloriesSupported: Boolean?
        get() = healthCapabilityFields.dailyCaloriesSupported

    val dailyDistanceSupported: Boolean?
        get() = healthCapabilityFields.dailyDistanceSupported

    val rawHeartBeatSensorAvailable: Boolean?
        get() = healthCapabilityFields.rawHeartBeatSensorAvailable

    val rawHeartBeatSensorName: String?
        get() = healthCapabilityFields.rawHeartBeatSensorName

    val rawHeartRateSensorAvailable: Boolean?
        get() = healthCapabilityFields.rawHeartRateSensorAvailable

    val rawHeartRateSensorName: String?
        get() = healthCapabilityFields.rawHeartRateSensorName

    val passiveHeartRateAvailabilityAtMs: Long
        get() = healthCapabilityFields.passiveHeartRateAvailabilityAtMs

    val passiveHeartRateAvailabilitySource: String?
        get() = healthCapabilityFields.passiveHeartRateAvailabilitySource

    val passiveHeartRateAvailabilityReason: String?
        get() = healthCapabilityFields.passiveHeartRateAvailabilityReason

    val watchManufacturer: String?
        get() = watchIdentity.watchManufacturer

    val watchBrand: String?
        get() = watchIdentity.watchBrand

    val watchModel: String?
        get() = watchIdentity.watchModel

    val watchDevice: String?
        get() = watchIdentity.watchDevice

    val androidSdkInt: Int?
        get() = watchIdentity.androidSdkInt

    val appTargetSdkInt: Int?
        get() = watchIdentity.appTargetSdkInt

    val healthCapabilitiesAtMs: Long
        get() = healthCapabilityTimestamps.healthCapabilitiesAtMs

    val androidSensorCapabilitiesAtMs: Long
        get() = healthCapabilityTimestamps.androidSensorCapabilitiesAtMs

    val samsungHealthSensorTrackerTypes: List<String>
        get() = extendedHealthFields.samsungHealthSensorTrackerTypes

    val samsungHealthSensorStartedTrackerTypes: List<String>
        get() = extendedHealthFields.samsungHealthSensorStartedTrackerTypes

    val samsungHealthSensorTrackerStartErrors: List<String>
        get() = extendedHealthFields.samsungHealthSensorTrackerStartErrors

    val samsungHealthSensorCorePermissions: List<String>
        get() = extendedHealthFields.samsungHealthSensorCorePermissions

    val samsungHealthSensorAdvancedPermissions: List<String>
        get() = extendedHealthFields.samsungHealthSensorAdvancedPermissions

    val samsungHealthSensorMissingCorePermissions: List<String>
        get() = extendedHealthFields.samsungHealthSensorMissingCorePermissions

    val samsungHealthSensorMissingAdvancedPermissions: List<String>
        get() = extendedHealthFields.samsungHealthSensorMissingAdvancedPermissions

    val samsungHealthSensorSdkAvailable: Boolean?
        get() = extendedHealthFields.samsungHealthSensorSdkAvailable

    val samsungHealthPlatformConnected: Boolean?
        get() = extendedHealthFields.samsungHealthPlatformConnected

    val samsungHealthConnectionErrorCode: Int?
        get() = extendedHealthFields.samsungHealthConnectionErrorCode

    val samsungHealthConnectionErrorName: String?
        get() = extendedHealthFields.samsungHealthConnectionErrorName

    val samsungHealthConnectionResolutionAvailable: Boolean?
        get() = extendedHealthFields.samsungHealthConnectionResolutionAvailable

    val samsungHeartRateIbiSupported: Boolean?
        get() = extendedHealthFields.samsungHeartRateIbiSupported

    val samsungHeartRateTrackerStarted: Boolean?
        get() = extendedHealthFields.samsungHeartRateTrackerStarted

    val samsungHeartRateContinuousRuntime: SamsungHeartRateContinuousRuntime
        get() = extendedHealthFields.samsungHeartRateContinuousRuntime

    val samsungPpgContinuousSupported: Boolean?
        get() = extendedHealthFields.samsungPpgContinuousSupported

    val samsungEdaContinuousSupported: Boolean?
        get() = extendedHealthFields.samsungEdaContinuousSupported

    val samsungEdaTrackerStarted: Boolean?
        get() = extendedHealthFields.samsungEdaTrackerStarted

    val samsungMfBiaOnDemandSupported: Boolean?
        get() = extendedHealthFields.samsungMfBiaOnDemandSupported

    val edaAvailable: Boolean
        get() = extendedHealthFields.edaAvailable

    val edaAtMs: Long
        get() = extendedHealthFields.edaAtMs

    val edaSkinConductanceUs: Double?
        get() = extendedHealthFields.edaSkinConductanceUs

    val edaStatus: Int?
        get() = extendedHealthFields.edaStatus

    val edaSource: String?
        get() = extendedHealthFields.edaSource

    val edaRawTimestamp: Long?
        get() = extendedHealthFields.edaRawTimestamp

    val edaTimestampMode: String?
        get() = extendedHealthFields.edaTimestampMode

    val edaSampleQuality: String?
        get() = extendedHealthFields.edaSampleQuality

    val edaAvailabilityAtMs: Long
        get() = extendedHealthFields.edaAvailabilityAtMs

    val edaAvailabilitySource: String?
        get() = extendedHealthFields.edaAvailabilitySource

    val edaAvailabilityReason: String?
        get() = extendedHealthFields.edaAvailabilityReason

    val caloriesDelta: Double?
        get() = movementFields.caloriesMovementRate.delta

    val caloriesDeltaWindowMs: Long?
        get() = movementFields.caloriesMovementRate.deltaWindowMs

    val caloriesPerMin: Double?
        get() = movementFields.caloriesMovementRate.perMin

    val caloriesPerMinAtMs: Long
        get() = movementFields.caloriesMovementRate.perMinAtMs
    val hasUploadWarning: Boolean
        get() = hasRecordingUploadWarning || hasHealthUploadWarning

    val hasRecordingUploadWarning: Boolean
        get() = isRecordingUploadWarning(
            uploadsFailed = uploadsFailed,
            pendingChunks = pendingChunks,
            driveStatus = driveStatus
        )

    val hasHealthUploadWarning: Boolean
        get() = isHealthUploadWarning(
            healthUploadStatus = healthUploadStatus,
            healthPendingBatches = healthPendingBatches
        )

    val hasStressInsight: Boolean
        get() = hasFreshStressInsight(System.currentTimeMillis())

    fun hasStressInsight(nowMs: Long): Boolean = hasFreshStressInsight(nowMs)

    fun hasFreshStressInsight(nowMs: Long): Boolean {
        return StressDisplayPolicy.displayDecision(this, nowMs).displayable &&
            !MovementStressPolicy.suppressesStress(this, nowMs)
    }

    fun toPresentation(nowMs: Long = System.currentTimeMillis()): ClawHarkPresentation {
        val heartRateInsight = HealthInsightPolicy.heartRateInsight(this, nowMs)
        val contextHeartRateInsight = heartRateInsight?.takeIf { it.contextFirst }
        val urgentHeartRateInsight = heartRateInsight?.takeIf { it.urgent }
        val stressDisplayDecision = StressDisplayPolicy.displayDecision(this, nowMs)
        val displayStressShortText = StressDisplayPolicy.stressShortText(
            score = stressDisplayDecision.score,
            confidence = stressConfidence
        )
        val displayStressLevel = StressDisplayPolicy.stressLevel(stressDisplayDecision.score, stressConfidence)
        val freshStressInsight = stressDisplayDecision.displayable &&
            !MovementStressPolicy.suppressesStress(this, nowMs) &&
            contextHeartRateInsight == null
        val freshStressDrivers = HealthSignalFreshness.stressDrivers(this, nowMs)
        val hrOnlyStressInsight = freshStressInsight && (stressHrOnlyFallback || freshStressDrivers.contains(HR_ONLY_STRESS_DRIVER))
        val hrvOnlyStressInsight = freshStressInsight && (stressHrvOnlyFallback || freshStressDrivers.contains(HRV_ONLY_STRESS_DRIVER))
        val hrvInsight = HealthInsightPolicy.hrvInsight(this, nowMs)
        val stressEvidence = if (freshStressInsight) {
            StressEvidenceFormatter.statusEvidence(this, nowMs)
        } else {
            emptyList()
        }
        val stressWarning = freshStressInsight && displayStressLevel.lowercase(Locale.US) in setOf("high", "elevated")
        val supportingHeartRateInsight = heartRateInsight
            ?.takeUnless { it.contextFirst || it.urgent }
            ?.takeIf { !freshStressInsight && hrvInsight == null }
        val activeHeartRateInsight = contextHeartRateInsight ?: urgentHeartRateInsight ?: supportingHeartRateInsight
        val wordsTodayValue = wordsToday
        val batteryLevelValue = batteryLevel
        val uploadAuditEvidence = uploadAuditEvidence()
        val shortText = when {
            activeHeartRateInsight != null && activeHeartRateInsight.contextFirst -> activeHeartRateInsight.shortText.take(MAX_SHORT_TEXT_CHARS)
            activeHeartRateInsight != null && activeHeartRateInsight.urgent -> activeHeartRateInsight.shortText.take(MAX_SHORT_TEXT_CHARS)
            freshStressInsight -> displayStressShortText.take(MAX_SHORT_TEXT_CHARS)
            hrvInsight != null -> hrvInsight.shortText.take(MAX_SHORT_TEXT_CHARS)
            activeHeartRateInsight != null -> activeHeartRateInsight.shortText.take(MAX_SHORT_TEXT_CHARS)
            wordsTodayValue != null && wordsTodayValue > 0 -> compactNumber(wordsTodayValue)
            recording -> "OK"
            else -> "OFF"
        }
        val title = when {
            activeHeartRateInsight != null && activeHeartRateInsight.contextFirst -> activeHeartRateInsight.title
            activeHeartRateInsight != null && activeHeartRateInsight.urgent -> activeHeartRateInsight.title
            freshStressInsight -> stressTitle(nowMs)
            hrvInsight != null -> hrvInsight.title
            activeHeartRateInsight != null -> activeHeartRateInsight.title
            wordsTodayValue != null && wordsTodayValue > 0 -> "Words today"
            else -> "ClawHark"
        }
        val detailParts = buildList {
            if (activeHeartRateInsight != null) {
                add(activeHeartRateInsight.detailText)
                if (freshStressInsight && activeHeartRateInsight.urgent) {
                    add(displayStressShortText)
                }
            } else if (freshStressInsight) {
                addAll(stressEvidence)
            } else if (hrvInsight != null) {
                add(hrvInsight.detailText)
            }
            wordsTodayValue?.takeIf { it > 0 }?.let {
                add("${compactNumber(it)} words")
            }
            if (isEmpty()) add(if (recording) "Ready" else "Recorder off")
        }
        val detail = detailParts.joinToString(" · ")
        val rangeValue = if (activeHeartRateInsight != null && (activeHeartRateInsight.contextFirst || activeHeartRateInsight.urgent)) {
            activeHeartRateInsight.rangeValue
        } else if (freshStressInsight) {
            stressDisplayDecision.score!!.toFloat().coerceIn(0f, 100f)
        } else if (hrvInsight != null) {
            hrvInsight.rangeValue
        } else if (activeHeartRateInsight != null) {
            activeHeartRateInsight.rangeValue
        } else if (batteryLevelValue != null) {
            batteryLevelValue.coerceIn(0, 100).toFloat()
        } else if (recording) {
            100f
        } else {
            0f
        }
        val mode = when {
            activeHeartRateInsight != null -> activeHeartRateInsight.mode
            freshStressInsight && hrOnlyStressInsight -> "stress_hr_only"
            freshStressInsight && hrvOnlyStressInsight -> "stress_hrv_only"
            freshStressInsight -> "stress"
            hrvInsight != null -> hrvInsight.mode
            wordsTodayValue != null && wordsTodayValue > 0 -> "words_today"
            recording -> "ready"
            else -> "off"
        }
        val evidence = when {
            activeHeartRateInsight != null -> activeHeartRateInsight.evidence
            freshStressInsight -> stressEvidence
            hrvInsight != null -> hrvInsight.evidence
            wordsTodayValue != null && wordsTodayValue > 0 -> listOf("words_today=$wordsTodayValue")
            recording -> listOf("ready=true")
            else -> listOf("recording=false")
        }
        val auditEvidence = (evidence + uploadAuditEvidence).withHealthSourceAuditLines(this, nowMs)

        return ClawHarkPresentation(
            mode = mode,
            title = title,
            shortText = shortText,
            detailText = detail,
            rangeValue = rangeValue,
            warning = activeHeartRateInsight?.warning == true ||
                (activeHeartRateInsight == null && (stressWarning || hrvInsight != null)),
            evidence = evidence,
            auditEvidence = auditEvidence
        )
    }

    private fun uploadAuditEvidence(): List<String> = buildList {
        if (hasRecordingUploadWarning) {
            add("recording_upload_warning=true")
            add("local_chunks=$pendingChunks")
            if (uploadsFailed > 0) add("upload_failures=$uploadsFailed")
            if (driveStatus.equals("FAILED", ignoreCase = true)) add("drive_status=FAILED")
        }
        if (hasHealthUploadWarning) {
            add("health_upload_warning=true")
            add("health_pending_batches=$healthPendingBatches")
            add("health_status=$healthStatus")
            add("health_upload_status=$healthUploadStatus")
        }
    }

    private fun stressTitle(nowMs: Long): String {
        val decision = StressDisplayPolicy.displayDecision(this, nowMs)
        val level = StressDisplayPolicy.stressLevel(decision.score, stressConfidence).lowercase(Locale.US)
        if (level in setOf("high", "elevated")) {
            val summary = StressInsightSummary.forStatusPresentation(this, nowMs)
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

    companion object {
        const val WARNING_PENDING_CHUNKS = RecorderBatteryLifePolicy.RECORDING_UPLOAD_WARNING_PENDING_CHUNKS
        const val VISIBLE_WARNING_PENDING_CHUNKS =
            RecorderBatteryLifePolicy.RECORDING_UPLOAD_VISIBLE_WARNING_PENDING_CHUNKS
        const val MAX_WARNING_CHUNKS = 20
        const val WARNING_HEALTH_PENDING_BATCHES = RecorderBatteryLifePolicy.HEALTH_UPLOAD_WARNING_PENDING_BATCHES
        const val VISIBLE_WARNING_HEALTH_PENDING_BATCHES =
            RecorderBatteryLifePolicy.HEALTH_UPLOAD_VISIBLE_WARNING_PENDING_BATCHES
        const val MAX_WARNING_HEALTH_BATCHES = 16
        private const val HR_ONLY_STRESS_DRIVER = "hr_only_mature_sustained_signal"
        private const val HRV_ONLY_STRESS_DRIVER = "hrv_only_mature_sustained_signal"
        private const val MAX_SHORT_TEXT_CHARS = 8

        fun fromJson(jsonText: String, fallbackChunks: Int = 0): ClawHarkStatus {
            val json = JSONObject(jsonText)
            val heartRateAtMs = json.optNonNegativeLongOrNull("heart_rate_at_ms")?.takeIf { it > 0L } ?: 0L
            val hrvAtMs = json.optNonNegativeLongOrNull("hrv_at_ms")?.takeIf { it > 0L } ?: 0L
            val hrvAvailable = json.optBoolean("hrv_available", false)
            val heartRateSampleQuality = json.optCleanString("heart_rate_sample_quality")
            val hrvSampleQuality = json.optCleanString("hrv_sample_quality")
            val hrvSource = json.optCleanString("hrv_source")
            val rawHeartRateBpm = json.optFiniteDoubleOrNull("heart_rate_bpm")?.takeIf { heartRateAtMs > 0L }
            val rawHrvRmssdMs = json.optFiniteDoubleOrNull("hrv_rmssd_ms")
                ?.takeIf { hrvAvailable && hrvAtMs > 0L }
            val acceptedHeartRateBpm = acceptedHeartRateBpmOrNull(rawHeartRateBpm)
                ?.takeIf { sampleQualityAllowsAcceptedCurrentSample(heartRateSampleQuality) }
            val acceptedHrvRmssdMs = acceptedHrvRmssdMsOrNull(rawHrvRmssdMs)
                ?.takeIf { hasHrvEvidenceProvenance(hrvAvailable, hrvSource) }
                ?.takeIf { sampleQualityAllowsAcceptedCurrentSample(hrvSampleQuality) }
            val hrvSourceMissingSample = hasSourceMissingHrvSample(
                hrvAvailable = hrvAvailable,
                hrvSource = hrvSource,
                hrvRmssdMs = rawHrvRmssdMs,
                hrvAtMs = hrvAtMs
            )
            val heartRateBpm = acceptedHeartRateBpm
                ?: rawHeartRateBpm?.takeIf { acceptedHeartRateBpmOrNull(it) == null }
            val hrvRmssdMs = acceptedHrvRmssdMs
                ?: rawHrvRmssdMs?.takeIf { acceptedHrvRmssdMsOrNull(it) == null || hrvSourceMissingSample }
            val hasAcceptedHeartRate = acceptedHeartRateBpm != null
            val hasAcceptedHrv = acceptedHrvRmssdMs != null
            val hrvWindowEndMs = hrvWindowEndMsDiagnosticOrNull(json.optNonNegativeLongOrNull("hrv_window_end_ms"))
            val hrvRejectedWindowEndMs = hrvWindowEndMsDiagnosticOrNull(
                json.optNonNegativeLongOrNull("hrv_rmssd_rejected_window_end_ms")
            )
            val stressConfidence = json.optDoubleOrNull("stress_confidence")
                ?.takeIf { it in 0.0..1.0 }
                ?: 0.0
            val hasExplicitStressScore = json.has("stress_score") && !json.isNull("stress_score")
            val numericStressScore = json.optIntOrNull("stress_score")?.takeIf { it in 0..100 }
            val stressScore = numericStressScore
                ?: if (!hasExplicitStressScore) {
                    StressDisplayPolicy.stressScoreFromDisplayTextOrNull(json.optCleanString("stress_short_text"))
                        ?: StressDisplayPolicy.stressScoreFromDisplayTextOrNull(json.optCleanString("stress_label"))
                } else {
                    null
                }
            val stressAvailable = json.optBoolean("stress_available", stressScore != null) && stressScore != null
            val latestStressScore = StressDisplayPolicy.validStressScoreOrNull(stressScore)
            val stressLevel = latestStressScore
                ?.let { StressDisplayPolicy.stressLevel(it, stressConfidence) }
                ?: json.optString("stress_level", "unknown")
            val stressShortText = latestStressScore
                ?.let { StressDisplayPolicy.latestStressShortText(it, stressConfidence) }
                ?: if (hasExplicitStressScore && numericStressScore == null) {
                    "STR --"
                } else {
                    json.optString("stress_short_text", "STR --")
                }
            val stressLabel = latestStressScore
                ?.let { StressDisplayPolicy.stressLabel(it, stressConfidence) }
                ?: if (hasExplicitStressScore && numericStressScore == null) {
                    "Stress unknown"
                } else {
                    json.optString("stress_label", "Stress unknown")
                }
            val stressSignalAlignment = stressSignalAlignmentOrNull(json.optCleanString("stress_signal_alignment"))
            val heartRateRejectedReason = json.optCleanString("heart_rate_rejected_reason")
            val heartRateRejectedBpm = rejectedHeartRateBpmDiagnosticOrNull(
                json.optDoubleOrNull("heart_rate_rejected_bpm"),
                heartRateRejectedReason
            )
            val heartRateRejectedAtMs = json.optNonNegativeLongOrNull("heart_rate_rejected_at_ms")
                ?.takeIf { it > 0L }
                ?: 0L
            val heartRateRejectedSampleAtMs = json.optNonNegativeLongOrNull("heart_rate_rejected_sample_at_ms")
                ?.takeIf { it > 0L }
                ?: 0L
            val heartRateRejectedPreviousAtMs = json.optNonNegativeLongOrNull("heart_rate_rejected_previous_at_ms")
                ?.takeIf { it > 0L }
                ?: 0L
            val heartRateRejectedElapsedMs = json.optNonNegativeLongOrNull("heart_rate_rejected_elapsed_ms")
            val stepsDailyAtMs = json.optNonNegativeLongOrNull("steps_daily_at_ms")?.takeIf { it > 0L } ?: 0L
            val caloriesDailyAtMs = json.optNonNegativeLongOrNull("calories_daily_at_ms")?.takeIf { it > 0L } ?: 0L
            val distanceDailyMAtMs = json.optNonNegativeLongOrNull("distance_daily_m_at_ms")?.takeIf { it > 0L } ?: 0L
            val stepsDaily = json.optNonNegativeDoubleOrNull("steps_daily")?.takeIf { stepsDailyAtMs > 0L }
            val caloriesDaily = json.optNonNegativeDoubleOrNull("calories_daily")?.takeIf { caloriesDailyAtMs > 0L }
            val distanceDailyM = json.optNonNegativeDoubleOrNull("distance_daily_m")?.takeIf { distanceDailyMAtMs > 0L }
            val stepsPerMinAtMs = json.optNonNegativeLongOrNull("steps_per_min_at_ms")?.takeIf { it > 0L } ?: 0L
            val stepsPerMin = json.optAcceptedDailyStepsPerMinOrNull("steps_per_min")?.takeIf { stepsPerMinAtMs > 0L }
            val stepsDelta = stepsPerMin?.let { json.optNonNegativeDoubleOrNull("steps_delta") }
            val stepsDeltaWindowMs = stepsDelta?.let {
                json.optNonNegativeLongOrNull("steps_delta_window_ms")?.takeIf { it > 0L }
            }
            val caloriesPerMinAtMs = json.optNonNegativeLongOrNull("calories_per_min_at_ms")
                ?.takeIf { it > 0L }
                ?: 0L
            val caloriesPerMin = json.optAcceptedDailyCaloriesPerMinOrNull("calories_per_min")
                ?.takeIf { caloriesPerMinAtMs > 0L }
            val caloriesDelta = caloriesPerMin?.let { json.optNonNegativeDoubleOrNull("calories_delta") }
            val caloriesDeltaWindowMs = caloriesDelta?.let {
                json.optNonNegativeLongOrNull("calories_delta_window_ms")?.takeIf { it > 0L }
            }
            val distanceMPerMinAtMs = json.optNonNegativeLongOrNull("distance_m_per_min_at_ms")
                ?.takeIf { it > 0L }
                ?: 0L
            val distanceMPerMin = json.optAcceptedDailyDistanceMPerMinOrNull("distance_m_per_min")
                ?.takeIf { distanceMPerMinAtMs > 0L }
            val distanceDeltaM = distanceMPerMin?.let { json.optNonNegativeDoubleOrNull("distance_delta_m") }
            val distanceDeltaWindowMs = distanceDeltaM?.let {
                json.optNonNegativeLongOrNull("distance_delta_window_ms")?.takeIf { it > 0L }
            }
            val movementAtMs = json.optNonNegativeLongOrNull("movement_at_ms")?.takeIf { it > 0L } ?: 0L
            val movementActive = json.optBoolean("movement_active", false) && movementAtMs > 0L
            val activityAtMs = json.optNonNegativeLongOrNull("activity_at_ms")?.takeIf { it > 0L } ?: 0L
            val activityState = json.optCleanString("activity_state")?.takeIf { activityAtMs > 0L }
            val exerciseType = json.optCleanString("exercise_type")?.takeIf { activityAtMs > 0L }
            val dailyMetricRejectedAtMs = json.optNonNegativeLongOrNull("daily_metric_rejected_at_ms")
                ?.takeIf { it > 0L }
                ?: 0L
            val dailyMetricRejectedSampleAtMs = json.optNonNegativeLongOrNull("daily_metric_rejected_sample_at_ms")
                ?.takeIf { it > 0L }
                ?: 0L
            val userActivityRejectedAtMs = json.optNonNegativeLongOrNull("user_activity_rejected_at_ms")
                ?.takeIf { it > 0L }
                ?: 0L
            val userActivityRejectedSampleAtMs = json.optNonNegativeLongOrNull("user_activity_rejected_sample_at_ms")
                ?.takeIf { it > 0L }
                ?: 0L
            val heartRateAvailabilityAtMs = json.optNonNegativeLongOrNull("heart_rate_availability_at_ms")
                ?.takeIf { it > 0L }
                ?: 0L
            val hrvAvailabilityAtMs = json.optNonNegativeLongOrNull("hrv_availability_at_ms")
                ?.takeIf { it > 0L }
                ?: 0L
            val dailyMetricsAvailabilityAtMs = json.optNonNegativeLongOrNull("daily_metrics_availability_at_ms")
                ?.takeIf { it > 0L }
                ?: 0L
            val passiveActivityAvailabilityAtMs = json.optNonNegativeLongOrNull(
                "passive_activity_availability_at_ms"
            )?.takeIf { it > 0L } ?: 0L
            val passiveHeartRateAvailabilityAtMs = json.optNonNegativeLongOrNull(
                "passive_heart_rate_availability_at_ms"
            )?.takeIf { it > 0L } ?: 0L
            val hrvRmssdRejectedAtMs = json.optNonNegativeLongOrNull("hrv_rmssd_rejected_at_ms")
                ?.takeIf { it > 0L }
                ?: 0L
            val hrvRmssdRejectedSampleAtMs = json.optNonNegativeLongOrNull("hrv_rmssd_rejected_sample_at_ms")
                ?.takeIf { it > 0L }
                ?: 0L
            val hrvRmssdRejectedWindowStartMs = hrvWindowStartMsDiagnosticOrNull(
                json.optNonNegativeLongOrNull("hrv_rmssd_rejected_window_start_ms"),
                hrvRejectedWindowEndMs ?: hrvRmssdRejectedSampleAtMs
            ) ?: 0L
            val hrvRmssdRejectedWindowEndMs = hrvRejectedWindowEndMs
                ?: hrvRmssdRejectedSampleAtMs
            val hrvRmssdRejectedReferenceHeartRateAtMs = json.optNonNegativeLongOrNull(
                "hrv_rmssd_rejected_reference_heart_rate_at_ms"
            )?.takeIf { it > 0L } ?: 0L
            val hrvRmssdRejectedPreviousAtMs = json.optNonNegativeLongOrNull("hrv_rmssd_rejected_previous_at_ms")
                ?.takeIf { it > 0L }
                ?: 0L
            val heartRateSamples1m = if (hasAcceptedHeartRate) json.optNonNegativeInt("heart_rate_1m_samples") else 0
            val heartRateSamples5m = if (hasAcceptedHeartRate) json.optNonNegativeInt("heart_rate_5m_samples") else 0
            val heartRateAvg1mBpm = HealthMetricsMath.acceptedRollingHeartRateAvg1mBpmOrNull(
                json.optAcceptedHeartRateBpmOrNull("heart_rate_1m_avg_bpm"),
                heartRateSamples1m
            )
            val heartRateAvg5mBpm = HealthMetricsMath.acceptedRollingHeartRateAvg5mBpmOrNull(
                json.optAcceptedHeartRateBpmOrNull("heart_rate_5m_avg_bpm"),
                heartRateSamples5m
            )
            val heartRateTrendBpmPerMin = HealthMetricsMath.acceptedRollingHeartRateTrendBpmPerMinOrNull(
                json.optDoubleOrNull("heart_rate_trend_bpm_per_min"),
                heartRateSamples5m
            )
            val hrvSamples1m = if (hasAcceptedHrv) json.optNonNegativeInt("hrv_1m_samples") else 0
            val hrvSamples5m = if (hasAcceptedHrv) json.optNonNegativeInt("hrv_5m_samples") else 0
            val hrvAvg1mMs = HealthMetricsMath.acceptedRollingHrvAvg1mMsOrNull(
                json.optAcceptedHrvRmssdMsOrNull("hrv_1m_avg_ms"),
                hrvSamples1m
            )
            val hrvAvg5mMs = HealthMetricsMath.acceptedRollingHrvAvg5mMsOrNull(
                json.optAcceptedHrvRmssdMsOrNull("hrv_5m_avg_ms"),
                hrvSamples5m
            )
            val hrvTrendMsPerMin = HealthMetricsMath.acceptedRollingHrvTrendMsPerMinOrNull(
                json.optDoubleOrNull("hrv_trend_ms_per_min"),
                hrvSamples5m
            )
            return ClawHarkStatus(
                recording = json.optBoolean("recording", false),
                pendingChunks = json.optInt("pending_local_chunks", fallbackChunks),
                recorderEnabled = json.optBoolean("recorder_enabled", true),
                watchIdentity = StatusWatchIdentity(
                                    watchManufacturer = json.optCleanString("watch_manufacturer"),
                                    watchBrand = json.optCleanString("watch_brand"),
                                    watchModel = json.optCleanString("watch_model"),
                                    watchDevice = json.optCleanString("watch_device"),
                                    androidSdkInt = json.optIntOrNull("android_sdk_int")?.takeIf { it > 0 },
                                    appTargetSdkInt = json.optIntOrNull("app_target_sdk_int")?.takeIf { it > 0 }
                                ),
                healthCapabilityTimestamps = StatusHealthCapabilityTimestamps(
                                    healthCapabilitiesAtMs = json.optNonNegativeLongOrNull("health_capabilities_at_ms")
                                        ?.takeIf { it > 0L }
                                        ?: 0L,
                                    androidSensorCapabilitiesAtMs = json.optNonNegativeLongOrNull("android_sensor_capabilities_at_ms")
                                        ?.takeIf { it > 0L }
                                        ?: 0L
                                ),
                healthServicesMeasureDataTypes = json.optStringList("health_services_measure_data_types"),
                healthServicesPassiveDataTypes = json.optStringList("health_services_passive_data_types"),
                extendedHealthFields = StatusExtendedHealthFields(
                                    samsungHealthSensorTrackerTypes = json.optStringList("samsung_health_sensor_tracker_types"),
                                    samsungHealthSensorStartedTrackerTypes =
                                        json.optStringList("samsung_health_sensor_started_tracker_types"),
                                    samsungHealthSensorTrackerStartErrors =
                                        json.optStringList("samsung_health_sensor_tracker_start_errors"),
                                    samsungHealthSensorCorePermissions =
                                        json.optStringList("samsung_health_sensor_core_permissions"),
                                    samsungHealthSensorAdvancedPermissions =
                                        json.optStringList("samsung_health_sensor_advanced_permissions"),
                                    samsungHealthSensorMissingCorePermissions =
                                        json.optStringList("samsung_health_sensor_missing_core_permissions"),
                                    samsungHealthSensorMissingAdvancedPermissions =
                                        json.optStringList("samsung_health_sensor_missing_advanced_permissions"),
                                    samsungHealthSensorSdkAvailable = json.optNullableBoolean("samsung_health_sensor_sdk_available"),
                                    samsungHealthPlatformConnected = json.optNullableBoolean("samsung_health_platform_connected"),
                                    samsungHealthConnectionErrorCode = json.optIntOrNull("samsung_health_connection_error_code"),
                                    samsungHealthConnectionErrorName = json.optCleanString("samsung_health_connection_error_name"),
                                    samsungHealthConnectionResolutionAvailable =
                                        json.optNullableBoolean("samsung_health_connection_resolution_available"),
                                    samsungHeartRateIbiSupported = json.optNullableBoolean("samsung_heart_rate_ibi_supported"),
                                    samsungHeartRateTrackerStarted = json.optNullableBoolean("samsung_heart_rate_tracker_started"),
                                    samsungHeartRateContinuousRuntime = SamsungHeartRateContinuousRuntime.fromJson(json),
                                    samsungPpgContinuousSupported = json.optNullableBoolean("samsung_ppg_continuous_supported"),
                                    samsungEdaContinuousSupported = json.optNullableBoolean("samsung_eda_continuous_supported"),
                                    samsungEdaTrackerStarted = json.optNullableBoolean("samsung_eda_tracker_started"),
                                    samsungMfBiaOnDemandSupported = json.optNullableBoolean("samsung_mf_bia_on_demand_supported"),
                                    edaAvailable = json.optBoolean("eda_available", false),
                                    edaAtMs = json.optNonNegativeLongOrNull("eda_at_ms")?.takeIf { it > 0L } ?: 0L,
                                    edaSkinConductanceUs = json.optNonNegativeDoubleOrNull("eda_skin_conductance_us")
                                        ?.takeIf { (json.optNonNegativeLongOrNull("eda_at_ms") ?: 0L) > 0L },
                                    edaStatus = json.optIntOrNull("eda_status"),
                                    edaSource = json.optCleanString("eda_source"),
                                    edaRawTimestamp = json.optNonNegativeLongOrNull("eda_raw_timestamp"),
                                    edaTimestampMode = json.optCleanString("eda_timestamp_mode"),
                                    edaSampleQuality = json.optCleanString("eda_sample_quality"),
                                    edaAvailabilityAtMs = json.optNonNegativeLongOrNull("eda_availability_at_ms")
                                        ?.takeIf { it > 0L }
                                        ?: 0L,
                                    edaAvailabilitySource = json.optCleanString("eda_availability_source"),
                                    edaAvailabilityReason = json.optCleanString("eda_availability_reason")
                                ),
                uploadFields = StatusUploadFields(
                    uploadsSucceeded = json.optInt("uploads_succeeded", 0),
                    uploadsFailed = json.optInt("uploads_failed", 0),
                    uploadsAttempted = json.optInt("uploads_attempted", 0),
                    micLastUploadCompletedMs = json.optNonNegativeLongOrNull("mic_last_upload_completed_ms")
                        ?.takeIf { it > 0L }
                        ?: 0L,
                    recordingUploadStrategy = json.optCleanString("recording_upload_strategy"),
                    recordingUploadTrickleIntervalMs =
                        json.optNonNegativeLongOrNull("recording_upload_trickle_interval_ms")
                            ?.takeIf { it > 0L }
                            ?: 0L,
                    recordingUploadBatchLimit = json.optIntOrNull("recording_upload_batch_limit")
                        ?.takeIf { it >= 0 },
                    recordingUploadPendingAtDecision =
                        json.optIntOrNull("recording_upload_pending_at_decision")?.takeIf { it >= 0 },
                    recordingUploadExpectedRemainingAfterBatch =
                        json.optIntOrNull("recording_upload_expected_remaining_after_batch")?.takeIf { it >= 0 },
                    recordingUploadBudgetReason = json.optCleanString("recording_upload_budget_reason"),
                    recordingUploadLastBatchLimit =
                        json.optIntOrNull("recording_upload_last_batch_limit")?.takeIf { it >= 0 },
                    recordingUploadLastBatchPendingAtStart =
                        json.optIntOrNull("recording_upload_last_batch_pending_at_start")?.takeIf { it >= 0 },
                    recordingUploadLastBatchAttempted =
                        json.optIntOrNull("recording_upload_last_batch_attempted")?.takeIf { it >= 0 },
                    recordingUploadLastBatchSucceeded =
                        json.optIntOrNull("recording_upload_last_batch_succeeded")?.takeIf { it >= 0 },
                    recordingUploadLastBatchFailed =
                        json.optIntOrNull("recording_upload_last_batch_failed")?.takeIf { it >= 0 },
                    recordingUploadLastBatchRemaining =
                        json.optIntOrNull("recording_upload_last_batch_remaining")?.takeIf { it >= 0 },
                    recordingUploadLastBatchReason = json.optCleanString("recording_upload_last_batch_reason"),
                    driveStatus = json.optString("last_drive_status", "Unknown"),
                    driveLastOperation = json.optCleanString("drive_last_operation"),
                    driveLastStage = json.optCleanString("drive_last_stage"),
                    driveLastSuccess = json.optNullableBoolean("drive_last_success"),
                    driveLastHttpCode = json.optIntOrNull("drive_last_http_code")?.takeIf { it > 0 },
                    driveLastErrorKind = json.optCleanString("drive_last_error_kind"),
                    driveLastDiagnosticAtMs = json.optNonNegativeLongOrNull("drive_last_diagnostic_at_ms")
                                        ?.takeIf { it > 0L }
                                        ?: 0L,
                    driveConsecutiveFailures = json.optNonNegativeInt("drive_consecutive_failures"),
                    driveTokenRefreshCount = json.optNonNegativeInt("drive_token_refresh_count"),
                    driveFolderKnown = json.optNullableBoolean("drive_folder_known"),
                    driveAccountEmail = json.optCleanString("drive_account_email"),
                    driveAccountDisplayName = json.optCleanString("drive_account_display_name"),
                    driveAccountPermissionId = json.optCleanString("drive_account_permission_id"),
                    driveAccountIdentityAtMs = json.optNonNegativeLongOrNull("drive_account_identity_at_ms")
                                        ?.takeIf { it > 0L }
                                        ?: 0L,
                    driveAccountIdentityErrorKind = json.optCleanString("drive_account_identity_error_kind"),
                    driveTransferAttribution = DriveTransferAttributionFields.fromJson(json),
                    lastUnexpected = json.optString("last_unexpected_status", "None")
                ),
                micFields = StatusMicFields(
                    micSilencedBySystem = json.optBoolean("mic_silenced_by_system", false),
                    audioSessionId = json.optInt("audio_session_id", 0),
                    recordingStartedMs = json.optNonNegativeLongOrNull("recording_started_ms")
                                        ?.takeIf { it > 0L }
                                        ?: 0L,
                    totalChunks = json.optNonNegativeInt("total_chunks"),
                    chunksWithVoice = json.optNonNegativeInt("chunks_with_voice"),
                    chunksWithoutVoice = json.optNonNegativeInt("chunks_without_voice"),
                    readErrors = json.optNonNegativeInt("read_errors"),
                    recorderServiceRecording = json.optBoolean("recorder_service_recording", false),
                    audioRecordRecordingState = json.optInt("audio_record_recording_state", 0),
                    audioRecordActive = json.optBoolean("audio_record_active", false),
                    micHardwareActive = json.optBoolean("mic_hardware_active", json.optBoolean("recording", false)),
                    micSessionPresent = json.optBoolean("mic_session_present", false),
                    micSessionActive = json.optBoolean("mic_session_active", false),
                    micSessionObservable = json.optBoolean("mic_session_observable", false),
                    micRearmAttempts = json.optNonNegativeInt("mic_rearm_attempts"),
                    micRearmInFlight = json.optBoolean("mic_rearm_in_flight", false),
                    audioReadRestartInFlight = json.optBoolean("audio_read_restart_in_flight", false)
                ),
                batteryFields = StatusBatteryFields(
                    batteryLevel = json.optIntOrNull("battery_level")?.takeIf { it in 0..100 },
                    batteryCharging = json.optBoolean("battery_charging", false),
                    batteryDrainPercentPerHour = json.optDoubleOrNull("battery_drain_percent_per_hour")
                ),
                healthUploadFields = StatusHealthUploadFields(
                    healthStatus = json.optString("health_status", json.optString("status", "unknown")),
                    healthUploadStatus = json.optString("health_upload_status", "Unknown"),
                    healthUploadRunning = json.optBoolean("health_upload_running", false),
                    healthLastUploadedPath = json.optCleanString("health_last_uploaded_path"),
                    healthLastFailedPath = json.optCleanString("health_last_failed_path"),
                    healthLastUploadCompletedMs = json.optNonNegativeLongOrNull("health_last_upload_completed_ms")
                                        ?.takeIf { it > 0L }
                                        ?: 0L,
                    healthPendingBatches = json.optInt("health_pending_batches", 0),
                    healthPendingBytes = json.optNonNegativeLongOrNull("health_pending_bytes") ?: 0L,
                    healthOldestPendingBatch = json.optCleanString("health_oldest_pending_batch"),
                    healthNewestPendingBatch = json.optCleanString("health_newest_pending_batch")
                ),
                appFields = StatusAppFields(
                    wordsToday = if (json.has("words_today")) json.optInt("words_today") else null,
                    appVersionName = json.optCleanString("app_version_name"),
                    appVersionCode = json.optLongOrNull("app_version_code"),
                    watchfacePackageInstalled = json.optBoolean("watchface_package_installed", false),
                    watchfaceVersionName = json.optCleanString("watchface_version_name"),
                    watchfaceVersionCode = json.optLongOrNull("watchface_version_code"),
                    watchfaceVersionAligned = json.optBoolean("watchface_version_aligned", false)
                ),
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = json.optBoolean("heart_rate_available", false),
                    heartRateMeasureAvailable = json.optBoolean("heart_rate_measure_available", false),
                    passiveHeartRateAvailable = json.optBoolean("passive_heart_rate_available", false),
                    heartRateAvailabilityAtMs = heartRateAvailabilityAtMs,
                    heartRateAvailabilitySource = json.optCleanString("heart_rate_availability_source"),
                    heartRateAvailabilityReason = json.optCleanString("heart_rate_availability_reason"),
                    heartRateBpm = heartRateBpm,
                    heartRateAtMs = if (heartRateBpm != null) heartRateAtMs else 0L,
                    heartRateSource = json.optCleanString("heart_rate_source").takeIf { heartRateBpm != null },
                    heartRateAccuracy = json.optCleanString("heart_rate_accuracy").takeIf { heartRateBpm != null },
                    heartRateBaselineBpm = json.optAcceptedHeartRateBpmOrNull("heart_rate_baseline_bpm"),
                    heartRateBaselineSamples = json.optAcceptedHeartRateBaselineSamples(),
                    heartRateBaselineUpdated = json.optBoolean("heart_rate_baseline_updated", false),
                    heartRateBaselineStatus = json.optCleanString("heart_rate_baseline_status"),
                    heartRateAvg1mBpm = heartRateAvg1mBpm,
                    heartRateAvg5mBpm = heartRateAvg5mBpm,
                    heartRateTrendBpmPerMin = heartRateTrendBpmPerMin,
                    heartRateSamples1m = heartRateSamples1m,
                    heartRateSamples5m = heartRateSamples5m,
                    heartRateSampleQuality = if (hasAcceptedHeartRate) {
                                        acceptedSampleQualityOrNull(heartRateSampleQuality)
                                    } else {
                                        nonAcceptedSampleQualityOrNull(heartRateSampleQuality)
                                    },
                    heartRateRejectedBpm = heartRateRejectedBpm,
                    heartRateRejectedAtMs = heartRateRejectedAtMs,
                    heartRateRejectedSampleAtMs = heartRateRejectedSampleAtMs,
                    heartRateRejectedSource = json.optCleanString("heart_rate_rejected_source"),
                    heartRateRejectedAccuracy = json.optCleanString("heart_rate_rejected_accuracy"),
                    heartRateRejectedReason = heartRateRejectedReason,
                    heartRateRejectedPreviousBpm = json.optAcceptedHeartRateBpmOrNull("heart_rate_rejected_previous_bpm"),
                    heartRateRejectedPreviousAtMs = heartRateRejectedPreviousAtMs,
                    heartRateRejectedElapsedMs = heartRateRejectedElapsedMs
                ),
                hrvFields = StatusHrvFields(
                    hrvRmssdMs = hrvRmssdMs,
                    hrvAtMs = if (hrvRmssdMs != null) hrvAtMs else 0L,
                    hrvSource = hrvSource.takeIf { hrvRmssdMs != null },
                    hrvAvailable = hrvAvailable,
                    hrvAvailabilityAtMs = hrvAvailabilityAtMs,
                    hrvAvailabilitySource = json.optCleanString("hrv_availability_source"),
                    hrvAvailabilityReason = json.optCleanString("hrv_availability_reason"),
                    hrvQuality = if (hasAcceptedHrv) hrvQualityDiagnosticOrNull(json.optDoubleOrNull("hrv_quality")) else null,
                    hrvWindowMs = if (hasAcceptedHrv) {
                                        hrvWindowMsDiagnosticOrNull(json.optDoubleOrNull("hrv_window_ms"))
                                    } else {
                                        null
                                    },
                    hrvWindowStartMs = if (hasAcceptedHrv) {
                                        hrvWindowStartMsDiagnosticOrNull(
                                            json.optNonNegativeLongOrNull("hrv_window_start_ms"),
                                            hrvWindowEndMs ?: hrvAtMs
                                        ) ?: 0L
                                    } else {
                                        0L
                                    },
                    hrvWindowEndMs = if (hasAcceptedHrv) {
                                        hrvWindowEndMs ?: hrvAtMs.takeIf { it > 0L } ?: 0L
                                    } else {
                                        0L
                                    },
                    hrvMeanHeartRateBpm = if (hasAcceptedHrv) {
                                        hrvMeanHeartRateDiagnosticOrNull(json.optDoubleOrNull("hrv_mean_heart_rate_bpm"))
                                    } else {
                                        null
                                    },
                    hrvSdnnMs = if (hasAcceptedHrv) hrvSdnnMsDiagnosticOrNull(json.optDoubleOrNull("hrv_sdnn_ms")) else null,
                    hrvPnn50Pct = if (hasAcceptedHrv) hrvPnn50PctDiagnosticOrNull(json.optDoubleOrNull("hrv_pnn50_pct")) else null,
                    hrvAvg1mMs = hrvAvg1mMs,
                    hrvAvg5mMs = hrvAvg5mMs,
                    hrvTrendMsPerMin = hrvTrendMsPerMin,
                    hrvSamples1m = hrvSamples1m,
                    hrvSamples5m = hrvSamples5m,
                    hrvCleanRrCount = if (hasAcceptedHrv) json.optNonNegativeInt("hrv_clean_rr_count") else 0,
                    hrvRawRrCount = if (hasAcceptedHrv) json.optNonNegativeInt("hrv_raw_rr_count") else 0,
                    hrvRejectedRrCount = if (hasAcceptedHrv) json.optNonNegativeInt("hrv_rejected_rr_count") else 0,
                    hrvLowConfidenceRrCount = if (hasAcceptedHrv) json.optNonNegativeInt("hrv_low_confidence_rr_count") else 0,
                    hrvSampleQuality = if (hasAcceptedHrv) {
                                        acceptedSampleQualityOrNull(hrvSampleQuality)
                                    } else {
                                        nonAcceptedSampleQualityOrNull(hrvSampleQuality)
                                    },
                    hrvRmssdRejectedMs = json.optDoubleOrNull("hrv_rmssd_rejected_ms"),
                    hrvRmssdRejectedAtMs = hrvRmssdRejectedAtMs,
                    hrvRmssdRejectedSampleAtMs = hrvRmssdRejectedSampleAtMs,
                    hrvRmssdRejectedSource = json.optCleanString("hrv_rmssd_rejected_source"),
                    hrvRmssdRejectedReason = json.optCleanString("hrv_rmssd_rejected_reason"),
                    hrvRmssdRejectedQuality = hrvQualityDiagnosticOrNull(json.optDoubleOrNull("hrv_rmssd_rejected_quality")),
                    hrvRmssdRejectedWindowMs = hrvWindowMsDiagnosticOrNull(json.optDoubleOrNull("hrv_rmssd_rejected_window_ms")),
                    hrvRmssdRejectedWindowStartMs = hrvRmssdRejectedWindowStartMs,
                    hrvRmssdRejectedWindowEndMs = hrvRmssdRejectedWindowEndMs,
                    hrvRmssdRejectedMeanHeartRateBpm = hrvMeanHeartRateDiagnosticOrNull(
                                        json.optDoubleOrNull("hrv_rmssd_rejected_mean_heart_rate_bpm")
                                    ),
                    hrvRmssdRejectedReferenceHeartRateBpm = hrvMeanHeartRateDiagnosticOrNull(
                                        json.optDoubleOrNull("hrv_rmssd_rejected_reference_heart_rate_bpm")
                                    ),
                    hrvRmssdRejectedReferenceHeartRateAtMs = hrvRmssdRejectedReferenceHeartRateAtMs,
                    hrvRmssdRejectedReferenceHeartRateSource = json.optCleanString(
                                        "hrv_rmssd_rejected_reference_heart_rate_source"
                                    ),
                    hrvRmssdRejectedPreviousMs = json.optAcceptedHrvRmssdMsOrNull("hrv_rmssd_rejected_previous_ms"),
                    hrvRmssdRejectedPreviousAtMs = hrvRmssdRejectedPreviousAtMs,
                    hrvRmssdRejectedCleanRrCount = json.optNonNegativeInt("hrv_rmssd_rejected_clean_rr_count"),
                    hrvRmssdRejectedRawRrCount = json.optNonNegativeInt("hrv_rmssd_rejected_raw_rr_count"),
                    hrvRmssdRejectedRrCount = json.optNonNegativeInt("hrv_rmssd_rejected_rr_count"),
                    hrvRmssdRejectedLowConfidenceRrCount = json.optNonNegativeInt(
                                        "hrv_rmssd_rejected_low_confidence_rr_count"
                                    ),
                    hrvBaselineRmssdMs = json.optAcceptedHrvRmssdMsOrNull("hrv_baseline_rmssd_ms"),
                    hrvBaselineSamples = json.optAcceptedHrvBaselineSamples(),
                    hrvBaselineUpdated = json.optBoolean("hrv_baseline_updated", false),
                    hrvBaselineStatus = json.optCleanString("hrv_baseline_status")
                ),
                movementFields = StatusMovementFields(
                    dailyMetricsAvailable = json.optBoolean("daily_metrics_available", false),
                    dailyMetricsAvailabilityAtMs = dailyMetricsAvailabilityAtMs,
                    dailyMetricsAvailabilitySource = json.optCleanString("daily_metrics_availability_source"),
                    dailyMetricsAvailabilityReason = json.optCleanString("daily_metrics_availability_reason"),
                    passiveActivityAvailable = json.optBoolean("passive_activity_available", false),
                    passiveActivityAvailabilityAtMs = passiveActivityAvailabilityAtMs,
                    passiveActivityAvailabilitySource = json.optCleanString("passive_activity_availability_source"),
                    passiveActivityAvailabilityReason = json.optCleanString("passive_activity_availability_reason"),
                    stepsDaily = stepsDaily,
                    stepsDailyAtMs = if (stepsDaily != null) stepsDailyAtMs else 0L,
                    caloriesDaily = caloriesDaily,
                    caloriesDailyAtMs = if (caloriesDaily != null) caloriesDailyAtMs else 0L,
                    caloriesMovementRate = CaloriesMovementRate(
                                        delta = caloriesDelta,
                                        deltaWindowMs = caloriesDeltaWindowMs,
                                        perMin = caloriesPerMin,
                                        perMinAtMs = if (caloriesPerMin != null) caloriesPerMinAtMs else 0L
                                    ),
                    distanceDailyM = distanceDailyM,
                    distanceDailyMAtMs = if (distanceDailyM != null) distanceDailyMAtMs else 0L,
                    stepsDelta = stepsDelta,
                    stepsDeltaWindowMs = stepsDeltaWindowMs,
                    movementActive = movementActive,
                    movementAtMs = if (movementActive) movementAtMs else 0L,
                    movementSource = json.optCleanString("movement_source"),
                    stepsPerMin = stepsPerMin,
                    stepsPerMinAtMs = if (stepsPerMin != null) stepsPerMinAtMs else 0L,
                    distanceDeltaM = distanceDeltaM,
                    distanceDeltaWindowMs = distanceDeltaWindowMs,
                    distanceMPerMin = distanceMPerMin,
                    distanceMPerMinAtMs = if (distanceMPerMin != null) distanceMPerMinAtMs else 0L,
                    activityState = activityState,
                    exerciseType = exerciseType,
                    activityAtMs = if (activityState != null || exerciseType != null) activityAtMs else 0L,
                    dailyMetricRejectedMetric = json.optCleanString("daily_metric_rejected_metric"),
                    dailyMetricRejectedValue = json.optDoubleOrNull("daily_metric_rejected_value"),
                    dailyMetricRejectedAtMs = dailyMetricRejectedAtMs,
                    dailyMetricRejectedSampleAtMs = dailyMetricRejectedSampleAtMs,
                    dailyMetricRejectedSource = json.optCleanString("daily_metric_rejected_source"),
                    dailyMetricRejectedReason = json.optCleanString("daily_metric_rejected_reason"),
                    userActivityRejectedState = json.optCleanString("user_activity_rejected_state"),
                    userActivityRejectedExerciseType = json.optCleanString("user_activity_rejected_exercise_type"),
                    userActivityRejectedAtMs = userActivityRejectedAtMs,
                    userActivityRejectedSampleAtMs = userActivityRejectedSampleAtMs,
                    userActivityRejectedSource = json.optCleanString("user_activity_rejected_source"),
                    userActivityRejectedReason = json.optCleanString("user_activity_rejected_reason")
                ),
                stressFields = StatusStressFields(
                    stressScore = stressScore,
                    stressAvailable = stressAvailable,
                    stressLevel = stressLevel,
                    stressConfidence = stressConfidence,
                    stressConfidenceTier = json.optString("stress_confidence_tier", "unavailable"),
                    stressDisplayable = stressAvailable && json.optBoolean("stress_displayable", false),
                    stressDisplayState = json.optString("stress_display_state", "unavailable"),
                    stressStaleAfterMs = json.optNonNegativeLongOrNull("stress_stale_after_ms") ?: 0L,
                    stressRetainedLastKnown = json.optBoolean("stress_retained_last_known", false),
                    stressShortText = stressShortText,
                    stressLabel = stressLabel,
                    stressAtMs = json.optNonNegativeLongOrNull("stress_at_ms")?.takeIf { it > 0L } ?: 0L,
                    stressCalculatedAtMs = json.optNonNegativeLongOrNull("stress_calculated_at_ms")
                                        ?.takeIf { it > 0L }
                                        ?: 0L,
                    stressPrimaryDriver = json.optCleanString("stress_primary_driver")
                                        ?: StressInsightSummary.DRIVER_UNKNOWN,
                    stressInsightTitle = json.optCleanString("stress_insight_title"),
                    stressInsightHeadline = json.optCleanString("stress_insight_headline"),
                    stressInsightMessage = json.optCleanString("stress_insight_message"),
                    stressDrivers = json.optStressEvidenceTokenList("stress_drivers"),
                    stressDisplayBlockers = json.optStressEvidenceTokenList("stress_display_blockers"),
                    stressModelVersion = json.optCleanString("stress_model_version"),
                    stressHeartRateScore = json.optDoubleOrNull("stress_heart_rate_score")
                        ?.takeIf { it in 0.0..100.0 },
                    stressHrvScore = json.optDoubleOrNull("stress_hrv_score")
                        ?.takeIf { it in 0.0..100.0 },
                    stressEdaScore = json.optDoubleOrNull("stress_eda_score")
                        ?.takeIf { it in 0.0..100.0 },
                    stressHeartRateWeight = json.optDoubleOrNull("stress_heart_rate_weight")
                        ?.takeIf { it in 0.0..1.0 },
                    stressHrvWeight = json.optDoubleOrNull("stress_hrv_weight")
                        ?.takeIf { it in 0.0..1.0 },
                    stressEdaWeight = json.optDoubleOrNull("stress_eda_weight")
                        ?.takeIf { it in 0.0..1.0 },
                    stressHeartRateBaselineMaturity = json.optDoubleOrNull("stress_heart_rate_baseline_maturity")
                                        ?.takeIf { it in 0.0..1.0 },
                    stressHrvBaselineMaturity = json.optDoubleOrNull("stress_hrv_baseline_maturity")
                                        ?.takeIf { it in 0.0..1.0 },
                    stressHrvQualityWeight = json.optDoubleOrNull("stress_hrv_quality_weight")
                                        ?.takeIf { it in 0.0..1.0 },
                    stressHrvDiagnosticAdjustment = json.optDoubleOrNull("stress_hrv_diagnostic_adjustment")
                                        ?.takeIf { it in -10.0..10.0 },
                    stressSignalAlignment = stressSignalAlignment,
                    stressSignalConfidenceAdjustment = stressSignalConfidenceAdjustmentOrNull(
                                        json.optDoubleOrNull("stress_signal_confidence_adjustment")
                                    ).takeIf { stressSignalAlignment != null },
                    stressSignalSkewMs = stressSignalSkewMsOrNull(
                                        json.optNonNegativeLongOrNull("stress_signal_skew_ms")
                                    ).takeIf { stressSignalAlignment != null },
                    stressScoreBlendedWithPrior = json.optBoolean("stress_score_blended_with_prior", false),
                    stressPriorScore = json.optIntOrNull("stress_prior_score")
                        ?.let(StressDisplayPolicy::validStressScoreOrNull),
                    stressPriorWeight = json.optDoubleOrNull("stress_prior_weight")
                        ?.takeIf { it in 0.0..1.0 },
                    stressPriorAgeMs = json.optNonNegativeLongOrNull("stress_prior_age_ms") ?: 0L,
                    stressPriorAgeMin = json.optIntOrNull("stress_prior_age_min")
                        ?.takeIf { it >= 0 },
                    stressPriorSource = json.optCleanString("stress_prior_source"),
                    stressPriorOriginalConfidence = json.optDoubleOrNull("stress_prior_original_confidence")
                        ?.takeIf { it in 0.0..1.0 },
                    stressPriorRequiresFreshPhysiology = json.optBoolean(
                        "stress_prior_requires_fresh_physiology",
                        false
                    ),
                    stressPriorContributesToPhysiology = json.optBoolean(
                        "stress_prior_contributes_to_physiology",
                        false
                    ),
                    stressHrOnlyFallback = json.optBoolean("stress_hr_only_fallback", false),
                    stressHrvOnlyFallback = json.optBoolean("stress_hrv_only_fallback", false)
                ),
                healthCapabilityFields = StatusHealthCapabilityFields(
                    heartRateMeasureSupported = json.optNullableBoolean("heart_rate_measure_supported"),
                    heartRatePassiveSupported = json.optNullableBoolean("heart_rate_passive_supported"),
                    dailyStepsSupported = json.optNullableBoolean("daily_steps_supported"),
                    dailyCaloriesSupported = json.optNullableBoolean("daily_calories_supported"),
                    dailyDistanceSupported = json.optNullableBoolean("daily_distance_supported"),
                    rawHeartBeatSensorAvailable = json.optNullableBoolean("raw_heart_beat_sensor_available"),
                    rawHeartBeatSensorName = json.optCleanString("raw_heart_beat_sensor_name")
                                        .takeIf { json.optNullableBoolean("raw_heart_beat_sensor_available") == true },
                    rawHeartRateSensorAvailable = json.optNullableBoolean("raw_heart_rate_sensor_available"),
                    rawHeartRateSensorName = json.optCleanString("raw_heart_rate_sensor_name")
                                        .takeIf { json.optNullableBoolean("raw_heart_rate_sensor_available") == true },
                    passiveHeartRateAvailabilityAtMs = passiveHeartRateAvailabilityAtMs,
                    passiveHeartRateAvailabilitySource = json.optCleanString("passive_heart_rate_availability_source"),
                    passiveHeartRateAvailabilityReason = json.optCleanString("passive_heart_rate_availability_reason")
                ),
                capturePauseReason = json.optCleanString("capture_pause_reason"),
                timestampMs = json.optNonNegativeLongOrNull("timestamp_ms") ?: 0L
            )
        }

        fun compactNumber(value: Int): String = when {
            value >= 1_000_000 -> String.format(Locale.US, "%.1fm", value / 1_000_000.0)
            value >= 1_000 -> String.format(Locale.US, "%.1fk", value / 1_000.0)
            else -> value.toString()
        }

        private fun JSONObject.optDoubleOrNull(key: String): Double? {
            if (!has(key) || isNull(key)) return null
            return optDouble(key, Double.NaN).takeIf { it.isFinite() }
        }

        private fun JSONObject.optIntOrNull(key: String): Int? {
            if (!has(key) || isNull(key)) return null
            val value = optDouble(key, Double.NaN).takeIf { it.isFinite() } ?: return null
            val intValue = value.toInt()
            return intValue.takeIf { value == it.toDouble() }
        }

        private fun JSONObject.optLongOrNull(key: String): Long? {
            return optNonNegativeLongOrNull(key)
        }

        private fun JSONObject.optBaselineSamples(key: String, baselineKey: String): Int {
            if (has(key) && !isNull(key)) return optInt(key, 0)
            return if (optDoubleOrNull(baselineKey) != null) 1 else 0
        }

        private fun JSONObject.optCleanString(key: String): String? {
            return optString(key, "").trim().ifEmpty { null }
        }

        private fun JSONObject.optStringList(key: String): List<String> {
            val array = optJSONArray(key) ?: return emptyList()
            return buildList {
                for (i in 0 until array.length()) {
                    val item = array.optString(i, "").trim()
                    if (item.isNotEmpty()) add(item)
                }
            }
        }

        private fun JSONObject.optStressEvidenceTokenList(key: String): List<String> {
            val array = optJSONArray(key) ?: return emptyList()
            return buildList {
                for (i in 0 until array.length()) {
                    stressEvidenceTokenOrNull(array.optString(i, ""))?.let(::add)
                }
            }.distinct()
        }

        private fun JSONObject.optNullableBoolean(key: String): Boolean? {
            return if (has(key) && !isNull(key)) optBoolean(key) else null
        }
    }
}

data class ClawHarkPresentation(
    val mode: String,
    val title: String,
    val shortText: String,
    val detailText: String,
    val rangeValue: Float,
    val warning: Boolean,
    val evidence: List<String> = emptyList(),
    val auditEvidence: List<String> = evidence
)
