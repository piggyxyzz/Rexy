package com.rex.rexy.ui.app

import com.rex.rexy.ui.navigation.detailTransition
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
import androidx.lifecycle.repeatOnLifecycle
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.LocalSongReader
import com.rex.rexy.data.local.SongFileIdentities
import com.rex.rexy.data.local.LocalArtworkReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.animation.AnimatedContent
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.rex.rexy.data.settings.Appearance
import com.rex.rexy.data.settings.RexySettings
import com.rex.rexy.data.metadata.MusicBrainzHttp
import com.rex.rexy.data.metadata.MusicMetadataRepository
import kotlinx.coroutines.flow.conflate
import androidx.compose.runtime.produceState
import com.rex.rexy.ui.awaitUiIdle
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.first
import com.rex.rexy.feature.discover.DiscoverPicks
import com.rex.rexy.feature.home.currentGreeting
import com.rex.rexy.data.local.libraryGeneration
import kotlinx.coroutines.flow.combine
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
    LaunchedEffect(context, view, darkTheme, onboardingOnScreen) {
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
        var resumed = false
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshMusicPermission(refresh = resumed)
                resumed = true
            }
        }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer) }
    }

    var sourceRevision by remember(context) { mutableIntStateOf(0) }
    LaunchedEffect(context) {
        SongFileIdentities.libraryChanges.collect { sourceRevision++ }
    }
    // Refresh on local music additions, deletions, and metadata changes.
    DisposableEffect(context, musicPermissionGranted) {
        if (musicPermissionGranted) {
            val resolver = context.contentResolver
            val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    sourceRevision++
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

    LaunchedEffect(context, musicPermissionGranted) {
        val app = context.applicationContext
        if (!musicPermissionGranted) {
            FavoritesStore.updateLibrary(app, emptyList())
            return@LaunchedEffect
        }
        var previousGeneration: Map<String, Pair<String, Long>>? = null
        var processedSource = 0
        snapshotFlow { musicRevision to sourceRevision }.conflate().collect { (_, source) ->
            try {
                val force = processedSource != source || musicReadFailed
                val previous = musicSongs
                val (generation, loaded) = withContext(Dispatchers.IO) {
                    val generation = libraryGeneration(app)
                    if (!force && previous != null && generation != null && generation == previousGeneration) {
                        generation to previous
                    } else {
                        val fresh = LocalSongReader.read(app)
                        generation to if (fresh == previous) previous else fresh
                    }
                }
                if (source != processedSource) LocalArtworkReader.invalidateSources()
                processedSource = source
                previousGeneration = generation
                if (loaded !== previous) {
                    musicSongs = loaded
                    FavoritesStore.updateLibrary(app, loaded)
                }
                musicReadFailed = false
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                previousGeneration = null
                refreshMusicPermission()
                musicReadFailed = musicPermissionGranted && musicSongs == null
            }
        }
    }

    val hasSongs = !musicSongs.isNullOrEmpty()
    val metadata by produceState<MusicMetadataRepository?>(null, context, hasSongs) {
        if (!hasSongs) return@produceState
        value = withContext(Dispatchers.IO) {
            MusicMetadataRepository(RexyDatabase.create(context.applicationContext).musicMetadata())
        }
    }
    val rawSongs = musicSongs
    var metadataSongs by remember(rawSongs) { mutableStateOf<List<LocalSong>?>(null) }
    LaunchedEffect(rawSongs, metadata) {
        if (!rawSongs.isNullOrEmpty()) {
            metadata?.observeLibrary(flowOf(rawSongs))?.collect { metadataSongs = it }
        }
    }
    val librarySongs = metadataSongs ?: rawSongs
    val libraryLifecycle = findLifecycleOwner(context)?.lifecycle
    // A match updates the display. Library tag changes restart identification.
    LaunchedEffect(metadata, rawSongs, libraryLifecycle) {
        val repository = metadata ?: return@LaunchedEffect
        val songs = rawSongs ?: return@LaunchedEffect
        if (!MusicBrainzHttp.configured) return@LaunchedEffect
        libraryLifecycle?.repeatOnLifecycle(Lifecycle.State.STARTED) {
            try {
                repository.enrichWhenEnabled(songs, RexySettings.observeAutoEnrichMusicLibrary(context)) {
                    com.rex.rexy.data.local.MusicCollections.libraryReady.first { it }
                    awaitUiIdle()
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                android.util.Log.w("RexyMetadata", "Could not update music metadata", error)
            }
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

    val playbackSnapshot = playbackController.state.collectAsState()
    val playbackState by remember(playbackSnapshot) {
        derivedStateOf(structuralEqualityPolicy()) { playbackSnapshot.value.copy(positionMs = 0L) }
    }
    val playbackPosition = remember(playbackSnapshot) {
        derivedStateOf(structuralEqualityPolicy()) { playbackSnapshot.value.positionMs }
    }

    DisposableEffect(playbackController) {
        onDispose {
            playbackController.release()
        }
    }

    var showMostPlayed by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable {
        mutableStateOf(false)
    }

    var showStorage by rememberSaveable {
        mutableStateOf(false)
    }

    var showBackup by rememberSaveable {
        mutableStateOf(false)
    }

    var libraryGroup by rememberSaveable { mutableStateOf("") }
    var libraryPage by rememberSaveable {
        mutableStateOf("overview")
    }

    val initialMix = remember { slotFor(Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) }
    val homeMixPager = rememberPagerState(initialPage = initialMix.ordinal) { DaySlot.entries.size }
    val homeMixes = rememberHomeMixes(
        rawSongs.orEmpty(),
        active = !onboardingActive && selectedTab == RexyTab.Home && !showSettings
    )
    fun selectTab(tab: RexyTab) {
        if (selectedTab != tab) {
            selectedTab = tab
            refreshMusicPermission(refresh = musicReadFailed)
            showMostPlayed = false
            libraryPage = "overview"
        }
    }

    val favoritesOpen = selectedTab == RexyTab.Library && libraryPage == "favorites"

    val homeDetailOpen = showSettings || showStorage
    BackHandler(enabled = !onboardingActive && selectedTab == RexyTab.Home && homeDetailOpen) {
        if (showSettings && showBackup) {
            showBackup = false
        } else if (showStorage) {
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
    val homeBottomBarVisible = !favoritesOpen && !homeDetailOpen
    val homeMiniPlayerVisible = playbackState.song != null && !homeDetailOpen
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
                                showStorage -> "storage"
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
                                    library = librarySongs.orEmpty(),
                                    mixes = homeMixes,
                                    mixPagerState = homeMixPager,
                                    loading = musicLoading,
                                    timeGreeting = currentGreeting(),
                                    activeCollectionId = playbackState.collectionId,
                                    isPlaying = playbackState.isPlaying,
                                    onToggleCollection = playbackController::toggleCollection,
                                    onOpenSettings = {
                                        showStorage = false
                                        showBackup = false
                                        showSettings = true
                                    },
                                    onSongSelected = playbackController::playOrPause,
                                    onRecentlyAddedSelected = { song, queue ->
                                        if (song.uri != playbackState.song?.uri || !playbackState.isPlaying) {
                                            playbackController.playOrPause(song, queue)
                                        }
                                    },
                                    onRecoverMusicAccess = if (musicPermissionGranted) null else ::requestMusicAccess
                                )
                            }
                        }
                    }
                    RexyTab.Discover -> {
                        val songs = librarySongs.orEmpty()
                        val rankings by produceState<Pair<DiscoverPicks, List<LocalSong>>?>(
                            null, songs
                        ) {
                            if (songs.isEmpty()) {
                                value = null
                                return@produceState
                            }
                            val library = flowOf(songs)
                            val events = { RexyDatabase.create(context.applicationContext).playEvents() }
                            combine(observeDiscoverPicks(library, events), observeMostPlayed(library, events)) {
                                picks, ranked -> picks to ranked
                            }.collect { value = it }
                        }
                        val discoverPicks = rankings?.first
                        val mostPlayed = rankings?.second.orEmpty()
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
                                    onExploreLibrary = { selectTab(RexyTab.Library) },
                                    onMostPlayedSongSelected = playRankedSong,
                                    scrollState = scrollState
                                )
                            }
                        }
                    }
                    RexyTab.Search -> SearchScreen(
                        songs = librarySongs.orEmpty(),
                        permissionGranted = musicPermissionGranted,
                        isLoading = musicLoading,
                        hasError = musicReadFailed,
                        onRequestMusicPermission = ::requestMusicAccess,
                        query = searchQuery,
                        onQueryChange = { searchQuery = it },
                        onSongSelected = playbackController::playOrPause,
                        active = selectedTab == RexyTab.Search && !onboardingActive
                    )
                    RexyTab.Library -> LibraryScreen(
                        page = libraryPage,
                        selectedGroup = libraryGroup,
                        onSelectGroup = { libraryGroup = it },
                        localSongs = librarySongs,
                        permissionGranted = musicPermissionGranted,
                        isLoading = musicLoading,
                        hasError = musicReadFailed,
                        onRequestMusicPermission = ::requestMusicAccess,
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
                onTabSelected = ::selectTab,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }

        AnimatedVisibility(
            visible = miniPlayerVisible,
            modifier = Modifier.fillMaxSize(),
            enter = fadeIn(tween(280)),
            exit = fadeOut(tween(180))
        ) {
            val currentUri = playbackState.song?.uri
            val librarySong = remember(librarySongs, currentUri) {
                librarySongs?.firstOrNull { it.uri == currentUri }
            }
            RexyPlayerHost(
                librarySong = librarySong,
                library = librarySongs.orEmpty(),
                onOpenGroup = { page, key ->
                    selectTab(RexyTab.Library)
                    libraryGroup = key
                    libraryPage = page
                },
                state = playbackState,
                playbackPosition = playbackPosition,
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
                onTagsSaved = { updated ->
                    musicSongs = musicSongs?.map {
                        if (it.mediaPath == updated.mediaPath && it.mediaPath != null) updated else it
                    }?.also { FavoritesStore.updateLibrary(context.applicationContext, it) }
                    sourceRevision++
                },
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
