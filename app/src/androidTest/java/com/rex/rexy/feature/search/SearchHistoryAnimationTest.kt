package com.rex.rexy.feature.search

import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.ui.theme.RexyTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SearchHistoryAnimationTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun consecutiveRemovalAndClearAllLeaveNoRecentSearches() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fixturePrefs = "search_history_animation_test"
        val prefs = context.getSharedPreferences(fixturePrefs, Context.MODE_PRIVATE)
        prefs.edit().putString("recent", "First query\nSecond query\nThird query").commit()
        try {
            compose.setContent {
                val activityContext = LocalContext.current
                val isolatedContext = object : ContextWrapper(activityContext) {
                    override fun getSharedPreferences(name: String, mode: Int) =
                        if (name == "rexy_search") prefs else super.getSharedPreferences(name, mode)
                }
                CompositionLocalProvider(LocalContext provides isolatedContext) {
                    RexyTheme(darkTheme = false) {
                        SearchScreen(
                            songs = listOf(LocalSong(1, "Test song", "Test artist", 1000, Uri.EMPTY)),
                            permissionGranted = true, isLoading = false, hasError = false,
                            onRequestMusicPermission = {}, query = "", onQueryChange = {},
                            onSongSelected = { _, _ -> }
                        )
                    }
                }
            }

            compose.mainClock.autoAdvance = false
            compose.onNodeWithContentDescription("Remove search for First query").performClick()
            compose.mainClock.advanceTimeByFrame()
            compose.onNodeWithContentDescription("Remove search for Second query").performClick()
            compose.mainClock.advanceTimeByFrame()
            compose.onNodeWithText("Clear all").performClick()
            compose.mainClock.advanceTimeBy(400)
            compose.onNodeWithText("Recent searches").assertDoesNotExist()
            compose.onNodeWithText("First query").assertDoesNotExist()
            compose.onNodeWithText("Second query").assertDoesNotExist()
            compose.onNodeWithText("Third query").assertDoesNotExist()
            compose.onNodeWithText("Browse artists").assertIsDisplayed()
            assertEquals("", prefs.getString("recent", null))
        } finally {
            compose.mainClock.autoAdvance = true
            context.deleteSharedPreferences(fixturePrefs)
        }
    }
}
