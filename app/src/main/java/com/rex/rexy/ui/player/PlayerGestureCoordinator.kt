package com.rex.rexy.ui.player

import android.os.SystemClock
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import com.rex.rexy.ui.DragVelocityTracker
import kotlin.math.abs

/** A snapshot of layout and mode, not of per-frame animation state. */
internal data class PlayerGestureConfig(
    val queueActive: Boolean,
    val expanded: Boolean,
    val lyricsOpen: Boolean,
    val songIdentity: String,
    val artworkBounds: Rect,
    val grabberBounds: Rect,
    val expansionTravel: Float,
    val expansionThreshold: Float,
    val trackThreshold: Float,
    val trackLimit: Float,
    val lyricsTravel: Float,
    val lyricsThreshold: Float
)

/** The host owns the visual state and playback; detectors emit gesture events. */
internal data class PlayerGestureCallbacks(
    val expansionInMotion: () -> Boolean,
    val readyForExpandedGesture: () -> Boolean,
    val onExpansionStart: () -> Float,
    val onExpansionChange: (Float) -> Unit,
    val onExpansionEnd: (Boolean, Boolean, Float) -> Unit,
    val onTrackStart: (Boolean, Float) -> Float,
    val onTrackChange: (Boolean, Float, Float) -> Unit,
    val onTrackEnd: (Boolean, PlayerTrackDirection?, Float) -> Unit,
    val onLyricsStart: (Float) -> Unit,
    val onLyricsChange: (Float) -> Unit,
    val onLyricsEnd: (Boolean, Float) -> Unit
)

@Composable
internal fun Modifier.playerGestures(
    config: PlayerGestureConfig,
    callbacks: PlayerGestureCallbacks
): Modifier {
    // Changing callbacks or skip availability need not restart touch recognition.
    val latest = rememberUpdatedState(callbacks)
    if (config.queueActive) return this

    val verticalOrExpanded = pointerInput(config) {
        if (config.expanded) {
            detectExpandedPlayerGestures(config) { latest.value }
        } else {
            detectMiniExpansion(config) { latest.value }
        }
    }

    // Preserve the mini-player's existing axis-specific detector order. The
    // expanded player instead uses a single direction-locked recognizer.
    return if (config.expanded) verticalOrExpanded else {
        verticalOrExpanded.pointerInput(config) {
            detectMiniTrackSwipe(config) { latest.value }
        }
    }
}

private suspend fun PointerInputScope.detectMiniExpansion(
    config: PlayerGestureConfig,
    callbacks: () -> PlayerGestureCallbacks
) {
    var active = false
    var progress = 0f
    var startProgress = 0f
    var tracker = DragVelocityTracker()

    fun finish(completed: Boolean) {
        if (!active) return
        active = false
        finishExpansion(config, callbacks(), startProgress, progress, tracker, completed)
    }

    try {
        detectVerticalDragGestures(
            onDragStart = {
                tracker = DragVelocityTracker()
                progress = callbacks().onExpansionStart()
                startProgress = progress
                active = true
            },
            onVerticalDrag = { change, amount ->
                tracker.addDelta(change.uptimeMillis, change.previousUptimeMillis, change.positionChange().y)
                change.consume()
                progress = PlayerGesturePolicy.expansionDelta(progress, amount, config.expansionTravel)
                callbacks().onExpansionChange(progress)
            },
            onDragEnd = { finish(true) },
            onDragCancel = { finish(false) }
        )
    } finally {
        finish(false)
    }
}

private suspend fun PointerInputScope.detectMiniTrackSwipe(
    config: PlayerGestureConfig,
    callbacks: () -> PlayerGestureCallbacks
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        var firstDelta = 0f
        val dragStart = awaitHorizontalTouchSlopOrCancellation(down.id) { change, overSlop ->
            firstDelta = overSlop
            change.consume()
        } ?: return@awaitEachGesture

        val tracker = DragVelocityTracker()
        tracker.addDelta(dragStart.uptimeMillis, down.uptimeMillis, dragStart.position.x - down.position.x)
        var distance = 0f
        var visualOffset = callbacks().onTrackStart(false, dragStart.position.x)
        var completed = false
        fun applyDelta(amount: Float, x: Float) {
            distance = PlayerGesturePolicy.trackDelta(distance, amount, config.trackLimit)
            visualOffset = PlayerGesturePolicy.trackDelta(visualOffset, amount, config.trackLimit)
            callbacks().onTrackChange(false, visualOffset, x)
        }
        try {
            applyDelta(firstDelta, dragStart.position.x)
            completed = horizontalDrag(dragStart.id) { change ->
                val delta = change.positionChange().x
                tracker.addDelta(change.uptimeMillis, change.previousUptimeMillis, delta)
                applyDelta(delta, change.position.x)
                change.consume()
            }
        } finally {
            val velocity = if (completed) tracker.velocity(currentEvent.changes.first().uptimeMillis) else 0f
            callbacks().onTrackEnd(false,
                PlayerGesturePolicy.trackTarget(distance, config.trackThreshold, completed, velocity), velocity)
        }
    }
}

private suspend fun PointerInputScope.detectExpandedPlayerGestures(
    config: PlayerGestureConfig,
    callbacks: () -> PlayerGestureCallbacks
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val regrabbing = callbacks().expansionInMotion()
        if (!regrabbing && !callbacks().readyForExpandedGesture()) return@awaitEachGesture

        val onArtwork = !config.lyricsOpen && config.artworkBounds.containsInclusive(down.position)
        val onGrabber = config.grabberBounds.containsInclusive(down.position)
        // Lyrics list owns its scrolling; only the grabber can minimize here.
        if (config.lyricsOpen && !onGrabber) return@awaitEachGesture

        var firstDelta = Offset.Zero
        var selectedMode: PlayerGestureMode? = null
        val dragStart = awaitTouchSlopOrCancellation(down.id) { change, overSlop ->
            val mode = if (regrabbing) {
                PlayerGestureMode.PlayerExpansion.takeIf { abs(overSlop.y) >= abs(overSlop.x) }
            } else {
                PlayerGesturePolicy.classify(
                    config.lyricsOpen, onArtwork, onGrabber, overSlop.x, overSlop.y
                )
            }
            // Claim only a supported gesture. Child scrolling remains available otherwise.
            if (mode != null) {
                selectedMode = mode
                firstDelta = overSlop
                change.consume()
            }
        } ?: return@awaitEachGesture
        val mode = selectedMode ?: return@awaitEachGesture

        var totalY = 0f
        var trackDrag = 0f
        var trackVisualOffset = 0f
        var expansionProgress = 0f
        var expansionStart = 0f
        val expansionTracker = DragVelocityTracker()
        val trackTracker = if (mode == PlayerGestureMode.TrackSwipe) DragVelocityTracker() else null
        var completed = false
        val initialLyrics = if (config.lyricsOpen) 1f else 0f
        val tracker = if (mode == PlayerGestureMode.LyricsTransition) {
            VelocityTracker().apply {
                addPosition(down.uptimeMillis, down.position)
                addPosition(dragStart.uptimeMillis, dragStart.position)
            }
        } else null
        var lastSample = dragStart.uptimeMillis

        when (mode) {
            PlayerGestureMode.TrackSwipe -> {
                trackVisualOffset = callbacks().onTrackStart(true, down.position.x)
                trackTracker?.addDelta(
                    dragStart.uptimeMillis, down.uptimeMillis, dragStart.position.x - down.position.x
                )
            }
            PlayerGestureMode.LyricsTransition -> callbacks().onLyricsStart(initialLyrics)
            PlayerGestureMode.PlayerExpansion -> {
                expansionProgress = callbacks().onExpansionStart()
                expansionStart = expansionProgress
                expansionTracker.addDelta(
                    dragStart.uptimeMillis, down.uptimeMillis,
                    dragStart.position.y - down.position.y
                )
            }
        }

        fun applyDelta(delta: Offset, fingerX: Float) {
            totalY += delta.y
            when (mode) {
                PlayerGestureMode.TrackSwipe -> {
                    trackDrag = PlayerGesturePolicy.trackDelta(trackDrag, delta.x, config.trackLimit)
                    trackVisualOffset = PlayerGesturePolicy.trackDelta(trackVisualOffset, delta.x, config.trackLimit)
                    callbacks().onTrackChange(true, trackVisualOffset, fingerX)
                }
                PlayerGestureMode.LyricsTransition -> callbacks().onLyricsChange(
                    PlayerGesturePolicy.lyricsProgress(initialLyrics, totalY, config.lyricsTravel)
                )
                PlayerGestureMode.PlayerExpansion -> {
                    expansionProgress = PlayerGesturePolicy.expansionDelta(
                        expansionProgress, delta.y, config.expansionTravel
                    )
                    callbacks().onExpansionChange(expansionProgress)
                }
            }
        }

        try {
            applyDelta(firstDelta, dragStart.position.x)
            completed = drag(dragStart.id) { change ->
                tracker?.addPosition(change.uptimeMillis, change.position)
                lastSample = change.uptimeMillis
                val delta = change.positionChange()
                trackTracker?.addDelta(change.uptimeMillis, change.previousUptimeMillis, delta.x)
                if (mode == PlayerGestureMode.PlayerExpansion) {
                    expansionTracker.addDelta(change.uptimeMillis, change.previousUptimeMillis, delta.y)
                }
                change.consume()
                applyDelta(delta, change.position.x)
            }
        } finally {
            when (mode) {
                PlayerGestureMode.TrackSwipe -> {
                    val velocity = if (completed) {
                        trackTracker?.velocity(currentEvent.changes.first().uptimeMillis) ?: 0f
                    } else 0f
                    callbacks().onTrackEnd(true,
                        PlayerGesturePolicy.trackTarget(trackDrag, config.trackThreshold, completed, velocity), velocity)
                }
                PlayerGestureMode.LyricsTransition -> {
                    val open = PlayerGesturePolicy.lyricsTarget(totalY, config.lyricsThreshold, completed)
                    val recent = SystemClock.uptimeMillis() - lastSample <= 100L
                    val velocity = if (completed && recent) {
                        -(tracker?.calculateVelocity()?.y ?: 0f) / config.lyricsTravel
                    } else 0f
                    callbacks().onLyricsEnd(open, PlayerGesturePolicy.lyricsVelocity(velocity, open))
                }
                PlayerGestureMode.PlayerExpansion -> finishExpansion(
                    config, callbacks(), expansionStart, expansionProgress, expansionTracker, completed
                )
            }
        }
    }
}

private fun finishExpansion(
    config: PlayerGestureConfig,
    callbacks: PlayerGestureCallbacks,
    startProgress: Float,
    progress: Float,
    tracker: DragVelocityTracker,
    completed: Boolean
) {
    val velocity = if (completed) {
        PlayerGesturePolicy.expansionVelocity(tracker.velocity(), config.expansionTravel)
    } else 0f
    val target = PlayerGesturePolicy.expansionTarget(
        startProgress, progress, config.expansionThreshold / config.expansionTravel, velocity
    )
    callbacks.onExpansionEnd(target, completed, velocity)
}

// Preserve the original inclusive hit-test boundaries.
private fun Rect.containsInclusive(point: Offset): Boolean =
    point.x >= left && point.x <= right && point.y >= top && point.y <= bottom
