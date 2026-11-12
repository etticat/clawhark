package ai.etti.clawhark

/** Orders capture identities and manual request boundaries even within one wall-clock tick. */
internal class RecordingCaptureClock {
    private var lastCaptureMs = 0L
    private var lastRequestMs = 0L

    @Synchronized
    fun request(nowMs: Long): Long {
        lastRequestMs = maxOf(nowMs, lastCaptureMs, lastRequestMs)
        return lastRequestMs
    }

    @Synchronized
    fun startCapture(nowMs: Long): Long {
        lastCaptureMs = maxOf(nowMs, lastCaptureMs + 1L, lastRequestMs + 1L)
        return lastCaptureMs
    }
}
