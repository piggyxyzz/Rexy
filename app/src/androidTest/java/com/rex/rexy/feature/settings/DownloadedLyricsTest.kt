package com.rex.rexy.feature.settings

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.local.LyricsEntry
import com.rex.rexy.data.local.RexyDatabase
import com.rex.rexy.data.lyrics.LyricsRepository.SavedLyricsEntry
import com.rex.rexy.ui.theme.RexyTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DownloadedLyricsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun searchAndRemoveOneOfThousandsOfDownloads() {
        val entries = (1..5_000).map { index ->
            val key = "song-$index"
            SavedLyricsEntry(key, "Title $index", "Artist $index", index % 2 == 0, 1024, listOf(key))
        }
        val lyrics = mutableStateOf(DownloadedLyrics(entries))
        compose.setContent {
            RexyTheme(darkTheme = true) {
                DownloadedLyricsScreen(
                    lyrics = lyrics.value,
                    loadFailed = false,
                    busy = false,
                    onRetry = {},
                    onRemove = { entry ->
                        lyrics.value = DownloadedLyrics(lyrics.value.entries.filterNot { it.songUri == entry.songUri })
                    },
                    onBack = {}
                )
            }
        }

        compose.onNodeWithText("Search downloaded lyrics").performTextInput("Artist 5000")
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Title 5000").fetchSemanticsNodes().size == 1
        }
        compose.onNodeWithText("Title 5000").assertIsDisplayed()
        compose.onNodeWithContentDescription("Options for Title 5000").performClick()
        compose.onNodeWithText("Remove").performClick()
        compose.onNodeWithText("Remove lyrics?").assertIsDisplayed()
        compose.onNodeWithText("Remove").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("No matching songs.").fetchSemanticsNodes().size == 1
        }
        compose.onNodeWithText("4999 songs", substring = true).assertIsDisplayed()

        compose.runOnIdle { lyrics.value = DownloadedLyrics(emptyList()) }
        compose.onNodeWithText("No downloaded lyrics yet.").assertIsDisplayed()
    }

    @Test
    fun metadataCountsUtf8BytesAndDeletionPreservesOtherSources() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, RexyDatabase::class.java).build()
        try {
            val dao = database.lyrics()
            val payload = "Café 🌙"
            val fetched = LyricsEntry("one", "fetched", "Title", "Artist", "", 0, payload, true, null)
            dao.put(fetched)
            dao.put(fetched.copy(source = "user"))
            dao.put(fetched.copy(source = "embedded"))
            dao.put(fetched.copy(songKey = "two", isSynced = false))
            val metadata = dao.downloadedMetadata().associateBy { it.songKey }
            assertEquals(setOf("one", "two"), metadata.keys)
            assertEquals(payload.toByteArray(Charsets.UTF_8).size.toLong(), metadata.getValue("one").sizeBytes)

            dao.removeDownloaded("one")
            assertEquals(listOf("two"), dao.downloadedMetadata().map { it.songKey })
            dao.clearDownloaded()
            assertEquals(emptyList<String>(), dao.downloadedMetadata().map { it.songKey })
            assertEquals(setOf("user", "embedded"), dao.forSong("one").map { it.source }.toSet())
        } finally {
            database.close()
        }
    }
}
