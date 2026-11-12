package ai.etti.clawhark.companion.recorder

import java.io.InputStream

/**
 * ADTS framing for AAC-LC.
 *
 * Why ADTS and not the watch's M4A: an MP4 keeps its index (`moov`) at the end, so a file
 * that was being written when the phone died is unplayable. ADTS is a plain run of
 * self-describing frames (64 ms each at 16 kHz). Cut it anywhere and everything up to the
 * last whole frame still decodes, which makes "crashed" and "stopped cleanly" the same kind
 * of file with no repair step. The pull and transcribe scripts already accept `.aac`.
 */
object Adts {
    const val HEADER_BYTES = 7
    const val SAMPLES_PER_FRAME = 1024

    /** 13-bit frame length field. */
    const val MAX_FRAME_BYTES = 0x1FFF

    private val SAMPLE_RATES = intArrayOf(
        96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350
    )

    fun sampleRateIndex(sampleRate: Int): Int {
        val index = SAMPLE_RATES.indexOf(sampleRate)
        require(index >= 0) { "Unsupported AAC sample rate $sampleRate" }
        return index
    }

    /** Header for one AAC-LC frame of [payloadBytes] (MPEG-4, no CRC). */
    fun header(payloadBytes: Int, sampleRate: Int, channels: Int): ByteArray =
        ByteArray(HEADER_BYTES).also { writeHeader(it, payloadBytes, sampleRate, channels) }

    fun writeHeader(into: ByteArray, payloadBytes: Int, sampleRate: Int, channels: Int) {
        val frameBytes = payloadBytes + HEADER_BYTES
        require(payloadBytes >= 0 && frameBytes <= MAX_FRAME_BYTES) { "AAC frame of $payloadBytes bytes" }
        require(channels in 1..7) { "Unsupported channel count $channels" }
        val profile = 1 // AAC LC is audio object type 2; ADTS stores type - 1
        val rate = sampleRateIndex(sampleRate)
        into[0] = 0xFF.toByte()
        into[1] = 0xF1.toByte() // sync, MPEG-4, layer 0, no CRC
        into[2] = ((profile shl 6) or (rate shl 2) or (channels shr 2)).toByte()
        into[3] = (((channels and 0x3) shl 6) or (frameBytes shr 11)).toByte()
        into[4] = ((frameBytes shr 3) and 0xFF).toByte()
        into[5] = (((frameBytes and 0x7) shl 5) or 0x1F).toByte() // buffer fullness 0x7FF (VBR)
        into[6] = 0xFC.toByte()
    }

    /** What a file holds up to its last whole frame. */
    data class Scan(val validBytes: Long, val frames: Long, val sampleRate: Int) {
        val durationMs: Long
            get() = if (sampleRate <= 0) 0L else frames * SAMPLES_PER_FRAME * 1000L / sampleRate
    }

    /**
     * Walk frames until the data stops making sense. Used after a crash or power loss: the
     * tail may be half a frame, or blocks the filesystem never got to fill in.
     */
    fun scan(input: InputStream): Scan {
        val header = ByteArray(HEADER_BYTES)
        var validBytes = 0L
        var frames = 0L
        var sampleRate = 0
        while (true) {
            if (!readFully(input, header)) break
            val synced = (header[0].toInt() and 0xFF) == 0xFF && (header[1].toInt() and 0xF6) == 0xF0
            if (!synced) break
            val rateIndex = (header[2].toInt() shr 2) and 0xF
            if (rateIndex >= SAMPLE_RATES.size) break
            val rate = SAMPLE_RATES[rateIndex]
            if (sampleRate != 0 && rate != sampleRate) break
            val frameBytes = ((header[3].toInt() and 0x3) shl 11) or
                ((header[4].toInt() and 0xFF) shl 3) or
                ((header[5].toInt() and 0xE0) shr 5)
            val hasCrc = (header[1].toInt() and 0x1) == 0
            val minBytes = HEADER_BYTES + if (hasCrc) 2 else 0
            if (frameBytes < minBytes) break
            if (!skipFully(input, (frameBytes - HEADER_BYTES).toLong())) break
            sampleRate = rate
            validBytes += frameBytes
            frames += 1
        }
        return Scan(validBytes, frames, sampleRate)
    }

    private fun readFully(input: InputStream, into: ByteArray): Boolean {
        var read = 0
        while (read < into.size) {
            val n = input.read(into, read, into.size - read)
            if (n < 0) return false
            read += n
        }
        return true
    }

    private fun skipFully(input: InputStream, count: Long): Boolean {
        var left = count
        val scratch = ByteArray(2048)
        while (left > 0) {
            val n = input.read(scratch, 0, minOf(left, scratch.size.toLong()).toInt())
            if (n < 0) return false
            left -= n
        }
        return true
    }
}
