package ai.etti.clawhark

object AudioPcmReadPolicy {
    const val PCM_16BIT_FRAME_BYTES = 2

    fun alignedByteCount(readBytes: Int): Int {
        if (readBytes <= 0) return 0
        return readBytes - (readBytes % PCM_16BIT_FRAME_BYTES)
    }

    fun hasPartialFrame(readBytes: Int): Boolean {
        return readBytes > 0 && readBytes % PCM_16BIT_FRAME_BYTES != 0
    }

    /** Samples PCM only for diagnostic voice activity. Every byte is still persisted unchanged. */
    fun diagnosticMaxAmplitude(
        bytes: ByteArray,
        byteCount: Int,
        strideFrames: Int = RecorderBatteryLifePolicy.AUDIO_VAD_SAMPLE_STRIDE_FRAMES,
    ): Int {
        val alignedCount = alignedByteCount(byteCount).coerceAtMost(bytes.size)
        val byteStride = strideFrames.coerceAtLeast(1) * PCM_16BIT_FRAME_BYTES
        var maxAmplitude = 0
        var byteIndex = 0
        while (byteIndex + 1 < alignedCount) {
            val low = bytes[byteIndex].toInt() and 0xFF
            val high = bytes[byteIndex + 1].toInt() shl 8
            val amplitude = kotlin.math.abs((high or low).toShort().toInt())
            if (amplitude > maxAmplitude) maxAmplitude = amplitude
            byteIndex += byteStride
        }
        return maxAmplitude
    }
}
