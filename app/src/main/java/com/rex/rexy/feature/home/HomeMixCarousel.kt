package com.rex.rexy.feature.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.lerp
import androidx.compose.foundation.shape.RoundedCornerShape
import com.rex.rexy.ui.components.LocalSongArtwork
import com.rex.rexy.ui.player.rememberArtworkAccent
import com.rex.rexy.ui.player.RexyPlayerSheet
import com.rex.rexy.feature.library.LocalSongRow
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.feature.discover.DaySlot
import com.rex.rexy.ui.components.AtmosphericCard
import com.rex.rexy.ui.components.AtmosphericPalette
import com.rex.rexy.ui.player.RexyPlayPauseIcon

internal data class HomeMix(val slot: DaySlot, val songs: List<LocalSong>, val seed: Long) {
    val playbackId = "mix:${slot.name}:$seed"
}

private val mixPalettes = mapOf(
    DaySlot.Morning to AtmosphericPalette(
        Color(0xFFF5E5D1), Color(0xFFD9A78F), Color(0xDDF9CFAD),
        Color(0xFF31231D), Color(0x60FFF7EC)
    ),
    DaySlot.Afternoon to AtmosphericPalette(
        Color(0xFFF3D5A1), Color(0xFFCC9657), Color(0xE6FBE0A3),
        Color(0xFF332416), Color(0x55FFF4D6)
    ),
    DaySlot.Evening to AtmosphericPalette(
        Color(0xFF46334D), Color(0xFF774C51), Color(0x80DE956A),
        Color(0xFFFFF4EA), Color(0x260F0914)
    ),
    DaySlot.Night to AtmosphericPalette(
        Color(0xFF151D36), Color(0xFF26375A), Color(0xBE627EA5),
        Color(0xFFF2F5FC), Color(0x32D8E4FC)
    )
)

@Composable
internal fun HomeMixCarousel(
    mixes: List<HomeMix>,
    pagerState: PagerState,
    minCardHeight: Dp,
    current: LocalSong?,
    onMixTrack: (String, LocalSong, List<LocalSong>) -> Unit,
    activeCollectionId: String?,
    isPlaying: Boolean,
    onToggleCollection: (String, List<LocalSong>) -> Unit
) {
    var preview by remember { mutableStateOf<HomeMix?>(null) }
    preview?.let { mix ->
        RexyPlayerSheet(mix.slot.mixName, rememberUpdatedState(MaterialTheme.colorScheme.surface),
            onDismiss = { preview = null }) { close ->
            LazyColumn {
                items(mix.songs) { track ->
                    LocalSongRow(track, {
                        onMixTrack(mix.playbackId, track, mix.songs)
                        close()
                    }, isCurrent = track.uri == current?.uri)
                }
            }
        }
    }
    // Keep the last pages available during the exit fade.
    val lastMixes = remember { androidx.compose.runtime.mutableStateOf(mixes) }
    androidx.compose.runtime.SideEffect { if (mixes.isNotEmpty()) lastMixes.value = mixes }
    val visibleMixes = mixes.ifEmpty { lastMixes.value }
    AnimatedVisibility(mixes.isNotEmpty(), enter = fadeIn(tween(230)), exit = fadeOut(tween(190))) {
        if (visibleMixes.isNotEmpty()) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxWidth(),
                    pageSpacing = 12.dp,
                    verticalAlignment = Alignment.Top,
                    key = { visibleMixes[it].slot }
                ) { index ->
                    val mix = visibleMixes[index]
                    val active = activeCollectionId == mix.playbackId
                    val playing = active && isPlaying
                    val base = mixPalettes.getValue(mix.slot)
                    val covers = remember(mix) { mix.songs.distinctBy { it.displayAlbumKey }.take(3).reversed() }
                    val accent = covers.lastOrNull()?.let { rememberArtworkAccent(it) }
                    val palette = if (accent == null) base else base.copy(
                        light = lerp(base.light, accent, .65f),
                        bottom = lerp(base.bottom, accent, .18f)
                    )
                    AtmosphericCard(
                        palette = palette,
                        modifier = Modifier.fillMaxWidth().heightIn(min = minCardHeight),
                        pageOffset = { pagerState.getOffsetDistanceInPages(index) }
                    ) {
                        BoxWithConstraints(
                            Modifier.align(Alignment.CenterEnd).fillMaxWidth(.51f)
                                .height(minCardHeight).homeClick("Open ${mix.slot.mixName}") { preview = mix },
                            contentAlignment = Alignment.Center
                        ) {
                            val side = (maxWidth * .56f).coerceAtMost(115.dp)
                            covers.forEachIndexed { i, track ->
                                val layer = covers.lastIndex - i
                                val x = when (layer) { 2 -> .22f; 1 -> -.19f; else -> .01f }
                                val y = when (layer) { 2 -> -.13f; 1 -> .09f; else -> .01f }
                                val angle = when (layer) { 2 -> 14f; 1 -> -12f; else -> 3f }
                                LocalSongArtwork(track, 32.dp, Modifier.size(side).offset(side * x, side * y)
                                    .rotate(angle).shadow(10.dp, RoundedCornerShape(10.dp)))
                            }
                        }
                        Column(
                            Modifier.fillMaxWidth(.53f).heightIn(min = minCardHeight).padding(start = 18.dp, top = 18.dp, bottom = 18.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text("Made for you", style = MaterialTheme.typography.labelLarge,
                                    color = palette.foreground.copy(alpha = 0.88f))
                                Text(mix.slot.mixName, style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.Bold, color = palette.foreground)
                            }
                            HomeMixButton(active, playing, palette) {
                                onToggleCollection(mix.playbackId, mix.songs)
                            }
                        }
                    }
                }
                Row(
                    Modifier.padding(top = 12.dp).clearAndSetSemantics {
                        stateDescription = "Mix ${pagerState.currentPage + 1} of ${visibleMixes.size}"
                    },
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val colors = MaterialTheme.colorScheme
                    visibleMixes.indices.forEach { index ->
                        val selected = index == pagerState.currentPage
                        val width by animateDpAsState(if (selected) 18.dp else 6.dp, tween(200), label = "Mix indicator")
                        Box(Modifier.size(width, 6.dp).background(
                            colors.onSurface.copy(alpha = if (selected) 0.85f else 0.25f), CircleShape
                        ))
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeMixButton(
    active: Boolean,
    playing: Boolean,
    palette: AtmosphericPalette,
    onClick: () -> Unit
) {
    val label = when {
        playing -> "Pause mix"
        active -> "Resume"
        else -> "Play mix"
    }
    Row(
        Modifier.padding(top = 10.dp)
            .clip(CircleShape)
            .background(palette.foreground)
            .homeClick(action = onClick)
            .animateContentSize(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                    visibilityThreshold = IntSize(1, 1)
                ),
                alignment = Alignment.CenterStart
            )
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        RexyPlayPauseIcon(playing, palette.top, Modifier.size(18.dp))
        val labelStyle = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
        HomeMixButtonLabel(label, labelStyle, palette.top)
    }
}

@Composable
private fun HomeMixButtonLabel(label: String, style: TextStyle, color: Color) {
    Layout(
        modifier = Modifier.clearAndSetSemantics { text = AnnotatedString(label) },
        content = {
            Text(label, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Crossfade(
                targetState = label,
                animationSpec = tween(180),
                label = "Mix button label"
            ) { displayedLabel ->
                Text(displayedLabel, style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    ) { measurables, constraints ->
        // The outgoing label can still be wider than the new label during the crossfade.
        val target = measurables[0].measure(constraints)
        val visible = measurables[1].measure(constraints)
        layout(target.width, target.height) { visible.placeRelative(0, 0) }
    }
}
