
package com.rex.rexy.ui.player

import com.rex.rexy.ui.theme.RexyColors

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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp as lerpDp
import androidx.compose.animation.core.Animatable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private class PendingSeek(
    val targetMs: Long,
    val startingPositionMs: Long,
    val requiresExactPosition: Boolean
) {
    fun isAcknowledged(positionMs: Long): Boolean =
        positionMs == targetMs && (!requiresExactPosition || positionMs != startingPositionMs) ||
            !requiresExactPosition && positionMs != startingPositionMs &&
            abs(positionMs - targetMs) <= 500L
}

@Composable
fun RexySeekBar(
    playbackPosition: State<Long>,
    durationMs: Long,
    expansion: Float,
    onSeek: (Long) -> Unit,
    onScrubPreview: (Long?) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    sourceOffsetMs: Long = 0L
) {
    val colors = MaterialTheme.colorScheme
    val progress = playbackProgress(playbackPosition.value, durationMs)

    var scrubPositionMs by remember { mutableStateOf<Long?>(null) }
    var pendingSeek by remember { mutableStateOf<PendingSeek?>(null) }
    val latestScrubPreview by rememberUpdatedState(onScrubPreview)
    val latestSeek by rememberUpdatedState(onSeek)
    val previewPositionMs = scrubPositionMs ?: pendingSeek?.targetMs

    fun updateScrub(positionMs: Long?) {
        scrubPositionMs = positionMs
        latestScrubPreview(positionMs ?: pendingSeek?.targetMs)
    }

    fun commitSeek(positionMs: Long) {
        val targetMs = positionMs.coerceIn(0L, durationMs)
        // A nearby update for an earlier seek must not acknowledge its replacement.
        pendingSeek = PendingSeek(targetMs, playbackPosition.value, pendingSeek != null)
        updateScrub(null)
        latestSeek(targetMs)
    }

    val animatedProgress = remember {
        Animatable(progress.coerceIn(0f, 1f))
    }

    LaunchedEffect(progress, previewPositionMs == null) {
        if (previewPositionMs == null) {
            animatedProgress.animateTo(
                targetValue = progress.coerceIn(0f, 1f),
                animationSpec = tween(300)
            )
        }
    }

    LaunchedEffect(pendingSeek, playbackPosition, durationMs) {
        val request = pendingSeek ?: return@LaunchedEffect
        withTimeoutOrNull(1200L) {
            snapshotFlow { playbackPosition.value }.first(request::isAcknowledged)
        }
        if (pendingSeek === request) {
            animatedProgress.snapTo(playbackProgress(request.targetMs, durationMs))
            if (pendingSeek === request) {
                pendingSeek = null
                latestScrubPreview(scrubPositionMs)
            }
        }
    }

    fun displayedFraction() = previewPositionMs?.let { playbackProgress(it, durationMs) }
        ?: animatedProgress.value.coerceIn(0f, 1f)

    val thumbScale by animateFloatAsState(
        targetValue = if (scrubPositionMs != null) 1.4f else 1f,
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

    val seekGestures = if (enabled && expansion >= 0.98f && durationMs > 0L) {
        Modifier
            .semantics {
                contentDescription = "Playback position"
                progressBarRangeInfo = ProgressBarRangeInfo(
                    (sourceOffsetMs + (previewPositionMs ?: playbackPosition.value).coerceIn(0L, durationMs)).toFloat(),
                    sourceOffsetMs.toFloat()..(sourceOffsetMs + durationMs).toFloat()
                )
                setProgress { target ->
                    if (!target.isFinite()) false else {
                        commitSeek(target.roundToLong() - sourceOffsetMs)
                        true
                    }
                }
            }
            .pointerInput(durationMs) {
                detectTapGestures(
                    onTap = { position ->
                        commitSeek(positionAt(position.x, size.width, durationMs))
                    }
                )
            }
            .pointerInput(durationMs) {
                try {
                    detectHorizontalDragGestures(
                        onDragStart = { position -> updateScrub(positionAt(position.x, size.width, durationMs)) },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            updateScrub(positionAt(change.position.x, size.width, durationMs))
                        },
                        onDragEnd = { scrubPositionMs?.let(::commitSeek) },
                        onDragCancel = { updateScrub(null) }
                    )
                } finally {
                    if (scrubPositionMs != null) updateScrub(null)
                }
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
                    colors.onSurface.copy(alpha = if (colors.background == RexyColors.LightBackground) 0.23f else 0.16f)
                )
                .drawBehind {
                    val width = (size.width * displayedFraction()).roundToInt().toFloat()
                    val left = if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f
                    drawRect(colors.onSurface, Offset(left, 0f), Size(width, size.height))
                }
        )

        val thumbTravel = maxWidth - 10.dp
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset { IntOffset((thumbTravel * displayedFraction()).roundToPx(), 0) }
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

private fun positionAt(x: Float, width: Int, durationMs: Long): Long =
    ((x / width.coerceAtLeast(1)).coerceIn(0f, 1f) * durationMs).roundToLong()

internal fun playbackProgress(positionMs: Long, durationMs: Long): Float =
    if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
