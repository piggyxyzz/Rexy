
package com.rex.rexy.feature.home

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.rex.rexy.data.local.LocalSong
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import com.rex.rexy.data.local.ListeningHistoryStore
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.indication
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ripple
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.clip

@Composable
fun HomeScreen(
    song: LocalSong?,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    onTogglePlayback: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenPlayer: () -> Unit,
    onSongSelected: (LocalSong, List<LocalSong>) -> Unit
) {
    val context = LocalContext.current

    LaunchedEffect(context) {
        ListeningHistoryStore.initialize(
            context.applicationContext
        )
    }

    val recentSongs by ListeningHistoryStore.songs.collectAsState()

    var showAllHistory by rememberSaveable {
        mutableStateOf(false)
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(
                start = 20.dp,
                end = 20.dp,
                bottom = 210.dp
            )
    ) {
        Spacer(Modifier.height(12.dp))

        HomeHeader()

        Spacer(Modifier.height(28.dp))

        ContinueListeningCard(
            song = song,
            isPlaying = isPlaying,
            positionMs = positionMs,
            durationMs = durationMs,
            onTogglePlayback = onTogglePlayback,
            onOpenLibrary = onOpenLibrary,
            onOpenPlayer = onOpenPlayer
        )

        Spacer(Modifier.height(28.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            HomeSectionTitle("Recently Played")


            if (recentSongs.size > 3) {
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

        Spacer(Modifier.height(12.dp))

        if (recentSongs.isEmpty()) {
            Text(
                text = "Your recently played songs will appear here.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(
                        animationSpec = tween(durationMillis = 280)
                    )
            ) {
                // First three songs remain visible.
                recentSongs.take(3).forEachIndexed { index, recent ->
                    HomeHistoryRow(
                        song = recent,
                        onClick = {
                            onSongSelected(recent, recentSongs)
                        }
                    )

                    if (index < 2 || recentSongs.size > 3 && showAllHistory) {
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

                // Remaining songs drop down smoothly.
                AnimatedVisibility(
                    visible = showAllHistory && recentSongs.size > 3,
                    enter = expandVertically(
                        animationSpec = tween(280)
                    ),
                    exit = shrinkVertically(
                        animationSpec = tween(250)
                    )
                ) {
                    Column {
                        recentSongs.drop(3).forEachIndexed { index, recent ->
                            HomeHistoryRow(
                                song = recent,
                                onClick = {
                                    onSongSelected(recent, recentSongs)
                                }
                            )

                            if (index < recentSongs.size - 4) {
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
        }


        Spacer(Modifier.height(18.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            HomeCollectionShortcut(
                title = "Favorites",
                subtitle = "Coming soon",
                symbol = "♡",
                modifier = Modifier.weight(1f)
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
