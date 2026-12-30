package com.rex.rexy.feature.library

import com.rex.rexy.ui.app.MusicAccessPrompt
import com.rex.rexy.ui.theme.rexySongRowClick
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.ui.components.LocalSongArtwork

@Composable
fun LocalMusicScreen(
    onBack: () -> Unit,
    onSongSelected: (LocalSong, List<LocalSong>) -> Unit,
    currentSong: LocalSong?,
    active: Boolean,
    isPlaying: Boolean,
    onPlay: (List<LocalSong>) -> Unit,
    onShuffle: (List<LocalSong>) -> Unit,
    songs: List<LocalSong>,
    permissionGranted: Boolean,
    isLoading: Boolean,
    hasError: Boolean,
    onRequestMusicPermission: () -> Unit,
    locateUri: String? = null,
    onLocated: () -> Unit = {}
) {
    if (!permissionGranted) {
        LibraryMusicAccess("Songs", "Surprisingly, no songs.", onBack, onRequestMusicPermission)
        return
    }
    val sort = rememberLibrarySort("local", LibrarySort.Title)
    val ordering = rememberLibraryOrdering(songs, sort.value) { source, option, checkActive ->
        val ordered = source.sortedForLibrary(option, checkActive)
        val sections = if (option == LibrarySort.Duration) listOf(null to ordered)
        else ordered.groupBy {
            checkActive()
            initialOf(when (option) {
                LibrarySort.Artist -> it.displayArtist
                LibrarySort.Album -> it.displayAlbum
                else -> it.displayTitle
            })
        }.toList()
        ordered to sections
    }
    val ordered = ordering?.value?.first.orEmpty()
    val sections = ordering?.value?.second.orEmpty()
    val orderReady = ordering?.isCurrent(songs, sort.value) == true

    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    androidx.compose.runtime.LaunchedEffect(locateUri, sections, isLoading, orderReady) {
        if (locateUri == null || isLoading || !orderReady) return@LaunchedEffect
        var index = 1 // Page header
        for ((letter, tracks) in sections) {
            if (letter != null) index++
            val offset = tracks.indexOfFirst { it.uri.toString() == locateUri }
            if (offset >= 0) {
                list.scrollToItem(index + offset)
                break
            }
            index += tracks.size
        }
        onLocated()
    }
    LibraryDetailList(onBack, state = list, contentReady = songs.isEmpty() || ordering != null) {
        item {
            LibraryPageTitle("Songs", songs.takeIf { it.isNotEmpty() }?.let { "${it.size} songs on this device" },
                sorting = if (!isLoading && !hasError && songs.size > 1) ({
                    LibrarySortMenu(sort, listOf(LibrarySort.Title, LibrarySort.Artist, LibrarySort.Album, LibrarySort.Duration))
                }) else null
            )
            if (songs.size <= 1 || isLoading || hasError) Spacer(Modifier.height(12.dp))
            when {
                isLoading -> CircularProgressIndicator()
                hasError -> Text("Unable to read your music library.")
                songs.isEmpty() -> Text("No local music found.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> {
                    LibraryPlaybackControls(active, isPlaying, { onPlay(ordered) }, { onShuffle(ordered) }, compact = true, enabled = orderReady)
                }
            }
        }
        sections.forEach { (letter, group) ->
            if (letter != null) item(key = "header-$letter") {
                Text(
                    text = letter,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 18.dp, bottom = 4.dp)
                )
            }
            items(group, key = { it.uri.toString() }) { song ->
                LocalSongRow(song, { onSongSelected(song, ordered) }, song.uri == currentSong?.uri, Modifier.animateItem(), enabled = orderReady)
            }
        }
    }
}

private fun initialOf(title: String): String {
    val first = title.trim().firstOrNull()?.uppercaseChar()
        ?: return "#"

    return if (first.isLetter()) first.toString() else "#"
}

@Composable
internal fun LocalSongRow(
    song: LocalSong,
    onClick: () -> Unit,
    isCurrent: Boolean = false,
    modifier: Modifier = Modifier,
    showDuration: Boolean = true,
    enabled: Boolean = true,
    compact: Boolean = false,
    supportingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null
) {
    val colors = MaterialTheme.colorScheme

    val subtitle = if (!compact && song.displayAlbum != "Unknown album") {
        "${song.displayArtist} · ${song.displayAlbum}"
    } else {
        song.displayArtist
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .rexySongRowClick(enabled = enabled, onClick = onClick)
            .padding(vertical = if (compact) 4.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        LocalSongArtwork(
            song = song,
            iconSize = if (compact) 20.dp else 22.dp,
            modifier = Modifier
                .size(if (compact) 42.dp else 52.dp)
                .clip(RoundedCornerShape(if (compact) 9.dp else 12.dp))
        )

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = song.displayTitle,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isCurrent) {
                    FontWeight.Bold
                } else {
                    FontWeight.SemiBold
                },
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            supportingContent?.invoke()
        }

        if (isCurrent) {
            NowPlayingBars(color = colors.onSurface)
        } else if (showDuration) {
            Text(
                text = formatDuration(song.durationMs),
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant
            )
        }
        trailingContent?.invoke()
    }
}

@Composable
private fun NowPlayingBars(color: Color) {
    Canvas(Modifier.size(width = 14.dp, height = 14.dp)) {
        val barWidth = size.width / 5f
        val heights = listOf(0.55f, 1f, 0.75f)

        heights.forEachIndexed { index, fraction ->
            val barHeight = size.height * fraction

            drawRoundRect(
                color = color,
                topLeft = Offset(
                    x = index * barWidth * 2f,
                    y = size.height - barHeight
                ),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth / 2f)
            )
        }
    }
}

private fun formatDuration(durationMs: Long): String {
    val seconds = durationMs / 1000
    val minutes = seconds / 60
    val remaining = (seconds % 60).toString().padStart(2, '0')

    return "$minutes:$remaining"
}

@Composable
internal fun LibraryMusicAccess(
    title: String,
    headline: String,
    onBack: () -> Unit,
    onRequest: () -> Unit
) {
    LibraryDetailList(onBack) {
        item { LibraryPageTitle(title) }
        item { MusicAccessPrompt(headline, onRequest, Modifier.fillParentMaxHeight(0.8f)) }
    }
}
