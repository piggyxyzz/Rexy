package com.rex.rexy.feature.home

import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso.pressBack
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.local.PlaylistSummary
import com.rex.rexy.feature.library.LibraryRoute
import com.rex.rexy.feature.library.LibrarySession
import com.rex.rexy.ui.theme.RexyTheme
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class HomeShortcutManagementTest {
    @get:Rule val compose = createComposeRule()
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = app.getSharedPreferences("home_shortcuts", 0)
    private val defaults = listOf("favorites", "added", "playlists", "albums").map { LibraryRoute(it).stateKey }

    @Test fun manageShortcutsInLight() = manageShortcuts(dark = false)

    @Test fun manageShortcutsInDark() = manageShortcuts(dark = true)

    private fun manageShortcuts(dark: Boolean) {
        val previous = prefs.getString("pins", null)
        val generation = mutableIntStateOf(0)
        check(prefs.edit().putString("pins", JSONArray(defaults).toString()).commit())
        try {
            compose.setContent {
                RexyTheme(darkTheme = dark) {
                    key(generation.intValue) {
                        val session = remember {
                            LibrarySession().apply {
                                playlists = listOf(
                                    PlaylistSummary("commute", "Commute", 0, 0),
                                    PlaylistSummary("late", "Late Night", 0, 0)
                                )
                            }
                        }
                        HomeCollections(rememberHomeShortcuts(emptyList(), session), 112.dp, {}, false, {})
                    }
                }
            }
            compose.waitUntil(15_000) {
                compose.onAllNodes(hasText("Edit") and hasClickAction()).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("Edit").performClick()
            compose.onNodeWithText("4 of 6 shortcuts").assertIsDisplayed()

            samplePickerMotion()
            compose.onNode(hasText("History") and hasAnyAncestor(isDialog())).performClick()
            assertEquals(defaults, readPins())
            pressBack()
            compose.onNodeWithText("Edit shortcuts").assertIsDisplayed()
            compose.onNodeWithText("Add shortcut").performClick()
            compose.onNodeWithText("2 slots left").assertIsDisplayed()
            compose.onNode(hasText("Favorites") and hasAnyAncestor(isDialog())).assertDoesNotExist()
            compose.onNode(hasText("History") and hasAnyAncestor(isDialog())).performClick()

            chooseCategory("Artists")
            awaitText("No unpinned shortcuts in Artists")
            chooseCategory("Albums")
            awaitText("No unpinned shortcuts in Albums")
            chooseCategory("Playlists")
            compose.onNodeWithText("Search shortcuts").performTextInput("neither")
            awaitText("No matching shortcuts")
            compose.onNodeWithContentDescription("Clear search").performClick()
            awaitText("Commute")
            val commuteRow = compose.onNode(hasText("Commute") and hasAnyAncestor(isDialog()))
            commuteRow.performTouchInput { click() }
            compose.onNodeWithText("1 slot left").assertIsDisplayed()
            commuteRow.performTouchInput { click() }
            compose.onNodeWithText("0 slots left").assertIsDisplayed()
            compose.onNode(hasText("Late Night") and hasAnyAncestor(isDialog())).assertIsNotEnabled()
            compose.onNodeWithText("Add 2 shortcuts").performClick()
            compose.onNodeWithText("6 of 6 shortcuts").assertIsDisplayed()
            compose.onNodeWithText("Add shortcut").assertIsNotEnabled()

            val history = LibraryRoute("history").stateKey
            val commute = LibraryRoute("playlistTracks", "commute").stateKey
            assertEquals(defaults + history + commute, readPins())
            compose.onNodeWithContentDescription("Reorder Favorites").performTouchInput {
                swipe(center, center + Offset(0f, 92.dp.toPx()), durationMillis = 450)
            }
            assertEquals(defaults.drop(1).take(2) + defaults.first() + defaults.last() + history + commute, readPins())
            val actions = compose.onNodeWithContentDescription("Reorder Commute")
                .fetchSemanticsNode().config[SemanticsActions.CustomActions]
            compose.runOnIdle { check(actions.single { it.label == "Move up" }.action()) }
            compose.onNodeWithContentDescription("Remove History").performClick()
            compose.onNodeWithText("5 of 6 shortcuts").assertIsDisplayed()
            val expected = defaults.drop(1).take(2) + defaults.first() + defaults.last() + commute
            assertEquals(expected, readPins())

            compose.onNodeWithText("Done").performClick()
            compose.onNode(hasText("Recently Added") and hasClickAction()).assertHasClickAction()
            compose.runOnIdle { generation.intValue++ }
            compose.waitUntil(15_000) {
                compose.onAllNodes(hasText("Edit") and hasClickAction()).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("Edit").performClick()
            compose.onNodeWithText("5 of 6 shortcuts").assertIsDisplayed()
            val first = compose.onNodeWithContentDescription("Reorder Recently Added").getUnclippedBoundsInRoot().top
            val moved = compose.onNodeWithContentDescription("Reorder Favorites").getUnclippedBoundsInRoot().top
            assertTrue(first < moved)
            assertEquals(expected, readPins())
        } finally {
            prefs.edit().putString("pins", previous).commit()
        }
    }

    private fun samplePickerMotion() {
        val editor = compose.onNodeWithText("Edit shortcuts")
        val picker = compose.onNodeWithText("Add shortcuts")
        val start = editor.getUnclippedBoundsInRoot().left
        compose.mainClock.autoAdvance = false
        try {
            compose.onNodeWithText("Add shortcut").performClick()
            compose.mainClock.advanceTimeBy(80)
            val incoming = picker.getUnclippedBoundsInRoot().left
            compose.mainClock.advanceTimeBy(320)
            assertTrue(incoming > picker.getUnclippedBoundsInRoot().left)

            compose.onNodeWithContentDescription("Back").performClick()
            compose.mainClock.advanceTimeBy(80)
            assertTrue(editor.getUnclippedBoundsInRoot().left < start)
            compose.mainClock.advanceTimeBy(320)
            assertEquals(start, editor.getUnclippedBoundsInRoot().left)

            compose.onNodeWithText("Add shortcut").performSemanticsAction(SemanticsActions.OnClick)
            compose.mainClock.advanceTimeBy(64)
            compose.onNodeWithContentDescription("Back").performSemanticsAction(SemanticsActions.OnClick)
            compose.mainClock.advanceTimeBy(80)
            compose.onNodeWithText("Add shortcut").performSemanticsAction(SemanticsActions.OnClick)
            compose.mainClock.advanceTimeBy(400)
        } finally {
            compose.mainClock.autoAdvance = true
        }
        picker.assertIsDisplayed()
    }

    private fun chooseCategory(label: String) {
        compose.onNode(hasText(label) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
            .performClick()
    }

    private fun awaitText(label: String) {
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText(label) and hasAnyAncestor(isDialog())).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun readPins(): List<String> {
        compose.waitForIdle()
        val saved = JSONArray(prefs.getString("pins", "[]"))
        return List(saved.length()) { saved.getString(it) }
    }
}
