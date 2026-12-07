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
    val active: Boolean
        get() = deadlineMs != null || endOfSong

    fun remainingMs(now: Long): Long =
        (deadlineMs?.minus(now) ?: 0L).coerceAtLeast(0L)
}

/** Main-thread timer owned by the playback service, not by an Activity. */
@androidx.annotation.OptIn(UnstableApi::class)
internal object RexySleepTimer {

    private const val FADE_DURATION_MS = 8_000L
    private const val FADE_INTERVAL_MS = 100L
    private const val END_CHECK_INTERVAL_MS = 1_000L

    private val handler = Handler(Looper.getMainLooper())

    private val _state = MutableStateFlow(SleepTimerState())
    val state = _state.asStateFlow()

    private var player: ExoPlayer? = null

    private val expiry = Runnable { checkTimer() }

    private val listener = object : Player.Listener {

        override fun onPlayWhenReadyChanged(
            playWhenReady: Boolean,
            reason: Int
        ) {
            if (
                _state.value.endOfSong &&
                reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM &&
                !playWhenReady
            ) {
                // Playback has already paused at the song boundary.
                cancel()
            } else {
                checkTimer()
            }
        }

        override fun onMediaItemTransition(
            mediaItem: MediaItem?,
            reason: Int
        ) {
            if (_state.value.endOfSong) {
                if (
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
                ) {
                    finish()
                } else {
                    // Manual skips cancel the current-song timer.
                    cancel()
                }
            } else {
                checkTimer()
            }
        }

        override fun onPlaybackStateChanged(
            playbackState: Int
        ) {
            if (
                _state.value.endOfSong &&
                playbackState == Player.STATE_ENDED
            ) {
                finish()
            } else {
                checkTimer()
            }
        }

        override fun onEvents(
            player: Player,
            events: Player.Events
        ) {
            // Recalculate after seeking, pausing, buffering,
            // changing playback speed or updating the timeline.
            if (
                events.contains(Player.EVENT_POSITION_DISCONTINUITY) ||
                events.contains(Player.EVENT_IS_PLAYING_CHANGED) ||
                events.contains(Player.EVENT_PLAYBACK_PARAMETERS_CHANGED) ||
                events.contains(Player.EVENT_TIMELINE_CHANGED)
            ) {
                checkTimer()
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

        checkTimer()
    }

    fun startAtEndOfSong() {
        val activePlayer = player ?: return

        if (
            activePlayer.currentMediaItem == null ||
            activePlayer.playbackState == Player.STATE_ENDED
        ) return

        cancel()

        _state.value = SleepTimerState(
            available = true,
            endOfSong = true
        )

        activePlayer.setPauseAtEndOfMediaItems(true)

        checkTimer()
    }

    private fun clearTimerState(): Boolean {
        handler.removeCallbacks(expiry)

        val wasEndOfSong = _state.value.endOfSong

        _state.value = SleepTimerState(
            available = player != null
        )

        return wasEndOfSong
    }

    fun cancel() {
        val wasEndOfSong = clearTimerState()

        player?.let { activePlayer ->

            // Never leave playback at a reduced volume.
            activePlayer.volume = 1f

            if (wasEndOfSong) {
                activePlayer.setPauseAtEndOfMediaItems(false)
            }
        }
    }

    private fun finish() {
        val activePlayer = player
        val wasEndOfSong = clearTimerState()

        if (activePlayer == null) return

        try {
            // Pause before restoring the original volume.
            activePlayer.pause()
        } finally {
            activePlayer.volume = 1f

            if (wasEndOfSong) {
                activePlayer.setPauseAtEndOfMediaItems(false)
            }
        }
    }

    private fun applyFade(
        activePlayer: ExoPlayer,
        remainingMs: Long
    ) {
        val targetVolume = (
                remainingMs.toFloat() / FADE_DURATION_MS
                ).coerceIn(0f, 1f)

        if (activePlayer.volume != targetVolume) {
            activePlayer.volume = targetVolume
        }
    }

    private fun checkTimer() {
        handler.removeCallbacks(expiry)

        val activePlayer = player ?: return
        val timer = _state.value

        if (!timer.active) return

        // Standard countdown timer.
        if (timer.deadlineMs != null) {

            val remaining = timer.remainingMs(
                SystemClock.elapsedRealtime()
            )

            if (remaining <= 0L) {
                applyFade(activePlayer, 0L)
                finish()
                return
            }

            applyFade(activePlayer, remaining)

            val nextCheck = if (
                remaining > FADE_DURATION_MS
            ) {
                remaining - FADE_DURATION_MS
            } else {
                minOf(FADE_INTERVAL_MS, remaining)
            }

            handler.postDelayed(
                expiry,
                nextCheck.coerceAtLeast(1L)
            )

            return
        }

        // End-of-current-song timer.
        if (timer.endOfSong) {

            val duration = activePlayer.duration

            if (duration <= 0L) {
                activePlayer.volume = 1f

                if (activePlayer.isPlaying) {
                    handler.postDelayed(
                        expiry,
                        END_CHECK_INTERVAL_MS
                    )
                }

                return
            }

            val remainingPosition = (
                    duration - activePlayer.currentPosition
                    ).coerceAtLeast(0L)

            val playbackSpeed = activePlayer
                .playbackParameters.speed
                .coerceAtLeast(0.01f)

            val remaining = (
                    remainingPosition / playbackSpeed.toDouble()
                    ).toLong()

            applyFade(activePlayer, remaining)

            // A paused or buffering song does not advance.
            // Player events restart checking when playback resumes.
            if (!activePlayer.isPlaying) return

            val nextCheck = if (
                remaining > FADE_DURATION_MS
            ) {
                minOf(
                    END_CHECK_INTERVAL_MS,
                    remaining - FADE_DURATION_MS
                )
            } else {
                FADE_INTERVAL_MS
            }

            handler.postDelayed(
                expiry,
                nextCheck.coerceAtLeast(1L)
            )
        }
    }
}