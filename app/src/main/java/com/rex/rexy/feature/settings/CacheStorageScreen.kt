package com.rex.rexy.feature.settings

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rex.rexy.R
import com.rex.rexy.data.artist.ArtistProfileRepository
import com.rex.rexy.data.local.LocalArtworkReader
import com.rex.rexy.data.lyrics.LyricsRepository
import com.rex.rexy.data.lyrics.LyricsRepository.SavedLyricsEntry
import com.rex.rexy.ui.navigation.RexyCollapsingPage
import com.rex.rexy.ui.navigation.topScrollOffset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class DownloadedLyrics(val entries: List<SavedLyricsEntry>) {
    val totalBytes = entries.sumOf { it.sizeBytes }
    val syncedCount = entries.count { it.isSynced }
}

private data class ArtworkUsage(val memory: Long, val disk: Long)

@Composable
fun CacheStorageScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val destinations = rememberSaveableStateHolder()
    var showDownloads by rememberSaveable { mutableStateOf(false) }
    var lyrics by remember { mutableStateOf<DownloadedLyrics?>(null) }
    var lyricsLoadFailed by remember { mutableStateOf(false) }
    var artwork by remember { mutableStateOf<ArtworkUsage?>(null) }
    var lyricsBusy by remember { mutableStateOf(false) }
    var artworkBusy by remember { mutableStateOf(false) }
    val artistRepository = remember(context) { ArtistProfileRepository.get(context) }
    var artistBytes by remember { mutableStateOf<Long?>(null) }
    var artistBusy by remember { mutableStateOf(false) }
    var confirmClearArtists by rememberSaveable { mutableStateOf(false) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }

    fun updateLyrics(errorMessage: String, mutation: (suspend () -> Unit)? = null) {
        if (lyricsBusy) return
        lyricsBusy = true
        scope.launch {
            try {
                mutation?.invoke()
                lyrics = withContext(Dispatchers.Default) {
                    DownloadedLyrics(LyricsRepository.savedEntries(context))
                }
                lyricsLoadFailed = false
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                android.util.Log.e("RexyStorage", errorMessage, error)
                lyricsLoadFailed = lyrics == null
                scope.launch { snackbar.showSnackbar(errorMessage) }
            } finally {
                lyricsBusy = false
            }
        }
    }

    fun updateArtwork(clear: Boolean = false) {
        if (artworkBusy) return
        artworkBusy = true
        scope.launch {
            try {
                if (clear) LocalArtworkReader.clear(context)
                artwork = withContext(Dispatchers.IO) {
                    ArtworkUsage(LocalArtworkReader.cacheSizeBytes(), LocalArtworkReader.diskSizeBytes(context))
                }
            } finally {
                artworkBusy = false
            }
        }
    }

    fun updateArtistStorage(clear: Boolean = false) {
        if (artistBusy) return
        artistBusy = true
        scope.launch {
            try {
                if (clear) artistRepository.clear()
                artistBytes = artistRepository.diskSizeBytes()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                scope.launch { snackbar.showSnackbar("Could not update artist profile storage.") }
            } finally {
                artistBusy = false
            }
        }
    }

    LaunchedEffect(context) { updateLyrics("Could not load downloaded lyrics.") }
    LaunchedEffect(showDownloads) {
        if (!showDownloads) {
            updateArtwork()
            updateArtistStorage()
        }
    }
    BackHandler(enabled = showDownloads) { showDownloads = false }

    Box(Modifier.fillMaxSize()) {
        AnimatedContent(showDownloads, label = "Downloaded lyrics navigation") { downloadsOpen ->
            destinations.SaveableStateProvider(downloadsOpen) {
                if (downloadsOpen) {
                    DownloadedLyricsScreen(
                        lyrics = lyrics,
                        loadFailed = lyricsLoadFailed,
                        busy = lyricsBusy,
                        onRetry = { updateLyrics("Could not load downloaded lyrics.") },
                        onRemove = { entry ->
                            updateLyrics("Could not remove lyrics.") {
                                LyricsRepository.deleteSavedLyrics(context, entry)
                            }
                        },
                        onBack = { showDownloads = false }
                    )
                } else {
                    StorageOverview(
                        lyrics = lyrics,
                        lyricsLoadFailed = lyricsLoadFailed,
                        lyricsBusy = lyricsBusy,
                        artwork = artwork,
                        artworkBusy = artworkBusy,
                        onOpenDownloads = { showDownloads = true },
                        onClearLyrics = { confirmClear = true },
                        onRefreshArtwork = { updateArtwork() },
                        onClearArtwork = { updateArtwork(clear = true) },
                        artistBytes = artistBytes,
                        artistBusy = artistBusy,
                        onClearArtists = { confirmClearArtists = true },
                        onBack = onBack
                    )
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
    }

    if (confirmClearArtists) {
        LyricsRemovalDialog(
            title = "Clear artist profiles?",
            message = "Rexy will remove downloaded portraits and their credits from this device.",
            action = "Clear artist profiles",
            onDismiss = { confirmClearArtists = false },
            onConfirm = {
                confirmClearArtists = false
                updateArtistStorage(clear = true)
            }
        )
    }

    if (confirmClear) {
        LyricsRemovalDialog(
            title = "Clear downloaded lyrics?",
            message = "Downloaded lyrics for all songs will be removed. Your own lyrics, drafts, timing adjustments, and music files will remain.",
            action = "Clear all",
            onDismiss = { confirmClear = false },
            onConfirm = {
                confirmClear = false
                updateLyrics("Could not clear downloaded lyrics.") { LyricsRepository.clearSavedLyrics(context) }
            }
        )
    }
}

@Composable
private fun StorageOverview(
    lyrics: DownloadedLyrics?,
    lyricsLoadFailed: Boolean,
    lyricsBusy: Boolean,
    artwork: ArtworkUsage?,
    artworkBusy: Boolean,
    onOpenDownloads: () -> Unit,
    onClearLyrics: () -> Unit,
    onRefreshArtwork: () -> Unit,
    onClearArtwork: () -> Unit,
    artistBytes: Long?,
    artistBusy: Boolean,
    onClearArtists: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val listState = rememberLazyListState()
    RexyCollapsingPage(
        "Cache & Storage",
        navigationIcon = { SettingsBackButton(onBack) },
        scrollOffset = listState::topScrollOffset
    ) { insets ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            item("lyrics") {
                SettingsSection("Downloaded lyrics") {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            when {
                                lyrics != null -> Formatter.formatShortFileSize(context, lyrics.totalBytes)
                                lyricsLoadFailed -> "Usage unavailable"
                                else -> "Calculating…"
                            },
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold
                        )
                        if (lyrics != null) {
                            Text(
                                "${lyrics.entries.size} songs · ${lyrics.syncedCount} synced · ${lyrics.entries.size - lyrics.syncedCount} plain",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }
                    SettingsDivider(afterIcon = false)
                    SettingsNavigationRow(
                        icon = R.drawable.rexy_lyrics,
                        title = "Downloaded Lyrics",
                        subtitle = "Search and manage saved lyrics",
                        onClick = onOpenDownloads
                    )
                    SettingsDivider(afterIcon = false)
                    TextButton(
                        modifier = Modifier.padding(horizontal = 8.dp),
                        enabled = lyrics?.entries?.isNotEmpty() == true && !lyricsBusy,
                        onClick = onClearLyrics,
                        colors = ButtonDefaults.textButtonColors(contentColor = colors.error)
                    ) { Text("Clear downloaded lyrics") }
                }
            }
            item("artwork") {
                SettingsSection("Artwork cache") {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Memory  ${artwork?.let { Formatter.formatShortFileSize(context, it.memory) } ?: "—"}")
                        Text("Disk  ${artwork?.let { Formatter.formatShortFileSize(context, it.disk) } ?: "—"}")
                        Text(
                            "Clearing artwork removes cached copies. Your music files stay on your device.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                    SettingsDivider(afterIcon = false)
                    FlowRow(Modifier.padding(horizontal = 8.dp)) {
                        TextButton(onClick = onRefreshArtwork, enabled = !artworkBusy) { Text("Refresh usage") }
                        TextButton(onClick = onClearArtwork, enabled = !artworkBusy) { Text("Clear artwork cache") }
                    }
                }
            }
            item("artist-profiles") {
                SettingsSection("Artist profiles") {
                    Text(
                        "Disk  ${artistBytes?.let { Formatter.formatShortFileSize(context, it) } ?: "—"}",
                        Modifier.padding(16.dp)
                    )
                    SettingsDivider(afterIcon = false)
                    TextButton(
                        onClick = onClearArtists,
                        enabled = !artistBusy && (artistBytes ?: 0L) > 0L,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    ) { Text("Clear artist profiles") }
                }
            }
        }
    }
}

@Composable
internal fun LyricsRemovalDialog(
    title: String,
    message: String,
    action: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
            ) { Text(action) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
