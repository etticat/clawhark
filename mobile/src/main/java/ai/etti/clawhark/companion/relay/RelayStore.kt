package ai.etti.clawhark.companion.relay

import ai.etti.clawhark.link.RelayLink
import android.content.Context
import java.io.File
import org.json.JSONObject

/** One recording the watch handed over, identified by the SHA-256 of the bytes it sent. */
data class RelayEntry(
    val name: String,
    val sizeBytes: Long,
    val sha256: String,
    val state: RelayLink.State,
    val detail: String? = null,
    val updatedAtMs: Long = 0L
)

/**
 * Pure ledger rules. The ledger is what lets the phone answer "uploaded" for a file whose
 * local copy is already gone, which is the signal that allows the watch to delete its own.
 */
object RelayLedger {
    const val MAX_ENTRIES = 600

    /** What to tell the watch about [ref], given what the ledger holds and what is on disk. */
    fun statusFor(ref: RelayLink.FileRef, entry: RelayEntry?, inboxHasFile: Boolean): RelayLink.State = when {
        entry == null -> RelayLink.State.Unknown
        // Same hash but a different name or size is not the file being asked about.
        entry.name != ref.name || entry.sizeBytes != ref.sizeBytes -> RelayLink.State.Unknown
        entry.state == RelayLink.State.Uploaded -> RelayLink.State.Uploaded
        entry.state == RelayLink.State.Failed -> RelayLink.State.Failed
        // "Stored" is only true while the bytes are really here; otherwise ask for them again.
        entry.state == RelayLink.State.Stored && inboxHasFile -> RelayLink.State.Stored
        else -> RelayLink.State.Unknown
    }

    /** Keep the newest entries; uploaded ones are the first to be forgotten. */
    fun prune(entries: List<RelayEntry>): List<RelayEntry> {
        if (entries.size <= MAX_ENTRIES) return entries
        val keep = entries.sortedWith(
            compareBy<RelayEntry> { it.state == RelayLink.State.Uploaded }.thenByDescending { it.updatedAtMs }
        ).take(MAX_ENTRIES)
        return keep
    }
}

class RelayStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("clawhark_watch_relay", Context.MODE_PRIVATE)

    /** Private app storage: relayed audio is never readable by other apps. */
    val inbox: File = File(appContext.filesDir, "relay/inbox").apply { mkdirs() }

    fun fileFor(name: String): File = File(inbox, name)

    /** A transfer in progress. Its length is how the watch knows where to resume. */
    fun partFor(name: String): File = File(inbox, "$name.part")

    var transferStartedAtMs: Long
        get() = prefs.getLong("transfer_started_at", System.currentTimeMillis())
        set(value) = prefs.edit().putLong("transfer_started_at", value).apply()

    fun entry(sha256: String): RelayEntry? = prefs.getString(KEY_PREFIX + sha256, null)?.let(::parse)

    fun all(): List<RelayEntry> = prefs.all.entries
        .filter { it.key.startsWith(KEY_PREFIX) }
        .mapNotNull { (it.value as? String)?.let(::parse) }

    fun stored(): List<RelayEntry> = all().filter { it.state == RelayLink.State.Stored }.sortedByDescending { it.name }

    @Synchronized
    fun put(entry: RelayEntry) {
        val stamped = entry.copy(updatedAtMs = System.currentTimeMillis())
        prefs.edit().putString(KEY_PREFIX + stamped.sha256, serialize(stamped)).apply()
        val everything = all()
        if (everything.size > RelayLedger.MAX_ENTRIES) {
            val keep = RelayLedger.prune(everything).map { it.sha256 }.toSet()
            prefs.edit().apply { everything.filter { it.sha256 !in keep }.forEach { remove(KEY_PREFIX + it.sha256) } }.apply()
        }
    }

    fun status(ref: RelayLink.FileRef): RelayLink.State =
        RelayLedger.statusFor(ref, entry(ref.sha256), fileFor(ref.name).isFile)

    var lastRelayedAtMs: Long
        get() = prefs.getLong("last_relayed_at", 0L)
        set(value) = prefs.edit().putLong("last_relayed_at", value).apply()

    var relayedTotal: Int
        get() = prefs.getInt("relayed_total", 0)
        set(value) = prefs.edit().putInt("relayed_total", value).apply()

    private fun serialize(e: RelayEntry) = JSONObject()
        .put("name", e.name).put("size", e.sizeBytes).put("sha256", e.sha256)
        .put("state", e.state.wire).put("detail", e.detail ?: JSONObject.NULL).put("at", e.updatedAtMs)
        .toString()

    private fun parse(text: String): RelayEntry? = runCatching {
        val j = JSONObject(text)
        RelayEntry(
            name = j.getString("name"),
            sizeBytes = j.getLong("size"),
            sha256 = j.getString("sha256"),
            state = RelayLink.State.fromWire(j.optString("state")),
            detail = if (j.isNull("detail")) null else j.optString("detail"),
            updatedAtMs = j.optLong("at")
        )
    }.getOrNull()

    private companion object {
        const val KEY_PREFIX = "f_"
    }
}
