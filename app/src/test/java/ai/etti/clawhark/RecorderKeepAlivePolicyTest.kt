package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecorderKeepAlivePolicyTest {
    @Test
    fun healthyFreshBridgeDoesNotWakeRecorderService() {
        val nowMs = 1_000_000L
        val status = healthyStatus(timestampMs = nowMs - 60_000L)

        assertFalse(RecorderKeepAlivePolicy.shouldEnsureRecorder(status, nowMs))
    }

    @Test
    fun staleHealthyBridgeFallsBackToRecorderEnsure() {
        val nowMs = 1_000_000L
        val status = healthyStatus(
            timestampMs = nowMs - RecorderKeepAlivePolicy.HEALTHY_BRIDGE_STALE_MS - 1L
        )

        assertTrue(RecorderKeepAlivePolicy.shouldEnsureRecorder(status, nowMs))
    }

    @Test
    fun unhealthyMicAlwaysTriggersRecorderEnsure() {
        val nowMs = 1_000_000L

        assertTrue(
            RecorderKeepAlivePolicy.shouldEnsureRecorder(
                healthyStatus(timestampMs = nowMs).copy(recording = false),
                nowMs
            )
        )
        assertTrue(
            RecorderKeepAlivePolicy.shouldEnsureRecorder(
                healthyStatus(timestampMs = nowMs).copy(
                    micFields = healthyMicFields().copy(micHardwareActive = false)
                ),
                nowMs
            )
        )
        assertTrue(
            RecorderKeepAlivePolicy.shouldEnsureRecorder(
                healthyStatus(timestampMs = nowMs).copy(
                    micFields = healthyMicFields().copy(micSilencedBySystem = true)
                ),
                nowMs
            )
        )
        assertTrue(
            RecorderKeepAlivePolicy.shouldEnsureRecorder(
                status = healthyStatus(timestampMs = nowMs),
                nowMs = nowMs,
                currentMicSilencedBySystem = true
            )
        )
    }

    @Test
    fun disabledRecorderDoesNotGetRestartedFromWatchfaceKeepalive() {
        val nowMs = 1_000_000L
        val status = healthyStatus(timestampMs = 0L).copy(recorderEnabled = false)

        assertFalse(RecorderKeepAlivePolicy.shouldEnsureRecorder(status, nowMs))
    }

    @Test
    fun statusParserKeepsBridgeTimestampForKeepalivePolicy() {
        val status = ClawHarkStatus.fromJson(
            """
            {
              "timestamp_ms": 123456,
              "recorder_enabled": true,
              "recording": true,
              "recorder_service_recording": true,
              "audio_record_active": true,
              "mic_hardware_active": true,
              "pending_local_chunks": 0
            }
            """.trimIndent()
        )

        assertEquals(123456L, status.timestampMs)
        assertFalse(RecorderKeepAlivePolicy.shouldEnsureRecorder(status, nowMs = 124_000L))
    }

    private fun healthyStatus(timestampMs: Long): ClawHarkStatus {
        return ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            recorderEnabled = true,
            micFields = healthyMicFields(),
            timestampMs = timestampMs
        )
    }

    private fun healthyMicFields(): StatusMicFields {
        return StatusMicFields(
            recorderServiceRecording = true,
            audioRecordActive = true,
            micHardwareActive = true
        )
    }
}
