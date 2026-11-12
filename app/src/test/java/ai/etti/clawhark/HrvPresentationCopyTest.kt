package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HrvPresentationCopyTest {
    @Test
    fun unavailableWaitingStateBeatsMalformedRawBeatRejectedTimestampForVisibleCopy() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            hrvFields = StatusHrvFields(
                hrvAvailable = false,
                hrvAvailabilityAtMs = 99_000L,
                hrvAvailabilitySource = "sensor_type_heart_beat",
                hrvAvailabilityReason = "waiting for beat events",
                hrvRmssdRejectedReason = "missing_timestamp",
                hrvRmssdRejectedAtMs = 99_500L
            )
        )

        val presentation = HrvPresentationCopy.select(status, nowMs = 100_000L)

        assertEquals("HRV waiting beats", presentation.line)
        assertEquals("waiting", presentation.state)
        assertEquals("waiting_for_beat_events", presentation.reason)
        assertNull(presentation.freshRmssdMs)
        assertEquals("HRV timestamp", HrvPresentationCopy.rejectedLine(status, nowMs = 100_000L))
    }

    @Test
    fun tokenizedWaitingBeatEventsReasonExplainsUnavailableHrv() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            hrvFields = StatusHrvFields(
                hrvAvailable = false,
                hrvAvailabilityAtMs = 99_000L,
                hrvAvailabilitySource = "sensor_type_heart_beat",
                hrvAvailabilityReason = "waiting_for_beat_events"
            )
        )

        val presentation = HrvPresentationCopy.select(status, nowMs = 100_000L)

        assertEquals("HRV waiting beats", presentation.line)
        assertEquals("waiting", presentation.state)
        assertEquals("waiting_for_beat_events", presentation.reason)
        assertNull(presentation.freshRmssdMs)
    }

    @Test
    fun tokenizedSensorUnavailableReasonExplainsUnavailableHrv() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            hrvFields = StatusHrvFields(
                hrvAvailable = false,
                hrvAvailabilityAtMs = 99_000L,
                hrvAvailabilitySource = "sensor_type_heart_beat",
                hrvAvailabilityReason = "sensor_unavailable"
            )
        )

        val presentation = HrvPresentationCopy.select(status, nowMs = 100_000L)

        assertEquals("HRV no raw beats", presentation.line)
        assertEquals("unavailable", presentation.state)
        assertEquals("sensor_unavailable", presentation.reason)
        assertNull(presentation.freshRmssdMs)
    }

    @Test
    fun freshRejectedWindowBeatsGenericSensorUnavailableForVisibleCopy() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            hrvFields = StatusHrvFields(
                hrvAvailable = false,
                hrvAvailabilityAtMs = 99_000L,
                hrvAvailabilitySource = "android_sensor_manager",
                hrvAvailabilityReason = "sensor unavailable",
                hrvRmssdRejectedReason = "insufficient_clean_rr",
                hrvRmssdRejectedAtMs = 99_500L,
                hrvRmssdRejectedSource = SAMSUNG_HEALTH_SENSOR_HRV_SOURCE,
                hrvRmssdRejectedCleanRrCount = 7,
                hrvRmssdRejectedRawRrCount = 24
            )
        )

        val presentation = HrvPresentationCopy.select(status, nowMs = 100_000L)

        assertEquals("HRV building 7/24", presentation.line)
        assertEquals("rejected", presentation.state)
        assertEquals("insufficient_clean_rr", presentation.reason)
        assertNull(presentation.freshRmssdMs)
    }

    @Test
    fun sensorUnavailableReasonSurvivesBeyondRmssdFreshnessWindow() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            hrvFields = StatusHrvFields(
                hrvAvailable = false,
                hrvAvailabilityAtMs = 99_000L,
                hrvAvailabilitySource = "sensor_type_heart_beat",
                hrvAvailabilityReason = "sensor unavailable"
            )
        )

        val presentation = HrvPresentationCopy.select(
            status,
            nowMs = 99_000L + HealthSignalFreshness.HRV_MS + 1L
        )

        assertEquals("HRV no raw beats", presentation.line)
        assertEquals("unavailable", presentation.state)
        assertEquals("sensor_unavailable", presentation.reason)
        assertNull(presentation.freshRmssdMs)
    }

    @Test
    fun tokenizedPermissionReasonExplainsUnavailableHrv() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            hrvFields = StatusHrvFields(
                hrvAvailable = false,
                hrvAvailabilityAtMs = 99_000L,
                hrvAvailabilitySource = "permission",
                hrvAvailabilityReason = "read_heart_rate_missing"
            )
        )

        val presentation = HrvPresentationCopy.select(status, nowMs = 100_000L)

        assertEquals("HRV permission off", presentation.line)
        assertEquals("unavailable", presentation.state)
        assertEquals("read_heart_rate_missing", presentation.reason)
        assertNull(presentation.freshRmssdMs)
    }

    @Test
    fun staleAvailabilityReasonDoesNotOverrideRawBeatCapabilityFallback() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            hrvFields = StatusHrvFields(
                hrvAvailable = false,
                hrvAvailabilityAtMs = 1_000L,
                hrvAvailabilitySource = "sensor_type_heart_beat",
                hrvAvailabilityReason = "registration failed"
            ),
            healthCapabilityFields = StatusHealthCapabilityFields(
                rawHeartBeatSensorAvailable = true
            )
        )

        val presentation = HrvPresentationCopy.select(status, nowMs = 500_000L)

        assertEquals("HRV waiting beats", presentation.line)
        assertEquals("waiting", presentation.state)
        assertEquals("waiting_for_beat_events", presentation.reason)
        assertNull(presentation.freshRmssdMs)
    }

    @Test
    fun freshAvailabilityReasonStillExplainsUnavailableHrv() {
        val status = ClawHarkStatus(
            recording = true,
            pendingChunks = 0,
            hrvFields = StatusHrvFields(
                hrvAvailable = false,
                hrvAvailabilityAtMs = 499_000L,
                hrvAvailabilitySource = "sensor_type_heart_beat",
                hrvAvailabilityReason = "registration failed"
            ),
            healthCapabilityFields = StatusHealthCapabilityFields(
                rawHeartBeatSensorAvailable = true
            )
        )

        val presentation = HrvPresentationCopy.select(status, nowMs = 500_000L)

        assertEquals("HRV sensor failed", presentation.line)
        assertEquals("unavailable", presentation.state)
        assertEquals("registration_failed", presentation.reason)
        assertNull(presentation.freshRmssdMs)
    }

    @Test
    fun freshAcceptedLookingHrvWithoutSourceShowsProvenanceFault() {
        val presentation = HrvPresentationCopy.select(
            HealthMetricsLatest(
                hrvAvailable = true,
                hrvRmssdMs = 42.0,
                hrvAtMs = 99_000L,
                hrvQuality = 0.86
            ),
            nowMs = 100_000L
        )

        assertEquals("HRV source missing", presentation.line)
        assertEquals("invalid", presentation.state)
        assertEquals("missing_source", presentation.reason)
        assertNull(presentation.freshRmssdMs)
    }

    @Test
    fun staleAcceptedLookingHrvWithoutSourceShowsProvenanceFault() {
        val presentation = HrvPresentationCopy.select(
            HealthMetricsLatest(
                hrvAvailable = true,
                hrvRmssdMs = 42.0,
                hrvAtMs = 1_000L,
                hrvQuality = 0.86
            ),
            nowMs = 500_000L
        )

        assertEquals("HRV source missing", presentation.line)
        assertEquals("invalid", presentation.state)
        assertEquals("missing_source", presentation.reason)
        assertNull(presentation.freshRmssdMs)
    }
}
