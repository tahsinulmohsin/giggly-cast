package io.github.gigglycast.media

import io.github.gigglycast.nativebridge.NativeBridge
import java.io.Closeable
import java.nio.ByteBuffer

/**
 * Apple Lossless decoder (Apple's reference implementation, compiled into libgigglycast).
 * Android's MediaCodec has no ALAC decoder; AirPlay uses ALAC for audio-only streams.
 */
class AlacDecoder private constructor(private var handle: Long) : Closeable {

    /** Room for one 352-sample stereo 16-bit packet; reused for every frame. */
    val pcm = ByteArray(FRAME_SAMPLES * 2 * 2)

    /**
     * Decodes one packet from a direct [input] buffer into [pcm].
     * @return bytes of PCM written, or -1 if the packet was corrupt.
     */
    fun decode(input: ByteBuffer): Int {
        check(handle != 0L) { "closed" }
        require(input.isDirect)
        return nativeDecode(handle, input, input.remaining(), pcm)
    }

    override fun close() {
        if (handle != 0L) nativeDestroy(handle)
        handle = 0
    }

    companion object {
        const val FRAME_SAMPLES = 352

        /**
         * AirPlay's fixed ALAC magic cookie (an 'alac' atom wrapping ALACSpecificConfig):
         * 352 samples/packet, 16-bit, pb 40, mb 10, kb 14, stereo, maxRun 255, 44100 Hz.
         * Same bytes UxPlay hands to its decoder.
         */
        val AIRPLAY_COOKIE: ByteArray = intArrayOf(
            0x00, 0x00, 0x00, 0x24, 0x61, 0x6c, 0x61, 0x63, 0x00, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x01, 0x60, 0x00, 0x10, 0x28, 0x0a, 0x0e, 0x02, 0x00, 0xff,
            0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0xac, 0x44,
        ).map { it.toByte() }.toByteArray()

        fun create(cookie: ByteArray = AIRPLAY_COOKIE): AlacDecoder {
            check(NativeBridge.load().isSuccess) { "native library unavailable" }
            val h = nativeCreate(cookie)
            check(h != 0L) { "ALAC decoder rejected the stream configuration" }
            return AlacDecoder(h)
        }

        @JvmStatic private external fun nativeCreate(cookie: ByteArray): Long
        @JvmStatic private external fun nativeDecode(handle: Long, input: ByteBuffer, len: Int, out: ByteArray): Int
        @JvmStatic private external fun nativeDestroy(handle: Long)
    }
}
