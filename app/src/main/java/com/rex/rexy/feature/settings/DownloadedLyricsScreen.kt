package com.rex.rexy.feature.settings

import android.text.format.Formatter
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rex.rexy.data.lyrics.LyricsRepository.SavedLyricsEntry
import com.rex.rexy.ui.components.RexySearchField
import com.rex.rexy.ui.navigation.RexyCollapsingPage
import com.rex.rexy.ui.navigation.topScrollOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

@Composable
internal fun DownloadedLyricsScreen(
    lyrics: DownloadedLyrics?,
    loadFailed: Boolean,
    busy: Boolean,
    onRetry: () -> Unit,
    onRemove: (SavedLyricsEntry) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val colors = MaterialTheme.colorScheme
    var query by rememberSaveable { mutableStateOf("") }
    var pendingRemoval by remember { mutableStateOf<SavedLyricsEntry?>(null) }
    val term = query.trim()
    val entries = lyrics?.entries.orEmpty()
    val searchResult by produceState<Pair<String, List<SavedLyricsEntry>>?>(null, lyrics, term) {
        if (term.isNotEmpty()) {
            val matches = withContext(Dispatchers.Default) {
                entries.filter {
                    ensureActive()
                    it.title.contains(term, ignoreCase = true) || it.artist.contains(term, ignoreCase = true)
                }
            }
            value = term to matches
        }
    }
    val matches = searchResult?.takeIf { it.first == term }?.second
    val visible = if (term.isEmpty() || entries.isEmpty()) entries else matches.orEmpty()

    val listState = rememberLazyListState()
    RexyCollapsingPage(
        "Downloaded Lyrics",
        navigationIcon = { SettingsBackButton(onBack) },
        scrollOffset = listState::topScrollOffset
    ) { insets ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets).imePadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp)
        ) {
            item("summary") {
                if (lyrics != null) {
                    Text(
                        "${entries.size} songs · ${Formatter.formatShortFileSize(context, lyrics.totalBytes)} saved",
                        modifier = Modifier.padding(bottom = 12.dp),
                        color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                RexySearchField(query, { query = it }, "Search downloaded lyrics", onSearch = { keyboard?.hide() })
                Spacer(Modifier.height(8.dp))
            }
            items(visible, key = { "lyrics:${it.songUri}" }) { entry ->
                DownloadedLyricsRow(entry, busy, Modifier.animateItem(), onRemove = { pendingRemoval = entry })
            }
            if (visible.isEmpty()) {
                item("empty") {
                    when {
                        loadFailed -> Column(Modifier.padding(vertical = 12.dp)) {
                            Text("Could not load downloaded lyrics.", color = colors.onSurfaceVariant)
                            TextButton(onClick = onRetry, enabled = !busy) { Text("Try again") }
                        }
                        lyrics == null -> CircularProgressIndicator(Modifier.padding(vertical = 16.dp))
                        entries.isEmpty() -> Text("No downloaded lyrics yet.", Modifier.padding(vertical = 16.dp),
                            color = colors.onSurfaceVariant)
                        matches != null -> Text("No matching songs.", Modifier.padding(vertical = 16.dp),
                            color = colors.onSurfaceVariant)
                    }
                }
            }
        }
    }

    pendingRemoval?.let { entry ->
        LyricsRemovalDialog(
            title = "Remove lyrics?",
            message = "Remove downloaded lyrics for ${entry.title}? You can download them again later.",
            action = "Remove",
            onDismiss = { pendingRemoval = null },
            onConfirm = {
                pendingRemoval = null
                onRemove(entry)
            }
        )
    }
}

@Composable
private fun DownloadedLyricsRow(
    entry: SavedLyricsEntry,
    busy: Boolean,
    modifier: Modifier,
    onRemove: () -> Unit
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(entry.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(entry.artist, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            val type = if (entry.isSynced) "Synced" else "Plain"
            Text(
                "$type · ${Formatter.formatShortFileSize(context, entry.sizeBytes)}",
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant
            )
        }
        Box {
            IconButton(
                onClick = { menuOpen = true },
                enabled = !busy,
                modifier = Modifier.semantics { contentDescription = "Options for ${entry.title}" }
            ) {
                Canvas(Modifier.size(20.dp)) {
                    for (index in -1..1) {
                        drawCircle(colors.onSurfaceVariant, 1.5.dp.toPx(), center + Offset(0f, index * 5.dp.toPx()))
                    }
                }
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text("Remove", color = colors.error) },
                    enabled = !busy,
                    onClick = {
                        menuOpen = false
                        onRemove()
                    }
                )
            }
        }
    }
}
