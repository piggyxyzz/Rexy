package com.rex.rexy.benchmark

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.local.IndexedLibrary
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.playback.PlaybackPersistence
import com.rex.rexy.playback.QueueStartupProfile
import com.rex.rexy.playback.RexyPlaybackController
import com.rex.rexy.playback.RexyPlaybackService
import com.rex.rexy.playback.SavedPlayback
import com.rex.rexy.ui.player.RexyPlayerHost
import com.rex.rexy.ui.theme.RexyTheme
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Rule
import org.junit.Test

class AcceptedQueueMoveTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun acceptedMoves() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext
        val args = InstrumentationRegistry.getArguments()
        val count = args.getString("reorderSize")?.toInt() ?: 10_000
        require(count in 1_000..50_000)
        val file = File.createTempFile("reorder", ".mp3", app.cacheDir)
        val player = compose.runOnUiThread { RexyPlaybackController(app) }
        try {
            val audio = instrumentation.context.assets.open("artwork/without-cover.mp3").use { it.readBytes() }
            val offset = 10 + (6..9).fold(0) { acc, i -> (acc shl 7) or (audio[i].toInt() and 127) } + 182
            file.outputStream().buffered().use { out ->
                repeat(240) { out.write(audio, offset, audio.size - offset) }
            }
            val songs = IndexedLibrary(List(count) { i ->
                LocalSong(i.toLong(), "Track $i", "Fixture", 90_000L,
                    Uri.fromFile(file).buildUpon().appendQueryParameter("track", i.toString()).build())
            })
            val start = count - 10
            val selected = songs[start]
            compose.runOnUiThread { player.playCollectionTrack("reorder", selected, songs) }
            val initial = runBlocking {
                withTimeout(60_000) {
                    player.state.first { it.queue.size == count && it.isPlaying && it.currentIndex == start }
                }
            }
            compose.runOnUiThread { player.togglePlayback() }
            val entry = checkNotNull(initial.currentQueueEntryId)
            val position = mutableLongStateOf(0L)
            val submitted = AtomicLong()
            val applied = AtomicLong()
            var destination = -1
            compose.setContent {
                val playback = player.state.collectAsState().value
                RexyTheme(darkTheme = args.getString("integratedAppearance") != "Light") {
                    RexyPlayerHost(
                        selected, songs, { _, _ -> }, playback, position, 1, {}, {}, { _, _ -> },
                        { null }, { null }, { null }, { false }, { from, to ->
                            destination = to
                            submitted.set(SystemClock.elapsedRealtimeNanos())
                            check(player.moveQueueTrack(from, to))
                            Log.i(BASELINE_TAG, "accepted count=$count from=$from to=$to callMs=${elapsedMs(submitted.get())}")
                            true
                        }, {}
                    )
                }
                SideEffect {
                    if (playback.currentIndex == destination && playback.currentQueueEntryId == entry &&
                        playback.queue[destination].entryId == entry
                    ) applied.compareAndSet(0L, SystemClock.elapsedRealtimeNanos())
                }
            }
            val open = compose.onNodeWithContentDescription("Open Up Next queue")
            open.assertIsDisplayed()
            fun handle(index: Int) = compose.onNodeWithContentDescription("Reorder Track $index", useUnmergedTree = true)
            fun top(index: Int) = handle(index).fetchSemanticsNode().boundsInRoot.top
            QueueStartupProfile.enabled = true
            IntegratedFrameCapture(compose.activity.window, count).use { capture ->
                capture.measure("accepted_open") {
                    open.performClick()
                    handle(start + 1).assertIsDisplayed()
                }
                capture.memory("before_accepted", true)
                repeat(2) {
                    for (target in listOf(start + 1, start, start + 2, start + 1, start)) {
                        val drag = target == start + 2
                        val stage = if (drag) "accepted_drag" else "accepted_accessibility"
                        compose.runOnIdle {
                            destination = -1
                            submitted.set(0)
                            applied.set(0)
                        }
                        capture.measure(stage) {
                            if (drag) {
                                handle(start).performTouchInput {
                                    down(center)
                                    repeat(18) { moveTo(center + Offset(0f, height * (it + 1) / 6f)) }
                                    up()
                                }
                            } else {
                                val actions = handle(start).fetchSemanticsNode().config[SemanticsActions.CustomActions]
                                val label = if (target > player.state.value.currentIndex) "Move down" else "Move up"
                                compose.runOnIdle { check(actions.single { it.label == label }.action()) }
                            }
                            compose.waitForIdle()
                            check(submitted.get() != 0L) { "No move submitted for $target" }
                            compose.waitUntil(30_000) { applied.get() != 0L }
                            compose.waitForIdle()
                            val row = top(start)
                            check((row > top(start + 1)) == (target > start))
                            check((row > top(start + 2)) == (target > start + 1))
                            Log.i(BASELINE_TAG, "reconciled count=$count target=$target " +
                                "applyMs=${(applied.get() - submitted.get()) / 1e6} verifiedMs=${elapsedMs(submitted.get())}")
                        }
                        val current = player.state.value
                        check(current.currentIndex == target && current.currentQueueEntryId == entry)
                        val expected = initial.queue.map { it.entryId }.toMutableList()
                        expected.add(target, expected.removeAt(start))
                        check(current.queue.map { it.entryId } == expected)
                    }
                }
                capture.memory("after_accepted", true)
            }
        } finally {
            QueueStartupProfile.enabled = false
            compose.runOnUiThread {
                player.release()
                app.stopService(Intent(app, RexyPlaybackService::class.java))
            }
            PlaybackPersistence.save(app, SavedPlayback.Empty)
            file.delete()
        }
    }
}
