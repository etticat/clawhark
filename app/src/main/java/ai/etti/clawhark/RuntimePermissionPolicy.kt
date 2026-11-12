package ai.etti.clawhark

object RuntimePermissionPolicy {
    const val PERMISSION_RECORD_AUDIO = "android.permission.RECORD_AUDIO"
    const val PERMISSION_POST_NOTIFICATIONS = "android.permission.POST_NOTIFICATIONS"

    fun requiredRuntimePermissions(sdkInt: Int, targetSdkInt: Int): List<String> {
        return buildList {
            add(PERMISSION_RECORD_AUDIO)
            addAll(HealthPermissionPolicy.vitalPermissions(sdkInt, targetSdkInt))
            if (sdkInt >= API_POST_NOTIFICATIONS) add(PERMISSION_POST_NOTIFICATIONS)
        }.distinct()
    }

    fun optionalHealthPermissions(sdkInt: Int, targetSdkInt: Int): List<String> {
        return (
            HealthPermissionPolicy.passiveActivityPermissions() +
                HealthPermissionPolicy.passiveHeartRatePermissions(sdkInt, targetSdkInt)
            ).distinct()
    }

    private const val API_POST_NOTIFICATIONS = 33
}
