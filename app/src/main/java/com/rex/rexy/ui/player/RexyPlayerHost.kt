package com.rex.rexy.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rex.rexy.data.local.FavoritesStore
import com.rex.rexy.playback.PlaybackUiState
import com.rex.rexy.ui.components.LocalSongArtwork
import com.rex.rexy.ui.theme.RexyFontFamily
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.unit.lerp as lerpDp
import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.graphics.drawscope.Stroke

@Composable
fun RexyPlayerHost(
    state: PlaybackUiState,
    openRequest: Int,
    onTogglePlayback: () -> Unit,
    onSeek: (Long) -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onQueueTrackSelected: (Int) -> Unit,
    onQueueTrackMoved: (Int, Int) -> Boolean,
    bottomBarVisible: Boolean = true,
    modifier: Modifier = Modifier
) {
    val song = state.song ?: return
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val favorites by FavoritesStore.songs.collectAsState()
    val isFavorite = favorites.any { it.uri == song.uri }

    var expanded by rememberSaveable {
        mutableStateOf(false)
    }

    var showQueue by rememberSaveable {
        mutableStateOf(false)
    }

    var showLyrics by rememberSaveable {
        mutableStateOf(false)
    }

    var lyricsDragProgress by remember {
        mutableStateOf<Float?>(null)
    }

    var lyricsReleaseVelocity by remember {
        mutableFloatStateOf(0f)
    }

    var lyricsSettleRequest by remember {
        mutableIntStateOf(0)
    }

    val lyricsAnimation = remember {
        Animatable(if (showLyrics) 1f else 0f).apply {
            updateBounds(0f, 1f)
        }
    }

    val animatedLyricsProgress by remember {
        derivedStateOf {
            lyricsDragProgress ?: lyricsAnimation.value
        }
    }

    LaunchedEffect(showLyrics, lyricsSettleRequest) {
        val releasedAt = lyricsDragProgress
        val target = if (showLyrics) 1f else 0f

        if (releasedAt != null) {
            lyricsAnimation.snapTo(releasedAt)
            lyricsDragProgress = null

            lyricsAnimation.animateTo(
                targetValue = target,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = 200f
                ),
                initialVelocity = lyricsReleaseVelocity
            )
        } else {
            lyricsAnimation.animateTo(
                targetValue = target,
                animationSpec = tween(durationMillis = 300)
            )
        }
    }

    val scope = rememberCoroutineScope()

    val haptic = LocalHapticFeedback.current

    var artworkDrag by remember {
        mutableFloatStateOf(0f)
    }

    var isArtworkDragging by remember {
        mutableStateOf(false)
    }

    val animatedArtworkDrag by animateFloatAsState(
        targetValue = artworkDrag,
        animationSpec = if (isArtworkDragging) {
            snap()
        } else {
            tween(durationMillis = 180)
        },
        label = "Now Playing artwork swipe"
    )

    // +1: next track enters from right. -1: previous enters from left.
    var trackDirection by remember { mutableIntStateOf(1) }

    LaunchedEffect(song.uri) {
        delay(320L)
        trackDirection = 1 // Automatic track changes normally move forward.
    }

    val expansionAnimation = remember {
        Animatable(if (expanded) 1f else 0f).apply {
            updateBounds(0f, 1f)
        }
    }

    var isDragging by remember {
        mutableStateOf(false)
    }

    var draggedExpansion by remember {
        mutableFloatStateOf(0f)
    }

    var horizontalDrag by remember {
        mutableFloatStateOf(0f)
    }

    var fingerX by remember {
        mutableFloatStateOf(0f)
    }

    var isHorizontalDragging by remember {
        mutableStateOf(false)
    }

    val animatedHorizontalDrag by animateFloatAsState(
        targetValue = horizontalDrag,
        animationSpec = if (isHorizontalDragging) {
            snap()
        } else {
            tween(durationMillis = 180)
        },
        label = "Mini-player horizontal settle"
    )

    val expansion = if (isDragging) {
        draggedExpansion
    } else {
        expansionAnimation.value
    }

    val lyricsProgress = animatedLyricsProgress * expansion

    // One shared transition for the player and queue.
    var queueProgress by remember {
        mutableFloatStateOf(if (showQueue) 1f else 0f)
    }

    var queueMotionJob by remember {
        mutableStateOf<Job?>(null)
    }

    val queueActive = showQueue || queueProgress > 0f

// Read progress during placement instead of recomposing
// the entire queue on every animation frame.
    val queueProgressProvider = remember {
        { queueProgress }
    }

    val visiblePlayerDetail =
        (1f - queueProgress).coerceIn(0f, 1f)

    fun animateQueue(open: Boolean) {
        if (open) showLyrics = false
        queueMotionJob?.cancel()

        val freshOpening = open && !showQueue && queueProgress == 0f

        showQueue = open

        queueMotionJob = scope.launch {
            if (freshOpening) {
                withFrameNanos { }
            }

            animate(
                initialValue = queueProgress,
                targetValue = if (open) 1f else 0f,
                animationSpec = if (freshOpening) {
                    tween(
                        durationMillis = 300,
                        easing = CubicBezierEasing(
                            0.42f, 0f, 0.58f, 1f
                        )
                    )
                } else {
                    spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = if (open) 130f else Spring.StiffnessMediumLow,
                        visibilityThreshold = 0.001f
                    )
                }
            ) { value, _ ->
                queueProgress = value.coerceIn(0f, 1f)
            }
        }
    }

    fun dragQueueBy(
        deltaPx: Float,
        travelPx: Float
    ): Float {
        queueMotionJob?.cancel()

        val previous = queueProgress
        val distance = travelPx.coerceAtLeast(1f)

        queueProgress = (
                previous - deltaPx / distance
                ).coerceIn(0f, 1f)

        return (previous - queueProgress) * distance
    }

    val expansionSpring = spring<Float>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow
    )

    fun animateExpansion(target: Boolean) {
        if (!target) {
            showQueue = false
            showLyrics = false
        }
        expanded = target

        scope.launch {
            expansionAnimation.animateTo(
                targetValue = if (target) 1f else 0f,
                animationSpec = expansionSpring
            )
        }
    }

    LaunchedEffect(openRequest) {
        if (openRequest > 0) {
            animateExpansion(true)
        }
    }

    fun settleDrag(target: Boolean) {
        if (!target) {
            showQueue = false
            showLyrics = false
        }
        val releasedAt = draggedExpansion
        expanded = target

        scope.launch {
            expansionAnimation.snapTo(releasedAt)
            isDragging = false

            expansionAnimation.animateTo(
                targetValue = if (target) 1f else 0f,
                animationSpec = expansionSpring
            )
        }
    }

    BackHandler(enabled = expanded) {
        when {
            queueActive -> animateQueue(false)
            showLyrics -> showLyrics = false
            else -> animateExpansion(false)
        }
    }

    val progress = if (state.durationMs > 0L) {
        (state.positionMs.toFloat() / state.durationMs)
            .coerceIn(0f, 1f)
    } else {
        0f
    }

    var previewPositionMs by remember(song.uri) {
        mutableStateOf<Long?>(null)
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val screenWidth = maxWidth
        val screenHeight = maxHeight

        val topInset = WindowInsets.statusBars
            .asPaddingValues()
            .calculateTopPadding()

        val bottomInset = WindowInsets.navigationBars
            .asPaddingValues()
            .calculateBottomPadding()

        val density = LocalDensity.current

        val dragDistancePx = with(density) {
            (screenHeight - bottomInset - 164.dp)
                .coerceAtLeast(200.dp)
                .toPx()
        }

        val swipeThresholdPx = with(density) {
            80.dp.toPx()
        }

        val horizontalThresholdPx = with(density) {
            68.dp.toPx()
        }

        val maxHorizontalDragPx = with(density) {
            105.dp.toPx()
        }

        val trackTravelPx = with(density) {
            lerpDp(18.dp, 56.dp, expansion).roundToPx()
        }

        // Mini-player and full player share one surface.
        val compactWidth = screenWidth - 40.dp

        val playerWidth = lerpDp(
            compactWidth,
            screenWidth,
            expansion
        )

        val playerHeight = lerpDp(
            68.dp,
            screenHeight,
            expansion
        )

        val miniBottom by animateDpAsState(
            targetValue = bottomInset + if (bottomBarVisible) 96.dp else 16.dp,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMediumLow
            ),
            label = "Mini player bottom placement"
        )
        val playerBottom = lerpDp(miniBottom, 0.dp, expansion)

        val cornerRadius = lerpDp(
            34.dp,
            0.dp,
            expansion
        )

        // Responsive full-player geometry.
        val availableArtworkHeight = (
                screenHeight - topInset - bottomInset - 424.dp
                ).coerceAtLeast(96.dp)

        val fullArtworkSize = (screenWidth - 56.dp)
            .coerceAtMost(screenHeight * 0.38f)
            .coerceAtMost(availableArtworkHeight)
            .coerceAtLeast(96.dp)

        val fullArtworkTop = topInset + 62.dp
        val fullTitleTop =
            fullArtworkTop + fullArtworkSize + 24.dp

        val fullProgressTop = (fullTitleTop + 90.dp)
            .coerceAtMost(screenHeight - 142.dp)

        val fullButtonTop = (fullProgressTop + 58.dp)
            .coerceAtMost(
                screenHeight - bottomInset - 190.dp
            )

        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = playerBottom)
                .width(playerWidth)
                .height(playerHeight)
                .pointerInput(
                    dragDistancePx,
                    swipeThresholdPx,
                    horizontalThresholdPx,
                    maxHorizontalDragPx,
                    queueActive,
                    showLyrics,
                    expanded,
                    screenWidth,
                    topInset,
                    fullArtworkSize,
                    fullArtworkTop,
                    state.hasNext,
                    state.hasPrevious,
                    song.uri,
                    onSkipNext,
                    onSkipPrevious,
                    haptic
                ) {
                    if (queueActive) {
                        return@pointerInput
                    }

                    // Preserve the original mini-player expansion gesture.
                    if (!expanded) {
                        var totalDrag = 0f

                        detectVerticalDragGestures(
                            onDragStart = {
                                totalDrag = 0f
                                draggedExpansion = expansionAnimation.value
                                isDragging = true
                            },
                            onVerticalDrag = { change, amount ->
                                change.consume()

                                totalDrag += amount

                                draggedExpansion = (
                                        draggedExpansion -
                                                amount / dragDistancePx
                                        ).coerceIn(0f, 1f)
                            },
                            onDragEnd = {
                                val target = when {
                                    totalDrag < -swipeThresholdPx -> true
                                    totalDrag > swipeThresholdPx -> false
                                    else -> draggedExpansion >= 0.5f
                                }

                                settleDrag(target)
                            },
                            onDragCancel = {
                                settleDrag(expanded)
                            }
                        )

                        return@pointerInput
                    }

                    val lyricsTravelPx = 144.dp.toPx()
                    val lyricsThresholdPx = 72.dp.toPx()

                    awaitEachGesture {
                        val down = awaitFirstDown(
                            requireUnconsumed = false
                        )

                        if (expansionAnimation.value < 0.98f) {
                            return@awaitEachGesture
                        }

                        val lyricsWasOpen = showLyrics

                        // Don't start another gesture midway through settling.
                        if (
                            (lyricsWasOpen && animatedLyricsProgress < 0.98f) ||
                            (!lyricsWasOpen && animatedLyricsProgress > 0.02f)
                        ) {
                            return@awaitEachGesture
                        }

                        val touch = down.position
                        val widthPx = screenWidth.toPx()
                        val insetPx = topInset.toPx()

                        val artworkSizePx = fullArtworkSize.toPx()
                        val artworkLeftPx = (widthPx - artworkSizePx) / 2f
                        val artworkTopPx = fullArtworkTop.toPx()

                        val onArtwork =
                            !lyricsWasOpen &&
                                    touch.x >= artworkLeftPx &&
                                    touch.x <= artworkLeftPx + artworkSizePx &&
                                    touch.y >= artworkTopPx &&
                                    touch.y <= artworkTopPx + artworkSizePx

                        val onGrabber =
                            abs(touch.x - widthPx / 2f) <= 52.dp.toPx() &&
                                    touch.y >= insetPx &&
                                    touch.y <= insetPx + 43.dp.toPx()

                        // Only the grabber handles player dismissal in lyrics mode.
                        if (lyricsWasOpen && !onGrabber) {
                            return@awaitEachGesture
                        }

                        var firstDelta = Offset.Zero

                        val dragStart = awaitTouchSlopOrCancellation(
                            down.id
                        ) { change, overSlop ->

                            val horizontal =
                                abs(overSlop.x) > abs(overSlop.y)

                            if (onArtwork || !horizontal) {
                                firstDelta = overSlop
                                change.consume()
                            }
                        } ?: return@awaitEachGesture

                        val horizontal =
                            abs(firstDelta.x) > abs(firstDelta.y)

                        // Lock the gesture direction until the finger is released.
                        //
                        // 1 = Track switching
                        // 2 = Lyrics transition
                        // 3 = Player minimization
                        val gestureMode = when {
                            lyricsWasOpen ->
                                if (!horizontal && firstDelta.y > 0f) 3 else 0

                            onArtwork && horizontal -> 1

                            onArtwork && firstDelta.y < 0f -> 2

                            !horizontal -> 3

                            else -> 0
                        }

                        if (gestureMode == 0) {
                            return@awaitEachGesture
                        }

                        var totalY = 0f
                        var completed = false

                        val lyricsVelocityTracker = if (gestureMode == 2) {
                            VelocityTracker().apply {
                                addPosition(down.uptimeMillis, down.position)
                                addPosition(
                                    dragStart.uptimeMillis,
                                    dragStart.position
                                )
                            }
                        } else {
                            null
                        }

                        var lastLyricsSampleTime = dragStart.uptimeMillis

                        when (gestureMode) {
                            1 -> {
                                artworkDrag = 0f
                                isArtworkDragging = true
                            }

                            2 -> {
                                lyricsDragProgress =
                                    if (lyricsWasOpen) 1f else 0f
                            }

                            3 -> {
                                draggedExpansion = expansionAnimation.value
                                isDragging = true
                            }
                        }

                        fun applyDelta(delta: Offset) {
                            totalY += delta.y

                            when (gestureMode) {
                                1 -> {
                                    artworkDrag = (
                                            artworkDrag + delta.x
                                            ).coerceIn(
                                            -maxHorizontalDragPx,
                                            maxHorizontalDragPx
                                        )
                                }

                                2 -> {
                                    val startProgress =
                                        if (lyricsWasOpen) 1f else 0f

                                    lyricsDragProgress = (
                                            startProgress -
                                                    totalY / lyricsTravelPx
                                            ).coerceIn(0f, 1f)
                                }

                                3 -> {
                                    draggedExpansion = (
                                            draggedExpansion -
                                                    delta.y / dragDistancePx
                                            ).coerceIn(0f, 1f)
                                }
                            }
                        }

                        try {
                            applyDelta(firstDelta)

                            completed = drag(dragStart.id) { change ->
                                lyricsVelocityTracker?.addPosition(
                                    change.uptimeMillis,
                                    change.position
                                )

                                lastLyricsSampleTime = change.uptimeMillis

                                val delta = change.positionChange()
                                change.consume()
                                applyDelta(delta)
                            }
                        } finally {
                            when (gestureMode) {
                                1 -> {
                                    val swipe = artworkDrag

                                    artworkDrag = 0f
                                    isArtworkDragging = false

                                    if (completed) {
                                        when {
                                            swipe <= -horizontalThresholdPx &&
                                                    state.hasNext -> {
                                                trackDirection = 1

                                                haptic.performHapticFeedback(
                                                    HapticFeedbackType.TextHandleMove
                                                )

                                                onSkipNext()
                                            }

                                            swipe >= horizontalThresholdPx &&
                                                    state.hasPrevious -> {
                                                trackDirection = -1

                                                haptic.performHapticFeedback(
                                                    HapticFeedbackType.TextHandleMove
                                                )

                                                onSkipPrevious()
                                            }
                                        }
                                    }
                                }

                                2 -> {
                                    val shouldOpen =
                                        completed && totalY <= -lyricsThresholdPx

                                    val recentlyMoving =
                                        android.os.SystemClock.uptimeMillis() -
                                                lastLyricsSampleTime <= 100L

                                    val releaseVelocity = if (
                                        completed && recentlyMoving
                                    ) {
                                        -(lyricsVelocityTracker
                                            ?.calculateVelocity()?.y ?: 0f) /
                                                lyricsTravelPx
                                    } else {
                                        0f
                                    }

                                    lyricsReleaseVelocity = if (shouldOpen) {
                                        releaseVelocity.coerceIn(0f, 4f)
                                    } else {
                                        releaseVelocity.coerceIn(-8f, 0f)
                                    }

                                    if (shouldOpen) {
                                        haptic.performHapticFeedback(
                                            HapticFeedbackType.TextHandleMove
                                        )
                                    }

                                    showLyrics = shouldOpen
                                    lyricsSettleRequest++
                                }

                                3 -> {
                                    val target = if (!completed) {
                                        true
                                    } else {
                                        when {
                                            totalY > swipeThresholdPx -> false
                                            totalY < -swipeThresholdPx -> true
                                            else -> draggedExpansion >= 0.5f
                                        }
                                    }

                                    settleDrag(target)
                                }
                            }
                        }
                    }
                }
                .then(
                    if (!expanded) {
                        Modifier.pointerInput(
                            state.hasNext,
                            state.hasPrevious,
                            onSkipNext,
                            onSkipPrevious
                        ) {
                            detectHorizontalDragGestures(
                                onDragStart = { position ->
                                    horizontalDrag = 0f
                                    fingerX = position.x
                                    isHorizontalDragging = true
                                },

                                onHorizontalDrag = { change, amount ->
                                    change.consume()

                                    horizontalDrag = (
                                            horizontalDrag + amount
                                            ).coerceIn(
                                            -maxHorizontalDragPx,
                                            maxHorizontalDragPx
                                        )

                                    fingerX = change.position.x
                                },

                                onDragEnd = {
                                    val swipe = horizontalDrag

                                    isHorizontalDragging = false
                                    horizontalDrag = 0f

                                    when {
                                        swipe <= -horizontalThresholdPx &&
                                                state.hasNext -> {
                                            trackDirection = 1
                                            onSkipNext()
                                        }

                                        swipe >= horizontalThresholdPx &&
                                                state.hasPrevious -> {
                                            trackDirection = -1
                                            onSkipPrevious()
                                        }
                                    }
                                },

                                onDragCancel = {
                                    isHorizontalDragging = false
                                    horizontalDrag = 0f
                                }
                            )
                        }
                    } else {
                        Modifier
                    }
                )
            ,
            shape = RoundedCornerShape(cornerRadius),
            color = lerpColor(
                colors.surface,
                colors.background,
                expansion
            ),
            border = BorderStroke(
                1.dp,
                colors.outline.copy(
                    alpha = 1f - expansion
                )
            ),
            shadowElevation = (14f * (1f - expansion)).dp
        ) {
            // Restore normal Surface child constraints. The previous full-screen
            // measurement workaround was introduced during profiling experiments
            // and made the compact-to-expanded transition more expensive.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(enabled = !expanded) {
                        animateExpansion(true)
                    }
            ) {

                // Atmosphere stays behind every player element.
                ArtworkAtmosphere(
                    song = song,
                    expansion = expansion * (1f - queueProgress * 0.75f),
                    modifier = Modifier.fillMaxSize()
                )

                // A restrained glow follows horizontal swipes.
                val swipeGlowStrength = (
                        abs(animatedHorizontalDrag) / maxHorizontalDragPx
                        ).coerceIn(0f, 1f)

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawBehind {
                            if (swipeGlowStrength > 0f) {
                                drawRect(
                                    brush = Brush.radialGradient(
                                        0f to colors.onSurface.copy(
                                            alpha = 0.11f * swipeGlowStrength
                                        ),
                                        1f to Color.Transparent,
                                        center = Offset(
                                            x = fingerX.coerceIn(0f, size.width),
                                            y = size.height / 2f
                                        ),
                                        radius = 120.dp.toPx()
                                    )
                                )
                            }
                        }
                )

                // The SAME artwork placeholder grows and moves.
                val artworkSize = lerpDp(
                    lerpDp(
                        lerpDp(44.dp, fullArtworkSize, expansion),
                        56.dp,
                        lyricsProgress
                    ),
                    48.dp,
                    queueProgress
                )

                val artworkX = lerpDp(
                    lerpDp(
                        lerpDp(
                            12.dp,
                            (screenWidth - fullArtworkSize) / 2,
                            expansion
                        ),
                        28.dp,
                        lyricsProgress
                    ),
                    24.dp,
                    queueProgress
                )

                val artworkY = lerpDp(
                    lerpDp(
                        lerpDp(12.dp, fullArtworkTop, expansion),
                        topInset + 50.dp,
                        lyricsProgress
                    ),
                    topInset + 36.dp,
                    queueProgress
                )

                // Gentle Apple Music-inspired play/pause scaling.
                val playingArtworkScale by animateFloatAsState(
                    targetValue = if (state.isPlaying) 1f else 0.97f,
                    animationSpec = tween(durationMillis = 320),
                    label = "Artwork playback scale"
                )

                // Keep the mini-player at its original size.
                val artworkScale = 1f +
                        (playingArtworkScale - 1f) * expansion * visiblePlayerDetail

                val artworkShape = RoundedCornerShape(
                    lerpDp(
                        lerpDp(
                            lerpDp(10.dp, 22.dp, expansion),
                            10.dp,
                            lyricsProgress
                        ),
                        10.dp,
                        queueProgress
                    )
                )

                Box(
                    modifier = Modifier
                        .offset(x = artworkX, y = artworkY)
                        .size(artworkSize)
                        .then(
                            if (
                                expanded &&
                                showLyrics &&
                                !queueActive
                            ) {
                                Modifier
                                    .semantics {
                                        contentDescription = "Close lyrics"
                                    }
                                    .clickable(
                                        interactionSource = null,
                                        indication = null
                                    ) {
                                        haptic.performHapticFeedback(
                                            HapticFeedbackType.TextHandleMove
                                        )

                                        showLyrics = false
                                    }
                            } else {
                                Modifier
                            }
                        )
                        .graphicsLayer {
                            translationX =
                                animatedHorizontalDrag * 0.10f +
                                        animatedArtworkDrag * 0.55f

                            scaleX = artworkScale
                            scaleY = artworkScale
                        }
                        .shadow(
                            // Fixed elevation: no per-frame animated shadow geometry.
                            elevation = 18.dp,
                            shape = artworkShape,
                            clip = false,
                            ambientColor = Color.Black.copy(alpha = 0.42f),
                            spotColor = Color.Black.copy(alpha = 0.56f)
                        )
                        .clip(artworkShape)
                ) {
                    AnimatedContent(
                        targetState = song,
                        contentKey = { it.uri },
                        transitionSpec = {
                            trackSlide(trackDirection, trackTravelPx)
                        },
                        modifier = Modifier.fillMaxSize(),
                        label = "Track artwork transition"
                    ) { displayedSong ->
                        LocalSongArtwork(
                            song = displayedSong,
                            iconSize = lerpDp(23.dp, 72.dp, expansion),
                            modifier = Modifier.fillMaxSize(),
                            animateArtwork = false
                        )
                    }
                }

                // The SAME song information changes position.
                val titleX = lerpDp(
                    lerpDp(
                        lerpDp(68.dp, 28.dp, expansion),
                        100.dp,
                        lyricsProgress
                    ),
                    84.dp,
                    queueProgress
                )

                val titleY = lerpDp(
                    lerpDp(
                        lerpDp(16.dp, fullTitleTop, expansion),
                        topInset + 59.dp,
                        lyricsProgress
                    ),
                    topInset + 39.dp,
                    queueProgress
                )

                // A stable text layout: render the two labels at their final font
                // sizes, then scale the drawing instead of re-shaping text every
                // time the player animation advances.  The title layout width is
                // fixed too, so changing expansion does not force text remeasure.
                val stableTitleWidth = (screenWidth - 116.dp).coerceAtLeast(100.dp)
                val textExpansion =
                    expansion *
                            visiblePlayerDetail *
                            (1f - lyricsProgress * 0.55f)

                AnimatedContent(
                    targetState = song,
                    contentKey = { it.uri },
                    transitionSpec = {
                        trackSlide(trackDirection, trackTravelPx)
                    },
                    modifier = Modifier
                        .offset(x = titleX, y = titleY)
                        .width(
                            lerpDp(
                                stableTitleWidth,
                                (screenWidth - 196.dp).coerceAtLeast(80.dp),
                                lyricsProgress
                            )
                        )
                        .graphicsLayer {
                            translationX = animatedHorizontalDrag * 0.10f
                        },
                    label = "Track title transition"
                ) { displayedSong ->
                    Column(
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = displayedSong.title,
                            fontSize = 22.sp,
                            lineHeight = 24.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = RexyFontFamily,
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.graphicsLayer {
                                transformOrigin = TransformOrigin(0f, 0f)
                                val sizeScale = (14f + 8f * textExpansion) / 22f
                                scaleX = sizeScale
                                scaleY = sizeScale
                            }
                        )

                        Text(
                            text = displayedSong.artist,
                            fontSize = 14.sp,
                            lineHeight = 24.sp,
                            fontFamily = RexyFontFamily,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.graphicsLayer {
                                transformOrigin = TransformOrigin(0f, 0f)
                                val sizeScale = (12f + 2f * textExpansion) / 14f
                                scaleX = sizeScale
                                scaleY = sizeScale
                                // Original mini title took 18sp; full title 24sp.
                                // Keep the artist in its original vertical position.
                                translationY = (-6f * (1f - textExpansion)).sp.toPx()
                            }
                        )
                    }
                }

                // Save the song from Now Playing; the heart is hidden in mini/queue modes.
                val favoriteAlpha = ((expansion - 0.82f) / 0.18f)
                    .coerceIn(0f, 1f) *
                        visiblePlayerDetail *
                        (1f - lyricsProgress)
                RexyFavoriteButton(
                    isFavorite = isFavorite,
                    onToggle = { FavoritesStore.toggle(context, song) },
                    enabled = expansion >= 0.98f &&
                            !queueActive &&
                            !showLyrics &&
                            lyricsProgress < 0.01f,
                    modifier = Modifier
                        .offset(x = screenWidth - 76.dp, y = fullTitleTop + 2.dp)
                        .size(48.dp)
                        .graphicsLayer { alpha = favoriteAlpha }
                )

                if (lyricsProgress > 0f && !queueActive) {
                    val lyricsTop = topInset + 50.dp

                    val lyricsHeight = (
                            fullProgressTop - lyricsTop - 28.dp
                            ).coerceAtLeast(0.dp)

                    RexyLyrics(
                        song = song,
                        positionMs = state.positionMs,
                        durationMs = state.durationMs,
                        onSeek = onSeek,
                        modifier = Modifier
                            .offset(
                                x = 28.dp,
                                y = lyricsTop
                            )
                            .width(screenWidth - 56.dp)
                            .height(lyricsHeight)
                            .graphicsLayer {
                                alpha = lyricsProgress
                                clip = true
                            }
                    )
                }

                val progressTransition = (expansion / 0.4f)
                    .coerceIn(0f, 1f)

                val ringAlpha =
                    (1f - progressTransition) * visiblePlayerDetail

                val seekBarAlpha =
                    progressTransition * visiblePlayerDetail

                // Play button travels with the transformation.
                val buttonSize = lerpDp(
                    lerpDp(44.dp, 64.dp, expansion),
                    48.dp,
                    queueProgress
                )

                val buttonX = lerpDp(
                    lerpDp(compactWidth - 56.dp, (screenWidth - 64.dp) / 2, expansion),
                    screenWidth - 72.dp,
                    queueProgress
                )

                val buttonY = lerpDp(
                    lerpDp(12.dp, fullButtonTop, expansion),
                    topInset + 36.dp,
                    queueProgress
                )

                val interactionSource = remember {
                    MutableInteractionSource()
                }

                val pressed by interactionSource
                    .collectIsPressedAsState()

                val buttonScale by animateFloatAsState(
                    targetValue = if (pressed) 0.86f else 1f,
                    animationSpec = spring(
                        stiffness = Spring.StiffnessMedium
                    ),
                    label = "Player button press"
                )

                IconButton(
                    onClick = onTogglePlayback,
                    interactionSource = interactionSource,
                    modifier = Modifier
                        .offset(x = buttonX, y = buttonY)
                        .size(buttonSize)
                        .graphicsLayer {
                            scaleX = buttonScale
                            scaleY = buttonScale
                        }
                        .background(
                            colors.onSurface.copy(
                                alpha = expansion * 0.12f * visiblePlayerDetail
                            ),
                            CircleShape
                        )
                ) {
                    Box(
                        contentAlignment = Alignment.Center
                    ) {
                        if (ringAlpha > 0f) {
                            key(song.uri) {
                                val ringProgress = animateFloatAsState(
                                    targetValue = progress,
                                    animationSpec = tween(
                                        durationMillis = 300,
                                        easing = LinearEasing
                                    ),
                                    label = "Mini-player circular progress"
                                )

                                Canvas(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .graphicsLayer {
                                            alpha = ringAlpha
                                        }
                                ) {
                                    val strokeWidth = 2.dp.toPx()
                                    val inset = strokeWidth / 2f
                                    val diameter = size.minDimension - strokeWidth

                                    // Unplayed portion.
                                    drawCircle(
                                        color = colors.onSurface.copy(alpha = 0.16f),
                                        radius = diameter / 2f,
                                        style = Stroke(width = strokeWidth)
                                    )

                                    // Played portion.
                                    if (ringProgress.value > 0f) {
                                        drawArc(
                                            color = colors.onSurface,
                                            startAngle = -90f,
                                            sweepAngle = 360f * ringProgress.value,
                                            useCenter = false,
                                            topLeft = Offset(inset, inset),
                                            size = Size(diameter, diameter),
                                            style = Stroke(
                                                width = strokeWidth,
                                                cap = StrokeCap.Round
                                            )
                                        )
                                    }
                                }
                            }
                        }

                        RexyPlayPauseIcon(state.isPlaying)
                    }
                }

                // Previous/Next fade in around the shared play button.
                val skipAlpha = (
                        (expansion - 0.72f) / 0.28f
                        ).coerceIn(0f, 1f) * visiblePlayerDetail

                if (expansion > 0f) {
                    RexySkipButton(
                        isNext = false,
                        enabled = expansion >= 0.98f && !queueActive && state.hasPrevious,
                        onClick = {
                            trackDirection = -1
                            onSkipPrevious()
                        },
                        modifier = Modifier
                            .offset(
                                x = (screenWidth - 48.dp) / 2 - 83.dp,
                                y = fullButtonTop + 8.dp
                            )
                            .size(48.dp)
                            .graphicsLayer {
                                alpha = skipAlpha
                            }
                    )

                    RexySkipButton(
                        isNext = true,
                        enabled = expansion >= 0.98f && !queueActive && state.hasNext,
                        onClick = {
                            trackDirection = 1
                            onSkipNext()
                        },
                        modifier = Modifier
                            .offset(
                                x = (screenWidth - 48.dp) / 2 + 83.dp,
                                y = fullButtonTop + 8.dp
                            )
                            .size(48.dp)
                            .graphicsLayer {
                                alpha = skipAlpha
                            }
                    )
                }

                // One playback progress indicator.
                val progressX = lerpDp(
                    24.dp,
                    28.dp,
                    expansion
                )

                val progressY = lerpDp(
                    65.dp,
                    fullProgressTop,
                    expansion
                )

                val progressWidth = lerpDp(
                    compactWidth - 48.dp,
                    screenWidth - 56.dp,
                    expansion
                )

                key(song.uri) {
                    RexySeekBar(
                    progress = progress,
                    durationMs = state.durationMs,
                    expansion = expansion * visiblePlayerDetail,
                    onSeek = onSeek,
                    onScrubPreview = { previewPositionMs = it },
                    modifier = Modifier
                        .offset(
                            x = progressX,
                            y = progressY - lerpDp(
                                0.dp,
                                18.dp,
                                expansion
                            )
                        )
                        .width(progressWidth)
                        .graphicsLayer { alpha = seekBarAlpha }
                    )
                }

                // Expanded-only timestamps.
                val detailsAlpha =
                    ((expansion - 0.6f) / 0.4f)
                        .coerceIn(0f, 1f) * visiblePlayerDetail

                if (expansion > 0f) {
                    Row(
                        modifier = Modifier
                            .offset(
                                x = 28.dp,
                                y = fullProgressTop + 12.dp
                            )
                            .width(screenWidth - 56.dp)
                            .graphicsLayer {
                                alpha = detailsAlpha
                            },
                        horizontalArrangement =
                            Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = formatPlaybackTime(
                                previewPositionMs ?: state.positionMs
                            ),
                            color = colors.onSurfaceVariant,
                            style =
                                MaterialTheme.typography.labelSmall
                        )

                        Text(
                            text = formatPlaybackTime(
                                state.durationMs
                            ),
                            color = colors.onSurfaceVariant,
                            style =
                                MaterialTheme.typography.labelSmall
                        )
                    }

                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = topInset + 18.dp)
                            .size(width = 40.dp, height = 5.dp)
                            .graphicsLayer {
                                alpha = detailsAlpha
                            }
                            .clip(RoundedCornerShape(50))
                            .background(
                                colors.onSurfaceVariant.copy(alpha = 0.65f)
                            )
                    )

                }

                // Media volume: expanded player only.
                if (expansion >= 0.98f) {
                    RexyVolumeControl(
                        enabled = !queueActive,
                        modifier = Modifier
                            .offset(
                                x = 28.dp,
                                y = fullButtonTop + 68.dp
                            )
                            .width(screenWidth - 56.dp)
                            .graphicsLayer {
                                alpha = visiblePlayerDetail
                            }
                    )
                }

                // Bottom utility row: Lyrics / Output / Queue
                if (expansion >= 0.98f) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = bottomInset + 28.dp)
                            .width(screenWidth - 96.dp)
                            .graphicsLayer { alpha = visiblePlayerDetail },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Lyrics toggle
                        IconButton(
                            onClick = {
                                showLyrics = !showLyrics
                            },
                            enabled = !queueActive,
                            modifier = Modifier
                                .size(44.dp)
                                .background(
                                    colors.onSurface.copy(
                                        alpha = lyricsProgress * 0.16f
                                    ),
                                    CircleShape
                                )
                                .semantics {
                                    contentDescription = if (showLyrics) {
                                        "Close lyrics"
                                    } else {
                                        "Open lyrics"
                                    }
                                }
                        ) {
                            Canvas(modifier = Modifier.size(24.dp)) {
                                val tint = lerpColor(
                                    colors.onSurfaceVariant,
                                    colors.onSurface,
                                    lyricsProgress
                                )
                                val stroke = 2.dp.toPx()

                                // chat bubble outline
                                drawRoundRect(
                                    color = tint,
                                    topLeft = Offset(size.width * 0.12f, size.height * 0.18f),
                                    size = Size(size.width * 0.62f, size.height * 0.54f),
                                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(6.dp.toPx()),
                                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke)
                                )

                                // small tail
                                val tail = Path().apply {
                                    moveTo(size.width * 0.28f, size.height * 0.72f)
                                    lineTo(size.width * 0.25f, size.height * 0.88f)
                                    lineTo(size.width * 0.40f, size.height * 0.74f)
                                    close()
                                }
                                drawPath(tail, tint)

                                // quote marks
                                drawLine(
                                    color = tint,
                                    start = Offset(size.width * 0.28f, size.height * 0.34f),
                                    end = Offset(size.width * 0.28f, size.height * 0.50f),
                                    strokeWidth = stroke,
                                    cap = StrokeCap.Round
                                )
                                drawLine(
                                    color = tint,
                                    start = Offset(size.width * 0.42f, size.height * 0.34f),
                                    end = Offset(size.width * 0.42f, size.height * 0.50f),
                                    strokeWidth = stroke,
                                    cap = StrokeCap.Round
                                )
                            }
                        }

                        // Output placeholder
                        IconButton(
                            onClick = { },
                            modifier = Modifier
                                .size(44.dp)
                                .semantics {
                                    contentDescription = "Output"
                                }
                        ) {
                            Canvas(modifier = Modifier.size(24.dp)) {
                                val tint = colors.onSurfaceVariant
                                val stroke = 2.dp.toPx()

                                // base triangle
                                val triangle = Path().apply {
                                    moveTo(size.width * 0.50f, size.height * 0.72f)
                                    lineTo(size.width * 0.34f, size.height * 0.90f)
                                    lineTo(size.width * 0.66f, size.height * 0.90f)
                                    close()
                                }
                                drawPath(triangle, tint)

                                // broadcast arcs
                                drawArc(
                                    color = tint,
                                    startAngle = 205f,
                                    sweepAngle = 130f,
                                    useCenter = false,
                                    topLeft = Offset(size.width * 0.16f, size.height * 0.30f),
                                    size = Size(size.width * 0.68f, size.height * 0.68f),
                                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke)
                                )

                                drawArc(
                                    color = tint,
                                    startAngle = 215f,
                                    sweepAngle = 110f,
                                    useCenter = false,
                                    topLeft = Offset(size.width * 0.26f, size.height * 0.40f),
                                    size = Size(size.width * 0.48f, size.height * 0.48f),
                                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke)
                                )

                                drawCircle(
                                    color = tint,
                                    radius = 2.2.dp.toPx(),
                                    center = Offset(size.width * 0.50f, size.height * 0.60f)
                                )
                            }
                        }

                        // Queue button
                        IconButton(
                            onClick = { animateQueue(true) },
                            enabled = !queueActive,
                            modifier = Modifier
                                .size(44.dp)
                                .semantics {
                                    contentDescription = "Open Up Next queue"
                                }
                        ) {
                            Canvas(modifier = Modifier.size(24.dp)) {
                                val tint = colors.onSurface
                                val secondary = colors.onSurfaceVariant
                                val stroke = 2.dp.toPx()

                                listOf(0.26f, 0.50f, 0.74f).forEach { y ->
                                    drawLine(
                                        color = secondary,
                                        start = Offset(size.width * 0.14f, size.height * y),
                                        end = Offset(size.width * 0.58f, size.height * y),
                                        strokeWidth = stroke,
                                        cap = StrokeCap.Round
                                    )
                                }

                                val playTriangle = Path().apply {
                                    moveTo(size.width * 0.69f, size.height * 0.28f)
                                    lineTo(size.width * 0.90f, size.height * 0.50f)
                                    lineTo(size.width * 0.69f, size.height * 0.72f)
                                    close()
                                }

                                drawPath(
                                    path = playTriangle,
                                    color = tint
                                )
                            }
                        }
                    }
                }

                // Don't compose the full-screen queue machinery during normal
                // mini/full-player expansion. Keep it composed while exiting.
                if (queueActive) {
                    RexyQueueSheet(
                        progress = queueProgressProvider,
                        interactive = showQueue,
                        state = state,
                        onTrackMoved = onQueueTrackMoved,
                        onDragBy = { delta, distance ->
                            dragQueueBy(delta, distance)
                        },
                        onDragFinished = { open ->
                            animateQueue(open)
                        },
                        onTrackSelected = { index ->
                            if (index != state.currentIndex) {
                                trackDirection =
                                    if (index < state.currentIndex) -1 else 1
                                onQueueTrackSelected(index)
                            }
                        }
                    )
                }
            }
        }
    }
}

// Same direction and timing for album art and song metadata.
private fun trackSlide(direction: Int, distancePx: Int): ContentTransform {
    return (slideInHorizontally(
        animationSpec = tween(260),
        initialOffsetX = { direction * distancePx }
    ) + fadeIn(animationSpec = tween(240))) togetherWith
            (slideOutHorizontally(
                animationSpec = tween(230),
                targetOffsetX = { -direction * distancePx }
            ) + fadeOut(animationSpec = tween(190)))
}

private fun formatPlaybackTime(durationMs: Long): String {
    val seconds = durationMs.coerceAtLeast(0L) / 1000L
    val minutes = seconds / 60L
    val remainder = (seconds % 60L)
        .toString()
        .padStart(2, '0')

    return "$minutes:$remainder"
}
