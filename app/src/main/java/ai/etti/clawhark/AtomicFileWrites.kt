package ai.etti.clawhark

import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

internal fun File.writeTextAtomically(text: String) {
    parentFile?.mkdirs()
    val tempFile = File(parentFile ?: File("."), "$name.tmp.${Thread.currentThread().id}.${System.nanoTime()}")
    try {
        tempFile.writeText(text)
        try {
            Files.move(
                tempFile.toPath(),
                toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(tempFile.toPath(), toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    } finally {
        if (tempFile.exists()) tempFile.delete()
    }
}
