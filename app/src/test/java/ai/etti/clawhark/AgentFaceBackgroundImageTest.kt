package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.json.JSONObject
import java.nio.file.Files

class AgentFaceBackgroundImageTest {
    @Test
    fun normalizedDriveFileNameAcceptsOnlyLocalDriveImageNames() {
        assertEquals(
            "pineapple.png",
            AgentFaceBackgroundImage.normalizedDriveFileName(" pineapple.png ")
        )
        assertEquals(
            "agent face.jpg",
            AgentFaceBackgroundImage.normalizedDriveFileName("agent face.jpg")
        )
        assertEquals(
            "watch.JPEG",
            AgentFaceBackgroundImage.normalizedDriveFileName("watch.JPEG")
        )
    }

    @Test
    fun normalizedDriveFileNameRejectsPathsAndUnsupportedTypes() {
        assertNull(AgentFaceBackgroundImage.normalizedDriveFileName("../pineapple.png"))
        assertNull(AgentFaceBackgroundImage.normalizedDriveFileName("folder/pineapple.png"))
        assertNull(AgentFaceBackgroundImage.normalizedDriveFileName("pineapple.gif"))
        assertNull(AgentFaceBackgroundImage.normalizedDriveFileName("https://example.com/pineapple.png"))
        assertNull(AgentFaceBackgroundImage.normalizedDriveFileName("pineapple.png?raw=1"))
    }

    @Test
    fun cachedMetadataForRequestRequiresMatchingUsableImageAndDriveVersion() {
        val metadata = AgentFaceBackgroundCacheMetadata(
            driveFileName = "pineapple.png",
            driveFileId = "drive-file-1",
            driveModifiedTime = "2026-05-27T20:09:31.589Z"
        )

        assertEquals(
            metadata,
            AgentFaceBackgroundImage.cachedMetadataForRequest(
                metadata = metadata,
                requestedName = "pineapple.png",
                existingImageUsable = true
            )
        )
        assertNull(
            AgentFaceBackgroundImage.cachedMetadataForRequest(
                metadata = metadata,
                requestedName = "pineapple.png",
                existingImageUsable = false
            )
        )
        assertNull(
            AgentFaceBackgroundImage.cachedMetadataForRequest(
                metadata = metadata.copy(driveFileId = null),
                requestedName = "pineapple.png",
                existingImageUsable = true
            )
        )
        assertNull(
            AgentFaceBackgroundImage.cachedMetadataForRequest(
                metadata = metadata.copy(driveModifiedTime = null),
                requestedName = "pineapple.png",
                existingImageUsable = true
            )
        )
        assertNull(
            AgentFaceBackgroundImage.cachedMetadataForRequest(
                metadata = metadata,
                requestedName = "agent_face_background.png",
                existingImageUsable = true
            )
        )
    }

    @Test
    fun cachedMetadataReadsSafeDriveImageMetadata() {
        val root = Files.createTempDirectory("agent-face-background").toFile()
        try {
            val metadataFile = AgentFaceBackgroundImage.metadataDestination(root)
            metadataFile.parentFile?.mkdirs()
            metadataFile.writeText(
                JSONObject()
                    .put("drive_file_name", "pineapple.png")
                    .put("drive_file_id", "drive-file-1")
                    .put("drive_modified_time", "2026-05-27T20:09:31.589Z")
                    .toString()
            )

            val metadata = AgentFaceBackgroundImage.readCachedMetadata(root)

            assertEquals("pineapple.png", metadata?.driveFileName)
            assertEquals("drive-file-1", metadata?.driveFileId)
            assertEquals("2026-05-27T20:09:31.589Z", metadata?.driveModifiedTime)

            metadataFile.writeText(
                JSONObject()
                    .put("drive_file_name", "../pineapple.png")
                    .put("drive_file_id", "drive-file-1")
                    .put("drive_modified_time", "2026-05-27T20:09:31.589Z")
                    .toString()
            )
            assertNull(AgentFaceBackgroundImage.readCachedMetadata(root))
        } finally {
            root.deleteRecursively()
        }
    }
}
