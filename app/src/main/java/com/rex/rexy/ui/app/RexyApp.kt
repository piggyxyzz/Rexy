package com.rex.rexy.ui.app

import com.rex.rexy.ui.navigation.detailTransition
import com.rex.rexy.ui.navigation.RexyBottomChrome
import com.rex.rexy.ui.navigation.RexyBottomProtection
import com.rex.rexy.ui.navigation.LocalRexyBottomClearance
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.WindowInsets
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.content.Context
import android.content.ContextWrapper
import android.database.ContentObserver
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
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.IndexedLibrary
import com.rex.rexy.data.local.LocalSongReader
import com.rex.rexy.data.local.hasMusicReadPermission
import com.rex.rexy.data.local.musicReadPermission
import com.rex.rexy.data.local.SongFileIdentities
import com.rex.rexy.data.local.LocalArtworkReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.rex.rexy.data.settings.Appearance
import com.rex.rexy.data.settings.RexySettings
import com.rex.rexy.data.metadata.MusicBrainzHttp
import com.rex.rexy.data.metadata.MusicMetadataRepository
import kotlinx.coroutines.flow.conflate
import androidx.compose.runtime.produceState
import com.rex.rexy.ui.awaitUiIdle
import kotlinx.coroutines.flow.first
import com.rex.rexy.feature.home.currentGreeting
import com.rex.rexy.data.local.libraryGeneration
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rex.rexy.feature.discover.DiscoverScreen
import com.rex.rexy.feature.discover.MemoryRadioSection
import com.rex.rexy.feature.discover.rememberMemoryRadioContent
import com.rex.rexy.feature.discover.MemoryCollectionKind
import com.rex.rexy.feature.home.HomeScreen
import com.rex.rexy.feature.home.rememberHomeShortcuts
import com.rex.rexy.feature.home.rememberHomeMixes
import com.rex.rexy.data.local.ListeningQuery
import com.rex.rexy.feature.discover.DaySlot
import com.rex.rexy.feature.discover.slotFor
import androidx.compose.foundation.pager.rememberPagerState
import java.util.Calendar
import com.rex.rexy.feature.home.MostPlayedScreen
import com.rex.rexy.feature.home.RecentlyAddedScreen
import com.rex.rexy.data.local.FavoritesStore
import com.rex.rexy.data.local.RexyDatabase
import com.rex.rexy.feature.discover.rememberDiscoverRankings
import com.rex.rexy.feature.library.LibraryRoute
import com.rex.rexy.feature.library.LibrarySession
import com.rex.rexy.feature.library.LibraryScreen
import com.rex.rexy.feature.search.SearchSession
import com.rex.rexy.feature.search.SearchScreen
import com.rex.rexy.playback.RexyPlaybackController
import com.rex.rexy.playback.PlaybackUiState
import com.rex.rexy.ui.components.RexySearchFocusHost
import com.rex.rexy.ui.navigation.RexyBottomBar
import com.rex.rexy.ui.navigation.RexyTab
import com.rex.rexy.ui.navigation.RexyTabContent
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
    LaunchedEffect(context, view, darkTheme) {
        findActivity(context)?.window?.let { window ->
            val insets = WindowCompat.getInsetsController(window, view)
            val useDarkIcons = !darkTheme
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
    val musicPermission = musicReadPermission
    var musicPermissionGranted by remember(context) {
        mutableStateOf(context.hasMusicReadPermission())
    }
    val libraryScope = rememberCoroutineScope()
    var musicSongs by remember(context) { mutableStateOf<IndexedLibrary?>(null, referentialEqualityPolicy()) }
    var musicRevision by remember(context) { mutableIntStateOf(0) }
    var sourceRevision by remember(context) { mutableIntStateOf(0) }
    val libraryRead = remember(context) { MusicLibraryReadStatus() }
    val libraryRefreshFailed = libraryRead.hasFailed(musicRevision to sourceRevision)
    val musicReadFailed = libraryRefreshFailed && musicSongs == null

    fun needsMusicSettings(): Boolean {
        val activity = findActivity(context) ?: return false
        return OnboardingState.hasRequestedMusic(context) &&
            !ActivityCompat.shouldShowRequestPermissionRationale(activity, musicPermission)
    }

    var openSettingsForMusic by remember(context, musicPermission) {
        mutableStateOf(!musicPermissionGranted && needsMusicSettings())
    }

    fun refreshMusicPermission(refresh: Boolean = false) {
        val granted = context.hasMusicReadPermission()
        openSettingsForMusic = !granted && needsMusicSettings()
        if (granted != musicPermissionGranted) {
            musicPermissionGranted = granted
            musicSongs = null
            libraryRead.reset()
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

        val requiresSettings = needsMusicSettings()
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
        snapshotFlow { musicRevision to sourceRevision }.conflate().collect { revision ->
            val (_, source) = revision
            val result = readMusicLibraryWithRetry(
                isCurrent = { musicPermissionGranted && revision == (musicRevision to sourceRevision) },
                onFailure = {
                    previousGeneration = null
                    refreshMusicPermission()
                }
            ) {
                val previous = musicSongs
                val force = processedSource != source
                withContext(Dispatchers.IO) {
                    val generation = libraryGeneration(app)
                    if (!force && previous != null && generation != null && generation == previousGeneration) {
                        generation to previous
                    } else {
                        val fresh = LocalSongReader.read(app)
                        generation to if (previous != null && fresh == previous) previous else IndexedLibrary(fresh)
                    }
                }
            } ?: return@collect
            val (generation, loaded) = result.getOrElse {
                libraryRead.complete(revision, succeeded = false)
                return@collect
            }
            if (source != processedSource) LocalArtworkReader.invalidateSources()
            processedSource = source
            previousGeneration = generation
            if (loaded !== musicSongs) {
                musicSongs = loaded
                FavoritesStore.updateLibrary(app, loaded)
            }
            libraryRead.complete(revision, succeeded = true)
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
    var metadataSongs by remember(musicPermissionGranted) { mutableStateOf<List<LocalSong>?>(null) }
    LaunchedEffect(metadata, musicPermissionGranted) {
        if (musicPermissionGranted) {
            metadata?.observeLibrary(snapshotFlow { musicSongs })?.collect { metadataSongs = it }
        }
    }
    val librarySongs = if (rawSongs.isNullOrEmpty()) rawSongs else metadataSongs ?: rawSongs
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
    val discoverVisible = !onboardingActive && selectedTab == RexyTab.Discover && !showMostPlayed
    var discoverVisited by remember { mutableStateOf(false) }
    LaunchedEffect(discoverVisible) {
        if (discoverVisible) discoverVisited = true
    }
    val memoryRadioContent = rememberMemoryRadioContent(
        enabled = musicPermissionGranted && (discoverVisible || discoverVisited),
        visible = discoverVisible,
        lifecycle = libraryLifecycle
    )
    var showRecentlyAdded by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable {
        mutableStateOf(false)
    }

    var showStorage by rememberSaveable {
        mutableStateOf(false)
    }

    var showBackup by rememberSaveable {
        mutableStateOf(false)
    }

    var libraryRoute by rememberSaveable(stateSaver = LibraryRoute.Saver) { mutableStateOf(LibraryRoute()) }
    var homeLibraryRoute by rememberSaveable(stateSaver = LibraryRoute.Saver) { mutableStateOf(LibraryRoute()) }
    var homeShortcutEntry by rememberSaveable(stateSaver = LibraryRoute.Saver) { mutableStateOf(LibraryRoute()) }
    val nestedDestinations = rememberSaveableStateHolder()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val searchSession = remember(musicPermissionGranted) { SearchSession() }
    val librarySession = remember(musicPermissionGranted) { LibrarySession() }
    val homeLibrarySession = remember(musicPermissionGranted) { LibrarySession() }
    val rankings by rememberDiscoverRankings(
        songs = librarySongs,
        active = !onboardingActive && selectedTab == RexyTab.Discover
    )

    val initialMix = remember { slotFor(Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) }
    val homeMixPager = rememberPagerState(initialPage = initialMix.ordinal) { DaySlot.entries.size }
    val homeMixes = rememberHomeMixes(
        rawSongs.orEmpty(),
        active = !onboardingActive && selectedTab == RexyTab.Home && !showSettings
    )
    var returnFromSong by remember { mutableStateOf<Pair<RexyTab, LibraryRoute>?>(null) }
    var playerRequest by remember { mutableStateOf(0) }
    fun selectTab(tab: RexyTab) {
        returnFromSong = null
        librarySession.locateUri = null
        if (selectedTab != tab) {
            if (selectedTab == RexyTab.Search) {
                focusManager.clearFocus(force = true)
                keyboard?.hide()
            }
            if (tab == RexyTab.Discover) showMostPlayed = false
            if (tab == RexyTab.Library) libraryRoute = LibraryRoute()
            selectedTab = tab
            refreshMusicPermission(refresh = musicReadFailed || (tab == RexyTab.Search && libraryRefreshFailed))
        }
    }

    val libraryDetailOpen = when (selectedTab) {
        RexyTab.Library -> !libraryRoute.isRoot
        RexyTab.Home -> !homeLibraryRoute.isRoot
        else -> false
    }

    val homeDetailOpen = selectedTab == RexyTab.Home && (showSettings || showStorage)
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

    BackHandler(enabled = !onboardingActive && selectedTab == RexyTab.Home && showRecentlyAdded) {
        showRecentlyAdded = false
    }

    var searchQuery by rememberSaveable {
        mutableStateOf("")
    }

    val showChrome = !onboardingVisibility.currentState && !onboardingVisibility.targetState
    val bottomBarVisible = showChrome && !libraryDetailOpen && !homeDetailOpen
    val miniPlayerVisible = showChrome && playbackState.song != null && !homeDetailOpen
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val imeInset = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
    val keyboardCoversChrome = imeInset > bottomInset
    val navigationProgress = animateFloatAsState(
        targetValue = if (bottomBarVisible) 1f else 0f,
        animationSpec = spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow),
        label = "Bottom navigation presence"
    )
    val miniPlayerProgress = animateFloatAsState(
        targetValue = if (miniPlayerVisible) 1f else 0f,
        animationSpec = tween(if (miniPlayerVisible) 280 else 180),
        label = "Mini player presence"
    )
    val navigationPresent by remember(navigationProgress) { derivedStateOf { navigationProgress.value > 0f } }
    val miniPlayerPresent by remember(miniPlayerProgress) { derivedStateOf { miniPlayerProgress.value > 0f } }
    var lastPlayerState by remember { mutableStateOf<PlaybackUiState?>(null) }
    SideEffect {
        if (playbackState.song != null) lastPlayerState = playbackState
        else if (!miniPlayerPresent) lastPlayerState = null
    }
    val bottomClearance = remember(bottomInset, keyboardCoversChrome, navigationProgress, miniPlayerProgress) {
        derivedStateOf {
            if (keyboardCoversChrome) 0.dp else RexyBottomChrome.contentClearance(
                bottomInset, navigationProgress.value.coerceIn(0f, 1f), miniPlayerProgress.value
            )
        }
    }
    // Keep overview padding steady while the bottom bar moves so the list can restore its scroll.
    val overviewClearance = remember(bottomInset, keyboardCoversChrome, miniPlayerProgress) {
        derivedStateOf {
            if (keyboardCoversChrome) 0.dp else RexyBottomChrome.contentClearance(bottomInset, 1f, miniPlayerProgress.value)
        }
    }
    val miniPlayerOffset = remember(navigationProgress) {
        { RexyBottomChrome.miniPlayerOffset(navigationProgress.value.coerceIn(0f, 1f)) }
    }

    RexySearchFocusHost(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        if (!onboardingActive) ProvideTabDefaults(bottomClearance, openSettingsForMusic) {
            RexyTabContent(selectedTab) { screenTab ->
                when (screenTab) {
                    RexyTab.Home -> {
                        val shortcuts = rememberHomeShortcuts(librarySongs.orEmpty(), homeLibrarySession)
                        LibraryScreen(
                            route = homeLibraryRoute,
                            active = selectedTab == RexyTab.Home,
                            localSongs = librarySongs,
                            permissionGranted = musicPermissionGranted,
                            isLoading = musicLoading,
                            hasError = musicReadFailed,
                            onRequestMusicPermission = ::requestMusicAccess,
                            onRouteChange = { homeLibraryRoute = it },
                            currentSong = playbackState.song,
                            isPlaying = playbackState.isPlaying,
                            activeCollectionId = playbackState.collectionId,
                            onToggleCollection = playbackController::toggleCollection,
                            onShuffleCollection = playbackController::shuffleCollection,
                            onCollectionTrackSelected = playbackController::playCollectionTrack,
                            onSongSelected = playbackController::playOrPause,
                            session = homeLibrarySession,
                            groupMetadataReady = rawSongs.isNullOrEmpty() || metadataSongs != null,
                            entryRoute = homeShortcutEntry,
                            overviewContent = {
                                val playRecentlyAdded: (LocalSong, List<LocalSong>) -> Unit = { song, queue ->
                                    if (playbackState.memorySegment != null || song.uri != playbackState.song?.uri || !playbackState.isPlaying) {
                                        playbackController.playOrPause(song, queue)
                                    }
                                }
                                AnimatedContent(
                                    targetState = when {
                                        showSettings && showBackup -> "backup"
                                        showStorage -> "storage"
                                        showSettings -> "settings"
                                        showRecentlyAdded -> "recently-added"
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
                                    nestedDestinations.SaveableStateProvider("home:$destination") {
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
                                        } else if (destination == "recently-added") {
                                            RecentlyAddedScreen(
                                                library = if (musicLoading && librarySongs == null) null else librarySongs.orEmpty(),
                                                currentSong = playbackState.song,
                                                onBack = { showRecentlyAdded = false },
                                                onSongSelected = playRecentlyAdded
                                            )
                                        } else {
                                            CompositionLocalProvider(LocalRexyBottomClearance provides overviewClearance) {
                                                HomeScreen(
                                                    song = playbackState.song,
                                                    library = librarySongs.orEmpty(),
                                                    mixes = homeMixes.data?.mixes.orEmpty(),
                                                    mixesUnavailable = homeMixes is ListeningQuery.Unavailable,
                                                    mixPagerState = homeMixPager,
                                                    loading = musicLoading,
                                                    timeGreeting = currentGreeting(),
                                                    activeCollectionId = playbackState.collectionId,
                                                    isPlaying = playbackState.isPlaying,
                                                    onToggleCollection = playbackController::toggleCollection,
                                                    onOpenSettings = {
                                                        if (selectedTab == RexyTab.Home && homeLibraryRoute.isRoot &&
                                                            !showRecentlyAdded
                                                        ) {
                                                            showStorage = false
                                                            showBackup = false
                                                            showSettings = true
                                                        }
                                                    },
                                                    onSongSelected = playbackController::playOrPause,
                                                    onMixTrack = playbackController::playCollectionTrack,
                                                    shortcuts = shortcuts,
                                                    onLibrary = { route ->
                                                        if (selectedTab == RexyTab.Home && homeLibraryRoute.isRoot &&
                                                            !showRecentlyAdded && !showSettings && !showStorage
                                                        ) {
                                                            homeShortcutEntry = route
                                                            homeLibraryRoute = route
                                                        }
                                                    },
                                                    onOpenRecentlyAdded = {
                                                        if (selectedTab == RexyTab.Home && homeLibraryRoute.isRoot &&
                                                            !showSettings && !showStorage
                                                        ) showRecentlyAdded = true
                                                    },
                                                    onRecoverMusicAccess = if (musicPermissionGranted) null else ::requestMusicAccess
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        )
                    }
                    RexyTab.Discover -> {
                        val discoverPicks = rankings?.picks
                        val mostPlayed = if (musicPermissionGranted) rankings?.mostPlayed.orEmpty() else emptyList()
                        val playRankedSong: (LocalSong) -> Unit = { song ->
                            if (playbackState.memorySegment != null || song.uri != playbackState.song?.uri || !playbackState.isPlaying) {
                                playbackController.playOrPause(song, mostPlayed)
                            }
                        }
                        val scrollState = rememberScrollState()
                        val memoryRadioScroll = rememberLazyListState()
                        AnimatedContent(
                            targetState = showMostPlayed,
                            modifier = Modifier.fillMaxSize(),
                            transitionSpec = { detailTransition(if (targetState) 1 else -1) },
                            label = "Discover ranked list"
                        ) { rankedListOpen ->
                            if (rankedListOpen) {
                                nestedDestinations.SaveableStateProvider("discover:mostPlayed") {
                                    MostPlayedScreen(
                                        songs = mostPlayed,
                                        currentSong = playbackState.song,
                                        onBack = { showMostPlayed = false },
                                        onSongSelected = playRankedSong,
                                        rankingsReady = rankings?.playRanks?.data != null,
                                        statisticsUnavailable = rankings?.playRanks is ListeningQuery.Unavailable
                                    )
                                }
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
                                    scrollState = scrollState,
                                    statisticsLoading = rankings?.loading ?: true,
                                    statisticsUnavailable = rankings?.unavailable == true,
                                    memoryRadio = {
                                        MemoryRadioSection(
                                            content = memoryRadioContent.value,
                                            railState = memoryRadioScroll,
                                            activeCollectionId = playbackState.collectionId,
                                            isPlaying = playbackState.isPlaying,
                                            onCollectionSelected = { collection ->
                                                playbackController.toggleMemoryCollection(
                                                    collection.id,
                                                    collection.memoryIds,
                                                    shuffle = collection.kind == MemoryCollectionKind.Shuffle
                                                )
                                            }
                                        )
                                    }
                                )
                            }
                        }
                    }
                    RexyTab.Search -> SearchScreen(
                        songs = librarySongs.orEmpty(),
                        permissionGranted = musicPermissionGranted,
                        isLoading = musicLoading,
                        hasError = libraryRefreshFailed,
                        onRequestMusicPermission = ::requestMusicAccess,
                        query = searchQuery,
                        onQueryChange = { searchQuery = it },
                        onSongSelected = playbackController::playOrPause,
                        active = selectedTab == RexyTab.Search,
                        session = searchSession,
                        onRetryLibrary = { refreshMusicPermission(refresh = true) },
                        readPlaybackLibrary = {
                            musicSongs.takeIf {
                                musicPermissionGranted && libraryRead.isVerified(musicRevision to sourceRevision)
                            }.orEmpty()
                        }
                    )
                    RexyTab.Library -> LibraryScreen(
                        route = libraryRoute,
                        active = selectedTab == RexyTab.Library,
                        localSongs = librarySongs,
                        permissionGranted = musicPermissionGranted,
                        isLoading = musicLoading,
                        hasError = musicReadFailed,
                        onRequestMusicPermission = ::requestMusicAccess,
                        onRouteChange = { next ->
                            val previous = returnFromSong
                            returnFromSong = null
                            librarySession.locateUri = null
                            if (previous != null && libraryRoute.page == "local" && next.isRoot) {
                                selectedTab = previous.first
                                libraryRoute = previous.second
                                playerRequest++
                            } else libraryRoute = next
                        },
                        currentSong = playbackState.song,
                        isPlaying = playbackState.isPlaying,
                        activeCollectionId = playbackState.collectionId,
                        onToggleCollection = playbackController::toggleCollection,
                        onShuffleCollection = playbackController::shuffleCollection,
                        onCollectionTrackSelected = playbackController::playCollectionTrack,
                        onSongSelected = playbackController::playOrPause,
                        session = librarySession,
                        groupMetadataReady = rawSongs.isNullOrEmpty() || metadataSongs != null,
                        overviewBottomClearance = overviewClearance
                    )
                }
            }
        }

        if (!keyboardCoversChrome && (bottomBarVisible || navigationPresent || miniPlayerVisible || miniPlayerPresent)) {
            RexyBottomProtection(bottomInset, navigationProgress, miniPlayerProgress)
        }

        if (!keyboardCoversChrome && (bottomBarVisible || navigationPresent)) {
            RexyBottomBar(
                selectedTab = selectedTab,
                onTabSelected = ::selectTab,
                modifier = Modifier.align(Alignment.BottomCenter)
                    .graphicsLayer { alpha = navigationProgress.value.coerceIn(0f, 1f) }
                    .chromeInteraction(bottomBarVisible && navigationPresent)
            )
        }

        val displayedPlayerState = playbackState.takeIf { it.song != null } ?: lastPlayerState
        if (displayedPlayerState != null && (miniPlayerVisible || miniPlayerPresent)) {
            val current = displayedPlayerState.song
            val librarySong = remember(librarySongs, current) {
                if (current == null) null else {
                    val local = if (librarySongs is IndexedLibrary) librarySongs.byUri[current.uri]
                        else librarySongs?.firstOrNull { it.uri == current.uri }
                    local?.takeIf { current.persistentKey == null || it.stableKey == current.stableKey }
                }
            }
            androidx.compose.runtime.DisposableEffect(Unit) {
                onDispose { playerRequest = 0 }
            }
            RexyPlayerHost(
                librarySong = librarySong,
                library = librarySongs.orEmpty(),
                onOpenGroup = { page, key ->
                    val origin = selectedTab to libraryRoute
                    selectTab(RexyTab.Library)
                    if (page == "local") {
                        returnFromSong = origin
                        librarySession.locateUri = key
                        libraryRoute = LibraryRoute("local")
                    } else libraryRoute = LibraryRoute(page, key)
                },
                state = displayedPlayerState,
                playbackPosition = playbackPosition,
                openRequest = playerRequest,
                onTogglePlayback = playbackController::togglePlayback,
                onFadePlayback = playbackController::togglePlaybackWithFade,
                onFadeHoldStart = playbackController::startPlaybackFadeHold,
                onFadeHoldEnd = playbackController::releasePlaybackFadeHold,
                onSeek = { playbackController.seekTo(it, displayedPlayerState.memorySegment?.memoryId) },
                onReliveMoment = playbackController::reliveMoment,
                onStartMemoryRadio = playbackController::startMemoryRadio,
                onExitMemoryRadio = playbackController::exitMemoryRadio,
                readLyricPosition = playbackController::lyricPosition,
                onSkipPrevious = playbackController::skipPrevious,
                onSkipNext = playbackController::skipNext,
                onQueueTrackSelected = playbackController::playFromQueue,
                onQueueTrackMoved = playbackController::moveQueueTrack,
                onDetailedProgressChanged = onDetailedProgressChanged,
                bottomBarVisible = bottomBarVisible,
                miniPlayerOffset = miniPlayerOffset,
                hideCompact = keyboardCoversChrome,
                interactive = miniPlayerVisible && miniPlayerPresent,
                onTagsSaved = { updated ->
                    libraryScope.launch {
                        val previous = musicSongs
                        if (previous != null) {
                            val edited = withContext(Dispatchers.Default) { previous.withSavedTags(updated) }
                            // A newer scan or permission loss takes precedence over this optimistic edit.
                            if (musicPermissionGranted && musicSongs === previous && edited !== previous) {
                                musicSongs = edited
                                FavoritesStore.updateLibrary(context.applicationContext, edited)
                            }
                        }
                        sourceRevision++
                    }
                },
                modifier = Modifier.fillMaxSize()
                    .graphicsLayer { alpha = miniPlayerProgress.value }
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
                onRetry = { refreshMusicPermission(refresh = true) }
            )
        }

    }
}

@Composable
private fun ProvideTabDefaults(
    clearance: State<Dp>,
    openSettingsForMusic: Boolean,
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(
        LocalRexyBottomClearance provides clearance,
        LocalMusicSettingsRequired provides openSettingsForMusic,
        content = content
    )
}

private fun Modifier.chromeInteraction(enabled: Boolean): Modifier =
    if (enabled) this else clearAndSetSemantics { hideFromAccessibility() }
        .pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).consume()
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
