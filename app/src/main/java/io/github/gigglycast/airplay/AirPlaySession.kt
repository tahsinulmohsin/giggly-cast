package io.github.gigglycast.airplay

import android.media.MediaCodecList
import android.util.Log
import io.github.gigglycast.nativebridge.AirPlayEngine
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicLong

/**
 * Receives everything the native engine reports and turns it into receiver-level events.
 *
 * Media goes to [MediaSink]: in the app that is PlaybackSink (MediaCodec video, AudioTrack audio).
 * [StatsSink] (the default) only measures the stream (fps, bitrate, codec), so a session
 * can be checked from logcat (`adb logcat -s AirPlaySession`) without decoding.
 */
class AirPlaySession(
    private val events: Events,
    @Volatile var sink: MediaSink = StatsSink(),
) : AirPlayEngine.Listener {

    /** Receiver-level events, delivered on engine threads. */
    interface Events {
        fun onSenderConnecting(name: String)
        fun onMirroringStarted(senderName: String)
        fun onMirroringStopped()
        fun onSenderLost()
    }

    /** Where decrypted, compressed media goes. Buffers are only valid during the call. */
    interface MediaSink {
        fun onVideoFormat(h265: Boolean, width: Int, height: Int) {}
        fun onVideo(data: ByteBuffer, ptsNs: Long, h265: Boolean) {}
        fun onAudio(codecType: Int, data: ByteBuffer, ptsNs: Long) {}
        fun onVolume(volumeDb: Float) {}
        fun flushVideo() {}
        fun flushAudio() {}
        fun stop() {}
    }

    @Volatile private var senderName: String = "iPhone"

    override fun onClientRequest(deviceId: String?, model: String?, name: String?): Boolean {
        senderName = name?.takeIf { it.isNotBlank() } ?: model ?: "Apple device"
        Log.i(TAG, "Connection request from '$senderName' ($model)")
        events.onSenderConnecting(senderName)
        return true
    }

    override fun onConnectionCount(open: Int) {
        Log.i(TAG, "Open connections: $open")
        if (open == 0) {
            sink.stop()
            events.onMirroringStopped()
        }
    }

    override fun onVideoFormat(h265: Boolean, width: Int, height: Int): Boolean {
        val supported = !h265 || hasHevcDecoder
        Log.i(TAG, "Stream: ${if (h265) "HEVC" else "H.264"} ${width}x$height (decodable=$supported)")
        if (supported) sink.onVideoFormat(h265, width, height)
        return supported
    }

    override fun onVideoFrame(data: ByteBuffer, ptsNs: Long, h265: Boolean, nalCount: Int) =
        sink.onVideo(data, ptsNs, h265)

    override fun onAudioFrame(codecType: Int, data: ByteBuffer, ptsNs: Long) =
        sink.onAudio(codecType, data, ptsNs)

    override fun onVideoFlush() = sink.flushVideo()
    override fun onAudioFlush() = sink.flushAudio()
    override fun onVolume(volumeDb: Float) = sink.onVolume(volumeDb)

    override fun onMirroring(running: Boolean) {
        Log.i(TAG, "Mirroring ${if (running) "started" else "stopped"} ($senderName)")
        if (running) events.onMirroringStarted(senderName) else events.onMirroringStopped()
    }

    override fun onConnectionReset(reason: Int) {
        Log.w(TAG, "Session reset by engine (reason $reason)")
        sink.stop()
        events.onSenderLost()
    }

    /**
     * Measures the incoming stream and logs it every 5 s: frames/s, Mbit/s, audio codec.
     * Cheap enough to stay on in production as the session's health readout.
     */
    class StatsSink : MediaSink {
        private val frames = AtomicLong()
        private val bytes = AtomicLong()
        private val audioFrames = AtomicLong()
        @Volatile private var windowStart = System.nanoTime()
        @Volatile private var audioCodec = 0

        override fun onVideo(data: ByteBuffer, ptsNs: Long, h265: Boolean) {
            frames.incrementAndGet()
            bytes.addAndGet(data.remaining().toLong())
            maybeReport()
        }

        override fun onAudio(codecType: Int, data: ByteBuffer, ptsNs: Long) {
            audioCodec = codecType
            audioFrames.incrementAndGet()
        }

        private fun maybeReport() {
            val now = System.nanoTime()
            val elapsed = now - windowStart
            if (elapsed < 5_000_000_000L) return
            windowStart = now
            val s = elapsed / 1e9
            val f = frames.getAndSet(0)
            val b = bytes.getAndSet(0)
            val a = audioFrames.getAndSet(0)
            Log.i(
                TAG,
                "video %.1f fps, %.2f Mbit/s | audio %s %.0f frames/s".format(
                    f / s, b * 8 / s / 1e6, audioCodecName(audioCodec), a / s,
                ),
            )
        }

        override fun stop() {
            frames.set(0); bytes.set(0); audioFrames.set(0)
        }
    }

    companion object {
        private const val TAG = "AirPlaySession"

        fun audioCodecName(ct: Int) = when (ct) {
            1 -> "PCM"
            2 -> "ALAC"
            4 -> "AAC-LC"
            8 -> "AAC-ELD"
            else -> "none"
        }

        /** True if the TV has any HEVC decoder (the S905D3G's hardware one, normally). */
        val hasHevcDecoder: Boolean by lazy {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
                !info.isEncoder && info.supportedTypes.any { it.equals("video/hevc", ignoreCase = true) }
            }
        }
    }
}
