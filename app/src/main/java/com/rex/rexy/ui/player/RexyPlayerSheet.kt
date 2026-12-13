package com.rex.rexy.ui.player

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Velocity
import com.rex.rexy.ui.DragVelocityTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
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
    showCloseButton: Boolean = false,
    dragToDismiss: Boolean = false,
    onBackRequest: ((close: () -> Unit) -> Unit)? = null,
    actions: (@Composable (close: () -> Unit) -> Unit)? = null,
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

    val requestBack = {
        if (dismissEnabled && !closing) (onBackRequest ?: onRequestDismiss)(close)
    }
    val scope = rememberCoroutineScope()
    val pull = remember(scope) { SheetPull(scope) }
    val canDrag = dragToDismiss && dismissEnabled && !closing
    val latestClosing by rememberUpdatedState(closing)
    val latestRequestDismiss by rememberUpdatedState(requestDismiss)
    val dragModifier = if (canDrag) {
        Modifier.onSizeChanged { pull.height = it.height }
            .pointerInput(pull) {
                val distanceThreshold = 88.dp.toPx()
                val velocityThreshold = 900.dp.toPx()
                try {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        pull.begin()
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Final)
                            if (event.changes.any { it.pressed }) continue
                            if (pull.shouldDismiss(event.changes.any { it.changedToUp() }, distanceThreshold, velocityThreshold)) {
                                latestRequestDismiss()
                            } else pull.settle()
                            break
                        }
                    }
                } finally {
                    if (!latestClosing) pull.settle()
                }
            }
            .nestedScroll(pull)
    } else Modifier

    LaunchedEffect(closing) {
        if (closing) {
            progress.animateTo(0f, tween(190))
            latestDismiss()
        } else {
            progress.animateTo(1f, spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 420f))
        }
    }

    Dialog(
        onDismissRequest = requestBack,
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
                    .drawWithCache {
                        onDrawBehind {
                            val dragFraction = (pull.offset / pull.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                            drawRect(colors.scrim.copy(alpha = 0.32f * progress.value * (1f - dragFraction)))
                        }
                    }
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
                        .then(dragModifier)
                        .graphicsLayer {
                            translationY = (size.height + 24.dp.toPx()) * (1f - progress.value) +
                                pull.offset * progress.value
                        },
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
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            RexySheetContent(title, Modifier.weight(1f)) { label ->
                                Text(label, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold)
                            }
                            if (showCloseButton) {
                                RexyCircularPlayerButton("Close sheet", requestDismiss, enabled = dismissEnabled && !closing) {
                                    Canvas(Modifier.size(18.dp)) {
                                        val inset = 4.dp.toPx()
                                        val end = size.width - inset
                                        val stroke = 1.8.dp.toPx()
                                        drawLine(colors.onSurface, Offset(inset, inset), Offset(end, end), stroke, StrokeCap.Round)
                                        drawLine(colors.onSurface, Offset(end, inset), Offset(inset, end), stroke, StrokeCap.Round)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        // Leave room for actions even when the IME constrains the available height.
                        Column(Modifier.weight(1f, fill = false)) { content(close) }
                        if (actions != null) {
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
}


@Composable
internal fun <T> RexySheetContent(target: T, modifier: Modifier = Modifier, content: @Composable (T) -> Unit) {
    AnimatedContent(
        targetState = target,
        modifier = modifier,
        transitionSpec = {
            (fadeIn(tween(150, delayMillis = 35)) togetherWith fadeOut(tween(100)))
                .using(SizeTransform { _, _ -> tween(185) })
        },
        label = "Sheet content"
    ) { content(it) }
}

private class SheetPull(private val scope: CoroutineScope) : NestedScrollConnection {
    var offset by mutableFloatStateOf(0f)
        private set
    var height by mutableIntStateOf(0)
    private var tracker = DragVelocityTracker()
    private var lastSample = 0L
    private var settleJob: Job? = null

    fun begin() {
        settleJob?.cancel()
        tracker = DragVelocityTracker()
        lastSample = 0L
    }

    private fun move(delta: Float): Offset {
        val next = (offset + delta).coerceIn(0f, height.toFloat())
        val used = next - offset
        if (used != 0f) {
            val now = SystemClock.uptimeMillis()
            tracker.addDelta(now, if (lastSample == 0L) now - 1L else lastSample, used)
            lastSample = now
            offset = next
        }
        return Offset(0f, used)
    }

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
        if (source == NestedScrollSource.UserInput && offset > 0f && available.y < 0f) move(available.y)
        else Offset.Zero

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
        if (source == NestedScrollSource.UserInput && available.y > 0f) move(available.y) else Offset.Zero

    override suspend fun onPreFling(available: Velocity): Velocity =
        if (offset > 0f) Velocity(0f, available.y) else Velocity.Zero

    fun shouldDismiss(released: Boolean, threshold: Float, velocity: Float): Boolean =
        released && (offset >= minOf(threshold, height * 0.3f) && offset > 0f ||
            offset >= threshold / 3f && tracker.velocity() > velocity)

    fun settle() {
        settleJob?.cancel()
        if (offset > 0f) settleJob = scope.launch {
            animate(offset, 0f, initialVelocity = tracker.velocity(),
                animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 520f)
            ) { value, _ -> offset = value.coerceIn(0f, height.toFloat()) }
        }
    }
}
