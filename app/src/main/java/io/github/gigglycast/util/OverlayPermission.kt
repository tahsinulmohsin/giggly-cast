package io.github.gigglycast.util

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings

/**
 * "Display over other apps" (SYSTEM_ALERT_WINDOW).
 *
 * Why we need it: Android 10+ blocks activity starts from the background. Holding SAW is one of
 * the documented exemptions, so ReceiverService can bring MirrorActivity to the front the moment
 * an iPhone connects, even while the user is inside YouTube.
 *
 * Google TV caveat: many builds hide the per-app overlay settings page. We try the per-app page,
 * then the global list, and otherwise the UI shows the one-line adb fallback ([ADB_GRANT]).
 */
object OverlayPermission {

    fun isGranted(context: Context): Boolean = Settings.canDrawOverlays(context)

    /** Returns true if some settings screen was opened. */
    fun openSettings(context: Context): Boolean {
        val candidates = listOf(
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")),
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION),
        )
        for (intent in candidates) {
            try {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return true
            } catch (_: ActivityNotFoundException) {
                // try the next one
            } catch (_: SecurityException) {
                // some OEM settings activities are not exported to third-party callers
            }
        }
        return false
    }

    fun adbGrantCommand(context: Context): String =
        "adb shell appops set ${context.packageName} SYSTEM_ALERT_WINDOW allow"
}
