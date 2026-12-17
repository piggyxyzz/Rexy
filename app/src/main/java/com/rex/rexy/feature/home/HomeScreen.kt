package com.rex.rexy.feature.home

import com.rex.rexy.ui.app.MusicAccessPrompt
import com.rex.rexy.ui.navigation.RexyBottomChrome
import com.rex.rexy.ui.navigation.LocalRexyBottomClearance
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.rex.rexy.data.local.FavoritesStore
import com.rex.rexy.data.local.ListeningHistoryStore
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.ui.components.LocalSongArtwork
import com.rex.rexy.feature.library.LocalSongRow
import com.rex.rexy.ui.player.RexyOverflowMenu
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
    onRecentlyAddedSelected: (LocalSong, List<LocalSong>) -> Unit,
    onRecoverMusicAccess: (() -> Unit)? = null,
    loading: Boolean = false,
    mixesUnavailable: Boolean = false
) {
    val context = LocalContext.current

    val historyReady by com.rex.rexy.data.local.MusicCollections.libraryReady.collectAsState()
    val showMixError = !loading && mixesUnavailable && library.isNotEmpty() && mixes.isEmpty()
    val preparingMixes = loading || (library.isNotEmpty() && mixes.isEmpty() && !showMixError)
    val savedScroll = rememberLazyListState()
    val scrollState = if (preparingMixes) rememberLazyListState() else savedScroll
    val recentSongs by ListeningHistoryStore.songs.collectAsState()
    val recentlyAdded = remember(library) { library.recentlyAddedSongs() }
    val favoriteUris by FavoritesStore.favoriteUris.collectAsState()
    val menuTint = rememberUpdatedState(MaterialTheme.colorScheme.surfaceContainerHigh)

    val libraryByUri = remember(library) { library.associateBy { it.uri } }
    val visibleSongs = remember(recentSongs, song?.uri, libraryByUri) {
        recentSongs.filterNot { it.uri == song?.uri }.map { libraryByUri[it.uri] ?: it }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        if (onRecoverMusicAccess != null) {
            Column(
                Modifier.fillMaxSize().padding(horizontal = 20.dp)
                    .padding(top = 12.dp, bottom = LocalRexyBottomClearance.current)
            ) {
                HomeHeader(timeGreeting, onOpenSettings)
                MusicAccessPrompt("Music access needed.", onRecoverMusicAccess)
            }
            return@BoxWithConstraints
        }
        val bottomInset = WindowInsets.navigationBars
            .asPaddingValues()
            .calculateBottomPadding()

        val coverWidth = ((maxWidth - 76.dp) / 3.2f).coerceAtLeast(1.dp)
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
                bottom = LocalRexyBottomClearance.current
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

                    val cardHeight = if (availableHomeHeight < 600.dp) 240.dp else 252.dp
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
                                    modifier = Modifier
                                        .width(coverWidth)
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
            }
            if (recentlyAdded.isNotEmpty()) {
                item(key = "recently-added-title") {
                    Spacer(Modifier.height(28.dp))
                    HomeSectionTitle("Recently Added")
                    Spacer(Modifier.height(12.dp))
                }
                items(recentlyAdded, key = { it.uri.toString() }) { added ->
                    LocalSongRow(
                        song = added,
                        onClick = { onRecentlyAddedSelected(added, recentlyAdded) },
                        isCurrent = song?.uri == added.uri,
                        showDuration = false,
                        modifier = Modifier.animateItem(
                            fadeInSpec = tween(220),
                            fadeOutSpec = tween(200),
                            placementSpec = tween(280)
                        )
                    ) {
                        RexyOverflowMenu("Options for ${added.displayTitle}", menuTint, compact = true) {
                            val label = if (added.uri in favoriteUris) "Remove from favorites" else "Add to favorites"
                            RexyPopupItem(label) { FavoritesStore.toggle(context, added) }
                        }
                    }
                }
            }
            item(key = "home-footer") { Spacer(Modifier.height(18.dp)) }
        }
    }
}

internal fun List<LocalSong>.recentlyAddedSongs(): List<LocalSong> =
    fold(ArrayList<LocalSong>(6)) { newest, song ->
        val index = newest.indexOfFirst {
            song.dateAddedSeconds > it.dateAddedSeconds ||
                (song.dateAddedSeconds == it.dateAddedSeconds && song.id > it.id)
        }
        if (index >= 0) newest.add(index, song) else if (newest.size < 5) newest.add(song)
        if (newest.size > 5) newest.removeAt(5)
        newest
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
