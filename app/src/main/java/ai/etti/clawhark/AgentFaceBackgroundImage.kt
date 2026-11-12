package ai.etti.clawhark

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONObject
import java.io.File
import kotlin.math.max

internal data class AgentFaceBackgroundCacheMetadata(
    val driveFileName: String,
    val driveFileId: String?,
    val driveModifiedTime: String?
)

object AgentFaceBackgroundImage {
    const val FILE_NAME = "agent_face_background"
    const val METADATA_FILE_NAME = "agent_face_background.meta.json"
    const val MAX_BYTES = 1_048_576L
    const val MAX_DIMENSION_PX = 2_048

    private val SAFE_FILE_NAME = Regex("""[A-Za-z0-9._ -]{1,96}""")
    private val SUPPORTED_EXTENSIONS = setOf("png", "jpg", "jpeg")

    fun destination(filesDir: File): File = File(File(filesDir, "status"), FILE_NAME)
    fun metadataDestination(filesDir: File): File = File(File(filesDir, "status"), METADATA_FILE_NAME)

    fun normalizedDriveFileName(rawName: String?): String? {
        val name = rawName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (!SAFE_FILE_NAME.matches(name)) return null
        if (name == "." || name == "..") return null
        if (name.contains('/') || name.contains('\\')) return null
        val extension = name.substringAfterLast('.', missingDelimiterValue = "")
            .lowercase(java.util.Locale.US)
        return name.takeIf { extension in SUPPORTED_EXTENSIONS }
    }

    suspend fun syncFromDrive(
        filesDir: File,
        payload: AgentFacePayload,
        driveUploader: DriveUploader,
        logTag: String,
        sourceLabel: String,
        maxDownloadBytes: Long = Long.MAX_VALUE
    ): Boolean {
        val destination = destination(filesDir)
        val metadataDestination = metadataDestination(filesDir)
        if (!RecorderBatteryLifePolicy.AGENT_FACE_BACKGROUND_IMAGES_ENABLED) {
            destination.delete()
            metadataDestination.delete()
            return false
        }
        val imageName = normalizedDriveFileName(payload.backgroundImage)
        if (imageName == null) {
            destination.delete()
            metadataDestination.delete()
            if (!payload.backgroundImage.isNullOrBlank()) {
                AppLog.w(logTag, "Ignoring unsupported Agent Face background image: ${payload.backgroundImage}")
            }
            return false
        }

        val existingUsable = isUsableImage(destination)
        val cachedMetadata = cachedMetadataForRequest(
            metadata = readCachedMetadata(filesDir),
            requestedName = imageName,
            existingImageUsable = existingUsable
        )
        val temp = File(destination.parentFile, "$FILE_NAME.tmp")
        temp.delete()
        val result = driveUploader.downloadAgentFaceFile(
            fileName = imageName,
            destination = temp,
            cachedFileId = cachedMetadata?.driveFileId,
            cachedModifiedTime = cachedMetadata?.driveModifiedTime,
            cachedLocalFile = destination,
            maxBytes = maxDownloadBytes
        )
        if (result.status == DriveFileDownloadStatus.NOT_MODIFIED) {
            temp.delete()
            AppLog.d(logTag, "Agent Face background image unchanged in Drive: $imageName")
            return true
        }
        if (!result.successful) {
            temp.delete()
            if (cachedMetadata != null && existingUsable) {
                AppLog.w(logTag, "Using cached Agent Face background after Drive sync failed from $sourceLabel: $imageName")
                return true
            }
            destination.delete()
            metadataDestination.delete()
            AppLog.w(logTag, "Agent Face background image sync failed from $sourceLabel: $imageName")
            return false
        }
        if (!isUsableImage(temp)) {
            temp.delete()
            if (cachedMetadata != null && existingUsable) {
                AppLog.w(logTag, "Keeping cached Agent Face background after rejecting refreshed Drive image: $imageName")
                return true
            }
            destination.delete()
            metadataDestination.delete()
            AppLog.w(logTag, "Rejected Agent Face background image from $sourceLabel: $imageName")
            return false
        }
        destination.parentFile?.mkdirs()
        if (destination.exists()) destination.delete()
        val moved = temp.renameTo(destination)
        if (!moved) {
            temp.copyTo(destination, overwrite = true)
            temp.delete()
        }
        writeCachedMetadata(filesDir, imageName, result)
        AppLog.i(logTag, "Agent Face background image synced from $sourceLabel: $imageName (${destination.length()} bytes)")
        return true
    }

    fun decodeForDisplay(filesDir: File, targetWidth: Int, targetHeight: Int): Bitmap? {
        val file = destination(filesDir)
        if (!RecorderBatteryLifePolicy.AGENT_FACE_BACKGROUND_IMAGES_ENABLED) {
            file.delete()
            return null
        }
        if (!isUsableImage(file)) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val maxTarget = max(1, max(targetWidth, targetHeight))
        val maxSource = max(bounds.outWidth, bounds.outHeight)
        val sample = max(1, Integer.highestOneBit(maxSource / maxTarget))
        return BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample }
        )
    }

    private fun isUsableImage(file: File): Boolean {
        if (!file.exists() || file.length() <= 0L || file.length() > MAX_BYTES) return false
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        return bounds.outWidth in 1..MAX_DIMENSION_PX &&
            bounds.outHeight in 1..MAX_DIMENSION_PX
    }

    internal fun cachedMetadataForRequest(
        metadata: AgentFaceBackgroundCacheMetadata?,
        requestedName: String,
        existingImageUsable: Boolean
    ): AgentFaceBackgroundCacheMetadata? {
        if (!existingImageUsable) return null
        val safeName = normalizedDriveFileName(requestedName) ?: return null
        val cached = metadata ?: return null
        return cached.takeIf {
            it.driveFileName == safeName &&
                !it.driveFileId.isNullOrBlank() &&
                !it.driveModifiedTime.isNullOrBlank()
        }
    }

    internal fun readCachedMetadata(filesDir: File): AgentFaceBackgroundCacheMetadata? {
        val file = metadataDestination(filesDir)
        if (!file.exists() || file.length() <= 0L) return null
        return try {
            val json = JSONObject(file.readText())
            AgentFaceBackgroundCacheMetadata(
                driveFileName = normalizedDriveFileName(json.optString("drive_file_name")) ?: return null,
                driveFileId = json.optString("drive_file_id", "").trim().ifEmpty { null },
                driveModifiedTime = json.optString("drive_modified_time", "").trim().ifEmpty { null }
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun writeCachedMetadata(
        filesDir: File,
        driveFileName: String,
        result: DriveFileDownloadResult
    ) {
        val file = metadataDestination(filesDir)
        file.parentFile?.mkdirs()
        file.writeTextAtomically(
            JSONObject().apply {
                put("drive_file_name", driveFileName)
                result.fileId?.takeIf { it.isNotBlank() }?.let { put("drive_file_id", it) }
                result.modifiedTime?.takeIf { it.isNotBlank() }?.let { put("drive_modified_time", it) }
                result.sizeBytes?.takeIf { it >= 0L }?.let { put("drive_size_bytes", it) }
                result.md5Checksum?.takeIf { it.isNotBlank() }?.let { put("drive_md5_checksum", it) }
                put("cached_at_ms", System.currentTimeMillis())
            }.toString()
        )
    }
}
