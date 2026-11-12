package ai.etti.clawhark

data class HealthPermissionPlan(
    val coreMissing: List<String>,
    val passiveActivityMissing: List<String>,
    val passiveHeartRateMissing: List<String>
) {
    val canTrackVitals: Boolean
        get() = coreMissing.isEmpty()

    val canTrackPassiveActivity: Boolean
        get() = passiveActivityMissing.isEmpty()

    val canTrackPassiveHeartRate: Boolean
        get() = canTrackVitals && passiveHeartRateMissing.isEmpty()

    val canTrackAnyTelemetry: Boolean
        get() = canTrackVitals || canTrackPassiveActivity

    val passiveHeartRateUnavailableMissing: List<String>
        get() = if (canTrackVitals) {
            passiveHeartRateMissing
        } else {
            (coreMissing + passiveHeartRateMissing).distinct()
        }
}

object HealthPermissionPolicy {
    const val PERMISSION_BODY_SENSORS = "android.permission.BODY_SENSORS"
    const val PERMISSION_BODY_SENSORS_BACKGROUND = "android.permission.BODY_SENSORS_BACKGROUND"
    const val PERMISSION_ACTIVITY_RECOGNITION = "android.permission.ACTIVITY_RECOGNITION"
    const val PERMISSION_READ_HEART_RATE = "android.permission.health.READ_HEART_RATE"
    const val PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND = "android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND"

    fun plan(
        sdkInt: Int,
        targetSdkInt: Int,
        grantedPermissions: Set<String>
    ): HealthPermissionPlan {
        return HealthPermissionPlan(
            coreMissing = vitalPermissions(sdkInt, targetSdkInt).filterNot { it in grantedPermissions },
            passiveActivityMissing = passiveActivityPermissions().filterNot { it in grantedPermissions },
            passiveHeartRateMissing = passiveHeartRatePermissions(sdkInt, targetSdkInt)
                .filterNot { it in grantedPermissions }
        )
    }

    fun vitalPermissions(sdkInt: Int, targetSdkInt: Int): List<String> {
        return if (usesWearOs6HealthPermissions(sdkInt, targetSdkInt)) {
            listOf(PERMISSION_READ_HEART_RATE)
        } else {
            listOf(PERMISSION_BODY_SENSORS)
        }
    }

    fun passiveActivityPermissions(): List<String> = listOf(PERMISSION_ACTIVITY_RECOGNITION)

    fun passiveHeartRatePermissions(sdkInt: Int, targetSdkInt: Int): List<String> {
        return when {
            usesWearOs6HealthPermissions(sdkInt, targetSdkInt) ->
                listOf(PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND)
            sdkInt >= 33 -> listOf(PERMISSION_BODY_SENSORS_BACKGROUND)
            else -> emptyList()
        }
    }

    fun allHealthPermissionsForSdk(sdkInt: Int, targetSdkInt: Int): List<String> {
        return (
            vitalPermissions(sdkInt, targetSdkInt) +
                passiveActivityPermissions() +
                passiveHeartRatePermissions(sdkInt, targetSdkInt)
            ).distinct()
    }

    private fun usesWearOs6HealthPermissions(sdkInt: Int, targetSdkInt: Int): Boolean {
        return sdkInt >= API_WEAR_OS_6 && targetSdkInt >= API_WEAR_OS_6
    }

    private const val API_WEAR_OS_6 = 36
}
