package io.github.gigglycast

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import io.github.gigglycast.data.SettingsRepository

/**
 * Process entry point. Deliberately tiny: anything created here lives for the whole process
 * lifetime, and on a 2 GB device every resident MB raises our LMK kill priority.
 */
class GigglyCastApp : Application() {

    /** Lazily created so a cold BOOT_COMPLETED start doesn't pay for unused objects. */
    val settings: SettingsRepository by lazy { SettingsRepository(this) }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_RECEIVER,
            getString(R.string.notif_channel_name),
            // MIN: no sound, no heads-up, collapsed. Still satisfies the FGS notification rule.
            NotificationManager.IMPORTANCE_MIN,
        ).apply {
            description = getString(R.string.notif_channel_desc)
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    companion object {
        const val CHANNEL_RECEIVER = "receiver_status"
    }
}
