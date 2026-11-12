package ai.etti.clawhark

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Manages Google OAuth2 via the Device Authorization Grant.
 *
 * OAuth client details are loaded from assets/oauth_config.json. Refresh and
 * access tokens are stored in EncryptedSharedPreferences, not in source code.
 */
object AuthManager {
    private const val TAG = "Auth"

    private var clientId = ""
    private var clientSecret = ""

    private const val SCOPE = "https://www.googleapis.com/auth/drive.file"
    private const val CONNECT_TIMEOUT = 30_000
    private const val READ_TIMEOUT = 60_000

    private const val PREF_REFRESH_TOKEN = "refresh_token"
    private const val PREF_ACCESS_TOKEN = "access_token"
    private const val PREF_TOKEN_EXPIRY = "token_expiry"
    private const val PREF_TOKEN_CLIENT_ID = "token_client_id"
    private const val PREF_TOKEN_CLIENT_SECRET = "token_client_secret"

    private const val ENCRYPTED_PREFS_FILE = "clawhark_auth_enc"
    private const val OLD_PREFS_FILE = "clawhark_auth"

    @Volatile private var prefs: SharedPreferences? = null
    @Volatile private var refreshCount = 0
    private val tokenMutex = Mutex()
    private val revokeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun init(context: Context) {
        if (prefs != null) return
        val appContext = context.applicationContext

        try {
            val json = appContext.assets.open("oauth_config.json").bufferedReader().readText()
            val config = JSONObject(json)
            clientId = config.getString("client_id")
            clientSecret = config.optString("client_secret", "")
            AppLog.i(TAG, "OAuth config loaded (client_id ends ...${clientId.takeLast(12)})")
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed to load oauth_config.json from assets; Drive auth will require that file", e)
        }

        prefs = createEncryptedPrefs(appContext)
        migrateFromPlainPrefs(appContext)
    }

    private fun createEncryptedPrefs(context: Context): SharedPreferences {
        return try {
            val masterKeyAlias = MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC)
            EncryptedSharedPreferences.create(
                ENCRYPTED_PREFS_FILE,
                masterKeyAlias,
                context,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Exception) {
            AppLog.e(TAG, "EncryptedSharedPreferences unavailable or corrupted; resetting auth storage", e)
            try {
                context.deleteSharedPreferences(ENCRYPTED_PREFS_FILE)
            } catch (_: Exception) {
            }
            val masterKeyAlias = MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC)
            EncryptedSharedPreferences.create(
                ENCRYPTED_PREFS_FILE,
                masterKeyAlias,
                context,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }
    }

    private fun requirePrefs(): SharedPreferences =
        prefs ?: throw IllegalStateException("AuthManager.init(context) not called")

    private fun migrateFromPlainPrefs(context: Context) {
        val oldPrefs = context.getSharedPreferences(OLD_PREFS_FILE, Context.MODE_PRIVATE)
        val oldRefreshToken = oldPrefs.getString(PREF_REFRESH_TOKEN, null) ?: return
        if (requirePrefs().getString(PREF_REFRESH_TOKEN, null) != null) {
            oldPrefs.edit().clear().apply()
            return
        }

        AppLog.i(TAG, "Migrating OAuth tokens to encrypted storage")
        requirePrefs().edit()
            .putString(PREF_REFRESH_TOKEN, oldRefreshToken)
            .putString(PREF_ACCESS_TOKEN, oldPrefs.getString(PREF_ACCESS_TOKEN, null))
            .putLong(PREF_TOKEN_EXPIRY, oldPrefs.getLong(PREF_TOKEN_EXPIRY, 0))
            .apply()
        oldPrefs.edit().clear().apply()
    }

    fun isAuthenticated(): Boolean {
        return requirePrefs().getString(PREF_REFRESH_TOKEN, null) != null
    }

    /**
     * Adopt a refresh token the user approved on the phone companion, delivered over the
     * encrypted Wear Data Layer. Replaces any existing link without revoking it: Google
     * revokes per grant, so revoking here would also kill the new token.
     *
     * A refresh token only works with the OAuth client that issued it. The phone's normal
     * Google sign-in uses a different client of the same Google Cloud project than the
     * watch's device-code client, so the phone sends that client along and it is kept
     * (encrypted) next to the token. Same project means the same `drive.file` files.
     */
    fun adoptRefreshToken(refreshToken: String, tokenClientId: String? = null, tokenClientSecret: String? = null) {
        require(refreshToken.isNotBlank()) { "refresh token must not be blank" }
        requirePrefs().edit()
            .putString(PREF_REFRESH_TOKEN, refreshToken)
            .remove(PREF_ACCESS_TOKEN)
            .putLong(PREF_TOKEN_EXPIRY, 0)
            .apply {
                if (tokenClientId.isNullOrBlank()) {
                    remove(PREF_TOKEN_CLIENT_ID).remove(PREF_TOKEN_CLIENT_SECRET)
                } else {
                    putString(PREF_TOKEN_CLIENT_ID, tokenClientId)
                    putString(PREF_TOKEN_CLIENT_SECRET, tokenClientSecret.orEmpty())
                }
            }
            .apply()
        AppLog.i(TAG, "Drive refresh token adopted from phone companion")
    }

    /**
     * The Drive link in a form the phone companion can use to upload on the watch's behalf.
     * Client id/secret are null when the token belongs to the watch's own client, which the
     * phone build shares. Callers must never log the result.
     */
    fun exportForPhone(): Triple<String, String?, String?>? {
        val refreshToken = requirePrefs().getString(PREF_REFRESH_TOKEN, null) ?: return null
        val overrideId = requirePrefs().getString(PREF_TOKEN_CLIENT_ID, null)?.takeIf { it.isNotBlank() }
        val overrideSecret = requirePrefs().getString(PREF_TOKEN_CLIENT_SECRET, null).takeIf { overrideId != null }
        return Triple(refreshToken, overrideId, overrideSecret)
    }

    /** The client that issued the stored refresh token: the phone's if it sent one, else ours. */
    private fun refreshClient(): Pair<String, String> {
        val id = requirePrefs().getString(PREF_TOKEN_CLIENT_ID, null)
        return if (id.isNullOrBlank()) {
            clientId to clientSecret
        } else {
            id to requirePrefs().getString(PREF_TOKEN_CLIENT_SECRET, "").orEmpty()
        }
    }

    fun tokenRefreshCount(): Int = refreshCount

    fun invalidateAccessToken() {
        requirePrefs().edit()
            .remove(PREF_ACCESS_TOKEN)
            .putLong(PREF_TOKEN_EXPIRY, 0)
            .apply()
        AppLog.d(TAG, "Access token cache invalidated")
    }

    fun invalidateAccessTokenIfInitialized() {
        prefs?.edit()
            ?.remove(PREF_ACCESS_TOKEN)
            ?.putLong(PREF_TOKEN_EXPIRY, 0)
            ?.apply()
    }

    fun clearAuth() {
        val refreshToken = requirePrefs().getString(PREF_REFRESH_TOKEN, null)
        requirePrefs().edit().clear().apply()
        AppLog.i(TAG, "Drive auth cleared")

        if (refreshToken != null) {
            revokeScope.launch {
                try {
                    val conn = URL("https://oauth2.googleapis.com/revoke")
                        .openConnection() as HttpURLConnection
                    conn.requestMethod = "POST"
                    conn.doOutput = true
                    conn.connectTimeout = CONNECT_TIMEOUT
                    conn.readTimeout = READ_TIMEOUT
                    conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                    OutputStreamWriter(conn.outputStream).use {
                        it.write(formBody("token" to refreshToken))
                    }
                    val code = conn.responseCode
                    AppLog.i(TAG, "Token revocation HTTP $code")
                    conn.disconnect()
                } catch (e: Exception) {
                    AppLog.w(TAG, "Token revocation failed: ${e.message}")
                }
            }
        }
    }

    data class DeviceCodeResponse(
        val deviceCode: String,
        val userCode: String,
        val verificationUrl: String,
        val expiresIn: Int,
        val interval: Int
    )

    sealed class PollResult {
        data class Success(val accessToken: String) : PollResult()
        object Pending : PollResult()
        object SlowDown : PollResult()
        object Expired : PollResult()
        data class Error(val message: String) : PollResult()
    }

    /** Watch-sized reason for the most recent failed [requestDeviceCode], or null after success. */
    @Volatile
    var lastDeviceCodeFailure: String? = null
        private set

    suspend fun requestDeviceCode(): DeviceCodeResponse? = withContext(Dispatchers.IO) {
        lastDeviceCodeFailure = null
        if (clientId.isBlank()) {
            AppLog.e(TAG, "OAuth client_id missing; add app/src/main/assets/oauth_config.json")
            lastDeviceCodeFailure = DriveLinkFailure.MISSING_CLIENT
            return@withContext null
        }

        var conn: HttpURLConnection? = null
        try {
            conn = URL("https://oauth2.googleapis.com/device/code").openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = CONNECT_TIMEOUT
            conn.readTimeout = READ_TIMEOUT
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            OutputStreamWriter(conn.outputStream).use {
                it.write(formBody("client_id" to clientId, "scope" to SCOPE))
            }

            val code = conn.responseCode
            if (code == 200) {
                val json = JSONObject(conn.inputStream.bufferedReader().readText())
                val result = DeviceCodeResponse(
                    deviceCode = json.getString("device_code"),
                    userCode = json.getString("user_code"),
                    verificationUrl = json.optString("verification_url", "https://www.google.com/device"),
                    expiresIn = json.getInt("expires_in"),
                    interval = json.getInt("interval")
                )
                AppLog.i(TAG, "Device code received; expires in ${result.expiresIn}s")
                return@withContext result
            }

            val errorBody = conn.errorStream?.bufferedReader()?.use { it.readText() }
            val failure = DriveLinkFailure.fromDeviceCodeResponse(code, errorBody)
            lastDeviceCodeFailure = failure
            AppLog.e(TAG, "Device code request failed HTTP $code: ${failure.replace('\n', ' ')}")
            null
        } catch (e: Exception) {
            AppLog.e(TAG, "Device code request error", e)
            lastDeviceCodeFailure = DriveLinkFailure.NETWORK
            null
        } finally {
            conn?.disconnect()
        }
    }

    suspend fun pollForAuthorization(deviceCode: String): PollResult = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            conn = URL("https://oauth2.googleapis.com/token").openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = CONNECT_TIMEOUT
            conn.readTimeout = READ_TIMEOUT
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")

            val fields = mutableListOf(
                "client_id" to clientId,
                "device_code" to deviceCode,
                "grant_type" to "urn:ietf:params:oauth:grant-type:device_code"
            )
            if (clientSecret.isNotEmpty()) fields += "client_secret" to clientSecret
            OutputStreamWriter(conn.outputStream).use { it.write(formBody(*fields.toTypedArray())) }

            val code = conn.responseCode
            val resp = if (code in 200..299) {
                conn.inputStream.bufferedReader().readText()
            } else {
                conn.errorStream?.bufferedReader()?.readText() ?: ""
            }

            if (code == 200) {
                val json = JSONObject(resp)
                val accessToken = json.getString("access_token")
                val refreshToken = json.getString("refresh_token")
                val expiresIn = json.getInt("expires_in")
                requirePrefs().edit()
                    .putString(PREF_REFRESH_TOKEN, refreshToken)
                    .putString(PREF_ACCESS_TOKEN, accessToken)
                    .putLong(PREF_TOKEN_EXPIRY, System.currentTimeMillis() + expiresIn * 1000L)
                    // This token came from the watch's own client; drop any phone-issued client.
                    .remove(PREF_TOKEN_CLIENT_ID)
                    .remove(PREF_TOKEN_CLIENT_SECRET)
                    .apply()
                AppLog.i(TAG, "Authorization successful; tokens stored encrypted")
                return@withContext PollResult.Success(accessToken)
            }

            val error = try {
                JSONObject(resp).optString("error", "")
            } catch (_: Exception) {
                ""
            }

            when (error) {
                "authorization_pending" -> PollResult.Pending
                "slow_down" -> PollResult.SlowDown
                "expired_token" -> PollResult.Expired
                "access_denied" -> PollResult.Error("Access denied")
                else -> PollResult.Error("HTTP $code: $error")
            }
        } catch (e: Exception) {
            AppLog.e(TAG, "Authorization poll error", e)
            PollResult.Error(e.message ?: "Unknown error")
        } finally {
            conn?.disconnect()
        }
    }

    suspend fun getAccessToken(): String? {
        val refreshToken = requirePrefs().getString(PREF_REFRESH_TOKEN, null)
        if (refreshToken == null) {
            AppLog.w(TAG, "No refresh token; Drive is not authenticated")
            return null
        }

        val cachedToken = requirePrefs().getString(PREF_ACCESS_TOKEN, null)
        val expiry = requirePrefs().getLong(PREF_TOKEN_EXPIRY, 0)
        if (cachedToken != null && System.currentTimeMillis() < expiry - 120_000) {
            return cachedToken
        }

        return tokenMutex.withLock {
            val recheckedToken = requirePrefs().getString(PREF_ACCESS_TOKEN, null)
            val recheckedExpiry = requirePrefs().getLong(PREF_TOKEN_EXPIRY, 0)
            if (recheckedToken != null && System.currentTimeMillis() < recheckedExpiry - 120_000) {
                return@withLock recheckedToken
            }
            refreshAccessToken(refreshToken)
        }
    }

    private suspend fun refreshAccessToken(refreshToken: String): String? = withContext(Dispatchers.IO) {
        refreshCount++
        var conn: HttpURLConnection? = null
        try {
            conn = URL("https://oauth2.googleapis.com/token").openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = CONNECT_TIMEOUT
            conn.readTimeout = READ_TIMEOUT
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")

            val (refreshClientId, refreshClientSecret) = refreshClient()
            val fields = mutableListOf(
                "client_id" to refreshClientId,
                "refresh_token" to refreshToken,
                "grant_type" to "refresh_token"
            )
            if (refreshClientSecret.isNotEmpty()) fields += "client_secret" to refreshClientSecret
            OutputStreamWriter(conn.outputStream).use { it.write(formBody(*fields.toTypedArray())) }

            val code = conn.responseCode
            if (code == 200) {
                val json = JSONObject(conn.inputStream.bufferedReader().readText())
                val accessToken = json.getString("access_token")
                val expiresIn = json.getInt("expires_in")
                requirePrefs().edit()
                    .putString(PREF_ACCESS_TOKEN, accessToken)
                    .putLong(PREF_TOKEN_EXPIRY, System.currentTimeMillis() + expiresIn * 1000L)
                    .apply()
                AppLog.d(TAG, "Access token refreshed")
                return@withContext accessToken
            }

            AppLog.e(TAG, "Token refresh failed HTTP $code")
            if (code == 400 || code == 401) clearAuth()
            null
        } catch (e: Exception) {
            AppLog.e(TAG, "Token refresh error", e)
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun formBody(vararg fields: Pair<String, String>): String {
        return fields.joinToString("&") { (name, value) ->
            "${URLEncoder.encode(name, "UTF-8")}=${URLEncoder.encode(value, "UTF-8")}"
        }
    }
}
