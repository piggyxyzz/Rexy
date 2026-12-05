package com.rex.rexy.ui.app

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import com.rex.rexy.feature.home.FavoritesScreen
import com.rex.rexy.feature.home.HomeScreen
import com.rex.rexy.data.local.FavoritesStore
import com.rex.rexy.feature.library.LibraryScreen
import com.rex.rexy.feature.search.SearchScreen
import com.rex.rexy.playback.RexyPlaybackController
import com.rex.rexy.ui.navigation.RexyBottomBar
import com.rex.rexy.ui.navigation.RexyTab
import com.rex.rexy.ui.player.RexyPlayerHost
import androidx.compose.runtime.mutableIntStateOf
import com.rex.rexy.feature.settings.SettingsScreen
import com.rex.rexy.feature.settings.CacheStorageScreen

@Composable
fun RexyApp() {
    val context = LocalContext.current

    val playbackController = remember {
        RexyPlaybackController(context.applicationContext)
    }

    val playbackState by playbackController.state.collectAsState()
    val favorites by FavoritesStore.songs.collectAsState()

    LaunchedEffect(context) {
        FavoritesStore.initialize(context.applicationContext)
    }

    DisposableEffect(playbackController) {
        onDispose {
            playbackController.release()
        }
    }

    var selectedTab by rememberSaveable {
        mutableStateOf(RexyTab.Home)
    }

    var showFavorites by rememberSaveable {
        mutableStateOf(false)
    }

    var showSettings by rememberSaveable {
        mutableStateOf(false)
    }

    var showStorage by rememberSaveable {
        mutableStateOf(false)
    }

    var libraryPage by rememberSaveable {
        mutableStateOf("overview")
    }

    val favoritesOpen =
        (selectedTab == RexyTab.Home && showFavorites) ||
                (selectedTab == RexyTab.Library &&
                        libraryPage == "favorites")

    BackHandler(
        enabled = selectedTab == RexyTab.Home &&
                (showFavorites || showSettings)
    ) {
        if (showSettings && showStorage) {
            showStorage = false
        } else if (showSettings) {
            showSettings = false
        } else {
            showFavorites = false
        }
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
        AnimatedContent(
            targetState = selectedTab,
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
            transitionSpec = {
                val direction = if (
                    targetState.ordinal > initialState.ordinal
                ) 1 else -1

                (
                        slideInHorizontally(
                            initialOffsetX = {
                                direction * it / 8
                            },
                            animationSpec = tween(280)
                        ) + fadeIn(
                            animationSpec = tween(260)
                        )
                        ) togetherWith (
                        slideOutHorizontally(
                            targetOffsetX = {
                                -direction * it / 8
                            },
                            animationSpec = tween(240)
                        ) + fadeOut(
                            animationSpec = tween(220)
                        )
                        )
            },
            label = "Rexy tab transition"
        ) { screenTab ->
            when (screenTab) {
                RexyTab.Home -> AnimatedContent(
                    targetState = when {
                        showSettings && showStorage -> "storage"
                        showSettings -> "settings"
                        showFavorites -> "favorites"
                        else -> "home"
                    },
                    modifier = Modifier.fillMaxSize(),
                    transitionSpec = {
                        val direction = if (
                            targetState == "home" ||
                            (
                                    initialState == "storage" &&
                                            targetState == "settings"
                                    )
                        ) -1 else 1
                        (slideInHorizontally(
                            initialOffsetX = { direction * it / 5 },
                            animationSpec = tween(260)
                        ) + fadeIn(tween(220))) togetherWith
                            (slideOutHorizontally(
                                targetOffsetX = { -direction * it / 5 },
                                animationSpec = tween(220)
                            ) + fadeOut(tween(190)))
                    },
                    label = "Favorites navigation"
                ) { destination ->
                    if (destination == "storage") {
                        CacheStorageScreen(
                            onBack = { showStorage = false }
                        )
                    } else if (destination == "settings") {
                        SettingsScreen(
                            onBack = { showSettings = false },
                            onOpenStorage = { showStorage = true }
                        )
                    } else if (destination == "favorites") {
                        FavoritesScreen(
                            songs = favorites,
                            currentSong = playbackState.song,
                            isPlaying = playbackState.isPlaying,
                            onBack = { showFavorites = false },
                            onSongSelected = playbackController::playOrPause,
                            onPlayAll = {
                                playbackController.playCollection(favorites)
                            }
                        )
                    } else {
                        HomeScreen(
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
                            onOpenFavorites = { showFavorites = true },
                            onOpenSettings = {
                                playerOpenRequest = 0
                                showSettings = true
                            },
                            onSongSelected = playbackController::playOrPause
                        )
                    }
                }
                RexyTab.Discover -> DiscoverScreen()
                RexyTab.Search -> SearchScreen(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    onSongSelected = playbackController::playOrPause
                )
                RexyTab.Library -> LibraryScreen(
                    page = libraryPage,
                    onPageChange = { libraryPage = it },
                    currentSong = playbackState.song,
                    isPlaying = playbackState.isPlaying,
                    onPlayCollection = playbackController::playCollection,
                    onSongSelected = playbackController::playOrPause
                )
            }
        }

        // Floating navigation
        if (!favoritesOpen && !showSettings) {
            RexyBottomBar(
                selectedTab = selectedTab,
                onTabSelected = {
                    selectedTab = it
                    showFavorites = false
                    libraryPage = "overview"
                },
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }

        // Shared mini-player / full-player surface
        AnimatedVisibility(
            visible = playbackState.song != null && !showSettings,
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
                onQueueTrackSelected = playbackController::playFromQueue,
                onQueueTrackMoved = playbackController::moveQueueTrack,
                bottomBarVisible = !favoritesOpen && !showSettings,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}