package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Test

class RuntimePermissionPolicyTest {
    // Only the microphone (and notifications for the recording notice) gate recording. Health
    // sensing is optional: the disclosure says "if you allow it", the Data safety form declares it
    // optional, and Play expects core features to keep working when an optional permission is denied.

    @Test
    fun api35RequiresOnlyMicrophoneAndNotifications() {
        assertEquals(
            listOf(
                RuntimePermissionPolicy.PERMISSION_RECORD_AUDIO,
                RuntimePermissionPolicy.PERMISSION_POST_NOTIFICATIONS
            ),
            RuntimePermissionPolicy.requiredRuntimePermissions(sdkInt = 35, targetSdkInt = 35)
        )
        assertEquals(
            listOf(
                HealthPermissionPolicy.PERMISSION_BODY_SENSORS,
                HealthPermissionPolicy.PERMISSION_ACTIVITY_RECOGNITION
            ),
            RuntimePermissionPolicy.foregroundHealthPermissions(sdkInt = 35, targetSdkInt = 35)
        )
        assertEquals(
            listOf(HealthPermissionPolicy.PERMISSION_BODY_SENSORS_BACKGROUND),
            RuntimePermissionPolicy.backgroundHealthPermissions(sdkInt = 35, targetSdkInt = 35)
        )
    }

    @Test
    fun api36Target36UsesHealthConnectHeartRatePermissions() {
        assertEquals(
            listOf(
                RuntimePermissionPolicy.PERMISSION_RECORD_AUDIO,
                RuntimePermissionPolicy.PERMISSION_POST_NOTIFICATIONS
            ),
            RuntimePermissionPolicy.requiredRuntimePermissions(sdkInt = 36, targetSdkInt = 36)
        )
        assertEquals(
            listOf(
                HealthPermissionPolicy.PERMISSION_READ_HEART_RATE,
                HealthPermissionPolicy.PERMISSION_ACTIVITY_RECOGNITION
            ),
            RuntimePermissionPolicy.foregroundHealthPermissions(sdkInt = 36, targetSdkInt = 36)
        )
        assertEquals(
            listOf(HealthPermissionPolicy.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND),
            RuntimePermissionPolicy.backgroundHealthPermissions(sdkInt = 36, targetSdkInt = 36)
        )
    }

    @Test
    fun api36Target35UsesLegacyBodySensorsPermissions() {
        assertEquals(
            listOf(
                HealthPermissionPolicy.PERMISSION_BODY_SENSORS,
                HealthPermissionPolicy.PERMISSION_ACTIVITY_RECOGNITION
            ),
            RuntimePermissionPolicy.foregroundHealthPermissions(sdkInt = 36, targetSdkInt = 35)
        )
        assertEquals(
            listOf(HealthPermissionPolicy.PERMISSION_BODY_SENSORS_BACKGROUND),
            RuntimePermissionPolicy.backgroundHealthPermissions(sdkInt = 36, targetSdkInt = 35)
        )
    }

    @Test
    fun api32HasNoNotificationOrBackgroundHealthPermission() {
        assertEquals(
            listOf(RuntimePermissionPolicy.PERMISSION_RECORD_AUDIO),
            RuntimePermissionPolicy.requiredRuntimePermissions(sdkInt = 32, targetSdkInt = 33)
        )
        assertEquals(
            listOf(
                HealthPermissionPolicy.PERMISSION_BODY_SENSORS,
                HealthPermissionPolicy.PERMISSION_ACTIVITY_RECOGNITION
            ),
            RuntimePermissionPolicy.foregroundHealthPermissions(sdkInt = 32, targetSdkInt = 33)
        )
        assertEquals(
            emptyList<String>(),
            RuntimePermissionPolicy.backgroundHealthPermissions(sdkInt = 32, targetSdkInt = 33)
        )
    }

    @Test
    fun optionalHealthPermissionsListsForegroundBeforeBackground() {
        assertEquals(
            listOf(
                HealthPermissionPolicy.PERMISSION_BODY_SENSORS,
                HealthPermissionPolicy.PERMISSION_ACTIVITY_RECOGNITION,
                HealthPermissionPolicy.PERMISSION_BODY_SENSORS_BACKGROUND
            ),
            RuntimePermissionPolicy.optionalHealthPermissions(sdkInt = 35, targetSdkInt = 35)
        )
    }
}
