package com.rex.rexy.ui.navigation

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import com.rex.rexy.ui.theme.isLight

/** Shared geometry for the floating navigation, mini-player and scrolling content. */
internal object RexyBottomChrome {
    fun navigationShadow(colors: ColorScheme): Dp =
        if (colors.isLight) 1.dp else 8.dp

    fun miniPlayerShadow(colors: ColorScheme): Dp =
        if (colors.isLight) 1.5.dp else 14.dp

    val navigationOuterPadding = 12.dp
    val navigationInnerPadding = 6.dp
    val navigationTabHeight = 48.dp
    val miniPlayerHeight = 68.dp
    val contentGap = 16.dp
    val controlGap = 10.dp

    val navigationFootprint: Dp
        get() = navigationTabHeight +
            navigationInnerPadding * 2f +
            navigationOuterPadding

    fun miniPlayerOffset(bottomBarVisible: Boolean): Dp =
        miniPlayerOffset(if (bottomBarVisible) 1f else 0f)

    fun miniPlayerOffset(navigationFraction: Float): Dp =
        lerp(16.dp, navigationFootprint + controlGap, navigationFraction)

    fun occupiedHeight(navigationFraction: Float, miniPlayerFraction: Float): Dp {
        val navigationHeight = navigationFootprint * navigationFraction
        val playerTop = miniPlayerOffset(navigationFraction) + miniPlayerHeight
        return lerp(navigationHeight, playerTop, miniPlayerFraction)
    }

    fun contentClearance(
        bottomInset: Dp,
        navigationFraction: Float,
        miniPlayerFraction: Float
    ): Dp {
        val occupied = occupiedHeight(navigationFraction, miniPlayerFraction)
        return bottomInset + occupied + contentGap * maxOf(navigationFraction, miniPlayerFraction)
    }
}

@Composable
internal fun RexyBottomProtection(
    bottomInset: Dp,
    navigationProgress: State<Float>,
    miniPlayerProgress: State<Float>
) {
    val background = MaterialTheme.colorScheme.background
    Spacer(
        Modifier.fillMaxSize().drawWithCache {
            val inset = bottomInset.toPx()
            val navigation = navigationProgress.value.coerceIn(0f, 1f)
            val player = miniPlayerProgress.value.coerceIn(0f, 1f)
            val occupied = RexyBottomChrome.occupiedHeight(navigation, player).toPx()
            val controlsTop = size.height - inset - occupied
            val fadeTop = controlsTop - RexyBottomChrome.contentGap.toPx() * maxOf(navigation, player)
            // The gradient clamps to the background color through the entire system inset.
            val fade = Brush.verticalGradient(
                0f to background.copy(alpha = 0f),
                0.25f to background.copy(alpha = 0.18f),
                0.6f to background.copy(alpha = 0.78f),
                1f to background,
                startY = fadeTop,
                endY = controlsTop + minOf(48.dp.toPx(), occupied)
            )
            onDrawBehind {
                if (occupied <= 0f) return@onDrawBehind
                val top = fadeTop.coerceAtLeast(0f)
                drawRect(fade, Offset(0f, top), Size(size.width, size.height - top))
            }
        }
    )
}

/** Padding inside scroll content, not a fixed reduction of the scroll viewport. */
internal val LocalRexyBottomClearance = compositionLocalOf<State<Dp>> {
    mutableStateOf(
        RexyBottomChrome.contentClearance(
            bottomInset = 0.dp,
            navigationFraction = 1f,
            miniPlayerFraction = 1f
        )
    )
}
