package com.rex.rexy.feature.library

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

@Composable
fun LibraryScreen() {
    var showLocalMusic by rememberSaveable {
        mutableStateOf(false)
    }

    BackHandler(enabled = showLocalMusic) {
        showLocalMusic = false
    }

    if (showLocalMusic) {
        LocalMusicScreen(
            onBack = {
                showLocalMusic = false
            }
        )
    } else {
        LibraryOverview(
            onLocalMusicClick = {
                showLocalMusic = true
            }
        )
    }
}