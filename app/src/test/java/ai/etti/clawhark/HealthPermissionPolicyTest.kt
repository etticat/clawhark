package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthPermissionPolicyTest {
    @Test
    fun activityPermissionDoesNotBlockCoreVitalsOnApi35() {
        val plan = HealthPermissionPolicy.plan(
            sdkInt = 35,
            targetSdkInt = 33,
            grantedPermissions = setOf(HealthPermissionPolicy.PERMISSION_BODY_SENSORS)
        )

        assertTrue(plan.canTrackVitals)
        assertFalse(plan.canTrackPassiveActivity)
        assertFalse(plan.canTrackPassiveHeartRate)
        assertTrue(plan.canTrackAnyTelemetry)
        assertEquals(listOf(HealthPermissionPolicy.PERMISSION_ACTIVITY_RECOGNITION), plan.passiveActivityMissing)
        assertEquals(listOf(HealthPermissionPolicy.PERMISSION_BODY_SENSORS_BACKGROUND), plan.passiveHeartRateMissing)
    }

    @Test
    fun api35PassiveHealthIsAvailableWithActivityAndBackgroundSensorPermission() {
        val plan = HealthPermissionPolicy.plan(
            sdkInt = 35,
            targetSdkInt = 33,
            grantedPermissions = setOf(
                HealthPermissionPolicy.PERMISSION_BODY_SENSORS,
                HealthPermissionPolicy.PERMISSION_BODY_SENSORS_BACKGROUND,
                HealthPermissionPolicy.PERMISSION_ACTIVITY_RECOGNITION
            )
        )

        assertTrue(plan.canTrackVitals)
        assertTrue(plan.canTrackPassiveActivity)
        assertTrue(plan.canTrackPassiveHeartRate)
        assertTrue(plan.canTrackAnyTelemetry)
    }

    @Test
    fun api36Target36UsesHealthPermissionsForHeartRate() {
        val plan = HealthPermissionPolicy.plan(
            sdkInt = 36,
            targetSdkInt = 36,
            grantedPermissions = setOf(
                HealthPermissionPolicy.PERMISSION_READ_HEART_RATE,
                HealthPermissionPolicy.PERMISSION_ACTIVITY_RECOGNITION
            )
        )

        assertTrue(plan.canTrackVitals)
        assertTrue(plan.canTrackPassiveActivity)
        assertFalse(plan.canTrackPassiveHeartRate)
        assertTrue(plan.canTrackAnyTelemetry)
        assertEquals(listOf(HealthPermissionPolicy.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND), plan.passiveHeartRateMissing)
    }

    @Test
    fun api36Target36MissingReadHeartRateBlocksVitalsOnly() {
        val plan = HealthPermissionPolicy.plan(
            sdkInt = 36,
            targetSdkInt = 36,
            grantedPermissions = setOf(
                HealthPermissionPolicy.PERMISSION_ACTIVITY_RECOGNITION,
                HealthPermissionPolicy.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND
            )
        )

        assertFalse(plan.canTrackVitals)
        assertTrue(plan.canTrackPassiveActivity)
        assertFalse(plan.canTrackPassiveHeartRate)
        assertTrue(plan.canTrackAnyTelemetry)
        assertEquals(listOf(HealthPermissionPolicy.PERMISSION_READ_HEART_RATE), plan.coreMissing)
    }

    @Test
    fun api36Target35UsesLegacyBodySensorsPermissions() {
        val plan = HealthPermissionPolicy.plan(
            sdkInt = 36,
            targetSdkInt = 35,
            grantedPermissions = setOf(
                HealthPermissionPolicy.PERMISSION_BODY_SENSORS,
                HealthPermissionPolicy.PERMISSION_ACTIVITY_RECOGNITION
            )
        )

        assertTrue(plan.canTrackVitals)
        assertTrue(plan.canTrackPassiveActivity)
        assertFalse(plan.canTrackPassiveHeartRate)
        assertEquals(listOf(HealthPermissionPolicy.PERMISSION_BODY_SENSORS_BACKGROUND), plan.passiveHeartRateMissing)
    }

    @Test
    fun api36Target35MissingBodySensorsBlocksVitals() {
        val plan = HealthPermissionPolicy.plan(
            sdkInt = 36,
            targetSdkInt = 35,
            grantedPermissions = setOf(
                HealthPermissionPolicy.PERMISSION_READ_HEART_RATE,
                HealthPermissionPolicy.PERMISSION_ACTIVITY_RECOGNITION
            )
        )

        assertFalse(plan.canTrackVitals)
        assertTrue(plan.canTrackPassiveActivity)
        assertEquals(listOf(HealthPermissionPolicy.PERMISSION_BODY_SENSORS), plan.coreMissing)
    }

    @Test
    fun passiveActivityCanRunWhenCoreHeartRatePermissionIsMissing() {
        val plan = HealthPermissionPolicy.plan(
            sdkInt = 35,
            targetSdkInt = 33,
            grantedPermissions = setOf(HealthPermissionPolicy.PERMISSION_ACTIVITY_RECOGNITION)
        )

        assertFalse(plan.canTrackVitals)
        assertTrue(plan.canTrackPassiveActivity)
        assertTrue(plan.canTrackAnyTelemetry)
        assertEquals(
            listOf(
                HealthPermissionPolicy.PERMISSION_BODY_SENSORS,
                HealthPermissionPolicy.PERMISSION_BODY_SENSORS_BACKGROUND
            ),
            plan.passiveHeartRateUnavailableMissing
        )
    }

    @Test
    fun noHealthTelemetryRunsWhenCoreAndActivityPermissionsAreMissing() {
        val plan = HealthPermissionPolicy.plan(sdkInt = 35, targetSdkInt = 33, grantedPermissions = emptySet())

        assertFalse(plan.canTrackVitals)
        assertFalse(plan.canTrackPassiveActivity)
        assertFalse(plan.canTrackPassiveHeartRate)
        assertFalse(plan.canTrackAnyTelemetry)
    }
}
