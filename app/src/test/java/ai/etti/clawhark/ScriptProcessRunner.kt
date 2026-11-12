package ai.etti.clawhark

import org.junit.Assert.assertTrue
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

internal data class ScriptProcessResult(
    val exitCode: Int,
    val output: String
)

internal object ScriptProcessRunner {
    fun run(
        description: String,
        timeoutSeconds: Long,
        command: List<String>,
        workingDirectory: File = File(".."),
        outputFile: File = Files.createTempFile("agent-script-process", ".log").toFile(),
        deleteOutput: Boolean = true,
        configure: ProcessBuilder.() -> Unit = {}
    ): ScriptProcessResult {
        try {
            val process = ProcessBuilder(command)
                .directory(workingDirectory)
                .redirectErrorStream(true)
                .redirectOutput(outputFile)
                .apply(configure)
                .start()
            if (!awaitProcessExit(process, timeoutSeconds)) {
                process.destroyForcibly()
                awaitProcessExit(process, 5)
                assertTrue(
                    "$description did not finish\n" + outputFile.readText(),
                    false
                )
            }
            return ScriptProcessResult(
                exitCode = process.exitValue(),
                output = outputFile.readText()
            )
        } finally {
            if (deleteOutput) outputFile.delete()
        }
    }

    private fun awaitProcessExit(process: Process, timeoutSeconds: Long): Boolean {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds)
        while (process.isAlive) {
            if (System.nanoTime() >= deadline) return false
            Thread.sleep(25)
        }
        return true
    }
}
