package com.rex.rexy.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rex.rexy.playback.PlaybackUiState
import com.rex.rexy.ui.components.LocalSongArtwork
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.unit.lerp as lerpDp
import com.rex.rexy.ui.theme.RexyFontFamily
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import kotlin.math.abs

@Composable
fun RexyPlayerHost(
    state: PlaybackUiState,
    openRequest: Int,
    onTogglePlayback: () -> Unit,
    onSeek: (Long) -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    val song = state.song ?: return
    val colors = MaterialTheme.colorScheme

    var expanded by rememberSaveable {
        mutableStateOf(false)
    }

    val scope = rememberCoroutineScope()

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

    val expansionSpring = spring<Float>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow
    )

    fun animateExpansion(target: Boolean) {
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
        animateExpansion(false)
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
        val compactWidth = screenWidth - 48.dp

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

        val playerBottom = lerpDp(
            bottomInset + 96.dp,
            0.dp,
            expansion
        )

        val cornerRadius = lerpDp(
            34.dp,
            0.dp,
            expansion
        )

        // Responsive full-player geometry.
        val fullArtworkSize = (screenWidth - 56.dp)
            .coerceAtMost(screenHeight * 0.38f)
            .coerceAtLeast(140.dp)

        val fullArtworkTop = topInset + 62.dp
        val fullTitleTop =
            fullArtworkTop + fullArtworkSize + 24.dp

        val fullProgressTop = (fullTitleTop + 90.dp)
            .coerceAtMost(screenHeight - 142.dp)

        val fullButtonTop = (fullProgressTop + 58.dp)
            .coerceAtMost(
                screenHeight - bottomInset - 86.dp
            )

        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = playerBottom)
                .width(playerWidth)
                .height(playerHeight)
                .pointerInput(dragDistancePx, swipeThresholdPx) {
                    var totalDrag = 0f

                    detectVerticalDragGestures(
                        onDragStart = {
                            totalDrag = 0f
                            draggedExpansion = expansionAnimation.value
                            isDragging = true
                        },

                        onVerticalDrag = { change, dragAmount ->
                            change.consume()

                            totalDrag += dragAmount

                            draggedExpansion = (
                                    draggedExpansion -
                                            dragAmount / dragDistancePx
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
                .clickable(enabled = !expanded) {
                    animateExpansion(true)
                },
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
            Box(modifier = Modifier.fillMaxSize()) {

                // Atmosphere stays behind every player element.
                ArtworkAtmosphere(
                    song = song,
                    expansion = expansion,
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
                    44.dp,
                    fullArtworkSize,
                    expansion
                )

                val artworkX = lerpDp(
                    12.dp,
                    (screenWidth - fullArtworkSize) / 2,
                    expansion
                )

                val artworkY = lerpDp(
                    12.dp,
                    fullArtworkTop,
                    expansion
                )

                Box(
                    modifier = Modifier
                        .offset(x = artworkX, y = artworkY)
                        .size(artworkSize)
                        .clip(
                            RoundedCornerShape(
                                lerpDp(10.dp, 22.dp, expansion)
                            )
                        )
                        .graphicsLayer {
                            translationX = animatedHorizontalDrag * 0.10f
                        }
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
                    68.dp,
                    28.dp,
                    expansion
                )

                val titleY = lerpDp(
                    16.dp,
                    fullTitleTop,
                    expansion
                )

                val compactTextWidth =
                    (compactWidth - 136.dp)
                        .coerceAtLeast(100.dp)

                val titleWidth = lerpDp(
                    compactTextWidth,
                    screenWidth - 56.dp,
                    expansion
                )

                AnimatedContent(
                    targetState = song,
                    contentKey = { it.uri },
                    transitionSpec = {
                        trackSlide(trackDirection, trackTravelPx)
                    },
                    modifier = Modifier
                        .offset(x = titleX, y = titleY)
                        .width(titleWidth)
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
                            fontSize = (14f + 8f * expansion).sp,
                            lineHeight = (18f + 6f * expansion).sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = RexyFontFamily,
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        Text(
                            text = displayedSong.artist,
                            fontSize = (12f + 2f * expansion).sp,
                            lineHeight = (16f + 8f * expansion).sp,
                            fontFamily = RexyFontFamily,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Play button travels with the transformation.
                val buttonSize = lerpDp(
                    44.dp,
                    64.dp,
                    expansion
                )

                val buttonX = lerpDp(
                    compactWidth - 56.dp,
                    (screenWidth - 64.dp) / 2,
                    expansion
                )

                val buttonY = lerpDp(
                    12.dp,
                    fullButtonTop,
                    expansion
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
                                alpha = expansion * 0.12f
                            ),
                            CircleShape
                        )
                ) {
                    RexyPlayPauseIcon(state.isPlaying)
                }

                // Previous/Next fade in around the shared play button.
                val skipAlpha = (
                        (expansion - 0.72f) / 0.28f
                        ).coerceIn(0f, 1f)

                if (expansion > 0f) {
                    RexySkipButton(
                        isNext = false,
                        enabled = expansion >= 0.98f && state.hasPrevious,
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
                        enabled = expansion >= 0.98f && state.hasNext,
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
                    expansion = expansion,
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
                    )
                }

                // Expanded-only timestamps.
                val detailsAlpha =
                    ((expansion - 0.6f) / 0.4f)
                        .coerceIn(0f, 1f)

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
                            .clip(RoundedCornerShape(50))
                            .background(
                                colors.onSurfaceVariant.copy(alpha = 0.65f)
                            )
                            .graphicsLayer {
                                alpha = detailsAlpha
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