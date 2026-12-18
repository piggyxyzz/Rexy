package com.rex.rexy.feature.home

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.rex.rexy.feature.library.LibrarySort
import com.rex.rexy.feature.library.LibrarySortMenu
import com.rex.rexy.feature.library.rememberLibraryOrdering
import com.rex.rexy.feature.library.rememberLibrarySort
import com.rex.rexy.feature.library.sortedForLibrary
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.feature.library.LibraryDetailList
import com.rex.rexy.feature.library.LibraryPageTitle
import com.rex.rexy.feature.library.LibraryPlaybackControls
import com.rex.rexy.feature.library.LocalSongRow
import com.rex.rexy.feature.library.libraryCount

@Composable
internal fun FavoritesScreen(
    songs: List<LocalSong>,
    currentSong: LocalSong?,
    isPlaying: Boolean,
    onBack: () -> Unit,
    onSongSelected: (LocalSong, List<LocalSong>) -> Unit,
    active: Boolean,
    onPlayAll: (List<LocalSong>) -> Unit,
    onRecentMix: (List<LocalSong>) -> Unit,
    onShuffle: (List<LocalSong>) -> Unit
) {
    val sort = rememberLibrarySort("favorites", LibrarySort.Recent)
    val ordering = rememberLibraryOrdering(songs, sort.value) { source, option, checkActive ->
        source.sortedForLibrary(option, checkActive)
    }
    val ordered = ordering?.value.orEmpty()
    val orderReady = ordering?.isCurrent(songs, sort.value) == true
    LibraryDetailList(onBack, contentReady = songs.isEmpty() || ordering != null) {
        item {
            LibraryPageTitle("Favorites", if (songs.isEmpty()) null else libraryCount(songs.size, "song"),
                sorting = if (songs.size > 1) ({
                    LibrarySortMenu(sort, listOf(LibrarySort.Recent, LibrarySort.Title, LibrarySort.Artist))
                }) else null
            )
            if (songs.isEmpty()) {
                Spacer(Modifier.height(12.dp))
                Text(
                    "Tap the heart beside a song in Now Playing to save it here.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LibraryPlaybackControls(active, isPlaying, { onPlayAll(ordered) }, { onShuffle(ordered) }, enabled = orderReady)
                if (songs.size > 20) {
                    androidx.compose.material3.TextButton(onClick = { onRecentMix(songs.take(20)) }) {
                        Text("Shuffle latest 20")
                    }
                }
            }
        }
        items(ordered, key = { it.uri.toString() }) { song ->
            LocalSongRow(song, { onSongSelected(song, ordered) }, song.uri == currentSong?.uri, Modifier.animateItem(), enabled = orderReady)
        }
    }
}
