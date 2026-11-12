package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.lang.reflect.InvocationTargetException

class SamsungHealthRecoveryPolicyTest {
    @Test
    fun reflectionFailureIsUnwrappedToVendorCause() {
        val vendor = IllegalStateException("vendor service unavailable")
        val reflected = InvocationTargetException(vendor)

        assertSame(vendor, samsungHealthRootCause(reflected))
        assertFalse(samsungHealthFailureIsPermanent(reflected))
    }

    @Test
    fun unsupportedAndPermissionFailuresArePermanent() {
        assertTrue(samsungHealthFailureIsPermanent(UnsupportedOperationException("unsupported tracker")))
        assertTrue(samsungHealthFailureIsPermanent(SecurityException("permission denied")))
        assertFalse(samsungHealthFailureIsPermanent(IllegalStateException("service disconnected")))
    }

    @Test
    fun transientRetryCadenceReachesHourlyCeiling() {
        assertEquals(5 * 60 * 1000L, samsungHealthRetryDelayMs(1))
        assertEquals(15 * 60 * 1000L, samsungHealthRetryDelayMs(2))
        assertEquals(30 * 60 * 1000L, samsungHealthRetryDelayMs(3))
        assertEquals(60 * 60 * 1000L, samsungHealthRetryDelayMs(4))
        assertEquals(60 * 60 * 1000L, samsungHealthRetryDelayMs(20))
    }

    @Test
    fun retryBackoffResetsOnlyAfterVerifiedVendorData() {
        val source = File("src/main/java/ai/etti/clawhark/SamsungHealthSensorSupport.kt").readText()

        assertFalse(source.contains("resetRetryBackoff(\"connection-success\")"))
        assertFalse(source.contains("resetRetryBackoff(\"capability-success\")"))
        assertTrue(source.contains("resetRetryBackoff(\"verified-heart-rate-data\")"))
    }

    @Test
    fun recoverySnapshotCarriesCausalFailureEvidence() {
        val snapshot = SamsungHealthRecoverySnapshot(
            failureCount = 2,
            nextRetryAtMs = 123_000L,
            permanentFailureReason = null,
            lastFailureRootError = "IllegalStateException",
            lastFailureMessage = "connection ended",
            lastFailurePermanent = false
        )

        assertEquals("IllegalStateException", snapshot.lastFailureRootError)
        assertEquals("connection ended", snapshot.lastFailureMessage)
        assertEquals(false, snapshot.lastFailurePermanent)
    }
}
