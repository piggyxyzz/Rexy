package com.rex.rexy.feature.settings

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rex.rexy.data.local.LocalArtworkReader
import com.rex.rexy.data.lyrics.LyricsRepository
import com.rex.rexy.data.lyrics.LyricsRepository.SavedLyricsEntry
import kotlinx.coroutines.launch

@Composable
fun CacheStorageScreen(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme

    var entries by remember {
        mutableStateOf<List<SavedLyricsEntry>?>(null)
    }

    var artworkBytes by remember {
        mutableLongStateOf(
            LocalArtworkReader.cacheSizeBytes()
        )
    }

    val artworkLimit = remember {
        LocalArtworkReader.cacheLimitBytes()
    }

    var query by remember {
        mutableStateOf("")
    }

    var pendingDelete by remember {
        mutableStateOf<SavedLyricsEntry?>(null)
    }

    var confirmClearAll by remember {
        mutableStateOf(false)
    }

    var busy by remember {
        mutableStateOf(false)
    }

    LaunchedEffect(Unit) {
        entries = LyricsRepository.savedEntries(context)
        artworkBytes = LocalArtworkReader.cacheSizeBytes()
    }

    val saved = entries.orEmpty()

    val totalBytes = remember(saved) {
        saved.sumOf { it.sizeBytes }
    }

    val syncedCount = remember(saved) {
        saved.count { it.isSynced }
    }

    val plainCount = saved.size - syncedCount

    val filteredEntries = remember(saved, query) {
        saved.filter {
            it.title.contains(query, ignoreCase = true) ||
                    it.artist.contains(query, ignoreCase = true)
        }
    }

    fun formatSize(bytes: Long): String {
        return Formatter.formatShortFileSize(
            context,
            bytes
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentPadding = PaddingValues(
            start = 20.dp,
            end = 20.dp,
            top = 8.dp,
            bottom = 24.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            TextButton(onClick = onBack) {
                Text("← Settings")
            }

            Text(
                text = "Cache & Storage",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold
            )

            Spacer(Modifier.height(8.dp))

            Text(
                text = "Manage downloaded content and view cache usage.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant
            )

            Spacer(Modifier.height(8.dp))
        }

        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                color = colors.surface
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Downloaded lyrics",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onSurfaceVariant
                    )

                    Text(
                        text = if (entries == null) {
                            "Calculating…"
                        } else {
                            formatSize(totalBytes)
                        },
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.Bold
                    )

                    Text(
                        text = "${saved.size} songs available offline",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(50))
                            .background(colors.outline)
                    ) {
                        if (syncedCount > 0) {
                            Box(
                                modifier = Modifier
                                    .weight(syncedCount.toFloat())
                                    .fillMaxHeight()
                                    .background(colors.onSurface)
                            )
                        }

                        if (plainCount > 0) {
                            Box(
                                modifier = Modifier
                                    .weight(plainCount.toFloat())
                                    .fillMaxHeight()
                                    .background(
                                        colors.onSurfaceVariant
                                            .copy(alpha = 0.45f)
                                    )
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = "$syncedCount",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.SemiBold
                            )

                            Text(
                                text = "Synced lyrics",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }

                        Column(
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = "$plainCount",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.SemiBold
                            )

                            Text(
                                text = "Plain lyrics",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }

                    Text(
                        text = "Estimated saved lyrics data size",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant
                    )
                }
            }
        }

        item {
            Spacer(Modifier.height(8.dp))

            Text(
                text = "Manage downloaded lyrics",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )

            Spacer(Modifier.height(12.dp))

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = {
                    Text("Search downloaded lyrics")
                },
                singleLine = true,
                shape = RoundedCornerShape(18.dp)
            )
        }

        if (entries == null) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }
        } else if (filteredEntries.isEmpty()) {
            item {
                Text(
                    text = if (saved.isEmpty()) {
                        "No downloaded lyrics yet."
                    } else {
                        "No matching songs."
                    },
                    modifier = Modifier.padding(16.dp),
                    color = colors.onSurfaceVariant
                )
            }
        }

        items(
            items = filteredEntries,
            key = { it.songUri }
        ) { entry ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = colors.surface
            ) {
                Row(
                    modifier = Modifier.padding(
                        horizontal = 16.dp,
                        vertical = 12.dp
                    ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = entry.title,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium
                        )

                        Text(
                            text = entry.artist,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )

                        Spacer(Modifier.height(5.dp))

                        val type = if (entry.isSynced) {
                            "Synced"
                        } else {
                            "Plain"
                        }

                        Text(
                            text = "$type · ${formatSize(entry.sizeBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant
                        )
                    }

                    TextButton(
                        enabled = !busy,
                        onClick = {
                            pendingDelete = entry
                        }
                    ) {
                        Text(
                            text = "Remove",
                            color = colors.error
                        )
                    }
                }
            }
        }

        item {
            TextButton(
                enabled = saved.isNotEmpty() && !busy,
                onClick = {
                    confirmClearAll = true
                }
            ) {
                Text(
                    text = "Clear all downloaded lyrics",
                    color = if (saved.isNotEmpty() && !busy) {
                        colors.error
                    } else {
                        colors.onSurfaceVariant
                    }
                )
            }

            Text(
                text = "Your music files and saved timing adjustments will not be affected.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
        }

        item {
            Spacer(Modifier.height(12.dp))

            Text(
                text = "Temporary memory",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )

            Spacer(Modifier.height(12.dp))

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                color = colors.surface
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Artwork cache",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )

                    Text(
                        text = formatSize(artworkBytes),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold
                    )

                    LinearProgressIndicator(
                        progress = {
                            (
                                    artworkBytes.toFloat() /
                                            artworkLimit.coerceAtLeast(1L)
                                    ).coerceIn(0f, 1f)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(50))
                    )

                    Text(
                        text = "Memory limit: ${formatSize(artworkLimit)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )

                    Text(
                        text = "Album artwork is temporarily stored in RAM for faster loading.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )

                    TextButton(
                        onClick = {
                            artworkBytes =
                                LocalArtworkReader.cacheSizeBytes()
                        }
                    ) {
                        Text("Refresh usage")
                    }
                }
            }
        }
    }

    if (pendingDelete != null || confirmClearAll) {
        val entry = pendingDelete
        val clearAll = confirmClearAll

        AlertDialog(
            onDismissRequest = {
                pendingDelete = null
                confirmClearAll = false
            },
            title = {
                Text(
                    if (clearAll) {
                        "Clear downloaded lyrics?"
                    } else {
                        "Remove lyrics?"
                    }
                )
            },
            text = {
                Text(
                    if (clearAll) {
                        "Downloaded lyrics for all songs will be removed. Your music and timing adjustments will remain."
                    } else {
                        "Remove saved lyrics for ${entry?.title}? You can download them again later."
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDelete = null
                        confirmClearAll = false
                        busy = true

                        scope.launch {
                            try {
                                if (clearAll) {
                                    LyricsRepository.clearSavedLyrics(
                                        context
                                    )
                                } else if (entry != null) {
                                    LyricsRepository.deleteSavedLyrics(
                                        context,
                                        entry
                                    )
                                }

                                entries =
                                    LyricsRepository.savedEntries(context)
                            } finally {
                                busy = false
                            }
                        }
                    }
                ) {
                    Text(
                        text = if (clearAll) {
                            "Clear all"
                        } else {
                            "Remove"
                        },
                        color = colors.error
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingDelete = null
                        confirmClearAll = false
                    }
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}