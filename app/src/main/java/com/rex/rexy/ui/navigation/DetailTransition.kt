package com.rex.rexy.ui.navigation

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith

internal fun detailTransition(direction: Int): ContentTransform =
    (slideInHorizontally(
        initialOffsetX = { direction * it / 5 },
        animationSpec = tween(260)
    ) + fadeIn(tween(220))) togetherWith
        (slideOutHorizontally(
            targetOffsetX = { -direction * it / 5 },
            animationSpec = tween(220)
        ) + fadeOut(tween(190)))
