package com.rex.rexy.feature.search

import com.rex.rexy.ui.app.MusicAccessPrompt
import com.rex.rexy.ui.navigation.LocalRexyBottomClearance
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.runtime.key
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rex.rexy.R
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.feature.library.LocalSongRow
import com.rex.rexy.ui.components.ArtistPortrait
import com.rex.rexy.ui.components.LocalSongArtwork
import com.rex.rexy.ui.components.RexySearchField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val PREFS = "rexy_search"
private const val KEY_RECENT = "recent"
private const val MAX_RECENT = 8
private const val DEVELOPER_COMMAND = "/developer"

private fun String.isBackgroundCommand() = trim().equals("/enable ads", ignoreCase = true)
private const val UNKNOWN_ARTIST = "Unknown artist"
private const val UNKNOWN_ALBUM = "Unknown album"

internal data class ArtistEntry(
    val name: String,
    val songs: List<LocalSong>
) {
    val songCount get() = songs.size
    val cover get() = songs.first()
}

internal data class AlbumEntry(
    val title: String,
    val artist: String,
    val cover: LocalSong
)

internal data class SearchMatches(
    val library: List<LocalSong>,
    val term: String,
    val songs: List<LocalSong>,
    val artists: List<ArtistEntry>
) {
    val isEmpty get() = songs.isEmpty() && artists.isEmpty()
}

internal data class SearchBrowse(
    val library: List<LocalSong>,
    val artists: List<ArtistEntry>,
    val albums: List<AlbumEntry>
)

internal class SearchSession {
    var matches by mutableStateOf<SearchMatches?>(null)
    var browse by mutableStateOf<SearchBrowse?>(null)
}

private data class SearchContentState(
    val page: String,
    val term: String,
    val matches: List<LocalSong>,
    val artistMatches: List<ArtistEntry>
)

private fun loadRecent(context: Context): List<String> =
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .getString(KEY_RECENT, "")
        .orEmpty()
        .split('\n')
        .filter { it.isNotBlank() }

private fun saveRecent(context: Context, items: List<String>) {
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .edit()
        .putString(KEY_RECENT, items.joinToString("\n"))
        .apply()
}

// Lower is better. Null means no match.
private fun scoreOf(song: LocalSong, term: String): Int? {
    val title = song.displayTitle.lowercase()
    val artist = song.displayArtist.lowercase()
    val album = song.displayAlbum.lowercase()

    return when {
        title.startsWith(term) -> 0
        artist.startsWith(term) -> 1
        title.contains(term) -> 2
        artist.contains(term) -> 3
        album.contains(term) -> 4
        else -> null
    }
}

private fun artistEntries(songs: List<LocalSong>): List<ArtistEntry> =
    songs
        .filter { it.displayArtist != UNKNOWN_ARTIST }
        .groupBy { it.displayArtist }
        .map { (name, list) ->
            ArtistEntry(name, list)
        }
        .sortedByDescending { it.songCount }

private fun albumEntries(songs: List<LocalSong>): List<AlbumEntry> =
    songs
        .filter { it.displayAlbum != UNKNOWN_ALBUM }
        .groupBy { it.displayAlbumKey }
        .values
        .map { list ->
            AlbumEntry(
                title = list.first().displayAlbum,
                artist = list.first().displayArtist,
                cover = list.first()
            )
        }
        .sortedBy { it.title.lowercase() }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SearchScreen(
    songs: List<LocalSong>,
    permissionGranted: Boolean,
    isLoading: Boolean,
    hasError: Boolean,
    onRequestMusicPermission: () -> Unit,
    query: String,
    onQueryChange: (String) -> Unit,
    onSongSelected: (LocalSong, List<LocalSong>) -> Unit,
    active: Boolean = true,
    session: SearchSession = remember { SearchSession() },
    onRetryLibrary: (() -> Unit)? = null,
    readPlaybackLibrary: () -> List<LocalSong> = { songs }
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val dismissSearch: () -> Unit = {
        focusManager.clearFocus()
        keyboard?.hide()
    }
    val latestDismissSearch by rememberUpdatedState(dismissSearch)
    val latestQuery by rememberUpdatedState(query.trim())
    val latestActive by rememberUpdatedState(active)
    val latestPermission by rememberUpdatedState(permissionGranted)
    val latestLibraryReader by rememberUpdatedState(readPlaybackLibrary)
    val latestSongSelected by rememberUpdatedState(onSongSelected)
    val playbackScope = rememberCoroutineScope()
    var playbackRequest by remember { mutableStateOf<Job?>(null) }
    var searchBounds by remember { mutableStateOf(Rect.Zero) }
    var screenOrigin by remember { mutableStateOf(Offset.Zero) }

    var recent by remember {
        mutableStateOf(loadRecent(context))
    }

    // The note is a transient search state, never a saved search or an unlock.
    var developerNoteRequested by remember { mutableStateOf(false) }
    val changeQuery: (String) -> Unit = { value ->
        developerNoteRequested = false
        onQueryChange(value)
    }

    // Let the system dismiss the IME before Search handles Back.
    BackHandler(enabled = active && query.isNotEmpty() && !WindowInsets.isImeVisible) {
        dismissSearch()
        changeQuery("")
    }

    val commitSearch: (String) -> Unit = { raw ->
        val term = raw.trim()

        if (term.length >= 2 && !term.isBackgroundCommand()) {
            recent = (
                    listOf(term) +
                            recent.filterNot { it.equals(term, true) }
                    ).take(MAX_RECENT)

            saveRecent(context, recent)
        }
    }
    val latestCommitSearch by rememberUpdatedState(commitSearch)

    fun playResults(term: String, results: List<LocalSong>, selected: LocalSong? = null) {
        if (!latestActive || !latestPermission || latestQuery != term) return
        playbackRequest?.cancel()
        val library = latestLibraryReader()
        if (library.isEmpty()) return
        playbackRequest = playbackScope.launch {
            val (song, queue) = withContext(Dispatchers.Default) {
                resolveSearchPlayback(results, library, selected) { ensureActive() }
            } ?: return@launch
            if (latestActive && latestPermission && latestQuery == term && latestLibraryReader() === library) {
                latestDismissSearch()
                latestCommitSearch(term)
                latestSongSelected(song, queue)
            }
        }
    }

    val term = query.trim()

    val searchMatches = session.matches?.takeIf { term.isNotEmpty() }
    LaunchedEffect(songs, term, active, permissionGranted) {
        if (!active || !permissionGranted) return@LaunchedEffect
        if (term.isEmpty()) {
            session.matches = null
            return@LaunchedEffect
        }
        if ((searchMatches?.term == term && searchMatches.library == songs) || songs.isEmpty()) return@LaunchedEffect
        session.matches = withContext(Dispatchers.Default) {
            val lower = term.lowercase()
            val matches = songs.mapNotNull { song ->
                ensureActive()
                scoreOf(song, lower)?.let { song to it }
            }.sortedWith(compareBy({ it.second }, { it.first.displayTitle.lowercase() }))
                .map { it.first }

            ensureActive()
            val artists = artistEntries(songs.filter {
                ensureActive()
                it.displayArtist.contains(term, ignoreCase = true)
            }).filterNot { it.name.equals(term, ignoreCase = true) }.take(10)

            SearchMatches(songs, term, matches, artists)
        }
    }

    val browse = session.browse
    LaunchedEffect(songs, term.isEmpty(), active, permissionGranted) {
        if (!active || !permissionGranted || term.isNotEmpty() || browse?.library == songs || songs.isEmpty()) return@LaunchedEffect
        session.browse = withContext(Dispatchers.Default) {
            val artists = artistEntries(songs).take(12)
            ensureActive()
            SearchBrowse(songs, artists, albumEntries(songs).take(12))
        }
    }

    // Defer the command until results can confirm that no library item matches.
    val currentMatches = searchMatches?.takeIf { it.term == term && it.library == songs }
    val browseScroll = rememberScrollState()
    val resultsScroll = key(searchMatches?.term ?: term) { rememberLazyListState() }
    val showDeveloperNote = developerNoteRequested && term == DEVELOPER_COMMAND &&
        currentMatches?.isEmpty == true
    LaunchedEffect(developerNoteRequested, currentMatches, term) {
        if (developerNoteRequested && term == DEVELOPER_COMMAND && currentMatches?.isEmpty == false) {
            developerNoteRequested = false
            commitSearch(term)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .onGloballyPositioned { screenOrigin = it.positionInRoot() }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
                    if (!searchBounds.contains(screenOrigin + down.position)) {
                        var isTap = true
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Final)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (event.changes.count { it.pressed } > 1 ||
                                (change.position - down.position).getDistance() > viewConfiguration.touchSlop
                            ) isTap = false
                            if (!change.pressed && isTap) latestDismissSearch()
                        } while (change.pressed)
                    }
                }
            }
    ) {
        Spacer(Modifier.height(12.dp))

        Column(Modifier.padding(horizontal = 20.dp)) {
            Text(
                text = "Search",
                style = MaterialTheme.typography.headlineSmall,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )

            Spacer(Modifier.height(16.dp))

            RexySearchField(
                query = query,
                onQueryChange = changeQuery,
                placeholder = "Songs, artists, or albums",
                modifier = Modifier.onGloballyPositioned { searchBounds = it.boundsInRoot() },
                showCancel = true,
                onSearch = submit@{
                    if (query.isBackgroundCommand()) {
                        changeQuery("")
                        activity?.moveTaskToBack(true)
                        return@submit
                    }
                    if (term == DEVELOPER_COMMAND && currentMatches?.isEmpty != false) {
                        developerNoteRequested = true
                    } else {
                        developerNoteRequested = false
                        commitSearch(query)
                    }
                    dismissSearch()
                }
            )
        }

        Spacer(Modifier.height(20.dp))

        val page = when {
            showDeveloperNote -> "developerNote"
            !permissionGranted -> "permission"
            isLoading -> "loading"
            hasError -> "error"
            songs.isEmpty() -> "empty"
            term.isEmpty() || (searchMatches == null && browse != null) -> "browse"
            searchMatches == null -> "pending"
            searchMatches.isEmpty -> "noResults"
            else -> "results"
        }

        AnimatedContent(
            targetState = SearchContentState(
                page = page,
                term = searchMatches?.term ?: term,
                matches = searchMatches?.songs.orEmpty(),
                artistMatches = searchMatches?.artists.orEmpty()
            ),
            contentKey = { if (it.page == "pending") "results" else it.page },
            modifier = Modifier.weight(1f).fillMaxWidth(),
            transitionSpec = {
                val fromBrowse = initialState.page == "browse"
                val toBrowse = targetState.page == "browse"
                val fromResults = initialState.page in listOf("results", "noResults", "pending")
                val toResults = targetState.page in listOf("results", "noResults", "pending")

                if ((fromBrowse && toResults) || (fromResults && toBrowse)) {
                    val direction = if (toBrowse) -1 else 1
                    (slideInHorizontally(
                        initialOffsetX = { direction * it / 18 },
                        animationSpec = tween(260)
                    ) + fadeIn(tween(230))) togetherWith
                            (slideOutHorizontally(
                                targetOffsetX = { -direction * it / 18 },
                                animationSpec = tween(220)
                            ) + fadeOut(tween(190)))
                } else {
                    fadeIn(tween(230)) togetherWith fadeOut(tween(190))
                }
            },
            label = "Search content transition"
        ) { displayed ->
            val term = displayed.term
            val matches = displayed.matches
            val artistMatches = displayed.artistMatches

            when (displayed.page) {
                "pending" -> Unit

                "developerNote" -> DeveloperNote()

                "permission" -> MusicAccessPrompt(
                    "Searching for the inaccessible.",
                    onRequestMusicPermission,
                    Modifier.padding(horizontal = 20.dp).padding(bottom = LocalRexyBottomClearance.current)
                )

                "loading" -> {
                    Column(Modifier.padding(horizontal = 20.dp)) {
                        CircularProgressIndicator()
                    }
                }

                "error" -> {
                    Column(Modifier.padding(horizontal = 20.dp)) {
                        Text(
                            text = "Unable to read your music library.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (onRetryLibrary != null) {
                            TextButton(onClick = onRetryLibrary, enabled = active && hasError) {
                                Text("Try again")
                            }
                        }
                    }
                }

                "empty" -> {
                    Text(
                        text = "No local music found.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                }

                "browse" -> {
                    BrowseContent(
                        scroll = browseScroll,
                        recent = recent,
                        artists = browse?.artists.orEmpty(),
                        albums = browse?.albums.orEmpty(),
                        onRecentSelected = {
                            dismissSearch()
                            changeQuery(it)
                        },
                        onRecentRemoved = { item ->
                            recent = recent.filterNot { it == item }
                            saveRecent(context, recent)
                        },
                        onClearRecent = {
                            recent = emptyList()
                            saveRecent(context, recent)
                        },
                        onArtistSelected = {
                            dismissSearch()
                            changeQuery(it)
                            commitSearch(it)
                        },
                        onAlbumSelected = {
                            dismissSearch()
                            changeQuery(it)
                            commitSearch(it)
                        }
                    )
                }

                "noResults" -> {
                    Column(
                        modifier = Modifier.padding(horizontal = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "No results for “$term”",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        Text(
                            text = "Try a song, artist, or album name.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                else -> {
                    val canPlay = active && permissionGranted && !hasError &&
                        displayed.term == latestQuery && readPlaybackLibrary().isNotEmpty()
                    LazyColumn(
                        state = resultsScroll,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 20.dp,
                            end = 20.dp,
                            bottom = LocalRexyBottomClearance.current
                        )
                    ) {
                        if (artistMatches.isNotEmpty()) {
                            item(key = "artists-header") {
                                SectionTitle("Artists")
                                Spacer(Modifier.height(12.dp))
                            }

                            item(key = "artists-row") {
                                LazyRow(
                                    horizontalArrangement =
                                        Arrangement.spacedBy(14.dp)
                                ) {
                                    items(
                                        artistMatches,
                                        key = { it.name }
                                    ) { artist ->
                                        ArtistBubble(
                                            artist = artist,
                                            showCount = true,
                                            onClick = {
                                                if (!latestActive || latestQuery != displayed.term) return@ArtistBubble
                                                dismissSearch()
                                                changeQuery(artist.name)
                                                commitSearch(artist.name)
                                            }
                                        )
                                    }
                                }

                                Spacer(Modifier.height(24.dp))
                            }
                        }

                        item(key = "songs-header") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement =
                                    Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                SectionTitle(
                                    "Songs · ${matches.size}"
                                )

                                Text(
                                    text = "Play all",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(
                                            MaterialTheme.colorScheme
                                                .onSurface.copy(alpha = 0.045f)
                                        )
                                        .clickable(enabled = matches.isNotEmpty() && canPlay) {
                                            playResults(displayed.term, matches)
                                        }
                                        .padding(
                                            horizontal = 12.dp,
                                            vertical = 8.dp
                                        )
                                )
                            }

                            Spacer(Modifier.height(4.dp))
                        }

                        items(matches, key = { it.uri.toString() }) { song ->
                            LocalSongRow(
                                song = song,
                                enabled = canPlay,
                                onClick = { playResults(displayed.term, matches, song) }
                            )
                        }
                    }
                }
            }
        }
    }
}

internal fun resolveSearchPlayback(
    results: List<LocalSong>,
    library: List<LocalSong>,
    selected: LocalSong?,
    checkActive: () -> Unit = {}
): Pair<LocalSong, List<LocalSong>>? {
    val displayedByUri = results.associateBy {
        checkActive()
        it.uri
    }
    val available = library.asSequence().filter {
        checkActive()
        val displayed = displayedByUri[it.uri]
        displayed != null && displayed.stableKey == it.stableKey
    }.associateBy { it.uri }
    val queue = results.mapNotNull {
        checkActive()
        available[it.uri]
    }
    val start = if (selected == null) queue.firstOrNull()
    else available[selected.uri]?.takeIf { it.stableKey == selected.stableKey }
    return start?.let { it to queue }
}

@Composable
private fun DeveloperNote() {
    val colors = MaterialTheme.colorScheme
    var showReply by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        delay(16000L)
        showReply = true
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 8.dp, bottom = LocalRexyBottomClearance.current),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "FROM THE DEVELOPER",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = colors.onSurfaceVariant
        )
        Text(
            text = "Hey, you actually found this. I started building Rexy because I couldn't find an offline music player that felt clean, fast, and ad-free. Somewhere along the way, things escalated.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurface
        )
        Text(
            text = "No corporate meetings. Just one guy, a laptop, and an unreasonable amount of stubbornness.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurface
        )
        Text(
            text = "Thanks for giving my little project a chance.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurface
        )

        AnimatedVisibility(
            visible = showReply,
            enter = fadeIn(animationSpec = tween(260))
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "REXY",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = colors.onSurfaceVariant
                )
                Text(
                    text = "Little project? Have you seen the source code?",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurface
                )
            }
        }
    }
}

@Composable
private fun BrowseContent(
    scroll: ScrollState,
    recent: List<String>,
    artists: List<ArtistEntry>,
    albums: List<AlbumEntry>,
    onRecentSelected: (String) -> Unit,
    onRecentRemoved: (String) -> Unit,
    onClearRecent: () -> Unit,
    onArtistSelected: (String) -> Unit,
    onAlbumSelected: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(bottom = LocalRexyBottomClearance.current)
    ) {
        var exiting by remember { mutableStateOf<List<String>>(emptyList()) }
        fun remove(items: List<String>) {
            exiting = (exiting + items).distinct()
        }
        val displayed = recent.toMutableList().apply {
            exiting.forEach { item -> if (item !in this) add(item) }
        }
        // Preserve each exiting row's slot until its height reaches zero.
        val slots = remember { mutableListOf<String>() }
        val retained = slots.filter { it in displayed }.toMutableList()
        recent.forEachIndexed { index, item ->
            if (item !in retained) retained.add(index.coerceAtMost(retained.size), item)
        }
        val activeSlots = retained.indices.filter { retained[it] in recent }
        activeSlots.forEachIndexed { index, slot -> retained[slot] = recent[index] }
        androidx.compose.runtime.SideEffect {
            slots.clear()
            slots.addAll(retained)
        }
        AnimatedVisibility(
            visible = recent.isNotEmpty(),
            enter = fadeIn(tween(150)) + expandVertically(tween(190)),
            exit = fadeOut(tween(130)) + shrinkVertically(tween(190))
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SectionTitle("Recent searches")

                    Text(
                        text = "Clear all",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable { remove(recent); onClearRecent() }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }

                Spacer(Modifier.height(4.dp))

            }
        }
        retained.forEach { item ->
            key(item) {
                val visibility = remember { MutableTransitionState(item in recent) }
                visibility.targetState = item in recent
                LaunchedEffect(visibility.isIdle, visibility.currentState, item in recent) {
                    if (visibility.isIdle && !visibility.currentState && item !in recent) {
                        exiting = exiting - item
                    }
                }
                AnimatedVisibility(
                    visibleState = visibility,
                    enter = fadeIn(tween(150)) + expandVertically(tween(190)),
                    exit = fadeOut(tween(130)) + shrinkVertically(tween(190), shrinkTowards = Alignment.Top)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = item in recent) { onRecentSelected(item) }
                            .padding(start = 20.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = item,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(vertical = 12.dp)
                        )

                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(enabled = item in recent) { remove(listOf(item)); onRecentRemoved(item) }
                                .semantics { contentDescription = "Remove search for $item" }
                                .padding(12.dp)
                        ) {
                            Text(
                                text = "✕",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = recent.isNotEmpty(),
            enter = expandVertically(tween(190)),
            exit = shrinkVertically(tween(190))
        ) { Spacer(Modifier.height(24.dp)) }

        if (artists.isNotEmpty()) {
            Box(Modifier.padding(horizontal = 20.dp)) {
                SectionTitle("Browse artists")
            }

            Spacer(Modifier.height(12.dp))

            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(artists, key = { it.name }) { artist ->
                    ArtistBubble(
                        artist = artist,
                        showPortrait = true,
                        onClick = { onArtistSelected(artist.name) }
                    )
                }
            }

            Spacer(Modifier.height(28.dp))
        }

        if (albums.isNotEmpty()) {
            Box(Modifier.padding(horizontal = 20.dp)) {
                SectionTitle("Browse albums")
            }

            Spacer(Modifier.height(12.dp))

            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(albums, key = { it.cover.displayAlbumKey }) { album ->
                    AlbumTile(
                        album = album,
                        onClick = { onAlbumSelected(album.title) }
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface
    )
}

@Composable
private fun ArtistBubble(
    artist: ArtistEntry,
    showCount: Boolean = false,
    showPortrait: Boolean = false,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(84.dp)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        val artwork = Modifier.size(76.dp).clip(CircleShape)
        if (showPortrait) {
            ArtistPortrait(artist.name, artist.songs, 28.dp, artwork, onClick = onClick)
        } else {
            LocalSongArtwork(artist.cover, 28.dp, artwork)
        }

        Text(
            text = artist.name,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (showCount) {
            Text(
                text = if (artist.songCount == 1) "1 song" else "${artist.songCount} songs",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun AlbumTile(
    album: AlbumEntry,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(128.dp)
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        LocalSongArtwork(
            song = album.cover,
            iconSize = 36.dp,
            modifier = Modifier
                .size(128.dp)
                .clip(RoundedCornerShape(14.dp))
        )

        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = album.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = album.artist,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
