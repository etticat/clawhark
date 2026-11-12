package ai.etti.clawhark

object IntervalThrottlePolicy {
    fun shouldRun(
        force: Boolean,
        nowMs: Long,
        lastAtMs: Long,
        intervalMs: Long
    ): Boolean {
        if (force) return true
        if (lastAtMs <= 0L) return true
        if (nowMs < lastAtMs) return true
        return nowMs - lastAtMs >= intervalMs
    }
}
