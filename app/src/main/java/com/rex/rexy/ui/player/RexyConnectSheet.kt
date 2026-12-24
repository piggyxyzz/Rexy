package com.rex.rexy.ui.player

import com.rex.rexy.ui.theme.recessedSurface
import android.content.pm.PackageManager
import android.hardware.usb.UsbManager

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.rex.rexy.R
import com.rex.rexy.connect.ConnectControl
import com.rex.rexy.connect.ConnectControl.Phase
import com.rex.rexy.connect.connectUsb
import com.rex.rexy.connect.rexyAccessory
import com.rex.rexy.ui.theme.RexyIndication
import com.rex.rexy.ui.theme.RexyTonalIndication
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class Page { Session, TrustedComputer, Revoke, Troubleshoot }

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
            Page.Troubleshoot -> page = Page.Session
        }
    }

    LaunchedEffect(state.trusted) {
        if (state.trusted == null && (page == Page.TrustedComputer || page == Page.Revoke)) page = Page.Session
    }

    val colors = MaterialTheme.colorScheme
    val pending = state.pending
    fun disconnect() = perform("Couldn’t disconnect USB.") {
        ConnectControl.disconnect(context.applicationContext)
    }
    fun connect() {
        error = null
        try {
            connectUsb(context)
        } catch (_: SecurityException) {
            ConnectControl.phase(Phase.Error, "Android blocked USB access. Replug the cable and try again.")
        }
    }

    RexyPlayerSheet(
        title = when (page) {
            Page.Session -> "Rexy Connect"
            Page.TrustedComputer -> "Trusted computer"
            Page.Revoke -> "Revoke access?"
            Page.Troubleshoot -> "USB troubleshooting"
        },
        panelTint = panelTint,
        onDismiss = onDismiss,
        dismissEnabled = !busy,
        dismissOnOutsideTap = page != Page.Revoke,
        onRequestDismiss = ::back,
        actions = { close ->
            RexySheetContent(page, Modifier.fillMaxWidth()) { current ->
                when (current) {
                    Page.Session -> Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        when (state.phase) {
                            Phase.Pairing -> if (pending != null) {
                                ConnectAction(
                                    if (pending.approvedOnPhone) "Waiting for Linux" else "Codes match",
                                    onClick = {
                                        perform("Couldn’t confirm the pairing code.") { ConnectControl.approve(pending.id) }
                                    },
                                    enabled = !busy && !pending.approvedOnPhone,
                                    primary = true
                                )
                            }
                            Phase.Connected, Phase.Opening, Phase.WaitingForHost, Phase.Negotiating ->
                                ConnectAction("Disconnect", ::disconnect, enabled = !busy, primary = true)
                            Phase.Permission ->
                                ConnectAction("Waiting for USB permission", {}, enabled = false, primary = true)
                            Phase.Disconnected, Phase.AccessoryReady, Phase.Error -> if (supportsAccessory) {
                                val label = when {
                                    !state.accessoryPresent -> "Check USB again"
                                    state.phase == Phase.Error -> "Try again"
                                    else -> "Connect"
                                }
                                ConnectAction(label, ::connect, enabled = !busy, primary = true)
                            }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                            if (state.phase == Phase.Pairing && pending != null) {
                                ConnectAction("Decline", onClick = {
                                    perform("Couldn’t decline pairing.") { ConnectControl.deny(pending.id) }
                                }, enabled = !busy)
                            }
                            ConnectAction("Troubleshoot USB", { page = Page.Troubleshoot }, enabled = !busy)
                        }
                    }
                    Page.TrustedComputer, Page.Revoke -> FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                    ) {
                        ConnectAction(if (current == Page.Revoke) "Cancel" else "Back", { back(close) }, enabled = !busy)
                        ConnectAction(
                            "Revoke access",
                            onClick = {
                                if (current == Page.TrustedComputer) page = Page.Revoke
                                else perform("Couldn’t revoke authorization.") { ConnectControl.revoke() }
                            },
                            enabled = !busy && state.trusted != null,
                            primary = current == Page.Revoke,
                            destructive = true
                        )
                    }
                    Page.Troubleshoot -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                        ConnectAction("Back", { back(close) }, enabled = !busy)
                    }
                }
            }
        }
    ) {
        RexySheetContent(page, Modifier.fillMaxWidth()) { current ->
            Column(
                Modifier.fillMaxWidth().heightIn(max = 400.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (current) {
                    Page.Session -> {
                        ConnectStatus(state, supportsAccessory)
                        TrustedComputerRow(state.trusted, enabled = !busy) { page = Page.TrustedComputer }
                    }
                    Page.TrustedComputer -> {
                        Text("Linux computer", style = MaterialTheme.typography.titleMedium)
                        state.trusted?.let { Fingerprint("Desktop fingerprint", it) }
                        state.phone?.let { Fingerprint("Phone fingerprint", it) }
                    }
                    Page.Revoke -> Text("This ends the current USB session and removes this computer’s playback access.")
                    Page.Troubleshoot -> {
                        Text("1. Unlock your phone and use a USB data cable.")
                        Text("2. If Linux can’t see the phone, select File transfer in Android’s USB preferences.")
                        Text("3. Open Rexy Connect on Linux. Check its status, then reconnect the cable and try again.")
                        if (state.trusted == null) Text("For first-time setup, choose Pair phone on Linux.")
                    }
                }
                error?.let {
                    Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = colors.error)
                }
            }
        }
    }
}

@Composable
private fun ConnectStatus(state: ConnectControl.State, supportsAccessory: Boolean) {
    val colors = MaterialTheme.colorScheme
    val phase = state.phase
    val status = when (phase) {
        Phase.Disconnected -> "Disconnected"
        Phase.AccessoryReady -> "Ready to connect"
        Phase.Permission -> "USB permission needed"
        Phase.Opening -> "Opening USB"
        Phase.WaitingForHost -> "Waiting for Linux"
        Phase.Negotiating -> "Connecting securely"
        Phase.Pairing -> "Verify this computer"
        Phase.Connected -> "Connected over USB"
        Phase.Error -> "USB connection error"
    }
    val accent by animateColorAsState(
        when (phase) {
            Phase.Disconnected -> colors.onSurfaceVariant
            Phase.Error -> colors.error
            else -> colors.primary
        },
        label = "Connection status color"
    )
    val instruction = if (!supportsAccessory) "This phone doesn’t report USB accessory support."
    else when (phase) {
        Phase.Disconnected -> if (state.trusted == null) {
            "Connect by USB and choose Pair phone in Rexy Connect on Linux."
        } else "Connect by USB and open Rexy Connect on your trusted computer."
        Phase.AccessoryReady -> "Tap Connect and allow USB access if Android asks."
        Phase.Permission -> "Allow Rexy to use the accessory in Android’s USB prompt."
        Phase.Opening -> "Keep the USB cable plugged in."
        Phase.WaitingForHost -> if (state.trusted == null) {
            "Keep this sheet open and choose Pair phone on Linux."
        } else "Open Rexy Connect on your trusted computer."
        Phase.Negotiating -> "Keep this sheet open while Rexy verifies the connection."
        Phase.Pairing -> if (state.pending?.approvedOnPhone == true) {
            "Confirm the code on your computer to finish pairing."
        } else "Confirm only if the same code appears on your computer."
        Phase.Connected -> "Your trusted computer can control playback."
        Phase.Error -> "Check Rexy Connect on Linux and try again."
    }

    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ConnectionIllustration(accent, phase == Phase.Connected)
        Row(
            Modifier.semantics(mergeDescendants = true) {
                liveRegion = LiveRegionMode.Polite
                heading()
            },
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(8.dp).background(accent, CircleShape))
            Text(status, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        Text(
            state.message ?: instruction,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium,
            color = if (phase == Phase.Error) colors.error else colors.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        if (phase == Phase.Pairing) state.pending?.let {
            Text(
                it.code.chunked(4).joinToString(" "),
                modifier = Modifier.clip(RoundedCornerShape(16.dp))
                    .background(colors.recessedSurface).padding(horizontal = 18.dp, vertical = 6.dp),
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun ConnectionIllustration(accent: Color, connected: Boolean) {
    val colors = MaterialTheme.colorScheme
    Canvas(
        Modifier.fillMaxWidth().height(106.dp).clip(RoundedCornerShape(24.dp))
            .background(colors.surfaceContainer)
    ) {
        val unit = minOf(size.width / 220f, size.height / 100f)
        val origin = center - Offset(100f * unit, 43f * unit)
        fun point(x: Float, y: Float) = origin + Offset(x * unit, y * unit)

        val stroke = 2.5f * unit
        val ink = colors.onSurface
        drawRoundRect(
            color = ink, topLeft = point(15f, 15f), size = Size(38f * unit, 58f * unit),
            cornerRadius = CornerRadius(8f * unit), style = Stroke(stroke)
        )
        drawLine(ink, point(29f, 66f), point(39f, 66f), stroke, StrokeCap.Round)
        if (connected) {
            drawLine(accent, point(62f, 44f), point(113f, 44f), stroke, StrokeCap.Round)
        } else {
            for (x in 64..112 step 8) drawCircle(accent, 1.6f * unit, point(x.toFloat(), 44f))
        }
        drawComputer(point(125f, 17f), 63f * unit, 43f * unit, ink, stroke)
    }
}

private fun DrawScope.drawComputer(topLeft: Offset, width: Float, height: Float, color: Color, stroke: Float) {
    drawRoundRect(color, topLeft, Size(width, height), CornerRadius(height * 0.13f), style = Stroke(stroke))
    val stand = topLeft + Offset(width / 2f, height * 1.25f)
    drawLine(color, topLeft + Offset(width / 2f, height), stand, stroke, StrokeCap.Round)
    drawLine(color, stand - Offset(width * 0.21f, 0f), stand + Offset(width * 0.21f, 0f), stroke, StrokeCap.Round)
}

@Composable
private fun TrustedComputerRow(fingerprint: String?, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interactive = fingerprint != null
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(colors.recessedSurface)
            .then(
                if (interactive) Modifier.clickable(
                    interactionSource = null,
                    indication = RexyTonalIndication(colors.onSurface),
                    enabled = enabled,
                    role = Role.Button,
                    onClick = onClick
                ) else Modifier
            )
            .padding(horizontal = 12.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Canvas(Modifier.size(38.dp).background(colors.surfaceContainerHighest, CircleShape)) {
            val screen = Size(18.dp.toPx(), 12.dp.toPx())
            drawComputer(center - Offset(screen.width / 2, screen.height * 0.62f),
                screen.width, screen.height, colors.onSurfaceVariant, 1.5.dp.toPx())
        }
        Column(Modifier.weight(1f)) {
            Text("Trusted computer", style = MaterialTheme.typography.labelLarge)
            Text(
                if (interactive) "Linux computer · ${fingerprint.take(8)}" else "No computer paired",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
        }
        if (interactive) {
            Icon(
                painterResource(R.drawable.rexy_library_chevron), contentDescription = null,
                modifier = Modifier.size(18.dp).scale(
                    scaleX = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1f else -1f,
                    scaleY = 1f
                ),
                tint = colors.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ConnectAction(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean,
    primary: Boolean = false,
    destructive: Boolean = false
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(24.dp)
    val fill = when {
        !primary -> Color.Transparent
        !enabled -> colors.surfaceContainerHighest
        destructive -> colors.error
        else -> colors.primary
    }
    val ink = when {
        !enabled -> colors.onSurfaceVariant
        primary && destructive -> colors.onError
        primary -> colors.onPrimary
        destructive -> colors.error
        else -> colors.onSurfaceVariant
    }
    Box(
        Modifier.then(if (primary && !destructive) Modifier.fillMaxWidth() else Modifier)
            .heightIn(min = 48.dp).clip(shape).background(fill)
            .clickable(
                interactionSource = null,
                indication = if (primary) RexyIndication else RexyTonalIndication(ink),
                role = Role.Button, enabled = enabled, onClick = onClick
            )
            .padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = ink, textAlign = TextAlign.Center)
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
