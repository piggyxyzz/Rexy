
package com.rex.rexy.ui.player

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp as lerpDp
import androidx.compose.animation.core.Animatable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

@Composable
fun RexySeekBar(
    playbackPosition: State<Long>,
    durationMs: Long,
    expansion: Float,
    onSeek: (Long) -> Unit,
    onScrubPreview: (Long?) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val progress = playbackProgress(playbackPosition.value, durationMs)

    var isScrubbing by remember {
        mutableStateOf(false)
    }

    var scrubFraction by remember {
        mutableFloatStateOf(0f)
    }

    var pendingSeekMs by remember {
        mutableStateOf<Long?>(null)
    }

    val latestProgress by rememberUpdatedState(
        progress.coerceIn(0f, 1f)
    )

    val latestScrubPreview by rememberUpdatedState(
        onScrubPreview
    )

    val animatedProgress = remember {
        Animatable(progress.coerceIn(0f, 1f))
    }

    LaunchedEffect(progress, isScrubbing, pendingSeekMs) {
        if (!isScrubbing && pendingSeekMs == null) {
            animatedProgress.animateTo(
                targetValue = progress.coerceIn(0f, 1f),
                animationSpec = tween(300)
            )
        }
    }

    LaunchedEffect(pendingSeekMs, durationMs) {
        val target = pendingSeekMs
            ?: return@LaunchedEffect

        animatedProgress.snapTo(scrubFraction)

        withTimeoutOrNull(1200L) {
            snapshotFlow { latestProgress }.first {
                abs(it.toDouble() * durationMs - target) <= 500.0
            }
        }

        pendingSeekMs = null
        latestScrubPreview(null)
    }

    val displayedFraction = if (
        isScrubbing || pendingSeekMs != null
    ) {
        scrubFraction
    } else {
        animatedProgress.value
    }

    val thumbScale by animateFloatAsState(
        targetValue = if (isScrubbing) 1.4f else 1f,
        animationSpec = spring(
            stiffness = Spring.StiffnessMedium
        ),
        label = "Seek thumb scale"
    )

    val thumbAlpha by animateFloatAsState(
        targetValue = (
                (expansion - 0.75f) / 0.25f
                ).coerceIn(0f, 1f),
        animationSpec = tween(160),
        label = "Seek thumb appearance"
    )

    val trackHeight = lerpDp(2.dp, 4.dp, expansion)
    val touchHeight = lerpDp(2.dp, 40.dp, expansion)

    val seekGestures = if (
        expansion >= 0.98f && durationMs > 0L
    ) {
        Modifier
            .pointerInput(durationMs) {
                detectTapGestures(
                    onTap = { position ->
                        pendingSeekMs = null
                        onScrubPreview(null)

                        val fraction = fractionAt(
                            position.x,
                            size.width
                        )

                        onSeek(
                            (fraction * durationMs.toFloat()).toLong()
                        )
                    }
                )
            }
            .pointerInput(durationMs) {
                detectHorizontalDragGestures(
                    onDragStart = { position ->
                        isScrubbing = true
                        pendingSeekMs = null

                        scrubFraction = fractionAt(
                            position.x,
                            size.width
                        )

                        onScrubPreview(
                            (scrubFraction * durationMs.toFloat()).toLong()
                        )
                    },

                    onHorizontalDrag = { change, _ ->
                        change.consume()

                        scrubFraction = fractionAt(
                            change.position.x,
                            size.width
                        )

                        onScrubPreview(
                            (scrubFraction * durationMs.toFloat()).toLong()
                        )
                    },

                    onDragEnd = {
                        val target =
                            (scrubFraction * durationMs.toFloat()).toLong()

                        pendingSeekMs = target
                        onSeek(target)
                        isScrubbing = false
                    },

                    onDragCancel = {
                        isScrubbing = false
                        onScrubPreview(null)
                    }
                )
            }
    } else {
        Modifier
    }

    BoxWithConstraints(
        modifier = modifier
            .height(touchHeight)
            .then(seekGestures)
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .height(trackHeight)
                .clip(CircleShape)
                .background(
                    colors.onSurface.copy(alpha = 0.16f)
                )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(
                        displayedFraction.coerceIn(0f, 1f)
                    )
                    .fillMaxHeight()
                    .background(colors.onSurface)
            )
        }

        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset(
                    x = (maxWidth - 10.dp) *
                            displayedFraction.coerceIn(0f, 1f)
                )
                .size(10.dp)
                .graphicsLayer {
                    alpha = thumbAlpha
                    scaleX = thumbScale
                    scaleY = thumbScale
                }
                .background(
                    colors.onSurface,
                    CircleShape
                )
        )
    }
}

private fun fractionAt(
    x: Float,
    width: Int
): Float {
    return (x / width.coerceAtLeast(1).toFloat())
        .coerceIn(0f, 1f)
}

internal fun playbackProgress(positionMs: Long, durationMs: Long): Float =
    if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
