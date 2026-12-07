package com.rex.rexy.feature.library

import com.rex.rexy.ui.navigation.LocalRexyBottomClearance
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
    onPlayCollection: (List<LocalSong>) -> Unit,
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
                onSongSelected = onSongSelected,
                onPlayCollection = onPlayCollection
            )

            "local" -> LocalMusicScreen(
                onBack = { onPageChange("overview") },
                onSongSelected = onSongSelected
            )

            "favorites" -> FavoritesScreen(
                songs = favorites,
                currentSong = currentSong,
                isPlaying = isPlaying,
                onBack = { onPageChange("overview") },
                onSongSelected = onSongSelected,
                onPlayAll = {
                    onPlayCollection(favorites)
                }
            )

            "history" -> LibraryCollectionScreen(
                title = "History",
                songs = history,
                emptyMessage = "Your recently played songs will appear here.",
                onBack = { goBack() },
                onSongSelected = onSongSelected
            )

            "albums", "artists" -> {
                val isAlbum = screen == "albums"

                LibraryCollectionScreen(
                    title = if (isAlbum) "Albums" else "Artists",
                    groups = if (isAlbum) albums else artists,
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
                    songs = group?.songs.orEmpty(),
                    emptyMessage = "No songs found.",
                    onBack = { goBack() },
                    onSongSelected = onSongSelected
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
    songs: List<LocalSong> = emptyList(),
    groups: List<LibraryGroup>? = null,
    emptyMessage: String,
    onBack: () -> Unit,
    onSongSelected: (LocalSong, List<LocalSong>) -> Unit,
    onGroupSelected: (LibraryGroup) -> Unit = {}
) {
    val colors = MaterialTheme.colorScheme

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(8.dp))

        TextButton(
            onClick = onBack,
            contentPadding = PaddingValues(0.dp)
        ) {
            Text("← Back")
        }

        Spacer(Modifier.height(8.dp))

        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(Modifier.height(8.dp))

        val count = groups?.size ?: songs.size

        if (count > 0) {
            Text(
                text = libraryCount(
                    count,
                    when (title) {
                        "Albums" -> if (groups != null) "album" else "song"
                        "Artists" -> if (groups != null) "artist" else "song"
                        else -> "song"
                    }
                ),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
        }

        Spacer(Modifier.height(16.dp))

        if (count == 0) {
            Text(
                text = emptyMessage,
                color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium
            )
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = LocalRexyBottomClearance.current)
            ) {
                if (groups != null) {
                    items(groups, key = { it.key }) { group ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    onGroupSelected(group)
                                }
                                .padding(vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            LocalSongArtwork(
                                song = group.songs.first(),
                                iconSize = 22.dp,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                            )

                            Column(
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = group.title,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )

                                Text(
                                    text = libraryCount(
                                        group.songs.size,
                                        "song"
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant
                                )
                            }

                            LibraryGlyph(
                                name = "chevron",
                                tint = colors.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                } else {
                    items(
                        songs,
                        key = { it.uri.toString() }
                    ) { song ->
                        LocalSongRow(
                            song = song,
                            onClick = {
                                onSongSelected(song, songs)
                            }
                        )
                    }
                }
            }
        }
    }
}
