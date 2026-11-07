package com.rex.rexy.playback

import com.rex.rexy.data.local.LocalSong

data class PlaybackUiState(
    val song: LocalSong? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val hasPrevious: Boolean = false,
    val hasNext: Boolean = false
)