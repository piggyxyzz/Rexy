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

internal enum class ManualFadePhase { Idle, Out, In, Restore, VolumeOverride, FadedPause }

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

    val ramping: Boolean
        get() = phase == ManualFadePhase.Out || phase == ManualFadePhase.In ||
            phase == ManualFadePhase.Restore || phase == ManualFadePhase.VolumeOverride
}

/** Smoothstep interpolation, with exact endpoints even after a delayed frame. */
internal fun fadeGainAt(from: Float, to: Float, elapsedMs: Long, durationMs: Long): Float {
    val t = (elapsedMs.toFloat() / durationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
    return from + (to - from) * (t * t * (3f - 2f * t))
}

/** Main-thread, service-owned fade. Collapsing the UI or locking the screen does not cancel it. */
@androidx.annotation.OptIn(UnstableApi::class)
internal object RexyManualFade {
    private const val FADE_MS = 2_000L
    private const val RESTORE_MS = 250L
    private const val FRAME_MS = 25L
    private val handler = Handler(Looper.getMainLooper())
    private var player: ExoPlayer? = null
    private var startGain = 1f
    private var durationMs = FADE_MS
    private var elapsedMs = 0L
    private var lastFrameMs = 0L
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
            if (_state.value.phase == ManualFadePhase.Out &&
                (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)) {
                player?.let { finishPause(it) }
            } else {
                reset()
            }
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

    fun toggle() {
        val active = player ?: return
        if (active.currentMediaItem == null) return
        val current = _state.value
        if (current.phase == ManualFadePhase.Out) {
            begin(ManualFadePhase.Restore, current.gain, RESTORE_MS)
            return
        }
        if (active.playWhenReady &&
            (active.playbackState == Player.STATE_READY || active.playbackState == Player.STATE_BUFFERING) &&
            active.playerError == null) {
            begin(ManualFadePhase.Out, current.gain, FADE_MS)
            return
        }

        if (active.playbackState == Player.STATE_ENDED) active.seekTo(0L)
        if (active.playbackState == Player.STATE_IDLE || active.playerError != null) active.prepare()
        begin(ManualFadePhase.In, 0f, FADE_MS)
        active.play()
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
            current.ramping && current.gain < 1f ->
                begin(ManualFadePhase.VolumeOverride, current.gain, RESTORE_MS)
            current.phase != ManualFadePhase.Idle -> reset()
        }
    }

    fun reset() {
        handler.removeCallbacks(tick)
        _state.value = ManualFadeState()
        player?.let { RexyPlaybackGain.setManual(it, 1f) }
    }

    private fun begin(phase: ManualFadePhase, from: Float, duration: Long) {
        val active = player ?: return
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
        handler.removeCallbacks(tick)
        RexyPlaybackGain.setManual(active, 0f)
        _state.value = ManualFadeState(ManualFadePhase.FadedPause)
        // Pause before restoring gain, so ordinary resume is always at the chosen volume.
        active.pause()
        RexyPlaybackGain.setManual(active, 1f)
    }
}
