package com.rex.rexy.ui.player

import kotlin.math.abs

internal enum class PlayerGestureMode {
    TrackSwipe, LyricsTransition, PlayerExpansion
}

internal enum class PlayerTrackDirection { Next, Previous }

internal enum class PlayerBackAction { CloseQueue, CloseLyrics, Collapse, Wait }

/** Pure gesture decisions, independent of Compose, playback and animation. */
internal object PlayerGesturePolicy {
    fun expandedControlsEnabled(
        expanded: Boolean, progress: Float, dragging: Boolean, overlayActive: Boolean
    ): Boolean = expanded && progress >= 0.98f && !dragging && !overlayActive

    fun backAction(
        expanded: Boolean,
        dragging: Boolean,
        expansion: Float,
        queueOpen: Boolean,
        queueProgress: Float,
        lyricsOpen: Boolean,
        lyricsDragging: Boolean,
        lyricsProgress: Float
    ): PlayerBackAction? = when {
        !expanded && !dragging && expansion == 0f -> null
        dragging -> PlayerBackAction.Collapse
        !expanded -> PlayerBackAction.Wait
        queueOpen -> PlayerBackAction.CloseQueue
        queueProgress > 0f -> PlayerBackAction.Wait
        lyricsOpen || lyricsDragging -> PlayerBackAction.CloseLyrics
        lyricsProgress > 0f -> PlayerBackAction.Wait
        else -> PlayerBackAction.Collapse
    }

    fun classify(
        lyricsOpen: Boolean,
        onArtwork: Boolean,
        onGrabber: Boolean,
        dx: Float,
        dy: Float,
        lyricsSettling: Boolean = false
    ): PlayerGestureMode? {
        val horizontal = abs(dx) > abs(dy)
        return when {
            lyricsSettling && onArtwork && !horizontal -> PlayerGestureMode.LyricsTransition
            lyricsOpen -> if (onGrabber && !horizontal && dy > 0f) {
                PlayerGestureMode.PlayerExpansion
            } else null
            onArtwork && horizontal -> PlayerGestureMode.TrackSwipe
            onArtwork && dy < 0f -> PlayerGestureMode.LyricsTransition
            !horizontal -> PlayerGestureMode.PlayerExpansion
            else -> null
        }
    }

    fun expansionDelta(progress: Float, deltaY: Float, travel: Float): Float =
        (progress - deltaY / travel).coerceIn(0f, 1f)

    fun expansionVelocity(velocityY: Float, travel: Float): Float =
        (-velocityY / travel).coerceIn(-4f, 4f)

    fun expansionTarget(
        startProgress: Float,
        progress: Float,
        threshold: Float,
        velocity: Float
    ): Boolean {
        // Project only a short distance so a flick can finish a deliberate move.
        val projected = (progress + velocity * 0.12f).coerceIn(0f, 1f)
        val displacement = projected - startProgress
        return when {
            projected == 0f -> false
            projected == 1f -> true
            displacement >= threshold -> true
            displacement <= -threshold -> false
            else -> projected >= 0.5f
        }
    }

    fun trackDelta(drag: Float, deltaX: Float, limit: Float): Float =
        (drag + deltaX).coerceIn(-limit, limit)

    fun trackTarget(
        drag: Float, threshold: Float, completed: Boolean, velocity: Float
    ): PlayerTrackDirection? {
        if (!completed || abs(drag) < threshold * 0.25f) return null
        val maxProjection = threshold * 0.75f
        val projected = drag + (velocity * 0.12f).coerceIn(-maxProjection, maxProjection)
        return when {
            drag < 0f && projected <= -threshold -> PlayerTrackDirection.Next
            drag > 0f && projected >= threshold -> PlayerTrackDirection.Previous
            else -> null
        }
    }

    fun lyricsProgress(initial: Float, totalY: Float, travel: Float): Float =
        (initial - totalY / travel).coerceIn(0f, 1f)

    fun lyricsTarget(
        start: Float,
        progress: Float,
        totalY: Float,
        threshold: Float,
        completed: Boolean,
        wasOpen: Boolean
    ): Boolean = when {
        !completed -> wasOpen
        totalY <= -threshold -> true
        totalY >= threshold -> false
        start > 0f && totalY < 0f && progress >= 0.5f -> true
        start < 1f && totalY > 0f && progress <= 0.5f -> false
        else -> wasOpen
    }

    fun lyricsVelocity(velocity: Float, opening: Boolean): Float =
        if (opening) {
            velocity.coerceIn(0f, 1.8f)
        } else {
            velocity.coerceIn(-1.8f, 0f)
        }
}
