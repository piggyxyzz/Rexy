package com.rex.rexy.feature.search

import com.rex.rexy.ui.theme.isLight
import com.rex.rexy.ui.theme.raisedSurface
import com.rex.rexy.ui.app.MusicAccessPrompt
import com.rex.rexy.ui.navigation.LocalRexyBottomClearance
import android.content.Context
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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rex.rexy.R
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.data.lyrics.LyricsRepository
import com.rex.rexy.feature.library.LocalSongRow
import com.rex.rexy.ui.components.ArtistPortrait
import com.rex.rexy.ui.components.LocalSongArtwork
import com.rex.rexy.ui.components.RexySearchField
import com.rex.rexy.ui.components.rememberRexySearchInteractions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val PREFS = "rexy_search"
private const val KEY_RECENT = "recent"
private const val MAX_RECENT = 8
private const val INITIAL_LYRIC_MATCHES = 5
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
    var index: SearchIndex? = null
}

// AnimatedContent keys its bookkeeping by target. Avoid hashing every matching song per frame.
private class SearchContentState(
    val page: String,
    val term: String,
    val matches: List<LocalSong>,
    val artistMatches: List<ArtistEntry>
)

private data class LyricsSearchResults(
    val term: String,
    val matches: List<LyricMatch>,
    val queue: List<LocalSong>
)

private data class CheckedLyricsQuery(val phrase: LyricsPhrase?)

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
    val latestQuery by rememberUpdatedState(query.trim())
    val latestActive by rememberUpdatedState(active)
    val latestPermission by rememberUpdatedState(permissionGranted)
    val latestLibraryReader by rememberUpdatedState(readPlaybackLibrary)
    val latestSongSelected by rememberUpdatedState(onSongSelected)
    var lyricsEnabled by remember(active, permissionGranted) { mutableStateOf(false) }
    val playbackScope = rememberCoroutineScope()
    var playbackRequest by remember { mutableStateOf<Job?>(null) }

    var recent by remember {
        mutableStateOf(loadRecent(context))
    }

    // The note is a transient search state, never a saved search or an unlock.
    var developerNoteRequested by remember { mutableStateOf(false) }
    val changeQuery: (String) -> Unit = { value ->
        developerNoteRequested = false
        if (value.isBlank() && query.isNotBlank()) lyricsEnabled = false
        onQueryChange(value)
    }

    val search = rememberRexySearchInteractions(query, changeQuery, active)
    val latestDismissSearch by rememberUpdatedState(search.dismiss)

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

    val term = query.trim()
    // Clearing the query or leaving Search starts a new opt-in session.
    LaunchedEffect(term.isEmpty()) {
        if (term.isEmpty()) lyricsEnabled = false
    }
    val searchSavedLyrics = lyricsEnabled && active && permissionGranted && !hasError && songs.isNotEmpty()
    val checkLyricsQuery = searchSavedLyrics && term.isNotEmpty() &&
        term != DEVELOPER_COMMAND && !term.isBackgroundCommand()
    var checkedLyricsQuery by remember(term, checkLyricsQuery) { mutableStateOf<CheckedLyricsQuery?>(null) }
    LaunchedEffect(term, checkLyricsQuery) {
        if (checkLyricsQuery) {
            checkedLyricsQuery = withContext(Dispatchers.Default) {
                CheckedLyricsQuery(LyricsPhrase.from(term) { ensureActive() })
            }
        }
    }
    val phrase = checkedLyricsQuery?.phrase
    var showAllLyrics by remember(term, searchSavedLyrics) { mutableStateOf(false) }
    // Defer the initial read until an eligible query, then reuse the live index
    // while the filter stays enabled, including when the user edits the phrase.
    var lyricsIndexRequested by remember(searchSavedLyrics) { mutableStateOf(false) }
    LaunchedEffect(phrase != null) {
        if (phrase != null) lyricsIndexRequested = true
    }
    val observeSavedLyrics = searchSavedLyrics && (phrase != null || lyricsIndexRequested)
    var lyricsIndex by remember(songs, observeSavedLyrics) { mutableStateOf<LyricsSearchIndex?>(null) }
    var lyricsIndexFailed by remember(songs, observeSavedLyrics) { mutableStateOf(false) }
    LaunchedEffect(songs, observeSavedLyrics) {
        if (!observeSavedLyrics) return@LaunchedEffect
        fun reportFailure(failure: Exception) {
            if (failure is CancellationException) throw failure
            android.util.Log.w("RexySearch", "Unable to index saved lyrics", failure)
            lyricsIndexFailed = true
        }
        try {
            LyricsRepository.storedLyricsChanges(context.applicationContext, songs).collectLatest {
                lyricsIndex = null
                lyricsIndexFailed = false
                try {
                    lyricsIndex = LyricsSearchIndex.build(context.applicationContext, songs)
                } catch (failure: Exception) {
                    reportFailure(failure)
                }
            }
        } catch (failure: Exception) {
            reportFailure(failure)
        }
    }
    val index = lyricsIndex
    var lyricsResults by remember(index, term, phrase) { mutableStateOf<LyricsSearchResults?>(null) }
    LaunchedEffect(index, term, phrase) {
        if (phrase == null || index == null || index.isEmpty) return@LaunchedEffect
        lyricsResults = withContext(Dispatchers.Default) {
            val matches = index.match(phrase) { ensureActive() }
            LyricsSearchResults(term, matches, matches.map { it.song })
        }
    }
    val latestLyricsResults by rememberUpdatedState(lyricsResults)
    val lyricsPending = checkLyricsQuery && (checkedLyricsQuery == null ||
        (phrase != null && !lyricsIndexFailed && index?.isEmpty != true && lyricsResults == null))
    val lyricsStatus = when {
        lyricsPending -> "Searching saved lyrics…"
        checkLyricsQuery && phrase == null -> "Use at least 3 different words and 10 characters across them."
        checkLyricsQuery && lyricsIndexFailed -> "Saved lyrics couldn’t be searched."
        else -> null
    }

    fun playResults(
        term: String,
        results: List<LocalSong>,
        selected: LocalSong? = null,
        lyrics: LyricsSearchResults? = null
    ) {
        fun canPlay() = latestActive && latestPermission && latestQuery == term &&
            (lyrics == null || lyrics === latestLyricsResults)
        if (!canPlay()) return
        playbackRequest?.cancel()
        val library = latestLibraryReader()
        if (library.isEmpty()) return
        playbackRequest = playbackScope.launch {
            val (song, queue) = withContext(Dispatchers.Default) {
                resolveSearchPlayback(results, library, selected) { ensureActive() }
            } ?: return@launch
            if (canPlay() && latestLibraryReader() === library) {
                latestDismissSearch()
                latestCommitSearch(term)
                latestSongSelected(song, queue)
            }
        }
    }

    val resultsScroll = key(term.isEmpty()) { rememberLazyListState() }
    val cachedMatches = session.matches?.takeIf { term.isNotEmpty() }
    val currentMatches = cachedMatches?.takeIf { it.term == term && it.library == songs }
    LaunchedEffect(songs, term, active, permissionGranted) {
        if (!permissionGranted) {
            session.index = null
            return@LaunchedEffect
        }
        if (songs.isEmpty()) session.index = null
        if (!active) return@LaunchedEffect
        val cachedIndex = session.index?.takeIf { it.library === songs }
        session.index = cachedIndex
        if (term.isEmpty()) {
            session.matches = null
            return@LaunchedEffect
        }
        if (songs.isEmpty()) return@LaunchedEffect
        if (currentMatches != null) return@LaunchedEffect
        val (index, matches) = withContext(Dispatchers.Default) {
            val index = cachedIndex ?: buildSearchIndex(songs) { ensureActive() }
            index to index.match(term) { ensureActive() }
        }
        session.index = index
        if (cachedMatches != null && cachedMatches.term != term) resultsScroll.requestScrollToItem(0)
        session.matches = matches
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
    val browseScroll = rememberScrollState()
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
            .then(search.pageModifier)
    ) {
        Spacer(Modifier.height(12.dp))

        Column(Modifier.padding(horizontal = 20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Search",
                    style = MaterialTheme.typography.headlineSmall,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (permissionGranted && !hasError && songs.isNotEmpty()) {
                    FilterChip(
                        selected = lyricsEnabled,
                        onClick = { lyricsEnabled = !lyricsEnabled },
                        enabled = active,
                        label = { Text("Search lyrics") },
                        shape = CircleShape
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            RexySearchField(
                query = query,
                onQueryChange = changeQuery,
                placeholder = if (lyricsEnabled) "Songs, artists, albums, or lyrics" else "Songs, artists, albums",
                searchInteractions = search,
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
                    search.dismiss()
                }
            )
        }

        Spacer(Modifier.height(20.dp))

        // Keep the same list mounted between keystrokes. Old metadata is inert until matching finishes.
        val visibleMatches = currentMatches ?: cachedMatches?.takeIf {
            it.library === songs && !it.isEmpty && active && permissionGranted && !isLoading && !hasError
        }
        val waitingForLyricsOnly = currentMatches?.isEmpty == true && lyricsPending
        val page = when {
            showDeveloperNote -> "developerNote"
            !permissionGranted -> "permission"
            isLoading -> "loading"
            hasError -> "error"
            songs.isEmpty() -> "empty"
            term.isEmpty() || (cachedMatches == null && browse != null) -> "browse"
            visibleMatches == null -> "pending"
            waitingForLyricsOnly -> "pending"
            lyricsResults?.matches?.isNotEmpty() == true -> "results"
            visibleMatches.isEmpty -> "noResults"
            else -> "results"
        }

        val visibleTerm = visibleMatches?.term ?: term
        AnimatedContent(
            targetState = remember(page, visibleTerm, visibleMatches) {
                SearchContentState(
                    page, visibleTerm, visibleMatches?.songs.orEmpty(), visibleMatches?.artists.orEmpty()
                )
            },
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
                "pending" -> {
                    if (waitingForLyricsOnly && lyricsStatus != null) {
                        Text(
                            text = lyricsStatus,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp)
                        )
                    }
                }

                "developerNote" -> DeveloperNote()

                "permission" -> MusicAccessPrompt(
                    "Searching for the inaccessible.",
                    onRequestMusicPermission,
                    Modifier.padding(horizontal = 20.dp).padding(bottom = LocalRexyBottomClearance.current.value)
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
                            search.dismiss()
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
                            search.dismiss()
                            changeQuery(it)
                            commitSearch(it)
                        },
                        onAlbumSelected = {
                            search.dismiss()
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
                            text = if (term == latestQuery && lyricsStatus != null) lyricsStatus
                                else if (checkLyricsQuery) "Try a song, artist, album, or lyric phrase."
                                else "Try a song, artist, or album.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                else -> {
                    val canPlay = active && permissionGranted && !hasError &&
                        displayed.term == latestQuery && currentMatches != null && readPlaybackLibrary().isNotEmpty()
                    LazyColumn(
                        state = resultsScroll,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 20.dp,
                            end = 20.dp,
                            bottom = LocalRexyBottomClearance.current.value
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
                                            enabled = active && displayed.term == latestQuery && currentMatches != null,
                                            onClick = {
                                                if (!latestActive || latestQuery != displayed.term) return@ArtistBubble
                                                search.dismiss()
                                                changeQuery(artist.name)
                                                commitSearch(artist.name)
                                            }
                                        )
                                    }
                                }

                                Spacer(Modifier.height(24.dp))
                            }
                        }

                        if (matches.isNotEmpty() || artistMatches.isNotEmpty()) item(key = "songs-header") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement =
                                    Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                SectionTitle(
                                    "Songs · ${matches.size}"
                                )

                                val colors = MaterialTheme.colorScheme
                                val enabled = matches.isNotEmpty() && canPlay
                                Text(
                                    text = "Play all",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (colors.isLight && !enabled) colors.onSurface.copy(alpha = 0.38f)
                                        else colors.onSurfaceVariant,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(
                                            if (colors.isLight) colors.raisedSurface
                                            else colors.onSurface.copy(alpha = 0.045f)
                                        )
                                        .clickable(enabled = enabled) {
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

                        if (displayed.term == latestQuery && lyricsStatus != null) {
                            item(key = "lyrics-status") {
                                Text(
                                    lyricsStatus,
                                    modifier = Modifier.padding(vertical = 12.dp),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        // Outgoing animated content can retain its metadata rows during a query change.
                        val lyricResults = lyricsResults?.takeIf { it.term == displayed.term }
                        if (lyricResults != null && lyricResults.matches.isNotEmpty()) {
                            item(key = "lyrics-header") {
                                if (matches.isNotEmpty()) Spacer(Modifier.height(20.dp))
                                SectionTitle("Lyrics matches")
                                Spacer(Modifier.height(4.dp))
                            }
                            val visibleLyrics = if (showAllLyrics) lyricResults.matches
                                else lyricResults.matches.take(INITIAL_LYRIC_MATCHES)
                            items(visibleLyrics, key = { "lyrics:${it.song.stableKey}" }) { match ->
                                LocalSongRow(
                                    song = match.song,
                                    enabled = canPlay,
                                    showDuration = false,
                                    supportingContent = { LyricExcerpt(match) },
                                    onClick = { playResults(displayed.term, lyricResults.queue, match.song, lyrics = lyricResults) }
                                )
                            }
                            if (!showAllLyrics && lyricResults.matches.size > INITIAL_LYRIC_MATCHES) {
                                item(key = "lyrics-show-all") {
                                    TextButton(onClick = { showAllLyrics = true }) {
                                        Text("Show all (${lyricResults.matches.size})")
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
private fun LyricExcerpt(match: LyricMatch) {
    val colors = MaterialTheme.colorScheme
    Text(
        text = buildAnnotatedString {
            append(match.excerpt)
            addStyle(
                SpanStyle(
                    color = colors.onPrimaryContainer,
                    background = colors.primaryContainer,
                    fontWeight = FontWeight.Bold
                ),
                match.highlightStart,
                match.highlightEnd
            )
        },
        style = MaterialTheme.typography.bodySmall,
        color = colors.onSurfaceVariant,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis
    )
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
            .padding(top = 8.dp, bottom = LocalRexyBottomClearance.current.value),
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
            .padding(bottom = LocalRexyBottomClearance.current.value)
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
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(84.dp)
            .clickable(enabled = enabled, onClick = onClick),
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
