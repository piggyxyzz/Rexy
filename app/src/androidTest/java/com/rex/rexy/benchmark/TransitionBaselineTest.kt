package com.rex.rexy.benchmark

import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.local.IndexedLibrary
import com.rex.rexy.data.settings.RexySettings
import com.rex.rexy.feature.search.SearchScreen
import com.rex.rexy.feature.search.SearchSession
import com.rex.rexy.playback.PlaybackUiState
import com.rex.rexy.playback.QueueTrack
import com.rex.rexy.ui.player.RexyPlayerHost
import com.rex.rexy.ui.theme.RexyTheme
import org.junit.Test

/** Use the device frame clock so slow frames advance the animations as they do in the app. */
class TransitionBaselineTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val automation by lazy { instrumentation.uiAutomation }
    private val dark = InstrumentationRegistry.getArguments().getString("integratedAppearance") != "Light"

    @Test fun playerTransitions() {
        val app = instrumentation.targetContext
        RexySettings.setAutoFetchLyrics(app, false)
        val directory = kotlin.io.path.createTempDirectory(app.cacheDir.toPath(), "player-").toFile()
        try {
            val songs = IndexedLibrary(writeArtworkFixtures(directory, 12))
            val tracks = songs.mapIndexed { i, song -> QueueTrack(i, song.title, song.artist, song, "entry-$i") }
            val state = PlaybackUiState(song = songs.first(), queue = tracks, currentIndex = 0,
                currentQueueEntryId = tracks.first().entryId, durationMs = 180_000L)
            val position = mutableLongStateOf(30_000L)
            val request = mutableIntStateOf(0)
            ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
                lateinit var capture: IntegratedFrameCapture
                scenario.onActivity { activity ->
                    capture = IntegratedFrameCapture(activity.window, songs.size)
                    activity.setContent {
                        RexyTheme(darkTheme = dark) {
                            RexyPlayerHost(
                                songs.first(), songs, { _, _ -> }, state, position, request.intValue, {}, {},
                                { _, _ -> }, { null }, { null }, { null }, { false }, { _, _ -> false }, {}
                            )
                        }
                    }
                }
                capture.use {
                    await("Cover 00")
                    SystemClock.sleep(1200)
                    repeat(4) { pass ->
                        val prefix = if (pass == 0) "cold" else "warm"
                        capture.measure("${prefix}_expand") {
                            scenario.onActivity { request.intValue++ }
                            await("Open lyrics")
                        }
                        capture.measure("${prefix}_lyrics") {
                            click("Open lyrics")
                            await("Close lyrics")
                            SystemClock.sleep(600)
                            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
                            await("Collapse player")
                        }
                        capture.measure("${prefix}_queue") {
                            click("Open Up Next queue")
                            await("Queue")
                            SystemClock.sleep(600)
                            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
                            await("Collapse player")
                        }
                        capture.measure("${prefix}_collapse") {
                            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
                            SystemClock.sleep(400)
                        }
                    }
                }
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun rapidSearch() {
        val songs = IndexedLibrary(baselineSongs(10_000))
        val session = SearchSession()
        val query = mutableStateOf("Track")
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            lateinit var capture: IntegratedFrameCapture
            scenario.onActivity { activity ->
                capture = IntegratedFrameCapture(activity.window, songs.size)
                activity.setContent {
                    RexyTheme(darkTheme = dark) {
                        SearchScreen(songs, true, false, false, {}, query.value, { query.value = it },
                            { _, _ -> }, session = session)
                    }
                }
            }
            capture.use {
                await("Songs · 10000")
                SystemClock.sleep(600)
                capture.memory("before_typing", true)
                capture.measure("rapid_search") {
                    repeat(5) {
                        for (term in listOf("Track 0", "Track 00", "Track 001", "Track 00", "Track 0", "Track")) {
                            instrumentation.runOnMainSync { query.value = term }
                            SystemClock.sleep(80)
                        }
                    }
                    await("Songs · 10000")
                    check(session.matches?.term == "Track")
                }
                capture.memory("after_typing", true)
            }
        }
    }

    private fun click(label: String) {
        check(await(label).performAction(AccessibilityNodeInfo.ACTION_CLICK)) { label }
    }

    private fun await(label: String): AccessibilityNodeInfo {
        val visible = mutableSetOf<String>()
        fun find(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (node.isVisibleToUser) {
                val labels = listOfNotNull(node.text?.toString(), node.contentDescription?.toString())
                visible.addAll(labels)
                if (node.isEnabled && label in labels) return node
            }
            for (i in 0 until node.childCount) {
                find(node.getChild(i) ?: continue)?.let { return it }
            }
            return null
        }

        val deadline = SystemClock.uptimeMillis() + 8_000
        do {
            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
            val root = automation.rootInActiveWindow
            if (root?.packageName?.toString() == instrumentation.targetContext.packageName) {
                visible.clear()
                find(root)?.let { return it }
            }
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        error("Missing $label among $visible")
    }
}
