package com.rex.rexy.ui.player

import android.content.ContentUris
import android.net.Uri
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.backup.RexyBackupExporter
import com.rex.rexy.data.backup.RexyBackupRestorer
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.LocalSongReader
import com.rex.rexy.data.local.RexyDatabase
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.playback.publishSilence
import com.rex.rexy.playback.PlaybackUiState
import com.rex.rexy.playback.RexyPlaybackController
import com.rex.rexy.ui.theme.RexyTheme
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class MemoryDropTest {
    @get:Rule val compose = createComposeRule()
    private val app get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun capturesPlayingAndPausedPositionsAndEditsTheOriginalDropAfterASkip() {
        val fixtures = mutableListOf<Uri>()
        lateinit var player: ExoPlayer
        lateinit var controller: RexyPlaybackController
        var releasePlayback: () -> Unit = {}
        val captures = mutableListOf<Long>()
        val haptics = mutableListOf<HapticFeedbackType>()
        val dark = mutableStateOf(false)
        val displayed = mutableStateOf(PlaybackUiState())
        val polledPosition = mutableLongStateOf(0L)
        try {
            val songs = List(2) {
                val uri = publishSilence(app)
                fixtures += uri
                requireNotNull(LocalSongReader.readById(app, ContentUris.parseId(uri)))
            }
            val (first, second) = songs
            compose.runOnUiThread {
                player = ExoPlayer.Builder(app).build()
                releasePlayback = player::release
                val session = MediaSession.Builder(app, player).build()
                releasePlayback = {
                    session.release()
                    player.release()
                }
                controller = RexyPlaybackController(app, { session.token })
                releasePlayback = {
                    controller.release()
                    session.release()
                    player.release()
                }
                controller.playCollection(songs)
            }
            compose.waitUntil(15_000) { controller.state.value.isPlaying && controller.state.value.song?.uri == first.uri }
            compose.runOnIdle { displayed.value = controller.state.value }

            compose.setContent {
                CompositionLocalProvider(LocalHapticFeedback provides object : HapticFeedback {
                    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                        haptics += hapticFeedbackType
                    }
                }) {
                    RexyTheme(darkTheme = dark.value) {
                        val state = displayed.value
                        RexyPlayerHost(
                            librarySong = songs.firstOrNull { it.uri == state.song?.uri },
                            library = songs, onOpenGroup = { _, _ -> }, state = state,
                            playbackPosition = polledPosition, openRequest = 1,
                            onTogglePlayback = { error("Memory Drop toggled playback") },
                            onSeek = { error("Memory Drop sought playback") },
                            onReliveMoment = { _, _ -> error("Memory Drop started Relive") },
                            readLyricPosition = { song ->
                                controller.lyricPosition(song)?.also(captures::add)
                            },
                            onSkipPrevious = { error("Memory Drop skipped backward") },
                            onSkipNext = { error("Memory Drop skipped forward") },
                            onQueueTrackSelected = { false }, onQueueTrackMoved = { _, _ -> false },
                            onDetailedProgressChanged = {}
                        )
                    }
                }
            }
            val drop = compose.onNodeWithText("Memory Drop").assertIsDisplayed().assertHasClickAction()
            compose.onNodeWithContentDescription("Pause").assertIsDisplayed()
            compose.onNodeWithContentDescription("Now Playing options").assertIsDisplayed()
            val click = requireNotNull(drop.fetchSemanticsNode().config[SemanticsActions.OnClick].action)
            compose.waitUntil(5_000) { compose.runOnUiThread { player.currentPosition > 0 } }
            compose.runOnIdle {
                repeat(3) { click() }
                assertTrue(player.isPlaying)
                assertEquals(1, captures.size)
                assertTrue(captures.first() > polledPosition.longValue)
                player.pause()
                player.seekTo(1, 2345L)
            }
            compose.waitUntil(10_000) {
                controller.state.value.let { it.song?.uri == second.uri && !it.isPlaying && it.durationMs > 0 }
            }
            compose.runOnIdle {
                assertNull(controller.lyricPosition(first))
                dark.value = true
                displayed.value = controller.state.value
            }

            awaitText("Moment saved")
            val original = memories(first).single()
            assertEquals(captures.first(), original.playbackPositionMs)
            assertEquals("", original.text)
            assertNull(original.lyricText)
            assertTrue(memories(second).isEmpty())
            compose.onNodeWithText("Add note").performClick()
            awaitText("Add a note")
            compose.onNodeWithText("Personal note (optional)").performTextInput("First listen")
            compose.onNodeWithText("Save").performClick()
            compose.waitUntil(10_000) { memories(first).single().text == "First listen" }
            assertEquals(original.id, memories(first).single().id)
            assertEquals(original.playbackPositionMs, memories(first).single().playbackPositionMs)

            compose.waitUntil(10_000) { compose.onAllNodesWithText("Add a note").fetchSemanticsNodes().isEmpty() }
            compose.onNodeWithContentDescription("Play").assertIsDisplayed()
            drop.assertIsDisplayed().performClick()
            awaitText("Moment saved")
            val pausedDrop = memories(second).single()
            assertEquals(2345L, pausedDrop.playbackPositionMs)
            compose.runOnIdle {
                assertFalse(player.playWhenReady)
                assertEquals(1, player.currentMediaItemIndex)
                assertEquals(2345L, player.currentPosition)
                assertEquals(listOf(HapticFeedbackType.Confirm, HapticFeedbackType.Confirm), haptics)
            }

            val backup = File.createTempFile("memory-drop-", ".rexybackup", app.cacheDir)
            try {
                runBlocking { RexyBackupExporter.export(app, Uri.fromFile(backup)) }
                val restored = runBlocking { RexyBackupRestorer.inspect(app, Uri.fromFile(backup)) }.data.memories
                assertEquals(memories(first).single(), restored.single { it.id == original.id })
                assertEquals(pausedDrop, restored.single { it.id == pausedDrop.id })
            } finally {
                backup.delete()
            }
        } finally {
            compose.runOnUiThread(releasePlayback)
            fixtures.forEach { app.contentResolver.delete(it, null, null) }
        }
    }

    @Test
    fun unavailablePositionDoesNotShowASuccessOrOpenAnEditor() {
        val song = LocalSong(1, "Unavailable", "Fixture", 6000, Uri.EMPTY)
        compose.setContent {
            RexyTheme {
                RexyPlayerHost(
                    librarySong = null, library = emptyList(), onOpenGroup = { _, _ -> },
                    state = PlaybackUiState(song = song), playbackPosition = mutableLongStateOf(0L),
                    openRequest = 1, onTogglePlayback = {}, onSeek = {}, onReliveMoment = { _, _ -> },
                    readLyricPosition = { null }, onSkipPrevious = { null }, onSkipNext = { null },
                    onQueueTrackSelected = { false }, onQueueTrackMoved = { _, _ -> false },
                    onDetailedProgressChanged = {}
                )
            }
        }
        compose.onNodeWithText("Memory Drop").performClick()
        awaitText("Playback position is unavailable. Try again in a moment.")
        compose.onNodeWithText("Moment saved").assertDoesNotExist()
        compose.onNodeWithText("Add note").assertDoesNotExist()
    }

    private fun awaitText(label: String) {
        compose.waitUntil(10_000) { compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(label).assertIsDisplayed()
    }

    private fun memories(song: LocalSong) =
        RexyDatabase.create(app).memories().readAll().filter { it.songKey == song.stableKey }
}
