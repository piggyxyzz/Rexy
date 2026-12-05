
package com.rex.rexy.ui.player

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rex.rexy.playback.PlaybackUiState
import com.rex.rexy.ui.components.LocalSongArtwork
import kotlin.math.roundToInt
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.zIndex
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.LinearEasing
import kotlinx.coroutines.delay
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
@Composable
internal fun RexyQueueSheet(
    progress: () -> Float,
    interactive: Boolean,
    state: PlaybackUiState,
    onDragBy: (Float, Float) -> Float,
    onDragFinished: (Boolean) -> Unit,
    onTrackSelected: (Int) -> Unit,
    onTrackMoved: (Int, Int) -> Boolean
) {
    val colors = MaterialTheme.colorScheme

    val topInset = WindowInsets.statusBars
        .asPaddingValues()
        .calculateTopPadding()

    val bottomInset = WindowInsets.navigationBars
        .asPaddingValues()
        .calculateBottomPadding()

    val density = LocalDensity.current

    val dismissThreshold = with(density) {
        96.dp.toPx()
    }

    val flingThreshold = with(density) {
        900.dp.toPx()
    }

    val currentDragBy by rememberUpdatedState(onDragBy)
    val currentDragFinished by rememberUpdatedState(onDragFinished)
    val currentInteractive by rememberUpdatedState(interactive)

    var dismissDragPx by remember {
        mutableFloatStateOf(0f)
    }

    var listDismissing by remember {
        mutableStateOf(false)
    }

    fun settleDismiss(close: Boolean) {
        dismissDragPx = 0f
        listDismissing = false

        if (currentInteractive) {
            currentDragFinished(!close)
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val sheetHeight = (
                maxHeight - topInset - 124.dp
                ).coerceAtLeast(240.dp)

        val sheetTravelPx = with(density) {
            sheetHeight.toPx()
        }

        fun moveSheet(delta: Float): Float {
            val consumed = currentDragBy(
                delta,
                sheetTravelPx
            )

            dismissDragPx = (
                    dismissDragPx + consumed
                    ).coerceAtLeast(0f)

            return consumed
        }

        // Fixed sheet geometry; only its placement changes.
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(sheetHeight)
                .offset {
                    IntOffset(
                        x = 0,
                        y = (
                                (1f - progress()) * sheetTravelPx
                                ).roundToInt()
                    )
                }
                .padding(
                    start = 14.dp,
                    end = 14.dp,
                    bottom = bottomInset + 12.dp
                )
        ) {
            val sheetShape = RoundedCornerShape(32.dp)

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(sheetShape)
                    .background(colors.surface)
                    .border(
                        width = 1.dp,
                        color = colors.outline.copy(alpha = 0.55f),
                        shape = sheetShape
                    )
            ) {
                // Centered grabber with a comfortable drag area.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .pointerInput(interactive, sheetTravelPx) {
                            if (!interactive) return@pointerInput

                            detectVerticalDragGestures(
                                onDragStart = {
                                    dismissDragPx = 0f
                                },

                                onVerticalDrag = { change, amount ->
                                    change.consume()
                                    moveSheet(amount)
                                },

                                onDragEnd = {
                                    settleDismiss(
                                        close = dismissDragPx >= dismissThreshold
                                    )
                                },

                                onDragCancel = {
                                    settleDismiss(close = false)
                                }
                            )
                        }
                ) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 11.dp)
                            .width(42.dp)
                            .height(5.dp)
                            .clip(CircleShape)
                            .background(
                                colors.onSurfaceVariant.copy(alpha = 0.55f)
                            )
                    )
                    Text(
                        text = "Up Next",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 22.dp, bottom = 4.dp)
                    )
                }

                val listState = rememberLazyListState()

                val rowHeight = 64.dp
                val rowHeightPx = with(density) {
                    rowHeight.roundToPx().toFloat()
                }

                val edgeThreshold = with(density) {
                    44.dp.toPx()
                }

                // Keep artwork identity stable after reordering.
                val trackKeys = remember(state.queue) {
                    val occurrences = mutableMapOf<String, Int>()

                    state.queue.associate { track ->
                        val base = track.song?.uri?.toString()
                            ?: "${track.title}:${track.artist}"

                        val occurrence = occurrences[base] ?: 0
                        occurrences[base] = occurrence + 1

                        track.index to "$base#$occurrence"
                    }
                }

                // Visual order during dragging.
                // The real queue changes only when released.
                var previewTracks by remember(
                    state.queue,
                    state.currentIndex
                ) {
                    mutableStateOf(state.queue)
                }

                var draggedIndex by remember(
                    state.queue,
                    state.currentIndex
                ) {
                    mutableStateOf<Int?>(null)
                }

                var dragTop by remember {
                    mutableFloatStateOf(0f)
                }

                var isSettling by remember(
                    state.queue,
                    state.currentIndex
                ) {
                    mutableStateOf(false)
                }

                var dropProgress by remember {
                    mutableFloatStateOf(0f)
                }

                // Reordering and sheet dismissal must never compete.
                val isReordering by rememberUpdatedState(
                    draggedIndex != null
                )

                val queueNestedScroll = remember(
                    listState,
                    sheetTravelPx,
                    dismissThreshold,
                    flingThreshold
                ) {
                    object : NestedScrollConnection {

                        override fun onPreScroll(
                            available: Offset,
                            source: NestedScrollSource
                        ): Offset {
                            if (
                                !currentInteractive ||
                                isReordering ||
                                source != NestedScrollSource.UserInput
                            ) {
                                return Offset.Zero
                            }

                            if (!listDismissing) {
                                return Offset.Zero
                            }

                            // Once dismissal begins, the sheet owns
                            // the gesture until it returns to its
                            // starting position.
                            val delta = if (available.y < 0f) {
                                available.y.coerceAtLeast(-dismissDragPx)
                            } else {
                                available.y
                            }

                            return Offset(
                                x = 0f,
                                y = moveSheet(delta)
                            )
                        }

                        override fun onPostScroll(
                            consumed: Offset,
                            available: Offset,
                            source: NestedScrollSource
                        ): Offset {
                            if (
                                !currentInteractive ||
                                isReordering ||
                                source != NestedScrollSource.UserInput
                            ) {
                                return Offset.Zero
                            }

                            // Let the list scroll normally first.
                            // Only use downward movement that the
                            // list could not consume at its top.
                            if (
                                available.y > 0f &&
                                !listState.canScrollBackward
                            ) {
                                val moved = moveSheet(available.y)

                                if (moved > 0f) {
                                    listDismissing = true
                                }

                                return Offset(
                                    x = 0f,
                                    y = moved
                                )
                            }

                            return Offset.Zero
                        }

                        override suspend fun onPreFling(
                            available: Velocity
                        ): Velocity {
                            if (
                                !currentInteractive ||
                                isReordering ||
                                !listDismissing
                            ) {
                                return Velocity.Zero
                            }

                            val shouldClose =
                                dismissDragPx >= dismissThreshold ||
                                        (
                                                dismissDragPx > 0f &&
                                                        available.y > flingThreshold
                                                )

                            settleDismiss(close = shouldClose)

                            return Velocity(
                                x = 0f,
                                y = available.y
                            )
                        }
                    }
                }

// Recover gracefully if a scroll gesture is interrupted.
                LaunchedEffect(
                    listState.isScrollInProgress,
                    listDismissing
                ) {
                    if (
                        listDismissing &&
                        !listState.isScrollInProgress
                    ) {
                        delay(80L)

                        if (
                            listDismissing &&
                            !listState.isScrollInProgress
                        ) {
                            settleDismiss(
                                close = dismissDragPx >= dismissThreshold
                            )
                        }
                    }
                }

                fun updatePreviewOrder() {
                    val dragged = draggedIndex ?: return

                    if (isSettling) return

                    val minimum = state.currentIndex + 1
                    val maximum = previewTracks.lastIndex

                    if (minimum > maximum) return

                    val from = previewTracks.indexOfFirst {
                        it.index == dragged
                    }

                    if (from < minimum) return

                    val target = (
                            listState.firstVisibleItemIndex +
                                    (
                                            (dragTop + listState.firstVisibleItemScrollOffset) /
                                                    rowHeightPx
                                            ).roundToInt()
                            ).coerceIn(minimum, maximum)

                    if (target != from) {
                        previewTracks =
                            previewTracks.toMutableList().apply {
                                add(target, removeAt(from))
                            }
                    }
                }

                LaunchedEffect(
                    isSettling,
                    draggedIndex,
                    state.queue,
                    state.currentIndex
                ) {
                    val from = draggedIndex
                        ?: return@LaunchedEffect

                    if (!isSettling) {
                        return@LaunchedEffect
                    }

                    val target = previewTracks.indexOfFirst {
                        it.index == from
                    }

                    animate(
                        initialValue = 0f,
                        targetValue = 1f,
                        animationSpec = tween(
                            durationMillis = 160,
                            easing = FastOutSlowInEasing
                        )
                    ) { value, _ ->
                        dropProgress = value
                    }

                    if (
                        target <= state.currentIndex ||
                        !onTrackMoved(from, target)
                    ) {
                        previewTracks = state.queue
                    }

                    draggedIndex = null
                    isSettling = false
                    dropProgress = 0f
                }

                // Automatically scroll while dragging near an edge.
                LaunchedEffect(
                    draggedIndex,
                    state.queue,
                    state.currentIndex
                ) {
                    if (draggedIndex == null) {
                        return@LaunchedEffect
                    }

                    while (draggedIndex != null && !isSettling) {
                        delay(16L)

                        val layout = listState.layoutInfo

                        val topDistance =
                            dragTop - layout.viewportStartOffset

                        val bottomDistance =
                            layout.viewportEndOffset -
                                    dragTop - rowHeightPx

                        val speed = when {
                            topDistance < edgeThreshold ->
                                -((edgeThreshold - topDistance) /
                                        edgeThreshold)
                                    .coerceIn(0f, 1f)

                            bottomDistance < edgeThreshold ->
                                ((edgeThreshold - bottomDistance) /
                                        edgeThreshold)
                                    .coerceIn(0f, 1f)

                            else -> 0f
                        }

                        if (speed != 0f) {
                            listState.scrollBy(
                                speed * rowHeightPx * 0.20f
                            )
                            updatePreviewOrder()
                        }
                    }
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .nestedScroll(queueNestedScroll),
                    contentPadding = PaddingValues(
                        start = 20.dp,
                        end = 20.dp,
                        top = 4.dp,
                        bottom = 24.dp
                    )
                ) {
                    items(
                        items = previewTracks,
                        key = { trackKeys.getValue(it.index) }
                    ) { track ->

                        val current =
                            track.index == state.currentIndex

                        val canReorder =
                            track.index > state.currentIndex

                        val isDragged =
                            draggedIndex == track.index

                        val itemKey =
                            trackKeys.getValue(track.index)

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(rowHeight)
                                .animateItem(
                                    fadeInSpec = null,
                                    fadeOutSpec = null,
                                    placementSpec =
                                        if (isDragged) null
                                        else spring(
                                            dampingRatio =
                                                Spring.DampingRatioNoBouncy,
                                            stiffness = 380f
                                        )
                                )
                                .zIndex(
                                    if (isDragged) 1f else 0f
                                )
                                .graphicsLayer {
                                    translationY = if (isDragged) {
                                        val itemOffset = listState.layoutInfo
                                            .visibleItemsInfo
                                            .firstOrNull {
                                                it.key == itemKey
                                            }?.offset

                                        if (itemOffset != null) {
                                            (dragTop - itemOffset) *
                                                    (1f - dropProgress)
                                        } else {
                                            0f
                                        }
                                    } else {
                                        0f
                                    }
                                }
                                .clip(
                                    RoundedCornerShape(10.dp)
                                )
                                .background(
                                    if (isDragged) {
                                        colors.surface
                                    } else {
                                        androidx.compose.ui.graphics
                                            .Color.Transparent
                                    }
                                )
                                .clickable(
                                    enabled = !current &&
                                            draggedIndex == null
                                ) {
                                    onTrackSelected(track.index)
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 2.dp),
                                verticalAlignment =
                                    Alignment.CenterVertically,
                                horizontalArrangement =
                                    Arrangement.spacedBy(12.dp)
                            ) {
                                if (track.song != null) {
                                    LocalSongArtwork(
                                        song = track.song,
                                        iconSize = 22.dp,
                                        animateArtwork = false,
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(
                                                RoundedCornerShape(8.dp)
                                            )
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(
                                                RoundedCornerShape(8.dp)
                                            )
                                            .background(
                                                colors.onSurface.copy(
                                                    alpha = 0.07f
                                                )
                                            ),
                                        contentAlignment =
                                            Alignment.Center
                                    ) {
                                        Text(
                                            text = "♫",
                                            fontSize = 20.sp,
                                            color =
                                                colors.onSurfaceVariant
                                        )
                                    }
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement =
                                        Arrangement.spacedBy(3.dp)
                                ) {
                                    Text(
                                        text = track.title,
                                        style =
                                            MaterialTheme.typography
                                                .bodyMedium,
                                        fontWeight = if (current) {
                                            FontWeight.SemiBold
                                        } else {
                                            FontWeight.Medium
                                        },
                                        color = colors.onSurface,
                                        maxLines = 1,
                                        overflow =
                                            TextOverflow.Ellipsis
                                    )

                                    Text(
                                        text = track.artist,
                                        style =
                                            MaterialTheme.typography
                                                .bodySmall,
                                        color =
                                            colors.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow =
                                            TextOverflow.Ellipsis
                                    )
                                }

                                if (current) {
                                    Box(
                                        modifier = Modifier.size(44.dp),
                                        contentAlignment =
                                            Alignment.Center
                                    ) {
                                        QueuePlayingIndicator(
                                            playing = state.isPlaying
                                        )
                                    }
                                } else if (canReorder) {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .semantics {
                                                contentDescription =
                                                    "Reorder ${track.title}"
                                            }
                                            .pointerInput(
                                                track.index,
                                                state.queue,
                                                state.currentIndex
                                            ) {
                                                detectVerticalDragGestures(
                                                    onDragStart = {
                                                        val item =
                                                            listState
                                                                .layoutInfo
                                                                .visibleItemsInfo
                                                                .firstOrNull {
                                                                    it.key ==
                                                                            itemKey
                                                                }

                                                        if (item != null && draggedIndex == null) {
                                                            dropProgress = 0f
                                                            isSettling = false
                                                            dragTop =
                                                                item.offset
                                                                    .toFloat()

                                                            draggedIndex =
                                                                track.index
                                                        }
                                                    },
                                                    onVerticalDrag = {
                                                            change, amount ->

                                                        if (
                                                            draggedIndex == track.index &&
                                                            !isSettling
                                                        ) {
                                                            change.consume()

                                                            val layout =
                                                                listState
                                                                    .layoutInfo

                                                            val start =
                                                                layout
                                                                    .viewportStartOffset
                                                                    .toFloat()

                                                            val end = (
                                                                    layout
                                                                        .viewportEndOffset -
                                                                            rowHeightPx
                                                                    ).coerceAtLeast(
                                                                    start
                                                                )

                                                            dragTop = (
                                                                    dragTop + amount
                                                                    ).coerceIn(
                                                                    start,
                                                                    end
                                                                )

                                                            updatePreviewOrder()
                                                        }
                                                    },
                                                    onDragEnd = {
                                                        if (
                                                            draggedIndex == track.index &&
                                                            !isSettling
                                                        ) {
                                                            isSettling = true
                                                        }
                                                    },
                                                    onDragCancel = {
                                                        if (
                                                            draggedIndex == track.index &&
                                                            !isSettling
                                                        ) {
                                                            draggedIndex = null
                                                            dropProgress = 0f
                                                            previewTracks = state.queue
                                                        }
                                                    }
                                                )
                                            },
                                        contentAlignment =
                                            Alignment.Center
                                    ) {
                                        Canvas(
                                            modifier = Modifier.size(20.dp)
                                        ) {
                                            val tint =
                                                colors.onSurfaceVariant
                                                    .copy(alpha = 0.65f)

                                            listOf(0.35f, 0.65f)
                                                .forEach { y ->
                                                    drawLine(
                                                        color = tint,
                                                        start = Offset(
                                                            size.width * 0.15f,
                                                            size.height * y
                                                        ),
                                                        end = Offset(
                                                            size.width * 0.85f,
                                                            size.height * y
                                                        ),
                                                        strokeWidth = 1.8.dp.toPx(),
                                                        cap = StrokeCap.Round
                                                    )
                                                }
                                        }
                                    }
                                } else {
                                    Box(
                                        modifier = Modifier.size(44.dp)
                                    )
                                }
                            }

                            // A subtle divider instead of a card border.
                            if (
                                !isDragged &&
                                track.index !=
                                previewTracks.lastOrNull()?.index
                            ) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .fillMaxWidth()
                                        .padding(start = 58.dp)
                                        .height(1.dp)
                                        .background(
                                            colors.outline.copy(
                                                alpha = 0.45f
                                            )
                                        )
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QueuePlayingIndicator(
    playing: Boolean
) {
    val tint = MaterialTheme.colorScheme.onSurface

    val phase = if (playing) {
        val transition = rememberInfiniteTransition(
            label = "Queue playing indicator"
        )

        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = 6.283185f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = 950,
                    easing = LinearEasing
                )
            ),
            label = "Playing indicator phase"
        )

        value
    } else {
        0f
    }

    Canvas(modifier = Modifier.size(20.dp)) {
        repeat(3) { index ->
            val fraction = if (playing) {
                0.25f + 0.55f * (
                        0.5f + 0.5f * kotlin.math.sin(
                            phase + index * 2.1f
                        )
                        )
            } else {
                0.25f
            }

            val x = size.width *
                    (0.22f + index * 0.28f)

            drawLine(
                color = tint.copy(
                    alpha = if (playing) 1f else 0.45f
                ),
                start = Offset(
                    x,
                    size.height * 0.85f
                ),
                end = Offset(
                    x,
                    size.height * (0.85f - fraction)
                ),
                strokeWidth = 2.5.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }
}
