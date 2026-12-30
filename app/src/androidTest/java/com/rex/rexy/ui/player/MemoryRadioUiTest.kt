package com.rex.rexy.ui.player

import android.content.ContentUris
import android.net.Uri
import androidx.compose.runtime.*
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.rex.rexy.data.local.LocalSongReader
import com.rex.rexy.data.local.RexyDatabase
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.playback.*
import com.rex.rexy.ui.theme.RexyTheme
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.lyrics.LyricsRepository
import com.rex.rexy.data.lyrics.LyricsTimingStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class MemoryRadioUiTest {
    @get:Rule val compose = createComposeRule()

    private val app get() = InstrumentationRegistry.getInstrumentation().targetContext
    private var fixture: Uri? = null
    private var fixtureKey: String? = null

    @org.junit.After fun cleanFixture() {
        check(app.packageName == "com.rex.rexy.instrumented")
        fixtureKey?.let { key ->
            val db = RexyDatabase.create(app).openHelper.writableDatabase
            db.delete("lyrics_entries", "songKey = ?", arrayOf(key))
            db.delete("lyrics_timing", "songKey = ?", arrayOf(key))
            db.delete("song_memories", "songKey = ?", arrayOf(key))
        }
        fixture?.let { app.contentResolver.delete(it, null, null) }
    }

    @Test fun entryNoteSourceClockSeekAndExitInBothAppearances() {
        val uri = publishSilence(app, seconds = 120).also { fixture = it }
        val song = requireNotNull(LocalSongReader.readById(app, ContentUris.parseId(uri)))
        fixtureKey = song.stableKey
        runBlocking {
            LyricsRepository.importText(app, song, (0..22).joinToString("\n") { i ->
                val seconds = i * 5
                "[%02d:%02d.00]Marker %d".format(java.util.Locale.ROOT, seconds / 60, seconds % 60, i)
            })
            LyricsTimingStore.save(app, song, 250)
        }
        val moment = MemorySegment("moment", song.stableKey, 79000, 94000, "On the bus")
        var segment by mutableStateOf<MemorySegment?>(null)
        var dark by mutableStateOf(false)
        val relative = mutableLongStateOf(1000)
        var seek: Long? = null
        compose.setContent {
            RexyTheme(darkTheme = dark) {
                RexyPlayerHost(song, listOf(song), { _, _ -> },
                    PlaybackUiState(song, isPlaying = segment != null, durationMs = segment?.durationMs ?: song.durationMs,
                        queue = listOf(QueueTrack(0, song.title, song.artist)), currentIndex = 0, memorySegment = segment),
                    relative, 1, {}, { seek = it }, { _, _ -> }, { segment?.songPosition(relative.longValue) }, { null }, { null },
                    { false }, { _, _ -> false }, {}, onStartMemoryRadio = { segment = moment },
                    onExitMemoryRadio = { segment = null })
            }
        }
        for (appearance in listOf(false, true)) {
            compose.runOnIdle { dark = appearance }
            compose.onNodeWithContentDescription("Now Playing options").performClick()
            compose.onNodeWithText("Play Memory Radio").assertHasClickAction().performClick()
            compose.onNodeWithText("Memory Radio · 1 of 1 · On the bus").assertIsDisplayed()
            compose.onNodeWithText("1:20").assertIsDisplayed()
            compose.onNodeWithText("1:34").assertIsDisplayed()
            if (!appearance) {
                compose.onNodeWithContentDescription("Now Playing options").performClick()
                compose.onNodeWithText("Save moment").performClick()
                compose.waitUntil(5000) {
                    compose.onAllNodesWithText("Personal note (optional)").fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNode(hasText("Save moment") and hasClickAction()).performClick()
                compose.waitUntil(5000) { compose.onAllNodesWithText("Save moment").fetchSemanticsNodes().isEmpty() }
                val saved = RexyDatabase.create(app).memories().readAll().single { it.songKey == song.stableKey }
                assertEquals(80000L, saved.playbackPositionMs)
            }
            compose.onNodeWithContentDescription("Open lyrics").performClick()
            compose.onNodeWithText("On the bus").assertIsDisplayed()
            compose.waitUntil(10000) { compose.onAllNodesWithText("Marker 16").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Marker 16").assertIsDisplayed().performClick()
            compose.runOnIdle { assertEquals(1250L, seek) }
            compose.onAllNodesWithContentDescription("Close lyrics")[0].performClick()
            compose.onNodeWithContentDescription("Playback position").performSemanticsAction(SemanticsActions.SetProgress) {
                it(82000f)
            }
            compose.runOnIdle { assertEquals(3000L, seek) }
            compose.onNodeWithContentDescription("Now Playing options").performClick()
            compose.onNodeWithText("Exit Memory Radio").assertHasClickAction().performClick()
            compose.onNodeWithText("Memory Radio · 1 of 1 · On the bus").assertDoesNotExist()
        }
    }
}
