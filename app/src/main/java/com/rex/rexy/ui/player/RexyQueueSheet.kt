package com.rex.rexy.ui.player

import android.net.Uri
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.IndexedLibrary
import com.rex.rexy.playback.QueueTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import com.rex.rexy.ui.theme.isLight
import com.rex.rexy.ui.theme.rexySongRowClick
import com.rex.rexy.R
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.Icon
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import com.rex.rexy.ui.DragVelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rex.rexy.playback.PlaybackUiState
import com.rex.rexy.ui.components.LocalSongArtwork
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.zIndex
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.LinearEasing
import kotlinx.coroutines.flow.collect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
private const val QUEUE_REVEAL_START = 0.66f
private const val QUEUE_LIST_INTERACTIVE = 0.96f

private fun queueContainerBounds(source: Rect, destination: Size, progress: Float): Rect {
    val remaining = 1f - progress
    return Rect(
        left = source.left * remaining,
        top = source.top * remaining,
        right = source.right + (destination.width - source.right) * progress,
        bottom = source.bottom + (destination.height - source.bottom) * progress
    )
}

internal class QueueMove(val from: Int, val to: Int) {
    fun sourceIndex(row: Int): Int = when {
        row == to -> from
        row >= from && row < to -> row + 1
        row > to && row <= from -> row - 1
        else -> row
    }
}

private fun QueueTrack.withLibraryMetadata(library: Map<Uri, LocalSong>): QueueTrack {
    val local = song?.uri?.let(library::get) ?: return this
    return copy(title = local.displayTitle, artist = local.displayArtist, song = local)
}

@Composable
internal fun RexyQueueSheet(
    sourceBounds: Rect?,
    panelTint: State<Color>,
    progress: () -> Float,
    interactive: Boolean,
    onDismiss: () -> Unit,
    state: PlaybackUiState,
    onGrab: () -> Unit,
    onDragBy: (Float, Float) -> Float,
    onDragFinished: (Boolean, Float) -> Unit,
    onTrackSelected: (Int) -> Unit,
    onTrackMoved: (Int, Int) -> Boolean,
    library: List<LocalSong> = emptyList()
) {
    var byUri by remember(library) {
        mutableStateOf((library as? IndexedLibrary)?.byUri.orEmpty())
    }
    LaunchedEffect(library) {
        if (library.isNotEmpty() && library !is IndexedLibrary) {
            byUri = withContext(Dispatchers.Default) {
                library.associateBy {
                    ensureActive()
                    it.uri
                }
            }
        }
    }
    val colors = MaterialTheme.colorScheme
    val currentTrackFill = if (colors.isLight) colors.surfaceContainerHighest else colors.onSurface.copy(alpha = 0.12f)

    val topInset = WindowInsets.statusBars
        .asPaddingValues()
        .calculateTopPadding()

    val bottomInset = WindowInsets.navigationBars
        .asPaddingValues()
        .calculateBottomPadding()

    val density = LocalDensity.current

    val dismissThreshold = with(density) {
        88.dp.toPx()
    }

    val flingThreshold = with(density) {
        900.dp.toPx()
    }

    val currentSourceBounds by rememberUpdatedState(sourceBounds)
    val currentGrab by rememberUpdatedState(onGrab)
    val currentDragBy by rememberUpdatedState(onDragBy)
    val currentDragFinished by rememberUpdatedState(onDragFinished)
    val currentInteractive by rememberUpdatedState(interactive)

    var dismissDragPx by remember {
        mutableFloatStateOf(0f)
    }

    var listDismissing by remember {
        mutableStateOf(false)
    }

    var panelBounds by remember { mutableStateOf<Rect?>(null) }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val sheetHeight = (maxHeight - topInset - 124.dp).coerceAtLeast(240.dp)
        val destination = panelBounds
        val sheetTravelPx = when {
            destination == null -> with(density) { sheetHeight.toPx() }
            sourceBounds == null -> destination.height
            else -> (sourceBounds.top - destination.top).coerceAtLeast(destination.height * 0.5f)
        }.coerceAtLeast(1f)

        fun settleDismiss(close: Boolean, velocityY: Float = 0f) {
            dismissDragPx = 0f
            listDismissing = false

            val velocity = (-velocityY / sheetTravelPx).coerceIn(-4f, 4f)
            currentDragFinished(!close, velocity)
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

        Box(
            Modifier.matchParentSize()
                .drawBehind { drawRect(colors.scrim.copy(alpha = REXY_SHEET_SCRIM_ALPHA * progress())) }
                .focusProperties { canFocus = false }
                .clickable(interactionSource = null, indication = null, enabled = interactive, onClick = onDismiss)
                .clearAndSetSemantics { hideFromAccessibility() }
        )

        val linesIcon = painterResource(R.drawable.rexy_queue_lines)
        val triangleIcon = painterResource(R.drawable.rexy_queue_triangle)
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(sheetHeight)
                .padding(
                    start = RexySheetEdgeSpacing, end = RexySheetEdgeSpacing,
                    bottom = bottomInset + RexySheetEdgeSpacing
                )
                .onGloballyPositioned {
                    panelBounds = Rect(
                        it.positionInRoot(),
                        Size(it.size.width.toFloat(), it.size.height.toFloat())
                    )
                }
                .drawWithCache {
                    val gradient = artworkPanelGradient(panelTint.value, colors.surface, size.height)
                    val clip = Path()
                    val finalRadius = RexySheetCornerRadius.toPx()
                    val borderWidth = 1.dp.toPx()
                    val borderInset = borderWidth / 2f
                    val borderStyle = Stroke(borderWidth)
                    val iconSize = Size(24.dp.toPx(), 24.dp.toPx())
                    val linesTint = ColorFilter.tint(colors.onSurfaceVariant)
                    val triangleTint = ColorFilter.tint(colors.onSurface)
                    onDrawWithContent {
                        val panel = panelBounds ?: return@onDrawWithContent
                        val amount = progress()
                        val source = sourceBounds?.translate(-panel.topLeft) ?: Rect(Offset.Zero, size)
                        val bounds = queueContainerBounds(source, size, amount)
                        val sourceRadius = source.minDimension / 2f
                        val radius = (sourceRadius + (finalRadius - sourceRadius) * amount)
                            .coerceAtMost(bounds.minDimension / 2f)

                        drawArtworkPanelFill(
                            bounds = bounds,
                            radius = radius,
                            progress = amount,
                            sourceFill = colors.background,
                            surface = colors.surface,
                            gradient = gradient
                        )
                        if (amount > QUEUE_REVEAL_START) {
                            clip.rewind()
                            clip.addRoundRect(RoundRect(bounds, CornerRadius(radius)))
                            clipPath(clip) { this@onDrawWithContent.drawContent() }
                        }
                        if (amount > 0f && bounds.minDimension > borderWidth) {
                            drawRoundRect(
                                color = colors.outline.copy(alpha = 0.55f * amount),
                                topLeft = bounds.topLeft + Offset(borderInset, borderInset),
                                size = Size(bounds.width - borderWidth, bounds.height - borderWidth),
                                cornerRadius = CornerRadius((radius - borderInset).coerceAtLeast(0f)),
                                style = borderStyle
                            )
                        }

                        val iconAlpha = (1f - amount / 0.42f).coerceIn(0f, 1f)
                        if (sourceBounds != null && iconAlpha > 0f) {
                            translate(bounds.center.x - iconSize.width / 2f, bounds.center.y - iconSize.height / 2f) {
                                with(linesIcon) { draw(iconSize, alpha = iconAlpha, colorFilter = linesTint) }
                                with(triangleIcon) { draw(iconSize, alpha = iconAlpha, colorFilter = triangleTint) }
                            }
                        }
                    }
                }
                .pointerInput(sheetTravelPx) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        val panel = panelBounds ?: return@awaitEachGesture
                        val amount = progress()
                        val source = currentSourceBounds?.translate(-panel.topLeft) ?: Rect(Offset.Zero, panel.size)
                        val bounds = queueContainerBounds(source, panel.size, amount)
                        val inside = bounds.contains(down.position)
                        val listReady = currentInteractive && amount >= QUEUE_LIST_INTERACTIVE
                        val onGrabber = inside && down.position.y < bounds.top + 80.dp.toPx()
                        if (listReady && !onGrabber) {
                            var trackedPointer = down.id
                            val tracker = DragVelocityTracker()
                            var released = false
                            try {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Final)
                                    val change = event.changes.firstOrNull { it.id == trackedPointer } ?: break
                                    if (!change.pressed) {
                                        val next = event.changes.firstOrNull { it.pressed }
                                        if (next == null) {
                                            released = change.changedToUp()
                                            break
                                        }
                                        trackedPointer = next.id
                                    } else {
                                        val delta = change.positionChangeIgnoreConsumed().y
                                        if (delta != 0f) {
                                            tracker.addDelta(change.uptimeMillis, change.previousUptimeMillis, delta)
                                        }
                                    }
                                }
                            } finally {
                                if (listDismissing) {
                                    val velocity = if (released) tracker.velocity(currentEvent.changes.first().uptimeMillis) else 0f
                                    settleDismiss(
                                        shouldDismissRexySheet(released, dismissDragPx, velocity, dismissThreshold, flingThreshold),
                                        velocity
                                    )
                                }
                            }
                            return@awaitEachGesture
                        }

                        // Block controls while the queue is still being revealed.
                        if (!listReady) down.consume()
                        awaitPointerEvent(PointerEventPass.Main)
                        if (!inside) return@awaitEachGesture

                        var initialDelta = 0f
                        val start = awaitVerticalTouchSlopOrCancellation(down.id) { change, overSlop ->
                            if (overSlop > 0f || !listReady) {
                                initialDelta = overSlop
                                change.consume()
                            }
                        } ?: return@awaitEachGesture

                        currentGrab()
                        dismissDragPx = 0f
                        val tracker = DragVelocityTracker()
                        tracker.addDelta(start.uptimeMillis, down.uptimeMillis, initialDelta)
                        var completed = false
                        try {
                            moveSheet(initialDelta)
                            completed = verticalDrag(start.id) { change ->
                                val delta = change.positionChange().y
                                tracker.addDelta(change.uptimeMillis, change.previousUptimeMillis, delta)
                                change.consume()
                                moveSheet(delta)
                            }
                        } finally {
                            val velocity = if (completed) tracker.velocity(currentEvent.changes.first().uptimeMillis) else 0f
                            val continuedClosing = !listReady && progress() < 0.5f && dismissDragPx > 0f
                            val close = completed && (continuedClosing ||
                                shouldDismissRexySheet(true, dismissDragPx, velocity, dismissThreshold, flingThreshold))
                            settleDismiss(close, velocity)
                        }
                    }
                }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        // Move the fully measured content with the sheet top. No scaling.
                        val amount = progress()
                        val reveal = ((amount - QUEUE_REVEAL_START) / (0.98f - QUEUE_REVEAL_START))
                            .coerceIn(0f, 1f)
                        alpha = FastOutSlowInEasing.transform(reveal)
                        val panel = panelBounds
                        val source = currentSourceBounds
                        if (panel != null && source != null) {
                            translationX = (source.center.x - panel.center.x) * (1f - amount)
                            translationY = (source.top - panel.top) * (1f - amount)
                        }
                    }
            ) {
                RexySheetGrabber(onDismiss, enabled = interactive)
                Text(
                    "Queue",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = RexySheetHorizontalPadding, bottom = 4.dp)
                        .semantics { heading() }
                )

                val listState = rememberLazyListState(
                    initialFirstVisibleItemIndex = (state.currentIndex - 2)
                        .coerceIn(0, state.queue.lastIndex.coerceAtLeast(0))
                )

                val rowHeight = 64.dp
                val rowHeightPx = with(density) {
                    rowHeight.roundToPx().toFloat()
                }

                val edgeThreshold = with(density) {
                    44.dp.toPx()
                }

                // Older sessions lack entry IDs. Only those need occurrence counting.
                val fallbackKeys = remember(state.queue) {
                    lazy(LazyThreadSafetyMode.NONE) {
                        val occurrences = mutableMapOf<String, Int>()
                        buildMap {
                            for (track in state.queue) {
                                if (track.entryId != null) continue
                                val base = track.song?.uri?.toString() ?: "${track.title}:${track.artist}"
                                val occurrence = occurrences[base] ?: 0
                                occurrences[base] = occurrence + 1
                                put(track.index, "$base#$occurrence")
                            }
                        }
                    }
                }
                fun rowKey(track: QueueTrack) = track.entryId ?: fallbackKeys.value.getValue(track.index)

                // Keep the accepted move visible until the controller publishes its new timeline.
                var preview by remember(state.queue) { mutableStateOf<QueueMove?>(null) }
                val move = preview
                fun trackAt(row: Int) = state.queue[move?.sourceIndex(row) ?: row]

                var draggedIndex by remember(
                    state.queue
                ) {
                    mutableStateOf<Int?>(null)
                }

                var dragTop by remember {
                    mutableFloatStateOf(0f)
                }

                var isSettling by remember(
                    state.queue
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
                    sheetTravelPx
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

                            return Velocity(0f, available.y)
                        }
                    }
                }

                fun updatePreviewOrder() {
                    val dragged = draggedIndex ?: return

                    if (isSettling) return

                    val minimum = 0
                    val maximum = state.queue.lastIndex

                    if (minimum > maximum) return

                    val from = preview?.to ?: dragged
                    val center = dragTop + rowHeightPx / 2
                    val target = listState.layoutInfo.visibleItemsInfo
                        .minByOrNull { kotlin.math.abs(center - it.offset - it.size / 2f) }
                        ?.index?.coerceIn(minimum, maximum) ?: return

                    if (target != from) {
                        val anchor = listState.firstVisibleItemIndex
                        val offset = listState.firstVisibleItemScrollOffset
                        if (anchor in minOf(from, target)..maxOf(from, target)) {
                            // Keep the viewport anchored to its position when its first key moves.
                            listState.requestScrollToItem(anchor, offset)
                        }
                        preview = QueueMove(dragged, target)
                    }
                }

                LaunchedEffect(
                    isSettling,
                    draggedIndex,
                    state.queue
                ) {
                    val from = draggedIndex
                        ?: return@LaunchedEffect

                    if (!isSettling) {
                        return@LaunchedEffect
                    }

                    val target = preview?.to ?: from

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
                        target < 0 || target == from ||
                        !onTrackMoved(from, target)
                    ) {
                        preview = null
                    }

                    draggedIndex = null
                    isSettling = false
                    dropProgress = 0f
                }

                fun edgeSpeed(): Float {
                    if (draggedIndex == null || isSettling) return 0f
                    val layout = listState.layoutInfo
                    val topDistance = dragTop - layout.viewportStartOffset
                    val bottomDistance = layout.viewportEndOffset - dragTop - rowHeightPx
                    return reorderEdgeFraction(
                        topDistance, bottomDistance, edgeThreshold,
                        listState.canScrollBackward, listState.canScrollForward
                    )
                }

                LaunchedEffect(listState, state.queue) {
                    snapshotFlow { edgeSpeed() != 0f }.collect { scrolling ->
                        if (!scrolling) return@collect
                        var previousFrame = withFrameNanos { it }
                        while (edgeSpeed() != 0f) {
                            val frame = withFrameNanos { it }
                            val elapsed = ((frame - previousFrame) / 1_000_000_000f).coerceAtMost(0.04f)
                            previousFrame = frame
                            val consumed = listState.dispatchRawDelta(edgeSpeed() * rowHeightPx * 12f * elapsed)
                            if (consumed != 0f) updatePreviewOrder()
                        }
                    }
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .nestedScroll(queueNestedScroll)
                        .pointerInput(state.queue, interactive) {
                            if (!interactive || state.queue.size < 2) return@pointerInput
                            awaitEachGesture {
                                val down = awaitFirstDown(pass = PointerEventPass.Initial)
                                if (isSettling || preview != null || progress() < QUEUE_LIST_INTERACTIVE ||
                                    down.position.x !in (size.width - 66.dp.toPx())..(size.width - 20.dp.toPx())
                                ) return@awaitEachGesture
                                val layout = listState.layoutInfo
                                val y = down.position.y + layout.viewportStartOffset
                                val item = layout.visibleItemsInfo.firstOrNull {
                                    y >= it.offset && y < it.offset + it.size
                                } ?: return@awaitEachGesture
                                val index = item.index
                                down.consume()
                                var completed = false
                                try {
                                    while (true) {
                                        val event = awaitPointerEvent(PointerEventPass.Initial)
                                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                        if (change.isConsumed) break
                                        change.consume()
                                        if (!change.pressed) {
                                            completed = true
                                            break
                                        }
                                        val delta = change.position.y - down.position.y
                                        if (draggedIndex == null && kotlin.math.abs(delta) < viewConfiguration.touchSlop) continue
                                        draggedIndex = index
                                        val viewport = listState.layoutInfo
                                        val start = viewport.viewportStartOffset.toFloat()
                                        dragTop = (item.offset + delta).coerceIn(
                                            start, (viewport.viewportEndOffset - rowHeightPx).coerceAtLeast(start)
                                        )
                                        updatePreviewOrder()
                                    }
                                } finally {
                                    if (draggedIndex == index) {
                                        if (completed) {
                                            updatePreviewOrder()
                                            isSettling = true
                                        } else {
                                            draggedIndex = null
                                            preview = null
                                        }
                                    }
                                }
                            }
                        },
                    contentPadding = PaddingValues(
                        start = 20.dp,
                        end = 20.dp,
                        top = 4.dp,
                        bottom = 24.dp
                    )
                ) {
                    items(
                        count = state.queue.size,
                        key = { rowKey(trackAt(it)) }
                    ) { row ->
                        val original = trackAt(row)
                        val localSongs = byUri
                        val track = remember(original, localSongs) { original.withLibraryMetadata(localSongs) }

                        val current = state.currentQueueEntryId?.let { it == track.entryId }
                            ?: (track.index == state.currentIndex)
                        val highlight = animateFloatAsState(
                            targetValue = if (current) 1f else 0f,
                            animationSpec = tween(durationMillis = 200),
                            label = "Current queue entry highlight"
                        )

                        val canReorder = state.queue.size > 1

                        val isDragged =
                            draggedIndex == track.index

                        val itemKey =
                            rowKey(track)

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
                                .drawBehind {
                                    if (isDragged) drawRect(colors.surface)
                                    if (highlight.value > 0f) {
                                        drawRect(currentTrackFill, alpha = highlight.value)
                                    }
                                }
                                .rexySongRowClick(
                                    enabled = !current &&
                                            draggedIndex == null
                                ) {
                                    onTrackSelected(track.index)
                                }
                                .semantics {
                                    if (current) {
                                        stateDescription = if (state.isPlaying) {
                                            "Current track, playing"
                                        } else {
                                            "Current track, paused"
                                        }
                                    }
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
                                }
                                if (canReorder) {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .semantics {
                                                contentDescription = "Reorder ${track.title}"
                                                if (draggedIndex == null) {
                                                    customActions = buildList {
                                                        if (track.index > 0) {
                                                            add(CustomAccessibilityAction("Move up") {
                                                                onTrackMoved(track.index, track.index - 1)
                                                            })
                                                        }
                                                        if (track.index < state.queue.lastIndex) {
                                                            add(CustomAccessibilityAction("Move down") {
                                                                onTrackMoved(track.index, track.index + 1)
                                                            })
                                                        }
                                                    }
                                                }
                                            },
                                        contentAlignment =
                                            Alignment.Center
                                    ) {
                                        Icon(
                                            painter = painterResource(R.drawable.rexy_queue_drag_handle),
                                            contentDescription = null,
                                            tint = colors.onSurfaceVariant.copy(alpha = if (colors.isLight) 0.85f else 0.65f),
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }

                            if (
                                !isDragged &&
                                row != state.queue.lastIndex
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

        transition.animateFloat(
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
    } else {
        null
    }

    Canvas(modifier = Modifier.size(20.dp)) {
        val angle = phase?.value
        repeat(3) { index ->
            val fraction = if (angle != null) {
                0.25f + 0.55f * (0.5f + 0.5f * kotlin.math.sin(angle + index * 2.1f))
            } else if (index == 1) 0.62f else 0.35f

            val x = size.width *
                    (0.22f + index * 0.28f)

            drawLine(
                color = tint,
                start = Offset(
                    x,
                    size.height * 0.85f
                ),
                end = Offset(
                    x,
                    size.height * (0.85f - fraction)
                ),
                strokeWidth = 3.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }
}


internal fun reorderEdgeFraction(
    topDistance: Float,
    bottomDistance: Float,
    threshold: Float,
    canScrollBackward: Boolean,
    canScrollForward: Boolean
): Float = when {
    topDistance < bottomDistance && topDistance < threshold && canScrollBackward ->
        -((threshold - topDistance) / threshold).coerceIn(0f, 1f)
    bottomDistance < threshold && canScrollForward ->
        ((threshold - bottomDistance) / threshold).coerceIn(0f, 1f)
    else -> 0f
}
