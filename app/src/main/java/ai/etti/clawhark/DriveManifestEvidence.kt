package ai.etti.clawhark

import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

private const val SHA_BUFFER_SIZE = 8192

interface DriveManifestEvidenceRecord {
    val operation: String
    val success: Boolean
    val verified: Boolean
    val atMs: Long
}

enum class DriveManifestUploadStatus {
    UploadedVerified,
    UploadedUnverified,
    Failed
}

data class DriveManifestUploadEvidence(
    override val operation: String,
    val status: DriveManifestUploadStatus,
    val local: DriveManifestEntry,
    val decision: DriveManifestDecision,
    val remote: DriveRemoteEntry? = null,
    val httpCode: Int? = null,
    val errorKind: String? = null,
    override val atMs: Long = System.currentTimeMillis()
) : DriveManifestEvidenceRecord {
    override val success: Boolean
        get() = status != DriveManifestUploadStatus.Failed

    override val verified: Boolean
        get() = decision.action == DriveManifestAction.SkipVerified
}

enum class DriveManifestDownloadStatus {
    DownloadedVerified,
    DownloadedUnverified,
    NotModifiedVerified,
    NotModifiedUnverified,
    Failed
}

data class DriveManifestDownloadEvidence(
    override val operation: String,
    val status: DriveManifestDownloadStatus,
    val kind: DriveManifestKind,
    val localPath: String,
    val remotePath: String,
    val reason: String,
    val driveFileId: String? = null,
    val localSizeBytes: Long? = null,
    val localSha256: String? = null,
    val localMd5: String? = null,
    val localModifiedAtMs: Long? = null,
    val remoteSizeBytes: Long? = null,
    val remoteMd5: String? = null,
    val remoteModifiedTime: String? = null,
    val httpCode: Int? = null,
    val errorKind: String? = null,
    val agentFacePayload: AgentFacePayload? = null,
    override val atMs: Long = System.currentTimeMillis()
) : DriveManifestEvidenceRecord {
    override val success: Boolean
        get() = status != DriveManifestDownloadStatus.Failed

    override val verified: Boolean
        get() = status == DriveManifestDownloadStatus.DownloadedVerified ||
            status == DriveManifestDownloadStatus.NotModifiedVerified
}

data class DriveManifestAccountEvidence(
    val accountEmail: String? = null,
    val accountDisplayName: String? = null,
    val accountPermissionId: String? = null,
    val errorKind: String? = null,
    val httpCode: Int? = null,
    override val atMs: Long = System.currentTimeMillis()
) : DriveManifestEvidenceRecord {
    override val operation: String = "drive_account_identity"

    override val success: Boolean
        get() = errorKind == null && (accountEmail != null || accountPermissionId != null)

    override val verified: Boolean
        get() = success
}

object DriveManifestEvidenceEvent {
    fun toJson(evidence: DriveManifestEvidenceRecord): JSONObject =
        when (evidence) {
            is DriveManifestUploadEvidence -> toJson(evidence)
            is DriveManifestDownloadEvidence -> toJson(evidence)
            is DriveManifestAccountEvidence -> toJson(evidence)
            else -> JSONObject().apply {
                put("type", "drive_manifest")
                put("timestamp_ms", evidence.atMs)
                put("drive_manifest_operation", evidence.operation)
                put("drive_manifest_success", evidence.success)
                put("drive_manifest_verified", evidence.verified)
            }
        }

    fun toJson(evidence: DriveManifestUploadEvidence): JSONObject =
        JSONObject().apply {
            put("type", "drive_manifest")
            put("timestamp_ms", evidence.atMs)
            put("drive_manifest_direction", "upload")
            put("drive_manifest_operation", evidence.operation)
            put("drive_manifest_status", uploadStatusName(evidence.status))
            put("drive_manifest_success", evidence.success)
            put("drive_manifest_verified", evidence.verified)
            put("drive_manifest_kind", evidence.local.kind.name)
            put("drive_manifest_local_path", evidence.local.localPath)
            put("drive_manifest_remote_path", evidence.local.remotePath)
            put("drive_manifest_local_size_bytes", evidence.local.sizeBytes)
            put("drive_manifest_local_sha256", evidence.local.sha256)
            put("drive_manifest_local_modified_at_ms", evidence.local.modifiedAtMs)
            put("drive_manifest_action", evidence.decision.action.name)
            put("drive_manifest_delete_local_after_verified", evidence.decision.deleteLocalAfterVerified)
            put("drive_manifest_reason", evidence.decision.reason)
            evidence.remote?.let { remote ->
                put("drive_manifest_drive_file_id", remote.driveFileId)
                put("drive_manifest_remote_size_bytes", remote.sizeBytes)
                remote.sha256?.let { put("drive_manifest_remote_sha256", it) }
                remote.modifiedTime?.let { put("drive_manifest_remote_modified_time", it) }
            }
            evidence.httpCode?.let { put("drive_manifest_http_code", it) }
            evidence.errorKind?.let { put("drive_manifest_error_kind", it) }
        }

    fun toJson(evidence: DriveManifestDownloadEvidence): JSONObject =
        JSONObject().apply {
            put("type", "drive_manifest")
            put("timestamp_ms", evidence.atMs)
            put("drive_manifest_direction", "download")
            put("drive_manifest_operation", evidence.operation)
            put("drive_manifest_status", downloadStatusName(evidence.status))
            put("drive_manifest_success", evidence.success)
            put("drive_manifest_verified", evidence.verified)
            put("drive_manifest_kind", evidence.kind.name)
            put("drive_manifest_local_path", evidence.localPath)
            put("drive_manifest_remote_path", evidence.remotePath)
            evidence.localSizeBytes?.let { put("drive_manifest_local_size_bytes", it) }
            evidence.localSha256?.let { put("drive_manifest_local_sha256", it) }
            evidence.localMd5?.let { put("drive_manifest_local_md5", it) }
            evidence.localModifiedAtMs?.let { put("drive_manifest_local_modified_at_ms", it) }
            evidence.driveFileId?.let { put("drive_manifest_drive_file_id", it) }
            evidence.remoteSizeBytes?.let { put("drive_manifest_remote_size_bytes", it) }
            evidence.remoteMd5?.let { put("drive_manifest_remote_md5", it) }
            evidence.remoteModifiedTime?.let { put("drive_manifest_remote_modified_time", it) }
            put("drive_manifest_action", downloadActionName(evidence.status))
            put("drive_manifest_delete_local_after_verified", false)
            put("drive_manifest_reason", evidence.reason)
            evidence.httpCode?.let { put("drive_manifest_http_code", it) }
            evidence.errorKind?.let { put("drive_manifest_error_kind", it) }
            if (evidence.kind == DriveManifestKind.AgentFaceJson) {
                evidence.agentFacePayload?.let { payload ->
                    AgentFaceAuditFields.putInto(this, payload, evidence.atMs)
                }
            }
        }

    fun toJson(evidence: DriveManifestAccountEvidence): JSONObject =
        JSONObject().apply {
            put("type", "drive_manifest")
            put("timestamp_ms", evidence.atMs)
            put("drive_manifest_direction", "identity")
            put("drive_manifest_operation", evidence.operation)
            put(
                "drive_manifest_status",
                if (evidence.verified) "identity_verified" else "identity_failed"
            )
            put("drive_manifest_success", evidence.success)
            put("drive_manifest_verified", evidence.verified)
            put("drive_manifest_action", "VerifyIdentity")
            put(
                "drive_manifest_reason",
                if (evidence.verified) "drive_account_identity_verified"
                else evidence.errorKind ?: "drive_account_identity_missing"
            )
            put("drive_last_operation", evidence.operation)
            put("drive_last_stage", "identity")
            put("drive_last_success", evidence.success)
            evidence.accountEmail?.let { put("drive_account_email", it) }
            evidence.accountDisplayName?.let { put("drive_account_display_name", it) }
            evidence.accountPermissionId?.let { put("drive_account_permission_id", it) }
            put("drive_account_identity_at_ms", evidence.atMs)
            evidence.httpCode?.let {
                put("drive_manifest_http_code", it)
                put("drive_last_http_code", it)
            }
            evidence.errorKind?.let {
                put("drive_manifest_error_kind", it)
                put("drive_last_error_kind", it)
                put("drive_account_identity_error_kind", it)
            }
        }

    private fun uploadStatusName(status: DriveManifestUploadStatus): String =
        when (status) {
            DriveManifestUploadStatus.UploadedVerified -> "uploaded_verified"
            DriveManifestUploadStatus.UploadedUnverified -> "uploaded_unverified"
            DriveManifestUploadStatus.Failed -> "failed"
        }

    private fun downloadStatusName(status: DriveManifestDownloadStatus): String =
        when (status) {
            DriveManifestDownloadStatus.DownloadedVerified -> "downloaded_verified"
            DriveManifestDownloadStatus.DownloadedUnverified -> "downloaded_unverified"
            DriveManifestDownloadStatus.NotModifiedVerified -> "not_modified_verified"
            DriveManifestDownloadStatus.NotModifiedUnverified -> "not_modified_unverified"
            DriveManifestDownloadStatus.Failed -> "failed"
        }

    private fun downloadActionName(status: DriveManifestDownloadStatus): String =
        when (status) {
            DriveManifestDownloadStatus.DownloadedVerified,
            DriveManifestDownloadStatus.DownloadedUnverified -> "Download"
            DriveManifestDownloadStatus.NotModifiedVerified,
            DriveManifestDownloadStatus.NotModifiedUnverified -> "UseCached"
            DriveManifestDownloadStatus.Failed -> "Fail"
        }
}

internal fun driveManifestEntry(
    kind: DriveManifestKind,
    file: File,
    remotePath: String
): DriveManifestEntry =
    DriveManifestEntry(
        kind = kind,
        localPath = file.absolutePath,
        remotePath = remotePath,
        sizeBytes = file.length(),
        sha256 = driveManifestSha256(file),
        modifiedAtMs = file.lastModified()
    )

internal fun driveManifestSha256(file: File): String {
    return driveManifestDigest(file, "SHA-256")
}

internal fun driveManifestMd5(file: File): String {
    return driveManifestDigest(file, "MD5")
}

internal fun driveManifestSha256(bytes: ByteArray): String {
    return driveManifestDigest(bytes, "SHA-256")
}

internal fun driveManifestMd5(bytes: ByteArray): String {
    return driveManifestDigest(bytes, "MD5")
}

private fun driveManifestDigest(file: File, algorithm: String): String {
    val actualDigest = MessageDigest.getInstance(algorithm)
    val buffer = ByteArray(SHA_BUFFER_SIZE)
    FileInputStream(file).use { input ->
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            actualDigest.update(buffer, 0, read)
        }
    }
    return actualDigest.digest().joinToString("") { byte -> "%02x".format(byte) }
}

private fun driveManifestDigest(bytes: ByteArray, algorithm: String): String {
    val digest = MessageDigest.getInstance(algorithm)
    digest.update(bytes)
    return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
}
