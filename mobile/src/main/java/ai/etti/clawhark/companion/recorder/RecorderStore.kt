package ai.etti.clawhark.companion.recorder

import android.annotation.SuppressLint
import android.content.Context
import org.json.JSONObject
import java.io.File

/** How the previous session ended. Survives process death so the screen can explain it. */
data class LastSession(
    val reason: StopReason,
    val startedAtMs: Long,
    val endedAtMs: Long,
    val capturedMs: Long,
    val chunks: Int
) {
    fun toJson(): String = JSONObject()
        .put("reason", reason.name)
        .put("started", startedAtMs)
        .put("ended", endedAtMs)
        .put("captured", capturedMs)
        .put("chunks", chunks)
        .toString()

    companion object {
        fun parse(text: String?): LastSession? = runCatching {
            val json = JSONObject(text ?: return null)
            LastSession(
                reason = StopReason.valueOf(json.getString("reason")),
                startedAtMs = json.optLong("started"),
                endedAtMs = json.optLong("ended"),
                capturedMs = json.optLong("captured"),
                chunks = json.optInt("chunks")
            )
        }.getOrNull()
    }
}

/** Small persistent recorder facts (no secrets), plus the chunk directories. */
class RecorderStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("clawhark_phone_recorder", Context.MODE_PRIVATE)
    val files = ChunkFiles(File(appContext.filesDir, "recorder"))

    // --- Consent and one-time prompts -------------------------------------------------------

    var consentAccepted: Boolean
        get() = prefs.getInt(KEY_CONSENT_VERSION, 0) >= CONSENT_VERSION
        set(value) = prefs.edit()
            .putInt(KEY_CONSENT_VERSION, if (value) CONSENT_VERSION else 0)
            .putLong(KEY_CONSENT_AT, if (value) System.currentTimeMillis() else 0L)
            .apply()

    /** We have shown the system microphone prompt at least once (to tell "never asked" from "denied for good"). */
    var micPermissionAsked: Boolean
        get() = prefs.getBoolean(KEY_MIC_ASKED, false)
        set(value) = prefs.edit().putBoolean(KEY_MIC_ASKED, value).apply()

    var notificationPermissionAsked: Boolean
        get() = prefs.getBoolean(KEY_NOTIF_ASKED, false)
        set(value) = prefs.edit().putBoolean(KEY_NOTIF_ASKED, value).apply()

    // --- Session marker ---------------------------------------------------------------------

    /**
     * Wall-clock start of a session that has not ended cleanly, or 0. Written with commit()
     * so that a process killed a moment later still leaves the evidence.
     */
    var activeSessionStartedAtMs: Long
        get() = prefs.getLong(KEY_ACTIVE_SINCE, 0L)
        @SuppressLint("ApplySharedPref") // must be on disk before the process can die
        set(value) {
            prefs.edit().putLong(KEY_ACTIVE_SINCE, value).commit()
        }

    var lastSession: LastSession?
        get() = LastSession.parse(prefs.getString(KEY_LAST_SESSION, null))
        set(value) = prefs.edit().putString(KEY_LAST_SESSION, value?.toJson()).apply()

    /** The user has seen the "last session was cut short" notice. */
    var interruptionAcknowledged: Boolean
        get() = prefs.getBoolean(KEY_INTERRUPT_ACK, true)
        set(value) = prefs.edit().putBoolean(KEY_INTERRUPT_ACK, value).apply()

    // --- Upload bookkeeping -----------------------------------------------------------------

    var uploadedTotal: Int
        get() = prefs.getInt(KEY_UPLOADED_TOTAL, 0)
        private set(value) = prefs.edit().putInt(KEY_UPLOADED_TOTAL, value).apply()

    var lastUploadedAtMs: Long
        get() = prefs.getLong(KEY_LAST_UPLOAD_AT, 0L)
        private set(value) = prefs.edit().putLong(KEY_LAST_UPLOAD_AT, value).apply()

    fun recordUploaded() {
        uploadedTotal += 1
        lastUploadedAtMs = System.currentTimeMillis()
    }

    companion object {
        /** Bump when the disclosure text changes materially, to ask again. */
        const val CONSENT_VERSION = 1
        private const val KEY_CONSENT_VERSION = "consent_version"
        private const val KEY_CONSENT_AT = "consent_at"
        private const val KEY_MIC_ASKED = "mic_permission_asked"
        private const val KEY_NOTIF_ASKED = "notification_permission_asked"
        private const val KEY_ACTIVE_SINCE = "active_session_started_at"
        private const val KEY_LAST_SESSION = "last_session"
        private const val KEY_INTERRUPT_ACK = "interruption_acknowledged"
        private const val KEY_UPLOADED_TOTAL = "uploaded_total"
        private const val KEY_LAST_UPLOAD_AT = "last_uploaded_at"
    }
}
