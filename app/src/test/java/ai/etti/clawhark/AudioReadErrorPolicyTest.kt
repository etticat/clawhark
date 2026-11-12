package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioReadErrorPolicyTest {
    @Test
    fun fatalReadErrorsRestartRecorder() {
        assertTrue(AudioReadErrorPolicy.shouldRestartRecorder(AudioReadErrorPolicy.ERROR_DEAD_OBJECT))
        assertTrue(AudioReadErrorPolicy.shouldRestartRecorder(AudioReadErrorPolicy.ERROR_INVALID_OPERATION))
    }

    @Test
    fun recoverableReadErrorsDoNotRestartRecorderImmediately() {
        assertFalse(AudioReadErrorPolicy.shouldRestartRecorder(AudioReadErrorPolicy.ERROR_BAD_VALUE))
        assertFalse(AudioReadErrorPolicy.shouldRestartRecorder(-999))
    }

    @Test
    fun errorNamesAreStableForBridgeAndLogs() {
        assertEquals("ERROR_DEAD_OBJECT", AudioReadErrorPolicy.errorName(AudioReadErrorPolicy.ERROR_DEAD_OBJECT))
        assertEquals(
            "ERROR_INVALID_OPERATION",
            AudioReadErrorPolicy.errorName(AudioReadErrorPolicy.ERROR_INVALID_OPERATION)
        )
        assertEquals("ERROR_BAD_VALUE", AudioReadErrorPolicy.errorName(AudioReadErrorPolicy.ERROR_BAD_VALUE))
        assertEquals("ERROR(-999)", AudioReadErrorPolicy.errorName(-999))
    }

    @Test
    fun zeroLengthReadsFeedSilentMicDetectionInsteadOfRestartPolicy() {
        assertTrue(AudioReadErrorPolicy.shouldCountAsSilentMicRead(0))
        assertFalse(AudioReadErrorPolicy.shouldRestartRecorder(0))
        assertFalse(AudioReadErrorPolicy.shouldCountAsSilentMicRead(128))
        assertFalse(AudioReadErrorPolicy.shouldCountAsSilentMicRead(AudioReadErrorPolicy.ERROR_DEAD_OBJECT))
    }
}
