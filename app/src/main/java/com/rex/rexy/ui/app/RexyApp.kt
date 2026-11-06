package com.rex.rexy.ui.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rex.rexy.ui.navigation.RexyTab
import com.rex.rexy.feature.home.HomeScreen
import com.rex.rexy.feature.discover.DiscoverScreen
import com.rex.rexy.feature.search.SearchScreen
import com.rex.rexy.feature.library.LibraryScreen
import com.rex.rexy.ui.navigation.RexyBottomBar
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.rex.rexy.playback.RexyPlaybackController

@Composable
fun RexyApp() {
    val context = LocalContext.current

    val playbackController = remember {
        RexyPlaybackController(context.applicationContext)
    }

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
    }
}