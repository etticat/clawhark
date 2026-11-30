package ai.etti.clawhark

internal fun watchCapturePause(
    enabled: Boolean,
    docked: Boolean,
    worn: Boolean?,
    sensorAvailable: Boolean = false,
    pauseForSleep: Boolean = false
): String? = when {
    enabled && docked -> "charging"
    enabled && worn == false -> "off_wrist"
    enabled && sensorAvailable && worn == null -> "checking_wrist"
    pauseForSleep -> "asleep"
    else -> null
}
