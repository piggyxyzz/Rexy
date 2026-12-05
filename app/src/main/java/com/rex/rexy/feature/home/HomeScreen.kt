
package com.rex.rexy.feature.home

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.rex.rexy.data.local.FavoritesStore
import com.rex.rexy.data.local.ListeningHistoryStore
import com.rex.rexy.data.local.LocalSong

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

    var showAllHistory by rememberSaveable {
        mutableStateOf(false)
    }

    val previewSongs = remember(recentSongs, song?.uri) {
        recentSongs
            .filterNot { it.uri == song?.uri }
            .take(3)
    }

    val visibleSongs = if (showAllHistory) {
        recentSongs
    } else {
        previewSongs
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
            maxHeight - bottomInset - 164.dp

        val spacingReduction = if (
            song != null && previewSongs.size >= 3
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
                    bottom = 210.dp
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

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                HomeSectionTitle("Recently Played")


                if (recentSongs.size > previewSongs.size) {
                    val pillShape = RoundedCornerShape(50)

                    val interactionSource = remember {
                        MutableInteractionSource()
                    }

                    Text(
                        text = if (showAllHistory) {
                            "Show Less ⌃"
                        } else {
                            "See All ›"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .clip(pillShape)
                            .background(
                                MaterialTheme.colorScheme.onSurface
                                    .copy(alpha = 0.045f)
                            )
                            .clickable(
                                interactionSource = interactionSource,
                                indication = ripple(
                                    bounded = true,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            ) {
                                showAllHistory = !showAllHistory
                            }
                            .padding(
                                horizontal = 12.dp,
                                vertical = 8.dp
                            )
                    )
                }

            }

            Spacer(
                Modifier.height(
                    12.dp - spacingReduction * 0.125f
                )
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(
                        animationSpec = tween(durationMillis = 280)
                    )
            ) {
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
                    visibleSongs.forEachIndexed { index, recent ->
                        androidx.compose.runtime.key(recent.uri) {
                            HomeHistoryRow(
                                song = recent,
                                onClick = {
                                    onSongSelected(recent, recentSongs)
                                }
                            )

                            if (index < visibleSongs.lastIndex) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(1.dp)
                                        .background(
                                            MaterialTheme.colorScheme.outline
                                                .copy(alpha = 0.65f)
                                        )
                                )
                            }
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
