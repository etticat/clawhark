package ai.etti.clawhark

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ManualRecordingDrainTest {
    private fun withFiles(block: (File) -> Unit) {
        val dir = Files.createTempDirectory("manual-upload").toFile()
        try { block(dir) } finally { dir.deleteRecursively() }
    }

    @Test fun drainsBeyondRoutineCapAndLeavesNewerCaptureAlone() = withFiles { dir ->
        repeat(12) { File(dir, "chunk_2026-09-24_10-%02d-00.m4a".format(it)).writeText("audio") }
        val newer = File(dir, "chunk_2026-09-25_10-00-00_capture_1.wav").apply { writeText("live") }
        val uploaded = mutableListOf<String>()
        val complete = runBlocking {
            ManualRecordingDrain.run("2026-09-24_11-00-00", { dir.listFiles()!!.toList() },
                { false }, { it }, { uploaded += it.name; true })
        }
        assertTrue(complete)
        assertEquals(12, uploaded.size)
        assertEquals("chunk_2026-09-24_10-11-00.m4a", uploaded.first())
        assertEquals(listOf(newer), dir.listFiles()!!.toList())
    }

    @Test fun sameSecondSuccessorIsNotPartOfTheRequest() = withFiles { dir ->
        val requested = File(dir, "chunk_2026-09-24_11-00-00_100.m4a").apply { writeText("requested") }
        val successor = File(dir, "chunk_2026-09-24_11-00-00_201_capture_2.wav").apply { writeText("live") }
        assertTrue(runBlocking {
            ManualRecordingDrain.run("2026-09-24_11-00-00_200", { dir.listFiles()!!.toList() },
                { false }, { it }, { true })
        })
        assertFalse(requested.exists())
        assertEquals("live", successor.readText())
    }

    @Test fun unreadableFileDoesNotBlockOtherRecordings() = withFiles { dir ->
        val broken = File(dir, "chunk_2026-09-24_11-00-00.m4a").apply { writeText("broken") }
        val older = File(dir, "chunk_2026-09-24_10-00-00.m4a").apply { writeText("audio") }
        assertFalse(runBlocking {
            ManualRecordingDrain.run("2026-09-24_12-00-00", { dir.listFiles()!!.toList() },
                { false }, { it.takeUnless { it == broken } }, { true })
        })
        assertEquals("broken", broken.readText())
        assertFalse(older.exists())
    }

    @Test fun failedUploadRetainsAudioAndRetryFinishes() = withFiles { dir ->
        val file = File(dir, "chunk_2026-09-24_10-00-00.m4a").apply { writeText("audio") }
        assertFalse(runBlocking {
            ManualRecordingDrain.run("2026-09-24_11-00-00", { dir.listFiles()!!.toList() },
                { false }, { it }, { false })
        })
        assertEquals("audio", file.readText())
        assertTrue(runBlocking {
            ManualRecordingDrain.run("2026-09-24_11-00-00", { dir.listFiles()!!.toList() },
                { false }, { it }, { true })
        })
        assertFalse(file.exists())
    }

    @Test fun cancellationNeverDeletesUnverifiedAudio() = withFiles { dir ->
        val file = File(dir, "chunk_2026-09-24_10-00-00.m4a").apply { writeText("audio") }
        try {
            runBlocking {
                ManualRecordingDrain.run("2026-09-24_11-00-00", { listOf(file) },
                    { false }, { it }, { throw CancellationException("service stopped") })
            }
            fail("Must propagate cancellation")
        } catch (_: CancellationException) { }
        assertEquals("audio", file.readText())
    }

    @Test fun waitsForFinalChunkBeforeReportingSuccess() = withFiles { dir ->
        var finalizing = true
        val file = File(dir, "chunk_2026-09-24_10-00-00_capture_1.wav")
        var waited = false
        assertTrue(runBlocking {
            ManualRecordingDrain.run("2026-09-24_11-00-00", { dir.listFiles()!!.toList() },
                { finalizing }, { it }, { true }, waitForCapture = {
                    waited = true
                    file.writeText("final PCM")
                    finalizing = false
                })
        })
        assertTrue(waited)
        assertFalse(file.exists())
    }

    @Test fun unavailablePreparationKeepsRawSnapshotForRetry() = withFiles { dir ->
        val file = File(dir, "chunk_2026-09-24_10-00-00_capture_1.wav").apply { writeText("PCM") }
        assertFalse(runBlocking {
            ManualRecordingDrain.run("2026-09-24_11-00-00", { listOf(file) },
                { false }, { null }, { fail("Must not upload invalid file"); true })
        })
        assertEquals("PCM", file.readText())
    }
}
