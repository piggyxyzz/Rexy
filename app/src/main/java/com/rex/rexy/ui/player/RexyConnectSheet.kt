package com.rex.rexy.ui.player

import android.content.pm.PackageManager
import android.hardware.usb.UsbManager

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.rex.rexy.connect.ConnectControl
import com.rex.rexy.connect.ConnectControl.Phase
import com.rex.rexy.connect.connectUsb
import com.rex.rexy.connect.rexyAccessory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class Page { Session, TrustedComputer, Revoke }

@Composable
internal fun RexyConnectSheet(panelTint: State<Color>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val supportsAccessory = remember(context) {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_USB_ACCESSORY)
    }
    val state by ConnectControl.state.collectAsState()
    val scope = rememberCoroutineScope()
    var page by remember { mutableStateOf(Page.Session) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(context) {
        try {
            withContext(Dispatchers.IO) { ConnectControl.identity(context) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error = "Couldn’t load USB authorization."
        }
    }

    LaunchedEffect(context, lifecycle) {
        val usb = context.getSystemService(UsbManager::class.java)
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            // Android routes accessory attachment through its USB activity chooser.
            // Refresh the public accessory list while the sheet is visible, even before access is granted.
            withContext(Dispatchers.IO) {
                while (true) {
                    ConnectControl.observeAccessory(usb.rexyAccessory() != null)
                    delay(500)
                }
            }
        }
    }

    DisposableEffect(lifecycle) {
        var active = false
        fun setActive(value: Boolean) {
            if (active == value) return
            active = value
            if (value) ConnectControl.openPairingView() else ConnectControl.closePairingView()
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> setActive(true)
                Lifecycle.Event.ON_PAUSE -> setActive(false)
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        setActive(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        onDispose {
            lifecycle.removeObserver(observer)
            setActive(false)
        }
    }

    fun perform(failure: String, action: () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) { action() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = failure
            } finally {
                busy = false
            }
        }
    }

    fun back(close: () -> Unit) {
        error = null
        when (page) {
            Page.Session -> close()
            Page.TrustedComputer -> page = Page.Session
            Page.Revoke -> page = Page.TrustedComputer
        }
    }

    val colors = MaterialTheme.colorScheme
    val pending = state.pending
    RexyPlayerSheet(
        title = when (page) {
            Page.Session -> "Rexy Connect"
            Page.TrustedComputer -> "Trusted computer"
            Page.Revoke -> "Revoke access?"
        },
        panelTint = panelTint,
        onDismiss = onDismiss,
        dismissEnabled = !busy,
        onBackRequest = ::back,
        showCloseButton = true,
        dragToDismiss = true,
        actions = { close ->
            when (page) {
                Page.Session -> when (state.phase) {
                    Phase.Pairing -> if (pending != null) {
                        TextButton(enabled = !busy, onClick = {
                            perform("Couldn’t decline pairing.") { ConnectControl.deny(pending.id) }
                        }) { Text("Decline") }
                        Button(enabled = !busy && !pending.approvedOnPhone, onClick = {
                            perform("Couldn’t confirm the pairing code.") { ConnectControl.approve(pending.id) }
                        }) { Text("Codes match") }
                    }
                    Phase.Connected, Phase.Opening, Phase.WaitingForHost, Phase.Negotiating -> {
                        TextButton(enabled = !busy, onClick = {
                            perform("Couldn’t disconnect USB.") { ConnectControl.disconnect(context.applicationContext) }
                        }) { Text("Disconnect") }
                    }
                    Phase.Permission -> Unit
                    Phase.Disconnected, Phase.AccessoryReady, Phase.Error -> if (supportsAccessory) {
                        Button(enabled = !busy, onClick = {
                            error = null
                            try {
                                connectUsb(context)
                            } catch (_: SecurityException) {
                                ConnectControl.phase(Phase.Error, "Android blocked USB access. Replug the cable and try again.")
                            }
                        }) { Text(if (state.accessoryPresent) "Connect" else "Check USB again") }
                    }
                }
                Page.TrustedComputer -> {
                    TextButton(onClick = { back(close) }) { Text("Back") }
                    TextButton(
                        enabled = state.trusted != null,
                        onClick = { page = Page.Revoke }
                    ) { Text("Revoke access", color = if (state.trusted != null) colors.error else Color.Unspecified) }
                }
                Page.Revoke -> {
                    TextButton(enabled = !busy, onClick = { back(close) }) { Text("Cancel") }
                    Button(
                        enabled = !busy && state.trusted != null,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError),
                        onClick = {
                            perform("Couldn’t revoke authorization.") { ConnectControl.revoke() }
                        }
                    ) { Text("Revoke access") }
                }
            }
        }
    ) {
        LaunchedEffect(state.trusted) {
            if (state.trusted == null && page != Page.Session) page = Page.Session
        }
        RexySheetContent(page) { current ->
            Column(
                Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (current) {
                    Page.Session -> {
                        Text(
                            when (state.phase) {
                                Phase.Disconnected -> "Disconnected"
                                Phase.AccessoryReady -> "Rexy USB accessory detected"
                                Phase.Permission -> "Waiting for USB permission"
                                Phase.Opening -> "Opening USB accessory"
                                Phase.WaitingForHost -> "Waiting for Linux"
                                Phase.Negotiating -> "Setting up the secure session"
                                Phase.Pairing -> "Verify this computer"
                                Phase.Connected -> "Connected over USB"
                                Phase.Error -> "USB connection error"
                            },
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            style = MaterialTheme.typography.titleMedium
                        )
                        if (state.phase in setOf(Phase.Permission, Phase.Opening, Phase.WaitingForHost, Phase.Negotiating)) {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                        if (!supportsAccessory) {
                            Text("This phone doesn’t report support for Android USB accessories.")
                        } else when (state.phase) {
                            Phase.Disconnected -> Text(
                                "Unlock your phone and plug it into Linux with a USB data cable. Open Rexy Connect on Linux" +
                                    if (state.trusted == null) " and choose Pair phone." else " and check its status."
                            )
                            Phase.AccessoryReady -> Text("Tap Connect and allow Android USB access if prompted.")
                            Phase.Permission -> Text("Allow Rexy to use the accessory in the Android USB prompt.")
                            Phase.Opening -> Text("Android granted access to the Rexy USB accessory.")
                            Phase.WaitingForHost -> Text(
                                if (state.trusted == null) "Keep this sheet open and choose Pair phone on Linux."
                                else "Keep Rexy Connect running on Linux to resume playback controls."
                            )
                            Phase.Negotiating -> Text("Keep this sheet open while the Linux companion verifies the session.")
                            Phase.Pairing -> pending?.let {
                                Text(
                                    if (it.approvedOnPhone) "Waiting for you to confirm on Linux."
                                    else "Confirm only if Rexy Connect on Linux shows the same code.",
                                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                                )
                                Text(it.code.chunked(4).joinToString(" "), fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.headlineMedium)

                            }
                            Phase.Connected -> Text("Your trusted computer can control playback.")
                            Phase.Error -> Unit
                        }
                        state.message?.let {
                            Text(it, color = if (state.phase == Phase.Error) colors.error else Color.Unspecified,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        }
                        if (supportsAccessory && !state.accessoryPresent && state.phase == Phase.Disconnected) {
                            Text("If Linux can’t see the phone, select File transfer in Android’s USB preferences.")
                        }
                        if (state.trusted != null && state.phase != Phase.Pairing) {
                            TextButton(onClick = { page = Page.TrustedComputer }) { Text("Trusted computer") }
                        }
                    }
                    Page.TrustedComputer -> {
                        state.trusted?.let { Fingerprint("Desktop fingerprint", it) }
                        state.phone?.let { Fingerprint("Phone fingerprint", it) }
                    }
                    Page.Revoke -> Text("This ends the current USB session and removes this computer’s playback access.")
                }
                error?.let { Text(it, color = colors.error) }
            }
        }
    }
}

@Composable
private fun Fingerprint(label: String, fingerprint: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SelectionContainer {
            Text(fingerprint.chunked(8).joinToString(" "), fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall)
        }
    }
}
