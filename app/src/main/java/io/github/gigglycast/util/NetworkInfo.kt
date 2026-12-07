package io.github.gigglycast.util

import android.content.Context
import android.net.ConnectivityManager
import java.net.Inet4Address

object NetworkInfo {
    /**
     * IPv4 address of the active network (Wi-Fi or the Ethernet adapter), or null when offline.
     * Uses LinkProperties instead of the deprecated WifiManager.connectionInfo so it also works on
     * the Chromecast's USB-C Ethernet dongle.
     */
    fun localIpv4(context: Context): String? {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val network = cm.activeNetwork ?: return null
        val link = cm.getLinkProperties(network) ?: return null
        return link.linkAddresses
            .map { it.address }
            .firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
            ?.hostAddress
    }
}
