package com.rex.rexy.playback

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.rex.rexy.data.local.LocalSong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class RexyPlaybackController(context: Context) {

    private val player = ExoPlayer.Builder(
        context.applicationContext
    ).build()

    private var currentSong: LocalSong? = null

    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate
    )

    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    private val listener = object : Player.Listener {
        override fun onEvents(
            player: Player,
            events: Player.Events
        ) {
            updateState()
        }
    }

    init {
        player.addListener(listener)

        scope.launch {
            while (isActive) {
                if (currentSong != null && player.isPlaying) {
                    updateState()
                }

                delay(300L)
            }
        }
    }

    private fun updateState() {
        val song = currentSong

        val duration = player.duration.takeIf { it > 0 }
            ?: song?.durationMs
            ?: 0L

        _state.value = PlaybackUiState(
            song = song,
            isPlaying = player.isPlaying,
            positionMs = if (song == null) {
                0L
            } else {
                player.currentPosition.coerceAtLeast(0L)
            },
            durationMs = duration
        )
    }

    fun playOrPause(song: LocalSong) {
        if (currentSong?.uri == song.uri) {
            togglePlayback()
            return
        }

        currentSong = song

        player.setMediaItem(MediaItem.fromUri(song.uri))
        player.prepare()
        player.play()

        updateState()
    }

    fun togglePlayback() {
        if (currentSong == null) return

        if (player.playWhenReady) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_ENDED) {
                player.seekTo(0)
            }

            player.play()
        }

        updateState()
    }

    fun seekTo(positionMs: Long) {
        if (currentSong == null) return

        if (!player.isCommandAvailable(
                Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM
            )
        ) return

        val duration = player.duration.takeIf { it > 0L }
            ?: currentSong?.durationMs
            ?: return

        player.seekTo(
            positionMs.coerceIn(0L, duration)
        )

        updateState()
    }

    fun release() {
        scope.cancel()
        player.removeListener(listener)
        player.release()
    }
}