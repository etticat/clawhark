package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Test

class MicAutoRecoveryPolicyTest {
    @Test
    fun retriesRapidlyThenCapsAtOneMinute() {
        assertEquals(500L, MicAutoRecoveryPolicy.delayMs(0))
        assertEquals(2_000L, MicAutoRecoveryPolicy.delayMs(1))
        assertEquals(5_000L, MicAutoRecoveryPolicy.delayMs(2))
        assertEquals(15_000L, MicAutoRecoveryPolicy.delayMs(3))
        assertEquals(60_000L, MicAutoRecoveryPolicy.delayMs(4))
        assertEquals(60_000L, MicAutoRecoveryPolicy.delayMs(100))
    }
}
