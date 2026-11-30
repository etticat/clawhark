package ai.etti.clawhark.companion.data

import ai.etti.clawhark.link.WatchReply
import ai.etti.clawhark.link.WatchSnapshot
import android.content.Context

/** Small, non-secret UI state. Tokens never go here (see [DriveAuth]). */
class CompanionPrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("clawhark_companion", Context.MODE_PRIVATE)

    var onboardingDone: Boolean
        get() = prefs.getBoolean("onboarding_done", false)
        set(value) = prefs.edit().putBoolean("onboarding_done", value).apply()

    /** Check Drive every minute for a new watch face and nudge the watch (foreground service). */
    var fastFaceUpdates: Boolean
        get() = prefs.getBoolean("fast_face_updates", true)
        set(value) = prefs.edit().putBoolean("fast_face_updates", value).apply()

    fun deliveredFaceSignature(nodeId: String): String? =
        prefs.getString("face_signature_delivered_$nodeId", null)

    fun markFaceDelivered(nodeId: String, signature: String?) {
        prefs.edit().putString("face_signature_delivered_$nodeId", signature).apply()
    }

    var lastFaceNudgeAtMs: Long
        get() = prefs.getLong("face_nudge_at", 0L)
        set(value) = prefs.edit().putLong("face_nudge_at", value).apply()

    /** The user has copied or shared the agent prompt at least once. */
    var agentHandoffDone: Boolean
        get() = prefs.getBoolean("agent_handoff_done", false)
        set(value) = prefs.edit().putBoolean("agent_handoff_done", value).apply()

    /** Drive was approved on the phone but the watch has not received the token yet. */
    var driveHandoffPending: Boolean
        get() = prefs.getBoolean("drive_handoff_pending", false)
        set(value) = prefs.edit().putBoolean("drive_handoff_pending", value).apply()

    var driveHandoffWatchId: String?
        get() = prefs.getString("drive_handoff_watch_id", null)
        set(value) = prefs.edit().putString("drive_handoff_watch_id", value).apply()

    var agentScopes: Set<String>
        get() = prefs.getStringSet("agent_scopes", null) ?: emptySet()
        set(value) = prefs.edit().putStringSet("agent_scopes", value).apply()

    val hasAgentScopes: Boolean get() = prefs.contains("agent_scopes")

    /** Last watch status, shown dimmed while the watch is out of range. */
    var lastSnapshot: WatchSnapshot?
        get() = prefs.getString("last_snapshot", null)
            ?.let { WatchReply.decode(it.toByteArray())?.snapshot }
        set(value) = prefs.edit()
            .putString("last_snapshot", value?.let { String(WatchReply(true, null, it).encode()) })
            .apply()

    var lastSnapshotAtMs: Long
        get() = prefs.getLong("last_snapshot_at", 0L)
        set(value) = prefs.edit().putLong("last_snapshot_at", value).apply()

    var knownWatches: Map<String, String>
        get() {
            val json = prefs.getString("known_watches", null) ?: return emptyMap()
            return runCatching {
                val watches = org.json.JSONObject(json)
                watches.keys().asSequence().associateWith { watches.getString(it) }
            }.getOrDefault(emptyMap())
        }
        set(value) = prefs.edit().putString("known_watches", org.json.JSONObject(value).toString()).apply()

    var pinnedWatchId: String?
        get() = prefs.getString("pinned_watch_id", null)
        set(value) = prefs.edit().putString("pinned_watch_id", value).apply()

    var lastWatchId: String?
        get() = prefs.getString("last_watch_id", null)
        set(value) = prefs.edit().putString("last_watch_id", value).apply()

    var lastWatchName: String?
        get() = prefs.getString("last_watch_name", null)
        set(value) = prefs.edit().putString("last_watch_name", value).apply()
}
