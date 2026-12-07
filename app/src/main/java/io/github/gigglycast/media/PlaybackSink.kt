package io.github.gigglycast.media

import android.view.Surface
import io.github.gigglycast.airplay.AirPlaySession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer

/** Routes engine media into the video and audio pipelines. */
class PlaybackSink : AirPlaySession.MediaSink {

    private val video = VideoPipeline { w, h -> MirrorDisplay.reportVideoSize(w, h) }
    private val audio = AudioPipeline()

    init {
        MirrorDisplay.bind(video)
    }

    override fun onVideoFormat(h265: Boolean, width: Int, height: Int) = video.onFormat(h265)
    override fun onVideo(data: ByteBuffer, ptsNs: Long, h265: Boolean) = video.onFrame(data, ptsNs, h265)
    override fun onAudio(codecType: Int, data: ByteBuffer, ptsNs: Long) = audio.onFrame(codecType, data, ptsNs)
    override fun onVolume(volumeDb: Float) = audio.setVolume(volumeDb)
    override fun flushVideo() = video.flush()
    override fun flushAudio() = audio.flush()

    /** Session over: free the decoders and the AudioTrack (they hold native and DSP memory). */
    override fun stop() {
        video.release()
        audio.release()
        MirrorDisplay.clearVideoSize()
    }
}

/**
 * Meeting point between the mirror screen (which owns the Surface) and the video pipeline
 * (which lives in the service). Either side may appear first.
 */
object MirrorDisplay {
    private var pipeline: VideoPipeline? = null
    private var surface: Surface? = null

    private val _videoSize = MutableStateFlow<Pair<Int, Int>?>(null)
    /** Decoded picture size, for letter/pillar-boxing. Null until the first frame decodes. */
    val videoSize: StateFlow<Pair<Int, Int>?> = _videoSize.asStateFlow()

    @Synchronized
    fun bind(p: VideoPipeline) {
        pipeline = p
        surface?.let { p.setSurface(it) }
    }

    @Synchronized
    fun attachSurface(s: Surface) {
        surface = s
        pipeline?.setSurface(s)
    }

    @Synchronized
    fun detachSurface() {
        surface = null
        pipeline?.setSurface(null)
    }

    fun reportVideoSize(w: Int, h: Int) {
        if (w > 0 && h > 0) _videoSize.value = w to h
    }

    fun clearVideoSize() {
        _videoSize.value = null
    }
}
