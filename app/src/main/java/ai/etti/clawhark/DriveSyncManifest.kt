package ai.etti.clawhark

enum class DriveManifestKind {
    AudioChunk,
    HealthBatch,
    InvestigationLog,
    AgentFaceJson,
    AgentFaceBackground
}

data class DriveManifestEntry(
    val kind: DriveManifestKind,
    val localPath: String,
    val remotePath: String,
    val sizeBytes: Long,
    val sha256: String,
    val modifiedAtMs: Long
)

data class DriveRemoteEntry(
    val driveFileId: String,
    val remotePath: String,
    val sizeBytes: Long,
    val sha256: String?,
    val modifiedTime: String? = null
)

enum class DriveManifestAction {
    Upload,
    SkipVerified,
    VerifyRemote,
    KeepLocal
}

data class DriveManifestDecision(
    val action: DriveManifestAction,
    val deleteLocalAfterVerified: Boolean,
    val reason: String
)

object DriveSyncManifestPolicy {
    fun decide(local: DriveManifestEntry, remote: DriveRemoteEntry?): DriveManifestDecision {
        if (remote == null) {
            return DriveManifestDecision(
                action = DriveManifestAction.Upload,
                deleteLocalAfterVerified = false,
                reason = "remote_missing"
            )
        }

        if (remote.remotePath != local.remotePath) {
            return DriveManifestDecision(
                action = DriveManifestAction.Upload,
                deleteLocalAfterVerified = false,
                reason = "remote_path_mismatch"
            )
        }

        val hashMatches = remote.sha256 != null && remote.sha256.equals(local.sha256, ignoreCase = true)
        val sizeMatches = remote.sizeBytes == local.sizeBytes
        if (hashMatches && sizeMatches) {
            return DriveManifestDecision(
                action = DriveManifestAction.SkipVerified,
                deleteLocalAfterVerified = local.kind.deletesLocalAfterUpload(),
                reason = "remote_hash_and_size_verified"
            )
        }

        if (remote.sha256 == null && sizeMatches) {
            return DriveManifestDecision(
                action = DriveManifestAction.VerifyRemote,
                deleteLocalAfterVerified = false,
                reason = "remote_size_matches_hash_missing"
            )
        }

        return DriveManifestDecision(
            action = DriveManifestAction.Upload,
            deleteLocalAfterVerified = false,
            reason = "remote_integrity_mismatch"
        )
    }

    private fun DriveManifestKind.deletesLocalAfterUpload(): Boolean =
        when (this) {
            DriveManifestKind.AudioChunk,
            DriveManifestKind.HealthBatch,
            DriveManifestKind.InvestigationLog -> true
            DriveManifestKind.AgentFaceJson,
            DriveManifestKind.AgentFaceBackground -> false
        }
}

