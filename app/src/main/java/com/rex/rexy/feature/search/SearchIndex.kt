package com.rex.rexy.feature.search

import com.rex.rexy.data.local.LocalSong

internal class SearchIndex(
    val library: List<LocalSong>,
    private val tracksByTitle: List<SearchTrack>,
    private val artists: List<ArtistEntry>
) {
    fun match(term: String, checkActive: () -> Unit): SearchMatches {
        val lower = term.lowercase()
        val byScore = Array(5) { ArrayList<LocalSong>() }
        for (track in tracksByTitle) {
            checkActive()
            val score = when {
                track.title.startsWith(lower) -> 0
                track.artist.startsWith(lower) -> 1
                track.title.contains(lower) -> 2
                track.artist.contains(lower) -> 3
                track.album.contains(lower) -> 4
                else -> continue
            }
            byScore[score].add(track.song)
        }
        val songs = ArrayList<LocalSong>(byScore.sumOf { it.size })
        byScore.forEach(songs::addAll)
        val matchingArtists = artists.asSequence()
            .filter {
                checkActive()
                it.name.contains(term, ignoreCase = true) && !it.name.equals(term, ignoreCase = true)
            }.take(10).toList()
        return SearchMatches(library, term, songs, matchingArtists)
    }
}

internal data class SearchTrack(val song: LocalSong, val title: String, val artist: String, val album: String)

internal fun buildSearchIndex(songs: List<LocalSong>, checkActive: () -> Unit): SearchIndex {
    val byArtist = LinkedHashMap<String, MutableList<LocalSong>>()
    val tracks = songs.mapTo(ArrayList(songs.size)) { song ->
        checkActive()
        val artist = song.displayArtist
        if (artist != "Unknown artist") byArtist.getOrPut(artist) { ArrayList() }.add(song)
        SearchTrack(song, song.displayTitle.lowercase(), artist.lowercase(), song.displayAlbum.lowercase())
    }
    // The stable title sort preserves source order when both score and title are equal.
    tracks.sortWith { a, b ->
        checkActive()
        a.title.compareTo(b.title)
    }
    val artists = byArtist.map { (name, tracks) ->
        checkActive()
        ArtistEntry(name, tracks)
    }.sortedWith { a, b ->
        checkActive()
        b.songCount.compareTo(a.songCount)
    }
    return SearchIndex(songs, tracks, artists)
}

internal fun buildSearchMatches(songs: List<LocalSong>, term: String, checkActive: () -> Unit): SearchMatches =
    buildSearchIndex(songs, checkActive).match(term, checkActive)
