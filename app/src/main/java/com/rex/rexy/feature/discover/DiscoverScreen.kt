package com.rex.rexy.feature.discover

import com.rex.rexy.ui.navigation.LocalRexyBottomClearance
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rex.rexy.data.local.FavoritesStore
import com.rex.rexy.data.local.ListeningHistoryStore
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.ui.components.LocalSongArtwork
import java.util.Calendar
import kotlin.random.Random

private enum class DaySlot(val greeting: String, val mixName: String) {
    Morning("Good morning", "Morning mix"),
    Afternoon("Good afternoon", "Afternoon mix"),
    Evening("Good evening", "Evening mix"),
    Night("Still up?", "Late night mix")
}

private fun slotFor(hour: Int): DaySlot = when (hour) {
    in 5..11 -> DaySlot.Morning
    in 12..16 -> DaySlot.Afternoon
    in 17..21 -> DaySlot.Evening
    else -> DaySlot.Night
}

private data class DiscoverPicks(
    val slot: DaySlot,
    val mix: List<LocalSong>,
    val rediscover: List<LocalSong>,
    val topArtist: String?,
    val moreFromArtist: List<LocalSong>,
    val deepListens: List<LocalSong>
)

// Everything is seeded by day + time slot, so the mixes stay stable
// while you browse and refresh naturally as the day goes on.
private fun buildPicks(
    library: List<LocalSong>,
    history: List<LocalSong>,
    favorites: List<LocalSong>
): DiscoverPicks {
    val calendar = Calendar.getInstance()
    val slot = slotFor(calendar.get(Calendar.HOUR_OF_DAY))
    val seed = calendar.get(Calendar.YEAR) * 1000L +
            calendar.get(Calendar.DAY_OF_YEAR) * 4L +
            slot.ordinal

    val mix = library.shuffled(Random(seed)).take(30)

    val known = (history + favorites).map { it.uri }.toSet()
    val fresh = library.filter { it.uri !in known }
    val rediscover = (if (fresh.size >= 6) fresh else library)
        .shuffled(Random(seed + 1))
        .take(12)

    val topArtist = (history + favorites)
        .map { it.artist }
        .filter { it != "Unknown artist" }
        .groupingBy { it }
        .eachCount()
        .maxByOrNull { it.value }
        ?.key

    val moreFromArtist = topArtist
        ?.let { artist ->
            library
                .filter { it.artist == artist }
                .shuffled(Random(seed + 2))
                .take(12)
        }
        .orEmpty()

    val deepListens = library
        .filter { it.durationMs >= 6 * 60_000L }
        .shuffled(Random(seed + 3))
        .take(12)

    return DiscoverPicks(
        slot = slot,
        mix = mix,
        rediscover = rediscover,
        topArtist = topArtist,
        moreFromArtist = moreFromArtist,
        deepListens = deepListens
    )
}

@Composable
fun DiscoverScreen(
    library: List<LocalSong>,
    permissionGranted: Boolean,
    isLoading: Boolean,
    hasError: Boolean,
    onRequestMusicPermission: () -> Unit,
    onSongSelected: (LocalSong, List<LocalSong>) -> Unit,
    onPlayCollection: (List<LocalSong>) -> Unit
) {
    val history by ListeningHistoryStore.songs.collectAsState()
    val favorites by FavoritesStore.songs.collectAsState()

    val picks = remember(library, history, favorites) {
        buildPicks(library, history, favorites)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(bottom = LocalRexyBottomClearance.current)
    ) {
        Spacer(Modifier.height(12.dp))

        Column(Modifier.padding(horizontal = 20.dp)) {
            Text(
                text = picks.slot.greeting,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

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
            library.isEmpty() -> "empty"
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
                        MixCard(
                            title = picks.slot.mixName,
                            songs = picks.mix,
                            onPlay = { onPlayCollection(picks.mix) }
                        )

                        Spacer(Modifier.height(28.dp))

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
private fun MixCard(
    title: String,
    songs: List<LocalSong>,
    onPlay: () -> Unit
) {
    val shape = RoundedCornerShape(24.dp)
    val minutes = songs.sumOf { it.durationMs } / 60_000L

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .height(152.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outline
                    .copy(alpha = 0.6f),
                shape = shape
            )
            .clickable(onClick = onPlay)
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        CoverMosaic(
            songs = songs.take(4),
            modifier = Modifier.size(128.dp)
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Made for you",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = "${songs.size} songs · $minutes min",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            PlayPill()
        }
    }
}

@Composable
private fun CoverMosaic(
    songs: List<LocalSong>,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(16.dp)

    if (songs.size < 4) {
        songs.firstOrNull()?.let { song ->
            LocalSongArtwork(
                song = song,
                iconSize = 36.dp,
                modifier = modifier.clip(shape)
            )
        }
        return
    }

    Column(
        modifier = modifier.clip(shape),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        songs.chunked(2).forEach { pair ->
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                pair.forEach { song ->
                    LocalSongArtwork(
                        song = song,
                        iconSize = 20.dp,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                }
            }
        }
    }
}

@Composable
private fun PlayPill() {
    val fill = MaterialTheme.colorScheme.onSurface
    val content = MaterialTheme.colorScheme.background

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(fill)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        PlayTriangle(color = content)

        Text(
            text = "Play mix",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = content
        )
    }
}

@Composable
private fun PlayTriangle(color: Color) {
    Canvas(Modifier.size(10.dp)) {
        val path = Path().apply {
            moveTo(0f, 0f)
            lineTo(size.width, size.height / 2f)
            lineTo(0f, size.height)
            close()
        }

        drawPath(path, color)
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
