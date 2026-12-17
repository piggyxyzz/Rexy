package com.rex.rexy.ui.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.AnimationSpec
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
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Velocity
import com.rex.rexy.ui.DragVelocityTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sign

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
    val scope = rememberCoroutineScope()
    val exitPadding = with(LocalDensity.current) { 24.dp.toPx() }
    val motion = remember(scope, exitPadding) { SheetMotion(scope, exitPadding) }
    val latestDismiss by rememberUpdatedState(onDismiss)
    val latestOpened by rememberUpdatedState(onOpened)
    val close: () -> Unit = {
        if (!motion.closing) motion.dismiss { latestDismiss() }
    }
    val requestDismiss = {
        if (dismissEnabled && !motion.closing) onRequestDismiss(close)
    }
    val requestBack = {
        if (dismissEnabled && !motion.closing) (onBackRequest ?: onRequestDismiss)(close)
    }

    val finishDrag by rememberUpdatedState<(Boolean, Float, Float, Float) -> Unit>(
        { released, velocity, distanceThreshold, velocityThreshold ->
            if (dismissEnabled && motion.shouldDismiss(released, velocity, distanceThreshold, velocityThreshold)) {
                onRequestDismiss {
                    if (!motion.closing) motion.dismiss(velocity) { latestDismiss() }
                }
            }
            if (!motion.closing) motion.settle(if (released) velocity else 0f)
        }
    )
    val dragModifier = if (dragToDismiss && dismissEnabled) {
        Modifier.pointerInput(motion) {
            val distanceThreshold = 88.dp.toPx()
            val velocityThreshold = 900.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                motion.beginPointer()
                val tracker = DragVelocityTracker()
                var released = false
                try {
                    if (motion.regrabbableExit) {
                        // The outgoing sheet owns hits, but keeps settling until vertical slop wins.
                        down.consume()
                        var distance = Offset.Zero
                        val slop = viewConfiguration.touchSlop
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                released = change.changedToUp()
                                if (motion.dragging) change.consume()
                                break
                            }
                            if (change.isConsumed) break
                            val delta = change.positionChange()
                            if (delta.y != 0f) tracker.addDelta(change.uptimeMillis, change.previousUptimeMillis, delta.y)
                            if (motion.dragging) {
                                motion.pullBy(delta.y)
                            } else {
                                distance += delta
                                if (abs(distance.x) > maxOf(slop, abs(distance.y))) break
                                if (abs(distance.y) <= slop) continue
                                if (!motion.regrabbableExit) break
                                motion.grab()
                                motion.pullBy(distance.y - sign(distance.y) * slop)
                            }
                            change.consume()
                        }
                    } else {
                        var trackedPointer = down.id
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Final)
                            val change = event.changes.firstOrNull { it.id == trackedPointer } ?: break
                            if (!change.pressed) {
                                val next = event.changes.firstOrNull { it.pressed }
                                if (next != null) {
                                    trackedPointer = next.id
                                    continue
                                }
                                // Compose delivers pointer cancellation as a consumed up.
                                released = change.changedToUp()
                                break
                            }
                            val delta = change.positionChangeIgnoreConsumed().y
                            if (delta != 0f) tracker.addDelta(change.uptimeMillis, change.previousUptimeMillis, delta)
                        }
                    }
                } finally {
                    if (motion.dragging) {
                        val velocity = if (released) tracker.velocity(currentEvent.changes.first().uptimeMillis) else 0f
                        finishDrag(released, velocity, distanceThreshold, velocityThreshold)
                    }
                    motion.endPointer()
                }
            }
        }.nestedScroll(motion)
    } else Modifier

    LaunchedEffect(motion) { motion.open() }

    Dialog(
        onDismissRequest = requestBack,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnClickOutside = false
        )
    ) {
        val keyboard = LocalSoftwareKeyboardController.current
        val closing = motion.closing
        var opened by remember(motion) { mutableStateOf(false) }
        LaunchedEffect(closing) {
            if (closing) {
                keyboard?.hide()
            } else if (!opened) {
                snapshotFlow { motion.fraction }.first { it <= 0.01f }
                opened = true
                latestOpened()
            }
        }
        Box(
            Modifier.fillMaxSize()
                .then(if (closing) Modifier.clearAndSetSemantics { hideFromAccessibility() } else Modifier)
                .then(
                    if (closing && (!motion.regrabbableExit || !dismissEnabled)) Modifier.pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).consume()
                        }
                    } else Modifier
                )
        ) {
            Box(
                Modifier.matchParentSize()
                    .drawWithCache {
                        onDrawBehind {
                            drawRect(colors.scrim.copy(alpha = 0.32f * (1f - motion.fraction)))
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
                        .onSizeChanged { motion.measure(it.height) }
                        .graphicsLayer { translationY = motion.fraction * (size.height + 24.dp.toPx()) }
                        .then(dragModifier),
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

private class SheetMotion(private val scope: CoroutineScope, private val exitPadding: Float) : NestedScrollConnection {
    var fraction by mutableFloatStateOf(1f)
        private set
    var closing by mutableStateOf(false)
        private set
    var regrabbableExit by mutableStateOf(false)
        private set
    var dragging = false
        private set
    private var height = 0
    private val travel get() = (height + exitPadding).coerceAtLeast(1f)
    private var ownsPointer = false
    private var trackingPointer = false
    private var job: Job? = null

    fun measure(height: Int) {
        this.height = height
    }

    fun beginPointer() {
        ownsPointer = false
        trackingPointer = true
    }

    fun endPointer() {
        trackingPointer = false
    }

    fun grab() {
        job?.cancel()
        dragging = true
        ownsPointer = true
        closing = false
        regrabbableExit = false
    }

    fun pullBy(delta: Float): Offset {
        val previous = fraction
        val next = (previous + delta / travel).coerceIn(0f, maxOf(previous, height / travel))
        if (next == previous || height == 0) return Offset.Zero
        if (!dragging) grab()
        fraction = next
        return Offset(0f, (next - previous) * travel)
    }

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
        if (trackingPointer && !closing && source == NestedScrollSource.UserInput && fraction > 0f && available.y < 0f) {
            pullBy(available.y)
        } else Offset.Zero

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
        if (trackingPointer && !closing && source == NestedScrollSource.UserInput && available.y > 0f) pullBy(available.y)
        else Offset.Zero

    override suspend fun onPreFling(available: Velocity): Velocity =
        if (ownsPointer && fraction > 0f) Velocity(0f, available.y) else Velocity.Zero

    fun shouldDismiss(released: Boolean, velocity: Float, threshold: Float, fling: Float): Boolean {
        val offset = fraction * travel
        return released && offset > 0f && (
            (offset + min(0f, velocity) * 0.12f >= min(threshold, height * 0.3f)) ||
                (offset >= threshold / 3f && velocity > fling)
            )
    }

    fun open() {
        if (!closing && !dragging) {
            animateTo(0f, 0f, spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 420f))
        }
    }

    fun settle(velocity: Float = 0f) {
        animateTo(0f, velocity, spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 520f))
    }

    fun dismiss(velocity: Float? = null, finished: () -> Unit) {
        closing = true
        regrabbableExit = velocity != null
        val spec = if (velocity == null) tween<Float>(190)
        else spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 520f)
        animateTo(1f, velocity ?: 0f, spec, finished)
    }

    private fun animateTo(
        target: Float,
        velocity: Float,
        spec: AnimationSpec<Float>,
        finished: () -> Unit = {}
    ) {
        job?.cancel()
        dragging = false
        job = scope.launch {
            animate(fraction, target, initialVelocity = velocity / travel, animationSpec = spec) { value, _ ->
                fraction = value.coerceIn(0f, 1f)
            }
            fraction = target
            finished()
        }
    }
}
