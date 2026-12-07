package io.github.gigglycast.airplay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.SecureRandom

class AirPlayTxtTest {

    private val identity = DeviceIdentity(
        mac = byteArrayOf(0x02, 0x1A, 0x2B, 0x3C, 0x4D, 0x5E),
        keyFile = File("unused.pem"),
    )

    /** Encodes key=value pairs the way engine/dnssd_android.c does (RFC 6763 §6). */
    private fun wire(vararg kv: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        kv.forEach { (k, v) ->
            val b = "$k=$v".toByteArray()
            out.write(b.size)
            out.write(b)
        }
        return out.toByteArray()
    }

    @Test fun identity_formats() {
        assertEquals("02:1A:2B:3C:4D:5E", identity.deviceId)
        assertEquals("021A2B3C4D5E", identity.raopPrefix)
    }

    @Test fun parses_engine_txt_in_order() {
        val pk = "d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a"
        val txt = AirPlayTxt.parse(
            wire(
                "deviceid" to "02:1A:2B:3C:4D:5E",
                "features" to "0x5A7FFEE6,0x0",
                "pw" to "false",
                "flags" to "0x4",
                "model" to "AppleTV3,2",
                "pk" to pk,
                "pi" to "2e388006-13ba-4041-9a67-25dd4a43d536",
                "srcvers" to "220.68",
                "vv" to "2",
            ),
        )
        assertEquals(listOf("deviceid", "features", "pw", "flags", "model", "pk", "pi", "srcvers", "vv"), txt.keys.toList())
        assertEquals("0x5A7FFEE6,0x0", txt["features"])
        assertEquals(pk, txt["pk"])
    }

    @Test fun parse_handles_empty_values_and_bare_keys() {
        val raw = byteArrayOf(3, 'a'.code.toByte(), '='.code.toByte(), 'b'.code.toByte(), 2, 'k'.code.toByte(), '='.code.toByte(), 1, 'z'.code.toByte())
        assertEquals(mapOf("a" to "b", "k" to "", "z" to ""), AirPlayTxt.parse(raw))
    }

    @Test fun parse_rejects_truncated_records() {
        assertThrows(IllegalArgumentException::class.java) { AirPlayTxt.parse(byteArrayOf(10, 'a'.code.toByte())) }
    }

    @Test fun services_are_named_like_an_apple_tv() {
        val txt = wire("vv" to "2")
        val airplay = AirPlayTxt.airplay("Living Room TV", 7000, txt)
        val raop = AirPlayTxt.raop(identity, "Living Room TV", 7000, txt)
        assertEquals("_airplay._tcp", airplay.type)
        assertEquals("Living Room TV", airplay.name)
        assertEquals("_raop._tcp", raop.type)
        assertEquals("021A2B3C4D5E@Living Room TV", raop.name)
        assertEquals(7000, raop.port)
    }

    @Test fun names_are_clipped_to_63_bytes_without_splitting_characters() {
        val bangla = "বসার ঘরের টিভি ".repeat(6) // 3 bytes per letter
        val clipped = AirPlayTxt.clipName(bangla)
        assertTrue(clipped.toByteArray().size <= 50)
        assertTrue(bangla.startsWith(clipped))
        val raopName = AirPlayTxt.raop(identity, clipped, 7000, ByteArray(0)).name
        assertTrue(raopName.toByteArray().size <= 63)
        assertEquals("Giggly Cast", AirPlayTxt.clipName("   "))
        assertEquals("Short", AirPlayTxt.clipName("Short"))
    }

    @Test fun random_mac_is_unicast_and_locally_administered() {
        val r = SecureRandom()
        repeat(200) {
            val b0 = DeviceIdentity.randomMac(r)[0].toInt()
            assertFalse("multicast bit set", b0 and 0x01 != 0)
            assertTrue("local bit clear", b0 and 0x02 != 0)
        }
    }
}
