package com.rex.rexy.ui.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.rex.rexy.feature.discover.DiscoverScreen
import com.rex.rexy.feature.home.HomeScreen
import com.rex.rexy.feature.library.LibraryScreen
import com.rex.rexy.feature.search.SearchScreen
import com.rex.rexy.playback.RexyPlaybackController
import com.rex.rexy.ui.navigation.RexyBottomBar
import com.rex.rexy.ui.navigation.RexyTab
import com.rex.rexy.ui.player.RexyPlayerHost
import androidx.compose.runtime.mutableIntStateOf

@Composable
fun RexyApp() {
    val context = LocalContext.current

    val playbackController = remember {
        RexyPlaybackController(context.applicationContext)
    }

    val playbackState by playbackController.state.collectAsState()

    DisposableEffect(playbackController) {
        onDispose {
            playbackController.release()
        }
    }

    var selectedTab by rememberSaveable {
        mutableStateOf(RexyTab.Home)
    }

    var searchQuery by rememberSaveable {
        mutableStateOf("")
    }

    var playerOpenRequest by remember {
        mutableIntStateOf(0)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Screen content
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            when (selectedTab) {
                RexyTab.Home -> HomeScreen(
                    song = playbackState.song,
                    isPlaying = playbackState.isPlaying,
                    positionMs = playbackState.positionMs,
                    durationMs = playbackState.durationMs,
                    onTogglePlayback = playbackController::togglePlayback,
                    onOpenLibrary = {
                        selectedTab = RexyTab.Library
                    },
                    onOpenPlayer = {
                        if (playbackState.song != null) {
                            playerOpenRequest++
                        }
                    },
                    onSongSelected = playbackController::playOrPause
                )
                RexyTab.Discover -> DiscoverScreen()
                RexyTab.Search -> SearchScreen(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    onSongSelected = playbackController::playOrPause
                )
                RexyTab.Library -> LibraryScreen(
                    onSongSelected = playbackController::playOrPause
                )
            }
        }

        // Floating navigation
        RexyBottomBar(
            selectedTab = selectedTab,
            onTabSelected = { selectedTab = it },
            modifier = Modifier.align(Alignment.BottomCenter)
        )

        // Shared mini-player / full-player surface
        AnimatedVisibility(
            visible = playbackState.song != null,
            modifier = Modifier.fillMaxSize(),
            enter = fadeIn(tween(280)),
            exit = fadeOut(tween(180))
        ) {
            RexyPlayerHost(
                state = playbackState,
                openRequest = playerOpenRequest,
                onTogglePlayback = playbackController::togglePlayback,
                onSeek = playbackController::seekTo,
                onSkipPrevious = playbackController::skipPrevious,
                onSkipNext = playbackController::skipNext,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}