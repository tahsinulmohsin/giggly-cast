package io.github.gigglycast.media

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaFormat
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.pow

/**
 * AirPlay audio → PCM → a low-latency [AudioTrack].
 *
 * | ct | codec   | used for                       | decoder                         |
 * |----|---------|--------------------------------|---------------------------------|
 * | 8  | AAC-ELD | screen mirroring (480 spf)     | MediaCodec, csd `f8 e8 50 00`   |
 * | 4  | AAC-LC  | some video/audio streams       | MediaCodec, csd `12 10`         |
 * | 2  | ALAC    | audio-only AirPlay (352 spf)   | [AlacDecoder] (Apple, native)   |
 * | 1  | PCM     | uncompressed, S16LE            | none                            |
 * All are 44.1 kHz stereo 16-bit (UxPlay's audio renderer uses the same parameters).
 *
 * A/V sync: video is shown the moment it decodes, so audio must not fall behind it. Audio is
 * also written the moment it decodes, and the amount still queued in the AudioTrack is capped
 * at [MAX_QUEUED_MS]. If Wi-Fi jitter piles up more than that, whole frames are skipped until
 * the queue is short again. Audio therefore never lags the picture by more than that cap plus
 * the TV's own output latency.
 *
 * Runs entirely on the engine's audio thread, except [setVolume].
 */
class AudioPipeline {

    private var codecType = 0
    private var aac: MediaCodec? = null
    private var alac: AlacDecoder? = null
    private var track: AudioTrack? = null
    private var framesWritten = 0L
    private var pcmScratch = ByteArray(8192)
    @Volatile private var gain = 1f
    private val aacInfo = MediaCodec.BufferInfo()

    private var statFrames = 0
    private var statSkipped = 0
    private var statWindow = System.nanoTime()

    /** One compressed frame; [data] is only valid during this call. */
    @Synchronized
    fun onFrame(ct: Int, data: ByteBuffer, ptsNs: Long) {
        if (ct != codecType) reconfigure(ct)
        statFrames++
        try {
            when (ct) {
                8, 4 -> decodeAac(data, ptsNs)
                2 -> decodeAlac(data)
                1 -> writePcm(data)
                else -> return
            }
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Audio decoder failed; resetting", e)
            releaseDecoders()
            codecType = 0
        }
        report()
    }

    /** AirPlay volume: -30..0 dB, or -144 for mute. */
    fun setVolume(db: Float) {
        gain = if (db <= -100f) 0f else 10f.pow(db / 20f).coerceIn(0f, 1f)
        track?.setVolume(gain)
    }

    @Synchronized
    fun flush() {
        runCatching { aac?.flush() }
        track?.let {
            runCatching { it.pause(); it.flush() }
        }
        framesWritten = 0
    }

    @Synchronized
    fun release() {
        releaseDecoders()
        track?.let { runCatching { it.stop() }; it.release() }
        track = null
        codecType = 0
    }

    // ---------------------------------------------------------------------------------------------

    private fun reconfigure(ct: Int) {
        releaseDecoders()
        codecType = ct
        when (ct) {
            8, 4 -> aac = createAac(ct)
            2 -> alac = AlacDecoder.create()
        }
        Log.i(TAG, "Audio codec: ${name(ct)}")
    }

    private fun createAac(ct: Int): MediaCodec {
        val csd = if (ct == 8) byteArrayOf(0xF8.toByte(), 0xE8.toByte(), 0x50, 0x00) else byteArrayOf(0x12, 0x10)
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, CHANNELS).apply {
            setByteBuffer("csd-0", ByteBuffer.wrap(csd))
            setInteger(MediaFormat.KEY_IS_ADTS, 0)
            setInteger(MediaFormat.KEY_PRIORITY, 0)
            setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
        }
        return MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
            configure(format, null, null, 0)
            start()
        }
    }

    private fun decodeAac(data: ByteBuffer, ptsNs: Long) {
        val c = aac ?: return
        val index = c.dequeueInputBuffer(AAC_INPUT_TIMEOUT_US)
        if (index >= 0) {
            val buf = c.getInputBuffer(index)!!
            buf.clear()
            val len = data.remaining()
            buf.put(data)
            c.queueInputBuffer(index, 0, len, ptsNs / 1000, 0)
        } else {
            statSkipped++
        }
        // Drain whatever is ready now; the software AAC decoder has a one-frame delay at most.
        while (true) {
            val out = c.dequeueOutputBuffer(aacInfo, 0)
            if (out < 0) break
            if (aacInfo.size > 0) {
                val pcm = c.getOutputBuffer(out)!!
                pcm.position(aacInfo.offset).limit(aacInfo.offset + aacInfo.size)
                write(pcm, aacInfo.size)
            }
            c.releaseOutputBuffer(out, false)
        }
    }

    private fun decodeAlac(data: ByteBuffer) {
        val d = alac ?: return
        val n = d.decode(data)
        if (n <= 0) {
            statSkipped++
            return
        }
        write(ByteBuffer.wrap(d.pcm, 0, n), n)
    }

    private fun writePcm(data: ByteBuffer) {
        // Already S16LE interleaved, AudioTrack's native order on ARM.
        val n = data.remaining()
        if (pcmScratch.size < n) pcmScratch = ByteArray(n)
        data.get(pcmScratch, 0, n)
        write(ByteBuffer.wrap(pcmScratch, 0, n), n)
    }

    private fun write(pcm: ByteBuffer, bytes: Int) {
        val t = track ?: createTrack().also { track = it }
        val queuedFrames = framesWritten - (t.playbackHeadPosition.toLong() and 0xFFFFFFFFL)
        if (queuedFrames > MAX_QUEUED_FRAMES) {
            statSkipped++ // behind the picture: skip to catch up
            return
        }
        val written = t.write(pcm.order(ByteOrder.LITTLE_ENDIAN), bytes, AudioTrack.WRITE_BLOCKING)
        if (written > 0) framesWritten += written / BYTES_PER_FRAME
        if (t.playState != AudioTrack.PLAYSTATE_PLAYING) t.play()
    }

    private fun createTrack(): AudioTrack {
        val min = AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        val size = maxOf(min, MAX_QUEUED_FRAMES.toInt() * BYTES_PER_FRAME * 2)
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(SAMPLE_RATE)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build(),
            )
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(size)
            .build()
            .also {
                it.setVolume(gain)
                // A streaming AudioTrack's default start threshold is its whole buffer. The queue is
                // capped below that (MAX_QUEUED_MS), so with the default it would never start and
                // nearly every frame would be skipped. Start as soon as ~46 ms is queued instead.
                val threshold = it.setStartThresholdInFrames(START_THRESHOLD_FRAMES)
                framesWritten = 0
                Log.i(
                    TAG,
                    "AudioTrack: buffer ${size / BYTES_PER_FRAME} frames (min ${min / BYTES_PER_FRAME}), " +
                        "start at $threshold frames",
                )
            }
    }

    private fun releaseDecoders() {
        aac?.let { runCatching { it.stop() }; it.release() }
        aac = null
        alac?.close()
        alac = null
    }

    private fun report() {
        val now = System.nanoTime()
        if (now - statWindow < 5_000_000_000L) return
        val t = track
        val queuedMs = if (t != null) {
            (framesWritten - (t.playbackHeadPosition.toLong() and 0xFFFFFFFFL)) * 1000 / SAMPLE_RATE
        } else 0
        Log.i(TAG, "${name(codecType)}: ${statFrames / 5} frames/s, queued $queuedMs ms, skipped $statSkipped")
        statWindow = now
        statFrames = 0
        statSkipped = 0
    }

    private fun name(ct: Int) = when (ct) {
        1 -> "PCM"; 2 -> "ALAC"; 4 -> "AAC-LC"; 8 -> "AAC-ELD"; else -> "none"
    }

    private companion object {
        const val TAG = "AudioPipeline"
        const val SAMPLE_RATE = 44100
        const val CHANNELS = 2
        const val BYTES_PER_FRAME = 4
        const val MAX_QUEUED_MS = 120
        const val MAX_QUEUED_FRAMES = SAMPLE_RATE.toLong() * MAX_QUEUED_MS / 1000
        const val AAC_INPUT_TIMEOUT_US = 10_000L
        const val START_THRESHOLD_FRAMES = 2048 // ~46 ms at 44.1 kHz: four AAC-ELD frames
    }
}
