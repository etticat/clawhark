package ai.etti.clawhark

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy
import java.lang.reflect.InvocationTargetException
import org.json.JSONObject
import java.util.ArrayDeque
import java.util.Locale

internal const val SAMSUNG_HEALTH_SENSOR_CAPABILITY_SOURCE = "samsung_health_sensor"
internal const val SAMSUNG_HEALTH_SENSOR_HEART_RATE_SOURCE = "samsung_health_sensor_hr"
internal const val SAMSUNG_HEALTH_SENSOR_HRV_SOURCE = "samsung_health_sensor_ibi"
internal const val SAMSUNG_HEALTH_SENSOR_EDA_SOURCE = "samsung_health_sensor_eda"

internal object SamsungHealthSensorPolicy {
    const val PERMISSION_READ_ADDITIONAL_HEALTH_DATA =
        "com.samsung.android.hardware.sensormanager.permission.READ_ADDITIONAL_HEALTH_DATA"

    fun isLikelySamsungDevice(
        manufacturer: String = Build.MANUFACTURER,
        brand: String = Build.BRAND,
        model: String = Build.MODEL
    ): Boolean {
        val haystack = listOf(manufacturer, brand, model)
            .joinToString(" ")
            .lowercase(Locale.US)
        return "samsung" in haystack || "galaxy watch" in haystack
    }

    fun coreHeartRatePermissions(sdkInt: Int, targetSdkInt: Int): List<String> {
        return if (sdkInt >= 36 && targetSdkInt >= 36) {
            listOf(HealthPermissionPolicy.PERMISSION_READ_HEART_RATE)
        } else {
            listOf(HealthPermissionPolicy.PERMISSION_BODY_SENSORS)
        }
    }

    fun advancedSensorPermissions(sdkInt: Int, targetSdkInt: Int): List<String> {
        return if (sdkInt >= 36 && targetSdkInt >= 36) {
            listOf(PERMISSION_READ_ADDITIONAL_HEALTH_DATA)
        } else {
            listOf(HealthPermissionPolicy.PERMISSION_BODY_SENSORS)
        }
    }

    fun optionalRuntimePermissions(sdkInt: Int, targetSdkInt: Int): List<String> {
        return (coreHeartRatePermissions(sdkInt, targetSdkInt) + advancedSensorPermissions(sdkInt, targetSdkInt))
            .distinct()
    }
}

internal data class SamsungHealthSensorConnectionFailure(
    val errorCode: Int?,
    val errorName: String?,
    val resolutionAvailable: Boolean?,
    val detail: String
) {
    val summary: String
        get() = buildList {
            add(errorName ?: "connection_failed")
            resolutionAvailable?.let { add("resolution_available=$it") }
            if (detail.isNotBlank() && detail != errorName) add(detail)
        }.joinToString("; ")

    companion object {
        fun from(exception: Any?): SamsungHealthSensorConnectionFailure {
            val code = exception.invokeInt("getErrorCode")
            val resolution = exception.invokeBoolean("hasResolution")
            val name = when (code) {
                PACKAGE_NOT_INSTALLED -> "health_platform_package_not_installed"
                OLD_PLATFORM_VERSION -> "health_platform_old_version"
                null -> "health_platform_connection_failed"
                else -> "health_platform_error_$code"
            }
            val detail = exception?.toString()?.takeIf { it.isNotBlank() } ?: "connection failed"
            return SamsungHealthSensorConnectionFailure(
                errorCode = code,
                errorName = name,
                resolutionAvailable = resolution ?: false,
                detail = detail
            )
        }

        fun connectionEnded(): SamsungHealthSensorConnectionFailure =
            SamsungHealthSensorConnectionFailure(
                errorCode = null,
                errorName = "health_platform_connection_ended",
                resolutionAvailable = false,
                detail = "connection ended"
            )

        // Samsung HealthTrackerException documents these resolution-oriented connection codes.
        private const val PACKAGE_NOT_INSTALLED = 0
        private const val OLD_PLATFORM_VERSION = 1
    }
}

internal data class SamsungHealthSensorTrackerRuntimeError(
    val trackerType: String,
    val errorCode: Int?,
    val errorName: String?,
    val detail: String
) {
    val summary: String
        get() = buildList {
            add(errorName ?: "tracker_error")
            if (detail.isNotBlank() && detail != errorName) add(detail)
        }.joinToString("; ")

    companion object {
        fun from(trackerType: String, args: List<Any?>): SamsungHealthSensorTrackerRuntimeError {
            val errorObject = args.firstOrNull()
            val code = errorObject.invokeInt("getErrorCode")
            val name = code?.let { "tracker_error_$it" }
            val detail = args
                .filterNotNull()
                .joinToString("; ") { it.toString() }
                .ifBlank { "tracker error" }
            return SamsungHealthSensorTrackerRuntimeError(
                trackerType = trackerType,
                errorCode = code,
                errorName = name,
                detail = detail
            )
        }
    }
}

internal sealed class SamsungIbiHrvResult {
    data class Accepted(
        val atMs: Long,
        val estimate: HrvRmssdEstimate
    ) : SamsungIbiHrvResult()

    data class Rejected(
        val atMs: Long,
        val reason: String,
        val windowQuality: HrvWindowQuality
    ) : SamsungIbiHrvResult()
}

internal data class SamsungHealthSensorTimestamp(
    val rawTimestamp: Long,
    val atMs: Long,
    val mode: String
)

internal data class SamsungHealthRecoverySnapshot(
    val failureCount: Int,
    val nextRetryAtMs: Long,
    val permanentFailureReason: String?,
    val lastFailureRootError: String?,
    val lastFailureMessage: String?,
    val lastFailurePermanent: Boolean?
)

internal fun samsungHealthRootCause(error: Throwable): Throwable {
    var current = error
    val seen = mutableSetOf<Throwable>()
    while (current !in seen) {
        seen += current
        val next = when (current) {
            is InvocationTargetException -> current.targetException ?: current.cause
            else -> current.cause
        } ?: break
        current = next
    }
    return current
}

internal fun samsungHealthFailureIsPermanent(error: Throwable): Boolean {
    val root = samsungHealthRootCause(error)
    val message = root.message.orEmpty().lowercase(Locale.US)
    return root is SecurityException ||
        root is ClassNotFoundException ||
        root is NoSuchMethodException ||
        root is NoSuchFieldException ||
        "unsupported" in message ||
        "permission" in message
}

internal fun samsungHealthRetryDelayMs(failureCount: Int): Long = when (failureCount.coerceAtLeast(1)) {
    1 -> 5 * 60 * 1000L
    2 -> 15 * 60 * 1000L
    3 -> 30 * 60 * 1000L
    else -> 60 * 60 * 1000L
}

internal object SamsungHeartRateContinuousCapturePolicy {
    fun captureReason(hasIbiPacket: Boolean, diagnosticDue: Boolean): String? {
        return when {
            hasIbiPacket && diagnosticDue -> "diagnostic_ibi_packet"
            diagnosticDue -> "diagnostic"
            else -> null
        }
    }
}

internal object SamsungHealthSensorTimestampNormalizer {
    private const val MIN_PLAUSIBLE_EPOCH_MS = 1_577_836_800_000L
    private const val FUTURE_TOLERANCE_MS = 5 * 60 * 1000L
    private const val MONOTONIC_TOLERANCE_MS = 10 * 60 * 1000L
    private const val MIN_SCALED_TIMESTAMP_AFTER_EPOCH_COLLISION = 10_000_000_000_000L

    fun normalize(rawTimestamp: Long, nowMs: Long, elapsedRealtimeMs: Long): SamsungHealthSensorTimestamp {
        if (rawTimestamp <= 0L) {
            return SamsungHealthSensorTimestamp(rawTimestamp, rawTimestamp, "missing")
        }
        if (rawTimestamp in MIN_PLAUSIBLE_EPOCH_MS..nowMs + FUTURE_TOLERANCE_MS) {
            return SamsungHealthSensorTimestamp(rawTimestamp, rawTimestamp, "epoch_ms")
        }

        val canBeScaledTimestamp =
            rawTimestamp < MIN_PLAUSIBLE_EPOCH_MS ||
                rawTimestamp >= MIN_SCALED_TIMESTAMP_AFTER_EPOCH_COLLISION

        monotonicCandidate(rawTimestamp, elapsedRealtimeMs, unitDivisor = 1L)?.let { monotonicMs ->
            return SamsungHealthSensorTimestamp(
                rawTimestamp = rawTimestamp,
                atMs = wallTimeFromMonotonic(monotonicMs, nowMs, elapsedRealtimeMs),
                mode = "elapsed_realtime_ms"
            )
        }
        if (canBeScaledTimestamp) {
            monotonicCandidate(rawTimestamp, elapsedRealtimeMs, unitDivisor = 1_000L)?.let { monotonicMs ->
                return SamsungHealthSensorTimestamp(
                    rawTimestamp = rawTimestamp,
                    atMs = wallTimeFromMonotonic(monotonicMs, nowMs, elapsedRealtimeMs),
                    mode = "elapsed_realtime_us"
                )
            }
            monotonicCandidate(rawTimestamp, elapsedRealtimeMs, unitDivisor = 1_000_000L)?.let { monotonicMs ->
                return SamsungHealthSensorTimestamp(
                    rawTimestamp = rawTimestamp,
                    atMs = wallTimeFromMonotonic(monotonicMs, nowMs, elapsedRealtimeMs),
                    mode = "elapsed_realtime_ns"
                )
            }
        }

        return if (rawTimestamp >= MIN_PLAUSIBLE_EPOCH_MS) {
            SamsungHealthSensorTimestamp(rawTimestamp, rawTimestamp, "epoch_ms_out_of_range")
        } else {
            SamsungHealthSensorTimestamp(rawTimestamp, rawTimestamp, "unrecognized")
        }
    }

    private fun monotonicCandidate(rawTimestamp: Long, elapsedRealtimeMs: Long, unitDivisor: Long): Long? {
        val candidateMs = rawTimestamp / unitDivisor
        if (candidateMs <= 0L) return null
        if (candidateMs > elapsedRealtimeMs + MONOTONIC_TOLERANCE_MS) return null
        return candidateMs
    }

    private fun wallTimeFromMonotonic(monotonicMs: Long, nowMs: Long, elapsedRealtimeMs: Long): Long {
        val ageMs = (elapsedRealtimeMs - monotonicMs).coerceAtLeast(0L)
        return nowMs - ageMs
    }
}

private data class SamsungTrackerStartResult(
    val trackerType: String,
    val started: Boolean,
    val error: String? = null
)

internal class SamsungIbiHrvAccumulator(
    private val maxRrIntervals: Int = MAX_RR_INTERVALS,
    private val minRrIntervalsForHrv: Int = MIN_RR_INTERVALS_FOR_HRV,
    private val hrvEmitIntervalMs: Long = HRV_EMIT_INTERVAL_MS,
    private val rejectedWindowEmitIntervalMs: Long = HRV_REJECTED_WINDOW_EMIT_INTERVAL_MS,
    private val resetRejectionEmitIntervalMs: Long = HRV_RESET_REJECTION_EMIT_INTERVAL_MS,
    private val rrGapResetMs: Long = RR_GAP_RESET_MS
) {
    private val rrIntervals = ArrayDeque<RrIntervalSample>()
    private var lastDataPointAtMs = 0L
    private var lastRrEndAtMs = 0L
    private var lastHrvEmitAtMs = -hrvEmitIntervalMs
    private var lastWindowRejectionAtMs = -rejectedWindowEmitIntervalMs
    private var lastResetRejectionAtMs = -resetRejectionEmitIntervalMs
    private var sparseGapCarrySamples: List<RrIntervalSample> = emptyList()

    fun onIbiList(ibiMs: List<Int>, status: List<Int>, atMs: Long): SamsungIbiHrvResult? {
        if (ibiMs.isEmpty()) return null
        if (atMs <= 0L) return resetWithRejection("missing_timestamp", atMs, atMs)
        if (lastDataPointAtMs > 0L && atMs < lastDataPointAtMs) {
            return resetWithRejection("non_monotonic_timestamp", atMs, atMs)
        }

        val intervals = ibiMs
            .mapIndexed { index, value ->
                val confidence = if ((status.getOrNull(index) ?: 0) == 0) 1.0 else 0.0
                value to confidence
            }
            .filter { (value, _) -> value > 0 }
        if (intervals.isEmpty()) return null

        var cursor = atMs - intervals.sumOf { it.first.toLong() }
        val packetSamples = ArrayList<RrIntervalSample>(intervals.size)
        var resetResult: SamsungIbiHrvResult.Rejected? = null
        var acceptedBeforeReset: SamsungIbiHrvResult.Accepted? = null
        var sparseGapCarryCandidate: List<RrIntervalSample> = emptyList()
        for ((intervalMs, confidence) in intervals) {
            val naturalStartAtMs = cursor
            val naturalEndAtMs = cursor + intervalMs
            cursor = naturalEndAtMs
            packetSamples += RrIntervalSample(
                intervalMs = intervalMs.toDouble(),
                confidence = confidence,
                startAtMs = naturalStartAtMs,
                endAtMs = naturalEndAtMs
            )
            if (lastRrEndAtMs > 0L && naturalEndAtMs <= lastRrEndAtMs) continue
            if (lastRrEndAtMs > 0L && naturalStartAtMs < lastRrEndAtMs) continue
            val startAtMs = naturalEndAtMs - intervalMs
            if (lastRrEndAtMs > 0L && naturalStartAtMs - lastRrEndAtMs > rrGapResetMs) {
                val gapMs = naturalStartAtMs - lastRrEndAtMs
                hrvEstimateFromSamples(rrIntervals.toList())?.let { estimate ->
                    acceptedBeforeReset = SamsungIbiHrvResult.Accepted(
                        atMs = estimate.windowEndMs.takeIf { it > 0L } ?: lastRrEndAtMs,
                        estimate = estimate
                    )
                }
                sparseGapCarryCandidate = if (gapMs <= RR_GAP_CARRY_MAX_MS) {
                    cleanCarrySamples(rrIntervals.toList())
                } else {
                    sparseGapCarrySamples = emptyList()
                    emptyList()
                }
                resetResult = resetWithRejection(
                    "sensor_gap_reset",
                    naturalEndAtMs,
                    naturalEndAtMs,
                    emitRejection = acceptedBeforeReset != null || gapMs > RR_GAP_CARRY_MAX_MS
                )
            }
            rrIntervals.addLast(
                RrIntervalSample(
                    intervalMs = intervalMs.toDouble(),
                    confidence = confidence,
                    startAtMs = startAtMs,
                    endAtMs = naturalEndAtMs
                )
            )
            lastRrEndAtMs = naturalEndAtMs
            while (rrIntervals.size > maxRrIntervals) rrIntervals.removeFirst()
        }
        lastDataPointAtMs = atMs

        val samples = rrIntervals.toList()
        val estimate = if (rrIntervals.size >= minRrIntervalsForHrv) {
            HealthMetricsMath.hrvRmssdEstimateFromSamples(samples)
                ?: HealthMetricsMath.hrvRmssdEstimateFromCleanSamples(samples)
        } else {
            null
        } ?: HealthMetricsMath.samsungIbiPacketHrvEstimateFromSamples(samples)
            ?: HealthMetricsMath.samsungIbiPacketHrvEstimateFromSamples(packetSamples)
            ?: sparseGapPacketEstimate(
                carrySamples = sparseGapCarryCandidate,
                packetSamples = packetSamples,
                atMs = atMs
            )
        if (estimate != null) {
            if (atMs - lastHrvEmitAtMs < hrvEmitIntervalMs) return null
            lastHrvEmitAtMs = atMs
            sparseGapCarrySamples = cleanCarrySamples(samples)
            return SamsungIbiHrvResult.Accepted(atMs = estimate.windowEndMs.takeIf { it > 0L } ?: atMs, estimate = estimate)
        }
        acceptedBeforeReset?.let { accepted ->
            if (atMs - lastHrvEmitAtMs < hrvEmitIntervalMs) return null
            lastHrvEmitAtMs = atMs
            sparseGapCarrySamples = cleanCarrySamples(samples)
            return accepted
        }

        sparseGapCarrySamples = cleanCarrySamples(samples)
        if (rrIntervals.size < minRrIntervalsForHrv) return resetResult

        if (atMs - lastWindowRejectionAtMs < rejectedWindowEmitIntervalMs) return null
        lastWindowRejectionAtMs = atMs
        val windowQuality = HealthMetricsMath.hrvWindowQuality(samples)
        return SamsungIbiHrvResult.Rejected(
            atMs = windowQuality.windowEndMs.takeIf { it > 0L } ?: atMs,
            reason = windowQuality.rejectionReason ?: "unusable_window",
            windowQuality = windowQuality
        )
    }

    fun reset() {
        rrIntervals.clear()
        lastDataPointAtMs = 0L
        lastRrEndAtMs = 0L
        lastHrvEmitAtMs = -hrvEmitIntervalMs
        lastWindowRejectionAtMs = -rejectedWindowEmitIntervalMs
        lastResetRejectionAtMs = -resetRejectionEmitIntervalMs
        sparseGapCarrySamples = emptyList()
    }

    private fun resetWithRejection(
        reason: String,
        atMs: Long,
        throttleAtMs: Long,
        emitRejection: Boolean = true
    ): SamsungIbiHrvResult.Rejected? {
        val samples = rrIntervals.toList()
        rrIntervals.clear()
        lastRrEndAtMs = 0L
        lastHrvEmitAtMs = throttleAtMs - hrvEmitIntervalMs
        if (!emitRejection) return null
        if (throttleAtMs - lastResetRejectionAtMs < resetRejectionEmitIntervalMs) return null
        lastResetRejectionAtMs = throttleAtMs
        return SamsungIbiHrvResult.Rejected(
            atMs = atMs,
            reason = reason,
            windowQuality = HealthMetricsMath.hrvWindowQuality(samples).copy(rejectionReason = reason)
        )
    }

    private fun hrvEstimateFromSamples(samples: List<RrIntervalSample>): HrvRmssdEstimate? {
        return HealthMetricsMath.hrvRmssdEstimateFromSamples(samples)
            ?: HealthMetricsMath.hrvRmssdEstimateFromCleanSamples(samples)
            ?: HealthMetricsMath.samsungIbiPacketHrvEstimateFromSamples(samples)
    }

    private fun cleanCarrySamples(samples: List<RrIntervalSample>): List<RrIntervalSample> {
        return HealthMetricsMath.cleanedRrIntervalSamples(samples)
            .takeLast(RR_GAP_CARRY_MAX_RR)
    }

    private fun sparseGapPacketEstimate(
        carrySamples: List<RrIntervalSample>,
        packetSamples: List<RrIntervalSample>,
        atMs: Long
    ): HrvRmssdEstimate? {
        val combined = (carrySamples + HealthMetricsMath.cleanedRrIntervalSamples(packetSamples))
            .takeLast(RR_GAP_CARRY_MAX_RR)
        if (combined.isEmpty()) return null
        var cursor = atMs - combined.sumOf { it.intervalMs.toLong() }
        val syntheticContiguous = combined.map { sample ->
            val startAtMs = cursor
            val endAtMs = cursor + sample.intervalMs.toLong()
            cursor = endAtMs
            sample.copy(startAtMs = startAtMs, endAtMs = endAtMs)
        }
        return HealthMetricsMath.samsungIbiPacketHrvEstimateFromSamples(syntheticContiguous)
    }

    companion object {
        private const val MAX_RR_INTERVALS = 240
        private const val MIN_RR_INTERVALS_FOR_HRV = 24
        private const val HRV_EMIT_INTERVAL_MS =
            RecorderBatteryLifePolicy.SAMSUNG_HEART_RATE_CONTINUOUS_HRV_EMIT_INTERVAL_MS
        private const val HRV_REJECTED_WINDOW_EMIT_INTERVAL_MS =
            RecorderBatteryLifePolicy.SAMSUNG_HEART_RATE_CONTINUOUS_HRV_EMIT_INTERVAL_MS
        private const val HRV_RESET_REJECTION_EMIT_INTERVAL_MS =
            RecorderBatteryLifePolicy.SAMSUNG_HEART_RATE_CONTINUOUS_HRV_EMIT_INTERVAL_MS
        private const val RR_GAP_RESET_MS = 2_000L
        private const val RR_GAP_CARRY_MAX_MS = 90_000L
        private const val RR_GAP_CARRY_MAX_RR = 18
    }
}

internal class SamsungHealthSensorTracker(
    private val context: Context,
    private val store: HealthMetricsStore
) {
    private val ibiAccumulator = SamsungIbiHrvAccumulator()
    private var trackingService: Any? = null
    private var heartRateTracker: Any? = null
    private var edaTracker: Any? = null
    private var heartRateListener: Any? = null
    private var edaListener: Any? = null
    private var knownTrackerTypes: List<String> = emptyList()
    private var running = false
    private var diagnosticsOnly = false
    private var heartRateTrackingEnabled = false
    private var edaTrackingEnabled = false
    private var heartRateContinuousSamplesSeen = 0L
    private var heartRateContinuousIbiSamplesSeen = 0L
    private var lastHeartRateContinuousDiagnosticAtMs =
        -RecorderBatteryLifePolicy.SAMSUNG_HEART_RATE_CONTINUOUS_DIAGNOSTIC_INTERVAL_MS
    private var lastHeartRateContinuousAvailabilityAtMs =
        -RecorderBatteryLifePolicy.SAMSUNG_HEART_RATE_CONTINUOUS_DIAGNOSTIC_INTERVAL_MS
    private var lastHeartRateContinuousHrvAcceptedAtMs = 0L
    private var retryFailureCount = 0
    private var nextRetryAtMs = 0L
    private var permanentFailureReason: String? = null
    private var lastFailureRootError: String? = null
    private var lastFailureMessage: String? = null
    private var lastFailurePermanent: Boolean? = null
    private val retryHandler = Handler(Looper.getMainLooper())
    private val retryRunnable = object : Runnable {
        override fun run() {
            if (permanentFailureReason != null) return
            val remaining = nextRetryAtMs - System.currentTimeMillis()
            if (remaining > 0L) {
                retryHandler.postDelayed(this, remaining)
                return
            }
            stop(cancelRetry = false)
            start(
                diagnosticsOnly = diagnosticsOnly,
                heartRateTrackingEnabled = heartRateTrackingEnabled,
                edaTrackingEnabled = edaTrackingEnabled
            )
        }
    }

    fun recoverySnapshot(): SamsungHealthRecoverySnapshot = SamsungHealthRecoverySnapshot(
        failureCount = retryFailureCount,
        nextRetryAtMs = nextRetryAtMs,
        permanentFailureReason = permanentFailureReason,
        lastFailureRootError = lastFailureRootError,
        lastFailureMessage = lastFailureMessage,
        lastFailurePermanent = lastFailurePermanent
    )

    fun shouldProbeForDiagnostics(): Boolean = shouldProbe()

    fun appendUnsupportedDeviceSnapshot() {
        if (shouldProbe()) return
        appendSnapshot(
            sdkAvailable = false,
            connected = false,
            error = "not_samsung_device"
        )
    }

    fun canTrackVitals(): Boolean {
        return shouldProbe() && SamsungReflectionClasses.isSdkPresent() && missingPermissions(
            SamsungHealthSensorPolicy.coreHeartRatePermissions(
                Build.VERSION.SDK_INT,
                context.applicationInfo.targetSdkVersion
            )
        ).isEmpty()
    }

    fun appendStoppedByPolicySnapshot(reason: String) {
        if (!shouldProbe()) return
        val safeReason = reason.ifBlank { "policy_stopped" }
        appendSnapshot(
            sdkAvailable = SamsungReflectionClasses.isSdkPresent(),
            connected = false,
            trackerTypes = knownTrackerTypes,
            startedTrackerTypes = emptyList(),
            trackerStartErrors = listOf("continuous trackers stopped by policy: $safeReason"),
            error = safeReason
        )
    }

    fun start(
        diagnosticsOnly: Boolean = false,
        heartRateTrackingEnabled: Boolean = !diagnosticsOnly,
        edaTrackingEnabled: Boolean = !diagnosticsOnly
    ) {
        this.diagnosticsOnly = diagnosticsOnly
        this.heartRateTrackingEnabled = heartRateTrackingEnabled
        this.edaTrackingEnabled = edaTrackingEnabled
        val nowMs = System.currentTimeMillis()
        if (permanentFailureReason != null || nowMs < nextRetryAtMs) return
        if (running) {
            startMissingTrackersIfConnected()
            return
        }
        if (!shouldProbe()) return
        running = true

        val classes = SamsungReflectionClasses.load()
        if (classes == null) {
            val reason = "samsung-health-sensor-api.aar missing"
            appendHeartRateTrackerUnavailable(reason)
            appendEdaTrackerUnavailable(reason)
            appendSnapshot(
                sdkAvailable = false,
                connected = false,
                error = reason
            )
            scheduleRetry(ClassNotFoundException(reason))
            running = false
            return
        }

        val missingCore = missingPermissions(
            SamsungHealthSensorPolicy.coreHeartRatePermissions(Build.VERSION.SDK_INT, context.applicationInfo.targetSdkVersion)
        )
        if (missingCore.isNotEmpty()) {
            val reason = missingCore.joinToString() + " missing"
            appendHeartRateTrackerUnavailable(reason)
            appendEdaTrackerUnavailable(reason)
            appendSnapshot(
                sdkAvailable = true,
                connected = false,
                error = reason
            )
            scheduleRetry(SecurityException(reason))
            running = false
            return
        }

        try {
            val connectionListener = Proxy.newProxyInstance(
                classes.connectionListenerClass.classLoader,
                arrayOf(classes.connectionListenerClass)
            ) { _, method, args ->
                when (method.name) {
                    "onConnectionSuccess" -> {
                        AppLog.i(TAG, "Samsung Health Sensor platform connected")
                        startConnectedTrackers(classes)
                    }
                    "onConnectionEnded" -> {
                        AppLog.w(TAG, "Samsung Health Sensor platform connection ended")
                        val reason = "connection ended"
                        val failure = SamsungHealthSensorConnectionFailure.connectionEnded()
                        appendHeartRateTrackerUnavailable(reason)
                        appendEdaTrackerUnavailable(reason)
                        appendSnapshot(
                            sdkAvailable = true,
                            connected = false,
                            error = reason,
                            connectionFailure = failure
                        )
                        scheduleRetry(IllegalStateException(reason))
                        running = false
                    }
                    "onConnectionFailed" -> {
                        val failure = SamsungHealthSensorConnectionFailure.from(args?.firstOrNull())
                        AppLog.w(TAG, "Samsung Health Sensor platform connection failed: ${failure.summary}")
                        appendHeartRateTrackerUnavailable(failure.summary)
                        appendEdaTrackerUnavailable(failure.summary)
                        appendSnapshot(
                            sdkAvailable = true,
                            connected = false,
                            error = failure.summary,
                            connectionFailure = failure
                        )
                        scheduleRetry(IllegalStateException(failure.summary))
                        running = false
                    }
                }
                null
            }
            trackingService = classes.healthTrackingServiceClass
                .getConstructor(classes.connectionListenerClass, Context::class.java)
                .newInstance(connectionListener, context.applicationContext)
            classes.healthTrackingServiceClass.getMethod("connectService").invoke(trackingService)
        } catch (e: Exception) {
            val root = samsungHealthRootCause(e)
            AppLog.e(TAG, "Samsung Health Sensor start failed (${root.javaClass.simpleName})", root)
            val reason = root.message ?: root.javaClass.simpleName
            appendHeartRateTrackerUnavailable(reason)
            appendEdaTrackerUnavailable(reason)
            appendSnapshot(sdkAvailable = true, connected = false, error = reason)
            scheduleRetry(root)
            running = false
        }
    }

    fun restart(
        diagnosticsOnly: Boolean,
        heartRateTrackingEnabled: Boolean,
        edaTrackingEnabled: Boolean
    ) {
        if (permanentFailureReason != null || System.currentTimeMillis() < nextRetryAtMs) return
        stop()
        start(
            diagnosticsOnly = diagnosticsOnly,
            heartRateTrackingEnabled = heartRateTrackingEnabled,
            edaTrackingEnabled = edaTrackingEnabled
        )
    }

    fun resetRetryBackoff(reason: String) {
        val hadFailure = retryFailureCount > 0 || permanentFailureReason != null
        retryFailureCount = 0
        nextRetryAtMs = 0L
        permanentFailureReason = null
        lastFailureRootError = null
        lastFailureMessage = null
        lastFailurePermanent = null
        retryHandler.removeCallbacks(retryRunnable)
        if (hadFailure) {
            AppLog.recordEvidence("samsung_health_retry_reset", JSONObject().put("reason", reason))
        }
    }

    fun stop(cancelRetry: Boolean = true) {
        if (cancelRetry) retryHandler.removeCallbacks(retryRunnable)
        if (!running && trackingService == null) return
        unsetTrackerListener(heartRateTracker)
        unsetTrackerListener(edaTracker)
        heartRateTracker = null
        edaTracker = null
        heartRateListener = null
        edaListener = null
        ibiAccumulator.reset()
        resetHeartRateContinuousDiagnostics()
        try {
            trackingService?.javaClass?.getMethod("disconnectService")?.invoke(trackingService)
        } catch (e: Exception) {
            AppLog.d(TAG, "Samsung Health Sensor disconnect skipped: ${e.message}")
        } finally {
            trackingService = null
            running = false
        }
    }

    private fun startMissingTrackersIfConnected() {
        val service = trackingService ?: return
        val classes = SamsungReflectionClasses.load() ?: return
        startConnectedTrackers(classes, service)
    }

    private fun startConnectedTrackers(classes: SamsungReflectionClasses) {
        val service = trackingService ?: return
        startConnectedTrackers(classes, service)
    }

    private fun startConnectedTrackers(classes: SamsungReflectionClasses, service: Any) {
        val trackerTypes = try {
            val capability = classes.healthTrackingServiceClass.getMethod("getTrackingCapability").invoke(service)
            @Suppress("UNCHECKED_CAST")
            (capability?.javaClass?.getMethod("getSupportHealthTrackerTypes")?.invoke(capability) as? List<Any>)
                ?.mapNotNull { (it as? Enum<*>)?.name }
                .orEmpty()
        } catch (e: Exception) {
            val root = samsungHealthRootCause(e)
            AppLog.e(TAG, "Samsung Health Sensor capability check failed (${root.javaClass.simpleName})", root)
            val reason = root.message ?: root.javaClass.simpleName
            appendHeartRateTrackerUnavailable(reason)
            appendEdaTrackerUnavailable(reason)
            appendSnapshot(sdkAvailable = true, connected = true, error = reason)
            scheduleRetry(root)
            stop(cancelRetry = false)
            return
        }

        val startResults = mutableListOf<SamsungTrackerStartResult>()
        knownTrackerTypes = trackerTypes
        if (diagnosticsOnly || (!heartRateTrackingEnabled && !edaTrackingEnabled)) {
            val reason = "disabled by 16h battery policy"
            appendHeartRateTrackerUnavailable(reason)
            appendEdaTrackerUnavailable(reason)
            appendSnapshot(
                sdkAvailable = true,
                connected = true,
                trackerTypes = trackerTypes,
                trackerStartErrors = listOf("continuous trackers disabled by 16h battery policy")
            )
            stop()
            return
        }
        if (TRACKER_HEART_RATE_CONTINUOUS in trackerTypes) {
            startResults += if (!heartRateTrackingEnabled) {
                appendHeartRateTrackerUnavailable("disabled by 16h battery policy")
                SamsungTrackerStartResult(
                    TRACKER_HEART_RATE_CONTINUOUS,
                    started = false,
                    error = "HEART_RATE_CONTINUOUS disabled by policy"
                )
            } else if (heartRateTracker == null) {
                startHeartRateTracker(classes, service)
            } else {
                SamsungTrackerStartResult(TRACKER_HEART_RATE_CONTINUOUS, started = true)
            }
        } else {
            appendHeartRateTrackerUnavailable("$TRACKER_HEART_RATE_CONTINUOUS unsupported")
        }
        if (TRACKER_EDA_CONTINUOUS in trackerTypes) {
            startResults += when {
                !edaTrackingEnabled -> {
                    appendEdaTrackerUnavailable("disabled by 16h battery policy")
                    SamsungTrackerStartResult(
                        TRACKER_EDA_CONTINUOUS,
                        started = false,
                        error = "EDA_CONTINUOUS disabled by policy"
                    )
                }
                edaTracker != null -> SamsungTrackerStartResult(TRACKER_EDA_CONTINUOUS, started = true)
                missingAdvancedPermissions().isEmpty() -> startEdaTracker(classes, service)
                else -> {
                    val missing = missingAdvancedPermissions().joinToString()
                    appendEdaTrackerUnavailable("$missing missing")
                    SamsungTrackerStartResult(TRACKER_EDA_CONTINUOUS, started = false, error = "$missing missing")
                }
            }
        } else {
            appendEdaTrackerUnavailable("$TRACKER_EDA_CONTINUOUS unsupported")
        }

        appendSnapshot(
            sdkAvailable = true,
            connected = true,
            trackerTypes = trackerTypes,
            startedTrackerTypes = startResults.filter { it.started }.map { it.trackerType },
            trackerStartErrors = startResults.mapNotNull { result ->
                result.error?.takeIf { it.isNotBlank() }?.let { "${result.trackerType}: $it" }
            }
        )
    }

    private fun startHeartRateTracker(classes: SamsungReflectionClasses, service: Any): SamsungTrackerStartResult {
        try {
            val missingKeys = classes.missingHeartRateContinuousKeys()
            if (missingKeys.isNotEmpty()) {
                val error = "missing value keys: ${missingKeys.joinToString()}"
                appendHeartRateTrackerUnavailable(error)
                return SamsungTrackerStartResult(
                    "HEART_RATE_CONTINUOUS",
                    started = false,
                    error = error
                )
            }
            val trackerType = classes.trackerType(TRACKER_HEART_RATE_CONTINUOUS)
            if (trackerType == null) {
                val error = "tracker enum missing"
                appendHeartRateTrackerUnavailable(error)
                return SamsungTrackerStartResult(
                    TRACKER_HEART_RATE_CONTINUOUS,
                    started = false,
                    error = error
                )
            }
            val tracker = classes.healthTrackingServiceClass
                .getMethod("getHealthTracker", classes.healthTrackerTypeClass)
                .invoke(service, trackerType)
            val listener = trackerListener(classes, TRACKER_HEART_RATE_CONTINUOUS) { dataPoints ->
                handleHeartRateData(classes, dataPoints)
            }
            tracker.javaClass.getMethod("setEventListener", classes.trackerEventListenerClass).invoke(tracker, listener)
            heartRateTracker = tracker
            heartRateListener = listener
            AppLog.i(TAG, "Samsung HEART_RATE_CONTINUOUS tracker started")
            return SamsungTrackerStartResult(TRACKER_HEART_RATE_CONTINUOUS, started = true)
        } catch (e: Exception) {
            AppLog.e(TAG, "Samsung HEART_RATE_CONTINUOUS start failed", e)
            val error = e.message ?: e.javaClass.simpleName
            appendHeartRateTrackerUnavailable(error)
            return SamsungTrackerStartResult(
                trackerType = TRACKER_HEART_RATE_CONTINUOUS,
                started = false,
                error = error
            )
        }
    }

    private fun startEdaTracker(classes: SamsungReflectionClasses, service: Any): SamsungTrackerStartResult {
        try {
            val missingKeys = classes.missingEdaContinuousKeys()
            if (missingKeys.isNotEmpty()) {
                val error = "missing value keys: ${missingKeys.joinToString()}"
                appendEdaTrackerUnavailable(error)
                return SamsungTrackerStartResult(
                    "EDA_CONTINUOUS",
                    started = false,
                    error = error
                )
            }
            val trackerType = classes.trackerType(TRACKER_EDA_CONTINUOUS)
            if (trackerType == null) {
                val error = "tracker enum missing"
                appendEdaTrackerUnavailable(error)
                return SamsungTrackerStartResult(
                    TRACKER_EDA_CONTINUOUS,
                    started = false,
                    error = error
                )
            }
            val tracker = classes.healthTrackingServiceClass
                .getMethod("getHealthTracker", classes.healthTrackerTypeClass)
                .invoke(service, trackerType)
            val listener = trackerListener(classes, TRACKER_EDA_CONTINUOUS) { dataPoints ->
                handleEdaData(classes, dataPoints)
            }
            tracker.javaClass.getMethod("setEventListener", classes.trackerEventListenerClass).invoke(tracker, listener)
            edaTracker = tracker
            edaListener = listener
            store.appendAvailability("eda", false, SAMSUNG_HEALTH_SENSOR_EDA_SOURCE, "waiting for EDA samples")
            AppLog.i(TAG, "Samsung EDA_CONTINUOUS tracker started")
            return SamsungTrackerStartResult("EDA_CONTINUOUS", started = true)
        } catch (e: Exception) {
            AppLog.e(TAG, "Samsung EDA_CONTINUOUS start failed", e)
            val error = e.message ?: e.javaClass.simpleName
            appendEdaTrackerUnavailable(error)
            return SamsungTrackerStartResult(
                trackerType = TRACKER_EDA_CONTINUOUS,
                started = false,
                error = error
            )
        }
    }

    private fun trackerListener(
        classes: SamsungReflectionClasses,
        trackerType: String,
        onData: (List<Any>) -> Unit
    ): Any {
        return Proxy.newProxyInstance(
            classes.trackerEventListenerClass.classLoader,
            arrayOf(classes.trackerEventListenerClass)
        ) { _, method, args ->
            when (method.name) {
                "onDataReceived" -> {
                    @Suppress("UNCHECKED_CAST")
                    onData((args?.firstOrNull() as? List<Any>).orEmpty())
                }
                "onFlushCompleted" -> AppLog.d(TAG, "Samsung tracker flush completed")
                "onError" -> handleTrackerError(trackerType, args.orEmpty().toList())
            }
            null
        }
    }

    private fun handleTrackerError(trackerType: String, args: List<Any?>) {
        val error = SamsungHealthSensorTrackerRuntimeError.from(trackerType, args)
        val summary = error.summary
        AppLog.w(TAG, "Samsung $trackerType tracker error: $summary")
        when (trackerType) {
            TRACKER_HEART_RATE_CONTINUOUS -> {
                unsetTrackerListener(heartRateTracker)
                heartRateTracker = null
                heartRateListener = null
                ibiAccumulator.reset()
                resetHeartRateContinuousDiagnostics()
                appendHeartRateTrackerUnavailable(summary)
            }
            TRACKER_EDA_CONTINUOUS -> {
                unsetTrackerListener(edaTracker)
                edaTracker = null
                edaListener = null
                appendEdaTrackerUnavailable(summary)
            }
        }
        appendSnapshot(
            sdkAvailable = true,
            connected = trackingService != null,
            trackerTypes = knownTrackerTypes,
            startedTrackerTypes = startedTrackerTypesSnapshot(),
            trackerStartErrors = listOf("$trackerType: $summary"),
            error = "$trackerType: $summary"
        )
    }

    private fun appendHeartRateTrackerUnavailable(reason: String) {
        store.appendAvailability("heart_rate", false, SAMSUNG_HEALTH_SENSOR_HEART_RATE_SOURCE, reason)
        store.appendAvailability("hrv_rmssd", false, SAMSUNG_HEALTH_SENSOR_HRV_SOURCE, reason)
    }

    private fun appendEdaTrackerUnavailable(reason: String) {
        store.appendAvailability("eda", false, SAMSUNG_HEALTH_SENSOR_EDA_SOURCE, reason)
    }

    private fun startedTrackerTypesSnapshot(): List<String> {
        return buildList {
            if (heartRateTracker != null) add(TRACKER_HEART_RATE_CONTINUOUS)
            if (edaTracker != null) add(TRACKER_EDA_CONTINUOUS)
        }
    }

    private fun handleHeartRateData(classes: SamsungReflectionClasses, dataPoints: List<Any>) {
        if (dataPoints.isNotEmpty()) {
            // Vendor connection/capability callbacks are not proof of a usable stream. Reset only
            // after real sensor data arrives so 5/15/30/60-minute backoff can actually progress.
            resetRetryBackoff("verified-heart-rate-data")
        }
        val nowMs = System.currentTimeMillis()
        val elapsedRealtimeMs = SystemClock.elapsedRealtime()
        dataPoints
            .map { point -> point to classes.normalizedTimestamp(point, nowMs, elapsedRealtimeMs) }
            .sortedBy { (_, timestamp) -> timestamp.atMs }
            .forEach { (point, timestamp) ->
                val atMs = timestamp.atMs
                val bpm = classes.value(point, classes.heartRateKey)?.asDouble()
                val hrStatus = classes.value(point, classes.heartRateStatusKey)?.asInt()
                val ibiList = classes.value(point, classes.ibiListKey).asIntList()
                val ibiStatusList = classes.value(point, classes.ibiStatusListKey).asIntList()
                appendHeartRateContinuousDiagnosticSample(
                    atMs = atMs,
                    rawTimestamp = timestamp.rawTimestamp,
                    timestampMode = timestamp.mode,
                    bpm = bpm,
                    hrStatus = hrStatus,
                    ibiList = ibiList,
                    ibiStatusList = ibiStatusList
                )
                appendHeartRateContinuousAvailability(
                    atMs = atMs,
                    hrStatus = hrStatus,
                    ibiList = ibiList,
                    ibiStatusList = ibiStatusList
                )
                if (bpm != null) {
                    store.appendHeartRate(
                        bpm = bpm,
                        source = SAMSUNG_HEALTH_SENSOR_HEART_RATE_SOURCE,
                        accuracy = samsungHeartRateStatusLabel(hrStatus),
                        atMs = atMs
                    )
                }
                when (val result = ibiAccumulator.onIbiList(ibiList, ibiStatusList, atMs)) {
                    null -> Unit
                    is SamsungIbiHrvResult.Accepted -> {
                        val estimate = result.estimate
                        lastHeartRateContinuousHrvAcceptedAtMs = result.atMs
                        store.appendHrvRmssd(
                            rmssdMs = estimate.rmssdMs,
                            rrCount = estimate.cleanRrCount,
                            source = SAMSUNG_HEALTH_SENSOR_HRV_SOURCE,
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
                    }
                    is SamsungIbiHrvResult.Rejected -> {
                        val q = result.windowQuality
                        store.appendRejectedHrvWindow(
                            source = SAMSUNG_HEALTH_SENSOR_HRV_SOURCE,
                            atMs = result.atMs,
                            cleanRrCount = q.cleanRrCount,
                            rawRrCount = q.rawRrCount,
                            rejectedRrCount = q.rejectedRrCount,
                            lowConfidenceRrCount = q.lowConfidenceRrCount,
                            windowMs = q.windowMs,
                            windowStartMs = q.windowStartMs,
                            windowEndMs = q.windowEndMs,
                            meanHeartRateBpm = q.meanHeartRateBpm,
                            quality = q.quality,
                            reason = result.reason
                        )
                    }
                }
            }
    }

    private fun appendHeartRateContinuousDiagnosticSample(
        atMs: Long,
        rawTimestamp: Long?,
        timestampMode: String?,
        bpm: Double?,
        hrStatus: Int?,
        ibiList: List<Int>,
        ibiStatusList: List<Int>
    ) {
        heartRateContinuousSamplesSeen += 1
        if (ibiList.isNotEmpty()) {
            heartRateContinuousIbiSamplesSeen += 1
        }
        val diagnosticAtMs = atMs.takeIf { it > 0L } ?: System.currentTimeMillis()
        val diagnosticDue =
            diagnosticAtMs - lastHeartRateContinuousDiagnosticAtMs >=
                RecorderBatteryLifePolicy.SAMSUNG_HEART_RATE_CONTINUOUS_DIAGNOSTIC_INTERVAL_MS
        val captureReason = SamsungHeartRateContinuousCapturePolicy.captureReason(
            hasIbiPacket = ibiList.isNotEmpty(),
            diagnosticDue = diagnosticDue
        ) ?: return
        lastHeartRateContinuousDiagnosticAtMs = diagnosticAtMs
        store.appendSamsungHeartRateContinuousSample(
            heartRateBpm = bpm,
            heartRateStatus = hrStatus,
            heartRateStatusLabel = samsungHeartRateStatusLabel(hrStatus),
            ibiMs = ibiList,
            ibiStatus = ibiStatusList,
            samplesSeen = heartRateContinuousSamplesSeen,
            ibiSamplesSeen = heartRateContinuousIbiSamplesSeen,
            atMs = diagnosticAtMs,
            captureReason = captureReason,
            rawTimestamp = rawTimestamp,
            timestampMode = timestampMode
        )
    }

    private fun appendHeartRateContinuousAvailability(
        atMs: Long,
        hrStatus: Int?,
        ibiList: List<Int>,
        ibiStatusList: List<Int>
    ) {
        val diagnosticAtMs = atMs.takeIf { it > 0L } ?: System.currentTimeMillis()
        if (
            diagnosticAtMs - lastHeartRateContinuousAvailabilityAtMs <
            RecorderBatteryLifePolicy.SAMSUNG_HEART_RATE_CONTINUOUS_DIAGNOSTIC_INTERVAL_MS
        ) {
            return
        }
        val recentAcceptedHrv = lastHeartRateContinuousHrvAcceptedAtMs > 0L &&
            diagnosticAtMs - lastHeartRateContinuousHrvAcceptedAtMs <
            2 * RecorderBatteryLifePolicy.SAMSUNG_HEART_RATE_CONTINUOUS_HRV_EMIT_INTERVAL_MS
        val reason = samsungHeartRateContinuousHrvAvailabilityReason(
            hrStatus = hrStatus,
            ibiList = ibiList,
            ibiStatusList = ibiStatusList,
            ibiSamplesSeen = heartRateContinuousIbiSamplesSeen,
            recentAcceptedHrv = recentAcceptedHrv
        ) ?: return
        lastHeartRateContinuousAvailabilityAtMs = diagnosticAtMs
        store.appendAvailability("hrv_rmssd", false, SAMSUNG_HEALTH_SENSOR_HRV_SOURCE, reason)
    }

    private fun resetHeartRateContinuousDiagnostics() {
        heartRateContinuousSamplesSeen = 0L
        heartRateContinuousIbiSamplesSeen = 0L
        lastHeartRateContinuousDiagnosticAtMs =
            -RecorderBatteryLifePolicy.SAMSUNG_HEART_RATE_CONTINUOUS_DIAGNOSTIC_INTERVAL_MS
        lastHeartRateContinuousAvailabilityAtMs =
            -RecorderBatteryLifePolicy.SAMSUNG_HEART_RATE_CONTINUOUS_DIAGNOSTIC_INTERVAL_MS
        lastHeartRateContinuousHrvAcceptedAtMs = 0L
    }

    private fun handleEdaData(classes: SamsungReflectionClasses, dataPoints: List<Any>) {
        val nowMs = System.currentTimeMillis()
        val elapsedRealtimeMs = SystemClock.elapsedRealtime()
        dataPoints
            .map { point -> point to classes.normalizedTimestamp(point, nowMs, elapsedRealtimeMs) }
            .sortedBy { (_, timestamp) -> timestamp.atMs }
            .forEach { (point, timestamp) ->
                store.appendEda(
                    skinConductanceUs = classes.value(point, classes.edaConductanceKey)?.asDouble(),
                    status = classes.value(point, classes.edaStatusKey)?.asInt(),
                    source = SAMSUNG_HEALTH_SENSOR_EDA_SOURCE,
                    atMs = timestamp.atMs,
                    rawTimestamp = timestamp.rawTimestamp,
                    timestampMode = timestamp.mode
                )
            }
    }

    private fun appendSnapshot(
        sdkAvailable: Boolean,
        connected: Boolean,
        trackerTypes: List<String> = emptyList(),
        startedTrackerTypes: List<String> = emptyList(),
        trackerStartErrors: List<String> = emptyList(),
        error: String? = null,
        connectionFailure: SamsungHealthSensorConnectionFailure? = null
    ) {
        val sdkInt = Build.VERSION.SDK_INT
        val targetSdkInt = context.applicationInfo.targetSdkVersion
        val corePermissions = SamsungHealthSensorPolicy.coreHeartRatePermissions(sdkInt, targetSdkInt)
        val advancedPermissions = SamsungHealthSensorPolicy.advancedSensorPermissions(sdkInt, targetSdkInt)
        val classes = if (sdkAvailable) SamsungReflectionClasses.load() else null
        store.appendCapabilitySnapshot(
            HealthCapabilitySnapshot(
                source = SAMSUNG_HEALTH_SENSOR_CAPABILITY_SOURCE,
                atMs = System.currentTimeMillis(),
                watchManufacturer = Build.MANUFACTURER,
                watchBrand = Build.BRAND,
                watchModel = Build.MODEL,
                watchDevice = Build.DEVICE,
                androidSdkInt = sdkInt,
                appTargetSdkInt = targetSdkInt,
                samsungTrackerTypes = trackerTypes,
                samsungStartedTrackerTypes = startedTrackerTypes,
                samsungTrackerStartErrors = trackerStartErrors,
                samsungSdkTrackerTypes = classes?.sdkTrackerTypes.orEmpty(),
                samsungSdkValueKeys = classes?.sdkValueKeys.orEmpty(),
                samsungHeartRateContinuousValueKeys = classes?.heartRateContinuousValueKeys.orEmpty(),
                samsungEdaContinuousValueKeys = classes?.edaContinuousValueKeys.orEmpty(),
                samsungCorePermissions = corePermissions,
                samsungAdvancedPermissions = advancedPermissions,
                samsungMissingCorePermissions = missingPermissions(corePermissions),
                samsungMissingAdvancedPermissions = missingPermissions(advancedPermissions),
                samsungSdkAvailable = sdkAvailable,
                samsungPlatformConnected = connected,
                samsungConnectionErrorCode = connectionFailure?.errorCode,
                samsungConnectionErrorName = connectionFailure?.errorName,
                samsungConnectionResolutionAvailable = connectionFailure?.resolutionAvailable,
                error = error
            )
        )
    }

    private fun shouldProbe(): Boolean {
        return SamsungHealthSensorPolicy.isLikelySamsungDevice()
    }

    private fun missingAdvancedPermissions(): List<String> {
        return missingPermissions(
            SamsungHealthSensorPolicy.advancedSensorPermissions(
                Build.VERSION.SDK_INT,
                context.applicationInfo.targetSdkVersion
            )
        )
    }

    private fun missingPermissions(permissions: List<String>): List<String> {
        return permissions.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
    }

    private fun scheduleRetry(error: Throwable) {
        val root = samsungHealthRootCause(error)
        val permanent = samsungHealthFailureIsPermanent(root)
        retryFailureCount++
        lastFailureRootError = root.javaClass.simpleName
        lastFailureMessage = root.message
        lastFailurePermanent = permanent
        if (permanent) {
            permanentFailureReason = root.message ?: root.javaClass.simpleName
            nextRetryAtMs = Long.MAX_VALUE
            retryHandler.removeCallbacks(retryRunnable)
        } else {
            nextRetryAtMs = System.currentTimeMillis() + samsungHealthRetryDelayMs(retryFailureCount)
            retryHandler.removeCallbacks(retryRunnable)
            retryHandler.postDelayed(
                retryRunnable,
                (nextRetryAtMs - System.currentTimeMillis()).coerceAtLeast(1L)
            )
        }
        AppLog.recordEvidence(
            "samsung_health_failure",
            JSONObject()
                .put("root_error", root.javaClass.simpleName)
                .put("message", root.message ?: JSONObject.NULL)
                .put("permanent", permanent)
                .put("failure_count", retryFailureCount)
                .put("next_retry_at_ms", nextRetryAtMs)
        )
        if (!permanent) {
            AppLog.w(
                TAG,
                "Samsung Health Sensor retry deferred for " +
                    "${(nextRetryAtMs - System.currentTimeMillis()).coerceAtLeast(0L) / 60000}m"
            )
        }
    }

    private fun unsetTrackerListener(tracker: Any?) {
        try {
            tracker?.javaClass?.getMethod("unsetEventListener")?.invoke(tracker)
        } catch (e: Exception) {
            AppLog.d(TAG, "Samsung tracker unset skipped: ${e.message}")
        }
    }

    companion object {
        private const val TAG = "SamsungHealth"
        private const val TRACKER_HEART_RATE_CONTINUOUS = "HEART_RATE_CONTINUOUS"
        private const val TRACKER_EDA_CONTINUOUS = "EDA_CONTINUOUS"
    }
}

internal data class SamsungReflectionClasses(
    val connectionListenerClass: Class<*>,
    val healthTrackingServiceClass: Class<*>,
    val healthTrackerTypeClass: Class<*>,
    val trackerEventListenerClass: Class<*>,
    val valueKeyClass: Class<*>,
    val heartRateKey: Any?,
    val heartRateStatusKey: Any?,
    val ibiListKey: Any?,
    val ibiStatusListKey: Any?,
    val edaConductanceKey: Any?,
    val edaStatusKey: Any?,
    val sdkTrackerTypes: List<String> = emptyList(),
    val sdkValueKeys: List<String> = emptyList(),
    val heartRateContinuousValueKeys: List<String> = emptyList(),
    val edaContinuousValueKeys: List<String> = emptyList()
) {
    fun missingHeartRateContinuousKeys(): List<String> {
        return buildList {
            if (heartRateKey == null) add("HEART_RATE")
            if (heartRateStatusKey == null) add("HEART_RATE_STATUS")
            if (ibiListKey == null) add("IBI_LIST")
            if (ibiStatusListKey == null) add("IBI_STATUS_LIST")
        }
    }

    fun missingEdaContinuousKeys(): List<String> {
        return buildList {
            if (edaConductanceKey == null) add("SKIN_CONDUCTANCE")
        }
    }

    fun trackerType(name: String): Any? {
        return healthTrackerTypeClass.enumConstants?.firstOrNull { (it as? Enum<*>)?.name == name }
    }

    fun timestamp(dataPoint: Any): Long {
        return try {
            (dataPoint.javaClass.getMethod("getTimestamp").invoke(dataPoint) as? Number)?.toLong() ?: 0L
        } catch (_: Exception) {
            0L
        }
    }

    fun normalizedTimestamp(
        dataPoint: Any,
        nowMs: Long = System.currentTimeMillis(),
        elapsedRealtimeMs: Long = SystemClock.elapsedRealtime()
    ): SamsungHealthSensorTimestamp {
        return SamsungHealthSensorTimestampNormalizer.normalize(timestamp(dataPoint), nowMs, elapsedRealtimeMs)
    }

    fun value(dataPoint: Any, key: Any?): Any? {
        if (key == null) return null
        return try {
            dataPoint.javaClass.getMethod("getValue", valueKeyClass).invoke(dataPoint, key)
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        fun isSdkPresent(
            classLookup: (String) -> Class<*>? = ::classOrNull
        ): Boolean = classLookup(HEALTH_TRACKING_SERVICE_CLASS) != null

        fun load(
            classLookup: (String) -> Class<*>? = ::classOrNull
        ): SamsungReflectionClasses? {
            val connectionListenerClass = classLookup("com.samsung.android.service.health.tracking.ConnectionListener")
                ?: return null
            val healthTrackingServiceClass = classLookup(HEALTH_TRACKING_SERVICE_CLASS) ?: return null
            val healthTrackerTypeClass = classLookup("com.samsung.android.service.health.tracking.data.HealthTrackerType")
                ?: return null
            val trackerEventListenerClass = classLookup("com.samsung.android.service.health.tracking.HealthTracker\$TrackerEventListener")
                ?: return null
            val valueKeyClass = classLookup("com.samsung.android.service.health.tracking.data.ValueKey") ?: return null
            val heartRateSet = classLookup("com.samsung.android.service.health.tracking.data.ValueKey\$HeartRateSet")
            val edaSet = classLookup("com.samsung.android.service.health.tracking.data.ValueKey\$EdaSet")
            val sdkValueKeysBySet = linkedMapOf(
                "AccelerometerSet" to classLookup("com.samsung.android.service.health.tracking.data.ValueKey\$AccelerometerSet"),
                "BiaSet" to classLookup("com.samsung.android.service.health.tracking.data.ValueKey\$BiaSet"),
                "EcgSet" to classLookup("com.samsung.android.service.health.tracking.data.ValueKey\$EcgSet"),
                "EdaSet" to edaSet,
                "HeartRateSet" to heartRateSet,
                "MfBiaSet" to classLookup("com.samsung.android.service.health.tracking.data.ValueKey\$MfBiaSet"),
                "PpgGreenSet" to classLookup("com.samsung.android.service.health.tracking.data.ValueKey\$PpgGreenSet"),
                "PpgIrSet" to classLookup("com.samsung.android.service.health.tracking.data.ValueKey\$PpgIrSet"),
                "PpgRedSet" to classLookup("com.samsung.android.service.health.tracking.data.ValueKey\$PpgRedSet"),
                "PpgSet" to classLookup("com.samsung.android.service.health.tracking.data.ValueKey\$PpgSet"),
                "SkinTemperatureSet" to classLookup("com.samsung.android.service.health.tracking.data.ValueKey\$SkinTemperatureSet"),
                "SpO2Set" to classLookup("com.samsung.android.service.health.tracking.data.ValueKey\$SpO2Set"),
                "SweatLossSet" to classLookup("com.samsung.android.service.health.tracking.data.ValueKey\$SweatLossSet")
            )
            val allSdkValueKeys = sdkValueKeysBySet.flatMap { (setName, setClass) ->
                setClass.staticValueKeyNames(setName, valueKeyClass)
            }
            val heartRateContinuousValueKeys = heartRateSet.staticValueKeyNames("HeartRateSet", valueKeyClass)
            val edaContinuousValueKeys = edaSet.staticValueKeyNames("EdaSet", valueKeyClass)
            return SamsungReflectionClasses(
                connectionListenerClass = connectionListenerClass,
                healthTrackingServiceClass = healthTrackingServiceClass,
                healthTrackerTypeClass = healthTrackerTypeClass,
                trackerEventListenerClass = trackerEventListenerClass,
                valueKeyClass = valueKeyClass,
                heartRateKey = heartRateSet.staticField("HEART_RATE"),
                heartRateStatusKey = heartRateSet.staticField("HEART_RATE_STATUS"),
                ibiListKey = heartRateSet.staticField("IBI_LIST"),
                ibiStatusListKey = heartRateSet.staticField("IBI_STATUS_LIST"),
                edaConductanceKey = edaSet.staticField("SKIN_CONDUCTANCE"),
                edaStatusKey = edaSet.staticField("STATUS"),
                sdkTrackerTypes = healthTrackerTypeClass.enumConstants
                    ?.mapNotNull { (it as? Enum<*>)?.name }
                    ?.sorted()
                    .orEmpty(),
                sdkValueKeys = allSdkValueKeys.sorted(),
                heartRateContinuousValueKeys = heartRateContinuousValueKeys.sorted(),
                edaContinuousValueKeys = edaContinuousValueKeys.sorted()
            )
        }

        private const val HEALTH_TRACKING_SERVICE_CLASS =
            "com.samsung.android.service.health.tracking.HealthTrackingService"
    }
}

private fun Class<*>?.staticField(name: String): Any? {
    return try {
        this?.getField(name)?.get(null)
    } catch (_: Exception) {
        null
    }
}

private fun Class<*>?.staticValueKeyNames(setName: String, valueKeyClass: Class<*>): List<String> {
    return this?.fields
        .orEmpty()
        .filter { Modifier.isStatic(it.modifiers) }
        .filter { valueKeyClass.isAssignableFrom(it.type) }
        .map { "$setName.${it.name}" }
        .sorted()
}

private fun classOrNull(name: String): Class<*>? {
    return try {
        Class.forName(name)
    } catch (_: Throwable) {
        null
    }
}

private fun Any?.asInt(): Int? {
    return when (this) {
        is Number -> toInt()
        is String -> toIntOrNull()
        else -> null
    }
}

private fun Any?.asDouble(): Double? {
    return when (this) {
        is Number -> toDouble()
        is String -> toDoubleOrNull()
        else -> null
    }
}

private fun Any?.asIntList(): List<Int> {
    return (this as? List<*>).orEmpty().mapNotNull { it.asInt() }
}

private fun Any?.invokeInt(methodName: String): Int? {
    return try {
        (this?.javaClass?.getMethod(methodName)?.invoke(this) as? Number)?.toInt()
    } catch (_: Exception) {
        null
    }
}

private fun Any?.invokeBoolean(methodName: String): Boolean? {
    return try {
        this?.javaClass?.getMethod(methodName)?.invoke(this) as? Boolean
    } catch (_: Exception) {
        null
    }
}

internal fun samsungHeartRateStatusLabel(status: Int?): String? {
    return when (status) {
        null -> null
        1 -> "SAMSUNG_STATUS_SUCCESS"
        -3 -> "SAMSUNG_NO_CONTACT_DETACHED"
        -10, -8 -> "SAMSUNG_ACCURACY_LOW_PPG_WEAK"
        -2, -999, 0 -> "SAMSUNG_UNRELIABLE_STATUS_$status"
        else -> "SAMSUNG_UNRELIABLE_STATUS_$status"
    }
}

internal fun samsungHeartRateContinuousHrvAvailabilityReason(
    hrStatus: Int?,
    ibiList: List<Int>,
    ibiStatusList: List<Int>,
    ibiSamplesSeen: Long,
    recentAcceptedHrv: Boolean
): String? {
    return when {
        hrStatus == -3 -> "no sensor contact"
        hrStatus == -10 || hrStatus == -8 -> "weak PPG signal"
        hrStatus == -2 -> "motion detected"
        hrStatus == -999 -> "higher priority sensor active"
        hrStatus == 0 && ibiList.isEmpty() -> "heart rate initializing"
        ibiStatusList.any { it != 0 } -> "IBI status error"
        ibiList.isNotEmpty() && ibiSamplesSeen <= 1L -> "warming up IBI window"
        ibiList.isEmpty() && !recentAcceptedHrv -> "waiting for IBI samples"
        else -> null
    }
}
