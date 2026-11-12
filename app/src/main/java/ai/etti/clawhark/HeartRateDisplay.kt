package ai.etti.clawhark

import kotlin.math.abs
import kotlin.math.roundToInt

internal fun heartRateDisplayBpm(bpm: Double): Int = bpm.roundToInt()

internal fun heartRateDeltaDisplayBpm(deltaBpm: Double): Int = abs(deltaBpm).roundToInt()

internal fun heartRateTrendDisplayBpmPerMin(trendBpmPerMin: Double): Int = trendBpmPerMin.roundToInt()
