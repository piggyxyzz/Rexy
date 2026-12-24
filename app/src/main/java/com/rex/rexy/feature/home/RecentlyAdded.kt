package com.rex.rexy.feature.home

import com.rex.rexy.ui.theme.raisedSurface
import com.rex.rexy.ui.theme.isLight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.rex.rexy.data.local.FavoritesStore
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.feature.library.LocalSongRow
import com.rex.rexy.ui.components.RexyBackButton
import com.rex.rexy.ui.components.SectionHeader
import com.rex.rexy.ui.navigation.LocalRexyBottomClearance
import com.rex.rexy.ui.navigation.RexyCollapsingPage
import com.rex.rexy.ui.navigation.topScrollOffset
import com.rex.rexy.ui.player.RexyOverflowMenu
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val RECENTLY_ADDED_TITLE = "Recently Added"
private const val PREVIEW_SIZE = 3
private const val HOME_QUEUE_SIZE = 5
private val newestFirst = compareByDescending<LocalSong> { it.dateAddedSeconds }.thenByDescending { it.id }

internal fun List<LocalSong>.recentlyAddedSongs(): List<LocalSong> =
    fold(ArrayList<LocalSong>(HOME_QUEUE_SIZE + 1)) { newest, song ->
        val index = newest.indexOfFirst { newestFirst.compare(song, it) < 0 }
        if (index >= 0) newest.add(index, song) else if (newest.size < HOME_QUEUE_SIZE) newest.add(song)
        if (newest.size > HOME_QUEUE_SIZE) newest.removeAt(HOME_QUEUE_SIZE)
        newest
    }

@Composable
internal fun RecentlyAddedSection(
    songs: List<LocalSong>,
    currentSong: LocalSong?,
    onOpen: () -> Unit,
    onSongSelected: (LocalSong) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Column {
        SectionHeader(title = RECENTLY_ADDED_TITLE, onNavigate = onOpen)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = colors.raisedSurface,
            shadowElevation = if (colors.isLight) 0.dp else 2.dp
        ) {
            Column(Modifier.padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 2.dp)) {
                songs.take(PREVIEW_SIZE).forEachIndexed { index, song ->
                    if (index > 0) {
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 54.dp, end = 8.dp),
                            color = colors.onSurface.copy(alpha = 0.08f)
                        )
                    }
                    key(song.uri) {
                        RecentlyAddedRow(song, currentSong) { onSongSelected(song) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun RecentlyAddedScreen(
    library: List<LocalSong>?,
    currentSong: LocalSong?,
    onBack: () -> Unit,
    onSongSelected: (LocalSong, List<LocalSong>) -> Unit
) {
    val sorted by produceState<List<LocalSong>?>(null, library) {
        value = withContext(Dispatchers.Default) { library?.sortedWith(newestFirst) }
    }
    val state = rememberLazyListState()
    val bottomClearance = LocalRexyBottomClearance.current.value
    RexyCollapsingPage(
        title = RECENTLY_ADDED_TITLE,
        navigationIcon = { RexyBackButton(onClick = onBack) },
        scrollOffset = state::topScrollOffset
    ) { insets ->
        sorted?.let { songs ->
            LazyColumn(
                state = state,
                modifier = Modifier.fillMaxSize().consumeWindowInsets(insets),
                contentPadding = PaddingValues(
                    start = 20.dp,
                    end = 20.dp,
                    top = insets.calculateTopPadding(),
                    bottom = maxOf(insets.calculateBottomPadding(), bottomClearance) + 12.dp
                )
            ) {
                if (songs.isEmpty()) {
                    item {
                        Text(
                            "No recently added tracks.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                items(songs, key = { it.uri.toString() }) { song ->
                    RecentlyAddedRow(song, currentSong) { onSongSelected(song, songs) }
                }
            }
        }
    }
}

@Composable
private fun RecentlyAddedRow(song: LocalSong, currentSong: LocalSong?, onClick: () -> Unit) {
    val context = LocalContext.current
    val favoriteUris by FavoritesStore.favoriteUris.collectAsState()
    val menuTint = rememberUpdatedState(MaterialTheme.colorScheme.surfaceContainerHigh)
    LocalSongRow(
        song = song,
        onClick = onClick,
        isCurrent = song.uri == currentSong?.uri,
        showDuration = false,
        compact = true
    ) {
        RexyOverflowMenu("Options for ${song.displayTitle}", menuTint, compact = true) {
            val label = if (song.uri in favoriteUris) "Remove from favorites" else "Add to favorites"
            RexyPopupItem(label) { FavoritesStore.toggle(context, song) }
        }
    }
}
