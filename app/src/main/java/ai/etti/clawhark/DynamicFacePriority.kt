package ai.etti.clawhark

import java.util.Locale
import kotlin.math.roundToInt

object DynamicFacePriority {
    const val MIN_PRIORITY = 1
    const val MAX_PRIORITY = 100
    const val DEBUG_PRIORITY = 1
    const val NICE_TO_KNOW_PRIORITY = 10
    const val SOFT_REMINDER_PRIORITY = 25
    const val DEFAULT_AGENT_PRIORITY = 50
    const val IMPORTANT_PRIORITY = 80
    const val MIN_AGENT_TAKEOVER_PRIORITY = SOFT_REMINDER_PRIORITY
    const val DEFAULT_AGENT_FRESH_FOR_MS = 10 * 60 * 1000L
    const val MAX_AGENT_FRESH_FOR_MS = 4 * 60 * 60 * 1000L
    const val MIN_AGENT_DECAY_PER_HOUR = 1.0
    const val DEFAULT_AGENT_DECAY_PER_HOUR = 12.0
    const val MAX_AGENT_FUTURE_SKEW_MS = 5 * 60 * 1000L

    fun coerce(priority: Int): Int = priority.coerceIn(MIN_PRIORITY, MAX_PRIORITY)

    fun parseCompanionPriority(value: String?): Int? {
        val normalized = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (INTEGER_PRIORITY.matches(normalized)) {
            return normalized.toLongOrNull()
                ?.coerceIn(MIN_PRIORITY.toLong(), MAX_PRIORITY.toLong())
                ?.toInt()
                ?: if (normalized.startsWith("-")) MIN_PRIORITY else MAX_PRIORITY
        }
        return PRIORITY_ALIASES[normalized.lowercase(Locale.US)]
    }

    fun parseCompanionPriority(value: Number): Int? {
        val priority = value.toDouble()
        if (!priority.isFinite() || priority % 1.0 != 0.0) return null
        return priority
            .coerceIn(MIN_PRIORITY.toDouble(), MAX_PRIORITY.toDouble())
            .toInt()
    }

    fun priorityRubric(): String =
        "scale: 1=debug/audit only; 10=nice-to-know; 25=soft reminder; " +
            "50=normal actionable; 80=important, beats mild HR 101 but loses to HR 110; " +
            "90=urgent, local ties win; 100=critical companion, still loses to mic safety and protected activity/safety modes"

    fun priorityHelp(): String =
        "integer 1-100 or one of: " + PRIORITY_ALIASES.entries
            .sortedBy { it.key }
            .joinToString(", ") { (alias, priority) -> "$alias=$priority" } +
            "; ${priorityRubric()}"

    fun isValidCompanionPriorityValue(value: Any?): Boolean {
        if (value == null) return true
        return when (value) {
            is Boolean -> false
            is Number -> parseCompanionPriority(value) != null
            is String -> {
                val text = value.trim()
                text.isEmpty() || parseCompanionPriority(text) != null
            }
            else -> false
        }
    }

    fun companionAgeMs(
        updatedAtMs: Long?,
        nowMs: Long,
        freshForMs: Long? = null
    ): Long? {
        val updated = updatedAtMs ?: return null
        val protectedMs = effectiveFreshForMs(freshForMs)
        val ageMs = nowMs - updated
        if (ageMs >= 0L) return ageMs

        val futureSkewMs = if (ageMs == Long.MIN_VALUE) Long.MAX_VALUE else -ageMs
        if (futureSkewMs <= MAX_AGENT_FUTURE_SKEW_MS) return 0L
        return saturatedAdd(protectedMs, futureSkewMs - MAX_AGENT_FUTURE_SKEW_MS)
    }

    fun futureSkewMs(updatedAtMs: Long?, nowMs: Long): Long? {
        val updated = updatedAtMs ?: return null
        val skew = updated - nowMs
        return skew.takeIf { it > 0L }
    }

    fun hasFutureTimestampFault(updatedAtMs: Long?, nowMs: Long): Boolean =
        (futureSkewMs(updatedAtMs, nowMs) ?: 0L) > MAX_AGENT_FUTURE_SKEW_MS

    fun effectiveFreshForMs(freshForMs: Long?): Long =
        freshForMs
            ?.takeIf { it >= 0L }
            ?.coerceAtMost(MAX_AGENT_FRESH_FOR_MS)
            ?: DEFAULT_AGENT_FRESH_FOR_MS

    fun effectiveDecayPerHour(decayPerHour: Double?): Double =
        decayPerHour
            ?.takeIf { it.isFinite() && it >= 0.0 }
            ?.coerceAtLeast(MIN_AGENT_DECAY_PER_HOUR)
            ?: DEFAULT_AGENT_DECAY_PER_HOUR

    fun effectiveCompanionPriority(
        basePriority: Int,
        updatedAtMs: Long?,
        nowMs: Long,
        freshForMs: Long? = null,
        decayPerHour: Double? = null
    ): Int {
        val base = coerce(basePriority)
        val protectedMs = effectiveFreshForMs(freshForMs)
        val ageMs = companionAgeMs(updatedAtMs, nowMs, protectedMs) ?: return base
        if (ageMs <= protectedMs) return base

        val hourlyDecay = effectiveDecayPerHour(decayPerHour)
        val decayableMs = ageMs - protectedMs
        val decay = (decayableMs / HOUR_MS.toDouble() * hourlyDecay).roundToInt()
        return coerce(base - decay)
    }

    private fun saturatedAdd(left: Long, right: Long): Long {
        if (right > 0L && left > Long.MAX_VALUE - right) return Long.MAX_VALUE
        return left + right
    }

    private const val HOUR_MS = 60 * 60 * 1000L
    private val INTEGER_PRIORITY = Regex("[+-]?\\d+")
    private val PRIORITY_ALIASES = linkedMapOf(
        "debug" to DEBUG_PRIORITY,
        "audit" to DEBUG_PRIORITY,
        "background" to NICE_TO_KNOW_PRIORITY,
        "info" to NICE_TO_KNOW_PRIORITY,
        "nice_to_know" to NICE_TO_KNOW_PRIORITY,
        "fyi" to NICE_TO_KNOW_PRIORITY,
        "low" to SOFT_REMINDER_PRIORITY,
        "soft" to SOFT_REMINDER_PRIORITY,
        "normal" to DEFAULT_AGENT_PRIORITY,
        "medium" to DEFAULT_AGENT_PRIORITY,
        "high" to 70,
        "important" to IMPORTANT_PRIORITY,
        "urgent" to 90,
        "critical" to MAX_PRIORITY,
        "emergency" to MAX_PRIORITY
    )
}
