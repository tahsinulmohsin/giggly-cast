package io.github.gigglycast.airplay

/**
 * Bonjour service definitions for the receiver.
 *
 * The TXT records themselves come from the native engine (UxPlay's dnssd records, built in
 * cpp/engine/dnssd_android.c) because the engine repeats them, along with `pk` and `features`,
 * in its GET /info replies; publishing anything else would contradict it mid-handshake.
 * This file only names the services and converts the DNS wire format for NsdManager.
 *
 * Pure Kotlin with no Android types, so it is unit-tested on the JVM.
 */
object AirPlayTxt {

    const val AIRPLAY_TYPE = "_airplay._tcp"
    const val RAOP_TYPE = "_raop._tcp"

    data class Service(val type: String, val name: String, val port: Int, val txt: Map<String, String>)

    /** `_airplay._tcp`: screen mirroring and video. The instance name is the user-facing name. */
    fun airplay(name: String, port: Int, wireTxt: ByteArray) =
        Service(AIRPLAY_TYPE, name, port, parse(wireTxt))

    /**
     * `_raop._tcp`: audio. The instance name must be `<deviceid-without-colons>@<name>`; that is
     * how senders tie the audio and video services together as one device.
     */
    fun raop(identity: DeviceIdentity, name: String, port: Int, wireTxt: ByteArray) =
        Service(RAOP_TYPE, "${identity.raopPrefix}@$name", port, parse(wireTxt))

    /**
     * Decodes DNS-SD TXT wire format (RFC 6763 §6): a sequence of length-prefixed
     * `key=value` strings. Insertion order is kept; a malformed record throws.
     */
    fun parse(wire: ByteArray): LinkedHashMap<String, String> {
        val out = LinkedHashMap<String, String>()
        var i = 0
        while (i < wire.size) {
            val len = wire[i].toInt() and 0xFF
            i++
            require(i + len <= wire.size) { "TXT string overruns record at offset ${i - 1}" }
            val entry = String(wire, i, len, Charsets.UTF_8)
            i += len
            if (entry.isEmpty()) continue
            val eq = entry.indexOf('=')
            if (eq < 0) out[entry] = "" else out[entry.substring(0, eq)] = entry.substring(eq + 1)
        }
        return out
    }

    /**
     * DNS-SD instance names are at most 63 UTF-8 bytes. The RAOP name spends 13 bytes on the
     * "AABBCCDDEEFF@" prefix, so the user-facing name is clipped to 50 bytes without splitting
     * a multi-byte character (Bangla names are 3 bytes per letter).
     */
    fun clipName(name: String, maxBytes: Int = 50): String {
        val trimmed = name.trim().ifEmpty { "Giggly Cast" }
        if (trimmed.toByteArray(Charsets.UTF_8).size <= maxBytes) return trimmed
        val sb = StringBuilder()
        var bytes = 0
        var i = 0
        while (i < trimmed.length) {
            val cp = trimmed.codePointAt(i)
            val chunk = String(Character.toChars(cp))
            val n = chunk.toByteArray(Charsets.UTF_8).size
            if (bytes + n > maxBytes) break
            sb.append(chunk)
            bytes += n
            i += Character.charCount(cp)
        }
        return sb.toString().trimEnd()
    }
}
