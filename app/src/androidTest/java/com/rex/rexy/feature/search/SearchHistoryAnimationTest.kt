package com.rex.rexy.feature.search

import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.espresso.Espresso.pressBack
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.ui.app.MusicLibraryReadStatus
import com.rex.rexy.ui.theme.RexyTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(AndroidJUnit4::class)
class SearchHistoryAnimationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun matchingEditsKeepTheListMountedAndResetItsPosition() {
        val songs = List(100) { LocalSong(it.toLong(), "Fixture $it", "Artist", 1000,
            Uri.parse("file:///search/$it.mp3")) }
        val query = mutableStateOf("Fix")
        val session = SearchSession()
        compose.setContent {
            RexyTheme(darkTheme = false) {
                SearchScreen(songs, true, false, false, {}, query.value, { query.value = it },
                    { _, _ -> }, session = session)
            }
        }
        compose.waitUntil(5000) { session.matches?.term == "Fix" }
        val results = compose.onNode(hasScrollToIndexAction())
        val initial = results.fetchSemanticsNode().id
        results.performScrollToIndex(40)
        for (term in listOf("Fixture", "Fixture 1", "Fix")) {
            compose.runOnIdle { query.value = term }
            compose.waitUntil(5000) { session.matches?.term == term }
            assertEquals(initial, results.fetchSemanticsNode().id)
            compose.onNodeWithText("Play all").assertIsDisplayed().assertIsEnabled()
        }
    }

    @Test fun failedRefreshDisablesStalePlaybackAndRetryRecoversTheCurrentQuery() {
        val removed = LocalSong(1, "Fixture removed", "Artist", 1000,
            Uri.parse("content://media/external/audio/media/1"))
        val kept = removed.copy(id = 2, title = "Fixture kept",
            uri = Uri.parse("content://media/external/audio/media/2"))
        val songs = mutableStateOf(listOf(removed, kept))
        val revision = mutableStateOf(0 to 0)
        val libraryRead = MusicLibraryReadStatus().apply { complete(revision.value, succeeded = true) }
        val played = mutableStateOf<Pair<LocalSong, List<LocalSong>>?>(null)
        var retries = 0

        compose.setContent {
            RexyTheme(darkTheme = false) {
                SearchScreen(
                    songs = songs.value, permissionGranted = true, isLoading = false,
                    hasError = libraryRead.hasFailed(revision.value),
                    onRequestMusicPermission = {}, query = "Fixture", onQueryChange = {},
                    onSongSelected = { song, queue -> played.value = song to queue },
                    onRetryLibrary = {
                        retries++
                        revision.value = retries + 1 to 0
                    },
                    readPlaybackLibrary = { songs.value.takeIf { libraryRead.isVerified(revision.value) }.orEmpty() }
                )
            }
        }

        compose.waitUntil(5_000) { compose.onAllNodesWithText(removed.title).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Play all").assertIsEnabled()
        compose.runOnIdle { revision.value = 1 to 0 }
        compose.onNodeWithText(removed.title).assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithText("Play all").assertIsNotEnabled()

        compose.runOnIdle { libraryRead.complete(revision.value, succeeded = false) }
        compose.onNodeWithText("Unable to read your music library.").assertIsDisplayed()
        compose.onNodeWithText("Try again").performClick()
        compose.runOnIdle {
            assertEquals(1, retries)
            assertEquals(null, played.value)
        }
        compose.onNodeWithText("Play all").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).assertTextContains("Fixture")

        compose.runOnIdle {
            songs.value = listOf(kept)
            libraryRead.complete(revision.value, succeeded = true)
        }
        compose.onNodeWithText("Play all").assertIsEnabled().performClick()
        compose.waitUntil(5_000) { played.value != null }
        compose.runOnIdle { assertEquals(kept to listOf(kept), played.value) }
    }

    @Test fun retainedRowsUseTheLatestLibraryForBothTrackAndPlayAllActions() {
        fun song(id: Long, title: String) = LocalSong(id, title, "Artist", 1000,
            Uri.parse("content://media/external/audio/media/$id"))
        val removed = song(1, "Fixture A")
        val replaced = song(2, "Fixture B")
        val first = song(3, "Fixture C")
        val last = song(4, "Fixture D")
        val displayed = listOf(removed, replaced, first, last)
        val latest = mutableStateOf(displayed)
        val played = mutableStateOf(emptyList<Pair<LocalSong, List<LocalSong>>>())
        compose.setContent {
            RexyTheme(darkTheme = true) {
                SearchScreen(
                    songs = displayed, permissionGranted = true, isLoading = false, hasError = false,
                    onRequestMusicPermission = {}, query = "Fixture", onQueryChange = {},
                    onSongSelected = { song, queue -> played.value = played.value + (song to queue) },
                    readPlaybackLibrary = { latest.value }
                )
            }
        }
        compose.waitUntil(5_000) { compose.onAllNodesWithText(removed.title).fetchSemanticsNodes().isNotEmpty() }
        val updatedFirst = first.copy(dateAddedSeconds = 123)
        compose.runOnIdle { latest.value = listOf(last, replaced.copy(title = "Different track"), updatedFirst) }

        compose.onNodeWithText(removed.title).assertIsDisplayed().performClick()
        compose.onNodeWithText(replaced.title).assertIsDisplayed().performClick()
        compose.onNodeWithText(last.title).performClick()
        compose.waitUntil(5_000) { played.value.isNotEmpty() }
        compose.runOnIdle { assertEquals(listOf(last to listOf(updatedFirst, last)), played.value) }

        compose.onNodeWithText("Play all").performClick()
        compose.waitUntil(5_000) { played.value.size >= 2 }
        compose.runOnIdle {
            assertEquals(
                listOf(last to listOf(updatedFirst, last), updatedFirst to listOf(updatedFirst, last)),
                played.value
            )
            assertEquals(null, resolveSearchPlayback(displayed, latest.value, removed))
            assertEquals(null, resolveSearchPlayback(displayed, latest.value, replaced))
        }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Test
    fun backDismissesKeyboardThenClearsQueryThenDelegates() {
        val query = mutableStateOf("Test song")
        val imeVisible = AtomicBoolean()
        var parentBackCount = 0
        val songs = listOf(LocalSong(1, "Test song", "Test artist", 1000, Uri.EMPTY))

        compose.setContent {
            val visible = WindowInsets.isImeVisible
            SideEffect { imeVisible.set(visible) }
            BackHandler { parentBackCount++ }
            RexyTheme(darkTheme = false) {
                SearchScreen(
                    songs = songs,
                    permissionGranted = true,
                    isLoading = false,
                    hasError = false,
                    onRequestMusicPermission = {},
                    query = query.value,
                    onQueryChange = { query.value = it },
                    onSongSelected = { _, _ -> }
                )
            }
        }

        compose.onNode(hasSetTextAction()).performClick()
        compose.waitUntil(5_000) { imeVisible.get() }
        pressBack()
        compose.waitUntil(5_000) { !imeVisible.get() }
        compose.runOnIdle {
            assertEquals("Test song", query.value)
            assertEquals(0, parentBackCount)
        }

        pressBack()
        compose.onNodeWithText("Browse artists").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).assertIsNotFocused()
        compose.runOnIdle {
            assertEquals("", query.value)
            assertEquals(false, imeVisible.get())
            assertEquals(0, parentBackCount)
        }

        pressBack()
        compose.runOnIdle { assertEquals(1, parentBackCount) }
    }

    @Test
    fun resultScrollAndQuerySurviveRefreshThenBackReturnsToBrowse() {
        val songs = mutableStateOf((0..80).map { index ->
            LocalSong(index.toLong(), "Fixture %02d".format(index), "Artist", 1000,
                Uri.parse("content://media/external/audio/media/$index"))
        })
        val query = mutableStateOf("Fixture")
        compose.setContent {
            RexyTheme(darkTheme = true) {
                SearchScreen(
                    songs = songs.value, permissionGranted = true, isLoading = false, hasError = false,
                    onRequestMusicPermission = {}, query = query.value,
                    onQueryChange = { query.value = it }, onSongSelected = { _, _ -> }
                )
            }
        }

        val list = compose.onNode(hasScrollToIndexAction())
        list.performScrollToNode(hasText("Fixture 65"))
        compose.onNodeWithText("Fixture 65").assertIsDisplayed()
        compose.runOnIdle {
            songs.value = songs.value.map {
                if (it.title == "Fixture 65") it.copy(artist = "Updated artist") else it
            }
        }
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Updated artist").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Fixture 65").assertIsDisplayed()
        compose.runOnIdle { assertEquals("Fixture", query.value) }
        pressBack()
        compose.onNodeWithText("Browse artists").assertIsDisplayed()
    }

    @Test
    fun unmatchedEditsKeepTheSameEmptyState() {
        val query = mutableStateOf("zz")
        val songs = listOf(LocalSong(1, "Test song", "Test artist", 1000, Uri.EMPTY))
        compose.setContent {
            RexyTheme(darkTheme = true) {
                SearchScreen(
                    songs = songs, permissionGranted = true, isLoading = false, hasError = false,
                    onRequestMusicPermission = {}, query = query.value,
                    onQueryChange = { query.value = it }, onSongSelected = { _, _ -> }
                )
            }
        }

        fun messageId(term: String): Int {
            val message = "No results for “$term”"
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText(message).fetchSemanticsNodes().isNotEmpty()
            }
            return compose.onNodeWithText(message).fetchSemanticsNode().id
        }

        val original = messageId("zz")
        compose.runOnIdle { query.value = "zzz" }
        assertEquals(original, messageId("zzz"))
    }

    @Test
    fun latestQueryOwnsTheResults() {
        val query = mutableStateOf("earlier")
        val songs = List(12_000) { index ->
            LocalSong(index.toLong(), "Earlier song $index", "Artist", 1000,
                Uri.parse("content://media/external/audio/media/$index"))
        } + LocalSong(12_000, "Latest match", "Artist", 1000,
            Uri.parse("content://media/external/audio/media/12000"))
        compose.setContent {
            RexyTheme(darkTheme = false) {
                SearchScreen(
                    songs = songs,
                    permissionGranted = true,
                    isLoading = false,
                    hasError = false,
                    onRequestMusicPermission = {},
                    query = query.value,
                    onQueryChange = { query.value = it },
                    onSongSelected = { _, _ -> }
                )
            }
        }

        compose.runOnIdle { query.value = "latest" }
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Latest match").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Songs · 1").assertIsDisplayed()
        compose.onNodeWithText("Earlier song 0").assertDoesNotExist()
    }

    @Test fun searchKeepsTheFullQueryButOnlySavesTermsWithinTheBackupLimit() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName == "com.rex.rexy.instrumented")
        val prefs = context.getSharedPreferences("rexy_search", Context.MODE_PRIVATE)
        val previous = prefs.getString("recent", null)
        val atLimit = "a".repeat(4096)
        val oversized = "b".repeat(4097)
        val query = mutableStateOf(atLimit)
        try {
            check(prefs.edit().putString("recent", "$oversized\nEarlier").commit())
            compose.setContent {
                RexyTheme(darkTheme = true) {
                    SearchScreen(emptyList(), true, false, false, {}, query.value,
                        { query.value = it }, { _, _ -> })
                }
            }
            val field = compose.onNode(hasSetTextAction())
            field.performImeAction()
            compose.runOnIdle { assertEquals("$atLimit\nEarlier", prefs.getString("recent", null)) }
            field.performTextReplacement(oversized)
            field.performImeAction()
            compose.runOnIdle {
                assertEquals(oversized, query.value)
                assertEquals("$atLimit\nEarlier", prefs.getString("recent", null))
            }
        } finally {
            prefs.edit().putString("recent", previous).commit()
        }
    }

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
