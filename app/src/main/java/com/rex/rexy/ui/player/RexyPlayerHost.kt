package com.rex.rexy.ui.player

import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.unit.lerp as lerpDp
import com.rex.rexy.ui.theme.RexyFontFamily

@Composable
fun RexyPlayerHost(
    state: PlaybackUiState,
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

        // Mini-player and full player share one surface.
        val compactWidth = screenWidth - 28.dp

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
            30.dp,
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

                // The SAME artwork placeholder grows and moves.
                val artworkSize = lerpDp(
                    44.dp,
                    fullArtworkSize,
                    expansion
                )

                val artworkX = lerpDp(
                    8.dp,
                    (screenWidth - fullArtworkSize) / 2,
                    expansion
                )

                val artworkY = lerpDp(
                    10.dp,
                    fullArtworkTop,
                    expansion
                )

                LocalSongArtwork(
                    song = song,
                    iconSize = lerpDp(
                        23.dp,
                        72.dp,
                        expansion
                    ),
                    modifier = Modifier
                        .offset(x = artworkX, y = artworkY)
                        .size(artworkSize)
                        .clip(RoundedCornerShape(22.dp))
                )

                // The SAME song information changes position.
                val titleX = lerpDp(
                    62.dp,
                    28.dp,
                    expansion
                )

                val titleY = lerpDp(
                    14.dp,
                    fullTitleTop,
                    expansion
                )

                val compactTextWidth =
                    (compactWidth - 126.dp)
                        .coerceAtLeast(100.dp)

                val titleWidth = lerpDp(
                    compactTextWidth,
                    screenWidth - 56.dp,
                    expansion
                )

                Column(
                    modifier = Modifier
                        .offset(x = titleX, y = titleY)
                        .width(titleWidth),
                    verticalArrangement =
                        Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = song.title,
                        fontSize = (14f + 8f * expansion).sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = RexyFontFamily,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Text(
                        text = song.artist,
                        fontSize = (12f + 2f * expansion).sp,
                        fontFamily = RexyFontFamily,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Play button travels with the transformation.
                val buttonSize = lerpDp(
                    44.dp,
                    64.dp,
                    expansion
                )

                val buttonX = lerpDp(
                    compactWidth - 52.dp,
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
                        onClick = onSkipPrevious,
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
                        onClick = onSkipNext,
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

                    Text(
                        text = "NOW PLAYING",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = topInset + 18.dp)
                            .graphicsLayer {
                                alpha = detailsAlpha
                            }
                    )
                }
            }
        }
    }
}

private fun formatPlaybackTime(durationMs: Long): String {
    val seconds = durationMs.coerceAtLeast(0L) / 1000L
    val minutes = seconds / 60L
    val remainder = (seconds % 60L)
        .toString()
        .padStart(2, '0')

    return "$minutes:$remainder"
}