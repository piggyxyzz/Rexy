package com.rex.rexy.feature.library

import com.rex.rexy.ui.theme.rexySongRowClick
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.zIndex
import androidx.compose.animation.animateColorAsState
import com.rex.rexy.ui.player.rememberArtworkAccent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rex.rexy.data.local.LocalArtworkReader
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.artworkTier
import com.rex.rexy.data.local.PlaylistStore
import com.rex.rexy.data.local.PlaylistSummary
import com.rex.rexy.data.local.PlaylistTrack
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.ui.components.LocalSongArtwork
import com.rex.rexy.ui.player.RexyOverflowMenu
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun PlaylistsPage(
    playlists: List<PlaylistSummary>,
    library: List<LocalSong>,
    onBack: () -> Unit,
    onOpen: (String) -> Unit
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var creating by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    var createdId by rememberSaveable { mutableStateOf<String?>(null) }
    val sort = rememberLibrarySort("playlists", LibrarySort.Recent)
    val ordered = remember(playlists, sort.value) {
        when (sort.value) {
            LibrarySort.Name -> playlists.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
            LibrarySort.SongCount -> playlists.sortedByDescending { it.songCount }
            else -> playlists
        }
    }

    val coverFlow = remember(context) { PlaylistStore.observeCoverTracks(context) }
    val coverTracks by coverFlow.collectAsState(initial = emptyList())
    val covers = remember(coverTracks, library) {
        val songs = library.associateBy { it.stableKey }
        coverTracks.groupBy { it.playlistId }.mapValues { (_, tracks) ->
            tracks.mapNotNull { songs[it.songKey] }
        }
    }
    LibraryDetailList(onBack) {
        item {
            LibraryPageTitle("Playlists", if (playlists.isEmpty()) null else libraryCount(playlists.size, "playlist"))
            if (playlists.isEmpty()) {
                PlaylistEmptyState("Create a playlist to collect songs you want to hear together.")
            }
            Row(
                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(onClick = { creating = true }) { Text("New playlist") }
                if (playlists.size > 1) {
                    LibrarySortMenu(sort, listOf(LibrarySort.Recent, LibrarySort.Name, LibrarySort.SongCount))
                }
            }
        }
        items(ordered, key = { it.id }) { playlist ->
            PlaylistDestinationRow(
                playlist, covers[playlist.id].orEmpty(), Modifier.animateItem(),
                onClick = { onOpen(playlist.id) }
            ) {
                LibraryGlyph("chevron", MaterialTheme.colorScheme.onSurfaceVariant, Modifier.size(18.dp))
            }
        }
    }
    if (creating) {
        PlaylistNameSheet("New playlist", "", "Create", busy, error, onDismiss = {
            creating = false
            busy = false
            error = null
            createdId?.let(onOpen)
            createdId = null
        }) { name, close ->
            if (!busy) {
                busy = true
                error = null
                scope.launch {
                    try {
                        createdId = PlaylistStore.create(context, name)
                        close()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error = "Couldn't create playlist. Please try again."
                        busy = false
                    }
                }
            }
        }
    }
}

@Composable
internal fun PlaylistTracksPage(
    playlist: PlaylistSummary?,
    playlistId: String,
    library: List<LocalSong>,
    libraryStatus: String?,
    onBack: () -> Unit,
    onSongSelected: (LocalSong, List<LocalSong>) -> Unit,
    active: Boolean,
    isPlaying: Boolean,
    onPlay: (List<LocalSong>) -> Unit,
    onShuffle: (List<LocalSong>) -> Unit,
    currentSong: LocalSong?,
    playlistExists: Boolean? = null,
    onUnavailable: () -> Unit = onBack,
    session: LibrarySession? = null,
    retainTracks: Boolean = true
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val flow = remember(context, playlistId) { PlaylistStore.observeTracks(context, playlistId) }
    var loadedTracks by remember(playlistId, session) {
        mutableStateOf(session?.tracks?.takeIf { it.first == playlistId }?.second)
    }
    val shouldRetainTracks by rememberUpdatedState(retainTracks)
    LaunchedEffect(flow, session) {
        flow.collect { tracks ->
            loadedTracks = tracks
            if (shouldRetainTracks) session?.tracks = playlistId to tracks
        }
    }
    val tracks = loadedTracks.orEmpty()
    val libraryByKey = remember(library) { library.associateBy { it.stableKey } }
    val savedList = rememberLazyListState()
    val list = if (loadedTracks == null) rememberLazyListState() else savedList
    val reorder = remember(list, playlistId) { PlaylistReorder(list) }
    val sort = rememberLibrarySort("playlist:$playlistId", LibrarySort.Custom)
    val ordered = remember(tracks, sort.value, libraryByKey) {
        when (sort.value) {
            LibrarySort.Title -> tracks.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { libraryByKey[it.songKey]?.displayTitle ?: it.title })
            LibrarySort.Artist -> tracks.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { libraryByKey[it.songKey]?.displayArtist ?: it.artist })
            LibrarySort.Album -> tracks.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { libraryByKey[it.songKey]?.displayAlbum ?: it.album })
            LibrarySort.Duration -> tracks.sortedBy { it.durationMs }
            else -> tracks
        }
    }
    var pendingOrder by remember(tracks, playlistId) { mutableStateOf<List<PlaylistTrack>?>(null) }
    val displayed = if (sort.value == LibrarySort.Custom) pendingOrder ?: ordered else ordered
    val playable = remember(displayed, libraryByKey) { displayed.mapNotNull { libraryByKey[it.songKey] } }
    var dialog by rememberSaveable(playlistId) { mutableStateOf("") }
    var removeKey by rememberSaveable(playlistId) { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    var sheetError by remember { mutableStateOf<String?>(null) }
    var deleted by remember { mutableStateOf(false) }

    LaunchedEffect(playlistExists, dialog) {
        // The summaries flow can lag behind a successful playlist creation.
        if (playlistExists == false && dialog != "delete" && !deleted &&
            !PlaylistStore.exists(context, playlistId)
        ) onUnavailable()
    }

    fun dismissSheet() {
        busy = false
        dialog = ""
        removeKey = null
        sheetError = null
        if (deleted) onBack()
    }

    fun perform(close: (() -> Unit)? = null, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        sheetError = null
        scope.launch {
            try {
                action()
                close?.invoke()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = "Couldn't save changes. Please try again."
                if (close == null) {
                    error = message
                } else sheetError = message
            } finally {
                pendingOrder = null
                busy = false
            }
        }
    }

    fun move(key: String, offset: Int, preview: List<PlaylistTrack>? = null) {
        if (busy || pendingOrder != null) return
        pendingOrder = preview
        perform { PlaylistStore.move(context, playlistId, key, offset) }
    }

    val coverSongs = remember(tracks, libraryByKey) {
        tracks.take(4).mapNotNull { libraryByKey[it.songKey] }
    }
    val colors = MaterialTheme.colorScheme
    val accent = coverSongs.firstOrNull()?.let { rememberArtworkAccent(it) }
    val atmosphere by animateColorAsState(
        lerp(colors.background, accent ?: colors.surfaceContainerHigh, if (accent == null) 0.15f else 0.18f),
        label = "Playlist atmosphere"
    )
    val panelTint = rememberUpdatedState(colors.surfaceContainerHigh)
    val canReorder = sort.value == LibrarySort.Custom && !busy && pendingOrder == null
    val goBack = { if (!deleted) onBack() }
    LibraryDetailList(
        goBack, state = list,
        listModifier = Modifier.playlistReorderInput(reorder, list, tracks, canReorder, ::move),
        modifier = Modifier.drawWithCache {
            val brush = Brush.verticalGradient(listOf(atmosphere, colors.background), endY = 420.dp.toPx())
            onDrawBehind { drawRect(brush) }
        }
    ) {
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                PlaylistCover(coverSongs, Modifier.size(188.dp), 58.dp)
                Spacer(Modifier.height(16.dp))
                LibraryPageTitle(
                    playlist?.name ?: "Playlist",
                    libraryCount(tracks.size, "song") +
                        if (tracks.size != playable.size) " · ${tracks.size - playable.size} unavailable" else "",
                    textAlign = TextAlign.Center
                )
                if (playable.isNotEmpty()) {
                    LibraryPlaybackControls(active, isPlaying, { onPlay(playable) }, { onShuffle(playable) })
                }
                if (playlist != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { dialog = "add" }, enabled = !busy && library.isNotEmpty()) {
                            Text("Add songs")
                        }
                        RexyOverflowMenu("Playlist options", panelTint) {
                            RexyPopupItem(divider = true, enabled = !busy, text = { Text("Rename") }) { dialog = "rename" }
                            RexyPopupItem(enabled = !busy, text = { Text("Delete playlist") }) { dialog = "delete" }
                        }
                    }
                }
            }
            error?.let { Text(it, color = colors.error) }
            if (libraryStatus != null) Text(libraryStatus, color = colors.onSurfaceVariant)
            if (tracks.isEmpty()) PlaylistEmptyState("Add songs to start this playlist.")
            if (tracks.size > 1) {
                LibrarySortMenu(
                    sort, listOf(LibrarySort.Custom, LibrarySort.Title, LibrarySort.Artist, LibrarySort.Album, LibrarySort.Duration),
                    modifier = Modifier.fillMaxWidth().wrapContentWidth(Alignment.End),
                    enabled = !busy && reorder.draggedKey == null
                )
            }
            Spacer(Modifier.height(8.dp))
        }
        itemsIndexed(reorder.preview ?: displayed, key = { _, track -> track.songKey }) { index, track ->
            val song = libraryByKey[track.songKey]
            val dragging = reorder.draggedKey == track.songKey
            val rowMotion = if (dragging) Modifier.zIndex(1f).graphicsLayer {
                translationY = reorder.offsetFor(track.songKey)
                shadowElevation = 4.dp.toPx()
                shape = RoundedCornerShape(12.dp)
                clip = true
            }.background(colors.surfaceContainerHigh) else Modifier.animateItem()
            val playRow = if (song != null) {
                Modifier.rexySongRowClick(enabled = !dragging) { onSongSelected(song, playable) }
            } else Modifier
            Row(
                Modifier.fillMaxWidth().then(rowMotion).padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                    .then(playRow)
                    .semantics(mergeDescendants = true) {
                        if (canReorder) customActions = buildList {
                            if (index > 0) add(CustomAccessibilityAction("Move up") {
                                move(track.songKey, -1)
                                true
                            })
                            if (index < tracks.lastIndex) add(CustomAccessibilityAction("Move down") {
                                move(track.songKey, 1)
                                true
                            })
                        }
                    },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (song != null) {
                        LocalSongArtwork(song = song, iconSize = 22.dp,
                            modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)))
                    } else {
                        Box(Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
                            contentAlignment = Alignment.Center) { LibraryGlyph("playlist", MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(song?.displayTitle ?: track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (song != null && song.uri == currentSong?.uri) FontWeight.Bold else FontWeight.Medium)
                        Text((song?.displayArtist ?: track.artist) + if (song == null) " · Unavailable" else "", maxLines = 1,
                            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                RexyOverflowMenu("Options for ${song?.displayTitle ?: track.title}", panelTint) {
                    RexyPopupItem(enabled = !busy, text = { Text("Remove from playlist") }) {
                        removeKey = track.songKey
                    }
                }
            }
        }
    }
    if (dialog == "add") {
        val existing = remember(tracks) { tracks.mapTo(mutableSetOf()) { it.songKey } }
        PlaylistSongPicker(library, existing, busy, sheetError, ::dismissSheet) { songs, close ->
            perform(close) { PlaylistStore.add(context, playlistId, songs) }
        }
    }
    if (dialog == "rename" && playlist != null) {
        PlaylistNameSheet("Rename playlist", playlist.name, "Save", busy, sheetError, ::dismissSheet) { name, close ->
            perform(close) { PlaylistStore.rename(context, playlistId, name) }
        }
    }
    if (dialog == "delete") {
        PlaylistConfirmSheet("Delete playlist?", "Your music files will stay on this device.", "Delete",
            busy, sheetError, ::dismissSheet) { close ->
            perform(close) {
                PlaylistStore.delete(context, playlistId)
                deleted = true
            }
        }
    }
    removeKey?.let { key ->
        PlaylistConfirmSheet("Remove from playlist?", libraryByKey[key]?.displayTitle ?: tracks.firstOrNull { it.songKey == key }?.title.orEmpty(),
            "Remove", busy, sheetError, ::dismissSheet) { close ->
            perform(close) { PlaylistStore.remove(context, playlistId, key) }
        }
    }
}

@Composable
private fun PlaylistEmptyState(message: String) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        shape = RoundedCornerShape(20.dp),
        color = colors.surfaceContainerLow
    ) {
        Row(
            Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            LibraryGlyph("playlist", colors.onSurfaceVariant)
            Text(message, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
internal fun PlaylistDestinationRow(
    playlist: PlaylistSummary,
    cover: List<LocalSong>,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    status: String? = null,
    onClick: () -> Unit,
    trailing: @Composable () -> Unit = {}
) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        PlaylistCover(cover, Modifier.size(56.dp), 24.dp)
        Column(Modifier.weight(1f)) {
            Text(playlist.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(status ?: libraryCount(playlist.songCount, "song"), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        trailing()
    }
}

@Composable
private fun PlaylistCover(songs: List<LocalSong>, modifier: Modifier, iconSize: Dp) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    val context = LocalContext.current.applicationContext
    val epoch by LocalArtworkReader.sourceChanges.collectAsState()
    BoxWithConstraints(
        modifier.clip(shape).background(
            Brush.linearGradient(listOf(colors.surfaceContainerHighest, colors.surfaceContainerLow))
        ).border(1.dp, colors.outline.copy(alpha = 0.45f), shape),
        contentAlignment = Alignment.Center
    ) {
        val tier = artworkTier(with(LocalDensity.current) { maxWidth.roundToPx() })
        val tiles by produceState(emptyList<LocalSong>(), songs, tier, epoch) {
            value = if (songs.isEmpty()) emptyList() else songs
                .filter { song ->
                    val source = LocalArtworkReader.Source(song.uri, song.artworkRevision)
                    LocalArtworkReader.load(context, source, tier) != null
                }
                .distinctBy { it.displayAlbum to it.displayArtist }
        }
        when {
            tiles.isEmpty() -> LibraryGlyph("playlist", colors.onSurfaceVariant, Modifier.size(iconSize))
            tiles.size == 1 -> LocalSongArtwork(tiles.first(), iconSize, Modifier.fillMaxSize())
            tiles.size < 4 -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                tiles.take(2).forEach { song ->
                    LocalSongArtwork(song, iconSize / 2, Modifier.weight(1f).fillMaxHeight())
                }
            }
            else -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                repeat(2) { row ->
                    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                        repeat(2) { column ->
                            LocalSongArtwork(tiles[row * 2 + column], iconSize / 2,
                                Modifier.weight(1f).fillMaxHeight())
                        }
                    }
                }
            }
        }
    }
}
