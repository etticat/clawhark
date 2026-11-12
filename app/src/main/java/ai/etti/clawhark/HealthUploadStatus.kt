package ai.etti.clawhark

data class HealthUploadOutcome(
    val status: String,
    val bridgeEvent: String,
    val unexpectedStatus: String? = null,
    val failedPath: String? = null
)

internal fun healthUploadOutcome(
    uploaded: Int,
    failedFileName: String?,
    failedPath: String? = null
): HealthUploadOutcome {
    return when {
        failedFileName != null && uploaded > 0 -> HealthUploadOutcome(
            status = "PARTIAL $uploaded ok, failed $failedFileName",
            bridgeEvent = "health-upload-partial",
            unexpectedStatus = "Health upload partial: ${failedPath ?: failedFileName}",
            failedPath = failedPath
        )
        failedFileName != null -> HealthUploadOutcome(
            status = "FAILED $failedFileName",
            bridgeEvent = "health-upload-failed",
            unexpectedStatus = "Health upload failed: ${failedPath ?: failedFileName}",
            failedPath = failedPath
        )
        else -> HealthUploadOutcome(
            status = "OK $uploaded batch",
            bridgeEvent = "health-uploaded"
        )
    }
}

internal fun isHealthUploadStatusWarning(status: String): Boolean {
    val normalized = status.trim()
    return normalized.startsWith("FAILED", ignoreCase = true) ||
        normalized.startsWith("PARTIAL", ignoreCase = true)
}
