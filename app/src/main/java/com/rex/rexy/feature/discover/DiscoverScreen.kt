package com.rex.rexy.feature.discover

import com.rex.rexy.ui.navigation.LocalRexyBottomClearance
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.ListeningEvidence
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.feature.home.MostPlayedSection
import com.rex.rexy.feature.home.MOST_PLAYED_PREVIEW_LIMIT
import com.rex.rexy.ui.components.LocalSongArtwork
import com.rex.rexy.ui.components.RexyReaction

@Composable
internal fun DiscoverScreen(
    hasSongs: Boolean,
    picks: DiscoverPicks?,
    permissionGranted: Boolean,
    isLoading: Boolean,
    hasError: Boolean,
    onRequestMusicPermission: () -> Unit,
    onSongSelected: (LocalSong, List<LocalSong>) -> Unit,
    mostPlayed: List<LocalSong>,
    onOpenMostPlayed: () -> Unit,
    onExploreLibrary: () -> Unit,
    onMostPlayedSongSelected: (LocalSong) -> Unit,
    scrollState: ScrollState,
    statisticsLoading: Boolean = picks == null,
    statisticsUnavailable: Boolean = false
) {
    val ready = remember(picks, mostPlayed) {
        (picks as? DiscoverPicks.Ready)?.preferOutsideRankedPreview(mostPlayed.take(MOST_PLAYED_PREVIEW_LIMIT))
    }
    val destination = when {
        !permissionGranted -> DiscoverPage.Permission
        isLoading -> DiscoverPage.Loading
        hasError -> DiscoverPage.Error
        !hasSongs -> DiscoverPage.Empty
        ready == null && mostPlayed.isEmpty() && statisticsLoading -> DiscoverPage.Loading
        ready == null && mostPlayed.isEmpty() && statisticsUnavailable -> DiscoverPage.StatisticsError
        ready == null && mostPlayed.isEmpty() -> DiscoverPage.ColdStart
        else -> DiscoverPage.Content
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(scrollState)
            .padding(bottom = LocalRexyBottomClearance.current)
    ) {
        Spacer(Modifier.height(12.dp))

        Column(Modifier.padding(horizontal = 20.dp)) {
            Text(
                text = "Discover",
                style = MaterialTheme.typography.headlineSmall,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        Spacer(Modifier.height(20.dp))

        AnimatedContent(
            targetState = destination,
            modifier = Modifier.fillMaxWidth(),
            transitionSpec = {
                (fadeIn(tween(230)) togetherWith fadeOut(tween(190))).using(null)
            },
            label = "Discover content transition"
        ) { page ->
            Column(Modifier.fillMaxWidth()) {
                when (page) {
                    DiscoverPage.Permission -> {
                        Column(Modifier.padding(horizontal = 20.dp)) {
                            Text(
                                text = "Allow access to your music to get mixes and picks.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            Spacer(Modifier.height(16.dp))

                            Button(
                                onClick = { onRequestMusicPermission() }
                            ) {
                                Text("Allow music access")
                            }
                        }
                    }

                    DiscoverPage.Loading -> {
                        Column(Modifier.padding(horizontal = 20.dp)) {
                            CircularProgressIndicator()
                        }
                    }

                    DiscoverPage.Error -> {
                        Text(
                            text = "Unable to read your music library.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp)
                        )
                    }

                    DiscoverPage.StatisticsError -> {
                        Text(
                            text = "Listening history is temporarily unavailable.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp)
                        )
                    }

                    DiscoverPage.Empty -> {
                        Text(
                            text = "No local music found.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp)
                        )
                    }

                    DiscoverPage.ColdStart -> DiscoverColdStart(
                        noHistory = (picks as? DiscoverPicks.ColdStart)?.evidence == ListeningEvidence.NO_HISTORY,
                        onExploreLibrary = onExploreLibrary
                    )

                    DiscoverPage.Content -> Column(verticalArrangement = Arrangement.spacedBy(28.dp)) content@ {
                        if (mostPlayed.isNotEmpty()) {
                            Column(Modifier.padding(horizontal = 20.dp)) {
                                MostPlayedSection(mostPlayed, onOpenMostPlayed, onMostPlayedSongSelected)
                            }
                        }

                        if (ready == null && !statisticsLoading) {
                            if (statisticsUnavailable) {
                                Text("Listening history is temporarily unavailable.",
                                    modifier = Modifier.padding(horizontal = 20.dp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                TextButton(onClick = onExploreLibrary, modifier = Modifier.padding(horizontal = 12.dp)) {
                                    Text("Explore your library")
                                }
                            }
                        }
                        if (ready == null) return@content

                        if (ready.rediscover.isNotEmpty()) SongRail(
                            title = "Rediscover",
                            subtitle = "Songs you haven't played lately",
                            songs = ready.rediscover,
                            onSongSelected = onSongSelected
                        )

                        if (ready.topArtist != null && ready.moreFromArtist.isNotEmpty()) {
                            SongRail(
                                title = "More from ${ready.topArtist}",
                                subtitle = "More to explore in your library",
                                songs = ready.moreFromArtist,
                                onSongSelected = onSongSelected
                            )
                        }

                        if (ready.deepListens.isNotEmpty()) {
                            SongRail(
                                title = "Deep listens",
                                subtitle = "Long tracks, six minutes and up",
                                songs = ready.deepListens,
                                onSongSelected = onSongSelected
                            )
                        }
                    }
                }
            }
        }
    }
}

private enum class DiscoverPage { Permission, Loading, Error, StatisticsError, Empty, ColdStart, Content }

@Composable
private fun DiscoverColdStart(noHistory: Boolean, onExploreLibrary: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        RexyReaction(Modifier.size(108.dp))
        Spacer(Modifier.height(20.dp))
        Text(
            if (noHistory) "What are you looking at?\nWe just met." else "No recommendations yet",
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            color = colors.onSurface
        )
        if (noHistory) {
            Spacer(Modifier.height(12.dp))
            Text(
                "Play some music first. I'll figure out your taste along the way.",
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = colors.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(20.dp))
        Button(onClick = onExploreLibrary) { Text("Explore your library") }
    }
}

@Composable
private fun SongRail(
    title: String,
    subtitle: String,
    songs: List<LocalSong>,
    onSongSelected: (LocalSong, List<LocalSong>) -> Unit
) {
    Column {
        Column(
            modifier = Modifier.padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(Modifier.height(12.dp))

        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            items(songs, key = LocalSong::stableKey) { song ->
                RailCard(
                    song = song,
                    onClick = { onSongSelected(song, songs) }
                )
            }
        }
    }
}

@Composable
private fun RailCard(
    song: LocalSong,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(140.dp)
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        LocalSongArtwork(
            song = song,
            iconSize = 40.dp,
            modifier = Modifier
                .size(140.dp)
                .clip(RoundedCornerShape(16.dp))
        )

        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = song.displayTitle,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = song.displayArtist,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
