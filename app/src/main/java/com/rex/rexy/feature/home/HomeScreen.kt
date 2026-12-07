package com.rex.rexy.feature.home

import com.rex.rexy.ui.navigation.RexyBottomChrome
import com.rex.rexy.ui.navigation.LocalRexyBottomClearance
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.rex.rexy.data.local.FavoritesStore
import com.rex.rexy.data.local.ListeningHistoryStore
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.ui.components.LocalSongArtwork
import androidx.compose.animation.core.tween

@Composable
fun HomeScreen(
    song: LocalSong?,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    onTogglePlayback: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenPlayer: () -> Unit,
    onOpenFavorites: () -> Unit,
    onOpenSettings: () -> Unit,
    onSongSelected: (LocalSong, List<LocalSong>) -> Unit
) {
    val context = LocalContext.current

    LaunchedEffect(context) {
        ListeningHistoryStore.initialize(
            context.applicationContext
        )
    }

    val recentSongs by ListeningHistoryStore.songs.collectAsState()
    val favorites by FavoritesStore.songs.collectAsState()

    val visibleSongs = remember(recentSongs, song?.uri) {
        recentSongs.filterNot { it.uri == song?.uri }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        val bottomInset = WindowInsets.navigationBars
            .asPaddingValues()
            .calculateBottomPadding()

        val availableHomeHeight =
            maxHeight - bottomInset - RexyBottomChrome.miniPlayerOffset(true) - RexyBottomChrome.miniPlayerHeight

        val spacingReduction = if (
            song != null && visibleSongs.size >= 3
        ) {
            (656.dp - availableHomeHeight)
                .coerceIn(0.dp, 32.dp)
        } else {
            0.dp
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(
                    start = 20.dp,
                    end = 20.dp,
                    bottom = LocalRexyBottomClearance.current
                )
        ) {
            Spacer(Modifier.height(12.dp))

            HomeHeader(
                onOpenSettings = onOpenSettings
            )

            Spacer(
                Modifier.height(
                    28.dp - spacingReduction * 0.375f
                )
            )

            ContinueListeningCard(
                song = song,
                isPlaying = isPlaying,
                positionMs = positionMs,
                durationMs = durationMs,
                onTogglePlayback = onTogglePlayback,
                onOpenLibrary = onOpenLibrary,
                onOpenPlayer = onOpenPlayer
            )

            Spacer(
                Modifier.height(
                    28.dp - spacingReduction * 0.375f
                )
            )

            HomeSectionTitle("Recently Played")

            Spacer(
                Modifier.height(
                    12.dp - spacingReduction * 0.125f
                )
            )

            if (visibleSongs.isEmpty()) {
                Text(
                    text = if (recentSongs.isEmpty()) {
                        "Your recently played songs will appear here."
                    } else {
                        "Previously played songs will appear here."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    // Three full covers and a small peek of the fourth.
                    val tileWidth = ((maxWidth - 36.dp) / 3.2f)
                        .coerceAtLeast(1.dp)

                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(
                            items = visibleSongs,
                            key = { it.uri.toString() }
                        ) { recent ->
                            RecentSongTile(
                                song = recent,
                                modifier = Modifier
                                    .width(tileWidth)
                                    .animateItem(
                                        fadeInSpec = tween(220),
                                        fadeOutSpec = tween(200),
                                        placementSpec = tween(280)
                                    ),
                                onClick = {
                                    onSongSelected(recent, recentSongs)
                                }
                            )
                        }
                    }
                }
            }

            Spacer(
                Modifier.height(
                    18.dp - spacingReduction * 0.125f
                )
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                HomeCollectionShortcut(
                    title = "Favorites",
                    subtitle = if (favorites.isEmpty()) "No songs yet"
                    else "${favorites.size} saved",
                    symbol = "♡",
                    modifier = Modifier.weight(1f),
                    onClick = onOpenFavorites
                )

                HomeCollectionShortcut(
                    title = "Late Night",
                    subtitle = "Coming soon",
                    symbol = "☾",
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun RecentSongTile(
    song: LocalSong,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .clickable(onClick = onClick)
    ) {
        LocalSongArtwork(
            song = song,
            iconSize = 28.dp,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(12.dp))
        )

        Spacer(Modifier.height(7.dp))

        Text(
            text = song.title,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(Modifier.height(2.dp))

        Text(
            text = song.artist,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
