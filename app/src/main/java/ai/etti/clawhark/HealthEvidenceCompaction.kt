package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject

object HealthEvidenceCompaction {
    const val VERSION = 2
    const val STRESS_MARKER_PREFIX = "stress_evidence"
    const val DERIVED_MARKER_PREFIX = "health_evidence"

    private val OMITTED_FIELDS = setOf(
        "health_services_measure_data_types",
        "health_services_passive_data_types",
        "samsung_health_sensor_tracker_types",
        "samsung_health_sensor_started_tracker_types",
        "samsung_health_sensor_tracker_start_errors",
        "samsung_health_sensor_core_permissions",
        "samsung_health_sensor_advanced_permissions",
        "samsung_health_sensor_missing_core_permissions",
        "samsung_health_sensor_missing_advanced_permissions",
        "raw_heart_beat_sensor_name",
        "raw_heart_rate_sensor_name",
        "samsung_heart_rate_continuous_ibi_ms",
        "samsung_heart_rate_continuous_ibi_status",
        "samsung_raw_sensor_probe_at_ms",
        "samsung_raw_sensor_probe_last",
        "samsung_raw_sensor_probe_samples",
        "samsung_raw_sensor_probe_value_sensors"
    )

    private val OMITTED_PREFIXES = listOf(
        "motion_summary_"
    )

    fun compactDerivedHealthPayload(
        event: JSONObject,
        markerPrefix: String = DERIVED_MARKER_PREFIX
    ) {
        val removedSources = linkedSetOf<String>()
        putRawProbeReference(event)
        OMITTED_FIELDS.forEach { key ->
            if (event.has(key)) {
                event.remove(key)
                removedSources += omittedSourceName(key)
            }
        }
        val keys = event.keys().asSequence().toList()
        keys.forEach { key ->
            if (OMITTED_PREFIXES.any { key.startsWith(it) }) {
                event.remove(key)
                removedSources += omittedSourceName(key)
            }
        }
        if (removedSources.isNotEmpty()) {
            event.put("${markerPrefix}_compacted", true)
            event.put("${markerPrefix}_compaction_version", VERSION)
            event.put("${markerPrefix}_omitted_sources", JSONArray(removedSources.toList()))
        }
    }

    private fun putRawProbeReference(event: JSONObject) {
        val atMs = event.optPositiveLong("samsung_raw_sensor_probe_at_ms") ?: return
        event.put("samsung_raw_sensor_probe_ref", "samsung_raw_sensor_probe:$atMs")
        event.put("samsung_raw_sensor_probe_ref_at_ms", atMs)

        val samples = event.optJSONArray("samsung_raw_sensor_probe_samples")
        val last = event.optJSONObject("samsung_raw_sensor_probe_last")
        val sampleCount = samples?.length()?.takeIf { it > 0 } ?: if (last != null) 1 else 0
        event.put("samsung_raw_sensor_probe_ref_sample_count", sampleCount)

        event.optCleanStringArray("samsung_raw_sensor_probe_value_sensors")
            .takeIf { it.isNotEmpty() }
            ?.let { event.put("samsung_raw_sensor_probe_ref_value_sensors", JSONArray(it)) }

        val lastSample = last ?: samples?.firstJSONObject()
        lastSample?.optCleanString("sensor_name")
            ?.let { event.put("samsung_raw_sensor_probe_ref_last_sensor_name", it) }
        lastSample?.optCleanString("value_decoded_kind")
            ?.let { event.put("samsung_raw_sensor_probe_ref_last_decoded_kind", it) }
        lastSample?.optNonNegativeInt("value_count")
            ?.let { event.put("samsung_raw_sensor_probe_ref_last_value_count", it) }
        if (lastSample?.has("registered") == true && !lastSample.isNull("registered")) {
            event.put("samsung_raw_sensor_probe_ref_last_registered", lastSample.optBoolean("registered"))
        }
    }

    private fun omittedSourceName(key: String): String {
        return when {
            key.startsWith("samsung_raw_sensor_probe_") -> "samsung_raw_sensor_probe"
            key == "samsung_heart_rate_continuous_ibi_ms" ||
                key == "samsung_heart_rate_continuous_ibi_status" -> "samsung_heart_rate_continuous_raw_ibi_arrays"
            key.startsWith("samsung_health_sensor_") -> "samsung_health_sensor_capability_arrays"
            key.startsWith("health_services_") -> "health_services_capability_arrays"
            key.startsWith("raw_") -> "raw_sensor_capability_names"
            key.startsWith("motion_summary_") -> "motion_summary_detail"
            else -> key
        }
    }
}

private fun JSONObject.optPositiveLong(key: String): Long? =
    if (has(key) && !isNull(key)) optLong(key).takeIf { it > 0L } else null

private fun JSONObject.optNonNegativeInt(key: String): Int? =
    if (has(key) && !isNull(key)) optInt(key).takeIf { it >= 0 } else null

private fun JSONObject.optCleanString(key: String): String? =
    if (has(key) && !isNull(key)) optString(key).trim().takeIf { it.isNotEmpty() } else null

private fun JSONObject.optCleanStringArray(key: String): List<String> {
    val array = optJSONArray(key) ?: return emptyList()
    return buildList {
        for (index in 0 until array.length()) {
            array.optString(index, "").trim().takeIf { it.isNotEmpty() }?.let(::add)
        }
    }.distinct()
}

private fun JSONArray.firstJSONObject(): JSONObject? {
    for (index in 0 until length()) {
        optJSONObject(index)?.let { return it }
    }
    return null
}
