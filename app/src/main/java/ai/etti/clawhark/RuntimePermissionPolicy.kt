package ai.etti.clawhark

/**
 * Runtime permissions, in the order the watch asks for them.
 *
 * Only the microphone (and, from API 33, notifications for the recording notice) gate recording.
 * Health sensing is optional: heart rate and activity are asked for next, and the background
 * health permission last, because Android refuses a background sensor permission requested in the
 * same prompt as its foreground counterpart.
 */
object RuntimePermissionPolicy {
    const val PERMISSION_RECORD_AUDIO = "android.permission.RECORD_AUDIO"
    const val PERMISSION_POST_NOTIFICATIONS = "android.permission.POST_NOTIFICATIONS"

    fun requiredRuntimePermissions(sdkInt: Int, targetSdkInt: Int): List<String> {
        return buildList {
            add(PERMISSION_RECORD_AUDIO)
            if (sdkInt >= API_POST_NOTIFICATIONS) add(PERMISSION_POST_NOTIFICATIONS)
        }.distinct()
    }

    /** Heart rate and activity: optional, requested after the required set. */
    fun foregroundHealthPermissions(sdkInt: Int, targetSdkInt: Int): List<String> {
        return (
            HealthPermissionPolicy.vitalPermissions(sdkInt, targetSdkInt) +
                HealthPermissionPolicy.passiveActivityPermissions()
            ).distinct()
    }

    /** Background health reading: optional, requested only after heart rate is granted. */
    fun backgroundHealthPermissions(sdkInt: Int, targetSdkInt: Int): List<String> {
        return HealthPermissionPolicy.passiveHeartRatePermissions(sdkInt, targetSdkInt)
    }

    fun optionalHealthPermissions(sdkInt: Int, targetSdkInt: Int): List<String> {
        return (
            foregroundHealthPermissions(sdkInt, targetSdkInt) +
                backgroundHealthPermissions(sdkInt, targetSdkInt)
            ).distinct()
    }

    private const val API_POST_NOTIFICATIONS = 33
}
