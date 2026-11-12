package ai.etti.clawhark.companion.data

import ai.etti.clawhark.companion.PhoneLog
import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/** OAuth client shared with the watch app, read from the gitignored oauth_config.json asset. */
data class OAuthConfig(
    /** "TVs and limited-input devices" client: the watch's own linking, and agents. */
    val clientId: String,
    val clientSecret: String,
    /**
     * Optional "Web application" client of the same Google Cloud project. When present the
     * phone uses Android's normal Google sign-in (account picker, then Allow) instead of
     * the device-code page. It also needs an "Android" client registered for this app's
     * package and signing certificate; that one is matched by Google and never named here.
     */
    val webClientId: String? = null,
    val webClientSecret: String = ""
) {
    companion object {
        fun parse(json: String): OAuthConfig? = runCatching {
            val obj = JSONObject(json)
            val id = obj.getString("client_id").trim()
            // The checked-in example file must never be mistaken for a real client.
            if (id.isBlank() || id.startsWith("YOUR_")) return null
            val webId = obj.optString("web_client_id", "").trim()
                .takeIf { it.isNotBlank() && !it.startsWith("YOUR_") }
            OAuthConfig(
                clientId = id,
                clientSecret = obj.optString("client_secret", "").trim(),
                webClientId = webId,
                webClientSecret = if (webId != null) obj.optString("web_client_secret", "").trim() else ""
            )
        }.getOrNull()

        fun load(context: Context): OAuthConfig? = runCatching {
            context.assets.open("oauth_config.json").bufferedReader().use { it.readText() }
        }.getOrNull()?.let(::parse)
    }
}

/**
 * Google device-code OAuth for the phone, mirroring the watch's AuthManager.
 * The refresh token lives only in encrypted preferences on this device and, once
 * handed over the encrypted Wear Data Layer, on the watch.
 */
class DriveAuth(context: Context) {
    private val appContext = context.applicationContext
    val config: OAuthConfig? = OAuthConfig.load(appContext)
    private val prefs: SharedPreferences by lazy { createPrefs() }
    private val tokenMutex = Mutex()

    data class DeviceCode(
        val deviceCode: String,
        val userCode: String,
        val verificationUrl: String,
        val expiresInSec: Int,
        val intervalSec: Int
    )

    sealed interface CodeResult {
        data class Ready(val code: DeviceCode) : CodeResult
        data class Failed(val message: String) : CodeResult
    }

    sealed interface PollResult {
        data object Approved : PollResult
        data object Pending : PollResult
        data object SlowDown : PollResult
        data object Denied : PollResult
        data object Expired : PollResult
        data class Failed(val message: String) : PollResult
    }

    val isLinked: Boolean get() = refreshToken != null
    val refreshToken: String? get() = prefs.getString(KEY_REFRESH, null)

    /** True when this build can use Android's normal Google sign-in. */
    val supportsGoogleSignIn: Boolean get() = config?.webClientId != null

    /**
     * The client that issued the stored token, when it is not the watch's own. The watch
     * needs it to refresh the token; null means the watch's client works as is.
     */
    val issuingClient: Pair<String, String>?
        get() = prefs.getString(KEY_TOKEN_CLIENT_ID, null)?.takeIf { it.isNotBlank() }
            ?.let { it to prefs.getString(KEY_TOKEN_CLIENT_SECRET, "").orEmpty() }

    /**
     * Use the Drive link the watch already has, so the phone can upload on its behalf
     * without a second sign-in. A null client means the token belongs to the device-code
     * client both apps are built with.
     */
    fun adoptFromWatch(refreshToken: String, clientId: String?, clientSecret: String?) {
        prefs.edit()
            .putString(KEY_REFRESH, refreshToken)
            .remove(KEY_ACCESS)
            .putLong(KEY_EXPIRY, 0)
            .apply {
                if (clientId.isNullOrBlank()) {
                    remove(KEY_TOKEN_CLIENT_ID).remove(KEY_TOKEN_CLIENT_SECRET)
                } else {
                    putString(KEY_TOKEN_CLIENT_ID, clientId).putString(KEY_TOKEN_CLIENT_SECRET, clientSecret.orEmpty())
                }
            }
            .apply()
    }

    sealed interface SignInResult {
        data object Linked : SignInResult
        data class Failed(val message: String) : SignInResult
    }

    /** Trade the one-time code from Google sign-in for a long-lived refresh token. */
    suspend fun exchangeAuthCode(authCode: String): SignInResult {
        val cfg = config
        val webId = cfg?.webClientId ?: return SignInResult.Failed("Google sign-in isn't configured in this build.")
        val params = buildList {
            add("code" to authCode)
            add("client_id" to webId)
            if (cfg.webClientSecret.isNotEmpty()) add("client_secret" to cfg.webClientSecret)
            add("grant_type" to "authorization_code")
        }
        val response = Http.postForm(TOKEN_URL, *params.toTypedArray())
            ?: return SignInResult.Failed("No connection. Check your internet and try again.")
        val json = runCatching { JSONObject(response.body) }.getOrNull()
        if (!response.ok || json == null) {
            val detail = json?.optString("error_description")?.takeIf { it.isNotBlank() }
                ?: json?.optString("error")?.takeIf { it.isNotBlank() }
                ?: "HTTP ${response.code}"
            return SignInResult.Failed("Google didn't complete the sign-in: $detail")
        }
        val refresh = json.optString("refresh_token").takeIf { it.isNotBlank() }
            ?: return SignInResult.Failed("Google didn't grant long-term access. Try again.")
        prefs.edit()
            .putString(KEY_REFRESH, refresh)
            .putString(KEY_ACCESS, json.optString("access_token"))
            .putLong(KEY_EXPIRY, System.currentTimeMillis() + json.optLong("expires_in", 3600) * 1000)
            .putString(KEY_TOKEN_CLIENT_ID, webId)
            .putString(KEY_TOKEN_CLIENT_SECRET, cfg.webClientSecret)
            .apply()
        return SignInResult.Linked
    }

    suspend fun requestDeviceCode(): CodeResult {
        val cfg = config ?: return CodeResult.Failed("This build has no Google OAuth client configured.")
        val response = Http.postForm(DEVICE_CODE_URL, "client_id" to cfg.clientId, "scope" to SCOPE)
            ?: return CodeResult.Failed("No connection. Check your internet and try again.")
        val json = runCatching { JSONObject(response.body) }.getOrNull()
        if (!response.ok || json == null) {
            val detail = json?.optString("error_description")?.takeIf { it.isNotBlank() }
                ?: json?.optString("error")?.takeIf { it.isNotBlank() }
                ?: "HTTP ${response.code}"
            return CodeResult.Failed("Google refused the request: $detail")
        }
        return CodeResult.Ready(
            DeviceCode(
                deviceCode = json.getString("device_code"),
                userCode = json.getString("user_code"),
                verificationUrl = json.optString("verification_url", "https://www.google.com/device"),
                expiresInSec = json.optInt("expires_in", 1800),
                intervalSec = json.optInt("interval", 5)
            )
        )
    }

    suspend fun poll(deviceCode: String): PollResult {
        val cfg = config ?: return PollResult.Failed("Missing OAuth client.")
        val params = buildList {
            add("client_id" to cfg.clientId)
            if (cfg.clientSecret.isNotEmpty()) add("client_secret" to cfg.clientSecret)
            add("device_code" to deviceCode)
            add("grant_type" to "urn:ietf:params:oauth:grant-type:device_code")
        }
        // A dropped request while waiting is not fatal; keep polling.
        val response = Http.postForm(TOKEN_URL, *params.toTypedArray()) ?: return PollResult.Pending
        val json = runCatching { JSONObject(response.body) }.getOrNull()
            ?: return PollResult.Failed("Unexpected reply from Google (HTTP ${response.code}).")
        if (response.ok) {
            val refresh = json.optString("refresh_token").takeIf { it.isNotBlank() }
                ?: return PollResult.Failed("Google did not return a refresh token.")
            prefs.edit()
                .putString(KEY_REFRESH, refresh)
                .putString(KEY_ACCESS, json.optString("access_token"))
                .putLong(KEY_EXPIRY, System.currentTimeMillis() + json.optLong("expires_in", 3600) * 1000)
                // Issued by the watch's own client.
                .remove(KEY_TOKEN_CLIENT_ID)
                .remove(KEY_TOKEN_CLIENT_SECRET)
                .apply()
            return PollResult.Approved
        }
        return when (json.optString("error")) {
            "authorization_pending" -> PollResult.Pending
            "slow_down" -> PollResult.SlowDown
            "access_denied" -> PollResult.Denied
            "expired_token" -> PollResult.Expired
            else -> PollResult.Failed(
                json.optString("error_description").ifBlank { json.optString("error", "HTTP ${response.code}") }
            )
        }
    }

    /** A valid access token, or null when unlinked, offline, or the grant was revoked. */
    suspend fun accessToken(): String? = tokenMutex.withLock {
        val refresh = refreshToken ?: return null
        val cached = prefs.getString(KEY_ACCESS, null)
        if (!cached.isNullOrBlank() && System.currentTimeMillis() < prefs.getLong(KEY_EXPIRY, 0) - 120_000) {
            return cached
        }
        val (refreshClientId, refreshClientSecret) = issuingClient
            ?: config?.let { it.clientId to it.clientSecret }
            ?: return null
        val params = buildList {
            add("client_id" to refreshClientId)
            if (refreshClientSecret.isNotEmpty()) add("client_secret" to refreshClientSecret)
            add("refresh_token" to refresh)
            add("grant_type" to "refresh_token")
        }
        val response = Http.postForm(TOKEN_URL, *params.toTypedArray()) ?: return null
        if (response.code == 400 || response.code == 401) {
            // invalid_grant: access was revoked (here, on the watch, or in the Google account).
            PhoneLog.w("DriveAuth", "token refresh rejected HTTP ${response.code} ${errorName(response.body)}; forgetting the phone's Drive link")
            forget()
            return null
        }
        if (!response.ok) {
            PhoneLog.w("DriveAuth", "token refresh failed HTTP ${response.code} ${errorName(response.body)}")
            return null
        }
        val json = runCatching { JSONObject(response.body) }.getOrNull() ?: return null
        val access = json.optString("access_token").takeIf { it.isNotBlank() } ?: return null
        prefs.edit()
            .putString(KEY_ACCESS, access)
            .putLong(KEY_EXPIRY, System.currentTimeMillis() + json.optLong("expires_in", 3600) * 1000)
            .apply()
        access
    }

    /** Google's short error code only ("invalid_grant"); never the body, which can echo credentials. */
    private fun errorName(body: String): String =
        runCatching { JSONObject(body).optString("error") }.getOrDefault("").take(60)

    /** Drop the local token without revoking the Google grant. */
    fun forget() {
        prefs.edit().clear().apply()
    }

    /** Revoke the whole grant at Google (watch, phone and agents alike), then forget it. */
    suspend fun revokeAndForget() {
        val refresh = refreshToken
        forget()
        if (refresh != null) Http.postForm(REVOKE_URL, "token" to refresh)
    }

    private fun createPrefs(): SharedPreferences {
        fun create() = EncryptedSharedPreferences.create(
            PREFS_FILE,
            MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
            appContext,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
        return try {
            create()
        } catch (_: Exception) {
            // Keystore/pref mismatch (e.g. restored data): start clean rather than crash.
            appContext.deleteSharedPreferences(PREFS_FILE)
            create()
        }
    }

    companion object {
        const val SCOPE = "https://www.googleapis.com/auth/drive.file"
        private const val DEVICE_CODE_URL = "https://oauth2.googleapis.com/device/code"
        private const val TOKEN_URL = "https://oauth2.googleapis.com/token"
        private const val REVOKE_URL = "https://oauth2.googleapis.com/revoke"
        private const val PREFS_FILE = "clawhark_phone_auth_enc"
        private const val KEY_REFRESH = "refresh_token"
        private const val KEY_ACCESS = "access_token"
        private const val KEY_EXPIRY = "token_expiry"
        private const val KEY_TOKEN_CLIENT_ID = "token_client_id"
        private const val KEY_TOKEN_CLIENT_SECRET = "token_client_secret"
    }
}
