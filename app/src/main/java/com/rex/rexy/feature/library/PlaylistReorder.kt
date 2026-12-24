package com.rex.rexy.feature.library

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.rex.rexy.data.local.PlaylistTrack
import com.rex.rexy.ui.player.reorderEdgeFraction
import com.rex.rexy.ui.navigation.LocalRexyBottomClearance

internal class PlaylistReorder(private val list: LazyListState) {
    var draggedKey by mutableStateOf<String?>(null)
        private set
    var preview by mutableStateOf<List<PlaylistTrack>?>(null)
        private set
    private var top by mutableFloatStateOf(0f)
    private var height = 0
    private var originalIndex = 0

    private fun rowAt(pointerY: Float) = list.layoutInfo.let { layout ->
        val y = pointerY - layout.beforeContentPadding
        layout.visibleItemsInfo.firstOrNull { y >= it.offset && y < it.offset + it.size }
    }

    fun canStart(pointerY: Float) = rowAt(pointerY)?.key is String

    fun start(pointerY: Float, tracks: List<PlaylistTrack>): Boolean {
        val row = rowAt(pointerY) ?: return false
        val index = tracks.indexOfFirst { it.songKey == row.key }
        if (index < 0) return false
        originalIndex = index
        top = row.offset.toFloat()
        height = row.size
        preview = tracks
        draggedKey = tracks[index].songKey
        return true
    }

    fun offsetFor(key: String): Float {
        val row = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
        return if (row == null) 0f else top - row.offset
    }

    fun dragBy(amount: Float) {
        if (draggedKey == null) return
        val layout = list.layoutInfo
        top = (top + amount).coerceIn(
            layout.viewportStartOffset.toFloat(),
            (layout.viewportEndOffset - height).coerceAtLeast(layout.viewportStartOffset).toFloat()
        )
        updatePreview()
    }

    fun updatePreview() {
        val key = draggedKey ?: return
        val order = preview ?: return
        val rows = list.layoutInfo.visibleItemsInfo
        val from = order.indexOfFirst { it.songKey == key }
        val center = top + height / 2f
        val target = rows.filter { it.key is String }
            .minByOrNull { kotlin.math.abs(center - it.offset - it.size / 2f) }
        val to = order.indexOfFirst { it.songKey == target?.key }
        if (to >= 0 && from != to) {
            val anchor = list.firstVisibleItemIndex
            // The playlist header occupies the first lazy item.
            if (anchor - 1 in minOf(from, to)..maxOf(from, to)) {
                list.requestScrollToItem(anchor, list.firstVisibleItemScrollOffset)
            }
            preview = order.toMutableList().apply { add(to, removeAt(from)) }
        }
    }

    fun edgeSpeed(threshold: Float, bottomClearance: Float): Float {
        if (draggedKey == null) return 0f
        val layout = list.layoutInfo
        return reorderEdgeFraction(
            top - layout.viewportStartOffset,
            layout.viewportEndOffset - bottomClearance - top - height,
            threshold, list.canScrollBackward, list.canScrollForward
        ) * height * 12f
    }

    fun finish(onMove: (String, Int, List<PlaylistTrack>) -> Unit) {
        val key = draggedKey ?: return
        val order = preview ?: return
        val offset = order.indexOfFirst { it.songKey == key } - originalIndex
        if (offset != 0) onMove(key, offset, order)
        cancel()
    }

    fun cancel() {
        draggedKey = null
        preview = null
    }
}

@Composable
internal fun Modifier.playlistReorderInput(
    reorder: PlaylistReorder,
    list: LazyListState,
    tracks: List<PlaylistTrack>,
    enabled: Boolean,
    onMove: (String, Int, List<PlaylistTrack>) -> Unit
): Modifier {
    val haptic = LocalHapticFeedback.current
    val move by rememberUpdatedState(onMove)
    val bottomClearance = LocalRexyBottomClearance.current.value
    val density = LocalDensity.current
    val threshold = with(density) { 64.dp.toPx() }
    val bottom = with(density) { bottomClearance.toPx() }
    LaunchedEffect(reorder, enabled, threshold, bottom) {
        if (enabled) snapshotFlow { reorder.edgeSpeed(threshold, bottom) != 0f }.collect { scrolling ->
            if (!scrolling) return@collect
            var previous = withFrameNanos { it }
            while (reorder.edgeSpeed(threshold, bottom) != 0f) {
                val now = withFrameNanos { it }
                val elapsed = ((now - previous) / 1_000_000_000f).coerceAtMost(0.04f)
                previous = now
                if (list.dispatchRawDelta(reorder.edgeSpeed(threshold, bottom) * elapsed) != 0f) {
                    reorder.updatePreview()
                }
            }
        }
    }
    return if (!enabled || tracks.size < 2) this else pointerInput(reorder, tracks) {
        try {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (!reorder.canStart(down.position.y)) return@awaitEachGesture
                val held = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val finger = event.changes.firstOrNull { it.id == down.id }
                        if (finger == null || !finger.pressed || event.changes.count { it.pressed } != 1 ||
                            (finger.position - down.position).getDistance() > viewConfiguration.touchSlop
                        ) break
                    }
                    false
                } ?: true
                if (!held || !reorder.start(down.position.y, tracks)) return@awaitEachGesture
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val finger = event.changes.firstOrNull { it.id == down.id }
                    if (finger == null || finger.isConsumed || event.changes.count { it.pressed } > 1) {
                        reorder.cancel()
                        break
                    }
                    finger.consume()
                    if (!finger.pressed) {
                        reorder.finish(move)
                        break
                    }
                    reorder.dragBy(finger.position.y - finger.previousPosition.y)
                }
            }
        } finally {
            reorder.cancel()
        }
    }
}
