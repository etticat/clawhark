package ai.etti.clawhark

import android.content.pm.ServiceInfo

/**
 * Which foreground service types the recorder asks for.
 *
 * From Android 14 the `health` type is refused unless one of its prerequisite permissions is
 * granted, and asking for it anyway fails the whole startForeground call. Health sensing is
 * optional, so the microphone session must never depend on it.
 */
object RecorderForegroundServiceTypePolicy {
    private const val ANDROID_14 = 34

    /** Any one of these lets the system grant the `health` foreground service type. */
    val HEALTH_TYPE_PREREQUISITES = setOf(
        "android.permission.health.READ_HEART_RATE",
        "android.permission.BODY_SENSORS",
        "android.permission.ACTIVITY_RECOGNITION",
        "android.permission.HIGH_SAMPLING_RATE_SENSORS",
    )

    fun serviceType(sdkInt: Int, healthMonitoringEnabled: Boolean, granted: Set<String>): Int {
        val includeHealth = sdkInt >= ANDROID_14 &&
            healthMonitoringEnabled &&
            granted.any { it in HEALTH_TYPE_PREREQUISITES }
        return ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or
            (if (includeHealth) ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH else 0)
    }
}
