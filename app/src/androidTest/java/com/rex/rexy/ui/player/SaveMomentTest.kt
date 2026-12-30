package com.rex.rexy.ui.player

import android.content.ContentUris
import android.net.Uri
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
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
class SaveMomentTest {
    @get:Rule val compose = createComposeRule()
    private val app get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun capturesPlayingAndPausedPositionsAcrossASkip() {
        val fixtures = mutableListOf<Uri>()
        lateinit var player: ExoPlayer
        lateinit var controller: RexyPlaybackController
        var releasePlayback: () -> Unit = {}
        val captures = mutableListOf<Long>()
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
                RexyTheme(darkTheme = dark.value) {
                    val state = displayed.value
                    RexyPlayerHost(
                        librarySong = songs.firstOrNull { it.uri == state.song?.uri },
                        library = songs, onOpenGroup = { _, _ -> }, state = state,
                        playbackPosition = polledPosition, openRequest = 1,
                        onTogglePlayback = { error("Save moment toggled playback") },
                        onSeek = { error("Save moment sought playback") },
                        onReliveMoment = { _, _ -> error("Save moment started Relive") },
                        readLyricPosition = { song ->
                            controller.lyricPosition(song)?.also(captures::add)
                        },
                        onSkipPrevious = { error("Save moment skipped backward") },
                        onSkipNext = { error("Save moment skipped forward") },
                        onQueueTrackSelected = { false }, onQueueTrackMoved = { _, _ -> false },
                        onDetailedProgressChanged = {}
                    )
                }
            }
            compose.onNodeWithContentDescription("Pause").assertIsDisplayed()
            compose.onNodeWithContentDescription("Now Playing options").assertIsDisplayed()
            compose.waitUntil(5_000) { compose.runOnUiThread { player.currentPosition > 0 } }
            openMoment()
            awaitText("Personal note (optional)")
            compose.onNodeWithText("Personal note (optional)").performTextInput("First listen")
            saveMoment()
            compose.runOnIdle {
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

            val original = memories(first).single()
            assertEquals(captures.first(), original.playbackPositionMs)
            assertEquals("First listen", original.text)
            assertNull(original.lyricText)
            assertTrue(memories(second).isEmpty())
            compose.onNodeWithContentDescription("Play").assertIsDisplayed()
            openMoment()
            awaitText("Personal note (optional)")
            saveMoment()
            val pausedMoment = memories(second).single()
            assertEquals(2345L, pausedMoment.playbackPositionMs)
            compose.runOnIdle {
                assertFalse(player.playWhenReady)
                assertEquals(1, player.currentMediaItemIndex)
                assertEquals(2345L, player.currentPosition)
            }

            val backup = File.createTempFile("save-moment-", ".rexybackup", app.cacheDir)
            try {
                runBlocking { RexyBackupExporter.export(app, Uri.fromFile(backup)) }
                val restored = runBlocking { RexyBackupRestorer.inspect(app, Uri.fromFile(backup)) }.data.memories
                assertEquals(original, restored.single { it.id == original.id })
                assertEquals(pausedMoment, restored.single { it.id == pausedMoment.id })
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
        openMoment()
        compose.onNodeWithText("Save moment").assertDoesNotExist()
        compose.onNodeWithText("Personal note (optional)").assertDoesNotExist()
    }

    private fun openMoment() {
        compose.onNodeWithText("Memory Drop").assertDoesNotExist()
        compose.onNodeWithContentDescription("Now Playing options").performClick()
        compose.onNodeWithText("Save moment").performClick()
    }

    private fun saveMoment() {
        compose.onNode(hasText("Save moment") and hasClickAction()).performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Save moment").fetchSemanticsNodes().isEmpty()
        }
    }

    private fun awaitText(label: String) {
        compose.waitUntil(10_000) { compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(label).assertIsDisplayed()
    }

    private fun memories(song: LocalSong) =
        RexyDatabase.create(app).memories().readAll().filter { it.songKey == song.stableKey }
}
