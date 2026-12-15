package com.rex.rexy.ui.navigation

import android.net.Uri
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.ListeningQuery
import com.rex.rexy.data.local.PlaylistStore
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.feature.discover.DiscoverPicks
import com.rex.rexy.feature.discover.DiscoverRankings
import com.rex.rexy.feature.discover.rememberDiscoverRankings
import com.rex.rexy.feature.library.LibraryRoute
import com.rex.rexy.feature.library.LibraryScreen
import com.rex.rexy.feature.library.LibrarySession
import com.rex.rexy.feature.search.SearchScreen
import com.rex.rexy.feature.search.SearchSession
import com.rex.rexy.ui.theme.RexyTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import java.util.UUID

class SpatialContinuityTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun tabsKeepIndependentPositionsAndDisposeOffscreenContent() {
        val tab = mutableStateOf(RexyTab.Home)
        val mounted = mutableSetOf<RexyTab>()
        compose.setContent {
            RexyTheme {
                RexyTabContent(tab.value) { destination ->
                    DisposableEffect(destination) {
                        mounted.add(destination)
                        onDispose { mounted.remove(destination) }
                    }
                    LazyColumn(Modifier.fillMaxSize()) {
                        items((0..100).toList(), key = { it }) { index ->
                            Text("${destination.name} row $index")
                        }
                    }
                }
            }
        }
        val positions = RexyTab.entries.associateWith { 20 + it.ordinal * 8 }
        val topByTab = positions.mapValues { (destination, position) ->
            compose.runOnIdle { tab.value = destination }
            compose.onNode(hasScrollToIndexAction()).performScrollToIndex(position)
            topOf("${destination.name} row $position")
        }
        positions.forEach { (destination, position) ->
            compose.runOnIdle { tab.value = destination }
            assertEquals(topByTab.getValue(destination), topOf("${destination.name} row $position"), 1f)
            compose.runOnIdle { assertEquals(setOf(destination), mounted) }
        }
    }

    @Test
    fun searchRestoresResultsAndScrollWithTheFieldUnfocused() {
        val tab = mutableStateOf(RexyTab.Search)
        val session = SearchSession()
        val songs = fixtureSongs()
        compose.setContent {
            var query by rememberSaveable { mutableStateOf("Fixture song") }
            RexyTheme(darkTheme = false) {
                RexyTabContent(tab.value) { destination ->
                    if (destination == RexyTab.Search) {
                        SearchScreen(
                            songs, true, false, false, {}, query, { query = it }, { _, _ -> },
                            active = tab.value == RexyTab.Search, session = session
                        )
                    } else Text(destination.name)
                }
            }
        }
        awaitText("Songs · 50")
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(24)
        val top = topOf("Fixture song 23")
        val matches = compose.runOnIdle { requireNotNull(session.matches) }

        compose.onNode(hasSetTextAction()).performClick().assertIsFocused()
        compose.runOnIdle { tab.value = RexyTab.Home }
        compose.onNodeWithText("Home").assertIsDisplayed()
        compose.runOnIdle { tab.value = RexyTab.Search }
        compose.onNode(hasSetTextAction()).assertTextContains("Fixture song").assertIsNotFocused()
        assertEquals(top, topOf("Fixture song 23"), 1f)
        compose.runOnIdle { assertSame(matches, session.matches) }
    }

    @Test
    fun playlistRouteAndScrollSurviveSwitchingAndDeletedCollectionReturnsToParent() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val title = "Continuity fixture ${UUID.randomUUID()}"
        val playlistId = runBlocking { PlaylistStore.create(context, title) }
        val tab = mutableStateOf(RexyTab.Library)
        val session = LibrarySession()
        val songs = fixtureSongs()
        try {
            runBlocking { PlaylistStore.add(context, playlistId, songs) }
            compose.setContent {
                var route by rememberSaveable(stateSaver = LibraryRoute.Saver) {
                    mutableStateOf(LibraryRoute("playlistTracks", playlistId))
                }
                RexyTheme(darkTheme = true) {
                    RexyTabContent(tab.value) { destination ->
                        if (destination == RexyTab.Library) {
                            LibraryScreen(
                                route = route,
                                localSongs = songs,
                                active = tab.value == RexyTab.Library,
                                permissionGranted = true,
                                isLoading = false,
                                hasError = false,
                                onRequestMusicPermission = {},
                                onRouteChange = { route = it },
                                currentSong = null,
                                isPlaying = false,
                                activeCollectionId = null,
                                onToggleCollection = { _, _ -> },
                                onShuffleCollection = { _, _ -> },
                                onCollectionTrackSelected = { _, _, _ -> },
                                onSongSelected = { _, _ -> },
                                session = session
                            )
                        } else Text(destination.name)
                    }
                }
            }
            awaitText(title)
            compose.waitUntil(5_000) { session.tracks?.second?.size == songs.size }
            compose.onNode(hasScrollToIndexAction()).performScrollToIndex(24)
            val track = "Fixture song 23"
            val top = topOf(track)
            compose.runOnIdle { tab.value = RexyTab.Discover }
            compose.onNodeWithText("Discover").assertIsDisplayed()
            compose.runOnIdle { tab.value = RexyTab.Library }
            assertEquals(top, topOf(track), 1f)

            compose.runOnIdle { tab.value = RexyTab.Home }
            compose.onNodeWithText("Home").assertIsDisplayed()
            runBlocking { PlaylistStore.delete(context, playlistId) }
            compose.runOnIdle { tab.value = RexyTab.Library }
            awaitText("New playlist")
            compose.onNodeWithText(title).assertDoesNotExist()
        } finally {
            runBlocking { PlaylistStore.delete(context, playlistId) }
        }
    }

    @Test
    fun discoverKeepsPublishedRanksWhileInactiveAndReconcilesRemovedSongs() {
        val songs = fixtureSongs()
        val active = mutableStateOf(true)
        var published by mutableStateOf<DiscoverRankings?>(null)
        compose.setContent {
            val ranks = rememberDiscoverRankings(songs, active.value).value
            SideEffect { published = ranks }
        }
        compose.waitUntil(5_000) { published != null }
        val previous = compose.runOnIdle { requireNotNull(published) }
        compose.runOnIdle { active.value = false }
        compose.runOnIdle { assertSame(previous, published) }

        val remaining = songs[1].copy(uri = Uri.parse("file:///updated-fixture.mp3"))
        val ready = DiscoverRankings(
            songs,
            ListeningQuery.Available(DiscoverPicks.Ready(songs.take(2), null, emptyList(), emptyList())),
            ListeningQuery.Available(songs.take(2))
        )
        val reconciled = ready.withLibrary(listOf(remaining))
        assertEquals(listOf(remaining), reconciled.mostPlayed)
        assertEquals(listOf(remaining.stableKey), (reconciled.picks as DiscoverPicks.Ready).rediscover.map { it.stableKey })
    }

    private fun fixtureSongs() = List(50) { index ->
        val number = index.toString().padStart(2, '0')
        LocalSong(index.toLong(), "Fixture song $number", "Fixture artist", 60_000L, Uri.parse("file:///fixture-$number.mp3"))
    }

    private fun awaitText(text: String) {
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun topOf(text: String): Float =
        compose.onNodeWithText(text).assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top
}
