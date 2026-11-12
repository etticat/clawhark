package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject

data class HealthSensorCapability(
    val key: String,
    val sensorType: Int,
    val name: String,
    val vendor: String?,
    val version: Int,
    val stringType: String? = null,
    val requiredPermission: String? = null,
    val reportingMode: Int? = null,
    val isWakeUpSensor: Boolean? = null,
    val minDelayUs: Int? = null,
    val maxDelayUs: Int? = null,
    val fifoReservedEventCount: Int? = null,
    val fifoMaxEventCount: Int? = null,
    val resolution: Float? = null,
    val powerMa: Float? = null
)

data class HealthCapabilitySnapshot(
    val source: String,
    val atMs: Long,
    val watchManufacturer: String? = null,
    val watchBrand: String? = null,
    val watchModel: String? = null,
    val watchDevice: String? = null,
    val androidSdkInt: Int? = null,
    val appTargetSdkInt: Int? = null,
    val measureDataTypes: List<String> = emptyList(),
    val passiveDataTypes: List<String> = emptyList(),
    val samsungTrackerTypes: List<String> = emptyList(),
    val samsungStartedTrackerTypes: List<String> = emptyList(),
    val samsungTrackerStartErrors: List<String> = emptyList(),
    val samsungSdkTrackerTypes: List<String> = emptyList(),
    val samsungSdkValueKeys: List<String> = emptyList(),
    val samsungHeartRateContinuousValueKeys: List<String> = emptyList(),
    val samsungEdaContinuousValueKeys: List<String> = emptyList(),
    val samsungCorePermissions: List<String> = emptyList(),
    val samsungAdvancedPermissions: List<String> = emptyList(),
    val samsungMissingCorePermissions: List<String> = emptyList(),
    val samsungMissingAdvancedPermissions: List<String> = emptyList(),
    val samsungSdkAvailable: Boolean? = null,
    val samsungPlatformConnected: Boolean? = null,
    val samsungConnectionErrorCode: Int? = null,
    val samsungConnectionErrorName: String? = null,
    val samsungConnectionResolutionAvailable: Boolean? = null,
    val sensors: List<HealthSensorCapability> = emptyList(),
    val error: String? = null
) {
    fun toJson(): JSONObject {
        return JSONObject().apply {
            put("type", "health_capabilities")
            put("timestamp_ms", atMs)
            put("source", source)
            watchManufacturer?.takeIf { it.isNotBlank() }?.let { put("watch_manufacturer", it) }
            watchBrand?.takeIf { it.isNotBlank() }?.let { put("watch_brand", it) }
            watchModel?.takeIf { it.isNotBlank() }?.let { put("watch_model", it) }
            watchDevice?.takeIf { it.isNotBlank() }?.let { put("watch_device", it) }
            androidSdkInt?.takeIf { it > 0 }?.let { put("android_sdk_int", it) }
            appTargetSdkInt?.takeIf { it > 0 }?.let { put("app_target_sdk_int", it) }
            val hasError = !error.isNullOrBlank()
            if ((!hasError && source == "health_services_measure") || measureDataTypes.isNotEmpty()) {
                put("measure_data_types", JSONArray(measureDataTypes.sorted()))
            }
            if (!hasError && source == "health_services_measure") {
                put("heart_rate_measure_supported", measureDataTypes.containsHealthServicesDataType("HeartRate"))
            }
            if ((!hasError && source == "health_services_passive") || passiveDataTypes.isNotEmpty()) {
                put("passive_data_types", JSONArray(passiveDataTypes.sorted()))
            }
            if (!hasError && source == "health_services_passive") {
                put("heart_rate_passive_supported", passiveDataTypes.containsHealthServicesDataType("HeartRate"))
                put("daily_steps_supported", passiveDataTypes.containsHealthServicesDataType("DailySteps"))
                put("daily_calories_supported", passiveDataTypes.containsHealthServicesDataType("DailyCalories"))
                put("daily_distance_supported", passiveDataTypes.containsHealthServicesDataType("DailyDistance"))
            }
            if (source == SAMSUNG_HEALTH_SENSOR_CAPABILITY_SOURCE) {
                samsungSdkAvailable?.let { put("samsung_health_sensor_sdk_available", it) }
                samsungPlatformConnected?.let { put("samsung_health_platform_connected", it) }
                samsungConnectionErrorCode?.let { put("samsung_health_connection_error_code", it) }
                samsungConnectionErrorName?.takeIf { it.isNotBlank() }
                    ?.let { put("samsung_health_connection_error_name", it) }
                samsungConnectionResolutionAvailable?.let {
                    put("samsung_health_connection_resolution_available", it)
                }
                val sortedTypes = samsungTrackerTypes.sorted()
                val sortedStartedTypes = samsungStartedTrackerTypes.sorted()
                val sortedSdkTrackerTypes = samsungSdkTrackerTypes.sorted()
                val sortedSdkValueKeys = samsungSdkValueKeys.sorted()
                val sortedHeartRateContinuousValueKeys = samsungHeartRateContinuousValueKeys.sorted()
                val sortedEdaContinuousValueKeys = samsungEdaContinuousValueKeys.sorted()
                put("samsung_health_sensor_core_permissions", JSONArray(samsungCorePermissions.sorted()))
                put("samsung_health_sensor_advanced_permissions", JSONArray(samsungAdvancedPermissions.sorted()))
                put(
                    "samsung_health_sensor_missing_core_permissions",
                    JSONArray(samsungMissingCorePermissions.sorted())
                )
                put(
                    "samsung_health_sensor_missing_advanced_permissions",
                    JSONArray(samsungMissingAdvancedPermissions.sorted())
                )
                put("samsung_health_sensor_tracker_types", JSONArray(sortedTypes))
                put("samsung_health_sensor_started_tracker_types", JSONArray(sortedStartedTypes))
                put("samsung_health_sensor_tracker_start_errors", JSONArray(samsungTrackerStartErrors.sorted()))
                put("samsung_health_sensor_sdk_tracker_types", JSONArray(sortedSdkTrackerTypes))
                put("samsung_health_sensor_sdk_value_keys", JSONArray(sortedSdkValueKeys))
                put("samsung_heart_rate_continuous_value_keys", JSONArray(sortedHeartRateContinuousValueKeys))
                put("samsung_eda_continuous_value_keys", JSONArray(sortedEdaContinuousValueKeys))
                put("samsung_heart_rate_ibi_supported", sortedTypes.contains("HEART_RATE_CONTINUOUS"))
                put("samsung_heart_rate_tracker_started", sortedStartedTypes.contains("HEART_RATE_CONTINUOUS"))
                put("samsung_ppg_continuous_supported", sortedTypes.contains("PPG_CONTINUOUS"))
                put("samsung_eda_continuous_supported", sortedTypes.contains("EDA_CONTINUOUS"))
                put("samsung_eda_tracker_started", sortedStartedTypes.contains("EDA_CONTINUOUS"))
                put("samsung_mf_bia_on_demand_supported", sortedTypes.contains("MF_BIA_ON_DEMAND"))
            }
            if ((!hasError && source == "android_sensor_manager") || sensors.isNotEmpty()) {
                put(
                    "sensors",
                    JSONArray().apply {
                        sensors.sortedBy { it.key }.forEach { sensor ->
                            put(
                                JSONObject().apply {
                                    put("key", sensor.key)
                                    put("sensor_type", sensor.sensorType)
                                    put("name", sensor.name)
                                    sensor.vendor?.takeIf { it.isNotBlank() }?.let { put("vendor", it) }
                                    put("version", sensor.version)
                                    sensor.stringType?.takeIf { it.isNotBlank() }?.let { put("string_type", it) }
                                    sensor.requiredPermission
                                        ?.takeIf { it.isNotBlank() }
                                        ?.let { put("required_permission", it) }
                                    sensor.reportingMode?.let { put("reporting_mode", it) }
                                    sensor.isWakeUpSensor?.let { put("is_wake_up_sensor", it) }
                                    sensor.minDelayUs?.let { put("min_delay_us", it) }
                                    sensor.maxDelayUs?.let { put("max_delay_us", it) }
                                    sensor.fifoReservedEventCount?.let { put("fifo_reserved_event_count", it) }
                                    sensor.fifoMaxEventCount?.let { put("fifo_max_event_count", it) }
                                    sensor.resolution?.takeIf { it.isFinite() }?.let {
                                        put("resolution", it.toDouble())
                                    }
                                    sensor.powerMa?.takeIf { it.isFinite() }?.let { put("power_ma", it.toDouble()) }
                                }
                            )
                        }
                    }
                )
            }
            if (!hasError && source == "android_sensor_manager") {
                val heartBeat = sensors.firstOrNull { it.key == "heart_beat" }
                val heartRate = sensors.firstOrNull { it.key == "heart_rate" }
                put("raw_heart_beat_sensor_available", heartBeat != null)
                heartBeat?.let { put("raw_heart_beat_sensor_name", it.name) }
                    ?: run {
                        put("hrv_available", false)
                        put("hrv_availability_source", "android_sensor_manager")
                        put("hrv_availability_reason", "sensor unavailable")
                    }
                put("raw_heart_rate_sensor_available", heartRate != null)
                heartRate?.let { put("raw_heart_rate_sensor_name", it.name) }
            }
            error?.takeIf { it.isNotBlank() }?.let { put("error", it) }
        }
    }
}
