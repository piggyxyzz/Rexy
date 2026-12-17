package com.rex.rexy.ui.player

import com.rex.rexy.R
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.Icon
import androidx.compose.foundation.indication
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.rex.rexy.ui.theme.RexyIndication

@Composable
internal fun RexySkipButton(
    isNext: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme

    RexyTransportButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .semantics {
                contentDescription =
                    if (isNext) "Next track" else "Previous track"
            }
    ) {
        Icon(
            painter = painterResource(if (isNext) R.drawable.rexy_skip_next else R.drawable.rexy_skip_previous),
            contentDescription = null,
            tint = colors.onSurface.copy(alpha = if (enabled) 0.90f else 0.25f),
            modifier = Modifier.size(24.dp)
        )
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RexyTransportButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    onHoldStart: (() -> Long?)? = null,
    onHoldEnd: ((Long) -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }

    if (onLongClick != null) {
        val hold = remember { TransportHoldGesture() }
        val latestStart = rememberUpdatedState(onHoldStart)
        val latestEnd = rememberUpdatedState(onHoldEnd)
        val latestLongClick = rememberUpdatedState(onLongClick)
        val hasHold = onHoldStart != null && onHoldEnd != null

        LaunchedEffect(interactionSource, hold) {
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> hold.press = interaction
                    is PressInteraction.Release -> hold.finishPress(interaction.press)
                    is PressInteraction.Cancel -> hold.finishPress(interaction.press)
                }
            }
        }
        DisposableEffect(hold, enabled, hasHold) {
            onDispose {
                hold.pointerDown = false
                hold.press = null
                hold.finish()
            }
        }

        Box(
            modifier = modifier
                .minimumInteractiveComponentSize()
                .size(40.dp)
                .clip(CircleShape)
                // Observe release before combinedClickable handles it. CombinedClickable
                // still owns slop, long-press detection, haptics and accessibility.
                .pointerInput(enabled, hasHold) {
                    if (!enabled || !hasHold) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(
                            requireUnconsumed = false, pass = PointerEventPass.Initial
                        )
                        hold.finish()
                        hold.press = null
                        hold.pointerDown = true
                        try {
                            do {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                            } while (event.changes.any { it.id == down.id && it.pressed })
                        } finally {
                            hold.pointerDown = false
                            hold.finish()
                        }
                    }
                }
                .combinedClickable(
                    interactionSource = interactionSource,
                    indication = RexyIndication,
                    enabled = enabled,
                    role = Role.Button,
                    onLongClickLabel = onLongClickLabel,
                    onLongClick = {
                        val start = latestStart.value
                        val end = latestEnd.value
                        if (start != null && end != null && (hold.pointerDown || hold.press != null)) {
                            hold.finish()
                            start()?.let { id -> hold.finishHold = { end(id) } }
                        } else {
                            latestLongClick.value()
                        }
                    },
                    onClick = onClick
                ),
            contentAlignment = Alignment.Center
        ) { content() }
        return
    }

    CompositionLocalProvider(LocalRippleConfiguration provides null) {
        IconButton(
            onClick = onClick,
            modifier = modifier.indication(interactionSource, RexyIndication),
            enabled = enabled,
            interactionSource = interactionSource,
            content = content
        )
    }
}

private class TransportHoldGesture {
    var pointerDown = false
    var press: PressInteraction.Press? = null
    var finishHold: (() -> Unit)? = null

    fun finishPress(ended: PressInteraction.Press) {
        if (press !== ended) return
        press = null
        finish()
    }

    fun finish() {
        val callback = finishHold
        finishHold = null
        callback?.invoke()
    }
}
