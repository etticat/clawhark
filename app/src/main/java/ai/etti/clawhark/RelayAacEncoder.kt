package ai.etti.clawhark

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** What a WAV header says about the audio that follows it. */
internal data class RelayWavInfo(val sampleRate: Int, val channels: Int, val dataOffset: Int, val pcmBytes: Long) {
    val durationMs: Long get() = if (sampleRate <= 0 || channels <= 0) 0 else pcmBytes * 1000L / (sampleRate * channels * 2L)

    companion object {
        const val HEADER_BYTES = 44

        /**
         * Reads the canonical 44-byte PCM header the watch writes. The data length is taken
         * from the file size, not the header: an interrupted capture can carry a stale length
         * field while every delivered sample is still on disk.
         */
        fun parse(header: ByteArray, fileLength: Long): RelayWavInfo? {
            if (header.size < HEADER_BYTES || fileLength <= HEADER_BYTES) return null
            fun tag(at: Int) = String(header, at, 4, Charsets.US_ASCII)
            if (tag(0) != "RIFF" || tag(8) != "WAVE") return null
            val buffer = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            val format = buffer.getShort(20).toInt()
            val channels = buffer.getShort(22).toInt()
            val sampleRate = buffer.getInt(24)
            val bits = buffer.getShort(34).toInt()
            if (format != 1 || bits != 16 || channels !in 1..2 || sampleRate !in 8_000..48_000) return null
            val frame = channels * 2
            val pcm = (fileLength - HEADER_BYTES) / frame * frame
            return RelayWavInfo(sampleRate, channels, HEADER_BYTES, pcm).takeIf { pcm > 0 }
        }
    }
}

/**
 * Lean AAC encoder used before handing a recording to the phone. A compressed 30-minute
 * chunk is about 7 MB against 58 MB raw, and Bluetooth to the phone carries roughly
 * 125 KB/s, so compressing first cuts radio time from about eight minutes to one.
 *
 * It produces the same AAC-LC 32 kbps `.m4a` as the recorder's own encoder. The difference
 * is the loop: large input buffers and every ready output drained per pass, instead of one
 * buffer per 10 ms poll, which is what made the original take minutes per chunk.
 */
internal object RelayAacEncoder {
    private const val BIT_RATE = 32_000
    private const val TIMEOUT_US = 10_000L

    sealed interface Outcome {
        data class Encoded(val durationMs: Long) : Outcome
        data class Failed(val reason: String) : Outcome
    }

    fun encode(wav: File, output: File): Outcome {
        val header = ByteArray(RelayWavInfo.HEADER_BYTES)
        val info = runCatching {
            wav.inputStream().use { if (it.read(header) != header.size) null else RelayWavInfo.parse(header, wav.length()) }
        }.getOrNull() ?: return Outcome.Failed("not a 16-bit PCM WAV file")

        output.delete()
        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        return try {
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, info.sampleRate, info.channels).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
            }
            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
                configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                start()
            }
            muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val bufferInfo = MediaCodec.BufferInfo()
            val frameBytes = info.channels * 2
            val scratch = ByteArray(64 * 1024)
            var remaining = info.pcmBytes
            var fedBytes = 0L
            var track = -1
            var inputDone = false
            var outputDone = false

            wav.inputStream().buffered(256 * 1024).use { input ->
                if (input.skip(info.dataOffset.toLong()) != info.dataOffset.toLong()) return Outcome.Failed("short WAV header")
                while (!outputDone) {
                    if (!inputDone) {
                        val index = codec.dequeueInputBuffer(TIMEOUT_US)
                        if (index >= 0) {
                            val buffer = codec.getInputBuffer(index)!!
                            buffer.clear()
                            val want = minOf(buffer.capacity().toLong(), scratch.size.toLong(), remaining).toInt() / frameBytes * frameBytes
                            var filled = 0
                            while (filled < want) {
                                val read = input.read(scratch, filled, want - filled)
                                if (read <= 0) break
                                filled += read
                            }
                            filled = filled / frameBytes * frameBytes
                            val ptsUs = fedBytes * 1_000_000L / (info.sampleRate.toLong() * frameBytes)
                            if (filled <= 0) {
                                codec.queueInputBuffer(index, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                buffer.put(scratch, 0, filled)
                                codec.queueInputBuffer(index, 0, filled, ptsUs, 0)
                                fedBytes += filled
                                remaining -= filled
                            }
                        }
                    }
                    // Drain everything that is ready before feeding again.
                    while (true) {
                        val out = codec.dequeueOutputBuffer(bufferInfo, if (inputDone) TIMEOUT_US else 0)
                        if (out == MediaCodec.INFO_TRY_AGAIN_LATER) break
                        if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                            track = muxer.addTrack(codec.outputFormat)
                            muxer.start()
                            muxerStarted = true
                            continue
                        }
                        if (out < 0) continue
                        if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) bufferInfo.size = 0
                        if (bufferInfo.size > 0 && muxerStarted) {
                            val data = codec.getOutputBuffer(out)!!
                            data.position(bufferInfo.offset)
                            data.limit(bufferInfo.offset + bufferInfo.size)
                            muxer.writeSampleData(track, data, bufferInfo)
                        }
                        codec.releaseOutputBuffer(out, false)
                        if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            outputDone = true
                            break
                        }
                    }
                }
            }
            muxer.stop()
            muxerStarted = false
            muxer.release()
            muxer = null
            codec.stop()

            // Never report success for a file that does not play back at the right length.
            val encodedMs = durationMs(output)
            if (encodedMs <= 0 || kotlin.math.abs(encodedMs - info.durationMs) > 2_000) {
                output.delete()
                Outcome.Failed("encoded ${encodedMs}ms from ${info.durationMs}ms of audio")
            } else {
                Outcome.Encoded(encodedMs)
            }
        } catch (e: Exception) {
            output.delete()
            Outcome.Failed("${e.javaClass.simpleName}: ${e.message}")
        } finally {
            runCatching { if (muxerStarted) muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { codec?.release() }
        }
    }

    fun durationMs(file: File): Long = runCatching {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            (0 until extractor.trackCount).maxOfOrNull {
                val format = extractor.getTrackFormat(it)
                if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) / 1000 else 0L
            } ?: 0L
        } finally {
            extractor.release()
        }
    }.getOrDefault(0L)
}
