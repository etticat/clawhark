package ai.etti.clawhark.companion

import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Persistent diagnostic log for the phone app, so a problem can be investigated after the
 * fact (logcat alone is a small ring buffer that is gone within hours).
 *
 * One plain-text file per day in `files/logs/`, kept on the device only: nothing is
 * uploaded. Collect with `scripts/pull_device_logs.sh`. Callers must never pass tokens,
 * client secrets or audio content; pass outcomes and error text.
 */
object PhoneLog {
    private const val TAG_PREFIX = "CH."
    private const val KEEP_DAYS = 14
    private const val MAX_TOTAL_BYTES = 8L * 1024 * 1024
    private const val MAX_LINE_CHARS = 4_000

    private val writerThread = Executors.newSingleThreadExecutor { Thread(it, "clawhark-phone-log").apply { isDaemon = true } }
    private val lineTime = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    private val fileDay = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    @Volatile private var dir: File? = null

    fun init(context: Context) {
        if (dir != null) return
        val logDir = File(context.applicationContext.filesDir, "logs").apply { mkdirs() }
        dir = logDir
        installCrashHandler()
        writerThread.execute { prune(logDir) }
        val version = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).let { "${it.versionName} (${androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(it)})" }
        }.getOrDefault("unknown")
        i(
            "App",
            "process start pid=${android.os.Process.myPid()} version=$version debug=${BuildConfig.DEBUG} " +
                "device=${Build.MANUFACTURER} ${Build.MODEL} sdk=${Build.VERSION.SDK_INT}"
        )
    }

    fun i(tag: String, message: String) {
        Log.i(TAG_PREFIX + tag, message)
        write("I", tag, message, null, sync = false)
    }

    fun w(tag: String, message: String, error: Throwable? = null) {
        Log.w(TAG_PREFIX + tag, message, error)
        write("W", tag, message, error, sync = false)
    }

    fun e(tag: String, message: String, error: Throwable? = null) {
        Log.e(TAG_PREFIX + tag, message, error)
        write("E", tag, message, error, sync = false)
    }

    private fun write(level: String, tag: String, message: String, error: Throwable?, sync: Boolean) {
        val logDir = dir ?: return
        val now = Date()
        val text = buildString {
            append(message.take(MAX_LINE_CHARS))
            if (error != null) {
                append('\n')
                append(StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString().trimEnd())
            }
        }
        val task = Runnable {
            runCatching {
                val (stamp, day) = synchronized(lineTime) { lineTime.format(now) to fileDay.format(now) }
                File(logDir, "phone_$day.log").appendText("$stamp $level/$tag: $text\n")
            }
        }
        // A crash must reach disk before the process dies; everything else stays off the caller's thread.
        if (sync) runCatching { writerThread.submit(task).get() } else writerThread.execute(task)
    }

    private fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            write("E", "Crash", "uncaught exception on thread ${thread.name}", error, sync = true)
            previous?.uncaughtException(thread, error)
        }
    }

    private fun prune(logDir: File) {
        val files = logDir.listFiles { f -> f.name.startsWith("phone_") && f.name.endsWith(".log") }
            ?.sortedByDescending { it.name } ?: return
        var total = 0L
        files.forEachIndexed { index, file ->
            total += file.length()
            // Always keep today's file, whatever its size.
            if (index > 0 && (index >= KEEP_DAYS || total > MAX_TOTAL_BYTES)) file.delete()
        }
    }
}
