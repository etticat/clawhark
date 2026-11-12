package ai.etti.clawhark.companion.recorder

import ai.etti.clawhark.companion.recorder.upload.ChunkMeta
import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteOrder
import java.util.TimeZone
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicLong

/**
 * The microphone thread: AudioRecord (16 kHz mono) -> AAC-LC encoder -> ADTS file, synced to
 * disk every two seconds so a kill or dead battery costs seconds, never a chunk.
 *
 * One engine lives for one run of the microphone. If the stream fails the engine reports it
 * and exits; the service decides when to build a new one.
 *
 * Microphone source is plain `MIC`, like the watch. Bluetooth SCO is deliberately never
 * opened: it would take over the user's headset and is no better than the phone's own mic
 * for a room. Wired or USB headset routing is left to Android; a route change that stalls
 * the stream is caught by the service's watchdog and the microphone is reopened.
 */
internal class CaptureEngine(
    context: Context,
    private val files: ChunkFiles,
    private val sessionId: String,
    private val firstChunkCause: String,
    private val firstChunkGapMs: Long,
    @Volatile var chunkMs: Long,
    private val listener: Listener
) {
    /** All callbacks arrive on the capture thread. */
    interface Listener {
        fun onCaptureReady()
        fun onSilenced(cause: SilenceCause, sinceElapsedMs: Long, sinceWallMs: Long, callActive: Boolean)
        fun onSilenceUpdate(cause: SilenceCause, callActive: Boolean)
        fun onResumed(cause: SilenceCause, gapMs: Long)
        fun onChunkSaved(file: File, durationMs: Long)
        fun onFailed(permissionLost: Boolean)
        fun onStopped()
    }

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val tracker = SilenceTracker()
    private val thread = Thread(::run, "clawhark-phone-capture")

    @Volatile private var stopCause: String? = null
    @Volatile private var rotateCause: String? = null
    @Volatile private var abandoned = false
    @Volatile private var record: AudioRecord? = null
    private var recordingCallback: Any? = null

    /** `elapsedRealtime` of the last buffer from the microphone; the service watches this for stalls. */
    @Volatile var lastReadElapsedMs: Long = SystemClock.elapsedRealtime()
        private set

    /** Samples encoded so far by this engine (gaps excluded). */
    val capturedSamples = AtomicLong()

    fun start() = thread.start()

    /** Finish the current chunk and exit. Returns immediately; [Listener.onStopped] follows. */
    fun requestStop(endCause: String) {
        stopCause = endCause
    }

    /** Close the current chunk now and continue into a new one. */
    fun requestRotate(endCause: String) {
        rotateCause = endCause
    }

    /** The read call is stuck: kick it loose. The thread then reports a failure. */
    fun abandon() {
        abandoned = true
        runCatching { record?.stop() }
    }

    val isAbandoned: Boolean get() = abandoned

    /** Stop and wait for the file to be closed. For teardown paths that cannot wait for a callback. */
    fun stopAndJoin(endCause: String, timeoutMs: Long = 4_000L) {
        if (!thread.isAlive) return
        requestStop(endCause)
        thread.join(timeoutMs)
        if (thread.isAlive) {
            abandon()
            thread.join(1_500L)
        }
    }

    private fun run() {
        var writer: ChunkWriter? = null
        var permissionLost = false
        var endCause = "mic_lost"
        try {
            var mic = openRecord() ?: throw IOException("microphone unavailable")
            val buffer = ShortArray(RecorderFormat.SAMPLE_RATE / 10) // 100 ms
            var ready = false
            var emptyReads = 0
            var nextCause = firstChunkCause
            var nextGapMs = firstChunkGapMs
            var gapStartElapsedMs = 0L
            var shownCause = SilenceCause.System
            var shownCall = false

            while (stopCause == null) {
                val count = mic.read(buffer, 0, buffer.size)
                val now = SystemClock.elapsedRealtime()
                if (abandoned) throw IOException("capture abandoned after stall")
                if (count < 0) throw IOException("AudioRecord.read returned $count")
                lastReadElapsedMs = now
                if (count == 0) {
                    if (++emptyReads > MAX_EMPTY_READS) throw IOException("microphone delivers no data")
                    Thread.sleep(20)
                    continue
                }
                emptyReads = 0
                if (!ready) {
                    ready = true
                    listener.onCaptureReady()
                }

                val stats = Pcm.analyze(buffer, count)
                // Android 10+ silences us during a call, so there the audio mode is only consulted
                // once the samples look silenced. Older versions may keep feeding the microphone
                // during a call; there the call itself is the signal, and its audio is discarded.
                val callActive = (stats.allZero || !OS_SILENCES_CALLS) && callInProgress()
                val silent = SilenceTracker.inputIsSilent(stats.allZero, callActive, OS_SILENCES_CALLS)
                RecorderRuntime.level.value = if (silent) 0f else Pcm.meterLevel(stats.rms)

                when (val decision = tracker.onBuffer(count, silent, callActive)) {
                    is SilenceTracker.Decision.Write -> {
                        val open = writer ?: ChunkWriter(
                            startedAtMs = System.currentTimeMillis() - samplesToMs(count + decision.leadingZeroSamples),
                            startCause = nextCause,
                            gapBeforeMs = nextGapMs
                        ).also { writer = it }
                        if (decision.leadingZeroSamples > 0) open.writeSilence(decision.leadingZeroSamples)
                        open.write(buffer, count)
                    }
                    SilenceTracker.Decision.Hold -> Unit
                    is SilenceTracker.Decision.GapStarted -> {
                        val agoMs = samplesToMs(decision.samplesAgo)
                        gapStartElapsedMs = now - agoMs
                        writer?.close(if (decision.cause == SilenceCause.PhoneCall) "silenced_by_call" else "silenced_by_system")
                        writer = null
                        shownCause = decision.cause
                        shownCall = callActive
                        listener.onSilenced(decision.cause, gapStartElapsedMs, System.currentTimeMillis() - agoMs, callActive)
                    }
                    SilenceTracker.Decision.Drop -> {
                        if (tracker.cause != shownCause || callActive != shownCall) {
                            shownCause = tracker.cause
                            shownCall = callActive
                            listener.onSilenceUpdate(shownCause, callActive)
                        }
                        if (tracker.restartDue(callActive)) {
                            // Nothing explains the silence any more; the stream may be dead.
                            releaseRecord(mic)
                            mic = openRecord() ?: throw IOException("microphone unavailable after silence")
                        }
                    }
                    is SilenceTracker.Decision.GapEnded -> {
                        val gapMs = (now - samplesToMs(count.toLong()) - gapStartElapsedMs).coerceAtLeast(0L)
                        listener.onResumed(decision.cause, gapMs)
                        val open = ChunkWriter(
                            startedAtMs = System.currentTimeMillis() - samplesToMs(count.toLong()),
                            startCause = if (decision.cause == SilenceCause.PhoneCall) "resumed_after_call" else "resumed_after_silence",
                            gapBeforeMs = gapMs
                        ).also { writer = it }
                        open.write(buffer, count)
                    }
                }

                val open = writer
                val rotate = rotateCause
                if (open == null) {
                    rotateCause = null
                } else if (rotate != null || open.durationMs >= chunkMs) {
                    rotateCause = null
                    open.close(rotate ?: "rotation")
                    writer = null
                    nextCause = "rotation"
                    nextGapMs = 0L
                } else {
                    open.syncIfDue(now)
                }
            }
            endCause = stopCause ?: "stopped"
        } catch (_: SecurityException) {
            permissionLost = true
        } catch (_: InterruptedException) {
            // Treated as a failure below unless a stop was requested.
        } catch (_: Exception) {
            // IOException, IllegalStateException from AudioRecord or MediaCodec: report and exit.
        } finally {
            runCatching { writer?.close(stopCause ?: endCause) }
            record?.let(::releaseRecord)
            RecorderRuntime.level.value = 0f
            if (stopCause != null) listener.onStopped() else listener.onFailed(permissionLost)
        }
    }

    /** Readable without any phone-state permission. Covers cellular and VoIP calls. */
    private fun callInProgress(): Boolean {
        val mode = audioManager.mode
        return mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION || mode == MODE_CALL_SCREENING
    }

    @SuppressLint("MissingPermission") // checked on the line below
    private fun openRecord(): AudioRecord? {
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            throw SecurityException("RECORD_AUDIO not granted")
        }
        val minBytes = AudioRecord.getMinBufferSize(
            RecorderFormat.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBytes <= 0) return null
        // Two seconds of headroom so a slow disk sync never drops samples.
        val bufferBytes = maxOf(minBytes * 2, RecorderFormat.SAMPLE_RATE * 2 * 2)
        val mic = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                RecorderFormat.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferBytes
            )
        } catch (_: IllegalArgumentException) {
            return null
        }
        if (mic.state != AudioRecord.STATE_INITIALIZED) {
            mic.release()
            return null
        }
        tracker.onOsSilenced(null)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val callback = object : AudioManager.AudioRecordingCallback() {
                override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>?) {
                    val mine = configs?.firstOrNull { it.clientAudioSessionId == mic.audioSessionId }
                    tracker.onOsSilenced(mine?.isClientSilenced)
                }
            }
            runCatching { mic.registerAudioRecordingCallback(DIRECT, callback) }
            recordingCallback = callback
        }
        try {
            mic.startRecording()
        } catch (_: IllegalStateException) {
            releaseRecord(mic)
            return null
        }
        if (mic.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            releaseRecord(mic)
            return null
        }
        record = mic
        lastReadElapsedMs = SystemClock.elapsedRealtime()
        return mic
    }

    private fun releaseRecord(mic: AudioRecord) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            (recordingCallback as? AudioManager.AudioRecordingCallback)?.let {
                runCatching { mic.unregisterAudioRecordingCallback(it) }
            }
        }
        recordingCallback = null
        runCatching { mic.stop() }
        runCatching { mic.release() }
        if (record === mic) record = null
    }

    private fun samplesToMs(samples: Long): Long = samples * 1000L / RecorderFormat.SAMPLE_RATE
    private fun samplesToMs(samples: Int): Long = samplesToMs(samples.toLong())

    /** One chunk on disk: its own encoder, so every file starts and ends on a clean frame. */
    private inner class ChunkWriter(
        private val startedAtMs: Long,
        private val startCause: String,
        private val gapBeforeMs: Long
    ) {
        private val partial: File = files.newPartial(startedAtMs)
        private val meta = ChunkMeta(
            sessionId = sessionId,
            startedAtMs = startedAtMs,
            tzOffsetMinutes = TimeZone.getDefault().getOffset(startedAtMs) / 60_000,
            startCause = startCause,
            gapBeforeMs = gapBeforeMs
        )
        private val fileOut: FileOutputStream
        private val out: BufferedOutputStream
        private val codec: MediaCodec
        private val info = MediaCodec.BufferInfo()
        private val header = ByteArray(Adts.HEADER_BYTES)
        private var scratch = ByteArray(2048)
        private var samplesIn = 0L
        private var lastSyncElapsedMs = SystemClock.elapsedRealtime()
        private var closed = false

        val durationMs: Long get() = samplesToMs(samplesIn)

        init {
            files.writeLiveMeta(partial, meta)
            fileOut = FileOutputStream(partial)
            out = BufferedOutputStream(fileOut, 16 * 1024)
            val format = MediaFormat.createAudioFormat(
                MediaFormat.MIMETYPE_AUDIO_AAC, RecorderFormat.SAMPLE_RATE, RecorderFormat.CHANNELS
            ).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, RecorderFormat.BIT_RATE)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
            }
            try {
                codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
                codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                codec.start()
            } catch (e: Exception) {
                runCatching { out.close() }
                files.release(partial)
                partial.delete()
                throw IOException("AAC encoder unavailable", e)
            }
        }

        fun write(samples: ShortArray, count: Int) {
            var offset = 0
            var waits = 0
            while (offset < count) {
                val index = codec.dequeueInputBuffer(INPUT_WAIT_US)
                if (index >= 0) {
                    val input = codec.getInputBuffer(index) ?: throw IOException("no encoder input buffer")
                    input.clear()
                    val take = minOf(count - offset, input.remaining() / 2)
                    input.order(ByteOrder.nativeOrder()).asShortBuffer().put(samples, offset, take)
                    codec.queueInputBuffer(index, 0, take * 2, samplesIn * 1_000_000L / RecorderFormat.SAMPLE_RATE, 0)
                    samplesIn += take
                    capturedSamples.addAndGet(take.toLong())
                    offset += take
                    waits = 0
                } else if (++waits > MAX_INPUT_WAITS) {
                    throw IOException("AAC encoder stopped accepting input")
                }
                drain(endOfStream = false)
            }
        }

        /** Silence that was withheld while deciding whether a gap had begun. */
        fun writeSilence(samples: Long) {
            val zeros = ShortArray(RecorderFormat.SAMPLE_RATE / 10)
            var left = samples
            while (left > 0) {
                val take = minOf(left, zeros.size.toLong()).toInt()
                write(zeros, take)
                left -= take
            }
        }

        fun syncIfDue(nowElapsedMs: Long) {
            if (nowElapsedMs - lastSyncElapsedMs < RecorderFormat.SYNC_INTERVAL_MS) return
            lastSyncElapsedMs = nowElapsedMs
            out.flush()
            fileOut.fd.sync()
        }

        /** Flush the encoder, sync, and hand the chunk to the outbox. */
        fun close(endCause: String) {
            if (closed) return
            closed = true
            runCatching {
                val index = codec.dequeueInputBuffer(100_000L)
                if (index >= 0) {
                    codec.queueInputBuffer(
                        index, 0, 0, samplesIn * 1_000_000L / RecorderFormat.SAMPLE_RATE,
                        MediaCodec.BUFFER_FLAG_END_OF_STREAM
                    )
                    drain(endOfStream = true)
                }
            }
            runCatching { codec.stop() }
            runCatching { codec.release() }
            runCatching {
                out.flush()
                fileOut.fd.sync()
            }
            runCatching { out.close() }
            // Also drops this writer's claim, and only its own: a stalled, superseded engine
            // waking up late cannot unprotect its successor's file.
            val saved = files.moveToOutbox(partial, meta.copy(durationMs = durationMs, endCause = endCause))
            if (saved != null) listener.onChunkSaved(saved, durationMs)
        }

        private fun drain(endOfStream: Boolean) {
            var idle = 0
            while (true) {
                val index = codec.dequeueOutputBuffer(info, if (endOfStream) 10_000L else 0L)
                when {
                    index == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (!endOfStream || ++idle > MAX_EOS_WAITS) return
                    }
                    index >= 0 -> {
                        val isConfig = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                        // Codec config (AudioSpecificConfig) is not audio; ADTS carries it in each header.
                        if (!isConfig && info.size > 0 && info.size + Adts.HEADER_BYTES <= Adts.MAX_FRAME_BYTES) {
                            val output = codec.getOutputBuffer(index) ?: throw IOException("no encoder output buffer")
                            output.position(info.offset)
                            output.limit(info.offset + info.size)
                            if (scratch.size < info.size) scratch = ByteArray(info.size)
                            output.get(scratch, 0, info.size)
                            Adts.writeHeader(header, info.size, RecorderFormat.SAMPLE_RATE, RecorderFormat.CHANNELS)
                            out.write(header)
                            out.write(scratch, 0, info.size)
                        }
                        codec.releaseOutputBuffer(index, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    }
                    // INFO_OUTPUT_FORMAT_CHANGED / INFO_OUTPUT_BUFFERS_CHANGED: nothing to do.
                }
            }
        }
    }

    private companion object {
        const val MODE_CALL_SCREENING = 4 // AudioManager.MODE_CALL_SCREENING, API 30
        const val MAX_EMPTY_READS = 100
        const val INPUT_WAIT_US = 10_000L
        const val MAX_INPUT_WAITS = 300
        const val MAX_EOS_WAITS = 100
        val DIRECT = Executor { it.run() }
        val OS_SILENCES_CALLS = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
    }
}
