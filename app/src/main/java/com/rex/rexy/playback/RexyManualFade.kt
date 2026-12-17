package com.rex.rexy.playback

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.roundToLong

internal enum class ManualFadePhase { Idle, Out, In, PartialOut, PartialIn, Restore, VolumeOverride, FadedPause }

internal data class ManualFadeState(
    val phase: ManualFadePhase = ManualFadePhase.Idle,
    val gain: Float = 1f
) {
    // Show silence after a fade-pause, but keep the real listening level intact.
    val displayGain: Float
        get() = when (phase) {
            ManualFadePhase.FadedPause -> 0f
            ManualFadePhase.VolumeOverride -> 1f
            else -> gain
        }

    val partial: Boolean
        get() = phase == ManualFadePhase.PartialOut || phase == ManualFadePhase.PartialIn

    val ramping: Boolean
        get() = phase == ManualFadePhase.Out || phase == ManualFadePhase.In ||
            phase == ManualFadePhase.Restore || phase == ManualFadePhase.VolumeOverride
}

/** Smoothstep interpolation, with exact endpoints even after a delayed frame. */
internal fun fadeGainAt(from: Float, to: Float, elapsedMs: Long, durationMs: Long): Float {
    val t = (elapsedMs.toFloat() / durationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
    return from + (to - from) * (t * t * (3f - 2f * t))
}

internal fun ManualFadePhase.nextHoldFadesIn(playing: Boolean): Boolean =
    !playing || this == ManualFadePhase.Out || this == ManualFadePhase.PartialOut

private const val FULL_FADE_MS = 2_000L
private const val FRAME_MS = 25L

internal fun holdFadeDuration(from: Float, to: Float): Long =
    (FULL_FADE_MS * abs(to - from)).roundToLong().coerceAtLeast(FRAME_MS)

/** Service-owned gain, driven by a held gesture even as the player changes surfaces. */
@androidx.annotation.OptIn(UnstableApi::class)
internal object RexyManualFade {
    private const val RESTORE_MS = 250L
    private val handler = Handler(Looper.getMainLooper())
    private var player: ExoPlayer? = null
    private var startGain = 1f
    private var durationMs = FULL_FADE_MS
    private var elapsedMs = 0L
    private var lastFrameMs = 0L
    private var nextHoldId = 0L
    private var activeHoldId: Long? = null
    private val _state = MutableStateFlow(ManualFadeState())
    val state = _state.asStateFlow()
    private val tick = Runnable { advance() }

    private val listener = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            val phase = _state.value.phase
            if (!playWhenReady && phase != ManualFadePhase.FadedPause) {
                reset()
            } else if (playWhenReady && phase == ManualFadePhase.FadedPause) {
                reset()
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            // A fade-in begins with audible playback, not while the file is buffering.
            if (_state.value.phase == ManualFadePhase.In) {
                lastFrameMs = SystemClock.elapsedRealtime()
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            // A natural track boundary must not suddenly raise the listening level.
            if (mediaItem != null && (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)) return
            reset()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_IDLE || playbackState == Player.STATE_ENDED) reset()
        }

        override fun onPlayerError(error: PlaybackException) = reset()
    }

    fun attach(player: ExoPlayer) {
        this.player?.let { detach(it) }
        this.player = player
        player.addListener(listener)
        reset()
    }

    fun detach(player: ExoPlayer) {
        if (this.player !== player) return
        player.removeListener(listener)
        reset()
        this.player = null
    }

    /** Physical holds remember their own identity so a late release cannot stop a newer fade. */
    fun startHold(): Long? {
        if (!startFade()) return null
        val id = ++nextHoldId
        activeHoldId = id
        return id
    }

    fun releaseHold(id: Long) {
        if (activeHoldId != id) return
        activeHoldId = null
        handler.removeCallbacks(tick)
        val current = _state.value
        val active = player ?: return
        when {
            current.gain <= 0f -> finishPause(active)
            current.gain >= 1f -> reset()
            current.phase == ManualFadePhase.Out ->
                _state.value = current.copy(phase = ManualFadePhase.PartialOut)
            current.phase == ManualFadePhase.In ->
                _state.value = current.copy(phase = ManualFadePhase.PartialIn)
        }
    }

    /** Discrete long-click accessibility action, where there is no physical release event. */
    fun toggle() {
        startFade()
    }

    private fun startFade(): Boolean {
        val active = player ?: return false
        if (active.currentMediaItem == null) return false
        val current = _state.value
        val playing = active.playWhenReady &&
            (active.playbackState == Player.STATE_READY || active.playbackState == Player.STATE_BUFFERING) &&
            active.playerError == null
        if (playing) {
            val fadesIn = current.phase.nextHoldFadesIn(playing = true)
            val target = if (fadesIn) 1f else 0f
            begin(
                if (fadesIn) ManualFadePhase.In else ManualFadePhase.Out,
                current.gain,
                holdFadeDuration(current.gain, target)
            )
        } else {
            if (active.playbackState == Player.STATE_ENDED) active.seekTo(0L)
            if (active.playbackState == Player.STATE_IDLE || active.playerError != null) active.prepare()
            begin(ManualFadePhase.In, 0f, FULL_FADE_MS)
            active.play()
        }
        return true
    }

    /** A tap during a fade removes the fade and leaves the song playing. */
    fun interceptToggle(): Boolean {
        val current = _state.value
        if (current.phase == ManualFadePhase.Out || current.phase == ManualFadePhase.In) {
            if (player?.playWhenReady == true) {
                begin(ManualFadePhase.Restore, current.gain, RESTORE_MS)
                return true
            }
        }
        // Another tap during recovery uses ordinary transport; its pause event resets gain.
        // The faded-pause state already has normal audio gain and only needs its display reset.
        if (current.phase == ManualFadePhase.FadedPause || player?.playWhenReady != true) reset()
        return false
    }

    /** Explicit slider input takes over the display and restores temporary gain safely. */
    fun onVolumeAdjustment() {
        val current = _state.value
        when {
            current.phase == ManualFadePhase.VolumeOverride -> Unit
            (current.ramping || current.partial) && current.gain < 1f ->
                begin(ManualFadePhase.VolumeOverride, current.gain, RESTORE_MS)
            current.phase != ManualFadePhase.Idle -> reset()
        }
    }

    fun reset() {
        activeHoldId = null
        handler.removeCallbacks(tick)
        _state.value = ManualFadeState()
        player?.let { RexyPlaybackGain.setManual(it, 1f) }
    }

    private fun begin(phase: ManualFadePhase, from: Float, duration: Long) {
        val active = player ?: return
        activeHoldId = null
        handler.removeCallbacks(tick)
        startGain = from
        durationMs = duration
        elapsedMs = 0L
        lastFrameMs = SystemClock.elapsedRealtime()
        _state.value = ManualFadeState(phase, from)
        RexyPlaybackGain.setManual(active, from)
        handler.postDelayed(tick, FRAME_MS)
    }

    private fun advance() {
        val active = player ?: return
        val phase = _state.value.phase
        if (!_state.value.ramping) return
        if (!active.playWhenReady || active.currentMediaItem == null || active.playerError != null) {
            reset()
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (phase != ManualFadePhase.In || active.isPlaying) {
            elapsedMs += (now - lastFrameMs).coerceAtLeast(0L)
        }
        lastFrameMs = now
        val target = if (phase == ManualFadePhase.Out) 0f else 1f
        val gain = fadeGainAt(startGain, target, elapsedMs, durationMs)
        _state.value = ManualFadeState(phase, gain)
        RexyPlaybackGain.setManual(active, gain)
        if (elapsedMs >= durationMs) {
            if (phase == ManualFadePhase.Out) finishPause(active) else reset()
        } else {
            handler.postDelayed(tick, FRAME_MS)
        }
    }

    private fun finishPause(active: ExoPlayer) {
        activeHoldId = null
        handler.removeCallbacks(tick)
        RexyPlaybackGain.setManual(active, 0f)
        _state.value = ManualFadeState(ManualFadePhase.FadedPause)
        // Pause before restoring gain, so ordinary resume is always at the chosen volume.
        active.pause()
        RexyPlaybackGain.setManual(active, 1f)
    }
}
