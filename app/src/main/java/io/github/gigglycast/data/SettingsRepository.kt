package io.github.gigglycast.data

import android.content.Context
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "receiver_settings")

/** Resolution/FPS caps advertised to the sender. 1080p60 is the comfortable ceiling for the S905D3G. */
enum class VideoCap(val width: Int, val height: Int, val fps: Int, val label: String) {
    P1080_60(1920, 1080, 60, "1080p · 60 fps"),
    P720_60(1280, 720, 60, "720p · 60 fps"),
}

data class ReceiverSettings(
    val deviceName: String,
    val startOnBoot: Boolean,
    val videoCap: VideoCap,
    /** Empty = no passcode. AirPlay PIN/password auth is wired up in Phase 3. */
    val passcode: String,
)

/**
 * Preferences DataStore wrapper. Phase 1 needs name + boot flag (BootReceiver reads it);
 * the Settings screen in Phase 4 edits the rest.
 */
class SettingsRepository(private val context: Context) {

    private object Keys {
        val NAME = stringPreferencesKey("device_name")
        val START_ON_BOOT = booleanPreferencesKey("start_on_boot")
        val VIDEO_CAP = intPreferencesKey("video_cap")
        val PASSCODE = stringPreferencesKey("passcode")
    }

    val settings: Flow<ReceiverSettings> = context.dataStore.data.map { p ->
        ReceiverSettings(
            deviceName = p[Keys.NAME] ?: defaultName(),
            startOnBoot = p[Keys.START_ON_BOOT] ?: false,
            videoCap = VideoCap.entries.getOrElse(p[Keys.VIDEO_CAP] ?: 0) { VideoCap.P1080_60 },
            passcode = p[Keys.PASSCODE] ?: "",
        )
    }

    suspend fun current(): ReceiverSettings = settings.first()

    suspend fun setDeviceName(name: String) {
        context.dataStore.edit { it[Keys.NAME] = name.trim().take(MAX_NAME_LEN).ifEmpty { defaultName() } }
    }

    suspend fun setStartOnBoot(enabled: Boolean) {
        context.dataStore.edit { it[Keys.START_ON_BOOT] = enabled }
    }

    suspend fun setVideoCap(cap: VideoCap) {
        context.dataStore.edit { it[Keys.VIDEO_CAP] = cap.ordinal }
    }

    suspend fun setPasscode(code: String) {
        context.dataStore.edit { it[Keys.PASSCODE] = code.filter(Char::isDigit).take(8) }
    }

    private fun defaultName(): String = "${Build.MODEL.ifBlank { "Google TV" }} AirPlay"

    companion object {
        /** mDNS instance names are limited to 63 UTF-8 bytes; keep well under that. */
        const val MAX_NAME_LEN = 40
    }
}
