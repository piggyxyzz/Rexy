package com.rex.rexy.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp

/** Hosts stationary controls over a scrolling page whose content supplies its own clearance. */
@Composable
internal fun RexyFloatingPage(
    scrollOffset: () -> Int,
    modifier: Modifier = Modifier,
    header: @Composable () -> Unit,
    content: @Composable () -> Unit
) {
    val background = MaterialTheme.colorScheme.background
    val topInsets = WindowInsets.safeDrawing
    val headerHeight = remember { mutableIntStateOf(0) }
    Box(Modifier.fillMaxSize().background(background).then(modifier)) {
        content()
        RexyTopProtection(background, { headerHeight.intValue }, scrollOffset, topInsets)
        Box(
            Modifier.onSizeChanged { headerHeight.intValue = it.height }
                .windowInsetsPadding(topInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(start = 16.dp, top = 4.dp)
        ) {
            header()
        }
    }
}

/** Draws below the header and above its scrolling body. The spacer has no input or semantics. */
@Composable
internal fun RexyTopProtection(
    background: Color,
    headerBottom: () -> Int,
    scrollOffset: () -> Int,
    topInsets: WindowInsets? = null
) {
    Spacer(
        Modifier.fillMaxSize().drawWithCache {
            val fadeHeight = 32.dp.toPx()
            val revealDistance = 24.dp.toPx()
            val fade = Brush.verticalGradient(
                0f to background,
                0.25f to background.copy(alpha = 0.86f),
                0.55f to background.copy(alpha = 0.45f),
                0.82f to background.copy(alpha = 0.10f),
                1f to background.copy(alpha = 0f),
                endY = fadeHeight
            )
            onDrawBehind {
                val inset = (topInsets?.getTop(this) ?: 0).toFloat()
                val bottom = headerBottom().toFloat().coerceAtLeast(inset)
                val progress = (scrollOffset() / revealDistance).coerceIn(0f, 1f)
                if (inset > 0f) drawRect(background, size = Size(size.width, inset))
                if (bottom <= 0f || progress == 0f) return@onDrawBehind
                if (topInsets != null && bottom > inset) {
                    drawRect(
                        background,
                        topLeft = Offset(0f, inset),
                        size = Size(size.width, bottom - inset),
                        alpha = progress
                    )
                }
                // Translate the cached brush as a collapsing header changes height.
                translate(top = bottom) {
                    drawRect(fade, size = Size(size.width, fadeHeight), alpha = progress)
                }
            }
        }
    )
}

internal fun LazyListState.topScrollOffset(): Int =
    if (firstVisibleItemIndex == 0) firstVisibleItemScrollOffset else Int.MAX_VALUE
