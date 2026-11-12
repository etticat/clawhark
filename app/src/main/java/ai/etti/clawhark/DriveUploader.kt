package ai.etti.clawhark

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.io.Closeable
import java.net.HttpURLConnection
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

internal const val DRIVE_FOLDER_SEARCH_FIELDS = "files(id,name,modifiedTime,createdTime)"
internal const val DRIVE_FOLDER_SEARCH_ORDER_BY = "modifiedTime desc"
internal const val DRIVE_FOLDER_SEARCH_PAGE_SIZE = 10
internal const val DRIVE_ROOT_FILE_SEARCH_FIELDS = "files(id,name,modifiedTime,size,md5Checksum,appProperties)"
internal const val DRIVE_ACCOUNT_FIELDS = "user(emailAddress,displayName,permissionId)"
private const val DRIVE_ACCOUNT_IDENTITY_REFRESH_INTERVAL_MS = 24 * 60 * 60 * 1000L
private const val DRIVE_ACCOUNT_IDENTITY_RETRY_INTERVAL_MS = 60 * 60 * 1000L
private const val DRIVE_UPLOAD_MAX_WALL_CLOCK_MS = 10L * 60 * 1000L
private const val DRIVE_UPLOAD_NO_PROGRESS_MS = 120L * 1000L

private class DriveUploadDeadline(private val connection: HttpURLConnection) : Closeable {
    private val startedAtMs = System.currentTimeMillis()
    private val lastProgressAtMs = AtomicLong(startedAtMs)
    private val timedOut = AtomicBoolean(false)
    private val monitor = scheduler.scheduleAtFixedRate({
        val now = System.currentTimeMillis()
        if (now - startedAtMs >= DRIVE_UPLOAD_MAX_WALL_CLOCK_MS ||
            now - lastProgressAtMs.get() >= DRIVE_UPLOAD_NO_PROGRESS_MS
        ) {
            timedOut.set(true)
            connection.disconnect()
        }
    }, 10L, 10L, TimeUnit.SECONDS)

    fun markProgress() {
        lastProgressAtMs.set(System.currentTimeMillis())
    }

    fun throwIfTimedOut() {
        if (timedOut.get()) throw SocketTimeoutException("Drive upload exceeded progress/deadline budget")
    }

    override fun close() {
        monitor.cancel(false)
        connection.disconnect()
    }

    companion object {
        private val scheduler = Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "clawhark-drive-upload-deadline").apply { isDaemon = true }
        }
    }
}

internal fun driveFolderSearchQuery(name: String, parentId: String? = null): String {
    return buildString {
        append("name='")
        append(driveQueryLiteral(name))
        append("' and mimeType='application/vnd.google-apps.folder' and trashed=false")
        if (parentId != null) {
            append(" and '")
            append(driveQueryLiteral(parentId))
            append("' in parents")
        }
    }
}

internal fun driveFolderSearchUrl(name: String, parentId: String? = null): String {
    val query = driveFolderSearchQuery(name, parentId)
    return "https://www.googleapis.com/drive/v3/files" +
        "?q=${URLEncoder.encode(query, "UTF-8")}" +
        "&fields=${URLEncoder.encode(DRIVE_FOLDER_SEARCH_FIELDS, "UTF-8")}" +
        "&orderBy=${URLEncoder.encode(DRIVE_FOLDER_SEARCH_ORDER_BY, "UTF-8")}" +
        "&pageSize=$DRIVE_FOLDER_SEARCH_PAGE_SIZE"
}

internal fun driveAccountAboutUrl(): String {
    return "https://www.googleapis.com/drive/v3/about" +
        "?fields=${URLEncoder.encode(DRIVE_ACCOUNT_FIELDS, "UTF-8")}"
}

internal fun driveRootFileSearchQuery(parentId: String, name: String): String {
    return buildString {
        append("'")
        append(driveQueryLiteral(parentId))
        append("' in parents and name='")
        append(driveQueryLiteral(name))
        append("' and trashed=false")
    }
}

internal fun driveRootFileSearchUrl(parentId: String, name: String): String {
    val query = driveRootFileSearchQuery(parentId, name)
    return "https://www.googleapis.com/drive/v3/files" +
        "?q=${URLEncoder.encode(query, "UTF-8")}" +
        "&fields=${URLEncoder.encode(DRIVE_ROOT_FILE_SEARCH_FIELDS, "UTF-8")}" +
        "&orderBy=${URLEncoder.encode(DRIVE_FOLDER_SEARCH_ORDER_BY, "UTF-8")}" +
        "&pageSize=$DRIVE_FOLDER_SEARCH_PAGE_SIZE"
}

internal fun driveRootFileNameIsSafe(name: String): Boolean {
    val trimmed = name.trim()
    return trimmed.isNotEmpty() &&
        trimmed == name &&
        trimmed != "." &&
        trimmed != ".." &&
        !trimmed.contains('/') &&
        !trimmed.contains('\\') &&
        trimmed.toByteArray(Charsets.UTF_8).size <= 128
}

internal fun driveUploadMimeType(fileName: String): String {
    return when (fileName.substringAfterLast('.', missingDelimiterValue = "").lowercase(Locale.US)) {
        "m4a" -> "audio/mp4"
        "wav" -> "audio/wav"
        "log" -> "text/plain"
        "gz" -> "application/gzip"
        "jsonl" -> "application/x-ndjson"
        "json" -> "application/json"
        "png" -> "image/png"
        "jpg",
        "jpeg" -> "image/jpeg"
        else -> "application/octet-stream"
    }
}

private fun driveQueryLiteral(value: String): String {
    return value.replace("\\", "\\\\").replace("'", "\\'")
}

private fun cleanDriveString(value: String?): String? {
    return value?.trim()?.takeIf { it.isNotEmpty() }
}

private fun driveDiagnosticToken(value: String): String {
    return value
        .lowercase(Locale.US)
        .replace(Regex("[^a-z0-9]+"), "_")
        .trim('_')
        .ifEmpty { "unknown" }
}

internal fun driveAppPropertyFitsLimit(key: String, value: String): Boolean {
    return key.toByteArray(Charsets.UTF_8).size + value.toByteArray(Charsets.UTF_8).size <=
        DRIVE_APP_PROPERTY_UTF8_LIMIT_BYTES
}

private fun JSONObject.putDriveAppPropertyIfWithinLimit(key: String, value: String) {
    if (driveAppPropertyFitsLimit(key, value)) {
        put(key, value)
    } else {
        AppLog.w(
            DriveUploader.TAG,
            "Skipping Drive appProperty '$key'; key+value exceeds ${DRIVE_APP_PROPERTY_UTF8_LIMIT_BYTES}B"
        )
    }
}

internal fun driveFolderDiagnosticStage(folderRole: String, action: String): String {
    return "folder_${driveDiagnosticToken(action)}_${driveDiagnosticToken(folderRole)}"
}

internal fun driveFolderUnavailableErrorKind(folderRole: String): String {
    return "${driveDiagnosticToken(folderRole)}_folder_unavailable"
}

internal fun driveFolderNotFoundErrorKind(folderRole: String): String {
    return "${driveDiagnosticToken(folderRole)}_folder_not_found"
}

internal fun driveHttpErrorKind(code: Int): String = "http_$code"

internal fun driveExceptionErrorKind(error: Exception): String {
    return when (error) {
        is java.net.ConnectException -> "connect_exception"
        is java.net.UnknownHostException -> "dns_unresolved"
        is java.net.SocketTimeoutException -> "timeout"
        else -> error.javaClass.simpleName.ifBlank { "unexpected_exception" }
    }
}

private const val DRIVE_APP_PROPERTY_UTF8_LIMIT_BYTES = 124

data class DriveDiagnosticSnapshot(
    val operation: String = "not_checked",
    val stage: String = "not_started",
    val success: Boolean? = null,
    val httpCode: Int? = null,
    val errorKind: String? = null,
    val atMs: Long = 0L,
    val consecutiveFailures: Int = 0,
    val tokenRefreshCount: Int = 0,
    val folderKnown: Boolean = false,
    val accountEmail: String? = null,
    val accountDisplayName: String? = null,
    val accountPermissionId: String? = null,
    val accountIdentityAtMs: Long = 0L,
    val accountIdentityErrorKind: String? = null
)

enum class DriveFileDownloadStatus {
    DOWNLOADED,
    NOT_MODIFIED,
    FAILED
}

data class DriveFileDownloadResult(
    val status: DriveFileDownloadStatus,
    val fileId: String? = null,
    val modifiedTime: String? = null,
    val sizeBytes: Long? = null,
    val md5Checksum: String? = null
) {
    val successful: Boolean
        get() = status != DriveFileDownloadStatus.FAILED

    companion object {
        fun downloaded(
            fileId: String,
            modifiedTime: String?,
            sizeBytes: Long?,
            md5Checksum: String? = null
        ): DriveFileDownloadResult =
            DriveFileDownloadResult(DriveFileDownloadStatus.DOWNLOADED, fileId, modifiedTime, sizeBytes, md5Checksum)

        fun notModified(
            fileId: String,
            modifiedTime: String?,
            sizeBytes: Long?,
            md5Checksum: String? = null
        ): DriveFileDownloadResult =
            DriveFileDownloadResult(DriveFileDownloadStatus.NOT_MODIFIED, fileId, modifiedTime, sizeBytes, md5Checksum)

        fun failed(): DriveFileDownloadResult =
            DriveFileDownloadResult(DriveFileDownloadStatus.FAILED)
    }
}

private data class DriveFileCandidate(
    val id: String,
    val modifiedTime: String?,
    val sizeBytes: Long?,
    val md5Checksum: String?,
    val appProperties: JSONObject?
)

class DriveUploader(context: android.content.Context? = null) {

    companion object {
        const val TAG = "Drive"
        const val FOLDER_NAME = "ClawHark"
        private const val CONNECT_TIMEOUT = 30_000
        private const val READ_TIMEOUT = 120_000
        private val driveNetworkMutex = Mutex()
        private const val AGENT_FACE_QUARANTINE_PREFS = "agent_face_drive_quarantine"
        private const val KEY_REJECTED_FINGERPRINT = "rejected_fingerprint"
        private const val KEY_REJECTED_FINGERPRINTS = "rejected_fingerprints"
        private const val KEY_REJECTED_REASON = "rejected_reason"
        private const val MAX_QUARANTINED_AGENT_FACE_CANDIDATES = 128
    }

    private val agentFaceQuarantinePrefs = context?.applicationContext
        ?.getSharedPreferences(AGENT_FACE_QUARANTINE_PREFS, android.content.Context.MODE_PRIVATE)

    private var folderId: String? = null
    private var driveAccountEmail: String? = null
    private var driveAccountDisplayName: String? = null
    private var driveAccountPermissionId: String? = null
    private var driveAccountIdentityAtMs: Long = 0L
    private var driveAccountIdentityErrorKind: String? = null
    private var tokenRefreshCount = 0
    private var consecutiveFailures = 0
    @Volatile private var lastDiagnostic = DriveDiagnosticSnapshot()
    @Volatile private var lastManifestEvidence: DriveManifestEvidenceRecord? = null
    @Volatile private var lastManifestEvidenceBatch: List<DriveManifestEvidenceRecord> = emptyList()
    private val dayFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val timestampFormat = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US)

    fun diagnosticSnapshot(): DriveDiagnosticSnapshot {
        return lastDiagnostic.copy(
            consecutiveFailures = consecutiveFailures,
            tokenRefreshCount = tokenRefreshCount,
            folderKnown = folderId != null,
            accountEmail = driveAccountEmail,
            accountDisplayName = driveAccountDisplayName,
            accountPermissionId = driveAccountPermissionId,
            accountIdentityAtMs = driveAccountIdentityAtMs,
            accountIdentityErrorKind = driveAccountIdentityErrorKind
        )
    }

    fun manifestEvidenceSnapshot(): DriveManifestEvidenceRecord? = lastManifestEvidence

    fun manifestEvidenceBatchSnapshot(): List<DriveManifestEvidenceRecord> = lastManifestEvidenceBatch

    fun clearConnectionCache() {
        AuthManager.invalidateAccessTokenIfInitialized()
        folderId = null
        clearDriveAccountIdentity()
        markDiagnostic("cache", "cleared", success = true)
        AppLog.i(TAG, "Drive connection cache cleared")
    }

    private suspend fun <T> withDriveNetworkSlot(
        operation: String,
        block: suspend () -> T
    ): T {
        if (driveNetworkMutex.isLocked) {
            AppLog.d(TAG, "Drive network slot waiting: $operation")
        }
        return driveNetworkMutex.withLock {
            block()
        }
    }

    suspend fun testConnection(): Boolean = withDriveNetworkSlot("test_connection") { withContext(Dispatchers.IO) {
        AppLog.i(TAG, "Testing Drive connection")
        markDiagnostic("test_connection", "started")
        clearConnectionCache()
        val token = getAccessToken()
        if (token == null) {
            markDiagnostic("test_connection", "token", success = false, errorKind = "no_access_token")
            AppLog.e(TAG, "Drive connection test failed: no token")
            return@withContext false
        }
        val folder = getOrCreateFolder(token, operation = "test_connection")
        val ok = folder != null
        if (ok) {
            markDiagnostic("test_connection", "folder", success = true)
            AppLog.i(TAG, "✅ Drive connection test OK: folder=$folder")
        } else {
            AppLog.e(TAG, "❌ Drive connection test failed: folder unavailable")
        }
        ok
    } }

    private suspend fun getAccessToken(): String? = withContext(Dispatchers.IO) {
        try {
            val token = AuthManager.getAccessToken()
            tokenRefreshCount = AuthManager.tokenRefreshCount()
            if (token != null) {
                maybeRefreshDriveAccountIdentity(token)
            }
            token
        } catch (e: IllegalStateException) {
            AppLog.e(TAG, "Drive auth unavailable; AuthManager.init(context) was not called", e)
            null
        }
    }

    private fun invalidateAccessTokenCache() {
        AuthManager.invalidateAccessTokenIfInitialized()
        tokenRefreshCount = AuthManager.tokenRefreshCount()
    }

    private fun maybeRefreshDriveAccountIdentity(token: String) {
        val now = System.currentTimeMillis()
        val retryInterval = if (driveAccountIdentityErrorKind == null && driveAccountIdentityAtMs > 0L) {
            DRIVE_ACCOUNT_IDENTITY_REFRESH_INTERVAL_MS
        } else {
            DRIVE_ACCOUNT_IDENTITY_RETRY_INTERVAL_MS
        }
        if (driveAccountIdentityAtMs > 0L && now - driveAccountIdentityAtMs < retryInterval) return

        try {
            val conn = (URL(driveAccountAboutUrl()).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT
                readTimeout = READ_TIMEOUT
                setRequestProperty("Authorization", "Bearer $token")
            }
            val code = conn.responseCode
            if (code == 200) {
                val user = JSONObject(conn.inputStream.bufferedReader().readText()).optJSONObject("user")
                conn.disconnect()
                driveAccountEmail = cleanDriveString(user?.optString("emailAddress"))
                driveAccountDisplayName = cleanDriveString(user?.optString("displayName"))
                driveAccountPermissionId = cleanDriveString(user?.optString("permissionId"))
                driveAccountIdentityAtMs = now
                driveAccountIdentityErrorKind = if (driveAccountEmail == null && driveAccountPermissionId == null) {
                    "identity_missing"
                } else {
                    null
                }
                recordDriveAccountIdentityEvidence(httpCode = code)
                AppLog.i(
                    TAG,
                    "Drive account identity resolved: ${driveAccountEmail ?: driveAccountPermissionId ?: "unknown"}"
                )
            } else {
                conn.errorStream?.close()
                conn.disconnect()
                driveAccountIdentityAtMs = now
                driveAccountIdentityErrorKind = "http_$code"
                recordDriveAccountIdentityEvidence(httpCode = code)
                if (code == 401) invalidateAccessTokenCache()
                AppLog.w(TAG, "Drive account identity lookup failed: HTTP $code")
            }
        } catch (e: Exception) {
            driveAccountIdentityAtMs = now
            driveAccountIdentityErrorKind = e.javaClass.simpleName.ifBlank { "unexpected_exception" }
            recordDriveAccountIdentityEvidence()
            AppLog.w(TAG, "Drive account identity lookup failed: ${driveAccountIdentityErrorKind}")
        }
    }

    private fun clearDriveAccountIdentity() {
        driveAccountEmail = null
        driveAccountDisplayName = null
        driveAccountPermissionId = null
        driveAccountIdentityAtMs = 0L
        driveAccountIdentityErrorKind = null
    }

    private suspend fun getOrCreateFolder(
        token: String,
        operation: String = "folder_lookup"
    ): String? = getOrCreateFolder(
        token = token,
        name = FOLDER_NAME,
        parentId = null,
        operation = operation,
        folderRole = "root"
    )

    private suspend fun getOrCreateFolder(
        token: String,
        name: String,
        parentId: String? = null,
        operation: String = "folder_lookup",
        folderRole: String = name
    ): String? = withContext(Dispatchers.IO) {
        if (parentId == null) {
            folderId?.let {
                AppLog.d(TAG, "Using cached folder ID: $it")
                markDiagnostic(
                    operation,
                    driveFolderDiagnosticStage(folderRole, "cache"),
                    success = true
                )
                return@withContext it
            }
        }

        AppLog.d(TAG, "Looking up Drive folder '$name'${parentId?.let { " under $it" } ?: ""}")
        var diagnosticStage = driveFolderDiagnosticStage(folderRole, "search")
        try {
            val searchUrl = driveFolderSearchUrl(name, parentId)
            val conn = URL(searchUrl).openConnection() as HttpURLConnection
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.connectTimeout = CONNECT_TIMEOUT
            conn.readTimeout = READ_TIMEOUT

            val code = conn.responseCode
            if (code == 200) {
                val resp = conn.inputStream.bufferedReader().readText()
                val files = JSONObject(resp).getJSONArray("files")
                if (files.length() > 0) {
                    val found = files.getJSONObject(0)
                    val foundId = found.getString("id")
                    if (parentId == null) folderId = foundId
                    if (files.length() > 1) {
                        AppLog.w(
                            TAG,
                            "Found ${files.length()} Drive folders named '$name'; using newest " +
                                "modifiedTime=${found.optString("modifiedTime", "unknown")} id=$foundId"
                        )
                    } else {
                        AppLog.i(TAG, "Found existing folder '$name': $foundId")
                    }
                    conn.disconnect()
                    markDiagnostic(operation, diagnosticStage, success = true, httpCode = code)
                    return@withContext foundId
                }
                markDiagnostic(
                    operation,
                    diagnosticStage,
                    success = false,
                    httpCode = code,
                    errorKind = driveFolderNotFoundErrorKind(folderRole)
                )
                AppLog.d(TAG, "Folder not found — creating")
            } else {
                val error = conn.errorStream?.bufferedReader()?.readText() ?: "no body"
                markDiagnostic(
                    operation,
                    diagnosticStage,
                    success = false,
                    httpCode = code,
                    errorKind = driveHttpErrorKind(code)
                )
                AppLog.e(TAG, "Folder search failed HTTP $code: $error")
                if (code == 401) {
                    AppLog.e(TAG, "Token expired during folder search — invalidating access token")
                    invalidateAccessTokenCache()
                }
            }
            conn.disconnect()

            // Create folder
            diagnosticStage = driveFolderDiagnosticStage(folderRole, "create")
            val createConn = URL("https://www.googleapis.com/drive/v3/files").openConnection() as HttpURLConnection
            createConn.setRequestProperty("Authorization", "Bearer $token")
            createConn.setRequestProperty("Content-Type", "application/json")
            createConn.requestMethod = "POST"
            createConn.doOutput = true
            createConn.connectTimeout = CONNECT_TIMEOUT
            createConn.readTimeout = READ_TIMEOUT

            val body = JSONObject().apply {
                put("name", name)
                put("mimeType", "application/vnd.google-apps.folder")
                if (parentId != null) put("parents", JSONArray().put(parentId))
            }
            OutputStreamWriter(createConn.outputStream).use { it.write(body.toString()) }

            val createCode = createConn.responseCode
            if (createCode in 200..299) {
                val resp = createConn.inputStream.bufferedReader().readText()
                val createdId = JSONObject(resp).getString("id")
                if (parentId == null) folderId = createdId
                AppLog.i(TAG, "✅ Created folder '$name': $createdId")
                createConn.disconnect()
                markDiagnostic(operation, diagnosticStage, success = true, httpCode = createCode)
                return@withContext createdId
            } else {
                val error = createConn.errorStream?.bufferedReader()?.readText() ?: "no body"
                markDiagnostic(
                    operation,
                    diagnosticStage,
                    success = false,
                    httpCode = createCode,
                    errorKind = driveHttpErrorKind(createCode)
                )
                AppLog.e(TAG, "❌ Create folder failed HTTP $createCode: $error")
                if (createCode == 401) {
                    invalidateAccessTokenCache()
                }
            }
            createConn.disconnect()
            if (parentId == null) folderId else null
        } catch (e: Exception) {
            markDiagnostic(
                operation,
                diagnosticStage,
                success = false,
                errorKind = driveExceptionErrorKind(e)
            )
            AppLog.e(TAG, "❌ Folder operation error", e)
            null
        }
    }

    private suspend fun uploadFileToFolder(
        file: File,
        token: String,
        folder: String,
        operation: String = "file_upload",
        manifestKind: DriveManifestKind,
        remotePath: String
    ): DriveManifestUploadEvidence = withContext(Dispatchers.IO) {
        val manifestEntry = driveManifestEntry(manifestKind, file, remotePath)
        findExistingVerifiedUpload(token, folder, manifestEntry, operation)?.let { existing ->
            recordManifestEvidence(existing)
            markDiagnostic(operation, "deduplicate", success = true)
            AppLog.i(
                TAG,
                "Drive upload deduplicated by verified path/content hash: ${file.name} → " +
                    "${existing.remote?.driveFileId}"
            )
            return@withContext existing
        }
        val fileSize = file.length()
        val boundary = "----ClawHark${System.currentTimeMillis()}"
        val responseFields = URLEncoder.encode("id,name,size,md5Checksum,modifiedTime,appProperties", "UTF-8")
        val url = "https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=$responseFields"
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.setRequestProperty("Authorization", "Bearer $token")
        conn.setRequestProperty("Content-Type", "multipart/related; boundary=$boundary")
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.connectTimeout = CONNECT_TIMEOUT
        conn.readTimeout = READ_TIMEOUT
        conn.setChunkedStreamingMode(0)

        val metadata = JSONObject().apply {
            put("name", file.name)
            put("parents", JSONArray().put(folder))
            put(
                "appProperties",
                JSONObject().apply {
                    putDriveAppPropertyIfWithinLimit("clawhark_kind", manifestEntry.kind.name)
                    putDriveAppPropertyIfWithinLimit(
                        "clawhark_remote_path_sha256",
                        driveManifestSha256(manifestEntry.remotePath.toByteArray(Charsets.UTF_8))
                    )
                    putDriveAppPropertyIfWithinLimit("clawhark_sha256", manifestEntry.sha256)
                    putDriveAppPropertyIfWithinLimit("agent_executor_role", "executor")
                }
            )
        }

        AppLog.d(TAG, "Starting multipart upload to Drive...")
        val uploadStart = System.currentTimeMillis()

        DriveUploadDeadline(conn).use { deadline ->
        conn.outputStream.use { out ->
            val writer = out.bufferedWriter()
            writer.write("--$boundary\r\n")
            writer.write("Content-Type: application/json; charset=UTF-8\r\n\r\n")
            writer.write(metadata.toString())
            writer.write("\r\n--$boundary\r\n")
            val mimeType = driveUploadMimeType(file.name)
            writer.write("Content-Type: $mimeType\r\n\r\n")
            writer.flush()

            var uploaded = 0L
            FileInputStream(file).use { fis ->
                val buf = ByteArray(8192)
                var n: Int
                while (fis.read(buf).also { n = it } != -1) {
                    out.write(buf, 0, n)
                    uploaded += n
                    deadline.markProgress()
                }
            }
            AppLog.d(TAG, "Sent ${uploaded/1024}KB of file data")

            writer.write("\r\n--$boundary--\r\n")
            writer.flush()
        }
        deadline.throwIfTimedOut()

        val code = conn.responseCode
        deadline.throwIfTimedOut()
        val elapsed = System.currentTimeMillis() - uploadStart
        val speedKBps = if (elapsed > 0) (fileSize / 1024.0) / (elapsed / 1000.0) else 0.0

        return@withContext if (code in 200..299) {
            val resp = conn.inputStream.bufferedReader().readText()
            val responseJson = try { JSONObject(resp) } catch (_: Exception) { JSONObject() }
            val driveFileId = cleanDriveString(responseJson.optString("id")) ?: "?"
            val appProperties = responseJson.optJSONObject("appProperties")
            val remote = DriveRemoteEntry(
                driveFileId = driveFileId,
                remotePath = cleanDriveString(appProperties?.optString("clawhark_remote_path")) ?: manifestEntry.remotePath,
                sizeBytes = responseJson.optString("size", "").toLongOrNull() ?: -1L,
                sha256 = cleanDriveString(appProperties?.optString("clawhark_sha256")),
                modifiedTime = cleanDriveString(responseJson.optString("modifiedTime"))
            )
            val decision = DriveSyncManifestPolicy.decide(manifestEntry, remote)
            val evidence = DriveManifestUploadEvidence(
                operation = operation,
                status = if (decision.action == DriveManifestAction.SkipVerified) {
                    DriveManifestUploadStatus.UploadedVerified
                } else {
                    DriveManifestUploadStatus.UploadedUnverified
                },
                local = manifestEntry,
                remote = remote,
                decision = decision,
                httpCode = code
            )
            conn.disconnect()
            consecutiveFailures = 0
            recordManifestEvidence(evidence)
            markDiagnostic(operation, "upload", success = true, httpCode = code)
            AppLog.i(
                TAG,
                "═══ UPLOAD SUCCESS ═══ ${file.name} → Drive ID $driveFileId | " +
                    "${elapsed}ms | ${String.format("%.0f", speedKBps)} KB/s | " +
                    "manifest=${evidence.status.name.lowercase(Locale.US)}"
            )
            evidence
        } else {
            val error = conn.errorStream?.bufferedReader()?.readText() ?: "no body"
            conn.disconnect()
            consecutiveFailures++
            markDiagnostic(operation, "upload", success = false, httpCode = code, errorKind = "http_$code")
            val evidence = manifestFailureEvidence(
                operation = operation,
                local = manifestEntry,
                errorKind = "http_$code",
                httpCode = code
            )
            AppLog.e(TAG, "═══ UPLOAD FAILED ═══ HTTP $code after ${elapsed}ms: $error")
            if (code == 401) {
                AppLog.e(TAG, "Token expired during upload — invalidating access token")
                invalidateAccessTokenCache()
            }
            if (code == 403) {
                AppLog.e(TAG, "Drive quota or permission issue — check Drive storage")
            }
            evidence
        }
        }
    }

    private fun findExistingVerifiedUpload(
        token: String,
        folder: String,
        manifestEntry: DriveManifestEntry,
        operation: String
    ): DriveManifestUploadEvidence? {
        val pathSha = driveManifestSha256(manifestEntry.remotePath.toByteArray(Charsets.UTF_8))
        val parentClause = if (manifestEntry.kind == DriveManifestKind.InvestigationLog) {
            ""
        } else {
            "'${driveQueryLiteral(folder)}' in parents and "
        }
        val pathClause = if (manifestEntry.kind == DriveManifestKind.InvestigationLog) {
            ""
        } else {
            " and appProperties has { key='clawhark_remote_path_sha256' and value='${driveQueryLiteral(pathSha)}' }"
        }
        val query = parentClause + "trashed=false and " +
            "appProperties has { key='clawhark_sha256' and value='${driveQueryLiteral(manifestEntry.sha256)}' }" +
            pathClause
        val fields = "files(id,size,modifiedTime,appProperties)"
        val url = "https://www.googleapis.com/drive/v3/files?q=${URLEncoder.encode(query, "UTF-8")}" +
            "&fields=${URLEncoder.encode(fields, "UTF-8")}&pageSize=1"
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.setRequestProperty("Authorization", "Bearer $token")
        conn.connectTimeout = CONNECT_TIMEOUT
        conn.readTimeout = READ_TIMEOUT
        val code = conn.responseCode
        if (code != 200) {
            val error = conn.errorStream?.bufferedReader()?.readText() ?: "no body"
            conn.disconnect()
            throw IOException("Drive deduplication search failed HTTP $code: $error")
        }
        val response = JSONObject(conn.inputStream.bufferedReader().readText())
        conn.disconnect()
        val files = response.optJSONArray("files") ?: return null
        if (files.length() == 0) return null
        val json = files.getJSONObject(0)
        val appProperties = json.optJSONObject("appProperties")
        val remote = DriveRemoteEntry(
            driveFileId = cleanDriveString(json.optString("id")) ?: return null,
            remotePath = manifestEntry.remotePath,
            sizeBytes = json.optString("size", "").toLongOrNull() ?: -1L,
            sha256 = cleanDriveString(appProperties?.optString("clawhark_sha256")),
            modifiedTime = cleanDriveString(json.optString("modifiedTime"))
        )
        val decision = DriveSyncManifestPolicy.decide(manifestEntry, remote)
        if (decision.action != DriveManifestAction.SkipVerified) return null
        return DriveManifestUploadEvidence(
            operation = operation,
            status = DriveManifestUploadStatus.UploadedVerified,
            local = manifestEntry,
            remote = remote,
            decision = decision,
            httpCode = code
        )
    }

    private fun startManifestEvidenceBatch() {
        lastManifestEvidenceBatch = emptyList()
    }

    private fun recordManifestEvidence(evidence: DriveManifestEvidenceRecord) {
        lastManifestEvidence = evidence
        lastManifestEvidenceBatch = lastManifestEvidenceBatch + evidence
    }

    private fun recordDriveAccountIdentityEvidence(httpCode: Int? = null): DriveManifestAccountEvidence {
        val evidence = DriveManifestAccountEvidence(
            accountEmail = driveAccountEmail,
            accountDisplayName = driveAccountDisplayName,
            accountPermissionId = driveAccountPermissionId,
            errorKind = driveAccountIdentityErrorKind,
            httpCode = httpCode,
            atMs = driveAccountIdentityAtMs.takeIf { it > 0L } ?: System.currentTimeMillis()
        )
        recordManifestEvidence(evidence)
        return evidence
    }

    private fun manifestFailureEvidence(
        operation: String,
        kind: DriveManifestKind,
        file: File,
        remotePath: String,
        errorKind: String,
        httpCode: Int? = null
    ): DriveManifestUploadEvidence {
        val local = runCatching { driveManifestEntry(kind, file, remotePath) }
            .getOrElse {
                DriveManifestEntry(
                    kind = kind,
                    localPath = file.absolutePath,
                    remotePath = remotePath,
                    sizeBytes = file.length(),
                    sha256 = "unavailable",
                    modifiedAtMs = file.lastModified()
                )
            }
        return manifestFailureEvidence(operation, local, errorKind, httpCode)
    }

    private fun manifestFailureEvidence(
        operation: String,
        local: DriveManifestEntry,
        errorKind: String,
        httpCode: Int? = null
    ): DriveManifestUploadEvidence {
        val evidence = DriveManifestUploadEvidence(
            operation = operation,
            status = DriveManifestUploadStatus.Failed,
            local = local,
            decision = DriveManifestDecision(
                action = DriveManifestAction.Upload,
                deleteLocalAfterVerified = false,
                reason = errorKind
            ),
            httpCode = httpCode,
            errorKind = errorKind
        )
        recordManifestEvidence(evidence)
        return evidence
    }

    private fun manifestDownloadFailureEvidence(
        operation: String,
        kind: DriveManifestKind,
        localPath: String,
        remotePath: String,
        errorKind: String,
        httpCode: Int? = null,
        driveFileId: String? = null,
        remoteSizeBytes: Long? = null,
        remoteMd5: String? = null,
        remoteModifiedTime: String? = null
    ): DriveManifestDownloadEvidence {
        val evidence = DriveManifestDownloadEvidence(
            operation = operation,
            status = DriveManifestDownloadStatus.Failed,
            kind = kind,
            localPath = localPath,
            remotePath = remotePath,
            reason = errorKind,
            driveFileId = driveFileId,
            remoteSizeBytes = remoteSizeBytes,
            remoteMd5 = remoteMd5,
            remoteModifiedTime = remoteModifiedTime,
            httpCode = httpCode,
            errorKind = errorKind
        )
        recordManifestEvidence(evidence)
        return evidence
    }

    private fun recordDownloadedBytesEvidence(
        operation: String,
        kind: DriveManifestKind,
        localPath: String,
        remotePath: String,
        bytes: ByteArray,
        driveFileId: String,
        remoteSizeBytes: Long?,
        remoteMd5: String?,
        remoteModifiedTime: String?,
        httpCode: Int
    ): DriveManifestDownloadEvidence {
        val localSizeBytes = bytes.size.toLong()
        val localMd5 = driveManifestMd5(bytes)
        val localSha256 = driveManifestSha256(bytes)
        val localModifiedAtMs = System.currentTimeMillis()
        val verification = downloadVerificationReason(
            localSizeBytes = localSizeBytes,
            localMd5 = localMd5,
            remoteSizeBytes = remoteSizeBytes,
            remoteMd5 = remoteMd5
        )
        val agentFacePayload = if (kind == DriveManifestKind.AgentFaceJson && verification.verified) {
            agentFacePayloadForManifestEvidence(
                bytes = bytes,
                driveSyncedAtMs = localModifiedAtMs,
                drivePayloadSha256 = localSha256,
                drivePayloadBytes = localSizeBytes
            )
        } else {
            null
        }
        val evidence = DriveManifestDownloadEvidence(
            operation = operation,
            status = if (verification.verified) {
                DriveManifestDownloadStatus.DownloadedVerified
            } else {
                DriveManifestDownloadStatus.DownloadedUnverified
            },
            kind = kind,
            localPath = localPath,
            remotePath = remotePath,
            reason = verification.reason,
            driveFileId = driveFileId,
            localSizeBytes = localSizeBytes,
            localSha256 = localSha256,
            localMd5 = localMd5,
            localModifiedAtMs = localModifiedAtMs,
            remoteSizeBytes = remoteSizeBytes,
            remoteMd5 = remoteMd5,
            remoteModifiedTime = remoteModifiedTime,
            httpCode = httpCode,
            agentFacePayload = agentFacePayload
        )
        recordManifestEvidence(evidence)
        return evidence
    }

    private fun agentFacePayloadForManifestEvidence(
        bytes: ByteArray,
        driveSyncedAtMs: Long,
        drivePayloadSha256: String,
        drivePayloadBytes: Long
    ): AgentFacePayload? {
        return runCatching {
            val payload = AgentFacePayload.fromJson(bytes.toString(Charsets.UTF_8))
            payload.copy(
                driveBacked = true,
                driveSyncedAtMs = driveSyncedAtMs,
                drivePayloadSha256 = drivePayloadSha256,
                drivePayloadBytes = drivePayloadBytes,
                updatedAtMs = payload.updatedAtMs ?: driveSyncedAtMs,
                updatedAtSource = payload.updatedAtSource
                    ?: AgentFacePayload.UPDATED_AT_SOURCE_DRIVE_SYNC_MARKER
            )
        }.getOrNull()
    }

    private fun recordDownloadedFileEvidence(
        operation: String,
        kind: DriveManifestKind,
        localFile: File,
        remotePath: String,
        driveFileId: String,
        remoteSizeBytes: Long?,
        remoteMd5: String?,
        remoteModifiedTime: String?,
        httpCode: Int,
        notModified: Boolean
    ): DriveManifestDownloadEvidence {
        val localExists = localFile.exists() && localFile.length() > 0L
        val localSizeBytes = localFile.takeIf { localExists }?.length()
        val localMd5 = localFile
            .takeIf { localExists }
            ?.let { runCatching { driveManifestMd5(it) }.getOrNull() }
        val verification = if (localSizeBytes != null && localMd5 != null) {
            downloadVerificationReason(
                localSizeBytes = localSizeBytes,
                localMd5 = localMd5,
                remoteSizeBytes = remoteSizeBytes,
                remoteMd5 = remoteMd5
            )
        } else {
            DriveDownloadVerification(verified = false, reason = "local_file_missing")
        }
        val evidence = DriveManifestDownloadEvidence(
            operation = operation,
            status = when {
                notModified && verification.verified -> DriveManifestDownloadStatus.NotModifiedVerified
                notModified -> DriveManifestDownloadStatus.NotModifiedUnverified
                verification.verified -> DriveManifestDownloadStatus.DownloadedVerified
                else -> DriveManifestDownloadStatus.DownloadedUnverified
            },
            kind = kind,
            localPath = localFile.absolutePath,
            remotePath = remotePath,
            reason = verification.reason,
            driveFileId = driveFileId,
            localSizeBytes = localSizeBytes,
            localSha256 = localFile
                .takeIf { localExists }
                ?.let { runCatching { driveManifestSha256(it) }.getOrNull() },
            localMd5 = localMd5,
            localModifiedAtMs = localFile.takeIf { localExists }?.lastModified(),
            remoteSizeBytes = remoteSizeBytes,
            remoteMd5 = remoteMd5,
            remoteModifiedTime = remoteModifiedTime,
            httpCode = httpCode
        )
        recordManifestEvidence(evidence)
        return evidence
    }

    private fun downloadVerificationReason(
        localSizeBytes: Long,
        localMd5: String,
        remoteSizeBytes: Long?,
        remoteMd5: String?
    ): DriveDownloadVerification {
        if (remoteSizeBytes == null || remoteSizeBytes < 0L) {
            return DriveDownloadVerification(verified = false, reason = "remote_size_missing")
        }
        if (remoteSizeBytes != localSizeBytes) {
            return DriveDownloadVerification(verified = false, reason = "remote_size_mismatch")
        }
        if (remoteMd5.isNullOrBlank()) {
            return DriveDownloadVerification(verified = false, reason = "remote_md5_missing")
        }
        if (!remoteMd5.equals(localMd5, ignoreCase = true)) {
            return DriveDownloadVerification(verified = false, reason = "remote_md5_mismatch")
        }
        return DriveDownloadVerification(verified = true, reason = "remote_md5_and_size_verified")
    }

    private data class DriveDownloadVerification(
        val verified: Boolean,
        val reason: String
    )

    suspend fun publishAgentFaceControlFile(
        file: File,
        driveFileName: String,
        kind: DriveManifestKind
    ): Boolean = withDriveNetworkSlot("agent_face_control_publish") { withContext(Dispatchers.IO) {
        val operation = when (kind) {
            DriveManifestKind.AgentFaceJson -> "agent_face_json_publish"
            DriveManifestKind.AgentFaceBackground -> "agent_face_background_publish"
            else -> "agent_face_control_publish"
        }
        val remotePath = "$FOLDER_NAME/$driveFileName"
        startManifestEvidenceBatch()
        markDiagnostic(operation, "started")

        if (kind != DriveManifestKind.AgentFaceJson && kind != DriveManifestKind.AgentFaceBackground) {
            markDiagnostic(operation, "prepare", success = false, errorKind = "unsupported_kind")
            manifestFailureEvidence(operation, kind, file, remotePath, "unsupported_kind")
            return@withContext false
        }
        if (!driveRootFileNameIsSafe(driveFileName)) {
            markDiagnostic(operation, "prepare", success = false, errorKind = "unsafe_drive_file_name")
            manifestFailureEvidence(operation, kind, file, remotePath, "unsafe_drive_file_name")
            return@withContext false
        }
        if (!file.exists() || !file.isFile || file.length() <= 0L) {
            markDiagnostic(operation, "prepare", success = false, errorKind = "local_file_missing")
            manifestFailureEvidence(operation, kind, file, remotePath, "local_file_missing")
            return@withContext false
        }

        val token = getAccessToken()
        if (token == null) {
            consecutiveFailures++
            markDiagnostic(operation, "token", success = false, errorKind = "no_access_token")
            manifestFailureEvidence(operation, kind, file, remotePath, "no_access_token")
            return@withContext false
        }

        val folder = getOrCreateFolder(token, operation = operation)
        if (folder == null) {
            consecutiveFailures++
            markDiagnostic(operation, "folder", success = false, errorKind = "root_folder_unavailable")
            manifestFailureEvidence(operation, kind, file, remotePath, "root_folder_unavailable")
            return@withContext false
        }

        try {
            val candidates = searchRootControlFiles(token, folder, driveFileName, operation) ?: return@withContext false
            val target = candidates.firstOrNull()
            val evidence = uploadOrReplaceRootControlFile(
                file = file,
                token = token,
                folder = folder,
                operation = operation,
                manifestKind = kind,
                remotePath = remotePath,
                driveFileName = driveFileName,
                existingFileId = target?.id
            )
            evidence.verified
        } catch (e: Exception) {
            consecutiveFailures++
            markDiagnostic(operation, "upload", success = false, errorKind = driveExceptionErrorKind(e))
            manifestFailureEvidence(operation, kind, file, remotePath, driveExceptionErrorKind(e))
            AppLog.e(TAG, "Agent Face control publish failed: $driveFileName", e)
            false
        }
    } }

    private fun searchRootControlFiles(
        token: String,
        folder: String,
        driveFileName: String,
        operation: String
    ): List<DriveFileCandidate>? {
        val searchUrl = driveRootFileSearchUrl(folder, driveFileName)
        val searchConn = URL(searchUrl).openConnection() as HttpURLConnection
        searchConn.setRequestProperty("Authorization", "Bearer $token")
        searchConn.connectTimeout = CONNECT_TIMEOUT
        searchConn.readTimeout = READ_TIMEOUT
        val searchCode = searchConn.responseCode
        if (searchCode != 200) {
            val error = searchConn.errorStream?.bufferedReader()?.readText() ?: "no body"
            searchConn.disconnect()
            markDiagnostic(operation, "search", success = false, httpCode = searchCode, errorKind = "http_$searchCode")
            AppLog.e(TAG, "Agent Face control file search failed HTTP $searchCode: $error")
            if (searchCode == 401) invalidateAccessTokenCache()
            return null
        }
        val searchResp = searchConn.inputStream.bufferedReader().readText()
        searchConn.disconnect()
        markDiagnostic(operation, "search", success = true, httpCode = searchCode)
        val files = JSONObject(searchResp).getJSONArray("files")
        return buildList {
            for (index in 0 until files.length()) {
                val json = files.getJSONObject(index)
                val id = cleanDriveString(json.optString("id")) ?: continue
                add(
                    DriveFileCandidate(
                        id = id,
                        modifiedTime = cleanDriveString(json.optString("modifiedTime")),
                        sizeBytes = json.optString("size", "").toLongOrNull(),
                        md5Checksum = cleanDriveString(json.optString("md5Checksum")),
                        appProperties = json.optJSONObject("appProperties")
                    )
                )
            }
        }
    }

    private fun uploadOrReplaceRootControlFile(
        file: File,
        token: String,
        folder: String,
        operation: String,
        manifestKind: DriveManifestKind,
        remotePath: String,
        driveFileName: String,
        existingFileId: String?
    ): DriveManifestUploadEvidence {
        val manifestEntry = driveManifestEntry(manifestKind, file, remotePath)
        val boundary = "----ClawHark${System.currentTimeMillis()}"
        val responseFields = URLEncoder.encode("id,name,size,md5Checksum,modifiedTime,appProperties", "UTF-8")
        val url = if (existingFileId == null) {
            "https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=$responseFields"
        } else {
            "https://www.googleapis.com/upload/drive/v3/files/$existingFileId?uploadType=multipart&fields=$responseFields"
        }
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.setRequestProperty("Authorization", "Bearer $token")
        conn.setRequestProperty("Content-Type", "multipart/related; boundary=$boundary")
        conn.requestMethod = if (existingFileId == null) "POST" else "PATCH"
        conn.doOutput = true
        conn.connectTimeout = CONNECT_TIMEOUT
        conn.readTimeout = READ_TIMEOUT
        conn.setChunkedStreamingMode(0)

        val metadata = JSONObject().apply {
            put("name", driveFileName)
            if (existingFileId == null) put("parents", JSONArray().put(folder))
            put(
                "appProperties",
                JSONObject().apply {
                    putDriveAppPropertyIfWithinLimit("clawhark_kind", manifestEntry.kind.name)
                    putDriveAppPropertyIfWithinLimit("clawhark_remote_path", manifestEntry.remotePath)
                    putDriveAppPropertyIfWithinLimit(
                        "clawhark_remote_path_sha256",
                        driveManifestSha256(manifestEntry.remotePath.toByteArray(Charsets.UTF_8))
                    )
                    putDriveAppPropertyIfWithinLimit("clawhark_sha256", manifestEntry.sha256)
                    putDriveAppPropertyIfWithinLimit("agent_decision_authority", "Agent")
                    putDriveAppPropertyIfWithinLimit("agent_executor_role", "executor")
                }
            )
        }

        DriveUploadDeadline(conn).use { deadline ->
            conn.outputStream.use { out ->
                val writer = out.bufferedWriter()
                writer.write("--$boundary\r\n")
                writer.write("Content-Type: application/json; charset=UTF-8\r\n\r\n")
                writer.write(metadata.toString())
                writer.write("\r\n--$boundary\r\n")
                writer.write("Content-Type: ${driveUploadMimeType(driveFileName)}\r\n\r\n")
                writer.flush()

                FileInputStream(file).use { input ->
                    val buffer = ByteArray(8192)
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        out.write(buffer, 0, read)
                        deadline.markProgress()
                    }
                }
                writer.write("\r\n--$boundary--\r\n")
                writer.flush()
            }
            deadline.throwIfTimedOut()

            val code = conn.responseCode
            deadline.throwIfTimedOut()
            return if (code in 200..299) {
                val resp = conn.inputStream.bufferedReader().readText()
                val responseJson = try { JSONObject(resp) } catch (_: Exception) { JSONObject() }
                conn.disconnect()
                val appProperties = responseJson.optJSONObject("appProperties")
                val driveFileId = cleanDriveString(responseJson.optString("id")) ?: existingFileId ?: "?"
                val remote = DriveRemoteEntry(
                    driveFileId = driveFileId,
                    remotePath = cleanDriveString(appProperties?.optString("clawhark_remote_path"))
                        ?: manifestEntry.remotePath,
                    sizeBytes = responseJson.optString("size", "").toLongOrNull() ?: -1L,
                    sha256 = cleanDriveString(appProperties?.optString("clawhark_sha256")),
                    modifiedTime = cleanDriveString(responseJson.optString("modifiedTime"))
                )
                val decision = DriveSyncManifestPolicy.decide(manifestEntry, remote)
                val evidence = DriveManifestUploadEvidence(
                    operation = operation,
                    status = if (decision.action == DriveManifestAction.SkipVerified) {
                        DriveManifestUploadStatus.UploadedVerified
                    } else {
                        DriveManifestUploadStatus.UploadedUnverified
                    },
                    local = manifestEntry,
                    remote = remote,
                    decision = decision,
                    httpCode = code
                )
                consecutiveFailures = 0
                recordManifestEvidence(evidence)
                markDiagnostic(operation, "upload", success = true, httpCode = code)
                AppLog.i(TAG, "Agent Face control file published: $remotePath (${evidence.status})")
                evidence
            } else {
                val error = conn.errorStream?.bufferedReader()?.readText() ?: "no body"
                conn.disconnect()
                if (existingFileId != null && (code == 403 || code == 404)) {
                    AppLog.w(
                        TAG,
                        "Agent Face control file update HTTP $code; creating a fresh Drive root copy instead"
                    )
                    return uploadOrReplaceRootControlFile(
                        file = file,
                        token = token,
                        folder = folder,
                        operation = operation,
                        manifestKind = manifestKind,
                        remotePath = remotePath,
                        driveFileName = driveFileName,
                        existingFileId = null
                    )
                }
                consecutiveFailures++
                markDiagnostic(
                    operation,
                    "upload",
                    success = false,
                    httpCode = code,
                    errorKind = "http_$code"
                )
                val evidence = manifestFailureEvidence(operation, manifestEntry, "http_$code", code)
                AppLog.e(TAG, "Agent Face control file publish failed HTTP $code: $error")
                if (code == 401) invalidateAccessTokenCache()
                evidence
            }
        }
    }

    suspend fun uploadFile(file: File): Boolean = withDriveNetworkSlot("recording_upload") { withContext(Dispatchers.IO) {
        startManifestEvidenceBatch()
        val fileSize = file.length()
        val remotePath = "$FOLDER_NAME/${file.name}"
        AppLog.i(TAG, "═══ UPLOAD START: ${file.name} (${fileSize/1024}KB) ═══")
        markDiagnostic("recording_upload", "started")

        val token = getAccessToken()
        if (token == null) {
            consecutiveFailures++
            markDiagnostic("recording_upload", "token", success = false, errorKind = "no_access_token")
            manifestFailureEvidence("recording_upload", DriveManifestKind.AudioChunk, file, remotePath, "no_access_token")
            AppLog.e(TAG, "Upload aborted: no access token (consecutive failures: $consecutiveFailures)")
            return@withContext false
        }

        val folder = getOrCreateFolder(token, operation = "recording_upload")
        if (folder == null) {
            consecutiveFailures++
            manifestFailureEvidence("recording_upload", DriveManifestKind.AudioChunk, file, remotePath, "root_folder_unavailable")
            AppLog.e(TAG, "Upload aborted: no folder ID (consecutive failures: $consecutiveFailures)")
            return@withContext false
        }

        try {
            uploadFileToFolder(
                file = file,
                token = token,
                folder = folder,
                operation = "recording_upload",
                manifestKind = DriveManifestKind.AudioChunk,
                remotePath = remotePath
            ).verified
        } catch (e: java.net.ConnectException) {
            consecutiveFailures++
            markDiagnostic("recording_upload", "upload", success = false, errorKind = "connect_exception")
            manifestFailureEvidence("recording_upload", DriveManifestKind.AudioChunk, file, remotePath, "connect_exception")
            AppLog.e(TAG, "═══ UPLOAD FAILED ═══ Connection error (no WiFi?). Consecutive failures: $consecutiveFailures", e)
            false
        } catch (e: java.net.SocketTimeoutException) {
            consecutiveFailures++
            markDiagnostic("recording_upload", "upload", success = false, errorKind = "timeout")
            manifestFailureEvidence("recording_upload", DriveManifestKind.AudioChunk, file, remotePath, "timeout")
            AppLog.e(TAG, "═══ UPLOAD FAILED ═══ Timeout (slow connection). Consecutive failures: $consecutiveFailures", e)
            false
        } catch (e: Exception) {
            val errorKind = driveExceptionErrorKind(e)
            consecutiveFailures++
            markDiagnostic("recording_upload", "upload", success = false, errorKind = errorKind)
            manifestFailureEvidence("recording_upload", DriveManifestKind.AudioChunk, file, remotePath, errorKind)
            AppLog.e(TAG, "═══ UPLOAD FAILED ═══ Unexpected error. Consecutive failures: $consecutiveFailures", e)
            false
        }
    } }

    suspend fun uploadHealthFile(
        file: File,
        sampleTimeMs: Long = healthBatchSampleTimeMs(file.name, System.currentTimeMillis())
    ): Boolean = withDriveNetworkSlot("health_upload") { withContext(Dispatchers.IO) {
        startManifestEvidenceBatch()
        val targetPath = healthDriveRelativePath(file.name, sampleTimeMs)
        AppLog.i(TAG, "═══ HEALTH UPLOAD START: ${file.name} (${file.length()} bytes) -> $targetPath ═══")
        markDiagnostic("health_upload", "started")

        val token = getAccessToken()
        if (token == null) {
            consecutiveFailures++
            markDiagnostic("health_upload", "token", success = false, errorKind = "no_access_token")
            manifestFailureEvidence("health_upload", DriveManifestKind.HealthBatch, file, targetPath, "no_access_token")
            AppLog.e(TAG, "Health upload aborted: no access token")
            return@withContext false
        }

        val rootFolder = getOrCreateFolder(token, operation = "health_upload") ?: run {
            consecutiveFailures++
            manifestFailureEvidence("health_upload", DriveManifestKind.HealthBatch, file, targetPath, "root_folder_unavailable")
            return@withContext false
        }
        val dayFolder = getOrCreateFolder(
            token = token,
            name = dayFormat.format(Date(sampleTimeMs)),
            parentId = rootFolder,
            operation = "health_upload",
            folderRole = "day"
        )
            ?: run {
                consecutiveFailures++
                manifestFailureEvidence("health_upload", DriveManifestKind.HealthBatch, file, targetPath, "day_folder_unavailable")
                return@withContext false
            }
        val healthFolder = getOrCreateFolder(
            token = token,
            name = "health",
            parentId = dayFolder,
            operation = "health_upload",
            folderRole = "health"
        )
            ?: run {
                consecutiveFailures++
                manifestFailureEvidence("health_upload", DriveManifestKind.HealthBatch, file, targetPath, "health_folder_unavailable")
                return@withContext false
            }

        try {
            val uploaded = uploadFileToFolder(
                file = file,
                token = token,
                folder = healthFolder,
                operation = "health_upload",
                manifestKind = DriveManifestKind.HealthBatch,
                remotePath = targetPath
            ).verified
            if (uploaded) AppLog.i(TAG, "Health upload success: $targetPath")
            uploaded
        } catch (e: Exception) {
            val errorKind = driveExceptionErrorKind(e)
            consecutiveFailures++
            markDiagnostic("health_upload", "upload", success = false, errorKind = errorKind)
            manifestFailureEvidence("health_upload", DriveManifestKind.HealthBatch, file, targetPath, errorKind)
            AppLog.e(TAG, "Health upload failed unexpectedly: $targetPath", e)
            false
        }
    } }

    suspend fun downloadAgentFaceJson(
        fileName: String = "agent_face.json",
        maxBytes: Long = Long.MAX_VALUE
    ): String? =
        withDriveNetworkSlot("agent_face_download") { withContext(Dispatchers.IO) {
        startManifestEvidenceBatch()
        val operation = "agent_face_json_download"
        val localPath = "memory:$fileName"
        val remotePath = "$FOLDER_NAME/$fileName"
        AppLog.i(TAG, "Syncing agent face payload from Drive: $fileName")
        markDiagnostic("agent_face_download", "started")

        val token = getAccessToken()
        if (token == null) {
            consecutiveFailures++
            markDiagnostic("agent_face_download", "token", success = false, errorKind = "no_access_token")
            manifestDownloadFailureEvidence(
                operation = operation,
                kind = DriveManifestKind.AgentFaceJson,
                localPath = localPath,
                remotePath = remotePath,
                errorKind = "no_access_token"
            )
            AppLog.e(TAG, "Agent face sync aborted: no access token")
            return@withContext null
        }

        val folder = getOrCreateFolder(token, operation = "agent_face_download")
        if (folder == null) {
            consecutiveFailures++
            manifestDownloadFailureEvidence(
                operation = operation,
                kind = DriveManifestKind.AgentFaceJson,
                localPath = localPath,
                remotePath = remotePath,
                errorKind = "root_folder_unavailable"
            )
            AppLog.e(TAG, "Agent face sync aborted: no folder ID")
            return@withContext null
        }

        try {
            val candidates = searchRootControlFiles(token, folder, fileName, operation) ?: run {
                consecutiveFailures++
                manifestDownloadFailureEvidence(
                    operation = operation,
                    kind = DriveManifestKind.AgentFaceJson,
                    localPath = localPath,
                    remotePath = remotePath,
                    errorKind = "search_failed"
                )
                return@withContext null
            }
            if (candidates.isEmpty()) {
                markDiagnostic("agent_face_download", "search", success = false, errorKind = "file_not_found")
                manifestDownloadFailureEvidence(
                    operation = operation,
                    kind = DriveManifestKind.AgentFaceJson,
                    localPath = localPath,
                    remotePath = remotePath,
                    errorKind = "file_not_found"
                )
                AppLog.w(TAG, "Agent face payload not found in Drive folder '$FOLDER_NAME'")
                return@withContext null
            }

            var rejectedCandidates = 0
            var quarantinedCandidates = 0
            var budgetDeferredCandidates = 0
            val quarantinedFingerprints = linkedSetOf<String>().apply {
                agentFaceQuarantinePrefs
                    ?.getStringSet(KEY_REJECTED_FINGERPRINTS, emptySet())
                    ?.let(::addAll)
                agentFaceQuarantinePrefs
                    ?.getString(KEY_REJECTED_FINGERPRINT, null)
                    ?.let(::add)
            }
            for (candidate in candidates) {
                if (candidate.sizeBytes != null && candidate.sizeBytes > maxBytes) {
                    budgetDeferredCandidates++
                    continue
                }
                val fingerprint = candidate.quarantineFingerprint()
                if (fingerprint in quarantinedFingerprints) {
                    quarantinedCandidates++
                    continue
                }
                val body = downloadAgentFaceJsonCandidate(
                    token = token,
                    candidate = candidate,
                    operation = operation,
                    localPath = localPath,
                    remotePath = remotePath
                ) ?: continue
                val validationError = validateDownloadedAgentFacePayload(body)
                if (validationError == null) {
                    agentFaceQuarantinePrefs?.edit()?.clear()?.apply()
                    consecutiveFailures = 0
                    markDiagnostic("agent_face_download", "validate", success = true)
                    AppLog.i(TAG, "Agent face payload accepted from Drive candidate ${candidate.id}")
                    return@withContext body
                }
                rejectedCandidates++
                quarantinedFingerprints += fingerprint
                while (quarantinedFingerprints.size > MAX_QUARANTINED_AGENT_FACE_CANDIDATES) {
                    quarantinedFingerprints.remove(quarantinedFingerprints.first())
                }
                agentFaceQuarantinePrefs?.edit()
                    ?.putString(KEY_REJECTED_FINGERPRINT, fingerprint)
                    ?.putStringSet(KEY_REJECTED_FINGERPRINTS, quarantinedFingerprints.toSet())
                    ?.putString(KEY_REJECTED_REASON, validationError)
                    ?.apply()
                AppLog.recordEvidence(
                    "agent_face_payload_quarantined",
                    JSONObject()
                        .put("drive_file_id", candidate.id)
                        .put("modified_time", candidate.modifiedTime ?: JSONObject.NULL)
                        .put("md5", candidate.md5Checksum ?: JSONObject.NULL)
                        .put("reason", validationError)
                )
                markDiagnostic(
                    "agent_face_download",
                    "validate",
                    success = false,
                    errorKind = "invalid_agent_face_payload"
                )
                manifestDownloadFailureEvidence(
                    operation = operation,
                    kind = DriveManifestKind.AgentFaceJson,
                    localPath = localPath,
                    remotePath = remotePath,
                    errorKind = "invalid_agent_face_payload",
                    driveFileId = candidate.id,
                    remoteSizeBytes = candidate.sizeBytes,
                    remoteMd5 = candidate.md5Checksum,
                    remoteModifiedTime = candidate.modifiedTime
                )
                AppLog.w(
                    TAG,
                    "Skipping invalid Drive agent_face.json candidate ${candidate.id}: $validationError"
                )
            }

            if (quarantinedCandidates > 0 && rejectedCandidates == 0) {
                consecutiveFailures = 0
                markDiagnostic(
                    "agent_face_download",
                    "quarantine",
                    success = true,
                    errorKind = "agent_face_payload_quarantined_unchanged"
                )
                AppLog.d(
                    TAG,
                    "Agent face metadata unchanged for $quarantinedCandidates quarantined candidate(s); download skipped"
                )
                return@withContext null
            }
            if (budgetDeferredCandidates > 0 && rejectedCandidates == 0) {
                consecutiveFailures = 0
                markDiagnostic(
                    "agent_face_download",
                    "metered_budget",
                    success = true,
                    errorKind = "metered_byte_budget_deferred"
                )
                AppLog.i(TAG, "Agent Face payload retained until the metered byte window resets")
                return@withContext null
            }

            if (rejectedCandidates > 0) {
                consecutiveFailures++
                markDiagnostic(
                    "agent_face_download",
                    "validate",
                    success = false,
                    errorKind = "no_valid_agent_face_json"
                )
                manifestDownloadFailureEvidence(
                    operation = operation,
                    kind = DriveManifestKind.AgentFaceJson,
                    localPath = localPath,
                    remotePath = remotePath,
                    errorKind = "no_valid_agent_face_json"
                )
                AppLog.e(TAG, "Agent face sync found $rejectedCandidates invalid candidate(s) and no valid payload")
            }
            null
        } catch (e: Exception) {
            consecutiveFailures++
            markDiagnostic("agent_face_download", "download", success = false, errorKind = "unexpected_exception")
            manifestDownloadFailureEvidence(
                operation = operation,
                kind = DriveManifestKind.AgentFaceJson,
                localPath = localPath,
                remotePath = remotePath,
                errorKind = driveExceptionErrorKind(e)
            )
            AppLog.e(TAG, "Agent face sync failed", e)
            null
        }
    } }

    private fun DriveFileCandidate.quarantineFingerprint(): String = listOf(
        id,
        modifiedTime.orEmpty(),
        sizeBytes?.toString().orEmpty(),
        md5Checksum.orEmpty()
    ).joinToString("|")

    private fun downloadAgentFaceJsonCandidate(
        token: String,
        candidate: DriveFileCandidate,
        operation: String,
        localPath: String,
        remotePath: String
    ): String? {
        val downloadUrl = "https://www.googleapis.com/drive/v3/files/${candidate.id}?alt=media"
        val downloadConn = URL(downloadUrl).openConnection() as HttpURLConnection
        downloadConn.setRequestProperty("Authorization", "Bearer $token")
        downloadConn.connectTimeout = CONNECT_TIMEOUT
        downloadConn.readTimeout = READ_TIMEOUT

        val downloadCode = downloadConn.responseCode
        if (downloadCode in 200..299) {
            val bytes = downloadConn.inputStream.readBytes()
            downloadConn.disconnect()
            val evidence = recordDownloadedBytesEvidence(
                operation = operation,
                kind = DriveManifestKind.AgentFaceJson,
                localPath = localPath,
                remotePath = remotePath,
                bytes = bytes,
                driveFileId = candidate.id,
                remoteSizeBytes = candidate.sizeBytes,
                remoteMd5 = candidate.md5Checksum,
                remoteModifiedTime = candidate.modifiedTime,
                httpCode = downloadCode
            )
            if (evidence.reason == "remote_size_mismatch" || evidence.reason == "remote_md5_mismatch") {
                markDiagnostic("agent_face_download", "download", success = false, httpCode = downloadCode, errorKind = evidence.reason)
                AppLog.e(TAG, "Agent face payload candidate ${candidate.id} rejected: ${evidence.reason}")
                return null
            }
            val body = bytes.toString(Charsets.UTF_8)
            markDiagnostic("agent_face_download", "download", success = true, httpCode = downloadCode)
            AppLog.i(
                TAG,
                "Agent face payload candidate ${candidate.id} synced " +
                    "(${body.length} chars, manifest=${evidence.status.name.lowercase(Locale.US)})"
            )
            return body
        }

        val error = downloadConn.errorStream?.bufferedReader()?.readText() ?: "no body"
        downloadConn.disconnect()
        markDiagnostic("agent_face_download", "download", success = false, httpCode = downloadCode, errorKind = "http_$downloadCode")
        manifestDownloadFailureEvidence(
            operation = operation,
            kind = DriveManifestKind.AgentFaceJson,
            localPath = localPath,
            remotePath = remotePath,
            errorKind = "http_$downloadCode",
            httpCode = downloadCode,
            driveFileId = candidate.id,
            remoteSizeBytes = candidate.sizeBytes,
            remoteMd5 = candidate.md5Checksum,
            remoteModifiedTime = candidate.modifiedTime
        )
        AppLog.e(TAG, "Agent face download failed HTTP $downloadCode for candidate ${candidate.id}: $error")
        if (downloadCode == 401) {
            invalidateAccessTokenCache()
        }
        return null
    }

    private fun validateDownloadedAgentFacePayload(body: String): String? =
        runCatching {
            AgentFacePayloadDriveContract.normalizedPublishableJson(body, System.currentTimeMillis())
            null
        }.getOrElse { error ->
            error.message
                ?.lineSequence()
                ?.map { it.trim() }
                ?.firstOrNull { it.isNotEmpty() }
                ?: error.javaClass.simpleName.ifBlank { "invalid_agent_face_payload" }
        }

    suspend fun downloadAgentFaceFile(
        fileName: String,
        destination: File,
        cachedFileId: String? = null,
        cachedModifiedTime: String? = null,
        cachedLocalFile: File? = null,
        maxBytes: Long = Long.MAX_VALUE
    ): DriveFileDownloadResult =
        withDriveNetworkSlot("agent_face_file_download") { withContext(Dispatchers.IO) {
        startManifestEvidenceBatch()
        val operation = "agent_face_background_download"
        val remotePath = "$FOLDER_NAME/$fileName"
        AppLog.i(TAG, "Syncing agent face file from Drive: $fileName")
        markDiagnostic("agent_face_file_download", "started")

        val token = getAccessToken()
        if (token == null) {
            consecutiveFailures++
            markDiagnostic("agent_face_file_download", "token", success = false, errorKind = "no_access_token")
            manifestDownloadFailureEvidence(
                operation = operation,
                kind = DriveManifestKind.AgentFaceBackground,
                localPath = (cachedLocalFile ?: destination).absolutePath,
                remotePath = remotePath,
                errorKind = "no_access_token"
            )
            AppLog.e(TAG, "Agent face file sync aborted: no access token")
            return@withContext DriveFileDownloadResult.failed()
        }

        val folder = getOrCreateFolder(token, operation = "agent_face_file_download")
        if (folder == null) {
            consecutiveFailures++
            manifestDownloadFailureEvidence(
                operation = operation,
                kind = DriveManifestKind.AgentFaceBackground,
                localPath = (cachedLocalFile ?: destination).absolutePath,
                remotePath = remotePath,
                errorKind = "root_folder_unavailable"
            )
            AppLog.e(TAG, "Agent face file sync aborted: no folder ID")
            return@withContext DriveFileDownloadResult.failed()
        }

        try {
            val escapedName = driveQueryLiteral(fileName)
            val query = "'$folder' in parents and name='$escapedName' and trashed=false"
            val encodedQuery = java.net.URLEncoder.encode(query, "UTF-8")
            val searchUrl = "https://www.googleapis.com/drive/v3/files?q=$encodedQuery&fields=files(id,name,modifiedTime,size,md5Checksum)&orderBy=modifiedTime desc&pageSize=1"
            val searchConn = URL(searchUrl).openConnection() as HttpURLConnection
            searchConn.setRequestProperty("Authorization", "Bearer $token")
            searchConn.connectTimeout = CONNECT_TIMEOUT
            searchConn.readTimeout = READ_TIMEOUT

            val searchCode = searchConn.responseCode
            if (searchCode != 200) {
                val error = searchConn.errorStream?.bufferedReader()?.readText() ?: "no body"
                searchConn.disconnect()
                markDiagnostic("agent_face_file_download", "search", success = false, httpCode = searchCode, errorKind = "http_$searchCode")
                manifestDownloadFailureEvidence(
                    operation = operation,
                    kind = DriveManifestKind.AgentFaceBackground,
                    localPath = (cachedLocalFile ?: destination).absolutePath,
                    remotePath = remotePath,
                    errorKind = "http_$searchCode",
                    httpCode = searchCode
                )
                AppLog.e(TAG, "Agent face file search failed HTTP $searchCode: $error")
                if (searchCode == 401) {
                    invalidateAccessTokenCache()
                }
                return@withContext DriveFileDownloadResult.failed()
            }

            val searchResp = searchConn.inputStream.bufferedReader().readText()
            searchConn.disconnect()
            val files = JSONObject(searchResp).getJSONArray("files")
            if (files.length() == 0) {
                markDiagnostic("agent_face_file_download", "search", success = false, errorKind = "file_not_found")
                manifestDownloadFailureEvidence(
                    operation = operation,
                    kind = DriveManifestKind.AgentFaceBackground,
                    localPath = (cachedLocalFile ?: destination).absolutePath,
                    remotePath = remotePath,
                    errorKind = "file_not_found"
                )
                AppLog.w(TAG, "Agent face file not found in Drive folder '$FOLDER_NAME': $fileName")
                return@withContext DriveFileDownloadResult.failed()
            }

            val file = files.getJSONObject(0)
            val fileId = file.getString("id")
            val modifiedTime = cleanDriveString(file.optString("modifiedTime"))
            val sizeBytes = file.optString("size", "").toLongOrNull()
            val md5Checksum = cleanDriveString(file.optString("md5Checksum"))
            if (
                !cachedFileId.isNullOrBlank() &&
                !cachedModifiedTime.isNullOrBlank() &&
                cachedFileId == fileId &&
                cachedModifiedTime == modifiedTime
            ) {
                recordDownloadedFileEvidence(
                    operation = operation,
                    kind = DriveManifestKind.AgentFaceBackground,
                    localFile = cachedLocalFile ?: destination,
                    remotePath = remotePath,
                    driveFileId = fileId,
                    remoteSizeBytes = sizeBytes,
                    remoteMd5 = md5Checksum,
                    remoteModifiedTime = modifiedTime,
                    httpCode = searchCode,
                    notModified = true
                )
                consecutiveFailures = 0
                markDiagnostic("agent_face_file_download", "not_modified", success = true, httpCode = searchCode)
                AppLog.i(TAG, "Agent face file unchanged in Drive: $fileName")
                return@withContext DriveFileDownloadResult.notModified(fileId, modifiedTime, sizeBytes, md5Checksum)
            }
            if (sizeBytes != null && sizeBytes > maxBytes) {
                markDiagnostic(
                    "agent_face_file_download",
                    "metered_budget",
                    success = true,
                    errorKind = "metered_byte_budget_deferred"
                )
                AppLog.i(TAG, "Agent face background retained until the metered byte window resets")
                return@withContext DriveFileDownloadResult.failed()
            }

            val downloadUrl = "https://www.googleapis.com/drive/v3/files/$fileId?alt=media"
            val downloadConn = URL(downloadUrl).openConnection() as HttpURLConnection
            downloadConn.setRequestProperty("Authorization", "Bearer $token")
            downloadConn.connectTimeout = CONNECT_TIMEOUT
            downloadConn.readTimeout = READ_TIMEOUT

            val downloadCode = downloadConn.responseCode
            if (downloadCode in 200..299) {
                destination.parentFile?.mkdirs()
                downloadConn.inputStream.use { input ->
                    FileOutputStream(destination).use { output -> input.copyTo(output) }
                }
                downloadConn.disconnect()
                val evidence = recordDownloadedFileEvidence(
                    operation = operation,
                    kind = DriveManifestKind.AgentFaceBackground,
                    localFile = destination,
                    remotePath = remotePath,
                    driveFileId = fileId,
                    remoteSizeBytes = sizeBytes,
                    remoteMd5 = md5Checksum,
                    remoteModifiedTime = modifiedTime,
                    httpCode = downloadCode,
                    notModified = false
                )
                if (evidence.reason == "remote_size_mismatch" || evidence.reason == "remote_md5_mismatch") {
                    destination.delete()
                    markDiagnostic("agent_face_file_download", "download", success = false, httpCode = downloadCode, errorKind = evidence.reason)
                    AppLog.e(TAG, "Agent face file rejected after download: ${evidence.reason}")
                    return@withContext DriveFileDownloadResult.failed()
                }
                consecutiveFailures = 0
                markDiagnostic("agent_face_file_download", "download", success = true, httpCode = downloadCode)
                AppLog.i(TAG, "Agent face file synced (${destination.length()} bytes): ${destination.name}, manifest=${evidence.status.name.lowercase(Locale.US)}")
                return@withContext DriveFileDownloadResult.downloaded(fileId, modifiedTime, sizeBytes, md5Checksum)
            }

            val error = downloadConn.errorStream?.bufferedReader()?.readText() ?: "no body"
            downloadConn.disconnect()
            markDiagnostic("agent_face_file_download", "download", success = false, httpCode = downloadCode, errorKind = "http_$downloadCode")
            manifestDownloadFailureEvidence(
                operation = operation,
                kind = DriveManifestKind.AgentFaceBackground,
                localPath = destination.absolutePath,
                remotePath = remotePath,
                errorKind = "http_$downloadCode",
                httpCode = downloadCode,
                driveFileId = fileId,
                remoteSizeBytes = sizeBytes,
                remoteMd5 = md5Checksum,
                remoteModifiedTime = modifiedTime
            )
            AppLog.e(TAG, "Agent face file download failed HTTP $downloadCode: $error")
            if (downloadCode == 401) {
                invalidateAccessTokenCache()
            }
            DriveFileDownloadResult.failed()
        } catch (e: Exception) {
            consecutiveFailures++
            markDiagnostic("agent_face_file_download", "download", success = false, errorKind = "unexpected_exception")
            manifestDownloadFailureEvidence(
                operation = operation,
                kind = DriveManifestKind.AgentFaceBackground,
                localPath = (cachedLocalFile ?: destination).absolutePath,
                remotePath = remotePath,
                errorKind = driveExceptionErrorKind(e)
            )
            AppLog.e(TAG, "Agent face file sync failed", e)
            DriveFileDownloadResult.failed()
        }
    } }

    suspend fun uploadInvestigationLogs(
        reason: String,
        recordingFile: File? = null,
        sessionStartedAtMs: Long = System.currentTimeMillis(),
        maxBytes: Long = Long.MAX_VALUE
    ): Boolean = withDriveNetworkSlot("investigation_upload") { withContext(Dispatchers.IO) {
        startManifestEvidenceBatch()
        val logFiles = AppLog.checkpointAndGetPendingSegments(reason)
        if (logFiles.isEmpty()) {
            markDiagnostic("investigation_upload", "prepare", success = false, errorKind = "no_log_files")
            AppLog.w(TAG, "No investigation logs available to upload")
            return@withContext false
        }
        markDiagnostic("investigation_upload", "started")
        val safeReason = reason.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "manual" }
        val timestamp = timestampFormat.format(Date())
        val recordingStem = recordingFile?.nameWithoutExtension
            ?.lowercase(Locale.US)
            ?.replace(Regex("[^a-z0-9._-]+"), "-")
            ?.trim('-')
            ?.ifEmpty { null }
        val sessionFolderName = recordingStem ?: "${timestamp}_${safeReason}"
        val dayName = dayFormat.format(Date(sessionStartedAtMs))

        val token = getAccessToken()
        if (token == null) {
            consecutiveFailures++
            markDiagnostic("investigation_upload", "token", success = false, errorKind = "no_access_token")
            logFiles.firstOrNull()?.let { logFile ->
                manifestFailureEvidence(
                    operation = "investigation_upload",
                    kind = DriveManifestKind.InvestigationLog,
                    file = logFile,
                    remotePath = "$FOLDER_NAME/$dayName/investigations/$sessionFolderName/${timestamp}_${safeReason}_${logFile.name}",
                    errorKind = "no_access_token"
                )
            }
            AppLog.e(TAG, "Investigation upload aborted: no access token")
            return@withContext false
        }

        val rootFolder = getOrCreateFolder(token, operation = "investigation_upload") ?: run {
            consecutiveFailures++
            logFiles.firstOrNull()?.let { logFile ->
                manifestFailureEvidence(
                    operation = "investigation_upload",
                    kind = DriveManifestKind.InvestigationLog,
                    file = logFile,
                    remotePath = "$FOLDER_NAME/$dayName/investigations/$sessionFolderName/${timestamp}_${safeReason}_${logFile.name}",
                    errorKind = "root_folder_unavailable"
                )
            }
            return@withContext false
        }
        val recordingsDayFolder = getOrCreateFolder(
            token = token,
            name = dayName,
            parentId = rootFolder,
            operation = "investigation_upload",
            folderRole = "day"
        )
            ?: run {
                consecutiveFailures++
                logFiles.firstOrNull()?.let { logFile ->
                    manifestFailureEvidence(
                        operation = "investigation_upload",
                        kind = DriveManifestKind.InvestigationLog,
                        file = logFile,
                        remotePath = "$FOLDER_NAME/$dayName/investigations/$sessionFolderName/${timestamp}_${safeReason}_${logFile.name}",
                        errorKind = "day_folder_unavailable"
                    )
                }
                return@withContext false
            }
        val investigationsFolder = getOrCreateFolder(
            token = token,
            name = "investigations",
            parentId = recordingsDayFolder,
            operation = "investigation_upload",
            folderRole = "investigations"
        )
            ?: run {
                consecutiveFailures++
                logFiles.firstOrNull()?.let { logFile ->
                    manifestFailureEvidence(
                        operation = "investigation_upload",
                        kind = DriveManifestKind.InvestigationLog,
                        file = logFile,
                        remotePath = "$FOLDER_NAME/$dayName/investigations/$sessionFolderName/${timestamp}_${safeReason}_${logFile.name}",
                        errorKind = "investigations_folder_unavailable"
                    )
                }
                return@withContext false
            }

        val sessionFolder = getOrCreateFolder(
            token = token,
            name = sessionFolderName,
            parentId = investigationsFolder,
            operation = "investigation_upload",
            folderRole = "session"
        )
            ?: run {
                consecutiveFailures++
                logFiles.firstOrNull()?.let { logFile ->
                    manifestFailureEvidence(
                        operation = "investigation_upload",
                        kind = DriveManifestKind.InvestigationLog,
                        file = logFile,
                        remotePath = "$FOLDER_NAME/$dayName/investigations/$sessionFolderName/${timestamp}_${safeReason}_${logFile.name}",
                        errorKind = "session_folder_unavailable"
                    )
                }
                return@withContext false
            }

        val selectedLogFiles = mutableListOf<File>()
        var selectedBytes = 0L
        logFiles.forEach { file ->
            if (selectedBytes + file.length() <= maxBytes) {
                selectedLogFiles += file
                selectedBytes += file.length()
            }
        }
        if (selectedLogFiles.isEmpty()) {
            markDiagnostic(
                "investigation_upload",
                "metered_budget",
                success = true,
                errorKind = "metered_byte_budget_deferred"
            )
            AppLog.i(TAG, "Investigation segments retained until the metered byte window resets")
            return@withContext true
        }

        var allUploaded = true
        for (logFile in selectedLogFiles) {
            val remoteName = buildString {
                append(timestamp)
                append('_')
                append(safeReason)
                append('_')
                append(logFile.name)
            }
            val remotePath = "$FOLDER_NAME/$dayName/investigations/$sessionFolderName/$remoteName"
            try {
                val evidence = uploadFileToFolder(
                        file = logFile,
                        token = token,
                        folder = sessionFolder,
                        operation = "investigation_upload",
                        manifestKind = DriveManifestKind.InvestigationLog,
                        remotePath = remotePath
                    )
                if (evidence.verified) {
                    AppLog.markSegmentUploaded(logFile, evidence.remote?.driveFileId)
                } else {
                    allUploaded = false
                }
            } catch (e: Exception) {
                allUploaded = false
                val errorKind = driveExceptionErrorKind(e)
                markDiagnostic("investigation_upload", "upload", success = false, errorKind = errorKind)
                manifestFailureEvidence(
                    operation = "investigation_upload",
                    kind = DriveManifestKind.InvestigationLog,
                    file = logFile,
                    remotePath = remotePath,
                    errorKind = errorKind
                )
                AppLog.e(TAG, "Investigation log upload failed for ${logFile.name}", e)
            }
        }

        if (allUploaded) {
            markDiagnostic("investigation_upload", "upload", success = true)
            AppLog.i(
                TAG,
                "🕵️ Investigation logs uploaded to $dayName/investigations/$sessionFolderName " +
                    "(${selectedLogFiles.size}/${logFiles.size} pending segments)"
            )
        }

        allUploaded
    } }

    private fun markDiagnostic(
        operation: String,
        stage: String,
        success: Boolean? = null,
        httpCode: Int? = null,
        errorKind: String? = null
    ) {
        lastDiagnostic = DriveDiagnosticSnapshot(
            operation = operation,
            stage = stage,
            success = success,
            httpCode = httpCode,
            errorKind = errorKind,
            atMs = System.currentTimeMillis(),
            consecutiveFailures = consecutiveFailures,
            tokenRefreshCount = tokenRefreshCount,
            folderKnown = folderId != null,
            accountEmail = driveAccountEmail,
            accountDisplayName = driveAccountDisplayName,
            accountPermissionId = driveAccountPermissionId,
            accountIdentityAtMs = driveAccountIdentityAtMs,
            accountIdentityErrorKind = driveAccountIdentityErrorKind
        )
    }
}
