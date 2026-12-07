package com.rex.rexy.feature.library

import com.rex.rexy.ui.navigation.LocalRexyBottomClearance
import androidx.compose.foundation.background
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
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.PlaylistStore
import com.rex.rexy.data.local.PlaylistSummary
import com.rex.rexy.data.local.PlaylistTrack
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.ui.components.LocalSongArtwork
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun PlaylistsPage(
    playlists: List<PlaylistSummary>,
    onBack: () -> Unit,
    onOpen: (String) -> Unit
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var creating by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = LocalRexyBottomClearance.current)
    ) {
        item {
            PlaylistBack(onBack)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Playlists", style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = { creating = true }, enabled = !busy) { Text("+ New") }
            }
            Spacer(Modifier.height(12.dp))
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (playlists.isEmpty()) {
                Text("Create a playlist to collect your favorite songs together.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        items(playlists, key = { it.id }) { playlist ->
            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .clickable { onOpen(playlist.id) }.padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(Modifier.size(52.dp).clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                    LibraryGlyph("playlist", MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Column(Modifier.weight(1f)) {
                    Text(playlist.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(libraryCount(playlist.songCount, "song"), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                LibraryGlyph("chevron", MaterialTheme.colorScheme.onSurfaceVariant, Modifier.size(18.dp))
            }
        }
    }
    if (creating) {
        PlaylistNameDialog("New playlist", "", busy, { creating = false }) { name ->
            busy = true
            scope.launch {
                try {
                    PlaylistStore.create(context, name)
                    creating = false
                    error = null
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { error = "Couldn't create playlist. Please try again."; creating = false }
                finally { busy = false }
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
    onPlayCollection: (List<LocalSong>) -> Unit
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val flow = remember(context, playlistId) { PlaylistStore.observeTracks(context, playlistId) }
    val tracks by flow.collectAsState(initial = emptyList<PlaylistTrack>())
    val libraryByKey = remember(library) { library.associateBy { it.stableKey } }
    val playable = remember(tracks, libraryByKey) { tracks.mapNotNull { libraryByKey[it.songKey] } }
    var dialog by rememberSaveable(playlistId) { mutableStateOf("") }
    var removeKey by rememberSaveable(playlistId) { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun perform(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { action(); error = null }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = "Couldn't save changes. Please try again." }
            finally { busy = false; dialog = ""; removeKey = null }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = LocalRexyBottomClearance.current)
    ) {
        item {
            PlaylistBack(onBack)
            Text(playlist?.name ?: "Playlist", style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(6.dp))
            Text(libraryCount(tracks.size, "song") + if (tracks.size != playable.size) " · ${tracks.size - playable.size} unavailable" else "",
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            if (playlist != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onPlayCollection(playable) }, enabled = playable.isNotEmpty()) { Text("Play all") }
                    OutlinedButton(onClick = { dialog = "add" }, enabled = !busy && library.isNotEmpty()) { Text("Add songs") }
                    Box {
                        var menu by remember { mutableStateOf(false) }
                        TextButton(onClick = { menu = true }, enabled = !busy) { Text("⋯") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Rename") }, onClick = { menu = false; dialog = "rename" })
                            DropdownMenuItem(text = { Text("Delete playlist") }, onClick = { menu = false; dialog = "delete" })
                        }
                    }
                }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (libraryStatus != null) Text(libraryStatus, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (tracks.isEmpty()) Text("Add songs to start this playlist.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
        }
        items(tracks, key = { it.songKey }) { track ->
            val song = libraryByKey[track.songKey]
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                    .clickable(enabled = song != null) { song?.let { onSongSelected(it, playable) } },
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
                        Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                        Text(track.artist + if (song == null) " · Unavailable" else "", maxLines = 1,
                            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                TextButton(onClick = { removeKey = track.songKey }, enabled = !busy) { Text("Remove") }
            }
        }
    }
    if (dialog == "add") {
        PlaylistSongPicker(library, tracks.map { it.songKey }.toSet(), busy,
            onDismiss = { dialog = "" }, onAdd = { songs -> perform { PlaylistStore.add(context, playlistId, songs) } })
    }
    if (dialog == "rename" && playlist != null) {
        PlaylistNameDialog("Rename playlist", playlist.name, busy, { dialog = "" }) { name ->
            perform { PlaylistStore.rename(context, playlistId, name) }
        }
    }
    if (dialog == "delete" && playlist != null) {
        AlertDialog(onDismissRequest = { if (!busy) dialog = "" },
            title = { Text("Delete playlist?") },
            text = { Text("This removes the playlist, not your music files.") },
            confirmButton = { TextButton(enabled = !busy, onClick = { perform { PlaylistStore.delete(context, playlistId); onBack() } }) { Text("Delete") } },
            dismissButton = { TextButton(enabled = !busy, onClick = { dialog = "" }) { Text("Cancel") } })
    }
    removeKey?.let { key ->
        AlertDialog(onDismissRequest = { if (!busy) removeKey = null },
            title = { Text("Remove from playlist?") },
            text = { Text(tracks.firstOrNull { it.songKey == key }?.title.orEmpty()) },
            confirmButton = { TextButton(enabled = !busy, onClick = { perform { PlaylistStore.remove(context, playlistId, key) } }) { Text("Remove") } },
            dismissButton = { TextButton(enabled = !busy, onClick = { removeKey = null }) { Text("Cancel") } })
    }
}

@Composable
private fun PlaylistBack(onBack: () -> Unit) {
    TextButton(onClick = onBack, contentPadding = PaddingValues(0.dp)) { Text("← Back") }
}

@Composable
private fun PlaylistNameDialog(title: String, initial: String, busy: Boolean, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() }, title = { Text(title) },
        text = { OutlinedTextField(value = name, onValueChange = { if (it.length <= 80) name = it },
            label = { Text("Name") }, singleLine = true, enabled = !busy) },
        confirmButton = { TextButton(onClick = { onSave(name.trim()) }, enabled = !busy && name.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("Cancel") } })
}

@Composable
private fun PlaylistSongPicker(library: List<LocalSong>, existing: Set<String>, busy: Boolean,
    onDismiss: () -> Unit, onAdd: (List<LocalSong>) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    val candidates = remember(library, existing) { library.distinctBy { it.stableKey }.filterNot { it.stableKey in existing } }
    val visible = remember(candidates, query) { candidates.filter { it.title.contains(query.trim(), true) || it.artist.contains(query.trim(), true) } }
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() }, title = { Text("Add songs") },
        text = {
            Column(Modifier.fillMaxWidth()) {
                OutlinedTextField(value = query, onValueChange = { query = it }, label = { Text("Search songs") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = !busy)
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 300.dp)) {
                    if (visible.isEmpty()) item { Text(if (candidates.isEmpty()) "No more songs to add." else "No matching songs.") }
                    items(visible, key = { it.stableKey }) { song ->
                        val key = song.stableKey
                        val toggle = { selected = if (key in selected) selected - key else selected + key }
                        Row(Modifier.fillMaxWidth().clickable(enabled = !busy) { toggle() }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(song.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                            }
                            Checkbox(checked = key in selected, onCheckedChange = null, enabled = !busy, modifier = Modifier.padding(10.dp))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(enabled = selected.isNotEmpty() && !busy,
            onClick = { onAdd(candidates.filter { it.stableKey in selected }) }) { Text("Add (${selected.size})") } },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("Cancel") } })
}
