package com.rex.rexy.feature.library

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rex.rexy.data.local.FavoritesStore
import com.rex.rexy.data.local.PlaylistStore
import com.rex.rexy.data.local.ListeningHistoryStore
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.ui.components.ArtistPortrait
import com.rex.rexy.ui.components.LocalSongArtwork
import com.rex.rexy.feature.home.FavoritesScreen
@Composable
fun LibraryScreen(
    page: String,
    localSongs: List<LocalSong>?,
    permissionGranted: Boolean,
    isLoading: Boolean,
    hasError: Boolean,
    onRequestMusicPermission: () -> Unit,
    onPageChange: (String) -> Unit,
    currentSong: LocalSong?,
    isPlaying: Boolean,
    activeCollectionId: String?,
    onToggleCollection: (String, List<LocalSong>) -> Unit,
    onShuffleCollection: (String, List<LocalSong>) -> Unit,
    onCollectionTrackSelected: (String, LocalSong, List<LocalSong>) -> Unit,
    onSongSelected: (LocalSong, List<LocalSong>) -> Unit
) {
    val context = LocalContext.current

    val favorites by FavoritesStore.songs.collectAsState()
    val history by ListeningHistoryStore.songs.collectAsState()
    val playlistFlow = remember(context) { PlaylistStore.observe(context.applicationContext) }
    val summaries by playlistFlow.collectAsState(initial = null)
    val playlists = summaries.orEmpty()
    val collectionsReady by com.rex.rexy.data.local.MusicCollections.libraryReady.collectAsState()

    var selectedGroup by rememberSaveable {
        mutableStateOf("")
    }

    val localStatus = when {
        !permissionGranted -> "Music access required"
        hasError -> "Unable to load"
        else -> "Loading…"
    }
    val libraryByUri = remember(localSongs) { localSongs.orEmpty().associateBy { it.uri } }
    val displayedFavorites = remember(favorites, libraryByUri) { favorites.map { libraryByUri[it.uri] ?: it } }
    val displayedHistory = remember(history, libraryByUri) { history.map { libraryByUri[it.uri] ?: it } }

    val groups by produceState<Pair<List<LibraryGroup>, List<LibraryGroup>>?>(null, localSongs) {
        if (localSongs == null) {
            value = null
            return@produceState
        }
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val albums = localSongs.asSequence()
                .filter { it.displayAlbum != "Unknown album" }
                .groupBy { it.displayAlbumKey }
                .map { (key, songs) -> LibraryGroup(key = key, title = songs.first().displayAlbum, songs = songs) }
                .sortedBy { it.title.lowercase() }
            val artists = localSongs.asSequence()
                .filter { it.displayArtist != "Unknown artist" }
                .groupBy { it.displayArtist }
                .map { (key, songs) -> LibraryGroup(key = key, title = key, songs = songs) }
                .sortedBy { it.title.lowercase() }
            albums to artists
        }
    }
    val albums = groups?.first.orEmpty()
    val artists = groups?.second.orEmpty()

    fun goBack() {
        onPageChange(
            when (page) {
                "albumTracks" -> "albums"
                "artistTracks" -> "artists"
                "playlistTracks" -> "playlists"
                else -> "overview"
            }
        )
    }

    BackHandler(enabled = page != "overview") {
        goBack()
    }

    AnimatedContent(
        targetState = page,
        modifier = Modifier.fillMaxSize(),
        transitionSpec = {
            val direction = if (
                libraryDepth(targetState) >=
                libraryDepth(initialState)
            ) 1 else -1

            (
                    slideInHorizontally(
                        initialOffsetX = { direction * it / 5 },
                        animationSpec = tween(260)
                    ) + fadeIn(tween(230))
                    ) togetherWith (
                    slideOutHorizontally(
                        targetOffsetX = { -direction * it / 5 },
                        animationSpec = tween(220)
                    ) + fadeOut(tween(190))
                    )
        },
        label = "Library navigation"
    ) { screen ->
        when (screen) {
            "overview" -> LibraryOverview(
                songCount = localSongs?.size,
                favoriteCount = favorites.size.takeIf { collectionsReady && !isLoading },
                playlistCount = summaries?.size,
                albumCount = groups?.first?.size,
                artistCount = groups?.second?.size,
                localStatus = localStatus,
                onOpen = onPageChange
            )

            "playlists" -> PlaylistsPage(
                playlists = playlists,
                library = localSongs.orEmpty(),
                onBack = { onPageChange("overview") },
                onOpen = { id ->
                    selectedGroup = id
                    onPageChange("playlistTracks")
                }
            )

            "playlistTracks" -> PlaylistTracksPage(
                playlist = playlists.firstOrNull { it.id == selectedGroup },
                playlistId = selectedGroup,
                library = localSongs.orEmpty(),
                libraryStatus = if (localSongs == null) localStatus else null,
                onBack = { onPageChange("playlists") },
                onSongSelected = { song, queue -> onCollectionTrackSelected("playlist:$selectedGroup", song, queue) },
                active = activeCollectionId == "playlist:$selectedGroup",
                isPlaying = isPlaying,
                onPlay = { onToggleCollection("playlist:$selectedGroup", it) },
                onShuffle = { onShuffleCollection("playlist:$selectedGroup", it) },
                currentSong = currentSong
            )

            "local" -> LocalMusicScreen(
                onBack = { onPageChange("overview") },
                onSongSelected = { song, queue -> onCollectionTrackSelected("local", song, queue) },
                currentSong = currentSong,
                active = activeCollectionId == "local",
                isPlaying = isPlaying,
                onPlay = { onToggleCollection("local", it) },
                onShuffle = { onShuffleCollection("local", it) },
                songs = localSongs.orEmpty(),
                permissionGranted = permissionGranted,
                isLoading = isLoading,
                hasError = hasError,
                onRequestMusicPermission = onRequestMusicPermission
            )

            "favorites" -> FavoritesScreen(
                songs = displayedFavorites,
                currentSong = currentSong,
                isPlaying = isPlaying,
                onBack = { onPageChange("overview") },
                onSongSelected = { song, queue -> onCollectionTrackSelected("favorites", song, queue) },
                active = activeCollectionId == "favorites",
                onPlayAll = { onToggleCollection("favorites", it) },
                onShuffle = { onShuffleCollection("favorites", it) }
            )

            "history" -> LibraryCollectionScreen(
                title = "History",
                sortKey = "history",
                defaultSort = LibrarySort.Recent,
                songs = displayedHistory,
                emptyMessage = if (isLoading || !collectionsReady) localStatus else "Your recently played songs will appear here.",
                onBack = { goBack() },
                onSongSelected = onSongSelected,
                currentSong = currentSong
            )

            "albums", "artists" -> {
                val isAlbum = screen == "albums"

                LibraryCollectionScreen(
                    title = if (isAlbum) "Albums" else "Artists",
                    sortKey = screen,
                    defaultSort = LibrarySort.Name,
                    groups = if (isAlbum) albums else artists,
                    artistArt = !isAlbum,
                    emptyMessage = if (groups == null) {
                        localStatus
                    } else if (isAlbum) {
                        "No albums found."
                    } else {
                        "No artists found."
                    },
                    onBack = { goBack() },
                    onSongSelected = onSongSelected,
                    onGroupSelected = { group ->
                        selectedGroup = group.key
                        onPageChange(
                            if (isAlbum) {
                                "albumTracks"
                            } else {
                                "artistTracks"
                            }
                        )
                    }
                )
            }

            "albumTracks", "artistTracks" -> {
                val candidates = if (screen == "albumTracks") {
                    albums
                } else {
                    artists
                }

                val group = candidates.firstOrNull {
                    it.key == selectedGroup
                }

                LibraryCollectionScreen(
                    title = group?.title ?: "Songs",
                    sortKey = "$screen:$selectedGroup",
                    defaultSort = LibrarySort.Title,
                    songs = group?.songs.orEmpty(),
                    artistArt = screen == "artistTracks",
                    showCover = true,
                    currentSong = currentSong,
                    active = activeCollectionId == "$screen:$selectedGroup",
                    isPlaying = isPlaying,
                    onPlay = { onToggleCollection("$screen:$selectedGroup", it) },
                    onShuffle = { onShuffleCollection("$screen:$selectedGroup", it) },
                    emptyMessage = if (groups == null) localStatus else "No songs found.",
                    onBack = { goBack() },
                    onSongSelected = { song, queue -> onCollectionTrackSelected("$screen:$selectedGroup", song, queue) }
                )
            }
        }
    }
}

private fun libraryDepth(page: String): Int {
    return when (page) {
        "overview" -> 0
        "albumTracks", "artistTracks", "playlistTracks" -> 2
        else -> 1
    }
}

private data class LibraryGroup(
    val key: String,
    val title: String,
    val songs: List<LocalSong>
)

@Composable
private fun LibraryCollectionScreen(
    title: String,
    sortKey: String,
    defaultSort: LibrarySort,
    songs: List<LocalSong> = emptyList(),
    groups: List<LibraryGroup>? = null,
    emptyMessage: String,
    onBack: () -> Unit,
    onSongSelected: (LocalSong, List<LocalSong>) -> Unit,
    onGroupSelected: (LibraryGroup) -> Unit = {},
    artistArt: Boolean = false,
    showCover: Boolean = false,
    currentSong: LocalSong? = null,
    active: Boolean = false,
    isPlaying: Boolean = false,
    onPlay: ((List<LocalSong>) -> Unit)? = null,
    onShuffle: ((List<LocalSong>) -> Unit)? = null
) {
    val colors = MaterialTheme.colorScheme
    val artworkShape = if (artistArt) androidx.compose.foundation.shape.CircleShape else RoundedCornerShape(12.dp)
    val sort = rememberLibrarySort(sortKey, defaultSort)
    val orderedSongs = remember(songs, sort.value) { songs.sortedForLibrary(sort.value) }
    val orderedGroups = remember(groups, sort.value) {
        when (sort.value) {
            LibrarySort.SongCount -> groups?.sortedByDescending { it.songs.size }
            else -> groups?.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
        }
    }
    val options = when {
        groups != null -> listOf(LibrarySort.Name, LibrarySort.SongCount)
        sortKey.startsWith("albumTracks:") -> listOf(LibrarySort.Title, LibrarySort.Artist, LibrarySort.Duration)
        defaultSort == LibrarySort.Recent -> listOf(LibrarySort.Recent, LibrarySort.Title, LibrarySort.Artist)
        else -> listOf(LibrarySort.Title, LibrarySort.Album, LibrarySort.Duration)
    }
    val count = groups?.size ?: songs.size

    LibraryDetailList(onBack) {
        item {
            if (showCover && songs.isNotEmpty()) {
                val artwork = Modifier.padding(bottom = 16.dp).size(136.dp).clip(artworkShape)
                if (artistArt) {
                    ArtistPortrait(title, songs, 42.dp, artwork)
                } else {
                    LocalSongArtwork(songs.first(), 42.dp, artwork)
                }
            }
            LibraryPageTitle(
                title,
                if (count == 0) null else libraryCount(count, when {
                    groups == null -> "song"
                    artistArt -> "artist"
                    else -> "album"
                }) + (if (showCover && !artistArt) {
                    songs.mapNotNull { song ->
                        song.enrichedMetadata?.takeIf { it.album.equals(title, ignoreCase = true) }?.releaseYear
                    }.distinct().singleOrNull()?.let { " · $it" }.orEmpty()
                } else "")
            )
            if (count == 0) {
                Text(emptyMessage, Modifier.padding(top = 12.dp), color = colors.onSurfaceVariant)
            }
            if (songs.isNotEmpty() && onPlay != null && onShuffle != null) {
                LibraryPlaybackControls(active, isPlaying, { onPlay(orderedSongs) }, { onShuffle(orderedSongs) })
            }
            if (count > 1) LibrarySortMenu(sort, options)
            Spacer(Modifier.height(12.dp))
        }
        if (orderedGroups != null) {
            items(orderedGroups, key = { it.key }) { group ->
                Row(
                    modifier = Modifier.fillMaxWidth().animateItem().clip(RoundedCornerShape(12.dp))
                        .clickable { onGroupSelected(group) }.padding(vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val artwork = Modifier.size(48.dp).clip(artworkShape)
                    if (artistArt) {
                        ArtistPortrait(group.title, group.songs, 22.dp, artwork, onClick = { onGroupSelected(group) })
                    } else {
                        LocalSongArtwork(group.songs.first(), 22.dp, artwork)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(group.title, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(libraryCount(group.songs.size, "song"), style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant)
                    }
                    LibraryGlyph("chevron", colors.onSurfaceVariant, Modifier.size(18.dp))
                }
            }
        } else {
            items(orderedSongs, key = { it.uri.toString() }) { song ->
                LocalSongRow(song, { onSongSelected(song, orderedSongs) }, song.uri == currentSong?.uri, Modifier.animateItem())
            }
        }
    }
}
