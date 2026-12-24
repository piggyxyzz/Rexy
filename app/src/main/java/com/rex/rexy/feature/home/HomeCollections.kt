package com.rex.rexy.feature.home

import com.rex.rexy.ui.theme.raisedSurface
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rex.rexy.R
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.PlaylistStore
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.feature.library.LibraryRoute
import com.rex.rexy.feature.library.PlaylistCover
import com.rex.rexy.feature.library.LibrarySession
import com.rex.rexy.ui.components.ArtistPortrait
import com.rex.rexy.ui.components.LocalSongArtwork
import com.rex.rexy.ui.player.RexyPlayerSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import org.json.JSONArray

internal fun Modifier.homeClick(label: String? = null, action: () -> Unit) = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale = animateFloatAsState(if (pressed) .96f else 1f, spring(stiffness = 600f), label = "Home press")
    graphicsLayer { scaleX = scale.value; scaleY = scale.value }
        .clickable(source, null, role = Role.Button, onClickLabel = label, onClick = action)
}

internal data class HomeShortcut(
    val route: LibraryRoute,
    val title: String,
    val kind: String,
    val songs: List<LocalSong> = emptyList(),
    val icon: Int = 0
) {
    val id = route.stateKey
}

private val destinations = listOf(
    HomeShortcut(LibraryRoute("favorites"), "Favorites", "Library", icon = R.drawable.rexy_library_heart),
    HomeShortcut(LibraryRoute("added"), "Recently Added", "Home", icon = R.drawable.rexy_library_history),
    HomeShortcut(LibraryRoute("playlists"), "Playlists", "Library", icon = R.drawable.rexy_library_playlist),
    HomeShortcut(LibraryRoute("albums"), "Albums", "Library", icon = R.drawable.rexy_library_album),
    HomeShortcut(LibraryRoute("artists"), "Artists", "Library", icon = R.drawable.rexy_library_artist),
    HomeShortcut(LibraryRoute("history"), "History", "Library", icon = R.drawable.rexy_library_history),
    HomeShortcut(LibraryRoute("local"), "Local Music", "Library", icon = R.drawable.baseline_library_music_24)
)

internal class HomeShortcutCatalog(
    val shelf: List<HomeShortcut>,
    val all: Map<String, HomeShortcut>,
    val categories: Map<ShortcutCategory, List<HomeShortcut>>
)

internal const val MAX_HOME_SHORTCUTS = 6

private enum class Panel { Manage, Browse }

internal enum class ShortcutCategory(val label: String) {
    Library("Library"), Playlists("Playlists"), Albums("Albums"), Artists("Artists")
}

@Composable
internal fun rememberHomeShortcuts(library: List<LocalSong>, session: LibrarySession): HomeShortcutsState {
    val context = LocalContext.current.applicationContext
    val prefs = remember { context.getSharedPreferences("home_shortcuts", 0) }
    var selected by remember { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(prefs) {
        selected = withContext(Dispatchers.IO) {
            val saved = prefs.getString("pins", null)?.let { JSONArray(it) }
            if (saved == null) destinations.take(4).map { it.id }
            else List(saved.length()) { saved.getString(it) }.distinct().take(MAX_HOME_SHORTCUTS)
        }
    }
    val groups = session.groups?.takeIf { it.source == library }
    val summaries = session.playlists
    val catalog by produceState<HomeShortcutCatalog?>(null, library, groups, summaries) {
        if (summaries == null || (groups == null && library.isNotEmpty())) return@produceState
        val songs = withContext(Dispatchers.Default) { library.associateBy { it.stableKey } }
        PlaylistStore.observeCoverTracks(context).map { tracks ->
            val covers = tracks.groupBy { it.playlistId }
            val playlists = summaries.map { list ->
                HomeShortcut(LibraryRoute("playlistTracks", list.id), list.name, "Playlist",
                    covers[list.id].orEmpty().mapNotNull { songs[it.songKey] })
            }
            val albums = groups?.albums.orEmpty().map {
                HomeShortcut(LibraryRoute("albumTracks", it.key), it.title, "Album", it.songs)
            }
            val shelf = buildList {
                for (i in 0 until maxOf(albums.size, playlists.size)) {
                    albums.getOrNull(i)?.let { add(it) }
                    playlists.getOrNull(i)?.let { add(it) }
                }
            }
            val artists = groups?.artists.orEmpty().map {
                HomeShortcut(LibraryRoute("artistTracks", it.key), it.title, "Artist", it.songs)
            }
            val byTitle = compareBy<HomeShortcut, String>(String.CASE_INSENSITIVE_ORDER) { it.title }
            val categories = mapOf(
                ShortcutCategory.Library to destinations,
                ShortcutCategory.Playlists to playlists.sortedWith(byTitle),
                ShortcutCategory.Albums to albums.sortedWith(byTitle),
                ShortcutCategory.Artists to artists.sortedWith(byTitle)
            )
            HomeShortcutCatalog(shelf, categories.values.flatten().associateBy { it.id }, categories)
        }.flowOn(Dispatchers.Default).collect { value = it }
    }
    return HomeShortcutsState(catalog, selected) { next ->
        val pins = next.distinct().take(MAX_HOME_SHORTCUTS)
        selected = pins
        prefs.edit().putString("pins", JSONArray(pins).toString()).apply()
    }
}

internal class HomeShortcutsState(
    val catalog: HomeShortcutCatalog?,
    val selected: List<String>?,
    val save: (List<String>) -> Unit
)

@Composable
internal fun HomeCollections(
    shortcuts: HomeShortcutsState,
    width: Dp,
    onLibrary: (LibraryRoute) -> Unit,
    loading: Boolean,
    onAdded: () -> Unit
) {
    val ready = shortcuts.catalog ?: return
    val shelf = ready.shelf
    val all = ready.all
    val selected = shortcuts.selected ?: return
    val pins = selected.mapNotNull(all::get)
    var panel by remember { mutableStateOf<Panel?>(null) }
    fun open(item: HomeShortcut) {
        if (item.route.page == "added") onAdded() else onLibrary(item.route)
    }
    Column(Modifier.padding(top = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            HomeSectionTitle("Pinned")
            Spacer(Modifier.weight(1f))
            TextButton({ panel = Panel.Manage }, enabled = !loading) {
                Text(if (pins.isEmpty()) "Add" else "Edit", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            pins.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    pair.forEach { pin ->
                        Row(Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.raisedSurface)
                            .homeClick { open(pin) }.padding(6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            ShortcutArt(pin, 42.dp)
                            Spacer(Modifier.width(9.dp))
                            Caption(pin.title)
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        if (shelf.isNotEmpty()) {
            Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { HomeSectionTitle("Albums & Playlists") }
                TextButton({ panel = Panel.Browse }) { Text("See all", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                items(shelf, key = { it.id }) { item ->
                    Column(Modifier.width(width).homeClick { open(item) }) {
                        ShortcutArt(item, width)
                        Spacer(Modifier.height(7.dp))
                        Caption(item.title)
                        Text(item.kind, style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
    when (panel) {
        Panel.Manage -> HomeShortcutSheet(ready, pins, shortcuts.save, onDismiss = { panel = null })
        Panel.Browse -> RexyPlayerSheet("Albums & Playlists", rememberUpdatedState(MaterialTheme.colorScheme.surface),
            onDismiss = { panel = null }) { close ->
            LazyColumn {
                items(shelf, key = { it.id }) { item ->
                    Row(
                        Modifier.fillMaxWidth().animateItem().clickable {
                            open(item)
                            close()
                        }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ShortcutArt(item, 42.dp)
                        Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                            Caption(item.title)
                            Text(item.kind, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
        null -> Unit
    }
}

@Composable
private fun Caption(title: String) {
    Text(title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun ShortcutArt(item: HomeShortcut, side: Dp) {
    val modifier = Modifier.size(side).clip(RoundedCornerShape(if (side < 60.dp) 9.dp else 16.dp))
    when (item.route.page) {
        "playlistTracks" -> PlaylistCover(item.songs, modifier, 22.dp)
        "artistTracks" -> ArtistPortrait(item.title, item.songs, 22.dp, modifier)
        "albumTracks" -> LocalSongArtwork(item.songs.first(), 24.dp, modifier)
        else -> Box(modifier.background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
            Icon(painterResource(item.icon), null, Modifier.size(21.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
        }
    }
}
