package ai.etti.clawhark

import android.content.Context
import kotlin.math.min

enum class RoutineDriveWork {
    Recording,
    Health,
    Investigation,
    AgentFace
}

data class NetworkUploadDecision(
    val allowed: Boolean,
    val reason: String,
    val maxAudioFiles: Int = 0,
    val maxMeteredBytes: Long = 0L
)

/** Pure adaptive upload policy shared by every routine Drive path. */
object NetworkUploadPolicy {
    const val WAITING_FOR_WIFI_STATUS = "WAITING_WIFI"
    const val WAITING_FOR_NETWORK_STATUS = "WAITING_NETWORK"
    const val WAITING_FOR_BATTERY_STATUS = "WAITING_BATTERY"
    const val WAITING_FOR_BACKOFF_STATUS = "WAITING_BACKOFF"
    const val METERED_FALLBACK_AGE_MS = 24L * 60 * 60 * 1000L
    const val METERED_WINDOW_MS = 6L * 60 * 60 * 1000L
    const val METERED_WINDOW_MAX_BYTES = 8L * 1024 * 1024
    const val NORMAL_BATTERY_MIN_PERCENT = 50
    const val PRESSURE_BATTERY_MIN_PERCENT = 30

    fun decide(
        connected: Boolean,
        unmetered: Boolean,
        charging: Boolean,
        batteryPercent: Int,
        backlogAgeMs: Long,
        storagePressurePercent: Int,
        meteredBytesUsedInWindow: Long,
        force: Boolean,
        wifiOnlyEnabled: Boolean,
        batteryPressure: BatteryPressure = BatteryPressure.Normal
    ): NetworkUploadDecision {
        if (!connected) return NetworkUploadDecision(false, "no_active_network")
        if (force) return NetworkUploadDecision(true, "manual_force", Int.MAX_VALUE, Long.MAX_VALUE)
        if (charging) return NetworkUploadDecision(true, "charging_connected", Int.MAX_VALUE, Long.MAX_VALUE)
        if (batteryPressure == BatteryPressure.CriticalBattery ||
            batteryPressure == BatteryPressure.ElevatedDrain
        ) {
            return NetworkUploadDecision(false, "observed_drain_pressure")
        }
        if (batteryPercent in 0 until PRESSURE_BATTERY_MIN_PERCENT) {
            return NetworkUploadDecision(false, "battery_below_30")
        }
        if (wifiOnlyEnabled && !unmetered) {
            return NetworkUploadDecision(false, "user_wifi_only")
        }
        val pressure = backlogAgeMs >= METERED_FALLBACK_AGE_MS || storagePressurePercent >= 75
        if (unmetered) {
            val minimum = if (pressure) PRESSURE_BATTERY_MIN_PERCENT else NORMAL_BATTERY_MIN_PERCENT
            return if (batteryPercent >= minimum) {
                NetworkUploadDecision(true, if (pressure) "unmetered_pressure_trickle" else "unmetered_trickle", 1)
            } else {
                NetworkUploadDecision(false, "unmetered_waiting_for_50_percent")
            }
        }
        if (!pressure) return NetworkUploadDecision(false, "metered_waiting_for_24h_backlog")
        if (batteryPercent < NORMAL_BATTERY_MIN_PERCENT) {
            return NetworkUploadDecision(false, "metered_waiting_for_50_percent")
        }
        val remaining = (METERED_WINDOW_MAX_BYTES - meteredBytesUsedInWindow).coerceAtLeast(0L)
        return if (remaining > 0L) {
            NetworkUploadDecision(true, "metered_bounded_fallback", 1, remaining)
        } else {
            NetworkUploadDecision(false, "metered_8mb_window_exhausted")
        }
    }

    /** Backwards-compatible setting-only decision used by existing settings tests. */
    fun shouldDeferForMeteredNetwork(
        wifiOnlyEnabled: Boolean,
        networkUnmetered: Boolean,
        force: Boolean
    ): Boolean = !force && wifiOnlyEnabled && !networkUnmetered
}

/** Persisted per-operation retry and metered-byte accounting. */
class DriveRetryBackoff(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    data class Snapshot(
        val operation: String,
        val failureCount: Int,
        val nextAttemptAtMs: Long,
        val lastFailureKind: String?,
        val meteredWindowStartedAtMs: Long,
        val meteredBytesUsed: Long
    )

    fun canAttempt(operation: String, nowMs: Long, force: Boolean): Boolean {
        return force || nowMs >= snapshot(operation, nowMs).nextAttemptAtMs
    }

    fun recordFailure(operation: String, errorKind: String, nowMs: Long): Snapshot {
        val current = snapshot(operation, nowMs)
        val failures = (current.failureCount + 1).coerceAtMost(32)
        val delay = retryDelayMs(operation, failures)
        prefs.edit()
            .putInt(key(operation, "failures"), failures)
            .putLong(key(operation, "next"), nowMs + delay)
            .putString(key(operation, "kind"), errorKind)
            .apply()
        return snapshot(operation, nowMs)
    }

    fun recordSuccess(operation: String) {
        prefs.edit()
            .remove(key(operation, "failures"))
            .remove(key(operation, "next"))
            .remove(key(operation, "kind"))
            .apply()
    }

    fun reset(operation: String) = recordSuccess(operation)

    /**
     * A real connectivity-class change is new evidence, unlike a timer firing on the same failed
     * network. Persist the signature so process restarts cannot accidentally clear a retry window.
     */
    fun resetForMeaningfulNetworkChange(
        connected: Boolean,
        unmetered: Boolean
    ): Boolean {
        val signature = when {
            !connected -> "offline"
            unmetered -> "unmetered"
            else -> "metered"
        }
        val previous = prefs.getString(KEY_NETWORK_SIGNATURE, null)
        prefs.edit().putString(KEY_NETWORK_SIGNATURE, signature).apply()
        if (previous == null || previous == signature) return false
        val editor = prefs.edit()
        prefs.all.keys
            .filter { key ->
                key.endsWith("_failures") || key.endsWith("_next") || key.endsWith("_kind")
            }
            .forEach(editor::remove)
        editor.apply()
        return true
    }

    fun recordMeteredBytes(operation: String, bytes: Long, nowMs: Long) {
        val snapshot = snapshot(operation, nowMs)
        val editor = prefs.edit()
        if (snapshot.meteredWindowStartedAtMs <= 0L ||
            nowMs - snapshot.meteredWindowStartedAtMs >= NetworkUploadPolicy.METERED_WINDOW_MS
        ) {
            editor.putLong(key(operation, "metered_window"), nowMs)
            editor.putLong(key(operation, "metered_bytes"), bytes.coerceAtLeast(0L))
        } else {
            editor.putLong(
                key(operation, "metered_bytes"),
                snapshot.meteredBytesUsed + bytes.coerceAtLeast(0L)
            )
        }
        editor.apply()
    }

    fun snapshot(operation: String, nowMs: Long = System.currentTimeMillis()): Snapshot {
        var windowStart = prefs.getLong(key(operation, "metered_window"), 0L)
        var meteredBytes = prefs.getLong(key(operation, "metered_bytes"), 0L)
        if (windowStart > 0L && nowMs - windowStart >= NetworkUploadPolicy.METERED_WINDOW_MS) {
            windowStart = 0L
            meteredBytes = 0L
        }
        return Snapshot(
            operation = operation,
            failureCount = prefs.getInt(key(operation, "failures"), 0),
            nextAttemptAtMs = prefs.getLong(key(operation, "next"), 0L),
            lastFailureKind = prefs.getString(key(operation, "kind"), null),
            meteredWindowStartedAtMs = windowStart,
            meteredBytesUsed = meteredBytes
        )
    }

    companion object {
        private const val PREFS = "drive_retry_backoff"
        private const val KEY_NETWORK_SIGNATURE = "last_network_signature"
        const val BASE_DELAY_MS = 5L * 60 * 1000L
        const val MAX_DELAY_MS = 6L * 60 * 60 * 1000L

        internal fun retryDelayMs(operation: String, failureCount: Int): Long {
            val exponent = (failureCount - 1).coerceIn(0, 8)
            val base = min(MAX_DELAY_MS, BASE_DELAY_MS * (1L shl exponent))
            val jitterPercent = 5 + ((operation.hashCode().toLong().let { if (it < 0) -it else it } + failureCount) % 16)
            return min(MAX_DELAY_MS, base + (base * jitterPercent / 100L))
        }

        private fun key(operation: String, suffix: String): String =
            operation.lowercase().replace(Regex("[^a-z0-9]+"), "_") + "_" + suffix
    }
}
