package com.rex.rexy.data.local

import android.net.Uri
import com.rex.rexy.data.metadata.MusicMetadata
import com.rex.rexy.data.metadata.knownTag
import com.rex.rexy.data.metadata.usefulAlbum

data class LocalSong(
    val id: Long,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val uri: Uri,
    val album: String = "Unknown album",
    val albumId: Long = 0L,
    val artworkRevision: ArtworkRevision? = null,
    val dateAddedSeconds: Long = 0L,
    val enrichedMetadata: MusicMetadata? = null
) {
    internal val identityKey by lazy { SongKey.of(title, artist, album, durationMs) }

    val displayTitle: String get() =
        if (knownTag(title, "unknown title")) title else enrichedMetadata?.title ?: title

    val displayArtist: String get() =
        if (knownTag(artist, "unknown artist")) artist else enrichedMetadata?.artist ?: artist

    val displayAlbum: String get() =
        if (usefulAlbum(album)) album else enrichedMetadata?.album ?: album

    internal val displayAlbumKey: String get() =
        if (!usefulAlbum(album) && enrichedMetadata?.album != null) {
            enrichedMetadata.releaseGroupId?.let { "musicbrainz:$it" } ?: "$displayAlbum:$displayArtist"
        } else albumId.takeIf { it > 0L }?.let { "id:$it" } ?: "$album:$artist"
}
