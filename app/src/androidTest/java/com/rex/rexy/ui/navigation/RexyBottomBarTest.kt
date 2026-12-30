package com.rex.rexy.ui.navigation

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rex.rexy.ui.components.RexySearchField
import com.rex.rexy.ui.components.RexySearchFocusHost
import com.rex.rexy.ui.theme.RexyTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class RexyBottomBarTest {
    @get:Rule
    val compose = createComposeRule()

    private val bar get() = compose.onNodeWithTag("bottomBar")
    private val showSearch = mutableStateOf(false)

    @Before
    fun setUp() {
        compose.setContent {
            var selected by remember { mutableStateOf(RexyTab.Home) }
            var query by remember { mutableStateOf("") }
            RexyTheme(darkTheme = true) {
                RexySearchFocusHost {
                    Column {
                        if (showSearch.value) RexySearchField(query, { query = it }, "Search")
                        RexyBottomBar(
                            selectedTab = selected,
                            onTabSelected = { selected = it },
                            modifier = Modifier.testTag("bottomBar")
                        )
                    }
                }
            }
        }
    }

    @Test
    fun pillLiftsOnDownBeforeTouchSlopAndReturnsOnCancellation() {
        val resting = pillLuminance(RexyTab.Home)
        val home = tabCenter(RexyTab.Home)

        bar.performTouchInput { down(home) }
        val lifted = pillLuminance(RexyTab.Home)
        tab(RexyTab.Home).assertIsSelected()

        bar.performTouchInput { cancel() }
        val released = pillLuminance(RexyTab.Home)

        assertTrue("The stationary touch should lift and brighten the pill", lifted > resting + 0.005f)
        assertEquals(resting, released, 0.005f)
        tab(RexyTab.Home).assertIsSelected()
    }

    @Test
    fun dragFromPillMovesTheVisualBeforeCommittingOnRelease() {
        val home = tabCenter(RexyTab.Home)
        val search = tabCenter(RexyTab.Search)
        val restingSearch = pillLuminance(RexyTab.Search)

        bar.performTouchInput {
            down(home)
            moveTo(search)
        }

        tab(RexyTab.Home).assertIsSelected()
        tab(RexyTab.Search).assertIsNotSelected()
        assertTrue(
            "The pill should already be under the finger while dragging",
            pillLuminance(RexyTab.Search) > restingSearch + 0.005f
        )

        bar.performTouchInput { up() }
        tab(RexyTab.Search).assertIsSelected()
        tab(RexyTab.Home).assertIsNotSelected()
    }

    @Test
    fun shortFlickFromPillSelectsTheNextTab() {
        val home = tabCenter(RexyTab.Home)
        val discover = tabCenter(RexyTab.Discover)
        val release = home + (discover - home) * 0.42f

        bar.performTouchInput { swipe(home, release, durationMillis = 64L) }

        tab(RexyTab.Discover).assertIsSelected()
    }

    @Test
    fun ordinaryTabTapStillSelectsWithoutDragging() {
        val search = tabCenter(RexyTab.Search)
        bar.performTouchInput { click(search) }
        tab(RexyTab.Search).assertIsSelected()
    }

    @Test
    fun searchDismissalLeavesThePillAtRestAndTheNextTapSelectsATab() {
        compose.runOnIdle { showSearch.value = true }
        val field = compose.onNode(hasSetTextAction())
        field.performTextInput("Fixture")
        val resting = pillLuminance(RexyTab.Home)
        val home = tabCenter(RexyTab.Home)

        bar.performTouchInput { down(home) }
        assertEquals(resting, pillLuminance(RexyTab.Home), 0.005f)
        bar.performTouchInput { up() }
        field.assertIsNotFocused()

        val search = tabCenter(RexyTab.Search)
        bar.performTouchInput { click(search) }
        tab(RexyTab.Search).assertIsSelected()
    }

    private fun tab(tab: RexyTab) = compose.onNodeWithContentDescription(tab.title)

    private fun tabCenter(tab: RexyTab): Offset {
        val barBounds = bar.fetchSemanticsNode().boundsInRoot
        return tab(tab).fetchSemanticsNode().boundsInRoot.center - barBounds.topLeft
    }

    private fun pillLuminance(tab: RexyTab): Float {
        val barBounds = bar.fetchSemanticsNode().boundsInRoot
        val tabBounds = tab(tab).fetchSemanticsNode().boundsInRoot
        val pixels = bar.captureToImage().toPixelMap()
        val x = (tabBounds.center.x - barBounds.left).roundToInt()
        // Sample near the top of the pill, above the icon and label.
        val y = (tabBounds.top - barBounds.top + tabBounds.height / 12f).roundToInt()
        return pixels[x, y].luminance()
    }
}
