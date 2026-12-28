package com.rex.rexy.playback

import com.rex.rexy.data.local.LocalSong

data class QueueTrack(
    val index: Int,
    val title: String,
    val artist: String,
    val song: LocalSong? = null,
    val entryId: String? = null
)

data class PlaybackUiState(
    val song: LocalSong? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val hasPrevious: Boolean = false,
    val hasNext: Boolean = false,
    val queue: List<QueueTrack> = emptyList(),
    val currentIndex: Int = -1,
    val collectionId: String? = null,
    val currentQueueEntryId: String? = null,
    val memorySegment: MemorySegment? = null
)
