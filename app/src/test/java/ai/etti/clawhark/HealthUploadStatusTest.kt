package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthUploadStatusTest {
    @Test
    fun successOutcomeDoesNotLookLikeWarning() {
        val outcome = healthUploadOutcome(uploaded = 2, failedFileName = null)

        assertEquals("OK 2 batch", outcome.status)
        assertEquals("health-uploaded", outcome.bridgeEvent)
        assertEquals(null, outcome.unexpectedStatus)
        assertFalse(isHealthUploadStatusWarning(outcome.status))
    }

    @Test
    fun failedOutcomePreservesFailureWhenNoBatchUploaded() {
        val outcome = healthUploadOutcome(uploaded = 0, failedFileName = "health_2026-05-19_08-00-00.jsonl")

        assertEquals("FAILED health_2026-05-19_08-00-00.jsonl", outcome.status)
        assertEquals("health-upload-failed", outcome.bridgeEvent)
        assertEquals("Health upload failed: health_2026-05-19_08-00-00.jsonl", outcome.unexpectedStatus)
        assertTrue(isHealthUploadStatusWarning(outcome.status))
    }

    @Test
    fun partialOutcomeDoesNotHideLaterFailure() {
        val outcome = healthUploadOutcome(uploaded = 2, failedFileName = "health_2026-05-19_08-05-00.jsonl")

        assertEquals("PARTIAL 2 ok, failed health_2026-05-19_08-05-00.jsonl", outcome.status)
        assertEquals("health-upload-partial", outcome.bridgeEvent)
        assertEquals("Health upload partial: health_2026-05-19_08-05-00.jsonl", outcome.unexpectedStatus)
        assertTrue(isHealthUploadStatusWarning(outcome.status))
    }

    @Test
    fun failureOutcomeCanExposeDriveTargetPath() {
        val outcome = healthUploadOutcome(
            uploaded = 1,
            failedFileName = "health_2026-05-19_08-05-00.jsonl",
            failedPath = "ClawHark/2026-05-19/health/health_2026-05-19_08-05-00.jsonl"
        )

        assertEquals(
            "Health upload partial: ClawHark/2026-05-19/health/health_2026-05-19_08-05-00.jsonl",
            outcome.unexpectedStatus
        )
        assertEquals(
            "ClawHark/2026-05-19/health/health_2026-05-19_08-05-00.jsonl",
            outcome.failedPath
        )
    }
}
