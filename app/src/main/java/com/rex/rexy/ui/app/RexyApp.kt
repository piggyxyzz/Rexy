package com.rex.rexy.ui.app

import com.rex.rexy.ui.navigation.RexyBottomChrome
import com.rex.rexy.ui.navigation.LocalRexyBottomClearance
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.WindowInsets
import android.Manifest
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.LocalSongReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
import com.rex.rexy.feature.settings.BackupRestoreScreen

@Composable
fun RexyApp() {
    val context = LocalContext.current

    // Keep one library snapshot alive across tab changes.
    val musicPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }
    var musicPermissionGranted by remember(context, musicPermission) {
        mutableStateOf(context.checkSelfPermission(musicPermission) == PackageManager.PERMISSION_GRANTED)
    }
    var musicSongs by remember(context) { mutableStateOf<List<LocalSong>?>(null) }
    var musicReadFailed by remember(context) { mutableStateOf(false) }
    var musicRevision by remember(context) { mutableIntStateOf(0) }

    fun refreshMusicPermission(refresh: Boolean = false) {
        val granted = context.checkSelfPermission(musicPermission) == PackageManager.PERMISSION_GRANTED
        if (granted != musicPermissionGranted) {
            musicPermissionGranted = granted
            musicSongs = null
            musicReadFailed = false
        }
        if (granted && refresh) musicRevision++
    }

    val musicPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        refreshMusicPermission(refresh = true)
    }

    // Refresh after returning from Settings, permission dialogs, or other apps.
    DisposableEffect(context, musicPermission) {
        val lifecycle = findLifecycleOwner(context)?.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshMusicPermission(refresh = true)
            }
        }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer) }
    }

    // Refresh on local music additions, deletions, and metadata changes.
    DisposableEffect(context, musicPermissionGranted) {
        if (musicPermissionGranted) {
            val resolver = context.contentResolver
            val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    refreshMusicPermission(refresh = true)
                }
            }
            val registered = try {
                resolver.registerContentObserver(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, observer
                )
                true
            } catch (_: SecurityException) {
                refreshMusicPermission()
                false
            }
            onDispose { if (registered) resolver.unregisterContentObserver(observer) }
        } else {
            onDispose { }
        }
    }

    LaunchedEffect(context, musicPermissionGranted, musicRevision) {
        if (!musicPermissionGranted) {
            FavoritesStore.updateLibrary(context.applicationContext, emptyList())
            return@LaunchedEffect
        }
        try {
            val loaded = withContext(Dispatchers.IO) {
                LocalSongReader.read(context.applicationContext)
            }
            musicSongs = loaded
            FavoritesStore.updateLibrary(context.applicationContext, loaded)
            musicReadFailed = false
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            refreshMusicPermission()
            // Keep the previous usable list on transient refresh failures.
            musicReadFailed = musicPermissionGranted && musicSongs == null
        }
    }

    val musicLoading = musicPermissionGranted && musicSongs == null && !musicReadFailed

    val playbackController = remember {
        RexyPlaybackController(context.applicationContext)
    }

    val onDetailedProgressChanged = remember(playbackController) {
        playbackController::setDetailedProgressPolling
    }

    DisposableEffect(context, playbackController) {
        val lifecycle = findLifecycleOwner(context)?.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> playbackController.setUiVisible(true)
                Lifecycle.Event.ON_STOP -> playbackController.setUiVisible(false)
                else -> Unit
            }
        }

        lifecycle?.addObserver(observer)
        playbackController.setUiVisible(
            lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) ?: true
        )

        onDispose {
            lifecycle?.removeObserver(observer)
            playbackController.setUiVisible(false)
        }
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

    var showBackup by rememberSaveable {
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
        if (showSettings && showBackup) {
            showBackup = false
        } else if (showSettings && showStorage) {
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

    val bottomBarVisible = !favoritesOpen && !showSettings
    val miniPlayerVisible = playbackState.song != null && !showSettings
    val bottomInset = WindowInsets.navigationBars
        .asPaddingValues().calculateBottomPadding()
    val bottomClearance = RexyBottomChrome.contentClearance(
        bottomInset = bottomInset,
        bottomBarVisible = bottomBarVisible,
        miniPlayerVisible = miniPlayerVisible
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        CompositionLocalProvider(LocalRexyBottomClearance provides bottomClearance) {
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
                            showSettings && showBackup -> "backup"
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
                                        (initialState == "storage" || initialState == "backup") &&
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
                        if (destination == "backup") {
                            BackupRestoreScreen(
                                onBack = { showBackup = false }
                            )
                        } else if (destination == "storage") {
                            CacheStorageScreen(
                                onBack = { showStorage = false }
                            )
                        } else if (destination == "settings") {
                            SettingsScreen(
                                onBack = { showSettings = false },
                                onOpenStorage = { showStorage = true },
                                onOpenBackup = { showBackup = true }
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
                                    showStorage = false
                                    showBackup = false
                                    showSettings = true
                                },
                                onSongSelected = playbackController::playOrPause
                            )
                        }
                    }
                    RexyTab.Discover -> DiscoverScreen(
                        library = musicSongs.orEmpty(),
                        permissionGranted = musicPermissionGranted,
                        isLoading = musicLoading,
                        hasError = musicReadFailed,
                        onRequestMusicPermission = { musicPermissionLauncher.launch(musicPermission) },
                        onSongSelected = playbackController::playOrPause,
                        onPlayCollection = playbackController::playCollection
                    )
                    RexyTab.Search -> SearchScreen(
                        songs = musicSongs.orEmpty(),
                        permissionGranted = musicPermissionGranted,
                        isLoading = musicLoading,
                        hasError = musicReadFailed,
                        onRequestMusicPermission = { musicPermissionLauncher.launch(musicPermission) },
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
        }

        // Floating navigation
        if (bottomBarVisible) {
            RexyBottomBar(
                selectedTab = selectedTab,
                onTabSelected = {
                    refreshMusicPermission(refresh = musicReadFailed)
                    selectedTab = it
                    showFavorites = false
                    libraryPage = "overview"
                },
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }

        // Shared mini-player / full-player surface
        AnimatedVisibility(
            visible = miniPlayerVisible,
            modifier = Modifier.fillMaxSize(),
            enter = fadeIn(tween(280)),
            exit = fadeOut(tween(180))
        ) {
            RexyPlayerHost(
                state = playbackState,
                openRequest = playerOpenRequest,
                onTogglePlayback = playbackController::togglePlayback,
                onSeek = playbackController::seekTo,
                readLyricPosition = playbackController::lyricPosition,
                onSkipPrevious = playbackController::skipPrevious,
                onSkipNext = playbackController::skipNext,
                onQueueTrackSelected = playbackController::playFromQueue,
                onQueueTrackMoved = playbackController::moveQueueTrack,
                onDetailedProgressChanged = onDetailedProgressChanged,
                bottomBarVisible = bottomBarVisible,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

private tailrec fun findLifecycleOwner(context: Context): LifecycleOwner? = when {
    context is LifecycleOwner -> context
    context is ContextWrapper && context.baseContext !== context ->
        findLifecycleOwner(context.baseContext)
    else -> null
}
