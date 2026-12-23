package com.rex.rexy.ui.navigation

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith

internal fun detailTransition(
    direction: Int,
    enterDurationMillis: Int = 260,
    exitDurationMillis: Int = 220
): ContentTransform =
    (slideInHorizontally(
        initialOffsetX = { direction * it / 5 },
        animationSpec = tween(enterDurationMillis)
    ) + fadeIn(tween(enterDurationMillis - 40))) togetherWith
        (slideOutHorizontally(
            targetOffsetX = { -direction * it / 5 },
            animationSpec = tween(exitDurationMillis)
        ) + fadeOut(tween(exitDurationMillis - 30)))
