package com.rex.rexy.feature.discover

import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.SongKey
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.data.metadata.MUSICBRAINZ_ID
import com.rex.rexy.data.metadata.knownTag

internal data class DiscoverArtist(val key: String, val name: String, val songs: List<LocalSong>)

private val compilationCredits = setOf("various", "various artists")

internal fun discoverArtists(library: List<LocalSong>): List<DiscoverArtist> {
    data class Credit(val song: LocalSong, val name: String, val verifiedId: String?)

    val credits = library.mapNotNull { song ->
        val display = song.displayArtist
        val name = SongKey.normalize(display)
        if (!knownTag(display, "unknown artist") || name in compilationCredits) {
            return@mapNotNull null
        }
        val verifiedId = song.enrichedMetadata
            ?.takeIf { SongKey.normalize(it.artist) == name }
            ?.artistIds?.singleOrNull()?.takeIf(MUSICBRAINZ_ID::matches)
        Credit(song, name, verifiedId)
    }
    val idsByName = credits.groupBy(Credit::name)
        .mapValues { (_, matches) -> matches.mapNotNull(Credit::verifiedId).toSet() }
    return credits.mapNotNull { credit ->
        val knownIds = idsByName.getValue(credit.name)
        // A shared spelling never merges conflicting verified IDs or assigns ambiguous unverified tracks.
        val key = when {
            credit.verifiedId != null -> "mb:${credit.verifiedId}"
            knownIds.size == 1 -> "mb:${knownIds.single()}"
            knownIds.isEmpty() -> "tag:${credit.name}"
            else -> return@mapNotNull null
        }
        key to credit
    }.groupBy({ it.first }, { it.second }).map { (key, members) ->
        val ordered = members.sortedWith(compareBy<Credit> { it.verifiedId == null }.thenBy { it.song.stableKey })
        DiscoverArtist(key, ordered.first().song.displayArtist.trim(), ordered.map(Credit::song))
    }
}
