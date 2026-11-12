package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecorderBatteryLifePolicyTest {
    @Test
    fun nonMicTelemetryCadenceProtectsSixteenHourRuntime() {
        assertEquals(5 * 60 * 1000L, RecorderBatteryLifePolicy.ACCELEROMETER_MOVEMENT_SUMMARY_INTERVAL_MS)
        assertEquals(5 * 60 * 1000L, RecorderBatteryLifePolicy.SAMSUNG_HEART_RATE_CONTINUOUS_HRV_EMIT_INTERVAL_MS)
        assertEquals(5 * 60 * 1000L, RecorderBatteryLifePolicy.STRESS_EVENT_EMIT_INTERVAL_MS)
        assertEquals(15 * 60 * 1000L, RecorderBatteryLifePolicy.STRESS_EVENT_KEEPALIVE_INTERVAL_MS)
    }

    @Test
    fun microphoneAndAudioCaptureCadenceRemainUnchangedByTelemetryThrottle() {
        assertEquals(30 * 60 * 1000L, RecorderBatteryLifePolicy.AUDIO_CHUNK_DURATION_MS)
        assertEquals(10 * 1000L, RecorderBatteryLifePolicy.AUDIO_READ_BUFFER_MS)
        assertEquals(15 * 1000L, RecorderBatteryLifePolicy.MIC_HEALTH_CHECK_INTERVAL_MS)
        assertEquals(5 * 60 * 1000L, RecorderBatteryLifePolicy.MIC_HEARTBEAT_INTERVAL_MS)
        assertEquals(5 * 60 * 1000L, RecorderBatteryLifePolicy.ROUTINE_MAINTENANCE_INTERVAL_MS)
        assertTrue(RecorderBatteryLifePolicy.SAMSUNG_HEART_RATE_CONTINUOUS_HRV_ENABLED)
    }
}
