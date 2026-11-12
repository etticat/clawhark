package ai.etti.clawhark

import android.content.Context
import android.os.Build
import android.util.Log
import org.json.JSONObject
import java.io.BufferedWriter
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FileWriter
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.zip.GZIPOutputStream

/**
 * Battery-conscious persistent logger.
 *
 * Each process writes to its own active file. Checkpoints atomically seal that file into an
 * immutable gzip segment; Drive only sees sealed segments. A compact ledger records upload
 * acknowledgements, crash recovery, and quota eviction so missing evidence is never silent.
 */
object AppLog {
    private const val TAG_PREFIX = "WR"
    private const val SEGMENT_SCHEMA_VERSION = 2
    private const val MAX_SEGMENT_BYTES = 2 * 1024 * 1024L
    private const val MAX_SEGMENT_AGE_MS = 6 * 60 * 60 * 1000L
    private const val FLUSH_INTERVAL_MS = 30 * 1000L
    private const val LOCAL_SPOOL_MAX_BYTES = 64 * 1024 * 1024L
    private const val LOCAL_SPOOL_TARGET_BYTES = 56 * 1024 * 1024L
    private const val LEDGER_RETENTION_MS = 30L * 24 * 60 * 60 * 1000L
    private const val PREFS = "diagnostic_log_segments"
    private const val ACK_PREFIX = "acked_"
    private const val LEDGER_FILE = "diagnostic_ledger.jsonl"
    private const val OPEN_SUFFIX = ".open"
    private const val SEALED_SUFFIX = ".log.gz"
    private val lock = Any()
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    private val fileTimestampFormat = SimpleDateFormat("yyyyMMdd'T'HHmmss.SSS", Locale.US)

    private var appContext: Context? = null
    private var logDir: File? = null
    private var activeFile: File? = null
    private var writer: BufferedWriter? = null
    private var sessionId: String? = null
    private var sequence = 0
    private var segmentStartedAtMs = 0L
    private var segmentFirstEventAtMs = 0L
    private var segmentLastEventAtMs = 0L
    private var segmentBytes = 0L
    private var lastFlushAtMs = 0L
    private var droppedWrites = 0L
    private var previousSegmentSha256: String? = null
    private var appVersionName = "unknown"
    private var appVersionCode = 0L
    private val pendingLedgerLines = mutableListOf<String>()

    data class DiagnosticSnapshot(
        val schemaVersion: Int,
        val sessionId: String?,
        val sequence: Int,
        val activeBytes: Long,
        val pendingSegments: Int,
        val pendingBytes: Long,
        val ledgerBytes: Long,
        val droppedWrites: Long,
        val lastSegmentSha256: String?
    )

    fun init(context: Context) {
        synchronized(lock) {
            if (writer != null && logDir != null) return
            val applicationContext = context.applicationContext ?: context
            appContext = applicationContext
            val dir = File(applicationContext.filesDir, "logs").apply { mkdirs() }
            logDir = dir
            val packageInfo = runCatching {
                applicationContext.packageManager.getPackageInfo(applicationContext.packageName, 0)
            }.getOrNull()
            appVersionName = packageInfo?.versionName ?: "unknown"
            appVersionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                packageInfo?.longVersionCode ?: 0L
            } else {
                @Suppress("DEPRECATION")
                packageInfo?.versionCode?.toLong() ?: 0L
            }
            recoverOpenSegmentsLocked(dir)
            migrateLegacyLogsLocked(dir)
            pruneLedgerLocked(dir)
            sessionId = "${fileTimestampFormat.format(Date())}-${UUID.randomUUID().toString().take(8)}"
            sequence = 0
            openSegmentLocked(System.currentTimeMillis())
            writeToFileLocked(
                level = "I",
                tag = "$TAG_PREFIX.AppLog",
                msg = "logger-session-start schema=$SEGMENT_SCHEMA_VERSION pid=${android.os.Process.myPid()}",
                forceFlush = true
            )
            enforceQuotaLocked(dir)
        }
    }

    fun d(tag: String, msg: String) = log("D", tag, msg) { fullTag -> Log.d(fullTag, msg) }

    fun i(tag: String, msg: String) = log("I", tag, msg) { fullTag -> Log.i(fullTag, msg) }

    fun w(tag: String, msg: String) = log("W", tag, msg, forceFlush = true) { fullTag ->
        Log.w(fullTag, msg)
    }

    fun e(tag: String, msg: String, throwable: Throwable? = null) {
        val fullTag = "$TAG_PREFIX.$tag"
        logcat { Log.e(fullTag, msg, throwable) }
        val extra = throwable?.let {
            "\n  ${it.javaClass.simpleName}: ${it.message}\n  ${it.stackTraceToString().take(1200)}"
        } ?: ""
        synchronized(lock) {
            writeToFileLocked("E", fullTag, "$msg$extra", forceFlush = true)
        }
    }

    /** Seal the current tail and return only immutable, not-yet-acknowledged segments. */
    fun checkpointAndGetPendingSegments(reason: String): List<File> {
        synchronized(lock) {
            if (writer == null) return emptyList()
            sealActiveSegmentLocked("checkpoint:$reason")
            openSegmentLocked(System.currentTimeMillis())
            return pendingSegmentsLocked()
        }
    }

    /** Compatibility for older callers; the returned files are now immutable. */
    fun getLogFiles(): List<File> = checkpointAndGetPendingSegments("legacy-get-log-files")

    fun markSegmentUploaded(file: File, driveFileId: String?) {
        synchronized(lock) {
            val context = appContext ?: return
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(ACK_PREFIX + file.name, true)
                .apply()
            appendLedgerLocked(
                "segment_upload_verified",
                JSONObject()
                    .put("file", file.name)
                    .put("bytes", file.length())
                    .put("sha256", sha256(file))
                    .put("drive_file_id", driveFileId ?: JSONObject.NULL)
            )
            if (!file.delete()) {
                appendLedgerLocked("segment_local_delete_deferred", JSONObject().put("file", file.name))
            }
        }
    }

    fun snapshot(): DiagnosticSnapshot {
        synchronized(lock) {
            runCatching { writer?.flush() }
            val pending = pendingSegmentsLocked()
            return DiagnosticSnapshot(
                schemaVersion = SEGMENT_SCHEMA_VERSION,
                sessionId = sessionId,
                sequence = sequence,
                activeBytes = activeFile?.length() ?: segmentBytes,
                pendingSegments = pending.size,
                pendingBytes = pending.sumOf { it.length() },
                ledgerBytes = logDir?.let { File(it, LEDGER_FILE).length() } ?: 0L,
                droppedWrites = droppedWrites,
                lastSegmentSha256 = previousSegmentSha256
            )
        }
    }

    fun recordEvidence(event: String, details: JSONObject = JSONObject()) {
        synchronized(lock) {
            appendLedgerLocked(event, details)
        }
    }

    private fun log(
        level: String,
        tag: String,
        msg: String,
        forceFlush: Boolean = false,
        logcatCall: (String) -> Unit
    ) {
        val fullTag = "$TAG_PREFIX.$tag"
        logcat { logcatCall(fullTag) }
        synchronized(lock) {
            writeToFileLocked(level, fullTag, msg, forceFlush)
        }
    }

    private fun writeToFileLocked(
        level: String,
        tag: String,
        msg: String,
        forceFlush: Boolean
    ) {
        val currentWriter = writer ?: return
        val now = System.currentTimeMillis()
        try {
            if (segmentBytes >= MAX_SEGMENT_BYTES || now - segmentStartedAtMs >= MAX_SEGMENT_AGE_MS) {
                sealActiveSegmentLocked("rotation")
                openSegmentLocked(now)
            }
            val line = "${dateFormat.format(Date(now))} $level/$tag: $msg\n"
            writer?.write(line)
            segmentBytes += line.toByteArray(Charsets.UTF_8).size
            if (segmentFirstEventAtMs <= 0L) segmentFirstEventAtMs = now
            segmentLastEventAtMs = now
            if (forceFlush || now - lastFlushAtMs >= FLUSH_INTERVAL_MS) {
                writer?.flush()
                lastFlushAtMs = now
            }
        } catch (_: Exception) {
            droppedWrites++
            runCatching { currentWriter.flush() }
        }
    }

    private fun openSegmentLocked(now: Long) {
        val dir = logDir ?: return
        val currentSessionId = sessionId ?: return
        sequence++
        segmentStartedAtMs = now
        segmentFirstEventAtMs = 0L
        segmentLastEventAtMs = 0L
        segmentBytes = 0L
        lastFlushAtMs = now
        val name = "clawhark_${currentSessionId}_p${android.os.Process.myPid()}_s${sequence.toString().padStart(4, '0')}$OPEN_SUFFIX"
        val file = File(dir, name)
        activeFile = file
        writer = BufferedWriter(FileWriter(file, true), 32 * 1024)
        val header = JSONObject()
            .put("type", "segment_header")
            .put("schema_version", SEGMENT_SCHEMA_VERSION)
            .put("session_id", currentSessionId)
            .put("process_id", android.os.Process.myPid())
            .put("sequence", sequence)
            .put("started_at_ms", now)
            .put("app_version_name", appVersionName)
            .put("app_version_code", appVersionCode)
            .put("device_model", Build.MODEL)
            .put("device", Build.DEVICE)
            .put("sdk_int", Build.VERSION.SDK_INT)
            .put("previous_segment_sha256", previousSegmentSha256 ?: JSONObject.NULL)
        val line = "# CLAWHARK_SEGMENT ${header}\n"
        writer?.write(line)
        segmentBytes = line.toByteArray(Charsets.UTF_8).size.toLong()
        if (pendingLedgerLines.isNotEmpty()) {
            pendingLedgerLines.forEach { ledgerLine ->
                val embedded = "# CLAWHARK_LEDGER $ledgerLine\n"
                writer?.write(embedded)
                segmentBytes += embedded.toByteArray(Charsets.UTF_8).size
            }
            pendingLedgerLines.clear()
        }
        writer?.flush()
    }

    private fun sealActiveSegmentLocked(reason: String): File? {
        val file = activeFile ?: return null
        val currentWriter = writer ?: return null
        return try {
            currentWriter.flush()
            val contentSha = sha256(file)
            val footer = JSONObject()
                .put("type", "segment_footer")
                .put("schema_version", SEGMENT_SCHEMA_VERSION)
                .put("session_id", sessionId)
                .put("process_id", android.os.Process.myPid())
                .put("sequence", sequence)
                .put("first_event_at_ms", segmentFirstEventAtMs)
                .put("last_event_at_ms", segmentLastEventAtMs)
                .put("sealed_at_ms", System.currentTimeMillis())
                .put("reason", reason)
                .put("content_sha256", contentSha)
                .put("dropped_writes", droppedWrites)
            currentWriter.write("# CLAWHARK_SEGMENT ${footer}\n")
            currentWriter.flush()
            currentWriter.close()
            writer = null
            activeFile = null

            val gzipFile = File(file.parentFile, file.name.removeSuffix(OPEN_SUFFIX) + SEALED_SUFFIX)
            gzip(file, gzipFile)
            val segmentSha = sha256(gzipFile)
            previousSegmentSha256 = segmentSha
            appendLedgerLocked(
                "segment_sealed",
                JSONObject()
                    .put("file", gzipFile.name)
                    .put("bytes", gzipFile.length())
                    .put("sha256", segmentSha)
                    .put("content_sha256", contentSha)
                    .put("first_event_at_ms", segmentFirstEventAtMs)
                    .put("last_event_at_ms", segmentLastEventAtMs)
                    .put("reason", reason)
            )
            file.delete()
            logDir?.let(::enforceQuotaLocked)
            gzipFile
        } catch (e: Exception) {
            droppedWrites++
            runCatching { currentWriter.close() }
            writer = null
            activeFile = null
            logcat { Log.e("$TAG_PREFIX.AppLog", "Failed sealing diagnostic segment", e) }
            null
        }
    }

    private fun recoverOpenSegmentsLocked(dir: File) {
        dir.listFiles { file -> file.name.endsWith(OPEN_SUFFIX) }
            ?.sortedBy { it.lastModified() }
            ?.forEach { open ->
                runCatching {
                    FileWriter(open, true).use { recovered ->
                        recovered.write(
                            "# CLAWHARK_SEGMENT ${JSONObject().put("type", "crash_recovery_footer").put("recovered_at_ms", System.currentTimeMillis())}\n"
                        )
                    }
                    val target = File(dir, open.name.removeSuffix(OPEN_SUFFIX) + "_recovered$SEALED_SUFFIX")
                    gzip(open, target)
                    appendLedgerLocked(
                        "segment_crash_recovered",
                        JSONObject()
                            .put("file", target.name)
                            .put("bytes", target.length())
                            .put("sha256", sha256(target))
                    )
                    open.delete()
                }.onFailure {
                    appendLedgerLocked(
                        "segment_crash_recovery_failed",
                        JSONObject().put("file", open.name).put("error", it.javaClass.simpleName)
                    )
                }
            }
    }

    private fun migrateLegacyLogsLocked(dir: File) {
        listOf("clawhark.old.log", "clawhark.log").forEach { name ->
            val source = File(dir, name)
            if (!source.isFile || source.length() <= 0L) return@forEach
            runCatching {
                val target = File(
                    dir,
                    "legacy_${fileTimestampFormat.format(Date(source.lastModified()))}_${name.removeSuffix(".log")}$SEALED_SUFFIX"
                )
                if (!target.exists()) gzip(source, target)
                appendLedgerLocked(
                    "legacy_log_migrated",
                    JSONObject()
                        .put("source", name)
                        .put("file", target.name)
                        .put("bytes", target.length())
                        .put("sha256", sha256(target))
                )
                source.delete()
            }.onFailure {
                appendLedgerLocked(
                    "legacy_log_migration_failed",
                    JSONObject().put("source", name).put("error", it.javaClass.simpleName)
                )
            }
        }
    }

    private fun pendingSegmentsLocked(): List<File> {
        val dir = logDir ?: return emptyList()
        val prefs = appContext?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return dir.listFiles { file -> file.isFile && file.name.endsWith(SEALED_SUFFIX) }
            ?.filterNot { prefs?.getBoolean(ACK_PREFIX + it.name, false) == true }
            ?.sortedBy { it.lastModified() }
            .orEmpty()
    }

    private fun enforceQuotaLocked(dir: File) {
        val segments = dir.listFiles { file -> file.isFile && file.name.endsWith(SEALED_SUFFIX) }
            ?.sortedBy { it.lastModified() }
            .orEmpty()
            .toMutableList()
        var total = segments.sumOf { it.length() }
        if (total <= LOCAL_SPOOL_MAX_BYTES) return
        while (total > LOCAL_SPOOL_TARGET_BYTES && segments.size > 1) {
            val victim = segments.removeAt(0)
            val bytes = victim.length()
            val hash = runCatching { sha256(victim) }.getOrDefault("unavailable")
            appendLedgerLocked(
                "segment_evicted_for_quota",
                JSONObject()
                    .put("file", victim.name)
                    .put("bytes", bytes)
                    .put("sha256", hash)
                    .put("reason", "local_spool_over_64mb")
            )
            if (victim.delete()) total -= bytes else break
        }
    }

    private fun appendLedgerLocked(event: String, details: JSONObject) {
        val dir = logDir ?: return
        runCatching {
            val row = JSONObject()
                .put("schema_version", SEGMENT_SCHEMA_VERSION)
                .put("timestamp_ms", System.currentTimeMillis())
                .put("event", event)
                .put("session_id", sessionId ?: JSONObject.NULL)
                .put("process_id", android.os.Process.myPid())
                .put("details", details)
            val line = row.toString()
            FileWriter(File(dir, LEDGER_FILE), true).use { it.write(line + "\n") }
            val activeWriter = writer
            if (activeWriter != null) {
                val embedded = "# CLAWHARK_LEDGER $line\n"
                activeWriter.write(embedded)
                activeWriter.flush()
                segmentBytes += embedded.toByteArray(Charsets.UTF_8).size
            } else {
                pendingLedgerLines += line
            }
        }
    }

    private fun pruneLedgerLocked(dir: File) {
        val ledger = File(dir, LEDGER_FILE)
        if (!ledger.isFile || ledger.length() < 512 * 1024L) return
        runCatching {
            val cutoff = System.currentTimeMillis() - LEDGER_RETENTION_MS
            val retained = ledger.readLines().filter { line ->
                runCatching { JSONObject(line).optLong("timestamp_ms", Long.MAX_VALUE) >= cutoff }.getOrDefault(true)
            }
            val temp = File(dir, "$LEDGER_FILE.tmp")
            temp.bufferedWriter().use { output -> retained.forEach { output.appendLine(it) } }
            if (!temp.renameTo(ledger)) {
                temp.copyTo(ledger, overwrite = true)
                temp.delete()
            }
        }
    }

    private fun gzip(source: File, target: File) {
        val temp = File(target.parentFile, target.name + ".tmp")
        FileInputStream(source).use { input ->
            GZIPOutputStream(FileOutputStream(temp)).use { output -> input.copyTo(output, 32 * 1024) }
        }
        if (!temp.renameTo(target)) {
            temp.copyTo(target, overwrite = true)
            temp.delete()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private inline fun logcat(call: () -> Unit) {
        try {
            call()
        } catch (_: RuntimeException) {
            // JVM unit tests run with android.util.Log unmocked; file logging still works.
        }
    }
}
