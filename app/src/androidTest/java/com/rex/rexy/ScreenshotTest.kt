package com.rex.rexy

import android.graphics.Bitmap
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.media3.exoplayer.ExoPlayer
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.local.*
import com.rex.rexy.data.settings.*
import com.rex.rexy.feature.discover.*
import com.rex.rexy.feature.home.*
import com.rex.rexy.feature.library.*
import com.rex.rexy.feature.onboarding.*
import com.rex.rexy.feature.search.SearchScreen
import com.rex.rexy.feature.settings.*
import com.rex.rexy.playback.*
import com.rex.rexy.ui.navigation.*
import com.rex.rexy.ui.player.RexyPlayerHost
import com.rex.rexy.ui.theme.RexyTheme
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class ScreenshotTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext
    private lateinit var fixture: CaptureFixtures
    private val songs get() = fixture.songs
    private var page by mutableStateOf("")
    private var dark by mutableStateOf(false)

    @Test fun capture() {
        val args = InstrumentationRegistry.getArguments()
        val selection = args.getString("screens")
        assumeTrue(selection != null)
        fixture = CaptureFixtures(app)
        compose.activityRule.scenario.onActivity {
            it.enableEdgeToEdge()
            it.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        compose.setContent {
            key(page, dark) {
                RexyTheme(darkTheme = dark) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        Box { if (page.isNotEmpty()) Screen() }
                    }
                }
            }
        }
        val names = instrumentation.context.assets.open("screens.txt").bufferedReader().use { it.readLines() }
        val failures = mutableListOf<String>()
        val selected = selection!!.split(',').toSet()
        for (theme in args.getString("themes")!!.split(',')) {
            require(theme == "light" || theme == "dark")
            val folder = checkNotNull(app.getExternalFilesDir(null)).resolve(theme).apply { mkdirs() }
            for (name in names.filter { it in selected }) {
                val target = name.substringAfter('-')
                try {
                    compose.runOnIdle {
                        dark = theme == "dark"
                        page = target
                        val window = compose.activity.window
                        WindowCompat.getInsetsController(window, window.decorView).apply {
                            isAppearanceLightStatusBars = !dark
                            isAppearanceLightNavigationBars = !dark
                        }
                    }
                    navigate(target)
                    val expected = when (target) {
                        "song-memories" -> "Train ride through the hills"
                        "save-moment" -> "Personal note (optional)"
                        "sleep-timer" -> "Sleep timer"
                        "song-information" -> "Audio format"
                        "lyrics-sync" -> "Synchronize lyrics"
                        "lyrics-share" -> "Share image"
                        "lyrics-editor" -> "Save"
                        "lyrics-import" -> "Choose file"
                        "edit-information" -> "Save changes"
                        "connect-troubleshooting" -> "USB troubleshooting"
                        "queue" -> "Queue"
                        "connect" -> "Troubleshoot USB"
                        "lyrics-timing" -> "Reset"
                        "delete-playlist" -> "Delete playlist?"
                        "clear-lyrics" -> "Clear downloaded lyrics?"
                        "home-shortcuts" -> "Edit shortcuts"
                        "sort-songs" -> "Duration"
                        else -> null
                    }
                    if (expected != null) compose.waitUntil(5000) {
                        compose.onAllNodesWithText(expected).fetchSemanticsNodes().isNotEmpty()
                    }
                    val bitmap = settledFrame()
                    check(compose.activity.hasWindowFocus() || instrumentation.uiAutomation.rootInActiveWindow?.packageName == app.packageName)
                    folder.resolve("$name.png").outputStream().buffered().use {
                        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                    }
                    bitmap.recycle()
                } catch (error: Throwable) {
                    if (error is Error && error !is AssertionError) throw error
                    failures += "$theme/$name: ${error.message?.take(180)}"
                }
            }
        }
        check(failures.isEmpty()) { failures.joinToString("\n") }
    }

    private fun settledFrame(): Bitmap {
        compose.waitForIdle()
        Thread.sleep(700)
        var previous = IntArray(0)
        var stable = 0
        repeat(20) {
            compose.waitForIdle()
            val frame = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
            val sample = Bitmap.createScaledBitmap(frame, 54, 117, true)
            val pixels = IntArray(54 * 117)
            sample.getPixels(pixels, 0, 54, 0, 0, 54, 117)
            sample.recycle()
            stable = if (previous.isNotEmpty() && pixels.indices.count { pixels[it] != previous[it] } < 90) stable + 1 else 0
            if (stable >= 2) return frame
            previous = pixels
            frame.recycle()
            Thread.sleep(200)
        }
        error("Display did not settle")
    }

    private fun navigate(target: String) {
        fun click(label: String) {
            val matcher = (hasContentDescription(label) or hasText(label)) and isEnabled()
            compose.waitUntil(5000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
            compose.onAllNodes(matcher)[0].performClick()
            compose.waitForIdle()
        }
        val menu = mapOf("song-information" to "Song information", "song-memories" to "Song memories",
            "save-moment" to "Save moment", "connect" to "Rexy Connect", "add-to-playlist" to "Add to playlist")
        when (target) {
            "settings-support" -> compose.onNodeWithText("Credits & acknowledgements").performScrollTo()
            "sort-songs" -> click("Title")
            "connect-troubleshooting" -> {
                click("Now Playing options")
                click("Rexy Connect")
                click("Troubleshoot USB")
            }
            "downloaded-lyrics" -> click("Downloaded Lyrics")
            "clear-lyrics" -> click("Clear downloaded lyrics")
            "home-shortcuts" -> click("Edit")
            "new-playlist" -> click("New playlist")
            "playlist-options", "delete-playlist" -> {
                click("Playlist options")
                if (target == "delete-playlist") click("Delete playlist")
            }
            "edit-information" -> {
                click("Now Playing options")
                click("Song information")
                click("Edit information")
            }
            "player-menu" -> click("Now Playing options")
            in menu -> {
                click("Now Playing options")
                click(menu.getValue(target))
            }
            "queue" -> click("Open Up Next queue")
            "sleep-timer" -> click("Open sleep timer")
            "lyrics", "lyrics-options", "lyrics-timing", "lyrics-import", "lyrics-share",
            "lyrics-editor", "lyrics-sync" -> {
                click("Open lyrics")
                compose.waitUntil(6000) { compose.onAllNodesWithText("The rails hum softly now").fetchSemanticsNodes().isNotEmpty() }
                if (target != "lyrics") click("Lyrics options")
                when (target) {
                    "lyrics-timing" -> click("Adjust synchronization")
                    "lyrics-import" -> click("Import lyrics")
                    "lyrics-editor" -> click("Edit lyrics")
                    "lyrics-sync" -> click("Edit synchronization")
                    "lyrics-share" -> {
                        click("Share lyrics")
                        click("The rails hum softly now")
                        click("Continue")
                    }
                }
            }
        }
    }

    @Composable private fun BoxScope.Screen() {
        val appearance = if (dark) Appearance.Dark else Appearance.Light
        val groups = checkNotNull(fixture.session.groups)
        val routes = mapOf("library" to LibraryRoute(), "songs" to LibraryRoute("local"),
            "album" to LibraryRoute("albumTracks", groups.albums.first().key),
            "artist" to LibraryRoute("artistTracks", groups.artists.first().key),
            "playlist" to LibraryRoute("playlistTracks", fixture.playlist))
        val screen = when (page) {
            "settings-support" -> "settings"
            "sort-songs" -> "songs"
            "downloaded-lyrics", "clear-lyrics" -> "storage"
            "home-shortcuts" -> "home"
            "new-playlist" -> "playlists"
            "playlist-options", "delete-playlist" -> "playlist"
            else -> page
        }
        when (screen) {
            "home" -> Browse(RexyTab.Home) { song ->
                HomeScreen(song, songs, DaySlot.entries.map { HomeMix(it, songs, 42) },
                    rememberPagerState { DaySlot.entries.size }, "Good morning", null, false, { _, _ -> }, {},
                    { _, _ -> }, { _, _, _ -> }, rememberHomeShortcuts(songs, fixture.session), {}, {})
            }
            "recently-added" -> Browse(RexyTab.Home) { RecentlyAddedScreen(songs, it, {}, { _, _ -> }) }
            "most-played" -> Browse(RexyTab.Discover) { MostPlayedScreen(songs, it, {}, {}) }
            "search", "search-results" -> Browse(RexyTab.Search) {
                SearchScreen(songs, true, false, false, {}, if (page == "search") "" else "Night", {}, { _, _ -> })
            }
            "discover" -> Browse(RexyTab.Discover) {
                DiscoverScreen(true, DiscoverPicks.Ready(songs.take(6), songs.first().artist,
                    songs.filter { it.artist == songs.first().artist }, songs.takeLast(6)), true, false, false,
                    {}, { _, _ -> }, songs, {}, {}, {}, rememberScrollState(), memoryRadio = {
                        MemoryRadioSection(MemoryRadioContent(MemoryCollectionKind.entries.take(4).map {
                            MemoryCollection(it, List(8) { i -> "note$i" }, 120000, songs.take(4))
                        }), null, false) {}
                    })
            }
            in routes, "albums", "artists", "playlists", "favorites", "history", "song-picker" -> {
                val route = if (page == "song-picker") routes.getValue("playlist") else routes[screen] ?: LibraryRoute(screen)
                Browse(if (route.isRoot) RexyTab.Library else null) { song ->
                    LibraryScreen(route, songs, true, true, false, false, {}, {}, song, false, null, { _, _ -> }, { _, _ -> },
                        { _, _, _ -> }, { _, _ -> }, fixture.session)
                    if (page == "song-picker") PlaylistSongPicker(songs, songs.take(9).map { it.stableKey }.toSet(),
                        false, null, {}) { _, _ -> }
                }
            }
            "settings", "feedback" -> {
                SettingsScreen(appearance, {}, {}, {}, {})
                if (page == "feedback") SettingsFeedbackSheet {}
            }
            "storage" -> CacheStorageScreen {}
            "backup" -> BackupRestoreScreen {}
            "about", "privacy", "licenses", "credits", "release-notes" ->
                SettingsInfoScreen(SettingsInfoPage.entries.first { it.name.lowercase() == page.replace("-", "") }, {}, {})
            "onboarding", "preparing" -> RexyOnboarding(if (page == "preparing") OnboardingStage.Preparing
                else OnboardingStage.Welcome, false, false, {}, {}, {})
            "song-memories", "save-moment", "lyrics-sync" -> {
                val context = LocalContext.current
                val media = remember { CaptureMediaContext(context, songs.first()) }
                CompositionLocalProvider(LocalContext provides media) { Player(media.track) }
            }
            else -> Player(songs.first())
        }
    }

    @Composable private fun BoxScope.Browse(tab: RexyTab?, content: @Composable (LocalSong) -> Unit) {
        val song = songs.first()
        val inset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val keyboardVisible = WindowInsets.ime.asPaddingValues().calculateBottomPadding() > inset
        val navigation = if (tab == null) 0f else 1f
        val clearance = if (keyboardVisible) 0.dp else RexyBottomChrome.contentClearance(inset, navigation, 1f)
        CompositionLocalProvider(LocalRexyBottomClearance provides rememberUpdatedState(clearance)) { content(song) }
        if (keyboardVisible) return
        RexyBottomProtection(inset, rememberUpdatedState(navigation), rememberUpdatedState(1f))
        if (tab != null) RexyBottomBar(tab, {}, Modifier.align(Alignment.BottomCenter))
        Player(song, openRequest = 0, bottomBarVisible = tab != null)
    }

    @Composable private fun Player(song: LocalSong, openRequest: Int = 1, bottomBarVisible: Boolean = true) {
        if (page == "sleep-timer") {
            DisposableEffect(Unit) {
                val player = ExoPlayer.Builder(app).build()
                RexySleepTimer.attach(player)
                onDispose {
                    RexySleepTimer.detach(player)
                    player.release()
                }
            }
        }
        val segment = if (page == "memory-radio")
            MemorySegment("note0", song.stableKey, 20000, 35000, "Train ride through the hills") else null
        val position = remember { mutableLongStateOf(if (segment == null) 26500 else 6500) }
        val queue = (if (segment == null) songs else listOf(song)).mapIndexed { i, item ->
            QueueTrack(i, item.title, item.artist, item, "track$i")
        }
        RexyPlayerHost(song, listOf(song) + songs.drop(1), { _, _ -> },
            PlaybackUiState(song, isPlaying = false, durationMs = segment?.durationMs ?: song.durationMs, queue = queue,
                currentIndex = 0, hasNext = queue.size > 1, memorySegment = segment),
            position, openRequest, {}, {}, { _, _ -> }, { 26500L }, { null }, { null }, { false }, { _, _ -> false },
            {}, bottomBarVisible = bottomBarVisible, onStartMemoryRadio = {}, onExitMemoryRadio = {})
    }
}
