package com.rex.rexy.ui.player

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.rex.rexy.data.local.LocalSong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal class TrackLayer(song: LocalSong, position: Float = 0f, opacity: Float = 1f) {
    var song by mutableStateOf(song)
    var position by mutableFloatStateOf(position)
    var opacity by mutableFloatStateOf(opacity)
    var velocity = 0f
    var positionJob: Job? = null
    var opacityJob: Job? = null
}

internal class PlayerTrackMotion(song: LocalSong, private val scope: CoroutineScope) {
    private var current = TrackLayer(song)
    var layers by mutableStateOf(listOf(current))
        private set
    val artworkOffset get() = current.position
    private var gestureFull: Boolean? = null
    private var compactPullActive by mutableStateOf(false)
    val compactPull get() = if (compactPullActive) current.position / COMPACT_DRAG_FACTOR else 0f
    private var cue: TrackCue? = null

    fun grab(full: Boolean): Float {
        current.positionJob?.cancel()
        current.velocity = 0f
        cue = null
        gestureFull = full
        compactPullActive = !full
        return current.position / dragFactor(full)
    }

    fun drag(full: Boolean, distance: Float) {
        if (gestureFull == full) current.position = distance * dragFactor(full)
    }

    fun release(full: Boolean, velocity: Float, limit: Float): Boolean {
        if (gestureFull != full) return false
        gestureFull = null
        current.velocity = velocity.coerceIn(-limit * 8f, limit * 8f) * dragFactor(full)
        return true
    }

    fun expectTrack(index: Int, direction: Int) {
        cue = TrackCue(index, direction)
    }

    fun returnToCenter() {
        cue = null
        move(current, 0f)
    }

    fun show(song: LocalSong, index: Int, travel: Float) {
        val requested = cue?.takeIf { it.index == index }
        if (song.uri == current.song.uri) {
            current.song = song
            if (requested != null) returnToCenter()
            return
        }
        cue = null
        gestureFull = null
        compactPullActive = false
        val direction = requested?.direction ?: 1
        val outgoing = current
        val incoming = layers.firstOrNull { it.song.uri == song.uri } ?: TrackLayer(song, direction * travel, 0f)
        incoming.song = song
        current = incoming

        // Preserve still-visible layers on reversal, with bounded artwork retention on repeated skips.
        val retained = (layers.filter { it !== incoming }.takeLast(2) + incoming)
        layers.filterNot { it in retained }.forEach {
            it.positionJob?.cancel()
            it.opacityJob?.cancel()
        }
        layers = retained

        val outgoingDistance = maxOf(travel, -direction * outgoing.position)
        move(outgoing, -direction * outgoingDistance)
        fade(outgoing, 0f)
        move(incoming, 0f)
        fade(incoming, 1f)
    }

    private fun move(layer: TrackLayer, target: Float) {
        layer.positionJob?.cancel()
        layer.positionJob = scope.launch {
            if (layer.position != target || layer.velocity != 0f) {
                animate(layer.position, target, animationSpec = trackSpring, initialVelocity = layer.velocity) { value, velocity ->
                    layer.position = value
                    layer.velocity = velocity
                }
            }
            layer.position = target
            layer.velocity = 0f
        }
    }

    private fun fade(layer: TrackLayer, target: Float) {
        layer.opacityJob?.cancel()
        layer.opacityJob = scope.launch {
            if (layer.opacity != target) {
                animate(layer.opacity, target, animationSpec = tween(if (target == 0f) 190 else 240)) { value, _ ->
                    layer.opacity = value
                }
            }
            if (target == 0f && layer !== current) {
                layer.positionJob?.cancel()
                layers = layers.filterNot { it === layer }
            }
        }
    }

    private fun dragFactor(full: Boolean): Float = if (full) 0.55f else COMPACT_DRAG_FACTOR

    private data class TrackCue(val index: Int, val direction: Int)

    private companion object {
        const val COMPACT_DRAG_FACTOR = 0.10f
        val trackSpring = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)
    }
}
