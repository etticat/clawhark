package ai.etti.clawhark.link

import org.json.JSONObject

/**
 * Watch -> phone recording relay.
 *
 * The watch hands a finished recording to the phone over the Wear Data Layer (Bluetooth,
 * no Wi-Fi on the watch) and the phone does the expensive work: compressing raw audio and
 * uploading to Drive. The watch keeps its copy until the phone reports the file as
 * [State.Uploaded], which the phone only does after Drive has verified size and checksum.
 * So "a verified Drive upload is the only deletion authority" still holds end to end.
 */
object RelayLink {
    /** RPC the watch sends to the phone: "what do you know about this file?" */
    const val QUERY_PATH = "/clawhark/relay/query"

    /** Channel path prefix; the file name follows. */
    const val FILE_PATH_PREFIX = "/clawhark/relay/file/"

    /** Only recorder output may be relayed; nothing else is ever accepted by the phone. */
    private val FILE_NAME = Regex("^chunk_[0-9A-Za-z_-]{10,80}\\.(wav|m4a)$")

    fun isRelayableName(name: String): Boolean = FILE_NAME.matches(name)

    /**
     * Files travel in segments. A phone app in the background only gets about a minute per
     * incoming transfer, and Bluetooth carries roughly 125 KB/s, so a 7 MB recording sent
     * in one piece fails right at the limit. One-megabyte segments take seconds each, and
     * an interrupted transfer resumes from the phone's last byte instead of starting over.
     */
    const val SEGMENT_BYTES = 1024 * 1024

    /** One segment: where it starts, and what the finished file must look like. */
    data class Segment(val file: FileRef, val offset: Long) {
        fun channelPath(): String = "$FILE_PATH_PREFIX${file.name}/$offset/${file.sizeBytes}/${file.sha256}"

        companion object {
            fun fromChannelPath(path: String): Segment? {
                if (!path.startsWith(FILE_PATH_PREFIX)) return null
                val parts = path.removePrefix(FILE_PATH_PREFIX).split('/')
                if (parts.size != 4) return null
                val offset = parts[1].toLongOrNull() ?: return null
                val total = parts[2].toLongOrNull() ?: return null
                val sha = parts[3]
                if (!isRelayableName(parts[0]) || total <= 0 || offset < 0 || offset >= total) return null
                if (!Regex("^[0-9a-f]{64}$").matches(sha)) return null
                return Segment(FileRef(parts[0], total, sha), offset)
            }
        }
    }

    /** What the receiver should do with a segment, given how much of the file it already holds. */
    enum class SegmentAction { Append, Restart, Reject }

    fun segmentAction(heldBytes: Long, segmentOffset: Long): SegmentAction = when {
        segmentOffset == heldBytes -> SegmentAction.Append
        // The sender starting over from zero always wins: it knows what it wants to send.
        segmentOffset == 0L -> SegmentAction.Restart
        // Anything else would leave a hole or duplicate bytes. Refuse; the sender re-asks.
        else -> SegmentAction.Reject
    }

    enum class State(val wire: String) {
        /** The phone has never seen this exact file. Send it. */
        Unknown("unknown"),
        /** The phone holds a complete, checksum-verified copy and is working on it. */
        Stored("stored"),
        /** Verified in Drive. The watch may delete its copy. */
        Uploaded("uploaded"),
        /** The phone could not process the file (for example it would not decode). */
        Failed("failed");

        companion object {
            fun fromWire(value: String?): State = entries.firstOrNull { it.wire == value } ?: Unknown
        }
    }

    /** Identifies one exact file: a changed byte is a different file. */
    data class FileRef(val name: String, val sizeBytes: Long, val sha256: String) {
        fun encode(): ByteArray = JSONObject()
            .put("v", WatchLink.PROTOCOL_VERSION)
            .put("name", name)
            .put("size", sizeBytes)
            .put("sha256", sha256)
            .toString().toByteArray(Charsets.UTF_8)

        companion object {
            fun decode(bytes: ByteArray?): FileRef? {
                if (bytes == null || bytes.isEmpty() || bytes.size > WatchLink.MAX_REQUEST_BYTES) return null
                return try {
                    val json = JSONObject(String(bytes, Charsets.UTF_8))
                    if (json.optInt("v", -1) != WatchLink.PROTOCOL_VERSION) return null
                    val name = json.optString("name")
                    val size = json.optLong("size", -1)
                    val sha = json.optString("sha256").lowercase()
                    if (!isRelayableName(name) || size <= 0 || !Regex("^[0-9a-f]{64}$").matches(sha)) return null
                    FileRef(name, size, sha)
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    data class Status(
        val state: State,
        /** False when the phone has no Drive connection: relaying would only strand the file. */
        val phoneCanUpload: Boolean,
        val detail: String? = null,
        /** Bytes of this file the phone already holds from an unfinished transfer. */
        val receivedBytes: Long = 0L
    ) {
        fun encode(): ByteArray = JSONObject()
            .put("v", WatchLink.PROTOCOL_VERSION)
            .put("state", state.wire)
            .put("can_upload", phoneCanUpload)
            .put("received", receivedBytes)
            .put("detail", detail ?: JSONObject.NULL)
            .toString().toByteArray(Charsets.UTF_8)

        companion object {
            fun decode(bytes: ByteArray?): Status? {
                if (bytes == null || bytes.isEmpty()) return null
                return try {
                    val json = JSONObject(String(bytes, Charsets.UTF_8))
                    Status(
                        state = State.fromWire(json.optString("state")),
                        phoneCanUpload = json.optBoolean("can_upload", false),
                        detail = if (json.isNull("detail")) null else json.optString("detail").takeIf { it.isNotBlank() },
                        receivedBytes = json.optLong("received", 0L).coerceAtLeast(0L)
                    )
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    /**
     * `chunk_<timestamp>_capture_3.wav` and `chunk_<timestamp>.m4a` are the same recording:
     * the watch names the compressed file after the capture timestamp alone.
     */
    private val TIMESTAMP = Regex("^chunk_(\\d{4}-\\d{2}-\\d{2}_\\d{2}-\\d{2}-\\d{2}(?:_\\d{3})?)(?=[_.])")

    fun compressedNameFor(fileName: String): String? =
        TIMESTAMP.find(fileName)?.groupValues?.get(1)?.let { "chunk_$it.m4a" }
}
