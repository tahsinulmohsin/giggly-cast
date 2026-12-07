package io.github.gigglycast.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What the receiver is doing right now. Rendered by the dashboard and the notification. */
sealed interface ReceiverStatus {
    /** Service not running; nothing advertised, no sockets open. */
    data object Stopped : ReceiverStatus

    /** Service up, Bonjour registration in flight (usually well under a second). */
    data object Starting : ReceiverStatus

    /** Advertised on the LAN and waiting for an Apple device. */
    data object Idle : ReceiverStatus

    /** An Apple device is mirroring. [peerName] comes from the RTSP session in Phase 3. */
    data class Mirroring(val peerName: String) : ReceiverStatus

    /** Unrecoverable start failure (e.g. native library missing, no network). */
    data class Error(val message: String) : ReceiverStatus
}

/**
 * Process-wide, in-memory state shared between [ReceiverService] and the UI.
 *
 * A plain StateFlow singleton instead of a bound service: no Binder/ServiceConnection objects,
 * no IPC, and the UI simply collects it. Lives exactly as long as the process.
 */
object ReceiverState {
    private val _status = MutableStateFlow<ReceiverStatus>(ReceiverStatus.Stopped)
    val status: StateFlow<ReceiverStatus> = _status.asStateFlow()

    internal fun update(newStatus: ReceiverStatus) {
        _status.value = newStatus
    }
}
