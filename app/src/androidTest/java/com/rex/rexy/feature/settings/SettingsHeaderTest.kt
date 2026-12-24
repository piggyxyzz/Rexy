package com.rex.rexy.feature.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.rex.rexy.data.settings.Appearance
import com.rex.rexy.ui.navigation.RexyCollapsingPage
import com.rex.rexy.ui.navigation.topScrollOffset
import com.rex.rexy.ui.theme.RexyTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SettingsHeaderTest {
    @get:Rule val compose = createComposeRule()

    @Test fun settingsBackRemainsFixedWhileScrolling() {
        var backs = 0
        compose.setContent {
            RexyTheme(darkTheme = true) {
                SettingsScreen(Appearance.Dark, {}, { backs++ }, {}, {})
            }
        }

        val back = compose.onNodeWithContentDescription("Back").assertIsDisplayed()
        val initialBounds = back.fetchSemanticsNode().boundsInRoot
        compose.onNodeWithText("Made for the love of music.").performScrollTo().assertIsDisplayed()
        back.assertIsDisplayed()
        assertEquals(initialBounds, back.fetchSemanticsNode().boundsInRoot)
        back.performClick()
        compose.runOnIdle { assertEquals(1, backs) }
    }

    @Test fun backupHeaderCollapsesAndKeepsTitleAndBackVisible() {
        var backs = 0
        compose.setContent {
            RexyTheme(darkTheme = false) {
                BackupRestoreScreen(onBack = { backs++ })
            }
        }

        val back = compose.onNodeWithContentDescription("Back").assertIsDisplayed()
        val title = compose.onNodeWithText("Backup & Restore").assertIsDisplayed()
        val expandedTop = title.fetchSemanticsNode().boundsInRoot.top

        compose.onNode(hasScrollAction()).performTouchInput { swipeUp() }
        compose.onNode(hasScrollAction()).performTouchInput { swipeUp() }
        title.assertIsDisplayed()
        assertTrue(title.fetchSemanticsNode().boundsInRoot.top < expandedTop)

        compose.onNodeWithText("Music files are not included.", substring = true).performScrollTo().assertIsDisplayed()
        title.assertIsDisplayed()
        back.assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, backs) }
    }

    @Test fun longHeadingWrapsInExpandedAndCollapsedHeadersAtLargeFontSize() {
        val heading = SettingsInfoPage.TagLib.heading
        compose.setContent {
            RexyTheme(darkTheme = true) {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                    Box(Modifier.width(320.dp).fillMaxHeight()) {
                        val listState = rememberLazyListState()
                        RexyCollapsingPage(
                            heading,
                            navigationIcon = { SettingsBackButton(onClick = {}) },
                            scrollOffset = listState::topScrollOffset
                        ) { insets ->
                            LazyColumn(Modifier.fillMaxSize().padding(insets).testTag("Page body"), state = listState) {
                                items((1..30).toList()) { item ->
                                    Text("Item $item", Modifier.height(48.dp))
                                }
                            }
                        }
                    }
                }
            }
        }

        fun assertWrappedHeading() {
            val layouts = mutableListOf<TextLayoutResult>()
            val title = compose.onNodeWithText(heading).assertIsDisplayed()
            title.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            assertTrue(layout.lineCount > 1)
            assertFalse(layout.hasVisualOverflow)
            assertTrue(title.fetchSemanticsNode().boundsInRoot.height >= layout.size.height - 1f)
            compose.onNodeWithContentDescription("Back").assertIsDisplayed()
        }

        assertWrappedHeading()
        val expanded = compose.onNodeWithTag("Page body").fetchSemanticsNode().boundsInRoot.top
        compose.onNodeWithTag("Page body").performTouchInput { swipeUp() }
        compose.onNodeWithTag("Page body").performTouchInput { swipeUp() }
        val collapsed = compose.onNodeWithTag("Page body").fetchSemanticsNode().boundsInRoot.top
        assertTrue(collapsed < expanded)
        assertWrappedHeading()
    }
}
