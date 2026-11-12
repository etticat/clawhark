package ai.etti.clawhark

import java.util.ArrayDeque

internal sealed class HeartbeatHrvResult {
    data class Accepted(
        val atMs: Long,
        val estimate: HrvRmssdEstimate
    ) : HeartbeatHrvResult()

    data class Rejected(
        val atMs: Long,
        val reason: String,
        val windowQuality: HrvWindowQuality
    ) : HeartbeatHrvResult()
}

internal class HeartbeatHrvAccumulator(
    private val maxRrIntervals: Int = MAX_RR_INTERVALS,
    private val minRrIntervalsForHrv: Int = MIN_RR_INTERVALS_FOR_HRV,
    private val hrvEmitIntervalMs: Long = HRV_EMIT_INTERVAL_MS,
    private val rejectedWindowEmitIntervalMs: Long = HRV_REJECTED_WINDOW_EMIT_INTERVAL_MS,
    private val resetRejectionEmitIntervalMs: Long = HRV_RESET_REJECTION_EMIT_INTERVAL_MS,
    private val rrSensorGapResetMs: Double = RR_SENSOR_GAP_RESET_MS
) {
    private val rrIntervals = ArrayDeque<RrIntervalSample>()
    private var lastHeartbeatSensorTimestampNs = 0L
    private var lastHeartbeatWallTimeMs = 0L
    private var lastHeartbeatSensorConfidence = 1.0
    private var lastHrvEmitThrottleMs = -hrvEmitIntervalMs
    private var lastWindowRejectionEmitThrottleMs = -rejectedWindowEmitIntervalMs
    private var lastResetRejectionEmitThrottleMs = -resetRejectionEmitIntervalMs

    fun onHeartbeat(timestampNs: Long, confidence: Double, atMs: Long): HeartbeatHrvResult? {
        val throttleAtMs = timestampNs / 1_000_000L
        val previousTimestampNs = lastHeartbeatSensorTimestampNs
        val previousConfidence = lastHeartbeatSensorConfidence

        if (previousTimestampNs <= 0L) {
            rememberHeartbeat(timestampNs, confidence, atMs)
            return null
        }
        if (timestampNs <= previousTimestampNs) {
            forgetHeartbeatAnchor()
            return resetWindowWithRejection(
                reason = "non_monotonic_timestamp",
                atMs = atMs,
                throttleAtMs = throttleAtMs
            )
        }
        if (lastHeartbeatWallTimeMs > 0L && atMs <= lastHeartbeatWallTimeMs) {
            rememberHeartbeat(timestampNs, confidence, atMs)
            return resetWindowWithRejection(
                reason = "non_monotonic_wall_time",
                atMs = atMs,
                throttleAtMs = throttleAtMs
            )
        }

        val rrMs = (timestampNs - previousTimestampNs) / 1_000_000.0
        if (rrMs > rrSensorGapResetMs) {
            rememberHeartbeat(timestampNs, confidence, atMs)
            return resetWindowWithRejection(
                reason = "sensor_gap_reset",
                atMs = atMs,
                throttleAtMs = throttleAtMs
            )
        }

        rrIntervals.addLast(
            RrIntervalSample(
                intervalMs = rrMs,
                confidence = minOf(previousConfidence, confidence),
                startAtMs = lastHeartbeatWallTimeMs,
                endAtMs = atMs
            )
        )
        rememberHeartbeat(timestampNs, confidence, atMs)
        while (rrIntervals.size > maxRrIntervals) rrIntervals.removeFirst()

        if (rrIntervals.size < minRrIntervalsForHrv) {
            return null
        }

        val samples = rrIntervals.toList()
        val estimate = HealthMetricsMath.hrvRmssdEstimateFromSamples(samples)
        if (estimate != null) {
            if (throttleAtMs - lastHrvEmitThrottleMs < hrvEmitIntervalMs) return null
            lastHrvEmitThrottleMs = throttleAtMs
            return HeartbeatHrvResult.Accepted(atMs = atMs, estimate = estimate)
        }

        if (throttleAtMs - lastWindowRejectionEmitThrottleMs < rejectedWindowEmitIntervalMs) return null
        lastWindowRejectionEmitThrottleMs = throttleAtMs
        val windowQuality = HealthMetricsMath.hrvWindowQuality(samples)
        return HeartbeatHrvResult.Rejected(
            atMs = atMs,
            reason = windowQuality.rejectionReason ?: "unusable_window",
            windowQuality = windowQuality
        )
    }

    fun reset() {
        rrIntervals.clear()
        lastHeartbeatSensorTimestampNs = 0L
        lastHeartbeatWallTimeMs = 0L
        lastHeartbeatSensorConfidence = 1.0
        lastHrvEmitThrottleMs = -hrvEmitIntervalMs
        lastWindowRejectionEmitThrottleMs = -rejectedWindowEmitIntervalMs
        lastResetRejectionEmitThrottleMs = -resetRejectionEmitIntervalMs
    }

    private fun rememberHeartbeat(timestampNs: Long, confidence: Double, atMs: Long) {
        lastHeartbeatSensorTimestampNs = timestampNs
        lastHeartbeatWallTimeMs = atMs
        lastHeartbeatSensorConfidence = confidence
    }

    private fun forgetHeartbeatAnchor() {
        lastHeartbeatSensorTimestampNs = 0L
        lastHeartbeatWallTimeMs = 0L
        lastHeartbeatSensorConfidence = 1.0
    }

    private fun resetWindowWithRejection(
        reason: String,
        atMs: Long,
        throttleAtMs: Long
    ): HeartbeatHrvResult.Rejected? {
        val samples = rrIntervals.toList()
        rrIntervals.clear()
        lastHrvEmitThrottleMs = throttleAtMs - hrvEmitIntervalMs

        if (throttleAtMs - lastResetRejectionEmitThrottleMs < resetRejectionEmitIntervalMs) return null
        lastResetRejectionEmitThrottleMs = throttleAtMs

        return HeartbeatHrvResult.Rejected(
            atMs = atMs,
            reason = reason,
            windowQuality = HealthMetricsMath.hrvWindowQuality(samples).copy(rejectionReason = reason)
        )
    }

    companion object {
        private const val MAX_RR_INTERVALS = 240
        private const val MIN_RR_INTERVALS_FOR_HRV = 24
        private const val HRV_EMIT_INTERVAL_MS = 30_000L
        private const val HRV_REJECTED_WINDOW_EMIT_INTERVAL_MS = 30_000L
        private const val HRV_RESET_REJECTION_EMIT_INTERVAL_MS = 30_000L
        private const val RR_SENSOR_GAP_RESET_MS = 2_000.0
    }
}
