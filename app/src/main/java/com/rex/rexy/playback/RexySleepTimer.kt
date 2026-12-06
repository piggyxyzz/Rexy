package com.rex.rexy.playback

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class SleepTimerState(
    val available: Boolean = false,
    val deadlineMs: Long? = null,
    val durationMs: Long = 0L,
    val endOfSong: Boolean = false
) {
    val active: Boolean get() = deadlineMs != null || endOfSong
    fun remainingMs(now: Long): Long = (deadlineMs?.minus(now) ?: 0L).coerceAtLeast(0L)
}

/** Main-thread timer owned by the playback service, not by an Activity. */
@androidx.annotation.OptIn(UnstableApi::class)
internal object RexySleepTimer {
    private val handler = Handler(Looper.getMainLooper())
    private val _state = MutableStateFlow(SleepTimerState())
    val state = _state.asStateFlow()
    private var player: ExoPlayer? = null
    private val expiry = Runnable { checkDeadline() }

    private val listener = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (_state.value.endOfSong &&
                reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM &&
                !playWhenReady
            ) {
                cancel()
            } else if (playWhenReady) {
                checkDeadline()
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (_state.value.endOfSong) {
                // A manual skip or a replaced queue cancels the current-song timer.
                // Natural transitions stop playback even if the timeline changes.
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
                ) {
                    finish()
                } else {
                    cancel()
                }
            } else {
                checkDeadline()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (_state.value.endOfSong && playbackState == Player.STATE_ENDED) {
                finish()
            } else {
                checkDeadline()
            }
        }
    }

    fun attach(exoPlayer: ExoPlayer) {
        player?.let { detach(it) }
        player = exoPlayer
        exoPlayer.addListener(listener)
        _state.value = SleepTimerState(available = true)
    }

    fun detach(exoPlayer: ExoPlayer) {
        if (player !== exoPlayer) return
        cancel()
        exoPlayer.removeListener(listener)
        player = null
        _state.value = SleepTimerState()
    }

    fun start(minutes: Int) {
        if (player?.currentMediaItem == null) return
        cancel()
        val duration = minutes.coerceIn(1, 120) * 60_000L
        _state.value = SleepTimerState(
            available = true,
            deadlineMs = SystemClock.elapsedRealtime() + duration,
            durationMs = duration
        )
        checkDeadline()
    }

    fun startAtEndOfSong() {
        val activePlayer = player ?: return
        if (activePlayer.currentMediaItem == null ||
            activePlayer.playbackState == Player.STATE_ENDED
        ) return
        cancel()
        _state.value = SleepTimerState(available = true, endOfSong = true)
        activePlayer.setPauseAtEndOfMediaItems(true)
    }

    fun cancel() {
        handler.removeCallbacks(expiry)
        val wasEndOfSong = _state.value.endOfSong
        _state.value = SleepTimerState(available = player != null)
        if (wasEndOfSong) player?.setPauseAtEndOfMediaItems(false)
    }

    private fun finish() {
        val activePlayer = player
        cancel()
        activePlayer?.pause()
    }

    private fun checkDeadline() {
        handler.removeCallbacks(expiry)
        val timer = _state.value
        if (timer.deadlineMs == null) return
        val remaining = timer.remainingMs(SystemClock.elapsedRealtime())
        if (remaining <= 0L) finish()
        else handler.postDelayed(expiry, remaining)
    }
}
