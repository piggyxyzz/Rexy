package com.rex.rexy.connect

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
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
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLSocket
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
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
            stopSelf()
            return START_NOT_STICKY
        }
        if (worker?.isActive == true) return START_NOT_STICKY
        startForeground(NOTIFICATION, notification())
        ConnectControl.awaitingHost()
        worker = scope.launch {
            try {
                val identity = ConnectControl.identity(applicationContext)
                val fd = usb.openAccessory(accessory) ?: throw IOException("Could not open AOA")
                descriptor = fd
                Log.d("RexyConnect", "AOA accessory opened")
                fd.use {
                    coroutineScope {
                        AoaLink(fd).run(this) { socket -> handle(socket, identity) }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("RexyConnect", "USB transport closed", error)
                if (ConnectControl.canAttach() && usb.rexyAccessory() != null) {
                    ConnectControl.phase(ConnectControl.Phase.Error, "The USB connection stopped. Try Connect.")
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
                    when {
                        operation == "hello" -> response.put("authorized", ConnectControl.isAuthorized(session))
                        operation == "pair" -> {
                            if (ConnectControl.request(session, pin)) response.put("authorized", true)
                            else response.put("error", "authorization_denied")
                        }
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
                    if (operation != "hello" && operation != "pair" &&
                        !ConnectControl.isAuthorized(session) && !response.has("error")
                    ) return
                    Wire.write(output, response)
                }
            }
        } catch (_: SSLHandshakeException) {
            failure = "Couldn’t verify the computer’s USB session. Try reconnecting."
        } catch (_: EOFException) {
            // Normal client shutdown.
        } catch (error: IOException) {
            Log.d("RexyConnect", "USB session closed: ${error.javaClass.simpleName}: ${error.message}")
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
        const val CHANNEL = "rexy-connect-usb"
        const val NOTIFICATION = 14081
        val scopeForCleanup = CoroutineScope(Dispatchers.IO)
    }
}
