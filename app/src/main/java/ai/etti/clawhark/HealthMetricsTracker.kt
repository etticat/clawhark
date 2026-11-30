package ai.etti.clawhark

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.health.services.client.HealthServices
import androidx.health.services.client.MeasureCallback
import androidx.health.services.client.PassiveListenerCallback
import androidx.health.services.client.data.Availability
import androidx.health.services.client.data.DataPointAccuracy
import androidx.health.services.client.data.DataPointContainer
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.DataTypeAvailability
import androidx.health.services.client.data.DeltaDataType
import androidx.health.services.client.data.HeartRateAccuracy
import androidx.health.services.client.data.PassiveListenerConfig
import androidx.health.services.client.data.UserActivityState
import androidx.health.services.client.data.UserActivityInfo
import com.google.common.util.concurrent.FutureCallback
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.MoreExecutors
import org.json.JSONObject
import java.util.Locale
import kotlin.math.sqrt

private const val HEALTH_SERVICES_MEASURE_HEART_RATE_SOURCE = "health_services_measure"
private const val HEALTH_SERVICES_PASSIVE_HEART_RATE_SOURCE = "health_services_passive"
private const val RAW_HEART_BEAT_HEART_RATE_SOURCE = "sensor_type_heart_beat"
private const val RAW_HEART_RATE_HEART_RATE_SOURCE = "sensor_type_heart_rate"
private val RAW_FALLBACK_HEART_RATE_SOURCES = setOf(
    RAW_HEART_BEAT_HEART_RATE_SOURCE,
    RAW_HEART_RATE_HEART_RATE_SOURCE
)

internal data class PassiveHealthMonitoringConfig(
    val heartRate: Boolean,
    val dailyMetrics: Boolean,
    val userActivity: Boolean
) {
    val hasRequests: Boolean
        get() = heartRate || dailyMetrics || userActivity
}

internal fun passiveHealthMonitoringConfig(
    permissionPlan: HealthPermissionPlan,
    samsungContinuousHeartRateOwnsPrimary: Boolean = false,
    keepPassiveMovementEnabled: Boolean = true,
    nonMicSensorTrackingEnabled: Boolean = true,
    sleepPauseEnabled: Boolean = false
): PassiveHealthMonitoringConfig {
    return PassiveHealthMonitoringConfig(
        heartRate = nonMicSensorTrackingEnabled &&
            permissionPlan.canTrackPassiveHeartRate &&
            RecorderBatteryLifePolicy.PASSIVE_HEART_RATE_ENABLED &&
            !samsungContinuousHeartRateOwnsPrimary,
        dailyMetrics = nonMicSensorTrackingEnabled &&
            permissionPlan.canTrackPassiveActivity &&
            RecorderBatteryLifePolicy.PASSIVE_DAILY_METRICS_ENABLED &&
            keepPassiveMovementEnabled,
        userActivity = permissionPlan.canTrackPassiveActivity &&
            (sleepPauseEnabled || (nonMicSensorTrackingEnabled &&
                RecorderBatteryLifePolicy.PASSIVE_USER_ACTIVITY_ENABLED && keepPassiveMovementEnabled))
    )
}

private fun defaultAdaptiveBatteryPlan(): AdaptiveBatteryPlan {
    return AdaptiveBatteryGovernor.plan(
        ClawHarkStatus(
            recording = false,
            pendingChunks = 0
        )
    )
}

private fun hasFreshPrimaryHeartRate(latest: HealthMetricsLatest, nowMs: Long): Boolean {
    val acceptedLatestBpm = freshAcceptedHeartRateBpmOrNull(
        heartRateAvailable = latest.heartRateAvailable,
        heartRateBpm = latest.heartRateBpm,
        heartRateAtMs = latest.heartRateAtMs,
        nowMs = nowMs,
        heartRateSource = latest.heartRateSource,
        heartRateSampleQuality = latest.heartRateSampleQuality
    )
    return acceptedLatestBpm != null &&
        latest.heartRateSource !in RAW_FALLBACK_HEART_RATE_SOURCES
}

internal fun wallTimeMsFromBootDuration(durationFromBootMs: Long, nowMs: Long, elapsedRealtimeMs: Long): Long {
    return (nowMs - elapsedRealtimeMs) + durationFromBootMs
}

internal fun shouldAppendAccelerometerMotionSample(atMs: Long, nowMs: Long): Boolean {
    return HealthMetricsMath.sampleTimestampRejectionReason(atMs, nowMs) == null
}

internal fun shouldAppendHeartbeatDerivedHeartRate(
    latest: HealthMetricsLatest,
    candidateBpm: Double,
    candidateAtMs: Long,
    nowMs: Long
): Boolean {
    if (acceptedHeartRateBpmOrNull(candidateBpm) == null) return false
    if (HealthMetricsMath.sampleTimestampRejectionReason(candidateAtMs, nowMs) != null) return false

    val acceptedLatestBpm = acceptedHeartRateBpmOrNull(latest.heartRateBpm)
        ?.takeIf { sampleQualityAllowsAcceptedCurrentSample(latest.heartRateSampleQuality) }
    if (acceptedLatestBpm != null && latest.heartRateAtMs >= candidateAtMs) return false

    if (hasFreshPrimaryHeartRate(latest, nowMs)) return false
    return true
}

internal fun shouldAppendRawHeartRateSensorSample(
    latest: HealthMetricsLatest,
    candidateAtMs: Long,
    nowMs: Long
): Boolean {
    val acceptedLatestBpm = acceptedHeartRateBpmOrNull(latest.heartRateBpm)
        ?.takeIf { sampleQualityAllowsAcceptedCurrentSample(latest.heartRateSampleQuality) }
    if (acceptedLatestBpm != null && latest.heartRateAtMs >= candidateAtMs) return false

    if (hasFreshPrimaryHeartRate(latest, nowMs)) return false
    return true
}

internal enum class HeartRateIngestOutcome {
    Accepted,
    Rejected,
    Deferred,
    Deduplicated
}

internal fun fallbackHeartRateIngestOutcome(
    latest: HealthMetricsLatest,
    bpm: Double,
    candidateAtMs: Long,
    nowMs: Long,
    lastForwardedAtMs: Long,
    lastForwardedBpm: Double?
): HeartRateIngestOutcome {
    if (acceptedHeartRateBpmOrNull(bpm) == null) return HeartRateIngestOutcome.Rejected
    if (HealthMetricsMath.sampleTimestampRejectionReason(candidateAtMs, nowMs) != null) {
        return HeartRateIngestOutcome.Rejected
    }
    if (hasFreshPrimaryHeartRate(latest, nowMs)) return HeartRateIngestOutcome.Deferred
    if (latest.heartRateAtMs >= candidateAtMs && latest.heartRateAtMs > 0L) {
        return HeartRateIngestOutcome.Deduplicated
    }
    if (lastForwardedAtMs > 0L && candidateAtMs >= lastForwardedAtMs &&
        candidateAtMs - lastForwardedAtMs < RecorderBatteryLifePolicy.HEART_RATE_MIN_UPDATE_INTERVAL_MS &&
        lastForwardedBpm != null && kotlin.math.abs(bpm - lastForwardedBpm) <
        RecorderBatteryLifePolicy.HEART_RATE_MIN_DELTA_BPM
    ) {
        return HeartRateIngestOutcome.Deduplicated
    }
    return HeartRateIngestOutcome.Accepted
}

internal fun heartbeatConfidenceOrUncertain(values: FloatArray): Double {
    val confidence = values.firstOrNull()?.toDouble() ?: return 0.0
    return confidence.takeIf { it.isFinite() && it in 0.0..1.0 } ?: 0.0
}

internal fun rawHeartRateBpmOrNaN(values: FloatArray): Double {
    return values.firstOrNull()?.toDouble() ?: Double.NaN
}

internal fun rawHeartRateAccuracyLabel(accuracy: Int): String? {
    return when (accuracy) {
        SensorManager.SENSOR_STATUS_NO_CONTACT -> "NO_CONTACT"
        SensorManager.SENSOR_STATUS_UNRELIABLE -> "UNRELIABLE"
        SensorManager.SENSOR_STATUS_ACCURACY_LOW -> "ACCURACY_LOW"
        SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM -> "ACCURACY_MEDIUM"
        SensorManager.SENSOR_STATUS_ACCURACY_HIGH -> "ACCURACY_HIGH"
        else -> accuracy.takeIf { it != 0 }?.let { "SENSOR_STATUS_$it" }
    }
}

internal data class AccelerometerSampleG(
    val xG: Double,
    val yG: Double,
    val zG: Double
) {
    val magnitudeG: Double
        get() = sqrt(xG * xG + yG * yG + zG * zG)
}

internal fun accelerometerSampleG(values: FloatArray): AccelerometerSampleG? {
    if (values.size < 3) return null
    val xG = values[0].toDouble() / SensorManager.GRAVITY_EARTH
    val yG = values[1].toDouble() / SensorManager.GRAVITY_EARTH
    val zG = values[2].toDouble() / SensorManager.GRAVITY_EARTH
    if (!xG.isFinite() || !yG.isFinite() || !zG.isFinite()) return null
    return AccelerometerSampleG(xG = xG, yG = yG, zG = zG)
}

internal fun accelerometerMagnitudeG(values: FloatArray): Double {
    return accelerometerSampleG(values)?.magnitudeG ?: Double.NaN
}

internal fun accelerometerMovementActiveReason(sampleCount: Int, stdMagnitudeG: Double, maxDeltaG: Double): String {
    if (sampleCount < RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_MIN_SAMPLES) return "insufficient_samples"
    val stdActive = stdMagnitudeG >= RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_ACTIVE_STD_G
    val deltaActive = maxDeltaG >= RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_ACTIVE_MAX_DELTA_G
    return when {
        stdActive && deltaActive -> "std_and_delta"
        stdActive -> "std_magnitude_g"
        deltaActive -> "max_delta_g"
        else -> "below_threshold"
    }
}

internal fun accelerometerMovementActive(sampleCount: Int, stdMagnitudeG: Double, maxDeltaG: Double): Boolean {
    return accelerometerMovementActiveReason(sampleCount, stdMagnitudeG, maxDeltaG).let {
        it != "insufficient_samples" && it != "below_threshold"
    }
}

internal fun heartbeatHrvEventTimestampRejectionReason(
    sensorTimestampNs: Long,
    atMs: Long,
    nowMs: Long
): String? {
    if (sensorTimestampNs <= 0L) return "missing_timestamp"
    return HealthMetricsMath.sampleTimestampRejectionReason(atMs, nowMs)
}

internal fun heartbeatHrvRejectedEventAtMs(sensorTimestampNs: Long, atMs: Long): Long {
    return if (sensorTimestampNs <= 0L) 0L else atMs
}

class HealthMetricsTracker(
    private val context: Context,
    private val store: HealthMetricsStore,
    private val onSleepStateChanged: (Boolean, Long?) -> Unit = { _, _ -> }
) {
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val heartbeatHrvAccumulator = HeartbeatHrvAccumulator()
    private val samsungHealthSensorTracker = SamsungHealthSensorTracker(context, store)

    internal fun samsungHealthRecoverySnapshot(): SamsungHealthRecoverySnapshot =
        samsungHealthSensorTracker.recoverySnapshot()
    private var running = false
    @Volatile private var measureHeartRateRequested = false
    @Volatile private var heartbeatHrvRequested = false
    @Volatile private var heartbeatHrvBeatObserved = false
    @Volatile private var rawHeartRateRequested = false
    @Volatile private var accelerometerMovementRequested = false
    @Volatile private var samsungRawSensorProbeRunning = false
    @Volatile private var samsungRawSensorProbeLastStartedElapsedMs = 0L
    @Volatile private var samsungRawSensorProbeLastCapabilitySignature: String? = null
    @Volatile private var passiveActivityRequested = false
    @Volatile private var passiveDailyMetricsRequested = false
    @Volatile private var passiveHeartRateRequested = false
    @Volatile private var runtimeAdaptiveBatteryPlan = defaultAdaptiveBatteryPlan()
    @Volatile private var chargingSensorSuppressionActive = false
    @Volatile private var lastChargingSensorSuppressionAvailabilityAtMs = 0L
    private var fallbackHrWindowStartedAtMs = 0L
    private var fallbackHrCallbacks = 0L
    private var fallbackHrAccepted = 0L
    private var fallbackHrRejected = 0L
    private var fallbackHrDeferred = 0L
    private var fallbackHrDeduplicated = 0L
    private var fallbackHrLastForwardedAtMs = 0L
    private var fallbackHrLastForwardedBpm: Double? = null
    private var fallbackHrSourceAnnounced = false
    private val samsungRawSensorProbeListeners = mutableMapOf<Sensor, SensorEventListener>()
    private var accelerometerSummaryStartAtMs = 0L
    private var accelerometerSummarySamples = 0
    private var accelerometerSummarySumG = 0.0
    private var accelerometerSummarySumSquaresG = 0.0
    private var accelerometerSummaryMaxDeltaG = 0.0
    private var accelerometerSummaryMinMagnitudeG = Double.POSITIVE_INFINITY
    private var accelerometerSummaryMaxMagnitudeG = Double.NEGATIVE_INFINITY
    private var accelerometerSummarySumXG = 0.0
    private var accelerometerSummarySumYG = 0.0
    private var accelerometerSummarySumZG = 0.0
    private var accelerometerSummarySumSquaresXG = 0.0
    private var accelerometerSummarySumSquaresYG = 0.0
    private var accelerometerSummarySumSquaresZG = 0.0
    private var accelerometerSummaryLastMagnitudeG: Double? = null

    private val accelerometerMovementListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val sampleG = accelerometerSampleG(event.values) ?: return
            appendAccelerometerMovementSample(
                sampleG = sampleG,
                atMs = wallTimeMsFromBootDuration(event.timestamp / 1_000_000L)
            )
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private val measureCallback = object : MeasureCallback {
        override fun onRegistered() {
            AppLog.i(TAG, "Health Services heart-rate callback registered")
            measureHeartRateRequested = true
            store.appendAvailability("heart_rate", true, HEALTH_SOURCE_MEASURE)
        }

        override fun onRegistrationFailed(throwable: Throwable) {
            AppLog.e(TAG, "Health Services heart-rate registration failed", throwable)
            measureHeartRateRequested = false
            store.appendAvailability("heart_rate", false, HEALTH_SOURCE_MEASURE, throwable.message)
        }

        override fun onAvailabilityChanged(dataType: DeltaDataType<*, *>, availability: Availability) {
            AppLog.i(TAG, "Health Services availability $dataType=$availability")
            if (dataType == DataType.HEART_RATE_BPM) {
                when (availability) {
                    DataTypeAvailability.AVAILABLE -> {
                        store.appendAvailability("heart_rate", true, HEALTH_SOURCE_MEASURE, availability.toString())
                    }
                    DataTypeAvailability.UNAVAILABLE,
                    DataTypeAvailability.UNAVAILABLE_DEVICE_OFF_BODY -> {
                        store.appendAvailability("heart_rate", false, HEALTH_SOURCE_MEASURE, availability.toString())
                    }
                }
            }
        }

        override fun onDataReceived(data: DataPointContainer) {
            appendHealthData(data, HEALTH_SOURCE_MEASURE)
        }
    }

    private fun appendHealthData(data: DataPointContainer, source: String) {
        data.getData(DataType.HEART_RATE_BPM)
            .sortedBy { it.timeDurationFromBoot.toMillis() }
            .forEach { sample ->
                val bpm = sample.value
                val sampleAtMs = wallTimeMsFromBootDuration(sample.timeDurationFromBoot.toMillis())
                store.appendHeartRate(
                    bpm = bpm,
                    source = source,
                    accuracy = heartRateAccuracyLabel(sample.accuracy),
                    atMs = sampleAtMs
                )
                if (!bpm.isFinite()) {
                    AppLog.w(TAG, "Rejected non-finite Health Services HR sample from $source")
                }
            }
        data.getData(DataType.STEPS_DAILY)
            .sortedBy { it.endDurationFromBoot.toMillis() }
            .forEach { sample ->
                store.appendDailyMetric(
                    "steps_daily",
                    sample.value,
                    source,
                    atMs = wallTimeMsFromBootDuration(sample.endDurationFromBoot.toMillis())
                )
            }
        data.getData(DataType.CALORIES_DAILY)
            .sortedBy { it.endDurationFromBoot.toMillis() }
            .forEach { sample ->
                store.appendDailyMetric(
                    "calories_daily",
                    sample.value,
                    source,
                    atMs = wallTimeMsFromBootDuration(sample.endDurationFromBoot.toMillis())
                )
            }
        data.getData(DataType.DISTANCE_DAILY)
            .sortedBy { it.endDurationFromBoot.toMillis() }
            .forEach { sample ->
                store.appendDailyMetric(
                    "distance_daily_m",
                    sample.value,
                    source,
                    atMs = wallTimeMsFromBootDuration(sample.endDurationFromBoot.toMillis())
                )
            }
    }

    private val passiveCallback = object : PassiveListenerCallback {
        override fun onRegistered() {
            AppLog.i(TAG, "Passive health listener registered")
            if (passiveHeartRateRequested) {
                store.appendAvailability("passive_heart_rate", true, HEALTH_SOURCE_PASSIVE)
            }
            if (passiveDailyMetricsRequested) {
                store.appendAvailability("daily_metrics", true, HEALTH_SOURCE_PASSIVE)
            }
            if (passiveActivityRequested) {
                store.appendAvailability("passive_activity", true, HEALTH_SOURCE_PASSIVE)
            }
        }

        override fun onRegistrationFailed(throwable: Throwable) {
            AppLog.e(TAG, "Passive health listener registration failed", throwable)
            onSleepStateChanged(false, null)
            if (passiveHeartRateRequested) {
                store.appendAvailability("passive_heart_rate", false, HEALTH_SOURCE_PASSIVE, throwable.message)
            }
            if (passiveDailyMetricsRequested) {
                store.appendAvailability("daily_metrics", false, HEALTH_SOURCE_PASSIVE, throwable.message)
            }
            if (passiveActivityRequested) {
                store.appendAvailability("passive_activity", false, HEALTH_SOURCE_PASSIVE, throwable.message)
            }
            passiveHeartRateRequested = false
            passiveDailyMetricsRequested = false
            passiveActivityRequested = false
        }

        override fun onNewDataPointsReceived(dataPoints: DataPointContainer) {
            appendHealthData(dataPoints, HEALTH_SOURCE_PASSIVE)
        }

        override fun onUserActivityInfoReceived(info: UserActivityInfo) {
            if (!passiveActivityRequested) return
            val atMs = info.stateChangeTime.toEpochMilli()
            onSleepStateChanged(info.userActivityState == UserActivityState.USER_ACTIVITY_ASLEEP, atMs)
            if (!runtimeAdaptiveBatteryPlan.keepPassiveMovementEnabled) return
            val state = info.userActivityState.name
            val exerciseType = info.exerciseInfo?.exerciseType?.name
            store.appendActivity(
                state = state,
                exerciseType = exerciseType,
                source = HEALTH_SOURCE_PASSIVE,
                atMs = atMs
            )
            AppLog.i(TAG, "Health activity state=$state exercise=${exerciseType ?: "none"}")
        }

        override fun onPermissionLost() {
            AppLog.e(TAG, "Passive Health Services permission lost; refreshing health permission plan")
            onSleepStateChanged(false, null)
            passiveHeartRateRequested = false
            passiveDailyMetricsRequested = false
            passiveActivityRequested = false
            refreshPermissions()
        }
    }

    private val heartbeatListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val sensorConfidence = heartbeatConfidenceOrUncertain(event.values)
            val hrvAtMs = wallTimeMsFromBootDuration(event.timestamp / 1_000_000L)
            val timestampRejectionReason = heartbeatHrvEventTimestampRejectionReason(
                sensorTimestampNs = event.timestamp,
                atMs = hrvAtMs,
                nowMs = System.currentTimeMillis()
            )
            if (timestampRejectionReason != null) {
                heartbeatHrvAccumulator.reset()
                store.appendRejectedHrvWindow(
                    source = HEALTH_SOURCE_RAW_HEART_BEAT,
                    atMs = heartbeatHrvRejectedEventAtMs(event.timestamp, hrvAtMs),
                    cleanRrCount = 0,
                    rawRrCount = 0,
                    rejectedRrCount = 0,
                    lowConfidenceRrCount = 0,
                    windowMs = null,
                    windowStartMs = null,
                    windowEndMs = null,
                    meanHeartRateBpm = null,
                    quality = null,
                    reason = timestampRejectionReason,
                    markHrvAvailable = false
                )
                AppLog.d(TAG, "Rejected heartbeat HRV event reason=$timestampRejectionReason")
                return
            }
            markHeartbeatHrvBeatObserved()
            when (val result = heartbeatHrvAccumulator.onHeartbeat(event.timestamp, sensorConfidence, hrvAtMs)) {
                null -> return
                is HeartbeatHrvResult.Rejected -> {
                    val windowQuality = result.windowQuality
                    store.appendRejectedHrvWindow(
                        source = HEALTH_SOURCE_RAW_HEART_BEAT,
                        atMs = result.atMs,
                        cleanRrCount = windowQuality.cleanRrCount,
                        rawRrCount = windowQuality.rawRrCount,
                        rejectedRrCount = windowQuality.rejectedRrCount,
                        lowConfidenceRrCount = windowQuality.lowConfidenceRrCount,
                        windowMs = windowQuality.windowMs,
                        windowStartMs = windowQuality.windowStartMs,
                        windowEndMs = windowQuality.windowEndMs,
                        meanHeartRateBpm = windowQuality.meanHeartRateBpm,
                        quality = windowQuality.quality,
                        reason = result.reason
                    )
                    AppLog.d(
                        TAG,
                        "Rejected HRV window reason=${result.reason} " +
                            "q=${String.format(Locale.US, "%.2f", windowQuality.quality)} " +
                            "clean=${windowQuality.cleanRrCount}/${windowQuality.rawRrCount}"
                    )
                }
                is HeartbeatHrvResult.Accepted -> {
                    val estimate = result.estimate
                    appendHeartbeatDerivedHeartRateIfUseful(estimate, result.atMs)
                    store.appendHrvRmssd(
                        rmssdMs = estimate.rmssdMs,
                        rrCount = estimate.cleanRrCount,
                        source = HEALTH_SOURCE_RAW_HEART_BEAT,
                        atMs = result.atMs,
                        rawRrCount = estimate.rawRrCount,
                        rejectedRrCount = estimate.rejectedRrCount,
                        lowConfidenceRrCount = estimate.lowConfidenceRrCount,
                        windowMs = estimate.windowMs,
                        windowStartMs = estimate.windowStartMs,
                        windowEndMs = estimate.windowEndMs,
                        meanHeartRateBpm = estimate.meanHeartRateBpm,
                        sdnnMs = estimate.sdnnMs,
                        pnn50Pct = estimate.pnn50Pct,
                        quality = estimate.quality
                    )
                    AppLog.d(
                        TAG,
                        "Health sample HRV RMSSD=${String.format(Locale.US, "%.0f", estimate.rmssdMs)} ms " +
                            "q=${String.format(Locale.US, "%.2f", estimate.quality)} " +
                            "clean=${estimate.cleanRrCount}/${estimate.rawRrCount}"
                    )
                }
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private val rawHeartRateListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            appendRawHeartRateSensorSampleIfUseful(
                bpm = rawHeartRateBpmOrNaN(event.values),
                atMs = wallTimeMsFromBootDuration(event.timestamp / 1_000_000L),
                accuracy = rawHeartRateAccuracyLabel(event.accuracy)
            )
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private fun appendHeartbeatDerivedHeartRateIfUseful(estimate: HrvRmssdEstimate, atMs: Long) {
        if (!shouldAppendHeartbeatDerivedHeartRate(
                latest = store.latest(),
                candidateBpm = estimate.meanHeartRateBpm,
                candidateAtMs = atMs,
                nowMs = System.currentTimeMillis()
            )
        ) return

        store.appendHeartRate(
            bpm = estimate.meanHeartRateBpm,
            source = HEALTH_SOURCE_RAW_HEART_BEAT,
            atMs = atMs
        )
        AppLog.d(
            TAG,
            "Accepted fallback HR=${String.format(Locale.US, "%.0f", estimate.meanHeartRateBpm)} bpm from TYPE_HEART_BEAT RR window"
        )
    }

    private fun appendRawHeartRateSensorSampleIfUseful(bpm: Double, atMs: Long, accuracy: String?) {
        val nowMs = System.currentTimeMillis()
        val outcome = fallbackHeartRateIngestOutcome(
            latest = store.latest(),
            bpm = bpm,
            candidateAtMs = atMs,
            nowMs = nowMs,
            lastForwardedAtMs = fallbackHrLastForwardedAtMs,
            lastForwardedBpm = fallbackHrLastForwardedBpm
        )
        fallbackHrCallbacks++
        when (outcome) {
            HeartRateIngestOutcome.Accepted -> {
                fallbackHrAccepted++
                fallbackHrLastForwardedAtMs = atMs
                fallbackHrLastForwardedBpm = bpm
                store.appendHeartRate(
                    bpm = bpm,
                    source = HEALTH_SOURCE_RAW_HEART_RATE,
                    accuracy = accuracy,
                    atMs = atMs
                )
                if (!fallbackHrSourceAnnounced) {
                    fallbackHrSourceAnnounced = true
                    AppLog.i(TAG, "Fallback TYPE_HEART_RATE source became active because primary HR is stale")
                }
            }
            HeartRateIngestOutcome.Rejected -> fallbackHrRejected++
            HeartRateIngestOutcome.Deferred -> {
                fallbackHrDeferred++
                if (fallbackHrSourceAnnounced) {
                    fallbackHrSourceAnnounced = false
                    AppLog.i(TAG, "Fallback TYPE_HEART_RATE source deferred because primary HR recovered")
                }
            }
            HeartRateIngestOutcome.Deduplicated -> fallbackHrDeduplicated++
        }
        maybeLogFallbackHeartRateAggregate(nowMs)
    }

    private fun maybeLogFallbackHeartRateAggregate(nowMs: Long, force: Boolean = false) {
        if (fallbackHrWindowStartedAtMs <= 0L) fallbackHrWindowStartedAtMs = nowMs
        if (!force && nowMs - fallbackHrWindowStartedAtMs < FALLBACK_HR_DIAGNOSTIC_INTERVAL_MS) return
        AppLog.i(
            TAG,
            "Fallback HR aggregate callbacks=$fallbackHrCallbacks accepted=$fallbackHrAccepted " +
                "rejected=$fallbackHrRejected deferred=$fallbackHrDeferred " +
                "deduplicated=$fallbackHrDeduplicated latest_bpm=" +
                (fallbackHrLastForwardedBpm?.let { String.format(Locale.US, "%.0f", it) } ?: "none")
        )
        fallbackHrWindowStartedAtMs = nowMs
        fallbackHrCallbacks = 0L
        fallbackHrAccepted = 0L
        fallbackHrRejected = 0L
        fallbackHrDeferred = 0L
        fallbackHrDeduplicated = 0L
    }

    fun start(adaptivePlan: AdaptiveBatteryPlan = runtimeAdaptiveBatteryPlan) {
        runtimeAdaptiveBatteryPlan = adaptivePlan
        if (running) {
            refreshAdaptiveBatteryPlan(adaptivePlan)
            return
        }
        running = true
        if (applyChargingSensorSuppressionIfNeeded()) return
        clearChargingSensorSuppressionStateIfNeeded()

        val permissionPlan = healthPermissionPlan()
        appendSensorCapabilities()
        appendHealthServicesCapabilities()

        val shouldProbeSamsung = samsungHealthSensorTracker.shouldProbeForDiagnostics()
        val canTrackSamsungVitals = samsungHealthSensorTracker.canTrackVitals() &&
            RecorderBatteryLifePolicy.CONTINUOUS_SAMSUNG_HEALTH_SENSOR_TRACKING_ENABLED &&
            runtimeAdaptiveBatteryPlan.keepSamsungHrvEnabled
        if (!shouldProbeSamsung) {
            samsungHealthSensorTracker.appendUnsupportedDeviceSnapshot()
        }
        startAccelerometerMovementSummary()

        if (!permissionPlan.canTrackAnyTelemetry && !shouldProbeSamsung) {
            appendCorePermissionUnavailable(permissionPlan, suffix = "health tracking disabled")
            appendPassivePermissionAvailability(permissionPlan)
            running = accelerometerMovementRequested
            return
        }
        if (!permissionPlan.canTrackAnyTelemetry && !canTrackSamsungVitals) {
            appendCorePermissionUnavailable(permissionPlan, suffix = "health tracking disabled")
            appendPassivePermissionAvailability(permissionPlan)
            samsungHealthSensorTracker.start(diagnosticsOnly = true)
            running = accelerometerMovementRequested
            return
        }

        if (!permissionPlan.canTrackVitals) {
            appendCorePermissionUnavailable(permissionPlan, suffix = "HR/HRV tracking disabled")
        }
        appendPassivePermissionAvailability(permissionPlan)

        if (permissionPlan.canTrackVitals) {
            startHealthServicesHeartRate()
            startRawHeartRateSensorFallback()
            startHeartbeatSensorHrv()
            startSamsungRawSensorDiagnosticProbe()
        }
        if (shouldProbeSamsung) {
            samsungHealthSensorTracker.start(
                diagnosticsOnly = !RecorderBatteryLifePolicy.CONTINUOUS_SAMSUNG_HEALTH_SENSOR_TRACKING_ENABLED,
                heartRateTrackingEnabled = samsungHeartRateTrackingEnabled(),
                edaTrackingEnabled = samsungEdaTrackingEnabled()
            )
        }
        startPassiveMonitoring(permissionPlan)
    }

    fun refreshPermissions(
        adaptivePlan: AdaptiveBatteryPlan = runtimeAdaptiveBatteryPlan,
        resetSamsungBackoff: Boolean = false
    ) {
        runtimeAdaptiveBatteryPlan = adaptivePlan
        if (resetSamsungBackoff) samsungHealthSensorTracker.resetRetryBackoff("foreground-permission-refresh")
        if (!running) {
            start(adaptivePlan)
            return
        }
        if (applyChargingSensorSuppressionIfNeeded()) return
        clearChargingSensorSuppressionStateIfNeeded()

        val permissionPlan = healthPermissionPlan()
        val shouldProbeSamsung = samsungHealthSensorTracker.shouldProbeForDiagnostics()
        val canTrackSamsungVitals = samsungHealthSensorTracker.canTrackVitals() &&
            RecorderBatteryLifePolicy.CONTINUOUS_SAMSUNG_HEALTH_SENSOR_TRACKING_ENABLED &&
            runtimeAdaptiveBatteryPlan.keepSamsungHrvEnabled
        if (!shouldProbeSamsung) {
            samsungHealthSensorTracker.appendUnsupportedDeviceSnapshot()
        }
        startAccelerometerMovementSummary()
        if (!permissionPlan.canTrackAnyTelemetry && !shouldProbeSamsung) {
            stopVitalMonitoring(stopMovement = false)
            clearPassiveMonitoring()
            appendCorePermissionUnavailable(permissionPlan, suffix = "stopping health tracking")
            appendPassivePermissionAvailability(permissionPlan)
            running = accelerometerMovementRequested
            return
        }
        if (!permissionPlan.canTrackAnyTelemetry && !canTrackSamsungVitals) {
            stopVitalMonitoring(stopMovement = false)
            clearPassiveMonitoring()
            appendCorePermissionUnavailable(permissionPlan, suffix = "stopping health tracking")
            appendPassivePermissionAvailability(permissionPlan)
            samsungHealthSensorTracker.start(diagnosticsOnly = true)
            running = accelerometerMovementRequested
            return
        }

        if (permissionPlan.canTrackVitals) {
            startHealthServicesHeartRate()
            startRawHeartRateSensorFallback()
            startHeartbeatSensorHrv()
            startSamsungRawSensorDiagnosticProbe()
        } else {
            stopPortableVitalMonitoring(stopMovement = false)
            appendCorePermissionUnavailable(permissionPlan, suffix = "HR/HRV tracking disabled")
        }
        if (shouldProbeSamsung) {
            samsungHealthSensorTracker.start(
                diagnosticsOnly = !RecorderBatteryLifePolicy.CONTINUOUS_SAMSUNG_HEALTH_SENSOR_TRACKING_ENABLED,
                heartRateTrackingEnabled = samsungHeartRateTrackingEnabled(),
                edaTrackingEnabled = samsungEdaTrackingEnabled()
            )
        }
        appendPassivePermissionAvailability(permissionPlan)
        startPassiveMonitoring(permissionPlan)
    }

    fun refreshRuntime(
        enablePortableHeartRateFallback: Boolean = false,
        adaptivePlan: AdaptiveBatteryPlan = runtimeAdaptiveBatteryPlan
    ) {
        runtimeAdaptiveBatteryPlan = adaptivePlan
        if (!running) {
            start(adaptivePlan)
            return
        }
        if (applyChargingSensorSuppressionIfNeeded()) return
        clearChargingSensorSuppressionStateIfNeeded()
        if (samsungHealthSensorTracker.shouldProbeForDiagnostics()) {
            samsungHealthSensorTracker.restart(
                diagnosticsOnly = !RecorderBatteryLifePolicy.CONTINUOUS_SAMSUNG_HEALTH_SENSOR_TRACKING_ENABLED,
                heartRateTrackingEnabled = samsungHeartRateTrackingEnabled(),
                edaTrackingEnabled = samsungEdaTrackingEnabled()
            )
        }
        if (enablePortableHeartRateFallback) {
            startHealthServicesHeartRate(forceFallback = true)
            startRawHeartRateSensorFallback(forceFallback = true)
        }
        refreshPermissions(adaptivePlan)
    }

    fun refreshAdaptiveBatteryPlan(adaptivePlan: AdaptiveBatteryPlan) {
        val previousPlan = runtimeAdaptiveBatteryPlan
        runtimeAdaptiveBatteryPlan = adaptivePlan
        if (!running) return
        if (applyChargingSensorSuppressionIfNeeded()) return
        if (chargingSensorSuppressionActive) {
            clearChargingSensorSuppressionStateIfNeeded()
            refreshPermissions(adaptivePlan)
            return
        }
        if (!adaptivePlan.keepSamsungHrvEnabled) {
            if (previousPlan.keepSamsungHrvEnabled) {
                AppLog.recordEvidence(
                    "health_continuous_sensors_suppressed_for_drain",
                    JSONObject()
                        .put("pressure", adaptivePlan.pressure.name)
                        .put("reason", adaptivePlan.reason)
                )
            }
            // Keep passive/batched health evidence, but stop every one-Hz portable/vendor stream
            // while measured drain is above the 16-hour target.
            stopPortableVitalMonitoring(stopMovement = false)
            samsungHealthSensorTracker.stop()
            startPassiveMonitoring(healthPermissionPlan())
            return
        }
        if (!previousPlan.keepSamsungHrvEnabled) {
            AppLog.recordEvidence(
                "health_continuous_sensors_resumed",
                JSONObject()
                    .put("pressure", adaptivePlan.pressure.name)
                    .put("reason", adaptivePlan.reason)
            )
            refreshPermissions(adaptivePlan)
            return
        }
        startAccelerometerMovementSummary()
        startPassiveMonitoring(healthPermissionPlan())
    }

    fun stop() {
        if (fallbackHrCallbacks > 0L) maybeLogFallbackHeartRateAggregate(System.currentTimeMillis(), force = true)
        if (!running) {
            stopAccelerometerMovementSummary()
            stopSamsungRawSensorDiagnosticProbe()
            samsungHealthSensorTracker.stop()
            chargingSensorSuppressionActive = false
            lastChargingSensorSuppressionAvailabilityAtMs = 0L
            return
        }
        running = false
        stopVitalMonitoring()
        clearPassiveMonitoring()
        chargingSensorSuppressionActive = false
        lastChargingSensorSuppressionAvailabilityAtMs = 0L
    }

    private fun samsungHeartRateTrackingEnabled(): Boolean =
        RecorderBatteryLifePolicy.SAMSUNG_HEART_RATE_CONTINUOUS_HRV_ENABLED &&
            runtimeAdaptiveBatteryPlan.keepSamsungHrvEnabled

    private fun samsungEdaTrackingEnabled(): Boolean =
        RecorderBatteryLifePolicy.SAMSUNG_EDA_CONTINUOUS_TRACKING_ENABLED &&
            runtimeAdaptiveBatteryPlan.nonMicSensorTrackingEnabled

    private fun applyChargingSensorSuppressionIfNeeded(): Boolean {
        if (runtimeAdaptiveBatteryPlan.nonMicSensorTrackingEnabled) return false
        stopVitalMonitoring()
        startPassiveMonitoring(healthPermissionPlan())
        samsungHealthSensorTracker.appendStoppedByPolicySnapshot(
            runtimeAdaptiveBatteryPlan.sensorSuppressionReason
        )
        appendChargingSensorSuppressionAvailability()
        chargingSensorSuppressionActive = true
        return true
    }

    private fun clearChargingSensorSuppressionStateIfNeeded() {
        if (!chargingSensorSuppressionActive) return
        chargingSensorSuppressionActive = false
        lastChargingSensorSuppressionAvailabilityAtMs = 0L
        AppLog.i(TAG, "Non-mic sensor suppression lifted; resuming health and movement sensors")
    }

    private fun appendChargingSensorSuppressionAvailability() {
        val now = System.currentTimeMillis()
        if (
            chargingSensorSuppressionActive &&
            now - lastChargingSensorSuppressionAvailabilityAtMs <
            RecorderBatteryLifePolicy.AVAILABILITY_DIAGNOSTIC_MIN_INTERVAL_MS
        ) {
            return
        }
        lastChargingSensorSuppressionAvailabilityAtMs = now
        val source = runtimeAdaptiveBatteryPlan.sensorSuppressionSource
        val reason = runtimeAdaptiveBatteryPlan.sensorSuppressionReason
        store.appendAvailability("heart_rate", false, source, reason, now)
        store.appendAvailability("passive_heart_rate", false, source, reason, now)
        store.appendAvailability("hrv_rmssd", false, source, reason, now)
        store.appendAvailability("movement", false, source, reason, now)
        store.appendAvailability("daily_metrics", false, source, reason, now)
        store.appendAvailability("passive_activity", false, source, reason, now)
        store.appendAvailability("eda", false, source, reason, now)
    }

    private fun stopVitalMonitoring(stopMovement: Boolean = true) {
        stopPortableVitalMonitoring(stopMovement = stopMovement)
        samsungHealthSensorTracker.stop()
    }

    private fun stopPortableVitalMonitoring(stopMovement: Boolean = true) {
        try {
            if (measureHeartRateRequested) {
                HealthServices.getClient(context)
                    .measureClient
                    .unregisterMeasureCallbackAsync(DataType.HEART_RATE_BPM, measureCallback)
            }
        } catch (e: Exception) {
            AppLog.d(TAG, "Health Services unregister skipped: ${e.message}")
        } finally {
            measureHeartRateRequested = false
        }
        try {
            if (heartbeatHrvRequested) {
                sensorManager.unregisterListener(heartbeatListener)
            }
        } catch (e: Exception) {
            AppLog.d(TAG, "Heartbeat sensor unregister skipped: ${e.message}")
        } finally {
            heartbeatHrvRequested = false
            heartbeatHrvBeatObserved = false
            heartbeatHrvAccumulator.reset()
        }
        try {
            if (rawHeartRateRequested) {
                sensorManager.unregisterListener(rawHeartRateListener)
            }
        } catch (e: Exception) {
            AppLog.d(TAG, "Raw heart-rate sensor unregister skipped: ${e.message}")
        } finally {
            rawHeartRateRequested = false
        }
        if (stopMovement) stopAccelerometerMovementSummary()
        stopSamsungRawSensorDiagnosticProbe()
    }

    private fun startAccelerometerMovementSummary() {
        if (!runtimeAdaptiveBatteryPlan.nonMicSensorTrackingEnabled) {
            stopAccelerometerMovementSummary()
            store.appendAvailability(
                "movement",
                false,
                runtimeAdaptiveBatteryPlan.sensorSuppressionSource,
                runtimeAdaptiveBatteryPlan.sensorSuppressionReason
            )
            return
        }
        if (!RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_SUMMARY_ENABLED) {
            store.appendAvailability("movement", false, HEALTH_SOURCE_ACCELEROMETER, "disabled by 16h battery policy")
            return
        }
        if (!runtimeAdaptiveBatteryPlan.keepPassiveMovementEnabled) {
            stopAccelerometerMovementSummary()
            store.appendAvailability(
                "movement",
                false,
                HEALTH_SOURCE_ACCELEROMETER,
                "disabled by adaptive 16h battery policy: ${runtimeAdaptiveBatteryPlan.pressure}"
            )
            return
        }
        if (accelerometerMovementRequested) return
        val sensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (sensor == null) {
            store.appendAvailability("movement", false, HEALTH_SOURCE_ACCELEROMETER, "sensor unavailable")
            return
        }
        try {
            val ok = sensorManager.registerListener(
                accelerometerMovementListener,
                sensor,
                RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_SENSOR_DELAY_US,
                RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_MAX_REPORT_LATENCY_US
            )
            accelerometerMovementRequested = ok
            if (ok) {
                store.appendAvailability("movement", true, HEALTH_SOURCE_ACCELEROMETER, "summary registered")
            } else {
                store.appendAvailability("movement", false, HEALTH_SOURCE_ACCELEROMETER, "registration failed")
            }
        } catch (e: Exception) {
            accelerometerMovementRequested = false
            store.appendAvailability("movement", false, HEALTH_SOURCE_ACCELEROMETER, e.message)
            AppLog.e(TAG, "Accelerometer movement summary start failed", e)
        }
    }

    private fun stopAccelerometerMovementSummary() {
        try {
            if (accelerometerMovementRequested) {
                sensorManager.unregisterListener(accelerometerMovementListener)
            }
        } catch (e: Exception) {
            AppLog.d(TAG, "Accelerometer movement summary unregister skipped: ${e.message}")
        } finally {
            accelerometerMovementRequested = false
            resetAccelerometerSummary()
        }
    }

    @Synchronized
    private fun appendAccelerometerMovementSample(sampleG: AccelerometerSampleG, atMs: Long) {
        val magnitudeG = sampleG.magnitudeG
        if (!magnitudeG.isFinite() || atMs <= 0L) return
        if (!shouldAppendAccelerometerMotionSample(atMs, System.currentTimeMillis())) {
            AppLog.d(TAG, "Rejected accelerometer movement sample with implausible timestamp atMs=$atMs")
            return
        }
        if (accelerometerSummaryStartAtMs <= 0L || atMs < accelerometerSummaryStartAtMs) {
            resetAccelerometerSummary()
            accelerometerSummaryStartAtMs = atMs
        }

        accelerometerSummaryLastMagnitudeG?.let { previous ->
            val delta = kotlin.math.abs(magnitudeG - previous)
            if (delta > accelerometerSummaryMaxDeltaG) accelerometerSummaryMaxDeltaG = delta
        }
        accelerometerSummaryLastMagnitudeG = magnitudeG
        accelerometerSummarySamples += 1
        accelerometerSummarySumG += magnitudeG
        accelerometerSummarySumSquaresG += magnitudeG * magnitudeG
        accelerometerSummarySumXG += sampleG.xG
        accelerometerSummarySumYG += sampleG.yG
        accelerometerSummarySumZG += sampleG.zG
        accelerometerSummarySumSquaresXG += sampleG.xG * sampleG.xG
        accelerometerSummarySumSquaresYG += sampleG.yG * sampleG.yG
        accelerometerSummarySumSquaresZG += sampleG.zG * sampleG.zG
        if (magnitudeG < accelerometerSummaryMinMagnitudeG) accelerometerSummaryMinMagnitudeG = magnitudeG
        if (magnitudeG > accelerometerSummaryMaxMagnitudeG) accelerometerSummaryMaxMagnitudeG = magnitudeG

        val durationMs = atMs - accelerometerSummaryStartAtMs
        if (durationMs < RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_SUMMARY_INTERVAL_MS) return
        val count = accelerometerSummarySamples
        if (count > 0) {
            val mean = accelerometerSummarySumG / count.toDouble()
            val variance = (accelerometerSummarySumSquaresG / count.toDouble() - mean * mean).coerceAtLeast(0.0)
            val std = sqrt(variance)
            val meanX = accelerometerSummarySumXG / count.toDouble()
            val meanY = accelerometerSummarySumYG / count.toDouble()
            val meanZ = accelerometerSummarySumZG / count.toDouble()
            val stdX = sqrt((accelerometerSummarySumSquaresXG / count.toDouble() - meanX * meanX).coerceAtLeast(0.0))
            val stdY = sqrt((accelerometerSummarySumSquaresYG / count.toDouble() - meanY * meanY).coerceAtLeast(0.0))
            val stdZ = sqrt((accelerometerSummarySumSquaresZG / count.toDouble() - meanZ * meanZ).coerceAtLeast(0.0))
            val activeReason = accelerometerMovementActiveReason(count, std, accelerometerSummaryMaxDeltaG)
            val active = activeReason != "insufficient_samples" && activeReason != "below_threshold"
            val sampleRateHz = if (durationMs > 0L && count > 1) {
                (count - 1).toDouble() * 1000.0 / durationMs.toDouble()
            } else {
                null
            }
            store.appendMotionSummary(
                source = HEALTH_SOURCE_ACCELEROMETER,
                atMs = atMs,
                windowStartMs = accelerometerSummaryStartAtMs,
                windowDurationMs = durationMs,
                sampleCount = count,
                sampleRateHz = sampleRateHz,
                meanMagnitudeG = mean,
                stdMagnitudeG = std,
                minMagnitudeG = accelerometerSummaryMinMagnitudeG,
                maxMagnitudeG = accelerometerSummaryMaxMagnitudeG,
                maxDeltaG = accelerometerSummaryMaxDeltaG,
                meanXG = meanX,
                meanYG = meanY,
                meanZG = meanZ,
                stdXG = stdX,
                stdYG = stdY,
                stdZG = stdZ,
                activeReason = activeReason,
                active = active
            )
        }
        resetAccelerometerSummary()
    }

    private fun resetAccelerometerSummary() {
        accelerometerSummaryStartAtMs = 0L
        accelerometerSummarySamples = 0
        accelerometerSummarySumG = 0.0
        accelerometerSummarySumSquaresG = 0.0
        accelerometerSummaryMaxDeltaG = 0.0
        accelerometerSummaryMinMagnitudeG = Double.POSITIVE_INFINITY
        accelerometerSummaryMaxMagnitudeG = Double.NEGATIVE_INFINITY
        accelerometerSummarySumXG = 0.0
        accelerometerSummarySumYG = 0.0
        accelerometerSummarySumZG = 0.0
        accelerometerSummarySumSquaresXG = 0.0
        accelerometerSummarySumSquaresYG = 0.0
        accelerometerSummarySumSquaresZG = 0.0
        accelerometerSummaryLastMagnitudeG = null
    }

    private fun startHealthServicesHeartRate(forceFallback: Boolean = false) {
        if (!runtimeAdaptiveBatteryPlan.nonMicSensorTrackingEnabled) {
            store.appendAvailability(
                "heart_rate",
                false,
                runtimeAdaptiveBatteryPlan.sensorSuppressionSource,
                runtimeAdaptiveBatteryPlan.sensorSuppressionReason
            )
            return
        }
        if (!RecorderBatteryLifePolicy.CONTINUOUS_HEALTH_SERVICES_MEASURE_ENABLED && !forceFallback) {
            store.appendAvailability(
                "heart_rate",
                false,
                HEALTH_SOURCE_MEASURE,
                "disabled by 16h battery policy"
            )
            return
        }
        if (measureHeartRateRequested) return
        if (forceFallback) {
            AppLog.w(TAG, "Starting Health Services heart-rate fallback after Samsung continuous stream stalled")
        }
        try {
            HealthServices.getClient(context)
                .measureClient
                .registerMeasureCallback(DataType.HEART_RATE_BPM, measureCallback)
            measureHeartRateRequested = true
        } catch (e: Exception) {
            AppLog.e(TAG, "Health Services heart-rate measure start failed", e)
            measureHeartRateRequested = false
            store.appendAvailability("heart_rate", false, HEALTH_SOURCE_MEASURE, e.message)
        }
    }

    fun refreshSleepPauseSubscription() {
        if (running) startPassiveMonitoring(healthPermissionPlan())
    }

    private fun startPassiveMonitoring(permissionPlan: HealthPermissionPlan) {
        val samsungContinuousHeartRateOwnsPrimary =
            SamsungHealthSensorPolicy.isLikelySamsungDevice() &&
                RecorderBatteryLifePolicy.CONTINUOUS_SAMSUNG_HEALTH_SENSOR_TRACKING_ENABLED &&
                runtimeAdaptiveBatteryPlan.keepSamsungHrvEnabled &&
                RecorderBatteryLifePolicy.SAMSUNG_HEART_RATE_CONTINUOUS_HRV_ENABLED
        val passiveConfig = passiveHealthMonitoringConfig(
            permissionPlan = permissionPlan,
            samsungContinuousHeartRateOwnsPrimary = samsungContinuousHeartRateOwnsPrimary,
            keepPassiveMovementEnabled = runtimeAdaptiveBatteryPlan.keepPassiveMovementEnabled,
            nonMicSensorTrackingEnabled = runtimeAdaptiveBatteryPlan.nonMicSensorTrackingEnabled,
            sleepPauseEnabled = RecorderSettings.pausesWhileAsleep(context)
        )
        val passiveDataTypes = mutableSetOf<DeltaDataType<*, *>>()
        if (passiveConfig.heartRate) {
            passiveDataTypes += DataType.HEART_RATE_BPM
        } else if (permissionPlan.canTrackPassiveHeartRate) {
            val passiveHeartRateDisabledReason = if (samsungContinuousHeartRateOwnsPrimary) {
                "superseded by Samsung HEART_RATE_CONTINUOUS for 16h battery policy"
            } else {
                "disabled by 16h battery policy"
            }
            store.appendAvailability(
                "passive_heart_rate",
                false,
                HEALTH_SOURCE_PASSIVE,
                passiveHeartRateDisabledReason
            )
        }
        if (passiveConfig.dailyMetrics) {
            passiveDataTypes += DataType.STEPS_DAILY
            passiveDataTypes += DataType.CALORIES_DAILY
            passiveDataTypes += DataType.DISTANCE_DAILY
        } else if (permissionPlan.canTrackPassiveActivity) {
            store.appendAvailability(
                "daily_metrics",
                false,
                HEALTH_SOURCE_PASSIVE,
                passiveMovementDisabledReason()
            )
        }

        val requestActivityInfo = passiveConfig.userActivity
        if (permissionPlan.canTrackPassiveActivity && !passiveConfig.userActivity) {
            store.appendAvailability(
                "passive_activity",
                false,
                HEALTH_SOURCE_PASSIVE,
                passiveMovementDisabledReason()
            )
        }

        if (!passiveConfig.hasRequests) {
            AppLog.i(TAG, "Passive Health Services listener skipped; no permitted passive data types")
            clearPassiveMonitoring()
            return
        }

        if (currentPassiveMonitoringConfig() == passiveConfig) {
            AppLog.d(TAG, "Passive Health Services listener already matches 16h battery config")
            return
        }

        passiveHeartRateRequested = passiveConfig.heartRate
        passiveDailyMetricsRequested = passiveConfig.dailyMetrics
        if (passiveActivityRequested && !requestActivityInfo) onSleepStateChanged(false, null)
        passiveActivityRequested = passiveConfig.userActivity

        try {
            val config = PassiveListenerConfig.builder()
                .setDataTypes(passiveDataTypes)
                .setShouldUserActivityInfoBeRequested(requestActivityInfo)
                .build()
            HealthServices.getClient(context)
                .passiveMonitoringClient
                .setPassiveListenerCallback(config, passiveCallback)
        } catch (e: Exception) {
            AppLog.e(TAG, "Passive Health Services start failed", e)
            onSleepStateChanged(false, null)
            if (passiveHeartRateRequested) {
                store.appendAvailability("passive_heart_rate", false, HEALTH_SOURCE_PASSIVE, e.message)
            }
            if (passiveDailyMetricsRequested) {
                store.appendAvailability("daily_metrics", false, HEALTH_SOURCE_PASSIVE, e.message)
            }
            if (passiveActivityRequested) {
                store.appendAvailability("passive_activity", false, HEALTH_SOURCE_PASSIVE, e.message)
            }
            passiveHeartRateRequested = false
            passiveDailyMetricsRequested = false
            passiveActivityRequested = false
        }
    }

    private fun currentPassiveMonitoringConfig(): PassiveHealthMonitoringConfig {
        return PassiveHealthMonitoringConfig(
            heartRate = passiveHeartRateRequested,
            dailyMetrics = passiveDailyMetricsRequested,
            userActivity = passiveActivityRequested
        )
    }

    private fun passiveMovementDisabledReason(): String {
        return when {
            !runtimeAdaptiveBatteryPlan.nonMicSensorTrackingEnabled ->
                runtimeAdaptiveBatteryPlan.sensorSuppressionReason
            runtimeAdaptiveBatteryPlan.keepPassiveMovementEnabled -> "disabled by 16h battery policy"
            else -> "disabled by adaptive 16h battery policy: ${runtimeAdaptiveBatteryPlan.pressure}"
        }
    }

    private fun clearPassiveMonitoring() {
        if (!passiveHeartRateRequested && !passiveDailyMetricsRequested && !passiveActivityRequested) return
        if (passiveActivityRequested) onSleepStateChanged(false, null)
        passiveHeartRateRequested = false
        passiveDailyMetricsRequested = false
        passiveActivityRequested = false
        try {
            HealthServices.getClient(context).passiveMonitoringClient.clearPassiveListenerCallbackAsync()
        } catch (e: Exception) {
            AppLog.d(TAG, "Passive listener clear skipped: ${e.message}")
        }
    }

    private fun appendPassivePermissionAvailability(permissionPlan: HealthPermissionPlan) {
        if (!permissionPlan.canTrackPassiveHeartRate) {
            val message = missingPermissionMessage(permissionPlan.passiveHeartRateUnavailableMissing)
            AppLog.w(TAG, message + "; passive heart-rate listener disabled")
            store.appendAvailability("passive_heart_rate", false, "permission", message)
        }
        if (!permissionPlan.canTrackPassiveActivity) {
            val message = missingPermissionMessage(permissionPlan.passiveActivityMissing)
            AppLog.w(TAG, message + "; passive daily metrics and user activity disabled")
            store.appendAvailability("daily_metrics", false, "permission", message)
            store.appendAvailability("passive_activity", false, "permission", message)
        }
    }

    private fun appendSensorCapabilities() {
        val now = System.currentTimeMillis()
        try {
            val defaultHeartBeat = sensorManager.getDefaultSensor(Sensor.TYPE_HEART_BEAT)
            val defaultHeartRate = sensorManager.getDefaultSensor(Sensor.TYPE_HEART_RATE)
            val sensors = sensorManager.getSensorList(Sensor.TYPE_ALL)
                .mapIndexed { index, sensor ->
                    val key = when {
                        sensor.samePhysicalSensor(defaultHeartBeat) -> "heart_beat"
                        sensor.samePhysicalSensor(defaultHeartRate) -> "heart_rate"
                        else -> sensor.inventoryKey(index)
                    }
                    sensor.toCapability(key)
                }
                .ifEmpty {
                    listOfNotNull(
                        defaultHeartBeat?.toCapability("heart_beat"),
                        defaultHeartRate?.toCapability("heart_rate")
                    )
                }
            store.appendCapabilitySnapshot(
                HealthCapabilitySnapshot(
                    source = "android_sensor_manager",
                    atMs = now,
                    watchManufacturer = Build.MANUFACTURER,
                    watchBrand = Build.BRAND,
                    watchModel = Build.MODEL,
                    watchDevice = Build.DEVICE,
                    androidSdkInt = Build.VERSION.SDK_INT,
                    sensors = sensors
                )
            )
        } catch (e: Exception) {
            appendCapabilitySnapshotFailure("android_sensor_manager", e)
        }
    }

    private fun appendHealthServicesCapabilities() {
        val client = try {
            HealthServices.getClient(context)
        } catch (e: Exception) {
            appendCapabilitySnapshotFailure("health_services", e)
            return
        }

        try {
            Futures.addCallback(
                client.measureClient.getCapabilitiesAsync(),
                object : FutureCallback<androidx.health.services.client.data.MeasureCapabilities> {
                    override fun onSuccess(result: androidx.health.services.client.data.MeasureCapabilities?) {
                        store.appendCapabilitySnapshot(
                            HealthCapabilitySnapshot(
                                source = "health_services_measure",
                                atMs = System.currentTimeMillis(),
                                watchManufacturer = Build.MANUFACTURER,
                                watchBrand = Build.BRAND,
                                watchModel = Build.MODEL,
                                watchDevice = Build.DEVICE,
                                androidSdkInt = Build.VERSION.SDK_INT,
                                measureDataTypes = result?.supportedDataTypesMeasure?.map { it.name }.orEmpty()
                            )
                        )
                    }

                    override fun onFailure(t: Throwable) {
                        appendCapabilitySnapshotFailure("health_services_measure", t)
                    }
                },
                MoreExecutors.directExecutor()
            )
        } catch (e: Exception) {
            appendCapabilitySnapshotFailure("health_services_measure", e)
        }

        try {
            Futures.addCallback(
                client.passiveMonitoringClient.getCapabilitiesAsync(),
                object : FutureCallback<androidx.health.services.client.data.PassiveMonitoringCapabilities> {
                    override fun onSuccess(result: androidx.health.services.client.data.PassiveMonitoringCapabilities?) {
                        store.appendCapabilitySnapshot(
                            HealthCapabilitySnapshot(
                                source = "health_services_passive",
                                atMs = System.currentTimeMillis(),
                                watchManufacturer = Build.MANUFACTURER,
                                watchBrand = Build.BRAND,
                                watchModel = Build.MODEL,
                                watchDevice = Build.DEVICE,
                                androidSdkInt = Build.VERSION.SDK_INT,
                                passiveDataTypes = result?.supportedDataTypesPassiveMonitoring?.map { it.name }.orEmpty()
                            )
                        )
                    }

                    override fun onFailure(t: Throwable) {
                        appendCapabilitySnapshotFailure("health_services_passive", t)
                    }
                },
                MoreExecutors.directExecutor()
            )
        } catch (e: Exception) {
            appendCapabilitySnapshotFailure("health_services_passive", e)
        }
    }

    private fun appendCapabilitySnapshotFailure(source: String, throwable: Throwable) {
        store.appendCapabilitySnapshot(
            HealthCapabilitySnapshot(
                source = source,
                atMs = System.currentTimeMillis(),
                watchManufacturer = Build.MANUFACTURER,
                watchBrand = Build.BRAND,
                watchModel = Build.MODEL,
                watchDevice = Build.DEVICE,
                androidSdkInt = Build.VERSION.SDK_INT,
                error = throwable.message ?: throwable.javaClass.simpleName
            )
        )
    }

    private fun Sensor.toCapability(key: String): HealthSensorCapability {
        return HealthSensorCapability(
            key = key,
            sensorType = type,
            name = name,
            vendor = vendor,
            version = version,
            stringType = stringType,
            requiredPermission = requiredPermissionOrNull(),
            reportingMode = reportingMode,
            isWakeUpSensor = isWakeUpSensor,
            minDelayUs = minDelay,
            maxDelayUs = maxDelay,
            fifoReservedEventCount = fifoReservedEventCount,
            fifoMaxEventCount = fifoMaxEventCount,
            resolution = resolution,
            powerMa = power
        )
    }

    private fun Sensor.samePhysicalSensor(other: Sensor?): Boolean {
        return other != null &&
            type == other.type &&
            name == other.name &&
            vendor == other.vendor &&
            version == other.version
    }

    private fun Sensor.requiredPermissionOrNull(): String? {
        return try {
            javaClass.getMethod("getRequiredPermission").invoke(this) as? String
        } catch (_: Exception) {
            null
        }?.takeIf { it.isNotBlank() }
    }

    private fun Sensor.inventoryKey(index: Int): String {
        val normalizedName = name
            .lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .take(48)
        val suffix = normalizedName.ifBlank { index.toString() }
        return "sensor_${type}_${index}_$suffix"
    }

    private fun startRawHeartRateSensorFallback(forceFallback: Boolean = false) {
        if (!runtimeAdaptiveBatteryPlan.nonMicSensorTrackingEnabled) {
            store.appendAvailability(
                "heart_rate",
                false,
                runtimeAdaptiveBatteryPlan.sensorSuppressionSource,
                runtimeAdaptiveBatteryPlan.sensorSuppressionReason
            )
            return
        }
        if (!RecorderBatteryLifePolicy.RAW_HEART_RATE_SENSOR_FALLBACK_ENABLED && !forceFallback) {
            store.appendAvailability(
                "heart_rate",
                false,
                HEALTH_SOURCE_RAW_HEART_RATE,
                "disabled by 16h battery policy"
            )
            return
        }
        if (rawHeartRateRequested) return
        if (forceFallback) {
            AppLog.w(TAG, "Starting raw heart-rate sensor fallback after Samsung continuous stream stalled")
        }
        val sensor = sensorManager.getDefaultSensor(Sensor.TYPE_HEART_RATE)
        if (sensor == null) {
            AppLog.w(TAG, "TYPE_HEART_RATE sensor unavailable; raw HR fallback disabled")
            store.appendAvailability("heart_rate", false, HEALTH_SOURCE_RAW_HEART_RATE, "sensor unavailable")
            return
        }

        try {
            val ok = sensorManager.registerListener(
                rawHeartRateListener,
                sensor,
                RecorderBatteryLifePolicy.RAW_HEART_RATE_SENSOR_DELAY_US,
                RecorderBatteryLifePolicy.RAW_HEART_RATE_MAX_REPORT_LATENCY_US
            )
            rawHeartRateRequested = ok
            if (ok) {
                store.appendAvailability("heart_rate", false, HEALTH_SOURCE_RAW_HEART_RATE, "waiting for heart-rate samples")
            } else {
                store.appendAvailability("heart_rate", false, HEALTH_SOURCE_RAW_HEART_RATE, "registration failed")
            }
            AppLog.i(TAG, "TYPE_HEART_RATE fallback listener registered=$ok")
        } catch (e: Exception) {
            rawHeartRateRequested = false
            AppLog.e(TAG, "TYPE_HEART_RATE fallback listener start failed", e)
            store.appendAvailability("heart_rate", false, HEALTH_SOURCE_RAW_HEART_RATE, e.message)
        }
    }

    private fun startHeartbeatSensorHrv() {
        if (!runtimeAdaptiveBatteryPlan.nonMicSensorTrackingEnabled) {
            store.appendAvailability(
                "hrv_rmssd",
                false,
                runtimeAdaptiveBatteryPlan.sensorSuppressionSource,
                runtimeAdaptiveBatteryPlan.sensorSuppressionReason
            )
            return
        }
        if (!RecorderBatteryLifePolicy.RAW_HEARTBEAT_HRV_ENABLED) {
            store.appendAvailability(
                "hrv_rmssd",
                false,
                HEALTH_SOURCE_RAW_HEART_BEAT,
                "disabled by 16h battery policy"
            )
            return
        }
        if (heartbeatHrvRequested) return
        val sensor = sensorManager.getDefaultSensor(Sensor.TYPE_HEART_BEAT)
        if (sensor == null) {
            AppLog.w(TAG, "TYPE_HEART_BEAT sensor unavailable; HRV RMSSD cannot be derived")
            store.appendAvailability("hrv_rmssd", false, HEALTH_SOURCE_RAW_HEART_BEAT, "sensor unavailable")
            return
        }

        try {
            val ok = sensorManager.registerListener(
                heartbeatListener,
                sensor,
                HEARTBEAT_SENSOR_DELAY_US,
                HEARTBEAT_MAX_REPORT_LATENCY_US
            )
            heartbeatHrvRequested = ok
            if (ok) {
                markHeartbeatHrvWaitingForBeatEvents()
            } else {
                store.appendAvailability("hrv_rmssd", false, HEALTH_SOURCE_RAW_HEART_BEAT, "registration failed")
            }
            AppLog.i(TAG, "TYPE_HEART_BEAT HRV listener registered=$ok")
        } catch (e: Exception) {
            heartbeatHrvRequested = false
            heartbeatHrvBeatObserved = false
            AppLog.e(TAG, "TYPE_HEART_BEAT HRV listener start failed", e)
            store.appendAvailability("hrv_rmssd", false, HEALTH_SOURCE_RAW_HEART_BEAT, e.message)
        }
    }

    private fun startSamsungRawSensorDiagnosticProbe() {
        if (!runtimeAdaptiveBatteryPlan.nonMicSensorTrackingEnabled) {
            stopSamsungRawSensorDiagnosticProbe()
            return
        }
        if (!RecorderBatteryLifePolicy.SAMSUNG_RAW_SENSOR_DIAGNOSTIC_ENABLED) return
        if (!SamsungHealthSensorPolicy.isLikelySamsungDevice()) return
        if (samsungRawSensorProbeRunning || samsungRawSensorProbeListeners.isNotEmpty()) return
        val nowElapsedMs = SystemClock.elapsedRealtime()
        val lastProbeElapsedMs = samsungRawSensorProbeLastStartedElapsedMs
        val sensors = samsungRawDiagnosticSensors()
        val capabilitySignature = samsungRawDiagnosticCapabilitySignature(sensors)
        val capabilityChanged = capabilitySignature != samsungRawSensorProbeLastCapabilitySignature
        if (
            lastProbeElapsedMs > 0L &&
            nowElapsedMs - lastProbeElapsedMs <
            RecorderBatteryLifePolicy.SAMSUNG_RAW_SENSOR_DIAGNOSTIC_MIN_INTERVAL_MS &&
            !capabilityChanged
        ) {
            return
        }

        if (sensors.isEmpty()) {
            samsungRawSensorProbeLastStartedElapsedMs = nowElapsedMs
            samsungRawSensorProbeLastCapabilitySignature = capabilitySignature
            AppLog.i(TAG, "Samsung raw sensor diagnostic probe found no candidate sensors")
            return
        }

        samsungRawSensorProbeRunning = true
        samsungRawSensorProbeLastStartedElapsedMs = nowElapsedMs
        samsungRawSensorProbeLastCapabilitySignature = capabilitySignature
        sensors.forEachIndexed { index, sensor ->
            val capability = sensor.toCapability("samsung_raw_${index}_${sensor.inventoryKey(index)}")
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    store.appendSamsungRawSensorProbe(
                        sensor = capability,
                        registered = true,
                        values = event.values.copyOf(),
                        accuracy = rawHeartRateAccuracyLabel(event.accuracy),
                        atMs = wallTimeMsFromBootDuration(event.timestamp / 1_000_000L)
                    )
                    sensorManager.unregisterListener(this, sensor)
                    samsungRawSensorProbeListeners.remove(sensor)
                    if (samsungRawSensorProbeListeners.isEmpty()) {
                        samsungRawSensorProbeRunning = false
                    }
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }
            try {
                val ok = sensorManager.registerListener(
                    listener,
                    sensor,
                    RecorderBatteryLifePolicy.SAMSUNG_RAW_SENSOR_DIAGNOSTIC_DELAY_US,
                    RecorderBatteryLifePolicy.SAMSUNG_RAW_SENSOR_DIAGNOSTIC_MAX_REPORT_LATENCY_US
                )
                if (ok) {
                    samsungRawSensorProbeListeners[sensor] = listener
                    store.appendSamsungRawSensorProbe(sensor = capability, registered = true)
                } else {
                    store.appendSamsungRawSensorProbe(sensor = capability, registered = false, error = "registration failed")
                }
            } catch (e: Exception) {
                store.appendSamsungRawSensorProbe(
                    sensor = capability,
                    registered = false,
                    error = e.message ?: e.javaClass.simpleName
                )
            }
        }

        if (samsungRawSensorProbeListeners.isEmpty()) {
            samsungRawSensorProbeRunning = false
            return
        }
        Handler(Looper.getMainLooper()).postDelayed(
            { stopSamsungRawSensorDiagnosticProbe() },
            RecorderBatteryLifePolicy.SAMSUNG_RAW_SENSOR_DIAGNOSTIC_WINDOW_MS
        )
    }

    private fun stopSamsungRawSensorDiagnosticProbe() {
        if (!samsungRawSensorProbeRunning && samsungRawSensorProbeListeners.isEmpty()) return
        val pending = samsungRawSensorProbeListeners.toMap()
        samsungRawSensorProbeListeners.clear()
        samsungRawSensorProbeRunning = false
        pending.forEach { (sensor, listener) ->
            try {
                sensorManager.unregisterListener(listener, sensor)
            } catch (e: Exception) {
                AppLog.d(TAG, "Samsung raw sensor diagnostic unregister skipped: ${e.message}")
            }
        }
    }

    private fun samsungRawDiagnosticSensors(): List<Sensor> {
        return sensorManager.getSensorList(Sensor.TYPE_ALL)
            .filter { sensor ->
                val identity = listOf(sensor.name, sensor.stringType)
                    .joinToString(" ")
                    .lowercase(Locale.US)
                "samsung" in identity && (
                    "hr_raw" in identity ||
                        "ppg" in identity ||
                        "ecg" in identity ||
                        "eda" in identity ||
                        "bia" in identity
                    )
            }
            .distinctBy { "${it.type}|${it.name}|${it.stringType}" }
            .take(MAX_SAMSUNG_RAW_DIAGNOSTIC_SENSORS)
    }

    private fun samsungRawDiagnosticCapabilitySignature(sensors: List<Sensor>): String {
        return sensors.joinToString("|") { sensor ->
            "${sensor.type}:${sensor.name}:${sensor.stringType}"
        }
    }

    private fun markHeartbeatHrvWaitingForBeatEvents() {
        heartbeatHrvBeatObserved = false
        store.appendAvailability("hrv_rmssd", false, HEALTH_SOURCE_RAW_HEART_BEAT, "waiting for beat events")
    }

    private fun markHeartbeatHrvBeatObserved() {
        if (heartbeatHrvBeatObserved) return
        heartbeatHrvBeatObserved = true
        store.appendAvailability("hrv_rmssd", true, HEALTH_SOURCE_RAW_HEART_BEAT, "beat events observed")
    }

    private fun healthPermissionPlan(): HealthPermissionPlan {
        val targetSdkInt = context.applicationInfo.targetSdkVersion
        val granted = HealthPermissionPolicy.allHealthPermissionsForSdk(Build.VERSION.SDK_INT, targetSdkInt)
            .filter { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
            .toSet()
        return HealthPermissionPolicy.plan(Build.VERSION.SDK_INT, targetSdkInt, granted)
    }

    private fun missingPermissionMessage(missingPermissions: List<String>): String {
        return if (missingPermissions.isEmpty()) {
            "no permission"
        } else {
            missingPermissions.joinToString() + " missing"
        }
    }

    private fun appendCorePermissionUnavailable(permissionPlan: HealthPermissionPlan, suffix: String) {
        val message = missingPermissionMessage(permissionPlan.coreMissing)
        AppLog.w(TAG, "$message; $suffix")
        store.appendAvailability("heart_rate", false, "permission", message)
        store.appendAvailability("hrv_rmssd", false, "permission", message)
    }

    private fun wallTimeMsFromBootDuration(durationFromBootMs: Long): Long {
        return wallTimeMsFromBootDuration(
            durationFromBootMs = durationFromBootMs,
            nowMs = System.currentTimeMillis(),
            elapsedRealtimeMs = SystemClock.elapsedRealtime()
        )
    }

    private fun heartRateAccuracyLabel(accuracy: DataPointAccuracy?): String? {
        return when (accuracy) {
            is HeartRateAccuracy -> accuracy.sensorStatus.name
            null -> null
            else -> accuracy.toString()
        }
    }

    companion object {
        private const val TAG = "Health"
        private const val HEALTH_SOURCE_MEASURE = HEALTH_SERVICES_MEASURE_HEART_RATE_SOURCE
        private const val HEALTH_SOURCE_PASSIVE = HEALTH_SERVICES_PASSIVE_HEART_RATE_SOURCE
        private const val HEALTH_SOURCE_RAW_HEART_BEAT = RAW_HEART_BEAT_HEART_RATE_SOURCE
        private const val HEALTH_SOURCE_RAW_HEART_RATE = RAW_HEART_RATE_HEART_RATE_SOURCE
        private const val HEALTH_SOURCE_ACCELEROMETER = "android_accelerometer_motion"
        private const val HEARTBEAT_SENSOR_DELAY_US = RecorderBatteryLifePolicy.HEARTBEAT_SENSOR_DELAY_US
        private const val HEARTBEAT_MAX_REPORT_LATENCY_US = RecorderBatteryLifePolicy.HEARTBEAT_MAX_REPORT_LATENCY_US
        private const val FALLBACK_HR_DIAGNOSTIC_INTERVAL_MS = 15 * 60 * 1000L
        private const val MAX_SAMSUNG_RAW_DIAGNOSTIC_SENSORS = 6
    }
}
