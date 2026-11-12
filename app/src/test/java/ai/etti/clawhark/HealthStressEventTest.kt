package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthStressEventTest {
    @Test
    fun minuteStressEventCompactsDuplicatedRawAndCapabilityEvidence() {
        val event = HealthStressEvent.toJson(
            JSONObject().apply {
                put("stress_available", true)
                put("stress_score", 68)
                put("stress_displayable", true)
                put("stress_confidence", 0.74)
                put("stress_level", "elevated")
                put("stress_short_text", "STR 68")
                put("stress_label", "Stress elevated")
                put("stress_at_ms", 500_000L)
                put("health_services_measure_data_types", JSONArray(listOf("HeartRate")))
                put("health_services_passive_data_types", JSONArray(listOf("Daily Steps")))
                put("samsung_health_sensor_tracker_types", JSONArray(listOf("HEART_RATE_CONTINUOUS")))
                put("samsung_health_sensor_core_permissions", JSONArray(listOf("BODY_SENSORS")))
                put("raw_heart_rate_sensor_available", true)
                put("raw_heart_rate_sensor_name", "Samsung HR Raw Sensor")
                put("samsung_raw_sensor_probe_at_ms", 499_000L)
                put(
                    "samsung_raw_sensor_probe_last",
                    JSONObject()
                        .put("sensor_name", "Samsung HR Raw Sensor")
                        .put("registered", true)
                        .put("value_count", 4)
                        .put("value_decoded_kind", "packed_raw_24bit_counts")
                )
                put(
                    "samsung_raw_sensor_probe_samples",
                    JSONArray(
                        listOf(
                            JSONObject()
                                .put("sensor_name", "Samsung HR Raw Sensor")
                                .put("registered", true)
                                .put("value_count", 4)
                                .put("value_decoded_kind", "packed_raw_24bit_counts")
                        )
                    )
                )
                put("samsung_raw_sensor_probe_value_sensors", JSONArray(listOf("Samsung HR Raw Sensor")))
                put("motion_summary_active", true)
                put("motion_summary_at_ms", 499_000L)
                put("motion_summary_source", "android_accelerometer_motion")
                put("motion_summary_std_magnitude_g", 0.25)
                put("samsung_heart_rate_continuous_at_ms", 499_500L)
                put("samsung_heart_rate_continuous_ibi_ms", JSONArray(listOf(800, 812, 798)))
                put("samsung_heart_rate_continuous_ibi_status", JSONArray(listOf(0, 0, 0)))
                put("samsung_heart_rate_continuous_ibi_count", 3)
                put("samsung_heart_rate_continuous_clean_ibi_count", 3)
                put("samsung_heart_rate_continuous_low_confidence_ibi_count", 0)
                put("heart_rate_available", true)
                put("heart_rate_bpm", 82.0)
                put("heart_rate_at_ms", 499_500L)
                put("heart_rate_source", SAMSUNG_HEALTH_SENSOR_HEART_RATE_SOURCE)
                put("hrv_available", true)
                put("hrv_rmssd_ms", 44.0)
                put("hrv_at_ms", 499_600L)
                put("hrv_source", SAMSUNG_HEALTH_SENSOR_HRV_SOURCE)
                put("hrv_quality", 0.82)
            },
            nowMs = 500_000L
        )

        assertTrue(event.getBoolean("stress_evidence_compacted"))
        assertEquals(HealthEvidenceCompaction.VERSION, event.getInt("stress_evidence_compaction_version"))
        assertEquals(82.0, event.getDouble("heart_rate_bpm"), 0.001)
        assertEquals(44.0, event.getDouble("hrv_rmssd_ms"), 0.001)
        assertEquals(3, event.getInt("samsung_heart_rate_continuous_ibi_count"))
        assertEquals(3, event.getInt("samsung_heart_rate_continuous_clean_ibi_count"))
        assertEquals("samsung_raw_sensor_probe:499000", event.getString("samsung_raw_sensor_probe_ref"))
        assertEquals(499_000L, event.getLong("samsung_raw_sensor_probe_ref_at_ms"))
        assertEquals(1, event.getInt("samsung_raw_sensor_probe_ref_sample_count"))
        assertEquals(
            "Samsung HR Raw Sensor",
            event.getJSONArray("samsung_raw_sensor_probe_ref_value_sensors").getString(0)
        )
        assertEquals(
            "Samsung HR Raw Sensor",
            event.getString("samsung_raw_sensor_probe_ref_last_sensor_name")
        )
        assertTrue(event.getBoolean("samsung_raw_sensor_probe_ref_last_registered"))
        assertEquals(4, event.getInt("samsung_raw_sensor_probe_ref_last_value_count"))
        assertEquals(
            "packed_raw_24bit_counts",
            event.getString("samsung_raw_sensor_probe_ref_last_decoded_kind")
        )
        assertFalse(event.has("health_services_measure_data_types"))
        assertFalse(event.has("health_services_passive_data_types"))
        assertFalse(event.has("samsung_health_sensor_tracker_types"))
        assertFalse(event.has("samsung_health_sensor_core_permissions"))
        assertFalse(event.has("raw_heart_rate_sensor_name"))
        assertFalse(event.has("samsung_raw_sensor_probe_last"))
        assertFalse(event.has("samsung_raw_sensor_probe_samples"))
        assertFalse(event.has("samsung_raw_sensor_probe_value_sensors"))
        assertFalse(event.has("motion_summary_std_magnitude_g"))
        assertFalse(event.has("samsung_heart_rate_continuous_ibi_ms"))
        assertFalse(event.has("samsung_heart_rate_continuous_ibi_status"))
        val omittedSources = event.getJSONArray("stress_evidence_omitted_sources").toStringList()
        assertTrue(omittedSources.contains("health_services_capability_arrays"))
        assertTrue(omittedSources.contains("samsung_health_sensor_capability_arrays"))
        assertTrue(omittedSources.contains("raw_sensor_capability_names"))
        assertTrue(omittedSources.contains("samsung_heart_rate_continuous_raw_ibi_arrays"))
        assertTrue(omittedSources.contains("samsung_raw_sensor_probe"))
        assertTrue(omittedSources.contains("motion_summary_detail"))
    }

    @Test
    fun unavailableExerciseStressEventStillLogsFreshEvidence() {
        val event = HealthStressEvent.toJson(
            JSONObject().apply {
                put("stress_available", false)
                put("stress_level", "unknown")
                put("stress_confidence", 0.0)
                put("stress_short_text", "STR --")
                put("stress_label", "Stress unavailable during exercise")
                put("stress_at_ms", 100_000L)
                put("stress_drivers", JSONArray(listOf("exercise_context_biking", "hr_above_baseline_44bpm")))
                put("stress_model_version", HealthMetricsMath.STRESS_MODEL_VERSION)
                put("stress_heart_rate_score", 94.0)
                put("stress_hrv_score", 72.0)
                put("stress_heart_rate_weight", 0.4)
                put("stress_hrv_weight", 0.54)
                put("stress_heart_rate_baseline_maturity", 1.0)
                put("stress_hrv_baseline_maturity", 1.0)
                put("stress_hrv_quality_weight", 0.68)
                put("stress_hrv_diagnostic_adjustment", 3.0)
                put("heart_rate_available", true)
                put("heart_rate_bpm", 136.0)
                put("heart_rate_at_ms", 99_000L)
                put("heart_rate_source", "health_services_measure")
                put("heart_rate_accuracy", "SensorAccuracy(2)")
                put("heart_rate_baseline_bpm", 72.0)
                put("heart_rate_baseline_samples", 8)
                put("heart_rate_baseline_updated", false)
                put("heart_rate_baseline_status", "exercise_context")
                put("heart_rate_1m_samples", 3)
                put("heart_rate_5m_samples", 8)
                put("hrv_rmssd_ms", 24.0)
                put("hrv_at_ms", 99_200L)
                put("hrv_source", "sensor_type_heart_beat")
                put("hrv_available", true)
                put("hrv_quality", 0.68)
                put("hrv_sdnn_ms", 28.0)
                put("hrv_pnn50_pct", 14.0)
                put("hrv_clean_rr_count", 30)
                put("hrv_raw_rr_count", 36)
                put("hrv_rejected_rr_count", 6)
                put("hrv_low_confidence_rr_count", 2)
                put("hrv_baseline_rmssd_ms", 50.0)
                put("hrv_baseline_samples", 8)
                put("hrv_baseline_updated", false)
                put("hrv_baseline_status", "exercise_context")
                put("movement_active", true)
                put("movement_at_ms", 98_500L)
                put("steps_per_min", 44.0)
                put("steps_per_min_at_ms", 98_500L)
                put("steps_delta", 44.0)
                put("steps_delta_window_ms", 60_000L)
                put("activity_state", "USER_ACTIVITY_EXERCISE")
                put("exercise_type", "BIKING")
                put("activity_at_ms", 98_000L)
            },
            nowMs = 100_000L
        )

        assertEquals("stress", event.getString("type"))
        assertFalse(event.getBoolean("stress_available"))
        assertFalse(event.getBoolean("stress_displayable"))
        assertEquals("unavailable", event.getString("stress_confidence_tier"))
        assertEquals("unavailable", event.getString("stress_display_state"))
        assertEquals(
            listOf("score_missing", "exercise_context"),
            event.getJSONArray("stress_display_blockers").toStringList()
        )
        assertEquals(220_000L, event.getLong("stress_stale_after_ms"))
        assertFalse(event.has("stress_score"))
        assertFalse(event.getBoolean("stress_fresh"))
        assertEquals(HealthMetricsMath.STRESS_MODEL_VERSION, event.getString("stress_model_version"))
        assertEquals(94.0, event.getDouble("stress_heart_rate_score"), 0.001)
        assertEquals(72.0, event.getDouble("stress_hrv_score"), 0.001)
        assertEquals(0.4, event.getDouble("stress_heart_rate_weight"), 0.001)
        assertEquals(0.54, event.getDouble("stress_hrv_weight"), 0.001)
        assertEquals(3.0, event.getDouble("stress_hrv_diagnostic_adjustment"), 0.001)
        assertFalse(event.getBoolean("stress_hr_only_fallback"))
        assertFalse(event.getBoolean("stress_hrv_only_fallback"))
        assertTrue(event.getBoolean("heart_rate_fresh"))
        assertTrue(event.getBoolean("heart_rate_available"))
        assertTrue(event.getBoolean("hrv_available"))
        assertTrue(event.getBoolean("hrv_fresh"))
        assertTrue(event.getBoolean("movement_fresh"))
        assertTrue(event.getBoolean("activity_fresh"))
        assertTrue(event.getBoolean("exercise_fresh"))
        assertEquals("Stress unavailable during exercise", event.getString("stress_label"))
        assertEquals(StressInsightSummary.DRIVER_EXERCISE, event.getString("stress_primary_driver"))
        assertEquals("Exercise context", event.getString("stress_insight_title"))
        assertEquals("Exercise context", event.getString("stress_insight_headline"))
        assertEquals(
            "Stress scoring is paused because exercise can explain the body signal.",
            event.getString("stress_insight_message")
        )
        assertEquals(136.0, event.getDouble("heart_rate_bpm"), 0.001)
        assertEquals("health_services_measure", event.getString("heart_rate_source"))
        assertEquals("SensorAccuracy(2)", event.getString("heart_rate_accuracy"))
        assertEquals(8, event.getInt("heart_rate_baseline_samples"))
        assertEquals(3, event.getInt("heart_rate_1m_samples"))
        assertEquals(8, event.getInt("heart_rate_5m_samples"))
        assertFalse(event.getBoolean("heart_rate_baseline_updated"))
        assertEquals("exercise_context", event.getString("heart_rate_baseline_status"))
        assertEquals(36, event.getInt("hrv_raw_rr_count"))
        assertEquals("sensor_type_heart_beat", event.getString("hrv_source"))
        assertEquals(6, event.getInt("hrv_rejected_rr_count"))
        assertEquals(2, event.getInt("hrv_low_confidence_rr_count"))
        assertEquals(8, event.getInt("hrv_baseline_samples"))
        assertFalse(event.getBoolean("hrv_baseline_updated"))
        assertEquals("exercise_context", event.getString("hrv_baseline_status"))
        assertEquals(44.0, event.getDouble("steps_per_min"), 0.001)
        assertEquals(98_500L, event.getLong("steps_per_min_at_ms"))
        assertEquals(44.0, event.getDouble("steps_delta"), 0.001)
        assertEquals(60_000L, event.getLong("steps_delta_window_ms"))
        assertEquals("BIKING", event.getString("exercise_type"))
        assertEquals(
            listOf(
                "hr=136",
                "hr_source=health_services_measure",
                "hr_accuracy=sensoraccuracy_2",
                "hr_base=72",
                "hr_base_n=8",
                "rmssd=24",
                "hrv_source=sensor_type_heart_beat",
                "sdnn=28",
                "pnn50=14pct",
                "hrv_q=0.68",
                "hrv_rr=30/36",
                "hrv_low_conf_rr=2",
                "rmssd_base=50",
                "rmssd_base_n=8",
                "movement=active",
                "steps_per_min=44.0",
                "exercise=BIKING",
                "activity=USER_ACTIVITY_EXERCISE"
            ),
            event.getJSONArray("stress_signal").toStringList()
        )
        assertEquals(
            listOf("exercise_context_biking", "hr_above_baseline_44bpm"),
            event.getJSONArray("stress_drivers").toStringList()
        )
        assertEquals(
            "no_score|unavailable|unavailable|hidden|score_missing,exercise_context|" +
                "exercise_context_biking,hr_above_baseline_44bpm|",
            event.getString("stress_signature")
        )
    }

    @Test
    fun stressEventIncludesFreshEdaProvenanceAndFreshness() {
        val event = HealthStressEvent.toJson(
            JSONObject().apply {
                put("stress_available", true)
                put("stress_score", 68)
                put("stress_displayable", true)
                put("stress_confidence", 0.74)
                put("stress_level", "elevated")
                put("stress_short_text", "STR 68")
                put("stress_label", "Stress elevated")
                put("stress_at_ms", 500_000L)
                put("stress_eda_score", 64.0)
                put("stress_eda_weight", 0.18)
                put("eda_available", true)
                put("eda_at_ms", 499_000L)
                put("eda_skin_conductance_us", 8.5)
                put("eda_status", 0)
                put("eda_source", SAMSUNG_HEALTH_SENSOR_EDA_SOURCE)
                put("eda_raw_timestamp", 499_000_000L)
                put("eda_timestamp_mode", "elapsed_realtime_us")
                put("eda_sample_quality", "accepted")
            },
            nowMs = 500_000L
        )

        assertTrue(event.getBoolean("eda_available"))
        assertTrue(event.getBoolean("eda_fresh"))
        assertFalse(event.getBoolean("eda_invalid_value_fresh"))
        assertEquals(8.5, event.getDouble("eda_skin_conductance_us"), 0.001)
        assertEquals(499_000L, event.getLong("eda_at_ms"))
        assertEquals(499_000_000L, event.getLong("eda_raw_timestamp"))
        assertEquals("elapsed_realtime_us", event.getString("eda_timestamp_mode"))
        assertEquals("accepted", event.getString("eda_sample_quality"))
        assertEquals(1_000L, event.getLong("eda_age_ms"))
        assertEquals(HealthSignalFreshness.EDA_MS, event.getLong("eda_stale_after_ms"))
        assertFalse(event.getBoolean("eda_stale"))
        assertEquals(64.0, event.getDouble("stress_eda_score"), 0.001)
        assertEquals(0.18, event.getDouble("stress_eda_weight"), 0.001)
        assertTrue(event.getJSONArray("stress_signal").toStringList().contains("eda=8.50"))
    }

    @Test
    fun hrvAvailabilityOnlyStressEventKeepsFreshNoScoreDrivers() {
        val event = HealthStressEvent.toJson(
            JSONObject().apply {
                put("stress_available", false)
                put("stress_level", "unknown")
                put("stress_confidence", 0.0)
                put("stress_short_text", "STR --")
                put("stress_label", "Stress unknown")
                put("stress_at_ms", 98_000L)
                put(
                    "stress_drivers",
                    JSONArray(
                        listOf(
                            "hr_unavailable",
                            "hrv_unavailable",
                            "hrv_unavailable_reason_waiting_for_beat_events",
                            "hrv_availability_source_sensor_type_heart_beat"
                        )
                    )
                )
                put("hrv_available", false)
                put("hrv_availability_at_ms", 98_000L)
                put("hrv_availability_source", "sensor_type_heart_beat")
                put("hrv_availability_reason", "waiting for beat events")
            },
            nowMs = 100_000L
        )

        assertFalse(event.getBoolean("stress_available"))
        assertFalse(event.getBoolean("stress_displayable"))
        assertEquals(98_000L, event.getLong("stress_at_ms"))
        assertEquals(
            listOf(
                "hr_unavailable",
                "hrv_unavailable",
                "hrv_unavailable_reason_waiting_for_beat_events",
                "hrv_availability_source_sensor_type_heart_beat"
            ),
            event.getJSONArray("stress_drivers").toStringList()
        )
        assertEquals(
            listOf(
                "hrv_unavailable_reason=waiting_for_beat_events",
                "hrv_availability_source=sensor_type_heart_beat"
            ),
            event.getJSONArray("stress_signal").toStringList()
        )
        assertEquals(
            "no_score|unavailable|unavailable|hidden|score_missing|hr_unavailable,hrv_unavailable," +
                "hrv_unavailable_reason_waiting_for_beat_events,hrv_availability_source_sensor_type_heart_beat|" +
                "hrv_unavailable_reason=waiting_for_beat_events,hrv_availability_source=sensor_type_heart_beat",
            event.getString("stress_signature")
        )
    }

    @Test
    fun stressEventIncludesSignalAlignmentInCompactSignalAndSignature() {
        val event = HealthStressEvent.toJson(
            JSONObject().apply {
                put("stress_score", 84)
                put("stress_available", true)
                put("stress_level", "high")
                put("stress_confidence", 0.86)
                put("stress_displayable", true)
                put("stress_short_text", "STR 84!")
                put("stress_label", "High stress 84")
                put("stress_at_ms", 99_000L)
                put("stress_drivers", JSONArray(listOf("stress_signals_aligned_high")))
                put("stress_signal_alignment", "aligned_high")
                put("stress_signal_confidence_adjustment", 0.04)
                put("stress_signal_skew_ms", 1000L)
                put("heart_rate_available", true)
                put("heart_rate_bpm", 100.0)
                put("heart_rate_at_ms", 99_000L)
                put("heart_rate_source", "health_services_measure")
                put("heart_rate_baseline_bpm", 70.0)
                put("heart_rate_baseline_samples", 8)
                put("hrv_available", true)
                put("hrv_source", "sensor_type_heart_beat")
                put("hrv_rmssd_ms", 18.0)
                put("hrv_at_ms", 98_000L)
                put("hrv_quality", 0.90)
                put("hrv_baseline_rmssd_ms", 54.0)
                put("hrv_baseline_samples", 8)
            },
            nowMs = 100_000L
        )

        assertEquals("aligned_high", event.getString("stress_signal_alignment"))
        assertEquals(0.04, event.getDouble("stress_signal_confidence_adjustment"), 0.001)
        assertEquals(1_000L, event.getLong("stress_signal_skew_ms"))
        assertEquals(
            listOf(
                "stress_alignment=aligned_high",
                "stress_conf_adj=0.04",
                "stress_skew_ms=1000",
                "hr=100",
                "hr_source=health_services_measure",
                "hr_base=70",
                "hr_base_n=8",
                "rmssd=18",
                "hrv_source=sensor_type_heart_beat",
                "hrv_q=0.90",
                "rmssd_base=54",
                "rmssd_base_n=8"
            ),
            event.getJSONArray("stress_signal").toStringList()
        )
        assertEquals(
            "score_high|strong|strong|displayable||stress_signals_aligned_high|",
            event.getString("stress_signature")
        )
    }

    @Test
    fun compactStressSignalFormatsMixedAlignmentPenalty() {
        val signal = HealthSignalFreshness.stressSignal(
            HealthMetricsLatest(
                stressAtMs = 99_000L,
                stressSignalAlignment = "mixed_hrv_high",
                stressSignalConfidenceAdjustment = -0.08,
                stressSignalSkewMs = 1_000L
            ),
            nowMs = 100_000L
        )

        assertEquals(
            listOf("stress_alignment=mixed_hrv_high", "stress_conf_adj=-0.08", "stress_skew_ms=1000"),
            signal
        )
    }

    @Test
    fun compactStressSignalFormatsTimeSkewedAlignmentPenalty() {
        val signal = HealthSignalFreshness.stressSignal(
            HealthMetricsLatest(
                stressAtMs = 99_000L,
                stressSignalAlignment = "time_skewed",
                stressSignalConfidenceAdjustment = -0.04,
                stressSignalSkewMs = 91_000L
            ),
            nowMs = 100_000L
        )

        assertEquals(
            listOf("stress_alignment=time_skewed", "stress_conf_adj=-0.04", "stress_skew_ms=91000"),
            signal
        )
    }

    @Test
    fun compactStressSignalFormatsModerateTimingOffsetPenalty() {
        val signal = HealthSignalFreshness.stressSignal(
            HealthMetricsLatest(
                stressAtMs = 99_000L,
                stressSignalAlignment = "time_offset",
                stressSignalConfidenceAdjustment = -0.02,
                stressSignalSkewMs = 55_000L
            ),
            nowMs = 100_000L
        )

        assertEquals(
            listOf("stress_alignment=time_offset", "stress_conf_adj=-0.02", "stress_skew_ms=55000"),
            signal
        )
    }

    @Test
    fun staleOrInvalidSignalAlignmentStaysOutOfCompactStressSignal() {
        val event = HealthStressEvent.toJson(
            JSONObject().apply {
                put("stress_score", 84)
                put("stress_available", true)
                put("stress_level", "high")
                put("stress_confidence", 0.86)
                put("stress_displayable", true)
                put("stress_short_text", "STR 84!")
                put("stress_label", "High stress 84")
                put("stress_at_ms", 1_000L)
                put("stress_signal_alignment", "aligned<script>")
                put("stress_signal_confidence_adjustment", 0.04)
                put("stress_signal_skew_ms", 1000L)
                put("heart_rate_available", true)
                put("heart_rate_bpm", 100.0)
                put("heart_rate_at_ms", 99_000L)
            },
            nowMs = 100_000L
        )

        assertFalse(event.has("stress_signal_alignment"))
        assertFalse(event.has("stress_signal_confidence_adjustment"))
        assertFalse(event.has("stress_signal_skew_ms"))
        assertFalse(event.getJSONArray("stress_signal").toStringList().any { it.startsWith("stress_alignment=") })
        assertFalse(event.getString("stress_signature").contains("stress_alignment"))
    }

    @Test
    fun stressEventOmitsStaleHealthEvidence() {
        val event = HealthStressEvent.toJson(
            JSONObject().apply {
                put("stress_score", 84)
                put("stress_level", "high")
                put("stress_confidence", 0.86)
                put("stress_displayable", true)
                put("stress_short_text", "STR 84!")
                put("stress_label", "High stress 84")
                put("stress_at_ms", 25_000_000L)
                put("heart_rate_bpm", 120.0)
                put("heart_rate_at_ms", 1_000L)
                put("hrv_rmssd_ms", 12.0)
                put("hrv_at_ms", 1_000L)
                put("activity_state", "USER_ACTIVITY_EXERCISE")
                put("activity_at_ms", 1_000L)
            },
            nowMs = 25_000_000L
        )

        assertTrue(event.getBoolean("stress_available"))
        assertTrue(event.getBoolean("stress_displayable"))
        assertEquals("strong", event.getString("stress_confidence_tier"))
        assertEquals("strong", event.getString("stress_display_state"))
        assertEquals(25_120_000L, event.getLong("stress_stale_after_ms"))
        assertEquals(84, event.getInt("stress_score"))
        assertTrue(event.getBoolean("stress_fresh"))
        assertFalse(event.getBoolean("heart_rate_fresh"))
        assertFalse(event.getBoolean("heart_rate_available"))
        assertFalse(event.getBoolean("hrv_available"))
        assertFalse(event.getBoolean("hrv_fresh"))
        assertFalse(event.getBoolean("activity_fresh"))
        assertFalse(event.getBoolean("exercise_fresh"))
        assertFalse(event.has("heart_rate_bpm"))
        assertFalse(event.has("hrv_rmssd_ms"))
        assertEquals(emptyList<String>(), event.getJSONArray("stress_signal").toStringList())
    }

    @Test
    fun stressEventSeparatesExpiredExerciseContextFromFreshActivityAudit() {
        val event = HealthStressEvent.toJson(
            JSONObject().apply {
                put("stress_score", 72)
                put("stress_level", "elevated")
                put("stress_confidence", 0.70)
                put("stress_displayable", true)
                put("stress_short_text", "STR 72")
                put("stress_label", "Elevated stress 72")
                put("stress_at_ms", 2_000_000L)
                put("activity_state", "USER_ACTIVITY_EXERCISE")
                put("exercise_type", "RUNNING")
                put("activity_at_ms", 100_000L)
            },
            nowMs = 2_000_000L
        )

        assertTrue(event.getBoolean("activity_fresh"))
        assertFalse(event.getBoolean("exercise_fresh"))
        assertEquals("USER_ACTIVITY_EXERCISE", event.getString("activity_state"))
        assertEquals("RUNNING", event.getString("exercise_type"))
        assertTrue(event.getBoolean("stress_displayable"))
        assertEquals(emptyList<String>(), event.getJSONArray("stress_display_blockers").toStringList())
        assertEquals(emptyList<String>(), event.getJSONArray("stress_signal").toStringList())
    }

    @Test
    fun stressEventMarksScoreStaleWhenGeneratedFromOldStressTimestamp() {
        val event = HealthStressEvent.toJson(
            JSONObject().apply {
                put("stress_score", 84)
                put("stress_level", "high")
                put("stress_confidence", 0.86)
                put("stress_short_text", "STR 84!")
                put("stress_label", "High stress 84")
                put("stress_at_ms", 100_000L)
            },
            nowMs = 500_000L
        )

        assertTrue(event.getBoolean("stress_available"))
        assertFalse(event.getBoolean("stress_displayable"))
        assertEquals("strong", event.getString("stress_confidence_tier"))
        assertEquals("stale", event.getString("stress_display_state"))
        assertEquals(100_000L, event.getLong("stress_at_ms"))
        assertEquals(220_000L, event.getLong("stress_stale_after_ms"))
        assertFalse(event.getBoolean("stress_fresh"))
    }

    @Test
    fun stressEventRespectsExplicitUnavailableFlagEvenWhenScoreIsPresent() {
        val event = HealthStressEvent.toJson(
            JSONObject().apply {
                put("stress_available", false)
                put("stress_score", 84)
                put("stress_level", "high")
                put("stress_confidence", 0.86)
                put("stress_displayable", true)
                put("stress_short_text", "STR 84!")
                put("stress_label", "Suppressed stress score")
                put("stress_at_ms", 200_000L)
            },
            nowMs = 200_000L
        )

        assertFalse(event.getBoolean("stress_available"))
        assertFalse(event.getBoolean("stress_fresh"))
        assertFalse(event.getBoolean("stress_displayable"))
        assertEquals("unavailable", event.getString("stress_confidence_tier"))
        assertEquals("unavailable", event.getString("stress_display_state"))
        assertFalse(event.has("stress_score"))
        assertEquals("Suppressed stress score", event.getString("stress_label"))
    }

    @Test
    fun stressEventDoesNotInventFreshTimestampWhenStressTimestampIsMissing() {
        val event = HealthStressEvent.toJson(
            JSONObject().apply {
                put("stress_score", 84)
                put("stress_level", "high")
                put("stress_confidence", 0.86)
                put("stress_short_text", "STR 84!")
                put("stress_label", "High stress 84")
            },
            nowMs = 500_000L
        )

        assertTrue(event.getBoolean("stress_available"))
        assertFalse(event.getBoolean("stress_displayable"))
        assertEquals("strong", event.getString("stress_confidence_tier"))
        assertEquals("missing_timestamp", event.getString("stress_display_state"))
        assertEquals(0L, event.getLong("stress_at_ms"))
        assertFalse(event.has("stress_stale_after_ms"))
        assertFalse(event.getBoolean("stress_fresh"))
        assertEquals(84, event.getInt("stress_score"))
    }

    @Test
    fun stressEventKeepsSourceProvenancedHeartRateWhenAvailabilityIsWaiting() {
        val event = HealthStressEvent.toJson(
            JSONObject().apply {
                put("stress_score", 84)
                put("stress_level", "high")
                put("stress_confidence", 0.86)
                put("stress_short_text", "STR 84!")
                put("stress_label", "High stress 84")
                put("stress_at_ms", 200_000L)
                put("heart_rate_available", false)
                put("heart_rate_bpm", 132.0)
                put("heart_rate_at_ms", 199_500L)
                put("heart_rate_source", "health_services_measure")
                put("heart_rate_availability_source", "sensor_type_heart_rate")
                put("heart_rate_availability_reason", "waiting for heart-rate samples")
            },
            nowMs = 200_000L
        )

        assertFalse(event.getBoolean("heart_rate_available"))
        assertTrue(event.getBoolean("heart_rate_fresh"))
        assertEquals(132.0, event.getDouble("heart_rate_bpm"), 0.001)
        assertEquals(
            listOf("hr=132", "hr_source=health_services_measure"),
            event.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun stressEventKeepsSparsePixelWatchOffWristAvailabilityInDriveSignal() {
        val event = HealthStressEvent.toJson(
            JSONObject().apply {
                put("heart_rate_available", false)
                put("heart_rate_availability_source", "health_services_measure")
                put("heart_rate_availability_reason", "UNAVAILABLE_DEVICE_OFF_BODY")
                put("heart_rate_availability_at_ms", 100_000L)
            },
            nowMs = 230_000L
        )

        assertFalse(event.getBoolean("heart_rate_fresh"))
        assertEquals("Off wrist", event.getString("heart_rate_presentation_visible_text"))
        assertEquals("unavailable_device_off_body", event.getString("heart_rate_presentation_reason"))
        assertEquals(
            listOf(
                "hr_unavailable_reason=unavailable_device_off_body",
                "hr_availability_source=health_services_measure"
            ),
            event.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun stressEventOmitsSourceLessHeartRateWhenAvailabilityIsFalse() {
        val event = HealthStressEvent.toJson(
            JSONObject().apply {
                put("stress_score", 84)
                put("stress_level", "high")
                put("stress_confidence", 0.86)
                put("stress_short_text", "STR 84!")
                put("stress_label", "High stress 84")
                put("stress_at_ms", 200_000L)
                put("heart_rate_available", false)
                put("heart_rate_bpm", 132.0)
                put("heart_rate_at_ms", 199_500L)
            },
            nowMs = 200_000L
        )

        assertFalse(event.getBoolean("heart_rate_available"))
        assertFalse(event.getBoolean("heart_rate_fresh"))
        assertFalse(event.has("heart_rate_bpm"))
        assertEquals(emptyList<String>(), event.getJSONArray("stress_signal").toStringList())
    }

    @Test
    fun stressEventOmitsAcceptedHrvWhenAvailabilityIsFalse() {
        val event = HealthStressEvent.toJson(
            JSONObject().apply {
                put("stress_score", 84)
                put("stress_level", "high")
                put("stress_confidence", 0.86)
                put("stress_short_text", "STR 84!")
                put("stress_label", "High stress 84")
                put("stress_at_ms", 200_000L)
                put("hrv_available", false)
                put("hrv_rmssd_ms", 12.0)
                put("hrv_at_ms", 199_500L)
            },
            nowMs = 200_000L
        )

        assertFalse(event.getBoolean("hrv_available"))
        assertFalse(event.getBoolean("hrv_fresh"))
        assertFalse(event.has("hrv_rmssd_ms"))
        assertEquals(emptyList<String>(), event.getJSONArray("stress_signal").toStringList())
    }

    @Test
    fun stressEventIncludesLowQualityAcceptedHrvWithQualityEvidence() {
        val event = HealthStressEvent.toJson(
            JSONObject().apply {
                put("stress_score", 84)
                put("stress_level", "high")
                put("stress_confidence", 0.86)
                put("stress_short_text", "STR 84!")
                put("stress_label", "High stress 84")
                put("stress_at_ms", 200_000L)
                put("hrv_available", true)
                put("hrv_source", "sensor_type_heart_beat")
                put("hrv_rmssd_ms", 12.0)
                put("hrv_at_ms", 199_500L)
                put("hrv_quality", 0.20)
            },
            nowMs = 200_000L
        )

        assertTrue(event.getBoolean("hrv_available"))
        assertTrue(event.getBoolean("hrv_fresh"))
        assertEquals(12.0, event.getDouble("hrv_rmssd_ms"), 0.001)
        assertEquals(0.20, event.getDouble("hrv_quality"), 0.001)
        assertEquals(
            listOf("rmssd=12", "hrv_source=sensor_type_heart_beat", "hrv_q=0.20"),
            event.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun stressEventKeepsActiveActivityStateAuditOnlyWithoutFreshMovementRate() {
        val event = HealthStressEvent.toJson(
            JSONObject().apply {
                put("stress_level", "unknown")
                put("stress_confidence", 0.0)
                put("stress_short_text", "STR --")
                put("stress_label", "Stress unavailable during movement")
                put("stress_at_ms", 200_000L)
                put("activity_state", "USER_ACTIVITY_ACTIVE")
                put("activity_at_ms", 199_500L)
                put("steps_per_min", 42.0)
            },
            nowMs = 200_000L
        )

        assertFalse(event.getBoolean("movement_fresh"))
        assertFalse(event.getBoolean("movement_active"))
        assertFalse(event.has("movement_at_ms"))
        assertFalse(event.has("steps_per_min"))
        assertEquals("USER_ACTIVITY_ACTIVE", event.getString("activity_state"))
        assertEquals(
            listOf("activity=USER_ACTIVITY_ACTIVE"),
            event.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun stressEventIncludesFreshRejectedHeartRateDiagnostics() {
        val event = HealthStressEvent.toJson(
            JSONObject().apply {
                put("stress_level", "unknown")
                put("stress_confidence", 0.0)
                put("stress_short_text", "STR --")
                put("stress_label", "Stress unknown")
                put("stress_at_ms", 200_000L)
                put("heart_rate_bpm", 78.0)
                put("heart_rate_at_ms", 1_000L)
                put("heart_rate_rejected_bpm", 158.0)
                put("heart_rate_rejected_at_ms", 199_500L)
                put("heart_rate_rejected_sample_at_ms", 206_000L)
                put("heart_rate_rejected_source", "health_services_passive")
                put("heart_rate_rejected_accuracy", "SensorAccuracy(1)")
                put("heart_rate_rejected_reason", "abrupt_non_exercise_step")
                put("heart_rate_rejected_previous_bpm", 78.0)
                put("heart_rate_rejected_previous_at_ms", 195_000L)
                put("heart_rate_rejected_elapsed_ms", 4_500L)
            },
            nowMs = 200_000L
        )

        assertFalse(event.getBoolean("heart_rate_fresh"))
        assertTrue(event.getBoolean("heart_rate_rejected_fresh"))
        assertFalse(event.has("heart_rate_bpm"))
        assertEquals(158.0, event.getDouble("heart_rate_rejected_bpm"), 0.001)
        assertEquals(206_000L, event.getLong("heart_rate_rejected_sample_at_ms"))
        assertEquals("health_services_passive", event.getString("heart_rate_rejected_source"))
        assertEquals("SensorAccuracy(1)", event.getString("heart_rate_rejected_accuracy"))
        assertEquals("abrupt_non_exercise_step", event.getString("heart_rate_rejected_reason"))
        assertEquals(78.0, event.getDouble("heart_rate_rejected_previous_bpm"), 0.001)
        assertEquals(195_000L, event.getLong("heart_rate_rejected_previous_at_ms"))
        assertEquals(4_500L, event.getLong("heart_rate_rejected_elapsed_ms"))
        assertEquals(
            listOf(
                "hr_rejected=abrupt_non_exercise_step",
                "hr_rejected_bpm=158",
                "hr_rejected_source=health_services_passive",
                "hr_rejected_accuracy=sensoraccuracy_1"
            ),
            event.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun stressEventPreservesRawInvalidCurrentVitalsForDiagnostics() {
        val event = HealthStressEvent.toJson(
            JSONObject().apply {
                put("stress_level", "unknown")
                put("stress_confidence", 0.0)
                put("stress_short_text", "STR --")
                put("stress_label", "Stress unknown")
                put("stress_at_ms", 200_000L)
                put("heart_rate_available", true)
                put("heart_rate_bpm", 500.0)
                put("heart_rate_at_ms", 199_500L)
                put("heart_rate_1m_avg_bpm", 500.0)
                put("hrv_available", true)
                put("hrv_source", "sensor_type_heart_beat")
                put("hrv_rmssd_ms", 400.0)
                put("hrv_at_ms", 199_500L)
                put("hrv_quality", 0.90)
                put("hrv_1m_avg_ms", 400.0)
            },
            nowMs = 200_000L
        )

        assertFalse(event.getBoolean("heart_rate_fresh"))
        assertTrue(event.getBoolean("heart_rate_invalid_value_fresh"))
        assertFalse(event.has("heart_rate_bpm"))
        assertFalse(event.has("heart_rate_1m_avg_bpm"))
        assertEquals(500.0, event.getDouble("heart_rate_invalid_bpm"), 0.001)
        assertEquals(199_500L, event.getLong("heart_rate_invalid_at_ms"))
        assertFalse(event.getBoolean("hrv_fresh"))
        assertTrue(event.getBoolean("hrv_invalid_value_fresh"))
        assertFalse(event.has("hrv_rmssd_ms"))
        assertFalse(event.has("hrv_1m_avg_ms"))
        assertEquals(400.0, event.getDouble("hrv_invalid_rmssd_ms"), 0.001)
        assertEquals(199_500L, event.getLong("hrv_invalid_at_ms"))
        assertEquals(
            listOf("hr_invalid_value", "hrv_invalid_value"),
            event.getJSONArray("stress_signal").toStringList()
        )
        assertTrue(event.getString("stress_signature").endsWith("|score_missing||hr_invalid_value,hrv_invalid_value"))
    }

    @Test
    fun stressEventPreservesRawInvalidStressScoreForDiagnostics() {
        val event = HealthStressEvent.toJson(
            JSONObject().apply {
                put("stress_available", true)
                put("stress_score", 160)
                put("stress_displayable", true)
                put("stress_level", "high")
                put("stress_confidence", 0.90)
                put("stress_short_text", "STR 160!")
                put("stress_label", "High stress 160")
                put("stress_at_ms", 199_500L)
            },
            nowMs = 200_000L
        )

        assertFalse(event.getBoolean("stress_available"))
        assertFalse(event.getBoolean("stress_fresh"))
        assertTrue(event.getBoolean("stress_invalid_score_fresh"))
        assertEquals("invalid", event.getString("stress_display_state"))
        assertEquals(listOf("score_invalid"), event.getJSONArray("stress_display_blockers").toStringList())
        assertEquals(160, event.getInt("stress_invalid_score"))
        assertEquals(199_500L, event.getLong("stress_invalid_at_ms"))
        assertFalse(event.has("stress_score"))
        assertFalse(event.has("stress_short_text"))
        assertFalse(event.has("stress_label"))
        assertFalse(event.has("stress_at_ms"))
        assertEquals(
            listOf("stress_invalid_score=160"),
            event.getJSONArray("stress_signal").toStringList()
        )
        assertEquals(
            "no_score|invalid|unavailable|hidden|score_invalid||stress_invalid_score=160",
            event.getString("stress_signature")
        )
    }

    @Test
    fun stressEventUsesValidatedScoreCopyInsteadOfMalformedBridgeText() {
        val event = HealthStressEvent.toJson(
            JSONObject().apply {
                put("stress_available", true)
                put("stress_score", 62)
                put("stress_displayable", true)
                put("stress_level", "high")
                put("stress_confidence", 0.70)
                put("stress_short_text", "STR 160!")
                put("stress_label", "High stress 160")
                put("stress_at_ms", 199_500L)
            },
            nowMs = 200_000L
        )

        assertTrue(event.getBoolean("stress_available"))
        assertEquals(62, event.getInt("stress_score"))
        assertEquals("elevated", event.getString("stress_level"))
        assertEquals("STR 62", event.getString("stress_short_text"))
        assertEquals("Elevated stress 62", event.getString("stress_label"))
        assertFalse(event.toString().contains("160"))
    }

    @Test
    fun stressEventDoesNotReAddMalformedStressCopyWhenInvalidScoreIsStale() {
        val event = HealthStressEvent.toJson(
            JSONObject().apply {
                put("stress_available", true)
                put("stress_score", 160)
                put("stress_displayable", true)
                put("stress_level", "high")
                put("stress_confidence", 0.90)
                put("stress_short_text", "STR 160!")
                put("stress_label", "High stress 160")
                put("stress_at_ms", 10_000L)
            },
            nowMs = 500_000L
        )

        assertFalse(event.getBoolean("stress_available"))
        assertFalse(event.getBoolean("stress_fresh"))
        assertFalse(event.getBoolean("stress_invalid_score_fresh"))
        assertEquals("invalid", event.getString("stress_display_state"))
        assertEquals(listOf("score_invalid"), event.getJSONArray("stress_display_blockers").toStringList())
        assertFalse(event.has("stress_invalid_score"))
        assertFalse(event.has("stress_score"))
        assertFalse(event.has("stress_short_text"))
        assertFalse(event.has("stress_label"))
        assertFalse(event.has("stress_at_ms"))
        assertEquals(
            "no_score|invalid|unavailable|hidden|score_invalid||",
            event.getString("stress_signature")
        )
    }

    @Test
    fun stressEventIncludesFreshRejectedHrvDiagnosticsWithoutTreatingItAsFreshHrv() {
        val event = HealthStressEvent.toJson(
            JSONObject().apply {
                put("stress_level", "unknown")
                put("stress_confidence", 0.0)
                put("stress_short_text", "STR --")
                put("stress_label", "Stress unknown")
                put("stress_at_ms", 500_000L)
                put("hrv_rmssd_ms", 32.0)
                put("hrv_at_ms", 1_000L)
                put("hrv_rmssd_rejected_ms", 12.0)
                put("hrv_rmssd_rejected_at_ms", 499_500L)
                put("hrv_rmssd_rejected_source", "sensor_type_heart_beat")
                put("hrv_rmssd_rejected_reason", "low_quality")
                put("hrv_rmssd_rejected_quality", 0.42)
                put("hrv_rmssd_rejected_window_ms", 24_000.0)
                put("hrv_rmssd_rejected_mean_heart_rate_bpm", 78.0)
                put("hrv_rmssd_rejected_reference_heart_rate_bpm", 118.0)
                put("hrv_rmssd_rejected_reference_heart_rate_at_ms", 499_000L)
                put("hrv_rmssd_rejected_reference_heart_rate_source", "health_services_measure")
                put("hrv_rmssd_rejected_clean_rr_count", 25)
                put("hrv_rmssd_rejected_raw_rr_count", 42)
                put("hrv_rmssd_rejected_rr_count", 17)
                put("hrv_rmssd_rejected_low_confidence_rr_count", 9)
            },
            nowMs = 500_000L
        )

        assertFalse(event.getBoolean("hrv_fresh"))
        assertTrue(event.getBoolean("hrv_rejected_fresh"))
        assertFalse(event.has("hrv_rmssd_ms"))
        assertEquals(12.0, event.getDouble("hrv_rmssd_rejected_ms"), 0.001)
        assertEquals("sensor_type_heart_beat", event.getString("hrv_rmssd_rejected_source"))
        assertEquals("low_quality", event.getString("hrv_rmssd_rejected_reason"))
        assertEquals(0.42, event.getDouble("hrv_rmssd_rejected_quality"), 0.001)
        assertEquals(118.0, event.getDouble("hrv_rmssd_rejected_reference_heart_rate_bpm"), 0.001)
        assertEquals(499_000L, event.getLong("hrv_rmssd_rejected_reference_heart_rate_at_ms"))
        assertEquals(
            "health_services_measure",
            event.getString("hrv_rmssd_rejected_reference_heart_rate_source")
        )
        assertEquals(42, event.getInt("hrv_rmssd_rejected_raw_rr_count"))
        assertEquals(17, event.getInt("hrv_rmssd_rejected_rr_count"))
        assertEquals(9, event.getInt("hrv_rmssd_rejected_low_confidence_rr_count"))
        assertEquals(
            listOf(
                "hrv_rejected=low_quality",
                "hrv_rejected_source=sensor_type_heart_beat",
                "hrv_rejected_ref_hr=118",
                "hrv_rejected_ref_source=health_services_measure",
                "rmssd_rejected=12",
                "hrv_rejected_q=0.42",
                "hrv_rejected_rr=25/42",
                "hrv_rejected_low_conf_rr=9"
            ),
            event.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun stressEventIncludesRejectedHrvWindowEvenWithoutRmssdValue() {
        val event = HealthStressEvent.toJson(
            JSONObject().apply {
                put("stress_level", "unknown")
                put("stress_confidence", 0.0)
                put("stress_short_text", "STR --")
                put("stress_label", "Stress unknown")
                put("stress_at_ms", 500_000L)
                put("hrv_rmssd_rejected_at_ms", 499_500L)
                put("hrv_rmssd_rejected_reason", "insufficient_clean_rr")
                put("hrv_rmssd_rejected_quality", 0.18)
                put("hrv_rmssd_rejected_window_ms", 0.0)
                put("hrv_rmssd_rejected_clean_rr_count", 0)
                put("hrv_rmssd_rejected_raw_rr_count", 30)
                put("hrv_rmssd_rejected_rr_count", 30)
                put("hrv_rmssd_rejected_low_confidence_rr_count", 30)
            },
            nowMs = 500_000L
        )

        assertFalse(event.getBoolean("hrv_fresh"))
        assertTrue(event.getBoolean("hrv_rejected_fresh"))
        assertFalse(event.has("hrv_rmssd_rejected_ms"))
        assertEquals("insufficient_clean_rr", event.getString("hrv_rmssd_rejected_reason"))
        assertEquals(0, event.getInt("hrv_rmssd_rejected_clean_rr_count"))
        assertEquals(30, event.getInt("hrv_rmssd_rejected_raw_rr_count"))
        assertEquals(30, event.getInt("hrv_rmssd_rejected_low_confidence_rr_count"))
        assertEquals(
            listOf(
                "hrv_rejected=insufficient_clean_rr",
                "hrv_rejected_q=0.18",
                "hrv_rejected_rr=0/30",
                "hrv_rejected_low_conf_rr=30"
            ),
            event.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun stressEventKeepsFreshRejectedHrvDiagnosticsWhenReasonIsMissing() {
        val event = HealthStressEvent.toJson(
            JSONObject().apply {
                put("stress_level", "unknown")
                put("stress_confidence", 0.0)
                put("stress_short_text", "STR --")
                put("stress_label", "Stress unknown")
                put("stress_at_ms", 500_000L)
                put("hrv_rmssd_rejected_ms", 12.0)
                put("hrv_rmssd_rejected_at_ms", 499_500L)
                put("hrv_rmssd_rejected_clean_rr_count", 3)
                put("hrv_rmssd_rejected_raw_rr_count", 8)
            },
            nowMs = 500_000L
        )

        assertTrue(event.getBoolean("hrv_rejected_fresh"))
        assertEquals(12.0, event.getDouble("hrv_rmssd_rejected_ms"), 0.001)
        assertFalse(event.has("hrv_rmssd_rejected_reason"))
        assertEquals(3, event.getInt("hrv_rmssd_rejected_clean_rr_count"))
        assertEquals(8, event.getInt("hrv_rmssd_rejected_raw_rr_count"))
        assertEquals(
            listOf(
                "rmssd_rejected=12",
                "hrv_rejected_rr=3/8"
            ),
            event.getJSONArray("stress_signal").toStringList()
        )
    }

    @Test
    fun stressEventIncludesFreshRejectedPassiveDiagnostics() {
        val event = HealthStressEvent.toJson(
            JSONObject().apply {
                put("stress_level", "unknown")
                put("stress_confidence", 0.0)
                put("stress_short_text", "STR --")
                put("stress_label", "Stress unknown")
                put("stress_at_ms", 500_000L)
                put("daily_metric_rejected_metric", "distance_daily_m")
                put("daily_metric_rejected_value", 99_999.0)
                put("daily_metric_rejected_at_ms", 499_500L)
                put("daily_metric_rejected_sample_at_ms", 506_000L)
                put("daily_metric_rejected_source", "health_services_passive")
                put("daily_metric_rejected_reason", "future_timestamp")
                put("user_activity_rejected_state", "USER_ACTIVITY_EXERCISE")
                put("user_activity_rejected_exercise_type", "BIKING")
                put("user_activity_rejected_at_ms", 499_600L)
                put("user_activity_rejected_sample_at_ms", 506_100L)
                put("user_activity_rejected_source", "health_services")
                put("user_activity_rejected_reason", "future_timestamp")
            },
            nowMs = 500_000L
        )

        assertTrue(event.getBoolean("daily_metric_rejected_fresh"))
        assertEquals("distance_daily_m", event.getString("daily_metric_rejected_metric"))
        assertEquals(99_999.0, event.getDouble("daily_metric_rejected_value"), 0.001)
        assertEquals(499_500L, event.getLong("daily_metric_rejected_at_ms"))
        assertEquals(506_000L, event.getLong("daily_metric_rejected_sample_at_ms"))
        assertEquals("health_services_passive", event.getString("daily_metric_rejected_source"))
        assertEquals("future_timestamp", event.getString("daily_metric_rejected_reason"))
        assertTrue(event.getBoolean("user_activity_rejected_fresh"))
        assertEquals("USER_ACTIVITY_EXERCISE", event.getString("user_activity_rejected_state"))
        assertEquals("BIKING", event.getString("user_activity_rejected_exercise_type"))
        assertEquals(499_600L, event.getLong("user_activity_rejected_at_ms"))
        assertEquals(506_100L, event.getLong("user_activity_rejected_sample_at_ms"))
        assertEquals("health_services", event.getString("user_activity_rejected_source"))
        assertEquals("future_timestamp", event.getString("user_activity_rejected_reason"))
        assertEquals(emptyList<String>(), event.getJSONArray("stress_signal").toStringList())
    }

    @Test
    fun stressEmissionDecisionSendsFirstUnavailableAndThenHoldsCadenceForScoreTransitions() {
        assertTrue(
            HealthStressEvent.shouldEmit(
                nowMs = 1_000L,
                lastAtMs = 0L,
                currentScore = null,
                lastScoreKey = HealthStressEvent.NO_SCORE_KEY,
                force = false,
                intervalMs = 60_000L,
                scoreDelta = 10
            )
        )
        assertFalse(
            HealthStressEvent.shouldEmit(
                nowMs = 20_000L,
                lastAtMs = 1_000L,
                currentScore = null,
                lastScoreKey = HealthStressEvent.NO_SCORE_KEY,
                force = false,
                intervalMs = 60_000L,
                scoreDelta = 10
            )
        )
        assertFalse(
            HealthStressEvent.shouldEmit(
                nowMs = 20_000L,
                lastAtMs = 1_000L,
                currentScore = 74,
                lastScoreKey = HealthStressEvent.NO_SCORE_KEY,
                force = false,
                intervalMs = 60_000L,
                scoreDelta = 10
            )
        )
        assertFalse(
            HealthStressEvent.shouldEmit(
                nowMs = 20_000L,
                lastAtMs = 1_000L,
                currentScore = null,
                lastScoreKey = 74,
                force = false,
                intervalMs = 60_000L,
                scoreDelta = 10
            )
        )
        assertTrue(
            HealthStressEvent.shouldEmit(
                nowMs = 61_000L,
                lastAtMs = 1_000L,
                currentScore = 74,
                lastScoreKey = HealthStressEvent.NO_SCORE_KEY,
                force = false,
                intervalMs = 60_000L,
                scoreDelta = 10
            )
        )
        assertFalse(
            HealthStressEvent.shouldEmit(
                nowMs = 500L,
                lastAtMs = 20_000L,
                currentScore = null,
                lastScoreKey = HealthStressEvent.NO_SCORE_KEY,
                force = false,
                intervalMs = 60_000L,
                scoreDelta = 10
            )
        )
    }

    @Test
    fun stressEmissionDecisionUsesLowRateKeepaliveForUnchangedStressEvidence() {
        assertFalse(
            HealthStressEvent.shouldEmit(
                nowMs = 61_000L,
                lastAtMs = 1_000L,
                currentScore = 68,
                lastScoreKey = 68,
                currentSignature = "score_elevated|available|strong|displayable||mixed|",
                lastSignature = "score_elevated|available|strong|displayable||mixed|",
                force = false,
                intervalMs = 60_000L,
                scoreDelta = 10,
                keepaliveIntervalMs = 5 * 60 * 1000L
            )
        )
        assertTrue(
            HealthStressEvent.shouldEmit(
                nowMs = 301_000L,
                lastAtMs = 1_000L,
                currentScore = 68,
                lastScoreKey = 68,
                currentSignature = "score_elevated|available|strong|displayable||mixed|",
                lastSignature = "score_elevated|available|strong|displayable||mixed|",
                force = false,
                intervalMs = 60_000L,
                scoreDelta = 10,
                keepaliveIntervalMs = 5 * 60 * 1000L
            )
        )
    }

    @Test
    fun stressEmissionDecisionLogsMaterialScoreChangesAtTheOneMinuteFloor() {
        assertFalse(
            HealthStressEvent.shouldEmit(
                nowMs = 61_000L,
                lastAtMs = 1_000L,
                currentScore = 73,
                lastScoreKey = 68,
                currentSignature = "score_elevated|available|strong|displayable||mixed|",
                lastSignature = "score_elevated|available|strong|displayable||mixed|",
                force = false,
                intervalMs = 60_000L,
                scoreDelta = 10,
                keepaliveIntervalMs = 5 * 60 * 1000L
            )
        )
        assertTrue(
            HealthStressEvent.shouldEmit(
                nowMs = 61_000L,
                lastAtMs = 1_000L,
                currentScore = 79,
                lastScoreKey = 68,
                currentSignature = "score_high|available|strong|displayable||mixed|",
                lastSignature = "score_elevated|available|strong|displayable||mixed|",
                force = false,
                intervalMs = 60_000L,
                scoreDelta = 10,
                keepaliveIntervalMs = 5 * 60 * 1000L
            )
        )
    }

    @Test
    fun stressEmissionDecisionDoesNotBypassCadenceForOutOfOrderTimestamps() {
        assertFalse(
            HealthStressEvent.shouldEmit(
                nowMs = 99_000L,
                lastAtMs = 100_000L,
                currentScore = 34,
                lastScoreKey = 35,
                currentSignature = "score_low|blocked|weak|hidden|confidence_below_0_55|heart_rate|",
                lastSignature = "score_steady|blocked|weak|hidden|confidence_below_0_55|heart_rate|",
                force = false,
                intervalMs = 60_000L,
                scoreDelta = 10
            )
        )
        assertTrue(
            HealthStressEvent.shouldEmit(
                nowMs = 99_000L,
                lastAtMs = 100_000L,
                currentScore = 34,
                lastScoreKey = 35,
                currentSignature = "score_low|blocked|weak|hidden|confidence_below_0_55|heart_rate|",
                lastSignature = "score_steady|blocked|weak|hidden|confidence_below_0_55|heart_rate|",
                force = true,
                intervalMs = 60_000L,
                scoreDelta = 10
            )
        )
    }

    @Test
    fun stressEmissionDecisionHoldsSignatureTransitionsUntilCadenceAllowsNextLog() {
        assertFalse(
            HealthStressEvent.shouldEmit(
                nowMs = 20_000L,
                lastAtMs = 1_000L,
                currentScore = null,
                lastScoreKey = HealthStressEvent.NO_SCORE_KEY,
                currentSignature = "no_score|unavailable|unavailable|hidden|hr_unavailable,hrv_unavailable|",
                lastSignature = "no_score|unavailable|unavailable|hidden|hr_unavailable,hrv_unavailable|",
                force = false,
                intervalMs = 60_000L,
                scoreDelta = 10
            )
        )
        assertFalse(
            HealthStressEvent.shouldEmit(
                nowMs = 20_000L,
                lastAtMs = 1_000L,
                currentScore = null,
                lastScoreKey = HealthStressEvent.NO_SCORE_KEY,
                currentSignature = "no_score|unavailable|unavailable|hidden|exercise_context_biking,hr_above_baseline_44bpm|",
                lastSignature = "no_score|unavailable|unavailable|hidden|hr_unavailable,hrv_unavailable|",
                force = false,
                intervalMs = 60_000L,
                scoreDelta = 10
            )
        )
        assertTrue(
            HealthStressEvent.shouldEmit(
                nowMs = 61_000L,
                lastAtMs = 1_000L,
                currentScore = null,
                lastScoreKey = HealthStressEvent.NO_SCORE_KEY,
                currentSignature = "no_score|unavailable|unavailable|hidden|exercise_context_biking,hr_above_baseline_44bpm|",
                lastSignature = "no_score|unavailable|unavailable|hidden|hr_unavailable,hrv_unavailable|",
                force = false,
                intervalMs = 60_000L,
                scoreDelta = 10
            )
        )
    }

    @Test
    fun stressSignatureDoesNotBypassScoreDeltaForMinorJitter() {
        val base = HealthMetricsLatest(
            stressScore = 78,
            stressAvailable = true,
            stressDisplayable = true,
            stressConfidence = 0.86,
            stressAtMs = 99_000L
        )
        val previous = HealthStressEvent.signature(base, nowMs = 100_000L)
        val jitter = HealthStressEvent.signature(base.copy(stressScore = 79), nowMs = 100_000L)

        assertEquals(previous, jitter)
        assertFalse(
            HealthStressEvent.shouldEmit(
                nowMs = 120_000L,
                lastAtMs = 100_000L,
                currentScore = 79,
                lastScoreKey = 78,
                currentSignature = jitter,
                lastSignature = previous,
                force = false,
                intervalMs = 600_000L,
                scoreDelta = 10
            )
        )
    }

    @Test
    fun stressSignatureStillBreaksThroughOnSeverityBandTransitions() {
        val base = HealthMetricsLatest(
            stressScore = 74,
            stressAvailable = true,
            stressDisplayable = true,
            stressConfidence = 0.86,
            stressAtMs = 99_000L
        )
        val elevated = HealthStressEvent.signature(base, nowMs = 100_000L)
        val high = HealthStressEvent.signature(base.copy(stressScore = 75), nowMs = 100_000L)

        assertTrue(elevated != high)
        assertFalse(
            HealthStressEvent.shouldEmit(
                nowMs = 120_000L,
                lastAtMs = 100_000L,
                currentScore = 75,
                lastScoreKey = 74,
                currentSignature = high,
                lastSignature = elevated,
                force = false,
                intervalMs = 600_000L,
                scoreDelta = 10
            )
        )
        assertTrue(
            HealthStressEvent.shouldEmit(
                nowMs = 700_000L,
                lastAtMs = 100_000L,
                currentScore = 75,
                lastScoreKey = 74,
                currentSignature = high,
                lastSignature = elevated,
                force = false,
                intervalMs = 600_000L,
                scoreDelta = 10
            )
        )
    }

    @Test
    fun stressSignatureIgnoresAcceptedSignalValueJitterForBatteryProfile() {
        val base = HealthMetricsLatest(
            stressScore = 78,
            stressAvailable = true,
            stressDisplayable = true,
            stressConfidence = 0.86,
            stressAtMs = 99_000L,
            heartRateAvailable = true,
            heartRateBpm = 101.0,
            heartRateAtMs = 99_500L,
            heartRateSource = "health_services_passive",
            heartRateAvg1mBpm = 100.0,
            heartRateAvg5mBpm = 97.0,
            heartRateTrendBpmPerMin = 2.0,
            heartRateSamples1m = 3,
            heartRateSamples5m = 6,
            heartRateBaselineBpm = 72.0,
            heartRateBaselineSamples = 8,
            hrvAvailable = true,
            hrvRmssdMs = 34.0,
            hrvAtMs = 99_600L,
            hrvSource = "sensor_type_heart_beat",
            hrvQuality = 0.88,
            hrvBaselineRmssdMs = 48.0,
            hrvBaselineSamples = 8
        )
        val previous = HealthStressEvent.signature(base, nowMs = 100_000L)
        val jitter = HealthStressEvent.signature(
            base.copy(
                heartRateBpm = 103.0,
                heartRateAvg1mBpm = 101.0,
                heartRateTrendBpmPerMin = 2.3,
                heartRateBaselineBpm = 72.4,
                hrvRmssdMs = 33.0,
                hrvQuality = 0.86,
                hrvBaselineRmssdMs = 47.5
            ),
            nowMs = 100_000L
        )

        assertEquals(previous, jitter)
        assertFalse(
            HealthStressEvent.shouldEmit(
                nowMs = 120_000L,
                lastAtMs = 100_000L,
                currentScore = 78,
                lastScoreKey = 78,
                currentSignature = jitter,
                lastSignature = previous,
                force = false,
                intervalMs = 600_000L,
                scoreDelta = 10
            )
        )
    }

    @Test
    fun stressSignatureIncludesFreshStressSignalDiagnostics() {
        val withoutDiagnostic = HealthStressEvent.signature(
            HealthMetricsLatest(
                stressAtMs = 100_000L
            ),
            nowMs = 100_000L
        )
        val withDiagnostic = HealthStressEvent.signature(
            HealthMetricsLatest(
                heartRateRejectedReason = "low_accuracy",
                heartRateRejectedAtMs = 99_500L,
                stressAtMs = 100_000L
            ),
            nowMs = 100_000L
        )

        assertEquals("no_score|unavailable|unavailable|hidden|score_missing||", withoutDiagnostic)
        assertEquals("no_score|unavailable|unavailable|hidden|score_missing||hr_rejected=low_accuracy", withDiagnostic)
        assertFalse(
            HealthStressEvent.shouldEmit(
                nowMs = 20_000L,
                lastAtMs = 1_000L,
                currentScore = null,
                lastScoreKey = HealthStressEvent.NO_SCORE_KEY,
                currentSignature = withDiagnostic,
                lastSignature = withoutDiagnostic,
                force = false,
                intervalMs = 60_000L,
                scoreDelta = 10
            )
        )
    }

    @Test
    fun stressSignatureProtectsFreshEdaDiagnostics() {
        val baseLatest = HealthMetricsLatest(stressAtMs = 100_000L)
        val withoutDiagnostic = HealthStressEvent.signature(baseLatest, nowMs = 100_000L)
        val withUnavailableEda = HealthStressEvent.signature(
            baseLatest.copy(
                edaAvailable = false,
                edaAvailabilityAtMs = 99_800L,
                edaAvailabilitySource = SAMSUNG_HEALTH_SENSOR_EDA_SOURCE,
                edaAvailabilityReason = "SDK_POLICY_ERROR"
            ),
            nowMs = 100_000L
        )
        val withRejectedEda = HealthStressEvent.signature(
            baseLatest.copy(
                edaAvailable = true,
                edaSkinConductanceUs = 18.0,
                edaAtMs = 99_700L,
                edaSource = SAMSUNG_HEALTH_SENSOR_EDA_SOURCE,
                edaSampleQuality = "low_signal_quality"
            ),
            nowMs = 100_000L
        )

        assertFalse(withoutDiagnostic.contains("eda_unavailable_reason="))
        assertTrue(withUnavailableEda.contains("eda_unavailable_reason=sdk_policy_error"))
        assertTrue(withUnavailableEda.contains("eda_availability_source=samsung_health_sensor_eda"))
        assertTrue(withRejectedEda.contains("eda_sample_rejected=low_signal_quality"))
        assertFalse(
            HealthStressEvent.shouldEmit(
                nowMs = 20_000L,
                lastAtMs = 1_000L,
                currentScore = null,
                lastScoreKey = HealthStressEvent.NO_SCORE_KEY,
                currentSignature = withUnavailableEda,
                lastSignature = withoutDiagnostic,
                force = false,
                intervalMs = 60_000L,
                scoreDelta = 10
            )
        )
        assertFalse(
            HealthStressEvent.shouldEmit(
                nowMs = 20_000L,
                lastAtMs = 1_000L,
                currentScore = null,
                lastScoreKey = HealthStressEvent.NO_SCORE_KEY,
                currentSignature = withRejectedEda,
                lastSignature = withoutDiagnostic,
                force = false,
                intervalMs = 60_000L,
                scoreDelta = 10
            )
        )
    }

    @Test
    fun stressSignatureProtectsRejectedHrvDiagnosticsWithoutAcceptedHrChurn() {
        val baseLatest = HealthMetricsLatest(
            heartRateAvailable = true,
            heartRateBpm = 101.0,
            heartRateAtMs = 99_500L,
            heartRateSource = "health_services_measure",
            heartRateAccuracy = "SensorAccuracy(2)",
            heartRateAvg1mBpm = 100.0,
            heartRateAvg5mBpm = 99.0,
            heartRateTrendBpmPerMin = 3.0,
            heartRateSamples1m = 3,
            heartRateSamples5m = 5,
            heartRateBaselineBpm = 70.0,
            heartRateBaselineSamples = 8,
            stressAtMs = 100_000L
        )
        val withoutDiagnostic = HealthStressEvent.signature(baseLatest, nowMs = 100_000L)
        val withRejectedHrv = HealthStressEvent.signature(
            baseLatest.copy(
                hrvRmssdRejectedAtMs = 99_800L,
                hrvRmssdRejectedReason = "current_rr_artifact",
                hrvRmssdRejectedCleanRrCount = 31,
                hrvRmssdRejectedRawRrCount = 32
            ),
            nowMs = 100_000L
        )

        assertFalse(withoutDiagnostic.contains("hr_base_n=8"))
        assertFalse(withoutDiagnostic.contains("hrv_rejected=current_rr_artifact"))
        assertTrue(withRejectedHrv.contains("hrv_rejected=current_rr_artifact"))
        assertTrue(withRejectedHrv.contains("hrv_rejected_rr=31/32"))
        assertFalse(withRejectedHrv.contains("hr_base_n=8"))
        assertFalse(
            HealthStressEvent.shouldEmit(
                nowMs = 120_000L,
                lastAtMs = 100_000L,
                currentScore = null,
                lastScoreKey = HealthStressEvent.NO_SCORE_KEY,
                currentSignature = withRejectedHrv,
                lastSignature = withoutDiagnostic,
                force = false,
                intervalMs = 60_000L,
                scoreDelta = 10
            )
        )
    }

    @Test
    fun stressSignatureProtectsHrvSourceMissingWithoutAcceptedHrChurn() {
        val baseLatest = HealthMetricsLatest(
            heartRateAvailable = true,
            heartRateBpm = 112.0,
            heartRateAtMs = 99_500L,
            heartRateSource = "health_services_measure",
            heartRateAccuracy = "SensorAccuracy(3)",
            heartRateAvg1mBpm = 110.0,
            heartRateAvg5mBpm = 88.0,
            heartRateTrendBpmPerMin = 3.5,
            heartRateSamples1m = 3,
            heartRateSamples5m = 5,
            heartRateBaselineBpm = 72.0,
            heartRateBaselineSamples = 9,
            stressAtMs = 100_000L
        )
        val withoutDiagnostic = HealthStressEvent.signature(baseLatest, nowMs = 100_000L)
        val withSourceMissing = HealthStressEvent.signature(
            baseLatest.copy(
                hrvAvailable = true,
                hrvRmssdMs = 42.0,
                hrvAtMs = 99_800L
            ),
            nowMs = 100_000L
        )

        assertFalse(withoutDiagnostic.contains("hr_base=72"))
        assertFalse(withoutDiagnostic.contains("hrv_source_missing"))
        assertTrue(withSourceMissing.contains("hrv_source_missing"))
        assertFalse(withSourceMissing.contains("hr_base=72"))
        assertFalse(
            HealthStressEvent.shouldEmit(
                nowMs = 120_000L,
                lastAtMs = 100_000L,
                currentScore = null,
                lastScoreKey = HealthStressEvent.NO_SCORE_KEY,
                currentSignature = withSourceMissing,
                lastSignature = withoutDiagnostic,
                force = false,
                intervalMs = 60_000L,
                scoreDelta = 10
            )
        )
    }

    @Test
    fun stressSignatureProtectsFutureHrvSourceMissingWithoutAcceptedHrChurn() {
        val baseLatest = HealthMetricsLatest(
            heartRateAvailable = true,
            heartRateBpm = 112.0,
            heartRateAtMs = 99_500L,
            heartRateSource = "health_services_measure",
            heartRateAccuracy = "SensorAccuracy(3)",
            heartRateAvg1mBpm = 110.0,
            heartRateAvg5mBpm = 88.0,
            heartRateTrendBpmPerMin = 3.5,
            heartRateSamples1m = 3,
            heartRateSamples5m = 5,
            heartRateBaselineBpm = 72.0,
            heartRateBaselineSamples = 9,
            stressAtMs = 100_000L
        )
        val withoutDiagnostic = HealthStressEvent.signature(baseLatest, nowMs = 100_000L)
        val withFutureSourceMissing = HealthStressEvent.signature(
            baseLatest.copy(
                hrvAvailable = true,
                hrvRmssdMs = 42.0,
                hrvAtMs = 106_000L
            ),
            nowMs = 100_000L
        )

        assertFalse(withoutDiagnostic.contains("hr_base=72"))
        assertFalse(withoutDiagnostic.contains("hrv_source_missing"))
        assertFalse(withoutDiagnostic.contains("hrv_timestamp=future"))
        assertTrue(withFutureSourceMissing.contains("hrv_source_missing"))
        assertTrue(withFutureSourceMissing.contains("hrv_timestamp=future"))
        assertFalse(withFutureSourceMissing.contains("hr_base=72"))
        assertFalse(
            HealthStressEvent.shouldEmit(
                nowMs = 120_000L,
                lastAtMs = 100_000L,
                currentScore = null,
                lastScoreKey = HealthStressEvent.NO_SCORE_KEY,
                currentSignature = withFutureSourceMissing,
                lastSignature = withoutDiagnostic,
                force = false,
                intervalMs = 60_000L,
                scoreDelta = 10
            )
        )
    }

    @Test
    fun stressSignatureIncludesDisplayBlockersSoBlockerTransitionsEmit() {
        val producerBlocked = HealthStressEvent.signature(
            HealthMetricsLatest(
                stressScore = 78,
                stressAvailable = true,
                stressDisplayable = true,
                stressConfidence = 0.86,
                stressAtMs = 99_000L,
                stressDisplayBlockers = listOf("producer_displayable_false")
            ),
            nowMs = 100_000L
        )
        val trendBlocked = HealthStressEvent.signature(
            HealthMetricsLatest(
                stressScore = 78,
                stressAvailable = true,
                stressDisplayable = true,
                stressConfidence = 0.86,
                stressAtMs = 99_000L,
                stressDisplayBlockers = listOf("hrv_only_not_sustained")
            ),
            nowMs = 100_000L
        )

        assertEquals("score_high|blocked|strong|hidden|producer_displayable_false||", producerBlocked)
        assertEquals("score_high|blocked|strong|hidden|hrv_only_not_sustained||", trendBlocked)
        assertFalse(
            HealthStressEvent.shouldEmit(
                nowMs = 20_000L,
                lastAtMs = 1_000L,
                currentScore = 78,
                lastScoreKey = 78,
                currentSignature = trendBlocked,
                lastSignature = producerBlocked,
                force = false,
                intervalMs = 60_000L,
                scoreDelta = 10
            )
        )
    }

    @Test
    fun stressSignatureIncludesFreshInsightCopySoDriveGetsExplanationChanges() {
        val base = HealthMetricsLatest(
            stressScore = 78,
            stressAvailable = true,
            stressDisplayable = true,
            stressConfidence = 0.86,
            stressAtMs = 99_000L,
            stressPrimaryDriver = StressInsightSummary.DRIVER_HRV,
            stressInsightTitle = "Body strain",
            stressInsightHeadline = "Reduce input now",
            stressInsightMessage = "Keep the next minute quiet."
        )
        val original = HealthStressEvent.signature(base, nowMs = 100_000L)
        val changed = HealthStressEvent.signature(
            base.copy(stressInsightMessage = "Breathe before the next action."),
            nowMs = 100_000L
        )

        assertTrue(
            original.contains(
                "insight=hrv~Body strain~Reduce input now~Keep the next minute quiet."
            )
        )
        assertTrue(original != changed)
        assertFalse(
            HealthStressEvent.shouldEmit(
                nowMs = 20_000L,
                lastAtMs = 1_000L,
                currentScore = 78,
                lastScoreKey = 78,
                currentSignature = changed,
                lastSignature = original,
                force = false,
                intervalMs = 60_000L,
                scoreDelta = 10
            )
        )
    }

    @Test
    fun staleStressInsightCopyStaysOutOfSignature() {
        val signature = HealthStressEvent.signature(
            HealthMetricsLatest(
                stressScore = 78,
                stressAvailable = true,
                stressDisplayable = true,
                stressConfidence = 0.86,
                stressAtMs = 1_000L,
                stressPrimaryDriver = StressInsightSummary.DRIVER_HRV,
                stressInsightTitle = "Body strain",
                stressInsightHeadline = "Reduce input now",
                stressInsightMessage = "Keep the next minute quiet."
            ),
            nowMs = 500_000L
        )

        assertFalse(signature.contains("insight="))
    }

    @Test
    fun stressSignatureTreatsExplicitDisplayBlockersAsHidden() {
        val signature = HealthStressEvent.signature(
            HealthMetricsLatest(
                stressScore = 78,
                stressAvailable = true,
                stressDisplayable = true,
                stressConfidence = 0.86,
                stressAtMs = 99_000L,
                stressDrivers = listOf("stress_signals_time_skewed"),
                stressDisplayBlockers = listOf("stress_signals_time_skewed")
            ),
            nowMs = 100_000L
        )

        assertEquals(
            "score_high|blocked|strong|hidden|stress_signals_time_skewed|stress_signals_time_skewed|",
            signature
        )
    }

    @Test
    fun stressSignatureTreatsUnsustainedSingleSignalDriversAsHidden() {
        val signature = HealthStressEvent.signature(
            HealthMetricsLatest(
                stressScore = 84,
                stressAvailable = true,
                stressDisplayable = true,
                stressConfidence = 0.86,
                stressAtMs = 99_000L,
                stressDrivers = listOf("hrv_only_not_sustained")
            ),
            nowMs = 100_000L
        )

        assertEquals(
            "score_high|blocked|strong|hidden|hrv_only_not_sustained|hrv_only_not_sustained|",
            signature
        )
    }

    private fun JSONArray.toStringList(): List<String> {
        return buildList {
            for (i in 0 until length()) add(getString(i))
        }
    }
}
