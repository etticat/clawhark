package ai.etti.clawhark

import org.junit.Assert.*
import org.junit.Test

class RecordingCaptureClockTest {
    @Test fun successorCannotFallWithinAnEarlierRequest() {
        val clock = RecordingCaptureClock()
        assertEquals(100L, clock.startCapture(100))
        val first = clock.request(100)
        val successor = clock.startCapture(100)
        assertTrue(successor > first)
        val second = clock.request(100)
        assertTrue(second >= successor)
        assertTrue(clock.startCapture(100) > second)
    }

    @Test fun capturesKeepUniqueNamesWhenClockMovesBackwards() {
        val clock = RecordingCaptureClock()
        assertEquals(1_000L, clock.startCapture(1_000))
        assertEquals(1_001L, clock.startCapture(900))
        assertEquals(1_001L, clock.request(900))
        assertEquals(1_002L, clock.startCapture(900))
    }
}
