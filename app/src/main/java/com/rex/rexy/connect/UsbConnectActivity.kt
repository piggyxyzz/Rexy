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
        if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) {
            startGrantedAccessory(context)
        } else {
            ConnectControl.phase(ConnectControl.Phase.Error, "Android USB access wasn’t granted.")
        }
    }
}

internal fun connectUsb(context: Context) {
    val usb = context.getSystemService(UsbManager::class.java)
    val accessory = usb.rexyAccessory()
    if (accessory == null) {
        ConnectControl.phase(ConnectControl.Phase.Disconnected)
        return
    }
    ConnectControl.resume()
    if (usb.hasPermission(accessory)) {
        startGrantedAccessory(context)
        return
    }
    val flags = PendingIntent.FLAG_UPDATE_CURRENT or
        if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
    val permission = PendingIntent.getBroadcast(
        context, 4, Intent(context, UsbConnectPermissionReceiver::class.java), flags
    )
    usb.requestPermission(accessory, permission)
}

private fun startGrantedAccessory(context: Context) {
    if (!ConnectControl.canAttach()) return
    val usb = context.getSystemService(UsbManager::class.java)
    val accessory = usb.rexyAccessory() ?: return
    if (!usb.hasPermission(accessory)) return
    try {
        ContextCompat.startForegroundService(context, Intent(context, UsbConnectService::class.java))
    } catch (_: IllegalStateException) {
        ConnectControl.phase(ConnectControl.Phase.Error, "Open Now Playing and tap Connect to resume USB access.")
    } catch (_: SecurityException) {
        ConnectControl.phase(ConnectControl.Phase.Error, "Android blocked background USB access. Try Connect.")
    }
}
