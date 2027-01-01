package com.rex.rexy.ui.player

import android.content.ContentUris
import android.net.Uri
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso
import androidx.test.filters.SdkSuppress
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.LocalSongReader
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.data.metadata.MetadataCorrection
import com.rex.rexy.data.metadata.MetadataCorrectionTest
import com.rex.rexy.data.metadata.installTagFixture
import com.rex.rexy.data.metadata.readEmbeddedTags
import com.rex.rexy.ui.theme.RexyTheme
import java.net.SocketTimeoutException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

class SongInformationEditTest {
    @get:Rule val compose = createComposeRule()

    @OptIn(ExperimentalTestApi::class)
    @SdkSuppress(minSdkVersion = 29)
    @Test fun clearingAlbumKeepsCompleteDateUntilYearIsExplicitlyCleared() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val uri = installTagFixture(app, "flac", date = "2021-07-16")
        try {
            var song by mutableStateOf(requireNotNull(LocalSongReader.readById(app, ContentUris.parseId(uri))))
            var dark by mutableStateOf(false)
            compose.setContent {
                RexyTheme(darkTheme = dark) {
                    SongInformationSheet(song, rememberUpdatedState(MaterialTheme.colorScheme.surface), true,
                        onTagsSaved = { song = it }, onDismiss = {})
                }
            }
            fun edit() {
                compose.waitUntilExactlyOneExists(hasText("Edit information") and isEnabled(), 5000)
                compose.onNodeWithText("Edit information").performClick()
            }
            fun save() {
                compose.onNodeWithText("Save changes").performClick()
                compose.waitUntilExactlyOneExists(hasText("Tags saved to the audio file."), 15000)
            }
            edit()
            val inputs = compose.onAllNodes(hasSetTextAction())
            inputs[2].assertTextContains("Rexy fixture album").performTextClearance()
            save()
            val afterAlbum = readEmbeddedTags(app, uri)
            assertEquals(listOf("2021-07-16"), afterAlbum["DATE"])
            assertFalse("Album survived a successful save", "ALBUM" in afterAlbum)

            compose.runOnIdle { dark = true }
            edit()
            inputs[3].performTextReplacement("2024")
            inputs[3].performTextClearance()
            save()
            val afterYear = readEmbeddedTags(app, uri)
            assertFalse("DATE" in afterYear)
            assertFalse("ALBUM" in afterYear)
        } finally {
            app.contentResolver.delete(uri, null, null)
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun previousDraftIsExplicitAndUnavailableFileCannotSave() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val file = MetadataCorrectionTest.fixture(app, "mp3")
        val original = file.readBytes().toList()
        val raw = LocalSong(99, "Local title", "Original singer", 6000, Uri.fromFile(file), "Original album")
        val dark = mutableStateOf(false)
        var saves = 0
        try {
            compose.setContent {
                RexyTheme(darkTheme = dark.value) {
                    SongInformationSheet(
                        song = raw.copy(correction = MetadataCorrection(raw.stableKey, "Draft title", "Draft artist", null)),
                        panelTint = rememberUpdatedState(MaterialTheme.colorScheme.surface),
                        editable = true,
                        onTagsSaved = { saves++ },
                        onDismiss = {}
                    )
                }
            }
            compose.waitUntilExactlyOneExists(hasText("Edit information") and isEnabled(), 5000)
            compose.onNodeWithText("Edit information").performClick()
            val inputs = compose.onAllNodes(hasSetTextAction())
            inputs[0].assertTextContains("Rexy fixture title")
            inputs[1].assertTextContains("Rexy fixture artist")
            compose.onNodeWithText("Use previous Rexy edit").performScrollTo().performClick()
            inputs[0].assertTextContains("Draft title")
            inputs[1].assertTextContains("Draft artist")
            compose.runOnIdle { dark.value = true }
            compose.onNodeWithText("Save changes").performClick()
            compose.waitUntilExactlyOneExists(hasText("The file is unavailable for editing."), 5000)
            assertEquals(0, saves)
            assertEquals(original, file.readBytes().toList())
        } finally { file.delete() }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun retryAndBackUseTheOriginAndKeepTheDraft() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val file = MetadataCorrectionTest.fixture(app, "mp3")
        val song = LocalSong(99, "Local title", "Original singer", 100, Uri.fromFile(file), "Original album")
        var calls = 0
        var duration = 0L
        var searchTitle = ""
        try {
            compose.setContent {
                RexyTheme(darkTheme = true) {
                    SongInformationSheet(song, rememberUpdatedState(MaterialTheme.colorScheme.surface), true,
                        lookup = {
                            duration = it.durationMs
                            searchTitle = it.title
                            if (++calls == 1) throw SocketTimeoutException()
                            emptyList()
                        }, onDismiss = {})
                }
            }
            fun action(label: String) = compose.onNode(hasText(label) and hasClickAction())
            compose.waitUntilExactlyOneExists(hasText("Find metadata") and isEnabled(), 5000)
            action("Find metadata").performClick()
            compose.waitUntilExactlyOneExists(hasText("Retry"), 5000)
            action("Retry").performClick()
            compose.waitUntilExactlyOneExists(hasText("No matches found. Check the title and artist."), 5000)
            Espresso.pressBack()
            action("Edit information").assertIsDisplayed().performClick()
            val title = compose.onAllNodes(hasSetTextAction())[0]
            title.performTextReplacement("Typed draft")
            action("Find metadata").performScrollTo().performClick()
            compose.waitUntilExactlyOneExists(hasText("No matches found. Check the title and artist."), 5000)
            action("Back").performClick()
            title.assertTextContains("Typed draft")
            compose.runOnIdle {
                assertEquals("Typed draft", searchTitle)
                assertEquals(true, duration in 5900..6200)
            }
        } finally { file.delete() }
    }

    @Test fun sheetPullScrollsFirstAndCancelsWithoutClosing() {
        var visible by mutableStateOf(true)
        var firstIndex = { 0 }
        compose.setContent {
            RexyTheme(darkTheme = false) {
                if (visible) RexyPlayerSheet("Sheet", rememberUpdatedState(MaterialTheme.colorScheme.surface),
                    onDismiss = { visible = false }) {
                    val state = rememberLazyListState()
                    firstIndex = { state.firstVisibleItemIndex }
                    LazyColumn(Modifier.height(260.dp).testTag("Sheet list"), state = state) {
                        items(30) { Text("Row $it", Modifier.height(44.dp)) }
                    }
                }
            }
        }
        val list = compose.onNodeWithTag("Sheet list")
        list.performScrollToIndex(14)
        list.performTouchInput {
            swipe(Offset(center.x, height * .2f), Offset(center.x, height * .6f), 350)
        }
        compose.runOnIdle {
            assertEquals(true, visible)
            assertEquals(true, firstIndex() in 1..13)
        }
        list.performScrollToIndex(0)
        list.performTouchInput {
            down(Offset(center.x, height * .15f))
            moveTo(Offset(center.x, height * .85f), delayMillis = 300)
            cancel()
        }
        compose.runOnIdle { assertEquals(true, visible) }
        list.performTouchInput { swipeDown(durationMillis = 350) }
        compose.waitUntil(5000) { !visible }
        assertFalse(visible)
    }
}
