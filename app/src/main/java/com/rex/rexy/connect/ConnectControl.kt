package com.rex.rexy.connect

import android.content.Context
import android.hardware.usb.UsbManager
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull

internal object ConnectControl {
    enum class Phase { Disconnected, Connecting, Pairing, Connected, Reconnecting, Error }

    data class Pairing(val id: Long, val fingerprint: String)
    data class State(
        val phase: Phase = Phase.Disconnected,
        val phone: String? = null,
        val trusted: String? = null,
        val pending: Pairing? = null,
        val message: String? = null
    )

    class Session(val socket: Socket) {
        @Volatile var authorized = false
            private set

        fun authorize() { authorized = true }

        fun invalidate(close: Boolean = true) {
            authorized = false
            if (close) runCatching { socket.close() }
        }
    }

    private data class Approval(
        val pairing: Pairing,
        val session: Session,
        val viewGeneration: Long,
        val result: CompletableDeferred<Boolean> = CompletableDeferred()
    )

    private val mutableState = MutableStateFlow(State())
    val state = mutableState.asStateFlow()
    private var identity: ConnectIdentity? = null
    private var approval: Approval? = null
    private var approvalId = 0L
    @Volatile private var session: Session? = null
    @Volatile private var suspended = false
    private val pairingViews = AtomicInteger()
    private val viewGeneration = AtomicLong()
    private val cleanup = CoroutineScope(Dispatchers.IO)

    @Synchronized fun identity(context: Context): ConnectIdentity =
        identity ?: ConnectIdentity(context.applicationContext).also { created ->
            identity = created
            mutableState.update { it.copy(phone = created.fingerprint, trusted = created.trusted()) }
        }

    fun canAttach(): Boolean = !suspended

    fun resume() {
        suspended = false
        phase(Phase.Connecting)
    }

    fun phase(phase: Phase, message: String? = null) {
        mutableState.update { it.copy(phase = phase, message = message) }
    }

    fun awaitingHost() = phase(if (state.value.trusted == null) Phase.Connecting else Phase.Reconnecting)

    fun openPairingView() { pairingViews.incrementAndGet() }

    fun closePairingView() {
        if (pairingViews.decrementAndGet() != 0) return
        val generation = viewGeneration.incrementAndGet()
        cleanup.launch { cancelClosedView(generation) }
    }

    @Synchronized private fun cancelClosedView(generation: Long) {
        val pending = approval ?: return
        if (pending.viewGeneration >= generation) return
        clearApproval()
        if (state.value.phase == Phase.Pairing) awaitingHost()
    }

    @Synchronized fun start(socket: Socket): Session? {
        if (suspended) return null
        clearApproval()
        session?.invalidate()
        return Session(socket).also {
            session = it
            awaitingHost()
        }
    }

    @Synchronized fun authenticate(candidate: Session, pin: String): Boolean {
        if (suspended || session !== candidate || identity?.trusted() != pin) return false
        candidate.authorize()
        phase(Phase.Connected)
        return true
    }

    fun isAuthorized(candidate: Session): Boolean = session === candidate && candidate.authorized && !suspended

    suspend fun request(candidate: Session, pin: String): Boolean {
        val pending = synchronized(this) {
            if (authenticate(candidate, pin)) return true
            if (suspended || session !== candidate || identity?.trusted() != null ||
                approval != null || pairingViews.get() == 0
            ) return false
            Approval(Pairing(++approvalId, pin), candidate, viewGeneration.get()).also {
                approval = it
                mutableState.update { state -> state.copy(phase = Phase.Pairing, pending = it.pairing) }
            }
        }
        return try {
            withTimeoutOrNull(90_000) { pending.result.await() } == true
        } finally {
            synchronized(this) {
                if (approval === pending) {
                    clearApproval()
                    if (session === candidate) awaitingHost()
                }
            }
        }
    }

    @Synchronized fun approve(id: Long) {
        val pending = approval ?: return
        if (pending.pairing.id != id || pairingViews.get() == 0 ||
            viewGeneration.get() != pending.viewGeneration || session !== pending.session || suspended
        ) return
        val saved = identity?.authorize(pending.pairing.fingerprint) == true
        if (saved) {
            pending.session.authorize()
            mutableState.update { it.copy(trusted = pending.pairing.fingerprint, phase = Phase.Connected) }
        }
        pending.result.complete(saved)
        clearApproval()
    }

    @Synchronized fun deny(id: Long) {
        if (approval?.pairing?.id != id) return
        clearApproval()
        awaitingHost()
    }

    @Synchronized fun end(candidate: Session, failure: String? = null) {
        if (session !== candidate) return
        clearApproval()
        session = null
        candidate.invalidate()
        if (!suspended) {
            if (failure == null) awaitingHost() else phase(Phase.Error, failure)
        }
    }

    @Synchronized fun disconnect(context: Context) {
        suspended = true
        dropSession()
        phase(Phase.Disconnected)
        context.stopService(android.content.Intent(context, UsbConnectService::class.java))
    }

    @Synchronized fun detach() {
        dropSession()
        phase(Phase.Disconnected)
    }

    @Synchronized fun revoke(acknowledge: Session? = null) {
        identity?.revoke()
        clearApproval()
        val current = session
        session = null
        current?.invalidate(close = current !== acknowledge)
        mutableState.update {
            it.copy(trusted = null, pending = null,
                phase = if (suspended || current == null && it.phase == Phase.Disconnected) {
                    Phase.Disconnected
                } else Phase.Connecting)
        }
    }

    fun refreshUsb(context: Context) {
        val usb = context.getSystemService(UsbManager::class.java)
        if (usb.rexyAccessory() == null && canAttach()) phase(Phase.Disconnected)
    }

    private fun dropSession() {
        clearApproval()
        session?.invalidate()
        session = null
    }

    private fun clearApproval() {
        approval?.result?.complete(false)
        approval = null
        mutableState.update { it.copy(pending = null) }
    }
}
