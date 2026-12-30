package com.rex.rexy.feature.home

import com.rex.rexy.ui.app.MusicAccessPrompt
import com.rex.rexy.ui.navigation.RexyBottomChrome
import com.rex.rexy.ui.navigation.LocalRexyBottomClearance
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import com.rex.rexy.ui.player.RexyPlayPauseIcon
import com.rex.rexy.feature.library.LibraryRoute
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.rex.rexy.data.local.ListeningHistoryStore
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.songsByUri
import com.rex.rexy.ui.components.LocalSongArtwork
import androidx.compose.animation.core.tween

@Composable
internal fun HomeScreen(
    song: LocalSong?,
    library: List<LocalSong>,
    mixes: List<HomeMix>,
    mixPagerState: PagerState,
    timeGreeting: String?,
    activeCollectionId: String?,
    isPlaying: Boolean,
    onToggleCollection: (String, List<LocalSong>) -> Unit,
    onOpenSettings: () -> Unit,
    onSongSelected: (LocalSong, List<LocalSong>) -> Unit,
    onMixTrack: (String, LocalSong, List<LocalSong>) -> Unit,
    shortcuts: HomeShortcutsState,
    onLibrary: (LibraryRoute) -> Unit,
    onOpenRecentlyAdded: () -> Unit,
    onRecoverMusicAccess: (() -> Unit)? = null,
    loading: Boolean = false,
    mixesUnavailable: Boolean = false
) {
    val historyReady by com.rex.rexy.data.local.MusicCollections.libraryReady.collectAsState()
    val showMixError = !loading && mixesUnavailable && library.isNotEmpty() && mixes.isEmpty()
    val preparingMixes = loading || (library.isNotEmpty() && mixes.isEmpty() && !showMixError)
    val savedScroll = rememberLazyListState()
    val scrollState = if (preparingMixes) rememberLazyListState() else savedScroll
    val recentSongs by ListeningHistoryStore.songs.collectAsState()

    val libraryByUri = remember(library) { library.songsByUri() }
    val visibleSongs = remember(recentSongs, libraryByUri) {
        recentSongs.mapNotNull { libraryByUri[it.uri] }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        if (onRecoverMusicAccess != null) {
            Column(
                Modifier.fillMaxSize().padding(horizontal = 20.dp)
                    .padding(top = 12.dp, bottom = LocalRexyBottomClearance.current.value)
            ) {
                HomeHeader(timeGreeting, onOpenSettings)
                MusicAccessPrompt("Music access needed.", onRecoverMusicAccess)
            }
            return@BoxWithConstraints
        }
        val bottomInset = WindowInsets.navigationBars
            .asPaddingValues()
            .calculateBottomPadding()

        val coverWidth = ((maxWidth - 40.dp) * .30f).coerceIn(101.dp, 156.dp)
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

        LazyColumn(
            state = scrollState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                bottom = LocalRexyBottomClearance.current.value
            )
        ) {
            item(key = "home-overview") {
                Column {
                    Spacer(Modifier.height(12.dp))

                    HomeHeader(
                        timeGreeting = timeGreeting,
                        onOpenSettings = onOpenSettings
                    )

                    Spacer(
                        Modifier.height(
                            28.dp - spacingReduction * 0.375f
                        )
                    )

                    val cardHeight = 194.dp
                    if (preparingMixes) Spacer(Modifier.height(cardHeight + 18.dp))
                    if (showMixError) {
                        Box(Modifier.height(cardHeight + 18.dp), contentAlignment = Alignment.CenterStart) {
                            Text("Listening history is temporarily unavailable.", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    HomeMixCarousel(
                        mixes = mixes,
                        pagerState = mixPagerState,
                        minCardHeight = cardHeight,
                        current = song,
                        onMixTrack = onMixTrack,
                        activeCollectionId = activeCollectionId,
                        isPlaying = isPlaying,
                        onToggleCollection = { id, queue ->
                            onToggleCollection(id, queue.map { libraryByUri[it.uri] ?: it })
                        }
                    )

                    if (preparingMixes || showMixError || mixes.isNotEmpty()) {
                        Spacer(Modifier.height(28.dp - spacingReduction * 0.375f))
                    }

                    HomeSectionTitle("Recently Played")

                    Spacer(
                        Modifier.height(
                            12.dp - spacingReduction * 0.125f
                        )
                    )

                    if (loading || (!historyReady && library.isNotEmpty())) {
                        Spacer(Modifier.height(coverWidth + 43.dp))
                    } else if (visibleSongs.isEmpty()) {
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
                                    playing = isPlaying && song?.uri == recent.uri,
                                    modifier = Modifier
                                        .width(coverWidth)
                                        .animateItem(
                                            fadeInSpec = tween(220),
                                            fadeOutSpec = tween(200),
                                            placementSpec = tween(280)
                                        ),
                                    onClick = {
                                        onSongSelected(recent, visibleSongs)
                                    }
                                )
                            }
                        }
                    }
                }
            }
            item(key = "home-collections") {
                HomeCollections(shortcuts, coverWidth * 1.43f, onLibrary, loading, onOpenRecentlyAdded)
            }
            item(key = "home-footer") { Spacer(Modifier.height(18.dp)) }
        }
    }
}

@Composable
private fun RecentSongTile(
    song: LocalSong,
    playing: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .homeClick(if (playing) "Pause" else "Play", onClick)
    ) {
        Box {
            LocalSongArtwork(
                song = song,
                iconSize = 28.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(12.dp))
            )
            Box(
                Modifier.align(Alignment.BottomEnd).padding(7.dp).size(26.dp)
                    .background(Color.Black.copy(alpha = .65f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                RexyPlayPauseIcon(playing, Color.White, Modifier.size(17.dp))
            }
        }

        Spacer(Modifier.height(7.dp))

        Text(
            text = song.displayTitle,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(Modifier.height(2.dp))

        Text(
            text = song.displayArtist,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
