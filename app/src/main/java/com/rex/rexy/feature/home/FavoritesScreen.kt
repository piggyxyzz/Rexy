package com.rex.rexy.feature.home

import com.rex.rexy.ui.navigation.LocalRexyBottomClearance
import com.rex.rexy.R
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.Icon
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.ui.components.LocalSongArtwork

@Composable
fun FavoritesScreen(
    songs: List<LocalSong>,
    currentSong: LocalSong?,
    isPlaying: Boolean,
    onBack: () -> Unit,
    onSongSelected: (LocalSong, List<LocalSong>) -> Unit,
    onPlayAll: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val bottomClearance = LocalRexyBottomClearance.current
    // Keep the existing button position, and reserve its entire height in the list.
    val fabHeight = 64.dp
    val fabBottom = bottomClearance + if (currentSong != null) 12.dp else 8.dp

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .padding(start = 8.dp, end = 20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.semantics { contentDescription = "Go back" }
            ) {
                Text(
                    text = "←",
                    fontSize = 26.sp,
                    color = colors.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(4.dp))
            Text(
                text = "Favorites",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurface
            )
        }

        if (songs.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 28.dp, vertical = 56.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "No favorites yet",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Tap the heart beside a song in Now Playing to save it here.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant
                )
            }
        } else {
            Box(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        top = 8.dp,
                        bottom = fabBottom + fabHeight + 8.dp
                    )
                ) {
                    items(songs, key = { it.uri.toString() }) { track ->
                        val current = currentSong?.uri == track.uri
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (current) colors.surface.copy(alpha = 0.65f)
                                    else Color.Transparent
                                )
                                .clickable { onSongSelected(track, songs) }
                                .padding(horizontal = 20.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            LocalSongArtwork(
                                song = track,
                                iconSize = 22.dp,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = track.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(4.dp))
                                val duration = if (track.durationMs > 0L) {
                                    val seconds = track.durationMs / 1000L
                                    " · ${seconds / 60L}:${(seconds % 60L).toString().padStart(2, '0')}"
                                } else ""
                                Text(
                                    text = track.artist + duration,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (current && isPlaying) {
                                Icon(
                                    painter = painterResource(R.drawable.rexy_favorites_playing),
                                    contentDescription = null,
                                    tint = colors.onSurface,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }
                }

                FloatingActionButton(
                    onClick = onPlayAll,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(
                            end = 24.dp,
                            bottom = fabBottom
                        )
                        .size(fabHeight)
                        .semantics { contentDescription = "Play all favorites" },
                    shape = RoundedCornerShape(22.dp),
                    containerColor = colors.onSurface,
                    contentColor = colors.background
                ) {
                    Text(text = "▶", fontSize = 24.sp, color = colors.background)
                }
            }
        }
    }
}
