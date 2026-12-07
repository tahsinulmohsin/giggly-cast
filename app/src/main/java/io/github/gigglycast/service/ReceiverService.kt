package io.github.gigglycast.service

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import io.github.gigglycast.GigglyCastApp
import io.github.gigglycast.R
import io.github.gigglycast.airplay.AirPlaySession
import io.github.gigglycast.airplay.AirPlayTxt
import io.github.gigglycast.airplay.IdentityRepository
import io.github.gigglycast.airplay.MdnsAdvertiser
import io.github.gigglycast.nativebridge.AirPlayEngine
import io.github.gigglycast.nativebridge.NativeBridge
import io.github.gigglycast.media.PlaybackSink
import io.github.gigglycast.ui.MainActivity
import io.github.gigglycast.ui.MirrorActivity
import io.github.gigglycast.util.NetworkInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Long-lived foreground service that owns every receiver resource:
 *  - the Wi-Fi multicast lock (mDNS needs it, or the Wi-Fi driver filters 224.0.0.251 traffic),
 *  - the mDNS advertisement (`_airplay._tcp` + `_raop._tcp`, see [MdnsAdvertiser]),
 *  - the native AirPlay/RTSP engine (Phase 3),
 *  - launching MirrorActivity when a session starts (Phase 4).
 *
 * FGS type strategy:
 *  - While idle we only claim `connectedDevice` (waiting for a phone/Mac to connect).
 *  - When a mirroring session begins we re-call startForeground() with
 *    `connectedDevice|mediaPlayback` (see [promoteForPlayback]) so the system treats us as active
 *    media and the LMK keeps us at the perceptible priority level.
 */
class ReceiverService : LifecycleService() {

    private var multicastLock: WifiManager.MulticastLock? = null
    private var advertiser: MdnsAdvertiser? = null
    private var advertiseJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        Log.i(TAG, "onCreate")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)

        if (intent?.action == ACTION_STOP) {
            stopReceiver()
            return START_NOT_STICKY
        }

        // Must be called within 5 s of startForegroundService(), before any slow work.
        goForeground(idleTypes(), getString(R.string.notif_idle))

        if (ReceiverState.status.value is ReceiverStatus.Stopped ||
            ReceiverState.status.value is ReceiverStatus.Error
        ) {
            startReceiver()
        }
        // If LMK kills us, ask the system to recreate the service (intent will be null).
        return START_STICKY
    }

    private fun startReceiver() {
        // 1. Native engine must be loadable; fail loudly instead of advertising a dead receiver.
        val engine = NativeBridge.load()
        if (engine.isFailure) {
            val msg = "Native engine failed to load: ${engine.exceptionOrNull()?.message}"
            Log.e(TAG, msg)
            ReceiverState.update(ReceiverStatus.Error(msg))
            return
        }

        // 2. Bonjour is pointless without a LAN address.
        if (NetworkInfo.localIpv4(this) == null) {
            ReceiverState.update(ReceiverStatus.Error(getString(R.string.error_no_network)))
            updateNotification(getString(R.string.error_no_network))
            return
        }

        // 3. Multicast lock, or the Wi-Fi driver may drop mDNS queries from iPhones.
        acquireMulticastLock()
        ReceiverState.update(ReceiverStatus.Starting)

        // 4. Run the engine and advertise what it built. Name, passcode and quality are baked
        //    into the engine (and its TXT records), so a change in Settings restarts both.
        advertiseJob?.cancel()
        advertiseJob = lifecycleScope.launch {
            val identity = withContext(Dispatchers.IO) { IdentityRepository(applicationContext).loadOrCreate() }
            val advertiser = MdnsAdvertiser(applicationContext, ::onAdvertiserEvent).also { advertiser = it }

            (application as GigglyCastApp).settings.settings
                .map { Triple(AirPlayTxt.clipName(it.deviceName), it.passcode, it.videoCap) }
                .distinctUntilChanged()
                .collect { (name, passcode, cap) ->
                    advertiser.stop()
                    val started = withContext(Dispatchers.IO) {
                        AirPlayEngine.stop()
                        runCatching {
                            AirPlayEngine.start(
                                listener = session,
                                name = name,
                                hardwareAddress = identity.mac,
                                keyFile = identity.keyFile.absolutePath,
                                password = passcode,
                                width = cap.width,
                                height = cap.height,
                                fps = cap.fps,
                            )
                        }
                    }
                    started.onSuccess { s ->
                        Log.i(TAG, "Engine up on port ${s.port} as '$name' (${identity.deviceId}, ${cap.label})")
                        advertiser.start(
                            raop = AirPlayTxt.raop(identity, name, s.port, s.raopTxt),
                            airplay = AirPlayTxt.airplay(name, s.port, s.airplayTxt),
                        )
                    }.onFailure { t ->
                        Log.e(TAG, "Engine failed to start", t)
                        val msg = getString(R.string.error_engine, t.message ?: t.javaClass.simpleName)
                        ReceiverState.update(ReceiverStatus.Error(msg))
                        updateNotification(msg)
                    }
                }
        }
    }

    /** Session events arrive on engine threads; state and notifications are touched on main. */
    private val session = AirPlaySession(sink = PlaybackSink(), events = object : AirPlaySession.Events {
        override fun onSenderConnecting(name: String) {
            Log.i(TAG, "Sender connecting: $name")
        }

        override fun onMirroringStarted(senderName: String) {
            lifecycleScope.launch {
                promoteForPlayback(senderName)
                // Android 10+ blocks activity starts from the background unless we hold
                // "Display over other apps"; the home screen explains how to grant it.
                if (!MirrorActivity.launch(this@ReceiverService)) {
                    Log.w(TAG, "Mirror screen blocked; open Giggly Cast to see the picture")
                }
            }
        }

        override fun onMirroringStopped() {
            lifecycleScope.launch { demoteToIdle() }
        }

        override fun onSenderLost() {
            lifecycleScope.launch { demoteToIdle() }
        }
    })

    private fun demoteToIdle() {
        if (ReceiverState.status.value !is ReceiverStatus.Mirroring) return
        ReceiverState.update(ReceiverStatus.Idle)
        goForeground(idleTypes(), getString(R.string.notif_idle))
    }

    /** NsdManager callbacks arrive on a binder thread; hop to main before touching state. */
    private fun onAdvertiserEvent(event: MdnsAdvertiser.Event) {
        lifecycleScope.launch {
            when (event) {
                is MdnsAdvertiser.Event.Published -> {
                    // Keep "Mirroring" if a session is already running (Phase 3+).
                    if (ReceiverState.status.value !is ReceiverStatus.Mirroring) {
                        ReceiverState.update(ReceiverStatus.Idle)
                    }
                    updateNotification(getString(R.string.notif_idle_named, event.airplayName))
                }
                is MdnsAdvertiser.Event.Failed -> {
                    val msg = getString(R.string.error_mdns, event.errorCode)
                    ReceiverState.update(ReceiverStatus.Error(msg))
                    updateNotification(msg)
                }
            }
        }
    }

    private fun stopReceiver() {
        Log.i(TAG, "Stopping receiver")
        stopAdvertising()
        releaseMulticastLock()
        ReceiverState.update(ReceiverStatus.Stopped)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun stopAdvertising() {
        advertiseJob?.cancel()
        advertiseJob = null
        advertiser?.stop()
        advertiser = null
        // Joins the engine's threads; quick when idle, and the service is going away anyway.
        AirPlayEngine.stop()
    }

    override fun onDestroy() {
        stopAdvertising()
        releaseMulticastLock()
        if (ReceiverState.status.value !is ReceiverStatus.Error) {
            ReceiverState.update(ReceiverStatus.Stopped)
        }
        super.onDestroy()
    }

    // ---------------------------------------------------------------------------------------------
    // Foreground / notification
    // ---------------------------------------------------------------------------------------------

    private fun idleTypes(): Int = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE

    /** Mirroring started: claim mediaPlayback too, so the LMK treats us as active media. */
    private fun promoteForPlayback(peerName: String) {
        val types = idleTypes() or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        goForeground(types, getString(R.string.notif_mirroring, peerName))
        ReceiverState.update(ReceiverStatus.Mirroring(peerName))
    }

    private fun goForeground(types: Int, text: String) {
        ServiceCompat.startForeground(this, NOTIF_ID, buildNotification(text), types)
    }

    private fun updateNotification(text: String) {
        val nm = getSystemService(android.app.NotificationManager::class.java)
        nm.notify(NOTIF_ID, buildNotification(text))
    }

    private fun buildNotification(text: String): Notification {
        val openUi = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this, 1,
            Intent(this, ReceiverService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, GigglyCastApp.CHANNEL_RECEIVER)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setContentIntent(openUi)
            .addAction(0, getString(R.string.action_stop), stop)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    // ---------------------------------------------------------------------------------------------
    // Multicast lock
    // ---------------------------------------------------------------------------------------------

    private fun acquireMulticastLock() {
        if (multicastLock?.isHeld == true) return
        val wifi = applicationContext.getSystemService(WifiManager::class.java) ?: return
        multicastLock = wifi.createMulticastLock(TAG).apply {
            setReferenceCounted(false)
            acquire()
        }
        Log.i(TAG, "Multicast lock acquired")
    }

    private fun releaseMulticastLock() {
        multicastLock?.let { if (it.isHeld) it.release() }
        multicastLock = null
    }

    companion object {
        private const val TAG = "ReceiverService"
        private const val NOTIF_ID = 1001
        const val ACTION_STOP = "io.github.gigglycast.action.STOP"

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, ReceiverService::class.java))
        }

        fun stop(context: Context) {
            // Deliver STOP through onStartCommand so foreground state is torn down in one place.
            context.startService(Intent(context, ReceiverService::class.java).setAction(ACTION_STOP))
        }
    }
}
