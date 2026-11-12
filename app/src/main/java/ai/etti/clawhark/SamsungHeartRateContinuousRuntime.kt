package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject

data class SamsungHeartRateContinuousRuntime(
    val atMs: Long = 0L,
    val rawTimestamp: Long? = null,
    val timestampMode: String? = null,
    val captureReason: String? = null,
    val samplesSeen: Long? = null,
    val ibiSamplesSeen: Long? = null,
    val heartRateBpm: Double? = null,
    val heartRateStatus: Int? = null,
    val heartRateStatusLabel: String? = null,
    val ibiMs: List<Int> = emptyList(),
    val ibiStatus: List<Int> = emptyList(),
    val ibiCount: Int? = null,
    val ibiStatusCount: Int? = null,
    val cleanIbiCount: Int? = null,
    val lowConfidenceIbiCount: Int? = null,
    val nonPositiveIbiCount: Int? = null,
    val ibiStatusMismatch: Boolean? = null
) {
    val hasEvidence: Boolean
        get() = atMs > 0L ||
            rawTimestamp != null ||
            timestampMode != null ||
            samplesSeen != null ||
            ibiSamplesSeen != null ||
            heartRateBpm != null ||
            ibiMs.isNotEmpty() ||
            ibiStatus.isNotEmpty()

    fun putInto(json: JSONObject) {
        if (!hasEvidence) return
        if (atMs > 0L) json.put("samsung_heart_rate_continuous_at_ms", atMs)
        rawTimestamp?.let { json.put("samsung_heart_rate_continuous_raw_timestamp", it) }
        timestampMode?.takeIf { it.isNotBlank() }
            ?.let { json.put("samsung_heart_rate_continuous_timestamp_mode", it) }
        captureReason?.takeIf { it.isNotBlank() }
            ?.let { json.put("samsung_heart_rate_continuous_capture_reason", it) }
        samplesSeen?.takeIf { it >= 0L }
            ?.let { json.put("samsung_heart_rate_continuous_samples_seen", it) }
        ibiSamplesSeen?.takeIf { it >= 0L }
            ?.let { json.put("samsung_heart_rate_continuous_ibi_samples_seen", it) }
        heartRateBpm?.takeIf { it.isFinite() }
            ?.let { json.put("samsung_heart_rate_continuous_heart_rate_bpm", it) }
        heartRateStatus?.let { json.put("samsung_heart_rate_continuous_heart_rate_status", it) }
        heartRateStatusLabel?.takeIf { it.isNotBlank() }
            ?.let { json.put("samsung_heart_rate_continuous_heart_rate_status_label", it) }
        if (ibiMs.isNotEmpty()) json.put("samsung_heart_rate_continuous_ibi_ms", JSONArray(ibiMs))
        if (ibiStatus.isNotEmpty()) json.put("samsung_heart_rate_continuous_ibi_status", JSONArray(ibiStatus))
        ibiCount?.takeIf { it >= 0 }?.let { json.put("samsung_heart_rate_continuous_ibi_count", it) }
        ibiStatusCount?.takeIf { it >= 0 }?.let { json.put("samsung_heart_rate_continuous_ibi_status_count", it) }
        cleanIbiCount?.takeIf { it >= 0 }?.let { json.put("samsung_heart_rate_continuous_clean_ibi_count", it) }
        lowConfidenceIbiCount?.takeIf { it >= 0 }
            ?.let { json.put("samsung_heart_rate_continuous_low_confidence_ibi_count", it) }
        nonPositiveIbiCount?.takeIf { it >= 0 }
            ?.let { json.put("samsung_heart_rate_continuous_non_positive_ibi_count", it) }
        ibiStatusMismatch?.let { json.put("samsung_heart_rate_continuous_ibi_status_mismatch", it) }
    }

    companion object {
        fun fromJson(json: JSONObject): SamsungHeartRateContinuousRuntime {
            return SamsungHeartRateContinuousRuntime(
                atMs = json.optPositiveLong("samsung_heart_rate_continuous_at_ms"),
                rawTimestamp = json.optLongValue("samsung_heart_rate_continuous_raw_timestamp"),
                timestampMode = json.optCleanString("samsung_heart_rate_continuous_timestamp_mode"),
                captureReason = json.optCleanString("samsung_heart_rate_continuous_capture_reason"),
                samplesSeen = json.optNonNegativeLong("samsung_heart_rate_continuous_samples_seen"),
                ibiSamplesSeen = json.optNonNegativeLong("samsung_heart_rate_continuous_ibi_samples_seen"),
                heartRateBpm = json.optFiniteDouble("samsung_heart_rate_continuous_heart_rate_bpm"),
                heartRateStatus = json.optIntValue("samsung_heart_rate_continuous_heart_rate_status"),
                heartRateStatusLabel = json.optCleanString("samsung_heart_rate_continuous_heart_rate_status_label"),
                ibiMs = json.optIntList("samsung_heart_rate_continuous_ibi_ms"),
                ibiStatus = json.optIntList("samsung_heart_rate_continuous_ibi_status"),
                ibiCount = json.optNonNegativeInt("samsung_heart_rate_continuous_ibi_count"),
                ibiStatusCount = json.optNonNegativeInt("samsung_heart_rate_continuous_ibi_status_count"),
                cleanIbiCount = json.optNonNegativeInt("samsung_heart_rate_continuous_clean_ibi_count"),
                lowConfidenceIbiCount = json.optNonNegativeInt(
                    "samsung_heart_rate_continuous_low_confidence_ibi_count"
                ),
                nonPositiveIbiCount = json.optNonNegativeInt(
                    "samsung_heart_rate_continuous_non_positive_ibi_count"
                ),
                ibiStatusMismatch = json.optBooleanValue("samsung_heart_rate_continuous_ibi_status_mismatch")
            )
        }

        private fun JSONObject.optPositiveLong(key: String): Long {
            return optNonNegativeLong(key)?.takeIf { it > 0L } ?: 0L
        }

        private fun JSONObject.optNonNegativeLong(key: String): Long? {
            val value = optFiniteDouble(key) ?: return null
            val longValue = value.toLong()
            return longValue.takeIf { value == it.toDouble() && it >= 0L }
        }

        private fun JSONObject.optNonNegativeInt(key: String): Int? {
            val value = optFiniteDouble(key) ?: return null
            val intValue = value.toInt()
            return intValue.takeIf { value == it.toDouble() && it >= 0 }
        }

        private fun JSONObject.optIntValue(key: String): Int? {
            val value = optFiniteDouble(key) ?: return null
            val intValue = value.toInt()
            return intValue.takeIf { value == it.toDouble() }
        }

        private fun JSONObject.optLongValue(key: String): Long? {
            val value = optFiniteDouble(key) ?: return null
            val longValue = value.toLong()
            return longValue.takeIf { value == it.toDouble() }
        }

        private fun JSONObject.optFiniteDouble(key: String): Double? {
            if (!has(key) || isNull(key)) return null
            return optDouble(key, Double.NaN).takeIf { it.isFinite() }
        }

        private fun JSONObject.optCleanString(key: String): String? {
            return optString(key, "").trim().ifEmpty { null }
        }

        private fun JSONObject.optBooleanValue(key: String): Boolean? {
            return if (has(key) && !isNull(key)) optBoolean(key) else null
        }

        private fun JSONObject.optIntList(key: String): List<Int> {
            val array = optJSONArray(key) ?: return emptyList()
            return buildList {
                for (index in 0 until array.length()) {
                    val value = array.opt(index)
                    val number = when (value) {
                        is Number -> value.toDouble()
                        is String -> value.toDoubleOrNull()
                        else -> null
                    } ?: continue
                    val intValue = number.toInt()
                    if (number.isFinite() && number == intValue.toDouble()) add(intValue)
                }
            }
        }
    }
}
