package io.github.gigglycast.nativebridge

import java.nio.ByteBuffer

/**
 * Kotlin face of the native AirPlay engine (UxPlay's lib/raop, see cpp/engine/gc_engine.cpp).
 *
 * The engine terminates the whole AirPlay protocol (RTSP/HTTP control, SRP + Ed25519 pairing,
 * FairPlay key exchange, stream decryption, RTP reassembly, NTP clock sync) and hands us
 * decrypted, still-compressed media. Only one engine runs per process.
 */
object AirPlayEngine {

    /**
     * Called from the engine's own threads, never the main thread. Keep work short: the
     * video/audio callbacks sit on the receive path of a 60 fps stream.
     *
     * Method names and signatures are looked up from native code; R8 keeps them (proguard-rules.pro).
     */
    interface Listener {
        /** An Apple device asks to connect. Return false to refuse it. */
        fun onClientRequest(deviceId: String?, model: String?, name: String?): Boolean

        /** Number of open AirPlay control connections. */
        fun onConnectionCount(open: Int)

        /** The sender announced its stream. Return false if we can't decode it (connection drops). */
        fun onVideoFormat(h265: Boolean, width: Int, height: Int): Boolean

        /**
         * One access unit of Annex-B NAL units (SPS/PPS arrive in-band before key frames).
         * [data] wraps native memory and is valid **only until this call returns**.
         * [ptsNs] is on the engine clock ([nowNs]).
         */
        fun onVideoFrame(data: ByteBuffer, ptsNs: Long, h265: Boolean, nalCount: Int)

        /**
         * One compressed audio frame. [codecType]: 1 PCM, 2 ALAC, 4 AAC-LC, 8 AAC-ELD.
         * Same lifetime rule as [onVideoFrame].
         */
        fun onAudioFrame(codecType: Int, data: ByteBuffer, ptsNs: Long)

        fun onVideoFlush()
        fun onAudioFlush()

        /** Sender volume in dB: -30..0, or -144 for mute. */
        fun onVolume(volumeDb: Float)

        /** Screen-mirroring video started (true) or stopped (false). */
        fun onMirroring(running: Boolean)

        /** The engine dropped the session: 1 = network lost, 2 = unsupported HLS source. */
        fun onConnectionReset(reason: Int)
    }

    data class Started(val port: Int, val airplayTxt: ByteArray, val raopTxt: ByteArray)

    /**
     * Starts the engine and returns the port it listens on plus the TXT records to publish.
     * @param keyFile PEM file holding the receiver's Ed25519 pairing key; created on first run.
     * @param password empty for none; otherwise iPhones prompt for it (AirPlay password mode).
     * @throws IllegalStateException with the engine's reason if it can't start.
     */
    fun start(
        listener: Listener,
        name: String,
        hardwareAddress: ByteArray,
        keyFile: String,
        password: String,
        width: Int,
        height: Int,
        fps: Int,
        port: Int = DEFAULT_PORT,
    ): Started {
        require(hardwareAddress.size == 6)
        check(NativeBridge.load().isSuccess) { "native library unavailable" }
        val boundPort = nativeStart(listener, name, hardwareAddress, keyFile, password, width, height, fps, port)
        return Started(
            port = boundPort,
            airplayTxt = checkNotNull(nativeAirplayTxt()),
            raopTxt = checkNotNull(nativeRaopTxt()),
        )
    }

    /** Stops the engine and closes every session. Safe to call when not running. */
    fun stop() {
        if (NativeBridge.load().isSuccess) nativeStop()
    }

    /** The engine's clock in ns: the time base of every pts passed to [Listener]. */
    fun nowNs(): Long = nativeNowNs()

    /** AirPlay's conventional control port; iOS also finds us on any other via Bonjour. */
    const val DEFAULT_PORT = 7000

    @JvmStatic private external fun nativeStart(
        listener: Listener, name: String, mac: ByteArray, keyFile: String, password: String,
        width: Int, height: Int, fps: Int, port: Int,
    ): Int

    @JvmStatic private external fun nativeStop()
    @JvmStatic private external fun nativeAirplayTxt(): ByteArray?
    @JvmStatic private external fun nativeRaopTxt(): ByteArray?
    @JvmStatic private external fun nativeNowNs(): Long
}
