package com.rex.rexy.feature.discover

import com.rex.rexy.ui.app.MusicAccessPrompt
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
    statisticsUnavailable: Boolean = false,
    memoryRadio: (@Composable () -> Unit)? = null
) {
    val ready = remember(picks, mostPlayed) {
        (picks as? DiscoverPicks.Ready)?.preferOutsideRankedPreview(mostPlayed.take(MOST_PLAYED_PREVIEW_LIMIT))
    }
    val destination = when {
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
            .then(if (permissionGranted) Modifier.verticalScroll(scrollState) else Modifier)
            .padding(bottom = LocalRexyBottomClearance.current.value)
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

        if (!permissionGranted) {
            MusicAccessPrompt(
                "Hard to discover what we can’t access.",
                onRequestMusicPermission,
                Modifier.padding(horizontal = 20.dp)
            )
            return@Column
        }

        if (memoryRadio != null) {
            memoryRadio()
            Spacer(Modifier.height(28.dp))
        }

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
                        picks = picks,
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
                                Column(Modifier.padding(horizontal = 20.dp)) {
                                    Text(
                                        "No other picks right now.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    TextButton(onClick = onExploreLibrary) { Text("Explore your library") }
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
                                subtitle = if (ready.artistUsesFamiliarSongs) "Tracks you play less often"
                                    else "More to explore in your library",
                                songs = ready.moreFromArtist,
                                onSongSelected = onSongSelected
                            )
                        }

                        if (ready.hiddenGems.isNotEmpty()) SongRail(
                            title = "Hidden gems",
                            subtitle = "Overlooked tracks in your library",
                            songs = ready.hiddenGems,
                            onSongSelected = onSongSelected
                        )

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

private enum class DiscoverPage { Loading, Error, StatisticsError, Empty, ColdStart, Content }

@Composable
private fun DiscoverColdStart(picks: DiscoverPicks?, onExploreLibrary: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val (title, message) = when {
        picks == DiscoverPicks.NoEligiblePicks ->
            "No new picks right now" to "Explore your library for something to play."
        (picks as? DiscoverPicks.ColdStart)?.evidence == ListeningEvidence.NO_HISTORY ->
            "Your listening starts here" to "Play a song you like to start getting picks from your library."
        else ->
            "No recommendations yet" to "Listen a little longer to a song you like to help Rexy learn your taste."
    }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        RexyReaction(Modifier.size(108.dp))
        Spacer(Modifier.height(20.dp))
        Text(
            title,
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            color = colors.onSurface
        )
        Spacer(Modifier.height(12.dp))
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = colors.onSurfaceVariant
        )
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
                modifier = Modifier.semantics { heading() },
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
