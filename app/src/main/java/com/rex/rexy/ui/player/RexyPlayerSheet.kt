package com.rex.rexy.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.flow.first

@Composable
internal fun RexyPlayerSheet(
    title: String,
    panelTint: State<Color>,
    onDismiss: () -> Unit,
    dismissEnabled: Boolean = true,
    onRequestDismiss: (close: () -> Unit) -> Unit = { it() },
    onOpened: suspend () -> Unit = {},
    actions: @Composable (close: () -> Unit) -> Unit,
    content: @Composable ColumnScope.(close: () -> Unit) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val progress = remember { Animatable(0f) }
    val latestDismiss by rememberUpdatedState(onDismiss)
    var closing by remember { mutableStateOf(false) }
    val close: () -> Unit = { closing = true }
    val requestDismiss = {
        if (dismissEnabled && !closing) onRequestDismiss(close)
    }

    LaunchedEffect(closing) {
        if (closing) {
            progress.animateTo(0f, tween(190))
            latestDismiss()
        } else {
            progress.animateTo(1f, spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 420f))
        }
    }

    Dialog(
        onDismissRequest = requestDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnClickOutside = false
        )
    ) {
        val keyboard = LocalSoftwareKeyboardController.current
        LaunchedEffect(closing) {
            if (closing) {
                keyboard?.hide()
            } else {
                snapshotFlow { progress.value }.first { it >= 0.99f }
                onOpened()
            }
        }
        Box(
            Modifier.fillMaxSize().then(
                if (closing) Modifier
                    .semantics { hideFromAccessibility() }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).consume()
                        }
                    }
                else Modifier
            )
        ) {
            Box(
                Modifier.matchParentSize()
                    .drawWithCache { onDrawBehind { drawRect(colors.scrim.copy(alpha = 0.32f * progress.value)) } }
                    .clickable(interactionSource = null, indication = null, enabled = dismissEnabled && !closing, onClick = requestDismiss)
                    .semantics { contentDescription = "Dismiss sheet" }
            )
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .statusBarsPadding().navigationBarsPadding().imePadding()
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                contentAlignment = Alignment.BottomCenter
            ) {
                Surface(
                    modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth()
                        .graphicsLayer { translationY = (size.height + 24.dp.toPx()) * (1f - progress.value) },
                    shape = RoundedCornerShape(38.dp),
                    color = colors.surface,
                    contentColor = colors.onSurface
                ) {
                    Column(
                        Modifier.drawWithCache {
                            val brush = artworkPanelGradient(panelTint.value.copy(alpha = 1f), colors.surface, size.height)
                            onDrawBehind { drawRect(brush) }
                        }.padding(horizontal = 22.dp, vertical = 18.dp)
                    ) {
                        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(12.dp))
                        // Leave room for actions even when the IME constrains the available height.
                        Column(Modifier.weight(1f, fill = false)) { content(close) }
                        Spacer(Modifier.height(8.dp))
                        FlowRow(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                        ) { actions(close) }
                    }
                }
            }
        }
    }
}
