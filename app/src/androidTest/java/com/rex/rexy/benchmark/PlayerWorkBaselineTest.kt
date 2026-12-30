package com.rex.rexy.benchmark

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.rex.rexy.data.local.IndexedLibrary
import com.rex.rexy.data.lyrics.LyricLine
import com.rex.rexy.playback.PlaybackUiState
import com.rex.rexy.playback.QueueTrack
import com.rex.rexy.ui.player.ArtworkAtmosphere
import com.rex.rexy.ui.player.MomentSelection
import com.rex.rexy.ui.player.RexyPlayerHost
import com.rex.rexy.ui.player.RexySeekBar
import com.rex.rexy.ui.player.SyncedLyrics
import com.rex.rexy.ui.theme.RexyTheme
import org.junit.Rule
import org.junit.Test

class PlayerWorkBaselineTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun seekProgress() {
        val position = mutableLongStateOf(0L)
        compose.setContent {
            RexyTheme {
                RexySeekBar(position, 180_000L, 1f, {}, {})
            }
        }
        compose.waitForIdle()
        IntegratedFrameCapture(compose.activity.window, 1).use { capture ->
            capture.memory("before_seek", true)
            capture.measure("seek_progress") {
                repeat(12) { compose.runOnIdle { position.longValue += 300L } }
                compose.waitForIdle()
            }
            capture.memory("after_seek", true)
        }
    }

    @Test fun atmosphereDuringQueueMotion() {
        val opacity = mutableFloatStateOf(1f)
        compose.setContent {
            RexyTheme {
                ArtworkAtmosphere(Color.Blue, opacity.floatValue, Modifier.fillMaxSize())
            }
        }
        compose.waitForIdle()
        IntegratedFrameCapture(compose.activity.window, 1).use { capture ->
            capture.memory("before_atmosphere", true)
            capture.measure("queue_atmosphere") {
                repeat(2) {
                    for (step in 1..32) {
                        compose.runOnIdle { opacity.floatValue = 1f - 0.75f * step / 32f }
                    }
                    for (step in 31 downTo 0) {
                        compose.runOnIdle { opacity.floatValue = 1f - 0.75f * step / 32f }
                    }
                }
                compose.waitForIdle()
            }
            capture.memory("after_atmosphere", true)
        }
    }

    @Test fun largeQueueOpen() {
        val songs = IndexedLibrary(baselineSongs(50_000))
        val current = songs.size - 10
        val tracks = songs.mapIndexed { index, song ->
            QueueTrack(index, song.title, song.artist, song, "entry-$index")
        }
        val playback = PlaybackUiState(song = songs[current], queue = tracks,
            currentIndex = current, currentQueueEntryId = tracks[current].entryId)
        val moves = mutableListOf<Pair<Int, Int>>()
        val position = mutableLongStateOf(0L)
        compose.setContent {
            RexyTheme {
                RexyPlayerHost(
                    songs[current], songs, { _, _ -> }, playback, position, 1, {}, {}, { _, _ -> },
                    { null }, { null }, { null }, { false }, { from, target -> moves.add(from to target); false }, {}
                )
            }
        }
        val open = compose.onNodeWithContentDescription("Open Up Next queue")
        open.assertIsDisplayed()
        IntegratedFrameCapture(compose.activity.window, tracks.size).use { capture ->
            capture.memory("before_queue", true)
            capture.measure("queue_open") {
                open.performClick()
                compose.onNodeWithText(songs[current + 1].title).assertIsDisplayed()
            }
            capture.memory("after_queue", true)
            val handle = compose.onNodeWithContentDescription("Reorder ${songs[current].title}", useUnmergedTree = true)
            capture.measure("queue_reorder") {
                repeat(4) { attempt ->
                    handle.performTouchInput {
                        down(center)
                        repeat(18) { moveTo(center + Offset(0f, height * (it + 1) / 6f)) }
                        if (attempt % 2 == 0) cancel() else up()
                    }
                    compose.waitForIdle()
                    check(moves.size == (attempt + 1) / 2)
                }
            }
            capture.memory("after_reorder", true)
            check(moves.all { it.first == current && it.second == current + 2 })
        }
    }

    @Test fun betweenLyricBoundaries() {
        val position = mutableLongStateOf(0L)
        val lines = List(500) { LyricLine(it * 4000L, "Vocal line $it") }
        compose.setContent {
            RexyTheme {
                SyncedLyrics(
                    lines, { position.longValue }, {},
                    captureMoment = { MomentSelection(it.timeMs, it.text) },
                    onSaveMoment = {}
                )
            }
        }
        compose.waitForIdle()
        IntegratedFrameCapture(compose.activity.window, lines.size).use { capture ->
            capture.memory("before_ticks", true)
            capture.measure("lyric_ticks") {
                repeat(32) { compose.runOnIdle { position.longValue += 100L } }
                compose.waitForIdle()
            }
            capture.memory("after_ticks", true)
        }
    }
}
