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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.feature.home.MostPlayedSection
import com.rex.rexy.ui.components.LocalSongArtwork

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
    onMostPlayedSongSelected: (LocalSong) -> Unit,
    scrollState: ScrollState
) {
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

        val destination = when {
            !permissionGranted -> "permission"
            isLoading -> "loading"
            hasError -> "error"
            !hasSongs -> "empty"
            picks == null -> "loading"
            else -> "content"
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
                    "permission" -> {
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

                    "loading" -> {
                        Column(Modifier.padding(horizontal = 20.dp)) {
                            CircularProgressIndicator()
                        }
                    }

                    "error" -> {
                        Text(
                            text = "Unable to read your music library.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp)
                        )
                    }

                    "empty" -> {
                        Text(
                            text = "No local music found.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp)
                        )
                    }

                    else -> {
                        if (mostPlayed.isNotEmpty()) {
                            Column(Modifier.padding(horizontal = 20.dp)) {
                                MostPlayedSection(mostPlayed, onOpenMostPlayed, onMostPlayedSongSelected)
                            }
                            Spacer(Modifier.height(28.dp))
                        }

                        if (picks == null) return@AnimatedContent

                        SongRail(
                            title = "Rediscover",
                            subtitle = "Songs you haven't played lately",
                            songs = picks.rediscover,
                            onSongSelected = onSongSelected
                        )

                        if (picks.topArtist != null &&
                            picks.moreFromArtist.size >= 3
                        ) {
                            Spacer(Modifier.height(28.dp))

                            SongRail(
                                title = "More from ${picks.topArtist}",
                                subtitle = "An artist you keep coming back to",
                                songs = picks.moreFromArtist,
                                onSongSelected = onSongSelected
                            )
                        }

                        if (picks.deepListens.size >= 3) {
                            Spacer(Modifier.height(28.dp))

                            SongRail(
                                title = "Deep listens",
                                subtitle = "Long tracks, six minutes and up",
                                songs = picks.deepListens,
                                onSongSelected = onSongSelected
                            )
                        }
                    }
                }
            }
        }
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
            items(songs, key = { it.uri.toString() }) { song ->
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
                text = song.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = song.artist,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
