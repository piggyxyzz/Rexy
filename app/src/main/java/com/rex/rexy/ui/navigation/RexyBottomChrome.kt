package com.rex.rexy.ui.navigation

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.compositionLocalOf
import com.rex.rexy.ui.theme.RexyColors
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp

/** Shared geometry for the floating navigation, mini-player and scrolling content. */
internal object RexyBottomChrome {
    fun navigationShadow(colors: ColorScheme): Dp =
        if (colors.background == RexyColors.LightBackground) 6.dp else 8.dp

    fun miniPlayerShadow(colors: ColorScheme): Dp =
        if (colors.background == RexyColors.LightBackground) 10.dp else 14.dp

    val navigationOuterPadding = 12.dp
    val navigationInnerPadding = 6.dp
    val navigationTabHeight = 48.dp
    val miniPlayerHeight = 68.dp
    val contentGap = 16.dp

    val navigationFootprint: Dp
        get() = navigationTabHeight +
            navigationInnerPadding * 2f +
            navigationOuterPadding * 2f

    fun miniPlayerOffset(bottomBarVisible: Boolean): Dp =
        miniPlayerOffset(if (bottomBarVisible) 1f else 0f)

    fun miniPlayerOffset(navigationFraction: Float): Dp =
        lerp(16.dp, navigationFootprint + 12.dp, navigationFraction)

    fun contentClearance(
        bottomInset: Dp,
        navigationFraction: Float,
        miniPlayerFraction: Float
    ): Dp {
        val navigationHeight = navigationFootprint * navigationFraction
        val playerTop = miniPlayerOffset(navigationFraction) + miniPlayerHeight
        val occupied = lerp(navigationHeight, playerTop, miniPlayerFraction)
        return bottomInset + occupied + contentGap
    }
}

/** Padding inside scroll content, not a fixed reduction of the scroll viewport. */
internal val LocalRexyBottomClearance = compositionLocalOf {
    RexyBottomChrome.contentClearance(
        bottomInset = 0.dp,
        navigationFraction = 1f,
        miniPlayerFraction = 1f
    )
}
