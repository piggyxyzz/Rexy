package com.rex.rexy.connect

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import androidx.core.content.ContextCompat
import com.rex.rexy.connect.ConnectControl.Phase

// Keep the component identity Android saved for existing USB associations.
class UsbConnectActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            if (intent.action == UsbManager.ACTION_USB_ACCESSORY_ATTACHED) startGrantedAccessory(this)
        } finally {
            finish()
        }
    }
}

class UsbConnectPermissionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != USB_PERMISSION || ConnectControl.state.value.phase != Phase.Permission) return
        if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) {
            startGrantedAccessory(context)
        } else if (context.getSystemService(UsbManager::class.java).rexyAccessory() == null) {
            ConnectControl.detach()
        } else {
            ConnectControl.phase(Phase.Error, "Android USB access was declined. Tap Connect and allow access.")
        }
    }
}

internal fun connectUsb(context: Context) {
    val usb = context.getSystemService(UsbManager::class.java)
    val accessory = usb.rexyAccessory()
    if (accessory == null) {
        ConnectControl.noAccessoryFound()
        return
    }
    ConnectControl.observeAccessory(true)
    ConnectControl.resume()
    if (usb.hasPermission(accessory)) {
        startGrantedAccessory(context)
        return
    }
    val flags = PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_ONE_SHOT or
        if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
    val permission = PendingIntent.getBroadcast(
        context, 4, Intent(context, UsbConnectPermissionReceiver::class.java).setAction(USB_PERMISSION), flags
    )
    ConnectControl.phase(Phase.Permission)
    try {
        usb.requestPermission(accessory, permission)
    } catch (_: RuntimeException) {
        ConnectControl.phase(Phase.Error, "Couldn’t request Android USB access. Replug the cable and try again.")
    }
}

private fun startGrantedAccessory(context: Context) {
    val usb = context.getSystemService(UsbManager::class.java)
    val accessory = usb.rexyAccessory()
    if (accessory == null) {
        ConnectControl.detach()
        return
    }
    ConnectControl.observeAccessory(true)
    if (!ConnectControl.canAttach() || !usb.hasPermission(accessory)) return
    if (ConnectControl.state.value.phase in setOf(Phase.Opening, Phase.Negotiating, Phase.Pairing, Phase.Connected)) return
    // A retry while the service is listening uses the already-open descriptor.
    if (ConnectControl.state.value.phase != Phase.WaitingForHost) ConnectControl.phase(Phase.Opening)
    try {
        ContextCompat.startForegroundService(context, Intent(context, UsbConnectService::class.java))
    } catch (_: IllegalStateException) {
        ConnectControl.phase(Phase.Error, "Open Rexy Connect in Now Playing and tap Connect to resume USB access.")
    } catch (_: SecurityException) {
        ConnectControl.phase(Phase.Error, "Android blocked USB access. Replug the cable, then tap Connect and allow access.")
    }
}

private const val USB_PERMISSION = "com.rex.rexy.connect.USB_PERMISSION"
