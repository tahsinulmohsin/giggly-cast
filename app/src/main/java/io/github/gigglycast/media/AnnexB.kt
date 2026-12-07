package io.github.gigglycast.media

/**
 * Minimal Annex-B (H.264 / HEVC byte-stream) inspection: where the NAL units are, which ones
 * carry parameter sets, and whether an access unit can start decoding (IDR / IRAP).
 *
 * Pure Kotlin on a ByteArray so it is unit-tested on the JVM.
 */
object AnnexB {

    /** One NAL unit: [start] is the first byte after the start code, [end] is exclusive. */
    data class Nal(val start: Int, val end: Int, val type: Int)

    /** Splits [data] (first [length] bytes) on 3- or 4-byte start codes. */
    fun split(data: ByteArray, length: Int = data.size, h265: Boolean): List<Nal> {
        val starts = ArrayList<Int>(4)   // index of first payload byte of each NAL
        val codeAt = ArrayList<Int>(4)   // index of the start code itself
        var i = 0
        while (i + 2 < length) {
            if (data[i].toInt() == 0 && data[i + 1].toInt() == 0) {
                if (data[i + 2].toInt() == 1) {
                    codeAt += if (i > 0 && data[i - 1].toInt() == 0) i - 1 else i
                    starts += i + 3
                    i += 3
                    continue
                }
            }
            i++
        }
        return starts.mapIndexed { n, s ->
            val end = if (n + 1 < starts.size) codeAt[n + 1] else length
            Nal(s, end, if (s < length) nalType(data[s], h265) else -1)
        }.filter { it.end > it.start }
    }

    fun nalType(header: Byte, h265: Boolean): Int =
        if (h265) (header.toInt() shr 1) and 0x3F else header.toInt() and 0x1F

    // H.264 (ITU-T H.264 Table 7-1)
    const val AVC_IDR = 5
    const val AVC_SPS = 7
    const val AVC_PPS = 8

    // HEVC (ITU-T H.265 Table 7-1)
    const val HEVC_VPS = 32
    const val HEVC_SPS = 33
    const val HEVC_PPS = 34

    fun isParameterSet(type: Int, h265: Boolean) =
        if (h265) type in HEVC_VPS..HEVC_PPS else type == AVC_SPS || type == AVC_PPS

    /** A decoder can start from this NAL: H.264 IDR, or HEVC IRAP (BLA/IDR/CRA, types 16-21). */
    fun isKeyFrame(type: Int, h265: Boolean) = if (h265) type in 16..21 else type == AVC_IDR

    /**
     * Codec-specific data for MediaFormat, each NAL keeping its 4-byte start code:
     * H.264 → csd-0 = SPS, csd-1 = PPS. HEVC → csd-0 = VPS+SPS+PPS (MediaCodec convention).
     * Returns null until every required parameter set has been seen in [data].
     */
    fun codecConfig(data: ByteArray, length: Int, h265: Boolean): List<ByteArray>? {
        val nals = split(data, length, h265)
        fun bytesOf(type: Int): ByteArray? = nals.lastOrNull { it.type == type }?.let {
            byteArrayOf(0, 0, 0, 1) + data.copyOfRange(it.start, it.end)
        }
        return if (h265) {
            val vps = bytesOf(HEVC_VPS) ?: return null
            val sps = bytesOf(HEVC_SPS) ?: return null
            val pps = bytesOf(HEVC_PPS) ?: return null
            listOf(vps + sps + pps)
        } else {
            val sps = bytesOf(AVC_SPS) ?: return null
            val pps = bytesOf(AVC_PPS) ?: return null
            listOf(sps, pps)
        }
    }
}
