package com.rex.rexy.ui.navigation

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** Hosts Rexy's top-level destinations and retains saveable state after each tab leaves composition. */
@Composable
internal fun RexyTabContent(selectedTab: RexyTab, content: @Composable (RexyTab) -> Unit) {
    val destinations = rememberSaveableStateHolder()
    val slide = with(LocalDensity.current) { 20.dp.roundToPx() }
    val layoutDirection = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1

    AnimatedContent(
        targetState = selectedTab,
        modifier = Modifier.fillMaxSize().imePadding(),
        contentAlignment = Alignment.Center,
        transitionSpec = {
            val direction = if (targetState.ordinal > initialState.ordinal) layoutDirection else -layoutDirection
            val enter = slideInHorizontally(tween(220)) { direction * slide } + fadeIn(tween(220))
            val exit = slideOutHorizontally(tween(200)) { -direction * slide } + fadeOut(tween(200))
            (enter togetherWith exit).using(null)
        },
        label = "Rexy tab transition"
    ) { tab ->
        destinations.SaveableStateProvider(tab.name) { content(tab) }
    }
}
