package ai.etti.clawhark.companion.face

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceWatchTest {
    @Test
    fun anyRepublishChangesTheSignature() {
        val first = FaceWatch.signature("id1", "md5a", "2026-11-12T10:00:00Z")
        assertEquals(first, FaceWatch.signature("id1", "md5a", "2026-11-12T10:00:00Z"))
        assertNotEquals(first, FaceWatch.signature("id1", "md5b", "2026-11-12T10:00:00Z"))
        assertNotEquals(first, FaceWatch.signature("id1", "md5a", "2026-11-12T10:05:00Z"))
        assertNotEquals(first, FaceWatch.signature("id2", "md5a", "2026-11-12T10:00:00Z"))
        assertNull(FaceWatch.signature(null, "md5a", "t"))
        assertNull(FaceWatch.signature("", "md5a", "t"))
    }

    @Test
    fun theWatchIsNudgedOnlyForAVersionItHasNotBeenToldAbout() {
        val v1 = FaceWatch.signature("id", "a", "t1")
        val v2 = FaceWatch.signature("id", "b", "t2")
        assertEquals(FaceWatch.Action.NudgeWatch, FaceWatch.decide(v1, lastDelivered = null))
        assertEquals(FaceWatch.Action.Nothing, FaceWatch.decide(v1, lastDelivered = v1))
        assertEquals(FaceWatch.Action.NudgeWatch, FaceWatch.decide(v2, lastDelivered = v1))
        // No face published at all is not news.
        assertEquals(FaceWatch.Action.Nothing, FaceWatch.decide(null, lastDelivered = v1))
        assertEquals(FaceWatch.Action.Nothing, FaceWatch.decide(null, lastDelivered = null))
    }

    @Test
    fun failuresBackOffButNeverPastTheCap() {
        assertEquals(FaceWatch.CHECK_INTERVAL_MS, FaceWatch.nextDelayMs(0))
        assertTrue(FaceWatch.nextDelayMs(1) > FaceWatch.nextDelayMs(0))
        assertTrue(FaceWatch.nextDelayMs(2) >= FaceWatch.nextDelayMs(1))
        assertEquals(FaceWatch.MAX_BACKOFF_MS, FaceWatch.nextDelayMs(50))
    }
}
