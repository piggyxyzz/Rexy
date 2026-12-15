package com.rex.rexy.ui.theme

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.isOutOfBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed

/** Immediate touch feedback for a full-width song row, with native click and focus handling. */
@Composable
internal fun Modifier.rexySongRowClick(enabled: Boolean = true, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val indication = RexyTonalIndication(MaterialTheme.colorScheme.onSurface)
    val preview = if (enabled) Modifier.pointerInput(source) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (down.isConsumed || down.type != PointerType.Touch) return@awaitEachGesture
            val press = PressInteraction.Press(down.position)
            if (!source.tryEmit(press)) return@awaitEachGesture
            var released = false
            try {
                while (true) {
                    val initial = awaitPointerEvent(PointerEventPass.Initial)
                    val pointer = initial.changes.firstOrNull { it.id == down.id } ?: break
                    if (!pointer.pressed) {
                        released = pointer.changedToUp() && !pointer.isOutOfBounds(size, extendedTouchPadding)
                        break
                    }
                    val event = awaitPointerEvent(PointerEventPass.Final)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (change.isOutOfBounds(size, extendedTouchPadding) ||
                        (change.position - down.position).getDistance() > viewConfiguration.touchSlop ||
                        (change.isConsumed && change.positionChangeIgnoreConsumed().getDistanceSquared() > 0f)
                    ) break
                }
            } finally {
                source.tryEmit(if (released) PressInteraction.Release(press) else PressInteraction.Cancel(press))
            }
        }
    } else Modifier
    return then(preview).clickable(
        interactionSource = source,
        indication = indication,
        enabled = enabled,
        onClick = onClick
    )
}
