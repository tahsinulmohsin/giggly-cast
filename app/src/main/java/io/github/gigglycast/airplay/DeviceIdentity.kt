package io.github.gigglycast.airplay

import android.content.Context
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.File
import java.security.SecureRandom

/**
 * Who this receiver is, as far as Apple devices are concerned. Created once, then never changed:
 * iPhones remember receivers by `deviceid` and `pk`, so rotating either would make the TV look
 * like a brand-new device.
 *
 * - [mac]: a random, *locally administered* unicast MAC used as the AirPlay device id. Android
 *   hides the real Wi-Fi MAC from apps, and AirPlay only needs a stable 48-bit id.
 * - [keyFile]: PEM file with the Ed25519 pairing key. The native engine creates it on first start
 *   and publishes its public half as `pk`. It never leaves app-private storage.
 */
class DeviceIdentity(val mac: ByteArray, val keyFile: File) {
    init {
        require(mac.size == 6)
    }

    /** e.g. `"AA:BB:CC:DD:EE:FF"`, the form used in the `deviceid` TXT record. */
    val deviceId: String get() = mac.joinToString(":") { "%02X".format(it) }

    /** e.g. `"AABBCCDDEEFF"`, the prefix of the `_raop._tcp` instance name. */
    val raopPrefix: String get() = mac.joinToString("") { "%02X".format(it) }

    companion object {
        /** Clears the multicast bit and sets the locally-administered bit (IEEE 802 §8.2). */
        fun randomMac(random: SecureRandom): ByteArray = ByteArray(6).also {
            random.nextBytes(it)
            it[0] = ((it[0].toInt() and 0xFC) or 0x02).toByte()
        }
    }
}

private val Context.identityStore: DataStore<Preferences> by preferencesDataStore(name = "device_identity")

/** Loads the persistent identity, creating it on first use. */
class IdentityRepository(private val context: Context) {

    private object Keys {
        val MAC = stringPreferencesKey("mac")
    }

    suspend fun loadOrCreate(): DeviceIdentity {
        var mac: ByteArray? = null
        context.identityStore.edit { p ->
            mac = p[Keys.MAC]
                ?.let { runCatching { Base64.decode(it, Base64.NO_WRAP) }.getOrNull() }
                ?.takeIf { it.size == 6 }
                ?: DeviceIdentity.randomMac(SecureRandom()).also {
                    p[Keys.MAC] = Base64.encodeToString(it, Base64.NO_WRAP)
                }
        }
        return DeviceIdentity(checkNotNull(mac), File(context.noBackupFilesDir, "airplay_pairing_key.pem"))
    }
}
