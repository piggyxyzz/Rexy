package com.rex.rexy.ui.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import com.rex.rexy.ui.DragVelocityTracker
import com.rex.rexy.ui.components.RexySearchFocusHost
import com.rex.rexy.ui.theme.RexyIndication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sign

internal val RexySheetCornerRadius = 38.dp
internal val RexySheetEdgeSpacing = 10.dp
internal val RexySheetHorizontalPadding = 22.dp
internal val RexySheetGrabberHeight = 48.dp
internal val RexySheetOpenSpring = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = 420f,
    visibilityThreshold = 0.003f
)
internal val RexySheetSettleSpring = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = 520f,
    visibilityThreshold = 0.003f
)
internal const val REXY_SHEET_SCRIM_ALPHA = 0.32f

internal fun shouldDismissRexySheet(
    released: Boolean,
    offset: Float,
    velocity: Float,
    distanceThreshold: Float,
    velocityThreshold: Float
): Boolean = released && offset > 0f && (
    offset + min(0f, velocity) * 0.12f >= distanceThreshold ||
        (offset >= distanceThreshold / 3f && velocity > velocityThreshold)
    )

@Composable
internal fun RexySheetGrabber(onDismiss: () -> Unit, enabled: Boolean = true) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(width = 64.dp, height = RexySheetGrabberHeight)
                .then(
                    if (enabled) {
                        Modifier.semantics { contentDescription = "Dismiss sheet" }
                            .clickable(
                                interactionSource = null,
                                indication = RexyIndication,
                                role = Role.Button,
                                onClick = onDismiss
                            )
                    } else Modifier
                ),
            contentAlignment = Alignment.Center
        ) {
            Box(Modifier.size(width = 36.dp, height = 4.dp).background(color.copy(alpha = 0.62f), CircleShape))
        }
    }
}

@Composable
internal fun RexyPlayerSheet(
    title: String?,
    panelTint: State<Color>,
    onDismiss: () -> Unit,
    dismissEnabled: Boolean = true,
    dismissOnOutsideTap: Boolean = true,
    onRequestDismiss: (close: () -> Unit) -> Unit = { it() },
    onOpened: suspend () -> Unit = {},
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
                var immediate = true
                onRequestDismiss {
                    if (immediate && !motion.closing) motion.dismiss(velocity) { latestDismiss() }
                    else close()
                }
                immediate = false
            }
            if (!motion.closing) motion.settle(if (released) velocity else 0f)
        }
    )
    val dragModifier = if (dismissEnabled) {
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
                        var distance = Offset.Zero
                        var canDragDirectly = true
                        var draggingDirectly = false
                        val onGrabber = down.position.y in 0f..RexySheetGrabberHeight.toPx()
                        val slop = viewConfiguration.touchSlop
                        while (true) {
                            val event = awaitPointerEvent(
                                if (onGrabber || draggingDirectly) PointerEventPass.Initial else PointerEventPass.Final
                            )
                            val change = event.changes.firstOrNull { it.id == trackedPointer } ?: break
                            if (!change.pressed) {
                                val next = event.changes.firstOrNull { it.pressed }
                                if (next != null) {
                                    trackedPointer = next.id
                                    distance = Offset.Zero
                                    if (draggingDirectly) change.consume()
                                    continue
                                }
                                // Compose delivers pointer cancellation as a consumed up.
                                released = change.changedToUp()
                                if (draggingDirectly) change.consume()
                                break
                            }
                            val delta = change.positionChangeIgnoreConsumed()
                            if (delta.y != 0f) tracker.addDelta(change.uptimeMillis, change.previousUptimeMillis, delta.y)
                            if (draggingDirectly) {
                                motion.pullBy(delta.y)
                                change.consume()
                            } else if (canDragDirectly) {
                                // In the body, scrollable children get first claim. The grabber owns vertical slop.
                                distance += delta
                                if (change.isConsumed || abs(distance.x) > maxOf(slop, abs(distance.y)) || distance.y < -slop) {
                                    canDragDirectly = false
                                } else if (distance.y > slop && motion.pullBy(distance.y - slop) != Offset.Zero) {
                                    draggingDirectly = true
                                    change.consume()
                                }
                            }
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
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            window?.setWindowAnimations(0)
            window?.setDimAmount(0f)
        }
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
        RexySearchFocusHost(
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
                            drawRect(colors.scrim.copy(alpha = REXY_SHEET_SCRIM_ALPHA * (1f - motion.fraction)))
                        }
                    }
                    .focusProperties { canFocus = false }
                    .clickable(
                        interactionSource = null, indication = null,
                        enabled = dismissOnOutsideTap && dismissEnabled && !closing,
                        onClick = requestDismiss
                    )
                    .clearAndSetSemantics { hideFromAccessibility() }
            )
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .statusBarsPadding().navigationBarsPadding().imePadding()
                    .padding(RexySheetEdgeSpacing),
                contentAlignment = Alignment.BottomCenter
            ) {
                Surface(
                    modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth()
                        .onSizeChanged { motion.measure(it.height) }
                        .graphicsLayer { translationY = motion.fraction * (size.height + 24.dp.toPx()) }
                        .then(dragModifier),
                    shape = RoundedCornerShape(RexySheetCornerRadius),
                    color = colors.surface,
                    contentColor = colors.onSurface
                ) {
                    Column(
                        Modifier.drawWithCache {
                            val brush = artworkPanelGradient(panelTint.value.copy(alpha = 1f), colors.surface, size.height)
                            onDrawBehind { drawRect(brush) }
                        }.padding(start = RexySheetHorizontalPadding, end = RexySheetHorizontalPadding, bottom = 18.dp)
                    ) {
                        RexySheetGrabber(requestDismiss, enabled = dismissEnabled && !closing)
                        if (title != null) {
                            RexySheetContent(title, Modifier.fillMaxWidth()) { label ->
                                Text(
                                    label, Modifier.semantics { heading() },
                                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                        }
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


/**
 * Animates content within a single sheet. Pass a destination depth for reversible nested navigation,
 * and use a null sheet title when the changing content supplies its own headers.
 */
@Composable
internal fun <T> RexySheetContent(
    target: T,
    modifier: Modifier = Modifier,
    depth: ((T) -> Int)? = null,
    content: @Composable (T) -> Unit
) {
    val layoutSign = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
    AnimatedContent(
        targetState = target,
        modifier = modifier,
        transitionSpec = {
            val direction = depth?.let { (it(targetState) - it(initialState)).sign * layoutSign } ?: 0
            if (direction == 0) {
                (fadeIn(tween(150, delayMillis = 35)) togetherWith fadeOut(tween(100)))
                    .using(SizeTransform { _, _ -> tween(185) })
            } else {
                val enter: EnterTransition = slideInHorizontally(tween(250)) { direction * it / 3 } +
                    fadeIn(tween(175, delayMillis = 35))
                val exit: ExitTransition = slideOutHorizontally(tween(250)) { -direction * it / 3 } +
                    fadeOut(tween(125))
                (enter togetherWith exit).using(SizeTransform { _, _ -> tween(250) })
            }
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

    fun shouldDismiss(released: Boolean, velocity: Float, threshold: Float, fling: Float): Boolean =
        shouldDismissRexySheet(released, fraction * travel, velocity, min(threshold, height * 0.3f), fling)

    fun open() {
        if (!closing && !dragging) {
            animateTo(0f, 0f, RexySheetOpenSpring)
        }
    }

    fun settle(velocity: Float = 0f) {
        animateTo(0f, velocity, RexySheetSettleSpring)
    }

    fun dismiss(velocity: Float? = null, finished: () -> Unit) {
        closing = true
        regrabbableExit = velocity != null
        animateTo(1f, velocity ?: 0f, RexySheetSettleSpring, finished)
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
