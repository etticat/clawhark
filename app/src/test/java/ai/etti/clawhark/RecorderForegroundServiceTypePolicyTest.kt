package ai.etti.clawhark

import android.content.pm.ServiceInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class RecorderForegroundServiceTypePolicyTest {
    private val mic = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
    private val health = ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH

    @Test
    fun microphoneOnlyWhenNoHealthPermissionIsGranted() {
        // Android 14+ refuses the health type without a health/activity permission, which used to
        // stop recording entirely for users who declined heart rate.
        assertEquals(mic, RecorderForegroundServiceTypePolicy.serviceType(36, healthMonitoringEnabled = true, granted = emptySet()))
        assertEquals(mic, RecorderForegroundServiceTypePolicy.serviceType(34, healthMonitoringEnabled = true, granted = setOf("android.permission.RECORD_AUDIO")))
    }

    @Test
    fun healthTypeAddedWhenAQualifyingPermissionIsGranted() {
        assertEquals(mic or health, RecorderForegroundServiceTypePolicy.serviceType(36, true, setOf("android.permission.health.READ_HEART_RATE")))
        assertEquals(mic or health, RecorderForegroundServiceTypePolicy.serviceType(34, true, setOf("android.permission.BODY_SENSORS")))
        assertEquals(mic or health, RecorderForegroundServiceTypePolicy.serviceType(35, true, setOf("android.permission.ACTIVITY_RECOGNITION")))
    }

    @Test
    fun noHealthTypeWhenHealthMonitoringIsOff() {
        assertEquals(mic, RecorderForegroundServiceTypePolicy.serviceType(36, healthMonitoringEnabled = false, granted = setOf("android.permission.health.READ_HEART_RATE")))
    }

    @Test
    fun noHealthTypeBeforeAndroid14() {
        assertEquals(mic, RecorderForegroundServiceTypePolicy.serviceType(33, true, setOf("android.permission.BODY_SENSORS")))
    }
}
