package com.rex.rexy.ui.player

import com.rex.rexy.ui.theme.rexyEditorColors
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.style.TextOverflow
import com.rex.rexy.ui.components.LocalSongArtwork
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rex.rexy.R
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.SongMemory
import com.rex.rexy.data.local.SongMemoryStore
import com.rex.rexy.data.local.stableKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

internal data class MomentSelection(val positionMs: Long, val lyric: String? = null)

internal data class SongMemoriesRequest(
    val song: LocalSong,
    val moment: MomentSelection? = null,
    val savedMoment: SongMemory? = null
)

@Composable
internal fun NowPlayingMenu(
    librarySong: LocalSong?,
    onAdd: (LocalSong) -> Unit,
    onInformation: () -> Unit,
    onOpenGroup: (String, String) -> Unit,
    modifier: Modifier,
    panelTint: State<Color>,
    onOpenMemories: () -> Unit,
    onSaveMoment: () -> Unit,
    onRexyConnect: () -> Unit,
    memoryRadioActive: Boolean = false,
    onMemoryRadio: (() -> Unit)? = null
) {
    val artist = remember(librarySong) {
        librarySong?.displayArtist?.takeIf { com.rex.rexy.data.metadata.knownTag(it, "unknown artist") }
    }
    val album = remember(librarySong) {
        librarySong?.takeIf { com.rex.rexy.data.metadata.usefulAlbum(it.displayAlbum) }
    }
    RexyOverflowMenu("Now Playing options", panelTint, modifier) {
        RexyPopupItem(
            "Add to playlist",
            divider = true,
            enabled = librarySong != null,
            leadingIcon = R.drawable.rexy_playlist_add
        ) { librarySong?.let(onAdd) }
        RexyPopupItem("Save moment", leadingIcon = R.drawable.rexy_bookmark, onClick = onSaveMoment)
        RexyPopupItem("Song memories", divider = true, leadingIcon = R.drawable.rexy_library_history, onClick = onOpenMemories)
        if (onMemoryRadio != null) RexyPopupItem(
            if (memoryRadioActive) "Exit Memory Radio" else "Play Memory Radio",
            leadingIcon = R.drawable.rexy_library_history, onClick = onMemoryRadio
        )
        if (librarySong != null) RexyPopupItem(
            "Show in library",
            divider = artist == null && album == null,
            leadingIcon = R.drawable.rexy_library_song
        ) {
            onOpenGroup("local", librarySong.uri.toString())
        }
        if (artist != null) RexyPopupItem("Go to artist", divider = album == null, leadingIcon = R.drawable.rexy_library_artist) {
            onOpenGroup("artistTracks", artist)
        }
        if (album != null) RexyPopupItem("Go to album", divider = true, leadingIcon = R.drawable.rexy_library_album) {
            onOpenGroup("albumTracks", album.displayAlbumKey)
        }
        RexyPopupItem("Song information", divider = true, leadingIcon = R.drawable.rexy_information, onClick = onInformation)
        RexyPopupItem("Rexy Connect", leadingIcon = R.drawable.rexy_link, onClick = onRexyConnect)
    }
}

private data class MemoryEditor(val entry: SongMemory? = null, val moment: MomentSelection? = null)

@Composable
internal fun SongMemoriesSheet(
    request: SongMemoriesRequest,
    panelTint: State<Color>,
    onDismiss: () -> Unit,
    onRelive: (LocalSong, Long) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val song = request.song
    val initialEditor = remember(request) {
        request.savedMoment?.let { MemoryEditor(entry = it) }
            ?: request.moment?.let { MemoryEditor(moment = it) }
    }
    var resolved by remember { mutableStateOf(song.takeIf { request.savedMoment != null }) }
    var loading by remember { mutableStateOf(resolved == null) }
    var editor by remember { mutableStateOf(initialEditor) }
    var deleteEntry by remember { mutableStateOf<SongMemory?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(song) {
        if (request.savedMoment != null) return@LaunchedEffect
        try {
            resolved = SongMemoryStore.resolve(context, song)
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            android.util.Log.w("RexyMemories", "Could not resolve song", failure)
        } finally {
            loading = false
        }
    }

    fun perform(failureMessage: String, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                action()
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Exception) {
                android.util.Log.w("RexyMemories", failureMessage, failure)
                error = failureMessage
            } finally {
                busy = false
            }
        }
    }

    fun closeEditor(close: () -> Unit) {
        if (initialEditor != null) close() else {
            editor = null
            error = null
        }
    }

    val localSong = resolved
    val editing = editor
    val deleting = deleteEntry
    val position = editing?.moment?.positionMs ?: editing?.entry?.playbackPositionMs
    val lyric = editing?.moment?.lyric ?: editing?.entry?.lyricText
    var note by remember(editing) { mutableStateOf(editing?.entry?.text.orEmpty()) }
    val title = when {
        request.savedMoment != null -> "Add a note"
        editing?.entry != null -> if (position == null) "Edit memory" else "Edit moment"
        editing != null -> if (position == null) "Add memory" else "Save moment"
        deleting != null -> if (deleting.playbackPositionMs == null) "Delete memory?" else "Delete moment?"
        else -> "Song memories"
    }

    RexyPlayerSheet(
        title = title,
        panelTint = panelTint,
        onDismiss = onDismiss,
        dismissEnabled = !busy,
        onRequestDismiss = { close ->
            when {
                editing != null -> closeEditor(close)
                deleting != null -> { deleteEntry = null; error = null }
                else -> close()
            }
        },
        actions = { close ->
            when {
                localSong == null -> TextButton(onClick = close) { Text("Close") }
                editing != null -> {
                    TextButton(enabled = !busy, onClick = { closeEditor(close) }) { Text("Cancel") }
                    Button(enabled = !busy && (position != null || note.isNotBlank()), onClick = {
                        perform("Could not save the entry.") {
                            val entry = editing.entry
                            if (entry == null) SongMemoryStore.add(context, localSong, note, position, lyric)
                            else SongMemoryStore.edit(context, entry, note)
                            if (entry == null) {
                                val message = if (position != null) "Moment saved" else "Memory saved"
                                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                            }
                            closeEditor(close)
                        }
                    }) { Text(if (editing.entry == null && position != null) "Save moment" else "Save") }
                }
                deleting != null -> {
                    TextButton(enabled = !busy, onClick = { deleteEntry = null; error = null }) { Text("Cancel") }
                    Button(
                        enabled = !busy,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        onClick = {
                            perform("Could not delete the entry.") {
                                SongMemoryStore.delete(context, deleting)
                                deleteEntry = null
                            }
                        }
                    ) { Text("Delete") }
                }
                else -> {
                    TextButton(enabled = !busy, onClick = close) { Text("Close") }
                    Button(enabled = !busy, onClick = { error = null; editor = MemoryEditor() }) { Text("Add memory") }
                }
            }
        }
    ) { close ->
        when {
            localSong == null -> Text(if (loading) "Finding song…" else "This song is unavailable in your library.")
            editing != null -> Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MemorySongHeader(localSong)
                position?.let {
                    Text(formatPlaybackTime(it), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                }
                lyric?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                OutlinedTextField(
                    colors = rexyEditorColors(),
                    value = note,
                    onValueChange = { if (it.length <= SongMemoryStore.MAX_TEXT) note = it },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy,
                    label = { Text(if (position == null) "Personal note" else "Personal note (optional)") },
                    shape = RoundedCornerShape(16.dp),
                    minLines = 2,
                    maxLines = 5
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
            deleting != null -> {
                Text("This removes the saved entry from this song.")
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
            else -> {
                val entriesFlow = remember(localSong) { SongMemoryStore.observe(context, localSong.stableKey) }
                val entries by entriesFlow.collectAsState(initial = null)
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 440.dp)) {
                    item("song") { MemorySongHeader(localSong) }
                    error?.let { message ->
                        item("error") { Text(message, Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.error) }
                    }
                    val current = entries
                    when {
                        current == null -> item("loading") { CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp)) }
                        current.isEmpty() -> item("empty") {
                            Text(
                                "No memories or moments yet.",
                                Modifier.padding(vertical = 16.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        else -> items(current, key = { it.id }) { entry ->
                            MemoryRow(
                                entry, busy,
                                onEdit = { error = null; editor = MemoryEditor(entry = entry) },
                                onDelete = { error = null; deleteEntry = entry },
                                onRelive = {
                                    val savedPosition = entry.playbackPositionMs ?: return@MemoryRow
                                    perform("This song is unavailable for playback.") {
                                        val track = SongMemoryStore.resolveForPlayback(context, entry)
                                            ?: error("Missing song")
                                        onRelive(track, savedPosition)
                                        close()
                                    }
                                }
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MemorySongHeader(song: LocalSong) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        LocalSongArtwork(
            song = song,
            iconSize = 22.dp,
            modifier = Modifier.size(52.dp).clip(RoundedCornerShape(12.dp))
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(song.displayTitle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song.displayArtist, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun MemoryRow(
    entry: SongMemory,
    busy: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onRelive: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val date = remember(entry.createdAtMs) { DateFormat.getDateTimeInstance().format(Date(entry.createdAtMs)) }
    Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        entry.playbackPositionMs?.let {
            Text(formatPlaybackTime(it), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        }
        entry.lyricText?.let { Text(it, color = colors.onSurfaceVariant) }
        if (entry.text.isNotEmpty()) Text(entry.text)
        Text(date, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        FlowRow(verticalArrangement = Arrangement.Center) {
            if (entry.playbackPositionMs != null) TextButton(enabled = !busy, onClick = onRelive) { Text("Relive") }
            TextButton(enabled = !busy, onClick = onEdit) { Text("Edit") }
            TextButton(enabled = !busy, onClick = onDelete) { Text("Delete") }
        }
    }
}
