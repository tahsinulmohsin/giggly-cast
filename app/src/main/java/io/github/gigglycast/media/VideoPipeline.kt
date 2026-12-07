package io.github.gigglycast.media

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.util.Log
import android.view.Surface
import io.github.gigglycast.nativebridge.AirPlayEngine
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap

/**
 * H.264 / HEVC screen-mirroring video → hardware MediaCodec → the mirror Surface.
 *
 * Latency choices (the goal is the least delay the Amlogic S905D3G allows):
 *  - Hardware decoder, `KEY_LOW_LATENCY` when the decoder advertises it, realtime priority,
 *    and a high operating rate so the decoder doesn't idle between frames.
 *  - Frames are queued on the engine's receive thread the moment they arrive (no extra queue).
 *  - Decoded frames are released to the display immediately (`releaseOutputBuffer(i, true)`),
 *    so a frame is on screen at the next vsync after it decodes.
 *
 * Robustness:
 *  - Everything since the last key frame (IDR / IRAP) is kept in [GopCache]. When the mirror
 *    screen appears late, is recreated, or the codec has to restart (rotation, new resolution,
 *    decoder error), decoding resumes instantly instead of waiting for the sender's next key frame.
 *  - New parameter sets (iPhone rotated) restart the codec with the new configuration.
 *
 * Threads: [onFrame]/[onFormat] run on the engine's video thread, [setSurface] on the UI thread,
 * and one drain thread per codec renders output. All codec state is guarded by [lock].
 */
class VideoPipeline(private val onVideoSize: (width: Int, height: Int) -> Unit) {

    private val lock = Any()
    private var surface: Surface? = null
    private var h265 = false
    private var codec: MediaCodec? = null
    private var codecConfig: List<ByteArray>? = null
    private var latestConfig: List<ByteArray>? = null
    private var drain: Drain? = null
    private val gop = GopCache(MAX_GOP_BYTES)
    private var scratch = ByteArray(256 * 1024)
    private var startFailures = 0
    private val pending = ArrayDeque<Pair<ByteArray, Long>>()
    private var replaying = false
    private val stats = Stats()

    /** The mirror screen's Surface, or null when it is gone. Called on the UI thread. */
    fun setSurface(s: Surface?) = synchronized(lock) {
        if (s === surface) return
        releaseCodecLocked()
        surface = s
        if (s != null) startFromCacheLocked()
    }

    fun onFormat(h265: Boolean) = synchronized(lock) { switchCodecTypeLocked(h265) }

    /** One Annex-B access unit. [data] is only valid during this call. */
    fun onFrame(data: ByteBuffer, ptsNs: Long, h265: Boolean) {
        val len = data.remaining()
        if (len <= 0) return
        if (scratch.size < len) scratch = ByteArray(len + len / 2)
        data.get(scratch, 0, len) // the one copy out of native memory
        val nals = AnnexB.split(scratch, len, h265)
        val key = nals.any { AnnexB.isKeyFrame(it.type, h265) }
        val params = nals.any { AnnexB.isParameterSet(it.type, h265) }

        synchronized(lock) {
            switchCodecTypeLocked(h265)
            if (params) AnnexB.codecConfig(scratch, len, h265)?.let { latestConfig = it }
            if (key) {
                gop.reset()
                startFailures = 0
            }
            gop.add(scratch, len, ptsNs, key)
            stats.received(len)

            val config = latestConfig ?: return
            val running = codec
            if (running != null && !sameConfig(config, codecConfig)) {
                Log.i(TAG, "Stream parameters changed (rotation / resolution): restarting decoder")
                releaseCodecLocked()
            }
            if (codec == null) {
                startFromCacheLocked()
                return
            }
            queueLocked(scratch, len, ptsNs)
        }
    }

    fun flush() = synchronized(lock) {
        // The sender restarts its stream after a flush; decode resumes at its next key frame.
        releaseCodecLocked()
        gop.clear()
    }

    fun release() = synchronized(lock) {
        releaseCodecLocked()
        gop.clear()
        latestConfig = null
    }

    // ---------------------------------------------------------------------------------------------

    private fun switchCodecTypeLocked(h265: Boolean) {
        if (this.h265 == h265) return
        releaseCodecLocked()
        gop.clear()
        latestConfig = null
        this.h265 = h265
    }

    /** Starts a decoder and replays the cached GOP, if we have a surface and a key frame. */
    private fun startFromCacheLocked() {
        val s = surface ?: return
        val config = latestConfig ?: return
        if (!gop.startsWithKeyFrame || startFailures >= MAX_START_FAILURES) return
        val mime = if (h265) MediaFormat.MIMETYPE_VIDEO_HEVC else MediaFormat.MIMETYPE_VIDEO_AVC
        try {
            val info = pickDecoder(mime)
            val c = MediaCodec.createByCodecName(info.name)
            val caps = info.getCapabilitiesForType(mime)
            val format = MediaFormat.createVideoFormat(mime, 1920, 1080).apply {
                config.forEachIndexed { i, csd -> setByteBuffer("csd-$i", ByteBuffer.wrap(csd)) }
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, MAX_INPUT_BYTES)
                setInteger(MediaFormat.KEY_PRIORITY, 0) // realtime
                setFloat(MediaFormat.KEY_OPERATING_RATE, 120f)
                if (caps.isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_LowLatency)) {
                    setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
                }
            }
            c.configure(format, s, null, 0)
            c.setVideoScalingMode(MediaCodec.VIDEO_SCALING_MODE_SCALE_TO_FIT)
            c.start()
            codec = c
            codecConfig = config
            drain = Drain(c).also { it.start() }
            Log.i(
                TAG,
                "Decoder ${info.name} started (${if (h265) "HEVC" else "H.264"}, " +
                    "lowLatency=${caps.isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_LowLatency)}, " +
                    "replaying ${gop.count} frames)",
            )
            replaying = true
            try {
                gop.forEach { bytes, len, pts -> queueLocked(bytes, len, pts) }
            } finally {
                replaying = false
            }
        } catch (e: Exception) {
            Log.e(TAG, "Could not start the video decoder", e)
            startFailures++
            releaseCodecLocked()
        }
    }

    /**
     * Hands one access unit to the decoder. A frame is **never dropped**: H.264/HEVC P-frames
     * reference earlier frames, so one lost frame corrupts the picture (blocks, smearing) until
     * the sender's next key frame, which a Mac may not send for the rest of the session.
     * When the decoder has no free input buffer (typically while it warms up), the frame waits
     * in [pending]; the drain thread and later frames feed it as soon as space frees up.
     */
    private fun queueLocked(bytes: ByteArray, len: Int, ptsNs: Long) {
        val c = codec ?: return
        try {
            feedPendingLocked(c)
            if (pending.isEmpty() && feedOneLocked(c, bytes, len, ptsNs, INPUT_TIMEOUT_US)) return
            if (pending.size >= MAX_PENDING && !replaying) {
                // The decoder has stalled: start over from the last key frame rather than
                // queue without bound (the GOP cache already holds this frame too).
                Log.w(TAG, "Decoder stalled with ${pending.size} frames waiting; restarting from the last key frame")
                stats.dropped()
                releaseCodecLocked()
                startFromCacheLocked()
                return
            }
            pending.addLast(bytes.copyOf(len) to ptsNs)
        } catch (e: IllegalStateException) {
            // CodecException included: drop this decoder; the next frame restarts it from the
            // cached GOP (at most MAX_START_FAILURES times per key frame, so a broken stream
            // can't spin the decoder up and down on every frame).
            Log.w(TAG, "Decoder failed; restarting from the last key frame", e)
            startFailures++
            releaseCodecLocked()
        }
    }

    /** Feeds waiting frames, oldest first, while the decoder has free input buffers. */
    private fun feedPendingLocked(c: MediaCodec) {
        while (pending.isNotEmpty()) {
            val (b, pts) = pending.first()
            if (!feedOneLocked(c, b, b.size, pts, 0)) return
            pending.removeFirst()
        }
    }

    /** @return false if no input buffer became free within [timeoutUs]. */
    private fun feedOneLocked(c: MediaCodec, bytes: ByteArray, len: Int, ptsNs: Long, timeoutUs: Long): Boolean {
        val index = c.dequeueInputBuffer(timeoutUs)
        if (index < 0) return false
        val buf = c.getInputBuffer(index) ?: return false
        buf.clear()
        if (len > buf.capacity()) {
            // Can't happen with MAX_INPUT_BYTES = 2 MB at 1080p, but never wedge on it.
            c.queueInputBuffer(index, 0, 0, 0, 0)
            stats.dropped()
            return true
        }
        buf.put(bytes, 0, len)
        val ptsUs = ptsNs / 1000
        stats.queued(ptsUs)
        c.queueInputBuffer(index, 0, len, ptsUs, 0)
        return true
    }

    /** Called by the drain thread after each output: frees input buffers for waiting frames. */
    private fun feedPendingFromDrain(c: MediaCodec) = synchronized(lock) {
        if (codec === c && pending.isNotEmpty()) {
            try {
                feedPendingLocked(c)
            } catch (e: IllegalStateException) {
                // The codec is being torn down; the frame path handles recovery.
            }
        }
    }

    private fun releaseCodecLocked() {
        pending.clear()
        drain?.shutdown()
        drain = null
        codec?.let { c ->
            runCatching { c.stop() }
            runCatching { c.release() }
        }
        codec = null
        codecConfig = null
    }

    private fun sameConfig(a: List<ByteArray>, b: List<ByteArray>?): Boolean =
        b != null && a.size == b.size && a.indices.all { a[it].contentEquals(b[it]) }

    private fun pickDecoder(mime: String): MediaCodecInfo {
        val candidates = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { info ->
            !info.isEncoder && info.supportedTypes.any { it.equals(mime, ignoreCase = true) }
        }
        return candidates.firstOrNull { it.isHardwareAccelerated && !it.isSoftwareOnly }
            ?: candidates.firstOrNull()
            ?: error("no decoder for $mime")
    }

    /** Renders decoded frames as soon as they are ready and reports the picture size. */
    private inner class Drain(private val c: MediaCodec) : Thread("gc-video-drain") {
        @Volatile private var running = true

        override fun run() {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY)
            val info = MediaCodec.BufferInfo()
            while (running) {
                val index = try {
                    c.dequeueOutputBuffer(info, OUTPUT_TIMEOUT_US)
                } catch (e: IllegalStateException) {
                    break
                }
                when {
                    index >= 0 -> {
                        runCatching { c.releaseOutputBuffer(index, true) }
                        stats.rendered(info.presentationTimeUs, AirPlayEngine.nowNs() / 1000 - info.presentationTimeUs)
                    }
                    index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> reportSize(runCatching { c.outputFormat }.getOrNull())
                }
                feedPendingFromDrain(c)
            }
        }

        private fun reportSize(f: MediaFormat?) {
            f ?: return
            val w = if (f.containsKey("crop-right") && f.containsKey("crop-left")) {
                f.getInteger("crop-right") - f.getInteger("crop-left") + 1
            } else f.getInteger(MediaFormat.KEY_WIDTH)
            val h = if (f.containsKey("crop-bottom") && f.containsKey("crop-top")) {
                f.getInteger("crop-bottom") - f.getInteger("crop-top") + 1
            } else f.getInteger(MediaFormat.KEY_HEIGHT)
            Log.i(TAG, "Picture ${w}x$h")
            onVideoSize(w, h)
        }

        fun shutdown() {
            running = false
            if (currentThread() !== this) join(250)
        }
    }

    /**
     * Frames since the last key frame, so a decoder can (re)start without waiting for the sender.
     * Bounded: if a GOP outgrows [maxBytes] the cache gives up until the next key frame.
     */
    private class GopCache(private val maxBytes: Int) {
        private val frames = ArrayList<Triple<ByteArray, Int, Long>>()
        private var bytes = 0
        var startsWithKeyFrame = false
            private set
        val count get() = frames.size

        fun reset() {
            frames.clear(); bytes = 0; startsWithKeyFrame = true
        }

        fun clear() {
            frames.clear(); bytes = 0; startsWithKeyFrame = false
        }

        fun add(src: ByteArray, len: Int, pts: Long, key: Boolean) {
            if (!startsWithKeyFrame && !key) return
            if (bytes + len > maxBytes) {
                clear()
                return
            }
            frames += Triple(src.copyOf(len), len, pts)
            bytes += len
        }

        inline fun forEach(action: (ByteArray, Int, Long) -> Unit) = frames.forEach { (b, l, p) -> action(b, l, p) }
    }

    /** fps in/out, Mbit/s, drops and decode latency, logged every 5 s. */
    private class Stats {
        private val queuedAt = ConcurrentHashMap<Long, Long>()
        @Volatile private var windowStart = System.nanoTime()
        private var inFrames = 0
        private var outFrames = 0
        private var bytes = 0L
        private var drops = 0
        private var latencySumNs = 0L
        private var latencyN = 0
        private var lateSumUs = 0L
        private var lateMaxUs = 0L

        @Synchronized fun received(len: Int) {
            inFrames++; bytes += len
        }

        @Synchronized fun dropped() {
            drops++
        }

        fun queued(ptsUs: Long) {
            if (queuedAt.size > 240) queuedAt.clear()
            queuedAt[ptsUs] = System.nanoTime()
        }

        /**
         * [lateUs]: render time minus the frame's sender timestamp on our clock. The sender
         * clock is pinned to ours at the session's first frame, so this measures how much later
         * than that first frame each frame shows up: steady = no queue building, rising = delay
         * accumulating somewhere between the sender and the screen.
         */
        @Synchronized fun rendered(ptsUs: Long, lateUs: Long) {
            outFrames++
            lateSumUs += lateUs
            lateMaxUs = maxOf(lateMaxUs, lateUs)
            queuedAt.remove(ptsUs)?.let { latencySumNs += System.nanoTime() - it; latencyN++ }
            val now = System.nanoTime()
            val elapsed = now - windowStart
            if (elapsed < 5_000_000_000L) return
            val s = elapsed / 1e9
            Log.i(
                TAG,
                "in %.1f fps, out %.1f fps, %.2f Mbit/s, decode %.1f ms, late avg %.0f / max %.0f ms, dropped %d".format(
                    inFrames / s, outFrames / s, bytes * 8 / s / 1e6,
                    if (latencyN > 0) latencySumNs / latencyN / 1e6 else 0.0,
                    if (outFrames > 0) lateSumUs / outFrames / 1e3 else 0.0, lateMaxUs / 1e3, drops,
                ),
            )
            windowStart = now
            inFrames = 0; outFrames = 0; bytes = 0; drops = 0; latencySumNs = 0; latencyN = 0
            lateSumUs = 0; lateMaxUs = 0
        }
    }

    private companion object {
        const val TAG = "VideoPipeline"
        const val MAX_INPUT_BYTES = 2 * 1024 * 1024
        const val MAX_GOP_BYTES = 8 * 1024 * 1024
        const val INPUT_TIMEOUT_US = 20_000L
        const val OUTPUT_TIMEOUT_US = 10_000L
        const val MAX_START_FAILURES = 3
        const val MAX_PENDING = 120 // 2 s at 60 fps: past this the decoder is stuck, not busy
    }
}
