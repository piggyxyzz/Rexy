package com.rex.rexy.ui.navigation

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith

/** Shared push and pop motion for full-page detail navigation, based on Library → Playlists. */
internal fun detailTransition(direction: Int): ContentTransform =
    (slideInHorizontally(
        initialOffsetX = { direction * it / 5 },
        animationSpec = tween(300, easing = FastOutSlowInEasing)
    ) + fadeIn(tween(260, easing = FastOutSlowInEasing))) togetherWith
        (slideOutHorizontally(
            targetOffsetX = { -direction * it / 5 },
            animationSpec = tween(250, easing = FastOutSlowInEasing)
        ) + fadeOut(tween(220, easing = FastOutSlowInEasing)))
