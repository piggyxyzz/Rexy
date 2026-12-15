package com.rex.rexy.feature.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rex.rexy.R
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.feature.library.LocalSongRow
import com.rex.rexy.ui.components.LocalSongArtwork
import com.rex.rexy.ui.components.SectionHeader
import com.rex.rexy.ui.navigation.LocalRexyBottomClearance

private const val MOST_PLAYED_TITLE = "Most Played"
private const val MOST_PLAYED_PERIOD = "Last 30 days"
internal const val MOST_PLAYED_PREVIEW_LIMIT = 6

@Composable
internal fun MostPlayedSection(
    songs: List<LocalSong>,
    onOpen: () -> Unit,
    onSongSelected: (LocalSong) -> Unit
) {
    if (songs.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionHeader(
            title = MOST_PLAYED_TITLE,
            subtitle = MOST_PLAYED_PERIOD,
            leadingIcon = painterResource(R.drawable.rexy_library_history),
            onNavigate = onOpen
        )
        for (pair in songs.take(MOST_PLAYED_PREVIEW_LIMIT).chunked(2)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (song in pair) {
                    MostPlayedSong(song, Modifier.weight(1f)) { onSongSelected(song) }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun MostPlayedSong(song: LocalSong, modifier: Modifier, onSelect: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClick = onSelect)
            .heightIn(min = 52.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LocalSongArtwork(
            song = song,
            iconSize = 20.dp,
            modifier = Modifier.size(44.dp).clip(RoundedCornerShape(7.dp))
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = song.displayTitle,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = song.displayArtist,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun MostPlayedScreen(
    songs: List<LocalSong>,
    currentSong: LocalSong?,
    onBack: () -> Unit,
    onSongSelected: (LocalSong) -> Unit,
    rankingsReady: Boolean = true,
    statisticsUnavailable: Boolean = false
) {
    val savedScroll = rememberLazyListState()
    LazyColumn(
        state = if (rankingsReady) savedScroll else rememberLazyListState(),
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = LocalRexyBottomClearance.current)
    ) {
        item {
            Column(Modifier.padding(bottom = 8.dp)) {
                TextButton(onClick = onBack) { Text("Back") }
                SectionHeader(title = MOST_PLAYED_TITLE, subtitle = MOST_PLAYED_PERIOD)
            }
        }
        if (songs.isEmpty()) {
            item {
                Text(
                    when {
                        statisticsUnavailable -> "Listening history is temporarily unavailable."
                        !rankingsReady -> "Loading listening statistics…"
                        else -> "No ranked songs available."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        items(songs, key = { it.id }) { song ->
            LocalSongRow(song = song, isCurrent = song.id == currentSong?.id, onClick = { onSongSelected(song) })
        }
    }
}
