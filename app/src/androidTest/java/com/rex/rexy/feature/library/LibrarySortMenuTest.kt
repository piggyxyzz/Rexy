package com.rex.rexy.feature.library

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rex.rexy.ui.theme.RexyTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LibrarySortMenuTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun sortPillYieldsToThePopupAndReturnsWithTheSelection() {
        val sort = mutableStateOf(LibrarySort.Title)
        val dark = mutableStateOf(false)
        compose.setContent {
            RexyTheme(darkTheme = dark.value) {
                LibrarySortMenu(sort, listOf(LibrarySort.Title, LibrarySort.Duration))
            }
        }

        compose.onNodeWithText("Title").assertIsDisplayed().performClick()
        compose.onNodeWithText("Title").assertIsNotEnabled()
        compose.onNodeWithText("Duration").assertIsDisplayed().performClick()
        compose.onNodeWithText("Duration").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(LibrarySort.Duration, sort.value)
            dark.value = true
        }
        compose.onNodeWithText("Duration").performClick()
        compose.onNodeWithText("Duration").assertIsNotEnabled()
        compose.onNodeWithText("Title").performClick()
        compose.onNodeWithText("Title").assertIsDisplayed()
        compose.runOnIdle { assertEquals(LibrarySort.Title, sort.value) }
    }
}
