package com.rex.rexy.ui.player

import com.rex.rexy.ui.theme.rexyEditorColors
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.data.local.SongListeningSummary
import kotlinx.coroutines.flow.collect
import android.Manifest
import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.RexyDatabase
import com.rex.rexy.data.local.readSongInformation
import com.rex.rexy.data.metadata.*
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import org.json.JSONException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
private fun SongActivity(songKey: String) {
    val context = LocalContext.current.applicationContext
    var summary by remember(songKey) { mutableStateOf<SongListeningSummary?>(null) }
    var status by remember(songKey) { mutableStateOf<String?>("Loading listening activity…") }
    LaunchedEffect(songKey) {
        try {
            RexyDatabase.create(context).playEvents().observeSongActivity(songKey).collect {
                summary = it
                status = null
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            status = "Listening activity unavailable."
        }
    }
    val message = status
    if (message != null) {
        Text(message, style = MaterialTheme.typography.bodySmall)
        return
    }
    val seconds = (summary?.totalListenedMs ?: 0L) / 1000
    val duration = when {
        seconds >= 3600 -> "${seconds / 3600}h ${seconds / 60 % 60}m"
        seconds >= 60 -> "${seconds / 60}m ${seconds % 60}s"
        else -> "${seconds}s"
    }
    val last = listOfNotNull(summary?.lastMeaningfulListenAtMs, summary?.lastMeaningfulStartedAtMs).maxOrNull()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text((summary?.meaningfulPlayCount ?: 0).toString(), style = MaterialTheme.typography.titleLarge)
                Text("Plays", style = MaterialTheme.typography.labelMedium, color = muted)
            }
            Column(Modifier.weight(1f)) {
                Text(duration, style = MaterialTheme.typography.titleLarge)
                Text("Listening time", style = MaterialTheme.typography.labelMedium, color = muted)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Last played", style = MaterialTheme.typography.bodySmall, color = muted)
            Text(last?.let { java.text.DateFormat.getDateInstance().format(java.util.Date(it)) } ?: "Never",
                style = MaterialTheme.typography.bodySmall)
        }
        HorizontalDivider()
    }
}

private enum class InformationPage(val label: String) {
    Details("Song information"), Edit("Edit information"), Find("Find metadata")
}

private sealed interface MetadataSearch {
    data object Loading : MetadataSearch
    data class Results(val recordings: List<MusicBrainzRecording>) : MetadataSearch
    data class Failure(val message: String, val retry: Boolean = false) : MetadataSearch
}

@Composable
internal fun SongInformationSheet(
    song: LocalSong,
    panelTint: State<Color>,
    editable: Boolean,
    onTagsSaved: (LocalSong) -> Unit = {},
    lookup: (suspend (MetadataQuery) -> List<MusicBrainzRecording>)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current.applicationContext
    val repository = remember(context) { MusicMetadataRepository(RexyDatabase.create(context).musicMetadata()) }
    val editor = remember(context) { AudioTagEditor(context) }
    val fields by produceState<List<Pair<String, String>>?>(null, song) {
        value = readSongInformation(context, song)
    }
    val embeddedResult by produceState<Result<Map<String, List<String>>>?>(null, song.uri, song.artworkRevision) {
        value = withContext(Dispatchers.IO) { runCatching { readEmbeddedTags(context, song.uri) } }
    }
    val embedded = embeddedResult?.getOrNull()
    var page by remember { mutableStateOf(InformationPage.Details) }
    var title by remember { mutableStateOf("") }
    var artist by remember { mutableStateOf("") }
    var album by remember { mutableStateOf("") }
    var year by remember { mutableStateOf("") }
    var albumEdited by remember { mutableStateOf(false) }
    var yearEdited by remember { mutableStateOf(false) }
    var expectedFields by remember { mutableStateOf<Map<String, List<String>>?>(null) }
    var selection by remember { mutableStateOf<MusicMetadata?>(null) }
    var findOrigin by remember { mutableStateOf(InformationPage.Details) }
    var searchAttempt by remember { mutableIntStateOf(0) }
    var search by remember { mutableStateOf<MetadataSearch>(MetadataSearch.Loading) }
    var error by remember { mutableStateOf<String?>(null) }
    var savedNotice by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<AudioTagEdit?>(null) }
    val scope = rememberCoroutineScope()
    fun showDetails() {
        error = null
        selection = null
        page = InformationPage.Details
    }
    fun edit(draft: MetadataCorrection? = null) {
        selection = null
        savedNotice = false
        expectedFields = embedded?.let(::editableFields)
        fun tag(name: String) = embedded?.get(name)?.firstOrNull()
        title = draft?.correctedTitle ?: tag("TITLE") ?: song.title.takeIf { knownTag(it, "unknown title") }.orEmpty()
        artist = draft?.correctedArtist ?: tag("ARTIST") ?: song.artist.takeIf { knownTag(it, "unknown artist") }.orEmpty()
        album = draft?.correctedAlbum ?: tag("ALBUM") ?: song.album.takeIf(::usefulAlbum).orEmpty()
        year = tag("DATE")?.takeIf { it.matches(Regex("[0-9]{4}")) }.orEmpty()
        albumEdited = draft?.correctedAlbum != null
        yearEdited = false
        page = InformationPage.Edit
    }
    fun select(match: MusicMetadata) {
        selection = match
        title = match.title
        artist = match.artist
        match.album?.let {
            album = it
            albumEdited = true
            match.releaseYear?.let { date ->
                year = date.toString()
                yearEdited = true
            }
        }
        error = null
        page = InformationPage.Edit
    }
    var consent by remember { mutableStateOf<AudioTagEditor.Result?>(null) }
    fun save(edit: AudioTagEdit, afterConsent: Boolean) {
        error = null
        saving = true
        scope.launch {
            try {
                when (val result = editor.save(song, edit)) {
                    is AudioTagEditor.Result.Saved -> {
                        pending = null
                        showDetails()
                        savedNotice = true
                        onTagsSaved(result.song)
                    }
                    AudioTagEditor.Result.Recovered -> {
                        pending = null
                        showDetails()
                        onTagsSaved(song)
                        error = "Rexy recovered a previous edit. Review the file before saving again."
                    }
                    else -> {
                        if (afterConsent) throw TagEditException("Android still hasn’t granted write access to this file.")
                        pending = edit
                        consent = result
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: TagEditException) {
                pending = null
                error = failure.message
            } catch (_: Exception) {
                pending = null
                error = "Rexy couldn’t save the audio file. Check its storage and try again."
            } finally {
                saving = pending != null
            }
        }
    }
    fun permissionResult(granted: Boolean) {
        val edit = pending ?: return
        pending = null
        if (granted) save(edit, afterConsent = true)
        else {
            saving = false
            error = "Write access was denied. The audio file was kept."
        }
    }
    val writeRequest = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        permissionResult(it.resultCode == Activity.RESULT_OK)
    }
    val legacyPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission(), ::permissionResult)
    LaunchedEffect(consent) {
        val request = consent ?: return@LaunchedEffect
        consent = null
        try {
            when (request) {
                is AudioTagEditor.Result.NeedsConsent -> writeRequest.launch(IntentSenderRequest.Builder(request.sender).build())
                AudioTagEditor.Result.NeedsLegacyConsent -> legacyPermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                else -> Unit
            }
        } catch (_: RuntimeException) {
            permissionResult(false)
        }
    }
    fun find(origin: InformationPage) {
        findOrigin = origin
        error = null
        search = MetadataSearch.Loading
        page = InformationPage.Find
    }
    LaunchedEffect(page, song.uri, searchAttempt) {
        if (page != InformationPage.Find) return@LaunchedEffect
        search = MetadataSearch.Loading
        if (lookup == null && !MusicBrainzHttp.configured) {
            search = MetadataSearch.Failure("MusicBrainz lookup is unavailable in this build.")
            return@LaunchedEffect
        }
        val duration = withContext(Dispatchers.IO) {
            runCatching { actualDuration(context, song.uri) }.getOrDefault(0L)
        }
        if (duration <= 0L) {
            search = MetadataSearch.Failure("Rexy couldn’t read the audio duration.")
            return@LaunchedEffect
        }
        try {
            val query = MetadataQuery(title.trim(), artist.trim(), duration, album.trim().takeIf(::usefulAlbum))
            search = MetadataSearch.Results(lookup?.invoke(query) ?: repository.candidates(query))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IllegalArgumentException) {
            search = MetadataSearch.Failure("Enter a title and artist in Edit information.")
        } catch (failure: Exception) {
            android.util.Log.d("RexyMetadata", "Manual lookup failed: ${failure.javaClass.simpleName}" +
                if (failure is MusicBrainzResponseException) " HTTP ${failure.status}" else "")
            search = when (failure) {
                is MusicBrainzBackoff -> MetadataSearch.Failure("MusicBrainz is busy. A retry will wait for the service.", true)
                is MusicBrainzResponseException -> MetadataSearch.Failure("MusicBrainz couldn’t complete the search.",
                    failure.status == 408 || failure.status in 500..599)
                is SocketTimeoutException -> MetadataSearch.Failure("MusicBrainz took too long to respond.", true)
                is UnknownHostException -> MetadataSearch.Failure("Rexy couldn’t connect to MusicBrainz. Check your connection.", true)
                is IOException, is JSONException -> MetadataSearch.Failure("Rexy couldn’t complete the MusicBrainz search.", true)
                else -> MetadataSearch.Failure("Rexy couldn’t complete the search.")
            }
        }
    }
    fun back(close: () -> Unit) {
        when (page) {
            InformationPage.Details -> close()
            InformationPage.Edit -> showDetails()
            InformationPage.Find -> page = findOrigin
        }
    }

    RexyPlayerSheet(
        page.label, panelTint, onDismiss, dismissEnabled = !saving,
        onRequestDismiss = ::back,
        actions = if (page == InformationPage.Details && !editable) null else { close ->
            RexySheetContent(page, Modifier.fillMaxWidth()) { current ->
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    when (current) {
                        InformationPage.Details -> if (editable) {
                            TextButton(enabled = embeddedResult != null, onClick = {
                                edit()
                                find(InformationPage.Details)
                            }) { Text("Find metadata") }
                            FilledTonalButton(enabled = embeddedResult != null, onClick = { edit() }) {
                                Text("Edit information")
                            }
                        }
                        InformationPage.Find -> {
                            TextButton(onClick = { back(close) }) { Text("Back") }
                            RexySheetContent((search as? MetadataSearch.Failure)?.retry == true) { canRetry ->
                                if (canRetry) {
                                    FilledTonalButton(onClick = {
                                        search = MetadataSearch.Loading
                                        searchAttempt++
                                    }) { Text("Retry") }
                                }
                            }
                        }
                        InformationPage.Edit -> {
                            TextButton(enabled = !saving, onClick = { back(close) }) { Text("Cancel") }
                            Button(onClick = {
                                val changes = AudioTagEdit(title, artist, album.takeIf { albumEdited },
                                    year.takeIf { yearEdited }, selection, expectedFields)
                                save(changes, afterConsent = false)
                            }, enabled = !saving && editable && title.isNotBlank() && artist.isNotBlank()) {
                                Text(if (saving) "Saving…" else "Save changes")
                            }
                        }
                    }
                }
            }
        }
    ) {
        val keyboard = LocalSoftwareKeyboardController.current
        val focus = LocalFocusManager.current
        val detailsScroll = androidx.compose.foundation.lazy.rememberLazyListState()
        val editScroll = rememberScrollState()
        RexySheetContent(page, Modifier.fillMaxWidth()) { current ->
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (current != InformationPage.Find) error?.let { SheetStatus(it, failed = true) }
                when (current) {
                    InformationPage.Details -> {
                        if (savedNotice) SheetStatus("Tags saved to the audio file.")
                        RexySheetContent(fields, Modifier.fillMaxWidth()) { rows ->
                            when {
                                rows == null -> SheetStatus("Reading song information…")
                                rows.isEmpty() -> SheetStatus("Song information is unavailable.")
                                else -> LazyColumn(state = detailsScroll, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    item(key = "activity") { SongActivity(song.stableKey) }
                                    items(rows, key = { it.first }) { (label, value) ->
                                        Column(Modifier.fillMaxWidth()) {
                                            Text(label, style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            if (label == "File name" || label == "Storage location") {
                                                SelectionContainer { Text(value, style = MaterialTheme.typography.bodyMedium) }
                                            } else Text(value, style = MaterialTheme.typography.bodyLarge)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    InformationPage.Edit -> Column(Modifier.verticalScroll(editScroll),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SheetStatus("Changes are saved to the audio file.")
                        SongField("Title", title, !saving) { title = it; selection = null }
                        SongField("Artist", artist, !saving) { artist = it; selection = null }
                        SongField("Album (optional)", album, !saving) {
                            album = it
                            albumEdited = true
                            selection = selection?.copy(album = null, releaseId = null, releaseGroupId = null, releaseYear = null)
                        }
                        SongField("Year (optional)", year, !saving, ImeAction.Done) {
                            year = it
                            yearEdited = true
                            if (selection?.releaseYear?.toString() != it) selection = selection?.copy(releaseYear = null)
                        }
                        TextButton(enabled = !saving && title.isNotBlank() && artist.isNotBlank(), onClick = {
                            focus.clearFocus()
                            keyboard?.hide()
                            find(InformationPage.Edit)
                        }) { Text("Find metadata") }
                        song.correction?.takeIf {
                            it.correctedTitle != title || it.correctedArtist != artist ||
                                (it.correctedAlbum != null && it.correctedAlbum != album)
                        }?.let { draft ->
                            TextButton(onClick = { edit(draft) }, enabled = !saving) { Text("Use previous Rexy edit") }
                        }
                    }
                    InformationPage.Find -> RexySheetContent(search, Modifier.fillMaxWidth()) { state ->
                        when (state) {
                            MetadataSearch.Loading -> Row(
                                Modifier.padding(vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                SheetStatus("Searching MusicBrainz…")
                            }
                            is MetadataSearch.Failure -> SheetStatus(state.message, failed = true)
                            is MetadataSearch.Results -> {
                                val choices = remember(state, album) {
                                    state.recordings.flatMap { recording ->
                                        recording.editChoices(album).map { match -> recording.durationMs to match }
                                    }
                                }
                                if (choices.isEmpty()) SheetStatus("No matches found. Check the title and artist.")
                                else LazyColumn {
                                    item {
                                        Text("Choose a recording to review its details.", Modifier.padding(bottom = 4.dp),
                                            style = MaterialTheme.typography.bodyMedium)
                                    }
                                    items(choices, key = { (_, match) -> "${match.recordingId}:${match.album.orEmpty()}" }) { (duration, match) ->
                                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                            .clickable { select(match) }.padding(horizontal = 8.dp, vertical = 12.dp)) {
                                            Text(match.title, style = MaterialTheme.typography.titleMedium)
                                            Text(listOfNotNull(match.artist, match.album, match.releaseYear?.toString(),
                                                formatPlaybackTime(duration)).joinToString(" · "),
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SongField(label: String, value: String, enabled: Boolean, imeAction: ImeAction = ImeAction.Next, update: (String) -> Unit) {
    OutlinedTextField(value, { if (it.length <= 200 && it.none(Char::isISOControl)) update(it) },
        Modifier.fillMaxWidth(), enabled = enabled, singleLine = true, label = { Text(label) },
        colors = rexyEditorColors(), keyboardOptions = KeyboardOptions(imeAction = imeAction), shape = RoundedCornerShape(22.dp))
}


@Composable
private fun SheetStatus(message: String, failed: Boolean = false) {
    Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium)
}
