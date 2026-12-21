package com.rex.rexy.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import com.rex.rexy.connect.ConnectControl
import com.rex.rexy.connect.ConnectControl.Phase
import com.rex.rexy.connect.connectUsb
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class Page { Session, TrustedComputer, Revoke }

@Composable
internal fun RexyConnectSheet(panelTint: State<Color>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val state by ConnectControl.state.collectAsState()
    val scope = rememberCoroutineScope()
    var page by remember { mutableStateOf(Page.Session) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(context) {
        try {
            withContext(Dispatchers.IO) {
                ConnectControl.identity(context)
                ConnectControl.refreshUsb(context)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error = "Couldn’t load USB authorization."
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
                        Button(enabled = !busy, onClick = {
                            perform("Couldn’t authorize this computer.") { ConnectControl.approve(pending.id) }
                        }) { Text("Approve match") }
                    }
                    Phase.Connected, Phase.Connecting, Phase.Reconnecting -> {
                        TextButton(enabled = !busy, onClick = {
                            perform("Couldn’t disconnect USB.") { ConnectControl.disconnect(context.applicationContext) }
                        }) { Text("Disconnect") }
                    }
                    Phase.Disconnected, Phase.Error -> Button(enabled = !busy, onClick = {
                        try {
                            connectUsb(context)
                        } catch (_: SecurityException) {
                            ConnectControl.phase(Phase.Error, "Android blocked USB access.")
                        }
                    }) { Text("Connect") }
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
                                Phase.Connecting -> "Connecting"
                                Phase.Pairing -> "Verify this computer"
                                Phase.Connected -> "Connected over USB"
                                Phase.Reconnecting -> "Reconnecting"
                                Phase.Error -> "USB connection error"
                            },
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            style = MaterialTheme.typography.titleMedium
                        )
                        when (state.phase) {
                            Phase.Disconnected -> Text("Connect your computer by USB and start Rexy Connect on Linux.")
                            Phase.Connecting -> Text("Waiting for Rexy Connect on Linux.")
                            Phase.Pairing -> pending?.let {
                                Text("Compare the full desktop fingerprint with Linux before approving.")
                                Fingerprint("Desktop fingerprint", it.fingerprint)
                            }
                            Phase.Connected -> Text("Your trusted computer can control playback.")
                            Phase.Reconnecting -> Text("Waiting for your trusted computer to reconnect.")
                            Phase.Error -> Text(state.message.orEmpty(), color = colors.error)
                        }
                        if (state.trusted == null) {
                            state.phone?.let { Fingerprint("Phone fingerprint · verify on Linux", it) }
                        } else {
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
