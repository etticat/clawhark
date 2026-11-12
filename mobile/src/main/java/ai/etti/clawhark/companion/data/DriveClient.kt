package ai.etti.clawhark.companion.data

import org.json.JSONObject
import java.time.Instant

/** What the phone can see of the user's ClawHark/ Drive folder. Read-only. */
data class DriveOverview(
    val accountEmail: String?,
    val folderFound: Boolean,
    val latestRecordingName: String? = null,
    val latestRecordingAtMs: Long = 0L
)

class DriveClient(private val auth: DriveAuth) {

    /** Null when unlinked or offline. */
    suspend fun overview(): DriveOverview? {
        val token = auth.accessToken() ?: return null
        val about = Http.get("$API/about?fields=user(emailAddress)", token) ?: return null
        if (!about.ok) return null
        val email = runCatching {
            JSONObject(about.body).optJSONObject("user")?.optString("emailAddress")?.takeIf { it.isNotBlank() }
        }.getOrNull()

        val folderQuery = "name = '$FOLDER_NAME' and mimeType = 'application/vnd.google-apps.folder' and trashed = false"
        val folders = Http.get(
            "$API/files?q=${Http.encode(folderQuery)}&orderBy=modifiedTime%20desc&pageSize=1&fields=files(id)",
            token
        )
        val folderId = folders?.takeIf { it.ok }?.let { firstFile(it.body)?.optString("id") }
            ?.takeIf { it.isNotBlank() }
            ?: return DriveOverview(email, folderFound = false)

        val audioQuery = "'$folderId' in parents and trashed = false and name contains 'chunk_'"
        val latest = Http.get(
            "$API/files?q=${Http.encode(audioQuery)}&orderBy=createdTime%20desc&pageSize=1&fields=files(name,createdTime)",
            token
        )?.takeIf { it.ok }?.let { firstFile(it.body) }

        return DriveOverview(
            accountEmail = email,
            folderFound = true,
            latestRecordingName = latest?.optString("name")?.takeIf { it.isNotBlank() },
            latestRecordingAtMs = latest?.optString("createdTime")?.let(::parseTime) ?: 0L
        )
    }

    private fun firstFile(body: String): JSONObject? = runCatching {
        JSONObject(body).optJSONArray("files")?.optJSONObject(0)
    }.getOrNull()

    private fun parseTime(value: String): Long =
        runCatching { Instant.parse(value).toEpochMilli() }.getOrDefault(0L)

    companion object {
        const val FOLDER_NAME = "ClawHark"
        private const val API = "https://www.googleapis.com/drive/v3"
    }
}
