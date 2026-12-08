package com.rex.rexy.feature.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.feature.discover.DaySlot
import com.rex.rexy.ui.components.AtmosphericCard
import com.rex.rexy.ui.components.AtmosphericPalette

internal data class HomeMix(val slot: DaySlot, val songs: List<LocalSong>) {
    val durationMinutes = songs.sumOf { it.durationMs } / 60_000L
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
    onPlayCollection: (List<LocalSong>) -> Unit
) {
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
                    val palette = mixPalettes.getValue(mix.slot)
                    AtmosphericCard(
                        palette = palette,
                        modifier = Modifier.fillMaxWidth().heightIn(min = minCardHeight),
                        pageOffset = { pagerState.getOffsetDistanceInPages(index) }
                    ) {
                        Column(
                            Modifier.fillMaxWidth().heightIn(min = minCardHeight).padding(20.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text("Made for you", style = MaterialTheme.typography.labelLarge,
                                    color = palette.foreground.copy(alpha = 0.88f))
                                Text(mix.slot.mixName, style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.Bold, color = palette.foreground)
                                Text("${mix.songs.size} songs · ${mix.durationMinutes} min",
                                    style = MaterialTheme.typography.bodyMedium, color = palette.foreground)
                            }
                            Row(
                                Modifier.align(Alignment.CenterHorizontally)
                                    .padding(top = 12.dp)
                                    .clip(CircleShape)
                                    .background(palette.actionFill)
                                    .clickable(enabled = mixes.isNotEmpty(), role = Role.Button) {
                                        onPlayCollection(mix.songs)
                                    }
                                    .heightIn(min = 48.dp)
                                    .padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Canvas(Modifier.size(12.dp)) {
                                    val triangle = Path().apply {
                                        moveTo(size.width * 0.2f, 0f)
                                        lineTo(size.width, size.height / 2f)
                                        lineTo(size.width * 0.2f, size.height)
                                        close()
                                    }
                                    drawPath(triangle, palette.foreground)
                                }
                                Text("Play mix", style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold, color = palette.foreground)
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
