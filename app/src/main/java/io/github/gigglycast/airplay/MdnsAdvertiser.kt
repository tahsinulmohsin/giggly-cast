package io.github.gigglycast.airplay

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log

/**
 * Publishes the `_airplay._tcp` + `_raop._tcp` pair through Android's own mDNS stack
 * (NsdManager). Using the system responder instead of bundling one means no extra
 * socket on UDP 5353, no conflict with Google Cast's own mDNS traffic, and nothing more
 * in memory: the system_server already runs it.
 *
 * Threading: NsdManager callbacks arrive on a binder thread; all public methods are
 * @Synchronized so start/stop from the service and callbacks can't interleave.
 */
class MdnsAdvertiser(context: Context, private val onEvent: (Event) -> Unit) {

    sealed interface Event {
        /** Both services are live. [airplayName] may differ from the request after a name conflict. */
        data class Published(val airplayName: String) : Event
        data class Failed(val serviceType: String, val errorCode: Int) : Event
    }

    private val nsd = context.applicationContext.getSystemService(NsdManager::class.java)

    private var airplayListener: Listener? = null
    private var raopListener: Listener? = null
    private var publishedAirplayName: String? = null
    private var raopUp = false

    /** Publishes [raop] and [airplay] (built from the engine's TXT records by [AirPlayTxt]). */
    @Synchronized
    fun start(raop: AirPlayTxt.Service, airplay: AirPlayTxt.Service) {
        stop()
        for (svc in listOf(raop, airplay)) {
            val info = NsdServiceInfo().apply {
                serviceName = svc.name
                serviceType = svc.type
                port = svc.port
                svc.txt.forEach { (k, v) -> setAttribute(k, v) }
            }
            val listener = Listener(svc.type)
            if (svc.type == AirPlayTxt.AIRPLAY_TYPE) airplayListener = listener else raopListener = listener
            Log.i(TAG, "Registering ${svc.type} '${svc.name}' on port ${svc.port} (${svc.txt.size} TXT keys)")
            nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        }
    }

    @Synchronized
    fun stop() {
        listOfNotNull(airplayListener, raopListener).forEach { l ->
            if (l.registered) {
                runCatching { nsd.unregisterService(l) }
                    .onFailure { Log.w(TAG, "unregister ${l.type} failed", it) }
            }
        }
        airplayListener = null
        raopListener = null
        publishedAirplayName = null
        raopUp = false
    }

    @Synchronized
    private fun onRegistered(listener: Listener, info: NsdServiceInfo) {
        // A late callback from a registration we've already replaced: undo it.
        if (listener !== airplayListener && listener !== raopListener) {
            runCatching { nsd.unregisterService(listener) }
            return
        }
        Log.i(TAG, "Registered ${listener.type} as '${info.serviceName}'")
        if (listener.type == AirPlayTxt.AIRPLAY_TYPE) publishedAirplayName = info.serviceName else raopUp = true
        val name = publishedAirplayName
        if (name != null && raopUp) onEvent(Event.Published(name))
    }

    @Synchronized
    private fun onFailed(listener: Listener, errorCode: Int) {
        if (listener !== airplayListener && listener !== raopListener) return
        Log.e(TAG, "Registration of ${listener.type} failed: $errorCode")
        onEvent(Event.Failed(listener.type, errorCode))
    }

    /** One listener per registration: NsdManager refuses to reuse a listener. */
    private inner class Listener(val type: String) : NsdManager.RegistrationListener {
        @Volatile var registered = false

        override fun onServiceRegistered(info: NsdServiceInfo) {
            registered = true
            onRegistered(this, info)
        }

        override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) = onFailed(this, errorCode)

        override fun onServiceUnregistered(info: NsdServiceInfo) {
            registered = false
            Log.i(TAG, "Unregistered $type")
        }

        override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) {
            Log.w(TAG, "Unregistration of $type failed: $errorCode")
        }
    }

    private companion object {
        const val TAG = "MdnsAdvertiser"
    }
}
