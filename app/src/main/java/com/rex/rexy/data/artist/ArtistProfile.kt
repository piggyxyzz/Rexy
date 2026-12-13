package com.rex.rexy.data.artist

import android.graphics.Bitmap
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.metadata.MUSICBRAINZ_ID
import java.text.Normalizer
import java.util.Locale

internal data class ArtistProfileRequest(
    val artist: String,
    val albums: List<String>,
    val musicBrainzArtistId: String? = null,
    val conflictingArtists: Boolean = false
) {
    val cacheIdentity = musicBrainzArtistId?.let { "musicbrainz:$it" }
        ?: (listOf(artist) + albums).joinToString("\u0000", transform = ::artistMetadataKey) +
            if (conflictingArtists) "\u0000conflicting-identity" else ""

    companion object {
        fun fromSongs(artist: String, songs: List<LocalSong>): ArtistProfileRequest {
            val albums = songs.map { it.displayAlbum.trim() }
                .filter { it.isNotEmpty() && artistMetadataKey(it) !in unknownAlbums }
                .groupBy(::artistMetadataKey)
                .entries.sortedWith(compareByDescending<Map.Entry<String, List<String>>> { it.value.size }
                    .thenBy { it.key })
                .take(3).map { it.value.first() }
            val identified = songs.mapNotNull { song ->
                song.enrichedMetadata?.takeIf { artistMetadataKey(it.artist) == artistMetadataKey(artist) }?.artistIds
            }.distinct()
            val verified = identified.singleOrNull()?.singleOrNull()?.takeIf(MUSICBRAINZ_ID::matches)
            return ArtistProfileRequest(artist.trim(), albums, verified, identified.size > 1)
        }

        private val unknownAlbums = setOf("unknown album", "<unknown>", "unknown")
    }
}

internal fun artistMetadataKey(value: String): String =
    Normalizer.normalize(value.trim(), Normalizer.Form.NFKC).lowercase(Locale.ROOT)

internal data class ArtistProfile(val wikidataId: String, val portrait: ArtistPortraitCredits)

internal data class ArtistPortraitCredits(
    val author: String,
    val credit: String,
    val license: String,
    val licenseUrl: String?,
    val sourceUrl: String
)

internal data class CachedArtistPortrait(val profile: ArtistProfile, val bitmap: Bitmap)
internal data class DownloadedArtistPortrait(val profile: ArtistProfile, val image: ByteArray)

internal const val MAX_PORTRAIT_BYTES = 2 * 1024 * 1024
