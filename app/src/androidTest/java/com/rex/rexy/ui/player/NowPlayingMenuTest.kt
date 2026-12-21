package com.rex.rexy.ui.player

import android.net.Uri
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.local.*
import com.rex.rexy.ui.theme.RexyTheme
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class NowPlayingMenuTest {
    @get:Rule val compose = createComposeRule()
    private val song = LocalSong(1, "Title", "Artist", 123000, Uri.EMPTY, "Album", 7)

    @Test fun lightMenu() = checkMenu(false, song)
    @Test fun darkMenu() = checkMenu(true, song)
    @Test fun missingTags() = checkMenu(false, song.copy(artist = "Unknown artist", album = "Unknown album"))

    private fun checkMenu(dark: Boolean, item: LocalSong) {
        var destination: Pair<String, String>? = null
        var openedConnect = false
        compose.setContent {
            RexyTheme(darkTheme = dark) {
                NowPlayingMenu(item, {}, {}, { page, key -> destination = page to key },
                    Modifier, rememberUpdatedState(MaterialTheme.colorScheme.surface), {}, {},
                    onRexyConnect = { openedConnect = true })
            }
        }
        compose.onNodeWithContentDescription("Now Playing options").performClick()
        val labels = mutableListOf("Add to playlist", "Save moment", "Song memories", "Show in library")
        if (item == song) labels.addAll(listOf("Go to artist", "Go to album"))
        else {
            compose.onNodeWithText("Go to artist").assertDoesNotExist()
            compose.onNodeWithText("Go to album").assertDoesNotExist()
        }
        labels.addAll(listOf("Song information", "Rexy Connect"))
        val tops = labels.map { compose.onNodeWithText(it).assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top }
        assertTrue(tops.zipWithNext().all { (a, b) -> a < b })
        if (item == song) {
            compose.onNodeWithText(if (dark) "Go to artist" else "Go to album").performClick()
            compose.runOnIdle {
                assertEquals(if (dark) "artistTracks" to "Artist" else "albumTracks" to "id:7", destination)
            }
            compose.onNodeWithContentDescription("Now Playing options").performClick()
        }
        compose.onNodeWithText("Rexy Connect").performClick()
        compose.runOnIdle { assertTrue(openedConnect) }
    }

    @Test fun fileAndPlaylist() = runBlocking<Unit> {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext
        val file = File.createTempFile("track", ".mp3", app.cacheDir)
        instrumentation.context.assets.open("artwork/with-cover.mp3").use { input ->
            file.outputStream().use { input.copyTo(it) }
        }
        val local = song.copy(uri = Uri.fromFile(file))
        val details = readSongInformation(app, local).toMap()
        for (label in listOf("Audio format", "Sample rate", "Bitrate", "Duration", "File size", "Storage location")) {
            assertTrue(label, !details[label].isNullOrEmpty())
        }
        val id = PlaylistStore.create(app, "Fixture", local)
        PlaylistStore.add(app, id, listOf(local))
        assertEquals(local.stableKey, RexyDatabase.create(app).playlists().readTracks(id).single().songKey)
    }
}
