package ai.etti.clawhark

import java.util.Locale

data class CyclingHeartRateZone(
    val zone: Int,
    val label: String,
    val line: String,
    val guidanceLine: String,
    val targetLine: String
)

data class CyclingZoneTarget(
    val lowBpm: Int,
    val highBpm: Int
) {
    init {
        require(isValid(lowBpm, highBpm)) {
            "Cycling Zone 2 target must use BPM in $MIN_BPM..$MAX_BPM with high at least " +
                "$MIN_WIDTH_BPM bpm above low"
        }
    }

    fun targetLine(): String = "Target Z2 $lowBpm-$highBpm"

    companion object {
        const val MIN_BPM = 80
        const val MAX_BPM = 220
        const val MIN_WIDTH_BPM = 5
        const val DEFAULT_LOW_BPM = 120
        const val DEFAULT_HIGH_BPM = 140

        val DEFAULT = CyclingZoneTarget(DEFAULT_LOW_BPM, DEFAULT_HIGH_BPM)

        fun isValid(lowBpm: Int, highBpm: Int): Boolean {
            return lowBpm in MIN_BPM..MAX_BPM &&
                highBpm in MIN_BPM..MAX_BPM &&
                highBpm - lowBpm >= MIN_WIDTH_BPM
        }

        fun fromBpm(lowBpm: Int?, highBpm: Int?): CyclingZoneTarget? {
            if (lowBpm == null && highBpm == null) return null
            require(lowBpm != null && highBpm != null) {
                "Cycling Zone 2 target requires both low and high BPM"
            }
            require(isValid(lowBpm, highBpm)) {
                "Cycling Zone 2 target must use BPM in $MIN_BPM..$MAX_BPM with high at least " +
                    "$MIN_WIDTH_BPM bpm above low"
            }
            return CyclingZoneTarget(lowBpm, highBpm)
        }
    }
}

internal object ExercisePresentation {
    const val CYCLING_TARGET_ZONE = 2
    const val CYCLING_ZONE_2_LOW_BPM = CyclingZoneTarget.DEFAULT_LOW_BPM
    const val CYCLING_ZONE_2_HIGH_BPM = CyclingZoneTarget.DEFAULT_HIGH_BPM

    fun isBikingType(value: String): Boolean {
        val normalized = value.normalizedExerciseToken()
        return normalized in BIKING_TOKENS ||
            normalized.endsWith("_BIKING") ||
            normalized.endsWith("_CYCLING")
    }

    fun isBikingActivityState(value: String?): Boolean {
        val normalized = value?.normalizedExerciseToken().orEmpty()
        if (normalized.isBlank()) return false
        return isBikingType(normalized) ||
            normalized.contains("_BIKE") ||
            normalized.contains("_BIKING") ||
            normalized.contains("_BICYCLE") ||
            normalized.contains("_BICYCLING") ||
            normalized.contains("_CYCLING") ||
            normalized.contains("_CYCLE")
    }

    fun label(value: String): String {
        return value
            .normalizedExerciseToken()
            .removePrefix("EXERCISE_TYPE_")
            .removePrefix("WORKOUT_TYPE_")
            .removePrefix("ACTIVITY_TYPE_")
            .replace('_', ' ')
            .lowercase(Locale.US)
            .split(' ')
            .filter { it.isNotBlank() }
            .joinToString(" ") { it.replaceFirstChar { char -> char.titlecase(Locale.US) } }
            .ifBlank { "Exercise" }
    }

    fun cyclingHeartRateZone(
        displayBpm: Int,
        target: CyclingZoneTarget = CyclingZoneTarget.DEFAULT
    ): CyclingHeartRateZone {
        val zone = when {
            displayBpm < target.lowBpm -> 1
            displayBpm <= target.highBpm -> 2
            displayBpm <= target.highBpm + 15 -> 3
            displayBpm <= target.highBpm + 30 -> 4
            else -> 5
        }
        val label = when (zone) {
            1 -> "Below Z2"
            2 -> "Zone 2"
            3 -> "Tempo"
            4 -> "Threshold"
            else -> "Peak"
        }
        val guidance = when {
            zone < CYCLING_TARGET_ZONE -> "Move up to Z2"
            zone == CYCLING_TARGET_ZONE -> "Hold Z2"
            displayBpm <= target.highBpm + 15 -> "Ease down to Z2"
            else -> "Back down to Z2"
        }
        return CyclingHeartRateZone(
            zone = zone,
            label = label,
            line = "Z$zone $displayBpm",
            guidanceLine = guidance,
            targetLine = cyclingZoneTargetLine(target)
        )
    }

    fun cyclingZoneTargetLine(
        target: CyclingZoneTarget = CyclingZoneTarget.DEFAULT
    ): String = target.targetLine()

    private fun String.normalizedExerciseToken(): String {
        return trim()
            .uppercase(Locale.US)
            .replace(Regex("[^A-Z0-9]+"), "_")
            .trim('_')
    }

    private val BIKING_TOKENS = setOf(
        "BIKING",
        "BIKE",
        "BICYCLE",
        "BICYCLING",
        "CYCLING",
        "CYCLE",
        "RIDE",
        "BIKE_RIDE",
        "BICYCLE_RIDE",
        "ROAD_BIKING",
        "ROAD_CYCLING",
        "MOUNTAIN_BIKING",
        "MOUNTAIN_BIKE",
        "MOUNTAIN_CYCLING",
        "BIKING_STATIONARY",
        "STATIONARY_BIKING",
        "STATIONARY_BIKE",
        "INDOOR_BIKING",
        "INDOOR_BIKE",
        "INDOOR_CYCLING",
        "SPINNING"
    )
}
