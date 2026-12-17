package com.rex.rexy.feature.library

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.test.espresso.Espresso.pressBack
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.metadata.MusicMetadata
import com.rex.rexy.ui.theme.RexyTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class LibraryRefreshNavigationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun renamedArtistKeepsDestinationAndScrollAfterRecreation() = restoresRenamedCollection(isAlbum = false)

    @Test fun renamedAlbumKeepsDestinationAndScrollAfterRecreation() = restoresRenamedCollection(isAlbum = true)

    @Test fun doesNotFollowACollectionThatSplitsAcrossNewNames() {
        val first = LocalSong(1, "First", "Artist", 60_000L, Uri.parse("content://media/audio/1"))
        val second = LocalSong(2, "Second", "Artist", 60_000L, Uri.parse("content://media/audio/2"))
        val old = LibraryGroup("Old", "Old", listOf(first, second))
        val renamed = LibraryGroup("Renamed", "Renamed", listOf(first))
        val split = LibraryGroup("Split", "Split", listOf(second))
        val recycled = first.copy(title = "Unrelated")
        val reusedName = LibraryGroup("Old", "Old", listOf(recycled))

        assertEquals(renamed, followLibraryGroup(old, listOf(renamed, reusedName)))
        assertNull(followLibraryGroup(old, listOf(renamed, split, reusedName)))
        assertNull(followLibraryGroup(old, listOf(reusedName)))
    }

    private fun restoresRenamedCollection(isAlbum: Boolean) {
        val original = if (isAlbum) "Original album" else "Original artist"
        val updated = if (isAlbum) "Updated album" else "Updated artist"
        val destination = if (isAlbum) LibraryRoute("albumTracks", "$original:Artist")
            else LibraryRoute("artistTracks", original)
        var observedRoute = destination
        var recreating = false
        val metadataReady = mutableStateOf(false)
        val songs = mutableStateOf((0..70).map { index ->
            val title = "Track %02d".format(index)
            LocalSong(index.toLong(), title, if (isAlbum) "Artist" else "Unknown artist", 60_000L,
                Uri.parse("content://media/external/audio/media/$index"),
                enrichedMetadata = MusicMetadata("recording-$index", title, if (isAlbum) "Artist" else original,
                    emptyList(), original.takeIf { isAlbum }, null, null, null))
        })
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            var route by rememberSaveable(stateSaver = LibraryRoute.Saver) {
                mutableStateOf(destination)
            }
            val restored = remember { recreating }
            val ready = !restored || metadataReady.value
            val visibleSongs = remember(songs.value, ready) {
                if (ready) songs.value else songs.value.map { it.copy(enrichedMetadata = null) }
            }
            RexyTheme(darkTheme = isAlbum) {
                LibraryScreen(
                    route = route,
                    localSongs = visibleSongs,
                    active = true,
                    permissionGranted = true,
                    isLoading = false,
                    hasError = false,
                    onRequestMusicPermission = {},
                    onRouteChange = { route = it; observedRoute = it },
                    currentSong = null,
                    isPlaying = false,
                    activeCollectionId = null,
                    onToggleCollection = { _, _ -> },
                    onShuffleCollection = { _, _ -> },
                    onCollectionTrackSelected = { _, _, _ -> },
                    onSongSelected = { _, _ -> },
                    groupMetadataReady = ready
                )
            }
        }

        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Track 00").fetchSemanticsNodes().isNotEmpty()
        }
        compose.runOnIdle {
            songs.value = songs.value.map {
                it.copy(enrichedMetadata = it.enrichedMetadata?.let { metadata ->
                    if (isAlbum) metadata.copy(album = updated) else metadata.copy(artist = updated)
                })
            }
        }
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(updated).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Track 55"))
        compose.onNodeWithText("Track 55").assertIsDisplayed()
        compose.runOnIdle { assertEquals(destination, observedRoute) }

        compose.runOnIdle { recreating = true }
        restoration.emulateSavedInstanceStateRestore()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Songs").fetchSemanticsNodes().isNotEmpty()
        }
        compose.runOnIdle {
            assertEquals(destination, observedRoute)
            metadataReady.value = true
        }
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Track 55").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Track 55").assertIsDisplayed()
        compose.runOnIdle { assertEquals(destination, observedRoute) }

        pressBack()
        compose.onNodeWithText(if (isAlbum) "Albums" else "Artists").assertIsDisplayed()
        compose.runOnIdle { assertEquals(destination.parent, observedRoute) }
    }
}
