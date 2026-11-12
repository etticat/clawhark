package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.URLDecoder

class DriveUploaderTest {
    @Test
    fun diagnosticSnapshotStartsSanitizedAndTokenFree() {
        val uploader = DriveUploader()

        val initial = uploader.diagnosticSnapshot()
        assertEquals("not_checked", initial.operation)
        assertEquals("not_started", initial.stage)
        assertEquals(null, initial.success)
        assertEquals(null, initial.httpCode)
        assertEquals(null, initial.errorKind)
        assertEquals(0, initial.consecutiveFailures)
        assertEquals(0, initial.tokenRefreshCount)
        assertFalse(initial.folderKnown)
        assertEquals(null, initial.accountEmail)
        assertEquals(null, initial.accountDisplayName)
        assertEquals(null, initial.accountPermissionId)
        assertEquals(0L, initial.accountIdentityAtMs)
        assertEquals(null, initial.accountIdentityErrorKind)

        uploader.clearConnectionCache()
        val cleared = uploader.diagnosticSnapshot()

        assertEquals("cache", cleared.operation)
        assertEquals("cleared", cleared.stage)
        assertEquals(true, cleared.success)
        assertEquals(null, cleared.httpCode)
        assertEquals(null, cleared.errorKind)
        assertFalse(cleared.folderKnown)
        assertEquals(null, cleared.accountEmail)
        assertEquals(null, cleared.accountDisplayName)
        assertEquals(null, cleared.accountPermissionId)
        assertEquals(0L, cleared.accountIdentityAtMs)
        assertEquals(null, cleared.accountIdentityErrorKind)
    }

    @Test
    fun uploaderDoesNotCarryHardcodedOAuthCredentials() {
        val source = File("src/main/java/ai/etti/clawhark/DriveUploader.kt").readText()

        assertFalse(source.contains("private const val CLIENT_ID"))
        assertFalse(source.contains("private const val CLIENT_SECRET"))
        assertFalse(source.contains("private const val REFRESH_TOKEN"))
        assertFalse(source.contains("GOCSPX"))
        assertFalse(source.contains("1//"))
        assertTrue(source.contains("AuthManager.getAccessToken()"))
        assertTrue(source.contains("AuthManager.invalidateAccessTokenIfInitialized()"))
    }

    @Test
    fun folderSearchQueryEscapesDriveLiteralsAndConstrainsParent() {
        val query = driveFolderSearchQuery("Claw'Hark\\Lab", "parent'id\\x")

        assertTrue(query.contains("name='Claw\\'Hark\\\\Lab'"))
        assertTrue(query.contains("mimeType='application/vnd.google-apps.folder'"))
        assertTrue(query.contains("trashed=false"))
        assertTrue(query.contains("'parent\\'id\\\\x' in parents"))
    }

    @Test
    fun rootFolderSearchQueryDoesNotConstrainParent() {
        val query = driveFolderSearchQuery("ClawHark")

        assertTrue(query.startsWith("name='ClawHark'"))
        assertFalse(query.contains("in parents"))
    }

    @Test
    fun driveAppPropertiesRespectGoogleKeyValueByteLimit() {
        val longInvestigationPath =
            "ClawHark/2026-05-28/investigations/2026-05-28_20-56-55_periodic-status/" +
                "2026-05-28_20-56-55_periodic-status_clawhark.old.log"

        assertFalse(driveAppPropertyFitsLimit("clawhark_remote_path", longInvestigationPath))
        assertTrue(driveAppPropertyFitsLimit("clawhark_sha256", "a".repeat(64)))
        assertTrue(driveAppPropertyFitsLimit("clawhark_remote_path_sha256", "b".repeat(64)))
        assertTrue(driveAppPropertyFitsLimit("agent_executor_role", "executor"))
    }

    @Test
    fun folderSearchUrlSortsNewestFirstAndRequestsDuplicateDisambiguationFields() {
        val url = driveFolderSearchUrl("ClawHark", "root-folder")

        assertTrue(url.startsWith("https://www.googleapis.com/drive/v3/files?"))
        assertTrue(url.contains("fields=files%28id%2Cname%2CmodifiedTime%2CcreatedTime%29"))
        assertTrue(url.contains("orderBy=modifiedTime+desc"))
        assertTrue(url.contains("pageSize=10"))

        val encodedQuery = url.substringAfter("?q=").substringBefore("&fields=")
        assertEquals(
            driveFolderSearchQuery("ClawHark", "root-folder"),
            URLDecoder.decode(encodedQuery, "UTF-8")
        )
    }

    @Test
    fun accountAboutUrlRequestsOnlyNonSecretUserIdentityFields() {
        val url = driveAccountAboutUrl()

        assertTrue(url.startsWith("https://www.googleapis.com/drive/v3/about?"))
        assertTrue(url.contains("fields=user%28emailAddress%2CdisplayName%2CpermissionId%29"))
        assertFalse(url.contains("access_token"))
        assertFalse(url.contains("refresh_token"))
        assertFalse(url.contains("client_secret"))
    }

    @Test
    fun publicNetworkOperationsUseProcessWideDriveSlot() {
        val source = File("src/main/java/ai/etti/clawhark/DriveUploader.kt").readText()

        assertTrue(source.contains("private val driveNetworkMutex = Mutex()"))
        assertTrue(source.contains("private suspend fun <T> withDriveNetworkSlot("))
        assertTrue(source.contains("driveNetworkMutex.withLock"))
        assertTrue(source.contains("withDriveNetworkSlot(\"test_connection\")"))
        assertTrue(source.contains("withDriveNetworkSlot(\"recording_upload\")"))
        assertTrue(source.contains("withDriveNetworkSlot(\"health_upload\")"))
        assertTrue(source.contains("withDriveNetworkSlot(\"agent_face_download\")"))
        assertTrue(source.contains("withDriveNetworkSlot(\"agent_face_file_download\")"))
        assertTrue(source.contains("withDriveNetworkSlot(\"investigation_upload\")"))
    }

    @Test
    fun uploadsStampDriveManifestIntegrityMetadataAndExposeEvidence() {
        val source = File("src/main/java/ai/etti/clawhark/DriveUploader.kt").readText()

        assertTrue(source.contains("fun manifestEvidenceBatchSnapshot()"))
        assertTrue(source.contains("clawhark_sha256"))
        assertTrue(source.contains("clawhark_remote_path"))
        assertTrue(source.contains("clawhark_remote_path_sha256"))
        assertTrue(source.contains("putDriveAppPropertyIfWithinLimit"))
        assertTrue(source.contains("agent_executor_role"))
        assertTrue(source.contains("DriveSyncManifestPolicy.decide("))
        assertTrue(source.contains("DriveManifestUploadStatus.UploadedVerified"))
        assertTrue(source.contains(").verified"))
        assertTrue(source.contains("DriveManifestKind.AudioChunk"))
        assertTrue(source.contains("DriveManifestKind.HealthBatch"))
        assertTrue(source.contains("DriveManifestKind.InvestigationLog"))
        assertTrue(source.contains("DriveManifestAccountEvidence("))
        assertTrue(source.contains("recordDriveAccountIdentityEvidence"))
    }

    @Test
    fun agentFaceDownloadsExposeManifestIntegrityEvidenceForAgentControlPlane() {
        val uploaderSource = File("src/main/java/ai/etti/clawhark/DriveUploader.kt").readText()
        val serviceSource = File("src/main/java/ai/etti/clawhark/RecordingService.kt").readText()

        assertTrue(uploaderSource.contains("agent_face_json_download"))
        assertTrue(uploaderSource.contains("agent_face_background_download"))
        assertTrue(uploaderSource.contains("DriveManifestKind.AgentFaceJson"))
        assertTrue(uploaderSource.contains("DriveManifestKind.AgentFaceBackground"))
        assertTrue(uploaderSource.contains("md5Checksum"))
        assertTrue(uploaderSource.contains("recordDownloadedBytesEvidence("))
        assertTrue(uploaderSource.contains("recordDownloadedFileEvidence("))
        assertTrue(uploaderSource.contains("remote_md5_and_size_verified"))
        assertTrue(serviceSource.contains("jsonDownloadStartedAtMs"))
        assertTrue(serviceSource.contains("operationFilter = \"agent_face_json_download\""))
        assertTrue(serviceSource.contains("backgroundDownloadStartedAtMs"))
        assertTrue(serviceSource.contains("operationFilter = \"agent_face_background_download\""))
    }

    @Test
    fun agentFaceDownloadTriesMultipleCandidatesAndSkipsInvalidPayloads() {
        val source = File("src/main/java/ai/etti/clawhark/DriveUploader.kt").readText()
        val agentFaceJsonDownloadSource = source
            .substringAfter("suspend fun downloadAgentFaceJson")
            .substringBefore("suspend fun downloadAgentFaceFile")

        assertTrue(source.contains("val candidates = searchRootControlFiles(token, folder, fileName, operation)"))
        assertTrue(source.contains("for (candidate in candidates)"))
        assertTrue(source.contains("validateDownloadedAgentFacePayload(body)"))
        assertTrue(source.contains("AgentFacePayloadDriveContract.normalizedPublishableJson"))
        assertTrue(source.contains("\"invalid_agent_face_payload\""))
        assertTrue(source.contains("\"no_valid_agent_face_json\""))
        assertFalse(agentFaceJsonDownloadSource.contains("pageSize=1"))
    }

    @Test
    fun driveFileDownloadResultClassifiesCachedBackgroundOutcomes() {
        val notModified = DriveFileDownloadResult.notModified(
            fileId = "drive-file-1",
            modifiedTime = "2026-05-27T20:09:31.589Z",
            sizeBytes = 37_381L,
            md5Checksum = "abc123"
        )

        assertTrue(notModified.successful)
        assertEquals(DriveFileDownloadStatus.NOT_MODIFIED, notModified.status)
        assertEquals("drive-file-1", notModified.fileId)
        assertEquals("2026-05-27T20:09:31.589Z", notModified.modifiedTime)
        assertEquals(37_381L, notModified.sizeBytes)
        assertEquals("abc123", notModified.md5Checksum)
        assertFalse(DriveFileDownloadResult.failed().successful)
    }

    @Test
    fun agentFaceFileDownloadUsesDriveMetadataToSkipUnchangedImages() {
        val source = File("src/main/java/ai/etti/clawhark/DriveUploader.kt").readText()

        assertTrue(source.contains("data class DriveFileDownloadResult"))
        assertTrue(source.contains("cachedFileId: String? = null"))
        assertTrue(source.contains("cachedModifiedTime: String? = null"))
        assertTrue(source.contains("fields=files(id,name,modifiedTime,size,md5Checksum)"))
        assertTrue(source.contains("DriveFileDownloadStatus.NOT_MODIFIED"))
        assertTrue(source.contains("markDiagnostic(\"agent_face_file_download\", \"not_modified\""))
    }

    @Test
    fun folderDiagnosticStageNamesOperationAndFolderRole() {
        assertEquals("folder_search_root", driveFolderDiagnosticStage("root", "search"))
        assertEquals("folder_create_day", driveFolderDiagnosticStage("day", "create"))
        assertEquals(
            "folder_create_investigation_session",
            driveFolderDiagnosticStage("Investigation Session", "create")
        )
        assertEquals("folder_unknown_unknown", driveFolderDiagnosticStage("!!!", ""))
    }

    @Test
    fun folderDiagnosticErrorKindsAreStableAndTokenFree() {
        assertEquals("root_folder_unavailable", driveFolderUnavailableErrorKind("root"))
        assertEquals("health_folder_not_found", driveFolderNotFoundErrorKind("health"))
        assertEquals("http_403", driveHttpErrorKind(403))
        assertEquals("timeout", driveExceptionErrorKind(java.net.SocketTimeoutException("slow")))
        assertEquals("connect_exception", driveExceptionErrorKind(java.net.ConnectException("offline")))
        assertEquals("dns_unresolved", driveExceptionErrorKind(java.net.UnknownHostException("www.googleapis.com")))
    }
}
