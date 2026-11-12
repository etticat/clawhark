package ai.etti.clawhark

import org.json.JSONObject
import kotlin.math.abs

internal object RecentStressEvidenceFields {
    const val HEART_RATE_RECENT_RISE_BPM = "heart_rate_recent_rise_bpm"
    const val HEART_RATE_RECENT_RISE_REFERENCE_BPM = "heart_rate_recent_rise_reference_bpm"
    const val HRV_RECENT_DROP_PCT = "hrv_recent_drop_pct"
    const val HRV_RECENT_DROP_REFERENCE_MS = "hrv_recent_drop_reference_ms"
    private const val FIELD_MATCH_EPSILON = 0.001

    data class HeartRateRecentRise(
        val riseBpm: Double,
        val referenceBpm: Double
    )

    data class HrvRecentDrop(
        val dropPct: Double,
        val referenceMs: Double
    )

    val keys: List<String> = listOf(
        HEART_RATE_RECENT_RISE_BPM,
        HEART_RATE_RECENT_RISE_REFERENCE_BPM,
        HRV_RECENT_DROP_PCT,
        HRV_RECENT_DROP_REFERENCE_MS
    )

    fun putInto(json: JSONObject, latest: HealthMetricsLatest, nowMs: Long) {
        clear(json)
        putHeartRateRecentRise(json, latest, nowMs)
        putHrvRecentDrop(json, latest, nowMs)
    }

    fun heartRateRecentRiseOrNull(
        explicitRiseBpm: Double?,
        explicitReferenceBpm: Double?,
        heartRateBpm: Double?,
        heartRateAvg5mBpm: Double?,
        heartRateSamples5m: Int
    ): HeartRateRecentRise? {
        val recentRise = heartRateRecentRiseFromAcceptedSignals(
            heartRateBpm = heartRateBpm,
            heartRateAvg5mBpm = heartRateAvg5mBpm,
            heartRateSamples5m = heartRateSamples5m
        ) ?: return null

        if (!explicitRiseBpm.matchesFieldValue(recentRise.riseBpm)) return null
        if (!explicitReferenceBpm.matchesFieldValue(recentRise.referenceBpm)) return null
        return recentRise
    }

    fun heartRateRecentRiseFromSignals(
        heartRateAvailable: Boolean,
        heartRateSource: String?,
        heartRateBpm: Double?,
        heartRateAvg5mBpm: Double?,
        heartRateSamples5m: Int,
        heartRateSampleQuality: String? = null
    ): HeartRateRecentRise? {
        if (!hasHeartRateEvidenceProvenance(heartRateAvailable, heartRateSource)) return null
        if (!sampleQualityAllowsAcceptedCurrentSample(heartRateSampleQuality)) return null
        return heartRateRecentRiseFromAcceptedSignals(
            heartRateBpm = heartRateBpm,
            heartRateAvg5mBpm = heartRateAvg5mBpm,
            heartRateSamples5m = heartRateSamples5m
        )
    }

    fun heartRateRecentRiseFromFreshSignals(
        heartRateAvailable: Boolean,
        heartRateSource: String?,
        heartRateBpm: Double?,
        heartRateAtMs: Long,
        heartRateAvg5mBpm: Double?,
        heartRateSamples5m: Int,
        nowMs: Long,
        heartRateSampleQuality: String? = null
    ): HeartRateRecentRise? {
        val freshBpm = freshAcceptedHeartRateBpmOrNull(
            heartRateAvailable = heartRateAvailable,
            heartRateBpm = heartRateBpm,
            heartRateAtMs = heartRateAtMs,
            nowMs = nowMs,
            heartRateSource = heartRateSource,
            heartRateSampleQuality = heartRateSampleQuality
        ) ?: return null
        return heartRateRecentRiseFromAcceptedSignals(
            heartRateBpm = freshBpm,
            heartRateAvg5mBpm = heartRateAvg5mBpm,
            heartRateSamples5m = heartRateSamples5m
        )
    }

    fun hrvRecentDropOrNull(
        explicitDropPct: Double?,
        explicitReferenceMs: Double?,
        hrvRmssdMs: Double?,
        hrvQuality: Double?,
        hrvAvg5mMs: Double?,
        hrvSamples5m: Int,
        hrvSource: String?,
        hrvAvailable: Boolean = true,
        hrvSampleQuality: String? = null
    ): HrvRecentDrop? {
        val recentDrop = hrvRecentDropFromSignals(
            hrvAvailable = hrvAvailable,
            hrvSource = hrvSource,
            hrvRmssdMs = hrvRmssdMs,
            hrvQuality = hrvQuality,
            hrvAvg5mMs = hrvAvg5mMs,
            hrvSamples5m = hrvSamples5m,
            hrvSampleQuality = hrvSampleQuality
        ) ?: return null

        if (!explicitDropPct.matchesFieldValue(recentDrop.dropPct)) return null
        if (!explicitReferenceMs.matchesFieldValue(recentDrop.referenceMs)) return null
        return recentDrop
    }

    fun hrvRecentDropFromSignals(
        hrvAvailable: Boolean,
        hrvSource: String?,
        hrvRmssdMs: Double?,
        hrvQuality: Double?,
        hrvAvg5mMs: Double?,
        hrvSamples5m: Int,
        hrvSampleQuality: String? = null
    ): HrvRecentDrop? {
        if (!hasHrvEvidenceProvenance(hrvAvailable, hrvSource)) return null
        if (!sampleQualityAllowsAcceptedCurrentSample(hrvSampleQuality)) return null
        if (!HealthMetricsMath.isHrvSampleQualityUsable(hrvQuality)) return null
        val referenceMs = HealthMetricsMath.acceptedRollingHrvAvg5mMsOrNull(
            hrvAvg5mMs,
            hrvSamples5m
        ) ?: return null
        val dropPct = HealthMetricsMath.hrvRecentDropPctOrNull(
            rmssdMs = hrvRmssdMs,
            avg5mMs = referenceMs,
            samples5m = hrvSamples5m
        ) ?: return null

        return HrvRecentDrop(dropPct = dropPct, referenceMs = referenceMs)
    }

    fun hrvRecentDropFromFreshSignals(
        hrvAvailable: Boolean,
        hrvSource: String?,
        hrvRmssdMs: Double?,
        hrvAtMs: Long,
        hrvQuality: Double?,
        hrvAvg5mMs: Double?,
        hrvSamples5m: Int,
        nowMs: Long,
        hrvSampleQuality: String? = null
    ): HrvRecentDrop? {
        val freshRmssdMs = freshAcceptedHrvRmssdOrNull(
            hrvAvailable = hrvAvailable,
            hrvRmssdMs = hrvRmssdMs,
            hrvAtMs = hrvAtMs,
            hrvQuality = hrvQuality,
            nowMs = nowMs,
            hrvSampleQuality = hrvSampleQuality,
            hrvSource = hrvSource
        ) ?: return null
        return hrvRecentDropFromSignals(
            hrvAvailable = hrvAvailable,
            hrvSource = hrvSource,
            hrvRmssdMs = freshRmssdMs,
            hrvQuality = hrvQuality,
            hrvAvg5mMs = hrvAvg5mMs,
            hrvSamples5m = hrvSamples5m,
            hrvSampleQuality = hrvSampleQuality
        )
    }

    private fun heartRateRecentRiseFromAcceptedSignals(
        heartRateBpm: Double?,
        heartRateAvg5mBpm: Double?,
        heartRateSamples5m: Int
    ): HeartRateRecentRise? {
        val referenceBpm = HealthMetricsMath.acceptedRollingHeartRateAvg5mBpmOrNull(
            heartRateAvg5mBpm,
            heartRateSamples5m
        ) ?: return null
        val riseBpm = HealthMetricsMath.heartRateRecentRiseBpmOrNull(
            bpm = heartRateBpm,
            avg5mBpm = referenceBpm,
            samples5m = heartRateSamples5m
        ) ?: return null
        return HeartRateRecentRise(riseBpm = riseBpm, referenceBpm = referenceBpm)
    }

    private fun clear(json: JSONObject) {
        keys.forEach(json::remove)
    }

    private fun putHeartRateRecentRise(json: JSONObject, latest: HealthMetricsLatest, nowMs: Long) {
        val heartRateBpm = freshAcceptedHeartRateBpmOrNull(
            heartRateAvailable = latest.heartRateAvailable,
            heartRateBpm = latest.heartRateBpm,
            heartRateAtMs = latest.heartRateAtMs,
            nowMs = nowMs,
            heartRateSource = latest.heartRateSource,
            heartRateSampleQuality = latest.heartRateSampleQuality
        ) ?: return
        val referenceBpm = HealthMetricsMath.acceptedRollingHeartRateAvg5mBpmOrNull(
            latest.heartRateAvg5mBpm,
            latest.heartRateSamples5m
        ) ?: return
        val riseBpm = HealthMetricsMath.heartRateRecentRiseBpmOrNull(
            bpm = heartRateBpm,
            avg5mBpm = referenceBpm,
            samples5m = latest.heartRateSamples5m
        ) ?: return

        json.put(HEART_RATE_RECENT_RISE_BPM, riseBpm)
        json.put(HEART_RATE_RECENT_RISE_REFERENCE_BPM, referenceBpm)
    }

    private fun putHrvRecentDrop(json: JSONObject, latest: HealthMetricsLatest, nowMs: Long) {
        val rmssdMs = freshAcceptedHrvRmssdOrNull(
            hrvAvailable = latest.hrvAvailable,
            hrvRmssdMs = latest.hrvRmssdMs,
            hrvAtMs = latest.hrvAtMs,
            hrvQuality = latest.hrvQuality,
            nowMs = nowMs,
            hrvSampleQuality = latest.hrvSampleQuality,
            hrvSource = latest.hrvSource
        )
            ?: return
        val referenceMs = HealthMetricsMath.acceptedRollingHrvAvg5mMsOrNull(
            latest.hrvAvg5mMs,
            latest.hrvSamples5m
        ) ?: return
        val dropPct = HealthMetricsMath.hrvRecentDropPctOrNull(
            rmssdMs = rmssdMs,
            avg5mMs = referenceMs,
            samples5m = latest.hrvSamples5m
        ) ?: return

        json.put(HRV_RECENT_DROP_PCT, dropPct)
        json.put(HRV_RECENT_DROP_REFERENCE_MS, referenceMs)
    }

    private fun Double?.matchesFieldValue(expected: Double): Boolean {
        val value = this ?: return false
        return value.isFinite() && abs(value - expected) <= FIELD_MATCH_EPSILON
    }
}

internal val HealthMetricsLatest.heartRateRecentRiseBpm: Double?
    get() = RecentStressEvidenceFields.heartRateRecentRiseFromSignals(
        heartRateAvailable = heartRateAvailable,
        heartRateSource = heartRateSource,
        heartRateBpm = heartRateBpm,
        heartRateAvg5mBpm = heartRateAvg5mBpm,
        heartRateSamples5m = heartRateSamples5m,
        heartRateSampleQuality = heartRateSampleQuality
    )?.riseBpm

internal val HealthMetricsLatest.heartRateRecentRiseReferenceBpm: Double?
    get() = RecentStressEvidenceFields.heartRateRecentRiseFromSignals(
        heartRateAvailable = heartRateAvailable,
        heartRateSource = heartRateSource,
        heartRateBpm = heartRateBpm,
        heartRateAvg5mBpm = heartRateAvg5mBpm,
        heartRateSamples5m = heartRateSamples5m,
        heartRateSampleQuality = heartRateSampleQuality
    )?.referenceBpm

internal fun HealthMetricsLatest.freshHeartRateRecentRiseBpm(nowMs: Long): Double? {
    return RecentStressEvidenceFields.heartRateRecentRiseFromFreshSignals(
        heartRateAvailable = heartRateAvailable,
        heartRateSource = heartRateSource,
        heartRateBpm = heartRateBpm,
        heartRateAtMs = heartRateAtMs,
        heartRateAvg5mBpm = heartRateAvg5mBpm,
        heartRateSamples5m = heartRateSamples5m,
        nowMs = nowMs,
        heartRateSampleQuality = heartRateSampleQuality
    )?.riseBpm
}

internal fun HealthMetricsLatest.freshHeartRateRecentRiseReferenceBpm(nowMs: Long): Double? {
    return RecentStressEvidenceFields.heartRateRecentRiseFromFreshSignals(
        heartRateAvailable = heartRateAvailable,
        heartRateSource = heartRateSource,
        heartRateBpm = heartRateBpm,
        heartRateAtMs = heartRateAtMs,
        heartRateAvg5mBpm = heartRateAvg5mBpm,
        heartRateSamples5m = heartRateSamples5m,
        nowMs = nowMs,
        heartRateSampleQuality = heartRateSampleQuality
    )?.referenceBpm
}

internal val HealthMetricsLatest.hrvRecentDropPct: Double?
    get() = RecentStressEvidenceFields.hrvRecentDropFromSignals(
        hrvAvailable = hrvAvailable,
        hrvSource = hrvSource,
        hrvRmssdMs = hrvRmssdMs,
        hrvQuality = hrvQuality,
        hrvAvg5mMs = hrvAvg5mMs,
        hrvSamples5m = hrvSamples5m,
        hrvSampleQuality = hrvSampleQuality
    )?.dropPct

internal val HealthMetricsLatest.hrvRecentDropReferenceMs: Double?
    get() = RecentStressEvidenceFields.hrvRecentDropFromSignals(
        hrvAvailable = hrvAvailable,
        hrvSource = hrvSource,
        hrvRmssdMs = hrvRmssdMs,
        hrvQuality = hrvQuality,
        hrvAvg5mMs = hrvAvg5mMs,
        hrvSamples5m = hrvSamples5m,
        hrvSampleQuality = hrvSampleQuality
    )?.referenceMs

internal fun HealthMetricsLatest.freshHrvRecentDropPct(nowMs: Long): Double? {
    return RecentStressEvidenceFields.hrvRecentDropFromFreshSignals(
        hrvAvailable = hrvAvailable,
        hrvSource = hrvSource,
        hrvRmssdMs = hrvRmssdMs,
        hrvAtMs = hrvAtMs,
        hrvQuality = hrvQuality,
        hrvAvg5mMs = hrvAvg5mMs,
        hrvSamples5m = hrvSamples5m,
        nowMs = nowMs,
        hrvSampleQuality = hrvSampleQuality
    )?.dropPct
}

internal fun HealthMetricsLatest.freshHrvRecentDropReferenceMs(nowMs: Long): Double? {
    return RecentStressEvidenceFields.hrvRecentDropFromFreshSignals(
        hrvAvailable = hrvAvailable,
        hrvSource = hrvSource,
        hrvRmssdMs = hrvRmssdMs,
        hrvAtMs = hrvAtMs,
        hrvQuality = hrvQuality,
        hrvAvg5mMs = hrvAvg5mMs,
        hrvSamples5m = hrvSamples5m,
        nowMs = nowMs,
        hrvSampleQuality = hrvSampleQuality
    )?.referenceMs
}

internal val ClawHarkStatus.heartRateRecentRiseBpm: Double?
    get() = RecentStressEvidenceFields.heartRateRecentRiseFromSignals(
        heartRateAvailable = heartRateAvailable,
        heartRateSource = heartRateSource,
        heartRateBpm = heartRateBpm,
        heartRateAvg5mBpm = heartRateAvg5mBpm,
        heartRateSamples5m = heartRateSamples5m,
        heartRateSampleQuality = heartRateSampleQuality
    )?.riseBpm

internal val ClawHarkStatus.heartRateRecentRiseReferenceBpm: Double?
    get() = RecentStressEvidenceFields.heartRateRecentRiseFromSignals(
        heartRateAvailable = heartRateAvailable,
        heartRateSource = heartRateSource,
        heartRateBpm = heartRateBpm,
        heartRateAvg5mBpm = heartRateAvg5mBpm,
        heartRateSamples5m = heartRateSamples5m,
        heartRateSampleQuality = heartRateSampleQuality
    )?.referenceBpm

internal fun ClawHarkStatus.freshHeartRateRecentRiseBpm(nowMs: Long): Double? {
    return RecentStressEvidenceFields.heartRateRecentRiseFromFreshSignals(
        heartRateAvailable = heartRateAvailable,
        heartRateSource = heartRateSource,
        heartRateBpm = heartRateBpm,
        heartRateAtMs = heartRateAtMs,
        heartRateAvg5mBpm = heartRateAvg5mBpm,
        heartRateSamples5m = heartRateSamples5m,
        nowMs = nowMs,
        heartRateSampleQuality = heartRateSampleQuality
    )?.riseBpm
}

internal fun ClawHarkStatus.freshHeartRateRecentRiseReferenceBpm(nowMs: Long): Double? {
    return RecentStressEvidenceFields.heartRateRecentRiseFromFreshSignals(
        heartRateAvailable = heartRateAvailable,
        heartRateSource = heartRateSource,
        heartRateBpm = heartRateBpm,
        heartRateAtMs = heartRateAtMs,
        heartRateAvg5mBpm = heartRateAvg5mBpm,
        heartRateSamples5m = heartRateSamples5m,
        nowMs = nowMs,
        heartRateSampleQuality = heartRateSampleQuality
    )?.referenceBpm
}

internal val ClawHarkStatus.hrvRecentDropPct: Double?
    get() = RecentStressEvidenceFields.hrvRecentDropFromSignals(
        hrvAvailable = hrvAvailable,
        hrvSource = hrvSource,
        hrvRmssdMs = hrvRmssdMs,
        hrvQuality = hrvQuality,
        hrvAvg5mMs = hrvAvg5mMs,
        hrvSamples5m = hrvSamples5m,
        hrvSampleQuality = hrvSampleQuality
    )?.dropPct

internal val ClawHarkStatus.hrvRecentDropReferenceMs: Double?
    get() = RecentStressEvidenceFields.hrvRecentDropFromSignals(
        hrvAvailable = hrvAvailable,
        hrvSource = hrvSource,
        hrvRmssdMs = hrvRmssdMs,
        hrvQuality = hrvQuality,
        hrvAvg5mMs = hrvAvg5mMs,
        hrvSamples5m = hrvSamples5m,
        hrvSampleQuality = hrvSampleQuality
    )?.referenceMs

internal fun ClawHarkStatus.freshHrvRecentDropPct(nowMs: Long): Double? {
    return RecentStressEvidenceFields.hrvRecentDropFromFreshSignals(
        hrvAvailable = hrvAvailable,
        hrvSource = hrvSource,
        hrvRmssdMs = hrvRmssdMs,
        hrvAtMs = hrvAtMs,
        hrvQuality = hrvQuality,
        hrvAvg5mMs = hrvAvg5mMs,
        hrvSamples5m = hrvSamples5m,
        nowMs = nowMs,
        hrvSampleQuality = hrvSampleQuality
    )?.dropPct
}

internal fun ClawHarkStatus.freshHrvRecentDropReferenceMs(nowMs: Long): Double? {
    return RecentStressEvidenceFields.hrvRecentDropFromFreshSignals(
        hrvAvailable = hrvAvailable,
        hrvSource = hrvSource,
        hrvRmssdMs = hrvRmssdMs,
        hrvAtMs = hrvAtMs,
        hrvQuality = hrvQuality,
        hrvAvg5mMs = hrvAvg5mMs,
        hrvSamples5m = hrvSamples5m,
        nowMs = nowMs,
        hrvSampleQuality = hrvSampleQuality
    )?.referenceMs
}
