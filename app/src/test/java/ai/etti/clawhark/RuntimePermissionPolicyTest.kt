package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Test

class RuntimePermissionPolicyTest {
    @Test
    fun api35RequiresCoreSensorsAndRequestsPassiveHealthOptionalsSeparately() {
        assertEquals(
            listOf(
                RuntimePermissionPolicy.PERMISSION_RECORD_AUDIO,
                HealthPermissionPolicy.PERMISSION_BODY_SENSORS,
                RuntimePermissionPolicy.PERMISSION_POST_NOTIFICATIONS
            ),
            RuntimePermissionPolicy.requiredRuntimePermissions(sdkInt = 35, targetSdkInt = 33)
        )
        assertEquals(
            listOf(
                HealthPermissionPolicy.PERMISSION_ACTIVITY_RECOGNITION,
                HealthPermissionPolicy.PERMISSION_BODY_SENSORS_BACKGROUND
            ),
            RuntimePermissionPolicy.optionalHealthPermissions(sdkInt = 35, targetSdkInt = 33)
        )
    }

    @Test
    fun api36Target36RequestsHealthConnectHeartRateAndBackgroundHealthOptionals() {
        assertEquals(
            listOf(
                RuntimePermissionPolicy.PERMISSION_RECORD_AUDIO,
                HealthPermissionPolicy.PERMISSION_READ_HEART_RATE,
                RuntimePermissionPolicy.PERMISSION_POST_NOTIFICATIONS
            ),
            RuntimePermissionPolicy.requiredRuntimePermissions(sdkInt = 36, targetSdkInt = 36)
        )
        assertEquals(
            listOf(
                HealthPermissionPolicy.PERMISSION_ACTIVITY_RECOGNITION,
                HealthPermissionPolicy.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND
            ),
            RuntimePermissionPolicy.optionalHealthPermissions(sdkInt = 36, targetSdkInt = 36)
        )
    }

    @Test
    fun api36Target35RequestsLegacyBodySensorsPermissions() {
        assertEquals(
            listOf(
                RuntimePermissionPolicy.PERMISSION_RECORD_AUDIO,
                HealthPermissionPolicy.PERMISSION_BODY_SENSORS,
                RuntimePermissionPolicy.PERMISSION_POST_NOTIFICATIONS
            ),
            RuntimePermissionPolicy.requiredRuntimePermissions(sdkInt = 36, targetSdkInt = 35)
        )
        assertEquals(
            listOf(
                HealthPermissionPolicy.PERMISSION_ACTIVITY_RECOGNITION,
                HealthPermissionPolicy.PERMISSION_BODY_SENSORS_BACKGROUND
            ),
            RuntimePermissionPolicy.optionalHealthPermissions(sdkInt = 36, targetSdkInt = 35)
        )
    }

    @Test
    fun api32DoesNotRequestNotificationOrPassiveHeartRateBackgroundPermission() {
        assertEquals(
            listOf(
                RuntimePermissionPolicy.PERMISSION_RECORD_AUDIO,
                HealthPermissionPolicy.PERMISSION_BODY_SENSORS
            ),
            RuntimePermissionPolicy.requiredRuntimePermissions(sdkInt = 32, targetSdkInt = 33)
        )
        assertEquals(
            listOf(HealthPermissionPolicy.PERMISSION_ACTIVITY_RECOGNITION),
            RuntimePermissionPolicy.optionalHealthPermissions(sdkInt = 32, targetSdkInt = 33)
        )
    }
}
