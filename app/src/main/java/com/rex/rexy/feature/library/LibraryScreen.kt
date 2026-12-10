package com.rex.rexy.feature.library

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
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
import com.rex.rexy.data.local.LocalSongReader
import com.rex.rexy.ui.components.LocalSongArtwork
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import com.rex.rexy.feature.home.FavoritesScreen
@Composable
fun LibraryScreen(
    page: String,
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
    val playlists by playlistFlow.collectAsState(initial = emptyList())

    var selectedGroup by rememberSaveable {
        mutableStateOf("")
    }

    var localSongs by remember {
        mutableStateOf<List<LocalSong>?>(null)
    }

    var localStatus by remember {
        mutableStateOf("Loading…")
    }

    LaunchedEffect(context) {
        FavoritesStore.initialize(context.applicationContext)
        ListeningHistoryStore.initialize(context.applicationContext)
    }

    // Refresh after returning from Local Files,
    // where the user can grant music access.
    LaunchedEffect(context, page == "local") {
        if (page == "local") return@LaunchedEffect

        val permission = if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        ) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

        if (
            context.checkSelfPermission(permission) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            localSongs = null
            localStatus = "Music access required"
            return@LaunchedEffect
        }

        try {
            localSongs = withContext(Dispatchers.IO) {
                LocalSongReader.read(context.applicationContext)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            localSongs = null
            localStatus = "Unable to load"
        }
    }

    val albums = remember(localSongs) {
        localSongs.orEmpty()
            .filter { it.album != "Unknown album" }
            .groupBy {
                if (it.albumId > 0L) {
                    "id:${it.albumId}"
                } else {
                    "${it.album}:${it.artist}"
                }
            }
            .map { (key, songs) ->
                LibraryGroup(
                    key = key,
                    title = songs.first().album,
                    songs = songs
                )
            }
            .sortedBy { it.title.lowercase() }
    }

    val artists = remember(localSongs) {
        localSongs.orEmpty()
            .filter { it.artist != "Unknown artist" }
            .groupBy { it.artist }
            .map { (key, songs) ->
                LibraryGroup(
                    key = key,
                    title = key,
                    songs = songs
                )
            }
            .sortedBy { it.title.lowercase() }
    }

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
                favoriteCount = favorites.size,
                playlistCount = playlists.size,
                albumCount = localSongs?.let { albums.size },
                artistCount = localSongs?.let { artists.size },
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
                onShuffle = { onShuffleCollection("local", it) }
            )

            "favorites" -> FavoritesScreen(
                songs = favorites,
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
                songs = history,
                emptyMessage = "Your recently played songs will appear here.",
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
                    emptyMessage = if (localSongs == null) {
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
                val groups = if (screen == "albumTracks") {
                    albums
                } else {
                    artists
                }

                val group = groups.firstOrNull {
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
                    emptyMessage = "No songs found.",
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
                LocalSongArtwork(
                    song = songs.first(),
                    iconSize = 42.dp,
                    modifier = Modifier.padding(bottom = 16.dp).size(136.dp).clip(artworkShape)
                )
            }
            LibraryPageTitle(
                title,
                if (count == 0) null else libraryCount(count, when {
                    groups == null -> "song"
                    artistArt -> "artist"
                    else -> "album"
                })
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
                    LocalSongArtwork(
                        song = group.songs.first(),
                        iconSize = 22.dp,
                        modifier = Modifier.size(48.dp).clip(artworkShape)
                    )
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
