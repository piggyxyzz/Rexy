package com.rex.rexy.ui.player

import android.os.SystemClock
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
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
    val onTrackStart: (Boolean, Float) -> Unit,
    val onTrackChange: (Boolean, Float, Float) -> Unit,
    val onTrackEnd: (Boolean, PlayerTrackDirection?) -> Unit,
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
    var tracker = ExpansionVelocityTracker()

    fun finish(completed: Boolean) {
        if (!active) return
        active = false
        finishExpansion(config, callbacks(), startProgress, progress, tracker, completed)
    }

    try {
        detectVerticalDragGestures(
            onDragStart = {
                tracker = ExpansionVelocityTracker()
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
    var active = false
    var distance = 0f

    fun finish(completed: Boolean) {
        if (!active) return
        active = false
        callbacks().onTrackEnd(false,
            PlayerGesturePolicy.trackTarget(distance, config.trackThreshold, completed))
    }

    try {
        detectHorizontalDragGestures(
            onDragStart = { position ->
                distance = 0f
                callbacks().onTrackStart(false, position.x)
                active = true
            },
            onHorizontalDrag = { change, amount ->
                change.consume()
                distance = PlayerGesturePolicy.trackDelta(distance, amount, config.trackLimit)
                callbacks().onTrackChange(false, distance, change.position.x)
            },
            onDragEnd = { finish(true) },
            onDragCancel = { finish(false) }
        )
    } finally {
        finish(false)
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
        var expansionProgress = 0f
        var expansionStart = 0f
        val expansionTracker = ExpansionVelocityTracker()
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
            PlayerGestureMode.TrackSwipe -> callbacks().onTrackStart(true, down.position.x)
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
                    callbacks().onTrackChange(true, trackDrag, fingerX)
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
                if (mode == PlayerGestureMode.PlayerExpansion) {
                    expansionTracker.addDelta(change.uptimeMillis, change.previousUptimeMillis, delta.y)
                }
                change.consume()
                applyDelta(delta, change.position.x)
            }
        } finally {
            when (mode) {
                PlayerGestureMode.TrackSwipe -> callbacks().onTrackEnd(true,
                    PlayerGesturePolicy.trackTarget(trackDrag, config.trackThreshold, completed))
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
    tracker: ExpansionVelocityTracker,
    completed: Boolean
) {
    val velocity = if (completed) tracker.velocity(config.expansionTravel) else 0f
    val target = PlayerGesturePolicy.expansionTarget(
        startProgress, progress, config.expansionThreshold / config.expansionTravel, velocity
    )
    callbacks.onExpansionEnd(target, completed, velocity)
}

// Integrating deltas keeps the velocity independent of the moving surface's origin.
private class ExpansionVelocityTracker {
    private val tracker = VelocityTracker()
    private var distance = 0f
    private var lastSample: Long? = null

    fun addDelta(time: Long, previousTime: Long, deltaY: Float) {
        if (lastSample == null) tracker.addPosition(previousTime, Offset.Zero)
        distance += deltaY
        tracker.addPosition(time, Offset(0f, distance))
        lastSample = time
    }

    fun velocity(travel: Float): Float {
        val time = lastSample ?: return 0f
        if (SystemClock.uptimeMillis() - time > 100L) return 0f
        return PlayerGesturePolicy.expansionVelocity(tracker.calculateVelocity().y, travel)
    }
}

// Preserve the original inclusive hit-test boundaries.
private fun Rect.containsInclusive(point: Offset): Boolean =
    point.x >= left && point.x <= right && point.y >= top && point.y <= bottom
