package io.github.gigglycast.media

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnnexBTest {

    private fun b(vararg v: Int) = v.map { it.toByte() }.toByteArray()
    private val sc4 = b(0, 0, 0, 1)
    private val sc3 = b(0, 0, 1)

    // H.264: SPS (0x67), PPS (0x68), IDR slice (0x65)
    private val sps = b(0x67, 0x64, 0x00, 0x28, 0xAC)
    private val pps = b(0x68, 0xEE, 0x3C, 0x80)
    private val idr = b(0x65, 0x88, 0x84, 0x00, 0x33)
    private val pSlice = b(0x41, 0x9A, 0x02)

    @Test fun splits_on_3_and_4_byte_start_codes() {
        val au = sc4 + sps + sc3 + pps + sc4 + idr
        val nals = AnnexB.split(au, h265 = false)
        assertEquals(listOf(AnnexB.AVC_SPS, AnnexB.AVC_PPS, AnnexB.AVC_IDR), nals.map { it.type })
        assertArrayEquals(sps, au.copyOfRange(nals[0].start, nals[0].end))
        assertArrayEquals(pps, au.copyOfRange(nals[1].start, nals[1].end))
        assertArrayEquals(idr, au.copyOfRange(nals[2].start, nals[2].end))
    }

    @Test fun respects_length_argument() {
        val au = sc4 + idr + b(0, 0, 0, 1, 0x41)
        assertEquals(1, AnnexB.split(au, length = 4 + idr.size, h265 = false).size)
    }

    @Test fun h264_key_frames_and_parameter_sets() {
        assertTrue(AnnexB.isKeyFrame(AnnexB.AVC_IDR, false))
        assertFalse(AnnexB.isKeyFrame(AnnexB.nalType(pSlice[0], false), false))
        assertTrue(AnnexB.isParameterSet(AnnexB.AVC_SPS, false))
        assertTrue(AnnexB.isParameterSet(AnnexB.AVC_PPS, false))
    }

    @Test fun h264_codec_config_is_sps_then_pps_with_start_codes() {
        val au = sc4 + sps + sc4 + pps + sc4 + idr
        val csd = AnnexB.codecConfig(au, au.size, h265 = false)!!
        assertEquals(2, csd.size)
        assertArrayEquals(sc4 + sps, csd[0])
        assertArrayEquals(sc4 + pps, csd[1])
    }

    @Test fun codec_config_needs_every_parameter_set() {
        assertNull(AnnexB.codecConfig(sc4 + sps + sc4 + idr, 4 + sps.size + 4 + idr.size, h265 = false))
    }

    @Test fun hevc_types_and_config() {
        // HEVC NAL header: type in bits 1..6 of the first byte. VPS=32 (0x40), SPS=33 (0x42), PPS=34 (0x44), IDR_W_RADL=19 (0x26)
        val vps = b(0x40, 0x01, 0x0C)
        val hsps = b(0x42, 0x01, 0x01)
        val hpps = b(0x44, 0x01, 0xC1)
        val hidr = b(0x26, 0x01, 0xAF)
        val au = sc4 + vps + sc4 + hsps + sc4 + hpps + sc4 + hidr
        val types = AnnexB.split(au, h265 = true).map { it.type }
        assertEquals(listOf(32, 33, 34, 19), types)
        assertTrue(AnnexB.isKeyFrame(19, true))
        val csd = AnnexB.codecConfig(au, au.size, h265 = true)!!
        assertEquals(1, csd.size)
        assertArrayEquals(sc4 + vps + sc4 + hsps + sc4 + hpps, csd[0])
    }
}
