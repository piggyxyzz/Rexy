package com.rex.rexy.feature.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.room.Room
import androidx.test.espresso.Espresso.pressBack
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
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(AndroidJUnit4::class)
class DownloadedLyricsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun searchAndDismissInLight() = checkSearch(dark = false)
    @Test fun searchAndDismissInDark() = checkSearch(dark = true)

    @OptIn(ExperimentalLayoutApi::class)
    private fun checkSearch(dark: Boolean) {
        var exits = 0
        val keyboardHidden = AtomicBoolean()
        val entry = SavedLyricsEntry("third", "Third recording", "Artist", true, 1024, listOf("third"))
        compose.setContent {
            val hidden = !WindowInsets.isImeVisible && WindowInsets.ime.getBottom(LocalDensity.current) == 0
            SideEffect { keyboardHidden.set(hidden) }
            BackHandler { exits++ }
            RexyTheme(darkTheme = dark) {
                DownloadedLyricsScreen(
                    DownloadedLyrics(listOf(entry)), loadFailed = false, busy = false,
                    onRetry = {}, onRemove = {}, onBack = { exits++ }
                )
            }
        }

        val field = compose.onNode(hasSetTextAction())
        val cancel = compose.onNodeWithText("Cancel")
        cancel.assertDoesNotExist()
        field.performTextInput("First")
        cancel.assertIsDisplayed()
        compose.onNodeWithContentDescription("Clear search").performTouchInput { click() }
        field.assertIsFocused().assertTextContains("")
        field.performTextInput("Second")
        cancel.performTouchInput { click() }
        field.assertIsNotFocused().assertTextContains("")
        cancel.assertDoesNotExist()

        field.performTextInput("Third")
        val options = compose.onNodeWithContentDescription("Options for Third recording")
        compose.waitUntil(5_000) {
            compose.onAllNodesWithContentDescription("Options for Third recording").fetchSemanticsNodes().isNotEmpty()
        }
        options.performTouchInput { click() }
        compose.waitUntil(5_000) { keyboardHidden.get() }
        field.assertIsNotFocused().assertTextContains("Third")
        cancel.assertDoesNotExist()
        compose.onNode(isPopup()).assertDoesNotExist()
        options.performTouchInput { click() }
        compose.onNode(isPopup()).assertExists()
        pressBack()
        compose.onNodeWithContentDescription("Back").performClick()
        field.assertTextContains("")
        field.performTextInput("Fourth")
        field.performImeAction()
        compose.waitUntil(5_000) { keyboardHidden.get() }
        field.assertIsNotFocused().assertTextContains("Fourth")
        pressBack()
        field.assertTextContains("")
        compose.runOnIdle { assertEquals(0, exits) }
        pressBack()
        compose.runOnIdle { assertEquals(1, exits) }
    }

    @Test fun removalRequiresConfirmationInLight() = checkRemoval(dark = false)
    @Test fun removalRequiresConfirmationInDark() = checkRemoval(dark = true)

    private fun checkRemoval(dark: Boolean) {
        val entry = SavedLyricsEntry("one", "First", "Artist", true, 1024, listOf("one"))
        val lyrics = DownloadedLyrics(listOf(entry))
        val busy = mutableStateOf(true)
        val removed = mutableListOf<SavedLyricsEntry>()
        compose.setContent {
            RexyTheme(darkTheme = dark) {
                DownloadedLyricsScreen(
                    lyrics, loadFailed = false, busy = busy.value, onRetry = {},
                    onRemove = { removed.add(it) }, onBack = { error("Unexpected navigation") }
                )
            }
        }
        val options = compose.onNodeWithContentDescription("Options for First")
        options.assertIsNotEnabled()
        compose.runOnIdle { busy.value = false }
        options.performClick()
        compose.onNode(isPopup()).assertExists()
        pressBack()
        compose.onNode(isPopup()).assertDoesNotExist()

        fun requestRemoval() {
            options.performClick()
            compose.onNodeWithText("Remove").performClick()
            compose.onNodeWithText("Remove lyrics?").assertIsDisplayed()
        }
        requestRemoval()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNode(isDialog()).assertDoesNotExist()
        requestRemoval()
        compose.onNode(isDialog()).performTouchInput { click(Offset(12f, 12f)) }
        compose.onNode(isDialog()).assertDoesNotExist()
        requestRemoval()
        pressBack()
        compose.onNode(isDialog()).assertDoesNotExist()
        requestRemoval()
        compose.runOnIdle { assertEquals(emptyList<SavedLyricsEntry>(), removed) }
        compose.onNodeWithText("Remove").performClick()
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(entry), removed) }
    }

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

        val field = compose.onNode(hasSetTextAction())
        field.performTextInput("Artist 5000")
        field.performImeAction()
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
