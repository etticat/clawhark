package ai.etti.clawhark

import java.util.Locale
import kotlin.math.roundToInt

object StressSignalCopy {
    fun confidenceLine(confidence: Double, signalAlignment: String?, includeAlignment: Boolean = true): String {
        val confidencePct = (confidence.coerceIn(0.0, 1.0) * 100).roundToInt()
        val badge = alignmentBadge(signalAlignment).takeIf { includeAlignment }
        return buildString {
            append("Conf ").append(confidencePct).append("%")
            badge?.let { append(' ').append(it) }
        }
    }

    fun inlineConfidence(confidence: Double, signalAlignment: String?, includeAlignment: Boolean = true): String {
        val confidencePct = (confidence.coerceIn(0.0, 1.0) * 100).roundToInt()
        val badge = alignmentBadge(signalAlignment).takeIf { includeAlignment }
        return buildString {
            append("conf ").append(confidencePct).append("%")
            badge?.let { append(' ').append(it) }
        }
    }

    fun alignmentBadge(signalAlignment: String?): String? {
        return when (signalAlignment?.lowercase(Locale.US)) {
            "aligned_high",
            "aligned_moderate" -> "agree"
            "aligned_low" -> "agree low"
            "mixed_hr_high" -> "HR mix"
            "mixed_hrv_high" -> "HRV mix"
            "time_offset" -> "time offset"
            "time_skewed" -> "time gap"
            else -> null
        }
    }
}
