package com.rex.rexy.data.local

import android.net.Uri

data class LocalSong(
    val id: Long,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val uri: Uri,
    val album: String = "Unknown album",
    val albumId: Long = 0L,
    val artworkRevision: ArtworkRevision? = null
)