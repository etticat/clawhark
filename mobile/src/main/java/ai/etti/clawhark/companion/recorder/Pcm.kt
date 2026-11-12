package ai.etti.clawhark.companion.recorder

import kotlin.math.log10
import kotlin.math.sqrt

/** Measurements on raw 16-bit PCM. Diagnostics and the on-screen meter only; nothing is gated on loudness. */
object Pcm {
    data class Stats(val peak: Int, val rms: Double, val allZero: Boolean)

    fun analyze(samples: ShortArray, count: Int): Stats {
        if (count <= 0) return Stats(0, 0.0, true)
        var peak = 0
        var sumSquares = 0.0
        for (i in 0 until count) {
            val value = samples[i].toInt()
            val magnitude = if (value < 0) -value else value
            if (magnitude > peak) peak = magnitude
            sumSquares += value.toDouble() * value
        }
        return Stats(peak, sqrt(sumSquares / count), peak == 0)
    }

    /** RMS in dB relative to full scale; [FLOOR_DB] for digital silence. */
    fun dbfs(rms: Double): Double =
        if (rms <= 0.0) FLOOR_DB else (20.0 * log10(rms / FULL_SCALE)).coerceIn(FLOOR_DB, 0.0)

    /**
     * 0..1 for the meter. A quiet room sits around -55 dBFS and speech at arm's length
     * around -30, so the visible range is [METER_FLOOR_DB]..[METER_CEILING_DB].
     */
    fun meterLevel(rms: Double): Float {
        val db = dbfs(rms)
        return ((db - METER_FLOOR_DB) / (METER_CEILING_DB - METER_FLOOR_DB)).coerceIn(0.0, 1.0).toFloat()
    }

    const val FLOOR_DB = -96.0
    const val METER_FLOOR_DB = -60.0
    const val METER_CEILING_DB = -6.0
    private const val FULL_SCALE = 32768.0
}
