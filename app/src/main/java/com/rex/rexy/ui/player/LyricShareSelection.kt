package com.rex.rexy.ui.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rex.rexy.ui.theme.RexyFontFamily

internal const val MAX_SHARED_LYRIC_LINES = 4

internal fun adjustLyricShareSelection(current: IntRange, index: Int): IntRange = when {
    index == current.first && current.first != current.last -> (current.first + 1)..current.last
    index == current.last && current.first != current.last -> current.first until current.last
    index in current -> current
    index < current.first && current.last - index < MAX_SHARED_LYRIC_LINES -> index..current.last
    index > current.last && index - current.first < MAX_SHARED_LYRIC_LINES -> current.first..index
    else -> index..index
}

@Composable
internal fun SelectableShareLyric(line: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val background by animateColorAsState(
        if (selected) colors.onSurface.copy(alpha = 0.12f) else Color.Transparent,
        tween(180),
        label = "Lyric selection"
    )
    val foreground by animateColorAsState(
        if (selected) colors.onSurface else colors.onSurfaceVariant,
        tween(180),
        label = "Selected lyric foreground"
    )
    val shape = RoundedCornerShape(12.dp)
    Text(
        text = line,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(shape)
            .background(background).selectable(selected = selected, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        fontFamily = RexyFontFamily,
        fontSize = 25.sp,
        lineHeight = 33.sp,
        fontWeight = FontWeight.Bold,
        color = foreground
    )
}

@Composable
internal fun PlainLyrics(
    text: String,
    panelTint: State<Color>,
    shareSelection: IntRange?,
    onShare: (Int) -> Unit,
    onSelectLine: (Int) -> Unit,
    shareEnabled: Boolean
) {
    val colors = MaterialTheme.colorScheme
    val lines = remember(text) { text.lineSequence().filter { it.isNotBlank() }.toList() }
    val listState = rememberLazyListState()
    val selecting = shareSelection != null
    val initialSelection = remember(selecting) { shareSelection?.first }
    LaunchedEffect(initialSelection) {
        if (initialSelection != null && listState.layoutInfo.visibleItemsInfo.none { it.index == initialSelection + 1 }) {
            listState.scrollToItem(initialSelection + 1)
        }
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = if (selecting) 12.dp else 20.dp),
        verticalArrangement = Arrangement.spacedBy(if (selecting) 8.dp else 22.dp)
    ) {
        item {
            Text(
                "Unsynchronized lyrics",
                fontSize = 12.sp,
                color = colors.onSurface.copy(alpha = 0.55f)
            )
        }
        itemsIndexed(lines) { index, line ->
            if (selecting) {
                SelectableShareLyric(line, index in requireNotNull(shareSelection)) { onSelectLine(index) }
            } else {
                val menu = rememberRexyPopupState()
                Box {
                    Text(
                        line,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).combinedClickable(
                            onClick = menu::open,
                            onClickLabel = "Lyric options",
                            onLongClickLabel = "Lyric options",
                            onLongClick = menu::open
                        ),
                        fontSize = 27.sp,
                        lineHeight = 35.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = RexyFontFamily,
                        color = colors.onSurface.copy(alpha = 0.85f)
                    )
                    Box(Modifier.align(Alignment.TopEnd).size(34.dp)) {
                        RexyAnimatedPopup(menu, panelTint) {
                            RexyPopupItem("Share lyrics", enabled = shareEnabled) { onShare(index) }
                        }
                    }
                }
            }
        }
    }
}
