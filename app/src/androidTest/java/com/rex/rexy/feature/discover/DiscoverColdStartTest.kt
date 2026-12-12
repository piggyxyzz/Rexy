package com.rex.rexy.feature.discover

import android.net.Uri
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.PlayEvent
import com.rex.rexy.data.local.RexyDatabase
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.playback.ListenAccumulator
import com.rex.rexy.ui.theme.RexyTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.withTimeout
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DiscoverColdStartTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun discoverWaitsForAnEligibleRecommendation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, RexyDatabase::class.java).build()
        val dao = database.playEvents()
        val song = LocalSong(1L, "Fixture song", "Fixture artist", 60_000L, Uri.EMPTY)
        val library = MutableStateFlow(listOf(song))
        val picksFlow = observeDiscoverPicks(library) { dao }
        val dark = mutableStateOf(false)
        val permission = mutableStateOf(false)
        val loading = mutableStateOf(false)
        val error = mutableStateOf(false)
        val hasSongs = mutableStateOf(true)
        val ranked = mutableStateOf(emptyList<LocalSong>())
        var explored = false
        val coldStart = "What are you looking at?\nWe just met."

        fun record(listenedMs: Long, startedAtMs: Long = System.currentTimeMillis()) = runBlocking(Dispatchers.IO) {
            dao.insert(
                PlayEvent(
                    songKey = song.stableKey, title = song.title, artist = song.artist, album = song.album,
                    durationMs = song.durationMs, startedAtMs = startedAtMs, listenedMs = listenedMs,
                    completed = false
                )
            )
        }

        try {
            record(ListenAccumulator.MIN_RECORD_MS - 1)
            compose.setContent {
                val picks by picksFlow.collectAsState(initial = null)
                RexyTheme(darkTheme = dark.value) {
                    DiscoverScreen(
                        hasSongs = hasSongs.value, picks = picks, permissionGranted = permission.value,
                        isLoading = loading.value, hasError = error.value, onRequestMusicPermission = {},
                        onSongSelected = { _, _ -> }, mostPlayed = ranked.value, onOpenMostPlayed = {},
                        onExploreLibrary = { explored = true }, onMostPlayedSongSelected = {},
                        scrollState = rememberScrollState()
                    )
                }
            }

            compose.onNodeWithText("Allow music access").assertIsDisplayed()
            compose.runOnIdle { permission.value = true; loading.value = true }
            compose.onNodeWithText(coldStart).assertDoesNotExist()
            compose.runOnIdle { loading.value = false; error.value = true }
            compose.onNodeWithText("Unable to read your music library.").assertIsDisplayed()
            compose.runOnIdle { error.value = false; hasSongs.value = false }
            compose.onNodeWithText("No local music found.").assertIsDisplayed()
            compose.runOnIdle { hasSongs.value = true }
            compose.onNodeWithText(coldStart).assertIsDisplayed()
            compose.onNodeWithText("Rediscover").assertDoesNotExist()
            compose.onNodeWithText("Explore your library").performClick()
            compose.runOnIdle { assertTrue(explored); dark.value = true }
            compose.onNodeWithText(coldStart).assertIsDisplayed()

            compose.runOnIdle { ranked.value = listOf(song) }
            compose.onNodeWithText("Most Played").assertIsDisplayed()
            compose.onNodeWithText("Rediscover").assertDoesNotExist()
            compose.runOnIdle { ranked.value = emptyList() }
            compose.onNodeWithText(coldStart).assertIsDisplayed()

            record(ListenAccumulator.MIN_RECORD_MS - 1, System.currentTimeMillis() - TimeUnit.DAYS.toMillis(15))
            compose.onNodeWithText(coldStart).assertIsDisplayed()
            val rediscover = song.copy(id = 2L, title = "Previously played song")
            // The recent skip blocks the original track, even when there is an old substantial listen.
            record(30_000L, System.currentTimeMillis() - TimeUnit.DAYS.toMillis(16))
            assertTrue(runBlocking {
                withTimeout(5_000) { observeDiscoverPicks(library) { dao }.first() } is DiscoverPicks.ColdStart
            })
            runBlocking(Dispatchers.IO) {
                dao.insert(PlayEvent(
                    songKey = rediscover.stableKey, title = rediscover.title, artist = rediscover.artist,
                    album = rediscover.album, durationMs = rediscover.durationMs,
                    startedAtMs = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(15),
                    listenedMs = 30_000, completed = false
                ))
            }
            library.value = listOf(song, rediscover)
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText("Rediscover").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("Rediscover").assertIsDisplayed()
            compose.onNodeWithText(coldStart).assertDoesNotExist()
            compose.onNodeWithText("Discover").assertIsDisplayed()
        } finally {
            database.close()
        }
    }

    @Test
    fun repeatListeningAcrossTracksUnlocksAnArtistWithoutRediscover() = runBlocking<Unit> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, RexyDatabase::class.java).build()
        try {
            val dao = database.playEvents()
            val library = (1L..4L).map { id ->
                LocalSong(id, "Track $id", if (id == 4L) "Other artist" else "Fixture artist", 60_000, Uri.EMPTY)
            }
            val picks = observeDiscoverPicks(flowOf(library)) { dao }
            val now = System.currentTimeMillis()
            fun record(song: LocalSong) = dao.insert(PlayEvent(
                songKey = song.stableKey, title = song.title, artist = song.artist, album = song.album,
                durationMs = song.durationMs, startedAtMs = now, listenedMs = 30_000, completed = false
            ))
            withContext(Dispatchers.IO) { repeat(2) { record(library.first()) } }
            assertTrue(withTimeout(5_000) { picks.first() } is DiscoverPicks.ColdStart)
            withContext(Dispatchers.IO) { record(library[1]) }
            val ready = withTimeout(5_000) { picks.first() } as DiscoverPicks.Ready
            assertEquals("Fixture artist", ready.topArtist)
            assertEquals(listOf(library[2]), ready.moreFromArtist)
            assertTrue(ready.rediscover.isEmpty())
        } finally {
            database.close()
        }
    }

}
