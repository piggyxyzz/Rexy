package com.rex.rexy.ui.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.unit.dp
import com.rex.rexy.feature.discover.DiscoverScreen
import com.rex.rexy.feature.home.HomeScreen
import com.rex.rexy.feature.library.LibraryScreen
import com.rex.rexy.feature.search.SearchScreen
import com.rex.rexy.playback.RexyPlaybackController
import com.rex.rexy.ui.navigation.RexyBottomBar
import com.rex.rexy.ui.navigation.RexyTab
import com.rex.rexy.ui.player.RexyMiniPlayer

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
                RexyTab.Home -> HomeScreen()
                RexyTab.Discover -> DiscoverScreen()
                RexyTab.Search -> SearchScreen()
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

        // Animated mini-player
        AnimatedVisibility(
            visible = playbackState.song != null,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(start = 14.dp, end = 14.dp, bottom = 96.dp),
            enter = fadeIn(tween(350)) +
                    scaleIn(
                        initialScale = 0.92f,
                        animationSpec = tween(
                            420,
                            easing = FastOutSlowInEasing
                        )
                    ) +
                    slideInVertically(
                        animationSpec = tween(
                            420,
                            easing = FastOutSlowInEasing
                        ),
                        initialOffsetY = { it / 2 }
                    ),
            exit = fadeOut(tween(220)) +
                    slideOutVertically(
                        animationSpec = tween(220),
                        targetOffsetY = { it / 2 }
                    )
        ) {
            RexyMiniPlayer(
                state = playbackState,
                onTogglePlayback = playbackController::togglePlayback
            )
        }
    }
}