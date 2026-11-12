package ai.etti.clawhark.companion.recorder.upload

import ai.etti.clawhark.companion.data.DriveAuth
import ai.etti.clawhark.companion.recorder.ChunkNaming
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

/**
 * Puts finished chunks into the user's `ClawHark/` Drive folder with the phone's own token.
 * Blocking; call from an IO dispatcher. The only host contacted is www.googleapis.com.
 */
internal class DriveChunkUploader(private val auth: DriveAuth) {

    sealed interface Result<out T> {
        data class Ok<T>(val value: T) : Result<T>
        data class Blocked(val block: UploadBlock, val httpCode: Int = 0) : Result<Nothing>
    }

    private class Reply(val code: Int, val body: String) {
        val ok get() = code in 200..299
    }

    /** `accessToken()` is null for offline, never-linked and revoked alike; `isLinked` tells them apart afterwards. */
    suspend fun token(): Result<String> {
        if (auth.config == null || !auth.isLinked) return Result.Blocked(UploadBlock.NotLinked)
        val token = auth.accessToken()
        return when {
            token != null -> Result.Ok(token)
            !auth.isLinked -> Result.Blocked(UploadBlock.NotLinked) // Google refused the refresh token
            else -> Result.Blocked(UploadBlock.Offline)
        }
    }

    /**
     * The newest `ClawHark` folder, as the watch chooses it. A folder is created only when
     * Drive positively answers "there is none": a failed search must never produce a second
     * folder, because the agent-side pull reads just one.
     */
    fun resolveFolder(token: String): Result<String> {
        val url = "$API/files?q=${enc(UploadPolicy.folderQuery())}" +
            "&orderBy=${enc("modifiedTime desc")}&pageSize=10&fields=${enc("files(id)")}"
        val found = call("GET", url, token) ?: return Result.Blocked(UploadBlock.Offline)
        if (!found.ok) return Result.Blocked(UploadPolicy.classify(found.code, found.body), found.code)
        val files = runCatching { JSONObject(found.body).optJSONArray("files") }.getOrNull()
            ?: return Result.Blocked(UploadBlock.Rejected, found.code)
        files.optJSONObject(0)?.optString("id")?.takeIf { it.isNotBlank() }?.let { return Result.Ok(it) }

        val body = JSONObject().put("name", ChunkNaming.DRIVE_FOLDER).put("mimeType", UploadPolicy.FOLDER_MIME)
        val created = call("POST", "$API/files?fields=id", token, body.toString())
            ?: return Result.Blocked(UploadBlock.Offline)
        if (!created.ok) return Result.Blocked(UploadPolicy.classify(created.code, created.body), created.code)
        val id = runCatching { JSONObject(created.body).optString("id") }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: return Result.Blocked(UploadBlock.Rejected, created.code)
        return Result.Ok(id)
    }

    fun describe(file: File): LocalChunk {
        val sha = MessageDigest.getInstance("SHA-256")
        val md5 = MessageDigest.getInstance("MD5")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                sha.update(buffer, 0, n)
                md5.update(buffer, 0, n)
            }
        }
        return LocalChunk(file.name, file.length(), hex(sha.digest()), hex(md5.digest()))
    }

    /**
     * Upload one chunk, or recognise that an earlier attempt already landed. Returns the
     * Drive file id only once Drive reports the same size and MD5 as the local file.
     */
    fun upload(token: String, folderId: String, file: File, meta: ChunkMeta, source: String = "phone"): Result<String> {
        val local = try {
            describe(file)
        } catch (_: IOException) {
            return Result.Blocked(UploadBlock.Rejected)
        }
        val pathSha = hex(
            MessageDigest.getInstance("SHA-256").digest(ChunkNaming.remotePath(local.name).toByteArray(Charsets.UTF_8))
        )

        // A reply can be lost after Drive stored the file. Look before uploading again.
        val searchUrl = "$API/files?q=${enc(UploadPolicy.dedupeQuery(folderId, local, pathSha))}" +
            "&pageSize=5&fields=${enc("files(id,size,md5Checksum)")}"
        val existing = call("GET", searchUrl, token) ?: return Result.Blocked(UploadBlock.Offline)
        if (!existing.ok) return Result.Blocked(UploadPolicy.classify(existing.code, existing.body), existing.code)
        val matches = runCatching { JSONObject(existing.body).optJSONArray("files") }.getOrNull()
        if (matches != null) {
            for (i in 0 until matches.length()) {
                val remote = remoteFile(matches.optJSONObject(i) ?: continue)
                if (UploadPolicy.verified(local, remote)) return Result.Ok(remote.id)
            }
        }

        val reply = try {
            multipart(token, file, UploadPolicy.fileMetadata(folderId, local, pathSha, meta, source).toString())
        } catch (_: IOException) {
            return Result.Blocked(UploadBlock.Offline)
        }
        if (!reply.ok) return Result.Blocked(UploadPolicy.classify(reply.code, reply.body), reply.code)
        val remote = runCatching { remoteFile(JSONObject(reply.body)) }.getOrNull()
        if (!UploadPolicy.verified(local, remote)) {
            // Drive stored something other than our bytes. Remove that copy (we created it a
            // moment ago) so the retry does not leave a damaged twin, and keep the local file.
            remote?.id?.takeIf { it.isNotBlank() }?.let { call("DELETE", "$API/files/$it", token) }
            return Result.Blocked(UploadBlock.Rejected, reply.code)
        }
        return Result.Ok(remote!!.id)
    }

    private fun remoteFile(json: JSONObject) = RemoteFile(
        id = json.optString("id"),
        sizeBytes = json.optString("size").toLongOrNull() ?: -1L,
        md5 = json.optString("md5Checksum").takeIf { it.isNotBlank() }
    )

    private fun multipart(token: String, file: File, metadataJson: String): Reply {
        val boundary = "clawhark-phone-${System.nanoTime()}"
        val head = ("--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$metadataJson\r\n" +
            "--$boundary\r\nContent-Type: ${UploadPolicy.mimeTypeFor(file.name)}\r\n\r\n").toByteArray(Charsets.UTF_8)
        val tail = "\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8)
        val url = "$UPLOAD_API/files?uploadType=multipart&fields=${enc("id,size,md5Checksum")}"
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = UPLOAD_READ_TIMEOUT_MS
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.setRequestProperty("Content-Type", "multipart/related; boundary=$boundary")
            conn.setFixedLengthStreamingMode(head.size + file.length() + tail.size)
            conn.outputStream.use { out ->
                out.write(head)
                file.inputStream().use { it.copyTo(out, 16 * 1024) }
                out.write(tail)
            }
            return read(conn)
        } finally {
            conn.disconnect()
        }
    }

    /** Null on a network failure. */
    private fun call(method: String, url: String, token: String, jsonBody: String? = null): Reply? = try {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.setRequestProperty("Authorization", "Bearer $token")
            if (jsonBody != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                conn.outputStream.use { it.write(jsonBody.toByteArray(Charsets.UTF_8)) }
            }
            read(conn)
        } finally {
            conn.disconnect()
        }
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    }

    private fun read(conn: HttpURLConnection): Reply {
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        return Reply(code, stream?.bufferedReader()?.use { it.readText() }.orEmpty())
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    private companion object {
        const val API = "https://www.googleapis.com/drive/v3"
        const val UPLOAD_API = "https://www.googleapis.com/upload/drive/v3"
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 30_000
        const val UPLOAD_READ_TIMEOUT_MS = 120_000
    }
}
