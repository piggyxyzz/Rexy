package com.rex.rexy.connect

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.core.content.ContextCompat
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.net.Socket
import java.net.SocketTimeoutException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.json.JSONException
import org.json.JSONObject

internal fun UsbManager.rexyAccessory(): UsbAccessory? = accessoryList?.firstOrNull {
    it.manufacturer == "Rexy Connect" && it.model == "Playback Companion" && it.version == "1"
}

class UsbConnectService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var worker: Job? = null
    private lateinit var playback: ConnectPlayback
    @Volatile private var descriptor: ParcelFileDescriptor? = null
    private val detach = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (getSystemService(UsbManager::class.java).rexyAccessory() == null) {
                ConnectControl.detach()
                stopSelf()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        playback = ConnectPlayback(applicationContext)
        ContextCompat.registerReceiver(this, detach, IntentFilter(UsbManager.ACTION_USB_ACCESSORY_DETACHED),
            ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val usb = getSystemService(UsbManager::class.java)
        val accessory = usb.rexyAccessory()
        if (!ConnectControl.canAttach() || accessory == null || !usb.hasPermission(accessory)) {
            if (accessory == null) ConnectControl.detach()
            else if (ConnectControl.canAttach()) {
                ConnectControl.phase(ConnectControl.Phase.Error, "Android USB access expired. Tap Connect to try again.")
            }
            stopSelf()
            return START_NOT_STICKY
        }
        if (worker?.isActive == true) {
            if (ConnectControl.state.value.phase == ConnectControl.Phase.Opening) ConnectControl.awaitingHost()
            return START_NOT_STICKY
        }
        try {
            startForeground(NOTIFICATION, notification())
        } catch (_: SecurityException) {
            ConnectControl.phase(ConnectControl.Phase.Error, "Android blocked USB access. Replug the cable and allow Rexy to open the accessory.")
            stopSelf()
            return START_NOT_STICKY
        }
        worker = scope.launch {
            try {
                val identity = ConnectControl.identity(applicationContext)
                val fd = usb.openAccessory(accessory) ?: throw IOException("Could not open AOA")
                fd.use {
                    descriptor = fd
                    currentCoroutineContext().ensureActive()
                    Log.d("RexyConnect", "AOA accessory opened")
                    ConnectControl.awaitingHost()
                    coroutineScope {
                        val watchdog = launch {
                            ConnectControl.state.map { it.phase }.distinctUntilChanged().collectLatest { phase ->
                                if (phase == ConnectControl.Phase.WaitingForHost) {
                                    delay(12_000)
                                    ConnectControl.hostTimedOut()
                                }
                            }
                        }
                        try {
                            AoaLink(fd).run(this) { socket -> handle(socket, identity) }
                        } finally {
                            watchdog.cancel()
                        }
                    }
                    throw IOException("AOA descriptor stopped")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("RexyConnect", "USB transport closed: ${error.javaClass.simpleName}")
                if (ConnectControl.canAttach() && usb.rexyAccessory() != null) {
                    ConnectControl.phase(ConnectControl.Phase.Error, "Couldn’t keep the Android USB accessory open. Tap Connect, or replug the cable and check Rexy Connect on Linux.")
                }
            } finally {
                descriptor = null
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private suspend fun handle(socket: Socket, identity: ConnectIdentity) {
        val session = ConnectControl.start(socket) ?: return
        var failure: String? = null
        try {
            val tls = identity.tls.socketFactory.createSocket(socket, "localhost", socket.port, true) as SSLSocket
            tls.use {
                tls.useClientMode = false
                tls.needClientAuth = true
                tls.enabledProtocols = tls.supportedProtocols.filter { it == "TLSv1.2" || it == "TLSv1.3" }.toTypedArray()
                if (Build.VERSION.SDK_INT >= 29) {
                    tls.sslParameters = tls.sslParameters.apply { applicationProtocols = arrayOf(Wire.ALPN) }
                }
                tls.soTimeout = 8_000
                tls.startHandshake()
                Log.d("RexyConnect", "USB TLS handshake complete")
                tls.soTimeout = 100_000
                val pin = ConnectIdentity.fingerprint(tls.session.peerCertificates.single().encoded)
                ConnectControl.authenticate(session, pin)
                var comparison: PairingCode? = null
                var comparisonStarted = false
                var comparisonShown = false
                val input = DataInputStream(tls.inputStream)
                val output = DataOutputStream(tls.outputStream)
                while (true) {
                    val request = Wire.read(input)
                    val id = (request.opt("id") as? String)?.takeIf { it.length in 1..64 }
                        ?: throw IOException("Invalid request identifier")
                    val response = Wire.response(id)
                    if (request.opt("v") !is Int || request.optInt("v") != Wire.VERSION) {
                        Wire.write(output, response.put("error", "unsupported_version"))
                        return
                    }
                    val operation = request.optString("op")
                    if (operation.startsWith("pair_")) {
                        val accepted = when (operation) {
                            "pair_begin" -> {
                                val commitment = request.optString("commitment").takeIf(PAIR_HEX::matches)
                                if (comparisonStarted || commitment == null ||
                                    !ConnectControl.beginComparison(session, pin)
                                ) false
                                else {
                                    comparisonStarted = true
                                    val exchange = PairingCode(identity.fingerprint, pin, commitment)
                                    comparison = exchange
                                    response.put("commitment", exchange.commitment)
                                    true
                                }
                            }
                            "pair_reveal" -> {
                                val exchange = comparison
                                comparison = null
                                val nonce = request.optString("nonce").takeIf(PAIR_HEX::matches)
                                val code = nonce?.let { exchange?.reveal(it) }
                                if (exchange == null || code == null ||
                                    !ConnectControl.showComparison(session, pin, code)
                                ) false
                                else {
                                    comparisonShown = true
                                    response.put("nonce", exchange.nonce)
                                    true
                                }
                            }
                            "pair_confirm" -> {
                                if (!comparisonShown) false
                                else {
                                    comparisonShown = false
                                    val confirmed = ConnectControl.confirmComparison(session)
                                    if (confirmed) response.put("authorized", true)
                                    confirmed
                                }
                            }
                            else -> false
                        }
                        if (!accepted) response.put("error", "pairing_failed").put(
                            "detail", "Open Rexy Connect on the phone and try again. If a different computer " +
                                "is trusted, revoke its access before pairing."
                        )
                        Wire.write(output, response)
                        if (!accepted) return
                        continue
                    }
                    when {
                        operation == "hello" -> response.put("authorized", ConnectControl.isAuthorized(session))
                        !ConnectControl.isAuthorized(session) -> response.put("error", "desktop_not_authorized")
                        operation == "ping" -> response.put("ok", true)
                        operation == "unpair" -> {
                            ConnectControl.revoke(acknowledge = session)
                            Wire.write(output, response.put("ok", true))
                            return
                        }
                        else -> {
                            try {
                                withTimeout(5_000) {
                                    playback.request(operation, request, response) {
                                        ConnectControl.isAuthorized(session)
                                    }
                                }
                            } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
                                response.put("error", "playback_unavailable")
                            } catch (_: JSONException) {
                                response.put("error", "invalid_arguments")
                            } catch (error: IllegalArgumentException) {
                                response.put("error", "command_rejected").put("detail", error.message)
                            } catch (_: IllegalStateException) {
                                response.put("error", "playback_unavailable")
                            } catch (_: java.util.concurrent.ExecutionException) {
                                response.put("error", "playback_unavailable")
                            }
                        }
                    }
                    if (operation != "hello" &&
                        !ConnectControl.isAuthorized(session) && !response.has("error")
                    ) return
                    Wire.write(output, response)
                }
            }
        } catch (_: SSLException) {
            failure = "Couldn’t establish a secure USB session. Check Rexy Connect on Linux and reconnect."
        } catch (_: SocketTimeoutException) {
            failure = "The desktop USB session timed out. Check Rexy Connect on Linux and reconnect."
        } catch (_: EOFException) {
            // Normal client shutdown.
        } catch (error: IOException) {
            Log.d("RexyConnect", "USB session closed: ${error.javaClass.simpleName}")
        } catch (_: JSONException) {
            // Invalid frame. Close without executing anything.
        } finally {
            ConnectControl.end(session, failure)
        }
    }

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Rexy Connect USB",
            NotificationManager.IMPORTANCE_LOW))
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("Rexy Connect USB")
            .setContentText("Manage in the Now Playing menu")
            .setContentIntent(PendingIntent.getActivity(this, 0,
                packageManager.getLaunchIntentForPackage(packageName),
                PendingIntent.FLAG_IMMUTABLE))
            .setOngoing(true)
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        unregisterReceiver(detach)
        scope.cancel()
        playback.close()
        val fd = descriptor
        scopeForCleanup.launch {
            runCatching { fd?.close() }
            if (getSystemService(UsbManager::class.java).rexyAccessory() == null) ConnectControl.detach()
        }
        super.onDestroy()
    }

    private companion object {
        val PAIR_HEX = Regex("[0-9a-f]{64}")
        const val CHANNEL = "rexy-connect-usb"
        const val NOTIFICATION = 14081
        val scopeForCleanup = CoroutineScope(Dispatchers.IO)
    }
}
