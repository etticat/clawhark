package ai.etti.clawhark

import java.io.File
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

/** Drains a fixed capture boundary; a verified upload is the only deletion authority. */
internal object ManualRecordingDrain {
    private val timestamp = Regex("^chunk_(\\d{4}-\\d{2}-\\d{2}_\\d{2}-\\d{2}-\\d{2}(?:_\\d{3})?)(?=[_.])")

    fun timestampOf(file: File): String? = timestamp.find(file.name)?.groupValues?.get(1)

    fun includes(file: File, through: String): Boolean =
        (file.extension.equals("wav", true) || file.extension.equals("m4a", true)) &&
            timestampOf(file)?.let { it <= through } == true

    suspend fun run(
        through: String,
        pending: () -> List<File>,
        finalizing: () -> Boolean,
        prepare: suspend (File) -> File?,
        uploadVerified: suspend (File) -> Boolean,
        waitForCapture: suspend () -> Unit = { delay(250) }
    ): Boolean {
        val skipped = mutableSetOf<String>()
        while (true) {
            currentCoroutineContext().ensureActive()
            // Capture/encoding may still be about to publish the final requested chunk.
            if (finalizing()) {
                waitForCapture()
                continue
            }
            val source = pending().filter { includes(it, through) && it.exists() && it.absolutePath !in skipped }
                .maxByOrNull { it.name } ?: return skipped.isEmpty()
            val ready = prepare(source)
            if (ready == null) {
                skipped += source.absolutePath
                continue
            }
            currentCoroutineContext().ensureActive()
            if (!uploadVerified(ready)) return false
            currentCoroutineContext().ensureActive()
            if (ready.exists() && !ready.delete()) return false
        }
    }
}
