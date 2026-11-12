package ai.etti.clawhark

import org.json.JSONObject

/**
 * Turns a failed Google device-code response into a short reason that fits the
 * watch screen, so a Drive link failure names its cause instead of a bare HTTP code.
 */
object DriveLinkFailure {
    const val MAX_MESSAGE_CHARS = 64
    const val MISSING_CLIENT = "Add oauth_config.json"
    const val NETWORK = "No connection. Check WiFi."

    fun fromDeviceCodeResponse(httpCode: Int, body: String?): String {
        val json = try {
            body?.let { JSONObject(it) }
        } catch (_: Exception) {
            null
        }
        val error = json?.optString("error", "").orEmpty()
        val description = json?.optString("error_description", "").orEmpty()

        if (error == "invalid_client" && description.contains("client type", ignoreCase = true)) {
            return "Wrong OAuth client type.\nNeeds TV/limited-input client."
        }
        val reason = description.ifBlank { error }
        if (reason.isBlank()) return "Drive code failed (HTTP $httpCode)"
        return trim("Google: $reason")
    }

    private fun trim(message: String): String =
        if (message.length <= MAX_MESSAGE_CHARS) message else message.take(MAX_MESSAGE_CHARS - 1) + "…"
}
