package com.rex.rexy.feature.library

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.rex.rexy.data.local.LocalSong

@Composable
fun LibraryScreen(
    onSongSelected: (LocalSong, List<LocalSong>) -> Unit
) {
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
            },
            onSongSelected = onSongSelected
        )
    } else {
        LibraryOverview(
            onLocalMusicClick = {
                showLocalMusic = true
            }
        )
    }
}