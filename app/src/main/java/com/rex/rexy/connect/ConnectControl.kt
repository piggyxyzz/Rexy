package com.rex.rexy.connect

import android.content.Context
import android.os.SystemClock
import java.net.Socket
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull

internal object ConnectControl {
    enum class Phase {
        Disconnected, AccessoryReady, Permission, Opening, WaitingForHost, Negotiating,
        Pairing, Connected, Error
    }

    data class Pairing(val id: Long, val code: String, val approvedOnPhone: Boolean = false)
    data class State(
        val phase: Phase = Phase.Disconnected,
        val accessoryPresent: Boolean = false,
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
        val fingerprint: String,
        val session: Session,
        val viewGeneration: Long,
        val expiresAt: Long,
        val result: CompletableDeferred<Boolean> = CompletableDeferred()
    )

    private val mutableState = MutableStateFlow(State())
    val state = mutableState.asStateFlow()
    private var identity: ConnectIdentity? = null
    private var approval: Approval? = null
    private var approvalId = 0L
    private var nextComparisonAt = 0L
    @Volatile private var session: Session? = null
    @Volatile private var suspended = false
    private val pairingViews = MutableStateFlow(0)
    private val viewGeneration = AtomicLong()
    private val cleanup = CoroutineScope(Dispatchers.IO)

    @Synchronized fun identity(context: Context): ConnectIdentity =
        identity ?: ConnectIdentity(context.applicationContext).also { created ->
            identity = created
            mutableState.update { it.copy(phone = created.fingerprint, trusted = created.trusted()) }
        }

    fun canAttach(): Boolean = !suspended

    fun resume() { suspended = false }

    fun phase(phase: Phase, message: String? = null) {
        mutableState.update { it.copy(phase = phase, message = message) }
    }

    fun awaitingHost() = phase(Phase.WaitingForHost)

    @Synchronized fun hostTimedOut() {
        if (state.value.phase == Phase.WaitingForHost) {
            phase(Phase.Error, "The USB accessory is present, but the desktop didn’t open a session. Open Rexy Connect on Linux and check its status.")
        }
    }

    fun openPairingView() { pairingViews.update { it + 1 } }

    fun closePairingView() {
        pairingViews.update { it - 1 }
        if (pairingViews.value != 0) return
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
            phase(Phase.Negotiating)
        }
    }

    @Synchronized fun authenticate(candidate: Session, pin: String): Boolean {
        if (!isCurrent(candidate) || identity?.trusted() != pin) return false
        candidate.authorize()
        phase(Phase.Connected)
        return true
    }

    private fun isCurrent(candidate: Session): Boolean =
        !suspended && session === candidate && !candidate.socket.isClosed

    fun isAuthorized(candidate: Session): Boolean = isCurrent(candidate) && candidate.authorized

    suspend fun beginComparison(candidate: Session, pin: String): Boolean {
        // The USB permission dialog can still be closing when Linux starts pairing.
        if (pairingViews.value == 0) {
            withTimeoutOrNull(8_000) { pairingViews.first { it > 0 } }
        }
        return synchronized(this) {
            val now = SystemClock.elapsedRealtime()
            if (!canCompare(candidate, pin) || approval != null || now < nextComparisonAt) false
            else {
                nextComparisonAt = now + 5_000
                true
            }
        }
    }

    @Synchronized fun showComparison(candidate: Session, pin: String, code: String): Boolean {
        if (!canCompare(candidate, pin) || approval != null) return false
        val pending = Approval(Pairing(++approvalId, code), pin, candidate, viewGeneration.get(),
            SystemClock.elapsedRealtime() + 90_000)
        approval = pending
        mutableState.update { it.copy(phase = Phase.Pairing, pending = pending.pairing, message = null) }
        cleanup.launch {
            delay(90_000)
            expireApproval(pending)
        }
        return true
    }

    @Synchronized private fun expireApproval(pending: Approval) {
        if (approval !== pending) return
        clearApproval()
        phase(Phase.Error, "Pairing expired. Start pairing again on Linux.")
    }

    private fun canCompare(candidate: Session, pin: String): Boolean {
        val trusted = state.value.trusted
        return isCurrent(candidate) && pairingViews.value > 0 &&
            (trusted == null || trusted == pin)
    }

    suspend fun confirmComparison(candidate: Session): Boolean {
        val pending = synchronized(this) { approval?.takeIf { it.session === candidate } } ?: return false
        val timeLeft = pending.expiresAt - SystemClock.elapsedRealtime()
        if (withTimeoutOrNull(timeLeft) { pending.result.await() } != true) return false
        return synchronized(this) {
            if (approval !== pending || !canCompare(candidate, pending.fingerprint) ||
                viewGeneration.get() != pending.viewGeneration || SystemClock.elapsedRealtime() >= pending.expiresAt
            ) return@synchronized false
            val saved = identity?.authorize(pending.fingerprint) == true
            if (saved) {
                candidate.authorize()
                mutableState.update { it.copy(trusted = pending.fingerprint, phase = Phase.Connected) }
            } else {
                phase(Phase.Error, "Couldn’t save trust on this phone. Try pairing again.")
            }
            clearApproval()
            saved
        }
    }

    @Synchronized fun approve(id: Long) {
        val pending = approval ?: return
        if (pending.pairing.id != id || !canCompare(pending.session, pending.fingerprint) ||
            viewGeneration.get() != pending.viewGeneration || SystemClock.elapsedRealtime() >= pending.expiresAt
        ) return
        pending.result.complete(true)
        mutableState.update { it.copy(pending = pending.pairing.copy(approvedOnPhone = true)) }
    }

    @Synchronized fun deny(id: Long) {
        if (approval?.pairing?.id != id) return
        clearApproval()
        phase(Phase.Error, "Pairing declined. Start pairing again on Linux when you’re ready.")
    }

    @Synchronized fun end(candidate: Session, failure: String? = null) {
        if (session !== candidate) return
        clearApproval()
        session = null
        candidate.invalidate()
        if (!suspended) {
            if (failure != null) phase(Phase.Error, failure)
            else if (state.value.phase == Phase.Pairing) {
                phase(Phase.Error, "Pairing ended before both devices confirmed the code. Try again on Linux.")
            } else if (state.value.phase == Phase.Negotiating) {
                phase(Phase.Error, "The desktop ended setup. Check Rexy Connect on Linux and try again.")
            } else if (state.value.phase != Phase.Error) awaitingHost()
        }
    }

    @Synchronized fun disconnect(context: Context) {
        suspended = true
        dropSession()
        phase(Phase.Disconnected, "USB session ended. Use Connect to resume.")
        context.stopService(android.content.Intent(context, UsbConnectService::class.java))
    }

    @Synchronized fun detach() = observeAccessory(false)

    @Synchronized fun revoke(acknowledge: Session? = null) {
        if (acknowledge != null && !isAuthorized(acknowledge)) return
        identity?.revoke()
        clearApproval()
        val current = session
        session = null
        current?.invalidate(close = current !== acknowledge)
        mutableState.update {
            it.copy(trusted = null, pending = null,
                phase = if (current == null) it.phase else Phase.WaitingForHost,
                message = "Computer access revoked.")
        }
    }

    @Synchronized fun observeAccessory(present: Boolean) {
        val current = state.value
        if (!present && current.accessoryPresent) {
            dropSession()
            suspended = false
            mutableState.update {
                it.copy(phase = Phase.Disconnected, accessoryPresent = false,
                    message = "Rexy’s USB accessory detached.")
            }
        } else if (present && !current.accessoryPresent) {
            mutableState.update {
                it.copy(accessoryPresent = true, phase = Phase.AccessoryReady, message = null)
            }
        }
    }

    @Synchronized fun noAccessoryFound() {
        observeAccessory(false)
        phase(Phase.Disconnected, "Android hasn’t detected a Rexy USB accessory. Check Rexy Connect on Linux, then try again.")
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
