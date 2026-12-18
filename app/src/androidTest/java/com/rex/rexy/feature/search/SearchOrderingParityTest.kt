package com.rex.rexy.feature.search

import android.net.Uri
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.metadata.MusicMetadata
import com.rex.rexy.feature.library.LibrarySort
import com.rex.rexy.feature.library.sortedForLibrary
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SearchOrderingParityTest {
    private fun fixture(): List<LocalSong> {
        val tags = listOf(
            Triple("Alpha z", "Group", "Ü"),
            Triple("alpha Z", "Group", "Ü"),
            Triple("The alpha", "Alpha Artist", "A"),
            Triple("Other", "The Alpha Band", "Alpha"),
            Triple("Alternative", "Unknown artist", "Alpha"),
            Triple("Σύννεφο", "ΟΣ", "İstanbul"),
            Triple("İstanbul", "Istanbul", "Ö"),
            Triple("Café", "CAFÉ", "Z"),
            Triple("Unknown title", "Unknown artist", "Unknown album")
        )
        return tags.mapIndexed { i, (title, artist, album) ->
            LocalSong(i.toLong(), title, artist, 4_000L - i * 100, Uri.parse("file:///$i"), album,
                enrichedMetadata = if (i == tags.lastIndex) MusicMetadata(
                    "recording", "Alpha enriched", "Another alpha", emptyList(), "Revised album", null, null, null
                ) else null)
        }
    }

    @Test fun indexedSearchKeepsLegacyRanksUnicodeAndArtistGroups() {
        val songs = fixture()
        val index = buildSearchIndex(songs) {}
        for (term in listOf("alpha", "Alpha Artist", "Group", "i", "İ", "σ", "ς", "café", "Ü", "missing")) {
            val lower = term.lowercase()
            val expected = songs.mapNotNull { song ->
                val title = song.displayTitle.lowercase()
                val artist = song.displayArtist.lowercase()
                val album = song.displayAlbum.lowercase()
                val score = when {
                    title.startsWith(lower) -> 0
                    artist.startsWith(lower) -> 1
                    title.contains(lower) -> 2
                    artist.contains(lower) -> 3
                    album.contains(lower) -> 4
                    else -> return@mapNotNull null
                }
                song to score
            }.sortedWith(compareBy({ it.second }, { it.first.displayTitle.lowercase() })).map { it.first }
            val artists = songs.filter {
                it.displayArtist != "Unknown artist" && it.displayArtist.contains(term, ignoreCase = true)
            }.groupBy { it.displayArtist }.map { (name, tracks) -> ArtistEntry(name, tracks) }
                .sortedByDescending { it.songCount }.filterNot { it.name.equals(term, ignoreCase = true) }.take(10)
            val result = index.match(term) {}
            assertEquals(expected, result.songs)
            assertEquals(artists, result.artists)
        }
    }

    @Test fun librarySortKeepsCaseInsensitiveOrderAndStableTies() {
        val songs = fixture()
        val comparator = String.CASE_INSENSITIVE_ORDER
        for ((sort, key) in listOf(
            LibrarySort.Title to LocalSong::displayTitle,
            LibrarySort.Artist to LocalSong::displayArtist,
            LibrarySort.Album to LocalSong::displayAlbum
        )) {
            assertEquals(songs.sortedWith(compareBy(comparator, key)), songs.sortedForLibrary(sort))
        }
        assertEquals(songs.sortedBy { it.durationMs }, songs.sortedForLibrary(LibrarySort.Duration))
        assertEquals(songs, songs.sortedForLibrary(LibrarySort.Recent))
    }

    @Test fun indexingMatchingAndSortingCheckCancellation() {
        val songs = fixture()
        val index = buildSearchIndex(songs) {}
        val cancel: () -> Unit = { throw CancellationException() }
        assertThrows(CancellationException::class.java) { buildSearchIndex(songs, cancel) }
        assertThrows(CancellationException::class.java) { index.match("alpha", cancel) }
        var checks = 0
        assertThrows(CancellationException::class.java) {
            songs.sortedForLibrary(LibrarySort.Title) {
                if (++checks > songs.size) throw CancellationException()
            }
        }
    }
}
