package com.rex.rexy.ui.navigation

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Shared geometry for the floating navigation, mini-player and scrolling content. */
internal object RexyBottomChrome {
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
        if (bottomBarVisible) navigationFootprint + 12.dp else 16.dp

    fun contentClearance(
        bottomInset: Dp,
        bottomBarVisible: Boolean,
        miniPlayerVisible: Boolean
    ): Dp {
        val occupied = when {
            miniPlayerVisible -> miniPlayerOffset(bottomBarVisible) + miniPlayerHeight
            bottomBarVisible -> navigationFootprint
            else -> 0.dp
        }
        return bottomInset + occupied + contentGap
    }
}

/** Padding inside scroll content, not a fixed reduction of the scroll viewport. */
internal val LocalRexyBottomClearance = compositionLocalOf {
    RexyBottomChrome.contentClearance(
        bottomInset = 0.dp,
        bottomBarVisible = true,
        miniPlayerVisible = true
    )
}
