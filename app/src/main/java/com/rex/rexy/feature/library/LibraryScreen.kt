package com.rex.rexy.feature.library

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rex.rexy.data.local.FavoritesStore
import com.rex.rexy.data.local.PlaylistStore
import com.rex.rexy.data.local.PlaylistSummary
import com.rex.rexy.data.local.PlaylistTrack
import com.rex.rexy.data.local.ListeningHistoryStore
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.songsByUri
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.feature.home.FavoritesScreen
import com.rex.rexy.ui.components.ArtistPortrait
import com.rex.rexy.ui.components.LocalSongArtwork
import com.rex.rexy.ui.navigation.LocalRexyBottomClearance
import com.rex.rexy.ui.navigation.detailTransition

internal class LibrarySession {
    var locateUri by mutableStateOf<String?>(null)
    var groups by mutableStateOf<LibraryGroups?>(null)
    var playlists by mutableStateOf<List<PlaylistSummary>?>(null)
    var tracks by mutableStateOf<Pair<String, List<PlaylistTrack>>?>(null)
    var openGroup by mutableStateOf<Pair<LibraryRoute, LibraryGroup>?>(null)
}

@Composable
internal fun LibraryScreen(
    route: LibraryRoute,
    localSongs: List<LocalSong>?,
    active: Boolean,
    permissionGranted: Boolean,
    isLoading: Boolean,
    hasError: Boolean,
    onRequestMusicPermission: () -> Unit,
    onRouteChange: (LibraryRoute) -> Unit,
    currentSong: LocalSong?,
    isPlaying: Boolean,
    activeCollectionId: String?,
    onToggleCollection: (String, List<LocalSong>) -> Unit,
    onShuffleCollection: (String, List<LocalSong>) -> Unit,
    onCollectionTrackSelected: (String, LocalSong, List<LocalSong>) -> Unit,
    onSongSelected: (LocalSong, List<LocalSong>) -> Unit,
    session: LibrarySession = remember { LibrarySession() },
    groupMetadataReady: Boolean = true,
    overviewBottomClearance: State<Dp>? = null,
    entryRoute: LibraryRoute? = null,
    overviewContent: (@Composable () -> Unit)? = null
) {
    val context = LocalContext.current

    val favorites by FavoritesStore.songs.collectAsState()
    val history by ListeningHistoryStore.songs.collectAsState()
    var playlistsChecked by remember { mutableStateOf(false) }
    LaunchedEffect(context, active, session) {
        if (!active) {
            playlistsChecked = false
            return@LaunchedEffect
        }
        PlaylistStore.observe(context.applicationContext).collect {
            session.playlists = it
            playlistsChecked = true
        }
    }
    val summaries = session.playlists
    val playlists = summaries.orEmpty()
    val collectionsReady by com.rex.rexy.data.local.MusicCollections.libraryReady.collectAsState()


    val localStatus = when {
        !permissionGranted -> "Music access required"
        hasError -> "Unable to load"
        else -> "Loading…"
    }
    val libraryByUri = remember(localSongs) { localSongs.orEmpty().songsByUri() }
    val displayedFavorites = remember(favorites, libraryByUri) { favorites.mapNotNull { libraryByUri[it.uri] } }
    val displayedHistory = remember(history, libraryByUri) { history.mapNotNull { libraryByUri[it.uri] } }

    val groups = session.groups.takeIf { localSongs != null }
    LaunchedEffect(localSongs, active, session) {
        if (!active || localSongs == null || groups?.source == localSongs) return@LaunchedEffect
        session.groups = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            buildLibraryGroups(localSongs)
        }
    }
    val albums = groups?.albums.orEmpty()
    val artists = groups?.artists.orEmpty()
    val destinationState = rememberSaveableStateHolder()
    var lastCollectionKey by rememberSaveable { mutableStateOf<String?>(null) }

    val currentGroups = groups?.takeIf { it.source == localSongs }
    val isGroupRoute = route.page == "albumTracks" || route.page == "artistTracks"
    // Keep the route's original state key so its list and sort state survive a rename.
    var savedGroup by rememberSaveable(route.stateKey) { mutableStateOf(arrayListOf<String>()) }
    val openGroup = remember(route, groups, session.openGroup, savedGroup) {
        val candidates = when (route.page) {
            "albumTracks" -> albums
            "artistTracks" -> artists
            else -> emptyList()
        }
        val previous = session.openGroup?.takeIf { it.first == route }?.second
        val resolvedKey = previous?.key ?: savedGroup.firstOrNull() ?: route.collection
        val direct = candidates.firstOrNull { it.key == resolvedKey }
        if (previous != null && direct === previous) return@remember direct

        val matchesSavedGroup = direct != null && savedGroup.firstOrNull() == direct.key &&
            direct.songs.any { song ->
                val uri = song.uri.toString()
                (1 until savedGroup.size step 2).any { i ->
                    savedGroup[i] == uri && savedGroup[i + 1] == song.stableKey
                }
            }
        when {
            matchesSavedGroup -> direct
            previous != null -> followLibraryGroup(previous, candidates)
            savedGroup.isEmpty() -> direct
            else -> null
        }
    }
    fun backFrom(destination: LibraryRoute): LibraryRoute =
        if (destination == entryRoute) LibraryRoute() else destination.parent

    LaunchedEffect(route, entryRoute, active, currentGroups, openGroup, groupMetadataReady) {
        if (!active) return@LaunchedEffect
        if (!isGroupRoute) {
            session.openGroup = null
        } else if (openGroup != null) {
            session.openGroup = route to openGroup
            if (currentGroups != null) {
                // Bound the saved state even for artists with thousands of songs.
                savedGroup = arrayListOf(openGroup.key).apply {
                    openGroup.songs.take(4).forEach { song ->
                        add(song.uri.toString())
                        add(song.stableKey)
                    }
                }
            }
        } else if (currentGroups != null && groupMetadataReady) {
            destinationState.removeState(route.stateKey)
            onRouteChange(backFrom(route))
        }
    }

    val navigation = updateTransition(route, label = "Library navigation")
    val currentDestination = navigation.currentState
    val settled = currentDestination == navigation.targetState
    LaunchedEffect(currentDestination, settled) {
        if (settled && currentDestination.isCollection && lastCollectionKey != currentDestination.stateKey) {
            lastCollectionKey?.let(destinationState::removeState)
            lastCollectionKey = currentDestination.stateKey
        }
    }

    BackHandler(enabled = active && !route.isRoot) {
        onRouteChange(backFrom(route))
    }

    navigation.AnimatedContent(
        modifier = Modifier.fillMaxSize(),
        transitionSpec = {
            detailTransition(if (targetState.depth >= initialState.depth) 1 else -1)
        }
    ) { destination ->
        val screen = destination.page
        val latestRoute by rememberUpdatedState(route)
        fun navigate(next: LibraryRoute) {
            if (active && destination == latestRoute) onRouteChange(next)
        }
        val selectedGroup = destination.collection
        val waitingForContent = when (screen) {
            "playlists", "playlistTracks" -> summaries == null
            "albums", "artists" -> groups == null
            "albumTracks", "artistTracks" -> groups == null || (destination == route && openGroup == null)
            "local" -> localSongs == null
            "favorites", "history" -> isLoading || !collectionsReady
            else -> false
        }
        val content: @Composable () -> Unit = {
            if (!permissionGranted && screen in listOf("albums", "artists", "albumTracks", "artistTracks", "favorites", "history")) {
                val (title, message) = when (screen) {
                    "albums", "albumTracks" -> "Albums" to "Not a single album. Wonder why."
                    "artists", "artistTracks" -> "Artists" to "Everyone’s mysteriously missing."
                    "favorites" -> "Favorites" to "Your favorites are keeping a low profile."
                    else -> "History" to "The past is classified."
                }
                LibraryMusicAccess(title, message, { navigate(backFrom(destination)) }, onRequestMusicPermission)
            } else when (screen) {
                "overview" -> if (overviewContent != null) overviewContent() else LibraryOverview(
                    songCount = localSongs?.size,
                    favoriteCount = favorites.size.takeIf { collectionsReady && !isLoading },
                    playlistCount = summaries?.size,
                    albumCount = groups?.albums?.size,
                    artistCount = groups?.artists?.size,
                    localStatus = localStatus,
                    bottomClearance = overviewBottomClearance?.value ?: LocalRexyBottomClearance.current.value,
                    onOpen = { navigate(LibraryRoute(it)) }
                )

                "playlists" -> PlaylistsPage(
                    playlists = playlists,
                    library = localSongs.orEmpty(),
                    onBack = { navigate(backFrom(destination)) },
                    onOpen = { id -> navigate(LibraryRoute("playlistTracks", id)) }
                )

                "playlistTracks" -> PlaylistTracksPage(
                    playlist = playlists.firstOrNull { it.id == selectedGroup },
                    playlistId = selectedGroup,
                    library = localSongs.orEmpty(),
                    libraryStatus = if (localSongs == null) localStatus else null,
                    onBack = { navigate(backFrom(destination)) },
                    onSongSelected = { song, queue -> onCollectionTrackSelected("playlist:$selectedGroup", song, queue) },
                    active = activeCollectionId == "playlist:$selectedGroup",
                    isPlaying = isPlaying,
                    onPlay = { onToggleCollection("playlist:$selectedGroup", it) },
                    onShuffle = { onShuffleCollection("playlist:$selectedGroup", it) },
                    currentSong = currentSong,
                    playlistExists = summaries?.any { it.id == selectedGroup }
                        .takeIf { active && route == destination && playlistsChecked },
                    session = session,
                    retainTracks = active && route == destination,
                    onUnavailable = {
                        if (session.tracks?.first == selectedGroup) session.tracks = null
                        destinationState.removeState(destination.stateKey)
                        navigate(backFrom(destination))
                    }
                )

                "local" -> LocalMusicScreen(
                    locateUri = session.locateUri,
                    onLocated = { session.locateUri = null },
                    onBack = { navigate(backFrom(destination)) },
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
                    onBack = { navigate(backFrom(destination)) },
                    onSongSelected = { song, queue -> onCollectionTrackSelected("favorites", song, queue) },
                    active = activeCollectionId == "favorites",
                    onPlayAll = { onToggleCollection("favorites", it) },
                    onRecentMix = { onShuffleCollection("favorites:recent", it) },
                    onShuffle = { onShuffleCollection("favorites", it) }
                )

                "history" -> LibraryCollectionScreen(
                    title = "History",
                    sortKey = "history",
                    defaultSort = LibrarySort.Recent,
                    songs = displayedHistory,
                    emptyMessage = if (isLoading || !collectionsReady) localStatus else "Your recently played songs will appear here.",
                    onBack = { navigate(backFrom(destination)) },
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
                        onBack = { navigate(backFrom(destination)) },
                        onSongSelected = onSongSelected,
                        onGroupSelected = { group ->
                            navigate(LibraryRoute(if (isAlbum) "albumTracks" else "artistTracks", group.key))
                        }
                    )
                }

                "albumTracks", "artistTracks" -> {
                    val candidates = if (screen == "albumTracks") {
                        albums
                    } else {
                        artists
                    }

                    val group = if (destination == route) openGroup else {
                        candidates.firstOrNull { it.key == selectedGroup }
                    }
                    val songs = remember(group, groups, currentGroups, libraryByUri) {
                        if (currentGroups != null) group?.songs.orEmpty()
                        else group?.songs.orEmpty().mapNotNull { libraryByUri[it.uri] }
                    }

                    LibraryCollectionScreen(
                        title = group?.title ?: "Songs",
                        sortKey = "$screen:$selectedGroup",
                        defaultSort = LibrarySort.Title,
                        songs = songs,
                        artistArt = screen == "artistTracks",
                        showCover = true,
                        currentSong = currentSong,
                        active = activeCollectionId == "$screen:$selectedGroup",
                        isPlaying = isPlaying,
                        onPlay = { onToggleCollection("$screen:$selectedGroup", it) },
                        onShuffle = { onShuffleCollection("$screen:$selectedGroup", it) },
                        emptyMessage = if (groups == null || !groupMetadataReady) localStatus else "No songs found.",
                        onBack = { navigate(backFrom(destination)) },
                        onSongSelected = { song, queue -> onCollectionTrackSelected("$screen:$selectedGroup", song, queue) }
                    )
                }
            }
        }
        if (waitingForContent) {
            CompositionLocalProvider(LocalSaveableStateRegistry provides null, content = content)
        } else {
            destinationState.SaveableStateProvider(destination.stateKey, content)
        }
    }
}

internal fun buildLibraryGroups(localSongs: List<LocalSong>): LibraryGroups {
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
    return LibraryGroups(localSongs, albums, artists)
}

internal data class LibraryGroups(
    val source: List<LocalSong>,
    val albums: List<LibraryGroup>,
    val artists: List<LibraryGroup>
)

internal data class LibraryGroup(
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
    val songOrdering = rememberLibraryOrdering(songs, sort.value) { source, option, checkActive ->
        source.sortedForLibrary(option, checkActive)
    }
    val orderedSongs = songOrdering?.value.orEmpty()
    val songsReady = songOrdering?.isCurrent(songs, sort.value) == true
    val groupOrdering = groups?.let { source ->
        rememberLibraryOrdering(source, sort.value) { items, option, checkActive ->
            items.sortedWith { first, second ->
                checkActive()
                if (option == LibrarySort.SongCount) second.songs.size.compareTo(first.songs.size)
                else String.CASE_INSENSITIVE_ORDER.compare(first.title, second.title)
            }
        }
    }
    val orderedGroups = groupOrdering?.value.orEmpty()
    val groupsReady = groups != null && groupOrdering?.isCurrent(groups, sort.value) == true
    val options = when {
        groups != null -> listOf(LibrarySort.Name, LibrarySort.SongCount)
        sortKey.startsWith("albumTracks:") -> listOf(LibrarySort.Title, LibrarySort.Artist, LibrarySort.Duration)
        defaultSort == LibrarySort.Recent -> listOf(LibrarySort.Recent, LibrarySort.Title, LibrarySort.Artist)
        else -> listOf(LibrarySort.Title, LibrarySort.Album, LibrarySort.Duration)
    }
    val count = groups?.size ?: songs.size

    val contentReady = if (groups != null) groups.isEmpty() || groupOrdering != null
        else songs.isEmpty() || songOrdering != null
    LibraryDetailList(onBack, contentReady = contentReady) {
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
                } else ""),
                sorting = if (count > 1) ({ LibrarySortMenu(sort, options) }) else null
            )
            if (count == 0) {
                Text(emptyMessage, Modifier.padding(top = 12.dp), color = colors.onSurfaceVariant)
            }
            if (songs.isNotEmpty() && onPlay != null && onShuffle != null) {
                LibraryPlaybackControls(active, isPlaying, { onPlay(orderedSongs) }, { onShuffle(orderedSongs) }, enabled = songsReady)
            }
            Spacer(Modifier.height(12.dp))
        }
        if (groups != null) {
            items(orderedGroups, key = { it.key }) { group ->
                Row(
                    modifier = Modifier.fillMaxWidth().animateItem().clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = groupsReady) { onGroupSelected(group) }.padding(vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val artwork = Modifier.size(48.dp).clip(artworkShape)
                    if (artistArt) {
                        ArtistPortrait(group.title, group.songs, 22.dp, artwork, onClick = if (groupsReady) ({ onGroupSelected(group) }) else null)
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
                LocalSongRow(song, { onSongSelected(song, orderedSongs) }, song.uri == currentSong?.uri, Modifier.animateItem(), enabled = songsReady)
            }
        }
    }
}

internal fun followLibraryGroup(previous: LibraryGroup, groups: List<LibraryGroup>): LibraryGroup? {
    val previousSongs = previous.songs.mapTo(HashSet()) { it.uri to it.stableKey }
    fun LibraryGroup.overlaps() = songs.any { (it.uri to it.stableKey) in previousSongs }
    return groups.firstOrNull { it.key == previous.key && it.overlaps() }
        ?: groups.singleOrNull { it.overlaps() }
}
