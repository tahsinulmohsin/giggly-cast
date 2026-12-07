package io.github.gigglycast.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import io.github.gigglycast.GigglyCastApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Starts the receiver after boot when the user enabled "Start on Boot".
 * BOOT_COMPLETED is one of the documented exemptions from Android 12's
 * "no foreground-service start from background" rule, so this is allowed on API 31–34.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return

        // DataStore read is async; goAsync() keeps the broadcast alive (up to ~10 s) while we read.
        val pending = goAsync()
        val app = context.applicationContext as GigglyCastApp
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (app.settings.current().startOnBoot) {
                    Log.i(TAG, "Start-on-boot enabled, starting receiver")
                    ReceiverService.start(app)
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Boot start failed", t)
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val TAG = "BootReceiver"
    }
}
