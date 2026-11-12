package ai.etti.clawhark

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthCapabilitySnapshotTest {
    @Test
    fun capabilitySnapshotSerializesSupportedDataTypesAndSensors() {
        val json = HealthCapabilitySnapshot(
            source = "health_services_measure",
            atMs = 123_000L,
            measureDataTypes = listOf("DailySteps", "HeartRate"),
            sensors = listOf(
                HealthSensorCapability(
                    key = "heart_beat",
                    sensorType = 31,
                    name = "Beat sensor",
                    vendor = "Pixel",
                    version = 2,
                    stringType = "android.sensor.heart_beat",
                    requiredPermission = "android.permission.BODY_SENSORS",
                    reportingMode = 1,
                    isWakeUpSensor = true,
                    minDelayUs = 0,
                    maxDelayUs = 1_000_000,
                    fifoReservedEventCount = 2,
                    fifoMaxEventCount = 8,
                    resolution = 0.5f,
                    powerMa = 0.12f
                )
            )
        ).toJson()

        assertEquals("health_capabilities", json.getString("type"))
        assertEquals(123_000L, json.getLong("timestamp_ms"))
        assertEquals("health_services_measure", json.getString("source"))
        assertEquals("DailySteps", json.getJSONArray("measure_data_types").getString(0))
        assertEquals("HeartRate", json.getJSONArray("measure_data_types").getString(1))
        assertTrue(json.getBoolean("heart_rate_measure_supported"))
        val sensor = json.getJSONArray("sensors").getJSONObject(0)
        assertEquals("heart_beat", sensor.getString("key"))
        assertEquals(31, sensor.getInt("sensor_type"))
        assertEquals("Beat sensor", sensor.getString("name"))
        assertEquals("Pixel", sensor.getString("vendor"))
        assertEquals("android.sensor.heart_beat", sensor.getString("string_type"))
        assertEquals("android.permission.BODY_SENSORS", sensor.getString("required_permission"))
        assertEquals(1, sensor.getInt("reporting_mode"))
        assertTrue(sensor.getBoolean("is_wake_up_sensor"))
        assertEquals(0, sensor.getInt("min_delay_us"))
        assertEquals(1_000_000, sensor.getInt("max_delay_us"))
        assertEquals(2, sensor.getInt("fifo_reserved_event_count"))
        assertEquals(8, sensor.getInt("fifo_max_event_count"))
        assertEquals(0.5, sensor.getDouble("resolution"), 0.001)
        assertEquals(0.12, sensor.getDouble("power_ma"), 0.001)
    }

    @Test
    fun emptyCapabilitySnapshotOmitsEmptyArrays() {
        val json = HealthCapabilitySnapshot(
            source = "health_services_passive",
            atMs = 123_000L,
            error = "service unavailable"
        ).toJson()

        assertFalse(json.has("measure_data_types"))
        assertFalse(json.has("passive_data_types"))
        assertFalse(json.has("sensors"))
        assertFalse(json.has("heart_rate_passive_supported"))
        assertFalse(json.has("daily_steps_supported"))
        assertTrue(json.getString("error").contains("unavailable"))
    }

    @Test
    fun successfulEmptyCapabilitySnapshotsSerializeEmptyArrays() {
        val measureJson = HealthCapabilitySnapshot(
            source = "health_services_measure",
            atMs = 123_000L
        ).toJson()
        val passiveJson = HealthCapabilitySnapshot(
            source = "health_services_passive",
            atMs = 124_000L
        ).toJson()
        val sensorJson = HealthCapabilitySnapshot(
            source = "android_sensor_manager",
            atMs = 125_000L
        ).toJson()

        assertEquals(0, measureJson.getJSONArray("measure_data_types").length())
        assertEquals(0, passiveJson.getJSONArray("passive_data_types").length())
        assertEquals(0, sensorJson.getJSONArray("sensors").length())
        assertFalse(measureJson.getBoolean("heart_rate_measure_supported"))
        assertFalse(passiveJson.getBoolean("heart_rate_passive_supported"))
        assertFalse(passiveJson.getBoolean("daily_steps_supported"))
        assertFalse(passiveJson.getBoolean("daily_calories_supported"))
        assertFalse(passiveJson.getBoolean("daily_distance_supported"))
        assertFalse(sensorJson.getBoolean("raw_heart_beat_sensor_available"))
        assertFalse(sensorJson.getBoolean("hrv_available"))
        assertEquals("android_sensor_manager", sensorJson.getString("hrv_availability_source"))
        assertEquals("sensor unavailable", sensorJson.getString("hrv_availability_reason"))
        assertFalse(sensorJson.getBoolean("raw_heart_rate_sensor_available"))
        assertFalse(measureJson.has("error"))
        assertFalse(passiveJson.has("error"))
        assertFalse(sensorJson.has("error"))
    }

    @Test
    fun dataTypeNameMatchingAcceptsPixelWatchSpacedNames() {
        val pixelWatchPassiveTypes = listOf(
            "Calories",
            "Daily Calories",
            "Daily Distance",
            "Daily Steps",
            "Distance",
            "HeartRate",
            "Steps"
        )

        assertTrue(pixelWatchPassiveTypes.containsHealthServicesDataType("HeartRate"))
        assertTrue(pixelWatchPassiveTypes.containsHealthServicesDataType("DailySteps"))
        assertTrue(pixelWatchPassiveTypes.containsHealthServicesDataType("DailyCalories"))
        assertTrue(pixelWatchPassiveTypes.containsHealthServicesDataType("DailyDistance"))
        assertFalse(pixelWatchPassiveTypes.containsHealthServicesDataType("DailyFloors"))
    }

    @Test
    fun dataTypeNameMatchingAcceptsAndroidxConstantAndCamelAliases() {
        val sdkConstantNames = listOf(
            "HEART_RATE_BPM",
            "STEPS_DAILY",
            "CALORIES_DAILY",
            "DISTANCE_DAILY"
        )
        val camelNames = listOf(
            "HeartRateBpm",
            "StepsDaily",
            "CaloriesDaily",
            "DistanceDaily"
        )

        assertTrue(sdkConstantNames.containsHealthServicesDataType("HeartRate"))
        assertTrue(sdkConstantNames.containsHealthServicesDataType("DailySteps"))
        assertTrue(sdkConstantNames.containsHealthServicesDataType("DailyCalories"))
        assertTrue(sdkConstantNames.containsHealthServicesDataType("DailyDistance"))
        assertTrue(camelNames.containsHealthServicesDataType("HeartRate"))
        assertTrue(camelNames.containsHealthServicesDataType("DailySteps"))
        assertTrue(camelNames.containsHealthServicesDataType("DailyCalories"))
        assertTrue(camelNames.containsHealthServicesDataType("DailyDistance"))
        assertFalse(sdkConstantNames.containsHealthServicesDataType("DailyFloors"))
    }

    @Test
    fun capabilitySnapshotWritesNormalizedSupportFlagsForPixelWatchNames() {
        val passiveJson = HealthCapabilitySnapshot(
            source = "health_services_passive",
            atMs = 123_000L,
            passiveDataTypes = listOf(
                "Daily Steps",
                "Daily Calories",
                "Daily Distance",
                "HeartRate"
            )
        ).toJson()
        val sensorJson = HealthCapabilitySnapshot(
            source = "android_sensor_manager",
            atMs = 124_000L,
            sensors = listOf(
                HealthSensorCapability(
                    key = "heart_beat",
                    sensorType = 31,
                    name = "Pixel raw beat",
                    vendor = "Google",
                    version = 1
                )
            )
        ).toJson()

        assertTrue(passiveJson.getBoolean("heart_rate_passive_supported"))
        assertTrue(passiveJson.getBoolean("daily_steps_supported"))
        assertTrue(passiveJson.getBoolean("daily_calories_supported"))
        assertTrue(passiveJson.getBoolean("daily_distance_supported"))
        assertTrue(sensorJson.getBoolean("raw_heart_beat_sensor_available"))
        assertEquals("Pixel raw beat", sensorJson.getString("raw_heart_beat_sensor_name"))
        assertFalse(sensorJson.getBoolean("raw_heart_rate_sensor_available"))
    }

    @Test
    fun capabilitySnapshotWritesSupportFlagsForSdkConstantNames() {
        val measureJson = HealthCapabilitySnapshot(
            source = "health_services_measure",
            atMs = 123_000L,
            measureDataTypes = listOf("HEART_RATE_BPM")
        ).toJson()
        val passiveJson = HealthCapabilitySnapshot(
            source = "health_services_passive",
            atMs = 124_000L,
            passiveDataTypes = listOf("STEPS_DAILY", "CALORIES_DAILY", "DISTANCE_DAILY")
        ).toJson()

        assertTrue(measureJson.getBoolean("heart_rate_measure_supported"))
        assertFalse(passiveJson.getBoolean("heart_rate_passive_supported"))
        assertTrue(passiveJson.getBoolean("daily_steps_supported"))
        assertTrue(passiveJson.getBoolean("daily_calories_supported"))
        assertTrue(passiveJson.getBoolean("daily_distance_supported"))
    }

    @Test
    fun samsungCapabilitySnapshotWritesTrackerSupportFlags() {
        val json = HealthCapabilitySnapshot(
            source = SAMSUNG_HEALTH_SENSOR_CAPABILITY_SOURCE,
            atMs = 123_000L,
            watchManufacturer = "samsung",
            watchBrand = "samsung",
            watchModel = "SM-R920 Galaxy Watch5 Pro",
            watchDevice = "heart",
            androidSdkInt = 36,
            appTargetSdkInt = 33,
            samsungTrackerTypes = listOf(
                "EDA_CONTINUOUS",
                "HEART_RATE_CONTINUOUS",
                "MF_BIA_ON_DEMAND",
                "PPG_CONTINUOUS"
            ),
            samsungStartedTrackerTypes = listOf("HEART_RATE_CONTINUOUS"),
            samsungTrackerStartErrors = listOf("EDA_CONTINUOUS: permission missing"),
            samsungSdkTrackerTypes = listOf("SPO2", "HEART_RATE_CONTINUOUS"),
            samsungSdkValueKeys = listOf("SpO2Set.SPO2", "HeartRateSet.HEART_RATE"),
            samsungHeartRateContinuousValueKeys = listOf(
                "HeartRateSet.HEART_RATE",
                "HeartRateSet.HEART_RATE_STATUS",
                "HeartRateSet.IBI_LIST",
                "HeartRateSet.IBI_STATUS_LIST"
            ),
            samsungEdaContinuousValueKeys = listOf("EdaSet.SKIN_CONDUCTANCE", "EdaSet.STATUS"),
            samsungCorePermissions = listOf(HealthPermissionPolicy.PERMISSION_BODY_SENSORS),
            samsungAdvancedPermissions = listOf(HealthPermissionPolicy.PERMISSION_BODY_SENSORS),
            samsungMissingAdvancedPermissions = listOf(HealthPermissionPolicy.PERMISSION_BODY_SENSORS),
            samsungSdkAvailable = true,
            samsungPlatformConnected = true
        ).toJson()

        assertEquals("samsung_health_sensor", json.getString("source"))
        assertEquals("samsung", json.getString("watch_manufacturer"))
        assertEquals("samsung", json.getString("watch_brand"))
        assertEquals("SM-R920 Galaxy Watch5 Pro", json.getString("watch_model"))
        assertEquals("heart", json.getString("watch_device"))
        assertEquals(36, json.getInt("android_sdk_int"))
        assertEquals(33, json.getInt("app_target_sdk_int"))
        assertTrue(json.getBoolean("samsung_health_sensor_sdk_available"))
        assertTrue(json.getBoolean("samsung_health_platform_connected"))
        assertEquals(
            HealthPermissionPolicy.PERMISSION_BODY_SENSORS,
            json.getJSONArray("samsung_health_sensor_core_permissions").getString(0)
        )
        assertEquals(
            HealthPermissionPolicy.PERMISSION_BODY_SENSORS,
            json.getJSONArray("samsung_health_sensor_advanced_permissions").getString(0)
        )
        assertEquals(0, json.getJSONArray("samsung_health_sensor_missing_core_permissions").length())
        assertEquals(
            HealthPermissionPolicy.PERMISSION_BODY_SENSORS,
            json.getJSONArray("samsung_health_sensor_missing_advanced_permissions").getString(0)
        )
        assertEquals("EDA_CONTINUOUS", json.getJSONArray("samsung_health_sensor_tracker_types").getString(0))
        assertEquals("HEART_RATE_CONTINUOUS", json.getJSONArray("samsung_health_sensor_tracker_types").getString(1))
        assertEquals("HEART_RATE_CONTINUOUS", json.getJSONArray("samsung_health_sensor_started_tracker_types").getString(0))
        assertEquals("EDA_CONTINUOUS: permission missing", json.getJSONArray("samsung_health_sensor_tracker_start_errors").getString(0))
        assertEquals("HEART_RATE_CONTINUOUS", json.getJSONArray("samsung_health_sensor_sdk_tracker_types").getString(0))
        assertEquals("SPO2", json.getJSONArray("samsung_health_sensor_sdk_tracker_types").getString(1))
        assertEquals("HeartRateSet.HEART_RATE", json.getJSONArray("samsung_health_sensor_sdk_value_keys").getString(0))
        assertEquals("SpO2Set.SPO2", json.getJSONArray("samsung_health_sensor_sdk_value_keys").getString(1))
        assertEquals(
            listOf(
                "HeartRateSet.HEART_RATE",
                "HeartRateSet.HEART_RATE_STATUS",
                "HeartRateSet.IBI_LIST",
                "HeartRateSet.IBI_STATUS_LIST"
            ),
            json.getJSONArray("samsung_heart_rate_continuous_value_keys").toStringList()
        )
        assertEquals(
            listOf("EdaSet.SKIN_CONDUCTANCE", "EdaSet.STATUS"),
            json.getJSONArray("samsung_eda_continuous_value_keys").toStringList()
        )
        assertTrue(json.getBoolean("samsung_heart_rate_ibi_supported"))
        assertTrue(json.getBoolean("samsung_heart_rate_tracker_started"))
        assertTrue(json.getBoolean("samsung_ppg_continuous_supported"))
        assertTrue(json.getBoolean("samsung_eda_continuous_supported"))
        assertFalse(json.getBoolean("samsung_eda_tracker_started"))
        assertTrue(json.getBoolean("samsung_mf_bia_on_demand_supported"))
    }

    @Test
    fun samsungConnectionFailureSnapshotWritesResolutionDiagnostics() {
        val json = HealthCapabilitySnapshot(
            source = SAMSUNG_HEALTH_SENSOR_CAPABILITY_SOURCE,
            atMs = 123_000L,
            samsungSdkAvailable = true,
            samsungPlatformConnected = false,
            samsungConnectionErrorCode = 0,
            samsungConnectionErrorName = "health_platform_package_not_installed",
            samsungConnectionResolutionAvailable = true,
            error = "health_platform_package_not_installed; resolution_available=true"
        ).toJson()

        assertTrue(json.getBoolean("samsung_health_sensor_sdk_available"))
        assertFalse(json.getBoolean("samsung_health_platform_connected"))
        assertEquals(0, json.getInt("samsung_health_connection_error_code"))
        assertEquals(
            "health_platform_package_not_installed",
            json.getString("samsung_health_connection_error_name")
        )
        assertTrue(json.getBoolean("samsung_health_connection_resolution_available"))
        assertEquals(0, json.getJSONArray("samsung_health_sensor_tracker_types").length())
        assertEquals(0, json.getJSONArray("samsung_health_sensor_started_tracker_types").length())
        assertEquals(0, json.getJSONArray("samsung_health_sensor_sdk_tracker_types").length())
        assertEquals(0, json.getJSONArray("samsung_health_sensor_sdk_value_keys").length())
        assertFalse(json.getBoolean("samsung_heart_rate_ibi_supported"))
        assertFalse(json.getBoolean("samsung_heart_rate_tracker_started"))
        assertTrue(json.getString("error").contains("package_not_installed"))
    }

    private fun JSONArray.toStringList(): List<String> {
        val array = this
        return buildList {
            for (index in 0 until array.length()) add(array.get(index).toString())
        }
    }
}
