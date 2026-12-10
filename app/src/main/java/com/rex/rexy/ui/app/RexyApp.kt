package com.rex.rexy.ui.app

import com.rex.rexy.ui.navigation.RexyBottomChrome
import com.rex.rexy.ui.navigation.LocalRexyBottomClearance
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.WindowInsets
import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.core.app.ActivityCompat
import androidx.core.view.WindowCompat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.LocalSongReader
import com.rex.rexy.data.local.LocalArtworkReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.SideEffect
import com.rex.rexy.data.settings.Appearance
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.rex.rexy.data.local.ListeningHistoryStore
import com.rex.rexy.feature.discover.DiscoverScreen
import com.rex.rexy.feature.discover.observeDiscoverPicks
import com.rex.rexy.feature.home.HomeScreen
import com.rex.rexy.feature.home.rememberHomeMixes
import com.rex.rexy.feature.discover.DaySlot
import com.rex.rexy.feature.discover.slotFor
import androidx.compose.foundation.pager.rememberPagerState
import java.util.Calendar
import com.rex.rexy.feature.home.MostPlayedScreen
import com.rex.rexy.data.local.FavoritesStore
import com.rex.rexy.data.local.RexyDatabase
import com.rex.rexy.data.local.observeMostPlayed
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
import com.rex.rexy.feature.onboarding.OnboardingStage
import com.rex.rexy.feature.onboarding.OnboardingState
import com.rex.rexy.feature.onboarding.RexyOnboarding
import com.rex.rexy.feature.onboarding.preparationFinished

@Composable
fun RexyApp(
    replayOnboarding: Boolean,
    darkTheme: Boolean,
    appearance: Appearance,
    onAppearanceChange: (Appearance) -> Unit
) {
    val context = LocalContext.current
    var selectedTab by rememberSaveable { mutableStateOf(RexyTab.Home) }
    var onboardingStage by rememberSaveable(replayOnboarding) {
        mutableStateOf(if (replayOnboarding) OnboardingStage.Welcome else OnboardingState.load(context))
    }
    var lastOnboardingStage by rememberSaveable(replayOnboarding) {
        mutableStateOf(onboardingStage)
    }
    val onboardingActive = onboardingStage != OnboardingStage.Complete
    val onboardingVisibility = remember { MutableTransitionState(onboardingActive) }
    onboardingVisibility.targetState = onboardingActive
    val view = LocalView.current
    val onboardingOnScreen = onboardingVisibility.currentState || onboardingVisibility.targetState
    SideEffect {
        findActivity(context)?.window?.let { window ->
            val insets = WindowCompat.getInsetsController(window, view)
            val useDarkIcons = !darkTheme && !onboardingOnScreen
            insets.isAppearanceLightStatusBars = useDarkIcons
            insets.isAppearanceLightNavigationBars = useDarkIcons
        }
    }

    fun advanceOnboarding(next: OnboardingStage) {
        if (next == OnboardingStage.Complete) selectedTab = RexyTab.Home
        else lastOnboardingStage = next
        if (!replayOnboarding) OnboardingState.save(context, next)
        onboardingStage = next
    }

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

    var requestingMusicPermission by remember { mutableStateOf(false) }
    val musicPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        requestingMusicPermission = false
        OnboardingState.markMusicRequested(context)
        refreshMusicPermission(refresh = true)
        if (onboardingStage.canRequestMusic) {
            advanceOnboarding(
                if (musicPermissionGranted) OnboardingStage.Preparing else OnboardingStage.Complete
            )
        }
    }

    fun requestMusicAccess() {
        if (requestingMusicPermission) return
        refreshMusicPermission()
        if (musicPermissionGranted) {
            if (onboardingStage.canRequestMusic) advanceOnboarding(OnboardingStage.Preparing)
            return
        }

        val activity = findActivity(context)
        val requiresSettings = activity != null && OnboardingState.hasRequestedMusic(context) &&
            !ActivityCompat.shouldShowRequestPermissionRationale(activity, musicPermission)
        if (requiresSettings) {
            if (onboardingActive) advanceOnboarding(OnboardingStage.Complete)
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            )
        } else {
            requestingMusicPermission = true
            musicPermissionLauncher.launch(musicPermission)
        }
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
                    LocalArtworkReader.invalidateSources()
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
    LaunchedEffect(onboardingStage, musicPermissionGranted, musicLoading, musicReadFailed) {
        if (onboardingStage == OnboardingStage.Preparing &&
            preparationFinished(musicPermissionGranted, musicLoading, musicReadFailed)
        ) {
            advanceOnboarding(OnboardingStage.Complete)
        }
    }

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

    LaunchedEffect(context) {
        FavoritesStore.initialize(context.applicationContext)
    }

    DisposableEffect(playbackController) {
        onDispose {
            playbackController.release()
        }
    }

    var showMostPlayed by rememberSaveable { mutableStateOf(false) }
    val discoverLibrary = remember(context) { snapshotFlow { musicSongs.orEmpty() } }
    val discoverPicks by remember(discoverLibrary) {
        observeDiscoverPicks(discoverLibrary, ListeningHistoryStore.songs, FavoritesStore.songs)
    }.collectAsState(initial = null)
    val mostPlayed by remember(context, discoverLibrary) {
        observeMostPlayed(discoverLibrary) {
            RexyDatabase.create(context.applicationContext).playEvents()
        }
    }.collectAsState(initial = emptyList())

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

    val initialMix = remember { slotFor(Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) }
    val homeMixPager = rememberPagerState(initialPage = initialMix.ordinal) { DaySlot.entries.size }
    val homeMixes = rememberHomeMixes(
        if (musicPermissionGranted && !musicLoading && !musicReadFailed) musicSongs.orEmpty() else emptyList()
    )
    val favoritesOpen = selectedTab == RexyTab.Library && libraryPage == "favorites"

    BackHandler(
        enabled = !onboardingActive && selectedTab == RexyTab.Home &&
                showSettings
    ) {
        if (showSettings && showBackup) {
            showBackup = false
        } else if (showSettings && showStorage) {
            showStorage = false
        } else {
            showSettings = false
        }
    }

    BackHandler(enabled = !onboardingActive && selectedTab == RexyTab.Discover && showMostPlayed) {
        showMostPlayed = false
    }

    var searchQuery by rememberSaveable {
        mutableStateOf("")
    }

    val showChrome = !onboardingVisibility.currentState && !onboardingVisibility.targetState
    val homeBottomBarVisible = !favoritesOpen && !showSettings
    val homeMiniPlayerVisible = playbackState.song != null && !showSettings
    val bottomBarVisible = showChrome && homeBottomBarVisible
    val miniPlayerVisible = showChrome && homeMiniPlayerVisible
    val bottomInset = WindowInsets.navigationBars
        .asPaddingValues().calculateBottomPadding()
    val bottomClearance = RexyBottomChrome.contentClearance(
        bottomInset = bottomInset,
        bottomBarVisible = homeBottomBarVisible,
        miniPlayerVisible = homeMiniPlayerVisible
    )

    val tabSlidePx = with(LocalDensity.current) { 20.dp.roundToPx() }
    val tabDirection = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        if (!onboardingActive) CompositionLocalProvider(LocalRexyBottomClearance provides bottomClearance) {
            AnimatedContent(
                targetState = selectedTab,
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
                transitionSpec = {
                    val direction = if (targetState.ordinal > initialState.ordinal) {
                        tabDirection
                    } else {
                        -tabDirection
                    }
                    val enter = slideInHorizontally(tween(220)) { direction * tabSlidePx } +
                        fadeIn(tween(220))
                    val exit = slideOutHorizontally(tween(200)) { -direction * tabSlidePx } +
                        fadeOut(tween(200))

                    (enter togetherWith exit).using(null)
                },
                label = "Rexy tab transition"
            ) { screenTab ->
                when (screenTab) {
                    RexyTab.Home -> {
                        AnimatedContent(
                            targetState = when {
                                showSettings && showBackup -> "backup"
                                showSettings && showStorage -> "storage"
                                showSettings -> "settings"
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
                                detailTransition(direction)
                            },
                            label = "Home navigation"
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
                                    appearance = appearance,
                                    onAppearanceChange = onAppearanceChange,
                                    onBack = { showSettings = false },
                                    onOpenStorage = { showStorage = true },
                                    onOpenBackup = { showBackup = true }
                                )
                            } else {
                                HomeScreen(
                                    song = playbackState.song,
                                    mixes = homeMixes,
                                    mixPagerState = homeMixPager,
                                    timeGreeting = discoverPicks?.slot?.greeting,
                                    activeCollectionId = playbackState.collectionId,
                                    isPlaying = playbackState.isPlaying,
                                    onToggleCollection = playbackController::toggleCollection,
                                    onOpenSettings = {
                                        showStorage = false
                                        showBackup = false
                                        showSettings = true
                                    },
                                    onSongSelected = playbackController::playOrPause,
                                    onRecoverMusicAccess = if (musicPermissionGranted) null else ::requestMusicAccess
                                )
                            }
                        }
                    }
                    RexyTab.Discover -> {
                        val playRankedSong: (LocalSong) -> Unit = { song ->
                            if (song.id != playbackState.song?.id || !playbackState.isPlaying) {
                                playbackController.playOrPause(song, mostPlayed)
                            }
                        }
                        val scrollState = rememberScrollState()
                        AnimatedContent(
                            targetState = showMostPlayed,
                            modifier = Modifier.fillMaxSize(),
                            transitionSpec = { detailTransition(if (targetState) 1 else -1) },
                            label = "Discover ranked list"
                        ) { rankedListOpen ->
                            if (rankedListOpen) {
                                MostPlayedScreen(
                                    songs = mostPlayed,
                                    currentSong = playbackState.song,
                                    onBack = { showMostPlayed = false },
                                    onSongSelected = playRankedSong
                                )
                            } else {
                                DiscoverScreen(
                                    hasSongs = !musicSongs.isNullOrEmpty(),
                                    picks = discoverPicks,
                                    permissionGranted = musicPermissionGranted,
                                    isLoading = musicLoading,
                                    hasError = musicReadFailed,
                                    onRequestMusicPermission = ::requestMusicAccess,
                                    onSongSelected = playbackController::playOrPause,
                                    mostPlayed = mostPlayed,
                                    onOpenMostPlayed = { showMostPlayed = true },
                                    onMostPlayedSongSelected = playRankedSong,
                                    scrollState = scrollState
                                )
                            }
                        }
                    }
                    RexyTab.Search -> SearchScreen(
                        songs = musicSongs.orEmpty(),
                        permissionGranted = musicPermissionGranted,
                        isLoading = musicLoading,
                        hasError = musicReadFailed,
                        onRequestMusicPermission = ::requestMusicAccess,
                        query = searchQuery,
                        onQueryChange = { searchQuery = it },
                        onSongSelected = playbackController::playOrPause
                    )
                    RexyTab.Library -> LibraryScreen(
                        page = libraryPage,
                        onPageChange = { libraryPage = it },
                        currentSong = playbackState.song,
                        isPlaying = playbackState.isPlaying,
                        activeCollectionId = playbackState.collectionId,
                        onToggleCollection = playbackController::toggleCollection,
                        onShuffleCollection = playbackController::shuffleCollection,
                        onCollectionTrackSelected = playbackController::playCollectionTrack,
                        onSongSelected = playbackController::playOrPause
                    )
                }
            }
        }

        if (bottomBarVisible) {
            RexyBottomBar(
                selectedTab = selectedTab,
                onTabSelected = {
                    if (selectedTab != it) {
                        selectedTab = it
                        refreshMusicPermission(refresh = musicReadFailed)
                        showMostPlayed = false
                        libraryPage = "overview"
                    }
                },
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }

        AnimatedVisibility(
            visible = miniPlayerVisible,
            modifier = Modifier.fillMaxSize(),
            enter = fadeIn(tween(280)),
            exit = fadeOut(tween(180))
        ) {
            RexyPlayerHost(
                state = playbackState,
                openRequest = 0,
                onTogglePlayback = playbackController::togglePlayback,
                onSeek = playbackController::seekTo,
                onReliveMoment = playbackController::reliveMoment,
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
        AnimatedVisibility(
            visibleState = onboardingVisibility,
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    // Keep touches on the outgoing overlay while Home becomes visible underneath.
                    awaitEachGesture { awaitFirstDown(requireUnconsumed = false) }
                }
                .semantics { if (!onboardingActive) hideFromAccessibility() },
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(320)) + scaleOut(tween(320), targetScale = 0.985f),
            label = "Onboarding to Home"
        ) {
            RexyOnboarding(
                stage = lastOnboardingStage,
                active = onboardingActive,
                readFailed = musicReadFailed,
                requestingPermission = requestingMusicPermission,
                onAllowMusic = ::requestMusicAccess,
                onSkip = { advanceOnboarding(OnboardingStage.Complete) },
                onRetry = {
                    musicReadFailed = false
                    refreshMusicPermission(refresh = true)
                }
            )
        }

    }
}

private fun detailTransition(direction: Int): ContentTransform =
    (slideInHorizontally(
        initialOffsetX = { direction * it / 5 },
        animationSpec = tween(260)
    ) + fadeIn(tween(220))) togetherWith
        (slideOutHorizontally(
            targetOffsetX = { -direction * it / 5 },
            animationSpec = tween(220)
        ) + fadeOut(tween(190)))

private tailrec fun findLifecycleOwner(context: Context): LifecycleOwner? = when {
    context is LifecycleOwner -> context
    context is ContextWrapper && context.baseContext !== context ->
        findLifecycleOwner(context.baseContext)
    else -> null
}


private tailrec fun findActivity(context: Context): Activity? = when {
    context is Activity -> context
    context is ContextWrapper && context.baseContext !== context -> findActivity(context.baseContext)
    else -> null
}
