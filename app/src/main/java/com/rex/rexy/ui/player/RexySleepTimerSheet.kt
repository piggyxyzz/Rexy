package com.rex.rexy.ui.player

import android.os.SystemClock
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rex.rexy.R
import com.rex.rexy.playback.PlaybackUiState
import com.rex.rexy.playback.RexySleepTimer
import com.rex.rexy.playback.SleepTimerState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import androidx.compose.ui.graphics.Color
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker

private const val MIN_MINUTES = 1
private const val MAX_MINUTES = 120
private const val ARC_START = 135f
private const val ARC_SWEEP = 270f

private const val CONTENT_REVEAL_START = 0.70f

private val panelOpenSpring = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = 310f,
    visibilityThreshold = 0.003f
)
private val panelCloseSpring = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = 255f,
    visibilityThreshold = 0.003f
)

private fun timerContainerBounds(source: Rect, destination: Size, progress: Float): Rect {
    val remaining = 1f - progress
    return Rect(
        left = source.left * remaining,
        top = source.top * remaining,
        right = source.right + (destination.width - source.right) * progress,
        bottom = source.bottom + (destination.height - source.bottom) * progress
    )
}

@Composable
internal fun RexySleepTimerSheet(
    sourceBounds: Rect,
    panelTint: State<Color>,
    sourceFill: Color,
    sourceIconTint: Color,
    timer: SleepTimerState,
    playback: PlaybackUiState,
    playbackPosition: State<Long>,
    maxHeight: Dp,
    onDismiss: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    var progress by remember { mutableFloatStateOf(0f) }
    var progressVelocity by remember { mutableFloatStateOf(0f) }
    var motionJob by remember { mutableStateOf<Job?>(null) }
    var dragging by remember { mutableStateOf(false) }
    var closing by remember { mutableStateOf(false) }
    var applyingTimerAction by remember { mutableStateOf(false) }
    var panelBounds by remember { mutableStateOf<Rect?>(null) }
    var overlayOrigin by remember { mutableStateOf(Offset.Zero) }
    val currentSourceBounds by rememberUpdatedState(sourceBounds)
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val timerIcon = painterResource(R.drawable.rexy_sleep_timer)

    val bottomInset = WindowInsets.navigationBars
        .asPaddingValues()
        .calculateBottomPadding()
    val destination = panelBounds
    val travelPx = if (destination == null) {
        1f
    } else {
        // Map downward motion to the top edge as it travels back to the button.
        (sourceBounds.top - destination.top).coerceAtLeast(destination.height * 0.5f)
            .coerceAtLeast(1f)
    }
    val contentInteractive by remember {
        derivedStateOf { progress >= 0.94f && !closing && !dragging }
    }
    val timerActionAvailable = timer.active || (timer.available && playback.song != null)

    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    var minutes by remember { mutableIntStateOf(30) }
    var endOfSong by remember { mutableStateOf(false) }
    var now by remember(timer.deadlineMs) {
        mutableLongStateOf(SystemClock.elapsedRealtime())
    }

    fun animatePanel(target: Float, velocity: Float, onFinished: () -> Unit = {}) {
        motionJob?.cancel()
        motionJob = scope.launch {
            if (progress != target) {
                animate(
                    initialValue = progress,
                    targetValue = target,
                    initialVelocity = velocity,
                    animationSpec = if (target == 1f) panelOpenSpring else panelCloseSpring
                ) { value, speed ->
                    progress = value.coerceIn(0f, 1f)
                    progressVelocity = if (value == progress) speed else 0f
                }
            }
            progress = target
            progressVelocity = 0f
            onFinished()
        }
    }

    val panelReady = destination != null
    LaunchedEffect(panelReady) {
        if (panelReady && !closing) animatePanel(target = 1f, velocity = 0f)
    }

    fun dismissSheet(
        initialVelocity: Float = progressVelocity,
        afterDismiss: (() -> Unit)? = null
    ) {
        if (closing) return
        closing = true
        dragging = false
        applyingTimerAction = afterDismiss != null
        animatePanel(target = 0f, velocity = initialVelocity) {
            afterDismiss?.invoke()
            currentOnDismiss()
        }
    }

    fun settleSheet(completed: Boolean, velocityY: Float, travel: Float) {
        if (!dragging) return
        dragging = false
        val velocity = (-velocityY / travel).coerceIn(-4f, 4f)
        val shouldDismiss = completed && (progress < 0.78f || (velocityY > 1000f && progress < 0.97f))

        if (shouldDismiss) {
            dismissSheet(initialVelocity = velocity)
        } else {
            animatePanel(target = 1f, velocity = velocity)
        }
    }

    BackHandler {
        dismissSheet()
    }

    LaunchedEffect(timer.deadlineMs) {
        if (timer.deadlineMs != null) {
            while (true) {
                now = SystemClock.elapsedRealtime()
                if (timer.remainingMs(now) == 0L) break
                delay(
                    (timer.remainingMs(now) % 1000L)
                        .takeIf { it > 0L } ?: 1000L
                )
            }
        }
    }

    val remaining = if (timer.endOfSong) {
        (playback.durationMs - playbackPosition.value)
            .coerceAtLeast(0L)
    } else {
        timer.remainingMs(now)
    }

    val selectedEnd = if (timer.active) timer.endOfSong else endOfSong

    val fraction = when {
        timer.endOfSong -> {
            if (playback.durationMs > 0L) {
                remaining.toFloat() / playback.durationMs
            } else 1f
        }
        timer.active -> {
            if (timer.durationMs > 0L) {
                remaining.toFloat() / timer.durationMs
            } else 0f
        }
        endOfSong -> 1f
        else -> minutes.toFloat() / MAX_MINUTES
    }.coerceIn(0f, 1f)

    val dialValue = when {
        selectedEnd ->
            if (timer.active && playback.durationMs > 0L) {
                formatCountdown(remaining)
            } else {
                "End"
            }
        timer.active -> formatCountdown(remaining)
        else -> minutes.toString()
    }

    val dialCaption = when {
        selectedEnd -> "of current song"
        timer.active -> "remaining"
        else -> "minutes"
    }

    fun selectDuration(value: Int) {
        endOfSong = false
        minutes = value.coerceIn(MIN_MINUTES, MAX_MINUTES)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { overlayOrigin = it.positionInRoot() }
            .pointerInput(travelPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val panel = panelBounds
                    val insideContainer = panel != null && timerContainerBounds(
                        source = currentSourceBounds.translate(-panel.topLeft),
                        destination = panel.size,
                        progress = progress
                    ).contains(down.position + overlayOrigin - panel.topLeft)
                    // Keep unrevealed controls from claiming touches. Continue past this
                    // down's Main pass before asking Compose to measure touch slop.
                    val intercept = !insideContainer || !contentInteractive
                    if (intercept) down.consume()
                    awaitPointerEvent(PointerEventPass.Main)
                    if (!intercept && down.isConsumed) return@awaitEachGesture

                    if (!insideContainer) {
                        waitForUpOrCancellation()?.let { up ->
                            up.consume()
                            dismissSheet()
                        }
                        return@awaitEachGesture
                    }
                    if (applyingTimerAction) return@awaitEachGesture

                    var initialDelta = 0f

                    val start =
                        awaitVerticalTouchSlopOrCancellation(
                            down.id
                        ) { change, overSlop ->
                            if (overSlop > 0f || progress < 1f) {
                                initialDelta = overSlop
                                change.consume()
                            }
                        } ?: return@awaitEachGesture

                    if (applyingTimerAction) return@awaitEachGesture
                    motionJob?.cancel()
                    closing = false
                    dragging = true
                    progressVelocity = 0f

                    val tracker = VelocityTracker()
                    var totalY = 0f
                    var lastSample = start.uptimeMillis
                    var completed = false

                    tracker.addPosition(
                        down.uptimeMillis,
                        Offset.Zero
                    )

                    fun moveBy(
                        amount: Float,
                        time: Long
                    ) {
                        totalY += amount
                        lastSample = time

                        tracker.addPosition(
                            time,
                            Offset(0f, totalY)
                        )

                        if (dragging) {
                            progress = (progress - amount / travelPx).coerceIn(0f, 1f)
                        }
                    }

                    try {
                        moveBy(
                            initialDelta,
                            start.uptimeMillis
                        )

                        completed = verticalDrag(
                            start.id
                        ) { change ->
                            val amount =
                                change.positionChange().y

                            change.consume()

                            moveBy(
                                amount,
                                change.uptimeMillis
                            )
                        }
                    } finally {
                        val velocityY = if (
                            completed &&
                            SystemClock.uptimeMillis() -
                            lastSample <= 100L
                        ) {
                            tracker.calculateVelocity().y
                        } else {
                            0f
                        }

                        settleSheet(
                            completed = completed,
                            velocityY = velocityY,
                            travel = travelPx
                        )
                    }
                }
            }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind { drawRect(Color.Black.copy(alpha = 0.32f * progress)) }
                .semantics {
                    onClick(label = "Dismiss sleep timer") {
                        dismissSheet()
                        true
                    }
                }
        )

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(start = 10.dp, end = 10.dp, bottom = bottomInset + 10.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxHeight)
                    .onGloballyPositioned {
                        panelBounds = Rect(
                            it.positionInRoot(),
                            Size(it.size.width.toFloat(), it.size.height.toFloat())
                        )
                    }
                    .drawWithCache {
                        // The panel is measured at its final size. Only its outline is morphed.
                        val gradient = artworkPanelGradient(panelTint.value, colors.surface, size.height)
                        val clip = Path()
                        val finalRadius = 38.dp.toPx()
                        val iconSize = Size(24.dp.toPx(), 24.dp.toPx())
                        val iconFilter = ColorFilter.tint(sourceIconTint)
                        val borderWidth = 1.dp.toPx()
                        val borderStyle = Stroke(borderWidth)
                        val borderInset = borderWidth / 2f
                        onDrawWithContent {
                            val panel = panelBounds ?: return@onDrawWithContent
                            val amount = progress
                            val source = sourceBounds.translate(-panel.topLeft)
                            val bounds = timerContainerBounds(source, size, amount)
                            val sourceRadius = source.minDimension / 2f
                            val radius = (sourceRadius + (finalRadius - sourceRadius) * amount)
                                .coerceAtMost(bounds.minDimension / 2f)
                            drawArtworkPanelFill(
                                bounds = bounds,
                                radius = radius,
                                progress = amount,
                                sourceFill = sourceFill,
                                surface = colors.surface,
                                gradient = gradient
                            )
                            if (amount > CONTENT_REVEAL_START) {
                                clip.rewind()
                                clip.addRoundRect(RoundRect(bounds, CornerRadius(radius)))
                                clipPath(clip) { this@onDrawWithContent.drawContent() }
                            }
                            if (amount > 0f && bounds.minDimension > borderWidth) {
                                drawRoundRect(
                                    color = colors.onSurface.copy(alpha = 0.06f * amount),
                                    topLeft = bounds.topLeft + Offset(borderInset, borderInset),
                                    size = Size(bounds.width - borderWidth, bounds.height - borderWidth),
                                    cornerRadius = CornerRadius((radius - borderInset).coerceAtLeast(0f)),
                                    style = borderStyle
                                )
                            }
                            val iconAlpha = (1f - amount / 0.45f).coerceIn(0f, 1f)
                            if (iconAlpha > 0f) {
                                translate(bounds.center.x - iconSize.width / 2f, bounds.center.y - iconSize.height / 2f) {
                                    with(timerIcon) { draw(iconSize, alpha = iconAlpha, colorFilter = iconFilter) }
                                }
                            }
                        }
                    },
                propagateMinConstraints = true
            ) {
                CompositionLocalProvider(LocalContentColor provides colors.onSurface) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                val reveal = ((progress - CONTENT_REVEAL_START) / (0.97f - CONTENT_REVEAL_START))
                                    .coerceIn(0f, 1f)
                                alpha = FastOutSlowInEasing.transform(reveal)
                                val panel = panelBounds
                                if (panel != null) {
                                    val source = currentSourceBounds.translate(-panel.topLeft)
                                    translationX = (source.center.x - panel.width / 2f) * (1f - progress)
                                    translationY = source.top * (1f - progress)
                                }
                            }
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(20.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(
                                        width = 34.dp,
                                        height = 4.dp
                                    )
                                    .background(
                                        colors.onSurfaceVariant.copy(
                                            alpha = 0.32f
                                        ),
                                        CircleShape
                                    )
                            )
                        }

                        Text(
                            text = "Sleep timer",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Spacer(Modifier.height(4.dp))

                        Box(
                            modifier = Modifier.weight(1f, fill = false),
                            contentAlignment = Alignment.Center
                        ) {
                            TimerDial(
                                fraction = fraction,
                                value = dialValue,
                                caption = dialCaption,
                                minutes = minutes,
                                adjustable = contentInteractive && !timer.active,
                                active = timer.active,
                                onMinutesChanged = { selectDuration(it) }
                            )
                        }

                        Spacer(Modifier.height(4.dp))

                        Text(
                            text = if (timer.active) {
                                "Playback pauses automatically"
                            } else {
                                "Drag to adjust"
                            },
                            fontSize = 12.sp,
                            color = colors.onSurfaceVariant
                        )

                        Spacer(Modifier.height(14.dp))

                        if (!timer.active) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf(15, 30, 60).forEach { preset ->
                                    val selected = !endOfSong && minutes == preset
                                    val chipColor by animateColorAsState(
                                        targetValue = if (selected) {
                                            colors.onSurface.copy(alpha = 0.15f)
                                        } else {
                                            colors.onSurface.copy(alpha = 0.05f)
                                        },
                                        animationSpec = tween(180),
                                        label = "Sleep preset chip"
                                    )

                                    Surface(
                                        onClick = {
                                            selectDuration(preset)
                                            haptic.performHapticFeedback(
                                                HapticFeedbackType.LongPress
                                            )
                                        },
                                        enabled = contentInteractive,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(38.dp),
                                        shape = CircleShape,
                                        color = chipColor
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = "$preset min",
                                                fontSize = 13.sp,
                                                fontWeight = if (selected) {
                                                    FontWeight.SemiBold
                                                } else {
                                                    FontWeight.Normal
                                                }
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(Modifier.height(8.dp))

                            val endOfSongColor by animateColorAsState(
                                targetValue = if (endOfSong) {
                                    colors.onSurface.copy(alpha = 0.11f)
                                } else {
                                    colors.onSurface.copy(alpha = 0.045f)
                                },
                                animationSpec = tween(180),
                                label = "Sleep timer end-of-song"
                            )

                            Surface(
                                onClick = { endOfSong = !endOfSong },
                                enabled = contentInteractive,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(20.dp),
                                color = endOfSongColor
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .padding(horizontal = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "End of current song",
                                        modifier = Modifier.weight(1f),
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium
                                    )

                                    RadioButton(
                                        selected = endOfSong,
                                        onClick = null
                                    )
                                }
                            }

                            Spacer(Modifier.height(10.dp))
                        }

                        Button(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)

                                dismissSheet {
                                    if (timer.active) {
                                        RexySleepTimer.cancel()
                                    } else if (endOfSong) {
                                        RexySleepTimer.startAtEndOfSong()
                                    } else {
                                        RexySleepTimer.start(minutes)
                                    }
                                }
                            },
                            enabled = contentInteractive && timerActionAvailable,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.onSurface,
                                contentColor = colors.surface,
                                disabledContainerColor = if (timerActionAvailable) colors.onSurface else Color.Unspecified,
                                disabledContentColor = if (timerActionAvailable) colors.surface else Color.Unspecified
                            )
                        ) {
                            Text(
                                text = if (timer.active) {
                                    "Cancel timer"
                                } else {
                                    "Start timer"
                                },
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TimerDial(
    fraction: Float,
    value: String,
    caption: String,
    minutes: Int,
    adjustable: Boolean,
    active: Boolean,
    onMinutesChanged: (Int) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val update by rememberUpdatedState(onMinutesChanged)

    var dragging by remember { mutableStateOf(false) }

    val displayedFraction by animateFloatAsState(
        targetValue = fraction,
        animationSpec = tween(
            durationMillis = if (dragging) 120 else 220
        ),
        label = "Sleep timer dial"
    )

    val thumbRadius by animateFloatAsState(
        targetValue = if (dragging) 8f else 6f,
        animationSpec = tween(120),
        label = "Sleep timer thumb radius"
    )

    val strokeWidth by animateFloatAsState(
        targetValue = if (dragging) 6.5f else 5f,
        animationSpec = tween(120),
        label = "Sleep timer stroke width"
    )

    val drag = if (adjustable) {
        Modifier.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = true)
                val center = Offset(size.width / 2f, size.height / 2f)
                val radius = minOf(size.width, size.height) / 2f - 14.dp.toPx()

                if (
                    kotlin.math.abs(
                        (down.position - center).getDistance() - radius
                    ) > 32.dp.toPx()
                ) {
                    return@awaitEachGesture
                }

                fun setFromPoint(point: Offset) {
                    val delta = point - center
                    val angle = (
                            (
                                    atan2(
                                        delta.y.toDouble(),
                                        delta.x.toDouble()
                                    ) * 180.0 / PI - ARC_START + 360.0
                                    ) % 360.0
                            ).toFloat()

                    val progress = if (angle <= ARC_SWEEP) {
                        angle / ARC_SWEEP
                    } else if (angle < (ARC_SWEEP + 360f) / 2f) {
                        1f
                    } else {
                        0f
                    }

                    update(
                        (progress * MAX_MINUTES)
                            .roundToInt()
                            .coerceIn(MIN_MINUTES, MAX_MINUTES)
                    )
                }

                dragging = true
                down.consume()
                setFromPoint(down.position)

                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull {
                        it.id == down.id
                    } ?: break

                    if (change.isConsumed) break

                    if (change.pressed) {
                        setFromPoint(change.position)
                    }

                    change.consume()

                    if (!change.pressed) break
                }

                dragging = false
            }
        }.semantics {
            contentDescription = "Timer duration in minutes"
            progressBarRangeInfo = ProgressBarRangeInfo(
                current = minutes.toFloat(),
                range = MIN_MINUTES.toFloat()..MAX_MINUTES.toFloat(),
                steps = MAX_MINUTES - MIN_MINUTES - 1
            )
            setProgress {
                update(it.roundToInt().coerceIn(MIN_MINUTES, MAX_MINUTES))
                true
            }
        }
    } else {
        Modifier
    }

    Box(
        modifier = Modifier
            .size(164.dp)
            .then(drag),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val radius = size.minDimension / 2f - 14.dp.toPx()
            val topLeft = center - Offset(radius, radius)
            val arcSize = Size(radius * 2f, radius * 2f)
            val stroke = Stroke(
                width = strokeWidth.dp.toPx(),
                cap = StrokeCap.Round
            )

            drawArc(
                color = colors.onSurface.copy(alpha = 0.10f),
                startAngle = ARC_START,
                sweepAngle = ARC_SWEEP,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = stroke
            )

            drawArc(
                color = colors.onSurface.copy(alpha = 0.90f),
                startAngle = ARC_START,
                sweepAngle = ARC_SWEEP * displayedFraction,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = stroke
            )

            val angle = (ARC_START + ARC_SWEEP * displayedFraction) * PI / 180.0
            val thumb = center + Offset(
                (radius * cos(angle)).toFloat(),
                (radius * sin(angle)).toFloat()
            )

            drawCircle(
                color = colors.onSurface,
                radius = thumbRadius.dp.toPx(),
                center = thumb
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                fontSize = if (value.length > 4) 35.sp else 46.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = (-1.5).sp,
                maxLines = 1,
                color = colors.onSurface
            )

            Text(
                text = caption,
                fontSize = 13.sp,
                color = colors.onSurfaceVariant
            )
        }
    }
}

private fun formatCountdown(ms: Long): String {
    val seconds = (ms.coerceAtLeast(0L) + 999L) / 1000L
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}
