package ai.etti.clawhark

import ai.etti.clawhark.link.RelayLink
import ai.etti.clawhark.link.WatchLink
import android.content.Context
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.Wearable
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

/** Pure timing rules for the relay, kept apart from Android so they can be unit tested. */
internal object PhoneRelayPolicy {
    /** On battery, hand over at most this many files per pass; the rest wait their turn. */
    const val MAX_FILES_PER_PASS_ON_BATTERY = 1
    const val MIN_PASS_INTERVAL_MS = 10 * 60_000L

    /** While charging there is nothing to protect: clear the backlog. */
    const val MIN_PASS_INTERVAL_CHARGING_MS = 60_000L

    private const val CONFIRM_BASE_MS = 3 * 60_000L
    private const val CONFIRM_PER_MB_MS = 4_000L
    private const val CONFIRM_MAX_MS = 15 * 60_000L

    /** How long to wait for the phone to compress and upload before giving up for now. */
    fun confirmTimeoutMs(sizeBytes: Long): Long =
        (CONFIRM_BASE_MS + (sizeBytes / (1024 * 1024)) * CONFIRM_PER_MB_MS).coerceAtMost(CONFIRM_MAX_MS)

    /** On battery only fresh recordings go over the radio; an old backlog waits for the charger. */
    const val BATTERY_MAX_AGE_MS = 2 * 60 * 60_000L

    /** After a failed hand-off, leave that file alone for a while and move on to others. */
    const val RETRY_AFTER_FAILURE_MS = 60 * 60_000L

    fun eligible(nowMs: Long, fileModifiedMs: Long, charging: Boolean, retryNotBeforeMs: Long): Boolean =
        nowMs >= retryNotBeforeMs && (charging || nowMs - fileModifiedMs <= BATTERY_MAX_AGE_MS)

    fun filesAllowed(charging: Boolean): Int = if (charging) Int.MAX_VALUE else MAX_FILES_PER_PASS_ON_BATTERY

    fun passDue(nowMs: Long, lastPassMs: Long, charging: Boolean): Boolean =
        nowMs - lastPassMs >= if (charging) MIN_PASS_INTERVAL_CHARGING_MS else MIN_PASS_INTERVAL_MS

    /**
     * The only condition under which the watch may delete its copy: the phone names this
     * exact file (same name, size and SHA-256 were sent in the query) as uploaded.
     */
    fun mayDelete(status: RelayLink.Status?): Boolean = status?.state == RelayLink.State.Uploaded
}

/**
 * Hands finished recordings to the phone companion over the Wear Data Layer so the watch
 * never has to compress audio or wake Wi-Fi for them. Blocking Play-services calls are
 * made with Tasks.await, so every method here must run off the main thread.
 */
internal class PhoneRelay(context: Context) {
    private val appContext = context.applicationContext

    /** A nearby phone running the companion, or null. "Nearby" means a direct Bluetooth hop. */
    fun nearbyPhone(): String? = runCatching {
        Tasks.await(
            Wearable.getCapabilityClient(appContext)
                .getCapability(WatchLink.CAPABILITY_PHONE, CapabilityClient.FILTER_REACHABLE),
            CALL_TIMEOUT_S, TimeUnit.SECONDS
        ).nodes.firstOrNull { it.isNearby }?.id
    }.getOrNull()

    /**
     * A nearby phone that can actually finish the job: companion installed, in Bluetooth
     * range, and linked to Drive. Null means "use the watch's own Drive upload".
     */
    fun readyPhone(): String? {
        val node = nearbyPhone() ?: return null
        return node.takeIf { query(it, PROBE)?.phoneCanUpload == true }
    }

    fun query(node: String, ref: RelayLink.FileRef): RelayLink.Status? = runCatching {
        RelayLink.Status.decode(
            Tasks.await(
                Wearable.getMessageClient(appContext).sendRequest(node, RelayLink.QUERY_PATH, ref.encode()),
                CALL_TIMEOUT_S, TimeUnit.SECONDS
            )
        )
    }.getOrNull()

    /**
     * True only when the phone confirms this exact file is verified in Drive. False means
     * "keep the file": phone out of range, no Drive on the phone, timed out, or failed.
     */
    suspend fun relayVerified(node: String, file: File, progress: (String) -> Unit = {}): Boolean {
        if (!RelayLink.isRelayableName(file.name) || !file.exists()) return false
        val ref = RelayLink.FileRef(file.name, file.length(), sha256(file))
        var status = query(node, ref) ?: return false
        if (PhoneRelayPolicy.mayDelete(status)) return true
        if (!status.phoneCanUpload) {
            AppLog.i(TAG, "Phone has no Drive connection; not relaying ${file.name}")
            return false
        }
        if (status.state == RelayLink.State.Failed) {
            // The phone already tried this exact file and could not use it. Do not spend
            // radio resending it; the watch's own Drive path will deal with it.
            AppLog.w(TAG, "Phone previously failed on ${file.name}: ${status.detail}")
            return false
        }
        if (status.state == RelayLink.State.Unknown) {
            progress("Sending ${file.name} to phone")
            val startedAt = System.currentTimeMillis()
            val startOffset = status.receivedBytes.coerceIn(0L, ref.sizeBytes)
            if (!sendSegments(node, file, ref, status.receivedBytes)) {
                AppLog.w(TAG, "Sending ${file.name} to the phone did not finish; keeping it on the watch")
                return false
            }
            val seconds = (System.currentTimeMillis() - startedAt) / 1000.0
            val sentKb = (ref.sizeBytes - startOffset) / 1024.0
            AppLog.i(
                TAG,
                "Sent ${file.name} to phone: ${"%.0f".format(sentKb)}KB in ${"%.1f".format(seconds)}s " +
                    "(${"%.0f".format(sentKb / seconds.coerceAtLeast(0.1))}KB/s" +
                    (if (startOffset > 0) ", resumed at ${startOffset / 1024}KB" else "") + ")"
            )
        }
        progress("Phone is uploading ${file.name}")
        val deadline = System.currentTimeMillis() + PhoneRelayPolicy.confirmTimeoutMs(file.length())
        while (System.currentTimeMillis() < deadline) {
            currentCoroutineContext().ensureActive()
            delay(CONFIRM_POLL_MS)
            status = query(node, ref) ?: continue
            if (PhoneRelayPolicy.mayDelete(status)) return true
            if (status.state == RelayLink.State.Failed) {
                AppLog.w(TAG, "Phone could not process ${file.name}: ${status.detail}")
                return false
            }
            if (status.state == RelayLink.State.Unknown) {
                // The phone lost its copy (process killed mid-transfer). Next pass resends.
                AppLog.w(TAG, "Phone no longer has ${file.name}; will resend later")
                return false
            }
        }
        AppLog.w(TAG, "Phone did not confirm ${file.name} in time; keeping it on the watch")
        return false
    }

    /**
     * Sends the file one segment at a time, asking the phone after each how much it holds.
     * The phone's answer is the only source of truth for where to continue, so a dropped
     * channel, a killed phone process or a watch restart all resume instead of restarting.
     */
    private suspend fun sendSegments(node: String, file: File, ref: RelayLink.FileRef, alreadyReceived: Long): Boolean {
        var offset = alreadyReceived.coerceIn(0L, ref.sizeBytes)
        if (offset >= ref.sizeBytes) offset = 0L // a complete but unconfirmed copy: start clean
        var stalls = 0
        while (offset < ref.sizeBytes) {
            currentCoroutineContext().ensureActive()
            val length = minOf(RelayLink.SEGMENT_BYTES.toLong(), ref.sizeBytes - offset).toInt()
            val sent = sendSegment(node, file, RelayLink.Segment(ref, offset), length)
            val status = query(node, ref)
            if (status == null) {
                if (++stalls > MAX_STALLS) return false
                delay(STALL_PAUSE_MS)
                continue
            }
            if (status.state == RelayLink.State.Stored || status.state == RelayLink.State.Uploaded) return true
            if (status.state == RelayLink.State.Failed) return false
            val held = status.receivedBytes.coerceIn(0L, ref.sizeBytes)
            if (held <= offset || !sent) {
                // No progress on this round. Resume from wherever the phone really is.
                if (++stalls > MAX_STALLS) return false
                delay(STALL_PAUSE_MS)
            } else {
                stalls = 0
            }
            // Finished sending but not "stored": the phone's checksum did not match. Start over once.
            offset = if (held >= ref.sizeBytes) 0L else held
        }
        return query(node, ref)?.state.let { it == RelayLink.State.Stored || it == RelayLink.State.Uploaded }
    }

    private fun sendSegment(node: String, file: File, segment: RelayLink.Segment, length: Int): Boolean {
        val channels = Wearable.getChannelClient(appContext)
        val channel = runCatching {
            Tasks.await(channels.openChannel(node, segment.channelPath()), CALL_TIMEOUT_S, TimeUnit.SECONDS)
        }.getOrNull() ?: return false
        return try {
            Tasks.await(channels.getOutputStream(channel), CALL_TIMEOUT_S, TimeUnit.SECONDS).use { output ->
                java.io.RandomAccessFile(file, "r").use { input ->
                    input.seek(segment.offset)
                    val buffer = ByteArray(64 * 1024)
                    var remaining = length
                    while (remaining > 0) {
                        val read = input.read(buffer, 0, minOf(buffer.size, remaining))
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        remaining -= read
                    }
                    output.flush()
                }
            }
            true
        } catch (e: Exception) {
            AppLog.w(TAG, "Relay segment at ${segment.offset / 1024}KB failed: ${e.message}")
            false
        } finally {
            runCatching { Tasks.await(channels.close(channel), CALL_TIMEOUT_S, TimeUnit.SECONDS) }
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val TAG = "PhoneRelay"
        const val CALL_TIMEOUT_S = 20L
        const val CONFIRM_POLL_MS = 5_000L
        const val MAX_STALLS = 4
        const val STALL_PAUSE_MS = 3_000L

        /** A well-formed reference to a file that does not exist, used only to ask "can you upload?". */
        val PROBE = RelayLink.FileRef("chunk_0000-00-00_00-00-00_probe.m4a", 1, "0".repeat(64))
    }
}
