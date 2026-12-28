package com.rex.rexy.feature.discover

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import com.rex.rexy.R
import com.rex.rexy.playback.MemoryRadioCatalog
import com.rex.rexy.ui.components.AtmosphericCard
import com.rex.rexy.ui.components.AtmosphericPalette
import com.rex.rexy.ui.components.LocalSongArtwork
import com.rex.rexy.ui.components.SectionHeader
import com.rex.rexy.ui.player.RexyPlayPauseIcon
import com.rex.rexy.ui.player.formatPlaybackTime
import java.time.ZonedDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.combineTransform
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen

internal data class MemoryRadioContent(val collections: List<MemoryCollection> = emptyList(), val message: String? = null)

@Composable
@OptIn(ExperimentalCoroutinesApi::class)
internal fun rememberMemoryRadioContent(
    enabled: Boolean,
    visible: Boolean,
    lifecycle: Lifecycle?,
    now: () -> ZonedDateTime = ZonedDateTime::now
): State<MemoryRadioContent> {
    val app = LocalContext.current.applicationContext
    val isVisible = rememberUpdatedState(visible)
    val loading = MemoryRadioContent(message = "Finding saved moments…")
    return produceState(loading, app, enabled, lifecycle, now) {
        if (!enabled) {
            value = loading
            return@produceState
        }
        val resumed = lifecycle?.currentStateFlow?.map { it.isAtLeast(Lifecycle.State.RESUMED) } ?: flowOf(true)
        val clock = combine(snapshotFlow { isVisible.value }, resumed) { shown, foreground -> shown && foreground }
            .distinctUntilChanged()
            .flatMapLatest { active -> if (active) memoryRadioClock(app, now) else flowOf(null) }
        combineTransform(MemoryRadioCatalog.get(app).observe(), clock) { catalog, time ->
            if (time == null) return@combineTransform
            val collections = memoryCollections(catalog, time)
            emit(MemoryRadioContent(collections, when {
                collections.isNotEmpty() -> null
                catalog.savedCount > 0 -> "Saved moments will appear here when their audio is available."
                else -> "Play a song and tap Memory Drop in Now Playing, or save a moment from synced lyrics."
            }))
        }.distinctUntilChanged().flowOn(Dispatchers.Default).retryWhen { error, _ ->
            if (error !is Exception) return@retryWhen false
            emit(MemoryRadioContent(message = "Saved moments are temporarily unavailable."))
            delay(3_000)
            true
        }.collect { value = it }
    }
}

@Composable
internal fun MemoryRadioSection(
    content: MemoryRadioContent,
    activeCollectionId: String?,
    isPlaying: Boolean,
    railState: LazyListState = rememberLazyListState(),
    onCollectionSelected: (MemoryCollection) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val subtitle = activeCollectionId?.takeIf { id -> content.collections.none { it.id == id } }
            ?.let(::memoryCollectionTitle)
            ?.let { if (isPlaying) "Playing · $it" else "Paused · $it" }
        SectionHeader(
            title = "Memory Radio",
            modifier = Modifier.padding(horizontal = 20.dp),
            leadingIcon = painterResource(R.drawable.rexy_library_history),
            subtitle = subtitle
        )
        content.message?.let { message ->
            Text(
                message,
                modifier = Modifier.padding(horizontal = 20.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant
            )
        }
        if (content.collections.isEmpty()) return@Column
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val cardWidth = (maxWidth - if (content.collections.size == 1) 40.dp else 64.dp)
                .coerceIn(180.dp, 360.dp)
            LazyRow(
                state = railState,
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(content.collections, key = { it.id }) { collection ->
                    val selected = activeCollectionId == collection.id
                    MemoryRadioCard(collection, selected, selected && isPlaying, Modifier.width(cardWidth)) {
                        onCollectionSelected(collection)
                    }
                }
            }
        }
    }
}

@Composable
private fun MemoryRadioCard(
    collection: MemoryCollection,
    active: Boolean,
    playing: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val base = if (active) colors.primaryContainer else colors.tertiaryContainer
    val foreground = if (active) colors.onPrimaryContainer else colors.onTertiaryContainer
    val palette = AtmosphericPalette(
        base,
        lerp(base, foreground, 0.045f),
        foreground.copy(alpha = 0.06f),
        foreground,
        foreground
    )
    val action = when {
        playing -> "Pause"
        active -> "Resume"
        else -> "Play"
    }
    val count = collection.memoryIds.size
    val duration = if (collection.durationMs < 1000L) "< 0:01" else formatPlaybackTime(collection.durationMs)
    AtmosphericCard(palette, modifier) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(collection.title, style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold, color = palette.foreground)
                    Text(
                        "$count ${if (count == 1) "moment" else "moments"} · $duration",
                        style = MaterialTheme.typography.bodyMedium, color = palette.foreground
                    )
                }
                Box(Modifier.size(74.dp, 68.dp), contentAlignment = Alignment.Center) {
                    collection.artwork.asReversed().forEachIndexed { index, song ->
                        val behind = index < collection.artwork.lastIndex
                        LocalSongArtwork(
                            song, 23.dp,
                            Modifier.offset(x = if (behind) 9.dp else (-4).dp)
                                .rotate(if (behind) 12f else -5f)
                                .size(54.dp).clip(RoundedCornerShape(9.dp))
                        )
                    }
                }
            }
            Button(
                onClick = onClick,
                modifier = Modifier.semantics {
                    contentDescription = "$action ${collection.title}"
                    if (active) stateDescription = if (playing) "Playing" else "Paused"
                },
                colors = ButtonDefaults.buttonColors(containerColor = foreground, contentColor = base),
                contentPadding = PaddingValues(horizontal = 14.dp)
            ) {
                RexyPlayPauseIcon(playing, base, Modifier.padding(end = 6.dp).size(18.dp))
                Text(action)
            }
        }
    }
}
