package ai.etti.clawhark.companion.relay

import ai.etti.clawhark.companion.PhoneLog
import ai.etti.clawhark.companion.data.DriveAuth
import ai.etti.clawhark.link.RelayLink
import ai.etti.clawhark.link.WatchLink
import ai.etti.clawhark.link.WatchReply
import ai.etti.clawhark.link.WatchRequest
import android.content.Context
import android.os.PowerManager
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.ChannelClient
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Receives recordings the watch hands over and answers its questions about them.
 * The Data Layer only delivers from the same app signed with the same key on a paired
 * device, and only recorder file names are accepted, each into private app storage.
 */
class WatchRelayService : WearableListenerService() {

    override fun onRequest(nodeId: String, path: String, request: ByteArray): Task<ByteArray>? {
        if (path != RelayLink.QUERY_PATH) return null
        val ref = RelayLink.FileRef.decode(request)
        val canUpload = DriveAuth(applicationContext).isLinked
        // The watch is asking us to upload but this phone has no Drive link yet. Borrow the
        // watch's, in the background, so this works without anyone opening the app.
        if (!canUpload) adoptWatchDriveLink(nodeId)
        val status = if (ref == null) {
            RelayLink.Status(RelayLink.State.Unknown, canUpload, "bad_request")
        } else {
            val store = RelayStore(applicationContext)
            val state = store.status(ref)
            // A stored file that nobody is working on (worker killed, Drive just linked) gets a push.
            if (state == RelayLink.State.Stored) RelayWorker.kick(applicationContext)
            val held = if (state == RelayLink.State.Unknown) store.partFor(ref.name).takeIf { it.isFile }?.length() ?: 0L else 0L
            RelayLink.Status(state, canUpload, store.entry(ref.sha256)?.detail, receivedBytes = held)
        }
        return Tasks.forResult(status.encode())
    }

    private fun adoptWatchDriveLink(nodeId: String) {
        if (!adopting.compareAndSet(false, true)) return
        Thread({
            try {
                val reply = WatchReply.decode(
                    Tasks.await(
                        Wearable.getMessageClient(applicationContext)
                            .sendRequest(nodeId, WatchLink.RPC_PATH, WatchRequest.ShareDrive.encode()),
                        20, TimeUnit.SECONDS
                    )
                )
                val shared = reply?.drive
                if (shared == null) {
                    PhoneLog.w(TAG, "the watch did not share a Drive link (it may not be linked either)")
                } else {
                    DriveAuth(applicationContext).adoptFromWatch(shared.refreshToken, shared.clientId, shared.clientSecret)
                    PhoneLog.i(TAG, "adopted the watch's Drive link so this phone can upload for it")
                    RelayWorker.kick(applicationContext)
                }
            } catch (e: Exception) {
                PhoneLog.w(TAG, "asking the watch for its Drive link failed: ${e.javaClass.simpleName}")
            } finally {
                adopting.set(false)
            }
        }, "clawhark-adopt-drive").start()
    }

    override fun onChannelOpened(channel: ChannelClient.Channel) {
        val segment = RelayLink.Segment.fromChannelPath(channel.path)
        val client = Wearable.getChannelClient(applicationContext)
        if (segment == null) {
            PhoneLog.w(TAG, "refused channel with unexpected path")
            client.close(channel)
            return
        }
        val name = segment.file.name
        val wakeLock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ClawHark:WatchRelay")
            .apply { acquire(2 * 60_000L) }
        val store = RelayStore(applicationContext)
        val part = store.partFor(name)
        try {
            when (RelayLink.segmentAction(heldBytes = if (part.isFile) part.length() else 0L, segmentOffset = segment.offset)) {
                RelayLink.SegmentAction.Reject -> {
                    PhoneLog.w(TAG, "segment at ${segment.offset} does not continue $name (holding ${part.length()}); asking the watch to resume")
                    return
                }
                RelayLink.SegmentAction.Restart -> {
                    part.delete()
                    store.transferStartedAtMs = System.currentTimeMillis()
                }
                RelayLink.SegmentAction.Append -> if (segment.offset == 0L) store.transferStartedAtMs = System.currentTimeMillis()
            }
            Tasks.await(client.getInputStream(channel), 30, TimeUnit.SECONDS).use { input ->
                java.io.FileOutputStream(part, true).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    // Never accept more than the declared size, whatever the sender does.
                    var room = segment.file.sizeBytes - part.length()
                    while (room > 0) {
                        val read = input.read(buffer, 0, minOf(buffer.size.toLong(), room).toInt())
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        room -= read
                    }
                    output.fd.sync()
                }
            }
            if (part.length() < segment.file.sizeBytes) return // more segments to come

            // Whole file is here. It only counts if it hashes to what the watch said it sent.
            val sha = sha256(part)
            if (sha != segment.file.sha256) {
                PhoneLog.w(TAG, "$name arrived with the wrong checksum; discarding so the watch resends")
                part.delete()
                return
            }
            val target = store.fileFor(name)
            target.delete()
            if (!part.renameTo(target)) {
                part.delete()
                PhoneLog.w(TAG, "could not store $name")
                return
            }
            store.put(RelayEntry(name, segment.file.sizeBytes, sha, RelayLink.State.Stored))
            val seconds = (System.currentTimeMillis() - store.transferStartedAtMs) / 1000.0
            PhoneLog.i(TAG, "received $name ${segment.file.sizeBytes / 1024}KB in ${"%.1f".format(seconds)}s from the watch")
            RelayWorker.kick(applicationContext)
            logWatchBattery(channel.nodeId)
        } catch (e: Exception) {
            // Whatever arrived stays in the part file; the watch asks how much and resumes.
            PhoneLog.w(TAG, "segment of $name at ${segment.offset} interrupted: ${e.javaClass.simpleName}")
        } finally {
            runCatching { client.close(channel) }
            runCatching { if (wakeLock.isHeld) wakeLock.release() }
        }
    }

    /**
     * A battery reading in the phone's log each time the watch hands a recording over
     * (about every 30 minutes). The watch is awake for the hand-off anyway, so this costs
     * it almost nothing, and it leaves a battery history that can be read without the watch.
     */
    private fun logWatchBattery(nodeId: String) {
        runCatching {
            val reply = WatchReply.decode(
                Tasks.await(
                    Wearable.getMessageClient(applicationContext)
                        .sendRequest(nodeId, WatchLink.RPC_PATH, WatchRequest.GetStatus.encode()),
                    15, TimeUnit.SECONDS
                )
            )
            reply?.snapshot?.let {
                PhoneLog.i(
                    "WatchBattery",
                    "level=${it.batteryLevel} charging=${it.batteryCharging} recording=${it.recording} " +
                        "health=${it.healthMonitoringEnabled} pending=${it.pendingChunks}"
                )
            }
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
        const val TAG = "WatchRelay"
        val adopting = java.util.concurrent.atomic.AtomicBoolean(false)
    }
}
