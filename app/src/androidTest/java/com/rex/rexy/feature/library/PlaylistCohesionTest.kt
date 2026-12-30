package com.rex.rexy.feature.library

import android.net.Uri
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.PlaylistStore
import com.rex.rexy.data.local.PlaylistSummary
import com.rex.rexy.ui.theme.RexyTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaylistCohesionTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun nameSheetFocusesAutomaticallyInLightAppearance() {
        val saved = mutableStateOf("")
        compose.setContent {
            RexyTheme(darkTheme = false) {
                PlaylistNameSheet("Rename playlist", "Before", "Save", false, null, {}) { name, close ->
                    saved.value = name
                    close()
                }
            }
        }

        val field = compose.onNode(hasSetTextAction()).assertIsFocused()
        field.performTextClearance()
        field.performTextInput("After")
        field.assertTextContains("After")
        compose.onNodeWithText("Save").assertIsEnabled().performClick()
        compose.waitUntil(5_000) { saved.value == "After" }
    }

    @Test
    fun pickerSelectionSortingAndLongPressReorderInDarkAppearance() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val id = runBlocking { PlaylistStore.create(context, "Cohesion fixture") }
        fun song(idNumber: Long, title: String) =
            LocalSong(idNumber, title, "Fixture artist", 1_000, Uri.parse("file:///$id/$title.mp3"))
        val songs = listOf(song(1, "Zebra"), song(2, "Alpha"), song(3, "Bravo"))
        try {
            runBlocking { PlaylistStore.add(context, id, songs.take(2)) }
            compose.setContent {
                RexyTheme(darkTheme = true) {
                    PlaylistTracksPage(
                        PlaylistSummary(id, "Cohesion fixture", 0, 3), id, songs, null,
                        onBack = {}, onSongSelected = { _, _ -> }, active = false, isPlaying = false,
                        onPlay = {}, onShuffle = {}, currentSong = null
                    )
                }
            }

            compose.onNodeWithText("Add songs").performClick()
            val field = compose.onNode(hasSetTextAction())
            field.performTextInput("Bra")
            val bravo = compose.onNodeWithText("Bravo")
            bravo.performTouchInput { click() }
            field.assertIsNotFocused().assertTextContains("Bra")
            bravo.assertIsOff()
            bravo.performTouchInput { click() }
            bravo.assertIsOn()
            compose.onNodeWithText("Add (1)").assertIsDisplayed().performClick()
            compose.waitUntil(5_000) { runBlocking { PlaylistStore.observeTracks(context, id).first().size == 3 } }
            compose.onNodeWithText("Custom order").performClick()
            compose.onNodeWithText("Title").performClick()
            compose.onNodeWithText("Title").assertIsDisplayed().performClick()
            compose.onNodeWithText("Custom order").performClick()
            compose.onNodeWithContentDescription("Back").assertIsDisplayed()
            val first = compose.onNodeWithText("Zebra")
            val second = compose.onNodeWithText("Alpha")
            val rowDistance = second.fetchSemanticsNode().boundsInRoot.center.y -
                first.fetchSemanticsNode().boundsInRoot.center.y
            first.performTouchInput { down(center) }
            compose.mainClock.advanceTimeBy(800)
            first.performTouchInput {
                moveBy(Offset(0f, rowDistance * 0.85f))
                up()
            }
            compose.waitUntil(5_000) {
                runBlocking { PlaylistStore.observeTracks(context, id).first().first().title == "Alpha" }
            }
            assertEquals(
                listOf("Alpha", "Zebra", "Bravo"),
                runBlocking { PlaylistStore.observeTracks(context, id).first().map { it.title } }
            )
        } finally {
            runBlocking { PlaylistStore.delete(context, id) }
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun destinationRowsShowMembershipAndCreationReturnsToTheList() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val song = LocalSong(400, "A playlist fixture", "Fixture artist", 6000, Uri.EMPTY)
        val included = runBlocking { PlaylistStore.create(context, "Already contains fixture", song) }
        val target = runBlocking { PlaylistStore.create(context, "Destination fixture") }
        val visible = mutableStateOf(true)
        try {
            compose.setContent {
                RexyTheme(darkTheme = false) {
                    if (visible.value) AddToPlaylistSheet(song, listOf(song),
                        rememberUpdatedState(MaterialTheme.colorScheme.surface)) { visible.value = false }
                }
            }
            val alreadyAdded = hasText("Already contains fixture") and hasText("Already added")
            compose.waitUntilExactlyOneExists(alreadyAdded, 5000)
            compose.onNode(alreadyAdded).assertIsNotEnabled()
            compose.onNode(hasText("New playlist") and hasClickAction()).performClick()
            val name = compose.onNode(hasSetTextAction()).assertIsFocused()
            name.performTextInput("Retained name")
            compose.onNode(hasText("Back") and hasClickAction()).performClick()
            compose.onNode(hasText("New playlist") and hasClickAction()).performClick()
            name.assertTextContains("Retained name")
            compose.onNode(hasText("Back") and hasClickAction()).performClick()
            compose.onNodeWithText("Destination fixture").performClick()
            compose.waitUntil(5000) { !visible.value }
            assertEquals(listOf(song.title), runBlocking {
                PlaylistStore.observeTracks(context, target).first().map { it.title }
            })
        } finally {
            runBlocking {
                PlaylistStore.delete(context, included)
                PlaylistStore.delete(context, target)
            }
        }
    }
}
